package net.monacraft.spellforge.fabric;

import com.google.gson.*;
import java.io.File;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.screens.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.*;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/**
 * Actual editor metadata reception and tooltip/detail rendering, without private circuit transfer.
 */
final class CustomInfoPreview {
  static void initialize() {
    ClientPlatform.get()
        .onTick(
            new java.util.function.Consumer<Minecraft>() {
                  SpellForgeScreen editor;
                  int ticks;
                  UUID instance = UUID.randomUUID();
                  Circuit c;
                  CustomFragmentInfo info =
                      new CustomFragmentInfo(
                          "DPS19200",
                          "保存した回路の威力を維持する検証用欠片",
                          1,
                          25,
                          19200,
                          19200,
                          1,
                          83,
                          383,
                          true,
                          true,
                          "");

                  void check(boolean v, String label) {
                    if (!v) throw new IllegalStateException(label);
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                        .info("CUSTOM_INFO_PASS {}", label);
                  }

                  void receive(Minecraft client, String payload) {
                    MonaSpellForgeClient.receive(
                        client,
                        SpellForgeProtocol.encode(
                            new Frame(
                                Type.EDITOR_DATA,
                                UUID.randomUUID(),
                                "preview",
                                c.circuitId(),
                                0,
                                payload)));
                  }

                  void shot(Minecraft client, String file) {
                    new File("workspace-preview/screenshots").mkdirs();
                    Screenshot.grab(
                        new File("workspace-preview"),
                        file,
                        client.getMainRenderTarget(),
                        1,
                        x -> {});
                  }

                  public void accept(Minecraft client) {
                    try {
                      if (editor == null) {
                        if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                          return;
                        MonaSpellForgeClient.previewTransport(f -> {});
                        var trigger =
                            new CircuitNode(
                                UUID.randomUUID(),
                                0,
                                UUID.randomUUID(),
                                "RIGHT_CLICK",
                                1,
                                Map.of(),
                                1,
                                1);
                        var macro =
                            new CircuitNode(
                                UUID.randomUUID(),
                                1,
                                instance,
                                "CUSTOM_FRAGMENT",
                                1,
                                Map.of(),
                                2,
                                1);
                        c =
                            Circuit.empty(UUID.randomUUID())
                                .withContent(
                                    List.of(trigger, macro),
                                    List.of(
                                        new CircuitEdge(
                                            UUID.randomUUID(),
                                            trigger.nodeId(),
                                            "exec_out",
                                            macro.nodeId(),
                                            "exec_in")));
                        MonaSpellForgeClient.receive(
                            client,
                            SpellForgeProtocol.encode(
                                new Frame(
                                    Type.OPEN_EDITOR,
                                    UUID.randomUUID(),
                                    "preview",
                                    c.circuitId(),
                                    0,
                                    MonaSpellForgeClient.json(c))));
                        editor = (SpellForgeScreen) client.screen;
                        receive(
                            client,
                            MonaSpellForgeClient.json(
                                Map.of(
                                    "operatorMode",
                                    false,
                                    "fragments",
                                    List.of(new OwnedFragment(instance, "CUSTOM_FRAGMENT", 1)))));
                        return;
                      }
                      ticks++;
                      if (ticks == 5) {
                        var filter = SpellForgeScreen.class.getDeclaredMethod("filteredPalette");
                        filter.setAccessible(true);
                        check(
                            ((List<?>) filter.invoke(editor)).size() == 1,
                            "palette initially contains owned macro");
                        receive(
                            client,
                            MonaSpellForgeClient.json(
                                Map.of(
                                    "appendNames",
                                    true,
                                    "customHidden",
                                    Map.of(instance.toString(), true))));
                        check(
                            ((List<?>) filter.invoke(editor)).isEmpty(),
                            "hidden macro is removed only from palette display");
                        var field = SpellForgeScreen.class.getDeclaredField("circuit");
                        field.setAccessible(true);
                        check(
                            ((Circuit) field.get(editor)).nodes().size() == 2,
                            "hiding does not alter embedded circuit nodes");
                        receive(
                            client,
                            MonaSpellForgeClient.json(
                                Map.of(
                                    "appendNames",
                                    true,
                                    "customHidden",
                                    Map.of(instance.toString(), false))));
                        check(
                            ((List<?>) filter.invoke(editor)).size() == 1,
                            "restoring makes owned macro visible again");
                      }
                      if (ticks == 10) {
                        receive(
                            client,
                            MonaSpellForgeClient.json(
                                Map.of(
                                    "appendNames",
                                    true,
                                    "customNames",
                                    Map.of(instance.toString(), info.name()),
                                    "customInfo",
                                    Map.of(instance.toString(), info))));
                        var f = SpellForgeScreen.class.getDeclaredField("customInfo");
                        f.setAccessible(true);
                        check(
                            ((Map<?, ?>) f.get(editor)).get(instance.toString()).equals(info),
                            "instance summary received through normal editor channel");
                        client.setScreen(
                            new Screen(
                                net.minecraft.network.chat.Component.literal(
                                    "Custom tooltip replay")) {
                              @Override
                              public void extractRenderState(
                                  GuiGraphicsExtractor g, int mx, int my, float delta) {
                                editor.extractRenderState(g, mx, my, delta);
                                try {
                                  var m =
                                      SpellForgeScreen.class.getDeclaredMethod(
                                          "drawFragmentTooltip",
                                          GuiGraphicsExtractor.class,
                                          int.class,
                                          int.class,
                                          String.class,
                                          int.class,
                                          UUID.class,
                                          ValidationIssue.class);
                                  m.setAccessible(true);
                                  m.invoke(
                                      editor,
                                      g,
                                      width / 3,
                                      height / 4,
                                      "CUSTOM_FRAGMENT",
                                      1,
                                      instance,
                                      null);
                                } catch (Exception e) {
                                  throw new IllegalStateException(e);
                                }
                              }

                              @Override
                              public boolean isPauseScreen() {
                                return false;
                              }
                            });
                      }
                      if (ticks == 25) shot(client, "alpha44-custom-tooltip.png");
                      if (ticks == 35) {
                        var screen =
                            new FragmentDetailsScreen(
                                editor, FragmentCatalog.defaults().get("CUSTOM_FRAGMENT"), 1, info);
                        client.setScreen(screen);
                        var f = FragmentDetailsScreen.class.getDeclaredField("lines");
                        f.setAccessible(true);
                        String text = String.join("", (List<String>) f.get(screen));
                        check(
                            text.contains("19200") && text.contains("83") && text.contains("383"),
                            "details show source power, sealed mana and full load");
                        check(
                            !text.contains("消費MP 9") && !text.contains("基礎係数 1"),
                            "placeholder catalog values are absent");
                      }
                      if (ticks == 50) shot(client, "alpha44-custom-details.png");
                      if (ticks == 60) {
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("CUSTOM_INFO_COMPLETE");
                        client.stop();
                      }
                    } catch (Throwable e) {
                      org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                          .error("CUSTOM_INFO_FAILED", e);
                      client.stop();
                    }
                  }
                }
                ::accept);
  }
}
