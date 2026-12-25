import { apiConfig, apiGet, apiPost } from './api';
import { PredictionRun, PredictionUpdateDelta } from '../types/prediction';
import { MOCK_PREDICTION_RUNS, MOCK_PREDICTION_UPDATES } from '../mocks/mockData';
import { classifyWindCategory } from '../utils/formatters';

export interface JavaPredictionResponse {
  id: number;
  storm_id: number;
  issued_at_utc: string;
  valid_at_utc: string;
  forecast_horizon_hours: number;
  predicted_latitude: number;
  predicted_longitude: number;
  predicted_wind_speed_kts: number;
  wind_speed_unit: string;
  model_name: string;
  model_version: string;
  intensity_model_name: string | null;
  intensity_model_version: string | null;
  input_snapshot_id: string;
  evaluation_metadata?: {
    /** About 7 of 10 real outcomes lie this close to the forecast. */
    forecast_ranges?: { track_km: number; wind_kts: number; weather_model_used: boolean };
    /** Version 3.2.0 and later: rises or falls by 10 kt or more in 24 hours. */
    intensity_label?: { name: 'Strengthen' | 'Hold' | 'Weaken'; sure: boolean; chances: Record<string, number>; reasons: string[] };
  } | null;
  status: string;
  created_at: string;
  intelligence?: {
    reliability_tier: string;
    reliability_basis: string;
    heuristic_score: number;
    input_quality_status: string;
    observation_count: number;
    missing_wind_count: number;
    missing_pressure_count: number;
    invalid_measurement_count: number;
    observation_gap_hours: number | null;
    is_stale_input: boolean;
    warnings: Array<{ code: string; severity: string; message: string }>;
    provenance: {
      track_model_name: string | null;
      track_model_version: string | null;
      intensity_model_name: string | null;
      intensity_model_version: string | null;
      provenance_complete: boolean;
      forecast_horizon_hours: number | null;
      input_observation_count: number;
      input_snapshot_id: string | null;
      environmental_features_used: boolean;
      authentic_environmental_features_ready: number;
    };
    limitations: string[];
  };
}

interface JavaPredictionHistoryResponse {
  storm_id: number;
  total: number;
  items: JavaPredictionResponse[];
}

export interface JavaPredictionComparisonResponse {
  current_prediction_id: number;
  previous_prediction_id: number;
  prediction_changed: boolean;
  track_shift_km: number | null;
  wind_speed_change_kts: number | null;
  model_version_changed: boolean;
  previous_model_version: string | null;
  current_model_version: string | null;
  previous_intensity_model_version?: string | null;
  current_intensity_model_version?: string | null;
  current_issued_at_utc?: string;
  summary?: string;
  evidence_completeness?: string;
  reason_codes?: string[];
  variables_changed: string[];
  change_attribution?: {
    method: string;
    factors: Array<{
      factor: string;
      label: string;
      previous_wind_kts: number;
      current_wind_kts: number;
      wind_change_kts: number;
      track_north_km: number;
      track_east_km: number;
    }>;
    unattributed_wind_kts: number;
    imputed_factors: string[];
  } | null;
  explanation_method: string;
  evidence: Array<{ metric: string; description: string }>;
  limitations: string[];
}

/** Average 24-hour track error on 124 held-out storms, by track model version (see README). v3 has a range for each forecast. */
const HELD_OUT_TRACK_ERROR_KM: Record<string, number> = { '1.0.0': 354, '2.0.0': 181 };

