package net.monacraft.spellforge.paper;

import java.util.*;
import java.util.function.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.equipment.*;
import net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot;
import net.monacraft.spellforge.equipment.EquipmentDynamics.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/** Item-specific controls and event dispatch. All actual spells still pass the common runtime. */
final class EquipmentRuntime implements Listener, AutoCloseable {
  private final Plugin plugin;
  private final MagicEquipmentService rig;
  private final SpellEquipmentService equipment;
  private final DefaultSpellService spells;
  private final ManaService mana;
  private final CircuitService circuits;
  private final ArcProtectionAdapters protection = new ArcProtectionAdapters();
  private final DisabledRegionPolicy disabled;
  private final NamespacedKey instanceKey;
  private final BukkitTask ticker;
  private final Map<String, Long> cooldowns = new HashMap<>();
  private final Map<String, Heat> heat = new HashMap<>();
  private final Map<UUID, Charge> charges = new HashMap<>();
  private final Map<UUID, Combo> combos = new HashMap<>();
  private final Map<UUID, Long> combat = new HashMap<>();
  private final Map<UUID, UUID> attackers = new HashMap<>();
  private final Map<String, Boolean> conditions = new HashMap<>();
  private final Map<UUID, Double> falling = new HashMap<>();
  private final Map<UUID, Boolean> grounded = new HashMap<>();
  private final Map<UUID, Location> sprintOrigins = new HashMap<>();
  private final Set<UUID> casting = new HashSet<>();
  private final Set<UUID> dispatching = new HashSet<>();
  private final Map<String, Placed> placed = new LinkedHashMap<>();
  private final Map<UUID, Shot> shots = new HashMap<>();
  private final Map<UUID, Set<UUID>> shotHits = new HashMap<>();
  private final Map<UUID, Integer> meleeTicks = new HashMap<>();
  private final Map<String, UUID> supportTargets = new HashMap<>();
  private final Map<String, Location> anchors = new HashMap<>();
  private final Set<UUID> reflecting = new HashSet<>();
  private final Map<UUID, BukkitTask> delayed = new HashMap<>();
  private int ticks;

  private record Heat(int shots, long at) {}

  private static final class Charge {
    final String instance;
    final int start;
    int lost;
    boolean announced;

    Charge(String instance, int start) {
      this.instance = instance;
      this.start = start;
    }
  }

  private static final class Placed {
    UUID owner;
    String instance, kind;
    Location origin;
    Entity visual;
    ArmorStand hitbox;
    long expires, next;
    SpellEquipmentService.OwnedEquipment authorized;
    int remaining;
    double health;
    boolean spent, consumable;
    Set<UUID> inside = new HashSet<>();
  }

  private record Shot(
      UUID owner,
      String instance,
      UUID attack,
      double force,
      int bounces,
      boolean magical,
      Set<String> modifiers,
      long expires) {
    Shot {
      modifiers = Set.copyOf(modifiers);
    }
  }

  private record EventContext(
      String trigger, UUID target, Location origin, Map<String, Double> inputs, boolean emergency) {
    EventContext {
      inputs = Map.copyOf(inputs);
    }

    static EventContext manual() {
      return new EventContext("MANUAL", null, null, Map.of(), false);
    }
  }

  EquipmentRuntime(
      Plugin plugin,
      MagicEquipmentService rig,
      SpellEquipmentService equipment,
      DefaultSpellService spells,
      ManaService mana,
      CircuitService circuits) {
    this.plugin = plugin;
    this.rig = rig;
    this.equipment = equipment;
    this.spells = spells;
    this.mana = mana;
    this.circuits = circuits;
    disabled = new DisabledRegionPolicy(plugin);
    instanceKey = new NamespacedKey(plugin, "spell_equipment_instance");
    mana.reserveProvider(rig::reserve);
    spells.equipmentSignals(this::signal);
    spells.incomingEquipment(this::incomingMagic);
    Bukkit.getPluginManager().registerEvents(this, plugin);
    ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
  }

  private String id(ItemStack item) {
    if (item != null
        && item.hasItemMeta()
        && !equipment.isEquipment(item)
        && equipment.isBoundSword(item))
      return Objects.toString(
          item.getItemMeta()
              .getPersistentDataContainer()
              .get(new NamespacedKey(plugin, "sword_spell_instance"), PersistentDataType.STRING),
          "");
    return item == null || !item.hasItemMeta()
        ? ""
        : Objects.toString(
            item.getItemMeta()
                .getPersistentDataContainer()
                .get(instanceKey, PersistentDataType.STRING),
            "");
  }

  private SpellEquipmentService.OwnedEquipment held(Player player) {
    return rig.find(player, id(player.getInventory().getItemInMainHand()));
  }

  private List<SpellEquipmentService.OwnedEquipment> active(Player player) {
    var all = rig.owned(player);
    Set<String> physical = new HashSet<>();
    for (ItemStack item : player.getInventory().getArmorContents()) physical.add(id(item));
    physical.add(id(player.getInventory().getItemInOffHand()));
    var result = new LinkedHashMap<String, SpellEquipmentService.OwnedEquipment>();
    for (var item : all) if (physical.contains(item.instance())) result.put(item.instance(), item);
    for (var link : rig.state(player).slots().entrySet())
      for (var item : all)
        if (item.instance().equals(link.getValue()) && link.getKey().accepts(item.kind()))
          result.put(item.instance(), item);
    return result.values().stream()
        .sorted(
            Comparator.comparingDouble((SpellEquipmentService.OwnedEquipment item) ->
                    rig.settings(player, item.instance()).number("priority", 50))
                .reversed()
                .thenComparing(SpellEquipmentService.OwnedEquipment::instance))
        .toList();
  }

  private Circuit circuit(Player player, String entry) {
    try {
      String[] parts = entry.split("@", 2);
      return circuits
          .getCircuit(UUID.fromString(parts[0]))
          .filter(c ->
              c.ownerId().equals(player.getUniqueId()) && c.revision() == Long.parseLong(parts[1]))
          .orElse(null);
    } catch (RuntimeException invalid) {
      return null;
    }
  }

  private boolean allowed(Player player) {
    return player.hasPermission("monaspellforge.use")
        && player.isOnline()
        && !player.isDead()
        && !disabled.blocks(player.getLocation());
  }

  private boolean ready(Player player, SpellEquipmentService.OwnedEquipment item, int slot) {
    return System.currentTimeMillis()
        >= cooldowns.getOrDefault(player.getUniqueId() + ":" + item.instance() + ":" + slot, 0L);
  }

  private boolean support(Circuit circuit, String kind, EquipmentSettings settings) {
    if (settings.text("mode", "DEFAULT").equals("ATTACK")) return false;
    if (settings.text("mode", "DEFAULT").equals("SUPPORT") || kind.equals("SCEPTER")) return true;
    return circuit.nodes().stream()
            .anyMatch(n -> Set.of("HEAL", "VITALITY").contains(n.fragmentId()))
        || circuit.nodes().stream()
                .anyMatch(n -> Set.of("BARRIER", "CLEANSE").contains(n.fragmentId()))
            && circuit.nodes().stream()
                .noneMatch(n ->
                    net.monacraft.spellforge.catalog.FragmentCatalog.ELEMENTS.contains(
                        n.fragmentId()));
  }

