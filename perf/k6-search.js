import http from 'k6/http';
import { check } from 'k6';

// 用法：
//   k6 run -e BASE_URL=http://127.0.0.1:6060 -e QUERY=FDA -e VUS=20 -e DURATION=60s perf/k6-search.js
export const options = {
  vus: Number(__ENV.VUS || 10),
  duration: __ENV.DURATION || '30s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
  },
};

const baseUrl = (__ENV.BASE_URL || 'http://127.0.0.1:6060').replace(/\/$/, '');
const query = __ENV.QUERY || 'FDA';
const stockCode = __ENV.STOCK_CODE || '';

export default function () {
  const params = [`q=${encodeURIComponent(query)}`, 'pageSize=20'];
  if (stockCode) {
    params.push(`stockCode=${encodeURIComponent(stockCode)}`);
  }
  const response = http.get(`${baseUrl}/api/news/search?${params.join('&')}`, {
    tags: { endpoint: 'news_search' },
  });
  check(response, {
    'status is 200': (r) => r.status === 200,
    'has hits array': (r) => {
      try {
        return Array.isArray(r.json('hits'));
      } catch (e) {
        return false;
      }
    },
  });
}
