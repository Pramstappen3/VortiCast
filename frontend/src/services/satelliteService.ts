import { apiConfig, apiGet } from './api';

export interface SatelliteImage {
  id: number;
  storm_id: number;
  source: string;
  captured_at_utc: string | null;
  uploaded_at_utc: string;
  latest_analysis: {
    status: string;
    predicted_t_number: string;
    confidence_score: number;
    model_version: string;
    storm_wind_kts?: number | null;
    strength_group?: string | null;
    group_confidence?: number | null;
  } | null;
}

/** Satellite images of one storm, newest first. Admin uploads have no capture time and come last. */
export async function getSatelliteImages(stormId: string): Promise<SatelliteImage[]> {
  const { items } = await apiGet<{ items: SatelliteImage[] }>(`/storms/${stormId}/satellite-images`, { items: [] });
  return [...items].sort((a, b) => (b.captured_at_utc ?? '').localeCompare(a.captured_at_utc ?? ''));
}

export function satelliteImageUrl(image: SatelliteImage): string {
  return `${apiConfig.baseUrl}/storms/${image.storm_id}/satellite-images/${image.id}/file`;
}
