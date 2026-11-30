#!/usr/bin/env python3
"""Incremental CI head retrainer triggered when user adds media under data/photos/ or data/audio/.

Downloads the existing SHA-pinned ONNX backbones and map artifacts from gallelab/oculi-models
(when models_manifest.json already exists), harvests open-licensed + user media (weighting user
media 3.0x), recomputes embeddings, retrains vision heads + audio probes, and republishes.
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

from huggingface_hub import hf_hub_download

from oculi_common import ASSETS_DIR, REPO_ROOT


def main() -> None:
    manifest_path = ASSETS_DIR / "models_manifest.json"
    if not manifest_path.exists():
        print("No existing models_manifest.json found; falling back to full Slice 0 export.")
        subprocess.run([sys.executable, "scripts/fetch_datasets.py", "--modality", "all"], check=True)
        subprocess.run([sys.executable, "scripts/extract_pmtiles.py"], check=True)
        subprocess.run([sys.executable, "scripts/export_vision.py"], check=True)
        subprocess.run([sys.executable, "scripts/train_vision_heads.py"], check=True)
        subprocess.run([sys.executable, "scripts/export_audio.py"], check=True)
        subprocess.run([sys.executable, "scripts/generate_golden_vectors.py"], check=True)
        subprocess.run([sys.executable, "scripts/publish_core_pack.py"], check=True)
        return

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    files_by_id = {f["id"]: f for f in manifest.get("files", [])}

    # Reuse existing offline map artifacts from HF instead of re-extracting Planet PMTiles
    map_dir = REPO_ROOT / "build_artifacts" / "maps"
    map_dir.mkdir(parents=True, exist_ok=True)
    pm_entry = files_by_id["offline_map_pmtiles"]
    st_entry = files_by_id["offline_map_styles_glyphs_sprites"]

    pm_dl = Path(
        hf_hub_download(repo_id=pm_entry["hfRepo"], revision=pm_entry["revision"], filename=pm_entry["path"])
    )
    st_dl = Path(
        hf_hub_download(repo_id=st_entry["hfRepo"], revision=st_entry["revision"], filename=st_entry["path"])
    )
    z15_copy = map_dir / "cali_valle_z15.pmtiles"
    st_copy = map_dir / "map_style_assets.tar.gz"
    z15_copy.write_bytes(pm_dl.read_bytes())
    st_copy.write_bytes(st_dl.read_bytes())

    (map_dir / "map_export_manifest.json").write_text(
        json.dumps(
            {
                "protomaps_planet_build": "reused_from_manifest",
                "planet_url": "hf_reused",
                "bbox_valle": [-77.00, 3.15, -76.35, 3.90],
                "bbox_cali_metro": [-76.62, 3.30, -76.45, 3.55],
                "z15_full": {
                    "path": str(z15_copy),
                    "size_bytes": z15_copy.stat().st_size,
                    "size_mb": round(z15_copy.stat().st_size / (1024 * 1024), 2),
                    "sha256": pm_entry["sha256"],
                },
                "z14_regional": {
                    "path": str(z15_copy),
                    "size_bytes": z15_copy.stat().st_size,
                    "size_mb": round(z15_copy.stat().st_size / (1024 * 1024), 2),
                    "sha256": pm_entry["sha256"],
                },
                "cali_metro_z15": {
                    "path": str(z15_copy),
                    "size_bytes": z15_copy.stat().st_size,
                    "size_mb": round(z15_copy.stat().st_size / (1024 * 1024), 2),
                    "sha256": pm_entry["sha256"],
                },
                "style_bundle": {
                    "path": str(st_copy),
                    "size_bytes": st_copy.stat().st_size,
                    "size_mb": round(st_copy.stat().st_size / (1024 * 1024), 2),
                    "sha256": st_entry["sha256"],
                },
            },
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )

    subprocess.run([sys.executable, "scripts/fetch_datasets.py", "--modality", "all"], check=True)
    subprocess.run([sys.executable, "scripts/export_vision.py"], check=True)
    subprocess.run([sys.executable, "scripts/train_vision_heads.py"], check=True)
    subprocess.run([sys.executable, "scripts/export_audio.py"], check=True)
    subprocess.run([sys.executable, "scripts/generate_golden_vectors.py"], check=True)
    subprocess.run([sys.executable, "scripts/publish_core_pack.py"], check=True)


if __name__ == "__main__":
    main()
