export interface GibsLayerConfig {
  id: string;
  label: string;
  category: 'Visible' | 'Infrared' | 'Precipitation';
  description: string;
  format: 'jpg' | 'png';
  tileMatrixSet: string;
  maxNativeZoom: number;
  startDate: string; // YYYY-MM-DD (inclusive)
  attribution: string;
}

export const GIBS_BASE_URL = 'https://gibs.earthdata.nasa.gov/wmts/epsg3857/best';
export const GIBS_DEFAULT_ATTRIBUTION =
  'Imagery provided by services from the Global Imagery Browse Services (GIBS), operated by the NASA/GSFC/Earth Science Data and Information System (ESDIS).';

export const GIBS_LAYERS: GibsLayerConfig[] = [
  {
    id: 'MODIS_Terra_CorrectedReflectance_TrueColor',
    label: 'MODIS Terra — True Color (Visible)',
    category: 'Visible',
    description: 'Daily global true-color reflectance (250m) for cloud structure and eye visibility.',
    format: 'jpg',
    tileMatrixSet: 'GoogleMapsCompatible_Level9',
    maxNativeZoom: 9,
    startDate: '2000-02-24',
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
    attribution: GIBS_DEFAULT_ATTRIBUTION,
  },
];

export function getUtcDateString(offsetDays = 0): string {
  const d = new Date();
  d.setUTCDate(d.getUTCDate() + offsetDays);
  return d.toISOString().slice(0, 10);
}

export function buildGibsTileUrl(layer: GibsLayerConfig, date: string): string {
  return `${GIBS_BASE_URL}/${layer.id}/default/${date}/${layer.tileMatrixSet}/{z}/{y}/{x}.${layer.format}`;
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
