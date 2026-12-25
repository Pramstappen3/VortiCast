#!/usr/bin/env python3
"""Train the T-number model for the NASA images of the live feed.

    python -m src.training.satellite_live.train images_dir out.pt --validate     # storms from 2024 on are held out
    python -m src.training.satellite_live.train images_dir out.pt --seed 1       # all training storms

Rules: ml/evaluation_reports/satellite_live/pass_mark.md
"""

import argparse
import csv
import json
import math
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn.functional as F
import torchvision
from PIL import Image
from sklearn.metrics import f1_score

from src.preprocessing.tcir_preprocessor import wind_to_class

SIDE = 288  # stored size of an image of 15.4 degrees
VIEW = 5.5 / 7.7  # part of it that the live feed sends
SIZE = 224
MEAN, STD = (0.485, 0.456, 0.406), (0.229, 0.224, 0.225)
WIND_MEAN, WIND_STD, WIND_ERROR = 55.0, 30.0, 8.0


def load(folder: Path, index: str) -> tuple[list[dict], np.ndarray]:
    """Rows and pixels. The pixels are kept in a file next to the images."""
    with (folder / index).open() as f:
        rows = [r for r in csv.DictReader(f) if r["wind"]]
    cache = folder / (Path(index).stem + f"_{SIDE}_{len(rows)}.npy")
    if not cache.exists():
        from concurrent.futures import ThreadPoolExecutor

        def read(r: dict) -> np.ndarray:
            return np.asarray(Image.open(folder / "images" / r["file"]).resize((SIDE, SIDE), Image.Resampling.BOX))

        data = np.lib.format.open_memmap(cache, "w+", np.uint8, (len(rows), SIDE, SIDE, 3))
        with ThreadPoolExecutor(6) as pool:
            for i, a in enumerate(pool.map(read, rows)):
                # Storms turn the other way in the south, so those are mirrored north to south
                data[i] = a[::-1] if float(rows[i]["lat"]) < 0 else a
        data.flush()
    return rows, np.load(cache, mmap_mode="r")


def views(x: torch.Tensor, angle: torch.Tensor, zoom: torch.Tensor, dx: torch.Tensor, dy: torch.Tensor) -> torch.Tensor:
    """Cut the feed's square out of the stored image, turned, zoomed and shifted."""
    c, s = torch.cos(angle) * VIEW * zoom, torch.sin(angle) * VIEW * zoom
    theta = torch.stack([torch.stack([c, -s, dx], 1), torch.stack([s, c, dy], 1)], 1)
    grid = F.affine_grid(theta, (len(x), 3, SIZE, SIZE), align_corners=False)
    return F.grid_sample(x, grid, padding_mode="reflection", align_corners=False)


def to_input(batch: np.ndarray, device: str) -> torch.Tensor:
    x = torch.from_numpy(np.ascontiguousarray(batch)).to(device).permute(0, 3, 1, 2).float() / 255
    return x


def normal(x: torch.Tensor) -> torch.Tensor:
    m = torch.tensor(MEAN, device=x.device)[None, :, None, None]
    return (x - m) / torch.tensor(STD, device=x.device)[None, :, None, None]


def build(name: str = "convnext_tiny", weights: str | None = "DEFAULT") -> torch.nn.Module:
    net = getattr(torchvision.models, name)(weights=weights, **({"stochastic_depth_prob": 0.2} if "convnext" in name else {}))
    net.classifier[-1] = torch.nn.Linear(net.classifier[-1].in_features, 9)  # 8 classes and the wind
    return net


def soft_labels(wind: np.ndarray) -> np.ndarray:
    """Chance of each class when the recorded wind has an error of about 8 kt."""
    grid = np.arange(-24, 25, 2.0)
    weight = np.exp(-0.5 * (grid / WIND_ERROR) ** 2)
    classes = wind_to_class(np.maximum(0, wind[:, None] + grid[None]))
    out = np.zeros((len(wind), 8), np.float32)
    for c in range(8):
        out[:, c] = (weight * (classes == c)).sum(1)
    return out / out.sum(1, keepdims=True)


@torch.no_grad()
def predict(net: torch.nn.Module, data: np.ndarray, pick: np.ndarray, device: str, turns: int = 4) -> tuple[np.ndarray, np.ndarray]:
    net.eval()
    probs, winds = [], []
    for i in range(0, len(pick), 64):
        x = to_input(data[np.sort(pick[i : i + 64])], device)
        one = torch.ones(len(x), device=device)
        p = w = 0
        for k in range(turns):
            with torch.autocast(device, torch.float16, enabled=device == "cuda"):
                o = net(normal(views(x, one * k * math.pi / 2, one, one * 0, one * 0))).float()
            p, w = p + o[:, :8].softmax(1) / turns, w + o[:, 8] / turns
        probs.append(p.cpu().numpy())
        winds.append(w.cpu().numpy() * WIND_STD + WIND_MEAN)
    return np.concatenate(probs), np.concatenate(winds)


