#!/usr/bin/env python3
"""Export & quantize BioCAP (BASIC) and BioCLIP 2 (PRO) visual towers, compute zero-shot/distractor
text embeddings, auto-tag plant organs, and cache image embeddings (including DINOv2-S baseline).
"""

from __future__ import annotations

import argparse
import csv
import json
import struct
import urllib.parse
from pathlib import Path
from typing import Any

import numpy as np
import onnx
import onnxruntime as ort
import open_clip
import torch
import torch.nn as nn
import torch.nn.functional as F
from huggingface_hub import snapshot_download
from onnxruntime.quantization import QuantType, quantize_dynamic
from PIL import Image
from transformers import AutoImageProcessor, AutoModel

from oculi_common import (
    BIOCAP_REPO,
    BIOCAP_REV,
    BIOCLIP2_REPO,
    BIOCLIP2_REV,
    CACHE_DIR,
    DINOV2_REPO,
    DINOV2_REV,
    EVAL_DIR,
    GENERIC_DISTRACTOR_PROMPTS,
    http_get_json,
    load_checklist,
    normalize_sci_name,
    sha256_file,
)

PLANT_ORGAN_PROMPTS = {
    "leaf": "a close-up botanical photo of plant leaves and foliage",
    "flower": "a close-up botanical photo of blooming flowers or inflorescence",
    "fruit": "a close-up botanical photo of fruits, pods, or seeds on a tree",
    "bark": "a close-up photo of tree trunk bark and woody stem texture",
    "whole_plant": "a wide photo of a whole tree crown and growth habit",
}


class OpenClipVisualExportWrapper(nn.Module):
    """Wraps an OpenCLIP visual encoder for deterministic ONNX export."""

    def __init__(self, visual: nn.Module, include_pre_proj: bool = False) -> None:
        super().__init__()
        self.visual = visual
        self.include_pre_proj = include_pre_proj

    def forward(self, image: torch.Tensor) -> torch.Tensor | tuple[torch.Tensor, torch.Tensor]:
        if self.include_pre_proj and hasattr(self.visual, "proj") and self.visual.proj is not None:
            # Extract ViT pooled token after ln_post before linear visual.proj
            v = self.visual
            x = v.conv1(image)
            x = x.reshape(x.shape[0], x.shape[1], -1).permute(0, 2, 1)
            cls_tok = v.class_embedding.to(x.dtype) + torch.zeros(
                x.shape[0], 1, x.shape[-1], dtype=x.dtype, device=x.device
            )
            x = torch.cat([cls_tok, x], dim=1)
            x = x + v.positional_embedding.to(x.dtype)
            x = v.ln_pre(x)
            x = v.transformer(x)
            if hasattr(v, "attn_pool") and v.attn_pool is not None:
                x = v.attn_pool(x)
                pre = v.ln_post(x)
            else:
                pre = v.ln_post(x[:, 0, :])
            proj = pre @ v.proj
            return F.normalize(proj, dim=-1), F.normalize(pre, dim=-1)

        emb = self.visual(image)
        if isinstance(emb, tuple):
            emb = emb[0]
        return F.normalize(emb, dim=-1)


