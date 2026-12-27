package net.monacraft.spellforge.paper;

import java.util.*;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.entity.Player;

/** Tap-based editor; saving shares the signed-fragment ledger and revision checks with Java. */
final class BedrockCircuitUi implements AutoCloseable {
  private final BedrockMagicUi ui;
  private final CircuitService circuits;
  private final DefaultFragmentService fragments;
  private final SpellDatabase database;
  private final CircuitEmbeddingService embedding;
  private final Map<UUID, BedrockCircuitWorkspace> drafts = new HashMap<>();

  BedrockCircuitUi(
      BedrockMagicUi ui,
      CircuitService circuits,
      DefaultFragmentService fragments,
      SpellDatabase database,
      CircuitEmbeddingService embedding) {
    this.ui = ui;
    this.circuits = circuits;
    this.fragments = fragments;
    this.database = database;
    this.embedding = embedding;
  }

  void library(Player p, int page) {
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    list.add(new BedrockMagicUi.Choice("有効な魔術を選択・発動","spell",()->activeSpells(p,0)));
    list.add(
        new BedrockMagicUi.Choice(
            "新しい魔術", "edit", () -> switchDraft(p, Circuit.empty(p.getUniqueId()))));
    if (drafts.containsKey(p.getUniqueId()))
      list.add(new BedrockMagicUi.Choice("編集中の魔術へ戻る", () -> render(p)));
    if (drafts.containsKey(p.getUniqueId()))
      list.add(new BedrockMagicUi.Choice("編集中の回路を管理", () -> manage(p)));
    var enabled=circuits.getActiveCircuits(p.getUniqueId()).stream().map(Circuit::circuitId).collect(java.util.stream.Collectors.toSet());
    for (var c : circuits.getCircuits(p.getUniqueId()))
      list.add(
          new BedrockMagicUi.Choice(
              (enabled.contains(c.circuitId())?"● 有効 ":"")+c.name() + " / rev " + c.revision(), "spell", () -> switchDraft(p, c)));
    ui.page(p, "魔術一覧", "有効な魔術 "+enabled.size()+"/32。保存前の変更は退出時に破棄されます。", list, page, () -> ui.root(p));
  }

  void activeSpells(Player p,int requested){
    var active=circuits.getActiveCircuits(p.getUniqueId());
    var chosen=database.activeCircuit(p.getUniqueId()).orElse(null);
    var page=BedrockSpellPage.of(active,chosen==null?null:chosen.circuitId(),requested);
    var choices=new ArrayList<BedrockMagicUi.Choice>();
    for(var entry:page.entries())choices.add(new BedrockMagicUi.Choice((entry.selected()?"● ":"")+entry.number()+". "+entry.name(),"spell",()->{
      if(!database.selectCircuit(p.getUniqueId(),entry.circuitId()))throw new IllegalArgumentException("この魔術は無効化・削除されました。もう一度選択してください");
      ui.tapEnabled(p,true);
      p.sendMessage(net.kyori.adventure.text.Component.text("選択魔術: "+entry.name()+"。空手のタップ・攻撃で発動 / 2回しゃがみで変更 / /msf touch off でタップ発動OFF",net.kyori.adventure.text.format.NamedTextColor.AQUA));
    }));
    for(int i=0;i<4;i++){final int target=i;choices.add(new BedrockMagicUi.Choice((page.page()==i?"● ":"")+"ページ "+(i+1),()->activeSpells(p,target)));}
    choices.add(new BedrockMagicUi.Choice("選択中を発動"+(chosen==null?"":": "+chosen.name()),"spell",()->ui.castSelected(p)));
    choices.add(new BedrockMagicUi.Choice("空手のタップ発動: "+(ui.tapEnabled(p)?"ON":"OFF"),()->{ui.tapEnabled(p,!ui.tapEnabled(p));activeSpells(p,page.page());}));
    choices.add(new BedrockMagicUi.Choice("魔術メニュー",()->ui.root(p)));
    choices.add(new BedrockMagicUi.Choice("閉じる",()->{}));
    String content="有効な魔術 "+page.total()+"/32 / "+(page.page()+1)+"ページ（各8件）\n選択中: "+(chosen==null?"なし":chosen.name())+"\n選ぶと画面が閉じ、空手のタップ発動がONになります。自動トリガーは有効な全回路が対象です。";
    if(page.entries().isEmpty())content+="\nこのページには魔術がありません。作成・保存して有効化してください。";
    ui.show(p,"魔術選択 "+(page.page()+1)+"/4",content,choices);
  }

