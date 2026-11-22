# PayLink – Requirements Pack (Phase 1)

|---|---|
| **Course** | Advanced Data Structures – Year Work Project |
| **Phase** | 1 – Requirements, Design, DevOps Foundation |
| **Due date** | Wednesday 25 November 2026 |

---

## 1. Problem Summary

PayLink is an Egyptian bill-payment company, similar to Fawry or Vodafone Cash. Customers pay utility bills (electricity, water, mobile top-up, internet) from a digital wallet, either through the mobile app or through agents, who are small shops with a PayLink terminal. PayLink earns a small service fee on every payment and pays agents a commission.

Because PayLink holds customers' money in wallets, correctness is the main concern. A customer must never be charged twice, charged for a payment the biller never received, or left with a negative balance.

We are building the backend of this system. It must:

- Let customers top up a wallet, run a bill inquiry, see the fee and total, and pay.
- Move money safely through a ledger and a hold, so the customer's money is reserved first, the biller is called second, and the hold becomes a final charge only after the biller confirms.
- Integrate with billers that have different protocols and behaviours:
  - ElectroCo: REST/JSON, fast, immediate confirmation.
  - AquaCo: XML over HTTP, slow, different error codes.
  - TopUpNet: REST/JSON, asynchronous, confirms later through a callback.
  - NetCo (optional): daily batch CSV file.
- Follow a strict payment life cycle (Initiated → FundsHeld → SentToBiller → Completed / Failed / Unknown → Refunded / Rejected). A payment in `Unknown` is never refunded automatically.
- Apply fraud checks (daily limit, velocity, blocked account), fee and commission rules, notifications with retry, audit logging, and nightly reconciliation against biller settlement files.
- Be easy to extend: a new biller or a new API version of an existing biller must only touch the integration module and configuration.

All business numbers (limits, fees, timeouts, retries) are stored in configuration, never in code. All money uses exact decimal types, never floating point.

---

## 2. Stakeholders

| Stakeholder                                  | Role / interest in the system                                                                                                                        |
| -------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| Customer                                     | Registers, tops up the wallet, inquires about and pays bills, views balance and history, receives notifications. Wants fast, correct, safe payments. |
| Agent                                        | Operates a PayLink terminal, pays bills on behalf of customers, and earns commission (40% of the service fee).                                       |
| Admin                                        | Manages billers and services, fee and limit configuration, verification upgrades, and daily totals.                                                  |
| Support employee                             | Searches payments by reference, sees their full history, blocks and unblocks accounts, approves refunds, and reviews reconciliation differences.     |
| PayLink management                           | Wants a correct, extensible, and scalable system. Earns income from fees and carries financial risk.                                                 |
| Billers (ElectroCo, AquaCo, TopUpNet, NetCo) | Want to be paid correctly and quickly. Provide APIs, callbacks, and settlement files.                                                                |
| SMS / email / push providers                 | External services that deliver notifications and can be unavailable.                                                                                 |
| Regulators / auditors                        | Require traceability of every money movement and admin action.                                                                                       |
| Instructor and TAs                           | Evaluate the project and grade the tagged version.                                                                                                   |
| Development team                             | Builds, tests, and deploys the system, and maintains it through the change request (ElectroCo v2).                                                   |

---

## 3. Functional Requirements – User Stories

Priority uses MoSCoW (Must / Should / Could). Every user story is traced to the functional requirement (FR) it comes from and to the module that owns it.

**Modules:** AW = Accounts and Wallet · BC = Biller Catalog · PP = Payment Processing · BI = Biller Integration · FC = Fees and Commissions · NT = Notifications · FD = Fraud Checks · RC = Reconciliation.

### Accounts and Wallet

**US-1 – Register an account** (FR-1 · Must · AW)
As a customer, I want to register so that I get an account and a wallet.

- **Given** a visitor provides valid registration data, **when** they register, **then** a customer account is created with the verification level `BASIC` and a wallet with a zero balance.
- **Given** a visitor registers with a phone number that already exists, **when** they submit, **then** the system rejects the request with a clear error and creates nothing.

