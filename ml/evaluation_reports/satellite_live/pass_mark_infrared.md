# Infrared for the live satellite model: rules

Written on 2026-12-25 while the infrared images were downloading, before any training with them.

**Idea.** The live-feed model sees only colour. NASA GIBS also has the cloud-top temperature (MODIS band 31, VIIRS band I5)
from the same daytime pass. The new model gets it as a fourth channel. Images, storms and wind labels stay the same.

**Choosing.** On training storms only: train on storms that began before 2024, compare on storms from 2024 to 2 October 2025.
The colour-only model on the same split is the reference (`val_convnext_14`: macro F1 0.505, accuracy 0.565, mean class
distance 0.545). Several versions may be tried. The one with the lowest mean class distance goes on.

**Test.** The chosen model is trained on all training storms and scored once on the 3,714 images of the 124 test storms.
This is the second time a live model is scored on them, which will be stated.

**Pass mark.** Against the served live model on the same images: mean class distance is lower with a 95% interval
(bootstrap over storms) that excludes zero, and macro F1 and accuracy are not lower. Otherwise the served model stays.

**Longer training, added on 2026-12-25 at the project owner's request while the first infrared run was still going, before its results were read.** The same model with up to 30
epochs, checked after each one on the held-out training storms. It stops after 8 epochs without a lower mean class distance and
keeps the best epoch. The final model is then trained with the same schedule up to that epoch. The best epoch is picked on the images
it is compared on, which flatters this version a little.

## Chosen version, written on 2026-12-25 before the test

On the 1,551 held-out training images. "Cut-offs" means that the class follows from the estimated wind, scored by five-fold
cross-validation over storms (mean of five splits).

| Model | Macro F1 | Accuracy | Class distance | Wind error |
|---|---:|---:|---:|---:|
| Colour only, 14 epochs, most likely class (as served) | 0.505 | 0.565 | 0.545 | 7.7 kt |
| Infrared, 14 epochs, most likely class | 0.521 | 0.586 | 0.513 | 7.0 kt |
| Infrared, up to 30 epochs (best: 25), most likely class | 0.546 | 0.597 | 0.492 | 7.1 kt |
| Colour + infrared 14, cut-offs | 0.609 | 0.616 | 0.419 | 6.8 kt |
| Colour + infrared 14 + infrared 30, cut-offs | 0.618 | 0.619 | 0.415 | 6.7 kt |
| **Infrared 14 + infrared 30, cut-offs** | **0.621** | **0.630** | **0.410** | 6.9 kt |

**Why cut-offs.** With the most likely class, T2 was never chosen: it is only 5 kt wide, so a neighbour was always more likely.

**Goes to the test:** the mean wind of two infrared models trained on all training storms, one with 14 epochs (seed 1) and one with
the 30-epoch schedule stopped after epoch 25 (seed 2). Classes start at 22, 26, 42, 62, 93, 115 and 140.4 kt. The first five are fitted on all
held-out images, the last two are the official limits, because there are too few strong storms to fit them.

## Outcome

Scored once on 2026-12-25 (`test_infrared.json`): 3,714 images of 123 test storms. This was the second time that a live model was scored on them.

| On the same images | Served live model (colour) | Colour + infrared |
|---|---:|---:|
| Macro F1 | 0.477 | **0.592** |
| Macro precision / recall | 0.454 / 0.529 | **0.587 / 0.607** |
| Exactly right | 53.6% | **59.2%** |
| Within one class | 91.2% | **96.9%** |
| Mean class distance | 0.559 | **0.440** |
| Mean wind error | 7.6 kt | **6.7 kt** |

**It passes.** The change in mean class distance is -0.147 to -0.091 (95% interval over storms). Part of the gain in macro F1 comes from
taking the class from the wind: with the most likely class the same two networks reach 0.543, because T2 is never chosen. The stated
confidence is too low for uncertain images and slightly too high (65% against 58%) in the range from 60% to 70%.

# Next round: earlier passes of the same storm (written on 2026-12-25, before any test)

**Idea.** The wind changes slowly compared with the error of one image. So the estimates of the storm's passes in the last 36 hours are
averaged, with weights exp(-hours / 10). Only earlier images of the same storm are used, never a recorded wind, so the live feed can do the same.

**On the 1,551 validation images** (same two networks and cut-offs): macro F1 0.629 to 0.691, T2 0.41 to 0.44, exactly right 64% to 67%, with
the window chosen on other storms. 95% interval over storms of the change in macro F1: +0.016 to +0.088. T8 has only 7 images there, so its
gain is uncertain. Also tried on the same images and dropped, because they were worse: XGBoost on the outputs of the networks, with and
without place and season, and other borders for T2.

