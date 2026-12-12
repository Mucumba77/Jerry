import { useEffect, useState } from "react";
import { formatDate, formatNumber, route, Row } from "./api";
import {
  Chart,
  DataTable,
  ErrorBox,
  PageTitle,
  Panel,
  Refresh,
  useLoad,
} from "./components";
import { HistoryContext } from "./history";
import { t } from "./i18n";
import { comparable, interval, summarize } from "./incidentData";

function download(name: string, data: unknown) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(
    new Blob([JSON.stringify(data, null, 2)], { type: "application/json" }),
  );
  a.download = "jerry-" + name + ".json";
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}
function Preview({ data, name }: { data: Row; name: string }) {
  return (
    <details className="panel-padding">
      <summary>{t("Vorschau")} · JSON</summary>
      <pre className="incident-preview">{JSON.stringify(data, null, 2)}</pre>
      <button className="button" onClick={() => download(name, data)}>
        ↓ JSON
      </button>
    </details>
  );
}
export function Inventory() {
  const [open, setOpen] = useState(false),
    [other, setOther] = useState<Row | null>(null),
    [error, setError] = useState("");
  const current = useLoad<Row>(open ? "/inventory" : null);
  const original = current.data || {};
  const keys = [
    ...new Set([...Object.keys(original), ...Object.keys(other || {})]),
  ].sort();
  return (
    <Panel
      title={t("Upgrade-Vergleich")}
      description={t(
        "Inventare lokal vergleichen. Die Startfähigkeit separat testen.",
      )}
      actions={
        <button className="button" onClick={() => setOpen(!open)}>
          {open ? t("Schließen") : t("Öffnen")}
        </button>
      }
    >
      {open && (
        <>
          <ErrorBox error={error || current.error} />
          <div className="incident-tools">
            <label>
              {t("Vergleichen")} · JSON{" "}
              <input
                type="file"
                accept=".json"
                onChange={async (e) => {
                  const file = e.target.files?.[0];
                  if (!file) return;
                  setError("");
                  setOther(null);
                  try {
                    if (file.size > 2097152) throw Error();
                    const data = JSON.parse(await file.text());
                    if (
                      !data ||
                      typeof data.Java !== "string" ||
                      typeof data.Tomcat !== "string" ||
                      Object.values(data).some(
                        (v) =>
                          v !== null &&
                          !["string", "boolean", "number"].includes(typeof v),
                      )
                    )
                      throw Error();
                    setOther(data);
                  } catch {
                    setError(t("Ungültiges Inventar"));
                  }
                }}
              />
            </label>
          </div>
          {current.data && (
            <>
              <Preview name="inventory" data={original} />
              <DataTable
                id="upgrade"
                rows={keys
                  .filter((k) => !other || original[k] !== other[k])
                  .map((k) => ({
                    key: k,
                    local: String(original[k] ?? "—"),
                    file: String(other?.[k] ?? "—"),
                  }))}
                columns={[
                  { key: "key", label: t("Name") },
                  { key: "local", label: t("Aktuell") },
                  { key: "file", label: t("Datei") },
                ]}
              />
            </>
          )}
        </>
      )}
    </Panel>
  );
}

export default function Incidents({ params }: { params: URLSearchParams }) {
  const apps = useLoad<Row[]>("/applications");
  const [at, setAt] = useState(() =>
    Math.min(Date.now(), Math.max(0, Number(params.get("at"))) || Date.now()),
  );
  const current =
    apps.data?.find((a) => a.id === params.get("app")) ??
    apps.data?.find((a) => !a.self) ??
    apps.data?.[0];
  return (
    <>
      <PageTitle
        eyebrow={t("MONITORING")}
        title={t("Störungszeitachse")}
        description={t(
          "15 Minuten davor und 5 Minuten danach. JVM und Connectoren gelten für die gesamte Instanz.",
        )}
        actions={
          <button className="button" onClick={() => setAt(Date.now())}>
            {t("Jetzt")}
          </button>
        }
      />
      <ErrorBox error={apps.error} />
      <Panel>
        <div className="incident-tools">
          <select
            aria-label={t("Anwendung")}
            value={current?.id || ""}
            onChange={(e) => route("timeline", { app: e.target.value, at })}
          >
            {apps.data?.map((a) => (
              <option key={a.id} value={a.id}>
                {a.host} · {a.name || "ROOT"}
              </option>
            ))}
          </select>
          <input
            type="datetime-local"
            step="1"
            aria-label={t("Zeitpunkt")}
            value={new Date(at - new Date(at).getTimezoneOffset() * 60000)
              .toISOString()
              .slice(0, 19)}
            onChange={(e) => {
              const time = new Date(e.target.value).getTime();
              if (time > 0) setAt(Math.min(Date.now(), time));
            }}
          />
          {current && (
            <button
              className="text-button"
              onClick={() => route("applications", { app: current.id })}
            >
              {t("Anwendung")} →
            </button>
          )}
        </div>
      </Panel>
      {current && (
        <WindowView
          key={current.id + ":" + at}
          app={current}
          at={at}
          pick={setAt}
        />
      )}
    </>
  );
}

