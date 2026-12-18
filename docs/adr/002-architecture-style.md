# ADR-002: Modular Monolith with Event-Driven Evolution of Notifications and Reconciliation

- **Status:** Accepted
- **Date:** 2026-12-18
- **Owner:** Person 2 (Architecture & Documentation)

## Context

ADR-001 decided that post-payment side effects (notifications, fee/commission recording, reconciliation inputs) are handled asynchronously through RabbitMQ. It did not decide the overall shape of the system those pieces live in. PayLink is built by four people working in parallel, is deployed through a single `docker-compose.yml` (PostgreSQL, RabbitMQ, one Spring Boot `app`, and three mock billers), and has a target load of 100 payments/sec.

The functional areas are: payment processing, wallet, ledger, fees and commissions, biller integration (ElectroCo, AquaCo, TopUpNet adapters, catalog, callbacks), notifications, reconciliation, and admin statistics. They have very different needs:

1. **Money movement** (payment, wallet, ledger, fee calculation) must stay consistent. A wallet debit and its ledger entry must succeed or fail together.
2. **Notifications and Reconciliation** are tolerant of delay, depend on external providers or files (SMS/Push/Email providers, biller settlement files), and need retries (FR-22, FR-23, FR-26, Hard Case 5, Hard Case 7).
3. **Biller integrations** change independently. The ElectroCo v2 change (new field names, piasters, request signing) was absorbed entirely inside the ElectroCo adapter package, which shows that clear module boundaries already work for this team.

## Options Considered

### Option 1: Microservices (one deployable per functional area)

Each area (payments, wallet, ledger, fees, billers, notifications, reconciliation) is a separate Spring Boot service with its own database.

- **Pros:** Independent scaling and deployment; strongest isolation between teams and failure domains.
- **Cons:**
  - A payment would span several services and databases, so a wallet debit plus ledger entry needs distributed transactions or sagas with compensation.
  - Many more containers, pipelines, and network failure modes to build and debug for a four-person team.
  - The expected load (100 payments/sec) does not require independent scaling of every area.

### Option 2: Modular Monolith, All Synchronous and In-Process

One Spring Boot application split into modules (packages) that call each other directly, including notifications and reconciliation.

- **Pros:** Simplest to build and run; one transaction covers everything; no broker.
- **Cons:** Re-creates the problems ADR-001 rejected: provider outages and retries slow down or fail payments, and every new post-payment consumer requires changing the payment code.

### Option 3: Modular Monolith with In-Process Events Only (Spring `ApplicationEvent`)

Same modular structure, but Notifications and Reconciliation subscribe to in-memory events inside the same JVM.

- **Pros:** Decouples producer from consumers without running a broker.
- **Cons:** Events are lost if the application crashes or restarts; no durable queue or broker-level retry; consumers cannot be moved to a separate process later without redesigning the messaging.

### Option 4: Modular Monolith, Evolving Notifications and Reconciliation to Event-Driven via RabbitMQ (Chosen)

One deployable application with enforced module boundaries. The money path stays synchronous in one database transaction. Notifications and Reconciliation (and admin statistics) are decoupled behind durable RabbitMQ queues, as decided in ADR-001, so they can later be extracted into separate services without changing the producers.

- **Pros:**
  - Keeps strong consistency where it matters (wallet, ledger, fee calculation) without distributed transactions.
  - Gives Notifications and Reconciliation durable, retryable, replayable delivery (Hard Case 5, Hard Case 7).
  - Matches the current deployment (`db`, `rabbitmq`, `app`) and the team size; no extra services to operate.
  - The queue contract is a stable seam: extraction later only means running the same consumers elsewhere.
- **Cons:**
  - Still a single scaling and release unit until extraction is needed.
  - Module boundaries require code review discipline or automated architecture checks to keep from eroding.
  - Notifications and Reconciliation are eventually consistent, mitigated by durable queues, retries, and nightly reconciliation.

## Decision

Adopt a **Modular Monolith** deployed as a single Spring Boot application (`app` in `docker-compose.yml`). Each functional area is a top-level module with a public interface; other modules must not use its internals (see ADR-003 for communication and data ownership).

Evolve **Notifications and Reconciliation** to event-driven processing through **RabbitMQ**, building on ADR-001:

1. **Now:** the consumers run inside the same application, listening on RabbitMQ queues.
2. **If needed later:** the same consumers can run as a separate container from the same codebase, or as an independent service, when there is a concrete trigger (independent scaling, a different release cadence, or a team ownership change).
3. The `PaymentEvent` contract is the stable boundary and must stay backward compatible so that step 2 requires no change to the producer.

Microservices are explicitly deferred; they are not needed at the current scale and would add distributed-transaction complexity to the money path.
