# Jerry screenshot guide

These screenshots show the published **Jerry 2.4.0** WAR on Tomcat 8.5.100 with Java 8. All accounts, applications, SQL rows, log entries and traffic come from a local test fixture. The controls available on your server depend on your roles and configuration. Click any image for the full view or choose **Deutsche Ansicht** for the German interface.

## Sign in

Jerry uses the Tomcat Realm for authentication. The sign-in page includes the Jerry logo and language selector. The example uses empty fields.

[![Jerry sign-in page with the language selector and empty credentials](screenshots/login.jpg)](screenshots/login.jpg)

[Deutsche Ansicht](screenshots/login.png)

## Dashboard

The dashboard summarizes instance health, local threshold warnings, heap usage, connector activity and recent history. Set the time range once at the top of the page. Each chart has its own CSV export.

[![JVM memory, traffic and local alerts on a shared time range](screenshots/dashboard.jpg)](screenshots/dashboard.jpg)

[Deutsche Ansicht](screenshots/dashboard.png)

## Incident timeline

Choose an application and a time to see the preceding 15 minutes and the following five minutes. Each sample links to the pool and nearby log entries when available.

[![Application request rate, latency, GC time and pool usage around an event](screenshots/incident-timeline.jpg)](screenshots/incident-timeline.jpg)

[Deutsche Ansicht](screenshots/incident-timeline.png)

### Call chain

In diagnostic mode, select a row to isolate one local trace. The fixture deliberately handles failing SQL, JMS and HTTP operations. Its outer request still completes with HTTP 200.

[![A local request with JDBC, JMS and HTTP calls filtered by trace ID](screenshots/call-chain.jpg)](screenshots/call-chain.jpg)

[Deutsche Ansicht](screenshots/call-chain.png)

## Applications

The application list shows deployed contexts, their status, sessions, request counters and the selected monitoring mode. Operators can open a context. Lifecycle controls depend on the assigned role.

[![Tomcat contexts, request counts and monitoring modes](screenshots/applications.jpg)](screenshots/applications.jpg)

[Deutsche Ansicht](screenshots/applications.png)

## Application monitoring modes

Each application starts with basic monitoring. An administrator can enable extended monitoring for that application or start a time-limited diagnostic session. The screen also explains optional HTTP, JMS and SQL instrumentation. It requires an adapter in the monitored application.

[![Basic, extended and timed diagnostics with automatic diagnosis turned off](screenshots/application-monitoring.jpg)](screenshots/application-monitoring.jpg)

[Deutsche Ansicht](screenshots/application-monitoring.png)

## Framework components

With extended monitoring enabled, Jerry displays supported, already initialized framework components. This example includes a Spring context, a Quartz scheduler and a local Spring JMS listener. JMS metrics describe the client inside the application. They do not report broker queue depth.

[![Spring contexts, a Quartz scheduler and a local JMS listener](screenshots/application-components.jpg)](screenshots/application-components.jpg)

[Deutsche Ansicht](screenshots/application-components.png)

The same application exposes a Spring executor and two Hibernate factories. Only one factory has statistics enabled.

[![Listener limits, executor capacity and Hibernate statistics](screenshots/application-jms.jpg)](screenshots/application-jms.jpg)

[Deutsche Ansicht](screenshots/application-jms.png)

## Connectors

Compare requests, errors and upload/download rates and cumulative volumes across connectors. Select a connector to see its throughput over the period chosen at the top of the page.

[![Request throughput and upload and download rates for the test connector](screenshots/connectors.jpg)](screenshots/connectors.jpg)

[Deutsche Ansicht](screenshots/connectors.png)

## Data sources and pools

The data-source view lists available JNDI resources and configured connections. Here two JNDI names share a pool. Grouping shows its capacity once. Four connections are checked out and one is idle. The configured maximum is twelve.

[![Shared pool grouped by resource with four busy connections out of twelve](screenshots/datasources.jpg)](screenshots/datasources.jpg)

[Deutsche Ansicht](screenshots/datasources.png)

## SQL workspace

The workspace provides a SQL editor, schema browser, result grid and CSV export. Each tab has its own connection. Autocommit is off when opened, with explicit commit and rollback controls. Completion suggests tables from the selected schema, columns after a table or common alias, and selected SQL functions. Use Ctrl+Space to open suggestions and the schema refresh button after schema changes. The example selects six services from a synthetic H2 table.

[![Sample SELECT in the SQL editor with six results and CSV export](screenshots/sql-workspace.jpg)](screenshots/sql-workspace.jpg)

[Deutsche Ansicht](screenshots/sql-workspace.png)

## Log Explorer

Read and search current and older logs, including rotated and GZIP-compressed files when available. A warning in `orders.log` shows a delayed carrier response. The next line records the successful retry.

[![An example order log with a shipping warning and its recovery](screenshots/logs.jpg)](screenshots/logs.jpg)

[Deutsche Ansicht](screenshots/logs.png)


## Upgrade comparison

Under **System & Diagnostics**, compare the local inventory with a JSON file in the browser. The example file represents a Tomcat 11 target. Three fields differ from the running instance, covering Java, the Servlet namespace and Tomcat. Test deployment separately.

[![Tomcat 8.5 inventory compared with sample Tomcat 11 data](screenshots/upgrade-comparison.jpg)](screenshots/upgrade-comparison.jpg)

[Deutsche Ansicht](screenshots/upgrade-comparison.png)
