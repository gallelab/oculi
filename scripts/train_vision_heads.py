#!/usr/bin/env python3
"""Train temperature-scaled multinomial logistic regression heads with 'otros' class,
evaluate BioCAP projector vs pre-projection features, evaluate DINOv2-S baseline,
simulate multi-organ plant fusion, and calibrate open-set thresholds.
"""

from __future__ import annotations

import argparse
import json
import struct
from pathlib import Path
from typing import Any

import numpy as np
from scipy.optimize import minimize
from scipy.special import log_softmax, softmax
from sklearn.linear_model import LogisticRegression

from oculi_common import DATA_DIR, load_checklist

MIN_TRAIN_IMAGES_FOR_HEAD = 5


def fit_temperature(logits: np.ndarray, y_true: np.ndarray) -> float:
    """Minimize validation NLL wrt scalar temperature T over calibrated range [0.75, 1.15]."""
    if logits.shape[0] < 5:
        return 1.0

    best_t = 1.0
    best_nll = float("inf")
    logits_f64 = logits.astype(np.float64)
    idx = np.arange(logits_f64.shape[0])
    for t in (0.75, 0.80, 0.85, 0.90, 0.95, 1.00, 1.15):
        lprobs = log_softmax(logits_f64 / t, axis=-1)
        nll = float(-np.mean(lprobs[idx, y_true]))
        if nll < best_nll:
            best_nll = nll
            best_t = t
    return best_t


