"""Manifest-driven PyTorch Dataset, transforms, and DataLoader utilities for satellite imagery."""

from __future__ import annotations

import csv
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

import torch
from PIL import Image
from torch.utils.data import DataLoader, Dataset, WeightedRandomSampler
from torchvision import transforms

from src.models.efficientnet_b0 import CLASS_TO_IDX, SATELLITE_CLASSES
from src.training.image_classification.config import EfficientNetTrainingConfig

IMAGENET_MEAN = (0.485, 0.456, 0.406)
IMAGENET_STD = (0.229, 0.224, 0.225)
VALID_SPLITS = frozenset({"train", "validation", "test"})
REQUIRED_MANIFEST_COLUMNS = frozenset({
    "processed_path",
    "original_class",
    "dataset_split",
    "processing_status",
})


@dataclass(frozen=True)
class ManifestSample:
    image_path: Path
    class_label: str
    label_idx: int
    split: str


def load_and_validate_manifest(
    manifest_path: str | Path,
    verify_files_exist: bool = True,
) -> dict[str, list[ManifestSample]]:
    """Load satellite_manifest.csv, validate schema/labels/splits/paths, and group by split."""
    mpath = Path(manifest_path)
    if not mpath.is_file():
        raise FileNotFoundError(f"Satellite manifest not found: {mpath}")

    with mpath.open("r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        if reader.fieldnames is None or not REQUIRED_MANIFEST_COLUMNS.issubset(set(reader.fieldnames)):
            raise ValueError(
                f"Manifest missing required columns {sorted(REQUIRED_MANIFEST_COLUMNS)}; "
                f"got {reader.fieldnames}"
            )
        rows = list(reader)

    splits: dict[str, list[ManifestSample]] = {"train": [], "validation": [], "test": []}
    for row in rows:
        status = (row.get("processing_status") or "").strip().upper()
        if status != "PROCESSED":
            continue
        cls_label = (row.get("original_class") or "").strip()
        if cls_label not in CLASS_TO_IDX:
            raise ValueError(f"Unexpected class label '{cls_label}' in manifest.")
        split = (row.get("dataset_split") or "").strip().lower()
        if split not in VALID_SPLITS:
            raise ValueError(f"Invalid dataset_split '{split}' in manifest.")
        img_path = Path((row.get("processed_path") or "").strip())
        if verify_files_exist and not img_path.is_file():
            raise FileNotFoundError(f"Referenced processed image missing: {img_path}")

        splits[split].append(
            ManifestSample(
                image_path=img_path,
                class_label=cls_label,
                label_idx=CLASS_TO_IDX[cls_label],
                split=split,
            )
        )
    return splits


def build_transforms(
    input_size: int = 224,
    is_train: bool = False,
    enable_horizontal_flip: bool = False,
    enable_vertical_flip: bool = False,
    rotation_degrees: float = 10.0,
    color_jitter: float = 0.1,
) -> transforms.Compose:
    """Build deterministic evaluation transforms or conservative training augmentations.

    Horizontal and vertical flips are disabled by default because cyclone spiral
    handedness (Coriolis-induced rotation) and hemisphere orientation carry physical meaning.
    """
    if not is_train:
        return transforms.Compose([
            transforms.Resize((input_size, input_size)),
            transforms.ToTensor(),
            transforms.Normalize(mean=IMAGENET_MEAN, std=IMAGENET_STD),
        ])

    ops: list[object] = [transforms.Resize((input_size, input_size))]
    if enable_horizontal_flip:
        ops.append(transforms.RandomHorizontalFlip(p=0.5))
    if enable_vertical_flip:
        ops.append(transforms.RandomVerticalFlip(p=0.5))
    if rotation_degrees > 0:
        ops.append(transforms.RandomRotation(degrees=rotation_degrees))
    if color_jitter > 0:
        ops.append(transforms.ColorJitter(brightness=color_jitter, contrast=color_jitter))
    ops.extend([
        transforms.ToTensor(),
        transforms.Normalize(mean=IMAGENET_MEAN, std=IMAGENET_STD),
    ])
    return transforms.Compose(ops)


class SatelliteIntensityDataset(Dataset[tuple[torch.Tensor, int]]):
    """PyTorch Dataset for 224x224 RGB satellite cyclone imagery."""

    def __init__(self, samples: list[ManifestSample], transform: transforms.Compose | None = None):
        self.samples = samples
        self.transform = transform

    def __len__(self) -> int:
        return len(self.samples)

    def __getitem__(self, idx: int) -> tuple[torch.Tensor, int]:
        sample = self.samples[idx]
        with Image.open(sample.image_path) as img:
            rgb = img.convert("RGB")
        tensor = self.transform(rgb) if self.transform is not None else transforms.ToTensor()(rgb)
        return tensor, sample.label_idx


def compute_train_class_weights(train_samples: list[ManifestSample]) -> torch.Tensor:
    """Compute balanced inverse-frequency class weights strictly from training samples."""
    counts = Counter(s.label_idx for s in train_samples)
    total = len(train_samples)
    num_classes = len(SATELLITE_CLASSES)
    present = sum(1 for i in range(num_classes) if counts.get(i, 0) > 0)
    weights = torch.zeros(num_classes, dtype=torch.float32)
    if total == 0 or present == 0:
        return weights
    for i in range(num_classes):
        cnt = counts.get(i, 0)
        weights[i] = float(total) / float(present * cnt) if cnt > 0 else 0.0
    return weights


def create_dataloaders(
    splits: dict[str, list[ManifestSample]],
    config: EfficientNetTrainingConfig,
    include_test: bool = False,
) -> dict[str, DataLoader[tuple[torch.Tensor, int]]]:
    """Create reproducible DataLoaders for train/validation (and test only when explicitly requested)."""
    train_tf = build_transforms(
        input_size=config.input_size,
        is_train=True,
        enable_horizontal_flip=config.enable_horizontal_flip,
        enable_vertical_flip=config.enable_vertical_flip,
        rotation_degrees=config.rotation_degrees,
        color_jitter=config.color_jitter,
    )
    eval_tf = build_transforms(input_size=config.input_size, is_train=False)

    train_ds = SatelliteIntensityDataset(splits["train"], transform=train_tf)
    val_ds = SatelliteIntensityDataset(splits["validation"], transform=eval_tf)

    gen = torch.Generator()
    gen.manual_seed(config.random_seed)

    sampler = None
    shuffle_train = True
    if config.imbalance_strategy.lower() == "weighted_sampler" and len(splits["train"]) > 0:
        class_weights = compute_train_class_weights(splits["train"])
        sample_weights = [float(class_weights[s.label_idx]) for s in splits["train"]]
        sampler = WeightedRandomSampler(
            weights=sample_weights,
            num_samples=len(sample_weights),
            replacement=True,
            generator=gen,
        )
        shuffle_train = False

    loaders: dict[str, DataLoader[tuple[torch.Tensor, int]]] = {
        "train": DataLoader(
            train_ds,
            batch_size=config.batch_size,
            shuffle=shuffle_train,
            sampler=sampler,
            num_workers=config.num_workers,
            generator=gen,
        ),
        "validation": DataLoader(
            val_ds,
            batch_size=config.batch_size,
            shuffle=False,
            num_workers=config.num_workers,
        ),
    }
    if include_test:
        test_ds = SatelliteIntensityDataset(splits["test"], transform=eval_tf)
        loaders["test"] = DataLoader(
            test_ds,
            batch_size=config.batch_size,
            shuffle=False,
            num_workers=config.num_workers,
        )
    return loaders
