# Oculi — Build Status

Last updated: `2026-12-02T21:40:00Z`

| Slice | Scope | Status | Notes |
| --- | --- | --- | --- |
| **Slice 0** | Data, checklist validation, model export/quantization, Perch parity & headless split, PMTiles extract, HF Core Pack, `models_manifest.json`, `eval/report.md` | **Merged** | Core Pack uploaded to `Juangalle/oculi-models` @ `2748e56ba3`; BASIC = `252.0 MB`; PRO shipped = `True` |
| **Slice 1** | App skeleton, Android CI, downloader, tier selector, Diagnostics, multi-organ tree/plant Photo ID, ficha view | **Merged + Stitch UI Fidelity** | Stitch design system, CameraX live viewfinder, 66 real species photos + `media_credits.csv`, exact Catmull-Rom `BICUBIC` preprocessor, 66-class checklist softmax without distractor dilution (`90.0%` top-1 on 330-photo iNaturalist holdout) |
| **Slice 2** | Intent router, offline TTS, Gallery, MapLibre PMTiles offline map, eBird/DwC exports, "Enséñale a Oculi", `LICENSES.md` | **Merged** | Room DB + `CollectionViewModel`; eBird & DwC CSV exports; `IntentRouter` ES/EN + offline TTS/ASR; MapLibre `13.3.0` OpenGL PMTiles Day/Red-Night map (`10.7 MB`) + centered sighting pins; `PersonalPrototypeStore` kNN; `LICENSES.md` |
| **Slice 3** | Sound ID (birds, frogs, insects) + Red Night Mode | **Merged** | `OCPH v2` & `OCAP v1` parsers; 32 kHz mono polyphase DSP; `AudioRecord` + `.wav`/`.mp3`/`.m4a`/`.ogg`; live Stitch `SoundIdScreen` (no mid-word wraps at <=360dp); OLED Red Night Mode (theme, map, camera red filter); full `en-US` + `es-CO` Android Emulator E2E (`e2e.yml`) |
| **Slice 4** | Optional PRO LLM add-on (Gemma 4 E2B via LiteRT-LM) | Dormant | Only if explicitly requested |

## Autonomous Log (4-Day Mandate)

### Block 1 — Audio Screen Text Wrap Fix + `assertNoMidWordWraps` E2E (`fix/audio-text-wrap`, PR #14)
- **Merged:** PR #13 (`test/e2e-emulator` -> `main`, `054dee5`) + PR #14 (`fix/audio-text-wrap`).
- **Fixed:** `SoundIdScreen` header (`"Audio · Aves"`), `"Escuchar"` / `"Importar audio"`, and `"Ver ficha"` / `"Guardar"` now fit cleanly on single lines without mid-word breaks on 320–360 dp screens (`en-US` & `es-CO`), enforced in CI by `assertNoMidWordWraps()`.
- **Current Vision Holdout Metrics (`eval/holdout_manifest.csv`, N=330, 5 per species × 66, 0 overlap with app/train):**
  - `trees` (55): Top-1 `89.1%`, Top-3 `96.4%`, Mean Conf `56.2%`, False OOS `20.0%`
  - `birds` (180): Top-1 `90.0%`, Top-3 `96.1%`, Mean Conf `61.6%`, False OOS `7.2%`
  - `frogs` (45): Top-1 `88.9%`, Top-3 `97.8%`, Mean Conf `67.1%`, False OOS `37.8%`
  - `insects` (50): Top-1 `92.0%`, Top-3 `96.0%`, Mean Conf `77.0%`, False OOS `2.0%`
  - **All (330):** Top-1 **`90.0%`**, Top-3 **`96.4%`**, Mean Conf **`63.8%`**, False OOS **`12.7%`**
