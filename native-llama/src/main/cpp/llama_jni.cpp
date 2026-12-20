#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <mutex>
#include <string>
#include <vector>

#define LOG_TAG "LlamaJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#if HAS_LLAMA_CPP
#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"
#endif

namespace {
    std::mutex g_engine_mutex;
    std::atomic<bool> g_cancel_requested{false};
    std::atomic<bool> g_backend_initialized{false};

    bool is_complete_utf8(const std::string &s) {
        if (s.empty()) return false;
        int idx = static_cast<int>(s.size()) - 1;
        int cont = 0;
        while (idx >= 0 && (static_cast<unsigned char>(s[idx]) & 0xC0) == 0x80) {
            ++cont;
            --idx;
        }
        if (idx < 0) return false;
        unsigned char lead = static_cast<unsigned char>(s[idx]);
        int expected = 1;
        if ((lead & 0x80) == 0x00) expected = 1;
        else if ((lead & 0xE0) == 0xC0) expected = 2;
        else if ((lead & 0xF0) == 0xE0) expected = 3;
        else if ((lead & 0xF8) == 0xF0) expected = 4;
        return (cont + 1) == expected;
    }

    jbyteArray to_jbyte_array(JNIEnv *env, const std::string &s) {
        const jsize len = static_cast<jsize>(s.size());
        jbyteArray arr = env->NewByteArray(len);
        if (arr != nullptr && len > 0) {
            env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte *>(s.data()));
        }
        return arr;
    }

    std::string jstring_to_std(JNIEnv *env, jstring jstr) {
        if (jstr == nullptr) return "";
        const char *raw = env->GetStringUTFChars(jstr, nullptr);
        if (!raw) return "";
        std::string out(raw);
        env->ReleaseStringUTFChars(jstr, raw);
        return out;
    }

#if HAS_LLAMA_CPP
    llama_model * g_model = nullptr;
    mtmd_context * g_mtmd = nullptr;
    std::string g_loaded_path;
    std::string g_loaded_mmproj_path;

    bool abort_callback(void * /*user_data*/) {
        return g_cancel_requested.load();
    }

    void free_loaded_models_locked() {
        if (g_mtmd != nullptr) {
            mtmd_free(g_mtmd);
            g_mtmd = nullptr;
        }
        if (g_model != nullptr) {
            llama_model_free(g_model);
            g_model = nullptr;
        }
        g_loaded_path.clear();
        g_loaded_mmproj_path.clear();
    }

    std::string apply_chat_template_or_fallback(
        const llama_model *model,
        const std::string &system_prompt,
        const std::string &user_prompt
    ) {
        const char *tmpl = llama_model_chat_template(model, nullptr);
        if (tmpl != nullptr) {
            llama_chat_message msgs[2] = {
                { "system", system_prompt.c_str() },
                { "user",   user_prompt.c_str()   },
            };
            int32_t required = llama_chat_apply_template(tmpl, msgs, 2, true, nullptr, 0);
            if (required > 0) {
                std::vector<char> buf(static_cast<size_t>(required) + 1, '\0');
                int32_t written = llama_chat_apply_template(
                    tmpl,
                    msgs,
                    2,
                    true,
                    buf.data(),
                    static_cast<int32_t>(buf.size())
                );
                if (written > 0) {
                    return std::string(buf.data(), static_cast<size_t>(written));
                }
            }
        }
        return "<|im_start|>system\n" + system_prompt + "<|im_end|>\n" +
               "<|im_start|>user\n" + user_prompt + "<|im_end|>\n" +
               "<|im_start|>assistant\n";
    }

    std::string run_sampling_loop(
        JNIEnv *env,
        llama_context *ctx,
        const llama_vocab *vocab,
        llama_pos n_past,
        int safe_max_tokens,
        float temperature,
        jobject callback
    ) {
        auto sparams = llama_sampler_chain_default_params();
        llama_sampler *smpl = llama_sampler_chain_init(sparams);
        llama_sampler_chain_add(
            smpl,
            llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 48, 1.12f, 0.0f, 0.0f)
        );
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.92f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature > 0.0f ? temperature : 0.72f));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

        jmethodID on_bytes_method = nullptr;
        if (callback != nullptr) {
            jclass cls = env->GetObjectClass(callback);
            on_bytes_method = env->GetMethodID(cls, "onTokenBytes", "([B)V");
            env->DeleteLocalRef(cls);
        }

        std::string generated;
        std::string utf8_pending;

        llama_batch next_batch = llama_batch_init(1, 0, 1);

        for (int step = 0; step < safe_max_tokens; ++step) {
            if (g_cancel_requested.load()) break;

            llama_token next_tok = llama_sampler_sample(smpl, ctx, -1);
            llama_sampler_accept(smpl, next_tok);

            if (llama_vocab_is_eog(vocab, next_tok)) {
                break;
            }

            char buf[256];
            int n_piece = llama_token_to_piece(vocab, next_tok, buf, sizeof(buf), 0, false);
            if (n_piece > 0) {
                utf8_pending.append(buf, static_cast<size_t>(n_piece));
                generated.append(buf, static_cast<size_t>(n_piece));

                if (on_bytes_method != nullptr && is_complete_utf8(utf8_pending)) {
                    jbyteArray chunk = to_jbyte_array(env, utf8_pending);
                    if (chunk != nullptr) {
                        env->CallVoidMethod(callback, on_bytes_method, chunk);
                        env->DeleteLocalRef(chunk);
                    }
                    utf8_pending.clear();
                }
            }

            next_batch.n_tokens = 1;
            next_batch.token[0] = next_tok;
            next_batch.pos[0] = n_past++;
            next_batch.n_seq_id[0] = 1;
            next_batch.seq_id[0][0] = 0;
            next_batch.logits[0] = true;

            if (llama_decode(ctx, next_batch) != 0) {
                LOGI("Generation decode stopped at step %d", step);
                break;
            }
        }

        if (!utf8_pending.empty() && on_bytes_method != nullptr) {
            jbyteArray chunk = to_jbyte_array(env, utf8_pending);
            if (chunk != nullptr) {
                env->CallVoidMethod(callback, on_bytes_method, chunk);
                env->DeleteLocalRef(chunk);
            }
        }

        llama_batch_free(next_batch);
        llama_sampler_free(smpl);
        return generated;
    }
