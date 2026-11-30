#!/usr/bin/env python3
"""Validate checklist_valle.csv against GBIF, current eBird/Clements, bbox occurrence evidence, and species templates."""

from __future__ import annotations

import argparse
import csv
import io
import json
import re
import sys
import urllib.parse
from pathlib import Path
from typing import Any

from oculi_common import (
    BBOX_VALLE,
    CACHE_DIR,
    DATA_DIR,
    EVAL_DIR,
    SPECIES_DIR,
    distance_to_bbox_km,
    http_get_bytes,
    http_get_json,
    load_checklist,
    normalize_sci_name,
    save_checklist,
)

EBIRD_TAXONOMY_CSV_URL = "https://api.ebird.org/v2/ref/taxonomy/ebird?fmt=csv"
LOW_RECORD_THRESHOLD = 5

REQUIRED_FICHA_SECTIONS_COMMON = [
    "Identificación",
    "Canto/sonido",
    "Hábitat en el Valle",
    "Comportamiento",
    "Seguridad",
    "Notas del guía",
]
REQUIRED_PLANT_EXTRA_SECTION = "Floración/fructificación"


def load_or_fetch_ebird_taxonomy(refresh: bool = False) -> dict[str, dict[str, str]]:
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cache_path = CACHE_DIR / "ebird_taxonomy_species.json"
    if cache_path.exists() and not refresh:
        return json.loads(cache_path.read_text(encoding="utf-8"))

    raw = http_get_bytes(EBIRD_TAXONOMY_CSV_URL, timeout=40).decode("utf-8")
    by_code: dict[str, dict[str, str]] = {}
    for row in csv.DictReader(io.StringIO(raw)):
        if row["CATEGORY"].strip() != "species":
            continue
        code = row["SPECIES_CODE"].strip()
        by_code[code] = {
            "scientific_name": row["SCIENTIFIC_NAME"].strip(),
            "common_name": row["COMMON_NAME"].strip(),
            "category": "species",
            "family_sci_name": row["FAMILY_SCI_NAME"].strip(),
        }
    cache_path.write_text(json.dumps(by_code, sort_keys=True, separators=(",", ":")) + "\n", encoding="utf-8")
    return by_code


def query_taxon_evidence(
    sci_name: str,
    rank: str,
    cache: dict[str, Any],
    refresh: bool = False,
) -> dict[str, Any]:
    key = f"{sci_name}|{rank}"
    if key in cache and not refresh:
        return cache[key]

    min_lon, min_lat, max_lon, max_lat = BBOX_VALLE
    gbif_match_url = (
        f"https://api.gbif.org/v1/species/match?name={urllib.parse.quote(sci_name)}"
        f"&rank={urllib.parse.quote(rank.upper())}&strict=true"
    )
    gm = http_get_json(gbif_match_url, min_delay_s=0.1)
    if gm.get("matchType") == "NONE":
        gm = http_get_json(
            f"https://api.gbif.org/v1/species/match?name={urllib.parse.quote(sci_name)}",
            min_delay_s=0.1,
        )

    usage_key = gm.get("acceptedUsageKey") or gm.get("usageKey")
    gbif_status = gm.get("status", "UNKNOWN")
    gbif_canonical = gm.get("canonicalName", "")
    gbif_rank = gm.get("rank", "").lower()

    # GBIF verified records inside bbox (human observations + preserved specimens, no geospatial issues)
    gbif_bbox_count = 0
    if usage_key:
        gq = urllib.parse.urlencode(
            {
                "taxonKey": usage_key,
                "decimalLatitude": f"{min_lat},{max_lat}",
                "decimalLongitude": f"{min_lon},{max_lon}",
                "hasCoordinate": "true",
                "hasGeospatialIssue": "false",
                "occurrenceStatus": "PRESENT",
                "limit": "0",
            }
        )
        gbif_bbox_count = int(
            http_get_json(f"https://api.gbif.org/v1/occurrence/search?{gq}", min_delay_s=0.1).get(
                "count", 0
            )
        )

    # iNaturalist Research-Grade records inside bbox
    iq = urllib.parse.urlencode(
        {
            "taxon_name": sci_name,
            "quality_grade": "research",
            "swlat": str(min_lat),
            "swlng": str(min_lon),
            "nelat": str(max_lat),
            "nelng": str(max_lon),
            "per_page": "1",
        }
    )
    inat_resp = http_get_json(f"https://api.inaturalist.org/v1/observations?{iq}", min_delay_s=0.6)
    inat_rg_bbox = int(inat_resp.get("total_results", 0))

    # Nearest record in Colombia if both bbox counts are zero
    nearest_note = ""
    if gbif_bbox_count == 0 and inat_rg_bbox == 0 and usage_key:
        col_q = urllib.parse.urlencode(
            {
                "taxonKey": usage_key,
                "country": "CO",
                "hasCoordinate": "true",
                "hasGeospatialIssue": "false",
                "occurrenceStatus": "PRESENT",
                "limit": "50",
            }
        )
        col_results = http_get_json(
            f"https://api.gbif.org/v1/occurrence/search?{col_q}", min_delay_s=0.15
        ).get("results", [])
        best_dist: float | None = None
        best_coord: tuple[float, float] | None = None
        for rec in col_results:
            lat = rec.get("decimalLatitude")
            lon = rec.get("decimalLongitude")
            if lat is None or lon is None:
                continue
            d = distance_to_bbox_km(float(lat), float(lon), BBOX_VALLE)
            if best_dist is None or d < best_dist:
                best_dist = d
                best_coord = (float(lat), float(lon))
        if best_dist is not None and best_coord is not None:
            nearest_note = f"nearest_co={best_dist:.1f}km({best_coord[0]:.2f},{best_coord[1]:.2f})"
        else:
            nearest_note = "nearest_co=none"

    record = {
        "gbif_usage_key": usage_key,
        "gbif_status": gbif_status,
        "gbif_canonical": gbif_canonical,
        "gbif_rank": gbif_rank,
        "gbif_bbox_count": gbif_bbox_count,
        "inat_rg_bbox_count": inat_rg_bbox,
        "nearest_note": nearest_note,
    }
    cache[key] = record
    return record


