"""Causal 1D Temporal Convolutional Network (TCN) for forward speed-change (Issue #38)."""

from __future__ import annotations

import math
from typing import Any

import numpy as np


def _softplus(x: np.ndarray) -> np.ndarray:
    return np.log1p(np.exp(-np.abs(x))) + np.maximum(x, 0.0)


def _sigmoid(x: np.ndarray) -> np.ndarray:
    return np.where(x >= 0, 1.0 / (1.0 + np.exp(-x)), np.exp(x) / (1.0 + np.exp(x)))


class CausalConv1d:
    """1D convolution with strict left-only zero padding: pad_left = (k - 1) * dilation."""

    def __init__(
        self,
        in_channels: int,
        out_channels: int,
        kernel_size: int,
        dilation: int = 1,
        rng: np.random.Generator | None = None,
    ) -> None:
        self.in_channels = in_channels
        self.out_channels = out_channels
        self.kernel_size = kernel_size
        self.dilation = dilation
        self.left_pad = (kernel_size - 1) * dilation

        gen = rng or np.random.default_rng(42)
        scale = math.sqrt(2.0 / (in_channels * kernel_size))
        self.weight = gen.normal(0.0, scale, size=(out_channels, in_channels, kernel_size)).astype(np.float64)
        self.bias = np.zeros(out_channels, dtype=np.float64)

    def forward(self, x: np.ndarray) -> np.ndarray:
        """x: [B, C_in, T] -> [B, C_out, T]"""
        b, c_in, t = x.shape
        if c_in != self.in_channels:
            raise ValueError(f"Expected {self.in_channels} channels, got {c_in}")
        padded = np.pad(x, ((0, 0), (0, 0), (self.left_pad, 0)), mode="constant", constant_values=0.0)
        out = np.zeros((b, self.out_channels, t), dtype=np.float64)
        for k in range(self.kernel_size):
            start = self.left_pad - (self.kernel_size - 1 - k) * self.dilation
            sl = padded[:, :, start : start + t]
            out += np.einsum("oc,bct->bot", self.weight[:, :, k], sl)
        return out + self.bias[None, :, None]

    def parameter_count(self) -> int:
        return int(self.weight.size + self.bias.size)


class TemporalBlock:
    """Residual causal block with two dilated CausalConv1d layers and ReLU."""

    def __init__(
        self,
        in_channels: int,
        out_channels: int,
        kernel_size: int,
        dilation: int,
        rng: np.random.Generator,
    ) -> None:
        self.conv1 = CausalConv1d(in_channels, out_channels, kernel_size, dilation, rng)
        self.conv2 = CausalConv1d(out_channels, out_channels, kernel_size, dilation, rng)
        self.res_proj = (
            rng.normal(0.0, math.sqrt(1.0 / in_channels), size=(out_channels, in_channels))
            if in_channels != out_channels
            else None
        )

    def forward(self, x: np.ndarray) -> np.ndarray:
        h = np.maximum(0.0, self.conv1.forward(x))
        h = np.maximum(0.0, self.conv2.forward(h))
        res = x if self.res_proj is None else np.einsum("oc,bct->bot", self.res_proj, x)
        return np.maximum(0.0, h + res)

    def parameter_count(self) -> int:
        extra = int(self.res_proj.size) if self.res_proj is not None else 0
        return self.conv1.parameter_count() + self.conv2.parameter_count() + extra


