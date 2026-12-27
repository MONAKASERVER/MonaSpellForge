package net.monacraft.spellforge.catalog;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Complete descriptions shared by item lore, Java's reader, Bedrock and documentation. */
public final class FragmentDetails {
  public static List<String> lines(FragmentDefinition definition, int level, boolean allLevels) {
    if (level < 1 || level > definition.maxLevel())
      throw new IllegalArgumentException("Invalid fragment level");
    var result = new ArrayList<String>();
    result.add(FragmentPresentation.get(definition.id()).description());
    result.add(
        "使い方: "
            + switch (definition.category()) {
              case TRIGGER -> "発動条件が成立すると実行信号を出す。出力を次の欠片の実行入力へ接続する。";
              case ELEMENT -> "属性出力を形状の属性入力へ接続する。威力は回路の形状・補助欠片・装備と対象の防御等でも変わる。";
              case SHAPE -> "実行入力と必要な属性・対象・座標を接続して発動方法を決める。生成系は建築権限、寿命、維持魔力、同時生成数の制限も受ける。";
              case TARGET -> "対象・座標出力を後続へ渡す。対象入力のある欠片を連結すると前の候補をさらに絞り込める。対象が得られなければ後段の扱いに従う。";
              case MODIFIER -> "実行経路に接続し、対応する回路の威力・射程・消費等を補正する。適用できる形状・属性や上限は効果ごとに異なる。";
              case LOGIC -> "実行信号、数値、条件等の端子を同じ型へ接続する。動作はこの欠片の効果に従い、無効な接続や循環は保存・実行時に検証する。";
            });
    for (var port : definition.ports())
      result.add(
          (port.direction() == Direction.INPUT ? "入力: " : "出力: ")
              + port.id()
              + " / "
              + type(port.type())
              + " / "
              + (port.direction() == Direction.OUTPUT
                  ? (port.multiplicity() == Multiplicity.MANY ? "分岐可" : "1接続")
                  : port.multiplicity() == Multiplicity.MANY
                      ? "複数接続可"
                      : port.multiplicity() == Multiplicity.ONE ? "必須・1接続" : "任意・1接続"));
    if(definition.id().equals("CUSTOM_FRAGMENT")){result.addAll(net.monacraft.spellforge.model.CustomFragmentInfo.unavailable());return List.copyOf(result);}
    result.add("レベル別のカタログ基礎値（最終ダメージ・回復量や実際の効果範囲を保証する数値ではない）");
    for (int n = allLevels ? 1 : level; n <= (allLevels ? definition.maxLevel() : level); n++) {
      var p = definition.levels().get(n);
      result.add(
          "Lv." + n + " / 消費MP " + (int) Math.ceil(p.manaCost()) + " / 実行負荷 " + p.runtimeCost());
      result.add(
          "基礎係数 "
              + number(p.power())
              + " / 基礎射程 "
              + number(p.range())
              + " / 基礎持続 "
              + number(p.duration()));
    }
    if (ExpansionCatalog.ids(Category.ELEMENT).contains(definition.id()))
      result.add("属性蓄積は術者・対象・属性ごとに最大10個、通常10秒で失効。固有効果で消費する数と範囲は上記の効果に従う。属性反応や飽和概念が先に蓄積を消費する場合がある。");
    if (ExpansionCatalog.ids(Category.SHAPE).contains(definition.id()))
      result.add(
          "生成物の既定寿命はLv.1～5で7・10・13・16・19秒。durationは1～30秒、radiusは1～12、upkeepは維持MP/秒を設定する。所有者の退出・ワールド移動・維持不足等で終了する。");
    if (definition.id().startsWith("ON_"))
      result.add("自動発動は有効回路や対応装備が必要。共通の再帰・実行負荷・MP検証を受ける。通常の信号クールダウンはcooldownで指定し、未指定時0.75秒。");
    if (ExpansionCatalog.operatorOnly(definition.id()))
      result.add("OP専用。一般プレイヤーは使用不可で、回路へ埋め込んだ場合も実行時の権限検証を受ける。");
    return List.copyOf(result);
  }

  public static String type(PortType type) {
    return switch (type) {
      case EXEC -> "実行信号";
      case ENTITY -> "対象";
      case LOCATION -> "座標";
      case NUMBER -> "数値";
      case BOOLEAN -> "真偽条件";
      case ELEMENT -> "属性";
      case PROJECTILE -> "飛翔体";
    };
  }

  private static String number(double n) {
    return n == Math.rint(n) ? Long.toString((long) n) : String.format(Locale.ROOT, "%.2f", n);
  }

  /** Width in approximate monospace units; never truncates a code point. */
  public static List<String> wrap(String text, int width) {
    if (width < 2) throw new IllegalArgumentException("Invalid width");
    var rows = new ArrayList<String>();
    var current = new StringBuilder();
    int units = 0;
    for (int cp : text.codePoints().toArray()) {
      if (cp == '\n') {
        rows.add(current.toString());
        current.setLength(0);
        units = 0;
        continue;
      }
      int size = cp < 128 ? 1 : 2;
      if (units + size > width && units > 0) {
        rows.add(current.toString());
        current.setLength(0);
        units = 0;
      }
      current.appendCodePoint(cp);
      units += size;
    }
    if (!current.isEmpty()) rows.add(current.toString());
    return List.copyOf(rows);
  }

  public static String markdown(FragmentCatalog catalog) {
    var out =
        new StringBuilder(
            "# 魔術欠片の詳細一覧\n\n標準カタログの全欠片。基礎値は設定・装備・組み合わせ等で変わり、記載された効果固有の範囲や倍率とは区別します。\n\n");
    for (var d :
        catalog.all().stream().sorted(Comparator.comparing(FragmentDefinition::id)).toList()) {
      out.append("## ")
          .append(FragmentPresentation.get(d.id()).plainName())
          .append(" — `")
          .append(d.id())
          .append("`\n\n");
      for (var line : lines(d, 1, true)) out.append("- ").append(line).append('\n');
      out.append('\n');
    }
    return out.toString();
  }

  private FragmentDetails() {}
}
