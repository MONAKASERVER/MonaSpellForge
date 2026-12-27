# MonaSpellForge 魔術欠片一覧

MonaSpellForge 2.0.0-alpha.16 のカタログに登録されている107種類の欠片とID、効果の概要です。XMONA系欠片には「XMONA」印を付けています。

この一覧はカタログとPaper側の発動処理に基づく説明です。効果は回路への配置、配線、選択した発動条件や対象、サーバー設定により変わります。論理欠片は単体で攻撃せず、回路のデータや実行経路を制御します。

## ガチャ用レアリティ

ランダム配布では、tierに一致する欠片から均等な確率で1種類選びます。指定レベルを持たない欠片は抽選候補から外します。

| Tier | 対象ID |
|---|---|
| `UNCOMMON` | `RIGHT_CLICK`, `SNEAK`, `DAMAGE_TAKEN`, `LAND`, `PROJECTILE_HIT`, `KILL_CONFIRM`, `LOOK_TARGET`, `NEAREST_ENEMY`, `AREA_TARGETS`, `SELF`, `ALLIES`, `MERGE_ANY`, `MERGE_ALL`, `IF`, `AND`, `OR`, `NOT`, `COMPARE`, `MOB_SENSOR`, `AUTOMATION`, `CHAIN`, `CALL`, `SPELL_VARIABLE`, `COUNTER`, `MAGIC_GATE`, `SEQUENCE`, `CHAOS`, `MEMORY_CORE`, `PARALLEL`, `MULTI_BRANCH`, `ENVIRONMENT_OBSERVER` |
| `RARE` | `FIRE`, `ICE`, `WIND`, `EARTH`, `LIGHTNING`, `WATER`, `LIGHT`, `DARK`, `POISON`, `BEAM`, `WAVE`, `BARRIER`, `RING`, `LINE`, `SIGIL`, `CIRCUIT_SPEED` |
| `EPIC` | `GRAVITY`, `HEAL`, `ARCANE`, `PROJECTILE`, `BURST`, `POWER`, `VELOCITY`, `RANGE`, `DURATION`, `PIERCE`, `HOMING`, `SPLIT`, `AREA_SCALE`, `EFFICIENCY`, `AMPLIFY_X2`, `AMPLIFY_X3`, `AMPLIFY_X4`, `ARMOR_PENETRATION`, `TRUE_DAMAGE`, `FORK`, `DELAY`, `REPEAT`, `RETURN_CIRCUIT`, `TIMER`, `PERIODIC_SIGNAL`, `ABSOLUTE_ZERO`, `SOUL_FLAME`, `GOLDEN_STAR`, `STELLAR_CORE`, `CARAMELIZE`, `ECLIPSE`, `STAR_CROWN`, `ADHESIVE_FIELD`, `CAUSAL_LINK`, `FROST_SHATTER`, `THERMAL_STOP`, `SOUL_RELEASE`, `ROYAL_AUTHORITY`, `CRITICAL_FUSION`, `THERMAL_REACTION`, `PHANTOM_COPY`, `SOUL_STORAGE`, `DELAYED_DETONATION`, `REBOUND`, `ORBIT`, `RESONANCE`, `ECHO_MARK`, `EXECUTION`, `LIFE_TRADE`, `CLEANSE`, `DAMAGE_ABSORPTION`, `WARP`, `EDGE_TRIGGER`, `CLAMP`, `SIGNAL_LATCH` |
| `LEGENDARY` | `ARCSYS_CORE`, `ARMAMENT_SHIFT`, `DEFENSE_CONVERSION`, `CORE_OVERDRIVE`, `CORE_LINK` |

現行カタログに `COMMON` の欠片はありません。レアリティはサーバーの `plugins/MonaSpellForge/fragments/catalog.yml` でIDごとに変更できます。

管理者用の配布コマンド:

```text
/msf fragmentrandom give <player> <tier> <level>
```

Paper alpha.36以降、ランダム付与では `TRUE_DAMAGE`、XMONA系、OP専用、創造欠片を除外します。個別付与と既存の欠片は維持します。

例: `/msf fragmentrandom give yuuman3 EPIC 5`。実行者には `monaspellforge.admin.fragmentrandom.give` 権限が必要です（既定はOP）。

## 発動条件

