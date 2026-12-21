// SoundScope v3 — Pure Utilities, Artist Parser, Cover Renderer & Lucide SVG Icons

import { coverUrl } from "./api.js";

export function escapeHtml(str) {
  if (str === null || str === undefined) return "";
  return String(str)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#039;");
}

export function formatTime(sec) {
  const num = Number(sec);
  if (!Number.isFinite(num) || num < 0) return "0:00";
  const total = Math.floor(num);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  if (h > 0) {
    return `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
  }
  return `${m}:${String(s).padStart(2, "0")}`;
}

export function formatStopwatch(sec) {
  const total = Math.max(0, Math.floor(Number(sec) || 0));
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

export function formatDurationLong(totalSec) {
  const sec = Math.max(0, Math.floor(Number(totalSec) || 0));
  if (sec < 60) return `${sec}s`;
  const totalMin = Math.floor(sec / 60);
  if (totalMin < 60) {
    const remSec = sec % 60;
    return totalMin < 10 && remSec > 0 ? `${totalMin}m ${remSec}s` : `${totalMin}m`;
  }
  const h = Math.floor(totalMin / 60);
  const m = totalMin % 60;
  return m > 0 ? `${h}h ${m}m` : `${h}h`;
}

export function formatBytes(bytes) {
  const n = Number(bytes);
  if (!Number.isFinite(n) || n <= 0) return "0 B";
  const units = ["B", "KB", "MB", "GB", "TB"];
  const exp = Math.min(units.length - 1, Math.floor(Math.log(n) / Math.log(1024)));
  const val = n / Math.pow(1024, exp);
  return `${val >= 100 || exp === 0 ? Math.round(val) : val.toFixed(1)} ${units[exp]}`;
}

export function formatRelativeTime(isoOrEpoch) {
  if (!isoOrEpoch) return "";
  const ts = typeof isoOrEpoch === "number" ? isoOrEpoch : Date.parse(isoOrEpoch);
  if (!Number.isFinite(ts)) return "";
  const diffSec = Math.max(0, Math.floor((Date.now() - ts) / 1000));
  if (diffSec < 45) return "Just now";
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  const diffDay = Math.floor(diffHr / 24);
  if (diffDay < 30) return `${diffDay}d ago`;
  const diffMo = Math.floor(diffDay / 30);
  if (diffMo < 12) return `${diffMo}mo ago`;
  return `${Math.floor(diffMo / 12)}y ago`;
}

export function debounce(fn, wait = 200) {
  let timer = null;
  const debounced = (...args) => {
    if (timer) clearTimeout(timer);
    timer = setTimeout(() => {
      timer = null;
      fn(...args);
    }, wait);
  };
  debounced.cancel = () => {
    if (timer) {
      clearTimeout(timer);
      timer = null;
    }
  };
  return debounced;
}

// Known artist names containing commas, slashes, or ampersands that should NOT be split
const PROTECTED_ARTISTS = [
  "Tyler, The Creator",
  "AC/DC",
  "Simon & Garfunkel",
  "Hall & Oates",
  "Daryl Hall & John Oates",
  "Florence + The Machine",
  "Earth, Wind & Fire",
  "Crosby, Stills, Nash & Young",
  "Above & Beyond",
  "Chase & Status",
  "Disclosure & Friend Within",
  "Of Monsters and Men",
  "Tears for Fears",
  "Brooks & Dunn",
  "Dan + Shay",
  "Silk Sonic",
  "H.E.R."
];

function splitArtistString(raw) {
  if (!raw || typeof raw !== "string") return [];
  let text = raw.trim();
  if (!text) return [];

  const placeholders = [];
  for (const name of PROTECTED_ARTISTS) {
    const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const re = new RegExp(escaped, "gi");
    text = text.replace(re, (m) => {
      const token = `__SSART${placeholders.length}__`;
      placeholders.push(m);
      return token;
    });
  }

  // Normalize parenthetical features: "(feat. X)" -> ", X"
  text = text.replace(/\(\s*(?:feat\.?|ft\.?|featuring|with)\s+([^)]+)\)/gi, ", $1");

  const parts = text
    .split(/\s*(?:;|,\s+|\s+\/\s+|\/|\s+feat\.?\s+|\s+ft\.?\s+|\s+featuring\s+|\s+with\s+|\s+&\s+|\s+x\s+)\s*/i)
    .map((p) => {
      let restored = p.trim();
      placeholders.forEach((orig, idx) => {
        restored = restored.replace(new RegExp(`__SSART${idx}__`, "g"), orig);
      });
      return restored.replace(/^[,;/\s]+|[,;/\s]+$/g, "");
    })
    .filter(Boolean);

  const seen = new Set();
  const unique = [];
  for (const p of parts) {
    const key = p.toLowerCase();
    if (!seen.has(key)) {
      seen.add(key);
      unique.push(p);
    }
  }
  return unique;
}

export function parseArtists(artistStr, albumArtist = "") {
  const fromArtist = splitArtistString(artistStr || "");
  const cleanAlbumArtist = (albumArtist || "").trim();
  const isVarious = /^various(\s+artists)?$/i.test(cleanAlbumArtist);
  const fromAlbumArtist = (!isVarious && cleanAlbumArtist) ? splitArtistString(cleanAlbumArtist) : [];

  const all = [];
  const seen = new Set();
  const pushUnique = (name) => {
    const k = name.toLowerCase();
    if (!seen.has(k)) {
      seen.add(k);
      all.push(name);
    }
  };

  for (const a of fromAlbumArtist) pushUnique(a);
  for (const a of fromArtist) pushUnique(a);

  const primary = fromAlbumArtist[0] || fromArtist[0] || "Unknown Artist";
  const featured = all.filter((a) => a.toLowerCase() !== primary.toLowerCase());

  return { primary, all: all.length ? all : [primary], featured };
}

export function matchTempo(tempoStr, bucket) {
  if (!tempoStr || !bucket) return false;
  const target = String(bucket).trim().toLowerCase();
  const raw = String(tempoStr).trim().toLowerCase();

  if (target === "very fast" || target === "vfast") {
    if (raw.includes("very fast")) return true;
    const bpm = extractBpm(raw);
    return bpm !== null && bpm >= 145 && !raw.includes("slow") && !raw.includes("mid");
  }
  if (target === "fast") {
    if (raw.includes("very fast")) return false;
    if (raw.includes("fast")) return true;
    const bpm = extractBpm(raw);
    return bpm !== null && bpm >= 120 && bpm < 145;
  }
  if (target === "mid-tempo" || target === "mid") {
    if (raw.includes("mid")) return true;
    const bpm = extractBpm(raw);
    return bpm !== null && bpm >= 90 && bpm < 120;
  }
  if (target === "slow") {
    if (raw.includes("slow")) return true;
    const bpm = extractBpm(raw);
    return bpm !== null && bpm > 0 && bpm < 90;
  }
  if (target === "variable") {
    return raw.includes("variable");
  }
  return raw === target;
}

function extractBpm(str) {
  const m = String(str).match(/(\d{2,3})\s*bpm/i) || String(str).match(/^~?(\d{2,3})$/);
  if (!m) return null;
  const n = parseInt(m[1], 10);
  return Number.isFinite(n) ? n : null;
}

// Unified 1.5px-stroke Lucide SVG Icon Set (ZERO emojis)
const svg = (paths, extra = "") =>
  `<svg class="ss-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" ${extra}>${paths}</svg>`;

export const ICONS = {
  brandLogo: `<svg class="ss-icon ss-brand-svg" viewBox="0 0 100 100" fill="none" aria-hidden="true"><g transform="translate(50 50) scale(0.92) translate(-50 -50)"><path d="M 13.66 36.41 A 38.80 38.80 0 0 1 86.34 36.41" stroke="currentColor" stroke-width="5" stroke-linecap="round"/><path d="M 86.34 63.59 A 38.80 38.80 0 0 1 13.66 63.59" stroke="currentColor" stroke-width="5" stroke-linecap="round"/><rect x="7.8" y="45.8" width="3.6" height="8.4" rx="1.8" fill="currentColor" opacity="0.78"/><rect x="13.2" y="39.5" width="3.6" height="21" rx="1.8" fill="currentColor"/><rect x="18.6" y="43.8" width="3.6" height="12.4" rx="1.8" fill="currentColor"/><rect x="77.8" y="43.8" width="3.6" height="12.4" rx="1.8" fill="currentColor"/><rect x="83.2" y="39.5" width="3.6" height="21" rx="1.8" fill="currentColor"/><rect x="88.6" y="45.8" width="3.6" height="8.4" rx="1.8" fill="currentColor" opacity="0.78"/><path d="M36.7 66.5Q33.9 66.5 31.7 65.9Q29.4 65.3 27.9 64.1Q26.3 62.9 25.4 61.0Q24.5 59.2 24.4 56.8L29.8 54.8Q29.9 57.0 30.8 58.4Q31.7 59.8 33.3 60.5Q35.0 61.2 37.0 61.2Q38.9 61.2 40.3 60.6Q41.6 60.1 42.3 59.2Q43.0 58.3 43.0 57.3Q43.0 56.0 42.1 55.3Q41.3 54.5 39.8 54.0Q38.3 53.5 36.4 53.0Q34.3 52.4 32.2 51.8Q30.2 51.1 28.5 50.0Q26.8 49.0 25.9 47.3Q24.9 45.6 24.9 43.1Q24.9 40.2 26.2 38.0Q27.5 35.9 30.1 34.7Q32.6 33.5 36.2 33.5Q39.8 33.5 42.4 34.7Q45.0 35.9 46.4 38.0Q47.8 40.1 48.0 43.0L42.3 44.8Q42.3 43.3 41.9 42.2Q41.5 41.1 40.7 40.3Q39.9 39.6 38.8 39.2Q37.6 38.8 36.2 38.8Q34.5 38.8 33.3 39.3Q32.0 39.8 31.4 40.6Q30.8 41.4 30.8 42.5Q30.8 43.8 31.7 44.7Q32.7 45.5 34.3 46.0Q36.0 46.5 37.9 47.0Q39.8 47.5 41.7 48.1Q43.6 48.8 45.3 49.8Q46.9 50.8 47.9 52.6Q49.0 54.3 49.0 57.0Q49.0 59.8 47.6 62.0Q46.2 64.1 43.4 65.3Q40.7 66.5 36.7 66.5Z" fill="currentColor"/><path d="M63.4 66.5Q60.5 66.5 58.3 65.9Q56.1 65.3 54.5 64.1Q52.9 62.9 52.1 61.0Q51.2 59.2 51.1 56.8L56.5 54.8Q56.6 57.0 57.5 58.4Q58.3 59.8 60.0 60.5Q61.6 61.2 63.7 61.2Q65.6 61.2 66.9 60.6Q68.3 60.1 69.0 59.2Q69.7 58.3 69.7 57.3Q69.7 56.0 68.8 55.3Q67.9 54.5 66.4 54.0Q65.0 53.5 63.1 53.0Q60.9 52.4 58.9 51.8Q56.8 51.1 55.2 50.0Q53.5 49.0 52.5 47.3Q51.6 45.6 51.6 43.1Q51.6 40.2 52.9 38.0Q54.2 35.9 56.7 34.7Q59.3 33.5 62.9 33.5Q66.5 33.5 69.1 34.7Q71.6 35.9 73.1 38.0Q74.5 40.1 74.6 43.0L69.0 44.8Q69.0 43.3 68.6 42.2Q68.1 41.1 67.4 40.3Q66.6 39.6 65.4 39.2Q64.3 38.8 62.8 38.8Q61.2 38.8 59.9 39.3Q58.7 39.8 58.1 40.6Q57.4 41.4 57.4 42.5Q57.4 43.8 58.4 44.7Q59.4 45.5 61.0 46.0Q62.6 46.5 64.6 47.0Q66.4 47.5 68.3 48.1Q70.3 48.8 71.9 49.8Q73.6 50.8 74.6 52.6Q75.6 54.3 75.6 57.0Q75.6 59.8 74.2 62.0Q72.9 64.1 70.1 65.3Q67.4 66.5 63.4 66.5Z" fill="currentColor"/></g></svg>`,
  play: `<svg class="ss-icon" viewBox="0 0 24 24" fill="currentColor" stroke="none" aria-hidden="true"><polygon points="6 4 20 12 6 20 6 4"/></svg>`,
  pause: `<svg class="ss-icon" viewBox="0 0 24 24" fill="currentColor" stroke="none" aria-hidden="true"><rect x="6" y="4" width="4" height="16" rx="1"/><rect x="14" y="4" width="4" height="16" rx="1"/></svg>`,
  prev: svg(`<polygon points="19 20 9 12 19 4 19 20" fill="currentColor" stroke="none"/><line x1="5" y1="5" x2="5" y2="19"/>`),
  next: svg(`<polygon points="5 4 15 12 5 20 5 4" fill="currentColor" stroke="none"/><line x1="19" y1="5" x2="19" y2="19"/>`),
  shuffle: svg(`<path d="M2 18h1.4c1.3 0 2.5-.6 3.3-1.7l6.1-8.6c.8-1.1 2-1.7 3.3-1.7H22"/><path d="m18 2 4 4-4 4"/><path d="M2 6h1.4c1.3 0 2.5.6 3.3 1.7l6.1 8.6c.8 1.1 2 1.7 3.3 1.7H22"/><path d="m18 22 4-4-4-4"/>`),
  repeat: svg(`<path d="m17 2 4 4-4 4"/><path d="M3 11v-1a4 4 0 0 1 4-4h14"/><path d="m7 22-4-4 4-4"/><path d="M21 13v1a4 4 0 0 1-4 4H3"/>`),
  repeat1: svg(`<path d="m17 2 4 4-4 4"/><path d="M3 11v-1a4 4 0 0 1 4-4h14"/><path d="m7 22-4-4 4-4"/><path d="M21 13v1a4 4 0 0 1-4 4H3"/><path d="M11 10h1v4"/>`),
  repeatLoop: svg(`<path d="M17 2l4 4-4 4"/><path d="M3 11v-1a4 4 0 0 1 4-4h14"/><path d="M7 22l-4-4 4-4"/><path d="M21 13v1a4 4 0 0 1-4 4H3"/><circle cx="12" cy="12" r="1.5" fill="currentColor" stroke="none"/>`),
  volume: svg(`<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/>`),
  volumeLow: svg(`<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/>`),
  volumeMute: svg(`<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="22" y1="9" x2="16" y2="15"/><line x1="16" y1="9" x2="22" y2="15"/>`),
  heart: svg(`<path d="M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z"/>`),
  heartFilled: `<svg class="ss-icon" viewBox="0 0 24 24" fill="currentColor" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z"/></svg>`,
  radio: svg(`<path d="M4.9 19.1C1 15.2 1 8.8 4.9 4.9"/><path d="M7.8 16.2c-2.3-2.3-2.3-6.1 0-8.5"/><circle cx="12" cy="12" r="2"/><path d="M16.2 7.8c2.3 2.3 2.3 6.1 0 8.5"/><path d="M19.1 4.9C23 8.8 23 15.1 19.1 19"/>`),
  queue: svg(`<line x1="8" y1="6" x2="21" y2="6"/><line x1="8" y1="12" x2="21" y2="12"/><line x1="8" y1="18" x2="21" y2="18"/><line x1="3" y1="6" x2="3.01" y2="6"/><line x1="3" y1="12" x2="3.01" y2="12"/><line x1="3" y1="18" x2="3.01" y2="18"/>`),
  lyrics: svg(`<path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><line x1="12" y1="19" x2="12" y2="22"/>`),
  info: svg(`<circle cx="12" cy="12" r="10"/><line x1="12" y1="16" x2="12" y2="12"/><line x1="12" y1="8" x2="12.01" y2="8"/>`),
  sliders: svg(`<line x1="4" y1="21" x2="4" y2="14"/><line x1="4" y1="10" x2="4" y2="3"/><line x1="12" y1="21" x2="12" y2="12"/><line x1="12" y1="8" x2="12" y2="3"/><line x1="20" y1="21" x2="20" y2="16"/><line x1="20" y1="12" x2="20" y2="3"/><line x1="2" y1="14" x2="6" y2="14"/><line x1="10" y1="8" x2="14" y2="8"/><line x1="18" y1="16" x2="22" y2="16"/>`),
  maximize: svg(`<polyline points="15 3 21 3 21 9"/><polyline points="9 21 3 21 3 15"/><line x1="21" y1="3" x2="14" y2="10"/><line x1="3" y1="21" x2="10" y2="14"/>`),
  minimize: svg(`<polyline points="4 14 10 14 10 20"/><polyline points="20 10 14 10 14 4"/><line x1="14" y1="10" x2="21" y2="3"/><line x1="3" y1="21" x2="10" y2="14"/>`),
  search: svg(`<circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/>`),
  home: svg(`<path d="m3 9 9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/><polyline points="9 22 9 12 15 12 15 22"/>`),
  compass: svg(`<circle cx="12" cy="12" r="10"/><polygon points="16.24 7.76 14.12 14.12 7.76 16.24 9.88 9.88 16.24 7.76"/>`),
  music: svg(`<path d="M9 18V5l12-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="16" r="3"/>`),
  disc: svg(`<circle cx="12" cy="12" r="10"/><circle cx="12" cy="12" r="3"/>`),
  users: svg(`<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>`),
  folder: svg(`<path d="M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z"/>`),
  sparkles: svg(`<path d="m12 3-1.9 5.8a2 2 0 0 1-1.3 1.3L3 12l5.8 1.9a2 2 0 0 1 1.3 1.3L12 21l1.9-5.8a2 2 0 0 1 1.3-1.3L21 12l-5.8-1.9a2 2 0 0 1-1.3-1.3Z"/>`),
  listMusic: svg(`<path d="M21 15V6"/><path d="M18.5 18a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5Z"/><path d="M12 12H3"/><path d="M16 6H3"/><path d="M12 18H3"/>`),
  plus: svg(`<line x1="12" y1="5" x2="12" y2="19"/><line x1="5" y1="12" x2="19" y2="12"/>`),
  moreHorizontal: svg(`<circle cx="12" cy="12" r="1" fill="currentColor"/><circle cx="19" cy="12" r="1" fill="currentColor"/><circle cx="5" cy="12" r="1" fill="currentColor"/>`),
  x: svg(`<line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/>`),
  check: svg(`<polyline points="20 6 9 17 4 12"/>`),
  chevronLeft: svg(`<path d="m15 18-6-6 6-6"/>`),
  chevronRight: svg(`<path d="m9 18 6-6-6-6"/>`),
  chevronDown: svg(`<path d="m6 9 6 6 6-6"/>`),
  chevronUp: svg(`<path d="m18 15-6-6-6 6"/>`),
  sun: svg(`<circle cx="12" cy="12" r="4"/><path d="M12 2v2"/><path d="M12 20v2"/><path d="m4.93 4.93 1.41 1.41"/><path d="m17.66 17.66 1.41 1.41"/><path d="M2 12h2"/><path d="M20 12h2"/><path d="m6.34 17.66-1.41 1.41"/><path d="m19.07 4.93-1.41 1.41"/>`),
  moon: svg(`<path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/>`),
  contrast: svg(`<circle cx="12" cy="12" r="10"/><path d="M12 18a6 6 0 0 0 0-12v12z"/>`),
  settings: svg(`<path d="M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z"/><circle cx="12" cy="12" r="3"/>`),
  keyboard: svg(`<rect width="20" height="16" x="2" y="4" rx="2"/><path d="M6 8h.001"/><path d="M10 8h.001"/><path d="M14 8h.001"/><path d="M18 8h.001"/><path d="M8 12h.001"/><path d="M12 12h.001"/><path d="M16 12h.001"/><path d="M7 16h10"/>`),
  refresh: svg(`<path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16"/><path d="M8 16H3v5"/>`),
  trash: svg(`<path d="M3 6h18"/><path d="M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6"/><path d="M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2"/>`),
  edit: svg(`<path d="M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z"/><path d="m15 5 4 4"/>`),
  download: svg(`<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/>`),
  upload: svg(`<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/>`),
  save: svg(`<path d="M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2z"/><polyline points="17 21 17 13 7 13 7 21"/><polyline points="7 3 7 8 15 8"/>`),
  clock: svg(`<circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/>`),
  panelLeft: svg(`<rect width="18" height="18" x="3" y="3" rx="2"/><path d="M9 3v18"/>`),
  wand: svg(`<path d="M15 4V2"/><path d="M15 16v-2"/><path d="M8 9h2"/><path d="M20 9h2"/><path d="M17.8 11.8 19 13"/><path d="M15 9h.01"/><path d="M17.8 6.2 19 5"/><path d="m3 21 9-9"/><path d="M12.2 6.2 11 5"/>`),
  audioWaveform: svg(`<path d="M2 13a2 2 0 0 0 2-2V7a2 2 0 0 1 4 0v13a2 2 0 0 0 4 0V4a2 2 0 0 1 4 0v13a2 2 0 0 0 4 0v-4a2 2 0 0 1 2-2"/>`),
  hardDrive: svg(`<line x1="22" y1="12" x2="2" y2="12"/><path d="M5.45 5.11 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z"/><line x1="6" y1="16" x2="6.01" y2="16"/><line x1="10" y1="16" x2="10.01" y2="16"/>`),
  filter: svg(`<polygon points="22 3 2 3 10 12.46 10 19 14 21 14 12.46 22 3"/>`),
  arrowUpDown: svg(`<path d="m21 16-4 4-4-4"/><path d="M17 20V4"/><path d="m3 8 4-4 4 4"/><path d="M7 4v16"/>`),
  gripVertical: svg(`<circle cx="9" cy="12" r="1" fill="currentColor"/><circle cx="9" cy="5" r="1" fill="currentColor"/><circle cx="9" cy="19" r="1" fill="currentColor"/><circle cx="15" cy="12" r="1" fill="currentColor"/><circle cx="15" cy="5" r="1" fill="currentColor"/><circle cx="15" cy="19" r="1" fill="currentColor"/>`),
  headphones: svg(`<path d="M3 14h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a9 9 0 0 1 18 0v7a2 2 0 0 1-2 2h-1a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2h3"/>`),
  layers: svg(`<polygon points="12 2 2 7 12 12 22 7 12 2"/><polyline points="2 17 12 22 22 17"/><polyline points="2 12 12 17 22 12"/>`),
  zap: svg(`<polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/>`),
  eye: svg(`<path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/>`),
  eyeOff: svg(`<path d="M9.88 9.88a3 3 0 1 0 4.24 4.24"/><path d="M10.73 5.08A10.43 10.43 0 0 1 12 5c7 0 10 7 10 7a13.16 13.16 0 0 1-1.67 2.68"/><path d="M6.61 6.61A13.526 13.526 0 0 0 2 12s3 7 10 7a9.74 9.74 0 0 0 5.39-1.61"/><line x1="2" y1="2" x2="22" y2="22"/>`),
  tag: svg(`<path d="M12 2H2v10l9.29 9.29c.94.94 2.48.94 3.42 0l6.58-6.58c.94-.94.94-2.48 0-3.42L12 2Z"/><path d="M7 7h.01"/>`),
  alertCircle: svg(`<circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/>`),
  checkCircle: svg(`<circle cx="12" cy="12" r="10"/><path d="m9 12 2 2 4-4"/>`),
  externalLink: svg(`<path d="M15 3h6v6"/><path d="M10 14 21 3"/><path d="M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6"/>`)
};

// Render cover art with permanent SVG disc fallback (no inline onerror needed —
// global capture listener removes broken .ss-cover-img cleanly)
export function renderCover(track, sizeClass = "md") {
  const url = coverUrl(track);
  const alt = "";
  const sizeMod = sizeClass ? ` ss-cover--${escapeHtml(sizeClass)}` : "";
  return `<div class="ss-cover${sizeMod}"><span class="ss-cover-fallback">${ICONS.disc}</span>${
    url ? `<img class="ss-cover-img" src="${escapeHtml(url)}" loading="lazy" decoding="async" alt="${alt}">` : ""
  }</div>`;
}

// Install once to ensure broken cover <img> elements silently degrade to the SVG disc fallback
let coverErrorGuardInstalled = false;
export function installCoverErrorGuard() {
  if (coverErrorGuardInstalled || typeof document === "undefined") return;
  coverErrorGuardInstalled = true;
  document.addEventListener(
    "error",
    (e) => {
      const target = e.target;
      if (target && target.tagName === "IMG" && target.classList.contains("ss-cover-img")) {
        target.remove();
      }
    },
    true
  );
}
