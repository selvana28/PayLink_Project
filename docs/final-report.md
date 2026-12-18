# PAYLINK

## Bill Payment & Digital Wallet Backend

### Phase 2 · Final Project Report

**Submission date:** 18 December 2026  
**Repository:** https://github.com/selvana28/PayLink_Project  
**Institution:** Cairo University, Faculty of Computers and Artificial Intelligence

## Team Members and Phase 2 Responsibilities

| Team member                   | Student ID | Phase 2 responsibility                                           |
| ----------------------------- | ---------: | ---------------------------------------------------------------- |
| Hend Abdelrahman Abdelmotaleb |   20240609 | Swagger/OpenAPI, JaCoCo coverage, Payment Tests, Design Patterns          |
| Malak Gamal Darder            |   20243084 | Final Git Tag                                          |
| Maryam Samy Abdelmoaty |   20242389 | CI/CD, deployment, performance, quality analysis and prompt log |
| Selvana GadEl-rab Engil       |   20242158 | Biller Integration Tests, Reconciliation Tests, ADRs, README and Final Report |

---

# 1. Executive Summary

PayLink is a Spring Boot backend for paying electricity, water, mobile and internet bills from digital wallets. It supports customer and agent accounts, wallet holds and ledger entries, biller catalogues, payment processing, biller-specific integrations, fees and commissions, notifications, refunds and reconciliation.

The implementation is structured as a **modular monolith**: one Spring Boot application with PostgreSQL as the relational data store. RabbitMQ provides asynchronous post-payment event delivery. Three mock billers (ElectroCo, AquaCo and TopUpNet) run as separate Docker Compose services, allowing the integration flows to be exercised locally without real external providers.

The verified test evidence currently available for the two supplied suites is **106 passing tests**: 70 Biller Integration tests and 36 Reconciliation tests, with zero failures, errors or skipped tests. The console captures show successful Maven builds on 18 December 2026. These are suite-specific results, not a claim that every test in the repository has been executed in one full CI run.

The final submission also includes measured coverage, measured load-test results and deployment-run evidence once the responsible team members add those results below. No unverified metrics are presented as measured results.

| Area               | Current evidence / status                                                                                              |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------- |
| Architecture       | Modular monolith, PostgreSQL, RabbitMQ and three mock billers documented in README and ADRs.                           |
| Biller integration | ElectroCo, AquaCo and TopUpNet adapters; 70/70 tests passed.                                                           |
| Reconciliation     | 36/36 tests passed.                                                                                                    |
| Design patterns    | Five patterns mapped from implemented code: Adapter, Factory, Strategy, State and Observer.                            |
| Coverage           | Student Brief target: above 70% line coverage on domain logic. Insert measured JaCoCo percentage in Section 4.         |
| Performance        | Target: 100 payments/second for 60 seconds. The repository contains a test plan; insert measured results in Section 6. |
| Deployment         | Docker Compose and a CI workflow exist; insert final deployment, health-check and rollback evidence in Section 5.      |

# 2. System Architecture

## 2.1 Architectural Style

PayLink uses a modular monolith for the core transactional system. Functional areas are separated into packages and services, while the application is deployed as one Spring Boot process. This keeps wallet, ledger and payment operations close enough to participate in database transactions. Notifications and reconciliation are evolved toward event-driven processing through RabbitMQ, reducing the amount of non-critical work performed in the payment request path.

## 2.2 Main Components

| Component          | Responsibility                                                                                                                     |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------- |
| Accounts & Wallet  | Customer/agent accounts, wallet balances, holds, top-ups and refunds; ledger entries provide the money-movement record.            |
| Biller Catalog     | Biller/service metadata, required subscriber fields, supported protocols and service configuration.                                |
| Payment Processing | Payment lifecycle, idempotency, orchestration, wallet holds, biller submission and outcome resolution.                             |
| Biller Integration | Common adapter contract with ElectroCo, AquaCo and TopUpNet implementations; handles protocol translation, timeouts and callbacks. |
| Fees & Commissions | Fixed, percentage and tiered fee calculations, promotions and agent commission.                                                    |
| Notifications      | Consumes payment events and creates SMS/Push notifications, with retry handling.                                                   |
| Reconciliation     | Compares PayLink payment records with settlement data and flags discrepancies for support review.                                  |
| Infrastructure     | PostgreSQL, RabbitMQ, Spring Boot app and three mock biller containers managed by Docker Compose.                                  |

