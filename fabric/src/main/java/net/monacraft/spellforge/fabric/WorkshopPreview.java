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
                  final String projectId = "17372c80-1181-4052-a552-000000000045";
                  JsonObject lastQuery = new JsonObject();
                  boolean archived;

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
                    d.addProperty("management", true);
                    d.addProperty("marketRetired", true);
                    d.addProperty("templateHasNext", false);
                    for (String key :
                        List.of(
                            "recipes", "circuits", "templates", "listings", "orders", "purchases"))
                      d.add(key, new JsonArray());
                    for (var r : net.monacraft.spellforge.catalog.StarterCircuitTemplates.ALL) {
                      JsonObject j = new JsonObject();
                      j.addProperty("id", r.id());
                      j.addProperty("name", r.name());
                      j.addProperty("description", r.description());
                      j.addProperty("needs", String.join(" / ", r.fragments()));
                      d.getAsJsonArray("recipes").add(j);
                    }
                    for (String key : List.of("circuits", "templates", "purchases")) {
                      JsonObject j = new JsonObject();
                      j.addProperty(
                          "id", key.equals("templates") ? projectId : UUID.randomUUID().toString());
                      j.addProperty("revision", key.equals("templates") ? 2 : 1);
                      j.addProperty("stored", 1);
                      j.addProperty("owned", 2);
                      j.addProperty("listingId", "");
                      j.addProperty("listingPrice", "");
                      j.addProperty("listingStock", -1);
                      j.addProperty("stock", -1);
                      j.addProperty("source", UUID.randomUUID().toString());
                      j.addProperty("sourceRevision", 51);
                      j.addProperty("updated", 1798380000000L);
                      j.addProperty("name", "神鳴追尾弾");
                      j.addProperty("description", "前方へ追尾する雷弾。命中時に雷の追加効果。");
                      j.addProperty("author", "魔術研究家");
                      j.addProperty("nodes", 12);
                      j.addProperty("mana", 500);
                      j.addProperty("compressedMana", 325);
                      j.addProperty("error", "");
                      j.addProperty("sellable", false);
                      j.addProperty("price", "1000.00");
                      j.addProperty("cents", 100000);
                      j.addProperty("mine", false);
                      j.addProperty("ready", true);
                      j.addProperty("state", "完了・欠片保管庫へ配送済み");
                      j.addProperty("location", "欠片保管庫（未配置）");
                      d.getAsJsonArray(key).add(j);
                    }
                    if (lastQuery.has("project")
                        && !lastQuery.get("project").getAsString().isBlank()) {
                      var old = d.getAsJsonArray("templates").get(0).getAsJsonObject().deepCopy();
                      old.addProperty("revision", 1);
                      old.addProperty("description", "初版。既存の購入者はこの内容を維持。");
                      d.getAsJsonArray("templates").add(old);
                    }
                    if (lastQuery.has("action")
                        && lastQuery.get("action").getAsString().equals("revise"))
                      d.addProperty("message", "保存しました: 神鳴追尾弾 v3（旧版は維持）");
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
                        lastQuery = JsonParser.parseString(f.payload()).getAsJsonObject();
                        if (lastQuery.has("action")
                            && lastQuery.get("action").getAsString().equals("revise")) {
                          check(
                              lastQuery.get("target").getAsString().equals(projectId),
                              "revision retains project UUID");
                          check(
                              lastQuery.get("headRevision").getAsInt() == 2,
                              "revision uses expected latest version");
                        }
                        screen.accept(
                            new Frame(
                                Type.WORKSHOP_DATA,
                                f.requestId(),
                                "preview",
                                null,
                                0,
                                fixture().toString()));
                      }
                      if (ticks == 15) click(c, "欠片管理");
                      if (ticks == 20) click(c, "神鳴追尾弾");
                      if (ticks == 25) shot(c, "alpha54-manager.png");
                      if (ticks == 30) click(c, "版履歴");
                      if (ticks == 35) {
                        check(
                            lastQuery.get("project").getAsString().equals(projectId),
                            "history requests selected project");
                        check(
                            screen.children().stream()
                                    .filter(Button.class::isInstance)
                                    .map(Button.class::cast)
                                    .filter(b -> b.getMessage().getString().contains("神鳴追尾弾 v"))
                                    .count()
                                == 2,
                            "history has separately selectable versions");
                        click(c, "神鳴追尾弾 v1");
                      }
                      if (ticks == 40) shot(c, "alpha54-history.png");
                      if (ticks == 45) click(c, "新版を作成");
                      if (ticks == 50) click(c, "神鳴追尾弾");
                      if (ticks == 55) shot(c, "alpha54-revise.png");
                      if (ticks == 60) {
                        click(c, "新版を保存");
                        check(c.screen instanceof ConfirmScreen, "revision needs confirmation");
                      }
                      if (ticks == 65) click(c, "Yes");
                      if (ticks == 70) {
                        check(mutations == 1, "one confirmed revision sends one mutation");
                        click(c, "神鳴追尾弾");
                      }
                      if (ticks == 75) {
                        screen.resize(426, 240);
                        var widgets =
                            screen.children().stream()
                                .filter(AbstractWidget.class::isInstance)
                                .map(AbstractWidget.class::cast)
                                .toList();
                        check(
                            widgets.stream()
                                .allMatch(b ->
                                    b.getY() >= 0
                                        && b.getY() + b.getHeight() <= 240
                                        && b.getX() >= 0
                                        && b.getX() + b.getWidth() <= 426),
                            "compact manager widgets fit");
                        for (int i = 0; i < widgets.size(); i++)
                          for (int j = i + 1; j < widgets.size(); j++) {
                            var a = widgets.get(i);
                            var b2 = widgets.get(j);
                            check(
                                !(a.getX() < b2.getX() + b2.getWidth()
                                    && a.getX() + a.getWidth() > b2.getX()
                                    && a.getY() < b2.getY() + b2.getHeight()
                                    && a.getY() + a.getHeight() > b2.getY()),
                                "compact manager widgets do not overlap");
                          }
                      }
                      if (ticks == 80) shot(c, "alpha54-manager-compact.png");
                      if (ticks == 85) click(c, "非表示");
                      if (ticks == 90) {
                        check(c.screen instanceof ConfirmScreen, "archive requires confirmation");
                        click(c, "No");
                        check(mutations == 1, "cancelled archive sends no mutation");
                      }
                      if (ticks == 95) {
                        click(c, "非表示一覧");
                      }
                      if (ticks == 100) {
                        check(
                            lastQuery.get("hidden").getAsBoolean(),
                            "hidden entries can be requested and restored");
                      }
                      if (ticks == 105) click(c, "購入済み欠片");
                      if (ticks == 110) click(c, "神鳴追尾弾");
                      if (ticks == 115) shot(c, "alpha54-purchased.png");
                      if (ticks == 120) {
                        click(c, "配置 / 編集");
                        check(
                            mutations == 2,
                            "opening purchased fragment sends exactly one placement request");
                      }
                      if (ticks == 125)
                        check(
                            lastQuery.get("action").getAsString().equals("openPurchase"),
                            "placement never sends another payment request");
                      if (ticks == 135) click(c, "旧取引・売上");
                      if (ticks == 140) {
                        shot(c, "alpha54-legacy-proceeds.png");
                        click(c, "売上 1400.00 MONAを受取");
                        check(
                            c.screen instanceof ConfirmScreen,
                            "legacy payout requires confirmation");
                      }
                      if (ticks == 145) click(c, "Yes");
                      if (ticks == 150) {
                        check(
                            lastQuery.get("action").getAsString().equals("withdraw"),
                            "legacy proceeds remain claimable");
                        check(
                            mutations == 3, "revision placement and payout are the only mutations");
                        click(c, "欠片管理");
                      }
                      if (ticks == 155) {
                        check(
                            screen.children().stream().filter(EditBox.class::isInstance).count()
                                == 1,
                            "manager has only search input and no price or stock editor");
                        check(
                            screen.children().stream()
                                .filter(Button.class::isInstance)
                                .map(Button.class::cast)
                                .noneMatch(b ->
                                    Set.of("販売ショップ", "出品", "出品取消", "購入 / 取消")
                                        .contains(b.getMessage().getString())),
                            "retired commerce has no buttons");
                        shot(c, "alpha54-manager-no-shop.png");
                      }
                      if (ticks == 160) {
                        screen = new ForgeWorkshopScreen(null, "preview", 3);
                        c.setScreen(screen);
                      }
                      if (ticks == 170) {
                        check(
                            lastQuery.get("view").getAsInt() == 2,
                            "legacy shop entry redirects to fragment management");
                        check(mutations == 3, "legacy shop entry never sends a sale or payment");
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("WORKSHOP_UI_COMPLETE alpha54");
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
