#!/usr/bin/env python3
"""Train the live-feed T-number model on the colour and the infrared image of the same satellite pass.

    python -m src.training.satellite_live.train_infrared images_dir out.pt --validate   # storms from 2024 on are held out
    python -m src.training.satellite_live.train_infrared images_dir out.pt --seed 1     # all training storms

The first three channels are the colour image, the last three the infrared image as NASA GIBS colours it.
Rules: ml/evaluation_reports/satellite_live/pass_mark_infrared.md
"""

import argparse
import csv
import json
import math
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
import torch
import torch.nn.functional as F
from PIL import Image

from src.preprocessing.tcir_preprocessor import wind_to_class
from src.training.satellite_live import train as colour

IR_MEAN, IR_STD = (0.55, 0.42, 0.52), (0.28, 0.24, 0.14)
SIDE = colour.SIDE


def load_infrared(folder: Path, index: str, rows: list[dict]) -> np.ndarray:
    """Pixels in the order of `rows`, black where there is no infrared image."""
    cache = folder / (Path(index).stem + f"_infrared_{len(rows)}.npy")
    if not cache.exists():
        def read(r: dict) -> np.ndarray:
            file = folder / "infrared" / (Path(r["file"]).stem + ".png")
            if not file.exists():
                return np.zeros((SIDE, SIDE, 3), np.uint8)
            a = np.asarray(Image.open(file).convert("RGBA"))
            return a[..., :3] * (a[..., 3:] > 127)

        part = cache.with_suffix(".part")
        data = np.lib.format.open_memmap(part, "w+", np.uint8, (len(rows), SIDE, SIDE, 3))
        with ThreadPoolExecutor(6) as pool:
            for i, a in enumerate(pool.map(read, rows)):
                data[i] = a[::-1] if float(rows[i]["lat"]) < 0 else a
        data.flush()
        part.rename(cache)
    return np.load(cache, mmap_mode="r")


def normal(x: torch.Tensor) -> torch.Tensor:
    m = torch.tensor((*colour.MEAN, *IR_MEAN), device=x.device)[None, :, None, None]
    return (x - m) / torch.tensor((*colour.STD, *IR_STD), device=x.device)[None, :, None, None]


def build(name: str, pretrained: bool = True) -> torch.nn.Module:
    net = colour.build(name, "DEFAULT" if pretrained else None)
    old = net.features[0][0]
    new = torch.nn.Conv2d(6, old.out_channels, old.kernel_size, old.stride, old.padding)
    with torch.no_grad():  # both halves start from the ImageNet filters
        new.weight.copy_(torch.cat([old.weight, old.weight], 1) / 2)
        new.bias.copy_(old.bias)
    net.features[0][0] = new
    return net


class Images:
    def __init__(self, a: np.ndarray, b: np.ndarray) -> None:
        self.a, self.b = a, b

    def batch(self, pick: np.ndarray) -> torch.Tensor:
        order = np.argsort(pick)
        back = np.argsort(order)
        x = np.concatenate([self.a[pick[order]], self.b[pick[order]]], 3)[back]
        return torch.from_numpy(x).pin_memory() if torch.cuda.is_available() else torch.from_numpy(x)


class WithNight(Images):
    """The day images, followed by night images, which have no colour half and are read from their files."""

    def __init__(self, day: Images, files: list[Path], south: np.ndarray) -> None:
        super().__init__(day.a, day.b)
        self.files, self.south = files, south

    def batch(self, pick: np.ndarray) -> torch.Tensor:
        x = np.zeros((len(pick), SIDE, SIDE, 6), np.uint8)
        for i, k in enumerate(pick):
            if k < len(self.a):
                x[i, ..., :3], x[i, ..., 3:] = self.a[k], self.b[k]
            else:
                x[i, ..., 3:] = night_image(self.files[k - len(self.a)], self.south[k - len(self.a)])[0]
        return torch.from_numpy(x).pin_memory() if torch.cuda.is_available() else torch.from_numpy(x)


