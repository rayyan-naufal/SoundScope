// SoundScope v3 — Listening Home / For You View
// Editorial hero, Quick Resume 3x2 grid, Smart Mixes w/ 2x2 art mosaics,
// Recently Played rail, Top Artists spotlight, and Library Pulse footer.

import { store, navigate, setMode } from '../state.js';
import { escapeHtml, formatDurationLong, formatRelativeTime, renderCover, ICONS } from '../utils.js';
import { t, getLanguage } from '../i18n.js';
import { getArtistInfo } from '../ui/tracklist.js';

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

function getGreeting() {
  const hr = new Date().getHours();
  if (hr >= 5 && hr < 12) return tr('home_greeting_morning', 'Good Morning', 'Selamat Pagi');
  if (hr >= 12 && hr < 17) return tr('home_greeting_afternoon', 'Good Afternoon', 'Selamat Siang');
  if (hr >= 17 && hr < 22) return tr('home_greeting_evening', 'Good Evening', 'Selamat Malam');
  return tr('home_greeting_night', 'Late Night Session', 'Sesi Larut Malam');
}

export function flattenSmartMixes(smartMixes) {
  if (!smartMixes) return [];
  if (Array.isArray(smartMixes.all_mixes) && smartMixes.all_mixes.length > 0) {
    return smartMixes.all_mixes;
  }
  const combined = [];
  const buckets = [
    ['style', smartMixes.style_mixes],
    ['mood', smartMixes.mood_mixes],
    ['decade', smartMixes.decade_mixes],
    ['special', smartMixes.special_mixes]
  ];
  const seen = new Set();
  for (const [cat, list] of buckets) {
    if (!Array.isArray(list)) continue;
    for (const item of list) {
      if (!item || seen.has(item.id)) continue;
      seen.add(item.id);
      combined.push({ ...item, category: item.category || cat });
    }
  }
  return combined;
}

function getCoverDedupKey(trk) {
  if (!trk) return '';
  if (trk.cover_v) return `cv:${String(trk.cover_v).toLowerCase()}`;
  const album = (trk.album || '').trim().toLowerCase();
  if (album) return `al:${album}`;
  const artist = getArtistInfo(trk).primary.trim().toLowerCase();
  return artist ? `ar:${artist}` : `id:${trk.id}`;
}

export function resolveMixPreviewTracks(mix, tracksById, allTracks = []) {
  const result = [];
  const seenIds = new Set();
  const seenKeys = new Set();
  const seenAlbums = new Set();

  const hydrate = (trkOrId) => {
    if (trkOrId == null) return null;
    const id = typeof trkOrId === 'object' ? trkOrId.id : trkOrId;
    const full = tracksById instanceof Map && id != null
      ? tracksById.get(Number(id))
      : allTracks.find(x => Number(x.id) === Number(id));
    if (full) return full;
    return typeof trkOrId === 'object' ? trkOrId : null;
  };

  const pushCandidate = (trkOrId) => {
    if (result.length >= 4) return;
    const trk = hydrate(trkOrId);
    if (!trk || seenIds.has(Number(trk.id))) return;
    if (Number(trk.has_cover) !== 1) return;

    const dedupKey = getCoverDedupKey(trk);
    const albumKey = (trk.album || '').trim().toLowerCase();
    if (dedupKey && seenKeys.has(dedupKey)) return;
    if (albumKey && seenAlbums.has(albumKey)) return;

    seenIds.add(Number(trk.id));
    if (dedupKey) seenKeys.add(dedupKey);
    if (albumKey) seenAlbums.add(albumKey);
    result.push(trk);
  };

  if (Array.isArray(mix?.preview_tracks)) {
    mix.preview_tracks.forEach(pushCandidate);
  }
  if (result.length < 4 && Array.isArray(mix?.tracks)) {
    mix.tracks.forEach(pushCandidate);
  }
  if (result.length < 4 && Array.isArray(mix?.track_ids)) {
    for (const id of mix.track_ids) {
      pushCandidate(id);
      if (result.length >= 4) break;
    }
  }
  return result;
}

/**
 * Shared 2x2 Album-Art Mosaic Sleeve renderer (used in Home, Mixes, and Playlists).
 * Deduplicates by cover/album so quad mosaics always display 4 distinct sleeves
 * (falling back cleanly to a single full sleeve when < 4 distinct covers exist).
 */
