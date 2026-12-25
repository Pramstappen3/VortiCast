import React, { useEffect, useState } from 'react';
import { modelService } from '../services/modelService';
import {
  BackendEvaluationHistoryResponse,
  BackendModelEvaluation,
  LatestEvaluationResponse,
  ModelLifecycleItem,
  TrainingRunItem,
} from '../types/model';
import { Card, CardContent, CardHeader } from '../components/ui/Card';
import { Badge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import { AlertCircle, CheckCircle2, Cpu, Info, ShieldCheck, TrendingDown } from 'lucide-react';
import { formatIsoDate } from '../utils/formatters';

function isUnavailable(res: LatestEvaluationResponse): res is { available: false; message: string } {
  return 'available' in res && res.available === false;
}
import { windLabel, windValue } from '../utils/units';

function fmtMetric(val: number | null | undefined, unit: string, decimals = 2): string {
  if (val === null || val === undefined) return 'N/A';
  return `${val.toFixed(decimals)} ${unit}`;
}

const fmtWind = (knots: number | null | undefined) =>
  fmtMetric(knots == null ? knots : windValue(knots, 2), windLabel());

export const ModelPerformancePage: React.FC = () => {
  const [latest, setLatest] = useState<BackendModelEvaluation | null>(null);
  const [unavailableMsg, setUnavailableMsg] = useState<string | null>(null);
  const [history, setHistory] = useState<BackendEvaluationHistoryResponse | null>(null);
  const [trainingRuns, setTrainingRuns] = useState<TrainingRunItem[]>([]);
  const [lifecycleRecords, setLifecycleRecords] = useState<ModelLifecycleItem[]>([]);
  const [page, setPage] = useState(0);
  const pageSize = 10;
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    async function load() {
      setLoading(true);
      setError(null);
      try {
        const [latestRes, histRes, runsRes, lifeRes] = await Promise.all([
          modelService.getLatestEvaluation(),
          modelService.getEvaluationHistory(page, pageSize),
          modelService.getTrainingRuns(0, 10).catch(() => ({ total: 0, page: 0, size: 10, items: [] })),
          modelService.getLifecycleRecords(0, 10).catch(() => ({ total: 0, page: 0, size: 10, items: [] })),
        ]);
        if (!active) return;
        if (isUnavailable(latestRes)) {
          setLatest(null);
          setUnavailableMsg(latestRes.message);
        } else {
          setLatest(latestRes);
          setUnavailableMsg(null);
        }
        setHistory(histRes);
        setTrainingRuns(runsRes.items);
        setLifecycleRecords(lifeRes.items);
      } catch (err) {
        if (!active) return;
        setError(err instanceof Error ? err.message : 'Failed to load model evaluation data');
      } finally {
        if (active) setLoading(false);
      }
    }
    load();
    return () => {
      active = false;
    };
  }, [page]);

  if (loading) {
    return (
      <div className="space-y-4">
        <div className="h-8 w-64 bg-slate-800 animate-pulse rounded" />
        <div className="h-64 w-full bg-slate-900 animate-pulse rounded-xl" />
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-100 tracking-tight flex items-center gap-2">
            <Cpu className="h-5 w-5 text-cyan-400" />
            <span>Model Evaluation & Verification Metrics</span>
          </h1>
          <p className="text-xs text-slate-400 mt-1">
            Genuine validation metrics persisted in PostgreSQL from held-out cyclone evaluation runs.
          </p>
        </div>

        {latest && (
          <div className="flex items-center gap-2">
            <Badge variant="emerald" size="md" dot>
              {latest.dataset_split.toUpperCase()} SPLIT
            </Badge>
            <span className="text-xs font-mono text-slate-400">
              {latest.model_name} v{latest.model_version}
            </span>
          </div>
        )}
      </div>

      {error && (
        <Card className="p-4 border-red-500/40 bg-red-950/30">
          <div className="flex items-center gap-2 text-sm text-red-200">
            <AlertCircle className="h-4 w-4 text-red-400 shrink-0" />
            <span>{error}</span>
          </div>
        </Card>
      )}

      {!error && !latest && unavailableMsg && (
        <Card className="p-6 border-slate-800 bg-navy-900">
          <div className="flex items-start gap-3">
            <Info className="h-5 w-5 text-cyan-400 mt-0.5 shrink-0" />
            <div>
              <h2 className="text-sm font-semibold text-slate-200">No Model Evaluations Available</h2>
              <p className="text-xs text-slate-400 mt-1">{unavailableMsg}</p>
            </div>
          </div>
        </Card>
      )}

      {latest && (
        <>
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
            <Card className="p-4 bg-navy-900 border-slate-800">
              <div className="flex items-center justify-between mb-2">
                <span className="text-xs font-semibold text-slate-400 uppercase">Mean Track Error</span>
                <CheckCircle2 className="h-4 w-4 text-cyan-400" />
              </div>
              <div className="text-2xl font-bold font-mono text-cyan-300">
                {fmtMetric(latest.track_metrics.mean_error_km, 'km')}
              </div>
              <p className="text-[11px] text-slate-500 mt-1">
                Median: {fmtMetric(latest.track_metrics.median_error_km, 'km')} • Max:{' '}
                {fmtMetric(latest.track_metrics.max_error_km, 'km')}
              </p>
            </Card>

            <Card className="p-4 bg-navy-900 border-slate-800">
              <div className="flex items-center justify-between mb-2">
                <span className="text-xs font-semibold text-slate-400 uppercase">Intensity Error (MAE / RMSE)</span>
                <TrendingDown className="h-4 w-4 text-emerald-400" />
              </div>
              <div className="text-2xl font-bold font-mono text-emerald-300">
                {fmtWind(latest.intensity_metrics.wind_mae_kts)}
              </div>
              <p className="text-[11px] text-slate-500 mt-1">
                RMSE: {fmtWind(latest.intensity_metrics.wind_rmse_kts)}
              </p>
            </Card>

            <Card className="p-4 bg-navy-900 border-slate-800">
              <div className="flex items-center justify-between mb-2">
                <span className="text-xs font-semibold text-slate-400 uppercase">Evaluated Samples</span>
                <ShieldCheck className="h-4 w-4 text-indigo-400" />
              </div>
              <div className="text-2xl font-bold font-mono text-indigo-300">
                {latest.track_sample_count} / {latest.intensity_sample_count}
              </div>
              <p className="text-[11px] text-slate-500 mt-1">
                Track / Intensity samples ({latest.forecast_horizon_hours}h horizon)
              </p>
            </Card>
          </div>

          <Card>
            <CardHeader
              title="Evaluation Provenance & Limitations"
              subtitle={`Dataset: ${latest.dataset_name} • Method: ${latest.evaluation_method} • Evaluated: ${formatIsoDate(latest.evaluated_at_utc)}`}
            />
            <CardContent className="space-y-2 text-xs text-slate-300">
              <div>
                Coordinate MAE: Lat {fmtMetric(latest.track_metrics.latitude_mae_deg, '°', 3)}, Lon{' '}
                {fmtMetric(latest.track_metrics.longitude_mae_deg, '°', 3)}
              </div>
              {latest.limitations.length > 0 && (
                <ul className="list-disc pl-5 text-slate-400 space-y-1">
                  {latest.limitations.map((lim, idx) => (
                    <li key={idx}>{lim}</li>
                  ))}
                </ul>
              )}
            </CardContent>
          </Card>
        </>
      )}

      {history && history.items.length > 0 && (
        <Card>
          <CardHeader
            title="Evaluation History"
            subtitle={`Showing ${history.items.length} of ${history.total} recorded evaluations`}
          />
          <CardContent className="overflow-x-auto">
            <table className="w-full text-left text-xs text-slate-300">
              <thead className="border-b border-slate-800 text-slate-400 uppercase">
                <tr>
                  <th className="py-2 pr-4">Evaluated (UTC)</th>
                  <th className="py-2 pr-4">Model</th>
                  <th className="py-2 pr-4">Dataset</th>
                  <th className="py-2 pr-4">Samples (T/I)</th>
                  <th className="py-2 pr-4">Track Mean</th>
                  <th className="py-2">Wind MAE</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/60">
                {history.items.map((item) => (
                  <tr key={item.evaluation_id}>
                    <td className="py-2 pr-4 font-mono">{formatIsoDate(item.evaluated_at_utc)}</td>
                    <td className="py-2 pr-4">{item.model_name} v{item.model_version}</td>
                    <td className="py-2 pr-4">{item.dataset_name} ({item.dataset_split})</td>
                    <td className="py-2 pr-4 font-mono">{item.track_sample_count}/{item.intensity_sample_count}</td>
                    <td className="py-2 pr-4 font-mono">{fmtMetric(item.track_metrics.mean_error_km, 'km')}</td>
                    <td className="py-2 font-mono">{fmtWind(item.intensity_metrics.wind_mae_kts)}</td>
                  </tr>
                ))}
              </tbody>
            </table>

            <div className="flex items-center justify-end gap-2 mt-4">
              <Button size="sm" variant="secondary" disabled={page === 0} onClick={() => setPage((p) => Math.max(0, p - 1))}>
                Previous
              </Button>
              <Button
                size="sm"
                variant="secondary"
                disabled={(page + 1) * pageSize >= history.total}
                onClick={() => setPage((p) => p + 1)}
              >
                Next
              </Button>
            </div>
          </CardContent>
        </Card>
      )}

      {/* Training Experiment Registry (Read-Only) */}
      <Card>
        <CardHeader
          title="Training Experiment Registry"
          subtitle="Reproducible training runs (distinguishing validation tuning metrics from held-out test metrics)"
        />
        <CardContent className="overflow-x-auto">
          {trainingRuns.length > 0 ? (
            <table className="w-full text-left text-xs text-slate-300">
              <thead className="border-b border-slate-800 text-slate-400 uppercase">
                <tr>
                  <th className="py-2 pr-4">Run ID</th>
                  <th className="py-2 pr-4">Model</th>
                  <th className="py-2 pr-4">Status</th>
                  <th className="py-2 pr-4">Dataset (SHA-256)</th>
                  <th className="py-2 pr-4">Splits (T/V/Test)</th>
                  <th className="py-2 pr-4">Val Track Mean</th>
                  <th className="py-2">Seed</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/60">
                {trainingRuns.map((run) => (
                  <tr key={run.run_id}>
                    <td className="py-2 pr-4 font-mono text-cyan-300">{run.run_id}</td>
                    <td className="py-2 pr-4">{run.model_family} v{run.model_version}</td>
                    <td className="py-2 pr-4">
                      <Badge variant={run.status === 'COMPLETED' ? 'emerald' : 'rose'} size="sm">
                        {run.status}
                      </Badge>
                    </td>
                    <td className="py-2 pr-4 font-mono text-[11px]">
                      {run.dataset_name} ({run.dataset_sha256.slice(0, 10)}...)
                    </td>
                    <td className="py-2 pr-4 font-mono">
                      {run.train_storm_count}/{run.val_storm_count}/{run.test_storm_count}
                    </td>
                    <td className="py-2 pr-4 font-mono">
                      {typeof run.validation_metrics?.track_mean_error_km === 'number'
                        ? `${run.validation_metrics.track_mean_error_km.toFixed(2)} km`
                        : 'N/A'}
                    </td>
                    <td className="py-2 font-mono">{run.random_seed}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          ) : (
            <div className="py-4 text-center text-xs text-slate-400">
              No training runs registered yet. Production is pinned to v3.1.0.
            </div>
          )}
        </CardContent>
      </Card>

      {/* Model Lifecycle & Artifact Integrity (Read-Only) */}
      <Card>
        <CardHeader
          title="Model Lifecycle & Artifact Integrity"
          subtitle="Controlled promotion states (trained models are never auto-deployed; production default is v3.1.0)"
        />
        <CardContent className="overflow-x-auto">
          {lifecycleRecords.length > 0 ? (
            <table className="w-full text-left text-xs text-slate-300">
              <thead className="border-b border-slate-800 text-slate-400 uppercase">
                <tr>
                  <th className="py-2 pr-4">Model</th>
                  <th className="py-2 pr-4">Lifecycle State</th>
                  <th className="py-2 pr-4">Checksum Verified</th>
                  <th className="py-2 pr-4">Promotion Eligible</th>
                  <th className="py-2">Track SHA-256</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/60">
                {lifecycleRecords.map((rec) => (
                  <tr key={`${rec.model_name}-${rec.model_version}`}>
                    <td className="py-2 pr-4">{rec.model_name} v{rec.model_version}</td>
                    <td className="py-2 pr-4">
                      <Badge variant={rec.lifecycle_state === 'DEPLOYED' ? 'emerald' : 'amber'} size="sm">
                        {rec.lifecycle_state}
                      </Badge>
                    </td>
                    <td className="py-2 pr-4">{rec.checksum_verified ? 'Verified' : 'Unverified'}</td>
                    <td className="py-2 pr-4">{rec.promotion_eligible ? 'Eligible' : 'Blocked'}</td>
                    <td className="py-2 font-mono text-[11px]">{rec.track_artifact_sha256.slice(0, 12)}...</td>
                  </tr>
                ))}
              </tbody>
            </table>
          ) : (
            <div className="py-4 text-center text-xs text-slate-400">
              No lifecycle records registered yet.
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
};
