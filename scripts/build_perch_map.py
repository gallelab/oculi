#!/usr/bin/env python3
"""Build Perch 2.0 label map (assets/perch_map.bin + perch_map_meta.json) with strict CI checks."""

from __future__ import annotations

import argparse
import csv
import json
import struct
import sys
from pathlib import Path
from typing import Any

from oculi_common import (
    ASSETS_DIR,
    CACHE_DIR,
    DATA_DIR,
    PERCH_META_REPO,
    PERCH_META_REV,
    http_get_bytes,
    load_checklist,
    normalize_sci_name,
)

PERCH_LABELS_URL = (
    f"https://huggingface.co/{PERCH_META_REPO}/resolve/{PERCH_META_REV}/assets/labels.csv"
)
PERCH_EBIRD2021_URL = (
    f"https://huggingface.co/{PERCH_META_REPO}/resolve/{PERCH_META_REV}/assets/perch_v2_ebird_classes.csv"
)


def load_perch_label_tables(perch_assets_dir: Path | None = None) -> tuple[list[str], list[str]]:
    if perch_assets_dir is not None and (perch_assets_dir / "labels.csv").exists():
        labels_raw = (perch_assets_dir / "labels.csv").read_text(encoding="utf-8")
        ebird_path = perch_assets_dir / "perch_v2_ebird_classes.csv"
        ebird_raw = ebird_path.read_text(encoding="utf-8") if ebird_path.exists() else ""
    else:
        CACHE_DIR.mkdir(parents=True, exist_ok=True)
        labels_cache = CACHE_DIR / "perch_v2_labels.csv"
        ebird_cache = CACHE_DIR / "perch_v2_ebird_classes.csv"
        if not labels_cache.exists():
            labels_cache.write_bytes(http_get_bytes(PERCH_LABELS_URL, timeout=30))
        if not ebird_cache.exists():
            ebird_cache.write_bytes(http_get_bytes(PERCH_EBIRD2021_URL, timeout=30))
        labels_raw = labels_cache.read_text(encoding="utf-8")
        ebird_raw = ebird_cache.read_text(encoding="utf-8")

    label_lines = [ln.strip() for ln in labels_raw.splitlines() if ln.strip()]
    # Skip header line ('inat2024_fsd50k')
    labels = label_lines[1:]
    ebird_lines = [ln.strip() for ln in ebird_raw.splitlines() if ln.strip()]
    ebird_codes = ebird_lines[1:] if len(ebird_lines) == len(labels) + 1 else [""] * len(labels)
    if len(labels) != 14795:
        raise ValueError(f"Expected 14,795 Perch classes after header, got {len(labels)}")
    return labels, ebird_codes


