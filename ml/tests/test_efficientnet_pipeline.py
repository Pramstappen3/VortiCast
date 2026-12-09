"""Unit tests for the EfficientNetB0 satellite intensity training pipeline."""

import csv
from pathlib import Path

import pytest
import torch
from PIL import Image

from src.evaluation.classification_metrics import compute_classification_metrics, export_classification_metrics
from src.models.efficientnet_b0 import (
    CLASS_TO_IDX,
    SATELLITE_CLASSES,
    build_efficientnet_b0,
    set_backbone_frozen,
)
from src.training.image_classification.config import EfficientNetTrainingConfig
from src.training.image_classification.dataset import (
    SatelliteIntensityDataset,
    build_transforms,
    compute_train_class_weights,
    load_and_validate_manifest,
)
from src.training.image_classification.trainer import (
    build_optimizer,
    load_checkpoint,
    save_checkpoint,
    seed_everything,
)


def _write_manifest(path: Path, rows: list[dict[str, str]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fieldnames = ["processed_path", "original_class", "dataset_split", "processing_status"]
    with path.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=fieldnames)
        w.writeheader()
        w.writerows(rows)


def _make_img(path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    Image.new("RGB", (64, 64), color=(120, 40, 200)).save(path)


def test_manifest_loading_validation_and_fixed_mapping(tmp_path: Path) -> None:
    img_tr = tmp_path / "train" / "T1.5" / "a.png"
    img_va = tmp_path / "validation" / "T8" / "b.png"
    _make_img(img_tr)
    _make_img(img_va)
    mpath = tmp_path / "manifest.csv"
    _write_manifest(mpath, [
        {"processed_path": str(img_tr), "original_class": "T1.5", "dataset_split": "train", "processing_status": "PROCESSED"},
        {"processed_path": str(img_va), "original_class": "T8", "dataset_split": "validation", "processing_status": "PROCESSED"},
        {"processed_path": "", "original_class": "T4", "dataset_split": "EXCLUDED", "processing_status": "EXCLUDED"},
    ])
    splits = load_and_validate_manifest(mpath, verify_files_exist=True)
    assert len(splits["train"]) == 1
    assert len(splits["validation"]) == 1
    assert splits["train"][0].label_idx == CLASS_TO_IDX["T1.5"] == 0
    assert splits["validation"][0].label_idx == CLASS_TO_IDX["T8"] == 7


def test_manifest_rejects_invalid_class_and_missing_image(tmp_path: Path) -> None:
    img = tmp_path / "a.png"
    _make_img(img)
    bad_cls = tmp_path / "bad_cls.csv"
    _write_manifest(bad_cls, [
        {"processed_path": str(img), "original_class": "T99", "dataset_split": "train", "processing_status": "PROCESSED"},
    ])
    with pytest.raises(ValueError, match="Unexpected class label"):
        load_and_validate_manifest(bad_cls)

    missing_img = tmp_path / "missing.csv"
    _write_manifest(missing_img, [
        {"processed_path": str(tmp_path / "nope.png"), "original_class": "T2", "dataset_split": "train", "processing_status": "PROCESSED"},
    ])
    with pytest.raises(FileNotFoundError, match="missing"):
        load_and_validate_manifest(missing_img)


def test_dataset_tensor_shape_and_transforms(tmp_path: Path) -> None:
    img = tmp_path / "sample.png"
    _make_img(img)
    mpath = tmp_path / "manifest.csv"
    _write_manifest(mpath, [
        {"processed_path": str(img), "original_class": "T4", "dataset_split": "train", "processing_status": "PROCESSED"},
    ])
    splits = load_and_validate_manifest(mpath)
    eval_tf = build_transforms(input_size=224, is_train=False)
    train_tf = build_transforms(input_size=224, is_train=True, enable_horizontal_flip=False, rotation_degrees=10.0)
    assert len(eval_tf.transforms) < len(train_tf.transforms)

    ds = SatelliteIntensityDataset(splits["train"], transform=eval_tf)
    tensor, label = ds[0]
    assert tensor.shape == (3, 224, 224)
    assert label == CLASS_TO_IDX["T4"]


def test_efficientnet_output_shape_and_freezing() -> None:
    model, src = build_efficientnet_b0(use_pretrained=False, freeze_backbone=True)
    assert src == "random_init"
    x = torch.randn(2, 3, 224, 224)
    out = model(x)
    assert out.shape == (2, 8)

    frozen_trainable = sum(p.numel() for p in model.parameters() if p.requires_grad)
    set_backbone_frozen(model, frozen=False)
    unfrozen_trainable = sum(p.numel() for p in model.parameters() if p.requires_grad)
    assert unfrozen_trainable > frozen_trainable

    with pytest.raises(RuntimeError, match="offline mode"):
        build_efficientnet_b0(use_pretrained=True, allow_weight_download=False)


def test_train_class_weights_checkpoint_and_reproducibility(tmp_path: Path) -> None:
    img = tmp_path / "s.png"
    _make_img(img)
    mpath = tmp_path / "m.csv"
    _write_manifest(mpath, [
        {"processed_path": str(img), "original_class": "T1.5", "dataset_split": "train", "processing_status": "PROCESSED"},
        {"processed_path": str(img), "original_class": "T4", "dataset_split": "train", "processing_status": "PROCESSED"},
        {"processed_path": str(img), "original_class": "T4", "dataset_split": "train", "processing_status": "PROCESSED"},
    ])
    splits = load_and_validate_manifest(mpath)
    weights = compute_train_class_weights(splits["train"])
    assert weights[CLASS_TO_IDX["T1.5"]] > weights[CLASS_TO_IDX["T4"]]
    assert weights[CLASS_TO_IDX["T8"]] == 0.0

    seed_everything(42)
    m1, _ = build_efficientnet_b0(use_pretrained=False, freeze_backbone=True)
    seed_everything(42)
    m2, _ = build_efficientnet_b0(use_pretrained=False, freeze_backbone=True)
    assert torch.equal(m1.classifier[1].weight, m2.classifier[1].weight)

    cfg = EfficientNetTrainingConfig(use_pretrained=False)
    opt = build_optimizer(m1, cfg)
    ckpt_path = save_checkpoint(tmp_path / "ckpt.pt", m1, opt, 1, {"loss": 1.23}, cfg, {"architecture": "efficientnet_b0"})
    loaded = load_checkpoint(ckpt_path, m2, opt)
    assert loaded["epoch"] == 1
    assert loaded["class_mapping"] == CLASS_TO_IDX


def test_evaluation_metrics_and_invalid_config(tmp_path: Path) -> None:
    metrics = compute_classification_metrics([0, 1, 0], [0, 0, 0], classes=SATELLITE_CLASSES)
    assert metrics["sample_count"] == 3
    assert len(metrics["confusion_matrix"]) == 8
    assert metrics["per_class"]["T8"]["support"] == 0
    jpath, cpath = export_classification_metrics(metrics, tmp_path / "eval")
    assert jpath.is_file() and cpath.is_file()

    with pytest.raises(ValueError, match="Unsupported optimizer"):
        EfficientNetTrainingConfig(optimizer="rmsprop").validate()
