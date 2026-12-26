package net.monacraft.spellforge.paper;

import java.util.*;
import net.monacraft.spellforge.equipment.*;
import net.monacraft.spellforge.equipment.EquipmentDefinitions.Stone;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import org.bukkit.entity.Player;

/** Signed inventory references; a cast reserves every participating stone until settlement. */
final class EquipmentSocketService {
  private final SpellDatabase database;
  private final NeutralMagicStoneService stones;
  private final ManaService mana;

  EquipmentSocketService(
      SpellDatabase database, NeutralMagicStoneService stones, ManaService mana) {
    this.database = database;
    this.stones = stones;
    this.mana = mana;
  }

  static Stone family(NeutralMagicStoneService.StoneKind kind) {
    return switch (kind) {
      case MANA -> Stone.MANA;
      case SPELL, CHARGED, BLANK -> Stone.SPELL;
      case CIRCUIT, SEAL -> Stone.SEAL;
      case REACTIVE -> Stone.REACTIVE;
      case UNSTABLE, AMPLIFIER -> Stone.AMPLIFIER;
      case ANCHOR -> Stone.ANCHOR;
      case RESONANCE -> Stone.RESONANCE;
      case MAINTENANCE -> Stone.MAINTENANCE;
    };
  }

  List<NeutralMagicStoneService.OwnedStone> available(Player player) {
    return stones.ownedStones(player);
  }

  List<NeutralMagicStoneService.OwnedStone> linked(
      Player player, SpellEquipmentService.OwnedEquipment gear, EquipmentSettings profile) {
    List<NeutralMagicStoneService.OwnedStone> result = new ArrayList<>();
    var definition = EquipmentDefinitions.get(gear.kind());
    Map<String, NeutralMagicStoneService.OwnedStone> inventory = new HashMap<>();
    for (var stone : available(player)) inventory.put(stone.instance().toString(), stone);
    for (int i = 0; i < definition.stones(); i++) {
      var stone = inventory.get(profile.text("stone." + i, ""));
      if (stone != null
          && definition.compatible().contains(family(stone.kind()))
          && result.stream().noneMatch(s -> s.instance().equals(stone.instance())))
        result.add(stone);
    }
    return result;
  }

  MagicEquipmentState attach(
      Player player,
      MagicEquipmentState state,
      SpellEquipmentService.OwnedEquipment gear,
      int slot,
      String value) {
    var definition = EquipmentDefinitions.get(gear.kind());
    if (slot < 0 || slot >= definition.stones()) throw new IllegalArgumentException("魔石枠を超えています");
    if (!value.isBlank()) {
      var stone = stones.ownedStone(player, UUID.fromString(value));
      if (stone == null || !definition.compatible().contains(family(stone.kind())))
        throw new IllegalArgumentException("所持中の対応魔石を選択してください");
      if (family(stone.kind()) == Stone.SEAL
          && gear.kind().equals("PHILOSOPHERS_STONE")
          && gear.stage() < 2) throw new IllegalArgumentException("保存機能は段階IIからです");
      for (var entry : state.settings().entrySet())
        for (var setting : entry.getValue().values().entrySet())
          if (setting.getKey().startsWith("stone.")
              && setting.getValue().equals(value)
              && (!entry.getKey().equals(gear.instance())
                  || !setting.getKey().equals("stone." + slot)))
            throw new IllegalArgumentException("この魔石は別の枠で使用中です。先に解除してください");
    }
    return state.configure(
        gear.instance(), state.profile(gear.instance()).with("stone." + slot, value));
  }

