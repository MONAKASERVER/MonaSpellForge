package net.monacraft.spellforge.paper;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class EquipmentSelectionsTest {
    @Test void switchingWeaponsAndPlayersPreservesEachSelection() {
        var selections = new EquipmentSelections(); UUID player = UUID.randomUUID(), other = UUID.randomUUID();
        List<String> slots = List.of("flame@3", "frost@9", "heal@1");
        selections.select(player, "wand", slots, 2);
        selections.select(player, "staff", slots, 1);
        assertEquals(2, selections.index(player, "wand", slots));
        assertEquals(1, selections.index(player, "staff", slots));
        assertEquals(0, selections.index(other, "wand", slots));
    }
    @Test void removingEarlierSlotAndUpdatingRevisionDoesNotSelectWrongSpell() {
        var selections = new EquipmentSelections(); UUID owner = UUID.randomUUID();
        selections.select(owner, "grimoire", List.of("flame@1", "heal@5", "ice@2"), 1);
        assertEquals(0, selections.index(owner, "grimoire", List.of("heal@6", "ice@2")));
        assertEquals(1, selections.index(owner, "grimoire", List.of("ice@2", "heal@7")));
        assertEquals(0, selections.index(owner, "grimoire", List.of("ice@2")));
    }
    @Test void invalidSelectionAndLogoutCannotLeakState() {
        var selections = new EquipmentSelections(); UUID owner = UUID.randomUUID(); List<String> slots = List.of("a@1", "b@1");
        selections.select(owner, "wand", slots, 1);
        selections.select(owner, "wand", slots, -1);
        assertEquals(1, selections.index(owner, "wand", slots));
        selections.remove(owner); assertEquals(0, selections.index(owner, "wand", slots));
        assertEquals(0, selections.index(owner, "missing", List.of()));
    }
}