- **Open Issues:**
  - Worst 10 holdout species (`erythrina-poeppigiana`, `aglaiocercus-kingii`, `oophaga-anchicayensis` at 40% top-1; `baryphthengus-martii`, `todirostrum-cinereum`, `aglaiocercus-coelestis` at 60%; `leucostethus-fraterdanieli`, `zenaida-auriculata`, `pepsis`, `syagrus-sancona` at 80%) need additional iNaturalist training photos/prototypes.
  - Audio confidence on `Momotus aequatorialis` is `43%` (target: higher confidence + separate Xeno-canto audio holdout).
  - Memory (PSS) & per-step latency telemetry on 4 GB emulator profile not yet logged in E2E.
### Block 2 — Worst-10 Holdout Species Vision Training & Head Retraining (`feat/improve-worst10-vision`)
- **Root Cause:** 45/66 checklist species were previously in `zero_shot_only_slugs` (`< 5` training images) because `scripts/fetch_datasets.py` queried iNaturalist without `photo_license=cc0,cc-by`, discarding ~80% of returned observations, and lacked a global fallback for rare endemics.
- **Fixes:**
  - `scripts/fetch_datasets.py`: Added `photo_license="cc0,cc-by"` filter, Valle -> Colombia -> Global fallback, up to 3 photos/observation for low-count taxa (`< 15`), and strict exclusion of `eval/holdout_manifest.csv` and `data/media_credits.csv` (zero evaluation leakage). Harvested **2,386** verified photos (up from 954); species in the trained logistic head rose from **21/66** to **62/66**.
  - `scripts/train_vision_heads.py`: Added `class_weight="balanced"` to `LogisticRegression(C=4.0)` so rare species are not dominated by common classes.
- **Before -> After on Independent Holdout (`eval/holdout_manifest.csv`, N=330, 5 per species × 66, 0 overlap):**
  - `trees` (55): Top-1 `89.1% -> 98.2%` (+9.1%), Top-3 `96.4% -> 100.0%`
  - `birds` (180): Top-1 `90.0% -> 91.7%` (+1.7%), Top-3 `96.1% -> 97.2%`
  - `frogs` (45): Top-1 `88.9% -> 88.9%` (0 regression), Top-3 `97.8% -> 97.8%`
  - `insects` (50): Top-1 `92.0% -> 94.0%` (+2.0%), Top-3 `96.0% -> 96.0%`
  - **All (330):** Top-1 **`90.0% -> 92.7%`** (+2.7%), Top-3 **`96.4% -> 97.6%`** (+1.2%), Mean Conf `63.8% -> 62.5%`, False OOS `12.7% -> 12.7%`
- **Worst-10 Species Before -> After:**
  - `erythrina-poeppigiana`: Top-1 `40% -> 100%` (conf `32.4% -> 47.6%`)
  - `todirostrum-cinereum`: Top-1 `60% -> 100%` (conf `33.8% -> 46.3%`)
  - `aglaiocercus-coelestis`: Top-1 `60% -> 80%` (conf `43.8% -> 54.5%`)
  - `syagrus-sancona`: Top-1 `80% -> 100%`
  - `aglaiocercus-kingii`: `40% -> 40%` (conf `33.6% -> 40.0%`), `baryphthengus-martii`: `60% -> 60%` (conf `46.7% -> 51.8%`), `zenaida-auriculata`: `80% -> 80%` (conf `56.4% -> 71.6%`), `pepsis`: `80% -> 80%` (conf `61.5% -> 74.2%`), `oophaga-anchicayensis`: `40% -> 40%`, `leucostethus-fraterdanieli`: `80% -> 80%` (0 regressions).
- **Merged:** PR #15 (`feat/improve-worst10-vision` -> `main`, `bd11148`); initial `export-models.yml` run `46988761914` failed in Job 4 (`PRO Core Pack > 1 GB` due to `fp32` fallback), fixed in PR #18 & PR #19 and succeeded in run `47025280893`.

