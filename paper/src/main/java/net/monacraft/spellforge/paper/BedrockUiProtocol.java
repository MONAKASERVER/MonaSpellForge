package net.monacraft.spellforge.paper;

/** Unique resource-pack routing token; native form IDs and responses are unchanged. */
final class BedrockUiProtocol {
  static final String PREFIX = "MSFUI31 | ";
  static String title(String title, boolean jsonUi) {
    return (jsonUi ? PREFIX : "MonaSpellForge | ") + title;
  }
  private BedrockUiProtocol() {}
}