  private boolean fire(
      Player player,
      SpellEquipmentService.OwnedEquipment item,
      int slot,
      EventContext event,
      Focus focus,
      boolean automatic) {
    if (!allowed(player)
        || casting.contains(player.getUniqueId())
        || slot < 0
        || slot >= item.capacity()
        || !ready(player, item, slot)) return false;
    var settings = rig.settings(player, item.instance());
    if (automatic && !settings.flag("enabled", true)) return false;
    Circuit circuit = slot < item.slots().size() ? circuit(player, item.slots().get(slot)) : null;
    if (slot < item.slots().size() && circuit == null) return false;
    boolean fallback = circuit == null;
    var socketProfile =
        settings.with(
            "reserve",
            Double.toString(Math.max(rig.reserve(player), settings.number("reserve", 0))));
    boolean buffered = settings.text("mode", "").equals("BUFFERED") && event.origin() != null;
    try (var socket =
        rig.sockets().plan(player, item, socketProfile, event.emergency(), buffered)) {
      if (circuit == null) circuit = socket.fallbackCircuit();
      if (circuit == null) return false;
      if (item.kind().equals("SPELLCASTER") && !socket.has(EquipmentDefinitions.Stone.SPELL)) {
        if (!automatic) player.sendMessage(Component.text("魔導銃には術式石を装填してください", NamedTextColor.RED));
        return false;
      }
      boolean support = support(circuit, item.kind(), settings);
      if (item.kind().equals("SCEPTER") && support)
        circuit = SpellEquipmentService.adapted(circuit, null, SpellEquipmentService.Kind.SCEPTER);
      if (item.kind().equals("PHILOSOPHERS_STONE") && item.stage() >= 3)
        circuit = equipment.attributeCircuit(player, item.instance(), circuit);
      if (item.kind().equals("MIRROR") && settings.text("mode", "REFLECT").equals("RECORD")) {
        String recorded = rig.runtimeValue(player, item.instance(), "mirror_element").orElse("");
        if (net.monacraft.spellforge.catalog.FragmentCatalog.ELEMENTS.contains(recorded))
          circuit = SpellEquipmentService.adapted(circuit, recorded, null);
      }
      UUID target = item.kind().equals("SCEPTER") && !support ? null : event.target();
      if (support
          && (target == null
              || !(Bukkit.getEntity(target) instanceof Player ally)
              || ally != player && !DefaultSpellService.allied(player, ally)))
        target = player.getUniqueId();
      if (item.kind().equals("WAND")
          && target == null
          && !support
          && circuit.nodes().stream()
              .noneMatch(n -> Set.of("AREA_TARGETS", "SELF", "ALLIES").contains(n.fragmentId()))) {
        var hit =
            player
                .getWorld()
                .rayTrace(
                    player.getEyeLocation(),
                    player.getEyeLocation().getDirection(),
                    48,
                    FluidCollisionMode.NEVER,
                    true,
                    .15,
                    e -> e instanceof LivingEntity && e != player);
        target =
            hit == null || hit.getHitEntity() == null
                ? new UUID(0, 0)
                : hit.getHitEntity().getUniqueId();
      }
      Map<String, Double> inputs = new HashMap<>(event.inputs());
      if (item.kind().equals("SCYTHE")) inputs.put("max_targets", 5.0);
      if (socket.has(EquipmentDefinitions.Stone.RESONANCE)) inputs.put("reaction_bonus", 1.25);
      var context =
          new EquipmentCastContext(
              focus.power() * socket.power(),
              focus.range(),
              focus.speed(),
              focus.mana() * socket.manaMultiplier(),
              event.origin(),
              target,
              support,
              event.emergency(),
              Math.max(rig.reserve(player), settings.number("reserve", 0)),
              inputs,
              socket);
      net.monacraft.spellforge.api.SpellService.CastResult result;
      casting.add(player.getUniqueId());
      try {
        result = spells.castEquipment(player, circuit, context);
      } finally {
        casting.remove(player.getUniqueId());
      }
      double consumed = socket.paid();
      rig.history(player, item.kind(), circuit.name(), event.trigger(), consumed, result.code());
      if (!result.accepted()) {
        if (!automatic) player.sendMessage(Component.text(result.message(), NamedTextColor.RED));
        return false;
      }
      socket.consumeEffects(fallback);
      if (item.kind().equals("SPELLCASTER")) socket.useFamily(EquipmentDefinitions.Stone.SPELL);
      socket.commit();
      equipment.recordEquipmentCast(player, item.instance());
      double minimum = EquipmentDefinitions.defaultCooldown(item.kind());
      double seconds = Math.max(minimum, settings.number("cooldown", minimum));
      if (automatic) seconds = Math.max(seconds, Math.min(60, consumed / 20));
      cooldowns.put(
          player.getUniqueId() + ":" + item.instance() + ":" + slot,
          System.currentTimeMillis() + Math.max(100, (long) (seconds * 1000)));
      if (item.kind().equals("CRYSTAL")
          || item.kind().equals("AMULET") && settings.flag("consumable", false))
        consumeItem(player, item.instance());
      if (item.kind().equals("RING")
          && rig.state(player).resonance()
          && settings.flag("resonance", true)) {
        var stone = rig.linked(player, Slot.SPECIAL);
        if (stone != null
            && stone.kind().equals("PHILOSOPHERS_STONE")
            && rig.settings(player, stone.instance()).flag("resonance", true))
          equipment.depositMana(player, stone.instance(), 25);
      }
      if (automatic && !fallback) reactive(player, item, event, settings);
      return true;
    }
  }

  private void reactive(
      Player player,
      SpellEquipmentService.OwnedEquipment item,
      EventContext event,
      EquipmentSettings settings) {
    if (!Set.of("DAMAGE_TAKEN", "ON_LOW_HP", "ON_LOW_MANA", "LETHAL_DAMAGE", "ON_BLOCK")
        .contains(event.trigger())) return;
    try (var plan =
        rig.sockets()
            .plan(
                player,
                item,
                settings.with(
                    "reserve",
                    Double.toString(Math.max(rig.reserve(player), settings.number("reserve", 0)))),
                event.emergency(),
                false)) {
      Circuit body = plan.reactiveCircuit();
      if (body == null) return;
      boolean friendly = support(body, item.kind(), settings);
      var context =
          new EquipmentCastContext(
              plan.power(),
              1,
              1,
              plan.manaMultiplier(),
              event.origin(),
              friendly ? player.getUniqueId() : event.target(),
              friendly,
              event.emergency(),
              Math.max(rig.reserve(player), settings.number("reserve", 0)),
              event.inputs(),
              plan);
      net.monacraft.spellforge.api.SpellService.CastResult result;
      casting.add(player.getUniqueId());
      try {
        result = spells.castEquipment(player, body, context);
      } finally {
        casting.remove(player.getUniqueId());
      }
      rig.history(player, item.kind(), body.name(), "REACTIVE_STONE", plan.paid(), result.code());
      if (result.accepted()) {
        plan.useFamily(EquipmentDefinitions.Stone.REACTIVE);
        plan.consumeEffects(false);
        plan.commit();
      }
    }
  }

  private boolean manual(
      Player player, SpellEquipmentService.OwnedEquipment item, EventContext event, Focus focus) {
    int slot = equipment.selectedOwnedIndex(player, item.instance());
    return fire(player, item, slot, event, focus, false);
  }

  private void event(Player player, EventContext event) {
    if (!allowed(player)
        || casting.contains(player.getUniqueId())
        || !dispatching.add(player.getUniqueId())) return;
    try {
      for (var item : active(player)) {
        var profile = rig.settings(player, item.instance());
        if (item.kind().equals("BOOTS")
            && event.trigger().equals("LAND")
            && profile.flag("enabled", true)
            && profile.text("mode", "").equals("RIGHT")) bracelet(player, item, true);
        for (int slot = 0; slot < Math.max(1, item.slots().size()); slot++) {
          String trigger =
              profile.text(
                  "trigger." + slot,
                  EquipmentDefinitions.defaultTrigger(item.kind(), slot, item.slots().size()));
          if (!trigger.equals(event.trigger())) continue;
          if (trigger.equals("ON_LOW_HP")
                  && event.inputs().getOrDefault("hp_ratio", 1.0)
                      >= profile.number("threshold", .25)
              || trigger.equals("ON_LOW_MANA")
                  && event.inputs().getOrDefault("mana_ratio", 1.0)
                      >= profile.number("threshold", .25)) continue;
          if (item.kind().equals("PHILOSOPHERS_STONE") && item.stage() < 5) continue;
          fire(player, item, slot, event, new Focus(1, 1, 1, 1), true);
        }
      }
      resonance(player, event);
    } finally {
      dispatching.remove(player.getUniqueId());
    }
  }

  void signal(Player player, String signal) {
    if (signal.equals("ON_BARRIER_BREAK") || signal.equals("ON_ELEMENT_REACTION"))
      event(
          player,
          new EventContext(signal, attackers.get(player.getUniqueId()), null, Map.of(), false));
  }

  private void resonance(Player player, EventContext event) {
    if (!rig.state(player).resonance()) return;
    var items =
        active(player).stream()
            .filter(item ->
                rig.settings(player, item.instance()).flag("enabled", true)
                    && rig.settings(player, item.instance()).flag("resonance", true))
            .toList();
    if (event.trigger().equals("LAND") && items.stream().anyMatch(i -> i.kind().equals("BOOTS")))
      for (var item : items)
        if (item.kind().equals("BRACELET")
            && rig.settings(player, item.instance()).text("trigger.0", "MANUAL").equals("LAND"))
          bracelet(player, item, true);
    if (event.trigger().equals("ON_BLOCK")
        && items.stream().anyMatch(i -> i.kind().equals("SHIELD")))
      for (var item : items)
        if (item.kind().equals("RING"))
          fire(
              player,
              item,
              equipment.selectedOwnedIndex(player, item.instance()),
              event,
              new Focus(1, 1, 1, 1.1),
              true);
    if (event.trigger().equals("ON_BARRIER_BREAK")
        && items.stream().anyMatch(i -> i.kind().equals("CHESTPLATE")))
      for (var item : items)
        if (item.kind().equals("AMULET"))
          fire(
              player,
              item,
              0,
              new EventContext(
                  "GUARDIAN_RESONANCE", player.getUniqueId(), null, event.inputs(), true),
              new Focus(1, 1, 1, 1.15),
              true);
  }

