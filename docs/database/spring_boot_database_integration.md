# VortiCast – Java Spring Boot Database Integration Guide

## 1. Ownership & Architecture Boundary
- **Java Spring Boot** is the **sole owner** of PostgreSQL application persistence (`storms`, `observations`, `predictions`, `prediction_explanations`).
- **Python ML Service (FastAPI)** is **stateless** with respect to the application database: it receives chronological observation sequences via HTTP/JSON from Spring Boot and returns inference results (`predicted_latitude`, `predicted_longitude`, `predicted_wind_speed_kts`, model metadata).

---

## 2. Maven Dependencies (`pom.xml`)
- `org.springframework.boot:spring-boot-starter-data-jpa`
- `org.postgresql:postgresql` (PostgreSQL JDBC Driver)
- `org.flywaydb:flyway-core` + `org.flywaydb:flyway-database-postgresql`

---

## 3. Spring Boot Configuration (`application.yml`)

```yaml
spring:
  datasource:
    url: jdbc:postgresql://${POSTGRES_HOST:localhost}:${POSTGRES_PORT:5432}/${POSTGRES_DB:vorticast}
    username: ${POSTGRES_USER:vorticast}
    password: ${POSTGRES_PASSWORD}
    driver-class-name: org.postgresql.Driver
  jpa:
    hibernate:
      ddl-auto: validate
    properties:
      hibernate:
        jdbc:
          time_zone: UTC
  flyway:
    enabled: true
    locations: classpath:db/migration
    baseline-on-migrate: true
```

---

## 4. Flyway Migration Strategy
1. Place [V1__initial_schema.sql](file:///home/pramstappen/Projects/VortiCast/VortiCast/docs/database/V1__initial_schema.sql) into `src/main/resources/db/migration/V1__initial_schema.sql`.
2. Set `spring.jpa.hibernate.ddl-auto=validate` so Hibernate verifies JPA entities against the Flyway-managed PostgreSQL schema at startup without mutating tables.
3. If migrating an existing PostgreSQL database already initialized by Alembic, `baseline-on-migrate: true` allows Flyway to adopt the existing schema cleanly.

---

## 5. JPA / Hibernate 6 Entity-to-Table Mapping

| Table | Java Entity | Key Mapping Notes |
| :--- | :--- | :--- |
| `storms` | `Storm` | `@GeneratedValue(strategy = GenerationType.IDENTITY)`, `OffsetDateTime` / `Instant` for `TIMESTAMPTZ` |
| `observations` | `Observation` | `@ManyToOne(fetch = FetchType.LAZY)` to `Storm`, `@UniqueConstraint(name = "uq_storm_obs_source", columnNames = {"storm_id", "timestamp_utc", "data_source"})` |
| `predictions` | `Prediction` | `@JdbcTypeCode(SqlTypes.JSON)` on `Map<String, Object> evaluationMetadata` |
| `prediction_explanations` | `PredictionExplanation` | `@JdbcTypeCode(SqlTypes.JSON)` on `variablesChanged`, `measuredDifferences`, `identifiedInputChanges`, `evidence`, `limitations` |

### JSONB & Timestamp Considerations
- **JSONB:** Hibernate 6 natively supports PostgreSQL `jsonb` via `@JdbcTypeCode(SqlTypes.JSON)` (no external `hypersistence-utils` dependency required).
- **UTC Timestamps:** Use `java.time.Instant` or `java.time.OffsetDateTime` mapped to PostgreSQL `TIMESTAMPTZ`, with `hibernate.jdbc.time_zone=UTC`.

