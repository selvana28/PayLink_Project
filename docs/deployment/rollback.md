# PayLink Rollback Procedure (Local Docker Compose)

This document defines when and how to roll back the `app` container after an unsuccessful deployment while preserving database integrity and financial safety invariants.

---

## 1. Rollback Trigger Conditions

Trigger a rollback immediately if any of the following occur after deploying a new `app` build:

1. **Health check failure:** `GET http://localhost:8080/actuator/health` fails to return `{"status":"UP"}` within the startup window (as checked automatically by the `deploy` job in `.github/workflows/ci.yml`).
2. **Bad container rollout:** The `app` container enters a crash loop, fails Flyway startup validation, or cannot connect to PostgreSQL (`db`) or RabbitMQ (`rabbitmq`).
3. **Elevated runtime errors:** Post-deploy logs or smoke tests show unexpected `5xx` responses, failed payment state transitions, or broken biller adapter calls.

---

## 2. Automated CI Rollback Behavior

Before running `docker compose up -d --build`, the `deploy` job in `.github/workflows/ci.yml` tags the previous running image `paylink_project-app:latest` as `paylink_project-app:rollback`. If the health check polling loop fails, the pipeline automatically re-tags `:rollback` back to `:latest` and restarts `app` with `--no-build`.

---

## 3. Manual Step-by-Step Rollback

Run these commands from the repository root on the host:

1. **Inspect recent application logs to capture failure evidence before restarting:**
   ```bash
   docker compose logs --tail=50 app
   ```
   *(Optionally verify infrastructure dependencies are still healthy with `docker compose ps`.)*

2. **Verify the rollback image tag exists:**
   ```bash
   docker image inspect paylink_project-app:rollback
   ```

3. **Restore the last known good image tag to `:latest`:**
   ```bash
   docker tag paylink_project-app:rollback paylink_project-app:latest
   ```

4. **Recreate only the `app` service using the restored image (without rebuilding):**
   ```bash
   docker compose up -d --no-build app
   ```
   Docker Compose respects `SERVER_SHUTDOWN: graceful` and `stop_grace_period: 20s` so in-flight HTTP requests drain cleanly.

5. **Confirm the rolled-back container is healthy and inspect logs:**
   ```bash
   docker compose ps
   curl -fsS http://localhost:8080/actuator/health
   docker compose logs --tail=50 app
   ```

---

## 4. Database, Flyway & Financial Safety Notes

- **Backward-compatible Flyway migrations (`V1`–`V7`):** PayLink uses forward-only Flyway migrations. Never run `docker compose down -v` or drop schema tables during a rollback — doing so destroys customer wallets, ledger entries, and payment history. Because Flyway rejects unknown/modified checksums if an older binary encounters a newer schema change, all schema migrations must remain **backward-compatible** (additive columns/tables/configs rather than destructive drops or renames) so the `:rollback` image can safely run against the current PostgreSQL schema.
- **Never auto-refund `UNKNOWN` payments during or after rollback:** If a container crashes or rolls back while a payment is in `SENT_TO_BILLER` or `UNKNOWN`, held funds (`LedgerEntryType.HOLD`) **must stay held**. PayLink's state machine never refunds `UNKNOWN` payments automatically; once the rolled-back `app` starts, the recovery sweeper (`PaymentSweeperService`), retry scheduler (`UnknownPaymentRetryService` at 1m/5m/15m), late biller callbacks, or nightly reconciliation (`ReconciliationService`) safely resolve each payment based on confirmed biller state.
