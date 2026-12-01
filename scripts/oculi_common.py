#!/usr/bin/env python3
"""Shared constants, geo helpers, and HTTP caching utilities for Oculi Slice 0."""

from __future__ import annotations

import csv
import hashlib
import json
import math
import re
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
DATA_DIR = REPO_ROOT / "data"
CACHE_DIR = DATA_DIR / "cache"
SPECIES_DIR = DATA_DIR / "species"
EVAL_DIR = REPO_ROOT / "eval"
ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets"

# Cali + Farallones de Cali + Km 18 + Dagua + San Cipriano
# [min_lon, min_lat, max_lon, max_lat]
BBOX_VALLE = (-77.00, 3.15, -76.35, 3.90)
BBOX_CALI_METRO = (-76.62, 3.30, -76.45, 3.55)

# Upstream pinned repositories and 40-char commit SHAs (never "main")
BIOCAP_REPO = "imageomics/biocap"
BIOCAP_REV = "4e544d1d08781b6afee77bd7c1a85d04bd567d1b"

BIOCLIP2_REPO = "imageomics/bioclip-2"
BIOCLIP2_REV = "2957b322090f9cb17ae72c71981c7218a28d81e0"

DINOV2_REPO = "facebook/dinov2-small"
DINOV2_REV = "ed25f3a31f01632728cabb09d1542f84ab7b0056"

PERCH_ONNX_REPO = "justinchuby/Perch-onnx"
PERCH_ONNX_REV = "da88bf8c37c0b3068fc706fe509f633b9fbd28c1"

PERCH_META_REPO = "cgeorgiaw/Perch"
PERCH_META_REV = "c3c3c816976a6c1bb75140b8fbaef7397a6f708f"

TARGET_HF_REPO = "Juangalle/oculi-models"

USER_AGENT = "OculiFieldGuideCI/1.0 (https://github.com/gallelab/oculi)"

CHECKLIST_COLUMNS = [
    "slug",
    "scientific_name",
    "rank",
    "common_name_es",
    "common_name_en",
    "taxon_group",
    "habitat_tags",
    "ebird_code",
    "gbif_key",
    "perch_label",
    "occurrence_evidence",
    "status",
]

GENERIC_DISTRACTOR_PROMPTS = [
    "a photo of a person",
    "a photo of a human hand",
    "a photo of a domestic dog (Canis lupus familiaris)",
    "a photo of a domestic cat (Felis catus)",
    "a photo of a building or house",
    "a photo of a car or road vehicle",
    "a close-up photo of a generic green leaf",
    "a close-up photo of an ornamental garden flower",
    "a photo of clouds and blue sky",
    "a photo of rocks, soil, or tree bark background",
]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def http_get_bytes(
    url: str,
    headers: dict[str, str] | None = None,
    timeout: int = 30,
    max_retries: int = 4,
    min_delay_s: float = 0.0,
) -> bytes:
    if min_delay_s > 0:
        time.sleep(min_delay_s)
    req_headers = {"User-Agent": USER_AGENT}
    if headers:
        req_headers.update(headers)
    last_err: Exception | None = None
    for attempt in range(max_retries):
        try:
            req = urllib.request.Request(url, headers=req_headers)
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return resp.read()
        except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError) as err:
            last_err = err
            if isinstance(err, urllib.error.HTTPError) and err.code in (400, 401, 403, 404):
                raise
            sleep_s = (2**attempt) * 0.8
            time.sleep(sleep_s)
    assert last_err is not None
    raise last_err


def http_get_json(url: str, timeout: int = 30, min_delay_s: float = 0.0) -> Any:
    raw = http_get_bytes(url, timeout=timeout, min_delay_s=min_delay_s)
    return json.loads(raw.decode("utf-8"))


def normalize_sci_name(name: str) -> str:
    """Normalize scientific name to 'Genus epithet' (or 'Genus' for genus rank)."""
    cleaned = re.sub(r"\s+", " ", name.strip())
    parts = cleaned.split(" ")
    if not parts:
        return ""
    if len(parts) == 1:
        return parts[0].capitalize()
    return f"{parts[0].capitalize()} {parts[1].lower()}"


def haversine_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r_km = 6371.0088
    phi1, phi2 = math.radians(lat1), math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlambda = math.radians(lon2 - lon1)
    a = math.sin(dphi / 2.0) ** 2 + math.cos(phi1) * math.cos(phi2) * math.sin(dlambda / 2.0) ** 2
    return 2.0 * r_km * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1.0 - a)))


def distance_to_bbox_km(
    lat: float,
    lon: float,
    bbox: tuple[float, float, float, float] = BBOX_VALLE,
) -> float:
    min_lon, min_lat, max_lon, max_lat = bbox
    clamped_lat = min(max(lat, min_lat), max_lat)
    clamped_lon = min(max(lon, min_lon), max_lon)
    if clamped_lat == lat and clamped_lon == lon:
        return 0.0
    return haversine_km(lat, lon, clamped_lat, clamped_lon)


def load_checklist(path: Path | None = None) -> list[dict[str, str]]:
    target = path or (DATA_DIR / "checklist_valle.csv")
    with target.open("r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        if list(reader.fieldnames or []) != CHECKLIST_COLUMNS:
            raise ValueError(
                f"Checklist columns mismatch: got {reader.fieldnames}, expected {CHECKLIST_COLUMNS}"
            )
        return list(reader)


def save_checklist(rows: list[dict[str, str]], path: Path | None = None) -> None:
    target = path or (DATA_DIR / "checklist_valle.csv")
    target.parent.mkdir(parents=True, exist_ok=True)
    with target.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=CHECKLIST_COLUMNS)
        writer.writeheader()
        for row in rows:
            writer.writerow({col: row.get(col, "") for col in CHECKLIST_COLUMNS})
