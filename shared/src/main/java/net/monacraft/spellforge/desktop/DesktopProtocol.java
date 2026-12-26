package net.monacraft.spellforge.desktop;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Local companion protocol. Paper credentials never leave the Minecraft client. */
public final class DesktopProtocol {
  public static final int VERSION = 1, MAX_LINE_BYTES = 2_000_000;

  public record Packet(String type, UUID id, String payload) {}

  public record Command(long version, String action, Circuit circuit, UUID node) {}

  public record Snapshot(
      long version,
      Circuit circuit,
      List<OwnedFragment> palette,
      boolean operator,
      Map<String, String> customNames,
      String status,
      List<ValidationIssue> issues,
      boolean busy,
      boolean dirty) {
    public Snapshot {
      palette = List.copyOf(palette);
      customNames = Map.copyOf(customNames);
      issues = List.copyOf(issues);
    }
  }

  private DesktopProtocol() {}
}
