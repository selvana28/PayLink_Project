# Performance Test Plan & Verification — 100 Payments/sec (NFR)

## 1. Objective
Verify that PayLink sustains **100 payments per second for 60 seconds** (6,000 total payment requests) against the mock billers without double charges, negative wallet balances, or message loss in RabbitMQ.

## 2. Test Environment
- **Stack:** Launched locally via `docker compose up -d` (`app`, `db` PostgreSQL 16, `rabbitmq` 3.13, and mock biller containers).
- **Pre-test Setup:**
  - Seeded customer wallets with sufficient available balance (or multiple active customer accounts to avoid triggering the per-account velocity limit of >5 payments in 60 seconds).
  - Configured billers (`ElectroCo`, `AquaCo`, `TopUpNet`) and fee rules (`FeeTier` and standard rates).

## 3. Workload Profile
- **Arrival Rate:** Constant 100 requests/second (`RPS = 100`).
- **Duration:** 60 seconds (`Total Requests = 6,000`).
- **Request Mix:**
  - 50% Electricity (`ElectroCo` — fast response < 1s, fixed fee 2.50 EGP).
  - 30% Mobile Top-Up (`TopUpNet` — async callback flow, 1.5% fee min 1 EGP).
  - 20% Water (`AquaCo` — 2–4s response, fixed fee 2.50 EGP).
- **Unique Idempotency Key:** Generated per request (`UUID`) to simulate distinct valid payments.

## 4. Execution Script (k6 Example)
Save and run with `k6 run load-test.js` while the Docker Compose stack is running:

```javascript
import http from 'k6/http';
import { check } from 'k6';
import { uuidv4 } from 'https://jslib.k6.io/k6-utils/1.4.0/index.js';

export const options = {
  scenarios: {
    sustained_100_rps: {
      executor: 'constant-arrival-rate',
      rate: 100,
      timeUnit: '1s',
      duration: '1m',
      preAllocatedVUs: 150,
      maxVUs: 400,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],       // < 1% HTTP errors
    http_req_duration: ['p(95)<2000'],    // 95% of requests under 2s
  },
};

export default function () {
  const payload = JSON.stringify({
    billerServiceId: 1, // 1 = ElectroCo Electricity, 2 = AquaCo Water, 3 = TopUpNet Mobile Top-Up
    subscriberIdentifier: `MTR-${Math.floor(Math.random() * 100000)}`,
    amount: 100.00,
    idempotencyKey: uuidv4(),
    payerAccountId: Math.floor(Math.random() * 2000) + 1,
    agentAccountId: null,
    fields: {},
  });

  const params = {
    headers: {
      'Content-Type': 'application/json',
    },
  };

  const res = http.post('http://localhost:8080/api/v1/payments', payload, params);
  check(res, {
    'status is 200': (r) => r.status === 200,
  });
}
```