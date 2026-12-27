package net.monacraft.spellforge.model;

import java.util.UUID;
import net.monacraft.spellforge.model.SpellModel.Circuit;

/** Authorized, immutable view data. This is never accepted as an editable item or token. */
public record CustomCircuitView(UUID instanceId, String name, int revision, Circuit circuit) {}