**US-2 – Upgrade a customer to verified** (FR-2 · Should · AW)
As an admin, I want to upgrade a customer to `VERIFIED` so that their limits are raised.

- **Given** a `BASIC` customer, **when** an admin upgrades them, **then** their level becomes `VERIFIED` and their daily limit becomes 30,000 EGP, read from configuration.
- **Given** the upgrade happens, **when** it completes, **then** an audit record is written with who, when, and why.

**US-3 – View wallet balance and history** (FR-3 · Must · AW)
As a customer, I want to see my available balance, held balance, and transaction history.

- **Given** a customer with ledger entries, **when** they open their wallet, **then** they see the available and held balances, each computed from the ledger.
- **Given** a customer has transactions, **when** they request history, **then** they see their own entries ordered by newest first, with type, amount, and date.
- **Given** a customer, **when** they request another customer's wallet, **then** access is denied.

**US-4 – Top up the wallet** (FR-4 · Must · AW)
As a customer, I want to top up my wallet with a simulated card or agent cash.

- **Given** a valid top-up request with a positive amount, **when** the top-up succeeds, **then** a credit ledger entry is created and the available balance increases by that amount.
- **Given** an amount that is zero, negative, or above the configured top-up maximum, **when** the customer submits it, **then** it is rejected and no ledger entry is created.
- **Given** the same idempotency key is sent twice for a top-up, **when** the second request arrives, **then** the wallet is credited only once.

**US-5 – Ledger-based balances** (FR-5 · Must · AW)
As PayLink, I want every balance change to create a ledger entry so that balances are always provable.

- **Given** any money movement (top-up, hold, release, charge, fee income, commission, refund), **when** it happens, **then** one or more ledger entries are written and the balance is never updated directly.
- **Given** a wallet, **when** its balance is computed, **then** it equals the sum of its ledger entries.
- **Given** concurrent operations, **when** they complete, **then** the balance is never negative.

### Biller Catalog

**US-6 – Manage billers and services** (FR-6 · Must · BC)
As an admin, I want to add, edit, and disable billers and services.

- **Given** valid biller and service data, **when** the admin adds it, **then** it appears in the catalog with its input fields, min/max amount, and status `ACTIVE`.
- **Given** an existing biller, **when** the admin edits or disables it, **then** the change is saved, and a disabled biller cannot receive new payments.
- **Given** any change, **when** it is saved, **then** it is written to the audit log.
- **Given** a new biller is configured (hard case 8), **when** it is added, **then** no existing module has to change.

**US-7 – List billers and required input fields** (FR-7 · Must · BC)
As a customer, I want to see the active billers and the fields each requires.

- **Given** active billers exist, **when** a customer requests the catalog, **then** only `ACTIVE` billers and services are returned, each with its required input fields (for example meter number, phone number).
- **Given** a disabled biller, **when** the catalog is listed, **then** it is not shown.

### Payment Processing

**US-8 – Bill inquiry with fee and total** (FR-8 · Must · PP, BI, FC)
As a customer, I want to run a bill inquiry and see the amount, fee, and total before paying.

- **Given** valid input fields for an active service, **when** the customer runs an inquiry, **then** the system asks the biller and returns the bill amount, the service fee, and the total (amount + fee).
- **Given** the biller does not recognise the input (for example an unknown meter number), **when** the inquiry runs, **then** the customer receives a clear error and no payment is created.
- **Given** the service is NetCo (no live inquiry), **when** the customer requests an inquiry, **then** the system states that no live inquiry is available.

**US-9 – Pay a bill from the wallet** (FR-9 · Must · PP)
As a customer, I want to pay a bill from my wallet.

