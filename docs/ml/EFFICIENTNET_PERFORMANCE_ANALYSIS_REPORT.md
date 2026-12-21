# VortiCast – EfficientNetB0 Performance Analysis Report

**Date:** 2026-12-21  
**Analyzed Checkpoint:** `ml/saved_models/efficientnet_b0/efficientnet_b0_best.pt` (preserved, unmodified)  
**Scope:** Read-only diagnostic analysis of dataset, confusion matrices, training configuration, and improvement options.

---

## 1. Dataset Class Distribution & Imbalance

| Class | Train (n=842) | Validation (n=173) | Test (n=177) |
|---|---:|---:|---:|
| `T1.5` | 25 | 5 | 5 |
| `T2` | 106 | 22 | 22 |
| `T3` | 89 | 17 | 19 |
| `T4` | 221 | 46 | 47 |
| `T5` | 198 | 42 | 42 |
| `T6` | 110 | 23 | 23 |
| `T7` | 84 | 17 | 17 |
| `T8` | 9 | 1 | 2 |

- **Severe class imbalance:** `T4` (221) and `T5` (198) dominate training, while `T8` (9) and `T1.5` (25) are heavily underrepresented.
- **Boundary classes:** Adjacent Dvorak T-numbers (`T3`/`T4`, `T4`/`T5`, `T5`/`T6`, `T6`/`T7`) have subtle visual differences.

---

## 2. Class-Wise Results & Confusion Matrix Analysis

### Validation (`n=173`, Accuracy `0.3873`, Macro F1 `0.2756`, Weighted F1 `0.3936`)
| Class | Precision | Recall | F1-Score | Support |
|---|---:|---:|---:|---:|
| `T1.5` | 0.0000 | 0.0000 | 0.0000 | 5 |
| `T2` | 0.4444 | 0.5455 | 0.4898 | 22 |
| `T3` | 0.1429 | 0.1176 | 0.1290 | 17 |
| `T4` | 0.5278 | 0.4130 | 0.4634 | 46 |
| `T5` | 0.5500 | 0.5238 | 0.5366 | 42 |
| `T6` | 0.2174 | 0.2174 | 0.2174 | 23 |
| `T7` | 0.3333 | 0.4118 | 0.3684 | 17 |
| `T8` | 0.0000 | 0.0000 | 0.0000 | 1 |

### Test (`n=177`, Accuracy `0.3390`, Macro F1 `0.2733`, Weighted F1 `0.3253`)
| Class | Precision | Recall | F1-Score | Support |
|---|---:|---:|---:|---:|
| `T1.5` | 0.0000 | 0.0000 | 0.0000 | 5 |
| `T2` | 0.3704 | 0.4545 | 0.4082 | 22 |
| `T3` | 0.0714 | 0.0526 | 0.0606 | 19 |
| `T4` | 0.4231 | 0.2340 | 0.3014 | 47 |
| `T5` | 0.4821 | 0.6429 | 0.5510 | 42 |
| `T6` | 0.2632 | 0.2174 | 0.2381 | 23 |
| `T7` | 0.1852 | 0.2941 | 0.2273 | 17 |
| `T8` | 0.3333 | 0.5000 | 0.4000 | 2 |

- **Key confusion patterns:** Most errors occur between adjacent T-numbers (`T3` confused with `T2`/`T4`; `T4` confused with `T2`/`T5`; `T6` confused with `T5`/`T7`). `T1.5` has `0.0000` recall on both splits.

---

## 3. Training & Preprocessing Diagnostics
- **Primary root cause (underfitting via frozen backbone):** `freeze_backbone=True` left only `10,248` trainable parameters (the final linear classifier head) out of `4,017,796` total parameters. ImageNet features alone are not specialized for infrared/visible cyclone eye/cloud-band morphology.
- **Preprocessing:** `224x224` RGB with ImageNet normalization, `rotation_degrees=10.0`, `color_jitter=0.1` (flips disabled). Consistent between training and evaluation.

---

## 4. Recommended Improvements & Proposed Next Configuration
1. **Unfreeze backbone (`freeze_backbone=False`) with lower learning rate (`learning_rate=1e-4`):** Allows convolutional blocks to adapt to satellite cyclone structure while avoiding catastrophic forgetting.
2. **Keep `imbalance_strategy="weighted_loss"`** (and optionally evaluate `weighted_sampler` on validation only).
3. **Increase `num_epochs=35`, `early_stopping_patience=8`** with `cosine` scheduler and `weight_decay=1e-4`.
4. **Preserve `ml/saved_models/efficientnet_b0/efficientnet_b0_best.pt`** by writing any new run to a separate checkpoint directory or backing up the existing checkpoint first.