## 2.3 Communication and Data Flow

- **Synchronous path:** payment orchestration calls wallet, fee and biller interfaces when it needs an immediate result.
- **Asynchronous path:** after a payment transaction commits, domain events are bridged to RabbitMQ; notification consumers process completed, failed and refunded payment events.
- **Reconciliation path:** settlement information is compared with stored payment state; differences are persisted as reconciliation items for review.
- **Data ownership:** ADR-003 establishes module-level ownership boundaries even though the modules share one PostgreSQL database.

## 2.4 Key Architectural Decisions

- **ADR-001:** selects RabbitMQ for asynchronous event delivery.
- **ADR-002:** selects a modular monolith over a full microservices split, retaining transactional consistency for money movement while allowing Notifications and Reconciliation to evolve independently.
- **ADR-003:** defines hybrid synchronous/asynchronous communication and explicit data ownership.

Each ADR compares alternatives and records trade-offs. Repository diagrams include use-case, domain-class, ER, payment-state, payment/refund sequence and biller-callback diagrams under `docs/design/`.

# 3. Design Pattern Catalogue

The five patterns below are mapped to implementation areas in the submitted source tree. Keep the final pattern notes aligned with the completed `docs/patterns.md`, including the final AI prompt, generated suggestion, critique and final-code reference for every pattern.

| Pattern                                       | Area                | Problem solved and implementation                                                                                                                                                                                                                        | Code location                                                                                                  |
| --------------------------------------------- | ------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| **Adapter**                                   | Biller Integration  | `BillerAdapter` defines a common contract; `ElectroCoAdapter`, `AquaCoAdapter` and `TopUpNetAdapter` translate each provider's protocol into shared PayLink results. This isolates protocol changes, including ElectroCo v2, from payment orchestration. | `src/main/java/com/paylnk/paylink/biller/integration/{api,electroco,aquaco,topupnet}`                          |
| **Factory**                                   | Biller Integration  | `BillerAdapterFactory` resolves an adapter from a biller code. Adding a supported biller can be done by registering another adapter rather than adding biller-specific construction logic to the payment flow.                                           | `src/main/java/com/paylnk/paylink/biller/integration/factory`                                                  |
| **Strategy**                                  | Fees & Commissions  | `FeeCalculationStrategy` is implemented by fixed, percentage and tiered strategies. `DefaultFeeCalculatorService` selects the strategy by `FeeType` and applies promotion rules without embedding all fee formulas in one conditional block.             | `src/main/java/com/paylnk/paylink/service/fee`                                                                 |
| **State / State-transition management**       | Payment lifecycle   | `PaymentStatus` defines legal transitions and `PaymentStateService` centralizes guarded state changes, transition records and audit records. Invalid or concurrent transitions are rejected rather than silently overwriting a newer state.              | `src/main/java/com/paylnk/paylink/domain/enums/PaymentStatus.java`; `service/payment/PaymentStateService.java` |
| **Observer / event-driven publish-subscribe** | Post-payment events | Payment domain events are observed after transaction commit, converted to `PaymentEvent` messages and published through RabbitMQ. `PaymentEventListener` consumes events independently to create channel-specific notifications.                         | `src/main/java/com/paylnk/paylink/listener`; messaging package                                                 |

## 3.1 Pattern Review Notes

