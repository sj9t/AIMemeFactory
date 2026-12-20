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

#if HAS_LLAMA_CPP
    llama_model * g_model = nullptr;
    std::string g_loaded_path;

    bool abort_callback(void * /*user_data*/) {
        return g_cancel_requested.load();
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

JNIEXPORT jstring JNICALL
Java_com_aimemefactory_nativellama_NativeLlamaBridge_nativeLoadModel(
    JNIEnv *env,
    jobject /*thiz*/,
    jstring model_path_j
) {
#if !HAS_LLAMA_CPP
    return env->NewStringUTF("llama.cpp source not present at third_party/llama.cpp");
#else
    const char *raw_path = env->GetStringUTFChars(model_path_j, nullptr);
    if (!raw_path) {
        return env->NewStringUTF("Invalid model path string");
    }
    std::string model_path(raw_path);
    env->ReleaseStringUTFChars(model_path_j, raw_path);

    std::lock_guard<std::mutex> lock(g_engine_mutex);

    if (!g_backend_initialized.exchange(true)) {
        llama_backend_init();
    }

    if (g_model != nullptr) {
        if (g_loaded_path == model_path) {
            return env->NewStringUTF("");
        }
        llama_model_free(g_model);
        g_model = nullptr;
        g_loaded_path.clear();
    }

    llama_model_params mparams = llama_model_default_params();

    LOGI("Loading GGUF model: %s", model_path.c_str());
    g_model = llama_model_load_from_file(model_path.c_str(), mparams);
    if (g_model == nullptr) {
        LOGE("Failed to load GGUF model: %s", model_path.c_str());
        return env->NewStringUTF("Failed to load GGUF model file");
    }

    g_loaded_path = model_path;
    LOGI("Model loaded successfully");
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
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
        g_loaded_path.clear();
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
    const char *raw_prompt = env->GetStringUTFChars(prompt_j, nullptr);
    if (!raw_prompt) return to_jbyte_array(env, "");
    std::string prompt(raw_prompt);
    env->ReleaseStringUTFChars(prompt_j, raw_prompt);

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

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(
        smpl,
        llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 48, 1.12f, 0.0f, 0.0f)
    );
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.92f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature > 0.0f ? temperature : 0.75f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    jmethodID on_bytes_method = nullptr;
    if (callback != nullptr) {
        jclass cls = env->GetObjectClass(callback);
        on_bytes_method = env->GetMethodID(cls, "onTokenBytes", "([B)V");
        env->DeleteLocalRef(cls);
    }

    std::string generated;
    std::string utf8_pending;

    // Evaluate prompt in small chunks so cancellation & abort stay responsive
    const int batch_cap = 64;
    for (int offset = 0; offset < n_prompt; offset += batch_cap) {
        if (g_cancel_requested.load()) {
            llama_sampler_free(smpl);
            llama_free(ctx);
            return to_jbyte_array(env, "");
        }
        int count = std::min(batch_cap, n_prompt - offset);
        llama_batch batch = llama_batch_get_one(prompt_tokens.data() + offset, count);
        if (llama_decode(ctx, batch) != 0) {
            LOGI("Prompt decode stopped/failed at offset %d", offset);
            llama_sampler_free(smpl);
            llama_free(ctx);
            return to_jbyte_array(env, "");
        }
    }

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

        llama_batch next_batch = llama_batch_get_one(&next_tok, 1);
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

    llama_sampler_free(smpl);
    llama_free(ctx);
    return to_jbyte_array(env, generated);
#endif
}

} // extern "C"
