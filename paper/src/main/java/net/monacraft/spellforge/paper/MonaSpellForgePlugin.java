package net.monacraft.spellforge.paper;

import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.api.FragmentService;
import net.monacraft.spellforge.api.SpellService;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.LevelParameters;
import org.bukkit.Bukkit;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MonaSpellForgePlugin extends JavaPlugin {
    private SpellDatabase database;
    private ManaService mana;
    private StatusHud hud;
    private DefaultSpellService spells;
    private EditorGui editor;
    private WebEditorBridge webEditor;
    private ArcRuntimeService arcRuntime;
    private SpellEquipmentService equipment;
    private MagicEquipmentService magicEquipment;
    private EquipmentRuntime equipmentRuntime;
    private BedrockMagicUi bedrockUi;
    private BedrockSpellControls bedrockControls;

    private CustomFragmentService customFragments;
    private WorkshopService workshop;
    void recoverLegacyEquipment(org.bukkit.entity.Player player,boolean mana){magicEquipment.recovery(player,mana);}
    void marketCommand(org.bukkit.command.CommandSender sender,String[] args){if(workshop==null){sender.sendMessage("欠片ショップは現在利用できません");return;}workshop.admin(sender,args);}
    @Override public void onEnable() {
        try {
            saveDefaultConfig();
            for (String name : new String[]{"runtime.yml","upgrade.yml","integrations.yml","messages_ja.yml","messages_en.yml","fragments/catalog.yml"}) saveResourceIfMissing(name);
            ensureSecret();
            FragmentCatalog catalog = configuredCatalog();
            database = new SpellDatabase(getDataFolder().toPath().resolve(getConfig().getString("database.file","monaspellforge.sqlite")));
            IntegrityService integrity = new IntegrityService(getConfig().getString("security.hmac-secret"));
            DefaultFragmentService fragments = new DefaultFragmentService(this,catalog,integrity,database);
            customFragments = new CustomFragmentService(this,fragments,database,catalog);
            getLogger().info("Approved OP-mana template migration: "+customFragments.migrateManaApprovals(id->Bukkit.getOfflinePlayer(id).isOp())+" templates");
            CircuitCompiler compiler = new CircuitCompiler(catalog,customFragments::expand);
            DefaultCircuitService circuits = new DefaultCircuitService(database,compiler);
            CircuitEmbeddingService embedding = new CircuitEmbeddingService(circuits,fragments,database);
            boolean equipmentMana = getConfig().getBoolean("equipment-mana.enabled", true);
            mana = new ManaService(this,getConfig().getDouble("runtime.mana-capacity",1000),
                    getConfig().getDouble("runtime.mana-regeneration-per-second",10),
                    equipmentMana ? getConfig().getDouble("equipment-mana.maximum-mp-bonus",100000) : 0,
                    equipmentMana ? getConfig().getDouble("equipment-mana.maximum-mps-bonus",10000) : 0);
            if (getConfig().getBoolean("hud.enabled", true)) hud = new StatusHud(this, mana,
                    getConfig().getLong("hud.update-interval-ticks", 10), getConfig().getDouble("hud.vanilla-health-scale", 20.0));
            arcRuntime = new ArcRuntimeService(this, database, fragments, mana);
            ArcCoreService arcCores = new ArcCoreService(this, database, arcRuntime, mana);
            McMmoExperienceGuard mcMmoExperience = new McMmoExperienceGuard(this);
            mcMmoExperience.register();
            spells = new DefaultSpellService(this,database,compiler,mana,new TickBudgetManager(getConfig().getDouble("runtime.minimum-tps",17),getConfig().getInt("runtime.max-runtime-cost",512),getConfig().getInt("equipment.shared-load.player-per-tick",EquipmentActivationBudget.DEFAULT_PLAYER_LIMIT),getConfig().getInt("equipment.shared-load.server-per-tick",EquipmentActivationBudget.DEFAULT_SERVER_LIMIT)),arcCores,mcMmoExperience);
            spells.setAppraisal(customFragments::appraise);
            editor = new EditorGui(fragments,circuits,embedding,spells,database);
            UpgradeService upgrades = new UpgradeService(this,fragments,database);
            ArcSysService arcSys = new ArcSysService(database, fragments, arcCores);
            webEditor = new WebEditorBridge(this,circuits,fragments,embedding,database,catalog);
            NeutralMagicStoneService stones = new NeutralMagicStoneService(this,circuits,spells,database,integrity,mana);
            FragmentStorageService fragmentStorage = new FragmentStorageService(fragments,database);
            SwordSpellService swords = new SwordSpellService(this,circuits,spells,integrity);
            equipment = new SpellEquipmentService(this,circuits,spells,integrity,fragments,mana);
            equipment.database(database);equipment.swords(swords);
            if(hud!=null)hud.setSelection(player->database.activeCircuit(player.getUniqueId()).map(c->net.kyori.adventure.text.Component.text("選択魔術: "+c.name(),net.kyori.adventure.text.format.NamedTextColor.AQUA)).orElse(null));
            ProtocolBridge bridge = new ProtocolBridge(this,circuits,fragments,embedding,database,spells,arcSys,equipment);
            magicEquipment = new MagicEquipmentService(this,database,equipment,mana);
            magicEquipment.sockets(new EquipmentSocketService(database,stones,mana));
            try{workshop=new WorkshopService(this,customFragments,circuits);bridge.attachWorkshop(workshop);}catch(Exception failure){getLogger().warning("Workshop unavailable; existing spell features remain enabled: "+failure.getMessage());}
            bridge.attachMagicEquipment(magicEquipment);magicEquipment.detailIntegration(bridge::openMagicEquipmentDetail);
            magicEquipment.integrations(bridge::openMagicEquipment,(player,id)->{
                if(bridge.openOwnedEditor(player,id))return true;
                circuits.getCircuit(id).filter(c->c.ownerId().equals(player.getUniqueId())).ifPresent(c->editor.openEditor(player,c));return true;
            });
            editor.magicOpener(player->magicEquipment.recovery(player,false));
            // Legacy services stay readable, but no equipment listeners, tickers or hooks are registered.
            magicEquipment.features(customFragments,circuits,null);
            if(Bukkit.getPluginManager().isPluginEnabled("floodgate")&&getConfig().getBoolean("bedrock-ui.enabled",true)){
                try{
                    bedrockUi=new BedrockMagicUi(this,magicEquipment,equipment,editor);
                    bedrockUi.fragmentStorage(fragmentStorage);bedrockUi.spells(spells);
                    fragmentStorage.bedrock(p->bedrockUi!=null&&bedrockUi.isBedrock(p));
                    bedrockUi.editor(new BedrockCircuitUi(bedrockUi,circuits,fragments,database,embedding));
                    bedrockControls=new BedrockSpellControls(this,bedrockUi::isBedrock,bedrockUi::formOpen,bedrockUi::select,database,spells);
                    bedrockUi.controls(bedrockControls);Bukkit.getPluginManager().registerEvents(bedrockControls,this);
                    magicEquipment.bedrock(bedrockUi);editor.bedrock(bedrockUi);if(equipmentRuntime!=null)equipmentRuntime.bedrock(bedrockUi);
                    Bukkit.getPluginManager().registerEvents(bedrockUi,this);
                    getLogger().info("Bedrock native touch/controller forms enabled via Floodgate");
                }catch(ReflectiveOperationException|RuntimeException|LinkageError error){getLogger().warning("Bedrock forms unavailable; chest GUI remains available: "+error);}
            }
            getCommand("magicequip").setExecutor((sender,command,label,args)->{if(sender instanceof org.bukkit.entity.Player player)magicEquipment.recovery(player,args.length==1&&args[0].equalsIgnoreCase("mana"));else sender.sendMessage(net.monacraft.spellforge.model.MagicEquipmentRetirement.MESSAGE);return true;});
            getCommand("magicequip").setTabCompleter((sender,command,label,args)->args.length==1?java.util.List.of("mana"):java.util.List.of());


            Bukkit.getServicesManager().register(FragmentService.class,fragments,this,ServicePriority.Normal);
            Bukkit.getServicesManager().register(CircuitService.class,circuits,this,ServicePriority.Normal);
            Bukkit.getServicesManager().register(SpellService.class,spells,this,ServicePriority.Normal);
            Bukkit.getServicesManager().register(ArcSkriptBridge.class,arcRuntime,this,ServicePriority.Normal);
            Bukkit.getPluginManager().registerEvents(editor,this);
            Bukkit.getPluginManager().registerEvents(stones,this);
            Bukkit.getPluginManager().registerEvents(fragmentStorage,this);
            // Restore only owner-bound sword embedding; other magic equipment remains retired.
            swords.managed();Bukkit.getPluginManager().registerEvents(swords,this);
            // Equipment interaction and alchemy are retired.
            var triggers=new SpellTriggerListener(spells,stones,swords,fragments,equipment);triggers.bedrockControls(bedrockControls);Bukkit.getPluginManager().registerEvents(triggers,this);
            Bukkit.getPluginManager().registerEvents(upgrades,this);
            Bukkit.getPluginManager().registerEvents(bridge,this);
            Bukkit.getPluginManager().registerEvents(arcRuntime,this);
            getServer().getMessenger().registerIncomingPluginChannel(this,ProtocolBridge.CHANNEL,bridge);
            getServer().getMessenger().registerOutgoingPluginChannel(this,ProtocolBridge.CHANNEL);
            MsfCommand commands=new MsfCommand(this,customFragments,fragments,circuits,spells,editor,bridge,webEditor,upgrades,stones,swords,equipment,database,arcRuntime,arcCores);
            commands.bedrockUi(bedrockUi);commands.fragmentStorage(fragmentStorage);
            Bukkit.getPluginManager().registerEvents(new FragmentAppearanceListener(this,fragments),this);
            getCommand("msf").setExecutor(commands);getCommand("msf").setTabCompleter(commands);
            Bukkit.getScheduler().runTaskTimer(this,()->editor.cleanup(getConfig().getLong("editor.session-timeout-seconds",900)*1000L),1200L,1200L);
            Bukkit.getScheduler().runTaskTimer(this,()->database.cleanupExpiredArcState(System.currentTimeMillis(),1000),1200L,1200L);
            Bukkit.getScheduler().runTaskTimer(this,arcRuntime::tick,1L,1L);
            getLogger().info("MonaSpellForge enabled: " + catalog.all().size() + " fragments, protocol v1, database ready; ARCSYS_CORE=" + (arcCores.enabled() ? "enabled" : "disabled"));
        } catch (Exception error) {
            getLogger().severe("MonaSpellForge could not start: "+error.getMessage());error.printStackTrace();Bukkit.getPluginManager().disablePlugin(this);
        }
    }
    @Override public void onDisable(){if(workshop!=null)try{workshop.close();}catch(Exception e){getLogger().warning(e.toString());}if(bedrockUi!=null)bedrockUi.close();if(equipmentRuntime!=null)equipmentRuntime.close();if(magicEquipment!=null)magicEquipment.close();if(customFragments!=null)try{customFragments.close();}catch(Exception e){getLogger().warning(e.toString());}if(equipment!=null)equipment.close();if(webEditor!=null)webEditor.close();if(arcRuntime!=null)arcRuntime.close();if(spells!=null)spells.shutdown();if(hud!=null)hud.close();if(mana!=null)mana.close();if(database!=null)try{database.close();}catch(Exception e){getLogger().warning("DB close failed: "+e.getMessage());}}
    net.monacraft.spellforge.model.CustomCircuitView customCircuitView(org.bukkit.entity.Player p,java.util.UUID instance){return customFragments.circuitView(p,instance);}
    java.util.Map<String,Boolean> customHidden(org.bukkit.entity.Player p,java.util.Set<java.util.UUID> instances){return customFragments.hiddenInstances(p.getUniqueId(),instances);}
    java.util.Map<String,String> customNames(org.bukkit.entity.Player p,java.util.Set<java.util.UUID> instances){return customFragments.names(p.getUniqueId(),instances);}
    java.util.Map<String,net.monacraft.spellforge.model.CustomFragmentInfo> customInfo(org.bukkit.entity.Player p,java.util.Set<java.util.UUID> instances){return customFragments.infos(p.getUniqueId(),instances);}
    void refreshCustomItem(org.bukkit.entity.Player p,java.util.UUID instance,org.bukkit.inventory.ItemStack item){customFragments.refreshItem(p,instance,item);}
    private void saveResourceIfMissing(String name){if(!new File(getDataFolder(),name).exists())saveResource(name,false);}
    private FragmentCatalog configuredCatalog() {
        FragmentCatalog base = FragmentCatalog.defaults();
        Map<Integer, LevelParameters> levels = new LinkedHashMap<>();
        for (int level = 1; level <= 5; level++) {
            LevelParameters defaults = base.get("ARCSYS_CORE").levels().get(level);
            String root = "arcsys.core.levels." + level + ".";
            double fuel = Math.max(1, getConfig().getDouble(root + "fuel", defaults.power()));
            double effects = Math.max(0, getConfig().getDouble(root + "max-effects", defaults.range()));
            double cooldown = Math.max(1, getConfig().getDouble(root + "cooldown-ticks", defaults.duration()));
            double mana = Math.max(0, getConfig().getDouble(root + "mana", defaults.manaCost()));
            int load = Math.max(1, Math.min(512, getConfig().getInt(root + "static-load", defaults.runtimeCost())));
            levels.put(level, new LevelParameters(fuel, effects, cooldown, mana, load));
        }
        base = base.withArcSysCoreLevels(levels);
        java.io.File catalogFile = getDataFolder().toPath().resolve("fragments/catalog.yml").toFile();
        org.bukkit.configuration.file.YamlConfiguration catalogConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(catalogFile);
        Map<String, String> rarities = new LinkedHashMap<>();
        for (var definition : base.all()) {
            String rarity = catalogConfig.getString("fragments." + definition.id() + ".rarity");
            if (rarity != null) rarities.put(definition.id(), rarity);
        }
        try { return base.withRarities(rarities); }
        catch (IllegalArgumentException error) {
            getLogger().warning("Ignoring invalid fragment rarity override: " + error.getMessage());
            return base;
        }
    }
    private void ensureSecret() throws Exception {
        if(!getConfig().getString("security.hmac-secret","").isBlank())return;
        byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);getConfig().set("security.hmac-secret",Base64.getEncoder().encodeToString(bytes));saveConfig();
        // The production SFTP/deployment user is in the trusted minecraft group.
        // Keep the secret hidden from all other users while allowing that group to maintain config.yml.
        try{Files.setPosixFilePermissions(getDataFolder().toPath().resolve("config.yml"),java.nio.file.attribute.PosixFilePermissions.fromString("rw-rw----"));}catch(UnsupportedOperationException ignored){}
    }
}
