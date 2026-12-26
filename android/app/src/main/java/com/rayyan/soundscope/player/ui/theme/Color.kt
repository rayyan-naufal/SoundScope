package com.rayyan.soundscope.player.ui.theme

import androidx.compose.ui.graphics.Color

// ============================================================
// SoundScope v3 "Obsidian Reference" — Design System Tokens
// Exact match with desktop static/css/tokens.css
// Hi-Fi Reference Hardware × Nocturnal Editorial Vinyl Sleeves
// ============================================================

// ------------------------------------------------------------
// 1. Obsidian Reference Palette (Default Dark)
// ------------------------------------------------------------
val ObsidianBgApp = Color(0xFF0A0908)             // --bg-app: #0A0908
val ObsidianBgRail = Color(0xFF0E0D0C)            // --bg-rail: #0E0D0C
val ObsidianBgCanvas = Color(0xFF121110)          // --bg-canvas: #121110
val ObsidianBgSurface = Color(0xFF181614)         // --bg-surface: #181614
val ObsidianBgElevated = Color(0xFF201E1B)        // --bg-elevated: #201E1B
val ObsidianBgActive = Color(0xFF292622)          // --bg-active: #292622
val ObsidianBgGlass = Color(0xC7141210)           // --bg-glass: rgba(20, 18, 16, 0.78)
val ObsidianBgScrim = Color(0xB8080706)           // --bg-scrim: rgba(8, 7, 6, 0.72)

// Warm Translucent Hairline Borders
val ObsidianBorderSubtle = Color(0x0FFFF8EC)      // --border-subtle: rgba(255, 248, 236, 0.06)
val ObsidianBorderDefault = Color(0x1CFFF8EC)     // --border-default: rgba(255, 248, 236, 0.11)
val ObsidianBorderStrong = Color(0x2EFFF8EC)      // --border-strong: rgba(255, 248, 236, 0.18)

// Ink Hierarchy (Warm Ivory -> Muted Taupe, AA+ contrast)
val ObsidianInkPrimary = Color(0xFFF3EFEA)        // --ink-primary: #F3EFEA
val ObsidianInkSecondary = Color(0xFFABA49A)      // --ink-secondary: #ABA49A
val ObsidianInkTertiary = Color(0xFF827B71)       // --ink-tertiary: #827B71
val ObsidianInkMuted = Color(0xFF5C564F)          // --ink-muted: #5C564F
val ObsidianInkOnAccent = Color(0xFF16110A)       // --ink-on-accent: #16110A

// Signature Amber Gold Accent
val ObsidianAccent = Color(0xFFE5A03C)            // --accent: #E5A03C
val ObsidianAccentHover = Color(0xFFF2B555)       // --accent-hover: #F2B555
val ObsidianAccentDark = Color(0xFFC48224)        // Darker amber container shade
val ObsidianAccentDim = Color(0x24E5A03C)         // --accent-dim: rgba(229, 160, 60, 0.14)
val ObsidianAccentRing = Color(0x6BE5A03C)        // --accent-ring: rgba(229, 160, 60, 0.42)

// ------------------------------------------------------------
// 2. Semantic & Status Accents
// ------------------------------------------------------------
val ColorOk = Color(0xFF3FB978)                   // --ok: #3FB978
val ColorOkDim = Color(0x243FB978)                // --ok-dim: rgba(63, 185, 120, 0.14)
val ColorWarn = Color(0xFFE0A83B)                 // --warn: #E0A83B
val ColorWarnDim = Color(0x24E0A83B)              // --warn-dim: rgba(224, 168, 59, 0.14)
val ColorRose = Color(0xFFE85D75)                 // --rose: #E85D75
val ColorRoseDim = Color(0x26E85D75)              // --rose-dim: rgba(232, 93, 117, 0.15)
val ColorAi = Color(0xFF8192F8)                   // --ai: #8192F8
val ColorAiDim = Color(0x268192F8)                // --ai-dim: rgba(129, 146, 248, 0.15)

// ------------------------------------------------------------
// 3. OLED True-Black Palette ([data-theme="oled"])
// ------------------------------------------------------------
val OledBgApp = Color(0xFF000000)                 // --bg-app: #000000
val OledBackground = Color(0xFF000000)            // --bg-canvas: #000000
val OledSurface = Color(0xFF0C0C0C)               // --bg-surface: #0C0C0C
val OledSurfaceElevated = Color(0xFF141414)       // --bg-elevated: #141414
val OledSurfaceHighlight = Color(0xFF1D1C1A)      // --bg-active: #1D1C1A
val OledBgActive = OledSurfaceHighlight
val OledBgGlass = Color(0xD6060606)               // --bg-glass: rgba(6, 6, 6, 0.84)
val OledBgScrim = Color(0xC7000000)               // rgba(0, 0, 0, 0.78)
val OledBorderSubtle = Color(0x14FFF8EC)          // Warm subtle 8% hairline
val OledBorderDefault = Color(0x21FFF8EC)         // Warm default 13% hairline
val OledBorderStrong = Color(0x33FFF8EC)          // Warm strong 20% hairline
val OledBorder = OledBorderDefault

