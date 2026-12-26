# MonaSpellForge alpha.26 拡張ガイド

Minecraft 26.1.2 / Java 25向けのPaper・Fabric拡張です。新機能を使うサーバーではPaper版もalpha.26へ更新してください。alpha.25の画面修正は引き継いでいます。本番の更新・再起動はこの作業では行っていません。

## 欠片と設定

103種を追加し、合計210種です。追加分はLv.1～5に対応します。既存のレアリティ設定・発行コマンドを使用できます。OP専用欠片と定義未登録のCUSTOM_FRAGMENTはランダム発行の抽選から除きます。通常の創造欠片は下記の専用作成手順から発行します。

Fabricのノードを右クリックし「欠片の設定」を選びます。磁極・座標・閾値・召喚指令などを編集し、「適用」後に工房で保存してください。数値はサーバーでも有限値と範囲を検証します。

![磁力の設定](images/magnetic-parameters-alpha26.png)

例: `/msf fragment give <プレイヤー> MAGNETIC 5 1`

対象のENTITY出力を次の対象指定の`entity_in`へ接続するとフィルターになります。例は `AREA_TARGETS.entity → GROUNDED_TARGET.entity_in → LOWEST_HP_TARGET.entity_in` です。最後の`entity`を魔術形状へ渡します。具現化物の`entity_out`・`location_out`も対象・召喚制御へ渡せます。

| 設定 | 意味 |
|---|---|
| pole | N / S |
| mode | SPATIALのrupture / swap / warp |
| x / y / z | 現在ワールド内の座標。射程・安全な空間・保護を確認 |
| threshold | HP・MPなどの割合。0～1 |
| seconds / cooldown | 待機・静止・自動発動の間隔。自動発動は最低0.25秒 |
| count | 反復・連撃回数 |
| duration | 生成物の寿命。最大30秒 |
| upkeep | 維持魔力。一般ユーザーには最低値あり |
| command | follow / defend / attack |
| condition | always / enemy_nearby / owner_low_hp |
| spell_uuid / end_spell_uuid | 自分の保存済み術式UUID |
| restricted | 抑制する欠片IDまたは分類名。カンマ区切り |
| uuid / owner / mark | 管理・対象指定・刻印の識別子 |

## 属性の蓄積と反応

蓄積は術者と対象の組ごとに管理し、基本10秒で失効、最大10段階です。対象の上限、状態の寿命、保護・味方判定を共有します。味方は自分と同じスコアボードチームです。既存の他プラグインによるパーティー判定は追加していません。

反応は炎＋水、水＋雷、氷＋音波、土＋音波、結晶＋雷、磁力＋雷、血液＋呪詛、波紋＋重力、光＋霊魂、空間＋時間です。相手側の蓄積を消費し、周辺への反応攻撃とON_ELEMENT_REACTIONを発生させます。反応ごとの専用モーション・専用モデルはまだありません。

## 具現化・召喚・領域の維持

通常は発動時のエネルギーを生成物へ割り当てます。SUMMON_LINKを付けると術者のMPから継続供給します。初期上限はプレイヤー8生成物・全体32生成物で、実エンティティにも全体上限があります。設定はexpansion.maximum-per-player / maximum-globalです。

召喚側の詠唱は生成・再召喚・周期ツリーを取り除いた派生回路を使い、残りの実行予算も消費します。一般回路の上限は内部展開を含め512です。ログアウト・停止・寿命・MP不足で削除し、召喚体からのドロップ・経験値・繁殖・ブロック変更を抑止します。

一時壁・足場は実ワールドのブロックを上書きせず、一時衝突エンティティを使います。武装は一時表示と術式攻撃です。永久アイテムや自由建築の代替として配布しません。

