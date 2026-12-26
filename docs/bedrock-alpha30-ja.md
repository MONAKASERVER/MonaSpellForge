# alpha.30：統合版の魔術画面と抽選対象

## 欠片ガチャ

`/msf fragmentrandom give <player> <tier> <level> [amount]` の候補から、XMONA連携の22欠片を除外します。レアリティ設定を書き換えても候補へ戻りません。OP専用欠片・創造欠片の除外も維持します。

直接付与、既存回路、所持済み欠片、XMONAとの連携は変更しません。ガチャ設定のプレイヤー置換は引き続き、利用するガチャプラグインに合った `%player_name%` 等を使用してください。

## 統合版でできること

Fabric Modの移植ではなく、Paper＋Floodgateのネイティブフォームで実装します。Switchの方向キーと決定、PEのタップ・画面キーボードを使用できます。

- `/magicequip`：装備・指輪等の装着リンク、予約MP、装備セット、発動条件、魔石、賢者の石、履歴・競合表示。
- `/msf touch`、`/msf bedrock`、`/msf gui`：術式一覧と5×5回路の編集。
- 行とマスを選び、所持品・保管庫の欠片を配置。OP用全欠片パレットは都度OP権限を確認。
- 出力ポート→接続先の同型入力ポートを選択して配線。配線・ノードの削除、魔術の命名、パラメーター名と値の入力、検証・保存。
- 魔導書の術式選択と王笏の味方選択もフォームへ切り替え。選択後は画面を閉じて通常操作へ戻る。
- 保存・装備変更はJava版と同じ署名、所有権、保管庫台帳、世代番号、回路検証を使用。フォームは一度だけ応答を受理し、古い画面・退出後・120秒を過ぎた応答を拒否。

未保存の編集は退出で破棄します。回路の削除では埋め込んだ欠片も失われます。回収する場合は先にマスから外して保存してください。装備へ登録済みの回路は、回路保存後に装備画面から登録を更新してください。

## 配布と導入

`scripts/build-bedrock-pack.py` は独自の小さなアイコンパック `MonaSpellForge-Bedrock-2.0.0-alpha.30.mcpack` を生成します。音楽、既存テクスチャ、グローバルUI定義、Behavior Pack、スクリプトは含みません。Geyserへ既存の全体リソパと併用して配布する追加パックです。

1. Mainを通常停止し、既存JAR・プラグインデータをバックアップしてPaper alpha.30へ入れ替える。
2. プロキシの `Geyser-BungeeCord/packs/` に新しいmcpackを置く。既存のSlimefun、CraftEngine等のパックを削除しない。
3. Geyserの `gameplay.force-resource-packs: true` を維持する。今回調査した稼働環境では既に有効。
4. Mainとプロキシを通常の手順で反映し、統合版でプロキシへ再接続する。Main／資源間の移動時に別パックを再送しない。
5. `/magicequip` と `/msf touch` を実機確認する。問題がある場合は `/magicequip paper` で従来のチェスト画面へ戻れる。

Floodgate APIは既存プラグインの公開APIを任意連携で使用します。別コピーを製品JARへ同梱しません。バックエンドへFloodgateデータが転送され、プロキシとバックエンドが同じ鍵を使用することが前提です。`bedrock-ui.enabled: false` で無効化できます。Floodgate未導入時は従来のJava／チェストGUIを維持します。Java側Fabric alpha.29は引き続き使用でき、今回の変更のためのMod更新は必須ではありません。

## 技術上の制限

GeyserはBehavior Pack／アドオンをサポートしません。Fabricの自由配置ウィンドウ、VR、3モニター、Javaキーバインドをこのパックで提供することはできません。リソースパックは参加時にダウンロードを要求する方式で、端末へModを無断インストールするものではありません。必須パックを拒否したプレイヤーは参加できません。

フォーム中に移動しながら編集するUIや、見た目を完全に作り替えたリング操作は今回の統合版UIに含みません。既存の装備使用・長押しは通常の統合版操作を利用しますが、Switch／PEでの実機操作・全装備の発動網羅は未検証です。パラメーターは名前・値を入力する基本画面で、ArcSysの専用IDEは移植していません。

## 検証

Java 25で `./gradlew.bat check build -PbedrockSdkJar=artifacts/floodgate-runtime.jar` 成功。任意の検証用JARは管理対象外で、公開・同梱しません。

| モジュール | ケース数 | 失敗 | スキップ |
|---|---:|---:|---:|
| shared | 45 | 0 | 0 |
| paper | 52 | 0 | 0 |
| fabric | 17 | 0 | 0 |
| desktop | 6 | 0 | 2 |

追加テスト：XMONA全22種を全tier／levelとレアリティ上書きから除外、旧所持・直接参照を維持、フォーム応答の失効と重複拒否、実際のCumulus実装による画像付きボタンのJSON化・クリック、取消・範囲外応答・長すぎる入力の拒否。

本番から独立したループバックPaper 26.1.2 build74で、Floodgate 2.2.5＋alpha.30の同時起動・ネイティブフォームAPI初期化・正常停止を確認。Switch／PE実機での描画・入力・必須パック受信は未確認です。

## 参照とライセンス

- [Geyser：パックの対応範囲](https://geysermc.org/wiki/geyser/packs/)
- [Geyser：ネイティブフォーム](https://geysermc.org/wiki/geyser/forms/)
- [Floodgate APIとプロキシ転送の前提](https://geysermc.org/wiki/floodgate/api/)

Floodgate・Cumulusの公開ソースはMITライセンスです。今回の任意API連携に新たな実行依存の配布物はありません。画像パックはこのリポジトリ内のスクリプトから生成するオリジナルの図形です。
