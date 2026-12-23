"""Tests for preparing TCIR and pretraining the satellite backbone on it."""

import csv
import pickle
from datetime import datetime

import numpy as np
import pytest
import torch

from src.models.efficientnet_b0 import build_efficientnet_b0
from src.preprocessing.tcir_preprocessor import (
    _NumpyOnlyUnpickler,
    image_date,
    storms_overlapping_evaluation,
    wind_to_class,
)
from src.training.image_classification.tcir_pretraining import make_batch, split_by_storm


def test_wind_maps_to_the_photo_class_ranges():
    # 10, 27, 35, 50, 80, 100, 130 and 160 kt are 19, 50, 65, 93, 148, 185, 241 and 296 km/h.
    assert wind_to_class(np.array([10, 27, 35, 50, 80, 100, 130, 160])).tolist() == list(range(8))


@pytest.mark.parametrize(
    ("name", "expected"),
    [
        ("Rita_2005-09-21_1915Z.jpg", datetime(2005, 9, 21)),
        ("14W_Aug_18_1979_0418Z.png", datetime(1979, 8, 18)),
        ("19970726_2100Z_GOES9_vis_01C.png", datetime(1997, 7, 26)),
        ("BOB03_2003.jpg", None),
    ],
)
def test_reads_dates_from_photo_names(name, expected):
    assert image_date(name) == expected


def test_drops_storms_near_evaluation_photos(tmp_path):
    manifest = tmp_path / "manifest.csv"
    with manifest.open("w", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["original_path", "storm_year", "dataset_split"])
        writer.writerow(["a/Rita_2005-09-21_1915Z.jpg", "2005", "test"])
        writer.writerow(["a/BOB03_2003.jpg", "2003", "validation"])
        writer.writerow(["a/Train_2004-08-01_0000Z.jpg", "2004", "train"])
    ids = np.array(["day_before", "same_storm", "same_storm", "later", "undated_year", "train_only"])
    times = np.array(["2005092018", "2005091500", "2005092200", "2005092500", "2003010100", "2004080100"])
    assert storms_overlapping_evaluation(ids, times, manifest) == {"day_before", "same_storm", "undated_year"}


def test_label_loader_refuses_code(tmp_path):
    path = tmp_path / "bad.pkl"
    path.write_bytes(pickle.dumps(print))
    with path.open("rb") as f, pytest.raises(pickle.UnpicklingError):
        _NumpyOnlyUnpickler(f).load()


def test_storms_never_cross_the_split():
    storms = np.repeat([f"s{i}" for i in range(20)], 5)
    train, held = split_by_storm(storms, holdout=0.15, seed=1)
    assert len(train) + len(held) == 100 and len(held) == 15
    assert not set(storms[train]) & set(storms[held])


@pytest.mark.parametrize("augment", [False, True])
def test_batches_have_the_shape_the_model_expects(augment):
    x = make_batch(torch.randint(0, 256, (3, 2, 32, 32), dtype=torch.uint8), 64, augment)
    assert x.shape == (3, 3, 64, 64) and torch.isfinite(x).all()


def test_saved_backbone_loads_for_fine_tuning(tmp_path):
    model, _ = build_efficientnet_b0(freeze_backbone=False)
    path = tmp_path / "backbone.pt"
    torch.save({k: v for k, v in model.state_dict().items() if not k.startswith("classifier.")}, path)
    loaded, _ = build_efficientnet_b0(use_pretrained=True, pretrained_weights_path=path, freeze_backbone=False)
    assert torch.equal(loaded.features[0][0].weight, model.features[0][0].weight)