| ID | 欠片 | 効果 |
|---|---|---|
| `RIGHT_CLICK` | 開闢の右印 | 右クリックで回路を起動します。 |
| `SNEAK` | 潜影誓式 | スニーク開始を契機に回路を起動します。 |
| `DAMAGE_TAKEN` | 血盟反響 | 被ダメージを契機に回路を起動します。 |
| `LAND` | 墜天震式 | 着地を契機に回路を起動します。 |
| `PROJECTILE_HIT` | 必中因果 | 飛翔体の命中を契機に回路を起動します。 |
| `KILL_CONFIRM` | 終焉宣告 | 敵の討伐確定を契機に回路を起動します。 |
| `ARMAMENT_SHIFT` | 武装変換（XMONA） | 対応武器・可変兵装の変形を契機に回路を起動します。 |

## 属性核

| ID | 欠片 | 効果 |
|---|---|---|
| `FIRE` | 煉獄焔核 | 炎属性ダメージを与え、対象を燃焼させます。 `CARAMELIZE` と `THERMAL_REACTION` で追加反応を起こせます。 |
| `ICE` | 絶零晶核 | 氷属性ダメージを与え、凍結と鈍足を付与します。 |
| `WIND` | 天穿風核 | 風属性ダメージを与え、対象を吹き飛ばします。 |
| `EARTH` | 星骸地核 | 高めの土属性ダメージと鈍足を与えます。 |
| `LIGHTNING` | 神鳴雷核 | 雷属性ダメージを与え、雷の視覚効果を表示します。 |
| `WATER` | 蒼淵水核 | 水属性ダメージを与え、燃焼を消して対象の移動を弱めます。 |
| `LIGHT` | 聖煌光核 | 光属性ダメージを与え、対象を発光させます。 |
| `DARK` | 冥蝕闇核 | 闇属性ダメージを与え、暗闇を付与します。 |
| `POISON` | 蝕命毒核 | 毒属性ダメージと毒状態を与えます。 |
| `GRAVITY` | 星葬重核 | 重力属性ダメージと浮遊を与えます。 |
| `HEAL` | 生命聖核 | 対象の体力を回復します。回復量に応じて必要魔力が設定されます。 |
| `ARCANE` | 根源魔核 | 純粋な魔力による基本属性ダメージを与えます。 |
| `ABSOLUTE_ZERO` | 絶対零度（XMONA） | 凍結値を蓄積し、対象を鈍化します。蓄積が十分な状態で `FROST_SHATTER` を組み合わせると破砕ダメージを発生させます。 |
| `SOUL_FLAME` | 冥界魂火（XMONA） | 魂火属性ダメージを与え、レベルに応じた時間燃焼させます。 |
| `GOLDEN_STAR` | 黄金星光（XMONA） | 高倍率の星光ダメージを与え、対象を発光させます。 |
| `STELLAR_CORE` | 恒星核（XMONA） | 恒星属性の高倍率ダメージを与えます。凍結値がある対象には追加の零度超新星ダメージを発生させます。 |
| `CARAMELIZE` | 焦熱糖化（XMONA） | 焦糖値を蓄積して対象を鈍化させます。燃焼中に `THERMAL_REACTION` と組み合わせると爆発的な追加ダメージを発生させます。 |
| `ECLIPSE` | 蝕夜（XMONA） | 月蝕属性の高倍率ダメージを与えます。 |
| `RESONANCE` | 属性共鳴 | 異なる属性を続けて命中させると、レベルに応じた共鳴追加ダメージを与えます。 |
| `EXECUTION` | 終命執行 | 対象の体力が減っているほど与えるダメージが増えます。 |

## 魔術形状

| ID | 欠片 | 効果 |
|---|---|---|
| `PROJECTILE` | 天翔術式 | 魔力弾を飛ばす形状です。 |
| `BEAM` | 断界術式 | 直線状の光線を放つ形状です。 |
| `WAVE` | 蒼波術式 | 前方へ広がる波状の形状です。 |
| `BURST` | 爆界術式 | 周囲の範囲へ効果を与える爆発形状です。 |
| `BARRIER` | 絶対防壁 | 術者を守る障壁形状です。 |
| `RING` | 輪廻術環 | 術者を中心に環状の効果を展開します。 |
| `LINE` | 境界斬線 | 線状に効果を形成します。 |
| `SIGIL` | 禁呪刻印 | 地面に残る魔法陣を形成します。 |
| `STAR_CROWN` | 星冠展開（XMONA） | 術者の周囲に星冠弾を展開し、複数発を射出します。 |
| `ADHESIVE_FIELD` | 粘着領域（XMONA） | 実ブロックを壊さず、焦糖の粘着領域を展開します。 |
| `WARP` | 位相転移 | 視線方向の安全な地点へ短距離転移します。 |