WorldGuardの建築可否とMSFの禁止領域を確認します。WorldGuard照会に失敗した場合は許可しません。既存のプレイヤーの建築や保存済みブロックを消して復元する方式は使用しません。[WorldGuardの公開API仕様](https://worldguard.enginehub.org/en/latest/developer/regions/protection-query/)

## カスタム欠片

作成済みの自分の有効な回路を選びます。次の例のbooleanは順に「内部公開」「編集許可」「複製許可」です。名前は64文字、説明は256文字までです。

```text
/msf custom create <回路UUID> TRANSFERABLE false false false AMETHYST_SHARD 神鳴追尾弾|追尾する雷の術式
/msf custom list
/msf custom inspect <欠片UUID> <改版>
/msf custom give <オンラインの相手>
/msf custom issue <欠片UUID> <改版>
/msf custom license <欠片UUID> <プレイヤー名またはUUID>
/msf custom unlicense <欠片UUID> <プレイヤー名またはUUID>
/msf custom revise <欠片UUID> <新しい回路UUID>
/msf custom fork <欠片UUID> <改版> <自分の編集済み回路UUID>
```

createは物理アイテムを1個発行します。右クリックで既存の欠片保管へ登録して配置できます。giveは物理アイテムを手に持って実行してください。保管後の個体を物理アイテムへ取り出す専用画面は追加していません。

Privateは作成者のみ、Transferableは発行・譲渡された個体の所有者、Publicは公開取得、Licensedは許可された人の使用です。内部公開と利用権は別です。複製禁止の個体を編集する場合、forkは手持ちの旧個体を置き換えます。複製許可がある場合は別個体を作成できます。編集は自分の保存済み回路を元に行うコマンド方式で、専用のカスタム欠片編集画面はまだありません。

発行個体IDからサーバーの固定スナップショットを引きます。クライアントが指定した内部回路や任意のUUIDをそのまま信用しません。改版は既存配布品を変えません。入れ子は3階層までで、内部のPrivate・Licensed・複製禁止・OP専用設定も維持します。OPはSPELL_APPRAISALで非公開構成を鑑定できます。ARCSYS_COREは個別の所有者・DBバインドを持つため、初期版では圧縮対象から除外します。

圧縮回路のトリガーは外側からの入口へ置き換えます。EXEC経路で順番に実行し、内部の反復が完了してから外側へ戻ります。`RIGHT_CLICK → CUSTOM_A → DELAY → CUSTOM_B` の間の待機を実接続試験で確認しています。

定義・使用権はplugins/MonaSpellForge/custom-fragments.sqliteに保存します。通常のインベントリ同期だけではこのDBは共有されません。複数サーバーで使う際は、既存のmonaspellforge.sqlite、署名設定と併せて定義・使用権の同期方式を別途整備してください。

## ダメージ上限

通常属性の320上限、確定ダメージの1200上限、クライアント表示側の1200上限を変更しました。新しい設定は `runtime.maximum-damage`、既定値は1,000,000です。NaN・無限大は拒否します。実接続のテストで2520ダメージのEntityDamageEventを確認しています。他の戦闘プラグインによるダメージ補正や無敵を解除する機能ではありません。

## 外部イベントと確認範囲

ON_DODGE・ON_TRANSFORM・ON_GLOBAL_EVENTなどは対応元のプラグインが公開APIの `net.monacraft.spellforge.api.SpellSignalEvent` をメインスレッドから通知してください。管理者は `/msf signal <player> <ON_DODGE|ON_TRANSFORM|ON_GLOBAL_EVENT|ON_ADMIN_COMMAND>` でも検証できます。全ての変身・回避プラグインを自動検知する実装ではありません。

HP・MP・接近・離脱・静止の監視は0.5秒間隔です。WorldGuard、MythicMobs、既存の経済や多人数環境、対人バランス、統合版・VRの実機試験は未実施です。一般・OPの権限変更、複数人での譲渡・ライセンス運用、障害発生中の取引も継続検証が必要です。初期値は試験版として調整してください。

## 更新手順

1. サーバー停止時に既存JAR・config.yml・monaspellforge.sqlite・custom-fragments.sqliteをバックアップします。稼働中のSQLiteを単純コピーせず停止またはSQLiteのバックアップ機能を使ってください。
2. plugins直下の旧Paper JARを退避し、alpha.26のPaper JARを1個配置します。同名プラグインの重複配置は避けます。
3. 各Javaクライアントの旧Modをalpha.26へ交換します。Java 25、Minecraft 26.1.2、対応Fabric APIが必要です。
4. 告知と再起動は別途実施し、210欠片の有効化・コピーした定義の整合性を確認します。

## 追加ID一覧

### 属性

| ID | 名称 | 効果 |
|---|---|---|
| `RIPPLE` | 波紋 | 命中で蓄積。5段階で消費し周囲へ衝撃波。 |
| `CORONA` | 冠光 | 光輪を蓄積。5段階で炎上と周辺への攻撃。 |
| `SONIC` | 音波 | 振動を蓄積し、移動またはMSF術式の発動で起爆。 |
| `BLOOD` | 血液 | 出血の継続ダメージ。3段階を消費して術者を回復。 |
| `MIST` | 毒霧 | 残留する霧の内部で弱体化を蓄積。 |
| `CRYSTAL` | 結晶 | 結晶の蓄積に応じて減速。5段階で破砕して追加攻撃。 |
| `CORROSION` | 腐食 | 蓄積で弱体化し、この術者の攻撃時に防御貫通を補正。 |
| `CURSE` | 呪詛 | 回復量を抑え、対象プレイヤーのMSF魔力消費を増加。 |
| `SPIRIT` | 霊魂 | 対象の移動後の位置へ追尾する霊魂攻撃。 |
| `TIME` | 時間 | 減速し、MSFの待機・発動間隔を延ばす。 |
| `SPATIAL` | 空間 | rupture（断裂攻撃）/ swap（位置交換）/ warp（安全な近距離転移）。 |
| `MAGNETIC` | 磁力 | pole=N/S。同極は反発、異極は吸引。INVERSIONで反転。 |
| `ILLUSION` | 幻惑 | 一時的な囮を生成して敵Mobの標的をそらす。 |
| `STEAM` | 蒸気 | 残留蒸気で視界妨害と継続ダメージ。 |
| `SAND` | 砂塵 | 減速・弱体化し、対象プレイヤーの弓の散布を増加。 |
| `MELODY` | 音律 | 異なる回路からの連続命中で共鳴強化。音楽の再生機能ではない。 |
| `TESLA` | 晶雷 | 結晶を消費、または5段階の蓄電で周囲へ放電。 |
| `EROSION` | 侵蝕 | 蓄積により継続命中の威力を増し、通常攻撃の耐性計算を補正。完全なダメージ無効は解除しない。 |
| `IMAGINARY` | 虚数 | 半分を即時、残りを短い待機後に精算。 |
| `VITALITY` | 生命 | 回復と生命力を蓄積し、5段階で味方へ回復を分配。 |

### 対象指定

| ID | 名称 | 効果 |
|---|---|---|
| `FARTHEST_TARGET` | 遠方選定 | 入力集合のうち最も遠い敵。 |
| `LOWEST_HP_TARGET` | 瀕死選定 | HP割合が最も低い敵。 |
| `HIGHEST_HP_TARGET` | 強者選定 | 最大HPが最も高い敵。 |
| `BEHIND_TARGET` | 背面捕捉 | 背後にいる敵だけに絞る。 |
| `CONE_TARGET` | 前方捕捉 | 前方の扇形範囲に絞る。 |
| `RAY_TARGET` | 線上捕捉 | 視線方向の直線に沿った対象。 |
| `RING_TARGET` | 環状捕捉 | 中心を除いた環状の対象。 |
| `ABOVE_TARGET` | 頭上捕捉 | 基準点より上にいる対象。 |
| `GROUNDED_TARGET` | 地上捕捉 | 接地している対象だけを通す。 |
| `AIRBORNE_TARGET` | 空中捕捉 | 接地していない対象だけを通す。 |
| `WOUNDED_ALLY` | 負傷者選定 | 自分・同チームの味方から最もHP割合が低い対象。 |
| `RANDOM_TARGET` | 無作為選定 | 入力集合から無作為に1体。 |
| `THREAT_TARGET` | 討伐優先 | 最近の術者への累積ダメージが高い敵。 |
| `MARKED_TARGET` | 刻印追跡 | markで指定した属性蓄積がある対象。 |
| `LAST_ATTACKER` | 最終交戦 | 術者へ最後にダメージを与えた相手。 |
| `LAST_HIT_TARGET` | 最終命中 | 術者が最後に攻撃した相手。 |
| `POSITION_TARGET` | 座標指定 | 射程内のx/y/z座標を渡す。 |
| `PROJECTILE_TARGET` | 飛翔体捕捉 | 近くの対応する実エンティティの飛翔体を捕捉し減速。 |
| `GLOBAL_TARGET` | 全域捕捉（OP） | 現在のワールドのロード済み対象を最大256体まで取得。効果適用は共通の対象数上限を使用。 |
| `UUID_TARGET` | 個体指定（OP） | uuidでロード済みの個体を指定。 |
| `SPELL_INSTANCE_TARGET` | 術式追跡（OP） | uuidで発動中の術式を指定し発動地点を取得。 |
| `MANIFEST_ANCHOR` | 具現定点 | 具現化・召喚のentity_out/location_outを受け、原点を参照。 |

### 発動トリガー

| ID | 名称 | 効果 |
|---|---|---|
| `ON_HIT` | 命中反応 | 近接命中。 |
| `ON_COMBO` | 連撃反応 | 短時間の連続命中。countで回数を指定。 |
| `ON_CRITICAL` | 会心反応 | Paperのクリティカル成立イベント。 |
| `ON_LOW_HP` | 低生命反応 | HP割合がthresholdを下回る変化。 |
| `ON_LOW_MANA` | 魔力反応 | 魔力割合がthresholdを下回る変化。 |
| `ON_BLOCK` | 防御反応 | 盾のBLOCKINGによる防御。 |
| `ON_DODGE` | 回避反応 | 対応プラグインがSpellSignalEventを通知した時。 |
| `ON_SHOOT` | 弓射反応 | 弓・クロスボウ発射。 |
| `ON_CAST_START` | 詠唱開始 | MSF術式開始。 |
| `ON_CAST_COMPLETE` | 詠唱完了 | MSF術式完了。 |
| `ON_CAST_INTERRUPT` | 詠唱中断 | 対応する中断通知。全ての外部プラグインの詠唱中断は自動検知しない。 |
| `ON_STATUS_APPLY` | 異常反応 | ポーション状態の付与・変更。 |
| `ON_STATUS_REMOVE` | 異常解除 | ポーション状態の解除。 |
| `ON_ENEMY_ENTER` | 接近反応 | 周囲へ敵が入った変化。 |
| `ON_ENEMY_EXIT` | 離脱反応 | 周囲から敵が離れた変化。 |
| `ON_JUMP` | 跳躍反応 | Paperのジャンプイベント。 |
| `ON_SPRINT_START` | 疾走反応 | ダッシュ開始。 |
| `ON_STATIONARY` | 停止反応 | secondsの静止時間に達した変化。 |
| `ON_EQUIP` | 装備反応 | 手持ち・防具の変更。 |
| `ON_BARRIER_BREAK` | 防壁破壊 | MSF障壁の蓄積防御量が尽きた時。 |
| `ON_MARK_COMPLETE` | 刻印完成 | 属性蓄積が一定段階へ達した時。 |
| `ON_ELEMENT_REACTION` | 属性反応 | 対応する属性反応が成立。 |
| `ON_HEAL` | 回復反応 | 回復イベント。 |
| `ON_TRANSFORM` | 変身反応 | 対応プラグインが形態変更を通知した時。 |
| `ON_GLOBAL_EVENT` | 全域発動（OP） | OP向けの対応イベント通知。 |
| `ON_ADMIN_COMMAND` | 管理者起動（OP） | OPの管理コマンド通知。 |

### 具現化・召喚・領域

| ID | 名称 | 効果 |
|---|---|---|
| `MATERIALIZE` | 物質具現 | 永続ブロックを書き換えない一時物体。 |
| `WEAPON_MANIFEST` | 武装具現 | 一時的な浮遊武装と派生術式による攻撃。永続アイテムは配布しない。 |
| `WALL_MANIFEST` | 城壁具現 | 一時的な衝突を持つ壁。空間と建築権限を確認する。 |
| `PLATFORM` | 足場生成 | 空間と建築権限を確認して一時足場を作る。 |
| `PORTAL` | 魔導門 | 入口から発動時の術者位置へ戻る一時門。初期版は一方向。 |
| `FLOATING_CRYSTAL` | 浮遊結晶 | 位置参照に使える浮遊結晶。 |
| `TURRET` | 魔導砲台 | spell_uuidで指定した自分の回路を周期発動する砲台。 |
| `SUMMON_FAMILIAR` | 使い魔召喚 | 術者へ追従する使い魔。 |
| `SUMMON_BEAST` | 魔獣召喚 | 対象を攻撃する魔獣。 |
| `SUMMON_SPIRIT` | 精霊召喚 | 属性術式と組み合わせる精霊。 |
| `SUMMON_CLONE` | 幻影召喚 | 囮となる一時的な幻影。 |
| `SUMMON_GUARDIAN` | 守護者召喚 | 防衛を初期指令とする守護者。 |
| `SUMMON_SWARM` | 群体召喚 | 小型の召喚体を複数生成する。シルバーフィッシュは使用しない。 |
| `SILENCE_DOMAIN` | 静寂顕現 | 領域内の他者の待機・詠唱型MSF術式を抑制。 |
| `TIME_DILATION` | 時間遅延 | 実エンティティの飛翔体を減速しMSFの待機・発動間隔を延長。 |
| `GRAVITY_INVERSION` | 重力反転 | 領域内の敵を上へ引く。 |
| `STASIS` | 不動概念 | 敵の移動を短時間抑える。 |
| `BOUNDARY` | 境界顕現 | 領域内の対応飛翔体を減速する。厳密な境界通過イベントとしての判定は今後の改善対象。 |
| `DECAY_DOMAIN` | 衰亡顕現 | 範囲内の敵へ弱体化を蓄積。 |
| `RENEWAL_DOMAIN` | 再生顕現 | 追加魔力を支払って味方を継続回復。 |
| `EQUILIBRIUM` | 均衡顕現 | 一定の回復量を範囲内の味方へ分配。 |
| `RESTRICTED_ZONE` | 禁域顕現 | restrictedで指定したID・分類のMSF魔術を抑制。 |

### 制御・創造欠片

| ID | 名称 | 効果 |
|---|---|---|
| `ADMIN_INTERRUPT` | 任意割込（OP） | uuidの発動個体、またはownerの術式を停止。 |
| `DISASSEMBLE` | 構造分解 | 自分の具現化物を解除して一部を還元。 |
| `SUMMON_COMMAND` | 召喚指令 | follow / defend / attackの指令。 |
| `DESUMMON` | 召喚還元 | 召喚を解除し残存エネルギーの一部を返す。 |
| `INVERSION` | 反転概念 | 磁力の吸引・反発を反転。 |
| `CAUSAL_DELAY` | 因果遅延 | 魔術ダメージの一部を後へ繰り延べる。 |
| `SATURATION` | 飽和概念 | 蓄積上限を消費し範囲効果へ変換。 |
| `SUMMON_BEHAVIOR` | 召喚行動 | conditionとthresholdで周期詠唱条件を制御。 |
| `SUMMON_CAST` | 召喚詠唱 | 召喚体の位置から自分の登録術式を発動。 |
| `SUMMON_LINK` | 召喚連携 | 召喚体の維持エネルギーを術者の魔力プールから供給。 |
| `SUMMON_ON_END` | 召喚終端 | 寿命終了時にend_spell_uuidで指定した自分の回路を起動。 |
| `CUSTOM_FRAGMENT` | 欠片創造 | 発行個体に紐付いた固定版の内部回路を展開して使用。 |
| `SPELL_APPRAISAL` | 術式鑑定（OP） | OPが手に持つ創造欠片の非公開内容を鑑定。 |
