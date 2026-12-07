# new-release-info

登録したアーティストの新譜（アルバム・EP・シングル、発売予定を含む）を通知する Android アプリ「New Music Bell」（2026-12-06 に「New Releases」から改名）。
ライブ情報は規約の理由で扱わない。アプリの内部 ID（パッケージ名、`applicationId`）は `app.newmusicbell`（2026-12-07 に Play へ初登録する前に `app.otoshirase` から変更。Play に登録した後は変えられない）。コードのパッケージ（`namespace`）は `app.otoshirase` のまま。中継の Worker 名は `new-releases-suggest` のまま（旧称の名残。変えると URL の変更になる）。

| 知りたいこと | 場所 |
| --- | --- |
| 新譜の取得・判定 | `app/src/main/java/app/otoshirase/data/AppleCatalog.kt`, `work/Checker.kt` |
| 保存データ（端末内の JSON） | `data/Models.kt`, `data/Store.kt` |
| 画面 | `ui/MainActivity.kt`, `ui/Theme.kt` |
| ウィジェット | `widget/` |
| 通知 | `notify/Notifier.kt` |
| おすすめの定期通知（頻度・重複の判断） | `data/SuggestionSchedule.kt`, `work/SuggestionWorker.kt` |
| よく聴くアーティストの集計 | `playback/NowPlayingService.kt` |
| 文言 | `res/values/strings.xml`（英語・既定）, `res/values-ja/strings.xml`（日本語） |
| おすすめアーティスト（アプリ側） | `data/Suggestions.kt`（判断とインターフェース）, `data/WorkerSuggestionSource.kt`・`data/AppleArtistCatalog.kt`（実装）、`data/RequestAuth.kt`・`data/PlayIntegrityAuth.kt`（中継への名乗り方。APK 版はトークン、Play 版は Play Integrity）, `App.kt`（組み立て） |
| Play に出す手順（署名・版の番号） | `RELEASE.md` |
| おすすめアーティストの中継（Gemini、Cloudflare Worker） | `server/`（手順は `server/README.md`。テストは `cd server && npm test`。ログは `server/src/log/` の `Logger` 越しに Workers Logs へ） |

## コマンド

```
./gradlew verify   # 完了の定義。lint → 単体テスト → assembleDebug
```

- **完了の定義は `./gradlew verify` が緑になること。** CI（`.github/workflows/ci.yml`）が同じものを走らせ、デバッグ APK を成果物に出す
- このプロジェクトの Gradle 8.14 は Java 25 では動かない。手元では JDK 21 を使う: `JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`
- テストを skip・無効化して緑にしない。lint の規則を緩めて緑にしない
- 画面の確認はエミュレーター（AVD `Medium_Phone_API_37.0`、`~/Library/Android/sdk/platform-tools/adb`）で行う。見た目を変えたらライト・ダーク、日本語・英語の両方で確かめる

## 技術

- Kotlin、Jetpack Compose（Material 3）、ウィジェットは Glance、定期チェックは WorkManager、通信は OkHttp、保存は kotlinx.serialization で `files/state.json`
- 新譜データは Apple の iTunes Search API（端末が日本語なら日本ストア、それ以外は米国ストア。無料・認証なし）。発売前の作品も載るので「発売予定」が分かる
- アーティスト画像は Apple Music の公開ページの `og:image`（`data/ArtistImages.kt`）。公式 API ではないので、取れなければ最新作のジャケット → 頭文字の順で代用する
- 新譜をタップしたら、再生回数がいちばん多い音楽アプリの検索画面で開く（`data/MusicApps.kt`）。開けなければ Apple Music の URL

## 決めたこと（覆すときはユーザーに聞く）

- おすすめアーティストは Gemini に名前だけを出させ、Apple のカタログで実在を確かめたものだけを出す。キーは Cloudflare Worker（`server/`）に置き、アプリには入れない。LLM は Worker の `LlmProvider`（`server/src/llm/`）越しに使い、差し替えられるようにする。Firebase AI Logic は Google Play で配らないと App Check が活きないので採用しない。理由文は出さない。おすすめの取得は、利用者が更新ボタンを押したときと、利用者が選んだ頻度（オフ／毎日／3日ごと／毎週、既定はオフ）での裏の取り直し（`work/SuggestionWorker.kt`）だけ。裏では初めて出す人がいたときだけ 1 件にまとめて通知する。同じ名前ばかり返らないよう、前に出した名前を中継に `exclude` で渡す
- **費用がかかるものは使わない。** Spotify Web API（開発者の Premium 必須・利用者 5 人まで・発売予定が取れない）と Apple Music API（年 $99）は採用しない
- よく聴くアーティストは「通知へのアクセス」で音楽アプリの再生中情報（MediaSession）だけを読んで集計する。通知の中身は読まない
- 色は端末の壁紙から取る（dynamic color）。書体は端末標準。ダークモード対応
- 文言は短く分かりやすく。既定（`values/`）は英語、`values-ja/` に日本語。タブ名（New Releases / Artists / Most Played）とアプリ名（New Music Bell）は全言語で英語。新譜の一覧の画面とウィジェットの名前は「New Releases」のまま（`translatable="false"`）
- アイコンは青地（#3360FF）に、黒いレコードを持ちオレンジのベルを鳴らす白いロボット（ストア用の元絵は `docs/store/icon.svg`）。部品の重なりは地の青の細い隙間として抜き、縁取りの線は使わない。テーマアイコン用の単色版は目・レコードの溝とラベル・隙間を穴として抜く。通知アイコンは小さく出るのでロボットの頭だけ
- ウィジェットはジャケットを新しい順に横並び。背景は「標準／透過・白い文字／透過・黒い文字」をウィジェットごとに選べる
- 実在のジャケット画像やアーティスト画像をリポジトリに入れない（公開リポジトリのため）

## 守ること

- コード上の識別子は英語。コメントと文書は日本語。コメントには「なぜそうしたか」だけを書く
- 画面の文字は必ず文字列リソースに置き、英語と日本語の両方を書く
- 依存ライブラリを足すときは止まって聞く
- `main` に直接コミットして push する（使うのは本人だけのため）。コミットメッセージは日本語。`main` の履歴は書き換えない

## テスト

- `CheckerTest` は実際の Apple カタログ API に問い合わせる結合テスト（通信が要る）
- `SuggestionsTest` は中継とカタログを偽物に差し替えて、検証・除外・カタログ結果の記憶を確かめる
- `MusicAppsTest`・`ArtistImagesTest` は Android に依存しない判断を JVM で確かめる。Android に依存しない判断はこのように切り出してテストする
- テスト名は振る舞いを日本語の文で書く（例: `` fun `再生回数がいちばん多いアプリを選ぶ`() ``）
- 通知・ウィジェット・再生中情報の集計は端末でしか確かめられない。変えたらエミュレーターで実際に動かす
