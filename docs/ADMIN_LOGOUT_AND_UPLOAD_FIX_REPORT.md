# VortiCast – Admin Logout and Satellite Upload Fix Report

**Date:** 2026-12-21  
**Scope:** Fix missing Admin Logout button and satellite image upload `"Failed to fetch"` error.

---

## 1. Root Causes & Fixes
1. **Missing Admin Logout (`frontend/src/pages/AdminDashboardPage.tsx`, `frontend/src/App.tsx`):**
   - **Root cause:** `AdminDashboardPage` did not render a Logout button or receive an `onLogout` callback.
   - **Fix:** Added `onLogout` prop to `AdminDashboardPage`, wired `onLogout={() => setAuthUser(null)}` in `App.tsx`, and added a **Logout** button in the Admin Dashboard header that calls `await authService.logout()` (handling errors without silently pretending logout succeeded) and clears auth state so `/admin` redirects to `/login`.
2. **Satellite Image Upload `"Failed to fetch"` (`backend-java/src/main/resources/application.yml`):**
   - **Root cause:** `spring.servlet.multipart.max-file-size` was not configured, leaving Spring Boot's 1MB default. Larger satellite images caused Tomcat to reject/reset the multipart request before CORS headers were applied, which browsers report as `Failed to fetch`.
   - **Fix:** Configured `spring.servlet.multipart.max-file-size: 25MB` and `max-request-size: 25MB` in `application.yml`.

---

## 2. Verification Results
- **Java Maven (`cd backend-java && /home/pramstappen/.local/bin/mvn test`):** **PASS** — `62` tests run, `0` failures, `0` errors, `0` skipped.
- **Frontend (`cd frontend && npx tsc --noEmit --noUnusedLocals --noUnusedParameters && npm run build`):** **PASS** — 0 TypeScript errors, Vite build succeeded.
- **Docker Rebuild & Restart (`docker compose up -d --build backend-java frontend`):** **PASS** — both containers rebuilt and started.
- **Live Browser E2E:** **NOT TESTED** via automated browser (Chrome DevTools remote debugging not active); ready for manual browser verification.
