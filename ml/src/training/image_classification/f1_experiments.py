#!/usr/bin/env python3
"""Compare satellite recipes by storm-aware cross-validation, then test the chosen one once.

The rules are in ml/evaluation_reports/satellite_f1/pass_mark.md.
"""

from __future__ import annotations

import argparse
import json
import time
from concurrent.futures import ProcessPoolExecutor
from dataclasses import asdict, dataclass, replace
from pathlib import Path

import numpy as np
import pandas as pd
import torch
import torch.nn.functional as F
from PIL import Image, ImageOps
from sklearn.metrics import f1_score
from sklearn.model_selection import StratifiedGroupKFold
from torch import nn
from torchvision import models

from src.models.efficientnet_b0 import CLASS_TO_IDX, SATELLITE_CLASSES
from src.training.image_classification.trainer import seed_everything

PHOTOS = Path("ml/datasets/processed/satellite/satellite_manifest.csv")
NASA = Path("ml/datasets/processed/gibs/manifest.csv")
CACHE = Path("ml/datasets/processed/f1_cache")
RUNS = Path("ml/saved_models/satellite_f1")
REPORTS = Path("ml/evaluation_reports/satellite_f1")
STORED_SIZE = 384
CLASSES = len(SATELLITE_CLASSES)
GROUPS = np.array([0, 0, 0, 1, 2, 3, 3, 3])
MEAN, STD = torch.tensor([0.485, 0.456, 0.406]), torch.tensor([0.229, 0.224, 0.225])
BACKBONES = {
    "b0": (models.efficientnet_b0, models.EfficientNet_B0_Weights.IMAGENET1K_V1),
    "v2s": (models.efficientnet_v2_s, models.EfficientNet_V2_S_Weights.IMAGENET1K_V1),
    "convnext": (models.convnext_tiny, models.ConvNeXt_Tiny_Weights.IMAGENET1K_V1),
}


@dataclass(frozen=True)
class Recipe:
    backbone: str = "b0"
    size: int = 224
    turn: bool = False  # mirroring, any rotation and slight zoom
    nasa: str = ""  # NASA images: "weak" (T1.5, T3, T8), "all" classes, or all classes "first", before the photos
    ordered: float = 0.0  # share of each label given to the neighbouring classes
    epochs: int = 20
    lr: float = 1e-4


RECIPES = {
    "baseline": Recipe(),
    "turn": Recipe(turn=True),
    "turn320": Recipe(turn=True, size=320),
    "turn_nasa": Recipe(turn=True, nasa="weak"),
    "turn_ordered": Recipe(turn=True, ordered=0.2),
    "v2s": Recipe(backbone="v2s", turn=True),
    "convnext": Recipe(backbone="convnext", turn=True),
    "convnext_nasa_all": Recipe(backbone="convnext", turn=True, nasa="all", epochs=10),
    "convnext_nasa_first": Recipe(backbone="convnext", turn=True, nasa="first"),
}
NASA_FIRST_EPOCHS = 10


def _read(path: str) -> np.ndarray:
    Image.MAX_IMAGE_PIXELS = None
    with Image.open(path) as image:
        image.draft("RGB", (STORED_SIZE * 2, STORED_SIZE * 2))
        # Padded to a square, as in the images the served ensemble was trained on
        return np.asarray(ImageOps.pad(image.convert("RGB"), (STORED_SIZE, STORED_SIZE), Image.Resampling.LANCZOS))


def load(name: str) -> tuple[torch.Tensor, np.ndarray, np.ndarray]:
    """Images, labels and storms of `photos` (training and validation), `test`, `nasa` (weak classes) or `nasa_all`."""
    if name.startswith("nasa"):
        rows = pd.read_csv(NASA)
        rows = rows[rows.processed_path.astype(str).str.contains("/gibs/images/")]
        rows = rows[rows.storm_year.astype(int) >= 2006]
        if name == "nasa":
            rows = rows[rows.original_class.isin(["T1.5", "T3", "T8"])]
    else:
        rows = pd.read_csv(PHOTOS)
        rows = rows[(rows.processing_status == "PROCESSED") & ((rows.dataset_split == "test") == (name == "test"))]
    file = CACHE / f"{name}.npy"
    if not file.exists():
        CACHE.mkdir(parents=True, exist_ok=True)
        with ProcessPoolExecutor(5) as pool:
            np.save(file, np.stack(list(pool.map(_read, rows.original_path, chunksize=4))))
    images = torch.from_numpy(np.load(file)).permute(0, 3, 1, 2)
    storms = (rows.storm_name.astype(str).str.lower() + "|" + rows.storm_year.astype(str)).to_numpy()
    if len(images) != len(rows):
        raise RuntimeError(f"{file} does not match its manifest; delete it and run again.")
    return images, rows.original_class.map(CLASS_TO_IDX).to_numpy(), storms


