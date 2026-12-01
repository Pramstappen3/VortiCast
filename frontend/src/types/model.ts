export interface LeadTimeMetric {
  leadTimeHours: number;
  label: string;
  vorticastMaeKm: number;
  ecmwfMaeKm: number;
  gfsMaeKm: number;
  intensityMaeKnots: number;
  sampleCount?: number;
}

export interface ModelPerformanceReport {
  evaluatedModel?: string;
  modelName?: string;
  version: string;
  validationSeason: string;
  overallTrackMaeKm: number;
  overallIntensityRmseKnots: number;
  dataFreshness?: string;
  isOfficialEvaluation?: boolean;
  notes?: string;
  metricsByLeadTime: LeadTimeMetric[];
  trainingNotes?: string;
}

export interface BackendTrackMetrics {
  mean_error_km: number | null;
  median_error_km: number | null;
  max_error_km: number | null;
  latitude_mae_deg: number | null;
  longitude_mae_deg: number | null;
}

export interface BackendIntensityMetrics {
  wind_mae_kts: number | null;
  wind_rmse_kts: number | null;
}

export interface BackendModelEvaluation {
  evaluation_id: string;
  evaluated_at_utc: string;
  model_name: string;
  model_version: string;
  dataset_name: string;
  dataset_version: string | null;
  dataset_split: string;
  evaluation_method: string;
  forecast_horizon_hours: number;
  track_sample_count: number;
  intensity_sample_count: number;
  track_metrics: BackendTrackMetrics;
  intensity_metrics: BackendIntensityMetrics;
  limitations: string[];
}

export interface BackendEvaluationUnavailable {
  available: false;
  message: string;
}

export type LatestEvaluationResponse = BackendModelEvaluation | BackendEvaluationUnavailable;

export interface BackendEvaluationHistoryResponse {
  total: number;
  page: number;
  size: number;
  items: BackendModelEvaluation[];
}

export interface TrainingRunItem {
  id: number;
  run_id: string;
  model_family: string;
  model_version: string;
  status: string;
  dataset_name: string;
  dataset_version: string | null;
  dataset_sha256: string;
  dataset_row_count: number;
  storm_count: number;
  train_storm_count: number;
  val_storm_count: number;
  test_storm_count: number;
  forecast_horizon_hours: number;
  random_seed: number;
  python_version: string | null;
  git_commit: string | null;
  duration_seconds: number | null;
  hyperparameters: Record<string, unknown>;
  validation_metrics: Record<string, unknown>;
  test_metrics: Record<string, unknown>;
  error_summary: string | null;
  started_at_utc: string;
  completed_at_utc: string | null;
}

export interface TrainingRunListResponse {
  total: number;
  page: number;
  size: number;
  items: TrainingRunItem[];
}

export interface ModelLifecycleItem {
  id: number;
  model_name: string;
  model_version: string;
  training_run_id_str: string | null;
  evaluation_id: string | null;
  lifecycle_state: string;
  track_artifact_sha256: string;
  intensity_artifact_sha256: string;
  checksum_verified: boolean;
  promotion_eligible: boolean;
  eligibility_reasons: string[];
  reviewer_notes: string | null;
  approved_by: string | null;
  approved_at_utc: string | null;
  created_at_utc: string;
}

export interface ModelLifecycleListResponse {
  total: number;
  page: number;
  size: number;
  items: ModelLifecycleItem[];
}
