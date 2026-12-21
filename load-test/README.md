# MicroBank Load & Consistency Test Module (`load-test/`)

Isolated **open-model, rate-paced** architecture and banking consistency testing module targeting up to **1,000 req/sec** against the real MicroBank API Gateway and backend services.

> **Step-by-step smoke test guide:** See [SMOKE_TEST_README.md](./SMOKE_TEST_README.md) for full Windows 11 PowerShell setup, readiness checks, verification, and troubleshooting instructions.

## Why Java 21 `HttpClient` + Virtual Threads?

- `k6` is **not** installed locally on this Windows 11 machine.
- Java 21 (`graalvm-jdk-21.0.7`) and the repository's root Gradle wrapper (`9.9.4`) are already installed — zero extra runtimes or external CLI tools needed.
- Virtual threads allow an **open-model** arrival-rate pacer (`RatePacer`) that dispatches each request on its intended deadline regardless of backend latency, avoiding coordinated omission.
- Isolated via its own `load-test/settings.gradle` so it never interferes with microservice builds or Spring Boot packaging. Zero third-party runtime dependencies; only JUnit 5 (`5.12.2`) is used for unit tests.

## Consistency Invariants Checked (`BigDecimal`, scale 4, `HALF_EVEN`)

1. **`MONEY_CONSERVATION`** — Sum of all seeded account balances before == after (zero drift).
2. **`NO_NEGATIVE_BALANCES`** — Every seeded account ends with balance `>= 0.0000`.
3. **`IDEMPOTENCY`** — Reconstructs exact expected per-account balances from unique committed `Idempotency-Key`s and verifies zero double-debits/credits and zero lost updates despite deliberate duplicate replays.
4. **`LEDGER_EVENTUAL_CONSISTENCY`** — Polls `GET /ledger/account/{id}?page=0&size=1` across a settling window until total ledger entry delta equals `2 * uniqueCommittedTransfers` (zero dropped/duplicated Kafka events).
5. **`HEADER_PROPAGATION`** — Verifies `X-Correlation-Id` round-trips verbatim on every completed HTTP response while sending valid W3C `traceparent` headers on every request.

## Reports

Each run writes:
- Console summary
- `load-test/build/reports/load-test-report.json`
- `load-test/build/reports/load-test-report.md`

Includes target RPS, **actual achieved RPS**, total/success/error counts, HTTP status histogram, `p50`/`p95`/`p99`/`p99.9`/min/max/mean latency (ms), and PASS/FAIL per invariant.

## Windows 11 PowerShell Commands

Set `JAVA_HOME` once in your PowerShell session:

```powershell
$env:JAVA_HOME = "C:\Users\Sriharsha\.jdks\graalvm-jdk-21.0.7"
```

### 1. Run Module Unit Tests (No Docker Needed)

```powershell
.\gradlew.bat -p load-test test --no-daemon
```

### 2. Run `smoke` Profile (50 req/sec, 15s + 3s ramp-up)

Safe quick sanity check after starting Docker Compose (`docker compose up -d`):

```powershell
.\gradlew.bat -p load-test run --no-daemon -Pargs="--profile smoke --base-url http://localhost:8080"
```

### 3. Run `target` Profile (1,000 req/sec, 60s + 15s ramp-up)

Dial down tracing sampling before a sustained 1,000 req/sec run so Zipkin span export does not bottleneck throughput:

```powershell
$env:TRACING_SAMPLING_PROBABILITY = "0.05"
docker compose up -d
.\gradlew.bat -p load-test run --no-daemon -Pargs="--profile target --base-url http://localhost:8080 --trace-flag 00"
```

### Optional CLI Overrides

- `--transfer-mode transaction|saga` (default `transaction`)
- `--rps <int>`, `--ramp-up <sec>`, `--duration <sec>`
- `--accounts <int>`, `--hot-accounts <int>`, `--hot-bias <0..1>`
- `--read-ratio <0..1>`, `--duplicate-ratio <0..1>`
- `--settle-seconds <sec>`, `--timeout-ms <ms>`
- `--auth-token <jwt>` (skip `/auth/register`) or `--username <user> --password <pass>`

## 16 GB RAM Win11 Honest Expectations & Tuning Knobs

Running all 10 Spring Boot services + PostgreSQL + Kafka + Consul + Zipkin + Prometheus + Grafana simultaneously on 16 GB RAM may saturate below 1,000 req/sec. If `actualAchievedRps < targetRps`, check:
- **JVM Heap:** Add `-Xmx384m`–`-Xmx512m` caps per service container and watch GC pauses.
- **HikariCP:** Tune `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` (e.g. `20`–`40`) alongside PostgreSQL `max_connections`.
- **Kafka:** Increase partition counts on `transaction-events` / `ledger-events` if consumer lag exceeds the settling window.
- **Tracing overhead:** Set `TRACING_SAMPLING_PROBABILITY=0.05` (or `0.01`) and `KAFKA_OBSERVATION_ENABLED=false` during pure throughput benchmarks.
- **WSL2 / Docker Desktop memory:** Set a `memory=10GB` limit in `%USERPROFILE%\.wslconfig` and close unneeded host apps.
