import React, { useState, useEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import { 
  Menu, 
  Radio, 
  Bell, 
  RefreshCw,
  LogIn
} from 'lucide-react';
import { Cyclone } from '../../types/cyclone';
import { PredictionUpdateDelta } from '../../types/prediction';
import { AuthUser } from '../../services/authService';
import { apiConfig } from '../../services/api';
import { formatWindSpeed } from '../../utils/formatters';

interface TopNavProps {
  onOpenMobileSidebar: () => void;
  cyclones: Cyclone[];
  selectedCyclone: Cyclone | null;
  onSelectCyclone: (c: Cyclone) => void;
  onRefresh?: () => void;
  isRefreshing?: boolean;
  connected: boolean;
  updates: PredictionUpdateDelta[];
  user: AuthUser | null;
}

export const TopNav: React.FC<TopNavProps> = ({
  onOpenMobileSidebar,
  cyclones,
  selectedCyclone,
  onSelectCyclone,
  onRefresh,
  isRefreshing,
  connected,
  updates,
  user,
}) => {
  // A refresh often takes a moment only and changes nothing, so say when it is done.
  const [refreshDone, setRefreshDone] = useState(false);
  const wasRefreshing = useRef(false);
  useEffect(() => {
    const finished = wasRefreshing.current && !isRefreshing;
    wasRefreshing.current = Boolean(isRefreshing);
    if (!finished) return;
    setRefreshDone(true);
    const timer = setTimeout(() => setRefreshDone(false), 2500);
    return () => clearTimeout(timer);
  }, [isRefreshing]);

  const [currentUtcTime, setCurrentUtcTime] = useState<string>('');

  useEffect(() => {
    const updateTime = () => {
      const now = new Date();
      setCurrentUtcTime(
        now.toUTCString().replace('GMT', 'UTC')
      );
    };
    updateTime();
    const timer = setInterval(updateTime, 1000);
    return () => clearInterval(timer);
  }, []);

  return (
    <header className="h-16 bg-navy-900 border-b border-slate-800/80 sticky top-0 z-30 px-4 lg:px-6 flex items-center justify-between gap-4">
      {/* Left: Mobile hamburger & Active Cyclone Quick Switcher */}
      <div className="flex items-center gap-3">
        <button
          onClick={onOpenMobileSidebar}
          className="lg:hidden p-2 text-slate-400 hover:text-slate-100 rounded-lg hover:bg-slate-800/60"
          aria-label="Open navigation menu"
        >
          <Menu className="h-5 w-5" />
        </button>

        {/* Cyclone Selection Dropdown */}
        <div className="relative">
          <div className="flex items-center gap-2 bg-navy-950/70 border border-slate-700/60 rounded-lg px-3 py-1.5 hover:border-slate-600 transition-colors">
            <span className="text-[11px] uppercase tracking-wider text-slate-400 font-semibold hidden sm:inline">
              Target Cyclone:
            </span>
            <select
              value={selectedCyclone?.id || ''}
              onChange={(e) => {
                const found = cyclones.find((c) => c.id === e.target.value);
                if (found) onSelectCyclone(found);
              }}
              className="bg-transparent text-sm font-semibold text-cyan-300 outline-none cursor-pointer pr-1"
              aria-label="Select target cyclone"
            >
              {cyclones.map((c) => {
                const windLabel =
                  c.current?.windSpeedKnots != null
                    ? formatWindSpeed(c.current.windSpeedKnots)
                    : 'Wind data unavailable';
                return (
                  <option key={c.id} value={c.id} className="bg-navy-900 text-slate-100">
                    {c.name} ({c.code || c.id}) — {windLabel}
                  </option>
                );
              })}
            </select>
          </div>
        </div>
      </div>

      {/* Middle: Current Live UTC Date & Time */}
      <div className="hidden md:flex items-center gap-2 text-xs text-slate-400 font-mono bg-navy-950/50 px-3 py-1.5 rounded-lg border border-slate-800">
        <span className="h-2 w-2 rounded-full bg-cyan-400 animate-pulse"></span>
        <span className="text-slate-200">{currentUtcTime}</span>
      </div>

      {/* Right controls: Data status indicator, Refresh, Notifications, Profile */}
      <div className="flex items-center gap-3">
        {/* Data status: text only, it is not a button */}
        <div
          className="flex items-center gap-1.5 text-xs text-slate-300 cursor-default"
          title={
            apiConfig.useMock
              ? 'Showing the built-in demonstration data'
              : connected
              ? 'The last request to the VortiCast server worked'
              : 'The last request to the VortiCast server failed'
          }
        >
          <Radio className={`h-3 w-3 ${connected ? 'text-emerald-400' : 'text-rose-400'}`} />
          <span className="hidden sm:inline font-mono text-[11px]" role="status">
            {apiConfig.useMock ? 'Demo data' : !connected ? 'Offline' : refreshDone ? 'Updated just now' : 'Connected'}
          </span>
        </div>

        {/* Refresh button */}
        {onRefresh && (
          <button
            onClick={onRefresh}
            disabled={isRefreshing}
            className="p-2 text-slate-400 hover:text-cyan-300 hover:bg-slate-800/60 rounded-lg transition-colors"
            title="Refresh cyclone feeds"
            aria-label="Refresh cyclone data"
          >
            <RefreshCw className={`h-4 w-4 ${isRefreshing ? 'animate-spin text-cyan-400' : ''}`} />
          </button>
        )}

        {/* Forecast changes of the selected storm */}
        <Link
          to="/updates"
          className="p-2 text-slate-400 hover:text-slate-200 hover:bg-slate-800/60 rounded-lg relative"
          title={
            updates.length > 0
              ? `${updates.length} forecast change${updates.length === 1 ? '' : 's'} for ${selectedCyclone?.name ?? 'this storm'}`
              : 'No forecast changes for this storm'
          }
          aria-label="Forecast changes"
        >
          <Bell className="h-4 w-4" />
          {updates.length > 0 && <span className="absolute top-1.5 right-1.5 h-2 w-2 rounded-full bg-rose-500"></span>}
        </Link>

        {/* Account */}
        <Link
          to={user?.role === 'ADMIN' ? '/admin' : '/login'}
          className="flex items-center gap-2 pl-3 border-l border-slate-800 text-xs text-slate-300 hover:text-cyan-300"
          title={user ? `Signed in as ${user.display_name || user.username}` : 'Administrator sign in'}
        >
          {user ? (
            <>
              <span className="h-8 w-8 rounded-full bg-gradient-to-tr from-cyan-600 to-blue-600 flex items-center justify-center text-white font-semibold">
                {(user.display_name || user.username).slice(0, 2).toUpperCase()}
              </span>
              <span className="hidden xl:block font-medium">{user.display_name || user.username}</span>
            </>
          ) : (
            <>
              <LogIn className="h-4 w-4" />
              <span className="hidden sm:inline font-medium">Admin sign in</span>
            </>
          )}
        </Link>
      </div>
    </header>
  );
};
