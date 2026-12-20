// SoundScope v3 — Explore & Interactive Sonic Atlas View
// Sub-tabs: (1) High-DPI 60fps Sonic Atlas Canvas (pan, zoom, 2.5D tilt, neighbor cluster radio),
// (2) Constellations (Parent Genres, Moods, Tempo Lanes, Eras/Years),
// (3) Instant Vibe & Radio Generator workbench.

import { store, navigate } from '../state.js';
import { api } from '../api.js';
import { escapeHtml, formatDurationLong, matchTempo, renderCover, ICONS } from '../utils.js';
import { t, getLanguage } from '../i18n.js';
import { showToast } from '../ui/toast.js';
import { createTracklist, getArtistInfo } from '../ui/tracklist.js';

function tr(key, en, id, params) {
  const res = t(key, params);
  if (res && res !== key) return res;
  let str = getLanguage() === 'id' ? (id || en) : en;
  if (params) {
    for (const [k, v] of Object.entries(params)) {
      str = str.replace(new RegExp(`\\{${k}\\}`, 'g'), String(v));
    }
  }
  return str;
}

function getIcon(name, fallback = '') {
  return (ICONS && ICONS[name]) || fallback;
}

// Curated Obsidian-Reference luminous genre palette
const GENRE_COLORS = {
  'Pop': '#E5A03C',
  'Hip Hop': '#E85D75',
  'Hip-Hop': '#E85D75',
  'Rap': '#E85D75',
  'EDM': '#4ECDC4',
  'Electronic': '#34D399',
  'R&B': '#A78BFA',
  'Soul': '#C084FC',
  'Rock': '#F97316',
  'Alternative': '#60A5FA',
  'Indie': '#60A5FA',
  'Jazz': '#FBBF24',
  'Country': '#D99B66',
  'Latin': '#FB7185',
  'Metal': '#EF4444',
  'Ambient': '#38BDF8',
  'Classical': '#E2C290',
  'Reggae': '#4ADE80',
  'Other': '#94A3B8'
};

function getGenreColor(parentGenre) {
  if (!parentGenre) return '#8C857B';
  if (GENRE_COLORS[parentGenre]) return GENRE_COLORS[parentGenre];
  const lower = parentGenre.toLowerCase();
  for (const [key, color] of Object.entries(GENRE_COLORS)) {
    if (lower.includes(key.toLowerCase())) return color;
  }
  // Deterministic soft HSL fallback
  let hash = 0;
  for (let i = 0; i < parentGenre.length; i++) {
    hash = ((hash << 5) - hash) + parentGenre.charCodeAt(i);
    hash |= 0;
  }
  const hue = Math.abs(hash) % 360;
  return `hsl(${hue}, 62%, 64%)`;
}

// Deterministic pseudo-random generator in [0, 1) from integer seed
function seededRand(seed) {
  let x = Math.sin(seed * 12.9898 + 78.233) * 43758.5453;
  return x - Math.floor(x);
}

// Genre acoustic priors when tracks lack explicit tempo/mood tags
const GENRE_PRIORS = {
  'edm': { x: 0.78, y: 0.72 },
  'electronic': { x: 0.72, y: 0.64 },
  'hip hop': { x: 0.62, y: 0.34 },
  'hip-hop': { x: 0.62, y: 0.34 },
  'rap': { x: 0.64, y: 0.32 },
  'pop': { x: 0.58, y: 0.68 },
  'r&b': { x: 0.36, y: 0.44 },
  'soul': { x: 0.34, y: 0.48 },
  'rock': { x: 0.74, y: 0.46 },
  'metal': { x: 0.86, y: 0.22 },
  'indie': { x: 0.46, y: 0.52 },
  'alternative': { x: 0.50, y: 0.40 },
  'jazz': { x: 0.30, y: 0.56 },
  'country': { x: 0.44, y: 0.58 },
  'latin': { x: 0.70, y: 0.74 },
  'ambient': { x: 0.16, y: 0.46 }
};

function computeEnergyX(track, randA) {
  const tempo = String(track.tempo || '');
  const bpmMatch = tempo.match(/(\d{2,3})/);
  if (bpmMatch) {
    const bpm = Number(bpmMatch[1]);
    if (bpm >= 45 && bpm <= 210) {
      const norm = Math.max(0.06, Math.min(0.94, (bpm - 58) / 115));
      return Math.max(0.06, Math.min(0.94, norm + (randA - 0.5) * 0.06));
    }
  }
  if (tempo) {
    if (matchTempo(tempo, 'Very Fast')) return 0.85 + (randA - 0.5) * 0.12;
    if (matchTempo(tempo, 'Fast')) return 0.72 + (randA - 0.5) * 0.16;
    if (matchTempo(tempo, 'Mid-tempo')) return 0.48 + (randA - 0.5) * 0.18;
    if (matchTempo(tempo, 'Slow')) return 0.22 + (randA - 0.5) * 0.16;
  }
  const pg = (track.parent_genre || track.genre || '').toLowerCase();
  for (const [k, prior] of Object.entries(GENRE_PRIORS)) {
    if (pg.includes(k)) {
      return Math.max(0.08, Math.min(0.92, prior.x + (randA - 0.5) * 0.28));
    }
  }
  return 0.20 + randA * 0.60;
}

const MOOD_VALENCE = [
  [/dark|brood|aggressive|angry|intense|haunt|gothic|rage|gritty|menac/i, 0.18],
  [/melanchol|sad|heartbreak|lonely|somber|bittersweet|nostalg|wistful|emo|blue/i, 0.28],
  [/introspect|moody|nocturnal|late night|atmospheric|mysterious|hypnotic/i, 0.36],
  [/chill|calm|relax|mellow|dreamy|smooth|sensual|intimate|warm|romantic|lo-fi|soft/i, 0.52],
  [/groove|groovy|confident|cool|swagger|funky|playful|bounce/i, 0.64],
  [/uplift|happy|bright|joy|sunny|feel-good|optimist|summer|warmth/i, 0.78],
  [/energetic|euphoric|party|hype|anthemic|ecstatic|club|festival|triumph/i, 0.86]
];

function computeValenceY(track, randB) {
  const moods = Array.isArray(track.mood) ? track.mood : [];
  if (moods.length > 0) {
    const joined = moods.join(' ');
    let sum = 0;
    let hits = 0;
    for (const [regex, val] of MOOD_VALENCE) {
      if (regex.test(joined)) {
        sum += val;
        hits += 1;
      }
    }
    if (hits > 0) {
      return Math.max(0.07, Math.min(0.93, (sum / hits) + (randB - 0.5) * 0.16));
    }
  }
  const pg = (track.parent_genre || track.genre || '').toLowerCase();
  for (const [k, prior] of Object.entries(GENRE_PRIORS)) {
    if (pg.includes(k)) {
      return Math.max(0.08, Math.min(0.92, prior.y + (randB - 0.5) * 0.28));
    }
  }
  return 0.18 + randB * 0.64;
}

let activeExploreTab = 'atlas';
let activeAxisMode = 'energy-mood'; // 'energy-mood' | 'era-genre'
let activeTilt3D = false;
let activeGenreFilter = '';

// Persist Vibe workbench selections within session
const vibeState = {
  seedTrackId: null,
  selectedMoods: new Set(),
  tempo: '',
  parentGenre: '',
  decade: '',
  matchMode: 'cohesive', // 'cohesive' | 'balanced' | 'cross-genre'
  eraRule: 'auto',       // 'auto' | 'strict' | 'all'
  boostLiked: true,
  generatedName: '',
  generatedTracks: []
};

// Client-side parity helpers for Fase 3 Radio fallback scorer
const CLIENT_FAMILY_AFFINITY = {
  'edm|electronic': 0.85,
  'country|folk': 0.70,
  'metal|rock': 0.70,
  'hip hop|r&b': 0.65,
  'pop|r&b': 0.65,
  'blues|rock': 0.65,
  'blues|jazz': 0.65,
  'edm|pop': 0.60,
  'electronic|pop': 0.55,
  'pop|rock': 0.55,
  'latin|pop': 0.55,
  'latin|reggae': 0.55,
  'jazz|r&b': 0.55,
  'blues|r&b': 0.55,
  'blues|country': 0.50,
  'blues|folk': 0.50,
  'country|rock': 0.50,
  'folk|rock': 0.50,
  'country|pop': 0.45,
  'folk|pop': 0.45,
  'electronic|hip hop': 0.45,
  'edm|hip hop': 0.45,
  'hip hop|latin': 0.45,
  'hip hop|reggae': 0.45,
  'r&b|reggae': 0.45,
  'latin|r&b': 0.45,
  'edm|latin': 0.40,
  'pop|reggae': 0.40,
  'classical|jazz': 0.40,
  'classical|electronic': 0.35,
  'classical|folk': 0.35,
  'jazz|pop': 0.35,
  'hip hop|rock': 0.35,
  'electronic|rock': 0.35,
  'latin|rock': 0.35,
  'reggae|rock': 0.35,
  'hip hop|pop': 0.30,
  'electronic|metal': 0.25,
  'hip hop|metal': 0.25,
  'country|hip hop': 0.20,
  'country|edm': 0.15,
  'country|metal': 0.15,
  'classical|edm': 0.15,
  'classical|metal': 0.15,
  'metal|pop': 0.15,
  'classical|hip hop': 0.10,
  'jazz|metal': 0.10
};

function clientCanonParent(raw) {
  const s = String(raw || '').trim().toLowerCase();
  if (!s) return '';
  if (s === 'hip-hop' || s === 'hiphop') return 'hip hop';
  if (s === 'rnb' || s === 'r & b' || s === 'rhythm and blues') return 'r&b';
  if (s === 'electronic dance music') return 'edm';
  return s;
}

function clientFamilyAffinity(a, b) {
  const fa = clientCanonParent(a);
  const fb = clientCanonParent(b);
  if (!fa || !fb) return 0.0;
  if (fa === fb) return 1.0;
  const key = fa <= fb ? `${fa}|${fb}` : `${fb}|${fa}`;
  return CLIENT_FAMILY_AFFINITY[key] ?? 0.20;
}

function clientEraHalfLife(family) {
  const f = clientCanonParent(family);
  if (['rock', 'country', 'r&b', 'blues', 'folk'].includes(f)) return 11.0;
  if (['electronic', 'edm', 'classical', 'jazz'].includes(f)) return 28.0;
  return 14.0;
}

