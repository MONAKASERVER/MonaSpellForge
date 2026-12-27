package net.monacraft.spellforge.paper;

import java.util.*;
import net.monacraft.spellforge.catalog.ExpansionCatalog;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/** Shared lifecycle for accumulation, reactions, trigger history and temporary manifestations. */
final class ExpansionRuntime implements Listener, TargetPipeline.History {
  private final Plugin plugin;
  private final DefaultSpellService spells;
  private final SpellDatabase database;
  private final ManaService mana;
  private final ArcProtectionAdapters protection = new ArcProtectionAdapters();
  private final DisabledRegionPolicy disabled;
  private final Map<String, Stack> stacks = new HashMap<>();
  private final Map<UUID, UUID> attackers = new HashMap<>(), hits = new HashMap<>();
  private final Map<String, Double> threats = new HashMap<>();
  private final Map<String, Long> threatExpiry = new HashMap<>();
  private final Map<String, Long> cooldown = new HashMap<>();
  private final List<Construct> constructs = new ArrayList<>();
  private final Map<UUID, Location> anchors = new HashMap<>();
  private final Map<UUID, Set<UUID>> nearby = new HashMap<>();
  private final Map<String, Boolean> edges = new HashMap<>();
  private final Map<UUID, Long> stationary = new HashMap<>();
  private final Map<UUID, Double> barriers = new HashMap<>();
  private final Map<UUID, Location> sonicPositions = new HashMap<>();
  private final Map<UUID, CompiledSpell> plans = new HashMap<>();
  private int[] currentBudget;
  private final Set<UUID> nested = new HashSet<>();
  private final BukkitTask task;

  private record TriggerPlan(UUID owner,UUID circuit,long revision,boolean operator,CircuitNode trigger){}
  private final Map<UUID,TriggerPlan> triggerPlans=new HashMap<>();
  boolean matchesTrigger(Player player,Circuit circuit,String signal){var trigger=activeTrigger(player,circuit);return trigger!=null&&trigger.fragmentId().equals(signal);}
  private CircuitNode activeTrigger(Player player,Circuit active){
    var cached=triggerPlans.get(active.circuitId());
    if(cached!=null&&cached.circuit().equals(active.circuitId())&&cached.revision()==active.revision()&&cached.operator()==player.isOp())return cached.trigger();
    List<CircuitNode> nodes=active.nodes();
    if(nodes.stream().anyMatch(n->n.fragmentId().equals("CUSTOM_FRAGMENT"))){
      var compiled=spells.compileEquipment(player,active);nodes=compiled==null?List.of():compiled.executionOrder();
    }
    var trigger=nodes.stream().filter(n->net.monacraft.spellforge.compiler.CustomFragmentExpander.isTrigger(n.fragmentId())).findFirst().orElse(null);
    triggerPlans.put(active.circuitId(),new TriggerPlan(player.getUniqueId(),active.circuitId(),active.revision(),player.isOp(),trigger));
    return trigger;
  }

  private record Stack(int count, String pole, long expires, UUID circuit) {}

  private static final class Construct {
    UUID owner;
    UUID sourceNode;
    String kind;
    Location origin;
    List<Entity> entities = new ArrayList<>();
    long until;
    double upkeep;
    Circuit circuit;
    String follow = "follow";
    long nextCast;
    Location destination;
    UUID endSpell;
    boolean castEnabled;
    boolean linked;
    double energy;
    double radius = 6;
    String condition = "always";
    double threshold = .25;
    String restricted = "PROJECTILE";
    int[] budget;
    CompiledSpell effect;
  }

