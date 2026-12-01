import { apiGet } from './api';
import {
  BackendEvaluationHistoryResponse,
  LatestEvaluationResponse,
  ModelLifecycleListResponse,
  TrainingRunListResponse,
} from '../types/model';

export const modelService = {
  async getLatestEvaluation(): Promise<LatestEvaluationResponse> {
    return apiGet<LatestEvaluationResponse>('/models/performance/latest');
  },

  async getEvaluationHistory(
    page = 0,
    size = 20,
    modelName?: string
  ): Promise<BackendEvaluationHistoryResponse> {
    const params = new URLSearchParams({
      page: String(page),
      size: String(size),
    });
    if (modelName && modelName.trim()) {
      params.set('model_name', modelName.trim());
    }
    return apiGet<BackendEvaluationHistoryResponse>(
      `/models/performance/history?${params.toString()}`
    );
  },

  async getTrainingRuns(page = 0, size = 10): Promise<TrainingRunListResponse> {
    return apiGet<TrainingRunListResponse>(`/models/training/runs?page=${page}&size=${size}`);
  },

  async getLifecycleRecords(page = 0, size = 10): Promise<ModelLifecycleListResponse> {
    return apiGet<ModelLifecycleListResponse>(`/models/lifecycle?page=${page}&size=${size}`);
  },
};
