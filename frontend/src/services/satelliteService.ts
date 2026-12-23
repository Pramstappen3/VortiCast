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
  } | null;
}

/** Images from the live feed for one storm, newest first. Admin uploads have no capture time and are left out. */
export async function getLiveSatelliteImages(stormId: string): Promise<SatelliteImage[]> {
  const { items } = await apiGet<{ items: SatelliteImage[] }>(`/storms/${stormId}/satellite-images`, { items: [] });
  return items
    .filter((i) => i.captured_at_utc)
    .sort((a, b) => b.captured_at_utc!.localeCompare(a.captured_at_utc!));
}

export function satelliteImageUrl(image: SatelliteImage): string {
  return `${apiConfig.baseUrl}/storms/${image.storm_id}/satellite-images/${image.id}/file`;
}
