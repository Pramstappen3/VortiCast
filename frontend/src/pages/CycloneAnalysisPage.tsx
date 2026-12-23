import React, { useEffect, useState } from 'react';
import { Cyclone } from '../types/cyclone';
import { PredictionRun } from '../types/prediction';
import { CycloneAnalysisCharts } from '../components/charts/CycloneAnalysisCharts';
import { Card, CardContent, CardHeader } from '../components/ui/Card';
import { Badge } from '../components/ui/Badge';
import { cycloneService } from '../services/cycloneService';
import { BarChart, Bar, XAxis, YAxis, CartesianGrid, Tooltip, ResponsiveContainer } from 'recharts';
import { AlertCircle, BarChart2, LineChart } from 'lucide-react';
import { formatWindSpeed, formatPressure, formatIsoDate } from '../utils/formatters';
import { theme } from '../config/theme';

interface CycloneAnalysisPageProps {
  cyclones: Cyclone[];
  selectedCyclone: Cyclone | null;
  onSelectCyclone: (c: Cyclone) => void;
  prediction: PredictionRun | null;
  windUnit: 'kt' | 'kmh' | 'mph';
}

export const CycloneAnalysisPage: React.FC<CycloneAnalysisPageProps> = ({
  cyclones,
  selectedCyclone,
  onSelectCyclone,
  prediction,
  windUnit,
}) => {
  const [overview, setOverview] = useState<Awaited<ReturnType<typeof cycloneService.getAnalyticsOverview>> | null>(null);
  const [frequency, setFrequency] = useState<Awaited<ReturnType<typeof cycloneService.getCycloneFrequency>> | null>(null);
  const [comparison, setComparison] = useState<Awaited<ReturnType<typeof cycloneService.compareCyclones>> | null>(null);
  const [analyticsError, setAnalyticsError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    async function loadAnalytics() {
      setAnalyticsError(null);
      try {
        const [ov, freq] = await Promise.all([
          cycloneService.getAnalyticsOverview(),
          cycloneService.getCycloneFrequency(),
        ]);
        if (!active) return;
        setOverview(ov);
        setFrequency(freq);

        if (cyclones.length > 0) {
          const cmp = await cycloneService.compareCyclones(cyclones.slice(0, 5).map((c) => c.id));
          if (active) setComparison(cmp);
        }
      } catch (err) {
        if (active) setAnalyticsError(err instanceof Error ? err.message : 'Failed to load historical analytics');
      }
    }
    loadAnalytics();
    return () => {
      active = false;
    };
  }, [cyclones]);

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-100 tracking-tight flex items-center gap-2">
            <LineChart className="h-5 w-5 text-cyan-400" />
            <span>Cyclone Meteorological Dynamics & Historical Analytics</span>
          </h1>
          <p className="text-xs text-slate-400 mt-1">
            Historical observations, intensity trends, geodesic track displacements, and multi-storm comparisons.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <span className="text-xs text-slate-400">Analysis Target:</span>
          <select
            value={selectedCyclone?.id || ''}
            onChange={(e) => {
              const target = cyclones.find((c) => c.id === e.target.value);
              if (target) onSelectCyclone(target);
            }}
            className="bg-navy-900 border border-slate-700 text-cyan-300 font-semibold rounded-lg px-3 py-1.5 text-xs outline-none"
          >
            {cyclones.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name} ({c.code || c.id})
              </option>
            ))}
          </select>
        </div>
      </div>

      {analyticsError && (
        <Card className="p-4 border-red-500/40 bg-red-950/30">
          <div className="flex items-center gap-2 text-xs text-red-200">
            <AlertCircle className="h-4 w-4 text-red-400 shrink-0" />
            <span>{analyticsError}</span>
          </div>
        </Card>
      )}

      {overview && (
        <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
          <Card className="p-3 bg-navy-900/90 border-slate-800">
            <span className="text-[10px] uppercase font-semibold text-slate-400 block mb-1">Recorded Cyclones</span>
            <div className="text-lg font-mono font-bold text-cyan-300">{overview.total_cyclones}</div>
            <span className="text-[11px] text-slate-500">{overview.cyclones_with_sufficient_observations} with &ge;2 obs</span>
          </Card>
          <Card className="p-3 bg-navy-900/90 border-slate-800">
            <span className="text-[10px] uppercase font-semibold text-slate-400 block mb-1">Total Observations</span>
            <div className="text-lg font-mono font-bold text-indigo-300">{overview.total_observations}</div>
            <span className="text-[11px] text-slate-500">
              {overview.first_observation_utc ? formatIsoDate(overview.first_observation_utc) : 'N/A'}
            </span>
          </Card>
          <Card className="p-3 bg-navy-900/90 border-slate-800">
            <span className="text-[10px] uppercase font-semibold text-slate-400 block mb-1">Peak Recorded Wind</span>
            <div className="text-lg font-mono font-bold text-rose-400">
              {overview.max_recorded_wind_kts !== null ? `${overview.max_recorded_wind_kts} kts` : 'N/A'}
            </div>
            <span className="text-[11px] text-slate-500">
              Avg: {overview.avg_recorded_wind_kts !== null ? `${overview.avg_recorded_wind_kts} kts` : 'N/A'}
            </span>
          </Card>
          <Card className="p-3 bg-navy-900/90 border-slate-800">
            <span className="text-[10px] uppercase font-semibold text-slate-400 block mb-1">Selected Storm</span>
            <div className="text-lg font-mono font-bold text-amber-400">
              {selectedCyclone?.current ? formatWindSpeed(selectedCyclone.current.windSpeedKnots, windUnit) : 'N/A'}
            </div>
            <span className="text-[11px] text-slate-500">
              {selectedCyclone?.current ? formatPressure(selectedCyclone.current.centralPressureHpa) : 'N/A'}
            </span>
          </Card>
        </div>
      )}

      {frequency && frequency.by_month.length > 0 && (
        <Card>
          <CardHeader
            title="Historical Cyclone Occurrence by Month"
            subtitle={frequency.dataset_period_note}
            icon={<BarChart2 className="h-4 w-4 text-cyan-400" />}
          />
          <CardContent className="h-56">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={frequency.by_month}>
                <CartesianGrid strokeDasharray="3 3" stroke={theme.grid} />
                <XAxis dataKey="month_label" stroke={theme.ink} fontSize={11} />
                <YAxis stroke={theme.ink} fontSize={11} allowDecimals={false} />
                <Tooltip contentStyle={{ backgroundColor: theme.sheet, borderColor: theme.sheetBorder, fontSize: '12px' }} />
                <Bar dataKey="cyclone_count" name="Cyclones" fill={theme.forecast} radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </CardContent>
        </Card>
      )}

      {comparison && comparison.cyclones.length > 0 && (
        <Card>
          <CardHeader
            title="Multi-Cyclone Comparison"
            subtitle="Geodesic track displacement (km), duration, and intensity (missing values shown as N/A)"
          />
          <CardContent className="overflow-x-auto space-y-3">
            <table className="w-full text-left text-xs text-slate-300">
              <thead className="border-b border-slate-800 text-slate-400 uppercase">
                <tr>
                  <th className="py-2 pr-4">Storm</th>
                  <th className="py-2 pr-4">Basin</th>
                  <th className="py-2 pr-4">Obs</th>
                  <th className="py-2 pr-4">Duration</th>
                  <th className="py-2 pr-4">Track Dist</th>
                  <th className="py-2 pr-4">Max Wind</th>
                  <th className="py-2">Min Pres</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/60">
                {comparison.cyclones.map((c) => (
                  <tr key={c.storm_id}>
                    <td className="py-2 pr-4 font-semibold text-cyan-300">{c.name || c.external_id}</td>
                    <td className="py-2 pr-4"><Badge variant="slate" size="sm">{c.basin}</Badge></td>
                    <td className="py-2 pr-4 font-mono">{c.observation_count}</td>
                    <td className="py-2 pr-4 font-mono">{c.duration_hours} h</td>
                    <td className="py-2 pr-4 font-mono">{c.track_displacement_km} km</td>
                    <td className="py-2 pr-4 font-mono">{c.max_wind_kts !== null ? `${c.max_wind_kts} ${c.wind_speed_unit}` : 'N/A'}</td>
                    <td className="py-2 font-mono">{c.min_pressure_mb !== null ? `${c.min_pressure_mb} mb` : 'N/A'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <ul className="list-disc pl-4 text-[11px] text-slate-400 space-y-0.5">
              {comparison.limitations.map((l, i) => <li key={i}>{l}</li>)}
            </ul>
          </CardContent>
        </Card>
      )}

      <CycloneAnalysisCharts cyclone={selectedCyclone} prediction={prediction} />
    </div>
  );
};
