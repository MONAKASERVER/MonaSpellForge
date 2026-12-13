package net.monacraft.spellforge.paper;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * WorldGuard region-based spell cast restriction policy (preserved from alpha.13).
 * Reads config keys:
 *   region-restrictions.enabled
 *   region-restrictions.disabled-spell-regions (supports "region" or "world:region")
 */
final class DisabledRegionPolicy {
    private final Plugin plugin;
    private final boolean enabled;
    private final Set<String> regions;
    private boolean warnedQueryFailure;

    DisabledRegionPolicy(Plugin plugin) {
        this.plugin = plugin;
        this.enabled = plugin.getConfig().getBoolean("region-restrictions.enabled", false);
        this.regions = plugin.getConfig().getStringList("region-restrictions.disabled-spell-regions").stream()
                .map(s -> s == null ? "" : s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    boolean blocks(Location location) {
        if (!enabled || regions.isEmpty() || location == null || location.getWorld() == null) {
            return false;
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            plugin.getLogger().warning("WorldGuard is unavailable while spell restrictions are configured; denying spell casts.");
            return true;
        }
        try {
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard");
            Object wg = wgClass.getMethod("getInstance").invoke(null);
            Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
            Object container = platform.getClass().getMethod("getRegionContainer").invoke(platform);
            Object query = container.getClass().getMethod("createQuery").invoke(container);
            Class<?> adapterClass = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            Object weLoc = adapterClass.getMethod("adapt", Location.class).invoke(null, location);
            Object regSet = query.getClass()
                    .getMethod("getApplicableRegions", Class.forName("com.sk89q.worldedit.util.Location"))
                    .invoke(query, weLoc);
            @SuppressWarnings("unchecked")
            Set<Object> applicable = (Set<Object>) regSet.getClass().getMethod("getRegions").invoke(regSet);
            String worldPrefix = location.getWorld().getName().toLowerCase(Locale.ROOT) + ":";
            for (Object reg : applicable) {
                String id = ((String) reg.getClass().getMethod("getId").invoke(reg)).toLowerCase(Locale.ROOT);
                if (regions.contains(id) || regions.contains(worldPrefix + id)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable error) {
            if (!warnedQueryFailure) {
                warnedQueryFailure = true;
                plugin.getLogger().warning("WorldGuard region check failed (" + error.getMessage() + "); denying spell casts in restricted mode.");
            }
            return true;
        }
    }
}