function clientDecadeMid(dec) {
  const m = String(dec || '').trim().match(/^(\d{4})s?$/i);
  return m ? Number(m[1]) + 5 : null;
}

function clientEraScore(a, b, eraMode) {
  if (eraMode === 'all') return 1.0;
  const tau = eraMode === 'strict' ? 7.0 : clientEraHalfLife(a?.parent_genre);
  const ya = Number(a?.release_year) >= 1900 ? Number(a.release_year) : clientDecadeMid(a?.decade);
  const yb = Number(b?.release_year) >= 1900 ? Number(b.release_year) : clientDecadeMid(b?.decade);
  if (!ya || !yb) return 0.5;
  return Math.exp(-Math.abs(ya - yb) / tau);
}

function clientTempoBucket(tempo) {
  const raw = String(tempo || '').toLowerCase();
  if (raw.includes('very fast')) return 3;
  if (raw.includes('fast')) return 2;
  if (raw.includes('mid')) return 1;
  if (raw.includes('slow')) return 0;
  return -1;
}

function clientTempoSim(a, b) {
  const ba = clientTempoBucket(a);
  const bb = clientTempoBucket(b);
  if (ba < 0 || bb < 0) return 0.0;
  const d = Math.abs(ba - bb);
  if (d === 0) return 1.0;
  if (d === 1) return 0.35;
  if (d === 2) return -0.15;
  return -0.40;
}

function clientCollectStyles(trk) {
  const set = new Set();
  if (Array.isArray(trk?.styles)) {
    trk.styles.forEach(s => { const v = String(s || '').trim().toLowerCase(); if (v) set.add(v); });
  }
  if (trk?.genre) set.add(String(trk.genre).trim().toLowerCase());
  if (trk?.sub_genre) {
    String(trk.sub_genre).split(/[,;/]/).forEach(s => {
      const v = s.trim().toLowerCase();
      if (v) set.add(v);
    });
  }
  return set;
}

function clientDescriptorTags(trk) {
  const excluded = new Set();
  const addEx = v => { const s = String(v || '').trim().toLowerCase(); if (s) excluded.add(s); };
  addEx(trk?.decade);
  addEx(trk?.parent_genre);
  addEx(trk?.genre);
  if (trk?.sub_genre) String(trk.sub_genre).split(/[,;/]/).forEach(addEx);
  if (Array.isArray(trk?.styles)) trk.styles.forEach(addEx);
  if (Array.isArray(trk?.mood)) trk.mood.forEach(addEx);
  const out = new Set();
  if (Array.isArray(trk?.tags)) {
    trk.tags.forEach(tg => {
      const s = String(tg || '').trim().toLowerCase();
      if (s && !excluded.has(s)) out.add(s);
    });
  }
  return out;
}

export function renderExploreView(viewportEl, params = {}) {
  if (params?.tab && ['atlas', 'constellations', 'vibe'].includes(params.tab)) {
    activeExploreTab = params.tab;
  }

  let subCleanup = null;
  let subPlaybackHook = null;

  function mountShell() {
    viewportEl.innerHTML = `
      <div class="ss-view ss-explore">
        <header class="ss-page-head">
          <div>
            <h1 class="ss-page-title">${escapeHtml(tr('nav_explore', 'Explore', 'Jelajahi'))}</h1>
            <p class="ss-page-sub">${escapeHtml(tr('explore_sub', 'Navigate your collection spatially, by taxonomy constellations, or build an instant vibe station', 'Jelajahi koleksi secara spasial, konstelasi genre, atau racik stasiun radio instan'))}</p>
          </div>
          <div class="ss-segmented" role="tablist">
            <button type="button" class="ss-seg-btn ${activeExploreTab === 'atlas' ? 'is-active' : ''}" role="tab" data-explore-tab="atlas">
              ${getIcon('compass')}
              <span>${escapeHtml(tr('explore_tab_atlas', 'Sonic Atlas', 'Peta Sonik'))}</span>
            </button>
            <button type="button" class="ss-seg-btn ${activeExploreTab === 'constellations' ? 'is-active' : ''}" role="tab" data-explore-tab="constellations">
              ${getIcon('sparkles')}
              <span>${escapeHtml(tr('explore_tab_constellations', 'Constellations', 'Konstelasi'))}</span>
            </button>
            <button type="button" class="ss-seg-btn ${activeExploreTab === 'vibe' ? 'is-active' : ''}" role="tab" data-explore-tab="vibe">
              ${getIcon('radio')}
              <span>${escapeHtml(tr('explore_tab_vibe', 'Instant Vibe & Radio', 'Vibe & Radio Instan'))}</span>
            </button>
          </div>
        </header>
        <div class="ss-explore-body" id="ssExploreBody"></div>
      </div>
    `;
    renderActiveSubTab();
  }

  function renderActiveSubTab() {
    if (subCleanup) {
      subCleanup();
      subCleanup = null;
      subPlaybackHook = null;
    }
    const bodyEl = viewportEl.querySelector('#ssExploreBody');
    if (!bodyEl) return;

    if (activeExploreTab === 'atlas') {
      const handle = mountSonicAtlas(bodyEl);
      subCleanup = handle.cleanup;
      subPlaybackHook = handle.onPlaybackChange;
    } else if (activeExploreTab === 'constellations') {
      const handle = mountConstellations(bodyEl);
      subCleanup = handle.cleanup;
    } else {
      const handle = mountVibeGenerator(bodyEl);
      subCleanup = handle.cleanup;
      subPlaybackHook = handle.onPlaybackChange;
    }
  }

  function onTabClick(e) {
    const btn = e.target.closest('[data-explore-tab]');
    if (!btn) return;
    const nextTab = btn.dataset.exploreTab;
    if (nextTab === activeExploreTab) return;
    activeExploreTab = nextTab;
    viewportEl.querySelectorAll('[data-explore-tab]').forEach(el => {
      el.classList.toggle('is-active', el.dataset.exploreTab === activeExploreTab);
    });
    renderActiveSubTab();
  }

  viewportEl.addEventListener('click', onTabClick);
  mountShell();

  return {
    onPlaybackChange(player) {
      if (subPlaybackHook) subPlaybackHook(player);
    },
    cleanup() {
      viewportEl.removeEventListener('click', onTabClick);
      if (subCleanup) subCleanup();
    }
  };
}

