package net.monacraft.spellforge.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.api.FragmentService;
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
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Signed, owner-bound multi-circuit spell equipment. */
final class SpellEquipmentService implements Listener {
    enum Kind {
        WAND("Wand", Material.BLAZE_ROD, 2), STAFF("Staff", Material.SPYGLASS, 3),
        GRIMOIRE("Grimoire", Material.BOOK, 5), RING("Ring", Material.GOLD_NUGGET, 1),
        ORB("Orb", Material.HEART_OF_THE_SEA, 2), GAUNTLET("Gauntlet", Material.IRON_NUGGET, 2),
        AMULET("Amulet", Material.NAUTILUS_SHELL, 1), SCEPTER("Scepter", Material.BLAZE_ROD, 3),
        TALISMAN("Talisman", Material.PAPER, 1), BRACELET("Bracelet", Material.IRON_NUGGET, 1),
        SHIELD("Shield", Material.SHIELD, 2), BOOTS("Boots", Material.DIAMOND_BOOTS, 1),
        HELMET("Helmet", Material.DIAMOND_HELMET, 1), CHESTPLATE("Chestplate", Material.DIAMOND_CHESTPLATE, 2),
        BOW("Bow", Material.BOW, 2), DAGGER("Dagger", Material.IRON_SWORD, 2), SCYTHE("Scythe", Material.NETHERITE_HOE, 3),
        TOTEM("Totem", Material.TOTEM_OF_UNDYING, 3), PHILOSOPHERS_STONE("賢者の石", Material.NETHER_STAR, 5),
        LEGGINGS("魔導脚甲",Material.DIAMOND_LEGGINGS,1), SPEAR("魔導槍",Material.TRIDENT,2),
        SPELLCASTER("魔導銃",Material.CROSSBOW,2), MIRROR("魔導鏡",Material.SHIELD,2),
        COMPASS("魔導羅針盤",Material.COMPASS,1), CHRONOMETER("魔導時計",Material.CLOCK,2),
        CAGE("魔導籠",Material.CHEST,2), RITUAL_TABLET("魔導盤",Material.WRITABLE_BOOK,4), CRYSTAL("魔導結晶",Material.AMETHYST_SHARD,1);
        final String display; final Material material; final int maxSlots;
        Kind(String display, Material material, int maxSlots) { this.display = display; this.material = material; this.maxSlots = maxSlots; }
        static Kind parse(String value) { return valueOf(value.toUpperCase(Locale.ROOT)); }
        static Kind random(java.util.random.RandomGenerator random) {
            Kind[] kinds=values(); return kinds[random.nextInt(kinds.length)];
        }
    }

    private static final int SCHEMA = 1;
    private static final int PICKER_SLOTS = 45;
    private static final List<String> ELEMENTS = List.of("FIRE", "ICE", "WIND", "EARTH", "LIGHTNING", "WATER", "LIGHT", "DARK", "POISON", "GRAVITY", "HEAL", "ARCANE");
    private SwordSpellService swords;
    void swords(SwordSpellService value){swords=value;swords.managed();}
    boolean isBoundSword(ItemStack item){return swords!=null&&swords.isBoundSword(item);}
    private SpellDatabase database;
    void database(SpellDatabase value){database=value;}
    private final CircuitService circuits;
    private final DefaultSpellService spells;
    private final IntegrityService integrity;
    private final FragmentService fragments;
    private final ManaService mana;
    private EquipmentRuntime runtime;
    void runtime(EquipmentRuntime value){runtime=value;}
    private final Plugin plugin;
    private final EquipmentSelections selectedSlots = new EquipmentSelections();
    private final SelectedSpellNames selectedNames;
    private final Map<UUID, Long> staffCharging = new ConcurrentHashMap<>();
    private final Map<String, Long> passiveCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, BowCast> bowCasts = new ConcurrentHashMap<>();
    private final Map<UUID, Location> braceletAnchors = new ConcurrentHashMap<>();
    private final Map<UUID, Long> braceletCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, TalismanMark> talismans = new ConcurrentHashMap<>();
    private final Map<UUID, Long> talismanCooldowns = new ConcurrentHashMap<>();
    private final Map<String, PlacedFocus> placed = new java.util.LinkedHashMap<>();
    private final org.bukkit.scheduler.BukkitTask effectTask;
    private int effectTick;
    private final Map<UUID, Component> observations = new java.util.HashMap<>();
    private final NamespacedKey kindKey, ownerKey, instanceKey, slotsKey, stageKey, castsKey, storedManaKey, elementKey, signatureKey;

    SpellEquipmentService(Plugin plugin, CircuitService circuits, DefaultSpellService spells, IntegrityService integrity,
                          FragmentService fragments, ManaService mana) {
        this.selectedNames = new SelectedSpellNames(circuits::getCircuit, System::nanoTime);
        this.plugin = plugin; this.circuits = circuits; this.spells = spells; this.integrity = integrity; this.fragments = fragments; this.mana = mana;
        kindKey = new NamespacedKey(plugin, "spell_equipment_kind"); ownerKey = new NamespacedKey(plugin, "spell_equipment_owner");
        instanceKey = new NamespacedKey(plugin, "spell_equipment_instance"); slotsKey = new NamespacedKey(plugin, "spell_equipment_slots");
        stageKey = new NamespacedKey(plugin, "philosopher_stage"); castsKey = new NamespacedKey(plugin, "philosopher_casts");
        storedManaKey = new NamespacedKey(plugin, "philosopher_mana"); elementKey = new NamespacedKey(plugin, "philosopher_element");
        signatureKey = new NamespacedKey(plugin, "spell_equipment_integrity");
        loadBraceletAnchors();
        effectTask = null; // Retired equipment never schedules passive/placed effects.
    }

    void close() {
        if(effectTask!=null)effectTask.cancel(); selectedNames.clear(); placed.clear(); staffCharging.clear(); selectedSlots.clear(); observations.clear();
        passiveCooldowns.clear(); bowCasts.clear(); talismans.clear(); talismanCooldowns.clear();
    }

    private void placeFocus(Player player, Data data, Location location) {
        String key = player.getUniqueId() + ":" + data.kind;
        if (!placed.containsKey(key) && placed.size() >= 128) {
            player.sendMessage(Component.text("設置術式の上限です", NamedTextColor.YELLOW)); return;
        }
        if (data.slots.isEmpty()) { player.sendMessage(Component.text("先に術式を登録してください", NamedTextColor.YELLOW)); return; }
        if (location.distanceSquared(player.getLocation()) > 36 || !location.isChunkLoaded()) return;
        int slot = selectedSlots.index(player.getUniqueId(), data.instance, data.slots);
        placed.put(key, new PlacedFocus(player.getUniqueId(), data.instance, data.kind,
                location.clone(), data.slots.get(slot), System.currentTimeMillis() + 120_000L));
        player.sendMessage(Component.text(data.kind.display + "を設置しました（2分間・2秒周期、左クリックで解除）", NamedTextColor.AQUA));
    }

