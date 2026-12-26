package net.monacraft.spellforge;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import net.monacraft.spellforge.desktop.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class DesktopEditsTest {
  Circuit base = Circuit.empty(UUID.randomUUID());
  OwnedFragment owned = new OwnedFragment(UUID.randomUUID(), "FIRE", 1);

  Circuit with(UUID instance, Map<String, String> params) {
    return base.withContent(
        List.of(new CircuitNode(UUID.randomUUID(), 0, instance, "FIRE", 1, params, 1, 1)),
        List.of());
  }

  @Test
  void acceptsOwnedDraft() {
    assertDoesNotThrow(() ->
        DesktopEdits.validate(base, with(owned.instanceId(), Map.of()), List.of(owned), false));
  }

  @Test
  void rejectsForgedInstanceAndOperatorParameters() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            DesktopEdits.validate(base, with(UUID.randomUUID(), Map.of()), List.of(owned), false));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            DesktopEdits.validate(
                base,
                with(owned.instanceId(), Map.of("operator_mana_cost", "0")),
                List.of(owned),
                false));
  }

  @Test
  void rejectsStaleIdentity() {
    assertThrows(
        IllegalArgumentException.class,
        () -> DesktopEdits.validate(base, Circuit.empty(base.ownerId()), List.of(), true));
  }

  @Test
  void rejectsInvalidMana() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            DesktopEdits.validate(
                base,
                with(UUID.randomUUID(), Map.of("operator_mana_cost", "8193")),
                List.of(),
                true));
  }

  @Test
  void boundedWireAndTruncatedPackets() throws Exception {
    assertEquals("{}", DesktopWire.read(new ByteArrayInputStream("{}\n".getBytes())));
    assertNull(DesktopWire.read(new ByteArrayInputStream(new byte[0])));
    assertThrows(
        EOFException.class, () -> DesktopWire.read(new ByteArrayInputStream("{".getBytes())));
    assertThrows(
        IOException.class,
        () ->
            DesktopWire.read(
                new ByteArrayInputStream(new byte[DesktopProtocol.MAX_LINE_BYTES + 1])));
  }
}
