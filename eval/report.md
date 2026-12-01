# Oculi Slice 0 — Model Export, Parity & Evaluation Report

- **Generated (UTC)**: `2026-12-01T19:08:27Z`
- **Hugging Face Core Pack Repo**: `https://huggingface.co/Juangalle/oculi-models` @ `2748e56ba338b64d31558cad97f58fbb5f2adee4`
- **Checklist Size**: **66 taxa** (`eval/taxonomy_review.md`)
- **BASIC Core Pack Total**: **252.04 MB** (budget `<= 300 MB`)
- **PRO Tier Decision**: **SHIPPED** (**987.03 MB**, budget `< 1000 MB`) (`Δvision_top1 = +0.0786`, `Δaudio_top1 = +0.0000`)

## 1. Vision Backbones, Quantization Parity & Projector Ablation

- **BASIC (`imageomics/biocap` @ `4e544d1d08`)**:
  - Projector ablation (`512`-d taxonomic `visual.proj` vs `768`-d `visual.ln_post`): `proj_512` top-1 = `0.7814`, `pre_proj_768` top-1 = `0.7871` → selected **`pre_proj`**.
  - Chosen ONNX variant: `fp16` (**164.73 MB**, mean cosine vs FP32 = `1.0`, top-1 agreement = `1.0`).
- **PRO (`imageomics/bioclip-2` @ `2957b32209`)**:
  - Chosen ONNX variant: `fp16` (**580.16 MB**, mean cosine vs FP32 = `1.0`, top-1 agreement = `1.0`).
- **Baseline (`facebook/dinov2-small`, eval only)**: overall head top-1 = `0.2671`, top-3 = `0.3157`.

### Vision Accuracy & Coverage by Tier and Taxon Group

| Tier | Group | Eval N | Top-1 | Top-3 | Threshold | Margin | Coverage @ Thr | Acc @ Thr |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `BASIC` | `birds` | 385 | 0.8935 | 0.9325 | 0.25 | 0.05 | 0.5896 | 0.9868 |
| `BASIC` | `frogs` | 94 | 0.4787 | 0.6383 | 0.25 | 0.05 | 0.0957 | 1.0000 |
| `BASIC` | `insects` | 105 | 0.8857 | 0.9333 | 0.25 | 0.05 | 0.6381 | 0.9851 |
| `BASIC` | `trees` | 116 | 0.5948 | 0.7759 | 0.25 | 0.05 | 0.3362 | 1.0000 |
| `BASIC` | `all` | 700 | 0.7871 | 0.8671 | 0.25 | 0.05 | 0.4886 | 0.9883 |
| `PRO` | `birds` | 385 | 0.9506 | 0.9844 | 0.25 | 0.05 | 0.7481 | 0.9965 |
| `PRO` | `frogs` | 94 | 0.6596 | 0.8191 | 0.25 | 0.05 | 0.1702 | 0.9375 |
| `PRO` | `insects` | 105 | 0.8952 | 0.9429 | 0.25 | 0.05 | 0.6095 | 1.0000 |
| `PRO` | `trees` | 116 | 0.7241 | 0.8448 | 0.25 | 0.05 | 0.4138 | 1.0000 |
| `PRO` | `all` | 700 | 0.8657 | 0.9329 | 0.25 | 0.05 | 0.5943 | 0.9952 |

- **Multi-organ tree fusion (BASIC)**: single-photo top-1 = `0.5948` → 2-photo log-prob fusion top-1 = `0.5619` (105 pairs).

### Plant Organ Auto-Tagging Spot-Check Sample

