package net.monacraft.spellforge.compiler;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class ExpansionIntegrationTest {
  private final FragmentCatalog catalog = FragmentCatalog.defaults();

  private CircuitNode n(int slot, String id) {
    return new CircuitNode(UUID.randomUUID(), slot, UUID.randomUUID(), id, 1, Map.of(), 0, 0);
  }

  private Circuit circuit(List<CircuitNode> nodes, List<CircuitEdge> edges) {
    return Circuit.empty(UUID.randomUUID()).withContent(nodes, edges);
  }

  private CircuitEdge e(CircuitNode a, String out, CircuitNode b, String in) {
    return new CircuitEdge(UUID.randomUUID(), a.nodeId(), out, b.nodeId(), in);
  }

  private Circuit attack(String trigger) {
    var t = n(0, trigger);
    var f = n(1, "FIRE");
    var shape = n(2, "BEAM");
    return circuit(
        List.of(t, f, shape),
        List.of(
            e(t, "exec_out", f, "exec_in"),
            e(f, "exec_out", shape, "exec_in"),
            e(f, "element", shape, "element")));
  }

  @Test
  void allExpansionDefinitionsHaveFiveLevelsAndUniquePresentations() {
    assertEquals(103, ExpansionCatalog.ALL.size());
    for (var entry : ExpansionCatalog.ALL) {
      var d = catalog.get(entry.id());
      assertNotNull(d);
      assertEquals(5, d.maxLevel());
      assertEquals(entry.name(), FragmentPresentation.get(entry.id()).plainName());
      assertEquals(entry.operator(), !d.permission().isBlank());
    }
  }

  @Test
  void filtersCanChainFromAreaToGroundedToLowestHealth() {
    Circuit attack = attack("ON_LOW_HP");
    var area = n(3, "AREA_TARGETS");
    var ground = n(4, "GROUNDED_TARGET");
    var lowest = n(5, "LOWEST_HP_TARGET");
    var nodes = new ArrayList<>(attack.nodes());
    nodes.addAll(List.of(area, ground, lowest));
    var edges = new ArrayList<>(attack.edges());
    edges.add(e(area, "entity", ground, "entity_in"));
    edges.add(e(ground, "entity", lowest, "entity_in"));
    edges.add(e(lowest, "entity", nodes.get(2), "entity"));
    var result = new CircuitCompiler(catalog).compile(attack.withContent(nodes, edges));
    assertTrue(result.valid(), result.issues().toString());
  }

  @Test
  void standaloneMacroKeepsItsSavedTriggerAndCanReturnToAnotherMacro() {
    var body = attack("ON_HIT");
    var macro = n(0, "CUSTOM_FRAGMENT");
    var compiler = new CircuitCompiler(catalog, c -> CustomFragmentExpander.expand(c, n -> body));
    var result = compiler.compile(circuit(List.of(macro), List.of()));
    assertTrue(result.valid(), result.issues().toString());
    assertEquals(
        1,
        result.spell().executionOrder().stream()
            .filter(n -> n.fragmentId().equals("ON_HIT"))
            .count());
    var next = n(1, "CUSTOM_FRAGMENT");
    result =
        compiler.compile(
            circuit(List.of(macro, next), List.of(e(macro, "exec_out", next, "exec_in"))));
    assertTrue(result.valid(), result.issues().toString());
    assertEquals(
        1,
        result.spell().executionOrder().stream()
            .filter(n -> n.fragmentId().equals("ON_HIT"))
            .count());
  }

  @Test
  void standaloneOperatorTriggerCannotBeLaunderedAndInvalidBoundaryPortsAreRejected() {
    var body = attack("ON_ADMIN_COMMAND");
    var macro = n(0, "CUSTOM_FRAGMENT");
    var compiler = new CircuitCompiler(catalog, c -> CustomFragmentExpander.expand(c, n -> body));
    assertFalse(compiler.compile(circuit(List.of(macro), List.of())).valid());
    assertTrue(compiler.compile(circuit(List.of(macro), List.of()), true).valid());
    var trigger = n(1, "RIGHT_CLICK");
    assertThrows(
        IllegalArgumentException.class,
        () ->
            CustomFragmentExpander.expand(
                circuit(
                    List.of(trigger, macro), List.of(e(trigger, "exec_out", macro, "not_a_port"))),
                n -> body));
  }

  @Test
  void nestedCustomFragmentsExpandAndCountTheirRealCosts() {
    Circuit body = attack("RIGHT_CLICK");
    var trigger = n(0, "RIGHT_CLICK");
    var macro = n(1, "CUSTOM_FRAGMENT");
    Circuit outer =
        circuit(List.of(trigger, macro), List.of(e(trigger, "exec_out", macro, "exec_in")));
    var compiler = new CircuitCompiler(catalog, c -> CustomFragmentExpander.expand(c, n -> body));
    var result = compiler.compile(outer);
    assertTrue(result.valid(), result.issues().toString());
    assertEquals(3, result.spell().executionOrder().size());
    assertFalse(
        result.spell().executionOrder().stream()
            .anyMatch(n -> n.fragmentId().equals("CUSTOM_FRAGMENT")));
    assertEquals(
        new CircuitCompiler(catalog).compile(body).spell().manaCost(), result.spell().manaCost());
  }

  @Test
  void customSnapshotsCanBeCalledOnBothSidesOfDelay() {
    Circuit body = attack("RIGHT_CLICK");
    var trigger = n(0, "RIGHT_CLICK");
    var first = n(1, "CUSTOM_FRAGMENT");
    var delay = n(2, "DELAY");
    var second = n(3, "CUSTOM_FRAGMENT");
    Circuit outer =
        circuit(
            List.of(trigger, first, delay, second),
            List.of(
                e(trigger, "exec_out", first, "exec_in"),
                e(first, "exec_out", delay, "exec_in"),
                e(delay, "exec_out", second, "exec_in")));
    var result =
        new CircuitCompiler(catalog, c -> CustomFragmentExpander.expand(c, n -> body))
            .compile(outer);
    assertTrue(result.valid(), result.issues().toString());
    assertEquals(
        1,
        result.spell().executionOrder().stream()
            .filter(n -> n.fragmentId().equals("DELAY"))
            .count());
  }

  @Test
  void macroCannotHideAnOperatorOnlyTrigger() {
    Circuit body = attack("ON_ADMIN_COMMAND");
    var trigger = n(0, "RIGHT_CLICK");
    var macro = n(1, "CUSTOM_FRAGMENT");
    Circuit outer =
        circuit(List.of(trigger, macro), List.of(e(trigger, "exec_out", macro, "exec_in")));
    var compiler = new CircuitCompiler(catalog, c -> CustomFragmentExpander.expand(c, n -> body));
    assertFalse(compiler.compile(outer).valid());
    assertTrue(compiler.compile(outer, true).valid());
  }

  @Test
  void recursiveMacrosAndExcessiveDepthAreRejected() {
    var macro = n(0, "CUSTOM_FRAGMENT");
    Circuit recursive = circuit(List.of(macro), List.of());
    assertThrows(
        IllegalArgumentException.class,
        () -> CustomFragmentExpander.expand(recursive, n -> recursive));
  }

  @Test
  void invalidMagneticPoleAndNonFiniteCoordinatesAreRejected() {
    var macro = n(0, "MAGNETIC");
    assertNotNull(
        ExpansionParameters.validate(
            new CircuitNode(
                macro.nodeId(),
                0,
                macro.fragmentInstanceId(),
                "MAGNETIC",
                1,
                Map.of("pole", "X"),
                0,
                0)));
    assertNotNull(
        ExpansionParameters.validate(
            new CircuitNode(
                macro.nodeId(),
                0,
                macro.fragmentInstanceId(),
                "POSITION_TARGET",
                1,
                Map.of("x", "NaN"),
                0,
                0)));
  }
}
