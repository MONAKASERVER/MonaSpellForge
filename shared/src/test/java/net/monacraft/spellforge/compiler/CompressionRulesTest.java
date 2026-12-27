package net.monacraft.spellforge.compiler;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class CompressionRulesTest {
  private final FragmentCatalog catalog = FragmentCatalog.defaults();

  private Circuit recipe() {
    var r = StarterCircuitTemplates.ALL.getFirst();
    return StarterCircuitTemplates.create(
        r,
        UUID.randomUUID(),
        r.fragments().stream().map(id -> new OwnedFragment(UUID.randomUUID(), id, 1)).toList());
  }

  @Test
  void allThreeTemplatesCompileWithRealPorts() {
    for (var r : StarterCircuitTemplates.ALL) {
      var c =
          StarterCircuitTemplates.create(
              r,
              UUID.randomUUID(),
              r.fragments().stream()
                  .map(id -> new OwnedFragment(UUID.randomUUID(), id, 1))
                  .toList());
      var v = new CircuitCompiler(catalog).compile(c);
      assertTrue(v.valid(), r.id() + v.issues());
    }
  }

  @Test
  void reductionIs35PercentWithUpwardRounding() {
    assertEquals(325, CompressionRules.discounted(500));
    assertEquals(1, CompressionRules.discounted(1));
    assertEquals(0, CompressionRules.discounted(0));
    assertThrows(IllegalArgumentException.class, () -> CompressionRules.discounted(Double.NaN));
  }

  @Test
  void accepts25Rejects26AndNested() {
    var c = recipe();
    var nodes = new ArrayList<CircuitNode>();
    for (int i = 0; i < 25; i++)
      nodes.add(
          new CircuitNode(UUID.randomUUID(), i, UUID.randomUUID(), "FIRE", 1, Map.of(), 0, 0));
    assertDoesNotThrow(() -> CompressionRules.requireBody(c.withContent(nodes, List.of())));
    nodes.add(new CircuitNode(UUID.randomUUID(), 25, UUID.randomUUID(), "FIRE", 1, Map.of(), 0, 0));
    assertThrows(
        IllegalArgumentException.class,
        () -> CompressionRules.requireBody(c.withContent(nodes, List.of())));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            CompressionRules.requireBody(
                c.withContent(
                    List.of(
                        new CircuitNode(
                            UUID.randomUUID(),
                            0,
                            UUID.randomUUID(),
                            "CUSTOM_FRAGMENT",
                            1,
                            Map.of(),
                            0,
                            0)),
                    List.of())));
  }

  @Test
  void clientCannotSpoofPrepaidMana() {
    Circuit c = recipe();
    var normal = new CircuitCompiler(catalog).compile(c);
    var nodes =
        c.nodes().stream()
            .map(n ->
                new CircuitNode(
                    n.nodeId(),
                    n.slotIndex(),
                    n.fragmentInstanceId(),
                    n.fragmentId(),
                    n.level(),
                    Map.of("macro_instance", "fake", "macro_fixed_mana", "0"),
                    n.uiX(),
                    n.uiY()))
            .toList();
    assertEquals(
        normal.spell().manaCost(),
        new CircuitCompiler(catalog).compile(c.withContent(nodes, c.edges())).spell().manaCost());
  }

  @Test
  void serverResolvedBodyChargesDiscountAndFullRuntime() {
    Circuit body = recipe();
    var source = new CircuitCompiler(catalog).compile(body);
    double cost = CompressionRules.discounted(source.spell().manaCost());
    var ns = new ArrayList<>(body.nodes());
    var n = ns.get(1);
    ns.set(
        1,
        new CircuitNode(
            n.nodeId(),
            n.slotIndex(),
            n.fragmentInstanceId(),
            n.fragmentId(),
            n.level(),
            Map.of("macro_fixed_mana", Double.toString(cost)),
            0,
            0));
    Circuit trusted = body.withContent(ns, body.edges());
    var t = body.nodes().getFirst();
    var macro =
        new CircuitNode(
            UUID.randomUUID(), 1, UUID.randomUUID(), "CUSTOM_FRAGMENT", 1, Map.of(), 0, 0);
    Circuit outer =
        Circuit.empty(body.ownerId())
            .withContent(
                List.of(t, macro),
                List.of(
                    new CircuitEdge(
                        UUID.randomUUID(), t.nodeId(), "exec_out", macro.nodeId(), "exec_in")));
    var compiled =
        new CircuitCompiler(catalog, c -> CustomFragmentExpander.expand(c, x -> trusted))
            .compile(outer);
    assertTrue(compiled.valid(), compiled.issues().toString());
    assertEquals(
        cost + catalog.get("RIGHT_CLICK").levels().get(1).manaCost(), compiled.spell().manaCost());
    assertEquals(source.spell().runtimeCost(), compiled.spell().runtimeCost());
  }
}
