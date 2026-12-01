import { apiConfig, apiGet } from './api';
import { Cyclone, CycloneBasin, CycloneSummaryStats } from '../types/cyclone';
import { classifyWindCategory } from '../utils/formatters';
import {
  MOCK_CYCLONES,
  MOCK_SUMMARY_STATS,
  MOCK_HISTORICAL_ARCHIVE,
  HistoricalCycloneArchiveRecord,
} from '../mocks/mockData';

interface JavaStormDto {
  id: number;
  external_id: string;
  name: string | null;
  basin: string;
  start_time: string | null;
  end_time: string | null;
  data_source: string;
}

interface JavaStormListResponse {
  total: number;
  items: JavaStormDto[];
}

interface JavaStormAnalyticsDto {
  storm_id: number;
  external_id: string;
  name: string | null;
  basin: string;
  total_observations: number;
  start_time: string | null;
  end_time: string | null;
  duration_hours: number;
  max_wind_speed_kts: number | null;
  min_central_pressure_mb: number | null;
  cumulative_distance_km: number;
  average_speed_kmh: number | null;
  track: Array<{
    timestamp_utc: string;
    latitude: number;
    longitude: number;
    wind_speed_kts: number | null;
    central_pressure_mb: number | null;
  }>;
}

function mapAnalyticsToCyclone(a: JavaStormAnalyticsDto): Cyclone {
  const track = a.track ?? [];
  const latest = track.length > 0 ? track[track.length - 1] : undefined;
  const windKts = latest?.wind_speed_kts ?? a.max_wind_speed_kts ?? 0;
  const pressureHpa = latest?.central_pressure_mb ?? a.min_central_pressure_mb ?? 0;
  const category = classifyWindCategory(windKts);

  return {
    id: String(a.storm_id),
    name: a.name || a.external_id,
    code: a.external_id,
    basin: a.basin as CycloneBasin,
    status: 'ACTIVE',
    current: {
      timestamp: latest?.timestamp_utc ?? a.end_time ?? new Date().toISOString(),
      lat: latest?.latitude ?? 0,
      lon: latest?.longitude ?? 0,
      windSpeedKnots: windKts,
      windSpeedKmh: Math.round(windKts * 1.852),
      centralPressureHpa: pressureHpa,
      movementDirection: 'N/A',
      movementSpeedKmh: Math.round(a.average_speed_kmh ?? 0),
      status: 'ACTIVE',
      category,
    },
    history: track.map((pt, idx) => {
      const ptWind = pt.wind_speed_kts ?? 0;
      return {
        id: `${a.storm_id}-obs-${idx}`,
        lat: pt.latitude,
        lon: pt.longitude,
        timestamp: pt.timestamp_utc,
        windSpeedKnots: ptWind,
        centralPressureHpa: pt.central_pressure_mb ?? undefined,
        category: classifyWindCategory(pt.wind_speed_kts),
        type: 'OBSERVED' as const,
      };
    }),
    alertLevel: windKts >= 64 ? 'WARNING' : windKts >= 34 ? 'WATCH' : 'ADVISORY',
    landfallThreat: false,
    affectedRegions: [],
  };
}

export const cycloneService = {
  async getSummaryStats(): Promise<CycloneSummaryStats> {
    if (apiConfig.useMock) {
      return apiGet<CycloneSummaryStats>('/storms', MOCK_SUMMARY_STATS);
    }
    const [list, overview] = await Promise.all([
      apiGet<JavaStormListResponse>('/storms'),
      apiGet<{
        total_cyclones: number;
        max_recorded_wind_kts: number | null;
        last_observation_utc: string | null;
      }>('/analytics/overview').catch(() => null),
    ]);
    return {
      activeCount: list.total,
      strongestWindKnots: overview?.max_recorded_wind_kts ?? 0,
      strongestStormName: list.items[0]?.name || list.items[0]?.external_id || 'Unavailable',
      averageConfidencePct: null,
      lastUpdatedTimestamp: overview?.last_observation_utc ?? new Date().toISOString(),
    };
  },

  async getActiveCyclones(): Promise<Cyclone[]> {
    if (apiConfig.useMock) {
      return apiGet<Cyclone[]>('/storms', MOCK_CYCLONES);
    }
    const list = await apiGet<JavaStormListResponse>('/storms?limit=20');
    const analytics = await Promise.all(
      list.items.map((s) => apiGet<JavaStormAnalyticsDto>(`/storms/${s.id}/analytics`))
    );
    return analytics.map(mapAnalyticsToCyclone);
  },

  async getCycloneById(id: string): Promise<Cyclone | null> {
    if (apiConfig.useMock) {
      const defaultItem = MOCK_CYCLONES.find((c) => c.id === id) || null;
      return apiGet<Cyclone | null>(`/storms/${id}/analytics`, defaultItem);
    }
    const analytics = await apiGet<JavaStormAnalyticsDto>(`/storms/${id}/analytics`);
    return mapAnalyticsToCyclone(analytics);
  },

  async getHistoricalArchive(basinFilter?: string, yearFilter?: number): Promise<HistoricalCycloneArchiveRecord[]> {
    if (apiConfig.useMock) {
      return apiGet<HistoricalCycloneArchiveRecord[]>('/storms', MOCK_HISTORICAL_ARCHIVE);
    }
    const params = new URLSearchParams({ limit: '100' });
    if (basinFilter && basinFilter !== 'ALL') {
      params.set('basin', basinFilter);
    }
    if (yearFilter) {
      params.set('year', String(yearFilter));
    }
    const list = await apiGet<JavaStormListResponse>(`/storms?${params.toString()}`);
    return list.items.map((s) => ({
      id: String(s.id),
      name: s.name || s.external_id,
      year: s.start_time ? new Date(s.start_time).getUTCFullYear() : 0,
      basin: s.basin as CycloneBasin,
      peakCategory: s.data_source,
      maxWindKnots: 0,
      minPressureHpa: 0,
      fatalitiesEstimate: '0',
      damageEstimateUsd: '$0',
      durationDays: 0,
      summary: `${s.data_source} storm record (${s.external_id})`,
    }));
  },

  async getAnalyticsOverview(): Promise<{
    total_cyclones: number;
    total_observations: number;
    cyclones_with_sufficient_observations: number;
    first_observation_utc: string | null;
    last_observation_utc: string | null;
    max_recorded_wind_kts: number | null;
    avg_recorded_wind_kts: number | null;
    wind_speed_unit: string;
    limitations: string[];
  }> {
    return apiGet('/analytics/overview');
  },

  async getCycloneFrequency(): Promise<{
    by_year: Array<{ year: number; cyclone_count: number }>;
    by_month: Array<{ month: number; month_label: string; cyclone_count: number }>;
    dataset_period_note: string;
  }> {
    return apiGet('/analytics/cyclones/frequency');
  },

  async compareCyclones(ids: string[]): Promise<{
    cyclones: Array<{
      storm_id: number;
      external_id: string;
      name: string | null;
      basin: string;
      observation_count: number;
      duration_hours: number;
      track_displacement_km: number;
      max_wind_kts: number | null;
      avg_wind_kts: number | null;
      min_pressure_mb: number | null;
      wind_speed_unit: string;
    }>;
    limitations: string[];
  }> {
    return apiGet(`/analytics/cyclones/compare?ids=${ids.join(',')}`);
  },
};
