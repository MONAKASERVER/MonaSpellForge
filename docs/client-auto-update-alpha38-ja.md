# Fabric alpha.38：Modの自動更新

## 最初だけ必要な操作

1. Minecraftを終了します。
2. 従来のMonaSpellForge Modをalpha.38へ手動で入れ替えます。旧JARとalpha.38の両方をmodsへ残さないでください。
3. Minecraftを起動します。自動更新は既定でONです。

**alpha.37以前には更新機能がないため、初回のalpha.38だけは手動導入が必要です。** この機能はJava版Fabricのクライアント用です。サーバープラグイン・Fabric Loader・Fabric API・他のModは自動更新しません。サーバーMainはalpha.37のまま利用できます。サーバーの再起動も不要です。

## 以後の流れ

- 起動後約10秒と、以後30分ごとに公式 `MONAKASERVER/MonaSpellForge` Releasesを確認します。
- 同じMinecraft版・同じメジャー版で現在より新しい公開版を取得します。alpha／beta／rcを含むプレリリースも既定で対象です。draft、同一版、旧版、別Minecraft版は対象外です。直近30リリースから探します。
- バックグラウンドで取得し、配布側のSHA-256、Mod ID、版、通信プロトコル、Minecraft／Java／Loader／必要なModと競合を確認します。
- 準備ができると「Minecraft終了後に適用します」と通知します。そのまま遊び続けられます。
- 通常のMinecraft終了時に専用の小さなJavaプロセスを起動します。ゲームのJavaプロセスが終了するまで待ち、旧版をバックアップしてから同じJARを原子的に差し替えます。
- **次回起動時から新版になります。** ゲーム自体を強制終了・自動再起動する機能ではありません。終了後は数秒待ってから次回起動してください。

初回に入れたJARの**ファイル名は維持**します。たとえばファイル名がalpha.38のままでも、中のModはalpha.39へ更新されます。実際の版はMod一覧や `/msfupdate` で確認してください。この方法で新旧2つのJARを同時に残さず更新します。

## コマンドと設定

| コマンド | 内容 |
|---|---|
| `/msfupdate` または `/msfupdate status` | 現在の更新状態 |
| `/msfupdate check` | 今すぐ確認 |
| `/msfupdate off` | 自動更新をOFF。準備済み更新も終了時に適用しません |
| `/msfupdate on` | ONに戻して確認 |

これらはクライアント内で処理します。サーバーのOP権限は不要です。

設定は使用中のゲームフォルダーの `config/monaspellforge-updater/settings.json` にあります。

```json
{
  "enabled": true,
  "includePrereleases": true,
  "checkIntervalMinutes": 30
}
```

確認間隔は15～1440分の範囲です。ファイルを直接編集した設定は次回起動時から適用します。壊れた設定ファイルは、自動更新をOFFとして扱います。

更新データ・適用結果は同じフォルダーの `pending.properties` と `installer.log`、旧JARは `backups/` に残ります。回路データ・工房レイアウト・キーバインドなどの設定は削除しません。バックアップを手動で戻す場合は、Minecraftと更新用Javaプロセスの終了後に行い、MonaSpellForgeのJARを1つだけmodsへ置いてください。

## 取得・適用に失敗した場合

ネットワーク障害、GitHubの取得制限、破損、不適合、書き込み不可などでは更新を見送り、現在の版を利用できます。必要なJavaやFabric APIを自動インストールすることはありません。取得済みファイルの不整合や、準備後にユーザーがJARを手動変更した場合は、そのJARを上書きしません。

ファイルのロックは終了後も最大約60秒再試行します。差し替えには同じmods内の一時ファイルと原子的な置換を使い、対応しないファイルシステムでは旧版を保持します。現在版はバックアップと照合して保存します。

通常の `mods/` 直下へ単独JARとして入れた場合が対象です。開発環境、入れ子のMod、外部フォルダーへのリンク、mods以外から注入する特殊な起動構成では自動更新を停止し、手動導入を使います。

## 更新を公開する側の条件

- 公式リポジトリへ `v2.0.0-alpha.39` のような版タグで公開します。GitHubの「latest」だけには依存せず、Releases一覧からプレリリースも確認します。
- 同じMinecraft版の配布名 `MonaSpellForge-Fabric-26.1.2-2.0.0-alpha.39.jar` を維持します。
- GitHub APIのアセットdigestを使用し、ない場合は同じリリースの `SHA256SUMS*.txt` から**完全一致するファイル名**のSHA-256を取得します。どちらも取得できなければ適用しません。
- `fabric.mod.json` の `custom.monaspellforgeUpdater`（schema 1、protocol 1）と正しい依存情報を維持します。通信互換を失う更新でprotocolを偽って維持しないでください。別メジャー版や別Minecraft版は手動移行です。
- 更新先は公式リポジトリとGitHubの配布用ホストに限定したHTTPSです。ゲームサーバーから任意の配布URLを指定する機能はありません。プレイヤーUUID・回路・インベントリなどを更新確認へ送信しません。

参照：[GitHub Releases API](https://docs.github.com/en/rest/releases/releases)、[Release assets API](https://docs.github.com/en/rest/releases/assets)、[Fabric LoaderのModOrigin](https://github.com/FabricMC/fabric-loader/blob/master/src/main/java/net/fabricmc/loader/api/metadata/ModOrigin.java)。

## 検証

`check build` 成功。shared 57・Paper 72・Fabric 43・Desktop 6、計178ケース中176成功・2スキップ・失敗なし。

追加17ケースで、プレリリースの版比較、互換版の選別、公式URLと転送先、SHA-256と正しいJARの確認、Minecraft／Loader／Java／必須Mod・競合・プロトコルの不一致、現在JARの維持、バックアップ、手動変更とパス逸脱の拒否、取消、適用済みの再実行を検証しました。別のJavaプロセスがJARを開いている間は差し替えず、そのプロセスの終了後にスタンドアロンのインストーラーが適用することも確認しています。

実際のMinecraftクライアントでも、開発専用の隔離プロフィールへ更新を準備し、ゲーム中の旧JARを維持、終了イベントから補助プロセスを起動、実際のゲームJVM終了後の差し替え、旧JARのバックアップ、読み込み対象JARが1つだけであることを確認しました。通知のスクリーンショットも確認しています。通常のユーザーの `.minecraft/mods` は変更していません。

公式GitHub APIから実際の公開Modを取得し、アセットdigestとの一致まで確認しています。これとは別に、不適合・破損等の試験にはローカルの固定データを使用しています。

開発用の終了試験（キャッシュ済みMinecraft資産とビルド済みFabric JARが必要）：

```powershell
.\gradlew.bat :fabric:runClient -PworkspacePreview -PpreviewUpdater --offline -x :fabric:downloadAssets
py -3.12 scripts/verify-updater-preview.py
```

`-PpreviewUpdaterRemote` を追加すると、隔離プロフィールの旧版としてalpha.37を想定し、公式公開版の取得も含めて試験します。開発環境かつ明示的なプレビュー設定がある場合だけ有効です。

未確認：ユーザー本人のランチャー／実インストールでの自動更新、macOS／Linuxの実機、全Modpackとの組み合わせ。将来版の互換性は、その版の公開時にも確認が必要です。