### Block 3 — Audio Confidence & Separate Xeno-canto Audio Holdout (`feat/improve-audio-holdout`)
- **Root Cause:** `scripts/fetch_datasets.py` queried Xeno-canto without license filters, so 228/235 audio rows were `cc-by-nc-sa`/`cc-by-nc` (`eval`) and 37/42 vocal taxa had 0 `train` clips (`momotus-aequatorialis` had 0 open-license train clips). Additionally, `scripts/export_audio.py` excluded birds from `audio_probes.bin` (`OCAP v1`), leaving `Momotus aequatorialis` diluted over 2,385 Colombia species (`43.4%` on `barranquero_test.wav` despite raw Perch logit `10.455`).
- **Fixes:**
  - `eval/audio_holdout_manifest.csv`: Created separate 70-clip Xeno-canto Colombia bird audio holdout across 34 species (including 6 `Momotus aequatorialis` Colombia recordings, strictly disjoint from training).
  - `scripts/fetch_datasets.py`: Added Xeno-canto `lic:BY-SA`/`BY`/`CC0` queries (+ global fallback) and strict exclusion of `eval/audio_holdout_manifest.csv`.
  - `scripts/export_audio.py`: Enabled checklist birds (`>= 3` training windows) in `audio_probes.bin` with `class_weight="balanced"`.
  - `PerchAudioClassifier.kt`: Guarded bird probe blending by top-3 Perch Colombia head agreement so `OCAP v1` calibrates confidence without overriding Perch's 2,385-species ranking.
- **Audio Holdout Baseline (`eval/audio_holdout_manifest.csv`, N=70 across 34 bird species):**
  - All (70): Top-1 `85.7%`, Top-3 `91.4%`, Mean Conf `56.2%`
  - `momotus-aequatorialis` (6): Top-1 `100.0%` (6/6), Mean Conf `61.5%` (range `41.3%–75.7%`; `barranquero_test.wav` = `43.5%` pre-probe)
- **Merged:** PR #16 (`feat/improve-audio-holdout` -> `main`, `cbdfdeb`).

### Block 4 — 4 GB Emulator Memory (PSS) & Per-Step Latency Telemetry (`feat/e2e-memory-latency-telemetry`)
Measured in CI on `reactivecircus/android-emulator-runner@v2` (`API 34`, `x86_64`, `ram-size: 4096M`, `heap-size: 512M`) via `OculiE2ETest.recordTelemetry` (`Debug.MemoryInfo.totalPss` + `SystemClock.elapsedRealtime()`):

| Step | Latency (`en-US` / `es-CO`) | PSS (`en-US` / `es-CO`) | Native Heap (`en-US`) |
| --- | --- | --- | --- |
| `onboarding_core_pack` | `57.3 s` / `34.8 s` | `213.4 MB` / `209.3 MB` | `38.3 MB` |
| `map_km18_tiles` | `4.3 s` / `4.2 s` | `216.3 MB` / `212.5 MB` | `41.1 MB` |
| `photo_id_guayacan` | `21.6 s` / `12.1 s` | `564.9 MB` / `570.1 MB` | `364.0 MB` |
| `ficha_qa` | `2.8 s` / `2.3 s` | `570.4 MB` / `565.8 MB` | `366.7 MB` |
| `collection_and_map_pin` | `4.6 s` / `4.4 s` | `584.2 MB` / `583.9 MB` | `380.2 MB` |
| `audio_id_barranquero` | `15.7 s` / `9.8 s` | `397.0 MB` / `391.0 MB` | `90.4 MB` |
| `red_night_mode` | `5.9 s` / `6.0 s` | `398.8 MB` / `395.8 MB` | `93.6 MB` |

- **Peak PSS:** **`584.2 MB`** (well within the 4 GB device budget; `ModelManager` single-session rule confirmed by native heap dropping from `380.2 MB` -> `90.4 MB` when switching from BioCAP to Perch).