- **Adapter:** the initial AI suggestion treated every AquaCo HTTP 500 as a failure. The team refined the mapping: a recognized SOAP business fault becomes a refusal, while an unclear server response remains `UNKNOWN`.
- **Factory:** adapter lookup is centralized and checks duplicate biller codes at startup, preventing ambiguous registrations.
- **Strategy:** separate fee strategies keep fee formulas independently testable and extensible.
- **State:** guarded database transitions and audit records protect the payment lifecycle from illegal or competing updates.
- **Observer:** publishing post-commit events prevents notification delivery from becoming part of the core payment transaction.

> **Pattern documentation:** Hend should ensure `docs/patterns.md` contains the full required evidence for all five patterns: problem, code before, AI prompt and answer, critique of unnecessary/risky output, final code and a folder-mapping table.

# 4. Testing and Verification

## 4.1 Verified Test Results

| Test suite                   | Tests run | Failures | Errors | Skipped | Build result           |
| ---------------------------- | --------: | -------: | -----: | ------: | ---------------------- |
| Biller Integration           |        70 |        0 |      0 |       0 | **BUILD SUCCESS**      |
| Reconciliation               |        36 |        0 |      0 |       0 | **BUILD SUCCESS**      |
| **Combined selected suites** |   **106** |    **0** |  **0** |   **0** | Both builds successful |

The Biller Integration console capture records 70 tests, zero failures, zero errors and zero skipped tests, with `BUILD SUCCESS` at **18:41:34 (+02:00) on 18 December 2026**. The Reconciliation capture records 36 tests, zero failures, zero errors and zero skipped tests, with `BUILD SUCCESS` at **18:40:09 (+02:00)** on the same date. Total execution times shown were 21.818 seconds and 5.358 seconds respectively.

## 4.2 Coverage

The Student Brief requires **more than 70% line coverage on domain logic**, measured in the pipeline. Hend is responsible for the JaCoCo configuration and coverage report; the CI workflow should publish the generated result.

- **Domain logic line coverage:** `[HEND: INSERT VERIFIED JACOCO DOMAIN-LOGIC LINE-COVERAGE PERCENTAGE AND REPORT/CI RUN REFERENCE]`
- **Required threshold:** Above 70% line coverage, as required by the Student Brief.

## 4.3 Hard-case Coverage

The project brief defines eight hard cases:

1. Duplicate payment requests.
2. A biller timeout leading to `UNKNOWN` while funds remain held.
3. AquaCo refusal.
4. Concurrent payments against one wallet.
5. Notification-provider outage.
6. Duplicate TopUpNet callback.
7. Settlement mismatch.
8. Adding a biller without changing existing modules.

The repository contains dedicated tests and supporting code for multiple cases, including duplicate requests, timeout/recovery, callback duplication, notification isolation, concurrency, reconciliation and adapter extensibility. The final CI test report should be used to confirm that all eight have automated coverage in the tagged submission.

## 4.4 Test-Driven Development Evidence

The prompt log documents a red-test refinement for AquaCo refusal handling (3 of 5 initial tests failed before the fault-code mapping was corrected), compiler feedback for an invalid multi-catch, exact-money parsing tests using `BigDecimal`, and a concurrency-safe duplicate-callback implementation using a unique constraint and a 10-thread test.

# 5. CI/CD and Local Deployment

## 5.1 Pipeline Represented in the Repository

The GitHub Actions workflow in `.github/workflows/ci.yml` runs on pushes and pull requests. It checks out the repository, configures Java 21, runs the Maven Wrapper with `verify` against a PostgreSQL service, validates the Docker Compose configuration, and builds the application and mock-biller Docker images.

| Pipeline stage         | Configured action                                                                                                     |
| ---------------------- | --------------------------------------------------------------------------------------------------------------------- |
| Checkout and runtime   | Checkout repository; configure Temurin Java 21 and Maven cache.                                                       |
| Database service       | Start PostgreSQL 16 with a readiness health check.                                                                    |
| Build and tests        | Run `./mvnw -B verify`.                                                                                               |
| Compose validation     | Run `docker compose config -q`.                                                                                       |
| Container images       | Build the PayLink application image and mock-billers image.                                                           |
| Coverage reporting     | JaCoCo/coverage reporting is assigned to Hend and must be included in the final workflow evidence.                |
| Main-branch deployment | Deployment to the local stack, health check and rollback are assigned to Maryam; attach the completed run evidence. |

