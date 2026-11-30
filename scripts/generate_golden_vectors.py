#!/usr/bin/env python3
"""Generate deterministic CC0 golden test image + 48 kHz WAV + expected tensors/embeddings/top-1
for Kotlin JVM unit tests and on-device Diagnostics golden self-tests.
"""

from __future__ import annotations

import argparse
import json
import wave
from pathlib import Path
from typing import Any

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageDraw

from audio_dsp import preprocess_for_perch
from oculi_common import ASSETS_DIR, sha256_file
from train_vision_heads import load_text_embeddings_fp16

CLIP_MEAN = np.array([0.48145466, 0.4578275, 0.40821073], dtype=np.float32).reshape((3, 1, 1))
CLIP_STD = np.array([0.26862954, 0.26130258, 0.27577711], dtype=np.float32).reshape((3, 1, 1))


def create_cc0_golden_image(path: Path) -> None:
    """Create a deterministic 256x256 CC0 botanical/avian geometric color test image."""
    path.parent.mkdir(parents=True, exist_ok=True)
    img = Image.new("RGB", (256, 256), (34, 85, 51))
    draw = ImageDraw.Draw(img)
    # Leaf/canopy + yellow guayacán-like crown + crimson crest shapes
    draw.ellipse([28, 24, 228, 210], fill=(242, 198, 32), outline=(92, 64, 18), width=4)
    draw.polygon([(128, 40), (68, 175), (188, 175)], fill=(46, 139, 87))
    draw.ellipse([104, 88, 152, 136], fill=(204, 42, 36))
    draw.rectangle([118, 175, 138, 244], fill=(101, 67, 33))
    img.save(path, format="PNG", optimize=False)


def preprocess_clip_224(image_path: Path) -> np.ndarray:
    """Exact OpenCLIP 224x224 shortest-edge bicubic resize + center crop + RGB normalization."""
    with Image.open(image_path) as im:
        rgb = im.convert("RGB")
        w, h = rgb.size
        scale = 224.0 / min(w, h)
        new_w, new_h = int(round(w * scale)), int(round(h * scale))
        resized = rgb.resize((new_w, new_h), resample=Image.Resampling.BICUBIC)
        left = (new_w - 224) // 2
        top = (new_h - 224) // 2
        cropped = resized.crop((left, top, left + 224, top + 224))
        arr = np.asarray(cropped, dtype=np.float32) / 255.0
        chw = np.transpose(arr, (2, 0, 1))
        norm = (chw - CLIP_MEAN) / CLIP_STD
        return norm[np.newaxis, :, :, :].astype(np.float32)


