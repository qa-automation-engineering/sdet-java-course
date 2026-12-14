import http from 'k6/http';
import { check, sleep } from 'k6';
export const options = {
  vus: 2, duration: '20s',
  thresholds: {http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<500'], checks: ['rate==1']}
};
const base = __ENV.BASE_URL || 'http://127.0.0.1:18080';
export default function () {
  const key = `${__ENV.RUN_ID || 'practice'}-${__VU}-${__ITER}`;
  const response = http.post(`${base}/orders`, JSON.stringify({quantity: 1}), {
    headers: {'Content-Type':'application/json','Idempotency-Key':key}, tags:{name:'POST /orders'}
  });
  check(response, {'created':r => r.status === 201, 'correct total':r => {try{return r.json('total') === 100;}catch{return false;}}});
  sleep(0.1);
}
