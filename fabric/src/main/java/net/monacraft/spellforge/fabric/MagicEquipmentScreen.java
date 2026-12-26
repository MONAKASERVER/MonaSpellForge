package net.monacraft.spellforge.fabric;

import com.google.gson.*;
import java.util.*;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.monacraft.spellforge.equipment.*;
import net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

/** Translucent equipment workspace with real player model. The server validates every action. */
final class MagicEquipmentScreen extends Screen {
  private enum View {
    OVERVIEW,
    ITEMS,
    DETAIL,
    CIRCUITS,
    SETTINGS,
    STONES,
    SETS,
    HISTORY,
    ANALYSIS,
    STONE,
    TRANSFER,
    ALCHEMY,
    MANUFACTURE,
    GIVE
  }

  private static final int PANEL = 0xCF0B2936,
      INNER = 0xB6071926,
      LINE = 0xAA69CCE5,
      TEXT = 0xFFF0FBFF,
      MUTED = 0xFF9EBBC7,
      ACCENT = 0xFF8DE2F6;
  private final Screen parent;
  private final String token;
  private JsonObject data;
  private View view = View.OVERVIEW;
  private String instance = "",
      slot = "",
      setting = "enabled",
      editValue = "true",
      setName = "探索",
      status = "装備を読み込んでいます…";
  private int page;
  private UUID pending;
  private long sentAt;
  private boolean requested;
  private EditBox field;
  private boolean bodyBuilding;
  private int bodyScroll, bodyBottom;
  private final Map<AbstractWidget, Integer> bodyWidgets = new LinkedHashMap<>();
  private String socketIndex = "0";

  private void body(AbstractWidget widget, int originalY) {
    bodyWidgets.put(widget, originalY);
    bodyBottom = Math.max(bodyBottom, originalY + widget.getHeight());
  }

  private void arrangeBody() {
    int top = y() + 98, bottom = y() + ph() - 59;
    bodyScroll = Math.max(0, Math.min(bodyScroll, Math.max(0, bodyBottom - bottom)));
    for (var e : bodyWidgets.entrySet()) {
      int by = e.getValue() - bodyScroll;
      e.getKey().setY(by);
      e.getKey().visible = by >= top && by + e.getKey().getHeight() <= bottom;if(!e.getKey().visible&&getFocused()==e.getKey())setFocused(null);
    }
  }

