# VortiCast – Admin-Only Authentication Report

**Date:** 2026-12-21  
**Scope:** Transition from dual-role login/registration to public read-only dashboard + Admin-only authentication.

---

## 1. Authentication Flow (Before vs. After)
- **Before:** Public users could register (`POST /api/v1/auth/register`) and log in (`POST /api/v1/auth/login`) as `USER` accounts.
- **After:**
  - Public visitors access the main dashboard (`/`) and read-only cyclone/satellite endpoints directly without logging in.
  - `POST /api/v1/auth/register` is removed (returns `404`).
  - `POST /api/v1/auth/login` enforces `ADMIN` role only (`403 ADMIN_ONLY` for non-admin accounts; `401 INVALID_CREDENTIALS` for bad credentials).
  - `/admin` redirects unauthenticated visitors to `/login` (now labeled **Administrator Sign In**).

---

## 2. Changes Made
- **Backend (`AuthController.java`):** Removed `@PostMapping("/register")` and added `ADMIN` role enforcement in `@PostMapping("/login")`. `RbacAuthFilter`, `AuthService`, `AuthSession`, `AdminUserController`, and all Flyway V9 tables remain intact.
- **Frontend (`LoginPage.tsx`):** Removed the registration mode/form and updated copy to **Administrator Sign In**. `App.tsx` already serves `/` publicly and gates `/admin` behind `authUser?.role === 'ADMIN'`.
- **Tests (`RbacAuthAndAdminTests.java`):** Updated `setup()` and `invalidCredentialsAndPublicRegistrationCannotEscalateRole` to verify `POST /api/v1/auth/register` returns `404` and `USER` login via `POST /api/v1/auth/login` returns `403 ADMIN_ONLY`.

---

## 3. Verification Results
- **Java Maven (`cd backend-java && /home/pramstappen/.local/bin/mvn test`):** **PASS** — `62` tests run, `0` failures, `0` errors, `0` skipped.
- **Frontend (`cd frontend && npx tsc --noEmit --noUnusedLocals --noUnusedParameters && npm run build`):** **PASS** — 0 TypeScript errors, Vite build succeeded.
- **Database Impact:** Zero destructive migrations; existing `user_accounts`, `auth_sessions`, and `admin_audit_logs` tables and records preserved.
