// Preserved from the authorized live server build during the alpha.53 integration.
package net.monacraft.spellforge.paper;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.io.File;
import java.io.IOException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.monacraft.spellforge.paper.ManaService;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;

final class StatusHud
implements AutoCloseable,
Listener {
    private static final DecimalFormat NUMBER = new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static final DecimalFormat INT_FMT = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private static final int MAX_SIDEBAR_LINES = 9;
    private static final String[] LINE_ENTRIES = new String[]{"\u00a70\u00a7r", "\u00a71\u00a7r", "\u00a72\u00a7r", "\u00a73\u00a7r", "\u00a74\u00a7r", "\u00a75\u00a7r", "\u00a76\u00a7r", "\u00a77\u00a7r", "\u00a78\u00a7r"};
    private final Plugin plugin;
    private final ManaService mana;
    private final BukkitTask task;
    private final double healthScale;
    private final HudMode defaultMode;
    private final File modeFile;
    private final Map<UUID, PreviousScale> previousScales = new ConcurrentHashMap<UUID, PreviousScale>();
    private final Map<UUID, HudMode> playerModes = new ConcurrentHashMap<UUID, HudMode>();
    private final Map<UUID, SidebarView> sidebars = new ConcurrentHashMap<UUID, SidebarView>();
    private final Map<UUID, BossBar> bossBars = new ConcurrentHashMap<UUID, BossBar>();
    private Function<Player, Component> supplement = player -> null;
    private Function<Player, Component> selection = player -> null;

    StatusHud(Plugin plugin, ManaService manaService, long l, double d) {
        this.plugin = plugin;
        this.mana = manaService;
        this.healthScale = Math.max(1.0, d);
        HudMode hudMode = HudMode.parse(plugin.getConfig().getString("hud.default-mode", "sidebar"));
        this.defaultMode = hudMode != null ? hudMode : HudMode.SIDEBAR;
        this.modeFile = new File(plugin.getDataFolder(), "hud-modes.yml");
        this.loadModes();
        plugin.getServer().getPluginManager().registerEvents((Listener)this, plugin);
        long l2 = Math.max(1L, l);
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::renderAll, l2, l2);
    }

    void setSelection(Function<Player, Component> function) {
        this.selection = function != null ? function : player -> null;
    }

    void setSupplement(Function<Player, Component> function) {
        this.supplement = function != null ? function : player -> null;
    }

    private void loadModes() {
        if (!this.modeFile.exists()) {
            return;
        }
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)this.modeFile);
        for (String string : yamlConfiguration.getKeys(false)) {
            try {
                UUID uUID = UUID.fromString(string);
                HudMode hudMode = HudMode.parse(yamlConfiguration.getString(string));
                if (hudMode == null) continue;
                this.playerModes.put(uUID, hudMode);
            }
            catch (IllegalArgumentException illegalArgumentException) {}
        }
    }

    private void saveModes() {
        YamlConfiguration yamlConfiguration = new YamlConfiguration();
        for (Map.Entry<UUID, HudMode> entry : this.playerModes.entrySet()) {
            yamlConfiguration.set(entry.getKey().toString(), (Object)entry.getValue().name().toLowerCase(Locale.ROOT));
        }
        try {
            File file = this.modeFile.getParentFile();
            if (file != null && !file.exists()) {
                file.mkdirs();
            }
            yamlConfiguration.save(this.modeFile);
        }
        catch (IOException iOException) {
            this.plugin.getLogger().warning("Failed to save hud-modes.yml: " + iOException.getMessage());
        }
    }

    private HudMode modeOf(Player player) {
        return this.playerModes.getOrDefault(player.getUniqueId(), this.defaultMode);
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent playerCommandPreprocessEvent) {
        boolean bl;
        String string = playerCommandPreprocessEvent.getMessage().trim();
        String string2 = string.toLowerCase(Locale.ROOT);
        boolean bl2 = bl = string2.equals("/msf hud") || string2.startsWith("/msf hud ") || string2.equals("/monaspellforge:msf hud") || string2.startsWith("/monaspellforge:msf hud ") || string2.equals("/msfhud") || string2.startsWith("/msfhud ");
        if (!bl) {
            return;
        }
        playerCommandPreprocessEvent.setCancelled(true);
        Player player = playerCommandPreprocessEvent.getPlayer();
        String[] stringArray = string.split("\\s+");
        String string3 = null;
        if (string2.startsWith("/msfhud")) {
            if (stringArray.length >= 2) {
                string3 = stringArray[1];
            }
        } else if (stringArray.length >= 3) {
            string3 = stringArray[2];
        }
        if (string3 == null) {
            HudMode hudMode = this.modeOf(player);
            player.sendMessage(((TextComponent)Component.text((String)"\u2726 [MonaSpellForge HUD] ", (TextColor)NamedTextColor.GOLD, (TextDecoration[])new TextDecoration[]{TextDecoration.BOLD}).append((Component)Component.text((String)"\u73fe\u5728\u306e\u8868\u793a\u4f4d\u7f6e: ", (TextColor)NamedTextColor.WHITE))).append((Component)Component.text((String)(hudMode.labelJa + " (" + hudMode.name().toLowerCase(Locale.ROOT) + ")"), (TextColor)NamedTextColor.AQUA)));
            player.sendMessage(((TextComponent)((TextComponent)((TextComponent)((TextComponent)((TextComponent)((TextComponent)Component.text((String)"  \u5207\u66ff: ", (TextColor)NamedTextColor.GRAY).append((Component)Component.text((String)"/msf hud sidebar", (TextColor)NamedTextColor.YELLOW))).append((Component)Component.text((String)" (\u53f3\u30b5\u30a4\u30c9\u30d0\u30fc) / ", (TextColor)NamedTextColor.GRAY))).append((Component)Component.text((String)"bossbar", (TextColor)NamedTextColor.YELLOW))).append((Component)Component.text((String)" (\u4e0a\u90e8\u30d0\u30fc) / ", (TextColor)NamedTextColor.GRAY))).append((Component)Component.text((String)"actionbar", (TextColor)NamedTextColor.YELLOW))).append((Component)Component.text((String)" (\u5f93\u6765) / ", (TextColor)NamedTextColor.GRAY))).append((Component)Component.text((String)"off", (TextColor)NamedTextColor.YELLOW)));
            return;
        }
        HudMode hudMode = HudMode.parse(string3);
        if (hudMode == null) {
            player.sendMessage(Component.text((String)"\u2726 [MonaSpellForge HUD] ", (TextColor)NamedTextColor.RED).append((Component)Component.text((String)"sidebar / bossbar / actionbar / off \u306e\u3044\u305a\u308c\u304b\u3092\u6307\u5b9a\u3057\u3066\u304f\u3060\u3055\u3044\u3002", (TextColor)NamedTextColor.WHITE)));
            return;
        }
        this.playerModes.put(player.getUniqueId(), hudMode);
        this.saveModes();
        if (hudMode != HudMode.SIDEBAR) {
            this.clearSidebar(player);
        }
        if (hudMode != HudMode.BOSSBAR) {
            this.clearBossBar(player);
        }
        if (hudMode != HudMode.ACTIONBAR) {
            player.sendActionBar((Component)Component.empty());
        }
        this.renderPlayer(player);
        player.sendMessage(((TextComponent)((TextComponent)Component.text((String)"\u2726 [MonaSpellForge HUD] ", (TextColor)NamedTextColor.GREEN, (TextDecoration[])new TextDecoration[]{TextDecoration.BOLD}).append((Component)Component.text((String)"\u4f53\u529b\uff06\u9b54\u529bHUD\u306e\u8868\u793a\u4f4d\u7f6e\u3092 ", (TextColor)NamedTextColor.WHITE))).append((Component)Component.text((String)hudMode.labelJa, (TextColor)NamedTextColor.AQUA, (TextDecoration[])new TextDecoration[]{TextDecoration.BOLD}))).append((Component)Component.text((String)" \u306b\u5909\u66f4\u3057\u307e\u3057\u305f\uff01", (TextColor)NamedTextColor.WHITE)));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent playerQuitEvent) {
        Player player = playerQuitEvent.getPlayer();
        UUID uUID = player.getUniqueId();
        this.sidebars.remove(uUID);
        BossBar bossBar = this.bossBars.remove(uUID);
        if (bossBar != null) {
            player.hideBossBar(bossBar);
        }
        this.previousScales.remove(uUID);
    }

    private void renderAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            this.renderPlayer(player);
        }
    }

    private void renderPlayer(Player player) {
        AttributeInstance attributeInstance;
        this.previousScales.computeIfAbsent(player.getUniqueId(), uUID -> new PreviousScale(player.isHealthScaled(), player.isHealthScaled() ? player.getHealthScale() : 20.0));
        if (!player.isHealthScaled() || Math.abs(player.getHealthScale() - this.healthScale) > 0.001) {
            player.setHealthScaled(true);
            player.setHealthScale(this.healthScale);
        }
        double d = (attributeInstance = player.getAttribute(Attribute.MAX_HEALTH)) == null ? 20.0 : attributeInstance.getValue();
        double d2 = player.getHealth();
        double d3 = player.getAbsorptionAmount();
        double d4 = this.mana.current(player);
        double d5 = this.mana.capacity(player);
        Component component = this.selection.apply(player);
        Component component2 = this.supplement.apply(player);
        player.setMetadata("msf_mp", (MetadataValue)new FixedMetadataValue(this.plugin, (Object)d4));
        player.setMetadata("msf_max_mp", (MetadataValue)new FixedMetadataValue(this.plugin, (Object)d5));
        String string = component != null ? LegacyComponentSerializer.legacySection().serialize(component) : "";
        player.setMetadata("msf_spell", (MetadataValue)new FixedMetadataValue(this.plugin, (Object)string));
        HudMode hudMode = this.modeOf(player);
        switch (hudMode.ordinal()) {
            case 0: {
                this.clearBossBar(player);
                if (player.hasMetadata("aaraid_sidebar_active")) {
                    this.clearSidebar(player);
                    break;
                }
                this.renderSidebar(player, d2, d, d3, d4, d5, component, component2);
                break;
            }
            case 1: {
                this.clearSidebar(player);
                this.renderBossBar(player, d2, d, d3, d4, d5, component, component2);
                break;
            }
            case 2: {
                this.clearSidebar(player);
                this.clearBossBar(player);
                player.sendActionBar(StatusHud.line(d2, d, d4, d5, component, component2));
                break;
            }
            case 3: {
                this.clearSidebar(player);
                this.clearBossBar(player);
            }
        }
    }

    private void renderSidebar(Player player, double d, double d2, double d3, double d4, double d5, Component component, Component component2) {
        int n;
        double d6;
        ScoreboardManager scoreboardManager = Bukkit.getScoreboardManager();
        if (scoreboardManager == null) {
            return;
        }
        UUID uUID2 = player.getUniqueId();
        SidebarView sidebarView = this.sidebars.computeIfAbsent(uUID2, uUID -> {
            Scoreboard scoreboard = scoreboardManager.getNewScoreboard();
            Objective objective = scoreboard.registerNewObjective("msf_hud", Criteria.DUMMY, (Component)Component.text((String)"\u2726 \u30b9\u30c6\u30fc\u30bf\u30b9 \u2726", (TextColor)NamedTextColor.GOLD, (TextDecoration[])new TextDecoration[]{TextDecoration.BOLD}));
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
            try {
                objective.numberFormat(NumberFormat.blank());
            }
            catch (Throwable throwable) {
                // empty catch block
            }
            return new SidebarView(scoreboard, objective);
        });
        if (player.getScoreboard() != sidebarView.board) {
            player.setScoreboard(sidebarView.board);
        }
        double d7 = d6 = d2 > 0.0 ? Math.max(0.0, Math.min(1.0, d / d2)) : 0.0;
        NamedTextColor namedTextColor = d6 < 0.3 ? NamedTextColor.RED : (d6 < 0.6 ? NamedTextColor.YELLOW : NamedTextColor.GREEN);
        ArrayList<Component> arrayList = new ArrayList<Component>(9);
        arrayList.add(Component.text((String)"\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500", (TextColor)NamedTextColor.DARK_GRAY));
        Component component3 = ((TextComponent)((TextComponent)Component.text((String)"\u2665 \u7dcf\u4f53\u529b: ", (TextColor)NamedTextColor.RED).append((Component)Component.text((String)StatusHud.formatInt(d), (TextColor)NamedTextColor.WHITE))).append((Component)Component.text((String)" / ", (TextColor)NamedTextColor.GRAY))).append((Component)Component.text((String)StatusHud.formatInt(d2), (TextColor)NamedTextColor.WHITE));
        if (d3 >= 0.5) {
            component3 = component3.append((Component)Component.text((String)(" +" + StatusHud.formatInt(d3)), (TextColor)NamedTextColor.YELLOW));
        }
        arrayList.add(component3);
        arrayList.add(StatusHud.makeGauge(d6, namedTextColor));
        double d8 = d5 > 0.0 ? Math.max(0.0, Math.min(1.0, d4 / d5)) : 0.0;
        arrayList.add(((TextComponent)((TextComponent)Component.text((String)"\u2726 \u9b54\u529b: ", (TextColor)NamedTextColor.AQUA).append((Component)Component.text((String)StatusHud.formatInt(d4), (TextColor)NamedTextColor.WHITE))).append((Component)Component.text((String)" / ", (TextColor)NamedTextColor.GRAY))).append((Component)Component.text((String)StatusHud.formatInt(d5), (TextColor)NamedTextColor.WHITE)));
        arrayList.add(StatusHud.makeGauge(d8, NamedTextColor.AQUA));
        if (component != null) {
            arrayList.add(Component.text((String)"\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500 ", (TextColor)NamedTextColor.DARK_GRAY));
            arrayList.add(Component.text((String)"\u25c8 \u8853\u5f0f: ", (TextColor)NamedTextColor.LIGHT_PURPLE).append(component));
        }
        if (component2 != null && arrayList.size() < 9) {
            arrayList.add(Component.text((String)"\u25b8 ", (TextColor)NamedTextColor.GRAY).append(component2));
        }
        int n2 = Math.min(arrayList.size(), 9);
        for (n = 0; n < n2; ++n) {
            Component component4 = (Component)arrayList.get(n);
            if (!component4.equals((Object)sidebarView.lastLines[n])) {
                sidebarView.teams[n].prefix(component4);
                sidebarView.lastLines[n] = component4;
            }
            int n3 = 9 - n;
            if (sidebarView.objective.getScore(LINE_ENTRIES[n]).getScore() == n3 && n < sidebarView.activeCount) continue;
            sidebarView.objective.getScore(LINE_ENTRIES[n]).setScore(n3);
        }
        for (n = n2; n < sidebarView.activeCount; ++n) {
            sidebarView.board.resetScores(LINE_ENTRIES[n]);
            sidebarView.lastLines[n] = null;
        }
        sidebarView.activeCount = n2;
    }

    private void clearSidebar(Player player) {
        ScoreboardManager scoreboardManager;
        SidebarView sidebarView = this.sidebars.remove(player.getUniqueId());
        if (sidebarView != null && (scoreboardManager = Bukkit.getScoreboardManager()) != null && player.getScoreboard() == sidebarView.board) {
            player.setScoreboard(scoreboardManager.getMainScoreboard());
        }
    }

    private void renderBossBar(Player player, double d, double d2, double d3, double d4, double d5, Component component, Component component2) {
        BossBar bossBar;
        float f;
        float f2 = f = d2 > 0.0 ? (float)Math.max(0.0, Math.min(1.0, d / d2)) : 0.0f;
        BossBar.Color color = f < 0.3f ? BossBar.Color.RED : (f < 0.6f ? BossBar.Color.YELLOW : BossBar.Color.GREEN);
        TextComponent textComponent = Component.text((String)("\u2665 HP: " + StatusHud.formatInt(d) + "/" + StatusHud.formatInt(d2)), (TextColor)NamedTextColor.RED);
        if (d3 >= 0.5) {
            textComponent = textComponent.append((Component)Component.text((String)(" (+" + StatusHud.formatInt(d3) + ")"), (TextColor)NamedTextColor.YELLOW));
        }
        textComponent = textComponent.append((Component)Component.text((String)" | ", (TextColor)NamedTextColor.DARK_GRAY)).append((Component)Component.text((String)("\u2726 MP: " + StatusHud.formatInt(d4) + "/" + StatusHud.formatInt(d5)), (TextColor)NamedTextColor.AQUA));
        if (component != null) {
            textComponent = textComponent.append((Component)Component.text((String)" | ", (TextColor)NamedTextColor.DARK_GRAY)).append(component);
        }
        if (component2 != null) {
            textComponent = textComponent.append((Component)Component.text((String)" | ", (TextColor)NamedTextColor.DARK_GRAY)).append(component2);
        }
        if ((bossBar = this.bossBars.get(player.getUniqueId())) == null) {
            bossBar = BossBar.bossBar((Component)textComponent, (float)f, (BossBar.Color)color, (BossBar.Overlay)BossBar.Overlay.NOTCHED_10);
            this.bossBars.put(player.getUniqueId(), bossBar);
            player.showBossBar(bossBar);
        } else {
            bossBar.name((Component)textComponent);
            bossBar.progress(f);
            bossBar.color(color);
        }
    }

    private void clearBossBar(Player player) {
        BossBar bossBar = this.bossBars.remove(player.getUniqueId());
        if (bossBar != null) {
            player.hideBossBar(bossBar);
        }
    }

    private static Component makeGauge(double d, NamedTextColor namedTextColor) {
        int n = (int)Math.round(d * 10.0);
        int n2 = (int)Math.round(d * 100.0);
        StringBuilder stringBuilder = new StringBuilder();
        StringBuilder stringBuilder2 = new StringBuilder();
        for (int i = 0; i < 10; ++i) {
            if (i < n) {
                stringBuilder.append('\u25a0');
                continue;
            }
            stringBuilder2.append('\u25a1');
        }
        return ((TextComponent)((TextComponent)Component.text((String)"  ", (TextColor)NamedTextColor.DARK_GRAY).append((Component)Component.text((String)stringBuilder.toString(), (TextColor)namedTextColor))).append((Component)Component.text((String)stringBuilder2.toString(), (TextColor)NamedTextColor.DARK_GRAY))).append((Component)Component.text((String)(" " + n2 + "%"), (TextColor)NamedTextColor.WHITE));
    }

    static Component line(double d, double d2, double d3, double d4, Component component, Component component2) {
        Component component3 = ((TextComponent)Component.text((String)("HP: " + StatusHud.format(d) + "/" + StatusHud.format(d2)), (TextColor)NamedTextColor.RED).append((Component)Component.text((String)" | ", (TextColor)NamedTextColor.DARK_GRAY))).append((Component)Component.text((String)("MP: " + StatusHud.format(d3) + "/" + StatusHud.format(d4)), (TextColor)NamedTextColor.BLUE));
        if (component != null) {
            component3 = component3.append((Component)Component.text((String)" | ", (TextColor)NamedTextColor.DARK_GRAY)).append(component);
        }
        if (component2 != null) {
            component3 = component3.append((Component)Component.text((String)" | ", (TextColor)NamedTextColor.DARK_GRAY)).append(component2);
        }
        return component3;
    }

    private static String format(double d) {
        return NUMBER.format(Math.max(0.0, d));
    }

    private static String formatInt(double d) {
        return INT_FMT.format(Math.round(Math.max(0.0, d)));
    }

    @Override
    public void close() {
        this.task.cancel();
        HandlerList.unregisterAll((Listener)this);
        for (Player player : Bukkit.getOnlinePlayers()) {
            this.clearSidebar(player);
            this.clearBossBar(player);
            PreviousScale previousScale = this.previousScales.get(player.getUniqueId());
            if (previousScale == null) continue;
            player.setHealthScaled(previousScale.scaled());
            if (!previousScale.scaled()) continue;
            player.setHealthScale(previousScale.scale());
        }
        this.sidebars.clear();
        this.bossBars.clear();
        this.previousScales.clear();
    }

    static enum HudMode {
        SIDEBAR("\u30b5\u30a4\u30c9\u30d0\u30fc"),
        BOSSBAR("\u30dc\u30b9\u30d0\u30fc"),
        ACTIONBAR("\u30a2\u30af\u30b7\u30e7\u30f3\u30d0\u30fc"),
        OFF("\u975e\u8868\u793a");

        final String labelJa;

        private HudMode(String string2) {
            this.labelJa = string2;
        }

        static HudMode parse(String string) {
            if (string == null) {
                return null;
            }
            return switch (string.trim().toLowerCase(Locale.ROOT)) {
                case "sidebar", "side", "board", "sb", "\u30b5\u30a4\u30c9\u30d0\u30fc" -> SIDEBAR;
                case "bossbar", "boss", "bar", "bb", "\u30dc\u30b9\u30d0\u30fc" -> BOSSBAR;
                case "actionbar", "action", "ab", "\u30a2\u30af\u30b7\u30e7\u30f3\u30d0\u30fc" -> ACTIONBAR;
                case "off", "none", "hide", "\u30aa\u30d5", "\u975e\u8868\u793a" -> OFF;
                default -> null;
            };
        }
    }

    private static final class SidebarView {
        final Scoreboard board;
        final Objective objective;
        final Team[] teams = new Team[9];
        final Component[] lastLines = new Component[9];
        int activeCount = 0;

        SidebarView(Scoreboard scoreboard, Objective objective) {
            this.board = scoreboard;
            this.objective = objective;
            for (int i = 0; i < 9; ++i) {
                Team team = scoreboard.registerNewTeam("msf_" + i);
                team.addEntry(LINE_ENTRIES[i]);
                this.teams[i] = team;
            }
        }
    }

    private record PreviousScale(boolean scaled, double scale) {
    }
}