## 5.2 Local Stack

The README describes a two-command local setup: clone the repository and run `docker compose up --build`. The Compose stack includes the Spring Boot app, PostgreSQL, RabbitMQ and the three mock billers. The app exposes an Actuator health endpoint at `/actuator/health`. The README also documents ports, local-development credentials, environment overrides and troubleshooting.

## 5.3 Deployment and Rollback Evidence

- **Successful main-branch deployment run:** `[MARYAM: INSERT WORKFLOW RUN LINK/ID AND DATE]`
- **Health-check result:** `[MARYAM: INSERT HEALTH-CHECK URL/RESULT FROM DEPLOYMENT]`
- **Rollback procedure and verification:** `[MARYAM: INSERT EXACT ROLLBACK COMMAND/PROCEDURE AND CONFIRMATION]`

## 5.4 Deployment Options Comparison

| Option                                               | Relative cost                                                                         | Scaling                                                                             | Operational risk / trade-off                                                                                           |
| ---------------------------------------------------- | ------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| Local Docker Compose (selected development baseline) | Low direct infrastructure cost; uses team hardware.                                   | Manual scaling; limited by the host machine.                                        | Simple and reproducible for a demo, but host availability and capacity are single points of failure.                   |
| Cloud virtual machine                                | Low-to-medium baseline cloud cost; instance, storage and network are billed.          | Vertical scaling is straightforward; horizontal scaling requires additional setup.  | Team manages OS, patching, runtime, monitoring, backups and recovery.                                                  |
| Managed container service                            | Medium-to-high platform cost depending on service, replicas and managed dependencies. | Best support for horizontal scaling, rolling updates and service-level autoscaling. | Less infrastructure administration, but more platform configuration, service dependencies and possible vendor lock-in. |

This comparison is qualitative and intended to satisfy the cost/scaling/risk decision framework. Maryam should replace relative cost bands with the selected providers and current estimated prices if the team has chosen specific cloud products.

# 6. Performance and Quality Attributes

## 6.1 Required Performance Target

The Student Brief sets a target of **100 payments per second sustained for one minute** against mock billers. The repository contains `docs/performance-test-100-rps.md` with a k6 workload plan:

- Constant arrival rate of 100 requests/second for 60 seconds (6,000 requests).
- A 50% ElectroCo / 30% TopUpNet / 20% AquaCo request mix.
- Unique idempotency keys.
- Target HTTP error rate below 1%.
- Target p95 response time below 2 seconds.

The plan is not evidence that the workload was executed. Insert the actual k6 output after execution.

| Performance metric | Required / planned value | Measured result                              |
| ------------------ | -----------------------: | -------------------------------------------- |
| Arrival rate       |      100 payments/second | `[MARYAM: INSERT ACHIEVED RPS]`            |
| Duration           |               60 seconds | `[MARYAM: INSERT ACTUAL DURATION]`         |
| Total requests     |                    6,000 | `[MARYAM: INSERT COMPLETED REQUEST COUNT]` |
| p95 latency        |           Below 2,000 ms | `[MARYAM: INSERT MEASURED P95]`            |
| HTTP failure rate  |                 Below 1% | `[MARYAM: INSERT MEASURED ERROR RATE]`     |

## 6.2 Availability and Resilience

The architecture isolates notification delivery from payment completion through asynchronous events. The `NotificationService` and listener flow support retries, with failed messages eventually marked undelivered. Biller adapters normalize provider-specific outcomes, and an outage or ambiguous response can be represented without treating every error as a confirmed failure. Reconciliation provides a later control for identifying differences between internal payment state and settlement records.

## 6.3 Modifiability

Biller-specific protocol details are isolated behind `BillerAdapter`. Fee calculation is delegated to `FeeCalculationStrategy` implementations. The ElectroCo v2 change record identifies changes within the ElectroCo adapter, its signer, configuration, mock server and related tests, while the shared adapter contract and other biller adapters remain unchanged.

