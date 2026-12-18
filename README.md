# PayLink

PayLink is a Spring Boot bill-payment platform. Customers pay utility and top-up bills through a wallet. Payments are routed to external billers, service fees and agent commissions are recorded, receipts are sent by SMS, Push, and Email, and settlements are reconciled every night.

It is a **modular monolith** (one Spring Boot application) that uses **PostgreSQL** for data and **RabbitMQ** for asynchronous post-payment work such as notifications and reconciliation. Three **mock billers** (ElectroCo, AquaCo, TopUpNet) run as separate containers, so the whole system works locally without any real third-party service.

## Prerequisites

- [Git](https://git-scm.com/)
- [Docker](https://docs.docker.com/get-docker/) with Docker Compose v2 (the `docker compose` command)
- Free local ports: `8080`, `5432`, `5672`, `15672`, `9001`, `9002`, `9003` (each can be changed, see [Configuration](#configuration-optional))

You do **not** need Java or Maven to run the system; everything is built inside Docker. Java 21 is only needed to [run the tests](#running-the-tests).

## Run the full system in two commands

```bash
git clone <https://github.com/selvana28/PayLink_Project> paylink && cd paylink
docker compose up --build
```

The first run builds the images and can take a few minutes. Docker Compose starts the services in the right order: the `app` container waits until PostgreSQL, RabbitMQ, and all three mock billers report healthy. The system is ready when the `app` logs show Spring Boot's "Started ... in N seconds" line.

To stop everything: `docker compose down`. To also delete the database and RabbitMQ data: `docker compose down -v`.

## Services, URLs, and ports

All defaults come from `docker-compose.yml`.

| Service                | URL / port on your machine            | Notes                                                                                       |
| ---------------------- | ------------------------------------- | ------------------------------------------------------------------------------------------- |
| PayLink app            | http://localhost:8080                 | Spring Boot application (`APP_PORT`)                                                        |
| Health check           | http://localhost:8080/actuator/health | Spring Boot Actuator health endpoint                                                        |
| PostgreSQL             | `localhost:5432`                      | Database `paylink`, user `paylink_user`, password `paylink_pass`                            |
| RabbitMQ (AMQP)        | `localhost:5672`                      | User `guest`, password `guest`                                                              |
| RabbitMQ management UI | http://localhost:15672                | Login `guest` / `guest`                                                                     |
| ElectroCo mock biller  | http://localhost:9001                 | Health check: http://localhost:9001/health. Requires signed requests (v2 contract)          |
| AquaCo mock biller     | http://localhost:9002                 | Health check: http://localhost:9002/health. Simulates 2000-4000 ms latency                  |
| TopUpNet mock biller   | http://localhost:9003                 | Health check: http://localhost:9003/health. Sends a callback to the app after about 5000 ms |

The default credentials above are for local development only.

## Configuration (optional)

Nothing needs to be configured to run the system. To override a default, copy `.env.example` to `.env` next to `docker-compose.yml` and adjust the values before running `docker compose up --build`.

| Variable                                            | Default                                   | Purpose                                      |
| --------------------------------------------------- | ----------------------------------------- | -------------------------------------------- |
| `APP_PORT`                                          | `8080`                                    | Host port of the app                         |
| `DB_PORT`                                           | `5432`                                    | Host port of PostgreSQL                      |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | `paylink`, `paylink_user`, `paylink_pass` | Database name and credentials                |
| `RABBITMQ_PORT`, `RABBITMQ_MGMT_PORT`               | `5672`, `15672`                           | Host ports of RabbitMQ                       |
| `RABBITMQ_USER`, `RABBITMQ_PASS`                    | `guest`, `guest`                          | RabbitMQ credentials                         |
| `ELECTROCO_PORT`, `AQUACO_PORT`, `TOPUPNET_PORT`    | `9001`, `9002`, `9003`                    | Host ports of the mock billers               |
| `ELECTROCO_SIGNING_SECRET`                          | `electroco-dev-secret`                    | Shared secret for signing ElectroCo requests |
| `TOPUPNET_CALLBACK_TOKEN`                           | `topupnet-callback-secret`                | Token TopUpNet uses for its callback         |
| `AQUACO_LATENCY_MIN_MS`, `AQUACO_LATENCY_MAX_MS`    | `2000`, `4000`                            | Simulated AquaCo response time               |
| `TOPUPNET_CALLBACK_DELAY_MS`                        | `5000`                                    | Delay before TopUpNet sends its callback     |

## Running the tests

Run from the repository root with **Java 21** installed (the included Maven Wrapper downloads Maven automatically):

```bash
./mvnw test
```

On Windows (PowerShell):

```powershell
.\mvnw.cmd test
```

To run specific suites:

```powershell
# Biller integration tests (70/70 passed)
.\mvnw.cmd test "-Dtest=com/paylnk/paylink/biller/**/*Test" "-Dsurefire.failIfNoSpecifiedTests=false"

# Reconciliation tests (36/36 passed)
.\mvnw.cmd test "-Dtest=*Reconciliation*Test" "-Dsurefire.failIfNoSpecifiedTests=false"
```

The biller adapter tests start their own in-process mock biller servers, and the reconciliation unit/controller tests mock external dependencies, so they run cleanly without Docker.

## Documentation

- [ADR-001: Event-Driven Architecture via RabbitMQ](docs/adr/001-event-driven-architecture.md)
- [ADR-002: Modular Monolith with Event-Driven Evolution of Notifications and Reconciliation](docs/adr/002-architecture-style.md)
- [ADR-003: Module Communication (Sync vs Async) and Data Ownership](docs/adr/003-module-communication-and-data-ownership.md)
- [ElectroCo v2 change record](docs/biller-integration/electroco-v2-change.md)

## Troubleshooting

- **A port is already in use:** set the matching variable from the table above (for example `APP_PORT=8081`) and run `docker compose up --build` again.
- **The app keeps waiting to start:** run `docker compose ps` to see which dependency is not healthy, and `docker compose logs <service>` for details.
- **You want a clean start:** run `docker compose down -v`, then `docker compose up --build`.