def shrink(images: torch.Tensor, size: int) -> torch.Tensor:
    if size == images.shape[-1]:
        return images
    parts = [F.interpolate(x.cuda().float(), size=(size, size), mode="bilinear", antialias=True, align_corners=False)
             .round().clamp(0, 255).byte().cpu() for x in images.split(128)]
    return torch.cat(parts)


def normalise(x: torch.Tensor) -> torch.Tensor:
    return (x.float() / 255 - MEAN.to(x.device).view(1, 3, 1, 1)) / STD.to(x.device).view(1, 3, 1, 1)


def augment(x: torch.Tensor, turn: bool) -> torch.Tensor:
    n, d = len(x), x.device
    limit = np.pi if turn else np.pi / 18
    angle = (torch.rand(n, device=d) * 2 - 1) * limit
    zoom = 1 + (torch.rand(n, device=d) * 0.3 - 0.2) if turn else torch.ones(n, device=d)
    mirror = torch.where(torch.rand(n, device=d) < 0.5, -1.0, 1.0) if turn else torch.ones(n, device=d)
    cos, sin, zero = torch.cos(angle) * zoom, torch.sin(angle) * zoom, torch.zeros(n, device=d)
    grid = torch.stack([torch.stack([cos * mirror, -sin, zero], 1), torch.stack([sin * mirror, cos, zero], 1)], 1)
    x = F.grid_sample(x.float(), F.affine_grid(grid, list(x.shape), align_corners=False), align_corners=False,
                      padding_mode="reflection" if turn else "zeros")
    level = 0.9 + 0.2 * torch.rand(n, 1, 1, 1, device=d)
    contrast = 0.9 + 0.2 * torch.rand(n, 1, 1, 1, device=d)
    middle = x.mean((1, 2, 3), keepdim=True)
    return (((x - middle) * contrast + middle) * level).clamp(0, 255)


def build(backbone: str, pretrained: bool = True) -> nn.Module:
    maker, weights = BACKBONES[backbone]
    model = maker(weights=weights if pretrained else None)
    model.classifier[-1] = nn.Linear(model.classifier[-1].in_features, CLASSES)
    return model


