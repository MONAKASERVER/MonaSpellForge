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
  private String project = "", revisionTarget = "", revisionName = "", search = "";
  private int headRevision;
  private String stock = "-1";
  private boolean hidden;
  private String pendingAction = "";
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
    return Math.clamp((h() - (tab == 2 ? 258 : 204)) / 24, 1, 4);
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
          case 5 -> "purchases";
          default -> "orders";
        };
    return data.has(key) ? data.getAsJsonArray(key) : new JsonArray();
  }

  private JsonObject chosen() {
    for (var e : entries())
      if (entryKey(e.getAsJsonObject()).equals(selected)) return e.getAsJsonObject();
    return null;
  }

  private String entryKey(JsonObject e) {
    return text(e, "id") + (tab == 2 ? ":" + text(e, "revision") : "");
  }

  private static String stockText(JsonObject e, String key) {
    return !e.has(key) || text(e, key).equals("-1") ? "無制限" : text(e, key);
  }

  private boolean manager() {
    return data.has("management") && data.get("management").getAsBoolean();
  }

  private void managementRefresh() {
    page = offset = 0;
    selected = "";
    refresh();
  }

  private static String text(JsonObject q, String k) {
    return q.has(k) ? q.get(k).getAsString() : "";
  }

  @Override
  protected void init() {
    int x = x(), y = y(), w = w(), h = h();
    String[] tabs = {"入門テンプレ", "回路を圧縮", "欠片管理", "販売ショップ", "取引履歴", "購入した欠片"};
    for (int i = 0; i < tabs.length; i++) {
      final int t = i;
      button(
                  tabs[i],
                  x + 10 + i * ((w - 20) / tabs.length),
                  y + 35,
                  (w - 24) / tabs.length,
                  () -> {
                    tab = t;
                    revisionTarget = "";
                    project = "";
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
      String id = entryKey(e);
      String label =
          (id.equals(selected) ? "▶ " : "")
              + (tab == 4 ? text(e, "state") : text(e, "name"))
              + (tab == 2 ? " v" + text(e, "revision") + " · " + text(e, "id").substring(0, 8) : "")
              + (tab == 5 ? " v" + text(e, "revision") : "")
              + (tab == 3 ? " / " + text(e, "price") + " MONA / 在庫 " + stockText(e, "stock") : "");
      var b =
          button(
              label,
              x + 10 + (i % columns()) * cw,
              y + 64 + (i / columns()) * 24,
              cw - 4,
              () -> {
                selected = id;
                if (tab == 2) stock = e.has("listingStock") ? text(e, "listingStock") : "-1";
                if (tab == 1 && revisionTarget.isBlank()) {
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
                      + (tab == 5
                          ? "\n"
                              + text(e, "state")
                              + "\n"
                              + text(e, "location")
                              + "\n取引額: "
                              + text(e, "price")
                              + " MONA"
                          : "")
                      + (tab == 0 ? "\n必要: " + text(e, "needs") : "")
                      + (tab == 2
                          ? "\n欠片ID: "
                              + text(e, "id")
                              + "\n版: v"
                              + text(e, "revision")
                              + "\n圧縮元: "
                              + text(e, "source")
                              + " rev."
                              + text(e, "sourceRevision")
                              + "\n圧縮元更新: "
                              + (e.has("updated")
                                  ? java.time.Instant.ofEpochMilli(e.get("updated").getAsLong())
                                      .atZone(java.time.ZoneId.systemDefault())
                                      .toLocalDateTime()
                                  : "未取得")
                              + "\n発行済み使用権: "
                              + text(e, "owned")
                              + "（保管・装着済みを含む登録数）"
                          : ""))));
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
    if (tab == 2) {
      edit(x + 10, dy + 43, Math.min(110, w / 3), price, 14, "価格（MONA）", v -> price = v);
      int controlX = x + 14 + Math.min(110, w / 3),
          controlW = Math.max(30, (w - (controlX - x) - 20) / 4);
      button(
                  project.isBlank() ? "版履歴" : "一覧へ",
                  controlX,
                  dy + 43,
                  controlW,
                  () -> {
                    if (project.isBlank() && e != null) {
                      project = text(e, "id");
                      headRevision = e.get("revision").getAsInt();
                    } else project = "";
                    managementRefresh();
                  })
              .active =
          pending == null && manager() && (!project.isBlank() || e != null);
      button(
                  "新版を作成",
                  controlX + controlW + 2,
                  dy + 43,
                  controlW,
                  () -> {
                    revisionTarget = text(e, "id");
                    revisionName = text(e, "name");
                    if (project.isBlank()) headRevision = e.get("revision").getAsInt();
                    project = "";
                    name = revisionName;
                    description = text(e, "description");
                    tab = 1;
                    page = offset = 0;
                    selected = "";
                    refresh();
                  })
              .active =
          pending == null && manager() && e != null && !uncertain;
      button(
                  hidden ? "一覧に戻す" : "非表示",
                  controlX + 2 * (controlW + 2),
                  dy + 43,
                  controlW - 4,
                  () -> {
                    JsonObject q = new JsonObject();
                    q.addProperty("id", text(e, "id"));
                    confirm(
                        "一覧表示だけを変更します。配布済み欠片・出品は維持されます。",
                        () -> action(hidden ? "restore" : "archive", q));
                  })
              .active =
          pending == null && manager() && e != null && !uncertain;
      button(
                  "在庫 " + (stock.equals("-1") ? "無制限" : stock),
                  controlX + 3 * (controlW + 2),
                  dy + 43,
                  controlW,
                  () -> {
                    minecraft.setScreen(
                        new MarketStockScreen(
                            this,
                            stock,
                            value -> {
                              stock = value;
                              if (e != null && !text(e, "listingId").isBlank()) {
                                JsonObject q = new JsonObject();
                                q.addProperty("id", text(e, "listingId"));
                                q.addProperty("stock", stock);
                                confirm(
                                    "残り在庫を " + stock + "（-1=無制限）に変更しますか？",
                                    () -> action("stock", q));
                              } else rebuildWidgets();
                            }));
                  })
              .active =
          pending == null && !uncertain && data.has("marketStock");
      edit(x + 10, dy + 66, (w - 28) / 2, search, 48, "名前・説明で検索", v -> search = v);
      button("検索", x + 14 + (w - 28) / 2, dy + 66, (w - 28) / 4, () -> managementRefresh()).active =
          pending == null && manager();
      button(
                  hidden ? "通常一覧" : "非表示一覧",
                  x + 18 + (w - 28) * 3 / 4,
                  dy + 66,
                  (w - 28) / 4 - 4,
                  () -> {
                    hidden = !hidden;
                    project = "";
                    managementRefresh();
                  })
              .active =
          pending == null && manager();
    }
    if (tab == 1 && !revisionTarget.isBlank())
      button(
                  "改版を中止",
                  x + w - 110,
                  y + 8,
                  100,
                  () -> {
                    revisionTarget = "";
                    tab = 2;
                    project = "";
                    managementRefresh();
                  })
              .active =
          pending == null;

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
        pending == null
            && (tab == 5 && data.has("purchaseHasNext")
                ? offset + capacity() < entries().size()
                    || data.get("purchaseHasNext").getAsBoolean()
                : (tab == 2 && data.has("templateHasNext")
                    ? offset + capacity() < entries().size()
                        || data.get("templateHasNext").getAsBoolean()
                    : entries().size() > 0));
    button("更新", x + 18 + bw * 2, fy, bw, this::refresh).active = pending == null;
    button(
                tab == 5
                    ? "配置 / 編集"
                    : tab == 3
                        ? "購入 / 取消"
                        : tab == 2
                            ? (e != null && !text(e, "listingId").isBlank() ? "出品取消" : "出品")
                            : tab == 1 ? (revisionTarget.isBlank() ? "新規圧縮" : "新版を保存") : "作成",
                x + 22 + bw * 3,
                fy,
                bw,
                this::perform)
            .active =
        pending == null
            && !uncertain
            && tab != 4
            && e != null
            && (tab != 3
                || e.get("mine").getAsBoolean()
                || !e.has("stock")
                || e.get("stock").getAsInt() != 0)
            && (tab != 5 || e.has("ready") && e.get("ready").getAsBoolean())
            && (tab != 1 || text(e, "error").isEmpty())
            && (tab != 2 || e.get("sellable").getAsBoolean() || !text(e, "listingId").isBlank());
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
    q.addProperty("id", text(e, "id"));
    if (e.has("revision")) q.add("revision", e.get("revision"));
    if (tab == 5) action("openPurchase", q);
    else if (tab == 0) action("template", q);
    else if (tab == 1) {
      q.addProperty("name", name);
      q.addProperty("description", description);
      confirm(
          revisionTarget.isBlank()
              ? "「" + name + "」を新しい欠片IDで圧縮します。同じ欠片の更新は管理画面の『新版を作成』を使ってください。"
              : "「" + revisionName + "」のv" + (headRevision + 1) + "を保存します。旧版・既存配布品・旧版の出品は変更しません。",
          () -> {
            if (!revisionTarget.isBlank()) {
              q.addProperty("target", revisionTarget);
              q.addProperty("headRevision", headRevision);
            }
            action(revisionTarget.isBlank() ? "compress" : "revise", q);
          });
    } else if (tab == 2) {
      if (!text(e, "listingId").isBlank()) {
        q.addProperty("id", text(e, "listingId"));
        confirm("v" + text(e, "revision") + "の出品を取り下げますか？", () -> action("cancel", q));
        return;
      }
      if (!data.has("marketStock")) {
        status = "在庫設定にはサーバー側alpha.51以降への更新が必要です";
        return;
      }
      q.addProperty("stock", stock);
      q.addProperty("price", price);
      confirm(
          "「"
              + text(e, "name")
              + "」を "
              + price
              + " MONA、在庫 "
              + stock
              + "（-1=無制限）で出品しますか？購入者への再配布は禁止されます。",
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
    pendingAction = action;
    send(SpellForgeProtocol.Type.WORKSHOP_ACTION, q);
  }

  private void send(SpellForgeProtocol.Type type, JsonObject q) {
    if (pending != null) return;
    q.addProperty("page", page);
    q.addProperty("view", tab);
    q.addProperty("project", project);
    q.addProperty("hidden", hidden);
    q.addProperty("search", search);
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
      if (pendingMutation
          && !revisionTarget.isBlank()
          && text(data, "message").startsWith("保存しました:")) {
        revisionTarget = "";
        tab = 2;
        project = "";
        page = offset = 0;
        selected = "";
      }
      if (pendingMutation && pendingAction.equals("buy") && data.has("purchases")) {
        tab = 5;
        page = offset = 0;
        selected = "";
      }
      status = text(data, "message");
      if (tab == 2 && !manager()) status = "管理画面はサーバー側alpha.45以降への更新が必要です";
      if (tab == 5 && !data.has("purchases")) status = "購入品一覧はサーバー側alpha.46以降への更新が必要です";
      if (tab == 5 && status.isBlank()) status = "購入品はここから直接配置できます。配送済みなら再購入は不要です。";
      if (status.isBlank())
        status = tab == 2 ? "新版を作成 → 保存済み回路を選択。版履歴から旧版も確認できます。" : "購入品は欠片保管庫から回路へ配置できます。転売・再圧縮は不可。";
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
    line(
        g,
        "欠片工房 / "
            + (page + 1)
            + "ページ"
            + (tab == 1 && !revisionTarget.isBlank() ? " · 「" + revisionName + "」の更新元回路を選択" : ""),
        x + 12,
        y + 12,
        tab == 1 && !revisionTarget.isBlank() ? w - 132 : w - 24,
        ForgeTheme.ACCENT);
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
      if (tab == 2)
        line(
            g,
            "版: v"
                + text(e, "revision")
                + " / 保管数: "
                + text(e, "stored")
                + " / "
                + (text(e, "listingId").isBlank()
                    ? "未出品"
                    : "出品中 "
                        + text(e, "listingPrice")
                        + " MONA / 在庫 "
                        + stockText(e, "listingStock")),
            x + 12,
            dy + 31,
            w - 24,
            ForgeTheme.ACCENT);
      line(
          g,
          tab == 4
              ? text(e, "state")
              : tab == 0
                  ? "必要: " + text(e, "needs")
                  : tab == 1
                      ? text(e, "error")
                      : tab == 2 && !text(e, "saleReason").isEmpty()
                          ? text(e, "saleReason")
                          : text(e, "description"),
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
    if (tab == 5 && e != null)
      line(
          g,
          text(e, "state") + " / " + text(e, "location"),
          x + 12,
          dy + 32,
          w - 24,
          ForgeTheme.ACCENT);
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
