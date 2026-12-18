# Design Patterns

| Pattern                 | Location                                                                              |
| ----------------------- | ------------------------------------------------------------------------------------- |
| Adapter                 | `src/main/java/com/paylnk/paylink/biller/integration/{api,electroco,aquaco,topupnet}` |
| Factory                 | `src/main/java/com/paylnk/paylink/biller/integration/factory`                         |
| Strategy                | `src/main/java/com/paylnk/paylink/service/fee`, `src/main/java/com/paylnk/paylink/service/payment/fee` |
| State / Lifecycle       | `src/main/java/com/paylnk/paylink/service/payment`, `src/main/java/com/paylnk/paylink/service/payment/recovery` |
| Observer / Event-Driven | `src/main/java/com/paylnk/paylink/event`, `src/main/java/com/paylnk/paylink/listener`, `src/main/java/com/paylnk/paylink/messaging` |

## 1. Adapter

**Problem.** PayLink integrates with three billers that use different communication protocols. ElectroCo uses synchronous REST/JSON, AquaCo uses SOAP-style XML and can return business refusals as HTTP 500 responses containing SOAP faults, and TopUpNet uses asynchronous JSON with callbacks. The payment flow should not need to handle these protocol differences directly.

**Before.** The biller module is new in Phase 2, so there is no earlier version in the repository. The alternative the Adapter replaces is biller-specific conditions and JSON/XML handling inside the payment flow, which would couple payment processing to each biller's protocol.

**Prompt used (summary).** Design a common Java adapter interface for inquiry, payment, status checks, and callbacks across billers with different protocols. Represent outcomes consistently, including `CONFIRMED`, `REFUSED`, `PENDING`, and `UNKNOWN`.

**Review of the generated suggestion.**

- **Accepted:** A shared `BillerAdapter` interface and a result model that supports `PENDING` for asynchronous billers.
- **Changed:** The initial handling treated every HTTP 500 response as a failed payment. AquaCo can return a business refusal in a SOAP fault inside an HTTP 500 response, while a 500 response without a recognizable fault is ambiguous. The adapter therefore maps a recognized fault to a refusal and an unclear response to `UNKNOWN`, since the payment outcome may not be known. This issue was identified by failing tests during the TDD cycle.
- **Design choice:** Amounts are read with a small JSON reader that keeps them as `BigDecimal`, so money never passes through floating point. Jackson 3 could not be used in the authoring environment.

**Implementation.** The common interface is implemented by `ElectroCoAdapter`, `AquaCoAdapter`, and `TopUpNetAdapter`. The later ElectroCo v2 change is documented in `docs/biller-integration/electroco-v2-change.md`.

## 2. Factory

**Problem.** PayLink needs to select the correct adapter from a biller code. Hard case 8 requires that adding a biller should not require changes to the payment logic.

**Before.** No earlier version exists in the repository. The alternative avoided is a `switch (billerCode)` that creates each adapter, where every new biller would require editing the switch.

**Prompt used (summary).** In Spring, select a `BillerAdapter` by biller code without using a switch statement, and make the design extensible so a new adapter can be registered without modifying the payment flow.

**Review of the generated suggestion.**

- **Accepted:** Spring injects a `List<BillerAdapter>`, and the factory indexes the adapters by their `billerCode()`.
- **Added:** Startup fails if two adapters declare the same biller code, preventing an ambiguous configuration.

**Implementation.** `BillerAdapterFactory` performs adapter lookup. `BillerAdapterFactoryTest.hardCase8_aNewBillerIsAddedByAddingOneAdapterOnly` verifies that a new adapter can be added without changing the factory or payment logic.

## 3. Strategy

**Problem.** Transaction fees in PayLink vary depending on the service configuration (fixed fees, percentage-based fees, minimum fee thresholds, or zero-fee promotional periods). Hardcoding all fee calculation rules inside the main payment flow would make it fragile and difficult to extend.

**Before.** Putting conditional `if/else` fee logic directly inside payment processing would tightly couple fee rules to transaction execution and require editing core payment code for every new pricing model.

**Prompt used (summary).** Separate fee calculation logic from the payment flow so that different fee rules (fixed, percentage, min fee, promotions) can be applied and tested independently.

**Review of the generated suggestion.**

- **Accepted:** Encapsulate fee calculation rules into dedicated fee calculator/quoter components.
- **Benefit:** Pricing and promotional logic can be updated and unit-tested in isolation without risking the core payment flow.

**Implementation.** Concrete fee strategies (`FixedFeeStrategy`, `PercentageFeeStrategy`, `TieredFeeStrategy`) and calculators live in `service.fee`, while catalog quoting and fee rules live in `service.payment.fee` (`CatalogFeeQuoter`, `FeeRules`), verified by `FeeCalculatorServiceTest`, `FeeCalculationServiceTest`, `CatalogFeeQuoterTest`, and `FeeRulesTest`.

## 4. State / Lifecycle Management

**Problem.** A payment moves through strict lifecycle states (`INITIATED`, `FUNDS_HELD`, `SENT_TO_BILLER`, `COMPLETED`, `UNKNOWN`, `FAILED`, `REFUNDED`). Invalid transitions or premature refunds on ambiguous outcomes could cause double charges or lost funds.

**Before.** Updating a status string directly without transition rules would allow invalid state jumps and make recovery under timeouts or concurrent requests unsafe.

**Prompt used (summary).** Enforce explicit payment state transitions, record every transition for auditing, and keep funds held when a biller times out (`UNKNOWN`) until resolved by a callback or support.

**Review of the generated suggestion.**

- **Accepted:** Strict state transition checks with persisted transition history (`payment_transitions`) and dedicated recovery/resolution services.
- **Key rule:** `UNKNOWN` payments never trigger automatic refunds; held funds remain locked until a late callback arrives or Support resolves the payment.

**Implementation.** Managed across `service.payment` and `service.payment.recovery` (`PaymentResolutionService`, `PaymentSweeperService`, `FailedPaymentRefundService`), verified by `PaymentStatusTest`, `PaymentFlowTest`, and `RecoveryAndResolutionTest`.

## 5. Observer / Event-Driven

**Problem.** Sending notifications, recording audit trails, and processing asynchronous biller callbacks should not block or roll back the core payment transaction if a downstream component (like notifications) fails.

**Before.** Calling notification or external side-effect services synchronously inside the payment transaction would couple reliability and latency to non-critical operations.

**Prompt used (summary).** Decouple side effects from the core payment flow using Spring domain events and RabbitMQ messaging so notification failures are isolated and retried.

**Review of the generated suggestion.**

- **Accepted:** Publish payment events after state changes and handle them asynchronously via listeners and message queues with retry support.

**Implementation.** Implemented across `event`, `service.payment.event`, `listener`, and `messaging` (`NotificationRetryScheduler`), verified by `HardCase5NotificationIsolationTest`, `PaymentEventListenerTest`, `PaymentDomainEventBridgeListenerTest`, and `PaymentCallbackListenerTest`.