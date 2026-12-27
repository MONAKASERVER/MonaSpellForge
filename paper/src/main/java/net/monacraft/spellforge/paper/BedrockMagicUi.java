package net.monacraft.spellforge.paper;

import com.google.gson.*;
import java.util.*;
import java.util.function.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.equipment.*;
import net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Bedrock native touch/controller forms with authoritative normal-spell selection and casting.
 */
final class BedrockMagicUi implements Listener, AutoCloseable {
  record Choice(String label, String icon, Runnable action) {
    Choice(String label, Runnable action) {
      this(label, "", action);
    }
  }

  private final Plugin plugin;
  private final Object api;
  private final BedrockFormCodec codec;
  private final MagicEquipmentService rig;
  private final SpellEquipmentService equipment;
  private final EditorGui legacy;
  private final BedrockFormGate gate = new BedrockFormGate();
  private BedrockCircuitUi editor;
  private DefaultSpellService spells;
  void spells(DefaultSpellService service){spells=service;}
  private BedrockSpellControls controls;
  void controls(BedrockSpellControls value){controls=value;}
  boolean formOpen(Player p){return gate.pending(p.getUniqueId(),System.currentTimeMillis());}
  boolean tapEnabled(Player p){return controls!=null&&controls.enabled(p);}
  void tapEnabled(Player p,boolean enabled){if(controls==null)throw new IllegalStateException("統合版の魔術操作を利用できません");controls.enabled(p,enabled);}
  void select(Player p){editor.activeSpells(p,0);}
  void castSelected(Player p){if(controls!=null)controls.castFromMenu(p);else{var result=spells.castActive(p,"RIGHT_CLICK");p.sendMessage(Component.text(result.message(),result.accepted()?NamedTextColor.AQUA:NamedTextColor.RED));}}
  private FragmentStorageService fragmentStorage;
  void fragmentStorage(FragmentStorageService service){fragmentStorage=service;}

  BedrockMagicUi(
      Plugin plugin, MagicEquipmentService rig, SpellEquipmentService equipment, EditorGui legacy)
      throws ReflectiveOperationException {
    this.plugin = plugin;
    this.rig = rig;
    this.equipment = equipment;
    this.legacy = legacy;
    Plugin floodgate = Bukkit.getPluginManager().getPlugin("floodgate");
    if (floodgate == null || !floodgate.isEnabled())
      throw new IllegalStateException("Floodgate is not enabled");
    ClassLoader loader = floodgate.getClass().getClassLoader();
    api =
        BedrockFormCodec.call(
            Class.forName("org.geysermc.floodgate.api.FloodgateApi", true, loader), "getInstance");
    if (api == null) throw new IllegalStateException("Floodgate API not ready");
    codec = new BedrockFormCodec(loader);
  }

  /** Dependency-injected native transport; used by the isolated form replay harness. */
  BedrockMagicUi(Plugin plugin,MagicEquipmentService rig,SpellEquipmentService equipment,EditorGui legacy,Object api,BedrockFormCodec codec){
    this.plugin=plugin;this.rig=rig;this.equipment=equipment;this.legacy=legacy;this.api=Objects.requireNonNull(api);this.codec=Objects.requireNonNull(codec);
  }

  void editor(BedrockCircuitUi value) {
    editor = value;
  }

  boolean isBedrock(Player p) {
    return plugin.getConfig().getBoolean("bedrock-ui.enabled", true)
        && Boolean.TRUE.equals(BedrockFormCodec.call(api, "isFloodgatePlayer", p.getUniqueId()));
  }

  private boolean allowed(Player p) {
    return p.isOnline() && p.hasPermission("monaspellforge.use") && isBedrock(p);
  }

  private void answer(Player p, BedrockFormGate.Ticket ticket, Runnable task) {
    Bukkit.getScheduler()
        .runTask(
            plugin,
            () -> {
              if (!gate.consume(ticket, System.currentTimeMillis()) || !allowed(p)) return;
              try {
                if(controls!=null)controls.afterForm(p);
                task.run();
              } catch (RuntimeException error) {
                p.sendMessage(
                    Component.text(
                        Objects.toString(error.getMessage(), "操作に失敗しました"), NamedTextColor.RED));
                show(
                    p,
                    "操作できませんでした",
                    Objects.toString(error.getMessage(), "操作に失敗しました"),
                    List.of(
                        new Choice("回路へ戻る", () -> editor.resume(p)),
                        new Choice("魔術メニューへ戻る", () -> root(p)),
                        new Choice("閉じる", () -> {})));
              }
            });
  }