- **Given** a successful inquiry and a wallet balance that covers the total, **when** the customer pays, **then** the payment goes through the steps of the payment flow (limits and fraud checks, hold, biller call, confirmation) and ends `Completed`.
- **Given** the biller confirms, **when** the payment completes, **then** the hold becomes a final charge, the fee income is credited to PayLink, and a receipt reference is returned.
- **Given** the wallet cannot cover the total, **when** the customer pays, **then** the payment becomes `Rejected` with reason "insufficient funds" and nothing is held.
- **Given** two payments from the same wallet arrive at the same moment and the balance covers only one (hard case 4), **when** both are processed, **then** one succeeds, the other is `Rejected`, and the balance never goes negative.

**US-10 – Idempotent payment requests** (FR-10 · Must · PP)
As a customer, I want a repeated request with the same idempotency key to return the original result so that I am never charged twice.

- **Given** a payment was already processed with key K, **when** the same request is sent again with key K (hard case 1), **then** no new payment is created, the wallet is charged once, and the original result is returned.
- **Given** key K is reused with a different payload, **when** the request arrives, **then** it is rejected with a conflict error.

**US-11 – Enforced payment life cycle** (FR-11 · Must · PP)
As PayLink, I want every payment to follow the allowed life cycle and no other transitions.

- **Given** a payment in any state, **when** a transition is requested, **then** only the transitions of section 2.5 of the brief are accepted: Initiated→FundsHeld, Initiated→Rejected, FundsHeld→SentToBiller, SentToBiller→Completed/Failed/Unknown, Unknown→Completed/Failed, Failed→Refunded.
- **Given** a payment in `Completed`, `Rejected`, or `Refunded`, **when** any transition is requested, **then** it is refused.
- **Given** a payment is in `Unknown`, **when** any process runs, **then** it is never refunded automatically.
- **Given** every transition, **when** it occurs, **then** it is recorded with timestamp and reason.

**US-12 – Hold funds and release on failure** (FR-12 · Must · AW, PP)
As a customer, I want my money held before the biller is called and released if the payment fails.

- **Given** fraud checks pass and funds are sufficient, **when** the payment moves to `FundsHeld`, **then** the total moves from available balance to held balance through ledger entries.
- **Given** the biller refuses (hard case 3, AquaCo error), **when** the payment becomes `Failed`, **then** the hold is released to the wallet, the payment becomes `Refunded`, and the customer receives an SMS with a clear reason.
- **Given** a payment in `Unknown`, **when** time passes, **then** the hold stays in place.

**US-13 – Handle biller timeouts** (FR-13 · Must · PP, BI)
As a customer, I want a payment that times out to be handled safely.

- **Given** a live biller does not answer within 10 seconds (hard case 2, ElectroCo takes 12 seconds), **when** the timeout expires, **then** the payment becomes `Unknown`, the customer is told it is being processed, and the money stays held.
- **Given** a payment is `Unknown`, **when** the retry rules run, **then** it is re-queried after 1, 5, and 15 minutes.
- **Given** the biller confirms during a retry, **when** the answer arrives, **then** the payment becomes `Completed`. If the biller refuses or finds no payment, it becomes `Failed` and is then refunded.
- **Given** all 3 retries are used without a result, **when** the last retry ends, **then** the payment waits for reconciliation.

**US-14 – Asynchronous callbacks with duplicate protection** (FR-14 · Must · BI)
As PayLink, I want to accept TopUpNet callbacks and ignore duplicates.

- **Given** TopUpNet replies "accepted", **when** the reply arrives, **then** the payment stays `SentToBiller` until the callback.
- **Given** a callback with "success" arrives, **when** it is processed, **then** the payment becomes `Completed`.
- **Given** the same "success" callback arrives twice (hard case 6), **when** the second one arrives, **then** the payment completes only once and the duplicate is ignored and logged.
- **Given** a callback with "failed", **when** it is processed, **then** the payment becomes `Failed` and the hold is released.

**US-15 – Support multiple billers with different formats** (FR-15 · Must · BI)
As PayLink, I want at least three billers with different protocols behind one common interface.

