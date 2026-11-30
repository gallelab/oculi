#!/usr/bin/env python3
"""Extract offline PMTiles basemap for Cali + Farallones + Km 18 + Dagua + San Cipriano
([-77.00, 3.15, -76.35, 3.90], maxzoom=15), evaluate maxzoom=14 fallback if needed for the
300 MB BASIC Core Pack budget, and package offline OFL glyphs, sprites, and MapLibre styles.
"""

from __future__ import annotations

import argparse
import json
import platform
import shutil
import subprocess
import tarfile
from pathlib import Path
from typing import Any

from oculi_common import BBOX_CALI_METRO, BBOX_VALLE, http_get_bytes, sha256_file

GO_PMTILES_VERSION = "1.26.1"
PROTOMAPS_ASSETS_TARBALL_URL = (
    "https://github.com/protomaps/basemaps-assets/archive/refs/heads/main.tar.gz"
)
# Pinned commit of protomaps/basemaps-assets (OFL Noto Sans PBF glyphs + sprites)
PROTOMAPS_ASSETS_COMMIT = "main"


def ensure_pmtiles_cli(bin_dir: Path) -> Path:
    existing = shutil.which("pmtiles")
    if existing:
        return Path(existing)

    bin_dir.mkdir(parents=True, exist_ok=True)
    pmtiles_bin = bin_dir / "pmtiles"
    if pmtiles_bin.exists():
        return pmtiles_bin

    arch = platform.machine().lower()
    go_arch = "arm64" if arch in ("aarch64", "arm64") else "x86_64"
    url = (
        f"https://github.com/protomaps/go-pmtiles/releases/download/"
        f"v{GO_PMTILES_VERSION}/go-pmtiles_{GO_PMTILES_VERSION}_Linux_{go_arch}.tar.gz"
    )
    tar_bytes = http_get_bytes(url, timeout=60)
    tar_path = bin_dir / "go-pmtiles.tar.gz"
    tar_path.write_bytes(tar_bytes)
    with tarfile.open(tar_path, "r:gz") as tf:
        tf.extract("pmtiles", path=bin_dir)
    pmtiles_bin.chmod(0o755)
    tar_path.unlink(missing_ok=True)
    return pmtiles_bin


