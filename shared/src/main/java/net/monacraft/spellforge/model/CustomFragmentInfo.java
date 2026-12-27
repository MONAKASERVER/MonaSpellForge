package net.monacraft.spellforge.model;

import java.util.*;
import net.monacraft.spellforge.compiler.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Public estimates from a server-resolved snapshot; never includes the private circuit body. */
public record CustomFragmentInfo(
    String name,
    String description,
    int revision,
    int nodes,
    double power,
    double dps,
    double fireRate,
    double mana,
    int runtimeCost,
    boolean approvedMana,
    boolean valid,
    String issue) {
  public static CustomFragmentInfo from(
      String name,
      String description,
      int revision,
      Circuit body,
      CompilationResult result,
      boolean approved) {
    if (!result.valid())
      return new CustomFragmentInfo(
          name,
          description,
          revision,
          body.nodes().size(),
          0,
          0,
          0,
          0,
          0,
          approved,
          false,
          result.issues().isEmpty() ? "内部回路を検証できません" : result.issues().getFirst().message());
    var m = SpellMetrics.calculate(result.spell());
    return new CustomFragmentInfo(
        name,
        description,
        revision,
        body.nodes().size(),
        m.attackPower(),
        m.dps(),
        m.fireRate(),
        CompressionRules.discounted(m.manaCost()),
        m.runtimeCost(),
        approved,
        true,
        "");
  }

  public List<String> lines() {
    if (!valid) return List.of(name + " v" + revision, "内部回路の検証エラー: " + issue);
    return List.of(
        name + " v" + revision,
        description,
        "内部 " + nodes + "ノード / 圧縮された保存回路",
        "威力目安 " + number(power) + " / DPS目安 " + number(dps),
        "発動頻度目安 " + number(fireRate) + "/秒",
        "消費魔力 " + number(mana) + " / 実行負荷 " + runtimeCost,
        "単独配置: 内部トリガーで発動 / exec_in接続: 外部入力で発動",
        "exec_outで後続へ接続できます。内部トリガーの追加配置は不要です",
        approvedMana ? "作成時に承認されたOP調整MPを維持します" : "通常のMP設定を使用します",
        "威力は保存前と同じ算出方法の目安です。装備・対象・条件で実ダメージは変わります");
  }

  public static List<String> unavailable() {
    return List.of(
        "創造欠片の個体情報を取得できていません", "保存された内部回路によって威力・魔力・負荷が異なります", "対応するサーバーとModで工房を開き直してください");
  }

  private static String number(double n) {
    return java.math.BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
  }
}
