package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BedrockUiProtocolTest {
  @Test
  void nativeFallbackDoesNotActivateJsonUi() {
    assertFalse(BedrockUiProtocol.title("装備管理", false).contains(BedrockUiProtocol.PREFIX));
  }

  @Test
  void formNamesRemainReadableWithoutPack() {
    assertEquals("MSFUI31 | 魔術の命名", BedrockUiProtocol.title("魔術の命名", true));
  }

  @Test
  void workbenchHasDedicatedVersionedLayoutAndNativeFallback() {
    assertEquals("MSFW32 | 炎弾", BedrockUiProtocol.workbenchTitle("炎弾", true));
    assertFalse(
        BedrockUiProtocol.workbenchTitle("炎弾", false).contains(BedrockUiProtocol.WORKBENCH));
  }
}
