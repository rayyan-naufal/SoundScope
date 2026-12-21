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