def fetch_lineage_and_distractors(
    checklist_rows: list[dict[str, str]],
    target_distractors: int = 1000,
) -> tuple[list[dict[str, str]], list[dict[str, str]]]:
    """Build official BioCLIP full-taxonomy prompts for checklist taxa and ~1,000 distractors."""
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cache_file = CACHE_DIR / "bioclip_prompts_cache.json"
    if cache_file.exists():
        cached = json.loads(cache_file.read_text(encoding="utf-8"))
        if len(cached.get("checklist", [])) == len(checklist_rows):
            return cached["checklist"], cached["distractors"]

    checklist_sci = {normalize_sci_name(r["scientific_name"]) for r in checklist_rows}
    checklist_prompts: list[dict[str, str]] = []
    family_keys: dict[int, dict[str, str]] = {}

    for r in checklist_rows:
        gbif_key = r["gbif_key"].strip()
        sp = http_get_json(f"https://api.gbif.org/v1/species/{gbif_key}", min_delay_s=0.05)
        kingdom = sp.get("kingdom", "Animalia")
        phylum = sp.get("phylum", "")
        cls_name = sp.get("class", "")
        order = sp.get("order", "")
        family = sp.get("family", "")
        sci = normalize_sci_name(r["scientific_name"])
        en = r["common_name_en"].strip()
        lineage = " ".join(x for x in [kingdom, phylum, cls_name, order, family, sci] if x)
        prompt = f"a photo of {lineage} ({en})" if en else f"a photo of {lineage}"
        checklist_prompts.append(
            {
                "id": r["slug"],
                "kind": "checklist",
                "taxon_group": r["taxon_group"],
                "scientific_name": sci,
                "prompt": prompt,
            }
        )
        fam_key = sp.get("familyKey")
        if fam_key:
            family_keys[int(fam_key)] = {
                "kingdom": kingdom,
                "phylum": phylum,
                "class": cls_name,
                "order": order,
                "family": family,
            }

    distractors: list[dict[str, str]] = []
    for idx, gp in enumerate(GENERIC_DISTRACTOR_PROMPTS):
        distractors.append(
            {
                "id": f"generic:{idx}",
                "kind": "generic_distractor",
                "taxon_group": "non_target",
                "scientific_name": gp,
                "prompt": gp,
            }
        )

    # Pull Colombian confuser species from the exact same families via GBIF occurrence facets
    seen_dist_sci: set[str] = set(checklist_sci)
    per_family_quota = max(15, (target_distractors - len(distractors)) // max(1, len(family_keys)) + 8)

    for fam_key, lin in sorted(family_keys.items()):
        if len(distractors) >= target_distractors:
            break
        q = urllib.parse.urlencode(
            {
                "taxonKey": fam_key,
                "country": "CO",
                "facet": "speciesKey",
                "facetLimit": str(per_family_quota * 2),
                "limit": "0",
            }
        )
        facets = http_get_json(
            f"https://api.gbif.org/v1/occurrence/search?{q}", min_delay_s=0.08
        ).get("facets", [])
        counts = facets[0].get("counts", []) if facets else []
        added = 0
        for item in counts:
            if len(distractors) >= target_distractors or added >= per_family_quota:
                break
            sp_key = item.get("name")
            if not sp_key:
                continue
            sp_info = http_get_json(f"https://api.gbif.org/v1/species/{sp_key}", min_delay_s=0.03)
            sci = normalize_sci_name(sp_info.get("canonicalName") or sp_info.get("scientificName") or "")
            genus = sci.split(" ")[0] if sci else ""
            if not sci or " " not in sci or sci in seen_dist_sci or genus in seen_dist_sci:
                continue
            seen_dist_sci.add(sci)
            vern = sp_info.get("vernacularName", "").strip()
            lineage = " ".join(
                x
                for x in [
                    lin["kingdom"],
                    lin["phylum"],
                    lin["class"],
                    lin["order"],
                    lin["family"],
                    sci,
                ]
                if x
            )
            prompt = f"a photo of {lineage} ({vern})" if vern else f"a photo of {lineage}"
            distractors.append(
                {
                    "id": f"colombia_confuser:{sp_key}",
                    "kind": "colombia_distractor",
                    "taxon_group": lin["family"],
                    "scientific_name": sci,
                    "prompt": prompt,
                }
            )
            added += 1

    # Top up from broader Colombian classes if under target_distractors
    if len(distractors) < target_distractors:
        for class_key, lin_cls in [(212, "Animalia Chordata Aves"), (131, "Animalia Chordata Amphibia"), (216, "Animalia Arthropoda Insecta"), (220, "Plantae Tracheophyta Magnoliopsida")]:
            if len(distractors) >= target_distractors:
                break
            q = urllib.parse.urlencode(
                {
                    "taxonKey": class_key,
                    "country": "CO",
                    "facet": "speciesKey",
                    "facetLimit": "300",
                    "limit": "0",
                }
            )
            facets = http_get_json(
                f"https://api.gbif.org/v1/occurrence/search?{q}", min_delay_s=0.08
            ).get("facets", [])
            counts = facets[0].get("counts", []) if facets else []
            for item in counts:
                if len(distractors) >= target_distractors:
                    break
                sp_key = item.get("name")
                sp_info = http_get_json(f"https://api.gbif.org/v1/species/{sp_key}", min_delay_s=0.02)
                sci = normalize_sci_name(sp_info.get("canonicalName") or "")
                genus = sci.split(" ")[0] if sci else ""
                if not sci or " " not in sci or sci in seen_dist_sci or genus in seen_dist_sci:
                    continue
                seen_dist_sci.add(sci)
                order = sp_info.get("order", "")
                family = sp_info.get("family", "")
                prompt = f"a photo of {lin_cls} {order} {family} {sci}".replace("  ", " ")
                distractors.append(
                    {
                        "id": f"colombia_broad:{sp_key}",
                        "kind": "colombia_distractor",
                        "taxon_group": family or lin_cls,
                        "scientific_name": sci,
                        "prompt": prompt,
                    }
                )

    payload = {"checklist": checklist_prompts, "distractors": distractors}
    cache_file.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return checklist_prompts, distractors


def write_fp16_embeddings_bin(embeddings: np.ndarray, out_bin: Path) -> None:
    """Binary format:
    - 4B magic: b'OCTE'
    - uint16 version: 1
    - uint32 num_entries
    - uint16 dim
    - float16[num_entries, dim] L2-normalized vectors
    """
    arr = np.asarray(embeddings, dtype=np.float16)
    n, d = arr.shape
    header = b"OCTE" + struct.pack("<HIH", 1, n, d)
    out_bin.parent.mkdir(parents=True, exist_ok=True)
    with out_bin.open("wb") as f:
        f.write(header)
        f.write(arr.tobytes(order="C"))


def convert_onnx_to_fp16_weights(fp32_path: Path, fp16_path: Path) -> None:
    """Convert ONNX float32 initializers > 1024 elements to float16 with Cast nodes (inputs/outputs stay fp32)."""
    model = onnx.load(str(fp32_path))
    new_inits = []
    cast_nodes = []
    for init in model.graph.initializer:
        if init.data_type == onnx.TensorProto.FLOAT:
            arr = onnx.numpy_helper.to_array(init)
            if arr.size >= 1024:
                fp16_name = init.name + "_fp16_init"
                new_inits.append(onnx.numpy_helper.from_array(arr.astype(np.float16), name=fp16_name))
                cast_nodes.append(
                    onnx.helper.make_node(
                        "Cast",
                        inputs=[fp16_name],
                        outputs=[init.name],
                        to=onnx.TensorProto.FLOAT,
                        name=f"Cast_{init.name}",
                    )
                )
            else:
                new_inits.append(init)
        else:
            new_inits.append(init)

    del model.graph.initializer[:]
    model.graph.initializer.extend(new_inits)
    for idx, cnode in enumerate(cast_nodes):
        model.graph.node.insert(idx, cnode)
    onnx.save_model(model, str(fp16_path), save_as_external_data=False)


def load_manifest_images(manifest_csv: Path, max_eval_parity: int = 120) -> list[dict[str, str]]:
    if not manifest_csv.exists():
        return []
    with manifest_csv.open("r", encoding="utf-8", newline="") as f:
        rows = [r for r in csv.DictReader(f) if Path(r["local_path"]).exists()]
    return rows


def export_openclip_tier(
    tier: str,
    repo_id: str,
    revision: str,
    include_pre_proj: bool,
    checklist_prompts: list[dict[str, str]],
    distractor_prompts: list[dict[str, str]],
    manifest_rows: list[dict[str, str]],
    out_dir: Path,
) -> dict[str, Any]:
    print(f"=== Exporting {tier.upper()} vision model ({repo_id} @ {revision}) ===")
    local_dir = snapshot_download(repo_id=repo_id, revision=revision)
    model, _, preprocess_val = open_clip.create_model_and_transforms(f"local-dir:{local_dir}")
    tokenizer = open_clip.get_tokenizer(f"local-dir:{local_dir}")
    model.eval()

    tier_dir = out_dir / tier
    tier_dir.mkdir(parents=True, exist_ok=True)

    # 1. Encode zero-shot text prompts (checklist + ~1,000 distractors)
    all_entries = checklist_prompts + distractor_prompts
    all_texts = [e["prompt"] for e in all_entries]
    text_vecs: list[np.ndarray] = []
    with torch.no_grad():
        for start in range(0, len(all_texts), 128):
            toks = tokenizer(all_texts[start : start + 128])
            feats = model.encode_text(toks)
            feats = F.normalize(feats.float(), dim=-1)
            text_vecs.append(feats.cpu().numpy())
    text_matrix = np.concatenate(text_vecs, axis=0).astype(np.float32)

    text_bin_path = tier_dir / f"text_embeddings_{tier}_fp16.bin"
    text_json_path = tier_dir / f"text_labels_{tier}.json"
    write_fp16_embeddings_bin(text_matrix, text_bin_path)
    labels_payload = {
        "tier": tier,
        "backbone_repo": repo_id,
        "backbone_revision": revision,
        "dim": int(text_matrix.shape[1]),
        "checklist_count": len(checklist_prompts),
        "distractor_count": len(distractor_prompts),
        "entries": [
            {
                "id": e["id"],
                "kind": e["kind"],
                "scientific_name": e["scientific_name"],
            }
            for e in all_entries
        ],
    }
    text_json_path.write_text(json.dumps(labels_payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    total_text_bytes = text_bin_path.stat().st_size + text_json_path.stat().st_size
    if total_text_bytes >= 2 * 1024 * 1024:
        raise RuntimeError(f"{tier} text embeddings + labels exceeded 2 MB limit: {total_text_bytes} bytes")

    # Encode plant organ zero-shot prompts (on BioCAP or BioCLIP 2)
    organ_names = list(PLANT_ORGAN_PROMPTS.keys())
    with torch.no_grad():
        organ_toks = tokenizer([PLANT_ORGAN_PROMPTS[k] for k in organ_names])
        organ_mat = F.normalize(model.encode_text(organ_toks).float(), dim=-1).cpu().numpy()

    # 2. Export visual tower to ONNX FP32
    wrapper = OpenClipVisualExportWrapper(model.visual, include_pre_proj=include_pre_proj).eval()
    dummy = torch.randn(1, 3, 224, 224, dtype=torch.float32)
    fp32_onnx = tier_dir / f"vision_{tier}_fp32.onnx"
    output_names = ["embedding", "pre_proj"] if include_pre_proj else ["embedding"]
    dynamic_axes = {"image": {0: "batch"}, "embedding": {0: "batch"}}
    if include_pre_proj:
        dynamic_axes["pre_proj"] = {0: "batch"}

    torch.onnx.export(
        wrapper,
        (dummy,),
        str(fp32_onnx),
        input_names=["image"],
        output_names=output_names,
        dynamic_axes=dynamic_axes,
        opset_version=17,
        do_constant_folding=True,
        dynamo=False,
    )
    # Consolidate any external data into single .onnx file
    m_onnx = onnx.load(str(fp32_onnx))
    onnx.save_model(m_onnx, str(fp32_onnx), save_as_external_data=False)

    # 3. Quantize dynamic weight-only per-channel INT8 (MatMul/Gemm with constant weights ONLY;
    #    MatMulConstBOnly=True prevents quantizing ViT attention Q@K^T and Attn@V MatMuls!)
    from onnxruntime.quantization.shape_inference import quant_pre_process

    pre_onnx = tier_dir / f"vision_{tier}_pre.onnx"
    quant_pre_process(str(fp32_onnx), str(pre_onnx), skip_symbolic_shape=True)

    int8_onnx = tier_dir / f"vision_{tier}_int8.onnx"
    quantize_dynamic(
        model_input=str(pre_onnx),
        model_output=str(int8_onnx),
        op_types_to_quantize=["MatMul", "Gemm"],
        per_channel=True,
        reduce_range=True,
        weight_type=QuantType.QInt8,
        extra_options={
            "MatMulConstBOnly": True,
            "WeightSymmetric": True,
        },
    )
    pre_onnx.unlink(missing_ok=True)

    fp16_onnx = tier_dir / f"vision_{tier}_fp16.onnx"
    convert_onnx_to_fp16_weights(fp32_onnx, fp16_onnx)

    variants_to_eval: list[tuple[str, Path]] = [
        ("fp32", fp32_onnx),
        ("fp16", fp16_onnx),
        ("int8", int8_onnx),
    ]

    # 4. Extract dataset embeddings using PyTorch FP32 + auto-tag plant organs
    checklist_tree_slugs = {
        c["id"] for c in checklist_prompts if c["taxon_group"] == "trees"
    }
    img_tensors: list[np.ndarray] = []
    valid_rows: list[dict[str, str]] = []
    for r in manifest_rows:
        try:
            with Image.open(r["local_path"]) as im:
                t = preprocess_val(im.convert("RGB")).numpy()
            img_tensors.append(t)
            valid_rows.append(r)
        except Exception:
            continue

    # Synthesize deterministic fallback calibration/parity tensors if dataset is tiny
    if not img_tensors:
        rng = np.random.default_rng(42)
        img_tensors = [rng.standard_normal((3, 224, 224)).astype(np.float32) for _ in range(16)]

    proj_list: list[np.ndarray] = []
    pre_list: list[np.ndarray] = []
    organ_tags: list[str] = []
    organ_spotcheck: list[dict[str, Any]] = []

    with torch.no_grad():
        for start in range(0, len(img_tensors), 32):
            batch_np = np.stack(img_tensors[start : start + 32], axis=0)
            bt = torch.from_numpy(batch_np)
            out = wrapper(bt)
            if isinstance(out, tuple):
                emb_b, pre_b = out[0].cpu().numpy(), out[1].cpu().numpy()
                pre_list.append(pre_b)
            else:
                emb_b = out.cpu().numpy()
            proj_list.append(emb_b)

            if valid_rows:
                organ_scores = emb_b @ organ_mat.T
                for bi in range(emb_b.shape[0]):
                    row_meta = valid_rows[start + bi]
                    best_org_idx = int(np.argmax(organ_scores[bi]))
                    org_name = organ_names[best_org_idx]
                    organ_tags.append(org_name if row_meta["taxon_slug"] in checklist_tree_slugs else "")
                    if row_meta["taxon_slug"] in checklist_tree_slugs and len(organ_spotcheck) < 25:
                        organ_spotcheck.append(
                            {
                                "taxon_slug": row_meta["taxon_slug"],
                                "record_id": row_meta["record_id"],
                                "url": row_meta["url"],
                                "predicted_organ": org_name,
                                "organ_cosine": round(float(organ_scores[bi, best_org_idx]), 4),
                            }
                        )

    proj_all = np.concatenate(proj_list, axis=0).astype(np.float32)
    pre_all = np.concatenate(pre_list, axis=0).astype(np.float32) if pre_list else proj_all

    # Cache extracted embeddings for fast head training / retraining
    emb_npz = tier_dir / f"embeddings_{tier}.npz"
    np.savez_compressed(
        emb_npz,
        proj=proj_all,
        pre_proj=pre_all,
        slugs=np.array([r["taxon_slug"] for r in valid_rows], dtype=object),
        splits=np.array([r["split"] for r in valid_rows], dtype=object),
        weights=np.array([float(r["sample_weight"]) for r in valid_rows], dtype=np.float32),
        record_ids=np.array([r["record_id"] for r in valid_rows], dtype=object),
        organs=np.array(organ_tags, dtype=object),
    )

    if tier == "basic" and organ_spotcheck:
        (out_dir / "plant_organ_spotcheck.json").write_text(
            json.dumps(organ_spotcheck, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )

    # 5. Parity evaluation across ONNX variants on eval subset (up to 96 images)
    eval_indices = [i for i, r in enumerate(valid_rows) if r["split"] == "eval"][:96]
    if not eval_indices:
        eval_indices = list(range(min(32, len(img_tensors))))

    parity_batch = np.stack([img_tensors[i] for i in eval_indices], axis=0)
    ref_emb = proj_all[eval_indices]
    ref_top1 = np.argmax(ref_emb @ text_matrix.T, axis=-1)

    variant_reports: list[dict[str, Any]] = []
    for vname, vpath in variants_to_eval:
        sess_opts = ort.SessionOptions()
        sess_opts.enable_cpu_mem_arena = False
        sess = ort.InferenceSession(str(vpath), sess_options=sess_opts, providers=["CPUExecutionProvider"])
        ort_outs = []
        for i in range(parity_batch.shape[0]):
            o = sess.run(["embedding"], {"image": parity_batch[i : i + 1]})[0]
            ort_outs.append(o[0])
        ort_emb = np.stack(ort_outs, axis=0)
        cosines = np.sum(ref_emb * ort_emb, axis=-1)
        min_cos = float(np.min(cosines))
        mean_cos = float(np.mean(cosines))
        ort_top1 = np.argmax(ort_emb @ text_matrix.T, axis=-1)
        top1_agreement = float(np.mean(ort_top1 == ref_top1))
        size_bytes = vpath.stat().st_size
        variant_reports.append(
            {
                "variant": vname,
                "path": str(vpath),
                "size_bytes": size_bytes,
                "size_mb": round(size_bytes / (1024 * 1024), 2),
                "mean_cosine_vs_fp32": round(mean_cos, 6),
                "min_cosine_vs_fp32": round(min_cos, 6),
                "top1_agreement_vs_fp32": round(top1_agreement, 4),
                "sha256": sha256_file(vpath),
            }
        )

    # Selection rule (§3 & §12.1):
    # Ship the smallest variant with mean_cosine >= 0.98 (and identical top-1 preferred).
    passing_strict = [
        v
        for v in sorted(variant_reports, key=lambda x: x["size_bytes"])
        if v["mean_cosine_vs_fp32"] >= 0.98 and v["top1_agreement_vs_fp32"] == 1.0
    ]
    passing_cos = [
        v
        for v in sorted(variant_reports, key=lambda x: x["size_bytes"])
        if v["mean_cosine_vs_fp32"] >= 0.98 and v["min_cosine_vs_fp32"] >= 0.95
    ]
    if tier == "basic":
        # Prefer INT8 if it meets cosine >= 0.98, else smallest passing (FP16)
        chosen = passing_strict[0] if passing_strict else (passing_cos[0] if passing_cos else None)
        if chosen is None:
            raise RuntimeError(f"BioCAP failed cosine parity across all variants: {variant_reports}")
    else:
        non_fp32 = [v for v in passing_cos if v["variant"] != "fp32"]
        chosen = non_fp32[0] if non_fp32 else (passing_strict[0] if passing_strict else (passing_cos[0] if passing_cos else None))
        if chosen is None:
            raise RuntimeError(f"BioCLIP 2 failed cosine parity across all variants: {variant_reports}")
    print(f"Selected {tier.upper()} vision variant: {chosen['variant']} ({chosen['size_mb']} MB, mean_cos={chosen['mean_cosine_vs_fp32']}, top1_agree={chosen['top1_agreement_vs_fp32']})")

    # Remove non-chosen large ONNX files to save runner disk space
    for v in variant_reports:
        if v["path"] != chosen["path"]:
            Path(v["path"]).unlink(missing_ok=True)

    summary = {
        "tier": tier,
        "repo": repo_id,
        "revision": revision,
        "chosen_variant": chosen,
        "all_variants": variant_reports,
        "text_embeddings_bin": str(text_bin_path),
        "text_embeddings_bytes": text_bin_path.stat().st_size,
        "text_labels_json": str(text_json_path),
        "text_labels_bytes": text_json_path.stat().st_size,
        "embeddings_cache_npz": str(emb_npz),
        "num_embedded_images": len(valid_rows),
    }
    (tier_dir / f"export_summary_{tier}.json").write_text(
        json.dumps(summary, indent=2) + "\n", encoding="utf-8"
    )
    return summary


def run_dinov2_baseline(manifest_rows: list[dict[str, str]], out_dir: Path) -> dict[str, Any]:
    print(f"=== Computing DINOv2 ViT-S/14 baseline embeddings ({DINOV2_REPO} @ {DINOV2_REV}) ===")
    local_dir = snapshot_download(repo_id=DINOV2_REPO, revision=DINOV2_REV)
    proc = AutoImageProcessor.from_pretrained(local_dir)
    model = AutoModel.from_pretrained(local_dir).eval()

    feats_list: list[np.ndarray] = []
    valid_rows: list[dict[str, str]] = []
    batch_imgs: list[Image.Image] = []
    batch_meta: list[dict[str, str]] = []

    def _flush() -> None:
        if not batch_imgs:
            return
        inputs = proc(images=batch_imgs, return_tensors="pt")
        with torch.no_grad():
            out = model(**inputs).last_hidden_state[:, 0, :]
            out = F.normalize(out.float(), dim=-1).cpu().numpy()
        feats_list.append(out)
        valid_rows.extend(batch_meta)
        batch_imgs.clear()
        batch_meta.clear()

    for r in manifest_rows:
        try:
            with Image.open(r["local_path"]) as im:
                batch_imgs.append(im.convert("RGB"))
                batch_meta.append(r)
            if len(batch_imgs) >= 32:
                _flush()
        except Exception:
            continue
    _flush()

    if feats_list:
        arr = np.concatenate(feats_list, axis=0).astype(np.float32)
    else:
        arr = np.zeros((0, 384), dtype=np.float32)

    base_dir = out_dir / "dinov2_baseline"
    base_dir.mkdir(parents=True, exist_ok=True)
    npz_path = base_dir / "embeddings_dinov2_s14.npz"
    np.savez_compressed(
        npz_path,
        proj=arr,
        slugs=np.array([r["taxon_slug"] for r in valid_rows], dtype=object),
        splits=np.array([r["split"] for r in valid_rows], dtype=object),
        weights=np.array([float(r["sample_weight"]) for r in valid_rows], dtype=np.float32),
    )
    return {
        "repo": DINOV2_REPO,
        "revision": DINOV2_REV,
        "embeddings_npz": str(npz_path),
        "num_embedded_images": len(valid_rows),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--photo-manifest",
        type=Path,
        default=EVAL_DIR / "manifests" / "photo_dataset_manifest.csv",
    )
    parser.add_argument("--out-dir", type=Path, default=Path("build_artifacts/vision"))
    parser.add_argument("--skip-pro", action="store_true")
    parser.add_argument("--skip-dinov2", action="store_true")
    args = parser.parse_args()

    checklist_rows = load_checklist()
    checklist_prompts, distractors = fetch_lineage_and_distractors(checklist_rows, target_distractors=1000)
    manifest_rows = load_manifest_images(args.photo_manifest)

    args.out_dir.mkdir(parents=True, exist_ok=True)
    results: dict[str, Any] = {}

    results["basic"] = export_openclip_tier(
        tier="basic",
        repo_id=BIOCAP_REPO,
        revision=BIOCAP_REV,
        include_pre_proj=True,
        checklist_prompts=checklist_prompts,
        distractor_prompts=distractors,
        manifest_rows=manifest_rows,
        out_dir=args.out_dir,
    )

    if not args.skip_pro:
        results["pro"] = export_openclip_tier(
            tier="pro",
            repo_id=BIOCLIP2_REPO,
            revision=BIOCLIP2_REV,
            include_pre_proj=False,
            checklist_prompts=checklist_prompts,
            distractor_prompts=distractors,
            manifest_rows=manifest_rows,
            out_dir=args.out_dir,
        )

    if not args.skip_dinov2:
        results["dinov2_baseline"] = run_dinov2_baseline(manifest_rows, args.out_dir)

    (args.out_dir / "vision_export_manifest.json").write_text(
        json.dumps(results, indent=2) + "\n", encoding="utf-8"
    )
    print(f"Vision export finished -> {args.out_dir / 'vision_export_manifest.json'}")


if __name__ == "__main__":
    main()
