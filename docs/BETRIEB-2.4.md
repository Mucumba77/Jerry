# Jerry 2.4 im Betrieb

## Eine Warnung untersuchen

Öffne im Dashboard die **Störungszeitachse** über den Link an einer Warnung. Prüfe zuerst Host, Anwendung und Version. Die Zeitachse ist für Operatoren und Administratoren sichtbar.

1. Wähle eine Uhrzeit, einen Messpunkt oder ein Ereignis aus. Jerry zeigt die 15 Minuten davor und die fünf Minuten danach. Der Bezugspunkt bleibt fest. Solange das Fenster noch läuft, ergänzt Jerry alle 30 Sekunden weitere Messwerte.
2. Vergleiche die Request-Rate mit Fehlern und Antwortzeiten. GC und Connectoren beziehen sich auf die gesamte Instanz. Pools können mehrere Anwendungen bedienen. Jerry verwendet die aktuellen JNDI-Zuordnungen. Eine zeitliche Übereinstimmung allein belegt keine Ursache.
3. Öffne den Pool über seinen Namen oder springe in den **Log-Explorer**. Der Link am einzelnen Messpunkt setzt einen Suchbereich von jeweils einer Minute davor und danach. Wähle die passenden Dateien und starte die Suche. Dafür muss Jerry die Zeitstempel im Log erkennen.
4. Öffne die JSON-Vorschau. Der lokale Bericht enthält Anwendungsnamen, Messwerte, Ereignistypen und reduzierte Thread-Informationen. Er lässt Rohlogs, vollständige Stacks, Klassennamen, SQL-Texte, Header, Nachrichteninhalte und JDBC-URLs weg. Prüfe vor einer Weitergabe die enthaltenen Betriebsdaten.

## Deployments vergleichen

Jerry prüft nach dem Aufruf des Tomcat-Deployers zusätzlich den Status des Contexts. Bis zu drei weitere Sekunden wartet Jerry auf die Bestätigung. Bei unbestätigtem Start den Anwendungsstatus kontrollieren. Nach einem Fehler können die WAR und ein gestoppter Context für die Untersuchung liegen bleiben.

Wähle die Versionsmarke im Abschnitt **Ereignisse**. Der Vergleich nutzt bis zu fünf Minuten je Seite. Bei parallelen Versionen unter demselben Host und Pfad kannst du die vorherige Version auswählen, sofern Messwerte vorliegen. Für einen belastbaren Vergleich verlangt Jerry pro Seite mindestens eine Minute zusammenhängender Messungen und 30 Requests. Die kleinere Request-Rate muss mindestens 80 Prozent der größeren erreichen. Der p95-Wert ist die Obergrenze des Histogramm-Intervalls. Die JDBC-Wartezeit setzt den optionalen Adapter voraus.

## Betriebsarten und automatische Diagnose

| Modus | Umfang |
| --- | --- |
| Basis | Standard. Lokale JVM-, Anwendungs-, Connector- und Poolwerte sowie Warnungen und Ereignismarken. |
| Erweitert | Freigabe je Anwendung. Initialisierte Framework-Komponenten, Quartz-Historie und aggregierte Adapterwerte. |
| Diagnose | Zeitlich begrenzte Stichproben mit lokaler Aufrufzuordnung. Anschließend gilt wieder der vorherige Modus. |

Die automatische Diagnose ist standardmäßig aus. Aktiviere sie als Administrator unter **Anwendungen → Anwendung → Monitoring** im Modus **Erweitert**. Berücksichtige dabei, dass Heap- und HTTP-Warnungen für die ganze Instanz gelten. Eine Poolwarnung muss zur Anwendung passen. Die Verzögerung der Warnregel unter **System & Diagnose** entscheidet, wann eine Warnung aktiv wird.

