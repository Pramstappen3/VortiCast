import React, { useEffect, useMemo, useState } from 'react';
import { 
  MapContainer, 
  TileLayer, 
  WMSTileLayer,
  Marker, 
  Popup, 
  Polyline, 
  CircleMarker,
  Circle,
  useMap 
} from 'react-leaflet';
import L from 'leaflet';
import { Cyclone } from '../../types/cyclone';
import { ForecastPoint } from '../../types/prediction';
import { formatCoordinates, formatWindSpeed, formatPressure, formatTrackError, getCategoryBadgeStyle } from '../../utils/formatters';
import {
  GIBS_LAYERS,
  LIVE_REFRESH_MS,
  WORLD_LAYER_ID,
  WORLD_WMS_URL,
  buildGibsTileUrl,
  buildLiveTileUrl,
  fetchLatestImageTime,
  fetchNearestImageDate,
  getUtcDateString,
  nearestLiveSatellite,
  validateGibsSelection,
} from '../../config/gibsLayers';
import { AlertTriangle, Satellite, Loader2, SlidersHorizontal } from 'lucide-react';
import { windLabel, windValue } from '../../utils/units';
import { theme } from '../../config/theme';
import { FilledTileLayer } from './FilledTileLayer';

interface CycloneMapProps {
  cyclones: Cyclone[];
  selectedCyclone: Cyclone | null;
  onSelectCyclone?: (c: Cyclone) => void;
  forecastPoints?: ForecastPoint[];
  showForecastCone?: boolean;
  showHistoricalTrack?: boolean;
}

// Helper to auto-recenter map when selected cyclone changes
const RecenterMap: React.FC<{ center: [number, number]; zoom?: number }> = ({ center, zoom = 6 }) => {
  const map = useMap();
  const [lat, lon] = center;
  // Compare the numbers: the array is new on every render, which sent the map back while tiles were loading.
  useEffect(() => {
    // One world around the storm: the copies beside it have no storms on them.
    // The limit is set after the flight, because it would interrupt it.
    const setEdges = () => map.setMaxBounds([[-85, lon - 180], [85, lon + 180]]);
    map.setMaxBounds(undefined);
    map.flyTo([lat, lon], zoom, { duration: 1.2 });
    map.once('moveend', setEdges);
    return () => {
      map.off('moveend', setEdges);
    };
  }, [lat, lon, zoom, map]);
  return null;
};

const touchScreen = window.matchMedia?.('(pointer: coarse)').matches ?? false;

// Stops zooming out at about one world, whatever the width of the map
const LimitZoomOut: React.FC = () => {
  const map = useMap();
  useEffect(() => {
    const limit = () => map.setMinZoom(Math.max(1, Math.round(Math.log2(map.getSize().x / 256))));
    limit();
    map.on('resize', limit);
    return () => {
      map.off('resize', limit);
    };
  }, [map]);
  return null;
};

// Wind range of a storm class, up to but not including the next class
const windRange = (from: number, next: number) => `${windValue(from)}–${windValue(next) - 1}`;

// Custom SVG icon generator for storm center
const createStormIcon = (category: string, isSelected: boolean) => {
  let color: string = theme.storm.weaker;
  if (category.includes('Super')) color = theme.storm.super;
  else if (category.includes('Extremely')) color = theme.storm.extremelySevere;
  else if (category.includes('Very')) color = theme.storm.verySevere;
  else if (category.includes('Severe')) color = theme.storm.severe;
  else if (category.includes('Cyclonic Storm')) color = theme.storm.cyclonicStorm;

  const size = isSelected ? 36 : 28;
  const pulseSize = isSelected ? 48 : 36;

  return L.divIcon({
    className: 'custom-cyclone-marker',
    html: `
      <div style="position: relative; width: ${pulseSize}px; height: ${pulseSize}px; display: flex; align-items: center; justify-content: center;">
        <div style="position: absolute; width: 100%; height: 100%; border-radius: 50%; background: ${color}; opacity: 0.25; animation: ping 2s cubic-bezier(0, 0, 0.2, 1) infinite;"></div>
        <div style="width: ${size}px; height: ${size}px; border-radius: 50%; background: ${theme.sheet}; border: 2.5px solid ${color}; display: flex; align-items: center; justify-content: center; box-shadow: 0 0 10px ${color}66; color: ${color}; font-weight: bold; font-size: 11px;">
          🌀
        </div>
      </div>
    `,
    iconSize: [pulseSize, pulseSize],
    iconAnchor: [pulseSize / 2, pulseSize / 2],
    popupAnchor: [0, -pulseSize / 2],
  });
};

