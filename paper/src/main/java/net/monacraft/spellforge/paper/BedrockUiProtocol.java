package net.monacraft.spellforge.paper;

/** Unique resource-pack routing token; native form IDs and responses are unchanged. */
final class BedrockUiProtocol {
  static final String PREFIX = "MSFUI31 | ";
  static final String WORKBENCH = "MSFW32 | ";

  static String workbenchTitle(String title, boolean jsonUi) {
    return (jsonUi ? WORKBENCH : "MonaSpellForge | ") + title;
  }

  static String title(String title, boolean jsonUi) {
    return (jsonUi ? PREFIX : "MonaSpellForge | ") + title;
  }

  private BedrockUiProtocol() {}
}
