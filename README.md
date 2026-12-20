# AI Meme Factory

A free, open-source (**Apache-2.0**), privacy-first Android meme studio built with Kotlin, Jetpack Compose, and Material 3.

> **Current Status:** Phase 1 core editor, on-device AI, opt-in Gemini/video features, and optional image-generation code are present in this starter repository. They have not yet been stabilized as verified deliverables. This collaboration will complete and stabilize Phase 1 before moving to later phases. Zero ads, zero analytics, and zero accounts are intended.

---

## Phase 1 Features

- **Meme Canvas Editor:** Unlimited text layers and sticker layers with drag, pinch-to-scale, two-finger rotation, center-alignment snap guides, and a 50-step Undo/Redo stack.
- **Hindi, Hinglish & English Typography:** Native `StaticLayout` / HarfBuzz text shaping with bundled Devanagari-ready SIL OFL 1.1 fonts (*Mukta*, *Poppins*, *Kalam*, *Hind*, *Rozha One*, *Anton*), two-pass stroke + drop shadow + fill rendering, optional rounded background pill, alignment, and all-caps toggle.
- **Stickers:** 10 original CC0 vector stickers plus gallery PNG/photo sticker import, horizontal flip, and opacity control.
- **Layer Management:** Reorder z-index up/down, toggle visibility, lock/unlock, duplicate, and delete.
- **Room Persistence, Edit History & ZIP Backup:**
  - Projects & labeled edit-history snapshots stored locally in Room (`ai_meme_factory.db`).
  - User images copied into app-private storage (`filesDir/media/`) with EXIF orientation correction and 2048px working downsampling for 8 GB RAM efficiency.
  - Full `.zip` backup and restore via Storage Access Framework (`CreateDocument`/`OpenDocument`) with Zip-Slip path validation and conflict resolution (*Keep Both*, *Overwrite*, *Skip*).
- **Templates:** Searchable, categorized CC0 template gallery with Favorites and custom gallery template import.
- **Export Presets:** Instagram (`1:1`, `4:5`, `9:16`), YouTube Shorts (`9:16`), WhatsApp (`1:1` Status, `512×512` Sticker with optional transparency), X (`16:9`, `1:1`), and Original aspect, with *Fit (Solid/Blurred)* or *Fill (Crop)* framing and PNG/JPEG/WebP output to `Pictures/AI Meme Factory` or Share Sheet.
- **Themes:** Material 3 Light, Dark, System Default, and Android 12+ Dynamic Color.

---

## Phase 2 Features (On-Device AI)

- **ML Kit OCR (Latin + Devanagari) & Object Detection:** Scans the canvas image (`MlKitVisionAnalyzer`) for existing text bounding boxes and object tags, then automatically repositions captions (`CaptionPlacementPlanner`) into unobstructed bands.
- **On-Device LLM (`:native-llama` + `llama.cpp`):** Runs `Qwen2.5-1.5B-Instruct` GGUF locally on `arm64-v8a` via CMake/JNI (`llama_jni.cpp`) for batch generation of 5 captions/punchlines in English, Hinglish, or Hindi (Devanagari).
- **Model Manager:** Resumable WorkManager download (`Range` HTTP resume + Android 14–16 `dataSync` foreground notification), SHA-256 verification, quantization choice (`Q4_K_M`, `Q3_K_M`, `Q2_K`), live RAM/storage monitoring, Load/Unload controls, and automatic low-memory fallback (`MemePromptBuilder.generateFallbackBatch`).

---

## Phase 3 Features (Online Vision & Video/GIF Studio)

- **Gemini Flash Vision (Opt-In):** Calls `gemini-3.8-flash` (`generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent`) only after explicit user opt-in and privacy notice confirmation. User's Google AI Studio API key is encrypted at rest via **Android Keystore (`AES/GCM/NoPadding`)**.
- **Video & GIF Studio (`Media3 1.11.1` + Pure-Kotlin GIF89a):**
  - ExoPlayer live preview with trim range slider (`startMs..endMs`).
  - Timed Hindi/Hinglish/English subtitle segments rendered via `MemeTextRenderer` + Media3 `BitmapOverlay` / `OverlayEffect` + `ClippingConfiguration`.
  - Exports trimmed subtitled MP4 (`Movies/AI Meme Factory`) and animated GIF89a (`Pictures/AI Meme Factory` at 6/10/12/15 FPS and 360/480/640px width).

---

## Phase 4 Features (Optional Stable Diffusion, Behind Feature Toggle)