## 対象指定

| ID | 欠片 | 効果 |
|---|---|---|
| `LOOK_TARGET` | 慧眼指定 | 視線上の対象を選びます。 |
| `NEAREST_ENEMY` | 猟犬選定 | 周囲から最も近い敵を選びます。 |
| `AREA_TARGETS` | 万象捕捉 | 効果範囲内の複数対象を選びます。 |
| `SELF` | 自己回帰 | 術者自身を対象にします。 |
| `ALLIES` | 盟約共鳴 | 周囲の味方プレイヤーを対象にします。 |
| `CAUSAL_LINK` | 因果接続（XMONA） | 複数対象を選び、与えたダメージの一部を接続対象へ伝えます。 |

## 術式強化

| ID | 欠片 | 効果 |
|---|---|---|
| `POWER` | 破滅増幅 | 魔術の威力を上げます。 |
| `VELOCITY` | 神速加護 | 飛翔体や術式の速度を上げます。 |
| `RANGE` | 無限射界 | 効果の射程を広げます。 |
| `DURATION` | 永劫固定 | 効果の持続時間を延ばします。 |
| `PIERCE` | 因果貫通 | 複数対象や防御を貫通する性質を加えます。 |
| `HOMING` | 宿命追尾 | 飛翔体に対象追尾を加えます。 |
| `SPLIT` | 多重顕現 | 術式を複数へ分裂させます。 |
| `AREA_SCALE` | 領域侵食 | 効果範囲を広げます。 |
| `EFFICIENCY` | 無窮循環 | 魔力消費と実行負荷を軽減します。 |
| `AMPLIFY_X2` | 双極増幅 | 威力・効果量を2倍にします。 |
| `AMPLIFY_X3` | 三界増幅 | 威力・効果量を3倍にします。 |
| `AMPLIFY_X4` | 四劫増幅 | 威力・効果量を4倍にします。 |
| `CIRCUIT_SPEED` | 時界加速 | 遅延・周期処理をレベルに応じて2～8倍に加速します。 |
| `ARMOR_PENETRATION` | 破城穿孔 | 対象の防御の一部を貫通します。レベルにより15～55%です。 |
| `TRUE_DAMAGE` | 絶命真理 | 高い魔力と実行負荷を使い、防御を無視する大ダメージを与えます。 |
| `FROST_SHATTER` | 凍結破砕（XMONA） | `ABSOLUTE_ZERO` が蓄積した凍結値を消費して追加ダメージを与えます。 |
| `THERMAL_STOP` | 熱量停止（XMONA） | 対象の移動速度と攻撃速度を低下させます。ボスには短縮された効果を適用します。 |
| `SOUL_RELEASE` | 魂魄解放（XMONA） | `SOUL_STORAGE` で蓄積した魂を消費し、魔術威力を増幅します。 |
| `ROYAL_AUTHORITY` | 王権増幅（XMONA） | 周囲の味方人数に応じて魔術威力を増幅します。 |
| `CRITICAL_FUSION` | 臨界融合（XMONA） | 魔術の消費魔力に応じて威力を最大100%増幅します。 |
| `THERMAL_REACTION` | 熱量反応（XMONA） | 炎属性と焦糖値を組み合わせて追加反応・爆発ダメージを発生させます。 |
| `PHANTOM_COPY` | 幻影複製（XMONA） | 魔術を一度だけ、低威力で時間差複製します。複製の連鎖はしません。 |
| `DEFENSE_CONVERSION` | 防御転換（XMONA） | 装備中の防具性能を条件に、魔術威力を増幅します。 |
| `CORE_OVERDRIVE` | 臨界解放（XMONA） | 炉心エネルギーを追加消費して魔術出力を増幅します。 |
| `REBOUND` | 界面反射 | 直線弾が壁に当たると一度反射し、反射先の対象を探します。 |
| `ORBIT` | 星辰周回 | 属性弾が術者の周囲を一定時間周回し、近づいた敵に周期的に当たります。 |
| `ECHO_MARK` | 残響刻印 | 対象への最初の命中を記録し、同じ術者の次の命中へ追加ダメージを加えます。 |
| `LIFE_TRADE` | 生命換算 | 魔力が不足したとき、残り体力を1以上保てる範囲で体力を魔力へ換算します。 |
| `CLEANSE` | 浄化術式 | 選択対象から毒・ウィザー・鈍足などの解除対象効果を取り除きます。 |
| `DAMAGE_ABSORPTION` | 魔傷吸収 | 被ダメージの一部を魔力へ戻します。レベルが高いほど変換量が増えます。 |

