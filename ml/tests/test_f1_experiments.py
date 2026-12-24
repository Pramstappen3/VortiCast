"""Checks of the cross-validation experiment that need no images or graphics card."""

import numpy as np
import pytest
import torch
from sklearn.metrics import f1_score

from src.training.image_classification import f1_experiments as e


def test_fast_f1_matches_scikit_learn():
    rng = np.random.default_rng(1)
    truth, pred = rng.integers(0, 8, 300), rng.integers(0, 8, 300)
    expected = f1_score(truth, pred, average="macro", labels=range(8), zero_division=0)
    assert e._fast_f1(truth, pred) == pytest.approx(expected)


def test_gain_interval_excludes_zero_only_for_a_real_gain():
    truth = np.repeat(np.arange(8), 40)
    wrong = (truth + 1) % 8
    assert e.gain_interval(truth, truth, wrong, 200)[0] > 0
    assert e.gain_interval(truth, wrong, wrong, 200) == [0.0, 0.0]


@pytest.mark.parametrize("turn", [False, True])
def test_augment_keeps_shape_and_range(turn):
    torch.manual_seed(0)
    out = e.augment(torch.randint(0, 256, (4, 3, 32, 32), dtype=torch.uint8), turn)
    assert out.shape == (4, 3, 32, 32)
    assert 0 <= out.min() and out.max() <= 255


def test_four_groups_follow_the_class_order():
    assert e.GROUPS.tolist() == [0, 0, 0, 1, 2, 3, 3, 3]
