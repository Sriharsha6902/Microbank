# MicroBank Roadmap

This roadmap tracks genuinely unimplemented, high-value enhancements for **MicroBank**, ordered from near-term production foundations to enterprise-scale capabilities.

> Back to overview: [Readme.md](./Readme.md) | Load & consistency testing: [load-test/README.md](./load-test/README.md) | Smoke test guide: [load-test/SMOKE_TEST_README.md](./load-test/SMOKE_TEST_README.md)

## Already Shipped (Baseline at `3766e61`)

- Zero-trust HMAC `X-Internal-Auth` propagation and Gateway header-spoof stripping
- Transactional Outbox (`outbox_events` + `OutboxRelay`) with KRaft Kafka 4.0 and `*.DLT` dead-letter recovery
- Database-per-service isolation across 8 PostgreSQL databases (`docker/postgres/init-dbs.sql`)
- Embedded ML fraud scoring (`fraud-service` online logistic regression, SGD feedback, PostgreSQL persistence, `ExternalMlClient` webhook adapter)
- Full OpenTelemetry / Zipkin distributed tracing (`micrometer-tracing-bridge-otel`, `opentelemetry-exporter-zipkin`, Kafka observation, W3C `traceparent` + `X-Correlation-Id`, Zipkin in `docker-compose.yaml`)
- Isolated virtual-thread open-model load-test module (`load-test/`) verifying 5 `BigDecimal` banking invariants
- Kubernetes Kustomize manifests (`k8s/` with probes, resource limits, PVC, and TLS Ingress), `.env.example`, and `.gitattributes`

## Phase Overview

```mermaid
flowchart LR
    P1["Phase 1: Production Foundations (CI/CD, Flyway, Redis, K8s Tracing)"] --> P2["Phase 2: Intelligence and Quality (Python ML, Testcontainers, Grafana, OpenAPI)"]
    P2 --> P3["Phase 3: Core Banking Features (Multi-Currency, Statements, Limits, Scheduling)"]
    P3 --> P4["Phase 4: Enterprise Scale and Security (Audit Service, MFA, API v1, CDC, HA)"]
```

---

## Phase 1 — Production Foundations (Near-Term)

| Item | Area | Affected Modules | Goal |
| --- | --- | --- | --- |
| GitHub Actions CI/CD | DevEx | `.github/workflows/` | Automated per-module Gradle test/build matrix, static security checks, and container image publishing |
| Flyway DB migrations | Data | All 8 stateful services | Replace `schema.sql` bootstrap with versioned, reversible Flyway migrations across all isolated PostgreSQL databases |
| Redis integration | Security / Perf | `gateway-service`, `auth-service`, `fraud-service` | Gateway token-bucket rate limiting, immediate JWT access-token revocation blacklist, and shared fraud velocity store |
| Multi-replica outbox safety | Reliability | `account`, `transaction`, `orchestrator`, `ledger`, `loan` | Add `FOR UPDATE SKIP LOCKED` claim locking (or ShedLock) to `OutboxRelay` so horizontal replicas never double-publish |
| K8s tracing parity | Ops | `k8s/` | Add Zipkin/Tempo deployment manifest plus `ZIPKIN_ENDPOINT`, `TRACING_SAMPLING_PROBABILITY`, and `KAFKA_OBSERVATION_ENABLED` to `k8s/configmap.yaml` |

---

## Phase 2 — Intelligence, Testing & Observability

| Item | Area | Affected Modules | Goal |
| --- | --- | --- | --- |
| Python ML fraud sidecar | ML / Fraud | New Python service + `fraud-service` | Stand-alone Python service (FastAPI / scikit-learn or ONNX) consuming `transaction-events` for real-time scoring via `FRAUD_EXTERNAL_ML_ENDPOINT` (tracked in [Readme.md TO-DO](./Readme.md#to-do)) |
| Model lifecycle & drift metrics | ML / Fraud | `fraud-service`, `prometheus/` | Offline training/evaluation pipeline, versioned model artifacts, and Prometheus precision/recall/score-drift alerts |
| Testcontainers E2E suite | Quality | All stateful & Kafka services | Real PostgreSQL + Kafka integration tests validating schemas, serialization, DLT routing, Saga compensation, and outbox recovery |
| Grafana dashboards & alerts | Observability | `prometheus/`, Grafana provisioning | Provisioned dashboards and Alertmanager rules for latency, error rates, HikariCP saturation, Kafka lag, and fraud spike alerts |
| Aggregated OpenAPI / Swagger UI | DevEx | `gateway-service`, API services | Extend `springdoc-openapi` beyond `ledger-service` and `orchestrator-service` to all API services and aggregate docs at the Gateway |
| Live 1,000 req/sec benchmark report | Performance | `load-test/` | Execute the `target` profile against a tuned Docker/K8s stack and publish measured throughput, latency, and bottleneck tuning notes |

---

## Phase 3 — Core Banking Capabilities

| Item | Area | Affected Modules | Goal |
| --- | --- | --- | --- |
| Multi-currency accounts & FX | Core Domain | `account`, `transaction`, `ledger`, `common-lib` | `ISO 4217` currency support and FX rate conversion using explicit `BigDecimal` scale and `RoundingMode.HALF_EVEN` |
| Account statements | Core Domain | `ledger-service`, `account-service` | Date-range, paginated transaction and ledger statement exports in CSV and PDF formats |
| Beneficiaries & transfer limits | Core Domain | `account`, `orchestrator`, `transaction` | Saved payees plus configurable per-transaction and daily rolling transfer limits enforced before Saga start |
| Recurring transfers & EMI auto-debit | Scheduling | `orchestrator-service`, `loan-service` | Distributed scheduled jobs (ShedLock / Quartz) with idempotent execution keys and failure notifications |
| Single transfer write path | Architecture | `orchestrator-service`, `transaction-service` | Consolidate transfer initiation through `orchestrator-service` with `transaction-service` focused on immutable history and queries |

---

## Phase 4 — Enterprise Security, Compliance & Scale

| Item | Area | Affected Modules | Goal |
| --- | --- | --- | --- |
| Immutable `audit-service` | Compliance | New `audit-service`, Kafka | Append-only event consumer recording actor, action, target, timestamp, and `X-Correlation-Id` across all state changes |
| MFA / OTP step-up auth | Security | `auth-service`, `fraud-service`, `notification-service` | TOTP or email OTP challenge triggered for high-value or fraud-flagged transfers |
| API versioning (`/api/v1`) | API Governance | `gateway-service`, all API services | Explicit versioned Gateway routes and backward-compatible contract evolution policy |
| Debezium CDC outbox | Streaming | Kafka Connect, Postgres | Optional CDC replacement for polling `OutboxRelay` to reduce latency and database polling overhead at high TPS |
| HA infrastructure & GitOps | Platform | `k8s/`, Helm / ArgoCD | Multi-broker KRaft Kafka, PostgreSQL replication/failover, secrets management (Vault / External Secrets), Helm chart, and ArgoCD |
| Customer web / mobile portal | UX | New frontend app | Lightweight client consuming Gateway APIs for login, transfers, statements, loan tracking, and fraud alerts |
