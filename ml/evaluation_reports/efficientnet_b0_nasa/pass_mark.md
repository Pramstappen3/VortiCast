# Pass mark for the model trained with NASA colour images

Written on 2026-12-23, before downloading the images or training.

**What is tried, once:** about 3,500 true-colour images from NASA GIBS, labelled with IBTrACS winds,
are added to the training photos (the photos count twice). Neighbouring classes share part of each
label, so that near misses cost less. Seeds 42, 43 and 44.

1. **Validation photos:** the mean of the three runs must have a higher macro F1 and a lower mean
   class distance than the mean of the three runs behind the served ensemble (0.369 and 0.692).
   Otherwise the test images are not used.
2. **Test photos, scored once:** the average of the three new models replaces the served ensemble only
   if all of these hold:
   - accuracy is at least 5 percentage points higher
   - macro F1 is higher
   - mean class distance is lower, and the paired bootstrap 95% interval excludes zero

The same 177 test photos were already used to compare earlier models, so a pass here is good
evidence but not a fully independent check.

## Outcome

3,444 NASA images were added. Step 1 failed: mean class distance improved (0.651 against 0.692) but
mean macro F1 did not (0.352 against 0.369). The test photos were not used and the served ensemble
stays. Averaging the three new models scored better than the served ensemble on every validation
measure (macro F1 0.369 against 0.356), but that was not the rule set beforehand.

A separate NASA test set was considered. Storms that no model had seen are too few in the strong
classes (T6: 23, T7: 6, T8: 0), so it could not measure F1 across all eight classes. No model was
scored on it.