  void show(Player p, String title, String content, List<Choice> choices) {
    showForm(p, title, content, choices, false);
  }

  boolean themed() {
    return plugin.getConfig().getBoolean("bedrock-ui.json-ui", true);
  }

  void workbench(Player p, String title, String content, List<Choice> choices) {
    if (choices.size() != BedrockCircuitWorkspace.BUTTONS)
      throw new IllegalArgumentException("Invalid workbench schema");
    showForm(p, title, content, choices, true);
  }

  private void showForm(
      Player p, String title, String content, List<Choice> choices, boolean board) {
    if (!allowed(p)) return;
    List<Choice> safe = List.copyOf(choices);
    var ticket = gate.open(p.getUniqueId(), System.currentTimeMillis());
    Object form =
        codec.simple(
            board
                ? BedrockUiProtocol.workbenchTitle(title, themed())
                : BedrockUiProtocol.title(title, themed()),
            content,
            safe.stream()
                .map(c ->
                    new BedrockFormCodec.Button(
                        c.label(),
                        c.icon().isEmpty() ? "" : "textures/monaspellforge/" + c.icon() + ".png"))
                .toList(),
            index -> answer(p, ticket, safe.get(index).action()),
            () -> answer(p, ticket, () -> {}));
    send(p, ticket, form);
  }

  void input(
      Player p, String title, List<BedrockFormCodec.Input> fields, Consumer<List<String>> submit) {
    if (!allowed(p)) return;
    var ticket = gate.open(p.getUniqueId(), System.currentTimeMillis());
    Object form =
        codec.input(
            BedrockUiProtocol.title(
                title, plugin.getConfig().getBoolean("bedrock-ui.json-ui", true)),
            fields,
            values -> answer(p, ticket, () -> submit.accept(values)),
            () -> answer(p, ticket, () -> {}));
    send(p, ticket, form);
  }

  private void send(Player p, BedrockFormGate.Ticket ticket, Object form) {
    p.closeInventory();
    if (!Boolean.TRUE.equals(BedrockFormCodec.call(api, "sendForm", p.getUniqueId(), form))) {
      gate.remove(p.getUniqueId());
      p.sendMessage(
          Component.text("統合版の画面を送信できませんでした。/msf select で再試行、/msf cast で選択中の魔術を発動できます", NamedTextColor.RED));
    }
  }

  void page(
      Player p, String title, String content, List<Choice> choices, int requested, Runnable back) {
    int count = 12,
        pages = Math.max(1, (choices.size() + count - 1) / count),
        page = Math.clamp(requested, 0, pages - 1);
    List<Choice> displayed =
        new ArrayList<>(
            choices.subList(
                Math.min(choices.size(), page * count),
                Math.min(choices.size(), (page + 1) * count)));
    if (page > 0)
      displayed.add(new Choice("前のページ", () -> page(p, title, content, choices, page - 1, back)));
    if (page + 1 < pages)
      displayed.add(new Choice("次のページ", () -> page(p, title, content, choices, page + 1, back)));
    displayed.add(new Choice("戻る", "back", back));
    show(p, title + " " + (page + 1) + "/" + pages, content, displayed);
  }

  boolean open(Player p) {
    if (!isBedrock(p)) return false;
    root(p);
    return true;
  }

  boolean detail(Player p, String id) {
    if (!isBedrock(p)) return false;
    equipment(p, id);
    return true;
  }

  boolean library(Player p) {
    if (!isBedrock(p)) return false;
    editor.library(p, 0);
    return true;
  }

  boolean circuit(Player p, Circuit c) {
    if (!isBedrock(p)) return false;
    editor.open(p, c);
    return true;
  }

  boolean picker(Player p, String id, boolean support) {
    if (!isBedrock(p)) return false;
    if (support) {
      support(p, id);
      return true;
    }
    chooseSpell(p, id);
    return true;
  }

