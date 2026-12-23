#!/usr/bin/env python3
"""Pretrain the EfficientNetB0 backbone on TCIR before fine-tuning it on the colour photos.

Writes backbone weights only (no classifier head), in the form that
`EfficientNetTrainingConfig.pretrained_weights_path` expects.
"""

from __future__ import annotations

import argparse
import json
import math
import time
from pathlib import Path
from typing import Any

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

from src.models.efficientnet_b0 import SATELLITE_CLASSES, build_efficientnet_b0
from src.training.image_classification.dataset import IMAGENET_MEAN, IMAGENET_STD
from src.training.image_classification.trainer import seed_everything, select_device


def split_by_storm(storms: np.ndarray, holdout: float, seed: int) -> tuple[np.ndarray, np.ndarray]:
    """Frames of one storm are near-copies, so a storm goes wholly to one side."""
    names = np.unique(storms)
    np.random.default_rng(seed).shuffle(names)
    held = np.isin(storms, names[: max(1, round(len(names) * holdout))])
    return np.flatnonzero(~held), np.flatnonzero(held)


def make_batch(images: torch.Tensor, size: int, augment: bool) -> torch.Tensor:
    """Turn (n, 2, h, w) visible/infrared bytes into normalised three-channel inputs."""
    x = images.float() / 255.0
    n, device = len(x), x.device
    if augment:
        # Random blends make the backbone cope with either sensor, as photos match neither.
        weight = torch.rand(n, 1, 1, 1, device=device)
        weight = torch.where(torch.rand_like(weight) < 0.5, weight.round(), weight)
        angle = torch.rand(n, device=device) * 2 * math.pi
        zoom = 0.8 + 0.3 * torch.rand(n, device=device)
        flip = torch.where(torch.rand(n, device=device) < 0.5, -1.0, 1.0)
        cos, sin, zero = angle.cos() * zoom, angle.sin() * zoom, torch.zeros_like(angle)
        theta = torch.stack([torch.stack([cos * flip, -sin, zero], 1), torch.stack([sin * flip, cos, zero], 1)], 1)
        grid = F.affine_grid(theta, [n, 2, size, size], align_corners=False)
        x = F.grid_sample(x, grid, mode="bilinear", padding_mode="reflection", align_corners=False)
    else:
        weight = torch.full((n, 1, 1, 1), 0.5, device=device)
        x = F.interpolate(x, size=(size, size), mode="bilinear", align_corners=False)
    x = x[:, :1] * weight + x[:, 1:] * (1 - weight)
    if augment:
        gain = 0.8 + 0.4 * torch.rand(n, 1, 1, 1, device=device)
        x = (x * gain + 0.2 * (torch.rand_like(gain) - 0.5)).clamp(0, 1)
    mean = torch.tensor(IMAGENET_MEAN, device=device).view(1, 3, 1, 1)
    std = torch.tensor(IMAGENET_STD, device=device).view(1, 3, 1, 1)
    return (x.expand(-1, 3, -1, -1) - mean) / std


@torch.no_grad()
def evaluate(model: nn.Module, x: torch.Tensor, y: torch.Tensor, size: int) -> dict[str, float]:
    model.eval()
    logits = torch.cat([model(make_batch(part, size, augment=False)) for part in x.split(64)]).float()
    pred = logits.argmax(1)
    return {
        "loss": F.cross_entropy(logits, y).item(),
        "accuracy": (pred == y).float().mean().item(),
        "within_one_class": ((pred - y).abs() <= 1).float().mean().item(),
    }


def pretrain(data: Path, output: Path, epochs: int, batch_size: int, lr: float, seed: int,
             size: int = 224, max_steps: int | None = None) -> dict[str, Any]:
    seed_everything(seed)
    device = select_device()
    with np.load(data) as f:
        images = torch.from_numpy(np.stack([f["visible"], f["infrared"]], axis=1))
        labels = torch.from_numpy(f["label"].astype(np.int64))
        train_idx, held_idx = split_by_storm(f["storm"], holdout=0.15, seed=seed)
    train_x, train_y = images[train_idx].to(device), labels[train_idx].to(device)
    held_x, held_y = images[held_idx].to(device), labels[held_idx].to(device)

    model, source = build_efficientnet_b0(use_pretrained=True, allow_weight_download=True, freeze_backbone=False)
    model.to(device)
    counts = torch.bincount(train_y, minlength=len(SATELLITE_CLASSES)).float()
    # Square-root weights: full inverse frequency would let a few T8 storms dominate.
    weights = (counts.sum() / (len(counts) * counts.clamp(min=1))).sqrt()
    criterion = nn.CrossEntropyLoss(weight=weights, label_smoothing=0.05)
    optimizer = torch.optim.AdamW(model.parameters(), lr=lr, weight_decay=1e-2)
    steps = len(train_y) // batch_size
    scheduler = torch.optim.lr_scheduler.OneCycleLR(optimizer, max_lr=lr, total_steps=epochs * steps, pct_start=0.15)
    use_amp = device.type == "cuda"
    scaler = torch.amp.GradScaler(device.type, enabled=use_amp)

    history: list[dict[str, float]] = []
    best = float("inf")
    done = 0
    for epoch in range(1, epochs + 1):
        started = time.perf_counter()
        model.train()
        for index in torch.randperm(len(train_y), device=device)[: steps * batch_size].split(batch_size):
            optimizer.zero_grad(set_to_none=True)
            with torch.autocast(device.type, enabled=use_amp):
                loss = criterion(model(make_batch(train_x[index], size, augment=True)), train_y[index])
            scaler.scale(loss).backward()
            scaler.step(optimizer)
            scaler.update()
            scheduler.step()
            done += 1
            if max_steps and done >= max_steps:
                seconds = time.perf_counter() - started
                return {"seconds_per_epoch": seconds / done * steps, "final_loss": loss.item(), "source": source}
        record = {"epoch": epoch, "seconds": round(time.perf_counter() - started, 1),
                  **evaluate(model, held_x, held_y, size)}
        history.append(record)
        print(json.dumps(record), flush=True)
        if record["loss"] < best:
            best = record["loss"]
            output.parent.mkdir(parents=True, exist_ok=True)
            torch.save({k: v.cpu() for k, v in model.state_dict().items() if not k.startswith("classifier.")}, output)
    return {"best_held_out_loss": best, "history": history, "train_images": len(train_y), "held_out_images": len(held_y)}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", type=Path, default=Path("ml/datasets/processed/tcir/tcir_128.npz"))
    parser.add_argument("--output", type=Path, default=Path("ml/saved_models/efficientnet_b0_tcir/backbone.pt"))
    parser.add_argument("--epochs", type=int, default=12)
    parser.add_argument("--batch-size", type=int, default=32)
    parser.add_argument("--lr", type=float, default=5e-4)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--max-steps", type=int, help="Stop early to time a run; saves nothing.")
    args = parser.parse_args()
    result = pretrain(args.data, args.output, args.epochs, args.batch_size, args.lr, args.seed, max_steps=args.max_steps)
    print(json.dumps({k: v for k, v in result.items() if k != "history"}))


if __name__ == "__main__":
    main()
