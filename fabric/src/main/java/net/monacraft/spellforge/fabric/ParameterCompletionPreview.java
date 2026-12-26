package net.monacraft.spellforge.fabric;

import static org.lwjgl.glfw.GLFW.*;

import java.io.File;
import java.time.Instant;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

/** Opt-in actual-client input fixture, using local data and no game server. */
final class ParameterCompletionPreview {
  static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<Minecraft>() {
              NodeParametersScreen screen;
              int ticks;
              final UUID spell = UUID.randomUUID();
              Map<String, String> applied;
              Screen parent;

              void check(boolean ok, String name) {
                if (!ok) throw new IllegalStateException("COMPLETION_PREVIEW_FAIL " + name);
                org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                    .info("COMPLETION_PREVIEW_PASS {}", name);
              }

              EditBox field(String key) {
                return screen.children().stream()
                    .filter(EditBox.class::isInstance)
                    .map(EditBox.class::cast)
                    .filter(b -> b.getMessage().getString().equals(key))
                    .findFirst()
                    .orElseThrow();
              }

              void click(double x, double y) {
                var event = new MouseButtonEvent(x, y, new MouseButtonInfo(0, 0));
                screen.mouseClicked(event, false);
                screen.mouseReleased(event);
              }

              void focus(String key, String text) {
                var box = field(key);
                click(box.getX() + 5, box.getY() + 5);
                box.setValue(text);
                box.setCursorPosition(text.length());
                box.setHighlightPos(text.length());
              }

              void key(int key, int mods) {
                screen.keyPressed(new KeyEvent(key, 0, mods));
              }

              void open(Minecraft c, String id) {
                screen =
                    new NodeParametersScreen(
                        parent,
                        new CircuitNode(
                            UUID.randomUUID(), 0, UUID.randomUUID(), id, 1, Map.of(), 0, 0),
                        v -> applied = v);
                c.setScreen(screen);
              }

              void shot(Minecraft c, String name) {
                new File("workspace-preview/screenshots").mkdirs();
                Screenshot.grab(
                    new File("workspace-preview"), name, c.getMainRenderTarget(), 1, result -> {});
              }

              int popup(String getter) {
                try {
                  var m = NodeParametersScreen.class.getDeclaredMethod("popup");
                  m.setAccessible(true);
                  var p = m.invoke(screen);
                  var g = p.getClass().getDeclaredMethod(getter);
                  g.setAccessible(true);
                  return (int) g.invoke(p);
                } catch (Exception e) {
                  throw new IllegalStateException(e);
                }
              }

              public void accept(Minecraft c) {
                if (screen == null) {
                  if (!(c.screen instanceof TitleScreen) || c.getOverlay() != null) return;
                  parent = new Screen(Component.literal("Fixture parent")) {};
                  MonaSpellForgeClient.previewTransport(frame -> {
                    if (frame.type() == SpellForgeProtocol.Type.CIRCUIT_LIBRARY_REQ) {
                      var library =
                          new CircuitLibrary(
                              List.of(
                                  new CircuitSummary(spell, "炎の護衛", 1, 3, 2, false, Instant.now())),
                              "");
                      MonaSpellForgeClient.receive(
                          c,
                          SpellForgeProtocol.encode(
                              new SpellForgeProtocol.Frame(
                                  SpellForgeProtocol.Type.CIRCUIT_LIBRARY,
                                  frame.requestId(),
                                  "preview",
                                  null,
                                  0,
                                  MonaSpellForgeClient.json(library))));
                    }
                  });
                  MonaSpellForgeClient.receive(
                      c,
                      SpellForgeProtocol.encode(
                          new SpellForgeProtocol.Frame(
                              SpellForgeProtocol.Type.HELLO_ACK,
                              UUID.randomUUID(),
                              "preview",
                              null,
                              0,
                              "")));
                  open(c, "SUMMON_BEHAVIOR");
                  return;
                }
                ticks++;
                if (ticks == 10) {
                  focus("command", "f");
                  key(GLFW_KEY_TAB, 0);
                  check(field("command").getValue().equals("follow"), "prefix completion");
                }
                if (ticks == 20) shot(c, "parameter-completion-command.png");
                if (ticks == 30) {
                  focus("command", "");
                  key(GLFW_KEY_TAB, 0);
                  key(GLFW_KEY_TAB, 0);
                  check(field("command").getValue().equals("attack"), "Tab cycles");
                  key(GLFW_KEY_TAB, GLFW_MOD_SHIFT);
                  check(field("command").getValue().equals("follow"), "Shift Tab reverses");
                  key(GLFW_KEY_DOWN, 0);
                  key(GLFW_KEY_ENTER, 0);
                  check(field("command").getValue().equals("attack"), "arrows and Enter");
                  key(GLFW_KEY_TAB, GLFW_MOD_CONTROL);
                  check(field("condition").isFocused(), "Ctrl Tab changes field");
                }
                if (ticks == 40) {
                  focus("command", "");
                  key(GLFW_KEY_TAB, GLFW_MOD_SHIFT);
                  check(field("command").getValue().equals("defend"), "first reverse Tab");
                  key(GLFW_KEY_ESCAPE, 0);
                  check(c.screen == screen, "Esc dismisses only popup");
                }
                if (ticks == 50) {
                  focus("condition", "owner_");
                  key(GLFW_KEY_TAB, 0);
                  check(field("condition").getValue().equals("owner_low_hp"), "condition values");
                }
                if (ticks == 60) {
                  key(GLFW_KEY_ESCAPE, 0);
                  focus("command", "");
                  var box = field("command");
                  var arrow =
                      screen.children().stream()
                          .filter(Button.class::isInstance)
                          .map(Button.class::cast)
                          .filter(
                              b -> b.getMessage().getString().equals("▼") && b.getY() == box.getY())
                          .findFirst()
                          .orElseThrow();
                  click(arrow.getX() + 3, arrow.getY() + 3);
                  click(popup("x") + 8, popup("y") + 18 + 24 + 4);
                  check(
                      field("command").getValue().equals("attack"),
                      "candidate button and mouse selection");
                }
                if (ticks == 75) open(c, "SUMMON_ON_END");
                if (ticks == 80) {
                  check(c.screen == screen, "background library does not change screen");
                  check(
                      screen.children().stream().filter(EditBox.class::isInstance).count() == 1,
                      "end fragment uses one supported field");
                  focus("end_spell_uuid", "炎");
                  key(GLFW_KEY_TAB, 0);
                  check(
                      field("end_spell_uuid").getValue().equals(spell.toString()),
                      "spell name completes actual UUID");
                }
                if (ticks == 90) shot(c, "parameter-completion-uuid.png");
                if (ticks == 100) open(c, "RESTRICTED_ZONE");
                if (ticks == 110) {
                  focus("restricted", "FIRE, PROJ");
                  key(GLFW_KEY_TAB, 0);
                  check(
                      field("restricted").getValue().equals("FIRE,PROJECTILE"),
                      "CSV token replacement and runtime-safe spaces");
                }
                if (ticks == 120) shot(c, "parameter-completion-restricted.png");
                if (ticks == 135) {
                  MonaSpellForgeClient.previewTransport(null);
                  org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                      .info("COMPLETION_PREVIEW_COMPLETE");
                  c.stop();
                }
              }
            }
            ::accept);
  }

  private ParameterCompletionPreview() {}
}