  void fragmentInfo(Player p,FragmentDefinition definition,int level){show(p,"欠片の詳細",String.join("\n\n",net.monacraft.spellforge.catalog.FragmentDetails.lines(definition,level,true)),List.of(new Choice("編集中の回路へ",()->editor.resume(p)),new Choice("魔術メニューへ",()->root(p)),new Choice("閉じる",()->{})));}

  void root(Player p) {
    show(p,"魔術メニュー","空手で素早く2回しゃがむ → 魔術を選ぶ → 空手のタップ・攻撃で発動。\n使用操作に対応する端末では使用ボタンでも発動できます。",
      List.of(new Choice("有効な魔術を選択","spell",()->editor.activeSpells(p,0)),
       new Choice("選択した魔術を発動","spell",()->castSelected(p)),
       new Choice("空手のタップ発動: "+(tapEnabled(p)?"ON":"OFF"),()->{tapEnabled(p,!tapEnabled(p));root(p);}),
       new Choice("操作案内",()->help(p)),
       new Choice("魔術の作成・編集","edit",()->editor.library(p,0)),
       new Choice("手持ちの欠片を登録","spell",()->{fragmentStorage.register(p,org.bukkit.inventory.EquipmentSlot.HAND,true);root(p);}),
       new Choice("旧装備の登録術式・記録を確認",()->rig.recovery(p,false)),
       new Choice("旧装備の蓄積MPを回収",()->rig.recovery(p,true)),new Choice("閉じる",()->{})));
  }

  private String act(
      Player p, long revision, String action, String id, String key, String value, String slot) {
    JsonObject request = rig.request(p, action, id, key, value, slot);
    request.addProperty("revision", revision);
    return rig.action(p, request);
  }

  private void slots(Player p) {
    List<Choice> choices = new ArrayList<>();
    for (Slot slot : Slot.values()) {
      var item = rig.linked(p, slot);
      choices.add(
          new Choice(
              slot.label + ": " + (item == null ? "未装着" : item.name()),
              "equipment",
              () -> {
                List<Choice> actions = new ArrayList<>();
                if (item != null)
                  actions.add(new Choice("装備の詳細", () -> equipment(p, item.instance())));
                actions.add(new Choice("別の装備を装着", () -> items(p, slot)));
                long revision = rig.record(p).revision();
                actions.add(
                    new Choice(
                        "装着リンクを解除",
                        () -> {
                          act(p, revision, "unequip", "", "", "", slot.name());
                          slots(p);
                        }));
                actions.add(new Choice("戻る", () -> slots(p)));
                show(p, slot.label, "実物は通常インベントリ内に残ります。", actions);
              }));
    }
    choices.add(new Choice("戻る", "back", () -> root(p)));
    show(p, "装着構成", "防具・指輪・補助装備を個体IDでリンクします。", choices);
  }

  private void items(Player p, Slot slot) {
    long revision = rig.record(p).revision();
    List<Choice> choices = new ArrayList<>();
    for (var item : rig.owned(p)) {
      if (slot != null && !slot.accepts(item.kind())) continue;
      choices.add(
          new Choice(
              item.name() + "\n" + EquipmentDefinitions.get(item.kind()).role(),
              "equipment",
              () -> {
                if (slot != null) act(p, revision, "equip", item.instance(), "", "", slot.name());
                equipment(p, item.instance());
              }));
    }
    page(p, "所持装備", "自分が所持する署名済みの実物だけ表示します。", choices, 0, () -> root(p));
  }

