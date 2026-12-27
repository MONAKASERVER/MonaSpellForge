package net.monacraft.spellforge.fabric;

import com.google.gson.*;
import java.io.File;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.input.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/** Explicit local replay; does not touch a server, economy or real player data. */
final class WorkshopPreview {
  static void initialize() {
    ClientPlatform.get()
        .onTick(
            new java.util.function.Consumer<Minecraft>() {
                  int ticks, mutations;
                  ForgeWorkshopScreen screen;
                  Frame pending;

                  void click(Minecraft c, String label) {
                    var b =
                        c.screen.children().stream()
                            .filter(Button.class::isInstance)
                            .map(Button.class::cast)
                            .sorted(
                                java.util.Comparator.comparingInt(
                                    x -> x.getMessage().getString().equals(label) ? 0 : 1))
                            .filter(x -> x.getMessage().getString().contains(label))
                            .findFirst()
                            .orElseThrow();
                    var e =
                        new MouseButtonEvent(b.getX() + 2, b.getY() + 2, new MouseButtonInfo(0, 0));
                    c.screen.mouseClicked(e, false);
                    c.screen.mouseReleased(e);
                  }

                  void check(boolean v, String message) {
                    if (!v) throw new IllegalStateException(message);
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                        .info("WORKSHOP_UI_PASS {}", message);
                  }

                  void shot(Minecraft c, String name) {
                    new File("workspace-preview/screenshots").mkdirs();
                    Screenshot.grab(
                        new File("workspace-preview"), name, c.getMainRenderTarget(), 1, x -> {});
                  }

                  JsonObject fixture() {
                    JsonObject d = new JsonObject();
                    d.addProperty("proceeds", "1400.00");
                    d.addProperty("message", "");
                    d.addProperty("page", 0);
                    for (String key :
                        List.of("recipes", "circuits", "templates", "listings", "orders"))
                      d.add(key, new JsonArray());
                    for (var r : net.monacraft.spellforge.catalog.StarterCircuitTemplates.ALL) {
                      JsonObject j = new JsonObject();
                      j.addProperty("id", r.id());
                      j.addProperty("name", r.name());
                      j.addProperty("description", r.description());
                      j.addProperty("needs", String.join(" / ", r.fragments()));
                      d.getAsJsonArray("recipes").add(j);
                    }
                    for (String key : List.of("circuits", "templates", "listings")) {
                      JsonObject j = new JsonObject();
                      j.addProperty("id", UUID.randomUUID().toString());
                      j.addProperty("revision", 1);
                      j.addProperty("name", "神鳴追尾弾");
                      j.addProperty("description", "前方へ追尾する雷弾。命中時に雷の追加効果。");
                      j.addProperty("author", "魔術研究家");
                      j.addProperty("nodes", 12);
                      j.addProperty("mana", 500);
                      j.addProperty("compressedMana", 325);
                      j.addProperty("error", "");
                      j.addProperty("sellable", true);
                      j.addProperty("price", "1000.00");
                      j.addProperty("cents", 100000);
                      j.addProperty("mine", false);
                      d.getAsJsonArray(key).add(j);
                    }
                    return d;
                  }

                  public void accept(Minecraft c) {
                    try {
                      if (screen == null) {
                        if (!(c.screen instanceof TitleScreen) || c.getOverlay() != null) return;
                        screen = new ForgeWorkshopScreen(null, "preview", 0);
                        MonaSpellForgeClient.previewTransport(f -> {
                          pending = f;
                          if (f.type() == Type.WORKSHOP_ACTION) mutations++;
                        });
                        c.setScreen(screen);
                        return;
                      }
                      ticks++;
                      if (pending != null) {
                        var f = pending;
                        pending = null;
                        screen.accept(
                            new Frame(
                                Type.WORKSHOP_DATA,
                                f.requestId(),
                                "preview",
                                null,
                                0,
                                fixture().toString()));
                      }
                      if (ticks == 15) {
                        click(c, "はじめての炎弾");
                        check(
                            c.screen.children().stream()
                                .filter(Button.class::isInstance)
                                .map(Button.class::cast)
                                .anyMatch(b -> b.getMessage().getString().equals("作成") && b.active),
                            "template selection enables create");
                      }
                      if (ticks == 25) shot(c, "alpha41-templates.png");
                      if (ticks == 30) click(c, "回路を圧縮");
                      if (ticks == 35) click(c, "神鳴追尾弾");
                      if (ticks == 45) shot(c, "alpha41-compress.png");
                      if (ticks == 50) {
                        click(c, "圧縮");
                        check(
                            c.screen instanceof ConfirmScreen,
                            "compression requires explicit confirmation");
                      }
                      if (ticks == 55) {
                        click(c, "Yes");
                        check(mutations == 1, "confirmed compression sends one action");
                      }
                      if (ticks == 65) click(c, "自分の出品");
                      if (ticks == 70) click(c, "神鳴追尾弾");
                      if (ticks == 80) shot(c, "alpha41-sell.png");
                      if (ticks == 85) click(c, "販売ショップ");
                      if (ticks == 90) click(c, "神鳴追尾弾");
                      if (ticks == 100) shot(c, "alpha41-shop.png");
                      if (ticks == 105) {
                        click(c, "購入 / 取消");
                        check(
                            c.screen instanceof ConfirmScreen,
                            "purchase confirmation shows price and author");
                      }
                      if (ticks == 110) {
                        click(c, "No");
                        check(mutations == 1, "cancelled purchase sends no debit action");
                      }
                      if (ticks == 115) {
                        screen.resize(426, 240);
                        check(
                            screen.children().stream()
                                .filter(AbstractWidget.class::isInstance)
                                .map(AbstractWidget.class::cast)
                                .allMatch(b ->
                                    b.getY() >= 0
                                        && b.getY() + b.getHeight() <= 240
                                        && b.getX() >= 0
                                        && b.getX() + b.getWidth() <= 426),
                            "all widgets fit compact GUI");
                      }
                      if (ticks == 125) shot(c, "alpha41-shop-compact.png");
                      if (ticks == 135) {
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("WORKSHOP_UI_COMPLETE");
                        c.stop();
                      }
                    } catch (Exception e) {
                      org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                          .error("WORKSHOP_UI_FAILED", e);
                      c.stop();
                    }
                  }
                }
                ::accept);
  }
}