  void recordAnchor(
      Player player, SpellEquipmentService.OwnedEquipment gear, EquipmentSettings settings) {
    var stone =
        linked(player, gear, settings).stream()
            .filter(s -> family(s.kind()) == Stone.ANCHOR)
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("帰還石を装着してください"));
    stones.setAnchor(player, stone.instance(), player.getLocation());
  }

  double energy(Player player, String instance) {
    return database.equipmentEnergy(player.getUniqueId(), instance);
  }

  void charge(Player player, SpellEquipmentService.OwnedEquipment gear, EquipmentSettings profile) {
    if (!Set.of("TOTEM", "ORB", "RITUAL_TABLET", "SPELLCASTER").contains(gear.kind()))
      throw new IllegalArgumentException("この装備は蓄積式に対応していません");
    double capacity = profile.number("buffer", 1000),
        amount = Math.min(100, capacity - energy(player, gear.instance()));
    if (amount <= 0 || !mana.consume(player, amount))
      throw new IllegalArgumentException("容量かMPが不足しています");
    try {
      if (!database.adjustEquipmentEnergy(player.getUniqueId(), gear.instance(), amount, capacity))
        throw new IllegalStateException("蓄積量が変わりました");
    } catch (RuntimeException error) {
      mana.refund(player, amount);
      throw error;
    }
  }

  void alchemy(Player player, SpellEquipmentService.OwnedEquipment source, String kindName) {
    if (!source.kind().equals("PHILOSOPHERS_STONE") || source.stage() < 2)
      throw new IllegalArgumentException("魔石錬成は段階IIからです");
    NeutralMagicStoneService.StoneKind kind;
    try {
      kind = NeutralMagicStoneService.StoneKind.valueOf(kindName);
    } catch (RuntimeException error) {
      throw new IllegalArgumentException("魔石種別が不正です");
    }
    if (player.getInventory().firstEmpty() < 0
        || !player
            .getInventory()
            .containsAtLeast(
                new org.bukkit.inventory.ItemStack(org.bukkit.Material.AMETHYST_SHARD), 8)
        || !player
            .getInventory()
            .containsAtLeast(
                new org.bukkit.inventory.ItemStack(org.bukkit.Material.LAPIS_LAZULI), 4))
      throw new IllegalArgumentException("空き枠、アメジストの欠片×8、ラピスラズリ×4、100MPが必要です");
    if (!mana.consume(player, 100)) throw new IllegalArgumentException("予約分を除くMPが不足しています");
    List<org.bukkit.inventory.ItemStack> output;
    try {
      output = stones.createItems(player, 1, kind, "philosopher:" + source.instance());
    } catch (RuntimeException error) {
      mana.refund(player, 100);
      throw error;
    }
    player
        .getInventory()
        .removeItem(
            new org.bukkit.inventory.ItemStack(org.bukkit.Material.AMETHYST_SHARD, 8),
            new org.bukkit.inventory.ItemStack(org.bukkit.Material.LAPIS_LAZULI, 4));
    for (var item : output) player.getInventory().addItem(item);
  }

  Plan plan(
      Player player,
      SpellEquipmentService.OwnedEquipment gear,
      EquipmentSettings profile,
      boolean emergency,
      boolean buffered) {
    return new Plan(player, gear, profile, emergency, buffered);
  }

  final class Plan implements EquipmentFunding, AutoCloseable {
    private final Player player;
    private final String gear;
    private final UUID token = UUID.randomUUID();
    private final List<NeutralMagicStoneService.OwnedStone> linked;
    private final Map<UUID, Integer> used = new LinkedHashMap<>();
    private final double initialEnergy, reserve;
    private final boolean emergency, buffered;
    private double remainingEnergy, nativePaid, externalPaid, totalPaid;
    private boolean committed, closed;

    Plan(
        Player player,
        SpellEquipmentService.OwnedEquipment item,
        EquipmentSettings profile,
        boolean emergency,
        boolean buffered) {
      this.player = player;
      this.gear = item.instance();
      this.emergency = emergency;
      this.buffered = buffered;
      reserve = profile.number("reserve", 0);
      linked = EquipmentSocketService.this.linked(player, item, profile);
      initialEnergy = energy(player, gear);
      remainingEnergy = initialEnergy;
      if (!database.reserveSocketStones(
          player.getUniqueId(),
          token,
          linked.stream()
              .map(s -> new SpellDatabase.SocketReservation(s.instance(), s.uses()))
              .toList())) throw new IllegalStateException("魔石は他の発動で使用中です");
    }

    Circuit fallbackCircuit() {
      return linked.stream()
          .filter(s -> Set.of(Stone.SPELL, Stone.SEAL, Stone.REACTIVE).contains(family(s.kind())))
          .map(NeutralMagicStoneService.OwnedStone::circuit)
          .filter(Objects::nonNull)
          .filter(c -> c.ownerId().equals(player.getUniqueId()))
          .findFirst()
          .orElse(null);
    }

    org.bukkit.Location anchorLocation() {
      return linked.stream()
          .filter(s -> family(s.kind()) == Stone.ANCHOR)
          .map(stones::recordedAnchor)
          .filter(Objects::nonNull)
          .findFirst()
          .orElse(null);
    }

    Circuit reactiveCircuit() {
      return linked.stream()
          .filter(s -> family(s.kind()) == Stone.REACTIVE)
          .map(NeutralMagicStoneService.OwnedStone::circuit)
          .filter(Objects::nonNull)
          .filter(c -> c.ownerId().equals(player.getUniqueId()))
          .findFirst()
          .orElse(null);
    }

    boolean has(Stone family) {
      return linked.stream().anyMatch(s -> family(s.kind()) == family);
    }

    double power() {
      return has(Stone.AMPLIFIER) ? 1.25 : 1;
    }

    double manaMultiplier() {
      return has(Stone.AMPLIFIER) ? 1.15 : 1;
    }

    void useFamily(Stone target) {
      linked.stream()
          .filter(s -> family(s.kind()) == target)
          .findFirst()
          .ifPresent(s -> used.merge(s.instance(), 1, Math::max));
    }

    void consumeEffects(boolean fallback) {
      useFamily(Stone.AMPLIFIER);
      useFamily(Stone.RESONANCE);
      if (fallback) {
        var source =
            linked.stream()
                .filter(s ->
                    Set.of(Stone.SPELL, Stone.SEAL, Stone.REACTIVE).contains(family(s.kind()))
                        && s.circuit() != null
                        && s.circuit().ownerId().equals(player.getUniqueId()))
                .findFirst()
                .orElse(null);
        if (source != null) used.merge(source.instance(), 1, Math::max);
      }
    }

    @Override
    public boolean debit(double amount) {
      if (closed || !Double.isFinite(amount) || amount < 0) return false;
      double availableNative =
          buffered ? 0 : Math.max(0, mana.current(player) - (emergency ? 0 : Math.max(reserve, 0)));
      double nativePart = Math.min(amount, availableNative), external = amount - nativePart;
      int chargeCount =
          linked.stream()
              .filter(s -> family(s.kind()) == Stone.MANA)
              .mapToInt(s -> s.uses() - used.getOrDefault(s.instance(), 0))
              .sum();
      if (external > remainingEnergy + (buffered ? 0 : chargeCount * 100.0) + 1e-6) return false;
      if (nativePart > 0 && !mana.consume(player, nativePart, emergency, reserve)) return false;
      while (remainingEnergy + 1e-6 < external) {
        var stone =
            linked.stream()
                .filter(s ->
                    family(s.kind()) == Stone.MANA && s.uses() > used.getOrDefault(s.instance(), 0))
                .findFirst()
                .orElseThrow();
        used.merge(stone.instance(), 1, Integer::sum);
        remainingEnergy += 100;
      }
      remainingEnergy = Math.max(0, remainingEnergy - external);
      nativePaid += nativePart;
      externalPaid += external;
      totalPaid += amount;
      return true;
    }

    @Override
    public void refund(double amount) {
      double refund = Math.min(Math.max(0, amount), totalPaid);
      double nativeRefund = Math.min(nativePaid, refund);
      mana.refund(player, nativeRefund);
      nativePaid -= nativeRefund;
      double externalRefund = refund - nativeRefund;
      externalPaid = Math.max(0, externalPaid - externalRefund);
      totalPaid -= refund;
      if (committed)
        database.adjustEquipmentEnergy(player.getUniqueId(), gear, externalRefund, 1000000);
      else remainingEnergy += externalRefund;
    }

    @Override
    public double paid() {
      return totalPaid;
    }

    void commit() {
      if (closed) throw new IllegalStateException("発動の予約は終了しています");
      database.settleSocketStones(
          player.getUniqueId(), token, used, gear, initialEnergy, remainingEnergy);
      committed = true;
      closed = true;
      for (var stone : linked) stones.refreshSocketStone(player, stone);
    }

    @Override
    public void close() {
      if (closed) return;
      // Uncommitted charges never leave the ledger. Return only the native MP actually debited.
      mana.refund(player, nativePaid);
      nativePaid = 0;
      totalPaid = 0;
      database.releaseSocketStones(player.getUniqueId(), token);
      closed = true;
    }
  }
}
