package net.monacraft.spellforge.fabric;

import com.google.gson.*;
import java.io.File;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.input.KeyEvent;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

final class NormalRingPreview {
  static void initialize() {
    ClientPlatform.get()
        .onTick(
            new java.util.function.Consumer<Minecraft>() {
                  RadialSpellScreen screen;
                  int ticks;
                  final List<String> ids = new ArrayList<>();
                  Frame selected;

                  Object field(String name) throws Exception {
                    var f = RadialSpellScreen.class.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(screen);
                  }

                  void check(boolean ok, String text) {
                    if (!ok) throw new IllegalStateException(text);
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                        .info("NORMAL_RING_PASS {}", text);
                  }

                  void shot(Minecraft c, String name) {
                    new File("workspace-preview/screenshots").mkdirs();
                    Screenshot.grab(
                        new File("workspace-preview"), name, c.getMainRenderTarget(), 1, x -> {});
                  }

                  public void accept(Minecraft c) {
                    try {
                      if (screen == null) {
                        if (!(c.screen instanceof TitleScreen) || c.getOverlay() != null) return;
                        screen = new RadialSpellScreen(null, "preview");
                        c.setScreen(screen);
                        screen.previewHold();
                        MonaSpellForgeClient.previewTransport(f -> selected = f);
                        JsonObject data = new JsonObject();
                        data.addProperty("instanceId", "");
                        data.addProperty("equipmentName", "有効な魔術 32/32");
                        data.addProperty("selectedIndex", 0);
                        var spells = new JsonArray();
                        for (int i = 0; i < 32; i++) {
                          var x = new JsonObject();
                          String id = UUID.randomUUID().toString();
                          ids.add(id);
                          x.addProperty("circuitId", id);
                          x.addProperty("name", String.format("術式%02d・炎の追尾弾", i + 1));
                          spells.add(x);
                        }
                        data.add("spells", spells);
                        screen.accept(
                            new Frame(
                                Type.EQUIPMENT_RING_DATA,
                                UUID.randomUUID(),
                                "preview",
                                null,
                                0,
                                data.toString()));
                        return;
                      }
                      ticks++;
                      if (ticks == 10) shot(c, "alpha48-ring-page1.png");
                      if (ticks == 15) {
                        screen.keyPressed(new KeyEvent(50, 0, 0));
                        check((int) field("page") == 1, "key2 selects second page");
                      }
                      if (ticks == 20) shot(c, "alpha48-ring-page2.png");
                      if (ticks == 25) {
                        screen.keyPressed(new KeyEvent(52, 0, 0));
                        check((int) field("page") == 3, "key4 selects fourth page");
                      }
                      if (ticks == 30) shot(c, "alpha48-ring-page4.png");
                      if (ticks == 35) {
                        screen.keyPressed(new KeyEvent(257, 0, 0));
                        check(
                            selected != null && selected.type() == Type.EQUIPMENT_RING_SELECT,
                            "commit sends selection rather than cast");
                        var q = JsonParser.parseString(selected.payload()).getAsJsonObject();
                        check(
                            q.get("instanceId").getAsString().isEmpty(),
                            "normal selection requires no equipment");
                        check(
                            ids.indexOf(q.get("circuitId").getAsString()) >= 24,
                            "fourth-page UUID is not confused with first page");
                      }
                      if (ticks == 40) {
                        var list =
                            java.util.stream.IntStream.range(0, 32)
                                .mapToObj(i ->
                                    new net.monacraft.spellforge.model.SpellModel.CircuitSummary(
                                        UUID.fromString(ids.get(i)),
                                        "通常魔術" + (i + 1),
                                        1,
                                        3,
                                        3,
                                        true,
                                        java.time.Instant.now()))
                                .toList();
                        c.setScreen(
                            new ForgeLibraryScreen(
                                null,
                                new net.monacraft.spellforge.model.SpellModel.CircuitLibrary(
                                    list, ""),
                                "preview"));
                        check(
                            c.screen.children().stream()
                                .filter(
                                    net.minecraft.client.gui.components.Button.class::isInstance)
                                .map(net.minecraft.client.gui.components.Button.class::cast)
                                .noneMatch(b -> b.getMessage().getString().contains("装備")),
                            "library exposes no equipment buttons");
                      }
                      if (ticks == 50) shot(c, "alpha48-normal-library.png");
                      if (ticks == 55) {
                        c.setScreen(
                            new SpellForgeScreen(null, WorkspacePreview.fixture(), "preview"));
                      }
                      if (ticks == 70) shot(c, "alpha48-normal-workbench.png");
                      if (ticks == 80) {
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("NORMAL_RING_COMPLETE");
                        c.stop();
                      }
                    } catch (Exception e) {
                      org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                          .error("NORMAL_RING_FAILED", e);
                      c.stop();
                    }
                  }
                }
                ::accept);
  }
}
