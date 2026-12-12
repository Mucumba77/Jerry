package de.mucumba.jerry.tomcat;

import static de.mucumba.jerry.tomcat.TomcatAdapter.*;

import de.mucumba.jerry.core.Json;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.apache.catalina.Context;
import org.apache.catalina.Session;

/** Bounded session and attribute inspection within an already resolved context. */
final class TomcatSessions {
  private TomcatSessions() {}

  static List<Map<String, Object>> sessions(
      Context context, String query, boolean estimate, String selectedSession) {

    List<Map<String, Object>> result = new ArrayList<>();
    if (context.getManager() == null) return result;
    for (Session session : context.getManager().findSessions()) {
      if (selectedSession != null && !selectedSession.equals(session.getId())) continue;
      if (!session.isValid()) continue;
      javax.servlet.http.HttpSession http = session.getSession();
      List<Map<String, Object>> attributes = new ArrayList<>();
      long estimated = 0;
      boolean searchable = query == null || query.isEmpty() || session.getId().contains(query);
      try {
        long displayedBytes = 0;
        boolean truncated = false;
        if (selectedSession != null || estimate || (query != null && !query.isEmpty()))
          for (String name : Collections.list(http.getAttributeNames())) {
            Object value = http.getAttribute(name);
            Object display = selectedSession != null || !searchable ? safeValue(value) : null;
            if (query != null
                && (name.contains(query)
                    || (value instanceof String && ((String) value).contains(query))
                    || String.valueOf(display).contains(query))) searchable = true;
            long size = estimate ? estimateSize(value) : -1;
            if (size > 0) estimated += size;
            if (selectedSession != null) {
              displayedBytes += String.valueOf(display).length() * 2L;
              if (attributes.size() < 500 && displayedBytes < 1024 * 1024)
                attributes.add(
                    Json.map(
                        "name",
                        name,
                        "type",
                        value == null ? null : value.getClass().getName(),
                        "value",
                        redact(name, display),
                        "estimatedBytes",
                        size < 0 ? null : size));
              else truncated = true;
            }
          }
        if (searchable)
          result.add(
              Json.map(
                  "id",
                  session.getId(),
                  "created",
                  http.getCreationTime(),
                  "lastAccessed",
                  http.getLastAccessedTime(),
                  "maxInactiveSeconds",
                  http.getMaxInactiveInterval(),
                  "lastIp",
                  session.getNote("de.mucumba.jerry.lastIp"),
                  "attributes",
                  attributes,
                  "attributesTruncated",
                  truncated,
                  "estimatedBytes",
                  estimate ? estimated : null));
      } catch (IllegalStateException ignored) {
      }
      if (result.size() >= 5000) break;
    }
    return result;
  }

  private static long estimateSize(Object value) {
    if (value == null) return 0;
    if (value instanceof String) return 40L + ((String) value).length() * 2L;
    if (value instanceof byte[]) return 24L + ((byte[]) value).length;
    if (value instanceof Number || value instanceof Boolean || value instanceof Character)
      return 24;
    return -1;
  }

  static void sessionAction(Context context, String sessionId, String attribute)
      throws IOException {

    Session session = context.getManager().findSession(sessionId);
    if (session == null || !session.isValid())
      throw new IllegalArgumentException("Session existiert nicht mehr.");
    if (attribute == null) session.expire();
    else session.getSession().removeAttribute(attribute);
  }
}
