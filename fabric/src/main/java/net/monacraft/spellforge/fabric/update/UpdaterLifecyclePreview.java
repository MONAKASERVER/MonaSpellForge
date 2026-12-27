package net.monacraft.spellforge.fabric.update;

import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

/** Explicit development fixture. Only a new sandbox profile under workspace-preview is modified. */
public final class UpdaterLifecyclePreview {
  public static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<Minecraft>() {
              ClientAutoUpdater updater;
              Path game, installed;
              String oldSha;
              int ticks, preparedAt;

              Object field(String name) throws Exception {
                var f = ClientAutoUpdater.class.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(updater);
              }

              void pass(boolean ok, String label) {
                if (!ok) throw new IllegalStateException("UPDATER_PREVIEW_FAIL " + label);
                org.slf4j.LoggerFactory.getLogger("MonaSpellForge-Updater")
                    .info("UPDATER_PREVIEW_PASS {}", label);
              }

              public void accept(Minecraft client) {
                try {
                  if (ticks == 0) {
                    if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                      return;
                    game =
                        Path.of(
                                "workspace-preview",
                                "updater-sandbox-" + System.currentTimeMillis())
                            .toAbsolutePath();
                    Files.createDirectories(game.resolve("mods"));
                    installed = game.resolve("mods/MonaSpellForge-initial.jar");
                    try (var zip = new ZipOutputStream(Files.newOutputStream(installed))) {
                      zip.putNextEntry(new ZipEntry("fabric.mod.json"));
                      zip.write(
                          "{\"id\":\"monaspellforge\",\"version\":\"2.0.0-alpha.37\"}"
                              .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                      zip.closeEntry();
                    }
                    oldSha = UpdatePackageVerifier.sha256(installed);
                    var environment = new HashMap<String, String>();
                    for (var mod : FabricLoader.getInstance().getAllMods())
                      environment.put(
                          mod.getMetadata().getId(),
                          mod.getMetadata().getVersion().getFriendlyString());
                    environment.putIfAbsent("java", "25");
                    var constructor =
                        ClientAutoUpdater.class.getDeclaredConstructor(
                            Path.class, Path.class, String.class, String.class, Map.class);
                    constructor.setAccessible(true);
                    updater =
                        constructor.newInstance(
                            game, installed, "2.0.0-alpha.37", "26.1.2", environment);
                    ClientLifecycleEvents.CLIENT_STOPPING.register(c -> {
                      try {
                        var method = ClientAutoUpdater.class.getDeclaredMethod("stopping");
                        method.setAccessible(true);
                        method.invoke(updater);
                      } catch (Exception failure) {
                        throw new RuntimeException(failure);
                      }
                    });
                    if (Boolean.getBoolean("monaspellforge.previewUpdaterRemote"))
                      updater.requestCheck();
                    else {
                      String currentVersion =
                          FabricLoader.getInstance()
                              .getModContainer("monaspellforge")
                              .orElseThrow()
                              .getMetadata()
                              .getVersion()
                              .getFriendlyString();
                      Path source =
                          Path.of(
                                  "../build/libs/MonaSpellForge-Fabric-26.1.2-"
                                      + currentVersion
                                      + ".jar")
                              .toAbsolutePath();
                      Path download =
                          game.resolve("config/monaspellforge-updater/fixture.download");
                      Files.copy(source, download);
                      String sha = UpdatePackageVerifier.sha256(download);
                      UpdatePackageVerifier.verify(
                          download, sha, currentVersion, SpellForgeProtocol.VERSION, environment);
                      var release =
                          new UpdateReleases.Release(
                              currentVersion,
                              "v" + currentVersion,
                              source.getFileName().toString(),
                              java.net.URI.create(
                                  "https://github.com/MONAKASERVER/MonaSpellForge/releases/download/v"
                                      + currentVersion
                                      + "/"
                                      + source.getFileName()),
                              Files.size(source),
                              sha,
                              null);
                      var method =
                          ClientAutoUpdater.class.getDeclaredMethod(
                              "prepare", UpdateReleases.Release.class, Path.class, String.class);
                      method.setAccessible(true);
                      method.invoke(updater, release, download, sha);
                      method =
                          ClientAutoUpdater.class.getDeclaredMethod("notifyUser", String.class);
                      method.setAccessible(true);
                      method.invoke(null, "更新準備完了: " + currentVersion + "。Minecraft終了後に適用します");
                    }
                  }
                  ticks++;
                  if (preparedAt == 0 && field("readyPlan") != null) {
                    pass(
                        UpdatePackageVerifier.sha256(installed).equals(oldSha),
                        "running Minecraft leaves installed JAR unchanged");
                    Files.writeString(
                        Path.of("workspace-preview/updater-result.json"),
                        new com.google.gson.Gson()
                            .toJson(
                                Map.of(
                                    "gameDirectory",
                                    game.toString(),
                                    "oldSha256",
                                    oldSha,
                                    "mode",
                                    Boolean.getBoolean("monaspellforge.previewUpdaterRemote")
                                        ? "github"
                                        : "local")));
                    preparedAt = ticks;
                  }
                  if (preparedAt > 0 && ticks == preparedAt + 20) {
                    Files.createDirectories(Path.of("workspace-preview/screenshots"));
                    Screenshot.grab(
                        new File("workspace-preview"),
                        "updater-prepared.png",
                        client.getMainRenderTarget(),
                        1,
                        c -> {});
                  }
                  if (preparedAt > 0 && ticks >= preparedAt + 50) {
                    pass(
                        UpdatePackageVerifier.sha256(installed).equals(oldSha),
                        "no replacement before CLIENT_STOPPING");
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge-Updater")
                        .info("UPDATER_PREVIEW_EXIT_FOR_INSTALL");
                    client.stop();
                  }
                  if (ticks > 2400)
                    throw new IllegalStateException(
                        "UPDATER_PREVIEW_TIMEOUT " + ClientAutoUpdater.status());
                } catch (Exception error) {
                  throw new RuntimeException(error);
                }
              }
            }
            ::accept);
  }

  private UpdaterLifecyclePreview() {}
}
