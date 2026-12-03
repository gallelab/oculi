#!/usr/bin/env python3
"""Harvest open-licensed training & evaluation datasets (photos + audio) in CI with strict license gates.

Never ships downloaded media: raw files live under gitignored eval/raw_media/, while full provenance
(URL, license, attribution, SHA-256, split) is recorded in eval/manifests/.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import csv
import hashlib
import os
import urllib.parse
from pathlib import Path
from typing import Any

from oculi_common import (
    BBOX_VALLE,
    DATA_DIR,
    EVAL_DIR,
    http_get_bytes,
    http_get_json,
    load_checklist,
    normalize_sci_name,
    sha256_bytes,
)

RAW_MEDIA_DIR = EVAL_DIR / "raw_media"
MANIFEST_DIR = EVAL_DIR / "manifests"

# Photo training licenses: strictly CC0 / CC-BY (§12.2)
PHOTO_TRAIN_LICENSES = {"cc0", "cc-by"}
PHOTO_EVAL_NC_LICENSES = {"cc-by-nc", "cc-by-nc-sa"}

# Audio probe training licenses:
# - Open pack (audio_probes.bin): CC0 / CC-BY / CC-BY-SA
# - Non-commercial pack (audio_probes_nc.bin): CC-BY-NC / CC-BY-NC-SA (free non-commercial use only)
# - Any ND license (CC-BY-ND / CC-BY-NC-ND) is strictly excluded.
AUDIO_TRAIN_LICENSES = {"cc0", "cc-by", "cc-by-sa"}
AUDIO_NC_TRAIN_LICENSES = {"cc-by-nc", "cc-by-nc-sa"}
AUDIO_EVAL_NC_LICENSES = AUDIO_NC_TRAIN_LICENSES

COLOMBIA_BOUNDS = (-79.1, -4.3, -66.8, 12.6)  # min_lon, min_lat, max_lon, max_lat


def normalize_license(raw_lic: str) -> str:
    s = (raw_lic or "").strip().lower()
    if not s:
        return ""
    if "zero" in s or "cc0" in s or "publicdomain" in s:
        return "cc0"
    if "by-nc-nd" in s:
        return "cc-by-nc-nd"
    if "by-nc-sa" in s:
        return "cc-by-nc-sa"
    if "by-nc" in s:
        return "cc-by-nc"
    if "by-nd" in s:
        return "cc-by-nd"
    if "by-sa" in s:
        return "cc-by-sa"
    if "licenses/by/" in s or s in ("cc-by", "by", "cc by 4.0", "cc-by-4.0"):
        return "cc-by"
    return s


def deterministic_split(group_key: str) -> str:
    """Assign 70% train / 15% val / 15% eval deterministically by observation/observer key."""
    bucket = int(hashlib.md5(group_key.encode("utf-8")).hexdigest()[:8], 16) % 100
    if bucket < 70:
        return "train"
    if bucket < 85:
        return "val"
    return "eval"


def _inat_photo_candidates(
    taxon_name: str,
    bbox: tuple[float, float, float, float] | None,
    per_page: int = 80,
    photo_license: str | None = None,
) -> list[dict[str, Any]]:
    params: dict[str, str] = {
        "taxon_name": taxon_name,
        "quality_grade": "research",
        "photos": "true",
        "per_page": str(per_page),
        "order_by": "votes",
    }
    if bbox is not None:
        min_lon, min_lat, max_lon, max_lat = bbox
        params.update(
            {
                "swlat": str(min_lat),
                "swlng": str(min_lon),
                "nelat": str(max_lat),
                "nelng": str(max_lon),
            }
        )
    if photo_license:
        params["photo_license"] = photo_license
    q = urllib.parse.urlencode(params)
    url = f"https://api.inaturalist.org/v1/observations?{q}"
    data = http_get_json(url, timeout=30, min_delay_s=0.55)
    return data.get("results", [])


def _load_excluded_photo_ids() -> tuple[set[int], set[str]]:
    """Exclude holdout_manifest.csv and bundled media_credits.csv to prevent evaluation leakage."""
    excluded_obs: set[int] = set()
    excluded_urls: set[str] = set()
    holdout_csv = EVAL_DIR / "holdout_manifest.csv"
    if holdout_csv.exists():
        with holdout_csv.open(encoding="utf-8") as f:
            for r in csv.DictReader(f):
                obs_s = str(r.get("obs_id") or "").strip()
                if obs_s.isdigit():
                    excluded_obs.add(int(obs_s))
                u = str(r.get("photo_url") or "").strip()
                if u:
                    excluded_urls.add(u)
    credits_csv = DATA_DIR / "media_credits.csv"
    if credits_csv.exists():
        with credits_csv.open(encoding="utf-8") as f:
            for r in csv.DictReader(f):
                u = str(r.get("source_url") or r.get("url") or "").strip()
                if u:
                    excluded_urls.add(u)
    return excluded_obs, excluded_urls


def harvest_photos(max_per_taxon: int = 80, max_nc_eval: int = 10) -> Path:
    rows = load_checklist()
    checklist_sci = {normalize_sci_name(r["scientific_name"]) for r in rows}
    excluded_obs, excluded_urls = _load_excluded_photo_ids()
    photos_root = RAW_MEDIA_DIR / "photos"
    photos_root.mkdir(parents=True, exist_ok=True)
    MANIFEST_DIR.mkdir(parents=True, exist_ok=True)

    manifest_rows: list[dict[str, Any]] = []
    download_jobs: list[tuple[str, Path, dict[str, Any]]] = []

    # 1. Ingest user photos in data/photos/<slug>/ (weighted 3.0x) and eval/local/photos/<slug>/
    for r in rows:
        slug = r["slug"]
        user_dir = DATA_DIR / "photos" / slug
        if user_dir.exists():
            for img_path in sorted(user_dir.iterdir()):
                if img_path.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"}:
                    raw = img_path.read_bytes()
                    manifest_rows.append(
                        {
                            "taxon_slug": slug,
                            "split": "train",
                            "source": "user_local",
                            "record_id": f"local:{slug}:{img_path.name}",
                            "url": f"file://{img_path.relative_to(DATA_DIR.parent)}",
                            "license": "cc0",
                            "attribution": "User verified field photo",
                            "sample_weight": "3.0",
                            "local_path": str(img_path),
                            "sha256": sha256_bytes(raw),
                        }
                    )
        eval_local_dir = EVAL_DIR / "local" / "photos" / slug
        if eval_local_dir.exists():
            for img_path in sorted(eval_local_dir.iterdir()):
                if img_path.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"}:
                    raw = img_path.read_bytes()
                    manifest_rows.append(
                        {
                            "taxon_slug": slug,
                            "split": "eval",
                            "source": "user_eval_local",
                            "record_id": f"eval_local:{slug}:{img_path.name}",
                            "url": f"file://{img_path.relative_to(EVAL_DIR.parent)}",
                            "license": "user_eval",
                            "attribution": "User golden evaluation photo",
                            "sample_weight": "1.0",
                            "local_path": str(img_path),
                            "sha256": sha256_bytes(raw),
                        }
                    )

    # 2. Harvest research-grade iNaturalist photos (Valle -> Colombia -> Global) with CC0/CC-BY filter
    for r in rows:
        slug = r["slug"]
        sci = normalize_sci_name(r["scientific_name"])
        seen_obs: set[int] = set()
        open_count = 0
        nc_count = 0

        obs_list = _inat_photo_candidates(
            sci, BBOX_VALLE, per_page=min(100, max_per_taxon), photo_license="cc0,cc-by"
        )
        if len(obs_list) < 20:
            obs_list.extend(
                _inat_photo_candidates(
                    sci, COLOMBIA_BOUNDS, per_page=min(100, max_per_taxon), photo_license="cc0,cc-by"
                )
            )
        if len(obs_list) < 20:
            obs_list.extend(
                _inat_photo_candidates(
                    sci, None, per_page=min(100, max_per_taxon), photo_license="cc0,cc-by"
                )
            )

        for obs in obs_list:
            obs_id = int(obs.get("id", 0))
            if not obs_id or obs_id in seen_obs or obs_id in excluded_obs:
                continue
            seen_obs.add(obs_id)

            photos = obs.get("photos") or []
            if not photos:
                continue
            user_login = (obs.get("user") or {}).get("login") or "unknown"

            # Take up to 3 photos per observation if we are still low on open-license samples
            max_photos_this_obs = 3 if open_count < 15 else 1
            for p_idx, p0 in enumerate(photos[:max_photos_this_obs]):
                lic = normalize_license(p0.get("license_code") or obs.get("license_code") or "")
                img_url = (p0.get("url") or "").replace("square.", "medium.")
                if not img_url or img_url in excluded_urls:
                    continue

                attr = p0.get("attribution") or f"(c) {user_login}, iNaturalist #{obs_id} ({lic})"

                if lic in PHOTO_TRAIN_LICENSES and open_count < max_per_taxon:
                    split = deterministic_split(f"{slug}:{user_login}:{obs_id}")
                    open_count += 1
                elif lic in PHOTO_EVAL_NC_LICENSES and nc_count < max_nc_eval and p_idx == 0:
                    split = "eval"
                    nc_count += 1
                else:
                    continue

                suffix = "" if p_idx == 0 else f"_p{p_idx}"
                dest = photos_root / slug / f"inat_{obs_id}{suffix}.jpg"
                meta = {
                    "taxon_slug": slug,
                    "split": split,
                    "source": "inaturalist",
                    "record_id": f"inat:{obs_id}{suffix}",
                    "url": img_url,
                    "license": lic,
                    "attribution": attr,
                    "sample_weight": "1.0",
                    "local_path": str(dest),
                    "sha256": "",
                }
                download_jobs.append((img_url, dest, meta))
            if open_count >= max_per_taxon and nc_count >= max_nc_eval:
                break

        # Fallback to GBIF StillImage (HUMAN_OBSERVATION, CC0/CC-BY) + known synonyms when open_count < 15
        if open_count < 15:
            extra_names = [sci]
            syn_map = {
                "oophaga-lehmanni": ["Dendrobates lehmanni"],
                "craugastor-raniformis": ["Eleutherodactylus raniformis"],
                "leucostethus-fraterdanieli": ["Colostethus fraterdanieli"],
            }
            extra_names.extend(syn_map.get(slug, []))
            seen_gbif_urls: set[str] = set()
            for qname in extra_names:
                for gbif_lic_param, norm_lic in (("CC0_1_0", "cc0"), ("CC_BY_4_0", "cc-by")):
                    if open_count >= 35:
                        break
                    q = urllib.parse.urlencode(
                        {
                            "scientificName": qname,
                            "mediaType": "StillImage",
                            "basisOfRecord": "HUMAN_OBSERVATION",
                            "license": gbif_lic_param,
                            "limit": "60",
                        }
                    )
                    try:
                        gresp = http_get_json(f"https://api.gbif.org/v1/occurrence/search?{q}", timeout=20, min_delay_s=0.15)
                    except Exception:
                        continue
                    for occ in gresp.get("results", []):
                        occ_key = str(occ.get("key") or occ.get("gbifID") or "").strip()
                        if not occ_key:
                            continue
                        # Skip if this GBIF record mirrors an iNat observation in holdout
                        occ_id_str = str(occ.get("occurrenceID") or "")
                        if any(str(hobs) in occ_id_str for hobs in excluded_obs):
                            continue
                        user_key = str(occ.get("recordedBy") or occ_key)
                        for m_idx, med in enumerate(occ.get("media") or []):
                            m_url = str(med.get("identifier") or "").strip()
                            if not m_url or m_url in excluded_urls or m_url in seen_gbif_urls:
                                continue
                            # Also check iNaturalist photo URL / ID overlap
                            m_norm = m_url.replace("/original.", "/medium.").replace("/large.", "/medium.")
                            if m_norm in excluded_urls:
                                continue
                            seen_gbif_urls.add(m_url)
                            split = deterministic_split(f"gbif:{slug}:{user_key}:{occ_key}")
                            dest = photos_root / slug / f"gbif_{occ_key}_{m_idx}.jpg"
                            meta = {
                                "taxon_slug": slug,
                                "split": split,
                                "source": "gbif_media",
                                "record_id": f"gbif:{occ_key}:{m_idx}",
                                "url": m_url,
                                "license": norm_lic,
                                "attribution": str(med.get("rightsHolder") or occ.get("recordedBy") or f"GBIF {occ_key}"),
                                "sample_weight": "1.0",
                                "local_path": str(dest),
                                "sha256": "",
                            }
                            download_jobs.append((m_url, dest, meta))
                            open_count += 1
                            if open_count >= 35:
                                break

        # Final fallback to Wikimedia Commons (CC0 / CC-BY) if still < 15 open-license photos
        if open_count < 15:
            import urllib.request as _ur
            for qname in extra_names[:2]:
                if open_count >= 20:
                    break
                wq = urllib.parse.urlencode(
                    {
                        "action": "query",
                        "generator": "search",
                        "gsrsearch": f"{qname} filetype:bitmap",
                        "gsrnamespace": "6",
                        "gsrlimit": "15",
                        "prop": "imageinfo",
                        "iiprop": "url|extmetadata",
                        "format": "json",
                    }
                )
                try:
                    wreq = _ur.Request(
                        f"https://commons.wikimedia.org/w/api.php?{wq}",
                        headers={"User-Agent": "OculiFieldGuide/1.0 (https://github.com/gallelab/oculi)"},
                    )
                    import json as _json
                    wdata = _json.loads(_ur.urlopen(wreq, timeout=20).read())
                    pages = (wdata.get("query") or {}).get("pages") or {}
                    for pid, pinfo in pages.items():
                        ii = (pinfo.get("imageinfo") or [{}])[0]
                        img_u = str(ii.get("url") or "").strip()
                        ext = ii.get("extmetadata") or {}
                        lic_raw = str((ext.get("LicenseShortName") or {}).get("value") or "").lower()
                        if not img_u or img_u in excluded_urls:
                            continue
                        if "nc" in lic_raw or "nd" in lic_raw or "sa" in lic_raw:
                            continue
                        if "cc0" in lic_raw or "public domain" in lic_raw:
                            wlic = "cc0"
                        elif "cc-by" in lic_raw or "cc by" in lic_raw:
                            wlic = "cc-by"
                        else:
                            continue
                        dest = photos_root / slug / f"commons_{pid}.jpg"
                        meta = {
                            "taxon_slug": slug,
                            "split": "train",
                            "source": "wikimedia_commons",
                            "record_id": f"commons:{pid}",
                            "url": img_u,
                            "license": wlic,
                            "attribution": str((ext.get("Artist") or {}).get("value") or f"Wikimedia Commons {pid}")[:120],
                            "sample_weight": "1.0",
                            "local_path": str(dest),
                            "sha256": "",
                        }
                        download_jobs.append((img_u, dest, meta))
                        open_count += 1
                        if open_count >= 20:
                            break
                except Exception:
                    continue

    # 3. Harvest open-licensed "otros" photos (other Colombian species + non-target background classes)
    otros_queries = [
        "Thraupidae",
        "Tyrannidae",
        "Trochilidae",
        "Dendrobatidae",
        "Hylidae",
        "Nymphalidae",
        "Bignoniaceae",
        "Fabaceae",
        "Melastomataceae",
        "Canis familiaris",
        "Felis catus",
    ]
    seen_otros: set[int] = set()
    for oq in otros_queries:
        obs_list = _inat_photo_candidates(oq, COLOMBIA_BOUNDS, per_page=35, photo_license="cc0,cc-by")
        kept_here = 0
        for obs in obs_list:
            obs_id = int(obs.get("id", 0))
            if not obs_id or obs_id in seen_otros:
                continue
            taxon_obj = obs.get("taxon") or {}
            obs_sci = normalize_sci_name(taxon_obj.get("name") or "")
            obs_genus = obs_sci.split(" ")[0] if obs_sci else ""
            if obs_sci in checklist_sci or obs_genus in checklist_sci:
                continue
            photos = obs.get("photos") or []
            if not photos:
                continue
            p0 = photos[0]
            lic = normalize_license(p0.get("license_code") or obs.get("license_code") or "")
            if lic not in PHOTO_TRAIN_LICENSES:
                continue
            img_url = (p0.get("url") or "").replace("square.", "medium.")
            if not img_url:
                continue
            seen_otros.add(obs_id)
            kept_here += 1
            user_login = (obs.get("user") or {}).get("login") or "unknown"
            split = deterministic_split(f"otros:{user_login}:{obs_id}")
            dest = photos_root / "__otros__" / f"inat_{obs_id}.jpg"
            meta = {
                "taxon_slug": "__otros__",
                "split": split,
                "source": "inaturalist_otros",
                "record_id": f"inat:{obs_id}",
                "url": img_url,
                "license": lic,
                "attribution": p0.get("attribution") or f"(c) {user_login} ({lic})",
                "sample_weight": "1.0",
                "local_path": str(dest),
                "sha256": "",
            }
            download_jobs.append((img_url, dest, meta))
            if kept_here >= 25:
                break

    def _download_one(job: tuple[str, Path, dict[str, Any]]) -> dict[str, Any] | None:
        url, dest, meta = job
        try:
            dest.parent.mkdir(parents=True, exist_ok=True)
            if dest.exists() and dest.stat().st_size > 512:
                raw = dest.read_bytes()
            else:
                raw = http_get_bytes(url, timeout=25)
                if len(raw) < 512:
                    return None
                dest.write_bytes(raw)
            meta["sha256"] = sha256_bytes(raw)
            return meta
        except Exception:
            return None

    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
        for res in pool.map(_download_one, download_jobs):
            if res is not None:
                manifest_rows.append(res)

    out_csv = MANIFEST_DIR / "photo_dataset_manifest.csv"
    fieldnames = [
        "taxon_slug",
        "split",
        "source",
        "record_id",
        "url",
        "license",
        "attribution",
        "sample_weight",
        "local_path",
        "sha256",
    ]
    with out_csv.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(manifest_rows)

    print(f"Photo dataset harvested: {len(manifest_rows)} verified images -> {out_csv}")
    return out_csv


def _xc_search(query: str, api_key: str) -> list[dict[str, Any]]:
    if not api_key:
        return []
    q = urllib.parse.urlencode({"query": query, "key": api_key, "per_page": "50"})
    url = f"https://xeno-canto.org/api/3/recordings?{q}"
    try:
        resp = http_get_json(url, timeout=30, min_delay_s=0.35)
        return resp.get("recordings", [])
    except Exception:
        return []


def _gbif_sound_search(sci_name: str, limit: int = 30) -> list[dict[str, Any]]:
    q = urllib.parse.urlencode(
        {
            "scientificName": sci_name,
            "country": "CO",
            "mediaType": "Sound",
            "limit": str(limit),
        }
    )
    try:
        resp = http_get_json(f"https://api.gbif.org/v1/occurrence/search?{q}", timeout=25, min_delay_s=0.15)
        return resp.get("results", [])
    except Exception:
        return []


def harvest_audio(max_per_taxon: int = 20, max_nc_per_taxon: int = 12) -> Path:
    xc_key = os.environ.get("XENO_CANTO_API_KEY", "").strip()
    rows = load_checklist()
    slug_to_sci = {r["slug"]: normalize_sci_name(r["scientific_name"]) for r in rows}
    audio_root = RAW_MEDIA_DIR / "audio"
    audio_nc_root = RAW_MEDIA_DIR / "audio_nc"
    audio_root.mkdir(parents=True, exist_ok=True)
    audio_nc_root.mkdir(parents=True, exist_ok=True)
    MANIFEST_DIR.mkdir(parents=True, exist_ok=True)

    manifest_rows: list[dict[str, Any]] = []
    download_jobs: list[tuple[str, Path, dict[str, Any]]] = []

    # 1. Local user audio in data/audio/<slug>/, data/audio_nc/<slug>/, and eval/local/audio/<slug>/
    for r in rows:
        slug = r["slug"]
        for local_dir, is_nc_flag, lic_val in (
            (DATA_DIR / "audio" / slug, "false", "cc0"),
            (DATA_DIR / "audio_nc" / slug, "true", "cc-by-nc-sa"),
        ):
            if local_dir.exists():
                for ap in sorted(local_dir.iterdir()):
                    if ap.suffix.lower() in {".wav", ".flac", ".mp3", ".ogg", ".m4a"}:
                        raw = ap.read_bytes()
                        manifest_rows.append(
                            {
                                "taxon_slug": slug,
                                "split": "train",
                                "source": "user_local_nc" if is_nc_flag == "true" else "user_local",
                                "record_id": f"local:{slug}:{ap.name}",
                                "url": f"file://{ap.relative_to(DATA_DIR.parent)}",
                                "page_url": f"file://{ap.relative_to(DATA_DIR.parent)}",
                                "license": lic_val,
                                "author": "User verified field recording",
                                "attribution": "User verified field recording",
                                "is_nc": is_nc_flag,
                                "sample_weight": "3.0",
                                "local_path": str(ap),
                                "sha256": sha256_bytes(raw),
                            }
                        )
        eval_dir = EVAL_DIR / "local" / "audio" / slug
        if eval_dir.exists():
            for ap in sorted(eval_dir.iterdir()):
                if ap.suffix.lower() in {".wav", ".flac", ".mp3", ".ogg", ".m4a"}:
                    raw = ap.read_bytes()
                    manifest_rows.append(
                        {
                            "taxon_slug": slug,
                            "split": "eval",
                            "source": "user_eval_local",
                            "record_id": f"eval_local:{slug}:{ap.name}",
                            "url": f"file://{ap.relative_to(EVAL_DIR.parent)}",
                            "page_url": f"file://{ap.relative_to(EVAL_DIR.parent)}",
                            "license": "user_eval",
                            "author": "User golden evaluation recording",
                            "attribution": "User golden evaluation recording",
                            "is_nc": "false",
                            "sample_weight": "1.0",
                            "local_path": str(ap),
                            "sha256": sha256_bytes(raw),
                        }
                    )

    # Load excluded XC IDs from eval/audio_holdout_manifest.csv to prevent evaluation leakage
    excluded_audio_ids: set[str] = set()
    audio_holdout_csv = EVAL_DIR / "audio_holdout_manifest.csv"
    if audio_holdout_csv.exists():
        with audio_holdout_csv.open(encoding="utf-8") as f:
            for hr in csv.DictReader(f):
                rid = str(hr.get("record_id") or "").strip()
                if rid:
                    excluded_audio_ids.add(rid)

    # 2. Colombian Xeno-canto + GBIF Sound recordings for vocal taxa
    vocal_rows = [
        r
        for r in rows
        if r["taxon_group"] in ("birds", "frogs") or r["perch_label"].strip()
    ]
    for r in vocal_rows:
        slug = r["slug"]
        sci = normalize_sci_name(r["scientific_name"])
        rank = r["rank"].strip().lower()
        open_cnt = 0
        nc_cnt = 0
        seen_xc: set[str] = set()

        base_q = f'gen:"{sci}"' if rank == "genus" else f'sp:"{sci}"'
        recs: list[dict[str, Any]] = []
        # Query open-licensed Colombia recordings first, then global open if needed
        for lic_tag in ("BY-SA", "BY", "CC0"):
            recs.extend(_xc_search(f'{base_q} cnt:"Colombia" lic:{lic_tag}', xc_key))
        if len(recs) < max_per_taxon:
            for lic_tag in ("BY-SA", "BY", "CC0"):
                recs.extend(_xc_search(f"{base_q} lic:{lic_tag}", xc_key))
        # Query CC-BY-NC-SA / CC-BY-NC (non-commercial) for separate NC probes, excluding ND
        if max_nc_per_taxon > 0:
            nc_col_recs: list[dict[str, Any]] = []
            for lic_tag in ("BY-NC-SA", "BY-NC"):
                nc_col_recs.extend(_xc_search(f'{base_q} cnt:"Colombia" lic:{lic_tag}', xc_key))
            recs.extend(nc_col_recs)
            if len(recs) < max_per_taxon:
                for lic_tag in ("BY-NC-SA", "BY-NC"):
                    recs.extend(_xc_search(f"{base_q} lic:{lic_tag}", xc_key))

        for rec in recs:
            xc_id = str(rec.get("id", "")).strip()
            rid = f"XC{xc_id}"
            if not xc_id or xc_id in seen_xc or rid in excluded_audio_ids:
                continue
            seen_xc.add(xc_id)
            file_url = str(rec.get("file", "")).strip()
            if file_url.startswith("//"):
                file_url = "https:" + file_url
            if not file_url:
                continue
            lic = normalize_license(str(rec.get("lic", "")))
            if not lic or "nd" in lic:
                continue
            length_str = str(rec.get("length", "0:00"))
            # Skip ultra-long soundscapes > 4 minutes to keep CI fast
            try:
                mins, secs = [int(x) for x in length_str.split(":")[-2:]]
                if mins * 60 + secs > 240:
                    continue
            except Exception:
                pass

            if lic in AUDIO_TRAIN_LICENSES and open_cnt < max_per_taxon:
                split = deterministic_split(f"xc:{slug}:{xc_id}")
                open_cnt += 1
                is_nc_flag = "false"
                dest = audio_root / slug / f"xc_{xc_id}.mp3"
            elif lic in AUDIO_NC_TRAIN_LICENSES and nc_cnt < max_nc_per_taxon:
                split = deterministic_split(f"xc_nc:{slug}:{xc_id}")
                nc_cnt += 1
                is_nc_flag = "true"
                dest = audio_nc_root / slug / f"xc_{xc_id}.mp3"
            else:
                continue

            author = str(rec.get("rec") or "unknown").strip() or "unknown"
            page_url = f"https://xeno-canto.org/{xc_id}"
            meta = {
                "taxon_slug": slug,
                "split": split,
                "source": "xeno-canto",
                "record_id": rid,
                "url": file_url,
                "page_url": page_url,
                "license": lic,
                "author": author,
                "attribution": f"{rid} {author} ({lic})",
                "is_nc": is_nc_flag,
                "sample_weight": "1.0",
                "local_path": str(dest),
                "sha256": "",
            }
            download_jobs.append((file_url, dest, meta))

        # Supplement frogs/insects with GBIF Colombia Sound records (e.g., iNaturalist/Fonoteca)
        if open_cnt < max_per_taxon and r["taxon_group"] in ("frogs", "insects"):
            for occ in _gbif_sound_search(sci, limit=30):
                occ_key = occ.get("key")
                lic = normalize_license(str(occ.get("license", "")))
                for m in occ.get("media") or []:
                    if (m.get("type") or "").lower() != "sound":
                        continue
                    m_url = m.get("identifier") or ""
                    m_lic = normalize_license(str(m.get("license") or lic))
                    if not m_url or not m_lic or "nd" in m_lic:
                        continue
                    if m_lic in AUDIO_TRAIN_LICENSES and open_cnt < max_per_taxon:
                        split = deterministic_split(f"gbifsnd:{slug}:{occ_key}")
                        open_cnt += 1
                        is_nc_flag = "false"
                        dest_root = audio_root
                    elif m_lic in AUDIO_NC_TRAIN_LICENSES and nc_cnt < max_nc_per_taxon:
                        split = deterministic_split(f"gbifsnd_nc:{slug}:{occ_key}")
                        nc_cnt += 1
                        is_nc_flag = "true"
                        dest_root = audio_nc_root
                    else:
                        continue
                    ext = Path(urllib.parse.urlparse(m_url).path).suffix or ".mp3"
                    dest = dest_root / slug / f"gbif_{occ_key}{ext}"
                    rec_by = str(occ.get("recordedBy") or "unknown").strip() or "unknown"
                    meta = {
                        "taxon_slug": slug,
                        "split": split,
                        "source": "gbif_sound",
                        "record_id": f"gbif:{occ_key}",
                        "url": m_url,
                        "page_url": f"https://www.gbif.org/occurrence/{occ_key}",
                        "license": m_lic,
                        "author": rec_by,
                        "attribution": f"GBIF #{occ_key} {rec_by} ({m_lic})",
                        "is_nc": is_nc_flag,
                        "sample_weight": "1.0",
                        "local_path": str(dest),
                        "sha256": "",
                    }
                    download_jobs.append((m_url, dest, meta))
                    break

    # 3. Harvest Colombian non-checklist soundscapes / background calls for "ruido/otros"
    checklist_sci = {normalize_sci_name(r["scientific_name"]) for r in rows}
    for bg_query in ['grp:"frogs" cnt:"Colombia"', 'grp:"grasshoppers" cnt:"Colombia"', 'cnt:"Colombia" q:"C"']:
        for rec in _xc_search(bg_query, xc_key)[:25]:
            rec_sci = normalize_sci_name(f"{rec.get('gen', '')} {rec.get('sp', '')}")
            rec_gen = normalize_sci_name(str(rec.get("gen", "")))
            if rec_sci in checklist_sci or rec_gen in checklist_sci:
                continue
            lic = normalize_license(str(rec.get("lic", "")))
            if lic not in AUDIO_TRAIN_LICENSES:
                continue
            xc_id = str(rec.get("id", "")).strip()
            file_url = str(rec.get("file", "")).strip()
            if file_url.startswith("//"):
                file_url = "https:" + file_url
            if not xc_id or not file_url:
                continue
            split = deterministic_split(f"ruido:{xc_id}")
            dest = audio_root / "__ruido_otros__" / f"xc_{xc_id}.mp3"
            author = str(rec.get("rec") or "unknown").strip() or "unknown"
            meta = {
                "taxon_slug": "__ruido_otros__",
                "split": split,
                "source": "xeno-canto_otros",
                "record_id": f"XC{xc_id}",
                "url": file_url,
                "page_url": f"https://xeno-canto.org/{xc_id}",
                "license": lic,
                "author": author,
                "attribution": f"XC{xc_id} {author} ({lic})",
                "is_nc": "false",
                "sample_weight": "1.0",
                "local_path": str(dest),
                "sha256": "",
            }
            download_jobs.append((file_url, dest, meta))

    def _download_audio(job: tuple[str, Path, dict[str, Any]]) -> dict[str, Any] | None:
        url, dest, meta = job
        try:
            dest.parent.mkdir(parents=True, exist_ok=True)
            if dest.exists() and dest.stat().st_size > 1024:
                raw = dest.read_bytes()
            else:
                raw = http_get_bytes(url, timeout=35)
                if len(raw) < 1024 or len(raw) > 25_000_000:
                    return None
                dest.write_bytes(raw)
            meta["sha256"] = sha256_bytes(raw)
            return meta
        except Exception:
            return None

    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        for res in pool.map(_download_audio, download_jobs):
            if res is not None:
                manifest_rows.append(res)

    out_csv = MANIFEST_DIR / "audio_dataset_manifest.csv"
    fieldnames = [
        "taxon_slug",
        "split",
        "source",
        "record_id",
        "url",
        "page_url",
        "license",
        "author",
        "attribution",
        "is_nc",
        "sample_weight",
        "local_path",
        "sha256",
    ]
    with out_csv.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(manifest_rows)

    credits_csv = DATA_DIR / "audio_credits.csv"
    credit_fields = [
        "taxon_slug",
        "scientific_name",
        "record_id",
        "source",
        "license",
        "author",
        "url",
        "is_nc",
    ]
    credit_rows: list[dict[str, str]] = []
    seen_credits: set[tuple[str, str]] = set()
    for mr in sorted(manifest_rows, key=lambda x: (x["taxon_slug"], x["record_id"])):
        if mr["taxon_slug"] == "__ruido_otros__" or mr["split"] == "eval":
            continue
        key = (mr["taxon_slug"], mr["record_id"])
        if key in seen_credits:
            continue
        seen_credits.add(key)
        credit_rows.append(
            {
                "taxon_slug": mr["taxon_slug"],
                "scientific_name": slug_to_sci.get(mr["taxon_slug"], mr["taxon_slug"]),
                "record_id": mr["record_id"],
                "source": mr["source"],
                "license": mr["license"].upper(),
                "author": mr["author"],
                "url": mr.get("page_url") or mr["url"],
                "is_nc": mr["is_nc"],
            }
        )
    with credits_csv.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=credit_fields)
        writer.writeheader()
        writer.writerows(credit_rows)

    print(
        f"Audio dataset harvested: {len(manifest_rows)} verified clips -> {out_csv} "
        f"({len(credit_rows)} credits -> {credits_csv})"
    )
    return out_csv


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--modality", choices=["photos", "audio", "all"], default="all")
    parser.add_argument("--max-photos-per-taxon", type=int, default=60)
    parser.add_argument("--max-audio-per-taxon", type=int, default=18)
    args = parser.parse_args()

    if args.modality in ("photos", "all"):
        harvest_photos(max_per_taxon=args.max_photos_per_taxon)
    if args.modality in ("audio", "all"):
        harvest_audio(max_per_taxon=args.max_audio_per_taxon)


if __name__ == "__main__":
    main()
