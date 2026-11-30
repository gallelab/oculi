# Oculi — Implementation Plan (v2 + Amendments v2.1, Approved)

100% offline Android field guide for Cali, Km 18, Farallones de Cali, Dagua, and San Cipriano (Valle del Cauca, Colombia) covering birds, frogs, insects, and iconic trees/plants. UI in Spanish (`es-CO`) with English (`en`) string resources.

---

## 0. Approved Decisions & Operating Rules

1. **Zero Local Heavy Compute**: Never run Gradle, Android builds, emulators, Kotlin/Gradle language servers, or heavy Python (`torch`, `tensorflow`, `open_clip`, `onnxruntime`) locally. All builds, tests, validations, trainings, and model exports run in GitHub Actions on `gallelab/oculi`.
2. **Build-Verify Loop**: `git commit` → `git push` → `gh run watch --exit-status` → on failure `gh run view --log-failed`, fix, repeat.
3. **Slice Gate**: Stop at the end of every slice, update `docs/STATUS.md`, provide exact test instructions (or review report for Slice 0), and wait for explicit approval before starting the next slice.
4. **Hugging Face Core Pack Repo**: `gallelab/oculi-models` (public model repository, created automatically in CI via `huggingface_hub.create_repo("gallelab/oculi-models", repo_type="model", private=False, exist_ok=True)`). Core Pack artifacts are re-hosted there with `LICENSE` and `NOTICE` files and pinned by 40-character commit SHA in `models_manifest.json`.
5. **CI Secrets (Slice 0)**: `HF_TOKEN`, `KAGGLE_USERNAME`, `KAGGLE_KEY`, and `XENO_CANTO_API_KEY`. Do not trigger `export-models.yml` until confirmed set.
6. **MapLibre Artifact (Slice 2)**: Use `org.maplibre.gl:android-sdk` (Vulkan, `>= 13.3.0`), declared in a single `gradle/libs.versions.toml` entry so switching to `org.maplibre.gl:android-sdk-opengl` is a one-line change if needed on Samsung Galaxy S24 FE (Exynos 2400e / Xclipse 940).
7. **Offline Map Bbox**: `[-77.00, 3.15, -76.35, 3.90]` (Cali + Farallones de Cali + Km 18 + Dagua + San Cipriano), `maxzoom=15`. Report the exact PMTiles byte size in `eval/report.md`; if it breaks the `<= 300 MB` BASIC Core Pack budget, propose `maxzoom=14` outside Cali.
8. **Seed Media & Automatic Head Retraining**: Slice 0 starts with open-licensed iNaturalist/GBIF and Xeno-canto datasets (`CC0`/`CC-BY` for photos; `CC0`/`CC-BY`/`CC-BY-SA` for audio; `NC` strictly evaluation-only). User field media will arrive later under `data/photos/<slug>/` and `data/audio/<slug>/` (up-weighted during training); CI automatically retrains local vision/audio heads whenever `data/photos/**` or `data/audio/**` changes.
9. **Evidence-Backed Checklist**: `data/checklist_valle.csv` includes `occurrence_evidence` (count of research-grade GBIF/iNaturalist records inside `[-77.00, 3.15, -76.35, 3.90]`, plus nearest record coordinates/distance if zero) and flags any taxon with `< 5` records for manual review. Uses current taxonomy (e.g., `Rhinella horribilis` rather than `R. marina`; `Dendrobates`/`Oophaga` included only when bbox occurrence evidence supports it; `Andinobates bombetes` explicitly evaluated).
10. **eBird Export Schema**: Download the official eBird Record Format (Extended) template and derive exact column order from it dynamically—never hardcode a column count.

---

## 1. Architecture & Runtime Guardrails

