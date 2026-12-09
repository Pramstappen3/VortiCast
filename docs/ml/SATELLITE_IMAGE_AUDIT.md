# VortiCast ML – Satellite Image Audit (`ml/datasets/raw/satellite/`)

## 1. Class Distribution
- **Total images**: **1,200**
- **Classes (8)**:
  - `T1.5`: 35 (2.9%)
  - `T2`: 150 (12.5%)
  - `T3`: 125 (10.4%)
  - `T4`: 316 (26.3%)
  - `T5`: 286 (23.8%)
  - `T6`: 158 (13.2%)
  - `T7`: 118 (9.8%)
  - `T8`: 12 (1.0%)
- **Class imbalance**: Severe (`T4` = 316 vs `T8` = 12, ~26.3x ratio).

## 2. Formats, Dimensions & Integrity
- **Formats**: `PNG` (727), `JPEG` (473).
- **Corrupted / unreadable images**: **0**.
- **Dimensions**: Highly heterogeneous — top sizes include `(1080, 1080)` (152), `(601, 601)` (116), `(1800, 1800)` (45), `(700, 900)` (41), `(1500, 2000)` (31), `(6401, 8401)` (22), `(6001, 8001)` (16). Several images exceed Pillow's default 89.4M pixel `DecompressionBombWarning` threshold and will require explicit resizing/tiling during preprocessing.

## 3. Duplicates & Code Recognition
- **Exact SHA-256 duplicate pairs (4)**:
  - `T4/Nigel_Jan_19_1985_0310Z.png` == `T5/Nigel_Jan_19_1985_0310Z.png`
  - `T4/Tanya_Mar_29_1985_0423Z.png` == `T5/Tanya_Mar_29_1985_0423Z.png`
  - `T5/Billy-Lila_May_10_1986_0911Z.png` == `T6/Billy-Lila_May_10_1986_0911Z.png`
  - `T5/Jaminy_Feb_16_1984_1028Z.png` == `T6/Jaminy_Feb_16_1984_1028Z.png`
- **Code recognition**: No existing code in `ml/src/` or `ml-service/` currently loads `ml/datasets/raw/satellite/` (`ml/training/image_classification/` is empty).