  private void equipment(Player p, String id) {
    var item = rig.find(p, id);
    if (item == null) throw new IllegalArgumentException("装備を所持していません");
    rig.selectInstance(p, id);
    JsonObject data = rig.snapshot(p, id, 0, "");
    var detail = data.getAsJsonObject("detail");
    long revision = data.get("revision").getAsLong();
    List<Choice> actions = new ArrayList<>();
    actions.add(new Choice("術式を選択", "spell", () -> chooseSpell(p, id)));
    actions.add(new Choice("術式を登録・更新", "edit", () -> circuits(p, id, 0)));
    int index = 0;
    for (var value : detail.getAsJsonArray("bound")) {
      var bound = value.getAsJsonObject();
      String circuit = bound.get("id").getAsString();
      int slot = index++;
      actions.add(
          new Choice(
              (slot + 1) + ". " + bound.get("name").getAsString(),
              () ->
                  show(
                      p,
                      "術式操作",
                      bound.get("name").getAsString(),
                      List.of(
                          new Choice(
                              "選択してゲームへ戻る", () -> act(p, revision, "select", id, "", circuit, "")),
                          new Choice("回路を編集", () -> rig.edit(p, circuit)),
                          new Choice(
                              "登録解除",
                              () -> {
                                act(p, revision, "remove", id, "", circuit, "");
                                equipment(p, id);
                              }),
                          new Choice("戻る", () -> equipment(p, id))))));
    }
    actions.add(new Choice("発動条件・設定", "settings", () -> settings(p, id)));
    actions.add(new Choice("魔石・蓄積MP・帰還地点", "stone", () -> stones(p, id)));
    if (item.kind().equals("PHILOSOPHERS_STONE"))
      actions.add(new Choice("賢者の石の固有機能", "stone", () -> philosopher(p, id)));
    if (item.kind().equals("SCEPTER")) actions.add(new Choice("支援する味方を選択", () -> support(p, id)));
    actions.add(new Choice("所有権を譲渡", () -> recipients(p, id)));
    actions.add(new Choice("魔術メニューへ戻る", "back", () -> root(p)));
    String content =
        item.name()
            + "\n術式 "
            + item.slots().size()
            + "/"
            + item.capacity()
            + " / 魔石 "
            + detail.get("stoneCapacity")
            + "\n合計基礎MP "
            + detail.get("manaCost")
            + " / 負荷 "
            + detail.get("runtimeCost");
    for (var issue : detail.getAsJsonArray("issues")) content += "\n" + issue.getAsString();
    show(p, "装備詳細", content, actions);
  }

  private void heldSpells(Player p) {
    for (var item : rig.owned(p))
      if (item.item().equals(p.getInventory().getItemInMainHand())) {
        chooseSpell(p, item.instance());
        return;
      }
    show(
        p,
        "術式選択",
        "先に魔術装備をメインハンドへ持ってください。",
        List.of(new Choice("装備一覧", () -> items(p, null)), new Choice("戻る", () -> root(p))));
  }

  private void chooseSpell(Player p, String id) {
    var item = rig.find(p, id);
    if (item == null) throw new IllegalArgumentException("装備がありません");
    long revision = rig.record(p).revision();
    List<Choice> choices = new ArrayList<>();
    int selected = equipment.selectedOwnedIndex(p, id), i = 0;
    for (String entry : item.slots()) {
      String uuid = entry.split("@", 2)[0];
      choices.add(
          new Choice(
              (i++ == selected ? "▶ " : "") + equipment.ownedCircuitName(entry),
              "spell",
              () -> act(p, revision, "select", id, "", uuid, "")));
    }
    choices.add(new Choice("装備の詳細", "equipment", () -> equipment(p, id)));
    choices.add(new Choice("閉じる", () -> {}));
    show(p, "術式選択", item.name() + "\n選ぶと画面を閉じ、ゲームへ戻ります。", choices);
  }

  private void circuits(Player p, String id, int page) {
    var data = rig.snapshot(p, id, page, 12, "");
    long revision = data.get("revision").getAsLong();
    List<Choice> choices = new ArrayList<>();
    for (var value : data.getAsJsonArray("circuits")) {
      var c = value.getAsJsonObject();
      String uuid = c.get("id").getAsString();
      choices.add(
          new Choice(
              c.get("name").getAsString(),
              "spell",
              () -> {
                act(p, revision, "bind", id, "", uuid, "");
                equipment(p, id);
              }));
    }
    int current = data.get("page").getAsInt(), pages = data.get("pages").getAsInt();
    if (current > 0) choices.add(new Choice("前へ", () -> circuits(p, id, current - 1)));
    if (current + 1 < pages) choices.add(new Choice("次へ", () -> circuits(p, id, current + 1)));
    choices.add(new Choice("戻る", () -> equipment(p, id)));
    show(p, "術式登録 " + (current + 1) + "/" + pages, "回路を編集した後は登録を更新してください。", choices);
  }

