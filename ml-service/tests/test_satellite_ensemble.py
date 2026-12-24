"""Tests for serving one satellite checkpoint or the average of several."""

import io

import pytest
import torch
import torch.nn as nn
from PIL import Image
from torchvision import models

from app.services.satellite_classifier import (
    T_NUMBER_CLASSES,
    SatelliteClassifier,
    pad_to_square,
    SatelliteModelUnavailableError,
)


def _checkpoint(path, bias):
    """A model whose output depends only on its final bias, so its probabilities are known."""
    model = models.efficientnet_b0(weights=None)
    model.classifier[1] = nn.Linear(model.classifier[1].in_features, len(T_NUMBER_CLASSES))
    nn.init.zeros_(model.classifier[1].weight)
    model.classifier[1].bias.data = torch.tensor(bias)
    mapping = {name: i for i, name in enumerate(T_NUMBER_CLASSES)}
    torch.save({"model_state_dict": model.state_dict(), "class_mapping": mapping}, path)
    return str(path)


@pytest.fixture
def image():
    buffer = io.BytesIO()
    Image.new("RGB", (32, 32), "white").save(buffer, format="PNG")
    return buffer.getvalue()


def test_ensemble_averages_probabilities(tmp_path, image):
    biases = [[5.0, 0, 0, 0, 0, 0, 0, 0], [0, 2.0, 0, 0, 0, 0, 0, 0], [0, 2.0, 0, 0, 0, 0, 0, 0]]
    paths = [_checkpoint(tmp_path / f"{i}.pt", b) for i, b in enumerate(biases)]
    expected = torch.stack([torch.tensor(b).softmax(0) for b in biases]).mean(0)

    label, confidence, name, version = SatelliteClassifier(", ".join(paths)).predict(image)

    # Two of the three vote T2, but averaging lets the one confident model win.
    assert label == T_NUMBER_CLASSES[int(expected.argmax())] == "T1.5"
    assert confidence == pytest.approx(float(expected.max()), abs=1e-5)
    assert (name, version) == ("efficientnet_b0", "1.1.0-ensemble")


def test_single_checkpoint_keeps_its_version(tmp_path, image):
    path = _checkpoint(tmp_path / "one.pt", [0, 0, 0, 3.0, 0, 0, 0, 0])
    label, _, _, version = SatelliteClassifier(path).predict(image)
    assert (label, version) == ("T4", "1.0.0-finetuned")


def test_missing_member_stops_the_ensemble(tmp_path, image):
    path = _checkpoint(tmp_path / "one.pt", [0.0] * 8)
    classifier = SatelliteClassifier(f"{path},{tmp_path / 'missing.pt'}")
    for _ in range(2):
        with pytest.raises(SatelliteModelUnavailableError):
            classifier.predict(image)


def test_wide_images_are_padded_not_stretched():
    padded = pad_to_square(Image.new("RGB", (400, 200), (200, 200, 200)))
    assert padded.size == (224, 224)
    assert padded.getpixel((112, 10)) == (0, 0, 0)
    assert padded.getpixel((112, 112)) == (200, 200, 200)
    assert padded.getpixel((112, 213)) == (0, 0, 0)