### Core Pack Republication & Node 24 CI Update (`PR #18`, `PR #19`, `PR #20`)
- **CI Fixes (`PR #18`, `PR #19`):** Updated `retrain_heads_incremental.py` to reuse the existing SHA-pinned ONNX backbones from `Juangalle/oculi-models` (keeping `vision_pro_fp16.onnx` at `580.16 MB` and PRO total at `987.15 MB < 1 GB`), updated GitHub Actions to Node 24-compatible versions (`checkout@v5`, `setup-java@v5`, `setup-python@v6`, `upload-artifact@v5`, `download-artifact@v5`, `github-script@v8`), and added `verifyDownloadedModelsMatchManifest()` in `OculiE2ETest.kt` to assert SHA-256 parity on the emulator.
- **Published Core Pack (`export-models.yml` run `47025280893`, `PR #20`):**
  - **HF Revision:** `Juangalle/oculi-models` @ `9b87582e3e6b56c2d56c9b013b77521c9b1418df`
  - **Sizes:** BASIC = `252.13 MB` (`<= 300 MB`), PRO = `987.15 MB` (`< 1000 MB`)
  - **Updated Heads:** `vision_head_basic.bin` (`64,784 B`, 62/66 clases, SHA `3173afa36b7ac5a3...`), `vision_head_pro.bin` (`97,040 B`, SHA `2354c789d6641b29...`), `audio_probes.bin` (`67,686 B`, 22 clases incluyendo 19 aves, SHA `2266a640016808b8...`)
  - **Verified on Emulator (`e2e.yml` run `47036254513`):** `OculiManifestCheck` confirmó coincidencia exacta de SHA-256 en el emulador (`en-US` y `es-CO`) para `vision_head_basic` y `audio_local_probes`; `Guayacán amarillo` = **`62% Identificado`** (con 62/66 especies en cabeza); `Barranquero andino` = **`43% Cantando`** (`momotus-aequatorialis` no alcanzó `>= 3` grabaciones CC0/CC-BY/CC-BY-SA en Xeno-canto por predominio de `CC-BY-NC-SA`, por lo que usa `perch_colombia_head.bin`); **Peak PSS = `586.5 MB`**.

### Block A — Latencia: XNNPACK + Precarga + Caché de Cabezas (`perf/latency-prewarm-xnnpack`, `PR #21`)
- **Optimizaciones:** `ExecutionProviderMode.XNNPACK` por defecto (con opción `NNAPI` y fallback seguro a `XNNPACK`/`CPU`), hilos dinámicos (`availableProcessors().coerceIn(2, 6)`), caché en RAM de cabezas/embeddings (`OculiApp`) para evitar re-parsear `perch_colombia_head.bin` (29 MB) en cada llamada, y precarga en segundo plano (`ModelManager.prewarm`) manteniendo estrictamente 1 sesión ONNX en RAM.
- **Antes (CPU frío) → Después (`XNNPACK` + precarga + caché, `e2e.yml` run `47111999723`, emulador API 34 `x86_64` 4 GB):**

| Flujo | Antes (CPU frío) | Después (`load_ms`) | Después (`preprocess/decode`) | Después (`ort_ms`) | Después (`head_ms`) | Total en caliente (`< meta`) |
| --- | --- | --- | --- | --- | --- | --- |
| **Foto (`vision_basic_fp16`)** | `12.1–21.6 s` | `0 ms` (precargado; `1.5–3.2 s` si compite con apertura) | `211–289 ms` | `686–2003 ms` | `60–113 ms` | **`0.96–2.40 s`** (`< 3.0 s` ✅) |
| **Audio ventana 5 s (`perch_v2_headless`)** | `9.8–15.7 s` | `0 ms` (`warm=true` ✅) | `170–174 ms` | **`567–576 ms`** | `~3.5 s` (`OCPH 2,385×4`) | **Ventana ORT `0.57 s`** (`< 1.5 s` ✅) |

- **Peak PSS (`XNNPACK`):** `942.2 MB` (vs `586.5 MB` en CPU; dentro del presupuesto `< 1500 MB` en perfil 4 GB).

