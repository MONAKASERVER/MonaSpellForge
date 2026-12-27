package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CircuitActivationTest {
  @TempDir Path temp;

  private Circuit sample(UUID owner, boolean operatorOnly) {
    var empty = Circuit.empty(owner);
    var a =
        new CircuitNode(UUID.randomUUID(), 0, UUID.randomUUID(), "RIGHT_CLICK", 1, Map.of(), 0, 0);
    var b =
        new CircuitNode(
            UUID.randomUUID(),
            1,
            UUID.randomUUID(),
            "FIRE",
            1,
            operatorOnly ? Map.of("requires_operator", "true") : Map.of(),
            1,
            0);
    var c =
        new CircuitNode(UUID.randomUUID(), 2, UUID.randomUUID(), "PROJECTILE", 1, Map.of(), 2, 0);
    return empty.withContent(
        List.of(a, b, c),
        List.of(
            new CircuitEdge(UUID.randomUUID(), a.nodeId(), "exec_out", b.nodeId(), "exec_in"),
            new CircuitEdge(UUID.randomUUID(), b.nodeId(), "exec_out", c.nodeId(), "exec_in"),
            new CircuitEdge(UUID.randomUUID(), b.nodeId(), "element", c.nodeId(), "element")));
  }

  @Test
  void operatorValidationAndActivationUseTheSameAuthority() throws Exception {
    try (var db = new SpellDatabase(temp.resolve("op.sqlite"))) {
      var s = new DefaultCircuitService(db, new CircuitCompiler(FragmentCatalog.defaults()));
      var c = db.save(sample(UUID.randomUUID(), true), 0);
      assertTrue(s.validate(c, true).valid());
      assertFalse(s.validate(c).valid());
      db.setCircuitActive(c.circuitId(), c.ownerId(), false);
      assertFalse(s.setActive(c.circuitId(), c.ownerId(), true));
      assertTrue(s.setActive(c.circuitId(), c.ownerId(), true, true));
      assertFalse(s.setActive(c.circuitId(), UUID.randomUUID(), true, true));
      assertTrue(s.setActive(c.circuitId(), c.ownerId(), false, false));
      assertFalse(s.setActive(c.circuitId(), c.ownerId(), true, false));
    }
  }

  @Test
  void invalidStructureIsStillRejectedForOperatorsAndDescribed() throws Exception {
    try (var db = new SpellDatabase(temp.resolve("invalid.sqlite"))) {
      var s = new DefaultCircuitService(db, new CircuitCompiler(FragmentCatalog.defaults()));
      var original = sample(UUID.randomUUID(), false);
      var broken = original.withContent(original.nodes(), List.of());
      var c = db.save(broken, 0);
      db.setCircuitActive(c.circuitId(), c.ownerId(), false);
      assertFalse(s.setActive(c.circuitId(), c.ownerId(), true, true));
      String text = CircuitValidationFeedback.invalid(c, s.validate(c, true));
      assertTrue(text.contains("rev.1"));
      assertTrue(text.contains("exec_in"));
      assertTrue(text.contains("未接続"));
    }
  }
}
