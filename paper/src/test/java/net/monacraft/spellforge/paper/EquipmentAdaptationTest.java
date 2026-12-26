package net.monacraft.spellforge.paper;

import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class EquipmentAdaptationTest {
    private final CircuitCompiler compiler = new CircuitCompiler(FragmentCatalog.defaults());
    @Test void orbAddsAConnectedOrbitWithoutBreakingAnExistingProjectile() {
        Circuit source = projectile("FIRE", 1);
        assertTrue(compiler.compile(source).valid());
        Circuit adapted = SpellEquipmentService.adapted(source, null, SpellEquipmentService.Kind.ORB);
        var result = compiler.compile(adapted);
        assertTrue(result.valid(), () -> result.issues().toString());
        assertTrue(result.spell().executionOrder().stream().anyMatch(node -> node.fragmentId().equals("ORBIT")));
        assertTrue(result.spell().manaCost() > compiler.compile(source).spell().manaCost());
        assertEquals(3, source.nodes().size());
    }
    @Test void elementalConversionClampsLevelsAndPreservesWiring() {
        Circuit source = projectile("SOUL_FLAME", 5);
        Circuit adapted = SpellEquipmentService.adapted(source, "FIRE", SpellEquipmentService.Kind.PHILOSOPHERS_STONE);
        assertTrue(compiler.compile(adapted).valid(), () -> compiler.compile(adapted).issues().toString());
        assertEquals(4, adapted.nodes().get(1).level());
        assertEquals(source.edges(), adapted.edges());
    }
    @Test void scepterConvertsRareElementsToHealingAndAddsAllyTarget() {
        var result = compiler.compile(SpellEquipmentService.adapted(projectile("SOUL_FLAME", 5), null, SpellEquipmentService.Kind.SCEPTER));
        assertTrue(result.valid(), () -> result.issues().toString());
        assertTrue(result.spell().executionOrder().stream().anyMatch(node -> node.fragmentId().equals("HEAL")));
        assertTrue(result.spell().executionOrder().stream().anyMatch(node -> node.fragmentId().equals("ALLIES")));
        assertTrue(result.spell().manaCost() >= 1000);
    }
    private Circuit projectile(String element, int level) {
        CircuitNode trigger = node(0, "RIGHT_CLICK", 1), magic = node(1, element, level), shape = node(2, "PROJECTILE", 1);
        Instant now = Instant.now();
        return new Circuit(UUID.randomUUID(), UUID.randomUUID(), "試験術式", 1, 1, List.of(trigger, magic, shape),
                List.of(edge(trigger, "exec_out", magic, "exec_in"), edge(magic, "exec_out", shape, "exec_in"), edge(magic, "element", shape, "element")), now, now);
    }
    private CircuitNode node(int slot, String id, int level) { return new CircuitNode(UUID.randomUUID(), slot, UUID.randomUUID(), id, level, Map.of(), slot, 0); }
    private CircuitEdge edge(CircuitNode a, String out, CircuitNode b, String in) { return new CircuitEdge(UUID.randomUUID(), a.nodeId(), out, b.nodeId(), in); }
}