  @Override
  public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
    if (mx >= x() && mx < x() + pw() && my >= y() + 90 && my < y() + ph() - 50) {
      bodyScroll -= Math.round((float) vertical * 26);
      arrangeBody();
      return true;
    }
    return super.mouseScrolled(mx, my, horizontal, vertical);
  }

  MagicEquipmentScreen(Screen parent,String token){this(parent,token,"");}
  MagicEquipmentScreen(Screen parent,String token,String preferred){super(Component.literal("魔導装備"));this.parent=parent;this.token=token;if(preferred!=null&&!preferred.isBlank()){try{UUID.fromString(preferred);this.instance=preferred;this.view=View.DETAIL;}catch(IllegalArgumentException ignored){}}}

  private int pw() {
    return Math.max(280, Math.min(940, width - 16));
  }

  private int ph() {
    return Math.max(220, Math.min(620, height - 16));
  }

  private int x() {
    return (width - pw()) / 2;
  }

  private int y() {
    return (height - ph()) / 2;
  }

  private int rows() {
    return Math.max(1, (ph() - 176) / 27);
  }

  private JsonObject detail() {
    return data != null && data.has("detail") ? data.getAsJsonObject("detail") : new JsonObject();
  }

  private static String str(JsonObject object, String key) {
    return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
  }

  private static JsonArray array(JsonObject object, String key) {
    return object.has(key) && object.get(key).isJsonArray()
        ? object.getAsJsonArray(key)
        : new JsonArray();
  }

  void previewView(String name) {
    if (net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment())
      navigate(View.valueOf(name));
  }

  void previewCheckBounds() {
    if (!net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()) return;
    for (var e : bodyWidgets.entrySet())
      if (e.getKey().visible
          && (e.getKey().getY() < y() + 98 || e.getKey().getBottom() > y() + ph() - 59))
        throw new IllegalStateException("Equipment widget outside scroll area");
  }

  private void navigate(View next) {
    view = next;
    page = 0;
    bodyScroll = 0;
    rebuildWidgets();
  }

  private Button button(String label, int bx, int by, int bw, Runnable action) {
    Button b =
        addRenderableWidget(
            Button.builder(
                    Component.literal(ForgeTheme.fit(font, label, bw - 10)),
                    ignored -> action.run())
                .bounds(bx, by, bw, 22)
                .build());
    b.setTooltip(Tooltip.create(Component.literal(label)));
    if (bodyBuilding && by >= y() + 98) body(b, by);
    b.active = pending == null;
    return b;
  }

  private void request() {
    JsonObject payload = new JsonObject();
    payload.addProperty("instance", instance);
    payload.addProperty("page", page);
    payload.addProperty("limit", rows());
    send(SpellForgeProtocol.Type.MAGIC_EQUIP_REQ, payload);
  }

  private void send(SpellForgeProtocol.Type type, JsonObject payload) {
    if (pending != null) return;
    pending = UUID.randomUUID();
    sentAt = System.currentTimeMillis();
    MonaSpellForgeClient.send(
        new SpellForgeProtocol.Frame(type, pending, token, null, 0, payload.toString()));
  }

  private void action(String action, String key, String value) {
    if (data == null || pending != null) return;
    JsonObject payload = new JsonObject();
    payload.addProperty("revision", data.get("revision").getAsLong());
    payload.addProperty("action", action);
    payload.addProperty("instance", instance);
    payload.addProperty("slot", slot);
    payload.addProperty("key", key);
    payload.addProperty("value", value);
    payload.addProperty("page", page);
    payload.addProperty("limit", rows());
    send(SpellForgeProtocol.Type.MAGIC_EQUIP_ACTION, payload);
    rebuildWidgets();
  }

  @Override
  protected void init() {
    field = null;
    bodyBuilding = false;
    bodyWidgets.clear();
    bodyBottom = 0;
    int x = x(), y = y(), w = pw(), h = ph();
    int nav = (w - 24 - 16) / 5;
    String[] labels = {"装着構成", "所持装備", "装備セット", "発動履歴", "競合・解析"};
    View[] targets = {View.OVERVIEW, View.ITEMS, View.SETS, View.HISTORY, View.ANALYSIS};
    for (int i = 0; i < labels.length; i++) {
      View next = targets[i];
      button(
          labels[i],
          x + 12 + i * (nav + 4),
          y + 43,
          nav,
          () -> {
            slot = "";
            navigate(next);
          });
    }
    button(
        "再読込",
        x + 12,
        y + h - 31,
        76,
        () -> {
          pending = null;
          request();
          rebuildWidgets();
        });
    button("戻る", x + w - 78, y + h - 31, 66, this::onClose);
    if (!requested) {
      requested = true;
      request();
    }
    if (data == null) return;
    bodyBuilding = true;
    switch (view) {
      case OVERVIEW -> overview();
      case ITEMS -> items();
      case DETAIL -> detailWidgets();
      case CIRCUITS -> circuits();
      case SETTINGS -> settings();
      case STONES -> stones();
      case SETS -> sets();
      case HISTORY -> history();
      case ANALYSIS -> analysis();
      case STONE -> stone();
      case TRANSFER -> transfers();
      case ALCHEMY -> alchemy();
      case MANUFACTURE -> manufacture();
      case GIVE -> give();
    }
    bodyBuilding = false;
    arrangeBody();
  }

  private void overview() {
    int x = x(), y = y(), w = pw(), h = ph();
    int bodyY = y + 100, row = Math.max(25, Math.min(40, (h - 176) / 6));
    int leftW = Math.max(95, (w - 48) / 3), rightX = x + w - leftW - 12;
    int i = 0;
    for (var value : array(data, "slots")) {
      JsonObject s = value.getAsJsonObject();
      boolean left = i < 4;
      int n = left ? i : i - 4;
      int bx = left ? x + 12 : rightX;
      String id = str(s, "id"), equipped = str(s, "instance");
      button(
          str(s, "label") + " : " + str(s, "name"),
          bx,
          bodyY + n * row,
          leftW,
          () -> {
            slot = id;
            instance = equipped;
            if (equipped.isEmpty()) navigate(View.ITEMS);
            else {
              navigate(View.DETAIL);
              request();
            }
          });
      i++;
    }
    bodyBuilding = false;
    button(
        "予約MP: " + number(data, "reserve"),
        x + 94,
        y + h - 31,
        Math.min(160, w - 260),
        () -> {
          double current = data.get("reserve").getAsDouble();
          double next = current < 50 ? 50 : current < 100 ? 100 : current < 500 ? 500 : 0;
          action("reserve", "", Double.toString(next));
        });
  }

  private List<JsonObject> itemList() {
    List<JsonObject> result = new ArrayList<>();
    for (var e : array(data, "items")) {
      JsonObject item = e.getAsJsonObject();
      if (slot.isBlank() || Slot.valueOf(slot).accepts(str(item, "kind"))) result.add(item);
    }
    return result;
  }

  private void items() {
    int x = x(), y = y(), w = pw();
    List<JsonObject> all = itemList();
    int total = Math.max(1, (all.size() + rows() - 1) / rows());
    page = Math.min(page, total - 1);
    for (int i = 0; i < rows() && page * rows() + i < all.size(); i++) {
      JsonObject item = all.get(page * rows() + i);
      String id = str(item, "instance");
      button(
          str(item, "name") + " / " + EquipmentDefinitions.get(str(item, "kind")).role(),
          x + 12,
          y + 99 + i * 27,
          w - 24,
          () -> {
            instance = id;
            if (!slot.isBlank()) {
              action("equip", "", "");
              navigate(View.DETAIL);
            } else {
              navigate(View.DETAIL);
              request();
            }
          });
    }
    pager(
        total,
        () -> {
          page--;
          rebuildWidgets();
        },
        () -> {
          page++;
          rebuildWidgets();
        });
  }

  private void detailWidgets() {
    JsonObject detail = detail();
    if (detail.size() == 0) return;
    int x = x(), y = y(), w = pw(), h = ph();
    int i = 0;
    for (var v : array(detail, "bound")) {
      var bound = v.getAsJsonObject();
      String id = str(bound, "id");
      int row = i++;
      int editW = 55, removeW = 44;
      button(
          (row + 1) + ". " + str(bound, "name"),
          x + 12,
          y + 103 + row * 26,
          w - 30 - editW - removeW,
          () -> action("select", "", id));
      button("編集", x + w - 12 - editW - removeW - 4, y + 103 + row * 26, editW, () -> edit(id));
      button(
          "解除", x + w - 12 - removeW, y + 103 + row * 26, removeW, () -> action("remove", "", id));
    }
    int actionY = y + 103 + Math.min(5, i) * 26;
    button(
        "術式を登録・更新",
        x + 12,
        actionY,
        Math.max(110, w / 2 - 18),
        () -> {
          navigate(View.CIRCUITS);
          request();
        });
    if (!slot.isBlank())
      button(
          "装着リンクを解除",
          x + w / 2 + 3,
          actionY,
          w / 2 - 15,
          () -> {
            action("unequip", "", "");
            navigate(View.OVERVIEW);
          });
    button("装備の所有権を譲渡", x + 12, actionY + 60, w - 24, () -> navigate(View.GIVE));
    int bw = (w - 36) / 4, by = actionY + 30;
    button("発動条件・設定", x + 12, by, bw, () -> navigate(View.SETTINGS));
    button("魔石", x + 16 + bw, by, bw, () -> navigate(View.STONES));
    button("術式解析", x + 20 + bw * 2, by, bw, () -> navigate(View.ANALYSIS));
    button(
        str(detail, "kind").equals("PHILOSOPHERS_STONE") ? "賢者の石" : "所持装備",
        x + 24 + bw * 3,
        by,
        bw,
        () -> navigate(str(detail, "kind").equals("PHILOSOPHERS_STONE") ? View.STONE : View.ITEMS));
  }

  private void give() {
    field =
        new EditBox(
            font, x() + 12, y() + 106, pw() - 24, 22, Component.literal("譲渡先のMinecraft ID"));
    field.setMaxLength(32);
    field.setHint(Component.literal("譲渡先のMinecraft ID"));
    addRenderableWidget(field);
    body(field, field.getY());
    button(
        "確認して譲渡（術式を外し transfer=true が必要）",
        x() + 12,
        y() + 140,
        pw() - 24,
        () -> {
          String target = field.getValue();
          minecraft.setScreen(
              new net.minecraft.client.gui.screens.ConfirmScreen(
                  ok -> {
                    minecraft.setScreen(this);
                    if (ok) action("give_equipment", "", target);
                  },
                  Component.literal("魔術装備を譲渡"),
                  Component.literal(target + "さんへ所持装備を渡しますか？")));
        });
  }

  private void edit(String id) {
    if (pending != null) return;
    MonaSpellForgeClient.send(
        new SpellForgeProtocol.Frame(
            SpellForgeProtocol.Type.CIRCUIT_OPEN_REQ,
            UUID.randomUUID(),
            token,
            UUID.fromString(id),
            0,
            ""));
  }

  private void circuits() {
    int x = x(), y = y(), w = pw();
    int i = 0;
    for (var e : array(data, "circuits")) {
      if (i >= rows()) break;
      var c = e.getAsJsonObject();
      String id = str(c, "id");
      button(
          "＋ " + str(c, "name"),
          x + 12,
          y + 100 + i++ * 27,
          w - 98,
          () -> {
            action("bind", "", id);
            navigate(View.DETAIL);
          });
      button("編集", x + w - 80, y + 100 + (i - 1) * 27, 68, () -> edit(id));
    }
    int total = data.get("pages").getAsInt();
    pager(
        total,
        () -> {
          page = Math.max(0, page - 1);
          request();
          rebuildWidgets();
        },
        () -> {
          page = Math.min(total - 1, page + 1);
          request();
          rebuildWidgets();
        });
  }

  private List<String> settingKeys() {
    var keys = new ArrayList<>(EquipmentSettings.LABELS.keySet().stream().sorted().toList());
    int capacity = detail().has("capacity") ? detail().get("capacity").getAsInt() : 0;
    for (int i = 0; i < capacity; i++) keys.add("trigger." + i);
    return keys;
  }

  private void settings() {
    int x = x(), y = y(), w = pw(), h = ph();
    List<String> keys = settingKeys();
    int count = Math.max(1, (h - 195) / 26), total = Math.max(1, (keys.size() + count - 1) / count);
    page = Math.min(page, total - 1);
    int lw = Math.max(110, w / 2 - 22);
    for (int i = 0; i < count && page * count + i < keys.size(); i++) {
      String key = keys.get(page * count + i);
      button(
          EquipmentSettings.LABELS.getOrDefault(key, key),
          x + 12,
          y + 103 + i * 26,
          lw,
          () -> {
            setting = key;
            JsonObject current =
                detail().has("settings") ? detail().getAsJsonObject("settings") : new JsonObject();
            editValue = current.has(key) ? current.get(key).getAsString() : defaultValue(key);
            rebuildWidgets();
          });
    }
    field = new EditBox(font, x + w / 2 + 6, y + 130, w / 2 - 20, 22, Component.literal("設定値"));
    field.setMaxLength(256);
    field.setValue(editValue);
    field.setResponder(value -> editValue = value);
    addRenderableWidget(field);
    body(field, field.getY());
    button(
        "設定を反映",
        x + w / 2 + 6,
        y + 162,
        w / 2 - 20,
        () -> {
          try {
            EquipmentSettings.validate(setting, editValue);
            action("configure", setting, editValue);
          } catch (RuntimeException error) {
            status = error.getMessage();
          }
        });
    pager(
        total,
        () -> {
          page--;
          rebuildWidgets();
        },
        () -> {
          page++;
          rebuildWidgets();
        });
  }

  private static String defaultValue(String key) {
    return switch (key) {
      case "enabled", "resonance" -> "true";
      case "consumable", "through_walls", "transfer" -> "false";
      case "priority" -> "50";
      case "cooldown" -> "5";
      case "threshold" -> "0.25";
      case "interval" -> "2";
      case "duration" -> "120";
      case "radius" -> "6";
      case "distance" -> "24";
      case "charges" -> "1";
      case "upkeep" -> "1";
      case "buffer" -> "0";
      case "durability" -> "100";
      case "mode" -> "DEFAULT";
      case "chain" -> "1,2";
      default -> key.startsWith("trigger.") ? "DAMAGE_TAKEN" : "0";
    };
  }

  private void sets() {
    int x = x(), y = y(), w = pw();
    field = new EditBox(font, x + 12, y + 100, w - 112, 22, Component.literal("セット名"));
    field.setMaxLength(24);
    field.setValue(setName);
    field.setResponder(v -> setName = v);
    addRenderableWidget(field);
    body(field, field.getY());
    button("構成を保存", x + w - 96, y + 100, 84, () -> action("save_set", "", setName));
    int i = 0;
    for (var value : array(data, "sets")) {
      String name = value.getAsString();
      button(name + " を適用", x + 12, y + 133 + i * 27, w - 92, () -> action("load_set", "", name));
      button("削除", x + w - 74, y + 133 + i++ * 27, 62, () -> action("delete_set", "", name));
    }
  }

  private void history() {
    int x = x(), y = y(), w = pw();
    var events = array(data, "history");
    int total = Math.max(1, (events.size() + rows() - 1) / rows());
    page = Math.min(page, total - 1);
    for (int i = 0; i < rows() && page * rows() + i < events.size(); i++) {
      var e = events.get(page * rows() + i).getAsJsonObject();
      String title =
          str(e, "equipment")
              + " / "
              + str(e, "spell")
              + " / MP "
              + number(e, "mana")
              + " / "
              + str(e, "result");
      button(title, x + 12, y + 100 + i * 27, w - 24, () -> {});
    }
    pager(
        total,
        () -> {
          page--;
          rebuildWidgets();
        },
        () -> {
          page++;
          rebuildWidgets();
        });
  }

  private void analysis() {
    int x = x(), y = y(), w = pw();
    List<String> lines = new ArrayList<>();
    if (detail().has("manaCost"))
      lines.add(
          "合計基礎MP " + number(detail(), "manaCost") + " / 回路負荷 " + number(detail(), "runtimeCost"));
    for (var e : array(data, "warnings")) lines.add(e.getAsString());
    for (var e : array(detail(), "issues")) lines.add(e.getAsString());
    if (lines.size() <= 1) lines.add("構成に競合・接続エラーはありません");
    for (int i = 0; i < Math.min(rows(), lines.size()); i++) {
      String line = lines.get(i);
      button(line, x + 12, y + 102 + i * 27, w - 24, () -> {});
    }
  }

  private void stones() {
    int x = x(), y = y(), w = pw();
    int i = 0;
    for (var e : array(detail(), "stoneSlots")) {
      var stone = e.getAsJsonObject();
      String index = str(stone, "slot");
      button(
          (index.equals(socketIndex) ? "▶ " : "")
              + (Integer.parseInt(index) + 1)
              + ". "
              + str(stone, "name"),
          x + 12,
          y + 103 + i * 26,
          w - 92,
          () -> {
            socketIndex = index;
            rebuildWidgets();
          });
      button("解除", x + w - 74, y + 103 + i++ * 26, 62, () -> action("socket", index, ""));
    }
    if (Set.of("TOTEM", "ORB", "RITUAL_TABLET", "SPELLCASTER").contains(str(detail(), "kind")))
      button(
          "蓄積MP " + number(detail(), "energy") + " / 100MPを補給",
          x + 12,
          y + 103 + i++ * 26,
          w - 24,
          () -> action("charge_buffer", "", ""));
    if (Set.of("BRACELET", "BOOTS", "COMPASS").contains(str(detail(), "kind"))) {
      button("現在位置を記録", x + 12, y + 103 + i++ * 26, w - 24, () -> action("anchor_record", "", ""));
      button(
          "安全な記録地点へ帰還", x + 12, y + 103 + i++ * 26, w - 24, () -> action("anchor_return", "", ""));
    }
    for (var e : array(data, "stones")) {
      var stone = e.getAsJsonObject();
      String id = str(stone, "instance");
      button(
          "＋ " + str(stone, "name") + " / 残量 " + str(stone, "uses"),
          x + 12,
          y + 103 + i++ * 26,
          w - 24,
          () -> action("socket", socketIndex, id));
    }
  }

  private void stone() {
    int x = x(), y = y(), w = pw();
    String[] actions = {
      "deposit",
      "withdraw",
      "element",
      "stone_transfer",
      "stone_create_fragment",
      "stone_alchemy",
      "stone_appraise",
      "stone_chain",
      "stone_manufacture"
    };
    String[] labels = {
      "100MPを貯蔵",
      "100MPを取り出す",
      "属性を変換・検証",
      "術式を別装備へ転写",
      "カスタム欠片を生成",
      "魔石を錬成",
      "保存術式を解析",
      "複数術式を連携発動",
      "魔術装備を製造"
    };
    for (int i = 0; i < actions.length; i++) {
      String action = actions[i];
      button(
          labels[i],
          x + 12 + (i % 2) * (w / 2 - 8),
          y + 103 + (i / 2) * 30,
          w / 2 - 18,
          () -> {
            switch (action) {
              case "stone_transfer" -> navigate(View.TRANSFER);
              case "stone_alchemy" -> navigate(View.ALCHEMY);
              case "stone_manufacture" -> navigate(View.MANUFACTURE);
              default -> action(action, "", "");
            }
          });
    }
  }

  private void transfers() {
    int i = 0;
    for (var e : array(data, "items")) {
      var item = e.getAsJsonObject();
      String id = str(item, "instance");
      if (id.equals(instance)) continue;
      button(
          str(item, "name") + "へ選択術式を移す",
          x() + 12,
          y() + 103 + i++ * 27,
          pw() - 24,
          () -> {
            action("stone_transfer", "", id);
            navigate(View.STONE);
          });
    }
  }

  private void alchemy() {
    String[] kinds = {
      "SPELL",
      "CHARGED",
      "MANA",
      "CIRCUIT",
      "REACTIVE",
      "UNSTABLE",
      "BLANK",
      "ANCHOR",
      "AMPLIFIER",
      "RESONANCE",
      "MAINTENANCE",
      "SEAL"
    };
    int i = 0;
    for (String kind : kinds)
      button(
          kind + " — アメジスト×8 / ラピス×4 / 100MP",
          x() + 12,
          y() + 103 + i++ * 27,
          pw() - 24,
          () -> action("stone_alchemy", "", kind));
  }

  private void manufacture() {
    int i = 0;
    for (var gear : EquipmentDefinitions.all()) {
      if (gear.id().equals("PHILOSOPHERS_STONE")) continue;
      String kind = gear.id();
      button(
          gear.name() + " — アメジスト×8 / ネザライト×1 / 200MP",
          x() + 12,
          y() + 103 + i++ * 27,
          pw() - 24,
          () -> action("stone_manufacture", "", kind));
    }
  }

  private void pager(int total, Runnable previous, Runnable next) {
    boolean old = bodyBuilding;
    bodyBuilding = false;
    int bx = x() + pw() / 2 - 54, by = y() + ph() - 31;
    Button left = button("<", bx, by, 24, previous);
    left.active = pending == null && page > 0;
    Button right = button(">", bx + 84, by, 24, next);
    right.active = pending == null && page + 1 < total;
    bodyBuilding = old;
  }

  private static String number(JsonObject object, String key) {
    if (!object.has(key)) return "0";
    double v = object.get(key).getAsDouble();
    return v == (long) v
        ? Long.toString((long) v)
        : String.format(java.util.Locale.ROOT, "%.1f", v);
  }

  boolean accept(SpellForgeProtocol.Frame frame) {
    if (frame.type() == SpellForgeProtocol.Type.MAGIC_EQUIP_DATA) {
      data = JsonParser.parseString(frame.payload()).getAsJsonObject();
      if (data.has("detail")) instance = str(data.getAsJsonObject("detail"), "instance");
      pending = null;
      status = str(data, "message");
      rebuildWidgets();
      return true;
    }
    if (frame.type() == SpellForgeProtocol.Type.ERROR && frame.requestId().equals(pending)) {
      pending = null;
      status = frame.payload();
      rebuildWidgets();
      return true;
    }
    return false;
  }

  @Override
  public void tick() {
    if (pending != null && System.currentTimeMillis() - sentAt > 10000) {
      pending = null;
      status = "応答がありません。再読込してください";
      rebuildWidgets();
    }
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
    int x = x(), y = y(), w = pw(), h = ph();
    g.fill(0, 0, width, height, 0x65050D18);
    g.fill(x, y, x + w, y + h, PANEL);
    g.fill(x, y, x + w, y + 1, LINE);
    g.fill(x, y + h - 1, x + w, y + h, LINE);
    g.fill(x, y, x + 1, y + h, LINE);
    g.fill(x + w - 1, y, x + w, y + h, LINE);
    g.fill(x + 8, y + 8, x + w - 8, y + 36, INNER);
    text(
        g,
        "魔導装備 / "
            + switch (view) {
              case OVERVIEW -> "装着構成";
              case ITEMS -> "所持装備";
              case DETAIL -> "装備詳細";
              case CIRCUITS -> "術式登録";
              case SETTINGS -> "発動条件・設定";
              case STONES -> "魔石";
              case SETS -> "装備セット";
              case HISTORY -> "発動履歴";
              case ANALYSIS -> "構成検証";
              case STONE -> "賢者の石";
              case TRANSFER -> "術式転写";
              case ALCHEMY -> "魔石錬成";
              case MANUFACTURE -> "装備製造";
              case GIVE -> "装備譲渡";
            },
        x + 16,
        y + 17,
        w - 32,
        TEXT);
    String stats =
        data == null
            ? "読み込み中…"
            : "MP "
                + number(data, "mana")
                + " / "
                + number(data, "maxMana")
                + "   予約 "
                + number(data, "reserve")
                + "   防御 "
                + number(data, "armor")
                + (detail().has("runtimeCost") ? "   回路負荷 " + number(detail(), "runtimeCost") : "");
    text(g, stats, x + 12, y + 77, w - 24, ACCENT);
    if (view == View.OVERVIEW) {
      int leftW = Math.max(95, (w - 48) / 3),
          cx = x + leftW + 22,
          cw = Math.max(42, w - leftW * 2 - 44),
          cy = y + 100,
          ch = Math.max(60, h - 171);
      g.fill(cx, cy, cx + cw, cy + ch, INNER);
      if (minecraft.player != null)
        InventoryScreen.extractEntityInInventoryFollowsMouse(
            g,
            cx,
            cy,
            cx + cw,
            cy + ch,
            Math.max(22, Math.min(72, ch / 3)),
            .0625f,
            mx,
            my,
            minecraft.player);
      else text(g, "プレイヤー", cx + 4, cy + 20, cw - 8, MUTED);
    }
    if (view == View.DETAIL)
      text(
          g,
          str(detail(), "name")
              + "  術式 "
              + array(detail(), "bound").size()
              + "/"
              + str(detail(), "capacity")
              + "  魔石枠 "
              + str(detail(), "stoneCapacity"),
          x + 12,
          y + 89,
          w - 24,
          ACCENT);
    if (view == View.SETTINGS&&field!=null&&field.visible&&field.getY()-16>=y+98)
      text(
          g,
          EquipmentSettings.LABELS.getOrDefault(setting, setting),
          x + w / 2 + 6,
          field.getY()-16,
          w / 2 - 20,
          ACCENT);
    text(
        g,
        status.isBlank() ? "装備はインベントリ内の実物へリンクします。術式の変更後は再登録してください" : status,
        x + 12,
        y + h - 48,
        bodyBottom>y()+ph()-59?Math.max(60,w-200):w-24,
        MUTED);
    if (bodyBottom > y() + ph() - 59)
      text(g, "スクロールで続き / " + bodyScroll, x() + pw() - 180, y() + ph() - 48, 160, ACCENT);
    super.extractRenderState(g, mx, my, delta);
  }

  private void text(GuiGraphicsExtractor g, String text, int x, int y, int width, int color) {
    g.text(font, Component.literal(ForgeTheme.fit(font, text, width)), x, y, color, false);
  }

  @Override
  public boolean isPauseScreen() {
    return false;
  }

  @Override
  public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
    return MovementWhileEditing.consumes(event) || super.keyPressed(event);
  }

  @Override
  public void onClose() {
    minecraft.setScreen(parent);
  }
}
