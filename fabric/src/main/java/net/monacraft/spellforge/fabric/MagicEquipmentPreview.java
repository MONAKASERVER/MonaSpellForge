package net.monacraft.spellforge.fabric;

import com.google.gson.*;
import java.io.File;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.monacraft.spellforge.equipment.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

/** Development-only fixture data: visual verification, not evidence of a live server action. */
final class MagicEquipmentPreview {
  static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<Minecraft>() {
              int ticks;
              MagicEquipmentScreen screen;
              int oldScale;

              public void accept(Minecraft client) {
                if (ticks == 0) {
                  if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                    return;
                  oldScale = client.options.guiScale().get();
                  client.options.guiScale().set(2);
                  client.resizeGui();
                  MonaSpellForgeClient.previewTransport(frame -> {
                    if (frame.type() == SpellForgeProtocol.Type.MAGIC_EQUIP_REQ)
                      client.execute(() ->
                          screen.accept(
                              new SpellForgeProtocol.Frame(
                                  SpellForgeProtocol.Type.MAGIC_EQUIP_DATA,
                                  frame.requestId(),
                                  "preview",
                                  null,
                                  0,
                                  fixture().toString())));
                  });
                  screen = new MagicEquipmentScreen(null, "preview");
                  client.setScreen(screen);
                }
                ticks++;
                if (ticks == 20) shot(client, "equipment-overview-scale2.png");
                if (ticks == 30) screen.previewView("DETAIL");
                if (ticks == 45) shot(client, "equipment-detail-scale2.png");
                if (ticks == 55) screen.previewView("STONE");
                if (ticks == 70) shot(client, "equipment-philosopher-scale2.png");
                if (ticks == 80) {
                  client.options.guiScale().set(3);
                  client.resizeGui();
                  screen.previewView("OVERVIEW");
                }
                if (ticks == 100) shot(client, "equipment-overview-scale3.png");
                if (ticks == 110) screen.previewView("DETAIL");
                if (ticks == 125) shot(client, "equipment-detail-scale3.png");
                if (ticks == 130)
                  screen.mouseScrolled(screen.width / 2.0, screen.height / 2.0, 0, -6);
                if (ticks == 145) shot(client, "equipment-detail-scrolled-scale3.png");
                if (ticks == 155) screen.previewView("SETTINGS");
                if (ticks == 170) shot(client, "equipment-settings-scale3.png");
                if (ticks == 180) screen.previewView("STONES");
                if (ticks == 195) shot(client, "equipment-stones-scale3.png");
                if (ticks == 210) {
                  client.options.guiScale().set(oldScale);
                  MonaSpellForgeClient.previewTransport(null);
                  client.stop();
                }
              }

              void shot(Minecraft client, String name) {
                screen.previewCheckBounds();
                new File("workspace-preview/screenshots").mkdirs();
                Screenshot.grab(
                    new File("workspace-preview"),
                    name,
                    client.getMainRenderTarget(),
                    1,
                    result ->
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("Equipment preview: {}", result.getString()));
              }
            }
            ::accept);
  }

  static JsonObject fixture() {
    JsonObject root = new JsonObject();
    root.addProperty("revision", 1);
    root.addProperty("message", "表示確認用の架空データ");
    root.addProperty("reserve", 100);
    root.addProperty("resonance", true);
    root.addProperty("mana", 528);
    root.addProperty("maxMana", 1000);
    root.addProperty("armor", 20);
    root.addProperty("page", 0);
    root.addProperty("pages", 1);
    JsonArray slots = new JsonArray();
    int n = 0;
    for (var slot : EquipmentDefinitions.Slot.values()) {
      JsonObject o = new JsonObject();
      o.addProperty("id", slot.name());
      o.addProperty("label", slot.label);
      o.addProperty("instance", UUID.nameUUIDFromBytes(slot.name().getBytes()).toString());
      o.addProperty("name", n++ % 2 == 0 ? "未装着" : "星巡りの" + slot.label);
      o.addProperty("active", true);
      slots.add(o);
    }
    root.add("slots", slots);
    JsonArray items = new JsonArray();
    for (var gear : EquipmentDefinitions.all()) {
      JsonObject o = new JsonObject();
      o.addProperty("instance", UUID.nameUUIDFromBytes(gear.id().getBytes()).toString());
      o.addProperty("kind", gear.id());
      o.addProperty("name", gear.name());
      items.add(o);
    }
    root.add("items", items);
    JsonObject detail = new JsonObject();
    detail.addProperty(
        "instance", UUID.nameUUIDFromBytes("PHILOSOPHERS_STONE".getBytes()).toString());
    detail.addProperty("kind", "PHILOSOPHERS_STONE");
    detail.addProperty("name", "Perfect Philosopher's Stone");
    detail.addProperty("capacity", 5);
    detail.addProperty("stoneCapacity", 2);
    detail.addProperty("energy", 150);
    detail.addProperty("manaCost", 72);
    detail.addProperty("runtimeCost", 48);
    detail.add("settings", new JsonObject());
    detail.add("issues", new JsonArray());
    JsonArray bound = new JsonArray();
    for (int i = 1; i <= 5; i++) {
      JsonObject o = new JsonObject();
      o.addProperty("id", UUID.randomUUID().toString());
      o.addProperty("name", List.of("星巡りの炎", "凍結剣の追撃", "守護者の障壁", "風と重力の帰還", "精霊の自律支援").get(i - 1));
      bound.add(o);
    }
    detail.add("bound", bound);
    JsonArray sockets = new JsonArray();
    for (int i = 0; i < 2; i++) {
      JsonObject o = new JsonObject();
      o.addProperty("slot", i);
      o.addProperty("name", i == 0 ? "魔力石" : "封印石");
      sockets.add(o);
    }
    detail.add("stoneSlots", sockets);
    root.add("detail", detail);
    for (String key : List.of("circuits", "stones", "sets", "history", "warnings"))
      root.add(key, new JsonArray());
    return root;
  }
}
