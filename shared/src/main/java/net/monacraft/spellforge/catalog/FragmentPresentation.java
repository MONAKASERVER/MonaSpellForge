package net.monacraft.spellforge.catalog;

import net.monacraft.spellforge.model.SpellModel.Category;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Player-facing names and descriptions shared by Paper item lore and the Fabric editor. */
public final class FragmentPresentation {
    private static final Map<String, Entry> ENTRIES = entries();

    private FragmentPresentation() { }

    public static Entry get(String fragmentId) {
        String id = fragmentId.toUpperCase(Locale.ROOT);
        return ENTRIES.getOrDefault(id, new Entry(id, "&f" + id, id, "未知の魔術欠片", "未知"));
    }

    public static Map<String, Entry> all() {
        return ENTRIES;
    }

    public static String categoryName(Category category) {
        return switch (category) {
            case TRIGGER -> "発動条件";
            case ELEMENT -> "属性核";
            case SHAPE -> "魔術形状";
            case TARGET -> "対象指定";
            case MODIFIER -> "術式強化";
            case LOGIC -> "論理演算";
        };
    }

    public record Entry(String id, String legacyName, String plainName, String description, String keywords) {
        public Entry {
            if (!legacyName.matches(".*&[0-9a-fk-or].*")) throw new IllegalArgumentException("A legacy color is required: " + id);
        }

        public String searchText(Category category) {
            return (id + " " + plainName + " " + description + " " + keywords + " " + categoryName(category))
                    .toLowerCase(Locale.ROOT);
        }
    }

