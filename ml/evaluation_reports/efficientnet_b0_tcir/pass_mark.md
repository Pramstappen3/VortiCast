# Pass mark for the TCIR-pretrained satellite model

Written on 2026-12-23, before any training on TCIR.

1. Train the current recipe with and without TCIR pretraining, using seeds 42, 43 and 44.
   Everything except the starting weights is identical.
2. Using validation images only, pretraining must give a higher mean macro F1 and a lower mean
   class distance (average number of T classes between prediction and label) than the same
   recipe without it. The candidate is the pretrained run with the lowest validation loss.
3. The candidate is then scored once on the test images against the served model
   (`efficientnet_b0_finetuned`). It replaces the served model only if all of these hold:
   - accuracy is at least 5 percentage points higher
   - macro F1 is higher
   - mean class distance is lower, and the paired bootstrap 95% interval of that difference
     excludes zero

If any check fails, the served model stays.

## Follow-up, written after the validation result and before any use of the test images

TCIR pretraining failed step 2 (macro F1 0.348 against 0.369, class distance tied at 0.692), so
no TCIR model was tested. The three runs without TCIR all beat the served model on validation.
This idea came from looking at those results, so it gets one attempt:

- The candidate is the average of the class probabilities of the runs without TCIR, seeds 42, 43
  and 44, all three with equal weight.
- It is scored once on the test images against the served model, with the three checks of step 3.
- If any check fails, the served model stays and no other variant is tried on the test images.
