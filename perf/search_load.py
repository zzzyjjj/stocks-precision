"""轻量检索压测（标准库 http.client，keep-alive，多线程）。

用途：在没有 k6/JMeter 的 Windows 机器上也能复现 QPS/P95/P99。
k6 脚本在 perf/k6-search.js，二者目标接口一致。
"""
from __future__ import annotations

import argparse
import http.client
import json
import math
import statistics
import time
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlencode, urlparse


def percentile(sorted_values: list[float], p: float) -> float:
    if not sorted_values:
        return 0.0
    index = min(len(sorted_values) - 1, max(0, math.ceil(p / 100 * len(sorted_values)) - 1))
    return sorted_values[index]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://127.0.0.1:6060")
    parser.add_argument("--query", default="FDA")
    parser.add_argument("--page-size", type=int, default=10)
    parser.add_argument("--concurrency", type=int, default=20)
    parser.add_argument("--requests", type=int, default=2000)
    args = parser.parse_args()

    parsed = urlparse(args.base_url)
    host = parsed.hostname or "127.0.0.1"
    port = parsed.port or 80
    path = "/api/news/search?" + urlencode({"q": args.query, "pageSize": args.page_size})

    def worker(count: int) -> tuple[list[float], int]:
        latencies: list[float] = []
        errors = 0
        conn = http.client.HTTPConnection(host, port, timeout=10)
        for _ in range(count):
            started = time.perf_counter()
            try:
                conn.request("GET", path)
                response = conn.getresponse()
                response.read()
                if response.status != 200:
                    errors += 1
                else:
                    latencies.append((time.perf_counter() - started) * 1000)
            except Exception:
                errors += 1
                try:
                    conn.close()
                except Exception:
                    pass
                conn = http.client.HTTPConnection(host, port, timeout=10)
        conn.close()
        return latencies, errors

    per_worker = [args.requests // args.concurrency] * args.concurrency
    for i in range(args.requests % args.concurrency):
        per_worker[i] += 1

    started = time.perf_counter()
    with ThreadPoolExecutor(max_workers=args.concurrency) as executor:
        results = list(executor.map(worker, per_worker))
    elapsed = time.perf_counter() - started
    latencies = sorted(value for part, _ in results for value in part)
    errors = sum(errors for _, errors in results)
    successes = len(latencies)

    report = {
        "endpoint": path,
        "concurrency": args.concurrency,
        "requests": args.requests,
        "successes": successes,
        "errors": errors,
        "elapsedSeconds": round(elapsed, 3),
        "qps": round(successes / elapsed, 2) if elapsed else 0,
        "latencyMs": {
            "mean": round(statistics.fmean(latencies), 2) if latencies else 0,
            "p50": round(percentile(latencies, 50), 2),
            "p95": round(percentile(latencies, 95), 2),
            "p99": round(percentile(latencies, 99), 2),
        },
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
