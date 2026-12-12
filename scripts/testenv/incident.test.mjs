import { test } from "node:test";
import assert from "node:assert/strict";
import {
  interval,
  comparable,
  summarize,
} from "../../frontend/src/incidentData.ts";
import { chartCsv } from "../../frontend/src/chartData.ts";
test("p95 is calculated from interval histograms and excludes prior spikes", () => {
  const a = {
    since: 10,
    nanos: 1e9,
    requests: 20,
    errors: 3,
    histogram: [0, 0, 0, 20],
    wait: { since: 1, nanos: 0, calls: 1 },
  };
  const b = {
    since: 10,
    nanos: 1.04e9,
    requests: 60,
    errors: 5,
    histogram: [0, 38, 2, 20],
    wait: { since: 1, nanos: 4e6, calls: 3 },
  };
  const value = interval(a, b, 5000);
  assert.equal(value.average, 1);
  assert.equal(value.errorRate, 5);
  assert.equal(value.p95, 2);
  assert.equal(value.wait, 2);
  assert.equal(interval(a, { ...b, since: 20 }, 5000), null);
  assert.ok(comparable(value, value));
  assert.ok(!comparable(value, interval(a, b, 3000)));
  assert.ok(!comparable(value, { ...value, requests: 5 }));
  assert.equal(
    summarize([
      { time: 0, app: a },
      { time: 60000, app: b, stats: value },
    ]),
    null,
  );
});
test("CSV exports min, max and resolution", () => {
  const rows = chartCsv(
    [{ time: 1, value: 20, low: 3, high: 120, resolution: 60000, extra: [42] }],
    "mean",
    ["idle"],
  );
  assert.match(rows, /;20;3;120;60000;42/);
});
