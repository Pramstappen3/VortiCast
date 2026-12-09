"""Automated tests for the VortiCast satellite image preprocessing pipeline (Phase 1.1)."""

import csv
import json
from pathlib import Path

import pytest
from PIL import Image

from src.preprocessing.satellite_preprocessor import (
    compute_class_weights,
    parse_storm_identity,
    preprocess_and_save_image,
    run_satellite_preprocessing,
)


def _create_image(path: Path, size: tuple[int, int], mode: str = "RGB", color: tuple[int, ...] | int = (10, 20, 30)) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img = Image.new(mode, size, color=color)
    img.save(path)


def test_parse_storm_identity_patterns() -> None:
    assert parse_storm_identity("Allen_1980-08-07_1600Z.png") == ("Allen", "1980", "HIGH")
    assert parse_storm_identity("07-09-1985-Guillermo.png") == ("Guillermo", "1985", "HIGH")
    assert parse_storm_identity("01A_1984-05-27_0436Z.jpg") == ("01A", "1984", "HIGH")
    assert parse_storm_identity("1987-05-26-2001UTC-01L.jpg") == ("01L", "1987", "HIGH")
    assert parse_storm_identity("2000_Sri_Lanka_Cyclone.jpg") == ("Sri_Lanka_Cyclone", "2000", "HIGH")
    assert parse_storm_identity("TDIneng03.jpg") == ("Ineng", "UNKNOWN", "MEDIUM")
    assert parse_storm_identity("08-21-1500z-TD17L.png") == ("TD17L", "UNKNOWN", "MEDIUM")
    assert parse_storm_identity("Jane-04-10-0835z.png") == ("Jane", "UNKNOWN", "MEDIUM")
    assert parse_storm_identity("TS_Sepat_28_aug_0020Z.jpg") == ("Sepat", "UNKNOWN", "MEDIUM")
    assert parse_storm_identity("Cyclone_05B.jpg") == ("05B", "UNKNOWN", "MEDIUM")
    # Timestamp-only or unparseable names must be UNRESOLVED, never treated as a storm name
    assert parse_storm_identity("1985-04-10-0835z.png") == ("UNRESOLVED", "UNKNOWN", "UNRESOLVED")
    assert parse_storm_identity("unknown_sample.png") == ("unknown", "UNKNOWN", "MEDIUM")


def test_rgb_conversion_and_large_image_safety(tmp_path: Path) -> None:
    src = tmp_path / "gray.png"
    dst = tmp_path / "out.png"
    _create_image(src, (400, 200), mode="L", color=128)

    orig_size, proc_size = preprocess_and_save_image(src, dst)
    assert orig_size == (400, 200)
    assert proc_size == (224, 224)
    with Image.open(dst) as out:
        assert out.mode == "RGB"
        assert out.size == (224, 224)

    # Exceeding max_pixels must fail safely
    with pytest.raises(ValueError, match="exceeds limit"):
        preprocess_and_save_image(src, tmp_path / "blocked.png", max_pixels=1000)


def test_duplicate_detection_storm_splitting_stratification_and_reproducibility(tmp_path: Path) -> None:
    raw = tmp_path / "raw"
    # 4 distinct T8 storms to verify group-aware stratification preserves rare class in test
    for i, name in enumerate(["Allen", "Andrew", "David", "Gilbert"]):
        _create_image(raw / "T8" / f"{name}_{1980 + i}-08-07_1600Z.png", (100, 100), color=(i, 20, 30))
    # Multi-image storm Alpha_2001 in T2
    _create_image(raw / "T2" / "Alpha_2001-01-01_0000Z.png", (100, 100), color=(1, 2, 3))
    _create_image(raw / "T2" / "Alpha_2001-01-01_0600Z.png", (100, 100), color=(4, 5, 6))
    # Same-class exact duplicate
    _create_image(raw / "T2" / "Alpha_2001-01-01_1200Z.png", (100, 100), color=(4, 5, 6))
    # Cross-class conflicting duplicate (must exclude both)
    _create_image(raw / "T4" / "Conflict_2004-04-01_0000Z.png", (90, 90), color=(50, 60, 70))
    _create_image(raw / "T5" / "Conflict_2004-04-01_0000Z.png", (90, 90), color=(50, 60, 70))

    out_a = tmp_path / "proc_a"
    out_b = tmp_path / "proc_b"
    summary_a = run_satellite_preprocessing(raw, out_a, seed=42)
    summary_b = run_satellite_preprocessing(raw, out_b, seed=42)

    assert summary_a["raw_image_count"] == 9
    assert summary_a["processed_image_count"] == 6
    assert summary_a["excluded_image_count"] == 3
    assert summary_a["excluded_reasons"]["AMBIGUOUS_CONFLICTING_LABEL"] == 2
    assert summary_a["excluded_reasons"]["EXACT_DUPLICATE_SAME_CLASS"] == 1
    assert summary_a["split_image_counts"] == summary_b["split_image_counts"]

    with (out_a / "satellite_manifest.csv").open(encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    alpha_splits = {
        r["dataset_split"]
        for r in rows
        if r["storm_name"] == "Alpha" and r["processing_status"] == "PROCESSED"
    }
    assert len(alpha_splits) == 1

    with (out_a / "class_distribution.csv").open(encoding="utf-8") as f:
        dist = {r["class_label"]: r for r in csv.DictReader(f)}
    assert int(dist["T8"]["train"]) >= 1
    assert int(dist["T8"]["test"]) >= 1
    assert json.loads((out_a / "preprocessing_summary.json").read_text(encoding="utf-8"))["processed_image_count"] == 6


def test_compute_class_weights() -> None:
    weights = compute_class_weights({"T2": 10, "T4": 20}, classes=("T2", "T4"))
    assert weights["T2"] == 1.5
    assert weights["T4"] == 0.75
