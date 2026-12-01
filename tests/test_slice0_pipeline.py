"""Unit tests for Slice 0 data validation, Perch mapping rules, eBird template schema, and Perch audio DSP."""

from __future__ import annotations

import json
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "scripts"))

from build_perch_map import build_perch_mapping, read_perch_map_bin, write_perch_map_bin  # noqa: E402
from fetch_ebird_template import extract_ebird_columns  # noqa: E402
from oculi_common import BBOX_VALLE, DATA_DIR, ASSETS_DIR, distance_to_bbox_km, load_checklist  # noqa: E402
from validate_taxonomy import validate_species_templates  # noqa: E402


def test_checklist_integrity_and_occurrence_evidence() -> None:
    rows = load_checklist()
    assert 55 <= len(rows) <= 75
    slugs = [r["slug"] for r in rows]
    assert len(slugs) == len(set(slugs)), "Slugs must be unique"

    # Check required iconic trees from spec
    tree_slugs = {r["slug"] for r in rows if r["taxon_group"] == "trees"}
    for required in ("handroanthus-chrysanthus", "samanea-saman", "ceiba-pentandra", "pithecellobium-dulce", "cecropia"):
        assert required in tree_slugs

    # Check western Colombia cane toad name & Andinobates bombetes
    all_sci = {r["scientific_name"] for r in rows}
    assert "Rhinella horribilis" in all_sci
    assert "Rhinella marina" not in all_sci
    assert "Andinobates bombetes" in all_sci

    # Every row must have non-empty occurrence_evidence and gbif_key
    for r in rows:
        assert r["gbif_key"].strip().isdigit(), f"Missing gbif_key on {r['slug']}"
        assert r["occurrence_evidence"].strip(), f"Missing occurrence_evidence on {r['slug']}"
        if r["taxon_group"] == "birds" and r["rank"] == "species":
            assert r["ebird_code"].strip(), f"Missing ebird_code on bird {r['slug']}"


def test_species_templates_have_no_ai_prose_and_plant_sections(tmp_path: Path) -> None:
    rows = load_checklist()
    by_slug = {r["slug"]: r for r in rows}
    errors = validate_species_templates(by_slug)
    assert errors == []


def test_perch_map_strict_failure_conditions(tmp_path: Path) -> None:
    fake_perch = ["Pitangus sulphuratus", "Troglodytes aedon", "Troglodytes musculus", "Rhinella horribilis"]
    fake_eb = ["grekis", "houwre", "no_ebird_code", "no_ebird_code"]

    # 1. Missing explicit perch_label MUST fail
    bad_missing = [
        {
            "slug": "fake-bird",
            "scientific_name": "Pitangus sulphuratus",
            "rank": "species",
            "taxon_group": "birds",
            "perch_label": "Nonexistent species",
        }
    ]
    _, _, errs1 = build_perch_mapping(bad_missing, fake_perch, fake_eb, [])
    assert any("missing from Perch labels.csv" in e for e in errs1)

    # 2. Duplicate Perch class index across two checklist taxa MUST fail
    bad_dup = [
        {
            "slug": "bird-a",
            "scientific_name": "Pitangus sulphuratus",
            "rank": "species",
            "taxon_group": "birds",
            "perch_label": "Pitangus sulphuratus",
        },
        {
            "slug": "bird-b",
            "scientific_name": "Troglodytes musculus",
            "rank": "species",
            "taxon_group": "birds",
            "perch_label": "Pitangus sulphuratus",
        },
    ]
    _, _, errs2 = build_perch_mapping(bad_dup, fake_perch, fake_eb, [])
    assert any("Duplicate Perch index" in e for e in errs2)

    # 3. Binary round-trip check
    bin_file = tmp_path / "perch_map.bin"
    sample = [[0], [1, 2], [], [3]]
    write_perch_map_bin(sample, bin_file)
    assert read_perch_map_bin(bin_file) == sample


def test_committed_perch_map_and_ebird_columns() -> None:
    perch_bin = ASSETS_DIR / "perch_map.bin"
    perch_meta = json.loads((ASSETS_DIR / "perch_map_meta.json").read_text(encoding="utf-8"))
    decoded = read_perch_map_bin(perch_bin)
    assert len(decoded) == perch_meta["checklist_taxa_count"]

    ebird_cols = json.loads((ASSETS_DIR / "ebird_record_format_columns.json").read_text(encoding="utf-8"))
    cached_xls = DATA_DIR / "cache" / "ebird_record_format_template.xls"
    assert extract_ebird_columns(cached_xls.read_bytes()) == ebird_cols["columns"]
    assert ebird_cols["header_included_in_export"] is False
    assert ebird_cols["max_file_bytes"] == 1_000_000


def test_bbox_distance_helper() -> None:
    # Point inside Cali (3.45, -76.53) -> 0.0 km
    assert distance_to_bbox_km(3.45, -76.53, BBOX_VALLE) == 0.0
    # Point north of 3.90 -> > 0 km
    assert distance_to_bbox_km(4.50, -76.53, BBOX_VALLE) > 60.0


