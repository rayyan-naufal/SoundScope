"""
SoundScope Brand Asset & Icon Generator (v3 — Obsidian Reference)

Generates:
1. All Desktop / Web / PWA icons (default Obsidian dark #0A0908 background)
2. All Android launcher icons (square/squircle & circular round variants)
3. Full brand kit under docs/branding/ (dark, OLED black, light white, cream,
   transparent, monochrome icons + stacked & horizontal lockups with pure
   vector Bricolage Grotesque 700 wordmark paths).

Requirements:
  - Python 3.10+
  - fontTools, Pillow
  - Google Chrome (or Microsoft Edge) for headless SVG -> RGBA PNG rasterization
  - Bricolage Grotesque TTF font files (auto-fetched from Google Fonts if not cached)
"""

import math
import os
import re
import subprocess
import tempfile
import urllib.request
from pathlib import Path
from PIL import Image
from fontTools.ttLib import TTFont
from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

ROOT = Path(__file__).resolve().parent.parent
STATIC_DIR = ROOT / "static"
DOCS_BRAND_DIR = ROOT / "docs" / "branding"
ANDROID_RES_DIR = ROOT / "android" / "app" / "src" / "main" / "res"
FONT_CACHE_DIR = Path(tempfile.gettempdir()) / "soundscope_brand_fonts"

# ---------------------------------------------------------------------------
# Design System Palette (exact match to static/css/tokens.css)
# ---------------------------------------------------------------------------
OBSIDIAN_BG = "#0A0908"   # --bg-app (default)
OLED_BG = "#000000"       # [data-theme="oled"] --bg-app
LIGHT_WHITE_BG = "#FFFFFF"
LIGHT_CREAM_BG = "#F6F4EF" # [data-theme="light"] --bg-canvas

THEMES = {
    "dark": {
        "bg": OBSIDIAN_BG,
        "border": "rgba(255,248,236,0.09)",
        "accent_hi": "#F6C36A",
        "accent": "#E5A03C",      # --accent
        "accent_lo": "#C27815",
        "text": "#F3EFEA",        # --ink-primary
        "text_sub": "#ABA49A",    # --ink-secondary
        "glow": True,
        "groove_opacity": 0.20,
        "tick_opacity": 0.72,
    },
    "black": {
        "bg": OLED_BG,
        "border": "rgba(255,255,255,0.12)",
        "accent_hi": "#F6C36A",
        "accent": "#E5A03C",
        "accent_lo": "#C27815",
        "text": "#F3EFEA",
        "text_sub": "#ABA49A",
        "glow": True,
        "groove_opacity": 0.20,
        "tick_opacity": 0.72,
    },
    "light": {
        "bg": LIGHT_WHITE_BG,
        "border": "rgba(24,22,20,0.11)",
        "accent_hi": "#D1871C",
        "accent": "#B87314",      # [data-theme="light"] --accent
        "accent_lo": "#8F570B",
        "text": "#171513",        # [data-theme="light"] --ink-primary
        "text_sub": "#5A544C",    # [data-theme="light"] --ink-secondary
        "glow": False,
        "groove_opacity": 0.20,
        "tick_opacity": 0.65,
    },
    "cream": {
        "bg": LIGHT_CREAM_BG,
        "border": "rgba(24,22,20,0.10)",
        "accent_hi": "#D1871C",
        "accent": "#B87314",
        "accent_lo": "#8F570B",
        "text": "#171513",
        "text_sub": "#5A544C",
        "glow": False,
        "groove_opacity": 0.20,
        "tick_opacity": 0.65,
    },
    "transparent-dark": {
        "bg": None,
        "border": None,
        "accent_hi": "#F6C36A",
        "accent": "#E5A03C",
        "accent_lo": "#C27815",
        "text": "#F3EFEA",
        "text_sub": "#ABA49A",
        "glow": False,
        "groove_opacity": 0.22,
        "tick_opacity": 0.75,
    },
    "transparent-light": {
        "bg": None,
        "border": None,
        "accent_hi": "#D1871C",
        "accent": "#B87314",
        "accent_lo": "#8F570B",
        "text": "#171513",
        "text_sub": "#5A544C",
        "glow": False,
        "groove_opacity": 0.22,
        "tick_opacity": 0.70,
    },
    "mono-white": {
        "bg": None,
        "border": None,
        "accent_hi": "#F3EFEA",
        "accent": "#F3EFEA",
        "accent_lo": "#F3EFEA",
        "text": "#F3EFEA",
        "text_sub": "#ABA49A",
        "glow": False,
        "groove_opacity": 0.26,
        "tick_opacity": 0.78,
    },
    "mono-black": {
        "bg": None,
        "border": None,
        "accent_hi": "#171513",
        "accent": "#171513",
        "accent_lo": "#171513",
        "text": "#171513",
        "text_sub": "#5A544C",
        "glow": False,
        "groove_opacity": 0.22,
        "tick_opacity": 0.72,
    },
}


