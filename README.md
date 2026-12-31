# MonaSpellForge

alpha.54は魔術ショップを廃止します。販売・購入・価格・在庫のUIを削除し、サーバーでも新規取引を拒否します。既存購入品と未受取売上は保持し、「購入済み欠片」「旧取引・売上」から引き続き利用できます。回路圧縮・欠片管理・魔術発動は維持します。PaperとModの更新が必要です。[廃止範囲・データ保持・更新方法](docs/market-retirement-alpha54-ja.md)。以下は過去の更新履歴です。

Paper alpha.53は、稼働中のHUD切替（sidebar / bossbar / actionbar / off）、プレイヤー別設定と連携用メタデータを引き継ぎ、alpha.52の剣復活・alpha.51のショップ在庫・alpha.50の表示改善をまとめた反映版です。

Paper alpha.52は `/msf sword` による通常・カスタム剣への1枠の術式埋め込みと右クリック発動を復活させます。`/msf sword remove` で取り外せます。他の魔術装備は廃止を維持し、剣と通常選択魔術の二重発動を防ぎます。Paper側のみの更新です。[操作・復活範囲](docs/sword-restore-alpha52-ja.md)。

alpha.51はカスタム欠片ショップの在庫を出品者が-1（無制限）または0～1024に設定できるようにします。既存・新規出品の既定値は無制限。有限在庫の確保・失敗時の返却・出品後の補充に対応します。PaperとMod双方の更新が必要です。[操作・決済・移行](docs/market-stock-alpha51-ja.md)。

alpha.50はホバー説明を小型化し、創造欠片の保存された内部回路を閲覧専用のノード図で表示します。エラー・状態の全文画面とコピーも追加します。内部回路の取得にはPaper・Mod双方の更新とMain再起動が必要です。[操作・権限・検証](docs/readable-editor-alpha50-ja.md)。

Paper alpha.49は統合版に装備なしの魔術操作を追加します。空手で素早く2回しゃがむと8件×4ページの選択画面、選択後は空手のタップ・攻撃操作で発動できます。`/msf select`・`/msf cast` とタップ発動ON/OFFにも対応します。Main再起動が必要で、Java Mod alpha.48はそのまま利用できます。[操作・設定・検証範囲](docs/bedrock-hand-controls-alpha49-ja.md)。

alpha.48は魔術装備全体を廃止し、装備なしの通常魔術（R選択・右クリック発動）と使い切り魔石へ統一します。旧装備・保存回路・魔石は削除せず、`/msf equipmentrecover` で記録確認、`/msf equipmentrecover mana` で蓄積MPを回収できます。Paper・Mod双方の更新とMain再起動が必要です。[廃止範囲・操作・移行](docs/equipment-retirement-alpha48-ja.md)。

alpha.47は通常魔術を最大32件まで同時有効化し、装備なしのR選択と1〜4の4ページ切替（各8件）に対応します。選択後の右クリックは手動発動、自動トリガーは有効な全回路が対象です。統合版のタップ・明示登録と自作欠片のイベント経路も修正します。Paper・Mod双方の更新とMain再起動が必要です。[操作・保存・負荷・検証](docs/active-spells-bedrock-alpha47-ja.md)。

alpha.46は自作欠片を単独配置したときに内部トリガーで発動できるようにします。外部exec_in接続にも対応し、購入した欠片一覧から配置・既存回路の編集を直接開けます。alpha.45の管理機能も含みます。Paper・Mod双方の更新とMain再起動が必要です。[操作・仕様・検証](docs/custom-fragment-trigger-alpha46-ja.md)。

alpha.45は創造欠片の管理画面を追加します。同じIDでの改版、過去版、検索、保管数・出品状況、非表示と復帰に対応し、重複圧縮を防ぎます。旧版・既存配布品は維持します。Paper・Mod双方の更新とMain再起動が必要です。[操作・仕様・検証](docs/custom-fragment-management-alpha45-ja.md)。

