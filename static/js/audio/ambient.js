// SoundScope v3 — Dynamic Album-Art Ambient Color Extractor
// Extracts a vibrant, luminance-clamped RGB accent from the active track's cover art
// and smoothly writes --ambient-rgb on documentElement.

import { store } from '../state.js';
import { coverUrl } from '../api.js';

const DEFAULT_RGB = [229, 160, 60]; // Warm Tungsten Amber fallback
const CACHE_LIMIT = 120;

const colorCache = new Map(); // cacheKey -> { rawRgb: [r,g,b], swatches: string[] }
const trackSwatches = new Map(); // trackId -> string[] (hex swatches for Inspector)

let requestSeq = 0;
let activeRawRgb = null;
let subscribed = false;

function rgbToHsl(r, g, b) {
  r /= 255; g /= 255; b /= 255;
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  let h = 0;
  let s = 0;
  const l = (max + min) / 2;

  if (max !== min) {
    const d = max - min;
    s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
    switch (max) {
      case r: h = ((g - b) / d + (g < b ? 6 : 0)) / 6; break;
      case g: h = ((b - r) / d + 2) / 6; break;
      case b: h = ((r - g) / d + 4) / 6; break;
    }
  }
  return [h, s, l];
}

function hslToRgb(h, s, l) {
  if (s === 0) {
    const v = Math.round(l * 255);
    return [v, v, v];
  }
  const hue2rgb = (p, q, t) => {
    if (t < 0) t += 1;
    if (t > 1) t -= 1;
    if (t < 1 / 6) return p + (q - p) * 6 * t;
    if (t < 1 / 2) return q;
    if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6;
    return p;
  };
  const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
  const p = 2 * l - q;
  return [
    Math.round(hue2rgb(p, q, h + 1 / 3) * 255),
    Math.round(hue2rgb(p, q, h) * 255),
    Math.round(hue2rgb(p, q, h - 1 / 3) * 255),
  ];
}

function rgbToHex(r, g, b) {
  const toHex = (n) => Math.max(0, Math.min(255, Math.round(n))).toString(16).padStart(2, '0');
  return `#${toHex(r)}${toHex(g)}${toHex(b)}`;
}

function clampForTheme(rgb, theme) {
  const [h, s, l] = rgbToHsl(rgb[0], rgb[1], rgb[2]);
  const clampedS = Math.max(0.35, Math.min(0.70, s));
  const isLight = theme === 'light';
  const minL = isLight ? 0.32 : 0.38;
  const maxL = isLight ? 0.48 : 0.56;
  const clampedL = Math.max(minL, Math.min(maxL, l));
  return hslToRgb(h, clampedS, clampedL);
}

function writeAmbientRgb(rgb) {
  const root = document.documentElement;
  if (!root) return;
  root.style.setProperty('--ambient-rgb', `${rgb[0]}, ${rgb[1]}, ${rgb[2]}`);
}

function applyCurrentRgb() {
  const state = store.getState();
  const enabled = state?.ui?.ambientEnabled !== false;
  const theme = state?.ui?.theme || 'obsidian';
  if (!enabled || !activeRawRgb) {
    writeAmbientRgb(DEFAULT_RGB);
    return;
  }
  const clamped = clampForTheme(activeRawRgb, theme);
  writeAmbientRgb(clamped);
}

function ensureSubscribed() {
  if (subscribed) return;
  subscribed = true;
  let lastTheme = store.getState()?.ui?.theme;
  let lastEnabled = store.getState()?.ui?.ambientEnabled;
  store.subscribe((state) => {
    const t = state?.ui?.theme;
    const e = state?.ui?.ambientEnabled;
    if (t !== lastTheme || e !== lastEnabled) {
      lastTheme = t;
      lastEnabled = e;
      applyCurrentRgb();
    }
  });
}

