package de.mucumba.jerry.core;

import com.fasterxml.jackson.core.type.TypeReference;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Only editor drafts and explicit query history are stored here; result data is never included. */
public final class UserStore {
  private final Config config;
  private final Path directory;

  public UserStore(Config config) throws IOException {
    this.config = config;
    directory = config.dataDirectory.resolve("users");
    Files.createDirectories(directory);
  }

  public synchronized Map<String, Object> load(String user) throws IOException {
    Path file = directory.resolve(Audit.fingerprint(user) + ".json");
    Map<String, Object> data =
        Files.exists(file)
            ? Json.MAPPER.readValue(file.toFile(), new TypeReference<Map<String, Object>>() {})
            : Json.map("scripts", new ArrayList<>(), "history", new ArrayList<>());
    int previous = data.get("history") instanceof List ? ((List<?>) data.get("history")).size() : 0;
    trim(data);
    if (data.get("history") instanceof List && previous > ((List<?>) data.get("history")).size())
      save(user, data);
    return data;
  }

  private void trim(Map<String, Object> state) {
    if (!config.bool("sql.history.enabled", true)) {
      state.put("history", new ArrayList<>());
      return;
    }
    long cutoff =
        System.currentTimeMillis() - config.number("sql.history.days", 30, 1, 365) * 86400000L;
    Object history = state.get("history");
    if (history instanceof List)
      ((List<?>) history)
          .removeIf(
              row ->
                  !(row instanceof Map)
                      || !(((Map<?, ?>) row).get("time") instanceof Number)
                      || ((Number) ((Map<?, ?>) row).get("time")).longValue() < cutoff);
  }

  public synchronized void save(String user, Map<String, Object> state) throws IOException {
    trim(state);
    byte[] bytes = Json.MAPPER.writeValueAsBytes(state);
    if (bytes.length > 2 * 1024 * 1024)
      throw new IllegalArgumentException("Persönlicher Speicher überschreitet 2 MB.");
    for (String key : new String[] {"scripts", "history"}) {
      Object value = state.get(key);
      if (!(value instanceof List) || ((List<?>) value).size() > 200)
        throw new IllegalArgumentException("Maximal 200 Einträge pro Liste.");
    }
    Path file = directory.resolve(Audit.fingerprint(user) + ".json"),
        temporary = directory.resolve(Audit.fingerprint(user) + ".tmp");
    Files.write(temporary, bytes);
    try {
      Files.move(
          temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
      Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }
  }
}
