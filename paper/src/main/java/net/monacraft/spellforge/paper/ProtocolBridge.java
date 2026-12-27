package net.monacraft.spellforge.paper;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.api.FragmentService;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import net.monacraft.spellforge.model.SpellModel.CircuitLibrary;
import net.monacraft.spellforge.model.SpellModel.CircuitSummary;
import net.monacraft.spellforge.model.SpellModel.EditorPalette;
import net.monacraft.spellforge.model.SpellModel.OwnedFragment;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.event.Listener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class ProtocolBridge implements PluginMessageListener, Listener {
    static final String CHANNEL = "monaspellforge:bridge";

    private final Plugin plugin;
    private final CircuitService circuits;
    private final FragmentService fragments;
    private final SpellDatabase database;
    private final CircuitEmbeddingService embedding;
    private final DefaultSpellService spells;
    private final ArcSysService arcSys;
    private final SpellEquipmentService equipment;
    private MagicEquipmentService magicEquipment;
    private WorkshopService workshop;
    void attachWorkshop(WorkshopService service){workshop=service;}
    private final Set<UUID> magicClients = ConcurrentHashMap.newKeySet();
    private final Gson gson = new GsonBuilder()
            .registerTypeAdapter(Instant.class, (com.google.gson.JsonSerializer<Instant>)
                    (value, type, context) -> new com.google.gson.JsonPrimitive(value.toEpochMilli()))
            .registerTypeAdapter(Instant.class, (com.google.gson.JsonDeserializer<Instant>)
                    (json, type, context) -> Instant.ofEpochMilli(json.getAsLong()))
            .create();
    private final EditorSessions sessions = new EditorSessions();
    private final Map<UUID, Rate> rates = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> clientFragmentCatalog = new ConcurrentHashMap<>();
    private static final Set<String> EXTENDED_95_FRAGMENT_IDS = Set.of(
            "ABSOLUTE_ZERO", "FROST_SHATTER", "THERMAL_STOP",
            "SOUL_FLAME", "SOUL_STORAGE", "SOUL_RELEASE",
            "GOLDEN_STAR", "ROYAL_AUTHORITY", "STAR_CROWN",
            "STELLAR_CORE", "DELAYED_DETONATION", "CRITICAL_FUSION",
            "CARAMELIZE", "ADHESIVE_FIELD", "THERMAL_REACTION",
            "ECLIPSE", "PHANTOM_COPY", "CAUSAL_LINK",
            "ARMAMENT_SHIFT", "CORE_LINK", "DEFENSE_CONVERSION", "CORE_OVERDRIVE"
    );
    private static final Set<String> ADDED_107_FRAGMENT_IDS = Set.of("REBOUND", "ORBIT", "RESONANCE", "ECHO_MARK",
            "EXECUTION", "LIFE_TRADE", "CLEANSE", "DAMAGE_ABSORPTION", "WARP", "EDGE_TRIGGER", "CLAMP", "SIGNAL_LATCH");

    ProtocolBridge(Plugin plugin, CircuitService circuits, FragmentService fragments, CircuitEmbeddingService embedding,
                   SpellDatabase database, DefaultSpellService spells, ArcSysService arcSys, SpellEquipmentService equipment) {
        this.plugin = plugin;
        this.circuits = circuits;
        this.fragments = fragments;
        this.embedding = embedding;
        this.database = database;
        this.spells = spells;
        this.arcSys = arcSys;
        this.equipment = equipment;
    }

    void attachMagicEquipment(MagicEquipmentService service){magicEquipment=service;}
    boolean openMagicEquipment(Player player){return openMagicEquipmentDetail(player,"");}
    boolean openMagicEquipmentDetail(Player player,String instance){
        if(magicEquipment==null||!magicClients.contains(player.getUniqueId())||!player.getListeningPluginChannels().contains(CHANNEL))return false;
        String token=sessions.open(player.getUniqueId());
        player.closeInventory();send(player,new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.MAGIC_EQUIP_OPEN,UUID.randomUUID(),token,null,0,instance));return true;
    }
    boolean openOwnedEditor(Player player,UUID circuitId){
        Circuit circuit=circuits.getCircuit(circuitId).filter(c->c.ownerId().equals(player.getUniqueId())).orElse(null);if(circuit==null)return false;
        if(!player.getListeningPluginChannels().contains(CHANNEL))return false;
        String token=sessions.open(player.getUniqueId());openCircuit(player,token,circuit);return true;
    }

    boolean openModEditor(Player player) {
        if (!player.getListeningPluginChannels().contains(CHANNEL)) return false;
        String token = sessions.open(player.getUniqueId());
        Circuit circuit = circuits.getCircuits(player.getUniqueId()).stream()
                .findFirst().orElseGet(() -> Circuit.empty(player.getUniqueId()));
        // Older 1.0.x clients do not know the library packet, so keep the original editor packet first.
        openCircuit(player, token, circuit);
        sendLibrary(player, token, "");
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        sessions.close(playerId);magicClients.remove(playerId);
        rates.remove(playerId);
        clientFragmentCatalog.remove(playerId);
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte @NotNull [] bytes) {
        if (!CHANNEL.equals(channel) || !allow(player)) return;
        try {
            SpellForgeProtocol.Frame frame = SpellForgeProtocol.decode(bytes);
            if (frame.type() == SpellForgeProtocol.Type.HELLO) {
                String hello = frame.payload() == null ? "" : frame.payload();
                clientFragmentCatalog.put(player.getUniqueId(), hello.contains("fragments=210") ? 210 : hello.contains("fragments=107") ? 107
                        : hello.contains("fragments=95") ? 95 : 73);
                if(hello.contains("magic-equipment=1"))magicClients.add(player.getUniqueId());else magicClients.remove(player.getUniqueId());
                String helloToken = sessions.open(player.getUniqueId());
                send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.HELLO_ACK, frame.requestId(),
                        helloToken, null, 0, workshop==null?"1":"1;workshop=1"));
                return;
            }

            String token = sessions.current(player.getUniqueId());
            if (token == null || !token.equals(frame.sessionToken())) {
                error(player, frame, "INVALID_SESSION");
                return;
            }

            if(frame.type()==SpellForgeProtocol.Type.WORKSHOP_REQ||frame.type()==SpellForgeProtocol.Type.WORKSHOP_ACTION){
                if(workshop==null){error(player,frame,"WORKSHOP_UNAVAILABLE");return;}
                var request=frame.payload().isBlank()?new com.google.gson.JsonObject():com.google.gson.JsonParser.parseString(frame.payload()).getAsJsonObject();
                int page=request.has("page")?request.get("page").getAsInt():0;String message="";
                try{
                    if(frame.type()==SpellForgeProtocol.Type.WORKSHOP_ACTION){
                        if(WorkshopService.text(request,"action").equals("template")){Circuit created=workshop.template(player,WorkshopService.text(request,"id"),ownedFragments(player));send(player,new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.WORKSHOP_DATA,frame.requestId(),token,null,0,workshop.snapshot(player,page,"テンプレートを配置しました。保存すると必要な欠片を使用します").toString()));openCircuit(player,token,created);return;}
                        if(WorkshopService.text(request,"action").equals("openPurchase")){Circuit created=workshop.purchaseCircuit(player,request);send(player,new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.WORKSHOP_DATA,frame.requestId(),token,null,0,workshop.snapshot(player,page,"購入した欠片の編集画面を開きます。保存で配置を確定します",request).toString()));openCircuit(player,token,created);return;}
                        message=workshop.action(player,frame.requestId(),request);
                    }
                }catch(IllegalArgumentException|IllegalStateException failure){message=java.util.Objects.toString(failure.getMessage(),"処理できませんでした");}
                send(player,new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.WORKSHOP_DATA,frame.requestId(),token,null,0,workshop.snapshot(player,page,message,request).toString()));return;
            }

            if(frame.type()==SpellForgeProtocol.Type.MAGIC_EQUIP_REQ||frame.type()==SpellForgeProtocol.Type.MAGIC_EQUIP_ACTION){
                if(magicEquipment==null||!magicClients.contains(player.getUniqueId())){error(player,frame,"MAGIC_EQUIPMENT_UNAVAILABLE");return;}
                com.google.gson.JsonObject request=frame.payload().isBlank()?new com.google.gson.JsonObject():com.google.gson.JsonParser.parseString(frame.payload()).getAsJsonObject();
                String message="";if(frame.type()==SpellForgeProtocol.Type.MAGIC_EQUIP_ACTION)message=magicEquipment.action(player,request);
                String instance=MagicEquipmentService.text(request,"instance");int page=request.has("page")?request.get("page").getAsInt():0;
                send(player,new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.MAGIC_EQUIP_DATA,frame.requestId(),token,null,0,magicEquipment.snapshot(player,instance,page,request.has("limit")?request.get("limit").getAsInt():18,message).toString()));return;
            }

            if (frame.type() == SpellForgeProtocol.Type.ARC_REQUEST) {
                handleArcRequest(player, frame, token);
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.ARC_FILE_IMPORT_REQ) {
                handleArcFileImport(player, frame, token);
                return;
            }

            if (frame.type() == SpellForgeProtocol.Type.CIRCUIT_LIBRARY_REQ) {
                sendLibrary(player, token, "", frame.requestId());
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.EQUIPMENT_RING_REQ) {
                SpellEquipmentService.EquipmentRingData data = equipment.radialData(player);
                if(data==null){
                    var active=database.activeCircuits(player.getUniqueId());
                    var chosen=database.activeCircuit(player.getUniqueId()).map(Circuit::circuitId).orElse(null);
                    int selected=0;for(int i=0;i<active.size();i++)if(active.get(i).circuitId().equals(chosen))selected=i;
                    data=new SpellEquipmentService.EquipmentRingData("","有効な魔術 "+active.size()+"/32",active.stream().map(c->new SpellEquipmentService.RingEntry(c.circuitId().toString(),c.name())).toList(),selected);
                }
                if (data != null) send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EQUIPMENT_RING_DATA,
                        frame.requestId(), token, null, 0, gson.toJson(data)));
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.EQUIPMENT_MANAGE_REQ || frame.type() == SpellForgeProtocol.Type.EQUIPMENT_MANAGE_ACTION) {
                String message = "";
                if (frame.type() == SpellForgeProtocol.Type.EQUIPMENT_MANAGE_ACTION) {
                    var request = com.google.gson.JsonParser.parseString(frame.payload()).getAsJsonObject();
                    message = equipment.manageEquipment(player, request.get("instanceId").getAsString(), request.get("action").getAsString(),
                            request.has("circuitId") ? request.get("circuitId").getAsString() : "");
                }
                send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EQUIPMENT_MANAGE_DATA,
                        frame.requestId(), token, null, 0, gson.toJson(equipment.equipmentView(player, message))));
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.EQUIPMENT_RING_SELECT) {
                com.google.gson.JsonObject request = com.google.gson.JsonParser.parseString(frame.payload()).getAsJsonObject();
                String instance=request.get("instanceId").getAsString();
                boolean selected = instance.isEmpty()?database.selectCircuit(player.getUniqueId(),UUID.fromString(request.get("circuitId").getAsString())):equipment.selectRadial(player,instance,request.get("circuitId").getAsString());
                if(selected&&instance.isEmpty())player.sendActionBar(net.kyori.adventure.text.Component.text("選択魔術: "+database.activeCircuit(player.getUniqueId()).orElseThrow().name()));
                if (!selected) player.sendMessage("§c[MonaSpellForge] 魔術を選択できませんでした。装備か術式が変わった可能性があります。");
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.CIRCUIT_CREATE_REQ) {
                int number = circuits.getCircuits(player.getUniqueId()).size() + 1;
                Circuit empty = Circuit.empty(player.getUniqueId());
                Circuit named = new Circuit(empty.circuitId(), empty.ownerId(), "魔術回路 " + number,
                        empty.revision(), empty.schemaVersion(), empty.nodes(), empty.edges(), empty.createdAt(), empty.updatedAt());
                openCircuit(player, token, named);
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.CIRCUIT_OPEN_REQ) {
                Circuit circuit = ownedCircuit(player, frame.circuitId());
                if (circuit == null) {
                    error(player, frame, "CIRCUIT_NOT_FOUND");
                    return;
                }
                openCircuit(player, token, circuit);
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.CIRCUIT_DELETE_REQ) {
                Circuit circuit = ownedCircuit(player, frame.circuitId());
                if (circuit == null || !circuits.delete(circuit.circuitId(), player.getUniqueId())) {
                    error(player, frame, "CIRCUIT_NOT_FOUND");
                    return;
                }
                sendLibrary(player, token, "「" + circuit.name() + "」を削除しました");
                return;
            }
            if (frame.type() == SpellForgeProtocol.Type.CIRCUIT_TOGGLE_REQ) {
                Circuit circuit = ownedCircuit(player, frame.circuitId());
                if (circuit == null) {
                    error(player, frame, "CIRCUIT_NOT_FOUND");
                    return;
                }
                boolean currentlyActive = circuits.getActiveCircuits(player.getUniqueId()).stream().anyMatch(active -> active.circuitId().equals(circuit.circuitId()));
                boolean enable = !currentlyActive;
                if (!(circuits instanceof DefaultCircuitService service ? service.setActive(circuit.circuitId(),player.getUniqueId(),enable,player.isOp()) : circuits.setActive(circuit.circuitId(), player.getUniqueId(), enable))) {
                    var validation=circuits instanceof DefaultCircuitService service ? service.validate(circuit,player.isOp()) : circuits.validate(circuit);
                    error(player, frame, validation.valid()?"有効にできる魔術は最大32件です。不要な術式を無効にしてください":CircuitValidationFeedback.invalid(circuit,validation));
                    return;
                }
                spells.cancel(player.getUniqueId());
                sendLibrary(player, token, "「" + circuit.name() + "」を" + (enable ? "有効化" : "無効化") + "しました");
                return;
            }

            if (frame.type() == SpellForgeProtocol.Type.STOW_NODE_REQ) {
                com.google.gson.JsonObject request = com.google.gson.JsonParser.parseString(frame.payload()).getAsJsonObject();
                UUID nodeId = UUID.fromString(request.get("nodeId").getAsString());
                Circuit circuit = gson.fromJson(request.get("circuit"), Circuit.class);
                if (!circuit.ownerId().equals(player.getUniqueId())) {
                    error(player, frame, "OWNER_MISMATCH");
                    return;
                }
                var result = embedding.stow(player, circuit, frame.baseRevision(), nodeId);
                send(player, new SpellForgeProtocol.Frame(result.conflict()
                        ? SpellForgeProtocol.Type.CONFLICT : SpellForgeProtocol.Type.SAVE_RESULT,
                        frame.requestId(), token, circuit.circuitId(), result.circuit().revision(), gson.toJson(result)));
                if (result.saved()) sendEditorData(player, token, result.circuit());
                return;
            }

            if (frame.type() == SpellForgeProtocol.Type.VALIDATE_REQ || frame.type() == SpellForgeProtocol.Type.SAVE_REQ) {
                Circuit circuit = gson.fromJson(frame.payload(), Circuit.class);
                if (!circuit.ownerId().equals(player.getUniqueId())) {
                    error(player, frame, "OWNER_MISMATCH");
                    return;
                }
                if (frame.type() == SpellForgeProtocol.Type.VALIDATE_REQ) {
                    var result = circuits instanceof DefaultCircuitService service
                            ? service.validate(circuit, player.isOp()) : circuits.validate(circuit);
                    send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.VALIDATE_RESULT,
                            frame.requestId(), token, circuit.circuitId(), circuit.revision(), gson.toJson(result.issues())));
                    return;
                }

                var result = embedding.save(player, circuit, frame.baseRevision());
                send(player, new SpellForgeProtocol.Frame(result.conflict()
                        ? SpellForgeProtocol.Type.CONFLICT : SpellForgeProtocol.Type.SAVE_RESULT,
                        frame.requestId(), token, circuit.circuitId(), result.circuit().revision(), gson.toJson(result)));
                if (result.saved()) sendEditorData(player, token, result.circuit());
            }
        } catch (Exception error) {
            plugin.getLogger().warning("Rejected editor packet from " + player.getName() + ": " + error.getMessage());
        }
    }

    private Circuit ownedCircuit(Player player, UUID circuitId) {
        if (circuitId == null) return null;
        return circuits.getCircuit(circuitId)
                .filter(circuit -> circuit.ownerId().equals(player.getUniqueId()))
                .orElse(null);
    }

    private void openCircuit(Player player, String token, Circuit circuit) {
        if(clientFragmentCatalog.getOrDefault(player.getUniqueId(),73)<210&&circuit.nodes().stream().anyMatch(n->net.monacraft.spellforge.catalog.ExpansionCatalog.ALL.stream().anyMatch(e->e.id().equals(n.fragmentId())))){player.sendMessage("§eこの回路を編集するにはFabric Mod alpha.26以降へ更新してください。/msf gui も利用できます。");return;}
        send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.OPEN_EDITOR, UUID.randomUUID(), token,
                circuit.circuitId(), circuit.revision(), gson.toJson(circuit)));
        sendEditorData(player, token, circuit);
    }

    private void sendLibrary(Player player, String token, String message) {
        sendLibrary(player,token,message,UUID.randomUUID());
    }

    private void sendLibrary(Player player, String token, String message, UUID requestId) {
        var activeIds=circuits.getActiveCircuits(player.getUniqueId()).stream().map(Circuit::circuitId).collect(java.util.stream.Collectors.toSet());
        List<CircuitSummary> summaries = circuits.getCircuits(player.getUniqueId()).stream()
                .map(circuit -> new CircuitSummary(circuit.circuitId(), circuit.name(), circuit.revision(),
                        circuit.nodes().size(), circuit.edges().size(), activeIds.contains(circuit.circuitId()), circuit.updatedAt()))
                .toList();
        CircuitLibrary library = new CircuitLibrary(summaries, message);
        send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.CIRCUIT_LIBRARY,
                requestId, token, null, 0, gson.toJson(library)));
    }

    private void sendEditorData(Player player, String token, Circuit circuit) {
        List<OwnedFragment> all = new ArrayList<>(player.isOp() ? operatorFragments() : ownedFragments(player));
        if(player.isOp())all.addAll(ownedFragments(player).stream().filter(f->f.fragmentId().equals("CUSTOM_FRAGMENT")).toList());
        int supportedCatalog = clientFragmentCatalog.getOrDefault(player.getUniqueId(), 73);
        List<OwnedFragment> visible = new ArrayList<>(all.size());
        int hiddenExtended = 0;
        for (OwnedFragment f : all) {
            if (supportedCatalog < 210 && net.monacraft.spellforge.catalog.ExpansionCatalog.ALL.stream().anyMatch(e->e.id().equals(f.fragmentId()))) { hiddenExtended++; continue; }
            boolean unsupportedTier = supportedCatalog < 95 && EXTENDED_95_FRAGMENT_IDS.contains(f.fragmentId());
            boolean unsupportedNew = supportedCatalog < 107 && ADDED_107_FRAGMENT_IDS.contains(f.fragmentId());
            if (unsupportedTier || unsupportedNew) hiddenExtended++;
            else visible.add(f);
        }
        if (hiddenExtended > 0) {
            player.sendMessage("§e[MonaSpellForge] §f追加欠片 " + hiddenExtended
                    + "種を表示するにはクライアントModをalpha.26へ更新してください。§b/msf gui §f(サーバーGUI) からは通常欠片を登録して配置できます。");
        }
        Set<UUID> customIds=new HashSet<>();for(OwnedFragment f:visible)if(f.fragmentId().equals("CUSTOM_FRAGMENT"))customIds.add(f.instanceId());for(var n:circuit.nodes())if(n.fragmentId().equals("CUSTOM_FRAGMENT"))customIds.add(n.fragmentInstanceId());
        var names=plugin instanceof MonaSpellForgePlugin mona?mona.customNames(player,customIds):Map.<String,String>of();
        String namesJson=gson.toJson(names);
        EditorPalettePayload.Result result = EditorPalettePayload.fit(visible, gson, 23_000);
        if (result.compacted()) {
            plugin.getLogger().info("Compacted editor palette for " + player.getName()
                    + ": " + result.included() + "/" + result.total() + " fragments, "
                    + result.groups() + " type/level groups, " + result.bytes() + " bytes");
        }
        send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EDITOR_DATA, UUID.randomUUID(), token,
                circuit.circuitId(), circuit.revision(), operatorPayload(result.payload(), player.isOp(),Map.of())));
        var infos=plugin instanceof MonaSpellForgePlugin mona?mona.customInfo(player,customIds):Map.<String,net.monacraft.spellforge.model.CustomFragmentInfo>of();
        var hidden=plugin instanceof MonaSpellForgePlugin mona?mona.customHidden(player,customIds):Map.<String,Boolean>of();
        for(String metadata:CustomFragmentMetadata.batches(names,infos,hidden,gson))send(player,new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EDITOR_DATA,UUID.randomUUID(),token,circuit.circuitId(),circuit.revision(),metadata));
    }

    private String operatorPayload(String payload, boolean operator,Map<String,String> names) {
        com.google.gson.JsonObject data = gson.fromJson(payload, com.google.gson.JsonObject.class);
        data.addProperty("operatorMode", operator);
        data.add("customNames",gson.toJsonTree(names));
        return gson.toJson(data);
    }

    private List<OwnedFragment> operatorFragments() {
        return FragmentCatalog.defaults().all().stream()
                .filter(definition -> !definition.id().equals("CUSTOM_FRAGMENT"))
                .map(definition -> new OwnedFragment(UUID.nameUUIDFromBytes((definition.id() + ":op")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)), definition.id(), definition.maxLevel()))
                .toList();
    }

    private List<OwnedFragment> ownedFragments(Player player) {
        Map<UUID, OwnedFragment> owned = new LinkedHashMap<>();
        for (ItemStack item : player.getInventory().getContents()) {
            FragmentService.ValidationResult valid = fragments.validateItem(item, player);
            if (!valid.valid()) continue;
            fragments.refreshAppearance(item);
            var instance = valid.instance();
            if(instance.fragmentId().equals("CUSTOM_FRAGMENT")&&plugin instanceof MonaSpellForgePlugin mona)mona.refreshCustomItem(player,instance.instanceId(),item);
            owned.putIfAbsent(instance.instanceId(),
                    new OwnedFragment(instance.instanceId(), instance.fragmentId(), instance.level()));
        }
        for (OwnedFragment stored : database.storedFragments(player.getUniqueId())) {
            owned.putIfAbsent(stored.instanceId(), stored);
        }
        return new ArrayList<>(owned.values());
    }

    private boolean allow(Player player) {
        long second = System.currentTimeMillis() / 1000;
        Rate rate = rates.compute(player.getUniqueId(), (id, old) -> old == null || old.second != second
                ? new Rate(second, 1) : new Rate(second, old.count + 1));
        return rate.count <= 20;
    }

    private void error(Player player, SpellForgeProtocol.Frame frame, String code) {
        send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.ERROR, frame.requestId(), "",
                frame.circuitId(), frame.baseRevision(), code));
    }

    private void send(Player player, SpellForgeProtocol.Frame frame) {
        player.sendPluginMessage(plugin, CHANNEL, SpellForgeProtocol.encode(frame));
    }

    private void handleArcRequest(Player player, SpellForgeProtocol.Frame frame, String token) {
        JsonObjectResponse response;
        try {
            if (!player.hasPermission("monaspellforge.arcsys.vscode"))
                throw new ArcSysService.ArcRequestException("NO_PERMISSION", "VS Code連携権限がありません");
            com.google.gson.JsonObject request = com.google.gson.JsonParser.parseString(frame.payload()).getAsJsonObject();
            if (request.get("version").getAsInt() != 1 || !frame.requestId().toString().equals(request.get("id").getAsString()))
                throw new ArcSysService.ArcRequestException("PROTOCOL", "要求IDまたはバージョンが不正です");
            String type = request.get("type").getAsString();
            com.google.gson.JsonObject payload = request.has("payload") && request.get("payload").isJsonObject()
                    ? request.getAsJsonObject("payload") : new com.google.gson.JsonObject();
            response = new JsonObjectResponse(true, arcSys.handle(player, type, payload), null, null);
        } catch (ArcSysService.ArcRequestException rejected) {
            response = new JsonObjectResponse(false, null, rejected.code, rejected.getMessage());
        } catch (Exception rejected) {
            plugin.getLogger().warning("Rejected ArcSys request from " + player.getName() + ": " + rejected.getMessage());
            response = new JsonObjectResponse(false, null, "SERVER_REJECTED", "サーバーが要求を安全に拒否しました");
        }
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        json.addProperty("version", 1); json.addProperty("id", frame.requestId().toString()); json.addProperty("ok", response.ok());
        if (response.ok()) json.add("result", response.result());
        else { com.google.gson.JsonObject error = new com.google.gson.JsonObject(); error.addProperty("code", response.code()); error.addProperty("message", response.message()); json.add("error", error); }
        send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.ARC_RESPONSE, frame.requestId(), token, null, 0, json.toString()));
    }

    private void handleArcFileImport(Player player, SpellForgeProtocol.Frame frame, String token) {
        com.google.gson.JsonObject envelope = new com.google.gson.JsonObject();
        try {
            com.google.gson.JsonObject payload = com.google.gson.JsonParser.parseString(frame.payload()).getAsJsonObject();
            com.google.gson.JsonObject result = arcSys.handle(player, "deploy", payload);
            envelope.addProperty("ok", true);
            envelope.add("result", result);
        } catch (ArcSysService.ArcRequestException rejected) {
            envelope.addProperty("ok", false);
            envelope.addProperty("code", rejected.code);
            envelope.addProperty("message", rejected.getMessage());
        } catch (Exception rejected) {
            plugin.getLogger().warning("Rejected ArcSys file import from " + player.getName() + ": " + rejected.getMessage());
            envelope.addProperty("ok", false);
            envelope.addProperty("code", "SERVER_REJECTED");
            envelope.addProperty("message", "サーバーがファイルを安全に拒否しました");
        }
        send(player, new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.ARC_FILE_IMPORT_RESULT,
                frame.requestId(), token, null, 0, envelope.toString()));
    }

    private record JsonObjectResponse(boolean ok, com.google.gson.JsonObject result, String code, String message) { }

    private record Rate(long second, int count) { }
}