**Still to compare on the validation images:** a larger network, a network trained on weak storms only (for T2), and stronger random changes.

**Outcome of those comparisons** (validation images, with earlier passes, mean of the estimated winds). The current pair has macro F1 0.691 and
T2 0.45. With a ConvNeXt-Small added: 0.689 and 0.44. With a network for weak storms added: 0.690 and 0.45. Neither is used.

**Rule for the last run** (stronger random changes, fixed before its result was read): it joins the pair only if that lowers the mean class
distance on the validation images from 0.366 to 0.360 or less without lowering macro F1. Otherwise the pair is tested as it is.

**Pass mark.** One final test on the 3,714 test images, against the served colour and infrared model: lower mean class distance with a 95%
interval that excludes zero, and macro F1 and accuracy not lower. It is the third time that a live model is scored on these storms.

## Outcome of the next round

The run with stronger random changes gave a class distance of 0.369 together with the pair, so it was not used. The pair was then scored
once on 2026-12-25 (`test_history.json`), the third time that a live model is scored on these 3,714 images of 123 storms.

| On the same images | Served (one image) | With earlier passes |
|---|---:|---:|
| Macro F1 | 0.592 | **0.639** |
| Macro precision / recall | 0.587 / 0.607 | **0.649 / 0.639** |
| Exactly right | 59.2% | **63.9%** |
| Within one class | 96.9% | **97.5%** |
| Mean class distance | 0.440 | **0.385** |
| Mean wind error | 6.7 kt | **5.9 kt** |

**It passes.** 95% intervals over storms: class distance -0.074 to -0.037, macro F1 +0.020 to +0.081. T2 is still the weakest class (0.40).

# Next round: the storm as a series, with night passes (written on 2026-12-25, before any test)

**Idea.** A small gradient-boosted model reads the estimates of the storm's passes in the last 72 hours: the image itself, earlier day
passes, infrared images from the nights between (the same two networks with the colour half left black), the trend, place and season. It
predicts how far the average of the last 36 hours is from the recorded wind. No recorded wind is an input. It learns from estimates made by
three networks that each left out a third of the storms.

**Second result: strength groups.** Next to the eight classes, the wind now gives one of four groups with the usual limits: below storm
strength (under 34 kt), storm (34 to 63), hurricane (64 to 95), major hurricane (96 and more). This is an easier task. Its scores are never
compared with those of the eight classes.

**On the 1,551 validation images** (trained on storms before 2024): macro F1 of the classes 0.691 to 0.703, which is not certain, wind error
6.3 to 5.5 kt, macro F1 of the groups 0.788 to 0.822. Other tree settings gave the same, and class limits tuned on older storms made it worse,
so neither is used.

**Pass mark.** One test on the 3,714 test images against the served average: lower mean wind error with a 95% interval over storms that
excludes zero, and macro F1 not lower for the classes nor for the groups. It is the fourth time that a live model is scored on these storms.

## Outcome of the storm series

Scored once on 2026-12-25 (`test_series_night.json`), the fourth time that a live model is scored on these 3,714 images.

| On the same images | Served (average) | Storm series with nights |
|---|---:|---:|
| Macro F1, eight classes | 0.639 | 0.638 |
| Macro F1, four groups | 0.803 | 0.805 |
| Mean wind error | 5.91 kt | 5.65 kt (95% interval of the change -0.55 to +0.04) |

**It does not pass** and is not used. The gains on the validation images did not carry over to the storms after October 2025.

The four groups of the **served** model are used in the app. Its macro F1 for them is 0.803 (95% interval 0.776 to 0.826), exactly right 78.6%
(`test_groups.json`). It was not changed or tuned for the groups. The stated confidence fits: 95% stated is 96% right, 75% is 72%, but
below 60% it is too high (55% stated, 47% right).

# Next round: with CIMSS's ADT estimates (written on 2026-12-25, before any test)