alpha.44はOP承認MPを持つ創造欠片の販売に対応します。OP専用欠片は販売不可、通常の負荷上限と転売禁止は維持します。創造欠片の固定表示「威力1・魔力9」を個体情報へ変更し、圧縮時の補助効果と魔力依存効果も保持します。Paper・Mod双方の更新とMain再起動が必要です。[仕様・移行・検証](docs/custom-fragment-approval-alpha44-ja.md)。

Paper alpha.43は装備の個人共通実行負荷の既定値を200から512へ修正し、通常検証に通る204等の回路が単発でも発射できない問題を解消します。合算上限・全体上限2048は維持し、拒否時には必要量と残量を表示します。Modはalpha.42のままで対応し、Mainの更新・再起動が必要です。[原因と検証](docs/equipment-budget-alpha43-ja.md)。

alpha.42は欠片工房を開く際に現在の接続先へ対応確認を行います。Hub等の古い判定が残り、更新済みMainでも「alpha.41以降への更新が必要」と表示される経路を修正します。Modだけの更新で、Paperはalpha.41のまま・Main再起動不要です。[修正内容と検証](docs/workshop-discovery-alpha42-ja.md)。

alpha.41はMod工房に入門テンプレート3種、回路のカスタム欠片への圧縮、MONAでのプレイヤー間販売を追加します。内部は25ノードまで・入れ子禁止、魔力は35%削減（500→325）。購入品は購入者専用で転売・複製・再圧縮を禁止します。Fabric／NeoForge／Forge共通です。**Paperもalpha.41へ更新して再起動する必要があります。** [使い方・決済・移行・検証](docs/workshop-market-alpha41-ja.md)。

alpha.40はMinecraft 26.1.2向けにNeoForge版・Forge版を追加します。回路編集・可動ウィンドウ・リング選択・命名・プレイ時の自動保存はFabric版と共通です。各ローダー用JARを1本だけ導入してください。[対応環境・導入・ビルド・制約](docs/multiloader-alpha40-ja.md)。

Fabric alpha.39は「プレイ」へ戻る際、変更した回路を自動保存し、サーバーの保存完了を確認してからプレイへ移ります。Gキー、3画面側のプレイ操作も同じ処理を使います。保存失敗時は編集を保持します。[操作・保存確認・検証](docs/play-autosave-alpha39-ja.md)。alpha.38の自動更新対象で、サーバー再起動は不要です。

Fabric alpha.38から自動更新に対応します。初回のalpha.38は手動導入し、以後は公式Releasesの互換版をバックグラウンド取得、Minecraft終了後にバックアップと差し替えを行います。次回起動で新しい版になります。`/msfupdate` で状態確認、`/msfupdate off` で無効化できます。[操作・仕組み・検証](docs/client-auto-update-alpha38-ja.md)。Mainの更新・再起動は不要です。

alpha.37は工房の `INVALID_SESSION`、OP検証と有効化の判定差、古い検証結果の表示を修正します。接続を更新するときも未保存の編集を保持し、発動できない場合は保存版のRevisionと具体的な原因を表示します。[原因・更新・検証](docs/editor-session-alpha37-ja.md)。Fabric更新の接続復旧機能はPaper alpha.36でも使用できます。サーバー側の修正にはMainの更新が必要です。

Paper alpha.36は `/msf fragmentrandom give` の候補から `TRUE_DAMAGE` を全レアリティ・全レベルで除外します。レアリティを上書きしても抽選へ戻りません。XMONA等の既存除外を維持し、個別付与・所持済み欠片・既存回路は変更しません。統合版パックはalpha.35を使用します。

alpha.35は統合版の工房を画面内に収まる盤面と固定ツールバーへ変更し、各マスのコレクション参照を整理します。ノードから直接操作、一覧操作への切り替え、日本語の設定候補・保存術式選択を追加します。[操作・更新・検証範囲](docs/bedrock-usability-alpha35-ja.md)。MainのPaperとBungeeの統合版UIパックを更新する必要があります。Switch／PEの実描画は未確認です。

