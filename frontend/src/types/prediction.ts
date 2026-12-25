import { CycloneCategory, TrackPoint } from './cyclone';

export interface ForecastPoint extends TrackPoint {
  leadTimeHours: number;
  validTime: string;
  windSpeedKnots: number;
  uncertaintyRadiusKm?: number; // 70% range of this forecast, or the model's average held-out error (v1, v2)
  isRange?: boolean; // true when uncertaintyRadiusKm is a 70% range
  windRangeKnots?: number; // 70% range of the wind forecast
  intensityCategory: CycloneCategory;
}

export interface PredictionWarning {
  code: string;
  severity: 'HIGH' | 'MEDIUM' | 'LOW' | string;
  message: string;
}

export interface PredictionProvenance {
  trackModelName: string | null;
  trackModelVersion: string | null;
  intensityModelName: string | null;
  intensityModelVersion: string | null;
  provenanceComplete: boolean;
  forecastHorizonHours: number | null;
  inputObservationCount: number;
  inputSnapshotId: string | null;
  environmentalFeaturesUsed: boolean;
  authenticEnvironmentalFeaturesReady: number;
}

export interface PredictionIntelligence {
  reliabilityTier: 'HIGH' | 'MODERATE' | 'LOW' | string;
  reliabilityBasis: string;
  heuristicScore: number;
  inputQualityStatus: 'GOOD' | 'DEGRADED' | 'INSUFFICIENT' | string;
  observationCount: number;
  missingWindCount: number;
  missingPressureCount: number;
  invalidMeasurementCount: number;
  observationGapHours: number | null;
  isStaleInput: boolean;
  warnings: PredictionWarning[];
  provenance: PredictionProvenance;
  limitations: string[];
}

export interface PredictionRun {
  id: string;
  cycloneId: string;
  cycloneName: string;
  modelName: string;
  modelShortCode: string; // e.g. 'VC-NET-V2', 'IFS', 'GFS'
  issueTime: string;
  confidenceScore?: number; // only for legacy mock mode
  /** The model's own label with its chances (version 3.2.0 and later). */
  intensityLabel?: { name: 'Strengthen' | 'Hold' | 'Weaken'; sure: boolean; chances: Record<string, number>; reasons: string[] };
  points: ForecastPoint[];
  ensembleSpreadKm?: number;
  intelligence?: PredictionIntelligence;
}

export interface FactorChange {
  factor: string;
  label: string;
  windChangeKts: number;
  trackNorthKm: number;
  trackEastKm: number;
}

export interface ChangeAttribution {
  factors: FactorChange[];
  unattributedWindKts: number;
  imputedFactors: string[];
}

export interface PredictionUpdateDelta {
  id: string;
  cycloneId: string;
  cycloneName: string;
  timestamp: string;
  leadTimeTarget: string; // e.g. "+48h Forecast"
  previousPrediction: {
    lat: number;
    lon: number;
    windSpeedKnots: number;
    centralPressureHpa?: number;
    timestamp: string;
  };
  updatedPrediction: {
    lat: number;
    lon: number;
    windSpeedKnots: number;
    centralPressureHpa?: number;
    timestamp: string;
  };
  trackShiftKm: number;
  intensityShiftKnots: number;
  explanation: string | null;
  reasonCodes?: string[];
  evidenceCompleteness?: string;
  modelVersionChanged?: boolean;
  previousModelVersion?: string | null;
  currentModelVersion?: string | null;
  limitations?: string[];
  attribution?: ChangeAttribution;
  environmentalFactors?: {
    verticalWindShear?: string;
    seaSurfaceTemp?: string;
    steeringRidge?: string;
    atmosphericMoisture?: string;
  };
}
