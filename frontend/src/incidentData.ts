import type { Row } from "./api";

export interface Counter {
  requests: number;
  errors: number;
  since: number;
  nanos: number;
  histogram: number[];
  wait?: { since: number; calls: number; nanos: number };
}
/** A version or process boundary cannot form a valid interval. */
export function interval(
  first: Counter | undefined,
  last: Counter | undefined,
  ms: number,
) {
  if (
    !first ||
    !last ||
    ms <= 0 ||
    first.since !== last.since ||
    last.requests < first.requests ||
    last.errors < first.errors
  )
    return null;
  const n = last.requests - first.requests,
    errors = last.errors - first.errors;
  let count = 0,
    p95: number | null = null;
  if (n && last.histogram && first.histogram) {
    for (let k = 0; k < last.histogram.length; k++) {
      count += Math.max(0, last.histogram[k] - first.histogram[k]);
      if (count >= n * 0.95) {
        p95 = 2 ** k;
        break;
      }
    }
  }
  const a = first.wait,
    b = last.wait;
  return {
    requests: n,
    errors,
    rate: (n * 1000) / ms,
    errorRate: n ? (100 * errors) / n : null,
    average:
      n && Number.isFinite(last.nanos - first.nanos)
        ? (last.nanos - first.nanos) / n / 1e6
        : null,
    p95,
    wait:
      a && b && b.since === a.since && b.calls > a.calls
        ? (b.nanos - a.nanos) / (b.calls - a.calls) / 1e6
        : null,
  };
}
export function summarize(rows: Row[]) {
  const start = rows[0],
    end = rows.at(-1);
  if (
    !start ||
    !end ||
    end.time - start.time < 60000 ||
    rows.some(
      (r, i) =>
        i > 0 &&
        (!r.stats ||
          r.time - rows[i - 1].time > Math.max(30000, (r.resolution || 0) * 3)),
    )
  )
    return null;
  return interval(start.app, end.app, end.time - start.time);
}
export function comparable(
  a: ReturnType<typeof interval>,
  b: ReturnType<typeof interval>,
) {
  return (
    !!a &&
    !!b &&
    a.requests >= 30 &&
    b.requests >= 30 &&
    Math.min(a.rate, b.rate) >= Math.max(a.rate, b.rate) * 0.8 &&
    a.p95 != null &&
    b.p95 != null
  );
}
