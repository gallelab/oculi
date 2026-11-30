#!/usr/bin/env python3
"""Exact perch-hoplite audio preprocessing (32 kHz polyphase, 5s/2.5s windows, 0.25 peak norm)."""

from __future__ import annotations

import math
import numpy as np
from scipy.signal import resample_poly

PERCH_SAMPLE_RATE = 32000
PERCH_WINDOW_SECONDS = 5.0
PERCH_HOP_SECONDS = 2.5
PERCH_WINDOW_SAMPLES = 160000
PERCH_HOP_SAMPLES = 80000
PERCH_TARGET_PEAK = 0.25


def resample_polyphase_32k(
    waveform: np.ndarray,
    orig_sr: int,
    target_sr: int = PERCH_SAMPLE_RATE,
) -> np.ndarray:
    """Polyphase resample mono float waveform matching librosa.resample(..., res_type='polyphase')."""
    x = np.asarray(waveform, dtype=np.float32)
    if x.ndim == 2:
        x = x[:, 0]
    if orig_sr == target_sr:
        return x.astype(np.float32, copy=False)
    gcd = math.gcd(int(orig_sr), int(target_sr))
    up = int(target_sr) // gcd
    down = int(orig_sr) // gcd
    y = resample_poly(x, up, down, axis=-1)
    return np.asarray(y, dtype=np.float32)


def pad_center_1d(waveform: np.ndarray, target_len: int = PERCH_WINDOW_SAMPLES) -> np.ndarray:
    """Center-pad 1D array with zeros matching librosa.util.pad_center."""
    n = int(waveform.shape[-1])
    if n >= target_len:
        return waveform
    lpad = (target_len - n) // 2
    rpad = target_len - n - lpad
    return np.pad(waveform, (lpad, rpad), mode="constant", constant_values=0.0).astype(np.float32)


def frame_audio_5s(
    waveform_32k: np.ndarray,
    frame_length: int = PERCH_WINDOW_SAMPLES,
    hop_length: int = PERCH_HOP_SAMPLES,
) -> np.ndarray:
    """Slice 32 kHz mono audio into [num_windows, 160000] frames with 2.5s hop."""
    x = np.asarray(waveform_32k, dtype=np.float32)
    if x.ndim != 1:
        raise ValueError(f"Expected 1D mono array, got shape {x.shape}")
    if x.shape[0] < frame_length:
        x = pad_center_1d(x, frame_length)
    num_frames = 1 + (x.shape[0] - frame_length) // hop_length
    frames = np.empty((num_frames, frame_length), dtype=np.float32)
    for i in range(num_frames):
        start = i * hop_length
        frames[i] = x[start : start + frame_length]
    return frames


def normalize_perch_windows(
    framed_audio: np.ndarray,
    target_peak: float = PERCH_TARGET_PEAK,
) -> np.ndarray:
    """Subtract per-window mean and scale peak amplitude to 0.25 (exact perch-hoplite formula)."""
    out = np.array(framed_audio, dtype=np.float32, copy=True)
    out -= np.mean(out, axis=-1, keepdims=True)
    peak = np.max(np.abs(out), axis=-1, keepdims=True)
    out = np.divide(out, peak, out=np.zeros_like(out), where=(peak > 0.0))
    out *= np.float32(target_peak)
    return out.astype(np.float32, copy=False)


def preprocess_for_perch(waveform: np.ndarray, orig_sr: int) -> np.ndarray:
    """End-to-end perch-hoplite preprocessing returning float32 [num_windows, 160000]."""
    w32 = resample_polyphase_32k(waveform, orig_sr=orig_sr, target_sr=PERCH_SAMPLE_RATE)
    frames = frame_audio_5s(w32)
    return normalize_perch_windows(frames)