- **Given** ElectroCo, AquaCo, and TopUpNet mock servers, **when** a payment is made to each, **then** it works through its own adapter and the rest of the system sees one common interface.
- **Given** one biller is down, **when** payments are made to the other billers, **then** they are not affected (resilience).
- **Given** a mock biller is configured to fail on purpose (slow, error, duplicate callback), **when** a test runs, **then** the system behaves as the hard cases require.

### Fees and Commissions

**US-16 – Calculate fees by rule** (FR-16 · Must · FC)
As PayLink, I want fees calculated by the configured rules, including the promotion period.

- **Given** an electricity or water payment, **when** the fee is calculated, **then** it is 2.50 EGP.
- **Given** a mobile top-up, **when** the fee is calculated, **then** it is 1.5% of the amount with a minimum of 1 EGP.
- **Given** an internet payment, **when** the fee is calculated, **then** it is 2 EGP up to and including 200 EGP, and 4 EGP above.
- **Given** a promotion period is active for the chosen biller, **when** the fee is calculated, **then** the fee is 0. Outside the period, the normal fee applies.
- **Given** any calculation, **when** it runs, **then** it uses exact decimal arithmetic.

**US-17 – Agent pays on behalf of a customer** (FR-17 · Should · PP, FC)
As an agent, I want to pay a bill on behalf of a customer and earn commission.

- **Given** an authenticated agent and a customer, **when** the agent submits a payment, **then** the payment is linked to the agent and follows the same life cycle and checks.
- **Given** the payment completes, **when** the commission is applied, **then** 40% of the service fee is credited to the agent's wallet through a ledger entry.
- **Given** the payment fails or the fee is 0, **when** it finishes, **then** no commission is paid.

### Fraud Checks

**US-18 – Enforce payment limits** (FR-18 · Must · FD)
As PayLink, I want payments above the single-payment limit or the daily limit rejected with a clear reason.

- **Given** a payment below 5 EGP or above 10,000 EGP, **when** it is submitted, **then** it is `Rejected` with the reason "amount out of range".
- **Given** a `BASIC` account whose payments today plus the new payment exceed 5,000 EGP (30,000 EGP for `VERIFIED`), **when** it is submitted, **then** it is `Rejected` with the reason "daily limit exceeded".
- **Given** the limits are changed in configuration, **when** the next payment is checked, **then** the new values apply.

**US-19 – Velocity rule** (FR-19 · Should · FD)
As PayLink, I want an account that makes more than 5 payments in 60 seconds blocked for 10 minutes.

- **Given** an account makes a 6th payment within 60 seconds, **when** it is submitted, **then** it is rejected and the account is blocked for 10 minutes.
- **Given** the account is blocked by velocity, **when** a new payment arrives within the 10 minutes, **then** it is `Rejected`. After 10 minutes, payments are accepted again.

### Support and Administration

**US-20 – Search a payment by reference** (FR-20 · Must · PP)
As a support employee, I want to search a payment by its reference and see its full history.

- **Given** a valid payment reference, **when** support searches, **then** the payment details and all state transitions with timestamps, ledger entries, and notifications are shown.
- **Given** an unknown reference, **when** support searches, **then** a "not found" result is returned.
- **Given** a user without the support role, **when** they try to search, **then** access is denied.

**US-21 – Block and unblock an account** (FR-21 · Should · AW, FD)
As a support employee, I want to block and unblock a customer account.

- **Given** an active account, **when** support blocks it, **then** its new payments are rejected with the reason "account blocked".
- **Given** a blocked account, **when** support unblocks it, **then** payments are accepted again.
- **Given** a block or unblock, **when** it happens, **then** it is written to the audit log with the support employee's identity and the reason.

### Notifications

**US-22 – Notify on completion and failure** (FR-22 · Must · NT)
As a customer, I want an SMS and a push message when my payment completes or fails.

- **Given** a payment becomes `Completed`, **when** the event occurs, **then** an SMS and a push message are sent using a message template.
- **Given** a payment becomes `Failed`, **when** the event occurs, **then** an SMS with a clear reason is sent.
- **Given** the notification provider is down (hard case 5), **when** a payment completes, **then** the payment still completes and the notification is retried.