def load_synonyms(path: Path) -> list[dict[str, str]]:
    if not path.exists():
        return []
    with path.open("r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        expected = ["old_name", "new_name", "relation", "source"]
        if list(reader.fieldnames or []) != expected:
            raise ValueError(f"taxonomy_synonyms.csv columns must be {expected}, got {reader.fieldnames}")
        return list(reader)


def build_perch_mapping(
    checklist_rows: list[dict[str, str]],
    perch_labels: list[str],
    perch_ebird2021: list[str],
    synonyms_rows: list[dict[str, str]],
) -> tuple[list[list[int]], list[dict[str, Any]], list[str]]:
    errors: list[str] = []

    # Build normalized name -> list of Perch indices
    norm_to_indices: dict[str, list[int]] = {}
    exact_to_indices: dict[str, list[int]] = {}
    for idx, raw_label in enumerate(perch_labels):
        exact_to_indices.setdefault(raw_label, []).append(idx)
        norm = normalize_sci_name(raw_label)
        norm_to_indices.setdefault(norm, []).append(idx)

    # Organize synonyms keyed by new_name (checklist current name)
    by_new_name: dict[str, list[dict[str, str]]] = {}
    for syn in synonyms_rows:
        rel = syn["relation"].strip().lower()
        if rel not in ("rename", "split", "lump"):
            errors.append(f"Invalid relation '{rel}' in taxonomy_synonyms.csv for {syn}")
            continue
        new_norm = normalize_sci_name(syn["new_name"])
        old_norm = normalize_sci_name(syn["old_name"])
        by_new_name.setdefault(new_norm, []).append(
            {
                "old_name": old_norm,
                "new_name": new_norm,
                "relation": rel,
                "source": syn["source"].strip(),
            }
        )

    global_used_indices: dict[int, str] = {}
    mapped_indices_per_taxon: list[list[int]] = []
    meta_entries: list[dict[str, Any]] = []

    for row in checklist_rows:
        slug = row["slug"].strip()
        sci = normalize_sci_name(row["scientific_name"])
        rank = row["rank"].strip().lower()
        explicit_perch = row["perch_label"].strip()
        syn_rules = by_new_name.get(sci, [])

        chosen_indices: list[int] = []
        mapping_mode = "none"
        flagged_split = False
        notes: list[str] = []

        if explicit_perch:
            # Explicit perch_label in checklist (may be semicolon-separated for lumps)
            explicit_parts = [p.strip() for p in explicit_perch.split(";") if p.strip()]
            for part in explicit_parts:
                matches = exact_to_indices.get(part) or norm_to_indices.get(normalize_sci_name(part))
                if not matches:
                    errors.append(
                        f"Taxon '{slug}' ({sci}): explicit perch_label '{part}' is missing from Perch labels.csv"
                    )
                elif len(matches) > 1:
                    errors.append(
                        f"Taxon '{slug}' ({sci}): explicit perch_label '{part}' matches multiple Perch rows {matches}"
                    )
                else:
                    chosen_indices.extend(matches)

            # Check if explicit mapping came from a split/rename/lump rule for auditability
            rels = {r["relation"] for r in syn_rules}
            if "split" in rels:
                flagged_split = True
                mapping_mode = "explicit+split"
                notes.append(
                    "Mapped from pre-split Perch label because a single daughter species occurs in Valle del Cauca"
                )
            elif "lump" in rels or len(explicit_parts) > 1:
                mapping_mode = "lump"
            elif "rename" in rels:
                mapping_mode = "rename"
            else:
                mapping_mode = "exact"

        elif rank == "species" and row["taxon_group"].strip().lower() in ("birds", "frogs"):
            direct = norm_to_indices.get(sci, [])
            if len(direct) > 1:
                errors.append(
                    f"Taxon '{slug}' ({sci}): ambiguous direct match in Perch labels.csv indices={direct}"
                )
            elif len(direct) == 1 and not syn_rules:
                chosen_indices = list(direct)
                mapping_mode = "direct_scientific_name"
            elif syn_rules:
                rels = {r["relation"] for r in syn_rules}
                if rels == {"lump"}:
                    if direct:
                        chosen_indices.extend(direct)
                    for r in syn_rules:
                        m = norm_to_indices.get(r["old_name"], [])
                        if not m:
                            errors.append(
                                f"Taxon '{slug}' ({sci}): lump old_name '{r['old_name']}' missing from Perch labels.csv"
                            )
                        chosen_indices.extend(m)
                    mapping_mode = "lump"
                elif rels == {"rename"} and len(syn_rules) == 1:
                    m = norm_to_indices.get(syn_rules[0]["old_name"], [])
                    if len(m) != 1:
                        errors.append(
                            f"Taxon '{slug}' ({sci}): rename old_name '{syn_rules[0]['old_name']}' resolved to {m}"
                        )
                    else:
                        chosen_indices = list(m)
                        mapping_mode = "rename"
                elif rels == {"split"} and len(syn_rules) == 1:
                    m = norm_to_indices.get(syn_rules[0]["old_name"], [])
                    if len(m) != 1:
                        errors.append(
                            f"Taxon '{slug}' ({sci}): split old_name '{syn_rules[0]['old_name']}' resolved to {m}"
                        )
                    else:
                        chosen_indices = list(m)
                        mapping_mode = "split_single_valle_daughter"
                        flagged_split = True
                        notes.append(syn_rules[0]["source"])
                else:
                    errors.append(
                        f"Taxon '{slug}' ({sci}): ambiguous synonym rules {syn_rules} without explicit override"
                    )
        elif row["taxon_group"].strip().lower() in ("trees", "insects"):
            mapping_mode = "non_vocal_or_local_probe"
        else:
            # rank == "genus" in birds/frogs: do not silently guess species-level Perch classes unless explicitly lumped
            if syn_rules:
                errors.append(
                    f"Genus taxon '{slug}' ({sci}) has synonym rules without explicit perch_label override"
                )
            mapping_mode = "genus_local_probe_only"

        # Check duplicate indices within this taxon and globally across all checklist taxa
        seen_local: set[int] = set()
        for idx in chosen_indices:
            if idx < 0 or idx >= 32768:
                errors.append(f"Taxon '{slug}': Perch index {idx} overflows signed int16")
            if idx in seen_local:
                errors.append(f"Taxon '{slug}': duplicate Perch class index {idx} within same taxon")
            seen_local.add(idx)
            if idx in global_used_indices:
                errors.append(
                    f"Duplicate Perch index {idx} ('{perch_labels[idx]}') mapped to both "
                    f"'{global_used_indices[idx]}' and '{slug}'"
                )
            global_used_indices[idx] = slug

        sound_supported = len(chosen_indices) > 0
        mapped_indices_per_taxon.append(chosen_indices)
        meta_entries.append(
            {
                "slug": slug,
                "scientific_name": sci,
                "rank": rank,
                "taxon_group": row["taxon_group"],
                "sound_supported": sound_supported,
                "perch_indices": chosen_indices,
                "perch_labels": [perch_labels[i] for i in chosen_indices],
                "perch_ebird2021_codes": [perch_ebird2021[i] for i in chosen_indices],
                "mapping_mode": mapping_mode,
                "flagged_split": flagged_split,
                "notes": notes,
            }
        )

    return mapped_indices_per_taxon, meta_entries, errors


def write_perch_map_bin(mapped_indices: list[list[int]], out_bin: Path) -> None:
    """Binary format:
    - 4B magic: b'OCPM'
    - uint16 version: 1
    - uint16 num_taxa
    - uint16 total_perch_classes: 14795
    - For each taxon in checklist order:
        - uint16 count
        - int16[count] perch_class_indices
    """
    out_bin.parent.mkdir(parents=True, exist_ok=True)
    buf = bytearray()
    buf.extend(b"OCPM")
    buf.extend(struct.pack("<HHH", 1, len(mapped_indices), 14795))
    for indices in mapped_indices:
        buf.extend(struct.pack("<H", len(indices)))
        if indices:
            buf.extend(struct.pack(f"<{len(indices)}h", *indices))
    out_bin.write_bytes(bytes(buf))


def read_perch_map_bin(bin_path: Path) -> list[list[int]]:
    data = bin_path.read_bytes()
    if data[:4] != b"OCPM":
        raise ValueError("Invalid perch_map.bin magic")
    version, num_taxa, _total = struct.unpack_from("<HHH", data, 4)
    if version != 1:
        raise ValueError(f"Unsupported perch_map.bin version {version}")
    pos = 10
    out: list[list[int]] = []
    for _ in range(num_taxa):
        (cnt,) = struct.unpack_from("<H", data, pos)
        pos += 2
        if cnt:
            idxs = list(struct.unpack_from(f"<{cnt}h", data, pos))
            pos += 2 * cnt
        else:
            idxs = []
        out.append(idxs)
    if pos != len(data):
        raise ValueError("Trailing bytes in perch_map.bin")
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checklist", type=Path, default=DATA_DIR / "checklist_valle.csv")
    parser.add_argument("--synonyms", type=Path, default=DATA_DIR / "taxonomy_synonyms.csv")
    parser.add_argument("--perch-assets-dir", type=Path, default=None)
    parser.add_argument("--out-bin", type=Path, default=ASSETS_DIR / "perch_map.bin")
    parser.add_argument("--out-meta", type=Path, default=ASSETS_DIR / "perch_map_meta.json")
    args = parser.parse_args()

    checklist_rows = load_checklist(args.checklist)
    synonyms_rows = load_synonyms(args.synonyms)
    perch_labels, perch_ebird2021 = load_perch_label_tables(args.perch_assets_dir)

    mapped_indices, meta_entries, errors = build_perch_mapping(
        checklist_rows, perch_labels, perch_ebird2021, synonyms_rows
    )

    if errors:
        for err in errors:
            print(f"PERCH MAP ERROR: {err}", file=sys.stderr)
        sys.exit(1)

    write_perch_map_bin(mapped_indices, args.out_bin)
    # Round-trip self-verify
    assert read_perch_map_bin(args.out_bin) == mapped_indices

    supported_count = sum(1 for m in meta_entries if m["sound_supported"])
    flagged_splits = [m for m in meta_entries if m["flagged_split"]]
    meta_payload = {
        "schema_version": 1,
        "perch_total_classes": len(perch_labels),
        "checklist_taxa_count": len(meta_entries),
        "perch_sound_supported_count": supported_count,
        "flagged_splits_count": len(flagged_splits),
        "entries": meta_entries,
    }
    args.out_meta.parent.mkdir(parents=True, exist_ok=True)
    args.out_meta.write_text(json.dumps(meta_payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(
        f"Built {args.out_bin} ({args.out_bin.stat().st_size} bytes): "
        f"{supported_count}/{len(meta_entries)} taxa directly mapped in Perch 2.0 "
        f"({len(flagged_splits)} flagged splits)."
    )


if __name__ == "__main__":
    main()