Eine automatische Diagnose läuft standardmäßig 60 Sekunden. `monitor.auto.seconds` erlaubt 10 bis 300 Sekunden. Die allgemeine Diagnosedauer und das Limit gleichzeitig untersuchter Anwendungen gelten weiterhin. Eine neue automatische Auslösung setzt eine zwischenzeitliche Entwarnung und eine Pause von 15 Minuten voraus. Die Pause gilt innerhalb des laufenden Jerry-Prozesses. Eine laufende Diagnose kannst du im Monitoring stoppen. Ein Wechsel zu Basis entfernt die Freigabe.

Bei 0, 2 und 5 Sekunden versucht Jerry, jeweils bis zu 16 gerade erfasste Threads mit Zustand, oberster Methode und Sperreninhaber zu lesen. Ohne laufende Aufrufe kann eine Stichprobe leer bleiben. Das lokale Journal `incidents.json` speichert bis zu 256 Marken einschließlich der Thread-Stichproben. Beim Schreiben entfernt Jerry Einträge über 30 Tage. Schütze das Datenverzeichnis vor unbefugtem Zugriff. Neustarts beenden aktive Diagnosen. Die Freigabe und die Einstellung Erweitert bleiben gespeichert.

Unter **Aufrufkette** filtert ein Klick auf eine Zeile nach Trace-ID. Zuordnungen gelten lokal in derselben Anwendung. Für ausgehendes HTTP, JDBC, JMS und die explizite Weitergabe an asynchrone Aufgaben verwende den passenden [Adapter 2.4](instrumentation.md). Bei ActiveMQ werden die Clients beobachtet. Sampling, Speichergrenzen und auslaufende Diagnosen können Lücken verursachen.

## SQL-Arbeitsplatz

- Vergib mit `environment.name` einen eindeutigen Instanznamen. `environment.production=true` fordert vor dem Öffnen einer schreibfähigen Verbindung und vor dem Ausführen darauf eine Bestätigung. Verwende für reine Lesezugriffe ein Datenbankkonto mit eingeschränkten Rechten und die konfigurierte Kennzeichnung `readOnlyEnforced`.
- **Strg+Enter** prüft die Anweisung am Cursor oder die Auswahl. Markiere bei mehrdeutigen Grenzen genau eine Anweisung. **Strg+Umschalt+Enter** führt das vollständige Skript aus. Bei mehreren Anweisungen zeigt Jerry vorab die Anzahl. Auch ein einzelner prozeduraler Block kann mehrere Operationen enthalten.
- Autocommit ist zu Beginn aus. Laufende und wartende Abfragen, Exporte und Metadatenabrufe gelten als Aktivität. Abfrage- und Transaktionslimits gelten unabhängig davon. Nach einem Ablauf kannst du den Entwurf erneut verbinden. Die vorige Transaktion endet und Jerry wiederholt kein SQL automatisch.
- Im persönlichen Verlauf stehen vollständige SQL-Texte mit Literalen. Mit `sql.history.enabled=false` schaltest du ihn aus. `sql.history.days` begrenzt ihn auf 1 bis 365 Tage, standardmäßig 30. Jerry bereinigt beim Laden und Speichern. Bei inaktiven Konten bleiben alte Dateien bis zum nächsten Zugriff erhalten. Gespeicherte Skripte bleiben getrennt. Nutze pro Umgebung ein eigenes Datenverzeichnis.

## Historie und Upgrade

Die Auswahl oben auf der Seite gilt für alle Verlaufsgrafiken. Die Bänder zeigen gespeicherte Minima und Maxima. Raten sind nach Messdauer gewichtet. CSV enthält die Auflösung, soweit vorhanden. Frühere Archive können verlorene Spitzen nicht nachträglich rekonstruieren.

Öffne als Administrator **System & Diagnose → Upgrade-Vergleich**, prüfe die Vorschau und lade das Inventar herunter. Öffne den Vergleich auf der Zielinstanz und wähle die Datei. Der Browser vergleicht sie lokal. Unterschiede betreffen Java, Tomcat, Servlet-API, Connectoren, JNDI-Namen, beobachtete Poolgrenzen und die aktive Monitoring-Brücke. Prüfe Start und Lastverhalten der Anwendungen anschließend separat.