- **Feature Toggle (Disabled by Default):** Enable under **Settings → Experimental: Stable Diffusion (Phase 4)**.
- **Realistic Architecture Choice:** Uses remote/self-hosted APIs (`router.huggingface.co/hf-inference/models/...` with Keystore-encrypted user token, or self-hosted Automatic1111/Forge `/sdapi/v1/txt2img` on local LAN/loopback) instead of bundling 2–4 GB on-device diffusion weights that destabilize 8 GB RAM alongside `Qwen2.5-1.5B`.
- Generated images save directly into `PrivateMediaStorage` and open in the Meme Editor.

---

## Build Steps (Android Studio)

1. **Prerequisites:**
   - Android Studio (2025.x / 2026.x supporting **AGP `9.0.1`** & **Gradle `9.1.0`**)
   - **JDK 17** (or Android Studio bundled JBR 17+)
   - **Android SDK:** `compileSdk 36`, `minSdk 26`, `targetSdk 36`
   - **NDK & CMake (for Phase 2 local LLM):** Android NDK **r27+** (`27.x`) and **CMake 3.22.1+** installed via SDK Manager.
2. **Fetch `llama.cpp` (for local GGUF inference):**
   ```bash
   cd AIMemeFactory
   mkdir -p third_party
   git clone --depth 1 https://github.com/ggml-org/llama.cpp third_party/llama.cpp
   ```
   *(If `third_party/llama.cpp` is absent, `:native-llama` still compiles cleanly with `HAS_LLAMA_CPP=0` and reports the native engine unavailable while ML Kit OCR, Object Detection, and Offline Smart Fallback remain usable.)*
3. **Fetch Qwen2.5-1.5B-Instruct GGUF:**
   - **In-app (Recommended):** Open **Settings → Open AI Model Manager** (or **Editor → AI → Model**), choose `Q4_K_M` (`1,117,320,736` bytes, SHA-256 `6a1a2eb6...`), `Q3_K_M`, or `Q2_K`, and tap **Download**.
   - **Or via Hugging Face CLI:**
     ```bash
     huggingface-cli download Qwen/Qwen2.5-1.5B-Instruct-GGUF qwen2.5-1.5b-instruct-q4_k_m.gguf --local-dir .
     ```
4. **Open & Build:**
   - Open `AIMemeFactory/` in Android Studio (`File → Open`) and run Gradle sync.
   - Run unit tests:
     ```bash
     ./gradlew testDebugUnitTest
     ```
   - Build debug APK:
     ```bash
     ./gradlew assembleDebug
     ```
     Output APK: `app/build/outputs/apk/debug/app-debug.apk`

---

## Unit Tests Included

- `EditorHistoryManagerTest`: Undo/redo, branch truncation, duplicate suppression, 50-step cap.
- `LayerGeometryTest`: Center snap thresholds, rotated bounding-box hit-testing, z-order move up/down.
- `BackupArchiveCodecTest`: Full ZIP manifest + media roundtrip and Zip-Slip traversal defense.
- `EditorViewModelTest`: Hindi/Devanagari layer creation, coalesced transform gesture undo/redo, sticker flip/delete.
- `TemplatesViewModelTest`: Search, category, and favorites filtering.
- `ProjectsViewModelTest`: Create, rename, delete, and edit-history flows.
- `ExportPresetTest` & `MemeDocumentSerializationTest` & `SettingsViewModelTest`: Platform preset sizing, Devanagari JSON roundtrips, and preferences state.
- `CaptionPlacementPlannerTest` & `MemePromptBuilderTest`: OCR/object collision avoidance, ChatML prompt construction, batch output parsing, and Hindi/Hinglish fallbacks.
- `ChecksumVerifierTest` & `MemeCaptionGeneratorTest` & `ModelManagerViewModelTest`: SHA-256 verification, low-memory/weak-Hindi fallback routing, and model lifecycle state transitions.
- `EncryptedPayloadCodecTest` & `GeminiResponseParserTest`: AES-GCM IV/ciphertext envelope checks and Gemini `generateContent` JSON parsing.
- `SubtitleTimelineTest` & `AnimatedGifEncoderTest`: Timed subtitle matching and GIF89a multi-frame LZW encoding.
- `StableDiffusionCodecTest`: Hugging Face Router & Automatic1111 JSON payload/response checks.

---

## Manual Test Steps (Device / Emulator)

