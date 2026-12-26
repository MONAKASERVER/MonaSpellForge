package net.monacraft.spellforge.fabric;

/** Holds physical movement through our menus, without changing vanilla toggle-key states. */
final class GuiMovementState {
    record Keys(boolean forward, boolean backward, boolean left, boolean right, boolean jump, boolean sneak, boolean sprint) {
        static final Keys NONE = new Keys(false, false, false, false, false, false, false);
        boolean any() { return forward || backward || left || right || jump || sneak || sprint; }
    }
    private boolean active;
    Keys update(boolean ownMenu, boolean otherMenu, boolean textFocused, boolean windowFocused, Keys physical) {
        if (!windowFocused) { active = false; return ownMenu ? Keys.NONE : null; }
        if (ownMenu) { active = true; return textFocused ? Keys.NONE : physical; }
        if (otherMenu) { active = false; return null; }
        if (active && physical.any()) return physical;
        active = false; return null;
    }
    void reset() { active = false; }
}
