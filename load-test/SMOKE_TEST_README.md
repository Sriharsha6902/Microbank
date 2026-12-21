# Running the MicroBank Smoke Test (`smoke` profile)

This guide walks through running the **50 req/sec smoke test** on Windows 11 (PowerShell, 16 GB RAM) to verify end-to-end authentication, transfers, Kafka eventual consistency, `BigDecimal` invariants, and `X-Correlation-Id` / W3C `traceparent` propagation.

For architecture background and the 1,000 req/sec `target` profile, see [README.md](./README.md).

## Smoke Profile Defaults

| Setting | Value |
|---|---|
| Target RPS | `50` req/sec |
| Ramp-up | `3` seconds |
| Sustain duration | `15` seconds |
| Seeded accounts | `10` (`100000.0000` initial balance each) |
| Hot accounts | `2` (`50%` traffic bias for contention) |
| Mix | `40%` balance reads, `60%` transfers (`10%` duplicate `Idempotency-Key` replays) |
| Kafka settling window | `30` seconds |
| Request timeout | `5000` ms |
| Transfer mode | `transaction` (`POST /transaction/transfer`) |
| Trace flag | `01` (sampled for Zipkin verification) |

## Prerequisites

- Java 21 (on this machine: `C:\Users\Sriharsha\.jdks\graalvm-jdk-21.0.7`)
- Docker Desktop running (for the full-stack smoke test; unit tests need no Docker)
- Ports free on localhost: `5432`, `8080`–`8088`, `8500`, `9092`, `29092`, `9411`

Set `JAVA_HOME` in your PowerShell session:

```powershell
$env:JAVA_HOME = "C:\Users\Sriharsha\.jdks\graalvm-jdk-21.0.7"
```

## Option A: Dry Check Without Docker (Module Unit Tests)

Verifies the rate pacer, duplicate `Idempotency-Key` replay generator, `BigDecimal` invariant checker, and report writer against an in-memory mock server:

```powershell
.\gradlew.bat -p load-test test --no-daemon
```

## Option B: Full-Stack Smoke Test (Docker Compose)

### 1. Start the MicroBank Stack

From the repository root:

```powershell
docker compose up -d
```

> **Tip (16 GB RAM):** Close heavy host applications before starting all services. If you want to test with lighter tracing overhead, set `$env:TRACING_SAMPLING_PROBABILITY = "0.2"` before `docker compose up -d`.

### 2. Wait Until Core Services Are Healthy

```powershell
docker compose ps
```

Verify key health endpoints return `UP`:

```powershell
curl.exe -sf http://localhost:8080/actuator/health
curl.exe -sf http://localhost:8087/actuator/health
curl.exe -sf http://localhost:8081/actuator/health
curl.exe -sf http://localhost:8082/actuator/health
curl.exe -sf http://localhost:8085/actuator/health
curl.exe -sf http://localhost:9411/health
```

### 3. Run the `smoke` Profile

```powershell
.\gradlew.bat -p load-test run --no-daemon -Pargs="--profile smoke --base-url http://localhost:8080"
```

#### Useful Smoke Test Variations

- **Test the Saga Orchestrator path (`POST /saga/transfer`):**

```powershell
.\gradlew.bat -p load-test run --no-daemon -Pargs="--profile smoke --base-url http://localhost:8080 --transfer-mode saga"
```

- **Shorter sanity check (20 RPS for 10s):**

```powershell
.\gradlew.bat -p load-test run --no-daemon -Pargs="--profile smoke --base-url http://localhost:8080 --rps 20 --ramp-up 2 --duration 10 --accounts 6"
```

- **Reuse an existing JWT token instead of calling `/auth/register`:**

```powershell
.\gradlew.bat -p load-test run --no-daemon -Pargs="--profile smoke --base-url http://localhost:8080 --auth-token <JWT>"
```

### 4. Inspect Results

The runner prints a summary to the console and exits `0` only if **all 5 consistency invariants pass** (otherwise exits `1`). Detailed reports are written to:

- `load-test/build/reports/load-test-report.json`
- `load-test/build/reports/load-test-report.md`

Check:
1. `MONEY_CONSERVATION` — total balance across seeded accounts before == after.
2. `NO_NEGATIVE_BALANCES` — zero overdraft violations.
3. `IDEMPOTENCY` — per-account balances match unique committed `Idempotency-Key`s exactly.
4. `LEDGER_EVENTUAL_CONSISTENCY` — ledger entry delta == `2 * uniqueCommittedTransfers`.
5. `HEADER_PROPAGATION` — `X-Correlation-Id` echoed verbatim on every response.
6. **Zipkin traces:** Open `http://localhost:9411` and search for traces from `gateway-service` → `transaction-service` / `account-service` → Kafka consumers.

### 5. Stop the Stack

```powershell
docker compose down
```

(Add `-v` only if you want to wipe PostgreSQL data volumes.)

## Troubleshooting

- **`Connection refused` / `ERR_IO`:** Confirm `docker compose ps` shows healthy containers and wait a bit longer for Consul registration + config server bootstrap.
- **`Authentication failed`:** Check `auth-service` (`8087`) and `gateway-service` (`8080`) logs via `docker compose logs auth-service gateway-service`.
- **`LEDGER_EVENTUAL_CONSISTENCY` failed:** Kafka outbox relay or `ledger-service` may still be draining; re-run with `--settle-seconds 60` and inspect `docker compose logs ledger-service kafka`.
- **`409` / `422` responses under contention:** Expected occasionally on hot accounts with optimistic locking; only unique committed `2xx` transfers are counted toward consistency invariants.
- **High latency or low RPS on 16 GB RAM:** Lower `--rps` or set `TRACING_SAMPLING_PROBABILITY=0.1` and check Docker Desktop / WSL2 memory limits.
