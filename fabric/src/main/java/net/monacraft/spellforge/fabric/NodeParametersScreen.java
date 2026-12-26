package net.monacraft.spellforge.fabric;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.catalog.ExpansionParameters;
import net.monacraft.spellforge.model.SpellModel.CircuitNode;

final class NodeParametersScreen extends Screen {
  private final Screen parent;
  private final CircuitNode node;
  private final Consumer<Map<String, String>> apply;
  private final Map<String, String> values;
  private final List<String> keys;
  private int page;
  private String error = "空欄は既定値。適用後、工房の保存でサーバーへ反映します";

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
    int w = Math.min(420, width - 20), x = (width - w) / 2, y = top();
    for (int row = 0; row < 5 && page * 5 + row < keys.size(); row++) {
      String key = keys.get(page * 5 + row);
      EditBox box =
          new EditBox(font, x + 116, y + 28 + row * 29, w - 128, 22, Component.literal(key));
      box.setMaxLength(128);
      box.setValue(values.getOrDefault(key, ""));
      box.setResponder(v -> {
        if (v.isBlank()) values.remove(key);
        else values.put(key, v);
      });
      addRenderableWidget(box);
    }
    button(
                "前",
                x + 12,
                y + toolbar(),
                45,
                () -> {
                  page--;
                  rebuildWidgets();
                })
            .active =
        page > 0;
    button(
                "次",
                x + 62,
                y + toolbar(),
                45,
                () -> {
                  page++;
                  rebuildWidgets();
                })
            .active =
        (page + 1) * 5 < keys.size();
    button(
        "適用",
        x + w - 144,
        y + toolbar(),
        62,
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
    button("取消", x + w - 76, y + toolbar(), 62, this::onClose);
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
    for (int row = 0; row < 5 && page * 5 + row < keys.size(); row++)
      text(g, label(keys.get(page * 5 + row)), x + 12, y + 34 + row * 29, 100);
    text(g, error, x + 12, y + toolbar() + 34, w - 24);
    super.extractRenderState(g, mx, my, delta);
  }

  private void text(GuiGraphicsExtractor g, String text, int x, int y, int w) {
    g.pose().pushMatrix();
    g.pose().translate(x, y);
    g.text(font, Component.literal(ForgeTheme.fit(font, text, w)), 0, 0, ForgeTheme.TEXT, false);
    g.pose().popMatrix();
  }

  private int toolbar() {
    return 38 + Math.min(5, keys.size() - page * 5) * 29;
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
