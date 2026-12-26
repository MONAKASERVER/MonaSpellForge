package net.monacraft.spellforge.fabric;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.monacraft.spellforge.desktop.*;
import net.monacraft.spellforge.desktop.DesktopProtocol.*;

/** Loopback-only, nonce-authenticated companion. All Minecraft edits run on the client thread. */
final class DesktopWorkspaceBridge {
  private static volatile Session session;

  static boolean active() {
    return session != null;
  }

  static void open(SpellForgeScreen screen) {
    if (session != null) {
      session.offer(new Packet("focus", null, ""));
      return;
    }
    Minecraft mc = Minecraft.getInstance();
    int[] x = {0}, y = {0}, w = {1280}, h = {720};
    long window = mc.getWindow().handle();
    org.lwjgl.glfw.GLFW.glfwGetWindowPos(window, x, y);
    org.lwjgl.glfw.GLFW.glfwGetWindowSize(window, w, h);
    Session s = new Session(mc, screen, x[0] + "," + y[0] + "," + w[0] + "," + h[0]);
    session = s;
    s.observe(screen);
    Thread.ofVirtual().name("MSF-desktop-launch").start(s::run);
  }

  static void tick(SpellForgeScreen workbench) {
    Session s = session;
    if (s != null && workbench != null) s.observe(workbench);
  }

  static void stop() {
    Session s = session;
    session = null;
    if (s != null) s.close();
  }

  private static final class Session {
    final Minecraft client;
    final Path game;
    final String gameBounds;
    final BlockingQueue<Packet> output = new ArrayBlockingQueue<>(32);
    volatile boolean stopped;
    volatile ServerSocket listener;
    volatile Socket peer;
    volatile Process process;
    SpellForgeScreen screen;
    long version;

    Session(Minecraft client, SpellForgeScreen screen, String bounds) {
      this.client = client;
      this.screen = screen;
      game = client.gameDirectory.toPath();
      gameBounds = bounds;
    }

    Snapshot previous;

    void observe(SpellForgeScreen target) {
      screen = target;
      Snapshot next = target.desktopSnapshot(version);
      if (previous == null
          || !previous.circuit().equals(next.circuit())
          || !previous.palette().equals(next.palette())
          || previous.operator() != next.operator()
          || !previous.customNames().equals(next.customNames())) version++;
      next = target.desktopSnapshot(version);
      if (!next.equals(previous)) {
        previous = next;
        offer(new Packet("state", null, MonaSpellForgeClient.json(next)));
      }
    }

    void offer(Packet packet) {
      if (stopped) return;
      if (packet.type().equals("state")) output.removeIf(p -> p.type().equals("state"));
      if (!output.offer(packet)) close();
    }

    void command(Packet packet) {
      try {
        if (stopped || session != this) return;
        if (!"command".equals(packet.type()) || packet.id() == null)
          throw new IllegalArgumentException("未対応の通信です");
        Command c = MonaSpellForgeClient.fromJson(packet.payload(), Command.class);
        observe(screen);
        if (c.version() != version && !c.action().equals("game"))
          throw new IllegalStateException("別画面で更新されました。最新表示で再操作してください");
        // A naming/configuration dialog retains its own copy. Prevent it from saving an obsolete
        // circuit.
        if (client.screen != null
            && !(client.screen instanceof SpellForgeScreen)
            && !c.action().equals("game")) throw new IllegalStateException("ゲーム内の別の編集画面を閉じてください");
        screen.desktopCommand(c);
        observe(screen);
        offer(new Packet("ack", packet.id(), ""));
      } catch (Exception e) {
        offer(new Packet("error", packet.id(), Objects.toString(e.getMessage(), "操作に失敗しました")));
      }
    }

