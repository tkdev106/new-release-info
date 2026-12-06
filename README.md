# new-release-info

登録したアーティストの新譜を通知してくれる Android アプリ「New Music Bell」です。
アルバム・EP・シングルに加えて、発売予定の作品も通知します。

## 機能

- 新譜のチェック: Apple の公開カタログ（iTunes Search API）を6時間おきに端末内で確認します
- アーティストの登録: 名前で検索するほか、「よく聴く」タブから登録できます。よく聴くアーティストは、音楽アプリの再生中の情報から集計しています（通知へのアクセスの許可が必要です）
- おすすめのアーティスト: 登録したアーティストをもとに、好みに合いそうなアーティストを AI が提案します。提案された名前は Apple のカタログで実在を確かめ、見つかったものだけを表示します。更新ボタンを押したときのほか、選んだ頻度（毎日・3日ごと・毎週）で自動的に取り直します。自動で取り直したときに初めて提案されたアーティストがいれば、1件の通知にまとめてお知らせします
- ホーム画面のウィジェット（Jetpack Glance）
- データはすべて端末内（`files/state.json`）に保存します

## 構成

- アプリ: Kotlin、Jetpack Compose、WorkManager、OkHttp
- サーバ: `server/`（Cloudflare Workers）。おすすめのアーティストを AI に問い合わせるときは、アプリから直接ではなく、このサーバを経由します。AI の API キーをアプリに持たせないためです。使う AI は差し替えられる作りにしていて、今は Gemini を使っています。詳しくは [`server/README.md`](server/README.md) を参照してください

## ビルド

JDK 21 が必要です（Java 25 では Gradle 8.14 が動きません）。

```bash
./gradlew verify          # lint・単体テスト・APK のビルドをまとめて実行
./gradlew assembleDebug   # APK だけをビルド
```

APK は `app/build/outputs/apk/debug/app-debug.apk` に出力されます。push すると GitHub Actions が同じ検証を実行し、APK を成果物（app-debug）として保存します。

## テスト

```bash
./gradlew testDebugUnitTest   # アプリの単体テスト
cd server && npm test         # サーバのテスト
```

`CheckerTest` は実際の Apple のカタログ API に問い合わせます。
