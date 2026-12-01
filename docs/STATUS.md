# Oculi — Build Status

Last updated: `2026-12-01T19:58:00Z`

| Slice | Scope | Status | Notes |
| --- | --- | --- | --- |
| **Slice 0** | Data, checklist validation, model export/quantization, Perch parity & headless split, PMTiles extract, HF Core Pack, `models_manifest.json`, `eval/report.md` | **Merged** | Core Pack uploaded to `Juangalle/oculi-models` @ `2748e56ba3`; BASIC = `252.0 MB`; PRO shipped = `True` |
| **Slice 1** | App skeleton, Android CI, downloader, tier selector, Diagnostics, multi-organ tree/plant Photo ID, ficha view | **Merged + Stitch UI Fidelity** | Stitch design system (`Color/Type/Shape/Theme`, Day + OLED Red Night Mode, `dynamicColor = false`, `surfaceTint = Transparent`), bundled local TTF fonts (`Wix Madefor Display`, `Instrument Sans`, `Source Code Pro`), 12 local WebP field photos (`res/drawable-nodpi`), 4-tab bottom bar (`Identificar/Mapa/Colección/Ajustes`), feature-flagged previews for future slices, and automated Playwright vs Roborazzi visual diff CI (`visual-diff.yml`, 412×915, side-by-side PNGs in `design/compare/`) |
| **Slice 2** | Intent router, offline TTS, Gallery, MapLibre PMTiles offline map, eBird/DwC exports, "Enséñale a Oculi", `LICENSES.md` | **Completed (Awaiting Review)** | Room DB + `CollectionViewModel`; eBird 19-col headerless & DwC CSV exports; `IntentRouter` ES/EN + `OfflineTtsHelper` (`es-CO->es-US->es`) + `VoiceInputHelper`; MapLibre `13.3.0` PMTiles Day/Red-Night map (`10.7 MB`) + OSM attribution; `PersonalPrototypeStore` kNN + bundle export; `LICENSES.md` |
| **Slice 3** | Sound ID (birds, frogs, insects) + Red Night Mode | Pending | Red Night Mode theme + audio UI preview ready behind flag |
| **Slice 4** | Optional PRO LLM add-on (Gemma 4 E2B via LiteRT-LM) | Dormant | Only if explicitly requested |
