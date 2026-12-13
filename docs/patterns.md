# Design Patterns

| Pattern                 | Location                                                                              |
| ----------------------- | ------------------------------------------------------------------------------------- |
| Adapter                 | `src/main/java/com/paylnk/paylink/biller/integration/{api,electroco,aquaco,topupnet}` |
| Factory                 | `src/main/java/com/paylnk/paylink/biller/integration/factory`                         |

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
