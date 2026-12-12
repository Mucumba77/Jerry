package de.mucumba.jerry.core;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * Read JSONL with a sparse per-file offset index. Skip unrequested metric groups before allocating
 * Java collections. Incomplete trailing records are retried.
 */
final class MetricReader {
  private final Map<Path, Index> indexes =
      new LinkedHashMap<Path, Index>(64, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<Path, Index> entry) {
          return size() > 224;
        }
      };

  private static final class Index {
    long size, modified;
    final NavigableMap<Long, Long> offsets = new TreeMap<>();

    synchronized long offset(long from) {
      Map.Entry<Long, Long> floor = offsets.floorEntry(from);
      return floor == null ? 0 : floor.getValue();
    }

    synchronized void add(long time, long offset) {
      offsets.putIfAbsent(time / 60000 * 60000, offset);
    }
  }

  private synchronized Index index(Path file) throws IOException {
    long size = Files.size(file), modified = Files.getLastModifiedTime(file).toMillis();
    Index idx = indexes.computeIfAbsent(file, f -> new Index());
    if (size < idx.size || (idx.modified != modified && idx.size == size)) {
      idx = new Index();
      indexes.put(file, idx);
    }
    idx.size = size;
    idx.modified = modified;
    return idx;
  }

  static Set<String> fields(String view) {
    Set<String> keys =
        new HashSet<>(
            Arrays.asList(
                "time", "sampleSeconds", "processStarted", "uptime", "aggregation", "gap"));
    switch (view) {
      case "dashboard":
        keys.add("connectors");
        keys.add("heap");
        break;
      case "connectors":
        keys.add("connectors");
        break;
      case "datasources":
        keys.add("poolMetrics");
        break;
      case "memory":
        keys.add("heap");
        keys.add("nonHeap");
        break;
      case "cluster":
        keys.add("clusterReplication");
        break;
      case "incident":
        Collections.addAll(
            keys,
            "connectors",
            "applicationMetrics",
            "gc",
            "alerts",
            "poolMetrics",
            "connectorBusyWorkers");
        break;
      default:
        return null;
    }
    return keys;
  }

  static Map<String, Object> parse(byte[] line, int length, Set<String> fields) {
    try (JsonParser parser = Json.MAPPER.getFactory().createParser(line, 0, length)) {
      if (parser.nextToken() != JsonToken.START_OBJECT) return null;
      Map<String, Object> point = new LinkedHashMap<>();
      while (parser.nextToken() == JsonToken.FIELD_NAME) {
        String key = parser.currentName();
        if (parser.nextToken() == null) return null;
        if (fields == null || fields.contains(key))
          point.put(key, parser.readValueAs(Object.class));
        else parser.skipChildren();
      }
      return parser.currentToken() == JsonToken.END_OBJECT && point.get("time") instanceof Number
          ? point
          : null;
    } catch (IOException ignored) {
      return null;
    }
  }

  void scan(
      Path file,
      long from,
      long to,
      long deadline,
      String view,
      Consumer<Map<String, Object>> accept)
      throws IOException {
    Set<String> keys = fields(view);
    Index index = index(file);
    long offset = index.offset(from);
    try (FileChannel input = FileChannel.open(file, StandardOpenOption.READ)) {
      input.position(offset);
      java.nio.ByteBuffer block = java.nio.ByteBuffer.allocate(65536);
      byte[] bytes = block.array(), line = new byte[16384];
      int length = 0;
      long start = offset, lastSlot = -1;
      while (input.read(block) > 0) {
        MetricStore.check(deadline);
        int end = block.position();
        for (int i = 0; i < end; ) {
          int e = i;
          while (e < end && bytes[e] != 10) e++;
          int size = e - i;
          if (length + size > 16777216) throw new IOException("Metric record too large");
          if (length + size > line.length)
            line = Arrays.copyOf(line, Math.max(length + size, line.length * 2));
          System.arraycopy(bytes, i, line, length, size);
          length += size;
          if (e < end) {
            Map<String, Object> row = parse(line, length, keys);
            length = 0;
            if (row != null) {
              long time = ((Number) row.get("time")).longValue();
              if (time / 60000 != lastSlot) {
                index.add(time, start);
                lastSlot = time / 60000;
              }
              if (time > to) return;
              if (time >= from) accept.accept(row);
            }
            start = offset + e + 1;
          }
          i = e + 1;
        }
        offset += end;
        block.clear();
      }
      if (length > 0) {
        Map<String, Object> row = parse(line, length, keys);
        if (row != null) accept.accept(row);
      }
    }
  }
}
