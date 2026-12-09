"""Reproducible preprocessing pipeline for VortiCast satellite cyclone imagery."""

from __future__ import annotations

import csv
import hashlib
import json
import random
import re
import shutil
from collections import Counter, defaultdict
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from PIL import Image, ImageOps

# Controlled decompression-bomb protection (200M pixels max, safely covering valid ~130M px scans).
MAX_IMAGE_PIXELS_LIMIT = 200_000_000
Image.MAX_IMAGE_PIXELS = MAX_IMAGE_PIXELS_LIMIT

TARGET_SIZE = (224, 224)
SATELLITE_CLASSES = ("T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8")

_YEAR_RE = re.compile(r"(19\d{2}|20\d{2})")
_DATE_PREFIX_NAME_RE = re.compile(r"^\d{2}-\d{2}-(19\d{2}|20\d{2})-([A-Za-z0-9_-]+)$")
_ISO_DATE_UTC_ID_RE = re.compile(r"^(19\d{2}|20\d{2})-\d{2}-\d{2}-\d{4}UTC-([A-Za-z0-9_-]+)$", re.IGNORECASE)
_MMDD_HHMMZ_ID_RE = re.compile(r"^\d{2}-\d{2}-\d{4}z-([A-Za-z0-9_-]+)$", re.IGNORECASE)
_NAME_MMDD_HHMMZ_RE = re.compile(r"^([A-Za-z][A-Za-z0-9_-]*?)-\d{2}-\d{2}-\d{4}z$", re.IGNORECASE)
_TS_NAME_RE = re.compile(r"^(?:TS|TD|TY|ST|HU|Cyclone)_([A-Za-z0-9]+)(?:_|$)", re.IGNORECASE)
_TD_PREFIX_RE = re.compile(r"^TD([A-Za-z]{3,})\d*$", re.IGNORECASE)
_TIMESTAMP_ONLY_RE = re.compile(r"^\d{2,4}[-_]\d{2}[-_]\d{2,4}(?:[-_]\d{4}[zZ]?)?$")


@dataclass(frozen=True)
class SatelliteRecord:
    original_path: Path
    class_label: str
    sha256: str
    storm_name: str
    storm_year: str
    identity_confidence: str  # HIGH | MEDIUM | UNRESOLVED


def compute_file_sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def parse_storm_identity(filename: str) -> tuple[str, str, str]:
    """Extract (storm_name, storm_year, confidence) without inventing missing metadata."""
    stem = Path(filename).stem.strip()
    if not stem or _TIMESTAMP_ONLY_RE.match(stem):
        return "UNRESOLVED", "UNKNOWN", "UNRESOLVED"

    # 1987-05-26-2001UTC-01L
    m = _ISO_DATE_UTC_ID_RE.match(stem)
    if m:
        return m.group(2), m.group(1), "HIGH"

    # 07-09-1985-Guillermo
    m = _DATE_PREFIX_NAME_RE.match(stem)
    if m:
        return m.group(2), m.group(1), "HIGH"

    # 08-21-1500z-TD17L
    m = _MMDD_HHMMZ_ID_RE.match(stem)
    if m:
        return m.group(1), "UNKNOWN", "MEDIUM"

    # Jane-04-10-0835z / Idylle-04-12-0955z (only when no 4-digit year is embedded)
    if not _YEAR_RE.search(stem):
        m = _NAME_MMDD_HHMMZ_RE.match(stem)
        if m:
            return m.group(1), "UNKNOWN", "MEDIUM"

    year_match = _YEAR_RE.search(stem)
    year = year_match.group(1) if year_match else "UNKNOWN"

    # TS_Sepat_28_aug_0020Z / Cyclone_05B
    m = _TS_NAME_RE.match(stem)
    if m:
        return m.group(1), year, "HIGH" if year != "UNKNOWN" else "MEDIUM"

    # TDIneng03
    m = _TD_PREFIX_RE.match(stem)
    if m:
        return m.group(1), year, "HIGH" if year != "UNKNOWN" else "MEDIUM"

    # 2000_Sri_Lanka_Cyclone
    if year_match and year_match.start() == 0:
        rest = stem[year_match.end():].strip("_- ")
        if rest:
            return rest, year, "HIGH"
        return "UNRESOLVED", year, "UNRESOLVED"

    # Standard Name_YYYY-... or ID_Month_DD_YYYY_HHMMZ
    if "_" in stem:
        first_token = stem.split("_", 1)[0].strip()
        if first_token and not _YEAR_RE.fullmatch(first_token) and not _TIMESTAMP_ONLY_RE.match(first_token):
            return first_token, year, "HIGH" if year != "UNKNOWN" else "MEDIUM"

    # HurricaneKenna2002
    if year_match:
        prefix = stem[: year_match.start()].strip("_- ")
        if prefix:
            return prefix, year, "HIGH"

    return "UNRESOLVED", "UNKNOWN", "UNRESOLVED"