Fabric alpha.34は欠片設定の入力欄にTab補完を追加します。Tab／Shift+Tabで候補を巡回し、Enterまたはクリックで決定。召喚指令・条件・数値・欠片ID・所有術式の名前からUUIDまで、項目に応じて候補を表示します。[操作・更新・検証](docs/parameter-completion-alpha34-ja.md)。Tab補完はMod更新だけで利用でき、サーバー再起動は不要です。

alpha.33は追加欠片103種類の省略説明を個別の効果説明へ置き換え、全210種類のゲーム内詳細・端子・レベル表を追加します。Modは右クリックから全文表示、Modなしは `/msf info <ID>`、統合版はノード詳細から開けます。[操作と更新](docs/fragment-descriptions-alpha33-ja.md) / [全210種類の詳細](docs/MAGIC_FRAGMENT_DETAILS_JA.md)。Mod画面の更新にはFabric alpha.33が必要です。

alpha.32は統合版JSON UIに、直接選べる5×5盤面、配線表示、ノードの移動・入れ替え、20段階の元に戻す／やり直す、欠片検索・分類、設定編集を追加します。[ノード工房の操作・制限・検証](docs/bedrock-workbench-alpha32-ja.md)。Switch／PEの実描画・操作は未検証です。

alpha.31は統合版向けの水色半透明JSON UIを追加します。MonaSpellForgeの画面だけをテーマ化し、標準フォームのタッチ・コントローラー操作を再利用します。[JSON UIの導入・制限・復旧方法](docs/bedrock-json-ui-alpha31-ja.md)。Switch／PE実機の表示・操作は未検証です。

Paper alpha.30は欠片ガチャからXMONA22種を除外し、Floodgate経由の統合版タップ・コントローラー画面を追加します。装備管理・術式選択・命名・5×5回路編集に対応します。Fabric Modのアドオン変換ではありません。[操作・導入・制約・検証](docs/bedrock-alpha30-ja.md)。

Paper/Fabric alpha.29は、装備ごとの操作・発動条件と `/magicequip` の魔導装備画面を追加します。28種類の製造装備と既存の剣、共通魔石、装備セット、予約MP、共鳴、賢者の石の転写・錬成・欠片創造を管理できます。Fabricは水色半透明の専用画面とプレイヤーの3D表示、ModなしのJava版はチェストGUIです。統合版はalpha.30以降、Floodgate経由の専用フォームも利用できます。[alpha.29の操作・仕様・更新と検証範囲](docs/magical-equipment-alpha29-ja.md)。

以前のalpha.28で追加した `/msf equipmentrandom give <player>` と「選択魔術」アクションバーも維持しています。ランダム配布の対象は新装備を含め28種類で、既存の剣は含みません。[従来の装備操作・ガチャ設定](docs/magic-equipment-ja.md)。

Fabric alpha.27は最大3モニターに対応しています。ゲーム内工房の「3画面」から、回路と欠片・詳細設定を2つの独立したOSウィンドウへ出せます。追加・配線・命名・設定変更はゲーム内と同期します。[使い方と検証範囲](docs/multi-monitor-ja.md)。クライアントのみの更新で、Paperの更新・サーバー再起動は不要です。

Fabric alpha.24では、回路画面を移動・サイズ変更できる5つのウィンドウへ変更しました。Gで工房操作と通常プレイを切り替え、ピン留め窓はHUDとして残せます。VivecraftのGUIポインターとVRキーボードの任意連携も追加しています（VR実機は未検証）。[可動ウィンドウ・VRの操作ガイド](docs/workspace-and-vr-ja.md)を参照してください。Paper alpha.22と組み合わせて利用できます。

Fabric alpha.23では、GUIスケールや画面の高さによって術式一覧・ページ切替・操作ボタンが重なる問題を修正しています。クライアントのみの表示修正で、Paper alpha.22と組み合わせて使用できます。

ArcSysの包括的な日本語ドキュメント: [ArcSys 2.0 完全Wiki](docs/ARCSYS_COMPLETE_WIKI_JA.md)

ArcSys CLIの導入・コマンド・出力形式・CI利用: [ArcSys CLI 完全Wiki](docs/ARCSYS_CLI_COMPLETE_WIKI_JA.md)

