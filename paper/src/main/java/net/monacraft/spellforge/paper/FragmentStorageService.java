package net.monacraft.spellforge.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.api.FragmentService;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Converts a signed physical fragment into an owner-bound database entry. */
final class FragmentStorageService implements Listener {
  private final DefaultFragmentService fragments;
  private final SpellDatabase database;

  FragmentStorageService(DefaultFragmentService fragments, SpellDatabase database) {
    this.fragments = fragments;
    this.database = database;
  }

  private java.util.function.Predicate<org.bukkit.entity.Player> bedrock = p -> false;

  void bedrock(java.util.function.Predicate<org.bukkit.entity.Player> predicate) {
    bedrock = predicate;
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onInteract(PlayerInteractEvent event) {
    if (event.getHand() == null) return;
    if (event.getAction() != Action.RIGHT_CLICK_AIR
        && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
    if (fragments.instanceIdUnchecked(event.getItem()) == null) return;
    event.setCancelled(true);
    register(event.getPlayer(), event.getHand(), false);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onTap(org.bukkit.event.player.PlayerAnimationEvent event) {
    if (event.getAnimationType() != org.bukkit.event.player.PlayerAnimationType.ARM_SWING
        || !bedrock.test(event.getPlayer())) return;
    register(event.getPlayer(), EquipmentSlot.HAND, false);
  }

  boolean register(org.bukkit.entity.Player player, EquipmentSlot hand, boolean reportEmpty) {
    ItemStack held =
        hand == EquipmentSlot.OFF_HAND
            ? player.getInventory().getItemInOffHand()
            : player.getInventory().getItemInMainHand();
    if (fragments.instanceIdUnchecked(held) == null) {
      if (reportEmpty)
        player.sendMessage(Component.text("登録する魔術欠片を手に持ってください", NamedTextColor.YELLOW));
      return false;
    }
    FragmentService.ValidationResult validation = fragments.validateItem(held, player);
    if (!validation.valid()) {
      String why =
          switch (validation.reason()) {
            case "OWNER_MISMATCH" -> "この欠片は別プレイヤーの所持品です";
            case "SIGNATURE_INVALID" -> "欠片の署名が一致しません。運営へ連絡してください";
            case "NOT_IN_ISSUANCE_LEDGER" -> "欠片は既に保管・封入済み、または失効しています";
            default -> "欠片を確認できません（" + validation.reason() + "）";
          };
      player.sendMessage(Component.text(why, NamedTextColor.RED));
      return false;
    }
    var result = database.storeFragment(validation.instance());
    if (!result.stored()) {
      player.sendMessage(
          Component.text(
              result.code().equals("LIMIT")
                  ? "この種類の欠片は保管上限255個です"
                  : "この欠片は既に保管・封入済みです。所持ノードを確認してください",
              NamedTextColor.RED));
      return false;
    }
    // Only the server's signed, validated hand item is removed after the ledger commits.
    if (held.getAmount() <= 1) held = new ItemStack(Material.AIR);
    else held.setAmount(held.getAmount() - 1);
    if (hand == EquipmentSlot.OFF_HAND) player.getInventory().setItemInOffHand(held);
    else player.getInventory().setItemInMainHand(held);
    player.updateInventory();
    player.sendActionBar(
        Component.text(
            validation.instance().fragmentId() + " を所持ノードへ格納しました（" + result.count() + "/255）",
            NamedTextColor.AQUA));
    player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, .8f, 1.4f);
    return true;
  }
}
