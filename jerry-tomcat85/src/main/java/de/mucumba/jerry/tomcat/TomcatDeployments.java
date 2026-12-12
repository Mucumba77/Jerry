package de.mucumba.jerry.tomcat;

import static de.mucumba.jerry.tomcat.TomcatAdapter.*;

import de.mucumba.jerry.core.Config;
import de.mucumba.jerry.core.Json;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import org.apache.catalina.Container;
import org.apache.catalina.Context;
import org.apache.catalina.Engine;
import org.apache.catalina.Host;
import org.apache.catalina.util.ContextName;

/** HostConfig deployment and verification. Lifecycle calls are serialized by the adapter. */
final class TomcatDeployments {
  private final Engine engine;
  private final Config config;
  private final Set<Host> hosts;
  private final MBeanServer mbeans = ManagementFactory.getPlatformMBeanServer();

  TomcatDeployments(Engine engine, Config config, Set<Host> hosts) {
    this.engine = engine;
    this.config = config;
    this.hosts = hosts;
  }

  void undeploy(Context context) throws Exception {
    ObjectName name =
        new ObjectName(
            engine.getName()
                + ":type=Deployer,host="
                + ObjectName.quote(context.getParent().getName()));
    if (!mbeans.isRegistered(name))
      name =
          new ObjectName(engine.getName() + ":type=Deployer,host=" + context.getParent().getName());
    if (!mbeans.isRegistered(name))
      throw new IllegalStateException("Tomcat HostConfig-Deployer ist nicht verfügbar.");
    Host host = (Host) context.getParent();
    ContextName contextName = new ContextName(context.getName(), false);
    Path appBase = appBase(host), war = appBase.resolve(contextName.getBaseName() + ".war");
    Path unpacked = appBase.resolve(contextName.getBaseName());
    Path configBase = configBase(host),
        descriptor = configBase.resolve(contextName.getBaseName() + ".xml");
    if (Files.exists(war)) Files.delete(war);
    if (Files.exists(descriptor)) Files.delete(descriptor);
    if (Files.exists(unpacked)
        && unpacked.toRealPath().startsWith(appBase.toRealPath())
        && !Files.isSymbolicLink(unpacked)) deleteTree(unpacked, appBase);
    mbeans.invoke(
        name, "check", new Object[] {context.getName()}, new String[] {"java.lang.String"});
    if (host.findChild(context.getName()) != null) {
      context.stop();
      context.destroy();
      host.removeChild(context);
    }
  }

  private Path appBase(Host host) {
    Path path = Paths.get(host.getAppBase());
    return (path.isAbsolute() ? path : Paths.get(System.getProperty("catalina.base")).resolve(path))
        .toAbsolutePath()
        .normalize();
  }

  private Path configBase(Host host) {
    return Paths.get(System.getProperty("catalina.base"), "conf", engine.getName(), host.getName())
        .toAbsolutePath()
        .normalize();
  }