## 6.4 Auditability and Correctness

`PaymentStateService` centralizes legal status transitions and records `PaymentTransition` and `AuditLog` entries. Wallet operations use ledger entries and exact decimal values (`BigDecimal`) rather than floating-point arithmetic. Duplicate callback handling uses a uniqueness constraint to avoid a check-then-insert race.

# 7. ElectroCo API v2 Change Request

The ElectroCo v2 change updates the biller integration to use new endpoint paths and field names, represent monetary amounts as integer piasters, and sign requests with HMAC-SHA256. The adapter converts between piasters and PayLink's `BigDecimal` pound amounts, rejecting values that cannot be represented as a whole piaster.

| Contract aspect             | Previous contract              | Implemented v2 contract                             |
| --------------------------- | ------------------------------ | --------------------------------------------------- |
| Paths                       | `/v1/inquiry`, `/v1/payments`  | `/v2/inquiry`, `/v2/payments`, `/v2/payments/{ref}` |
| Subscriber/reference fields | `meterNumber`, `reference`     | `meter_no`, `partner_ref`                           |
| Amounts                     | `amount` in pounds             | `amount_piasters` and `due_amount_piasters`         |
| Success response            | `status=PAID`, `transactionId` | `state=SETTLED`, `txn_id`                           |
| Security                    | No request signature           | `X-Timestamp` and `X-Signature` using HMAC-SHA256   |

## 7.1 Changed Files Recorded by the Project

- `ElectroCoAdapter.java`: v2 paths and fields, exact piaster conversion and request signing.
- `ElectroCoRequestSigner.java`: new HMAC-SHA256 signer.
- `application.properties`, `docker-compose.yml` and `.env.example`: signing-secret configuration.
- `ElectroCoMockServer.java` and `MockBillersMain.java`: v2 mock contract and signature verification.
- `ElectroCoAdapterTest.java` and `BillerAdapterFactoryTest.java`: updated and additional tests.

## 7.2 Unchanged Boundaries

The change record states that the `BillerAdapter` interface, shared request/result types, `BillerGateway`, `BillerAdapterFactory`, AquaCo and TopUpNet adapters, catalog, and callback code did not need v2-specific changes. This demonstrates that the protocol change is contained behind the ElectroCo adapter boundary.

The change record reports 34 tests passing after the change and a successful Maven build. The supplied dedicated Biller Integration run separately reports 70/70 passing tests.

# 8. AI-Assisted Development and Lessons Learned

The team used AI during requirements/design work, PlantUML diagram generation, adapter implementation, testing and messaging integration. The prompt log records both useful outputs and cases where the first answer required correction. The project brief assesses engineering judgement rather than accepting AI-generated output without review.

## 8.1 Evidence from Phase 2 Prompt Log

| Date   | Area                  | AI suggestion / issue                                                                                        | Team response                                                                                                       |
| ------ | --------------------- | ------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------- |
| 13 Dec | AquaCo adapter        | All HTTP 500 responses were initially treated as unclear failures.                                           | Fixed after red tests: parse SOAP fault codes; recognized business fault = `REFUSED`, unclear response = `UNKNOWN`. |
| 13 Dec | HTTP timeout handling | Suggested multi-catch included related exception types and did not compile.                                  | Fixed after compiler feedback: catch the broader `HttpTimeoutException` only.                                       |
| 13 Dec | Money parsing         | Suggested parsing monetary values as `double`.                                                               | Rejected: replaced with exact `BigDecimal` parsing and tests.                                                       |
| 13 Dec | Duplicate callback    | Suggested check-then-insert deduplication.                                                                   | Modified: unique constraint plus `INSERT ... ON CONFLICT DO NOTHING` and a 10-thread test.                          |
| 16 Dec | RabbitMQ integration  | Suggested a dependency that did not expose `RabbitTemplate` as expected in the selected Spring Boot version. | Fixed: use `spring-boot-starter-rabbitmq` and correct the missing test import.                                      |

