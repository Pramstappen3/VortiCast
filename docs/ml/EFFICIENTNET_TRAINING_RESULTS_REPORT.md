# VortiCast – EfficientNetB0 Training Results Report

**Date:** 2026-12-12  
**Checkpoint:** `ml/saved_models/efficientnet_b0/efficientnet_b0_best.pt`  
**Hardware:** CUDA (`device_count: 1`), PyTorch `2.15.0+cu132`, TorchVision `0.29.2+cu132`  
**Training Duration:** 2m 46s  

---

## 1. Training Configuration
- **Architecture:** `efficientnet_b0` (`4,017,796` total parameters; `10,248` trainable parameters with frozen backbone; `8` output classes: `T1.5`..`T8`)
- **Pretrained Weights:** `torchvision:IMAGENET1K_V1`
- **Best Validation Loss:** `1.666`
- **Dataset Splits:** Train (`842`), Validation (`173`), Test (`177`) — storm-aware and duplicate-isolated.

---

## 2. Validation & Test Evaluation Results

| Split | Samples | Accuracy | Macro F1 | Weighted F1 | Macro Precision | Macro Recall |
|---|---:|---:|---:|---:|---:|---:|
| **Validation** | 173 | `0.3873` | `0.2756` | `0.3936` | `0.2770` | `0.2786` |
| **Test** | 177 | `0.3390` | `0.2733` | `0.3253` | `0.2661` | `0.2994` |

### Validation Confusion Matrix (`T1.5`..`T8`)
```json
[[0, 2, 2, 1, 0, 0, 0, 0],
 [2, 12, 4, 3, 1, 0, 0, 0],
 [3, 4, 2, 5, 2, 1, 0, 0],
 [2, 9, 6, 19, 5, 1, 2, 2],
 [1, 0, 0, 5, 22, 10, 3, 1],
 [0, 0, 0, 1, 7, 5, 9, 1],
 [0, 0, 0, 2, 2, 6, 7, 0],
 [0, 0, 0, 0, 1, 0, 0, 0]]
```

### Test Confusion Matrix (`T1.5`..`T8`)
```json
[[0, 1, 1, 2, 1, 0, 0, 0],
 [2, 10, 4, 5, 0, 0, 1, 0],
 [2, 9, 1, 4, 2, 0, 1, 0],
 [0, 6, 7, 11, 14, 3, 5, 1],
 [1, 1, 1, 0, 27, 4, 7, 1],
 [0, 0, 0, 2, 9, 5, 7, 0],
 [0, 0, 0, 2, 3, 7, 5, 0],
 [0, 0, 0, 0, 0, 0, 1, 1]]
```

---

## 3. Analysis & Limitations
- **Overfitting:** Validation (`0.3873`) vs. Test (`0.3390`) accuracy shows mild generalization gap; frozen-backbone linear probing limits capacity on fine-grained Dvorak T-number features.
- **Class Imbalance:** `T1.5` and `T8` have very few samples, leading to `0` recall on `T1.5` and sparse `T8` predictions.
- **Inference Integration:** Checkpoint is saved and loadable; `ml-service` inference integration remains separate and has not been altered.