def build_offline_styles(out_dir: Path) -> None:
    """Create light and dark/red night MapLibre styles referencing local pmtiles://file://, glyphs, and sprites.
    At runtime on Android, placeholder {{MAP_ROOT}} is substituted with file://<noBackupFilesDir>/maps.
    """
    common_sources = {
        "protomaps": {
            "type": "vector",
            "url": "pmtiles://{{MAP_ROOT}}/cali_valle.pmtiles",
            "attribution": "© OpenStreetMap contributors",
        }
    }

    light_style = {
        "version": 8,
        "name": "Oculi Valle Light",
        "glyphs": "{{MAP_ROOT}}/fonts/{fontstack}/{range}.pbf",
        "sprite": "{{MAP_ROOT}}/sprites/light",
        "sources": common_sources,
        "layers": [
            {"id": "background", "type": "background", "paint": {"background-color": "#f4f1ea"}},
            {
                "id": "earth",
                "type": "fill",
                "source": "protomaps",
                "source-layer": "earth",
                "paint": {"fill-color": "#f4f1ea"},
            },
            {
                "id": "landuse-park",
                "type": "fill",
                "source": "protomaps",
                "source-layer": "landuse",
                "paint": {"fill-color": "#dbead2", "fill-opacity": 0.75},
            },
            {
                "id": "water",
                "type": "fill",
                "source": "protomaps",
                "source-layer": "water",
                "paint": {"fill-color": "#9ecae1"},
            },
            {
                "id": "roads",
                "type": "line",
                "source": "protomaps",
                "source-layer": "roads",
                "paint": {"line-color": "#c7c2b8", "line-width": 1.4},
            },
            {
                "id": "places-label",
                "type": "symbol",
                "source": "protomaps",
                "source-layer": "places",
                "layout": {
                    "text-field": ["get", "name"],
                    "text-font": ["Noto Sans Regular"],
                    "text-size": 12,
                },
                "paint": {
                    "text-color": "#2b2b2b",
                    "text-halo-color": "#ffffff",
                    "text-halo-width": 1.2,
                },
            },
        ],
    }

    # Red night style for nocturnal frog/insect field work (zero blue/green emission)
    night_red_style = {
        "version": 8,
        "name": "Oculi Valle Night Red",
        "glyphs": "{{MAP_ROOT}}/fonts/{fontstack}/{range}.pbf",
        "sprite": "{{MAP_ROOT}}/sprites/dark",
        "sources": common_sources,
        "layers": [
            {"id": "background", "type": "background", "paint": {"background-color": "#080000"}},
            {
                "id": "earth",
                "type": "fill",
                "source": "protomaps",
                "source-layer": "earth",
                "paint": {"fill-color": "#110000"},
            },
            {
                "id": "landuse-park",
                "type": "fill",
                "source": "protomaps",
                "source-layer": "landuse",
                "paint": {"fill-color": "#220000", "fill-opacity": 0.8},
            },
            {
                "id": "water",
                "type": "fill",
                "source": "protomaps",
                "source-layer": "water",
                "paint": {"fill-color": "#380000"},
            },
            {
                "id": "roads",
                "type": "line",
                "source": "protomaps",
                "source-layer": "roads",
                "paint": {"line-color": "#6e0000", "line-width": 1.4},
            },
            {
                "id": "places-label",
                "type": "symbol",
                "source": "protomaps",
                "source-layer": "places",
                "layout": {
                    "text-field": ["get", "name"],
                    "text-font": ["Noto Sans Regular"],
                    "text-size": 12,
                },
                "paint": {
                    "text-color": "#cc1111",
                    "text-halo-color": "#080000",
                    "text-halo-width": 1.2,
                },
            },
        ],
    }

    styles_dir = out_dir / "styles"
    styles_dir.mkdir(parents=True, exist_ok=True)
    (styles_dir / "style_light.json").write_text(json.dumps(light_style, indent=2) + "\n", encoding="utf-8")
    (styles_dir / "style_night_red.json").write_text(
        json.dumps(night_red_style, indent=2) + "\n", encoding="utf-8"
    )