    private void tickEquipment() {
        if(runtime!=null)return;
        effectTick++;
        long now = System.currentTimeMillis();
        var iterator = placed.values().iterator();
        while (iterator.hasNext()) {
            PlacedFocus focus = iterator.next(); Player owner = Bukkit.getPlayer(focus.owner);
            if (now >= focus.expiresAt || owner == null || !owner.isOnline() || owner.isDead()
                    || !focus.location.getWorld().equals(owner.getWorld()) || !focus.location.isChunkLoaded()
                    || focus.location.distanceSquared(owner.getLocation()) > 24 * 24 || !ownsFocus(owner, focus)) {
                iterator.remove(); continue;
            }
            focus.location.getWorld().spawnParticle(focus.kind == Kind.ORB ? org.bukkit.Particle.END_ROD : org.bukkit.Particle.ENCHANT,
                    focus.location, 6, 0.3, 0.4, 0.3, 0.01);
            if (effectTick % 2 != 0) continue;
            Circuit circuit = resolveEntry(owner, focus.entry);
            if (circuit == null) { iterator.remove(); continue; }
            var result = spells.castPlaced(owner, circuit, focus.location);
            if (!result.accepted() && result.code().equals("REGION_DISABLED")) iterator.remove();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead()) continue;
            Data helmet = read(player.getInventory().getHelmet(), player);
            if (helmet != null && helmet.kind == Kind.HELMET && effectTick % 2 == 0) helmetHud(player);
            else if (helmet == null || helmet.kind != Kind.HELMET) observations.remove(player.getUniqueId());
        }
        if (effectTick % 30 == 0) {
            passiveCooldowns.entrySet().removeIf(entry -> entry.getValue() < now);
            talismans.values().removeIf(mark -> mark.expiresAt < now);
            talismanCooldowns.entrySet().removeIf(entry -> entry.getValue() < now);
            bowCasts.entrySet().removeIf(entry -> Bukkit.getEntity(entry.getKey()) == null);
        }
    }

    private boolean ownsFocus(Player player, PlacedFocus focus) {
        for (ItemStack item : player.getInventory().getContents()) {
            Data data = read(item, player);
            if (data != null && data.instance.equals(focus.instance) && data.slots.contains(focus.entry)) return true;
        }
        return false;
    }

    private Circuit resolveEntry(Player player, String entry) {
        try { String[] parts = entry.split("@", 2);
            return circuits.getCircuit(UUID.fromString(parts[0])).filter(c -> c.ownerId().equals(player.getUniqueId())
                    && c.revision() == Long.parseLong(parts[1])).orElse(null);
        } catch (RuntimeException ignored) { return null; }
    }

    private void helmetHud(Player player) {
        var target = player.getNearbyEntities(16, 8, 16).stream().filter(org.bukkit.entity.Mob.class::isInstance)
                .map(org.bukkit.entity.LivingEntity.class::cast)
                .min(java.util.Comparator.comparingDouble(entity -> entity.getLocation().distanceSquared(player.getLocation()))).orElse(null);
        if (target == null) { observations.remove(player.getUniqueId()); return; }
        var max = target.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        Component observation = Component.text("観測: " + target.getName() + "  HP " + String.format(Locale.ROOT, "%.1f/%.1f  %.1fm",
                target.getHealth(), max == null ? target.getHealth() : max.getValue(), target.getLocation().distance(player.getLocation())), NamedTextColor.AQUA);
        observations.put(player.getUniqueId(), observation);
        if (!plugin.getConfig().getBoolean("hud.enabled", true)) player.sendActionBar(observation);
    }
    Component selectedSpell(Player player) {
        Data data=read(player.getInventory().getItemInMainHand(),player);
        if(data==null)data=read(player.getInventory().getItemInOffHand(),player);
        if(data==null){var held=player.getInventory().getItemInMainHand();var off=player.getInventory().getItemInOffHand();if(swords!=null)for(var sword:swords.owned(player))if((sword.item.equals(held)||sword.item.equals(off))&&(database==null||database.ownsEquipment(sword.instance,player.getUniqueId())))return Component.text("選択魔術: "+selectedNames.name(player.getUniqueId(),sword.slots.isEmpty()?null:sword.slots.getFirst()),NamedTextColor.AQUA);return null;}
        String entry=data.slots.isEmpty()?null:data.slots.get(selectedSlots.index(player.getUniqueId(),data.instance,data.slots));
        return Component.text("選択魔術: "+selectedNames.name(player.getUniqueId(),entry),NamedTextColor.AQUA);
    }
    ItemStack createRandom(Player owner) {
        return create(owner,Kind.random(java.util.concurrent.ThreadLocalRandom.current()),1);
    }
    void observation(Player player,Component value){if(value==null)observations.remove(player.getUniqueId());else observations.put(player.getUniqueId(),value);}
    Location legacyAnchor(Player player){Location value=braceletAnchors.get(player.getUniqueId());return value==null?null:value.clone();}
    void recordAnchor(Player player,Location location){braceletAnchors.put(player.getUniqueId(),location.clone());saveBraceletAnchors();}
    Circuit attributeCircuit(Player player,String instance,Circuit circuit){var item=ownedEquipment(player,instance);if(item==null)return circuit;Data data=read(item.item,player);return data!=null&&data.kind==Kind.PHILOSOPHERS_STONE&&data.stage>=3?adapted(circuit,data.element,null):circuit;}
    void recordEquipmentCast(Player player,String instance){var gear=ownedEquipment(player,instance);if(gear==null)return;Data data=read(gear.item,player);if(data==null||data.kind!=Kind.PHILOSOPHERS_STONE)return;int casts=data.casts+1,stage=data.stage;if(casts>=stage*100&&stage<5)stage++;write(gear.item,data.kind,data.owner,data.instance,data.slots,stage,casts,data.storedMana,data.element);}
    int depositMana(Player player,String instance,int requested){var item=ownedEquipment(player,instance);if(item==null)return 0;Data data=read(item.item,player);if(data==null||data.kind!=Kind.PHILOSOPHERS_STONE)return 0;int amount=(int)Math.min(Math.max(0,requested),Math.max(0,Math.min(stoneCapacity(data.stage)-data.storedMana,mana.current(player))));if(amount==0||!mana.consume(player,amount))return 0;write(item.item,data.kind,data.owner,data.instance,data.slots,grownStage(data.stage,data.storedMana+amount),data.casts,data.storedMana+amount,data.element);return amount;}
    Component observation(Player player) { return observations.get(player.getUniqueId()); }
    boolean hasOffhandGlove(Player player){Data data=read(player.getInventory().getItemInOffHand(),player);return player.getInventory().getItemInMainHand().getType().isAir()&&data!=null&&data.kind==Kind.GAUNTLET;}
    boolean isEquipment(ItemStack item) { return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(kindKey, PersistentDataType.STRING); }

    @EventHandler public void quit(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID owner = event.getPlayer().getUniqueId();
        placed.values().removeIf(focus -> focus.owner.equals(owner)); selectedSlots.remove(owner); staffCharging.remove(owner);
        observations.remove(owner); selectedNames.remove(owner);
        passiveCooldowns.keySet().removeIf(key -> key.startsWith(owner.toString()));
    }

    int recoverLegacyMana(Player player,String instance){
        var gear=ownedEquipment(player,instance);if(gear==null)return 0;
        Data data=read(gear.item,player);if(data==null||data.storedMana<=0)return 0;
        int amount=(int)Math.min(data.storedMana,Math.floor(Math.max(0,mana.capacity(player)-mana.current(player))));
        if(amount<=0)return 0;
        write(gear.item,data.kind,data.owner,data.instance,data.slots,data.stage,data.casts,data.storedMana-amount,data.element);
        mana.restore(player,amount);player.updateInventory();return amount;
    }

    record OwnedEquipment(String instance,String kind,String name,int stage,int capacity,List<String> slots,int storedMana,ItemStack item) {}
    List<OwnedEquipment> ownedEquipment(Player player) {
        List<OwnedEquipment> items=new ArrayList<>();java.util.Map<String,Integer> copies=new java.util.HashMap<>();
        for(ItemStack item:player.getInventory().getContents()) {
            Data data=read(item,player);if(data==null||item.getAmount()!=1)continue;
            copies.merge(data.instance,1,Integer::sum);items.add(new OwnedEquipment(data.instance,data.kind.name(),data.kind==Kind.PHILOSOPHERS_STONE?stageName(data.stage):data.kind.display,data.stage,capacity(data.kind,data.stage),List.copyOf(data.slots),data.storedMana,item));
        }
        if(swords!=null)for(var sword:swords.owned(player)){if(database!=null&&!database.ownsEquipment(sword.instance,player.getUniqueId()))continue;copies.merge(sword.instance,1,Integer::sum);items.add(sword);}return items.stream().filter(item->copies.get(item.instance)==1).toList();
    }
    OwnedEquipment ownedEquipment(Player player,String instance) {return ownedEquipment(player).stream().filter(item->item.instance.equals(instance)).findFirst().orElse(null);}
    String manageOwned(Player player,String instance,String action,String circuit) {
        if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED)return net.monacraft.spellforge.model.MagicEquipmentRetirement.MESSAGE;
        OwnedEquipment equipment=ownedEquipment(player,instance);if(equipment==null)return "所持・所有者・個体IDを確認できません";
        return equipment.kind.equals("SWORD")?swords.manage(player,equipment.item,action,circuit):manageItem(player,equipment.item,instance,action,circuit);
    }
    String ownedCircuitName(String entry){return circuitName(entry);}
    List<net.monacraft.spellforge.model.SpellModel.Circuit> ownedCircuits(Player player) {return circuits.getCircuits(player.getUniqueId());}
    boolean validOwnedCircuit(Player player,String entry){try{String[] parts=entry.split("@",2);return circuits.getCircuit(UUID.fromString(parts[0])).filter(c->c.ownerId().equals(player.getUniqueId())&&c.revision()==Long.parseLong(parts[1])).isPresent();}catch(RuntimeException error){return false;}}

    EquipmentRingData radialData(Player player) {
        if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED)return null;
        Data data = read(player.getInventory().getItemInMainHand(), player);
        if (data == null || data.slots.size() < 2) return null;
        List<RingEntry> entries = new ArrayList<>();
        int selectedSlot = selectedSlots.index(player.getUniqueId(), data.instance, data.slots);
        int selectedEntry = 0;
        for (int index = 0; index < data.slots.size(); index++) {
            String[] parts = data.slots.get(index).split("@", 2);
            try {
                Circuit circuit = circuits.getCircuit(UUID.fromString(parts[0]))
                        .filter(c -> c.ownerId().equals(player.getUniqueId()) && c.revision() == Long.parseLong(parts[1]))
                        .orElse(null);
                if (circuit != null) {
                    if (index == selectedSlot) selectedEntry = entries.size();
                    entries.add(new RingEntry(circuit.circuitId().toString(), circuit.name()));
                }
            } catch (RuntimeException ignored) { }
        }
        if (entries.size() < 2) return null;
        return new EquipmentRingData(data.instance, data.kind.display, entries, selectedEntry);
    }

    int selectedOwnedIndex(Player player,String instance){var item=ownedEquipment(player,instance);return item==null?0:selectedSlots.index(player.getUniqueId(),instance,item.slots());}
    boolean selectOwned(Player player,String instance,String circuitId){var item=ownedEquipment(player,instance);if(item==null)return false;for(int i=0;i<item.slots().size();i++){String entry=item.slots().get(i);if(entry.split("@",2)[0].equals(circuitId)&&validOwnedCircuit(player,entry)){selectedSlots.select(player.getUniqueId(),instance,item.slots(),i);return true;}}return false;}
    boolean selectRadial(Player player, String instance, String circuitId) {
        if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED)return false;
        Data data = read(player.getInventory().getItemInMainHand(), player);
        if (data == null || data.slots.size() < 2 || !data.instance.equals(instance)) return false;
        for (int index = 0; index < data.slots.size(); index++) {
            String[] parts = data.slots.get(index).split("@", 2);
            if (!parts[0].equals(circuitId)) continue;
            try {
                Circuit current = circuits.getCircuit(UUID.fromString(parts[0])).orElse(null);
                if (current == null || !current.ownerId().equals(player.getUniqueId()) || current.revision() != Long.parseLong(parts[1])) return false;
                selectedSlots.select(player.getUniqueId(), data.instance, data.slots, index);
                return true;
            } catch (RuntimeException ignored) { return false; }
        }
        return false;
    }

    record RingEntry(String circuitId, String name) {}
    record EquipmentRingData(String instanceId, String equipmentName, List<RingEntry> spells, int selectedIndex) {}

    EquipmentView equipmentView(Player player, String message) {
        Data data = read(player.getInventory().getItemInMainHand(), player);
        if (data == null) return new EquipmentView("", "対応装備を持ってください", "", 0, 0, 0, 0, "", List.of(), List.of(), message);
        List<RingEntry> bound = data.slots.stream().map(entry -> new RingEntry(entry.split("@", 2)[0], circuitName(entry))).toList();
        List<RingEntry> available = circuits.getCircuits(player.getUniqueId()).stream()
                .map(circuit -> new RingEntry(circuit.circuitId().toString(), circuit.name())).toList();
        return new EquipmentView(data.instance, data.kind.display, data.kind.name(), data.stage, capacity(data.kind, data.stage),
                data.storedMana, stoneCapacity(data.stage), data.element, bound, available, message);
    }

    String manageEquipment(Player player, String instance, String action, String circuitId) {
        if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED)return net.monacraft.spellforge.model.MagicEquipmentRetirement.MESSAGE;
        return manageItem(player,player.getInventory().getItemInMainHand(),instance,action,circuitId);
    }
    private String manageItem(Player player,ItemStack item,String instance,String action,String circuitId) {
        Data data = read(item, player);
        if (data == null || !data.instance.equals(instance)) return "装備が変わったため操作を中止しました";
        List<String> slots = new ArrayList<>(data.slots); int stage = data.stage, stored = data.storedMana; String element = data.element;
        switch (action) {
            case "bind" -> {
                Circuit circuit;
                try { circuit = circuits.getCircuit(UUID.fromString(circuitId)).filter(c -> c.ownerId().equals(player.getUniqueId())).orElse(null); }
                catch (RuntimeException invalid) { return "術式が不正です"; }
                if (circuit == null) return "術式が見つかりません";
                String prefix = circuit.circuitId() + "@";
                int old = -1; for (int i = 0; i < slots.size(); i++) if (slots.get(i).startsWith(prefix)) old = i;
                if (old < 0 && slots.size() >= capacity(data.kind, stage)) return "術式枠が満杯です";
                if (old >= 0) slots.set(old, prefix + circuit.revision()); else slots.add(prefix + circuit.revision());
            }
            case "remove" -> slots.removeIf(entry -> entry.startsWith(circuitId + "@"));
            case "deposit" -> {
                if (data.kind != Kind.PHILOSOPHERS_STONE) return "賢者の石専用です";
                int amount = Math.min(100, stoneCapacity(stage) - stored);
                if (amount <= 0 || !mana.consume(player, amount)) return "貯蔵容量か魔力が不足しています";
                stored += amount; stage = grownStage(stage, stored);
            }
            case "withdraw" -> {
                if (data.kind != Kind.PHILOSOPHERS_STONE) return "賢者の石専用です";
                int amount = (int)Math.min(Math.min(100, stored), Math.floor(Math.max(0, mana.capacity(player) - mana.current(player))));
                if (amount <= 0) return "取り出せる魔力がないかMPが満杯です";
                stored -= amount; mana.restore(player, amount);
            }
            case "element" -> {
                if (data.kind != Kind.PHILOSOPHERS_STONE || stage < 3) return "属性変換は賢者の石の段階IIIからです";
                String proposed=nextElement(element);
                for(String entry:slots){if(!validOwnedCircuit(player,entry))return "保存術式を再登録してから変換してください";Circuit original=circuits.getCircuit(UUID.fromString(entry.split("@",2)[0])).orElseThrow();if(spells.compileEquipment(player,adapted(original,proposed,null))==null)return "変換後の術式が無効です。属性は変更していません";}
                element = proposed;
            }
            default -> { return "不明な操作です"; }
        }
        write(item, data.kind, data.owner, data.instance, slots, stage, data.casts, stored, element);
        return "装備を更新しました";
    }
    Circuit selectedCircuit(Player player,String instance){var gear=ownedEquipment(player,instance);if(gear==null||gear.slots.isEmpty())return null;String entry=gear.slots.get(selectedOwnedIndex(player,instance));if(!validOwnedCircuit(player,entry))return null;return circuits.getCircuit(UUID.fromString(entry.split("@",2)[0])).orElse(null);}
    List<String> analyseOwned(Player player,String instance){List<String> issues=new ArrayList<>();var gear=ownedEquipment(player,instance);if(gear==null)return List.of("装備が見つかりません");for(String entry:gear.slots){if(!validOwnedCircuit(player,entry)){issues.add("所有者または保存Revisionが変わりました。再登録してください");continue;}Circuit source=circuits.getCircuit(UUID.fromString(entry.split("@",2)[0])).orElseThrow();Circuit effective=attributeCircuit(player,instance,source);if(spells.compileEquipment(player,effective)==null)issues.add(source.name()+": 接続・権限・負荷・属性の検証に失敗");}return issues;}
    double[] analysedCost(Player player,String instance){var gear=ownedEquipment(player,instance);double manaCost=0,runtime=0;if(gear!=null)for(String entry:gear.slots){if(!validOwnedCircuit(player,entry))continue;var c=circuits.getCircuit(UUID.fromString(entry.split("@",2)[0])).orElse(null);var compiled=spells.compileEquipment(player,attributeCircuit(player,instance,c));if(compiled!=null){manaCost+=compiled.manaCost();runtime+=compiled.runtimeCost();}}return new double[]{manaCost,runtime};}
    void transferCircuit(Player player,String sourceId,String targetId){
      var source=ownedEquipment(player,sourceId);var target=ownedEquipment(player,targetId);if(source==null||target==null||sourceId.equals(targetId)||!source.kind.equals("PHILOSOPHERS_STONE")||source.stage<2)throw new IllegalArgumentException("段階II以上の賢者の石と別の所有装備を選択してください");
      Circuit circuit=selectedCircuit(player,sourceId);if(circuit==null)throw new IllegalArgumentException("転写する術式がありません");
      Data from=read(source.item,player),to=read(target.item,player);if(from==null||to==null)throw new IllegalArgumentException("装備が変わりました");var targetSlots=new ArrayList<>(to.slots);if(targetSlots.stream().anyMatch(e->e.startsWith(circuit.circuitId()+"@")))throw new IllegalArgumentException("転写先に同じ術式があります");if(targetSlots.size()>=capacity(to.kind,to.stage))throw new IllegalArgumentException("転写先の術式枠が満杯です");
      var sourceSlots=new ArrayList<>(from.slots);sourceSlots.removeIf(e->e.startsWith(circuit.circuitId()+"@"));targetSlots.add(circuit.circuitId()+"@"+circuit.revision());
      ItemStack fromCopy=source.item.clone(),toCopy=target.item.clone();write(fromCopy,from.kind,from.owner,from.instance,sourceSlots,from.stage,from.casts,from.storedMana,from.element);write(toCopy,to.kind,to.owner,to.instance,targetSlots,to.stage,to.casts,to.storedMana,to.element);
      // Prepare both signed records before touching either actual item.
      source.item.setItemMeta(fromCopy.getItemMeta());target.item.setItemMeta(toCopy.getItemMeta());
    }
    void giveOwned(Player player,String instance,Player target){if(target==null||target==player||!target.isOnline())throw new IllegalArgumentException("別のオンラインプレイヤーを指定してください");var gear=ownedEquipment(player,instance);if(gear==null)throw new IllegalArgumentException("装備が見つかりません");if(gear.kind.equals("SWORD")){swords.giveEmpty(player,gear,target,database);return;}if(database.equipmentValue(player.getUniqueId(),instance,"cage").isPresent())throw new IllegalArgumentException("保管中の召喚体を解放してから譲渡してください");if(!gear.slots.isEmpty())throw new IllegalArgumentException("私有術式を保護するため登録を解除してください。術式の譲渡には創造欠片を使えます");int targetSlot=target.getInventory().firstEmpty();if(targetSlot<0)throw new IllegalArgumentException("相手のインベントリが満杯です");Data data=read(gear.item,player);if(data==null)throw new IllegalArgumentException("装備が変わりました");int fromSlot=-1;for(int i=0;i<player.getInventory().getSize();i++){ItemStack found=player.getInventory().getItem(i);if(found!=null&&found.isSimilar(gear.item)){fromSlot=i;break;}}if(fromSlot<0)throw new IllegalArgumentException("装備が移動しました");ItemStack output=gear.item.clone();write(output,data.kind,target.getUniqueId(),data.instance,List.of(),data.stage,data.casts,data.storedMana,data.element);if(!database.transferEquipment(instance,player.getUniqueId(),target.getUniqueId()))throw new IllegalStateException("所有権が変わりました");player.getInventory().setItem(fromSlot,null);target.getInventory().setItem(targetSlot,output);target.sendMessage(Component.text(player.getName()+"さんから魔術装備を受け取りました",NamedTextColor.AQUA));}
    void manufacture(Player player,String stoneId,String kindName){var source=ownedEquipment(player,stoneId);if(source==null||!source.kind.equals("PHILOSOPHERS_STONE")||source.stage<2)throw new IllegalArgumentException("製造は段階IIからです");Kind kind;try{kind=Kind.valueOf(kindName.toUpperCase(java.util.Locale.ROOT));}catch(RuntimeException error){throw new IllegalArgumentException("装備種別が不正です");}if(kind==Kind.PHILOSOPHERS_STONE||kind.name().startsWith("ADMIN")||kind.name().equals("DEBUG_WAND"))throw new IllegalArgumentException("この装備は製造できません");
      if(player.getInventory().firstEmpty()<0||!hasMaterial(player,Material.AMETHYST_SHARD,8)||!hasMaterial(player,Material.NETHERITE_INGOT,1)||mana.current(player)<200)throw new IllegalArgumentException("空き枠、アメジストの欠片×8、ネザライトインゴット×1、200MPが必要です");
      ItemStack output=create(player,kind,1);if(!mana.consume(player,200))throw new IllegalArgumentException("予約分を除くMPが不足しています");consumeMaterial(player,Material.AMETHYST_SHARD,8);consumeMaterial(player,Material.NETHERITE_INGOT,1);player.getInventory().addItem(output);
    }
    record EquipmentView(String instanceId, String equipmentName, String kind, int stage, int capacity,
                         int storedMana, int manaCapacity, String element, List<RingEntry> bound, List<RingEntry> available, String message) {}

    ItemStack create(Player owner, Kind kind) { return create(owner, kind, 1); }
    ItemStack create(Player owner, Kind kind, int stage) {
        if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED)net.monacraft.spellforge.model.MagicEquipmentRetirement.reject();
        if (stage < 1 || stage > 5) throw new IllegalArgumentException("stage must be 1..5");
        ItemStack item = new ItemStack(kind.material); ItemMeta meta = item.getItemMeta();
        String instance = UUID.randomUUID().toString(), slots = "";
        meta.displayName(Component.text(kind == Kind.PHILOSOPHERS_STONE ? stageName(stage) : kind.display, NamedTextColor.AQUA));
        meta.lore(List.of(Component.text("右クリック: 登録術式を発動", NamedTextColor.GRAY),
                Component.text("Shift + 右クリック: 術式を登録", NamedTextColor.YELLOW),
                Component.text("術式枠: 0 / " + capacity(kind, stage), NamedTextColor.DARK_AQUA)));
        var pdc = meta.getPersistentDataContainer(); pdc.set(kindKey, PersistentDataType.STRING, kind.name());
        pdc.set(ownerKey, PersistentDataType.STRING, owner.getUniqueId().toString()); pdc.set(instanceKey, PersistentDataType.STRING, instance);
        pdc.set(slotsKey, PersistentDataType.STRING, slots); pdc.set(stageKey, PersistentDataType.INTEGER, stage); pdc.set(castsKey, PersistentDataType.INTEGER, 0);
        pdc.set(storedManaKey, PersistentDataType.INTEGER, 0); pdc.set(elementKey, PersistentDataType.STRING, "FIRE");
        pdc.set(signatureKey, PersistentDataType.STRING, signature(kind, owner.getUniqueId(), instance, slots, stage, 0, 0, "FIRE"));
        item.setItemMeta(meta); return item;
    }

    void openHeld(Player player) {
        if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED){player.sendMessage(net.monacraft.spellforge.model.MagicEquipmentRetirement.MESSAGE);return;}
        ItemStack item = player.getInventory().getItemInMainHand(); Data data = read(item, player);
        if (data == null) { player.sendMessage(Component.text("対応する魔術装備をメインハンドに持ってください", NamedTextColor.RED)); return; }
        if (data.kind == Kind.PHILOSOPHERS_STONE) { openStoneMenu(player, data); return; }
        if (data.slots.size() >= capacity(data.kind, data.stage)) { player.sendMessage(Component.text("術式枠がいっぱいです。右クリックで登録済み術式を発動できます", NamedTextColor.YELLOW)); return; }
        List<Circuit> saved = circuits.getCircuits(player.getUniqueId());
        if (saved.isEmpty()) { player.sendMessage(Component.text("先に /msf open で魔術回路を保存してください", NamedTextColor.RED)); return; }
        openHeldPicker(player, data, 0);
    }

    @EventHandler public void click(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof AlchemyHolder altar && event.getWhoClicked() instanceof Player player) {
            event.setCancelled(true); if (altar.owner.equals(player.getUniqueId()) && event.getRawSlot() == 22) craftStone(player); return;
        }
        if (event.getInventory().getHolder() instanceof StoneHolder holder && event.getWhoClicked() instanceof Player player) {
            event.setCancelled(true); if (!holder.owner.equals(player.getUniqueId())) return;
            ItemStack held = player.getInventory().getItemInMainHand(); Data data = read(held, player);
            if (data == null || !data.instance.equals(holder.instance)) { player.closeInventory(); player.sendMessage(Component.text("賢者の石がメインハンドにありません", NamedTextColor.RED)); return; }
            if (event.getRawSlot() == 10) { openHeldPicker(player, data); return; }
            if (event.getRawSlot() == 12) { depositMana(player, held, data); return; }
            if (event.getRawSlot() == 14) { withdrawMana(player, held, data); return; }
            if (event.getRawSlot() == 16) { if (data.stage < 3) { player.sendMessage(Component.text("属性転写は段階IIIで解放されます", NamedTextColor.RED)); return; } String next = nextElement(data.element); write(held, data.kind, data.owner, data.instance, data.slots, data.stage, data.casts, data.storedMana, next); player.sendMessage(Component.text("賢者の石の転写属性: " + next, NamedTextColor.AQUA)); openStoneMenu(player, read(held, player)); }
            return;
        }
        if (!(event.getInventory().getHolder() instanceof Picker picker) || !(event.getWhoClicked() instanceof Player player)) return;
        event.setCancelled(true); if (!picker.owner.equals(player.getUniqueId())) return;
        if (event.getRawSlot() == 45) { Data data = read(player.getInventory().getItemInMainHand(), player); if (data != null) openHeldPicker(player, data, picker.page - 1); return; }
        if (event.getRawSlot() == 49) { Data data = read(player.getInventory().getItemInMainHand(), player); if (data != null) openHeldPicker(player, data, picker.page); return; }
        if (event.getRawSlot() == 53) { Data data = read(player.getInventory().getItemInMainHand(), player); if (data != null) openHeldPicker(player, data, picker.page + 1); return; }
        if (event.getRawSlot() < 0 || event.getRawSlot() >= PICKER_SLOTS) return;
        List<Circuit> saved = circuits.getCircuits(player.getUniqueId()); int index = picker.page * PICKER_SLOTS + event.getRawSlot(); if (index >= saved.size()) return;
        ItemStack held = player.getInventory().getItemInMainHand(); Data data = read(held, player);
        if (data == null || !data.instance.equals(picker.instance) || data.slots.size() != picker.slot || data.slots.size() >= capacity(data.kind, data.stage)) {
            player.closeInventory(); player.sendMessage(Component.text("装備が変わったため登録を中止しました", NamedTextColor.RED)); return;
        }
        Circuit chosen = saved.get(index); if (data.slots.stream().anyMatch(entry -> entry.startsWith(chosen.circuitId() + "@"))) { player.sendMessage(Component.text("この術式はすでに登録されています", NamedTextColor.YELLOW)); return; }
        List<String> updated = new ArrayList<>(data.slots); updated.add(chosen.circuitId() + "@" + chosen.revision()); write(held, data.kind, data.owner, data.instance, updated, data.stage, data.casts, data.storedMana, data.element);
        player.closeInventory(); player.sendMessage(Component.text("「" + chosen.name() + "」を " + data.kind.display + " に登録しました", NamedTextColor.GREEN));
        player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1.2f);
    }

    private void openHeldPicker(Player player, Data data) { openHeldPicker(player, data, 0); }
    private void openHeldPicker(Player player, Data data, int requestedPage) {
        List<Circuit> saved = circuits.getCircuits(player.getUniqueId());
        if (saved.isEmpty()) { player.sendMessage(Component.text("先に /msf open で魔術回路を保存してください", NamedTextColor.RED)); return; }
        int pages = Math.max(1, (saved.size() + 44) / 45), page = Math.max(0, Math.min(requestedPage, pages - 1));
        Picker holder = new Picker(player.getUniqueId(), data.instance, data.slots.size(), page);
        Inventory inventory = Bukkit.createInventory(holder, 54, Component.text(data.kind.display + " — 術式保存 " + (page + 1) + "/" + pages, NamedTextColor.DARK_PURPLE)); holder.inventory = inventory;
        for (int i = 0; i < Math.min(PICKER_SLOTS, saved.size() - page * PICKER_SLOTS); i++) { Circuit circuit = saved.get(page * PICKER_SLOTS + i); ItemStack icon = new ItemStack(Material.ENCHANTED_BOOK); ItemMeta meta = icon.getItemMeta(); meta.displayName(Component.text(circuit.name(), NamedTextColor.AQUA)); meta.lore(List.of(Component.text("ノード " + circuit.nodes().size() + " / Revision " + circuit.revision(), NamedTextColor.GRAY), Component.text("クリックして保存", NamedTextColor.YELLOW))); icon.setItemMeta(meta); inventory.setItem(i, icon); }
        inventory.setItem(45, button(Material.ARROW, "前のページ", "保存済み術式一覧", "クリック")); inventory.setItem(49, info(data.kind, data.slots.size(), capacity(data.kind, data.stage), data.stage)); inventory.setItem(53, button(Material.ARROW, "次のページ", "保存済み術式一覧", "クリック")); player.openInventory(inventory);
    }

    private void openStoneMenu(Player player, Data data) {
        StoneHolder holder = new StoneHolder(player.getUniqueId(), data.instance);
        Inventory inventory = Bukkit.createInventory(holder, 27, Component.text("賢者の石 — 錬成・管理", NamedTextColor.DARK_PURPLE)); holder.inventory = inventory;
        inventory.setItem(10, button(Material.ENCHANTED_BOOK, "術式保存", "保存済み回路 " + data.slots.size() + "/" + capacity(data.kind, data.stage), "クリックして回路を選択"));
        inventory.setItem(12, button(Material.AMETHYST_SHARD, "魔力を蓄える", "現在 " + data.storedMana + "/" + stoneCapacity(data.stage), "100 MPを賢者の石へ移す"));
        inventory.setItem(14, button(Material.GLOWSTONE_DUST, "魔力を取り出す", "現在 " + data.storedMana + "/" + stoneCapacity(data.stage), "100 MPをプレイヤーへ戻す"));
        inventory.setItem(16, button(Material.CLOCK, "属性転写: " + data.element, "術式内の属性欠片を置き換えます", "クリックで次の属性へ"));
        inventory.setItem(22, button(Material.NETHER_STAR, stageName(data.stage), "発動成長 " + data.casts + " 回", "段階 " + data.stage + " / 5")); player.openInventory(inventory);
    }

    private void depositMana(Player player, ItemStack item, Data data) {
        int amount = Math.min(100, stoneCapacity(data.stage) - data.storedMana);
        if (amount <= 0) { player.sendMessage(Component.text("賢者の石の魔力が満杯です", NamedTextColor.YELLOW)); return; }
        if (!mana.consume(player, amount)) { player.sendMessage(Component.text("100 MP必要です", NamedTextColor.RED)); return; }
        int stored = data.storedMana + amount, stage = grownStage(data.stage, stored);
        write(item, data.kind, data.owner, data.instance, data.slots, stage, data.casts, stored, data.element);
        if (stage != data.stage) player.sendMessage(Component.text("賢者の石が成長しました: " + stageName(stage), NamedTextColor.LIGHT_PURPLE));
        player.sendMessage(Component.text(amount + " MPを賢者の石に蓄えました", NamedTextColor.GREEN)); openStoneMenu(player, read(item, player));
    }
    private void withdrawMana(Player player, ItemStack item, Data data) {
        int amount = Math.min(100, data.storedMana); double room = Math.max(0, mana.capacity(player) - mana.current(player)); amount = (int)Math.min(amount, Math.floor(room));
        if (amount <= 0) { player.sendMessage(Component.text("取り出せる魔力がないか、MPが満杯です", NamedTextColor.YELLOW)); return; }
        mana.restore(player, amount); write(item, data.kind, data.owner, data.instance, data.slots, data.stage, data.casts, data.storedMana - amount, data.element);
        player.sendMessage(Component.text(amount + " MPを取り出しました", NamedTextColor.GREEN)); openStoneMenu(player, read(item, player));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true) public void altar(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null || event.getClickedBlock().getType() != Material.ENCHANTING_TABLE) return;
        event.setCancelled(true); AlchemyHolder holder = new AlchemyHolder(event.getPlayer().getUniqueId());
        Inventory inventory = Bukkit.createInventory(holder, 27, Component.text("専用錬成台 — 賢者の石", NamedTextColor.DARK_PURPLE)); holder.inventory = inventory;
        inventory.setItem(10, button(Material.FIRE_CHARGE, "高純度の炎魔石 Lv.5", "FIRE fragment", "インベントリに1個"));
        inventory.setItem(11, button(Material.BLUE_ICE, "高純度の氷魔石 Lv.5", "ICE fragment", "インベントリに1個"));
        inventory.setItem(12, button(Material.LIGHTNING_ROD, "高純度の雷魔石 Lv.5", "LIGHTNING fragment", "インベントリに1個"));
        inventory.setItem(13, button(Material.ENDER_EYE, "高純度の重力魔石 Lv.5", "GRAVITY fragment", "インベントリに1個"));
        inventory.setItem(15, button(Material.NETHER_STAR, "ボス素材", "ネザースター ×1", "ドラゴンブレス ×3"));
        inventory.setItem(22, button(Material.NETHERITE_INGOT, "賢者の石を錬成", "材料を確認してから消費します", "クリックして錬成")); event.getPlayer().openInventory(inventory);
    }

    private void craftStone(Player player) {
        Map<String, ItemStack> required = new java.util.LinkedHashMap<>();
        for (String id : List.of("FIRE", "ICE", "LIGHTNING", "GRAVITY")) {
            ItemStack found = null;
            for (ItemStack item : player.getInventory().getStorageContents()) { var valid = fragments.validateItem(item, player); if (valid.valid() && valid.instance().fragmentId().equals(id) && valid.instance().level() == 5) { found = item; break; } }
            if (found == null) { player.sendMessage(Component.text("材料不足: " + id + " Lv.5", NamedTextColor.RED)); return; } required.put(id, found);
        }
        if (!hasMaterial(player, Material.NETHER_STAR, 1) || !hasMaterial(player, Material.DRAGON_BREATH, 3)) { player.sendMessage(Component.text("材料不足: ネザースター×1、ドラゴンブレス×3", NamedTextColor.RED)); return; }
        required.values().forEach(item -> item.setAmount(item.getAmount() - 1)); consumeMaterial(player, Material.NETHER_STAR, 1); consumeMaterial(player, Material.DRAGON_BREATH, 3);
        ItemStack stone = create(player, Kind.PHILOSOPHERS_STONE, 1); String nature = List.of("FIRE", "ICE", "LIGHTNING", "GRAVITY").get(java.util.concurrent.ThreadLocalRandom.current().nextInt(4));
        write(stone, Kind.PHILOSOPHERS_STONE, player.getUniqueId(), stone.getItemMeta().getPersistentDataContainer().get(instanceKey, PersistentDataType.STRING), List.of(), 1, 0, 0, nature);
        player.getInventory().addItem(stone).values().forEach(drop -> player.getWorld().dropItemNaturally(player.getLocation(), drop));
        player.closeInventory(); player.sendMessage(Component.text("Raw Philosopher's Stoneを錬成しました。石の性質: " + nature, NamedTextColor.LIGHT_PURPLE)); player.playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.8f);
    }
    private static boolean hasMaterial(Player player, Material material, int amount) { int total = 0; for (ItemStack item : player.getInventory().getStorageContents()) if (item != null && item.getType() == material && !item.hasItemMeta()) total += item.getAmount(); return total >= amount; }
    private static void consumeMaterial(Player player, Material material, int amount) { for (int slot = 0; slot < player.getInventory().getStorageContents().length && amount > 0; slot++) { ItemStack item = player.getInventory().getItem(slot); if (item == null || item.getType() != material || item.hasItemMeta()) continue; int take = Math.min(amount, item.getAmount()); item.setAmount(item.getAmount() - take); amount -= take; } }
    private static ItemStack button(Material material, String title, String line1, String line2) { ItemStack item = new ItemStack(material); ItemMeta meta = item.getItemMeta(); meta.displayName(Component.text(title, NamedTextColor.GOLD)); meta.lore(List.of(Component.text(line1, NamedTextColor.GRAY), Component.text(line2, NamedTextColor.YELLOW))); item.setItemMeta(meta); return item; }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false) public void interact(PlayerInteractEvent event) {
        if(runtime!=null&&runtime.interact(event))return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer(); ItemStack item = player.getInventory().getItemInMainHand(); Data data = read(item, player); if (data == null) return;
        if ((data.kind == Kind.ORB || data.kind == Kind.TOTEM) && !player.isSneaking()) {
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
                event.setCancelled(true);
                Location spot = event.getClickedBlock().getRelative(event.getBlockFace()).getLocation().add(0.5, 0.3, 0.5);
                spot.setDirection(player.getEyeLocation().getDirection()); placeFocus(player, data, spot); return;
            }
            if (event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK) {
                if (placed.remove(player.getUniqueId() + ":" + data.kind) != null) {
                    event.setCancelled(true); player.sendMessage(Component.text("設置術式を解除しました", NamedTextColor.YELLOW)); return;
                }
            }
        }
        if (data.kind == Kind.BRACELET && (event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK)) {
            event.setCancelled(true); Location anchor = braceletAnchors.get(player.getUniqueId());
            if (anchor == null || !player.isSneaking()) { braceletAnchors.put(player.getUniqueId(), player.getLocation().clone()); saveBraceletAnchors(); player.sendMessage(Component.text("腕輪に現在地を記録しました。Shift+左クリックで戻ります", NamedTextColor.AQUA)); }
            else if (System.currentTimeMillis() >= braceletCooldowns.getOrDefault(player.getUniqueId(), 0L)) { player.teleport(anchor); braceletCooldowns.put(player.getUniqueId(), System.currentTimeMillis() + 10_000L); }
            else player.sendMessage(Component.text("腕輪はクールダウン中です", NamedTextColor.YELLOW));
            return;
        }
        if (data.kind == Kind.TALISMAN && !player.isSneaking() && event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
            event.setCancelled(true);
            if (data.slots.isEmpty()) { player.sendMessage(Component.text("先に術式を登録してください", NamedTextColor.YELLOW)); return; }
            if (talismans.size() >= 128) { player.sendMessage(Component.text("設置上限です。しばらくしてから再試行してください", NamedTextColor.RED)); return; }
            long now = System.currentTimeMillis(); talismans.values().removeIf(mark -> mark.expiresAt < now);
            long owned = talismans.values().stream().filter(mark -> mark.owner.equals(player.getUniqueId())).count();
            if (owned >= 3) { player.sendMessage(Component.text("札は1人3枚までです", NamedTextColor.RED)); return; }
            int selected = selectedSlots.index(player.getUniqueId(), data.instance, data.slots);
            Location spot = event.getClickedBlock().getRelative(event.getBlockFace()).getLocation().add(0.5, 0.2, 0.5);
            UUID id = UUID.randomUUID(); talismans.put(id, new TalismanMark(player.getUniqueId(), spot, data.slots.get(selected), now + 300_000L));
            player.getWorld().spawnParticle(org.bukkit.Particle.ENCHANT, spot, 18, 0.4, 0.2, 0.4, 0.02);
            player.sendMessage(Component.text("術式札を設置しました（5分間・範囲内に入ると発動）", NamedTextColor.AQUA)); return;
        }
        if ((event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK) && data.slots.size() > 1) {
            event.setCancelled(true); int next = (selectedSlots.index(player.getUniqueId(), data.instance, data.slots) + 1) % data.slots.size(); selectedSlots.select(player.getUniqueId(), data.instance, data.slots, next);
            player.sendMessage(Component.text(data.kind.display + " の選択術式: " + circuitName(data.slots.get(next)), NamedTextColor.AQUA)); return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (player.isSneaking()) { event.setCancelled(true); openHeld(player); return; }
        if (data.kind == Kind.BOW) return;
        if (data.kind == Kind.STAFF) { chargeStaff(player, item, data); event.setCancelled(true); return; }
        if (data.kind == Kind.TALISMAN && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        event.setCancelled(true);
        if (data.kind == Kind.HELMET) { inspectNearby(player); return; }
        if (data.slots.isEmpty()) { player.sendMessage(Component.text("Shift + 右クリックで保存済み術式を登録してください", NamedTextColor.YELLOW)); return; }
        int selected = data.slots.size() > 1 ? selectedSlots.index(player.getUniqueId(), data.instance, data.slots) : 0;
        String[] parts = data.slots.get(selected).split("@", 2); Circuit circuit;
        try { circuit = circuits.getCircuit(UUID.fromString(parts[0])).filter(c -> c.ownerId().equals(player.getUniqueId()) && c.revision() == Long.parseLong(parts[1])).orElse(null); }
        catch (RuntimeException invalid) { circuit = null; }
        if (circuit == null) { player.sendMessage(Component.text("登録した術式が見つからないか、更新されています。再登録してください", NamedTextColor.RED)); return; }
        circuit = adapted(circuit, data.kind == Kind.PHILOSOPHERS_STONE ? data.element : null, data.kind);
        long allies = data.kind == Kind.SCEPTER ? player.getNearbyEntities(12, 12, 12).stream()
                .filter(Player.class::isInstance).map(Player.class::cast)
                .filter(ally -> DefaultSpellService.allied(player, ally)).limit(5).count() : 0;
        double focusMultiplier = data.kind == Kind.SCEPTER ? 1.25 + allies * 0.1 : 1.0;
        var result = spells.castEmbedded(player, circuit, "MANUAL", focusMultiplier);
        if (!result.accepted()) { player.sendMessage(Component.text(result.message(), NamedTextColor.RED)); return; }
        if (data.kind == Kind.PHILOSOPHERS_STONE) {
            int casts = data.casts + 1, stage = Math.max(data.stage, Math.min(5, 2 + casts / 10));
            if (stage != data.stage) player.sendMessage(Component.text("賢者の石が成長しました: " + stageName(stage) + " / 術式枠 " + capacity(data.kind, stage), NamedTextColor.LIGHT_PURPLE));
            write(item, data.kind, data.owner, data.instance, data.slots, stage, casts, data.storedMana, data.element);
        }
    }

    private void chargeStaff(Player player, ItemStack item, Data data) {
        Long start = staffCharging.remove(player.getUniqueId());
        if (start == null) { staffCharging.put(player.getUniqueId(), System.currentTimeMillis()); player.sendMessage(Component.text("杖に魔力を充填中。時間を置いてもう一度右クリックで発射（最大3秒）", NamedTextColor.AQUA)); return; }
        if (data.slots.isEmpty()) { player.sendMessage(Component.text("先にShift+右クリックで術式を登録してください", NamedTextColor.YELLOW)); return; }
        long elapsed = Math.max(0, System.currentTimeMillis() - start); if (elapsed < 250) { staffCharging.put(player.getUniqueId(), start); return; }
        int selected = selectedSlots.index(player.getUniqueId(), data.instance, data.slots); String[] parts = data.slots.get(selected).split("@", 2);
        Circuit circuit; try { circuit = circuits.getCircuit(UUID.fromString(parts[0])).filter(c -> c.ownerId().equals(player.getUniqueId()) && c.revision() == Long.parseLong(parts[1])).orElse(null); } catch (RuntimeException invalid) { circuit = null; }
        if (circuit == null) return;
        double charge = Math.min(2.5, 1.0 + Math.min(3_000, elapsed) / 2_000.0);
        var result = spells.castEmbedded(player, circuit, "MANUAL", charge);
        player.sendMessage(Component.text(result.accepted() ? "杖の充填魔術を発動（出力・魔力消費 ×" + String.format(Locale.ROOT, "%.2f", charge) + "）" : result.message(), result.accepted() ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.RED));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void ringDamage(EntityDamageEvent event) {
        if(runtime!=null)return;
        if (!(event.getEntity() instanceof Player player)) return;
        firePassive(player, player.getInventory().getItemInOffHand(), "DAMAGE_TAKEN");
        firePassive(player, player.getInventory().getChestplate(), "DAMAGE_TAKEN");
        firePassive(player, player.getInventory().getHelmet(), "DAMAGE_TAKEN");
    }

    @EventHandler public void bowShoot(EntityShootBowEvent event) {
        if(runtime!=null)return;
        if (!(event.getEntity() instanceof Player player)) return; Data data = read(event.getBow(), player); if (data == null || data.kind != Kind.BOW || data.slots.isEmpty()) return;
        int selected = selectedSlots.index(player.getUniqueId(), data.instance, data.slots); bowCasts.put(event.getProjectile().getUniqueId(), new BowCast(player.getUniqueId(), data.slots.get(selected)));
    }

    @EventHandler public void bowHit(ProjectileHitEvent event) {
        if(runtime!=null)return;
        BowCast pending = bowCasts.remove(event.getEntity().getUniqueId()); if (pending == null) return;
        Player player = Bukkit.getPlayer(pending.owner); if (player == null) return; castEntry(player, pending.entry, "PROJECTILE_HIT");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void bladeHit(EntityDamageByEntityEvent event) {
        if(runtime!=null)return;
        if (!(event.getDamager() instanceof Player player)) return; Data data = read(player.getInventory().getItemInMainHand(), player);
        if (data == null || !(data.kind == Kind.DAGGER || data.kind == Kind.SCYTHE || data.kind == Kind.GAUNTLET) || data.slots.isEmpty()) return;
        String key = player.getUniqueId() + ":BLADE"; long now = System.currentTimeMillis(); if (now < passiveCooldowns.getOrDefault(key, 0L)) return; passiveCooldowns.put(key, now + (data.kind == Kind.GAUNTLET ? 600L : data.kind == Kind.DAGGER ? 1500L : 4000L));
        castEntry(player, data.slots.get(selectedSlots.index(player.getUniqueId(), data.instance, data.slots)), "MANUAL", data.kind);
    }

    private void castEntry(Player player, String entry, String trigger) {
        castEntry(player, entry, trigger, null);
    }
    private void castEntry(Player player, String entry, String trigger, Kind kind) {
        try { String[] parts = entry.split("@", 2); Circuit circuit = circuits.getCircuit(UUID.fromString(parts[0])).filter(c -> c.ownerId().equals(player.getUniqueId()) && c.revision() == Long.parseLong(parts[1])).orElse(null); if (circuit != null) spells.castEmbedded(player, kind == null ? circuit : adapted(circuit, null, kind), trigger); }
        catch (RuntimeException ignored) { }
    }

    private void loadBraceletAnchors() {
        File file = new File(plugin.getDataFolder(), "equipment-anchors.yml"); if (!file.isFile()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String key : yaml.getKeys(false)) try {
            UUID owner = UUID.fromString(key); String worldName = yaml.getString(key + ".world"); var world = Bukkit.getWorld(worldName);
            if (world != null) braceletAnchors.put(owner, new Location(world, yaml.getDouble(key + ".x"), yaml.getDouble(key + ".y"), yaml.getDouble(key + ".z"), (float)yaml.getDouble(key + ".yaw"), (float)yaml.getDouble(key + ".pitch")));
        } catch (RuntimeException ignored) { }
    }
    private void saveBraceletAnchors() {
        YamlConfiguration yaml = new YamlConfiguration(); braceletAnchors.forEach((owner, loc) -> {
            yaml.set(owner + ".world", loc.getWorld().getName()); yaml.set(owner + ".x", loc.getX()); yaml.set(owner + ".y", loc.getY()); yaml.set(owner + ".z", loc.getZ()); yaml.set(owner + ".yaw", loc.getYaw()); yaml.set(owner + ".pitch", loc.getPitch());
        });
        try { plugin.getDataFolder().mkdirs(); yaml.save(new File(plugin.getDataFolder(), "equipment-anchors.yml")); } catch (java.io.IOException error) { plugin.getLogger().warning("Could not save bracelet anchors: " + error.getMessage()); }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void bootsLand(PlayerMoveEvent event) {
        if(runtime!=null)return;
        Player player = event.getPlayer(); if (event.getTo() == null || event.getFrom().getY() == event.getTo().getY() || !player.isOnGround() || player.getFallDistance() < 2) return;
        firePassive(player, player.getInventory().getBoots(), "LAND");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void talismanStep(PlayerMoveEvent event) {
        Player player = event.getPlayer(); long now = System.currentTimeMillis();
        talismans.values().removeIf(mark -> mark.expiresAt < now);
        for (var entry : talismans.entrySet()) {
            TalismanMark mark = entry.getValue(); if (!mark.owner.equals(player.getUniqueId()) || !mark.location.getWorld().equals(player.getWorld()) || mark.location.distanceSquared(player.getLocation()) > 2.25) continue;
            String key = player.getUniqueId() + ":TALISMAN:" + entry.getKey(); if (now < talismanCooldowns.getOrDefault(UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)), 0L)) continue;
            talismanCooldowns.put(UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)), now + 2_000L);
            castEntry(player, mark.entry, "MANUAL"); break;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST) public void totemRevive(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        firePassive(player, player.getInventory().getItemInOffHand(), "DAMAGE_TAKEN");
        firePassive(player, player.getInventory().getItemInMainHand(), "DAMAGE_TAKEN");
    }

    private void firePassive(Player player, ItemStack item, String trigger) {
        Data data = read(item, player); if (data == null || data.slots.isEmpty()) return;
        boolean allowed = trigger.equals("LAND") ? data.kind == Kind.BOOTS : data.kind == Kind.RING || data.kind == Kind.SHIELD || data.kind == Kind.AMULET || data.kind == Kind.CHESTPLATE || data.kind == Kind.HELMET || data.kind == Kind.TOTEM || data.kind == Kind.PHILOSOPHERS_STONE && data.stage >= 5;
        if (!allowed) return;
        String cooldownKey = player.getUniqueId() + ":" + data.instance + ":" + trigger; long now = System.currentTimeMillis();
        if (now < passiveCooldowns.getOrDefault(cooldownKey, 0L)) return;
        passiveCooldowns.put(cooldownKey, now + (data.kind == Kind.PHILOSOPHERS_STONE ? 10_000L : data.kind == Kind.RING ? 5_000L : 8_000L));
        try {
            String[] parts = data.slots.get(selectedSlots.index(player.getUniqueId(), data.instance, data.slots)).split("@", 2);
            Circuit circuit = circuits.getCircuit(UUID.fromString(parts[0])).filter(c -> c.ownerId().equals(player.getUniqueId()) && c.revision() == Long.parseLong(parts[1])).orElse(null);
            if (circuit != null) spells.castEmbedded(player, adapted(circuit, data.kind == Kind.PHILOSOPHERS_STONE ? data.element : null, data.kind), trigger);
        } catch (RuntimeException ignored) { }
    }

    static Circuit adapted(Circuit circuit, String element, Kind kind) {
        List<net.monacraft.spellforge.model.SpellModel.CircuitNode> nodes = new ArrayList<>(circuit.nodes());
        List<net.monacraft.spellforge.model.SpellModel.CircuitEdge> edges = new ArrayList<>(circuit.edges());
        if (element != null && !element.isBlank()) replaceNodes(nodes, net.monacraft.spellforge.catalog.FragmentCatalog.ELEMENTS, element);
        if (kind == Kind.SCEPTER) {
            replaceNodes(nodes, net.monacraft.spellforge.catalog.FragmentCatalog.ELEMENTS, "HEAL"); if (nodes.stream().noneMatch(n -> n.fragmentId().equals("HEAL"))) appendNode(nodes, edges, "HEAL");
            List<String> targetIds = List.of("LOOK_TARGET", "NEAREST_ENEMY", "AREA_TARGETS", "SELF", "ALLIES", "CAUSAL_LINK");
            replaceNodes(nodes, targetIds, "ALLIES"); if (nodes.stream().noneMatch(n -> n.fragmentId().equals("ALLIES"))) appendNode(nodes, edges, "ALLIES");
        }
        if (kind == Kind.ORB && nodes.stream().noneMatch(n -> n.fragmentId().equals("ORBIT"))) appendNode(nodes, edges, "ORBIT");
        if (kind == Kind.SCYTHE) { List<String> targetIds = List.of("LOOK_TARGET", "NEAREST_ENEMY", "AREA_TARGETS", "SELF", "ALLIES", "CAUSAL_LINK"); replaceNodes(nodes, targetIds, "AREA_TARGETS"); if (nodes.stream().noneMatch(n -> n.fragmentId().equals("AREA_TARGETS"))) appendNode(nodes, edges, "AREA_TARGETS"); }
        return new Circuit(circuit.circuitId(), circuit.ownerId(), circuit.name(), circuit.revision(), circuit.schemaVersion(), nodes, edges, circuit.createdAt(), circuit.updatedAt());
    }
    private static void replaceNodes(List<net.monacraft.spellforge.model.SpellModel.CircuitNode> nodes, List<String> ids, String replacement) {
        for (int i = 0; i < nodes.size(); i++) { var node = nodes.get(i); if (ids.contains(node.fragmentId())) nodes.set(i, new net.monacraft.spellforge.model.SpellModel.CircuitNode(node.nodeId(), node.slotIndex(), node.fragmentInstanceId(), replacement, Math.min(node.level(), net.monacraft.spellforge.catalog.FragmentCatalog.defaults().get(replacement).maxLevel()), node.parameters(), node.uiX(), node.uiY())); }
    }
    private static void appendNode(List<net.monacraft.spellforge.model.SpellModel.CircuitNode> nodes, List<net.monacraft.spellforge.model.SpellModel.CircuitEdge> edges, String id) {
        if (nodes.size() >= 25) return; boolean[] used = new boolean[25]; nodes.forEach(node -> { if (node.slotIndex() >= 0 && node.slotIndex() < 25) used[node.slotIndex()] = true; }); int slot = 0; while (slot < 25 && used[slot]) slot++; if (slot >= 25) return;
        var definition = net.monacraft.spellforge.catalog.FragmentCatalog.defaults().get(id);
        boolean requiresExec = definition.port("exec_in") != null;
        var source = requiresExec ? nodes.stream().filter(node -> net.monacraft.spellforge.catalog.FragmentCatalog.defaults().get(node.fragmentId()).category()
                == net.monacraft.spellforge.model.SpellModel.Category.TRIGGER).findFirst().orElse(null) : null;
        if (requiresExec && (source == null || edges.size() >= 64)) return;
        UUID added = UUID.randomUUID();
        nodes.add(new net.monacraft.spellforge.model.SpellModel.CircuitNode(added, slot, UUID.randomUUID(), id, 1, Map.of(), slot % 5, slot / 5));
        if (requiresExec) edges.add(new net.monacraft.spellforge.model.SpellModel.CircuitEdge(UUID.randomUUID(), source.nodeId(), "exec_out", added, "exec_in"));
    }
    private void inspectNearby(Player player) {
        List<org.bukkit.entity.LivingEntity> nearby = player.getNearbyEntities(16, 8, 16).stream().filter(org.bukkit.entity.LivingEntity.class::isInstance).map(org.bukkit.entity.LivingEntity.class::cast).filter(entity -> entity != player).sorted(java.util.Comparator.comparingDouble(entity -> entity.getLocation().distanceSquared(player.getLocation()))).limit(5).toList();
        if (nearby.isEmpty()) { player.sendMessage(Component.text("16ブロック以内に観測対象がいません", NamedTextColor.YELLOW)); return; }
        player.sendMessage(Component.text("周辺観測（最大5体）", NamedTextColor.AQUA));
        for (var entity : nearby) { var health = entity.getHealth(); var max = entity.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH); player.sendMessage(Component.text(entity.getName() + " — HP " + String.format(Locale.ROOT, "%.1f", health) + "/" + (max == null ? "?" : String.format(Locale.ROOT, "%.1f", max.getValue())) + " — " + String.format(Locale.ROOT, "%.1f", Math.sqrt(entity.getLocation().distanceSquared(player.getLocation()))) + "m", NamedTextColor.GRAY)); }
    }

    private Data read(ItemStack item, Player player) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        var pdc = item.getItemMeta().getPersistentDataContainer(); String kindRaw = pdc.get(kindKey, PersistentDataType.STRING);
        String ownerRaw = pdc.get(ownerKey, PersistentDataType.STRING), instance = pdc.get(instanceKey, PersistentDataType.STRING), slotsRaw = pdc.get(slotsKey, PersistentDataType.STRING), sig = pdc.get(signatureKey, PersistentDataType.STRING);
        Integer stage = pdc.get(stageKey, PersistentDataType.INTEGER), casts = pdc.get(castsKey, PersistentDataType.INTEGER), stored = pdc.get(storedManaKey, PersistentDataType.INTEGER);
        String element = pdc.get(elementKey, PersistentDataType.STRING);
        if (kindRaw == null || ownerRaw == null || instance == null || slotsRaw == null || sig == null || stage == null || casts == null || stored == null || element == null) return null;
        try {
            Kind kind = Kind.parse(kindRaw); UUID owner = UUID.fromString(ownerRaw); if (!owner.equals(player.getUniqueId())) return null;
            List<String> slots = slotsRaw.isBlank() ? new ArrayList<>() : new ArrayList<>(List.of(slotsRaw.split(",")));
            if (stage < 1 || stage > 5 || stored < 0 || stored > stoneCapacity(stage) || !ELEMENTS.contains(element) || slots.size() > capacity(kind, stage) || !integrity.verifyPayload(sig, "spell-equipment-v2", SCHEMA, kind, owner, instance, slotsRaw, stage, casts, stored, element)) return null;
            if(database!=null&&!database.ownsEquipment(instance,owner))return null;
            return new Data(kind, owner, instance, slots, stage, casts, stored, element);
        } catch (RuntimeException ignored) { return null; }
    }

    private void write(ItemStack item, Kind kind, UUID owner, String instance, List<String> slots, int stage, int casts, int stored, String element) {
        String slotsRaw = String.join(",", slots); ItemMeta meta = item.getItemMeta(); var pdc = meta.getPersistentDataContainer();
        pdc.set(kindKey, PersistentDataType.STRING, kind.name()); pdc.set(ownerKey, PersistentDataType.STRING, owner.toString()); pdc.set(instanceKey, PersistentDataType.STRING, instance);
        pdc.set(slotsKey, PersistentDataType.STRING, slotsRaw); pdc.set(stageKey, PersistentDataType.INTEGER, stage); pdc.set(castsKey, PersistentDataType.INTEGER, casts);
        pdc.set(storedManaKey, PersistentDataType.INTEGER, stored); pdc.set(elementKey, PersistentDataType.STRING, element);
        pdc.set(signatureKey, PersistentDataType.STRING, signature(kind, owner, instance, slotsRaw, stage, casts, stored, element));
        meta.displayName(Component.text(kind == Kind.PHILOSOPHERS_STONE ? stageName(stage) : kind.display, NamedTextColor.AQUA));
        var definition=net.monacraft.spellforge.equipment.EquipmentDefinitions.get(kind.name());
        List<Component> lore = new ArrayList<>();lore.add(Component.text(definition.name()+" / "+definition.role(),NamedTextColor.AQUA));
        String controls=switch(kind){case STAFF->"右長押し: 充填 / 離す: 発動";case GRIMOIRE->"右: 選択術式 / Shift+右: 選択・連携";case ORB,TOTEM,RITUAL_TABLET,TALISMAN->"右: 追従・設置 / 左: 回収";case RING,AMULET->"オフハンドか魔導装備枠で条件発動";case SHIELD,MIRROR->"正面防御成功時に反応";case BOOTS,HELMET,CHESTPLATE,LEGGINGS->"装着中に設定条件で自動発動";case BRACELET->"左: 位置記録 / 右: 安全な場所へ帰還";case BOW->"発射・着弾ごとに登録術式を発動";case DAGGER,SCYTHE,GAUNTLET->"近接命中: 術式連動 / 右: 魔術";default->"右: 選択術式 / 左: 術式切替";};lore.add(Component.text(controls,NamedTextColor.GRAY));lore.add(Component.text("Shift+右 /magicequip: 装備設定",NamedTextColor.YELLOW));lore.add(Component.text("魔石枠: "+definition.stones()+" / 条件: "+String.join(",",definition.triggers()),NamedTextColor.DARK_AQUA));
        lore.add(Component.text("術式枠: " + slots.size() + " / " + capacity(kind, stage), NamedTextColor.DARK_AQUA));
        if (kind == Kind.PHILOSOPHERS_STONE) { lore.add(Component.text("成長: " + casts + " 回発動", NamedTextColor.LIGHT_PURPLE)); lore.add(Component.text("蓄積MP: " + stored + "/" + stoneCapacity(stage) + " | 属性: " + element, NamedTextColor.GOLD)); }
        for (int i = 0; i < slots.size(); i++) { String[] part = slots.get(i).split("@", 2); try { Circuit circuit = circuits.getCircuit(UUID.fromString(part[0])).orElse(null); if (circuit != null) lore.add(Component.text((i + 1) + ". " + circuit.name(), NamedTextColor.GRAY)); } catch (RuntimeException ignored) { } }
        if(net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED){
            lore.clear();lore.add(Component.text("旧魔術装備（機能廃止・記録保持）",NamedTextColor.GRAY));
            lore.add(Component.text("登録術式: "+slots.size()+" / 蓄積MP: "+stored,NamedTextColor.AQUA));
            lore.add(Component.text("確認・MP回収: /msf equipmentrecover",NamedTextColor.GRAY));
        }
        meta.lore(lore); item.setItemMeta(meta);
    }

    private String signature(Kind kind, UUID owner, String instance, String slots, int stage, int casts, int stored, String element) { return integrity.signPayload("spell-equipment-v2", SCHEMA, kind, owner, instance, slots, stage, casts, stored, element); }
    private String circuitName(String entry) { try { return circuits.getCircuit(UUID.fromString(entry.split("@", 2)[0])).map(Circuit::name).orElse("不明な術式"); } catch (RuntimeException ignored) { return "不明な術式"; } }
    private static int capacity(Kind kind, int stage) { return net.monacraft.spellforge.equipment.EquipmentDefinitions.circuits(kind.name(),stage); }
    private static int stoneCapacity(int stage) { return Math.min(5000, Math.max(0, stage) * 1000); }
    private static int grownStage(int current, int stored) { int stage = current; while (stage < 5 && stored >= stage * 1000) stage++; return stage; }
    private static String nextElement(String current) { int index = ELEMENTS.indexOf(current); return ELEMENTS.get((index + 1) % ELEMENTS.size()); }
    private static String stageName(int stage) { return switch (stage) { case 1 -> "Raw Philosopher's Stone"; case 2 -> "Refined Philosopher's Stone"; case 3 -> "Awakened Philosopher's Stone"; case 4 -> "True Philosopher's Stone"; default -> "Perfect Philosopher's Stone"; }; }
    private static ItemStack info(Kind kind, int used, int capacity, int stage) { ItemStack item = new ItemStack(Material.NETHER_STAR); ItemMeta meta = item.getItemMeta(); meta.displayName(Component.text(kind.display + " — " + used + "/" + capacity, NamedTextColor.AQUA)); meta.lore(List.of(Component.text("Stage " + stage, NamedTextColor.GRAY), Component.text("発動コストと実行制限は通常の魔術設定に従います", NamedTextColor.DARK_GRAY))); item.setItemMeta(meta); return item; }
    private record Data(Kind kind, UUID owner, String instance, List<String> slots, int stage, int casts, int storedMana, String element) {}
    private record TalismanMark(UUID owner, Location location, String entry, long expiresAt) {}
    private static final class Picker implements InventoryHolder { final UUID owner; final String instance; final int slot; final int page; Inventory inventory; Picker(UUID owner, String instance, int slot, int page) { this.owner = owner; this.instance = instance; this.slot = slot; this.page = page; } @Override public Inventory getInventory() { return inventory; } }
    private static final class StoneHolder implements InventoryHolder { final UUID owner; final String instance; Inventory inventory; StoneHolder(UUID owner, String instance) { this.owner = owner; this.instance = instance; } @Override public Inventory getInventory() { return inventory; } }
    private static final class AlchemyHolder implements InventoryHolder { final UUID owner; Inventory inventory; AlchemyHolder(UUID owner) { this.owner = owner; } @Override public Inventory getInventory() { return inventory; } }
    private record BowCast(UUID owner, String entry) {}
    private record PlacedFocus(UUID owner, String instance, Kind kind, Location location, String entry, long expiresAt) {}
}