  void open(Player p, Circuit c) {
    if (!c.ownerId().equals(p.getUniqueId())) throw new IllegalArgumentException("自分の回路を選んでください");
    switchDraft(p, c);
  }

  void resume(Player p) {
    if (drafts.containsKey(p.getUniqueId())) render(p);
    else library(p, 0);
  }

  private void manage(Player p) {
    var c = draft(p);
    ui.show(
        p,
        "回路の管理",
        c.name(),
        List.of(
            new BedrockMagicUi.Choice(
                "保存済みデータから読み直す",
                () ->
                    ui.show(
                        p,
                        "再読込の確認",
                        "保存前の変更と履歴を破棄しますか？",
                        List.of(
                            new BedrockMagicUi.Choice(
                                "読み直す",
                                () -> {
                                  var saved =
                                      circuits
                                          .getCircuit(c.circuitId())
                                          .filter(x -> x.ownerId().equals(p.getUniqueId()))
                                          .orElseThrow(
                                              () -> new IllegalArgumentException("保存済みの回路がありません"));
                                  drafts.put(p.getUniqueId(), new BedrockCircuitWorkspace(saved));
                                  render(p);
                                }),
                            new BedrockMagicUi.Choice("やめる", () -> render(p))))),
            new BedrockMagicUi.Choice(
                "有効・無効を切り替える",
                () -> {
                  boolean active =
                      circuits.getActiveCircuits(p.getUniqueId()).stream().anyMatch(enabled -> enabled.circuitId().equals(c.circuitId()));
                  if (!(circuits instanceof DefaultCircuitService service ? service.setActive(c.circuitId(),p.getUniqueId(),!active,p.isOp()) : circuits.setActive(c.circuitId(), p.getUniqueId(), !active)))
                    throw new IllegalArgumentException("有効な回路を保存してください。有効化は最大32件です");
                  render(p);
                }),
            new BedrockMagicUi.Choice(
                "回路を削除",
                () ->
                    ui.show(
                        p,
                        "完全削除",
                        c.name() + "を削除しますか？埋め込んだ欠片も失われます。回収する場合は先に全マスから外して保存してください。",
                        List.of(
                            new BedrockMagicUi.Choice(
                                "削除する",
                                () -> {
                                  circuits.delete(c.circuitId(), p.getUniqueId());
                                  drafts.remove(p.getUniqueId());
                                  library(p, 0);
                                }),
                            new BedrockMagicUi.Choice("やめる", () -> render(p))))),
            new BedrockMagicUi.Choice("回路へ戻る", () -> render(p))));
  }

  private void switchDraft(Player p, Circuit c) {
    var old = drafts.get(p.getUniqueId());
    if (old != null && !old.circuit().circuitId().equals(c.circuitId()) && old.dirty()) {
      ui.show(
          p,
          "編集を切り替える",
          "保存前の変更を破棄しますか？",
          List.of(
              new BedrockMagicUi.Choice(
                  "破棄して開く",
                  () -> {
                    drafts.put(p.getUniqueId(), new BedrockCircuitWorkspace(c));
                    render(p);
                  }),
              new BedrockMagicUi.Choice("編集を続ける", () -> render(p))));
      return;
    }
    if (old == null || !old.circuit().circuitId().equals(c.circuitId()))
      drafts.put(p.getUniqueId(), new BedrockCircuitWorkspace(c));
    render(p);
  }

