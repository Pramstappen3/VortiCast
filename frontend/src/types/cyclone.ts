export type CycloneBasin = 
  | 'North Indian Ocean (NIO)'
  | 'Western North Pacific (WPAC)'
  | 'North Atlantic (NATL)'
  | 'Eastern North Pacific (EPAC)'
  | 'South Pacific (SPAC)'
  | 'South Indian Ocean (SIO)';

export type CycloneCategory = 
  | 'Unclassified'
  | 'Depression'
  | 'Deep Depression'
  | 'Cyclonic Storm'
  | 'Severe Cyclonic Storm'
  | 'Very Severe Cyclonic Storm'
  | 'Extremely Severe Cyclonic Storm'
  | 'Super Cyclonic Storm';

export type CycloneStatus = 'ACTIVE' | 'DISSIPATING' | 'LANDFALL' | 'EXTRATROPICAL';

export interface CycloneObservation {
  timestamp: string;
  lat: number;
  lon: number;
  windSpeedKnots: number | null; // latest reading, null when never recorded
  centralPressureHpa?: number;
  movementDirection: string; // e.g. 'NNW'
  movementSpeedKmh: number;
  status: CycloneStatus;
  category: CycloneCategory;
}

export interface TrackPoint {
  id: string;
  lat: number;
  lon: number;
  timestamp: string;
  windSpeedKnots: number | null;
  centralPressureHpa?: number;
  category: CycloneCategory;
  type: 'OBSERVED' | 'PREDICTED';
  leadTimeHours?: number;
  uncertaintyRadiusKm?: number;
}

export interface Cyclone {
  id: string;
  name: string;
  code: string; // e.g. '02B' or 'AL092026'
  basin: CycloneBasin;
  status: CycloneStatus;
  current?: CycloneObservation; // missing when the storm has no stored positions
  history: TrackPoint[];
  forecastConfidenceScore?: number; // 0 - 100%
  satelliteImageUrl?: string;
  alertLevel: 'ADVISORY' | 'WATCH' | 'WARNING' | 'EMERGENCY';
  landfallThreat?: boolean; // undefined when not assessed
  affectedRegions: string[];
}

export interface CycloneSummaryStats {
  activeCount: number;
  strongestWindKnots: number;
  strongestStormName: string;
  averageConfidencePct: number | null;
  lastUpdatedTimestamp: string;
}
