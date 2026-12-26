package net.monacraft.spellforge.desktop;

import static net.monacraft.spellforge.desktop.DesktopMain.JSON;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import net.monacraft.spellforge.desktop.DesktopProtocol.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class DesktopUiTest {
  @TempDir Path temp;
  DesktopWorkspace ui;
  Packet last;
  Snapshot current;
  int commands;

  void deliver(Circuit c) {
    current =
        new Snapshot(
            current == null ? 1 : current.version() + 1,
            c,
            List.of(
                new OwnedFragment(
                    UUID.fromString("00000000-0000-0000-0000-000000000001"), "RIGHT_CLICK", 1),
                new OwnedFragment(
                    UUID.fromString("00000000-0000-0000-0000-000000000002"), "FIRE", 1)),
            false,
            Map.of(),
            "有効な回路",
            List.of(),
            false,
            true);
    ui.receive(new Packet("state", null, JSON.toJson(current)));
  }

  void apply() {
    assertNotNull(last);
    Command cmd = JSON.fromJson(last.payload(), Command.class);
    assertEquals(current.version(), cmd.version());
    if (cmd.circuit() != null) deliver(cmd.circuit());
    ui.receive(new Packet("ack", last.id(), ""));
    last = null;
  }

  @Test
  void nativeWindowsEditingAndCleanup() throws Exception {
    Assumptions.assumeTrue(Boolean.getBoolean("monaspellforge.desktop.testUI"));
    try {
      SwingUtilities.invokeAndWait(() -> {
        ui =
            new DesktopWorkspace(
                temp.resolve("windows.json"),
                new Rectangle(0, 0, 1280, 720),
                p -> {
                  last = p;
                  commands++;
                },
                () -> {});
        ui.show();
        deliver(Circuit.empty(UUID.randomUUID()));
        assertTrue(ui.graphFrame.isVisible());
        assertTrue(ui.toolsFrame.isVisible());
        assertEquals(2, Arrays.stream(Frame.getFrames()).filter(Frame::isDisplayable).count());
        ui.add(current.palette().get(0), new Point2D.Double(0, 0));
        assertNotNull(ui.pending);
        assertFalse(ui.editable());
        apply();
        assertEquals(1, current.circuit().nodes().size());
        ui.add(current.palette().get(1), new Point2D.Double(2, 0));
        apply();
        assertEquals(2, current.circuit().nodes().size());
        assertEquals(0, ui.paletteModel.size());
        var ports = ui.canvas.ports();
        ui.canvas.connect(
            ports.stream().filter(p -> p.id().equals("exec_out")).findFirst().orElseThrow(),
            ports.stream().filter(p -> p.id().equals("exec_in")).findFirst().orElseThrow());
        apply();
        assertEquals(1, current.circuit().edges().size());
        ui.name.setText("三画面テストの炎");
        ui.edit(ui.named());
        apply();
        assertEquals("三画面テストの炎", current.circuit().name());
        ui.select(current.circuit().nodes().get(1).nodeId());
        ui.parameters.get("radius").setText("3");
        ui.applyParameters();
        apply();
        assertEquals("3", current.circuit().nodes().get(1).parameters().get("radius"));
        // Real canvas event dispatch, no global keyboard/mouse input.
        ui.canvas.fit();
        var n = current.circuit().nodes().getFirst();
        int x = (int) (ui.canvas.panX + (n.uiX() + .7) * 150 * ui.canvas.zoom),
            y = (int) (ui.canvas.panY + (n.uiY() + .15) * 150 * ui.canvas.zoom);
        ui.canvas.dispatchEvent(
            new MouseEvent(ui.canvas, MouseEvent.MOUSE_PRESSED, 0, 0, x, y, 1, false, 1));
        ui.canvas.dispatchEvent(
            new MouseEvent(
                ui.canvas,
                MouseEvent.MOUSE_DRAGGED,
                0,
                InputEvent.BUTTON1_DOWN_MASK,
                x + 60,
                y + 40,
                1,
                false,
                0));
        ui.canvas.dispatchEvent(
            new MouseEvent(
                ui.canvas, MouseEvent.MOUSE_RELEASED, 0, 0, x + 60, y + 40, 1, false, 1));
        apply();
        assertTrue(current.circuit().nodes().getFirst().uiX() > n.uiX());
        ui.command("save", ui.named(), null);
        assertFalse(ui.editable());
        ui.receive(new Packet("error", last.id(), "別画面で更新されました"));
        assertTrue(ui.editable());
        assertTrue(ui.status.getText().contains("別画面"));
        ui.toolsFrame.dispatchEvent(new WindowEvent(ui.toolsFrame, WindowEvent.WINDOW_CLOSING));
        assertFalse(ui.toolsFrame.isVisible());
        ui.receive(new Packet("focus", null, ""));
        assertTrue(ui.toolsFrame.isVisible());
        assertEquals(2, Arrays.stream(Frame.getFrames()).filter(Frame::isDisplayable).count());
        ui.graphFrame.setBounds(20, 30, 1100, 750);
        ui.toolsFrame.setBounds(1130, 30, 650, 750);
        ui.graphFrame.validate();
        ui.toolsFrame.validate();
        ui.canvas.fit();
        ui.receive(new Packet("ack", null, ""));
        var samples = new ArrayList<>(current.palette());
        for (String id : List.of("ICE", "ORBIT", "PROJECTILE", "REBOUND", "MAGNETIC"))
          samples.add(new OwnedFragment(UUID.randomUUID(), id, 1));
        current =
            new Snapshot(
                current.version() + 1,
                current.circuit(),
                samples,
                false,
                Map.of(),
                "ゲーム内の回路と同期しています",
                List.of(),
                false,
                true);
        ui.receive(new Packet("state", null, JSON.toJson(current)));
        ui.select(current.circuit().nodes().get(1).nodeId());
        ui.saveBounds();
        assertTrue(Files.exists(temp.resolve("windows.json")));
      });
      Thread.sleep(700);
      Path screenshots = Path.of("../artifacts/desktop-alpha27").toAbsolutePath();
      Files.createDirectories(screenshots);
      SwingUtilities.invokeAndWait(() -> {
        try {
          for (JFrame f : List.of(ui.graphFrame, ui.toolsFrame)) {
            java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(
                    f.getWidth(), f.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            f.printAll(g);
            g.dispose();
            ImageIO.write(
                image,
                "png",
                screenshots
                    .resolve(f == ui.graphFrame ? "circuit.png" : "palette-inspector.png")
                    .toFile());
          }
        } catch (Exception e) {
          throw new RuntimeException(e);
        }
      });
      assertTrue(commands >= 7);
    } finally {
      if (ui != null) SwingUtilities.invokeAndWait(() -> ui.shutdown());
    }
    assertFalse(ui.graphFrame.isDisplayable());
    assertFalse(ui.toolsFrame.isDisplayable());
  }
}