## 論理演算

| ID | 欠片 | 効果 |
|---|---|---|
| `FORK` | 運命分岐 | 実行経路を複数へ分岐します。 |
| `MERGE_ANY` | 選択収束 | いずれかの入力経路から実行が来た時に合流します。 |
| `MERGE_ALL` | 万象統合 | すべての入力経路を待ってから合流します。 |
| `IF` | 因果審判 | 条件の真偽によって実行経路を選びます。 |
| `AND` | 双律連結 | 2つの条件が両方真かを判定します。 |
| `OR` | 可能性解放 | 2つの条件のどちらかが真かを判定します。 |
| `NOT` | 理外反転 | 条件の真偽を反転します。 |
| `DELAY` | 時牢遅延 | 指定時間だけ後続処理を遅らせます。 |
| `REPEAT` | 永劫輪廻 | 接続先を指定回数くり返し実行します。 |
| `COMPARE` | 天秤演算 | 2つの数値を比較し、真偽を出力します。 |
| `MOB_SENSOR` | 獣界感知 | 指定範囲内のMobを検知します。 |
| `AUTOMATION` | 自律術式 | 起動した術式の自動制御に使います。 |
| `CHAIN` | 連鎖刻印 | 命中を周囲の敵へ連鎖させます。 |
| `CALL` | 召喚接続 | 接続した追加術式を呼び出します。 |
| `SPELL_VARIABLE` | 魔導変数 | 回路内の数値や状態を保持します。 |
| `COUNTER` | 因果計数 | 発動回数・命中回数を数えます。 |
| `MAGIC_GATE` | 封魔門 | 条件が満たされるまで後続処理を止めます。 |
| `SEQUENCE` | 天序制御 | 複数処理を決めた順番で実行します。 |
| `CHAOS` | 混沌演算 | 確率に応じて経路や効果を変えます。 |
| `MEMORY_CORE` | 魔術記憶核 | 前回の実行結果を記憶します。 |
| `RETURN_CIRCUIT` | 帰還回路 | 前回の結果を次回へ渡し、反復で増幅します。 |
| `PARALLEL` | 並列演算 | 複数の術式を独立して実行します。 |
| `MULTI_BRANCH` | 万岐分流 | 入力値に応じて3～8経路を切り替えます。 |
| `ENVIRONMENT_OBSERVER` | 万象観測 | 対象の体力・距離・周囲の敵数を取得します。 |
| `TIMER` | 刻限計測 | 指定秒数の後に後続処理を実行します。 |
| `PERIODIC_SIGNAL` | 周期信号 | 一定間隔で後続処理をくり返し実行します。 |
| `ARCSYS_CORE` | 術式演算核 | 接続した検証済みArcSysプログラムを安全に実行します。 |
| `SOUL_STORAGE` | 魂魄蓄積（XMONA） | 正規戦闘・討伐で魂を蓄積し、`SOUL_RELEASE` に渡します。 |
| `DELAYED_DETONATION` | 遅延起爆（XMONA） | 0.5～5秒の時間差を付けて術式を起動します。 |
| `CORE_LINK` | 炉心接続（XMONA） | 対応兵装の炉心エネルギーを魔術コストとして利用します。 |
| `EDGE_TRIGGER` | 変動検知 | `signal` パラメーターが偽から真へ変わった最初の発動だけ通します。省略時は真として扱います。 |
| `CLAMP` | 数値制限 | `SPELL_VARIABLE` の値を `minimum`～`maximum` に収めます（既定値は0.25～4）。 |
| `SIGNAL_LATCH` | 信号保持 | 真の `signal` を保持します。`reset=true` を指定した発動で保持を解除します。 |

## 補足

- 欠片の最大レベルはIDごとに異なります。通常欠片は主にLv.3～5、XMONA欠片はLv.5です。
- `ARCSYS_CORE` のレベル別燃料・効果数・クールダウン・魔力値はサーバー設定で変わる場合があります。
- 一覧の効果を発揮するには、欠片のカテゴリに合った端子を接続し、回路を保存・有効化してください。
- 現在のカタログ定義が更新されたら、この一覧も `FragmentCatalog` と `FragmentPresentation` に合わせて更新してください。


## alpha.26の追加103欠片

[追加ID・効果・設定・制約の一覧](expansion-alpha26-ja.md)を参照してください。追加後の総数は210種です。
