package net.monacraft.spellforge.protocol;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SpellForgeProtocolTest {
    @Test void readonlyCircuitMessagesKeepPreviousOrdinalsAndRoundTrip() throws Exception {
        assertEquals(34,SpellForgeProtocol.Type.WORKSHOP_REQ.ordinal());
        for(var type:new SpellForgeProtocol.Type[]{SpellForgeProtocol.Type.CUSTOM_CIRCUIT_REQ,SpellForgeProtocol.Type.CUSTOM_CIRCUIT_DATA}){
            var frame=new SpellForgeProtocol.Frame(type,UUID.randomUUID(),"view-session",null,1,"保存済み内部回路");assertEquals(frame,SpellForgeProtocol.decode(SpellForgeProtocol.encode(frame)));
        }
    }

    @Test void roundTripsFrame() throws Exception {
        var frame = new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.SAVE_REQ, UUID.randomUUID(), "token", UUID.randomUUID(), 42, "{\"x\":1}");
        assertEquals(frame, SpellForgeProtocol.decode(SpellForgeProtocol.encode(frame)));
    }

    @Test void rejectsOversizedPacket() {
        assertThrows(IOException.class, () -> SpellForgeProtocol.decode(new byte[SpellForgeProtocol.MAX_PACKET_BYTES + 1]));
    }

    @Test void equipmentExtensionPreservesOldClientOrdinalsAndJapanesePayload() throws Exception {
        assertEquals(23, SpellForgeProtocol.Type.ARC_FILE_IMPORT_RESULT.ordinal());
        assertEquals(24, SpellForgeProtocol.Type.EQUIPMENT_RING_REQ.ordinal());
        for (var type : new SpellForgeProtocol.Type[]{SpellForgeProtocol.Type.EQUIPMENT_MANAGE_REQ,
                SpellForgeProtocol.Type.EQUIPMENT_MANAGE_ACTION, SpellForgeProtocol.Type.EQUIPMENT_MANAGE_DATA}) {
            var frame = new SpellForgeProtocol.Frame(type, UUID.randomUUID(), "equipment-session", null, 0,
                    "{\"instanceId\":\"wand-1\",\"name\":\"星辰の炎\",\"action\":\"bind\"}");
            assertEquals(frame, SpellForgeProtocol.decode(SpellForgeProtocol.encode(frame)));
        }
    }

    @Test void editorDataWasAppendedWithoutChangingExistingOrdinals() throws Exception {
        assertEquals(2, SpellForgeProtocol.Type.OPEN_EDITOR.ordinal());
        assertEquals(11, SpellForgeProtocol.Type.PING.ordinal());
        assertEquals(12, SpellForgeProtocol.Type.EDITOR_DATA.ordinal());
        assertEquals(21, SpellForgeProtocol.Type.STOW_NODE_REQ.ordinal());
        var frame = new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EDITOR_DATA, UUID.randomUUID(),
                "token", UUID.randomUUID(), 7, "{\"fragments\":[]}");
        assertEquals(frame, SpellForgeProtocol.decode(SpellForgeProtocol.encode(frame)));
    }
}