  private void settings(Player p, String id) {
    var item = rig.find(p, id);
    if (item == null) throw new IllegalArgumentException("装備がありません");
    List<Choice> choices = new ArrayList<>();
    for (var entry :
        EquipmentSettings.LABELS.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
      String key = entry.getKey();
      choices.add(
          new Choice(
              entry.getValue() + ": " + rig.settings(p, id).text(key, "既定"),
              "settings",
              () -> setting(p, id, key)));
    }
    for (int i = 0; i < item.capacity(); i++) {
      String key = "trigger." + i;
      choices.add(new Choice("術式 " + (i + 1) + " の発動条件", () -> setting(p, id, key)));
    }
    page(p, "装備設定", "設定する項目を選択してください。", choices, 0, () -> equipment(p, id));
  }

  private void setting(Player p, String id, String key) {
    var item = rig.find(p, id);
    if (item == null) throw new IllegalArgumentException("装備がありません");
    long revision = rig.record(p).revision();
    String current = rig.settings(p, id).text(key, defaultSetting(key));
    List<String> options =
        key.startsWith("trigger.")
            ? EquipmentDefinitions.get(item.kind()).triggers().stream().sorted().toList()
            : Set.of("enabled", "consumable", "through_walls", "transfer", "resonance")
                    .contains(key)
                ? List.of("true", "false")
                : key.equals("mode")
                    ? List.of(
                        "DEFAULT",
                        "ATTACK",
                        "SUPPORT",
                        "OWNER",
                        "ALLY",
                        "ENEMY",
                        "ORBIT",
                        "PLACED",
                        "SUPPLIED",
                        "BUFFERED",
                        "RIGHT",
                        "HIT",
                        "DELAY",
                        "RECORD",
                        "REFLECT")
                    : List.of();
    if (!options.isEmpty()) {
      page(
          p,
          EquipmentSettings.LABELS.getOrDefault(key, key),
          "現在: " + current,
          options.stream()
              .map(value ->
                  new Choice(
                      value,
                      () -> {
                        act(p, revision, "configure", id, key, value, "");
                        settings(p, id);
                      }))
              .toList(),
          0,
          () -> settings(p, id));
      return;
    }
    input(
        p,
        EquipmentSettings.LABELS.getOrDefault(key, key),
        List.of(new BedrockFormCodec.Input(key, "設定値", current)),
        values -> {
          act(p, revision, "configure", id, key, values.getFirst(), "");
          settings(p, id);
        });
  }