def storm_group_key(rec: SatelliteRecord) -> str:
    if rec.identity_confidence == "UNRESOLVED":
        return "UNRESOLVED__MANUAL_REVIEW"
    return f"{rec.storm_name}__{rec.storm_year}"


def preprocess_and_save_image(
    src_path: Path,
    dst_path: Path,
    target_size: tuple[int, int] = TARGET_SIZE,
    max_pixels: int = MAX_IMAGE_PIXELS_LIMIT,
) -> tuple[tuple[int, int], tuple[int, int]]:
    """Validate pixel budget, decode image, convert to RGB, aspect-ratio-preserving pad, save PNG."""
    dst_path.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(src_path) as img:
        orig_size = img.size
        if orig_size[0] * orig_size[1] > max_pixels:
            raise ValueError(
                f"Image pixel count {orig_size[0] * orig_size[1]} exceeds limit {max_pixels}."
            )
        rgb = img.convert("RGB")
        padded = ImageOps.pad(
            rgb,
            target_size,
            method=Image.Resampling.LANCZOS,
            color=(0, 0, 0),
        )
        padded.save(dst_path, format="PNG")
    return orig_size, target_size


def assign_storm_aware_splits(
    records: list[SatelliteRecord],
    train_ratio: float = 0.70,
    val_ratio: float = 0.15,
    seed: int = 42,
) -> dict[str, str]:
    """Group-aware stratified splitting keeping every storm group in a single split."""
    groups: dict[str, list[SatelliteRecord]] = defaultdict(list)
    for rec in records:
        groups[storm_group_key(rec)].append(rec)

    rng = random.Random(seed)
    group_keys = sorted(groups.keys())
    rng.shuffle(group_keys)
    # Process rarer classes / larger groups first to preserve rare-class representation
    class_totals = Counter(r.class_label for r in records)
    group_keys.sort(
        key=lambda k: (min(class_totals[r.class_label] for r in groups[k]), -len(groups[k]))
    )

    ratios = {"train": train_ratio, "validation": val_ratio, "test": max(0.0, 1.0 - train_ratio - val_ratio)}
    total_images = len(records)
    split_totals: Counter[str] = Counter()
    split_class_counts: dict[str, Counter[str]] = {s: Counter() for s in ratios}
    split_by_group: dict[str, str] = {}

    for key in group_keys:
        grp = groups[key]
        grp_classes = Counter(r.class_label for r in grp)
        best_split = "train"
        best_score = float("inf")

        for split in ("train", "validation", "test"):
            target_total = max(1.0, total_images * ratios[split])
            total_fill = (split_totals[split] + len(grp)) / target_total
            class_fill = 0.0
            for cls, cnt in grp_classes.items():
                target_cls = max(1.0, class_totals[cls] * ratios[split])
                class_fill += (split_class_counts[split][cls] + cnt) / target_cls
            score = class_fill * 2.0 + total_fill
            if score < best_score:
                best_score = score
                best_split = split

        split_by_group[key] = best_split
        split_totals[best_split] += len(grp)
        for cls, cnt in grp_classes.items():
            split_class_counts[best_split][cls] += cnt

    # Conservative isolation: if a MEDIUM-confidence group (unknown year) shares a storm_name
    # with any HIGH-confidence group, pin it to that HIGH-confidence group's split.
    high_split_by_name: dict[str, str] = {}
    for rec in records:
        if rec.identity_confidence == "HIGH":
            high_split_by_name.setdefault(rec.storm_name.lower(), split_by_group[storm_group_key(rec)])
    for key, grp in groups.items():
        if grp[0].identity_confidence == "MEDIUM":
            pinned = high_split_by_name.get(grp[0].storm_name.lower())
            if pinned:
                split_by_group[key] = pinned

    return split_by_group


def compute_class_weights(train_counts: dict[str, int], classes: tuple[str, ...] = SATELLITE_CLASSES) -> dict[str, float]:
    """Compute balanced inverse-frequency class weights from training split counts only."""
    total = sum(train_counts.get(c, 0) for c in classes)
    present_classes = sum(1 for c in classes if train_counts.get(c, 0) > 0)
    if total == 0 or present_classes == 0:
        return {c: 0.0 for c in classes}
    weights: dict[str, float] = {}
    for c in classes:
        cnt = train_counts.get(c, 0)
        weights[c] = round(total / (present_classes * cnt), 4) if cnt > 0 else 0.0
    return weights