  public synchronized Map<String, Object> deploy(
      String hostName, String path, String version, InputStream input) throws Exception {
    long started = System.nanoTime();
    Host host = null;
    for (Host candidate : hosts) if (candidate.getName().equals(hostName)) host = candidate;
    if (host == null) throw new IllegalArgumentException("Unbekannter Host.");
    if (!path.matches("(?:/[A-Za-z0-9_-]+)*")
        || path.length() > 160
        || !version.matches("[A-Za-z0-9._-]{0,40}"))
      throw new IllegalArgumentException("Ungültiger Context-Pfad oder Version.");
    ContextName contextName = new ContextName(path, version);
    if (host.findChild(contextName.getName()) != null)
      throw new IllegalStateException(
          "Anwendung existiert bereits. Zum Ersetzen zuerst explizit undeployen.");
    Path base = appBase(host);
    Files.createDirectories(base);
    Path war = base.resolve(contextName.getBaseName() + ".war");
    if (!war.normalize().startsWith(base) || Files.exists(war))
      throw new IllegalArgumentException("Deployment-Ziel existiert bereits oder ist ungültig.");
    Path staging = config.dataDirectory.resolve("deploy");
    Files.createDirectories(staging);
    Path temporary = staging.resolve(UUID.randomUUID().toString() + ".war");
    try {
      long maximum = config.number("deployment.war.mb", 256, 1, 2048) * 1024L * 1024, count = 0;
      try (java.io.OutputStream out = Files.newOutputStream(temporary)) {
        byte[] bytes = new byte[65536];
        int read;
        while ((read = input.read(bytes)) != -1) {
          count += read;
          if (count > maximum) throw new IOException("WAR überschreitet das Uploadlimit.");
          out.write(bytes, 0, read);
        }
      }
      int entries = 0;
      long expanded = 0;
      try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(temporary))) {
        ZipEntry entry;
        byte[] bytes = new byte[65536];
        while ((entry = zip.getNextEntry()) != null) {
          entries++;
          String name = entry.getName().replace('\\', '/');
          if (name.startsWith("/")
              || name.contains(":")
              || Arrays.asList(name.split("/")).contains(".."))
            throw new IOException("Unsicherer Pfad in der WAR-Datei.");
          int read;
          while ((read = zip.read(bytes)) != -1) {
            expanded += read;
            if (expanded > maximum * 10L || entries > 100000)
              throw new IOException("Entpacklimit der WAR überschritten.");
          }
        }
      }
      if (entries == 0) throw new IOException("Keine gültige WAR-/ZIP-Datei.");
      try {
        Files.move(temporary, war, StandardCopyOption.ATOMIC_MOVE);
      } catch (java.nio.file.AtomicMoveNotSupportedException exception) {
        Files.copy(temporary, war);
        Files.delete(temporary);
      }
      ObjectName deployer =
          new ObjectName(engine.getName() + ":type=Deployer,host=" + host.getName());
      if (mbeans.isRegistered(deployer))
        mbeans.invoke(
            deployer,
            "check",
            new Object[] {contextName.getName()},
            new String[] {"java.lang.String"});
      else
        throw new IllegalStateException(
            "WAR wurde abgelegt, aber der HostConfig-Deployer ist nicht verfügbar.");
      Context deployed = verifyStartup(host, contextName);
      return Json.map(
          "host",
          hostName,
          "path",
          path,
          "version",
          version,
          "bytes",
          count,
          "state",
          "DEPLOYED",
          "contextState",
          deployed.getStateName(),
          "id",
          id(deployed),
          "durationMs",
          (System.nanoTime() - started) / 1000000L);
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  /** A successful HostConfig check alone does not guarantee a running context. */
  private static Context verifyStartup(Host host, ContextName name) throws Exception {
    long deadline = System.nanoTime() + 3000000000L;
    do {
      Container child = host.findChild(name.getName());
      if (child instanceof Context) {
        if (child.getState() == org.apache.catalina.LifecycleState.STARTED) return (Context) child;
        if ("FAILED".equals(child.getStateName()) || "STOPPED".equals(child.getStateName()))
          throw new IllegalStateException(
              "Start fehlgeschlagen · " + name.getName() + " · " + child.getStateName());
      }
      Thread.sleep(100);
    } while (System.nanoTime() < deadline);
    throw new IllegalStateException("Start noch nicht bestätigt. Bitte Anwendungsstatus prüfen.");
  }

  public List<Map<String, Object>> hosts() {
    List<Map<String, Object>> result = new ArrayList<>();
    for (Host host : hosts)
      result.add(
          Json.map(
              "name",
              host.getName(),
              "autoDeploy",
              host.getAutoDeploy(),
              "appBase",
              appBase(host).toString()));
    return result;
  }

  public List<Map<String, Object>> deploymentDescriptors() throws IOException {
    List<Map<String, Object>> result = new ArrayList<>();
    for (Host host : hosts) {
      Path base = configBase(host);
      if (!Files.isDirectory(base)) continue;
      try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(base, "*.xml")) {
        for (Path file : files) {
          if (Files.isSymbolicLink(file) || !Files.isRegularFile(file)) continue;
          ContextName name = new ContextName(file.getFileName().toString(), true);
          result.add(
              Json.map(
                  "host",
                  host.getName(),
                  "filename",
                  file.getFileName().toString(),
                  "path",
                  name.getPath(),
                  "version",
                  name.getVersion(),
                  "deployed",
                  host.findChild(name.getName()) != null));
        }
      }
    }
    return result;
  }

  public synchronized String deployDescriptor(String hostName, String filename) throws Exception {
    if (!filename.matches("[A-Za-z0-9_#.-]+\\.xml"))
      throw new IllegalArgumentException("Ungültiger Deskriptor-Dateiname.");
    for (Host host : hosts)
      if (host.getName().equals(hostName)) {
        Path base = configBase(host), file = base.resolve(filename);
        if (!Files.isRegularFile(file)
            || Files.isSymbolicLink(file)
            || !file.toRealPath().startsWith(base.toRealPath()))
          throw new IllegalArgumentException("Context-Deskriptor existiert nicht.");
        ContextName context = new ContextName(filename, true);
        if (host.findChild(context.getName()) != null)
          throw new IllegalStateException("Context ist bereits bereitgestellt.");
        mbeans.invoke(
            new ObjectName(engine.getName() + ":type=Deployer,host=" + hostName),
            "check",
            new Object[] {context.getName()},
            new String[] {"java.lang.String"});
        return id(verifyStartup(host, context));
      }
    throw new IllegalArgumentException("Unbekannter Host.");
  }
}
