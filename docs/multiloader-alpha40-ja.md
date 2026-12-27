# Minecraft 26.1.2：Fabric / NeoForge / Forge

## 導入

使用しているローダーに合うJARを **1本だけ** クライアントの `mods` フォルダーに配置してください。同じ環境にFabric版・NeoForge版・Forge版を混在させないでください。旧版のMonaSpellForgeは先に取り除きます。

| ローダー | Minecraft | 開発・確認用ローダー | JAR |
| --- | --- | --- | --- |
| Fabric | 26.1.2 | Fabric Loader 0.19.4 / Fabric API 0.155.2+26.1.2 | `MonaSpellForge-Fabric-26.1.2-2.0.0-alpha.40.jar` |
| NeoForge | 26.1.2 | NeoForge 26.1.2.130 | `MonaSpellForge-NeoForge-26.1.2-2.0.0-alpha.40.jar` |
| Forge | 26.1.2 | Forge 64.1.8 | `MonaSpellForge-Forge-26.1.2-2.0.0-alpha.40.jar` |

ゲームとModはJava 25を使用します。ForgeGradleの開発用ランチャーだけはJava 8も要求するため、公式MDKと同じFoojay Toolchain Resolverを設定し、開発用JDKを自動取得できるようにしています。利用者がゲームをJava 8へ変更する必要はありません。NeoForge版・Forge版にFabric APIは必要ありません。Minecraft 1.20.1、1.21.x向けのJARではありません。サーバー側は既存のPaper版を使用し、クライアントのローダー変更に伴うサーバー再起動は不要です。

## 共通の機能

回路工房、可動ウィンドウ、外部ウィンドウ、リング選択、命名、装備管理、入力補完、移動しながらの編集、「プレイ」時の保存待ちなどは同一のJavaソースからビルドします。回路の署名・所有権・Revisionの検証は既存のサーバープロトコルを維持します。

ローダー固有の起動、キー登録、HUD、接続イベント、プラグインメッセージ通信、設定ディレクトリ、Vivecraftの検出を `ClientPlatform` に分離しました。パッケージ名 `net.monacraft.spellforge.fabric` は既存のMixinや外部ウィンドウ連携との互換性のため維持していますが、共通UIはFabric APIを直接参照しません。

- Fabricの入口：`fabric/src/loader/java/.../FabricEntrypoint.java`
- NeoForgeの入口：`neoforge/src/main/java/.../NeoForgeEntrypoint.java`
- Forgeの入口：`forge/src/main/java/.../ForgeEntrypoint.java`
- UI・プロトコル共通実装：`fabric/src/main/java/`（`update/` はFabric専用）

NeoForge・Forgeのネットワークは任意チャネルとして登録し、Paper接続を必須Modの不一致で拒否しないようにします。ワイヤー形式は従来どおり `monaspellforge:bridge` の生バイト列です。ForgeのSimpleChannel用メッセージ番号や文字列の長さは追加しません。

## ForgeのMixin互換性

Forge 64.1.8に同梱されるSponge Mixin 0.8.7は宣言可能な言語互換レベルがJava 21までです。入力補助の `GuiMovementInputMixin` だけをJava 25コンパイラの `--release 21` で別途コンパイルし、Forge用Mixin設定を `JAVA_21` に変換しています。エディター・共有ロジック・Minecraftの実行環境はJava 25のままです。Fabric・NeoForgeのMixinは従来どおりJava 25です。

追加出力をGradleへ登録して配布JARにも含めます。Forgeの開発実行でも `--mixin` で同じ設定を読み込みます。成果物の検査ではMixinのクラスファイル版がForgeのみ65、他2版は69であることも確認します。

## 更新

Fabricの自動更新は継続します。NeoForge・Forgeは今回手動更新です。Fabric用アップデーターとFabric Loaderを他ローダーへ同梱しないため、ローダーを間違えたFabric版への自動差し替えは行いません。NeoForge・Forgeの更新は公式Releasesから対応JARを取得してMinecraft終了後に入れ替えてください。