def format_occurrence_evidence(rec: dict[str, Any]) -> tuple[str, int]:
    inat_c = int(rec.get("inat_rg_bbox_count", 0))
    gbif_c = int(rec.get("gbif_bbox_count", 0))
    best_count = max(inat_c, gbif_c)
    if best_count == 0:
        nearest = rec.get("nearest_note") or "nearest_co=unknown"
        return f"bbox_rg=0 (inat_rg=0;gbif=0;{nearest})", 0
    return f"inat_rg={inat_c};gbif={gbif_c}", best_count


def validate_species_templates(checklist_by_slug: dict[str, dict[str, str]]) -> list[str]:
    errors: list[str] = []
    md_files = sorted(SPECIES_DIR.glob("*.md"))
    if len(md_files) < 5:
        errors.append(f"Expected at least 5 species .md templates in data/species/, found {len(md_files)}")

    for md_path in md_files:
        text = md_path.read_text(encoding="utf-8")
        if not text.startswith("---\n"):
            errors.append(f"{md_path.name}: missing YAML frontmatter")
            continue
        parts = text.split("---\n", 2)
        if len(parts) < 3:
            errors.append(f"{md_path.name}: malformed YAML frontmatter")
            continue
        frontmatter, body = parts[1], parts[2]
        slug_match = re.search(r"^slug:\s*(\S+)\s*$", frontmatter, re.M)
        status_match = re.search(r"^status:\s*(\S+)\s*$", frontmatter, re.M)
        if not slug_match or slug_match.group(1) != md_path.stem:
            errors.append(f"{md_path.name}: frontmatter slug must match filename stem '{md_path.stem}'")
        slug = md_path.stem
        if slug not in checklist_by_slug:
            errors.append(f"{md_path.name}: slug '{slug}' not present in checklist_valle.csv")
            continue

        headings = re.findall(r"^##\s+(.+?)\s*$", body, re.M)
        for sec in REQUIRED_FICHA_SECTIONS_COMMON:
            if sec not in headings:
                errors.append(f"{md_path.name}: missing required section '## {sec}'")

        if checklist_by_slug[slug]["taxon_group"] == "trees":
            if REQUIRED_PLANT_EXTRA_SECTION not in headings:
                errors.append(
                    f"{md_path.name}: plant/tree template missing '## {REQUIRED_PLANT_EXTRA_SECTION}'"
                )

        # Ensure borrador templates contain zero AI-generated natural-history prose
        status_val = status_match.group(1) if status_match else ""
        if status_val == "borrador":
            stripped = re.sub(r"<!--.*?-->", "", body, flags=re.S)
            stripped = re.sub(r"^##\s+.+$", "", stripped, flags=re.M).strip()
            if stripped:
                errors.append(
                    f"{md_path.name}: borrador template contains non-placeholder prose: {stripped[:80]!r}"
                )
    return errors


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checklist", type=Path, default=DATA_DIR / "checklist_valle.csv")
    parser.add_argument("--report", type=Path, default=EVAL_DIR / "taxonomy_review.md")
    parser.add_argument(
        "--update-csv",
        action="store_true",
        help="Write resolved gbif_key, ebird_code, occurrence_evidence, and low-record flags back to CSV.",
    )
    parser.add_argument(
        "--offline-cache-only",
        action="store_true",
        help="Validate using committed JSON cache in data/cache without live HTTP calls unless missing.",
    )
    parser.add_argument("--refresh-cache", action="store_true", help="Force live API re-fetch.")
    args = parser.parse_args()

    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    tax_cache_path = CACHE_DIR / "taxonomy_validation_cache.json"
    tax_cache: dict[str, Any] = (
        json.loads(tax_cache_path.read_text(encoding="utf-8"))
        if tax_cache_path.exists()
        else {}
    )

    ebird_by_code = load_or_fetch_ebird_taxonomy(refresh=args.refresh_cache)
    ebird_by_sci = {
        v["scientific_name"]: code
        for code, v in ebird_by_code.items()
        if v["category"] == "species"
    }

    synonyms_by_new: dict[str, str] = {}
    syn_path = DATA_DIR / "taxonomy_synonyms.csv"
    if syn_path.exists():
        with syn_path.open("r", encoding="utf-8", newline="") as sf:
            for srow in csv.DictReader(sf):
                if srow["relation"].strip().lower() == "rename":
                    synonyms_by_new[normalize_sci_name(srow["new_name"])] = normalize_sci_name(
                        srow["old_name"]
                    )

    rows = load_checklist(args.checklist)
    errors: list[str] = []
    flagged_low_records: list[dict[str, Any]] = []
    seen_slugs: set[str] = set()

    for idx, row in enumerate(rows, start=2):
        slug = row["slug"].strip()
        sci = normalize_sci_name(row["scientific_name"])
        rank = row["rank"].strip().lower()
        group = row["taxon_group"].strip().lower()

        if not re.match(r"^[a-z0-9-]+$", slug):
            errors.append(f"Row {idx}: invalid slug '{slug}'")
        if slug in seen_slugs:
            errors.append(f"Row {idx}: duplicate slug '{slug}'")
        seen_slugs.add(slug)

        if rank not in ("species", "genus"):
            errors.append(f"Row {idx} ({slug}): rank must be 'species' or 'genus', got '{rank}'")
        if rank == "genus" and " " in sci:
            errors.append(f"Row {idx} ({slug}): genus-rank scientific_name must be single monomial, got '{sci}'")
        if rank == "species" and len(sci.split(" ")) != 2:
            errors.append(f"Row {idx} ({slug}): species-rank scientific_name must be binomial, got '{sci}'")

        gbif_query_name = sci
        cache_key = f"{gbif_query_name}|{rank}"
        if args.offline_cache_only and cache_key in tax_cache and not args.refresh_cache:
            ev = tax_cache[cache_key]
        else:
            ev = query_taxon_evidence(gbif_query_name, rank, tax_cache, refresh=args.refresh_cache)

        # If GBIF Backbone lags a recent generic rename (e.g., Daptrius chimachima vs Milvago chimachima),
        # fall back to the documented old_name in taxonomy_synonyms.csv.
        if (
            (not ev.get("gbif_usage_key") or normalize_sci_name(ev.get("gbif_canonical", "")) != sci)
            and sci in synonyms_by_new
        ):
            alt_sci = synonyms_by_new[sci]
            alt_key = f"{alt_sci}|{rank}"
            if args.offline_cache_only and alt_key in tax_cache and not args.refresh_cache:
                ev = tax_cache[alt_key]
            else:
                ev = query_taxon_evidence(alt_sci, rank, tax_cache, refresh=args.refresh_cache)
            gbif_query_name = alt_sci

        usage_key = ev.get("gbif_usage_key")
        if not usage_key:
            errors.append(f"Row {idx} ({slug}): '{sci}' failed to resolve in GBIF Backbone")
        else:
            if args.update_csv or not row["gbif_key"].strip():
                row["gbif_key"] = str(usage_key)
            elif row["gbif_key"].strip() != str(usage_key):
                errors.append(
                    f"Row {idx} ({slug}): gbif_key {row['gbif_key']} != GBIF Backbone {usage_key}"
                )

        if ev.get("gbif_canonical") and normalize_sci_name(ev["gbif_canonical"]) != gbif_query_name:
            errors.append(
                f"Row {idx} ({slug}): '{sci}' resolved to canonical '{ev['gbif_canonical']}' ({ev.get('gbif_status')}) — use current accepted name"
            )

        # Bird eBird/Clements validation
        if group == "birds" and rank == "species":
            expected_code = ebird_by_sci.get(sci, "")
            if not expected_code:
                errors.append(
                    f"Row {idx} ({slug}): bird '{sci}' not found as species in current eBird/Clements taxonomy"
                )
            else:
                if args.update_csv or not row["ebird_code"].strip():
                    row["ebird_code"] = expected_code
                elif row["ebird_code"].strip() != expected_code:
                    errors.append(
                        f"Row {idx} ({slug}): ebird_code '{row['ebird_code']}' != current eBird '{expected_code}'"
                    )
        else:
            if row["ebird_code"].strip():
                errors.append(f"Row {idx} ({slug}): non-species/non-bird should have empty ebird_code")

        ev_str, best_count = format_occurrence_evidence(ev)
        if args.update_csv or not row["occurrence_evidence"].strip():
            row["occurrence_evidence"] = ev_str

        if best_count < LOW_RECORD_THRESHOLD:
            if args.update_csv:
                row["status"] = "needs_review_low_records"
            flagged_low_records.append(
                {
                    "slug": slug,
                    "scientific_name": sci,
                    "taxon_group": group,
                    "occurrence_evidence": row["occurrence_evidence"],
                    "best_count": best_count,
                }
            )
        elif args.update_csv and row["status"] in ("", "needs_review_low_records"):
            row["status"] = "proposed"

    tax_cache_path.write_text(json.dumps(tax_cache, indent=2, sort_keys=True) + "\n", encoding="utf-8")

    if args.update_csv:
        save_checklist(rows, args.checklist)

    checklist_by_slug = {r["slug"]: r for r in rows}
    errors.extend(validate_species_templates(checklist_by_slug))

    # Render taxonomy review report
    args.report.parent.mkdir(parents=True, exist_ok=True)
    group_counts: dict[str, int] = {}
    for r in rows:
        group_counts[r["taxon_group"]] = group_counts.get(r["taxon_group"], 0) + 1

    lines = [
        "# Checklist & Taxonomy Validation Report — Valle del Cauca",
        "",
        f"- **Bbox evaluated**: `[-77.00, 3.15, -76.35, 3.90]` (Cali + Farallones de Cali + Km 18 + Dagua + San Cipriano)",
        f"- **Total proposed taxa**: **{len(rows)}** ({', '.join(f'`{k}`: {v}' for k, v in sorted(group_counts.items()))})",
        f"- **Genus-rank taxa (`rank=genus`)**: {sum(1 for r in rows if r['rank'] == 'genus')}",
        f"- **Validation errors**: **{len(errors)}**",
        f"- **Taxa flagged with `< {LOW_RECORD_THRESHOLD}` bbox records**: **{len(flagged_low_records)}**",
        "",
    ]

    if flagged_low_records:
        lines.extend(
            [
                f"## Flagged Taxa (`< {LOW_RECORD_THRESHOLD}` Research-Grade / Verified Bbox Records)",
                "",
                "| Slug | Scientific Name | Group | Occurrence Evidence |",
                "| --- | --- | --- | --- |",
            ]
        )
        for item in flagged_low_records:
            lines.append(
                f"| `{item['slug']}` | *{item['scientific_name']}* | `{item['taxon_group']}` | `{item['occurrence_evidence']}` |"
            )
        lines.append("")
    else:
        lines.extend(
            [
                f"## Low-Record Audit (`< {LOW_RECORD_THRESHOLD}` Bbox Records)",
                "",
                f"All {len(rows)} proposed taxa have `>= {LOW_RECORD_THRESHOLD}` verified GBIF / research-grade iNaturalist records inside `[-77.00, 3.15, -76.35, 3.90]`.",
                "",
            ]
        )

    lines.extend(
        [
            "## Full Proposed Checklist (`data/checklist_valle.csv`)",
            "",
            "| # | Slug | Scientific Name | Rank | Common Name (ES) | Group | eBird | GBIF Key | Perch Label | Occurrence Evidence (Bbox) | Status |",
            "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |",
        ]
    )
    for idx, r in enumerate(rows, start=1):
        lines.append(
            f"| {idx} | `{r['slug']}` | *{r['scientific_name']}* | `{r['rank']}` | {r['common_name_es']} | `{r['taxon_group']}` | `{r['ebird_code'] or '-'}` | `{r['gbif_key']}` | `{r['perch_label'] or '-'}` | `{r['occurrence_evidence']}` | `{r['status']}` |"
        )
    lines.append("")

    if errors:
        lines.extend(["## Validation Errors", ""])
        for e in errors:
            lines.append(f"- ❌ {e}")
        lines.append("")

    args.report.write_text("\n".join(lines), encoding="utf-8")
    print(f"Wrote taxonomy review report -> {args.report} (taxa={len(rows)}, errors={len(errors)}, flagged={len(flagged_low_records)})")

    if errors:
        for e in errors:
            print(f"ERROR: {e}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
