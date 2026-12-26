package net.monacraft.spellforge.fabric;

import static org.lwjgl.glfw.GLFW.*;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.catalog.ExpansionParameters;
import net.monacraft.spellforge.catalog.ParameterSuggestions;
import net.monacraft.spellforge.model.SpellModel.CircuitNode;

final class NodeParametersScreen extends Screen {
  private final Screen parent;
  private final CircuitNode node;
  private final Consumer<Map<String, String>> apply;
  private final Map<String, String> values;
  private final List<String> keys;
  private int page;

  private int perPage() {
    return Math.max(1, Math.min(5, (height - 90) / 29));
  }

  private int labelWidth() {
    int w = Math.min(420, width - 20);
    return Math.min(104, Math.max(58, (w - 44) / 3));
  }

  private final Map<EditBox, String> fields = new LinkedHashMap<>();
  private EditBox completing;
  private ParameterCompletionCycle completion;
  private boolean inserting, requestedLibrary;
  private String error = "Tabで補完 / Ctrl+Tabで欄移動。適用後に工房で保存";

  NodeParametersScreen(Screen parent, CircuitNode node, Consumer<Map<String, String>> apply) {
    super(Component.literal("欠片の設定"));
    this.parent = parent;
    this.node = node;
    this.apply = apply;
    values = new LinkedHashMap<>(node.parameters());
    keys = ExpansionParameters.keys(node.fragmentId());
  }

  @Override
  protected void init() {
    fields.clear();
    completing = null;
    completion = null;
    page = Math.clamp(page, 0, Math.max(0, (keys.size() - 1) / perPage()));
    int w = Math.min(420, width - 20), x = (width - w) / 2, y = top();
    for (int row = 0; row < perPage() && page * perPage() + row < keys.size(); row++) {
      String key = keys.get(page * perPage() + row);
      EditBox box =
          new EditBox(
              font,
              x + labelWidth() + 12,
              y + 28 + row * 29,
              w - labelWidth() - 52,
              22,
              Component.literal(key));
      box.setMaxLength(256);
      box.setHint(Component.literal("Tabで補完"));
      box.setValue(values.getOrDefault(key, ""));
      box.setResponder(v -> {
        if (!inserting) completion = null;
        if (v.isBlank()) values.remove(key);
        else values.put(key, v);
      });
      addRenderableWidget(box);
      fields.put(box, key);
      button(
          "▼",
          x + w - 36,
          y + 28 + row * 29,
          24,
          () -> {
            setFocused(box);
            box.setFocused(true);
            begin(box);
          });
    }
    int bw = Math.max(24, (w - 42) / 4);
    button(
                "前",
                x + 12,
                y + toolbar(),
                bw,
                () -> {
                  page--;
                  rebuildWidgets();
                })
            .active =
        page > 0;
    button(
                "次",
                x + 18 + bw,
                y + toolbar(),
                bw,
                () -> {
                  page++;
                  rebuildWidgets();
                })
            .active =
        (page + 1) * perPage() < keys.size();
    button(
        "適用",
        x + 24 + bw * 2,
        y + toolbar(),
        bw,
        () -> {
          var edited =
              new CircuitNode(
                  node.nodeId(),
                  node.slotIndex(),
                  node.fragmentInstanceId(),
                  node.fragmentId(),
                  node.level(),
                  values,
                  node.uiX(),
                  node.uiY());
          String invalid = ExpansionParameters.validate(edited);
          if (invalid != null) {
            error = invalid;
            return;
          }
          apply.accept(Map.copyOf(values));
          onClose();
        });
    button("取消", x + 30 + bw * 3, y + toolbar(), bw, this::onClose);
    if (!requestedLibrary && (keys.contains("spell_uuid") || keys.contains("end_spell_uuid"))) {
      requestedLibrary = true;
      MonaSpellForgeClient.requestCompletionLibrary();
    }
    if (keys.isEmpty()) error = "この欠片に入力設定はありません";
  }

