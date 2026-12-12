package de.mucumba.jerry.tomcat;

import static de.mucumba.jerry.tomcat.TomcatAdapter.*;

import de.mucumba.jerry.core.Config;
import de.mucumba.jerry.core.DataSources;
import de.mucumba.jerry.core.Json;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.management.Attribute;
import javax.management.JMException;
import javax.management.MBeanServer;
import javax.management.MalformedObjectNameException;
import javax.management.ObjectName;
import javax.naming.InitialContext;
import javax.sql.DataSource;
import org.apache.catalina.Context;
import org.apache.catalina.Engine;
import org.apache.tomcat.util.descriptor.web.ContextResource;
import org.apache.tomcat.util.descriptor.web.ContextResourceLink;

/**
 * Resolves registered resources and samples physical pool identities without borrowing connections.
 */
final class TomcatDataSources implements DataSources {
  private final Engine engine;
  private final Config config;
  private final TomcatAdapter adapter;
  private final MBeanServer mbeans = ManagementFactory.getPlatformMBeanServer();
  static final int POOL_SOURCE_LIMIT = 64;
  private static final String[] POOL_ATTRIBUTES = {
    "active", "numActive", "Active", "ActiveConnections", "NumActive",
    "idle", "numIdle", "Idle", "IdleConnections", "NumIdle",
    "maxActive", "maxTotal", "MaxActive", "MaxTotal", "MaximumPoolSize",
    "waitCount", "WaitCount", "ThreadsAwaitingConnection"
  };
  private final Map<String, Source> configured = new LinkedHashMap<>();
  private final Map<String, java.lang.ref.WeakReference<DataSource>> observedPools =
      new LinkedHashMap<>();
  private final Map<DataSource, String> poolIdentities = new java.util.WeakHashMap<>();

  private static final class Source {
    String app, name, configuredName;
    boolean readOnly;
  }

  private static final class PoolBinding {
    final String id, name;
    final ObjectName bean;

    PoolBinding(String scope, String name, ObjectName bean) {
      id = encode(scope + "\n" + name);
      this.name = name;
      this.bean = bean;
    }
  }

  TomcatDataSources(Engine engine, Config config, TomcatAdapter adapter) {
    this.engine = engine;
    this.config = config;
    this.adapter = adapter;
    for (String key : config.properties().stringPropertyNames())
      if (key.startsWith("datasource.") && key.endsWith(".url")) {
        String name = key.substring(11, key.length() - 4);
        if (!name.matches("[A-Za-z0-9_-]{1,60}")) continue;
        Source source = new Source();
        source.configuredName = name;
        source.name = name;
        source.readOnly = config.bool("datasource." + name + ".readOnlyEnforced", false);
        configured.put("configured:" + name, source);
      }
  }

  @Override
  public List<Map<String, Object>> list() throws Exception {
    List<Map<String, Object>> result = new ArrayList<>();
    for (Context context : adapter.contexts()) {
      for (ContextResource resource : context.getNamingResources().findResources())
        if (isDataSource(resource.getType()))
          result.add(
              sourceRow(
                  id(context),
                  resource.getName(),
                  context.getName(),
                  resource.getType(),
                  resource.getProperty("url")));
      for (ContextResourceLink resource : context.getNamingResources().findResourceLinks())
        if (isDataSource(resource.getType()))
          result.add(
              sourceRow(
                  id(context), resource.getName(), context.getName(), resource.getType(), null));
    }
    for (ContextResource resource :
        engine.getService().getServer().getGlobalNamingResources().findResources())
      if (isDataSource(resource.getType()))
        result.add(
            sourceRow(
                "global",
                resource.getName(),
                "Global",
                resource.getType(),
                resource.getProperty("url")));
    for (Map.Entry<String, Source> entry : configured.entrySet()) {
      Source source = entry.getValue();
      result.add(
          Json.map(
              "id",
              entry.getKey(),
              "name",
              source.name,
              "application",
              "Jerry-Konfiguration",
              "type",
              "JDBC",
              "url",
              maskUrl(config.get("datasource." + source.name + ".url", "")),
              "readOnlyEnforced",
              source.readOnly));
    }
    return result;
  }