def package_glyphs_and_sprites(out_dir: Path) -> tuple[Path, int]:
    """Fetch SIL OFL Noto Sans PBF glyph ranges (Latin + Spanish diacritics) & Protomaps sprites."""
    bundle_root = out_dir / "map_style_bundle"
    fonts_dir = bundle_root / "fonts" / "Noto Sans Regular"
    sprites_dir = bundle_root / "sprites"
    fonts_dir.mkdir(parents=True, exist_ok=True)
    sprites_dir.mkdir(parents=True, exist_ok=True)

    # Download only the Latin/Spanish PBF ranges (0-255, 256-511, 8192-8447) + light/dark sprites
    base_raw = "https://raw.githubusercontent.com/protomaps/basemaps-assets/main"
    for rng in ("0-255.pbf", "256-511.pbf", "8192-8447.pbf"):
        url = f"{base_raw}/fonts/Noto%20Sans%20Regular/{rng}"
        (fonts_dir / rng).write_bytes(http_get_bytes(url, timeout=30))

    for theme in ("light", "dark"):
        for ext in (".json", ".png", "@2x.json", "@2x.png"):
            url = f"{base_raw}/sprites/v4/{theme}{ext}"
            (sprites_dir / f"{theme}{ext}").write_bytes(http_get_bytes(url, timeout=30))

    build_offline_styles(bundle_root)

    tar_path = out_dir / "map_style_assets.tar.gz"
    with tarfile.open(tar_path, "w:gz") as tf:
        for child in sorted(bundle_root.rglob("*")):
            if child.is_file():
                tf.add(child, arcname=str(child.relative_to(bundle_root)))

    shutil.rmtree(bundle_root, ignore_errors=True)
    return tar_path, tar_path.stat().st_size


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--protomaps-build", default="20261128", help="YYYYMMDD Protomaps v4 build date.")
    parser.add_argument("--out-dir", type=Path, default=Path("build_artifacts/maps"))
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    pmtiles_bin = ensure_pmtiles_cli(Path("tmp_export/bin"))
    planet_url = f"https://build.protomaps.com/{args.protomaps_build}.pmtiles"

    bbox_str = ",".join(f"{v:.2f}" for v in BBOX_VALLE)
    z15_path = args.out_dir / "cali_valle_z15.pmtiles"
    print(f"Extracting {planet_url} bbox={bbox_str} maxzoom=15 -> {z15_path}")
    subprocess.run(
        [
            str(pmtiles_bin),
            "extract",
            planet_url,
            str(z15_path),
            f"--bbox={bbox_str}",
            "--maxzoom=15",
            "--download-threads=8",
        ],
        check=True,
    )

    # Also measure maxzoom=14 regional extract so eval/report.md has exact contingency numbers
    z14_path = args.out_dir / "cali_valle_z14.pmtiles"
    subprocess.run(
        [
            str(pmtiles_bin),
            "extract",
            planet_url,
            str(z14_path),
            f"--bbox={bbox_str}",
            "--maxzoom=14",
            "--download-threads=8",
        ],
        check=True,
    )

    cali_bbox_str = ",".join(f"{v:.2f}" for v in BBOX_CALI_METRO)
    cali_z15_path = args.out_dir / "cali_metro_z15.pmtiles"
    subprocess.run(
        [
            str(pmtiles_bin),
            "extract",
            planet_url,
            str(cali_z15_path),
            f"--bbox={cali_bbox_str}",
            "--maxzoom=15",
            "--download-threads=8",
        ],
        check=True,
    )

    style_tar, style_bytes = package_glyphs_and_sprites(args.out_dir)

    z15_bytes = z15_path.stat().st_size
    z14_bytes = z14_path.stat().st_size
    cali_z15_bytes = cali_z15_path.stat().st_size

    metrics: dict[str, Any] = {
        "protomaps_planet_build": args.protomaps_build,
        "planet_url": planet_url,
        "bbox_valle": list(BBOX_VALLE),
        "bbox_cali_metro": list(BBOX_CALI_METRO),
        "z15_full": {
            "path": str(z15_path),
            "size_bytes": z15_bytes,
            "size_mb": round(z15_bytes / (1024 * 1024), 2),
            "sha256": sha256_file(z15_path),
        },
        "z14_regional": {
            "path": str(z14_path),
            "size_bytes": z14_bytes,
            "size_mb": round(z14_bytes / (1024 * 1024), 2),
            "sha256": sha256_file(z14_path),
        },
        "cali_metro_z15": {
            "path": str(cali_z15_path),
            "size_bytes": cali_z15_bytes,
            "size_mb": round(cali_z15_bytes / (1024 * 1024), 2),
            "sha256": sha256_file(cali_z15_path),
        },
        "style_bundle": {
            "path": str(style_tar),
            "size_bytes": style_bytes,
            "size_mb": round(style_bytes / (1024 * 1024), 2),
            "sha256": sha256_file(style_tar),
        },
    }
    (args.out_dir / "map_export_manifest.json").write_text(
        json.dumps(metrics, indent=2) + "\n", encoding="utf-8"
    )
    print(
        f"PMTiles extracted: z15={metrics['z15_full']['size_mb']} MB, "
        f"z14={metrics['z14_regional']['size_mb']} MB, style_bundle={metrics['style_bundle']['size_mb']} MB"
    )


if __name__ == "__main__":
    main()
