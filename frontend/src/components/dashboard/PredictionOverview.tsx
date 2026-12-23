import React from 'react';
import { PredictionRun } from '../../types/prediction';
import { Cyclone } from '../../types/cyclone';
import { Card, CardHeader, CardContent } from '../ui/Card';
import { 
  Compass, 
  TrendingUp, 
  TrendingDown, 
  Minus,
  Info,
  AlertTriangle
} from 'lucide-react';
import { Badge } from '../ui/Badge';
import { 
  formatCoordinates, 
  formatWindSpeed, 
  formatPressure, 
  formatTrackError,
  formatIsoDate,
  getCategoryBadgeStyle 
} from '../../utils/formatters';
import { getIntensityTrend } from '../../utils/intensityTrend';

const TREND_STYLE = {
  Strengthen: { icon: TrendingUp, color: 'text-rose-400' },
  Hold: { icon: Minus, color: 'text-slate-300' },
  Weaken: { icon: TrendingDown, color: 'text-emerald-400' },
} as const;

interface PredictionOverviewProps {
  prediction: PredictionRun | null;
  cyclone: Cyclone | null;
  windUnit?: 'kt' | 'kmh' | 'mph';
}

export const PredictionOverview: React.FC<PredictionOverviewProps> = ({
  prediction,
  cyclone,
  windUnit = 'kt',
}) => {
  if (!cyclone) {
    return (
      <Card className="p-6 text-center text-slate-500">
        <p className="text-sm">Select an active cyclone to view AI trajectory forecasts.</p>
      </Card>
    );
  }

  if (!prediction || prediction.points.length === 0) {
    return (
      <Card className="p-6 text-center text-slate-400">
        <Info className="h-6 w-6 mx-auto text-cyan-400 mb-2" />
        <h4 className="text-sm font-semibold text-slate-200">No Forecast Run Available</h4>
        <p className="text-xs text-slate-400 mt-1 max-w-sm mx-auto">
          AI trajectory inference has not yet generated a forecast cycle for this system or data ingestion is pending.
        </p>
      </Card>
    );
  }

  const trend = getIntensityTrend(prediction, cyclone);
  const TrendIcon = trend && TREND_STYLE[trend.name].icon;

  return (
    <Card className="flex flex-col">
      <CardHeader
        title="AI Trajectory & Intensity Prediction"
        subtitle={`${prediction.modelName} (Cycle: ${formatIsoDate(prediction.issueTime)})`}
        icon={<Compass className="h-5 w-5 text-cyan-400" />}
        action={
          <div className="flex items-center gap-2">
            <span className="text-xs text-slate-400 hidden sm:inline">Average track error:</span>
            <span className="text-xs font-mono font-semibold px-2 py-0.5 rounded bg-cyan-950/80 text-cyan-300 border border-cyan-800">
              {formatTrackError(prediction.points[0].uncertaintyRadiusKm)}
            </span>
          </div>
        }
      />

      <CardContent className="space-y-4">
        {/* Distinction Banner: Observed vs Predicted */}
        <div className="flex items-center justify-between text-xs px-3 py-2 rounded-lg bg-navy-950/80 border border-slate-800">
          <div className="flex items-center gap-4">
            <div className="flex items-center gap-1.5">
              <span className="w-2.5 h-2.5 rounded-full bg-amber-400"></span>
              <span className="text-slate-300">Observed State (0h Initial Fix)</span>
            </div>
            <div className="flex items-center gap-1.5">
              <span className="w-2.5 h-2.5 rounded-full bg-cyan-400"></span>
              <span className="text-slate-300">AI Forecast (+{prediction.points.map((p) => p.leadTimeHours).join('h, +')}h)</span>
            </div>
          </div>
          <div className="text-[11px] font-mono text-cyan-400 font-semibold hidden md:flex items-center gap-2">
            {prediction.intelligence ? (
              <>
                <span className="text-slate-400">Reliability (Heuristic):</span>
                <Badge
                  variant={
                    prediction.intelligence.reliabilityTier === 'HIGH'
                      ? 'emerald'
                      : prediction.intelligence.reliabilityTier === 'MODERATE'
                        ? 'amber'
                        : 'rose'
                  }
                  size="sm"
                >
                  {prediction.intelligence.reliabilityTier}
                </Badge>
              </>
            ) : (
              <span>
                Confidence:{' '}
                {typeof prediction.confidenceScore === 'number'
                  ? `${prediction.confidenceScore.toFixed(1)}%`
                  : 'N/A'}
              </span>
            )}
          </div>
        </div>

        {/* 24-hour strengthen/hold/weaken label */}
        {trend && TrendIcon && (
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2 px-3 py-3 rounded-lg bg-navy-950/80 border border-slate-800">
            <div className={`flex items-center gap-2 text-lg font-bold ${TREND_STYLE[trend.name].color}`}>
              <TrendIcon className="h-5 w-5" />
              {trend.name}
            </div>
            <div className="flex-1 min-w-[16rem] text-xs text-slate-300">
              <p>
                Next 24 hours: forecast wind change {trend.changeKts > 0 ? '+' : ''}
                {formatWindSpeed(trend.changeKts, windUnit)}.
              </p>
              <p className="text-[11px] text-slate-400">
                &ldquo;{trend.name}&rdquo; means the {trend.meaning}. It was right {trend.hitRatePercent}% of the time on
                storms the model had not seen.
              </p>
            </div>
            <Badge variant="amber" size="sm">Experimental</Badge>
          </div>
        )}

        {/* Intelligence Warnings & Provenance */}
        {prediction.intelligence && (
          <div className="space-y-2 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 rounded-lg bg-navy-950/60 border border-slate-800/80 text-slate-300">
              <span>
                Input Quality:{' '}
                <strong className="text-slate-100">{prediction.intelligence.inputQualityStatus}</strong>{' '}
                ({prediction.intelligence.observationCount} obs)
              </span>
              <span className="font-mono text-[11px] text-slate-400">
                Snapshot: {prediction.intelligence.provenance.inputSnapshotId || 'Not recorded'}
              </span>
            </div>

            {prediction.intelligence.warnings.length > 0 && (
              <div className="px-3 py-2 rounded-lg bg-amber-950/30 border border-amber-700/40 space-y-1">
                {prediction.intelligence.warnings.map((w, idx) => (
                  <div key={idx} className="flex items-start gap-2 text-amber-200 text-[11px]">
                    <AlertTriangle className="h-3.5 w-3.5 text-amber-400 shrink-0 mt-0.5" />
                    <span>
                      <strong>[{w.severity}] {w.code}:</strong> {w.message}
                    </span>
                  </div>
                ))}
              </div>
            )}

            {prediction.intelligence.reliabilityTier === 'HIGH' &&
              prediction.intelligence.inputQualityStatus === 'DEGRADED' &&
              prediction.intelligence.warnings.every((w) => w.code === 'MISSING_INPUT_MEASUREMENTS') && (
                <div className="px-3 py-2 rounded-lg bg-slate-900/60 border border-slate-800/60 text-[11px] text-slate-300">
                  Why both? Some readings in this storm's history are missing, so input quality is DEGRADED. The recent
                  readings the forecast depends on are there, so reliability stays HIGH.
                </div>
              )}

            {prediction.intelligence.limitations.length > 0 && (
              <div className="px-3 py-2 rounded-lg bg-slate-900/60 border border-slate-800/60 text-[11px] text-slate-400">
                {prediction.intelligence.limitations[0]}
              </div>
            )}
          </div>
        )}

        {/* Forecast Points Table */}
        <div className="overflow-x-auto rounded-lg border border-slate-800">
          <table className="w-full text-left text-xs">
            <thead className="bg-navy-950/90 text-slate-400 uppercase tracking-wider text-[11px] border-b border-slate-800">
              <tr>
                <th className="py-2.5 px-3">Lead Time</th>
                <th className="py-2.5 px-3">Valid (UTC)</th>
                <th className="py-2.5 px-3">Predicted Lat / Lon</th>
                <th className="py-2.5 px-3">Intensity Category</th>
                <th className="py-2.5 px-3">Wind Speed</th>
                <th className="py-2.5 px-3">Est. Pressure</th>
                <th className="py-2.5 px-3 text-right">Average Error</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70 font-mono">
              {/* Initial 0h point from observed fix for comparison */}
              {cyclone.current && (
                <tr className="bg-amber-950/10 text-slate-200">
                  <td className="py-2.5 px-3 font-semibold text-amber-400">0h (Fix)</td>
                  <td className="py-2.5 px-3 text-slate-400">{formatIsoDate(cyclone.current.timestamp)}</td>
                  <td className="py-2.5 px-3 text-slate-200">{formatCoordinates(cyclone.current.lat, cyclone.current.lon)}</td>
                  <td className="py-2.5 px-3">
                    <span className="px-1.5 py-0.5 rounded text-[10px] bg-slate-800 text-slate-300 border border-slate-700">
                      {cyclone.current.category}
                    </span>
                  </td>
                  <td className="py-2.5 px-3 font-bold text-amber-300">{formatWindSpeed(cyclone.current.windSpeedKnots, windUnit)}</td>
                  <td className="py-2.5 px-3 text-slate-300">{formatPressure(cyclone.current.centralPressureHpa)}</td>
                  <td className="py-2.5 px-3 text-right text-slate-500">Observed</td>
                </tr>
              )}

              {/* Predicted forecast steps */}
              {prediction.points.map((pt) => {
                const badgeStyle = getCategoryBadgeStyle(pt.intensityCategory);

                return (
                  <tr key={pt.id} className="hover:bg-slate-800/30 transition-colors">
                    <td className="py-2.5 px-3 font-bold text-cyan-400">+{pt.leadTimeHours}h</td>
                    <td className="py-2.5 px-3 text-slate-400">{formatIsoDate(pt.validTime)}</td>
                    <td className="py-2.5 px-3 text-slate-200">{formatCoordinates(pt.lat, pt.lon)}</td>
                    <td className="py-2.5 px-3">
                      <span className={`px-1.5 py-0.5 rounded text-[10px] border font-sans font-medium ${badgeStyle.bg} ${badgeStyle.text} ${badgeStyle.border}`}>
                        {pt.intensityCategory}
                      </span>
                    </td>
                    <td className="py-2.5 px-3 font-bold text-slate-100">{formatWindSpeed(pt.windSpeedKnots, windUnit)}</td>
                    <td className="py-2.5 px-3 text-slate-300">{formatPressure(pt.centralPressureHpa)}</td>
                    <td className="py-2.5 px-3 text-right text-cyan-400 font-semibold">
                      {formatTrackError(pt.uncertaintyRadiusKm)}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </CardContent>
    </Card>
  );
};
