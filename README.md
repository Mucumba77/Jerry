# Jerry

<img src="frontend/public/jerry-logo.png" alt="Jerry — Tomcat monitoring" width="220">

Jerry runs inside Apache Tomcat as a single WAR. Follow a slow request from a dashboard warning to its application, compare response times around a deployment and check the connection pool and logs for the same interval. Basic monitoring runs locally without an external database or broker.

[Download Jerry 2.4.0](https://github.com/Mucumba77/Jerry/releases/tag/v2.4.0) · [English guide](https://github.com/Mucumba77/Jerry/wiki/EN-Home) · [Deutsches Handbuch](https://github.com/Mucumba77/Jerry/wiki) · [Release notes](CHANGELOG.md)

[![Build](https://github.com/Mucumba77/Jerry/actions/workflows/build.yml/badge.svg)](https://github.com/Mucumba77/Jerry/actions/workflows/build.yml) [![CodeQL](https://github.com/Mucumba77/Jerry/actions/workflows/codeql.yml/badge.svg)](https://github.com/Mucumba77/Jerry/actions/workflows/codeql.yml)

## Choose a distribution

Choose the build for your Tomcat family. Download the matching checksum and verify the WAR before deployment.

| WAR | Target | Minimum Java | Servlet namespace | Checksum |
| --- | --- | --- | --- | --- |
| [`jerry-2.4.0-tomcat85.war`](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat85.war) | Tomcat 8.5 | 8 | `javax` | [SHA-256](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat85.war.sha256) |
| [`jerry-2.4.0-tomcat9.war`](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat9.war) | Tomcat 9.0 | 8 | `javax` | [SHA-256](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat9.war.sha256) |
| [`jerry-2.4.0-tomcat100.war`](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat100.war) | Tomcat 10.0 | 8 | `jakarta` | [SHA-256](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat100.war.sha256) |
| [`jerry-2.4.0-tomcat101.war`](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat101.war) | Tomcat 10.1 | 11 | `jakarta` | [SHA-256](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat101.war.sha256) |
| [`jerry-2.4.0-tomcat11.war`](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat11.war) | Tomcat 11.0 | 17 | `jakarta` | [SHA-256](https://github.com/Mucumba77/Jerry/releases/download/v2.4.0/jerry-2.4.0-tomcat11.war.sha256) |

Tomcat 8.5 and 10.0 have reached end of support. The Tomcat 10 builds use Apache's Jakarta EE migration tool. The Tomcat 11 WAR is compiled directly against Tomcat 11 and Jakarta Servlet 6.1 with Java 17. Jerry uses Tomcat internals, so verify the intended patch level and providers in a staging environment before production deployment.

## Install

1. Copy the appropriate WAR to `$CATALINA_BASE/webapps/jerry.war`.
2. Assign at least the `jerry-admin` role to an account in your Tomcat Realm. [Example Realm configuration](docs/tomcat-users.example.xml). Jerry does not create a default account or password.
3. Start Tomcat and open `https://your-server/jerry/` through your secured administrative access path.

Jerry's `META-INF/context.xml` requires `privileged="true"` to inspect its host Tomcat. If an external Context descriptor overrides it, use [docs/jerry.xml](docs/jerry.xml). Grant the service account access only to the log roots and storage it needs. Configure a trusted reverse proxy and HTTPS correctly; do not expose this administrative console directly to untrusted networks. SQL users operate with the permissions of the selected database account.

The optional configuration file is `$CATALINA_BASE/conf/jerry.properties`; [docs/jerry.properties.example](docs/jerry.properties.example) lists the settings. The default data directory is `$CATALINA_BASE/data/jerry`. Credentials can be read from environment variables. Jerry has no mandatory external database or broker.

## Investigate an incident

1. Open a warning or **Incident timeline** and choose the affected application. Inspect the 15 minutes before and five minutes after the event.
2. Select a deployment marker to compare error rates and latency at similar load. Follow a pool link or open the corresponding time range in **Log Explorer**.
3. Preview the local JSON report before sharing. Automatic diagnostics are off by default. An administrator can enable them for individual applications in Extended mode.

[Incident walkthrough](docs/OPERATIONS-2.4.md) · [Anleitung auf Deutsch](docs/BETRIEB-2.4.md)

## Capabilities

- Compare Tomcat inventories in the browser to find changes in Java, connectors, JNDI resources and pool limits before an upgrade.
- Local correlation of instrumented JDBC, HTTP and JMS client calls with servlet requests and Quartz jobs. The optional 2.4 adapter adds JDBC wait and hold timings and explicit asynchronous hand-off.
- JVM, heap, GC, request processor, connector, thread, cluster and pool monitoring with local history and CSV chart exports.
- Application lifecycle, sessions, servlet mappings, JSP compilation, scoped JMX inspection and framework monitoring.
- SQL workspace with multiple tabs, schema browsing, explicit transactions, script execution, syntax highlighting, table/column/function completion and CSV export. Autocommit is off when a connection opens. Use Ctrl+Space for suggestions, Ctrl+Enter for one statement and Ctrl+Shift+Enter for a script. Production confirmations and history retention are configurable.
- Log explorer for current, rotated and GZIP-compressed files; searches and file access are bounded to configured roots.
- Configurable local warnings for heap, observed pool usage and HTTP error rates. Warnings do not send external notifications.
- Basic monitoring is enabled by default. Extended monitoring is enabled per application, while diagnostic mode is a time-limited lease. Optional HTTP, JMS and JDBC adapters require explicit integration in the monitored application; see [instrumentation.md](docs/instrumentation.md).

The interface offers German, English, French, Spanish, Italian, Russian, Portuguese, Dutch, Polish, Turkish, Chinese, Japanese and Arabic. The selected language is stored in the browser and translation catalogs are packaged locally. Translations are machine-assisted and need community review; some dynamic messages supplied by drivers or the server may remain in their original language.

## Screenshots

These views show the **Jerry 2.4.0** release running on Tomcat 8.5.100 with sample applications and data. Select an image to open it at full size. The [screenshot guide](docs/SCREENSHOTS.md) explains each example and links to the German views.

| Dashboard | Incident timeline |
| --- | --- |
| [![JVM memory, traffic and local alerts on a shared time range](docs/screenshots/dashboard.jpg)](docs/screenshots/dashboard.jpg) | [![Application request rate, latency, GC time and pool usage around an event](docs/screenshots/incident-timeline.jpg)](docs/screenshots/incident-timeline.jpg) |
| **Deployed applications** | **Data sources and pools** |
| [![Tomcat contexts, request counts and monitoring modes](docs/screenshots/applications.jpg)](docs/screenshots/applications.jpg) | [![Shared pool grouped by resource with four busy connections out of twelve](docs/screenshots/datasources.jpg)](docs/screenshots/datasources.jpg) |
| **Monitoring modes** | **Application components** |
| [![Basic, extended and timed diagnostics with automatic diagnosis turned off](docs/screenshots/application-monitoring.jpg)](docs/screenshots/application-monitoring.jpg) | [![Spring contexts, a Quartz scheduler and a local JMS listener](docs/screenshots/application-components.jpg)](docs/screenshots/application-components.jpg) |
| **JMS, executors and Hibernate** | **Connector traffic** |
| [![Listener limits, executor capacity and Hibernate statistics](docs/screenshots/application-jms.jpg)](docs/screenshots/application-jms.jpg) | [![Request throughput and upload and download rates for the test connector](docs/screenshots/connectors.jpg)](docs/screenshots/connectors.jpg) |
| **SQL workspace** | **Log Explorer** |
| [![Sample SELECT in the SQL editor with six results and CSV export](docs/screenshots/sql-workspace.jpg)](docs/screenshots/sql-workspace.jpg) | [![An example order log with a shipping warning and its recovery](docs/screenshots/logs.jpg)](docs/screenshots/logs.jpg) |
| **Call chain** | **Upgrade comparison** |
| [![A local request with JDBC, JMS and HTTP calls filtered by trace ID](docs/screenshots/call-chain.jpg)](docs/screenshots/call-chain.jpg) | [![Tomcat 8.5 inventory compared with sample Tomcat 11 data](docs/screenshots/upgrade-comparison.jpg)](docs/screenshots/upgrade-comparison.jpg) |

<details>
<summary>Sign-in page and language selector</summary>

[![Jerry sign-in page with the language selector and empty fields](docs/screenshots/login.jpg)](docs/screenshots/login.jpg)

</details>

## Build from source

Build all distributions with **JDK 8 and JDK 17**, Maven 3.9 and Node.js 22 or later. Tomcat only needs the runtime shown in the table. The build downloads the Apache Jakarta migration tool for Tomcat 10 and the optional Jakarta instrumentation JARs.

```sh
export JAVA_HOME=/path/to/jdk8
export JAVA17_HOME=/path/to/jdk17
sh build.sh
```

On Windows, set `JAVA_HOME` and `JAVA17_HOME` and run `./build.ps1`. Versioned WARs and their SHA-256 files are written to `dist/`. There are separate instrumentation JARs for Java EE, Jakarta EE and Jakarta Servlet applications that still use `javax.jms`. Use the matching 2.4 adapter for JDBC wait and hold times. Jerry 1.x adapters use a different package and bridge identifier.

To build a single target, first run `npm ci` and `npm run build` in `frontend`. From the repository root, use one of these Maven builds.

| Target | Maven command | Artifact |
| --- | --- | --- |
| Tomcat 8.5 and 9 with JDK 8 | `mvn clean verify` | `jerry-web/target/jerry.war` |
| Tomcat 11 with JDK 17 | `mvn -Ptomcat11 -pl :jerry-tomcat11 -am clean verify` | `jerry-tomcat11/target/jerry.war` |

[Architecture and compatibility notes](docs/ARCHITECTURE.md) describe the modules and platform tests. A detailed German reference is retained in [docs/REFERENCE.de.md](docs/REFERENCE.de.md).

## Security and support

Use Tomcat roles to separate viewer, operator, SQL and administrator access. JDBC read-only access requires a database account that is actually restricted by the database; JDBC's advisory read-only flag is not a security boundary. Some actions, including deployment and thread interruption, affect live applications. Additional application monitoring and database statistics have overhead that depends on the workload.

See [SECURITY.md](SECURITY.md), [CONTRIBUTING.md](CONTRIBUTING.md), [NOTICE.md](NOTICE.md) and the documentation directory. The test environment in [docs/TESTUMGEBUNG.md](docs/TESTUMGEBUNG.md) is isolated and uses local fixture credentials; never reuse them for production.

For help and feature proposals see [SUPPORT.md](SUPPORT.md) and [ROADMAP.md](ROADMAP.md); contributions follow the [Code of Conduct](CODE_OF_CONDUCT.md). Automated tests cover representative platforms and fixtures, not every provider combination or production workload.

## License

Jerry is an independent implementation. PSI Probe served as a functional reference. Jerry includes no PSI Probe source code or libraries.

Jerry is licensed under the [Apache License 2.0](LICENSE). Third-party components retain their own licenses; see [NOTICE.md](NOTICE.md).
