# ADR-003: Module Communication (Sync vs Async) and Data Ownership

- **Status:** Accepted
- **Date:** 2026-12-18
- **Owner:** Person 2 (Architecture & Documentation)

## Context

ADR-002 chose a modular monolith with a single PostgreSQL database (`db` in `docker-compose.yml`) and RabbitMQ for post-payment events (ADR-001). Two design questions govern parallel development across the team:

1. **How do modules talk to each other?** A payment needs an immediate answer from some modules (wallet balance, fee amount, biller result) but only needs to _notify_ others (notifications, reconciliation, statistics).
2. **Who owns which data?** With one database, any module can technically read any table. Without rules, hidden coupling appears and a change in one module (for example a column rename) breaks another. The ElectroCo v2 change stayed inside its adapter package because the rest of the system only saw the `BillerAdapter` interface; we apply the same boundary discipline to data.

## Options Considered

### Option 1: Shared Database with Direct Cross-Module Access, Everything Synchronous

Modules call each other's services and repositories freely and read or join each other's tables directly.

- **Pros:** Fastest to build; simple joins for reports and admin statistics; one consistent transaction.
- **Cons:**
  - Hidden coupling: any schema change can break other modules without a compile error.
  - Ownership is unclear, causing merge conflicts during parallel work.
  - Slow external work (SMS providers, a 2-4 second AquaCo call) ends up inside payment requests.
  - Notifications and Reconciliation cannot be extracted later (see ADR-002).

### Option 2: Hybrid Communication with Strict Table Ownership (Chosen)

Use **synchronous calls through public module interfaces** when the caller needs the result now, and **asynchronous events** when the caller only announces that something happened. Each module exclusively owns its tables; other modules never read or write them directly.

- **Pros:**
  - Strong consistency for money movement, fast and resilient post-payment processing.
  - Schema changes are local to the owning module; modules can be tested and replaced independently.
  - Keeps extraction of Notifications and Reconciliation possible (ADR-002).
- **Cons:**
  - Reports and statistics cannot simply join across modules; they maintain their own tables fed by events or query through public interfaces.
  - Events are delivered at least once, so consumers must be idempotent.
  - Requires review discipline to keep boundaries intact.

### Option 3: Fully Asynchronous (All Interactions as Events, Sagas for Money Movement)

Even wallet debits, ledger entries, and biller calls are triggered by events, with compensating actions on failure.

- **Pros:** Maximum decoupling; each module reacts independently.
- **Cons:**
  - Money movement becomes eventually consistent and needs compensation logic for every failure path.
  - The API cannot return an immediate, reliable result (balance check, biller response).
  - Higher complexity and testing cost than justified at 100 payments/sec.

## Decision

Adopt **Option 2: hybrid communication with strict data ownership**.

### Communication rules

| Interaction                               | Style                                                                                                       | Reason                                                                               |
| ----------------------------------------- | ----------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| Payment to Wallet (debit/credit)          | Synchronous, same local transaction                                                                         | Must be atomic with the payment state                                                |
| Payment to Ledger (entries)               | Synchronous, same local transaction                                                                         | Must match the wallet movement exactly                                               |
| Payment to Fees (fee calculation)         | Synchronous                                                                                                 | The fee is part of the amount charged to the customer                                |
| Payment to Biller (inquiry, payment)      | Synchronous request/response through `BillerGateway` / `BillerAdapter`                                      | The result is needed to finish the payment; adapters hide each biller's contract     |
| Biller callback (TopUpNet) to Payment     | Inbound HTTP handled by the Biller module, then a synchronous call to the Payment module's public interface | The callback finalizes a pending payment                                             |
| Payment to Notifications                  | Asynchronous event (`PaymentEvent`, RabbitMQ)                                                               | Provider outages and retries must not affect payments (Hard Case 5)                  |
| Payment to Fee/commission recording       | Asynchronous event                                                                                          | Secondary workflow per ADR-001                                                       |
| Payment to Reconciliation and Admin Stats | Asynchronous event                                                                                          | Eventual consistency is acceptable; nightly reconciliation verifies it (Hard Case 7) |

Further rules:

1. Events are published only **after** the payment state change is committed.
2. Events carry identifiers plus the fields consumers need (for example payment id, status, amount, biller, timestamp), so consumers do not need to call back into the Payment module.
3. Consumers are **idempotent** (safe to process the same event twice) and retry on failure; notifications give up after 3 attempts and are marked `UNDELIVERED`, as in ADR-001.
4. Money crosses module boundaries as `BigDecimal` pounds; conversions such as piasters stay inside the adapter class that needs them.

### Data ownership

| Module                         | Owns (logical data)                                              | Owner    |
| ------------------------------ | ---------------------------------------------------------------- | -------- |
| Users, agents, authentication  | Accounts, agent records, credentials                             | Person 1 |
| Payment Processing             | Payments, payment status history                                 | Person 1 |
| Wallet                         | Wallets and balances                                             | Person 1 |
| Ledger                         | Ledger entries                                                   | Person 1 |
| Biller Integration and Catalog | Biller/service catalog, biller callback records                  | Person 3 |
| Fees and Commissions           | Fee rules, recorded fees, agent commissions                      | Person 4 |
| Notifications                  | Notification records, delivery attempts, `UNDELIVERED` status    | Person 4 |
| Reconciliation                 | Imported settlement files, reconciliation results, discrepancies | Person 4 |
| Admin Statistics               | Daily statistics aggregates                                      | Person 4 |

Ownership rules:

1. Only the owning module reads or writes its tables. Other modules use its public interface or consume its events.
2. No cross-module foreign keys or joins. Modules reference each other by identifier only (for example a payment id).
3. Schema changes to a table are made by its owner. Changes that affect a public interface or an event contract must be communicated to the team before merging.
4. Reconciliation and Admin Statistics keep their own tables, fed by events. Where Reconciliation needs the authoritative payment status for its nightly run, it queries the Payment module through a read-only interface instead of reading its tables directly.
