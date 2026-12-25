import { Cyclone } from '../types/cyclone';
import { PredictionRun } from '../types/prediction';

/**
 * The 24-hour strengthen/hold/weaken label. It comes from the wind forecast, not from a model of its own.
 * The cut-offs and hit rates are measured for the models below on 122 held-out storms (v2: 3,137 forecasts,
 * ml/src/evaluation/intensity_trend.py; v3: 3,195 forecasts, ml/evaluation_reports/forecast_v3), so other models
 * and horizons get no label.
 */
const MEASURED: Record<string, { cutoffKts: number; Strengthen: number; Hold: number; Weaken: number }> = {
  'BaselineRidgeIntensityModel 2.0.0': { cutoffKts: 6, Strengthen: 43, Hold: 52, Weaken: 68 },
  'MultiWeatherIntensityModel 3.1.0': { cutoffKts: 7, Strengthen: 73, Hold: 70, Weaken: 75 },
  'GfsCorrectedIntensityModel 3.1.0': { cutoffKts: 7, Strengthen: 74, Hold: 68, Weaken: 74 },
};
const MEASURED_HORIZON_HOURS = 24;

export interface IntensityTrend {
  name: 'Strengthen' | 'Hold' | 'Weaken';
  changeKts: number;
  hitRatePercent: number; // how often this label was right on held-out storms
  meaning: string;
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
  if (changeKts >= measured.cutoffKts) {
    return { name: 'Strengthen', changeKts, hitRatePercent: measured.Strengthen, meaning: 'wind rises by 10 kt or more' };
  }
  if (changeKts <= -measured.cutoffKts) {
    return { name: 'Weaken', changeKts, hitRatePercent: measured.Weaken, meaning: 'wind falls by 10 kt or more' };
  }
  return { name: 'Hold', changeKts, hitRatePercent: measured.Hold, meaning: 'wind changes by less than 10 kt' };
}
