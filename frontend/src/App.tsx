import React, { useState, useEffect, useMemo, useRef } from 'react';
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import { Layout } from './components/layout/Layout';
import { DashboardPage } from './pages/DashboardPage';
import { LiveCyclonesPage } from './pages/LiveCyclonesPage';
import { TrackPredictionPage } from './pages/TrackPredictionPage';
import { CycloneAnalysisPage } from './pages/CycloneAnalysisPage';
import { EnvironmentalAnalyticsPage } from './pages/EnvironmentalAnalyticsPage';
import { HistoricalDataPage } from './pages/HistoricalDataPage';
import { ModelPerformancePage } from './pages/ModelPerformancePage';
import { PredictionUpdatesPage } from './pages/PredictionUpdatesPage';
import { SettingsPage } from './pages/SettingsPage';
import { LoginPage } from './pages/LoginPage';
import { AdminDashboardPage } from './pages/AdminDashboardPage';
import { authService, AuthUser } from './services/authService';
import { Cyclone, CycloneSummaryStats } from './types/cyclone';
import { PredictionRun, PredictionUpdateDelta } from './types/prediction';
import { cycloneService } from './services/cycloneService';
import { predictionService } from './services/predictionService';
import { AlertCircle, RefreshCw } from 'lucide-react';
import { Button } from './components/ui/Button';
import { Units, getUnits, saveUnits } from './utils/units';
import { StormListContext } from './components/ui/StormPicker';
import { HistoricalCycloneArchiveRecord } from './mocks/mockData';
import { ErrorBoundary } from './components/ui/ErrorBoundary';

