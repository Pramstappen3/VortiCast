# Forecast models v3: rules

Written on 2026-12-25 before any v3 model was trained.

**Goal.** Lower the 24-hour track error (v2: 181 km) and wind error of the Ridge models.

**Test storms.** The same 124 storms that v2 was tested on (first position from 3 October 2025). They are not
used for training, for choosing features or settings, or for stopping. All choices are made by
cross-validation on earlier storms, with every storm in one fold only. The test storms are scored once with
the final models. v2 is scored on exactly the same forecasts.

**Two candidates.**
1. `history`: only the storm's own past track, wind and pressure, trained on storms since 1980.
2. `gfs`: the same, plus winds, pressure and humidity around the storm from NOAA's GFS weather model
   (archive from 2021). A forecast made at time t only uses the GFS run started at least 6 hours before t,
   because that run was published by then.

**Pass mark, for track and wind separately.** On the test storms the mean error is lower than v2's, and the 95%
interval of the difference (bootstrap over storms) excludes zero. A model that misses it is not served.

**Error ranges.** A range shown for a forecast must hold on the test storms: a "70%" circle has to contain
between 65% and 75% of the real positions, or it is not shown as 70%.

**Known limits.** The 3-hourly positions between the 6-hourly reports in IBTrACS are interpolated, so they
contain a little information from up to 3 hours later. Scores are therefore also given for the 6-hourly
reports alone. IBTrACS positions are cleaned up after the season, which makes them better than what is known
in real time.

## Outcome

Settings were chosen by five-fold cross-validation on 473 storms from March 2021 to October 2025. The test was then
run once (`test.json`): 6,437 forecasts, all with GFS data. 3,195 of them also have a wind reading at both ends.
One of the 124 storms is too short for a 24-hour forecast.

| 24-hour forecast | Mean track error | Mean wind error |
|---|---:|---:|
| No change of direction and speed / of wind | 198.1 km | 12.7 kt |
| v2 | 181.2 km | 11.3 kt |
| `history` (v3 without GFS) | 166.3 km | 9.3 kt |
| Storm movement in GFS alone | 98.3 km | - |
| **`gfs` (v3)** | **85.9 km** | **7.8 kt** |

- **Both parts pass.** Change against v2: track -105.3 to -85.6 km, wind -4.0 to -3.1 kt (95% intervals).
- Most of the gain on the track comes from GFS. Our correction takes a further 9.4 to 15.6 km off (95% interval).
- Ranges: the 70% circle held 67.9% of the positions, and the 70% wind range 66.4% of the winds. Both are inside
  the limits set above.
- The strengthen/hold/weaken label (cut-off 7 kt, chosen by cross-validation) was right in 70.9% of the forecasts,
  macro F1 0.712, against 52.2% and 0.527 for v2. It pointed the wrong way in 1.2%.

GFS data exist from March 2021. For older storms, or without internet, the app uses `history` and says so.

## Second candidate, written on 2026-12-25 after the test of v3 and before any ECMWF data was used

Idea: add the storm movement in two ECMWF models (AIFS, and IFS), because errors of different weather models
partly cancel out. Data exist from early 2024; for older storms these inputs are empty.

- A forecast made at time t uses the AIFS run of 6 hours before (published about 5 hours after its start) and
  the IFS run of 12 hours before (published about 7 to 8.5 hours after its start).
- It is compared with v3 by cross-validation on the training storms that have ECMWF data. It goes on only if the
  95% interval of the change in track or wind error excludes zero.
- Then it is scored once on the same 124 test storms. This is the second use of these storms by a v3 model, which
  has to be said with the result. It replaces v3 only if track error is lower with a 95% interval that
  excludes zero, and wind error is not higher.

**Cross-validation of the second candidate** (`ecmwf_cv.json`, 4,452 forecasts of 191 training storms from January
2024): track error 72.4 km against 86.0 km for v3, change -15.4 to -11.9 km; wind error 6.59 kt against 6.75 kt,
change -0.26 to -0.06 kt (95% intervals). It goes on to the test. Fixed before that test: the second stage has the
same settings as in this comparison (depth 3, 300 rounds) and averages three seeds. A forecast without any
ECMWF storm movement uses v3 unchanged. The version is called 3.1.0.

## Outcome of the second candidate (3.1.0)