# ---------------------------------------------------------------------------
# Font Loading & Pure SVG Glyph Path Extraction
# ---------------------------------------------------------------------------
def ensure_bricolage_font(weight: int = 700) -> Path:
    FONT_CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cached = FONT_CACHE_DIR / f"BricolageGrotesque-{weight}.ttf"
    if cached.is_file() and cached.stat().st_size > 10_000:
        return cached

    # Check if already present in an existing scratch directory
    css_url = "https://fonts.googleapis.com/css2?family=Bricolage+Grotesque:wght@600;700;800&display=swap"
    req = urllib.request.Request(css_url, headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        css = resp.read().decode("utf-8")

    matches = re.findall(
        r"font-weight:\s*(\d+);.*?url\((https://[^)]+\.ttf)\)",
        css,
        flags=re.DOTALL,
    )
    for w_str, url in matches:
        w = int(w_str)
        target = FONT_CACHE_DIR / f"BricolageGrotesque-{w}.ttf"
        if not target.is_file():
            urllib.request.urlretrieve(url, target)

    if not cached.is_file():
        raise RuntimeError(f"Could not download Bricolage Grotesque weight {weight}")
    return cached


def glyph_bounds(font: TTFont, ch: str):
    cmap = font.getBestCmap()
    gs = font.getGlyphSet()
    gname = cmap[ord(ch)]
    bpen = BoundsPen(gs)
    gs[gname].draw(bpen)
    return bpen.bounds


def glyph_path(font: TTFont, ch: str, tx: float, ty: float, sx: float, sy: float) -> str:
    cmap = font.getBestCmap()
    gs = font.getGlyphSet()
    gname = cmap[ord(ch)]
    spen = SVGPathPen(gs)
    tpen = TransformPen(spen, (sx, 0, 0, sy, tx, ty))
    gs[gname].draw(tpen)
    return spen.getCommands()


def build_ss_monogram_paths(font: TTFont, cx=50.0, cy=50.0, target_h=33.0, gap=2.1, x_scale=0.90):
    """Returns two authentic Bricolage Grotesque 'S' SVG paths centered at (cx, cy)."""
    xmin, ymin, xmax, ymax = glyph_bounds(font, "S")
    gh = ymax - ymin
    gw = xmax - xmin
    sy = target_h / gh
    sx = sy * x_scale
    w_s = gw * sx
    total_w = 2 * w_s + gap
    x0 = cx - total_w / 2.0
    ty = cy + target_h / 2.0 + ymin * sy
    p1 = glyph_path(font, "S", x0 - xmin * sx, ty, sx, -sy)
    p2 = glyph_path(font, "S", x0 + w_s + gap - xmin * sx, ty, sx, -sy)
    return p1, p2


def build_wordmark_paths(font: TTFont, text: str, font_size: float, tracking_em: float = -0.025):
    """Converts text to a list of SVG path d-strings positioned with baseline y=0 and x starting at 0."""
    cmap = font.getBestCmap()
    gs = font.getGlyphSet()
    hmtx = font["hmtx"]
    upm = font["head"].unitsPerEm
    scale = font_size / float(upm)
    tracking = tracking_em * font_size

    paths = []
    pen_x = 0.0
    min_x = float("inf")
    max_x = float("-inf")
    min_y = float("inf")
    max_y = float("-inf")

    for i, ch in enumerate(text):
        gname = cmap[ord(ch)]
        adv, _ = hmtx[gname]
        bpen = BoundsPen(gs)
        gs[gname].draw(bpen)
        if bpen.bounds is not None:
            bx0, by0, bx1, by1 = bpen.bounds
            min_x = min(min_x, pen_x + bx0 * scale)
            max_x = max(max_x, pen_x + bx1 * scale)
            min_y = min(min_y, -by1 * scale)
            max_y = max(max_y, -by0 * scale)
            spen = SVGPathPen(gs)
            tpen = TransformPen(spen, (scale, 0, 0, -scale, pen_x, 0))
            gs[gname].draw(tpen)
            paths.append(spen.getCommands())
        pen_x += adv * scale + (tracking if i < len(text) - 1 else 0.0)

    return paths, (min_x, min_y, max_x, max_y)


# ---------------------------------------------------------------------------
# SVG Builders
# ---------------------------------------------------------------------------
def arc_pair(r: float, half_gap_deg: float, cx=50.0, cy=50.0):
    a = math.radians(half_gap_deg)
    dx = r * math.cos(a)
    dy = r * math.sin(a)
    top = f"M {cx - dx:.2f} {cy - dy:.2f} A {r:.2f} {r:.2f} 0 0 1 {cx + dx:.2f} {cy - dy:.2f}"
    bot = f"M {cx + dx:.2f} {cy + dy:.2f} A {r:.2f} {r:.2f} 0 0 1 {cx - dx:.2f} {cy + dy:.2f}"
    return top, bot


def build_mark_inner_svg(font: TTFont, theme: dict, grad_id: str = "ssAmber", detail: bool = True, scale_group: float = 1.0):
    """Returns defs + inner group SVG for the SoundScope SS Scope Dial mark on a 100x100 canvas."""
    p1, p2 = build_ss_monogram_paths(font, cx=50.0, cy=50.0, target_h=33.0, gap=2.1, x_scale=0.90)
    top_arc, bot_arc = arc_pair(38.8, 20.5)

    is_mono = theme["accent_hi"] == theme["accent"] == theme["accent_lo"]
    paint = theme["accent"] if is_mono else f"url(#{grad_id})"
    bar_side_fill = theme["accent"]

    defs = []
    if not is_mono:
        defs.append(
            f'<linearGradient id="{grad_id}" x1="0%" y1="0%" x2="100%" y2="100%">'
            f'<stop offset="0%" stop-color="{theme["accent_hi"]}"/>'
            f'<stop offset="50%" stop-color="{theme["accent"]}"/>'
            f'<stop offset="100%" stop-color="{theme["accent_lo"]}"/>'
            f'</linearGradient>'
        )
    if detail and theme["glow"]:
        defs.append(
            f'<radialGradient id="{grad_id}Glow" cx="50%" cy="50%" r="48%">'
            f'<stop offset="0%" stop-color="{theme["accent"]}" stop-opacity="0.22"/>'
            f'<stop offset="65%" stop-color="{theme["accent"]}" stop-opacity="0.06"/>'
            f'<stop offset="100%" stop-color="{theme["accent"]}" stop-opacity="0"/>'
            f'</radialGradient>'
        )

    parts = []
    if detail and theme["glow"]:
        parts.append(f'<circle cx="50" cy="50" r="45" fill="url(#{grad_id}Glow)"/>')
    if detail:
        parts.append(
            f'<circle cx="50" cy="50" r="32.0" fill="none" stroke="{theme["accent"]}" '
            f'stroke-width="0.9" opacity="{theme["groove_opacity"]:.2f}"/>'
        )
    # Split Precision Scope Ring
    parts.append(
        f'<path d="{top_arc}" fill="none" stroke="{paint}" stroke-width="4.2" stroke-linecap="round"/>'
    )
    parts.append(
        f'<path d="{bot_arc}" fill="none" stroke="{paint}" stroke-width="4.2" stroke-linecap="round"/>'
    )
    # Cardinal Reticle Ticks (12 & 6 o'clock)
    if detail:
        parts.append(
            f'<line x1="50" y1="11.6" x2="50" y2="16.4" stroke="{theme["accent_hi"]}" '
            f'stroke-width="2.0" stroke-linecap="round" opacity="{theme["tick_opacity"]:.2f}"/>'
        )
        parts.append(
            f'<line x1="50" y1="83.6" x2="50" y2="88.4" stroke="{theme["accent_hi"]}" '
            f'stroke-width="2.0" stroke-linecap="round" opacity="{theme["tick_opacity"]:.2f}"/>'
        )
    # Symmetrical Equalizer Waveform Bars (left & right equator)
    parts.append(f'<rect x="7.8" y="46.4" width="3.1" height="7.2" rx="1.55" fill="{bar_side_fill}" opacity="0.80"/>')
    parts.append(f'<rect x="13.0" y="39.5" width="3.1" height="21.0" rx="1.55" fill="{paint}"/>')
    parts.append(f'<rect x="18.2" y="43.8" width="3.1" height="12.4" rx="1.55" fill="{paint}"/>')
    parts.append(f'<rect x="78.7" y="43.8" width="3.1" height="12.4" rx="1.55" fill="{paint}"/>')
    parts.append(f'<rect x="83.9" y="39.5" width="3.1" height="21.0" rx="1.55" fill="{paint}"/>')
    parts.append(f'<rect x="89.1" y="46.4" width="3.1" height="7.2" rx="1.55" fill="{bar_side_fill}" opacity="0.80"/>')
    # Authentic Bricolage Grotesque SS Monogram
    parts.append(f'<path d="{p1}" fill="{paint}"/>')
    parts.append(f'<path d="{p2}" fill="{paint}"/>')

    inner = "\n    ".join(parts)
    if abs(scale_group - 1.0) > 1e-4:
        inner = f'<g transform="translate(50 50) scale({scale_group:.4f}) translate(-50 -50)">\n    {inner}\n  </g>'
    return "\n    ".join(defs), inner


def build_icon_svg(font: TTFont, theme_name: str, shape: str = "squircle", detail: bool = True, mark_scale: float = 0.88) -> str:
    theme = THEMES[theme_name]
    grad_id = "ssAmber"
    defs, inner = build_mark_inner_svg(font, theme, grad_id=grad_id, detail=detail, scale_group=mark_scale)

    bg_parts = []
    if theme["bg"] is not None:
        if shape == "circle":
            bg_parts.append(f'<circle cx="50" cy="50" r="50" fill="{theme["bg"]}"/>')
            if theme["border"]:
                bg_parts.append(f'<circle cx="50" cy="50" r="49.2" fill="none" stroke="{theme["border"]}" stroke-width="1.6"/>')
        elif shape == "square":
            bg_parts.append(f'<rect width="100" height="100" fill="{theme["bg"]}"/>')
        else:
            bg_parts.append(f'<rect width="100" height="100" rx="22" fill="{theme["bg"]}"/>')
            if theme["border"]:
                bg_parts.append(
                    f'<rect x="0.8" y="0.8" width="98.4" height="98.4" rx="21.2" '
                    f'fill="none" stroke="{theme["border"]}" stroke-width="1.6"/>'
                )

    defs_block = f"  <defs>\n    {defs}\n  </defs>\n" if defs else ""
    bg_block = ("  " + "\n  ".join(bg_parts) + "\n") if bg_parts else ""
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100" width="512" height="512">\n'
        f'{defs_block}'
        f'{bg_block}'
        f'  {inner}\n'
        f'</svg>\n'
    )


