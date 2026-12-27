package net.monacraft.spellforge.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Signed, transferable, five-use bearer container for a snapshot of one saved spell. */
final class NeutralMagicStoneService implements Listener {
    private static final int SCHEMA = 1;
    private static final int MAX_USES = 5;
    private EquipmentRuntime equipmentRuntime;
    void equipmentRuntime(EquipmentRuntime value){equipmentRuntime=value;}
    enum StoneKind { SPELL(1), CHARGED(5), MANA(10), CIRCUIT(20), REACTIVE(3), UNSTABLE(3), BLANK(1), ANCHOR(5), AMPLIFIER(10), RESONANCE(10), MAINTENANCE(20), SEAL(20); final int uses; StoneKind(int uses) { this.uses = uses; } }
    private static final String TYPE = "NEUTRAL_MAGIC_STONE";
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final CircuitService circuits;
    private final DefaultSpellService spells;
    private final SpellDatabase database;
    private final IntegrityService integrity;
    private final ManaService mana;
    private final NamespacedKey typeKey;
    private final NamespacedKey schemaKey;
    private final NamespacedKey instanceKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey circuitKey;
    private final NamespacedKey revisionKey;
    private final NamespacedKey usesKey;
    private final NamespacedKey issuedAtKey;
    private final NamespacedKey integrityKey;
    private final NamespacedKey anchorKey;
    private final Map<UUID, Long> debounce = new ConcurrentHashMap<>();

    NeutralMagicStoneService(Plugin plugin, CircuitService circuits, DefaultSpellService spells,
                             SpellDatabase database, IntegrityService integrity, ManaService mana) {
        this.circuits = circuits;
        this.spells = spells;
        this.database = database;
        this.integrity = integrity;
        this.mana = mana;
        typeKey = new NamespacedKey(plugin, "stone_type");
        schemaKey = new NamespacedKey(plugin, "stone_schema");
        instanceKey = new NamespacedKey(plugin, "stone_instance");
        ownerKey = new NamespacedKey(plugin, "stone_owner");
        circuitKey = new NamespacedKey(plugin, "stone_circuit");
        revisionKey = new NamespacedKey(plugin, "stone_revision");
        usesKey = new NamespacedKey(plugin, "stone_uses");
        issuedAtKey = new NamespacedKey(plugin, "stone_issued_at");
        integrityKey = new NamespacedKey(plugin, "stone_integrity");
        anchorKey = new NamespacedKey(plugin, "stone_anchor");
    }

    record OwnedStone(UUID instance,StoneKind kind,int uses,Circuit circuit,String name,ItemStack item,String anchor){}
    List<OwnedStone> ownedStones(Player player){List<OwnedStone> result=new ArrayList<>();Map<UUID,Integer> copies=new java.util.HashMap<>();for(ItemStack item:player.getInventory().getContents()){if(item==null||item.getAmount()!=1||!isStone(item))continue;try{Validation v=validate(item,player);if(!v.valid)continue;UUID id=v.record.instanceId();copies.merge(id,1,Integer::sum);result.add(new OwnedStone(id,v.kind,v.record.usesRemaining(),v.record.circuit(),v.kind.name(),item,anchorValue(item)));}catch(RuntimeException ignored){}}return result.stream().filter(s->copies.get(s.instance)==1).toList();}
    OwnedStone ownedStone(Player player,UUID instance){return ownedStones(player).stream().filter(s->s.instance.equals(instance)).findFirst().orElse(null);}
    void refreshSocketStone(Player player,OwnedStone trusted){UUID instance=trusted.instance();for(int slot=0;slot<player.getInventory().getSize();slot++){ItemStack item=player.getInventory().getItem(slot);if(item==null||item.getAmount()!=1||!item.hasItemMeta()||!instance.toString().equals(item.getItemMeta().getPersistentDataContainer().get(instanceKey,PersistentDataType.STRING)))continue;SpellDatabase.NeutralStoneRecord record=database.neutralStone(instance).orElse(null);if(record==null||!record.ownerId().equals(player.getUniqueId()))return;if(record.usesRemaining()<=0)player.getInventory().setItem(slot,null);else{applyAppearance(item,record,trusted.kind().name(),trusted.anchor());player.getInventory().setItem(slot,item);}return;}}