def scores(true: np.ndarray, probs: np.ndarray) -> dict:
    guess = probs.argmax(1)
    return {"macro_f1": round(f1_score(true, guess, average="macro"), 3), "accuracy": round(float((true == guess).mean()), 3),
            "distance": round(float(np.abs(true - guess).mean()), 3), "within_one": round(float((np.abs(true - guess) <= 1).mean()), 3)}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--index", default="index_2002-07-04_2025-10-03.csv")
    parser.add_argument("--validate", action="store_true")
    parser.add_argument("--backbone", default="convnext_tiny")
    parser.add_argument("--epochs", type=int, default=10)
    parser.add_argument("--batch", type=int, default=32)
    parser.add_argument("--lr", type=float, default=1e-4)
    parser.add_argument("--balance", type=float, default=0.5, help="0 uses classes as they come, 1 makes them equal")
    parser.add_argument("--seed", type=int, default=1)
    args = parser.parse_args()
    torch.manual_seed(args.seed)
    rng = np.random.default_rng(args.seed)
    device = "cuda" if torch.cuda.is_available() else "cpu"
    torch.backends.cudnn.benchmark = True

    rows, data = load(args.folder, args.index)
    data = np.array(data)  # in memory
    wind = np.array([float(r["wind"]) for r in rows])
    label = wind_to_class(wind)
    late = np.array([r["sid"][:4] >= "2024" for r in rows])
    train = np.flatnonzero(~late if args.validate else np.ones(len(rows), bool))
    held = np.flatnonzero(late)
    soft = torch.from_numpy(soft_labels(wind)).to(device)
    target = torch.from_numpy(((wind - WIND_MEAN) / WIND_STD).astype(np.float32)).to(device)
    count = np.bincount(label[train], minlength=8)
    chance = (1 / count[label[train]]) ** args.balance
    chance /= chance.sum()
    print(len(train), "images,", count.tolist(), "per class; held out", np.bincount(label[held], minlength=8).tolist(), flush=True)

    net = build(args.backbone).to(device).to(memory_format=torch.channels_last)
    optimizer = torch.optim.AdamW(net.parameters(), args.lr, weight_decay=0.05)
    steps = len(train) // args.batch * args.epochs
    schedule = torch.optim.lr_scheduler.OneCycleLR(optimizer, args.lr, total_steps=steps, pct_start=0.15)
    scaler = torch.amp.GradScaler(device)
    for epoch in range(args.epochs):
        net.train()
        start, total = time.time(), 0.0
        order = rng.choice(train, len(train) // args.batch * args.batch, p=chance)
        for i in range(0, len(order), args.batch):
            pick = order[i : i + args.batch]
            x = to_input(data[pick], device)
            n = len(x)
            r = lambda a, b: a + (b - a) * torch.rand(n, device=device)  # noqa: E731
            x = views(x, r(0, 2 * math.pi), r(0.9, 1.1), r(-0.06, 0.06), r(-0.06, 0.06))
            x = (x * r(0.8, 1.2)[:, None, None, None] + r(-0.06, 0.06)[:, None, None, None]).clamp(0, 1)
            with torch.autocast(device, torch.float16, enabled=device == "cuda"):
                o = net(normal(x).contiguous(memory_format=torch.channels_last))
            o = o.float()
            at = torch.from_numpy(pick).to(device)
            loss = -(soft[at] * o[:, :8].log_softmax(1)).sum(1).mean() + F.huber_loss(o[:, 8], target[at], delta=0.5) * 2
            optimizer.zero_grad(set_to_none=True)
            scaler.scale(loss).backward()
            scaler.unscale_(optimizer)
            torch.nn.utils.clip_grad_norm_(net.parameters(), 1.0)
            scaler.step(optimizer)
            scaler.update()
            schedule.step()
            total += float(loss.detach())
        note = {}
        if args.validate and (epoch % 2 == 1 or epoch == args.epochs - 1):
            p, w = predict(net, data, held, device, turns=1)
            note = scores(label[held], p) | {"wind_mae": round(float(np.abs(w - wind[held]).mean()), 1)}
        print(epoch + 1, f"loss {total / (len(order) // args.batch):.3f}", note, f"{time.time() - start:.0f}s", flush=True)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    torch.save({"backbone": args.backbone, "state": {k: v.half() if v.is_floating_point() else v for k, v in net.state_dict().items()}}, args.out)
    if args.validate:
        p, w = predict(net, data, held, device)
        np.savez(args.out.with_suffix(".npz"), probs=p, wind=w, pick=held)
        print("final with 4 turns", json.dumps(scores(label[held], p)), flush=True)


if __name__ == "__main__":
    main()
