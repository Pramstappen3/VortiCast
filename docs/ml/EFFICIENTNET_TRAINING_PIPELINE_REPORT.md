# VortiCast ML – EfficientNetB0 Training Pipeline Report (Phase 2.1)

## 1. Implemented Architecture
- **Model**: `torchvision.models.efficientnet_b0` with the final linear classifier replaced by `nn.Linear(in_features, 8)` returning raw logits (`[batch_size, 8]`) for `CrossEntropyLoss`.
- **Backbone freezing**: Configurable via `freeze_backbone` (`True` by default for initial head adaptation; `set_backbone_frozen(model, False)` supports full fine-tuning).
- **Pretrained weights**: Offline-safe by default (`allow_weight_download: false`). Supports either a local weights file (`pretrained_weights_path`) or explicit `allow_weight_download: true` for `EfficientNet_B0_Weights.IMAGENET1K_V1`.

## 2. Files Created
- [efficientnet_b0.json](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/configs/efficientnet_b0.json) — Centralized training configuration.
- [efficientnet_b0.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/src/models/efficientnet_b0.py) — Model builder, `SATELLITE_CLASSES` / `CLASS_TO_IDX`, freezing helpers, parameter summary.
- [config.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/src/training/image_classification/config.py) — Validated `EfficientNetTrainingConfig` dataclass.
- [dataset.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/src/training/image_classification/dataset.py) — Manifest validator, `SatelliteIntensityDataset`, transforms, train-only class weights, reproducible DataLoaders.
- [trainer.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/src/training/image_classification/trainer.py) — Device selection (`cuda` → `mps` → `cpu`), AdamW + CosineAnnealingLR, early stopping, checkpointing.
- [classification_metrics.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/src/evaluation/classification_metrics.py) — 8-class accuracy, per-class P/R/F1, macro/weighted F1, confusion matrix, JSON/CSV export.
- [train_efficientnet_b0.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/scripts/train_efficientnet_b0.py) — Explicit CLI training entry point.
- [test_efficientnet_pipeline.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml/tests/test_efficientnet_pipeline.py) — Automated unit tests.

## 3. Dataset Integration & Class Mapping
- Authoritative source: `ml/datasets/processed/satellite/satellite_manifest.csv` (`train`: `842`, `validation`: `173`, `test`: `177`, `excluded`: `8`).
- Fixed 8-class order: `T1.5` (0), `T2` (1), `T3` (2), `T4` (3), `T5` (4), `T6` (5), `T7` (6), `T8` (7).
- `test` split is never accessed during `run_training()`.

## 4. Augmentation & Imbalance Strategy
- **Augmentation (train only)**: Mild rotation (`±10°`) and conservative brightness/contrast jitter (`0.1`) + ImageNet normalization. **Horizontal and vertical flips are disabled by default** (`enable_horizontal_flip=false`, `enable_vertical_flip=false`) because cyclone spiral handedness (Coriolis-induced rotation) and hemisphere orientation carry meteorological meaning.
- **Imbalance**: Inverse-frequency class weights computed strictly from `train` (`weighted_loss` default; `weighted_sampler` available independently without stacking both).

## 5. Training Command (Not Executed in Phase 2.1)
```bash
ml/.venv/bin/python ml/scripts/train_efficientnet_b0.py --config ml/configs/efficientnet_b0.json
```

## 6. Known Limitations & Next Steps Before Training
- `T8` has `9` train / `1` validation / `2` test samples; macro-F1 and per-class `T8` metrics should be interpreted with caution.
- Before running training with `use_pretrained: true`, either set `allow_weight_download: true` (online) or provide `pretrained_weights_path` (offline).