Vivecraftは各ローダー・Minecraftバージョンに合うものを別途導入してください。VR実機での確認は別途必要です。

## ビルド

```powershell
.\gradlew.bat :fabric:build :neoforge:build :forge:build
.\gradlew.bat check build
```

ForgeGradleの開発実行は `net.minecraftforge.gradle.merge-source-sets=true` でクラスとリソースを同じModルートへ出力します。これにより、リソースだけがModとして検出されて入口クラスを発見できない問題を防ぎます。

成果物は各モジュールの `build/libs/` に生成します。`-sources.jar` はプレイ用ではありません。共有コード、Java-WebSocket、外部ウィンドウのヘルパーを同梱します。

開発用GUI再現（通常起動では自動実行しません）：

```powershell
.\gradlew.bat :neoforge:runClient -PworkspacePreview -PpreviewPlayAutosave
.\gradlew.bat :forge:runClient -PworkspacePreview -PpreviewPlayAutosave
```

メモリの少ないWindows開発環境では、公式ツールがMinecraftのソース生成時に初期ヒープ4GiBを要求して失敗することがあります。開発ツールのJavaヒープのみをローカル環境変数 `_JAVA_OPTIONS=-Xms128m -Xmx3G -XX:ActiveProcessorCount=2` で初期確保を抑えて再実行できます。処理全体の空きメモリも確保してください。1.5GiBの上限では今回のForge用ソース生成がGCを繰り返し、実用的な速度になりませんでした。プレイヤーやサーバーの起動設定を変更するものではありません。

## 参照した公式資料

- [NeoForge 26.1のJava 25・ツールチェーン変更](https://neoforged.net/news/26.1release/)
- [NeoForge公式26.1.2 MDK](https://github.com/NeoForgeMDKs/MDK-26.1.2-ModDevGradle)
- [NeoForgeペイロード登録](https://docs.neoforged.net/docs/networking/payload/)
- [Forge 26.1.2公式配布・MDK](https://files.minecraftforge.net/net/minecraftforge/forge/index_26.1.2.html)

## 検証結果

- 3ローダーのコンパイル・JAR生成と最終 `check build` が成功。成果物検査も3版すべて成功しました。
- 共通自動テスト185ケース中183成功・2スキップ、失敗・エラーなし。
- NeoForge・Forgeの実クライアントで、マウスによる配線、プレイ時の自動保存待ち、保存成功後の復帰、保存失敗時の編集保持、手動保存との待ち合わせ、無関係の応答の除外を確認。`PLAY_PREVIEW_COMPLETE` と画面を確認しました。このUI試験の保存応答は固定応答です。
- Fabric・NeoForge・Forgeそれぞれから、ローカルの実Paper 26.1.2＋MonaSpellForge alpha.39へ接続。実チャネルで `HELLO_ACK` を受信し、回路の作成→命名→プレイで保存→Revision 1を受信→再オープンして名前とRevisionを読み直す試験が成功。3版それぞれの `LOADER_NETWORK_COMPLETE` を確認しました。ここではプレビュートランスポートを使用せず、実際の各ローダーのネットワーク経路を使用しています。
- ForgeはMixin設定も実際に読み込み、`JAVA_21` で有効にした状態でPaperへの接続・保存を確認しています。ゲーム本体・エディターはJava 25です。
- Forgeで発見した送信バッファの早期解放は、ネットワークスレッドでバイト列をエンコードする方式へ修正しました。
- `scripts/verify-client-artifacts.py` で、入口・メタデータ・Mixin・pack.mcmeta・共有コード・外部ウィンドウのヘルパー・WebSocketの同梱、他ローダーへのFabric依存混入防止を検査します。ForgeのMixinはクラス版65、他2版は69を確認しました。
- テストサーバーは正常停止し、3ローダーで保存した回路がSQLiteへ残っていること、`PRAGMA quick_check` が `ok` であることも確認しました。
- VR実機、全装備・全欠片の実戦、実際の3モニター環境、利用者本人のMod構成、本番サーバーへの接続操作は未確認です。本番の再起動・プラグイン差し替え・プレイヤーデータ編集は行っていません。
