#!/usr/bin/env python3
"""Perch 2.0 ProtoPNet subset head binary format (OCPH v2) & NumPy inference math.

Perch 2.0 classification head topology over `spatial_embedding [B, 16, 4, 1536]`:
    x_norm   = spatial_embedding / (sqrt(sum(spatial_embedding^2, axis=-1, keepdims=True)) + eps)
    sim      = (x_norm @ prototypes.reshape(N * K, D).T).reshape(B, 16, 4, N, K)
    max_sim  = max(sim, axis=(1, 2))                              # [B, N, K]
    logits   = sum(max_sim * proto_weights, axis=-1) + bias       # [B, N]

OCPH v2 Binary Format (all little-endian, C-contiguous, naturally aligned):
    Offset 0..16:  Header `<4sHHHHf` (16 bytes):
                     - magic:                    b"OCPH" (4 bytes)
                     - version:                  uint16 = 2 (ProtoPNet; v1 was legacy linear)
                     - num_subset_classes (N):   uint16
                     - num_prototypes (K):       uint16 (4 for Perch 2.0)
                     - embedding_dim (D):        uint16 (1536 for Perch 2.0)
                     - l2_norm_eps:              float32 (1e-5 for Perch 2.0)
    Followed by:
                     - proto_weights:            float32[N, K]     (4 * N * K bytes)
                     - bias:                     float32[N]        (4 * N bytes)
                     - prototypes:               float16[N, K, D]  (2 * N * K * D bytes)
                     - original_perch_indices:   int16[N]          (2 * N bytes)
                     - is_non_animal_event:      uint8[N]          (N bytes)
"""

from __future__ import annotations

import struct
from pathlib import Path
from typing import Any

import numpy as np

PROTOPNET_HEAD_MAGIC = b"OCPH"
PROTOPNET_HEAD_VERSION = 2
PROTOPNET_HEAD_HEADER_FMT = "<4sHHHHf"
PROTOPNET_HEAD_HEADER_SIZE = struct.calcsize(PROTOPNET_HEAD_HEADER_FMT)
PROTOPNET_BINARY_LAYOUT_DOC = (
    "header<4sHHHHf>(magic='OCPH',version=2,N,K,D,eps) + "
    "float32[N,K] proto_weights + float32[N] bias + "
    "float16[N,K,D] prototypes + int16[N] original_perch_indices + "
    "uint8[N] is_non_animal_event"
)


def compute_protopnet_logits(
    spatial_embedding: np.ndarray,
    prototypes: np.ndarray,
    proto_weights: np.ndarray,
    bias: np.ndarray,
    l2_norm_eps: float = 1e-5,
) -> np.ndarray:
    """Compute Perch 2.0 ProtoPNet logits from spatial_embedding [B, T, F, D] (or [T, F, D])."""
    sp = np.asarray(spatial_embedding, dtype=np.float32)
    squeezed = sp.ndim == 3
    if squeezed:
        sp = sp[np.newaxis, ...]
    if sp.ndim != 4:
        raise ValueError(f"Expected 3D or 4D spatial_embedding, got shape {sp.shape}")

    b_sz, t_dim, f_dim, d_dim = sp.shape
    n_cls, n_proto, p_dim = prototypes.shape
    if d_dim != p_dim:
        raise ValueError(f"Embedding dim mismatch: spatial_embedding D={d_dim} vs prototypes D={p_dim}")

    norm = np.sqrt(np.sum(sp * sp, axis=-1, keepdims=True)) + np.float32(l2_norm_eps)
    x_norm = sp / norm  # [B, T, F, D]

    p_mat = np.asarray(prototypes, dtype=np.float32).reshape((n_cls * n_proto, d_dim))
    sim = np.matmul(x_norm, p_mat.T).reshape((b_sz, t_dim, f_dim, n_cls, n_proto))
    max_sim = np.max(sim, axis=(1, 2))  # [B, N, K]

    w = np.asarray(proto_weights, dtype=np.float32)
    b = np.asarray(bias, dtype=np.float32)
    logits = np.sum(max_sim * w[np.newaxis, :, :], axis=-1) + b[np.newaxis, :]
    return logits[0] if squeezed else logits


