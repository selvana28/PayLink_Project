/*
 * PayLink 100 RPS Sustained Load Test (NFR: 100 payments/sec for 60s = 6,000 requests)
 *
 * Prerequisites before running:
 * 1. Start the full Docker Compose stack: `docker compose up -d --build`
 * 2. Wait until `http://localhost:8080/actuator/health` returns `{"status":"UP"}`.
 * 3. Seed enough CUSTOMER accounts & wallet balances before running:
 *    - V1 seeds a velocity limit of 5 payments per 60s per account (and daily limits of
 *      5,000 EGP BASIC / 30,000 EGP VERIFIED in system_config).
 *    - For 6,000 requests in 60s, seed at least 1,500 CUSTOMER accounts (id 1..1500, or set
 *      PAYER_START_ID / PAYER_COUNT) each topped up with >= 1,000 EGP, OR raise velocity/daily
 *      limits in `system_config` for the benchmark run.
 *    - Note: PaymentController (/api/v1/payments) requires no auth header/token.
 *
 * Run commands:
 *   k6 run perf/k6-payments.js
 *   k6 run -e BASE_URL=http://localhost:8080 -e BILLER=ELECTROCO -e PAYER_START_ID=1 -e PAYER_COUNT=2000 perf/k6-payments.js
 *   # BILLER options: ELECTROCO (fast sync REST v2), AQUACO (2-4s SOAP), TOPUPNET (async REST), MIX (50/30/20%)
 */

import http from 'k6/http';
import { check } from 'k6';
import { randomBytes } from 'k6/crypto';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const BILLER = (__ENV.BILLER || 'ELECTROCO').toUpperCase();
const PAYER_START_ID = parseInt(__ENV.PAYER_START_ID || '1', 10);
const PAYER_COUNT = parseInt(__ENV.PAYER_COUNT || '2000', 10);

function uuidv4() {
  const bytes = new Uint8Array(randomBytes(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = [];
  for (let i = 0; i < bytes.length; i++) {
    hex.push(bytes[i].toString(16).padStart(2, '0'));
  }
  return (
    hex.slice(0, 4).join('') + '-' +
    hex.slice(4, 6).join('') + '-' +
    hex.slice(6, 8).join('') + '-' +
    hex.slice(8, 10).join('') + '-' +
    hex.slice(10, 16).join('')
  );
}

// Seeded biller_services IDs from Flyway V2:
// 1 = ElectroCo (valid meters in mock: 1234567, 7654321)
// 2 = AquaCo    (valid accounts in mock: A-1001 [due 180.50], A-2002 [due 95.00])
// 3 = TopUpNet  (valid Egyptian msisdn: 01012345678)
function selectBillerSpec(iteration) {
  let target = BILLER;
  if (target === 'MIX') {
    const slot = iteration % 10;
    if (slot < 5) {
      target = 'ELECTROCO'; // 50%
    } else if (slot < 8) {
      target = 'TOPUPNET';  // 30%
    } else {
      target = 'AQUACO';    // 20%
    }
  }

  switch (target) {
    case 'AQUACO':
      return { billerServiceId: 2, subscriberIdentifier: 'A-1001', amount: 100.00 };
    case 'TOPUPNET':
      return { billerServiceId: 3, subscriberIdentifier: '01012345678', amount: 50.00 };
    case 'ELECTROCO':
    default:
      return { billerServiceId: 1, subscriberIdentifier: '1234567', amount: 100.00 };
  }
}

export const options = {
  scenarios: {
    sustained_100_rps: {
      executor: 'constant-arrival-rate',
      rate: 100,
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 150,
      maxVUs: 400,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
  },
};

export default function () {
  const iter = __ITER + (__VU * 100000);
  const spec = selectBillerSpec(iter);
  const payerAccountId = PAYER_START_ID + (iter % PAYER_COUNT);

  const payload = JSON.stringify({
    billerServiceId: spec.billerServiceId,
    subscriberIdentifier: spec.subscriberIdentifier,
    amount: spec.amount,
    idempotencyKey: uuidv4(),
    payerAccountId: payerAccountId,
    agentAccountId: null,
    fields: {},
  });

  const res = http.post(`${BASE_URL}/api/v1/payments`, payload, {
    headers: {
      'Content-Type': 'application/json',
    },
    tags: { biller: BILLER },
  });

  check(res, {
    'status is 200': (r) => r.status === 200,
  });
}
