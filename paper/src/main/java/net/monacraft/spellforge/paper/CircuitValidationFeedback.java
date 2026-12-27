package net.monacraft.spellforge.paper;

import java.util.stream.Collectors;
import net.monacraft.spellforge.model.SpellModel.*;

final class CircuitValidationFeedback {
  static String invalid(Circuit circuit, CompilationResult result) {
    String detail =
        result.issues().stream()
            .filter(i -> i.severity() == Severity.ERROR)
            .limit(2)
            .map(i ->
                i.message()
                    + (i.suggestion() == null || i.suggestion().isBlank()
                        ? ""
                        : " → " + i.suggestion()))
            .collect(Collectors.joining(" / "));
    return "魔術回路が無効です（保存済み rev."
        + circuit.revision()
        + "）"
        + (detail.isBlank() ? "" : ": " + detail);
  }

  private CircuitValidationFeedback() {}
}
