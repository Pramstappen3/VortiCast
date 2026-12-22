# VortiCast – Phase 3.2: Production Inference Validation & Performance Analysis Report

**Date:** 2026-12-21  
**Checkpoint:** `ml/saved_models/efficientnet_b0_finetuned/efficientnet_b0_best.pt` (baseline preserved untouched)  
**Scope:** Diagnostic validation of deployed `SatelliteClassifier` vs. training evaluation on the untouched 177-image test set.

---

## 1. Executive Summary
- **Pipeline Consistency:** **PASS** — `MAX_PROB_DIFF = 0.00000000e+00`, `MISMATCHES = 0` across all 177 test images between production `_EVAL_TRANSFORM` and training `build_transforms(224)`.
- **Test Metrics Match:** Exact match with training evaluation (`Accuracy = 0.4237`, `Macro F1 = 0.3742`, `Weighted F1 = 0.4202`).
- **Adjacent-Class (±1 T-number) Accuracy:** **`0.8531` (85.31%)**, showing strong ordinal intensity learning despite exact-class boundary confusion.
- **Calibration & Reliability:** Mean confidence `0.4719` (`correct: 0.4759` vs `incorrect: 0.4689`); `ECE (10-bin) = 0.0816`, `Brier = 0.6897`. Suitable for **internal experimentation and demonstration**, NOT for operational cyclone-intensity assessment.

---

## 2. Dataset-Wide Test Evaluation (`n=177`)

| Metric | Value |
|---|---:|
| Accuracy | `0.4237` |
| Adjacent-Class (±1 T-number) Accuracy | `0.8531` |
| Macro Precision / Recall / F1 | `0.3853` / `0.3796` / `0.3742` |
| Weighted Precision / Recall / F1 | `0.4343` / `0.4237` / `0.4202` |
| ECE (10-bin) / Multi-class Brier | `0.0816` / `0.6897` |

### Per-Class Classification Report
| Class | Precision | Recall | F1-Score | Support |
|---|---:|---:|---:|---:|
| `T1.5` | 0.1667 | 0.2000 | 0.1818 | 5 |
| `T2` | 0.4500 | 0.4091 | 0.4286 | 22 |
| `T3` | 0.1579 | 0.1579 | 0.1579 | 19 |
| `T4` | 0.5714 | 0.5106 | 0.5393 | 47 |
| `T5` | 0.4615 | 0.5714 | 0.5106 | 42 |
| `T6` | 0.4545 | 0.2174 | 0.2941 | 23 |
| `T7` | 0.3200 | 0.4706 | 0.3810 | 17 |
| `T8` | 0.5000 | 0.5000 | 0.5000 | 2 |

### Test Confusion Matrix (`T1.5`..`T8`)
```json
[[1, 2, 1, 1, 0, 0, 0, 0],
 [3, 9, 7, 3, 0, 0, 0, 0],
 [1, 5, 3, 9, 1, 0, 0, 0],
 [1, 3, 7, 24, 12, 0, 0, 0],
 [0, 1, 1, 5, 24, 3, 8, 0],
 [0, 0, 0, 0, 10, 5, 8, 0],
 [0, 0, 0, 0, 5, 3, 8, 1],
 [0, 0, 0, 0, 0, 0, 1, 1]]
```

---

## 3. Confidence & Calibration Analysis
- **Mean:** `0.4719` | **Median:** `0.4634` | **Min:** `0.1940` | **Max:** `0.9071`
- **Correct vs. Incorrect Mean Confidence:** `0.4759` vs. `0.4689` (only `0.0070` separation — high confidence does NOT reliably indicate correctness).
- **ECE (10-bin):** `0.0816` | **Brier Score:** `0.6897`.

---

## 4. Ranked Recommendations for Phase 3.3
1. **Ordinal Classification / Soft-Label Loss (High impact, Low-Medium complexity):** Given `85.31%` ±1-class accuracy, replacing pure cross-entropy with ordinal regression or distance-weighted label smoothing directly targets adjacent T-number errors.
2. **Additional Minority-Class Data (`T1.5`, `T8`) (High impact, External dependency):** Current `T8` test support is only `2` images and `T1.5` is `5` images.
3. **Stronger Regularization & Differential Learning Rates (Medium impact, Low complexity):** Previous fine-tuning overfit after epoch 6 (`train_loss 0.2555` vs `val_loss 1.8474`); apply dropout/mixup and lower backbone LR.
4. **Post-hoc Temperature Scaling (Medium impact on calibration, Low complexity):** Fit temperature `T` strictly on the **validation** split to improve confidence separation/ECE.
