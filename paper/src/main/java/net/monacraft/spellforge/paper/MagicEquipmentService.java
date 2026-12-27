package net.monacraft.spellforge.paper;

import com.google.gson.*;
import java.util.*;
import java.util.function.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.equipment.*;
import net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.Plugin;

/** Inventory-backed magical equipment links. GUI actions never create or escrow physical items. */
final class MagicEquipmentService implements Listener, AutoCloseable {
  private final Plugin plugin;
  private final SpellDatabase database;
  private final SpellEquipmentService equipment;
  private final ManaService mana;
  private final Map<UUID, SpellDatabase.MagicStateRecord> states = new HashMap<>();
  private final Map<UUID, ArrayDeque<History>> history = new HashMap<>();
  private final Map<UUID, String> selected = new HashMap<>();
  private CustomFragmentService custom;
  private net.monacraft.spellforge.api.CircuitService circuits;
  private EquipmentRuntime runtime;

  void features(
      CustomFragmentService c, net.monacraft.spellforge.api.CircuitService s, EquipmentRuntime r) {
    custom = c;
    circuits = s;
    runtime = r;
  }

  private EquipmentSocketService sockets;

  void sockets(EquipmentSocketService value) {
    sockets = value;
  }

  EquipmentSocketService sockets() {
    return sockets;
  }

  private final Gson json = new Gson();
  private final MagicEquipmentMenu menu;
  private BiFunction<Player, UUID, Boolean> editor = (p, id) -> false;
  private Predicate<Player> mod = p -> false;
  private BedrockMagicUi bedrock;
  void bedrock(BedrockMagicUi ui){bedrock=ui;}
  void selectSupport(Player p,String id,UUID target){runtime.selectSupport(p,id,target);}
  private java.util.function.BiPredicate<Player,String> modDetail=(p,id)->false;
  void detailIntegration(java.util.function.BiPredicate<Player,String> opener){modDetail=opener;}

  record History(
      long time, String equipment, String spell, String trigger, double mana, String result) {}

  MagicEquipmentService(
      Plugin plugin, SpellDatabase database, SpellEquipmentService equipment, ManaService mana) {
    this.plugin = plugin;
    this.database = database;
    this.equipment = equipment;
    this.mana = mana;
    menu = new MagicEquipmentMenu(this);
  }

  void integrations(Predicate<Player> mod, BiFunction<Player, UUID, Boolean> editor) {
    this.mod = mod;
    this.editor = editor;
  }

