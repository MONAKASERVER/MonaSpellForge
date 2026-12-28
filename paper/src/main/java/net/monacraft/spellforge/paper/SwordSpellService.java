package net.monacraft.spellforge.paper;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** One owner-bound spell slot for every vanilla or custom sword material. */
final class SwordSpellService implements Listener {
  private boolean managed;

  private record Use(long millis, int tick) {}

  private final java.util.Map<UUID, Use> lastUse = new java.util.HashMap<>();

  void managed() {
    managed = true;
  }

  private static final int SCHEMA = 1;
  private final CircuitService circuits;
  private final DefaultSpellService spells;
  private final IntegrityService integrity;
  private final NamespacedKey instanceKey, ownerKey, circuitKey, revisionKey, signatureKey;

  SwordSpellService(
      Plugin plugin,
      CircuitService circuits,
      DefaultSpellService spells,
      IntegrityService integrity) {
    this.circuits = circuits;
    this.spells = spells;
    this.integrity = integrity;
    instanceKey = new NamespacedKey(plugin, "sword_spell_instance");
    ownerKey = new NamespacedKey(plugin, "sword_spell_owner");
    circuitKey = new NamespacedKey(plugin, "sword_spell_circuit");
    revisionKey = new NamespacedKey(plugin, "sword_spell_revision");
    signatureKey = new NamespacedKey(plugin, "sword_spell_integrity");
  }

  void openHeld(Player player) {
    ItemStack held = player.getInventory().getItemInMainHand();
    if (!isSword(held)) {
      player.sendMessage(Component.text("魔術を埋め込む剣をメインハンドに持ってください", NamedTextColor.RED));
      return;
    }
    if (isBoundSword(held) && validate(held, player) == null) {
      player.sendMessage(Component.text("この剣の所有者ではありません", NamedTextColor.RED));
      return;
    }
    List<Circuit> saved = circuits.getCircuits(player.getUniqueId());
    if (saved.isEmpty()) {
      player.sendMessage(Component.text("先に /msf open で魔術を保存してください", NamedTextColor.RED));
      return;
    }
    SwordPicker holder =
        new SwordPicker(
            player.getUniqueId(), saved.stream().limit(45).map(Circuit::circuitId).toList());
    Inventory inventory =
        Bukkit.createInventory(
            holder, 54, Component.text("剣の魔術スロット（1枠）", NamedTextColor.DARK_AQUA));
    holder.inventory = inventory;
    for (int slot = 0; slot < Math.min(45, saved.size()); slot++) {
      Circuit circuit = saved.get(slot);
      ItemStack icon = new ItemStack(Material.ENCHANTED_BOOK);
      ItemMeta meta = icon.getItemMeta();
      meta.displayName(Component.text(circuit.name(), NamedTextColor.AQUA));
      meta.lore(
          List.of(
              Component.text("右クリック発動として埋め込む", NamedTextColor.GRAY),
              Component.text("既存スロットは上書きされます", NamedTextColor.DARK_GRAY)));
      icon.setItemMeta(meta);
      inventory.setItem(slot, icon);
    }
    player.openInventory(inventory);
  }

