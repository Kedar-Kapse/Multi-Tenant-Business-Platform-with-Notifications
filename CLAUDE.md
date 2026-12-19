# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

KayCare: a multi-tenant hospital SaaS. Java 17, Spring Boot 3.2.5, Spring Cloud 2023.0.2 microservices
plus 3 React portals (Create React App). Each hospital is a tenant, and each tenant is its own Keycloak realm.

## Commands

The root `pom.xml` builds platform-core and 5 services. `service-registry` has its own standalone pom
(Spring Boot 3.5.9, Spring Cloud 2025.0.1, package `com.kedar_kapse.service_registry`).

```bash
# Backend
mvn -B clean test -pl business-service -am        # one service, like CI (-am builds platform-core first)
mvn test -pl business-service -am -Dtest=ReportFileStorageServiceTest -Dsurefire.failIfNoSpecifiedTests=false   # one test class
mvn -f service-registry/pom.xml test              # standalone pom

# After ANY change in platform-core: test all 4 services that use it
mvn -B test -pl access-security-service,admin-service,business-service,notification-service -am

# Portals (same for admin-portal, provider-portal, patient-portal)
cd provider-portal && npm ci                      # first time only: installs node_modules
cd provider-portal && npm start
cd provider-portal && CI=true npm test            # without CI=true it starts watch mode and never ends
cd provider-portal && npm run build

# Whole stack locally
docker compose up -d --build                      # or ./build-and-run.sh

# Version: the only way to change it
bash scripts/version.sh get
bash scripts/version.sh check
bash scripts/version.sh set X.Y.Z
```

`*ApplicationTests` (contextLoads) start the full app and need Postgres. They default to `localhost:5432`,
but the docker-compose Postgres is on host port **5433**, so run them with
`SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/platform_db`.

Local ports: gateway 8085, Keycloak 8080, Eureka 8761, portals 3000 admin / 3001 provider / 3002 patient,
Postgres 5433, MailDev 1080.

## Architecture

- **Request path:** portal → api-gateway (8085) → service via Eureka. Gateway prefixes `/access-security/**`,
  `/business/**`, `/notifications/**`, `/admin/**` are stripped before forwarding.
- **Tenant = Keycloak realm name.** Portals work out the tenant from the hostname
  (`<tenant>.app|admin|patient.<domain>`, localhost → `REACT_APP_TENANT_ID`) in `src/runtimeConfig.js`
  and send it as the `X-TENANT-ID` header.
- **platform-core security chain:** `TenantFilter` puts the header in `TenantContext` and must run before
  `BearerTokenAuthenticationFilter` (each service's SecurityConfig adds it with `addFilterBefore`).
  `MultiTenantJwtDecoder` checks the JWT against that realm's keys and rejects it if the token's realm
  differs from `X-TENANT-ID`.
- **Data isolation:** entities with Hibernate `@TenantId` are filtered automatically by
  `TenantIdentifierResolver`. No tenant set (Kafka listeners, jobs, seeders) = ROOT `*`, which sees ALL
  hospitals' rows, so background code must use `TenantContext.runAs(tenant, ...)`.
- **Authorization:** `@PreAuthorize` with Keycloak realm roles (`ROLE_*`). Platform super-admin = role
  `super-admin` in realm `platform` only, checked with `@platformAccess.isPlatformAdmin()`. Never trust
  `super-admin` coming from a hospital realm.
- **Errors:** throw exceptions and let `GlobalExceptionHandler` (platform-core) map them.
  Note: `IllegalArgumentException` maps to **409**, not 400.
- **Kafka:** add new topic names only in platform-core `EventTopics`, each with a matching `.dlq` topic.
  Payloads are wrapped in `BaseEvent`, which carries the tenantId. notification-service consumes them.
- **Sync calls:** access-security-service → business-service through Feign `PatientProvisioningClient`
  (`/internal/patients/**`).
- **Database:** one Postgres DB `platform_db`. Hibernate `ddl-auto: update` adds new tables and columns by itself.
  Anything it cannot do (rename, drop, data fixes, constraints) needs a Flyway script `V<n>__name.sql` in that
  service's `src/main/resources/db/migration`. The Liquibase files in access-security-service `db/changelog`
  are NOT used (no Liquibase dependency).

## Where new code goes

1. Needs Keycloak (tenants/realms, users, staff, roles, OTP, audit) → access-security-service
2. Clinical / operational (patients, appointments, notes, billing, facility, bed, pharmacy, messages) → business-service
3. Sends email / in-app notifications → notification-service (only consumes Kafka)
4. Shared DTOs (`*Request` / `*Response`), enums, events, security and tenancy classes → platform-core
   (no business logic, no repositories)
5. admin-service is only the Spring Boot Admin monitoring dashboard.

Never put a JPA relation across services. Store the other service's id only.
Inject with constructor injection (Lombok `@RequiredArgsConstructor`), not field `@Autowired`.

## Branches, versions, deploy

- Work on a `feature/*` branch created from `develop`. Never commit straight to `main`.
- `feature/*` → `develop` (X.Y.Z-SNAPSHOT, CI build only) → `release/X.Y.Z` → `main` (production).
- A push to `main` builds the images tagged with the pom version, waits for a manual approval
  (GitHub environment `production`), deploys to EC2 through SSM (`scripts/deploy.sh`), then tags `vX.Y.Z`.
  `main` refuses `-SNAPSHOT` and already-released versions, so every merge to main needs a version bump.
- Production uses `docker-compose.prod.yml` + `caddy/Caddyfile`. Passwords come from AWS Secrets Manager
  through `scripts/deploy.sh`. Never put real passwords in yml files or in `keycloak/realms/*.json`.

## Rules

- Do not commit or push unless the user explicitly says yes.
- Never read or print `deploy/creads.txt` or any `.env` file. They hold real credentials
  (also blocked in `.claude/settings.json`).
- Use fake data only (no real names, emails or patient data) in seeds, tests and examples.

## Gotchas

- `docs/knowledge-base/` is partly out of date (it says there is no parent pom, Kafka "test-topic"). Trust the code.
- Dockerfiles build from the repo root (they copy the root pom + platform-core), so build with
  `docker build -f <service>/Dockerfile .` from the root.
- `keycloak/realms/*.json` are imported only on Keycloak's first start. Editing them does not change an existing realm.