Paper 26.1.2 + Fabric 26.1.2 向けの、107種類の欠片を持つサーバー権威型魔術回路システムです。alpha.22ではFabricの術式ライブラリ・回路編集・装備管理を再設計し、Orbの設置、Totemの周期発動、Scepterの味方連動、Helmetの索敵HUDを追加しました。魔術装備の詳細は[魔術装備ガイド](docs/magic-equipment-ja.md)、ガチャ用の欠片レアリティとランダム配布は[魔術欠片一覧](docs/MAGIC_FRAGMENTS_JA.md)を参照してください。

v1.7.0ではFabricエディター下部に攻撃力・DPS・連射力・消費魔力のリアルタイム戦闘指標を追加しました。新しい術式強化として、低負荷で防御を15～55%貫通する `ARMOR_PENETRATION` と、莫大な魔力・実行負荷を使って確定ダメージを与える `TRUE_DAMAGE` を追加しています。

## ビルド

Java 25が必要です。

```powershell
$env:JAVA_HOME='C:\path\to\jdk-25'
.\gradlew.bat clean build
```

成果物:

- `paper/build/libs/MonaSpellForge-Paper-2.0.0-alpha.40.jar`
- `fabric/build/libs/MonaSpellForge-Fabric-26.1.2-2.0.0-alpha.40.jar`
- `neoforge/build/libs/MonaSpellForge-NeoForge-26.1.2-2.0.0-alpha.40.jar`
- `forge/build/libs/MonaSpellForge-Forge-26.1.2-2.0.0-alpha.40.jar`

Paper JARをサーバーの`plugins`へ、Fabric JARを各Javaクライアントの`mods`へ配置します。ModがないJava版・統合版は54スロットのサーバーGUIを利用できます。

## Fabric Modのダウンロード