  private static boolean isDataSource(String type) {
    return "javax.sql.DataSource".equals(type) || "javax.sql.XADataSource".equals(type);
  }

  private Map<String, Object> sourceRow(
      String app, String name, String application, String type, Object url) {
    return Json.map(
        "id",
        encode(app + "\n" + name),
        "name",
        name,
        "application",
        application,
        "type",
        type,
        "url",
        url == null ? null : maskUrl(String.valueOf(url)),
        "readOnlyEnforced",
        false);
  }

  private static String maskUrl(String input) {
    return input
        .replaceAll(
            "(?i)(password|passwd|pwd|user|username|token|accessToken|secret)=([^;&? ]*)", "$1=***")
        .replaceAll("//[^/@:]+:[^/@]+@", "//***@")
        .replaceAll("(?i)(jdbc:oracle:thin:)[^@]+@", "$1***@");
  }

  @Override
  public DataSource resolve(String id) throws Exception {
    Source configuredSource = configured.get(id);
    if (configuredSource != null) return new ConfiguredDataSource(config, configuredSource.name);
    // The request supplies only an identifier. Resolve the lookup name from the current
    // container configuration, never by decoding a caller-controlled name for JNDI.
    Object value = null;
    boolean registered = false;
    for (ContextResource resource :
        engine.getService().getServer().getGlobalNamingResources().findResources()) {
      if (isDataSource(resource.getType()) && id.equals(encode("global\n" + resource.getName()))) {
        value =
            engine
                .getService()
                .getServer()
                .getGlobalNamingContext()
                .lookup(localJndiName(resource.getName()));
        registered = true;
        break;
      }
    }
    if (!registered) {
      for (Context context : adapter.contexts()) {
        String application = id(context);
        for (ContextResource resource : context.getNamingResources().findResources()) {
          if (isDataSource(resource.getType())
              && id.equals(encode(application + "\n" + resource.getName()))) {
            value = lookupApplicationDataSource(context, resource.getName());
            registered = true;
            break;
          }
        }
        if (!registered) {
          for (ContextResourceLink link : context.getNamingResources().findResourceLinks()) {
            if (isDataSource(link.getType())
                && id.equals(encode(application + "\n" + link.getName()))) {
              value = lookupApplicationDataSource(context, link.getName());
              registered = true;
              break;
            }
          }
        }
        if (registered) break;
      }
    }
    if (!registered) throw new IllegalArgumentException("Datenquelle existiert nicht mehr.");
    if (!(value instanceof DataSource))
      throw new IllegalArgumentException(
          "Diese Ressource ist keine lokale JDBC-Datenquelle. XA-Transaktionen sind im SQL-Client nicht vorgesehen.");
    DataSource source = (DataSource) value;
    synchronized (observedPools) {
      observedPools.entrySet().removeIf(entry -> entry.getValue().get() == null);
      if (observedPools.size() < POOL_SOURCE_LIMIT || observedPools.containsKey(id)) {
        observedPools.put(id, new java.lang.ref.WeakReference<>(source));
        if (!poolIdentities.containsKey(source))
          poolIdentities.put(source, UUID.randomUUID().toString());
      }
    }
    return source;
  }

  private Object lookupApplicationDataSource(Context context, String name) throws Exception {
    String localName = localJndiName(name);
    ClassLoader previous = ContextBinding.bind(context);
    try {
      return new InitialContext().lookup("java:comp/env/" + localName);
    } finally {
      ContextBinding.unbind(context, previous);
    }
  }

