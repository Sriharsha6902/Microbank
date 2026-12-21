# MicroBank -- Distributed Microservices Banking System

[![Live Docs](https://img.shields.io/badge/Live%20Docs-Architecture%20Showcase-0ea5e9?logo=githubpages&logoColor=white)](https://sriharsha6902.github.io/Microbank/)
[![Roadmap](https://img.shields.io/badge/Roadmap-4%20Phases-10b981)](./ROADMAP.md)

> **Interactive Architecture Showcase:** [https://sriharsha6902.github.io/Microbank/](https://sriharsha6902.github.io/Microbank/) (served from `docs/` via GitHub Pages)

## Overview

MicroBank is a distributed microservices-based banking system designed
to simulate real-world financial operations such as account management,
transactions, notifications, and fraud detection.

The system focuses on scalability, fault tolerance, concurrency
handling, and event-driven architecture.

------------------------------------------------------------------------

## Key Features

-   Account creation and management
-   Money transfer between accounts
-   Transaction ledger tracking
-   Notification system (event-driven)
-   Idempotent transaction handling
-   Fraud detection (ML-based online logistic regression + SGD feedback + external ML sidecar adapter)
-   Distributed tracing (`OpenTelemetry` / `Zipkin`, W3C `traceparent`, `X-Correlation-Id`)
-   Resilient inter-service communication
-   Concurrent request handling using virtual threads

------------------------------------------------------------------------

## Architecture

### Core Services
-   Orchestrator Service (`orchestrator-service`) -- coordinates distributed transactions using Saga pattern with compensation
-   Account Service (`account-service`) -- manages user accounts, optimistic-locked balances, debit/credit APIs
-   Transaction Service (`transaction-service`) -- handles idempotent transfers, withdrawals, deposits, and `TransactionCompletedEvent`
-   Ledger Service (`ledger-service`) -- maintains immutable double-entry transaction records and emits `ledger-events`
-   Notification Service (`notification-service`) -- sends idempotent email alerts for account, transaction, ledger, fraud, and loan events
-   Fraud Detection Service (`fraud-service`) -- ML-based online logistic regression scoring (`logAmount`, `amountToMeanRatio`, velocity, round amount, off-hours, new counterparty) with SGD feedback, external ML sidecar adapter, PostgreSQL persistence, and `fraud-events`
-   Loan Service (`loan-analytics-service`) -- loan applications, EMI calculation (`BigDecimal`), approval, disbursement, and repayments
-   Auth Service (`auth-service`) -- username/password auth (BCrypt), JWT access tokens, rotating refresh tokens, logout/session management

------------------------------------------------------------------------

### Infrastructure Components

-   API Gateway -- entry point for requests
-   Service Discovery (Consul)
-   Config Server
-   Kafka -- event-driven communication
-   Zipkin -- distributed tracing collector & UI
-   Prometheus -- metrics collection
-   Grafana -- metrics visualization dashboards

------------------------------------------------------------------------

## Tech Stack

-   Java 21, Spring Boot 3.5, Spring Cloud 2025
-   Kafka (KRaft)
-   PostgreSQL
-   Resilience4j
-   OpenTelemetry + Zipkin
-   Docker, Docker Compose, Kubernetes (Kustomize)
-   Prometheus + Grafana
------------------------------------------------------------------------

## System Design Highlights

### Saga Orchestration

-   Orchestrator Service manages distributed transactions
-   Ensures consistency across services using Saga pattern
-   Handles:
    -   Step execution
    -   Compensation (rollback)
    -   Failure recovery

### Idempotency

Each transaction uses a unique id to prevent duplication and ensure safe
retries.

### Event-Driven Architecture

Kafka enables loose coupling and asynchronous processing.
-   Transaction → Ledger
-   Transaction → Notification
-   Transaction → Fraud Analysis (`fraud-events`)

### Concurrency

Virtual threads efficiently handle high concurrent workloads, especially
IO-bound operations.

### Resilience

-   Circuit breakers
-   Retry mechanisms
-   Graceful degradation
------------------------------------------------------------------------

## Project Structure

microbanking-application\
├── common-lib\
├── config_service\
├── auth_service\
├── account_service\
├── transaction_service\
├── ledger_service\
├── notification_service\
├── loan_service\
├── orchestrator_service\
├── fraud_service\
├── gateway_service\
├── load-test\
├── k8s\
├── prometheus\
└── ROADMAP.md

------------------------------------------------------------------------

## Running the Project

### Prerequisites

-   Java 21+
-   Docker & Docker Compose

### Steps

1.  Clone repository
2.  Build with Gradle
3.  Run using docker-compose

------------------------------------------------------------------------

## API Flow Example

1.  Client → API Gateway
2.  Orchestrator Service initiates Saga
3.  Transaction Service processes debit/credit
4.  Account Service updates balances
5.  Events published via Kafka
6.  Ledger + Notification services consume
7.  On failure → Orchestrator triggers compensation

------------------------------------------------------------------------

## Monitoring

-   Prometheus scrapes metrics from services
-   Grafana visualizes:
    -   API performance
    -   System health
    -   Resource usage

------------------------------------------------------------------------

## Roadmap

See [ROADMAP.md](./ROADMAP.md) for the full phased enhancement roadmap, Mermaid overview, and affected-module breakdown.

| Phase | Focus | Highlights |
| --- | --- | --- |
| **Phase 1** | Production Foundations | GitHub Actions CI/CD, Flyway migrations, Redis rate limiting & token revocation, multi-replica outbox locking, K8s tracing parity |
| **Phase 2** | Intelligence, Testing & Observability | Python ML fraud sidecar, model drift metrics, Testcontainers E2E suite, Grafana dashboards & alerts, aggregated OpenAPI/Swagger UI, live 1,000 req/sec benchmark |
| **Phase 3** | Core Banking Capabilities | Multi-currency FX, CSV/PDF account statements, beneficiaries & transfer limits, recurring transfers & EMI auto-debit, single transfer write path |
| **Phase 4** | Enterprise Security, Compliance & Scale | Immutable `audit-service`, MFA/OTP step-up auth, `/api/v1` versioning, Debezium CDC outbox, HA Kafka/Postgres & GitOps, customer portal |

------------------------------------------------------------------------

## Purpose

Demonstrates distributed system design, Saga orchestration,
observability, and concurrency handling in a microservices architecture.

## TO-DO
-   [x] Ledger-service completion
-   [x] Ledger-events in notification and ledger services
-   [x] TransactionCompletedEvent on any completion of transaction - To ledger to make the corresponding entries
-   [x] Gateway routes initialization and Gateway JWT validation
-   [x] Creating new Auth_Service for Username/Password Auth
-   [x] Passing the requests' data and responses' data through the data with the auth header (`X-Authenticated-User`, `X-Authenticated-Roles`, `X-Correlation-Id`)
-   [x] Implementing refreshToken logic for logout and session management.
-   [x] Full OpenTelemetry/Zipkin distributed tracing export (`micrometer-tracing-bridge-otel`, `opentelemetry-exporter-zipkin`, Kafka observation, W3C `traceparent` + `X-Correlation-Id`, Zipkin in `docker-compose.yaml`)
-   [ ] ML-based fraud detector using Python (consuming transaction events for real-time scoring)