| Taxon | Record | Predicted Organ | Cosine | URL |
| --- | --- | --- | --- | --- |
| `handroanthus-chrysanthus` | `inat:18568009` | `fruit` | `0.2635` | https://inaturalist-open-data.s3.amazonaws.com/photos/28409498/medium.jpg |
| `handroanthus-chrysanthus` | `inat:39044887` | `flower` | `0.2092` | https://inaturalist-open-data.s3.amazonaws.com/photos/61952081/medium.jpg |
| `handroanthus-chrysanthus` | `inat:19587951` | `flower` | `0.1835` | https://inaturalist-open-data.s3.amazonaws.com/photos/30154497/medium.jpg |
| `handroanthus-chrysanthus` | `inat:98119109` | `flower` | `0.2247` | https://inaturalist-open-data.s3.amazonaws.com/photos/163298401/medium.jpeg |
| `handroanthus-chrysanthus` | `inat:334755587` | `leaf` | `0.2091` | https://inaturalist-open-data.s3.amazonaws.com/photos/607981708/medium.jpg |
| `handroanthus-chrysanthus` | `inat:19518447` | `whole_plant` | `0.2304` | https://inaturalist-open-data.s3.amazonaws.com/photos/30036956/medium.jpg |
| `handroanthus-chrysanthus` | `inat:25320725` | `flower` | `0.1881` | https://inaturalist-open-data.s3.amazonaws.com/photos/39204573/medium.jpg |
| `handroanthus-chrysanthus` | `inat:21187263` | `fruit` | `0.1871` | https://inaturalist-open-data.s3.amazonaws.com/photos/32748725/medium.jpeg |
| `handroanthus-chrysanthus` | `inat:60677091` | `flower` | `0.2071` | https://inaturalist-open-data.s3.amazonaws.com/photos/97036663/medium.jpeg |
| `handroanthus-chrysanthus` | `inat:142092217` | `whole_plant` | `0.2236` | https://inaturalist-open-data.s3.amazonaws.com/photos/243554322/medium.jpeg |

## 2. Audio Parity (`Perch-onnx` vs Google TF `perch_v2_cpu`), Headless Verification & Probes

| Variant | Size (MB) | Mean CPU Latency / 5s | Emb Cosine vs TF | Max Prob `|Δ|` vs TF | Top-1 vs TF |
| --- | --- | --- | --- | --- | --- |
| `perch_v2` | 390.19 | 103.32 ms | 1.0 | 1.7e-06 | 1.0 |
| `perch_v2_no_dft` | 394.2 | 93.88 ms | 1.0 | 2.76e-05 | 1.0 |

- **Selected Full Perch ONNX**: `perch_v2_no_dft`
- **Perch Headless ProtoPNet Verification (§12.3)**: `head_verified = True` (max `|label - protopnet(spatial_embedding)|` = `0.00045`, outputs = `['embedding', 'spatial_embedding']`, headless size = **47.16 MB**).
- **Colombia + Confusers + FSD50K ProtoPNet Subset Head (`OCPH` v2, FP16 prototypes)**: `2385` rows × `4` prototypes (`198` FSD50K non-animal classes, **28.0 MB**).
- **Local Audio Probes**: `2` classes (`rhinella-horribilis, __ruido_otros__`).
- **Clip-level Audio Top-1 / Top-3 (All)**: BASIC = `0.6457` / `0.8296` | PRO = `0.6457` / `0.8296` (Colombia geomask = `True`, global vagrants = `False`).
- **Clip-level Audio Top-1 / Top-3 (Colombia Birds, n=196)**: BASIC = `0.6888` / `0.8776` | PRO = `0.6888` / `0.8776`.

## 3. Offline PMTiles Basemap Budget (`[-77.00, 3.15, -76.35, 3.90]`)

- **Protomaps v4 build**: `20261128`
- **`maxzoom=15` full bbox (Cali + Farallones + Km 18 + Dagua + San Cipriano)**: **10.7 MB**
- **`maxzoom=14` regional bbox**: **5.98 MB** (Cali metro `maxzoom=15` cutout = **4.57 MB**)
- **Offline glyphs (OFL Noto Sans) + sprites + styles**: **0.23 MB**
- **Map Selection Decision**: maxzoom=15 across full Valle/Dagua/San Cipriano bbox (fits <= 300 MB BASIC budget)

## 4. On-Device Latency Placeholder (Samsung Galaxy S24 FE)

- On-device ORT CPU vs XNNPACK latencies and PSS memory figures will be appended from the Slice 1 Diagnostics JSON export on Samsung Galaxy S24 FE.
