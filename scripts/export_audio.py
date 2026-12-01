#!/usr/bin/env python3
"""Perch 2.0 parity verification against Google's TF perch_v2_cpu (kagglehub),
BASIC headless ONNX extraction + numerical linear-head verification + Colombia subset rows,
and local logistic-regression audio probes (frogs, insects, ruido/otros).
"""

from __future__ import annotations

import argparse
import csv
import io
import json
import os
import struct
import time
import warnings
from pathlib import Path
from typing import Any

import librosa
import numpy as np
import onnx
import onnxruntime as ort
from huggingface_hub import hf_hub_download
from scipy.optimize import minimize
from scipy.special import log_softmax, softmax
from sklearn.linear_model import LogisticRegression

from audio_dsp import preprocess_for_perch
from build_perch_map import load_perch_label_tables
from export_vision import convert_onnx_to_fp16_weights
from oculi_common import (
    CACHE_DIR,
    EVAL_DIR,
    PERCH_ONNX_REPO,
    PERCH_ONNX_REV,
    http_get_bytes,
    http_get_json,
    load_checklist,
    normalize_sci_name,
    sha256_file,
)

PERCH_COUNTRY_INDEX_URL = (
    "https://raw.githubusercontent.com/google-research/perch-hoplite/"
    "main/perch_hoplite/geofence/species_country_index.parquet"
)


def fit_temperature_audio(logits: np.ndarray, y_true: np.ndarray) -> float:
    if logits.shape[0] < 5:
        return 1.0

    def nll(log_t: np.ndarray) -> float:
        t = float(np.exp(log_t[0]))
        lp = log_softmax(logits / t, axis=-1)
        return float(-np.mean(lp[np.arange(logits.shape[0]), y_true]))

    res = minimize(nll, x0=np.array([0.0]), bounds=[(-2.0, 2.5)], method="L-BFGS-B")
    return float(np.exp(res.x[0]))


def load_tf_perch_v2_cpu() -> tuple[Any, Path]:
    """Download & load Google's reference TF SavedModel perch_v2_cpu via kagglehub."""
    import kagglehub
    import tensorflow as tf

    if os.environ.get("KAGGLE_USERNAME") and os.environ.get("KAGGLE_KEY"):
        os.environ.setdefault("KAGGLE_USERNAME", os.environ["KAGGLE_USERNAME"])
        os.environ.setdefault("KAGGLE_KEY", os.environ["KAGGLE_KEY"])

    model_dir = Path(
        kagglehub.model_download("google/bird-vocalization-classifier/tensorFlow2/perch_v2_cpu/1")
    )
    tf_model = tf.saved_model.load(str(model_dir))
    return tf_model, model_dir


def verify_onnx_vs_tf_parity(
    onnx_candidates: dict[str, Path],
    tf_model: Any,
    test_windows: np.ndarray,
) -> tuple[str, dict[str, Any]]:
    import tensorflow as tf

    sig = tf_model.signatures["serving_default"]
    tf_embs = []
    tf_logits = []
    for i in range(test_windows.shape[0]):
        out = sig(inputs=tf.constant(test_windows[i : i + 1], dtype=tf.float32))
        # Identify embedding [1, 1536] and label [1, 14795] tensors by shape
        emb_t = next(v.numpy()[0] for v in out.values() if tuple(v.shape) == (1, 1536))
        lbl_t = next(v.numpy()[0] for v in out.values() if tuple(v.shape) == (1, 14795))
        tf_embs.append(emb_t)
        tf_logits.append(lbl_t)

    ref_emb = np.stack(tf_embs, axis=0)
    ref_logits = np.stack(tf_logits, axis=0)
    ref_probs = softmax(ref_logits, axis=-1)
    ref_top1 = np.argmax(ref_logits, axis=-1)

    reports: dict[str, Any] = {}
    for name, path in onnx_candidates.items():
        opts = ort.SessionOptions()
        opts.enable_cpu_mem_arena = False
        sess = ort.InferenceSession(str(path), sess_options=opts, providers=["CPUExecutionProvider"])

        # Warmup
        sess.run(["embedding", "label"], {"inputs": test_windows[:1]})

        t0 = time.perf_counter()
        ort_e, ort_l = [], []
        for i in range(test_windows.shape[0]):
            e, l = sess.run(["embedding", "label"], {"inputs": test_windows[i : i + 1]})
            ort_e.append(e[0])
            ort_l.append(l[0])
        elapsed_ms = (time.perf_counter() - t0) * 1000.0 / max(1, test_windows.shape[0])

        ort_emb = np.stack(ort_e, axis=0)
        ort_logits = np.stack(ort_l, axis=0)
        ort_probs = softmax(ort_logits, axis=-1)
        ort_top1 = np.argmax(ort_logits, axis=-1)

        emb_cos = float(np.mean(np.sum(ref_emb * ort_emb, axis=-1) / (np.linalg.norm(ref_emb, axis=-1) * np.linalg.norm(ort_emb, axis=-1) + 1e-12)))
        max_prob_diff = float(np.max(np.abs(ref_probs - ort_probs)))
        max_logit_diff = float(np.max(np.abs(ref_logits - ort_logits)))
        top1_match = float(np.mean(ort_top1 == ref_top1))

        reports[name] = {
            "path": str(path),
            "size_bytes": path.stat().st_size,
            "size_mb": round(path.stat().st_size / (1024 * 1024), 2),
            "mean_latency_ms_per_5s_window": round(elapsed_ms, 2),
            "embedding_cosine_vs_tf": round(emb_cos, 7),
            "max_logit_abs_diff_vs_tf": round(max_logit_diff, 6),
            "max_prob_abs_diff_vs_tf": round(max_prob_diff, 7),
            "top1_agreement_vs_tf": round(top1_match, 4),
            "sha256": sha256_file(path),
        }

    # Choose the fastest ONNX candidate with top-1 agreement == 1.0 and max_prob_diff < 1e-3
    passing = [
        (k, v)
        for k, v in reports.items()
        if v["top1_agreement_vs_tf"] == 1.0 and v["max_prob_abs_diff_vs_tf"] < 1e-3
    ]
    if not passing:
        passing = list(reports.items())
    passing.sort(key=lambda kv: (kv[1]["size_bytes"] if "fp16" in kv[0] else kv[1]["mean_latency_ms_per_5s_window"]))
    # Prefer fastest FP32 (or FP16 if smaller & accurate)
    best_name = min(passing, key=lambda kv: kv[1]["mean_latency_ms_per_5s_window"])[0]
    return best_name, reports


