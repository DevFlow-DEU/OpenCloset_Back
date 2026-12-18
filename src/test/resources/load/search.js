import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  scenarios: { search: {executor: 'per-vu-iterations', vus: 5, iterations: 40, maxDuration: '90s'} },
  thresholds: {checks: ['rate==1'], http_req_failed: ['rate==0']},
};
export default function () {
  const r = http.post('http://host.docker.internal:' + __ENV.PORT + '/search/advanced',
    JSON.stringify({title: 'page-fixture-'}), {
      headers: {Authorization: 'Bearer ' + __ENV.LOCAL_TOKEN, 'Content-Type': 'application/json'},
      redirects: 0,
    });
  check(r, {'200 with 115 local items': res => res.status === 200 && res.json('items').length === 115});
  sleep(0.05);
}
