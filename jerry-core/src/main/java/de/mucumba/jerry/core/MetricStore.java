package de.mucumba.jerry.core;

import com.fasterxml.jackson.core.type.TypeReference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Persists bounded-resolution local monitoring samples and serves time-window queries. */
public final class MetricStore {
  private final Config config;
  private final Path directory;
  private long minute = -1, lastCleanup;
  private final List<Map<String, Object>> bucket = new ArrayList<>();

  public MetricStore(Config config) throws IOException {
    this.config = config;
    directory = config.dataDirectory.resolve("metrics");
    Files.createDirectories(directory);
    prune();
  }

  /** Persists a sample and maintains the lower-resolution minute archive. */
  public synchronized void append(Map<String, Object> data) throws IOException {
    long time = ((Number) data.get("time")).longValue();
    String hour =
        DateTimeFormatter.ofPattern("yyyy-MM-dd-HH")
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(time));
    write(directory.resolve("raw-" + hour + ".jsonl"), data);
    long current = time / 60000;
    if (minute != current && !bucket.isEmpty()) {
      Map<String, Object> summary = MetricRollup.merge(bucket, 60000L);
      String day =
          DateTimeFormatter.ISO_LOCAL_DATE
              .withZone(ZoneOffset.UTC)
              .format(Instant.ofEpochMilli(((Number) summary.get("time")).longValue()));
      write(directory.resolve("minute-" + day + ".jsonl"), summary);
      bucket.clear();
    }
    minute = current;
    bucket.add(data);
    if (time - lastCleanup > 60000) {
      prune();
      lastCleanup = time;
    }
  }

  private static void write(Path file, Map<String, Object> data) throws IOException {
    Files.write(
        file,
        (Json.MAPPER.writeValueAsString(data) + "\n").getBytes(StandardCharsets.UTF_8),
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
  }

  private final MetricReader reader = new MetricReader();
  private final Object cacheLock = new Object();
  private final java.util.LinkedHashMap<String, byte[]> cache =
      new java.util.LinkedHashMap<>(32, .75f, true);
  private int cacheBytes;

  /** Retain compact, immutable ten-minute blocks for completed archives only. */
  private List<Map<String, Object>> reduced(Path file, long deadline, String view)
      throws IOException {
    synchronized (cacheLock) {
      String key =
          view
              + ":"
              + file.toString()
              + ":"
              + Files.size(file)
              + ":"
              + Files.getLastModifiedTime(file).toMillis();
      byte[] cached = cache.get(key);
      if (cached != null)
        return Json.MAPPER.readValue(cached, new TypeReference<List<Map<String, Object>>>() {});
      List<Map<String, Object>> result = new ArrayList<>(), group = new ArrayList<>();
      reader.scan(
          file,
          0,
          Long.MAX_VALUE,
          deadline,
          view,
          row -> {
            if (!group.isEmpty()
                && ((Number) row.get("time")).longValue() / 600000
                    != ((Number) group.get(0).get("time")).longValue() / 600000) {
              result.add(MetricRollup.merge(group, 600000));
              group.clear();
            }
            group.add(row);
          });
      if (!group.isEmpty()) result.add(MetricRollup.merge(group, 600000));
      byte[] bytes = Json.MAPPER.writeValueAsBytes(result);
      cache.put(key, bytes);
      cacheBytes += bytes.length;
      while (cacheBytes > 12 * 1024 * 1024 || cache.size() > 64)
        cacheBytes -= cache.remove(cache.keySet().iterator().next()).length;
      return result;
    }
  }

  static void check(long deadline) throws IOException {
    if (System.currentTimeMillis() > deadline)
      throw new IOException("Historienabfrage überschreitet das Zeitlimit. Zeitraum eingrenzen.");
  }

  private static final class Window {
    final List<Map<String, Object>> points = new ArrayList<>(), group = new ArrayList<>();
    final long from, to, resolution;
    final int limit;
    long index = -1;

    Window(long from, long to, long resolution, int limit) {
      this.from = from;
      this.to = to;
      this.resolution = resolution;
      this.limit = limit;
    }

    void accept(Map<String, Object> point) {
      if (point == null) return;
      long time = ((Number) point.get("time")).longValue();
      if (time < from || time > to) return;
      // Preserve the actual first counter observation for transfer deltas.
      // Assign the other samples to at most limit - 1 buckets.
      if (points.isEmpty()) {
        points.add(point);
        return;
      }
      long next = Math.min(limit - 2, (time - from) / resolution);
      if (index != next) flush();
      if (group.size() >= 120) {
        Map<String, Object> partial = MetricRollup.merge(group, resolution);
        group.clear();
        group.add(partial);
      }
      group.add(point);
      index = next;
    }

    void flush() {
      if (group.isEmpty()) return;
      if (group.size() == 1) points.add(group.get(0));
      else {
        Map<String, Object> merged = MetricRollup.merge(group, resolution);
        points.add(merged);
      }
      group.clear();
    }

    List<Map<String, Object>> finish() {

      flush();
      return points;
    }
  }

  public List<Map<String, Object>> query(long from, long to, int maxPoints) throws IOException {
    return query(from, to, maxPoints, "all");
  }
  /** Project a time series for one view, sharing reduced closed archives across sessions. */
  public List<Map<String, Object>> query(long from, long to, int maxPoints, String view)
      throws IOException {
    if (view == null || MetricReader.fields(view) == null) view = "all";
    maxPoints = Math.max(2, maxPoints);
    boolean raw =
        from
            >= System.currentTimeMillis()
                - config.number("monitor.raw.hours", 24, 1, 168) * 3600000L;
    List<Path> files;
    try (Stream<Path> paths = Files.list(directory)) {
      files =
          paths
              .filter(MetricStore::managed)
              .filter(path -> path.getFileName().toString().startsWith(raw ? "raw-" : "minute-"))
              .sorted()
              .collect(Collectors.toList());
    }
    long resolution =
        Math.max(
            raw ? config.number("monitor.interval.seconds", 10, 1, 60) * 1000L : 60000L,
            (long) Math.ceil((to - from) / (double) (maxPoints - 1)));
    Window window = new Window(from, to, resolution, maxPoints);
    long deadline = System.currentTimeMillis() + 15000;
    for (Path file : files) {
      long start;
      try {
        String name = file.getFileName().toString();
        start =
            raw
                ? java.time.LocalDateTime.parse(
                        name.substring(4, 17) + ":00",
                        DateTimeFormatter.ofPattern("yyyy-MM-dd-HH:mm"))
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
                : java.time.LocalDate.parse(name.substring(7, 17))
                    .atStartOfDay()
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli();
      } catch (RuntimeException exception) {
        continue;
      }
      if (start > to || start + (raw ? 3600000L : 86400000L) < from) continue;
      if (!raw
          && resolution >= 600000
          && start > from
          && start + 86400000L <= to
          && !window.points.isEmpty()) {
        for (Map<String, Object> row : reduced(file, deadline, view)) window.accept(row);
        continue;
      }
      reader.scan(file, from, to, deadline, view, window::accept);
    }
    return window.finish();
  }

  private static boolean managed(Path file) {
    String name = file.getFileName().toString();
    if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return false;
    try {
      if (name.matches("minute-[0-9]{4}-[0-9]{2}-[0-9]{2}[.]jsonl")) {
        java.time.LocalDate.parse(name.substring(7, 17));
        return true;
      }
      if (name.matches("raw-[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{2}[.]jsonl")) {
        java.time.LocalDate.parse(name.substring(4, 14));
        return Integer.parseInt(name.substring(15, 17)) < 24;
      }
    } catch (java.time.DateTimeException ignored) {
    }
    return false;
  }

  private void prune() throws IOException {
    long now = System.currentTimeMillis(), bytes = 0;
    List<Path> remaining = new ArrayList<>();
    try (Stream<Path> paths = Files.list(directory)) {
      for (Path file : paths.filter(MetricStore::managed).collect(Collectors.toList())) {
        boolean raw = file.getFileName().toString().startsWith("raw-");
        long lifetime =
            raw
                ? config.number("monitor.raw.hours", 24, 1, 168) * 3600000L
                : config.number("monitor.history.days", 30, 1, 365) * 86400000L;
        if (now - Files.getLastModifiedTime(file).toMillis() > lifetime) Files.deleteIfExists(file);
        else {
          remaining.add(file);
          bytes += Files.size(file);
        }
      }
    }
    remaining.sort(
        Comparator.comparingLong(
            path -> {
              try {
                return Files.getLastModifiedTime(path).toMillis();
              } catch (IOException ignored) {
                return 0;
              }
            }));
    long limit = config.number("monitor.disk.mb", 256, 16, 4096) * 1024L * 1024;
    for (Path file : remaining)
      if (bytes > limit) {
        bytes -= Files.size(file);
        Files.deleteIfExists(file);
      }
  }
}