1. **Templates & Search:** Open *Templates*, search `"chai"`, toggle Favorite, tap *Desi Chai & Quote Card* to open Editor.
2. **Hindi / Hinglish Text & Gestures:** Edit text with Devanagari keyboard (e.g., `"चाय और कोड — बेस्ट कॉम्बो!"`), switch fonts between *Mukta Bold*, *Kalam Hand*, and *Rozha Display*, adjust stroke width/color, drag near center to verify cyan snap guides, pinch/rotate, then tap **Undo** and **Redo**.
3. **Stickers & Layers:** Add a bundled sticker and import a gallery PNG sticker, flip horizontally, move layer up/down in *Layers*, lock a layer and verify it cannot be dragged.
4. **Edit History:** Tap the bookmark-snapshot icon in the Editor top bar, go back to *Projects*, open the project menu → *Edit History*, and restore an earlier revision.
5. **Export Presets:** Open *Export*, test *Instagram Portrait (4:5)* with *Fit (Blurred Bg)*, *YouTube Shorts (9:16)*, and *WhatsApp Sticker (512×512 WebP)* with transparent background; tap **Save Gallery** and verify in device Photos under `Pictures/AI Meme Factory`.
6. **ZIP Backup & Restore:** Tap the Archive icon in *Projects*, save `.zip` backup, delete a project, tap Unarchive and restore with *Keep Both*.
7. **Themes:** Switch between Light, Dark, and Dynamic Color in *Settings*.
8. **ML Kit OCR & Auto-Placement (Phase 2):** Open an image containing printed English or Hindi text, open the Editor **AI** tab, tap **Scan OCR + Tags**, then tap **Auto-Place Text** and verify captions move to clear areas.
9. **Model Manager & Resumable Download (Phase 2):** Open **Settings → Open AI Model Manager**, check live RAM/storage stats, start downloading `Q4_K_M`, tap **Pause / Cancel Download**, tap **Download** again to verify HTTP Range resume, verify SHA-256 completion badge, then tap **Load Model to RAM** / **Unload from RAM**.
10. **Batch AI Captions & Fallback (Phase 2):** In Editor **AI** tab, generate 5 captions in *English*, *Hinglish*, and *Hindi (देवनागरी)*, tap a suggestion to place it on canvas, and test **Fast Fallback** for low-memory behavior.
11. **Gemini Flash Vision (Phase 3):** In **Settings**, enter your Google AI Studio API key (stored encrypted via Android Keystore) and verify opt-in behavior; in Editor **AI** tab, tap **Ask Gemini Flash Vision**, confirm the privacy notice, and verify scene context + 5 captions return.
12. **Video & GIF Studio (Phase 3):** Open the **Video/GIF** tab, pick a video, adjust the trim slider, add a Hindi/English timed subtitle cue, tap **Save MP4** (verify in `Movies/AI Meme Factory`) and **Save GIF** (verify in `Pictures/AI Meme Factory`).
13. **Stable Diffusion Toggle (Phase 4):** Verify **SD Art** is hidden by default; enable **Experimental: Stable Diffusion** in **Settings**, configure either a Keystore-encrypted Hugging Face token or local Automatic1111 URL, open **SD Art**, generate an image, and verify it opens in the Meme Editor.

---

## Known Limitations & Performance Notes

- **Qwen2.5-1.5B Hindi & Hinglish Quality (Upfront Note):** A 1.5B-parameter quantized LLM is strong at short English punchlines, but noticeably weaker at idiomatic Hindi (Devanagari) grammar and Roman Hinglish phrasing. The app surfaces this honestly in the UI, uses constrained ChatML prompts + lower temperature (`0.65`) for Hindi/Hinglish, and automatically triggers `MemePromptBuilder.generateFallbackBatch` if a Devanagari request returns non-Devanagari output.
- **RAM & Storage on 8 GB Devices:** `Q4_K_M` (~1.04 GB on disk) requires ~1.9 GB free RAM when loaded via `mmap`. Unload the model in Model Manager when exporting heavy high-res images or switching apps, or use `Q2_K` (~718 MB) on tighter RAM budgets.
- **Bundled Templates:** Only original CC0 layouts are bundled due to copyright; users can import any custom meme image into *My Templates*.
- **Memory Management:** Imported photos are downsampled to `2048px` max edge and stickers to `1024px` max edge in app-private storage to stay well within 8 GB RAM budgets while preserving HD export sharpness.
- **Fonts:** *Anton* is Latin-only; when typing Devanagari with *Anton*, Android automatically falls back to the system Devanagari typeface—for consistent styling, use *Mukta*, *Poppins*, *Kalam*, *Hind*, or *Rozha One*.

---

## Third-Party Licenses

See [LICENSE](LICENSE) and [NOTICE](NOTICE) for full Apache-2.0, SIL OFL 1.1 (fonts), and CC0-1.0 notices.