  private void consumeItem(Player player, String instance) {
    for (int i = 0; i < player.getInventory().getSize(); i++) {
      ItemStack item = player.getInventory().getItem(i);
      if (id(item).equals(instance)) {
        player.getInventory().setItem(i, null);
        return;
      }
    }
  }

  boolean interact(PlayerInteractEvent event) {
    if (event.getHand() != EquipmentSlot.HAND) return false;
    Player player = event.getPlayer();
    ItemStack source = event.getItem();
    if (!equipment.isEquipment(source)
        && !equipment.isBoundSword(source)
        && equipment.hasOffhandGlove(player)) source = player.getInventory().getItemInOffHand();
    if (!equipment.isEquipment(source) && !equipment.isBoundSword(source)) return false;
    var item = rig.find(player, id(source));
    if (item == null) {
      event.setCancelled(true);
      return true;
    }
    boolean
        right =
            event.getAction() == Action.RIGHT_CLICK_AIR
                || event.getAction() == Action.RIGHT_CLICK_BLOCK,
        left =
            event.getAction() == Action.LEFT_CLICK_AIR
                || event.getAction() == Action.LEFT_CLICK_BLOCK;
    if (!right && !left) return true;
    var profile = rig.settings(player, item.instance());
    if (player.isSneaking() && right) {
      charges.remove(player.getUniqueId());
      event.setCancelled(true);
      if (item.kind().equals("GRIMOIRE")) picker(player, item, false);
      else if (item.kind().equals("SCEPTER")) picker(player, item, true);
      else rig.openDetail(player, item.instance());
      return true;
    }
    if (left) {
      if (player.isSneaking()
          && Set.of("GAUNTLET", "CAGE", "COMPASS", "CHRONOMETER", "MIRROR").contains(item.kind())) {
        event.setCancelled(true);
        int index =
            item.kind().equals("GAUNTLET") && item.slots().size() > 1
                ? 1
                : equipment.selectedOwnedIndex(player, item.instance());
        fire(player, item, index, EventContext.manual(), new Focus(1, .5, 1, 1), false);
        return true;
      }
      if (item.kind().equals("BRACELET")) {
        event.setCancelled(true);
        bracelet(player, item, player.isSneaking());
        return true;
      }
      if (Set.of("ORB", "TOTEM", "TALISMAN", "RITUAL_TABLET").contains(item.kind())
          && removePlaced(player, item.instance())) {
        event.setCancelled(true);
        return true;
      }
      if (Set.of("DAGGER", "GAUNTLET", "SCYTHE", "SPEAR", "SWORD").contains(item.kind())
          && !player.isSneaking()) return true;
      if (item.slots().size() > 1) {
        event.setCancelled(true);
        int next =
            (equipment.selectedOwnedIndex(player, item.instance()) + 1) % item.slots().size();
        equipment.selectOwned(player, item.instance(), item.slots().get(next).split("@", 2)[0]);
      }
      return true;
    }
    if (item.kind().equals("STAFF")) {
      if (!item.slots().isEmpty() && allowed(player)) {
        charges.put(player.getUniqueId(), new Charge(item.instance(), Bukkit.getCurrentTick()));
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.ALLOW);
      } else event.setCancelled(true);
      return true;
    }
    if (item.kind().equals("BOW")) return true;
    if (item.kind().equals("SHIELD") || item.kind().equals("MIRROR")) {
      event.setUseInteractedBlock(Event.Result.DENY);
      event.setUseItemInHand(Event.Result.ALLOW);
      return true;
    }
    if (item.kind().equals("SWORD")
        && (profile.text("mode", "RIGHT").equals("HIT")
            || profile.text("trigger.0", "MANUAL").equals("ON_HIT"))) return true;
    event.setCancelled(true);
    if (!allowed(player)) return true;
    if (Set.of("ORB", "TOTEM", "TALISMAN", "RITUAL_TABLET").contains(item.kind())) {
      Location origin =
          event.getClickedBlock() == null
              ? null
              : event
                  .getClickedBlock()
                  .getRelative(event.getBlockFace())
                  .getLocation()
                  .add(.5, .3, .5);
      place(player, item, origin);
      return true;
    }
    if (item.kind().equals("BRACELET")) {
      bracelet(player, item, true);
      return true;
    }
    if (item.kind().equals("COMPASS")) {
      compass(player, item);
      return true;
    }
    if (item.kind().equals("CAGE")) {
      cage(player, item);
      return true;
    }
    if (item.kind().equals("CHRONOMETER")) {
      delay(player, item);
      return true;
    }
    if (item.kind().equals("WAND")) {
      String key = player.getUniqueId() + ":" + item.instance();
      Heat previous = heat.get(key);
      long now = System.currentTimeMillis();
      int count =
          previous != null && now - previous.at < 650 ? Math.min(20, previous.shots + 1) : 0;
      Circuit circuit =
          item.slots().isEmpty()
              ? null
              : circuit(
                  player, item.slots().get(equipment.selectedOwnedIndex(player, item.instance())));
      if (manual(
          player,
          item,
          EventContext.manual(),
          EquipmentDynamics.wand(circuit == null ? 12 : circuit.nodes().size(), count)))
        heat.put(key, new Heat(count, now));
      return true;
    }
    if (item.kind().equals("SCEPTER")) {
      UUID target = supportTargets.get(item.instance());
      manual(
          player,
          item,
          new EventContext("MANUAL", target, null, Map.of(), false),
          new Focus(1.25, 1.3, 1, 1.25));
      return true;
    }
    if (item.kind().equals("GAUNTLET")) {
      manual(
          player,
          item,
          new EventContext(
              "PALM",
              null,
              null,
              Map.of(
                  "combo",
                  (double)
                      combos
                          .getOrDefault(player.getUniqueId(), new Combo(player.getUniqueId(), 0, 0))
                          .remaining(System.currentTimeMillis())),
              false),
          new Focus(1.1, .35, 1, 1));
      return true;
    }
    if (item.kind().equals("GRIMOIRE") && profile.values().containsKey("chain")) {
      chain(player, item);
      return true;
    }
    if (item.kind().equals("PHILOSOPHERS_STONE")
        && item.stage() >= 5
        && profile.values().containsKey("chain")) {
      chain(player, item);
      return true;
    }
    if (item.kind().equals("SPEAR")) {
      dash(player, item);
      return true;
    }
    manual(player, item, EventContext.manual(), new Focus(1, 1, 1, 1));
    return true;
  }

  void chain(Player player, SpellEquipmentService.OwnedEquipment item) {
    if (!Set.of("GRIMOIRE", "RITUAL_TABLET", "PHILOSOPHERS_STONE").contains(item.kind())
        || item.kind().equals("PHILOSOPHERS_STONE") && item.stage() < 5) return;
    String chain = rig.settings(player, item.instance()).text("chain", "1,2");
    for (String part : chain.split(",")) {
      int slot = Integer.parseInt(part) - 1;
      if (slot >= item.slots().size()) continue;
      if (!fire(
          player,
          item,
          slot,
          new EventContext("CHAIN", null, null, Map.of(), false),
          new Focus(1, 1, 1, 1.25),
          false)) break;
    }
  }

  private void tick() {
    ticks++;
    for (var entry : new ArrayList<>(charges.entrySet())) {
      Player player = Bukkit.getPlayer(entry.getKey());
      Charge charge = entry.getValue();
      var item = player == null ? null : held(player);
      if (player == null
          || item == null
          || !item.instance().equals(charge.instance)
          || !allowed(player)) {
        charges.remove(entry.getKey());
        continue;
      }
      double ratio = EquipmentDynamics.charge(Bukkit.getCurrentTick() - charge.start, charge.lost);
      if (ticks % 10 == 0) {
        double radius = .6 + ratio;
        for (int i = 0; i < 24; i++) {
          double a = i * Math.PI / 12;
          player.spawnParticle(
              Particle.ENCHANT,
              player.getLocation().add(Math.cos(a) * radius, .15, Math.sin(a) * radius),
              1,
              0,
              0,
              0,
              0);
        }
        if (ratio >= 1 && !charge.announced) {
          charge.announced = true;
          player.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, .4f, 1.6f);
        }
      }
    }
    if (ticks % 5 != 0) return;
    long now = System.currentTimeMillis();
    for (Player player : Bukkit.getOnlinePlayers()) {
      if (!allowed(player)) continue;
      for (var item : active(player)) {
        var profile = rig.settings(player, item.instance());
        double
            hp =
                player.getHealth()
                    / Math.max(1, player.getAttribute(Attribute.MAX_HEALTH).getValue()),
            mp = mana.current(player) / Math.max(1, mana.capacity(player));
        for (String signal : List.of("ON_LOW_HP", "ON_LOW_MANA")) {
          double ratio = signal.equals("ON_LOW_HP") ? hp : mp;
          String key = player.getUniqueId() + ":" + item.instance() + ":" + signal;
          boolean low = ratio < profile.number("threshold", .25),
              before = conditions.put(key, low) == Boolean.TRUE;
          if (low && !before)
            event(
                player,
                new EventContext(
                    signal,
                    player.getUniqueId(),
                    null,
                    Map.of("hp_ratio", hp, "mana_ratio", mp),
                    signal.equals("ON_LOW_HP")));
        }
        if (item.kind().equals("CHRONOMETER")) periodic(player, item, now);
        if (item.kind().equals("HELMET") && ticks % 40 == 0) observe(player, item);
      }
    }
    tickPlaced(now);
    tickShots(now);
    cooldowns.entrySet().removeIf(e -> e.getValue() + 300000 < now);
    heat.entrySet().removeIf(e -> e.getValue().at + 10000 < now);
  }

  @EventHandler
  public void release(io.papermc.paper.event.player.PlayerStopUsingItemEvent event) {
    Player player = event.getPlayer();
    Charge charge = charges.remove(player.getUniqueId());
    var item = held(player);
    if (charge == null
        || item == null
        || !item.instance().equals(charge.instance)
        || !id(event.getItem()).equals(charge.instance)) return;
    double ratio =
        EquipmentDynamics.charge(
            Math.min(event.getTicksHeldFor(), Bukkit.getCurrentTick() - charge.start), charge.lost);
    manual(
        player,
        item,
        new EventContext("CHARGED_RELEASE", null, null, Map.of("charge", ratio), false),
        EquipmentDynamics.staff(ratio));
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void beforeDamage(EntityDamageEvent event) {
    if (!(event.getEntity() instanceof Player player)) return;
    combat.put(player.getUniqueId(), System.currentTimeMillis());
    Charge charge = charges.get(player.getUniqueId());
    if (charge != null) {
      charge.lost += Math.max(5, (Bukkit.getCurrentTick() - charge.start - charge.lost) / 4);
      charge.announced = false;
    }
    UUID attacker = null;
    if (event instanceof EntityDamageByEntityEvent by) {
      Entity source = by.getDamager();
      if (source instanceof Projectile projectile
          && projectile.getShooter() instanceof Entity shooter) source = shooter;
      attacker = source.getUniqueId();
      attackers.put(player.getUniqueId(), attacker);
    }
    double blocked =
        event.isApplicable(EntityDamageEvent.DamageModifier.BLOCKING)
            ? -event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING)
            : 0;
    if (blocked > 0)
      event(
          player,
          new EventContext("ON_BLOCK", attacker, null, Map.of("blocked_damage", blocked), false));
    if (event.getFinalDamage() >= player.getHealth() + player.getAbsorptionAmount())
      event(
          player,
          new EventContext(
              "LETHAL_DAMAGE",
              player.getUniqueId(),
              null,
              Map.of("damage", event.getFinalDamage()),
              true));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void damage(EntityDamageEvent event) {
    if (event.getEntity() instanceof Player player && event.getFinalDamage() > 0)
      event(
          player,
          new EventContext(
              "DAMAGE_TAKEN",
              attackers.get(player.getUniqueId()),
              null,
              Map.of("damage", event.getFinalDamage()),
              false));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void melee(EntityDamageByEntityEvent event) {
    if (!(event.getDamager() instanceof Player player)
        || !(event.getEntity() instanceof LivingEntity target)
        || dispatching.contains(player.getUniqueId())) return;
    var item = held(player);
    if (item == null && player.getInventory().getItemInMainHand().getType().isAir()) {
      var off = rig.find(player, id(player.getInventory().getItemInOffHand()));
      if (off != null && off.kind().equals("GAUNTLET")) item = off;
    }
    if (item == null
        || !Set.of("GAUNTLET", "DAGGER", "SCYTHE", "SPEAR", "SWORD").contains(item.kind())) return;
    if (item.kind().equals("SWORD")
        && !rig.settings(player, item.instance()).text("mode", "RIGHT").equals("HIT")
        && !rig.settings(player, item.instance()).text("trigger.0", "MANUAL").equals("ON_HIT"))
      return;
    int tick = Bukkit.getCurrentTick();
    if (item.kind().equals("SCYTHE")) {
      Integer prior = meleeTicks.put(player.getUniqueId(), tick);
      if (prior != null && prior == tick) return;
    }
    combat.put(player.getUniqueId(), System.currentTimeMillis());
    Combo combo =
        Combo.hit(
            combos.get(player.getUniqueId()), target.getUniqueId(), System.currentTimeMillis());
    combos.put(player.getUniqueId(), combo);
    if (item.kind().equals("GAUNTLET") && combo.count() % 2 == 0) {
      var off = rig.find(player, id(player.getInventory().getItemInOffHand()));
      if (off != null && off.kind().equals("GAUNTLET")) item = off;
    }
    Focus focus =
        item.kind().equals("DAGGER")
            ? EquipmentDynamics.dagger(combo.count())
            : new Focus(
                1,
                item.kind().equals("SCYTHE") ? 1.5 : 1,
                1,
                item.kind().equals("SCYTHE") ? 1.3 : 1);
    Location origin = item.kind().equals("SCYTHE") ? target.getLocation() : null;
    UUID victim = item.kind().equals("SCYTHE") ? null : target.getUniqueId();
    dispatching.add(player.getUniqueId());
    try {
      manual(
          player,
          item,
          new EventContext(
              "ON_HIT",
              victim,
              origin,
              Map.of("combo", (double) combo.count(), "damage", event.getFinalDamage()),
              false),
          focus);
    } finally {
      dispatching.remove(player.getUniqueId());
    }
    event(
        player,
        new EventContext(
            "ON_COMBO",
            target.getUniqueId(),
            null,
            Map.of("combo", (double) combo.count()),
            false));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void jump(com.destroystokyo.paper.event.player.PlayerJumpEvent event) {
    event(event.getPlayer(), new EventContext("ON_JUMP", null, null, Map.of(), false));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void sprint(PlayerToggleSprintEvent event) {
    if (event.isSprinting()) {
      sprintOrigins.put(event.getPlayer().getUniqueId(), event.getPlayer().getLocation());
      event(event.getPlayer(), new EventContext("ON_SPRINT_START", null, null, Map.of(), false));
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void move(PlayerMoveEvent event) {
    if (event.getTo() == null || event.getFrom().getY() == event.getTo().getY()) return;
    Player player = event.getPlayer();
    UUID id = player.getUniqueId();
    falling.merge(id, (double) player.getFallDistance(), Math::max);
    boolean ground = player.isOnGround(), before = grounded.put(id, ground) == Boolean.TRUE;
    if (ground && !before) {
      double distance = falling.getOrDefault(id, 0.0);
      falling.remove(id);
      if (distance >= 2)
        event(
            player, new EventContext("LAND", null, null, Map.of("fall_distance", distance), false));
    }
  }

  private void periodic(Player player, SpellEquipmentService.OwnedEquipment item, long now) {
    String key = player.getUniqueId() + ":" + item.instance() + ":periodic";
    if (now < cooldowns.getOrDefault(key, 0L)) return;
    cooldowns.put(
        key, now + (long) (rig.settings(player, item.instance()).number("interval", 2) * 1000));
    for (int i = 0; i < item.slots().size(); i++)
      if (rig.settings(player, item.instance())
          .text(
              "trigger." + i,
              EquipmentDefinitions.defaultTrigger(item.kind(), i, item.slots().size()))
          .equals("PERIODIC_SIGNAL"))
        fire(
            player,
            item,
            i,
            new EventContext("PERIODIC_SIGNAL", null, null, Map.of(), false),
            new Focus(1, 1, 1, 1),
            true);
  }

  private void observe(Player player, SpellEquipmentService.OwnedEquipment item) {
    boolean walls = rig.settings(player, item.instance()).flag("through_walls", false);
    double radius = rig.settings(player, item.instance()).number("radius", 16);
    LivingEntity target =
        player.getNearbyEntities(radius, 8, radius).stream()
            .filter(Mob.class::isInstance)
            .map(LivingEntity.class::cast)
            .filter(e -> walls || player.hasLineOfSight(e))
            .min(
                Comparator.comparingDouble(
                    e -> e.getLocation().distanceSquared(player.getLocation())))
            .orElse(null);
    if (target == null) {
      equipment.observation(player, null);
      return;
    }
    String effects =
        target.getActivePotionEffects().stream()
            .limit(3)
            .map(e -> e.getType().getKey().getKey())
            .reduce((a, b) -> a + "," + b)
            .orElse("なし");
    double max =
        target.getAttribute(Attribute.MAX_HEALTH) == null
            ? 20
            : target.getAttribute(Attribute.MAX_HEALTH).getValue();
    equipment.observation(
        player,
        Component.text(
            "観測: "
                + target.getName()
                + " HP "
                + Math.round(target.getHealth() / Math.max(1, max) * 100)
                + "% / "
                + Math.round(target.getLocation().distance(player.getLocation()))
                + "m / "
                + effects,
            NamedTextColor.AQUA));
  }

  private double incomingMagic(Player caster, Player player, double damage, CompiledSpell spell) {
    if (reflecting.contains(caster.getUniqueId())
        || reflecting.contains(player.getUniqueId())
        || !player.isBlocking()
        || !allowed(player)) return damage;
    Vector toward =
        caster.getLocation().toVector().subtract(player.getLocation().toVector()).setY(0);
    if (toward.lengthSquared() < .001
        || player.getLocation().getDirection().setY(0).normalize().dot(toward.normalize()) < .1)
      return damage;
    var item = rig.find(player, id(player.getInventory().getItemInOffHand()));
    if (item == null) item = held(player);
    if (item == null
        || !Set.of("MIRROR", "SHIELD").contains(item.kind())
        || !ready(player, item, -1)) return damage;
    if(!rig.settings(player,item.instance()).flag("enabled",true)||!spells.equipmentPrimitiveBudget(player,8))return damage;
    if (!mana.consume(
        player,
        Math.max(5, Math.min(50, damage * .05)),
        false,
        rig.settings(player, item.instance()).number("reserve", 0))) return damage;
    cooldowns.put(
        player.getUniqueId() + ":" + item.instance() + ":-1", System.currentTimeMillis() + 1000);
    if (item.kind().equals("SHIELD")) return damage * .75;
    if (rig.settings(player, item.instance()).text("mode", "REFLECT").equals("RECORD")) {
      String element =
          spell.executionOrder().stream()
              .map(CircuitNode::fragmentId)
              .filter(net.monacraft.spellforge.catalog.FragmentCatalog.ELEMENTS::contains)
              .findFirst()
              .orElse("ARCANE");
      rig.runtimeValue(player, item.instance(), "mirror_element", element);
      return damage * .5;
    }
    if (protection.canAffect(player, caster)) {
      reflecting.add(player.getUniqueId());
      try {
        spells.reflectedEquipmentDamage(player, caster, damage * .35);
      } finally {
        reflecting.remove(player.getUniqueId());
      }
    }
    return damage * .65;
  }

  private Location anchor(Player player, String instance) {
    String key = player.getUniqueId() + ":" + instance;
    Location cached = anchors.get(key);
    if (cached != null) return cached.clone();
    try {
      String raw = rig.runtimeValue(player, instance, "anchor").orElse("");
      if (raw.isBlank()) return null;
      var values = raw.split(",");
      World world = Bukkit.getWorld(UUID.fromString(values[0]));
      if (world == null) return null;
      Location found =
          new Location(
              world,
              Double.parseDouble(values[1]),
              Double.parseDouble(values[2]),
              Double.parseDouble(values[3]),
              Float.parseFloat(values[4]),
              Float.parseFloat(values[5]));
      anchors.put(key, found);
      return found.clone();
    } catch (RuntimeException error) {
      return null;
    }
  }

  private void anchor(Player player, String instance, Location point) {
    rig.runtimeValue(
        player,
        instance,
        "anchor",
        point.getWorld().getUID()
            + ","
            + point.getX()
            + ","
            + point.getY()
            + ","
            + point.getZ()
            + ","
            + point.getYaw()
            + ","
            + point.getPitch());
    anchors.put(player.getUniqueId() + ":" + instance, point.clone());
  }

  void recordEquipmentAnchor(Player player, SpellEquipmentService.OwnedEquipment item) {
    if (!Set.of("BRACELET", "BOOTS", "COMPASS").contains(item.kind()))
      throw new IllegalArgumentException("帰還地点に対応しない装備です");
    anchor(player, item.instance(), player.getLocation());
    if (rig.sockets().linked(player, item, rig.settings(player, item.instance())).stream()
        .anyMatch(s -> s.kind() == NeutralMagicStoneService.StoneKind.ANCHOR))
      rig.sockets().recordAnchor(player, item, rig.settings(player, item.instance()));
    player.sendMessage(Component.text("現在位置を記録しました", NamedTextColor.AQUA));
  }

  void returnEquipmentAnchor(Player player, SpellEquipmentService.OwnedEquipment item) {
    if (!Set.of("BRACELET", "BOOTS", "COMPASS").contains(item.kind()))
      throw new IllegalArgumentException("帰還に対応しない装備です");
    bracelet(player, item, true);
  }

  private void bracelet(
      Player player, SpellEquipmentService.OwnedEquipment item, boolean returning) {
    var settings = rig.settings(player, item.instance());
    if (!returning) {
      recordEquipmentAnchor(player, item);
      return;
    }
    try (var wallet =
        rig.sockets()
            .plan(
                player,
                item,
                settings.with(
                    "reserve",
                    Double.toString(Math.max(rig.reserve(player), settings.number("reserve", 0)))),
                false,
                false)) {
      Location previous = wallet.anchorLocation();
      if (previous == null) previous = anchor(player, item.instance());
      if (previous == null) previous = equipment.legacyAnchor(player);
      if (previous == null) {
        wallet.close();
        recordEquipmentAnchor(player, item);
        return;
      }
      double range =
          settings.number("distance", 128)
              * (wallet.has(EquipmentDefinitions.Stone.ANCHOR) ? 1.5 : 1);
      Location target = safeReturn(player, previous, Math.min(256, range));
      if (target == null) {
        player.sendMessage(Component.text("同じワールドの安全な帰還先が見つかりません", NamedTextColor.RED));
        return;
      }
      double cost =
          System.currentTimeMillis() - combat.getOrDefault(player.getUniqueId(), 0L) < 10000
              ? 40
              : 15;
      if (!ready(player, item, -2) || !wallet.debit(cost)) return;
      if (!player.teleport(target)) return;
      wallet.useFamily(EquipmentDefinitions.Stone.ANCHOR);
      wallet.commit();
      cooldowns.put(
          player.getUniqueId() + ":" + item.instance() + ":-2", System.currentTimeMillis() + 10000);
    }
  }

  Location safeStoneReturn(Player player, Location target, double distance) {
    return safeReturn(player, target, distance);
  }

  private Location safeReturn(Player player, Location target, double distance) {
    if (!target.getWorld().equals(player.getWorld())
        || target.distanceSquared(player.getLocation()) > distance * distance
        || !target.isChunkLoaded()
        || disabled.blocks(target)) return null;
    for (int dy = 0; dy <= 3; dy++)
      for (int radius = 0; radius <= 2; radius++)
        for (int dx = -radius; dx <= radius; dx++)
          for (int dz = -radius; dz <= radius; dz++) {
            Location p = target.clone().add(dx, dy, dz);
            if (p.getY() < p.getWorld().getMinHeight()
                || p.getY() + 2 >= p.getWorld().getMaxHeight()
                || !p.isChunkLoaded()
                || disabled.blocks(p)
                || !protection.canBuild(player, p)) continue;
            Material floor = p.clone().subtract(0, 1, 0).getBlock().getType();
            if (p.getBlock().isPassable()
                && p.clone().add(0, 1, 0).getBlock().isPassable()
                && floor.isSolid()
                && !p.getBlock().isLiquid()
                && !p.clone().add(0, 1, 0).getBlock().isLiquid()
                && !Set.of(
                        Material.MAGMA_BLOCK,
                        Material.CACTUS,
                        Material.CAMPFIRE,
                        Material.SOUL_CAMPFIRE)
                    .contains(floor)
                && !Set.of(
                        Material.POWDER_SNOW,
                        Material.FIRE,
                        Material.SOUL_FIRE,
                        Material.SWEET_BERRY_BUSH,
                        Material.NETHER_PORTAL,
                        Material.END_PORTAL,
                        Material.END_GATEWAY)
                    .contains(p.getBlock().getType())) return p;
          }
    return null;
  }

  private void compass(Player player, SpellEquipmentService.OwnedEquipment item) {
    var bracelet = rig.linked(player, Slot.RIGHT_ARM);
    if (bracelet == null) bracelet = rig.linked(player, Slot.LEFT_ARM);
    Location target =
        bracelet == null ? anchor(player, item.instance()) : anchor(player, bracelet.instance());
    if (target == null) target = equipment.legacyAnchor(player);
    if (target == null || !target.getWorld().equals(player.getWorld())) {
      player.sendMessage(Component.text("先に腕輪で同じワールドの地点を記録してください", NamedTextColor.YELLOW));
      return;
    }
    double angle =
        Math.toDegrees(
                Math.atan2(
                    target.getZ() - player.getLocation().getZ(),
                    target.getX() - player.getLocation().getX()))
            - 90
            - player.getLocation().getYaw();
    String arrow =
        Math.abs(Math.IEEEremainder(angle, 360)) < 30
            ? "↑"
            : Math.IEEEremainder(angle, 360) > 0 ? "→" : "←";
    equipment.observation(
        player,
        Component.text(
            "帰還点 " + arrow + " " + Math.round(target.distance(player.getLocation())) + "m",
            NamedTextColor.AQUA));
  }

  private void dash(Player player, SpellEquipmentService.OwnedEquipment item) {
    Vector direction = player.getEyeLocation().getDirection().setY(0);
    if (direction.lengthSquared() < .001) return;
    direction.normalize();
    Location destination = player.getLocation().add(direction.clone().multiply(3));
    if (disabled.blocks(destination)
        || !protection.canBuild(player, destination)
        || !destination.isChunkLoaded()) return;
    Location start = player.getLocation();
    player.setVelocity(direction.multiply(.85).setY(.12));
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              if (!allowed(player) || !start.getWorld().equals(player.getWorld())) return;
              manual(
                  player,
                  item,
                  new EventContext(
                      "DASH",
                      null,
                      null,
                      Map.of("dash_distance", Math.min(8, start.distance(player.getLocation()))),
                      false),
                  new Focus(1.2, 1.1, 1, 1.2));
            },
            3);
  }

  private void delay(Player player, SpellEquipmentService.OwnedEquipment item) {
    if (delayed.containsKey(player.getUniqueId())) return;
    long ticks =
        Math.max(1, (long) (rig.settings(player, item.instance()).number("interval", 2) * 20));
    BukkitTask task =
        Bukkit.getScheduler()
            .runTaskLater(
                plugin,
                () -> {
                  delayed.remove(player.getUniqueId());
                  var current = rig.find(player, item.instance());
                  if (current != null)
                    manual(
                        player,
                        current,
                        new EventContext("DELAYED", null, null, Map.of(), false),
                        new Focus(1, 1, 1, 1.1));
                },
                ticks);
    delayed.put(player.getUniqueId(), task);
  }

  private static final class Picker implements InventoryHolder {
    final UUID owner;
    final Map<Integer, Runnable> actions = new HashMap<>();
    Inventory inventory;

    Picker(UUID owner) {
      this.owner = owner;
    }

    public Inventory getInventory() {
      return inventory;
    }
  }

  private ItemStack icon(Material material, String name, List<String> lore) {
    var item = new ItemStack(material);
    var meta = item.getItemMeta();
    meta.displayName(Component.text(name, NamedTextColor.AQUA));
    meta.lore(lore.stream().map(s -> Component.text(s, NamedTextColor.GRAY)).toList());
    item.setItemMeta(meta);
    return item;
  }

  private void picker(Player player, SpellEquipmentService.OwnedEquipment item, boolean allies) {
    if(bedrock!=null&&bedrock.picker(player,item.instance(),allies))return;
    Picker p = new Picker(player.getUniqueId());
    p.inventory =
        Bukkit.createInventory(
            p, 27, Component.text(allies ? "王笏 — 支援対象" : "魔導書 — 術式選択", NamedTextColor.DARK_AQUA));
    int i = 0;
    if (allies) {
      for (Player target : Bukkit.getOnlinePlayers()) {
        if (target != player
            && (!DefaultSpellService.allied(player, target)
                || !target.getWorld().equals(player.getWorld())
                || target.getLocation().distanceSquared(player.getLocation()) > 24 * 24)) continue;
        int index = i++;
        p.inventory.setItem(
            index,
            icon(
                Material.PLAYER_HEAD,
                target.getName(),
                List.of(
                    "HP: "
                        + Math.round(target.getHealth())
                        + " / "
                        + Math.round(target.getMaxHealth()),
                    "状態異常: "
                        + target.getActivePotionEffects().stream()
                            .map(e -> e.getType().getKey().getKey())
                            .reduce((a, b) -> a + "," + b)
                            .orElse("なし"))));
        p.actions.put(
            index,
            () -> {
              supportTargets.put(item.instance(), target.getUniqueId());
              player.closeInventory();
            });
        if (i >= 18) break;
      }
    } else {
      for (String entry : item.slots()) {
        String circuit = entry.split("@", 2)[0];
        int index = i++;
        p.inventory.setItem(
            index,
            icon(Material.ENCHANTED_BOOK, equipment.ownedCircuitName(entry), List.of("クリックで選択")));
        p.actions.put(
            index,
            () -> {
              equipment.selectOwned(player, item.instance(), circuit);
              player.closeInventory();
            });
      }
      p.inventory.setItem(
          22, icon(Material.LEAD, "登録術式の連携発動", List.of("追加MPを消費", "設定: chain 1,2")));
      p.actions.put(
          22,
          () -> {
            player.closeInventory();
            chain(player, item);
          });
      p.inventory.setItem(24, icon(Material.AMETHYST_SHARD, "創造欠片を確認", List.of("保存・改版したカスタム欠片")));
      p.actions.put(
          24,
          () -> {
            player.closeInventory();
            player.performCommand("msf custom list");
          });
    }
    p.inventory.setItem(26, icon(Material.DIAMOND_CHESTPLATE, "装備の詳細設定", List.of()));
    p.actions.put(26, () -> rig.openDetail(player, item.instance()));
    player.openInventory(p.inventory);
  }

  private BedrockMagicUi bedrock;
  void bedrock(BedrockMagicUi ui){bedrock=ui;}
  void selectSupport(Player player,String instance,UUID id){
    var item=rig.find(player,instance);var target=Bukkit.getPlayer(id);
    if(item==null||!item.kind().equals("SCEPTER")||target==null||!target.getWorld().equals(player.getWorld())||target.getLocation().distanceSquared(player.getLocation())>24*24||(target!=player&&!DefaultSpellService.allied(player,target)))throw new IllegalArgumentException("24ブロック以内の味方を選んでください");
    supportTargets.put(instance,id);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void pickerClick(InventoryClickEvent e) {
    if (!(e.getInventory().getHolder() instanceof Picker picker)) return;
    e.setCancelled(true);
    if (!(e.getWhoClicked() instanceof Player player) || !picker.owner.equals(player.getUniqueId()))
      return;
    Runnable action = picker.actions.get(e.getRawSlot());
    if (action != null)
      rig.later(() -> {
        if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == picker)
          action.run();
      });
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void pickerDrag(InventoryDragEvent e) {
    if (e.getInventory().getHolder() instanceof Picker) e.setCancelled(true);
  }

  private void placeFocus(
      Player player, SpellEquipmentService.OwnedEquipment item, Location requested) {
    if (item.slots().isEmpty()) {
      player.sendMessage(Component.text("先に保存済みの術式を登録してください", NamedTextColor.YELLOW));
      return;
    }
    if (requested == null && !item.kind().equals("ORB")) {
      player.sendMessage(Component.text("ブロックを右クリックして設置してください", NamedTextColor.YELLOW));
      return;
    }
    if (placed.size() >= 128
        || placed.values().stream()
                .filter(p ->
                    p.owner.equals(player.getUniqueId())
                        && p.kind.equals(item.kind())
                        && !p.instance.equals(item.instance()))
                .count()
            >= (item.kind().equals("TALISMAN") ? 3 : 1)) {
      player.sendMessage(Component.text("設置上限に達しています", NamedTextColor.RED));
      return;
    }
    Location origin = requested == null ? player.getLocation().add(1.6, 1.3, 0) : requested.clone();
    if (!origin.isChunkLoaded()
        || disabled.blocks(origin)
        || !protection.canBuild(player, origin)
        || origin.distanceSquared(player.getLocation()) > 36) return;
    var profile = rig.settings(player, item.instance());
    if (!mana.consume(player, 5)) return;
    Placed source = new Placed();
    source.owner = player.getUniqueId();
    source.instance = item.instance();
    source.kind = item.kind();
    source.origin = origin;
    source.expires =
        System.currentTimeMillis()
            + (long)
                (profile.number("duration", item.kind().equals("TALISMAN") ? 300 : 120) * 1000);
    source.next = System.currentTimeMillis() + 2000;
    source.remaining = (int) profile.number("charges", 1);
    source.health = profile.number("durability", 100);
    source.consumable = profile.flag("consumable", false);
    try {
      ItemDisplay display = origin.getWorld().spawn(origin, ItemDisplay.class);
      display.setItemStack(
          new ItemStack(
              item.kind().equals("TALISMAN")
                  ? Material.PAPER
                  : item.kind().equals("ORB")
                      ? Material.HEART_OF_THE_SEA
                      : Material.TOTEM_OF_UNDYING));
      display.setPersistent(false);
      display.setInvulnerable(true);
      display.setTeleportDuration(5);
      display.setInterpolationDuration(5);
      display.setViewRange(.75f);
      source.visual = display;
      if (item.kind().equals("TOTEM") || item.kind().equals("RITUAL_TABLET")) {
        ArmorStand hitbox =
            origin.getWorld().spawn(origin.clone().subtract(0, .5, 0), ArmorStand.class);
        hitbox.setVisible(false);
        hitbox.setSmall(true);
        hitbox.setGravity(false);
        hitbox.setBasePlate(false);
        hitbox.setPersistent(false);
        hitbox.setSilent(true);
        hitbox.setCollidable(false);
        source.hitbox = hitbox;
      }
      if (item.kind().equals("ORB") && requested == null) source.origin = null;
      source.authorized = item;
      Placed old = placed.put(item.instance(), source);
      if (old != null) remove(old);
      if (item.kind().equals("TALISMAN"))
        source.inside =
            nearbyActors(player, source, profile).stream()
                .map(Entity::getUniqueId)
                .collect(java.util.stream.Collectors.toSet());
    } catch (RuntimeException error) {
      remove(source);
      mana.refund(player, 5);
      throw error;
    }
  }

  private List<LivingEntity> nearbyActors(Player owner, Placed source, EquipmentSettings profile) {
    double radius = profile.number("radius", 3);
    String mode = EquipmentDefinitions.talismanMode(profile);
    return source
        .origin
        .getWorld()
        .getNearbyEntities(source.origin, radius, radius, radius)
        .stream()
        .filter(LivingEntity.class::isInstance)
        .map(LivingEntity.class::cast)
        .filter(e ->
            mode.equals("ENEMY")
                ? enemy(owner, e)
                : mode.equals("ALLY")
                    ? e instanceof Player p && p != owner && DefaultSpellService.allied(owner, p)
                    : e == owner)
        .limit(16)
        .toList();
  }

  private boolean enemy(Player owner, LivingEntity e) {
    if (e == owner || e.isDead() || !e.isValid() || e.hasMetadata("NPC")) return false;
    if (e instanceof Player player)
      return !DefaultSpellService.allied(owner, player) && protection.canAffect(owner, player);
    return (e instanceof Monster || !protection.mythicType(e).isEmpty())
        && protection.canAffect(owner, e);
  }

  private void tickPlaced(long now) {
    for (Placed source : new ArrayList<>(placed.values())) {
      Player player = Bukkit.getPlayer(source.owner);
      var item = player == null ? null : rig.find(player, source.instance);
      if (player == null
          || !allowed(player)
          || now >= source.expires
          || item == null && !source.spent) {
        placed.remove(source.instance);
        remove(source);
        continue;
      }
      if (item == null && source.spent) item = source.authorized;
      var profile = rig.settings(player, source.instance);
      Location point = source.origin;
      if (point == null) {
        double phase = ticks * .07;
        point = player.getLocation().add(Math.cos(phase) * 1.6, 1.25, Math.sin(phase) * 1.6);
        if (source.visual != null) source.visual.teleport(point);
      }
      if (!point.getWorld().equals(player.getWorld())
          || !point.isChunkLoaded()
          || point.distanceSquared(player.getLocation())
              > Math.pow(profile.number("distance", 24), 2)
          || disabled.blocks(point)) {
        placed.remove(source.instance);
        remove(source);
        continue;
      }
      if (source.kind.equals("TALISMAN")) {
        List<LivingEntity> actors = nearbyActors(player, source, profile);
        Set<UUID> inside =
            actors.stream().map(Entity::getUniqueId).collect(java.util.stream.Collectors.toSet());
        for (LivingEntity actor : actors)
          if (!source.inside.contains(actor.getUniqueId())
              && now >= source.next
              && item != null
              && profile.flag("enabled", true)) {
            boolean accepted =
                fire(
                    player,
                    item,
                    equipment.selectedOwnedIndex(player, item.instance()),
                    new EventContext(
                        EquipmentDefinitions.talismanMode(profile).equals("ENEMY")
                            ? "ON_ENEMY_ENTER"
                            : EquipmentDefinitions.talismanMode(profile).equals("ALLY")
                                ? "ON_ALLY_ENTER"
                                : "ON_OWNER_ENTER",
                        actor.getUniqueId(),
                        point,
                        Map.of(),
                        false),
                    new Focus(1, 1, 1, 1),
                    true);
            if (accepted) {
              source.next = now + 2000;
              source.remaining--;
              if (source.consumable && !source.spent) {
                consumeItem(player, source.instance);
                source.spent = true;
              }
              if (source.remaining <= 0) {
                placed.remove(source.instance);
                remove(source);
                break;
              }
            }
          }
        source.inside = inside;
        continue;
      }
      if (now < source.next || item == null) continue;
      source.next = now + (long) (profile.number("interval", 2) * 1000);
      if (!profile.flag("enabled", true)) continue;
      try (var maintenance =
          rig.sockets()
              .plan(
                  player,
                  item,
                  profile.with(
                      "reserve",
                      Double.toString(Math.max(rig.reserve(player), profile.number("reserve", 0)))),
                  false,
                  profile.text("mode", "SUPPLIED").equals("BUFFERED"))) {
        double upkeep =
            profile.number("upkeep", 1)
                * (maintenance.has(EquipmentDefinitions.Stone.MAINTENANCE) ? .5 : 1);
        if (!maintenance.debit(upkeep)) continue;
        if (upkeep > 0) maintenance.useFamily(EquipmentDefinitions.Stone.MAINTENANCE);
        maintenance.commit();
      }
      Focus focus = new Focus(1, Math.min(3, profile.number("radius", 6) / 3), 1, 1);
      for (int slot = 0; slot < item.slots().size(); slot++) {
        String trigger =
            profile.text(
                "trigger." + slot,
                EquipmentDefinitions.defaultTrigger(item.kind(), slot, item.slots().size()));
        if (trigger.equals("PERIODIC_SIGNAL"))
          fire(
              player,
              item,
              slot,
              new EventContext("PERIODIC_SIGNAL", null, point, Map.of("automatic", 1.0), false),
              focus,
              true);
      }
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void placementDamage(EntityDamageEvent e) {
    Placed source =
        placed.values().stream().filter(p -> p.hitbox == e.getEntity()).findFirst().orElse(null);
    if (source == null) return;
    e.setCancelled(true);
    if (!(e instanceof EntityDamageByEntityEvent by)) return;
    Entity attacker = by.getDamager();
    if (attacker instanceof Projectile projectile
        && projectile.getShooter() instanceof Entity shooter) attacker = shooter;
    if (!(attacker instanceof Player player)
        || !protection.canBuild(player, source.hitbox.getLocation())) return;
    source.health -= Math.max(1, e.getFinalDamage());
    if (source.health <= 0) {
      Player owner = Bukkit.getPlayer(source.owner);
      if (owner != null) consumeItem(owner, source.instance);
      placed.remove(source.instance);
      remove(source);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void placementInteract(PlayerInteractAtEntityEvent e) {
    Placed source =
        placed.values().stream()
            .filter(p -> p.hitbox == e.getRightClicked() || p.visual == e.getRightClicked())
            .findFirst()
            .orElse(null);
    if (source == null) return;
    e.setCancelled(true);
    if (e.getPlayer().getUniqueId().equals(source.owner) && e.getPlayer().isSneaking()) {
      placed.remove(source.instance);
      remove(source);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void shoot(EntityShootBowEvent e) {
    if (!(e.getEntity() instanceof Player player) || e.getBow() == null) return;
    var item = rig.find(player, id(e.getBow()));
    if (item == null || !item.kind().equals("BOW")) return;
    if (shots.size() >= 256) return;
    UUID attack = UUID.randomUUID();
    Set<String> modifiers =
        item.slots().stream()
            .map(entry -> circuit(player, entry))
            .filter(Objects::nonNull)
            .flatMap(c -> c.nodes().stream())
            .map(CircuitNode::fragmentId)
            .filter(id -> Set.of("HOMING", "SPLIT", "REBOUND").contains(id))
            .collect(java.util.stream.Collectors.toSet());
    boolean magical = !modifiers.isEmpty() && mana.consume(player, 5);
    Shot shot =
        new Shot(
            player.getUniqueId(),
            item.instance(),
            attack,
            e.getForce(),
            0,
            magical,
            modifiers,
            System.currentTimeMillis() + 12000);
    shots.put(e.getProjectile().getUniqueId(), shot);
    shotHits.put(attack, new HashSet<>());
    for (int i = 0; i < item.slots().size(); i++)
      if (rig.settings(player, item.instance())
          .text(
              "trigger." + i,
              EquipmentDefinitions.defaultTrigger(item.kind(), i, item.slots().size()))
          .equals("ON_SHOOT"))
        fire(
            player,
            item,
            i,
            new EventContext(
                "ON_SHOOT", null, null, Map.of("bow_force", (double) e.getForce()), false),
            new Focus(1, 1, 1, 1),
            false);
    if (magical
        && e.getProjectile() instanceof AbstractArrow original
        && shot.modifiers.contains("SPLIT")) {
      for (int sign : new int[] {-1, 1}) {
        Arrow child = original.getWorld().spawn(original.getLocation(), Arrow.class);
        child.setShooter(player);
        child.setVelocity(original.getVelocity().clone().rotateAroundY(Math.toRadians(sign * 10)));
        child.setDamage(original.getDamage() * .65);
        child.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        child.setCritical(original.isCritical());
        shots.put(child.getUniqueId(), shot);
      }
    }
  }

  private boolean has(SpellEquipmentService.OwnedEquipment item, Player player, String fragment) {
    return item.slots().stream()
        .map(entry -> circuit(player, entry))
        .filter(Objects::nonNull)
        .anyMatch(c -> c.nodes().stream().anyMatch(n -> n.fragmentId().equals(fragment)));
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void projectile(ProjectileHitEvent e) {
    Shot shot = shots.get(e.getEntity().getUniqueId());
    if (shot == null) return;
    Player player = Bukkit.getPlayer(shot.owner);
    var item = player == null ? null : rig.find(player, shot.instance);
    if (item == null) {
      shots.remove(e.getEntity().getUniqueId());
      return;
    }
    if (e.getHitBlock() != null
        && shot.magical
        && shot.bounces < 3
        && shot.modifiers.contains("REBOUND")) {
      Vector normal =
          e.getHitBlockFace() == null
              ? e.getEntity().getVelocity().clone().normalize().multiply(-1)
              : e.getHitBlockFace().getDirection();
      Vector velocity = e.getEntity().getVelocity();
      Vector bounce =
          velocity.clone().subtract(normal.multiply(2 * velocity.dot(normal))).multiply(.85);
      e.setCancelled(true);
      Bukkit.getScheduler()
          .runTask(
              plugin,
              () -> {
                if (e.getEntity().isValid()) {
                  e.getEntity()
                      .teleport(
                          e.getEntity().getLocation().add(bounce.clone().normalize().multiply(.3)));
                  e.getEntity().setVelocity(bounce);
                }
              });
      shots.put(
          e.getEntity().getUniqueId(),
          new Shot(
              shot.owner,
              shot.instance,
              shot.attack,
              shot.force,
              shot.bounces + 1,
              shot.magical,
              shot.modifiers,
              shot.expires));
      return;
    }
    shots.remove(e.getEntity().getUniqueId());
    UUID target = e.getHitEntity() == null ? null : e.getHitEntity().getUniqueId();
    if (target != null && !shotHits.computeIfAbsent(shot.attack, k -> new HashSet<>()).add(target))
      return;
    Location origin =
        e.getHitEntity() == null ? e.getEntity().getLocation() : e.getHitEntity().getLocation();
    for (int i = 0; i < item.slots().size(); i++)
      if (rig.settings(player, item.instance())
          .text(
              "trigger." + i,
              EquipmentDefinitions.defaultTrigger(item.kind(), i, item.slots().size()))
          .equals("PROJECTILE_HIT"))
        fire(
            player,
            item,
            i,
            new EventContext(
                "PROJECTILE_HIT", target, origin, Map.of("bow_force", shot.force), false),
            new Focus(.7 + shot.force * .6, 1, 1, 1),
            false);
  }

  private void tickShots(long now) {
    Map<UUID, Map<String, SpellEquipmentService.OwnedEquipment>> inventories = new HashMap<>();
    for (var entry : new ArrayList<>(shots.entrySet())) {
      Shot shot = entry.getValue();
      Entity entity = Bukkit.getEntity(entry.getKey());
      Player owner = Bukkit.getPlayer(shot.owner);
      if (!(entity instanceof Projectile projectile)
          || owner == null
          || !owner.isOnline()
          || shot.expires <= now
          || !entity.getWorld().equals(owner.getWorld())
          || entity.getLocation().distanceSquared(owner.getLocation()) > 64 * 64) {
        shots.remove(entry.getKey());
        if (entity != null) entity.remove();
        continue;
      }
      var inventory =
          inventories.computeIfAbsent(
              owner.getUniqueId(),
              ignored -> {
                Map<String, SpellEquipmentService.OwnedEquipment> values = new HashMap<>();
                for (var gear : rig.owned(owner)) values.put(gear.instance(), gear);
                return values;
              });
      var item = inventory.get(shot.instance);
      if (shot.magical && item != null && shot.modifiers.contains("HOMING")) {
        LivingEntity target =
            entity.getNearbyEntities(12, 8, 12).stream()
                .filter(LivingEntity.class::isInstance)
                .map(LivingEntity.class::cast)
                .filter(e -> enemy(owner, e) && owner.hasLineOfSight(e))
                .min(
                    Comparator.comparingDouble(
                        e -> e.getLocation().distanceSquared(entity.getLocation())))
                .orElse(null);
        if (target != null) {
          Vector direction =
              target
                  .getLocation()
                  .add(0, target.getHeight() * .5, 0)
                  .toVector()
                  .subtract(entity.getLocation().toVector());
          if (direction.lengthSquared() > .001)
            projectile.setVelocity(
                projectile
                    .getVelocity()
                    .multiply(.75)
                    .add(
                        direction
                            .normalize()
                            .multiply(.25 * Math.max(.5, projectile.getVelocity().length()))));
        }
      }
    }
    Set<UUID> active =
        shots.values().stream().map(Shot::attack).collect(java.util.stream.Collectors.toSet());
    shotHits.keySet().retainAll(active);
  }

  private void cage(Player player, SpellEquipmentService.OwnedEquipment item) {
    var trace =
        player
            .getWorld()
            .rayTraceEntities(
                player.getEyeLocation(),
                player.getEyeLocation().getDirection(),
                8,
                .3,
                e -> e.getScoreboardTags().contains("msf_owner:" + player.getUniqueId()));
    UUID target =
        trace == null || trace.getHitEntity() == null ? null : trace.getHitEntity().getUniqueId();
    boolean used = spells.cage(player, item.instance(), target);
    if (!used)
      player.sendMessage(Component.text("自分の召喚体を狙うか、保管済みの召喚体を取り出してください", NamedTextColor.YELLOW));
  }

  // Placement and projectile mechanics are below, kept in this owner-scoped runtime for cleanup.
  private void place(Player player, SpellEquipmentService.OwnedEquipment item, Location origin) {
    placeFocus(player, item, origin);
  }

  private boolean removePlaced(Player player, String instance) {
    Placed source = placed.remove(instance);
    if (source == null || !source.owner.equals(player.getUniqueId())) return false;
    remove(source);
    return true;
  }

  private void remove(Placed source) {
    if (source.visual != null) source.visual.remove();
    if (source.hitbox != null) source.hitbox.remove();
  }

  private void cleanup(UUID owner) {
    anchors.keySet().removeIf(key -> key.startsWith(owner + ":"));
    Player ownerPlayer = Bukkit.getPlayer(owner);
    if (ownerPlayer != null) equipment.observation(ownerPlayer, null);
    charges.remove(owner);
    combos.remove(owner);
    attackers.remove(owner);
    falling.remove(owner);
    grounded.remove(owner);
    sprintOrigins.remove(owner);
    BukkitTask task = delayed.remove(owner);
    if (task != null) task.cancel();
    placed
        .values()
        .removeIf(p -> {
          if (p.owner.equals(owner)) {
            remove(p);
            return true;
          }
          return false;
        });
    shots
        .entrySet()
        .removeIf(e -> {
          if (e.getValue().owner.equals(owner)) {
            Entity entity = Bukkit.getEntity(e.getKey());
            if (entity != null) entity.remove();
            return true;
          }
          return false;
        });
    conditions.keySet().removeIf(k -> k.startsWith(owner + ":"));
    heat.keySet().removeIf(k -> k.startsWith(owner + ":"));
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    cleanup(event.getPlayer().getUniqueId());
  }

  @EventHandler
  public void death(PlayerDeathEvent event) {
    cleanup(event.getEntity().getUniqueId());
  }

  @EventHandler
  public void world(PlayerChangedWorldEvent event) {
    cleanup(event.getPlayer().getUniqueId());
  }

  @EventHandler(ignoreCancelled=true)
  public void held(PlayerItemHeldEvent event) {
    if(event.getPreviousSlot()!=event.getNewSlot())charges.remove(event.getPlayer().getUniqueId());
  }

  @EventHandler(ignoreCancelled=true)
  public void swap(PlayerSwapHandItemsEvent event) {
    charges.remove(event.getPlayer().getUniqueId());
  }

  @Override
  public void close() {
    ticker.cancel();
    placed.values().forEach(this::remove);
    placed.clear();
    for (UUID id : shots.keySet()) {
      Entity entity = Bukkit.getEntity(id);
      if (entity != null) entity.remove();
    }
    shots.clear();
    delayed.values().forEach(BukkitTask::cancel);
    delayed.clear();
    charges.clear();
    spells.equipmentSignals((p, s) -> {});
    spells.incomingEquipment((caster, defender, damage, spell) -> damage);
    anchors.clear();
    cooldowns.clear();
    combat.clear();
    attackers.clear();
    conditions.clear();
    supportTargets.clear();
    meleeTicks.clear();
    shotHits.clear();
  }
}