def night_image(file: Path, south: bool) -> tuple[np.ndarray, bool]:
    """Pixels, and whether the storm is in view: few gaps in the middle 11 degrees and none at its centre."""
    with Image.open(file) as opened:
        a = np.asarray(opened.convert("RGBA").resize((SIDE, SIDE), Image.Resampling.NEAREST))
    seen = a[..., 3] > 127
    edge = round(SIDE * (1 - 5.5 / 7.7) / 2)
    view = seen[edge:-edge, edge:-edge]
    n = len(view)
    middle = slice(3 * n // 8, 5 * n // 8)
    pixels = a[..., :3] * seen[..., None]
    return pixels[::-1] if south else pixels, bool(view.mean() > 0.85 and view[middle, middle].mean() > 0.98)


def load_night(folder: Path, names: list[str]) -> list[dict]:
    """Rows of the night images in which the storm is in view."""
    rows = []
    for name in names:
        with (folder / name).open(encoding="utf-8", newline="") as f:
            rows += [r for r in csv.DictReader(f) if (folder / "night" / (Path(r["file"]).stem + ".png")).exists()]
    for r in rows:
        r["path"] = folder / "night" / (Path(r["file"]).stem + ".png")
    with ThreadPoolExecutor(10) as pool:
        good = list(pool.map(lambda r: night_image(r["path"], False)[1], rows))
    return [r for r, ok in zip(rows, good) if ok]


@torch.no_grad()
def predict(
    net: torch.nn.Module, data: Images, pick: np.ndarray, device: str, turns: int = 4, batch: int = 48,
) -> tuple[np.ndarray, np.ndarray]:
    net.eval()
    probs, winds = [], []
    with ThreadPoolExecutor(3) as pool:
        for x in pool.map(data.batch, [pick[i : i + batch] for i in range(0, len(pick), batch)]):
            x = x.to(device).permute(0, 3, 1, 2).float() / 255
            one = torch.ones(len(x), device=device)
            p = w = 0
            for k in range(turns):
                with torch.autocast(device, torch.float16, enabled=device == "cuda"):
                    o = net(normal(colour.views(x, one * k * math.pi / 2, one, one * 0, one * 0))).float()
                p, w = p + o[:, :8].softmax(1) / turns, w + o[:, 8] / turns
            probs.append(p.cpu().numpy())
            winds.append(w.cpu().numpy() * colour.WIND_STD + colour.WIND_MEAN)
    return np.concatenate(probs), np.concatenate(winds)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--index", default="index_2002-07-04_2025-10-03.csv")
    parser.add_argument("--validate", action="store_true")
    parser.add_argument("--backbone", default="convnext_tiny")
    parser.add_argument("--epochs", type=int, default=14)
    parser.add_argument("--batch", type=int, default=32)
    parser.add_argument("--lr", type=float, default=1e-4)
    parser.add_argument("--balance", type=float, default=0.5)
    parser.add_argument("--drop", type=float, default=0.1, help="share of training images that lose one of the two pictures")
    parser.add_argument("--patience", type=int, default=0, help="with --validate: stop after this many epochs without a lower "
                        "mean class distance, and keep the best epoch")
    parser.add_argument("--stop-after", type=int, default=0, help="end after this epoch without changing the schedule")
    parser.add_argument("--fold", type=int, help="0, 1 or 2: with --validate, hold out this third of the storms instead")
    parser.add_argument("--night", nargs="+", default=[], help="lists of night images to learn from as well")
    parser.add_argument("--seed", type=int, default=1)
    args = parser.parse_args()
    torch.manual_seed(args.seed)
    rng = np.random.default_rng(args.seed)
    device = "cuda" if torch.cuda.is_available() else "cpu"
    torch.backends.cudnn.benchmark = True

    rows, first = colour.load(args.folder, args.index)
    data = Images(first, load_infrared(args.folder, args.index, rows))
    wind = np.array([float(r["wind"]) for r in rows])
    label = wind_to_class(wind)
    late = np.array([r["sid"][:4] >= "2024" for r in rows])
    if args.fold is not None:
        storms = np.array(sorted({r["sid"] for r in rows}))
        part = dict(zip(np.random.default_rng(0).permutation(storms).tolist(), np.arange(len(storms)) % 3))
        late = np.array([part[r["sid"]] == args.fold for r in rows])
    train = np.flatnonzero(~late if args.validate else np.ones(len(rows), bool))
    held = np.flatnonzero(late)
    soft = torch.from_numpy(colour.soft_labels(wind)).to(device)
    target = torch.from_numpy(((wind - colour.WIND_MEAN) / colour.WIND_STD).astype(np.float32)).to(device)
    chance = (1 / np.bincount(label[train], minlength=8)[label[train]]) ** args.balance
    chance /= chance.sum()

    if args.night:
        extra = load_night(args.folder, args.night)
        held_storms = {rows[i]["sid"] for i in held} if args.validate else set()
        dark = np.array([float(r["wind"]) for r in extra])
        use = np.array([r["sid"] not in held_storms for r in extra])
        data = WithNight(data, [r["path"] for r in extra], np.array([float(r["lat"]) < 0 for r in extra]))
        group = wind_to_class(dark)
        weight = np.where(use, (1 / np.maximum(np.bincount(group[use], minlength=8), 1)[group]) ** args.balance, 0)
        train = np.concatenate([train, len(rows) + np.arange(len(extra))])
        chance = np.concatenate([chance / 2, weight / weight.sum() / 2])  # as many night as day images
        soft = torch.cat([soft, torch.from_numpy(colour.soft_labels(dark)).to(device)])
        target = torch.cat([target, torch.from_numpy(((dark - colour.WIND_MEAN) / colour.WIND_STD).astype(np.float32)).to(device)])
        print("night images", len(extra), "used", int(use.sum()), flush=True)

    net = build(args.backbone).to(device).to(memory_format=torch.channels_last)
    optimizer = torch.optim.AdamW(net.parameters(), args.lr, weight_decay=0.05)
    per_epoch = (len(train) - (len(extra) if args.night else 0)) * (2 if args.night else 1) // args.batch
    schedule = torch.optim.lr_scheduler.OneCycleLR(optimizer, args.lr, total_steps=per_epoch * args.epochs, pct_start=0.15)
    scaler = torch.amp.GradScaler(device)
    pool = ThreadPoolExecutor(6 if args.night else 4)
    best, best_epoch, best_state = math.inf, 0, None
    for epoch in range(args.epochs):
        net.train()
        start, total = time.time(), 0.0
        picks = rng.choice(train, per_epoch * args.batch, p=chance).reshape(-1, args.batch)
        waiting = [pool.submit(data.batch, p) for p in picks[:8]]
        for i, pick in enumerate(picks):
            x = waiting.pop(0).result().to(device, non_blocking=True).permute(0, 3, 1, 2).float() / 255
            if i + 8 < len(picks):
                waiting.append(pool.submit(data.batch, picks[i + 8]))
            n = len(x)
            r = lambda a, b: a + (b - a) * torch.rand(n, device=device)  # noqa: E731
            x = colour.views(x, r(0, 2 * math.pi), r(0.9, 1.1), r(-0.06, 0.06), r(-0.06, 0.06))
            seen = (x[:, :3] * r(0.8, 1.2)[:, None, None, None] + r(-0.06, 0.06)[:, None, None, None]).clamp(0, 1)
            lost = torch.rand(n, device=device)
            seen = seen * (lost > args.drop / 2)[:, None, None, None]
            heat = x[:, 3:] * (lost < 1 - args.drop / 2)[:, None, None, None]
            x = normal(torch.cat([seen, heat], 1)).contiguous(memory_format=torch.channels_last)
            with torch.autocast(device, torch.float16, enabled=device == "cuda"):
                o = net(x)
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
        if args.validate and (args.patience or epoch % 2 == 1 or epoch == args.epochs - 1):
            p, w = predict(net, data, held, device, turns=1)
            note = colour.scores(label[held], p) | {"wind_mae": round(float(np.abs(w - wind[held]).mean()), 1)}
        print(epoch + 1, f"loss {total / per_epoch:.3f}", note, f"{time.time() - start:.0f}s", flush=True)
        if note and args.patience:
            if note["distance"] < best:
                best, best_epoch = note["distance"], epoch + 1
                best_state = {k: v.detach().cpu().clone() for k, v in net.state_dict().items()}
            elif epoch + 1 - best_epoch >= args.patience:
                print("stopped early", flush=True)
                break
        if epoch + 1 == args.stop_after:
            break
    if best_state is not None:
        net.load_state_dict(best_state)
        print("best epoch", best_epoch, flush=True)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    torch.save({"backbone": args.backbone, "channels": 6,
                "state": {k: v.half() if v.is_floating_point() else v for k, v in net.state_dict().items()}}, args.out)
    if args.validate:
        p, w = predict(net, data, held, device)
        np.savez(args.out.with_suffix(".npz"), probs=p, wind=w, pick=held)
        print("final with 4 turns", json.dumps(colour.scores(label[held], p)), "wind", round(float(np.abs(w - wind[held]).mean()), 2), flush=True)


if __name__ == "__main__":
    main()
