#!/usr/bin/env python3
"""Compare the live-image T-number model with the served ensemble on NASA images of the live feed's kind.

    python -m src.evaluation.satellite_live_test images_dir index.csv report.json --old a.pt b.pt c.pt --new d.pt ...
        [--sid-from 2024]

Rules: ml/evaluation_reports/satellite_live/pass_mark.md
"""

import argparse
import io
import json
from pathlib import Path

import numpy as np
import torch
from PIL import Image

from src.preprocessing.tcir_preprocessor import wind_to_class
from src.training.satellite_live.train import MEAN, STD, build, load, predict, scores


def old_probs(paths: list[Path], images: Path, rows: list[dict], device: str) -> np.ndarray:
    """The served ensemble, with images cut, sized and prepared as the live feed and the app do it."""
    import torchvision

    nets = []
    for path in paths:
        saved = torch.load(path, map_location="cpu", weights_only=False)
        state = saved.get("model_state_dict", saved)
        net = torchvision.models.efficientnet_b0()
        net.classifier[1] = torch.nn.Linear(net.classifier[1].in_features, 8)
        net.load_state_dict({k.removeprefix("backbone.").removeprefix("model."): v for k, v in state.items()})
        nets.append(net.eval().to(device))
    mean, std = (torch.tensor(v)[:, None, None] for v in (MEAN, STD))

    def read(row: dict) -> torch.Tensor:
        image = Image.open(images / row["file"]).convert("RGB")
        edge = round(image.width * (1 - 5.5 / 7.7) / 2)
        buffer = io.BytesIO()
        image.crop((edge, edge, image.width - edge, image.height - edge)).resize((448, 448), Image.Resampling.BICUBIC).save(buffer, "JPEG", quality=95)
        small = Image.open(buffer).convert("RGB").resize((224, 224), Image.Resampling.LANCZOS)
        return (torch.from_numpy(np.array(small)).permute(2, 0, 1).float() / 255 - mean) / std

    out = []
    with torch.no_grad():
        for i in range(0, len(rows), 64):
            x = torch.stack([read(r) for r in rows[i : i + 64]]).to(device)
            out.append(torch.stack([n(x).softmax(1) for n in nets]).mean(0).cpu().numpy())
    return np.concatenate(out)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("index")
    parser.add_argument("report", type=Path)
    parser.add_argument("--old", type=Path, nargs="+", required=True)
    parser.add_argument("--new", type=Path, nargs="+", required=True)
    parser.add_argument("--sid-from", default="0")
    args = parser.parse_args()
    device = "cuda" if torch.cuda.is_available() else "cpu"

    rows, data = load(args.folder, args.index)
    pick = np.array([i for i, r in enumerate(rows) if r["sid"] >= args.sid_from])
    chosen = [rows[i] for i in pick]
    true = wind_to_class(np.array([float(r["wind"]) for r in chosen]))
    wind = np.array([float(r["wind"]) for r in chosen])
    sid = np.array([r["sid"] for r in chosen])
    probs = {"served": old_probs(args.old, args.folder / "images", chosen, device)}
    parts = []
    for path in args.new:
        saved = torch.load(path, map_location="cpu", weights_only=True)
        net = build(saved["backbone"], None)
        net.load_state_dict({k: v.float() if v.is_floating_point() else v for k, v in saved["state"].items()})
        parts.append(predict(net.to(device), data, pick, device))
    probs["live"] = np.mean([p for p, _ in parts], axis=0)
    wind_error = np.abs(np.mean([w for _, w in parts], axis=0) - wind)

    report: dict = {"images": len(pick), "storms": len(set(sid)), "per_class": np.bincount(true, minlength=8).tolist()}
    for name, p in probs.items():
        report[name] = scores(true, p)
    report["live_wind_mae_kts"] = round(float(wind_error.mean()), 1)
    report["always_most_common_class"] = scores(true, np.eye(8)[np.full(len(true), np.bincount(true).argmax())])
    storms, where = np.unique(sid, return_inverse=True)
    gap = np.abs(probs["live"].argmax(1) - true) - np.abs(probs["served"].argmax(1) - true)
    total, count = np.bincount(where, gap), np.bincount(where)
    draw = np.random.default_rng(0).integers(0, len(storms), (5000, len(storms)))
    report["distance_change_95"] = [round(float(v), 3) for v in np.percentile(total[draw].sum(1) / count[draw].sum(1), [2.5, 97.5])]
    top, guess = probs["live"].max(1), probs["live"].argmax(1)
    report["live_confidence"] = {
        f"{a:.1f}-{b:.1f}": {"images": int(m.sum()), "stated": round(float(top[m].mean()), 2), "right": round(float((guess == true)[m].mean()), 2)}
        for a, b in ((0, .4), (.4, .5), (.5, .6), (.6, .8), (.8, 1.01)) if (m := (top >= a) & (top < b)).any()}
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
