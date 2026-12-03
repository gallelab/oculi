# Oculi Slice 0 — Model Export, Parity & Evaluation Report

- **Generated (UTC)**: `2026-12-03T23:13:51Z`
- **Hugging Face Core Pack Repo**: `https://huggingface.co/Juangalle/oculi-models` @ `cb1f4281ccfd544a17f32a31fc859e3fd4dcd454`
- **Checklist Size**: **66 taxa** (`eval/taxonomy_review.md`)
- **BASIC Core Pack Total**: **252.26 MB** (budget `<= 300 MB`)
- **PRO Tier Decision**: **SHIPPED** (**987.29 MB**, budget `< 1000 MB`) (`Δvision_top1 = +0.0495`, `Δaudio_top1 = +0.0000`)

## 1. Vision Backbones, Quantization Parity & Projector Ablation

- **BASIC (`imageomics/biocap` @ `4e544d1d08`)**:
  - Projector ablation (`512`-d taxonomic `visual.proj` vs `768`-d `visual.ln_post`): `proj_512` top-1 = `0.9245`, `pre_proj_768` top-1 = `0.9245` → selected **`proj`**.
  - Chosen ONNX variant: `fp16` (**164.73 MB**, mean cosine vs FP32 = `0.9999`, top-1 agreement = `1.0`).
- **PRO (`imageomics/bioclip-2` @ `2957b32209`)**:
  - Chosen ONNX variant: `fp16` (**580.16 MB**, mean cosine vs FP32 = `0.9999`, top-1 agreement = `1.0`).

### Vision Accuracy & Coverage by Tier and Taxon Group

| Tier | Group | Eval N | Top-1 | Top-3 | Threshold | Margin | Coverage @ Thr | Acc @ Thr |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `BASIC` | `birds` | 205 | 0.9220 | 0.9707 | 0.25 | 0.05 | 0.7220 | 0.9662 |
| `BASIC` | `frogs` | 38 | 0.9211 | 1.0000 | 0.25 | 0.05 | 0.1842 | 1.0000 |
| `BASIC` | `insects` | 80 | 0.9500 | 0.9875 | 0.25 | 0.05 | 0.8375 | 1.0000 |
| `BASIC` | `trees` | 61 | 0.9016 | 0.9672 | 0.25 | 0.05 | 0.5246 | 0.9062 |
| `BASIC` | `all` | 384 | 0.9245 | 0.9766 | 0.25 | 0.05 | 0.6615 | 0.9685 |
| `PRO` | `birds` | 205 | 0.9707 | 0.9805 | 0.25 | 0.05 | 0.8878 | 0.9945 |
| `PRO` | `frogs` | 38 | 0.9737 | 1.0000 | 0.25 | 0.05 | 0.3421 | 1.0000 |
| `PRO` | `insects` | 80 | 1.0000 | 1.0000 | 0.25 | 0.05 | 0.7875 | 1.0000 |
| `PRO` | `trees` | 61 | 0.9508 | 0.9836 | 0.25 | 0.05 | 0.8197 | 0.9600 |
| `PRO` | `all` | 384 | 0.9740 | 0.9870 | 0.25 | 0.05 | 0.8021 | 0.9903 |

- **Multi-organ tree fusion (BASIC)**: single-photo top-1 = `0.9016` → 2-photo log-prob fusion top-1 = `0.94` (50 pairs).

## 2. Audio Parity (`Perch-onnx` vs Google TF `perch_v2_cpu`), Headless Verification & Probes

| Variant | Size (MB) | Mean CPU Latency / 5s | Emb Cosine vs TF | Max Prob `|Δ|` vs TF | Top-1 vs TF |
| --- | --- | --- | --- | --- | --- |
| `perch_v2_no_dft` | 394.2 | 0.0 ms | 1.0 | 0.0 | 1.0 |

- **Selected Full Perch ONNX**: `perch_v2_no_dft`
- **Perch Headless ProtoPNet Verification (§12.3)**: `head_verified = True` (max `|label - protopnet(spatial_embedding)|` = `0.0`, outputs = `['embedding', 'spatial_embedding']`, headless size = **47.16 MB**).
- **Colombia + Confusers + FSD50K ProtoPNet Subset Head (`OCPH` v2, FP16 prototypes)**: `2385` rows × `4` prototypes (`198` FSD50K non-animal classes, **28.0 MB**).
- **Local Audio Probes**: `22` classes (`pitangus-sulphuratus, tyrannus-melancholicus, thraupis-episcopus, thraupis-palmarum, stilpnia-vitriolina, crotophaga-ani, rupornis-magnirostris, amazilia-tzacatl, coereba-flaveola, zenaida-auriculata, todirostrum-cinereum, rupicola-peruvianus, ramphastos-ambiguus, eubucco-bourcierii, tangara-arthus, tangara-gyrola, chlorophanes-spiza, pharomachrus-auriceps, ortalis-columbiana, rhinella-horribilis, pristimantis, __ruido_otros__`).
- **Clip-level Audio Top-1 / Top-3 (All)**: BASIC = `0.8784` / `0.9324` | PRO = `0.8784` / `0.9324` (Colombia geomask = `True`, global vagrants = `False`).
- **Clip-level Audio Top-1 / Top-3 (Colombia Birds, n=68)**: BASIC = `0.8676` / `0.9265` | PRO = `0.8676` / `0.9265`.

## 3. Offline PMTiles Basemap Budget (`[-77.00, 3.15, -76.35, 3.90]`)

- **Protomaps v4 build**: `reused_from_manifest`
- **`maxzoom=15` full bbox (Cali + Farallones + Km 18 + Dagua + San Cipriano)**: **10.7 MB**
- **`maxzoom=14` regional bbox**: **10.7 MB** (Cali metro `maxzoom=15` cutout = **10.7 MB**)
- **Offline glyphs (OFL Noto Sans) + sprites + styles**: **0.23 MB**
- **Map Selection Decision**: maxzoom=15 across full Valle/Dagua/San Cipriano bbox (fits <= 300 MB BASIC budget)

## 4. On-Device Latency Placeholder (Samsung Galaxy S24 FE)

- On-device ORT CPU vs XNNPACK latencies and PSS memory figures will be appended from the Slice 1 Diagnostics JSON export on Samsung Galaxy S24 FE.
