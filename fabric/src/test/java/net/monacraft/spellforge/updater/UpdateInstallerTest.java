package net.monacraft.spellforge.updater;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpdateInstallerTest {
  @TempDir Path temp;

  private record Fixture(Path game, Path plan, Path installed, Path download, Properties props) {}

  private Fixture fixture() throws Exception {
    Path game = temp.resolve("ゲーム instance with spaces");
    Path mods = game.resolve("mods"), work = game.resolve("config/monaspellforge-updater");
    Files.createDirectories(mods);
    Files.createDirectories(work);
    Path installed = mods.resolve("MonaSpellForge-Fabric-alpha38.jar"),
        download = work.resolve("next.download");
    writeJar(installed, "old");
    writeJar(download, "new");
    var p = new Properties();
    p.setProperty("gameDirectory", game.toString());
    p.setProperty("parentPid", "1");
    p.setProperty("installedFile", installed.getFileName().toString());
    p.setProperty("installedSha256", UpdateInstaller.sha256(installed));
    p.setProperty("downloadFile", download.getFileName().toString());
    p.setProperty("downloadSha256", UpdateInstaller.sha256(download));
    p.setProperty("version", "2.0.0-alpha.39");
    p.setProperty("state", "ready");
    Path plan = work.resolve("pending.properties");
    write(plan, p);
    return new Fixture(game, plan, installed, download, p);
  }

  private static void write(Path path, Properties p) throws Exception {
    try (var out = Files.newOutputStream(path)) {
      p.store(out, "test");
    }
  }

  private static void writeJar(Path path, String text) throws Exception {
    try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
      zip.putNextEntry(new ZipEntry("marker.txt"));
      zip.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      zip.closeEntry();
    }
  }

  @Test
  void replacesOnlyCurrentJarAndKeepsVerifiedBackup() throws Exception {
    var f = fixture();
    Path unrelated = f.game.resolve("mods/AnotherMod.jar");
    writeJar(unrelated, "unrelated");
    String other = UpdateInstaller.sha256(unrelated),
        old = f.props.getProperty("installedSha256"),
        next = f.props.getProperty("downloadSha256");
    assertTrue(UpdateInstaller.install(f.plan).startsWith("Installed"));
    assertEquals(next, UpdateInstaller.sha256(f.installed));
    assertEquals(other, UpdateInstaller.sha256(unrelated));
    try (var files = Files.list(f.plan.getParent().resolve("backups"))) {
      assertEquals(old, UpdateInstaller.sha256(files.findFirst().orElseThrow()));
    }
    try (var files = Files.list(f.game.resolve("mods"))) {
      assertEquals(2, files.count());
    }
    assertEquals("already installed", UpdateInstaller.install(f.plan));
  }

  @Test
  void damagedDownloadLeavesOriginalUntouched() throws Exception {
    var f = fixture();
    Files.writeString(f.download, "broken");
    assertThrows(IOException.class, () -> UpdateInstaller.install(f.plan));
    assertEquals(f.props.getProperty("installedSha256"), UpdateInstaller.sha256(f.installed));
  }

  @Test
  void manualReplacementIsNeverOverwritten() throws Exception {
    var f = fixture();
    writeJar(f.installed, "manual update");
    String actual = UpdateInstaller.sha256(f.installed);
    assertThrows(IOException.class, () -> UpdateInstaller.install(f.plan));
    assertEquals(actual, UpdateInstaller.sha256(f.installed));
  }

  @Test
  void pathTraversalCannotSelectAnotherFile() throws Exception {
    var f = fixture();
    f.props.setProperty("installedFile", "../other.jar");
    write(f.plan, f.props);
    assertThrows(IOException.class, () -> UpdateInstaller.install(f.plan));
    assertEquals(f.props.getProperty("installedSha256"), UpdateInstaller.sha256(f.installed));
  }

  @Test
  void cancelledPlanDoesNotApply() throws Exception {
    var f = fixture();
    f.props.setProperty("cancelled", "true");
    write(f.plan, f.props);
    assertEquals("cancelled", UpdateInstaller.install(f.plan));
    assertEquals(f.props.getProperty("installedSha256"), UpdateInstaller.sha256(f.installed));
  }

  @Test
  void standaloneInstallerWaitsForTheClientProcessToExit() throws Exception {
    var f = fixture();
    Path ready = temp.resolve("holding-ready");
    String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
    String classes =
        Path.of(
                UpdateInstallerTest.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI())
            .toString();
    Process client =
        new ProcessBuilder(
                java,
                "-Xmx32M",
                "-cp",
                classes,
                HoldingClient.class.getName(),
                f.installed.toString(),
                ready.toString())
            .redirectErrorStream(true)
            .redirectOutput(temp.resolve("client.log").toFile())
            .start();
    try {
      long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
      while (!Files.exists(ready) && System.nanoTime() < timeout) Thread.sleep(25);
      assertTrue(Files.exists(ready));
      f.props.setProperty("parentPid", Long.toString(client.pid()));
      write(f.plan, f.props);
      Path helper = Path.of(System.getProperty("updater.installer.jar"));
      Process updater =
          new ProcessBuilder(java, "-Xmx32M", "-jar", helper.toString(), f.plan.toString())
              .redirectErrorStream(true)
              .redirectOutput(temp.resolve("updater.log").toFile())
              .start();
      try {
        Thread.sleep(300);
        assertTrue(client.isAlive());
        assertEquals(f.props.getProperty("installedSha256"), UpdateInstaller.sha256(f.installed));
        assertTrue(client.waitFor(8, TimeUnit.SECONDS));
        assertTrue(updater.waitFor(12, TimeUnit.SECONDS));
        assertEquals(
            0,
            updater.exitValue(),
            () -> {
              try {
                return Files.readString(temp.resolve("updater.log"));
              } catch (Exception e) {
                return e.toString();
              }
            });
        assertEquals(f.props.getProperty("downloadSha256"), UpdateInstaller.sha256(f.installed));
      } finally {
        if (updater.isAlive()) updater.destroy();
      }
    } finally {
      if (client.isAlive()) client.destroy();
    }
  }

  public static class HoldingClient {
    public static void main(String[] args) throws Exception {
      try (var jar = new ZipFile(args[0])) {
        Files.writeString(Path.of(args[1]), "ready");
        Thread.sleep(2500);
      }
    }
  }
}