// ------------------------------------------------------------
// 4. Warm Paper Light Palette ([data-theme="light"])
// ------------------------------------------------------------
val LightBgApp = Color(0xFFEFECE6)                // --bg-app: #EFECE6
val LightBgRail = Color(0xFFE8E4DC)               // --bg-rail: #E8E4DC
val LightBackground = Color(0xFFF6F4EF)           // --bg-canvas: #F6F4EF
val LightSurface = Color(0xFFFFFFFF)              // --bg-surface: #FFFFFF
val LightSurfaceElevated = Color(0xFFEFECE6)      // Subtle warm-paper elevation for chips/tiles
val LightSurfaceHighlight = Color(0xFFEAE5DC)     // --bg-active: #EAE5DC
val LightBgActive = LightSurfaceHighlight
val LightBgGlass = Color(0xD6F6F4EF)              // --bg-glass: rgba(246, 244, 239, 0.84)
val LightBgScrim = Color(0x6B181614)              // --bg-scrim: rgba(24, 22, 20, 0.42)
val LightBorderSubtle = Color(0x12181614)         // --border-subtle: rgba(24, 22, 20, 0.07)
val LightBorderDefault = Color(0x21181614)        // --border-default: rgba(24, 22, 20, 0.13)
val LightBorderStrong = Color(0x38181614)         // --border-strong: rgba(24, 22, 20, 0.22)
val LightBorder = LightBorderDefault
val LightPrimary = Color(0xFFB87314)              // --accent: #B87314
val LightPrimaryHover = Color(0xFF9E610E)         // --accent-hover: #9E610E
val LightPrimaryDim = Color(0x1FB87314)           // --accent-dim: rgba(184, 115, 20, 0.12)
val LightOnPrimary = Color(0xFFFFFFFF)            // --ink-on-accent: #FFFFFF
val LightTextPrimary = Color(0xFF171513)          // --ink-primary: #171513
val LightTextSecondary = Color(0xFF5A544C)        // --ink-secondary: #5A544C
val LightTextTertiary = Color(0xFF736C63)         // --ink-tertiary: #736C63
val LightTextMuted = Color(0xFF9E968C)            // --ink-muted: #9E968C

// ------------------------------------------------------------
// 5. Preserved Top-Level Aliases (Mapped to Obsidian v3 Tokens)
// ------------------------------------------------------------
val SoundScopeBgApp = ObsidianBgApp
val SoundScopeBackground = ObsidianBgCanvas
val SoundScopeSurface = ObsidianBgSurface
val SoundScopeSurfaceElevated = ObsidianBgElevated
val SoundScopeSurfaceHighlight = ObsidianBgActive
val SoundScopeBgGlass = ObsidianBgGlass
val SoundScopeBgScrim = ObsidianBgScrim

val SoundScopeBorder = ObsidianBorderDefault
val SoundScopeBorderSubtle = ObsidianBorderSubtle
val SoundScopeBorderDefault = ObsidianBorderDefault
val SoundScopeBorderStrong = ObsidianBorderStrong

val SoundScopePrimary = ObsidianAccent
val SoundScopePrimaryLight = ObsidianAccentHover
val SoundScopePrimaryDark = ObsidianAccentDark
val SoundScopePrimaryDim = ObsidianAccentDim

val TextPrimary = ObsidianInkPrimary
val TextSecondary = ObsidianInkSecondary
val TextTertiary = ObsidianInkTertiary
val TextMuted = ObsidianInkMuted

val ColorSuccess = ColorOk
val ColorWarning = ColorWarn
val ColorDanger = ColorRose
val ColorLiked = ColorRose

// Badge Defaults
val BadgeBackground = ObsidianBorderSubtle
val BadgeBorder = ObsidianBorderDefault
val BadgeText = ObsidianInkSecondary

// Tempo Specific Colors (matches SoundScope tempo badge palette)
val TempoSlowColor = Color(0xFF38BDF8)            // --sp-tempo-slow: #38bdf8 (sky blue)
val TempoSlowDim = Color(0x1A38BDF8)              // rgba(56, 189, 248, 0.1)
val TempoSlowBorder = Color(0x4038BDF8)           // rgba(56, 189, 248, 0.25)

val TempoMidColor = Color(0xFF34D399)             // --sp-tempo-mid: #34d399 (emerald green)
val TempoMidDim = Color(0x1A34D399)               // rgba(52, 211, 153, 0.1)
val TempoMidBorder = Color(0x4034D399)            // rgba(52, 211, 153, 0.25)

val TempoFastColor = Color(0xFFF59E0B)            // --sp-tempo-fast: #f59e0b (amber)
val TempoFastDim = Color(0x1EF59E0B)              // rgba(245, 158, 11, 0.12)
val TempoFastBorder = Color(0x4DF59E0B)           // rgba(245, 158, 11, 0.3)

val TempoVeryFastColor = Color(0xFFF87171)        // --sp-tempo-vfast: #f87171 (coral red)
val TempoVeryFastDim = Color(0x1EF87171)          // rgba(239, 68, 68, 0.12)
val TempoVeryFastBorder = Color(0x4DF87171)       // rgba(239, 68, 68, 0.3)
