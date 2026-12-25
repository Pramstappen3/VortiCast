import { apiConfig, apiGet } from './api';
import { Cyclone, CycloneBasin, CycloneSummaryStats } from '../types/cyclone';
import { classifyWindCategory, compassDirection } from '../utils/formatters';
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
  max_wind_speed_kts: number | null;
  min_central_pressure_mb: number | null;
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
  // Wind and pressure are often missing from the newest row, so show the last recorded value.
  const newestFirst = [...track].reverse();
  const windKts = newestFirst.find((pt) => pt.wind_speed_kts !== null)?.wind_speed_kts ?? null;
  const pressureHpa = newestFirst.find((pt) => pt.central_pressure_mb !== null)?.central_pressure_mb ?? undefined;
  const direction = track.length > 1 ? compassDirection(track[track.length - 2], track[track.length - 1]) : null;
  const category = classifyWindCategory(windKts);

  return {
    id: String(a.storm_id),
    name: a.name || a.external_id,
    code: a.external_id,
    basin: a.basin as CycloneBasin,
    status: 'ACTIVE',
    // No stored position means no current observation, rather than a made-up one at 0°, 0°.
    current: latest && {
      timestamp: latest.timestamp_utc,
      lat: latest.latitude,
      lon: latest.longitude,
      windSpeedKnots: windKts,
      centralPressureHpa: pressureHpa,
      movementDirection: direction ?? 'N/A',
      movementSpeedKmh: Math.round(a.average_speed_kmh ?? 0),
      status: 'ACTIVE',
      category,
    },
    history: track.map((pt, idx) => {
      return {
        id: `${a.storm_id}-obs-${idx}`,
        lat: pt.latitude,
        lon: pt.longitude,
        timestamp: pt.timestamp_utc,
        windSpeedKnots: pt.wind_speed_kts,
        centralPressureHpa: pt.central_pressure_mb ?? undefined,
        category: classifyWindCategory(pt.wind_speed_kts),
        type: 'OBSERVED' as const,
      };
    }),
    alertLevel: (windKts ?? 0) >= 64 ? 'WARNING' : (windKts ?? 0) >= 34 ? 'WATCH' : 'ADVISORY',
    affectedRegions: [],
  };
}

/** How many of the latest storms are on the map from the start. */
export const LATEST_STORMS = 20;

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
        max_recorded_wind_storm: string | null;
        last_observation_utc: string | null;
      }>('/analytics/overview').catch(() => null),
    ]);
    return {
      activeCount: list.total,
      strongestWindKnots: overview?.max_recorded_wind_kts ?? 0,
      strongestStormName: overview?.max_recorded_wind_storm ?? 'Unavailable',
      averageConfidencePct: null,
      lastUpdatedTimestamp: overview?.last_observation_utc ?? new Date().toISOString(),
    };
  },

  /** The storms that were observed last, with their tracks, and the demo storms, which newer storms would push out. */
  async getActiveCyclones(): Promise<Cyclone[]> {
    if (apiConfig.useMock) {
      return apiGet<Cyclone[]>('/storms', MOCK_CYCLONES);
    }
    const [recent, demo] = await Promise.all([
      apiGet<JavaStormListResponse>(`/storms?latest=true&limit=${LATEST_STORMS}`),
      apiGet<JavaStormListResponse>('/storms?search=DEMO&limit=5'),
    ]);
    const storms = [...recent.items, ...demo.items.filter((d) => !recent.items.some((r) => r.id === d.id))];
    const analytics = await Promise.all(
      storms.map((s) => apiGet<JavaStormAnalyticsDto>(`/storms/${s.id}/analytics`))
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

  /** Every stored storm, newest first. Values that were never recorded are null. */
  async getHistoricalArchive(): Promise<HistoricalCycloneArchiveRecord[]> {
    if (apiConfig.useMock) {
      return apiGet<HistoricalCycloneArchiveRecord[]>('/storms', MOCK_HISTORICAL_ARCHIVE);
    }
    const pageSize = 200;
    const loadPage = (skip: number) => apiGet<JavaStormListResponse>(`/storms?limit=${pageSize}&skip=${skip}`);
    const first = await loadPage(0);
    const skips = Array.from({ length: Math.ceil(first.total / pageSize) - 1 }, (_, i) => (i + 1) * pageSize);
    const rest = await Promise.all(skips.map(loadPage));
    return [first, ...rest]
      .flatMap((page) => page.items)
      .sort((a, b) => (b.start_time ?? '').localeCompare(a.start_time ?? ''))
      .map((s) => ({
        id: String(s.id),
        name: s.name || s.external_id,
        code: s.external_id,
        lastSeen: s.end_time,
        year: s.start_time ? new Date(s.start_time).getUTCFullYear() : null,
        basin: s.basin,
        peakCategory: classifyWindCategory(s.max_wind_speed_kts),
        maxWindKnots: s.max_wind_speed_kts,
        minPressureHpa: s.min_central_pressure_mb,
        durationDays:
          s.start_time && s.end_time
            ? Math.round((new Date(s.end_time).getTime() - new Date(s.start_time).getTime()) / 8_640_000) / 10
            : null,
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
