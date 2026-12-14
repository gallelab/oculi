# Oculi — Offline Biodiversity Field Guide (Valle del Cauca / Km 18)

**Oculi** is an open-source, offline-first Android biodiversity field guide and monitoring tool built for the cloud forests of **Valle del Cauca / Km 18 (Farallones de Cali, Colombia)**. It runs quantized computer-vision and bioacoustics models locally on-device—alongside offline vector maps, ecological species sheets, and scientific data exports—with **zero network dependency** in the field, **no ads**, and **no telemetry**.

- **Latest Signed Release (`v0.1.0`):** [`oculi-v0.1.0-arm64-v8a-release.apk`](https://github.com/gallelab/oculi/releases/tag/v0.1.0)
- **Model & Map Core Pack:** [`Juangalle/oculi-models`](https://huggingface.co/Juangalle/oculi-models) (`cb1f428`)
- **Build Status & Engineering Log:** [`docs/STATUS.md`](docs/STATUS.md)
- **Model Parity & Evaluation Report:** [`eval/report.md`](eval/report.md)

---

## Key Capabilities

1. **Live Camera & Multi-Organ Vision ID (`66/66` species)**
   - Live **CameraX** viewfinder with plant organ selector, multi-photo log-probability fusion, and on-device kNN personal prototyping (`PersonalPrototypeStore`).
   - **BASIC (`252.26 MB` total pack):** `imageomics/biocap` FP16 ONNX (`164.73 MB`) + calibrated 66-class logistic head (`vision_head_basic.bin`).
   - **PRO (`987.29 MB` total pack):** `imageomics/bioclip-2` FP16 ONNX (`580.16 MB`) + `vision_head_pro.bin`.
   - Exact OpenCLIP shortest-edge Catmull-Rom bicubic preprocessor (`ClipImagePreprocessor`) matching Python golden vectors.

2. **Real-Time Bioacoustics (`Perch 2.0` + `OCPH v2` ONNX + Local Probes)**
   - Captures live 32 kHz mono audio (`AudioRecord`) or imports `.wav`/`.mp3`/`.m4a`/`.ogg` clips.
   - Executes `perch_v2_headless.onnx` (`47.16 MB`) + streaming-built **ONNX opset 13 ProtoPNet Colombia head** (`ProtopnetOnnxBuilder`, `2,385 × 4` prototypes) on **XNNPACK**, plus linear local probes (`audio_probes.bin` open-licensed + optional `audio_probes_nc.bin` `CC-BY-NC-SA` strictly separated).

3. **Offline Vector Maps (`MapLibre 13.3.0` + `PMTiles`)**
   - Self-contained `cali_valle.pmtiles` (`10.70 MB`, Protomaps v4 `maxzoom=15`) covering Cali, Km 18, Farallones, Dagua, and San Cipriano with local glyphs and sprites.
   - Displays saved Room database sightings as centered map pins.

4. **Field Sheets, Offline Q&A & Scientific Exports**
   - **66 species** across **4 taxon groups** (`36` birds, `11` trees/plants, `10` insects, `9` frogs) with verified open-licensed WebP photos (`data/media_credits.csv`) and Markdown ecological sheets (`data/species/*.md`).
   - Bilingual ES/EN deterministic `IntentRouter` + offline Android TTS/ASR for hands-free Q&A.
   - Exports personal sightings to **eBird Record Format CSV** and **Darwin Core CSV**.

5. **OLED Red Night Mode**
   - Preserves night vision during nocturnal amphibian and moth surveys across all screens, MapLibre styles, and live CameraX preview.

---

## Verified Benchmarks & Independent Holdout Metrics

All accuracy metrics are measured on strictly disjoint holdouts (`0` overlap with training/app assets). Runtime latency and memory are measured in CI on an Android Emulator (`API 34`, `x86_64` KVM, `4 GB RAM`) running the R8-minified `release` APK:

| Metric | Result | Source / Verification |
| --- | --- | --- |
| **Vision Holdout (`N=330`, 5/species × 66)** | **`93.0%` Top-1**, **`97.6%` Top-3** (`trees`: `98.2%` Top-1) | `eval/holdout_manifest.csv` |
| **Audio Holdout (`N=70`, 34 bird species)** | **`87.1%` Top-1**, **`91.4%` Top-3** (`Momotus aequatorialis`: `100%` Top-1) | `eval/audio_holdout_manifest.csv` |
| **Audio End-to-End Latency (5 s window)** | **`212 ms` (`0.21 s`)** (`decode=84 ms`, `ort=110 ms`, `head=18 ms`) | `OculiPerf` (`e2e.yml` on `release` APK) |
| **Vision Latency (`vision_basic_fp16`)** | **`2.73 s` cold** / **`0.96–2.58 s` warm** | `OculiPerf` (`e2e.yml`) |
| **Cold Start & Background Prewarm** | **`1.42 s` first UI**; `618–644 ms` nav during prewarm (`no freeze`) | `OculiColdStart` (`e2e.yml`) |
| **4 GB Device Memory Stability (PSS)** | **`801.5 MB` peak**; `554.9–640.1 MB` steady across Photo→Map→Audio ×2 | `OculiTelemetry` (`e2e.yml`) |

> **Note:** On-device physical hardware telemetry (Samsung Galaxy S24 FE) is tracked as pending in [`eval/report.md`](eval/report.md). Optional **Slice 4** (local LLM via Gemma 4 E2B / LiteRT-LM) is dormant/not implemented; offline Q&A currently uses the deterministic `IntentRouter`.

---

## Repository Structure

```text
├── app/                     # Kotlin + Jetpack Compose Android app (ONNX Runtime 1.22.0, MapLibre 13.3.0, Room, CameraX)
│   ├── src/main/assets/     # models_manifest.json, thresholds.json, perch_map*, golden vectors, 66 species_photos
│   ├── src/test/            # 13 JUnit unit & Roborazzi visual snapshot test suites
│   └── src/androidTest/     # End-to-end Android Emulator suite (OculiE2ETest.kt)
├── data/                    # 66-taxon checklist_valle.csv, 66 species/*.md sheets, media_credits.csv, audio_credits.csv
├── eval/                    # Independent holdout manifests (330 photos, 70 audio clips) & eval/report.md
├── scripts/                 # Python dataset harvesting, ONNX export/quantization, head training, PMTiles & HF publishing
├── docs/                    # Architecture PLAN.md, build STATUS.md, and E2E screenshots
└── .github/workflows/       # validate-data, build-apk, visual-diff, e2e, export-models, release
```

---

## CI/CD & Verification Workflows

Every pull request to `main` is gated by four automated GitHub Actions workflows:
- [`validate-data.yml`](.github/workflows/validate-data.yml): Checklist taxonomy validation, Perch mapping, eBird schema, and Python script checks.
- [`build-apk.yml`](.github/workflows/build-apk.yml): Unit tests, Android lint, APK assembly, and 16 KB ELF page-alignment verification.
- [`visual-diff.yml`](.github/workflows/visual-diff.yml): Roborazzi Compose snapshot comparison against Stitch HTML references (`412×915`).
- [`e2e.yml`](.github/workflows/e2e.yml): Full Android Emulator (`API 34`, `4 GB RAM`, `en-US` & `es-CO`) end-to-end test covering real Hugging Face Core Pack download, SHA-256 verification, offline PMTiles rendering, CameraX/photo ID, Room sightings + map pins, audio ID, Red Night Mode, and airplane-mode execution.

---

## License & Attribution

- **Oculi Source Code:** Licensed under the **[Apache License 2.0](LICENSE)**.
- **Third-Party Models, Maps, Fonts & Media:** Full upstream sources and licenses are documented in [`LICENSES.md`](LICENSES.md), [`data/media_credits.csv`](data/media_credits.csv) (66 open-licensed species photos), and [`data/audio_credits.csv`](data/audio_credits.csv) (464 Xeno-canto/GBIF recordings).
- **Non-Commercial Audio Notice:** Oculi is a free, non-commercial project (no ads, no payments). The optional `shared/audio_probes_nc.bin` pack uses `CC-BY-NC` / `CC-BY-NC-SA` recordings (excluding any `ND` licenses) and is isolated in `models_manifest.json` (`license: "CC-BY-NC-SA"`) so it can be cleanly removed for any commercial build.
