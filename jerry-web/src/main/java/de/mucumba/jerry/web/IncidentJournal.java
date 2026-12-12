package de.mucumba.jerry.web;

import com.fasterxml.jackson.core.type.TypeReference;
import de.mucumba.jerry.core.Json;
import de.mucumba.jerry.core.MonitoringProfiles.Mode;
import de.mucumba.jerry.tomcat.TomcatAdapter;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.logging.*;
import org.apache.catalina.Context;

/**
 * Bounded operational markers. Only explicitly armed extended applications may start a diagnostic
 * lease. Payloads, thread names and stack dumps are never stored.
 */
final class IncidentJournal {
  private final JerryRuntime runtime;
  private final Path file, settings;
  private final Deque<Map<String, Object>> events = new ArrayDeque<>();
  private final Set<String> armed = new HashSet<>(),
      seen = new HashSet<>(),
      blocked = new HashSet<>();
  private final Map<String, Long> cooldown = new HashMap<>();
  private final Set<String> leases = new HashSet<>();
  private Map<String, String> states = new HashMap<>();
  private final int duration;

  IncidentJournal(JerryRuntime runtime) {
    this.runtime = runtime;
    duration =
        Math.min(
            runtime.config.number("monitor.diagnostic.maxSeconds", 900, 10, 3600),
            runtime.config.number("monitor.auto.seconds", 60, 10, 300));
    file = runtime.config.dataDirectory.resolve("incidents.json");
    settings = file.resolveSibling("diagnostic-opt-in.json");
    try {
      if (Files.exists(file) && Files.size(file) < 4194304)
        events.addAll(
            Json.MAPPER.readValue(
                Files.readAllBytes(file), new TypeReference<List<Map<String, Object>>>() {}));
      if (Files.exists(settings) && Files.size(settings) < 262144)
        armed.addAll(
            Json.MAPPER.readValue(
                Files.readAllBytes(settings), new TypeReference<List<String>>() {}));
    } catch (Exception e) {
      Logger.getLogger("Jerry").warning("Could not restore incident state");
    }
    record(null, "JERRY_START", null);
  }

  private static void save(Path path, Object value) throws java.io.IOException {
    Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
    Files.write(tmp, Json.MAPPER.writeValueAsBytes(value));
    try {
      Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (AtomicMoveNotSupportedException unsupported) {
      Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  synchronized void record(String id, String kind, Object detail) {
    long now = System.currentTimeMillis();
    while (!events.isEmpty()
        && (events.size() >= 256
            || ((Number) events.peekFirst().get("time")).longValue() < now - 30L * 86400000))
      events.removeFirst();
    events.add(Json.map("time", now, "app", id, "kind", kind, "detail", detail));
    try {
      save(file, events);
    } catch (Exception e) {
      Logger.getLogger("Jerry").warning("Could not persist incident markers");
    }
  }

  synchronized List<Map<String, Object>> events(String id) {
    List<Map<String, Object>> result = new ArrayList<>();
    for (Map<String, Object> e : events)
      if (e.get("app") == null || id.equals(e.get("app"))) result.add(e);
    return result;
  }

  synchronized boolean enabled(String id) {
    return armed.contains(id);
  }

  synchronized void enable(String id, boolean yes) throws java.io.IOException {
    if (yes && runtime.profiles.mode(id) != Mode.EXTENDED)
      throw new IllegalArgumentException("EXTENDED");
    Set<String> updated = new TreeSet<>(armed);
    if (yes) updated.add(id);
    else updated.remove(id);
    save(settings, updated);
    armed.clear();
    armed.addAll(updated);
    if (seen.isEmpty()) blocked.remove(id);
    else blocked.add(id);
    record(id, yes ? "AUTO_ON" : "AUTO_OFF", duration);
  }

  synchronized void changed(String id) {
    blocked.add(id);
    Mode mode = runtime.profiles.mode(id);
    record(id, mode.name(), null);
    if (mode == Mode.DIAGNOSTIC) {
      leases.add(id);
      long revision = runtime.profiles.revision(id);
      for (int delay : new int[] {0, 2, 5})
        runtime.scheduler.schedule(
            () -> {
              if (runtime.profiles.mode(id) != Mode.DIAGNOSTIC
                  || runtime.profiles.revision(id) != revision) return;
              List<Map<String, Object>> sample = runtime.telemetry.sampleThreads(id);
              if (runtime.profiles.mode(id) == Mode.DIAGNOSTIC
                  && runtime.profiles.revision(id) == revision) record(id, "THREADS", sample);
            },
            delay,
            TimeUnit.SECONDS);
    }
  }

  @SuppressWarnings("unchecked")
  synchronized void observe(Map<String, Object> data) throws Exception {
    for (String id : new ArrayList<>(leases))
      if (runtime.profiles.mode(id) != Mode.DIAGNOSTIC) {
        leases.remove(id);
        record(id, "DIAGNOSTIC_END", runtime.profiles.mode(id).name());
      }
    Set<String> current = new HashSet<>(), known = new HashSet<>();
    for (Map<String, Object> a :
        (List<Map<String, Object>>) ((Map<?, ?>) data.get("alerts")).get("active")) {
      String key = String.valueOf(a.get("key"));
      current.add(key);
      if (seen.add(key))
        record(null, "ALERT", Json.map("kind", a.get("kind"), "value", a.get("value")));
      if (Boolean.TRUE.equals(a.get("known"))) known.add(key);
    }
    for (String key : seen)
      if (!current.contains(key)) record(null, "RECOVERED", key.startsWith("pool:") ? "Pool" : key);
    seen.retainAll(current);
    Map<String, String> next = new HashMap<>();
    for (Context context : runtime.tomcat.contexts()) {
      String id = TomcatAdapter.id(context),
          state = context.getStateName() + " " + System.identityHashCode(context.getLoader());
      next.put(id, state);
      if (!states.isEmpty() && !state.equals(states.get(id)))
        record(id, context.getStateName(), context.getWebappVersion());
      if (!armed.contains(id) || !context.getState().isAvailable()) continue;
      boolean relevant = current.contains("errors") || current.contains("heap"),
          valid = known.contains("errors") || known.contains("heap");
      if (!current.isEmpty() && !valid) {
        Set<String> pools = runtime.tomcat.applicationPools(id);
        for (Map<String, Object> pool : (List<Map<String, Object>>) data.get("poolMetrics")) {
          if (!pools.contains(pool.get("id"))) continue;
          String key = "pool:" + pool.get("poolId");
          relevant |= current.contains(key);
          valid |= known.contains(key);
        }
      }
      if (!relevant) {
        blocked.remove(id);
        continue;
      }
      if (!valid
          || blocked.contains(id)
          || cooldown.getOrDefault(id, 0L) > System.currentTimeMillis()) continue;
      synchronized (runtime.profiles) {
        if (runtime.profiles.mode(id) != Mode.EXTENDED) continue;
        try {
          runtime.profiles.change(id, "DIAGNOSTIC", duration);
        } catch (IllegalStateException atCapacity) {
          continue;
        }
      }
      cooldown.put(id, System.currentTimeMillis() + 900000L);
      runtime.applications.changed(id);
      runtime.instrumentation.changed(id);
      record(id, "AUTO", duration);
      changed(id);
      runtime.audit.event("Jerry", "monitoring.auto", id, "OK");
    }
    states = next;
  }
}