export const predictionService = {
  async generatePrediction(stormId: number, forecastHorizonHours = 24): Promise<JavaPredictionResponse> {
    return apiPost<{ storm_id: number; forecast_horizon_hours: number }, JavaPredictionResponse>(
      '/predictions',
      { storm_id: stormId, forecast_horizon_hours: forecastHorizonHours }
    );
  },

  async getPredictionHistory(stormId: string): Promise<JavaPredictionResponse[]> {
    const res = await apiGet<JavaPredictionHistoryResponse>(`/storms/${stormId}/predictions/history`);
    return res.items;
  },

  async getPredictionChanges(predictionId: number): Promise<JavaPredictionComparisonResponse> {
    return apiGet<JavaPredictionComparisonResponse>(`/predictions/${predictionId}/changes`);
  },

  async getPredictionForCyclone(cycloneId: string, cycloneName: string): Promise<PredictionRun | null> {
    if (apiConfig.useMock) {
      const fallback = MOCK_PREDICTION_RUNS[cycloneId] || null;
      return apiGet<PredictionRun | null>(`/storms/${cycloneId}/predictions/history`, fallback);
    }
    const history = await this.getPredictionHistory(cycloneId);
    if (history.length === 0) return null;
    const latest = history[history.length - 1];
    const windKts = latest.predicted_wind_speed_kts ?? 0;
    const ranges = latest.evaluation_metadata?.forecast_ranges;
    const category = classifyWindCategory(windKts);
    const trackLabel = `${latest.model_name || 'TrackModel'} v${latest.model_version || 'Not recorded'}`;
    const intensityLabel = latest.intensity_model_version
      ? `${latest.intensity_model_name || 'IntensityModel'} v${latest.intensity_model_version}`
      : 'Intensity: Not recorded';
    return {
      id: String(latest.id),
      cycloneId: String(latest.storm_id),
      cycloneName,
      modelName: `${trackLabel} | ${intensityLabel}`,
      modelShortCode: latest.model_version ? `v${latest.model_version}` : 'ML',
      issueTime: latest.issued_at_utc,
      intensityLabel: latest.evaluation_metadata?.intensity_label,
      intelligence: latest.intelligence
        ? {
            reliabilityTier: latest.intelligence.reliability_tier,
            reliabilityBasis: latest.intelligence.reliability_basis,
            heuristicScore: latest.intelligence.heuristic_score,
            inputQualityStatus: latest.intelligence.input_quality_status,
            observationCount: latest.intelligence.observation_count,
            missingWindCount: latest.intelligence.missing_wind_count,
            missingPressureCount: latest.intelligence.missing_pressure_count,
            invalidMeasurementCount: latest.intelligence.invalid_measurement_count,
            observationGapHours: latest.intelligence.observation_gap_hours,
            isStaleInput: latest.intelligence.is_stale_input,
            warnings: latest.intelligence.warnings,
            provenance: {
              trackModelName: latest.intelligence.provenance.track_model_name,
              trackModelVersion: latest.intelligence.provenance.track_model_version,
              intensityModelName: latest.intelligence.provenance.intensity_model_name,
              intensityModelVersion: latest.intelligence.provenance.intensity_model_version,
              provenanceComplete: latest.intelligence.provenance.provenance_complete,
              forecastHorizonHours: latest.intelligence.provenance.forecast_horizon_hours,
              inputObservationCount: latest.intelligence.provenance.input_observation_count,
              inputSnapshotId: latest.intelligence.provenance.input_snapshot_id,
              environmentalFeaturesUsed: latest.intelligence.provenance.environmental_features_used,
              authenticEnvironmentalFeaturesReady:
                latest.intelligence.provenance.authentic_environmental_features_ready,
            },
            limitations: latest.intelligence.limitations,
          }
        : undefined,
      points: [
        {
          id: `${latest.id}-f-${latest.forecast_horizon_hours}`,
          leadTimeHours: latest.forecast_horizon_hours,
          validTime: latest.valid_at_utc,
          timestamp: latest.valid_at_utc,
          lat: latest.predicted_latitude,
          lon: latest.predicted_longitude,
          windSpeedKnots: windKts,
          centralPressureHpa: undefined,
          uncertaintyRadiusKm: ranges?.track_km ?? HELD_OUT_TRACK_ERROR_KM[latest.model_version],
          isRange: ranges !== undefined,
          windRangeKnots: ranges?.wind_kts,
          intensityCategory: category,
          category,
          type: 'PREDICTED',
        },
      ],
    };
  },

  async getRecentPredictionUpdates(cycloneId: string, cycloneName: string): Promise<PredictionUpdateDelta[]> {
    if (apiConfig.useMock) {
      const fallback = MOCK_PREDICTION_UPDATES.filter((u) => u.cycloneId === cycloneId);
      return apiGet<PredictionUpdateDelta[]>('/predictions/updates', fallback);
    }
    const history = await this.getPredictionHistory(cycloneId);
    if (history.length < 2) return [];
    const latest = history[history.length - 1];
    const previous = history[history.length - 2];
    const cmp = await this.getPredictionChanges(latest.id);
    return [
      {
        id: String(cmp.current_prediction_id),
        cycloneId,
        cycloneName,
        timestamp: cmp.current_issued_at_utc || latest.issued_at_utc,
        leadTimeTarget: `+${latest.forecast_horizon_hours}h Forecast`,
        previousPrediction: {
          lat: previous.predicted_latitude,
          lon: previous.predicted_longitude,
          windSpeedKnots: previous.predicted_wind_speed_kts,
          timestamp: previous.issued_at_utc,
        },
        updatedPrediction: {
          lat: latest.predicted_latitude,
          lon: latest.predicted_longitude,
          windSpeedKnots: latest.predicted_wind_speed_kts,
          timestamp: latest.issued_at_utc,
        },
        trackShiftKm: cmp.track_shift_km ?? 0,
        intensityShiftKnots: cmp.wind_speed_change_kts ?? 0,
        explanation: cmp.summary || cmp.evidence.map((e) => e.description).join(' '),
        reasonCodes: cmp.reason_codes,
        evidenceCompleteness: cmp.evidence_completeness,
        modelVersionChanged: cmp.model_version_changed,
        previousModelVersion: cmp.previous_model_version,
        currentModelVersion: cmp.current_model_version,
        limitations: cmp.limitations,
        attribution: cmp.change_attribution
          ? {
              factors: cmp.change_attribution.factors.map((f) => ({
                factor: f.factor,
                label: f.label,
                windChangeKts: f.wind_change_kts,
                trackNorthKm: f.track_north_km,
                trackEastKm: f.track_east_km,
              })),
              unattributedWindKts: cmp.change_attribution.unattributed_wind_kts,
              imputedFactors: cmp.change_attribution.imputed_factors,
            }
          : undefined,
      },
    ];
  },
};
