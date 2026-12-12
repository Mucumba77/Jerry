package de.mucumba.jerry.core;

import java.util.*;

/**
 * Merge raw and previously reduced samples without averaging averages equally. Cumulative counters
 * stay at their last observation for transfer calculations.
 */
final class MetricRollup {
  private static final String[] RATES = {
    "requestCountRate", "errorCountRate", "bytesReceivedRate", "bytesSentRate", "processingTimeRate"
  };

  private static class Range {
    double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY, sum, weight;

    void add(Map<String, Object> row, String key, double seconds) {
      Object value = row.get(key);
      if (!(value instanceof Number) || seconds <= 0) return;
      double v = ((Number) value).doubleValue();
      min = Math.min(min, num(row, key + "Min", v));
      max = Math.max(max, num(row, key + "Max", v));
      weight += seconds;
      sum += seconds * v;
    }

    void put(Map<String, Object> row, String key) {
      if (weight > 0) {
        row.put(key, sum / weight);
        row.put(key + "Min", min);
        row.put(key + "Max", max);
        row.put(key + "Weight", weight);
      }
    }
  }

  static double num(Map<String, Object> map, String key, double fallback) {
    Object n = map.get(key);
    return n instanceof Number ? ((Number) n).doubleValue() : fallback;
  }

  @SuppressWarnings("unchecked")
  static List<Map<String, Object>> rows(Map<String, Object> point, String key) {
    return point.get(key) instanceof List
        ? (List<Map<String, Object>>) point.get(key)
        : Collections.emptyList();
  }

  static String id(Map<String, Object> row, boolean pools) {
    return pools
        ? row.get("id") + "/" + row.get("poolId")
        : row.get("objectName") + "/" + row.get("counterEpoch");
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> merge(List<Map<String, Object>> samples, long resolution) {
    Map<String, Object> last = samples.get(samples.size() - 1);
    Map<String, Object> out = new LinkedHashMap<>(last);
    Map<String, Range> ranges = new HashMap<>();
    int n = 0;
    double seconds = 0;
    long lastTime = -1;
    Object epoch = null;
    boolean gap = false;
    Range heap = new Range(), requests = new Range();
    for (Map<String, Object> point : samples) {
      Map<String, Object> agg =
          (Map<String, Object>) point.getOrDefault("aggregation", Collections.emptyMap());
      int count = (int) num(agg, "samples", 1);
      n += count;
      long time = ((Number) point.get("time")).longValue();
      double elapsed = num(point, "sampleSeconds", 0);
      if (Boolean.TRUE.equals(point.get("gap"))
          || (lastTime > 0
              && (time - lastTime > Math.max(30000, num(agg, "resolutionMs", elapsed * 1000) * 3)
                  || !Objects.equals(epoch, point.get("processStarted"))))) gap = true;
      lastTime = time;
      epoch = point.get("processStarted");
      seconds += elapsed;
      if (agg.containsKey("heapUsedAverage")) {
        heap.add(
            Json.map(
                "used",
                agg.get("heapUsedAverage"),
                "usedMin",
                agg.get("heapUsedMin"),
                "usedMax",
                agg.get("heapUsedMax")),
            "used",
            count);
      } else if (point.get("heap") instanceof Map)
        heap.add((Map<String, Object>) point.get("heap"), "used", count);
      double total = 0;
      boolean valid = !rows(point, "connectors").isEmpty();
      for (Map<String, Object> row : rows(point, "connectors")) {
        for (String key : RATES)
          ranges
              .computeIfAbsent(id(row, false) + key, k -> new Range())
              .add(row, key, num(row, key + "Weight", elapsed));
        if (!(row.get("requestCountRate") instanceof Number)) valid = false;
        total += num(row, "requestCountRate", 0);
      }
      if (agg.containsKey("requests"))
        requests.add(agg, "requests", num(agg, "requestsWeight", elapsed));
      else if (valid) requests.add(Json.map("requests", total), "requests", elapsed);
      for (Map<String, Object> row : rows(point, "poolMetrics"))
        for (String key : new String[] {"active", "idle"})
          ranges
              .computeIfAbsent(id(row, true) + key, k -> new Range())
              .add(row, key, num(row, key + "Weight", count));
    }
    for (String source : new String[] {"poolMetrics", "connectors"}) {
      if (!last.containsKey(source)) continue;
      boolean pools = "poolMetrics".equals(source);
      List<Map<String, Object>> result = new ArrayList<>();
      for (Map<String, Object> row : rows(last, source)) {
        Map<String, Object> target = new LinkedHashMap<>(row);
        for (String key : pools ? new String[] {"active", "idle"} : RATES) {
          Range range = ranges.get(id(row, pools) + key);
          if (range != null) range.put(target, key);
        }
        if (!pools && num(target, "requestCountRate", 0) > 0)
          target.put(
              "averageMs",
              num(target, "processingTimeRate", 0) / num(target, "requestCountRate", 0));
        result.add(target);
      }
      out.put(source, result);
    }
    Map<String, Object> agg = Json.map("samples", n, "resolutionMs", resolution);
    if (heap.weight > 0) {
      agg.put("heapUsedAverage", heap.sum / heap.weight);
      agg.put("heapUsedMin", heap.min);
      agg.put("heapUsedMax", heap.max);
    }
    requests.put(agg, "requests");
    if (gap) out.put("gap", true);
    out.put("aggregation", agg);
    out.put("sampleSeconds", seconds);
    return out;
  }
}