    List<ItemStack> createItems(Player owner, int amount, String issuer) {
        return createItems(owner, amount, StoneKind.CHARGED, issuer);
    }
    List<ItemStack> createItems(Player owner, int amount, StoneKind kind, String issuer) {
        if(java.util.Set.of(StoneKind.AMPLIFIER,StoneKind.RESONANCE,StoneKind.MAINTENANCE).contains(kind))throw new IllegalArgumentException("装備専用魔石は魔術装備とともに廃止されました");
        if (amount < 1 || amount > 64) throw new IllegalArgumentException("Amount must be 1..64");
        List<ItemStack> result = new ArrayList<>(amount);
        for (int index = 0; index < amount; index++) {
            UUID instance = UUID.randomUUID();
            long issuedAt = System.currentTimeMillis();
            String source = Objects.requireNonNullElse(issuer, "api");
            database.registerNeutralStone(instance, owner.getUniqueId(), kind.uses, "kind:" + kind.name() + ";" + source, issuedAt);
            SpellDatabase.NeutralStoneRecord record = database.neutralStone(instance).orElseThrow();
            ItemStack item = new ItemStack(Material.ECHO_SHARD);
            applyAppearance(item, record, kind.name(), "");
            result.add(item);
        }
        return result;
    }

    void openHeld(Player player) {
        Validation validation = validate(player.getInventory().getItemInMainHand(), player);
        if (!validation.stone) {
            player.sendMessage(Component.text("無属性の魔石をメインハンドに持ってください", NamedTextColor.RED));
            return;
        }
        if (!validation.valid) {
            player.sendMessage(Component.text("この魔石は不正・複製済み・古い状態のため使用できません", NamedTextColor.RED));
            return;
        }
        if (validation.record.circuit() != null) {
            player.sendMessage(Component.text("この魔石には「" + validation.record.circuit().name() + "」が封入済みです", NamedTextColor.AQUA));
            return;
        }
        openPicker(player, validation.record.instanceId(), 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getPlayer().getInventory().getItemInMainHand();
        if (!isStone(item)) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        if (now - debounce.getOrDefault(player.getUniqueId(), 0L) < 250L) return;
        debounce.put(player.getUniqueId(), now);
        Validation validation = validate(item, player);
        if (!validation.valid) {
            player.sendMessage(Component.text("この魔石は不正・複製済み・古い状態のため使用できません", NamedTextColor.RED));
            return;
        }
        if(java.util.Set.of(StoneKind.AMPLIFIER,StoneKind.RESONANCE,StoneKind.MAINTENANCE).contains(validation.kind)){player.sendMessage(Component.text("装備専用魔石は廃止されました。既存のアイテム・記録は保持されています",NamedTextColor.AQUA));return;}
        if (validation.record.circuit() == null && validation.kind != StoneKind.MANA && validation.kind != StoneKind.ANCHOR) {
            openPicker(player, validation.record.instanceId(), 0);
            return;
        }
        if (validation.kind == StoneKind.MANA) {
            int restored = (int)Math.min(100, Math.floor(mana.capacity(player) - mana.current(player)));
            if (restored <= 0) { player.sendMessage(Component.text("MPが満タンです", NamedTextColor.YELLOW)); return; }
            if (consume(player, item, validation, "マナストーンを消費して" + restored + " MPを補充しました", false)) mana.restore(player, restored); return;
        }
        if (validation.kind == StoneKind.ANCHOR) { anchor(player, item, validation); return; }
        double unstableCost = validation.kind == StoneKind.UNSTABLE ? 1.5 : 1.0;
        var result = spells.castEmbedded(player, validation.record.circuit(), "MANUAL", unstableCost);
        if (!result.accepted()) {
            player.sendMessage(Component.text(result.message(), NamedTextColor.RED));
            return;
        }
        if (!database.consumeNeutralStone(validation.record.instanceId(), player.getUniqueId(), validation.record.usesRemaining())) {
            player.sendMessage(Component.text("魔石の使用回数を更新できませんでした", NamedTextColor.RED));
            return;
        }
        int remaining = validation.record.usesRemaining() - 1;
        if (remaining <= 0) {
            player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            player.sendMessage(Component.text(validation.kind.name() + " は力を使い果たし、消滅しました", NamedTextColor.GRAY));
            player.getWorld().spawnParticle(Particle.ENCHANT, player.getLocation().add(0, 1, 0), 24, 0.35, 0.45, 0.35, 0.05);
        } else {
            SpellDatabase.NeutralStoneRecord updated = database.neutralStone(validation.record.instanceId()).orElseThrow();
            applyAppearance(item, updated, validation.kind.name(), anchorValue(item));
            player.getInventory().setItemInMainHand(item);
            player.sendMessage(Component.text("魔石の残り使用回数: " + remaining + "/" + validation.kind.uses, NamedTextColor.AQUA));
        }
        if (validation.kind == StoneKind.UNSTABLE && player.getHealth() > 2) player.damage(2.0);
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.25f);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof PickerHolder holder)
                || !(event.getWhoClicked() instanceof Player player)) return;
        event.setCancelled(true);
        if (!holder.owner.equals(player.getUniqueId())) return;
        int raw = event.getRawSlot();
        if (raw == 45) { openPicker(player, holder.stoneId, holder.page - 1); return; }
        if (raw == 49) { openPicker(player, holder.stoneId, holder.page); return; }
        if (raw == 53) { openPicker(player, holder.stoneId, holder.page + 1); return; }
        if (raw < 0 || raw >= 45) return;
        List<Circuit> saved = circuits.getCircuits(player.getUniqueId());
        int index = holder.page * 45 + raw;
        if (index >= saved.size()) return;
        Validation held = validate(player.getInventory().getItemInMainHand(), player);
        if (!held.valid || !held.record.instanceId().equals(holder.stoneId) || held.record.circuit() != null) {
            player.closeInventory();
            player.sendMessage(Component.text("未封入の魔石をメインハンドに持ち続けてください", NamedTextColor.RED));
            return;
        }
        Circuit selected = saved.get(index);
        if (!database.bindNeutralStone(holder.stoneId, player.getUniqueId(), selected)) {
            player.closeInventory();
            player.sendMessage(Component.text("魔術を封入できませんでした", NamedTextColor.RED));
            return;
        }
        SpellDatabase.NeutralStoneRecord updated = database.neutralStone(holder.stoneId).orElseThrow();
        ItemStack item = player.getInventory().getItemInMainHand();
        applyAppearance(item, updated, held.kind.name(), anchorValue(item));
        player.getInventory().setItemInMainHand(item);
        player.closeInventory();
        player.sendMessage(Component.text("「" + selected.name() + "」を無属性の魔石へ封入しました", NamedTextColor.GREEN));
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.0f, 1.1f);
    }

    private void openPicker(Player player, UUID stoneId, int requestedPage) {
        List<Circuit> saved = circuits.getCircuits(player.getUniqueId());
        if (saved.isEmpty()) {
            player.sendMessage(Component.text("先に /msf open で魔術を作成・保存してください", NamedTextColor.RED));
            return;
        }
        int pages = Math.max(1, (saved.size() + 44) / 45);
        int page = Math.max(0, Math.min(requestedPage, pages - 1));
        PickerHolder holder = new PickerHolder(player.getUniqueId(), stoneId, page);
        Inventory inventory = Bukkit.createInventory(holder, 54,
                Component.text("無属性の魔石 — 封入する魔術", NamedTextColor.BLUE));
        holder.inventory = inventory;
        for (int slot = 0; slot < 45; slot++) {
            int index = page * 45 + slot;
            if (index >= saved.size()) break;
            Circuit circuit = saved.get(index);
            inventory.setItem(slot, guiItem(Material.ENCHANTED_BOOK, circuit.name(), NamedTextColor.AQUA,
                    List.of("ノード: " + circuit.nodes().size() + "/25", "Revision: " + circuit.revision(), "クリックして封入")));
        }
        inventory.setItem(45, guiItem(Material.ARROW, "前のページ", NamedTextColor.YELLOW, List.of((page + 1) + " / " + pages)));
        inventory.setItem(49, guiItem(Material.COMPASS, "一覧を更新", NamedTextColor.AQUA, List.of("保存済み魔術を再読込")));
        inventory.setItem(53, guiItem(Material.ARROW, "次のページ", NamedTextColor.YELLOW, List.of((page + 1) + " / " + pages)));
        player.openInventory(inventory);
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void reactive(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return; ItemStack item = player.getInventory().getItemInOffHand(); Validation value = validate(item, player);
        if (!value.valid || value.kind != StoneKind.REACTIVE || value.record.circuit() == null) return;
        var result = spells.castEmbedded(player, value.record.circuit(), "DAMAGE_TAKEN"); if (result.accepted()) consume(player, item, value, "リアクティブストーンが反応しました", true);
    }

    private boolean consume(Player player, ItemStack item, Validation value, String message, boolean offhand) {
        if (!database.consumeNeutralStone(value.record.instanceId(), player.getUniqueId(), value.record.usesRemaining())) return false;
        int remaining = value.record.usesRemaining() - 1;
        if (remaining <= 0) { if (offhand) player.getInventory().setItemInOffHand(new ItemStack(Material.AIR)); else player.getInventory().setItemInMainHand(new ItemStack(Material.AIR)); }
        else { SpellDatabase.NeutralStoneRecord updated = database.neutralStone(value.record.instanceId()).orElse(null); if (updated != null) applyAppearance(item, updated, value.kind.name(), anchorValue(item)); if (offhand) player.getInventory().setItemInOffHand(item); else player.getInventory().setItemInMainHand(item); }
        player.sendMessage(Component.text(message + "（残り" + Math.max(0, remaining) + "回）", NamedTextColor.AQUA));
        return true;
    }

    private void anchor(Player player,ItemStack item,Validation value){
      String raw=anchorValue(item);if(raw.isBlank()){setAnchor(player,value.record.instanceId(),player.getLocation());player.sendMessage(Component.text("現在地を記録しました",NamedTextColor.AQUA));return;}
      OwnedStone stone=ownedStone(player,value.record.instanceId());org.bukkit.Location point=stone==null?null:recordedAnchor(stone);if(point==null||equipmentRuntime==null)return;point=equipmentRuntime.safeStoneReturn(player,point,256);if(point==null){player.sendMessage(Component.text("同じワールドの安全な帰還先が見つかりません",NamedTextColor.RED));return;}
      UUID token=UUID.randomUUID();if(!database.reserveSocketStones(player.getUniqueId(),token,List.of(new SpellDatabase.SocketReservation(stone.instance(),stone.uses()))))return;
      try{if(!player.teleport(point))return;database.settleSocketStones(player.getUniqueId(),token,java.util.Map.of(stone.instance(),1),UUID.randomUUID().toString(),null,null);refreshSocketStone(player,stone);}finally{database.releaseSocketStones(player.getUniqueId(),token);}
    }

    org.bukkit.Location recordedAnchor(OwnedStone stone){if(stone.kind()!=StoneKind.ANCHOR)return null;try{String[] p=stone.anchor().split(";",6);var world=Bukkit.getWorld(p[0]);return world==null?null:new org.bukkit.Location(world,Double.parseDouble(p[1]),Double.parseDouble(p[2]),Double.parseDouble(p[3]),Float.parseFloat(p[4]),Float.parseFloat(p[5]));}catch(RuntimeException error){return null;}}
    void setAnchor(Player player,UUID instance,org.bukkit.Location point){OwnedStone stone=ownedStone(player,instance);if(stone==null||stone.kind()!=StoneKind.ANCHOR)throw new IllegalArgumentException("帰還石を所持してください");var record=database.neutralStone(instance).orElseThrow();String value=point.getWorld().getName()+";"+point.getX()+";"+point.getY()+";"+point.getZ()+";"+point.getYaw()+";"+point.getPitch();applyAppearance(stone.item(),record,StoneKind.ANCHOR.name(),value);}
    private String anchorValue(ItemStack item) { if (item == null || !item.hasItemMeta()) return ""; return Objects.requireNonNullElse(item.getItemMeta().getPersistentDataContainer().get(anchorKey, PersistentDataType.STRING), ""); }

    boolean isStone(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        String value = item.getItemMeta().getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        if (TYPE.equals(value)) return true;
        try { StoneKind.valueOf(Objects.requireNonNullElse(value, "")); return true; } catch (IllegalArgumentException ignored) { return false; }
    }

    private Validation validate(ItemStack item, Player expectedOwner) {
        if (!isStone(item)) return new Validation(false, false, "NOT_STONE", null, null);
        var pdc = item.getItemMeta().getPersistentDataContainer();
        String typeRaw = pdc.get(typeKey, PersistentDataType.STRING);
        StoneKind kind = TYPE.equals(typeRaw) ? StoneKind.CHARGED : StoneKind.valueOf(typeRaw);
        String anchor = Objects.requireNonNullElse(pdc.get(anchorKey, PersistentDataType.STRING), "");
        Integer schema = pdc.get(schemaKey, PersistentDataType.INTEGER);
        String instanceRaw = pdc.get(instanceKey, PersistentDataType.STRING);
        String ownerRaw = pdc.get(ownerKey, PersistentDataType.STRING);
        String circuitRaw = pdc.get(circuitKey, PersistentDataType.STRING);
        Long revision = pdc.get(revisionKey, PersistentDataType.LONG);
        Integer uses = pdc.get(usesKey, PersistentDataType.INTEGER);
        Long issuedAt = pdc.get(issuedAtKey, PersistentDataType.LONG);
        String signature = pdc.get(integrityKey, PersistentDataType.STRING);
        if (schema == null || instanceRaw == null || ownerRaw == null || uses == null || issuedAt == null || signature == null) {
            return new Validation(true, false, "MISSING_DATA", null, kind);
        }
        try {
            UUID instance = UUID.fromString(instanceRaw);
            UUID owner = UUID.fromString(ownerRaw);
            String signedCircuit = Objects.requireNonNullElse(circuitRaw, "");
            long signedRevision = Objects.requireNonNullElse(revision, 0L);
            boolean signed = TYPE.equals(typeRaw)
                    ? integrity.verifyPayload(signature, "neutral-stone-v1", SCHEMA, instance, owner, signedCircuit, signedRevision, uses, issuedAt)
                    : integrity.verifyPayload(signature, "neutral-stone-v2", SCHEMA, kind, instance, owner, signedCircuit, signedRevision, uses, issuedAt, anchor);
            if(database.neutralStoneLocked(instance))return new Validation(true,false,"SOCKET_BUSY",null,kind);
            if (!signed) return new Validation(true, false, "SIGNATURE", null, kind);
            SpellDatabase.NeutralStoneRecord record = database.neutralStone(instance).orElse(null);
            if (record == null) {
                Circuit recoveredCircuit = null;
                if (!signedCircuit.isEmpty()) {
                    recoveredCircuit = circuits.getCircuit(UUID.fromString(signedCircuit))
                            .filter(value -> value.ownerId().equals(owner) && value.revision() == signedRevision).orElse(null);
                    if (recoveredCircuit == null) return new Validation(true, false, "CIRCUIT", null, kind);
                } else if (signedRevision != 0L) return new Validation(true, false, "CIRCUIT", null, kind);
                if (!database.recoverSignedNeutralStone(instance, owner, uses, issuedAt, recoveredCircuit)) {
                    return new Validation(true, false, "LEDGER", null, kind);
                }
                record = database.neutralStone(instance).orElse(null);
            }
            if (record == null || !record.ownerId().equals(owner) || record.usesRemaining() != uses || record.usesRemaining() < 1
                    || record.issuedAt() != issuedAt) return new Validation(true, false, "LEDGER", record, kind);
            String expectedCircuit = record.circuit() == null ? "" : record.circuit().circuitId().toString();
            long expectedRevision = record.circuit() == null ? 0L : record.circuit().revision();
            if (!Objects.equals(Objects.requireNonNullElse(circuitRaw, ""), expectedCircuit)
                    || Objects.requireNonNullElse(revision, 0L) != expectedRevision) return new Validation(true, false, "CIRCUIT", record, kind);
            if (expectedOwner != null && !record.ownerId().equals(expectedOwner.getUniqueId())) {
                if (!database.transferNeutralStone(instance, record.ownerId(), expectedOwner.getUniqueId(), uses)) {
                    return new Validation(true, false, "TRANSFER_CONFLICT", record, kind);
                }
                record = database.neutralStone(instance).orElse(null);
                if (record == null || !record.ownerId().equals(expectedOwner.getUniqueId())) {
                    return new Validation(true, false, "TRANSFER_FAILED", record, kind);
                }
                applyAppearance(item, record, kind.name(), anchor);
            }
            return new Validation(true, true, "OK", record, kind);
        } catch (RuntimeException error) { return new Validation(true, false, "MALFORMED", null, kind); }
    }

    private void applyAppearance(ItemStack item, SpellDatabase.NeutralStoneRecord record) { applyAppearance(item, record, kind(record).name(), anchorValue(item)); }
    private void applyAppearance(ItemStack item, SpellDatabase.NeutralStoneRecord record, String kindName, String anchor) {
        StoneKind kind = StoneKind.valueOf(kindName);
        item.setType(Material.ECHO_SHARD);
        item.setAmount(1);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(switch (kind) { case SPELL -> "Spell Stone"; case CHARGED -> "Charged Stone"; case MANA -> "Mana Stone"; case CIRCUIT -> "Circuit Stone"; case REACTIVE -> "Reactive Stone"; case UNSTABLE -> "Unstable Stone"; case BLANK -> "Blank Stone"; case ANCHOR -> "Anchor Stone"; case AMPLIFIER -> "増幅石"; case RESONANCE -> "共鳴石"; case MAINTENANCE -> "維持石"; case SEAL -> "封印石"; }, NamedTextColor.AQUA));
        List<Component> lore = new ArrayList<>();
        if (kind == StoneKind.MANA) {
            lore.add(LEGACY.deserialize("&7右クリックでMPを100回復（" + kind.uses + "回分）"));
        } else if (kind == StoneKind.ANCHOR) {
            lore.add(LEGACY.deserialize("&7右クリックで座標を記録し、再使用で転移"));
        } else if (record.circuit() == null) {
            lore.add(LEGACY.deserialize("&7自分で構築した魔術を一つ封入できる"));
            lore.add(LEGACY.deserialize("&b右クリック: &f封入する魔術を選択"));
        } else {
            lore.add(LEGACY.deserialize("&9封入魔術: &f" + record.circuit().name()));
            lore.add(LEGACY.deserialize("&7保存時Revision: &f" + record.circuit().revision()));
            lore.add(LEGACY.deserialize("&b右クリック: &f封入魔術を発動"));
        }
        lore.add(LEGACY.deserialize("&9残り使用回数: &f" + record.usesRemaining() + "&7/" + kind.uses));
        lore.add(LEGACY.deserialize("&8個体識別: " + record.instanceId().toString().substring(0, 8)));
        meta.lore(lore);
        meta.setEnchantmentGlintOverride(true);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        var pdc = meta.getPersistentDataContainer();
        pdc.set(typeKey, PersistentDataType.STRING, kind.name());
        pdc.set(schemaKey, PersistentDataType.INTEGER, SCHEMA);
        pdc.set(instanceKey, PersistentDataType.STRING, record.instanceId().toString());
        pdc.set(ownerKey, PersistentDataType.STRING, record.ownerId().toString());
        pdc.set(usesKey, PersistentDataType.INTEGER, record.usesRemaining());
        pdc.set(issuedAtKey, PersistentDataType.LONG, record.issuedAt());
        String circuit = record.circuit() == null ? "" : record.circuit().circuitId().toString();
        long revision = record.circuit() == null ? 0L : record.circuit().revision();
        if (circuit.isEmpty()) pdc.remove(circuitKey); else pdc.set(circuitKey, PersistentDataType.STRING, circuit);
        pdc.set(revisionKey, PersistentDataType.LONG, revision);
        if (anchor.isBlank()) pdc.remove(anchorKey); else pdc.set(anchorKey, PersistentDataType.STRING, anchor);
        pdc.set(integrityKey, PersistentDataType.STRING, integrity.signPayload("neutral-stone-v2", SCHEMA,
                kind, record.instanceId(), record.ownerId(), circuit, revision, record.usesRemaining(), record.issuedAt(), anchor));
        item.setItemMeta(meta);
    }

    private static ItemStack guiItem(Material material, String name, NamedTextColor color, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color));
        meta.lore(lore.stream().map(line -> Component.text(line, NamedTextColor.GRAY)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private StoneKind kind(SpellDatabase.NeutralStoneRecord record) { if (record == null) return StoneKind.CHARGED; String source = record.issuer(); if (source != null && source.startsWith("kind:")) try { return StoneKind.valueOf(source.substring(5).split(";", 2)[0]); } catch (RuntimeException ignored) { } return StoneKind.CHARGED; }
    private record Validation(boolean stone, boolean valid, String reason, SpellDatabase.NeutralStoneRecord record, StoneKind kind) { }
    private static final class PickerHolder implements InventoryHolder {
        final UUID owner;
        final UUID stoneId;
        final int page;
        Inventory inventory;
        PickerHolder(UUID owner, UUID stoneId, int page) { this.owner = owner; this.stoneId = stoneId; this.page = page; }
        @Override public Inventory getInventory() { return inventory; }
    }
}
