// 대용량 조회 측정 — 엔드포인트 하나를 10 VU(기본)로 20초 호출한다.
//   k6 run -e ENDPOINT=list_first -e N=100000 -e LABEL=baseline large-read.js
import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080/api/v1';
const N = Number(__ENV.N);
const ENDPOINT = __ENV.ENDPOINT;
const VUS = Number(__ENV.VUS || 10);
const PATHS = {
  list_first: () => '/products?page=0&size=20',
  list_deep: () => `/products?page=${N / 2 / 20}&size=20`,
  list_category: () => '/products?categoryCode=TOP&page=0&size=20',
  list_popular: () => '/products?sort=likeCount,desc&page=0&size=20',
  cursor_first: () => '/products/cursor?size=20',
  cursor_deep: () => `/products/cursor?size=20&cursor=${__ENV.CURSOR_ID}`,
  cursor_category: () => '/products/cursor?categoryCode=TOP&size=20',
  detail: () => `/products/${__ENV.DETAIL_ID || N / 2}`,
  my_orders: () => '/orders?page=0&size=10',
};
if (!PATHS[ENDPOINT] || !N) throw new Error(`ENDPOINT(${Object.keys(PATHS)})와 N이 필요`);

export const options = {
  // gracefulStop: 느린 요청도 끝까지 재서 결과에 포함한다
  scenarios: { read: { executor: 'constant-vus', vus: VUS, duration: '20s', gracefulStop: '65s' } },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  setupTimeout: '60s',
};

export function setup() {
  const res = http.post(`${BASE_URL}/auth/login`,
    JSON.stringify({ email: 'loadtest1@myfave.test', password: 'Password123!' }),
    { headers: { 'Content-Type': 'application/json' } });
  if (res.status !== 200) throw new Error(`로그인 실패 ${res.status}`);
  return res.json('data.accessToken');
}

export default function (token) {
  const res = http.get(BASE_URL + PATHS[ENDPOINT](), {
    headers: { Authorization: `Bearer ${token}` }, timeout: '60s', tags: { kind: 'read' },
  });
  check(res, { 200: (r) => r.status === 200 }, { kind: 'read' });
}

// setup의 로그인 요청이 섞이지 않도록 kind:read만 집계
options.thresholds = {
  'http_req_duration{kind:read}': ['max>=0'],
  'http_req_failed{kind:read}': ['rate>=0'],
  'http_reqs{kind:read}': ['count>=0'],
};

export function handleSummary(data) {
  const d = data.metrics['http_req_duration{kind:read}'].values;
  const count = data.metrics['http_reqs{kind:read}'].values.count;
  const row = {
    label: __ENV.LABEL, n: N, endpoint: ENDPOINT, vus: VUS, requests: count,
    rps: +(count / (data.state.testRunDurationMs / 1000)).toFixed(2),
    p50: +d.med.toFixed(1), p95: +d['p(95)'].toFixed(1), p99: +d['p(99)'].toFixed(1), max: +d.max.toFixed(1),
    error_rate: data.metrics['http_req_failed{kind:read}'].values.rate,
  };
  return { stdout: JSON.stringify(row) + '\n' };
}
