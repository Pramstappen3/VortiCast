import { apiGet } from './api';
import {
  CycloneEnvironmentalAnalyticsResponse,
  EnvironmentalAnalyticsOverview,
  EnvironmentalDatasetCoverageResponse,
  EnvironmentalFeatureQualityResponse,
  EnvironmentalGenerationHistoryResponse,
  EnvironmentalVariableAnalyticsResponse,
  StormOceanPoint,
} from '../types/environmentalAnalytics';

export const environmentalAnalyticsService = {
  getOverview(includeSynthetic = false): Promise<EnvironmentalAnalyticsOverview> {
    return apiGet<EnvironmentalAnalyticsOverview>(
      `/analytics/environmental/overview?include_synthetic=${includeSynthetic}`
    );
  },

  getDatasets(includeSynthetic = false, page = 0, size = 50): Promise<EnvironmentalDatasetCoverageResponse> {
    return apiGet<EnvironmentalDatasetCoverageResponse>(
      `/analytics/environmental/datasets?include_synthetic=${includeSynthetic}&page=${page}&size=${size}`
    );
  },

  getVariables(includeSynthetic = false): Promise<EnvironmentalVariableAnalyticsResponse> {
    return apiGet<EnvironmentalVariableAnalyticsResponse>(
      `/analytics/environmental/variables?include_synthetic=${includeSynthetic}`
    );
  },

  getFeatureQuality(includeSynthetic = false): Promise<EnvironmentalFeatureQualityResponse> {
    return apiGet<EnvironmentalFeatureQualityResponse>(
      `/analytics/environmental/feature-quality?include_synthetic=${includeSynthetic}`
    );
  },

  getCycloneAnalytics(
    stormId: string | number,
    includeSynthetic = false
  ): Promise<CycloneEnvironmentalAnalyticsResponse> {
    return apiGet<CycloneEnvironmentalAnalyticsResponse>(
      `/analytics/environmental/cyclones/${stormId}?include_synthetic=${includeSynthetic}`
    );
  },

  async getStormOceanPoints(stormId: string | number): Promise<StormOceanPoint[]> {
    const res = await apiGet<{ items: StormOceanPoint[] }>(
      `/storms/${stormId}/environmental-features?historical_as_of_mode=true&size=500`
    );
    return res.items;
  },

  getGenerationHistory(
    includeSynthetic = false,
    page = 0,
    size = 20
  ): Promise<EnvironmentalGenerationHistoryResponse> {
    return apiGet<EnvironmentalGenerationHistoryResponse>(
      `/analytics/environmental/generation-history?include_synthetic=${includeSynthetic}&page=${page}&size=${size}`
    );
  },
};