  private BedrockCircuitWorkspace state(Player p) {
    var value = drafts.get(p.getUniqueId());
    if (value == null) throw new IllegalStateException("魔術一覧から開き直してください");
    return value;
  }

  private Circuit draft(Player p) {
    return state(p).circuit();
  }

  private void update(Player p, Circuit c) {
    state(p).change(c);
  }

  private static String name(CircuitNode n) {
    return FragmentPresentation.get(n.fragmentId()).plainName() + " Lv." + n.level();
  }

  private void render(Player p) {
    var w = state(p);
    var c = w.circuit();
    var selected = w.selected();
    List<BedrockMagicUi.Choice> buttons = new ArrayList<>();
    for (int slot = 0; slot < 25; slot++) {
      int cell = slot;
      var n = c.nodes().stream().filter(x -> x.slotIndex() == cell).findFirst().orElse(null);
      String label =
          (slot + 1)
              + " "
              + (n == null ? "空き" : "Lv" + n.level())
              + "\n"
              + (n == null ? "＋" : shortName(n));
      String icon =
          "node_"
              + (n == null
                  ? "empty"
                  : fragments
                      .getDefinition(n.fragmentId())
                      .category()
                      .name()
                      .toLowerCase(Locale.ROOT))
              + (n != null && n.nodeId().equals(w.selected) ? "_selected" : "");
      buttons.add(new BedrockMagicUi.Choice(label, icon, () -> cell(p, cell)));
    }
    buttons.add(
        new BedrockMagicUi.Choice(
            ui.themed()
                ? BedrockCircuitWorkspace.wires(c, fragments::getDefinition, w.selected)
                : "配線図はJSON UI表示で利用できます",
            () -> render(p)));
    String inspect =
        selected == null
            ? "マスを選択してください"
            : name(selected)
                + "\n"
                + selected.fragmentId()
                + "\n"
                + FragmentPresentation.get(selected.fragmentId()).description();
    if (selected != null) {
      for (var port : fragments.getDefinition(selected.fragmentId()).ports())
        inspect +=
            "\n"
                + (port.direction() == Direction.OUTPUT ? "出力 " : "入力 ")
                + port.id()
                + ": "
                + port.type();
      for (var entry : selected.parameters().entrySet())
        inspect += "\n" + entry.getKey() + " = " + entry.getValue();
    }
    buttons.add(
        new BedrockMagicUi.Choice(
            inspect,
            () -> {
              if (state(p).selected() != null) node(p, state(p).selected());
              else render(p);
            }));
    buttons.add(new BedrockMagicUi.Choice("追加", "edit", () -> palette(p, w.cursor)));
    buttons.add(
        new BedrockMagicUi.Choice(
            w.moving ? "移動中止" : "移動",
            () -> {
              requireNode(p);
              w.output = null;
              w.moving = !w.moving;
              render(p);
            }));
    buttons.add(
        new BedrockMagicUi.Choice(
            w.output != null ? "接続中止" : "接続",
            "connect",
            () -> {
              if (w.output != null) {
                w.cancel();
                render(p);
              } else outputs(p, requireNode(p));
            }));
    buttons.add(new BedrockMagicUi.Choice("詳細", "settings", () -> node(p, requireNode(p))));
    buttons.add(
        new BedrockMagicUi.Choice(
            "外す",
            () -> {
              requireNode(p);
              w.removeSelected();
              render(p);
            }));
    buttons.add(
        new BedrockMagicUi.Choice(
            "戻す " + w.undoCount(),
            () -> {
              w.undo();
              render(p);
            }));
    buttons.add(
        new BedrockMagicUi.Choice(
            "やり直す " + w.redoCount(),
            () -> {
              w.redo();
              render(p);
            }));
    buttons.add(new BedrockMagicUi.Choice("命名", () -> rename(p)));
    buttons.add(new BedrockMagicUi.Choice("検証", "warning", () -> validate(p)));
    buttons.add(new BedrockMagicUi.Choice(w.dirty() ? "保存 *" : "保存", "save", () -> save(p)));
    buttons.add(new BedrockMagicUi.Choice("配線解除", "connect", () -> edges(p)));
    buttons.add(new BedrockMagicUi.Choice("その他", "back", () -> workspaceMenu(p)));
    String summary =
        BedrockCircuitPresentation.summary(c, w.dirty(), selected, w.moving, w.output != null);
    if (w.listMode || !ui.themed()) {
      var nativeButtons = new ArrayList<BedrockMagicUi.Choice>();
      for (int index : BedrockCircuitPresentation.listIndexes())
        nativeButtons.add(buttons.get(index));
      ui.page(p, c.name() + " / 一覧操作", summary, nativeButtons, 0, () -> workspaceMenu(p));
    } else ui.workbench(p, c.name(), summary, buttons);
  }

