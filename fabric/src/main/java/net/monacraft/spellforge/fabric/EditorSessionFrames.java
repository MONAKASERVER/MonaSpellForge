package net.monacraft.spellforge.fabric;

import net.monacraft.spellforge.protocol.SpellForgeProtocol;

final class EditorSessionFrames {
  static SpellForgeProtocol.Frame current(SpellForgeProtocol.Frame frame, String token) {
    if (frame.type() == SpellForgeProtocol.Type.HELLO || token == null || token.isBlank())
      return frame;
    return new SpellForgeProtocol.Frame(
        frame.type(),
        frame.requestId(),
        token,
        frame.circuitId(),
        frame.baseRevision(),
        frame.payload());
  }

  private EditorSessionFrames() {}
}
