# VortiCast – Phase 3.4: Dataset Improvement & Error Analysis Report

**Date:** 2026-12-21  
**Status:** **AUDIT COMPLETE** (Read-only; no models retrained, no datasets/splits/checkpoints modified)

---

## 1. Executive Summary
- **Data Integrity:** All `1,192` processed satellite images (`train: 842`, `validation: 173`, `test: 177`) are readable (`CORRUPT=0`), `224x224` `RGB`, with `1,192` unique SHA-256 hashes and **`0` cross-split exact duplicates**.
- **Primary Bottleneck:** Severe minority-class scarcity (`T8`: `9` train / `1` val / `2` test; `T1.5`: `25` train / `5` val / `5` test) and subtle visual overlap between adjacent Dvorak T-numbers (`T3`/`T4`, `T4`/`T5`, `T5`/`T6`, `T6`/`T7`).
- **Existing Checkpoints & Production:** Unchanged (`efficientnet_b0_best.pt`, `efficientnet_b0_finetuned`, and Phase 3.3 experimental checkpoints preserved).

---

## 2. Dataset Inventory & Class Distribution

| Class | Train (`n=842`) | Validation (`n=173`) | Test (`n=177`) | Total (`n=1,192`) |
|---|---:|---:|---:|---:|
| `T1.5` | 25 | 5 | 5 | 35 |
| `T2` | 106 | 22 | 22 | 150 |
| `T3` | 89 | 17 | 19 | 125 |
| `T4` | 221 | 46 | 47 | 314 |
| `T5` | 198 | 42 | 42 | 282 |
| `T6` | 110 | 23 | 23 | 156 |
| `T7` | 84 | 17 | 17 | 118 |
| `T8` | 9 | 1 | 2 | 12 |

- **Dimensions:** `224x224` (`1,192 / 1,192`)
- **Color Mode:** `RGB` (`1,192 / 1,192`)
- **Corrupted / Unreadable:** `0`
- **Cross-split SHA-256 duplicates:** `0`

---

## 3. Classification Error Analysis (Untouched Test Set, Production Model)
From Phase 3.2 verified evaluation (`Accuracy = 0.4237`, `Adj ±1 Acc = 0.8531`):
- **Dominant confusion pairs:** `T4 → T5` (12), `T6 → T5` (10), `T3 → T4` (9), `T5 → T7` (8), `T6 → T7` (8).
- **Adjacent vs. non-adjacent:** `85.31%` of test predictions fall within ±1 T-number step of the ground truth; only `14.69%` are non-adjacent (>1 step) errors.
- **Minority-class instability:** `T8` has only `2` test samples and `T1.5` has `5`, making per-class F1 highly sensitive to single-image flips.

---

## 4. Prioritized Dataset Improvement Roadmap

### High Priority
1. **Acquire Authentic `T1.5` and `T8` Imagery (External Data Required):** Target ≥ 50–100 authentic, storm-isolated examples per minority class (no synthetic ground truth).
2. **Audit Adjacent Boundary Labels (`T3`/`T4`, `T5`/`T6`, `T6`/`T7`):** Verify Dvorak T-number provenance against IBTrACS/JTWC best-track records where storm/timestamp metadata exists.

### Medium Priority
3. **Training-Only Weighted Sampling + Controlled Augmentation:** Combine `WeightedRandomSampler` (training split only) with physically plausible mild rotation (`±15°`) and brightness/contrast jitter.
4. **Apply Validation-Fit Temperature Scaling to Production Checkpoint:** Fit temperature `T` strictly on `validation` to reduce ECE without altering predicted classes.

### Low Priority
5. **Grouped K-Fold Cross-Validation:** Use storm-grouped CV for model selection to reduce variance from the small `n=173` validation split.

---

## 5. Verification & Next Steps
- **ML Test Suite (`cd ml && .venv/bin/python -m pytest tests/ -v`):** **PASS** (`29 passed`).
- **Phase 3.5 Objectives (awaiting approval):** Ingest additional authentic minority-class imagery, verify boundary labels, and re-run controlled training with storm-grouped CV.
