# Satellite model for the live NASA images: rules

Written on 2026-12-25 before any image was downloaded or model trained.

**Why.** The live feed analyses NASA colour images (11 degrees wide, centred on the storm). The served
ensemble was trained on 1,200 Kaggle photos that look different. This model is trained only on NASA images of
the kind the feed sends, with the class taken from the IBTrACS wind at the time of the pass.

**Storms.** Training uses storms that began before 3 October 2025. Settings are chosen on training storms that
began in 2024 or later. The test uses every usable image of the 124 test storms of the forecast models
(3 October 2025 to 20 November 2026), once, with the final model.

**Comparison.** The served ensemble labels the same test images.

**Pass mark.** On the test images: mean class distance is lower, with a 95% interval (bootstrap over storms)
that excludes zero, and macro F1 and accuracy are not lower. Otherwise the live feed keeps the served ensemble.

**What it does not show.** This is not a new score on the Kaggle photos. The 0.41 macro F1 of the served
ensemble on those 177 photos stays the reported number for uploaded photos. IBTrACS winds are themselves
often estimated from satellite images, with an error of about 10 kt, so a perfect score is not possible.

## Outcome

Scored once on 2026-12-25 (`test.json`): 3,714 images of 123 test storms. The final model averages two ConvNeXt-Tiny
networks (14 epochs, seeds 1 and 2).

| On the same live-feed images | Served ensemble | New model |
|---|---:|---:|
| Exactly right | 32.7% | **53.6%** |
| Within one class | 79.2% | **91.2%** |
| Macro F1 | 0.291 | **0.477** |
| Mean class distance | 0.950 | **0.559** |

**It passes.** The change in mean class distance is -0.45 to -0.33 (95% interval over storms). The stated confidence was close
to the share of right answers. The served ensemble was not trained on such images, which is why it does worse here than
on the Kaggle photos. Uploaded photos keep the served ensemble (macro F1 0.41 on its own test photos).