    void run() {
      Thread writer = null;
      try {
        Path cache = game.resolve("config/monaspellforge/desktop");
        Files.createDirectories(cache);
        byte[] bytes;
        try (InputStream in =
            DesktopWorkspaceBridge.class.getResourceAsStream(
                "/assets/monaspellforge/desktop/desktop-helper.jar")) {
          if (in == null) throw new IOException("補助ウィンドウのJARが見つかりません");
          bytes = in.readAllBytes();
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        Path jar = cache.resolve("desktop-" + hash.substring(0, 16) + ".jar");
        if (!Files.exists(jar)) Files.write(jar, bytes, StandardOpenOption.CREATE_NEW);
        byte[] nonce = new byte[32];
        new SecureRandom().nextBytes(nonce);
        String token = HexFormat.of().formatHex(nonce);
        ServerSocket server = new ServerSocket();
        listener = server;
        server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 4);
        server.setSoTimeout(1500);
        String binary =
            System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")
                ? "javaw.exe"
                : "java";
        Path javaBinary = Path.of(System.getProperty("java.home"), "bin", binary);
        ProcessBuilder builder =
            new ProcessBuilder(
                javaBinary.toString(),
                "-Xms32m",
                "-Xmx256m",
                "-Djava.awt.headless=false",
                "-Dfile.encoding=UTF-8",
                "-jar",
                jar.toString());
        builder.environment().put("MSF_DESKTOP_PORT", Integer.toString(server.getLocalPort()));
        builder.environment().put("MSF_DESKTOP_TOKEN", token);
        builder
            .environment()
            .put("MSF_DESKTOP_PREFS", cache.resolve("windows.json").toAbsolutePath().toString());
        builder.environment().put("MSF_GAME_BOUNDS", gameBounds);
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()
            && Boolean.getBoolean("monaspellforge.desktopPreview"))
          builder.environment().put("MSF_DESKTOP_AUTOTEST", "true");
        builder.redirectErrorStream(true).redirectOutput(cache.resolve("desktop.log").toFile());
        if (stopped) return;
        process = builder.start();
        if (stopped) return;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!stopped && System.nanoTime() < deadline && process.isAlive()) {
          Socket socket;
          try {
            socket = server.accept();
          } catch (SocketTimeoutException e) {
            continue;
          }
          socket.setSoTimeout(1500);
          socket.setTcpNoDelay(true);
          try {
            String hello = readHello(socket.getInputStream());
            Packet p = MonaSpellForgeClient.fromJson(hello, Packet.class);
            if (p == null
                || !"hello".equals(p.type())
                || !MessageDigest.isEqual(
                    (DesktopProtocol.VERSION + ":" + token)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    p.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
              socket.close();
              continue;
            }
          } catch (Exception bad) {
            socket.close();
            continue;
          }
          peer = socket;
          break;
        }
        server.close();
        if (peer == null) throw new IOException("補助ウィンドウを起動できませんでした（desktop.log を確認）");
        DesktopWire.write(
            peer.getOutputStream(), MonaSpellForgeClient.json(new Packet("ready", null, "")));
        peer.setSoTimeout(0);
        writer =
            Thread.ofVirtual()
                .name("MSF-desktop-writer")
                .start(() -> {
                  try {
                    while (!stopped) {
                      Packet p = output.poll(1, TimeUnit.SECONDS);
                      if (p != null)
                        DesktopWire.write(peer.getOutputStream(), MonaSpellForgeClient.json(p));
                    }
                  } catch (Exception e) {
                    close();
                  }
                });
        String line;
        while (!stopped && (line = DesktopWire.read(peer.getInputStream())) != null) {
          Packet packet = MonaSpellForgeClient.fromJson(line, Packet.class);
          CompletableFuture<Void> done = new CompletableFuture<>();
          client.execute(() -> {
            try {
              command(packet);
            } finally {
              done.complete(null);
            }
          });
          done.get(10, TimeUnit.SECONDS);
        }
      } catch (Exception error) {
        if (!stopped)
          client.execute(() ->
              screen.desktopError("3画面工房: " + Objects.toString(error.getMessage(), "起動できませんでした")));
      } finally {
        if (writer != null) writer.interrupt();
        close();
        client.execute(() -> {
          if (session == this) session = null;
        });
      }
    }

    static String readHello(InputStream in) throws IOException {
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      for (int c; (c = in.read()) != -1; ) {
        if (c == 10) return b.toString(java.nio.charset.StandardCharsets.UTF_8);
        if (b.size() >= 512) throw new IOException("Handshake too large");
        b.write(c);
      }
      throw new EOFException();
    }

    void close() {
      if (stopped) return;
      stopped = true;
      try {
        if (listener != null) listener.close();
      } catch (IOException ignored) {
      }
      try {
        if (peer != null) peer.close();
      } catch (IOException ignored) {
      }
      Thread.ofVirtual()
          .start(() -> {
            Process child = process;
            if (child != null)
              try {
                if (!child.waitFor(2, TimeUnit.SECONDS)) {
                  child.destroy();
                  if (!child.waitFor(2, TimeUnit.SECONDS)) child.destroyForcibly();
                }
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
          });
    }
  }

  private DesktopWorkspaceBridge() {}
}