- **Target Hardware & SDK**: `arm64-v8a` only (`abiFilters`), `minSdk = 26`, `targetSdk` = latest stable, 16 KB ELF/ZIP alignment enforced in CI (`zipalign -c -P 16` + `llvm-readelf -l`). Never bundle model weights in the APK.
- **Tiers (v2.1 §12.1)**:
  - **BASIC (`>= 4 GB` RAM, pack `<= 300 MB` including map)**: Photo = `imageomics/biocap` (ViT-B/16, MIT, INT8 dynamic weight-only per-channel); Sound = Perch 2.0 headless (`perch_v2_headless.onnx` + Colombia/confuser/FSD50K linear subset rows + local logistic probes); Q&A = deterministic ES/EN intent router.
  - **PRO (`>= 8 GB` RAM, pack `< 1 GB`, shipped only if Slice 0 shows clear gains over BASIC)**: Photo = `imageomics/bioclip-2` (ViT-L/14, MIT, smallest variant with cosine `>= 0.98` vs FP32 and identical top-1); Sound = full Perch 2.0 ONNX + local logistic probes; Q&A = deterministic router (optional Gemma add-on dormant until Slice 4).
  - Never mix embeddings, heads, prototypes, or thresholds across tiers.
- **Forbidden Dependencies**: `org.tensorflow:tensorflow-lite*`, `com.google.ai.edge.litert:litert*`, `com.google.mediapipe:tasks-genai`, any cloud/Gemini SDK, and any analytics SDK. Do not add `litertlm-android` unless Slice 4 is explicitly requested. Never use `pickFirst`/`pickFirsts` to mask duplicate `.so` libraries.
- **Strict `ModelManager`**: Single-thread coroutine dispatcher + `Mutex`, at most one model session in RAM (`close()` before loading another), ONNX Runtime CPU memory arena disabled (`setCpuMemArena(false)`), cancellation-safe lifecycle.

---

## 2. Five-Slice Roadmap (Amendments v2.1 §12.5)

### Slice 0 — Data + Models (Python in CI, Zero Android Code)
- Evidence-validated `data/checklist_valle.csv` (~60 taxa across Cali, Km 18, Farallones, Dagua, San Cipriano) + `data/taxonomy_synonyms.csv` + 5 empty `data/species/<slug>.md` templates (`status: borrador`, `TODO` placeholders, including `## Floración/fructificación` on plants; zero AI-written natural-history prose).
- Open-licensed dataset harvester + license/attribution manifests (`eval/manifests/`); zero-shot plant organ auto-tagger (`leaf`, `flower`, `fruit`, `bark`, `whole_plant`) with spot-check sample.
- Vision export, quantization, and embedding cache (`imageomics/biocap` ViT-B/16 projector vs. pre-projection ablation; `imageomics/bioclip-2` ViT-L/14 FP32/FP16/INT8 parity; `facebook/dinov2-small` eval-only baseline); temperature-scaled multinomial logistic regression heads with `"otros"` + FP16 zero-shot checklist & ~1,000 distractor text embeddings (`< 2 MB`/tier).
- Audio parity (`justinchuby/Perch-onnx` vs. Google `perch_v2_cpu` via `kagglehub` using exact `perch-hoplite` 32 kHz polyphase + `0.25` peak norm); numerical verification of Perch headless linear layer + `perch_colombia_head.bin` export; strict `assets/perch_map.bin` (`int16`) builder; local logistic audio probes (`frogs`, `insects`, `"ruido/otros"`).
- Protomaps v4 `pmtiles extract` for `[-77.00, 3.15, -76.35, 3.90]` (`maxzoom=15`, plus `maxzoom=14` outside Cali budget analysis) + OFL font glyphs + light & dark/red night sprites.
- Official eBird Record Format (Extended) template schema extractor (`data/ebird_record_format_extended_columns.json`).
- Golden test image + `.wav` + expected tensors/embeddings/top-1 per tier.
- `.github/workflows/export-models.yml` (`workflow_dispatch` + automatic `retrain-heads` mode on `data/photos/**` and `data/audio/**` pushes) uploading Core Pack + `LICENSE`/`NOTICE` to `gallelab/oculi-models` and opening a PR with `models_manifest.json`, `thresholds.json`, binary maps, golden vectors, and `eval/report.md`.

