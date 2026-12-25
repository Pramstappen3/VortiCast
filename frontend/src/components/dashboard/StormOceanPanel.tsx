import React, { useEffect, useState } from 'react';
import { CartesianGrid, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { Thermometer, Waves, Wind } from 'lucide-react';
import { Cyclone } from '../../types/cyclone';
import { StormOceanPoint } from '../../types/environmentalAnalytics';
import { environmentalAnalyticsService } from '../../services/environmentalAnalyticsService';
import { Card, CardContent, CardHeader } from '../ui/Card';
import { Skeleton } from '../ui/Skeleton';
import { formatIsoDate } from '../../utils/formatters';
import { windLabel, windValue } from '../../utils/units';
import { theme } from '../../config/theme';

const WARM_ENOUGH_C = 26.5; // the usual lower limit for tropical cyclones to form

interface StormOceanPanelProps {
  cyclone: Cyclone | null;
  heatDataEnd: string | null; // last day of NOAA's ocean heat data
}

interface ChartRow {
  time: number;
  sst: number | null;
  heat: number | null;
  wind: number | null;
}

const day = (time: number) =>
  new Date(time).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', timeZone: 'UTC' });

const TrackChart: React.FC<{
  title: string;
  subtitle: string;
  icon: React.ReactNode;
  rows: ChartRow[];
  field: 'sst' | 'heat' | 'wind';
  unit: string;
  color: string;
  children?: React.ReactNode;
}> = ({ title, subtitle, icon, rows, field, unit, color, children }) => (
  <Card>
    <CardHeader title={title} subtitle={subtitle} icon={icon} />
    <CardContent className="h-56">
      <ResponsiveContainer width="100%" height="100%">
        <LineChart data={rows} syncId="ocean" margin={{ top: 8, right: 16, left: -12, bottom: 0 }}>
          <CartesianGrid strokeDasharray="3 3" stroke={theme.grid} />
          <XAxis
            dataKey="time"
            type="number"
            domain={['dataMin', 'dataMax']}
            tickFormatter={day}
            stroke={theme.ink}
            fontSize={11}
            minTickGap={40}
          />
          <YAxis
            stroke={theme.ink}
            fontSize={11}
            domain={
              field === 'sst'
                ? [(min: number) => Math.floor(Math.min(min, WARM_ENOUGH_C) - 0.5), (max: number) => Math.ceil(max)]
                : [0, 'auto']
            }
          />
          <Tooltip
            contentStyle={{ backgroundColor: theme.sheet, borderColor: theme.sheetBorder, color: theme.text, fontSize: 12 }}
            labelFormatter={(time: number) => formatIsoDate(new Date(time).toISOString())}
            formatter={(value: number) => [`${value} ${unit}`, title]}
          />
          {children}
          {/* Most tracks have a wind only every second position. Gaps in ocean data stay visible: they are land. */}
          <Line dataKey={field} connectNulls={field === 'wind'} stroke={color} strokeWidth={2} dot={rows.length < 12} isAnimationActive={false} />
        </LineChart>
      </ResponsiveContainer>
    </CardContent>
  </Card>
);

/** Sea temperature and ocean heat along the track of one storm, next to its wind. */
export const StormOceanPanel: React.FC<StormOceanPanelProps> = ({ cyclone, heatDataEnd }) => {
  const [points, setPoints] = useState<StormOceanPoint[] | null>(null);
  const [failed, setFailed] = useState(false);
  const stormId = cyclone?.id;

  useEffect(() => {
    if (!stormId) return;
    let current = true;
    setPoints(null);
    setFailed(false);
    environmentalAnalyticsService
      .getStormOceanPoints(stormId)
      .then((items) => current && setPoints(items))
      .catch(() => current && setFailed(true));
    return () => {
      current = false;
    };
  }, [stormId]);

  if (!cyclone) return null;
  if (failed) {
    return <Card className="p-6 text-sm text-slate-400">The ocean data could not be loaded. Try Refresh.</Card>;
  }
  if (!points) return <Skeleton className="h-72 w-full rounded-xl" />;

  const windAt = new Map(
    [...(cyclone.history ?? []), ...(cyclone.current ? [cyclone.current] : [])].map((p) => [
      new Date(p.timestamp).getTime(),
      p.windSpeedKnots,
    ])
  );
  const rows: ChartRow[] = points.map((p) => {
    const time = new Date(p.storm_observation_time_utc).getTime();
    const knots = windAt.get(time);
    return { time, sst: p.sst_c, heat: p.tchp_kj_cm2, wind: knots == null ? null : windValue(knots) };
  });
  const seas = rows.filter((r): r is ChartRow & { sst: number } => r.sst !== null);
  const heats = rows.filter((r): r is ChartRow & { heat: number } => r.heat !== null);

  if (seas.length === 0) {
    return (
      <Card className="p-6 text-sm text-slate-400">
        There is no sea temperature for {cyclone.name}. NOAA has no values over land, and storms added today may not be
        matched yet.
      </Card>
    );
  }

  const last = seas[seas.length - 1];
  const warmest = seas.reduce((a, b) => (b.sst > a.sst ? b : a));
  const warmShare = Math.round((100 * seas.filter((r) => r.sst >= WARM_ENOUGH_C).length) / seas.length);
  const mostHeat = heats.length > 0 ? heats.reduce((a, b) => (b.heat > a.heat ? b : a)) : null;
  const noHeatReason =
    heatDataEnd && new Date(heatDataEnd).getTime() < rows[0].time
      ? `NOAA's data ends ${formatIsoDate(heatDataEnd).split(',')[0]} ${heatDataEnd.slice(0, 4)}`
      : 'No values along this track';

  const cards = [
    { label: 'Sea temperature, last position', value: `${last.sst.toFixed(1)} °C`, note: formatIsoDate(new Date(last.time).toISOString()) },
    { label: 'Warmest water crossed', value: `${warmest.sst.toFixed(1)} °C`, note: formatIsoDate(new Date(warmest.time).toISOString()) },
    { label: `Track over ${WARM_ENOUGH_C} °C or more`, value: `${warmShare}%`, note: 'Water this warm can feed a cyclone' },
    {
      label: 'Most ocean heat crossed',
      value: mostHeat ? `${Math.round(mostHeat.heat)} kJ/cm²` : 'Not available',
      note: mostHeat ? formatIsoDate(new Date(mostHeat.time).toISOString()) : noHeatReason,
    },
  ];

  return (
    <div className="space-y-4">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        {cards.map((c) => (
          <Card key={c.label} className="p-4">
            <span className="text-xs text-slate-400">{c.label}</span>
            <div className="text-2xl font-bold font-mono text-slate-100 mt-1">{c.value}</div>
            <p className="text-xs text-slate-400 mt-1">{c.note}</p>
          </Card>
        ))}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <TrackChart
          title="Sea surface temperature"
          subtitle="°C under the storm. Gaps are over land."
          icon={<Thermometer className="h-4 w-4 text-orange-400" />}
          rows={rows}
          field="sst"
          unit="°C"
          color={theme.secondBar}
        >
          <ReferenceLine
            y={WARM_ENOUGH_C}
            stroke={theme.ink}
            strokeDasharray="4 4"
            label={{ value: `${WARM_ENOUGH_C} °C`, position: 'insideBottomLeft', fill: theme.ink, fontSize: 11 }}
          />
        </TrackChart>
        <TrackChart
          title="Wind speed"
          subtitle={`Sustained wind in ${windLabel()}, at the same times`}
          icon={<Wind className="h-4 w-4 text-cyan-400" />}
          rows={rows}
          field="wind"
          unit={windLabel()}
          color={theme.observed}
        />
        {mostHeat && (
          <TrackChart
            title="Ocean heat (TCHP)"
            subtitle="kJ/cm² stored in water above 26 °C. Deep warm water keeps feeding a storm."
            icon={<Waves className="h-4 w-4 text-cyan-400" />}
            rows={rows}
            field="heat"
            unit="kJ/cm²"
            color={theme.forecast}
          />
        )}
      </div>

      <p className="text-xs text-slate-400">
        Shown as background. The forecast models do not use these values yet. Each value is the newest daily one from
        before that time. Sources: NOAA OISST v2.1 and NOAA AOML.
      </p>
    </div>
  );
};