def build_stacked_lockup_svg(font: TTFont, theme_name: str) -> str:
    theme = THEMES[theme_name]
    grad_id = "ssAmberStack"
    defs, mark_inner = build_mark_inner_svg(font, theme, grad_id=grad_id, detail=True, scale_group=1.0)
    w_paths, (min_x, min_y, max_x, max_y) = build_wordmark_paths(font, "SoundScope", font_size=112.0, tracking_em=-0.025)
    tw = max_x - min_x
    tx = 512.0 - (min_x + tw / 2.0)
    ty = 785.0  # Baseline positioned cleanly below the mark

    wordmark_svg = "\n    ".join(f'<path d="{d}"/>' for d in w_paths)
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">\n'
        f'  <defs>\n    {defs}\n  </defs>\n'
        f'  <rect width="1024" height="1024" fill="{theme["bg"]}"/>\n'
        f'  <g transform="translate(272 152) scale(4.80)">\n    {mark_inner}\n  </g>\n'
        f'  <g transform="translate({tx:.2f} {ty:.2f})" fill="{theme["text"]}">\n    {wordmark_svg}\n  </g>\n'
        f'</svg>\n'
    )


def build_horizontal_lockup_svg(font: TTFont, theme_name: str) -> str:
    theme = THEMES[theme_name]
    grad_id = "ssAmberHoriz"
    defs, mark_inner = build_mark_inner_svg(font, theme, grad_id=grad_id, detail=True, scale_group=1.0)
    w_paths, (min_x, min_y, max_x, max_y) = build_wordmark_paths(font, "SoundScope", font_size=132.0, tracking_em=-0.025)
    tw = max_x - min_x
    th = max_y - min_y

    # Total horizontal group = mark (230px) + gap (52px) + wordmark (tw)
    mark_size = 228.0
    gap = 46.0
    total_w = mark_size + gap + tw
    start_x = (1280.0 - total_w) / 2.0
    mark_y = (360.0 - mark_size) / 2.0
    wm_x = start_x + mark_size + gap - min_x
    wm_y = 180.0 - (min_y + max_y) / 2.0

    wordmark_svg = "\n    ".join(f'<path d="{d}"/>' for d in w_paths)
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1280 360" width="1280" height="360">\n'
        f'  <defs>\n    {defs}\n  </defs>\n'
        f'  <rect width="1280" height="360" fill="{theme["bg"]}"/>\n'
        f'  <g transform="translate({start_x:.2f} {mark_y:.2f}) scale({mark_size/100.0:.4f})">\n    {mark_inner}\n  </g>\n'
        f'  <g transform="translate({wm_x:.2f} {wm_y:.2f})" fill="{theme["text"]}">\n    {wordmark_svg}\n  </g>\n'
        f'</svg>\n'
    )


