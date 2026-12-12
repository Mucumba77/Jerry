package de.mucumba.jerry.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MetricStoreTest {
  @TempDir Path temporary;

  @AfterEach
  void cleanup() {
    System.clearProperty("jerry.data.dir");
    System.clearProperty("jerry.config");
  }

  private MetricStore store() throws Exception {
    System.setProperty("jerry.data.dir", temporary.toString());
    System.setProperty("jerry.config", temporary.resolve("absent.properties").toString());
    return new MetricStore(new Config());
  }

  private void write(long time, String line) throws Exception {
    String hour =
        DateTimeFormatter.ofPattern("yyyy-MM-dd-HH")
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(time));
    Files.write(
        temporary.resolve("metrics").resolve("raw-" + hour + ".jsonl"),
        (line + "\n").getBytes(StandardCharsets.UTF_8),
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
  }

  @Test
  void boundedHistoryIncludesLatestSampleAndSkipsInvalidRecords() throws Exception {
    MetricStore store = store();
    long from = (System.currentTimeMillis() / 10000) * 10000 - 120000;
    for (int index = 0; index <= 10; index++) {
      long time = from + index * 10000L;
      write(time, Json.MAPPER.writeValueAsString(Json.map("time", time, "value", index)));
      if (index == 4) {
        write(time, "{\"heap\":{}}");
        write(time, "{broken");
      }
    }
    List<Map<String, Object>> points = store.query(from, from + 100000, 10);
    assertEquals(10, points.size());
    assertEquals(from, ((Number) points.get(0).get("time")).longValue());
    assertEquals(from + 100000, ((Number) points.get(points.size() - 1).get("time")).longValue());
  }

  @Test
  void twoSamplesInSameBucketKeepBothEndpoints() throws Exception {
    MetricStore store = store();
    long from = (System.currentTimeMillis() / 10000) * 10000 - 50000;
    write(from + 1, Json.MAPPER.writeValueAsString(Json.map("time", from + 1)));
    write(from + 2, Json.MAPPER.writeValueAsString(Json.map("time", from + 2)));
    List<Map<String, Object>> points = store.query(from, from + 10000, 10);
    assertEquals(2, points.size());
    assertEquals(from + 1, ((Number) points.get(0).get("time")).longValue());
    assertEquals(from + 2, ((Number) points.get(1).get("time")).longValue());
  }

  @Test
  void pruningNeverDeletesOtherFiles() throws Exception {
    store();
    for (String name :
        new String[] {
          "notes.txt", "minute-2024-02-31.jsonl", "raw-copy.jsonl", "raw-2020-01-01-24.jsonl"
        }) {
      Path file = temporary.resolve("metrics").resolve(name);
      Files.createFile(file);
      Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(1));
      store();
      assertTrue(Files.exists(file), name);
    }
  }

  @Test
  void peaksAndWeightedRatesSurviveTwoReductions() {
    List<Map<String, Object>> points = new java.util.ArrayList<>();
    for (int i = 0; i < 6; i++)
      points.add(
          Json.map(
              "time",
              i,
              "heap",
              Json.map("used", i == 2 ? 95 : 20),
              "sampleSeconds",
              i == 2 ? 5 : 11,
              "connectors",
              java.util.Collections.singletonList(
                  Json.map("objectName", "http", "requestCountRate", i == 2 ? 120 : 0)),
              "poolMetrics",
              java.util.Collections.singletonList(Json.map("id", "ds", "active", i == 2 ? 8 : 1))));
    Map<String, Object> minute = MetricRollup.merge(points, 60000);
    Map<String, Object> reduced =
        MetricRollup.merge(java.util.Arrays.asList(minute, minute), 120000);
    Map<?, ?> agg = (Map<?, ?>) reduced.get("aggregation");
    assertEquals(95.0, agg.get("heapUsedMax"));
    assertEquals(120.0, agg.get("requestsMax"));
    assertEquals(10.0, agg.get("requests"));
    assertEquals(8.0, MetricRollup.rows(reduced, "poolMetrics").get(0).get("activeMax"));
  }

  @Test
  void projectedRepeatedQueriesUseTheMinuteIndexAndOmitUnrelatedData() throws Exception {
    MetricStore store = store();
    long from = System.currentTimeMillis() / 60000 * 60000 - 300000;
    for (int k = 0; k < 12; k++) {
      long time = from + k * 10000;
      write(
          time,
          Json.MAPPER.writeValueAsString(
              Json.map(
                  "time",
                  time,
                  "heap",
                  Json.map("used", k),
                  "applicationMetrics",
                  java.util.Arrays.asList(Json.map("name", "test")))));
    }
    assertEquals(12, store.query(from, from + 120000, 20, "dashboard").size());
    List<Map<String, Object>> result = store.query(from + 70000, from + 110000, 20, "memory");
    assertEquals(5, result.size());
    assertEquals(from + 70000, result.get(0).get("time"));
    assertFalse(result.get(0).containsKey("applicationMetrics"));
    assertTrue(result.get(0).containsKey("heap"));
  }
}