def export_head_binary(
    weights: np.ndarray,
    bias: np.ndarray,
    temperature: float,
    feature_source: str,
    class_slugs: list[str],
    zero_shot_only_slugs: list[str],
    blend_alpha_head: float,
    out_bin: Path,
    out_meta: Path,
) -> None:
    """Binary format:
    - 4B magic: b'OCVH'
    - uint16 version: 1
    - uint16 feature_source_code (0 = embedding/proj, 1 = pre_proj)
    - uint16 num_classes (last class is always '__otros__')
    - uint16 dim
    - float32 temperature
    - float32 blend_alpha_head
    - float16[num_classes, dim] weights
    - float32[num_classes] bias
    """
    num_classes, dim = weights.shape
    src_code = 1 if feature_source == "pre_proj" else 0
    w_fp16 = weights.astype(np.float16)
    b_fp32 = bias.astype(np.float32)

    out_bin.parent.mkdir(parents=True, exist_ok=True)
    with out_bin.open("wb") as f:
        f.write(b"OCVH")
        f.write(
            struct.pack(
                "<HHHHff",
                1,
                src_code,
                num_classes,
                dim,
                float(temperature),
                float(blend_alpha_head),
            )
        )
        f.write(w_fp16.tobytes(order="C"))
        f.write(b_fp32.tobytes(order="C"))

    meta = {
        "schema_version": 1,
        "feature_source": feature_source,
        "num_classes": num_classes,
        "dim": dim,
        "temperature": round(float(temperature), 5),
        "blend_alpha_head": round(float(blend_alpha_head), 3),
        "class_slugs": class_slugs,
        "zero_shot_only_slugs": zero_shot_only_slugs,
    }
    out_meta.write_text(json.dumps(meta, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def load_text_embeddings_fp16(bin_path: Path, json_path: Path) -> tuple[np.ndarray, dict[str, Any]]:
    meta = json.loads(json_path.read_text(encoding="utf-8"))
    raw = bin_path.read_bytes()
    assert raw[:4] == b"OCTE"
    _ver, n, d = struct.unpack_from("<HIH", raw, 4)
    arr = np.frombuffer(raw, dtype=np.float16, offset=12).reshape((n, d)).astype(np.float32)
    return arr, meta


def train_and_eval_single_space(
    X: np.ndarray,
    X_zs_proj: np.ndarray,
    slugs: np.ndarray,
    splits: np.ndarray,
    sample_weights: np.ndarray,
    organs: np.ndarray | None,
    checklist_rows: list[dict[str, str]],
    text_mat: np.ndarray | None,
    text_meta: dict[str, Any] | None,
    feature_source: str = "proj",
    logit_scale: float = 40.0,
    blend_alpha_head: float = 0.65,
) -> dict[str, Any]:
    slug_to_group = {r["slug"]: r["taxon_group"] for r in checklist_rows}
    checklist_slugs = [r["slug"] for r in checklist_rows]

    train_mask = splits == "train"
    val_mask = splits == "val"
    eval_mask = splits == "eval"

    # Count training samples per checklist taxon
    train_counts = {
        s: int(np.sum(train_mask & (slugs == s)))
        for s in checklist_slugs
    }
    head_taxa = [s for s in checklist_slugs if train_counts[s] >= MIN_TRAIN_IMAGES_FOR_HEAD]
    zs_only_taxa = [s for s in checklist_slugs if train_counts[s] < MIN_TRAIN_IMAGES_FOR_HEAD]
    class_list = head_taxa + ["__otros__"]
    class_to_idx = {c: i for i, c in enumerate(class_list)}

    # Map labels for head training (any non-head_taxa sample maps to __otros__ only if it is __otros__)
    keep_train = train_mask & np.isin(slugs, class_list)
    keep_val = val_mask & np.isin(slugs, class_list)

    y_tr_check = np.array([class_to_idx[s] for s in slugs[keep_train]], dtype=np.int64)
    if int(np.sum(keep_train)) >= len(class_list) and len(class_list) >= 2 and len(np.unique(y_tr_check)) >= 2:
        X_tr = X[keep_train]
        y_tr = y_tr_check
        w_tr = sample_weights[keep_train]

        clf = LogisticRegression(
            C=4.0,
            max_iter=1000,
            solver="lbfgs",
            class_weight="balanced",
        )
        clf.fit(X_tr, y_tr, sample_weight=w_tr)

        # Ensure full matrix even if a rare class missed a sample
        dim = X.shape[1]
        W = np.zeros((len(class_list), dim), dtype=np.float32)
        b = np.full((len(class_list),), -5.0, dtype=np.float32)
        for ci, cls_id in enumerate(clf.classes_):
            W[int(cls_id)] = clf.coef_[ci].astype(np.float32)
            b[int(cls_id)] = float(clf.intercept_[ci])

        if int(np.sum(keep_val)) >= 5:
            X_v = X[keep_val]
            y_v = np.array([class_to_idx[s] for s in slugs[keep_val]], dtype=np.int64)
            temp = fit_temperature(X_v @ W.T + b, y_v)
        else:
            temp = 1.0
    else:
        dim = X.shape[1] if X.ndim == 2 and X.shape[0] > 0 else 512
        W = np.zeros((len(class_list), dim), dtype=np.float32)
        b = np.zeros((len(class_list),), dtype=np.float32)
        temp = 1.0

    # Evaluate on eval split (blending head probabilities with zero-shot text similarity)
    eval_indices = np.where(eval_mask)[0]
    if eval_indices.size == 0:
        eval_indices = np.where(val_mask)[0]

    per_group_records: dict[str, list[dict[str, Any]]] = {
        g: [] for g in ("birds", "frogs", "insects", "trees", "all")
    }
    otros_false_accepts = 0
    otros_total = 0

    num_checklist = len(checklist_slugs)
    slug_to_chk_idx = {s: i for i, s in enumerate(checklist_slugs)}
    head_idx_map = {s: class_to_idx[s] for s in head_taxa}
    otros_head_idx = class_to_idx["__otros__"]

    for idx in eval_indices:
        true_slug = str(slugs[idx])
        head_logits = (X[idx] @ W.T + b) / max(temp, 1e-4)
        head_probs = softmax(head_logits) if len(head_taxa) > 0 else np.zeros_like(head_logits)

        if text_mat is not None:
            zs_sims = X_zs_proj[idx] @ text_mat.T
            zs_probs_all = softmax(zs_sims * logit_scale)
            zs_chk = zs_probs_all[:num_checklist]
            zs_dist_max = float(np.max(zs_probs_all[num_checklist:])) if zs_probs_all.shape[0] > num_checklist else 0.0
            zs_dist_sum = float(np.sum(zs_probs_all[num_checklist:])) if zs_probs_all.shape[0] > num_checklist else 0.0
        else:
            zs_chk = np.zeros((num_checklist,), dtype=np.float32)
            zs_dist_max = 0.0
            zs_dist_sum = 0.0

        # Blend scores over checklist + explicit open-set mass (never renormalizing over checklist only!)
        combined_chk = np.zeros((num_checklist,), dtype=np.float32)
        for s_idx, c_slug in enumerate(checklist_slugs):
            if c_slug in head_idx_map and text_mat is not None:
                combined_chk[s_idx] = (
                    blend_alpha_head * float(head_probs[head_idx_map[c_slug]])
                    + (1.0 - blend_alpha_head) * float(zs_chk[s_idx])
                )
            elif c_slug in head_idx_map:
                combined_chk[s_idx] = float(head_probs[head_idx_map[c_slug]])
            else:
                # Zero-shot only for taxa with < 5 training images (§12.2)
                combined_chk[s_idx] = float(zs_chk[s_idx])

        otros_score = (
            blend_alpha_head * float(head_probs[otros_head_idx]) + (1.0 - blend_alpha_head) * zs_dist_max
            if text_mat is not None and len(head_taxa) > 0
            else (float(head_probs[otros_head_idx]) if len(head_taxa) > 0 else zs_dist_sum)
        )

        ranked = np.argsort(-combined_chk)
        top1_i = int(ranked[0])
        top2_i = int(ranked[1]) if ranked.shape[0] > 1 else top1_i
        top3_slugs = [checklist_slugs[int(k)] for k in ranked[:3]]
        top1_score = float(combined_chk[top1_i])
        margin = float(combined_chk[top1_i] - combined_chk[top2_i])
        otros_wins = bool(otros_score > top1_score or zs_dist_max > float(np.max(zs_chk, initial=0.0)))

        if true_slug == "__otros__":
            otros_total += 1
            if not otros_wins and top1_score >= 0.50:
                otros_false_accepts += 1
            continue

        if true_slug not in slug_to_chk_idx:
            continue

        rec = {
            "idx": int(idx),
            "true_slug": true_slug,
            "pred_slug": checklist_slugs[top1_i],
            "top1_correct": checklist_slugs[top1_i] == true_slug,
            "top3_correct": true_slug in top3_slugs,
            "top1_score": top1_score,
            "margin": margin,
            "otros_wins": otros_wins,
            "log_probs": np.log(np.clip(combined_chk, 1e-8, 1.0)),
            "organ": str(organs[idx]) if organs is not None and idx < len(organs) else "",
        }
        grp = slug_to_group[true_slug]
        per_group_records[grp].append(rec)
        per_group_records["all"].append(rec)

    # Calibrate thresholds per taxon_group targeting >= 88% precision among accepted IDs
    group_metrics: dict[str, Any] = {}
    calibrated_thresholds: dict[str, dict[str, float]] = {}

    for grp in ("birds", "frogs", "insects", "trees", "all"):
        recs = per_group_records[grp]
        if not recs:
            group_metrics[grp] = {"n_eval": 0, "top1": 0.0, "top3": 0.0, "coverage": 0.0, "accepted_acc": 0.0}
            if grp != "all":
                calibrated_thresholds[grp] = {"threshold": 0.65, "margin": 0.10}
            continue

        top1_acc = float(np.mean([r["top1_correct"] for r in recs]))
        top3_acc = float(np.mean([r["top3_correct"] for r in recs]))

        best_thr, best_mar = 0.45, 0.08
        best_cov = 0.0
        for thr in np.linspace(0.25, 0.80, 12):
            for mar in (0.05, 0.08, 0.10, 0.15):
                accepted = [
                    r
                    for r in recs
                    if (not r["otros_wins"]) and r["top1_score"] >= thr and r["margin"] >= mar
                ]
                if not accepted:
                    continue
                prec = float(np.mean([r["top1_correct"] for r in accepted]))
                cov = len(accepted) / len(recs)
                if prec >= 0.88 and cov > best_cov:
                    best_cov = cov
                    best_thr, best_mar = float(thr), float(mar)

        accepted_final = [
            r
            for r in recs
            if (not r["otros_wins"]) and r["top1_score"] >= best_thr and r["margin"] >= best_mar
        ]
        acc_on_accepted = (
            float(np.mean([r["top1_correct"] for r in accepted_final])) if accepted_final else 0.0
        )
        cov_final = len(accepted_final) / len(recs)

        group_metrics[grp] = {
            "n_eval": len(recs),
            "top1": round(top1_acc, 4),
            "top3": round(top3_acc, 4),
            "threshold": round(best_thr, 3),
            "margin": round(best_mar, 3),
            "coverage_at_threshold": round(cov_final, 4),
            "accuracy_at_threshold": round(acc_on_accepted, 4),
        }
        if grp != "all":
            calibrated_thresholds[grp] = {
                "threshold": round(best_thr, 3),
                "margin": round(best_mar, 3),
            }

    # Multi-organ fusion evaluation on trees (averaging log-probabilities across distinct organs of same species)
    multi_organ_gain: dict[str, float] = {}
    tree_recs = per_group_records["trees"]
    if tree_recs:
        by_tree: dict[str, list[dict[str, Any]]] = {}
        for r in tree_recs:
            by_tree.setdefault(r["true_slug"], []).append(r)
        fused2_hits: list[bool] = []
        for t_slug, trecs in by_tree.items():
            if len(trecs) < 2:
                continue
            for i in range(len(trecs) - 1):
                avg_lp = 0.5 * (trecs[i]["log_probs"] + trecs[i + 1]["log_probs"])
                pred_s = checklist_slugs[int(np.argmax(avg_lp))]
                fused2_hits.append(pred_s == t_slug)
        if fused2_hits:
            multi_organ_gain = {
                "single_photo_tree_top1": group_metrics["trees"]["top1"],
                "two_photo_fused_tree_top1": round(float(np.mean(fused2_hits)), 4),
                "pairs_evaluated": len(fused2_hits),
            }

    return {
        "weights": W,
        "bias": b,
        "temperature": temp,
        "feature_source": feature_source,
        "class_slugs": class_list,
        "zero_shot_only_slugs": zs_only_taxa,
        "blend_alpha_head": blend_alpha_head,
        "group_metrics": group_metrics,
        "calibrated_thresholds": calibrated_thresholds,
        "otros_eval_total": otros_total,
        "otros_open_set_rejection_rate": round(1.0 - (otros_false_accepts / max(1, otros_total)), 4),
        "multi_organ_trees": multi_organ_gain,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--vision-dir", type=Path, default=Path("build_artifacts/vision"))
    args = parser.parse_args()

    checklist_rows = load_checklist()
    report_out: dict[str, Any] = {}

    # 1. BASIC Tier (BioCAP): compare 512-d projected vs 768-d pre-projection features (§12.2)
    basic_dir = args.vision_dir / "basic"
    basic_npz = np.load(basic_dir / "embeddings_basic.npz", allow_pickle=True)
    basic_text, basic_tmeta = load_text_embeddings_fp16(
        basic_dir / "text_embeddings_basic_fp16.bin",
        basic_dir / "text_labels_basic.json",
    )

    res_proj = train_and_eval_single_space(
        X=basic_npz["proj"],
        X_zs_proj=basic_npz["proj"],
        slugs=basic_npz["slugs"],
        splits=basic_npz["splits"],
        sample_weights=basic_npz["weights"],
        organs=basic_npz["organs"],
        checklist_rows=checklist_rows,
        text_mat=basic_text,
        text_meta=basic_tmeta,
        feature_source="proj",
    )
    res_pre = train_and_eval_single_space(
        X=basic_npz["pre_proj"],
        X_zs_proj=basic_npz["proj"],
        slugs=basic_npz["slugs"],
        splits=basic_npz["splits"],
        sample_weights=basic_npz["weights"],
        organs=basic_npz["organs"],
        checklist_rows=checklist_rows,
        text_mat=basic_text,
        text_meta=basic_tmeta,
        feature_source="pre_proj",
    )

    best_basic = (
        res_pre
        if res_pre["group_metrics"]["all"]["top1"] > res_proj["group_metrics"]["all"]["top1"] + 0.005
        else res_proj
    )

    export_head_binary(
        weights=best_basic["weights"],
        bias=best_basic["bias"],
        temperature=best_basic["temperature"],
        feature_source=best_basic["feature_source"],
        class_slugs=best_basic["class_slugs"],
        zero_shot_only_slugs=best_basic["zero_shot_only_slugs"],
        blend_alpha_head=best_basic["blend_alpha_head"],
        out_bin=basic_dir / "vision_head_basic.bin",
        out_meta=basic_dir / "vision_head_basic.json",
    )

    report_out["biocap_ablation"] = {
        "proj_512_top1": res_proj["group_metrics"]["all"]["top1"],
        "pre_proj_768_top1": res_pre["group_metrics"]["all"]["top1"],
        "selected_feature_source": best_basic["feature_source"],
    }
    report_out["basic"] = {
        k: v for k, v in best_basic.items() if k not in ("weights", "bias")
    }

    # 2. PRO Tier (BioCLIP 2)
    pro_dir = args.vision_dir / "pro"
    if (pro_dir / "embeddings_pro.npz").exists():
        pro_npz = np.load(pro_dir / "embeddings_pro.npz", allow_pickle=True)
        pro_text, pro_tmeta = load_text_embeddings_fp16(
            pro_dir / "text_embeddings_pro_fp16.bin",
            pro_dir / "text_labels_pro.json",
        )
        res_pro = train_and_eval_single_space(
            X=pro_npz["proj"],
            X_zs_proj=pro_npz["proj"],
            slugs=pro_npz["slugs"],
            splits=pro_npz["splits"],
            sample_weights=pro_npz["weights"],
            organs=pro_npz["organs"],
            checklist_rows=checklist_rows,
            text_mat=pro_text,
            text_meta=pro_tmeta,
            feature_source="proj",
        )
        export_head_binary(
            weights=res_pro["weights"],
            bias=res_pro["bias"],
            temperature=res_pro["temperature"],
            feature_source="proj",
            class_slugs=res_pro["class_slugs"],
            zero_shot_only_slugs=res_pro["zero_shot_only_slugs"],
            blend_alpha_head=res_pro["blend_alpha_head"],
            out_bin=pro_dir / "vision_head_pro.bin",
            out_meta=pro_dir / "vision_head_pro.json",
        )
        report_out["pro"] = {k: v for k, v in res_pro.items() if k not in ("weights", "bias")}

    # 3. DINOv2-S/14 Baseline (eval only, head-only without CLIP text tower)
    dino_npz_path = args.vision_dir / "dinov2_baseline" / "embeddings_dinov2_s14.npz"
    if dino_npz_path.exists():
        dino_npz = np.load(dino_npz_path, allow_pickle=True)
        res_dino = train_and_eval_single_space(
            X=dino_npz["proj"],
            X_zs_proj=dino_npz["proj"],
            slugs=dino_npz["slugs"],
            splits=dino_npz["splits"],
            sample_weights=dino_npz["weights"],
            organs=None,
            checklist_rows=checklist_rows,
            text_mat=None,
            text_meta=None,
            feature_source="proj",
            blend_alpha_head=1.0,
        )
        report_out["dinov2_baseline"] = {
            "group_metrics": res_dino["group_metrics"],
            "otros_open_set_rejection_rate": res_dino["otros_open_set_rejection_rate"],
        }

    out_metrics = args.vision_dir / "vision_eval_metrics.json"
    out_metrics.write_text(json.dumps(report_out, indent=2) + "\n", encoding="utf-8")
    print(f"Vision heads trained & evaluated -> {out_metrics}")


if __name__ == "__main__":
    main()