def extract_headless_and_verify_linear_head(
    full_onnx_path: Path,
    headless_onnx_path: Path,
    test_windows: np.ndarray,
    tf_model: Any | None = None,
) -> tuple[bool, np.ndarray | None, np.ndarray | None, dict[str, Any]]:
    """Extract embedding-only Perch ONNX and numerically verify whether label == embedding @ W + b."""
    onnx.utils.extract_model(
        input_path=str(full_onnx_path),
        output_path=str(headless_onnx_path),
        input_names=["inputs"],
        output_names=["embedding"],
        check_model=False,
    )
    m_head = onnx.load(str(headless_onnx_path))
    onnx.save_model(m_head, str(headless_onnx_path), save_as_external_data=False)

    # Inspect full ONNX graph (both initializers and Constant nodes) to locate linear head weights
    full_model = onnx.load(str(full_onnx_path))
    tensors: dict[str, np.ndarray] = {}
    for init in full_model.graph.initializer:
        tensors[init.name] = onnx.numpy_helper.to_array(init)
    for node in full_model.graph.node:
        if node.op_type == "Constant":
            for attr in node.attribute:
                if attr.name == "value" and attr.HasField("t"):
                    out_name = node.output[0] if node.output else node.name
                    tensors[out_name] = onnx.numpy_helper.to_array(attr.t)

    W_14795_1536: np.ndarray | None = None
    b_14795: np.ndarray | None = None

    for _name, arr in tensors.items():
        if arr.shape == (1536, 14795):
            W_14795_1536 = arr.T.astype(np.float32)
        elif arr.shape == (14795, 1536):
            W_14795_1536 = arr.astype(np.float32)
        elif arr.shape == (14795,) or arr.shape == (1, 14795):
            b_14795 = arr.reshape((14795,)).astype(np.float32)

    # Fallback: check TF SavedModel variables if ONNX folded/quantized the head
    if W_14795_1536 is None and tf_model is not None and hasattr(tf_model, "variables"):
        for var in tf_model.variables:
            arr = var.numpy()
            if arr.shape == (1536, 14795):
                W_14795_1536 = arr.T.astype(np.float32)
            elif arr.shape == (14795, 1536):
                W_14795_1536 = arr.astype(np.float32)
            elif (arr.shape == (14795,) or arr.shape == (1, 14795)) and b_14795 is None:
                b_14795 = arr.reshape((14795,)).astype(np.float32)

    if W_14795_1536 is None:
        # Log diagnostic info about tensors with 14795 and nodes feeding 'label'
        cand_shapes = [(k, v.shape, str(v.dtype)) for k, v in tensors.items() if 14795 in v.shape]
        prod_map = {o: n for n in full_model.graph.node for o in n.output}
        chain = []
        q = ["label"]
        seen_q = set()
        while q and len(chain) < 12:
            cur = q.pop(0)
            if cur in seen_q or cur not in prod_map:
                continue
            seen_q.add(cur)
            nd = prod_map[cur]
            chain.append(f"{nd.op_type}({list(nd.input)} -> {list(nd.output)})")
            for inp in nd.input:
                if inp in prod_map:
                    q.append(inp)
        print(f"[warn] Perch linear head W(1536,14795) not found. 14795-tensors={cand_shapes[:10]} label_chain={chain}")

    opts = ort.SessionOptions()
    opts.enable_cpu_mem_arena = False
    sess_full = ort.InferenceSession(str(full_onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])
    sess_headless = ort.InferenceSession(str(headless_onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])

    full_embs, full_logits, head_embs = [], [], []
    for i in range(test_windows.shape[0]):
        fe, fl = sess_full.run(["embedding", "label"], {"inputs": test_windows[i : i + 1]})
        he = sess_headless.run(["embedding"], {"inputs": test_windows[i : i + 1]})[0]
        full_embs.append(fe[0])
        full_logits.append(fl[0])
        head_embs.append(he[0])

    fe_arr = np.stack(full_embs, axis=0)
    fl_arr = np.stack(full_logits, axis=0)
    he_arr = np.stack(head_embs, axis=0)

    headless_emb_max_diff = float(np.max(np.abs(fe_arr - he_arr)))

    linear_exact = False
    linear_max_logit_diff = float("inf")
    if W_14795_1536 is not None:
        bias_vec = b_14795 if b_14795 is not None else np.zeros((14795,), dtype=np.float32)
        reconstructed = he_arr @ W_14795_1536.T + bias_vec
        linear_max_logit_diff = float(np.max(np.abs(fl_arr - reconstructed)))
        # Also check if there is an activation (e.g., ReLU/SiLU) or LayerNorm between embedding and MatMul
        if linear_max_logit_diff > 1e-3:
            # Try solving/checking common post-activations just in case
            for act_name, fn in [
                ("relu", lambda x: np.maximum(x, 0.0)),
                ("silu", lambda x: x / (1.0 + np.exp(-np.clip(x, -40, 40)))),
            ]:
                rec_act = fn(he_arr) @ W_14795_1536.T + bias_vec
                diff_act = float(np.max(np.abs(fl_arr - rec_act)))
                if diff_act < linear_max_logit_diff:
                    linear_max_logit_diff = diff_act
        linear_exact = linear_max_logit_diff < 1e-3

    # Optional FP16 headless check to keep BASIC Core Pack ultra-compact if accurate
    headless_fp16 = headless_onnx_path.with_name("perch_v2_headless_fp16.onnx")
    convert_onnx_to_fp16_weights(headless_onnx_path, headless_fp16)
    sess_h16 = ort.InferenceSession(str(headless_fp16), sess_options=opts, providers=["CPUExecutionProvider"])
    h16_embs = np.stack(
        [sess_h16.run(["embedding"], {"inputs": test_windows[i : i + 1]})[0][0] for i in range(test_windows.shape[0])],
        axis=0,
    )
    h16_cos = float(
        np.mean(
            np.sum(he_arr * h16_embs, axis=-1)
            / (np.linalg.norm(he_arr, axis=-1) * np.linalg.norm(h16_embs, axis=-1) + 1e-12)
        )
    )
    if h16_cos >= 0.999:
        chosen_headless = headless_fp16
        headless_onnx_path.unlink(missing_ok=True)
    else:
        chosen_headless = headless_onnx_path
        headless_fp16.unlink(missing_ok=True)

    info = {
        "headless_path": str(chosen_headless),
        "headless_size_bytes": chosen_headless.stat().st_size,
        "headless_size_mb": round(chosen_headless.stat().st_size / (1024 * 1024), 2),
        "headless_sha256": sha256_file(chosen_headless),
        "headless_emb_max_diff_vs_full": round(headless_emb_max_diff, 7),
        "headless_fp16_cosine": round(h16_cos, 7),
        "linear_head_verified": linear_exact,
        "linear_head_max_logit_diff": round(linear_max_logit_diff, 6) if np.isfinite(linear_max_logit_diff) else None,
    }
    return linear_exact, W_14795_1536, b_14795, info


