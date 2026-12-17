# Quest Reader

Meta Quest (Horizon OS) 向けの OPDS 対応電子書籍リーダーです。Android ネイティブ (Kotlin) で書かれ、Quest では 2D パネルアプリとして動きます。EPUB の解析と表示には [Readium Kotlin Toolkit](https://github.com/readium/kotlin-toolkit) を使っています。

主な接続先は [shoka](https://github.com/negineri/shoka) ですが、OPDS 1.x のカタログなら他のサーバーにも接続できます。

## できること (v0.1)

- OPDS 1.x カタログの閲覧 (ナビゲーション、ページ送り、OpenSearch 検索)
- Basic 認証 (shoka のアプリパスワード)。パスワードは Android Keystore の鍵で暗号化して保存します
- EPUB のダウンロードと表示 (リフロー / 固定レイアウト、縦書き)、読書位置の保存、文字サイズの変更
- OPDS-PSE によるストリーミング (ダウンロードせずにページ画像を順に取得。続きはサーバーと端末の記録の新しい方から)
- 没入モード: 読書画面を視界を囲む曲面パネル (Meta Spatial SDK) で表示。本のダイアログで切り替え可能。スティック上下で大きさ、グリップを握りながらスティック上下で距離、スティック左右でページ送り。読書画面の上下のバーは出さず、A / X ボタンで別の操作パネルを出し入れする (パネルの大きさ・距離、見開き、右開き/左開き、音声、文字の大きさ、ページ移動、本を閉じる)。パネルを出している間はスティックで本を動かさない
- 音声付き EPUB (EPUB 3 Media Overlays): 固定レイアウトの本で、表示中のページの音声を自動で再生し、読み終わったら次のページへ (自動めくりはオフにもできます)。音声はダウンロードした本だけで、ストリーミング (OPDS-PSE) では再生されません
- 横長のパネルでの見開き表示 (表紙は単独、縦長のページを 2 枚並べる、横長のページは単独。右開き / 左開きを切り替え可能)
- Quest 向けの操作: 画面下のページ送りボタン、左右端のタップ、PageUp / PageDown / 矢印キー

まだできないこと: PDF、リフロー型 EPUB の音声再生、ダウンロード済みの本の一覧、しおり。

## Quest へのインストール

1. Quest を開発者モードにします ([Meta のドキュメント](https://developers.meta.com/horizon/documentation/native/android/mobile-device-setup/))。
2. APK を用意します。GitHub Actions の `CI` ワークフローの成果物 `quest-reader-debug-apk` をダウンロードするか、手元でビルドします。
3. USB で接続して `adb install -r app-debug.apk` を実行します (Meta Quest Developer Hub からでも可)。
4. Quest のアプリ一覧の「提供元不明」から起動します。

## 使い方 (shoka の場合)

### コードで接続 (おすすめ)

Quest で長いパスワードを打たずに接続できます。shoka のコードでの接続 (デバイス認可) に対応したバージョンが必要です。

1. アプリで「サーバーを追加」を押し、shoka のアドレス (例: `shoka.example.com`) を入れて「コードを表示」を押します。
2. PC やスマホで表示された URL (`https://<shoka のホスト>/device`) を開き、Quest に出ているコードを入力して「接続する」を押します。スマホなら QR コードを読み取るだけでコード入力済みのページが開きます。
3. Quest の画面が自動でカタログに切り替わります。登録済みのサーバーと同じなら、そのパスワードを更新します。

### ユーザー名とアプリパスワードで登録

1. shoka の管理画面で「アプリパスワード」を発行します。
2. アプリで「サーバーを追加」→「ユーザー名とアプリパスワードで登録する」を押し、URL に `https://<shoka のホスト>/opds`、ユーザー名に画面に表示される OPDS ユーザー名、アプリパスワードを入力します。保存時に接続を確認します。

カタログから本を選び、「ダウンロードして読む」を押すと読めます。固定レイアウトの EPUB (コミックなど) は Readium の `FixedWebRendition` で表示します。サーバーが OPDS-PSE に対応していれば「ストリーミングで読む」も選べます。

URL にクエリを付けた場合 (例: `/opds?pseQuality=low`)、カタログ内のリンクにもサーバー側で引き継がれます。

認証情報は https のサーバーにのみ送ります (Android の既定で http の通信は拒否されます)。また、登録した URL と同じオリジン (スキーム・ホスト・ポート) へのリクエストにだけ `Authorization` ヘッダーを付けます。

## ビルド

JDK 17 以上と Android SDK (compileSdk 37) が必要です。Android Studio で開くか、次を実行します。

```bash
./gradlew testDebugUnitTest   # ユニットテスト
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

## 構成

| パッケージ | 内容 |
| --- | --- |
| `data` | サーバー設定 (DataStore)、パスワードの暗号化 (Keystore)、本のダウンロードと読書位置 |
| `opds` | OkHttp による取得、Readium の OPDS1 パーサーでの解析、検索リンクの解決、Basic 認証 |
| `ui` | Jetpack Compose の画面 (サーバー一覧、サーバー編集、カタログ、本の詳細) |
| `reader` | Readium で本を開き、`EpubNavigatorFragment` で表示する `ReaderActivity` |

パネルの初期サイズは `AndroidManifest.xml` の `<layout>` で指定しています ([Horizon OS のパネルサイズ](https://developers.meta.com/horizon/documentation/android-apps/panel-sizing))。
