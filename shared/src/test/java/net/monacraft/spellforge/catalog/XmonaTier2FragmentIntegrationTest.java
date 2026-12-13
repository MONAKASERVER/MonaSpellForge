package net.monacraft.spellforge.catalog;

import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class XmonaTier2FragmentIntegrationTest {

    private static CircuitNode node(UUID id, int slot, String fragmentId, int level) {
        return new CircuitNode(id, slot, UUID.randomUUID(), fragmentId, level, Map.of(), slot * 40.0, 0.0);
    }

    @Test
    void all22XmonaTier2FragmentsHave5LevelsAndExactSection11Values() {
        FragmentCatalog catalog = FragmentCatalog.defaults();
        assertEquals(22, FragmentCatalog.XMONA_TIER2_IDS.size());

        int totalLevelDefs = 0;
        for (String id : FragmentCatalog.XMONA_TIER2_IDS) {
            FragmentDefinition def = catalog.get(id);
            assertNotNull(def, "Missing X-MONA fragment: " + id);
            assertEquals(5, def.maxLevel(), "Must have Lv.I..V: " + id);
            assertEquals(5, def.levels().size());
            totalLevelDefs += def.levels().size();
        }
        assertEquals(110, totalLevelDefs);

        assertEquals(35.0, catalog.get("ABSOLUTE_ZERO").levels().get(5).power(), 1e-6);
        assertEquals(0.70, catalog.get("FROST_SHATTER").levels().get(5).power(), 1e-6);
        assertEquals(0.35, catalog.get("THERMAL_STOP").levels().get(5).power(), 1e-6);
        assertEquals(6.0, catalog.get("SOUL_FLAME").levels().get(5).duration(), 1e-6);
        assertEquals(20.0, catalog.get("SOUL_STORAGE").levels().get(5).power(), 1e-6);
        assertEquals(0.08, catalog.get("SOUL_RELEASE").levels().get(5).power(), 1e-6);
        assertEquals(1.50, catalog.get("GOLDEN_STAR").levels().get(5).power(), 1e-6);
        assertEquals(6.0, catalog.get("STAR_CROWN").levels().get(5).power(), 1e-6);
        assertEquals(1.60, catalog.get("STELLAR_CORE").levels().get(5).power(), 1e-6);
        assertEquals(0.5, catalog.get("DELAYED_DETONATION").levels().get(1).duration(), 1e-6);
        assertEquals(5.0, catalog.get("DELAYED_DETONATION").levels().get(5).duration(), 1e-6);
        assertEquals(1.0, catalog.get("ARMAMENT_SHIFT").levels().get(5).duration(), 1e-6);
        assertEquals(0.60, catalog.get("CORE_LINK").levels().get(5).power(), 1e-6);
    }

    @Test
    void transformLinkBeamCircuitCompilesCleanly() {
        FragmentCatalog catalog = FragmentCatalog.defaults();
        CircuitCompiler compiler = new CircuitCompiler(catalog);

        UUID trig = UUID.randomUUID();
        UUID elem = UUID.randomUUID();
        UUID shape = UUID.randomUUID();

        Circuit circuit = new Circuit(
                UUID.randomUUID(), UUID.randomUUID(), "TransformLinkBeam", 1, 1,
                List.of(
                        node(trig, 0, "ARMAMENT_SHIFT", 5),
                        node(elem, 1, "ABSOLUTE_ZERO", 5),
                        node(shape, 2, "BEAM", 4)
                ),
                List.of(
                        new CircuitEdge(UUID.randomUUID(), trig, "exec_out", elem, "exec_in"),
                        new CircuitEdge(UUID.randomUUID(), elem, "exec_out", shape, "exec_in"),
                        new CircuitEdge(UUID.randomUUID(), elem, "element", shape, "element")
                ),
                Instant.now(), Instant.now()
        );

        CompilationResult res = compiler.compile(circuit);
        assertTrue(res.valid(), "Expected valid circuit, issues: " + res.issues());
        assertNotNull(res.spell());
    }

    @Test
    void causalChainBombardmentCircuitCompilesCleanly() {
        FragmentCatalog catalog = FragmentCatalog.defaults();
        CircuitCompiler compiler = new CircuitCompiler(catalog);

        UUID trig = UUID.randomUUID();
        UUID delay = UUID.randomUUID();
        UUID elem = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        UUID shape = UUID.randomUUID();

        Circuit circuit = new Circuit(
                UUID.randomUUID(), UUID.randomUUID(), "CausalBombardment", 1, 1,
                List.of(
                        node(trig, 0, "RIGHT_CLICK", 1),
                        node(delay, 1, "DELAYED_DETONATION", 3),
                        node(elem, 2, "STELLAR_CORE", 5),
                        node(target, 3, "CAUSAL_LINK", 5),
                        node(shape, 4, "BURST", 5)
                ),
                List.of(
                        new CircuitEdge(UUID.randomUUID(), trig, "exec_out", delay, "exec_in"),
                        new CircuitEdge(UUID.randomUUID(), delay, "exec_out", elem, "exec_in"),
                        new CircuitEdge(UUID.randomUUID(), elem, "exec_out", shape, "exec_in"),
                        new CircuitEdge(UUID.randomUUID(), elem, "element", shape, "element"),
                        new CircuitEdge(UUID.randomUUID(), target, "entity", shape, "entity")
                ),
                Instant.now(), Instant.now()
        );

        CompilationResult res = compiler.compile(circuit);
        assertTrue(res.valid(), "Expected valid circuit, issues: " + res.issues());
        assertNotNull(res.spell());
    }
}
