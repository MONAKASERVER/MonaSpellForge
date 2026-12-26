package net.monacraft.spellforge.smoke;

import java.nio.file.*;
import java.util.*;
import net.monacraft.spellforge.api.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Only installed in the loopback-only disposable server, never a production plugin. */
public final class SmokePlugin extends JavaPlugin implements Listener {
  private UUID observedTarget;
  private final List<Long> hitTimes = new ArrayList<>();
  private final List<Integer> hitTicks = new ArrayList<>();
  private double observedDamage;
  private final List<String> checks = new ArrayList<>();

  @Override
  public void onEnable() {
    if (!getServer().getIp().equals("127.0.0.1"))
      throw new IllegalStateException("Smoke tests require a loopback-only server");
    getServer().getPluginManager().registerEvents(this, this);
    getServer()
        .getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (checks.isEmpty()) {
                getLogger().severe("Smoke client did not connect within 120 seconds");
                Bukkit.shutdown();
              }
            },
            2400);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void damage(EntityDamageEvent e) {
    observedDamage = Math.max(observedDamage, e.getDamage());
    if (e.getEntity().getUniqueId().equals(observedTarget)) {
      hitTimes.add(System.currentTimeMillis());
      hitTicks.add(Bukkit.getCurrentTick());
    }
  }

  @EventHandler
  public void join(PlayerJoinEvent event) {
    Player p = event.getPlayer();
    getServer().getScheduler().runTaskLater(this, () -> run(p), 30);
  }

  private CircuitNode node(int slot, String id, int level) {
    return new CircuitNode(UUID.randomUUID(), slot, UUID.randomUUID(), id, level, Map.of(), 0, 0);
  }

  private CircuitEdge edge(CircuitNode a, String out, CircuitNode b, String in) {
    return new CircuitEdge(UUID.randomUUID(), a.nodeId(), out, b.nodeId(), in);
  }

  private Circuit spell(Player owner, String element, String shape) {
    var trigger = node(0, "RIGHT_CLICK", 1);
    var attribute = node(1, element, 1);
    var form = node(2, shape, 1);
    var target = node(3, element.equals("VITALITY") ? "SELF" : "NEAREST_ENEMY", 1);
    return Circuit.empty(owner.getUniqueId())
        .withContent(
            List.of(trigger, attribute, form, target),
            List.of(
                edge(trigger, "exec_out", attribute, "exec_in"),
                edge(attribute, "exec_out", form, "exec_in"),
                edge(attribute, "element", form, "element"),
                edge(target, "entity", form, "entity")));
  }

  private void check(boolean okay, String label) {
    if (!okay) throw new IllegalStateException(label);
    checks.add(label);
    getLogger().info("PASS " + label);
  }

  private void run(Player p) {
    try {
      p.setOp(true);
      p.setGameMode(GameMode.SURVIVAL);
      p.getInventory().clear();
      World world = p.getWorld();
      world.setTime(18000);
      Location origin = new Location(world, 0, 100, 0, 0, 0);
      for (int x = -4; x <= 4; x++)
        for (int z = -4; z <= 6; z++) world.getBlockAt(x, 99, z).setType(Material.STONE);
      p.teleport(origin);
      CircuitService circuits =
          Objects.requireNonNull(getServer().getServicesManager().load(CircuitService.class));
      if (Boolean.getBoolean("monaspellforge.equipmentSmoke")) {
        equipmentChecks(p, circuits);
        report(true, null);
        Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 30);
        return;
      }
      SpellService spells =
          Objects.requireNonNull(getServer().getServicesManager().load(SpellService.class));
      FragmentService fragments =
          Objects.requireNonNull(getServer().getServicesManager().load(FragmentService.class));
      check(FragmentCatalog.defaults().all().size() == 210, "210 catalog entries loaded");
      for (String element : ExpansionCatalog.ids(Category.ELEMENT)) {
        p.teleport(origin);
        Zombie target = world.spawn(origin.clone().add(0, 0, 3), Zombie.class);
        target.setAI(false);
        target.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1024);
        target.setHealth(1024);
        Circuit c = spell(p, element, "BEAM");
        var saved = circuits.save(c, 0);
        check(saved.saved(), element + " circuit persists");
        var result = spells.cast(p, saved.circuit().circuitId(), "MANUAL");
        check(result.accepted(), element + " runtime executes: " + result.code());
        spells.cancel(p.getUniqueId());
        target.remove();
      }
      p.teleport(origin);
      Zombie dummy = world.spawn(origin.clone().add(0, 0, 3), Zombie.class);
      dummy.setAI(false);
      dummy.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1024);
      dummy.setHealth(1024);
      Circuit high = spell(p, "FIRE", "BEAM");
      var nodes = new ArrayList<>(high.nodes());
      var edges = new ArrayList<>(high.edges());
      CircuitNode truth = node(4, "TRUE_DAMAGE", 5),
          power = node(5, "POWER", 5),
          amplify = node(6, "AMPLIFY_X4", 5);
      nodes.addAll(List.of(truth, power, amplify));
      edges.add(edge(nodes.get(0), "exec_out", truth, "exec_in"));
      edges.add(edge(truth, "exec_out", power, "exec_in"));
      edges.add(edge(power, "exec_out", amplify, "exec_in"));
      high = high.withContent(nodes, edges);
      var savedHigh = circuits.save(high, 0);
      check(savedHigh.saved(), "high damage circuit persists");
      observedDamage = 0;
      check(
          spells.cast(p, savedHigh.circuit().circuitId(), "MANUAL").accepted(),
          "high damage spell executes");
      check(observedDamage > 1200, "actual damage event exceeds 1200: " + observedDamage);
      dummy.remove();
      spells.cancel(p.getUniqueId());
      for (String shape : ExpansionCatalog.ids(Category.SHAPE)) {
        p.teleport(origin);
        var t = node(0, "RIGHT_CLICK", 1);
        var form = node(1, shape, 1);
        Circuit c =
            Circuit.empty(p.getUniqueId())
                .withContent(List.of(t, form), List.of(edge(t, "exec_out", form, "exec_in")));
        var saved = circuits.save(c, 0);
        check(saved.saved(), shape + " circuit persists");
        var result = spells.cast(p, saved.circuit().circuitId(), "MANUAL");
        check(result.accepted(), shape + " runtime executes: " + result.code());
        spells.cancel(p.getUniqueId());
        check(
            world.getEntities().stream()
                .noneMatch(e -> e.getScoreboardTags().contains("msf_construct")),
            shape + " cleans up temporary entities");
      }
      Circuit body = spell(p, "RIPPLE", "BEAM");
      var stored = circuits.save(body, 0);
      p.performCommand(
          "msf custom create "
              + stored.circuit().circuitId()
              + " TRANSFERABLE true true true AMETHYST_SHARD TestCustom");
      var item = p.getInventory().getContents();
      var token =
          Arrays.stream(item)
              .filter(Objects::nonNull)
              .map(i -> fragments.validateItem(i, p))
              .filter(v -> v.valid() && v.instance().fragmentId().equals("CUSTOM_FRAGMENT"))
              .findFirst()
              .orElseThrow();
      check(true, "custom token issued with a valid signed instance");
      var trigger = node(0, "RIGHT_CLICK", 1);
      var macro =
          new CircuitNode(
              UUID.randomUUID(),
              1,
              token.instance().instanceId(),
              "CUSTOM_FRAGMENT",
              1,
              Map.of(),
              0,
              0);
      Circuit custom =
          Circuit.empty(p.getUniqueId())
              .withContent(
                  List.of(trigger, macro), List.of(edge(trigger, "exec_out", macro, "exec_in")));
      var savedCustom = circuits.save(custom, 0);
      check(savedCustom.saved(), "custom snapshot expands and saves");
      check(
          spells.cast(p, savedCustom.circuit().circuitId(), "MANUAL").accepted(),
          "custom snapshot executes");
      p.teleport(origin);
      Zombie sequenceTarget = world.spawn(origin.clone().add(0, 0, 3), Zombie.class);
      sequenceTarget.setAI(false);
      sequenceTarget.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1024);
      sequenceTarget.setHealth(1024);
      sequenceTarget.setMaximumNoDamageTicks(0);
      observedTarget = sequenceTarget.getUniqueId();
      hitTimes.clear();
      hitTicks.clear();
      CircuitNode
          a =
              new CircuitNode(
                  UUID.randomUUID(),
                  1,
                  token.instance().instanceId(),
                  "CUSTOM_FRAGMENT",
                  1,
                  Map.of(),
                  0,
                  0),
          delay =
              new CircuitNode(
                  UUID.randomUUID(),
                  2,
                  UUID.randomUUID(),
                  "DELAY",
                  1,
                  Map.of("seconds", "0.25"),
                  0,
                  0),
          b =
              new CircuitNode(
                  UUID.randomUUID(),
                  3,
                  token.instance().instanceId(),
                  "CUSTOM_FRAGMENT",
                  1,
                  Map.of(),
                  0,
                  0);
      Circuit sequence =
          Circuit.empty(p.getUniqueId())
              .withContent(
                  List.of(trigger, a, delay, b),
                  List.of(
                      edge(trigger, "exec_out", a, "exec_in"),
                      edge(a, "exec_out", delay, "exec_in"),
                      edge(delay, "exec_out", b, "exec_in")));
      var savedSequence = circuits.save(sequence, 0);
      check(savedSequence.saved(), "custom A -> DELAY -> custom B persists");
      int startedTick = Bukkit.getCurrentTick();
      check(
          spells.cast(p, savedSequence.circuit().circuitId(), "MANUAL").accepted(),
          "custom sequence starts");
      getServer()
          .getScheduler()
          .runTaskLater(
              this,
              () -> {
                try {
                  check(hitTimes.size() >= 2, "custom sequence executes both snapshots");
                  check(hitTicks.get(0) == startedTick, "first custom snapshot runs before DELAY");
                  check(
                      hitTicks.get(1) - hitTicks.get(0) >= 5,
                      "DELAY is applied between custom snapshots");
                  sequenceTarget.remove();
                  report(true, null);
                } catch (Throwable failure) {
                  report(false, failure.toString());
                  getLogger()
                      .log(java.util.logging.Level.SEVERE, "Sequence smoke failure", failure);
                }
              },
              12);

    } catch (Throwable failure) {
      getLogger().log(java.util.logging.Level.SEVERE, "Smoke failure", failure);
      report(false, failure.toString());
    } finally {
      getServer().getScheduler().runTaskLater(this, Bukkit::shutdown, 20);
    }
  }

  private Circuit named(Circuit c, String name) {
    return new Circuit(
        c.circuitId(),
        c.ownerId(),
        name,
        c.revision(),
        c.schemaVersion(),
        c.nodes(),
        c.edges(),
        c.createdAt(),
        c.updatedAt());
  }

  private Object invoke(Object target, String name, Object... args) throws Exception {
    var method =
        Arrays.stream(target.getClass().getDeclaredMethods())
            .filter(m -> m.getName().equals(name) && m.getParameterCount() == args.length)
            .findFirst()
            .orElseThrow();
    method.setAccessible(true);
    return method.invoke(target, args);
  }

  private void equipmentChecks(Player p, CircuitService circuits) throws Exception {
    var plugin = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
    var field = plugin.getClass().getDeclaredField("equipment");
    field.setAccessible(true);
    Object equipment = field.get(plugin);
    var kindKey = new NamespacedKey(plugin, "spell_equipment_kind");
    var ownerKey = new NamespacedKey(plugin, "spell_equipment_owner");
    var stageKey = new NamespacedKey(plugin, "philosopher_stage");
    var instanceKey = new NamespacedKey(plugin, "spell_equipment_instance");
    p.setOp(false);
    p.getInventory().clear();
    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "msf equipmentrandom give " + p.getName());
    var reward = p.getInventory().getItem(0);
    check(
        reward != null && reward.hasItemMeta(),
        "console random command gives one equipment to non-OP target");
    var pdc = reward.getItemMeta().getPersistentDataContainer();
    check(
        p.getUniqueId()
            .toString()
            .equals(pdc.get(ownerKey, org.bukkit.persistence.PersistentDataType.STRING)),
        "random reward belongs to named recipient");
    check(
        pdc.get(stageKey, org.bukkit.persistence.PersistentDataType.INTEGER) == 1,
        "random equipment begins at stage I");
    check(
        pdc.get(kindKey, org.bukkit.persistence.PersistentDataType.STRING) != null,
        "random equipment has signed kind");
    p.performCommand("msf equipmentrandom give " + p.getName());
    check(p.getInventory().getItem(1) == null, "non-OP cannot invoke random give");
    p.setOp(true);
    p.performCommand("msf equipmentrandom give %player%");
    check(
        p.getInventory().getItem(1) == null,
        "unresolved placeholder never falls back to OP sender");
    Class<?> kind =
        Arrays.stream(equipment.getClass().getDeclaredClasses())
            .filter(c -> c.getSimpleName().equals("Kind"))
            .findFirst()
            .orElseThrow();
    Object grimoire =
        Arrays.stream(kind.getEnumConstants())
            .filter(v -> v.toString().equals("GRIMOIRE"))
            .findFirst()
            .orElseThrow();
    org.bukkit.inventory.ItemStack item =
        (org.bukkit.inventory.ItemStack) invoke(equipment, "create", p, grimoire, 1);
    p.getInventory().setItemInMainHand(item);
    var plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();
    check(
        plain
            .serialize((net.kyori.adventure.text.Component) invoke(equipment, "selectedSpell", p))
            .equals("選択魔術: 未登録"),
        "held empty equipment shows unregistered spell");
    Circuit first = named(spell(p, "FIRE", "BEAM"), "炎弾検証"),
        second = named(spell(p, "ICE", "BEAM"), "氷弾検証");
    var savedFirst = circuits.save(first, 0);
    var savedSecond = circuits.save(second, 0);
    check(savedFirst.saved() && savedSecond.saved(), "HUD test circuits saved");
    String instance =
        item.getItemMeta()
            .getPersistentDataContainer()
            .get(instanceKey, org.bukkit.persistence.PersistentDataType.STRING);
    invoke(
        equipment,
        "manageEquipment",
        p,
        instance,
        "bind",
        savedFirst.circuit().circuitId().toString());
    invoke(
        equipment,
        "manageEquipment",
        p,
        instance,
        "bind",
        savedSecond.circuit().circuitId().toString());
    check(
        plain
            .serialize((net.kyori.adventure.text.Component) invoke(equipment, "selectedSpell", p))
            .equals("選択魔術: " + first.name()),
        "HUD resolves equipped first circuit");
    check(
        Boolean.TRUE.equals(
            invoke(equipment, "selectRadial", p, instance, second.circuitId().toString())),
        "radial selects second circuit");
    check(
        plain
            .serialize((net.kyori.adventure.text.Component) invoke(equipment, "selectedSpell", p))
            .equals("選択魔術: " + second.name()),
        "HUD immediately follows radial selection");
    item = p.getInventory().getItemInMainHand();
    p.getInventory().setItemInMainHand(new org.bukkit.inventory.ItemStack(Material.STONE));
    p.getInventory().setItemInOffHand(item);
    check(invoke(equipment, "selectedSpell", p) != null, "offhand equipment is supported");
    p.getInventory().setItemInOffHand(new org.bukkit.inventory.ItemStack(Material.AIR));
    check(
        invoke(equipment, "selectedSpell", p) == null,
        "ordinary item removes selected-spell suffix");
    p.getInventory().setItemInMainHand(item);
    var hudField = plugin.getClass().getDeclaredField("hud");
    hudField.setAccessible(true);
    invoke(hudField.get(plugin), "renderAll");
  }

  private void report(boolean success, String error) {
    try {
      getDataFolder().mkdirs();
      Files.writeString(
          getDataFolder().toPath().resolve("report.json"),
          new com.google.gson.Gson()
              .toJson(
                  Map.of(
                      "success", success, "checks", checks, "error", Objects.toString(error, ""))));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