export function buildCoverMosaicHtml(tracks = [], fallbackLabel = '', gradient = null) {
  const distinct = [];
  const seenKeys = new Set();
  const seenAlbums = new Set();

  for (const tItem of (tracks || [])) {
    if (!tItem || Number(tItem.has_cover) !== 1) continue;
    const key = getCoverDedupKey(tItem);
    const album = (tItem.album || '').trim().toLowerCase();
    if ((key && seenKeys.has(key)) || (album && seenAlbums.has(album))) continue;
    if (key) seenKeys.add(key);
    if (album) seenAlbums.add(album);
    distinct.push(tItem);
    if (distinct.length >= 4) break;
  }

  if (distinct.length >= 4) {
    return `
      <div class="ss-mosaic ss-mosaic--quad">
        ${distinct.map(trk => `<div class="ss-mosaic-tile">${renderCover(trk, 'full')}</div>`).join('')}
      </div>
    `;
  }
  if (distinct.length >= 1) {
    return `<div class="ss-mosaic ss-mosaic--single">${renderCover(distinct[0], 'full')}</div>`;
  }

  const initials = (fallbackLabel || 'SS').slice(0, 2).toUpperCase();
  const bgStyle = Array.isArray(gradient) && gradient.length >= 2
    ? `background: linear-gradient(135deg, ${escapeHtml(gradient[0])}, ${escapeHtml(gradient[1])});`
    : '';
  return `
    <div class="ss-mosaic ss-mosaic--fallback" style="${bgStyle}">
      <span class="ss-mosaic-disc">${getIcon('disc')}</span>
      <span class="ss-mosaic-mono mono">${escapeHtml(initials)}</span>
    </div>
  `;
}

function cleanMixSubtitle(raw) {
  if (!raw) return '';
  return String(raw)
    .replace(/\s*[•·\-|]\s*\d+\s*(?:tracks?|songs?|lagu)\b/gi, '')
    .replace(/^\d+\s*(?:tracks?|songs?|lagu)\s*$/gi, '')
    .trim();
}

export function buildMixCardHtml(mix, tracksById, allTracks = []) {
  const previews = resolveMixPreviewTracks(mix, tracksById, allTracks);
  const count = mix.track_count ?? mix.track_ids?.length ?? mix.tracks?.length ?? 0;
  const badgeLabel = mix.badge || mix.category || 'Mix';
  const cleanedSub = cleanMixSubtitle(mix.subtitle) || cleanMixSubtitle(mix.description);

  return `
    <article class="ss-card ss-mix-card" data-action="open-mix" data-mix-id="${escapeHtml(mix.id)}">
      <div class="ss-card-media">
        ${buildCoverMosaicHtml(previews, mix.name, mix.gradient)}
        <span class="ss-card-eyebrow">${escapeHtml(badgeLabel)}</span>
        <button type="button"
                class="ss-card-play"
                data-action="play-mix"
                data-mix-id="${escapeHtml(mix.id)}"
                aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(mix.name)}">
          ${getIcon('play')}
        </button>
      </div>
      <div class="ss-card-body">
        <h3 class="ss-card-title" title="${escapeHtml(mix.name)}">${escapeHtml(mix.name)}</h3>
        ${cleanedSub ? `<p class="ss-card-sub" title="${escapeHtml(cleanedSub)}">${escapeHtml(cleanedSub)}</p>` : ''}
        <div class="ss-card-meta mono">${count} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
      </div>
    </article>
  `;
}

/**
 * Evenly distributes 6 quick-resume picks across distinct artists so fresh libraries
 * never show 5 consecutive tracks by the same artist.
 */
function buildQuickResumeTracks(homeData, allTracks, tracksById, historyIds = []) {
  const picks = [];
  const seenTrackIds = new Set();
  const seenArtists = new Set();

  const tryAdd = (trk, enforceArtistDiversity = true) => {
    if (!trk || seenTrackIds.has(trk.id) || picks.length >= 6) return;
    const primaryArtist = getArtistInfo(trk).primary.toLowerCase();
    if (enforceArtistDiversity && seenArtists.has(primaryArtist)) return;
    seenTrackIds.add(trk.id);
    seenArtists.add(primaryArtist);
    picks.push(trk);
  };

  // 1. Live session history first
  for (const id of historyIds) {
    const trk = tracksById instanceof Map ? tracksById.get(Number(id)) : null;
    tryAdd(trk, true);
  }
  // 2. Backend recently played
  if (Array.isArray(homeData?.recent)) {
    homeData.recent.forEach(trk => tryAdd(trk, true));
  }
  // 3. Backend quick_picks
  if (Array.isArray(homeData?.quick_picks)) {
    homeData.quick_picks.forEach(trk => tryAdd(trk, true));
  }
  // 4. Deterministic evenly-spaced fallback across active library
  if (picks.length < 6 && allTracks.length > 0) {
    const step = Math.max(1, Math.floor(allTracks.length / 18));
    const offset = Math.floor(step / 2);
    for (let i = offset; i < allTracks.length && picks.length < 6; i += step) {
      tryAdd(allTracks[i], true);
    }
    // Relax artist diversity if library has fewer than 6 unique artists
    for (let i = 0; i < allTracks.length && picks.length < 6; i++) {
      tryAdd(allTracks[i], false);
    }
  }
  return picks;
}

