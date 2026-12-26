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
  private final Map<UUID, Circuit> drafts = new HashMap<>();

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
    list.add(
        new BedrockMagicUi.Choice(
            "新しい魔術", "edit", () -> switchDraft(p, Circuit.empty(p.getUniqueId()))));
    if (drafts.containsKey(p.getUniqueId()))
      list.add(new BedrockMagicUi.Choice("編集中の魔術へ戻る", () -> render(p)));
    for (var c : circuits.getCircuits(p.getUniqueId()))
      list.add(
          new BedrockMagicUi.Choice(
              c.name() + " / rev " + c.revision(), "spell", () -> switchDraft(p, c)));
    ui.page(p, "魔術一覧", "保存前の変更は退出時に破棄されます。", list, page, () -> ui.root(p));
  }

  void open(Player p, Circuit c) {
    if (!c.ownerId().equals(p.getUniqueId())) throw new IllegalArgumentException("自分の回路を選んでください");
    switchDraft(p, c);
  }

  private void switchDraft(Player p, Circuit c) {
    var old = drafts.get(p.getUniqueId());
    if (old != null && !old.circuitId().equals(c.circuitId())) {
      ui.show(
          p,
          "編集を切り替える",
          "保存していない変更を破棄しますか？",
          List.of(
              new BedrockMagicUi.Choice(
                  "破棄して開く",
                  () -> {
                    drafts.put(p.getUniqueId(), c);
                    render(p);
                  }),
              new BedrockMagicUi.Choice("編集を続ける", () -> render(p))));
      return;
    }
    drafts.putIfAbsent(p.getUniqueId(), c);
    render(p);
  }

  private Circuit draft(Player p) {
    var c = drafts.get(p.getUniqueId());
    if (c == null) throw new IllegalStateException("編集期限が切れました。魔術一覧から開き直してください");
    return c;
  }

  private static String name(CircuitNode n) {
    return FragmentPresentation.get(n.fragmentId()).plainName() + " Lv." + n.level();
  }

  private void render(Player p) {
    var c = draft(p);
    List<BedrockMagicUi.Choice> actions = new ArrayList<>();
    for (int row = 0; row < 5; row++) {
      int r = row;
      actions.add(new BedrockMagicUi.Choice((r + 1) + "行目のマスを選ぶ", "edit", () -> row(p, r)));
    }
    actions.add(
        new BedrockMagicUi.Choice(
            "魔術名を変更",
            () ->
                ui.input(
                    p,
                    "魔術の命名",
                    List.of(new BedrockFormCodec.Input("魔術名", "1～64文字", c.name())),
                    v -> {
                      String n = v.getFirst().trim();
                      if (n.isEmpty()
                          || n.length() > 64
                          || n.chars().anyMatch(Character::isISOControl))
                        throw new IllegalArgumentException("名前は1～64文字です");
                      drafts.put(
                          p.getUniqueId(),
                          new Circuit(
                              c.circuitId(),
                              c.ownerId(),
                              n,
                              c.revision(),
                              c.schemaVersion(),
                              c.nodes(),
                              c.edges(),
                              c.createdAt(),
                              c.updatedAt()));
                      render(p);
                    })));
    actions.add(new BedrockMagicUi.Choice("検証・保存", "save", () -> save(p)));
    actions.add(new BedrockMagicUi.Choice("配線一覧・削除", "connect", () -> edges(p)));
    actions.add(
        new BedrockMagicUi.Choice(
            "有効・無効を切り替える",
            () -> {
              var saved =
                  circuits
                      .getCircuit(c.circuitId())
                      .filter(x -> x.ownerId().equals(p.getUniqueId()))
                      .orElseThrow(() -> new IllegalArgumentException("先に保存してください"));
              boolean active =
                  circuits
                      .getActiveCircuit(p.getUniqueId())
                      .map(x -> x.circuitId().equals(saved.circuitId()))
                      .orElse(false);
              if (!circuits.setActive(c.circuitId(), p.getUniqueId(), !active))
                throw new IllegalArgumentException("構成が無効です。検証・保存から詳細を確認してください");
              render(p);
            }));
    actions.add(
        new BedrockMagicUi.Choice(
            "保存済み回路を削除",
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
                        new BedrockMagicUi.Choice("やめる", () -> render(p))))));
    actions.add(new BedrockMagicUi.Choice("一覧へ", "back", () -> library(p, 0)));
    String grid = c.name() + "\n";
    for (int i = 0; i < 25; i++) {
      int slot = i;
      grid += c.nodes().stream().anyMatch(n -> n.slotIndex() == slot) ? "■ " : "□ ";
      if (i % 5 == 4) grid += "\n";
    }
    ui.show(
        p,
        "5×5回路",
        grid
            + "ノード "
            + c.nodes().size()
            + " / 配線 "
            + c.edges().size()
            + "\nマス→欠片→出力ポート→接続先の順に選びます。",
        actions);
  }

  private void row(Player p, int row) {
    var c = draft(p);
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    for (int col = 0; col < 5; col++) {
      int slot = row * 5 + col;
      var node = c.nodes().stream().filter(n -> n.slotIndex() == slot).findFirst().orElse(null);
      list.add(
          new BedrockMagicUi.Choice(
              (col + 1) + "列: " + (node == null ? "空き" : name(node)),
              () -> {
                if (node == null) palette(p, slot);
                else node(p, node);
              }));
    }
    list.add(new BedrockMagicUi.Choice("戻る", () -> render(p)));
    ui.show(p, (row + 1) + "行目", "マスを選択してください。", list);
  }

  private void palette(Player p, int slot) {
    var c = draft(p);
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
    for (var f : owned.values())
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
    for (var def : FragmentCatalog.defaults().all()) {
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
    drafts.put(p.getUniqueId(), c.withContent(nodes, c.edges()));
    render(p);
  }

  private void node(Player p, CircuitNode n) {
    ui.show(
        p,
        "欠片操作",
        name(n) + "\n" + n.fragmentId(),
        List.of(
            new BedrockMagicUi.Choice("出力を接続", "connect", () -> outputs(p, n)),
            new BedrockMagicUi.Choice(
                "パラメーターを変更",
                () ->
                    ui.input(
                        p,
                        "欠片の設定",
                        List.of(
                            new BedrockFormCodec.Input("パラメーター名", "例: threshold", ""),
                            new BedrockFormCodec.Input("値", "設定値", "")),
                        v -> {
                          String k = v.get(0).trim(), value = v.get(1);
                          if (!k.matches("[a-zA-Z0-9_.-]{1,64}") || value.length() > 1024)
                            throw new IllegalArgumentException("設定値が不正です");
                          var c = draft(p);
                          var params = new HashMap<>(n.parameters());
                          if (value.isEmpty()) params.remove(k);
                          else params.put(k, value);
                          if (params.size() > 32) throw new IllegalArgumentException("設定は32項目までです");
                          var replacement =
                              new CircuitNode(
                                  n.nodeId(),
                                  n.slotIndex(),
                                  n.fragmentInstanceId(),
                                  n.fragmentId(),
                                  n.level(),
                                  params,
                                  n.uiX(),
                                  n.uiY());
                          drafts.put(
                              p.getUniqueId(),
                              c.withContent(
                                  c.nodes().stream()
                                      .map(x -> x.nodeId().equals(n.nodeId()) ? replacement : x)
                                      .toList(),
                                  c.edges()));
                          render(p);
                        })),
            new BedrockMagicUi.Choice(
                "マスから外す",
                () -> {
                  var c = draft(p);
                  drafts.put(
                      p.getUniqueId(),
                      c.withContent(
                          c.nodes().stream().filter(x -> !x.nodeId().equals(n.nodeId())).toList(),
                          c.edges().stream()
                              .filter(e ->
                                  !e.sourceNodeId().equals(n.nodeId())
                                      && !e.targetNodeId().equals(n.nodeId()))
                              .toList()));
                  render(p);
                }),
            new BedrockMagicUi.Choice("戻る", () -> render(p))));
  }

  private void outputs(Player p, CircuitNode n) {
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    for (var port : fragments.getDefinition(n.fragmentId()).ports())
      if (port.direction() == Direction.OUTPUT)
        list.add(
            new BedrockMagicUi.Choice(port.id() + " / " + port.type(), () -> targets(p, n, port)));
    ui.page(p, "出力ポート", "接続する信号を選択します。", list, 0, () -> node(p, n));
  }

  private void targets(Player p, CircuitNode source, PortDefinition out) {
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    for (var target : draft(p).nodes())
      if (!source.nodeId().equals(target.nodeId()))
        for (var in : fragments.getDefinition(target.fragmentId()).ports())
          if (in.direction() == Direction.INPUT && in.type() == out.type())
            list.add(
                new BedrockMagicUi.Choice(
                    name(target) + " → " + in.id(),
                    () -> {
                      var c = draft(p);
                      if (c.edges().size() >= 64) throw new IllegalArgumentException("配線は64本までです");
                      if (c.edges().stream()
                          .anyMatch(e ->
                              e.sourceNodeId().equals(source.nodeId())
                                  && e.sourcePortId().equals(out.id())
                                  && e.targetNodeId().equals(target.nodeId())
                                  && e.targetPortId().equals(in.id())))
                        throw new IllegalArgumentException("接続済みです");
                      var edges = new ArrayList<>(c.edges());
                      edges.add(
                          new CircuitEdge(
                              UUID.randomUUID(),
                              source.nodeId(),
                              out.id(),
                              target.nodeId(),
                              in.id()));
                      drafts.put(p.getUniqueId(), c.withContent(c.nodes(), edges));
                      render(p);
                    }));
    ui.page(
        p,
        "接続先",
        out.type() + "型の入力だけ表示します。循環や不正な接続は保存時に検証します。",
        list,
        0,
        () -> outputs(p, source));
  }

  private void edges(Player p) {
    var c = draft(p);
    List<BedrockMagicUi.Choice> list = new ArrayList<>();
    for (var edge : c.edges()) {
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
                drafts.put(
                    p.getUniqueId(),
                    now.withContent(
                        now.nodes(),
                        now.edges().stream()
                            .filter(e -> !e.edgeId().equals(edge.edgeId()))
                            .toList()));
                edges(p);
              }));
    }
    ui.page(p, "配線の削除", "選択した配線を外します。", list, 0, () -> render(p));
  }

  private void save(Player p) {
    var c = draft(p);
    var result = embedding.save(p, c, c.revision());
    if (result.saved()) drafts.put(p.getUniqueId(), result.circuit());
    var validation =
        circuits instanceof DefaultCircuitService service
            ? service.validate(c, p.isOp())
            : circuits.validate(c);
    String report =
        result.saved()
            ? "保存しました。装備への登録済み術式は、装備画面から更新してください。"
            : result.conflict()
                ? "他の画面で更新されています。一度退出して、保存済み回路を開き直してください。"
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