# ---------------------------------------------------------------------------
# Headless Chrome / Edge SVG -> True RGBA PNG Rasterizer
# ---------------------------------------------------------------------------
def find_browser() -> str:
    candidates = [
        r"C:\Program Files\Google\Chrome\Application\chrome.exe",
        r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
        r"C:\Program Files\Microsoft\Edge\Application\msedge.exe",
    ]
    for path in candidates:
        if os.path.isfile(path):
            return path
    raise RuntimeError("No Chromium browser (Chrome/Edge) found for SVG rasterization.")


def render_svg_to_png(browser: str, svg_text: str, out_png: Path, width: int, height: int):
    out_png.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as td:
        html_path = Path(td) / "render.html"
        html = (
            "<!doctype html><html><head><meta charset='utf-8'>"
            "<style>"
            "html,body{margin:0;padding:0;background:transparent;overflow:hidden;}"
            f"svg{{display:block;width:{width}px;height:{height}px;}}"
            "</style></head>"
            f"<body>{svg_text}</body></html>"
        )
        html_path.write_text(html, encoding="utf-8")
        cmd = [
            browser,
            "--headless=new",
            "--disable-gpu",
            "--hide-scrollbars",
            "--force-device-scale-factor=1",
            "--default-background-color=00000000",
            f"--window-size={width},{height}",
            f"--screenshot={out_png}",
            html_path.as_uri(),
        ]
        subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    # Ensure exact dimensions (in case browser added a padding row)
    im = Image.open(out_png).convert("RGBA")
    if im.size != (width, height):
        im = im.crop((0, 0, min(im.width, width), min(im.height, height)))
        if im.size != (width, height):
            im = im.resize((width, height), Image.Resampling.LANCZOS)
        im.save(out_png, format="PNG", optimize=True)


