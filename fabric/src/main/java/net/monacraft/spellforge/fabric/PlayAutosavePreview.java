package net.monacraft.spellforge.fabric;

import java.io.File;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.input.*;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/**
 * Explicit development replay: actual UI inputs, local protocol replies, no production connection.
 */
final class PlayAutosavePreview {
  static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<Minecraft>() {
              int ticks, writes;
              SpellForgeScreen screen;
              Circuit stored;
              Frame pending;
              boolean started;

              Object field(String name) throws Exception {
                var f = SpellForgeScreen.class.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(screen);
              }

              Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
                var m = SpellForgeScreen.class.getDeclaredMethod(name, types);
                m.setAccessible(true);
                return m.invoke(screen, args);
              }

              Circuit current() throws Exception {
                return (Circuit) field("circuit");
              }

              void check(boolean ok, String label) {
                if (!ok) throw new IllegalStateException("PLAY_PREVIEW_FAIL " + label);
                org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                    .info("PLAY_PREVIEW_PASS {}", label);
              }

              void receive(Minecraft client, Type type, UUID id, String payload, Circuit c) {
                MonaSpellForgeClient.receive(
                    client,
                    SpellForgeProtocol.encode(
                        new Frame(type, id, "play-token", c.circuitId(), c.revision(), payload)));
              }

              void click(Minecraft client, String text) {
                var button =
                    client.screen.children().stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(b -> b.getMessage().getString().equals(text))
                        .findFirst()
                        .orElseThrow();
                var e =
                    new MouseButtonEvent(
                        button.getX() + 4, button.getY() + 4, new MouseButtonInfo(0, 0));
                client.screen.mouseClicked(e, false);
                client.screen.mouseReleased(e);
              }

              void rebuild() throws Exception {
                var m = Screen.class.getDeclaredMethod("rebuildWidgets");
                m.setAccessible(true);
                m.invoke(screen);
              }

              int[] port(int index, String id) throws Exception {
                var canvas = invoke("canvasRect", new Class[] {});
                var boxes =
                    (Map<?, ?>) invoke("layoutNodes", new Class[] {canvas.getClass()}, canvas);
                var node = current().nodes().get(index);
                var box = boxes.get(node.nodeId());
                var port =
                    invoke(
                        "port",
                        new Class[] {CircuitNode.class, box.getClass(), String.class},
                        node,
                        box,
                        id);
                var x = port.getClass().getDeclaredMethod("x");
                var y = port.getClass().getDeclaredMethod("y");
                x.setAccessible(true);
                y.setAccessible(true);
                return new int[] {(int) x.invoke(port), (int) y.invoke(port)};
              }

              void connect(int source, int target) throws Exception {
                int[] a = port(source, "exec_out"), b = port(target, "exec_in");
                screen.mouseClicked(
                    new MouseButtonEvent(a[0], a[1], new MouseButtonInfo(0, 0)), false);
                var event = new MouseButtonEvent(b[0], b[1], new MouseButtonInfo(0, 0));
                screen.mouseDragged(event, b[0] - a[0], b[1] - a[1]);
                screen.mouseReleased(event);
              }

              void rename(String name) throws Exception {
                var windows = (WorkbenchWindows) field("windows");
                windows.show(WorkbenchWindows.Panel.CONTROLS);
                windows.window(WorkbenchWindows.Panel.CONTROLS).collapsed = false;
                rebuild();
                screen.children().stream()
                    .filter(EditBox.class::isInstance)
                    .map(EditBox.class::cast)
                    .filter(b -> b.getMessage().getString().equals("魔術名"))
                    .findFirst()
                    .orElseThrow()
                    .setValue(name);
              }

              void success(Minecraft client) throws Exception {
                var sent = MonaSpellForgeClient.fromJson(pending.payload(), Circuit.class);
                stored =
                    new Circuit(
                        sent.circuitId(),
                        sent.ownerId(),
                        sent.name(),
                        sent.revision() + 1,
                        sent.schemaVersion(),
                        sent.nodes(),
                        sent.edges(),
                        sent.createdAt(),
                        java.time.Instant.now());
                receive(
                    client,
                    Type.SAVE_RESULT,
                    pending.requestId(),
                    MonaSpellForgeClient.json(Map.of("saved", true, "circuit", stored)),
                    stored);
              }

              void shot(Minecraft c, String name) {
                new File("workspace-preview/screenshots").mkdirs();
                Screenshot.grab(
                    new File("workspace-preview"), name, c.getMainRenderTarget(), 1, x -> {});
              }

