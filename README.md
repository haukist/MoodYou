# Mood You

English | [日本語](README.ja.md)

**Mood You** (`io.github.haukist.moodyou`) is a **completely offline, open-source** mood tracker and micro-diary app for Android, inspired by Daylio.  
It requests zero `INTERNET` permission and stores all entries, photos, voice memos, and settings locally on your device. Its UI is built with **Material 3 Expressive**.

- **Supported OS**: Android 10+ (`minSdk = 29` / `targetSdk = 36` / `compileSdk = 37`)
- **Package Name**: `io.github.haukist.moodyou`

---

## Features

### 1. Entries & Journaling (Entries Tab)
- **5-Tier Mood Management**: Based on 5 mood groups, with support for adding, editing, customizing icons, reordering, and archiving custom moods
- **Activities & Group Management**: Quickly log activity tags grouped by category with a single tap
- **Scales Tracking**: Track metrics such as sleep, focus, or stress using 5-level text scales or 1–10 numeric sliders
- **Rich Note Editing**: Record note titles and bodies, render Markdown-style formatting (bold, italic, headings, bullet lists, blockquotes, etc.), and insert 9 built-in or custom writing templates
- **Media Attachments & Favorites**: Attach multiple photos (browseable via the Photo Gallery), record and play back voice memos, and star favorite entries
- **After-Midnight Support**: Optionally log entries after midnight as part of "yesterday"
- **Search & Memories**: Search and filter by keyword, mood, or activity, and revisit past entries via On This Day memories

### 2. Stats, Insights & Reports (Stats Tab)
- **Streaks**: View current streak, longest streak, and logging status over the past 7 days
- **Monthly Chart & Semi-Circle Gauge**: Visualize mood trends with a line chart and mood distribution with a semi-circle gauge
- **Advanced Insights**:
  - **Mood Stability** calculation
  - **Average Mood by Day of Week** breakdown
  - **Activity Influence on Mood** and **Often Together** co-occurrence analysis
  - **Scales** trend overview
- **Weekly, Monthly & Yearly Reports**: Period summary screens highlighting your mood and activity patterns
- **Achievements**: 21 tiered achievements with 3-star progression

### 3. Goals & Habits (Goals Tab)
- Set activity-linked habits and goals
- Track completion status and progress over time

### 4. Calendar & Milestones (Calendar Tab)
- **Monthly Mood Calendar**: View color-coded mood dots by date and inspect or add entries for any day
- **Year in Pixels**: Bird's-eye pixel grid view of your moods across an entire year
- **Milestones (Important Days)**: Countdown and days-elapsed tracking, yearly repeats, and advance reminders (on the day, 1 day before, 1 week before, 1 month before)

### 5. Appearance, Reminders & Privacy (More Tab)
- **Themes & Color Customization**:
  - Light / Dark / System theme modes, AMOLED pure black mode, and Dynamic Color (Android 12+)
  - 4 preset mood palettes (Fresh Mint / Warm Sunset / Ocean Calm / Pastel Berry) plus a custom 5-color palette editor
  - Configurable start of week (Sunday / Monday)
- **Reminder Notifications**: Configure multiple daily reminders with automatic rescheduling after device reboot
- **App Lock**: 4-digit PIN lock and biometric authentication (fingerprint, face unlock, etc.)

### 6. Backup, Migration, Export & Widgets
- **Manual Backup & Restore**: Supports ZIP backups and **PBKDF2-HMAC-SHA256 + AES-256-GCM** encrypted backups (`.moodyou.enc`)
- **SAF Auto Backup**: Automatically back up daily or weekly to any folder chosen via Android Storage Access Framework (SAF), retaining up to 5 latest generations. Supports Android Keystore passphrase protection and works seamlessly with Syncthing or Nextcloud sync folders for cross-device sync without proprietary cloud servers
- **Daylio Migration**: Merge-import Daylio **CSV** and **`.daylio` backup files** while automatically skipping duplicate entries
- **CSV / PDF Export**: Export entries as CSV or generate printable PDF reports with configurable summary, mood counts, photos, and voice memo details
- **Home Screen Widgets (Jetpack Glance)**:
  1. Quick Mood Input
  2. Mood Mini Chart
  3. Today's Goals
  4. Milestone Countdown