  @EventHandler
  public void click(InventoryClickEvent event) {
    if (!(event.getInventory().getHolder() instanceof SwordPicker holder)
        || !(event.getWhoClicked() instanceof Player player)) return;
    event.setCancelled(true);
    if (!holder.owner.equals(player.getUniqueId())
        || event.getRawSlot() < 0
        || event.getRawSlot() >= 45) return;
    if (event.getRawSlot() >= holder.circuits.size()) return;
    Circuit selected =
        circuits
            .getCircuit(holder.circuits.get(event.getRawSlot()))
            .filter(c -> c.ownerId().equals(player.getUniqueId()))
            .orElse(null);
    if (selected == null) {
      player.sendMessage(Component.text("回路が削除されました。選択画面を開き直してください", NamedTextColor.RED));
      return;
    }
    ItemStack held = player.getInventory().getItemInMainHand();
    if (!isSword(held)) {
      player.closeInventory();
      player.sendMessage(Component.text("剣を持ち続けてください", NamedTextColor.RED));
      return;
    }
    if (isBoundSword(held) && validate(held, player) == null) {
      player.closeInventory();
      return;
    }
    bind(held, player, selected);
    player.getInventory().setItemInMainHand(held);
    player.closeInventory();
    player.sendMessage(
        Component.text("剣の魔術スロットへ「" + selected.name() + "」を埋め込みました", NamedTextColor.GREEN));
    player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1.2f);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void interact(PlayerInteractEvent event) {
    if (managed) return;
    if (event.getHand() != EquipmentSlot.HAND
        || (event.getAction() != Action.RIGHT_CLICK_AIR
            && event.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
    if (castHeld(event.getPlayer())) event.setCancelled(true);
  }

  /** True consumes this input, including invalid bindings, so normal selection cannot also cast. */
  boolean castHeld(Player player) {
    ItemStack sword = player.getInventory().getItemInMainHand();
    if (!isSword(sword) || !isBoundSword(sword)) return false;
    Binding binding = validate(sword, player);
    if (binding != null && binding.circuitId == null) return false;
    if (!player.hasPermission("monaspellforge.use")
        || !player.hasPermission("monaspellforge.cast")
        || player.isDead()
        || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
      player.sendMessage(Component.text("現在は剣の魔術を使用できません", NamedTextColor.RED));
      return true;
    }
    long now = System.currentTimeMillis();
    int tick = Bukkit.getCurrentTick();
    Use previous = lastUse.get(player.getUniqueId());
    if (previous != null && (previous.tick() == tick || now - previous.millis() < 250)) return true;
    lastUse.put(player.getUniqueId(), new Use(now, tick));
    if (binding == null) {
      player.sendMessage(Component.text("この剣の所有者ではないか、魔術の署名が無効です", NamedTextColor.RED));
      return true;
    }
    Circuit circuit =
        circuits
            .getCircuit(binding.circuitId)
            .filter(c -> c.ownerId().equals(player.getUniqueId()))
            .orElse(null);
    if (circuit == null) {
      player.sendMessage(Component.text("埋め込まれた自分の魔術回路が見つかりません", NamedTextColor.RED));
      return true;
    }
    var result = spells.castEmbedded(player, circuit, "MANUAL");
    if (!result.accepted())
      player.sendMessage(Component.text(result.message(), NamedTextColor.RED));
    return true;
  }

  void removeHeld(Player player) {
    ItemStack sword = player.getInventory().getItemInMainHand();
    Binding binding = validate(sword, player);
    if (binding == null) {
      player.sendMessage(Component.text("自分の術式を埋め込んだ剣を持ってください", NamedTextColor.RED));
      return;
    }
    empty(
        sword,
        player.getUniqueId(),
        sword
            .getItemMeta()
            .getPersistentDataContainer()
            .get(instanceKey, PersistentDataType.STRING));
    player.getInventory().setItemInMainHand(sword);
    player.sendMessage(Component.text("剣から術式を外しました。保存回路は残っています", NamedTextColor.GREEN));
  }

  @EventHandler
  public void drag(org.bukkit.event.inventory.InventoryDragEvent event) {
    if (event.getInventory().getHolder() instanceof SwordPicker) event.setCancelled(true);
  }

  @EventHandler
  public void quit(org.bukkit.event.player.PlayerQuitEvent event) {
    lastUse.remove(event.getPlayer().getUniqueId());
  }

  java.util.List<SpellEquipmentService.OwnedEquipment> owned(Player player) {
    var result = new java.util.ArrayList<SpellEquipmentService.OwnedEquipment>();
    for (ItemStack item : player.getInventory().getContents()) {
      if (item == null || item.getAmount() != 1) continue;
      Binding binding = validate(item, player);
      if (binding == null) continue;
      Circuit circuit =
          binding.circuitId == null
              ? null
              : circuits
                  .getCircuit(binding.circuitId)
                  .filter(c -> c.ownerId().equals(player.getUniqueId()))
                  .orElse(null);
      if (binding.circuitId != null && circuit == null) continue;
      String instance =
          item.getItemMeta()
              .getPersistentDataContainer()
              .get(instanceKey, PersistentDataType.STRING);
      String name =
          item.getItemMeta().hasDisplayName()
              ? net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                  .serialize(item.getItemMeta().displayName())
              : "魔術を埋め込んだ剣";
      result.add(
          new SpellEquipmentService.OwnedEquipment(
              instance,
              "SWORD",
              name,
              1,
              1,
              circuit == null ? List.of() : List.of(circuit.circuitId() + "@" + circuit.revision()),
              0,
              item));
    }
    return result;
  }

  private void empty(ItemStack sword, UUID owner, String instance) {
    ItemMeta meta = sword.getItemMeta();
    var pdc = meta.getPersistentDataContainer();
    pdc.set(instanceKey, PersistentDataType.STRING, instance);
    pdc.set(ownerKey, PersistentDataType.STRING, owner.toString());
    pdc.set(circuitKey, PersistentDataType.STRING, "");
    pdc.set(revisionKey, PersistentDataType.LONG, 0L);
    pdc.set(
        signatureKey,
        PersistentDataType.STRING,
        integrity.signPayload("sword-spell-v1", SCHEMA, instance, owner, "", 0L));
    if (meta.lore() != null)
      meta.lore(
          meta.lore().stream()
              .filter(line ->
                  !net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                      .plainText()
                      .serialize(line)
                      .startsWith("魔術スロット:"))
              .toList());
    sword.setItemMeta(meta);
  }

  String manage(Player player, ItemStack item, String action, String id) {
    Binding current = validate(item, player);
    if (current == null) return "この剣の所有者ではありません";
    if (action.equals("bind")) {
      Circuit circuit =
          circuits
              .getCircuit(UUID.fromString(id))
              .filter(c -> c.ownerId().equals(player.getUniqueId()))
              .orElse(null);
      if (circuit == null) return "所有術式がありません";
      bind(item, player, circuit);
    } else if (action.equals("remove")) {
      empty(
          item,
          player.getUniqueId(),
          item.getItemMeta()
              .getPersistentDataContainer()
              .get(instanceKey, PersistentDataType.STRING));
    } else return "剣では対応しない操作です";
    return "装備を更新しました";
  }

  void giveEmpty(
      Player player,
      SpellEquipmentService.OwnedEquipment gear,
      Player target,
      SpellDatabase database) {
    if (target == null || target == player || !target.isOnline() || !gear.slots().isEmpty())
      throw new IllegalArgumentException("術式を外し、別のオンラインプレイヤーを選択してください");
    int to = target.getInventory().firstEmpty();
    if (to < 0) throw new IllegalArgumentException("相手のインベントリが満杯です");
    int from = -1;
    for (int i = 0; i < player.getInventory().getSize(); i++) {
      ItemStack item = player.getInventory().getItem(i);
      if (item != null && item.isSimilar(gear.item())) {
        from = i;
        break;
      }
    }
    if (from < 0) throw new IllegalArgumentException("剣が移動しました");
    ItemStack output = gear.item().clone();
    empty(output, target.getUniqueId(), gear.instance());
    if (!database.transferEquipment(gear.instance(), player.getUniqueId(), target.getUniqueId()))
      throw new IllegalStateException("所有権が変わりました");
    player.getInventory().setItem(from, null);
    target.getInventory().setItem(to, output);
  }

  boolean isBoundSword(ItemStack item) {
    return item != null
        && item.hasItemMeta()
        && item.getItemMeta()
            .getPersistentDataContainer()
            .has(circuitKey, PersistentDataType.STRING);
  }

  private boolean isSword(ItemStack item) {
    return item != null
        && !item.getType().isAir()
        && item.getType().name().endsWith("_SWORD")
        && (!item.hasItemMeta()
            || !item.getItemMeta()
                .getPersistentDataContainer()
                .has(
                    new NamespacedKey(instanceKey.getNamespace(), "spell_equipment_kind"),
                    PersistentDataType.STRING));
  }

  private void bind(ItemStack sword, Player owner, Circuit circuit) {
    ItemMeta meta = sword.getItemMeta();
    var pdc = meta.getPersistentDataContainer();
    String instance = pdc.get(instanceKey, PersistentDataType.STRING);
    if (instance == null) instance = UUID.randomUUID().toString();
    pdc.set(instanceKey, PersistentDataType.STRING, instance);
    pdc.set(ownerKey, PersistentDataType.STRING, owner.getUniqueId().toString());
    pdc.set(circuitKey, PersistentDataType.STRING, circuit.circuitId().toString());
    pdc.set(revisionKey, PersistentDataType.LONG, circuit.revision());
    pdc.set(
        signatureKey,
        PersistentDataType.STRING,
        integrity.signPayload(
            "sword-spell-v1",
            SCHEMA,
            instance,
            owner.getUniqueId(),
            circuit.circuitId(),
            circuit.revision()));
    List<Component> lore =
        meta.lore() == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(meta.lore());
    lore.removeIf(line ->
        net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
            .serialize(line)
            .startsWith("魔術スロット:"));
    lore.add(
        Component.text("魔術スロット: ", NamedTextColor.DARK_AQUA)
            .append(Component.text(circuit.name(), NamedTextColor.AQUA)));
    meta.lore(lore);
    sword.setItemMeta(meta);
  }

  private Binding validate(ItemStack sword, Player player) {
    if (!isSword(sword) || !sword.hasItemMeta()) return null;
    var pdc = sword.getItemMeta().getPersistentDataContainer();
    String instance = pdc.get(instanceKey, PersistentDataType.STRING),
        owner = pdc.get(ownerKey, PersistentDataType.STRING),
        circuit = pdc.get(circuitKey, PersistentDataType.STRING),
        signature = pdc.get(signatureKey, PersistentDataType.STRING);
    Long revision = pdc.get(revisionKey, PersistentDataType.LONG);
    if (instance == null
        || owner == null
        || circuit == null
        || signature == null
        || revision == null) return null;
    try {
      UUID ownerId = UUID.fromString(owner);
      if (!ownerId.equals(player.getUniqueId())) return null;
      if (circuit.isEmpty() && revision == 0)
        return integrity.verifyPayload(
                signature, "sword-spell-v1", SCHEMA, instance, ownerId, "", 0L)
            ? new Binding(null)
            : null;
      UUID circuitId = UUID.fromString(circuit);
      return integrity.verifyPayload(
              signature, "sword-spell-v1", SCHEMA, instance, ownerId, circuitId, revision)
          ? new Binding(circuitId)
          : null;
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private record Binding(UUID circuitId) {}

  private static final class SwordPicker implements InventoryHolder {
    final UUID owner;
    final List<UUID> circuits;
    Inventory inventory;

    SwordPicker(UUID owner, List<UUID> circuits) {
      this.owner = owner;
      this.circuits = List.copyOf(circuits);
    }

    @Override
    public Inventory getInventory() {
      return inventory;
    }
  }
}
