# Mood You

[English](README.md) | 日本語

**Mood You**（`io.github.haukist.moodyou`）は、Daylio に着想を得て開発された **完全オフライン・オープンソース** の Android 向け気分トラッカー＆マイクロ日記アプリです。  
`INTERNET` 権限を一切要求せず、すべての記録・写真・音声メモ・設定データを端末内ローカルに保存します。UI には **Material 3 Expressive** を採用しています。

- **対応 OS**: Android 10 以上（`minSdk = 29` / `targetSdk = 36` / `compileSdk = 37`）
- **パッケージ名**: `io.github.haukist.moodyou`

---

## 主な機能

### 1. 記録・ジャーナリング（記録タブ）
- **5段階の気分管理**: 5つの気分グループをベースに、カスタム気分の追加・編集・アイコン選択・並び替え・アーカイブに対応
- **アクティビティ＆グループ管理**: グループ分けされたアクティビティアイコンをタップするだけで素早く行動タグを記録
- **尺度（Scales）記録**: 5段階テキスト評価や 1〜10 の数値スライダーで睡眠・集中度・ストレスなどの指標を記録
- **リッチなノート編集**: タイトル・本文の記録、Markdown 風書式（太字・斜体・見出し・箇条書き・引用など）の整形表示、内蔵 9 種＋カスタム文章テンプレートの挿入
- **メディア添付＆お気に入り**: 複数の写真添付（フォトギャラリーから横断閲覧可能）、音声メモの録音・再生、お気に入り登録
- **深夜記録サポート**: 日付変更後（深夜0時以降）に「昨日の記録」として登録する機能に対応
- **検索＆思い出**: キーワード・気分・アクティビティによる検索・フィルタリング、過去の同日の振り返り（思い出 / On This Day）

### 2. 統計・インサイト・レポート（統計タブ）
- **連続記録（Streak）**: 現在の連続記録日数・最長記録日数・直近7日間の記録状況を表示
- **月間グラフ＆半円ゲージ**: 気分の推移ラインチャートと気分割合の半円ゲージを表示
- **高度なインサイト**:
  - **気分安定度（Mood Stability）** の算出
  - **曜日別平均気分** の分析
  - **アクティビティ影響度（Influence on Mood）** と **共起分析（Often Together）**
  - **尺度（Scales）トレンド** の確認
- **週次・月次・年次レポート**: 期間ごとの傾向をまとめたレポート画面
- **実績バッジ（Achievements）**: 3段階スター評価を備えた全 21 種類の実績システム

### 3. 目標・習慣（目標タブ）
- アクティビティと連動した習慣・目標の設定
- 達成状況と進捗のトラッキング

### 4. カレンダー＆大切な日（カレンダータブ）
- **月間気分カレンダー**: 日ごとの気分カラーを一覧表示し、指定日の記録追加・閲覧に対応
- **Year in Pixels**: 1年分の気分をピクセルグリッドで俯瞰表示
- **大切な日（Milestones）**: カウントダウン／経過日数表示、年次繰り返し、当日・前日・1週間前・1か月前の事前通知設定

### 5. 外観・通知・プライバシー（その他タブ）
- **テーマ＆カラーカスタマイズ**:
  - ライト / ダーク / システム設定連動、AMOLED ピュアブラック対応、Dynamic Color（Android 12+）対応
  - 4種類のプリセットパレット（フレッシュミント / ウォームサンセット / オーシャンカーム / パステルベリー）＋カスタム 5 色パレット編集
  - 週の始まり（日曜日 / 月曜日）設定
- **リマインダー通知**: 複数時刻のリマインダー設定および端末再起動後の自動再スケジュール
- **アプリロック**: 4桁 PIN コードロックおよび生体認証（指紋・顔認証等）ロック

### 6. バックアップ・移行・エクスポート・ウィジェット
- **手動バックアップ＆復元**: ZIP 形式のバックアップおよび **PBKDF2-HMAC-SHA256 + AES-256-GCM** による暗号化バックアップ（`.moodyou.enc`）に対応
- **SAF 自動バックアップ**: Android Storage Access Framework（SAF）で選択した任意フォルダへ毎日 / 毎週の自動バックアップを実行（最新 5 世代を保持）。Android Keystore によるパスフレーズ保護に対応しており、Syncthing や Nextcloud 等の同期フォルダと組み合わせることで独自クラウドを使わずに端末間同期が可能です
- **Daylio からのデータ移行**: Daylio の **CSV** および **`.daylio` バックアップファイル** のマージインポートに対応（重複エントリーは自動スキップ）
- **CSV / PDF エクスポート**: CSV 出力、およびサマリー・気分集計・写真・音声メモ情報の含有オプション付き印刷用 PDF レポート出力に対応
- **ホーム画面ウィジェット（Jetpack Glance）**:
  1. クイック気分入力
  2. 気分ミニグラフ
  3. 今日の目標
  4. 大切な日カウントダウン

