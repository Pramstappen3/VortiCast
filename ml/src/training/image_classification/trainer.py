"""Modular training, validation, and checkpointing for EfficientNetB0."""

from __future__ import annotations

import logging
import random
from pathlib import Path
from typing import Any

import numpy as np
import torch
import torch.nn as nn
from torch.utils.data import DataLoader

from src.evaluation.classification_metrics import compute_classification_metrics
from src.models.efficientnet_b0 import CLASS_TO_IDX, build_efficientnet_b0, get_model_summary
from src.training.image_classification.config import EfficientNetTrainingConfig
from src.training.image_classification.dataset import (
    compute_train_class_weights,
    create_dataloaders,
    load_and_validate_manifest,
)

logger = logging.getLogger("vorticast.ml.efficientnet")


def select_device() -> torch.device:
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def seed_everything(seed: int) -> None:
    random.seed(seed)
    np.random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)


def build_optimizer(model: nn.Module, config: EfficientNetTrainingConfig) -> torch.optim.Optimizer:
    params = [p for p in model.parameters() if p.requires_grad]
    opt = config.optimizer.lower()
    if opt == "adamw":
        return torch.optim.AdamW(params, lr=config.learning_rate, weight_decay=config.weight_decay)
    if opt == "adam":
        return torch.optim.Adam(params, lr=config.learning_rate, weight_decay=config.weight_decay)
    if opt == "sgd":
        return torch.optim.SGD(params, lr=config.learning_rate, momentum=0.9, weight_decay=config.weight_decay)
    raise ValueError(f"Unsupported optimizer: {config.optimizer}")


def build_scheduler(
    optimizer: torch.optim.Optimizer,
    config: EfficientNetTrainingConfig,
) -> torch.optim.lr_scheduler.LRScheduler | torch.optim.lr_scheduler.ReduceLROnPlateau | None:
    sched = config.scheduler.lower()
    if sched == "cosine":
        return torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, config.num_epochs))
    if sched == "plateau":
        return torch.optim.lr_scheduler.ReduceLROnPlateau(optimizer, mode="min", factor=0.5, patience=2)
    if sched == "none":
        return None
    raise ValueError(f"Unsupported scheduler: {config.scheduler}")


class NeighborLabelLoss(nn.Module):
    """Cross entropy where the neighbouring classes share part of the label.

    Class weights follow the labelled class and are averaged as in nn.CrossEntropyLoss.
    """

    def __init__(self, share: float, num_classes: int, weight: torch.Tensor | None = None):
        super().__init__()
        near = torch.zeros(num_classes, num_classes)
        for i in range(num_classes):
            for j in (i - 1, i + 1):
                if 0 <= j < num_classes:
                    near[i, j] = 1.0
        labels = (1 - share) * torch.eye(num_classes) + share * near / near.sum(1, keepdim=True)
        self.register_buffer("labels", labels)
        self.register_buffer("weight", torch.ones(num_classes) if weight is None else weight.detach().cpu())

    def forward(self, logits: torch.Tensor, targets: torch.Tensor) -> torch.Tensor:
        losses = -(self.labels[targets] * logits.log_softmax(dim=1)).sum(dim=1)
        weights = self.weight[targets]
        return (losses * weights).sum() / weights.sum()


def train_one_epoch(
    model: nn.Module,
    loader: DataLoader[tuple[torch.Tensor, int]],
    criterion: nn.Module,
    optimizer: torch.optim.Optimizer,
    device: torch.device,
) -> float:
    model.train()
    total_loss = 0.0
    total_samples = 0
    for inputs, targets in loader:
        inputs = inputs.to(device)
        targets = targets.to(device)
        optimizer.zero_grad()
        logits = model(inputs)
        loss = criterion(logits, targets)
        loss.backward()
        optimizer.step()
        total_loss += float(loss.item()) * inputs.size(0)
        total_samples += inputs.size(0)
    return total_loss / max(1, total_samples)


@torch.no_grad()
def evaluate_epoch(
    model: nn.Module,
    loader: DataLoader[tuple[torch.Tensor, int]],
    criterion: nn.Module,
    device: torch.device,
) -> dict[str, Any]:
    model.eval()
    total_loss = 0.0
    total_samples = 0
    y_true: list[int] = []
    y_pred: list[int] = []
    for inputs, targets in loader:
        inputs = inputs.to(device)
        targets = targets.to(device)
        logits = model(inputs)
        loss = criterion(logits, targets)
        total_loss += float(loss.item()) * inputs.size(0)
        total_samples += inputs.size(0)
        preds = torch.argmax(logits, dim=1)
        y_true.extend(targets.cpu().tolist())
        y_pred.extend(preds.cpu().tolist())

    metrics = compute_classification_metrics(y_true, y_pred)
    metrics["loss"] = round(total_loss / max(1, total_samples), 4)
    return metrics


