# Oculi — Third-Party Licenses & Attribution

All models, datasets, map tiles, fonts, and Android libraries bundled or downloaded by **Oculi** are listed below with their verified upstream sources. Oculi is a **free, non-commercial** project (no ads, no payments). Open-licensed components (`MIT`, `Apache-2.0`, `CC0`, `CC-BY`, `CC-BY-SA`) are strictly separated from non-commercial audio probes (`audio_probes_nc.bin`, labeled `CC-BY-NC-SA`). Any `ND` (NoDerivatives) license is excluded.

## 1. AI Models (`Juangalle/oculi-models`)

| Component | Upstream Source | License | Notes |
| --- | --- | --- | --- |
| **BioCAP** (BASIC vision backbone) | `imageomics/biocap` (`4e544d1d08`) | **MIT** | Exported to FP16 ONNX + local logistic head |
| **BioCLIP 2** (PRO vision backbone) | `imageomics/bioclip-2` (`2957b32209`) | **MIT** | Exported to FP16 ONNX + local logistic head |
| **Perch 2.0** (Audio backbone & ProtoPNet head) | `justinchuby/Perch-onnx` / Google `perch_v2_cpu` | **Apache-2.0** | Headless ONNX + `OCPH v2` Colombia subset + open `audio_probes.bin` |
| **Oculi NC Audio Probes (`shared/audio_probes_nc.bin`)** | Xeno-canto (`CC-BY-NC` / `CC-BY-NC-SA`) | **CC-BY-NC-SA** | Separate optional non-commercial probe file; removable for commercial builds |

## 2. Biodiversity & Media Datasets (Training / Evaluation)

| Source | License | Scope |
| --- | --- | --- |
| **iNaturalist Open Data / GBIF** | **CC0-1.0 / CC-BY-4.0** (training); `CC-BY-NC` strictly evaluation-only | Reference photos & occurrence evidence (`eval/manifests/photo_dataset_manifest.csv`) |
| **Xeno-canto** | **CC0 / CC-BY / CC-BY-SA** (`audio_probes.bin`); **CC-BY-NC / CC-BY-NC-SA** (`audio_probes_nc.bin`, non-commercial only; `ND` excluded) | Reference bioacoustics (`eval/manifests/audio_dataset_manifest.csv`, full credits in [`data/audio_credits.csv`](data/audio_credits.csv)) |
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

## 5. Species Field Guide Photos (`app/src/main/assets/species_photos/`, 66 taxa)

All bundled species thumbnails are distinct open-license photos (`CC0-1.0`, `PDM-1.0`, `CC-BY-4.0`, `CC-BY-SA-4.0`); full machine-readable credits live in [`data/media_credits.csv`](data/media_credits.csv).

