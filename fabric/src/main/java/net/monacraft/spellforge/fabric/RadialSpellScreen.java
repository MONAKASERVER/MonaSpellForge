package net.monacraft.spellforge.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

/** Hold the configured key, point at a spell, and release to select it. */
final class RadialSpellScreen extends Screen {
  private static final int SIZE = 384;
  private final Screen parent;
  private final String token;
  private final Map<Integer, Identifier> textures = new HashMap<>();
  private final String prefix = "ring/" + UUID.randomUUID();
  private String instanceId = "", equipmentName = "魔術装備";
  private List<Entry> entries = List.of();
  private int selected = -1, page;
  private boolean ready, sent, previewHold;
  private final boolean clickToSelect = VivecraftCompat.active();

  RadialSpellScreen(Screen parent, String token) {
    super(Component.literal("魔術選択"));
    this.parent = parent;
    this.token = token;
  }

  @Override
  public boolean isPauseScreen() {
    return false;
  }

  @Override
  public boolean isInGameUi() {
    return true;
  }

  @Override
  public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {}

  @Override
  public void tick() {
    if (!previewHold && !clickToSelect && !MonaSpellForgeClient.radialKeyDown()) commit();
  }

  void previewHold() {
    previewHold =
        ClientPlatform.get().development() && Boolean.getBoolean("monaspellforge.preview");
  }

  private void commit() {
    if (ready && selected >= 0 && !sent) {
      sent = true;
      JsonObject request = new JsonObject();
      request.addProperty("instanceId", instanceId);
      request.addProperty("circuitId", entries.get(selected).id());
      MonaSpellForgeClient.send(
          new SpellForgeProtocol.Frame(
              SpellForgeProtocol.Type.EQUIPMENT_RING_SELECT,
              UUID.randomUUID(),
              token,
              null,
              0,
              request.toString()));
    }
    onClose();
  }

