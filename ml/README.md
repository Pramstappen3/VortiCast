# VortiCast – Machine Learning Module

This directory contains the Machine Learning (ML) research, data processing, and predictive modeling environment for **VortiCast**, a cyclone prediction and analysis platform.

The ML module is designed to operate independently during experimentation, research, and model training, while structuring model artifacts and evaluation metadata for seamless integration with the VortiCast ML inference service (`ml-service/`) and Java Spring Boot backend (`backend-java/`).

---

## 1. Directory Structure

```text
ml/
├── configs/                 # Training configuration (EfficientNetB0)
├── data/                    # IBTrACS and environmental data (contents not in git)
│   ├── raw/                 # Unmodified raw source data
│   ├── processed/           # Cleaned, normalized, and feature-engineered datasets
│   └── external/            # External auxiliary datasets (geographical boundaries, bathymetry, SST)
│
├── datasets/                # Historical CSVs, satellite manifests, and staged expanded_v1 dataset
├── docs/                    # Historical dataset documentation
├── evaluation_reports/      # JSON evaluation reports for the baseline models
├── notebooks/               # Jupyter notebooks for exploratory data analysis (EDA) and prototyping
│
├── src/                     # Core reusable Python source packages
│   ├── __init__.py
│   ├── preprocessing/       # Data ingestion, cleaning, transformation, and feature engineering
│   ├── models/              # Model architectures, estimators, and neural network definitions
│   ├── training/            # Training loops, hyperparameter optimization, and cross-validation
│   ├── evaluation/          # Metrics, error analysis, validation curves, and evaluation reports
│   └── prediction/          # Placeholder package (inference lives in ml-service/)
│
├── saved_models/            # Trained .joblib and .pt files (not in git)
├── scripts/                 # EfficientNetB0 training entry point
│
├── tests/                   # Unit and integration tests for ML routines
│
├── .venv/                   # Isolated Python virtual environment (ignored by Git)
├── .env.example             # Configuration and environment variable template
├── .gitignore               # ML-specific Git exclusion rules
├── requirements.txt         # Pinned Python package dependencies
├── verify_env.py            # Environment and dependency verification script
└── README.md                # ML module documentation
```

---

## 2. Python Environment Setup

The ML module uses an isolated Python virtual environment (`.venv`) to ensure reproducibility without affecting global packages or other VortiCast services.

### Prerequisites
- Python 3.11+ (developed and tested on 3.14; the pinned packages may not all support older versions)
- `pip` package manager

### Create the Virtual Environment
From the `ml/` directory:

```bash
# Navigate to the ml directory
cd ml

# Create virtual environment
python3 -m venv .venv
```

---

## 3. Environment Activation

### Linux / macOS
```bash
source .venv/bin/activate
```

*(To deactivate when finished, simply run `deactivate`)*

### Windows
**Command Prompt (cmd.exe):**
```cmd
.venv\Scripts\activate.bat
```

**PowerShell:**
```powershell
.venv\Scripts\Activate.ps1
```

*(Note: If PowerShell script execution is restricted, run `Set-ExecutionPolicy -ExecutionPolicy RemoteSigned -Scope CurrentUser` first).*

---

## 4. Dependency Installation

With the virtual environment activated, install all required dependencies:

```bash
pip install --upgrade pip
pip install -r requirements.txt
```

### Essential Installed Libraries:
- **Data Manipulation & Analysis:** `numpy`, `pandas`, `scipy`
- **Machine Learning:** `scikit-learn`, `joblib`, `torch`, `torchvision`
- **Meteorological & Scientific Formats:** `xarray`, `netCDF4`, `h5py`
- **Visualization:** `matplotlib`, `seaborn`
- **Interactive Prototyping:** `jupyter`, `notebook`
- **Utilities & Testing:** `requests`, `tqdm`, `python-dotenv`, `pytest`

---

## 5. Environment Configuration

Create a local `.env` configuration file from the template:

```bash
cp .env.example .env
```

Configure local dataset paths and backend endpoints inside `.env`. Note that `.env` is excluded from version control to prevent committing sensitive information.

---

## 6. Environment Verification

To verify that the Python environment, packages, and underlying libraries are correctly installed and operational, run the verification script:

```bash
python verify_env.py
```

Or execute directly with the environment binary:
```bash
./.venv/bin/python verify_env.py
```

Expected output (versions may differ; `torch` is not checked):
```text
=================================================================
 VortiCast ML Environment Verification
=================================================================
Python Executable : .../ml/.venv/bin/python
Python Version    : 3.14.9 (linux)
Virtual Env Active: Yes
[+] Python version check passed.
-----------------------------------------------------------------
Package            Import Name     Status     Version        
-----------------------------------------------------------------
numpy              numpy           [OK]       2.5.4          
pandas             pandas          [OK]       3.1.1          
scipy              scipy           [OK]       1.18.1         
scikit-learn       sklearn         [OK]       1.9.1          
matplotlib         matplotlib      [OK]       3.11.2         
seaborn            seaborn         [OK]       0.13.2         
jupyter            jupyter         [OK]       1.1.1          
notebook           notebook        [OK]       7.6.4          
xarray             xarray          [OK]       2026.9.0       
netCDF4            netCDF4         [OK]       1.7.5.1.post1  
h5py               h5py            [OK]       3.16.0         
joblib             joblib          [OK]       1.6.0          
requests           requests        [OK]       2.34.2         
tqdm               tqdm            [OK]       4.70.1         
python-dotenv      dotenv          [OK]       1.2.4          
pytest             pytest          [OK]       9.2.0          
-----------------------------------------------------------------
Running basic functional smoke tests...
[+] Functional smoke test passed: NumPy, Pandas, xarray operational.
=================================================================
 SUCCESS: ML environment verified successfully!
=================================================================
```

