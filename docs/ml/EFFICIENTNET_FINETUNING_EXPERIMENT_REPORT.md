# VortiCast – EfficientNetB0 Full Fine-Tuning Experiment Report

**Date:** 2026-12-21  
**Checkpoint:** `ml/saved_models/efficientnet_b0_finetuned/efficientnet_b0_best.pt` (baseline `ml/saved_models/efficientnet_b0/efficientnet_b0_best.pt` preserved untouched)  
**Hardware:** CUDA (`device_count: 1`)  
**Training Duration:** `141.74s` (2m 22s), early stopping at epoch 14 (best epoch: 6, `best_val_loss: 1.3772`)  

---

## 1. Experiment Configuration
- `freeze_backbone=False` (`4,017,796` trainable parameters out of `4,017,796`)
- `learning_rate=1e-4`, `optimizer="adamw"`, `weight_decay=1e-4`, `scheduler="cosine"`
- `num_epochs=35`, `early_stopping_patience=8`, `imbalance_strategy="weighted_loss"`
- `random_seed=42`, `use_pretrained=True` (`torchvision:IMAGENET1K_V1`)

---

## 2. Epoch-by-Epoch Metrics
| Epoch | Train Loss | Val Loss | Val Accuracy | Val Macro F1 |
|---:|---:|---:|---:|---:|
| 1 | 2.0303 | 1.8312 | 0.3642 | 0.2555 |
| 2 | 1.7148 | 1.5718 | 0.3931 | 0.2884 |
| 3 | 1.4194 | 1.4834 | 0.4046 | 0.2754 |
| 4 | 1.2353 | 1.3889 | 0.3584 | 0.3765 |
| 5 | 1.1067 | 1.3962 | 0.4277 | 0.3265 |
| **6** | **0.9365** | **1.3772** | **0.4277** | **0.2931** |
| 7 | 0.8430 | 1.4083 | 0.4335 | 0.3010 |
| 8 | 0.6665 | 1.4854 | 0.3931 | 0.2777 |
| 9 | 0.5882 | 1.4957 | 0.4277 | 0.3090 |
| 10 | 0.4808 | 1.6207 | 0.4393 | 0.2999 |
| 11 | 0.4111 | 1.6740 | 0.4393 | 0.3055 |
| 12 | 0.3301 | 1.7766 | 0.4162 | 0.2894 |
| 13 | 0.3165 | 1.8139 | 0.4335 | 0.3053 |
| 14 | 0.2555 | 1.8474 | 0.4566 | 0.3236 |

---

## 3. Baseline Comparison

| Metric | Baseline (Frozen) | Fine-tuned | Delta |
|---|---:|---:|---:|
| Validation accuracy | 0.3873 | **0.4277** | +0.0404 |
| Validation macro F1 | 0.2756 | **0.2931** | +0.0175 |
| Validation weighted F1 | 0.3936 | **0.4333** | +0.0397 |
| Test accuracy | 0.3390 | **0.4237** | +0.0847 |
| Test macro F1 | 0.2733 | **0.3742** | +0.1009 |
| Test weighted F1 | 0.3253 | **0.4202** | +0.0949 |

---

## 4. Validation & Test Confusion Matrices
- **Validation (`n=173`):** `[[0, 1, 2, 2, 0, 0, 0, 0], [2, 8, 10, 2, 0, 0, 0, 0], [3, 3, 0, 11, 0, 0, 0, 0], [2, 6, 11, 23, 4, 0, 0, 0], [0, 0, 1, 6, 28, 2, 4, 1], [0, 0, 0, 0, 8, 4, 10, 1], [0, 0, 0, 0, 0, 5, 11, 1], [0, 0, 0, 0, 1, 0, 0, 0]]`
- **Test (`n=177`):** `[[1, 2, 1, 1, 0, 0, 0, 0], [3, 9, 7, 3, 0, 0, 0, 0], [1, 5, 3, 9, 1, 0, 0, 0], [1, 3, 7, 24, 12, 0, 0, 0], [0, 1, 1, 5, 24, 3, 8, 0], [0, 0, 0, 0, 10, 5, 8, 0], [0, 0, 0, 0, 5, 3, 8, 1], [0, 0, 0, 0, 0, 0, 1, 1]]`

---

## 5. Verification & Recommendation
- **ML Test Suite (`cd ml && .venv/bin/python -m pytest tests/ -v`):** **PASS** (`29 passed`).
- **Recommendation:** Full fine-tuning substantially improved generalization across every validation and test metric, though `train_loss` (0.2555) vs `val_loss` (1.8474) after epoch 6 indicates overfitting on small sample counts. Suitable for further experimentation (e.g., stronger regularization or differential learning rates); not yet integrated into production `ml-service`.