Scored once (`test_v31.json`) on the same 6,437 forecasts. ECMWF data were missing for 4 of them, which used v3. This was the
second time that a v3 model was scored on these storms.

| 24-hour forecast | Mean track error | Mean wind error |
|---|---:|---:|
| v2 | 181.2 km | 11.3 kt |
| GFS alone | 98.2 km | - |
| IFS alone | 92.4 km | - |
| v3 (GFS and history) | 85.9 km | 7.7 kt |
| AIFS alone | 78.6 km | - |
| **3.1.0 (all of them)** | **69.5 km** | **7.3 kt** |

- **It passes and replaces v3.** Change against v3: track -18.8 to -14.3 km, wind -0.59 to -0.31 kt. Against v2: track
  -121.2 to -102.4 km, wind -4.5 to -3.5 kt (95% intervals).
- The 70% ranges held 67.8% of the positions and 70.3% of the winds.
- The strengthen/hold/weaken label (cut-off 7 kt, chosen by cross-validation) was right in 72.1% of the forecasts, macro F1
  0.725. It pointed the wrong way in 1.1%.
- Most of the skill comes from the weather models. AIFS alone is already far better than v2.
- 49 of the training times (1 to 13 March 2024) could not be downloaded and were left out. None is in the test period.

Precision and recall of the label on the same 3,195 test forecasts (worked out afterwards, nothing was changed):

| | Precision | Recall | F1 | Forecasts |
|---|---:|---:|---:|---:|
| Strengthen | 0.731 | 0.693 | 0.711 | 964 |
| Hold | 0.700 | 0.716 | 0.708 | 1,451 |
| Weaken | 0.749 | 0.764 | 0.756 | 780 |
| Macro average | 0.726 | 0.724 | 0.725 | 3,195 |

The position was within 100 km of the real one in 81% of the forecasts (v2: 28%), and within 200 km in 97% (v2: 67%).

# Version 3.2.0: hurricane models and "not sure" (written on 2026-12-25, before its test)

**Idea.** The wind and the strengthen / hold / weaken label also get the forecasts of hurricane models (SHIPS, LGEM, HWRF, HAFS, COAMPS-TC,
CHIPS and others) from NCAR's public archive. Only aids that exist when the forecast is made are used, not the official forecast of the same
hour. Inside the Atlantic and East Pacific there are many, elsewhere mostly CHIPS. The track stays as in 3.1.0. The label comes from a
classifier of its own. When its chance is below a limit, the app says "not sure" and why. The limit is the one that gives a label to 60% of
the held-out training forecasts.

**Pass mark**, on the test storms, for the same forecasts as 3.1.0: the mean wind error is lower with a 95% interval over storms that
excludes zero, and the macro F1 over **all** forecasts is not lower than that of 3.1.0. The F1 of the sure forecasts is always reported
together with their share and the F1 over all forecasts. It is the third time that a v3 model is scored on these storms.

## Outcome of version 3.2.0

Scored once on 2026-12-25 (`test_v32.json`): 3,195 wind forecasts of 122 test storms, the third time that a v3 model is scored on them.

| | 3.1.0 | 3.2.0 |
|---|---:|---:|
| Mean wind error | 7.29 kt | 7.15 kt (95% interval of the change -0.35 to +0.06) |
| Label, macro F1 over all forecasts | 0.725 | 0.735 (95% interval of the change -0.003 to +0.024) |
| Label, macro F1 over the sure forecasts | - | 0.836, for 63% of the forecasts |
| Label, exactly right: sure / not sure | - | 83% / 56% |

**It does not pass**: the wind error is lower, but the interval includes zero. The gain over all forecasts is not certain either. What does
hold on the test storms is the split into sure and not sure.

# High confidence (written on 2026-12-26, before the check)

A sure label of 3.2.0 is also called "high confidence" when its chance is at least **0.82**. The models stay the same. In cross-validation on
the training storms that is the surest 40% of the forecasts since 2024: macro F1 0.90, 90% right. It is shown in the app if, on the test
storms, at least 85% of these labels are right and their macro F1 is at least 0.85. The share of the forecasts is always reported with it.
The test storms were used for 3.2.0 before.

**Outcome** (`test_v32.json`): 44% of the 3,195 forecasts, 88.0% right, macro F1 0.882 (95% interval 0.853 to 0.906). The sure labels below
that limit are right 73% of the time, macro F1 0.71. It passes and is shown.
