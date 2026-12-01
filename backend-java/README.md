# VortiCast Java Spring Boot Backend

Main application backend for VortiCast, built with Java 21 and Spring Boot 3.4.x.

## Prerequisites
- **Java:** JDK 21+ (LTS)
- **Maven:** Apache Maven 3.9+
- **PostgreSQL:** 16+ (via `docker compose up -d db`)
- **Python ML Service:** Running on `http://localhost:8001/ml/v1`

## Configuration
Copy `.env.example` to `.env` (or export environment variables):
```bash
cp .env.example .env
```

Key environment variables:
- `PORT` (default `8000`)
- `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`
- `ML_SERVICE_BASE_URL` (default `http://localhost:8001/ml/v1`)
- `ML_SERVICE_CONNECT_TIMEOUT_MS` (default `2000`), `ML_SERVICE_READ_TIMEOUT_MS` (default `5000`)

## Running Locally
```bash
cd backend-java
mvn spring-boot:run
```

## Running Tests
```bash
cd backend-java
mvn test
```

## Health Endpoint
- `GET http://localhost:8000/api/v1/health` — reports Java backend status, PostgreSQL connectivity, and Python ML service availability.

