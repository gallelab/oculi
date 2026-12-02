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
- **Next Step (Block 2):** Fetch additional open-license iNaturalist training photos (strictly excluding `eval/holdout_manifest.csv`) for the worst 10 holdout species, retrain/re-export vision heads without regressing other taxa, evaluate before/after on `eval/holdout_manifest.csv`, and publish updated heads to HF/manifest.
- **Decisión pendiente:** Ninguna por ahora.