## 8.2 Prompt-Log Metrics

The submitted Phase 2 prompt log contains five entries: three marked Fixed, one Rejected and one Modified. Four entries are explicitly labelled Fixed or Rejected. The brief asks for at least five new entries, including at least five AI suggestions rejected or fixed with reasons. The log therefore needs one more qualifying rejected/fixed example, or a final update that makes the qualifying count at least five, before the report can claim full compliance.

| Metric                    | Current repository snapshot |                                      Final update |
| ------------------------- | --------------------------: | ------------------------------------------------: |
| Phase 2 prompt entries    |                           5 | `[MARYAM: UPDATE AFTER FINAL PROMPT LOG EDITS]` |
| Fixed                     |                           3 |                  `[MARYAM: UPDATE FINAL COUNT]` |
| Rejected                  |                           1 |                  `[MARYAM: UPDATE FINAL COUNT]` |
| Modified                  |                           1 |                  `[MARYAM: UPDATE FINAL COUNT]` |
| Explicit Fixed + Rejected |                           4 |                  `[MARYAM: MUST BE AT LEAST 5]` |

## 8.3 Lessons Learned

- AI output must be checked against domain rules. AquaCo's HTTP 500 response can represent a business refusal, not only a technical outage.
- Compiler and failing-test feedback are valuable review tools; generated code is not accepted merely because it looks plausible.
- Financial values require exact decimal handling. Floating-point parsing is unsuitable for wallet and bill-payment amounts.
- Concurrency changes the correctness of apparently simple solutions. Duplicate callback protection must be atomic at the database boundary.
- Framework versions matter. Dependency recommendations must be verified against the actual Spring Boot version and compiled project.

# 9. Team Contributions

| Member                        | Contribution areas                                                                                                                                                                              |
| ----------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Hend Abdelrahman Abdelmotaleb | Swagger/OpenAPI documentation; JaCoCo and coverage reporting; Payment Tests; five-pattern catalogue and pattern review.                                                                         |
| Selvana GadEl-rab Engil       | Biller Integration Tests; Reconciliation Tests; ADR-001/002/003; README; final report preparation.                                                                                              |
| Maryam Samy Abdelmoaty | CI/CD; Notifications, RabbitMQ and related tests; Docker/Compose; deployment instructions; health check and rollback; k6 performance test; deployment comparison; quality analysis; prompt log. |
| Malak Gamal Darder            | Final Git tag and tagged submission version.                                                                                                                                                    |

The Phase 2 responsibility mapping above is the team's final allocation supplied for this report. The Student Brief requires the report to identify who led each area because roles rotate between phases.

# 10. Conclusion

PayLink demonstrates a modular bill-payment backend with wallet and ledger operations, multiple biller protocols, event-driven post-payment processing, and reconciliation. The strongest current verification evidence is the successful Biller Integration and Reconciliation test runs (106 tests combined, with no failures, errors or skips). The ADR set explains the architectural trade-offs, while the ElectroCo v2 change record demonstrates the value of isolating provider-specific protocol changes.

Before producing the final tagged submission, the team must attach the measured JaCoCo domain-logic coverage, actual k6 performance results, deployment and health-check evidence, rollback verification, and the final prompt-log counts. The final pattern catalogue and OpenAPI output should also be present in the repository and match the submitted report.

## Appendix A. Final Evidence Checklist

| Owner                 | Final evidence to insert / verify                                                                                                                                                               |
| --------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Hend Abdelrahman Abdelmotaleb** | OpenAPI/Swagger output or endpoint; JaCoCo domain-logic line coverage percentage and report; final five-pattern notes with AI critique; payment test result.                                    |
| **Maryam Samy Abdelmoaty**   | Final CI run link; Docker image build and local deployment evidence; health-check result; rollback procedure and test; k6 result metrics; cloud comparison details; updated prompt-log metrics. |
| **Malak Gamal Darder**  | Final Git tag name and commit SHA.                                                                                                                                                              |

---

**End of Report**