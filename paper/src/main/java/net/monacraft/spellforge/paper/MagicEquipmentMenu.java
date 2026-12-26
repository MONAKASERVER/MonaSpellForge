package net.monacraft.spellforge.paper;

import com.google.gson.*;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.equipment.*;
import net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;

/** Paper/Bedrock fallback. Menu icons never contain equipment instance data. */
final class MagicEquipmentMenu implements Listener {
  private final MagicEquipmentService service;

  MagicEquipmentMenu(MagicEquipmentService service) {
    this.service = service;
  }

  private static final class Page implements InventoryHolder {
    final UUID owner;
    final long revision;
    final Map<Integer, Consumer<ClickType>> clicks = new HashMap<>();
    Inventory inventory;

    Page(Player p, long revision) {
      owner = p.getUniqueId();
      this.revision = revision;
    }

    public Inventory getInventory() {
      return inventory;
    }
  }

  private Page page(Player player, String title) {
    Page p = new Page(player, service.record(player).revision());
    p.inventory = Bukkit.createInventory(p, 54, Component.text(title, NamedTextColor.DARK_AQUA));
    ItemStack pane = icon(Material.CYAN_STAINED_GLASS_PANE, " ", List.of());
    for (int i = 0; i < 54; i++) p.inventory.setItem(i, pane);
    return p;
  }

  private static ItemStack icon(Material material, String name, List<String> lore) {
    ItemStack item = new ItemStack(material);
    ItemMeta meta = item.getItemMeta();
    meta.displayName(Component.text(name, NamedTextColor.AQUA));
    meta.lore(lore.stream().map(s -> Component.text(s, NamedTextColor.GRAY)).toList());
    item.setItemMeta(meta);
    return item;
  }

  private void button(
      Page p,
      int slot,
      Material material,
      String title,
      List<String> lore,
      Consumer<ClickType> click) {
    p.inventory.setItem(slot, icon(material, title, lore));
    p.clicks.put(slot, click);
  }

  private void change(
      Player player,
      Page p,
      String action,
      String instance,
      String key,
      String value,
      String slot) {
    JsonObject req = service.request(player, action, instance, key, value, slot);
    req.addProperty("revision", p.revision);
    service.action(player, req);
  }

  void overview(Player player, String message) {
    Page p = page(player, "魔導装備 — 装着構成");
    JsonObject data = service.snapshot(player, "", 0, message);
    int[] positions = {10, 19, 28, 37, 16, 25, 34, 15, 24, 33};
    int index = 0;
    for (Slot slot : Slot.values()) {
      String id = service.state(player).slots().getOrDefault(slot, "");
      var item = service.linked(player, slot);
      button(
          p,
          positions[index++],
          item == null ? Material.LIGHT_BLUE_DYE : item.item().getType(),
          slot.label + ": " + (item == null ? (id.isEmpty() ? "未装着" : "所持品にありません") : item.name()),
          List.of("左: 詳細 / 右: 装着する装備を選択", "Shift: 装着リンクを解除", "アイテムは通常インベントリ内に保持"),
          click -> {
            if (click.isShiftClick()) {
              change(player, p, "unequip", "", "", "", slot.name());
              overview(player, "解除しました");
            } else if (click.isRightClick() || item == null) candidates(player, slot);
            else detail(player, item.instance(), "");
          });
    }
    ItemStack head =
        icon(
            Material.PLAYER_HEAD,
            player.getName(),
            List.of("防具の通常性能はバニラ装備のまま", "魔法装備は個体IDでリンクします"));
    SkullMeta skull = (SkullMeta) head.getItemMeta();
    skull.setPlayerProfile(player.getPlayerProfile());
    head.setItemMeta(skull);
    p.inventory.setItem(22, head);
    button(
        p,
        4,
        Material.HEART_OF_THE_SEA,
        "MP "
            + (int) data.get("mana").getAsDouble()
            + " / "
            + (int) data.get("maxMana").getAsDouble(),
        List.of("予約MP: " + service.reserve(player), "/magicequip reserve <MP>"),
        click -> {
          double[] steps = {0, 25, 50, 100, 200, 500, 1000};
          double current = service.reserve(player), next = steps[0];
          for (double step : steps)
            if (step > current) {
              next = step;
              break;
            }
          change(player, p, "reserve", "", "", Double.toString(next), "");
          overview(player, "予約MPを更新しました");
        });
    button(p, 40, Material.BOOK, "所持魔術装備を管理", List.of("術式・自動発動・魔石・解析"), click -> allItems(player));
    button(p, 45, Material.CHEST, "装備セット", List.of("保存は装着リンクのみ。装備を複製しません"), click -> sets(player));
    button(p, 46, Material.CLOCK, "発動履歴", List.of("直近40件の発動・消費MP・結果"), click -> history(player));
    button(
        p,
        48,
        Material.PRISMARINE_CRYSTALS,
        "装備共鳴: " + (service.state(player).resonance() ? "ON" : "OFF"),
        List.of("クリックで切替"),
        click -> {
          change(player, p, "resonance", "", "", "", "");
          overview(player, "");
        });
    List<String> warnings = new ArrayList<>();
    for (var w : data.getAsJsonArray("warnings")) warnings.add(w.getAsString());
    if (warnings.isEmpty()) warnings.add("同一条件の競合はありません");
    button(p, 50, Material.COMPARATOR, "構成・競合確認", warnings, click -> overview(player, ""));
    button(
        p,
        53,
        Material.BARRIER,
        "閉じる",
        message.isBlank() ? List.of() : List.of(message),
        click -> player.closeInventory());
    player.openInventory(p.inventory);
  }