def run_satellite_preprocessing(
    raw_dir: Path,
    processed_dir: Path,
    seed: int = 42,
) -> dict[str, Any]:
    """Run the full reproducible satellite preprocessing pipeline."""
    classes = tuple(sorted([d.name for d in raw_dir.iterdir() if d.is_dir()]))
    if not classes:
        raise ValueError(f"No class directories found in {raw_dir}")

    # Clean previous split outputs to prevent stale images
    for split in ("train", "validation", "test"):
        split_dir = processed_dir / split
        if split_dir.exists():
            shutil.rmtree(split_dir)
        for cls in classes:
            (split_dir / cls).mkdir(parents=True, exist_ok=True)

    all_files: list[tuple[str, Path]] = []
    for cls in classes:
        for f in sorted((raw_dir / cls).rglob("*")):
            if f.is_file():
                all_files.append((cls, f))

    by_hash: dict[str, list[tuple[str, Path]]] = defaultdict(list)
    for cls, f in all_files:
        by_hash[compute_file_sha256(f)].append((cls, f))

    manifest_rows: list[dict[str, Any]] = []
    eligible_records: list[SatelliteRecord] = []
    excluded_reasons: Counter[str] = Counter()
    ambiguous_conflicts: list[dict[str, Any]] = []
    unresolved_files: list[str] = []

    for sha, entries in sorted(by_hash.items(), key=lambda kv: str(kv[1][0][1])):
        distinct_classes = sorted({cls for cls, _ in entries})
        if len(distinct_classes) > 1:
            ambiguous_conflicts.append({
                "sha256": sha,
                "classes": distinct_classes,
                "files": [str(f) for _, f in entries],
            })
            for cls, f in entries:
                storm_name, storm_year, conf = parse_storm_identity(f.name)
                manifest_rows.append({
                    "original_path": str(f),
                    "processed_path": "",
                    "original_class": cls,
                    "storm_name": storm_name,
                    "storm_year": storm_year,
                    "identity_confidence": conf,
                    "orig_width": "",
                    "orig_height": "",
                    "proc_width": "",
                    "proc_height": "",
                    "sha256": sha,
                    "duplicate_status": "CROSS_CLASS_DUPLICATE",
                    "dataset_split": "EXCLUDED",
                    "processing_status": "EXCLUDED",
                    "exclusion_reason": "AMBIGUOUS_CONFLICTING_LABEL",
                })
                excluded_reasons["AMBIGUOUS_CONFLICTING_LABEL"] += 1
            continue

        for idx, (cls, f) in enumerate(entries):
            storm_name, storm_year, conf = parse_storm_identity(f.name)
            if conf == "UNRESOLVED":
                unresolved_files.append(f"{cls}/{f.name}")
            if idx > 0:
                manifest_rows.append({
                    "original_path": str(f),
                    "processed_path": "",
                    "original_class": cls,
                    "storm_name": storm_name,
                    "storm_year": storm_year,
                    "identity_confidence": conf,
                    "orig_width": "",
                    "orig_height": "",
                    "proc_width": "",
                    "proc_height": "",
                    "sha256": sha,
                    "duplicate_status": "SAME_CLASS_DUPLICATE",
                    "dataset_split": "EXCLUDED",
                    "processing_status": "EXCLUDED",
                    "exclusion_reason": "EXACT_DUPLICATE_SAME_CLASS",
                })
                excluded_reasons["EXACT_DUPLICATE_SAME_CLASS"] += 1
            else:
                eligible_records.append(SatelliteRecord(
                    original_path=f,
                    class_label=cls,
                    sha256=sha,
                    storm_name=storm_name,
                    storm_year=storm_year,
                    identity_confidence=conf,
                ))

    split_by_group = assign_storm_aware_splits(eligible_records, seed=seed)

    split_counts: Counter[str] = Counter()
    split_class_counts: dict[str, Counter[str]] = {s: Counter() for s in ("train", "validation", "test")}
    storms_by_split: dict[str, set[str]] = {s: set() for s in ("train", "validation", "test")}

    for rec in eligible_records:
        gkey = storm_group_key(rec)
        split = split_by_group[gkey]
        out_name = f"{rec.original_path.stem}_{rec.sha256[:8]}.png"
        dst_path = processed_dir / split / rec.class_label / out_name
        try:
            orig_size, proc_size = preprocess_and_save_image(rec.original_path, dst_path)
        except Exception as exc:
            manifest_rows.append({
                "original_path": str(rec.original_path),
                "processed_path": "",
                "original_class": rec.class_label,
                "storm_name": rec.storm_name,
                "storm_year": rec.storm_year,
                "identity_confidence": rec.identity_confidence,
                "orig_width": "",
                "orig_height": "",
                "proc_width": "",
                "proc_height": "",
                "sha256": rec.sha256,
                "duplicate_status": "UNIQUE",
                "dataset_split": "EXCLUDED",
                "processing_status": "FAILED",
                "exclusion_reason": f"IMAGE_DECODE_OR_SIZE_ERROR: {exc}",
            })
            excluded_reasons["IMAGE_DECODE_OR_SIZE_ERROR"] += 1
            continue

        split_counts[split] += 1
        split_class_counts[split][rec.class_label] += 1
        storms_by_split[split].add(gkey)
        manifest_rows.append({
            "original_path": str(rec.original_path),
            "processed_path": str(dst_path),
            "original_class": rec.class_label,
            "storm_name": rec.storm_name,
            "storm_year": rec.storm_year,
            "identity_confidence": rec.identity_confidence,
            "orig_width": orig_size[0],
            "orig_height": orig_size[1],
            "proc_width": proc_size[0],
            "proc_height": proc_size[1],
            "sha256": rec.sha256,
            "duplicate_status": "UNIQUE",
            "dataset_split": split,
            "processing_status": "PROCESSED",
            "exclusion_reason": "",
        })

    manifest_path = processed_dir / "satellite_manifest.csv"
    fieldnames = [
        "original_path",
        "processed_path",
        "original_class",
        "storm_name",
        "storm_year",
        "identity_confidence",
        "orig_width",
        "orig_height",
        "proc_width",
        "proc_height",
        "sha256",
        "duplicate_status",
        "dataset_split",
        "processing_status",
        "exclusion_reason",
    ]
    with manifest_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(manifest_rows)

    class_weights = compute_class_weights(dict(split_class_counts["train"]), classes=classes)
    dist_path = processed_dir / "class_distribution.csv"
    with dist_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(
            f,
            fieldnames=["class_label", "train", "validation", "test", "total_processed", "train_class_weight"],
        )
        writer.writeheader()
        for cls in classes:
            tr = split_class_counts["train"][cls]
            va = split_class_counts["validation"][cls]
            te = split_class_counts["test"][cls]
            writer.writerow({
                "class_label": cls,
                "train": tr,
                "validation": va,
                "test": te,
                "total_processed": tr + va + te,
                "train_class_weight": class_weights.get(cls, 0.0),
            })

    confidence_counts = Counter(r["identity_confidence"] for r in manifest_rows)
    summary = {
        "raw_image_count": len(all_files),
        "processed_image_count": sum(split_counts.values()),
        "excluded_image_count": sum(excluded_reasons.values()),
        "excluded_reasons": dict(excluded_reasons),
        "identity_confidence_counts": dict(confidence_counts),
        "unresolved_identity_count": len(unresolved_files),
        "unresolved_identity_files": unresolved_files,
        "ambiguous_cross_class_duplicates": ambiguous_conflicts,
        "split_image_counts": dict(split_counts),
        "split_storm_counts": {k: len(v) for k, v in storms_by_split.items()},
        "train_class_weights": class_weights,
        "target_size": list(TARGET_SIZE),
        "max_image_pixels_limit": MAX_IMAGE_PIXELS_LIMIT,
        "random_seed": seed,
    }
    (processed_dir / "preprocessing_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")

    report_lines = [
        "# VortiCast Satellite Dataset Preprocessing Report (Phase 1.2)",
        "",
        f"- **Original images**: {summary['raw_image_count']}",
        f"- **Processed images**: {summary['processed_image_count']}",
        f"- **Excluded images**: {summary['excluded_image_count']} ({summary['excluded_reasons']})",
        f"- **Identity confidence**: {summary['identity_confidence_counts']}",
        f"- **Unresolved storm identities**: {summary['unresolved_identity_count']}",
        f"- **Split image counts**: {summary['split_image_counts']}",
        f"- **Split storm counts**: {summary['split_storm_counts']}",
        f"- **Output format**: RGB PNG, {TARGET_SIZE[0]}x{TARGET_SIZE[1]} (aspect-ratio-preserving pad)",
        f"- **Max pixel limit**: {MAX_IMAGE_PIXELS_LIMIT}",
        f"- **Random seed**: {seed}",
    ]
    (processed_dir / "SATELLITE_PREPROCESSING_REPORT.md").write_text("\n".join(report_lines) + "\n", encoding="utf-8")

    return summary


if __name__ == "__main__":
    summary = run_satellite_preprocessing(
        raw_dir=Path("ml/datasets/raw/satellite"),
        processed_dir=Path("ml/datasets/processed/satellite"),
        seed=42,
    )
    print(json.dumps(summary, indent=2))
