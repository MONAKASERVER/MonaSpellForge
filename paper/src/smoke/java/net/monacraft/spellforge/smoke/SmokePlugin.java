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
    if(Boolean.getBoolean("monaspellforge.workshopSmoke")){getServer().getScheduler().runTaskLater(this,()->WorkshopSmoke.run(this),20);return;}
    getServer().getPluginManager().registerEvents(this, this);
    if(Boolean.getBoolean("monaspellforge.descriptionSmoke")){
      Bukkit.getScheduler().runTaskLater(this,()->{
        try{
          FragmentService service=Objects.requireNonNull(Bukkit.getServicesManager().load(FragmentService.class));
          var owner=Bukkit.getOfflinePlayer(UUID.fromString("0d12e87c-13b9-4b27-bbb1-f787dad1bf3a"));
          var plain=net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();int checked=0;
          for(var def:FragmentCatalog.defaults().all()){
            var item=service.createItems(owner,def.id(),1,1,"description-smoke").getFirst();
            var before=service.validateItem(item,owner);check(before.valid(),def.id()+" issued signature valid");
            if(def.id().equals("CUSTOM_FRAGMENT"))continue;
            var meta=item.getItemMeta();meta.lore(List.of(net.kyori.adventure.text.Component.text("詳細は拡張魔術ガイド")));item.setItemMeta(meta);service.refreshAppearance(item);
            String lore=String.join("",item.getItemMeta().lore().stream().map(plain::serialize).toList());
            check(lore.contains(FragmentPresentation.get(def.id()).description()),def.id()+" full effect is preserved in wrapped lore");
            check(!lore.contains("詳細は拡張魔術ガイド"),def.id()+" placeholder removed");
            var after=service.validateItem(item,owner);check(after.valid()&&before.instance().equals(after.instance())&&item.getAmount()==1,def.id()+" appearance refresh preserves signature and identity");checked++;
          }
          check(checked==209,"all standard fragment lore refreshed; custom player descriptions left intact");
          getLogger().info("DESCRIPTION_SMOKE_PASS entries="+checked);Bukkit.shutdown();
        }catch(Exception e){getLogger().severe("DESCRIPTION_SMOKE_FAIL "+e);Bukkit.shutdown();}
      },30);return;
    }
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
    getServer().getScheduler().runTaskLater(this, () -> {if(Boolean.getBoolean("monaspellforge.swordSmoke"))SwordRestoreSmoke.run(this,p);else if(Boolean.getBoolean("monaspellforge.customViewSmoke"))CustomViewSmoke.run(this,p);else if(Boolean.getBoolean("monaspellforge.bedrockControlsSmoke"))BedrockControlsSmoke.run(this,p);else if(Boolean.getBoolean("monaspellforge.retiredEquipmentSmoke"))RetiredEquipmentSmoke.run(this,p);else if(Boolean.getBoolean("monaspellforge.activeSpellsSmoke"))ActiveSpellsSmoke.run(this,p);else if(Boolean.getBoolean("monaspellforge.compressedStatsSmoke"))CompressedStatsSmoke.run(this,p);else run(p);}, 30);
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
      if(Boolean.getBoolean("monaspellforge.magicEquipmentSmoke"))world.getLivingEntities().stream().filter(e->!(e instanceof Player)).forEach(Entity::remove);
      world.setTime(18000);
      Location origin = new Location(world, 0, 100, 0, 0, 0);
      for (int x = -4; x <= 4; x++)
        for (int z = -4; z <= 6; z++) world.getBlockAt(x, 99, z).setType(Material.STONE);
      p.teleport(origin);
      CircuitService circuits =
          Objects.requireNonNull(getServer().getServicesManager().load(CircuitService.class));
      if(Boolean.getBoolean("monaspellforge.magicEquipmentSmoke")){magicEquipmentChecks(p,circuits);return;}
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
      getServer().getScheduler().runTaskLater(this, Bukkit::shutdown, Boolean.getBoolean("monaspellforge.magicEquipmentSmoke")?180:20);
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

  private Object field(Object object,String name)throws Exception{var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
  private Object enumValue(Object service,String name,String value){Class<?> kind=Arrays.stream(service.getClass().getDeclaredClasses()).filter(c->c.getSimpleName().equals(name)).findFirst().orElseThrow();return Arrays.stream(kind.getEnumConstants()).filter(v->v.toString().equals(value)).findFirst().orElseThrow();}
  private void magicEquipmentChecks(Player p,CircuitService circuits)throws Exception{
    Object plugin=Bukkit.getPluginManager().getPlugin("MonaSpellForge"),equipment=field(plugin,"equipment"),rig=field(plugin,"magicEquipment"),mana=field(plugin,"mana"),db=field(plugin,"database");Object sockets=invoke(rig,"sockets"),stones=field(sockets,"stones");
    var instanceKey=new NamespacedKey((org.bukkit.plugin.Plugin)plugin,"spell_equipment_instance");
    p.getInventory().clear();
    for(var definition:net.monacraft.spellforge.equipment.EquipmentDefinitions.all()){
      var item=(org.bukkit.inventory.ItemStack)invoke(equipment,"create",p,enumValue(equipment,"Kind",definition.id()),definition.id().equals("PHILOSOPHERS_STONE")?4:1);p.getInventory().setItemInMainHand(item);var owned=(List<?>)invoke(rig,"owned",p);check(owned.size()==1,"signed "+definition.id()+" resolves to owned physical item");var found=owned.getFirst();check((int)invoke(found,"capacity")==net.monacraft.spellforge.equipment.EquipmentDefinitions.circuits(definition.id(),definition.id().equals("PHILOSOPHERS_STONE")?4:1),definition.id()+" circuit capacity is independent saved circuits");
    }
    p.getInventory().clear();var wand=(org.bukkit.inventory.ItemStack)invoke(equipment,"create",p,enumValue(equipment,"Kind","WAND"),1);var ring=(org.bukkit.inventory.ItemStack)invoke(equipment,"create",p,enumValue(equipment,"Kind","RING"),1);p.getInventory().setItem(0,wand);p.getInventory().setItem(1,ring);
    String wandId=wand.getItemMeta().getPersistentDataContainer().get(instanceKey,org.bukkit.persistence.PersistentDataType.STRING),ringId=ring.getItemMeta().getPersistentDataContainer().get(instanceKey,org.bukkit.persistence.PersistentDataType.STRING);
    Object request=invoke(rig,"request",p,"equip",ringId,"","","RING_I");invoke(rig,"action",p,request);check(invoke(rig,"linked",p,net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot.RING_I)!=null,"ring links without moving the physical inventory item");
    boolean stale=false;try{invoke(rig,"action",p,request);}catch(java.lang.reflect.InvocationTargetException expected){stale=true;}check(stale,"stale GUI revision rejected");
    invoke(rig,"action",p,invoke(rig,"request",p,"save_set","","","integration",""));invoke(rig,"action",p,invoke(rig,"request",p,"unequip","","","","RING_I"));invoke(rig,"action",p,invoke(rig,"request",p,"load_set","","","integration",""));check(invoke(rig,"linked",p,net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot.RING_I)!=null,"saved loadout restores only valid references");
    p.getInventory().setItem(2,wand.clone());check(((List<?>)invoke(rig,"owned",p)).size()==1,"duplicated equipment instance is excluded from activation");p.getInventory().setItem(2,null);
    var issued=(List<org.bukkit.inventory.ItemStack>)invoke(stones,"createItems",p,1,enumValue(stones,"StoneKind","MANA"),"integration");p.getInventory().setItem(5,issued.getFirst());var stone=((List<?>)invoke(stones,"ownedStones",p)).getFirst();UUID stoneId=(UUID)invoke(stone,"instance");int initialUses=(int)invoke(stone,"uses");
    invoke(rig,"action",p,invoke(rig,"request",p,"socket",wandId,"0",stoneId.toString(),""));boolean duplicate=false;try{invoke(rig,"action",p,invoke(rig,"request",p,"socket",ringId,"0",stoneId.toString(),""));}catch(java.lang.reflect.InvocationTargetException expected){duplicate=true;}check(duplicate,"same stone cannot be socketed into two equipment items");
    Object gear=invoke(rig,"find",p,wandId),profile=invoke(rig,"settings",p,wandId);double available=(double)invoke(mana,"current",p);check(Boolean.TRUE.equals(invoke(mana,"consume",p,available)),"test drains native MP before external-source checks");
    Object plan=invoke(sockets,"plan",p,gear,profile,false,false);check(Boolean.TRUE.equals(invoke(plan,"debit",30.0)),"mana stone funds actual cast cost");check(((List<?>)invoke(stones,"ownedStones",p)).isEmpty(),"reserved stone cannot be reentered through normal item use");invoke(plan,"close");check((int)invoke(((List<?>)invoke(stones,"ownedStones",p)).getFirst(),"uses")==initialUses,"cancelled cast consumes no stone charges");
    plan=invoke(sockets,"plan",p,gear,profile,false,false);invoke(plan,"debit",30.0);invoke(plan,"commit");check((int)invoke(((List<?>)invoke(stones,"ownedStones",p)).getFirst(),"uses")==initialUses-1,"accepted cast consumes exactly one mana charge");check(Math.abs((double)invoke(sockets,"energy",p,wandId)-70)<.0001,"unused charge energy is retained exactly once");
    plan=invoke(sockets,"plan",p,gear,profile,false,false);invoke(plan,"debit",60.0);invoke(plan,"commit");check(Math.abs((double)invoke(sockets,"energy",p,wandId)-10)<.0001,"subsequent cast spends stored remainder without minting MP");
    plan=invoke(sockets,"plan",p,gear,profile,false,false);check(Boolean.FALSE.equals(invoke(plan,"debit",2000.0)),"insufficient resources reject without partial charge consumption");invoke(plan,"close");
    Circuit circuit=circuits.save(named(spell(p,"FIRE","BEAM"),"装備発動検証"),0).circuit();check("装備を更新しました".equals(invoke(equipment,"manageOwned",p,wandId,"bind",circuit.circuitId().toString())),"saved circuit binds to wand");invoke(mana,"restore",p,10000.0);
    Object swordService=field(equipment,"swords");var sword=new org.bukkit.inventory.ItemStack(Material.DIAMOND_SWORD);invoke(swordService,"bind",sword,p,circuit);p.getInventory().setItem(8,sword);var swordEntries=((List<?>)invoke(rig,"owned",p)).stream().filter(g->{try{return invoke(g,"kind").equals("SWORD");}catch(Exception error){throw new RuntimeException(error);}}).toList();check(swordEntries.size()==1,"legacy signed sword appears in shared equipment manager");String swordId=(String)invoke(swordEntries.getFirst(),"instance");invoke(equipment,"manageOwned",p,swordId,"remove",circuit.circuitId().toString());check(((List<?>)invoke(rig,"owned",p)).stream().anyMatch(g->{try{return invoke(g,"kind").equals("SWORD")&&((List<?>)invoke(g,"slots")).isEmpty();}catch(Exception error){throw new RuntimeException(error);}}),"removing a sword spell preserves signed empty sword and its sockets");invoke(equipment,"manageOwned",p,swordId,"bind",circuit.circuitId().toString());
    var philosopher=(org.bukkit.inventory.ItemStack)invoke(equipment,"create",p,enumValue(equipment,"Kind","PHILOSOPHERS_STONE"),4);var grimoire=(org.bukkit.inventory.ItemStack)invoke(equipment,"create",p,enumValue(equipment,"Kind","GRIMOIRE"),1);p.getInventory().setItem(6,philosopher);p.getInventory().setItem(7,grimoire);String philosopherId=philosopher.getItemMeta().getPersistentDataContainer().get(instanceKey,org.bukkit.persistence.PersistentDataType.STRING),grimoireId=grimoire.getItemMeta().getPersistentDataContainer().get(instanceKey,org.bukkit.persistence.PersistentDataType.STRING);
    invoke(equipment,"manageOwned",p,philosopherId,"bind",circuit.circuitId().toString());check("装備を更新しました".equals(invoke(equipment,"manageOwned",p,philosopherId,"element","")),"philosopher attribute conversion validates before saving");check(circuits.getCircuit(circuit.circuitId()).orElseThrow().nodes().stream().anyMatch(n->n.fragmentId().equals("FIRE")),"attribute conversion leaves original saved circuit unchanged");invoke(equipment,"transferCircuit",p,philosopherId,grimoireId);check(((List<?>)invoke(invoke(rig,"find",p,philosopherId),"slots")).isEmpty()&&((List<?>)invoke(invoke(rig,"find",p,grimoireId),"slots")).size()==1,"philosopher transfer moves one circuit reference without duplication");
    var reactiveItems=(List<org.bukkit.inventory.ItemStack>)invoke(stones,"createItems",p,1,enumValue(stones,"StoneKind","REACTIVE"),"integration");p.getInventory().setItem(10,reactiveItems.getFirst());var reactiveStone=((List<?>)invoke(stones,"ownedStones",p)).stream().filter(v->{try{return invoke(v,"kind").toString().equals("REACTIVE");}catch(Exception error){throw new RuntimeException(error);}}).findFirst().orElseThrow();UUID reactiveId=(UUID)invoke(reactiveStone,"instance");Circuit healing=circuits.save(named(spell(p,"HEAL","BEAM"),"反応石回復検証"),0).circuit();check(Boolean.TRUE.equals(invoke(db,"bindNeutralStone",reactiveId,p.getUniqueId(),healing)),"reactive stone stores validated circuit snapshot");var record=((Optional<?>)invoke(db,"neutralStone",reactiveId)).orElseThrow();invoke(stones,"applyAppearance",p.getInventory().getItem(10),record);invoke(rig,"action",p,invoke(rig,"request",p,"socket",ringId,"0",reactiveId.toString(),""));
    Zombie target=p.getWorld().spawn(p.getLocation().add(0,0,3),Zombie.class);target.setAI(false);target.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1024);target.setHealth(1024);p.teleport(p.getLocation().setDirection(target.getEyeLocation().toVector().subtract(p.getEyeLocation().toVector())));
    invoke(rig,"action",p,invoke(rig,"request",p,"configure",swordId,"trigger.0","ON_HIT",""));p.getInventory().setHeldItemSlot(8);p.attack(target);check(((List<?>)invoke(rig,"history",p)).stream().anyMatch(h->{try{return invoke(h,"equipment").equals("SWORD")&&invoke(h,"result").equals("OK");}catch(Exception error){throw new RuntimeException(error);}}),"legacy sword supports configured on-hit casting through shared runtime");p.getInventory().setHeldItemSlot(0);
    Bukkit.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p,org.bukkit.event.block.Action.RIGHT_CLICK_AIR,p.getInventory().getItemInMainHand(),null,org.bukkit.block.BlockFace.SELF,org.bukkit.inventory.EquipmentSlot.HAND));
    check(((List<?>)invoke(rig,"history",p)).stream().anyMatch(h->{try{return invoke(h,"result").equals("OK");}catch(Exception e){throw new RuntimeException(e);}}),"real wand interaction reaches common spell runtime");
    invoke(equipment,"manageOwned",p,ringId,"bind",circuit.circuitId().toString());p.setHealth(20);p.setNoDamageTicks(0);p.setInvulnerable(false);p.damage(1,target);if(((List<?>)invoke(rig,"history",p)).stream().noneMatch(h->{try{return invoke(h,"equipment").equals("RING");}catch(Exception e){throw new RuntimeException(e);}})){getLogger().info("Native spawn protection suppressed damage; exercising uncancelled Paper damage event");Bukkit.getPluginManager().callEvent(new EntityDamageEvent(p,EntityDamageEvent.DamageCause.CUSTOM,1));}check(((List<?>)invoke(rig,"history",p)).stream().anyMatch(h->{try{return invoke(h,"equipment").equals("RING");}catch(Exception e){throw new RuntimeException(e);}}),"linked ring responds to uncancelled damage event");check(((List<?>)invoke(rig,"history",p)).stream().anyMatch(h->{try{return invoke(h,"trigger").equals("REACTIVE_STONE")&&invoke(h,"result").equals("OK");}catch(Exception error){throw new RuntimeException(error);}}),"reactive socket casts its own circuit only after accepted automatic activation");
    int beforeCancelled=((List<?>)invoke(rig,"history",p)).size();var cancelled=new EntityDamageEvent(p,EntityDamageEvent.DamageCause.CUSTOM,1);cancelled.setCancelled(true);Bukkit.getPluginManager().callEvent(cancelled);check(((List<?>)invoke(rig,"history",p)).size()==beforeCancelled,"cancelled damage does not consume an automatic spell");
    var orb=(org.bukkit.inventory.ItemStack)invoke(equipment,"create",p,enumValue(equipment,"Kind","ORB"),1);p.getInventory().setItem(2,orb);String orbId=orb.getItemMeta().getPersistentDataContainer().get(instanceKey,org.bukkit.persistence.PersistentDataType.STRING);invoke(equipment,"manageOwned",p,orbId,"bind",circuit.circuitId().toString());Object runtime=field(plugin,"equipmentRuntime");invoke(runtime,"place",p,invoke(rig,"find",p,orbId),p.getLocation().add(2,0,1));check(((Map<?,?>)field(runtime,"placed")).containsKey(orbId),"orb creates an owner-bound nonpersistent placement");
    var staff=(org.bukkit.inventory.ItemStack)invoke(equipment,"create",p,enumValue(equipment,"Kind","STAFF"),1);p.getInventory().setItem(3,staff);String staffId=staff.getItemMeta().getPersistentDataContainer().get(instanceKey,org.bukkit.persistence.PersistentDataType.STRING);invoke(equipment,"manageOwned",p,staffId,"bind",circuit.circuitId().toString());p.getInventory().setHeldItemSlot(3);
    Bukkit.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p,org.bukkit.event.block.Action.RIGHT_CLICK_AIR,p.getInventory().getItemInMainHand(),null,org.bukkit.block.BlockFace.SELF,org.bukkit.inventory.EquipmentSlot.HAND));check(((Map<?,?>)field(runtime,"charges")).containsKey(p.getUniqueId()),"staff starts charge on right-use rather than firing immediately");Bukkit.getPluginManager().callEvent(new org.bukkit.event.player.PlayerItemHeldEvent(p,3,3));check(((Map<?,?>)field(runtime,"charges")).containsKey(p.getUniqueId()),"duplicate held-slot acknowledgement does not cancel staff charge");var cancelledSlot=new org.bukkit.event.player.PlayerItemHeldEvent(p,3,2);cancelledSlot.setCancelled(true);Bukkit.getPluginManager().callEvent(cancelledSlot);check(((Map<?,?>)field(runtime,"charges")).containsKey(p.getUniqueId()),"cancelled slot change does not interrupt staff charge");
    getServer().getScheduler().runTaskLater(this,()->{try{Bukkit.getPluginManager().callEvent(new io.papermc.paper.event.player.PlayerStopUsingItemEvent(p,p.getInventory().getItemInMainHand(),60));check(((List<?>)invoke(rig,"history",p)).stream().anyMatch(h->{try{return invoke(h,"equipment").equals("STAFF")&&invoke(h,"result").equals("OK");}catch(Exception e){throw new RuntimeException(e);}}),"staff release executes charged spell through shared runtime");invoke(rig,"open",p);}catch(Exception error){getLogger().severe("Staff integration failed: "+error);try{getLogger().severe("charge keys "+((Map<?,?>)field(runtime,"charges")).keySet()+" / held "+p.getInventory().getItemInMainHand());getLogger().severe("history "+invoke(rig,"history",p));}catch(Exception ignored){}report(false,error.toString());Bukkit.shutdown();}},65);
    getServer().getScheduler().runTaskLater(this,()->{try{check(target.getHealth()<1024,"equipment beam deals real world damage");target.remove();var snapshot=(com.google.gson.JsonObject)invoke(rig,"snapshot",p,wandId,0,1,"");check(snapshot.getAsJsonArray("circuits").size()==1,"server pagination honors the client's visible row limit");check(snapshot.getAsJsonObject("detail").has("runtimeCost"),"equipment analysis includes compiled load");check(((List<?>)invoke(rig,"history",p)).stream().anyMatch(h->{try{return invoke(h,"equipment").equals("ORB")&&invoke(h,"result").equals("OK");}catch(Exception e){throw new RuntimeException(e);}}),"orb periodically casts from its placed origin");Bukkit.getPluginManager().callEvent(new org.bukkit.event.player.PlayerChangedWorldEvent(p,p.getWorld()));check(((Map<?,?>)field(runtime,"placed")).isEmpty(),"world change removes temporary owner placements");report(true,null);Bukkit.shutdown();}catch(Exception error){error.printStackTrace();report(false,error.toString());Bukkit.shutdown();}},120);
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
