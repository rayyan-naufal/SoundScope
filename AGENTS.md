# SoundScope Workspace Rules

## Git Workflow (Per-Task, Confirm Before Push)

1. **Jangan commit/push per baris atau per file kecil.** Kelompokkan perubahan berdasarkan **satu task yang selesai** (satu task = satu commit yang rapi).
2. Setelah sebuah task selesai dan verifikasi yang relevan sudah lolos (mis. `node --check` untuk JS, `./gradlew.bat compileDebugKotlin` untuk Android):
   - Jalankan `git status` dan ringkas perubahan (`git diff --stat`) untuk file-file yang disentuh pada task tersebut.
   - Pastikan tidak ada file sensitif atau data lokal (seperti `.env`, `data/music_catalog.db`, backup database, atau cache) yang ikut tersentuh/ter-stage.
   - **Tanyakan konfirmasi singkat ke user sebelum melakukan `git commit` dan `git push`** (usulkan pesan commit dengan format Conventional Commits, mis. `fix: deterministic shuffle queue order`).
3. Hanya setelah user menyetujui:
   - Stage **hanya** file yang relevan untuk task tersebut (hindari `git add -A` atau `git add .`).
   - Lakukan `git commit` dan `git push`.
   - Jangan pernah melakukan `git push --force` kecuali diminta secara eksplisit.

## Build, Cache & Launch Rules

1. **Perubahan UI (`static/css/*`, `static/js/*`, `static/index.html`):**
   - **Tidak perlu rebuild Rust.** Folder `static/` disajikan langsung dari disk melalui `ServeDir` dengan header `Cache-Control: no-cache` (di `src/api.rs`).
   - Cukup refresh atau buka ulang aplikasi.
   - Jika suatu saat tampilan tetap stale akibat cache lama, hapus **hanya** `Default\Cache` dan `Default\Code Cache` di `%LOCALAPPDATA%\SoundScope\webview\EBWebView\` (jangan hapus `Local Storage` atau data user lain).
2. **Perubahan Backend / Desktop Shell (`src/*.rs`, `Cargo.toml`, `icon.ico`):**
   - **Wajib** rebuild binary release: hentikan proses `soundscope.exe` yang sedang berjalan, lalu jalankan `cargo build --release`.
   - Shortcut Windows (`SoundScope.lnk` → `SoundScope.vbs`) selalu menjalankan `target\release\soundscope.exe`.
3. **Pelaporan ke User:**
   - Di akhir setiap task, sebutkan secara singkat apakah user **cukup refresh / buka ulang aplikasi** atau **binary sudah di-rebuild ulang**.

## Android APK Versioning & Google Drive Upload

1. **Penamaan & Versi APK:**
   - Setiap kali diminta membuat APK, gunakan format nama file `SoundScope-v<versionName>.apk` (contoh: `SoundScope-v1.0.0.apk`).
   - Pastikan `versionCode` dan `versionName` di `android/app/build.gradle.kts` dinaikkan untuk setiap build versi baru (format SemVer: `major.minor.patch`) agar mudah dibedakan.
2. **Upload ke Google Drive:**
   - Jika user meminta APK dimasukkan/diupload ke Google Drive, **selalu** upload ke folder **Soundscope** yang sudah ada di Google Drive (jangan di root atau folder lain).
