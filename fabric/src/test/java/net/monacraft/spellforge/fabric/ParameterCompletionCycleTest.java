package net.monacraft.spellforge.fabric;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.catalog.ParameterSuggestions;
import org.junit.jupiter.api.Test;

class ParameterCompletionCycleTest {
  List<ParameterSuggestions.Option> options =
      List.of(
          new ParameterSuggestions.Option("follow", "追従"),
          new ParameterSuggestions.Option("attack", "攻撃"),
          new ParameterSuggestions.Option("defend", "防衛"));

  @Test
  void tabCyclesAndWrapsWithoutFilteringInsertedCandidate() {
    var c = new ParameterCompletionCycle("command", "", 0, options);
    assertEquals("follow", c.cycle(false).text());
    assertEquals("attack", c.cycle(false).text());
    assertEquals("defend", c.cycle(false).text());
    assertEquals("follow", c.cycle(false).text());
    assertEquals("defend", c.cycle(true).text());
  }

  @Test
  void firstShiftTabSelectsLastCandidate() {
    var c = new ParameterCompletionCycle("command", "", 0, options);
    assertEquals("defend", c.cycle(true).text());
    assertEquals("attack", c.cycle(true).text());
  }

  @Test
  void selectingACandidatePreservesOtherCommaSeparatedEntries() {
    var c =
        new ParameterCompletionCycle(
            "restricted",
            "FIRE, A, TARGET",
            7,
            List.of(new ParameterSuggestions.Option("AREA_TARGETS", "範囲")));
    assertEquals("FIRE,AREA_TARGETS,TARGET", c.select(0).text());
    assertEquals("FIRE,AREA_TARGETS,TARGET", c.cycle(false).text());
  }
}
