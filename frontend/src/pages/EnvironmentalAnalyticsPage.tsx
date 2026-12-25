import React, { useEffect, useState } from 'react';
import {
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  ResponsiveContainer,
  Legend,
} from 'recharts';
import {
  Database,
  Thermometer,
  Waves,
  ShieldCheck,
  AlertCircle,
  RefreshCw,
  History,
  Layers,
  Info,
} from 'lucide-react';
import { Cyclone } from '../types/cyclone';
import {
  CycloneEnvironmentalAnalyticsResponse,
  EnvironmentalAnalyticsOverview,
  EnvironmentalDatasetCoverageResponse,
  EnvironmentalFeatureQualityResponse,
  EnvironmentalGenerationHistoryResponse,
  EnvironmentalVariableAnalyticsResponse,
} from '../types/environmentalAnalytics';
import { HistoricalCycloneArchiveRecord } from '../mocks/mockData';
import { cycloneService } from '../services/cycloneService';
import { environmentalAnalyticsService } from '../services/environmentalAnalyticsService';
import { Card, CardHeader, CardContent } from '../components/ui/Card';
import { Badge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import { Skeleton } from '../components/ui/Skeleton';
import { formatIsoDate } from '../utils/formatters';
import { theme } from '../config/theme';
import { StormOceanPanel } from '../components/dashboard/StormOceanPanel';

interface EnvironmentalAnalyticsPageProps {
  selectedCyclone: Cyclone | null;
  onOpenStorm: (id: string) => Promise<void>;
}

export const EnvironmentalAnalyticsPage: React.FC<EnvironmentalAnalyticsPageProps> = ({
  selectedCyclone,
  onOpenStorm,
}) => {
  const [overview, setOverview] = useState<EnvironmentalAnalyticsOverview | null>(null);
  const [datasets, setDatasets] = useState<EnvironmentalDatasetCoverageResponse | null>(null);
  const [variables, setVariables] = useState<EnvironmentalVariableAnalyticsResponse | null>(null);
  const [quality, setQuality] = useState<EnvironmentalFeatureQualityResponse | null>(null);
  const [history, setHistory] = useState<EnvironmentalGenerationHistoryResponse | null>(null);
  const [cycloneEnv, setCycloneEnv] = useState<CycloneEnvironmentalAnalyticsResponse | null>(null);

  const [loading, setLoading] = useState(true);
  const [cycloneLoading, setCycloneLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [refreshes, setRefreshes] = useState(0);
  const [storms, setStorms] = useState<HistoricalCycloneArchiveRecord[]>([]);
  const [openingId, setOpeningId] = useState<string | null>(null);

  useEffect(() => {
    cycloneService
      .getHistoricalArchive()
      .then((all) => setStorms([...all].sort((a, b) => a.name.localeCompare(b.name))))
      .catch(() => setError('The list of storms could not be loaded. Reload the page to try again.'));
  }, []);

  const years = [...new Set(storms.map((s) => s.year))].sort((a, b) => Number(b) - Number(a));

  const openStorm = async (id: string) => {
    setOpeningId(id);
    setError(null);
    try {
      await onOpenStorm(id);
    } catch {
      setError('That storm could not be opened. Try again.');
    } finally {
      setOpeningId(null);
    }
  };

  const loadAll = async () => {
    setLoading(true);
    setError(null);
    try {
      const [ov, ds, vars, qual, hist] = await Promise.all([
        environmentalAnalyticsService.getOverview(false),
        environmentalAnalyticsService.getDatasets(false, 0, 50),
        environmentalAnalyticsService.getVariables(false),
        environmentalAnalyticsService.getFeatureQuality(false),
        environmentalAnalyticsService.getGenerationHistory(false, 0, 20),
      ]);
      setOverview(ov);
      setDatasets(ds);
      setVariables(vars);
      setQuality(qual);
      setHistory(hist);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load environmental analytics.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadAll();
  }, []);

  useEffect(() => {
    if (!selectedCyclone) {
      setCycloneEnv(null);
      return;
    }
    let cancelled = false;
    setCycloneLoading(true);
    environmentalAnalyticsService
      .getCycloneAnalytics(selectedCyclone.id, false)
      .then((res) => {
        if (!cancelled) setCycloneEnv(res);
      })
      .catch(() => {
        if (!cancelled) setCycloneEnv(null);
      })
      .finally(() => {
        if (!cancelled) setCycloneLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [selectedCyclone?.id]);

  const completenessData = quality
    ? Object.entries(quality.completeness_breakdown).map(([name, count]) => ({ name, count }))
    : [];

  const mappingQualityData = quality
    ? ['EXACT', 'INTERPOLATED', 'APPROXIMATE', 'UNAVAILABLE'].map((q) => ({
        quality: q,
        SST: quality.sst_mapping_quality_breakdown[q] ?? 0,
        TCHP: quality.tchp_mapping_quality_breakdown[q] ?? 0,
      }))
    : [];

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-100 tracking-tight flex items-center gap-2">
            <Waves className="h-5 w-5 text-cyan-400" />
            <span>Ocean Conditions</span>
          </h1>
          <p className="text-xs text-slate-400 mt-1">
            How warm the sea was under each storm, from daily NOAA measurements.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <select
            aria-label="Storm"
            className="bg-navy-950 border border-slate-700 text-xs text-slate-200 rounded-lg px-2.5 py-1.5"
            value={openingId ?? selectedCyclone?.id ?? ''}
            disabled={openingId !== null}
            onChange={(e) => openStorm(e.target.value)}
          >
            {selectedCyclone && !storms.some((s) => s.id === selectedCyclone.id) && (
              <option value={selectedCyclone.id}>{selectedCyclone.name}</option>
            )}
            {years.map((year) => (
              <optgroup key={year} label={year === null ? 'No track data' : String(year)}>
                {storms
                  .filter((s) => s.year === year)
                  .map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.name} ({s.basin}){s.lastSeen ? `, ${formatIsoDate(s.lastSeen).split(',')[0]}` : ''}
                    </option>
                  ))}
              </optgroup>
            ))}
          </select>
          <Button
            variant="outline"
            size="sm"
            onClick={() => {
              setRefreshes((n) => n + 1);
              loadAll();
            }}
            disabled={loading}
            className="flex items-center gap-2"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
            <span>Refresh</span>
          </Button>
        </div>
      </div>

      {error && (
        <Card className="border-red-500/40 bg-red-950/20">
          <CardContent className="p-4 flex items-center gap-3 text-sm text-red-300">
            <AlertCircle className="h-5 w-5 text-red-400 shrink-0" />
            <span>{error}</span>
          </CardContent>
        </Card>
      )}

      <StormOceanPanel
        key={refreshes}
        cyclone={selectedCyclone}
        heatDataEnd={datasets?.items.find((d) => d.dataset_type === 'TCHP')?.coverage_end_utc ?? null}
      />

      <details className="group">
        <summary className="cursor-pointer text-sm font-semibold text-slate-300 hover:text-cyan-300 py-2">
          Data sources, coverage and quality for all storms
        </summary>
        <div className="space-y-6 pt-3">
      {/* Overview KPI Cards */}
      {loading ? (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
          {Array.from({ length: 4 }).map((_, i) => (
            <Skeleton key={i} className="h-28 w-full rounded-xl" />
          ))}
        </div>
      ) : overview ? (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
          <Card>
            <CardContent className="p-4">
              <div className="flex items-center justify-between">
                <span className="text-xs text-slate-400 uppercase tracking-wider">Authentic Datasets</span>
                <Database className="h-4 w-4 text-cyan-400" />
              </div>
              <div className="text-2xl font-bold text-slate-100 mt-2">{overview.real_datasets}</div>
              <div className="text-[11px] text-slate-400 mt-1">
                {overview.synthetic_datasets} synthetic excluded from public aggregates
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardContent className="p-4">
              <div className="flex items-center justify-between">
                <span className="text-xs text-slate-400 uppercase tracking-wider">Env Observations</span>
                <Layers className="h-4 w-4 text-emerald-400" />
              </div>
              <div className="text-2xl font-bold text-slate-100 mt-2">
                {overview.real_environmental_observations.toLocaleString()}
              </div>
              <div className="text-[11px] text-slate-400 mt-1">
                Ingestion runs: {overview.successful_ingestion_runs} ok / {overview.failed_ingestion_runs} failed
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardContent className="p-4">
              <div className="flex items-center justify-between">
                <span className="text-xs text-slate-400 uppercase tracking-wider">Engineered Features</span>
                <ShieldCheck className="h-4 w-4 text-sky-400" />
              </div>
              <div className="text-2xl font-bold text-slate-100 mt-2">
                {overview.real_engineered_features.toLocaleString()}
              </div>
              <div className="text-[11px] text-slate-400 mt-1">
                Feature runs: {overview.completed_feature_runs} ok / {overview.failed_feature_runs} failed
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardContent className="p-4">
              <div className="flex items-center justify-between">
                <span className="text-xs text-slate-400 uppercase tracking-wider">Latest Activity</span>
                <History className="h-4 w-4 text-amber-400" />
              </div>
              <div className="text-xs text-slate-200 mt-2 font-mono">
                Ingest: {overview.latest_ingestion_timestamp_utc ? formatIsoDate(overview.latest_ingestion_timestamp_utc) : 'None'}
              </div>
              <div className="text-xs text-slate-400 mt-1 font-mono">
                Features: {overview.latest_feature_generation_timestamp_utc ? formatIsoDate(overview.latest_feature_generation_timestamp_utc) : 'None'}
              </div>
            </CardContent>
          </Card>
        </div>
      ) : null}

      {/* SST & TCHP Variable Analytics */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <Card>
          <CardHeader
            title="Sea Surface Temperature (SST)"
            subtitle="Authentic observations normalized to degC (missing values preserved as null)"
            icon={<Thermometer className="h-4 w-4 text-orange-400" />}
          />
          <CardContent className="p-4">
            {variables && variables.sst.valid_count > 0 ? (
              <div className="grid grid-cols-4 gap-3 text-center">
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Valid</div>
                  <div className="text-lg font-bold text-slate-100">{variables.sst.valid_count}</div>
                </div>
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Min (°C)</div>
                  <div className="text-lg font-bold text-cyan-300">{variables.sst.min ?? '—'}</div>
                </div>
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Avg (°C)</div>
                  <div className="text-lg font-bold text-amber-300">{variables.sst.average ?? '—'}</div>
                </div>
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Max (°C)</div>
                  <div className="text-lg font-bold text-orange-400">{variables.sst.max ?? '—'}</div>
                </div>
              </div>
            ) : (
              <div className="text-xs text-slate-400 py-4 text-center">
                No authentic SST observations available in PostgreSQL.
              </div>
            )}
          </CardContent>
        </Card>

        <Card>
          <CardHeader
            title="Tropical Cyclone Heat Potential (TCHP)"
            subtitle="Authentic observations in kJ/cm2 (missing values preserved as null)"
            icon={<Waves className="h-4 w-4 text-cyan-400" />}
          />
          <CardContent className="p-4">
            {variables && variables.tchp.valid_count > 0 ? (
              <div className="grid grid-cols-4 gap-3 text-center">
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Valid</div>
                  <div className="text-lg font-bold text-slate-100">{variables.tchp.valid_count}</div>
                </div>
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Min (kJ/cm²)</div>
                  <div className="text-lg font-bold text-cyan-300">{variables.tchp.min ?? '—'}</div>
                </div>
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Avg (kJ/cm²)</div>
                  <div className="text-lg font-bold text-amber-300">{variables.tchp.average ?? '—'}</div>
                </div>
                <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800">
                  <div className="text-[11px] text-slate-400">Max (kJ/cm²)</div>
                  <div className="text-lg font-bold text-emerald-400">{variables.tchp.max ?? '—'}</div>
                </div>
              </div>
            ) : (
              <div className="text-xs text-slate-400 py-4 text-center">
                No authentic TCHP observations available in PostgreSQL.
              </div>
            )}
          </CardContent>
        </Card>
      </div>

      {/* Feature Completeness & Mapping Quality Charts */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <Card>
          <CardHeader
            title="Feature Completeness Breakdown"
            subtitle={
              quality
                ? `Historical-as-of: ${quality.historical_as_of_count} · Non-historical: ${quality.non_historical_count}`
                : 'Engineered feature completeness'
            }
          />
          <CardContent className="p-4 h-64">
            {quality && quality.total_features > 0 ? (
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={completenessData}>
                  <CartesianGrid strokeDasharray="3 3" stroke={theme.grid} />
                  <XAxis dataKey="name" stroke={theme.ink} fontSize={11} />
                  <YAxis stroke={theme.ink} fontSize={11} />
                  <Tooltip
                    contentStyle={{ backgroundColor: theme.sheet, borderColor: theme.sheetBorder, color: theme.text }}
                  />
                  <Bar dataKey="count" fill={theme.forecast} radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            ) : (
              <div className="h-full flex items-center justify-center text-xs text-slate-400">
                No authentic engineered environmental features generated yet.
              </div>
            )}
          </CardContent>
        </Card>

        <Card>
          <CardHeader
            title="Mapping Quality Distribution (SST vs TCHP)"
            subtitle="Preserves EXACT, INTERPOLATED, APPROXIMATE, and UNAVAILABLE codes"
          />
          <CardContent className="p-4 h-64">
            {quality && quality.total_features > 0 ? (
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={mappingQualityData}>
                  <CartesianGrid strokeDasharray="3 3" stroke={theme.grid} />
                  <XAxis dataKey="quality" stroke={theme.ink} fontSize={11} />
                  <YAxis stroke={theme.ink} fontSize={11} />
                  <Tooltip
                    contentStyle={{ backgroundColor: theme.sheet, borderColor: theme.sheetBorder, color: theme.text }}
                  />
                  <Legend />
                  <Bar dataKey="SST" fill={theme.secondBar} radius={[4, 4, 0, 0]} />
                  <Bar dataKey="TCHP" fill={theme.forecast} radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            ) : (
              <div className="h-full flex items-center justify-center text-xs text-slate-400">
                No authentic mapping quality records available yet.
              </div>
            )}
          </CardContent>
        </Card>
      </div>

      {/* Cyclone-Level Environmental Summary */}
      <Card>
        <CardHeader
          title="Cyclone-Level Environmental Summary"
          subtitle="How many positions of the selected storm have ocean data"
        />
        <CardContent className="p-4">
          {cycloneLoading ? (
            <Skeleton className="h-20 w-full" />
          ) : cycloneEnv && cycloneEnv.has_records ? (
            <div className="grid grid-cols-1 md:grid-cols-3 gap-4 text-xs">
              <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800 space-y-1">
                <div className="text-slate-400">Storm Coverage</div>
                <div className="text-base font-bold text-slate-100">
                  {cycloneEnv.usable_feature_records} / {cycloneEnv.total_storm_observations} observations
                </div>
                <div className="text-slate-400">
                  Coverage ratio: {cycloneEnv.observation_coverage_ratio !== null ? `${Math.round(cycloneEnv.observation_coverage_ratio * 100)}%` : '—'}
                </div>
              </div>
              <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800 space-y-1">
                <div className="text-slate-400">SST (°C)</div>
                <div className="text-base font-bold text-orange-300">
                  {cycloneEnv.sst.average !== null ? `${cycloneEnv.sst.min} – ${cycloneEnv.sst.max} (avg ${cycloneEnv.sst.average})` : 'Unavailable'}
                </div>
                <div className="text-slate-400">
                  Available: {cycloneEnv.sst.available_count} · Unavailable: {cycloneEnv.sst.unavailable_count}
                </div>
              </div>
              <div className="p-3 rounded-lg bg-navy-950/60 border border-slate-800 space-y-1">
                <div className="text-slate-400">TCHP (kJ/cm²)</div>
                <div className="text-base font-bold text-cyan-300">
                  {cycloneEnv.tchp.average !== null ? `${cycloneEnv.tchp.min} – ${cycloneEnv.tchp.max} (avg ${cycloneEnv.tchp.average})` : 'Unavailable'}
                </div>
                <div className="text-slate-400">
                  Available: {cycloneEnv.tchp.available_count} · Unavailable: {cycloneEnv.tchp.unavailable_count}
                </div>
              </div>
            </div>
          ) : (
            <div className="text-xs text-slate-400 py-4 text-center">
              {selectedCyclone
                ? `No authentic environmental feature records exist for ${selectedCyclone.name || selectedCyclone.id} yet.`
                : 'Select a cyclone to view environmental feature coverage.'}
            </div>
          )}
        </CardContent>
      </Card>

      {/* Dataset Coverage Table */}
      <Card>
        <CardHeader
          title="Authentic Environmental Dataset Coverage"
          subtitle="Excludes synthetic test fixtures by default"
        />
        <CardContent className="p-0 overflow-x-auto">
          {datasets && datasets.items.length > 0 ? (
            <table className="w-full text-left text-xs">
              <thead className="bg-navy-950/60 text-slate-400 border-b border-slate-800">
                <tr>
                  <th className="px-4 py-2.5">Dataset Key</th>
                  <th className="px-4 py-2.5">Source</th>
                  <th className="px-4 py-2.5">Variable</th>
                  <th className="px-4 py-2.5">Units</th>
                  <th className="px-4 py-2.5">Resolution</th>
                  <th className="px-4 py-2.5">Observations</th>
                  <th className="px-4 py-2.5">Checksum</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/70 text-slate-300">
                {datasets.items.map((ds) => (
                  <tr key={ds.id} className="hover:bg-slate-800/30">
                    <td className="px-4 py-2.5 font-mono text-cyan-300">{ds.dataset_key}</td>
                    <td className="px-4 py-2.5">{ds.source_name}</td>
                    <td className="px-4 py-2.5">
                      <Badge variant="cyan" size="sm">{ds.dataset_type}</Badge>
                    </td>
                    <td className="px-4 py-2.5">{ds.units}</td>
                    <td className="px-4 py-2.5">{ds.spatial_resolution || '—'} / {ds.temporal_resolution || '—'}</td>
                    <td className="px-4 py-2.5">{ds.observation_count.toLocaleString()}</td>
                    <td className="px-4 py-2.5 font-mono text-[11px] text-slate-400">
                      {ds.checksum_sha256 ? `${ds.checksum_sha256.slice(0, 12)}...` : '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          ) : (
            <div className="p-6 text-center text-xs text-slate-400">
              No authentic environmental datasets ingested yet. Synthetic verification datasets are excluded from public analytics.
            </div>
          )}
        </CardContent>
      </Card>

      {/* Feature-Generation History */}
      <Card>
        <CardHeader
          title="Feature-Generation Run History"
          subtitle="Audit trail of environmental feature engineering runs"
        />
        <CardContent className="p-0 overflow-x-auto">
          {history && history.items.length > 0 ? (
            <table className="w-full text-left text-xs">
              <thead className="bg-navy-950/60 text-slate-400 border-b border-slate-800">
                <tr>
                  <th className="px-4 py-2.5">Run</th>
                  <th className="px-4 py-2.5">Storm</th>
                  <th className="px-4 py-2.5">Status</th>
                  <th className="px-4 py-2.5">Historical-As-Of</th>
                  <th className="px-4 py-2.5">Evaluated</th>
                  <th className="px-4 py-2.5">Inserted / Updated</th>
                  <th className="px-4 py-2.5">Started</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/70 text-slate-300">
                {history.items.map((r) => (
                  <tr key={r.run_id} className="hover:bg-slate-800/30">
                    <td className="px-4 py-2.5 font-mono">#{r.run_id}</td>
                    <td className="px-4 py-2.5">{r.storm_name || r.storm_external_id}</td>
                    <td className="px-4 py-2.5">
                      <Badge variant={r.status === 'COMPLETED' ? 'emerald' : 'rose'} size="sm">
                        {r.status}
                      </Badge>
                    </td>
                    <td className="px-4 py-2.5">{r.historical_as_of_mode ? 'Yes' : 'No'}</td>
                    <td className="px-4 py-2.5">{r.observations_evaluated}</td>
                    <td className="px-4 py-2.5">{r.features_inserted} / {r.features_updated}</td>
                    <td className="px-4 py-2.5 font-mono text-[11px]">{formatIsoDate(r.started_at_utc)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          ) : (
            <div className="p-6 text-center text-xs text-slate-400">
              No authentic feature-generation runs recorded yet.
            </div>
          )}
        </CardContent>
      </Card>

      {/* Limitations Notice */}
      {overview?.limitations && overview.limitations.length > 0 && (
        <Card className="border-slate-800/80 bg-navy-900/50">
          <CardContent className="p-4 flex items-start gap-3 text-xs text-slate-400">
            <Info className="h-4 w-4 text-cyan-400 shrink-0 mt-0.5" />
            <ul className="list-disc list-inside space-y-1">
              {overview.limitations.map((lim, idx) => (
                <li key={idx}>{lim}</li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}
        </div>
      </details>
    </div>
  );
};
