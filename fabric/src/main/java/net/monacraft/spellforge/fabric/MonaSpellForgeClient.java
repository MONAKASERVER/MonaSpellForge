package net.monacraft.spellforge.fabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.platform.InputConstants;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import net.monacraft.spellforge.model.SpellModel.CircuitLibrary;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import java.util.UUID;
import java.time.Instant;

public final class MonaSpellForgeClient {
    private static final Gson GSON=new GsonBuilder().registerTypeAdapter(Instant.class,(com.google.gson.JsonSerializer<Instant>)(value,type,context)->new com.google.gson.JsonPrimitive(value.toEpochMilli())).registerTypeAdapter(Instant.class,(com.google.gson.JsonDeserializer<Instant>)(json,type,context)->Instant.ofEpochMilli(json.getAsLong())).create();
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("monaspellforge", "controls"));
    private static KeyMapping radialKey;
    private static KeyMapping workbenchKey, hudKey;
    private static SpellForgeScreen workbench;
    private static boolean customCircuitAvailable;
    static boolean customCircuitAvailable(){return customCircuitAvailable;}
    static String currentSessionToken(String fallback){return sessionToken.isBlank()?fallback:sessionToken;}
    private static MagicEquipmentScreen magicEquipment;
    private static UUID pendingNameRequest, pendingNameCircuit;
    private static long pendingNameDeadline;
    private static net.minecraft.client.gui.screens.Screen pendingNameParent;
    private static boolean hudVisible = true;
    private static long lastWorkbenchToggle;
    private static volatile String sessionToken = "";
    private static boolean refreshingSession;
    private static java.util.List<net.monacraft.spellforge.model.SpellModel.CircuitSummary> completionCircuits=java.util.List.of();
    private static final CompletionRequests completionRequests=new CompletionRequests();
    static java.util.List<net.monacraft.spellforge.model.SpellModel.CircuitSummary> completionCircuits(){return completionCircuits;}
    static void requestCompletionLibrary(){if(sessionToken.isBlank())return;UUID request=completionRequests.begin();send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.CIRCUIT_LIBRARY_REQ,request,sessionToken,null,0,""));}
    static boolean workshopAvailable;
    private static UUID pendingWorkshopRequest;
    private static ForgeLibraryScreen pendingWorkshopParent;
    private static long pendingWorkshopDeadline;
    private static int pendingWorkshopTab;
    static void requestWorkshop(ForgeLibraryScreen parent,String token,int tab){
        if(pendingWorkshopRequest!=null)return;
        pendingWorkshopRequest=UUID.randomUUID();pendingWorkshopParent=parent;pendingWorkshopTab=tab;pendingWorkshopDeadline=System.currentTimeMillis()+15000;
        parent.workshopStatus("現在の接続先で欠片工房を利用できるか確認しています…");
        send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.HELLO,pendingWorkshopRequest,token,null,0,ClientPlatform.get().loader()+"-26.1.2;fragments=210;compat-fragments=107;magic-equipment=0"));
    }
    static void tickWorkshopProbe(Minecraft client){
        if(pendingWorkshopRequest==null)return;
        if(client.screen!=pendingWorkshopParent){pendingWorkshopRequest=null;pendingWorkshopParent=null;return;}
        if(System.currentTimeMillis()>pendingWorkshopDeadline){pendingWorkshopParent.workshopStatus("接続先から応答がありません。通信を確認して、もう一度開いてください");pendingWorkshopRequest=null;pendingWorkshopParent=null;}
    }
    private static boolean acceptWorkshopProbe(Minecraft client,SpellForgeProtocol.Frame frame){
        if(pendingWorkshopRequest==null||!pendingWorkshopRequest.equals(frame.requestId())||(frame.type()!=SpellForgeProtocol.Type.HELLO_ACK&&frame.type()!=SpellForgeProtocol.Type.ERROR))return false;
        var parent=pendingWorkshopParent;int tab=pendingWorkshopTab;long deadline=pendingWorkshopDeadline;pendingWorkshopRequest=null;pendingWorkshopParent=null;
        if(client.screen!=parent||System.currentTimeMillis()>deadline)return true;
        if(frame.type()==SpellForgeProtocol.Type.ERROR){parent.workshopStatus("接続先を確認できませんでした: "+frame.payload());return true;}
        sessionToken=frame.sessionToken();
        if(frame.payload().contains("workshop=1"))client.setScreen(new ForgeWorkshopScreen(parent,sessionToken,tab));
        else parent.workshopStatus("現在の接続先では欠片工房が有効になっていません。Mainへ移動してお試しください");
        return true;
    }
    public void onInitializeClient(){
        org.slf4j.LoggerFactory.getLogger("MonaSpellForge").info("Initializing {} client bridge (development={})",ClientPlatform.get().loader(),ClientPlatform.get().development());
        ClientPlatform.get().initializeUpdater();
        radialKey = ClientPlatform.get().registerKey(new KeyMapping("key.monaspellforge.radial_select", InputConstants.Type.KEYSYM, InputConstants.KEY_R, CATEGORY));
        workbenchKey = ClientPlatform.get().registerKey(new KeyMapping("key.monaspellforge.workbench", InputConstants.Type.KEYSYM, InputConstants.KEY_G, CATEGORY));
        hudKey = ClientPlatform.get().registerKey(new KeyMapping("key.monaspellforge.workspace_hud", InputConstants.Type.KEYSYM, InputConstants.KEY_H, CATEGORY));
        ClientPlatform.get().onHud((graphics, delta) -> {
            Minecraft client = Minecraft.getInstance();
            if (hudVisible && !client.options.hideGui && client.player != null && client.screen == null && workbench != null) workbench.renderPinnedHud(graphics, delta.getGameTimeDeltaPartialTick(false));
        });
        ClientPlatform.get().registerReceiver(data -> {var client=Minecraft.getInstance();client.execute(()->receive(client,data));});
        ClientPlatform.get().onJoin(()->send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.HELLO,UUID.randomUUID(),"",null,0,ClientPlatform.get().loader()+"-26.1.2;fragments=210;compat-fragments=107;magic-equipment=0")));
        ClientPlatform.get().onDisconnect(()->{sessionToken="";workshopAvailable=false;customCircuitAvailable=false;pendingWorkshopRequest=null;pendingWorkshopParent=null;refreshingSession=false;completionCircuits=java.util.List.of();completionRequests.clear();workbench=null;magicEquipment=null;pendingNameRequest=null;pendingNameParent=null;ArcSysDeveloperBridge.stopBridge();DesktopWorkspaceBridge.stop();});
        ClientPlatform.get().onStop(client -> DesktopWorkspaceBridge.stop());
        ClientPlatform.get().onTick(client -> {
            DesktopWorkspaceBridge.tick(workbench);
            tickWorkshopProbe(client);
            while (workbenchKey.consumeClick()) if (client.player != null) toggleWorkbench();
            while (hudKey.consumeClick()) if (client.player != null && client.screen == null) hudVisible = !hudVisible;
            while (radialKey.consumeClick()) {
                if (client.player == null || client.screen != null || sessionToken.isBlank()) continue;
                RadialSpellScreen screen = new RadialSpellScreen(null, sessionToken);
                client.setScreen(screen);
                send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EQUIPMENT_RING_REQ, UUID.randomUUID(), sessionToken, null, 0, ""));
            }
        });
        WorkspacePreview.initialize();
    }
    static void receive(net.minecraft.client.Minecraft client,byte[] data){
        try{
            var frame=SpellForgeProtocol.decode(data);
            if(frame.type()==SpellForgeProtocol.Type.ERROR&&frame.payload().equals("INVALID_SESSION")&&!refreshingSession){refreshingSession=true;send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.HELLO,UUID.randomUUID(),"",null,0,ClientPlatform.get().loader()+"-26.1.2;fragments=210;compat-fragments=107;magic-equipment=0"));}
            if(frame.type()==SpellForgeProtocol.Type.HELLO_ACK){sessionToken=frame.sessionToken();customCircuitAvailable=frame.payload().contains("custom-view=1");refreshingSession=false;workshopAvailable=frame.payload().contains("workshop=1");}
            if(client.screen instanceof CustomCircuitScreen view&&view.accept(frame))return;
            if(frame.type()==SpellForgeProtocol.Type.CUSTOM_CIRCUIT_DATA)return;
            if(client.screen instanceof ForgeWorkshopScreen workshop && workshop.accept(frame))return;
            if(!frame.sessionToken().isBlank()&&!frame.sessionToken().equals(sessionToken)){completionCircuits=java.util.List.of();completionRequests.clear();}
            if(acceptWorkshopProbe(client,frame))return;
            if(frame.type()==SpellForgeProtocol.Type.ERROR&&completionRequests.consume(frame.requestId()))return;
            if(ArcSysDeveloperBridge.forward(frame))return;
            if(frame.type()==SpellForgeProtocol.Type.MAGIC_EQUIP_OPEN&&net.monacraft.spellforge.model.MagicEquipmentRetirement.RETIRED){if(client.player!=null)client.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal("魔術装備は廃止されました。通常魔術は /msf open から利用できます"),false);return;}
            if(frame.type()==SpellForgeProtocol.Type.MAGIC_EQUIP_OPEN){sessionToken=frame.sessionToken();magicEquipment=new MagicEquipmentScreen(client.screen,sessionToken,frame.payload());client.setScreen(magicEquipment);return;}
            if(magicEquipment!=null&&(frame.type()==SpellForgeProtocol.Type.MAGIC_EQUIP_DATA||frame.type()==SpellForgeProtocol.Type.ERROR)&&magicEquipment.accept(frame))return;

            if (frame.type() == SpellForgeProtocol.Type.ERROR && frame.requestId().equals(pendingNameRequest)) { pendingNameRequest = null; pendingNameParent = null; }
            if(client.screen instanceof SpellNameScreen naming && naming.accept(frame)) return;
            if(!frame.sessionToken().isBlank())sessionToken=frame.sessionToken();
            if(frame.type()==SpellForgeProtocol.Type.HELLO_ACK){
                sessionToken=frame.sessionToken();
            }else if(frame.type()==SpellForgeProtocol.Type.EQUIPMENT_RING_DATA){
                if(client.screen instanceof RadialSpellScreen screen) screen.accept(frame);
            }else if(frame.type()==SpellForgeProtocol.Type.OPEN_EDITOR){
                Circuit circuit=GSON.fromJson(frame.payload(),Circuit.class);
                if (pendingNameRequest != null && client.screen == pendingNameParent && System.currentTimeMillis() < pendingNameDeadline
                        && (pendingNameCircuit == null || pendingNameCircuit.equals(circuit.circuitId()))) {
                    var parent = pendingNameParent; pendingNameRequest = null; pendingNameParent = null;
                    client.setScreen(new SpellNameScreen(parent, circuit, frame.sessionToken()));
                } else {
                    if(workbench!=null&&workbench.resumes(circuit)){client.setScreen(workbench);}
                    else if(workbench!=null&&workbench.hasUnsavedEdits()){
                        var previous=workbench;var parent=client.screen;
                        client.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(confirmed->{if(confirmed){workbench=new SpellForgeScreen(parent,circuit,frame.sessionToken());client.setScreen(workbench);}else client.setScreen(previous);},net.minecraft.network.chat.Component.literal("未保存の術式があります"),net.minecraft.network.chat.Component.literal("未保存の変更を破棄して別の術式を開きますか？")));
                    }else{workbench = new SpellForgeScreen(client.screen,circuit,frame.sessionToken());client.setScreen(workbench);}
                }
            }else if(frame.type()==SpellForgeProtocol.Type.CIRCUIT_LIBRARY){
                CircuitLibrary completionLibrary=GSON.fromJson(frame.payload(),CircuitLibrary.class);completionCircuits=java.util.List.copyOf(completionLibrary.circuits());
                if(completionRequests.consume(frame.requestId()))return;
                if(client.screen instanceof ForgeLibraryScreen screen) { screen.accept(frame); return; }
                CircuitLibrary library=GSON.fromJson(frame.payload(),CircuitLibrary.class);
                net.minecraft.client.gui.screens.Screen parent=client.screen;
                if(parent instanceof SpellLibraryScreen screen)parent=screen.parentScreen();
                else if(parent instanceof SpellForgeScreen screen)parent=screen.parentScreen();
                if(parent instanceof ForgeLibraryScreen screen){screen.accept(frame);client.setScreen(screen);return;}
                client.setScreen(new ForgeLibraryScreen(parent,library,frame.sessionToken()));
            }else if(workbench != null && (frame.circuitId() == null || workbench.circuitId().equals(frame.circuitId())) && (frame.type() == SpellForgeProtocol.Type.EDITOR_DATA || frame.type() == SpellForgeProtocol.Type.SAVE_RESULT
                    || frame.type() == SpellForgeProtocol.Type.VALIDATE_RESULT || frame.type() == SpellForgeProtocol.Type.CONFLICT || frame.type() == SpellForgeProtocol.Type.ERROR && workbench.desktopWriting()))workbench.accept(frame);
            else if(client.screen instanceof SpellForgeScreen screen)screen.accept(frame);
            else if(client.screen instanceof ArcCoreScreen screen)screen.accept(frame);
            else if(client.screen instanceof ArcCodeEditorScreen screen)screen.accept(frame);
            else if(client.screen instanceof SpellLibraryScreen screen)screen.accept(frame);
            else if(client.screen instanceof ForgeLibraryScreen screen)screen.accept(frame);
            else if(client.screen instanceof ForgeEquipmentScreen screen)screen.accept(frame);
            else if(workbench != null && workbench.playing())workbench.accept(frame);
        }catch(Exception ignored){}
    }
    static void requestRename(UUID id, net.minecraft.client.gui.screens.Screen parent, String token) {
        pendingNameRequest = UUID.randomUUID(); pendingNameParent = parent; pendingNameCircuit = id; pendingNameDeadline = System.currentTimeMillis() + 15000;
        send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.CIRCUIT_OPEN_REQ, pendingNameRequest, token, id, 0, ""));
    }
    static void requestCreate(ForgeLibraryScreen parent, String token) {
        pendingNameRequest = UUID.randomUUID(); pendingNameParent = parent; pendingNameCircuit = null; pendingNameDeadline = System.currentTimeMillis() + 15000;
        send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.CIRCUIT_CREATE_REQ, pendingNameRequest, token, null, 0, ""));
    }
    static void acceptNamedCircuit(SpellForgeProtocol.Frame frame) {
        if (workbench != null && workbench.circuitId().equals(frame.circuitId())) workbench.accept(frame);
    }
    private static java.util.function.Consumer<SpellForgeProtocol.Frame> previewTransport;
    static void previewTransport(java.util.function.Consumer<SpellForgeProtocol.Frame> transport) {
        if (ClientPlatform.get().development() && Boolean.getBoolean("monaspellforge.preview")) previewTransport = transport;
    }
    static boolean connected() { return previewTransport != null || ClientPlatform.get().canSend(); }
    static void send(SpellForgeProtocol.Frame frame){frame=EditorSessionFrames.current(frame,sessionToken);if(previewTransport != null) { previewTransport.accept(frame); return; } if(ClientPlatform.get().canSend())ClientPlatform.get().send(SpellForgeProtocol.encode(frame));}
    static String json(Object object){return GSON.toJson(object);}
    static <T> T fromJson(String json,Class<T> type){return GSON.fromJson(json,type);}
    static Gson gson(){return GSON;}
    static void openMagicEquipment(){var client=Minecraft.getInstance();if(client.player!=null)client.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal("魔術装備は廃止されました。通常魔術は /msf open から利用できます"),false);}
    static void keepWorkbench(SpellForgeScreen screen) { workbench = screen; }
    static boolean isWorkbenchKey(net.minecraft.client.input.KeyEvent event) { return workbenchKey != null && workbenchKey.matches(event); }
    static void toggleWorkbench() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || System.currentTimeMillis() - lastWorkbenchToggle < 250) return;
        lastWorkbenchToggle = System.currentTimeMillis();
        if (client.screen instanceof SpellForgeScreen screen) { screen.enterPlay(); return; }
        if (client.screen != null) return;
        if (workbench != null) workbench.resumeEditing();
        else if (!sessionToken.isBlank()) send(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.CIRCUIT_LIBRARY_REQ, UUID.randomUUID(), sessionToken, null, 0, ""));
    }
    static boolean radialKeyDown(){
        if(radialKey == null || radialKey.isUnbound())return false;
        var key=InputConstants.getKey(radialKey.saveString());
        var window=Minecraft.getInstance().getWindow();
        if(!window.isFocused())return false;
        if(key.getType()==InputConstants.Type.MOUSE)return org.lwjgl.glfw.GLFW.glfwGetMouseButton(window.handle(),key.getValue())==org.lwjgl.glfw.GLFW.GLFW_PRESS;
        return InputConstants.isKeyDown(window,key.getValue());
    }
}