// =========================================================================
// SUB-TAB 1: SONIC ATLAS (Interactive High-DPI Canvas)
// =========================================================================
function mountSonicAtlas(containerEl) {
  const { library, player } = store.getState();
  const allTracks = library.allTracks || [];

  if (allTracks.length === 0) {
    containerEl.innerHTML = `
      <div class="ss-empty-state">
        <div class="ss-empty-icon">${getIcon('compass')}</div>
        <h3 class="ss-empty-title">${escapeHtml(tr('atlas_empty', 'Sonic Atlas needs tracks', 'Peta Sonik memerlukan lagu'))}</h3>
        <p class="ss-empty-desc">${escapeHtml(tr('atlas_empty_desc', 'Scan or activate a library to map your music collection.', 'Pindai atau aktifkan pustaka musik untuk memetakan koleksi Anda.'))}</p>
      </div>
    `;
    return { cleanup() {}, onPlaybackChange() {} };
  }

  // Compute genre frequency list for legend & Era x Genre lanes
  const genreCounts = new Map();
  let minYear = Infinity;
  let maxYear = -Infinity;
  for (const trk of allTracks) {
    const pg = trk.parent_genre || tr('untagged', 'Untagged', 'Belum Ditag');
    genreCounts.set(pg, (genreCounts.get(pg) || 0) + 1);
    if (trk.release_year && trk.release_year > 1920 && trk.release_year <= 2035) {
      if (trk.release_year < minYear) minYear = trk.release_year;
      if (trk.release_year > maxYear) maxYear = trk.release_year;
    }
  }
  if (!Number.isFinite(minYear)) { minYear = 2018; maxYear = 2025; }
  if (maxYear <= minYear) maxYear = minYear + 1;

  const sortedGenres = [...genreCounts.entries()].sort((a, b) => b[1] - a[1]);
  const topGenreLanes = sortedGenres.slice(0, 8).map(([g]) => g);

  // Build normalized node coordinates for both axis presets
  const nodes = allTracks.map(trk => {
    const rA = seededRand(trk.id * 3 + 1);
    const rB = seededRand(trk.id * 7 + 5);
    const rZ = seededRand(trk.id * 11 + 13);
    const pg = trk.parent_genre || tr('untagged', 'Untagged', 'Belum Ditag');
    const color = trk.parent_genre ? getGenreColor(trk.parent_genre) : '#8C857B';

    // Preset 1: Energy x Mood
    const ex = computeEnergyX(trk, rA);
    const ey = 1 - computeValenceY(trk, rB); // canvas Y=0 is top (Bright/Euphoric)

    // Preset 2: Era x Genre
    const yr = trk.release_year && trk.release_year >= minYear && trk.release_year <= maxYear
      ? trk.release_year
      : (minYear + maxYear) / 2;
    const gx = Math.max(0.08, Math.min(0.92, 0.10 + ((yr - minYear) / (maxYear - minYear)) * 0.80 + (rA - 0.5) * 0.065));
    let laneIdx = topGenreLanes.indexOf(pg);
    if (laneIdx < 0) laneIdx = topGenreLanes.length;
    const totalLanes = topGenreLanes.length + 1;
    const gy = Math.max(0.08, Math.min(0.92, ((laneIdx + 0.5) / totalLanes) + (rB - 0.5) * (0.55 / totalLanes)));

    return {
      track: trk,
      parentGenre: pg,
      color,
      ex, ey,
      gx, gy,
      z: (rZ - 0.5) * 2, // [-1, 1] depth for 2.5D tilt
      radius: Number(trk.is_liked) === 1 ? 5.2 : 3.8
    };
  });

  const nodesById = new Map(nodes.map(n => [Number(n.track.id), n]));
  const legendGenres = sortedGenres.slice(0, 7);

  containerEl.innerHTML = `
    <div class="ss-atlas-wrap">
      <div class="ss-atlas-toolbar">
        <div class="ss-atlas-controls-left">
          <div class="ss-pill-group">
            <button type="button" class="ss-pill ${activeAxisMode === 'energy-mood' ? 'is-active' : ''}" data-atlas-axis="energy-mood">
              ${escapeHtml(tr('atlas_axis_em', 'Energy × Mood', 'Energi × Mood'))}
            </button>
            <button type="button" class="ss-pill ${activeAxisMode === 'era-genre' ? 'is-active' : ''}" data-atlas-axis="era-genre">
              ${escapeHtml(tr('atlas_axis_eg', 'Era × Genre', 'Era × Genre'))}
            </button>
          </div>
          <button type="button" class="ss-pill ${activeTilt3D ? 'is-active' : ''}" data-atlas-action="toggle-tilt" title="${escapeHtml(tr('atlas_tilt_tip', 'Toggle 2.5D depth parallax', 'Aktifkan paralaks kedalaman 2.5D'))}">
            ${escapeHtml(tr('atlas_tilt', '2.5D Depth', 'Kedalaman 2.5D'))}
          </button>
        </div>

        <div class="ss-atlas-controls-right">
          <button type="button" class="ss-btn ss-btn--primary ss-btn--sm" data-atlas-action="play-cluster">
            ${getIcon('radio')}
            <span>${escapeHtml(tr('atlas_play_cluster', 'Play Cluster (25)', 'Putar Klaster (25)'))}</span>
          </button>
          <div class="ss-atlas-zoom-group">
            <button type="button" class="ss-icon-btn" data-atlas-action="zoom-in" title="${escapeHtml(tr('zoom_in', 'Zoom in', 'Perbesar'))}">+</button>
            <button type="button" class="ss-icon-btn" data-atlas-action="zoom-out" title="${escapeHtml(tr('zoom_out', 'Zoom out', 'Perkecil'))}">−</button>
            <button type="button" class="ss-icon-btn" data-atlas-action="reset-view" title="${escapeHtml(tr('reset_view', 'Reset view', 'Reset tampilan'))}">${getIcon('refresh')}</button>
          </div>
        </div>
      </div>

      <canvas class="ss-atlas-canvas" id="ssAtlasCanvas"></canvas>

      <div class="ss-atlas-tooltip" id="ssAtlasTooltip" hidden></div>

      <div class="ss-atlas-legend">
        <button type="button" class="ss-legend-chip ${!activeGenreFilter ? 'is-active' : ''}" data-atlas-genre="">
          <span>${escapeHtml(tr('all', 'All', 'Semua'))}</span>
          <span class="mono">${allTracks.length}</span>
        </button>
        ${legendGenres.map(([g, c]) => `
          <button type="button" class="ss-legend-chip ${activeGenreFilter === g ? 'is-active' : ''}" data-atlas-genre="${escapeHtml(g)}">
            <span class="ss-legend-dot" style="background:${getGenreColor(g)}"></span>
            <span>${escapeHtml(g)}</span>
            <span class="mono">${c}</span>
          </button>
        `).join('')}
      </div>
    </div>
  `;

  const wrapEl = containerEl.querySelector('.ss-atlas-wrap');
  const canvas = containerEl.querySelector('#ssAtlasCanvas');
  const tooltipEl = containerEl.querySelector('#ssAtlasTooltip');
  const ctx = canvas.getContext('2d');

  let width = 800;
  let height = 520;
  let dpr = Math.min(window.devicePixelRatio || 1, 2);

  // Camera state (zoom around center)
  let cam = { x: 0, y: 0, scale: 1 };
  let tilt = { x: 0, y: 0, targetX: 0, targetY: 0 };
  let hoveredNode = null;
  let isDragging = false;
  let dragMoved = false;
  let dragStart = { x: 0, y: 0, camX: 0, camY: 0 };
  let animRaf = null;
  let pulsePhase = 0;
  let destroyed = false;

  const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches;

  function nodeNormCoords(node) {
    return activeAxisMode === 'energy-mood'
      ? { nx: node.ex, ny: node.ey }
      : { nx: node.gx, ny: node.gy };
  }

  function projectNode(node) {
    const { nx, ny } = nodeNormCoords(node);
    const padX = 56;
    const padY = 58;
    const plotW = Math.max(200, width - padX * 2);
    const plotH = Math.max(200, height - padY * 2);

    let bx = padX + nx * plotW;
    let by = padY + ny * plotH;

    // 2.5D depth parallax offset
    let depthScale = 1;
    if (activeTilt3D) {
      bx += tilt.x * node.z * 26;
      by += tilt.y * node.z * 20;
      depthScale = 1 + node.z * 0.22;
    }

    const sx = (bx - width / 2) * cam.scale + width / 2 + cam.x;
    const sy = (by - height / 2) * cam.scale + height / 2 + cam.y;
    return { sx, sy, depthScale };
  }

  function isLightTheme() {
    return document.documentElement.getAttribute('data-theme') === 'light';
  }

  function draw() {
    if (destroyed || !ctx) return;
    ctx.save();
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, width, height);

    const light = isLightTheme();
    const gridColor = light ? 'rgba(23, 21, 19, 0.08)' : 'rgba(255, 248, 236, 0.06)';
    const axisLabelColor = light ? 'rgba(23, 21, 19, 0.48)' : 'rgba(243, 239, 234, 0.36)';
    const accentColor = light ? '#B87314' : '#E5A03C';

    // Subtle precision reticle grid
    ctx.strokeStyle = gridColor;
    ctx.lineWidth = 1;

    if (activeAxisMode === 'energy-mood') {
      const cx = width / 2 + cam.x;
      const cy = height / 2 + cam.y;
      ctx.beginPath();
      ctx.moveTo(cx, 16); ctx.lineTo(cx, height - 16);
      ctx.moveTo(16, cy); ctx.lineTo(width - 16, cy);
      ctx.stroke();

      // Concentric reference rings
      ctx.setLineDash([3, 5]);
      for (const rFrac of [0.22, 0.42]) {
        const rad = Math.min(width, height) * rFrac * cam.scale;
        ctx.beginPath();
        ctx.arc(cx, cy, rad, 0, Math.PI * 2);
        ctx.stroke();
      }
      ctx.setLineDash([]);

      // Quadrant labels
      ctx.font = '500 10px "JetBrains Mono", monospace';
      ctx.fillStyle = axisLabelColor;
      ctx.textAlign = 'center';
      ctx.fillText(tr('atlas_top', 'BRIGHT / EUPHORIC', 'CERAH / EUFORIS'), width / 2, 74);
      ctx.fillText(tr('atlas_bottom', 'NOCTURNAL / DEEP', 'NOKTURNAL / DALAM'), width / 2, height - 56);
      ctx.textAlign = 'left';
      ctx.fillText(tr('atlas_left', 'CALM / SLOW', 'TENANG / LAMBAT'), 18, height / 2 - 8);
      ctx.textAlign = 'right';
      ctx.fillText(tr('atlas_right', 'HIGH ENERGY / FAST', 'ENERGI TINGGI / CEPAT'), width - 18, height / 2 - 8);
    } else {
      // Era vertical year ticks & Genre horizontal lanes
      const padX = 56;
      const padY = 58;
      const plotW = Math.max(200, width - padX * 2);
      const plotH = Math.max(200, height - padY * 2);
      const yearsSpan = maxYear - minYear;
      const yearStep = yearsSpan > 12 ? Math.ceil(yearsSpan / 8) : 1;

      ctx.font = '500 10px "JetBrains Mono", monospace';
      ctx.fillStyle = axisLabelColor;
      ctx.textAlign = 'center';
      for (let yr = minYear; yr <= maxYear; yr += yearStep) {
        const bx = padX + (0.10 + ((yr - minYear) / yearsSpan) * 0.80) * plotW;
        const sx = (bx - width / 2) * cam.scale + width / 2 + cam.x;
        if (sx < 24 || sx > width - 24) continue;
        ctx.beginPath();
        ctx.moveTo(sx, 54); ctx.lineTo(sx, height - 54);
        ctx.stroke();
        ctx.fillText(String(yr), sx, height - 56);
      }

      const totalLanes = topGenreLanes.length + 1;
      ctx.textAlign = 'left';
      for (let i = 0; i < totalLanes; i++) {
        const by = padY + ((i + 0.5) / totalLanes) * plotH;
        const sy = (by - height / 2) * cam.scale + height / 2 + cam.y;
        if (sy < 54 || sy > height - 56) continue;
        ctx.beginPath();
        ctx.moveTo(16, sy); ctx.lineTo(width - 16, sy);
        ctx.stroke();
        const label = topGenreLanes[i] || tr('other', 'Other', 'Lainnya');
        ctx.fillText(label.toUpperCase(), 18, sy - 6);
      }
    }

    const stPlayer = store.getState().player || {};
    const activeId = stPlayer.currentTrackId != null ? Number(stPlayer.currentTrackId) : null;
    const isPlayingNow = Boolean(stPlayer.isPlaying);
    const activeNode = activeId != null ? nodesById.get(activeId) : null;

    // Constellation trail from active playing track to next 4 tracks in queue
    if (activeNode && Array.isArray(stPlayer.queueIds) && stPlayer.queueIds.length > 1) {
      const startIdx = Math.max(0, stPlayer.queueIndex ?? 0);
      const trailPoints = [projectNode(activeNode)];
      for (let step = 1; step <= 4; step++) {
        const qId = stPlayer.queueIds[startIdx + step];
        const qNode = qId != null ? nodesById.get(Number(qId)) : null;
        if (qNode) trailPoints.push(projectNode(qNode));
      }
      if (trailPoints.length > 1) {
        ctx.save();
        ctx.strokeStyle = light ? 'rgba(184, 115, 20, 0.42)' : 'rgba(229, 160, 60, 0.45)';
        ctx.lineWidth = 1.4;
        ctx.setLineDash([4, 4]);
        ctx.beginPath();
        ctx.moveTo(trailPoints[0].sx, trailPoints[0].sy);
        for (let i = 1; i < trailPoints.length; i++) {
          ctx.lineTo(trailPoints[i].sx, trailPoints[i].sy);
        }
        ctx.stroke();
        ctx.restore();
      }
    }

    // Render all star nodes
    for (let i = 0; i < nodes.length; i++) {
      const node = nodes[i];
      const { sx, sy, depthScale } = projectNode(node);
      if (sx < -20 || sx > width + 20 || sy < -20 || sy > height + 20) continue;

      const dimmed = activeGenreFilter && node.parentGenre !== activeGenreFilter;
      const isHovered = hoveredNode === node;
      const isCurrent = activeNode === node;

      const r = Math.max(2.2, node.radius * depthScale * Math.min(1.8, Math.sqrt(cam.scale)));
      ctx.globalAlpha = dimmed ? 0.14 : (isHovered || isCurrent ? 1 : 0.84);

      // Soft outer halo for liked / hovered / playing stars
      if (!dimmed && (isHovered || isCurrent || Number(node.track.is_liked) === 1)) {
        ctx.beginPath();
        ctx.fillStyle = isCurrent ? accentColor : node.color;
        ctx.globalAlpha = isCurrent ? 0.25 : 0.18;
        ctx.arc(sx, sy, r * 2.4, 0, Math.PI * 2);
        ctx.fill();
        ctx.globalAlpha = isHovered || isCurrent ? 1 : 0.88;
      }

      ctx.beginPath();
      ctx.fillStyle = isCurrent ? accentColor : node.color;
      ctx.arc(sx, sy, isHovered ? r * 1.45 : r, 0, Math.PI * 2);
      ctx.fill();

      // Hover studio reticle
      if (isHovered) {
        ctx.globalAlpha = 0.9;
        ctx.strokeStyle = light ? '#171513' : '#F3EFEA';
        ctx.lineWidth = 1.4;
        ctx.beginPath();
        ctx.arc(sx, sy, r * 1.45 + 5, 0, Math.PI * 2);
        ctx.stroke();
      }
    }

    // Active playing beacon pulse
    if (activeNode) {
      const { sx, sy } = projectNode(activeNode);
      const pulse = reducedMotion ? 0.5 : (Math.sin(pulsePhase) * 0.5 + 0.5);
      const ringR = 10 + pulse * 11;
      ctx.globalAlpha = isPlayingNow ? (0.65 - pulse * 0.45) : 0.45;
      ctx.strokeStyle = accentColor;
      ctx.lineWidth = 1.8;
      ctx.beginPath();
      ctx.arc(sx, sy, ringR, 0, Math.PI * 2);
      ctx.stroke();

      ctx.globalAlpha = 1;
      ctx.fillStyle = light ? '#171513' : '#FFFFFF';
      ctx.beginPath();
      ctx.arc(sx, sy, 3.2, 0, Math.PI * 2);
      ctx.fill();
    }

    ctx.restore();
  }

  function needsContinuousLoop() {
    if (destroyed || reducedMotion) return false;
    const stPlayer = store.getState().player;
    const tiltMoving = activeTilt3D && (Math.abs(tilt.targetX - tilt.x) > 0.004 || Math.abs(tilt.targetY - tilt.y) > 0.004);
    return Boolean(stPlayer?.isPlaying && stPlayer?.currentTrackId != null) || tiltMoving;
  }

  function ensureLoop() {
    if (animRaf != null || destroyed) return;
    const tick = () => {
      animRaf = null;
      if (destroyed) return;
      pulsePhase += 0.065;
      if (activeTilt3D) {
        tilt.x += (tilt.targetX - tilt.x) * 0.12;
        tilt.y += (tilt.targetY - tilt.y) * 0.12;
      } else {
        tilt.x *= 0.85;
        tilt.y *= 0.85;
      }
      draw();
      if (needsContinuousLoop()) {
        animRaf = requestAnimationFrame(tick);
      }
    };
    animRaf = requestAnimationFrame(tick);
  }

  function resizeCanvas() {
    const rect = wrapEl.getBoundingClientRect();
    width = Math.max(320, Math.floor(rect.width));
    height = Math.max(420, Math.floor(rect.height));
    dpr = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = width * dpr;
    canvas.height = height * dpr;
    canvas.style.width = `${width}px`;
    canvas.style.height = `${height}px`;
    draw();
  }

  function findNearestNode(clientX, clientY) {
    const rect = canvas.getBoundingClientRect();
    const mx = clientX - rect.left;
    const my = clientY - rect.top;
    let best = null;
    let bestDistSq = 18 * 18;

    for (let i = 0; i < nodes.length; i++) {
      const node = nodes[i];
      if (activeGenreFilter && node.parentGenre !== activeGenreFilter) continue;
      const { sx, sy } = projectNode(node);
      const dx = sx - mx;
      const dy = sy - my;
      const dSq = dx * dx + dy * dy;
      if (dSq < bestDistSq) {
        bestDistSq = dSq;
        best = node;
      }
    }
    return best;
  }

  function updateTooltip(node, clientX, clientY) {
    if (!node) {
      tooltipEl.hidden = true;
      return;
    }
    const trk = node.track;
    const titleText = trk.title || trk.file_name || tr('untitled', 'Untitled', 'Tanpa Judul');
    const artistRaw = trk.artist || tr('unknown_artist', 'Unknown Artist', 'Artis Tidak Diketahui');
    const tags = [trk.parent_genre, trk.genre, ...(Array.isArray(trk.mood) ? trk.mood.slice(0, 1) : []), trk.tempo].filter(Boolean).slice(0, 3);

    tooltipEl.innerHTML = `
      <div class="ss-atlas-tip-row">
        <div class="ss-atlas-tip-art">${renderCover(trk, 'sm')}</div>
        <div class="ss-atlas-tip-meta">
          <div class="ss-atlas-tip-title">${escapeHtml(titleText)}</div>
          <div class="ss-atlas-tip-artist">${escapeHtml(artistRaw)}</div>
          ${tags.length ? `<div class="ss-atlas-tip-tags">${tags.map(tg => `<span>${escapeHtml(tg)}</span>`).join('')}</div>` : ''}
        </div>
      </div>
      <div class="ss-atlas-tip-hint mono">${escapeHtml(tr('atlas_tip_hint', 'Click to play · Double-click for 25-track cluster', 'Klik untuk putar · Klik 2× untuk radio klaster 25 lagu'))}</div>
    `;
    tooltipEl.hidden = false;

    const wrapRect = wrapEl.getBoundingClientRect();
    const tipRect = tooltipEl.getBoundingClientRect();
    let left = clientX - wrapRect.left + 16;
    let top = clientY - wrapRect.top - tipRect.height / 2;

    if (left + tipRect.width + 12 > wrapRect.width) {
      left = clientX - wrapRect.left - tipRect.width - 16;
    }
    left = Math.max(12, Math.min(wrapRect.width - tipRect.width - 12, left));
    top = Math.max(58, Math.min(wrapRect.height - tipRect.height - 54, top));

    tooltipEl.style.left = `${Math.round(left)}px`;
    tooltipEl.style.top = `${Math.round(top)}px`;
  }

  function playClusterAround(anchorNx, anchorNy, label) {
    const pool = activeGenreFilter
      ? nodes.filter(n => n.parentGenre === activeGenreFilter)
      : nodes;
    const ranked = pool
      .map(n => {
        const c = nodeNormCoords(n);
        const dx = c.nx - anchorNx;
        const dy = c.ny - anchorNy;
        return { node: n, distSq: dx * dx + dy * dy };
      })
      .sort((a, b) => a.distSq - b.distSq)
      .slice(0, 25);

    const ids = ranked.map(item => item.node.track.id);
    if (ids.length === 0) return;
    store.emit('player:playList', {
      trackIds: ids,
      startIndex: 0,
      contextLabel: label
    });
    showToast(tr('atlas_cluster_playing', 'Playing {n} sonic neighbors', 'Memutar {n} lagu sonik terdekat', { n: ids.length }), 'ok');
  }

  function onPointerDown(e) {
    if (e.button !== 0) return;
    isDragging = true;
    dragMoved = false;
    dragStart = { x: e.clientX, y: e.clientY, camX: cam.x, camY: cam.y };
    canvas.setPointerCapture?.(e.pointerId);
    canvas.classList.add('is-grabbing');
  }

  function onPointerMove(e) {
    const rect = canvas.getBoundingClientRect();
    if (activeTilt3D) {
      tilt.targetX = ((e.clientX - rect.left) / Math.max(1, width) - 0.5) * 2;
      tilt.targetY = ((e.clientY - rect.top) / Math.max(1, height) - 0.5) * 2;
      ensureLoop();
    }

    if (isDragging) {
      const dx = e.clientX - dragStart.x;
      const dy = e.clientY - dragStart.y;
      if (Math.abs(dx) > 4 || Math.abs(dy) > 4) dragMoved = true;
      cam.x = dragStart.camX + dx;
      cam.y = dragStart.camY + dy;
      tooltipEl.hidden = true;
      draw();
      return;
    }

    const found = findNearestNode(e.clientX, e.clientY);
    if (found !== hoveredNode) {
      hoveredNode = found;
      canvas.style.cursor = found ? 'pointer' : 'grab';
      draw();
    }
    updateTooltip(found, e.clientX, e.clientY);
  }

  function onPointerUp(e) {
    if (!isDragging) return;
    isDragging = false;
    canvas.releasePointerCapture?.(e.pointerId);
    canvas.classList.remove('is-grabbing');

    if (!dragMoved) {
      const clicked = findNearestNode(e.clientX, e.clientY);
      if (clicked) {
        const ids = nodes.map(n => n.track.id);
        store.emit('player:playTrack', {
          trackId: clicked.track.id,
          queueIds: ids,
          startIndex: ids.indexOf(clicked.track.id),
          contextLabel: tr('explore_tab_atlas', 'Sonic Atlas', 'Peta Sonik')
        });
      }
    }
  }

  function onPointerLeave() {
    if (!isDragging) {
      hoveredNode = null;
      tooltipEl.hidden = true;
      draw();
    }
  }

  function onDblClick(e) {
    const clicked = findNearestNode(e.clientX, e.clientY);
    if (!clicked) return;
    const { nx, ny } = nodeNormCoords(clicked);
    const label = `${tr('atlas_cluster_prefix', 'Sonic Cluster', 'Klaster Sonik')}: ${clicked.track.title || clicked.track.file_name}`;
    playClusterAround(nx, ny, label);
  }

  function onWheel(e) {
    e.preventDefault();
    const rect = canvas.getBoundingClientRect();
    const mx = e.clientX - rect.left;
    const my = e.clientY - rect.top;
    const prevScale = cam.scale;
    const factor = e.deltaY < 0 ? 1.16 : 0.86;
    cam.scale = Math.max(0.65, Math.min(6, cam.scale * factor));
    const ratio = cam.scale / prevScale;
    cam.x = mx - width / 2 - (mx - width / 2 - cam.x) * ratio;
    cam.y = my - height / 2 - (my - height / 2 - cam.y) * ratio;
    draw();
  }

  function onWrapClick(e) {
    const axisBtn = e.target.closest('[data-atlas-axis]');
    if (axisBtn) {
      activeAxisMode = axisBtn.dataset.atlasAxis;
      wrapEl.querySelectorAll('[data-atlas-axis]').forEach(b => b.classList.toggle('is-active', b.dataset.atlasAxis === activeAxisMode));
      cam = { x: 0, y: 0, scale: 1 };
      draw();
      return;
    }

    const genreBtn = e.target.closest('[data-atlas-genre]');
    if (genreBtn) {
      const g = genreBtn.dataset.atlasGenre || '';
      activeGenreFilter = activeGenreFilter === g ? '' : g;
      wrapEl.querySelectorAll('[data-atlas-genre]').forEach(b => b.classList.toggle('is-active', (b.dataset.atlasGenre || '') === activeGenreFilter));
      draw();
      return;
    }

    const actBtn = e.target.closest('[data-atlas-action]');
    if (!actBtn) return;
    const act = actBtn.dataset.atlasAction;
    if (act === 'toggle-tilt') {
      activeTilt3D = !activeTilt3D;
      actBtn.classList.toggle('is-active', activeTilt3D);
      if (!activeTilt3D) { tilt.targetX = 0; tilt.targetY = 0; }
      ensureLoop();
    } else if (act === 'zoom-in') {
      cam.scale = Math.min(6, cam.scale * 1.25);
      draw();
    } else if (act === 'zoom-out') {
      cam.scale = Math.max(0.65, cam.scale / 1.25);
      draw();
    } else if (act === 'reset-view') {
      cam = { x: 0, y: 0, scale: 1 };
      activeGenreFilter = '';
      wrapEl.querySelectorAll('[data-atlas-genre]').forEach(b => b.classList.toggle('is-active', !b.dataset.atlasGenre));
      draw();
    } else if (act === 'play-cluster') {
      const curId = store.getState().player?.currentTrackId;
      const curNode = curId != null ? nodesById.get(Number(curId)) : null;
      if (curNode) {
        const c = nodeNormCoords(curNode);
        playClusterAround(c.nx, c.ny, `${tr('atlas_cluster_prefix', 'Sonic Cluster', 'Klaster Sonik')}: ${curNode.track.title || curNode.track.file_name}`);
      } else {
        // Compute normalized point at viewport center
        const padX = 56, padY = 58;
        const plotW = Math.max(200, width - padX * 2);
        const plotH = Math.max(200, height - padY * 2);
        const bx = (width / 2 - cam.x - width / 2) / cam.scale + width / 2;
        const by = (height / 2 - cam.y - height / 2) / cam.scale + height / 2;
        const nx = Math.max(0, Math.min(1, (bx - padX) / plotW));
        const ny = Math.max(0, Math.min(1, (by - padY) / plotH));
        playClusterAround(nx, ny, tr('explore_tab_atlas', 'Sonic Atlas Cluster', 'Klaster Peta Sonik'));
      }
    }
  }

  canvas.addEventListener('pointerdown', onPointerDown);
  canvas.addEventListener('pointermove', onPointerMove);
  canvas.addEventListener('pointerup', onPointerUp);
  canvas.addEventListener('pointerleave', onPointerLeave);
  canvas.addEventListener('dblclick', onDblClick);
  canvas.addEventListener('wheel', onWheel, { passive: false });
  wrapEl.addEventListener('click', onWrapClick);

  let ro = null;
  if (typeof ResizeObserver !== 'undefined') {
    ro = new ResizeObserver(() => resizeCanvas());
    ro.observe(wrapEl);
  }
  resizeCanvas();
  if (player?.isPlaying) ensureLoop();

  return {
    onPlaybackChange() {
      draw();
      if (needsContinuousLoop()) ensureLoop();
    },
    cleanup() {
      destroyed = true;
      if (animRaf != null) cancelAnimationFrame(animRaf);
      if (ro) ro.disconnect();
      canvas.removeEventListener('pointerdown', onPointerDown);
      canvas.removeEventListener('pointermove', onPointerMove);
      canvas.removeEventListener('pointerup', onPointerUp);
      canvas.removeEventListener('pointerleave', onPointerLeave);
      canvas.removeEventListener('dblclick', onDblClick);
      canvas.removeEventListener('wheel', onWheel);
      wrapEl.removeEventListener('click', onWrapClick);
    }
  };
}