function WindowView({
  app,
  at,
  pick,
}: {
  app: Row;
  at: number;
  pick: (value: number) => void;
}) {
  const from = at - 900000,
    to = at + 300000;
  const info = useLoad<Row>("/applications/" + app.id + "/incidents");
  const [baseline, setBaseline] = useState("");
  const refreshIncidents = info.refresh;
  const prefix = app.host + "|" + app.path;
  const versions = new Map<string, string>([[app.id, app.name || "ROOT"]]);
  const history = useLoad<Row[]>(
    "/history?from=" +
      Math.max(0, from) +
      "&to=" +
      to +
      "&points=1600&view=incident",
  );
  const [cursor, setCursor] = useState<number | null>(null),
    [trace, setTrace] = useState<number | null>(null);
  const refreshHistory = history.refresh;
  useEffect(() => {
    if (Date.now() > to) return;
    const timer = setInterval(() => {
      void refreshHistory();
      void refreshIncidents();
      if (Date.now() >= to) clearInterval(timer);
    }, 30000);
    return () => clearInterval(timer);
  }, [to, refreshHistory, refreshIncidents]);
  const events: Row[] = (info.data?.events || []).slice().reverse();
  const telemetry = info.data?.telemetry;
  const [expired, setExpired] = useState(false);
  useEffect(() => {
    setExpired(false);
    const lease = info.data?.profile;
    if (lease?.mode !== "DIAGNOSTIC") return;
    const timer = setTimeout(
      () => {
        setExpired(true);
        void refreshIncidents();
      },
      lease.remainingSeconds * 1000 + 100,
    );
    return () => clearTimeout(timer);
  }, [info.data, refreshIncidents]);
  const spans: Row[] = [
    ...(expired ? [] : telemetry?.details || []),
    ...(telemetry?.jobs || []),
  ]
    .filter((r) => r.time >= from && r.time <= to)
    .sort((a, b) => a.time - a.durationMs - (b.time - b.durationMs));
  const samples: Row[] = (history.data || []).map((row) => {
    for (const a of row.applicationMetrics || []) {
      if (
        a.id &&
        (a.application === prefix || a.application?.startsWith(prefix + "##"))
      )
        versions.set(a.id, a.application.slice(app.host.length + 1) || "ROOT");
    }
    const pools: Row[] = (row.poolMetrics || []).filter((p: Row) =>
      info.data?.pools.includes(p.id),
    );
    const connector: Row[] = row.connectors || [];
    return {
      time: row.time,
      processStarted: row.processStarted,
      gap: row.gap,
      app: row.applicationMetrics?.find(
        (r: Row) => r.id === (row.time < at && baseline ? baseline : app.id),
      ),
      resolution: row.aggregation?.resolutionMs ?? row.sampleSeconds * 1000,
      gc: row.gc?.reduce((sum: number, g: Row) => sum + Math.max(0, g.time), 0),
      busy: row.connectorBusyWorkers,
      network:
        connector.length && connector.every((c) => c.requestCountRate != null)
          ? connector.reduce((n, c) => n + c.requestCountRate, 0)
          : null,
      pools: pools.filter(
        (p, i) => pools.findIndex((v) => v.poolId === p.poolId) === i,
      ),
      alerts: row.alerts?.active?.length,
    };
  });
  samples.forEach((s, i) => {
    const prev = samples[i - 1];
    if (
      !prev ||
      prev.processStarted !== s.processStarted ||
      s.gap ||
      s.time - prev.time > Math.max(30000, s.resolution * 3) ||
      (baseline && baseline !== app.id && prev.time < at && s.time >= at)
    )
      return;
    s.stats = interval(prev.app, s.app, s.time - prev.time);
    s.gcMs = s.gc >= prev.gc ? s.gc - prev.gc : null;
  });
  const before = summarize(
    samples.filter((s) => s.time >= at - 300000 && s.time < at),
  );
  const after = summarize(samples.filter((s) => s.time >= at));
  const deployed = events.find(
    (e) => e.time === at && e.kind.startsWith("DEPLOY"),
  );
  const markers = events.filter((e) => e.time >= from && e.time <= to);
  const report = {
    from,
    to,
    at,
    app: app.name,
    baseline: versions.get(baseline || app.id),
    before,
    after,
    comparable: comparable(before, after),
    events: markers.map((e) => ({
      time: e.time,
      kind: e.kind,
      durationMs: e.detail?.durationMs,
      threads: Array.isArray(e.detail)
        ? e.detail.map((th: Row) => ({
            thread: th.thread,
            state: th.state,
            owner: th.owner,
          }))
        : undefined,
    })),
    samples: samples.map((s) => ({
      time: s.time,
      stats: s.stats,
      gc: s.gcMs,
      busy: s.busy,
      network: s.network,
      alerts: s.alerts,
      pools: s.pools.map((p: Row) => ({
        active: p.active,
        idle: p.idle,
        max: p.max,
        waiting: p.waiting,
      })),
    })),
  };
  const actions = (
    <button className="button" onClick={() => route("logs", { from, to })}>
      {t("Log-Explorer")} →
    </button>
  );
  return (
    <HistoryContext.Provider value={null}>
      <ErrorBox error={info.error || history.error} />
      <Panel
        title={formatDate(from) + " – " + formatDate(to)}
        subtitle={t("Anwendung") + " · " + (app.name || "ROOT")}
        actions={
          <>
            {actions}
            <Refresh
              onClick={() => {
                void info.refresh();
                void history.refresh();
              }}
            />
          </>
        }
      >
        <div className="two-columns">
          <Chart
            points={samples}
            value={(r) => r.stats?.rate}
            label={t("Requests/s")}
            extra={[
              {
                label: t("Fehler/s"),
                color: "var(--chart-secondary)",
                value: (r) =>
                  r.stats?.rate != null
                    ? (r.stats.rate * (r.stats.errorRate ?? 0)) / 100
                    : null,
              },
            ]}
            cursor={cursor}
            onCursor={setCursor}
            onPick={pick}
          />
          <Chart
            points={samples}
            value={(r) => r.stats?.p95}
            label="HTTP p95 ≤ ms"
            extra={[
              {
                label: "GC · ms",
                color: "var(--chart-secondary)",
                value: (r) => r.gcMs,
              },
            ]}
            cursor={cursor}
            onCursor={setCursor}
            onPick={pick}
          />
        </div>
        <DataTable
          id="incident-samples"
          pageSize={5}
          searchable={false}
          empty={t("Keine Messwerte")}
          rows={samples.slice().reverse()}
          onRow={(s) => pick(s.time)}
          columns={[
            { key: "time", label: t("Zeit"), render: formatDate },
            {
              key: "stats",
              label: t("Requests"),
              render: (v) => formatNumber(v?.requests),
            },
            {
              key: "errors",
              label: t("Fehler"),
              render: (_, r) => formatNumber(r.stats?.errors),
            },
            { key: "gcMs", label: "GC · ms" },
            { key: "busy", label: t("Beschäftigte Connector-Worker") },
            {
              key: "network",
              label: "Σ HTTP/s",
              render: (v) => formatNumber(v, 2),
            },
            {
              key: "pools",
              label:
                t("Connection Pool") +
                " · " +
                t("Belegt") +
                " / " +
                t("Maximum"),
              render: (v) =>
                v?.map((p: Row) => (
                  <button
                    key={p.id}
                    className="text-button"
                    onClick={(e) => {
                      e.stopPropagation();
                      route("datasources", { source: p.id });
                    }}
                  >
                    {p.name} · {formatNumber(p.active, 1)} / {p.max ?? "—"} →
                  </button>
                )),
            },
            {
              key: "logs",
              label: t("Log-Explorer"),
              render: (_, r) => (
                <button
                  className="text-button"
                  onClick={(e) => {
                    e.stopPropagation();
                    route("logs", { from: r.time - 60000, to: r.time + 60000 });
                  }}
                >
                  ± 1 min →
                </button>
              ),
            },
          ]}
        />
        <Preview name="incident" data={report} />
      </Panel>
      <Panel
        title={t("Deployment-Vergleich")}
        subtitle={
          formatDate(at) +
          (deployed
            ? " · " +
              (deployed.detail?.version || "") +
              " · " +
              deployed.kind +
              " · " +
              deployed.detail?.durationMs +
              " ms"
            : "")
        }
        description={
          "± 5 min · " +
          (comparable(before, after)
            ? t("Vergleichbar")
            : t("Nicht vergleichbar")) +
          " · ≥ 30 " +
          t("Requests") +
          " · Δ ≤ 20 %"
        }
      >
        {versions.size > 1 && (
          <div className="incident-tools">
            <label>
              {t("Vorher")}{" "}
              <select
                value={baseline || app.id}
                onChange={(e) => setBaseline(e.target.value)}
              >
                {Array.from(versions, ([key, name]) => (
                  <option key={key} value={key}>
                    {name}
                  </option>
                ))}
              </select>
            </label>{" "}
            → {app.name || "ROOT"}
          </div>
        )}
        <DataTable
          id="comparison"
          searchable={false}
          rows={[
            { when: t("Vorher"), ...before },
            { when: t("Nachher"), ...after },
          ]}
          columns={[
            { key: "when", label: t("Zeit") },
            { key: "requests", label: t("Requests") },
            ...["rate", "errorRate", "average", "p95", "wait"].map(
              (key, i) => ({
                key,
                label: [
                  t("Requests/s"),
                  t("Fehler") + " %",
                  "Ø ms",
                  "p95 ≤ ms",
                  "JDBC · Ø " + t("Wartezeit") + " ms",
                ][i],
                render: (v: number) => formatNumber(v, 2),
              }),
            ),
          ]}
        />
      </Panel>
      <Panel
        title={t("Ereignisse")}
        description={t(
          "Ereignis auswählen, um das Zeitfenster zu verschieben.",
        )}
      >
        <DataTable
          id="incident-events"
          pageSize={10}
          rows={events}
          selectedRow={events.find((e) => e.time === at)}
          onRow={(r) => pick(r.time)}
          columns={[
            { key: "time", label: t("Zeit"), render: formatDate },
            { key: "kind", label: t("Typ") },
            {
              key: "detail",
              label: t("Details"),
              render: (v) =>
                Array.isArray(v)
                  ? v
                      .map(
                        (r) =>
                          r.thread +
                          " · " +
                          r.state +
                          " · " +
                          r.method +
                          (r.owner >= 0 ? " → " + r.owner : ""),
                      )
                      .join(", ") || "—"
                  : typeof v === "object" && v
                    ? Object.values(v).join(" · ")
                    : (v ?? "—"),
            },
          ]}
        />
      </Panel>
      <Panel
        title={t("Aufrufkette")}
        subtitle={t("Diagnose") + " · HTTP / Quartz / JDBC / JMS"}
        actions={
          trace ? (
            <button className="button" onClick={() => setTrace(null)}>
              {t("Alle anzeigen")}
            </button>
          ) : undefined
        }
      >
        <DataTable
          id="traces"
          empty={t("Keine Messwerte")}
          rows={spans.filter((s) => !trace || s.trace === trace)}
          onRow={(s) => setTrace(s.trace || null)}
          columns={[
            { key: "time", label: t("Zeit"), render: formatDate },
            { key: "trace", label: "Trace", render: (v) => v || "—" },
            {
              key: "span",
              label: "Span",
              render: (v, r) =>
                v ? (r.parent ? r.parent + " → " : "") + v : "—",
            },
            { key: "operation", label: t("Operation") },
            {
              key: "durationMs",
              label: t("Dauer ms"),
              render: (v) => formatNumber(v, 3),
            },
            { key: "status", label: t("Status") },
          ]}
        />
      </Panel>
    </HistoryContext.Provider>
  );
}