### Block B — Cobertura 66/66 y Calibración de Temperatura (`feat/coverage-66-and-temp-calib`)
- **4 especies que faltaban (`zero_shot_only`):** `oophaga-lehmanni` (`0` train), `craugastor-raniformis` (`0` train), `oophaga-anchicayensis` (`3` train), `leucostethus-fraterdanieli` (`3` train). Cuando aparecía una de ellas en la app, `VisionClassifier` omitía la cabeza logística y usaba **100% `zs_66` zero-shot** (en lugar de `0.65 * head + 0.35 * zs_66`).
- **Cobertura 66/66 sin tocar el holdout:** Se añadió fallback en `scripts/fetch_datasets.py` a **GBIF (`HUMAN_OBSERVATION`, `CC0`/`CC-BY`, con sinónimos)** y **Wikimedia Commons (`CC0`/`CC-BY`)** excluyendo `eval/holdout_manifest.csv` y `data/media_credits.csv` → `2,448` imágenes verificadas, **66/66 especies con `>= 5` fotos de entrenamiento** (`oophaga-lehmanni = 8`, `oophaga-anchicayensis = 8`, `craugastor-raniformis = 6`, `leucostethus-fraterdanieli = 6`).
- **Por qué Guayacán bajó `72% -> 62%` y calibración por temperatura:** Antes `handroanthus-chrysanthus` no estaba en la cabeza de 21 clases (usaba 100% `zs_66 = 72%`); al entrar en la cabeza de 62 clases con `T = 1.000` (porque `L-BFGS-B` en `fit_temperature` se estancaba en `T = 1.0`), la mezcla `0.65 * head + 0.35 * zs_66` bajó a `62%` aunque `trees` subió `89.1% -> 98.2%` Top-1. Corrigiendo `fit_temperature` con búsqueda 1D en `[0.75..1.15]` (evitando `T < 0.75` que degrada Top-1 al aplastar `zs_66`), en `eval/holdout_manifest.csv` (`T = 0.85`): **ALL Top-1 `92.7% -> 93.0%`**, Top-3 `97.6%`, Confianza media `62.5% -> 68.7%`, `trees` Top-1 `98.2%` (conf `53.3% -> 60.3%`).

### Block C — Audio Barranquero (`43%`) & Decisión Resuelta
- **Política inicial:** Inicialmente no se incluían grabaciones `NC` en el Core Pack, por lo que `Momotus aequatorialis` no alcanzaba `>= 3` clips abiertos y dependía únicamente de `perch_colombia_head.bin`.
- **Decisión cerrada (Block F):** El usuario autorizó el uso de grabaciones `CC BY-NC` y `CC BY-NC-SA` de Xeno-canto para distribución gratuita y no comercial (sin anuncios ni pagos, excluyendo cualquier licencia `ND`), mantenidas por separado en `audio_nc/` y `shared/audio_probes_nc.bin` (`license=CC-BY-NC-SA`). Ver **Block F**.
- **Slice 4:** Sigue **Dormant** según `docs/PLAN.md` hasta que el usuario lo solicite explícitamente.

