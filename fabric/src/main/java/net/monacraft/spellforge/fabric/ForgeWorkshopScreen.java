package net.monacraft.spellforge.fabric;

import com.google.gson.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

/** Templates, immutable compression and buyer-bound MONA marketplace for all client loaders. */
final class ForgeWorkshopScreen extends Screen {
  private final Screen parent;
  private final String token;
  private JsonObject data = new JsonObject();
  private int tab, page, offset;
  private String selected = "", name = "", description = "", price = "100", status = "読み込み中…";
  private UUID pending;
  private long deadline;
  private boolean sent, uncertain, pendingMutation;

  ForgeWorkshopScreen(Screen parent, String token, int tab) {
    super(Component.literal("欠片工房"));
    this.parent = parent;
    this.token = token;
    this.tab = tab;
  }

  private int w() {
    return Math.min(900, width - 16);
  }

  private int h() {
    return Math.min(560, height - 16);
  }

  private int x() {
    return (width - w()) / 2;
  }

  private int y() {
    return (height - h()) / 2;
  }

  private int columns() {
    return w() >= 480 ? 2 : 1;
  }

  private int rows() {
    return Math.clamp((h() - 204) / 24, 1, 4);
  }

  private int capacity() {
    return rows() * columns();
  }

  private int details() {
    return y() + 66 + rows() * 24;
  }

  private JsonArray entries() {
    String key =
        switch (tab) {
          case 0 -> "recipes";
          case 1 -> "circuits";
          case 2 -> "templates";
          case 3 -> "listings";
          default -> "orders";
        };
    return data.has(key) ? data.getAsJsonArray(key) : new JsonArray();
  }

  private JsonObject chosen() {
    for (var e : entries())
      if (text(e.getAsJsonObject(), "id").equals(selected)) return e.getAsJsonObject();
    return null;
  }

  private static String text(JsonObject q, String k) {
    return q.has(k) ? q.get(k).getAsString() : "";
  }

  @Override
  protected void init() {
    int x = x(), y = y(), w = w(), h = h();
    String[] tabs = {"入門テンプレ", "回路を圧縮", "自分の出品", "販売ショップ", "取引履歴"};
    for (int i = 0; i < 5; i++) {
      final int t = i;
      button(
                  tabs[i],
                  x + 10 + i * ((w - 20) / 5),
                  y + 35,
                  (w - 24) / 5,
                  () -> {
                    tab = t;
                    page = offset = 0;
                    selected = "";
                    rebuildWidgets();
                    refresh();
                  })
              .active =
          pending == null;
    }
    var a = entries();
    int cw = (w - 20) / columns();
    for (int i = 0; i < capacity() && offset + i < a.size(); i++) {
      var e = a.get(offset + i).getAsJsonObject();
      String id = text(e, "id");
      String label =
          (id.equals(selected) ? "▶ " : "")
              + (tab == 4 ? text(e, "state") : text(e, "name"))
              + (tab == 3 ? " / " + text(e, "price") + " MONA" : "");
      var b =
          button(
              label,
              x + 10 + (i % columns()) * cw,
              y + 64 + (i / columns()) * 24,
              cw - 4,
              () -> {
                selected = id;
                if (tab == 1) {
                  name = text(e, "name");
                  if (name.length() > 48) name = name.substring(0, 48);
                }
                rebuildWidgets();
              });
      b.active = pending == null;
      b.setTooltip(
          Tooltip.create(
              Component.literal(
                  (tab == 4
                          ? text(e, "id") + "\n" + text(e, "state")
                          : text(e, "name") + "\n" + text(e, "description"))
                      + (tab == 0 ? "\n必要: " + text(e, "needs") : ""))));
    }
    int dy = details();
    var e = chosen();
    if (tab == 1) {
      edit(x + 10, dy + 47, (w - 24) / 2, name, 48, "欠片名", v -> name = v);
      edit(
          x + 14 + (w - 24) / 2,
          dy + 47,
          (w - 24) / 2,
          description,
          160,
          "説明",
          v -> description = v);
    }
    if (tab == 2)
      edit(x + 10, dy + 47, Math.min(180, w - 24), price, 14, "価格（MONA）", v -> price = v);
    int fy = y + h - 48;
    int bw = Math.max(34, (w - 32) / 5);
    button(
                "前",
                x + 10,
                fy,
                bw,
                () -> {
                  if (offset > 0) {
                    offset = Math.max(0, offset - capacity());
                    rebuildWidgets();
                  } else if (page > 0) {
                    page--;
                    offset = 0;
                    refresh();
                  }
                })
            .active =
        pending == null && (page > 0 || offset > 0);
    button(
                "次",
                x + 14 + bw,
                fy,
                bw,
                () -> {
                  if (offset + capacity() < entries().size()) {
                    offset += capacity();
                    rebuildWidgets();
                  } else {
                    page++;
                    offset = 0;
                    refresh();
                  }
                })
            .active =
        pending == null && entries().size() > 0;
    button("更新", x + 18 + bw * 2, fy, bw, this::refresh).active = pending == null;
    button(
                tab == 3 ? "購入 / 取消" : tab == 2 ? "出品" : tab == 1 ? "圧縮" : "作成",
                x + 22 + bw * 3,
                fy,
                bw,
                this::perform)
            .active =
        pending == null
            && !uncertain
            && tab != 4
            && e != null
            && (tab != 1 || text(e, "error").isEmpty())
            && (tab != 2 || e.get("sellable").getAsBoolean());
    button("戻る", x + 26 + bw * 4, fy, bw, this::onClose).active = pending == null;
    if (tab == 3)
      button(
                  "売上 " + text(data, "proceeds") + " MONAを受取",
                  x + 10,
                  dy + 47,
                  w - 24,
                  () -> confirm("売上をMONA残高へ移しますか？", () -> action("withdraw", new JsonObject())))
              .active =
          pending == null
              && !uncertain
              && data.has("proceeds")
              && !text(data, "proceeds").equals("0.00");
  }

