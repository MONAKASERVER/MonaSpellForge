package net.monacraft.spellforge.fabric;

import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Full error/status reader. Copy always uses the original, unshortened text. */
final class TextReportScreen extends Screen {
  private final Screen parent;
  private final String text;
  private List<String> lines = List.of();
  private int offset, rows;
  private String hint = "ホイール・前後ボタンで全文を確認できます";

  TextReportScreen(Screen parent, String title, String text) {
    super(Component.literal(title));
    this.parent = parent;
    this.text = Objects.requireNonNullElse(text, "");
  }

  @Override
  protected void init() {
    int w = Math.max(100, Math.min(720, width - 24)), x = (width - w) / 2;
    rows = Math.max(1, (height - 106) / 12);
    lines = ReadableText.wrap(text, w - 24, font::width);
    offset = Math.clamp(offset, 0, Math.max(0, lines.size() - rows));
    String[] labels = {"前", "次", "全文コピー", "戻る"};
    Runnable[] actions = {
      () -> offset = Math.max(0, offset - rows),
      () -> offset = Math.min(Math.max(0, lines.size() - rows), offset + rows),
      () -> {
        minecraft.keyboardHandler.setClipboard(text);
        hint = "全文をコピーしました";
      },
      this::onClose
    };
    int bw = (w - 40) / 4;
    for (int i = 0; i < 4; i++) {
      final int at = i;
      addRenderableWidget(
          Button.builder(Component.literal(labels[i]), b -> actions[at].run())
              .bounds(x + 8 + i * (bw + 8), height - 34, bw, 22)
              .build());
    }
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    int w = Math.max(100, Math.min(720, width - 24)), x = (width - w) / 2;
    g.fill(0, 0, width, height, ForgeTheme.BACKDROP);
    ForgeTheme.panel(g, x, 10, w, height - 18);
    g.text(font, title, x + 12, 20, ForgeTheme.ACCENT, false);
    g.text(
        font,
        (offset + 1) + "～" + Math.min(lines.size(), offset + rows) + " / " + lines.size() + "行",
        x + 12,
        34,
        ForgeTheme.MUTED,
        false);
    for (int i = 0; i < rows && offset + i < lines.size(); i++)
      g.text(font, lines.get(offset + i), x + 12, 50 + i * 12, ForgeTheme.TEXT, false);
    g.text(font, ForgeTheme.fit(font, hint, w - 24), x + 12, height - 49, ForgeTheme.MUTED, false);
    super.extractRenderState(g, mx, my, delta);
  }

  @Override
  public boolean mouseScrolled(double x, double y, double h, double v) {
    offset = Math.clamp(offset + (v > 0 ? -3 : v < 0 ? 3 : 0), 0, Math.max(0, lines.size() - rows));
    return true;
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