def create_cc0_golden_wav_48k(path: Path) -> np.ndarray:
    """Create a deterministic 5.0s 48 kHz mono 16-bit PCM WAV with frequency-modulated bird-like notes."""
    path.parent.mkdir(parents=True, exist_ok=True)
    sr = 48000
    n = sr * 5
    t = np.arange(n, dtype=np.float64) / sr
    env = 0.5 * (1.0 - np.cos(2.0 * np.pi * np.clip(t / 5.0, 0.0, 1.0)))
    freq = 2650.0 + 450.0 * np.sin(2.0 * np.pi * 2.5 * t)
    sig = 0.65 * env * np.sin(2.0 * np.pi * freq * t) + 0.15 * np.sin(2.0 * np.pi * 5300.0 * t)
    pcm16 = np.clip(np.round(sig * 32767.0), -32768, 32767).astype("<i2")

    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        wf.writeframes(pcm16.tobytes())

    return (pcm16.astype(np.float32) / 32768.0)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--vision-dir", type=Path, default=Path("build_artifacts/vision"))
    parser.add_argument("--audio-dir", type=Path, default=Path("build_artifacts/audio"))
    parser.add_argument("--out-dir", type=Path, default=ASSETS_DIR / "golden")
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    golden_img = args.out_dir / "golden_image.png"
    golden_wav = args.out_dir / "golden_audio_48k.wav"

    create_cc0_golden_image(golden_img)
    wav_float = create_cc0_golden_wav_48k(golden_wav)

    img_tensor = preprocess_clip_224(golden_img)
    perch_window = preprocess_for_perch(wav_float, orig_sr=48000)[0]

    expected: dict[str, Any] = {
        "schema_version": 1,
        "license": "CC0-1.0",
        "image": {
            "asset_path": "golden/golden_image.png",
            "sha256": sha256_file(golden_img),
            "preprocessed_first16": [round(float(x), 6) for x in img_tensor.reshape(-1)[:16]],
            "tiers": {},
        },
        "audio": {
            "asset_path": "golden/golden_audio_48k.wav",
            "sha256": sha256_file(golden_wav),
            "sample_rate_hz": 48000,
            "perch_window_first32": [round(float(x), 6) for x in perch_window[:32]],
            "perch_window_mid32": [round(float(x), 6) for x in perch_window[80000:80032]],
            "perch_window_peak": round(float(np.max(np.abs(perch_window))), 6),
            "perch_window_mean": round(float(np.mean(perch_window)), 7),
            "tiers": {},
        },
    }

    opts = ort.SessionOptions()
    opts.enable_cpu_mem_arena = False

    # Vision golden outputs per tier
    vision_manifest = json.loads((args.vision_dir / "vision_export_manifest.json").read_text(encoding="utf-8"))
    for tier in ("basic", "pro"):
        if tier not in vision_manifest:
            continue
        vinfo = vision_manifest[tier]
        onnx_path = Path(vinfo["chosen_variant"]["path"])
        sess = ort.InferenceSession(str(onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])
        emb = sess.run(["embedding"], {"image": img_tensor})[0][0]
        text_mat, text_meta = load_text_embeddings_fp16(
            Path(vinfo["text_embeddings_bin"]),
            Path(vinfo["text_labels_json"]),
        )
        sims = emb @ text_mat.T
        top3_idx = np.argsort(-sims)[:3]
        expected["image"]["tiers"][tier] = {
            "embedding_dim": int(emb.shape[0]),
            "embedding_first16": [round(float(x), 6) for x in emb[:16]],
            "zero_shot_top3": [
                {
                    "id": text_meta["entries"][int(i)]["id"],
                    "cosine": round(float(sims[int(i)]), 6),
                }
                for i in top3_idx
            ],
        }

    # Audio golden outputs per tier
    audio_manifest_path = args.audio_dir / "audio_export_manifest.json"
    if audio_manifest_path.exists():
        ainfo = json.loads(audio_manifest_path.read_text(encoding="utf-8"))
        headless_path = Path(ainfo["headless"]["headless_path"])
        sess_h = ort.InferenceSession(str(headless_path), sess_options=opts, providers=["CPUExecutionProvider"])
        h_emb = sess_h.run(["embedding"], {"inputs": perch_window[np.newaxis, :]})[0][0]
        expected["audio"]["tiers"]["basic"] = {
            "embedding_dim": int(h_emb.shape[0]),
            "embedding_first16": [round(float(x), 6) for x in h_emb[:16]],
            "embedding_l2_norm": round(float(np.linalg.norm(h_emb)), 6),
        }

        full_path = Path(ainfo["pro_full_onnx"]["path"])
        if full_path.exists():
            sess_f = ort.InferenceSession(str(full_path), sess_options=opts, providers=["CPUExecutionProvider"])
            f_emb, f_lbl = sess_f.run(["embedding", "label"], {"inputs": perch_window[np.newaxis, :]})
            top3_l = np.argsort(-f_lbl[0])[:3]
            expected["audio"]["tiers"]["pro"] = {
                "embedding_dim": int(f_emb.shape[1]),
                "embedding_first16": [round(float(x), 6) for x in f_emb[0, :16]],
                "top3_perch_class_indices": [int(i) for i in top3_l],
                "top3_perch_logits": [round(float(f_lbl[0, int(i)]), 5) for i in top3_l],
            }

    out_json = args.out_dir / "golden_expected.json"
    out_json.write_text(json.dumps(expected, indent=2) + "\n", encoding="utf-8")
    print(f"Generated golden test vectors -> {out_json}")


if __name__ == "__main__":
    main()