| Slug | Scientific Name | Source | License | Author | URL |
| --- | --- | --- | --- | --- | --- |
| `pitangus-sulphuratus` | *Pitangus sulphuratus* | iNaturalist | **CC-BY-SA-4.0** | (c) Dario Sanches, some rights reserved (CC BY-SA) | https://www.inaturalist.org/photos/1766279 |
| `tyrannus-melancholicus` | *Tyrannus melancholicus* | iNaturalist | **CC-BY-4.0** | (c) Gonzalo Romero, some rights reserved (CC BY) | https://www.inaturalist.org/observations/344318194 |
| `thraupis-episcopus` | *Thraupis episcopus* | iNaturalist | **CC-BY-4.0** | (c) Esteban Poveda, some rights reserved (CC BY) | https://www.inaturalist.org/observations/102306466 |
| `thraupis-palmarum` | *Thraupis palmarum* | iNaturalist | **CC-BY-4.0** | (c) Catalina Ayala, some rights reserved (CC BY) | https://www.inaturalist.org/observations/270611433 |
| `ramphocelus-flammigerus` | *Ramphocelus flammigerus* | iNaturalist | **CC-BY-4.0** | (c) Esteban Poveda, some rights reserved (CC BY) | https://www.inaturalist.org/observations/234180432 |
| `stilpnia-vitriolina` | *Stilpnia vitriolina* | iNaturalist | **CC-BY-4.0** | (c) Esteban Poveda, some rights reserved (CC BY) | https://www.inaturalist.org/observations/101734965 |
| `pyrocephalus-rubinus` | *Pyrocephalus rubinus* | iNaturalist | **CC-BY-4.0** | (c) Jared Shorma, some rights reserved (CC BY) | https://www.inaturalist.org/observations/103659604 |
| `crotophaga-ani` | *Crotophaga ani* | iNaturalist | **CC-BY-4.0** | (c) Esteban Poveda, some rights reserved (CC BY), uploaded by Esteban Poveda | https://www.inaturalist.org/photos/114342665 |
| `vanellus-chilensis` | *Vanellus chilensis* | iNaturalist | **CC-BY-SA-4.0** | (c) Francisco V. Bezerra Neto, some rights reserved (CC BY-SA) | https://www.inaturalist.org/observations/263513739 |
| `phimosus-infuscatus` | *Phimosus infuscatus* | iNaturalist | **CC-BY-SA-4.0** | (c) Bernard DUPONT, some rights reserved (CC BY-SA) | https://www.inaturalist.org/photos/417897827 |
| `daptrius-chimachima` | *Daptrius chimachima* | iNaturalist | **CC-BY-4.0** | (c) Matt Felperin, some rights reserved (CC BY) | https://www.inaturalist.org/observations/327462577 |
| `rupornis-magnirostris` | *Rupornis magnirostris* | iNaturalist | **CC-BY-SA-4.0** | (c) Dario Sanches, some rights reserved (CC BY-SA) | https://www.inaturalist.org/photos/14667 |
| `amazilia-tzacatl` | *Amazilia tzacatl* | iNaturalist | **CC-BY-4.0** | (c) Anthony Batista, some rights reserved (CC BY) | https://www.inaturalist.org/observations/393567100 |
| `coereba-flaveola` | *Coereba flaveola* | iNaturalist | **CC-BY-4.0** | (c) froggymum, some rights reserved (CC BY) | https://www.inaturalist.org/observations/268669758 |
| `troglodytes-musculus` | *Troglodytes musculus* | iNaturalist | **CC-BY-4.0** | (c) RAP, some rights reserved (CC BY) | https://www.inaturalist.org/observations/25272199 |
| `zenaida-auriculata` | *Zenaida auriculata* | iNaturalist | **CC-BY-4.0** | (c) Romi Galeota Lencina, some rights reserved (CC BY) | https://www.inaturalist.org/observations/40601090 |
| `forpus-conspicillatus` | *Forpus conspicillatus* | iNaturalist | **CC-BY-4.0** | (c) Carlos Torrente, some rights reserved (CC BY) | https://www.inaturalist.org/observations/8880755 |
| `brotogeris-jugularis` | *Brotogeris jugularis* | iNaturalist | **CC-BY-SA-4.0** | (c) Alejandro Bayer Tamayo, some rights reserved (CC BY-SA) | https://www.inaturalist.org/photos/157601516 |
| `todirostrum-cinereum` | *Todirostrum cinereum* | Wikimedia Commons | **CC-BY-SA-4.0** | Dario Sanches from SÃO PAULO, BRASIL | https://commons.wikimedia.org/wiki/File:Todirostrum_cinereum.jpg |
| `chlorochrysa-nitidissima` | *Chlorochrysa nitidissima* | Wikimedia Commons | **PDM-1.0** | John Gerrard Keulemans | https://commons.wikimedia.org/wiki/File:ChlorochrysaNitidissimaKeulemans.jpg |
| `rupicola-peruvianus` | *Rupicola peruvianus* | Wikimedia Commons | **CC-BY-4.0** | Das.upamanyu | https://commons.wikimedia.org/wiki/File:Andean_Cock-of-the-rock.jpg |
| `momotus-aequatorialis` | *Momotus aequatorialis* | iNaturalist | **CC-BY-4.0** | (c) Daniel Hincapie, some rights reserved (CC BY) | https://www.inaturalist.org/observations/84138785 |
| `baryphthengus-martii` | *Baryphthengus martii* | iNaturalist | **CC-BY-4.0** | (c) Morten Ross, some rights reserved (CC BY) | https://www.inaturalist.org/observations/68332171 |
| `aulacorhynchus-haematopygus` | *Aulacorhynchus haematopygus* | iNaturalist | **CC-BY-4.0** | (c) Bill Levine, some rights reserved (CC BY) | https://www.inaturalist.org/observations/202879258 |
| `ramphastos-ambiguus` | *Ramphastos ambiguus* | Wikimedia Commons | **CC-BY-4.0** | http://www.birdphotos.com | https://commons.wikimedia.org/wiki/File:Black-mandibled_Toucan.jpg |
| `eubucco-bourcierii` | *Eubucco bourcierii* | iNaturalist | **CC-BY-4.0** | (c) Roger Rittmaster, some rights reserved (CC BY) | https://www.inaturalist.org/observations/37002306 |
| `tangara-arthus` | *Tangara arthus* | iNaturalist | **CC-BY-SA-4.0** | (c) Thibaud Aronson, some rights reserved (CC BY-SA) | https://www.inaturalist.org/observations/16954602 |
| `tangara-gyrola` | *Tangara gyrola* | iNaturalist | **CC-BY-4.0** | (c) Sebastian Serna Muñoz, some rights reserved (CC BY) | https://www.inaturalist.org/observations/19030877 |
| `chlorophanes-spiza` | *Chlorophanes spiza* | iNaturalist | **CC0-1.0** | no rights reserved | https://www.inaturalist.org/observations/71098872 |
| `cyanerpes-cyaneus` | *Cyanerpes cyaneus* | iNaturalist | **CC0-1.0** | no rights reserved | https://www.inaturalist.org/observations/200510816 |
| `aglaiocercus-kingii` | *Aglaiocercus kingii* | iNaturalist | **CC-BY-4.0** | (c) desertnaturalist, some rights reserved (CC BY), uploaded by desertnaturalist | https://www.inaturalist.org/photos/173427630 |
| `aglaiocercus-coelestis` | *Aglaiocercus coelestis* | iNaturalist | **CC-BY-4.0** | (c) Julien Renoult, some rights reserved (CC BY), uploaded by Julien Renoult | https://www.inaturalist.org/photos/10276018 |
| `ocreatus-underwoodii` | *Ocreatus underwoodii* | iNaturalist | **CC-BY-4.0** | (c) Bill Levine, some rights reserved (CC BY) | https://www.inaturalist.org/observations/202851848 |
| `pharomachrus-auriceps` | *Pharomachrus auriceps* | iNaturalist | **CC-BY-4.0** | (c) Manuel Vicente Miranda del Solar, some rights reserved (CC BY) | https://www.inaturalist.org/observations/190751050 |
| `pyroderus-scutatus` | *Pyroderus scutatus* | iNaturalist | **CC-BY-SA-4.0** | (c) Francesco Veronesi, some rights reserved (CC BY-SA) | https://www.inaturalist.org/photos/2510145 |
| `ortalis-columbiana` | *Ortalis columbiana* | Wikimedia Commons | **CC-BY-SA-4.0** | Mateo.gable | https://commons.wikimedia.org/wiki/File:Ortalis_columbiana.JPG |
| `rhinella-horribilis` | *Rhinella horribilis* | Wikimedia Commons | **CC-BY-SA-4.0** | Lucas Vogel | https://commons.wikimedia.org/wiki/File:Rhinella_horribilis.jpg |
| `dendropsophus-columbianus` | *Dendropsophus columbianus* | iNaturalist | **CC-BY-SA-4.0** | (c) Oscar Marín, some rights reserved (CC BY-SA) | https://www.inaturalist.org/observations/19377989 |
| `andinobates-bombetes` | *Andinobates bombetes* | iNaturalist | **CC-BY-SA-4.0** | (c) Oscar Marín, some rights reserved (CC BY-SA) | https://www.inaturalist.org/observations/18771017 |
| `oophaga-lehmanni` | *Oophaga lehmanni* | iNaturalist | **CC-BY-4.0** | (c) Roger Franco Molina, some rights reserved (CC BY) | https://www.inaturalist.org/observations/17796354 |
| `oophaga-anchicayensis` | *Oophaga anchicayensis* | iNaturalist | **CC0-1.0** | no rights reserved | https://www.inaturalist.org/observations/12126749 |
| `craugastor-raniformis` | *Craugastor raniformis* | iNaturalist | **CC0-1.0** | no rights reserved | https://www.inaturalist.org/observations/36203597 |
| `espadarana-prosoblepon` | *Espadarana prosoblepon* | iNaturalist | **CC-BY-4.0** | (c) desertnaturalist, some rights reserved (CC BY) | https://www.inaturalist.org/observations/102784826 |
| `leucostethus-fraterdanieli` | *Leucostethus fraterdanieli* | iNaturalist | **CC-BY-4.0** | (c) desertnaturalist, some rights reserved (CC BY) | https://www.inaturalist.org/observations/70777480 |
| `pristimantis` | *Pristimantis* | iNaturalist | **CC-BY-4.0** | (c) Kai Squires, some rights reserved (CC BY) | https://www.inaturalist.org/observations/121928681 |
| `atta-cephalotes` | *Atta cephalotes* | iNaturalist | **CC-BY-4.0** | (c) avocat, some rights reserved (CC BY) | https://www.inaturalist.org/observations/260671280 |
| `morpho` | *Morpho* | iNaturalist | **CC-BY-4.0** | (c) RAP, some rights reserved (CC BY) | https://www.inaturalist.org/observations/102406708 |
| `heliconius` | *Heliconius* | iNaturalist | **CC-BY-4.0** | (c) Sandra H Statner, some rights reserved (CC BY) | https://www.inaturalist.org/observations/25391275 |
| `danaus-plexippus` | *Danaus plexippus* | iNaturalist | **CC-BY-4.0** | (c) Jon Sullivan, some rights reserved (CC BY) | https://www.inaturalist.org/observations/924294 |
| `anartia-amathea` | *Anartia amathea* | iNaturalist | **CC-BY-4.0** | (c) Odebrecht, Clarisse, some rights reserved (CC BY) | https://www.inaturalist.org/observations/349854762 |
| `caligo` | *Caligo* | iNaturalist | **CC-BY-4.0** | (c) Helio Lourencini, some rights reserved (CC BY), uploaded by Helio Lourencini | https://www.inaturalist.org/photos/95425654 |
| `apis-mellifera` | *Apis mellifera* | iNaturalist | **CC0-1.0** | no rights reserved | https://www.inaturalist.org/observations/128011193 |
| `xylocopa` | *Xylocopa* | iNaturalist | **CC-BY-SA-4.0** | (c) L. Shyamal, some rights reserved (CC BY-SA) | https://www.inaturalist.org/photos/105992275 |
| `quesada-gigas` | *Quesada gigas* | iNaturalist | **CC-BY-4.0** | (c) Joseph Aubert, some rights reserved (CC BY) | https://www.inaturalist.org/observations/173721345 |
| `pepsis` | *Pepsis* | iNaturalist | **CC-BY-4.0** | (c) Jack Forrester, some rights reserved (CC BY) | https://www.inaturalist.org/observations/258992679 |
| `handroanthus-chrysanthus` | *Handroanthus chrysanthus* | iNaturalist | **CC-BY-4.0** | (c) Francisco Farriols Sarabia, some rights reserved (CC BY) | https://www.inaturalist.org/observations/84617468 |
| `tabebuia-rosea` | *Tabebuia rosea* | iNaturalist | **CC-BY-4.0** | (c) Eduardo Rueda Chiapas, some rights reserved (CC BY) | https://www.inaturalist.org/observations/350037236 |
| `samanea-saman` | *Samanea saman* | iNaturalist | **CC0-1.0** | no rights reserved, uploaded by 葉子 | https://www.inaturalist.org/photos/58693810 |
| `ceiba-pentandra` | *Ceiba pentandra* | iNaturalist | **CC0-1.0** | no rights reserved, uploaded by Manuel Ortiz | https://www.inaturalist.org/photos/32279278 |
| `pithecellobium-dulce` | *Pithecellobium dulce* | iNaturalist | **CC-BY-4.0** | (c) Francisco Farriols Sarabia, some rights reserved (CC BY), uploaded by Francisco Farriols Sarabia | https://www.inaturalist.org/photos/4024336 |
| `cecropia` | *Cecropia* | Wikimedia Commons | **CC-BY-4.0** | Alexespinosaco | https://commons.wikimedia.org/wiki/File:Cecropia_peltata_01.jpg |
| `erythrina-poeppigiana` | *Erythrina poeppigiana* | iNaturalist | **CC0-1.0** | no rights reserved | https://www.inaturalist.org/observations/259599140 |
| `spathodea-campanulata` | *Spathodea campanulata* | iNaturalist | **CC-BY-4.0** | (c) Ricard Busquets Reverte, some rights reserved (CC BY) | https://www.inaturalist.org/observations/103510957 |
| `delonix-regia` | *Delonix regia* | Wikimedia Commons | **CC-BY-SA-4.0** | Aruna at Malayalam Wikipedia | https://commons.wikimedia.org/wiki/File:Delonix_regia_-_GulmoharFlower.jpg |
| `guadua-angustifolia` | *Guadua angustifolia* | iNaturalist | **CC-BY-4.0** | (c) Daniel A. Monsalve Ortiz, some rights reserved (CC BY), uploaded by Daniel A. Monsalve Ortiz | https://www.inaturalist.org/photos/36755195 |
| `syagrus-sancona` | *Syagrus sancona* | iNaturalist | **CC0-1.0** | no rights reserved | https://www.inaturalist.org/observations/68806299 |