  void register() {
    if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED)return;
    plugin.getServer().getPluginManager().registerEvents(this, plugin);
    plugin.getServer().getPluginManager().registerEvents(menu, plugin);
  }

  SpellDatabase.MagicStateRecord record(Player player) {
    return states.computeIfAbsent(player.getUniqueId(), database::magicEquipment);
  }

  MagicEquipmentState state(Player player) {
    return record(player).state();
  }

  EquipmentSettings settings(Player player, String instance) {
    return state(player).profile(instance);
  }

  List<SpellEquipmentService.OwnedEquipment> owned(Player player) {
    return equipment.ownedEquipment(player);
  }

  SpellEquipmentService.OwnedEquipment find(Player player, String instance) {
    return equipment.ownedEquipment(player, instance);
  }

  SpellEquipmentService.OwnedEquipment linked(Player player, Slot slot) {
    String id = state(player).slots().get(slot);
    if (id == null) return null;
    var item = find(player, id);
    return item != null && slot.accepts(item.kind()) ? item : null;
  }

  List<SpellEquipmentService.OwnedEquipment> active(Player player) {
    var items = new HashMap<String, SpellEquipmentService.OwnedEquipment>();
    for (var item : owned(player)) items.put(item.instance(), item);
    var result = new LinkedHashMap<String, SpellEquipmentService.OwnedEquipment>();
    for (var link : state(player).slots().entrySet()) {
      var item = items.get(link.getValue());
      if (item != null && link.getKey().accepts(item.kind())) result.put(item.instance(), item);
    }
    return List.copyOf(result.values());
  }

  Optional<String> runtimeValue(Player player, String instance, String key) {
    return database.equipmentValue(player.getUniqueId(), instance, key);
  }

  void runtimeValue(Player player, String instance, String key, String value) {
    database.equipmentValue(player.getUniqueId(), instance, key, value);
  }

  double reserve(Player player) {
    return state(player).reservedMana();
  }

  void save(Player player, long expected, MagicEquipmentState next) {
    var current = record(player);
    if (expected != current.revision()) throw new IllegalStateException("別画面で変更されました。再読込してください");
    states.put(
        player.getUniqueId(), database.saveMagicEquipment(player.getUniqueId(), expected, next));
  }

  void history(
      Player player, String kind, String spell, String trigger, double mana, String result) {
    var entries = history.computeIfAbsent(player.getUniqueId(), id -> new ArrayDeque<>());
    entries.addFirst(new History(System.currentTimeMillis(), kind, spell, trigger, mana, result));
    while (entries.size() > 40) entries.removeLast();
  }

  List<History> history(Player player) {
    return List.copyOf(history.getOrDefault(player.getUniqueId(), new ArrayDeque<>()));
  }

  void later(Runnable task) {
    plugin.getServer().getScheduler().runTask(plugin, task);
  }

  void open(Player player) {
    if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED){recovery(player,false);return;}
    if(bedrock!=null&&bedrock.open(player))return;
    if (!mod.test(player)) menu.overview(player, "");
  }

  void openDetail(Player player, String instance) {
    if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED){recovery(player,false);return;}
    selectInstance(player, instance);
    if(bedrock!=null&&bedrock.detail(player,instance))return;
    if(!modDetail.test(player,instance))menu.detail(player, instance, "");
  }

  void openPaper(Player player) {
    if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED){recovery(player,false);return;}
    menu.overview(player, "");
  }

  boolean edit(Player player, String circuit) {
    UUID id = UUID.fromString(circuit);
    if (equipment.ownedCircuits(player).stream().noneMatch(c -> c.circuitId().equals(id)))
      throw new IllegalArgumentException("自分の保存済み術式を選んでください");
    return editor.apply(player, id);
  }

  String selectInstance(Player player, String preferred) {
    if (preferred != null && !preferred.isBlank()) {
      if (find(player, preferred) == null) throw new IllegalArgumentException("指定装備を所持していません");
      selected.put(player.getUniqueId(), preferred);
      return preferred;
    }
    String previous = selected.get(player.getUniqueId());
    if (previous != null && find(player, previous) != null) return previous;
    var items = owned(player);
    return items.isEmpty() ? "" : items.getFirst().instance();
  }

  String action(Player player, JsonObject request) {
    if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED)net.monacraft.spellforge.model.MagicEquipmentRetirement.reject();
    if (!player.hasPermission("monaspellforge.use")) throw new IllegalArgumentException("権限がありません");
    String action = text(request, "action"),
        instance = text(request, "instance"),
        key = text(request, "key"),
        value = text(request, "value");
    if (action.equals("view")) {
      selectInstance(player, instance);
      return "";
    }
    if (!request.has("revision")) throw new IllegalArgumentException("編集世代がありません");
    long revision = request.get("revision").getAsLong();
    if (revision != record(player).revision())
      throw new IllegalStateException("別画面で変更されました。再読込してください");
    MagicEquipmentState next = state(player);
    switch (action) {
      case "equip" -> {
        Slot slot = Slot.valueOf(text(request, "slot"));
        var item = find(player, instance);
        if (item == null || !slot.accepts(item.kind()))
          throw new IllegalArgumentException("この枠に対応する所有装備を選んでください");
        next = next.equip(slot, instance);
        selected.put(player.getUniqueId(), instance);
      }
      case "unequip" -> next = next.equip(Slot.valueOf(text(request, "slot")), null);
      case "configure" -> {
        var item = find(player, instance);
        if (item == null) throw new IllegalArgumentException("装備を所持していません");
        var profile = next.profile(instance).with(key, value);
        if (key.startsWith("trigger.")) {
          var definition = EquipmentDefinitions.get(item.kind());
          if (!definition.triggers().contains(value))
            throw new IllegalArgumentException("この装備が対応しない発動条件です");
          int slot = Integer.parseInt(key.substring(8));
          if (slot >= item.capacity()) throw new IllegalArgumentException("術式枠を超えています");
        }
        if (key.startsWith("stone.")) throw new IllegalArgumentException("魔石は専用の装着操作で設定してください");
        next = next.configure(instance, profile);
      }
      case "socket" -> {
        var gear = find(player, instance);
        if (gear == null) throw new IllegalArgumentException("装備が見つかりません");
        next = sockets.attach(player, next, gear, Integer.parseInt(key), value);
      }
      case "charge_buffer" -> {
        var gear = find(player, instance);
        if (gear == null) throw new IllegalArgumentException("装備が見つかりません");
        sockets.charge(player, gear, next.profile(instance));
      }
      case "deposit", "withdraw", "element" -> {
        String result = equipment.manageOwned(player, instance, action, "");
        if (!result.equals("装備を更新しました")) throw new IllegalArgumentException(result);
      }
      case "stone_transfer" -> equipment.transferCircuit(player, instance, value);
      case "stone_manufacture" -> equipment.manufacture(player, instance, value);
      case "stone_create_fragment" -> {
        var source = find(player, instance);
        if (source == null || !source.kind().equals("PHILOSOPHERS_STONE") || source.stage() < 4)
          throw new IllegalArgumentException("欠片創造は段階IVからです");
        custom.createFromEquipment(player, equipment.selectedCircuit(player, instance), circuits);
      }
      case "stone_alchemy" -> {
        var source = find(player, instance);
        if (source == null) throw new IllegalArgumentException("装備がありません");
        sockets.alchemy(player, source, value);
      }
      case "stone_appraise" -> {
        return String.join(" / ", equipment.analyseOwned(player, instance));
      }
      case "stone_chain" -> {
        var source = find(player, instance);
        if (source == null) throw new IllegalArgumentException("装備がありません");
        runtime.chain(player, source);
      }
      case "give_equipment" -> {
        if (!next.profile(instance).flag("transfer", false))
          throw new IllegalArgumentException("先にこの装備の transfer を true に設定してください");
        equipment.giveOwned(player, instance, Bukkit.getPlayerExact(value));
        next = next.configure(instance, EquipmentSettings.defaults());
        for (var link : List.copyOf(next.slots().entrySet()))
          if (link.getValue().equals(instance)) next = next.equip(link.getKey(), null);
        selected.remove(player.getUniqueId());
        instance = "";
      }
      case "anchor_record", "anchor_return" -> {
        var source = find(player, instance);
        if (source == null) throw new IllegalArgumentException("装備が見つかりません");
        if (action.equals("anchor_record")) runtime.recordEquipmentAnchor(player, source);
        else runtime.returnEquipmentAnchor(player, source);
      }
      case "reserve" -> {
        double n = Double.parseDouble(value);
        next =
            new MagicEquipmentState(
                next.slots(), next.settings(), next.sets(), n, next.resonance());
      }
      case "resonance" ->
          next =
              new MagicEquipmentState(
                  next.slots(),
                  next.settings(),
                  next.sets(),
                  next.reservedMana(),
                  !next.resonance());
      case "save_set" -> next = next.saveSet(value);
      case "load_set" -> {
        next = next.applySet(value);
        for (var link : next.slots().entrySet()) {
          var item = find(player, link.getValue());
          if (item == null || !link.getKey().accepts(item.kind()))
            throw new IllegalArgumentException("セットの装備が不足しています。アイテムは生成しません");
        }
      }
      case "delete_set" -> next = next.removeSet(value);
      case "bind", "remove" -> {
        var item = find(player, instance);
        if (item == null) throw new IllegalArgumentException("装備が見つかりません");
        String result = equipment.manageOwned(player, instance, action, value);
        if (!result.equals("装備を更新しました")) throw new IllegalArgumentException(result);
      }
      case "select" -> {
        if (!equipment.selectOwned(player, instance, value))
          throw new IllegalArgumentException("装備か術式が変わっています");
      }
      case "edit" -> {
        edit(player, value);
        return "術式を開きました";
      }
      default -> throw new IllegalArgumentException("未対応の操作です");
    }
    save(player, revision, next);
    return "更新しました";
  }

  JsonObject snapshot(Player player, String preferred, int page, String message) {
    return snapshot(player, preferred, page, 18, message);
  }

  JsonObject snapshot(Player player, String preferred, int page, int limit, String message) {
    limit = Math.max(1, Math.min(45, limit));
    var record = record(player);
    var state = record.state();
    JsonObject root = new JsonObject();
    root.addProperty("revision", record.revision());
    root.addProperty("message", message);
    root.addProperty("reserve", state.reservedMana());
    root.addProperty("resonance", state.resonance());
    root.addProperty("mana", mana.current(player));
    root.addProperty("maxMana", mana.capacity(player));
    var armor = player.getAttribute(Attribute.ARMOR);
    root.addProperty("armor", armor == null ? 0 : armor.getValue());
    var items = owned(player);
    JsonArray candidates = new JsonArray();
    for (var item : items) {
      JsonObject data = new JsonObject();
      data.addProperty("instance", item.instance());
      data.addProperty("kind", item.kind());
      data.addProperty("name", item.name());
      candidates.add(data);
    }
    root.add("items", candidates);
    JsonArray slots = new JsonArray();
    for (Slot slot : Slot.values()) {
      String instance = state.slots().getOrDefault(slot, "");
      var item = items.stream().filter(i -> i.instance().equals(instance)).findFirst().orElse(null);
      JsonObject s = new JsonObject();
      s.addProperty("id", slot.name());
      s.addProperty("label", slot.label);
      s.addProperty("instance", instance);
      s.addProperty(
          "name", item == null ? (instance.isEmpty() ? "未装着" : "所持品にありません") : item.name());
      s.addProperty(
          "active",
          item != null
              && slot.accepts(item.kind())
              && state.profile(instance).flag("enabled", true));
      slots.add(s);
    }
    root.add("slots", slots);
    root.add("sets", json.toJsonTree(state.sets().keySet()));
    root.add("history", json.toJsonTree(history(player)));
    if (preferred != null && !preferred.isBlank() && find(player, preferred) == null)
      preferred = "";
    String selected = selectInstance(player, preferred);
    var item = items.stream().filter(i -> i.instance().equals(selected)).findFirst().orElse(null);
    if (item != null) {
      var definition = EquipmentDefinitions.get(item.kind());
      JsonObject detail = new JsonObject();
      detail.addProperty("instance", item.instance());
      detail.addProperty("kind", item.kind());
      detail.addProperty("name", item.name());
      detail.addProperty("role", definition.role());
      detail.addProperty("capacity", item.capacity());
      detail.addProperty("stoneCapacity", definition.stones());
      detail.addProperty("stage", item.stage());
      detail.addProperty("storedMana", item.storedMana());
      detail.add("settings", json.toJsonTree(state.profile(item.instance()).values()));
      detail.add("triggers", json.toJsonTree(definition.triggers()));
      detail.add("compatibleStones", json.toJsonTree(definition.compatible()));
      JsonArray bound = new JsonArray();
      for (String entry : item.slots()) {
        JsonObject b = new JsonObject();
        b.addProperty("id", entry.split("@", 2)[0]);
        b.addProperty("name", equipment.ownedCircuitName(entry));
        b.addProperty("valid", equipment.validOwnedCircuit(player, entry));
        bound.add(b);
      }
      detail.add("bound", bound);
      detail.addProperty("selected", equipment.selectedOwnedIndex(player, item.instance()));
      detail.addProperty("energy", sockets.energy(player, item.instance()));
      detail.add("issues", json.toJsonTree(equipment.analyseOwned(player, item.instance())));
      double[] cost = equipment.analysedCost(player, item.instance());
      detail.addProperty("manaCost", cost[0]);
      detail.addProperty("runtimeCost", cost[1]);
      JsonArray stoneSlots = new JsonArray();
      for (int i = 0; i < definition.stones(); i++) {
        JsonObject socket = new JsonObject();
        socket.addProperty("slot", i);
        String ref = state.profile(item.instance()).text("stone." + i, "");
        socket.addProperty("instance", ref);
        var stone =
            sockets.available(player).stream()
                .filter(v -> v.instance().toString().equals(ref))
                .findFirst()
                .orElse(null);
        socket.addProperty(
            "name", stone == null ? (ref.isEmpty() ? "未装着" : "所持品にありません") : stone.name());
        socket.addProperty("uses", stone == null ? 0 : stone.uses());
        stoneSlots.add(socket);
      }
      detail.add("stoneSlots", stoneSlots);
      JsonArray availableStones = new JsonArray();
      for (var stone : sockets.available(player)) {
        if (!definition.compatible().contains(EquipmentSocketService.family(stone.kind())))
          continue;
        JsonObject data = new JsonObject();
        data.addProperty("instance", stone.instance().toString());
        data.addProperty("name", stone.name());
        data.addProperty("uses", stone.uses());
        data.addProperty("family", EquipmentSocketService.family(stone.kind()).name());
        availableStones.add(data);
      }
      root.add("stones", availableStones);
      root.add("detail", detail);
    }
    var circuits = equipment.ownedCircuits(player);
    int pages = Math.max(1, (circuits.size() + limit - 1) / limit);
    page = Math.max(0, Math.min(page, pages - 1));
    root.addProperty("page", page);
    root.addProperty("pages", pages);
    JsonArray available = new JsonArray();
    for (var c : circuits.stream().skip((long) page * limit).limit(limit).toList()) {
      JsonObject data = new JsonObject();
      data.addProperty("id", c.circuitId().toString());
      data.addProperty("name", c.name());
      available.add(data);
    }
    root.add("circuits", available);
    JsonArray warnings = new JsonArray();
    var active = active(player);
    var collisions = new HashMap<String, List<String>>();
    for (var gear : active) {
      var profile = state.profile(gear.instance());
      if (!profile.flag("enabled", true)) continue;
      for (int i = 0; i < gear.slots().size(); i++) {
        String trigger =
            profile.text(
                "trigger." + i,
                EquipmentDefinitions.defaultTrigger(gear.kind(), i, gear.slots().size()));
        collisions.computeIfAbsent(trigger, k -> new ArrayList<>()).add(gear.name());
      }
    }
    collisions.forEach((trigger, names) -> {
      if (names.size() > 1)
        warnings.add(trigger + ": " + String.join("・", names) + " が競合。優先度順に共通負荷・予約MPを確認します");
    });
    root.add("warnings", warnings);
    return root;
  }

  boolean valid(Player player, String entry) {
    return equipment.validOwnedCircuit(player, entry);
  }

  void stoneAction(Player player, String instance, String action) {
    String result = equipment.manageOwned(player, instance, action, "");
    if (!result.equals("装備を更新しました")) throw new IllegalArgumentException(result);
    save(player, record(player).revision(), state(player));
  }

  static String text(JsonObject value, String key) {
    return value.has(key) && !value.get(key).isJsonNull() ? value.get(key).getAsString() : "";
  }

  JsonObject request(
      Player player, String action, String instance, String key, String value, String slot) {
    JsonObject r = new JsonObject();
    r.addProperty("revision", record(player).revision());
    r.addProperty("action", action);
    r.addProperty("instance", instance);
    r.addProperty("key", key);
    r.addProperty("value", value);
    r.addProperty("slot", slot);
    return r;
  }

  void recovery(Player player,boolean reclaimMana){
    player.sendMessage(Component.text(net.monacraft.spellforge.model.MagicEquipmentRetirement.MESSAGE,NamedTextColor.AQUA));
    var legacy=equipment.ownedEquipment(player);int reclaimed=0;
    for(var gear:legacy){
      if(reclaimMana){
        reclaimed+=equipment.recoverLegacyMana(player,gear.instance());
        double energy=database.equipmentEnergy(player.getUniqueId(),gear.instance());
        double amount=Math.min(energy,Math.max(0,mana.capacity(player)-mana.current(player)));
        if(amount>0&&database.adjustEquipmentEnergy(player.getUniqueId(),gear.instance(),-amount,energy)){mana.restore(player,amount);reclaimed+=(int)amount;}
      }
      var current=equipment.ownedEquipment(player,gear.instance());
      player.sendMessage(Component.text("旧装備: "+gear.name()+" / 登録術式 "+gear.slots().size()+" / 記録MP "+(current==null?gear.storedMana():current.storedMana()),NamedTextColor.GRAY));
      for(String entry:gear.slots())try{
        UUID id=UUID.fromString(entry.split("@",2)[0]);var circuit=circuits.getCircuit(id).filter(c->c.ownerId().equals(player.getUniqueId()));
        player.sendMessage(Component.text(circuit.map(c->"  術式: "+c.name()+" → 通常の魔術一覧で有効化できます").orElse("  参照記録: "+id+"（回路なし・記録は保持）"),NamedTextColor.GRAY));
      }catch(RuntimeException ignored){}
    }
    if(legacy.isEmpty())player.sendMessage(Component.text("所持中の旧魔術装備はありません。保存済み回路と魔石はそのまま使えます",NamedTextColor.GRAY));
    if(reclaimMana)player.sendMessage(Component.text("回収MP: "+reclaimed+"。残量は旧装備・DBに保持します",NamedTextColor.AQUA));
    else player.sendMessage(Component.text("蓄積MPを取り出す: /msf equipmentrecover mana",NamedTextColor.GRAY));
  }

  void command(Player player, String[] args) {
    if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED){recovery(player,args.length==1&&args[0].equalsIgnoreCase("mana"));return;}
    try {
      if (args.length == 0) {
        open(player);
        return;
      }
      switch (args[0].toLowerCase(Locale.ROOT)) {
        case "paper" -> openPaper(player);
        case "reserve" -> {
          if (args.length < 2) throw new IllegalArgumentException("/magicequip reserve <MP>");
          action(player, request(player, "reserve", "", "", args[1], ""));
          open(player);
        }
        case "set" -> {
          if (args.length < 3) throw new IllegalArgumentException("/magicequip set <key> <value>");
          String id = selectInstance(player, "");
          action(player, request(player, "configure", id, args[1], args[2], ""));
          open(player);
        }
        case "give" -> {
          if (args.length != 2) throw new IllegalArgumentException("/magicequip give <player>");
          String selected = selectInstance(player, "");
          action(player, request(player, "give_equipment", selected, "", args[1], ""));
          player.sendMessage(Component.text("装備を譲渡しました", NamedTextColor.AQUA));
        }
        case "sets" -> {
          if (args.length < 3)
            throw new IllegalArgumentException("/magicequip sets <save|load|delete> <name>");
          String op =
              switch (args[1]) {
                case "save" -> "save_set";
                case "load" -> "load_set";
                case "delete" -> "delete_set";
                default -> throw new IllegalArgumentException("save/load/deleteを指定してください");
              };
          action(
              player,
              request(
                  player,
                  op,
                  "",
                  "",
                  String.join(" ", Arrays.copyOfRange(args, 2, args.length)),
                  ""));
          open(player);
        }
        default -> throw new IllegalArgumentException("/magicequip [paper|reserve|set|sets|give]");
      }
    } catch (RuntimeException e) {
      player.sendMessage(Component.text(e.getMessage(), NamedTextColor.RED));
    }
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    UUID id = event.getPlayer().getUniqueId();
    states.remove(id);
    selected.remove(id);
    history.remove(id);
  }

  @Override
  public void close() {
    states.clear();
    history.clear();
    selected.clear();
  }
}