def save_checkpoint(
    path: str | Path,
    model: nn.Module,
    optimizer: torch.optim.Optimizer,
    epoch: int,
    val_metrics: dict[str, Any],
    config: EfficientNetTrainingConfig,
    arch_metadata: dict[str, Any],
) -> Path:
    ckpt_path = Path(path)
    ckpt_path.parent.mkdir(parents=True, exist_ok=True)
    torch.save(
        {
            "model_state_dict": model.state_dict(),
            "optimizer_state_dict": optimizer.state_dict(),
            "epoch": epoch,
            "val_metrics": val_metrics,
            "class_mapping": CLASS_TO_IDX,
            "config": config.to_dict(),
            "random_seed": config.random_seed,
            "architecture_metadata": arch_metadata,
        },
        ckpt_path,
    )
    return ckpt_path


def load_checkpoint(path: str | Path, model: nn.Module, optimizer: torch.optim.Optimizer | None = None) -> dict[str, Any]:
    ckpt = torch.load(path, map_location="cpu", weights_only=False)
    model.load_state_dict(ckpt["model_state_dict"])
    if optimizer is not None and "optimizer_state_dict" in ckpt:
        optimizer.load_state_dict(ckpt["optimizer_state_dict"])
    return ckpt


def run_training(config: EfficientNetTrainingConfig) -> dict[str, Any]:
    """Run full train/validation loop (test split is never accessed during training)."""
    config.validate()
    seed_everything(config.random_seed)
    device = select_device()

    splits = load_and_validate_manifest(config.manifest_path, verify_files_exist=True)
    loaders = create_dataloaders(splits, config, include_test=False)

    model, weight_source = build_efficientnet_b0(
        use_pretrained=config.use_pretrained,
        allow_weight_download=config.allow_weight_download,
        pretrained_weights_path=config.pretrained_weights_path,
        freeze_backbone=config.freeze_backbone,
    )
    model.to(device)
    arch_meta = get_model_summary(model, weight_source)

    class_weights = compute_train_class_weights(splits["train"]).to(device)
    weight = class_weights if config.imbalance_strategy.lower() == "weighted_loss" else None
    if config.neighbor_label_share > 0:
        criterion = NeighborLabelLoss(config.neighbor_label_share, len(CLASS_TO_IDX), weight).to(device)
    elif weight is not None:
        criterion = nn.CrossEntropyLoss(weight=weight)
    else:
        criterion = nn.CrossEntropyLoss()

    optimizer = build_optimizer(model, config)
    scheduler = build_scheduler(optimizer, config)

    best_val_loss = float("inf")
    patience_counter = 0
    history: list[dict[str, Any]] = []
    best_ckpt_path = Path(config.checkpoint_dir) / "efficientnet_b0_best.pt"

    for epoch in range(1, config.num_epochs + 1):
        train_loss = train_one_epoch(model, loaders["train"], criterion, optimizer, device)
        val_metrics = evaluate_epoch(model, loaders["validation"], criterion, device)

        if isinstance(scheduler, torch.optim.lr_scheduler.ReduceLROnPlateau):
            scheduler.step(val_metrics["loss"])
        elif scheduler is not None:
            scheduler.step()

        history.append({
            "epoch": epoch,
            "train_loss": round(train_loss, 4),
            "val_loss": val_metrics["loss"],
            "val_accuracy": val_metrics["accuracy"],
            "val_macro_f1": val_metrics["macro_f1"],
        })

        if val_metrics["loss"] < best_val_loss:
            best_val_loss = val_metrics["loss"]
            patience_counter = 0
            save_checkpoint(best_ckpt_path, model, optimizer, epoch, val_metrics, config, arch_meta)
        else:
            patience_counter += 1
            if patience_counter >= config.early_stopping_patience:
                logger.info("Early stopping triggered at epoch %d", epoch)
                break

    return {
        "best_checkpoint": str(best_ckpt_path),
        "best_val_loss": best_val_loss,
        "history": history,
        "architecture_metadata": arch_meta,
    }