---

## Privacy & Permissions

Mood You **never uses `android.permission.INTERNET`**. It performs no network communication and contains no external analytics or advertising SDKs.

Permissions declared in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml):

| Permission | Purpose |
| :--- | :--- |
| `POST_NOTIFICATIONS` | Display entry reminders, milestone alerts, and daily insight notifications |
| `RECEIVE_BOOT_COMPLETED` | Reschedule reminders after device reboot |
| `SCHEDULE_EXACT_ALARM` | Trigger scheduled reminder notifications at exact times |
| `USE_BIOMETRIC` | Unlock the app using biometric authentication |
| `VIBRATE` | Vibrate on reminder notifications |
| `RECORD_AUDIO` | Record voice memos attached to journal entries |

---

## Tech Stack

| Category | Technologies & Libraries |
| :--- | :--- |
| Language / Build | Kotlin `2.3.20` / Android Gradle Plugin `9.1.1` / KSP `2.3.14` / JDK `17` |
| UI Framework | Jetpack Compose (`BOM 2026.03.01`) / Material 3 (`1.5.0`, `MaterialExpressiveTheme`, `MotionScheme.expressive()`) / `androidx.graphics:graphics-shapes` (`1.1.0`) |
| Database / Settings | Room (`2.8.5`, Schema `v3`) / DataStore Preferences (`1.3.0`) / `kotlinx.serialization` (`1.13.0`) |
| Background / Integration | WorkManager (`2.12.0`) / Jetpack Glance (`1.2.0`) / AndroidX Biometric (`1.1.0`) / DocumentFile (`1.1.0`) |
| Testing | JUnit 4 (`4.13.2`) / `kotlinx-coroutines-test` (`1.10.2`) / Compose UI Test / Room Testing / WorkManager Testing / Espresso |

---

## Project Structure

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── kotlin/io/github/haukist/moodyou/
│       │   │   ├── data/          # Room DB, DAOs, Entities, Preferences, Repository, Backup/Crypto/SAF, CSV/PDF Export, Media, Daylio Importer
│       │   │   ├── domain/        # Stats, correlations, goals, achievements, milestones, memories, Markdown formatting, PIN hashing logic
│       │   │   ├── reminder/      # AlarmManager / BroadcastReceiver notification scheduler
│       │   │   ├── ui/            # M3 Expressive theme, Motion, Navigation, screens, components, ViewModel
│       │   │   ├── widget/        # 4 Jetpack Glance home screen widgets
│       │   │   └── worker/        # WorkManager (SAF auto backup & daily insight notifications)
│       │   └── res/               # Layouts, XML configs, widget metadata, drawable/icon resources
│       ├── test/                  # Local unit tests (15 suites)
│       └── androidTest/           # Instrumented tests (2 suites)
├── gradle/
│   └── libs.versions.toml         # Version Catalog
├── build.gradle.kts
├── settings.gradle.kts
└── .gitignore
```

---

## Build, Test & Install

### Prerequisites
- **JDK 17**
- **Android SDK** (SDK Platform and Build-Tools matching `compileSdk = 37`)

### Build Debug APK

**Windows (PowerShell / Command Prompt):**
```powershell
.\gradlew.bat assembleDebug
```

**macOS / Linux:**
```bash
./gradlew assembleDebug
```

Generated APK: `app/build/outputs/apk/debug/app-debug.apk`

### Run Tests

**Unit Tests (15 suites under `app/src/test`):**
```powershell
# Windows
.\gradlew.bat testDebugUnitTest

# macOS / Linux
./gradlew testDebugUnitTest
```

**Instrumented Tests (requires an emulator or connected device; 2 suites under `app/src/androidTest`):**
```powershell
# Windows
.\gradlew.bat connectedDebugAndroidTest

# macOS / Linux
./gradlew connectedDebugAndroidTest
```

### Install on a Device or Emulator

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

If multiple devices are connected, check the serial with `adb devices` and pass `-s <serial>`.

---

## License

This project is licensed under the [GNU General Public License v3.0](LICENSE).
