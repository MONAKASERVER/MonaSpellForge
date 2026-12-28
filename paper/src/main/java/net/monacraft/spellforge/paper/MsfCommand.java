package net.monacraft.spellforge.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.api.FragmentService;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import java.util.*;

final class MsfCommand implements CommandExecutor, TabCompleter {
    private FragmentStorageService fragmentStorage;
    void fragmentStorage(FragmentStorageService service){fragmentStorage=service;}
    private BedrockMagicUi bedrockUi;
    void bedrockUi(BedrockMagicUi ui){bedrockUi=ui;}
    private final CustomFragmentService customFragments;
    private final Plugin plugin;private final DefaultFragmentService fragments;private final CircuitService circuits;private final DefaultSpellService spells;private final EditorGui editor;private final ProtocolBridge bridge;private final WebEditorBridge webEditor;private final UpgradeService upgrades;private final NeutralMagicStoneService stones;private final SwordSpellService swords;private final SpellEquipmentService equipment;private final SpellDatabase database;private final ArcRuntimeService arcRuntime;private final ArcCoreService arcCores;
    MsfCommand(Plugin plugin,CustomFragmentService customFragments,DefaultFragmentService fragments,CircuitService circuits,DefaultSpellService spells,EditorGui editor,ProtocolBridge bridge,WebEditorBridge webEditor,UpgradeService upgrades,NeutralMagicStoneService stones,SwordSpellService swords,SpellEquipmentService equipment,SpellDatabase database,ArcRuntimeService arcRuntime,ArcCoreService arcCores){this.customFragments=customFragments;this.plugin=plugin;this.fragments=fragments;this.circuits=circuits;this.spells=spells;this.editor=editor;this.bridge=bridge;this.webEditor=webEditor;this.upgrades=upgrades;this.stones=stones;this.swords=swords;this.equipment=equipment;this.database=database;this.arcRuntime=arcRuntime;this.arcCores=arcCores;}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(args.length==0){help(sender);return true;}
        switch(args[0].toLowerCase(Locale.ROOT)){
            case "open","editor"->{if(sender instanceof Player p&&!bridge.openModEditor(p))editor.open(p);else if(!(sender instanceof Player))sender.sendMessage("Player only");}
            case "touch","bedrock"->{if(sender instanceof Player p){if(bedrockUi!=null&&bedrockUi.isBedrock(p)){if(args.length==2&&(args[1].equalsIgnoreCase("on")||args[1].equalsIgnoreCase("off"))){bedrockUi.tapEnabled(p,args[1].equalsIgnoreCase("on"));p.sendMessage("空手のタップ発動: "+(bedrockUi.tapEnabled(p)?"ON":"OFF"));}else bedrockUi.root(p);}else editor.open(p);}else sender.sendMessage("Player only");}
            case "select"->{if(sender instanceof Player p){if(bedrockUi!=null&&bedrockUi.isBedrock(p))bedrockUi.select(p);else p.sendMessage("Java版ModではRで魔術を選択できます");}else sender.sendMessage("Player only");}
            case "cast"->{if(sender instanceof Player p){if(bedrockUi!=null&&bedrockUi.isBedrock(p))bedrockUi.castSelected(p);else{var result=spells.castActive(p,"RIGHT_CLICK");p.sendMessage(result.message());}}else sender.sendMessage("Player only");}
            case "gui"->{if(sender instanceof Player p)editor.open(p);else sender.sendMessage("Player only");}
            case "web"->{if(sender instanceof Player p)webEditor.pair(p);else sender.sendMessage("Player only");}
            case "info","detail"->{if(args.length<2){sender.sendMessage("/msf info <欠片ID> [レベル]");break;}try{var definition=fragments.getDefinition(args[1]);if(definition==null)throw new IllegalArgumentException("不明な欠片IDです");int level=args.length>=3?Integer.parseInt(args[2]):1;if(level<1||level>definition.maxLevel())throw new IllegalArgumentException("レベルが範囲外です");if(sender instanceof Player p){if(bedrockUi!=null&&bedrockUi.isBedrock(p))bedrockUi.fragmentInfo(p,definition,level);else FragmentInfoBook.open(p,definition,level);}else for(String line:net.monacraft.spellforge.catalog.FragmentDetails.lines(definition,level,true))sender.sendMessage(line);}catch(IllegalArgumentException e){sender.sendMessage(e.getMessage());}}
            case "spell"->spell(sender,args);
            case "arc"->arc(sender,args);
            case "market"->{if(plugin instanceof MonaSpellForgePlugin mona)mona.marketCommand(sender,args);}
            case "custom"->{if(sender instanceof Player p)customFragments.command(p,args,circuits);}
            case "signal"->{if(sender.isOp()&&args.length>=3){Player target=Bukkit.getPlayerExact(args[1]);if(target!=null)spells.signal(target,args[2].toUpperCase(Locale.ROOT));}}
            case "fragmentstore"->{if(sender instanceof Player p)fragmentStorage.register(p,org.bukkit.inventory.EquipmentSlot.HAND,true);else sender.sendMessage("Player only");}
            case "fragment"->fragment(sender,args);
            case "fragmentrandom"->fragmentRandom(sender,args);
            case "stone"->stone(sender,args);
            case "sword"->{if(sender instanceof Player p){if(args.length==1)swords.openHeld(p);else if(args.length==2&&args[1].equalsIgnoreCase("remove"))swords.removeHeld(p);else sender.sendMessage("/msf sword [remove]");}else sender.sendMessage("Player only");}
            case "equipment","equipmentrandom"->sender.sendMessage(net.monacraft.spellforge.model.MagicEquipmentRetirement.MESSAGE);
            case "equipmentrecover"->{if(sender instanceof Player p&&plugin instanceof MonaSpellForgePlugin mona)mona.recoverLegacyEquipment(p,args.length==2&&args[1].equalsIgnoreCase("mana"));else sender.sendMessage("Player only");}
            case "upgrade"->{if(sender instanceof Player p)upgrades.open(p);else sender.sendMessage("Player only");}
            case "reload"->{if(!sender.hasPermission("monaspellforge.admin.reload"))denied(sender);else{plugin.reloadConfig();sender.sendMessage(Component.text("設定を再読込しました（HMAC/DB変更は再起動後に反映）",NamedTextColor.GREEN));}}
            case "debug"->debug(sender);
            case "admin"->admin(sender,args);
            default->help(sender);
        }return true;
    }
    private void spell(CommandSender sender,String[] args){if(!(sender instanceof Player p)){sender.sendMessage("Player only");return;}if(args.length<2){sender.sendMessage("/msf spell list|cast|validate <id>");return;}if(args[1].equalsIgnoreCase("list")){var list=circuits.getCircuits(p.getUniqueId());p.sendMessage(Component.text("魔術回路: "+list.size(),NamedTextColor.AQUA));list.forEach(c->p.sendMessage(Component.text("- "+c.name()+" "+c.circuitId()+" rev."+c.revision(),NamedTextColor.GRAY)));}else if(args[1].equalsIgnoreCase("cast")){var r=spells.castActive(p,"MANUAL");p.sendMessage(Component.text(r.message(),r.accepted()?NamedTextColor.GREEN:NamedTextColor.RED));}else if(args[1].equalsIgnoreCase("validate")&&args.length>=3){try{var c=circuits.getCircuit(UUID.fromString(args[2])).orElseThrow();var r=circuits instanceof DefaultCircuitService service ? service.validate(c,p.isOp()) : circuits.validate(c);p.sendMessage(Component.text(r.valid()?"回路は有効です":"無効: "+r.issues(),r.valid()?NamedTextColor.GREEN:NamedTextColor.RED));}catch(Exception e){p.sendMessage(Component.text("回路が見つかりません",NamedTextColor.RED));}}}
    private void arc(CommandSender sender,String[] args){
        if(args.length>=2&&args[1].equalsIgnoreCase("core")){arcCore(sender,args);return;}
        if(args.length>=2&&args[1].equalsIgnoreCase("signal")){
            if(!sender.hasPermission("monaspellforge.arcsys.signal")){denied(sender);return;}
            if(args.length<4){sender.sendMessage("/msf arc signal <player> <allowlisted-signal> [payload]");return;}
            Player target=Bukkit.getPlayerExact(args[2]);if(target==null){sender.sendMessage("Player not found");return;}
            String payload=args.length<=4?"":String.join(" ",Arrays.copyOfRange(args,4,args.length));
            int started=arcRuntime.emitSignal(target,args[3],payload);
            sender.sendMessage(Component.text(started>0?"ArcSys signal accepted: "+started:"Signal denied or no enabled handler",started>0?NamedTextColor.GREEN:NamedTextColor.RED));return;
        }
        if(!(sender instanceof Player p)){sender.sendMessage("Player only");return;}
        if(args.length<2||args[1].equalsIgnoreCase("list")){var list=database.arcSpells(p.getUniqueId());p.sendMessage(Component.text("ArcSys術式: "+list.size(),NamedTextColor.AQUA));list.forEach(spell->p.sendMessage(Component.text("- "+spell.name()+" "+spell.spellId()+" rev."+spell.revision(),NamedTextColor.GRAY)));return;}if(args[1].equalsIgnoreCase("cast")&&args.length>=3){try{var result=arcRuntime.cast(p,UUID.fromString(args[2]));p.sendMessage(Component.text(result.message(),result.accepted()?NamedTextColor.GREEN:NamedTextColor.RED));}catch(IllegalArgumentException error){p.sendMessage(Component.text("術式IDが不正です",NamedTextColor.RED));}return;}if(args[1].equalsIgnoreCase("stop")){int stopped=arcRuntime.cancel(p.getUniqueId(),"player-command");p.sendMessage(Component.text("停止: "+stopped,NamedTextColor.YELLOW));return;}p.sendMessage("/msf arc list | cast <spell-uuid> | stop | core");}

    private void arcCore(CommandSender sender,String[] args){
        if(!(sender instanceof Player player)){sender.sendMessage("Player only");return;}
        if(!player.hasPermission("monaspellforge.arcsys.core.use")){denied(sender);return;}
        if(args.length<3||args[2].equalsIgnoreCase("list")){
            var list=arcCores.list(player.getUniqueId());
            player.sendMessage(Component.text("術式演算核: "+list.size()+(arcCores.enabled()?"":"（機能無効）"),NamedTextColor.LIGHT_PURPLE));
            list.forEach(view->player.sendMessage(Component.text("- "+view.circuitName()+" / "+view.spellName()+" rev."+view.resolvedRevision()+" "+view.binding().mode()+" ["+view.status()+"] node="+view.binding().nodeId(),NamedTextColor.GRAY)));return;
        }
        try{
            if(args[2].equalsIgnoreCase("inspect")&&args.length>=5){
                var view=arcCores.inspect(player.getUniqueId(),UUID.fromString(args[3]),UUID.fromString(args[4])).orElse(null);
                player.sendMessage(Component.text(view==null?"術式演算核が見つかりません":view.toString(),view==null?NamedTextColor.RED:NamedTextColor.AQUA));return;
            }
            if(args[2].equalsIgnoreCase("bind")&&args.length>=6){
                ArcCoreService.BindingMode mode=args.length>=7?ArcCoreService.BindingMode.valueOf(args[6].toUpperCase(Locale.ROOT)):ArcCoreService.BindingMode.PINNED;
                Long revision=args.length>=8?Long.parseLong(args[7]):mode==ArcCoreService.BindingMode.PINNED?database.arcSpell(UUID.fromString(args[5]),player.getUniqueId()).map(SpellDatabase.ArcSpellRevision::revision).orElse(null):null;
                var result=arcCores.bind(player,UUID.fromString(args[3]),UUID.fromString(args[4]),UUID.fromString(args[5]),revision,mode);
                player.sendMessage(Component.text(result.message(),result.ok()?NamedTextColor.GREEN:NamedTextColor.RED));return;
            }
            if(args[2].equalsIgnoreCase("unbind")&&args.length>=5){
                var result=arcCores.unbind(player,UUID.fromString(args[3]),UUID.fromString(args[4]));
                player.sendMessage(Component.text(result.message(),result.ok()?NamedTextColor.GREEN:NamedTextColor.RED));return;
            }
        }catch(Exception error){player.sendMessage(Component.text("指定値が不正です: "+error.getMessage(),NamedTextColor.RED));return;}
        player.sendMessage("/msf arc core list | inspect <circuitId> <nodeId> | bind <circuitId> <nodeId> <spellId> [PINNED|LATEST] [revision] | unbind <circuitId> <nodeId>");
    }
    private void fragment(CommandSender sender,String[] args){if(args.length>=2&&args[1].equalsIgnoreCase("inspect")){if(sender instanceof Player p){var r=fragments.validateItem(p.getInventory().getItemInMainHand(),null);p.sendMessage(Component.text(r.valid()?r.instance().toString():"無効: "+r.reason(),r.valid()?NamedTextColor.GREEN:NamedTextColor.RED));}return;}if(args.length<6||!args[1].equalsIgnoreCase("give")){sender.sendMessage("/msf fragment give <player> <id> <level> <amount> | inspect");return;}if(!sender.hasPermission("monaspellforge.admin.fragment.give")){denied(sender);return;}Player target=Bukkit.getPlayerExact(args[2]);if(target==null){sender.sendMessage("Player not found");return;}try{int level=Integer.parseInt(args[4]),amount=Integer.parseInt(args[5]);for(ItemStack item:fragments.createItems(target,args[3],level,amount,"command:"+sender.getName()))target.getInventory().addItem(item).values().forEach(drop->target.getWorld().dropItemNaturally(target.getLocation(),drop));sender.sendMessage(Component.text(amount+"個の "+args[3]+" を発行しました",NamedTextColor.GREEN));}catch(RuntimeException e){sender.sendMessage(Component.text("発行失敗: "+e.getMessage(),NamedTextColor.RED));}}
    private void fragmentRandom(CommandSender sender,String[] args){
        if(args.length<5||!args[1].equalsIgnoreCase("give")){
            sender.sendMessage("/msf fragmentrandom give <player> <tier> <level>");
            sender.sendMessage("Tier: "+String.join(", ",fragments.rarityTiers()));
            return;
        }
        if(!sender.hasPermission("monaspellforge.admin.fragmentrandom.give")){denied(sender);return;}
        Player target=Bukkit.getPlayerExact(args[2]);
        if(target==null){sender.sendMessage("Player not found");return;}
        try{
            int level=Integer.parseInt(args[4]);
            var definition=fragments.randomDefinition(args[3],level);
            if(definition==null){sender.sendMessage(Component.text("該当tier・レベルの欠片がありません。Tier: "+String.join(", ",fragments.rarityTiers()),NamedTextColor.RED));return;}
            ItemStack item=fragments.createItems(target,definition.id(),level,1,"random-command:"+sender.getName()).getFirst();
            target.getInventory().addItem(item).values().forEach(drop->target.getWorld().dropItemNaturally(target.getLocation(),drop));
            sender.sendMessage(Component.text(target.getName()+" に「"+definition.id()+"」Lv."+level+" ["+definition.rarity()+"] を付与しました",NamedTextColor.GREEN));
            if(sender!=target)target.sendMessage(Component.text("ランダム欠片「"+definition.id()+"」Lv."+level+" ["+definition.rarity()+"] を受け取りました",NamedTextColor.AQUA));
        }catch(NumberFormatException error){sender.sendMessage(Component.text("levelは1～5の整数で指定してください",NamedTextColor.RED));}
        catch(RuntimeException error){sender.sendMessage(Component.text("ランダム欠片の配布に失敗しました: "+error.getMessage(),NamedTextColor.RED));}
    }
    private void stone(CommandSender sender,String[] args){if(args.length==1){if(sender instanceof Player p)stones.openHeld(p);else sender.sendMessage("Player only");return;}if(!args[1].equalsIgnoreCase("give")||args.length<3){sender.sendMessage("/msf stone | /msf stone give <player> <spell|charged|mana|circuit|reactive|unstable|blank|anchor> [amount]");return;}if(!sender.hasPermission("monaspellforge.admin.stone.give")){denied(sender);return;}Player target=Bukkit.getPlayerExact(args[2]);if(target==null){sender.sendMessage("Player not found");return;}try{NeutralMagicStoneService.StoneKind kind=NeutralMagicStoneService.StoneKind.CHARGED;int amount=1;if(args.length>=4){try{amount=Integer.parseInt(args[3]);}catch(NumberFormatException notAmount){kind=NeutralMagicStoneService.StoneKind.valueOf(args[3].toUpperCase(Locale.ROOT));if(args.length>=5)amount=Integer.parseInt(args[4]);}}for(ItemStack item:stones.createItems(target,amount,kind,"command:"+sender.getName()))target.getInventory().addItem(item).values().forEach(drop->target.getWorld().dropItemNaturally(target.getLocation(),drop));sender.sendMessage(Component.text(amount+"個の"+kind.name()+"を発行しました",NamedTextColor.GREEN));target.sendMessage(Component.text(kind.name()+"を受け取りました",NamedTextColor.AQUA));}catch(RuntimeException e){sender.sendMessage(Component.text("発行失敗: "+e.getMessage(),NamedTextColor.RED));}}
    private void equipmentRandom(CommandSender sender,String[] args) {
        if(!sender.hasPermission("monaspellforge.admin.equipmentrandom.give")){denied(sender);return;}
        if(args.length!=3||!args[1].equalsIgnoreCase("give")){sender.sendMessage("/msf equipmentrandom give <player>");return;}
        if(args[2].contains("%")||args[2].contains("<")){
            sender.sendMessage(Component.text("プレイヤー名が未置換です。ガチャ側で置換してください（ExcellentCrates: %player_name%）。",NamedTextColor.RED));return;
        }
        Player target=Bukkit.getPlayerExact(args[2]);
        if(target==null){sender.sendMessage(Component.text("対象プレイヤーがオンラインではありません",NamedTextColor.RED));return;}
        try {
            ItemStack item=equipment.createRandom(target);
            Component display=item.getItemMeta().displayName();
            if(display==null)display=Component.text("魔術装備");
            target.getInventory().addItem(item).values().forEach(drop->target.getWorld().dropItemNaturally(target.getLocation(),drop));
            sender.sendMessage(Component.text(target.getName()+" にランダム魔術装備「",NamedTextColor.GREEN).append(display).append(Component.text("」を付与しました")));
            if(sender!=target)target.sendMessage(Component.text("ランダム魔術装備「",NamedTextColor.AQUA).append(display).append(Component.text("」を受け取りました")));
        }catch(RuntimeException error){sender.sendMessage(Component.text("ランダム装備の配布に失敗しました: "+error.getMessage(),NamedTextColor.RED));}
    }
    private void equipment(CommandSender sender,String[] args){if(args.length==1){if(sender instanceof Player p)equipment.openHeld(p);else sender.sendMessage("Player only");return;}if(args.length<4||!args[1].equalsIgnoreCase("give")){sender.sendMessage("/msf equipment | /msf equipment give <player> <wand|staff|grimoire|ring|orb|gauntlet|amulet|scepter|talisman|bracelet|shield|boots|helmet|chestplate|bow|dagger|scythe|totem|philosophers_stone> [stage]");return;}if(!sender.hasPermission("monaspellforge.admin.equipment.give")){denied(sender);return;}Player target=Bukkit.getPlayerExact(args[2]);if(target==null){sender.sendMessage("Player not found");return;}try{var kind=SpellEquipmentService.Kind.parse(args[3]);int stage=args.length>=5?Integer.parseInt(args[4]):1;ItemStack item=equipment.create(target,kind,stage);target.getInventory().addItem(item).values().forEach(drop->target.getWorld().dropItemNaturally(target.getLocation(),drop));sender.sendMessage(Component.text(target.getName()+" に "+kind.display+" を付与しました",NamedTextColor.GREEN));}catch(RuntimeException error){sender.sendMessage(Component.text("発行失敗: "+error.getMessage(),NamedTextColor.RED));}}
    private void debug(CommandSender sender){if(sender instanceof Player p)sender.sendMessage(Component.text("回路="+circuits.getCircuits(p.getUniqueId()).size()+" active-casts="+spells.getActiveCasts(p.getUniqueId()).size(),NamedTextColor.AQUA));else sender.sendMessage("Player only");}
    private void admin(CommandSender sender,String[] args){if(args.length>=2&&args[1].equalsIgnoreCase("audit")){if(!sender.hasPermission("monaspellforge.admin.audit")){denied(sender);return;}if(args.length<3){sender.sendMessage("/msf admin audit <uuid|player>");return;}try{Player p=Bukkit.getPlayerExact(args[2]);UUID id=p==null?UUID.fromString(args[2]):p.getUniqueId();sender.sendMessage(database.auditSummary(id));}catch(Exception e){sender.sendMessage("Invalid player/UUID");}return;}if(!sender.hasPermission("monaspellforge.admin.stopcasts")){denied(sender);return;}if(args.length>=2&&args[1].equalsIgnoreCase("stopcasts")){if(args.length<3||args[2].equalsIgnoreCase("all"))sender.sendMessage("Stopped: "+spells.cancelAll());else{Player p=Bukkit.getPlayerExact(args[2]);sender.sendMessage("Stopped: "+(p==null?0:spells.cancel(p.getUniqueId())));}}else help(sender);}
    private static void help(CommandSender s){s.sendMessage(Component.text("/msf open | touch [on|off] | select | cast | web | spell list|cast | arc list|cast|stop | stone | sword [remove] | equipmentrecover [mana] | upgrade | fragment give | fragmentrandom give | debug",NamedTextColor.LIGHT_PURPLE));}
    private static void denied(CommandSender s){s.sendMessage(Component.text("権限がありません",NamedTextColor.RED));}
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){if(args.length>1&&java.util.Set.of("equipment","equipmentrandom").contains(args[0].toLowerCase(Locale.ROOT)))return List.of();if(args.length==2&&(args[0].equalsIgnoreCase("touch")||args[0].equalsIgnoreCase("bedrock")))return List.of("on","off");if(args.length==2&&args[0].equalsIgnoreCase("sword"))return List.of("remove");if(args.length==2&&args[0].equalsIgnoreCase("equipmentrecover"))return List.of("mana");if(args.length==2&&(args[0].equalsIgnoreCase("info")||args[0].equalsIgnoreCase("detail")))return fragments.definitionIds().stream().filter(id->id.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();if(args.length==1)return List.of("open","info","detail","touch","select","cast","web","spell","arc","stone","sword","equipmentrecover","upgrade","fragment","fragmentstore","fragmentrandom","debug","reload","admin");if(args.length==2&&args[0].equalsIgnoreCase("spell"))return List.of("list","cast","validate");if(args.length==2&&args[0].equalsIgnoreCase("arc"))return s.hasPermission("monaspellforge.arcsys.signal")?List.of("list","cast","stop","core","signal"):List.of("list","cast","stop","core");if(args.length==3&&args[0].equalsIgnoreCase("arc")&&args[1].equalsIgnoreCase("core"))return List.of("list","inspect","bind","unbind");if(args.length==2&&args[0].equalsIgnoreCase("fragment"))return List.of("give","inspect");if(args.length==2&&args[0].equalsIgnoreCase("fragmentrandom"))return List.of("give");if(args.length==3&&args[0].equalsIgnoreCase("fragmentrandom")&&args[1].equalsIgnoreCase("give"))return Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList();if(args.length==4&&args[0].equalsIgnoreCase("fragmentrandom")&&args[1].equalsIgnoreCase("give"))return fragments.rarityTiers();if(args.length==5&&args[0].equalsIgnoreCase("fragmentrandom")&&args[1].equalsIgnoreCase("give"))return List.of("1","2","3","4","5");if(args.length==2&&args[0].equalsIgnoreCase("stone")&&s.hasPermission("monaspellforge.admin.stone.give"))return List.of("give");if(args.length==3&&args[0].equalsIgnoreCase("stone")&&args[1].equalsIgnoreCase("give"))return Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList();if(args.length==4&&args[0].equalsIgnoreCase("stone")&&args[1].equalsIgnoreCase("give"))return Arrays.stream(NeutralMagicStoneService.StoneKind.values()).filter(kind->!java.util.Set.of(NeutralMagicStoneService.StoneKind.AMPLIFIER,NeutralMagicStoneService.StoneKind.RESONANCE,NeutralMagicStoneService.StoneKind.MAINTENANCE).contains(kind)).map(kind->kind.name().toLowerCase(Locale.ROOT)).toList();if(args.length==2&&args[0].equalsIgnoreCase("equipmentrandom"))return s.hasPermission("monaspellforge.admin.equipmentrandom.give")?List.of("give"):List.of();if(args.length==3&&args[0].equalsIgnoreCase("equipmentrandom")&&args[1].equalsIgnoreCase("give"))return s.hasPermission("monaspellforge.admin.equipmentrandom.give")?Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList():List.of();if(args.length==2&&args[0].equalsIgnoreCase("equipment"))return List.of("give");if(args.length==3&&args[0].equalsIgnoreCase("equipment")&&args[1].equalsIgnoreCase("give"))return Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList();if(args.length==4&&args[0].equalsIgnoreCase("equipment")&&args[1].equalsIgnoreCase("give"))return Arrays.stream(SpellEquipmentService.Kind.values()).map(kind->kind.name().toLowerCase(Locale.ROOT)).toList();if(args.length==2&&args[0].equalsIgnoreCase("admin"))return List.of("stopcasts","audit");return List.of();}
}