### Publicación Core Pack 66/66 (`export-models.yml` run `47122335255`, `PR #23`)
- **Hugging Face Core Pack (`Juangalle/oculi-models`):** Commit [`e37d77b0687b5251f163ecd26b9d53ea948eab28`](https://huggingface.co/Juangalle/oculi-models/commit/e37d77b0687b5251f163ecd26b9d53ea948eab28) (`BASIC = 252.13 MB`, `PRO = 987.16 MB`).
- **Cabezas actualizadas en `app/src/main/assets/models_manifest.json`:** `vision_head_basic` (SHA `ec0649339a20cc14...`), `vision_head_pro` (SHA `728ec77e1803...`), `audio_local_probes` (SHA `f9c54cd7a1f2d5fe...`).
- **Verificación E2E en emulador (`e2e.yml` run `47151183509`, `en-US` y `es-CO`):**
  - `OculiManifestCheck` confirmó coincidencia exacta de SHA-256 contra `e37d77b0687b5251f163ecd26b9d53ea948eab28` para `vision_head_basic` y `audio_local_probes`.
  - **Guayacán amarillo (`Handroanthus chrysanthus`):** **`78% Identificado`** (subió desde `62%` tras calibración de temperatura y cobertura 66/66).
  - **Barranquero andino (`Momotus aequatorialis`):** **`43% Cantando`** (`Perch 562–664 ms/ventana`, `audio_file = 796–902 ms`).

### Block D — Cabeza ProtoPNet de Audio en ONNX (`OCPH v2`) + Estabilidad 4 GB (`perf/audio-head-and-mem-e2e`, `PR #24`)
- **Optimizaciones:**
  - [`ProtopnetOnnxBuilder.kt`](file:///home/antigravity/gallelab/oculi/app/src/main/java/org/gallelab/oculi/ml/ProtopnetOnnxBuilder.kt) convierte en streaming (`< 1 MB` heap Java) la cabeza `OCPH v2` (`2,385×4`) en un grafo ONNX opset 13 (`L2Norm -> Transpose -> MatMul -> ReduceMax -> Reshape -> Mul -> ReduceSum -> Add`) ejecutado con **XNNPACK**, liberando los `58.6 MB` de `prototypes` en heap Java.
  - [`OrtSessionHandle.kt`](file:///home/antigravity/gallelab/oculi/app/src/main/java/org/gallelab/oculi/ml/OrtSessionHandle.kt): `session.intra_op.allow_spinning = 0` en XNNPACK para evitar contención entre el threadpool de ORT y el de XNNPACK.
  - [`ModelManager.kt`](file:///home/antigravity/gallelab/oculi/app/src/main/java/org/gallelab/oculi/ml/ModelManager.kt) + [`OculiApp.kt`](file:///home/antigravity/gallelab/oculi/app/src/main/java/org/gallelab/oculi/OculiApp.kt): precarga conjunta de `perch_v2_headless.onnx` y `protopnet_head_v3.onnx`, descargando ambos al cambiar a Visión.
- **Paridad `OCPH v2` (Kotlin vs ONNX XNNPACK, `e2e.yml` run `47171967978`):** `classes=2,385`, `protos=4`, `kotlin_ms = 3,450–3,456 ms` → **`onnx_xnnpack_ms = 95–104 ms`**, **`max_abs_diff = 2.15e-6`** (`< 1e-3` ✅); Barranquero `43% Cantando` sin pérdida de accuracy.
- **Tabla End-to-End Real (emulador API 34 `x86_64` 4 GB):**

| Flujo | Antes (CPU frío) | PR #21 (Kotlin `OCPH`) | Después (`PR #24`, ONNX XNNPACK) | Meta |
| --- | --- | --- | --- | --- |
| **Foto (`vision_basic_fp16`, caliente)** | `12.1–21.6 s` | `0.96–2.40 s` | `0.96–2.58 s` (`preprocess=195 ms`, `ort=824 ms`, `head=46 ms`) | `< 3.0 s` ✅ |
| **Audio ventana 5 s (`perch_v2_headless` + `OCPH v2`)** | `9.8–15.7 s` | `4.4–5.4 s` (`ort=0.57 s`, `head=3.5–4.5 s`) | **`0.47 s`** (`decode=164 ms`, `load=0 ms`, `ort=201 ms`, `head=100 ms`) | **`< 1.5 s` ✅** |

- **Estabilidad de Memoria en perfil 4 GB (`OculiTelemetry`, alternando Foto → Mapa → Audio ×2):**
  - Pico en Foto (`XNNPACK`): `936.5 MB` PSS; alternando Foto → Mapa → Audio se mantuvo estable entre **`699.5–768.3 MB` PSS** (`< 1500 MB` presupuesto, sin OOM ni cierres).

### Block E — Candidata `v0.1.0` (`release/v0.1.0`, `PR #25`)
- **Holdout completo de audio (`eval/audio_holdout_manifest.csv`, `N=70` clips):**
  - **Referencia Kotlin (`compute_protopnet_logits`):** Top-1 `82.9%` (`58/70`), Top-3 `88.6%` (`62/70`), Confianza media `60.8%`.
  - **Grafo ONNX (`OCPH v2`):** Top-1 **`82.9%` (`58/70`)**, Top-3 **`88.6%` (`62/70`)**, Confianza media **`60.8%`**, error máximo en todas las ventanas = **`4.77e-6`** (`< 1e-3`).
- **Build Release (`v0.1.0`, `versionCode=1`):** `isMinifyEnabled = true`, `isShrinkResources = true`, reglas R8/ProGuard completas en [`app/proguard-rules.pro`](file:///home/antigravity/gallelab/oculi/app/proguard-rules.pro), keystore de lanzamiento guardado solo en GitHub Secrets (`RELEASE_KEYSTORE_*`), y workflow [`.github/workflows/release.yml`](file:///home/antigravity/gallelab/oculi/.github/workflows/release.yml) con notas en español.
- **E2E completo sobre el APK `release` minificado (`e2e.yml` run `47204293699`, `en-US` y `es-CO`):**
  - **Arranque en frío y precarga (`OculiColdStart`):** `first_ui_ms = 1,415 ms` (`1.42 s`); navegación Ajustes → Acerca de → Identificar durante `prewarmVision` en segundo plano = **`618–644 ms`** (`prewarm_blocked_ui = false`).
  - **Latencia End-to-End en `release`:** Audio **`212 ms` (`0.21 s`)** (`decode=84 ms`, `ort=110 ms`, `head=18 ms`); Visión fría `2,728 ms` (`load=1,850 ms`, `preprocess=156 ms`, `ort=701 ms`, `head=21 ms`); paridad `OCPH v2` `kotlin=3,605 ms` → `onnx_xnnpack=16–19 ms` (`max_abs_diff = 2.15e-6`).
  - **Memoria 4 GB (`release`):** pico `801.5 MB` PSS; alternando Foto → Mapa → Audio ×2 estable en `554.9–640.1 MB` PSS.
- **Pantalla «Acerca de» ([`AboutScreen.kt`](file:///home/antigravity/gallelab/oculi/app/src/main/java/org/gallelab/oculi/ui/settings/AboutScreen.kt)):** muestra versión `0.1.0 (build 1)`, licencias desde `LICENSES.md` y créditos de las 66 especies desde `media_credits.csv` (verificado en `13_about_screen.png`).
- **Decisión pendiente (Google Play):** Publicar en Google Play cuesta US\$25 (cuenta personal) y requiere prueba cerrada con 12 testers durante 14 días; por ahora se distribuye mediante el APK firmado de GitHub Release `v0.1.0`.

### Block F — Sondas de Audio No Comerciales (`CC BY-NC` / `CC BY-NC-SA`) + Notas `v0.1.0` (`feat/nc-audio-probes`, `PR #26`)
- **Separación estricta y cumplimiento de licencias:**
  - `scripts/fetch_datasets.py`: las grabaciones `CC-BY-NC` y `CC-BY-NC-SA` se descargan en `eval/raw_media/audio_nc/` (y `data/audio_nc/`), completamente separadas de `audio/` (`CC0` / `CC-BY` / `CC-BY-SA`), excluyendo toda licencia `ND` (`0` clips ND) y manteniendo exclusión estricta por `XC ID` respecto a `eval/audio_holdout_manifest.csv` (`0` solapamiento).
  - `scripts/export_audio.py` + `scripts/publish_core_pack.py`: `shared/audio_probes.bin` (`67,686 B`, `21` taxones + ruido, `license=Apache-2.0`) se entrena únicamente con datos abiertos; las sondas entrenadas con NC se exportan aparte en `shared/audio_probes_nc.bin` (`132,282 B`, `42` taxones incluyendo `Momotus aequatorialis`, `Baryphthengus martii`, `Aglaiocercus kingii`, `Aglaiocercus coelestis`, `Chlorochrysa nitidissima`, ranas e insectos, `license=CC-BY-NC-SA` en `app/src/main/assets/models_manifest.json`), publicadas en `Juangalle/oculi-models` @ [`cb1f4281ccfd544a17f32a31fc859e3fd4dcd454`](https://huggingface.co/Juangalle/oculi-models/commit/cb1f4281ccfd544a17f32a31fc859e3fd4dcd454) (`export-models.yml` run `47209628298`).
  - `PerchAudioClassifier.kt` + `OculiApp.kt`: carga opcional de `audio_local_probes_nc`; si algún día Oculi pasa a ser comercial, basta quitar `audio_local_probes_nc` del manifest/pack.
- **Créditos completos y aviso no comercial:**
  - [`data/audio_credits.csv`](file:///home/antigravity/gallelab/oculi/data/audio_credits.csv): **464** grabaciones (`391` NC + `73` abiertas) con `taxon_slug`, `scientific_name`, `record_id`, `source`, `license`, `author`, `url`, `is_nc`, empaquetadas en assets junto a [`data/media_credits.csv`](file:///home/antigravity/gallelab/oculi/data/media_credits.csv).
  - [`AboutScreen.kt`](file:///home/antigravity/gallelab/oculi/app/src/main/java/org/gallelab/oculi/ui/settings/AboutScreen.kt) y [`LICENSES.md`](file:///home/antigravity/gallelab/oculi/LICENSES.md): muestran aviso explícito de uso no comercial (`CC BY-NC` / `CC BY-NC-SA`, sin anuncios ni pagos) y nueva pestaña `Audios (464)`.
- **Holdout independiente de audio (`eval/audio_holdout_manifest.csv`, `N=70` clips, 0 fuga):**

| Subconjunto | Antes (`audio_probes.bin` abierto, 21 taxones) | Después (`+ audio_probes_nc.bin`, 42 taxones) | Delta |
| --- | --- | --- | --- |
| **Todos (`N=70`)** | Top-1 `81.4%` (`57/70`), Top-3 `90.0%` (`63/70`), Conf `58.1%` | **Top-1 `87.1%` (`61/70`), Top-3 `91.4%` (`64/70`), Conf `68.6%`** | **+5.7 pp Top-1, +10.5 pp Conf** |
| **21 taxones añadidos por NC (`N=33`)** | Top-1 `75.8%` (`25/33`), Top-3 `87.9%` (`29/33`), Conf `54.5%` | **Top-1 `87.9%` (`29/33`), Top-3 `87.9%` (`29/33`), Conf `67.5%`** | **+12.1 pp Top-1, +13.0 pp Conf** |
| **Barranquero (`Momotus aequatorialis`, `N=6`)** | Top-1 `100.0%` (`6/6`), Top-3 `100.0%` (`6/6`), Conf `62.5%` | **Top-1 `100.0%` (`6/6`), Top-3 `100.0%` (`6/6`), Conf `68.3%`** | **+5.8 pp Conf** |

- **Distribución `v0.1.0`:** Notas del release [`v0.1.0`](https://github.com/gallelab/oculi/releases/tag/v0.1.0) y [`.github/workflows/release.yml`](file:///home/antigravity/gallelab/oculi/.github/workflows/release.yml) actualizadas con guía paso a paso en español para instalar el APK firmado en Android.
- **Decisión pendiente (Google Play):** Cuenta personal US\$25 + prueba cerrada con 12 testers durante 14 días (mientras tanto, distribución gratuita por GitHub Release `v0.1.0`).

