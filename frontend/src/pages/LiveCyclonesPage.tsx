import React, { useState, useEffect, useMemo } from 'react';
import { HistoricalCycloneArchiveRecord } from '../mocks/mockData';
import { cycloneService } from '../services/cycloneService';
import { Card } from '../components/ui/Card';
import { Badge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import { 
  Search, 
  Filter, 
  ArrowUpDown, 
  Wind, 
  ExternalLink
} from 'lucide-react';
import { formatIsoDate, formatWindSpeed, formatPressure, getCategoryBadgeStyle } from '../utils/formatters';
import { BASINS } from '../utils/basins';
import { useNavigate } from 'react-router-dom';

type SortField = 'name' | 'wind' | 'pressure' | 'lastSeen';

interface LiveCyclonesPageProps {
  onOpenStorm: (id: string) => Promise<void>;
  windUnit: 'kt' | 'kmh' | 'mph';
}

export const LiveCyclonesPage: React.FC<LiveCyclonesPageProps> = ({
  onOpenStorm,
  windUnit,
}) => {
  const navigate = useNavigate();
  const [storms, setStorms] = useState<HistoricalCycloneArchiveRecord[]>([]);
  const [status, setStatus] = useState<'loading' | 'ready' | 'failed'>('loading');
  const [openingId, setOpeningId] = useState<string | null>(null);
  const [openError, setOpenError] = useState<string | null>(null);
  const [searchTerm, setSearchTerm] = useState('');
  const [selectedBasin, setSelectedBasin] = useState('ALL');
  const [sortField, setSortField] = useState<SortField>('lastSeen');
  const [sortOrder, setSortOrder] = useState<'asc' | 'desc'>('desc');

  useEffect(() => {
    let current = true;
    cycloneService
      .getHistoricalArchive()
      .then((all) => {
        if (!current) return;
        setStorms(all);
        setStatus('ready');
      })
      .catch(() => current && setStatus('failed'));
    return () => {
      current = false;
    };
  }, []);

  const openStorm = async (storm: HistoricalCycloneArchiveRecord) => {
    if (openingId) return;
    setOpeningId(storm.id);
    setOpenError(null);
    try {
      await onOpenStorm(storm.id);
      navigate('/');
    } catch {
      setOpenError(`${storm.name} could not be opened. Try again.`);
      setOpeningId(null);
    }
  };

  const filteredCyclones = useMemo(() => {
    const wanted = searchTerm.trim().toLowerCase();
    const direction = sortOrder === 'desc' ? -1 : 1;
    const value = (s: HistoricalCycloneArchiveRecord) =>
      ({ name: s.name, wind: s.maxWindKnots, pressure: s.minPressureHpa, lastSeen: s.lastSeen })[sortField] ?? null;
    return storms
      .filter(
        (s) =>
          (selectedBasin === 'ALL' || s.basin === selectedBasin) &&
          [s.name, s.code, s.basin, BASINS[s.basin], s.year].some((v) => String(v ?? '').toLowerCase().includes(wanted))
      )
      .sort((a, b) => {
        const x = value(a);
        const y = value(b);
        // Storms without a value go last in both directions.
        if (x === null || y === null) return Number(x === null) - Number(y === null);
        return direction * (typeof x === 'number' && typeof y === 'number' ? x - y : String(x).localeCompare(String(y)));
      });
  }, [storms, searchTerm, selectedBasin, sortField, sortOrder]);

  const basins = ['ALL', ...Object.keys(BASINS).filter((code) => storms.some((s) => s.basin === code))];

  const toggleSort = (field: SortField) => {
    if (sortField === field) {
      setSortOrder(sortOrder === 'asc' ? 'desc' : 'asc');
    } else {
      setSortField(field);
      setSortOrder('desc');
    }
  };

  return (
    <div className="space-y-6">
      {/* Page Title & Controls */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-100 tracking-tight flex items-center gap-2">
            <Wind className="h-5 w-5 text-cyan-400" />
            <span>Cyclones</span>
          </h1>
          <p className="text-xs text-slate-400 mt-1">
            Every storm in the database, newest first. Open one to see its track on the map. Most are no longer active.
          </p>
        </div>

        <div className="flex items-center gap-3">
          <Badge variant="cyan" size="md">
            {filteredCyclones.length} Storms
          </Badge>
        </div>
      </div>

      {/* Filter Toolbar */}
      <Card className="p-4">
        <div className="flex flex-col md:flex-row gap-4 justify-between items-center">
          {/* Search Input */}
          <div className="relative w-full md:w-80">
            <Search className="h-4 w-4 absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              placeholder="Search by storm name, year, basin, code..."
              value={searchTerm}
              onChange={(e) => setSearchTerm(e.target.value)}
              className="w-full bg-navy-950 border border-slate-700/80 rounded-lg pl-9 pr-4 py-2 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-cyan-400"
            />
          </div>

          {/* Basin Filter */}
          <div className="flex items-center gap-2 w-full md:w-auto">
            <Filter className="h-4 w-4 text-slate-400 flex-shrink-0" />
            <select
              value={selectedBasin}
              onChange={(e) => setSelectedBasin(e.target.value)}
              className="bg-navy-950 border border-slate-700/80 rounded-lg px-3 py-2 text-xs text-slate-200 focus:outline-none focus:border-cyan-400"
            >
              {basins.map((basin) => (
                <option key={basin} value={basin}>
                  {basin === 'ALL' ? 'All Ocean Basins' : BASINS[basin]}
                </option>
              ))}
            </select>
          </div>
        </div>
      </Card>

      {openError && (
        <Card className="p-3 text-xs text-red-300 border-red-500/40">{openError}</Card>
      )}

      {/* Cyclones Table */}
      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="bg-navy-950/90 text-slate-400 uppercase tracking-wider text-[11px] border-b border-slate-800">
              <tr>
                <th className="py-3 px-4 cursor-pointer hover:text-slate-200" onClick={() => toggleSort('name')}>
                  <div className="flex items-center gap-1.5">
                    <span>Storm System</span>
                    <ArrowUpDown className="h-3 w-3" />
                  </div>
                </th>
                <th className="py-3 px-4">Basin</th>
                <th className="py-3 px-4">Peak Class</th>
                <th className="py-3 px-4 cursor-pointer hover:text-slate-200" onClick={() => toggleSort('wind')}>
                  <div className="flex items-center gap-1.5">
                    <span>Peak Wind</span>
                    <ArrowUpDown className="h-3 w-3" />
                  </div>
                </th>
                <th className="py-3 px-4 cursor-pointer hover:text-slate-200" onClick={() => toggleSort('pressure')}>
                  <div className="flex items-center gap-1.5">
                    <span>Lowest Pressure</span>
                    <ArrowUpDown className="h-3 w-3" />
                  </div>
                </th>
                <th className="py-3 px-4 cursor-pointer hover:text-slate-200" onClick={() => toggleSort('lastSeen')}>
                  <div className="flex items-center gap-1.5">
                    <span>Last Position</span>
                    <ArrowUpDown className="h-3 w-3" />
                  </div>
                </th>
                <th className="py-3 px-4 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800 font-mono">
              {filteredCyclones.length === 0 ? (
                <tr>
                  <td colSpan={7} className="py-8 text-center text-slate-500 font-sans">
                    {status === 'loading'
                      ? 'Loading storms…'
                      : status === 'failed'
                        ? 'The storms could not be loaded.'
                        : 'No cyclones match your filter criteria.'}
                  </td>
                </tr>
              ) : (
                filteredCyclones.map((cyclone) => {
                  const badge = getCategoryBadgeStyle(cyclone.peakCategory);

                  return (
                    <tr
                      key={cyclone.id}
                      className="hover:bg-slate-800/40 transition-colors cursor-pointer group"
                      onClick={() => {
                        void openStorm(cyclone);
                      }}
                    >
                      <td className="py-3.5 px-4 font-sans">
                        <div className="font-bold text-slate-100 group-hover:text-cyan-300 transition-colors">
                          {cyclone.name}
                        </div>
                        <div className="text-[10px] text-slate-500 font-mono">{cyclone.code}</div>
                      </td>
                      <td className="py-3.5 px-4 font-sans text-slate-300">
                        {BASINS[cyclone.basin] ?? cyclone.basin}
                      </td>
                      <td className="py-3.5 px-4">
                        <span className={`px-2 py-0.5 rounded text-[10px] font-sans font-semibold border ${badge.bg} ${badge.text} ${badge.border}`}>
                          {cyclone.peakCategory}
                        </span>
                      </td>
                      <td className="py-3.5 px-4 text-cyan-300 font-bold">
                        {formatWindSpeed(cyclone.maxWindKnots, windUnit)}
                      </td>
                      <td className="py-3.5 px-4 text-slate-300">
                        {formatPressure(cyclone.minPressureHpa)}
                      </td>
                      <td className="py-3.5 px-4 text-slate-300">
                        {cyclone.lastSeen ? `${cyclone.lastSeen.slice(0, 4)} ${formatIsoDate(cyclone.lastSeen)}` : 'N/A'}
                      </td>
                      <td className="py-3.5 px-4 text-right font-sans">
                        <Button
                          variant="outline"
                          size="sm"
                          icon={<ExternalLink className="h-3 w-3" />}
                          onClick={(e) => {
                            e.stopPropagation();
                            void openStorm(cyclone);
                          }}
                        >
                          {openingId === cyclone.id ? 'Opening…' : 'View Track'}
                        </Button>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </Card>
    </div>
  );
};