  private static String defaultSetting(String key) {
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
      case "buffer" -> "1000";
      case "durability" -> "100";
      case "mode" -> "DEFAULT";
      case "chain" -> "1,2";
      default -> "0";
    };
  }

  private void stones(Player p, String id) {
    var data = rig.snapshot(p, id, 0, "");
    long revision = data.get("revision").getAsLong();
    List<Choice> choices = new ArrayList<>();
    for (var value : data.getAsJsonObject("detail").getAsJsonArray("stoneSlots")) {
      var s = value.getAsJsonObject();
      String index = s.get("slot").getAsString();
      choices.add(
          new Choice(
              "枠 " + (Integer.parseInt(index) + 1) + ": " + s.get("name").getAsString(),
              "stone",
              () -> {
                List<Choice> candidates = new ArrayList<>();
                for (var v : data.getAsJsonArray("stones")) {
                  var stone = v.getAsJsonObject();
                  String uuid = stone.get("instance").getAsString();
                  candidates.add(
                      new Choice(
                          stone.get("name").getAsString() + " / 残量 " + stone.get("uses"),
                          () -> {
                            act(p, revision, "socket", id, index, uuid, "");
                            stones(p, id);
                          }));
                }
                candidates.add(
                    new Choice(
                        "この枠から解除",
                        () -> {
                          act(p, revision, "socket", id, index, "", "");
                          stones(p, id);
                        }));
                page(p, "装着する魔石", "署名済みの所持魔石を選択します。", candidates, 0, () -> stones(p, id));
              }));
    }
    String kind = data.getAsJsonObject("detail").get("kind").getAsString();
    if (Set.of("TOTEM", "ORB", "RITUAL_TABLET", "SPELLCASTER").contains(kind))
      choices.add(
          new Choice(
              "100MPを蓄積 / 現在 " + data.getAsJsonObject("detail").get("energy"),
              () -> {
                act(p, revision, "charge_buffer", id, "", "", "");
                stones(p, id);
              }));
    if (Set.of("BRACELET", "BOOTS", "COMPASS").contains(kind)) {
      choices.add(
          new Choice(
              "現在位置を記録",
              () -> {
                act(p, revision, "anchor_record", id, "", "", "");
                stones(p, id);
              }));
      choices.add(new Choice("記録地点へ帰還", () -> act(p, revision, "anchor_return", id, "", "", "")));
    }
    choices.add(new Choice("戻る", () -> equipment(p, id)));
    show(p, "魔石", "実物はインベントリ内に保持します。", choices);
  }

  private void philosopher(Player p, String id) {
    long revision = rig.record(p).revision();
    List<Choice> choices = new ArrayList<>();
    for (var entry :
        Map.of(
                "deposit",
                "100MPを貯蔵",
                "withdraw",
                "100MPを取り出す",
                "element",
                "属性を変換・検証",
                "stone_create_fragment",
                "選択術式から欠片創造",
                "stone_chain",
                "術式連携を発動")
            .entrySet()) {
      String action = entry.getKey();
      choices.add(
          new Choice(
              entry.getValue(),
              "stone",
              () -> {
                act(p, revision, action, id, "", "", "");
                equipment(p, id);
              }));
    }
    choices.add(
        new Choice(
            "選択術式を別の装備へ移す",
            () -> {
              List<Choice> targets = new ArrayList<>();
              for (var item : rig.owned(p))
                if (!item.instance().equals(id))
                  targets.add(
                      new Choice(
                          item.name(),
                          () -> {
                            act(p, revision, "stone_transfer", id, "", item.instance(), "");
                            equipment(p, id);
                          }));
              page(p, "転写先", "石から選択中の術式を移動します。", targets, 0, () -> philosopher(p, id));
            }));
    choices.add(
        new Choice(
            "魔石を錬成",
            () ->
                page(
                    p,
                    "魔石錬成",
                    "アメジスト×8 / ラピス×4 / 100MP",
                    Arrays.stream(NeutralMagicStoneService.StoneKind.values())
                        .map(kind ->
                            new Choice(
                                kind.name(),
                                () -> {
                                  act(p, revision, "stone_alchemy", id, "", kind.name(), "");
                                  equipment(p, id);
                                }))
                        .toList(),
                    0,
                    () -> philosopher(p, id))));
    choices.add(
        new Choice(
            "魔術装備を製造",
            () ->
                page(
                    p,
                    "装備製造",
                    "アメジスト×8 / ネザライト×1 / 200MP",
                    EquipmentDefinitions.all().stream()
                        .filter(d -> !d.id().equals("PHILOSOPHERS_STONE"))
                        .map(d ->
                            new Choice(
                                d.name(),
                                () -> {
                                  act(p, revision, "stone_manufacture", id, "", d.id(), "");
                                  equipment(p, id);
                                }))
                        .toList(),
                    0,
                    () -> philosopher(p, id))));
    choices.add(new Choice("戻る", () -> equipment(p, id)));
    show(p, "賢者の石", "段階による機能制限と素材・MPを確認します。", choices);
  }

  private void reserve(Player p) {
    long revision = rig.record(p).revision();
    input(
        p,
        "予約MP",
        List.of(
            new BedrockFormCodec.Input("緊急回復用に残すMP", "0～1000000", Double.toString(rig.reserve(p)))),
        values -> {
          act(p, revision, "reserve", "", "", values.getFirst(), "");
          root(p);
        });
  }

  private void sets(Player p) {
    long revision = rig.record(p).revision();
    List<Choice> choices = new ArrayList<>();
    choices.add(
        new Choice(
            "現在の構成を保存",
            "save",
            () ->
                input(
                    p,
                    "セット保存",
                    List.of(new BedrockFormCodec.Input("名前", "1～24文字", "探索")),
                    values -> {
                      act(p, revision, "save_set", "", "", values.getFirst(), "");
                      sets(p);
                    })));
    for (String name : rig.state(p).sets().keySet())
      choices.add(
          new Choice(
              name,
              () ->
                  show(
                      p,
                      "装備セット",
                      name,
                      List.of(
                          new Choice(
                              "適用",
                              () -> {
                                act(p, revision, "load_set", "", "", name, "");
                                root(p);
                              }),
                          new Choice(
                              "削除",
                              () -> {
                                act(p, revision, "delete_set", "", "", name, "");
                                sets(p);
                              }),
                          new Choice("戻る", () -> sets(p))))));
    choices.add(new Choice("戻る", () -> root(p)));
    show(p, "装備セット", "装備の個体IDの組み合わせを保存します。", choices);
  }

  private void history(Player p) {
    List<Choice> choices = new ArrayList<>();
    for (var event : rig.history(p))
      choices.add(
          new Choice(
              event.equipment() + " / " + event.spell(),
              () ->
                  show(
                      p,
                      "発動履歴",
                      event.trigger() + "\n消費MP: " + event.mana() + "\n結果: " + event.result(),
                      List.of(new Choice("戻る", () -> history(p))))));
    String warnings = "";
    for (var value : rig.snapshot(p, "", 0, "").getAsJsonArray("warnings"))
      warnings += value.getAsString() + "\n";
    page(p, "履歴・競合", warnings.isEmpty() ? "同一条件の競合はありません。" : warnings, choices, 0, () -> root(p));
  }

  private void recipients(Player p, String id) {
    long revision = rig.record(p).revision();
    List<Choice> choices = new ArrayList<>();
    for (Player target : Bukkit.getOnlinePlayers())
      if (target != p)
        choices.add(
            new Choice(
                target.getName(),
                () ->
                    show(
                        p,
                        "譲渡の確認",
                        target.getName() + "へ実物と所有権を渡しますか？\n登録術式の解除と transfer=true が必要です。",
                        List.of(
                            new Choice(
                                "譲渡する",
                                () -> {
                                  act(p, revision, "give_equipment", id, "", target.getName(), "");
                                  root(p);
                                }),
                            new Choice("やめる", () -> equipment(p, id))))));
    page(p, "譲渡先", "相手の空き枠も確認します。", choices, 0, () -> equipment(p, id));
  }

  private void support(Player p, String id) {
    List<Choice> choices = new ArrayList<>();
    for (Player target : Bukkit.getOnlinePlayers())
      if (target.getWorld().equals(p.getWorld())
          && (target == p || DefaultSpellService.allied(p, target)))
        choices.add(
            new Choice(
                target.getName() + " / HP " + Math.round(target.getHealth()),
                () -> {
                  rig.selectSupport(p, id, target.getUniqueId());
                }));
    page(p, "支援対象", "同じワールドの味方を選択します。", choices, 0, () -> equipment(p, id));
  }

  private void help(Player p) {
    show(
        p,
        "操作案内",
        "PE: ボタンをタップして選択・決定。Switch: 方向キーで選び決定ボタン。\n\n"
            + "空手で素早く2回しゃがむと選択画面。8件ずつ4ページ、最大32件です。\n魔術を選ぶとタップ発動がONになり、空手のタップ・攻撃操作で発動できます。採掘操作では発動しません。\n\n"
            + "誤発動を避けたい場合はメニューでタップ発動をOFFにしてください。画面の発動ボタン、または /msf cast は引き続き使用できます。\n\n"
            + "回路はマス・ノード・ポートを順に選択して編集します。自由なPCウィンドウやVR操作はありません。",
        List.of(new Choice("魔術を編集", () -> editor.library(p, 0)), new Choice("戻る", () -> root(p))));
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    gate.remove(e.getPlayer().getUniqueId());
    if (editor != null) editor.quit(e.getPlayer().getUniqueId());
  }

  @Override
  public void close() {
    gate.clear();
    if (controls != null) controls.close();
    if (editor != null) editor.close();
  }
}