**US-23 – Notification retry** (FR-23 · Should · NT)
As PayLink, I want failed notifications retried 3 times and then marked undelivered.

- **Given** an SMS or email fails, **when** the failure is detected, **then** it is retried up to 3 times.
- **Given** the third retry also fails, **when** it ends, **then** the notification is marked `UNDELIVERED` and logged.
- **Given** a retry succeeds, **when** it is delivered, **then** no further retries are made.

**US-24 – Edit fee and limit values without redeploying** (FR-24 · Should · FC, AW)
As an admin, I want to edit fee and limit values without redeploying.

- **Given** an admin changes a fee or limit value, **when** it is saved, **then** new payments use the new value without restarting or redeploying the system.
- **Given** an invalid value (negative, or minimum greater than maximum), **when** it is submitted, **then** it is rejected.
- **Given** any change, **when** it is saved, **then** it is written to the audit log with the old and new values.

### Audit and Reconciliation

**US-25 – Audit log** (FR-25 · Must · all modules)
As an auditor, I want every money movement and admin action written to an audit log.

- **Given** any money movement or admin action, **when** it happens, **then** an audit record is stored with who, when, what, and why.
- **Given** an audit record, **when** it is stored, **then** it cannot be edited or deleted through the application.
- **Given** a payment, **when** support views its history, **then** every ledger movement of that payment has a matching audit record.

**US-26 – Daily reconciliation report** (FR-26 · Should · RC)
As a support employee, I want a daily reconciliation report from a biller's settlement file.

- **Given** a settlement file, **when** reconciliation runs, **then** each biller payment is compared with PayLink's own record by reference and amount.
- **Given** a payment that the file lists but PayLink has as `Failed` (hard case 7), **when** reconciliation runs, **then** the difference is flagged in the report for support review.
- **Given** a payment in `Unknown` that appears (or does not appear) in the file, **when** reconciliation runs, **then** it moves to `Completed` (or `Failed`) as the life cycle allows.
- **Given** all records match, **when** the report is produced, **then** it shows zero differences.

**US-27 – Refund of a completed payment** (FR-27 · Could · PP, AW)
As a customer, I want to request a refund of a completed payment, which support approves.

- **Given** a completed payment, **when** the customer requests a refund, **then** a refund request is created with status `PENDING`.
- **Given** a pending request, **when** support approves it, **then** the amount is returned to the wallet through ledger entries and the action is audited.
- **Given** a pending request, **when** support rejects it, **then** no money moves and the customer is notified.

**US-28 – Admin daily totals** (FR-28 · Could · PP, FC)
As an admin, I want to see daily totals of payments, fees earned, commissions paid, and failures per biller.

- **Given** payments exist for a day, **when** the admin requests the totals, **then** the number and value of payments, fees earned, commissions paid, and failures per biller are shown.
- **Given** a day without payments, **when** the admin requests the totals, **then** all values are zero.

### Traceability: Hard Cases to User Stories

| Hard case (brief §2.7)                               | Covered by   |
| ---------------------------------------------------- | ------------ |
| 1 – Same payment sent twice                          | US-10        |
| 2 – ElectroCo takes 12 seconds                       | US-13        |
| 3 – AquaCo refuses with an error code                | US-12        |
| 4 – Two simultaneous payments, balance covers one    | US-5, US-9   |
| 5 – SMS provider down                                | US-22, US-23 |
| 6 – Duplicate TopUpNet callback                      | US-14        |
| 7 – Settlement lists a payment PayLink has as Failed | US-26        |
| 8 – New biller added                                 | US-6, US-15  |

---

## 4. Non-Functional Requirements

Each requirement has a measurable target and a way to measure it. The tests or reports must show the number.

