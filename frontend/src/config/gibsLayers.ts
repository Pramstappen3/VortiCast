export interface LiveSatellite {
  id: string; // NASA GIBS layer
  name: string;
  centerLon: number;
}

export interface GibsLayerConfig {
  id: string;
  label: string;
  category: 'Visible' | 'Infrared' | 'Precipitation';
  description: string;
  format: 'jpg' | 'png';
  tileMatrixSet: string;
  maxNativeZoom: number;
  startDate: string; // YYYY-MM-DD (inclusive)
  live?: LiveSatellite[]; // Set for layers that show the newest image instead of a chosen day
  fillFrom?: string[]; // NASA GIBS layers of other satellites that fill the gaps between this one's passes
  worldMap?: boolean; // Set for EUMETSAT's joined picture of all weather satellites
  note?: string; // What the user should know about empty areas
  attribution: string;
}

export const GIBS_BASE_URL = 'https://gibs.earthdata.nasa.gov/wmts/epsg3857/best';
export const GIBS_DEFAULT_ATTRIBUTION =
  'Imagery provided by services from the Global Imagery Browse Services (GIBS), operated by the NASA/GSFC/Earth Science Data and Information System (ESDIS).';

export const WORLD_WMS_URL = 'https://view.eumetsat.int/geoserver/wms';
export const WORLD_LAYER_ID = 'mumi:worldcloudmap_ir108';

export const LIVE_REFRESH_MS = 10 * 60 * 1000;

export const GIBS_LAYERS: GibsLayerConfig[] = [
  {
    id: 'VIIRS_NOAA20_CorrectedReflectance_TrueColor',
    label: 'VIIRS NOAA-20 — True Color (Visible)',
    category: 'Visible',
    description: 'Daily global true-color image from NOAA-20 VIIRS.',
    format: 'jpg',
    tileMatrixSet: 'GoogleMapsCompatible_Level9',
    maxNativeZoom: 9,
    startDate: '2018-01-05',
    fillFrom: ['VIIRS_NOAA21_CorrectedReflectance_TrueColor', 'MODIS_Aqua_CorrectedReflectance_TrueColor'],
    attribution: GIBS_DEFAULT_ATTRIBUTION,
  },
  {
    id: WORLD_LAYER_ID,
    label: 'WORLDWIDE — Infrared, no gaps',
    category: 'Infrared',
    description: 'Joined infrared picture from the weather satellites around the equator, including the Indian Ocean.',
    format: 'png',
    tileMatrixSet: '',
    maxNativeZoom: 7,
    startDate: '2021-06-07',
    worldMap: true,
    attribution: 'Contains modified EUMETSAT Meteosat data',
  },
  {
    id: 'LIVE_INFRARED',
    label: 'LIVE — Infrared, every 10 min',
    category: 'Infrared',
    description: 'Newest infrared images from GOES-East, GOES-West and Himawari. No cover over most of the Indian Ocean, Africa and Europe.',
    format: 'png',
    tileMatrixSet: 'GoogleMapsCompatible_Level6',
    maxNativeZoom: 6,
    startDate: '2019-08-06',
    attribution: GIBS_DEFAULT_ATTRIBUTION,
    live: [
      { id: 'GOES-East_ABI_Band13_Clean_Infrared', name: 'GOES-East', centerLon: -75.2 },
      { id: 'GOES-West_ABI_Band13_Clean_Infrared', name: 'GOES-West', centerLon: -137.2 },
      { id: 'Himawari_AHI_Band13_Clean_Infrared', name: 'Himawari', centerLon: 140.7 },
    ],
  },
  {
    id: 'MODIS_Terra_CorrectedReflectance_TrueColor',
    label: 'MODIS Terra — True Color (Visible)',
    category: 'Visible',
    description: 'Daily global true-color reflectance (250m) for cloud structure and eye visibility.',
    format: 'jpg',
    tileMatrixSet: 'GoogleMapsCompatible_Level9',
    maxNativeZoom: 9,
    startDate: '2000-02-24',
    fillFrom: ['VIIRS_NOAA20_CorrectedReflectance_TrueColor', 'MODIS_Aqua_CorrectedReflectance_TrueColor'],
    attribution: GIBS_DEFAULT_ATTRIBUTION,
  },
  {
    id: 'VIIRS_SNPP_CorrectedReflectance_TrueColor',
    label: 'VIIRS Suomi-NPP — True Color (Visible)',
    category: 'Visible',
    description: 'Daily global high-resolution true-color mosaic from Suomi NPP VIIRS.',
    format: 'jpg',
    tileMatrixSet: 'GoogleMapsCompatible_Level9',
    maxNativeZoom: 9,
    startDate: '2015-11-24',
    fillFrom: ['VIIRS_NOAA20_CorrectedReflectance_TrueColor', 'VIIRS_NOAA21_CorrectedReflectance_TrueColor'],
    attribution: GIBS_DEFAULT_ATTRIBUTION,
  },
  {
    id: 'VIIRS_NOAA20_Brightness_Temp_BandI5_Day',
    label: 'VIIRS NOAA-20 — Thermal Infrared (Band I5)',
    category: 'Infrared',
    description: 'Daytime thermal infrared brightness temperature for convective cloud-top analysis.',
    format: 'png',
    tileMatrixSet: 'GoogleMapsCompatible_Level9',
    maxNativeZoom: 9,
    startDate: '2018-01-05',
    fillFrom: ['VIIRS_NOAA21_Brightness_Temp_BandI5_Day', 'VIIRS_SNPP_Brightness_Temp_BandI5_Day'],
    attribution: GIBS_DEFAULT_ATTRIBUTION,
  },
  {
    id: 'VIIRS_SNPP_Brightness_Temp_BandI5_Day',
    label: 'VIIRS Suomi-NPP — Thermal Infrared (Band I5)',
    category: 'Infrared',
    description: 'Daytime thermal infrared brightness temperature for convective cloud-top analysis.',
    format: 'png',
    tileMatrixSet: 'GoogleMapsCompatible_Level9',
    maxNativeZoom: 9,
    startDate: '2015-11-24',
    fillFrom: ['VIIRS_NOAA20_Brightness_Temp_BandI5_Day', 'VIIRS_NOAA21_Brightness_Temp_BandI5_Day'],
    attribution: GIBS_DEFAULT_ATTRIBUTION,
  },
  {
    id: 'IMERG_Precipitation_Rate',
    label: 'GPM IMERG — Precipitation Rate',
    category: 'Precipitation',
    description: 'Global multi-satellite precipitation rate overlay for cyclone rainband intensity.',
    format: 'png',
    tileMatrixSet: 'GoogleMapsCompatible_Level6',
    maxNativeZoom: 6,
    startDate: '2000-06-01',
    note: 'Only rain is coloured. Clear areas had no rain. New days arrive about two days late.',
    attribution: GIBS_DEFAULT_ATTRIBUTION,
  },
];