def train(recipe: Recipe, images: torch.Tensor, labels: np.ndarray, seed: int, start: dict | None = None) -> nn.Module:
    seed_everything(seed)
    model = build(recipe.backbone)
    if start is not None:
        model.load_state_dict(start)
    model = model.cuda().to(memory_format=torch.channels_last)
    y = torch.from_numpy(labels).long()
    count = torch.bincount(y, minlength=CLASSES).float()
    weight = (len(y) / (CLASSES * count)).cuda()
    near = torch.zeros(CLASSES, CLASSES)
    for i in range(CLASSES):
        for j in (i - 1, i + 1):
            if 0 <= j < CLASSES:
                near[i, j] = 1
    target = ((1 - recipe.ordered) * torch.eye(CLASSES) + recipe.ordered * near / near.sum(1, keepdim=True)).cuda()
    optimizer = torch.optim.AdamW(model.parameters(), lr=recipe.lr, weight_decay=1e-4)
    batch = 16
    steps = recipe.epochs * (len(y) // batch)
    schedule = torch.optim.lr_scheduler.OneCycleLR(optimizer, recipe.lr, total_steps=steps, pct_start=0.1)
    scaler = torch.amp.GradScaler()
    model.train()
    for _ in range(recipe.epochs):
        order = torch.randperm(len(y))[: len(y) // batch * batch]
        for pick in order.split(batch):
            x = normalise(augment(images[pick].cuda(), recipe.turn)).to(memory_format=torch.channels_last)
            t = y[pick].cuda()
            with torch.autocast("cuda", dtype=torch.float16):
                logits = model(x)
            loss = -(target[t] * logits.float().log_softmax(1)).sum(1)
            loss = (loss * weight[t]).sum() / weight[t].sum()
            optimizer.zero_grad(set_to_none=True)
            scaler.scale(loss).backward()
            scaler.step(optimizer)
            scaler.update()
            schedule.step()
    return model.eval()


@torch.inference_mode()
def probabilities(model: nn.Module, images: torch.Tensor, turn: bool) -> np.ndarray:
    """Recipes trained with turning also average four views of each image."""
    out = []
    for x in images.split(32):
        x = normalise(x.cuda())
        views = [x, x.flip(3), x.rot90(1, (2, 3)), x.rot90(3, (2, 3))] if turn else [x]
        with torch.autocast("cuda", dtype=torch.float16):
            out.append(torch.stack([model(v).float().softmax(1) for v in views]).mean(0).cpu())
    return torch.cat(out).numpy()


def macro_f1(truth: np.ndarray, pred: np.ndarray, classes: int = CLASSES) -> float:
    return float(f1_score(truth, pred, average="macro", labels=range(classes), zero_division=0))


def score(truth: np.ndarray, pred: np.ndarray) -> dict[str, object]:
    distance = np.abs(truth - pred)
    return {
        "macro_f1": round(macro_f1(truth, pred), 4), "accuracy": round(float((distance == 0).mean()), 4),
        "within_one_class": round(float((distance <= 1).mean()), 4), "mean_class_distance": round(float(distance.mean()), 4),
        "class_f1": [round(float(v), 2) for v in
                     f1_score(truth, pred, average=None, labels=range(CLASSES), zero_division=0)],
        "four_groups_macro_f1": round(macro_f1(GROUPS[truth], GROUPS[pred], 4), 4),
    }


def gain_interval(truth: np.ndarray, new: np.ndarray, old: np.ndarray, draws: int = 5000) -> list[float]:
    """95% interval of the macro F1 gain, resampling the photos within each class."""
    rng = np.random.default_rng(0)
    members = [np.flatnonzero(truth == c) for c in range(CLASSES)]
    gains = []
    for _ in range(draws):
        pick = np.concatenate([rng.choice(m, len(m)) for m in members])
        gains.append(_fast_f1(truth[pick], new[pick]) - _fast_f1(truth[pick], old[pick]))
    return [round(float(v), 4) for v in np.percentile(gains, [2.5, 97.5])]


def _fast_f1(truth: np.ndarray, pred: np.ndarray) -> float:
    table = np.bincount(truth * CLASSES + pred, minlength=CLASSES**2).reshape(CLASSES, CLASSES)
    return float((2 * table.diagonal() / np.maximum(table.sum(0) + table.sum(1), 1)).mean())


def cross_validate(name: str, seed: int) -> None:
    file = RUNS / "cv" / f"{name}_{seed}.npy"
    if file.exists():
        return
    recipe, start = RECIPES[name], time.time()
    images, labels, storms = load("photos")
    images = shrink(images, recipe.size)
    extra = load("nasa" if recipe.nasa == "weak" else "nasa_all") if recipe.nasa else None
    extra_images = shrink(extra[0], recipe.size) if extra else images[:0]
    extra_labels = extra[1] if extra else labels[:0]
    first = None
    if recipe.nasa == "first" and extra:
        model = train(replace(recipe, epochs=NASA_FIRST_EPOCHS), extra_images, extra_labels, seed * 10 + 9)
        first = {k: v.cpu() for k, v in model.state_dict().items()}
        extra_images, extra_labels = images[:0], labels[:0]
    held_out = np.zeros((len(labels), CLASSES), dtype=np.float32)
    folds = StratifiedGroupKFold(5, shuffle=True, random_state=0).split(labels, labels, storms)
    for fold, (fit, hold) in enumerate(folds):
        model = train(recipe, torch.cat([images[fit], extra_images]), np.concatenate([labels[fit], extra_labels]),
                      seed * 10 + fold, first)
        held_out[hold] = probabilities(model, images[hold], recipe.turn)
    file.parent.mkdir(parents=True, exist_ok=True)
    np.save(file, held_out)
    result = score(labels, held_out.argmax(1))
    print(name, seed, f"{time.time() - start:.0f}s", json.dumps(result), flush=True)
    with (RUNS / "cv" / "log.jsonl").open("a") as log:
        log.write(json.dumps({"recipe": name, "seed": seed, **asdict(recipe), **result}) + "\n")


def judge(candidate: str, seeds: list[int]) -> None:
    """Step 1 of the pass mark: the averaged candidate against the averaged baseline."""
    rows = pd.read_csv(PHOTOS)
    rows = rows[(rows.processing_status == "PROCESSED") & (rows.dataset_split != "test")]
    truth = rows.original_class.map(CLASS_TO_IDX).to_numpy()
    runs = {name: [np.load(RUNS / "cv" / f"{name}_{seed}.npy") for seed in seeds] for name in ("baseline", candidate)}
    old, new = (np.mean(runs[name], axis=0).argmax(1) for name in ("baseline", candidate))
    interval = gain_interval(truth, new, old)
    report = {
        "photos": len(truth), "seeds": seeds,
        "single_runs": {name: [score(truth, p.argmax(1)) for p in ps] for name, ps in runs.items()},
        "baseline_average": score(truth, old), "candidate": candidate, "candidate_average": score(truth, new),
        "macro_f1_gain": round(macro_f1(truth, new) - macro_f1(truth, old), 4), "macro_f1_gain_95": interval,
        "passed": interval[0] > 0,
    }
    (REPORTS / "cross_validation.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps({k: v for k, v in report.items() if k != "single_runs"}, indent=1))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("recipes", nargs="+", choices=RECIPES)
    parser.add_argument("--seeds", type=int, nargs="+", default=[1])
    parser.add_argument("--judge", action="store_true", help="compare finished runs with the baseline")
    args = parser.parse_args()
    if args.judge:
        judge(args.recipes[0], args.seeds)
        return
    for seed in args.seeds:
        for name in args.recipes:
            cross_validate(name, seed)


if __name__ == "__main__":
    main()