    private static Map<String, Entry> entries() {
        LinkedHashMap<String, Entry> values = new LinkedHashMap<>();

        put(values, "RIGHT_CLICK", "&6開闢の右印《アレフ・イグニッション》", "右クリックで魔術回路を起動", "右クリック 起動 発動");
        put(values, "SNEAK", "&8潜影誓式《ノクス・ヴェール》", "スニークを契機に魔術回路を起動", "スニーク しゃがむ 起動");
        put(values, "DAMAGE_TAKEN", "&4血盟反響《ブラッド・リヴァーサル》", "被弾を契機に反応魔術を起動", "被弾 ダメージ 反撃");
        put(values, "LAND", "&2墜天震式《ガイア・フォール》", "着地した瞬間に魔術回路を起動", "着地 落下 起動");
        put(values, "PROJECTILE_HIT", "&e必中因果《アストラル・ピアス》", "飛翔体の命中を契機に魔術を起動", "矢 飛翔体 命中");
        put(values, "KILL_CONFIRM", "&4終焉宣告《モルス・シグナ》", "敵の討伐確定を契機に魔術を起動", "討伐 キル 撃破");

        put(values, "FIRE", "&4煉獄焔核《イグニス・レクイエム》", "対象を焼き尽くす煉獄の属性核", "炎 火炎 燃焼 攻撃");
        put(values, "ICE", "&b絶零晶核《ニヴルヘイム》", "熱と動きを奪う絶対零度の属性核", "氷 冷気 凍結 鈍足");
        put(values, "WIND", "&f天穿風核《シルフィード・エッジ》", "真空の刃を生む疾風の属性核", "風 疾風 斬撃");
        put(values, "EARTH", "&6星骸地核《テラ・グラビタス》", "大地を震わせる星骸の属性核", "土 大地 岩 衝撃");
        put(values, "LIGHTNING", "&e神鳴雷核《ケラウノス》", "神速の雷霆を招く属性核", "雷 電撃 落雷 神鳴");
        put(values, "WATER", "&b蒼淵水核《レヴィアタン》", "深淵の奔流を操る属性核", "水 海 蒼 波");
        put(values, "LIGHT", "&e聖煌光核《ルクス・サンクトゥス》", "邪を灼く聖なる光の属性核", "光 聖 浄化");
        put(values, "DARK", "&8冥蝕闇核《ノクティス・アビス》", "生命を蝕む深淵の属性核", "闇 暗黒 深淵");
        put(values, "POISON", "&2蝕命毒核《ヴェノム・ミアズマ》", "命脈を腐食させる猛毒の属性核", "毒 腐食 継続ダメージ");
        put(values, "GRAVITY", "&8星葬重核《グラビトン・ネメシス》", "重力場で万物を圧壊する属性核", "重力 吸引 圧壊");
        put(values, "HEAL", "&f生命聖核《アスクレピオス》", "傷と穢れを癒やす生命の属性核", "回復 治癒 生命");
        put(values, "ARCANE", "&b根源魔核《アルス・マグナ》", "純粋魔力を現世へ顕現する根源核", "魔力 無属性 根源");

        put(values, "PROJECTILE", "&6天翔術式《アストラル・ボルト》", "魔力を飛翔体として射出", "弾 射撃 遠距離");
        put(values, "BEAM", "&e断界術式《ラディウス・レイ》", "一直線の魔力光条を照射", "ビーム 光線 直線");
        put(values, "WAVE", "&b蒼波術式《カタクリズム》", "前方へ広がる魔力波を放出", "波 前方 範囲");
        put(values, "BURST", "&4爆界術式《ノヴァ・テンペスト》", "一点から魔力を爆発させる", "爆発 範囲 バースト");
        put(values, "BARRIER", "&f絶対防壁《アイギス・コード》", "術者を守る魔力障壁を展開", "防壁 防御 バリア");
        put(values, "RING", "&6輪廻術環《ウロボロス》", "術者を中心に環状術式を展開", "輪 円 環状 範囲");
        put(values, "LINE", "&7境界斬線《ディバイド・ライン》", "空間を断つ線状術式を形成", "線 直線 斬撃");
        put(values, "SIGIL", "&8禁呪刻印《アルカナ・シール》", "地に残留する魔法陣を刻む", "刻印 魔法陣 設置");

        put(values, "LOOK_TARGET", "&e慧眼指定《オムニサイト》", "視線上の対象を術式へ指定", "視線 照準 対象");
        put(values, "NEAREST_ENEMY", "&4猟犬選定《ハウンド・ロック》", "最も近い敵を自動捕捉", "近い敵 自動 ロック");
        put(values, "AREA_TARGETS", "&6万象捕捉《パンデモニウム》", "範囲内の複数対象を捕捉", "範囲 複数 対象");
        put(values, "SELF", "&b自己回帰《エゴ・リライト》", "術者自身を対象に指定", "自分 自己 術者");
        put(values, "ALLIES", "&2盟約共鳴《アライアンス》", "周囲の味方を対象に指定", "味方 仲間 支援");

        put(values, "POWER", "&4破滅増幅《オーバーロード》", "威力を増幅する代わりに魔力消費を増加", "威力 攻撃 増幅");
        put(values, "VELOCITY", "&b神速加護《アクセラレータ》", "飛翔体と術式の速度を加速", "速度 高速 加速");
        put(values, "RANGE", "&e無限射界《ホライゾン》", "魔術の有効射程を拡張", "射程 距離 遠距離");
        put(values, "DURATION", "&6永劫固定《エタニティ》", "魔術効果の持続時間を延長", "時間 持続 延長");
        put(values, "PIERCE", "&f因果貫通《ロンギヌス》", "防御と複数対象を貫通", "貫通 防御 無視");
        put(values, "HOMING", "&2宿命追尾《ファタリス》", "対象を追尾する因果を付与", "追尾 誘導 ホーミング");
        put(values, "SPLIT", "&4多重顕現《レギオン》", "術式を複数へ分裂", "分裂 複数 多重");
        put(values, "AREA_SCALE", "&6領域侵食《ドミニオン》", "魔術の効果領域を拡大", "範囲 拡大 領域");
        put(values, "EFFICIENCY", "&b無窮循環《ペルペトゥム》", "魔力消費と実行負荷を軽減", "効率 魔力 軽減");
        put(values, "AMPLIFY_X2", "&6双極増幅《デュアル・レゾナンス》", "攻撃力と効果量を2倍へ増幅", "2倍 威力 効果 増幅");
        put(values, "AMPLIFY_X3", "&4三界増幅《トリニティ・オーバー》", "攻撃力と効果量を3倍へ増幅", "3倍 威力 効果 増幅");
        put(values, "AMPLIFY_X4", "&8四劫増幅《テトラ・カタストロフ》", "攻撃力と効果量を4倍へ増幅", "4倍 威力 効果 増幅");
        put(values, "CIRCUIT_SPEED", "&b時界加速《クロノ・アクセラレータ》", "回路の遅延・周期処理を階位に応じて2～8倍へ加速", "回路 速度 2倍 4倍 6倍 8倍 高速 加速");
        put(values, "ARMOR_PENETRATION", "&6破城穿孔《アーマー・アナイアレイター》", "低負荷で防御の15～55%を貫き、多段術式の火力を安定化", "防御 貫通 鎧 低負荷 多段 攻撃");
        put(values, "TRUE_DAMAGE", "&4絶命真理《アポカリプス・ゼロ》", "莫大な魔力と実行負荷を代償に、防御不能の確定ダメージを与える", "確定 真 ダメージ 防御無視 一撃必殺 高負荷");

        put(values, "FORK", "&e運命分岐《ディヴァージェンス》", "実行経路を複数へ分岐", "分岐 経路 フォーク");
        put(values, "MERGE_ANY", "&6選択収束《コンヴァージェンス》", "いずれかの経路を受けて合流", "合流 いずれか OR");
        put(values, "MERGE_ALL", "&f万象統合《アカシック・ユニオン》", "すべての経路を待って統合", "合流 すべて AND");
        put(values, "IF", "&7因果審判《ジャッジメント》", "条件の真偽で実行経路を選択", "条件 分岐 真偽");
        put(values, "AND", "&2双律連結《デュアル・コード》", "二つの条件が共に真か判定", "論理積 AND 条件");
        put(values, "OR", "&e可能性解放《オルタナティヴ》", "いずれかの条件が真か判定", "論理和 OR 条件");
        put(values, "NOT", "&8理外反転《アンチノミー》", "真偽条件を反転し、真なら偽、偽なら真を後続の条件処理へ出力する", "否定 NOT 反転");
        put(values, "DELAY", "&b時牢遅延《クロノ・プリズン》", "次の術式発動を遅延", "遅延 時間 待機");
        put(values, "REPEAT", "&4永劫輪廻《エターナル・リカー》", "接続した術式を反復実行", "反復 繰り返し ループ");
        put(values, "COMPARE", "&f天秤演算《リブラ・カリキュラス》", "二つの数値を比較して真偽を出力", "比較 数値 演算");
        put(values, "MOB_SENSOR", "&2獣界感知《ビースト・レーダー》", "半径3m以上の範囲にいるMobを検知", "センサー Mob 敵 周囲 3m");
        put(values, "AUTOMATION", "&e自律術式《デウス・オートマタ》", "起動後の術式を自律的に制御", "自動化 自律 オート");
        put(values, "CHAIN", "&6連鎖刻印《チェイン・ゲイボルグ》", "命中した術式を周囲の敵へ連鎖", "連鎖 チェイン 複数");
        put(values, "CALL", "&b召喚接続《アポクリファ・コール》", "術式の追加実行を呼び出す", "呼び出し コール 再実行");
        put(values, "SPELL_VARIABLE", "&9魔導変数《アルカナ・レジスタ》", "回路内の数値と状態を保存", "変数 保存 数値 状態");
        put(values, "COUNTER", "&f因果計数《カルマ・カウンタ》", "発動回数と命中回数を計測", "計数器 回数 命中");
        put(values, "MAGIC_GATE", "&8封魔門《ゲート・オブ・ソロモン》", "条件を満たすまで後続処理を停止", "魔術門 条件 停止 ゲート");
        put(values, "SEQUENCE", "&e天序制御《オルド・セクエンティア》", "複数の術式を定めた順番で実行", "順序 順番 シーケンス");
        put(values, "CHAOS", "&4混沌演算《カオス・アルゴリズム》", "確率で実行経路と効果を変化", "混沌 確率 ランダム 分岐");
        put(values, "MEMORY_CORE", "&b魔術記憶核《メモリア・アカシア》", "前回の魔術実行結果を記憶", "記憶 前回 結果 メモリ");
        put(values, "RETURN_CIRCUIT", "&4帰還回路《ウロボロス・リターン》", "前回結果を次回へ返し反復ごとに増幅", "帰還 回路 前回 増幅");
        put(values, "PARALLEL", "&f並列演算《パラレル・エイドロン》", "複数術式を独立実行して結果を統合", "並列 同時 統合");
        put(values, "MULTI_BRANCH", "&6万岐分流《オクタ・ディヴァイド》", "入力値に応じて3～8経路を切り替え", "多重 分岐 3 8 経路");
        put(values, "ENVIRONMENT_OBSERVER", "&2万象観測《ラプラス・アイ》", "敵HP・距離・周囲の敵数を取得", "環境 観測 HP 距離 敵数");
        put(values, "TIMER", "&9刻限計測《クロノス・ウォッチ》", "指定秒後に後続術式を実行", "時間 計測 秒 遅延");
        put(values, "PERIODIC_SIGNAL", "&e周期信号《パルス・ジェネシス》", "一定間隔で後続術式を反復実行", "周期 信号 間隔 自動");
        put(values, "ARCSYS_CORE", "&5術式演算核《アルカナ・プロセッサ》", "検証済みArcSysプログラムを回路信号から安全に実行", "ArcSys CORE 演算 プログラム VS Code 論理");

        // X-MONA Tier II Unique Boss Fragments (18)
        put(values, "ABSOLUTE_ZERO", "&b絶対零度《アブソリュート・ゼロ》", "極低温で凍結値を蓄積し対象の熱運動を奪う属性核", "氷 絶対零度 凍結 カリヨン 零度");
        put(values, "FROST_SHATTER", "&b凍結破砕《フロスト・シャッター》", "蓄積した凍結値を消費し氷結破砕ダメージを発生", "凍結 破砕 追加ダメージ 氷結");
        put(values, "THERMAL_STOP", "&3熱量停止《サーマル・ストップ》", "対象の移動速度および攻撃速度を低下させる極寒修飾", "減速 熱量 停止 鈍足 氷");
        put(values, "SOUL_FLAME", "&3冥界魂火《ソウル・フレイム》", "青白い冥界の魂火で対象を継続燃焼させる属性核", "魂 魂火 冥界 ウィーパー 燃焼");
        put(values, "SOUL_STORAGE", "&3魂魄蓄積《ソウル・ストレージ》", "正規戦闘・討伐により魂を蓄積（召喚Mob悪用不可）", "魂 蓄積 ストレージ 冥界 論理");
        put(values, "SOUL_RELEASE", "&b魂魄解放《ソウル・リリース》", "蓄積した魂を消費して魔術威力を大幅に増幅", "魂 解放 増幅 冥界 修飾");
        put(values, "GOLDEN_STAR", "&6黄金星光《ゴールデン・スター》", "黄金の星光エネルギーで高倍率ダメージを放つ属性核", "黄金 星光 マーチ 王権 光");
        put(values, "ROYAL_AUTHORITY", "&e王権増幅《ロイヤル・オーソリティ》", "周囲の戦闘参加中味方人数に応じて魔術威力を増幅", "王権 味方 増幅 パーティ 黄金");
        put(values, "STAR_CROWN", "&6星冠展開《スター・クラウン》", "術者の周囲に2～6発の星冠弾を展開し連続射出", "星冠 弾 展開 黄金 形状");
        put(values, "STELLAR_CORE", "&c恒星核《ステラ・コア》", "恒星エネルギーを放ち凍結対象に零度超新星を誘発", "恒星 核 爆発 チムニィ 超新星");
        put(values, "DELAYED_DETONATION", "&6遅延起爆《ディレイド・デトネーション》", "0.5～5秒の時間差で魔術を起爆する戦術論理欠片", "遅延 起爆 時間差 爆撃 罠");
        put(values, "CRITICAL_FUSION", "&4臨界融合《クリティカル・フュージョン》", "消費エネルギー量に応じ魔術威力を最大+100%増幅", "臨界 融合 増幅 恒星 高出力");
        put(values, "CARAMELIZE", "&e焦熱糖化《キャラメライズ》", "灼熱の焦糖を敵へ付着させ粘着・燃焼反応の起点を形成", "焦糖 糖化 クランブ 粘着 太陽");
        put(values, "ADHESIVE_FIELD", "&6粘着領域《アドヒーシブ・フィールド》", "実ブロック非破壊で半径2～6mの焦糖粘着領域を展開", "粘着 領域 焦糖 形状 設置");
        put(values, "THERMAL_REACTION", "&c熱量反応《サーマル・リアクション》", "炎属性と焦糖状態の組合せで化学反応爆発を誘発", "熱量 反応 炎 焦糖 化学反応");
        put(values, "ECLIPSE", "&5蝕夜《エクリプス》", "月蝕の幻影魔力で対象を穿つ闇星属性核", "蝕夜 月蝕 リボネット 幻影 闇");
        put(values, "PHANTOM_COPY", "&d幻影複製《ファントム・コピー》", "本体魔術を低威力で時間差複製（再複製ループ禁止）", "幻影 複製 時間差 追撃 蝕夜");
        put(values, "CAUSAL_LINK", "&5因果接続《コーザル・リンク》", "最大2～6体を魔力の糸で接続しダメージを一部伝達", "因果 接続 糸 伝達 複数 対象");

        // Special Armament Link Fragments (4)
        put(values, "ARMAMENT_SHIFT", "&6武装変換《アーマメント・シフト》", "対応武器・可変兵装の変形をトリガーに魔術を発動", "武装 変換 変形 トリガー 兵装");
        put(values, "CORE_LINK", "&c炉心接続《コア・リンク》", "対応兵装の炉心エネルギーを魔術コストとして変換利用", "炉心 接続 エネルギー ノヴァ 論理");
        put(values, "DEFENSE_CONVERSION", "&4防御転換《ディフェンス・コンバージョン》", "有効な防御性能を一時低下させ代償として魔術を増幅", "防御 転換 増幅 代償 装甲");
        put(values, "CORE_OVERDRIVE", "&c臨界解放《コア・オーバードライブ》", "追加の炉心エネルギーを消費し魔術出力を極限増幅", "臨界 解放 炉心 増幅 オーバードライブ");

        // Standard growth fragments (Lv.1-5)
        put(values, "REBOUND", "&b界面反射《リバウンド》", "魔術弾が壁に当たると反射し、もう一度対象を探す", "反射 跳ね返り 壁 弾");
        put(values, "ORBIT", "&e星辰周回《オービット》", "属性弾が術者の周囲を周回し、近くの敵へ周期的に当たる", "周回 軌道 炎弾 継続");
        put(values, "RESONANCE", "&d属性共鳴《レゾナンス》", "異なる属性を続けて命中させると共鳴ダメージを加える", "属性 連続 命中 共鳴");
        put(values, "ECHO_MARK", "&5残響刻印《エコー・マーク》", "対象に印を付け、次の命中時に印を起爆する", "印 刻印 次の命中 起爆");
        put(values, "EXECUTION", "&4終命執行《エクスキューション》", "敵の残り体力が少ないほど与えるダメージが増える", "処刑 残りHP とどめ");
        put(values, "LIFE_TRADE", "&c生命換算《ライフ・トレード》", "体力を消費して不足分の魔力を補う", "体力 HP 魔力 変換");
        put(values, "CLEANSE", "&a浄化術式《クレンズ》", "自分や味方から解除可能な弱体効果を取り除く", "浄化 デバフ 解除 味方");
        put(values, "DAMAGE_ABSORPTION", "&b魔傷吸収《ダメージ・アブソープション》", "受けたダメージの一部を魔力へ変換する", "被ダメージ 吸収 魔力 回復");
        put(values, "WARP", "&d位相転移《ワープ》", "視線方向の安全な地点へ短距離転移する", "転移 テレポート 短距離");
        put(values, "EDGE_TRIGGER", "&e変動検知《エッジ・トリガー》", "条件が偽から真へ変わった最初の一度だけ後続処理を通す", "立ち上がり 変化 条件 信号");
        put(values, "CLAMP", "&6数値制限《クランプ》", "数値入力を設定した下限と上限の範囲に収める", "数値 上限 下限 制限");
        put(values, "SIGNAL_LATCH", "&9信号保持《シグナル・ラッチ》", "一度受けた真信号をリセット入力まで保持する", "信号 保持 ラッチ リセット");

        ExpansionCatalog.ALL.forEach(e -> put(values, e.id(), "&b"+e.name(), ExpansionDescriptions.get(e.id()), e.id()));
        return Map.copyOf(values);
    }

    private static void put(Map<String, Entry> values, String id, String legacyName, String description, String keywords) {
        values.put(id, new Entry(id, legacyName, stripLegacy(legacyName), description, keywords));
    }

    private static String stripLegacy(String value) {
        return value.replaceAll("(?i)&[0-9A-FK-OR]", "");
    }
}
