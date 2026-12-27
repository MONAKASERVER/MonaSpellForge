package net.monacraft.spellforge.model;

/** The equipment subsystem is retired; immutable legacy records are retained for recovery. */
public final class MagicEquipmentRetirement {
  public static final boolean RETIRED = true;
  public static final String MESSAGE =
      "魔術装備は廃止されました。通常魔術は /msf open、旧装備の確認・MP回収は /msf equipmentrecover を使用してください";

  public static void reject() {
    throw new IllegalArgumentException(MESSAGE);
  }

  private MagicEquipmentRetirement() {}
}
