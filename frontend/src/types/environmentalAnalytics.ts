export interface EnvironmentalAnalyticsOverview {
  total_datasets: number;
  real_datasets: number;
  synthetic_datasets: number;
  total_environmental_observations: number;
  real_environmental_observations: number;
  synthetic_environmental_observations: number;
  total_engineered_features: number;
  real_engineered_features: number;
  synthetic_engineered_features: number;
  total_feature_runs: number;
  completed_feature_runs: number;
  failed_feature_runs: number;
  total_ingestion_runs: number;
  successful_ingestion_runs: number;
  failed_ingestion_runs: number;
  latest_ingestion_timestamp_utc: string | null;
  latest_feature_generation_timestamp_utc: string | null;
  includes_synthetic: boolean;
  limitations: string[];
}

export interface DatasetCoverageItem {
  id: number;
  dataset_key: string;
  dataset_type: string;
  data_category: string;
  source_name: string;
  source_version: string | null;
  variable_name: string;
  units: string;
  geographic_coverage: string | null;
  coverage_start_utc: string | null;
  coverage_end_utc: string | null;
  spatial_resolution: string | null;
  temporal_resolution: string | null;
  observation_count: number;
  is_synthetic: boolean;
  checksum_sha256: string | null;
}

export interface EnvironmentalDatasetCoverageResponse {
  total: number;
  page: number;
  size: number;
  includes_synthetic: boolean;
  items: DatasetCoverageItem[];
  limitations: string[];
}

export interface VariableSummary {
  variable: string;
  units: string;
  valid_count: number;
  unavailable_count: number;
  min: number | null;
  max: number | null;
  average: number | null;
}

export interface TimePeriodBucket {
  period: string;
  sst_valid_count: number;
  sst_avg_c: number | null;
  tchp_valid_count: number;
  tchp_avg_kj_cm2: number | null;
}

export interface DatasetVariableComparison {
  dataset_key: string;
  dataset_type: string;
  source_name: string;
  units: string;
  is_synthetic: boolean;
  valid_count: number;
  min: number | null;
  max: number | null;
  average: number | null;
}

export interface EnvironmentalVariableAnalyticsResponse {
  includes_synthetic: boolean;
  sst: VariableSummary;
  tchp: VariableSummary;
  time_distribution: TimePeriodBucket[];
  dataset_comparisons: DatasetVariableComparison[];
  limitations: string[];
}

export interface EnvironmentalFeatureQualityResponse {
  includes_synthetic: boolean;
  total_features: number;
  completeness_breakdown: Record<string, number>;
  sst_mapping_quality_breakdown: Record<string, number>;
  tchp_mapping_quality_breakdown: Record<string, number>;
  historical_as_of_count: number;
  non_historical_count: number;
  real_feature_count: number;
  synthetic_feature_count: number;
  total_feature_runs: number;
  completed_runs: number;
  failed_runs: number;
  run_success_rate: number | null;
  limitations: string[];
}

export interface CycloneVariableSummary {
  units: string;
  available_count: number;
  unavailable_count: number;
  min: number | null;
  max: number | null;
  average: number | null;
  quality_breakdown: Record<string, number>;
}

export interface CycloneEnvironmentalAnalyticsResponse {
  storm_id: number;
  external_id: string;
  name: string | null;
  basin: string;
  total_storm_observations: number;
  usable_feature_records: number;
  observation_coverage_ratio: number | null;
  includes_synthetic: boolean;
  has_records: boolean;
  sst: CycloneVariableSummary;
  tchp: CycloneVariableSummary;
  completeness_breakdown: Record<string, number>;
  historical_as_of_count: number;
  non_historical_count: number;
  limitations: string[];
}

export interface GenerationHistoryItem {
  run_id: number;
  storm_id: number;
  storm_external_id: string;
  storm_name: string | null;
  feature_version: string;
  historical_as_of_mode: boolean;
  allow_synthetic: boolean;
  status: string;
  observations_evaluated: number;
  features_inserted: number;
  features_updated: number;
  features_rejected: number;
  error_summary: string | null;
  started_at_utc: string;
  completed_at_utc: string | null;
}

export interface EnvironmentalGenerationHistoryResponse {
  total: number;
  page: number;
  size: number;
  includes_synthetic: boolean;
  items: GenerationHistoryItem[];
  limitations: string[];
}

/** Sea temperature and ocean heat at one stored storm position */
export interface StormOceanPoint {
  storm_observation_time_utc: string;
  sst_c: number | null;
  tchp_kj_cm2: number | null;
}