  private void candidates(Player player, Slot slot) {
    Page p = page(player, "魔導装備 — " + slot.label + "へ装着");
    int index = 0;
    for (var item : service.owned(player)) {
      if (!slot.accepts(item.kind())) continue;
      button(
          p,
          index++,
          item.item().getType(),
          item.name(),
          List.of(
              "術式枠: " + item.slots().size() + " / " + item.capacity(),
              "個体: " + item.instance().substring(0, 8)),
          click -> {
            change(player, p, "equip", item.instance(), "", "", slot.name());
            overview(player, "装着しました");
          });
      if (index >= 45) break;
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> overview(player, ""));
    player.openInventory(p.inventory);
  }

  private void allItems(Player player) {
    Page p = page(player, "魔導装備 — 所持装備");
    int index = 0;
    for (var item : service.owned(player)) {
      button(
          p,
          index++,
          item.item().getType(),
          item.name(),
          List.of(
              EquipmentDefinitions.get(item.kind()).role(),
              "術式: " + item.slots().size() + " / " + item.capacity()),
          c -> detail(player, item.instance(), ""));
      if (index >= 45) break;
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> overview(player, ""));
    player.openInventory(p.inventory);
  }

  void detail(Player player, String instance, String message) {
    var item = service.find(player, instance);
    if (item == null) {
      overview(player, "所持装備が変わりました");
      return;
    }
    service.selectInstance(player, instance);
    Page p = page(player, "魔導装備 — " + item.name());
    var profile = service.settings(player, instance);
    var definition = EquipmentDefinitions.get(item.kind());
    JsonObject data = service.snapshot(player, instance, 0, message);
    JsonObject detail = data.getAsJsonObject("detail");
    button(
        p,
        4,
        item.item().getType(),
        item.name() + " / " + definition.role(),
        List.of(
            "術式枠: " + item.slots().size() + " / " + item.capacity(),
            "魔石枠: " + definition.stones(),
            "優先度: " + profile.number("priority", 50),
            "予約MP: " + service.reserve(player)),
        c -> {});
    for (int i = 0; i < item.capacity(); i++) {
      int index = i;
      boolean occupied = i < item.slots().size();
      String id = occupied ? item.slots().get(i).split("@", 2)[0] : "";
      String name =
          occupied
              ? detail.getAsJsonArray("bound").get(i).getAsJsonObject().get("name").getAsString()
              : "未登録";
      button(
          p,
          10 + i,
          occupied ? Material.ENCHANTED_BOOK : Material.BOOK,
          (i + 1) + ". " + name,
          List.of("左: 術式を選択 / 右: 回路を編集", "Shift: 術式の登録を解除"),
          click -> {
            if (occupied && click.isShiftClick()) {
              change(player, p, "remove", instance, "", id, "");
              detail(player, instance, "解除しました");
            } else if (occupied && click.isRightClick()) {
              service.edit(player, id);
            } else circuits(player, instance, 0);
          });
      if (occupied) {
        String defaultTrigger =
            EquipmentDefinitions.defaultTrigger(item.kind(), i, item.slots().size());
        String trigger = profile.text("trigger." + i, defaultTrigger);
        button(
            p,
            19 + i,
            Material.TRIPWIRE_HOOK,
            "条件 " + (i + 1) + ": " + trigger,
            List.of("クリックで対応条件を切替"),
            click -> {
              List<String> triggers = definition.triggers().stream().sorted().toList();
              String next = triggers.get((triggers.indexOf(trigger) + 1) % triggers.size());
              change(player, p, "configure", instance, "trigger." + index, next, "");
              detail(player, instance, "条件を更新しました");
            });
      }
    }
    button(
        p,
        28,
        Material.LEVER,
        "自動発動: " + (profile.flag("enabled", true) ? "ON" : "OFF"),
        List.of("手動発動は維持します"),
        c -> {
          change(
              player,
              p,
              "configure",
              instance,
              "enabled",
              Boolean.toString(!profile.flag("enabled", true)),
              "");
          detail(player, instance, "");
        });
    button(
        p,
        29,
        Material.COMPARATOR,
        "優先度: " + (int) profile.number("priority", 50),
        List.of("数値が大きい順に判定"),
        c -> {
          change(
              player,
              p,
              "configure",
              instance,
              "priority",
              Integer.toString(((int) profile.number("priority", 50) + 10) % 110),
              "");
          detail(player, instance, "");
        });
    button(
        p,
        30,
        Material.CLOCK,
        "再使用待機: " + profile.number("cooldown", 5) + "秒",
        List.of("/magicequip set cooldown <0.25～300>"),
        c -> {
          double[] values = {.5, 1, 2, 5, 10, 30, 60};
          double current = profile.number("cooldown", 5), next = .5;
          for (double v : values)
            if (v > current) {
              next = v;
              break;
            }
          change(player, p, "configure", instance, "cooldown", Double.toString(next), "");
          detail(player, instance, "");
        });
    button(
        p,
        31,
        Material.REDSTONE,
        "条件割合: " + profile.number("threshold", .25),
        List.of("低HP・低MPの発動割合"),
        c -> {
          double current = profile.number("threshold", .25),
              next = current < .25 ? .25 : current < .5 ? .5 : current < .75 ? .75 : .1;
          change(player, p, "configure", instance, "threshold", Double.toString(next), "");
          detail(player, instance, "");
        });
    button(
        p,
        32,
        Material.AMETHYST_SHARD,
        "魔石の管理",
        List.of("対応: " + definition.compatible(), "成功時に残量を消費"),
        c -> stones(player, instance));
    button(
        p,
        33,
        Material.WRITABLE_BOOK,
        "詳細設定・連携",
        List.of(
            "/magicequip set <key> <value>",
            "chain 1,2 / interval 2 / radius 8",
            "mode / upkeep / duration / charges"),
        c -> settings(player, instance));
    button(
        p,
        34,
        Material.SPYGLASS,
        "術式解析",
        analyse(player, item),
        c -> detail(player, instance, "解析結果は説明欄に表示しています"));
    if (item.kind().equals("PHILOSOPHERS_STONE"))
      button(
          p,
          40,
          Material.NETHER_STAR,
          "賢者の石 固有機能",
          List.of("保存・属性変換・転写・錬成・創造"),
          c -> stoneActions(player, instance));
    button(
        p,
        42,
        Material.CHEST,
        "装備を譲渡",
        List.of("登録術式を解除し transfer=true に設定", "術式の譲渡は創造欠片の公開設定で管理"),
        c -> recipients(player, instance));
    button(
        p,
        49,
        Material.ARROW,
        "魔導装備へ戻る",
        message.isBlank() ? List.of() : List.of(message),
        c -> overview(player, ""));
    player.openInventory(p.inventory);
  }

