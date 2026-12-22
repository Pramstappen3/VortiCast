# VortiCast Java Spring Boot Backend

Main application backend for VortiCast, built with Java 21 and Spring Boot 3.4.x.

## Prerequisites
- **Java:** JDK 21+ (LTS)
- **Maven:** Apache Maven 3.9+
- **PostgreSQL:** 16+ (via `docker compose up -d db` from the repository root)
- **Python ML Service:** Running on `http://localhost:8001/ml/v1`

## Configuration
Copy the template and set your values:
```bash
cp .env.example .env
```
The backend loads `.env` when started from `backend-java/`. Write values without quotes. Real environment variables take precedence, and tests ignore the file.

Key environment variables:
- `PORT` (default `8000`)
- `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`
- `ML_SERVICE_BASE_URL` (default `http://localhost:8001/ml/v1`)
- `ML_SERVICE_CONNECT_TIMEOUT_MS` (default `2000`), `ML_SERVICE_READ_TIMEOUT_MS` (default `5000`)
- `ALLOWED_ORIGINS`: comma-separated CORS origins
- `VORTICAST_INTERNAL_IMPORT_TOKEN`: enables the token-protected `/api/v1/internal/**` endpoints and evaluation report import. They stay disabled while it is empty.
- `VORTICAST_AUTH_ADMIN_USERNAME`, `VORTICAST_AUTH_ADMIN_PASSWORD`: create the first administrator on startup. An existing account with that username is left unchanged.

## Running Locally
```bash
cd backend-java
mvn spring-boot:run
```
Flyway applies the migrations in `src/main/resources/db/migration/` (V1–V9) on startup.

## Running Tests
```bash
cd backend-java
mvn test
```
Tests use an in-memory H2 database, so PostgreSQL and the ML service do not need to be running.

## Authentication
- Storm, prediction, and analytics endpoints are public.
- `/api/v1/admin/**` requires an administrator session: sign in with `POST /api/v1/auth/login`, then send `Authorization: Bearer <token>`. There is no public registration.
- `/api/v1/internal/**` requires the `X-Internal-Token` header.

Uploaded satellite images are stored in `uploads/satellite/`, which is not in git. Docker Compose keeps them in the `satellite_uploads` volume.

## Health Endpoint
- `GET http://localhost:8000/api/v1/health` — reports Java backend status, PostgreSQL connectivity, and Python ML service availability.

