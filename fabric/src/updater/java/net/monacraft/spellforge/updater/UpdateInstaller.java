package net.monacraft.spellforge.updater;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Standalone JVM: no Minecraft, Fabric or third-party dependencies. */
public final class UpdateInstaller {
  private static final LinkOption[] NO_LINKS = {LinkOption.NOFOLLOW_LINKS};

  public static void main(String[] args) throws Exception {
    if (args.length != 1) throw new IllegalArgumentException("Expected one pending plan path");
    Path plan = Path.of(args[0]).toAbsolutePath().normalize();
    Properties p = read(plan);
    long parent = Long.parseLong(required(p, "parentPid"));
    if (parent <= 0 || parent == ProcessHandle.current().pid())
      throw new IllegalArgumentException("Invalid parent PID");
    var process = ProcessHandle.of(parent);
    if (process.isPresent()) process.get().onExit().get(10, TimeUnit.MINUTES);
    try {
      System.out.println(install(plan));
    } catch (Exception error) {
      p.setProperty("state", "failed");
      p.setProperty(
          "message",
          error.getClass().getSimpleName()
              + ": "
              + Objects.toString(error.getMessage(), "update failed"));
      store(plan, p);
      throw error;
    }
  }

  public static String install(Path plan) throws Exception {
    Properties p = read(plan);
    Path game = Path.of(required(p, "gameDirectory")).toRealPath();
    Path work = game.resolve("config/monaspellforge-updater").toRealPath();
    if (!work.startsWith(game) || !plan.toRealPath().equals(work.resolve("pending.properties")))
      throw new IOException("Unexpected plan location");
    Path mods = game.resolve("mods").toRealPath();
    if (!mods.startsWith(game)) throw new IOException("External mods directory is not supported");
    if (Boolean.parseBoolean(p.getProperty("cancelled", "false"))) return "cancelled";
    String oldName = fileName(required(p, "installedFile"));
    String downloadName = fileName(required(p, "downloadFile"));
    String oldHash = digestValue(required(p, "installedSha256")),
        newHash = digestValue(required(p, "downloadSha256"));
    if (!oldName.endsWith(".jar") || !downloadName.endsWith(".download"))
      throw new IOException("Invalid update filenames");
    Path installed = mods.resolve(oldName), source = work.resolve(downloadName);
    if (!Files.isRegularFile(installed, NO_LINKS)) throw new IOException("Missing installed file");
    try (var channel =
            FileChannel.open(
                work.resolve("install.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        var lock = channel.tryLock()) {
      if (lock == null) throw new IOException("Another updater is applying this plan");
      String actual = sha256(installed);
      if (actual.equals(newHash)) {
        p.setProperty("state", "installed");
        store(plan, p);
        return "already installed";
      }
      if (!actual.equals(oldHash))
        throw new IOException("Installed JAR changed; leaving it untouched");
      if (!Files.isRegularFile(source, NO_LINKS)) throw new IOException("Missing downloaded file");
      if (!sha256(source).equals(newHash))
        throw new IOException("Downloaded JAR checksum mismatch");
      Path backups = work.resolve("backups");
      Files.createDirectories(backups);
      if (!backups.toRealPath().startsWith(work))
        throw new IOException("External backup directory");
      Path backup = backups.resolve(oldName + "." + oldHash.substring(0, 16) + ".bak");
      if (Files.exists(backup, NO_LINKS)) {
        if (!Files.isRegularFile(backup, NO_LINKS) || !sha256(backup).equals(oldHash))
          throw new IOException("Backup conflict");
      } else Files.copy(installed, backup);
      if (!sha256(backup).equals(oldHash)) throw new IOException("Backup verification failed");
      p.setProperty("backupFile", backup.getFileName().toString());
      p.setProperty("state", "backed-up");
      store(plan, p);
      Path replacement = mods.resolve(".monaspellforge-" + UUID.randomUUID() + ".part");
      boolean committed = false;
      try {
        Files.copy(source, replacement);
        if (!sha256(replacement).equals(newHash))
          throw new IOException("Replacement checksum mismatch");
        // Keep the installed filename: one atomic replacement, never two loadable versions.
        for (int attempt = 0; ; attempt++) {
          if (!sha256(installed).equals(oldHash))
            throw new IOException("Installed file changed while preparing update");
          try {
            Files.move(
                replacement,
                installed,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
            committed = true;
            break;
          } catch (AtomicMoveNotSupportedException unsupported) {
            throw new IOException(
                "Atomic replacement is unavailable; old JAR retained", unsupported);
          } catch (FileSystemException busy) {
            if (attempt >= 59) throw busy;
            Thread.sleep(1000);
          }
        }
        if (!sha256(installed).equals(newHash))
          throw new IOException("Installed update verification failed");
        p.setProperty("state", "installed");
        p.setProperty("message", "Installed " + p.getProperty("version", "update"));
        store(plan, p);
        try {
          Files.deleteIfExists(source);
        } catch (IOException ignored) {
        }
        return p.getProperty("message");
      } catch (Exception failure) {
        if (committed) {
          Path restore = mods.resolve(".monaspellforge-restore-" + UUID.randomUUID() + ".part");
          try {
            Files.copy(backup, restore);
            Files.move(
                restore,
                installed,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
          } finally {
            Files.deleteIfExists(restore);
          }
        }
        throw failure;
      } finally {
        Files.deleteIfExists(replacement);
      }
    }
  }

  public static String sha256(Path path) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    try (InputStream input = Files.newInputStream(path)) {
      byte[] buffer = new byte[16384];
      for (int count; (count = input.read(buffer)) != -1; ) digest.update(buffer, 0, count);
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  private static Properties read(Path path) throws IOException {
    if (!Files.isRegularFile(path, NO_LINKS) || Files.size(path) > 65536)
      throw new IOException("Invalid plan");
    Properties p = new Properties();
    try (InputStream input = Files.newInputStream(path)) {
      p.load(input);
    }
    return p;
  }

  private static void store(Path path, Properties p) throws IOException {
    Path tmp = path.resolveSibling("pending.properties.tmp");
    try (OutputStream output = Files.newOutputStream(tmp)) {
      p.store(output, "MonaSpellForge updater");
    }
    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }

  private static String required(Properties p, String key) throws IOException {
    String value = p.getProperty(key);
    if (value == null || value.isBlank()) throw new IOException("Missing " + key);
    return value;
  }

  private static String fileName(String value) throws IOException {
    if (value.equals(".")
        || value.equals("..")
        || value.contains("/")
        || value.indexOf(92) >= 0
        || value.contains(":")
        || value.indexOf(0) >= 0
        || !Path.of(value).getFileName().toString().equals(value))
      throw new IOException("Invalid filename");
    return value;
  }

  private static String digestValue(String value) throws IOException {
    if (!value.matches("[a-f0-9]{64}")) throw new IOException("Invalid checksum");
    return value;
  }

  private UpdateInstaller() {}
}
