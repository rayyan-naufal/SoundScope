<p align="center">
  <picture>
    <source media="(prefers-color-scheme: light)" srcset="docs/branding/soundscope-logo-horizontal-light.svg">
    <img src="docs/branding/soundscope-logo-horizontal-dark.svg" alt="SoundScope" width="420">
  </picture>
</p>

# SoundScope

SoundScope is a local desktop and Android music player and AI metadata studio for organizing messy music libraries. The desktop backend is built in Rust (`axum` + `rusqlite` + `lofty`) serving a modular Web v3 interface (`static/js`, `static/css`), paired with a native Android app (`android/`, Kotlin + Jetpack Compose + Room).

Brand assets and guidelines live in [`docs/branding/`](docs/branding/README.md).

## Features

- Scans MP3, FLAC, M4A, MP4, AAC, OGG, OPUS, WAV, and WEBM files recursively into a local SQLite database (`data/music_catalog.db`).
- 3-tier genre taxonomy (`parent_genre` -> `genre` -> `sub_genre`) with BPM-validated tempo normalization and multi-style mood inference.
- Batch AI tagging via the Gemini API with automatic model cascade fallback (`gemini-3.5-flash-lite`, `gemini-2.5-flash`, etc.).
- Radio engine with Genre Affinity Matrix, `Cohesive` / `Balanced` / `Cross-Genre` modes, family-aware continuous Era Decay (`Auto` / `Strict` / `All`), confidence-aware weighting, and artist-diversity spacing.
- Smart Mixes using scored thresholds, track caps (30-50 tracks), and era-aware splitting for era-sensitive genres while keeping era-tolerant genres blended.
- Multi-provider online time-synced lyrics (`LRCLIB`, `NetEase`, `KuGou`, and `Lyrics.ovh` plain fallback) with duration-delta candidate ranking, candidate picker, and `±ms` offset nudging.
- Native Android companion app (`android/`) with parity for taxonomy, Radio/Smart Mixes, metadata JSON sync (preserved across rescans), and online synced lyrics.
- Dual tag writing via `lofty`: updates standard tags and `TBPM` (when tempo contains digits), while optionally writing custom comment frames (`COMM` with descriptions) for tools like Foobar2000 or MusicBee.

## Build & Setup (Desktop)

Requires Rust (`cargo` / `rustc`, 2021 edition) and an optional Gemini API key from Google AI Studio.

```bash
git clone https://github.com/rayyan-naufal/SoundScope.git
cd SoundScope
cargo build --release
```

Set up your `.env` file (or configure directly in the app UI Settings):

```bash
cp .env.example .env
```

Add your Gemini API key:

```env
GEMINI_API_KEY=your_gemini_api_key_here
```

## Usage

### Run Desktop Window (No Console)
On Windows, launch SoundScope silently (starts `target\release\soundscope.exe` and opens a native Edge/Chrome `--app` window):
- Double-click **`SoundScope.lnk`** (root folder or Desktop shortcut; regenerate with `cscript //nologo scripts\setup_shortcut.vbs`)
- Or double-click **`SoundScope.vbs`** / **`run.bat`**

### Run with Console / Custom Flags
```powershell
# Debug launcher with visible console output
.\run_debug.bat

# Build-if-missing launcher
.\run_rust.bat

# Direct binary flags (bare soundscope.exe already opens the app window)
.\target\release\soundscope.exe --server --port 8765
.\target\release\soundscope.exe --server --app
```

Open `http://127.0.0.1:8765`, pick your music folder, and scan your library.

## Android App

Build and run unit tests from `android/` (requires JDK 21 and Android SDK 35):

```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

The debug APK is written to `android\app\build\outputs\apk\debug\app-debug.apk`.

## Running Tests (Desktop)

```powershell
cargo test
```

## How Tagging Works

SoundScope uses a 3-tier genre structure so you don't end up with hundreds of random genre tags:

```text
Electronic
└── Techno
    └── Acid Techno
```

By default, SoundScope writes standard title, artist, album, genre, and release year frames (plus `TBPM` when tempo includes a BPM value) using `lofty` while leaving embedded cover art intact. When custom frames are enabled in settings, it also writes custom comment frames (`COMM` with descriptions) for `PARENT_GENRE`, `GENRE`, `SUBGENRE`, `DECADE`, `TEMPO`, `PACE`, and `AI_NOTES`.

## Privacy

Your music files stay on your machine. Your Gemini API key stays in your local `.env` or `data/settings.json` (both gitignored) and is never sent anywhere except Google's Gemini API endpoints. When you search for online lyrics, only the track query metadata (title, artist, album, duration) is sent over HTTPS to the selected lyrics provider (`LRCLIB`, `NetEase`, `KuGou`, or `Lyrics.ovh`).

## License

MIT
