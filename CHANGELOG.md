# Changelog

## 2.4.0

- Follow a warning through an application timeline with deployment markers, HTTP and JVM metrics, pool and log links, a before/after comparison and a local JSON report.
- Arm short, bounded diagnostic runs for specific extended applications. The new optional SDK correlates local HTTP, Quartz, JDBC and JMS spans and measures connection acquisition and hold times.
- Compare a local Tomcat inventory with a second instance offline. The inventory excludes JDBC URLs, credentials and request content.
- Resolve the statement under the cursor on the server. Keep active jobs out of idle expiry, support production confirmation and history limits, recover expired tabs and navigate variable-size results correctly.
- Check actual deployment startup, count native Tomcat workers, serialize live snapshots once, avoid overlapping polls and group shared pool aliases.
- Preserve time-weighted rates and extrema in chart history, cache closed archives, protect unrelated files during retention and fix log event filters and live scrolling.
- Improve small-screen layouts and translations. Split deployment, session, data source and SQL result code into separate components.
- Gate release publication on all five deployed WAR checks and verify the checksums of the tested artifacts.

## 2.1.5

- Build the Tomcat 11 WAR directly against Tomcat 11 and Jakarta Servlet 6.1 with Java 17 through the `jerry-tomcat11` Maven module.
- Collect registered JMX pool metrics in the background before anyone opens the Data Sources view. Global resources and their ResourceLinks share a pool identity.
- Open SQL workspaces concurrently across independent pools. Return JDBC connections that arrive after the request times out.
- Keep incomplete lines pending in live logs and display them when the line ending is written. Preserve live cursors across appends on Linux.

## 2.1.4

- Align the sidebar logo with the start of the navigation, respecting the interface direction.

## 2.1.3

- Reduce the centered login logo to 65% and the sidebar logo to 50% of their previous size.
- Reduce the logo shown in the project README to 50% of its previous size.

## 2.1.2

- Add the Jerry mouse and monitoring logo to the application, login pages and project README.
- Center the logo above the login form and blend its sidebar variant into both themes.
- Allow the login logo to load before authentication and verify it in the Tomcat integration suite.

## 2.1.1

- Resolve JNDI data sources from current Tomcat resource declarations, rejecting URL-style or traversal names.
- Validate application resource paths and restrict JSP source access to discovered JSP files.
- Add regression checks for forged JNDI names, resource traversal and SQL-like quoted metadata identifiers.

## 2.1.0

- Added SQL completion for tables, columns, common aliases and selected dialect-specific functions. Column metadata is loaded only when needed and cached per connection and schema.
- Added a lightweight JDBC metadata request for editor completion and browser-level completion checks.

## 2.0.0

- Renamed Jerry's Java packages and Maven group to `de.mucumba.jerry`.
- Added versioned distributions for Tomcat 8.5, 9, 10.0, 10.1 and 11, including separate Jakarta and legacy JMS adapter variants.
- Introduced a neutral slate and teal theme and locally packaged interface language catalogs.
- Added platform compatibility checks, English source documentation and formatting.

**Upgrade:** recompile monitored applications against the matching 2.0 instrumentation JAR. The package names and cross-application bridge key changed; the 1.x adapter does not report telemetry to Jerry 2.0.
