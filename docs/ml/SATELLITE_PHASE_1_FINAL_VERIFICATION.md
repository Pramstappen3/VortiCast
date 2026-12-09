# VortiCast Satellite Preprocessing – Phase 1 Final Verification

| Check | Result | Evidence |
| --- | --- | --- |
| 1. Processed & excluded counts | **PASS** | `1,192` processed, `8` excluded (`AMBIGUOUS_CONFLICTING_LABEL`) in `satellite_manifest.csv` and `preprocessing_summary.json`. |
| 2. Split counts | **PASS** | `train`: `842`, `validation`: `173`, `test`: `177`. |
| 3. No duplicate SHA-256 across splits | **PASS** | `0` SHA-256 hashes appear in more than one split. |
| 4. No HIGH-confidence storm group across splits | **PASS** | `0` `(storm_name, storm_year)` HIGH-confidence groups span multiple splits. |
| 5. MEDIUM-confidence name-overlap isolation | **PASS** | `0` MEDIUM-confidence records sharing a `storm_name` with HIGH-confidence groups are in a different split. |
| 6. UNKNOWN-year MEDIUM-confidence records | **PASS** | All `7` `UNKNOWN`-year records (`TDIneng03.jpg`, `08-21-1500z-TD17L.png`, `TS_Sepat_28_aug_0020Z.jpg`, `Pamela`, `Jane`, `Idylle`, `Cyclone_05B.jpg`) are recorded with `identity_confidence=MEDIUM`. |
| 7. Soulik_2001 identification | **PASS** | `T5/Soulik_2001-01-03-0704Z.jpg` is recorded as `storm_name=Soulik`, `storm_year=2001`, `identity_confidence=HIGH`. |
| 8. Class distribution consistency | **PASS** | `satellite_manifest.csv` per-class/per-split counts match `class_distribution.csv` and `preprocessing_summary.json` (`dist_match=True`). |
| 9. Original images untouched | **PASS** | `ml/datasets/raw/satellite/` was read-only; all `1,200` originals remain intact. |
| 10. 23-test suite | **PASS** | `cd ml && .venv/bin/python -m pytest tests/ -v`: `23 passed, 0 failed`. |

## Remaining Limitations
- `4` exact cross-class duplicate pairs (`8` images) remain excluded pending manual T-number verification.
- `7` `MEDIUM`-confidence records lack a 4-digit year in filename/EXIF (`3` without HIGH-confidence name matches, `4` pinned to `train`).
- `T8` has `12` total storms (`9` train, `1` validation, `2` test), so per-class evaluation on `T8` has small sample size.
