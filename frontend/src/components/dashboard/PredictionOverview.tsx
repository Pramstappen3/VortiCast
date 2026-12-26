import React from 'react';
import { PredictionRun } from '../../types/prediction';
import { Cyclone } from '../../types/cyclone';
import { Card, CardHeader, CardContent } from '../ui/Card';
import { 
  Compass, 
  TrendingUp, 
  TrendingDown, 
  HelpCircle,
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
import { windText } from '../../utils/units';
import { getIntensityTrend } from '../../utils/intensityTrend';

type Intelligence = NonNullable<PredictionRun['intelligence']>;

const MISSING = 'MISSING_INPUT_MEASUREMENTS';

function inputQualityLabel({ inputQualityStatus, warnings }: Intelligence): string {
  if (inputQualityStatus === 'GOOD') return 'Good';
  if (inputQualityStatus === 'INSUFFICIENT') return 'Not enough good data';
  return warnings.some((w) => w.code === MISSING) ? 'Some readings missing' : 'Limited';
}

/** Common and usually harmless, so it is explained instead of shown as a warning. */
function missingReadingsNote({ warnings, observationCount, reliabilityTier }: Intelligence): string | null {
  const missing = warnings.find((w) => w.code === MISSING);
  if (!missing) return null;
  const [, wind, pressure] = missing.message.match(/(\d+) missing wind and (\d+) missing pressure/) ?? [];
  const counts = wind
    ? `Of ${observationCount} positions, ${wind} have no wind reading and ${pressure} have no pressure reading.`
    : missing.message;
  const effect =
    reliabilityTier === 'HIGH' && warnings.length === 1
      ? ' The recent readings that the forecast needs are there, so reliability stays high.'
      : '';
  return `${counts} This is common, because wind and pressure are often reported less often than position.${effect}`;
}

const warningTitle = (code: string) => {
  const words = code.replace(/_/g, ' ').toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
};

const TREND_STYLE = {
  Strengthen: { icon: TrendingUp, color: 'text-rose-400' },
  Hold: { icon: Minus, color: 'text-slate-300' },
  Weaken: { icon: TrendingDown, color: 'text-emerald-400' },
} as const;

interface PredictionOverviewProps {
  prediction: PredictionRun | null;
  cyclone: Cyclone | null;
}

export const PredictionOverview: React.FC<PredictionOverviewProps> = ({
  prediction,
  cyclone,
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
  const TrendIcon = trend && (trend.unsure ? HelpCircle : TREND_STYLE[trend.name].icon);
  const missingNote = prediction.intelligence ? missingReadingsNote(prediction.intelligence) : null;

  return (
    <Card className="flex flex-col">
      <CardHeader
        title="AI Trajectory & Intensity Prediction"
        subtitle={`${prediction.modelName} (Cycle: ${formatIsoDate(prediction.issueTime)})`}
        icon={<Compass className="h-5 w-5 text-cyan-400" />}
        action={
          <div className="flex items-center gap-2">
            <span className="text-xs text-slate-400 hidden sm:inline">{prediction.points[0].isRange ? '70% track range:' : 'Average track error:'}</span>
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
            <div className={`flex items-center gap-2 text-lg font-bold ${trend.unsure ? 'text-amber-300' : TREND_STYLE[trend.name].color}`}>
              <TrendIcon className="h-5 w-5" />
              {trend.unsure ? 'Not sure' : trend.name}
            </div>
            <div className="flex-1 min-w-[16rem] text-xs text-slate-300">
              <p>
                Next 24 hours: forecast wind change {trend.changeKts > 0 ? '+' : ''}
                {formatWindSpeed(trend.changeKts, 1)}.
              </p>
              {trend.unsure ? (
                <>
                  <p>
                    Most likely: {trend.name} ({trend.unsure.chancePercent}%), {windText(trend.meaning)}. Why it is not sure:
                  </p>
                  <ul className="list-disc pl-4 text-[11px] text-slate-400">
                    {trend.unsure.reasons.map((reason) => <li key={reason}>{windText(reason)}</li>)}
                  </ul>
                </>
              ) : (
              <p className="text-[11px] text-slate-400">
                &ldquo;{trend.name}&rdquo; means the {windText(trend.meaning)}. {trend.highConfidence
                  ? `High confidence labels like this one were right ${trend.hitRatePercent}% of the time on storms the model had not seen. About 44% of its forecasts reach this level.`
                  : `It was right ${trend.hitRatePercent}% of the time on storms the model had not seen.`}
              </p>
              )}
            </div>
            {trend.highConfidence && <Badge variant="emerald" size="sm">High confidence</Badge>}
            <Badge variant="amber" size="sm">Experimental</Badge>
          </div>
        )}

        {/* Intelligence Warnings & Provenance */}
        {prediction.intelligence && (
          <div className="space-y-2 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 rounded-lg bg-navy-950/60 border border-slate-800/80 text-slate-300">
              <span>
                Input quality:{' '}
                <strong className="text-slate-100">{inputQualityLabel(prediction.intelligence)}</strong>{' '}
                ({prediction.intelligence.observationCount} positions)
              </span>
              <span className="font-mono text-[11px] text-slate-400">
                Snapshot: {prediction.intelligence.provenance.inputSnapshotId || 'Not recorded'}
              </span>
            </div>

            {missingNote && (
              <div className="flex items-start gap-2 px-3 py-2 rounded-lg bg-slate-900/60 border border-slate-800/60 text-[11px] text-slate-300">
                <Info className="h-3.5 w-3.5 text-sky-400 shrink-0 mt-0.5" />
                <span>{missingNote}</span>
              </div>
            )}

            {prediction.intelligence.warnings
              .filter((w) => w.code !== MISSING)
              .map((w) => {
                const serious = w.severity === 'HIGH';
                const Icon = serious ? AlertTriangle : Info;
                return (
                  <div
                    key={w.code}
                    className={`flex items-start gap-2 px-3 py-2 rounded-lg border text-[11px] ${
                      serious
                        ? 'bg-amber-950/30 border-amber-700/40 text-amber-200'
                        : 'bg-slate-900/60 border-slate-800/60 text-slate-300'
                    }`}
                  >
                    <Icon className={`h-3.5 w-3.5 shrink-0 mt-0.5 ${serious ? 'text-amber-400' : 'text-sky-400'}`} />
                    <span>
                      <strong>{warningTitle(w.code)}:</strong> {windText(w.message)}
                    </span>
                  </div>
                );
              })}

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
                  <td className="py-2.5 px-3 font-bold text-amber-300">{formatWindSpeed(cyclone.current.windSpeedKnots)}</td>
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
                    <td className="py-2.5 px-3 font-bold text-slate-100">{formatWindSpeed(pt.windSpeedKnots)}
                      {pt.windRangeKnots !== undefined && <span className="font-normal text-slate-400"> ±{formatWindSpeed(pt.windRangeKnots)}</span>}
                    </td>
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