function buildTopArtists(homeData, allTracks, tracksById) {
  if (Array.isArray(homeData?.top_artists) && homeData.top_artists.length > 0) {
    return homeData.top_artists.slice(0, 10).map(a => ({
      name: a.name,
      trackCount: a.track_count ?? 0,
      coverTrack: a.cover_track_id && tracksById instanceof Map ? tracksById.get(Number(a.cover_track_id)) : null,
      genres: a.genres || []
    }));
  }

  const map = new Map();
  for (const trk of allTracks) {
    const primary = getArtistInfo(trk).primary;
    const key = primary.toLowerCase();
    if (!map.has(key)) {
      map.set(key, { name: primary, trackCount: 0, coverTrack: null, genres: new Set() });
    }
    const entry = map.get(key);
    entry.trackCount += 1;
    if (!entry.coverTrack && Number(trk.has_cover) === 1) entry.coverTrack = trk;
    if (trk.parent_genre) entry.genres.add(trk.parent_genre);
  }

  return [...map.values()]
    .sort((a, b) => b.trackCount - a.trackCount || a.name.localeCompare(b.name))
    .slice(0, 10)
    .map(a => ({ ...a, genres: [...a.genres].slice(0, 2) }));
}

function buildRecentlyPlayed(homeData, historyIds, tracksById) {
  const list = [];
  const seen = new Set();

  for (const id of (historyIds || [])) {
    const trk = tracksById instanceof Map ? tracksById.get(Number(id)) : null;
    if (trk && !seen.has(trk.id)) {
      seen.add(trk.id);
      list.push(trk);
    }
  }
  for (const trk of (homeData?.recent || [])) {
    if (trk && !seen.has(trk.id)) {
      seen.add(trk.id);
      list.push(trk);
    }
  }
  return list.slice(0, 12);
}

let activeHomeMixCat = 'all';

