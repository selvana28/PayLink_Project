# ElectroCo v2 - change record

**Change request:** ElectroCo renamed its fields, now sends amounts in integer piasters instead of pounds,
and requires every request to be signed. Goal: change only the ElectroCo integration; payment logic,
wallet, ledger, fees, catalog and the other two billers stay untouched.

## What the v2 contract looks like (as implemented in the adapter and the mock)

|                   | v1                                | v2                                                                                       |
| ----------------- | --------------------------------- | ---------------------------------------------------------------------------------------- |
| Paths             | `/v1/inquiry`, `/v1/payments`     | `/v2/inquiry`, `/v2/payments`, `/v2/payments/{ref}`                                      |
| Meter / reference | `meterNumber`, `reference`        | `meter_no`, `partner_ref`                                                                |
| Amount            | `amount` = 350.00 (pounds)        | `amount_piasters` = 35000, `due_amount_piasters` (integer)                               |
| Success           | `status: "PAID"`, `transactionId` | `state: "SETTLED"`, `txn_id`                                                             |
| Errors            | `error`, `message`                | `error_code`, `error_message`                                                            |
| Security          | none                              | `X-Timestamp` + `X-Signature` = hex HMAC-SHA256(secret, `METHOD\nPATH\nTIMESTAMP\nBODY`) |

The exact v2 field names are not in the brief; they were chosen to be a realistic example of the three
changes the brief lists. If your instructor gives different names, only the constants in
`ElectroCoAdapter` and `ElectroCoMockServer` change.

## Files changed (complete list, produced by `diff -rq` of the tree before and after)

**Production code - only inside the ElectroCo package**

| File                                                                                        | Change                                                                                                                              |
| ------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| `src/main/java/com/paylnk/paylink/biller/integration/electroco/ElectroCoAdapter.java`       | v2 paths and field names; pounds <-> piasters conversion (exact, refuses amounts with a fraction of a piaster); signs every request |
| `src/main/java/com/paylnk/paylink/biller/integration/electroco/ElectroCoRequestSigner.java` | **new**: HMAC-SHA256 signing                                                                                                        |

**Configuration**

| File                                        | Change                                                        |
| ------------------------------------------- | ------------------------------------------------------------- |
| `src/main/resources/application.properties` | new `paylink.billers.electroco.signing-secret`                |
| `docker-compose.yml`                        | `ELECTROCO_SIGNING_SECRET` for the app and the ElectroCo mock |
| `.env.example`                              | `ELECTROCO_SIGNING_SECRET`                                    |

**Mock and tests**

| File                                                                 | Change                                                          |
| -------------------------------------------------------------------- | --------------------------------------------------------------- |
| `src/test/java/.../mockbillers/ElectroCoMockServer.java`             | speaks v2, verifies the signature itself, answers 410 on `/v1`  |
| `src/test/java/.../mockbillers/MockBillersMain.java`                 | passes the secret to the ElectroCo mock                         |
| `src/test/java/.../biller/integration/ElectroCoAdapterTest.java`     | 4 new tests (piasters, fraction of a piaster, signature, no v1) |
| `src/test/java/.../biller/integration/BillerAdapterFactoryTest.java` | constructor call gets the new 3rd argument                      |

## What did NOT change (this is the proof the change stayed inside the biller module)

`BillerAdapter` (the interface), `BillerPaymentRequest/Result`, `BillerGateway`, `BillerAdapterFactory`, the
AquaCo and TopUpNet adapters, the catalog, the callback code, and everything of Persons 1, 2 and 4.
Money still crosses the module boundary as `BigDecimal` pounds; the piaster conversion exists in one class.
This is the benefit of the Adapter pattern: the rest of PayLink never saw "v1" or "v2".

Reproduce the list: `diff -rq <tree-before-v2> <tree-after-v2>` (all entries are listed above). In git, tag the commit before
the change as `before-electroco-v2` and run `git diff --stat before-electroco-v2 HEAD`.

## Verification done

Adapter, mock and the other adapters' tests: 34 tests pass after the change (plain `javac` run against the real mock servers).
The Maven build completed successfully.