class CausalSpeedChangeTCN:
    """Causal TCN mapping [B, 200, 6] VEHICLE_FLU IMU windows to (delta_v_forward_mps, sigma_mps)."""

    def __init__(
        self,
        in_channels: int = 6,
        channels: list[int] | None = None,
        kernel_size: int = 3,
        dilations: list[int] | None = None,
        sigma_floor_mps: float = 0.01,
        seed: int = 42,
    ) -> None:
        self.in_channels = in_channels
        self.channels = channels or [16, 16, 16, 16]
        self.kernel_size = kernel_size
        self.dilations = dilations or [1, 2, 4, 8]
        if len(self.channels) != len(self.dilations):
            raise ValueError("channels and dilations must have equal length")
        self.sigma_floor_mps = sigma_floor_mps

        rng = np.random.default_rng(seed)
        self.blocks: list[TemporalBlock] = []
        c_prev = in_channels
        for c_out, d in zip(self.channels, self.dilations):
            self.blocks.append(TemporalBlock(c_prev, c_out, kernel_size, d, rng))
            c_prev = c_out

        # Linear head mapping final causal hidden state -> [delta_v_forward_mps, raw_sigma]
        self.head_weight = rng.normal(0.0, math.sqrt(1.0 / c_prev), size=(c_prev, 2)).astype(np.float64)
        self.head_bias = np.array([0.0, 0.0], dtype=np.float64)

    def receptive_field(self) -> int:
        return 1 + 2 * (self.kernel_size - 1) * sum(self.dilations)

    def parameter_count(self) -> int:
        return sum(b.parameter_count() for b in self.blocks) + int(self.head_weight.size + self.head_bias.size)

    def forward_sequence(self, x: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
        """Returns (delta_v_seq [B, T], sigma_seq [B, T], last_hidden_seq [B, C, T])."""
        if x.ndim != 3 or x.shape[1] != 200 or x.shape[2] != self.in_channels:
            raise ValueError(f"Expected shape [B, 200, {self.in_channels}], got {tuple(x.shape)}")
        if not np.all(np.isfinite(x)):
            raise ValueError("Input tensor contains non-finite values")

        h = np.transpose(x.astype(np.float64), (0, 2, 1))  # [B, 6, 200]
        for block in self.blocks:
            h = block.forward(h)
        logits = np.einsum("bct,co->bto", h, self.head_weight) + self.head_bias[None, None, :]
        delta_v_seq = logits[:, :, 0]
        sigma_seq = np.maximum(self.sigma_floor_mps, _softplus(logits[:, :, 1]))
        return delta_v_seq, sigma_seq, h

    def forward(self, x: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        """Returns (delta_v_forward_mps [B], sigma_mps [B]) at final causal step t=199."""
        dv_seq, sig_seq, _ = self.forward_sequence(x)
        return dv_seq[:, -1], sig_seq[:, -1]

    def train_step_head(
        self,
        x: np.ndarray,
        target_delta_v: np.ndarray,
        lr: float = 0.001,
    ) -> dict[str, Any]:
        """Synthetic forward + backward pass updating the output head with Gaussian NLL."""
        _dv_seq, _sig_seq, h_seq = self.forward_sequence(x)
        h_last = h_seq[:, :, -1]  # [B, C]
        logits = h_last @ self.head_weight + self.head_bias[None, :]
        mu = logits[:, 0]
        raw_sig = logits[:, 1]
        sp = _softplus(raw_sig)
        sigma = np.maximum(self.sigma_floor_mps, sp)

        loss = gaussian_nll_loss(mu, sigma, target_delta_v)
        n = float(x.shape[0])

        # Gradients of Gaussian NLL w.r.t. mu and raw_sig
        d_mu = (mu - target_delta_v) / (sigma * sigma * n)
        d_sigma = (1.0 / sigma - ((mu - target_delta_v) ** 2) / (sigma ** 3)) / n
        d_raw_sig = np.where(sp > self.sigma_floor_mps, d_sigma * _sigmoid(raw_sig), 0.0)
        d_logits = np.stack([d_mu, d_raw_sig], axis=1)  # [B, 2]

        grad_w = h_last.T @ d_logits
        grad_b = np.sum(d_logits, axis=0)
        self.head_weight -= lr * grad_w
        self.head_bias -= lr * grad_b

        return {
            "loss": float(loss),
            "grad_norm": float(np.linalg.norm(grad_w)),
            "sigma_min": float(np.min(sigma)),
        }


def gaussian_nll_loss(mu: np.ndarray, sigma: np.ndarray, target: np.ndarray) -> float:
    """Heteroscedastic Gaussian NLL loss (variance = sigma^2)."""
    var = np.square(sigma)
    nll = 0.5 * np.log(var) + 0.5 * np.square(target - mu) / var
    return float(np.mean(nll))