export const App: React.FC = () => {
  const [recentCyclones, setRecentCyclones] = useState<Cyclone[]>([]);
  const [selectedCyclone, setSelectedCyclone] = useState<Cyclone | null>(null);
  // The menus and the map show the recent storms, plus an older one while it is selected.
  const cyclones = useMemo(
    () =>
      selectedCyclone && !recentCyclones.some((c) => c.id === selectedCyclone.id)
        ? [...recentCyclones, selectedCyclone]
        : recentCyclones,
    [recentCyclones, selectedCyclone]
  );
  const [allStorms, setAllStorms] = useState<HistoricalCycloneArchiveRecord[]>([]);
  const selectedId = useRef<string | null>(null);
  const [summaryStats, setSummaryStats] = useState<CycloneSummaryStats | null>(null);
  const [currentPrediction, setCurrentPrediction] = useState<PredictionRun | null>(null);
  const [predictionUpdates, setPredictionUpdates] = useState<PredictionUpdateDelta[]>([]);
  
  const [loading, setLoading] = useState<boolean>(true);
  const [isRefreshing, setIsRefreshing] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  // User preferences
  const [units, setUnits] = useState<Units>(getUnits);
  const changeUnits = (next: Units) => {
    saveUnits(next);
    setUnits(next);
  };
  const [authUser, setAuthUser] = useState<AuthUser | null>(null);

  useEffect(() => {
    if (authService.getToken()) {
      authService.me().then(setAuthUser).catch(() => setAuthUser(null));
    }
  }, []);

  const loadData = async (isManualRefresh = false) => {
    if (isManualRefresh) {
      setIsRefreshing(true);
    } else {
      setLoading(true);
    }
    setError(null);
    // Only the storm pickers need this longer list, so the page does not wait for it.
    cycloneService
      .getHistoricalArchive()
      .then(setAllStorms)
      .catch((err) => console.error('[VortiCast] Could not load the list of storms:', err));

    try {
      const [statsRes, cyclonesRes] = await Promise.all([
        cycloneService.getSummaryStats(),
        cycloneService.getActiveCyclones(),
      ]);

      setSummaryStats(statsRes);
      setRecentCyclones(cyclonesRes);

      // 2. Select initial or preserved cyclone
      const wantedId = selectedId.current;
      let current = cyclonesRes.find((c) => c.id === wantedId) ?? null;
      if (!current && wantedId) {
        // An older storm that was opened from the Cyclones page. It may have been deleted since.
        current = await cycloneService.getCycloneById(wantedId).catch(() => null);
      }
      if (selectedId.current !== wantedId) return; // another storm was picked meanwhile
      current = current ?? cyclonesRes[0] ?? null;
      selectedId.current = current?.id ?? null;
      setSelectedCyclone(current);

      // 3. If a cyclone is selected, load its trajectory prediction and updates
      if (current) {
        const [predRes, updatesRes] = await Promise.all([
          predictionService.getPredictionForCyclone(current.id, current.name),
          predictionService.getRecentPredictionUpdates(current.id, current.name),
        ]);
        if (selectedId.current !== current.id) return;
        setCurrentPrediction(predRes);
        setPredictionUpdates(updatesRes);
      } else {
        setCurrentPrediction(null);
        setPredictionUpdates([]);
      }
    } catch (err: any) {
      console.error('[VortiCast] Error initializing data pipelines:', err);
      setError(err?.message || 'Failed to initialize meteorological telemetry feed.');
    } finally {
      setLoading(false);
      setIsRefreshing(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  // Whenever selected cyclone changes, fetch its corresponding forecast trajectory & updates
  const handleSelectCyclone = async (cyclone: Cyclone) => {
    selectedId.current = cyclone.id;
    setSelectedCyclone(cyclone);
    try {
      const [pred, updates] = await Promise.all([
        predictionService.getPredictionForCyclone(cyclone.id, cyclone.name),
        predictionService.getRecentPredictionUpdates(cyclone.id, cyclone.name),
      ]);
      if (selectedId.current !== cyclone.id) return;
      setCurrentPrediction(pred);
      setPredictionUpdates(updates);
    } catch (err) {
      console.error('[VortiCast] Error fetching prediction for cyclone:', cyclone.id, err);
      if (selectedId.current !== cyclone.id) return;
      setCurrentPrediction(null);
      setPredictionUpdates([]);
    }
  };

  // Loads the full track of any stored storm, then selects it
  const handleOpenStorm = async (id: string) => {
    const cyclone = recentCyclones.find((c) => c.id === id) ?? (await cycloneService.getCycloneById(id));
    if (!cyclone) throw new Error('Storm not found');
    void handleSelectCyclone(cyclone);
  };

  if (error && cyclones.length === 0) {
    return (
      <div className="min-h-screen bg-navy-950 flex items-center justify-center p-4">
        <div className="bg-navy-900 border border-rose-500/30 p-8 rounded-xl max-w-md w-full text-center space-y-4 shadow-panel">
          <div className="h-12 w-12 rounded-full bg-rose-500/10 border border-rose-500/30 mx-auto flex items-center justify-center text-rose-400">
            <AlertCircle className="h-6 w-6" />
          </div>
          <div>
            <h2 className="text-lg font-bold text-slate-100">Telemetry Feed Disconnected</h2>
            <p className="text-xs text-slate-400 mt-1">{error}</p>
          </div>
          <Button
            variant="primary"
            size="md"
            icon={<RefreshCw className="h-4 w-4" />}
            onClick={() => loadData()}
            className="w-full"
          >
            Retry Connection
          </Button>
        </div>
      </div>
    );
  }

  return (
    <ErrorBoundary>
      <StormListContext.Provider value={allStorms}>
      <BrowserRouter>
        <Routes>
        <Route
          element={
            <Layout
              selectedCyclone={selectedCyclone}
              onOpenStorm={handleOpenStorm}
              onRefresh={() => loadData(true)}
              isRefreshing={isRefreshing}
              connected={!error}
              updates={predictionUpdates}
              user={authUser}
            />
          }
        >
          <Route
            path="/"
            element={
              <DashboardPage
                cyclones={cyclones}
                selectedCyclone={selectedCyclone}
                onSelectCyclone={handleSelectCyclone}
                summaryStats={summaryStats}
                currentPrediction={currentPrediction}
                predictionUpdates={predictionUpdates}
                loading={loading}
              />
            }
          />
          <Route
            path="/cyclones"
            element={
              <LiveCyclonesPage
                onOpenStorm={handleOpenStorm}
              />
            }
          />
          <Route
            path="/predictions"
            element={
              <TrackPredictionPage
                cyclones={cyclones}
                selectedCyclone={selectedCyclone}
                onSelectCyclone={handleSelectCyclone}
                onOpenStorm={handleOpenStorm}
                prediction={currentPrediction}
                onPredictionGenerated={() => loadData(true)}
              />
            }
          />
          <Route
            path="/analysis"
            element={
              <CycloneAnalysisPage
                cyclones={cyclones}
                selectedCyclone={selectedCyclone}
                onOpenStorm={handleOpenStorm}
                prediction={currentPrediction}
              />
            }
          />
          <Route
            path="/environmental-analytics"
            element={
              <EnvironmentalAnalyticsPage
                selectedCyclone={selectedCyclone}
                onOpenStorm={handleOpenStorm}
              />
            }
          />
          <Route
            path="/historical"
            element={<HistoricalDataPage />}
          />
          <Route
            path="/performance"
            element={<ModelPerformancePage />}
          />
          <Route
            path="/updates"
            element={<PredictionUpdatesPage updates={predictionUpdates} />}
          />
          <Route
            path="/settings"
            element={
              <SettingsPage
                units={units}
                onChangeUnits={changeUnits}
              />
            }
          />
          <Route
            path="/login"
            element={
              authUser ? (
                <Navigate to={authUser.role === 'ADMIN' ? '/admin' : '/'} replace />
              ) : (
                <LoginPage onAuthenticated={(u) => setAuthUser(u)} />
              )
            }
          />
          <Route
            path="/admin"
            element={
              authUser?.role === 'ADMIN' ? (
                <AdminDashboardPage
                  cyclones={cyclones}
                  onRefresh={() => loadData(true)}
                  onLogout={() => setAuthUser(null)}
                />
              ) : (
                <Navigate to="/login" replace />
              )
            }
          />
          {/* Wildcard catch-all */}
          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
    </BrowserRouter>
    </StormListContext.Provider>
    </ErrorBoundary>
  );
};

export default App;