  private void edit(
      int x,
      int y,
      int w,
      String value,
      int max,
      String hint,
      java.util.function.Consumer<String> setter) {
    EditBox box = new EditBox(font, x, y, w, 20, Component.literal(hint));
    box.setMaxLength(max);
    box.setHint(Component.literal(hint));
    box.setValue(value);
    box.setResponder(setter);
    box.active = pending == null;
    addRenderableWidget(box);
  }

  private Button button(String label, int x, int y, int w, Runnable run) {
    return addRenderableWidget(
        Button.builder(Component.literal(ForgeTheme.fit(font, label, w - 8)), b -> run.run())
            .bounds(x, y, w, 20)
            .build());
  }

  private void confirm(String message, Runnable yes) {
    minecraft.setScreen(
        new ConfirmScreen(
            ok -> {
              minecraft.setScreen(this);
              if (ok) yes.run();
            },
            Component.literal("取引の確認"),
            Component.literal(message)));
  }

  private void perform() {
    var e = chosen();
    if (e == null) return;
    JsonObject q = new JsonObject();
    q.addProperty("id", selected);
    if (e.has("revision")) q.add("revision", e.get("revision"));
    if (tab == 0) action("template", q);
    else if (tab == 1) {
      q.addProperty("name", name);
      q.addProperty("description", description);
      confirm(
          "「" + name + "」を圧縮します。内部25ノードまで・入れ子不可・魔力35%削減。元の回路は残ります。", () -> action("compress", q));
    } else if (tab == 2) {
      q.addProperty("price", price);
      confirm(
          "「" + text(e, "name") + "」を " + price + " MONAで出品しますか？購入者への再配布は禁止されます。",
          () -> action("list", q));
    } else if (e.get("mine").getAsBoolean()) confirm("この出品を取り下げますか？", () -> action("cancel", q));
    else {
      q.add("cents", e.get("cents"));
      confirm(
          text(e, "author")
              + "の「"
              + text(e, "name")
              + "」を "
              + text(e, "price")
              + " MONAで購入しますか？購入者専用・転売不可です。",
          () -> action("buy", q));
    }
  }