export function getUtcDateString(offsetDays = 0): string {
  const d = new Date();
  d.setUTCDate(d.getUTCDate() + offsetDays);
  return d.toISOString().slice(0, 10);
}

/**
 * NASA can refuse the time that it reports as the newest one, which left out Himawari, so this asks for
 * the newest image. The time at the end only makes the browser load a newer image when there is one.
 */
export function buildLiveTileUrl(layer: GibsLayerConfig, satelliteId: string, time: string): string {
  return `${GIBS_BASE_URL}/${satelliteId}/default/default/${layer.tileMatrixSet}/{z}/{y}/{x}.${layer.format}?newest=${time}`;
}

/** Time of a satellite's newest image. NASA reports it in a header of the "default" tile. */
export async function fetchLatestImageTime(layer: GibsLayerConfig, satelliteId: string): Promise<string> {
  const url = `${GIBS_BASE_URL}/${satelliteId}/default/default/${layer.tileMatrixSet}/0/0/0.${layer.format}`;
  const response = await fetch(url, { cache: 'no-store' });
  const time = response.headers.get('layer-time-actual');
  if (!response.ok || !time) throw new Error(`No live image time for ${satelliteId}`);
  return time;
}

/** The satellite that sees a longitude best, or null when none of them has a usable view of it. */
export function nearestLiveSatellite(satellites: LiveSatellite[], lon: number): LiveSatellite | null {
  const distance = (s: LiveSatellite) => Math.abs(((lon - s.centerLon + 540) % 360) - 180);
  const best = satellites.reduce((a, b) => (distance(b) < distance(a) ? b : a));
  return distance(best) <= 65 ? best : null;
}

/**
 * The newest day on or before `date` that a daily layer has images for, or null when there is none
 * in the year before it. Satellites stop delivering without notice, so this asks NASA.
 */
export async function fetchNearestImageDate(layer: GibsLayerConfig, date: string): Promise<string | null> {
  if (layer.worldMap) return date;
  const yearBefore = new Date(`${date}T00:00:00Z`);
  yearBefore.setUTCDate(yearBefore.getUTCDate() - 365);
  const range = `${yearBefore.toISOString().slice(0, 10)}--${date}`;
  const response = await fetch(`${GIBS_BASE_URL}/1.0.0/${layer.id}/default/${layer.tileMatrixSet}/all/${range}.xml`);
  if (!response.ok) throw new Error(`NASA GIBS did not list the days of ${layer.id}`);
  // For example: <Domain>2026-08-22/2026-10-05/P1D,2026-10-09/2026-12-02/P1D</Domain>
  const domain = (await response.text()).match(/<Domain>([^<]*)<\/Domain>/)?.[1] ?? '';
  const days = domain.match(/\d{4}-\d{2}-\d{2}/g) ?? [];
  return days.length > 0 ? days.sort()[days.length - 1] : null;
}

export function buildGibsTileUrl(layer: GibsLayerConfig, date: string, layerId: string = layer.id): string {
  return `${GIBS_BASE_URL}/${layerId}/default/${date}/${layer.tileMatrixSet}/{z}/{y}/{x}.${layer.format}`;
}

export type GibsValidationResult =
  | { valid: true; layer: GibsLayerConfig }
  | { valid: false; error: string };

export function validateGibsSelection(
  layerId: string,
  date: string,
  maxDateUtc: string = getUtcDateString(0)
): GibsValidationResult {
  const layer = GIBS_LAYERS.find((l) => l.id === layerId);
  if (!layer) {
    return { valid: false, error: `Invalid NASA GIBS layer identifier: "${layerId}".` };
  }
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    return { valid: false, error: 'Select a valid UTC date in YYYY-MM-DD format.' };
  }
  if (date < layer.startDate) {
    return {
      valid: false,
      error: `${layer.label} is only available from ${layer.startDate} onward.`,
    };
  }
  if (date > maxDateUtc) {
    return {
      valid: false,
      error: `Future date (${date}) is not available. Latest UTC date is ${maxDateUtc}.`,
    };
  }
  return { valid: true, layer };
}
