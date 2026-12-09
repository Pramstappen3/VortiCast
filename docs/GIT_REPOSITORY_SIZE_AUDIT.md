# VortiCast – Git Repository Size Audit & Remediation Plan

## 1. Repository Size & History Findings
- **Local `.git` size**: `5.4 GB`
- **Local `ml/datasets/raw/satellite/`**: `5.0 GB` (1,200 raw images; largest blob: `69,219,876` bytes — `ml/datasets/raw/satellite/T4/Cristobal2002.jpg`)
- **Local `ml/datasets/processed/satellite/`**: `108 MB` (1,192 processed PNGs + manifests)
- **Commit introducing large binaries**: `c7c55b7` (`HEAD -> main`), which is the **only** commit ahead of `origin/main` (`6e22234`). `origin/main` contains **none** of the satellite images.

## 2. Proposed `.gitignore` Updates (`ml/.gitignore`)
Add the following exclusions to `ml/.gitignore` so raw/processed satellite images and EfficientNetB0 checkpoints/outputs are never committed while keeping manifests/configs tracked:
```gitignore
# Satellite image binaries (keep manifests/CSVs/JSONs tracked)
datasets/raw/satellite/
datasets/processed/satellite/train/
datasets/processed/satellite/validation/
datasets/processed/satellite/test/

# EfficientNetB0 checkpoints & evaluation outputs
saved_models/efficientnet_b0/
evaluation_reports/efficientnet_b0/
```

## 3. Local Dataset & External Storage Strategy
- **Local availability**: Both `ml/datasets/raw/satellite/` and `ml/datasets/processed/satellite/` **must remain on the local filesystem** for `satellite_preprocessor.py` and `train_efficientnet_b0.py`.
- **Reproducibility**: Track `satellite_manifest.csv`, `class_distribution.csv`, and `preprocessing_summary.json` (which record exact SHA-256 hashes for all 1,200 raw/processed images) in Git, and store the raw `5.0 GB` dataset externally (e.g., object storage / DVC / release archive).
- **Git LFS**: Not recommended for the `5.0 GB` raw satellite dataset (exceeds standard free GitHub LFS quotas); suitable only if small serialized model weights (e.g., `.pt` / `.joblib` < 100 MB) are ever versioned.

## 4. Safe Git History Cleanup Plan (No Force-Push Required)
Because `c7c55b7` has not been pushed to `origin/main`:
1. **Create safety backup branch**:
   ```bash
   git branch backup/pre-cleanup-c7c55b7
   ```
2. **Soft-reset to `origin/main`** (preserves all working-tree files and local satellite datasets untouched):
   ```bash
   git reset --soft origin/main
   ```
3. **Update `ml/.gitignore`** with the rules in Section 2, then unstage the ignored dataset/checkpoint paths (`git reset HEAD ml/datasets/raw/satellite ml/datasets/processed/satellite/train ml/datasets/processed/satellite/validation ml/datasets/processed/satellite/test`).
4. **Re-commit** all source code, configs, docs, tests, and dataset manifests, then prune unreferenced blobs:
   ```bash
   git add -A
   git commit -m "Complete VortiCast Phase 9-10 governance, decommissioning, satellite preprocessing, and EfficientNetB0 pipeline"
   git branch -D backup/pre-cleanup-c7c55b7  # only after verifying commit
   git gc --prune=now
   ```

## 5. Verification & Safe Push
- Verify local datasets & source files remain intact:
  - `ls ml/datasets/raw/satellite/T4/Cristobal2002.jpg`
  - `du -sh .git` (should drop from `5.4 GB` to `< 200 MB`)
  - `cd ml && .venv/bin/python -m pytest tests/ -v`
- Push cleanly with a standard fast-forward push (no `--force` required):
  ```bash
  git push origin main
  ```