  private void action(String action, JsonObject q) {
    q.addProperty("action", action);
    send(SpellForgeProtocol.Type.WORKSHOP_ACTION, q);
  }

  private void send(SpellForgeProtocol.Type type, JsonObject q) {
    if (pending != null) return;
    q.addProperty("page", page);
    pendingMutation = type == SpellForgeProtocol.Type.WORKSHOP_ACTION;
    pending = UUID.randomUUID();
    deadline = System.currentTimeMillis() + 15000;
    status = "処理中…";
    MonaSpellForgeClient.send(
        new SpellForgeProtocol.Frame(type, pending, token, null, 0, q.toString()));
    rebuildWidgets();
  }

  private void refresh() {
    send(SpellForgeProtocol.Type.WORKSHOP_REQ, new JsonObject());
  }

  boolean accept(SpellForgeProtocol.Frame frame) {
    if (pending == null || !pending.equals(frame.requestId())) return false;
    if (frame.type() != SpellForgeProtocol.Type.WORKSHOP_DATA
        && frame.type() != SpellForgeProtocol.Type.ERROR) return false;
    pending = null;
    if (frame.type() == SpellForgeProtocol.Type.WORKSHOP_DATA) {
      data = JsonParser.parseString(frame.payload()).getAsJsonObject();
      status = text(data, "message");
      if (status.isBlank()) status = "購入品は欠片保管庫から回路へ配置できます。転売・再圧縮は不可。";
      if (uncertain) status = "取引結果が未確認です。再購入せず履歴と運営に確認してください。";
    } else status = "操作できません: " + frame.payload();
    rebuildWidgets();
    return true;
  }

  @Override
  public void tick() {
    super.tick();
    if (!sent) {
      sent = true;
      refresh();
    }
    if (pending != null && System.currentTimeMillis() > deadline) {
      pending = null;
      uncertain |= pendingMutation;
      status = uncertain ? "応答がありません。再決済せず更新し、履歴と運営へ確認してください。" : "一覧を取得できませんでした。更新から再取得してください。";
      rebuildWidgets();
    }
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    int x = x(), y = y(), w = w(), h = h();
    g.fill(0, 0, width, height, ForgeTheme.BACKDROP);
    ForgeTheme.panel(g, x, y, w, h);
    line(g, "欠片工房 / " + (page + 1) + "ページ", x + 12, y + 12, w - 24, ForgeTheme.ACCENT);
    var e = chosen();
    int dy = details();
    if (e != null) {
      String info =
          tab == 4
              ? "購入ID: " + text(e, "id")
              : tab == 0
                  ? text(e, "description")
                  : text(e, "name")
                      + " / "
                      + text(e, "nodes")
                      + "ノード / MP "
                      + text(e, "mana")
                      + " → "
                      + text(e, "compressedMana");
      line(g, info, x + 12, dy + 3, w - 24, ForgeTheme.TEXT);
      line(
          g,
          tab == 4
              ? text(e, "state")
              : tab == 0
                  ? "必要: " + text(e, "needs")
                  : tab == 1 ? text(e, "error") : tab==2&&!text(e,"saleReason").isEmpty()?text(e,"saleReason"):text(e,"description"),
          x + 12,
          dy + 17,
          w - 24,
          ForgeTheme.MUTED);
    } else
      line(
          g,
          entries().isEmpty() ? "このページには項目がありません" : "項目を選んで詳細と操作を表示",
          x + 12,
          dy + 3,
          w - 24,
          ForgeTheme.MUTED);
    if (tab == 3 && e != null)
      line(
          g,
          "作者: " + text(e, "author") + " / 購入者専用・転売不可",
          x + 12,
          dy + 32,
          w - 24,
          ForgeTheme.MUTED);
    line(g, status, x + 12, y + h - 20, w - 24, ForgeTheme.MUTED);
    super.extractRenderState(g, mx, my, delta);
  }

  private void line(GuiGraphicsExtractor g, String value, int x, int y, int w, int color) {
    g.text(font, Component.literal(ForgeTheme.fit(font, value, w)), x, y, color, false);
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
