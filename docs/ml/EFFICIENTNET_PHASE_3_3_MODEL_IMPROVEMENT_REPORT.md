# VortiCast – Phase 3.3: EfficientNetB0 Model Improvement Report

**Date:** 2026-12-21  
**Recommendation:** **Keep current production checkpoint** (`ml/saved_models/efficientnet_b0_finetuned/efficientnet_b0_best.pt`); do not deploy `expC_combined`. Both baseline and production checkpoints remain untouched.

---

## 1. Experiment Configurations
- **Exp A (`expA_ordinal`):** Gaussian ordinal soft-label CE (`sigma=0.75`) over `T1.5`..`T8` + training-only class weights, `lr=1e-4`, `dropout=0.2`, `weight_decay=1e-4`.
- **Exp B (`expB_diff_lr_reg`):** Standard weighted CE, differential LRs (`features: 5e-5`, `classifier: 3e-4`), `dropout=0.4`, `weight_decay=5e-4`.
- **Exp C (`expC_combined`):** Ordinal soft-label CE + differential LRs + `dropout=0.4` + `weight_decay=5e-4`.
- All experiments used `random_seed=42`, `batch_size=16`, `cosine` LR scheduler, `num_epochs=25`, `patience=7`, and saved to separate directories under `ml/saved_models/efficientnet_b0_phase33_exp*/`.

---

## 2. Validation Comparison (`n=173`)

| Experiment | Best Epoch | Val Loss | Accuracy | Adj (±1) Acc | Macro F1 | Weighted F1 | ECE | Brier |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Current Prod (`finetuned`) | 6 | 1.3772 | 0.4277 | — | 0.2931 | 0.4333 | — | — |
| `expA_ordinal` | 6 | 1.4274 | 0.4046 | **0.8728** | 0.3211 | 0.4156 | 0.0622 | 0.6999 |
| `expB_diff_lr_reg` | 7 | **1.3886** | **0.4740** | 0.8497 | 0.3410 | **0.4688** | **0.0602** | **0.6816** |
| `expC_combined` (selected) | 6 | 1.4625 | 0.4277 | 0.8439 | **0.3517** | 0.4327 | 0.1122 | 0.7227 |

---

## 3. Temperature Scaling & Final Test Evaluation (`expC_combined`, `T=0.6916`)

| Split | Calibration | Accuracy | Adj (±1) Acc | Macro F1 | Weighted F1 | ECE | Brier |
|---|---|---:|---:|---:|---:|---:|---:|
| Validation (`n=173`) | Uncalibrated | 0.4277 | 0.8439 | 0.3517 | 0.4327 | 0.1122 | 0.7227 |
| Validation (`n=173`) | Calibrated (`T=0.6916`) | 0.4277 | 0.8439 | 0.3517 | 0.4327 | **0.0792** | **0.7140** |
| Test (`n=177`) | Uncalibrated | 0.3672 | 0.8136 | 0.3015 | 0.3775 | 0.0665 | 0.7310 |
| Test (`n=177`) | Calibrated (`T=0.6916`) | 0.3672 | 0.8136 | 0.3015 | 0.3775 | **0.0453** | **0.7303** |
| Current Prod (`test`) | Uncalibrated | **0.4237** | **0.8531** | **0.3742** | **0.4202** | 0.0816 | **0.6897** |

---

## 4. Key Findings & Recommendation for Phase 3.4
1. **Temperature scaling** (fit strictly on validation) improved ECE on both validation (`0.1122 -> 0.0792`) and test (`0.0665 -> 0.0453`) without altering class rankings.
2. **Differential LRs + stronger regularization (`expB`)** achieved the strongest validation accuracy (`0.4740`) and weighted F1 (`0.4688`), while `expC` selected by macro F1 regressed on the untouched test set (`0.3672` vs `0.4237`).
3. **Dataset limitation:** Small minority-class support (`T8`: 9 train / 1 val / 2 test; `T1.5`: 25 train / 5 val / 5 test) makes single-seed macro F1 noisy on validation.
4. **Next step (Phase 3.4):** Acquire additional representative `T1.5`/`T8` satellite imagery and apply validation-fit temperature scaling to the current production checkpoint.
