package net.monacraft.spellforge.desktop;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.monacraft.spellforge.desktop.DesktopProtocol.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class DesktopProcessTest {
  @TempDir Path temp;

  @Test
  void authenticatedProcessExitsOnSocketEof() throws Exception {
    Assumptions.assumeTrue(Boolean.getBoolean("monaspellforge.desktop.testUI"));
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      server.setSoTimeout(15000);
      String token = UUID.randomUUID().toString() + UUID.randomUUID();
      Path java =
          Path.of(
              System.getProperty("java.home"),
              "bin",
              System.getProperty("os.name").contains("Windows") ? "javaw.exe" : "java");
      Path jar = Path.of(System.getProperty("monaspellforge.desktop.jar"));
      assertTrue(Files.exists(jar));
      ProcessBuilder b =
          new ProcessBuilder(
              java.toString(), "-Xmx256m", "-Djava.awt.headless=false", "-jar", jar.toString());
      b.environment().put("MSF_DESKTOP_PORT", "" + server.getLocalPort());
      b.environment().put("MSF_DESKTOP_TOKEN", token);
      b.environment().put("MSF_DESKTOP_PREFS", temp.resolve("windows.json").toString());
      b.redirectErrorStream(true).redirectOutput(temp.resolve("child.log").toFile());
      Process p = b.start();
      try {
        try (Socket socket = server.accept()) {
          socket.setSoTimeout(10000);
          Packet hello =
              DesktopMain.JSON.fromJson(DesktopWire.read(socket.getInputStream()), Packet.class);
          assertEquals("hello", hello.type());
          assertEquals(DesktopProtocol.VERSION + ":" + token, hello.payload());
          DesktopWire.write(
              socket.getOutputStream(), DesktopMain.JSON.toJson(new Packet("ready", null, "")));
          Snapshot snap =
              new Snapshot(
                  1,
                  Circuit.empty(UUID.randomUUID()),
                  List.of(),
                  false,
                  Map.of(),
                  "Process test",
                  List.of(),
                  false,
                  false);
          DesktopWire.write(
              socket.getOutputStream(),
              DesktopMain.JSON.toJson(new Packet("state", null, DesktopMain.JSON.toJson(snap))));
          Thread.sleep(800);
          assertTrue(p.isAlive());
        }
        assertTrue(p.waitFor(8, TimeUnit.SECONDS), "Companion must exit on Minecraft disconnect");
        assertEquals(0, p.exitValue(), Files.readString(temp.resolve("child.log")));
        assertTrue(Files.exists(temp.resolve("windows.json")));
      } finally {
        if (p.isAlive()) p.destroyForcibly();
      }
    }
  }
}
