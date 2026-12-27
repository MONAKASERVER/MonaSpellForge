package net.monacraft.spellforge.fabric;

import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.FragmentDefinition;

/** In-game full-text reader. Text is wrapped and paged instead of shortened with ellipses. */
final class FragmentDetailsScreen extends Screen {
  private final Screen parent;
  private final FragmentDefinition definition;
  private final int level;
  private final net.monacraft.spellforge.model.CustomFragmentInfo custom;
  private List<String> lines = List.of();
  private int offset, rows;

  FragmentDetailsScreen(Screen parent, FragmentDefinition definition, int level) {
    this(parent,definition,level,null);
  }
  FragmentDetailsScreen(Screen parent,FragmentDefinition definition,int level,net.monacraft.spellforge.model.CustomFragmentInfo custom){
    super(Component.literal("魔術欠片の詳細"));
    this.parent = parent;
    this.definition = definition;
    this.level = level;this.custom=custom;
  }

  @Override
  protected void init() {
    int w = Math.max(120, Math.min(620, width - 24)), x = (width - w) / 2;
    rows = Math.max(1, (height - 92) / 12);
    var text = new ArrayList<String>();
    text.add(FragmentPresentation.get(definition.id()).plainName());
    text.add("ID: " + definition.id() + " / 所持Lv." + level);
    text.addAll(definition.id().equals("CUSTOM_FRAGMENT")?(custom==null?net.monacraft.spellforge.model.CustomFragmentInfo.unavailable():custom.lines()):FragmentDetails.lines(definition, level, true));
    var wrapped = new ArrayList<String>();
    for (String line : text) {
      var current = new StringBuilder();
      for (int cp : line.codePoints().toArray()) {
        String next = current.toString() + new String(Character.toChars(cp));
        if (font.width(next) > w - 24 && !current.isEmpty()) {
          wrapped.add(current.toString());
          current.setLength(0);
        }
        current.appendCodePoint(cp);
      }
      wrapped.add(current.toString());
    }
    lines = List.copyOf(wrapped);
    offset = Math.clamp(offset, 0, Math.max(0, lines.size() - rows));
    int bw = Math.max(22, (w - 32) / 3);
    addRenderableWidget(
        Button.builder(
                Component.literal("前"),
                b -> {
                  offset = Math.max(0, offset - rows);
                })
            .bounds(x + 8, height - 34, bw, 22)
            .build());
    addRenderableWidget(
        Button.builder(
                Component.literal("次"),
                b -> {
                  offset = Math.min(Math.max(0, lines.size() - rows), offset + rows);
                })
            .bounds(x + 16 + bw, height - 34, bw, 22)
            .build());
    addRenderableWidget(
        Button.builder(Component.literal("戻る"), b -> onClose())
            .bounds(x + 24 + bw * 2, height - 34, bw, 22)
            .build());
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    int w = Math.max(120, Math.min(620, width - 24)), x = (width - w) / 2;
    ForgeTheme.panel(g, x, 12, w, height - 20);
    g.text(
        font,
        "魔術欠片の詳細  "
            + (offset + 1)
            + "～"
            + Math.min(lines.size(), offset + rows)
            + " / "
            + lines.size(),
        x + 12,
        22,
        0xFFE0F5FA,
        false);
    for (int i = 0; i < rows && offset + i < lines.size(); i++)
      g.text(font, lines.get(offset + i), x + 12, 42 + i * 12, 0xFFD4E3E9, false);
    super.extractRenderState(g, mx, my, delta);
  }

  @Override
  public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
    offset = Math.clamp(offset + (vertical > 0 ? -3 : 3), 0, Math.max(0, lines.size() - rows));
    return true;
  }

  @Override
  public void onClose() {
    minecraft.setScreen(parent);
  }
}
