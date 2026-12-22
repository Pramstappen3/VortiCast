# VortiCast – Phase 3.6: Authentic Satellite Image Acquisition & Dataset Population Report

**Date:** 2026-12-21  
**Status:** **STAGED / AWAITING MANUAL AUTHENTICATED DOWNLOADS** (No models retrained; original dataset, splits, and checkpoints untouched)

---

## 1. Executive Summary
- **Existing Dataset Preserved:** `1,192` images (`train: 842`, `validation: 173`, `test: 177`) and all checkpoints remain completely unchanged.
- **Expanded Dataset Structure Created (`ml/datasets/expanded_v1/`):**
  - Subdirectories: `originals/`, `processed/`, `metadata/`, `manifests/`, `quarantine/`, `reports/`.
  - Schema-compliant manifests initialized: `acquisition_manifest.csv`, `verified_training_eligible.csv`, `pending_or_rejected.csv`, `source_licensing_registry.csv`.
- **Honest Acquisition Counts:**

| Stage | Count |
|---|---:|
| Images downloaded in this environment | `0` |
| Images processed | `0` |
| Images independently label-verified (`VERIFIED`) | `0` |
| Images pending review / rejected | `0` |

---

## 2. Access & Licensing Constraints
External satellite archives do not provide unauthenticated direct-URL `T1.5`/`T8` PNG/JPEG downloads in this sandboxed environment:
- **MOSDAC (ISRO):** Requires free registered account login.
- **NASA Earthdata:** Requires free Earthdata Login credentials.
- **NOAA HURSAT-B1 / GOES-16/18:** Public tar/netCDF archives requiring targeted storm-by-storm extraction and IBTrACS timestamp alignment.
- **IMD Archives:** Reports provide intensity verification records (3-min sustained winds; requires documented conversion before equating to JTWC 1-min winds).

---

## 3. Remaining Minority-Class Gaps
| Class | Existing Train | Additional Target | Current Verified Added | Remaining Gap |
|---|---:|---:|---:|---:|
| `T1.5` | 25 | 50–75 | `0` | 50–75 |
| `T8` | 9 | 40–60 | `0` | 40–60 |

---

## 4. Verification & Recommended Phase 3.7 Objectives
- **ML Test Suite (`cd ml && .venv/bin/python -m pytest tests/ -v`):** **PASS** (`31 passed`).
- **Next steps (Phase 3.7):** Manually download targeted authentic `T1.5` and `T8` imagery from MOSDAC / NOAA HURSAT-B1 into `ml/datasets/expanded_v1/originals/`, populate `acquisition_manifest.csv` with official intensity references, run `ml/src/preprocessing/dataset_expansion.py` validation, and promote only `VERIFIED` samples into `verified_training_eligible.csv`.