#endif
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeIsCompiledWithLlama(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
#if HAS_LLAMA_CPP
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jboolean JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeIsModelLoaded(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
#if HAS_LLAMA_CPP
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    return g_model != nullptr ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jboolean JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeIsVisionLoaded(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
#if HAS_LLAMA_CPP
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    return (g_model != nullptr && g_mtmd != nullptr) ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeLoadModel(
    JNIEnv *env,
    jobject /*thiz*/,
    jstring model_path_j,
    jstring mmproj_path_j
) {
#if !HAS_LLAMA_CPP
    return env->NewStringUTF("llama.cpp source not present at third_party/llama.cpp");
#else
    std::string model_path = jstring_to_std(env, model_path_j);
    std::string mmproj_path = jstring_to_std(env, mmproj_path_j);
    if (model_path.empty()) {
        return env->NewStringUTF("Invalid model path string");
    }

    std::lock_guard<std::mutex> lock(g_engine_mutex);

    if (!g_backend_initialized.exchange(true)) {
        llama_backend_init();
    }

    if (g_model != nullptr && g_loaded_path == model_path && g_loaded_mmproj_path == mmproj_path) {
        return env->NewStringUTF("");
    }

    free_loaded_models_locked();

    llama_model_params mparams = llama_model_default_params();
    LOGI("Loading GGUF model: %s", model_path.c_str());
    g_model = llama_model_load_from_file(model_path.c_str(), mparams);
    if (g_model == nullptr) {
        LOGE("Failed to load GGUF model: %s", model_path.c_str());
        return env->NewStringUTF("Failed to load GGUF model file");
    }

    if (!mmproj_path.empty()) {
        LOGI("Loading multimodal projector: %s", mmproj_path.c_str());
        mtmd_context_params vparams = mtmd_context_params_default();
        vparams.use_gpu = false;
        vparams.print_timings = false;
        vparams.warmup = false;
        vparams.n_threads = 4;
        vparams.image_max_tokens = 512;

        g_mtmd = mtmd_init_from_file(mmproj_path.c_str(), g_model, vparams);
        if (g_mtmd == nullptr) {
            LOGE("Failed to load mmproj file: %s", mmproj_path.c_str());
            free_loaded_models_locked();
            return env->NewStringUTF("Failed to load vision projector (mmproj) file");
        }
        if (!mtmd_support_vision(g_mtmd)) {
            LOGE("Projector does not support vision input: %s", mmproj_path.c_str());
            free_loaded_models_locked();
            return env->NewStringUTF("Loaded projector does not support vision input");
        }
    }

    g_loaded_path = model_path;
    g_loaded_mmproj_path = mmproj_path;
    LOGI("Model loaded successfully (vision=%d)", g_mtmd != nullptr ? 1 : 0);
    return env->NewStringUTF("");
#endif
}

JNIEXPORT void JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeUnloadModel(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
#if HAS_LLAMA_CPP
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (g_model != nullptr || g_mtmd != nullptr) {
        free_loaded_models_locked();
        LOGI("Model unloaded");
    }
#endif
}

JNIEXPORT void JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeCancel(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
    g_cancel_requested.store(true);
}

JNIEXPORT jbyteArray JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeGenerateBytes(
    JNIEnv *env,
    jobject /*thiz*/,
    jstring prompt_j,
    jint max_tokens,
    jfloat temperature,
    jint threads,
    jobject callback
) {
#if !HAS_LLAMA_CPP
    return to_jbyte_array(env, "");
#else
    std::string prompt = jstring_to_std(env, prompt_j);
    if (prompt.empty()) return to_jbyte_array(env, "");

    g_cancel_requested.store(false);

    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (g_model == nullptr) {
        return to_jbyte_array(env, "");
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    const int n_prompt = -llama_tokenize(
        vocab,
        prompt.c_str(),
        static_cast<int32_t>(prompt.size()),
        nullptr,
        0,
        true,
        true
    );
    if (n_prompt <= 0) {
        LOGE("Tokenization failed for prompt");
        return to_jbyte_array(env, "");
    }

    std::vector<llama_token> prompt_tokens(static_cast<size_t>(n_prompt));
    if (llama_tokenize(
            vocab,
            prompt.c_str(),
            static_cast<int32_t>(prompt.size()),
            prompt_tokens.data(),
            static_cast<int32_t>(prompt_tokens.size()),
            true,
            true
        ) < 0) {
        LOGE("Tokenization buffer error");
        return to_jbyte_array(env, "");
    }

    llama_context_params cparams = llama_context_default_params();
    const int safe_max_tokens = max_tokens > 0 ? max_tokens : 128;
    cparams.n_ctx = static_cast<uint32_t>(n_prompt + safe_max_tokens + 64);
    cparams.n_batch = 64;
    cparams.n_ubatch = 64;
    cparams.n_threads = threads > 0 ? threads : 4;
    cparams.n_threads_batch = cparams.n_threads;
    cparams.abort_callback = abort_callback;
    cparams.abort_callback_data = nullptr;

    llama_context *ctx = llama_init_from_model(g_model, cparams);
    if (ctx == nullptr) {
        LOGE("Failed to initialize llama_context");
        return to_jbyte_array(env, "");
    }

    const int batch_cap = 64;
    for (int offset = 0; offset < n_prompt; offset += batch_cap) {
        if (g_cancel_requested.load()) {
            llama_free(ctx);
            return to_jbyte_array(env, "");
        }
        int count = std::min(batch_cap, n_prompt - offset);
        llama_batch batch = llama_batch_get_one(prompt_tokens.data() + offset, count);
        if (llama_decode(ctx, batch) != 0) {
            LOGI("Prompt decode stopped/failed at offset %d", offset);
            llama_free(ctx);
            return to_jbyte_array(env, "");
        }
    }

    std::string generated = run_sampling_loop(
        env,
        ctx,
        vocab,
        static_cast<llama_pos>(n_prompt),
        safe_max_tokens,
        temperature,
        callback
    );

    llama_free(ctx);
    return to_jbyte_array(env, generated);
#endif
}

JNIEXPORT jbyteArray JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeGenerateWithImageBytes(
    JNIEnv *env,
    jobject /*thiz*/,
    jstring system_prompt_j,
    jstring user_prompt_j,
    jbyteArray rgb_bytes_j,
    jint width,
    jint height,
    jint max_tokens,
    jfloat temperature,
    jint threads,
    jobject callback
) {
#if !HAS_LLAMA_CPP
    return to_jbyte_array(env, "");
#else
    if (rgb_bytes_j == nullptr || width <= 0 || height <= 0) {
        return to_jbyte_array(env, "");
    }

    std::string system_prompt = jstring_to_std(env, system_prompt_j);
    std::string user_prompt = jstring_to_std(env, user_prompt_j);

    jsize rgb_len = env->GetArrayLength(rgb_bytes_j);
    const size_t expected_len = static_cast<size_t>(width) * static_cast<size_t>(height) * 3u;
    if (static_cast<size_t>(rgb_len) != expected_len) {
        LOGE("Invalid RGB payload length: %d vs expected %zu", rgb_len, expected_len);
        return to_jbyte_array(env, "");
    }

    std::vector<unsigned char> rgb_buf(expected_len);
    env->GetByteArrayRegion(rgb_bytes_j, 0, rgb_len, reinterpret_cast<jbyte *>(rgb_buf.data()));

    g_cancel_requested.store(false);

    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (g_model == nullptr || g_mtmd == nullptr) {
        LOGE("Vision model not loaded");
        return to_jbyte_array(env, "");
    }

    const std::string marker = mtmd_default_marker();
    if (user_prompt.find(marker) == std::string::npos) {
        user_prompt = marker + "\n" + user_prompt;
    }

    std::string formatted_prompt = apply_chat_template_or_fallback(g_model, system_prompt, user_prompt);

    mtmd_bitmap *bmp = mtmd_bitmap_init(
        static_cast<uint32_t>(width),
        static_cast<uint32_t>(height),
        rgb_buf.data()
    );
    if (bmp == nullptr) {
        LOGE("Failed to create mtmd_bitmap");
        return to_jbyte_array(env, "");
    }

    mtmd_input_chunks *chunks = mtmd_input_chunks_init();
    mtmd_input_text inp_text = {
        formatted_prompt.c_str(),
        formatted_prompt.size(),
        true,
        true
    };
    const mtmd_bitmap *bmp_arr[1] = { bmp };
    int32_t tok_res = mtmd_tokenize(g_mtmd, chunks, &inp_text, bmp_arr, 1);
    mtmd_bitmap_free(bmp);

    if (tok_res != 0) {
        LOGE("mtmd_tokenize failed with code %d", tok_res);
        mtmd_input_chunks_free(chunks);
        return to_jbyte_array(env, "");
    }

    const size_t n_prompt_tokens = mtmd_helper_get_n_tokens(chunks);
    const int safe_max_tokens = max_tokens > 0 ? max_tokens : 140;
    const int n_threads = threads > 0 ? threads : 4;

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = std::max<uint32_t>(
        2048u,
        static_cast<uint32_t>(n_prompt_tokens) + static_cast<uint32_t>(safe_max_tokens) + 256u
    );
    cparams.n_batch = 512;
    cparams.n_ubatch = 512;
    cparams.n_threads = n_threads;
    cparams.n_threads_batch = n_threads;
    cparams.abort_callback = abort_callback;
    cparams.abort_callback_data = nullptr;

    llama_context *ctx = llama_init_from_model(g_model, cparams);
    if (ctx == nullptr) {
        LOGE("Failed to initialize vision llama_context (n_ctx=%u)", cparams.n_ctx);
        mtmd_input_chunks_free(chunks);
        return to_jbyte_array(env, "");
    }

    llama_pos n_past = 0;
    int32_t eval_res = mtmd_helper_eval_chunks(
        g_mtmd,
        ctx,
        chunks,
        0,
        0,
        512,
        true,
        &n_past
    );
    mtmd_input_chunks_free(chunks);

    if (eval_res != 0 || g_cancel_requested.load()) {
        LOGE("mtmd_helper_eval_chunks failed or cancelled (res=%d)", eval_res);
        llama_free(ctx);
        return to_jbyte_array(env, "");
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::string generated = run_sampling_loop(
        env,
        ctx,
        vocab,
        n_past,
        safe_max_tokens,
        temperature,
        callback
    );

    llama_free(ctx);
    return to_jbyte_array(env, generated);
#endif
}

} // extern "C"