def save_ico(master: Image.Image, out_path: Path):
    ico_sizes = [256, 128, 64, 48, 32, 24, 16]
    imgs = [master.resize((s, s), Image.Resampling.LANCZOS) for s in ico_sizes]
    imgs[0].save(
        out_path,
        format="ICO",
        sizes=[(s, s) for s in ico_sizes],
        append_images=imgs[1:],
    )


def build_brand_preview(browser: str, out_png: Path):
    def rel_img(name: str, style: str = "") -> str:
        return f'<img src="{(DOCS_BRAND_DIR / name).as_uri()}" style="{style}" alt="{name}"/>'

    html = f"""<!doctype html>
<html>
<head>
<meta charset="utf-8">
<style>
  * {{ box-sizing: border-box; }}
  body {{
    margin: 0; padding: 40px; width: 1280px;
    background: #121110; color: #F3EFEA;
    font-family: "Segoe UI", -apple-system, sans-serif;
  }}
  h1 {{ margin: 0 0 6px; font-size: 28px; font-weight: 700; letter-spacing: -0.02em; }}
  .sub {{ color: #ABA49A; font-size: 14px; margin: 0 0 28px; }}
  .sec {{ font-size: 12px; text-transform: uppercase; letter-spacing: 0.12em; color: #E5A03C; margin: 26px 0 12px; font-weight: 600; }}
  .grid4 {{ display: grid; grid-template-columns: repeat(4, 1fr); gap: 16px; }}
  .grid2 {{ display: grid; grid-template-columns: repeat(2, 1fr); gap: 16px; }}
  .card {{
    background: #181614; border: 1px solid rgba(255,248,236,0.08);
    border-radius: 14px; padding: 18px; text-align: center;
  }}
  .checker {{
    background-image: linear-gradient(45deg, #2a2724 25%, transparent 25%),
      linear-gradient(-45deg, #2a2724 25%, transparent 25%),
      linear-gradient(45deg, transparent 75%, #2a2724 75%),
      linear-gradient(-45deg, transparent 75%, #2a2724 75%);
    background-size: 16px 16px;
    background-position: 0 0, 0 8px, 8px -8px, -8px 0;
    background-color: #1f1d1a;
    border-radius: 12px; padding: 14px;
    display: flex; justify-content: center; align-items: center;
  }}
  .checker-light {{
    background-image: linear-gradient(45deg, #e7e3dc 25%, transparent 25%),
      linear-gradient(-45deg, #e7e3dc 25%, transparent 25%),
      linear-gradient(45deg, transparent 75%, #e7e3dc 75%),
      linear-gradient(-45deg, transparent 75%, #e7e3dc 75%);
    background-size: 16px 16px;
    background-position: 0 0, 0 8px, 8px -8px, -8px 0;
    background-color: #f4f1eb;
    border-radius: 12px; padding: 14px;
    display: flex; justify-content: center; align-items: center;
  }}
  .lbl {{ font-size: 12.5px; color: #ABA49A; margin-top: 10px; }}
  .badge {{ display:inline-block; background:rgba(229,160,60,0.16); color:#E5A03C; font-size:10px; font-weight:700; padding:2px 7px; border-radius:999px; margin-left:6px; vertical-align:middle; }}
</style>
</head>
<body>
  <h1>SoundScope Brand Kit — Obsidian Reference</h1>
  <p class="sub">Authentic Bricolage Grotesque SS monogram · Precision split scope dial · Amber Gold (#E5A03C / #B87314)</p>

  <div class="sec">App Icons (Icon Only)</div>
  <div class="grid4">
    <div class="card">{rel_img("soundscope-icon-dark.svg", "width:140px;height:140px;")}<div class="lbl">Obsidian Dark <span class="badge">DEFAULT</span></div></div>
    <div class="card">{rel_img("soundscope-icon-black.svg", "width:140px;height:140px;")}<div class="lbl">Pure Black (OLED)</div></div>
    <div class="card">{rel_img("soundscope-icon-light.svg", "width:140px;height:140px;")}<div class="lbl">Light (White)</div></div>
    <div class="card">{rel_img("soundscope-icon-cream.svg", "width:140px;height:140px;")}<div class="lbl">Light (Warm Cream)</div></div>
  </div>

  <div class="sec">Transparent &amp; Monochrome Marks</div>
  <div class="grid4">
    <div class="card"><div class="checker">{rel_img("soundscope-icon-transparent-dark.svg", "width:110px;height:110px;")}</div><div class="lbl">Amber (Dark Surface)</div></div>
    <div class="card"><div class="checker-light">{rel_img("soundscope-icon-transparent-light.svg", "width:110px;height:110px;")}</div><div class="lbl">Amber (Light Surface)</div></div>
    <div class="card"><div class="checker">{rel_img("soundscope-icon-mono-white.svg", "width:110px;height:110px;")}</div><div class="lbl">Mono Light (#F3EFEA)</div></div>
    <div class="card"><div class="checker-light">{rel_img("soundscope-icon-mono-black.svg", "width:110px;height:110px;")}</div><div class="lbl">Mono Dark (#171513)</div></div>
  </div>

  <div class="sec">Full Lockups (Horizontal &amp; Stacked — Bricolage Grotesque 700)</div>
  <div class="grid2">
    <div class="card" style="padding:12px;">{rel_img("soundscope-logo-horizontal-dark.svg", "width:100%;height:auto;border-radius:10px;")}<div class="lbl">Horizontal — Obsidian Dark <span class="badge">DEFAULT</span></div></div>
    <div class="card" style="padding:12px;">{rel_img("soundscope-logo-horizontal-light.svg", "width:100%;height:auto;border-radius:10px;")}<div class="lbl">Horizontal — White Light</div></div>
  </div>
  <div class="grid2" style="margin-top:16px;">
    <div class="card" style="padding:12px;">{rel_img("soundscope-logo-stacked-dark.svg", "width:230px;height:230px;border-radius:10px;")}<div class="lbl">Stacked — Obsidian Dark</div></div>
    <div class="card" style="padding:12px;">{rel_img("soundscope-logo-stacked-light.svg", "width:230px;height:230px;border-radius:10px;")}<div class="lbl">Stacked — White Light</div></div>
  </div>
</body>
</html>"""
    with tempfile.TemporaryDirectory() as td:
        hp = Path(td) / "preview.html"
        hp.write_text(html, encoding="utf-8")
        subprocess.run([
            browser, "--headless=new", "--disable-gpu", "--hide-scrollbars",
            "--force-device-scale-factor=1",
            "--window-size=1280,1220",
            f"--screenshot={out_png}",
            hp.as_uri(),
        ], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


# ---------------------------------------------------------------------------
# Main Export Pipeline
# ---------------------------------------------------------------------------
def export_all():
    DOCS_BRAND_DIR.mkdir(parents=True, exist_ok=True)
    STATIC_DIR.mkdir(parents=True, exist_ok=True)

    font700_path = ensure_bricolage_font(700)
    font700 = TTFont(str(font700_path))
    browser = find_browser()
    print(f"Using font: {font700_path}")
    print(f"Using renderer: {browser}")

    # 1. Generate brand kit icon variants (SVG + 1024x1024 PNG)
    icon_variants = [
        ("dark", "squircle", True, 0.88),
        ("black", "squircle", True, 0.88),
        ("light", "squircle", True, 0.88),
        ("cream", "squircle", True, 0.88),
        ("transparent-dark", "squircle", True, 0.94),
        ("transparent-light", "squircle", True, 0.94),
        ("mono-white", "squircle", True, 0.94),
        ("mono-black", "squircle", True, 0.94),
    ]
    for name, shape, detail, scale in icon_variants:
        svg_text = build_icon_svg(font700, name, shape=shape, detail=detail, mark_scale=scale)
        svg_path = DOCS_BRAND_DIR / f"soundscope-icon-{name}.svg"
        png_path = DOCS_BRAND_DIR / f"soundscope-icon-{name}.png"
        svg_path.write_text(svg_text, encoding="utf-8")
        render_svg_to_png(browser, svg_text, png_path, 1024, 1024)
        print(f"Saved {svg_path.relative_to(ROOT)} & .png")

    # 2. Generate stacked & horizontal lockup variants
    for name in ("dark", "black", "light"):
        stacked_svg = build_stacked_lockup_svg(font700, name)
        s_svg_path = DOCS_BRAND_DIR / f"soundscope-logo-stacked-{name}.svg"
        s_png_path = DOCS_BRAND_DIR / f"soundscope-logo-stacked-{name}.png"
        s_svg_path.write_text(stacked_svg, encoding="utf-8")
        render_svg_to_png(browser, stacked_svg, s_png_path, 1024, 1024)
        print(f"Saved {s_svg_path.relative_to(ROOT)} & .png")

        horiz_svg = build_horizontal_lockup_svg(font700, name)
        h_svg_path = DOCS_BRAND_DIR / f"soundscope-logo-horizontal-{name}.svg"
        h_png_path = DOCS_BRAND_DIR / f"soundscope-logo-horizontal-{name}.png"
        h_svg_path.write_text(horiz_svg, encoding="utf-8")
        render_svg_to_png(browser, horiz_svg, h_png_path, 1280, 360)
        print(f"Saved {h_svg_path.relative_to(ROOT)} & .png")

    # 3. Export default dark app icon to Desktop & Web assets
    master_dark = Image.open(DOCS_BRAND_DIR / "soundscope-icon-dark.png").convert("RGBA")

    # Crisp favicon.svg (scaled tight at 0.90 for 16-32px tab clarity)
    favicon_svg = build_icon_svg(font700, "dark", shape="squircle", detail=False, mark_scale=0.90)
    (STATIC_DIR / "favicon.svg").write_text(favicon_svg, encoding="utf-8")
    print("Saved static/favicon.svg")

    for filename, sz in [
        ("icon-512x512.png", 512),
        ("icon-192x192.png", 192),
        ("icon-96x96.png", 96),
        ("icon-48x48.png", 48),
        ("icon-32x32.png", 32),
        ("icon-16x16.png", 16),
    ]:
        out = STATIC_DIR / filename
        master_dark.resize((sz, sz), Image.Resampling.LANCZOS).save(out, format="PNG", optimize=True)
        print(f"Saved static/{filename}")

    master_dark.resize((512, 512), Image.Resampling.LANCZOS).save(ROOT / "icon.png", format="PNG", optimize=True)
    save_ico(master_dark, ROOT / "icon.ico")
    save_ico(master_dark, STATIC_DIR / "favicon.ico")
    print("Saved icon.png, icon.ico, static/favicon.ico")

    # 4. Export Android assets (default Obsidian dark)
    ic_logo_large = ANDROID_RES_DIR / "drawable" / "ic_logo_large.png"
    master_dark.resize((512, 512), Image.Resampling.LANCZOS).save(ic_logo_large, format="PNG", optimize=True)
    print("Saved Android drawable/ic_logo_large.png")

    round_svg = build_icon_svg(font700, "dark", shape="circle", detail=True, mark_scale=0.80)
    round_png_tmp = FONT_CACHE_DIR / "master_round.png"
    render_svg_to_png(browser, round_svg, round_png_tmp, 1024, 1024)
    master_round = Image.open(round_png_tmp).convert("RGBA")

    # Keep exact existing mipmap pixel dimensions for compatibility
    mipmap_dims = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 96,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 192,
        "mipmap-xxxhdpi": 192,
    }
    for folder, dim in mipmap_dims.items():
        d = ANDROID_RES_DIR / folder
        d.mkdir(parents=True, exist_ok=True)
        master_dark.resize((dim, dim), Image.Resampling.LANCZOS).save(d / "ic_launcher.png", format="PNG", optimize=True)
        master_round.resize((dim, dim), Image.Resampling.LANCZOS).save(d / "ic_launcher_round.png", format="PNG", optimize=True)
        print(f"Saved Android {folder}/ic_launcher*.png ({dim}x{dim})")

    # 5. Export brand preview sheet
    preview_path = DOCS_BRAND_DIR / "brand-preview.png"
    build_brand_preview(browser, preview_path)
    print(f"Saved {preview_path.relative_to(ROOT)}")

    print("\nAll SoundScope icons and brand assets generated successfully!")


if __name__ == "__main__":
    export_all()