  @Override
  public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
    int number = event.key() - org.lwjgl.glfw.GLFW.GLFW_KEY_1;
    if (number >= 0 && number < 4) {
      page = number;
      selected = pageCount() > 0 ? page * 8 : -1;
      return true;
    }
    if (MovementWhileEditing.consumes(event)) return true;
    if (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER) {
      commit();
      return true;
    }
    return super.keyPressed(event);
  }

  @Override
  public boolean mouseClicked(
      net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
    if (event.button() == 0 && ready) {
      int index = hovered(event.x(), event.y(), RadialMenuGeometry.radius(width, height));
      if (index >= 0) {
        selected = index;
        commit();
      }
      return true;
    }
    return super.mouseClicked(event, doubleClick);
  }

  void accept(SpellForgeProtocol.Frame frame) {
    if (frame.type() != SpellForgeProtocol.Type.EQUIPMENT_RING_DATA) return;
    try {
      JsonObject data = JsonParser.parseString(frame.payload()).getAsJsonObject();
      instanceId = data.get("instanceId").getAsString();
      equipmentName = data.get("equipmentName").getAsString();
      List<Entry> parsed = new ArrayList<>();
      for (var element : data.getAsJsonArray("spells")) {
        var spell = element.getAsJsonObject();
        parsed.add(
            new Entry(spell.get("circuitId").getAsString(), spell.get("name").getAsString()));
      }
      releaseTextures();
      entries = List.copyOf(parsed.stream().limit(32).toList());
      selected =
          Math.floorMod(
              data.has("selectedIndex") ? data.get("selectedIndex").getAsInt() : 0,
              Math.max(1, entries.size()));
      page = selected / 8;
      ready = !entries.isEmpty();
    } catch (RuntimeException ignored) {
      ready = false;
    }
  }

  private int pageCount() {
    return net.monacraft.spellforge.model.SpellPages.size(page, entries.size());
  }

  private int hovered(double mx, double my, int radius) {
    int local = RadialMenuGeometry.index(mx, my, width / 2, height / 2, radius, pageCount());
    return net.monacraft.spellforge.model.SpellPages.global(page, local, entries.size());
  }

  private Identifier texture() {
    return textures.computeIfAbsent(
        page * 16 + Math.floorMod(selected, 8),
        key -> {
          NativeImage image = new NativeImage(SIZE, SIZE, false);
          int[] pixels = RingRasterizer.render(SIZE, pageCount(), selected % 8);
          for (int y = 0; y < SIZE; y++)
            for (int x = 0; x < SIZE; x++) image.setPixel(x, y, pixels[y * SIZE + x]);
          Identifier id = Identifier.fromNamespaceAndPath("monaspellforge", prefix + "/" + key);
          minecraft
              .getTextureManager()
              .register(id, new DynamicTexture(() -> "MonaSpellForge spell ring", image));
          return id;
        });
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    int cx = width / 2, cy = height / 2, radius = RadialMenuGeometry.radius(width, height);
    if (ready && pageCount() > 0) {
      int hovered = hovered(mx, my, radius);
      if (hovered >= 0) selected = hovered;
      g.blit(
          RenderPipelines.GUI_TEXTURED,
          texture(),
          cx - radius,
          cy - radius,
          0,
          0,
          radius * 2,
          radius * 2,
          SIZE,
          SIZE,
          SIZE,
          SIZE);
      g.nextStratum();
      for (int local = 0; local < pageCount(); local++) {
        int i = page * 8 + local;
        double angle = RadialMenuGeometry.angle(local, pageCount());
        int tx = cx + (int) (Math.cos(angle) * radius * .81),
            ty = cy + (int) (Math.sin(angle) * radius * .81);
        rune(g, tx, ty - 5, i, i == selected);
      }
      g.nextStratum();
      center(g, "魔術を選択", cx, cy - 24, 0xFF91AAA3);
      center(
          g,
          ForgeTheme.fit(font, entries.get(selected).name(), (int) (radius * .9)),
          cx,
          cy - 4,
          0xFFF2D990);
      center(g, ForgeTheme.fit(font, equipmentName, (int) (radius * .85)), cx, cy + 15, 0xFFC0CFCC);
      for (int local = 0; local < pageCount(); local++) {
        int i = page * 8 + local;
        double angle = RadialMenuGeometry.angle(local, pageCount());
        int tx = cx + (int) (Math.cos(angle) * radius * .81),
            ty = cy + (int) (Math.sin(angle) * radius * .81);
        center(
            g,
            ForgeTheme.fit(
                font,
                entries.get(i).name(),
                Math.max(35, (int) (radius * Math.min(1, 4.0 / pageCount())))),
            tx,
            ty + 7,
            i == selected ? 0xFFFFE8A6 : 0xFFDEE8E5);
      }
    } else
      center(
          g,
          ForgeTheme.fit(
              font, entries.isEmpty() ? "魔術一覧から有効にした魔術を登録してください" : "このページに魔術はありません", width - 24),
          cx,
          cy,
          0xFFFFFFFF);
    g.nextStratum();
    center(
        g,
        "ページ " + (page + 1) + " / 4  ·  R + 1〜4で切替",
        cx,
        Math.max(10, cy - radius - 15),
        0xFFE2D29A);
    g.nextStratum();
    center(
        g,
        ForgeTheme.fit(
            font, clickToSelect ? "トリガーで選択 / 戻るで取消" : "WASDで移動 / 選択キーを離して確定 / Escで取消", width - 16),
        cx,
        Math.min(height - 15, cy + radius + 14),
        0xFFD4DFDC);
  }

  private void rune(GuiGraphicsExtractor g, int x, int y, int index, boolean active) {
    int color = active ? 0xFFFFD98A : 0xFFABC5BD;
    g.pose().pushMatrix();
    g.pose().translate(x, y);
    g.pose().rotate((float) Math.PI / 4);
    g.fill(-6, -6, 6, 6, color);
    g.fill(-5, -5, 5, 5, 0xFF1B2C30);
    g.pose().popMatrix();
    g.fill(x - 1, y - 4, x + 1, y + 4, color);
    g.fill(x - 4, y - 1, x + 4, y + 1, color);
    if (index % 2 == 1) {
      g.fill(x - 2, y - 2, x + 2, y + 2, color);
    }
  }

  private void center(GuiGraphicsExtractor g, String text, int x, int y, int color) {
    g.pose().pushMatrix();
    g.pose().translate(x - font.width(text) / 2f, y);
    g.text(font, Component.literal(text), 0, 0, color, false);
    g.pose().popMatrix();
  }

  private void releaseTextures() {
    if (minecraft != null)
      for (Identifier id : textures.values()) minecraft.getTextureManager().release(id);
    textures.clear();
  }

  @Override
  public void removed() {
    releaseTextures();
    super.removed();
  }

  @Override
  public void onClose() {
    if (minecraft != null) minecraft.setScreen(parent);
  }

  private record Entry(String id, String name) {}
}