| ID    | Quality         | Requirement (measurable target)                                                                                                | How it is measured                                                                                                                                                                                                                       | Priority |
| ----- | --------------- | ------------------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| NFR-1 | Correctness     | Zero double charges and zero negative balances in the concurrency and duplicate-request tests.                                 | Automated tests for hard cases 1, 4, and 6, with repeated concurrent runs (for example 100 parallel payments on one wallet). A check query confirms that no wallet has a negative balance and that every idempotency key has one charge. | Must     |
| NFR-2 | Performance     | At least 100 payments per second sustained for 1 minute against the mock billers.                                              | Load test with the mock billers. Report shows throughput and p95 latency.                                                                                                                                                                | Must     |
| NFR-3 | Resilience      | A biller outage does not stop payments to other billers.                                                                       | Test: stop one mock biller, then run payments to the other billers. 100% of them must still reach the expected state.                                                                                                                    | Must     |
| NFR-4 | Modifiability   | Adding a biller (or a new API version) touches only the Biller Integration module and configuration.                           | Change request check: the list of changed files shows no change outside the integration module and configuration.                                                                                                                        | Must     |
| NFR-5 | Auditability    | 100% of money movements have an audit record with who, when, and why.                                                          | Automated check that compares ledger entries with audit records. The count of ledger entries without an audit record must be 0.                                                                                                          | Must     |
| NFR-6 | Testability     | At least 70% line coverage on domain logic, measured in CI.                                                                    | Coverage report produced by the pipeline on every push.                                                                                                                                                                                  | Must     |
| NFR-7 | Configurability | All business values (limits, fees, timeouts, retries, promotion dates) are in configuration, with 0 hard-coded values in code. | Code review checklist and a test that changes a value in configuration and observes the changed behaviour without redeploying.                                                                                                           | Should   |

---

## 5. Priorities Summary

| Priority       | User stories                                                                                                                |
| -------------- | --------------------------------------------------------------------------------------------------------------------------- |
| **Must** (19)  | US-1, US-3, US-4, US-5, US-6, US-7, US-8, US-9, US-10, US-11, US-12, US-13, US-14, US-15, US-16, US-18, US-20, US-22, US-25 |
| **Should** (7) | US-2, US-17, US-19, US-21, US-23, US-24, US-26                                                                              |
| **Could** (2)  | US-27, US-28                                                                                                                |

Total: 28 user stories (one per FR-1 … FR-28, matching the priorities of the brief). No Must requirement was removed. NetCo (batch CSV) is optional in the brief and is not a user story.

---

## 6. Questions Asked by the AI, Ambiguities Found, and Decisions Made