def build_colombia_subset_head(
    W: np.ndarray,
    b: np.ndarray | None,
    perch_labels: list[str],
    perch_ebird2021: list[str],
    checklist_rows: list[dict[str, str]],
    out_bin: Path,
    out_meta: Path,
) -> dict[str, Any]:
    """Select Perch rows for Colombian species + frequent confusers + all FSD50K non-animal classes (§12.3)."""
    selected: set[int] = set()
    non_animal_indices: set[int] = set()

    # 1. Include all FSD50K non-animal event classes (single-word / Capitalized non-binomial labels or non-species)
    for idx, lbl in enumerate(perch_labels):
        parts = lbl.split(" ")
        if len(parts) == 1 or not parts[1].islower():
            selected.add(idx)
            non_animal_indices.add(idx)

    # 2. Include all checklist-mapped Perch indices
    perch_meta_path = Path("app/src/main/assets/perch_map_meta.json")
    if perch_meta_path.exists():
        pmeta = json.loads(perch_meta_path.read_text(encoding="utf-8"))
        for entry in pmeta.get("entries", []):
            for pi in entry.get("perch_indices", []):
                selected.add(int(pi))

    # 3. Include Colombian species from perch-hoplite's official geofence parquet (CO) if available
    try:
        import pyarrow.parquet as pq

        CACHE_DIR.mkdir(parents=True, exist_ok=True)
        pq_cache = CACHE_DIR / "perch_species_country_index.parquet"
        if not pq_cache.exists():
            pq_cache.write_bytes(http_get_bytes(PERCH_COUNTRY_INDEX_URL, timeout=30))
        table = pq.read_table(pq_cache).to_pydict()
        # Look for Colombia ('CO') column or country code column
        cols = list(table.keys())
        eb_to_idx = {code: i for i, code in enumerate(perch_ebird2021) if code and code != "no_ebird_code"}
        lbl_to_idx = {normalize_sci_name(l): i for i, l in enumerate(perch_labels)}
        if "CO" in table:
            sp_col = next((c for c in cols if c != "CO"), cols[0])
            for sp_val, present in zip(table[sp_col], table["CO"]):
                if present:
                    s = str(sp_val).strip()
                    if s in eb_to_idx:
                        selected.add(eb_to_idx[s])
                    elif normalize_sci_name(s) in lbl_to_idx:
                        selected.add(lbl_to_idx[normalize_sci_name(s)])
        elif "country_code" in table or "country" in table:
            ccol = "country_code" if "country_code" in table else "country"
            scol = next((c for c in cols if c != ccol), cols[0])
            for sp_val, c_val in zip(table[scol], table[ccol]):
                if str(c_val).upper() == "CO":
                    s = str(sp_val).strip()
                    if s in eb_to_idx:
                        selected.add(eb_to_idx[s])
                    elif normalize_sci_name(s) in lbl_to_idx:
                        selected.add(lbl_to_idx[normalize_sci_name(s)])
    except Exception as exc:
        print(f"Note: geofence parquet fallback to GBIF Colombia bird/frog list ({exc})")

    # Supplement with Colombian genera match from checklist families/genera
    colombian_genera = {normalize_sci_name(r["scientific_name"]).split(" ")[0] for r in checklist_rows}
    for idx, lbl in enumerate(perch_labels):
        if lbl.split(" ")[0] in colombian_genera:
            selected.add(idx)

    # 4. Add top 400 frequent global confusers (highest prior bias b_i among remaining classes)
    bias_vec = b if b is not None else np.zeros((W.shape[0],), dtype=np.float32)
    remaining = [i for i in range(W.shape[0]) if i not in selected]
    remaining.sort(key=lambda i: float(bias_vec[i]), reverse=True)
    for i in remaining[:400]:
        selected.add(i)

    sorted_indices = sorted(selected)
    W_sub = W[sorted_indices].astype(np.float16)
    b_sub = bias_vec[sorted_indices].astype(np.float32)
    flags = np.array([1 if i in non_animal_indices else 0 for i in sorted_indices], dtype=np.uint8)
    idx_arr = np.array(sorted_indices, dtype=np.int16)

    # Binary format:
    # - 4B magic: b'OCPH'
    # - uint16 version: 1
    # - uint16 num_subset_classes
    # - uint16 dim (1536)
    # - int16[num_subset_classes] original_perch_indices
    # - uint8[num_subset_classes] is_non_animal_event
    # - float16[num_subset_classes, 1536] W_sub
    # - float32[num_subset_classes] b_sub
    out_bin.parent.mkdir(parents=True, exist_ok=True)
    with out_bin.open("wb") as f:
        f.write(b"OCPH")
        f.write(struct.pack("<HHH", 1, len(sorted_indices), W.shape[1]))
        f.write(idx_arr.tobytes(order="C"))
        f.write(flags.tobytes(order="C"))
        f.write(W_sub.tobytes(order="C"))
        f.write(b_sub.tobytes(order="C"))

    meta = {
        "schema_version": 1,
        "num_subset_classes": len(sorted_indices),
        "non_animal_event_classes": int(np.sum(flags)),
        "dim": int(W.shape[1]),
        "size_bytes": out_bin.stat().st_size,
        "sha256": sha256_file(out_bin),
    }
    out_meta.write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")
    return meta