  private void workspaceMenu(Player p) {
    var w = state(p);
    ui.show(
        p,
        "工房メニュー",
        "画面が小さい場合は一覧操作を選べます。編集中の回路と履歴は維持します。",
        List.of(
            new BedrockMagicUi.Choice(
                w.listMode ? "盤面操作へ切り替え" : "一覧操作へ切り替え",
                () -> {
                  w.listMode = !w.listMode;
                  w.cancel();
                  render(p);
                }),
            new BedrockMagicUi.Choice(
                "操作方法",
                () ->
                    ui.show(
                        p,
                        "工房の操作",
                        "空きマスを選択すると欠片を配置できます。\n"
                            + "配置済みノードを選択すると、接続・設定・移動のメニューを開きます。\n"
                            + "移動中は移動先、接続中は相手のノードを選んでください。\n"
                            + "変更後は保存してください。\n"
                            + "その他から、盤面と一覧操作を切り替えられます。",
                        List.of(new BedrockMagicUi.Choice("工房へ戻る", () -> render(p))))),
            new BedrockMagicUi.Choice("魔術一覧へ", () -> library(p, 0)),
            new BedrockMagicUi.Choice("回路へ戻る", () -> render(p))));
  }

  private static String shortName(CircuitNode n) {
    String text = FragmentPresentation.get(n.fragmentId()).plainName();
    int end = text.indexOf('《');
    if (end > 0) text = text.substring(0, end);
    return text.codePointCount(0, text.length()) > 5
        ? text.substring(0, text.offsetByCodePoints(0, 5))
        : text;
  }

  private CircuitNode requireNode(Player p) {
    var n = state(p).selected();
    if (n == null) throw new IllegalArgumentException("先にノードを選択してください");
    return n;
  }

  private void cell(Player p, int slot) {
    var w = state(p);
    var n = draft(p).nodes().stream().filter(x -> x.slotIndex() == slot).findFirst().orElse(null);
    if (w.moving) {
      w.move(slot);
      w.cursor = slot;
      render(p);
      return;
    }
    if (w.output != null) {
      if (n == null) throw new IllegalArgumentException("接続先のノードを選択してください");
      var source = requireNode(p);
      var out = fragments.getDefinition(source.fragmentId()).port(w.output);
      List<BedrockMagicUi.Choice> list = new ArrayList<>();
      for (var in : fragments.getDefinition(n.fragmentId()).ports())
        if (in.direction() == Direction.INPUT && in.type() == out.type())
          list.add(
              new BedrockMagicUi.Choice(
                  in.id() + " / " + in.type(),
                  () -> {
                    w.connect(
                        source.nodeId(), out.id(), n.nodeId(), in.id(), fragments::getDefinition);
                    render(p);
                  }));
      ui.page(p, "入力端子を選択", name(n), list, 0, () -> render(p));
      return;
    }
    w.cursor = slot;
    w.selected = n == null ? null : n.nodeId();
    if (n == null) palette(p, slot);
    else node(p, n);
  }

