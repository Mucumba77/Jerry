# Investigating incidents in Jerry 2.4

## From a warning to an application

1. Open a dashboard warning as an operator or administrator, or choose **Incident timeline** in the sidebar. Check the host, application and version in the selector. An instance alert can have multiple possible causes.
2. Select a timestamp, event or chart point. The window spans the preceding 15 minutes and the following five minutes. Its centre stays fixed. While the window is still filling, Jerry reloads it every 30 seconds. Refresh manually for an immediate update.
3. Inspect the application request rate, error count and latency. GC time, connectors and busy workers describe the whole JVM or server. Pool membership reflects current JNDI and ResourceLink declarations. Shared pools can also serve other applications.
4. Choose a pool for its history. Open the log explorer for the window or select a row’s one-minute radius. Choose the files to search and start the search. Log timestamps must be recognizable. A time match alone does not establish a causal link.
5. Expand the JSON preview before saving the report. It contains the application name, time range, counters, comparison, event kinds and reduced thread information. It omits SQL, log bodies, full stacks, method names, message contents, headers, JDBC URLs and credentials. Review names and operational data before sharing.

### Deployment markers

Jerry checks the actual context state after HostConfig returns. It waits up to three additional seconds for confirmation. A missing confirmation requires checking the application state. A failed deployment can leave a WAR and a stopped context for inspection. Jerry does not automatically retry or remove them.

Choose a deployment event. The comparison uses the nearest five minutes on either side. If multiple versions have been observed on the same host and path, select the baseline version. Each interval needs at least a minute of continuous measurements and 30 requests. The smaller request rate must reach 80% of the larger one. Jerry reports a histogram upper bound for p95 and uses interval differences for cumulative counts. Missing measurements, restarts or different loads can prevent a comparison. The JDBC wait column requires the optional adapter.

## Monitoring modes

| Mode | Scope |
| --- | --- |
| Basic | Default. Local server counters, application request histograms, lifecycle markers and configured alerts. |
| Extended | Explicit per-application setting. Reads initialized framework components and aggregates installed client adapters. Also shows recent Quartz completions and misfires. |
| Diagnostic | A time-limited lease. Successful calls are sampled. Errors receive priority. Local trace, span and parent IDs link observed calls. Expiry returns to the previous baseline. |

An administrator can enable automatic diagnosis **only** on an extended application. A known, active heap or HTTP error alert applies to the whole instance. A pool alert must match an associated pool. Alert delays are configured in **System & Diagnostics**. Wait for a clear condition before rearming. The cooldown is 15 minutes per application in the current Jerry process. The default automatic lease is 60 seconds, configurable through `monitor.auto.seconds` (10–300) and capped by `monitor.diagnostic.maxSeconds`. The simultaneous application limit also applies. Stop a running diagnosis in **Applications → Monitoring**. Switching to Basic removes the automatic opt-in.

Jerry attempts three snapshots at 0, 2 and 5 seconds. Each includes up to 16 live, tracked threads with state, top method and lock owner. Idle applications may yield empty snapshots. The local journal keeps up to 256 markers, trims entries older than 30 days when writing and stores the thread snapshots with those markers. Detailed call events remain in memory. Journal and opt-in files are in the configured data directory. Restrict its permissions. A restart preserves the opt-in and extended baseline, but ends active leases.

Use the matching 2.4 SDK for JDBC wait, connection hold, execution and optional asynchronous context propagation. See [integration examples](instrumentation.md). Timing scopes can overlap. A parent can be absent due to sampling, expiry or queue limits. The JMS adapter measures local client activity only.

## SQL safeguards

Set `environment.name` to an unambiguous name such as Test or Production. With `environment.production=true`, Jerry requests confirmation for a writable connection and execution on a writable tab. Use a database account with restricted grants and the configured `readOnlyEnforced` setting for a read-only profile. Confirmation is an operator aid. Database grants enforce permissions.

Ctrl+Enter previews the current statement or selection through the server parser. Select one statement explicitly if its boundary is unclear. Ctrl+Shift+Enter runs the entire script with a count confirmation for multiple statements. A procedural block can itself contain several operations. Autocommit starts off. Idle expiry ignores queued work, running statements, metadata reads and exports. Transaction and statement timeouts still apply. Reconnecting an expired tab preserves the draft and opens a new transaction context without replaying SQL.

Personal history includes literals. Set `sql.history.enabled=false` to disable it or choose `sql.history.days` (1–365, default 30). History is trimmed on load and save. Inactive users’ files are only updated on their next access. Saved scripts are separate. Changing the environment label does not partition existing storage. Give each environment its own data directory.

## History and migration

The period selector controls all history charts on the page. Ranges show stored minima and maxima around the mean. Rates are weighted by observed time. Chart CSV includes resolution when available. Pre-upgrade archives cannot reconstruct peaks they never recorded. Data availability also depends on retention and disk limits.

For an upgrade, open **System & Diagnostics → Upgrade comparison** as administrator. Preview and download an inventory on the old instance, then load it on the target. The browser compares that file with the current instance locally. Differences include Java, Tomcat, Servlet API, connector names, JNDI declarations, observed pool limits and bridge readiness. These are configuration differences. Validate application startup and traffic separately.
