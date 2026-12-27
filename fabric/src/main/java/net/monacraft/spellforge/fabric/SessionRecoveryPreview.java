package net.monacraft.spellforge.fabric;

import java.io.File;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.input.*;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/** Development-only input replay with a simulated server; never opens a network connection. */
final class SessionRecoveryPreview {
  static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<Minecraft>() {
              int ticks, saves, hellos;
              Circuit circuit;
              ForgeLibraryScreen library;
              SpellForgeScreen editor;
              Frame validation;

              void check(boolean value, String label) {
                if (!value) throw new IllegalStateException("SESSION_PREVIEW_FAIL " + label);
                org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                    .info("SESSION_PREVIEW_PASS {}", label);
              }

              void receive(Minecraft c, Type type, UUID request, String token, String payload) {
                MonaSpellForgeClient.receive(
                    c,
                    SpellForgeProtocol.encode(
                        new Frame(
                            type,
                            request,
                            token,
                            circuit.circuitId(),
                            circuit.revision(),
                            payload)));
              }

              void click(Minecraft c, String label) {
                Button b =
                    c.screen.children().stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(x -> x.getMessage().getString().equals(label))
                        .findFirst()
                        .orElseThrow();
                var event =
                    new MouseButtonEvent(b.getX() + 3, b.getY() + 3, new MouseButtonInfo(0, 0));
                c.screen.mouseClicked(event, false);
                c.screen.mouseReleased(event);
              }

              void expandControls() {
                try {
                  var f = SpellForgeScreen.class.getDeclaredField("windows");
                  f.setAccessible(true);
                  var windows = (WorkbenchWindows) f.get(editor);
                  windows.show(WorkbenchWindows.Panel.CONTROLS);
                  windows.window(WorkbenchWindows.Panel.CONTROLS).collapsed = false;
                  var m = Screen.class.getDeclaredMethod("rebuildWidgets");
                  m.setAccessible(true);
                  m.invoke(editor);
                } catch (Exception e) {
                  throw new IllegalStateException(e);
                }
              }

              void rename(String name) {
                editor.children().stream()
                    .filter(EditBox.class::isInstance)
                    .map(EditBox.class::cast)
                    .filter(b -> b.getMessage().getString().equals("魔術名"))
                    .findFirst()
                    .orElseThrow()
                    .setValue(name);
              }

              String status() {
                try {
                  var f = SpellForgeScreen.class.getDeclaredField("status");
                  f.setAccessible(true);
                  return ((net.minecraft.network.chat.Component) f.get(editor)).getString();
                } catch (Exception e) {
                  throw new IllegalStateException(e);
                }
              }

              void shot(Minecraft c, String name) {
                new File("workspace-preview/screenshots").mkdirs();
                Screenshot.grab(
                    new File("workspace-preview"), name, c.getMainRenderTarget(), 1, x -> {});
              }

              public void accept(Minecraft c) {
                if (ticks == 0) {
                  if (!(c.screen instanceof TitleScreen) || c.getOverlay() != null) return;
                  circuit = Circuit.empty(UUID.randomUUID());
                  receive(c, Type.HELLO_ACK, UUID.randomUUID(), "old-window-token", "1");
                  var summary =
                      new CircuitSummary(
                          circuit.circuitId(), "再現回路", 0, 0, 0, false, circuit.updatedAt());
                  library =
                      new ForgeLibraryScreen(
                          null, new CircuitLibrary(List.of(summary), ""), "old-window-token");
                  c.setScreen(library);
                  MonaSpellForgeClient.previewTransport(frame -> {
                    if (frame.type() == Type.CIRCUIT_OPEN_REQ) {
                      check(
                          frame.sessionToken().equals("new-window-token"),
                          "retained library sends current token");
                      receive(
                          c,
                          Type.OPEN_EDITOR,
                          frame.requestId(),
                          "new-window-token",
                          MonaSpellForgeClient.json(circuit));
                    }
                    if (frame.type() == Type.SAVE_REQ) {
                      saves++;
                      if (saves == 1) {
                        receive(c, Type.ERROR, frame.requestId(), "", "INVALID_SESSION");
                      } else {
                        check(
                            frame.sessionToken().equals("recovered-token"),
                            "manual retry sends recovered token");
                        circuit = MonaSpellForgeClient.fromJson(frame.payload(), Circuit.class);
                        receive(
                            c,
                            Type.SAVE_RESULT,
                            frame.requestId(),
                            "recovered-token",
                            MonaSpellForgeClient.json(
                                Map.of("saved", true, "circuit", circuit, "message", "OK")));
                      }
                    }
                    if (frame.type() == Type.HELLO) {
                      hellos++;
                      receive(c, Type.HELLO_ACK, frame.requestId(), "recovered-token", "1");
                    }
                    if (frame.type() == Type.VALIDATE_REQ) validation = frame;
                  });
                }
                ticks++;
                if (ticks == 5) {
                  var data =
                      new CircuitLibrary(
                          List.of(
                              new CircuitSummary(
                                  circuit.circuitId(),
                                  "再現回路",
                                  0,
                                  0,
                                  0,
                                  false,
                                  circuit.updatedAt())),
                          "");
                  receive(
                      c,
                      Type.CIRCUIT_LIBRARY,
                      UUID.randomUUID(),
                      "new-window-token",
                      MonaSpellForgeClient.json(data));
                  check(c.screen == library, "reopen retains parent screen");
                }
                if (ticks == 10) {
                  click(c, "再現回路");
                  click(c, "選んだ魔術を編集");
                  check(c.screen instanceof SpellForgeScreen, "editor opens from retained library");
                  editor = (SpellForgeScreen) c.screen;
                  expandControls();
                  rename("未保存の編集を保持");
                  check(editor.hasUnsavedEdits(), "draft is dirty before failure");
                }
                if (ticks == 20) {
                  click(c, "保存");
                  check(hellos == 1 && saves == 1, "session recovery never replays a write");
                  check(
                      c.screen == editor && editor.hasUnsavedEdits(),
                      "recovery keeps editor and unsaved draft");
                }
                if (ticks == 25) shot(c, "session-recovery-keeps-draft.png");
                if (ticks == 30) {
                  click(c, "保存");
                  check(saves == 2, "explicit retry saves draft");
                  check(
                      circuit.name().equals("未保存の編集を保持"),
                      "saved request contains original edited name");
                }
                if (ticks == 40) {
                  click(c, "検証");
                  rename("検証中の追加編集");
                  receive(c, Type.VALIDATE_RESULT, validation.requestId(), "recovered-token", "[]");
                  check(
                      status().contains("もう一度検証"),
                      "old validation cannot mark changed graph valid");
                }
                if (ticks == 50) {
                  click(c, "検証");
                  receive(c, Type.VALIDATE_RESULT, validation.requestId(), "recovered-token", "[]");
                  check(
                      status().contains("有効") && status().contains("保存"),
                      "current validation explains save requirement");
                }
                if (ticks == 55) shot(c, "session-recovery-current-validation.png");
                if (ticks == 70) {
                  org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                      .info("SESSION_PREVIEW_COMPLETE");
                  c.stop();
                }
              }
            }
            ::accept);
  }
}
