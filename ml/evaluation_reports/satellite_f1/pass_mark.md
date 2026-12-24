# Pass mark for raising the satellite model's macro F1

Written on 2026-12-24, before any training for this attempt.

**Comparison.** Recipes are compared by five-fold cross-validation on the 1,015 training and validation
photos. A storm never appears in two folds. Every recipe uses the same folds and a fixed number of
epochs, so no held-out photo picks a stopping point. Scores are computed once over all held-out
predictions together. The baseline is the recipe of the served ensemble, trained the same way.

**What may be tried:** mirroring and full rotation, larger images, NASA images for the weak classes
(T1.5, T3, T8) from 2006 onwards only, because the photos end in 2005, a loss that treats the classes as
ordered, other ImageNet backbones, and averages of these models.

**Step 1, cross-validation.** The final candidate must have a higher macro F1 than the baseline averaged
over the same number of models, and the paired bootstrap 95% interval of the gain must exclude zero.
Otherwise the test photos are not used. Choosing the best of several recipes flatters the winner, which
is why step 2 exists.

**Step 2, the 177 test photos, scored once.** The candidate, retrained on all 1,015 photos, replaces the
served ensemble only if macro F1 is higher, accuracy is not lower and mean class distance is not higher.
The bootstrap interval is reported whatever it shows. The test photos were used twice before, to compare
earlier models, so they are not a fully independent check.

**Broader classes.** Scores on four groups (T1.5-T3, T4, T5, T6-T8) are reported beside the eight-class
scores and never presented as an improvement of them.

Work stops on the evening of 2026-12-24. If a step fails, the served ensemble stays.

## Correction on 2026-12-24, during the first run

The first run stretched the photos to a square, while the served ensemble was trained on padded ones, so
its baseline was not the served recipe. Only the baseline had finished (macro F1 0.382). That run was
discarded and every recipe restarted with padded photos. The rules above did not change.

## Round 2, written on 2026-12-24 after round 1 and before any use of the test photos

Round 1 (one run of each recipe, `runs.jsonl`): no recipe clearly beat the baseline (macro F1 0.385).
ConvNeXt-Tiny was highest (0.400, 95% interval of the gain -0.025 to 0.051). Adding NASA images for the
weak classes only took T1.5 and T3 to an F1 of zero. The likely reason is that the network
learned to tell NASA images from photos and used that as a sign of those classes.

This changes one rule: NASA images of all eight classes (still 2006 onwards) may now be used. Two ways are tried with
ConvNeXt-Tiny: training on both sources together, and training on NASA images first, then on the photos.
The baseline and plain ConvNeXt-Tiny are repeated with seeds 2 and 3.

The candidate is an average of three models, compared with the average of three baseline models under
step 1. Steps 1 and 2 are unchanged. This is the last round.

## Final candidate, named on 2026-12-24 before its other two runs

Average of three baseline models: macro F1 0.391. Three averages were looked at (ConvNeXt-Tiny with three
seeds: 0.406; two mixed averages: 0.423 and 0.400) and none had an interval of the gain that excluded zero.

`convnext_nasa_first` was the best single recipe (0.406) but had one run. The one final candidate is its
average over seeds 1, 2 and 3. It is judged by step 1 as written. If it fails, the test photos stay unused.

## Outcome

Step 1 failed. The candidate scored 0.402 against 0.391 for the baseline average, a gain of 0.012 with a
95% interval of -0.026 to 0.054 (`cross_validation.json`). More photos came within one class (90.3% against
86.6%) and mean class distance was lower (0.609 against 0.658), but that was not the rule. The 177 test
photos were not used and the served ensemble stays.