  ExpansionRuntime(Plugin plugin, DefaultSpellService spells, SpellDatabase db, ManaService mana) {
    this.plugin = plugin;
    this.spells = spells;
    database = db;
    this.mana = mana;
    disabled = new DisabledRegionPolicy(plugin);
    Bukkit.getPluginManager().registerEvents(this, plugin);
    task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10, 10);
  }

  private record CageBody(UUID owner,String name,List<CircuitNode> nodes,List<CircuitEdge> edges){}
  private record Caged(String kind,UUID circuit,long revision,int level,long remaining,CageBody body){}
  boolean cage(Player player,String instance,UUID target){
    String stored=database.equipmentValue(player.getUniqueId(),instance,"cage").orElse(null);com.google.gson.Gson json=new com.google.gson.Gson();long now=System.currentTimeMillis();
    if(stored!=null){Caged snapshot=json.fromJson(stored,Caged.class);Circuit circuit=snapshot.body()!=null&&snapshot.body().owner().equals(player.getUniqueId())?new Circuit(snapshot.circuit(),player.getUniqueId(),snapshot.body().name(),snapshot.revision(),1,snapshot.body().nodes(),snapshot.body().edges(),java.time.Instant.now(),java.time.Instant.now()):database.circuit(snapshot.circuit()).filter(c->c.ownerId().equals(player.getUniqueId())&&c.revision()==snapshot.revision()).orElse(null);if(circuit==null)return false;CompiledSpell compiled=spells.compileEquipment(player,circuit);if(compiled==null||!spells.equipmentBudget(player,compiled))return false;Location at=player.getLocation().add(player.getEyeLocation().getDirection().multiply(2));if(!at.isChunkLoaded()||disabled.blocks(at)||!protection.canBuild(player,at))return false;double cost=Math.max(20,compiled.manaCost()*.5);if(!mana.consume(player,cost))return false;String taken=database.takeEquipmentValue(player.getUniqueId(),instance,"cage").orElse(null);if(!stored.equals(taken)){mana.refund(player,cost);return false;}List<Construct> before=List.copyOf(constructs);try{manifest(player,snapshot.kind(),at,compiled,snapshot.level(),compiled.executionOrder().stream().filter(n->n.fragmentId().equals(snapshot.kind())).findFirst().orElse(null));List<Construct> added=constructs.stream().filter(c->!before.contains(c)).toList();if(added.isEmpty()){database.equipmentValue(player.getUniqueId(),instance,"cage",stored);mana.refund(player,cost);return false;}for(Construct c:added)c.until=now+Math.max(1000,Math.min(30000,snapshot.remaining()));return true;}catch(RuntimeException error){for(Construct c:new ArrayList<>(constructs))if(!before.contains(c)){c.entities.forEach(Entity::remove);constructs.remove(c);}database.equipmentValue(player.getUniqueId(),instance,"cage",stored);mana.refund(player,cost);throw error;}}
    Construct source=constructs.stream().filter(c->c.owner.equals(player.getUniqueId())&&c.kind.startsWith("SUMMON_")&&c.entities.stream().anyMatch(e->e.getUniqueId().equals(target))&&c.circuit!=null&&c.until>now+1000).findFirst().orElse(null);if(source==null||!mana.consume(player,5))return false;int level=source.effect.executionOrder().stream().filter(n->n.nodeId().equals(source.sourceNode)).mapToInt(CircuitNode::level).findFirst().orElse(1);
    try{database.equipmentValue(player.getUniqueId(),instance,"cage",json.toJson(new Caged(source.kind,source.circuit.circuitId(),source.circuit.revision(),level,source.until-now,new CageBody(source.circuit.ownerId(),source.circuit.name(),source.circuit.nodes(),source.circuit.edges()))));}catch(RuntimeException error){mana.refund(player,5);throw error;}source.entities.forEach(Entity::remove);constructs.remove(source);return true;
  }

  private String key(UUID owner, UUID target, String element) {
    return owner + ":" + target + ":" + element;
  }

  private int count(UUID owner, UUID target, String element) {
    Stack s = stacks.get(key(owner, target, element));
    return s == null || s.expires < System.currentTimeMillis() ? 0 : s.count;
  }

  private int add(
      Player caster,
      LivingEntity victim,
      String element,
      int level,
      CircuitNode node,
      UUID circuit) {
    String key = key(caster.getUniqueId(), victim.getUniqueId(), element);
    if (stacks.size() >= 8192 && !stacks.containsKey(key)) return 0;
    int value = Math.min(10, count(caster.getUniqueId(), victim.getUniqueId(), element) + 1);
    stacks.put(
        key,
        new Stack(
            value,
            node == null
                ? "N"
                : node.parameters().getOrDefault("pole", "N").toUpperCase(Locale.ROOT),
            System.currentTimeMillis() + 10000,
            circuit));
    if (value == 5) emit(caster, "ON_MARK_COMPLETE");
    return value;
  }

  private boolean consume(Player p, LivingEntity target, String id, int minimum) {
    String key = key(p.getUniqueId(), target.getUniqueId(), id);
    if (count(p.getUniqueId(), target.getUniqueId(), id) < minimum) return false;
    stacks.remove(key);
    return true;
  }

  boolean element(
      Player caster,
      LivingEntity victim,
      String element,
      double damage,
      CompiledSpell spell,
      CircuitNode node,double reactionBonus) {
    if (!safe(caster, victim, element.equals("VITALITY")))
      return ExpansionCatalog.ids(Category.ELEMENT).contains(element);
    plans.put(spell.circuitId(), spell);
    int level = node == null ? 1 : node.level();
    int before = count(caster.getUniqueId(), victim.getUniqueId(), element);
    Stack previous = stacks.get(key(caster.getUniqueId(), victim.getUniqueId(), element));
    int value = add(caster, victim, element, level, node, spell.circuitId());
    if (has(spell, "SATURATION") && value >= 5) {
      consume(caster, victim, element, 5);
      splash(caster, victim.getLocation(), 3, damage * .5, spell);
    }
    String reaction = reaction(caster, victim, element);
    if (reaction != null) {
      emit(caster, "ON_ELEMENT_REACTION");
      splash(caster, victim.getLocation(), 3 + level * .3, damage * .4 * Math.max(1,Math.min(1.5,reactionBonus)), spell);
      victim
          .getWorld()
          .spawnParticle(Particle.END_ROD, victim.getLocation().add(0, 1, 0), 8, .4, .4, .4, .02);
    }
    if (!ExpansionCatalog.ids(Category.ELEMENT).contains(element)) return false;
    switch (element) {
      case "RIPPLE" -> {
        hit(caster, victim, damage * .8, spell);
        if (consume(caster, victim, element, 5))
          splash(caster, victim.getLocation(), 3 + level, damage * value * .3, spell);
      }
      case "CORONA" -> {
        hit(caster, victim, damage, spell);
        if (consume(caster, victim, element, 5)) {
          victim.setFireTicks(80);
          splash(caster, victim.getLocation(), 3, damage * 1.5, spell);
        }
      }
      case "SONIC" -> {
        sonicPositions.putIfAbsent(victim.getUniqueId(), victim.getLocation());
        hit(caster, victim, damage * .5, spell);
      }
      case "BLOOD" -> {
        hit(caster, victim, damage * .6, spell);
        if (consume(caster, victim, element, 3)) heal(caster, damage * .3);
      }
      case "CRYSTAL" -> {
        hit(caster, victim, damage * (1 + before * .08), spell);
        victim.addPotionEffect(
            new PotionEffect(PotionEffectType.SLOWNESS, 40, Math.min(2, value / 3)));
        if (consume(caster, victim, element, 5)) hit(caster, victim, damage * 1.5, spell);
      }
      case "MAGNETIC" -> {
        String pole =
            node == null
                ? "N"
                : node.parameters().getOrDefault("pole", "N").toUpperCase(Locale.ROOT);
        Vector v = caster.getLocation().toVector().subtract(victim.getLocation().toVector());
        if (v.lengthSquared() > .01) {
          double sign = previous != null && previous.pole.equals(pole) ? -1 : 1;
          if (has(spell, "INVERSION")) sign *= -1;
          victim.setVelocity(v.normalize().multiply(sign * Math.min(1.1, .25 + level * .12)));
        }
        hit(caster, victim, damage * .8, spell);
      }
      case "CORROSION" -> {
        hit(caster, victim, damage * (1 + value * .08), spell);
        victim.addPotionEffect(
            new PotionEffect(PotionEffectType.WEAKNESS, 100, Math.min(3, value / 2)));
      }
      case "CURSE" -> {
        hit(caster, victim, damage * .6, spell);
        victim.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 0));
      }
      case "EROSION" -> hit(caster, victim, damage * (1 + value * .1), spell);
      case "MIST", "STEAM" -> {
        hit(caster, victim, damage * .4, spell);
        victim.addPotionEffect(
            new PotionEffect(
                element.equals("MIST") ? PotionEffectType.WEAKNESS : PotionEffectType.BLINDNESS,
                60,
                Math.min(2, value / 3)));
        field(caster, victim.getLocation(), element, spell, level);
      }
      case "SAND" -> {
        hit(caster, victim, damage * .6, spell);
        victim.addPotionEffect(
            new PotionEffect(PotionEffectType.SLOWNESS, 60, Math.min(2, value / 3)));
        victim.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 60, 0));
      }
      case "TIME" -> {
        hit(caster, victim, damage * .7, spell);
        victim.addPotionEffect(
            new PotionEffect(PotionEffectType.SLOWNESS, 40 + level * 10, Math.min(2, level / 2)));
      }
      case "SPATIAL" -> {
        String mode = node == null ? "rupture" : node.parameters().getOrDefault("mode", "rupture");
        if (mode.equals("warp")) {
          Location to =
              new Location(
                  caster.getWorld(),
                  number(node, "x", caster.getLocation().getX()),
                  number(node, "y", caster.getLocation().getY()),
                  number(node, "z", caster.getLocation().getZ()));
          if (to.distanceSquared(caster.getLocation()) <= 144
              && passable(to)
              && protection.canBuild(caster, to)) caster.teleport(to);
        } else if (mode.equals("swap")
            && protection.canBuild(caster, caster.getLocation())
            && protection.canBuild(caster, victim.getLocation())) {
          Location a = caster.getLocation(), b = victim.getLocation();
          if (passable(a) && passable(b)) {
            caster.teleport(b);
            victim.teleport(a);
          }
        } else hit(caster, victim, damage * (1 + level * .1), spell);
      }
      case "SPIRIT" -> {
        Location from = caster.getEyeLocation();
        UUID owner = caster.getUniqueId(), target = victim.getUniqueId();
        double power = damage;
        Bukkit.getScheduler()
            .runTaskLater(
                plugin,
                () -> {
                  Player p = Bukkit.getPlayer(owner);
                  Entity e = Bukkit.getEntity(target);
                  if (p != null
                      && e instanceof LivingEntity living
                      && safe(p, living, false)
                      && living.getLocation().distanceSquared(p.getLocation()) < 4096) {
                    p.getWorld()
                        .spawnParticle(
                            Particle.SOUL, living.getLocation().add(0, 1, 0), 5, .2, .2, .2, 0);
                    hit(p, living, power, spell);
                  }
                },
                Math.max(2, 12 - level));
      }
      case "ILLUSION" -> {
        manifest(caster, "SUMMON_CLONE", victim.getLocation(), spell, level);
        hit(caster, victim, damage * .5, spell);
      }
      case "MELODY" -> {
        boolean different = previous != null && !previous.circuit.equals(spell.circuitId());
        hit(caster, victim, damage * (different ? 1.5 : 1), spell);
      }
      case "TESLA" -> {
        hit(caster, victim, damage, spell);
        if (consume(caster, victim, "CRYSTAL", 1) || consume(caster, victim, element, 5))
          splash(caster, victim.getLocation(), 4, damage, spell);
      }
      case "IMAGINARY" -> {
        hit(caster, victim, damage * .5, spell);
        delayHit(caster, victim, damage * .5, spell, 20 + level * 5);
      }
      case "VITALITY" -> {
        heal(victim, damage * .5);
        if (consume(caster, victim, element, 5))
          for (Entity e : caster.getNearbyEntities(6, 6, 6))
            if (e instanceof Player ally && DefaultSpellService.allied(caster, ally))
              heal(ally, damage * .2);
      }
      default -> throw new IllegalStateException("Unimplemented element " + element);
    }
    return true;
  }

  private String reaction(Player p, LivingEntity target, String element) {
    String[][] pairs = {
      {"FIRE", "WATER"},
      {"WATER", "LIGHTNING"},
      {"ICE", "SONIC"},
      {"EARTH", "SONIC"},
      {"CRYSTAL", "LIGHTNING"},
      {"MAGNETIC", "LIGHTNING"},
      {"BLOOD", "CURSE"},
      {"RIPPLE", "GRAVITY"},
      {"LIGHT", "SPIRIT"},
      {"SPATIAL", "TIME"}
    };
    for (String[] pair : pairs) {
      String other = pair[0].equals(element) ? pair[1] : pair[1].equals(element) ? pair[0] : null;
      if (other != null && consume(p, target, other, 1)) {
        consume(p, target, element, 1);
        return pair[0] + "_" + pair[1];
      }
    }
    return null;
  }

  private boolean safe(Player p, LivingEntity target, boolean support) {
    return p.isOnline()
        && target.isValid()
        && !target.isDead()
        && p.getWorld() == target.getWorld()
        && !disabled.blocks(target.getLocation())
        && (support
            ? (target == p || target instanceof Player ally && DefaultSpellService.allied(p, ally))
            : target != p
                && !target.getScoreboardTags().contains("msf_owner:" + p.getUniqueId())
                && !(target instanceof Player ally && DefaultSpellService.allied(p, ally))
                && protection.canAffect(p, target));
  }

  private void hit(Player p, LivingEntity target, double damage, CompiledSpell spell) {
    if (safe(p, target, false)) spells.expansionDamage(p, target, damage, spell);
  }

  void restoreHealth(LivingEntity target, double amount) {
    heal(target, amount);
  }

  double resistanceFactor(Player p, LivingEntity target) {
    var effect = target.getPotionEffect(PotionEffectType.RESISTANCE);
    if (effect == null || effect.getAmplifier() >= 4) return 1;
    double original = 1 - .2 * (effect.getAmplifier() + 1);
    double eroded =
        Math.min(1, original + count(p.getUniqueId(), target.getUniqueId(), "EROSION") * .04);
    return eroded / Math.max(.2, original);
  }

  double corrosion(Player p, LivingEntity target) {
    return Math.min(.6, count(p.getUniqueId(), target.getUniqueId(), "CORROSION") * .06);
  }

  private void heal(LivingEntity target, double amount) {
    if (!target.isValid() || target.isDead() || target.getHealth() >= target.getMaxHealth()) return;
    var event =
        new EntityRegainHealthEvent(
            target, Math.max(0, amount), EntityRegainHealthEvent.RegainReason.CUSTOM);
    Bukkit.getPluginManager().callEvent(event);
    if (!event.isCancelled())
      target.setHealth(
          Math.min(target.getMaxHealth(), target.getHealth() + Math.max(0, event.getAmount())));
  }

  private void splash(
      Player p, Location center, double radius, double damage, CompiledSpell spell) {
    int n = 0;
    for (Entity e : center.getWorld().getNearbyEntities(center, radius, radius, radius))
      if (e instanceof LivingEntity target && safe(p, target, false) && n++ < 32)
        hit(p, target, damage, spell);
  }

  void defer(Player p, LivingEntity target, double amount, CompiledSpell spell) {
    UUID owner = p.getUniqueId(), victim = target.getUniqueId();
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              Player caster = Bukkit.getPlayer(owner);
              Entity e = Bukkit.getEntity(victim);
              if (caster != null && e instanceof LivingEntity living && safe(caster, living, false))
                spells.expansionImmediate(caster, living, amount, spell);
            },
            20);
  }

  private void delayHit(
      Player p, LivingEntity victim, double amount, CompiledSpell spell, long ticks) {
    UUID owner = p.getUniqueId(), target = victim.getUniqueId();
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              Player caster = Bukkit.getPlayer(owner);
              Entity e = Bukkit.getEntity(target);
              if (caster != null && e instanceof LivingEntity living)
                hit(caster, living, amount, spell);
            },
            Math.min(200, Math.max(1, ticks)));
  }

  private static boolean has(CompiledSpell spell, String id) {
    return spell.executionOrder().stream().anyMatch(n -> n.fragmentId().equals(id));
  }

  void casting(Player target) {
    for (var entry : List.copyOf(stacks.entrySet())) {
      String[] parts = entry.getKey().split(":");
      if (parts.length != 3
          || !parts[1].equals(target.getUniqueId().toString())
          || !parts[2].equals("SONIC")) continue;
      Player owner = Bukkit.getPlayer(UUID.fromString(parts[0]));
      CompiledSpell plan = plans.get(entry.getValue().circuit());
      stacks.remove(entry.getKey());
      if (owner != null && plan != null) hit(owner, target, entry.getValue().count() * 3.0, plan);
    }
  }

  double manaMultiplier(Player p) {
    int count =
        stacks.entrySet().stream()
            .filter(e ->
                e.getKey().contains(":" + p.getUniqueId() + ":CURSE")
                    && e.getValue().expires > System.currentTimeMillis())
            .mapToInt(e -> e.getValue().count)
            .max()
            .orElse(0);
    return 1 + count * .05;
  }

  void emit(Player player, String trigger) {
    spells.equipmentSignal(player,trigger);
    if (!player.isOnline() || player.isDead() || nested.contains(player.getUniqueId())) return;
    for(var active:database.activeCircuits(player.getUniqueId()))emitCircuit(player,trigger,active);
  }

  private void emitCircuit(Player player,String trigger,Circuit active){
    if(!player.isOnline()||player.isDead()||nested.contains(player.getUniqueId()))return;
    String key=player.getUniqueId()+":"+active.circuitId()+":"+trigger;
    long now=System.currentTimeMillis();
    CircuitNode signal=activeTrigger(player,active);
    if(signal!=null&&!signal.fragmentId().equals(trigger))signal=null;
    if (signal == null) return;
    if (now < cooldown.getOrDefault(key, 0L)) return;
    cooldown.put(
        key,
        now
            + (long)
                (Math.max(
                        .25,
                        Math.min(
                            60,
                            number(
                                signal,
                                trigger.equals("PERIODIC_SIGNAL") ? "seconds" : "cooldown",
                                trigger.equals("PERIODIC_SIGNAL") ? 1 : .75)))
                    * 1000
                    * temporalScale(player)));
    UUID owner = player.getUniqueId();
    Bukkit.getScheduler()
        .runTask(
            plugin,
            () -> {
              Player p = Bukkit.getPlayer(owner);
              if (p != null && nested.add(owner))
                try {
                  if(database.circuitActive(owner,active.circuitId()))spells.cast(p,active.circuitId(),trigger);
                } finally {
                  nested.remove(owner);
                }
            });
  }

  boolean blocksCast(Player p, CompiledSpell spell) {
    return constructs.stream()
        .anyMatch(c ->
            inside(c, p.getLocation())
                && !c.owner.equals(p.getUniqueId())
                && (c.kind.equals("SILENCE_DOMAIN")
                        && (has(spell, "DELAY")
                            || has(spell, "TIMER")
                            || has(spell, "DELAYED_DETONATION"))
                    || c.kind.equals("RESTRICTED_ZONE")
                        && spell.executionOrder().stream()
                            .anyMatch(n ->
                                Arrays.asList(c.restricted.split(",")).contains(n.fragmentId())
                                    || Arrays.asList(c.restricted.split(","))
                                        .contains(
                                            spell
                                                .resolvedDefinitions()
                                                .get(n.nodeId())
                                                .category()
                                                .name()))));
  }

  double temporalScale(Player p) {
    boolean domain =
        constructs.stream()
            .anyMatch(c -> c.kind.equals("TIME_DILATION") && inside(c, p.getLocation()));
    if (domain) return 2;
    int accumulated =
        stacks.entrySet().stream()
            .filter(e -> e.getKey().contains(":" + p.getUniqueId() + ":TIME"))
            .mapToInt(e -> e.getValue().count)
            .max()
            .orElse(0);
    return 1 + accumulated * .1;
  }

  boolean inside(Construct c, Location l) {
    return c.origin.getWorld() == l.getWorld()
        && c.origin.distanceSquared(l) <= c.radius * c.radius;
  }

  void execute(Player p, CompiledSpell spell, Location origin) {
    currentBudget = new int[] {Math.max(0, 512 - spell.runtimeCost())};
    for (CircuitNode node : spell.executionOrder()) {
      String id = node.fragmentId();
      if (id.equals("SPELL_APPRAISAL")) spells.appraise(p);
      if (id.equals("BARRIER")) barriers.put(p.getUniqueId(), (double) (10 + node.level() * 5));
      if (ExpansionCatalog.ids(Category.SHAPE).contains(id))
        manifest(
            p,
            id,
            origin == null
                ? p.getLocation().add(p.getLocation().getDirection().multiply(3))
                : origin,
            spell,
            node.level(),
            node);
      if (id.equals("DISASSEMBLE") || id.equals("DESUMMON")) clear(p.getUniqueId(), true);
      if (id.equals("SUMMON_COMMAND"))
        for (Construct c : constructs)
          if (c.owner.equals(p.getUniqueId()) && references(node, c, spell))
            c.follow = node.parameters().getOrDefault("command", "follow");
      if (id.equals("ADMIN_INTERRUPT") && p.isOp()) {
        String cast = node.parameters().get("uuid");
        if (cast != null) {
          spells.cancelInstance(UUID.fromString(cast));
          continue;
        }
        String target = node.parameters().get("owner");
        if (target != null) spells.cancel(UUID.fromString(target));
      }
    }
  }

  private void field(Player p, Location origin, String kind, CompiledSpell spell, int level) {
    manifest(p, kind, origin, spell, level);
  }

  private void manifest(Player p, String id, Location at, CompiledSpell spell, int level) {
    manifest(
        p,
        id,
        at,
        spell,
        level,
        spell.executionOrder().stream()
            .filter(n -> n.fragmentId().equals(id))
            .findFirst()
            .orElse(null));
  }

  private void manifest(
      Player p, String id, Location at, CompiledSpell spell, int level, CircuitNode definition) {
    if (constructs.stream().filter(c -> c.owner.equals(p.getUniqueId())).count()
            >= Math.max(1, plugin.getConfig().getInt("expansion.maximum-per-player", 8))
        || constructs.size()
            >= Math.min(64, Math.max(1, plugin.getConfig().getInt("expansion.maximum-global", 32)))
        || constructs.stream().mapToInt(c -> c.entities.size()).sum() + 9 > 192
        || !at.isChunkLoaded()
        || disabled.blocks(at)
        || !protection.canBuild(p, at)) return;
    Construct c = new Construct();
    c.linked = has(spell, "SUMMON_LINK");
    c.energy =
        spell.manaCost()
            / Math.max(
                1,
                spell.executionOrder().stream()
                    .filter(n -> ExpansionCatalog.ids(Category.SHAPE).contains(n.fragmentId()))
                    .count());
    c.sourceNode = definition == null ? UUID.randomUUID() : definition.nodeId();
    c.effect = spell;
    c.owner = p.getUniqueId();
    c.budget =
        currentBudget == null ? new int[] {Math.max(0, 512 - spell.runtimeCost())} : currentBudget;
    c.kind = id;
    c.origin = at.clone();
    c.until = System.currentTimeMillis() + Math.min(30000, 4000 + level * 3000);
    c.upkeep = 1 + level * .3;
    // A retained circuit is executed only after removing all creation nodes; no recursive summons.
    Circuit source = database.circuit(spell.circuitId()).orElse(null);
    c.circuit = source;
    if (id.startsWith("SUMMON_") || id.equals("ILLUSION")) {
      int count = id.equals("SUMMON_SWARM") ? Math.min(5, level + 1) : 1;
      for (int i = 0; i < count; i++) {
        Location spawn = at.clone().add(i * .4, 0, 0);
        if (!passable(spawn)) continue;
        EntityType type =
            switch (id) {
              case "SUMMON_BEAST" -> EntityType.WOLF;
              case "SUMMON_GUARDIAN" -> EntityType.IRON_GOLEM;
              case "SUMMON_SWARM" -> EntityType.BEE;
              case "SUMMON_CLONE" -> EntityType.ALLAY;
              default -> EntityType.VEX;
            };
        Entity entity = at.getWorld().spawnEntity(spawn, type);
        entity.setPersistent(false);
        entity.addScoreboardTag("msf_construct");
        entity.addScoreboardTag("msf_owner:" + c.owner);
        if (entity instanceof LivingEntity living) {
          living.setRemoveWhenFarAway(true);
          living.setCanPickupItems(false);
        }
        if (entity instanceof Tameable tame) tame.setOwner(p);
        c.entities.add(entity);
      }
    } else if (id.equals("WEAPON_MANIFEST")) {
      var display = at.getWorld().spawn(at, ItemDisplay.class);
      display.setItemStack(new org.bukkit.inventory.ItemStack(Material.NETHERITE_SWORD));
      display.setPersistent(false);
      display.addScoreboardTag("msf_construct");
      c.entities.add(display);
    } else if (id.equals("MATERIALIZE")
        || id.equals("FLOATING_CRYSTAL")
        || id.equals("TURRET")
        || id.equals("PORTAL")) {
      var display = at.getWorld().spawn(at, org.bukkit.entity.BlockDisplay.class);
      display.setBlock(
          (id.equals("PORTAL") ? Material.CRYING_OBSIDIAN : Material.AMETHYST_BLOCK)
              .createBlockData());
      display.setPersistent(false);
      display.addScoreboardTag("msf_construct");
      c.entities.add(display);
    } else if (id.equals("WALL_MANIFEST") || id.equals("PLATFORM")) {
      // Physical collision entities avoid replacing blocks or overwriting concurrent player edits.
      for (int x = -1; x <= 1; x++)
        for (int y = 0; y < 3; y++) {
          Location loc =
              id.equals("PLATFORM") ? at.clone().add(x, -1, y - 1) : at.clone().add(x, y, 0);
          if (!protection.canBuild(p, loc) || !loc.getBlock().isPassable()) continue;
          var shulker = loc.getWorld().spawn(loc, Shulker.class);
          shulker.setAI(false);
          shulker.setSilent(true);
          shulker.setInvulnerable(true);
          shulker.setPersistent(false);
          shulker.addScoreboardTag("msf_construct");
          c.entities.add(shulker);
        }
    }
    if (definition != null) {
      c.restricted =
          definition.parameters().getOrDefault("restricted", "PROJECTILE").toUpperCase(Locale.ROOT);
      c.until =
          System.currentTimeMillis()
              + (long)
                  (Math.max(1, Math.min(30, number(definition, "duration", 4 + level * 3))) * 1000);
      c.radius = Math.max(1, Math.min(12, number(definition, "radius", 6)));
      c.upkeep =
          Math.max(p.isOp() ? 0 : .2, Math.min(50, number(definition, "upkeep", 1 + level * .3)));
    }
    c.destination = p.getLocation().clone();
    if (id.equals("PORTAL") && protection.canBuild(p, c.destination)) {
      var exit = c.destination.getWorld().spawn(c.destination, BlockDisplay.class);
      exit.setBlock(Material.CRYING_OBSIDIAN.createBlockData());
      exit.setPersistent(false);
      exit.addScoreboardTag("msf_construct");
      c.entities.add(exit);
    }
    CircuitNode behavior =
        spell.executionOrder().stream()
            .filter(n -> n.fragmentId().equals("SUMMON_BEHAVIOR") && references(n, c, spell))
            .findFirst()
            .orElse(null);
    if (behavior != null) {
      c.follow = behavior.parameters().getOrDefault("command", "follow");
      c.condition = behavior.parameters().getOrDefault("condition", "always");
      c.threshold = Math.max(0, Math.min(1, number(behavior, "threshold", .25)));
    } else if (id.equals("SUMMON_GUARDIAN")) c.follow = "defend";
    else if (id.equals("SUMMON_BEAST")) c.follow = "attack";
    CircuitNode cast =
        spell.executionOrder().stream()
            .filter(n ->
                (n.fragmentId().equals("SUMMON_CAST") || n.fragmentId().equals("TURRET"))
                    && references(n, c, spell))
            .findFirst()
            .orElse(null);
    c.castEnabled = cast != null || id.equals("WEAPON_MANIFEST");
    if (cast != null) {
      String child = cast.parameters().get("spell_uuid");
      if (child != null) {
        Circuit requested = database.circuit(UUID.fromString(child)).orElse(null);
        c.circuit =
            requested != null && requested.ownerId().equals(p.getUniqueId()) ? requested : null;
      }
    }
    CircuitNode ending =
        spell.executionOrder().stream()
            .filter(n -> n.fragmentId().equals("SUMMON_ON_END") && references(n, c, spell))
            .findFirst()
            .orElse(null);
    if (ending != null)
      c.endSpell =
          ending.parameters().containsKey("end_spell_uuid")
              ? UUID.fromString(ending.parameters().get("end_spell_uuid"))
              : spell.circuitId();
    constructs.add(c);
    anchors.put(p.getUniqueId(), at.clone());
  }

  private static boolean references(CircuitNode control, Construct construct, CompiledSpell spell) {
    var inputs =
        spell.edges().stream()
            .filter(e ->
                e.targetNodeId().equals(control.nodeId())
                    && (e.targetPortId().equals("entity_in")
                        || e.targetPortId().equals("location_in")))
            .map(CircuitEdge::sourceNodeId)
            .toList();
    if (inputs.isEmpty()) return true;
    Set<UUID> seen = new HashSet<>();
    ArrayDeque<UUID> queue = new ArrayDeque<>(inputs);
    while (!queue.isEmpty()) {
      UUID id = queue.removeFirst();
      if (!seen.add(id)) continue;
      if (id.equals(construct.sourceNode)) return true;
      for (var edge : spell.edges())
        if (edge.targetNodeId().equals(id)) queue.add(edge.sourceNodeId());
    }
    return false;
  }

  public List<Entity> constructs(UUID owner, UUID source) {
    return constructs.stream()
        .filter(c -> c.owner.equals(owner) && c.sourceNode.equals(source))
        .flatMap(c -> c.entities.stream())
        .filter(Entity::isValid)
        .toList();
  }

  private static boolean passable(Location at) {
    return at.isChunkLoaded()
        && at.getBlock().isPassable()
        && at.clone().add(0, 1, 0).getBlock().isPassable();
  }

  private void tick() {
    long now = System.currentTimeMillis();
    stacks.entrySet().removeIf(e -> e.getValue().expires < now);
    for (var entry : List.copyOf(stacks.entrySet())) {
      String[] parts = entry.getKey().split(":");
      if (parts.length != 3) continue;
      String element = parts[2];
      if (!element.equals("SONIC") && !element.equals("BLOOD")) continue;
      Player caster = Bukkit.getPlayer(UUID.fromString(parts[0]));
      Entity entity = Bukkit.getEntity(UUID.fromString(parts[1]));
      CompiledSpell plan = plans.get(entry.getValue().circuit);
      if (caster == null || !(entity instanceof LivingEntity target) || plan == null) continue;
      if (element.equals("BLOOD")) hit(caster, target, entry.getValue().count * .4, plan);
      else {
        Location previous = sonicPositions.get(target.getUniqueId());
        if (previous != null
            && previous.getWorld() == target.getWorld()
            && previous.distanceSquared(target.getLocation()) > .25) {
          stacks.remove(entry.getKey());
          sonicPositions.remove(target.getUniqueId());
          hit(caster, target, entry.getValue().count * 3.0, plan);
        }
      }
    }
    Set<UUID> usedPlans = new HashSet<>();
    for (Stack stack : stacks.values()) usedPlans.add(stack.circuit);
    plans.keySet().retainAll(usedPlans);
    sonicPositions
        .keySet()
        .removeIf(id -> stacks.keySet().stream().noneMatch(k -> k.contains(":" + id + ":SONIC")));
    threatExpiry
        .entrySet()
        .removeIf(entry -> {
          if (entry.getValue() < now) {
            threats.remove(entry.getKey());
            return true;
          }
          return false;
        });
    cooldown.entrySet().removeIf(e -> e.getValue() + 30000 < now);
    for (Construct c : List.copyOf(constructs)) {
      if (!constructs.contains(c)) continue;
      Player owner = Bukkit.getPlayer(c.owner);
      if (owner == null
          || now > c.until
          || !c.origin.isChunkLoaded()
          || owner.getWorld() != c.origin.getWorld()
          || !(c.linked ? mana.consume(owner, c.upkeep * .5) : c.energy >= c.upkeep * .5)
          || disabled.blocks(c.origin)) {
        c.entities.forEach(Entity::remove);
        constructs.remove(c);
        if (owner != null && c.endSpell != null) {
          Circuit ending = database.circuit(c.endSpell).orElse(null);
          if (ending != null && ending.ownerId().equals(owner.getUniqueId()))
            c.budget[0] -= spells.castDerived(owner, ending, c.origin, c.budget[0]);
        }
        continue;
      }
      if (!c.linked) c.energy = Math.max(0, c.energy - c.upkeep * .5);
      c.entities.removeIf(e -> !e.isValid());
      if (c.castEnabled
          && c.circuit != null
          && now >= c.nextCast
          && (c.condition.equals("always")
              || c.condition.equals("owner_low_hp")
                  && owner.getHealth() / Math.max(1, owner.getMaxHealth()) < c.threshold
              || c.condition.equals("enemy_nearby")
                  && owner.getNearbyEntities(8, 8, 8).stream()
                      .anyMatch(
                          e -> e instanceof LivingEntity living && safe(owner, living, false)))) {
        c.nextCast = now + 2000;
        Location from = c.entities.isEmpty() ? c.origin : c.entities.getFirst().getLocation();
        c.budget[0] -= spells.castDerived(owner, c.circuit, from, c.budget[0]);
      }

      for (Entity e : c.entities) {
        if (e instanceof Mob mob) {
          LivingEntity enemy =
              owner.getNearbyEntities(10, 10, 10).stream()
                  .filter(LivingEntity.class::isInstance)
                  .map(LivingEntity.class::cast)
                  .filter(v ->
                      safe(owner, v, false) && !v.getScoreboardTags().contains("msf_construct"))
                  .findFirst()
                  .orElse(null);
          if (c.kind.equals("SUMMON_CLONE")) {
            if (enemy instanceof Mob hostile) hostile.setTarget(mob);
          } else if (enemy != null && !c.follow.equals("follow")) mob.setTarget(enemy);
          else if (c.follow.equals("follow")
              && e.getLocation().distanceSquared(owner.getLocation()) > 16)
            e.setVelocity(
                owner
                    .getLocation()
                    .toVector()
                    .subtract(e.getLocation().toVector())
                    .normalize()
                    .multiply(.25));
        }
      }
      if (c.kind.equals("WEAPON_MANIFEST")) {
        c.origin = owner.getLocation().add(owner.getLocation().getDirection().multiply(1.5));
        for (Entity display : c.entities) display.teleport(c.origin);
      }
      List<Entity> domainTargets =
          c.origin.getWorld().getNearbyEntities(c.origin, c.radius, c.radius, c.radius).stream()
              .limit(64)
              .toList();
      long friends =
          domainTargets.stream()
              .filter(e ->
                  e == owner || e instanceof Player ally && DefaultSpellService.allied(owner, ally))
              .count();
      for (Entity e : domainTargets) {
        if (e instanceof Projectile projectile
            && (c.kind.equals("TIME_DILATION") || c.kind.equals("BOUNDARY")))
          projectile.setVelocity(projectile.getVelocity().multiply(.65));
        if (!(e instanceof LivingEntity living)) continue;
        boolean friend =
            living == owner || living instanceof Player p && DefaultSpellService.allied(owner, p);
        switch (c.kind) {
          case "GRAVITY_INVERSION" -> {
            if (safe(owner, living, false)) living.setVelocity(new Vector(0, .22, 0));
          }
          case "STASIS" -> {
            if (safe(owner, living, false))
              living.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 12, 5));
          }
          case "DECAY_DOMAIN", "MIST" -> {
            if (safe(owner, living, false)) {
              int accumulation = add(owner, living, c.kind, 1, null, c.effect.circuitId());
              living.addPotionEffect(
                  new PotionEffect(PotionEffectType.WEAKNESS, 30, Math.min(3, accumulation / 3)));
            }
          }
          case "STEAM" -> {
            if (safe(owner, living, false)) {
              living.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 0));
              hit(owner, living, 1, c.effect);
            }
          }
          case "RENEWAL_DOMAIN", "EQUILIBRIUM" -> {
            if (friend) {
              double amount = c.kind.equals("EQUILIBRIUM") ? 1.0 / Math.max(1, friends) : 1;
              if (mana.consume(owner, 40 * amount)) heal(living, amount);
            }
          }
          case "PORTAL" -> {
            if (friend
                && e.getLocation().distanceSquared(c.origin) < 2
                && passable(c.destination)
                && protection.canBuild(owner, c.destination)) e.teleport(c.destination);
          }
          default -> {}
        }
      }
      c.origin
          .getWorld()
          .spawnParticle(Particle.END_ROD, c.origin.clone().add(0, 1, 0), 2, .7, .2, .7, 0);
    }
    var enabledIds=new HashSet<UUID>();
    var enemyObservations=new HashMap<UUID,Set<UUID>>();
    for (Player p : Bukkit.getOnlinePlayers()) for(Circuit active:database.activeCircuits(p.getUniqueId())){
      enabledIds.add(active.circuitId());
      CircuitNode trigger = activeTrigger(p,active);
      if (trigger == null) continue;
      String id = trigger.fragmentId();
      if (id.equals("PERIODIC_SIGNAL")) emitCircuit(p,id,active);
      if (id.equals("ON_LOW_HP") || id.equals("ON_LOW_MANA")) {
        double fraction =
            id.equals("ON_LOW_HP")
                ? p.getHealth() / Math.max(1, p.getMaxHealth())
                : mana.current(p) / Math.max(1, mana.capacity(p));
        double threshold = number(trigger, "threshold", .25);
        String k = p.getUniqueId()+":"+active.circuitId()+":"+id;
        boolean low = fraction < threshold;
        Boolean previous = edges.put(k, low);
        if (low && !Boolean.TRUE.equals(previous)) emitCircuit(p,id,active);
      }
      stationary.putIfAbsent(p.getUniqueId(), now);
      if (id.equals("ON_STATIONARY")) {
        String k = p.getUniqueId()+":"+active.circuitId()+":stationary";
        boolean stopped =
            now - stationary.get(p.getUniqueId()) > number(trigger, "seconds", 3) * 1000;
        Boolean old = edges.put(k, stopped);
        if (stopped && !Boolean.TRUE.equals(old)) emitCircuit(p,id,active);
      }
      if (id.equals("ON_ENEMY_ENTER") || id.equals("ON_ENEMY_EXIT")) {
        Set<UUID> current=enemyObservations.computeIfAbsent(p.getUniqueId(),owner->{
          var found=new HashSet<UUID>();for(Entity e:p.getNearbyEntities(8,8,8))if(e instanceof LivingEntity living&&safe(p,living,false))found.add(e.getUniqueId());return found;});
        Set<UUID> old = nearby.put(active.circuitId(), current);
        if (old != null
            && (id.equals("ON_ENEMY_ENTER")
                ? current.stream().anyMatch(e -> !old.contains(e))
                : old.stream().anyMatch(e -> !current.contains(e)))) emitCircuit(p,id,active);
      }
    }
    triggerPlans.keySet().retainAll(enabledIds);nearby.keySet().retainAll(enabledIds);
  }

  @EventHandler
  public void signal(net.monacraft.spellforge.api.SpellSignalEvent e) {
    if (!e.signal().equals("ON_GLOBAL_EVENT") && !e.signal().equals("ON_ADMIN_COMMAND")
        || e.player().isOp()) emit(e.player(), e.signal());
  }

  @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
  public void barrier(EntityDamageEvent e) {
    if (!(e.getEntity() instanceof Player p)) return;
    Double shield = barriers.get(p.getUniqueId());
    if (shield == null || shield <= 0 || e.getFinalDamage() <= 0) return;
    double absorbed = Math.min(shield, e.getFinalDamage());
    barriers.put(p.getUniqueId(), shield - absorbed);
    if (absorbed >= e.getFinalDamage()) e.setCancelled(true);
    else e.setDamage(e.getDamage() * (1 - absorbed / e.getFinalDamage()));
    if (shield - absorbed <= 0) {
      barriers.remove(p.getUniqueId());
      emit(p, "ON_BARRIER_BREAK");
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void equip(PlayerItemHeldEvent e) {
    emit(e.getPlayer(), "ON_EQUIP");
  }

  @EventHandler
  public void armor(com.destroystokyo.paper.event.player.PlayerArmorChangeEvent e) {
    emit(e.getPlayer(), "ON_EQUIP");
  }

  @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
  public void damage(EntityDamageByEntityEvent e) {
    Entity direct = e.getDamager();
    Entity source =
        direct instanceof Projectile shot && shot.getShooter() instanceof Entity shooter
            ? shooter
            : direct;
    if (e.getEntity() instanceof Player victim) {
      attackers.put(victim.getUniqueId(), source.getUniqueId());
      String threatKey = victim.getUniqueId() + ":" + source.getUniqueId();
      threats.merge(threatKey, e.getFinalDamage(), Double::sum);
      threatExpiry.put(threatKey, System.currentTimeMillis() + 30000);
      if (e.isApplicable(EntityDamageEvent.DamageModifier.BLOCKING)
          && e.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) < 0) emit(victim, "ON_BLOCK");
    }
    if (source instanceof Player p && e.getEntity() instanceof LivingEntity target) {
      hits.put(p.getUniqueId(), target.getUniqueId());
      if (!(direct instanceof Projectile)) {
        emit(p, "ON_HIT");
        long now=System.currentTimeMillis();
        for(var active:database.activeCircuits(p.getUniqueId())){
          var comboNode=activeTrigger(p,active);if(comboNode==null||!comboNode.fragmentId().equals("ON_COMBO"))continue;
          String combo=p.getUniqueId()+":"+active.circuitId()+":combo";
          double n=now-cooldown.getOrDefault(combo,0L)<2000?threats.getOrDefault(combo,0.0)+1:1;
          cooldown.put(combo,now);threats.put(combo,n);
          int required=(int)Math.max(1,Math.min(16,number(comboNode,"count",3)));
          if(n>=required){emitCircuit(p,"ON_COMBO",active);threats.put(combo,0.0);}
        }
        if (e.isCritical()) emit(p, "ON_CRITICAL");
      }
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void shoot(EntityShootBowEvent e) {
    if (e.getEntity() instanceof Player p) {
      int sand =
          stacks.entrySet().stream()
              .filter(v -> v.getKey().contains(":" + p.getUniqueId() + ":SAND"))
              .mapToInt(v -> v.getValue().count)
              .max()
              .orElse(0);
      if (sand > 0) {
        Vector velocity = e.getProjectile().getVelocity();
        double speed = velocity.length();
        var random = java.util.concurrent.ThreadLocalRandom.current();
        velocity.add(
            new Vector(random.nextDouble(-1, 1), random.nextDouble(-1, 1), random.nextDouble(-1, 1))
                .multiply(sand * .015));
        if (velocity.lengthSquared() > .001)
          e.getProjectile().setVelocity(velocity.normalize().multiply(speed));
      }
      emit(p, "ON_SHOOT");
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void jump(com.destroystokyo.paper.event.player.PlayerJumpEvent e) {
    emit(e.getPlayer(), "ON_JUMP");
  }

  @EventHandler(ignoreCancelled = true)
  public void sprint(PlayerToggleSprintEvent e) {
    if (e.isSprinting()) emit(e.getPlayer(), "ON_SPRINT_START");
  }

  @EventHandler(ignoreCancelled = true)
  public void move(PlayerMoveEvent e) {
    if (e.getTo() == null) return;
    if (e.getFrom().getWorld() == e.getTo().getWorld()
        && e.getFrom().distanceSquared(e.getTo()) > .001) {
      stationary.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void status(EntityPotionEffectEvent e) {
    if (e.getEntity() instanceof Player p)
      emit(p, e.getNewEffect() != null ? "ON_STATUS_APPLY" : "ON_STATUS_REMOVE");
  }

  @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
  public void heal(EntityRegainHealthEvent e) {
    int curse =
        stacks.entrySet().stream()
            .filter(s -> s.getKey().contains(":" + e.getEntity().getUniqueId() + ":CURSE"))
            .mapToInt(s -> s.getValue().count)
            .max()
            .orElse(0);
    e.setAmount(e.getAmount() * Math.max(.2, 1 - curse * .08));
    if (e.getEntity() instanceof Player p) emit(p, "ON_HEAL");
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    clear(e.getPlayer().getUniqueId(), false);
  }

  @EventHandler
  public void drops(EntityDeathEvent e) {
    if (e.getEntity().getScoreboardTags().contains("msf_construct")) {
      e.getDrops().clear();
      e.setDroppedExp(0);
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void enterBlock(EntityEnterBlockEvent event) {
    if (event.getEntity().getScoreboardTags().contains("msf_construct")) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void pickup(EntityPickupItemEvent event) {
    if (event.getEntity().getScoreboardTags().contains("msf_construct")) event.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void changeBlock(EntityChangeBlockEvent e) {
    if (e.getEntity().getScoreboardTags().contains("msf_construct")) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void interact(PlayerInteractEntityEvent e) {
    if (e.getRightClicked().getScoreboardTags().contains("msf_construct")) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
  public void constructDamage(EntityDamageByEntityEvent e) {
    if (!e.getDamager().getScoreboardTags().contains("msf_construct")) return;
    Player owner =
        constructs.stream()
            .filter(c -> c.entities.contains(e.getDamager()))
            .map(c -> Bukkit.getPlayer(c.owner))
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
    if (owner == null
        || !(e.getEntity() instanceof LivingEntity target)
        || !safe(owner, target, false)) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void breed(EntityBreedEvent e) {
    if (e.getFather().getScoreboardTags().contains("msf_construct")
        || e.getMother().getScoreboardTags().contains("msf_construct")) e.setCancelled(true);
  }

  @EventHandler
  public void stale(org.bukkit.event.world.EntitiesLoadEvent e) {
    for (Entity entity : e.getEntities())
      if (entity.getScoreboardTags().contains("msf_construct")
          && constructs.stream().noneMatch(c -> c.entities.contains(entity))) entity.remove();
  }

  @EventHandler(ignoreCancelled = true)
  public void targeting(EntityTargetLivingEntityEvent e) {
    if (!e.getEntity().getScoreboardTags().contains("msf_construct")) return;
    Player owner =
        constructs.stream()
            .filter(c -> c.entities.contains(e.getEntity()))
            .map(c -> Bukkit.getPlayer(c.owner))
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
    if (owner == null || e.getTarget() != null && !safe(owner, e.getTarget(), false))
      e.setCancelled(true);
  }

  void clear(UUID owner, boolean refund) {
    for (Iterator<Construct> it = constructs.iterator(); it.hasNext(); ) {
      Construct c = it.next();
      if (c.owner.equals(owner)) {
        c.entities.forEach(Entity::remove);
        it.remove();
        if (refund) {
          Player p = Bukkit.getPlayer(owner);
          if (p != null) mana.restore(p, Math.min(10, Math.max(0, c.energy) * .25));
        }
      }
    }
    barriers.remove(owner);
    anchors.remove(owner);
    nearby.remove(owner);
    var ownedPlans=triggerPlans.entrySet().stream().filter(e->e.getValue().owner().equals(owner)).map(Map.Entry::getKey).toList();
    ownedPlans.forEach(id->{triggerPlans.remove(id);nearby.remove(id);});
    stationary.remove(owner);
    attackers.remove(owner);
    hits.remove(owner);
    stacks.keySet().removeIf(k -> k.startsWith(owner + ":"));
    threats.keySet().removeIf(k -> k.startsWith(owner + ":"));
    edges.keySet().removeIf(k -> k.startsWith(owner + ":"));
  }

  void clearAll() {
    triggerPlans.clear();nearby.clear();
    for (Construct c : constructs) c.entities.forEach(Entity::remove);
    constructs.clear();
    stacks.clear();
    barriers.clear();
    anchors.clear();
  }

  void close() {
    task.cancel();
    clearAll();
  }

  public UUID attacker(UUID player) {
    return attackers.get(player);
  }

  public UUID lastHit(UUID player) {
    return hits.get(player);
  }

  public double threat(UUID p, UUID e) {
    return threats.getOrDefault(p + ":" + e, 0.0);
  }

  public boolean marked(UUID p, UUID e, String mark) {
    return count(p, e, mark) > 0;
  }

  public Location spell(UUID owner, String id) {
    try {
      UUID cast =
          id.isBlank()
              ? spells.getActiveCasts(owner).stream().findFirst().orElse(null)
              : UUID.fromString(id);
      return cast == null ? null : spells.activeOrigin(owner, cast);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  public Location anchor(UUID p) {
    return anchors.get(p);
  }

  private static double number(CircuitNode n, String key, double fallback) {
    try {
      double value = Double.parseDouble(n.parameters().get(key));
      return Double.isFinite(value) ? value : fallback;
    } catch (Exception e) {
      return fallback;
    }
  }
}
