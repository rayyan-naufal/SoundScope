# SoundScope Brand Identity — Obsidian Reference

Panduan resmi identitas visual dan aset logo **SoundScope** (v3 *Obsidian Reference*). Seluruh aset SVG dibuat sebagai **pure vector path** menggunakan font asli **Bricolage Grotesque 700** sehingga dapat dibuka dan dirender secara identik di browser, Windows, Android, GitHub, Figma, Illustrator, maupun Canva tanpa ketergantungan font eksternal.

![SoundScope Brand Kit Preview](./brand-preview.png)

## Konsep Desain

Logo SoundScope memadukan tiga elemen utama:
1. **Monogram `SS`** — Huruf `S` ganda dari **Bricolage Grotesque (Bold 700)** dengan proporsi optik sedikit dipadatkan agar harmonis di dalam dial.
2. **Precision Scope Dial** — Cincin lingkaran terbelah (*split ring*) dengan dua *reticle tick* di arah jam 12 dan 6 serta alur piringan hitam (*vinyl groove*) halus di bagian dalam.
3. **Symmetrical Waveform Bars** — Tiga batang equalizer simetris di sisi kiri dan kanan ekuator yang tetap tajam bahkan pada ukuran favicon `16×16`.

> **Catatan Penggunaan:** Untuk ikon aplikasi, favicon, launcher Android, dan emblem sidebar, **gunakan varian ikon saja (tanpa teks)**. Teks `"SoundScope"` di dalam UI aplikasi ditampilkan sebagai teks HTML biasa menggunakan font `Bricolage Grotesque`. Varian *lockup* (ikon + teks) disediakan khusus untuk dokumentasi, README, presentasi, dan materi promosi.

## Palet Warna

Diambil langsung dari design tokens aplikasi (`static/css/tokens.css`):

| Peran | Obsidian Dark (Default) | Pure Black (OLED) | Light (White / Cream) |
| :--- | :--- | :--- | :--- |
| **Background** | `#0A0908` (`--bg-app`) | `#000000` | `#FFFFFF` / `#F6F4EF` (`--bg-canvas`) |
| **Accent Highlight** | `#F6C36A` | `#F6C36A` | `#D1871C` |
| **Accent Core** | `#E5A03C` (`--accent`) | `#E5A03C` | `#B87314` (`--accent`) |
| **Accent Depth** | `#C27815` | `#C27815` | `#8F570B` |
| **Primary Ink** | `#F3EFEA` (`--ink-primary`) | `#F3EFEA` | `#171513` (`--ink-primary`) |
| **Secondary Ink** | `#ABA49A` (`--ink-secondary`) | `#ABA49A` | `#5A544C` (`--ink-secondary`) |

## Tipografi

- **Display / Wordmark:** `Bricolage Grotesque` (Weight `700`, tracking `-0.025em`)
- **UI Body:** `Inter` (Weight `400`, `500`, `600`)
- **Telemetry / Mono:** `JetBrains Mono` (Weight `400`, `500`, `600`)

## Daftar Aset

Semua file tersedia dalam format **SVG** (vektor) dan **PNG** (resolusi tinggi, RGBA).

### Ikon Aplikasi (Icon Only)

| File | Background | Keterangan |
| :--- | :--- | :--- |
| `soundscope-icon-dark.{svg,png}` | `#0A0908` | **Default** — Obsidian Dark (dipakai di Desktop, Web, PWA, & Android) |
| `soundscope-icon-black.{svg,png}` | `#000000` | Pure Black (OLED) |
| `soundscope-icon-light.{svg,png}` | `#FFFFFF` | Light (White) |
| `soundscope-icon-cream.{svg,png}` | `#F6F4EF` | Light (Warm Cream Canvas) |
| `soundscope-icon-transparent-dark.{svg,png}` | Transparan | Amber Gold `#E5A03C` untuk permukaan gelap |
| `soundscope-icon-transparent-light.{svg,png}` | Transparan | Amber Gold `#B87314` untuk permukaan terang |
| `soundscope-icon-mono-white.{svg,png}` | Transparan | Monokrom terang `#F3EFEA` |
| `soundscope-icon-mono-black.{svg,png}` | Transparan | Monokrom gelap `#171513` |

### Lockup Lengkap (Ikon + Wordmark `SoundScope`)

| File | Ukuran PNG | Background |
| :--- | :--- | :--- |
| `soundscope-logo-horizontal-dark.{svg,png}` | `1280×360` | `#0A0908` (**Default**) |
| `soundscope-logo-horizontal-black.{svg,png}` | `1280×360` | `#000000` (OLED) |
| `soundscope-logo-horizontal-light.{svg,png}` | `1280×360` | `#FFFFFF` |
| `soundscope-logo-stacked-dark.{svg,png}` | `1024×1024` | `#0A0908` |
| `soundscope-logo-stacked-black.{svg,png}` | `1024×1024` | `#000000` (OLED) |
| `soundscope-logo-stacked-light.{svg,png}` | `1024×1024` | `#FFFFFF` |

## Lokasi Ikon di Dalam Aplikasi

- **Desktop / Shortcut Windows:** `icon.ico` (multi-size `16`–`256`, di-embed langsung ke `src/desktop.rs`), `icon.png` (`512×512`)
- **Web / PWA:** `static/favicon.svg`, `static/favicon.ico`, `static/icon-{16,32,48,96,192,512}x*.png`
- **Inline UI SVG:** `BRAND_SVG` di `static/js/ui/sidebar.js` (otomatis mengikuti `var(--accent)` untuk tema Obsidian, OLED, & Light) dan `ICONS.brandLogo` di `static/js/utils.js` (`currentColor`)
- **Android Companion App:** `android/app/src/main/res/drawable/ic_logo_large.png` (`512×512`), `mipmap-*/ic_launcher.png`, dan `mipmap-*/ic_launcher_round.png` (lingkaran penuh)

## Regenerasi Aset

Seluruh file di atas dan semua ikon aplikasi dihasilkan secara otomatis dari satu sumber kebenaran:

```powershell
python scripts/generate_icons.py
```

Dependensi: Python 3.10+, `fontTools`, `Pillow`, dan Chrome/Edge (headless SVG → RGBA PNG).