[GitHub Releases](https://github.com/MONAKASERVER/MonaSpellForge/releases)から、利用中のMinecraftバージョンに対応する`MonaSpellForge-Fabric-*.jar`をダウンロードし、クライアントの`mods`フォルダへ配置してください。

Fabric alpha.26の動作対象はMinecraft 26.1.2、Fabric Loader 0.19.4以降、Java 25です。既存機能の通信はPaper alpha.22とも互換ですが、新欠片にはPaper alpha.26が必要です。クライアントの旧Modを入れ替えてください。[リング・命名・移動の操作](docs/workspace-and-vr-ja.md)も参照してください。

Java版・統合版共通のWebエディターは、ゲーム内で `/msf web` を実行して発行される6桁コードで連携します。コードは10分間・1回限り有効で、保存処理はPaper側でも所有権、所持ノード、Revision、回路上限を再検証します。

## Fabric回路エディター操作

- 右側の「所持ノード」からキャンバスへ左ドラッグ: 欠片を配置
- 配置済みノードを左ドラッグ: 5×5の好きなマスへ移動
- 色付きポートを左ドラッグ: 型が一致するポートへ自由配線
- 配線を右クリック: その配線だけを切断
- ノードまたはキャンバスを右クリック: 追加・複製・しまうメニュー
- `.arc出力`: 回路をダウンロードフォルダーへ`.arc`ファイルとして保存（同名時は連番）
- `.arc読込`: エクスプローラーからファイルを選択。MonaSpellForgeのノード回路は画面へ復元し、通常のArcSysソースはPaperで再コンパイル・検証して保存済み術式へ取り込み
- `ARCSYS_CORE`を右クリックして「VS Codeで編集」: そのCore専用のペアリングを開始。VS Codeで開かれた`.arc`を保存すると、検証・デプロイ・`LATEST`紐付けを自動実行
- `ARCSYS_CORE`を右クリックして「Mod内でコード編集」: VS CodeなしでArcSysを編集。Tabインデント、検索、元に戻す、自動下書き保存、Paper検証、保存・Core反映に対応
- VS Codeの`ArcSys Auto Deploy`をON: 通常の`.arc`も保存時にMinecraftへ自動デプロイ（初期OFF・Coreへの自動紐付けは専用編集時のみ）
- かんたん接続: Minecraftの「VS Code接続」でコードを自動コピーし、VS CodeのステータスバーまたはArcSys Studioから「かんたんスタート」を選択
- 初回テンプレート: 単体攻撃・範囲攻撃・空の術式を選ぶと、その場でPaperへデプロイし、以後は`Ctrl+S`だけで更新
- マウスホイール: ズームイン・アウト
- 空白部分を左ドラッグ、または中クリックドラッグ: キャンバス全体を移動
- `Ctrl+Z` / `Ctrl+Y`: 元に戻す / やり直す
- 複数術式装備: 「設定 → 操作設定 → キー設定 → MonaSpellForge → 魔術選択リング」（初期R）を押し続け、カーソルを選んで離す
- 検索欄: 欠片名・原典ID・属性・機能・レアリティ・レベルで絞り込み
- カテゴリタブ: 全部・発動・属性・形状・対象・補助・論理をワンクリックで切り替え
- 同種・同レベルの欠片は1行へ集約し、所持数と配置数を表示
- ノード、欠片、ポートへホバー: 効果・消費魔力・実行負荷・接続エラーを表示
- 発動時のパーティクルは属性色・魔術形状・分裂・追尾・貫通・連鎖・範囲・持続・増幅ノードに応じて合成

画面内の検証は操作のたびに即時実行されます。保存時にはPaper側でも所有権、欠片署名、配線、実行負荷を再検証します。
回路1件あたりの実行負荷上限は512です。

## 最短の試し方

1. OPが `/msf fragment give <player> FIRE 1 1` の形式で欠片を発行します。術式演算核は `/msf fragment give <player> ARCSYS_CORE 1 1`（Lv.5ならレベルを5）です。
2. 必要なTRIGGER / ELEMENT / TARGET / SHAPE欠片を所持します。
3. プレイヤーが `/msf open` を実行し、Mod画面の「所持ノード」または中央5×5へ配置します。
4. 「検証」後、「保存して有効化」を押します。
5. 設定したトリガー、または `/msf spell cast` で発動します。

保存済み魔術は `/msf open` の一覧から有効・無効を切り替えられます。Fabric版は専用ボタン、Modなし版はShift＋左クリックで操作します。有効にできる魔術は同時に1件です。

ガチャ機能は含みません。外部プラグインは Bukkit Services API の `FragmentService` を使って欠片を正規発行してください。


## alpha.26の魔術拡張

属性20種、対象フィルター、発動条件、具現化・召喚・領域、創造欠片を追加しました。試験版の操作・制約・更新方法は[拡張ガイド](docs/expansion-alpha26-ja.md)を確認してください。新機能を使うにはPaper版もalpha.26へ更新してください。本番への反映と再起動は別途必要です。

## 補助デスクトップUIの開発

`desktop` モジュールはJava Swingで実装した独立プロセスです。Fabricのビルド時に実行JARを内包するため、利用者はFabric JARのみを入れ替えます。MinecraftのAWT headless設定やGLFWコンテキストは変更しません。

`./gradlew :shared:test :desktop:test :fabric:test :fabric:build` で通常の検証、デスクトップ環境で `./gradlew :desktop:test -PdesktopUiTest` を追加すると実際のウィンドウ操作と補助プロセスの通信・終了を検証します。表示確認画像は `artifacts/desktop-alpha27/` に出力します。`./gradlew :fabric:runClient -PworkspacePreview -PdesktopPreview` はサーバー未接続の使い捨てFabricクライアントで補助プロセスとの命名・保存の往復を検証します。

補助UIとの通信は127.0.0.1の一時TCPポートに限定し、起動ごとのランダム値で認証します。Paperのセッショントークンは補助UIへ渡しません。Minecraftクライアントスレッドで編集世代・回路ID・所有者・所持欠片・ポート型などを検証した後、既存のPaper保存プロトコルを使用します。一般ユーザーのOP設定や未所持欠片は許可しません。通信サイズ上限は2 MBで、入出力はゲーム描画スレッド外で処理します。

同梱するデスクトップUIはGson 2.13.2（Apache-2.0）を使用します。SwingはJava標準ライブラリです。詳細は [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) を参照してください。