def write_protopnet_subset_head_bin(
    out_bin: Path,
    prototypes: np.ndarray,
    proto_weights: np.ndarray,
    bias: np.ndarray,
    original_perch_indices: np.ndarray,
    is_non_animal_event: np.ndarray,
    l2_norm_eps: float = 1e-5,
) -> None:
    """Serialize a sliced Perch 2.0 ProtoPNet head in OCPH v2 binary format."""
    n_cls, n_proto, dim = prototypes.shape
    if proto_weights.shape != (n_cls, n_proto):
        raise ValueError(f"proto_weights shape {proto_weights.shape} != ({n_cls}, {n_proto})")
    if bias.shape != (n_cls,):
        raise ValueError(f"bias shape {bias.shape} != ({n_cls},)")
    if original_perch_indices.shape != (n_cls,) or is_non_animal_event.shape != (n_cls,):
        raise ValueError("Index/flag array length mismatch with num_subset_classes")

    out_bin.parent.mkdir(parents=True, exist_ok=True)
    with out_bin.open("wb") as f:
        f.write(
            struct.pack(
                PROTOPNET_HEAD_HEADER_FMT,
                PROTOPNET_HEAD_MAGIC,
                PROTOPNET_HEAD_VERSION,
                n_cls,
                n_proto,
                dim,
                float(l2_norm_eps),
            )
        )
        f.write(np.ascontiguousarray(proto_weights, dtype="<f4").tobytes(order="C"))
        f.write(np.ascontiguousarray(bias, dtype="<f4").tobytes(order="C"))
        f.write(np.ascontiguousarray(prototypes, dtype="<f2").tobytes(order="C"))
        f.write(np.ascontiguousarray(original_perch_indices, dtype="<i2").tobytes(order="C"))
        f.write(np.ascontiguousarray(is_non_animal_event, dtype="u1").tobytes(order="C"))


def read_protopnet_subset_head_bin(path: Path) -> dict[str, Any]:
    """Read and validate an OCPH v2 ProtoPNet subset head binary file."""
    raw = path.read_bytes()
    if len(raw) < PROTOPNET_HEAD_HEADER_SIZE:
        raise ValueError(f"Truncated OCPH file: {len(raw)} bytes")

    magic, version, n_cls, n_proto, dim, l2_norm_eps = struct.unpack_from(
        PROTOPNET_HEAD_HEADER_FMT, raw, 0
    )
    if magic != PROTOPNET_HEAD_MAGIC:
        raise ValueError(f"Invalid OCPH magic: {magic!r}")
    if version != PROTOPNET_HEAD_VERSION:
        raise ValueError(f"Unsupported OCPH version: {version} (expected {PROTOPNET_HEAD_VERSION})")

    expected_bytes = (
        PROTOPNET_HEAD_HEADER_SIZE
        + 4 * n_cls * n_proto
        + 4 * n_cls
        + 2 * n_cls * n_proto * dim
        + 2 * n_cls
        + n_cls
    )
    if len(raw) != expected_bytes:
        raise ValueError(f"OCPH v2 byte size mismatch: got {len(raw)}, expected {expected_bytes}")

    off = PROTOPNET_HEAD_HEADER_SIZE
    proto_weights = np.frombuffer(raw, dtype="<f4", count=n_cls * n_proto, offset=off).reshape((n_cls, n_proto)).copy()
    off += 4 * n_cls * n_proto
    bias = np.frombuffer(raw, dtype="<f4", count=n_cls, offset=off).copy()
    off += 4 * n_cls
    prototypes = np.frombuffer(raw, dtype="<f2", count=n_cls * n_proto * dim, offset=off).reshape((n_cls, n_proto, dim)).copy()
    off += 2 * n_cls * n_proto * dim
    original_perch_indices = np.frombuffer(raw, dtype="<i2", count=n_cls, offset=off).copy()
    off += 2 * n_cls
    is_non_animal_event = np.frombuffer(raw, dtype="u1", count=n_cls, offset=off).copy()

    return {
        "schema_version": int(version),
        "num_subset_classes": int(n_cls),
        "num_prototypes_per_class": int(n_proto),
        "dim": int(dim),
        "l2_norm_eps": float(l2_norm_eps),
        "proto_weights": proto_weights,
        "bias": bias,
        "prototypes": prototypes,
        "original_perch_indices": original_perch_indices,
        "is_non_animal_event": is_non_animal_event,
    }