### Slice 1 — App Skeleton + CI + Downloader + Tier Selection + Diagnostics + Photo ID (Trees/Plants Multi-Organ First) + Ficha View
- `.github/workflows/build-apk.yml` (JDK 17, `gradle/actions/setup-gradle` pinned version, `testDebugUnitTest lintDebug assembleDebug`, forbidden-dep check, duplicate `.so` check, 16 KB alignment check, `APK_MAX_MB` gate, fixed debug keystore signing, rolling `"nightly"` GitHub Release).
- First-run tier selector (`totalMem` + ORT micro-benchmark; Settings override), `ModelSource` / `HuggingFaceSource` (HTTP `Range` resume, fresh `/resolve/<revision>/` request on every resume, streaming SHA-256, `.part` atomic rename into `noBackupFilesDir`), WorkManager `dataSync` foreground worker (`UNMETERED` + `StorageNotLow` + `StatFs` check).
- Strict `ModelManager` + Diagnostics screen (load/inference ms, CPU vs. XNNPACK EP benchmark, total + graphics PSS, 5-cycle load/unload stress test, on-device golden vector self-tests).
- Photo ID (`VisionEncoder` interface, head + zero-shot blend, `<5` training images zero-shot fallback, open-set `"otros"`/distractor gate, threshold + margin gate, `rank=genus` reporting, up-to-4-photo multi-organ log-probability fusion for plants/trees) + Compose Ficha renderer (`borrador` / missing `.md` gate) + JVM unit tests.

### Slice 2 — Intent Router + TTS + Gallery + Offline Map + Exports + "Enséñale a Oculi" + `LICENSES.md`
- Deterministic ES/EN intent router + safety pre-filter (`## Seguridad` verbatim or exact `"No tengo ese dato confirmado en mi guía offline."`), editable on-device `SpeechRecognizer` input, offline `TextToSpeech` (`es-CO` → `es-US` → `es` + missing voice install guide).
- `"Enséñale a Oculi"` per-tier personal prototype embeddings + calibrated cosine-kNN score + exportable training bundle.
- Room sightings DB + Collection gallery + MapLibre offline PMTiles map (`pmtiles://file://`, local glyphs/sprites, light + night styles, sighting pins, permanent `"© OpenStreetMap contributors"`).
- Dynamic template-derived headerless eBird Record Format (Extended) CSV export (`<= 1 MB`/file, `Incidental`, `"ID asistida por IA (Oculi)"`) + Darwin Core CSV export for non-birds + source-verified `LICENSES.md` + JVM unit tests.

### Slice 3 — Sound ID (Birds, Frogs, Insects) + Red Night Mode
- `AudioRecord` (`UNPROCESSED` preferred, fallback `VOICE_RECOGNITION`) + `.wav` import; Kotlin `perch-hoplite` polyphase 32 kHz resampler + 5 s / 2.5 s hop framing + mean removal & `0.25` peak scaling verified against Slice 0 golden vectors.
- Tiered Perch inference (BASIC headless + Colombia subset softmax + local probes; PRO full 14,795-class softmax + local probes), max window aggregation, unmapped/`"ruido/otros"` open-set notice, `sound_supported=false` `"Este sonido no está en el modelo"` handling.
- Full Red Night Mode (Compose red/black theme, red `ColorMatrix` over CameraX preview & images, reduced screen brightness, MapLibre red night map style).

### Slice 4 — Optional PRO LLM Add-On (Dormant — Only If Requested)
- `litertlm-android` (pinned post-`9c8ae4e0` / `#3862`), on-demand `gemma-4-E2B-it.litertlm` download, OpenCL optional `<uses-native-library>`, `ModelManager` exclusivity + camera-open block + CPU default + one-time GPU init+first-token probe (`force_cpu=true` fallback), single-ficha JSON `{"answer","quote"}` + verbatim quote check + `"Reportar respuesta"` button + JVM fake-LLM tests + Linux `workflow_dispatch` adversarial eval.
