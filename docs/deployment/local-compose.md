# Local Deployment Guide — Docker Compose

This guide explains how to build and run the full PayLink stack locally using Docker Compose (`app`, PostgreSQL 16, RabbitMQ 3.13, and the three mock billers: `electroco-mock`, `aquaco-mock`, and `topupnet-mock`).

---

## 1. Prerequisites

- **Docker Desktop** (or Docker Engine) running locally.
- **Docker Compose v2** (`docker compose version` available on the CLI).
- Free host ports (by default): `8080` (app), `5432` (PostgreSQL), `5672` & `15672` (RabbitMQ AMQP & Management UI), `9001` (`electroco-mock`), `9002` (`aquaco-mock`), and `9003` (`topupnet-mock`).

---

## 2. Environment Setup (`.env.example` → `.env`)

1. Copy the template file to `.env` in the repository root:

   ```bash
   cp .env.example .env
   ```

   *(PowerShell: `Copy-Item .env.example .env`)*

2. Open `.env` and verify the core service variables match the Compose defaults:

   | Variable Group | Required Keys & Expected Values |
   | :--- | :--- |
   | **PostgreSQL** | `POSTGRES_DB=paylink`, `POSTGRES_USER=paylink_user`, `POSTGRES_PASSWORD=paylink_pass`, `DB_PORT=5432` |
   | **RabbitMQ** | `RABBITMQ_USER=guest`, `RABBITMQ_PASS=guest`, `RABBITMQ_PORT=5672`, `RABBITMQ_MGMT_PORT=15672` |
   | **Application** | `APP_PORT=8080` |
   | **Mock Billers & Secrets** | `ELECTROCO_PORT=9001`, `AQUACO_PORT=9002`, `TOPUPNET_PORT=9003`, `ELECTROCO_SIGNING_SECRET`, `TOPUPNET_CALLBACK_TOKEN` |

> **Important:** `.env` is ignored by Git and Docker build contexts (`.gitignore` / `.dockerignore`). If PostgreSQL was previously initialized in the `pgdata` volume with different credentials, update `.env` to match or recreate the volume with `docker compose down -v`.

---

## 3. Build and Start the Stack

Run from the repository root:

```bash
docker compose up -d --build
```

Docker Compose builds `Dockerfile` (`app`) and `mock-billers/Dockerfile` (shared image for `electroco-mock`, `aquaco-mock`, and `topupnet-mock`), starts `db`, `rabbitmq`, and the three mock billers first, waits until all five pass their health checks (`condition: service_healthy`), and then starts `app` (which automatically runs Flyway migrations `V1`–`V7`).

---

## 4. Health Checks & Verification

Check container status and health:

```bash
docker compose ps
```

All six services should report `Up` / `healthy`:

- **PayLink Application (`app`):**
  ```bash
  curl -fsS http://localhost:8080/actuator/health
  ```
  Expected response: `{"status":"UP"}` (Compose health check polls `/actuator/health` every 10s with a 40s `start_period`).
- **PostgreSQL (`db`):**
  ```bash
  docker compose exec db pg_isready -U paylink_user -d paylink
  ```
- **RabbitMQ (`rabbitmq`):**
  ```bash
  docker compose exec rabbitmq rabbitmq-diagnostics -q ping
  ```
  Management UI is available at `http://localhost:15672` (`guest` / `guest`).
- **Mock Billers (`electroco-mock`, `aquaco-mock`, `topupnet-mock`):**
  ```bash
  curl -fsS http://localhost:9001/health
  curl -fsS http://localhost:9002/health
  curl -fsS http://localhost:9003/health
  ```
  Each mock returns HTTP `200` with body `ok`.

---

## 5. Stopping & Cleanup (`down` vs `down -v`)

- **Stop containers and remove the Compose network, keeping database & RabbitMQ data:**
  ```bash
  docker compose down
  ```
  Preserves named volumes (`pgdata`, `rabbitmq_data`), so wallet balances, ledger entries, and Flyway state remain intact on the next `docker compose up -d`.

- **Stop containers AND wipe all persistent volumes (`pgdata`, `rabbitmq_data`):**
  ```bash
  docker compose down -v
  ```
  Use this only when resetting the environment to a clean state (for example, re-running Flyway migrations `V1`–`V7` from scratch or changing `POSTGRES_USER` / `POSTGRES_PASSWORD`).
