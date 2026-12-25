import React, { useContext, useEffect, useMemo, useState } from 'react';
import { Search, Shield, Plus, Pencil, Trash2, Upload, Cpu, CheckCircle2, AlertCircle, LogOut } from 'lucide-react';
import { Cyclone } from '../types/cyclone';
import { apiConfig } from '../services/api';
import { authService } from '../services/authService';
import { StormListContext, StormPicker, lastDay, searchStorms } from '../components/ui/StormPicker';
import { Card, CardHeader, CardContent } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';

interface AdminDashboardPageProps {
  cyclones: Cyclone[];
  onRefresh: () => Promise<void> | void;
  onLogout: () => void;
}

interface SatelliteImageItem {
  id: number;
  storm_id: number;
  original_filename: string;
  content_type: string;
  file_size_bytes: number;
  uploaded_at_utc: string;
  latest_analysis?: {
    id: number;
    status: string;
    predicted_t_number: string;
    error_message: string;
  } | null;
}

export const AdminDashboardPage: React.FC<AdminDashboardPageProps> = ({ cyclones, onRefresh, onLogout }) => {
  const [externalId, setExternalId] = useState('');
  const [name, setName] = useState('');
  const [basin, setBasin] = useState('EP');
  const [editingId, setEditingId] = useState<string | null>(null);

  const storms = useContext(StormListContext);
  const [recordSearch, setRecordSearch] = useState('');
  const foundStorms = useMemo(() => searchStorms(storms, recordSearch), [storms, recordSearch]);

  const [selectedStormId, setSelectedStormId] = useState<string>(cyclones[0]?.id || '');
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);
  const [isUploading, setIsUploading] = useState(false);
  const [analyzingImageId, setAnalyzingImageId] = useState<number | null>(null);
  const [images, setImages] = useState<SatelliteImageItem[]>([]);
  const [selectedImage, setSelectedImage] = useState<SatelliteImageItem | null>(null);
  const [imageAnalyses, setImageAnalyses] = useState<Array<{
    id: number;
    status: string;
    predicted_t_number: string;
    confidence_score: number | null;
    model_name: string;
    model_version: string;
    error_message: string;
    created_at_utc: string | null;
  }>>([]);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const loadImages = async (stormId: string) => {
    if (!stormId) return;
    try {
      const res = await fetch(`${apiConfig.baseUrl}/storms/${stormId}/satellite-images`);
      if (res.ok) {
        const data = await res.json();
        setImages(data.items || []);
      }
    } catch {
      setImages([]);
    }
  };

  const handleSelectImage = async (img: SatelliteImageItem) => {
    setSelectedImage(img);
    try {
      const res = await fetch(`${apiConfig.baseUrl}/storms/${selectedStormId}/satellite-images/${img.id}/analyses`);
      const data = await res.json();
      setImageAnalyses(data.items || []);
    } catch {
      setImageAnalyses([]);
    }
  };

  useEffect(() => {
    if (selectedStormId) {
      loadImages(selectedStormId);
    }
  }, [selectedStormId]);

  const handleSaveCyclone = async (e: React.FormEvent) => {
    e.preventDefault();
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const url = editingId
        ? `${apiConfig.baseUrl}/admin/cyclones/${editingId}`
        : `${apiConfig.baseUrl}/admin/cyclones`;
      const method = editingId ? 'PUT' : 'POST';
      const res = await fetch(url, {
        method,
        headers: { 'Content-Type': 'application/json', ...authService.authHeaders() },
        body: JSON.stringify({ external_id: externalId, name, basin }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data?.message || 'Failed to save cyclone');
      setStatusMsg(editingId ? 'Cyclone updated.' : 'Cyclone created.');
      setExternalId('');
      setName('');
      setEditingId(null);
      await onRefresh();
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : 'Operation failed');
    }
  };

  const handleDeleteCyclone = async (id: string, title: string) => {
    if (!window.confirm(`Delete ${title}? This also deletes its track, forecasts and photos, and cannot be undone.`)) return;
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const res = await fetch(`${apiConfig.baseUrl}/admin/cyclones/${id}`, {
        method: 'DELETE',
        headers: { ...authService.authHeaders() },
      });
      if (!res.ok) {
        const data = await res.json();
        throw new Error(data?.message || 'Delete failed');
      }
      setStatusMsg('Cyclone deleted.');
      await onRefresh();
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : 'Delete failed');
    }
  };

  const handleUploadImage = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedStormId || !selectedFile || isUploading) return;
    setErrorMsg(null);
    setStatusMsg(null);
    setIsUploading(true);
    try {
      const form = new FormData();
      form.append('file', selectedFile);
      const res = await fetch(`${apiConfig.baseUrl}/admin/storms/${selectedStormId}/satellite-images`, {
        method: 'POST',
        headers: { ...authService.authHeaders() },
        body: form,
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data?.message || 'Upload failed');
      setStatusMsg(`Uploaded ${data.original_filename}`);
      setSelectedFile(null);
      if (previewUrl) {
        URL.revokeObjectURL(previewUrl);
        setPreviewUrl(null);
      }
      await loadImages(selectedStormId);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : 'Upload failed');
    } finally {
      setIsUploading(false);
    }
  };

  const handleAnalyzeImage = async (imageId: number) => {
    setErrorMsg(null);
    setStatusMsg(null);
    setAnalyzingImageId(imageId);
    try {
      const res = await fetch(`${apiConfig.baseUrl}/admin/satellite-images/${imageId}/analyze`, {
        method: 'POST',
        headers: { ...authService.authHeaders() },
      });
      const data = await res.json();
      if (res.status === 409) {
        setStatusMsg('This image already has an analysis. Click its name to see the result.');
        await loadImages(selectedStormId);
        return;
      }
      if (!res.ok) throw new Error(data?.message || 'Analysis trigger failed');
      setStatusMsg(`Analysis ${data.status}${data.error_message ? `: ${data.error_message}` : ''}`);
      await loadImages(selectedStormId);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : 'Analysis failed');
    } finally {
      setAnalyzingImageId(null);
    }
  };

  const handleLogout = async () => {
    setErrorMsg(null);
    try {
      await authService.logout();
      onLogout();
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : 'Logout failed');
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-bold text-slate-100 flex items-center gap-2">
            <Shield className="h-5 w-5 text-cyan-400" />
            <span>Admin Management Console</span>
          </h1>
          <p className="text-xs text-slate-400 mt-1">
            Cyclone CRUD, satellite image ingestion, and ML inference orchestration.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Badge variant="cyan" size="md">ADMIN</Badge>
          <Button type="button" variant="secondary" size="sm" onClick={handleLogout}>
            <LogOut className="h-3.5 w-3.5 mr-1" />
            Logout
          </Button>
        </div>
      </div>

      {statusMsg && (
        <div className="flex items-center gap-2 p-3 rounded-lg bg-emerald-950/50 border border-emerald-800 text-emerald-300 text-xs">
          <CheckCircle2 className="h-4 w-4" />
          <span>{statusMsg}</span>
        </div>
      )}
      {errorMsg && (
        <div className="flex items-center gap-2 p-3 rounded-lg bg-red-950/50 border border-red-800 text-red-300 text-xs">
          <AlertCircle className="h-4 w-4" />
          <span>{errorMsg}</span>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <Card>
          <CardHeader title={editingId ? 'Edit Cyclone' : 'Add Cyclone'} />
          <CardContent>
            <form onSubmit={handleSaveCyclone} className="space-y-3">
              <input
                type="text"
                required={!editingId}
                disabled={Boolean(editingId)}
                value={externalId}
                onChange={(e) => setExternalId(e.target.value)}
                placeholder="External ID (e.g. 2026_TEST_01)"
                className="w-full px-3 py-2 rounded-lg bg-navy-950 border border-slate-700 text-slate-100 text-xs"
              />
              <input
                type="text"
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Cyclone Name"
                className="w-full px-3 py-2 rounded-lg bg-navy-950 border border-slate-700 text-slate-100 text-xs"
              />
              <select
                value={basin}
                onChange={(e) => setBasin(e.target.value)}
                className="w-full px-3 py-2 rounded-lg bg-navy-950 border border-slate-700 text-slate-100 text-xs"
              >
                <option value="EP">EP (Eastern Pacific)</option>
                <option value="NA">NA (North Atlantic)</option>
                <option value="WP">WP (Western Pacific)</option>
                <option value="NI">NI (North Indian)</option>
                <option value="SI">SI (South Indian)</option>
                <option value="SP">SP (South Pacific)</option>
                <option value="SA">SA (South Atlantic)</option>
              </select>
              <div className="flex gap-2">
                <Button type="submit" variant="primary" size="sm">
                  <Plus className="h-3.5 w-3.5 mr-1" />
                  {editingId ? 'Update Cyclone' : 'Create Cyclone'}
                </Button>
                {editingId && (
                  <Button type="button" variant="secondary" size="sm" onClick={() => { setEditingId(null); setExternalId(''); setName(''); }}>
                    Cancel
                  </Button>
                )}
              </div>
            </form>
          </CardContent>
        </Card>

        <Card>
          <CardHeader title="Satellite Image Upload & AI Analysis" />
          <CardContent className="space-y-4">
            <form onSubmit={handleUploadImage} className="space-y-3">
              <StormPicker label="Storm of the image" value={selectedStormId} onPick={setSelectedStormId} />
              <input
                type="file"
                accept="image/png,image/jpeg"
                onChange={(e) => {
                  const file = e.target.files?.[0] || null;
                  if (previewUrl) URL.revokeObjectURL(previewUrl);
                  setSelectedFile(file);
                  setPreviewUrl(file ? URL.createObjectURL(file) : null);
                }}
                className="w-full text-xs text-slate-300"
              />
              {previewUrl && (
                <img
                  src={previewUrl}
                  alt="Selected satellite preview"
                  className="h-24 w-24 object-cover rounded border border-slate-700"
                />
              )}
              <Button type="submit" variant="primary" size="sm" disabled={!selectedFile || !selectedStormId || isUploading}>
                <Upload className="h-3.5 w-3.5 mr-1" />
                {isUploading ? 'Uploading...' : 'Upload Satellite Image'}
              </Button>
            </form>

            <div className="space-y-2 max-h-48 overflow-y-auto">
              {images.map((img) => (
                <div key={img.id} className="flex items-center justify-between p-2 rounded bg-navy-950 border border-slate-800 text-xs">
                  <button type="button" onClick={() => handleSelectImage(img)} className="text-left truncate pr-2 flex-1">
                    <div className="text-slate-200 font-medium truncate">{img.original_filename}</div>
                    <div className="text-slate-500">
                      {new Date(img.uploaded_at_utc).toLocaleString()} · {(img.file_size_bytes / 1024).toFixed(1)} KB
                    </div>
                    <div className="text-slate-400">
                      {img.latest_analysis
                        ? `Analysis: ${img.latest_analysis.status} ${img.latest_analysis.predicted_t_number}`
                        : 'Not analyzed'}
                    </div>
                  </button>
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    disabled={analyzingImageId !== null}
                    onClick={() => handleAnalyzeImage(img.id)}
                  >
                    <Cpu className="h-3 w-3 mr-1" />
                    {analyzingImageId === img.id ? 'Analyzing…' : 'Analyze'}
                  </Button>
                </div>
              ))}
            </div>

            {selectedImage && (
              <div className="p-3 rounded-lg bg-navy-950 border border-slate-700 space-y-2 text-xs">
                <div className="flex items-center justify-between">
                  <span className="font-semibold text-slate-100">{selectedImage.original_filename}</span>
                  <button type="button" onClick={() => setSelectedImage(null)} className="text-slate-400 hover:text-slate-200">
                    Close
                  </button>
                </div>
                <img
                  src={`${apiConfig.baseUrl}/storms/${selectedStormId}/satellite-images/${selectedImage.id}/file`}
                  alt={selectedImage.original_filename}
                  className="max-h-48 rounded border border-slate-800 object-contain"
                />
                <div className="text-slate-400">
                  Format: {selectedImage.content_type} · Size: {(selectedImage.file_size_bytes / 1024).toFixed(1)} KB · Uploaded: {new Date(selectedImage.uploaded_at_utc).toLocaleString()}
                </div>
                <div className="space-y-1">
                  <div className="font-semibold text-slate-200">Analysis History ({imageAnalyses.length})</div>
                  {imageAnalyses.map((a) => (
                    <div key={a.id} className="p-1.5 rounded bg-slate-900/60 border border-slate-800 text-slate-300">
                      <span>{a.status}</span>
                      {a.predicted_t_number ? <span> · {a.predicted_t_number}</span> : null}
                      {a.confidence_score !== null ? <span> · {(a.confidence_score * 100).toFixed(1)}%</span> : null}
                      {a.model_name ? <span> · {a.model_name} {a.model_version}</span> : null}
                      {a.error_message ? <div className="text-rose-400 mt-0.5">{a.error_message}</div> : null}
                    </div>
                  ))}
                </div>
              </div>
            )}
          </CardContent>
        </Card>
      </div>

      <Card>
        <CardHeader title="Existing Cyclone Records" />
        <CardContent>
          <div className="flex items-center gap-3 mb-3">
            <div className="relative flex-1 max-w-sm">
              <Search className="h-3.5 w-3.5 absolute left-2.5 top-1/2 -translate-y-1/2 text-slate-400 pointer-events-none" />
              <input
                type="search"
                aria-label="Search cyclone records"
                value={recordSearch}
                onChange={(e) => setRecordSearch(e.target.value)}
                placeholder="Name, year or ocean…"
                className="w-full pl-8 pr-3 py-2 rounded-lg bg-navy-950 border border-slate-700 text-slate-100 text-xs focus:outline-none focus:border-cyan-400"
              />
            </div>
            <span className="text-xs text-slate-400" role="status">
              {foundStorms.length} storm{foundStorms.length === 1 ? '' : 's'}
            </span>
          </div>
          <div className="space-y-2 max-h-72 overflow-y-auto">
            {foundStorms.map((c) => (
              <div key={c.id} className="flex items-center justify-between p-2.5 rounded-lg bg-navy-950 border border-slate-800 text-xs">
                <div>
                  <span className="font-semibold text-slate-100">{c.name}</span>
                  <span className="text-slate-400 ml-2">({c.code}) · {c.basin} · {lastDay(c.lastSeen)}</span>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => { setEditingId(c.id); setExternalId(c.code ?? ''); setName(c.name); setBasin(c.basin); }}
                    className="p-1 text-slate-400 hover:text-cyan-400"
                    title="Edit" aria-label={`Edit ${c.name}`}
                  >
                    <Pencil className="h-3.5 w-3.5" />
                  </button>
                  <button
                    type="button"
                    onClick={() => handleDeleteCyclone(c.id, `${c.name} (${c.basin}, ${lastDay(c.lastSeen)})`)}
                    className="p-1 text-slate-400 hover:text-red-400"
                    title="Delete" aria-label={`Delete ${c.name}`}
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
            ))}
          </div>
        </CardContent>
      </Card>
    </div>
  );
};
