package net.monacraft.spellforge.fabric;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Dedicated stock input keeps the compact workshop layout usable. */
final class MarketStockScreen extends Screen {
  private final Screen parent;
  private final Consumer<String> apply;
  private String value, error = "";

  MarketStockScreen(Screen parent, String value, Consumer<String> apply) {
    super(Component.literal("販売在庫の設定"));
    this.parent = parent;
    this.value = value;
    this.apply = apply;
  }

  protected void init() {
    int w = Math.min(360, width - 20), x = (width - w) / 2, y = (height - 150) / 2;
    var input = new EditBox(font, x + 12, y + 52, w - 24, 20, Component.literal("在庫数"));
    input.setMaxLength(5);
    input.setValue(value);
    input.setResponder(v -> value = v);
    addRenderableWidget(input);
    setInitialFocus(input);
    addRenderableWidget(
        Button.builder(
                Component.literal("適用"),
                b -> {
                  try {
                    if (!value.matches("-1|0|[1-9][0-9]{0,3}"))
                      throw new IllegalArgumentException();
                    int n = Integer.parseInt(value);
                    if (n < -1 || n > 1024) throw new IllegalArgumentException();
                    minecraft.setScreen(parent);
                    apply.accept(Integer.toString(n));
                  } catch (IllegalArgumentException e) {
                    error = "-1 または 0～1024 の整数を入力してください";
                  }
                })
            .bounds(x + 12, y + 115, (w - 28) / 2, 20)
            .build());
    addRenderableWidget(
        Button.builder(Component.literal("取消"), b -> onClose())
            .bounds(x + 16 + (w - 28) / 2, y + 115, (w - 28) / 2, 20)
            .build());
  }

  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    int w = Math.min(360, width - 20), x = (width - w) / 2, y = (height - 150) / 2;
    g.fill(0, 0, width, height, ForgeTheme.BACKDROP);
    ForgeTheme.panel(g, x, y, w, 150);
    g.text(font, "販売在庫の設定", x + 12, y + 12, ForgeTheme.ACCENT, false);
    g.text(font, "-1 = 無制限 / 0 = 売切れ / 1～1024 = 販売可能数", x + 12, y + 32, ForgeTheme.TEXT, false);
    if (!error.isBlank()) g.text(font, error, x + 12, y + 88, 0xffff7777, false);
    super.extractRenderState(g, mx, my, delta);
  }

  public void onClose() {
    minecraft.setScreen(parent);
  }
}
