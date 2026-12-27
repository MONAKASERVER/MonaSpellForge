package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EquipmentActivationBudgetTest {
  @Test
  void allEquipmentAndChainsShareAPlayerTickBudget() {
    var budget = new EquipmentActivationBudget(100, 150);
    UUID player = UUID.randomUUID();
    assertTrue(budget.consume(player, 10, 70, false));
    assertFalse(budget.consume(player, 10, 40, false));
    assertTrue(budget.consume(player, 10, 30, false));
    assertTrue(budget.consume(player, 11, 100, false));
  }

  @Test
  void globalBudgetAndOperatorExceptionAreExplicit() {
    var budget = new EquipmentActivationBudget(100, 150);
    assertTrue(budget.consume(UUID.randomUUID(), 10, 100, false));
    assertFalse(budget.consume(UUID.randomUUID(), 10, 51, false));
    assertTrue(budget.consume(UUID.randomUUID(), 10, 10000, true));
    assertFalse(budget.consume(UUID.randomUUID(), 10, -1, true));
  }

  @Test
  void defaultAllowsReported204AndOneMaximumLegalCircuit() {
    var budget =
        new EquipmentActivationBudget(
            EquipmentActivationBudget.DEFAULT_PLAYER_LIMIT,
            EquipmentActivationBudget.DEFAULT_SERVER_LIMIT);
    UUID owner = UUID.randomUUID();
    assertEquals(512, EquipmentActivationBudget.DEFAULT_PLAYER_LIMIT);
    assertTrue(budget.consume(owner, 1, 204, false));
    assertTrue(budget.consume(owner, 1, 308, false));
    assertFalse(budget.consume(owner, 1, 1, false));
    assertTrue(budget.consume(owner, 2, 512, false));
    assertFalse(budget.consume(owner, 3, 513, false));
  }

  @Test
  void defaultStillCapsMultiplePlayersAndOperatorBypassIsUnchanged() {
    var b = new EquipmentActivationBudget(512, 2048);
    for (int i = 0; i < 4; i++) assertTrue(b.consume(UUID.randomUUID(), 1, 512, false));
    assertFalse(b.consume(UUID.randomUUID(), 1, 1, false));
    assertTrue(b.consume(UUID.randomUUID(), 1, 10000, true));
    assertTrue(b.consume(UUID.randomUUID(), 2, 512, false));
  }

  @Test
  void rejectionExplainsCurrentCostAndRemainingBudgetsWithoutReserving() {
    UUID owner = UUID.randomUUID();
    var b = new EquipmentActivationBudget(512, 2048);
    assertTrue(b.consume(owner, 1, 204, false));
    String text = b.rejection(owner, 1, 400);
    assertTrue(text.contains("今回 400"));
    assertTrue(text.contains("308/512"));
    assertTrue(text.contains("1844/2048"));
    assertTrue(b.rejection(owner, 2, 400).contains("512/512"));
    assertTrue(b.consume(owner, 1, 308, false));
  }
}
