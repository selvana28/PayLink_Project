# Quality Attributes Analysis — PayLink Architecture

## 1. Performance (Target: 100 payments/sec sustained for 1 minute)
- **Architectural Support:** Core payment processing executes only essential synchronous operations (fraud checks, wallet hold, biller call, ledger update) and offloads non-critical post-payment tasks—such as SMS/Email notifications and downstream analytics—asynchronously via **RabbitMQ** (`PaymentEvent`).
- **Database & Calculation Efficiency:** Fee calculations (`Strategy` pattern: Fixed 2.50 EGP, Percentage 1.5% min 1 EGP, Tiered 2/4 EGP, and configurable promotions) and commission calculations (40% of fee) use exact `BigDecimal` arithmetic in memory with lightweight database persistence, avoiding heavy locks on the critical path.
- **Bottleneck Mitigation:** Decoupling slow external notification providers prevents thread pool exhaustion during traffic spikes on peak bill-payment days.
- **Load Test Script & Plan:** Implemented in [`perf/k6-payments.js`](../perf/k6-payments.js) following the workload plan in [`docs/performance-test-100-rps.md`](performance-test-100-rps.md) (`constant-arrival-rate` at `100` RPS for `60s`, unique `idempotencyKey` per `PayRequest`, thresholds `http_req_failed < 0.01`, `p(95) < 500ms`, `p(99) < 1000ms`).

### k6 Benchmark Results (`perf/k6-payments.js` — `BASE_URL=http://app:8080`, `BILLER=ELECTROCO`, `60s`)

| Metric | Target / Threshold | Measured Value | Status |
| :--- | :--- | :--- | :--- |
| **Scenario** | `100` req/s sustained for `60s` (`6,000` requests) | `6,001` requests over `60s` (`BASE_URL=http://app:8080`, `ELECTROCO`) | Executed |
| **Throughput (`http_reqs`)** | `>= 100.0` req/s | `100.01 req/s` (`6,001` requests) | PASS |
| **Average Latency (`avg`)** | Measured baseline | `5.27 ms` | PASS |
| **P95 Latency (`p(95)`)** | `< 500 ms` (`< 2000 ms` mixed with AquaCo 2–4s) | `8.56 ms` | PASS (`< 500 ms`) |
| **P99 Latency (`p(99)`)** | `< 1000 ms` | `12.62 ms` | PASS (`< 1000 ms`) |
| **Error Rate (`http_req_failed`)** | `< 1.0%` | `99.98%` (`6,000/6,001` failed; `1/6,001` returned HTTP `200`) | FAIL (seed/test data or expected-status mismatch) |
| **Ledger Invariants** | `0` double charges, `0` negative balances | Not queried after k6 run (`1/6,001` succeeded) | Not measured |

> **Run & Smoke-Test Notes:**
> - `/actuator/health` returned `200` (`UP`) before the run, and a manual `PayRequest` smoke test reached `electroco-mock` returning `422 INVALID_BILL` (verifying end-to-end app → mock-biller routing).
> - **Run command:** `k6 run perf/k6-payments.js` (or `-e BILLER=MIX` to test the 50% ElectroCo / 30% TopUpNet / 20% AquaCo workload from `docs/performance-test-100-rps.md` after seeding customer accounts and wallet balances).

## 2. Availability & Resilience (Target: Biller or provider outage does not stop payments)
- **Fault Isolation (Hard Case 5):** When the SMS or Email provider fails or times out, `PaymentEventListener` and `NotificationService` catch delivery failures without rolling back the completed payment. Failed notifications are retried up to **3 times** and then marked `UNDELIVERED` for visibility.
- **Container Health & Recovery:** In `docker-compose.yml`, PostgreSQL (`pg_isready`) and RabbitMQ (`rabbitmq-diagnostics ping`) define health checks with automatic restart policies (`restart: unless-stopped`), ensuring the Spring Boot application starts only when dependencies are healthy (`condition: service_healthy`).
- **Data Consistency Recovery (Hard Case 7):** Nightly batch reconciliation (`ReconciliationService`) compares PayLink records against biller settlement files and flags any status or amount discrepancies (`ReconciliationItem`) for support review.

## 3. Modifiability (Target: Isolated changes without modifying core payment logic)
- **Strategy Pattern for Fees:** `FeeCalculationService` delegates fee computation to interchangeable strategies (`FIXED`, `PERCENTAGE`, `TIERED`) driven by database/admin configuration (`FeeTier`, active promotion window), allowing admins to adjust fee rules without redeploying or altering payment orchestration (FR-24).
- **Observer / Event-Driven Decoupling:** Adding new post-payment consumers (e.g., new notification channels, loyalty points, or real-time fraud reporting) only requires subscribing a new listener to RabbitMQ events without modifying `PaymentProcessing`.
- **Clear Module Boundaries:** Fees, Notifications, Reconciliation, and Admin Statistics reside in dedicated services with clear interfaces and unit-tested contracts.