              public void accept(Minecraft client) {
                try {
                  if (!started) {
                    if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                      return;
                    started = true;
                    UUID owner = UUID.randomUUID();
                    List<CircuitNode> nodes = new ArrayList<>();
                    String[] ids = {
                      "RIGHT_CLICK", "FIRE", "PROJECTILE", "EFFICIENCY", "TRUE_DAMAGE"
                    };
                    for (int i = 0; i < ids.length; i++)
                      nodes.add(
                          new CircuitNode(
                              UUID.randomUUID(),
                              i,
                              UUID.randomUUID(),
                              ids[i],
                              1,
                              Map.of(),
                              i * 1.2,
                              1));
                    var now = java.time.Instant.now();
                    stored =
                        new Circuit(
                            UUID.randomUUID(),
                            owner,
                            "配線後のプレイ保存",
                            41,
                            1,
                            nodes,
                            List.of(
                                new CircuitEdge(
                                    UUID.randomUUID(),
                                    nodes.get(0).nodeId(),
                                    "exec_out",
                                    nodes.get(1).nodeId(),
                                    "exec_in"),
                                new CircuitEdge(
                                    UUID.randomUUID(),
                                    nodes.get(1).nodeId(),
                                    "exec_out",
                                    nodes.get(2).nodeId(),
                                    "exec_in"),
                                new CircuitEdge(
                                    UUID.randomUUID(),
                                    nodes.get(1).nodeId(),
                                    "element",
                                    nodes.get(2).nodeId(),
                                    "element")),
                            now,
                            now);
                    receive(client, Type.HELLO_ACK, UUID.randomUUID(), "1", stored);
                    screen = new SpellForgeScreen(null, stored, "play-token");
                    client.setScreen(screen);
                    MonaSpellForgeClient.keepWorkbench(screen);
                    var windows = (WorkbenchWindows) field("windows");
                    for (var panel : WorkbenchWindows.Panel.values())
                      windows.window(panel).visible = panel == WorkbenchWindows.Panel.CANVAS;
                    windows.show(WorkbenchWindows.Panel.CANVAS);
                    rebuild();
                    MonaSpellForgeClient.previewTransport(frame -> {
                      if (frame.type() == Type.SAVE_REQ) {
                        writes++;
                        pending = frame;
                      }
                      if (frame.type() == Type.HELLO)
                        receive(client, Type.HELLO_ACK, frame.requestId(), "1", stored);
                    });
                  }
                  ticks++;
                  if (ticks == 15) connect(2, 3);
                  if (ticks == 20) connect(3, 4);
                  if (ticks == 25) {
                    check(
                        new CircuitCompiler(FragmentCatalog.defaults()).compile(current()).valid(),
                        "mouse connections repair EFFICIENCY and TRUE_DAMAGE inputs");
                    check(screen.hasUnsavedEdits(), "connected graph is not yet persisted");
                  }
                  if (ticks == 30) {
                    click(client, "プレイ");
                    check(
                        writes == 1 && client.screen == screen && !screen.playing(),
                        "Play sends exactly one save and stays until acknowledgement");
                    check(
                        MonaSpellForgeClient.fromJson(pending.payload(), Circuit.class)
                                .edges()
                                .size()
                            == 5,
                        "save request contains new wires");
                    screen.enterPlay();
                    check(writes == 1, "repeated play waits for existing write");
                  }
                  if (ticks == 33) shot(client, "play-waits-for-save.png");
                  if (ticks == 35) {
                    receive(
                        client,
                        Type.SAVE_RESULT,
                        UUID.randomUUID(),
                        MonaSpellForgeClient.json(Map.of("saved", true, "circuit", stored)),
                        stored);
                    check(
                        client.screen == screen && !screen.playing(),
                        "unrelated acknowledgement cannot finish Play");
                  }
                  if (ticks == 40) {
                    success(client);
                    check(
                        screen.playing() && stored.revision() == 42,
                        "matching save enters Play with revision 42");
                    check(stored.edges().size() == 5, "saved graph retains both new wires");
                  }
                  if (ticks == 45) {
                    screen.resumeEditing();
                    click(client, "プレイ");
                    check(
                        writes == 1 && screen.playing(),
                        "clean play does not create another revision");
                  }
                  if (ticks == 50) {
                    screen.resumeEditing();
                    rename("保存失敗でも編集保持");
                    click(client, "保存");click(client,"プレイ");check(writes==2&&!screen.playing(),"Play can wait for an existing manual save");
                  }
                  if (ticks == 55) {
                    receive(
                        client,
                        Type.SAVE_RESULT,
                        pending.requestId(),
                        MonaSpellForgeClient.json(
                            Map.of(
                                "saved", false, "message", "MISSING_FRAGMENT", "circuit", stored)),
                        stored);
                    check(
                        client.screen == screen && screen.hasUnsavedEdits() && !screen.playing(),
                        "save failure keeps dirty editor");
                  }
                  if (ticks == 58) shot(client, "play-save-failure-keeps-editor.png");
                  if (ticks == 60) click(client, "プレイ");
                  if (ticks == 65) {
                    receive(client, Type.ERROR, pending.requestId(), "INVALID_SESSION", stored);
                    check(
                        client.screen == screen && screen.hasUnsavedEdits() && !screen.playing(),
                        "session failure does not discard or enter Play");
                  }
                  if (ticks == 70) click(client, "プレイ");
                  if (ticks == 75) {
                    success(client);
                    check(
                        screen.playing() && stored.revision() == 43,
                        "retry confirms save before entering Play");
                  }
                  if (ticks == 85) {
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                        .info("PLAY_PREVIEW_COMPLETE");
                    client.stop();
                  }
                } catch (Exception e) {
                  throw new RuntimeException(e);
                }
              }
            }
            ::accept);
  }

  private PlayAutosavePreview() {}
}
