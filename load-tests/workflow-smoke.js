import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  vus: 5,
  duration: '30s',
  thresholds: {
    http_req_failed: ['rate==0'],
  },
};

const baseUrl = __ENV.BASE_URL || 'http://localhost:8080';

export default function () {
  const key = `smoke-${__VU}-${__ITER}-${Date.now()}`;
  const response = http.post(`${baseUrl}/api/workflows`, JSON.stringify({
    name: 'k6-smoke',
    context: {},
    steps: [{
      name: 'smoke-step',
      type: 'set_value',
      input: { key: 'smoke', value: true },
    }],
  }), {
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': key,
    },
  });

  check(response, {
    'accepted': (r) => r.status === 202,
  });
  sleep(0.2);
}
