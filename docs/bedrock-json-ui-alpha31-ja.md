# alpha.31：統合版JSON UI

alpha.30の統合版フォームを、水色半透明の魔導ウィンドウで表示するリソースパックを追加します。魔導装備、術式選択、回路編集、名前・設定入力が対象です。魔術の実行と保存はPaper、画面はJSON UI、操作結果は既存のFloodgate/Cumulusフォームという構成です。

## ビヘイビアーパックについての調査

Geyserの公式仕様ではBehavior Pack／アドオンは未対応です。単にファイルを参加者へ配信しても、JavaサーバーにはBedrockのエンティティ動作・イベント・Script API等を実行する環境がありません。一般のビヘイビアーパックを無変更で実行するには、そうした環境まで別途実装する必要があります。

今回、Geyser本体の改変や「任意のビヘイビアーパックに対応した」という扱いはしていません。MonaSpellForgeの魔術処理は既存のPaper実装を使い、表示部分をJSON UIで作りました。クライアントへ追加の実行コードを入れる必要はありません。

## 画面と操作

- `/magicequip`：装備管理、術式枠、発動条件、魔石、予約MP、装備セット。
- `/msf touch`：術式一覧、5×5回路のマス選択、欠片・ポート選択、配線、命名、検証保存。
- 水色の枠、半透明の背景、タイトル、画面を閉じるボタン、選択中のボタンを示す配色。
- 本文・候補・入力欄・送信は標準のネイティブ部品を再利用。タップとコントローラーの操作経路、フォームID・ボタン番号・入力応答は変更しません。
- 画面の安全領域内へ収まる大きさで配置し、大きな画面では420×300論理ピクセルを上限にします。長い内容はスクロールで操作します。

画面はサーバーフォームの制約に従います。5×5回路を自由なドラッグ操作に変えたり、閉じずに移動しながら編集したり、VR・複数モニターを提供するものではありません。

## 登録・既存パックとの関係

パック内の `ui/_ui_defs.json` に次の2ファイルを登録します。

- `ui/mona_spellforge.json`：独自ウィンドウと、長形式・入力形式の表示分岐。
- `ui/mona_spellforge_router.json`：標準のサーバーフォーム生成先へ接続。

`MSFUI31 | ` という専用タイトル識別子の画面だけを独自ウィンドウへ振り分けます。他のフォームは既存の `server_form.long_form`／`server_form.custom_form` を使います。

実プロキシで `Splatoon-Bedrock-Pack.zip` に `ui/server_form.json` があることを確認しました。そこにはメニュー等にバナーを重ねる定義があるため、今回のパックへ同名ファイルやSplatoonの定義をコピーせず、専用の登録ファイルから接続しています。ただし、Bedrock実機でのパック積層・画面切替の検証はまだです。同じサーバーフォーム生成先を別のパックも置き換える場合は、登録順や定義の統合が必要です。

## 導入と復旧

1. MainのPaper alpha.31とプラグインデータを通常の停止・バックアップ手順で反映。
2. Geyserの `packs/` へ `MonaSpellForge-Bedrock-2.0.0-alpha.31.mcpack` を配置。alpha.30のUIパックが入っている場合は入れ替えます。同じUUIDの旧版と新版を同時に置かないでください。既存のSlimefun／CraftEngine／Splatoon等は維持します。
3. MainとGeyserへ更新を反映し、統合版でプロキシへ再接続。既存の必須パック設定を維持します。
4. Switch／PEで装備画面、名前入力、スクロール、決定・戻る、他プラグインのフォームを確認。

`bedrock-ui.json-ui: false` にして `/msf reload` すると、その後に開く画面は通常タイトルになり、標準フォームへ戻ります。パックを外すために今すぐ全員を再接続させる必要はありません。`/magicequip paper` のチェスト画面も残しています。`bedrock-ui.enabled: false` ではフォーム連携自体を停止します。

このパックはalpha.31のPaperと組み合わせてください。alpha.30の画面名はテーマの対象にせず、従来どおり表示します。Java版Fabricの更新は今回のために必須ではありません。

## 作成・検証

```powershell
py -3.12 scripts/build-bedrock-pack.py
py -3.12 scripts/test_bedrock_pack.py
.\gradlew.bat check build '-PbedrockSdkJar=artifacts/floodgate-runtime.jar'
```

生成物は `artifacts/` 内のmcpackです。パックUUIDはalpha.30から維持し、バージョンを `[2,0,31]` へ上げています。24ファイルで、Behavior Pack・スクリプト・音声は含みません。図形・アイコンはリポジトリのスクリプトで生成したものです。

パックの6テストで、JSON・登録先・標準画面への分岐、Java側との識別子一致、標準入力応答の維持、画像CRC・9スライス設定、再現可能なZIP、論理画面サイズでの外枠・本文の寸法を確認します。これらは静的な構成検証であり、Bedrockの描画エンジンを再現する試験ではありません。

Gradleテストにタイトル切替2ケースを追加。実際のCumulus APIによるフォーム送受信形式の検証も維持しています。Switch／PEでの実描画、フォーカス、スクロール、キーボード入力、他パックとの同時利用は実機未検証です。本番へは反映待ちで配置し、まだ再起動していません。

## 参考資料

- [ユーザー指定：JSON UIの解説](https://qiita.com/shizuku86710/items/8832f6010ed4426552b9)
- [公式：UIファイル登録](https://learn.microsoft.com/en-us/minecraft/creator/reference/content/jsonuireference/examples/jsonuicomponents/ui_defs)
- [公式：名前空間とUI継承](https://learn.microsoft.com/en-us/minecraft/creator/reference/content/jsonuireference/examples/jsonuicomponents/ui_screen)
- [Mojang公式サンプル：標準サーバーフォーム](https://github.com/Mojang/bedrock-samples/blob/main/resource_pack/ui/server_form.json)
- [Geyser：パック対応範囲](https://geysermc.org/wiki/geyser/packs/)
- [公式：ビヘイビアーとクライアント表示の役割](https://learn.microsoft.com/en-us/minecraft/creator/documents/introductiontoaddentity)
