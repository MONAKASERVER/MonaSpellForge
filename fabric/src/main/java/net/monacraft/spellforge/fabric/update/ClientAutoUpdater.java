package net.monacraft.spellforge.fabric.update;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import org.slf4j.LoggerFactory;

/** Background checks/downloads only; the isolated installer applies after this JVM exits. */
public final class ClientAutoUpdater {
  private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
  private static final org.slf4j.Logger LOG = LoggerFactory.getLogger("MonaSpellForge-Updater");
  private static ClientAutoUpdater instance;
  private static volatile String status = "自動更新の初期化前です";
  private static final ConcurrentLinkedQueue<String> notifications = new ConcurrentLinkedQueue<>();
  private static volatile boolean clientStarted;

  private record Config(boolean enabled, boolean includePrereleases, int checkIntervalMinutes) {}

  private final Path game, installed, work, configFile;
  private final String version, minecraft;
  private final Map<String, String> environment;
  private volatile Config config;
  private volatile Path readyPlan;
  private volatile boolean stopping;
  private final AtomicBoolean checking = new AtomicBoolean();
  private final GitHubUpdateClient network = new GitHubUpdateClient();
  private final ScheduledExecutorService worker =
      Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "MonaSpellForge updater");
        thread.setDaemon(true);
        return thread;
      });

  public static void initialize() {
    ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
      clientStarted = true;
      showNotifications(client);
    });
    ClientLifecycleEvents.CLIENT_STOPPING.register(client -> clientStarted = false);
    ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
        dispatcher.register(
            literal("msfupdate")
                .executes(ctx -> {
                  ctx.getSource().sendFeedback(Component.literal(status));
                  return 1;
                })
                .then(
                    literal("status")
                        .executes(ctx -> {
                          ctx.getSource().sendFeedback(Component.literal(status));
                          return 1;
                        }))
                .then(
                    literal("check")
                        .executes(ctx -> {
                          if (instance != null) instance.requestCheck();
                          ctx.getSource().sendFeedback(Component.literal(status));
                          return 1;
                        }))
                .then(
                    literal("off")
                        .executes(ctx -> {
                          if (instance != null) instance.enabled(false);
                          ctx.getSource().sendFeedback(Component.literal(status));
                          return 1;
                        }))
                .then(
                    literal("on")
                        .executes(ctx -> {
                          if (instance != null) instance.enabled(true);
                          ctx.getSource().sendFeedback(Component.literal(status));
                          return 1;
                        }))));
    try {
      FabricLoader loader = FabricLoader.getInstance();
      if (loader.isDevelopmentEnvironment()) {
        status = "開発環境では自動更新を停止しています";
        return;
      }
      var mod = loader.getModContainer("monaspellforge").orElseThrow();
      if (mod.getOrigin().getKind() != ModOrigin.Kind.PATH
          || mod.getOrigin().getPaths().size() != 1)
        throw new IOException("通常のmodsフォルダーへ手動導入してください");
      Path game = loader.getGameDir().toRealPath(),
          installed = mod.getOrigin().getPaths().getFirst().toAbsolutePath().normalize();
      Path mods = game.resolve("mods").toRealPath();
      if (!mods.startsWith(game)
          || !Files.isRegularFile(installed, LinkOption.NOFOLLOW_LINKS)
          || !installed.getParent().toRealPath().equals(mods)
          || !installed.getFileName().toString().endsWith(".jar"))
        throw new IOException("通常のmods直下のJARだけ自動更新できます");
      Map<String, String> environment = new HashMap<>();
      for (var value : loader.getAllMods())
        environment.put(
            value.getMetadata().getId(), value.getMetadata().getVersion().getFriendlyString());
      environment.putIfAbsent("java", Integer.toString(Runtime.version().feature()));
      instance =
          new ClientAutoUpdater(
              game,
              installed,
              mod.getMetadata().getVersion().getFriendlyString(),
              environment.get("minecraft"),
              environment);
      ClientLifecycleEvents.CLIENT_STOPPING.register(client -> instance.stopping());
      instance.worker.scheduleWithFixedDelay(
          instance::requestCheck,
          10,
          instance.config.checkIntervalMinutes() * 60L,
          TimeUnit.SECONDS);
    } catch (Exception error) {
      status = "自動更新は利用できません。手動更新は可能です";
      LOG.warn("Auto-updater not started: {}", error.getClass().getSimpleName());
    }
  }

  private ClientAutoUpdater(
      Path game, Path installed, String version, String minecraft, Map<String, String> environment)
      throws Exception {
    this.game = game;
    this.installed = installed;
    this.version = version;
    this.minecraft = minecraft;
    this.environment = Map.copyOf(environment);
    this.work = game.resolve("config/monaspellforge-updater");
    Files.createDirectories(work);
    if (!work.toRealPath().startsWith(game)) throw new IOException("External updater directory");
    configFile = work.resolve("settings.json");
    config = readConfig();
    status = "MonaSpellForge " + version + " / 自動更新" + (config.enabled() ? "ON" : "OFF");
    Path plan = work.resolve("pending.properties");
    if (Files.isRegularFile(plan) && Files.size(plan) < 65536) {
      Properties p = new Properties();
      try (InputStream input = Files.newInputStream(plan)) {
        p.load(input);
      }
      if (p.getProperty("state", "").equals("installed")
          && p.getProperty("version", "").equals(version)) {
        status = "MonaSpellForge " + version + " への自動更新が完了しました";
        notifyUser(status);
      }
    }
  }

  private Config readConfig() throws Exception {
    if (!Files.exists(configFile)) {
      Config defaults = new Config(true, true, 30);
      writeConfig(defaults);
      return defaults;
    }
    try {
      if (Files.size(configFile) > 16384) throw new IOException("Config too large");
      Config value = GSON.fromJson(Files.readString(configFile), Config.class);
      return new Config(
          value.enabled(),
          value.includePrereleases(),
          Math.clamp(value.checkIntervalMinutes(), 15, 1440));
    } catch (Exception invalid) {
      LOG.warn("Invalid updater settings; automatic updates disabled");
      return new Config(false, true, 30);
    }
  }

  private void writeConfig(Config value) throws IOException {
    Path tmp = configFile.resolveSibling("settings.json.tmp");
    Files.writeString(tmp, GSON.toJson(value) + "\n");
    Files.move(
        tmp, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }

  private synchronized void enabled(boolean enabled) {
    try {
      config = new Config(enabled, config.includePrereleases(), config.checkIntervalMinutes());
      writeConfig(config);
      if (!enabled) {
        readyPlan = null;
        status = "自動更新OFF。予約更新も適用しません";
      } else {
        status = "自動更新ON。更新を確認します";
        requestCheck();
      }
    } catch (Exception error) {
      status = "自動更新の設定を保存できませんでした";
    }
  }

  public void requestCheck() {
    if (!config.enabled()) {
      status = "自動更新OFF（/msfupdate on で有効化）";
      return;
    }
    if (stopping || readyPlan != null || !checking.compareAndSet(false, true)) return;
    status = "MonaSpellForgeの更新を確認中です";
    try {
      worker.execute(() -> {
        try {
          check();
        } finally {
          checking.set(false);
        }
      });
    } catch (RejectedExecutionException closing) {
      checking.set(false);
    }
  }

  private void check() {
    try {
      var candidates = network.releases(version, minecraft, config.includePrereleases());
      if (candidates.isEmpty()) {
        status = "MonaSpellForge " + version + " は対象の最新版です";
        return;
      }
      for (var release : candidates.stream().limit(3).toList()) {
        if (stopping || !config.enabled()) return;
        Path file =
            work.resolve("pending-" + release.version() + "-" + UUID.randomUUID() + ".download");
        boolean queued = false;
        try {
          status = "MonaSpellForge " + release.version() + " を取得中です";
          String sha = network.download(release, file);
          UpdatePackageVerifier.verify(
              file, sha, release.version(), SpellForgeProtocol.VERSION, environment);
          if (stopping || !config.enabled()) return;
          prepare(release, file, sha);
          queued = true;
          status = "更新準備完了: " + release.version() + "。Minecraft終了後に適用します";
          notifyUser(status);
          return;
        } catch (Exception rejected) {
          LOG.info("Update candidate was not prepared: {}", rejected.getClass().getSimpleName());
        } finally {
          if (!queued) Files.deleteIfExists(file);
        }
      }
      status = "適用できる更新がありません。現在の版で利用できます";
    } catch (Exception error) {
      status = "更新を取得できませんでした。現在の版で利用できます";
      LOG.info("Update check postponed: {}", error.getClass().getSimpleName());
    }
  }

  private synchronized void prepare(UpdateReleases.Release release, Path file, String sha)
      throws Exception {
    if (stopping || !config.enabled()) throw new IOException("Update cancelled");
    Path helper = work.resolve("updater-helper.jar");
    try (InputStream in =
        ClientAutoUpdater.class.getResourceAsStream(
            "/assets/monaspellforge/updater/updater-helper.jar")) {
      if (in == null) throw new IOException("Installer helper is unavailable");
      Files.copy(in, helper, StandardCopyOption.REPLACE_EXISTING);
    }
    Properties p = new Properties();
    p.setProperty("gameDirectory", game.toString());
    p.setProperty("parentPid", Long.toString(ProcessHandle.current().pid()));
    p.setProperty("installedFile", installed.getFileName().toString());
    p.setProperty("installedSha256", UpdatePackageVerifier.sha256(installed));
    p.setProperty("downloadFile", file.getFileName().toString());
    p.setProperty("downloadSha256", sha);
    p.setProperty("version", release.version());
    p.setProperty("state", "ready");
    Path plan = work.resolve("pending.properties"), tmp = work.resolve("pending.properties.tmp");
    try (OutputStream output = Files.newOutputStream(tmp)) {
      p.store(output, "MonaSpellForge update after exit");
    }
    Files.move(tmp, plan, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    readyPlan = plan;
  }

  private synchronized void stopping() {
    stopping = true;
    worker.shutdownNow();
    network.stop();
    if (!config.enabled() || readyPlan == null) return;
    try {
      Path java =
          Path.of(
              System.getProperty("java.home"),
              "bin",
              System.getProperty("os.name").startsWith("Windows") ? "javaw.exe" : "java");
      new ProcessBuilder(
              java.toString(),
              "-Xms16M",
              "-Xmx64M",
              "-jar",
              work.resolve("updater-helper.jar").toString(),
              readyPlan.toString())
          .directory(work.toFile())
          .redirectErrorStream(true)
          .redirectOutput(ProcessBuilder.Redirect.appendTo(work.resolve("installer.log").toFile()))
          .start();
      LOG.info("Verified update will be applied after Minecraft exits");
    } catch (Exception error) {
      LOG.warn(
          "Could not start update installer; current JAR retained ({})",
          error.getClass().getSimpleName());
    }
  }

  private static void notifyUser(String message) {
    notifications.add(message);
    if (clientStarted) {
      Minecraft client = Minecraft.getInstance();
      client.execute(() -> showNotifications(client));
    }
  }

  private static void showNotifications(Minecraft client) {
    String text;
    while ((text = notifications.poll()) != null)
      SystemToast.add(
          client.getToastManager(),
          new SystemToast.SystemToastId(8000),
          Component.literal("MonaSpellForge 更新"),
          Component.literal(text));
  }

  public static String status() {
    return status;
  }

  private ClientAutoUpdater() {
    throw new UnsupportedOperationException();
  }
}