// =========================================================================
// SUB-TAB 2: CONSTELLATIONS (Genres, Moods, Tempo Lanes, Eras & Years)
// =========================================================================
function mountConstellations(containerEl) {
  const { library } = store.getState();
  const allTracks = library.allTracks || [];

  // Aggregate Parent Genres + top sub-genres
  const genreMap = new Map();
  const moodMap = new Map();
  const decadeMap = new Map();
  const yearMap = new Map();

  for (const trk of allTracks) {
    if (trk.parent_genre) {
      if (!genreMap.has(trk.parent_genre)) {
        genreMap.set(trk.parent_genre, { name: trk.parent_genre, count: 0, subs: new Map(), tracks: [] });
      }
      const g = genreMap.get(trk.parent_genre);
      g.count++;
      g.tracks.push(trk);
      if (trk.genre && trk.genre !== trk.parent_genre) {
        g.subs.set(trk.genre, (g.subs.get(trk.genre) || 0) + 1);
      }
      if (trk.sub_genre) {
        g.subs.set(trk.sub_genre, (g.subs.get(trk.sub_genre) || 0) + 1);
      }
    }

    if (Array.isArray(trk.mood)) {
      for (const m of trk.mood) {
        if (!m) continue;
        moodMap.set(m, (moodMap.get(m) || 0) + 1);
      }
    }

    const dec = trk.decade || (trk.release_year ? `${Math.floor(trk.release_year / 10) * 10}s` : '');
    if (dec) decadeMap.set(dec, (decadeMap.get(dec) || 0) + 1);
    if (trk.release_year && trk.release_year > 1920) {
      yearMap.set(trk.release_year, (yearMap.get(trk.release_year) || 0) + 1);
    }
  }

  const parentGenres = [...genreMap.values()].sort((a, b) => b.count - a.count);
  const moods = [...moodMap.entries()].sort((a, b) => b[1] - a[1]).slice(0, 16);
  const decades = [...decadeMap.entries()].sort((a, b) => b[0].localeCompare(a[0]));
  const years = [...yearMap.entries()].sort((a, b) => b[0] - a[0]).slice(0, 12);

  // Strict matchTempo lanes so Fast never matches Very Fast
  const tempoLanes = [
    { key: 'Slow', title: tr('tempo_slow', 'Slow / Ambient', 'Lambat / Ambient'), hint: '< 95 BPM' },
    { key: 'Mid-tempo', title: tr('tempo_mid', 'Mid-tempo / Groove', 'Sedang / Groove'), hint: '95–120 BPM' },
    { key: 'Fast', title: tr('tempo_fast', 'Fast / Driving', 'Cepat / Energik'), hint: '120–145 BPM' },
    { key: 'Very Fast', title: tr('tempo_vfast', 'Very Fast / Peak', 'Sangat Cepat / Puncak'), hint: '145+ BPM' }
  ].map(lane => {
    const matched = allTracks.filter(trk => trk.tempo && matchTempo(trk.tempo, lane.key));
    return { ...lane, count: matched.length, trackIds: matched.map(tItem => tItem.id) };
  });

  containerEl.innerHTML = `
    <div class="ss-constellations">
      <!-- Parent Genres -->
      <section class="ss-section">
        <div class="ss-section-head">
          <h2 class="ss-section-title">${escapeHtml(tr('const_genres', 'Genre Constellations', 'Konstelasi Genre'))}</h2>
          <span class="ss-section-count mono">${parentGenres.length}</span>
        </div>
        ${parentGenres.length > 0 ? `
          <div class="ss-genre-grid">
            ${parentGenres.map(g => {
              const color = getGenreColor(g.name);
              const topSubs = [...g.subs.entries()].sort((a, b) => b[1] - a[1]).slice(0, 3).map(([s]) => s);
              return `
                <article class="ss-const-card" style="--card-tint:${color}" data-const-filter="parentGenre" data-const-val="${escapeHtml(g.name)}">
                  <div class="ss-const-card-top">
                    <span class="ss-const-dot" style="background:${color}"></span>
                    <span class="ss-const-count mono">${g.count}</span>
                    <button type="button" class="ss-const-play" data-const-play="parentGenre" data-const-val="${escapeHtml(g.name)}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(g.name)}">
                      ${getIcon('play')}
                    </button>
                  </div>
                  <h3 class="ss-const-title">${escapeHtml(g.name)}</h3>
                  ${topSubs.length ? `
                    <div class="ss-const-subs">
                      ${topSubs.map(sub => `<span class="ss-const-subchip" data-const-filter="genre" data-const-val="${escapeHtml(sub)}">${escapeHtml(sub)}</span>`).join('')}
                    </div>
                  ` : ''}
                </article>
              `;
            }).join('')}
          </div>
        ` : `<p class="ss-muted-note">${escapeHtml(tr('const_no_genres', 'No parent genres tagged yet. Tag tracks in Studio Mode to populate genre constellations.', 'Belum ada genre utama. Lakukan tag di Studio Mode untuk mengisi konstelasi genre.'))}</p>`}
      </section>

      <!-- Moods -->
      ${moods.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('const_moods', 'Mood & Atmosphere', 'Suasana & Atmosfer'))}</h2>
            <span class="ss-section-count mono">${moods.length}</span>
          </div>
          <div class="ss-mood-grid">
            ${moods.map(([mood, count]) => `
              <div class="ss-mood-tile" data-const-filter="mood" data-const-val="${escapeHtml(mood)}" role="button" tabindex="0">
                <div class="ss-mood-info">
                  <span class="ss-mood-name">${escapeHtml(mood)}</span>
                  <span class="ss-mood-count mono">${count}</span>
                </div>
                <button type="button" class="ss-mood-play" data-const-play="mood" data-const-val="${escapeHtml(mood)}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(mood)}">
                  ${getIcon('play')}
                </button>
              </div>
            `).join('')}
          </div>
        </section>
      ` : ''}

      <!-- Tempo Lanes -->
      <section class="ss-section">
        <div class="ss-section-head">
          <h2 class="ss-section-title">${escapeHtml(tr('const_tempo', 'Tempo & Pace Lanes', 'Jalur Tempo & Ritme'))}</h2>
        </div>
        <div class="ss-tempo-grid">
          ${tempoLanes.map((lane, idx) => `
            <article class="ss-tempo-card ${lane.count === 0 ? 'is-empty' : ''}" data-const-filter="tempo" data-const-val="${escapeHtml(lane.key)}">
              <div class="ss-tempo-bars" aria-hidden="true">
                ${Array.from({ length: 4 }, (_, b) => `<span class="${b <= idx ? 'is-lit' : ''}"></span>`).join('')}
              </div>
              <div class="ss-tempo-body">
                <h3 class="ss-tempo-title">${escapeHtml(lane.title)}</h3>
                <div class="ss-tempo-meta mono">${escapeHtml(lane.hint)} · ${lane.count} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
              </div>
              ${lane.count > 0 ? `
                <button type="button" class="ss-const-play" data-const-play="tempo" data-const-val="${escapeHtml(lane.key)}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(lane.title)}">
                  ${getIcon('play')}
                </button>
              ` : ''}
            </article>
          `).join('')}
        </div>
      </section>

      <!-- Decades & Release Years -->
      <section class="ss-section">
        <div class="ss-section-head">
          <h2 class="ss-section-title">${escapeHtml(tr('const_eras', 'Eras & Release Years', 'Era & Tahun Rilis'))}</h2>
        </div>
        <div class="ss-era-grid">
          ${decades.map(([dec, count]) => `
            <article class="ss-era-card" data-const-filter="decade" data-const-val="${escapeHtml(dec)}">
              <div class="ss-era-label">${escapeHtml(dec)}</div>
              <div class="ss-era-count mono">${count} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
              <button type="button" class="ss-const-play" data-const-play="decade" data-const-val="${escapeHtml(dec)}" aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(dec)}">
                ${getIcon('play')}
              </button>
            </article>
          `).join('')}
        </div>
        ${years.length > 1 ? `
          <div class="ss-year-strip">
            ${years.map(([yr, count]) => `
              <button type="button" class="ss-tag-pill" data-const-play="year" data-const-val="${yr}" title="${escapeHtml(tr('play_year', 'Play tracks from {y}', 'Putar lagu tahun {y}', { y: yr }))}">
                <span class="mono">${yr}</span>
                <span class="mono">${count}</span>
              </button>
            `).join('')}
          </div>
        ` : ''}
      </section>
    </div>
  `;

  function filterTracksBy(type, value) {
    if (type === 'parentGenre') return allTracks.filter(x => x.parent_genre === value);
    if (type === 'genre') return allTracks.filter(x => x.genre === value || x.sub_genre === value);
    if (type === 'mood') return allTracks.filter(x => Array.isArray(x.mood) && x.mood.includes(value));
    if (type === 'tempo') return allTracks.filter(x => x.tempo && matchTempo(x.tempo, value));
    if (type === 'decade') return allTracks.filter(x => (x.decade || (x.release_year ? `${Math.floor(x.release_year / 10) * 10}s` : '')) === value);
    if (type === 'year') return allTracks.filter(x => Number(x.release_year) === Number(value));
    return [];
  }

  function onClick(e) {
    const playBtn = e.target.closest('[data-const-play]');
    if (playBtn) {
      e.stopPropagation();
      const type = playBtn.dataset.constPlay;
      const val = playBtn.dataset.constVal;
      const list = filterTracksBy(type, val);
      if (list.length > 0) {
        store.emit('player:playList', {
          trackIds: list.map(x => x.id),
          startIndex: 0,
          contextLabel: String(val)
        });
      }
      return;
    }

    const filterEl = e.target.closest('[data-const-filter]');
    if (filterEl) {
      e.stopPropagation();
      const field = filterEl.dataset.constFilter;
      const val = filterEl.dataset.constVal;
      const lf = store.getState().listenFilters || {};
      const next = {
        ...lf,
        libraryTab: 'tracks',
        search: '',
        parentGenre: '',
        genre: '',
        subGenre: '',
        mood: '',
        tempo: '',
        decade: '',
        likedOnly: false
      };
      next[field] = val;
      store.setState({ listenFilters: next });
      navigate('library', { tab: 'tracks' });
    }
  }

  containerEl.addEventListener('click', onClick);
  return {
    cleanup() {
      containerEl.removeEventListener('click', onClick);
    }
  };
}

// =========================================================================
// SUB-TAB 3: INSTANT VIBE & RADIO GENERATOR
// =========================================================================
function mountVibeGenerator(containerEl) {
  const { library, player } = store.getState();
  const allTracks = library.allTracks || [];
  const tracksById = library.tracksById || new Map();

  const moodSet = new Map();
  const genreSet = new Map();
  const decadeSet = new Map();
  for (const trk of allTracks) {
    if (trk.parent_genre) genreSet.set(trk.parent_genre, (genreSet.get(trk.parent_genre) || 0) + 1);
    if (Array.isArray(trk.mood)) {
      trk.mood.forEach(m => { if (m) moodSet.set(m, (moodSet.get(m) || 0) + 1); });
    }
    const dec = trk.decade || (trk.release_year ? `${Math.floor(trk.release_year / 10) * 10}s` : '');
    if (dec) decadeSet.set(dec, (decadeSet.get(dec) || 0) + 1);
  }

  const topMoods = [...moodSet.entries()].sort((a, b) => b[1] - a[1]).slice(0, 12).map(([m]) => m);
  const topGenres = [...genreSet.entries()].sort((a, b) => b[1] - a[1]).map(([g]) => g);
  const decades = [...decadeSet.entries()].sort((a, b) => b[0].localeCompare(a[0])).map(([d]) => d);

  // Quick seed suggestions (current playing, liked, top tracks)
  const quickSeeds = [];
  const seenSeed = new Set();
  const addSeed = (trk) => {
    if (trk && !seenSeed.has(trk.id) && quickSeeds.length < 4) {
      seenSeed.add(trk.id);
      quickSeeds.push(trk);
    }
  };
  if (player?.currentTrackId != null) addSeed(tracksById.get(Number(player.currentTrackId)));
  allTracks.filter(x => Number(x.is_liked) === 1).slice(0, 2).forEach(addSeed);
  for (let i = 0; i < allTracks.length && quickSeeds.length < 4; i += Math.max(1, Math.floor(allTracks.length / 6))) {
    addSeed(allTracks[i]);
  }

  let tlHandle = null;

  containerEl.innerHTML = `
    <div class="ss-vibe-workbench">
      <section class="ss-vibe-deck">
        <div class="ss-vibe-group">
          <label class="ss-field-label" for="ssVibeSeedInput">${escapeHtml(tr('vibe_seed_label', 'Seed Track (Optional)', 'Lagu Awal (Opsional)'))}</label>
          <div class="ss-vibe-seed-wrap">
            <input type="text" id="ssVibeSeedInput" class="ss-input" autocomplete="off"
                   placeholder="${escapeHtml(tr('vibe_seed_ph', 'Search any track or artist to seed radio...', 'Cari lagu atau artis untuk memulai radio...'))}">
            <div class="ss-vibe-seed-results" id="ssVibeSeedResults" hidden></div>
          </div>
          <div class="ss-vibe-selected-seed" id="ssVibeSelectedSeed"></div>
          ${quickSeeds.length > 0 ? `
            <div class="ss-vibe-quick-seeds">
              <span class="ss-vibe-hint">${escapeHtml(tr('vibe_quick_seeds', 'Quick seeds:', 'Pilihan cepat:'))}</span>
              ${quickSeeds.map(s => `
                <button type="button" class="ss-tag-pill" data-vibe-seed="${s.id}" title="${escapeHtml(s.artist || '')}">
                  ${escapeHtml(s.title || s.file_name)}
                </button>
              `).join('')}
            </div>
          ` : ''}
        </div>

        ${topMoods.length > 0 ? `
          <div class="ss-vibe-group">
            <span class="ss-field-label">${escapeHtml(tr('vibe_moods_label', 'Mood Dials', 'Pilihan Mood'))}</span>
            <div class="ss-chip-wrap" id="ssVibeMoods">
              ${topMoods.map(m => `
                <button type="button" class="ss-pill ${vibeState.selectedMoods.has(m) ? 'is-active' : ''}" data-vibe-mood="${escapeHtml(m)}">${escapeHtml(m)}</button>
              `).join('')}
            </div>
          </div>
        ` : ''}

        <div class="ss-vibe-row-2">
          <div class="ss-vibe-group">
            <label class="ss-field-label" for="ssVibeGenreSelect">${escapeHtml(tr('vibe_genre_label', 'Genre', 'Genre'))}</label>
            <select id="ssVibeGenreSelect" class="ss-select">
              <option value="">${escapeHtml(tr('any_genre', 'Any Genre', 'Semua Genre'))}</option>
              ${topGenres.map(g => `<option value="${escapeHtml(g)}" ${vibeState.parentGenre === g ? 'selected' : ''}>${escapeHtml(g)}</option>`).join('')}
            </select>
          </div>
          <div class="ss-vibe-group">
            <label class="ss-field-label" for="ssVibeDecadeSelect">${escapeHtml(tr('vibe_decade_label', 'Era', 'Era'))}</label>
            <select id="ssVibeDecadeSelect" class="ss-select">
              <option value="">${escapeHtml(tr('any_era', 'Any Era', 'Semua Era'))}</option>
              ${decades.map(d => `<option value="${escapeHtml(d)}" ${vibeState.decade === d ? 'selected' : ''}>${escapeHtml(d)}</option>`).join('')}
            </select>
          </div>
        </div>

        <div class="ss-vibe-group">
          <span class="ss-field-label">${escapeHtml(tr('vibe_tempo_label', 'Energy / Tempo', 'Energi / Tempo'))}</span>
          <div class="ss-pill-group" id="ssVibeTempo">
            ${['', 'Slow', 'Mid-tempo', 'Fast', 'Very Fast'].map(tp => `
              <button type="button" class="ss-pill ${vibeState.tempo === tp ? 'is-active' : ''}" data-vibe-tempo="${escapeHtml(tp)}">
                ${escapeHtml(tp || tr('any', 'Any', 'Semua'))}
              </button>
            `).join('')}
          </div>
        </div>

        <div class="ss-vibe-row-2">
          <div class="ss-vibe-group">
            <span class="ss-field-label">${escapeHtml(tr('vibe_match_mode', 'Match Mode', 'Mode Kecocokan'))}</span>
            <div class="ss-pill-group" id="ssVibeMatchMode">
              ${[
                ['cohesive', tr('vibe_mode_cohesive', 'Cohesive', 'Cohesive')],
                ['balanced', tr('vibe_mode_balanced', 'Balanced', 'Balanced')],
                ['cross-genre', tr('vibe_mode_cross', 'Cross-Genre', 'Cross-Genre')]
              ].map(([val, lbl]) => `
                <button type="button" class="ss-pill ${vibeState.matchMode === val ? 'is-active' : ''}" data-vibe-mode="${escapeHtml(val)}">${escapeHtml(lbl)}</button>
              `).join('')}
            </div>
          </div>
          <div class="ss-vibe-group">
            <span class="ss-field-label">${escapeHtml(tr('vibe_era_rule', 'Era Rule', 'Aturan Era'))}</span>
            <div class="ss-pill-group" id="ssVibeEraRule">
              ${[
                ['auto', tr('vibe_era_auto', 'Auto (Smart)', 'Auto (Smart)')],
                ['strict', tr('vibe_era_strict', 'Strict', 'Strict')],
                ['all', tr('vibe_era_all', 'All Eras', 'All Eras')]
              ].map(([val, lbl]) => `
                <button type="button" class="ss-pill ${vibeState.eraRule === val ? 'is-active' : ''}" data-vibe-era="${escapeHtml(val)}">${escapeHtml(lbl)}</button>
              `).join('')}
            </div>
          </div>
        </div>

        <label class="ss-check-row">
          <input type="checkbox" id="ssVibeLikedBoost" ${vibeState.boostLiked ? 'checked' : ''}>
          <span>${escapeHtml(tr('vibe_liked_boost', 'Boost liked & favorite tracks in mix', 'Prioritaskan lagu yang disukai dalam campuran'))}</span>
        </label>

        <div class="ss-vibe-actions">
          <button type="button" class="ss-btn ss-btn--primary" data-vibe-action="generate">
            ${getIcon('radio')}
            <span>${escapeHtml(tr('vibe_generate_btn', 'Generate 30-Track Radio', 'Buat Radio 30 Lagu'))}</span>
          </button>
          <button type="button" class="ss-btn ss-btn--ghost" data-vibe-action="reset">
            ${escapeHtml(tr('reset', 'Reset', 'Reset'))}
          </button>
        </div>
      </section>

      <section class="ss-vibe-output" id="ssVibeOutput"></section>
    </div>
  `;

  const seedInput = containerEl.querySelector('#ssVibeSeedInput');
  const seedResultsEl = containerEl.querySelector('#ssVibeSeedResults');
  const selectedSeedEl = containerEl.querySelector('#ssVibeSelectedSeed');
  const outputEl = containerEl.querySelector('#ssVibeOutput');

  function renderSelectedSeed() {
    const trk = vibeState.seedTrackId != null ? tracksById.get(Number(vibeState.seedTrackId)) : null;
    if (!trk) {
      selectedSeedEl.innerHTML = '';
      return;
    }
    selectedSeedEl.innerHTML = `
      <div class="ss-seed-pill">
        <div class="ss-seed-pill-art">${renderCover(trk, 'xs')}</div>
        <div class="ss-seed-pill-meta">
          <div class="ss-seed-pill-title">${escapeHtml(trk.title || trk.file_name)}</div>
          <div class="ss-seed-pill-artist">${escapeHtml(trk.artist || '')}</div>
        </div>
        <button type="button" class="ss-icon-btn" data-vibe-action="clear-seed" aria-label="${escapeHtml(tr('clear', 'Clear', 'Hapus'))}">${getIcon('x')}</button>
      </div>
    `;
  }

  function renderGeneratedOutput() {
    if (tlHandle) { tlHandle.destroy(); tlHandle = null; }
    const list = vibeState.generatedTracks || [];
    if (list.length === 0) {
      outputEl.innerHTML = `
        <div class="ss-empty-state ss-empty-state--compact">
          <div class="ss-empty-icon">${getIcon('radio')}</div>
          <h3 class="ss-empty-title">${escapeHtml(tr('vibe_ready_title', 'Dial in a Vibe or Pick a Seed', 'Atur Vibe atau Pilih Lagu Awal'))}</h3>
          <p class="ss-empty-desc">${escapeHtml(tr('vibe_ready_desc', 'Combine a seed song, moods, tempo, and era to synthesize a 30-track listening station.', 'Kombinasikan lagu awal, mood, tempo, dan era untuk menghasilkan stasiun 30 lagu.'))}</p>
        </div>
      `;
      return;
    }
    const totalDur = list.reduce((a, b) => a + (Number(b.duration) || 0), 0);
    outputEl.innerHTML = `
      <div class="ss-vibe-out-head">
        <div>
          <h3 class="ss-vibe-out-title">${escapeHtml(vibeState.generatedName || tr('vibe_station', 'Custom Vibe Radio', 'Radio Vibe Kustom'))}</h3>
          <div class="ss-vibe-out-meta mono">${list.length} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))} · ${escapeHtml(formatDurationLong(totalDur))}</div>
        </div>
        <div class="ss-vibe-out-btns">
          <button type="button" class="ss-btn ss-btn--primary ss-btn--sm" data-vibe-action="play-output">
            ${getIcon('play')}<span>${escapeHtml(tr('play_radio', 'Play Radio', 'Putar Radio'))}</span>
          </button>
          <button type="button" class="ss-btn ss-btn--glass ss-btn--sm" data-vibe-action="save-output">
            ${getIcon('save')}<span>${escapeHtml(tr('save_playlist', 'Save as Playlist', 'Simpan Playlist'))}</span>
          </button>
        </div>
      </div>
      <div class="ss-vibe-out-list" id="ssVibeOutList"></div>
    `;
    const listEl = outputEl.querySelector('#ssVibeOutList');
    tlHandle = createTracklist(listEl, {
      tracks: list,
      contextLabel: vibeState.generatedName || 'Vibe Radio',
      showScore: true,
      hideAlbum: true
    });
  }

  async function generateRadio() {
    const mode = vibeState.matchMode || 'cohesive';
    const era = vibeState.eraRule || 'auto';
    if (vibeState.seedTrackId != null && vibeState.selectedMoods.size === 0 && !vibeState.parentGenre && !vibeState.tempo && !vibeState.decade) {
      // Use backend Fase 3 Radio engine directly with match mode & era decay
      try {
        const res = await api.getRadio(vibeState.seedTrackId, { limit: 30, mode, era });
        vibeState.generatedName = res?.name || tr('song_radio', 'Song Radio', 'Song Radio');
        vibeState.generatedTracks = res?.tracks || [];
        renderGeneratedOutput();
        return;
      } catch (_) {
        // Fall back to client parity scorer below
      }
    }

    const seed = vibeState.seedTrackId != null ? tracksById.get(Number(vibeState.seedTrackId)) : null;
    const seedStyles = seed ? clientCollectStyles(seed) : new Set();
    const seedMoods = seed && Array.isArray(seed.mood) ? new Set(seed.mood.map(m => String(m).toLowerCase())) : new Set();
    const seedDescTags = seed ? clientDescriptorTags(seed) : new Set();
    const seedHighConf = seed ? ['analyzed', 'saved'].includes(String(seed.status || '').toLowerCase()) : true;
    const seedArtist = seed ? getArtistInfo(seed).primary.toLowerCase() : '';
    const seedTau = seed ? clientEraHalfLife(seed.parent_genre) : 14.0;
    const eraWeight = era === 'all' ? 0.0 : (era === 'strict' ? 3.0 : (seedTau <= 12 ? 2.4 : (seedTau <= 16 ? 1.5 : 0.7)));

    const tier0 = [];
    const tier1 = [];
    const tier2 = [];
    for (const trk of allTracks) {
      if (seed && trk.id === seed.id) continue;
      let score = 0;
      let aff = 1.0;

      if (seed) {
        aff = clientFamilyAffinity(seed.parent_genre, trk.parent_genre);
        const cStyles = clientCollectStyles(trk);
        let styleHits = 0;
        cStyles.forEach(s => { if (seedStyles.has(s)) styleHits++; });
        styleHits = Math.min(3, styleHits);

        const cMoods = Array.isArray(trk.mood) ? trk.mood : [];
        let moodHits = 0;
        cMoods.forEach(m => { if (seedMoods.has(String(m).toLowerCase())) moodHits++; });

        const cDesc = clientDescriptorTags(trk);
        let tagHits = 0;
        cDesc.forEach(tg => { if (seedDescTags.has(tg)) tagHits++; });
        tagHits = Math.min(5, tagHits);

        const tSim = clientTempoSim(seed.tempo, trk.tempo);
        const eScore = clientEraScore(seed, trk, era);
        const cHighConf = ['analyzed', 'saved'].includes(String(trk.status || '').toLowerCase());
        const moodConf = (seedHighConf && cHighConf) ? 1.0 : ((!seedHighConf && !cHighConf) ? 0.35 : 0.55);
        const cArt = getArtistInfo(trk).primary.toLowerCase();
        const sameArt = seedArtist && seedArtist !== 'unknown artist' && cArt === seedArtist ? 1.0 : 0.0;

        if (mode === 'cross-genre') {
          const xgConf = (seedHighConf && cHighConf) ? 1.0 : 0.65;
          const diffFam = seed.parent_genre && trk.parent_genre && seed.parent_genre.toLowerCase() !== trk.parent_genre.toLowerCase();
          const bridge = diffFam && moodHits >= 1 && tSim >= 0.35 ? 1.1 : 0.0;
          score += aff * 0.5 + styleHits * 1.2 + moodHits * (3.2 * xgConf) + tagHits * 1.6 + tSim * 2.0 + eScore * (eraWeight * 0.7) + bridge + sameArt * 0.4;
        } else if (mode === 'balanced') {
          score += aff * 2.4 + styleHits * 2.6 + moodHits * (2.0 * moodConf) + tagHits * 0.8 + tSim * 1.2 + eScore * eraWeight + sameArt * 0.85;
        } else {
          score += aff * 3.2 + styleHits * 3.0 + moodHits * (1.8 * moodConf) + tagHits * 0.7 + tSim * 1.1 + eScore * eraWeight + sameArt;
        }
      } else {
        score += 2.0;
      }

      if (vibeState.parentGenre) {
        const gAff = clientFamilyAffinity(vibeState.parentGenre, trk.parent_genre);
        score += gAff >= 1.0 ? 4.0 : (gAff >= 0.6 ? 1.5 : -2.5);
      }
      if (vibeState.selectedMoods.size > 0) {
        const moods = Array.isArray(trk.mood) ? trk.mood : [];
        let hits = 0;
        moods.forEach(m => { if (vibeState.selectedMoods.has(m)) hits++; });
        if (hits > 0) score += hits * 3.0;
        else score -= 2.2;
      }
      if (vibeState.tempo) {
        if (trk.tempo && matchTempo(trk.tempo, vibeState.tempo)) score += 2.8;
        else score -= 1.8;
      }
      if (vibeState.decade) {
        const dec = trk.decade || (trk.release_year ? `${Math.floor(trk.release_year / 10) * 10}s` : '');
        if (dec === vibeState.decade) score += 2.4;
        else score -= 1.6;
      }
      if (vibeState.boostLiked && Number(trk.is_liked) === 1) score += 0.6;
      if (Number(trk.play_count) > 0) score += 0.15;

      if (score <= 0) continue;

      const entry = {
        ...trk,
        radio_score: Math.round(score * 100) / 100
      };
      const gateAff = vibeState.parentGenre
        ? clientFamilyAffinity(vibeState.parentGenre, trk.parent_genre)
        : aff;
      if ((!seed && !vibeState.parentGenre) || mode === 'cross-genre') {
        tier0.push(entry);
      } else if (mode === 'balanced') {
        if (gateAff >= 0.40) tier0.push(entry);
        else tier1.push(entry);
      } else {
        if (gateAff >= 0.60) tier0.push(entry);
        else if (gateAff >= 0.40) tier1.push(entry);
        else tier2.push(entry);
      }
    }

    const byScore = (a, b) => b.radio_score - a.radio_score;
    tier0.sort(byScore);
    tier1.sort(byScore);
    tier2.sort(byScore);

    let poolList = [...tier0];
    if (poolList.length < 30) poolList = poolList.concat(tier1);
    if (poolList.length < 30) poolList = poolList.concat(tier2);

    // Artist-diversity spacing: NO consecutive same artist & cap 3 per artist total
    const picked = [];
    const artistCounts = new Map();
    let lastArtist = seed ? seedArtist : '';
    if (seed) {
      picked.push({ ...seed });
      if (seedArtist) artistCounts.set(seedArtist, 1);
    }

    const limit = seed ? 31 : 30;
    while (picked.length < limit && poolList.length > 0) {
      const scanWin = Math.min(poolList.length, 80);
      let idx = -1;
      for (let i = 0; i < scanWin; i++) {
        const art = getArtistInfo(poolList[i]).primary.toLowerCase();
        const cnt = artistCounts.get(art) || 0;
        if (cnt < 3 && art !== lastArtist) { idx = i; break; }
      }
      if (idx === -1) {
        for (let i = 0; i < scanWin; i++) {
          const art = getArtistInfo(poolList[i]).primary.toLowerCase();
          if ((artistCounts.get(art) || 0) < 3) { idx = i; break; }
        }
      }
      if (idx === -1) {
        idx = poolList.slice(0, scanWin).findIndex(it => getArtistInfo(it).primary.toLowerCase() !== lastArtist);
        if (idx === -1) idx = 0;
      }
      const [item] = poolList.splice(idx, 1);
      const art = getArtistInfo(item).primary.toLowerCase();
      artistCounts.set(art, (artistCounts.get(art) || 0) + 1);
      lastArtist = art;
      picked.push(item);
    }

    const parts = [];
    if (seed) parts.push(`${seed.title || seed.file_name} Radio`);
    if (vibeState.selectedMoods.size > 0) parts.push([...vibeState.selectedMoods].slice(0, 2).join(' & '));
    if (vibeState.parentGenre) parts.push(vibeState.parentGenre);
    if (vibeState.tempo) parts.push(vibeState.tempo);
    if (vibeState.decade) parts.push(vibeState.decade);
    parts.push(mode === 'cross-genre' ? 'Cross-Genre' : (mode === 'balanced' ? 'Balanced' : 'Cohesive'));
    vibeState.generatedName = parts.length ? parts.join(' · ') : tr('vibe_station', 'Custom Vibe Radio', 'Radio Vibe Kustom');
    vibeState.generatedTracks = picked;
    renderGeneratedOutput();
  }

  function onSeedInput() {
    const q = seedInput.value.trim().toLowerCase();
    if (!q) {
      seedResultsEl.hidden = true;
      return;
    }
    const matches = allTracks
      .filter(x => (x.title || '').toLowerCase().includes(q) || (x.artist || '').toLowerCase().includes(q))
      .slice(0, 7);
    if (matches.length === 0) {
      seedResultsEl.hidden = true;
      return;
    }
    seedResultsEl.innerHTML = matches.map(m => `
      <button type="button" class="ss-vibe-seed-opt" data-vibe-seed="${m.id}">
        <span class="ss-vibe-seed-opt-title">${escapeHtml(m.title || m.file_name)}</span>
        <span class="ss-vibe-seed-opt-artist">${escapeHtml(m.artist || '')}</span>
      </button>
    `).join('');
    seedResultsEl.hidden = false;
  }

  async function onClick(e) {
    const seedBtn = e.target.closest('[data-vibe-seed]');
    if (seedBtn) {
      vibeState.seedTrackId = Number(seedBtn.dataset.vibeSeed);
      seedInput.value = '';
      seedResultsEl.hidden = true;
      renderSelectedSeed();
      return;
    }

    const moodBtn = e.target.closest('[data-vibe-mood]');
    if (moodBtn) {
      const m = moodBtn.dataset.vibeMood;
      if (vibeState.selectedMoods.has(m)) vibeState.selectedMoods.delete(m);
      else vibeState.selectedMoods.add(m);
      moodBtn.classList.toggle('is-active', vibeState.selectedMoods.has(m));
      return;
    }

    const tempoBtn = e.target.closest('[data-vibe-tempo]');
    if (tempoBtn) {
      vibeState.tempo = tempoBtn.dataset.vibeTempo || '';
      containerEl.querySelectorAll('[data-vibe-tempo]').forEach(b => b.classList.toggle('is-active', (b.dataset.vibeTempo || '') === vibeState.tempo));
      return;
    }

    const modeBtn = e.target.closest('[data-vibe-mode]');
    if (modeBtn) {
      vibeState.matchMode = modeBtn.dataset.vibeMode || 'cohesive';
      containerEl.querySelectorAll('[data-vibe-mode]').forEach(b => b.classList.toggle('is-active', b.dataset.vibeMode === vibeState.matchMode));
      return;
    }

    const eraBtn = e.target.closest('[data-vibe-era]');
    if (eraBtn) {
      vibeState.eraRule = eraBtn.dataset.vibeEra || 'auto';
      containerEl.querySelectorAll('[data-vibe-era]').forEach(b => b.classList.toggle('is-active', b.dataset.vibeEra === vibeState.eraRule));
      return;
    }

    const actBtn = e.target.closest('[data-vibe-action]');
    if (!actBtn) return;
    const act = actBtn.dataset.vibeAction;

    if (act === 'clear-seed') {
      vibeState.seedTrackId = null;
      renderSelectedSeed();
    } else if (act === 'generate') {
      await generateRadio();
    } else if (act === 'reset') {
      vibeState.seedTrackId = null;
      vibeState.selectedMoods.clear();
      vibeState.tempo = '';
      vibeState.parentGenre = '';
      vibeState.decade = '';
      vibeState.matchMode = 'cohesive';
      vibeState.eraRule = 'auto';
      vibeState.boostLiked = true;
      vibeState.generatedTracks = [];
      vibeState.generatedName = '';
      containerEl.querySelectorAll('[data-vibe-mood]').forEach(b => b.classList.remove('is-active'));
      containerEl.querySelectorAll('[data-vibe-tempo]').forEach(b => b.classList.toggle('is-active', !b.dataset.vibeTempo));
      containerEl.querySelectorAll('[data-vibe-mode]').forEach(b => b.classList.toggle('is-active', b.dataset.vibeMode === 'cohesive'));
      containerEl.querySelectorAll('[data-vibe-era]').forEach(b => b.classList.toggle('is-active', b.dataset.vibeEra === 'auto'));
      const gSel = containerEl.querySelector('#ssVibeGenreSelect');
      const dSel = containerEl.querySelector('#ssVibeDecadeSelect');
      const lChk = containerEl.querySelector('#ssVibeLikedBoost');
      if (gSel) gSel.value = '';
      if (dSel) dSel.value = '';
      if (lChk) lChk.checked = true;
      renderSelectedSeed();
      renderGeneratedOutput();
    } else if (act === 'play-output') {
      const ids = vibeState.generatedTracks.map(x => x.id);
      if (ids.length > 0) {
        store.emit('player:playList', {
          trackIds: ids,
          startIndex: 0,
          contextLabel: vibeState.generatedName || 'Vibe Radio'
        });
      }
    } else if (act === 'save-output') {
      const ids = vibeState.generatedTracks.map(x => x.id);
      if (ids.length === 0) return;
      try {
        const created = await api.createPlaylist(
          vibeState.generatedName || 'Vibe Radio',
          tr('vibe_saved_desc', 'Generated with SoundScope Vibe Radio', 'Dibuat otomatis dari Radio Vibe SoundScope')
        );
        const newId = created?.id ?? created?.playlist?.id;
        if (newId != null) {
          await api.addPlaylistTracks(newId, ids);
          showToast(tr('toast_playlist_saved', 'Saved as playlist', 'Disimpan sebagai playlist'), 'ok');
          store.emit('library:refresh', { playlistsOnly: true });
          navigate('playlist', { id: newId });
        }
      } catch (err) {
        showToast(err?.message || tr('toast_error', 'Could not save playlist', 'Gagal menyimpan playlist'), 'error');
      }
    }
  }

  function onChange(e) {
    if (e.target.id === 'ssVibeGenreSelect') vibeState.parentGenre = e.target.value;
    else if (e.target.id === 'ssVibeDecadeSelect') vibeState.decade = e.target.value;
    else if (e.target.id === 'ssVibeLikedBoost') vibeState.boostLiked = e.target.checked;
  }

  seedInput.addEventListener('input', onSeedInput);
  containerEl.addEventListener('click', onClick);
  containerEl.addEventListener('change', onChange);

  renderSelectedSeed();
  renderGeneratedOutput();

  return {
    onPlaybackChange(nextPlayer) {
      tlHandle?.updatePlayingState(nextPlayer?.currentTrackId, nextPlayer?.isPlaying);
    },
    cleanup() {
      if (tlHandle) tlHandle.destroy();
      seedInput.removeEventListener('input', onSeedInput);
      containerEl.removeEventListener('click', onClick);
      containerEl.removeEventListener('change', onChange);
    }
  };
}
