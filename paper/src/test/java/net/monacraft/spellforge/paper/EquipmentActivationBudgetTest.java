package net.monacraft.spellforge.paper;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;import java.util.*;
class EquipmentActivationBudgetTest {
 @Test void allEquipmentAndChainsShareAPlayerTickBudget(){var budget=new EquipmentActivationBudget(100,150);UUID player=UUID.randomUUID();assertTrue(budget.consume(player,10,70,false));assertFalse(budget.consume(player,10,40,false));assertTrue(budget.consume(player,10,30,false));assertTrue(budget.consume(player,11,100,false));}
 @Test void globalBudgetAndOperatorExceptionAreExplicit(){var budget=new EquipmentActivationBudget(100,150);assertTrue(budget.consume(UUID.randomUUID(),10,100,false));assertFalse(budget.consume(UUID.randomUUID(),10,51,false));assertTrue(budget.consume(UUID.randomUUID(),10,10000,true));assertFalse(budget.consume(UUID.randomUUID(),10,-1,true));}
}
