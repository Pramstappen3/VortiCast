# VortiCast – Phase 3.5: Authentic Satellite Dataset Expansion & Label Verification Report

**Date:** 2026-12-21  
**Status:** **INFRASTRUCTURE IMPLEMENTED** (No models retrained; original dataset, splits, and checkpoints untouched)

---

## 1. Executive Summary
- **Existing Dataset Preserved:** `1,192` images (`train: 842`, `validation: 173`, `test: 177`) and all checkpoints (`efficientnet_b0`, `efficientnet_b0_finetuned`, and Phase 3.3 checkpoints) remain unmodified.
- **Acquisition & Validation Infrastructure:** Implemented `ml/src/preprocessing/dataset_expansion.py` with a versioned metadata schema (`ExpandedImageMetadata`), strict label-verification gating (`VERIFIED` only), SHA-256 checksum validation, image readability/RGB/format validation, and cross-split duplicate rejection.
- **Tests:** `ml/tests/test_dataset_expansion.py` added and executed with the full ML test suite (`31 passed`).

---

## 2. Authoritative Satellite Sources Investigated

| Source | Missions / Sensors | Access & Notes |
|---|---|---|
| **MOSDAC (ISRO)** | INSAT-3D / 3DR / 3DS (IR/VIS) | Requires free registered account; strong North Indian Ocean cyclone coverage. |
| **IMD Archives** | Cyclone eAtlas / RSMC New Delhi reports | Authoritative intensity verification source (3-min sustained winds; requires documented conversion before equating to JTWC 1-min winds). |
| **NOAA Archives** | GOES-16/18, HURSAT-B1 | Public domain; strong Atlantic/East Pacific cyclone imagery with IBTrACS storm IDs. |
| **NASA Earthdata** | MODIS, VIIRS, GPM | Requires free Earthdata Login; high-resolution visible/IR imagery. |

---

## 3. Minority-Class Data Gaps & Acquisition Targets

| Class | Current Train | Current Val | Current Test | Target Additional Verified (Train) |
|---|---:|---:|---:|---:|
| `T1.5` | 25 | 5 | 5 | +50 to +75 authentic, storm-isolated images |
| `T8` | 9 | 1 | 2 | +40 to +60 authentic, storm-isolated images |

- **Current genuinely acquired & verified images in this offline phase:** `0` (external authenticated archives require manual download under their respective terms; no synthetic or fabricated images were introduced).

---

## 4. Label Verification & Validation Safeguards
- **Statuses:** `VERIFIED`, `PENDING_REVIEW`, `REJECTED`, `CONFLICTING_SOURCES`.
- **Rule:** `filter_training_eligible()` admits **only** `VERIFIED` records that pass:
  - Valid T-number (`T1.5`..`T8`), non-empty provenance/timestamp/license.
  - Matching SHA-256 hash and absence from `existing_hashes` (no cross-split leakage).
  - Readable `PNG`/`JPEG` decodable to `RGB`.
- **Versioning:** Candidate data is staged separately under `ml/datasets/expanded_v1/` and is never auto-merged into the existing dataset.

---

## 5. Verification Results & Phase 3.6 Objectives
- **ML Test Suite (`cd ml && .venv/bin/python -m pytest tests/ -v`):** **PASS** (`31 passed`).
- **Phase 3.6 Objectives (awaiting approval & manual data download):** Ingest downloaded MOSDAC/NOAA/HURSAT `T1.5` and `T8` imagery into `ml/datasets/expanded_v1/`, run `validate_expanded_record()` + independent agency label verification, and perform storm-grouped retraining.
