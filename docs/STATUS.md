# Oculi — Build Status

Last updated: `2026-11-30`

| Slice | Scope | Status | Notes |
| --- | --- | --- | --- |
| **Slice 0** | Data, checklist validation, model export/quantization, Perch parity & headless split, PMTiles extract, HF Core Pack (`gallelab/oculi-models`), `models_manifest.json`, `eval/report.md` | **In Progress (Awaiting Secrets to Run `export-models.yml`)** | 66-taxon checklist validated (0 errors, 2 `<5`-record insect flags in `eval/taxonomy_review.md`); `perch_map.bin` (44/66 mapped, 2 splits flagged) & official 19-col eBird schema generated; waiting on `HF_TOKEN`, `KAGGLE_USERNAME`, `KAGGLE_KEY`, `XENO_CANTO_API_KEY` confirmation to dispatch `export-models.yml` |
| **Slice 1** | App skeleton, Android CI, downloader, tier selector, Diagnostics, multi-organ tree/plant Photo ID, ficha view | Pending Slice 0 sign-off | — |
| **Slice 2** | Intent router, offline TTS, Gallery, MapLibre PMTiles offline map, eBird/DwC exports, "Enséñale a Oculi", `LICENSES.md` | Pending | — |
| **Slice 3** | Sound ID (birds, frogs, insects) + Red Night Mode | Pending | — |
| **Slice 4** | Optional PRO LLM add-on (Gemma 4 E2B via LiteRT-LM) | Dormant | Only if explicitly requested |
