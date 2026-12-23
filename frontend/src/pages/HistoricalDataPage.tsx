import React, { useState, useEffect } from 'react';
import { cycloneService } from '../services/cycloneService';
import { HistoricalCycloneArchiveRecord } from '../mocks/mockData';
import { Card } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { 
  History, 
  Search, 
  Download, 
  Filter
} from 'lucide-react';
import { formatWindSpeed, formatPressure, getCategoryBadgeStyle } from '../utils/formatters';

const BASINS: Record<string, string> = {
  NI: 'North Indian Ocean',
  SI: 'South Indian Ocean',
  WP: 'Western North Pacific',
  EP: 'Eastern North Pacific',
  SP: 'South Pacific',
  NA: 'North Atlantic',
  SA: 'South Atlantic',
};

export const HistoricalDataPage: React.FC = () => {
  const [records, setRecords] = useState<HistoricalCycloneArchiveRecord[]>([]);
  const [status, setStatus] = useState<'loading' | 'ready' | 'failed'>('loading');
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedBasin, setSelectedBasin] = useState('ALL');

  useEffect(() => {
    async function loadData() {
      try {
        const data = await cycloneService.getHistoricalArchive();
        setRecords(data);
        setStatus('ready');
      } catch (err) {
        console.error('Failed to load historical data', err);
        setStatus('failed');
      }
    }
    loadData();
  }, []);

  const filteredRecords = records.filter((r) => {
    const matchesSearch = r.name.toLowerCase().includes(searchQuery.toLowerCase()) || String(r.year ?? '').includes(searchQuery);
    const matchesBasin = selectedBasin === 'ALL' || r.basin === selectedBasin;
    return matchesSearch && matchesBasin;
  });

  const exportCsv = () => {
    const headers = ['Name', 'Year', 'Basin', 'PeakCategory', 'MaxWindKnots', 'MinPressureHpa', 'DurationDays'];
    const rows = filteredRecords.map((r) => [
      `"${r.name.replace(/"/g, '""')}"`,
      r.year,
      r.basin,
      `"${r.peakCategory}"`,
      r.maxWindKnots,
      r.minPressureHpa,
      r.durationDays,
    ]);
    const csvContent = 'data:text/csv;charset=utf-8,' + [headers.join(','), ...rows.map((e) => e.join(','))].join('\n');
    const encodedUri = encodeURI(csvContent);
    const link = document.createElement('a');
    link.setAttribute('href', encodedUri);
    link.setAttribute('download', `vorticast_historical_cyclones_${Date.now()}.csv`);
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
  };

  return (
    <div className="space-y-6">
      {/* Title */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-100 tracking-tight flex items-center gap-2">
            <History className="h-5 w-5 text-cyan-400" />
            <span>Historical Cyclone Archive & Best-Track Database</span>
          </h1>
          <p className="text-xs text-slate-400 mt-1">
            Every storm in the database, with the strongest wind and lowest pressure recorded for it. N/A means never recorded.
          </p>
        </div>

        <Button
          variant="secondary"
          size="sm"
          icon={<Download className="h-3.5 w-3.5" />}
          onClick={exportCsv}
        >
          Export CSV ({filteredRecords.length})
        </Button>
      </div>

      {/* Filter toolbar */}
      <Card className="p-4">
        <div className="flex flex-col sm:flex-row gap-4 items-center justify-between">
          <div className="relative w-full sm:w-72">
            <Search className="h-4 w-4 absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              placeholder="Search by storm name or year..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              className="w-full bg-navy-950 border border-slate-700/80 rounded-lg pl-9 pr-4 py-2 text-xs text-slate-100 placeholder-slate-500 focus:outline-none focus:border-cyan-400"
            />
          </div>

          <div className="flex items-center gap-2 w-full sm:w-auto">
            <Filter className="h-4 w-4 text-slate-400" />
            <select
              value={selectedBasin}
              onChange={(e) => setSelectedBasin(e.target.value)}
              className="bg-navy-950 border border-slate-700/80 rounded-lg px-3 py-2 text-xs text-slate-200 focus:outline-none focus:border-cyan-400"
            >
              <option value="ALL">All Basins</option>
              {Object.entries(BASINS)
                .filter(([code]) => records.some((r) => r.basin === code))
                .map(([code, name]) => (
                  <option key={code} value={code}>{name}</option>
                ))}
            </select>
          </div>
        </div>
      </Card>

      {/* Historical Table */}
      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="bg-navy-950/90 text-slate-400 uppercase tracking-wider text-[11px] border-b border-slate-800">
              <tr>
                <th className="py-3 px-4">Storm / Cyclone</th>
                <th className="py-3 px-4">Year</th>
                <th className="py-3 px-4">Basin</th>
                <th className="py-3 px-4">Peak Intensity</th>
                <th className="py-3 px-4">Max Wind</th>
                <th className="py-3 px-4">Min Pressure</th>
                <th className="py-3 px-4 text-right">Duration</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800 font-mono">
              {filteredRecords.length === 0 ? (
                <tr>
                  <td colSpan={7} className="py-8 text-center text-slate-500 font-sans">
                    {status === 'loading'
                      ? 'Loading storms…'
                      : status === 'failed'
                        ? 'The storm records could not be loaded.'
                        : 'No historical records match the filter criteria.'}
                  </td>
                </tr>
              ) : (
                filteredRecords.map((item) => {
                  const badge = getCategoryBadgeStyle(item.peakCategory);

                  return (
                    <tr key={item.id} className="hover:bg-slate-800/40 transition-colors">
                      <td className="py-3.5 px-4 font-sans font-bold text-slate-100">
                        {item.name}
                      </td>
                      <td className="py-3.5 px-4 text-slate-300">
                        {item.year ?? 'N/A'}
                      </td>
                      <td className="py-3.5 px-4 font-sans text-slate-300">
                        {BASINS[item.basin] ?? item.basin}
                      </td>
                      <td className="py-3.5 px-4">
                        <span className={`px-2 py-0.5 rounded text-[10px] font-sans font-semibold border ${badge.bg} ${badge.text} ${badge.border}`}>
                          {item.peakCategory}
                        </span>
                      </td>
                      <td className="py-3.5 px-4 font-bold text-rose-300">
                        {formatWindSpeed(item.maxWindKnots)}
                      </td>
                      <td className="py-3.5 px-4 text-amber-300">
                        {formatPressure(item.minPressureHpa)}
                      </td>
                      <td className="py-3.5 px-4 text-right text-slate-400">
                        {item.durationDays == null ? 'N/A' : `${item.durationDays} days`}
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