export const CycloneMap: React.FC<CycloneMapProps> = ({
  cyclones,
  selectedCyclone,
  onSelectCyclone,
  forecastPoints = [],
  showForecastCone = true,
  showHistoricalTrack = true,
}) => {
  // Tile server configuration from env or fallback
  const tileUrl = import.meta.env.VITE_MAP_TILE_URL || 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';
  const tileAttribution = import.meta.env.VITE_MAP_ATTRIBUTION || '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors';

  const todayUtc = getUtcDateString(0);
  const yesterdayUtc = getUtcDateString(-1);

  const [legendOpen, setLegendOpen] = useState(false); // phones only
  const [satelliteEnabled, setSatelliteEnabled] = useState<boolean>(false);
  const [controlsExpanded, setControlsExpanded] = useState<boolean>(false);
  const [selectedLayerId, setSelectedLayerId] = useState<string>(GIBS_LAYERS[0].id);
  const [selectedDate, setSelectedDate] = useState<string>(yesterdayUtc);
  const [hasCustomDate, setHasCustomDate] = useState<boolean>(false);
  const [opacity, setOpacity] = useState<number>(0.65);
  const [tileLoading, setTileLoading] = useState<boolean>(false);
  const [tileError, setTileError] = useState<string | null>(null);

  // Align default satellite date to the selected cyclone's observation date when available
  useEffect(() => {
    if (hasCustomDate) return;
    const obsTs = selectedCyclone?.current?.timestamp;
    if (obsTs && /^\d{4}-\d{2}-\d{2}/.test(obsTs)) {
      const obsDate = obsTs.slice(0, 10);
      if (obsDate <= todayUtc) {
        setSelectedDate(obsDate);
      }
    }
  }, [selectedCyclone?.id, selectedCyclone?.current?.timestamp, hasCustomDate, todayUtc]);

  const isLive = Boolean(GIBS_LAYERS.find((l) => l.id === selectedLayerId)?.live);
  // Live layers have no date to choose, so a date picked earlier must not block them.
  const requestedDate = isLive ? todayUtc : selectedDate;
  const gibsValidation = useMemo(
    () => validateGibsSelection(selectedLayerId, requestedDate, todayUtc),
    [selectedLayerId, requestedDate, todayUtc]
  );

  const activeGibsLayer = gibsValidation.valid ? gibsValidation.layer : null;
  // Ask NASA whether the layer has images for this day before drawing it
  const dayKey = activeGibsLayer && !activeGibsLayer.live ? `${activeGibsLayer.id} ${selectedDate}` : null;
  const [checkedDay, setCheckedDay] = useState<{ key: string; nearest: string | null } | null>(null);
  useEffect(() => {
    if (!satelliteEnabled || !activeGibsLayer || !dayKey) return;
    let current = true;
    fetchNearestImageDate(activeGibsLayer, selectedDate)
      // If the check itself fails, try the images anyway.
      .catch(() => selectedDate)
      .then((nearest) => current && setCheckedDay({ key: dayKey, nearest }));
    return () => {
      current = false;
    };
  }, [satelliteEnabled, activeGibsLayer, selectedDate, dayKey]);

  const dayIsChecked = dayKey !== null && checkedDay?.key === dayKey;
  const dayIsMissing = dayIsChecked && checkedDay?.nearest !== selectedDate;
  const gibsTileUrl =
    activeGibsLayer && !activeGibsLayer.worldMap && dayIsChecked && !dayIsMissing ? buildGibsTileUrl(activeGibsLayer, selectedDate) : null;
  const usualLayer = GIBS_LAYERS[0];
  const canUseUsualLayer = selectedLayerId !== usualLayer.id && selectedDate >= usualLayer.startDate;

  // Newest image time of each live satellite, checked again every ten minutes while the layer is shown
  const [liveTimes, setLiveTimes] = useState<Record<string, string>>({});
  useEffect(() => {
    if (!satelliteEnabled || !activeGibsLayer?.live) return;
    let current = true;
    const satellites = activeGibsLayer.live;
    const refresh = async () => {
      const results = await Promise.allSettled(satellites.map((s) => fetchLatestImageTime(activeGibsLayer, s.id)));
      if (!current) return;
      const times: Record<string, string> = {};
      results.forEach((r, i) => {
        if (r.status === 'fulfilled') times[satellites[i].id] = r.value;
      });
      // Keep the last known times when a check fails, so the map does not go blank.
      setLiveTimes((previous) => ({ ...previous, ...times }));
      setTileError(Object.keys(times).length === 0 ? 'NASA live images could not be reached. Trying again in 10 minutes.' : null);
    };
    refresh();
    const timer = setInterval(refresh, LIVE_REFRESH_MS);
    return () => {
      current = false;
      clearInterval(timer);
    };
  }, [satelliteEnabled, activeGibsLayer]);

  const stormLon = selectedCyclone?.current?.lon;
  const liveSatellite = activeGibsLayer?.live && stormLon != null ? nearestLiveSatellite(activeGibsLayer.live, stormLon) : null;
  const stormIsCurrent =
    Date.now() - new Date(selectedCyclone?.current?.timestamp ?? 0).getTime() < 24 * 60 * 60 * 1000;

  useEffect(() => {
    setTileError(null);
    if (satelliteEnabled && gibsTileUrl) {
      setTileLoading(true);
    } else {
      setTileLoading(false);
    }
  }, [satelliteEnabled, gibsTileUrl]);

  // Kept between renders, because a new object makes the layer load again.
  const worldParams = useMemo(
    () =>
      ({
        layers: WORLD_LAYER_ID,
        format: 'image/png',
        transparent: true,
        version: '1.3.0',
        // Without a time the server sends its newest picture.
        ...(selectedDate < todayUtc ? { time: `${selectedDate}T12:00:00Z` } : {}),
      }) as L.WMSParams,
    [selectedDate, todayUtc]
  );

  const tilesLoading = () => {
    setTileError(null);
    setTileLoading(true);
  };
  const tilesLoaded = () => setTileLoading(false);
  const tilesFailed = () => {
    setTileLoading(false);
    setTileError(
      `Some satellite images for ${selectedDate} did not load. Check the internet connection. Storm tracks are not affected.`
    );
  };

  // Fallback map center
  const firstWithCoords = cyclones.find(
    (c) => c.current?.lat != null && c.current?.lon != null
  );
  const defaultCenter: [number, number] =
    selectedCyclone?.current?.lat != null && selectedCyclone?.current?.lon != null
      ? [selectedCyclone.current.lat, selectedCyclone.current.lon]
      : firstWithCoords?.current
      ? [firstWithCoords.current.lat, firstWithCoords.current.lon]
      : [20.0, 90.0];

  if (cyclones.length === 0) {
    return (
      <div className="h-full w-full min-h-[400px] flex flex-col items-center justify-center bg-navy-950 text-slate-400 p-8 text-center rounded-xl border border-slate-800">
        <AlertTriangle className="h-10 w-10 text-amber-400 mb-3" />
        <h3 className="text-base font-semibold text-slate-200">No Cyclone Records Detected</h3>
        <p className="text-sm text-slate-400 max-w-md mt-1">
          Currently no active tropical cyclones or tropical depressions are registered in the global monitoring database.
        </p>
      </div>
    );
  }

  // Leaflet draws 179 to -179 across the whole map, so keep everything within 180 degrees of the storm.
  const trackLon = (lon: number): number => {
    return lon + 360 * Math.round((defaultCenter[1] - lon) / 360);
  };

  // Build coordinates for historical observed track
  const historicalCoords: [number, number][] = (selectedCyclone?.history || []).map((pt) => [pt.lat, trackLon(pt.lon)]);

  // Build coordinates for predicted trajectory
  const forecastCoords: [number, number][] = [
    ...(selectedCyclone?.current?.lat != null && selectedCyclone?.current?.lon != null
      ? [[selectedCyclone.current.lat, selectedCyclone.current.lon] as [number, number]]
      : []),
    ...forecastPoints.map((pt) => [pt.lat, trackLon(pt.lon)] as [number, number]),
  ];

  return (
    <div className="relative isolate w-full h-full min-h-[460px] rounded-xl overflow-hidden border border-slate-800 shadow-panel">
      {/* NASA GIBS Satellite Layer Control Panel */}
      <div className="map-tools absolute top-3 left-14 z-[400] max-w-xs">
        <div className="bg-navy-900/90 backdrop-blur-md border border-slate-800 rounded-lg shadow-lg text-xs text-slate-200">
          <div className="flex items-center justify-between gap-2 px-2.5 py-2">
            <button
              type="button"
              onClick={() => {
                const next = !satelliteEnabled;
                setSatelliteEnabled(next);
                if (next) setControlsExpanded(true);
              }}
              className={`flex items-center gap-1.5 px-2 py-1 rounded font-semibold transition-colors ${
                satelliteEnabled
                  ? 'bg-cyan-500/20 text-cyan-300 border border-cyan-500/40'
                  : 'bg-navy-950 text-slate-300 border border-slate-700 hover:border-slate-600'
              }`}
              aria-pressed={satelliteEnabled}
            >
              <Satellite className="h-3.5 w-3.5" />
              <span>{satelliteEnabled ? 'Satellite: ON' : 'Satellite: OFF'}</span>
            </button>

            <button
              type="button"
              onClick={() => setControlsExpanded((v) => !v)}
              className="p-1 rounded text-slate-400 hover:text-slate-200 hover:bg-slate-800/70 transition-colors"
              title="Configure NASA GIBS satellite overlay"
              aria-label="Toggle satellite layer controls"
            >
              <SlidersHorizontal className="h-3.5 w-3.5" />
            </button>
          </div>

          {controlsExpanded && (
            <div className="px-2.5 pb-2.5 pt-1.5 border-t border-slate-800/80 space-y-2">
              <div>
                <label className="block text-[10px] uppercase tracking-wider text-slate-400 mb-1">
                  NASA GIBS Layer
                </label>
                <select
                  value={selectedLayerId}
                  onChange={(e) => setSelectedLayerId(e.target.value)}
                  className="w-full bg-navy-950 border border-slate-700 rounded px-2 py-1 text-[11px] text-slate-100 outline-none focus:border-cyan-500"
                  aria-label="Select NASA GIBS satellite layer"
                >
                  {GIBS_LAYERS.map((layer) => (
                    <option key={layer.id} value={layer.id}>
                      {layer.label}
                    </option>
                  ))}
                </select>
              </div>

              <div className="grid grid-cols-2 gap-2">
                <div>
                  <label className="block text-[10px] uppercase tracking-wider text-slate-400 mb-1">
                    UTC Date
                  </label>
                  <input
                    type="date"
                    value={selectedDate}
                    min={activeGibsLayer?.startDate || '2000-02-24'}
                    max={todayUtc}
                    onChange={(e) => {
                      setHasCustomDate(true);
                      setSelectedDate(e.target.value);
                    }}
                    disabled={isLive}
                    className="w-full bg-navy-950 border border-slate-700 rounded px-2 py-1 text-[11px] font-mono text-slate-100 outline-none focus:border-cyan-500 disabled:opacity-40"
                    aria-label="Select satellite imagery UTC date"
                  />
                </div>

                <div>
                  <label className="block text-[10px] uppercase tracking-wider text-slate-400 mb-1">
                    Opacity ({Math.round(opacity * 100)}%)
                  </label>
                  <input
                    type="range"
                    min={10}
                    max={100}
                    step={5}
                    value={Math.round(opacity * 100)}
                    onChange={(e) => setOpacity(Number(e.target.value) / 100)}
                    className="w-full accent-cyan-400 cursor-pointer mt-1"
                    aria-label="Satellite overlay opacity"
                  />
                </div>
              </div>

              {satelliteEnabled && tileLoading && gibsValidation.valid && (
                <div className="flex items-center gap-1.5 text-[11px] text-cyan-300 bg-cyan-950/50 border border-cyan-800/50 rounded px-2 py-1">
                  <Loader2 className="h-3 w-3 animate-spin" />
                  <span>Loading NASA GIBS tiles...</span>
                </div>
              )}

              {satelliteEnabled && activeGibsLayer?.live && (
                <div className="text-[11px] text-cyan-200 bg-cyan-950/50 border border-cyan-800/50 rounded px-2 py-1.5 space-y-1">
                  {activeGibsLayer.live.map((s) => (
                    <div key={s.id} className="flex justify-between gap-2">
                      <span className={s.id === liveSatellite?.id ? 'font-semibold' : 'text-slate-400'}>{s.name}</span>
                      <span className="font-mono">
                        {liveTimes[s.id]
                          ? `${liveTimes[s.id].slice(11, 16)} UTC (${Math.max(0, Math.round((Date.now() - new Date(liveTimes[s.id]).getTime()) / 60000))} min ago)`
                          : '…'}
                      </span>
                    </div>
                  ))}
                  {stormLon != null && !liveSatellite && (
                    <p className="text-amber-300">These satellites do not cover this storm's area.</p>
                  )}
                  <button
                    type="button"
                    onClick={() => {
                      setSelectedLayerId(WORLD_LAYER_ID);
                      setHasCustomDate(true);
                      setSelectedDate(todayUtc);
                    }}
                    className="px-2 py-1 rounded border border-cyan-800/50 hover:bg-cyan-900/60"
                  >
                    Show the worldwide picture
                  </button>
                  {selectedCyclone?.current && !stormIsCurrent && (
                    <p className="text-amber-300">
                      This shows the clouds now. The storm's last position is from{' '}
                      {selectedCyclone.current.timestamp.slice(0, 10)}.
                    </p>
                  )}
                </div>
              )}

              {satelliteEnabled && !gibsValidation.valid && (
                <div className="flex items-start gap-1.5 text-[11px] text-amber-300 bg-amber-950/60 border border-amber-700/60 rounded px-2 py-1.5">
                  <AlertTriangle className="h-3.5 w-3.5 shrink-0 mt-0.5" />
                  <span>{gibsValidation.error}</span>
                </div>
              )}

              {satelliteEnabled && activeGibsLayer && !activeGibsLayer.live && !dayIsMissing && (
                <p className="text-[11px] text-slate-400">
                  {activeGibsLayer.worldMap
                    ? selectedDate < todayUtc
                      ? 'All weather satellites joined together, at 12:00 UTC.'
                      : 'All weather satellites joined together. Newest picture, updated every 3 hours.'
                    : selectedDate === todayUtc && activeGibsLayer.fillFrom
                    ? "Today's image is still being taken, so parts of the map are empty. Choose yesterday for a full one."
                    : activeGibsLayer.note ?? 'Gaps are filled from other satellites. The far north is dark in winter.'}
                </p>
              )}

              {satelliteEnabled && activeGibsLayer && dayIsMissing && (
                <div className="text-[11px] text-amber-300 bg-amber-950/60 border border-amber-700/60 rounded px-2 py-1.5 space-y-1.5">
                  <p>
                    This satellite has no image for {selectedDate}.{' '}
                    {checkedDay?.nearest
                      ? `Its newest one before that is from ${checkedDay.nearest}.`
                      : 'It has none in the year before that either.'}
                  </p>
                  <div className="flex flex-wrap gap-1.5">
                    {canUseUsualLayer && (
                      <button
                        type="button"
                        onClick={() => setSelectedLayerId(usualLayer.id)}
                        className="px-2 py-1 rounded border border-amber-700/60 text-amber-200 hover:bg-amber-900/60"
                      >
                        Use NOAA-20 for this day
                      </button>
                    )}
                    {checkedDay?.nearest && (
                      <button
                        type="button"
                        onClick={() => {
                          setHasCustomDate(true);
                          setSelectedDate(checkedDay.nearest!);
                        }}
                        className="px-2 py-1 rounded border border-amber-700/60 text-amber-200 hover:bg-amber-900/60"
                      >
                        Show {checkedDay.nearest}
                      </button>
                    )}
                  </div>
                </div>
              )}

              {satelliteEnabled && gibsValidation.valid && tileError && (
                <div className="flex items-start gap-1.5 text-[11px] text-rose-300 bg-rose-950/60 border border-rose-700/60 rounded px-2 py-1.5">
                  <AlertTriangle className="h-3.5 w-3.5 shrink-0 mt-0.5" />
                  <span>{tileError}</span>
                </div>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Map Legend Overlay */}
      <div className="absolute bottom-8 left-3 sm:bottom-auto sm:left-auto sm:top-3 sm:right-3 z-[400] bg-navy-900/90 backdrop-blur-md border border-slate-800 p-2.5 rounded-lg shadow-lg text-[11px] text-slate-300">
        {/* On a phone the legend would cover the map, so it opens on a tap */}
        <button
          type="button"
          onClick={() => setLegendOpen((open) => !open)}
          aria-expanded={legendOpen}
          className="sm:hidden font-semibold text-slate-200 uppercase tracking-wider flex items-center gap-1.5"
        >
          <span className="h-2 w-2 rounded-full bg-cyan-400"></span>
          <span>{legendOpen ? 'Hide legend' : 'Legend'}</span>
        </button>
        <div className="hidden sm:flex font-semibold text-slate-200 uppercase tracking-wider mb-1.5 items-center gap-1.5">
          <span className="h-2 w-2 rounded-full bg-cyan-400"></span>
          <span>Track Classification</span>
        </div>
        <div className={`space-y-1 mt-1.5 sm:mt-0 sm:block ${legendOpen ? '' : 'hidden'}`}>
          <div className="flex items-center gap-2">
            <span className="w-3 h-0.5 bg-amber-400"></span>
            <span>Observed Track</span>
          </div>
          <div className="flex items-center gap-2">
            <span className="w-3 h-0.5 border-t border-dashed border-cyan-400"></span>
            <span>AI Forecast Track</span>
          </div>
          <div className="flex items-center gap-2">
            <span className="w-2.5 h-2.5 rounded-full bg-purple-400"></span>
            <span>Super Cyclonic ({windValue(120)}+ {windLabel()})</span>
          </div>
          <div className="flex items-center gap-2">
            <span className="w-2.5 h-2.5 rounded-full bg-rose-400"></span>
            <span>Extremely Severe ({windRange(90, 120)})</span>
          </div>
          <div className="flex items-center gap-2">
            <span className="w-2.5 h-2.5 rounded-full bg-orange-400"></span>
            <span>Very Severe ({windRange(64, 90)})</span>
          </div>
          <div className="flex items-center gap-2">
            <span className="w-2.5 h-2.5 rounded-full bg-amber-400"></span>
            <span>Severe Cyclonic ({windRange(48, 64)})</span>
          </div>
          <div className="flex items-center gap-2">
            <span className="w-2.5 h-2.5 rounded-full bg-emerald-400"></span>
            <span>Cyclonic Storm ({windRange(34, 48)})</span>
          </div>
        </div>
      </div>

      <MapContainer
        center={defaultCenter}
        zoom={selectedCyclone ? 5 : 4}
        scrollWheelZoom={true}
        zoomSnap={touchScreen ? 0 : 1} // a pinch stops where the fingers stop
        maxBoundsViscosity={1}
        className="w-full h-full"
      >
        <LimitZoomOut />
        <RecenterMap center={defaultCenter} zoom={selectedCyclone ? 5 : 4} />
        <TileLayer url={tileUrl} attribution={tileAttribution} maxZoom={18} zIndex={1} className="basemap" />
        {satelliteEnabled &&
          activeGibsLayer?.live?.map(
            (s) =>
              liveTimes[s.id] && (
                <TileLayer
                  key={s.id}
                  url={buildLiveTileUrl(activeGibsLayer, s.id, liveTimes[s.id])}
                  attribution={activeGibsLayer.attribution}
                  opacity={opacity}
                  maxNativeZoom={activeGibsLayer.maxNativeZoom}
                  maxZoom={18}
                  zIndex={200}
                />
              )
          )}
        {satelliteEnabled && activeGibsLayer?.worldMap && (
          <WMSTileLayer
            key={`world-${selectedDate}`}
            url={WORLD_WMS_URL}
            params={worldParams}
            attribution={activeGibsLayer.attribution}
            opacity={opacity}
            maxNativeZoom={activeGibsLayer.maxNativeZoom}
            maxZoom={18}
            zIndex={200}
            eventHandlers={{ loading: tilesLoading, load: tilesLoaded, tileerror: tilesFailed }}
          />
        )}
        {satelliteEnabled && activeGibsLayer && gibsTileUrl && (
          <FilledTileLayer
            url={gibsTileUrl}
            fillUrls={(activeGibsLayer.fillFrom ?? []).map((id) => buildGibsTileUrl(activeGibsLayer, selectedDate, id))}
            attribution={activeGibsLayer.attribution}
            opacity={opacity}
            maxNativeZoom={activeGibsLayer.maxNativeZoom}
            onLoading={tilesLoading}
            onLoad={tilesLoaded}
            onError={tilesFailed}
          />
        )}

        {/* Historical Observed Line */}
        {showHistoricalTrack && historicalCoords.length > 1 && (
          <Polyline
            positions={historicalCoords}
            pathOptions={{ color: theme.observed, weight: 2.5, opacity: 0.8 }}
          />
        )}

        {/* Historical Observed Markers */}
        {showHistoricalTrack &&
          selectedCyclone?.history.map((pt) => (
            <CircleMarker
              key={pt.id}
              center={[pt.lat, trackLon(pt.lon)]}
              radius={4}
              pathOptions={{
                color: theme.observed,
                fillColor: theme.sheet,
                fillOpacity: 1,
                weight: 2,
              }}
            >
              <Popup>
                <div className="p-2 text-xs">
                  <p className="font-semibold text-amber-400">Observed History Point</p>
                  <p className="text-slate-300">{formatCoordinates(pt.lat, pt.lon)}</p>
                  <p className="text-slate-400">Wind: {formatWindSpeed(pt.windSpeedKnots)}</p>
                  <p className="text-slate-500 text-[10px]">{pt.timestamp}</p>
                </div>
              </Popup>
            </CircleMarker>
          ))}

        {/* Forecast Trajectory Line (Cyan Dashed) */}
        {forecastCoords.length > 1 && (
          <Polyline
            positions={forecastCoords}
            pathOptions={{
              color: theme.forecast,
              weight: 3,
              dashArray: '6, 8',
              opacity: 0.9,
            }}
          />
        )}

        {/* Forecast Uncertainty Circles (Cone of Uncertainty) */}
        {showForecastCone &&
          forecastPoints.filter((fp) => fp.uncertaintyRadiusKm !== undefined).map((fp) => (
            <Circle
              key={`cone-${fp.id}`}
              center={[fp.lat, trackLon(fp.lon)]}
              radius={(fp.uncertaintyRadiusKm ?? 0) * 1000}
              pathOptions={{
                color: theme.forecast,
                fillColor: theme.forecast,
                fillOpacity: 0.08,
                weight: 1,
                dashArray: '4, 4',
              }}
            />
          ))}

        {/* Forecast Trajectory Waypoints */}
        {forecastPoints.map((fp) => (
          <CircleMarker
            key={fp.id}
            center={[fp.lat, trackLon(fp.lon)]}
            radius={5}
            pathOptions={{
              color: theme.forecast,
              fillColor: theme.sheet,
              fillOpacity: 1,
              weight: 2,
            }}
          >
            <Popup>
              <div className="p-2.5 text-xs bg-navy-900 text-slate-100 min-w-[170px]">
                <div className="flex items-center justify-between border-b border-slate-700/60 pb-1 mb-1.5">
                  <span className="font-bold text-cyan-400 font-mono">+{fp.leadTimeHours}h Forecast</span>
                  <span className="text-[10px] text-slate-400">AI Forecast</span>
                </div>
                <div className="space-y-1">
                  <div className="flex justify-between">
                    <span className="text-slate-400">Intensity:</span>
                    <span className="font-semibold text-slate-200">{fp.intensityCategory}</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-slate-400">Est. Wind:</span>
                    <span className="font-mono text-cyan-300 font-bold">{formatWindSpeed(fp.windSpeedKnots)}</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-slate-400">Pressure:</span>
                    <span className="font-mono text-slate-300">{formatPressure(fp.centralPressureHpa)}</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-slate-400">{fp.isRange ? '70% range:' : 'Average error:'}</span>
                    <span className="font-mono text-slate-400">{formatTrackError(fp.uncertaintyRadiusKm)}</span>
                  </div>
                  <p className="text-[10px] text-slate-500 pt-1 border-t border-slate-800">
                    Valid: {new Date(fp.validTime).toLocaleString('en-US', { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit', timeZone: 'UTC' })} UTC
                  </p>
                </div>
              </div>
            </Popup>
          </CircleMarker>
        ))}

        {/* Active Cyclone Center Markers */}
        {cyclones
          .map((cyclone) => {
          const isSelected = selectedCyclone?.id === cyclone.id;
          const current = cyclone.current;
          if (!current) return null;
          const badgeStyle = getCategoryBadgeStyle(current.category);

          return (
            <Marker
              key={cyclone.id}
              position={[current.lat, trackLon(current.lon)]}
              icon={createStormIcon(current.category, isSelected)}
              eventHandlers={{
                click: () => onSelectCyclone && onSelectCyclone(cyclone),
              }}
            >
              <Popup>
                <div className="p-3 bg-navy-900 text-slate-100 min-w-[210px]">
                  <div className="flex items-center justify-between border-b border-slate-700/70 pb-1.5 mb-2">
                    <div>
                      <h4 className="font-bold text-sm tracking-wide text-slate-100">{cyclone.name}</h4>
                      <p className="text-[10px] font-mono text-slate-400">{cyclone.code}</p>
                    </div>
                    <span className={`text-[10px] px-2 py-0.5 rounded border font-semibold ${badgeStyle.bg} ${badgeStyle.text} ${badgeStyle.border}`}>
                      {current.category}
                    </span>
                  </div>

                  <div className="space-y-1.5 text-xs">
                    <div className="flex justify-between">
                      <span className="text-slate-400">Position:</span>
                      <span className="font-mono text-slate-200">{formatCoordinates(current.lat, current.lon)}</span>
                    </div>
                    <div className="flex justify-between">
                      <span className="text-slate-400">Sustained Wind:</span>
                      <span className="font-mono font-bold text-cyan-300">
                        {formatWindSpeed(current.windSpeedKnots)}
                      </span>
                    </div>
                    <div className="flex justify-between">
                      <span className="text-slate-400">Central Pressure:</span>
                      <span className="font-mono text-slate-200">{formatPressure(current.centralPressureHpa)}</span>
                    </div>
                    <div className="flex justify-between">
                      <span className="text-slate-400">Movement:</span>
                      <span className="font-mono text-slate-300">
                        {current.movementDirection} @ {current.movementSpeedKmh} km/h
                      </span>
                    </div>
                  </div>

                  <div className="mt-3 pt-2 border-t border-slate-800 flex justify-between items-center">
                    <button
                      onClick={() => onSelectCyclone && onSelectCyclone(cyclone)}
                      className="w-full text-center text-xs py-1.5 px-3 rounded bg-cyan-500/20 hover:bg-cyan-500/30 text-cyan-300 font-medium transition-colors"
                    >
                      Focus Cyclone Track
                    </button>
                  </div>
                </div>
              </Popup>
            </Marker>
          );
        })}
      </MapContainer>
    </div>
  );
};
