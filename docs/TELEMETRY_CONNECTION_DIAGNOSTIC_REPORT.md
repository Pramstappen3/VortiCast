# VortiCast – Telemetry Connection Diagnostic Report

**Date:** 2026-12-12  
**Symptom:** Frontend accessed at `http://172.112.0.105:5174` displayed `"Telemetry Feed Disconnected – Failed to fetch"`.

---

## 1. Root Cause Analysis
1. **Explicit `VITE_API_BASE_URL` override (`docker-compose.yml` & `frontend/.env`):** Both `docker-compose.yml` (`VITE_API_BASE_URL: http://localhost:8000/api/v1`) and `frontend/.env` (`VITE_API_BASE_URL=http://localhost:8000/api/v1`) explicitly set `VITE_API_BASE_URL`, which bypassed the `window.location.hostname` fallback in `frontend/src/services/api.ts` and forced browser requests to `http://localhost:8000/api/v1`.
2. **Frontend API base URL (`frontend/src/services/api.ts`):** Previously defaulted to `'http://localhost:8000/api/v1'` when `VITE_API_BASE_URL` was unset.
2. **Backend CORS (`backend-java/src/main/java/com/vorticast/config/CorsConfig.java`):** `CorsConfig` only allowed exact `allowedOrigins` (`http://localhost:5173`, `http://127.0.0.1:5173`), which would block cross-origin requests from `http://172.112.0.105:5174` or other LAN/non-default ports.

---

## 2. Fixes Applied
- **`frontend/src/services/api.ts`:** Derived the fallback API base URL dynamically from `window.location` (`${window.location.protocol}//${window.location.hostname}:8000/api/v1`) when `VITE_API_BASE_URL` is not explicitly set, without hardcoding any machine-specific IP.
- **`backend-java/src/main/java/com/vorticast/config/CorsConfig.java`:** Switched to `.allowedOriginPatterns(...)` combining configured `allowedOrigins` with `http://localhost:*`, `http://127.0.0.1:*`, `http://10.*:*`, `http://172.*:*`, and `http://192.168.*:*`.

---

## 3. Verification Results
- **`docker-compose.yml`, `frontend/.env`, `frontend/.env.example`:** Changed `VITE_API_BASE_URL` to `${VITE_API_BASE_URL:-}` (empty by default) so Vite does not embed `http://localhost:8000/api/v1`.
- **Docker rebuild (`docker compose build --no-cache frontend && docker compose up -d frontend`):** Rebuilt `frontend` without stale cache and restarted the container.
- **Backend Health & CORS (`curl -s -i -H "Origin: http://172.112.0.105:5174" http://localhost:8000/api/v1/health`):** **PASS** — `HTTP/1.1 200`, `Access-Control-Allow-Origin: http://172.112.0.105:5174`, `Access-Control-Allow-Credentials: true`, `database.connected: true`, `ml_service.available: true`.
- **Frontend TypeScript & Build (`cd frontend && npx tsc --noEmit --noUnusedLocals --noUnusedParameters && npm run build`):** **PASS** — 0 errors, `vite build` succeeded.
- **Live Browser E2E (`http://172.112.0.105:5174`):** **NOT TESTED** via automated browser (Chrome DevTools remote debugging not active); ready for immediate reload in the user's browser.
