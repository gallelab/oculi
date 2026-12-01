# Oculi — Third-Party Licenses & Attribution

All models, datasets, map tiles, fonts, and Android libraries bundled or downloaded by **Oculi** are 100% open-licensed and listed below with their verified upstream sources.

## 1. AI Models (`Juangalle/oculi-models`)

| Component | Upstream Source | License | Notes |
| --- | --- | --- | --- |
| **BioCAP** (BASIC vision backbone) | `imageomics/biocap` (`4e544d1d08`) | **MIT** | Exported to FP16 ONNX + local logistic head |
| **BioCLIP 2** (PRO vision backbone) | `imageomics/bioclip-2` (`2957b32209`) | **MIT** | Exported to FP16 ONNX + local logistic head |
| **Perch 2.0** (Audio backbone & ProtoPNet head) | `justinchuby/Perch-onnx` / Google `perch_v2_cpu` | **Apache-2.0** | Headless ONNX + `OCPH v2` Colombia subset + local probes |

## 2. Biodiversity & Media Datasets (Training / Evaluation)

| Source | License | Scope |
| --- | --- | --- |
| **iNaturalist Open Data / GBIF** | **CC0-1.0 / CC-BY-4.0** (training); `CC-BY-NC` strictly evaluation-only | Reference photos & occurrence evidence (`eval/manifests/photo_dataset_manifest.csv`) |
| **Xeno-canto** | **CC0 / CC-BY / CC-BY-SA** (training); `NC` strictly evaluation-only | Reference bioacoustics (`eval/manifests/audio_dataset_manifest.csv`) |
| **eBird Record Format (Extended)** | Cornell Lab of Ornithology | Export schema template (`app/src/main/assets/ebird_record_format_columns.json`) |

## 3. Offline Maps, Glyphs & Fonts

| Component | Source | License |
| --- | --- | --- |
| **Vector Basemap (`cali_valle.pmtiles`, 10.7 MB)** | OpenStreetMap data via Protomaps v4 (`20261128`) | **ODbL-1.0** (`© OpenStreetMap contributors`) & **BSD-3-Clause** (Protomaps) |
| **Map Glyphs & UI Fonts** | Google Fonts (`Noto Sans`, `Instrument Sans`, `Wix Madefor Display`, `Source Code Pro`) | **SIL Open Font License 1.1 (OFL-1.1)** |

## 4. Android Libraries

| Library | License |
| --- | --- |
| **ONNX Runtime Android (`1.22.0`)** | **MIT** |
| **MapLibre Native Android SDK (`13.3.0`)** | **BSD-2-Clause** |
| **AndroidX (Compose, Room, CameraX, WorkManager, DataStore)** | **Apache-2.0** |
| **OkHttp (`4.12.0`) & Kotlinx Serialization / Coroutines** | **Apache-2.0** |
