# Quality Attributes Analysis — PayLink Architecture

## 1. Performance (Target: 100 payments/sec sustained for 1 minute)
- **Architectural Support:** Core payment processing executes only essential synchronous operations (fraud checks, wallet hold, biller call, ledger update) and offloads non-critical post-payment tasks—such as SMS/Email notifications and downstream analytics—asynchronously via **RabbitMQ** (`PaymentOutcomeEvent`).
- **Database & Calculation Efficiency:** Fee calculations (`Strategy` pattern: Fixed 2.50 EGP, Percentage 1.5% min 1 EGP, Tiered 2/4 EGP, and configurable promotions) and commission calculations (40% of fee) use exact `BigDecimal` arithmetic in memory with lightweight database persistence, avoiding heavy locks on the critical path.
- **Bottleneck Mitigation:** Decoupling slow external notification providers prevents thread pool exhaustion during traffic spikes on peak bill-payment days.

## 2. Availability & Resilience (Target: Biller or provider outage does not stop payments)
- **Fault Isolation (Hard Case 5):** When the SMS or Email provider fails or times out, `PaymentEventListener` and `NotificationService` catch delivery failures without rolling back the completed payment. Failed notifications are retried up to **3 times** and then marked `UNDELIVERED` for visibility.
- **Container Health & Recovery:** In `docker-compose.yml`, PostgreSQL (`pg_isready`) and RabbitMQ (`rabbitmq-diagnostics ping`) define health checks with automatic restart policies (`restart: unless-stopped`), ensuring the Spring Boot application starts only when dependencies are healthy (`condition: service_healthy`).
- **Data Consistency Recovery (Hard Case 7):** Nightly batch reconciliation (`ReconciliationService`) compares PayLink records against biller settlement files and flags any status or amount discrepancies (`ReconciliationItem`) for support review.

## 3. Modifiability (Target: Isolated changes without modifying core payment logic)
- **Strategy Pattern for Fees:** `FeeCalculationService` delegates fee computation to interchangeable strategies (`FIXED`, `PERCENTAGE`, `TIERED`) driven by database/admin configuration (`FeeTier`, active promotion window), allowing admins to adjust fee rules without redeploying or altering payment orchestration (FR-24).
- **Observer / Event-Driven Decoupling:** Adding new post-payment consumers (e.g., new notification channels, loyalty points, or real-time fraud reporting) only requires subscribing a new listener to RabbitMQ events without modifying `PaymentProcessing`.
- **Clear Module Boundaries:** Fees, Notifications, Reconciliation, and Admin Statistics reside in dedicated services with clear interfaces and unit-tested contracts.