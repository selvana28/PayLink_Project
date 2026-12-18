# PayLink Deployment Comparison (Local vs. Cloud Options)

This one-page analysis compares PayLink's current **local Docker Compose deployment** against two cloud deployment models — a **Cloud Virtual Machine (VM)** and a **Managed Container Service** — for the 6-service stack (`app`, PostgreSQL 16, RabbitMQ 3.13, and 3 mock billers).

---

## Side-by-Side Comparison

| Dimension | (a) Local Docker Compose (Single Machine / Laptop) | (b) Cloud Virtual Machine (VM + systemd / Nginx + Docker) | (c) Managed Container Service (ECS Fargate / EKS / GKE + Managed DB & MQ) |
| :--- | :--- | :--- | :--- |
| **Setup & Topology** | Single laptop/host running `docker-compose.yml` (`app`, `db`, `rabbitmq`, 3 mocks) with named volumes `pgdata` and `rabbitmq_data`. | Single Linux cloud VM behind Nginx (TLS reverse proxy), managed via `systemd` + Docker Compose on attached block storage. | Stateless `app` containers behind a managed Load Balancer, paired with managed PostgreSQL (RDS / Cloud SQL) and managed RabbitMQ (Amazon MQ / CloudAMQP). |
| **Cost** | **\$0/month** (uses existing team/lab hardware). | **Low (~\$40–\$80/month)** for 1 mid-tier VM (2–4 vCPU, 4–8 GB RAM), static IP, and block volume. | **High (~\$120–\$250+/month)** for container compute, ALB/Ingress, Multi-AZ managed Postgres, and managed broker. |
| **Scaling** | **Vertical only**, bounded by one laptop's CPU/RAM; no multi-host horizontal scaling. Sufficient for functional demos and local 100 RPS testing. | **Manual vertical scaling** (resize VM with brief downtime); horizontal scaling requires externalizing Postgres/RabbitMQ and adding a load balancer. | **Automatic horizontal scaling** of `app` replicas on CPU/RPS, plus independent managed DB read/compute scaling and zero-downtime rolling updates. |
| **High Availability (HA)** | **None (Single Point of Failure):** laptop sleep, reboot, disk failure, or network drop halts the entire system. | **Low–Moderate:** cloud power/network SLA (~99.9%), but a single OS/VM outage takes down `app`, `db`, and `rabbitmq` together. | **High (Multi-AZ):** automated container replacement across availability zones, Multi-AZ DB failover, and durable broker clustering. |
| **Operational Overhead** | **Minimal:** two commands (`cp .env.example .env`, `docker compose up -d --build`); easy local debugging and CI healthcheck/rollback. | **Moderate–High:** team must patch OS, configure Nginx/TLS certs, monitor disk/RAM, and script DB backups manually. | **Low runtime ops, higher initial setup:** provider handles OS patching, DB backups, TLS, and failover; team maintains IaC/manifests and IAM/network policies. |
| **Risk Profile for PayLink** | **High durability risk for real funds:** no automated off-site ledger backups or TLS; acceptable only for dev/mock testing. | **Moderate financial risk:** if the single VM disk corrupts without scheduled `pg_dump` snapshots, `ledger_entries` and `payments` state are exposed. | **Lowest production risk:** automated point-in-time DB recovery protects append-only ledger integrity; primary risk is cloud misconfiguration or cost overrun. |

---

## Recommendation

- **Phase 2 Local Submission & Academic Demo → Use (a) Local Docker Compose:** Zero infrastructure cost, identical environment across all teammates via `docker-compose.yml`, integrated with `.github/workflows/ci.yml` (health check on `/actuator/health` and `:rollback` image fallback), and ideal for running against the containerized mock billers (`electroco-mock`, `aquaco-mock`, `topupnet-mock`).
- **Production Growth (Real Customer Wallets & Peak Bill Days) → Migrate to (c) Managed Container Service:** Because PayLink holds customer wallet funds and requires `100+` payments/sec reliability with zero ledger loss, Multi-AZ managed PostgreSQL (automated backups + failover), managed RabbitMQ, and auto-scaled stateless `app` containers justify the higher monthly cost over a single Cloud VM.
