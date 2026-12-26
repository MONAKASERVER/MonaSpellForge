package net.monacraft.spellforge.paper;

/** Server-owned source for a cast's actual mana cost. Never supplied by client messages. */
interface EquipmentFunding {
  boolean debit(double amount);

  void refund(double amount);

  double paid();
}