  /** Reject URL-style and traversal names before resolving a registered local resource. */
  static String localJndiName(String name) {
    if (name == null || name.isEmpty() || name.indexOf(':') >= 0 || name.indexOf('\\') >= 0) {
      throw new IllegalArgumentException("Ungültiger lokaler JNDI-Name.");
    }
    for (String segment : name.split("/", -1)) {
      if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment))
        throw new IllegalArgumentException("Ungültiger lokaler JNDI-Name.");
      for (int i = 0; i < segment.length(); i++) {
        if (Character.isISOControl(segment.charAt(i)))
          throw new IllegalArgumentException("Ungültiger lokaler JNDI-Name.");
      }
    }
    return name;
  }

  @Override
  public boolean enforcedReadOnly(String id) {
    Source source = configured.get(id);
    return source != null && source.readOnly;
  }

  public Map<String, Object> pool(String id) throws Exception {
    DataSource source = resolve(id);
    return poolValues(source);
  }

  private Map<String, Object> poolValues(DataSource source) {
    Object target = source;
    Object hikari = invokeOptional(source, "getHikariPoolMXBean");
    if (hikari != null) target = hikari;
    return Json.map(
        "className",
        source.getClass().getName(),
        "active",
        first(
            target,
            "getActiveConnections",
            "getNumActive",
            "getActive",
            "getNumBusyConnectionsDefaultUser"),
        "idle",
        first(
            target,
            "getIdleConnections",
            "getNumIdle",
            "getIdle",
            "getNumIdleConnectionsDefaultUser"),
        "max",
        first(source, "getMaximumPoolSize", "getMaxTotal", "getMaxActive", "getMaxPoolSize"),
        "waiting",
        first(
            target,
            "getThreadsAwaitingConnection",
            "getWaitCount",
            "getNumThreadsAwaitingCheckoutDefaultUser",
            "getPendingRequestsCount"));
  }

  /** Samples registered pool counters and already resolved sources without using JNDI. */
  public List<Map<String, Object>> poolMetrics() {
    List<PoolBinding> bindings = poolBindings();
    Map<String, DataSource> sources = new LinkedHashMap<>();
    synchronized (observedPools) {
      observedPools.entrySet().removeIf(entry -> entry.getValue().get() == null);
      for (Map.Entry<String, java.lang.ref.WeakReference<DataSource>> entry :
          observedPools.entrySet()) {
        DataSource source = entry.getValue().get();
        if (source != null) sources.put(entry.getKey(), source);
      }
    }
    Map<ObjectName, DataSource> knownPools = new HashMap<>();
    for (PoolBinding binding : bindings) {
      DataSource source = sources.get(binding.id);
      if (source != null) knownPools.putIfAbsent(binding.bean, source);
    }
    Map<ObjectName, Map<String, Object>> jmx = new HashMap<>();
    Map<DataSource, Map<String, Object>> direct = new IdentityHashMap<>();
    List<Map<String, Object>> result = new ArrayList<>();
    for (PoolBinding binding : bindings) {
      Map<String, Object> values = jmx.computeIfAbsent(binding.bean, this::jmxPoolValues);
      String poolId = "jmx:" + binding.bean.getCanonicalName();
      if (values.get("active") == null && values.get("idle") == null) {
        DataSource source = knownPools.get(binding.bean);
        if (source != null) {
          values = direct.computeIfAbsent(source, this::poolValues);
          synchronized (observedPools) {
            poolId = poolIdentities.get(source);
          }
        }
      }
      if (!(values.get("active") instanceof Number)
          && !(values.get("idle") instanceof Number)
          && !(values.get("max") instanceof Number)) continue;
      Map<String, Object> row = new LinkedHashMap<>(values);
      row.put("method", poolId != null && poolId.startsWith("jmx:") ? "JMX" : "JDBC");
      row.put("id", binding.id);
      row.put("name", binding.name);
      row.put("poolId", poolId);
      result.add(row);
    }
    return result;
  }

  @Override
  public String poolKey(String id) {
    for (PoolBinding b : poolBindings()) if (b.id.equals(id)) return b.bean.getCanonicalName();
    return id;
  }
  /** Resolve links to the same pool without borrowing a connection. */
  public Set<String> applicationPools(String id) {
    Set<ObjectName> beans = new java.util.HashSet<>();
    List<PoolBinding> all = poolBindings();
    for (PoolBinding b : all) if (b.id.equals(encode(id + "\n" + b.name))) beans.add(b.bean);
    Set<String> ids = new java.util.HashSet<>();
    for (PoolBinding b : all) if (beans.contains(b.bean)) ids.add(b.id);
    return ids;
  }

  private List<PoolBinding> poolBindings() {
    List<PoolBinding> bindings = new ArrayList<>();
    Map<String, ObjectName> global = new HashMap<>();
    for (ContextResource resource :
        engine.getService().getServer().getGlobalNamingResources().findResources()) {
      if (bindings.size() >= POOL_SOURCE_LIMIT) return bindings;
      ObjectName bean = poolBean(resource, null);
      if (bean == null) continue;
      global.put(resource.getName(), bean);
      bindings.add(new PoolBinding("global", resource.getName(), bean));
    }
    List<Context> contexts = adapter.contexts();
    for (Context context : contexts) {
      for (ContextResource resource : context.getNamingResources().findResources()) {
        if (bindings.size() >= POOL_SOURCE_LIMIT) return bindings;
        ObjectName bean = poolBean(resource, context);
        if (bean != null) bindings.add(new PoolBinding(id(context), resource.getName(), bean));
      }
    }
    for (Context context : contexts) {
      for (ContextResourceLink link : context.getNamingResources().findResourceLinks()) {
        if (bindings.size() >= POOL_SOURCE_LIMIT) return bindings;
        ObjectName bean = global.get(link.getGlobal());
        if (bean != null && isDataSource(link.getType()))
          bindings.add(new PoolBinding(id(context), link.getName(), bean));
      }
    }
    return bindings;
  }

  private ObjectName poolBean(ContextResource resource, Context context) {
    if (!isDataSource(resource.getType())) return null;
    Hashtable<String, String> properties = new Hashtable<>();
    properties.put("type", "DataSource");
    properties.put("class", resource.getType());
    properties.put("name", ObjectName.quote(resource.getName()));
    if (context != null) {
      String name = context.getName();
      properties.put("context", name.startsWith("/") ? name : "/" + name);
      properties.put("host", context.getParent().getName());
    }
    try {
      ObjectName bean = new ObjectName(engine.getDomain(), properties);
      return bean.isPattern() ? null : bean;
    } catch (MalformedObjectNameException exception) {
      return null;
    }
  }

  private Map<String, Object> jmxPoolValues(ObjectName bean) {
    Map<String, Object> attributes = new HashMap<>();
    try {
      for (Attribute attribute : mbeans.getAttributes(bean, POOL_ATTRIBUTES).asList())
        if (attribute.getValue() instanceof Number)
          attributes.put(attribute.getName().toLowerCase(Locale.ROOT), attribute.getValue());
    } catch (JMException | RuntimeException ignored) {
      return Collections.emptyMap();
    }
    return Json.map(
        "active", firstAttribute(attributes, "numactive", "active", "activeconnections"),
        "idle", firstAttribute(attributes, "numidle", "idle", "idleconnections"),
        "max", firstAttribute(attributes, "maxtotal", "maxactive", "maximumpoolsize"),
        "waiting", firstAttribute(attributes, "waitcount", "threadsawaitingconnection"));
  }

  private static Object firstAttribute(Map<String, Object> attributes, String... names) {
    for (String name : names) {
      Object value = attributes.get(name);
      if (value != null) return value;
    }
    return null;
  }

  public void resetPool(String id) throws Exception {
    Object target = resolve(id);
    Object hikari = invokeOptional(target, "getHikariPoolMXBean");
    if (hikari != null) target = hikari;
    for (String method :
        Arrays.asList("softEvictConnections", "purge", "restart", "softResetAllUsers")) {
      try {
        target.getClass().getMethod(method).invoke(target);
        return;
      } catch (NoSuchMethodException ignored) {
      }
    }
    throw new IllegalStateException("Dieser Pool stellt keine unterstützte Reset-Funktion bereit.");
  }

  private static Object first(Object target, String... methods) {
    for (String method : methods) {
      Object result = invokeOptional(target, method);
      if (result instanceof Number) return result;
    }
    return null;
  }
}
