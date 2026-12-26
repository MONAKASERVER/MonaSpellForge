package net.monacraft.spellforge.paper;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.LivingEntity;
import org.bukkit.metadata.MetadataValue;

import java.lang.reflect.Method;
import java.util.Locale;

/** Optional integrations are isolated and fail closed for protected mutations. */
final class ArcProtectionAdapters {
    private final boolean worldGuardPresent = Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
    private final boolean mythicPresent = Bukkit.getPluginManager().isPluginEnabled("MythicMobs");

    boolean canBuild(Player player, Location location) {
        if (!worldGuardPresent) return true;
        try {
            Class<?> wg = Class.forName("com.sk89q.worldguard.WorldGuard");
            Object instance = wg.getMethod("getInstance").invoke(null);
            Object platform = instance.getClass().getMethod("getPlatform").invoke(instance);
            Object container = platform.getClass().getMethod("getRegionContainer").invoke(platform);
            Object query = container.getClass().getMethod("createQuery").invoke(container);
            Class<?> adapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            Class<?> wgPlugin = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin");
            Object localPlayer = wgPlugin.getMethod("wrapPlayer", Player.class).invoke(wgPlugin.getMethod("inst").invoke(null), player);
            Object localLocation = adapter.getMethod("adapt", Location.class).invoke(null, location);
            Class<?> stateFlag = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag");
            for (Method method : query.getClass().getMethods()) {
                if (!method.getName().equals("testBuild") || method.getParameterCount() != 3 || !method.getParameterTypes()[1].isInstance(localPlayer)) continue;
                return (boolean) method.invoke(query, localLocation, localPlayer, java.lang.reflect.Array.newInstance(stateFlag, 0));
            }
            return false;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    boolean canSupport(Player player,LivingEntity target){return target==player||target instanceof Player ally&&ally.isValid()&&!ally.isDead()&&ally.getWorld().equals(player.getWorld())&&DefaultSpellService.allied(player,ally)&&canBuild(player,ally.getLocation());}
    boolean canAffect(Player player, LivingEntity target) {
        if (target == null || target == player || target.hasMetadata("NPC") || !target.isValid() || target.isDead() || target.getWorld() != player.getWorld()) return false;
        if (target instanceof Player victim && (victim.getGameMode() == GameMode.CREATIVE || victim.getGameMode() == GameMode.SPECTATOR)) return false;
        if (target instanceof Player && !target.getWorld().getPVP()) return false;
        // Region damage/build policies differ, but failing closed on protected locations prevents ArcSys bypasses.
        return canBuild(player, target.getLocation());
    }

    String mythicType(Entity entity) {
        if (!mythicPresent) return "";
        try {
            Class<?> mythic = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
            Object instance = mythic.getMethod("inst").invoke(null);
            Object manager = instance.getClass().getMethod("getMobManager").invoke(instance);
            Object optional = manager.getClass().getMethod("getActiveMob", java.util.UUID.class).invoke(manager, entity.getUniqueId());
            if (optional instanceof java.util.Optional<?> value && value.isPresent()) {
                Object activeMob = value.get(); Object type = activeMob.getClass().getMethod("getMobType").invoke(activeMob);
                String id = String.valueOf(type); if (!id.isBlank()) return safeId(id);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        for (String key : new String[]{"MythicMob", "mythicmob", "MYTHIC_MOB"}) {
            for (MetadataValue value : entity.getMetadata(key)) {
                String text = value.asString();
                if (!text.isBlank()) return safeId(text);
            }
        }
        return entity.getScoreboardTags().stream().filter(tag -> tag.toLowerCase(Locale.ROOT).startsWith("mythic:"))
                .map(tag -> safeId(tag.substring(7))).findFirst().orElse("");
    }

    private static String safeId(String value) {
        String normalized = value.replaceAll("[^A-Za-z0-9_.:-]", "");
        return normalized.length() > 96 ? normalized.substring(0, 96) : normalized;
    }
}