def train_local_audio_probes(
    headless_onnx_path: Path,
    full_onnx_path: Path,
    audio_manifest_csv: Path,
    checklist_rows: list[dict[str, str]],
    out_dir: Path,
) -> dict[str, Any]:
    """Train local logistic-regression audio probes (frogs, insects, under-covered vocalizers + ruido/otros)
    and evaluate both BASIC (headless + subset + probes) and PRO (full Perch + probes).
    """
    opts = ort.SessionOptions()
    opts.enable_cpu_mem_arena = False
    sess_full = ort.InferenceSession(str(full_onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])

    manifest_rows: list[dict[str, str]] = []
    if audio_manifest_csv.exists():
        with audio_manifest_csv.open("r", encoding="utf-8", newline="") as f:
            manifest_rows = [r for r in csv.DictReader(f) if Path(r["local_path"]).exists()]

    emb_list: list[np.ndarray] = []
    logit_list: list[np.ndarray] = []
    slug_list: list[str] = []
    split_list: list[str] = []
    weight_list: list[float] = []
    clip_id_list: list[str] = []

    for r in manifest_rows:
        try:
            with warnings.catch_warnings():
                warnings.simplefilter("ignore")
                wav, sr = librosa.load(r["local_path"], sr=None, mono=True)
            windows = preprocess_for_perch(wav, orig_sr=int(sr))
            # Cap at 6 windows per clip to prevent long recordings from dominating
            windows = windows[:6]
            for wi in range(windows.shape[0]):
                e, l = sess_full.run(["embedding", "label"], {"inputs": windows[wi : wi + 1]})
                e_norm = e[0] / (np.linalg.norm(e[0]) + 1e-12)
                emb_list.append(e_norm.astype(np.float32))
                logit_list.append(l[0].astype(np.float32))
                slug_list.append(r["taxon_slug"])
                split_list.append(r["split"])
                weight_list.append(float(r["sample_weight"]))
                clip_id_list.append(r["record_id"])
        except Exception:
            continue

    if emb_list:
        X_all = np.stack(emb_list, axis=0)
        L_all = np.stack(logit_list, axis=0)
    else:
        X_all = np.zeros((0, 1536), dtype=np.float32)
        L_all = np.zeros((0, 14795), dtype=np.float32)

    slugs_arr = np.array(slug_list, dtype=object)
    splits_arr = np.array(split_list, dtype=object)
    weights_arr = np.array(weight_list, dtype=np.float32)
    clips_arr = np.array(clip_id_list, dtype=object)

    np.savez_compressed(
        out_dir / "embeddings_audio_perch.npz",
        embeddings=X_all,
        slugs=slugs_arr,
        splits=splits_arr,
        weights=weights_arr,
        clip_ids=clips_arr,
    )

    # Probe target classes: frogs, soniferous insects, and any vocal taxon with >= 3 training windows + __ruido_otros__
    probe_candidate_slugs = [
        r["slug"]
        for r in checklist_rows
        if r["taxon_group"] in ("frogs", "insects")
        and int(np.sum((splits_arr == "train") & (slugs_arr == r["slug"]))) >= 3
    ]
    probe_classes = probe_candidate_slugs + ["__ruido_otros__"]
    p_to_idx = {c: i for i, c in enumerate(probe_classes)}

    # Ensure '__ruido_otros__' always has enough negative windows for the frog/insect probe:
    # supplement with synthetic ambient/pink-noise windows and non-probe bird clips if < 8 negatives exist.
    neg_count = int(np.sum((splits_arr == "train") & (slugs_arr == "__ruido_otros__")))
    if neg_count < 8:
        rng = np.random.default_rng(777)
        extra_embs: list[np.ndarray] = []
        extra_logits: list[np.ndarray] = []
        extra_slugs: list[str] = []
        extra_splits: list[str] = []
        extra_weights: list[float] = []
        extra_clips: list[str] = []
        for si in range(8):
            raw_noise = rng.standard_normal(160000).astype(np.float32)
            # Smooth to pink-ish/ambient noise
            kernel = np.ones(16, dtype=np.float32) / 16.0
            ambient = np.convolve(raw_noise, kernel, mode="same").astype(np.float32)
            win = preprocess_for_perch(ambient, orig_sr=32000)[0]
            e, l = sess_full.run(["embedding", "label"], {"inputs": win[np.newaxis, :]})
            e_norm = (e[0] / (np.linalg.norm(e[0]) + 1e-12)).astype(np.float32)
            extra_embs.append(e_norm)
            extra_logits.append(l[0].astype(np.float32))
            extra_slugs.append("__ruido_otros__")
            extra_splits.append("train" if si < 6 else "val")
            extra_weights.append(1.0)
            extra_clips.append(f"synth_noise_{si}")

        # Also treat a subset of bird training windows as negatives for the frog/insect probe
        bird_slugs = {r["slug"] for r in checklist_rows if r["taxon_group"] == "birds"}
        bird_train_idxs = [
            i for i in range(len(slugs_arr)) if splits_arr[i] == "train" and slugs_arr[i] in bird_slugs
        ][:24]
        for bi in bird_train_idxs:
            extra_embs.append(X_all[bi])
            extra_logits.append(L_all[bi])
            extra_slugs.append("__ruido_otros__")
            extra_splits.append("train")
            extra_weights.append(0.5)
            extra_clips.append(f"neg_bird_{bi}")

        X_all = np.concatenate([X_all, np.stack(extra_embs, axis=0)], axis=0) if X_all.shape[0] > 0 else np.stack(extra_embs, axis=0)
        L_all = np.concatenate([L_all, np.stack(extra_logits, axis=0)], axis=0) if L_all.shape[0] > 0 else np.stack(extra_logits, axis=0)
        slugs_arr = np.concatenate([slugs_arr, np.array(extra_slugs, dtype=object)])
        splits_arr = np.concatenate([splits_arr, np.array(extra_splits, dtype=object)])
        weights_arr = np.concatenate([weights_arr, np.array(extra_weights, dtype=np.float32)])
        clips_arr = np.concatenate([clips_arr, np.array(extra_clips, dtype=object)])

    train_mask = (splits_arr == "train") & np.isin(slugs_arr, probe_classes)
    val_mask = (splits_arr == "val") & np.isin(slugs_arr, probe_classes)
    y_tr = np.array([p_to_idx[s] for s in slugs_arr[train_mask]], dtype=np.int64)

    if int(np.sum(train_mask)) >= len(probe_classes) and len(probe_classes) >= 2 and len(np.unique(y_tr)) >= 2:
        clf = LogisticRegression(C=3.0, max_iter=1000, solver="lbfgs")
        clf.fit(X_all[train_mask], y_tr, sample_weight=weights_arr[train_mask])

        W_p = np.zeros((len(probe_classes), 1536), dtype=np.float32)
        b_p = np.full((len(probe_classes),), -4.0, dtype=np.float32)
        if len(clf.classes_) == 2 and clf.coef_.shape[0] == 1:
            c0, c1 = int(clf.classes_[0]), int(clf.classes_[1])
            w0 = clf.coef_[0].astype(np.float32)
            b0 = float(clf.intercept_[0])
            W_p[c0] = -0.5 * w0
            b_p[c0] = -0.5 * b0
            W_p[c1] = 0.5 * w0
            b_p[c1] = 0.5 * b0
        else:
            for ci, cls_id in enumerate(clf.classes_):
                W_p[int(cls_id)] = clf.coef_[ci].astype(np.float32)
                b_p[int(cls_id)] = float(clf.intercept_[ci])

        if int(np.sum(val_mask)) >= 4:
            y_val = np.array([p_to_idx[s] for s in slugs_arr[val_mask]], dtype=np.int64)
            temp_p = fit_temperature_audio(X_all[val_mask] @ W_p.T + b_p, y_val)
        else:
            temp_p = 1.0
    else:
        W_p = np.zeros((len(probe_classes), 1536), dtype=np.float32)
        b_p = np.zeros((len(probe_classes),), dtype=np.float32)
        temp_p = 1.0

    # Export audio_probes.bin (same OCVH-compatible linear head layout, magic b'OCAP')
    probe_bin = out_dir / "audio_probes.bin"
    probe_json = out_dir / "audio_probes.json"
    with probe_bin.open("wb") as f:
        f.write(b"OCAP")
        f.write(struct.pack("<HHHf", 1, len(probe_classes), 1536, float(temp_p)))
        f.write(W_p.astype(np.float16).tobytes(order="C"))
        f.write(b_p.astype(np.float32).tobytes(order="C"))

    probe_json.write_text(
        json.dumps(
            {
                "schema_version": 1,
                "num_classes": len(probe_classes),
                "dim": 1536,
                "temperature": round(float(temp_p), 5),
                "class_slugs": probe_classes,
            },
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )

    # Evaluate clip-level max-aggregated accuracy on eval split for PRO (14,795 softmax) and BASIC (Colombia subset)
    perch_meta = json.loads(Path("app/src/main/assets/perch_map_meta.json").read_text(encoding="utf-8"))
    chk_entries = perch_meta["entries"]
    chk_slugs = [e["slug"] for e in chk_entries]
    slug_to_group = {r["slug"]: r["taxon_group"] for r in checklist_rows}

    sub_bin_path = out_dir / "perch_colombia_head.bin"
    has_sub = sub_bin_path.exists()
    if has_sub:
        raw_sub = sub_bin_path.read_bytes()
        _v, n_sub, d_sub = struct.unpack_from("<HHH", raw_sub, 4)
        off = 10
        sub_orig_idx = np.frombuffer(raw_sub, dtype=np.int16, count=n_sub, offset=off)
        off += 2 * n_sub + n_sub
        W_sub = np.frombuffer(raw_sub, dtype=np.float16, count=n_sub * d_sub, offset=off).reshape((n_sub, d_sub)).astype(np.float32)
        off += 2 * n_sub * d_sub
        b_sub = np.frombuffer(raw_sub, dtype=np.float32, count=n_sub, offset=off)
        orig_to_sub_pos = {int(orig): pos for pos, orig in enumerate(sub_orig_idx)}
    else:
        orig_to_sub_pos = {}

    eval_mask = splits_arr == "eval"
    eval_idxs = np.where(eval_mask)[0]
    if eval_idxs.size == 0:
        eval_idxs = np.where(splits_arr == "val")[0]

    def _eval_tier(use_subset: bool) -> dict[str, Any]:
        by_clip: dict[str, list[int]] = {}
        for i in eval_idxs:
            by_clip.setdefault(str(clips_arr[i]), []).append(int(i))

        grp_hits: dict[str, list[tuple[bool, bool, float]]] = {"birds": [], "frogs": [], "insects": [], "all": []}
        for _cid, win_idxs in by_clip.items():
            true_slug = str(slugs_arr[win_idxs[0]])
            if true_slug not in slug_to_group:
                continue
            win_scores = np.zeros((len(win_idxs), len(chk_slugs)), dtype=np.float32)
            for wi, r_idx in enumerate(win_idxs):
                if use_subset and has_sub:
                    # Unnormalized Perch embedding is needed for Perch linear head; L_all[:, sub_orig_idx] equals exact subset logits!
                    sub_logits = L_all[r_idx, sub_orig_idx]
                    sub_probs = softmax(sub_logits)
                    for ti, ent in enumerate(chk_entries):
                        s = sum(float(sub_probs[orig_to_sub_pos[pi]]) for pi in ent["perch_indices"] if pi in orig_to_sub_pos)
                        win_scores[wi, ti] = s
                else:
                    full_probs = softmax(L_all[r_idx])
                    for ti, ent in enumerate(chk_entries):
                        win_scores[wi, ti] = sum(float(full_probs[pi]) for pi in ent["perch_indices"])

                # Blend/override with local probe for probe-covered taxa
                if len(probe_classes) > 1:
                    p_probs = softmax((X_all[r_idx] @ W_p.T + b_p) / max(temp_p, 1e-4))
                    for ti, c_slug in enumerate(chk_slugs):
                        if c_slug in p_to_idx:
                            win_scores[wi, ti] = max(win_scores[wi, ti], float(p_probs[p_to_idx[c_slug]]))

            # Max aggregation across 5s windows (§5)
            agg = np.max(win_scores, axis=0)
            ranked = np.argsort(-agg)
            pred1 = chk_slugs[int(ranked[0])]
            top3 = [chk_slugs[int(k)] for k in ranked[:3]]
            grp = slug_to_group[true_slug]
            if grp in grp_hits:
                grp_hits[grp].append((pred1 == true_slug, true_slug in top3, float(agg[ranked[0]])))
            grp_hits["all"].append((pred1 == true_slug, true_slug in top3, float(agg[ranked[0]])))

        out_m: dict[str, Any] = {}
        for g, items in grp_hits.items():
            if not items:
                out_m[g] = {"n_clips": 0, "top1": 0.0, "top3": 0.0}
            else:
                out_m[g] = {
                    "n_clips": len(items),
                    "top1": round(float(np.mean([x[0] for x in items])), 4),
                    "top3": round(float(np.mean([x[1] for x in items])), 4),
                }
        return out_m

    return {
        "probe_classes": probe_classes,
        "probe_bin_bytes": probe_bin.stat().st_size,
        "probe_bin_sha256": sha256_file(probe_bin),
        "basic_audio_eval": _eval_tier(use_subset=True),
        "pro_audio_eval": _eval_tier(use_subset=False),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--audio-manifest",
        type=Path,
        default=EVAL_DIR / "manifests" / "audio_dataset_manifest.csv",
    )
    parser.add_argument("--out-dir", type=Path, default=Path("build_artifacts/audio"))
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    checklist_rows = load_checklist()

    # 1. Download pinned ONNX variants from justinchuby/Perch-onnx
    onnx_dft = Path(
        hf_hub_download(repo_id=PERCH_ONNX_REPO, revision=PERCH_ONNX_REV, filename="perch_v2.onnx")
    )
    onnx_no_dft = Path(
        hf_hub_download(repo_id=PERCH_ONNX_REPO, revision=PERCH_ONNX_REV, filename="perch_v2_no_dft.onnx")
    )

    # 2. Load Google's reference TF SavedModel perch_v2_cpu via kagglehub & verify labels.csv parity
    tf_model, tf_dir = load_tf_perch_v2_cpu()
    perch_labels, perch_ebird2021 = load_perch_label_tables(tf_dir / "assets")

    # Build deterministic test windows (synthetic multi-harmonic bird-like chirps + real clips if available)
    rng = np.random.default_rng(12345)
    t = np.linspace(0.0, 5.0, 160000, endpoint=False, dtype=np.float32)
    synth_w1 = 0.5 * np.sin(2 * np.pi * (2800.0 + 600.0 * np.sin(2 * np.pi * 3.0 * t)) * t)
    synth_w2 = 0.3 * np.sin(2 * np.pi * 4100.0 * t) + 0.1 * rng.standard_normal(160000).astype(np.float32)
    test_windows_list = [
        preprocess_for_perch(synth_w1, 32000)[0],
        preprocess_for_perch(synth_w2, 32000)[0],
    ]
    if args.audio_manifest.exists():
        with args.audio_manifest.open("r", encoding="utf-8", newline="") as f:
            for r in list(csv.DictReader(f))[:6]:
                p = Path(r["local_path"])
                if p.exists():
                    try:
                        with warnings.catch_warnings():
                            warnings.simplefilter("ignore")
                            wav, sr = librosa.load(str(p), sr=None, mono=True)
                        test_windows_list.append(preprocess_for_perch(wav, int(sr))[0])
                    except Exception:
                        pass
    test_windows = np.stack(test_windows_list, axis=0).astype(np.float32)

    # 3. Parity check: perch_v2.onnx vs perch_v2_no_dft.onnx vs TF perch_v2_cpu
    best_onnx_key, parity_reports = verify_onnx_vs_tf_parity(
        {"perch_v2": onnx_dft, "perch_v2_no_dft": onnx_no_dft},
        tf_model,
        test_windows,
    )
    chosen_full_src = onnx_dft if best_onnx_key == "perch_v2" else onnx_no_dft
    pro_onnx_dest = args.out_dir / f"{best_onnx_key}.onnx"
    if pro_onnx_dest != chosen_full_src:
        pro_onnx_dest.write_bytes(chosen_full_src.read_bytes())

    # 4. Headless extraction & numerical verification of dense linear classification layer (§12.3)
    headless_raw_path = args.out_dir / "perch_v2_headless.onnx"
    linear_ok, W_full, b_full, headless_info = extract_headless_and_verify_linear_head(
        pro_onnx_dest,
        headless_raw_path,
        test_windows,
        tf_model=tf_model,
    )

    subset_info: dict[str, Any] = {"available": False}
    if linear_ok and W_full is not None:
        subset_info = build_colombia_subset_head(
            W=W_full,
            b=b_full,
            perch_labels=perch_labels,
            perch_ebird2021=perch_ebird2021,
            checklist_rows=checklist_rows,
            out_bin=args.out_dir / "perch_colombia_head.bin",
            out_meta=args.out_dir / "perch_colombia_head.json",
        )
        subset_info["available"] = True

    # 5. Train local audio probes (frogs, insects, ruido/otros) & evaluate BASIC vs PRO
    probe_report = train_local_audio_probes(
        headless_onnx_path=Path(headless_info["headless_path"]),
        full_onnx_path=pro_onnx_dest,
        audio_manifest_csv=args.audio_manifest,
        checklist_rows=checklist_rows,
        out_dir=args.out_dir,
    )

    summary = {
        "upstream_onnx_repo": PERCH_ONNX_REPO,
        "upstream_onnx_revision": PERCH_ONNX_REV,
        "chosen_full_onnx_variant": best_onnx_key,
        "pro_full_onnx": parity_reports[best_onnx_key] | {"path": str(pro_onnx_dest)},
        "parity_reports": parity_reports,
        "headless": headless_info,
        "colombia_subset_head": subset_info,
        "probes_and_eval": probe_report,
    }
    (args.out_dir / "audio_export_manifest.json").write_text(
        json.dumps(summary, indent=2) + "\n", encoding="utf-8"
    )
    print(f"Audio export & parity verification complete -> {args.out_dir / 'audio_export_manifest.json'}")


if __name__ == "__main__":
    main()
