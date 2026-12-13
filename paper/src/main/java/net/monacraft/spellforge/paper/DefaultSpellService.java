package net.monacraft.spellforge.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.api.SpellService;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class DefaultSpellService implements SpellService {
    private final Plugin plugin;
    private final SpellDatabase database;
    private final CircuitCompiler compiler;
    private final ManaService mana;
    private final TickBudgetManager budgets;
    private final ArcCoreService arcCores;
    private final McMmoExperienceGuard mcMmoExperience;
    private final DisabledRegionPolicy disabledRegions;
    private final SpellParticleRenderer particles;
    private final Map<UUID, Set<UUID>> active = new ConcurrentHashMap<>();
    private final Map<UUID, Set<BukkitTask>> scheduled = new ConcurrentHashMap<>();
    private final Map<String, Double> memory = new ConcurrentHashMap<>();
    private final Map<UUID, Double> freezeStacks = new ConcurrentHashMap<>();
    private final Map<UUID, Double> caramelStacks = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> storedSouls = new ConcurrentHashMap<>();
    private final Map<UUID, Long> armamentShiftCooldown = new ConcurrentHashMap<>();
    private final Set<UUID> causalPropagating = ConcurrentHashMap.newKeySet();

    void recordSoulKill(Player killer, LivingEntity victim) {
        if (killer == null || victim == null || victim.getUniqueId().equals(killer.getUniqueId())) return;
        Set<String> tags = victim.getScoreboardTags();
        if (tags.contains("mona_unique_summon") || tags.contains("mona_unique_phantom")
                || tags.contains("new_knight_gim") || tags.contains("xmona_apex_void")) return;
        storedSouls.merge(killer.getUniqueId(), 1, (a, b) -> Math.min(20, a + b));
    }

    DefaultSpellService(Plugin plugin, SpellDatabase database, CircuitCompiler compiler, ManaService mana,
                        TickBudgetManager budgets, ArcCoreService arcCores, McMmoExperienceGuard mcMmoExperience) {
        this.plugin = plugin; this.database = database; this.compiler = compiler; this.mana = mana; this.budgets = budgets;
        this.arcCores = arcCores;
        this.mcMmoExperience = mcMmoExperience;
        this.disabledRegions = new DisabledRegionPolicy(plugin);
        this.particles = new SpellParticleRenderer(plugin.getConfig());
    }

    CastResult castActive(Player player, String trigger) {
        return database.activeCircuit(player.getUniqueId())
                .map(circuit -> cast(player, circuit.circuitId(), trigger))
                .orElseGet(() -> new CastResult(false, "NO_ACTIVE_CIRCUIT", "有効な魔術回路がありません", null));
    }

    @Override public CastResult cast(Player player, UUID circuitId, String trigger) {
        Circuit circuit = database.circuit(circuitId).orElse(null);
        if (circuit == null || !circuit.ownerId().equals(player.getUniqueId())) return reject("NOT_FOUND", "魔術回路が見つかりません");
        return castCircuit(player, circuit, trigger);
    }

    CastResult castEmbedded(Player player, Circuit circuit, String trigger) {
        if (circuit == null) {
            return reject("NOT_FOUND", "封入された魔術を使用できません");
        }
        return castCircuit(player, circuit, trigger);
    }

    private CastResult castCircuit(Player player, Circuit circuit, String trigger) {
        if (disabledRegions != null && disabledRegions.blocks(player.getLocation())) {
            return reject("REGION_DISABLED", "この保護領域では魔術を発動できません");
        }
        CompilationResult compilation = compiler.compile(circuit);
        if (!compilation.valid()) return reject("INVALID_CIRCUIT", "魔術回路が無効です");
        CompiledSpell spell = compilation.spell();
        String normalizedTrigger = trigger.toUpperCase(Locale.ROOT);
        boolean acceptsTrigger = spell.resolvedDefinitions().values().stream().anyMatch(d -> d.category() == Category.TRIGGER && d.id().equals(normalizedTrigger));
        if (!acceptsTrigger && !normalizedTrigger.equals("MANUAL")) return reject("WRONG_TRIGGER", "この発動条件には反応しません");
        String blocked = precondition(player, spell);
        if (blocked != null) return reject("CONDITION", blocked);
        if (normalizedTrigger.equals("ARMAMENT_SHIFT")) {
            CircuitNode shiftNode = node(spell, "ARMAMENT_SHIFT");
            int shiftLv = shiftNode == null ? 1 : shiftNode.level();
            long cdMs = Math.max(1000L, (6L - shiftLv) * 1000L);
            long now = System.currentTimeMillis();
            if (now < armamentShiftCooldown.getOrDefault(player.getUniqueId(), 0L)) {
                return reject("ARMAMENT_SHIFT_COOLDOWN", "武装変換トリガーはクールダウン中です");
            }
            armamentShiftCooldown.put(player.getUniqueId(), now + cdMs);
        }
        if (!budgets.canStart(spell.runtimeCost())) return reject("SERVER_BUDGET", "サーバー保護のため現在は発動できません");
        double effectiveManaCost = spell.manaCost();
        CircuitNode coreLinkNode = node(spell, "CORE_LINK");
        if (coreLinkNode != null) {
            double discount = clamp(0.10 + coreLinkNode.level() * 0.10, 0.20, 0.60);
            effectiveManaCost = Math.max(0.0, effectiveManaCost * (1.0 - discount * 0.5));
        }
        if (!mana.consume(player, effectiveManaCost)) return reject("MANA", "魔力が不足しています（必要 " + (int) effectiveManaCost + "）");

        UUID castId = UUID.randomUUID(); long started = System.currentTimeMillis();
        active.computeIfAbsent(player.getUniqueId(), ignored -> ConcurrentHashMap.newKeySet()).add(castId);
        database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "STARTED", spell.manaCost(), spell.runtimeCost(), started, null);
        try {
            RuntimePlan plan = plan(player, spell, circuit.circuitId());
            if (arcCores != null && arcCores.executeFlow(player, circuit, spell, normalizedTrigger, flow -> {
                if (!flow.success()) {
                    mana.refund(player, spell.manaCost()); finish(player.getUniqueId(), castId);
                    database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "ARC_CORE_" + flow.code(),
                            spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
                    if (player.isOnline()) player.sendMessage(Component.text("術式演算核が停止しました: " + flow.code(), NamedTextColor.RED));
                    return;
                }
                try {
                    if (plan.delayTicks > 0 || plan.intervalTicks > 0) schedule(player, spell, circuit.circuitId(), castId, started, plan);
                    else {
                        for (int iteration = 0; iteration < plan.iterations; iteration++) execute(player, spell, circuit.circuitId(), plan.powerMultiplier);
                        finish(player.getUniqueId(), castId);
                        database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "SUCCESS", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
                    }
                } catch (RuntimeException error) {
                    mana.refund(player, spell.manaCost()); finish(player.getUniqueId(), castId);
                    database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "FAILED", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
                }
            })) return new CastResult(true, "ARC_CORE_RUNNING", "術式演算核を起動しました", castId);
            if (plan.delayTicks > 0 || plan.intervalTicks > 0) {
                schedule(player, spell, circuit.circuitId(), castId, started, plan);
                return new CastResult(true, "SCHEDULED", "魔術を起動しました", castId);
            }
            for (int iteration = 0; iteration < plan.iterations; iteration++) execute(player, spell, circuit.circuitId(), plan.powerMultiplier);
            finish(player.getUniqueId(), castId);
            database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "SUCCESS", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
            return new CastResult(true, "OK", "魔術を発動しました", castId);
        } catch (RuntimeException error) {
            mana.refund(player, spell.manaCost());
            database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "FAILED", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
            return reject("EXECUTION_FAILED", "魔術の実行に失敗しました");
        }
    }

    private String precondition(Player player, CompiledSpell spell) {
        CircuitNode sensor = node(spell, "MOB_SENSOR");
        if (sensor != null) {
            double radius = clamp(number(sensor, "radius", 3.0 + sensor.level() - 1), 1, 32);
            boolean found = player.getNearbyEntities(radius, radius, radius).stream().anyMatch(Mob.class::isInstance);
            if (!found) return "感知範囲内にMobがいません";
        }
        CircuitNode gate = node(spell, "MAGIC_GATE");
        if (gate != null) {
            int required = (int) clamp(number(gate, "minimum_targets", 1), 1, 32);
            double radius = clamp(number(gate, "radius", 6), 1, 32);
            long found = player.getNearbyEntities(radius, radius, radius).stream().filter(LivingEntity.class::isInstance).filter(e -> e != player).count();
            if (found < required) return "魔術門の条件を満たしていません（対象 " + found + "/" + required + "）";
        }
        return null;
    }

    private RuntimePlan plan(Player player, CompiledSpell spell, UUID circuitId) {
        double multiplier = node(spell, "AMPLIFY_X4") != null ? 4 : node(spell, "AMPLIFY_X3") != null ? 3 : node(spell, "AMPLIFY_X2") != null ? 2 : 1;
        CircuitNode variable = node(spell, "SPELL_VARIABLE");
        if (variable != null) multiplier *= clamp(1 + number(variable, "value", 0) / 100.0, 0.25, 4);
        if (node(spell, "CHAOS") != null) multiplier *= 0.75 + Math.random() * 0.5;
        String memoryKey = player.getUniqueId() + ":" + circuitId;
        if (node(spell, "RETURN_CIRCUIT") != null) multiplier *= 1 + Math.min(1.5, memory.getOrDefault(memoryKey, 0.0) * 0.1);
        int iterations = 1;
        CircuitNode repeat = node(spell, "REPEAT");
        if (repeat != null) iterations = Math.min(5, Math.max(1, (int) number(repeat, "count", repeat.level() + 1)));
        if (node(spell, "PARALLEL") != null || node(spell, "CALL") != null) iterations = Math.min(8, iterations + 1);
        CircuitNode delay = node(spell, "DELAYED_DETONATION");
        if (delay != null) {
            // Prevent REPEAT x DELAYED_DETONATION fan-out abuse
            iterations = Math.min(3, iterations);
        } else {
            delay = node(spell, "TIMER");
            if (delay == null) delay = node(spell, "DELAY");
        }
        if (node(spell, "PHANTOM_COPY") != null) {
            iterations = Math.min(3, iterations);
        }
        long delayTicks;
        if (delay != null && delay.fragmentId().equals("DELAYED_DETONATION")) {
            double sec = spell.resolvedDefinitions().get(delay.nodeId()).levels().get(delay.level()).duration();
            delayTicks = Math.max(10L, (long) Math.round(sec * 20.0));
        } else {
            delayTicks = delay == null ? 0 : (long) (clamp(number(delay, "seconds", delay.level()), 0.05, 30) * 20);
        }
        CircuitNode periodic = node(spell, "PERIODIC_SIGNAL");
        long interval = periodic == null ? 0 : (long) (clamp(number(periodic, "seconds", Math.max(1, periodic.level())), 0.25, 30) * 20);
        if (periodic != null || node(spell, "AUTOMATION") != null) iterations = Math.min(8, Math.max(iterations, periodic == null ? 3 : periodic.level() + 1));
        CircuitNode speed = node(spell, "CIRCUIT_SPEED");
        int speedMultiplier = speed == null ? 1 : Math.max(2, Math.min(8, speed.level() * 2));
        if (delayTicks > 0) delayTicks = Math.max(1, delayTicks / speedMultiplier);
        if (interval > 0) interval = Math.max(1, interval / speedMultiplier);
        return new RuntimePlan(iterations, delayTicks, interval, multiplier, speedMultiplier);
    }

    private void schedule(Player player, CompiledSpell spell, UUID circuitId, UUID castId, long started, RuntimePlan plan) {
        BukkitRunnable runnable = new BukkitRunnable() {
            int remaining = plan.iterations;
            @Override public void run() {
                try {
                    if (!player.isOnline() || remaining-- <= 0) { complete(false); return; }
                    execute(player, spell, circuitId, plan.powerMultiplier);
                    if (remaining <= 0 || plan.intervalTicks == 0) complete(true);
                } catch (RuntimeException error) {
                    complete(false);
                }
            }
            private void complete(boolean success) {
                cancel();
                finish(player.getUniqueId(), castId);
                database.auditCast(castId, player.getUniqueId(), circuitId, success ? "SUCCESS" : "FAILED", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
            }
        };
        BukkitTask task = plan.intervalTicks > 0
                ? runnable.runTaskTimer(plugin, Math.max(1, plan.delayTicks), plan.intervalTicks)
                : runnable.runTaskLater(plugin, Math.max(1, plan.delayTicks));
        scheduled.computeIfAbsent(player.getUniqueId(), ignored -> ConcurrentHashMap.newKeySet()).add(task);
    }

    private void execute(Player player, CompiledSpell spell, UUID circuitId, double planMultiplier) {
        executeInternal(player, spell, circuitId, planMultiplier, false);
    }

    private void executeInternal(Player player, CompiledSpell spell, UUID circuitId, double planMultiplier, boolean isPhantomCopy) {
        Map<String, Integer> levels = new HashMap<>();
        for (CircuitNode node : spell.executionOrder()) levels.merge(node.fragmentId(), node.level(), Math::max);
        double power = (1 + levels.getOrDefault("POWER", 0) * 0.22) * planMultiplier;

        // X-MONA Tier II & Armament-Link modifier scaling (guarded against unbounded stacking)
        CircuitNode soulRelease = node(spell, "SOUL_RELEASE");
        if (soulRelease != null && !isPhantomCopy) {
            int maxSouls = node(spell, "SOUL_STORAGE") != null
                    ? (int) spell.resolvedDefinitions().get(node(spell, "SOUL_STORAGE").nodeId()).levels().get(node(spell, "SOUL_STORAGE").level()).power()
                    : 5;
            int avail = Math.min(maxSouls, storedSouls.getOrDefault(player.getUniqueId(), 0));
            if (avail > 0) {
                storedSouls.put(player.getUniqueId(), Math.max(0, storedSouls.getOrDefault(player.getUniqueId(), 0) - avail));
                double perSoul = spell.resolvedDefinitions().get(soulRelease.nodeId()).levels().get(soulRelease.level()).power();
                power *= 1.0 + Math.min(1.20, avail * perSoul);
            }
        }
        CircuitNode royal = node(spell, "ROYAL_AUTHORITY");
        if (royal != null) {
            long allies = player.getNearbyEntities(16, 16, 16).stream()
                    .filter(Player.class::isInstance).filter(e -> e != player).limit(5).count();
            double perAlly = spell.resolvedDefinitions().get(royal.nodeId()).levels().get(royal.level()).power();
            power *= 1.0 + (allies * perAlly);
        }
        CircuitNode defConv = node(spell, "DEFENSE_CONVERSION");
        if (defConv != null) {
            // Only grants bonus if the player actually has real worn armor (> 1.0); stripped STELLAR CANNON gets 0%
            AttributeInstance armorAttr = player.getAttribute(Attribute.ARMOR);
            double wornArmor = armorAttr == null ? 0.0 : armorAttr.getValue();
            if (wornArmor >= 2.0) {
                double maxAmp = spell.resolvedDefinitions().get(defConv.nodeId()).levels().get(defConv.level()).power();
                power *= 1.0 + maxAmp * Math.min(1.0, wornArmor / 16.0);
            }
        }
        CircuitNode critFusion = node(spell, "CRITICAL_FUSION");
        if (critFusion != null) {
            double maxAmp = spell.resolvedDefinitions().get(critFusion.nodeId()).levels().get(critFusion.level()).power();
            double amp = 1.0 + maxAmp * Math.min(1.0, spell.manaCost() / 200.0);
            if (node(spell, "TRUE_DAMAGE") != null || node(spell, "ARMOR_PENETRATION") != null) {
                amp = Math.min(1.45, amp);
            }
            power *= amp;
        }
        CircuitNode coreOd = node(spell, "CORE_OVERDRIVE");
        if (coreOd != null) {
            double maxAmp = spell.resolvedDefinitions().get(coreOd.nodeId()).levels().get(coreOd.level()).power();
            power *= 1.0 + maxAmp * 0.65;
        }

        double range = Math.min(64, 16 + levels.getOrDefault("RANGE", 0) * 8);
        double radius = Math.min(12, 3 + levels.getOrDefault("AREA_SCALE", 0) * 1.5);
        CircuitNode adhesiveNode = node(spell, "ADHESIVE_FIELD");
        if (adhesiveNode != null) {
            radius = Math.max(radius, spell.resolvedDefinitions().get(adhesiveNode.nodeId()).levels().get(adhesiveNode.level()).range());
        }
        String element = spell.executionOrder().stream().map(CircuitNode::fragmentId).filter(FragmentCatalogIds.ELEMENTS::contains).findFirst().orElse("ARCANE");
        String shape = spell.executionOrder().stream().map(CircuitNode::fragmentId).filter(FragmentCatalogIds.SHAPES::contains).findFirst().orElse("BURST");
        String target = spell.executionOrder().stream().map(CircuitNode::fragmentId).filter(FragmentCatalogIds.TARGETS::contains).findFirst().orElse("LOOK_TARGET");

        List<LivingEntity> targets = new ArrayList<>(selectTargets(player, target, shape, range, radius));
        if (shape.equals("STAR_CROWN")) {
            int maxBolts = Math.max(2, levels.getOrDefault("STAR_CROWN", 1) + 1);
            player.getNearbyEntities(range, range, range).stream()
                    .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                    .filter(e -> e != player && !targets.contains(e)).limit(maxBolts)
                    .forEach(targets::add);
        }
        if (target.equals("CAUSAL_LINK")) {
            int maxLinked = Math.max(2, levels.getOrDefault("CAUSAL_LINK", 1) + 1);
            if (!targets.isEmpty()) {
                LivingEntity origin = targets.getFirst();
                origin.getNearbyEntities(10, 10, 10).stream()
                        .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                        .filter(e -> e != player && !targets.contains(e)).limit(maxLinked - 1)
                        .forEach(targets::add);
            }
        }
        if (node(spell, "CHAIN") != null && !target.equals("CAUSAL_LINK") && !targets.isEmpty()) {
            LivingEntity origin = targets.getFirst();
            origin.getNearbyEntities(Math.min(12, radius + 3), Math.min(12, radius + 3), Math.min(12, radius + 3)).stream()
                    .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).filter(entity -> entity != player && !targets.contains(entity))
                    .limit(7).forEach(targets::add);
        }
        if (element.equals("HEAL") && targets.isEmpty()) targets.add(player);
        for (LivingEntity victim : targets) applyElement(player, victim, element, power, spell, targets);
        String memoryKey = player.getUniqueId() + ":" + circuitId;
        if (node(spell, "COUNTER") != null || node(spell, "MEMORY_CORE") != null || node(spell, "RETURN_CIRCUIT") != null) {
            memory.merge(memoryKey, (double) Math.max(1, targets.size()), Double::sum);
        }
        particles.render(player, spell, element, shape, range, radius, power, targets);
        player.sendActionBar(Component.text("✦ " + element + " / " + shape + (isPhantomCopy ? " [幻影複製]" : "") + "  魔力 " + (int) mana.current(player), NamedTextColor.LIGHT_PURPLE));

        // PHANTOM_COPY: Schedule a single delayed lower-power copy (strictly non-recursive)
        CircuitNode phantomNode = node(spell, "PHANTOM_COPY");
        if (phantomNode != null && !isPhantomCopy) {
            double copyFrac = spell.resolvedDefinitions().get(phantomNode.nodeId()).levels().get(phantomNode.level()).power();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) executeInternal(player, spell, circuitId, planMultiplier * copyFrac, true);
            }, 12L);
        }
    }

    private List<LivingEntity> selectTargets(Player player, String target, String shape, double range, double radius) {
        if (target.equals("SELF")) return List.of(player);
        if (target.equals("ALLIES")) return player.getNearbyEntities(radius, radius, radius).stream().filter(Player.class::isInstance).map(Player.class::cast).filter(p -> p != player).map(LivingEntity.class::cast).toList();
        if (target.equals("AREA_TARGETS") || shape.equals("BURST") || shape.equals("RING") || shape.equals("WAVE") || shape.equals("ADHESIVE_FIELD")) {
            return player.getNearbyEntities(radius, radius, radius).stream().filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).filter(e -> e != player).limit(32).toList();
        }
        RayTraceResult trace = player.getWorld().rayTraceEntities(player.getEyeLocation(), player.getEyeLocation().getDirection(), range, 0.5,
                entity -> entity instanceof LivingEntity && entity != player);
        if (trace != null && trace.getHitEntity() instanceof LivingEntity living) return List.of(living);
        if (target.equals("NEAREST_ENEMY")) return player.getNearbyEntities(range, range, range).stream().filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                .filter(e -> e != player).min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(player.getLocation()))).map(List::of).orElse(List.of());
        return List.of();
    }

    private void applyElement(Player caster, LivingEntity target, String element, double multiplier, CompiledSpell spell, List<LivingEntity> cohort) {
        CircuitNode node = spell.executionOrder().stream().filter(n -> n.fragmentId().equals(element)).findFirst().orElse(null);
        double rawParam = node == null ? 8 : spell.resolvedDefinitions().get(node.nodeId()).levels().get(node.level()).power();
        double base = switch (element) {
            case "GOLDEN_STAR", "STELLAR_CORE", "ECLIPSE" -> 14.0 * rawParam;
            case "ABSOLUTE_ZERO", "CARAMELIZE" -> 12.0 + rawParam * 0.45;
            default -> rawParam;
        };
        double damage = Math.min(320, base * multiplier);
        CircuitNode trueDamage = node(spell, "TRUE_DAMAGE");
        if (trueDamage != null) {
            LevelParameters parameters = spell.resolvedDefinitions().get(trueDamage.nodeId()).levels().get(trueDamage.level());
            damage = Math.min(1_200, Math.max(damage, parameters.power() * multiplier));
        }

        // Boss-safe THERMAL_STOP modifier
        CircuitNode thermalStop = node(spell, "THERMAL_STOP");
        if (thermalStop != null) {
            boolean boss = target.getMaxHealth() >= 400.0;
            int slowAmp = boss ? 0 : Math.min(2, thermalStop.level() / 2);
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, boss ? 40 : 70, slowAmp));
            target.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, boss ? 40 : 70, slowAmp));
        }

        switch (element) {
            case "FIRE" -> {
                double caramel = caramelStacks.getOrDefault(target.getUniqueId(), 0.0);
                CircuitNode tr = node(spell, "THERMAL_REACTION");
                if (caramel >= 10.0) {
                    double bonus = tr != null ? spell.resolvedDefinitions().get(tr.nodeId()).levels().get(tr.level()).power() : 0.25;
                    caramelStacks.remove(target.getUniqueId());
                    damage = Math.min(480, damage * (1.0 + bonus) + caramel * 0.45);
                }
                dealDamage(caster, target, damage, spell);
                target.setFireTicks(Math.max(target.getFireTicks(), 60));
            }
            case "ICE" -> { dealDamage(caster, target, damage * 0.8, spell); target.setFreezeTicks(Math.max(target.getFreezeTicks(), target.getMaxFreezeTicks() + 40)); target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 2)); }
            case "ABSOLUTE_ZERO" -> {
                boolean boss = target.getMaxHealth() >= 400.0;
                double stacked = freezeStacks.merge(target.getUniqueId(), boss ? rawParam * 0.65 : rawParam, (a, b) -> Math.min(100.0, a + b));
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, boss ? 40 : 70, boss ? 1 : Math.min(3, (int) (stacked / 25.0))));
                CircuitNode shatter = node(spell, "FROST_SHATTER");
                if (shatter != null && stacked >= 25.0) {
                    double bonus = spell.resolvedDefinitions().get(shatter.nodeId()).levels().get(shatter.level()).power();
                    freezeStacks.remove(target.getUniqueId());
                    damage = Math.min(480, damage * (1.0 + bonus) + stacked * 0.45);
                }
                dealDamage(caster, target, damage, spell);
            }
            case "SOUL_FLAME" -> {
                int sec = node == null ? 3 : (int) Math.round(spell.resolvedDefinitions().get(node.nodeId()).levels().get(node.level()).duration());
                target.setFireTicks(Math.max(target.getFireTicks(), sec * 20));
                dealDamage(caster, target, damage, spell);
            }
            case "GOLDEN_STAR" -> {
                dealDamage(caster, target, damage, spell);
                target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 80, 0));
            }
            case "STELLAR_CORE" -> {
                double frozen = freezeStacks.getOrDefault(target.getUniqueId(), 0.0);
                if (frozen >= 20.0) {
                    // 12.1 Zero Supernova elemental reaction
                    freezeStacks.remove(target.getUniqueId());
                    damage = Math.min(520, damage * 1.35 + frozen * 0.6);
                }
                dealDamage(caster, target, damage, spell);
            }
            case "CARAMELIZE" -> {
                double stacked = caramelStacks.merge(target.getUniqueId(), rawParam, (a, b) -> Math.min(100.0, a + b));
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, target.getMaxHealth() >= 400.0 ? 0 : 1));
                if (node(spell, "THERMAL_REACTION") != null && target.getFireTicks() > 0 && stacked >= 10.0) {
                    CircuitNode tr = node(spell, "THERMAL_REACTION");
                    double bonus = spell.resolvedDefinitions().get(tr.nodeId()).levels().get(tr.level()).power();
                    caramelStacks.remove(target.getUniqueId());
                    damage = Math.min(480, damage * (1.0 + bonus));
                }
                dealDamage(caster, target, damage, spell);
            }
            case "ECLIPSE" -> dealDamage(caster, target, damage, spell);
            case "WIND" -> { dealDamage(caster, target, damage * 0.65, spell); target.setVelocity(target.getVelocity().add(target.getLocation().toVector().subtract(caster.getLocation().toVector()).normalize().multiply(1.4).setY(0.5))); }
            case "EARTH" -> { dealDamage(caster, target, damage * 1.25, spell); target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1)); }
            case "LIGHTNING" -> { target.getWorld().strikeLightningEffect(target.getLocation()); dealDamage(caster, target, damage * 1.1, spell); }
            case "WATER" -> { dealDamage(caster, target, damage * 0.7, spell); target.setFireTicks(0); target.setVelocity(target.getVelocity().multiply(0.5)); }
            case "LIGHT" -> { dealDamage(caster, target, damage, spell); target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 120, 0)); }
            case "DARK" -> { dealDamage(caster, target, damage, spell); target.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 80, 0)); }
            case "POISON" -> { dealDamage(caster, target, damage * 0.45, spell); target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 100, 1)); }
            case "GRAVITY" -> { dealDamage(caster, target, damage * 0.8, spell); target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 35, 2)); }
            case "HEAL" -> target.setHealth(Math.min(target.getMaxHealth(), target.getHealth() + damage));
            default -> dealDamage(caster, target, damage, spell);
        }

        // CAUSAL_LINK single-pass damage propagation (strictly non-recursive)
        if (node(spell, "CAUSAL_LINK") != null && cohort.size() > 1 && causalPropagating.add(target.getUniqueId())) {
            try {
                double shared = damage * 0.35;
                for (LivingEntity linked : cohort) {
                    if (linked != target && linked.isValid() && !linked.isDead() && !causalPropagating.contains(linked.getUniqueId())) {
                        causalPropagating.add(linked.getUniqueId());
                        try {
                            dealDamage(caster, linked, shared, spell);
                        } finally {
                            causalPropagating.remove(linked.getUniqueId());
                        }
                    }
                }
            } finally {
                causalPropagating.remove(target.getUniqueId());
            }
        }
    }

    private void dealDamage(Player caster, LivingEntity target, double damage, CompiledSpell spell) {
        if (target instanceof Player player && isDamageImmune(player.getGameMode())) return;
        if (node(spell, "TRUE_DAMAGE") != null) {
            PotionEffect res = target.getPotionEffect(PotionEffectType.RESISTANCE);
            double effective = res != null ? applyResistance(damage, res.getAmplifier()) : damage;
            if (effective <= 0.0) return;
            DamageSource source = DamageSource.builder(DamageType.GENERIC_KILL)
                    .withCausingEntity(caster).withDirectEntity(caster).build();
            mcMmoExperience.runWithoutExperience(caster, () -> target.damage(effective, source));
            return;
        }
        CircuitNode penetrationNode = node(spell, "ARMOR_PENETRATION");
        double adjustedDamage = damage;
        if (penetrationNode != null) {
            LevelParameters parameters = spell.resolvedDefinitions().get(penetrationNode.nodeId()).levels().get(penetrationNode.level());
            adjustedDamage = compensateForArmorPenetration(target, damage, clamp(parameters.power(), 0, 0.8));
        }
        target.damage(adjustedDamage, caster);
    }

    static double applyResistance(double damage, int amplifier) {
        if (damage <= 0.0) return 0.0;
        if (amplifier < 0) return damage;
        double reduction = Math.min(1.0, 0.2 * (amplifier + 1));
        return damage * (1.0 - reduction);
    }

    static double compensateForArmorPenetration(LivingEntity target, double damage, double penetration) {
        AttributeInstance armorAttribute = target.getAttribute(Attribute.ARMOR);
        AttributeInstance toughnessAttribute = target.getAttribute(Attribute.ARMOR_TOUGHNESS);
        double armor = armorAttribute == null ? 0 : Math.max(0, armorAttribute.getValue());
        double toughness = toughnessAttribute == null ? 0 : Math.max(0, toughnessAttribute.getValue());
        if (armor <= 0 || penetration <= 0) return damage;
        double currentMultiplier = armorMultiplier(damage, armor, toughness);
        double desiredMultiplier = armorMultiplier(damage, armor * (1 - penetration), toughness);
        return Math.min(damage * 4, damage * desiredMultiplier / Math.max(0.05, currentMultiplier));
    }

    static double armorMultiplier(double damage, double armor, double toughness) {
        double reductionPoints = Math.min(20.0, Math.max(armor / 5.0, armor - damage / (2.0 + toughness / 4.0)));
        return 1.0 - reductionPoints / 25.0;
    }

    static boolean isDamageImmune(GameMode gameMode) {
        return gameMode == GameMode.CREATIVE || gameMode == GameMode.SPECTATOR;
    }

    @Override public int cancel(UUID playerId) { Set<UUID> removed = active.remove(playerId);Set<BukkitTask> tasks=scheduled.remove(playerId);if(tasks!=null)tasks.forEach(BukkitTask::cancel);return removed == null ? 0 : removed.size(); }
    @Override public int cancelAll() { int total = active.values().stream().mapToInt(Set::size).sum(); active.clear();scheduled.values().forEach(tasks->tasks.forEach(BukkitTask::cancel));scheduled.clear();return total; }
    @Override public Collection<UUID> getActiveCasts(UUID playerId) { return Set.copyOf(active.getOrDefault(playerId, Set.of())); }
    private static CastResult reject(String code, String message) { return new CastResult(false, code, message, null); }

    private void finish(UUID playerId, UUID castId) { Set<UUID> casts=active.get(playerId);if(casts!=null)casts.remove(castId);Set<BukkitTask> tasks=scheduled.get(playerId);if(tasks!=null)tasks.removeIf(BukkitTask::isCancelled); }
    private static CircuitNode node(CompiledSpell spell,String id){return spell.executionOrder().stream().filter(n->n.fragmentId().equals(id)).findFirst().orElse(null);}
    private static double number(CircuitNode node,String key,double fallback){try{return Double.parseDouble(node.parameters().getOrDefault(key,Double.toString(fallback)));}catch(Exception ignored){return fallback;}}
    private static double clamp(double value,double min,double max){return Math.max(min,Math.min(max,value));}
    private record RuntimePlan(int iterations,long delayTicks,long intervalTicks,double powerMultiplier,int speedMultiplier){}

    private static final class FragmentCatalogIds {
        static final Set<String> ELEMENTS = Set.copyOf(FragmentCatalog.ELEMENTS);
        static final Set<String> SHAPES = Set.copyOf(FragmentCatalog.SHAPES);
        static final Set<String> TARGETS = Set.copyOf(FragmentCatalog.TARGETS);
    }
}
