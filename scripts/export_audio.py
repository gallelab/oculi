#!/usr/bin/env python3
"""Perch 2.0 parity verification against Google's TF perch_v2_cpu (kagglehub),
BASIC headless ONNX extraction (exposing `embedding` + `spatial_embedding`) +
numerical ProtoPNet head verification + FP16 Colombia subset head (`perch_colombia_head.bin`),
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
from perch_protopnet_head import (
    PROTOPNET_BINARY_LAYOUT_DOC,
    PROTOPNET_HEAD_HEADER_FMT,
    PROTOPNET_HEAD_HEADER_SIZE,
    PROTOPNET_HEAD_MAGIC,
    PROTOPNET_HEAD_VERSION,
    compute_protopnet_logits,
    read_protopnet_subset_head_bin,
    write_protopnet_subset_head_bin,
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


def _collect_onnx_constant_tensors(model: onnx.ModelProto) -> dict[str, np.ndarray]:
    """Collect all initializer and Constant-node tensors from an ONNX graph."""
    tensors: dict[str, np.ndarray] = {}
    for init in model.graph.initializer:
        tensors[init.name] = onnx.numpy_helper.to_array(init)
    for node in model.graph.node:
        if node.op_type == "Constant":
            for attr in node.attribute:
                if attr.name == "value" and attr.HasField("t"):
                    out_name = node.output[0] if node.output else node.name
                    tensors[out_name] = onnx.numpy_helper.to_array(attr.t)
    return tensors


def extract_protopnet_head_params(full_model: onnx.ModelProto) -> dict[str, Any] | None:
    """Structurally trace Perch 2.0's ProtoPNet head from `label` back to `spatial_embedding`.

    Perch 2.0 head topology:
        spatial_embedding [B, 16, 4, 1536]
        -> Div(x, sqrt(sum(x^2, axis=-1, keepdims=True)) + eps)
        -> MatMul(..., prototypes [1536, C*K])
        -> Reshape [B, 16, 4, C, K]
        -> ReduceMax over spatial axes (1, 2) -> [B, C, K]
        -> Mul(..., proto_weights [1, C, K])
        -> ReduceSum over prototype axis (-1) -> [B, C]
        -> Add(..., bias [1, C]) -> label [B, C]
    """
    tensors = _collect_onnx_constant_tensors(full_model)
    prod_map = {out: node for node in full_model.graph.node for out in node.output}

    bias: np.ndarray | None = None
    proto_weights: np.ndarray | None = None
    prototypes_flat: np.ndarray | None = None
    l2_norm_eps: float = 1e-5

    def _split_const_and_node(node: onnx.NodeProto) -> tuple[np.ndarray | None, str | None]:
        const_arr: np.ndarray | None = None
        next_inp: str | None = None
        for inp in node.input:
            if inp in tensors and const_arr is None:
                const_arr = tensors[inp]
            elif inp in prod_map or inp == "spatial_embedding":
                next_inp = inp
        return const_arr, next_inp

    # 1. Add(..., bias) -> label
    add_node = prod_map.get("label")
    if add_node is None or add_node.op_type != "Add":
        return None
    bias_arr, sum_inp = _split_const_and_node(add_node)
    if bias_arr is None or sum_inp is None:
        return None
    bias = bias_arr.reshape((-1,)).astype(np.float32)
    num_classes = int(bias.shape[0])

    # 2. ReduceSum(...) -> sum_inp
    rsum_node = prod_map.get(sum_inp)
    if rsum_node is None or rsum_node.op_type != "ReduceSum":
        return None
    mul_inp = rsum_node.input[0]

    # 3. Mul(..., proto_weights) -> mul_inp
    mul_node = prod_map.get(mul_inp)
    if mul_node is None or mul_node.op_type != "Mul":
        return None
    pw_arr, rmax_inp = _split_const_and_node(mul_node)
    if pw_arr is None or rmax_inp is None:
        return None
    pw_squeezed = np.squeeze(pw_arr)
    if pw_squeezed.ndim != 2 or pw_squeezed.shape[0] != num_classes:
        return None
    proto_weights = pw_squeezed.astype(np.float32)
    num_prototypes = int(proto_weights.shape[1])

    # 4. ReduceMax -> Reshape -> MatMul
    rmax_node = prod_map.get(rmax_inp)
    if rmax_node is None or rmax_node.op_type != "ReduceMax":
        return None
    reshape_inp = rmax_node.input[0]

    reshape_node = prod_map.get(reshape_inp)
    if reshape_node is None or reshape_node.op_type != "Reshape":
        return None
    matmul_inp = reshape_node.input[0]

    matmul_node = prod_map.get(matmul_inp)
    if matmul_node is None or matmul_node.op_type != "MatMul":
        return None
    p_arr, div_inp = _split_const_and_node(matmul_node)
    if p_arr is None or div_inp is None or p_arr.ndim != 2:
        return None
    if p_arr.shape[1] != num_classes * num_prototypes:
        return None
    prototypes_flat = p_arr.astype(np.float32)
    dim = int(prototypes_flat.shape[0])

    # Convert [D, C*K] -> [C, K, D] so each prototype is a contiguous D-vector
    prototypes_ckd = np.ascontiguousarray(
        np.transpose(prototypes_flat.reshape((dim, num_classes, num_prototypes)), (1, 2, 0)),
        dtype=np.float32,
    )

    # 5. Div(spatial_embedding, Add(Sqrt(...), eps)) -> div_inp
    div_node = prod_map.get(div_inp)
    if div_node is not None and div_node.op_type == "Div" and len(div_node.input) == 2:
        if "spatial_embedding" not in div_node.input:
            return None
        denom_name = div_node.input[1]
        denom_node = prod_map.get(denom_name)
        if denom_node is not None and denom_node.op_type == "Add":
            eps_arr, _ = _split_const_and_node(denom_node)
            if eps_arr is not None and eps_arr.size == 1:
                l2_norm_eps = float(eps_arr.reshape(()))

    return {
        "prototypes": prototypes_ckd,
        "proto_weights": proto_weights,
        "bias": bias,
        "l2_norm_eps": l2_norm_eps,
        "num_classes": num_classes,
        "num_prototypes": num_prototypes,
        "dim": dim,
    }


def select_colombia_subset_indices(
    perch_labels: list[str],
    perch_ebird2021: list[str],
    checklist_rows: list[dict[str, str]],
    bias: np.ndarray,
    perch_meta_path: Path = Path("app/src/main/assets/perch_map_meta.json"),
) -> tuple[list[int], set[int]]:
    """Select Perch class indices for Colombian species + frequent confusers + all FSD50K non-animal classes (§12.3)."""
    selected: set[int] = set()
    non_animal_indices: set[int] = set()

    # 1. Include all FSD50K non-animal event classes (single-word / Capitalized non-binomial labels)
    for idx, lbl in enumerate(perch_labels):
        parts = lbl.split(" ")
        if len(parts) == 1 or not parts[1].islower():
            selected.add(idx)
            non_animal_indices.add(idx)

    # 2. Include all checklist-mapped Perch indices
    if perch_meta_path.exists():
        pmeta = json.loads(perch_meta_path.read_text(encoding="utf-8"))
        for entry in pmeta.get("entries", []):
            for pi in entry.get("perch_indices", []):
                selected.add(int(pi))

    # 3. Include Colombian species from perch-hoplite's official geofence parquet if available
    try:
        import pyarrow.parquet as pq

        CACHE_DIR.mkdir(parents=True, exist_ok=True)
        pq_cache = CACHE_DIR / "perch_species_country_index.parquet"
        if not pq_cache.exists():
            pq_cache.write_bytes(http_get_bytes(PERCH_COUNTRY_INDEX_URL, timeout=30))
        table = pq.read_table(pq_cache).to_pydict()
        cols = list(table.keys())
        eb_to_idx = {code: i for i, code in enumerate(perch_ebird2021) if code and code != "no_ebird_code"}
        lbl_to_idx = {normalize_sci_name(l): i for i, l in enumerate(perch_labels)}

        def _add_species(sp_val: Any) -> None:
            s = str(sp_val).strip()
            if s in eb_to_idx:
                selected.add(eb_to_idx[s])
            elif normalize_sci_name(s) in lbl_to_idx:
                selected.add(lbl_to_idx[normalize_sci_name(s)])

        if "countries" in table:
            sp_col = "species_id" if "species_id" in table else next((c for c in cols if c != "countries"), cols[0])
            for sp_val, c_list in zip(table[sp_col], table["countries"]):
                if c_list and any(str(c).strip().lower() in ("colombia", "co") for c in c_list):
                    _add_species(sp_val)
        elif "CO" in table:
            sp_col = next((c for c in cols if c != "CO"), cols[0])
            for sp_val, present in zip(table[sp_col], table["CO"]):
                if present:
                    _add_species(sp_val)
        elif "country_code" in table or "country" in table:
            ccol = "country_code" if "country_code" in table else "country"
            scol = next((c for c in cols if c != ccol), cols[0])
            for sp_val, c_val in zip(table[scol], table[ccol]):
                if str(c_val).strip().lower() in ("co", "colombia"):
                    _add_species(sp_val)
    except Exception as exc:
        print(f"Note: geofence parquet fallback to checklist genera ({exc})")

    # Supplement with Colombian genera match from checklist
    colombian_genera = {normalize_sci_name(r["scientific_name"]).split(" ")[0] for r in checklist_rows}
    for idx, lbl in enumerate(perch_labels):
        if lbl.split(" ")[0] in colombian_genera:
            selected.add(idx)

    # 4. Add top 400 frequent global confusers (highest prior bias b_i among remaining classes)
    num_total = int(bias.shape[0])
    remaining = [i for i in range(num_total) if i not in selected]
    remaining.sort(key=lambda i: float(bias[i]), reverse=True)
    for i in remaining[:400]:
        selected.add(i)

    return sorted(selected), non_animal_indices


def build_colombia_subset_head(
    protopnet_params: dict[str, Any],
    perch_labels: list[str],
    perch_ebird2021: list[str],
    checklist_rows: list[dict[str, str]],
    out_bin: Path,
    out_meta: Path,
) -> dict[str, Any]:
    """Slice Perch 2.0 ProtoPNet head for Colombian species + confusers + FSD50K classes and save in FP16."""
    prototypes = protopnet_params["prototypes"]          # [14795, 4, 1536]
    proto_weights = protopnet_params["proto_weights"]    # [14795, 4]
    bias = protopnet_params["bias"]                      # [14795]
    l2_norm_eps = float(protopnet_params["l2_norm_eps"])

    sorted_indices, non_animal_indices = select_colombia_subset_indices(
        perch_labels=perch_labels,
        perch_ebird2021=perch_ebird2021,
        checklist_rows=checklist_rows,
        bias=bias,
    )

    idx_arr = np.array(sorted_indices, dtype=np.int16)
    flags = np.array([1 if i in non_animal_indices else 0 for i in sorted_indices], dtype=np.uint8)
    p_sub = prototypes[sorted_indices].astype(np.float16)
    w_sub = proto_weights[sorted_indices].astype(np.float32)
    b_sub = bias[sorted_indices].astype(np.float32)

    write_protopnet_subset_head_bin(
        out_bin=out_bin,
        prototypes=p_sub,
        proto_weights=w_sub,
        bias=b_sub,
        original_perch_indices=idx_arr,
        is_non_animal_event=flags,
        l2_norm_eps=l2_norm_eps,
    )

    meta = {
        "schema_version": PROTOPNET_HEAD_VERSION,
        "head_type": "protopnet",
        "num_subset_classes": len(sorted_indices),
        "num_prototypes_per_class": int(proto_weights.shape[1]),
        "non_animal_event_classes": int(np.sum(flags)),
        "dim": int(prototypes.shape[2]),
        "l2_norm_eps": l2_norm_eps,
        "prototypes_dtype": "float16",
        "proto_weights_dtype": "float32",
        "bias_dtype": "float32",
        "binary_layout": (
            "header<4sHHHHf>(magic='OCPH',version=2,N,K,D,eps) + "
            "float32[N,K] proto_weights + float32[N] bias + "
            "float16[N,K,D] prototypes + int16[N] original_perch_indices + "
            "uint8[N] is_non_animal_event"
        ),
        "size_bytes": out_bin.stat().st_size,
        "size_mb": round(out_bin.stat().st_size / (1024 * 1024), 2),
        "sha256": sha256_file(out_bin),
    }
    out_meta.write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")
    return meta


def extract_headless_and_verify_protopnet_head(
    full_onnx_path: Path,
    headless_onnx_path: Path,
    test_windows: np.ndarray,
    perch_labels: list[str],
    perch_ebird2021: list[str],
    checklist_rows: list[dict[str, str]],
    out_bin: Path,
    out_meta: Path,
) -> tuple[bool, dict[str, Any], dict[str, Any]]:
    """Extract Perch 2.0 headless ONNX (exposing `embedding` + `spatial_embedding`),
    build the FP16 Colombia ProtoPNet subset head, and strictly verify max logit error < 1e-3
    against the full Perch ONNX model on test clips.
    """
    onnx.utils.extract_model(
        input_path=str(full_onnx_path),
        output_path=str(headless_onnx_path),
        input_names=["inputs"],
        output_names=["embedding", "spatial_embedding"],
        check_model=False,
    )
    m_head = onnx.load(str(headless_onnx_path))
    onnx.save_model(m_head, str(headless_onnx_path), save_as_external_data=False)

    full_model = onnx.load(str(full_onnx_path))
    protopnet_params = extract_protopnet_head_params(full_model)
    if protopnet_params is None:
        print("[warn] Perch ProtoPNet head tensors could not be traced from ONNX graph.")

    opts = ort.SessionOptions()
    opts.enable_cpu_mem_arena = False
    sess_full = ort.InferenceSession(str(full_onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])
    sess_headless = ort.InferenceSession(str(headless_onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])

    full_embs, full_sps, full_logits = [], [], []
    head_embs, head_sps = [], []
    for i in range(test_windows.shape[0]):
        fe, fsp, fl = sess_full.run(
            ["embedding", "spatial_embedding", "label"],
            {"inputs": test_windows[i : i + 1]},
        )
        he, hsp = sess_headless.run(
            ["embedding", "spatial_embedding"],
            {"inputs": test_windows[i : i + 1]},
        )
        full_embs.append(fe[0])
        full_sps.append(fsp[0])
        full_logits.append(fl[0])
        head_embs.append(he[0])
        head_sps.append(hsp[0])

    fe_arr = np.stack(full_embs, axis=0)
    fsp_arr = np.stack(full_sps, axis=0)
    fl_arr = np.stack(full_logits, axis=0)
    he_arr = np.stack(head_embs, axis=0)
    hsp_arr = np.stack(head_sps, axis=0)

    headless_emb_max_diff = float(np.max(np.abs(fe_arr - he_arr)))
    headless_spatial_max_diff = float(np.max(np.abs(fsp_arr - hsp_arr)))

    head_verified = False
    head_max_logit_diff = float("inf")
    head_fp32_max_logit_diff = float("inf")
    subset_top1_agreement = 0.0
    subset_info: dict[str, Any] = {"available": False}
    loaded_head: dict[str, Any] | None = None

    if protopnet_params is not None:
        subset_info = build_colombia_subset_head(
            protopnet_params=protopnet_params,
            perch_labels=perch_labels,
            perch_ebird2021=perch_ebird2021,
            checklist_rows=checklist_rows,
            out_bin=out_bin,
            out_meta=out_meta,
        )
        # Reload from serialized FP16 binary on disk to verify exact on-device artifact parity
        loaded_head = read_protopnet_subset_head_bin(out_bin)
        orig_idx = loaded_head["original_perch_indices"].astype(np.int64)
        ref_sub_logits = fl_arr[:, orig_idx]

        # Check FP32 unquantized reference parity
        fp32_sub_logits = compute_protopnet_logits(
            hsp_arr,
            protopnet_params["prototypes"][orig_idx],
            protopnet_params["proto_weights"][orig_idx],
            protopnet_params["bias"][orig_idx],
            protopnet_params["l2_norm_eps"],
        )
        head_fp32_max_logit_diff = float(np.max(np.abs(ref_sub_logits - fp32_sub_logits)))

        # Check serialized FP16 prototypes + FP32 weights/bias parity
        fp16_sub_logits = compute_protopnet_logits(
            hsp_arr,
            loaded_head["prototypes"],
            loaded_head["proto_weights"],
            loaded_head["bias"],
            loaded_head["l2_norm_eps"],
        )
        head_max_logit_diff = float(np.max(np.abs(ref_sub_logits - fp16_sub_logits)))
        subset_top1_agreement = float(
            np.mean(np.argmax(ref_sub_logits, axis=-1) == np.argmax(fp16_sub_logits, axis=-1))
        )
        head_verified = bool(head_max_logit_diff < 1e-3)
        subset_info["available"] = head_verified
        subset_info["max_logit_abs_diff_vs_full"] = round(head_max_logit_diff, 6)
        subset_info["top1_agreement_vs_full"] = round(subset_top1_agreement, 4)

        if not head_verified:
            print(
                f"[warn] ProtoPNet FP16 subset head failed strict parity (< 1e-3): "
                f"max_logit_diff={head_max_logit_diff:.6f} (fp32_diff={head_fp32_max_logit_diff:.6f})"
            )
            out_bin.unlink(missing_ok=True)
            out_meta.unlink(missing_ok=True)
            subset_info = {"available": False, "max_logit_abs_diff_vs_full": round(head_max_logit_diff, 6)}

    # Optional FP16 headless backbone check: only adopt FP16 backbone if end-to-end logit diff stays < 1e-3
    headless_fp16 = headless_onnx_path.with_name("perch_v2_headless_fp16.onnx")
    convert_onnx_to_fp16_weights(headless_onnx_path, headless_fp16)
    sess_h16 = ort.InferenceSession(str(headless_fp16), sess_options=opts, providers=["CPUExecutionProvider"])
    h16_embs_list, h16_sps_list = [], []
    for i in range(test_windows.shape[0]):
        e16, sp16 = sess_h16.run(["embedding", "spatial_embedding"], {"inputs": test_windows[i : i + 1]})
        h16_embs_list.append(e16[0])
        h16_sps_list.append(sp16[0])
    h16_embs = np.stack(h16_embs_list, axis=0)
    h16_sps = np.stack(h16_sps_list, axis=0)
    h16_cos = float(
        np.mean(
            np.sum(he_arr * h16_embs, axis=-1)
            / (np.linalg.norm(he_arr, axis=-1) * np.linalg.norm(h16_embs, axis=-1) + 1e-12)
        )
    )
    h16_subset_max_logit_diff = float("inf")
    if head_verified and loaded_head is not None:
        orig_idx = loaded_head["original_perch_indices"].astype(np.int64)
        h16_sub_logits = compute_protopnet_logits(
            h16_sps,
            loaded_head["prototypes"],
            loaded_head["proto_weights"],
            loaded_head["bias"],
            loaded_head["l2_norm_eps"],
        )
        h16_subset_max_logit_diff = float(np.max(np.abs(fl_arr[:, orig_idx] - h16_sub_logits)))

    if h16_cos >= 0.999 and h16_subset_max_logit_diff < 1e-3:
        chosen_headless = headless_fp16
        headless_onnx_path.unlink(missing_ok=True)
    else:
        chosen_headless = headless_onnx_path
        headless_fp16.unlink(missing_ok=True)

    info = {
        "head_type": "protopnet",
        "headless_path": str(chosen_headless),
        "headless_outputs": ["embedding", "spatial_embedding"],
        "headless_size_bytes": chosen_headless.stat().st_size,
        "headless_size_mb": round(chosen_headless.stat().st_size / (1024 * 1024), 2),
        "headless_sha256": sha256_file(chosen_headless),
        "headless_emb_max_diff_vs_full": round(headless_emb_max_diff, 7),
        "headless_spatial_emb_max_diff_vs_full": round(headless_spatial_max_diff, 7),
        "headless_fp16_cosine": round(h16_cos, 7),
        "headless_fp16_subset_max_logit_diff": round(h16_subset_max_logit_diff, 6)
        if np.isfinite(h16_subset_max_logit_diff)
        else None,
        "head_verified": head_verified,
        "linear_head_verified": head_verified,
        "head_max_logit_diff": round(head_max_logit_diff, 6) if np.isfinite(head_max_logit_diff) else None,
        "head_fp32_max_logit_diff": round(head_fp32_max_logit_diff, 6)
        if np.isfinite(head_fp32_max_logit_diff)
        else None,
        "linear_head_max_logit_diff": round(head_max_logit_diff, 6) if np.isfinite(head_max_logit_diff) else None,
        "head_subset_top1_agreement": round(subset_top1_agreement, 4) if head_verified else 0.0,
    }
    return head_verified, info, subset_info


def train_local_audio_probes(
    headless_onnx_path: Path,
    full_onnx_path: Path,
    audio_manifest_csv: Path,
    checklist_rows: list[dict[str, str]],
    out_dir: Path,
    allow_global_vagrants: bool = False,
) -> dict[str, Any]:
    """Train local logistic-regression audio probes (frogs, insects, under-covered vocalizers + ruido/otros)
    and evaluate both BASIC (headless spatial_embedding + ProtoPNet Colombia head + probes) and PRO (full Perch + probes).
    When allow_global_vagrants is False (default), PRO applies the Colombia geographic mask before softmax.
    """
    opts = ort.SessionOptions()
    opts.enable_cpu_mem_arena = False
    sess_full = ort.InferenceSession(str(full_onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])

    sub_bin_path = out_dir / "perch_colombia_head.bin"
    has_sub = sub_bin_path.exists()
    sub_head: dict[str, Any] | None = None
    sess_headless: ort.InferenceSession | None = None
    orig_to_sub_pos: dict[int, int] = {}
    if has_sub:
        sub_head = read_protopnet_subset_head_bin(sub_bin_path)
        sess_headless = ort.InferenceSession(str(headless_onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])
        orig_to_sub_pos = {
            int(orig): pos for pos, orig in enumerate(sub_head["original_perch_indices"])
        }

    manifest_rows: list[dict[str, str]] = []
    if audio_manifest_csv.exists():
        with audio_manifest_csv.open("r", encoding="utf-8", newline="") as f:
            manifest_rows = [r for r in csv.DictReader(f) if Path(r["local_path"]).exists()]

    emb_list: list[np.ndarray] = []
    logit_list: list[np.ndarray] = []
    sub_logit_list: list[np.ndarray] = []
    slug_list: list[str] = []
    split_list: list[str] = []
    weight_list: list[float] = []
    clip_id_list: list[str] = []
    is_nc_list: list[bool] = []

    for r in manifest_rows:
        try:
            with warnings.catch_warnings():
                warnings.simplefilter("ignore")
                wav, sr = librosa.load(r["local_path"], sr=None, mono=True)
            windows = preprocess_for_perch(wav, orig_sr=int(sr))
            # Cap at 6 windows per clip to prevent long recordings from dominating
            windows = windows[:6]
            row_lic = str(r.get("license") or "").strip().lower()
            row_is_nc = (
                str(r.get("is_nc") or "").strip().lower() == "true"
                or "nc" in row_lic
                or "audio_nc" in str(r.get("local_path") or "")
            )
            for wi in range(windows.shape[0]):
                win_batch = windows[wi : wi + 1]
                e, l = sess_full.run(["embedding", "label"], {"inputs": win_batch})
                e_norm = e[0] / (np.linalg.norm(e[0]) + 1e-12)
                emb_list.append(e_norm.astype(np.float32))
                logit_list.append(l[0].astype(np.float32))
                if has_sub and sess_headless is not None and sub_head is not None:
                    h_sp = sess_headless.run(["spatial_embedding"], {"inputs": win_batch})[0]
                    s_l = compute_protopnet_logits(
                        h_sp,
                        sub_head["prototypes"],
                        sub_head["proto_weights"],
                        sub_head["bias"],
                        sub_head["l2_norm_eps"],
                    )[0]
                    sub_logit_list.append(s_l.astype(np.float32))
                slug_list.append(r["taxon_slug"])
                split_list.append(r["split"])
                weight_list.append(float(r["sample_weight"]))
                clip_id_list.append(r["record_id"])
                is_nc_list.append(row_is_nc)
        except Exception:
            continue

    if emb_list:
        X_all = np.stack(emb_list, axis=0)
        L_all = np.stack(logit_list, axis=0)
        L_sub_all = np.stack(sub_logit_list, axis=0) if sub_logit_list else np.zeros((0, 0), dtype=np.float32)
    else:
        X_all = np.zeros((0, 1536), dtype=np.float32)
        L_all = np.zeros((0, 14795), dtype=np.float32)
        L_sub_all = np.zeros((0, 0), dtype=np.float32)

    slugs_arr = np.array(slug_list, dtype=object)
    splits_arr = np.array(split_list, dtype=object)
    weights_arr = np.array(weight_list, dtype=np.float32)
    clips_arr = np.array(clip_id_list, dtype=object)
    is_nc_arr = np.array(is_nc_list, dtype=bool)

    np.savez_compressed(
        out_dir / "embeddings_audio_perch.npz",
        embeddings=X_all,
        slugs=slugs_arr,
        splits=splits_arr,
        weights=weights_arr,
        clip_ids=clips_arr,
        is_nc=is_nc_arr,
    )

    # Ensure '__ruido_otros__' always has enough negative windows for the frog/insect probe:
    # supplement with synthetic ambient/pink-noise windows and non-probe open bird clips if < 8 negatives exist.
    neg_count = int(np.sum((splits_arr == "train") & (slugs_arr == "__ruido_otros__") & (~is_nc_arr)))
    if neg_count < 8:
        rng = np.random.default_rng(777)
        extra_embs: list[np.ndarray] = []
        extra_logits: list[np.ndarray] = []
        extra_sub_logits: list[np.ndarray] = []
        extra_slugs: list[str] = []
        extra_splits: list[str] = []
        extra_weights: list[float] = []
        extra_clips: list[str] = []
        extra_nc: list[bool] = []
        for si in range(8):
            raw_noise = rng.standard_normal(160000).astype(np.float32)
            kernel = np.ones(16, dtype=np.float32) / 16.0
            ambient = np.convolve(raw_noise, kernel, mode="same").astype(np.float32)
            win = preprocess_for_perch(ambient, orig_sr=32000)[0]
            e, l = sess_full.run(["embedding", "label"], {"inputs": win[np.newaxis, :]})
            e_norm = (e[0] / (np.linalg.norm(e[0]) + 1e-12)).astype(np.float32)
            extra_embs.append(e_norm)
            extra_logits.append(l[0].astype(np.float32))
            if has_sub and sess_headless is not None and sub_head is not None:
                h_sp = sess_headless.run(["spatial_embedding"], {"inputs": win[np.newaxis, :]})[0]
                s_l = compute_protopnet_logits(
                    h_sp,
                    sub_head["prototypes"],
                    sub_head["proto_weights"],
                    sub_head["bias"],
                    sub_head["l2_norm_eps"],
                )[0]
                extra_sub_logits.append(s_l.astype(np.float32))
            extra_slugs.append("__ruido_otros__")
            extra_splits.append("train" if si < 6 else "val")
            extra_weights.append(1.0)
            extra_clips.append(f"synth_noise_{si}")
            extra_nc.append(False)

        bird_slugs = {r["slug"] for r in checklist_rows if r["taxon_group"] == "birds"}
        bird_train_idxs = [
            i for i in range(len(slugs_arr))
            if splits_arr[i] == "train" and slugs_arr[i] in bird_slugs and not is_nc_arr[i]
        ][:24]
        for bi in bird_train_idxs:
            extra_embs.append(X_all[bi])
            extra_logits.append(L_all[bi])
            if has_sub and L_sub_all.shape[0] > bi:
                extra_sub_logits.append(L_sub_all[bi])
            extra_slugs.append("__ruido_otros__")
            extra_splits.append("train")
            extra_weights.append(0.5)
            extra_clips.append(f"neg_bird_{bi}")
            extra_nc.append(False)

        X_all = np.concatenate([X_all, np.stack(extra_embs, axis=0)], axis=0) if X_all.shape[0] > 0 else np.stack(extra_embs, axis=0)
        L_all = np.concatenate([L_all, np.stack(extra_logits, axis=0)], axis=0) if L_all.shape[0] > 0 else np.stack(extra_logits, axis=0)
        if has_sub and extra_sub_logits:
            L_sub_all = (
                np.concatenate([L_sub_all, np.stack(extra_sub_logits, axis=0)], axis=0)
                if L_sub_all.shape[0] > 0
                else np.stack(extra_sub_logits, axis=0)
            )
        slugs_arr = np.concatenate([slugs_arr, np.array(extra_slugs, dtype=object)])
        splits_arr = np.concatenate([splits_arr, np.array(extra_splits, dtype=object)])
        weights_arr = np.concatenate([weights_arr, np.array(extra_weights, dtype=np.float32)])
        clips_arr = np.concatenate([clips_arr, np.array(extra_clips, dtype=object)])
        is_nc_arr = np.concatenate([is_nc_arr, np.array(extra_nc, dtype=bool)])

    def _fit_and_write_probe(
        include_nc: bool,
        bin_name: str,
        json_name: str,
        license_label: str,
    ) -> tuple[list[str], dict[str, int], np.ndarray, np.ndarray, float, Path]:
        allowed_mask = np.ones(len(slugs_arr), dtype=bool) if include_nc else (~is_nc_arr)
        cand_slugs = [
            r["slug"]
            for r in checklist_rows
            if r["taxon_group"] in ("birds", "frogs", "insects")
            and int(np.sum(allowed_mask & (splits_arr == "train") & (slugs_arr == r["slug"]))) >= 3
        ]
        classes = cand_slugs + ["__ruido_otros__"]
        c_to_idx = {c: i for i, c in enumerate(classes)}

        tr_mask = allowed_mask & (splits_arr == "train") & np.isin(slugs_arr, classes)
        va_mask = allowed_mask & (splits_arr == "val") & np.isin(slugs_arr, classes)
        y_tr_local = np.array([c_to_idx[s] for s in slugs_arr[tr_mask]], dtype=np.int64)

        if int(np.sum(tr_mask)) >= len(classes) and len(classes) >= 2 and len(np.unique(y_tr_local)) >= 2:
            clf = LogisticRegression(C=3.0, max_iter=1000, solver="lbfgs", class_weight="balanced")
            clf.fit(X_all[tr_mask], y_tr_local, sample_weight=weights_arr[tr_mask])

            W_mat = np.zeros((len(classes), 1536), dtype=np.float32)
            b_vec = np.full((len(classes),), -4.0, dtype=np.float32)
            if len(clf.classes_) == 2 and clf.coef_.shape[0] == 1:
                c0, c1 = int(clf.classes_[0]), int(clf.classes_[1])
                w0 = clf.coef_[0].astype(np.float32)
                b0 = float(clf.intercept_[0])
                W_mat[c0] = -0.5 * w0
                b_vec[c0] = -0.5 * b0
                W_mat[c1] = 0.5 * w0
                b_vec[c1] = 0.5 * b0
            else:
                for ci, cls_id in enumerate(clf.classes_):
                    W_mat[int(cls_id)] = clf.coef_[ci].astype(np.float32)
                    b_vec[int(cls_id)] = float(clf.intercept_[ci])

            if int(np.sum(va_mask)) >= 4:
                y_va_local = np.array([c_to_idx[s] for s in slugs_arr[va_mask]], dtype=np.int64)
                temp_val = fit_temperature_audio(X_all[va_mask] @ W_mat.T + b_vec, y_va_local)
            else:
                temp_val = 1.0
        else:
            W_mat = np.zeros((len(classes), 1536), dtype=np.float32)
            b_vec = np.zeros((len(classes),), dtype=np.float32)
            temp_val = 1.0

        p_bin = out_dir / bin_name
        p_json = out_dir / json_name
        with p_bin.open("wb") as f:
            f.write(b"OCAP")
            f.write(struct.pack("<HHHf", 1, len(classes), 1536, float(temp_val)))
            f.write(W_mat.astype(np.float16).tobytes(order="C"))
            f.write(b_vec.astype(np.float32).tobytes(order="C"))

        p_json.write_text(
            json.dumps(
                {
                    "schema_version": 1,
                    "license": license_label,
                    "includes_nc": include_nc,
                    "num_classes": len(classes),
                    "dim": 1536,
                    "temperature": round(float(temp_val), 5),
                    "class_slugs": classes,
                },
                indent=2,
            )
            + "\n",
            encoding="utf-8",
        )
        return classes, c_to_idx, W_mat, b_vec, temp_val, p_bin

    # 1) Open-licensed probes (CC0 / CC-BY / CC-BY-SA only -> Apache-2.0)
    probe_classes, p_to_idx, W_p, b_p, temp_p, probe_bin = _fit_and_write_probe(
        include_nc=False,
        bin_name="audio_probes.bin",
        json_name="audio_probes.json",
        license_label="Apache-2.0",
    )

    # 2) Separate Non-Commercial probes (CC-BY-NC / CC-BY-NC-SA + open -> CC-BY-NC-SA)
    has_nc_data = bool(np.any(is_nc_arr & (splits_arr == "train")))
    if has_nc_data:
        nc_probe_classes, nc_to_idx, W_nc, b_nc, temp_nc, probe_nc_bin = _fit_and_write_probe(
            include_nc=True,
            bin_name="audio_probes_nc.bin",
            json_name="audio_probes_nc.json",
            license_label="CC-BY-NC-SA",
        )
    else:
        nc_probe_classes, nc_to_idx, W_nc, b_nc, temp_nc, probe_nc_bin = (
            probe_classes,
            p_to_idx,
            W_p,
            b_p,
            temp_p,
            None,
        )

    # Evaluate clip-level max-aggregated accuracy on eval split for PRO (14,795 softmax) and BASIC (Colombia ProtoPNet subset)
    perch_meta = json.loads(Path("app/src/main/assets/perch_map_meta.json").read_text(encoding="utf-8"))
    chk_entries = perch_meta["entries"]
    chk_slugs = [e["slug"] for e in chk_entries]
    slug_to_group = {r["slug"]: r["taxon_group"] for r in checklist_rows}

    eval_mask = splits_arr == "eval"
    eval_idxs = np.where(eval_mask)[0]
    if eval_idxs.size == 0:
        eval_idxs = np.where(splits_arr == "val")[0]

    colombia_mask_indices = (
        np.asarray(sub_head["original_perch_indices"], dtype=np.int64)
        if has_sub and sub_head is not None
        else None
    )

    def _eval_tier(use_subset: bool, apply_geomask: bool = True) -> dict[str, Any]:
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
                if use_subset and has_sub and L_sub_all.shape[0] > r_idx:
                    sub_probs = softmax(L_sub_all[r_idx])
                    for ti, ent in enumerate(chk_entries):
                        s = sum(float(sub_probs[orig_to_sub_pos[pi]]) for pi in ent["perch_indices"] if pi in orig_to_sub_pos)
                        win_scores[wi, ti] = s
                else:
                    logits = L_all[r_idx]
                    if apply_geomask and colombia_mask_indices is not None and colombia_mask_indices.size > 0:
                        masked_logits = np.full_like(logits, -1e9)
                        masked_logits[colombia_mask_indices] = logits[colombia_mask_indices]
                        full_probs = softmax(masked_logits)
                    else:
                        full_probs = softmax(logits)
                    for ti, ent in enumerate(chk_entries):
                        win_scores[wi, ti] = sum(float(full_probs[pi]) for pi in ent["perch_indices"])

                # Blend/override with local probe for probe-covered taxa
                if len(probe_classes) > 1:
                    p_probs = softmax((X_all[r_idx] @ W_p.T + b_p) / max(temp_p, 1e-4))
                    for ti, c_slug in enumerate(chk_slugs):
                        if c_slug in p_to_idx:
                            win_scores[wi, ti] = max(win_scores[wi, ti], float(p_probs[p_to_idx[c_slug]]))
                if probe_nc_bin is not None and len(nc_probe_classes) > 1:
                    nc_probs = softmax((X_all[r_idx] @ W_nc.T + b_nc) / max(temp_nc, 1e-4))
                    for ti, c_slug in enumerate(chk_slugs):
                        if c_slug in nc_to_idx:
                            win_scores[wi, ti] = max(win_scores[wi, ti], float(nc_probs[nc_to_idx[c_slug]]))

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

    apply_pro_geomask = not allow_global_vagrants
    return {
        "probe_classes": probe_classes,
        "probe_bin_bytes": probe_bin.stat().st_size,
        "probe_bin_sha256": sha256_file(probe_bin),
        "nc_probe_classes": nc_probe_classes if probe_nc_bin is not None else [],
        "nc_probe_bin_bytes": probe_nc_bin.stat().st_size if probe_nc_bin is not None else 0,
        "nc_probe_bin_sha256": sha256_file(probe_nc_bin) if probe_nc_bin is not None else "",
        "pro_allow_global_vagrants": bool(allow_global_vagrants),
        "pro_geomask_applied": bool(apply_pro_geomask and colombia_mask_indices is not None),
        "basic_audio_eval": _eval_tier(use_subset=True),
        "pro_audio_eval": _eval_tier(use_subset=False, apply_geomask=apply_pro_geomask),
        "pro_audio_eval_global_unmasked": _eval_tier(use_subset=False, apply_geomask=False),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--audio-manifest",
        type=Path,
        default=EVAL_DIR / "manifests" / "audio_dataset_manifest.csv",
    )
    parser.add_argument("--out-dir", type=Path, default=Path("build_artifacts/audio"))
    parser.add_argument(
        "--allow-global-vagrants",
        action="store_true",
        default=False,
        help="Disable Colombia geographic mask on PRO 14,795 logits before softmax (off by default).",
    )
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

    # 4. Headless extraction (embedding + spatial_embedding) & strict ProtoPNet subset head verification (§12.3)
    headless_raw_path = args.out_dir / "perch_v2_headless.onnx"
    _head_ok, headless_info, subset_info = extract_headless_and_verify_protopnet_head(
        full_onnx_path=pro_onnx_dest,
        headless_onnx_path=headless_raw_path,
        test_windows=test_windows,
        perch_labels=perch_labels,
        perch_ebird2021=perch_ebird2021,
        checklist_rows=checklist_rows,
        out_bin=args.out_dir / "perch_colombia_head.bin",
        out_meta=args.out_dir / "perch_colombia_head.json",
    )

    # 5. Train local audio probes (frogs, insects, ruido/otros) & evaluate BASIC vs PRO
    probe_report = train_local_audio_probes(
        headless_onnx_path=Path(headless_info["headless_path"]),
        full_onnx_path=pro_onnx_dest,
        audio_manifest_csv=args.audio_manifest,
        checklist_rows=checklist_rows,
        out_dir=args.out_dir,
        allow_global_vagrants=args.allow_global_vagrants,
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