---

## 7. Launching Jupyter Notebook

To start an interactive Jupyter Notebook server for exploratory data analysis and prototyping:

```bash
# Make sure the virtual environment is activated
source .venv/bin/activate

# Launch Jupyter Notebook
jupyter notebook --notebook-dir=notebooks
```

Or launch JupyterLab:
```bash
jupyter lab --notebook-dir=notebooks
```

The notebook interface will open in your default browser at `http://localhost:8888`.

---

## 8. Training & Evaluation

### Baseline track and intensity models
Run from `ml/`. The root `README.md` (Sections 5 and 6) covers getting the data, the results, and the checksum update needed after retraining.
```bash
python src/training/train_v2.py
python src/evaluation/compare_v1_v2.py
```

### EfficientNetB0 satellite classifier (experimental)
Run from the **repository root**, because the config uses paths relative to it:
```bash
ml/.venv/bin/python ml/scripts/train_efficientnet_b0.py --config ml/configs/efficientnet_b0.json
```
Before running it:
- The first run downloads ImageNet weights (about 21 MB) from PyTorch. To work offline, set `pretrained_weights_path` to a local file.
- It writes to `ml/saved_models/efficientnet_b0/` and will replace the baseline checkpoint there. Change `checkpoint_dir` to keep it.
- The satellite images are not in git, so they must be present in `ml/datasets/processed/satellite/`.

Test-split results (177 images):

| Checkpoint | Accuracy | Macro-F1 |
| :--- | ---: | ---: |
| `efficientnet_b0` (frozen backbone) | 0.3390 | 0.2733 |
| `efficientnet_b0_ensemble` (average of three, used by Docker Compose) | 0.4576 | 0.4062 |
| `efficientnet_b0_finetuned` (earlier single model) | 0.4237 | 0.3742 |
| `efficientnet_b0_phase33_expC` | 0.3672 | 0.3015 |

T1.5 and T8 have only 25 and 9 training images. The detailed reports are in `docs/ml/`.

#### Extra images and the ensemble (December 2026)
The target was written before training, in `ml/evaluation_reports/efficientnet_b0_tcir/pass_mark.md`.
- **Pretraining on extra images did not help.** 6,135 labelled grey sensor images (340 storms) from [TCIR](https://www.csie.ntu.edu.tw/~htlin/program/TCIR/), through [this Kaggle subset](https://www.kaggle.com/datasets/vaukaofworlds/thecycloneimagedataset), were used to pretrain the backbone. Over three seeds, validation macro-F1 was 0.348 with them and 0.369 without, so no TCIR model is used.
- **Averaging the three runs without them helped a little, but missed the target.** Accuracy rose 3.4 points (target: 5). The mean distance from the right class fell from 0.74 to 0.68, but the 95% interval of that change (-0.13 to +0.02) includes zero. It is used because it scored slightly better on every measure, not because the improvement is proven.

To repeat it from the repository root, with the Kaggle files downloaded:
```bash
export PYTHONPATH=ml
ml/.venv/bin/python ml/src/preprocessing/tcir_preprocessor.py --images Cyclone_Images.h5 --labels "Cyclone_Labels h5.npy"
ml/.venv/bin/python -m src.training.image_classification.tcir_pretraining
ml/.venv/bin/python -m src.training.image_classification.tcir_comparison train --arm tcir
ml/.venv/bin/python -m src.training.image_classification.tcir_comparison train --arm imagenet
ml/.venv/bin/python -m src.training.image_classification.tcir_comparison validate
ml/.venv/bin/python -m src.training.image_classification.tcir_comparison ensemble
```

#### Attempt to raise macro-F1 (24 December 2026)
Nine recipes, including the current one, were compared by five-fold cross-validation on the 1,015 training and validation photos, with no storm in two folds. The new ones covered mirroring and rotation, larger images, ordered classes, EfficientNetV2-S, ConvNeXt-Tiny and NASA GIBS images. The rules, and the changes made to them along the way, are in `ml/evaluation_reports/satellite_f1/pass_mark.md`.

| Average of three models | Macro-F1 | Accuracy | Within one class |
| :--- | ---: | ---: | ---: |
| Current recipe | 0.391 | 0.490 | 0.866 |
| ConvNeXt-Tiny, trained on NASA images first | 0.402 | 0.495 | 0.903 |

The macro-F1 gain of 0.012 has a 95% interval of -0.026 to +0.054, so **no recipe clearly beat the current one**. The test photos were not used and the served models did not change. These scores are not comparable with the test-split table above, because the photos differ.

The NASA images come from the collector on the `feat/nasa-colour-training` branch. With them in `ml/datasets/processed/gibs/`:
```bash
export PYTHONPATH=ml
ml/.venv/bin/python -m src.training.image_classification.f1_experiments baseline convnext_nasa_first --seeds 1 2 3
ml/.venv/bin/python -m src.training.image_classification.f1_experiments convnext_nasa_first --seeds 1 2 3 --judge
```

---

## 9. Running Tests

Run unit tests across the ML suite using `pytest`:

```bash
python -m pytest tests/ -v
```