---

## プライバシーと使用権限

Mood You は **`android.permission.INTERNET` を一切使用しません**。ネットワーク通信を行わず、外部サーバーへのアナリティクス送信や広告 SDK も含まれません。

[`AndroidManifest.xml`](app/src/main/AndroidManifest.xml) で宣言している権限は以下の通りです。

| 権限 | 用途 |
| :--- | :--- |
| `POST_NOTIFICATIONS` | 記録リマインダー・大切な日・日々の振り返り通知の表示 |
| `RECEIVE_BOOT_COMPLETED` | 端末再起動後のリマインダー再スケジュール |
| `SCHEDULE_EXACT_ALARM` | 指定時刻どおりのリマインダー通知スケジュール |
| `USE_BIOMETRIC` | 生体認証によるアプリロック解除 |
| `VIBRATE` | 通知時のバイブレーション |
| `RECORD_AUDIO` | エントリーへの音声メモ録音 |

---

## 技術スタック

| カテゴリ | 採用技術・ライブラリ |
| :--- | :--- |
| 言語 / ビルド | Kotlin `2.3.20` / Android Gradle Plugin `9.1.1` / KSP `2.3.14` / JDK `17` |
| UI フレームワーク | Jetpack Compose (`BOM 2026.03.01`) / Material 3 (`1.5.0`, `MaterialExpressiveTheme`, `MotionScheme.expressive()`) / `androidx.graphics:graphics-shapes` (`1.1.0`) |
| データベース / 設定 | Room (`2.8.5`, Schema `v3`) / DataStore Preferences (`1.3.0`) / `kotlinx.serialization` (`1.13.0`) |
| バックグラウンド / 連携 | WorkManager (`2.12.0`) / Jetpack Glance (`1.2.0`) / AndroidX Biometric (`1.1.0`) / DocumentFile (`1.1.0`) |
| テスト | JUnit 4 (`4.13.2`) / `kotlinx-coroutines-test` (`1.10.2`) / Compose UI Test / Room Testing / WorkManager Testing / Espresso |

---

## ディレクトリ構成

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── kotlin/io/github/haukist/moodyou/
│       │   │   ├── data/          # Room DB, DAO, Entity, Preferences, Repository, Backup/Crypto/SAF, CSV/PDF Export, Media, Daylio Importer
│       │   │   ├── domain/        # 統計・相関・目標・実績・マイルストーン・思い出・Markdown整形・PINハッシュ化ロジック
│       │   │   ├── reminder/      # AlarmManager / BroadcastReceiver ベースの通知スケジューラ
│       │   │   ├── ui/            # M3 Expressive テーマ, Motion, Navigation, 各画面・コンポーネント, ViewModel
│       │   │   ├── widget/        # Jetpack Glance ホーム画面ウィジェット 4 種
│       │   │   └── worker/        # WorkManager（SAF 自動バックアップ・日次インサイト通知）
│       │   └── res/               # レイアウト・XML設定・ウィジェット定義・アイコンリソース
│       ├── test/                  # ローカルユニットテスト（15 スイート）
│       └── androidTest/           # インストルメンテーションテスト（2 スイート）
├── gradle/
│   └── libs.versions.toml         # Version Catalog
├── build.gradle.kts
├── settings.gradle.kts
└── .gitignore
```

---

## ビルド・テスト・インストール

### 前提条件
- **JDK 17**
- **Android SDK**（`compileSdk = 37` に対応する SDK プラットフォームおよび Build-Tools）

### Debug APK のビルド

**Windows (PowerShell / コマンドプロンプト):**
```powershell
.\gradlew.bat assembleDebug
```

**macOS / Linux:**
```bash
./gradlew assembleDebug
```

生成される APK: `app/build/outputs/apk/debug/app-debug.apk`

### テストの実行

**ユニットテスト（`app/src/test` 内 15 スイート）:**
```powershell
# Windows
.\gradlew.bat testDebugUnitTest

# macOS / Linux
./gradlew testDebugUnitTest
```

**インストルメンテーションテスト（要エミュレータまたは実機接続、`app/src/androidTest` 内 2 スイート）:**
```powershell
# Windows
.\gradlew.bat connectedDebugAndroidTest

# macOS / Linux
./gradlew connectedDebugAndroidTest
```

### 端末・エミュレータへのインストール

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

複数端末が接続されている場合は `adb devices` でシリアルを確認し、`-s <serial>` を付けて実行してください。

---

## ライセンス

このプロジェクトは [GNU General Public License v3.0](LICENSE) のもとで公開されています。