  private List<String> analyse(Player player, SpellEquipmentService.OwnedEquipment item) {
    JsonObject detail = service.snapshot(player, item.instance(), 0, "").getAsJsonObject("detail");
    List<String> lines = new ArrayList<>();
    lines.add("合計基礎MP: " + detail.get("manaCost"));
    lines.add("合計回路負荷: " + detail.get("runtimeCost"));
    for (var issue : detail.getAsJsonArray("issues")) lines.add(issue.getAsString());
    if (lines.size() == 2) lines.add("保存Revision・構成: 有効");
    return lines;
  }

  private void circuits(Player player, String instance, int page) {
    Page p = page(player, "魔導装備 — 登録する術式");
    JsonObject data = service.snapshot(player, instance, page, "");
    int index = 0;
    for (var value : data.getAsJsonArray("circuits")) {
      var c = value.getAsJsonObject();
      String id = c.get("id").getAsString();
      button(
          p,
          index++,
          Material.ENCHANTED_BOOK,
          c.get("name").getAsString(),
          List.of("左: 登録・Revision更新 / 右: 回路編集"),
          click -> {
            if (click.isRightClick()) service.edit(player, id);
            else {
              change(player, p, "bind", instance, "", id, "");
              detail(player, instance, "登録しました");
            }
          });
    }
    int current = data.get("page").getAsInt(), pages = data.get("pages").getAsInt();
    button(
        p,
        45,
        Material.ARROW,
        "前へ",
        List.of((current + 1) + " / " + pages),
        c -> circuits(player, instance, Math.max(0, current - 1)));
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> detail(player, instance, ""));
    button(
        p,
        53,
        Material.ARROW,
        "次へ",
        List.of(),
        c -> circuits(player, instance, Math.min(pages - 1, current + 1)));
    player.openInventory(p.inventory);
  }

  private void settings(Player player, String instance) {
    Page p = page(player, "魔導装備 — 詳細設定");
    int index = 0;
    for (var entry :
        EquipmentSettings.LABELS.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
      String value = service.settings(player, instance).text(entry.getKey(), "既定値");
      button(
          p,
          index++,
          Material.PAPER,
          entry.getValue() + ": " + value,
          List.of("/magicequip set " + entry.getKey() + " <value>"),
          c -> {});
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> detail(player, instance, ""));
    player.openInventory(p.inventory);
  }

  private void stones(Player player, String instance) {
    Page p = page(player, "魔導装備 — 魔石スロット");
    JsonObject data = service.snapshot(player, instance, 0, "");
    int i = 0;
    for (var value : data.getAsJsonObject("detail").getAsJsonArray("stoneSlots")) {
      var socket = value.getAsJsonObject();
      int index = socket.get("slot").getAsInt();
      button(
          p,
          10 + i++,
          Material.AMETHYST_SHARD,
          (index + 1) + ". " + socket.get("name").getAsString(),
          List.of("残量: " + socket.get("uses").getAsInt(), "左: 魔石を選択 / 右: 解除"),
          c -> {
            if (c.isRightClick()) {
              change(player, p, "socket", instance, Integer.toString(index), "", "");
              stones(player, instance);
            } else stoneCandidates(player, instance, index);
          });
    }
    if (Set.of("TOTEM", "ORB", "RITUAL_TABLET", "SPELLCASTER")
        .contains(service.find(player, instance).kind()))
      button(
          p,
          31,
          Material.LAPIS_LAZULI,
          "100MPを蓄積",
          List.of("現在: " + data.getAsJsonObject("detail").get("energy"), "祭器・魔導球・魔導盤・魔導銃"),
          c -> {
            change(player, p, "charge_buffer", instance, "", "", "");
            stones(player, instance);
          });
    if (Set.of("BRACELET", "BOOTS", "COMPASS").contains(service.find(player, instance).kind())) {
      button(
          p,
          33,
          Material.COMPASS,
          "現在位置を記録",
          List.of(),
          c -> {
            change(player, p, "anchor_record", instance, "", "", "");
            stones(player, instance);
          });
      button(
          p,
          35,
          Material.ENDER_PEARL,
          "記録地点へ帰還",
          List.of("同じワールド・安全・保護・距離を確認"),
          c -> {
            change(player, p, "anchor_return", instance, "", "", "");
            stones(player, instance);
          });
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> detail(player, instance, ""));
    player.openInventory(p.inventory);
  }

  private void stoneCandidates(Player player, String instance, int socket) {
    Page p = page(player, "魔導装備 — 装着する魔石");
    int i = 0;
    for (var value : service.snapshot(player, instance, 0, "").getAsJsonArray("stones")) {
      var stone = value.getAsJsonObject();
      String id = stone.get("instance").getAsString();
      button(
          p,
          i++,
          Material.AMETHYST_SHARD,
          stone.get("name").getAsString(),
          List.of("残量: " + stone.get("uses"), "通常インベントリ内の実物を使用"),
          c -> {
            change(player, p, "socket", instance, Integer.toString(socket), id, "");
            stones(player, instance);
          });
      if (i >= 45) break;
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> stones(player, instance));
    player.openInventory(p.inventory);
  }

  private void stoneActions(Player player, String instance) {
    Page p = page(player, "賢者の石 — 固有機能");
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
      "選択術式を別装備へ移す",
      "選択術式から欠片創造",
      "魔石錬成",
      "保存術式を解析",
      "連携術式を発動",
      "魔術装備を製造"
    };
    for (int i = 0; i < actions.length; i++) {
      String action = actions[i];
      button(
          p,
          10 + i,
          Material.NETHER_STAR,
          labels[i],
          List.of("段階ごとの機能制限を確認します"),
          c -> {
            if (action.equals("stone_transfer")) transferTargets(player, instance);
            else if (action.equals("stone_alchemy")) alchemyKinds(player, instance);
            else if (action.equals("stone_manufacture")) manufactureKinds(player, instance);
            else {
              String message =
                  service.action(player, service.request(player, action, instance, "", "", ""));
              detail(player, instance, message);
            }
          });
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> detail(player, instance, ""));
    player.openInventory(p.inventory);
  }

  private void transferTargets(Player player, String instance) {
    Page p = page(player, "賢者の石 — 転写先");
    int i = 0;
    for (var target : service.owned(player)) {
      if (target.instance().equals(instance)) continue;
      button(
          p,
          i++,
          target.item().getType(),
          target.name(),
          List.of("空き: " + (target.capacity() - target.slots().size()), "選択中の術式を石から移します"),
          c -> {
            change(player, p, "stone_transfer", instance, "", target.instance(), "");
            detail(player, instance, "転写しました");
          });
      if (i >= 45) break;
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> stoneActions(player, instance));
    player.openInventory(p.inventory);
  }

  private void alchemyKinds(Player player, String instance) {
    Page p = page(player, "賢者の石 — 魔石錬成");
    int i = 0;
    for (var kind : NeutralMagicStoneService.StoneKind.values())
      button(
          p,
          i++,
          Material.AMETHYST_SHARD,
          kind.name(),
          List.of("アメジストの欠片×8", "ラピスラズリ×4 / 100MP"),
          c -> {
            change(player, p, "stone_alchemy", instance, "", kind.name(), "");
            detail(player, instance, "錬成しました");
          });
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> stoneActions(player, instance));
    player.openInventory(p.inventory);
  }

  private void manufactureKinds(Player player, String instance) {
    Page p = page(player, "賢者の石 — 装備製造");
    int i = 0;
    for (var kind : SpellEquipmentService.Kind.values()) {
      if (kind == SpellEquipmentService.Kind.PHILOSOPHERS_STONE) continue;
      button(
          p,
          i++,
          kind.material,
          kind.display,
          List.of("アメジストの欠片×8", "ネザライトインゴット×1 / 200MP"),
          c -> {
            change(player, p, "stone_manufacture", instance, "", kind.name(), "");
            detail(player, instance, "製造しました");
          });
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> stoneActions(player, instance));
    player.openInventory(p.inventory);
  }

  private void recipients(Player player, String instance) {
    Page p = page(player, "魔導装備 — 譲渡先");
    int i = 0;
    for (Player target : Bukkit.getOnlinePlayers()) {
      if (target == player) continue;
      button(
          p,
          i++,
          Material.PLAYER_HEAD,
          target.getName(),
          List.of("術式の解除と transfer=true が必要です", "選択後に確認画面を表示"),
          c -> confirmGift(player, instance, target.getUniqueId()));
      if (i >= 45) break;
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> detail(player, instance, ""));
    player.openInventory(p.inventory);
  }

  private void confirmGift(Player player, String instance, UUID recipient) {
    Page p = page(player, "この装備を譲渡しますか？");
    Player target = Bukkit.getPlayer(recipient);
    if (target == null) {
      detail(player, instance, "相手が退出しました");
      return;
    }
    button(
        p,
        22,
        Material.LIME_WOOL,
        target.getName() + "へ譲渡する",
        List.of("装備の実物と所有権を渡します"),
        c -> {
          change(player, p, "give_equipment", instance, "", target.getName(), "");
          overview(player, "譲渡しました");
        });
    button(p, 49, Material.ARROW, "やめる", List.of(), c -> detail(player, instance, ""));
    player.openInventory(p.inventory);
  }

  private void sets(Player player) {
    Page p = page(player, "魔導装備 — 装備セット");
    var names = new LinkedHashSet<>(service.state(player).sets().keySet());
    names.addAll(List.of("ボス戦", "探索", "対人"));
    int index = 10;
    for (String name : names) {
      button(
          p,
          index++,
          Material.CHEST,
          name,
          List.of("左: 現在の構成を保存", "右: 構成を適用 / Shift: 削除"),
          click -> {
            change(
                player,
                p,
                click.isShiftClick()
                    ? "delete_set"
                    : click.isRightClick() ? "load_set" : "save_set",
                "",
                "",
                name,
                "");
            sets(player);
          });
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> overview(player, ""));
    player.openInventory(p.inventory);
  }

  private void history(Player player) {
    Page p = page(player, "魔導装備 — 発動履歴");
    int index = 0;
    for (var event : service.history(player)) {
      button(
          p,
          index++,
          Material.PAPER,
          event.equipment() + " / " + event.spell(),
          List.of(
              Math.max(0, (System.currentTimeMillis() - event.time()) / 1000) + "秒前",
              event.trigger() + " / MP " + event.mana(),
              event.result()),
          c -> {});
      if (index >= 40) break;
    }
    button(p, 49, Material.ARROW, "戻る", List.of(), c -> overview(player, ""));
    player.openInventory(p.inventory);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void click(InventoryClickEvent event) {
    if (!(event.getInventory().getHolder() instanceof Page page)) return;
    event.setCancelled(true);
    if (!(event.getWhoClicked() instanceof Player player)
        || !page.owner.equals(player.getUniqueId())) return;
    Consumer<ClickType> action = page.clicks.get(event.getRawSlot());
    if (action != null)
      service.later(() -> {
        if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder() != page)
          return;
        try {
          action.accept(event.getClick());
        } catch (RuntimeException error) {
          player.sendMessage(Component.text(error.getMessage(), NamedTextColor.RED));
        }
      });
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void drag(InventoryDragEvent event) {
    if (event.getInventory().getHolder() instanceof Page) event.setCancelled(true);
  }
}