  private void rename(Player p) {
    var c = draft(p);
    ui.input(
        p,
        "魔術の命名",
        List.of(new BedrockFormCodec.Input("名前", "1～64文字", c.name())),
        values -> {
          String name = values.getFirst().trim();
          if (name.isEmpty()
              || name.length() > 64
              || name.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("名前は1～64文字です");
          update(
              p,
              new Circuit(
                  c.circuitId(),
                  c.ownerId(),
                  name,
                  c.revision(),
                  c.schemaVersion(),
                  c.nodes(),
                  c.edges(),
                  c.createdAt(),
                  c.updatedAt()));
          render(p);
        });
  }

  private void validate(Player p) {
    var c = draft(p);
    var result =
        circuits instanceof DefaultCircuitService service
            ? service.validate(c, p.isOp())
            : circuits.validate(c);
    String report =
        result.valid()
            ? "構成は有効です。基礎MP " + result.spell().manaCost() + " / 負荷 " + result.spell().runtimeCost()
            : "この回路はまだ発動できません。";
    for (var issue : result.issues().stream().limit(20).toList())
      report += "\n" + issue.message() + "\n" + issue.suggestion();
    ui.show(p, "構成検証", report, List.of(new BedrockMagicUi.Choice("回路へ戻る", () -> render(p))));
  }

  private void palette(Player p, int slot) {
    var c = draft(p);
    if (c.nodes().stream().anyMatch(n -> n.slotIndex() == slot))
      throw new IllegalArgumentException("空きマスを選択してください");
    Map<UUID, OwnedFragment> owned = new LinkedHashMap<>();
    for (var f : database.storedFragments(p.getUniqueId())) owned.put(f.instanceId(), f);
    for (var item : p.getInventory().getContents()) {
      var result = fragments.validateItem(item, p);
      if (result.valid()) {
        var f = result.instance();
        owned.put(f.instanceId(), new OwnedFragment(f.instanceId(), f.fragmentId(), f.level()));
      }
    }
    for (var n : c.nodes()) owned.remove(n.fragmentInstanceId());
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    filters(p, slot, false, list);
    for (var f : owned.values())
      if (matches(p, f.fragmentId()))
        list.add(
            new BedrockMagicUi.Choice(
                FragmentPresentation.get(f.fragmentId()).plainName() + " Lv." + f.level(),
                () -> add(p, slot, f, false)));
    if (p.isOp()) list.add(new BedrockMagicUi.Choice("OP用: 全欠片から選択", () -> operator(p, slot)));
    ui.page(p, "配置する欠片", "所持品と保管庫の未使用欠片。保存成功時に回路へ移動します。", list, 0, () -> render(p));
  }

  private void operator(Player p, int slot) {
    if (!p.isOp()) throw new IllegalArgumentException("OP権限が必要です");
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    filters(p, slot, true, list);
    for (var def : FragmentCatalog.defaults().all()) {
      if (!matches(p, def.id())) continue;
      list.add(
          new BedrockMagicUi.Choice(
              FragmentPresentation.get(def.id()).plainName(),
              () -> {
                List<BedrockMagicUi.Choice> levels = new ArrayList<>();
                for (int i = 1; i <= def.maxLevel(); i++) {
                  int level = i;
                  levels.add(
                      new BedrockMagicUi.Choice(
                          "Lv." + level,
                          () ->
                              add(
                                  p,
                                  slot,
                                  new OwnedFragment(UUID.randomUUID(), def.id(), level),
                                  true)));
                }
                ui.show(p, "レベル", def.id(), levels);
              }));
    }
    ui.page(p, "OP用の欠片", "保存時・実行時にも権限を確認します。", list, 0, () -> render(p));
  }

  private void add(Player p, int slot, OwnedFragment f, boolean virtual) {
    if (virtual && !p.isOp()) throw new IllegalArgumentException("OP権限が必要です");
    var c = draft(p);
    if (c.nodes().stream()
        .anyMatch(n -> n.slotIndex() == slot || n.fragmentInstanceId().equals(f.instanceId())))
      throw new IllegalArgumentException("配置済みです");
    var nodes = new ArrayList<>(c.nodes());
    nodes.add(
        new CircuitNode(
            UUID.randomUUID(),
            slot,
            f.instanceId(),
            f.fragmentId(),
            f.level(),
            Map.of(),
            slot % 5,
            slot / 5));
    update(p, c.withContent(nodes, c.edges()));
    state(p).selected = nodes.getLast().nodeId();
    state(p).cursor = slot;
    render(p);
  }

  private void node(Player p, CircuitNode n) {
    List<BedrockMagicUi.Choice> actions = new ArrayList<>();
    actions.add(
        new BedrockMagicUi.Choice(
            "欠片の全詳細・レベル別基礎値",
            () -> ui.fragmentInfo(p, fragments.getDefinition(n.fragmentId()), n.level())));
    actions.add(new BedrockMagicUi.Choice("出力端子を接続", "connect", () -> outputs(p, n)));
    actions.add(new BedrockMagicUi.Choice("設定値を変更", "settings", () -> parameters(p, n)));
    actions.add(new BedrockMagicUi.Choice("このノードの配線を外す", () -> edges(p, n.nodeId())));
    actions.add(
        new BedrockMagicUi.Choice(
            "別のマスへ移動",
            () -> {
              var w = state(p);
              w.selected = n.nodeId();
              w.moving = true;
              w.output = null;
              render(p);
            }));
    actions.add(
        new BedrockMagicUi.Choice(
            "マスから外す",
            () -> {
              var w = state(p);
              w.selected = n.nodeId();
              w.removeSelected();
              render(p);
            }));
    actions.add(new BedrockMagicUi.Choice("回路に戻る", "back", () -> render(p)));
    String description =
        name(n)
            + "\n"
            + n.fragmentId()
            + "\n"
            + FragmentPresentation.get(n.fragmentId()).description();
    for (var e : n.parameters().entrySet()) description += "\n" + e.getKey() + " = " + e.getValue();
    ui.show(p, "ノードの詳細", description, actions);
  }

  private void parameters(Player p, CircuitNode n) {
    var keys = new LinkedHashSet<>(ExpansionParameters.keys(n.fragmentId()));
    keys.addAll(n.parameters().keySet());
    if (p.isOp()) keys.add("operator_mana_cost");
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    for (String key : keys) {
      if (key.equals("operator_mana_cost") && !p.isOp()) continue;
      list.add(
          new BedrockMagicUi.Choice(
              BedrockCircuitPresentation.parameterName(key)
                  + ": "
                  + n.parameters().getOrDefault(key, "既定値"),
              () -> parameter(p, n, key)));
    }
    list.add(
        new BedrockMagicUi.Choice(
            "その他のパラメーター",
            () ->
                ui.input(
                    p,
                    "設定項目",
                    List.of(new BedrockFormCodec.Input("パラメーター名", "例: threshold", "")),
                    values -> {
                      String key = values.getFirst().trim();
                      if (!key.matches("[a-zA-Z0-9_.-]{1,64}"))
                        throw new IllegalArgumentException("項目名が不正です");
                      parameter(p, n, key);
                    })));
    ui.page(p, "ノード設定", "空欄で送信すると既定値へ戻します。", list, 0, () -> node(p, n));
  }

  private void parameter(Player p, CircuitNode n, String key) {
    var spells = new LinkedHashMap<String, String>();
    for (var c : circuits.getCircuits(p.getUniqueId()))
      spells.put(c.circuitId().toString(), c.name());
    var players = new LinkedHashMap<String, String>();
    for (var player : org.bukkit.Bukkit.getOnlinePlayers())
      players.put(player.getUniqueId().toString(), player.getName());
    var location = p.getLocation();
    var references =
        new ParameterSuggestions.References(
            spells,
            players,
            players,
            Map.of(
                "x",
                Double.toString(location.getX()),
                "y",
                Double.toString(location.getY()),
                "z",
                Double.toString(location.getZ())));
    var options = ParameterSuggestions.options(n, key, references);
    if (options.isEmpty()) {
      parameterInput(p, n, key);
      return;
    }
    var list = new ArrayList<BedrockMagicUi.Choice>();
    list.add(new BedrockMagicUi.Choice("直接入力する", () -> parameterInput(p, n, key)));
    list.add(new BedrockMagicUi.Choice("既定値へ戻す", () -> setParameter(p, n, key, "")));
    for (var option : options)
      list.add(
          new BedrockMagicUi.Choice(
              option.label() + "\n" + option.value(),
              () -> {
                String value =
                    BedrockCircuitPresentation.choiceValue(
                        key, n.parameters().getOrDefault(key, ""), option.value());
                setParameter(p, n, key, value);
              }));
    ui.page(
        p,
        "設定: " + BedrockCircuitPresentation.parameterName(key),
        "現在: "
            + n.parameters().getOrDefault(key, "既定値")
            + (key.equals("restricted") ? "\n候補を選ぶと追加。削除は直接入力で編集できます。" : "\n候補を選ぶか、直接入力できます。"),
        list,
        0,
        () -> parameters(p, n));
  }

  private void parameterInput(Player p, CircuitNode n, String key) {
    ui.input(
        p,
        "設定: " + BedrockCircuitPresentation.parameterName(key),
        List.of(
            new BedrockFormCodec.Input(
                BedrockCircuitPresentation.parameterName(key),
                "空欄: 既定値",
                n.parameters().getOrDefault(key, ""))),
        values -> setParameter(p, n, key, values.getFirst()));
  }

  private void setParameter(Player p, CircuitNode n, String key, String value) {
    var w = state(p);
    var current =
        w.circuit().nodes().stream()
            .filter(x -> x.nodeId().equals(n.nodeId()))
            .findFirst()
            .orElseThrow();
    var params = new HashMap<>(current.parameters());
    if (value.length() > 256 || value.chars().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException("入力値が長すぎるか不正です");
    if (key.equals("operator_mana_cost")) {
      if (!p.isOp()) throw new IllegalArgumentException("OP権限が必要です");
      if (!value.isBlank()) {
        double amount = Double.parseDouble(value);
        if (!Double.isFinite(amount) || amount < 0 || amount > 8192)
          throw new IllegalArgumentException("消費MPは0～8192です");
      }
    }
    if (value.isBlank()) params.remove(key);
    else params.put(key, value);
    if (params.size() > 32) throw new IllegalArgumentException("設定は32項目までです");
    var replacement =
        new CircuitNode(
            current.nodeId(),
            current.slotIndex(),
            current.fragmentInstanceId(),
            current.fragmentId(),
            current.level(),
            params,
            current.uiX(),
            current.uiY());
    String error = ExpansionParameters.validate(replacement);
    if (error != null) throw new IllegalArgumentException(error);
    update(
        p,
        w.circuit()
            .withContent(
                w.circuit().nodes().stream()
                    .map(x -> x.nodeId().equals(current.nodeId()) ? replacement : x)
                    .toList(),
                w.circuit().edges()));
    parameters(p, replacement);
  }

  private boolean matches(Player p, String id) {
    var w = state(p);
    var d = fragments.getDefinition(id);
    return (w.category == null || d.category() == w.category)
        && FragmentPresentation.get(id)
            .searchText(d.category())
            .contains(w.search.toLowerCase(Locale.ROOT));
  }

  private void filters(Player p, int slot, boolean operator, List<BedrockMagicUi.Choice> list) {
    var w = state(p);
    Runnable reopen =
        () -> {
          if (operator) operator(p, slot);
          else palette(p, slot);
        };
    list.add(
        new BedrockMagicUi.Choice(
            "検索: " + (w.search.isEmpty() ? "なし" : w.search),
            () ->
                ui.input(
                    p,
                    "欠片を検索",
                    List.of(new BedrockFormCodec.Input("名前・ID・説明", "検索語", w.search)),
                    values -> {
                      String query = values.getFirst().trim();
                      if (query.length() > 64) throw new IllegalArgumentException("検索は64文字までです");
                      w.search = query;
                      reopen.run();
                    })));
    list.add(
        new BedrockMagicUi.Choice(
            "分類: " + (w.category == null ? "全部" : FragmentPresentation.categoryName(w.category)),
            () -> {
              var choices = new ArrayList<BedrockMagicUi.Choice>();
              choices.add(
                  new BedrockMagicUi.Choice(
                      "全部",
                      () -> {
                        w.category = null;
                        reopen.run();
                      }));
              for (var category : Category.values())
                choices.add(
                    new BedrockMagicUi.Choice(
                        FragmentPresentation.categoryName(category),
                        () -> {
                          w.category = category;
                          reopen.run();
                        }));
              ui.show(p, "欠片の分類", "表示する分類を選びます。", choices);
            }));
    list.add(
        new BedrockMagicUi.Choice(
            "検索・分類を解除",
            () -> {
              w.search = "";
              w.category = null;
              reopen.run();
            }));
  }

  private void outputs(Player p, CircuitNode n) {
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    for (var port : fragments.getDefinition(n.fragmentId()).ports())
      if (port.direction() == Direction.OUTPUT)
        list.add(
            new BedrockMagicUi.Choice(
                port.id() + " / " + port.type(),
                () -> {
                  var w = state(p);
                  w.selected = n.nodeId();
                  w.output = port.id();
                  w.moving = false;
                  render(p);
                }));
    ui.page(p, "出力ポート", "接続する信号を選択します。", list, 0, () -> node(p, n));
  }

  private void edges(Player p) {
    edges(p, null);
  }

  private void edges(Player p, UUID node) {
    var c = draft(p);
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    for (var edge : c.edges()) {
      if (node != null && !edge.sourceNodeId().equals(node) && !edge.targetNodeId().equals(node))
        continue;
      String from =
          c.nodes().stream()
              .filter(n -> n.nodeId().equals(edge.sourceNodeId()))
              .map(BedrockCircuitUi::name)
              .findFirst()
              .orElse("?");
      String to =
          c.nodes().stream()
              .filter(n -> n.nodeId().equals(edge.targetNodeId()))
              .map(BedrockCircuitUi::name)
              .findFirst()
              .orElse("?");
      list.add(
          new BedrockMagicUi.Choice(
              from + "." + edge.sourcePortId() + " → " + to + "." + edge.targetPortId(),
              () -> {
                var now = draft(p);
                update(
                    p,
                    now.withContent(
                        now.nodes(),
                        now.edges().stream()
                            .filter(e -> !e.edgeId().equals(edge.edgeId()))
                            .toList()));
                edges(p, node);
              }));
    }
    ui.page(p, "配線の削除", "選択した配線を外します。", list, 0, () -> render(p));
  }

  private void save(Player p) {
    var c = draft(p);
    var result = embedding.save(p, c, c.revision());
    if (result.saved()) state(p).checkpoint(result.circuit());
    var validation =
        circuits instanceof DefaultCircuitService service
            ? service.validate(c, p.isOp())
            : circuits.validate(c);
    String report =
        result.saved()
            ? "保存しました。魔術メニューの「有効な魔術を選択」から選んで発動できます。"
            : result.conflict()
                ? "他の画面で更新されています。魔術一覧→編集中の回路を管理→保存済みデータから読み直す、で更新してください。"
                : "保存できませんでした: " + result.message();
    if (validation.valid())
      report +=
          "\n基礎MP: " + validation.spell().manaCost() + " / 負荷: " + validation.spell().runtimeCost();
    else report += "\n未完成の回路は下書きとなり、発動できません。";
    for (var issue : validation.issues().stream().limit(12).toList())
      report += "\n" + issue.message();
    ui.show(
        p,
        "保存結果",
        report,
        List.of(
            new BedrockMagicUi.Choice("編集へ戻る", () -> render(p)),
            new BedrockMagicUi.Choice("一覧へ", () -> library(p, 0))));
  }

  void quit(UUID player) {
    drafts.remove(player);
  }

  public void close() {
    drafts.clear();
  }
}