  private Button button(String text, int x, int y, int w, Runnable action) {
    return addRenderableWidget(
        Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 22).build());
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    int w = Math.min(420, width - 20), x = (width - w) / 2, y = top();
    ForgeTheme.panel(g, x, y, w, toolbar() + 50);
    text(g, node.fragmentId() + " / 欠片の設定", x + 12, y + 10, w - 24);
    for (int row = 0; row < perPage() && page * perPage() + row < keys.size(); row++)
      text(
          g, label(keys.get(page * perPage() + row)), x + 12, y + 34 + row * 29, labelWidth() - 10);
    text(g, error, x + 12, y + toolbar() + 34, w - 24);
    super.extractRenderState(g, mx, my, delta);
    renderCompletions(g, mx, my);
  }

  private ParameterSuggestions.References references() {
    Map<String, String> spells = new LinkedHashMap<>(),
        entities = new LinkedHashMap<>(),
        players = new LinkedHashMap<>(),
        coordinates = new LinkedHashMap<>();
    for (var c : MonaSpellForgeClient.completionCircuits())
      spells.put(c.circuitId().toString(), c.name());
    if (minecraft.player != null) {
      String id = minecraft.player.getUUID().toString();
      players.put(id, "自分");
      entities.put(id, "自分");
      coordinates.put("x", coordinate(minecraft.player.getX()));
      coordinates.put("y", coordinate(minecraft.player.getY()));
      coordinates.put("z", coordinate(minecraft.player.getZ()));
    }
    if (minecraft.getConnection() != null)
      for (var info : minecraft.getConnection().getOnlinePlayers()) {
        String id = info.getProfile().id().toString(), name = info.getProfile().name();
        players.put(id, name);
        entities.put(id, name);
      }
    if (minecraft.crosshairPickEntity != null)
      entities.put(
          minecraft.crosshairPickEntity.getUUID().toString(),
          "視線先: " + minecraft.crosshairPickEntity.getName().getString());
    return new ParameterSuggestions.References(spells, entities, players, coordinates);
  }

  private static String coordinate(double value) {
    return java.math.BigDecimal.valueOf(value)
        .setScale(2, java.math.RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString();
  }

  private boolean begin(EditBox field) {
    completing = field;
    String key = fields.get(field);
    var options =
        ParameterSuggestions.matching(
            key,
            field.getValue(),
            field.getCursorPosition(),
            ParameterSuggestions.options(node, key, references()));
    error = ParameterSuggestions.hint(key);
    if (options.isEmpty()) {
      completion = null;
      error += "（候補なし・直接入力可）";
      return false;
    }
    completion =
        new ParameterCompletionCycle(key, field.getValue(), field.getCursorPosition(), options);
    return true;
  }

  private EditBox focusedField() {
    return fields.keySet().stream().filter(EditBox::isFocused).findFirst().orElse(null);
  }

  private void insert(ParameterSuggestions.Replacement value) {
    inserting = true;
    try {
      completing.setValue(value.text());
      completing.setCursorPosition(value.cursor());
      completing.setHighlightPos(value.cursor());
    } finally {
      inserting = false;
    }
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    EditBox focused = focusedField();
    if (event.key() == GLFW_KEY_TAB && event.hasControlDown()) {
      completion = null;
      if (focused != null) {
        var inputs = new ArrayList<>(fields.keySet());
        var next =
            inputs.get(
                Math.floorMod(
                    inputs.indexOf(focused) + (event.hasShiftDown() ? -1 : 1), inputs.size()));
        setFocused(next);
        next.setFocused(true);
        return true;
      }
      return super.keyPressed(event);
    }
    if (focused != null && event.key() == GLFW_KEY_TAB) {
      if (completion == null || completing != focused)
        if (!begin(focused)) return super.keyPressed(event);
      insert(completion.cycle(event.hasShiftDown()));
      return true;
    }
    if (completion != null && completing == focused) {
      if (event.key() == GLFW_KEY_DOWN || event.key() == GLFW_KEY_UP) {
        insert(completion.cycle(event.key() == GLFW_KEY_UP));
        return true;
      }
      if (event.key() == GLFW_KEY_ENTER || event.key() == GLFW_KEY_KP_ENTER) {
        insert(completion.select(Math.max(0, completion.index())));
        completion = null;
        return true;
      }
      if (event.key() == GLFW_KEY_ESCAPE) {
        completion = null;
        return true;
      }
    }
    return super.keyPressed(event);
  }

  private record Popup(int x, int y, int width, int rows, int start) {
    int height() {
      return 18 + rows * 24;
    }

    boolean contains(double px, double py) {
      return px >= x && px < x + width && py >= y && py < y + height();
    }
  }

  private Popup popup() {
    int rows = Math.min(Math.min(5, completion.options().size()), Math.max(1, (height - 36) / 24)),
        h = 18 + rows * 24,
        w = Math.min(390, width - 44),
        x =
            Math.max(
                6, Math.min(completing.getX(), (width + Math.min(420, width - 20)) / 2 - 12 - w));
    int below = completing.getY() + completing.getHeight() + 2,
        y = below + h < height - 4 ? below : completing.getY() - h - 2;
    y = Math.clamp(y, 4, Math.max(4, height - h - 4));
    int start =
        Math.clamp(
            Math.max(0, completion.index() - 2),
            0,
            Math.max(0, completion.options().size() - rows));
    return new Popup(x, y, w, rows, start);
  }

  private void renderCompletions(GuiGraphicsExtractor g, int mx, int my) {
    if (completion == null || completing != focusedField()) return;
    var p = popup();
    g.fill(p.x(), p.y(), p.x() + p.width(), p.y() + p.height(), 0xFF142832);
    ForgeTheme.panel(g, p.x(), p.y(), p.width(), p.height());
    text(g, "Tab/Shift+Tab: 巡回  Enter: 決定  Esc: 閉じる", p.x() + 6, p.y() + 4, p.width() - 12);
    for (int i = 0; i < p.rows(); i++) {
      int index = p.start() + i, y = p.y() + 18 + i * 24;
      var option = completion.options().get(index);
      if (index == completion.index()
          || mx >= p.x() && mx < p.x() + p.width() && my >= y && my < y + 24)
        g.fill(p.x() + 2, y, p.x() + p.width() - 2, y + 24, 0xFF315A6C);
      text(g, option.value(), p.x() + 7, y + 2, p.width() - 14);
      g.text(
          font,
          Component.literal(ForgeTheme.fit(font, option.label(), p.width() - 14)),
          p.x() + 7,
          y + 13,
          ForgeTheme.MUTED,
          false);
    }
  }

  @Override
  public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
    if (completion != null && event.button() == 0) {
      var p = popup();
      if (p.contains(event.x(), event.y())) {
        int row = ((int) event.y() - p.y() - 18) / 24;
        if (event.y() >= p.y() + 18 && row >= 0 && row < p.rows()) {
          insert(completion.select(p.start() + row));
          completion = null;
        }
        return true;
      }
    }
    completion = null;
    return super.mouseClicked(event, doubleClick);
  }

  @Override
  public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
    if (completion != null && popup().contains(x, y) && vertical != 0) {
      insert(completion.cycle(vertical > 0));
      return true;
    }
    return super.mouseScrolled(x, y, horizontal, vertical);
  }

  private void text(GuiGraphicsExtractor g, String text, int x, int y, int w) {
    g.pose().pushMatrix();
    g.pose().translate(x, y);
    g.text(font, Component.literal(ForgeTheme.fit(font, text, w)), 0, 0, ForgeTheme.TEXT, false);
    g.pose().popMatrix();
  }

  private int toolbar() {
    return 38 + Math.min(perPage(), keys.size() - page * perPage()) * 29;
  }

  private int top() {
    return Math.max(3, (height - toolbar() - 50) / 2);
  }

  private String label(String key) {
    return switch (key) {
      case "pole" -> "磁極（N/S）";
      case "mode" -> "転移方式";
      case "threshold" -> "発動する割合";
      case "seconds" -> "秒数";
      case "count" -> "回数";
      case "radius" -> "範囲";
      case "duration" -> "寿命（秒）";
      case "upkeep" -> "維持魔力/秒";
      case "command" -> "召喚指令";
      case "condition" -> "行動条件";
      case "spell_uuid" -> "発動術式UUID";
      case "end_spell_uuid" -> "終了術式UUID";
      case "restricted" -> "抑制ID/分類";
      case "owner" -> "術者UUID";
      case "uuid" -> "対象UUID";
      case "mark" -> "刻印ID";
      default -> key;
    };
  }

  @Override
  public void onClose() {
    minecraft.setScreen(parent);
  }

  @Override
  public boolean isPauseScreen() {
    return false;
  }
}
