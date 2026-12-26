package net.monacraft.spellforge.desktop;

import com.google.gson.*;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import javax.swing.*;
import net.monacraft.spellforge.desktop.DesktopProtocol.*;

/** Isolated AWT process: Minecraft intentionally enables headless AWT. */
public final class DesktopMain {
  static final Gson JSON =
      new GsonBuilder()
          .registerTypeAdapter(
              Instant.class,
              (JsonSerializer<Instant>) (v, t, c) -> new JsonPrimitive(v.toEpochMilli()))
          .registerTypeAdapter(
              Instant.class,
              (JsonDeserializer<Instant>) (v, t, c) -> Instant.ofEpochMilli(v.getAsLong()))
          .create();

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(System.getenv("MSF_DESKTOP_PORT"));
    String token = System.getenv("MSF_DESKTOP_TOKEN");
    if (port < 1 || port > 65535 || token == null || token.length() < 32)
      throw new IllegalArgumentException("Start from MonaSpellForge");
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 10000);
      socket.setTcpNoDelay(true);
      socket.setSoTimeout(15000);
      DesktopWire.write(
          socket.getOutputStream(),
          JSON.toJson(new Packet("hello", null, DesktopProtocol.VERSION + ":" + token)));
      Packet ready = JSON.fromJson(DesktopWire.read(socket.getInputStream()), Packet.class);
      if (ready == null || !ready.type().equals("ready"))
        throw new IOException("Authentication failed");
      socket.setSoTimeout(0);
      BlockingQueue<Packet> output = new ArrayBlockingQueue<>(32);
      CountDownLatch closed = new CountDownLatch(1);
      DesktopWorkspace[] ui = new DesktopWorkspace[1];
      Thread writer =
          Thread.ofVirtual()
              .start(() -> {
                try {
                  while (!socket.isClosed())
                    DesktopWire.write(socket.getOutputStream(), JSON.toJson(output.take()));
                } catch (Exception e) {
                  try {
                    socket.close();
                  } catch (IOException ignored) {
                  }
                }
              });
      SwingUtilities.invokeAndWait(() -> {
        UIManager.put("Label.font", new Font("Dialog", Font.PLAIN, 14));
        UIManager.put("Button.font", new Font("Dialog", Font.PLAIN, 13));
        UIManager.put("TextField.font", new Font("Dialog", Font.PLAIN, 14));
        UIManager.put("List.font", new Font("Dialog", Font.PLAIN, 14));
        ui[0] =
            new DesktopWorkspace(
                Path.of(System.getenv("MSF_DESKTOP_PREFS")),
                parseBounds(System.getenv("MSF_GAME_BOUNDS")),
                p -> {
                  if (!output.offer(p)) {
                    try {
                      socket.close();
                    } catch (IOException ignored) {
                    }
                  }
                },
                () -> {
                  try {
                    socket.close();
                  } catch (IOException ignored) {
                  }
                  closed.countDown();
                });
        ui[0].show();
      });
      int smokeStage = 0;
      long smokeRevision = 0;
      boolean smoke = "true".equals(System.getenv("MSF_DESKTOP_AUTOTEST"));
      try {
        String line;
        while ((line = DesktopWire.read(socket.getInputStream())) != null) {
          Packet p = JSON.fromJson(line, Packet.class);
          SwingUtilities.invokeLater(() -> ui[0].receive(p));
          // Explicit development fixture only; never enabled by the production launcher.
          if (smoke && p.type().equals("state")) {
            Snapshot state = JSON.fromJson(p.payload(), Snapshot.class);
            var c = state.circuit();
            if (smokeStage == 0) {
              smokeRevision = c.revision();
              var renamed =
                  new net.monacraft.spellforge.model.SpellModel.Circuit(
                      c.circuitId(),
                      c.ownerId(),
                      "3画面往復確認",
                      c.revision(),
                      c.schemaVersion(),
                      c.nodes(),
                      c.edges(),
                      c.createdAt(),
                      c.updatedAt());
              output.put(
                  new Packet(
                      "command",
                      UUID.randomUUID(),
                      JSON.toJson(new Command(state.version(), "edit", renamed, null))));
              smokeStage = 1;
            } else if (smokeStage == 1 && c.name().equals("3画面往復確認") && !state.busy()) {
              output.put(
                  new Packet(
                      "command",
                      UUID.randomUUID(),
                      JSON.toJson(new Command(state.version(), "save", null, null))));
              smokeStage = 2;
            } else if (smokeStage == 2 && c.revision() > smokeRevision) smokeStage = 3;
          }
        }
      } finally {
        writer.interrupt();
        SwingUtilities.invokeLater(() -> ui[0].shutdown());
        closed.await(5, TimeUnit.SECONDS);
      }
    }
  }

  static Rectangle parseBounds(String s) {
    try {
      String[] p = s.split(",");
      return new Rectangle(
          Integer.parseInt(p[0]),
          Integer.parseInt(p[1]),
          Integer.parseInt(p[2]),
          Integer.parseInt(p[3]));
    } catch (Exception e) {
      return new Rectangle(0, 0, 1280, 720);
    }
  }

  private DesktopMain() {}
}
