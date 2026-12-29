import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  scenarios: {
    ramp: {
      executor: 'ramping-arrival-rate',
      startRate: 5,
      timeUnit: '1s',
      preAllocatedVUs: 20,
      maxVUs: 200,
      stages: [
        { duration: '30s', target: 20 },
        { duration: '2m', target: 20 },
        { duration: '30s', target: 50 },
        { duration: '1m', target: 50 },
        { duration: '30s', target: 0 },
      ],
      gracefulStop: '30s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
  },
};

const baseUrl = __ENV.BASE_URL || 'http://localhost:8080';

export default function () {
  const iteration = `${__VU}-${__ITER}-${Date.now()}`;
  const payload = JSON.stringify({
    name: 'k6-load-test',
    context: { source: 'k6' },
    steps: [
      {
        name: 'record-reservation',
        type: 'set_value',
        input: { key: 'reservation', value: `r-${iteration}` },
      },
    ],
  });

  const response = http.post(`${baseUrl}/api/workflows`, payload, {
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': `load-${iteration}`,
    },
    tags: { name: 'create_workflow' },
  });

  check(response, {
    'workflow accepted': (r) => r.status === 202,
  });

  sleep(0.05);
}
