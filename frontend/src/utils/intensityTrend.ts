import { Cyclone } from '../types/cyclone';
import { PredictionRun } from '../types/prediction';

/**
 * The 24-hour strengthen/hold/weaken label. It comes from the wind forecast, not from a model of its own.
 * The cut-off and hit rates are measured by ml/src/evaluation/intensity_trend.py for the model version below
 * (3,137 forecasts, 122 held-out storms), so other versions and horizons get no label.
 */
const MEASURED_MODEL_VERSION = '2.0.0';
const MEASURED_HORIZON_HOURS = 24;
const CUTOFF_KTS = 6;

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
  if (prediction.intelligence?.provenance.intensityModelVersion !== MEASURED_MODEL_VERSION) return null;
  // An older forecast must not be compared with a newer position.
  if (new Date(prediction.issueTime).getTime() !== new Date(cyclone.current!.timestamp).getTime()) return null;

  const changeKts = Math.round((point.windSpeedKnots - wind) * 10) / 10;
  if (changeKts >= CUTOFF_KTS) {
    return { name: 'Strengthen', changeKts, hitRatePercent: 43, meaning: 'wind rises by 10 kt or more' };
  }
  if (changeKts <= -CUTOFF_KTS) {
    return { name: 'Weaken', changeKts, hitRatePercent: 68, meaning: 'wind falls by 10 kt or more' };
  }
  return { name: 'Hold', changeKts, hitRatePercent: 52, meaning: 'wind changes by less than 10 kt' };
}