**Idea.** The University of Wisconsin (CIMSS) publishes automatic wind estimates from geostationary infrared images about every half hour, for
storms in every ocean ([ADT](https://tropic.ssec.wisc.edu/real-time/adt/)). They come from other satellites than our images and fill the hours
between passes. A gradient-boosted model reads them together with our networks' estimates of the storm's daytime passes. Estimates count only
from half an hour after their time. The official wind is not an input. The result is therefore a combination of our networks with an outside
product, and has to be called that.

**On the 1,551 validation images** (trained on storms before 2024), against the served average: macro F1 of the classes 0.691 to 0.717 (95%
interval of the change +0.001 to +0.048), of the groups 0.788 to 0.832 (+0.020 to +0.067), wind error 6.3 to 5.0 kt (-1.67 to -0.97). ADT is
there for 73% of them.

**Also tried and dropped**, because they added nothing on top: night infrared passes, a third network trained on day and night images, a
network that sees images of the same moment, and storms with many images, less often (F1 of one image 0.602 against 0.605), and two more
CIMSS products (D-PRINT and D-MINT). The earlier model with night images is in the code at commit df71e99.

**Pass mark.** One test on the 3,714 test images against the served average: lower mean wind error with a 95% interval over storms that
excludes zero, and macro F1 not lower for the classes nor for the groups. It is the fifth time that a live model is scored on these storms.

## Outcome with ADT

Scored once on 2026-12-25 (`test_series_adt.json`). The networks' estimates were the ones saved from the round before. A first attempt stopped
for lack of graphics memory before anything was scored. ADT was there for 2,609 of the 3,714 images.

| On the same images | Served (average) | With XGBoost and ADT |
| :--- | ---: | ---: |
| Macro F1, eight classes | 0.639 | 0.642 (95% interval of the change -0.032 to +0.031) |
| Exactly right, eight classes | 63.9% | 62.8% |
| Macro F1, four groups | 0.803 | 0.840 (+0.017 to +0.056) |
| Exactly right, four groups | 78.6% | 83.4% |
| Mean wind error | 5.91 kt | 4.93 kt (-1.27 to -0.69) |

**It passes** and is served as 4.0.0. The eight classes as a whole did not improve: T7 and T8 did, but the F1 of T1.5 fell from 0.65 to 0.50.

# Next round: with 3-hourly geostationary pictures (written on 2026-12-26, before any test)

**Idea.** NOAA's [GridSat-B1](https://www.ncei.noaa.gov/products/gridded-geostationary-brightness-temperature) has infrared pictures of the whole
globe every 3 hours. A ConvNeXt-Tiny (the middle 96 of 0.07 degree pixels, 8 epochs) learned the wind from the pictures around every storm at
that moment, 65,000 to 90,000 pictures with extra ones of storms of 115 kt or more. The model of 4.0.0 then also gets its estimates from four
pictures: the newest that is at least an hour old, and those 6, 12 and 24 hours before it. As before, the learning uses only estimates of
storms that the network had not seen.

**Against 4.0.0:** on the 1,551 validation images macro F1 of the classes 0.706 to 0.721 (95% interval of the change -0.010 to +0.035), of the
groups 0.832 to 0.836, wind error 4.96 to 4.87 kt (-0.20 to +0.01), so within chance. On all 14,096 training images, cross-validated by storm:
0.613 to 0.625 (+0.005 to +0.020), 0.827 to 0.835 (+0.005 to +0.013), 5.71 to 5.44 kt (-0.30 to -0.23). A first network with a wider view, and
both together, gave the same.

**Pass mark.** One test on the 3,714 test images against 4.0.0: lower mean wind error with a 95% interval over storms that excludes zero, and
macro F1 not lower for the classes nor for the groups. It is the sixth time that a live model is scored on these storms. The archive ends one
month before today, so the app would read NOAA's hourly mosaic (GMGSI) instead. On 369 pictures from 2024 and 2025 both gave nearly the same
estimates (correlation 0.993, error 8.1 against 7.8 kt).

## Outcome with the 3-hourly pictures

Scored once on 2026-12-26 (`test_series_geo.json`), next to 4.0.0: macro F1 of the classes 0.643 against 0.642, of the groups 0.842 against
0.840, wind error 4.85 against 4.93 kt (95% interval of the change -0.15 to -0.01). It passes the mark, but the gain is too small to be worth
four more downloads per image, so **4.0.0 stays in the app**.

# High confidence for the strength group (written on 2026-12-26, before the check)

A strength group of 4.0.0 is called "high confidence" when its stated chance is at least **0.75**. The model stays the same. In
cross-validation on the training storms that is 70% of the images: macro F1 0.90, 90% right. It is shown in the app if, on the test images, at
least 85% of these groups are right and their macro F1 is at least 0.85. The share of the images is always reported with it. This uses the
estimates saved from the test of 4.0.0.

**Outcome** (`test_group_confidence.json`): 71% of the 3,714 images, 91.8% right, macro F1 0.919 (95% interval 0.895 to 0.938). The other
29% are right 63% of the time, macro F1 0.60. It passes and is shown.
