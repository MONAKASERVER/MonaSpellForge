package net.monacraft.spellforge.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.api.SpellService;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.catalog.ExpansionCatalog;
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
    private java.util.function.Consumer<Player> appraisal=p->{};
    void setAppraisal(java.util.function.Consumer<Player> callback){appraisal=callback;}
    void appraise(Player p){if(p.isOp())appraisal.accept(p);}
    private final Plugin plugin;
    private final ExpansionRuntime expansion;
    private final SpellDatabase database;
    private final CircuitCompiler compiler;
    private final ManaService mana;
    private final TickBudgetManager budgets;
    private final ArcCoreService arcCores;
    private final McMmoExperienceGuard mcMmoExperience;
    private final DisabledRegionPolicy disabledRegions;
    private final SpellParticleRenderer particles;
    private final Map<UUID,Location> activeOrigins=new HashMap<>();
    private final Map<UUID,Set<BukkitTask>> castTasks=new HashMap<>();
    Location activeOrigin(UUID owner,UUID cast){return active.getOrDefault(owner,Set.of()).contains(cast)?activeOrigins.get(cast):null;}
    boolean cancelInstance(UUID cast){for(var entry:active.entrySet())if(entry.getValue().remove(cast)){var tasks=castTasks.remove(cast);if(tasks!=null){tasks.forEach(BukkitTask::cancel);var ownerTasks=scheduled.get(entry.getKey());if(ownerTasks!=null)ownerTasks.removeAll(tasks);}finish(entry.getKey(),cast,false);return true;}return false;}
    private final Map<UUID,String> castTriggers=new HashMap<>();
    private final Map<UUID, Set<UUID>> active = new ConcurrentHashMap<>();
    private final Map<UUID, Set<BukkitTask>> scheduled = new ConcurrentHashMap<>();
    private final Map<String, Double> memory = new ConcurrentHashMap<>();
    private final Map<UUID, Double> freezeStacks = new ConcurrentHashMap<>();
    private final Map<UUID, Double> caramelStacks = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> storedSouls = new ConcurrentHashMap<>();
    private final Map<UUID, Long> armamentShiftCooldown = new ConcurrentHashMap<>();
    private final Set<UUID> causalPropagating = ConcurrentHashMap.newKeySet();
    private final Map<UUID, ResonanceState> resonance = new ConcurrentHashMap<>();
    private final Map<UUID, EchoMarkState> echoMarks = new ConcurrentHashMap<>();
    private final Map<String, Boolean> edgeSignals = new ConcurrentHashMap<>();
    private final Map<String, Boolean> latchedSignals = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> damageAbsorptionLevels = new ConcurrentHashMap<>();

    private java.util.function.BiConsumer<Player,String> equipmentSignals=(player,signal)->{};
    void equipmentSignals(java.util.function.BiConsumer<Player,String> callback){equipmentSignals=callback;}
    void equipmentSignal(Player player,String signal){equipmentSignals.accept(player,signal);}
    interface IncomingEquipmentMagic {double reduce(Player caster,Player defender,double damage,CompiledSpell spell);}
    private IncomingEquipmentMagic incomingEquipment=(caster,defender,damage,spell)->damage;
    void incomingEquipment(IncomingEquipmentMagic listener){incomingEquipment=listener;}
    private final ArcProtectionAdapters equipmentProtection = new ArcProtectionAdapters();
    boolean cage(Player player,String instance,UUID entity){return expansion.cage(player,instance,entity);}
    CompiledSpell compileEquipment(Player player,Circuit circuit){if(circuit==null)return null;var result=compiler.compile(circuit,player.isOp());return result.valid()?result.spell():null;}
    boolean equipmentBudget(Player player,CompiledSpell spell){return budgets.equipment(player,spell.runtimeCost());}
    boolean equipmentPrimitiveBudget(Player player,int cost){return budgets.equipment(player,cost);}
    void reflectedEquipmentDamage(Player caster,LivingEntity victim,double damage){if(!equipmentProtection.canAffect(caster,victim)||disabledRegions.blocks(victim.getLocation()))return;DamageSource source=DamageSource.builder(DamageType.MAGIC).withCausingEntity(caster).withDirectEntity(caster).build();mcMmoExperience.runWithoutExperience(caster,()->victim.damage(damageLimit(damage),source));}
    CastResult castEquipment(Player player,Circuit circuit,EquipmentCastContext context) {
        if(!player.hasPermission("monaspellforge.use"))return reject("PERMISSION","魔術を使用する権限がありません");
        if(circuit==null||!circuit.ownerId().equals(player.getUniqueId()))return reject("NOT_FOUND","所有する術式が見つかりません");
        return castCircuit(player,circuit,"MANUAL",context.power(),context.origin(),context);
    }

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
        this.expansion = new ExpansionRuntime(plugin,this,database,mana);
    }

    CastResult castActive(Player player,String trigger){
        if(trigger.equals("RIGHT_CLICK")||trigger.equals("MANUAL"))return database.activeCircuit(player.getUniqueId()).map(c->cast(player,c.circuitId(),"MANUAL")).orElseGet(()->new CastResult(false,"NO_ACTIVE_CIRCUIT","有効な魔術回路がありません",null));
        CastResult result=new CastResult(false,"NO_MATCHING_TRIGGER","対応する有効な術式がありません",null);
        for(var circuit:database.activeCircuits(player.getUniqueId())){
            if(!expansion.matchesTrigger(player,circuit,trigger))continue;
            var next=cast(player,circuit.circuitId(),trigger);
            if(next.accepted()||!result.accepted()&&!next.code().equals("WRONG_TRIGGER"))result=next;
        }return result;
    }

    @Override public CastResult cast(Player player, UUID circuitId, String trigger) {
        Circuit circuit = database.circuit(circuitId).orElse(null);
        if (circuit == null || !circuit.ownerId().equals(player.getUniqueId())) return reject("NOT_FOUND", "魔術回路が見つかりません");
        return castCircuit(player, circuit, trigger);
    }

    CastResult castEmbedded(Player player, Circuit circuit, String trigger) {
        return castEmbedded(player, circuit, trigger, 1.0);
    }

    CastResult castEmbedded(Player player, Circuit circuit, String trigger, double focusMultiplier) {
        if (circuit == null) {
            return reject("NOT_FOUND", "封入された魔術を使用できません");
        }
        return castCircuit(player, circuit, trigger, Math.max(1.0, Math.min(2.5, focusMultiplier)));
    }

    private CastResult castCircuit(Player player, Circuit circuit, String trigger) { return castCircuit(player, circuit, trigger, 1.0); }
    private CastResult castCircuit(Player player, Circuit circuit, String trigger, double focusMultiplier) {
        return castCircuit(player, circuit, trigger, focusMultiplier, null);
    }

    CastResult castPlaced(Player player, Circuit circuit, Location origin) {
        if (origin == null || !origin.getWorld().equals(player.getWorld()) || !origin.isChunkLoaded())
            return reject("ORIGIN_UNAVAILABLE", "設置地点を使用できません");
        return castCircuit(player, circuit, "MANUAL", 1.0, origin.clone());
    }

    int castDerived(Player owner,Circuit source,Location origin,int budget){
        if(source==null)return 0;var compiled=compiler.compile(source,owner.isOp());if(!compiled.valid()||compiled.spell().runtimeCost()>budget)return 0;
        Circuit child=net.monacraft.spellforge.compiler.DerivedCircuit.withoutCreation(source,compiled.spell());
        return castPlaced(owner,child,origin).accepted()?compiled.spell().runtimeCost():0;
    }
    private CastResult castCircuit(Player player, Circuit circuit, String trigger, double focusMultiplier, Location origin) {
        return castCircuit(player,circuit,trigger,focusMultiplier,origin,null);
    }
    private CastResult castCircuit(Player player,Circuit circuit,String trigger,double focusMultiplier,Location origin,EquipmentCastContext suppliedContext) {
        if (disabledRegions != null && disabledRegions.blocks(player.getLocation())) {
            return reject("REGION_DISABLED", "この保護領域では魔術を発動できません");
        }
        if (origin != null && disabledRegions.blocks(origin)) return reject("REGION_DISABLED", "この設置地点では魔術を発動できません");
        Circuit actorCircuit=!circuit.ownerId().equals(player.getUniqueId())&&circuit.nodes().stream().anyMatch(n->n.fragmentId().equals("CUSTOM_FRAGMENT"))?new Circuit(circuit.circuitId(),player.getUniqueId(),circuit.name(),circuit.revision(),circuit.schemaVersion(),circuit.nodes(),circuit.edges(),circuit.createdAt(),circuit.updatedAt()):circuit;
        CompilationResult compilation = compiler.compile(actorCircuit, player.isOp());
        if (!compilation.valid()) return reject("INVALID_CIRCUIT", CircuitValidationFeedback.invalid(circuit,compilation));
        CompiledSpell spell = compilation.spell();
        final EquipmentCastContext equipmentContext=prepareFlight(player,spell,suppliedContext);
        if(expansion.blocksCast(player,spell))return reject("DOMAIN_RESTRICTED","この領域では指定の魔術が抑制されています");
        String normalizedTrigger = trigger.toUpperCase(Locale.ROOT);
        boolean acceptsTrigger = spell.resolvedDefinitions().values().stream().anyMatch(d -> (d.category() == Category.TRIGGER||d.id().equals("PERIODIC_SIGNAL")) && d.id().equals(normalizedTrigger));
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
        if (!player.isOp() && !budgets.canStart(spell.runtimeCost())) return reject("SERVER_BUDGET", "サーバー保護のため現在は発動できません");
        if(!budgets.equipment(player,spell.runtimeCost()))return reject("EQUIPMENT_BUDGET",budgets.equipmentRejection(player,spell.runtimeCost()));
        double effectiveManaCost = spell.manaCost() * (equipmentContext==null?focusMultiplier:equipmentContext.manaMultiplier()) * expansion.manaMultiplier(player);
        CircuitNode coreLinkNode = node(spell, "CORE_LINK");
        if (coreLinkNode != null) {
            double discount = clamp(0.10 + coreLinkNode.level() * 0.10, 0.20, 0.60);
            effectiveManaCost = Math.max(0.0, effectiveManaCost * (1.0 - discount * 0.5));
        }
        CircuitNode lifeTrade = node(spell, "LIFE_TRADE");
        double missingMana = Math.max(0, effectiveManaCost - mana.current(player));
        double hpTrade = 0;
        if (missingMana > 0 && lifeTrade != null && (equipmentContext==null||equipmentContext.funding()==null)) {
            double manaPerHealth = 2.0 + lifeTrade.level() * 0.8;
            hpTrade = missingMana / manaPerHealth;
            if (player.getHealth() <= hpTrade + 1.0) return reject("LIFE_TRADE_HEALTH", "生命換算後に体力を1以上残せません");
            player.setHealth(player.getHealth() - hpTrade);
        }
        if (!(equipmentContext!=null&&equipmentContext.funding()!=null?equipmentContext.funding().debit(effectiveManaCost):mana.consume(player, effectiveManaCost,equipmentContext!=null&&equipmentContext.emergency(),equipmentContext==null?0:equipmentContext.reserve()))) {
            if (hpTrade > 0) player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + hpTrade));
            return reject("MANA", "魔力が不足しています（必要 " + (int) effectiveManaCost + "）");
        }

        final double paidMana=effectiveManaCost;
        if(!normalizedTrigger.startsWith("ON_CAST_"))expansion.emit(player,"ON_CAST_START");
        UUID castId = UUID.randomUUID();castTriggers.put(castId,normalizedTrigger);activeOrigins.put(castId,origin==null?player.getLocation().clone():origin.clone()); long started = System.currentTimeMillis();
        active.computeIfAbsent(player.getUniqueId(), ignored -> ConcurrentHashMap.newKeySet()).add(castId);
        database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "STARTED", spell.manaCost(), spell.runtimeCost(), started, null);
        try {
            expansion.casting(player);if(player.isDead()){finish(player.getUniqueId(),castId,false);return reject("CAST_INTERRUPTED","音波反応により詠唱が中断されました");}
            if(spell.executionOrder().stream().anyMatch(n->n.parameters().containsKey("macro_instance"))){
                new MacroFlowRuntime(plugin,player,spell,slice->{double multiplier=node(slice,"AMPLIFY_X4")!=null?4:node(slice,"AMPLIFY_X3")!=null?3:node(slice,"AMPLIFY_X2")!=null?2:1;execute(player,slice,slice.circuitId(),multiplier*focusMultiplier,origin,equipmentContext);},
                    control->{var definition=spell.resolvedDefinitions().get(control.nodeId());expansion.execute(player,new CompiledSpell(spell.circuitId(),spell.revision(),List.of(control),Map.of(control.nodeId(),definition),0,definition.levels().get(control.level()).runtimeCost(),List.of()),origin);},
                    (success,code)->{finish(player.getUniqueId(),castId,success);database.auditCast(castId,player.getUniqueId(),spell.circuitId(),code,spell.manaCost(),spell.runtimeCost(),started,System.currentTimeMillis());if(!success&&player.isOnline())player.sendMessage(Component.text("創造欠片の実行を停止しました: "+code,NamedTextColor.RED));},
                    task->{scheduled.computeIfAbsent(player.getUniqueId(),k->ConcurrentHashMap.newKeySet()).add(task);castTasks.computeIfAbsent(castId,k->new HashSet<>()).add(task);},
                    ()->active.getOrDefault(player.getUniqueId(),Set.of()).contains(castId)).start(normalizedTrigger);
                return new CastResult(true,"MACRO_FLOW","創造欠片の回路を起動しました",castId);
            }
            if(flightTicks(equipmentContext)>0)flightVisual(player,castId,equipmentContext);
            RuntimePlan basePlan = plan(player, spell, circuit.circuitId());
            if(normalizedTrigger.equals("PERIODIC_SIGNAL"))basePlan=new RuntimePlan(1,0,0,basePlan.powerMultiplier,basePlan.speedMultiplier,origin);
            RuntimePlan plan = new RuntimePlan(basePlan.iterations, basePlan.delayTicks+flightTicks(equipmentContext), basePlan.intervalTicks, basePlan.powerMultiplier * focusMultiplier, basePlan.speedMultiplier, origin,equipmentContext);
            if (arcCores != null && arcCores.executeFlow(player, circuit, spell, normalizedTrigger,equipmentContext==null?Map.of():equipmentContext.inputs(), flow -> {
                if (!flow.success()) {
                    refundEquipmentCost(player, paidMana, equipmentContext); finish(player.getUniqueId(), castId,false);
                    database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "ARC_CORE_" + flow.code(),
                            spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
                    if (player.isOnline()) player.sendMessage(Component.text("術式演算核が停止しました: " + flow.code(), NamedTextColor.RED));
                    return;
                }
                try {
                    if (plan.delayTicks > 0 || plan.intervalTicks > 0) schedule(player, spell, circuit.circuitId(), castId, started, plan);
                    else {
                        for (int iteration = 0; iteration < plan.iterations; iteration++) execute(player, spell, circuit.circuitId(), plan.powerMultiplier, plan.origin,plan.equipment);
                        finish(player.getUniqueId(), castId);
                        database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "SUCCESS", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
                    }
                } catch (RuntimeException error) {
                    refundEquipmentCost(player, paidMana, equipmentContext); finish(player.getUniqueId(), castId,false);
                    database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "FAILED", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
                }
            })) return new CastResult(true, "ARC_CORE_RUNNING", "術式演算核を起動しました", castId);
            if (plan.delayTicks > 0 || plan.intervalTicks > 0) {
                schedule(player, spell, circuit.circuitId(), castId, started, plan);
                return new CastResult(true, "SCHEDULED", "魔術を起動しました", castId);
            }
            for (int iteration = 0; iteration < plan.iterations; iteration++) execute(player, spell, circuit.circuitId(), plan.powerMultiplier, plan.origin,plan.equipment);
            finish(player.getUniqueId(), castId);
            database.auditCast(castId, player.getUniqueId(), circuit.circuitId(), "SUCCESS", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
            return new CastResult(true, "OK", "魔術を発動しました", castId);
        } catch (RuntimeException error) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,"Spell execution failed for "+circuit.circuitId(),error);finish(player.getUniqueId(),castId,false);
            refundEquipmentCost(player, paidMana, equipmentContext);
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
        CircuitNode edge = node(spell, "EDGE_TRIGGER");
        if (edge != null) {
            boolean signal = bool(edge, "signal", true);
            String key = player.getUniqueId() + ":" + spell.circuitId() + ":edge";
            Boolean previous = edgeSignals.put(key, signal);
            if (!signal || Boolean.TRUE.equals(previous)) return "条件が偽から真へ変化していません";
        }
        CircuitNode latch = node(spell, "SIGNAL_LATCH");
        if (latch != null) {
            String key = player.getUniqueId() + ":" + spell.circuitId() + ":latch";
            if (bool(latch, "reset", false)) {
                latchedSignals.remove(key);
                return "保持信号をリセットしました";
            }
            if (bool(latch, "signal", true)) latchedSignals.put(key, true);
            if (!latchedSignals.getOrDefault(key, false)) return "保持信号がまだ設定されていません";
        }
        return null;
    }

    private void refundEquipmentCost(Player player,double amount,EquipmentCastContext context){if(context!=null&&context.funding()!=null)context.funding().refund(amount);else mana.refund(player,amount);}
    private EquipmentCastContext prepareFlight(Player player,CompiledSpell spell,EquipmentCastContext context){
        if(context==null||context.origin()!=null||node(spell,"PROJECTILE")==null||node(spell,"REBOUND")!=null||spell.executionOrder().stream().anyMatch(n->n.parameters().containsKey("macro_instance")))return context;
        Location start=player.getEyeLocation();Location end=null;org.bukkit.entity.Entity target=context.target()==null?null:Bukkit.getEntity(context.target());if(target!=null&&target.getWorld().equals(player.getWorld()))end=target.getLocation().add(0,target.getHeight()*.5,0);
        if(end==null){double range=Math.min(64,32*context.range());var wall=player.getWorld().rayTraceBlocks(start,start.getDirection(),range);end=wall==null?start.clone().add(start.getDirection().multiply(range)):wall.getHitPosition().toLocation(player.getWorld());}
        Map<String,Double> inputs=new HashMap<>(context.inputs());inputs.put("flight_x",end.getX());inputs.put("flight_y",end.getY());inputs.put("flight_z",end.getZ());inputs.put("flight_ticks",(double)Math.max(1,Math.min(80,Math.ceil(start.distance(end)/(1.5*context.speed())))));
        return new EquipmentCastContext(context.power(),context.range(),context.speed(),context.manaMultiplier(),context.origin(),context.target(),context.support(),context.emergency(),context.reserve(),inputs,context.funding());
    }
    private static int flightTicks(EquipmentCastContext context){return context==null?0:context.inputs().getOrDefault("flight_ticks",0.0).intValue();}
    private static Location flightEnd(Player player,EquipmentCastContext context){return new Location(player.getWorld(),context.inputs().get("flight_x"),context.inputs().get("flight_y"),context.inputs().get("flight_z"));}
    private void flightVisual(Player player,UUID castId,EquipmentCastContext context){
        Location start=player.getEyeLocation(),end=flightEnd(player,context);int duration=flightTicks(context);
        BukkitTask task=new org.bukkit.scheduler.BukkitRunnable(){int tick;public void run(){if(!player.isOnline()||player.isDead()||!player.getWorld().equals(start.getWorld())||tick>=duration){cancel();return;}double t=(double)++tick/duration;Location point=start.clone().add(end.toVector().subtract(start.toVector()).multiply(t));if(!point.isChunkLoaded()||disabledRegions.blocks(point)||!point.getBlock().isPassable()){cancel();return;}point.getWorld().spawnParticle(Particle.END_ROD,point,2,.025,.025,.025,0);}}.runTaskTimer(plugin,0,1);
        scheduled.computeIfAbsent(player.getUniqueId(),ignored->ConcurrentHashMap.newKeySet()).add(task);castTasks.computeIfAbsent(castId,ignored->new HashSet<>()).add(task);
    }

    private RuntimePlan plan(Player player, CompiledSpell spell, UUID circuitId) {
        double multiplier = node(spell, "AMPLIFY_X4") != null ? 4 : node(spell, "AMPLIFY_X3") != null ? 3 : node(spell, "AMPLIFY_X2") != null ? 2 : 1;
        CircuitNode variable = node(spell, "SPELL_VARIABLE");
        if (variable != null) {
            double value = 1 + number(variable, "value", 0) / 100.0;
            CircuitNode clampNode = node(spell, "CLAMP");
            double defaultMaximum = clampNode == null ? 4 : 1.0 + clampNode.level() * 0.6;
            multiplier *= clampNode == null ? clamp(value, 0.25, 4)
                    : clamp(value, number(clampNode, "minimum", 0.25), number(clampNode, "maximum", defaultMaximum));
        }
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
        double temporal=expansion.temporalScale(player);delayTicks=(long)(delayTicks*temporal);interval=(long)(interval*temporal);
        return new RuntimePlan(iterations, delayTicks, interval, multiplier, speedMultiplier, null);
    }

    private void schedule(Player player, CompiledSpell spell, UUID circuitId, UUID castId, long started, RuntimePlan plan) {
        BukkitRunnable runnable = new BukkitRunnable() {
            int remaining = plan.iterations;
            @Override public void run() {
                try {
                    if (!player.isOnline() || remaining-- <= 0) { complete(false); return; }
                    execute(player, spell, circuitId, plan.powerMultiplier, plan.origin,plan.equipment);
                    if (remaining <= 0 || plan.intervalTicks == 0) complete(true);
                } catch (RuntimeException error) {
                    complete(false);
                }
            }
            private void complete(boolean success) {
                cancel();
                finish(player.getUniqueId(), castId,success);
                database.auditCast(castId, player.getUniqueId(), circuitId, success ? "SUCCESS" : "FAILED", spell.manaCost(), spell.runtimeCost(), started, System.currentTimeMillis());
            }
        };
        BukkitTask task = plan.intervalTicks > 0
                ? runnable.runTaskTimer(plugin, Math.max(1, plan.delayTicks), plan.intervalTicks)
                : runnable.runTaskLater(plugin, Math.max(1, plan.delayTicks));
        scheduled.computeIfAbsent(player.getUniqueId(), ignored -> ConcurrentHashMap.newKeySet()).add(task);
        castTasks.computeIfAbsent(castId,k->new HashSet<>()).add(task);
    }

    private void execute(Player player, CompiledSpell spell, UUID circuitId, double planMultiplier, Location origin) {
        execute(player,spell,circuitId,planMultiplier,origin,null);
    }
    private void execute(Player player,CompiledSpell spell,UUID circuitId,double planMultiplier,Location origin,EquipmentCastContext equipmentContext){
        executeInternal(player,spell,circuitId,planMultiplier,false,origin,equipmentContext);
    }
    private void executeInternal(Player player, CompiledSpell spell, UUID circuitId, double planMultiplier, boolean isPhantomCopy, Location origin,EquipmentCastContext equipmentContext) {
        if (origin != null && (!player.getWorld().equals(origin.getWorld()) || !origin.isChunkLoaded()
                || disabledRegions.blocks(origin) || origin.distanceSquared(player.getLocation()) > (equipmentContext==null?24*24:64*64))) return;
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

        double range = Math.min(64, (16 + levels.getOrDefault("RANGE", 0) * 8)*(equipmentContext==null?1:equipmentContext.range()));
        double radius = Math.min(24, (3 + levels.getOrDefault("AREA_SCALE", 0) * 1.5)*(equipmentContext==null?1:equipmentContext.range()));
        CircuitNode adhesiveNode = node(spell, "ADHESIVE_FIELD");
        if (adhesiveNode != null) {
            radius = Math.max(radius, spell.resolvedDefinitions().get(adhesiveNode.nodeId()).levels().get(adhesiveNode.level()).range());
        }
        String element = spell.executionOrder().stream().map(CircuitNode::fragmentId).filter(FragmentCatalogIds.ELEMENTS::contains).findFirst().orElse("ARCANE");
        String shape = spell.executionOrder().stream().map(CircuitNode::fragmentId).filter(FragmentCatalogIds.SHAPES::contains).findFirst().orElse("BURST");
        String target = spell.executionOrder().stream().map(CircuitNode::fragmentId).filter(FragmentCatalogIds.TARGETS::contains).findFirst().orElse("LOOK_TARGET");

        List<LivingEntity> targets = new ArrayList<>(origin == null ? selectTargets(player, target, shape, range, radius, spell)
                : origin.getWorld().getNearbyEntities(origin, radius, radius, radius).stream()
                .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                .filter(entity -> target.equals("SELF") ? entity == player : target.equals("ALLIES")
                        ? entity instanceof Player ally && (ally == player || allied(player, ally)) : entity instanceof Mob)
                .filter(entity -> !disabledRegions.blocks(entity.getLocation())).limit(32).toList());
        if (origin == null && shape.equals("STAR_CROWN")) {
            int maxBolts = Math.max(2, levels.getOrDefault("STAR_CROWN", 1) + 1);
            player.getNearbyEntities(range, range, range).stream()
                    .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                    .filter(e -> e != player && !targets.contains(e)).limit(maxBolts)
                    .forEach(targets::add);
        }
        if (target.equals("CAUSAL_LINK")) {
            int maxLinked = Math.max(2, levels.getOrDefault("CAUSAL_LINK", 1) + 1);
            if (!targets.isEmpty()) {
                LivingEntity firstTarget = targets.getFirst();
                firstTarget.getNearbyEntities(10, 10, 10).stream()
                        .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                        .filter(e -> e != player && !targets.contains(e)).limit(maxLinked - 1)
                        .forEach(targets::add);
            }
        }
        if (node(spell, "CHAIN") != null && !target.equals("CAUSAL_LINK") && !targets.isEmpty()) {
            LivingEntity firstTarget = targets.getFirst();
            firstTarget.getNearbyEntities(Math.min(12, radius + 3), Math.min(12, radius + 3), Math.min(12, radius + 3)).stream()
                    .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).filter(entity -> entity != player && !targets.contains(entity))
                    .limit(7).forEach(targets::add);
        }
        if (origin == null && element.equals("HEAL") && targets.isEmpty()) targets.add(player);
        final double placedRadius = radius;
        if (origin != null) targets.removeIf(entity -> disabledRegions.blocks(entity.getLocation())
                || entity.getLocation().distanceSquared(origin) > placedRadius * placedRadius
                || !(entity instanceof Mob) && !(entity instanceof Player ally && (target.equals("SELF") && ally == player
                    || target.equals("ALLIES") && (ally == player || allied(player, ally)))));
        boolean advancedTargets=spell.executionOrder().stream().filter(n->spell.resolvedDefinitions().get(n.nodeId()).category()==Category.TARGET).count()>1||spell.executionOrder().stream().anyMatch(n->ExpansionCatalog.ids(Category.TARGET).contains(n.fragmentId()));
        TargetPipeline.Selection selection=advancedTargets?TargetPipeline.select(player,spell,range,radius,expansion,origin):null;
        if(selection!=null){targets.clear(); targets.addAll(selection.entities().stream().filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).toList());
            for(var entity:selection.entities())if(entity instanceof org.bukkit.entity.Projectile projectile)projectile.setVelocity(projectile.getVelocity().multiply(.5));
        }
        expansion.execute(player,spell,selection==null?origin:selection.location());
        if(advancedTargets&&spell.edges().stream().anyMatch(e->e.sourcePortId().equals("entity_out")||e.sourcePortId().equals("location_out"))){var resolved=TargetPipeline.select(player,spell,range,radius,expansion,origin);if(resolved!=null){targets.clear();targets.addAll(resolved.entities().stream().filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).toList());}}
        if(equipmentContext!=null){
            if(equipmentContext.target()!=null){targets.clear();org.bukkit.entity.Entity raw=Bukkit.getEntity(equipmentContext.target());if(raw instanceof LivingEntity living&&living.getWorld().equals(player.getWorld())&&living.isValid()&&!living.isDead()&&living.getLocation().distanceSquared(origin==null?player.getLocation():origin)<=range*range)targets.add(living);}
            targets.removeIf(victim->equipmentContext.support() ? !(victim instanceof Player ally&&(ally==player||allied(player,ally))) : victim==player||victim instanceof Player ally&&allied(player,ally));
            targets.removeIf(victim->victim!=player&&!(equipmentContext.support()?equipmentProtection.canSupport(player,victim):equipmentProtection.canAffect(player,victim)));
            int maximum=(int)Math.max(1,Math.min(32,equipmentContext.inputs().getOrDefault("max_targets",32.0)));if(targets.size()>maximum){var first=targets.stream().limit(maximum).toList();targets.clear();targets.addAll(first);}
            if(flightTicks(equipmentContext)>0&&node(spell,"HOMING")==null){Location impact=flightEnd(player,equipmentContext);targets.removeIf(victim->victim!=player&&victim.getLocation().distanceSquared(impact)>4);}
            if(equipmentContext.support()&&targets.isEmpty())targets.add(player);
        }
        for(CircuitNode attribute:spell.executionOrder())if(spell.resolvedDefinitions().get(attribute.nodeId()).category()==Category.ELEMENT&&(equipmentContext==null||!equipmentContext.support()||Set.of("HEAL","VITALITY").contains(attribute.fragmentId())))for(LivingEntity victim:targets)applyElement(player,victim,attribute.fragmentId(),power,spell,targets,equipmentContext==null?1:equipmentContext.inputs().getOrDefault("reaction_bonus",1.0));
        CircuitNode warp = node(spell, "WARP");
        if (warp != null && origin == null) warp(player, warp);
        if (node(spell, "ORBIT") != null) orbit(player, spell, element, power, origin);
        String memoryKey = player.getUniqueId() + ":" + circuitId;
        if (node(spell, "COUNTER") != null || node(spell, "MEMORY_CORE") != null || node(spell, "RETURN_CIRCUIT") != null) {
            memory.merge(memoryKey, (double) Math.max(1, targets.size()), Double::sum);
        }
        if(flightTicks(equipmentContext)>0&&shape.equals("PROJECTILE"))particles.render(player,spell,element,"BURST",range,radius,power,targets,flightEnd(player,equipmentContext));
        else particles.render(player, spell, element, shape, range, radius, power, targets, origin);
        player.sendActionBar(Component.text("✦ " + element + " / " + shape + (isPhantomCopy ? " [幻影複製]" : "") + "  魔力 " + (int) mana.current(player), NamedTextColor.LIGHT_PURPLE));

        // PHANTOM_COPY: Schedule a single delayed lower-power copy (strictly non-recursive)
        CircuitNode phantomNode = node(spell, "PHANTOM_COPY");
        if (phantomNode != null && !isPhantomCopy) {
            double copyFrac = spell.resolvedDefinitions().get(phantomNode.nodeId()).levels().get(phantomNode.level()).power();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) executeInternal(player, spell, circuitId, planMultiplier * copyFrac, true, origin,equipmentContext);
            }, 12L);
        }
    }

    private List<LivingEntity> selectTargets(Player player, String target, String shape, double range, double radius, CompiledSpell spell) {
        if (target.equals("SELF")) return List.of(player);
        if (target.equals("ALLIES")) return player.getNearbyEntities(radius, radius, radius).stream().filter(Player.class::isInstance).map(Player.class::cast).filter(p -> p != player).map(LivingEntity.class::cast).toList();
        if (target.equals("AREA_TARGETS") || shape.equals("BURST") || shape.equals("RING") || shape.equals("WAVE") || shape.equals("ADHESIVE_FIELD")) {
            return player.getNearbyEntities(radius, radius, radius).stream().filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).filter(e -> e != player).limit(32).toList();
        }
        Vector direction = player.getEyeLocation().getDirection().normalize();
        RayTraceResult trace = player.getWorld().rayTraceEntities(player.getEyeLocation(), direction, range, 0.5,
                entity -> entity instanceof LivingEntity && entity != player);
        if (node(spell, "REBOUND") != null) {
            RayTraceResult wall = player.getWorld().rayTraceBlocks(player.getEyeLocation(), direction, range);
            if (wall != null && (trace == null || wall.getHitPosition().distanceSquared(player.getEyeLocation().toVector())
                    < trace.getHitPosition().distanceSquared(player.getEyeLocation().toVector()))) {
                Vector normal = wall.getHitBlockFace() == null ? direction.clone().multiply(-1)
                        : wall.getHitBlockFace().getDirection();
                Vector reflected = direction.clone().subtract(normal.multiply(2 * direction.dot(normal))).normalize();
                Location bounce = wall.getHitPosition().toLocation(player.getWorld()).add(reflected.clone().multiply(0.15));
                double remaining = Math.max(1, range - bounce.distance(player.getEyeLocation()));
                RayTraceResult second = player.getWorld().rayTraceEntities(bounce, reflected, remaining, 0.5,
                        entity -> entity instanceof LivingEntity && entity != player);
                if (second != null && second.getHitEntity() instanceof LivingEntity living) return List.of(living);
                return List.of();
            }
        }
        if (trace != null && trace.getHitEntity() instanceof LivingEntity living) return List.of(living);
        if (target.equals("NEAREST_ENEMY")) return player.getNearbyEntities(range, range, range).stream().filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                .filter(e -> e != player).min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(player.getLocation()))).map(List::of).orElse(List.of());
        return List.of();
    }

    static boolean allied(Player owner, Player other) {
        var team = owner.getScoreboard().getEntryTeam(owner.getName());
        return team != null && team.hasEntry(other.getName());
    }

    private void applyElement(Player caster, LivingEntity target, String element, double multiplier, CompiledSpell spell, List<LivingEntity> cohort,double reactionBonus) {
        CircuitNode node = spell.executionOrder().stream().filter(n -> n.fragmentId().equals(element)).findFirst().orElse(null);
        double rawParam = node == null ? 8 : spell.resolvedDefinitions().get(node.nodeId()).levels().get(node.level()).power();
        double base = switch (element) {
            case "GOLDEN_STAR", "STELLAR_CORE", "ECLIPSE" -> 14.0 * rawParam;
            case "ABSOLUTE_ZERO", "CARAMELIZE" -> 12.0 + rawParam * 0.45;
            default -> rawParam;
        };
        double damage = damageLimit(base * multiplier);
        CircuitNode execution = node(spell, "EXECUTION");
        if (execution != null && target.getMaxHealth() > 0) {
            double missingHealth = 1.0 - clamp(target.getHealth() / target.getMaxHealth(), 0, 1);
            damage *= 1.0 + missingHealth * execution.level() * 0.20;
        }
        CircuitNode resonanceNode = node(spell, "RESONANCE");
        if (resonanceNode != null) {
            long now = System.currentTimeMillis();
            ResonanceState previous = resonance.get(target.getUniqueId());
            int stacks = previous == null || now - previous.atMillis() > 8_000 || previous.element().equals(element)
                    ? 0 : Math.min(5, previous.stacks() + 1);
            if (stacks > 0) damage *= 1.0 + stacks * resonanceNode.level() * 0.06;
            resonance.put(target.getUniqueId(), new ResonanceState(element, stacks, now));
        }
        CircuitNode echoNode = node(spell, "ECHO_MARK");
        if (echoNode != null) {
            EchoMarkState mark = echoMarks.remove(target.getUniqueId());
            if (mark != null && mark.owner().equals(caster.getUniqueId()) && System.currentTimeMillis() <= mark.expiresAt()) {
                damage += mark.damage() * (0.5 + echoNode.level() * 0.1);
            } else {
                echoMarks.put(target.getUniqueId(), new EchoMarkState(caster.getUniqueId(), damage,
                        System.currentTimeMillis() + 10_000));
            }
        }
        CircuitNode trueDamage = node(spell, "TRUE_DAMAGE");
        if (trueDamage != null) {
            LevelParameters parameters = spell.resolvedDefinitions().get(trueDamage.nodeId()).levels().get(trueDamage.level());
            damage = damageLimit(Math.max(damage, parameters.power() * multiplier));
        }

        if (expansion.element(caster,target,element,damage,spell,node,reactionBonus)) return;
        // Boss-safe THERMAL_STOP modifier
        CircuitNode thermalStop = node(spell, "THERMAL_STOP");
        if (thermalStop != null) {
            boolean boss = target.getMaxHealth() >= 400.0;
            int slowAmp = boss ? 0 : Math.min(2, thermalStop.level() / 2);
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, boss ? 40 : 70, slowAmp));
            target.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, boss ? 40 : 70, slowAmp));
        }
        if (node(spell, "CLEANSE") != null) cleanse(target);

        switch (element) {
            case "FIRE" -> {
                double caramel = caramelStacks.getOrDefault(target.getUniqueId(), 0.0);
                CircuitNode tr = node(spell, "THERMAL_REACTION");
                if (caramel >= 10.0) {
                    double bonus = tr != null ? spell.resolvedDefinitions().get(tr.nodeId()).levels().get(tr.level()).power() : 0.25;
                    caramelStacks.remove(target.getUniqueId());
                    damage = Math.min(damageLimit(Double.MAX_VALUE), damage * (1.0 + bonus) + caramel * 0.45);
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
                    damage = Math.min(damageLimit(Double.MAX_VALUE), damage * (1.0 + bonus) + stacked * 0.45);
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
                    damage = Math.min(damageLimit(Double.MAX_VALUE), damage * (1.0 + bonus));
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
            case "HEAL" -> expansion.restoreHealth(target,damage);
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

    private void cleanse(LivingEntity target) {
        for (PotionEffect effect : target.getActivePotionEffects()) {
            String key = effect.getType().getKey().getKey();
            if (Set.of("poison", "wither", "slowness", "mining_fatigue", "weakness", "blindness",
                    "darkness", "nausea", "levitation", "hunger", "unluck").contains(key)) {
                target.removePotionEffect(effect.getType());
            }
        }
    }

    private void orbit(Player caster, CompiledSpell spell, String element, double multiplier, Location origin) {
        CircuitNode orbit = node(spell, "ORBIT");
        if (orbit == null) return;
        double radius = 1.2 + orbit.level() * 0.28;
        int durationTicks = 40 + orbit.level() * 20;
        new BukkitRunnable() {
            int tick;
            @Override public void run() {
                if (!caster.isOnline() || tick >= durationTicks || origin != null && (!origin.getWorld().equals(caster.getWorld())
                        || !origin.isChunkLoaded() || origin.distanceSquared(caster.getLocation()) > 24 * 24 || disabledRegions.blocks(origin))) { cancel(); return; }
                double angle = tick * (0.28 + orbit.level() * 0.035);
                Location center = (origin == null ? caster.getLocation() : origin.clone()).add(Math.cos(angle) * radius, 1.0 + Math.sin(angle * 1.7) * 0.35,
                        Math.sin(angle) * radius);
                Particle particle = switch (element) {
                    case "FIRE", "SOUL_FLAME", "CARAMELIZE" -> Particle.FLAME;
                    case "ICE", "ABSOLUTE_ZERO" -> Particle.SNOWFLAKE;
                    case "LIGHTNING", "GOLDEN_STAR", "LIGHT" -> Particle.ELECTRIC_SPARK;
                    default -> Particle.END_ROD;
                };
                caster.getWorld().spawnParticle(particle, center, 2, 0.05, 0.05, 0.05, 0.01);
                if (tick % 10 == 0) {
                    for (org.bukkit.entity.Entity entity : center.getWorld().getNearbyEntities(center, 1.5, 1.5, 1.5)) {
                        if (entity instanceof LivingEntity living && living != caster
                                && (origin == null || living instanceof Mob && !disabledRegions.blocks(living.getLocation()))
                                && living.getLocation().distanceSquared(center) <= 1.45 * 1.45) {
                            applyElement(caster, living, element, multiplier * (0.35 + orbit.level() * 0.05), spell, List.of(living),1);
                        }
                    }
                }
                tick += 2;
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    private void warp(Player player, CircuitNode node) {
        double distance = clamp(number(node, "distance", 3.0 + node.level() * 1.2), 1, 12);
        Location origin = player.getLocation();
        Vector direction = player.getEyeLocation().getDirection().normalize();
        RayTraceResult wall = player.getWorld().rayTraceBlocks(player.getEyeLocation(), direction, distance);
        if (wall != null) distance = Math.max(1, Math.min(distance, wall.getHitPosition().distance(player.getEyeLocation().toVector()) - 1.2));
        Location destination = origin.clone().add(direction.multiply(distance));
        destination.setYaw(origin.getYaw());
        destination.setPitch(origin.getPitch());
        if (!destination.getBlock().isPassable() || !destination.clone().add(0, 1, 0).getBlock().isPassable()) {
            player.sendActionBar(Component.text("位相転移先が塞がれています", NamedTextColor.RED));
            return;
        }
        player.teleport(destination);
    }

    void absorbDamage(Player player, double finalDamage) {
        Integer cached = damageAbsorptionLevels.get(player.getUniqueId());
        if (cached == null) {
            cached=0;
            for(var activeCircuit:database.activeCircuits(player.getUniqueId())){
                var result=compiler.compile(activeCircuit,player.isOp());var fragment=result.valid()?node(result.spell(),"DAMAGE_ABSORPTION"):null;
                if(fragment!=null)cached=Math.max(cached,fragment.level());
            }
            damageAbsorptionLevels.put(player.getUniqueId(),cached);
        }
        int level = cached;
        if (level <= 0 || finalDamage <= 0) return;
        mana.restore(player, finalDamage * (0.04 + level * 0.025));
    }

    private static boolean bool(CircuitNode node, String key, boolean fallback) {
        return Boolean.parseBoolean(node.parameters().getOrDefault(key, Boolean.toString(fallback)));
    }

    double damageLimit(double value) {return limitDamage(value,plugin.getConfig().getDouble("runtime.maximum-damage",1000000));}
    static double limitDamage(double value,double limit){return !Double.isFinite(value)||!Double.isFinite(limit)||value<0||limit<=0?0:Math.min(limit,value);}
    void expansionDamage(Player caster,LivingEntity target,double damage,CompiledSpell spell){dealDamage(caster,target,damage,spell);}
    void signal(Player player,String trigger){expansion.emit(player,trigger);}
    void expansionImmediate(Player caster,LivingEntity target,double damage,CompiledSpell spell){dealDamage(caster,target,damage,spell,true);}
    private void dealDamage(Player caster, LivingEntity target, double damage, CompiledSpell spell) {dealDamage(caster,target,damage,spell,false);}
    private void dealDamage(Player caster, LivingEntity target, double damage, CompiledSpell spell,boolean deferred) {
        if(target.getScoreboardTags().contains("msf_owner:"+caster.getUniqueId()))return;
        damage=damageLimit(damage); if(damage<=0||disabledRegions.blocks(target.getLocation()))return;
        if(!deferred&&node(spell,"CAUSAL_DELAY")!=null){expansion.defer(caster,target,damage*.5,spell);damage*=.5;}
        if (target instanceof Player player && isDamageImmune(player.getGameMode())) return;
        if(target instanceof Player defender){damage=incomingEquipment.reduce(caster,defender,damage,spell);if(damage<=0)return;}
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
        damage=damageLimit(damage*expansion.resistanceFactor(caster,target));
        double adjustedDamage = expansion.corrosion(caster,target)>0?compensateForArmorPenetration(target,damage,expansion.corrosion(caster,target)):damage;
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

    @Override public int cancel(UUID playerId) { expansion.clear(playerId,false); Set<UUID> removed = active.remove(playerId);if(removed!=null)for(UUID cast:removed){activeOrigins.remove(cast);castTriggers.remove(cast);castTasks.remove(cast);}Set<BukkitTask> tasks=scheduled.remove(playerId);if(tasks!=null)tasks.forEach(BukkitTask::cancel);damageAbsorptionLevels.remove(playerId);edgeSignals.keySet().removeIf(key -> key.startsWith(playerId + ":"));latchedSignals.keySet().removeIf(key -> key.startsWith(playerId + ":"));return removed == null ? 0 : removed.size(); }
    void shutdown(){cancelAll();expansion.close();}
    @Override public int cancelAll() { expansion.clearAll(); int total = active.values().stream().mapToInt(Set::size).sum(); active.clear();activeOrigins.clear();castTriggers.clear();castTasks.clear();scheduled.values().forEach(tasks->tasks.forEach(BukkitTask::cancel));scheduled.clear();return total; }
    @Override public Collection<UUID> getActiveCasts(UUID playerId) { return Set.copyOf(active.getOrDefault(playerId, Set.of())); }
    private static CastResult reject(String code, String message) { return new CastResult(false, code, message, null); }

    private void finish(UUID playerId,UUID castId){finish(playerId,castId,true);}
    private void finish(UUID playerId, UUID castId,boolean success) {activeOrigins.remove(castId);var completedTasks=castTasks.remove(castId);if(completedTasks!=null){completedTasks.forEach(BukkitTask::cancel);var ownerTasks=scheduled.get(playerId);if(ownerTasks!=null)ownerTasks.removeAll(completedTasks);} String trigger=castTriggers.remove(castId);Player completed=Bukkit.getPlayer(playerId);if(completed!=null&&trigger!=null&&!trigger.startsWith("ON_CAST_"))expansion.emit(completed,success?"ON_CAST_COMPLETE":"ON_CAST_INTERRUPT");Set<UUID> casts=active.get(playerId);if(casts!=null)casts.remove(castId);Set<BukkitTask> tasks=scheduled.get(playerId);if(tasks!=null)tasks.removeIf(BukkitTask::isCancelled); }
    private static CircuitNode node(CompiledSpell spell,String id){return spell.executionOrder().stream().filter(n->n.fragmentId().equals(id)).findFirst().orElse(null);}
    private static double number(CircuitNode node,String key,double fallback){try{return Double.parseDouble(node.parameters().getOrDefault(key,Double.toString(fallback)));}catch(Exception ignored){return fallback;}}
    private static double clamp(double value,double min,double max){return Math.max(min,Math.min(max,value));}
    private record RuntimePlan(int iterations,long delayTicks,long intervalTicks,double powerMultiplier,int speedMultiplier,Location origin,EquipmentCastContext equipment){
        RuntimePlan(int iterations,long delayTicks,long intervalTicks,double powerMultiplier,int speedMultiplier,Location origin){this(iterations,delayTicks,intervalTicks,powerMultiplier,speedMultiplier,origin,null);}
    }
    private record ResonanceState(String element, int stacks, long atMillis) { }
    private record EchoMarkState(UUID owner, double damage, long expiresAt) { }

    private static final class FragmentCatalogIds {
        static final Set<String> ELEMENTS = java.util.stream.Stream.concat(FragmentCatalog.ELEMENTS.stream(),ExpansionCatalog.ids(Category.ELEMENT).stream()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        static final Set<String> SHAPES = java.util.stream.Stream.concat(FragmentCatalog.SHAPES.stream(),ExpansionCatalog.ids(Category.SHAPE).stream()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        static final Set<String> TARGETS = java.util.stream.Stream.concat(FragmentCatalog.TARGETS.stream(),ExpansionCatalog.ids(Category.TARGET).stream()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
