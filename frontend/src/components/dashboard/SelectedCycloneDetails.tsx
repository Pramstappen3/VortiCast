import React from 'react';
import { Cyclone } from '../../types/cyclone';
import { Card, CardHeader, CardContent } from '../ui/Card';
import { Badge } from '../ui/Badge';
import { 
  Wind, 
  Compass, 
  Gauge, 
  MapPin, 
  Clock, 
  ShieldAlert, 
  AlertCircle 
} from 'lucide-react';
import { 
  formatCoordinates, 
  formatWindSpeed, 
  formatPressure, 
  formatIsoDate, 
  getCategoryBadgeStyle 
} from '../../utils/formatters';

interface SelectedCycloneDetailsProps {
  cyclone: Cyclone | null;
  windUnit?: 'kt' | 'kmh' | 'mph';
}

export const SelectedCycloneDetails: React.FC<SelectedCycloneDetailsProps> = ({
  cyclone,
  windUnit = 'kt',
}) => {
  if (!cyclone) {
    return (
      <Card className="h-full flex items-center justify-center p-8 text-center text-slate-500">
        <div>
          <AlertCircle className="h-8 w-8 mx-auto text-slate-600 mb-2" />
          <p className="text-sm">Select a cyclone from the list or map to inspect parameters.</p>
        </div>
      </Card>
    );
  }

  if (!cyclone.current) {
    return (
      <Card className="h-full flex items-center justify-center p-8 text-center text-slate-400">
        <div>
          <AlertCircle className="h-8 w-8 mx-auto text-amber-400 mb-2" />
          <p className="text-sm font-medium text-slate-200">{cyclone.name}</p>
          <p className="text-xs text-slate-500 mt-1">No position or wind data is stored for this storm</p>
        </div>
      </Card>
    );
  }

  const current = cyclone.current;
  const badgeStyle = getCategoryBadgeStyle(current.category);

  return (
    <Card className="h-full flex flex-col">
      <CardHeader
        title={cyclone.name}
        subtitle={`${cyclone.code} • ${cyclone.basin}`}
        icon={<ShieldAlert className="h-5 w-5 text-cyan-400" />}
        action={
          <span className={`inline-block shrink-0 max-w-[9rem] text-center text-xs px-2.5 py-1 rounded-lg border font-semibold ${badgeStyle.bg} ${badgeStyle.text} ${badgeStyle.border}`}>
            {cyclone.current.category}
          </span>
        }
      />

      <CardContent className="space-y-4 flex-1">
        {/* Core telemetry grid */}
        <div className="grid grid-cols-2 gap-3">
          {/* Coordinates */}
          <div className="bg-navy-950/70 p-3 rounded-lg border border-slate-800">
            <div className="flex items-center gap-1.5 text-xs text-slate-400 mb-1">
              <MapPin className="h-3.5 w-3.5 text-cyan-400" />
              <span>Center Fix</span>
            </div>
            <div className="text-sm font-mono font-semibold text-slate-100">
              {formatCoordinates(cyclone.current.lat, cyclone.current.lon)}
            </div>
            <div className="text-[10px] text-slate-500 mt-0.5">Latest observation</div>
          </div>

          {/* Maximum Sustained Wind */}
          <div className="bg-navy-950/70 p-3 rounded-lg border border-slate-800">
            <div className="flex items-center gap-1.5 text-xs text-slate-400 mb-1">
              <Wind className="h-3.5 w-3.5 text-rose-400" />
              <span>Max Sustained Wind</span>
            </div>
            <div className="text-sm font-mono font-bold text-rose-300">
              {formatWindSpeed(cyclone.current.windSpeedKnots, windUnit)}
            </div>
            <div className="text-[10px] text-slate-500 mt-0.5">
              Last recorded value
            </div>
          </div>

          {/* Central Pressure */}
          <div className="bg-navy-950/70 p-3 rounded-lg border border-slate-800">
            <div className="flex items-center gap-1.5 text-xs text-slate-400 mb-1">
              <Gauge className="h-3.5 w-3.5 text-amber-400" />
              <span>Minimum Pressure</span>
            </div>
            <div className="text-sm font-mono font-semibold text-amber-300">
              {formatPressure(cyclone.current.centralPressureHpa)}
            </div>
            <div className="text-[10px] text-slate-500 mt-0.5">Last recorded value</div>
          </div>

          {/* Movement Vector */}
          <div className="bg-navy-950/70 p-3 rounded-lg border border-slate-800">
            <div className="flex items-center gap-1.5 text-xs text-slate-400 mb-1">
              <Compass className="h-3.5 w-3.5 text-indigo-400" />
              <span>Movement</span>
            </div>
            <div className="text-sm font-mono font-semibold text-slate-100">
              {cyclone.current.movementDirection} @ {cyclone.current.movementSpeedKmh} km/h
            </div>
            <div className="text-[10px] text-slate-500 mt-0.5">Latest direction, average speed</div>
          </div>
        </div>

        {/* Observation time */}
        <div className="flex items-center justify-between text-xs bg-navy-950/40 px-3 py-2 rounded-lg border border-slate-800/60 text-slate-400">
          <div className="flex items-center gap-1.5">
            <Clock className="h-3.5 w-3.5 text-slate-400" />
            <span>Observation Epoch:</span>
          </div>
          <span className="font-mono text-slate-200">
            {formatIsoDate(cyclone.current.timestamp)}
          </span>
        </div>

        {/* Landfall threat indicator & Regions */}
        <div className="bg-navy-950/70 p-3 rounded-lg border border-slate-800">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-semibold text-slate-300">Landfall Assessment</span>
            {cyclone.landfallThreat === undefined ? (
              <Badge variant="slate" size="sm">Not Assessed</Badge>
            ) : cyclone.landfallThreat ? (
              <Badge variant="rose" size="sm" dot>Threat Imminent</Badge>
            ) : (
              <Badge variant="emerald" size="sm">No Threat</Badge>
            )}
          </div>
          <div className="text-xs text-slate-400">
            {cyclone.affectedRegions.length > 0
              ? `Affected regions: ${cyclone.affectedRegions.join(', ')}`
              : 'VortiCast does not predict landfall. Check the forecast track on the map.'}
          </div>
        </div>
      </CardContent>
    </Card>
  );
};
