"""Tests for the loss that treats T classes as ordered."""

import pytest
import torch
import torch.nn as nn

from src.training.image_classification.config import EfficientNetTrainingConfig
from src.training.image_classification.trainer import NeighborLabelLoss


def test_without_sharing_it_equals_weighted_cross_entropy():
    torch.manual_seed(0)
    logits, targets, weight = torch.randn(16, 8), torch.randint(0, 8, (16,)), torch.rand(8) + 0.1
    expected = nn.CrossEntropyLoss(weight=weight)(logits, targets)
    assert NeighborLabelLoss(0.0, 8, weight)(logits, targets) == pytest.approx(expected.item(), abs=1e-5)


def test_labels_sum_to_one_and_reach_only_neighbours():
    labels = NeighborLabelLoss(0.2, 8).labels
    assert torch.allclose(labels.sum(1), torch.ones(8))
    assert labels[3].tolist() == pytest.approx([0, 0, 0.1, 0.8, 0.1, 0, 0, 0])
    assert labels[0].tolist() == pytest.approx([0.8, 0.2, 0, 0, 0, 0, 0, 0])


def test_a_near_miss_costs_less_than_a_far_one():
    loss, target = NeighborLabelLoss(0.2, 8), torch.tensor([3])
    near, far = torch.zeros(1, 8), torch.zeros(1, 8)
    near[0, 4], far[0, 7] = 5.0, 5.0
    assert loss(near, target) < loss(far, target)


def test_share_must_leave_something_for_the_label():
    with pytest.raises(ValueError):
        EfficientNetTrainingConfig(neighbor_label_share=1.0).validate()