export function renderHomeView(viewportEl) {
  const state = store.getState();
  const { library, player } = state;
  const allTracks = library.allTracks || [];
  const tracksById = library.tracksById || new Map();
  const homeData = library.homeData || null;
  const allMixes = flattenSmartMixes(library.smartMixes);

  // Loading skeleton
  if (library.loading && allTracks.length === 0) {
    viewportEl.innerHTML = `
      <div class="ss-view ss-home">
        <div class="ss-home-hero ss-skeleton-block" style="height:132px;"></div>
        <div class="ss-quick-grid">
          ${Array.from({ length: 6 }, () => `<div class="ss-quick-tile ss-skeleton-block"></div>`).join('')}
        </div>
        <div class="ss-card-grid">
          ${Array.from({ length: 6 }, () => `<div class="ss-card ss-skeleton-block" style="height:248px;"></div>`).join('')}
        </div>
      </div>
    `;
    return { cleanup() {} };
  }

  // Empty library state
  if (allTracks.length === 0) {
    viewportEl.innerHTML = `
      <div class="ss-view ss-home">
        <section class="ss-home-hero">
          <div class="ss-hero-eyebrow mono">${escapeHtml(tr('home_ready_eyebrow', 'SOUNDSCOPE V3 • OBSIDIAN REFERENCE', 'SOUNDSCOPE V3 • OBSIDIAN REFERENCE'))}</div>
          <h1 class="ss-home-greeting">${escapeHtml(getGreeting())}</h1>
          <p class="ss-hero-sub">${escapeHtml(tr('home_empty_desc', 'No tracks loaded in the active library yet. Select or scan a music folder to begin listening.', 'Belum ada lagu di pustaka aktif. Pilih atau pindai folder musik untuk mulai mendengarkan.'))}</p>
          <div class="ss-hero-actions">
            <button type="button" class="ss-btn ss-btn--primary" data-action="open-library-modal">
              ${getIcon('folder')}
              <span>${escapeHtml(tr('manage_libraries', 'Choose Music Library', 'Pilih Pustaka Musik'))}</span>
            </button>
          </div>
        </section>
      </div>
    `;
    const onEmptyClick = (e) => {
      if (e.target.closest('[data-action="open-library-modal"]')) {
        store.emit('modal:open', { type: 'library' });
      }
    };
    viewportEl.addEventListener('click', onEmptyClick);
    return { cleanup() { viewportEl.removeEventListener('click', onEmptyClick); } };
  }

  const activeLib = (library.libraries || []).find(l => l.is_active || l.id === library.activeLibraryId);
  const pulse = homeData?.library_pulse || {};
  const totalTracks = pulse.total_tracks ?? allTracks.length;
  const totalDurationSec = pulse.total_duration_sec ?? allTracks.reduce((acc, item) => acc + (Number(item.duration) || 0), 0);
  const taggedCount = pulse.tagged_count ?? allTracks.filter(item => item.status === 'saved' || item.status === 'analyzed' || item.parent_genre).length;
  const untaggedCount = pulse.untagged_count ?? Math.max(0, totalTracks - taggedCount);
  const likedCount = pulse.liked_count ?? allTracks.filter(item => Number(item.is_liked) === 1).length;
  const taggedPct = totalTracks > 0 ? Math.round((taggedCount / totalTracks) * 100) : 0;
  const activeLibName = pulse.active_library_name || activeLib?.name || tr('local_library', 'Library', 'Pustaka');

  const quickPicks = buildQuickResumeTracks(homeData, allTracks, tracksById, player.historyIds);
  const recentTracks = buildRecentlyPlayed(homeData, player.historyIds, tracksById);
  const topArtists = buildTopArtists(homeData, allTracks, tracksById);

  // Top genres for Library Pulse
  const genreMap = new Map();
  for (const trk of allTracks) {
    if (trk.parent_genre) {
      genreMap.set(trk.parent_genre, (genreMap.get(trk.parent_genre) || 0) + 1);
    }
  }
  const topGenres = [...genreMap.entries()].sort((a, b) => b[1] - a[1]).slice(0, 5);

  const curId = player.currentTrackId;
  const isPlaying = Boolean(player.isPlaying);
  const hasResumeTrack = curId != null || recentTracks.length > 0;

  function getFilteredMixes(cat) {
    if (cat === 'all') return allMixes.slice(0, 6);
    return allMixes.filter(m => (m.category || '').toLowerCase() === cat).slice(0, 6);
  }

  const mixCategories = [
    { id: 'all', label: tr('mix_cat_all', 'All', 'Semua') },
    { id: 'mood', label: tr('mix_cat_mood', 'Mood & Vibe', 'Mood & Suasana') },
    { id: 'style', label: tr('mix_cat_style', 'Style & Genre', 'Style & Genre') },
    { id: 'decade', label: tr('mix_cat_decade', 'Decade', 'Dekade') },
    { id: 'special', label: tr('mix_cat_special', 'Special', 'Spesial') }
  ].filter(cat => cat.id === 'all' || allMixes.some(m => (m.category || '').toLowerCase() === cat.id));

  if (!mixCategories.some(c => c.id === activeHomeMixCat)) {
    activeHomeMixCat = 'all';
  }
  const visibleMixes = getFilteredMixes(activeHomeMixCat);

  viewportEl.innerHTML = `
    <div class="ss-view ss-home">
      <!-- Editorial Hero -->
      <section class="ss-home-hero">
        <div class="ss-hero-top-row">
          <span class="ss-hero-eyebrow mono">
            <span class="ss-status-dot is-ok"></span>
            ${escapeHtml(activeLibName)} · ${totalTracks.toLocaleString()} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))} · ${escapeHtml(formatDurationLong(totalDurationSec))}
          </span>
        </div>
        <h1 class="ss-home-greeting">${escapeHtml(getGreeting())}</h1>
        <div class="ss-hero-actions">
          <button type="button" class="ss-btn ss-btn--primary" data-action="shuffle-all">
            ${getIcon('shuffle')}
            <span>${escapeHtml(tr('home_shuffle_library', 'Shuffle Library', 'Acak Pustaka'))}</span>
          </button>
          <button type="button" class="ss-btn ss-btn--glass" data-action="${hasResumeTrack ? 'resume-session' : 'open-explore'}">
            ${hasResumeTrack ? getIcon('play') : getIcon('compass')}
            <span>${escapeHtml(hasResumeTrack ? tr('home_resume', 'Resume Session', 'Lanjutkan Sesi') : tr('home_explore_atlas', 'Explore Sonic Atlas', 'Jelajahi Peta Sonik'))}</span>
          </button>
          <button type="button" class="ss-btn ss-btn--glass" data-action="surprise-radio">
            ${getIcon('radio')}
            <span>${escapeHtml(tr('home_surprise_radio', 'Surprise Radio', 'Radio Kejutan'))}</span>
          </button>
        </div>
      </section>

      <!-- Jump Back In / Quick Resume (3x2) -->
      ${quickPicks.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('home_jump_back', 'Jump Back In', 'Lanjutkan Mendengarkan'))}</h2>
            <button type="button" class="ss-link-btn" data-action="goto-tracks">${escapeHtml(tr('view_all', 'View All', 'Lihat Semua'))}</button>
          </div>
          <div class="ss-quick-grid">
            ${quickPicks.map(trk => {
              const titleText = trk.title || trk.file_name || tr('untitled', 'Untitled', 'Tanpa Judul');
              const artistRaw = trk.artist || tr('unknown_artist', 'Unknown Artist', 'Artis Tidak Diketahui');
              const active = curId != null && Number(curId) === Number(trk.id);
              const playingNow = active && isPlaying;
              return `
                <div class="ss-quick-tile ${active ? 'is-current' : ''} ${playingNow ? 'is-playing' : ''}"
                     data-action="play-quick"
                     data-track-id="${trk.id}"
                     role="button"
                     tabindex="0">
                  <div class="ss-quick-art">${renderCover(trk, 'full')}</div>
                  <div class="ss-quick-info">
                    <div class="ss-quick-title" title="${escapeHtml(titleText)}">${escapeHtml(titleText)}</div>
                    <div class="ss-quick-artist" title="${escapeHtml(artistRaw)}">${escapeHtml(artistRaw)}</div>
                  </div>
                  <button type="button"
                          class="ss-quick-play"
                          data-action="play-quick"
                          data-track-id="${trk.id}"
                          aria-label="${escapeHtml(playingNow ? tr('pause', 'Pause', 'Jeda') : tr('play', 'Play', 'Putar'))} ${escapeHtml(titleText)}">
                    ${playingNow
                      ? `<span class="ss-eq-bars" aria-hidden="true"><span></span><span></span><span></span></span>`
                      : getIcon('play')}
                  </button>
                </div>
              `;
            }).join('')}
          </div>
        </section>
      ` : ''}

      <!-- Curated Smart Mixes -->
      ${allMixes.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head ss-section-head--wrap">
            <div>
              <h2 class="ss-section-title">${escapeHtml(tr('home_smart_mixes', 'Curated Smart Mixes', 'Smart Mix Pilihan'))}</h2>
              <p class="ss-section-sub">${escapeHtml(tr('home_smart_mixes_sub', 'Auto-assembled from your library taxonomy, mood, and era', 'Diracik otomatis dari genre, suasana, dan era pustaka Anda'))}</p>
            </div>
            <div class="ss-section-controls">
              <div class="ss-pill-group" role="tablist">
                ${mixCategories.map(cat => `
                  <button type="button"
                          class="ss-pill ${activeHomeMixCat === cat.id ? 'is-active' : ''}"
                          role="tab"
                          aria-selected="${activeHomeMixCat === cat.id ? 'true' : 'false'}"
                          data-action="filter-home-mix"
                          data-cat="${cat.id}">
                    ${escapeHtml(cat.label)}
                  </button>
                `).join('')}
              </div>
              <button type="button" class="ss-link-btn" data-action="goto-mixes">
                ${escapeHtml(tr('view_all_count', 'View All ({n})', 'Lihat Semua ({n})', { n: allMixes.length }))}
              </button>
            </div>
          </div>
          <div class="ss-card-grid" id="ssHomeMixGrid">
            ${visibleMixes.map(m => buildMixCardHtml(m, tracksById, allTracks)).join('')}
          </div>
        </section>
      ` : ''}

      <!-- Recently Played Horizontal Rail (auto-hides if empty) -->
      ${recentTracks.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('home_recently_played', 'Recently Played', 'Baru Saja Diputar'))}</h2>
            <span class="ss-section-count mono">${recentTracks.length}</span>
          </div>
          <div class="ss-shelf" id="ssHomeRecentShelf">
            ${recentTracks.map(trk => {
              const titleText = trk.title || trk.file_name || tr('untitled', 'Untitled', 'Tanpa Judul');
              const artistRaw = trk.artist || tr('unknown_artist', 'Unknown Artist', 'Artis Tidak Diketahui');
              const active = curId != null && Number(curId) === Number(trk.id);
              const playingNow = active && isPlaying;
              const subMeta = trk.last_played_at
                ? formatRelativeTime(trk.last_played_at)
                : (trk.play_count ? `${trk.play_count}×` : '');
              return `
                <article class="ss-card ss-track-card ${active ? 'is-current' : ''} ${playingNow ? 'is-playing' : ''}"
                         data-action="play-recent"
                         data-track-id="${trk.id}">
                  <div class="ss-card-media">
                    ${renderCover(trk, 'full')}
                    <button type="button"
                            class="ss-card-play"
                            data-action="play-recent"
                            data-track-id="${trk.id}"
                            aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(titleText)}">
                      ${playingNow ? getIcon('pause') : getIcon('play')}
                    </button>
                  </div>
                  <div class="ss-card-body">
                    <h3 class="ss-card-title" title="${escapeHtml(titleText)}">${escapeHtml(titleText)}</h3>
                    <p class="ss-card-sub" title="${escapeHtml(artistRaw)}">${escapeHtml(artistRaw)}</p>
                    ${subMeta ? `<div class="ss-card-meta mono">${escapeHtml(subMeta)}</div>` : ''}
                  </div>
                </article>
              `;
            }).join('')}
          </div>
        </section>
      ` : ''}

      <!-- Top Artists Spotlight -->
      ${topArtists.length > 0 ? `
        <section class="ss-section">
          <div class="ss-section-head">
            <h2 class="ss-section-title">${escapeHtml(tr('home_top_artists', 'Top Artists', 'Artis Teratas'))}</h2>
            <button type="button" class="ss-link-btn" data-action="goto-artists">${escapeHtml(tr('view_all', 'View All', 'Lihat Semua'))}</button>
          </div>
          <div class="ss-shelf ss-shelf--artists">
            ${topArtists.map(artist => `
              <article class="ss-artist-card" data-action="open-artist" data-artist="${escapeHtml(artist.name)}">
                <div class="ss-artist-avatar">
                  ${renderCover(artist.coverTrack, 'full')}
                  <button type="button"
                          class="ss-card-play"
                          data-action="play-artist"
                          data-artist="${escapeHtml(artist.name)}"
                          aria-label="${escapeHtml(tr('play', 'Play', 'Putar'))} ${escapeHtml(artist.name)}">
                    ${getIcon('play')}
                  </button>
                </div>
                <h3 class="ss-artist-name" title="${escapeHtml(artist.name)}">${escapeHtml(artist.name)}</h3>
                <div class="ss-artist-meta mono">${artist.trackCount} ${escapeHtml(tr('tracks_unit', 'tracks', 'lagu'))}</div>
              </article>
            `).join('')}
          </div>
        </section>
      ` : ''}

      <!-- Library Pulse Footer Card -->
      <section class="ss-pulse-card">
        <div class="ss-pulse-metrics">
          <div class="ss-pulse-stat">
            <span class="ss-pulse-label">${escapeHtml(tr('pulse_runtime', 'Total Runtime', 'Total Durasi'))}</span>
            <span class="ss-pulse-val mono">${escapeHtml(formatDurationLong(totalDurationSec))}</span>
          </div>
          <div class="ss-pulse-stat">
            <span class="ss-pulse-label">${escapeHtml(tr('pulse_liked', 'Liked Songs', 'Lagu Disukai'))}</span>
            <span class="ss-pulse-val mono">${likedCount.toLocaleString()}</span>
          </div>
          <div class="ss-pulse-stat ss-pulse-stat--wide">
            <div class="ss-pulse-coverage-head">
              <span class="ss-pulse-label">${escapeHtml(tr('pulse_tagged', 'Metadata Coverage', 'Cakupan Metadata'))}</span>
              <span class="ss-pulse-val mono">${taggedPct}%</span>
            </div>
            <div class="ss-pulse-bar"><span style="width:${taggedPct}%"></span></div>
          </div>
        </div>
        ${topGenres.length > 0 ? `
          <div class="ss-pulse-genres">
            ${topGenres.map(([g, c]) => `
              <button type="button" class="ss-tag-pill" data-action="filter-genre-library" data-genre="${escapeHtml(g)}">
                <span>${escapeHtml(g)}</span>
                <span class="mono">${c}</span>
              </button>
            `).join('')}
          </div>
        ` : ''}
        <div class="ss-pulse-cta">
          ${untaggedCount > 0 ? `
            <button type="button" class="ss-btn ss-btn--ghost" data-action="goto-studio">
              ${getIcon('sparkles')}
              <span>${escapeHtml(tr('pulse_open_studio', 'Tag {n} Tracks in Studio', 'Tag {n} Lagu di Studio', { n: untaggedCount }))}</span>
            </button>
          ` : `
            <button type="button" class="ss-btn ss-btn--ghost" data-action="open-explore">
              ${getIcon('compass')}
              <span>${escapeHtml(tr('home_explore_atlas', 'Explore Sonic Atlas', 'Jelajahi Peta Sonik'))}</span>
            </button>
          `}
        </div>
      </section>
    </div>
  `;

  function findArtistTrackIds(artistName) {
    const target = artistName.toLowerCase();
    return allTracks
      .filter(trk => {
        const info = getArtistInfo(trk);
        return info.primary.toLowerCase() === target || info.all.some(a => a.toLowerCase() === target);
      })
      .map(trk => trk.id);
  }

  function onClick(e) {
    const el = e.target.closest('[data-action]');
    if (!el) return;
    const action = el.dataset.action;

    if (action === 'shuffle-all') {
      const ids = allTracks.map(trk => trk.id);
      store.emit('player:playList', {
        trackIds: ids,
        shuffle: true,
        contextLabel: activeLibName
      });
    } else if (action === 'resume-session') {
      const st = store.getState();
      if (st.player.currentTrackId != null) {
        store.emit('player:togglePlay');
      } else if (recentTracks.length > 0) {
        store.emit('player:playTrack', {
          trackId: recentTracks[0].id,
          queueIds: recentTracks.map(x => x.id),
          startIndex: 0,
          contextLabel: tr('home_recently_played', 'Recently Played', 'Baru Saja Diputar')
        });
      }
    } else if (action === 'open-explore') {
      navigate('explore');
    } else if (action === 'surprise-radio') {
      const pool = allTracks.filter(x => Number(x.is_liked) === 1);
      const source = pool.length > 0 ? pool : allTracks;
      const seed = source[Math.floor(Math.random() * source.length)];
      if (seed) {
        store.emit('player:startRadio', { trackId: seed.id });
        navigate('radio', { seedTrackId: seed.id, fromEngine: true });
      }
    } else if (action === 'play-quick') {
      e.stopPropagation();
      const trackId = Number(el.dataset.trackId);
      const st = store.getState();
      if (Number(st.player.currentTrackId) === trackId) {
        store.emit('player:togglePlay');
      } else {
        const qIds = quickPicks.map(x => x.id);
        store.emit('player:playTrack', {
          trackId,
          queueIds: qIds,
          startIndex: qIds.indexOf(trackId),
          contextLabel: tr('home_jump_back', 'Jump Back In', 'Lanjutkan Mendengarkan')
        });
      }
    } else if (action === 'play-recent') {
      e.stopPropagation();
      const trackId = Number(el.dataset.trackId);
      const st = store.getState();
      if (Number(st.player.currentTrackId) === trackId) {
        store.emit('player:togglePlay');
      } else {
        const qIds = recentTracks.map(x => x.id);
        store.emit('player:playTrack', {
          trackId,
          queueIds: qIds,
          startIndex: qIds.indexOf(trackId),
          contextLabel: tr('home_recently_played', 'Recently Played', 'Baru Saja Diputar')
        });
      }
    } else if (action === 'filter-home-mix') {
      activeHomeMixCat = el.dataset.cat || 'all';
      viewportEl.querySelectorAll('[data-action="filter-home-mix"]').forEach(btn => {
        const active = btn.dataset.cat === activeHomeMixCat;
        btn.classList.toggle('is-active', active);
        btn.setAttribute('aria-selected', active ? 'true' : 'false');
      });
      const grid = viewportEl.querySelector('#ssHomeMixGrid');
      if (grid) {
        grid.innerHTML = getFilteredMixes(activeHomeMixCat)
          .map(m => buildMixCardHtml(m, tracksById, allTracks))
          .join('');
      }
    } else if (action === 'play-mix') {
      e.stopPropagation();
      const mixId = el.dataset.mixId;
      const mix = allMixes.find(m => String(m.id) === String(mixId));
      if (!mix) return;
      const ids = Array.isArray(mix.track_ids) && mix.track_ids.length
        ? mix.track_ids
        : (mix.tracks || []).map(x => x.id);
      if (ids.length > 0) {
        store.emit('player:playList', { trackIds: ids, startIndex: 0, contextLabel: mix.name });
      } else {
        navigate('mix-detail', { id: mix.id, mixId: mix.id, name: mix.name, autoplay: true });
      }
    } else if (action === 'open-mix') {
      const mixId = el.dataset.mixId;
      const mix = allMixes.find(m => String(m.id) === String(mixId));
      if (mixId) navigate('mix-detail', { id: mixId, mixId, name: mix?.name || '' });
    } else if (action === 'play-artist') {
      e.stopPropagation();
      const name = el.dataset.artist;
      const ids = findArtistTrackIds(name);
      if (ids.length > 0) {
        store.emit('player:playList', { trackIds: ids, startIndex: 0, contextLabel: name });
      }
    } else if (action === 'open-artist') {
      const name = el.dataset.artist;
      if (name) navigate('artist', { name });
    } else if (action === 'goto-tracks') {
      const lf = store.getState().listenFilters || {};
      store.setState({ listenFilters: { ...lf, libraryTab: 'tracks' } });
      navigate('library', { tab: 'tracks' });
    } else if (action === 'goto-artists') {
      const lf = store.getState().listenFilters || {};
      store.setState({ listenFilters: { ...lf, libraryTab: 'artists' } });
      navigate('library', { tab: 'artists' });
    } else if (action === 'goto-mixes') {
      navigate('mixes');
    } else if (action === 'goto-studio') {
      setMode('studio');
    } else if (action === 'filter-genre-library') {
      const genre = el.dataset.genre || '';
      const lf = store.getState().listenFilters || {};
      store.setState({
        listenFilters: {
          ...lf,
          libraryTab: 'tracks',
          parentGenre: genre,
          genre: '',
          subGenre: '',
          mood: '',
          tempo: '',
          decade: '',
          likedOnly: false
        }
      });
      navigate('library', { tab: 'tracks' });
    }
  }

  function onKeyDown(e) {
    if (e.key === 'Enter' || e.key === ' ') {
      const tile = e.target.closest('.ss-quick-tile');
      if (tile) {
        e.preventDefault();
        tile.click();
      }
    }
  }

  function onContextMenu(e) {
    const trackItem = e.target.closest('[data-track-id]');
    if (trackItem) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'track',
        trackId: Number(trackItem.dataset.trackId),
        x: e.clientX,
        y: e.clientY
      });
      return;
    }
    const mixCard = e.target.closest('[data-mix-id]');
    if (mixCard) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'mix',
        mixId: mixCard.dataset.mixId,
        x: e.clientX,
        y: e.clientY
      });
      return;
    }
    const artistCard = e.target.closest('[data-artist]');
    if (artistCard) {
      e.preventDefault();
      store.emit('contextMenu:open', {
        type: 'artist',
        artistName: artistCard.dataset.artist,
        x: e.clientX,
        y: e.clientY
      });
    }
  }

  viewportEl.addEventListener('click', onClick);
  viewportEl.addEventListener('keydown', onKeyDown);
  viewportEl.addEventListener('contextmenu', onContextMenu);

  return {
    onLikeChange() {
      const pulseEl = viewportEl.querySelector('.ss-pulse-card');
      if (!pulseEl) return;
      const allNow = store.getState().library.allTracks || [];
      const likedNow = allNow.reduce((acc, x) => acc + (Number(x.is_liked) === 1 ? 1 : 0), 0);
      const stats = pulseEl.querySelectorAll('.ss-pulse-stat .ss-pulse-val');
      if (stats[1]) stats[1].textContent = likedNow.toLocaleString();
    },
    onPlaybackChange(nextPlayer) {
      const nextId = nextPlayer?.currentTrackId ?? null;
      const nextPlaying = Boolean(nextPlayer?.isPlaying);
      viewportEl.querySelectorAll('.ss-quick-tile, .ss-track-card').forEach(el => {
        const tid = Number(el.dataset.trackId);
        const active = nextId != null && tid === Number(nextId);
        const playing = active && nextPlaying;
        el.classList.toggle('is-current', active);
        el.classList.toggle('is-playing', playing);
        const playBtn = el.querySelector('.ss-quick-play, .ss-card-play');
        if (playBtn) {
          if (el.classList.contains('ss-quick-tile')) {
            playBtn.innerHTML = playing
              ? `<span class="ss-eq-bars" aria-hidden="true"><span></span><span></span><span></span></span>`
              : getIcon('play');
          } else {
            playBtn.innerHTML = playing ? getIcon('pause') : getIcon('play');
          }
        }
      });
    },
    cleanup() {
      viewportEl.removeEventListener('click', onClick);
      viewportEl.removeEventListener('keydown', onKeyDown);
      viewportEl.removeEventListener('contextmenu', onContextMenu);
    }
  };
}