| #   | Question / Ambiguity                                                                                                                                   | Decision                                                                                                                                                                                                                                                                                            |
| --- | ------------------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Q1  | Does the daily limit count the service fee, or only the bill amount?                                                                                   | The daily limit and the min/max single payment apply to the **bill amount only**, not to the fee.                                                                                                                                                                                                   |
| Q2  | Which payments count toward the daily limit?                                                                                                           | Payments in `FundsHeld`, `SentToBiller`, `Unknown`, and `Completed` count. `Rejected`, `Failed`, and `Refunded` do not.                                                                                                                                                                             |
| Q3  | What is "a day" for the daily limit?                                                                                                                   | A calendar day in the Egypt time zone (Africa/Cairo), configurable.                                                                                                                                                                                                                                 |
| Q4  | How is the velocity window measured, and which attempts count?                                                                                         | A sliding window of 60 seconds. Every payment attempt that reaches the fraud check counts. The 6th attempt in the window triggers a 10-minute block.                                                                                                                                                |
| Q5  | Is a velocity block the same as a manual block?                                                                                                        | Both reject new payments. They are stored as separate block reasons, so that a manual block does not expire. Top-ups and viewing the wallet remain allowed.                                                                                                                                         |
| Q6  | How is the 1.5% mobile fee rounded?                                                                                                                    | Rounded half-up to 2 decimals, with a minimum of 1 EGP.                                                                                                                                                                                                                                             |
| Q7  | Is exactly 200 EGP in the lower internet fee tier?                                                                                                     | Yes. 200 EGP and below costs 2 EGP, above 200 EGP costs 4 EGP.                                                                                                                                                                                                                                      |
| Q8  | How does the promotion interact with commission?                                                                                                       | The promotion sets the fee to 0 for one chosen biller. Commission is 40% of the fee, so it is also 0 during the promotion. Only one promotion can be active at a time.                                                                                                                              |
| Q9  | Whose wallet is debited when an agent pays for a customer?                                                                                             | The **customer's wallet** is debited. The agent is recorded on the payment and receives the commission. _(Assumption; confirm with the TA.)_                                                                                                                                                        |
| Q10 | What is the scope of an idempotency key, and how long is it kept?                                                                                      | Unique per customer and key. The same key with the same payload returns the original result. The same key with a different payload returns a conflict error. Keys are kept for 24 hours (configurable).                                                                                             |
| Q11 | How does the 10-second timeout apply to TopUpNet, which replies "accepted" first?                                                                      | The timeout applies to the "accepted" reply. After "accepted", the payment stays `SentToBiller` until the callback. If there is no callback within a configurable period (default 30 minutes), the payment becomes `Unknown`.                                                                       |
| Q12 | What happens to an `Unknown` payment after the 3 retries?                                                                                              | It stays `Unknown`, with the hold kept, until reconciliation (or a late callback) decides `Completed` or `Failed`. It is never refunded automatically.                                                                                                                                              |
| Q13 | FR-27 says a customer can request a refund of a completed payment, but the life cycle says `Completed` is final and only `Failed` leads to `Refunded`. | The life cycle is kept unchanged. A refund of a completed payment is a separate refund request. When support approves it, a reversing ledger entry returns the money and the payment state stays `Completed`. If the payment had an agent commission, the commission is reversed. FR-27 is a Could. |
| Q14 | Is the automatic refund after `Failed` a separate step?                                                                                                | Yes. `Failed` triggers the hold release, and the payment then becomes `Refunded`.                                                                                                                                                                                                                   |
| Q15 | How does a customer log in, and which roles exist?                                                                                                     | Token-based authentication with the roles CUSTOMER, AGENT, SUPPORT, and ADMIN. Role checks apply to every endpoint.                                                                                                                                                                                 |
| Q16 | Who upgrades a customer to `VERIFIED`, and how?                                                                                                        | An admin does it. The verification process itself is simulated.                                                                                                                                                                                                                                     |
| Q17 | Is there a limit on top-ups?                                                                                                                           | The amount must be positive. The maximum per top-up is configurable (default 10,000 EGP). Top-ups are simulated.                                                                                                                                                                                    |
| Q18 | In which currency and format is money stored?                                                                                                          | EGP with an exact decimal type (2 decimals). Amounts are never floating point. Conversions needed by a biller (for example piasters in ElectroCo v2) happen only inside that biller's adapter.                                                                                                      |
| Q19 | Which notification channels are required?                                                                                                              | SMS and push on completion and failure (FR-22). Email is supported by the retry rule. For `Unknown`, the customer sees a "being processed" message.                                                                                                                                                 |
| Q20 | What does the audit log contain?                                                                                                                       | Who (user or system), when, what action, the old and new values, the related payment or wallet, and why. The audit log is append-only.                                                                                                                                                              |
| Q21 | What format does the settlement file have?                                                                                                             | A CSV with biller reference, amount, and status, one file per biller per day. Reconciliation compares by reference and amount.                                                                                                                                                                      |
| Q22 | Is NetCo (batch CSV) in scope?                                                                                                                         | No. It is optional in the brief. The design stays open for it through the common biller interface.                                                                                                                                                                                                  |
| Q23 | Is the ElectroCo v2 change (new field names, piasters, signed requests) part of Phase 1?                                                               | No. That is the Phase 2 change request. In Phase 1 the requirements only demand that the change affects the ElectroCo integration alone (NFR-4).                                                                                                                                                    |
