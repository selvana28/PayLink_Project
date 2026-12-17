# ADR-001: Adoption of Event-Driven Architecture via RabbitMQ

- **Status:** Accepted
- **Date:** 2026-12-17
- **Owner:** Person 4 (Fees, Notifications & Reconciliation)

## Context
In PayLink, completing or updating a payment triggers secondary workflows:
1. Recording service fees and agent commissions (40% of the service fee).
2. Sending SMS, Push, and Email receipts with up to 3 retry attempts when a provider is unavailable (FR-22, FR-23, Hard Case 5).
3. Feeding data into daily settlement reconciliation and admin daily statistics (FR-26, FR-28, Hard Case 7).

Executing these side effects synchronously inside the main payment transaction would couple the core payment flow to external notification providers, increase response latency, and risk failing or slowing down payments under peak load (100 payments/sec).

## Options Considered

### Option 1: Synchronous Direct Calls inside Payment Processing
The payment service directly invokes `NotificationService`, fee/commission recording, and downstream handlers within the same HTTP request lifecycle.
- **Pros:** Simpler deployment (no message broker required); immediate consistency.
- **Cons:** Notification provider downtime or slowness directly degrades payment latency; retry loops block application threads; tight coupling makes adding new post-payment consumers harder.

### Option 2: Event-Driven Architecture using RabbitMQ (Chosen)
After persisting the payment state transition, PayLink publishes a `PaymentOutcomeEvent` to RabbitMQ. Dedicated consumers (`PaymentEventListener`) asynchronously handle notifications (with 3 retries before marking `UNDELIVERED`) and post-payment processing, while nightly reconciliation verifies final consistency against biller settlement files.
- **Pros:**
  - Keeps the core payment path fast and resilient to SMS/Email provider outages (Hard Case 5).
  - Decouples producers (`PaymentProcessing`) from consumers (`Notifications`, `Reconciliation`, `AdminStats`).
  - Supports horizontal consumer scaling and easier addition of future event subscribers.
- **Cons:**
  - Adds operational overhead of running and monitoring RabbitMQ in Docker Compose.
  - Introduces eventual consistency for post-payment side effects, mitigated by durable queues, retries, and nightly reconciliation (Hard Case 7).

## Decision
Adopt **Event-Driven Architecture via RabbitMQ** for asynchronous post-payment workflows (Notifications and Reconciliation integration), running as a containerized service in `docker-compose.yml` alongside PostgreSQL and the Spring Boot application.