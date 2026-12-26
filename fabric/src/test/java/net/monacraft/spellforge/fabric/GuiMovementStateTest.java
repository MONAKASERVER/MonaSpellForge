package net.monacraft.spellforge.fabric;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuiMovementStateTest {
    private static final GuiMovementState.Keys MOVE = new GuiMovementState.Keys(true, false, false, true, true, false, true);
    @Test void movesInsideMenuButNotWhileTypingOrUnfocused() {
        var state = new GuiMovementState();
        assertEquals(MOVE, state.update(true, false, false, true, MOVE));
        assertEquals(GuiMovementState.Keys.NONE, state.update(true, false, true, true, MOVE));
        assertEquals(MOVE, state.update(true, false, false, true, MOVE));
        assertEquals(GuiMovementState.Keys.NONE, state.update(true, false, false, false, MOVE));
        assertNull(state.update(false, false, false, true, MOVE));
    }
    @Test void closingMenuKeepsHeldMovementUntilReleaseWithoutSticking() {
        var state = new GuiMovementState(); state.update(true, false, false, true, MOVE);
        assertEquals(MOVE, state.update(false, false, false, true, MOVE));
        assertNull(state.update(false, false, false, true, GuiMovementState.Keys.NONE));
        assertNull(state.update(false, false, false, true, MOVE));
    }
    @Test void vanillaInventoryNeverForwardsMovement() {
        var state = new GuiMovementState(); state.update(true, false, false, true, MOVE);
        assertNull(state.update(false, true, false, true, MOVE));
        assertNull(state.update(false, false, false, true, MOVE));
        state.update(true, false, false, true, MOVE); state.reset();
        assertNull(state.update(false, false, false, true, MOVE));
    }
}