function extractPaletteFromImage(img) {
  const size = 16;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d', { willReadFrequently: true });
  if (!ctx) return { rawRgb: DEFAULT_RGB, swatches: [rgbToHex(...DEFAULT_RGB)] };

  ctx.drawImage(img, 0, 0, size, size);
  let data;
  try {
    data = ctx.getImageData(0, 0, size, size).data;
  } catch {
    return { rawRgb: DEFAULT_RGB, swatches: [rgbToHex(...DEFAULT_RGB)] };
  }

  // Quantize pixels into 24-level RGB buckets, rejecting near-black/white/gray
  const buckets = new Map();
  const fallbackBuckets = new Map();

  for (let i = 0; i < data.length; i += 4) {
    const a = data[i + 3];
    if (a < 180) continue;
    const r = data[i];
    const g = data[i + 1];
    const b = data[i + 2];
    const [, s, l] = rgbToHsl(r, g, b);

    const qr = (r >> 4) << 4;
    const qg = (g >> 4) << 4;
    const qb = (b >> 4) << 4;
    const key = (qr << 16) | (qg << 8) | qb;

    // Track fallback for monochrome covers
    let fb = fallbackBuckets.get(key);
    if (!fb) {
      fb = { r: 0, g: 0, b: 0, count: 0, satSum: 0 };
      fallbackBuckets.set(key, fb);
    }
    fb.r += r; fb.g += g; fb.b += b; fb.count += 1; fb.satSum += s;

    // Reject extreme shadows, highlights, and washed-out grays
    if (l < 0.08 || l > 0.92 || s < 0.12) continue;

    let bucket = buckets.get(key);
    if (!bucket) {
      bucket = { r: 0, g: 0, b: 0, count: 0, satSum: 0, lumSum: 0 };
      buckets.set(key, bucket);
    }
    bucket.r += r;
    bucket.g += g;
    bucket.b += b;
    bucket.count += 1;
    bucket.satSum += s;
    bucket.lumSum += l;
  }

  const ranked = Array.from(buckets.values())
    .map((bk) => {
      const avgR = bk.r / bk.count;
      const avgG = bk.g / bk.count;
      const avgB = bk.b / bk.count;
      const avgS = bk.satSum / bk.count;
      const avgL = bk.lumSum / bk.count;
      // Favor saturated, mid-luminance swatches with meaningful area
      const lumWeight = 1 - Math.abs(avgL - 0.5) * 1.1;
      const score = Math.sqrt(bk.count) * (0.35 + avgS * 1.65) * Math.max(0.25, lumWeight);
      return { rgb: [Math.round(avgR), Math.round(avgG), Math.round(avgB)], score };
    })
    .sort((a, b) => b.score - a.score);

  let rawRgb = DEFAULT_RGB;
  const swatches = [];

  if (ranked.length > 0) {
    rawRgb = ranked[0].rgb;
    for (const item of ranked) {
      if (swatches.length >= 4) break;
      const distinct = swatches.every((existing) => {
        const dr = existing[0] - item.rgb[0];
        const dg = existing[1] - item.rgb[1];
        const db = existing[2] - item.rgb[2];
        return Math.sqrt(dr * dr + dg * dg + db * db) > 44;
      });
      if (distinct) swatches.push(item.rgb);
    }
  } else if (fallbackBuckets.size > 0) {
    // Monochrome / low-saturation album art: keep warm tungsten fallback for tint, show real tonal swatches
    const topMono = Array.from(fallbackBuckets.values())
      .sort((a, b) => b.count - a.count)
      .slice(0, 4)
      .map((bk) => [Math.round(bk.r / bk.count), Math.round(bk.g / bk.count), Math.round(bk.b / bk.count)]);
    swatches.push(...topMono);
    rawRgb = DEFAULT_RGB;
  }

  const hexSwatches = swatches.length > 0
    ? swatches.map((c) => rgbToHex(c[0], c[1], c[2]))
    : [rgbToHex(...DEFAULT_RGB)];

  return { rawRgb, swatches: hexSwatches };
}

function cacheSet(key, val) {
  if (colorCache.size >= CACHE_LIMIT) {
    const oldest = colorCache.keys().next().value;
    colorCache.delete(oldest);
  }
  colorCache.set(key, val);
}

export function getTrackSwatches(trackId) {
  return trackSwatches.get(trackId) || null;
}

export function resetAmbient() {
  ensureSubscribed();
  requestSeq += 1;
  activeRawRgb = null;
  writeAmbientRgb(DEFAULT_RGB);
}

export async function updateAmbientFromTrack(track) {
  ensureSubscribed();
  const seq = ++requestSeq;

  if (!track || !track.has_cover) {
    activeRawRgb = null;
    applyCurrentRgb();
    return null;
  }

  const url = coverUrl(track);
  if (!url) {
    activeRawRgb = null;
    applyCurrentRgb();
    return null;
  }

  if (colorCache.has(url)) {
    const cached = colorCache.get(url);
    trackSwatches.set(track.id, cached.swatches);
    if (seq !== requestSeq) return null;
    activeRawRgb = cached.rawRgb;
    applyCurrentRgb();
    store.emit('ambient:updated', { trackId: track.id, swatches: cached.swatches });
    return cached;
  }

  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.decoding = 'async';

    img.onload = () => {
      const result = extractPaletteFromImage(img);
      cacheSet(url, result);
      trackSwatches.set(track.id, result.swatches);
      if (seq !== requestSeq) {
        resolve(null);
        return;
      }
      activeRawRgb = result.rawRgb;
      applyCurrentRgb();
      store.emit('ambient:updated', { trackId: track.id, swatches: result.swatches });
      resolve(result);
    };

    img.onerror = () => {
      if (seq === requestSeq) {
        activeRawRgb = null;
        applyCurrentRgb();
      }
      resolve(null);
    };

    img.src = url;
  });
}
