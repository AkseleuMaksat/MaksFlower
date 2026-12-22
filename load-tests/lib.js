export const BASE = __ENV.BASE_URL || 'http://api-gateway:8080';
export const json = { 'Content-Type': 'application/json' };

/** Короткая сводка в файл и в консоль. */
export function summary(name, extra = {}) {
  return (data) => {
    const m = data.metrics;
    const pick = (metric) => {
      const v = m[metric]?.values;
      return v && v.avg !== undefined && { avg: v.avg, med: v.med, p95: v['p(95)'], p99: v['p(99)'], max: v.max };
    };
    const result = {
      name,
      seconds: data.state.testRunDurationMs / 1000,
      requests: m.http_reqs?.values.count,
      rps: m.http_reqs?.values.rate,
      errorRate: m.technical_errors?.values.rate ?? 0,
      dropped: m.dropped_iterations?.values.count ?? 0,
      ...Object.fromEntries(Object.entries(extra).map(([k, metric]) => [k, pick(metric) || m[metric]?.values.count])),
    };
    const text = JSON.stringify(result, (k, v) => (typeof v === 'number' ? Math.round(v * 100000) / 100000 : v), 2);
    return { stdout: text + '\n', [`/results/${__ENV.OUT || name}.json`]: text };
  };
}

export const trend = ['avg', 'med', 'max', 'p(95)', 'p(99)'];
