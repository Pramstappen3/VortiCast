import { Cyclone } from '../types/cyclone';
import { PredictionRun } from '../types/prediction';

/**
 * The 24-hour strengthen/hold/weaken label. From version 3.2.0 on it has a model of its own, which can say that it is
 * not sure. Older versions take it from the wind forecast.
 * The cut-offs and hit rates are measured for the models below on 122 held-out storms (v2: 3,137 forecasts,
 * ml/src/evaluation/intensity_trend.py; v3: 3,195 forecasts, ml/evaluation_reports/forecast_v3), so other models
 * and horizons get no label.
 */
const MEASURED: Record<string, { cutoffKts: number; Strengthen: number; Hold: number; Weaken: number }> = {
  'BaselineRidgeIntensityModel 2.0.0': { cutoffKts: 6, Strengthen: 43, Hold: 52, Weaken: 68 },
  'MultiWeatherIntensityModel 3.1.0': { cutoffKts: 7, Strengthen: 73, Hold: 70, Weaken: 75 },
  'MultiWeatherIntensityModel 3.2.0': { cutoffKts: 7, Strengthen: 73, Hold: 74, Weaken: 70 }, // when it is sure, but not highly
  'GfsCorrectedIntensityModel 3.2.0': { cutoffKts: 7, Strengthen: 74, Hold: 68, Weaken: 74 },
  'GfsCorrectedIntensityModel 3.1.0': { cutoffKts: 7, Strengthen: 74, Hold: 68, Weaken: 74 },
};
/** Sure labels with at least this chance are called high confidence: 44% of the test forecasts, macro F1 0.88. */
const HIGH_CHANCE = 0.82;
const HIGH_HIT_RATE = { Strengthen: 90, Hold: 87, Weaken: 87 };
const MEANING = {
  Strengthen: 'wind rises by 10 kt or more',
  Hold: 'wind changes by less than 10 kt',
  Weaken: 'wind falls by 10 kt or more',
};
const MEASURED_HORIZON_HOURS = 24;

export interface IntensityTrend {
  name: 'Strengthen' | 'Hold' | 'Weaken';
  changeKts: number;
  hitRatePercent: number; // how often this label was right on held-out storms
  meaning: string;
  highConfidence?: boolean;
  unsure?: { chancePercent: number; reasons: string[] }; // set when the model does not commit to the label
}

export function getIntensityTrend(prediction: PredictionRun, cyclone: Cyclone): IntensityTrend | null {
  const wind = cyclone.current?.windSpeedKnots;
  const point = prediction.points.find((p) => p.leadTimeHours === MEASURED_HORIZON_HOURS);
  if (wind == null || !point) return null;
  const model = prediction.intelligence?.provenance;
  const measured = model && MEASURED[`${model.intensityModelName} ${model.intensityModelVersion}`];
  if (!measured) return null;
  // An older forecast must not be compared with a newer position.
  if (new Date(prediction.issueTime).getTime() !== new Date(cyclone.current!.timestamp).getTime()) return null;

  const changeKts = Math.round((point.windSpeedKnots - wind) * 10) / 10;
  const own = prediction.intensityLabel;
  if (own) {
    const highConfidence = own.sure && own.chances[own.name] >= HIGH_CHANCE;
    return {
      name: own.name, changeKts, meaning: MEANING[own.name], highConfidence,
      hitRatePercent: highConfidence ? HIGH_HIT_RATE[own.name] : measured[own.name],
      unsure: own.sure ? undefined : { chancePercent: Math.round(own.chances[own.name] * 100), reasons: own.reasons },
    };
  }
  if (changeKts >= measured.cutoffKts) {
    return { name: 'Strengthen', changeKts, hitRatePercent: measured.Strengthen, meaning: MEANING.Strengthen };
  }
  if (changeKts <= -measured.cutoffKts) {
    return { name: 'Weaken', changeKts, hitRatePercent: measured.Weaken, meaning: MEANING.Weaken };
  }
  return { name: 'Hold', changeKts, hitRatePercent: measured.Hold, meaning: MEANING.Hold };
}