def test_perch_audio_dsp_math() -> None:
    np = pytest.importorskip("numpy")
    pytest.importorskip("scipy")
    from audio_dsp import PERCH_TARGET_PEAK, PERCH_WINDOW_SAMPLES, preprocess_for_perch

    # 1. Short 2s clip @ 48 kHz -> padded to single [1, 160000] window, mean ~ 0, peak == 0.25
    t = np.linspace(0.0, 2.0, 96000, endpoint=False, dtype=np.float32)
    sig = 0.8 * np.sin(2.0 * np.pi * 1000.0 * t) + 0.15
    windows = preprocess_for_perch(sig, orig_sr=48000)
    assert windows.shape == (1, PERCH_WINDOW_SAMPLES)
    assert abs(float(np.mean(windows[0]))) < 1e-6
    assert abs(float(np.max(np.abs(windows[0]))) - PERCH_TARGET_PEAK) < 1e-5

    # 2. 10s clip @ 32 kHz -> 3 windows (0-5s, 2.5-7.5s, 5-10s)
    sig10 = np.sin(2.0 * np.pi * 2000.0 * np.linspace(0, 10.0, 320000, endpoint=False, dtype=np.float32))
    w10 = preprocess_for_perch(sig10, orig_sr=32000)
    assert w10.shape == (3, PERCH_WINDOW_SAMPLES)

    # 3. Pure silence -> all zeros without NaN/Inf
    silent = np.zeros(80000, dtype=np.float32)
    ws = preprocess_for_perch(silent, orig_sr=16000)
    assert ws.shape == (1, PERCH_WINDOW_SAMPLES)
    assert np.all(ws == 0.0)


def test_perch_protopnet_head_math_and_ocph_v2_roundtrip(tmp_path: Path) -> None:
    np = pytest.importorskip("numpy")
    from perch_protopnet_head import (
        PROTOPNET_HEAD_VERSION,
        compute_protopnet_logits,
        read_protopnet_subset_head_bin,
        write_protopnet_subset_head_bin,
    )

    rng = np.random.default_rng(42)
    batch, t_dim, f_dim, dim = 2, 16, 4, 64
    num_full, num_proto = 12, 4
    eps = 1e-5

    sp = rng.standard_normal((batch, t_dim, f_dim, dim)).astype(np.float32)
    raw_p = rng.standard_normal((num_full, num_proto, dim)).astype(np.float32)
    prototypes = raw_p / (np.linalg.norm(raw_p, axis=-1, keepdims=True) + 1e-12)
    proto_weights = rng.uniform(0.0, 5.0, size=(num_full, num_proto)).astype(np.float32)
    bias = rng.uniform(-6.0, 1.0, size=(num_full,)).astype(np.float32)

    # Explicit reference matching Perch 2.0 ONNX graph:
    # Div(sp, sqrt(sum(sp^2)) + eps) -> MatMul(D, C*K) -> Reshape -> ReduceMax(1,2) -> Mul -> ReduceSum(-1) -> + bias
    sp_norm = sp / (np.sqrt(np.sum(sp * sp, axis=-1, keepdims=True)) + np.float32(eps))
    p_flat = np.transpose(prototypes, (2, 0, 1)).reshape((dim, num_full * num_proto))
    sim = (sp_norm @ p_flat).reshape((batch, t_dim, f_dim, num_full, num_proto))
    ref_full_logits = np.sum(np.max(sim, axis=(1, 2)) * proto_weights[None, :, :], axis=-1) + bias[None, :]

    # Full FP32 parity check
    got_full = compute_protopnet_logits(sp, prototypes, proto_weights, bias, l2_norm_eps=eps)
    assert float(np.max(np.abs(ref_full_logits - got_full))) < 1e-5

    # Subset OCPH v2 FP16 binary round-trip check
    sub_idx = np.array([1, 3, 4, 8, 11], dtype=np.int16)
    flags = np.array([0, 1, 0, 0, 1], dtype=np.uint8)
    head_bin = tmp_path / "perch_colombia_head.bin"
    write_protopnet_subset_head_bin(
        out_bin=head_bin,
        prototypes=prototypes[sub_idx].astype(np.float16),
        proto_weights=proto_weights[sub_idx],
        bias=bias[sub_idx],
        original_perch_indices=sub_idx,
        is_non_animal_event=flags,
        l2_norm_eps=eps,
    )

    loaded = read_protopnet_subset_head_bin(head_bin)
    assert loaded["schema_version"] == PROTOPNET_HEAD_VERSION
    assert loaded["num_subset_classes"] == len(sub_idx)
    assert loaded["num_prototypes_per_class"] == num_proto
    assert loaded["dim"] == dim
    assert abs(loaded["l2_norm_eps"] - eps) < 1e-10
    assert np.array_equal(loaded["original_perch_indices"], sub_idx)
    assert np.array_equal(loaded["is_non_animal_event"], flags)
    assert loaded["prototypes"].dtype == np.float16

    got_sub = compute_protopnet_logits(
        sp,
        loaded["prototypes"],
        loaded["proto_weights"],
        loaded["bias"],
        l2_norm_eps=loaded["l2_norm_eps"],
    )
    assert float(np.max(np.abs(ref_full_logits[:, sub_idx] - got_sub))) < 1e-3

    # 3D single-window input matches 4D batch[0]
    got_single = compute_protopnet_logits(
        sp[0],
        loaded["prototypes"],
        loaded["proto_weights"],
        loaded["bias"],
        l2_norm_eps=loaded["l2_norm_eps"],
    )
    assert np.allclose(got_single, got_sub[0], atol=1e-6)

    # Corrupted / truncated files must raise ValueError
    bad_bin = tmp_path / "bad.bin"
    bad_bin.write_bytes(b"NOPE" + head_bin.read_bytes()[4:])
    with pytest.raises(ValueError, match="Invalid OCPH magic"):
        read_protopnet_subset_head_bin(bad_bin)
    trunc_bin = tmp_path / "trunc.bin"
    trunc_bin.write_bytes(head_bin.read_bytes()[:-5])
    with pytest.raises(ValueError, match="byte size mismatch"):
        read_protopnet_subset_head_bin(trunc_bin)

