// SoundScope v3 "Obsidian Reference" — Studio Tag Editors & Taxonomy Browser
// Handles 'modal:open' for:
//   - 'edit-track'  : Single-track metadata editor with taxonomy autocomplete & ID3 write
//   - 'batch-edit'  : Multi-track bulk tag editor (POST /api/tracks/batch-update + optional ID3 write)
//   - 'taxonomy'    : Searchable Parent -> Core -> Sub-Genre, Moods & Decades browser

import { store, getTrack, setMode } from '../state.js';
import { api } from '../api.js';
import { t, getLanguage } from '../i18n.js';
import { escapeHtml, renderCover, ICONS } from '../utils.js';
import { showToast } from '../ui/toast.js';
import { runBatchApplyTags } from './batch-runner.js';

let modalRoot = null;
let activeBackdrop = null;
let hooks = {
  applyTaxonomyFilter: null,
  getSelectedIds: null,
};

const TEMPO_SUGGESTIONS = ['Slow', 'Mid-tempo', 'Fast', 'Very Fast'];

function tr(key, en, id, params = {}) {
  const translated = t(key, params);
  if (translated && translated !== key) return translated;
  let str = getLanguage() === 'id' ? id : en;
  for (const [k, v] of Object.entries(params)) {
    str = str.replace(new RegExp(`\\{${k}\\}`, 'g'), String(v));
  }
  return str;
}

function getTaxonomies() {
  return store.getState().library.taxonomies || {};
}

function buildTaxonomyDatalistsHtml(tax) {
  const parents = tax.parent_genres || [];
  const genres = tax.genres || [];
  const subgenres = tax.sub_genres || [];
  const decades = tax.decades || ['2020s', '2010s', '2000s', '1990s', '1980s', '1970s', '1960s'];

  const opts = (arr) => arr.map((v) => `<option value="${escapeHtml(v)}"></option>`).join('');
  return `
    <datalist id="ssStudioDlParents">${opts(parents)}</datalist>
    <datalist id="ssStudioDlGenres">${opts(genres)}</datalist>
    <datalist id="ssStudioDlSubGenres">${opts(subgenres)}</datalist>
    <datalist id="ssStudioDlDecades">${opts(decades)}</datalist>
    <datalist id="ssStudioDlTempos">${opts(TEMPO_SUGGESTIONS)}</datalist>
  `;
}

function parseCsvList(str, maxItems = null) {
  const list = String(str || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  const unique = Array.from(new Set(list));
  return maxItems ? unique.slice(0, maxItems) : unique;
}

function computeDecadeFromYear(yearVal) {
  const yr = parseInt(yearVal, 10);
  if (!Number.isFinite(yr) || yr < 1900 || yr > 2099) return '';
  return `${Math.floor(yr / 10) * 10}s`;
}

export function closeActiveStudioModal() {
  if (activeBackdrop && activeBackdrop.isConnected) {
    activeBackdrop.remove();
  }
  activeBackdrop = null;
}

function mountBackdrop(modalKind, innerHtml) {
  closeActiveStudioModal();
  const host = modalRoot || document.getElementById('ssModalRoot') || document.body;
  const backdrop = document.createElement('div');
  backdrop.className = 'ss-st-modal-backdrop';
  backdrop.dataset.modalId = modalKind;
  backdrop.dataset.studioModal = modalKind;
  backdrop.innerHTML = innerHtml;
  backdrop.addEventListener('click', (e) => {
    if (e.target === backdrop) closeActiveStudioModal();
  });
  host.appendChild(backdrop);
  activeBackdrop = backdrop;
  return backdrop;
}

export function initTagEditor(rootEl, studioHooks = {}) {
  modalRoot = rootEl;
  hooks = { ...hooks, ...studioHooks };

  store.on('modal:open', (payload) => {
    if (!payload || !payload.type) return;
    if (payload.type === 'edit-track') {
      const tid = typeof payload.payload === 'object' ? payload.payload?.trackId : payload.payload;
      if (tid != null) openEditTrackModal(Number(tid));
    } else if (payload.type === 'batch-edit') {
      const ids = payload.payload?.trackIds || (hooks.getSelectedIds ? hooks.getSelectedIds() : []);
      openBatchEditModal(ids);
    } else if (payload.type === 'taxonomy') {
      openTaxonomyBrowserModal(payload.payload?.tab || 'genres');
    }
  });

  store.on('modal:close', (payload) => {
    if (!activeBackdrop || !activeBackdrop.isConnected) return;
    if (payload?.modalId && payload.modalId !== activeBackdrop.dataset.modalId) return;
    closeActiveStudioModal();
  });
}

// ============================================================================
// 1. SINGLE TRACK TAG EDITOR
// ============================================================================
export function openEditTrackModal(trackId) {
  const track = getTrack(trackId);
  if (!track) {
    showToast(tr('studio_track_not_found', 'Track not found', 'Lagu tidak ditemukan'), 'error');
    return;
  }

  const tax = getTaxonomies();
  const stylesArr = Array.isArray(track.styles) && track.styles.length > 0
    ? track.styles
    : [track.genre, ...parseCsvList(track.sub_genre)].filter(Boolean);
  const coreGenre = stylesArr[0] || track.genre || '';
  const subGenreStr = stylesArr.length > 1 ? stylesArr.slice(1).join(', ') : (track.sub_genre || '');
  const stylesStr = stylesArr.join(', ');
  const moodArr = Array.isArray(track.mood) ? track.mood : parseCsvList(track.mood);
  const moodStr = moodArr.join(', ');
  const tagsStr = Array.isArray(track.tags) ? track.tags.join(', ') : '';
  const standardMoods = (tax.standard_moods && tax.standard_moods.length > 0)
    ? tax.standard_moods
    : ['Energetic', 'Chill', 'Melancholic', 'Uplifting', 'Dark', 'Romantic', 'Dreamy', 'Aggressive', 'Groovy', 'Nostalgic'];

  const statusTone = track.status === 'saved' ? 'is-saved' : (track.status === 'analyzed' ? 'is-suggested' : '');
  const statusLabel = track.status === 'saved'
    ? tr('studio_status_saved_badge', 'SAVED', 'SAVED')
    : (track.status === 'analyzed'
      ? tr('studio_status_suggested_badge', 'SUGGESTED', 'SARAN AI')
      : tr('studio_status_untagged_badge', 'UNTAGGED', 'BELUM TAG'));

  const backdrop = mountBackdrop('edit-track', `
    <div class="ss-st-modal" role="dialog" aria-modal="true" aria-labelledby="ssEditTrackTitle">
      <div class="ss-st-modal-head">
        <div class="ss-st-modal-title-wrap">
          <h2 class="ss-st-modal-title" id="ssEditTrackTitle">${escapeHtml(tr('edit_track_title', 'Edit Track Metadata', 'Edit Metadata Lagu'))}</h2>
          <span class="ss-st-modal-sub">${escapeHtml(track.title || track.file_name)}</span>
        </div>
        <div class="ss-st-modal-head-actions">
          <span class="ss-st-status ${statusTone}"><span class="ss-st-status-dot"></span><span>${escapeHtml(statusLabel)}</span></span>
          <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--icon" data-close-modal aria-label="${escapeHtml(tr('common_close', 'Close', 'Tutup'))}">
            ${ICONS.x}
          </button>
        </div>
      </div>

      <form class="ss-st-modal-body" id="ssEditTrackForm" autocomplete="off">
        ${buildTaxonomyDatalistsHtml(tax)}
        <div class="ss-st-track-banner">
          <div class="ss-st-track-banner-art">${renderCover(track, 'sm')}</div>
          <div class="ss-st-track-banner-info">
            <div class="ss-st-title" title="${escapeHtml(track.title || track.file_name)}">${escapeHtml(track.title || track.file_name)}</div>
            <div class="ss-st-track-banner-file" title="${escapeHtml(track.file_path || track.file_name)}">${escapeHtml(track.file_path || track.file_name)}</div>
          </div>
        </div>

        <div class="ss-st-form-grid-2">
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditTitle">${escapeHtml(tr('edit_title', 'Title', 'Judul'))}</label>
            <input id="ssEditTitle" name="title" class="ss-st-input" type="text" value="${escapeHtml(track.title || '')}">
          </div>
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditArtist">${escapeHtml(tr('edit_artist', 'Artist', 'Artis'))}</label>
            <input id="ssEditArtist" name="artist" class="ss-st-input" type="text" value="${escapeHtml(track.artist || '')}">
          </div>
        </div>

        <div class="ss-st-form-grid-3">
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditAlbum">${escapeHtml(tr('edit_album', 'Album', 'Album'))}</label>
            <input id="ssEditAlbum" name="album" class="ss-st-input" type="text" value="${escapeHtml(track.album || '')}">
          </div>
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditYear">${escapeHtml(tr('edit_year', 'Year', 'Tahun'))}</label>
            <input id="ssEditYear" name="release_year" class="ss-st-input ss-st-input--mono" type="number" min="1900" max="2099" placeholder="2024" value="${track.release_year ?? ''}">
          </div>
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditDecade">${escapeHtml(tr('edit_decade', 'Decade', 'Dekade'))}</label>
            <input id="ssEditDecade" name="decade" class="ss-st-input ss-st-input--mono" type="text" list="ssStudioDlDecades" placeholder="2020s" value="${escapeHtml(track.decade || '')}">
          </div>
        </div>

        <div class="ss-st-form-grid-3">
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditParent">${escapeHtml(tr('edit_parent_genre', 'Parent Genre', 'Parent Genre'))}</label>
            <input id="ssEditParent" name="parent_genre" class="ss-st-input" type="text" list="ssStudioDlParents" placeholder="Pop, Hip Hop, EDM" value="${escapeHtml(track.parent_genre || '')}">
          </div>
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditGenre">${escapeHtml(tr('edit_genre', 'Core Genre', 'Genre Utama'))}</label>
            <input id="ssEditGenre" name="genre" class="ss-st-input" type="text" list="ssStudioDlGenres" placeholder="Synthpop, Trap" value="${escapeHtml(coreGenre)}">
          </div>
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditSubGenre">${escapeHtml(tr('edit_subgenre', 'Sub-Genres (comma-separated)', 'Sub-Genre (pisah koma)'))}</label>
            <input id="ssEditSubGenre" name="sub_genre" class="ss-st-input" type="text" list="ssStudioDlSubGenres" placeholder="Dream Pop, Alt-R&B" value="${escapeHtml(subGenreStr)}">
          </div>
        </div>

        <div class="ss-st-form-grid-2">
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditStyles">${escapeHtml(tr('studio_styles_label', 'Styles (comma-separated)', 'Styles (pisah koma)'))}</label>
            <input id="ssEditStyles" name="styles" class="ss-st-input" type="text" placeholder="Indie Pop, Bedroom Pop" value="${escapeHtml(stylesStr)}">
          </div>
          <div class="ss-st-field">
            <label class="ss-st-label" for="ssEditTempo">${escapeHtml(tr('edit_tempo', 'Tempo / BPM', 'Tempo / BPM'))}</label>
            <input id="ssEditTempo" name="tempo" class="ss-st-input ss-st-input--mono" type="text" list="ssStudioDlTempos" placeholder="Fast (~128 BPM)" value="${escapeHtml(track.tempo || '')}">
          </div>
        </div>

        <div class="ss-st-field">
          <label class="ss-st-label" for="ssEditMood">${escapeHtml(tr('edit_mood', 'Moods (1-2, comma-separated)', 'Mood (1-2, pisah koma)'))}</label>
          <input id="ssEditMood" name="mood" class="ss-st-input" type="text" placeholder="Energetic, Dreamy" value="${escapeHtml(moodStr)}">
          <div class="ss-st-quick-pills" id="ssEditMoodPills">
            ${standardMoods.slice(0, 12).map((m) => `
              <button type="button" class="ss-st-quick-pill ${moodArr.some((x) => x.toLowerCase() === m.toLowerCase()) ? 'is-active' : ''}" data-mood-pick="${escapeHtml(m)}">${escapeHtml(m)}</button>
            `).join('')}
          </div>
        </div>

        <div class="ss-st-field">
          <label class="ss-st-label" for="ssEditTags">${escapeHtml(tr('edit_tags', 'Extra Tags (comma-separated)', 'Tag Tambahan (pisah koma)'))}</label>
          <input id="ssEditTags" name="tags" class="ss-st-input" type="text" placeholder="2020s, synth-heavy, late-night" value="${escapeHtml(tagsStr)}">
        </div>

        ${track.ai_notes ? `
          <div class="ss-st-field">
            <span class="ss-st-label">${escapeHtml(tr('edit_ai_notes', 'AI Analysis Notes', 'Catatan Analisis AI'))}</span>
            <div class="ss-st-ai-notes">${escapeHtml(track.ai_notes)}</div>
          </div>
        ` : ''}
      </form>

      <div class="ss-st-modal-foot">
        <button type="button" class="ss-st-btn ss-st-btn--ghost" data-close-modal>${escapeHtml(tr('common_cancel', 'Cancel', 'Batal'))}</button>
        <button type="button" class="ss-st-btn" data-save-mode="db">${escapeHtml(tr('edit_save_db', 'Save to Library', 'Simpan ke Pustaka'))}</button>
        <button type="button" class="ss-st-btn ss-st-btn--accent" data-save-mode="file">
          ${ICONS.save}
          <span>${escapeHtml(tr('edit_save_write', 'Save & Write ID3', 'Simpan & Tulis ID3'))}</span>
        </button>
      </div>
    </div>
  `);

  const yearInput = backdrop.querySelector('#ssEditYear');
  const decadeInput = backdrop.querySelector('#ssEditDecade');
  if (yearInput && decadeInput) {
    yearInput.addEventListener('change', () => {
      if (!decadeInput.value.trim()) {
        decadeInput.value = computeDecadeFromYear(yearInput.value);
      }
    });
  }

  const moodInput = backdrop.querySelector('#ssEditMood');
  const moodPills = backdrop.querySelector('#ssEditMoodPills');
  if (moodPills && moodInput) {
    moodPills.addEventListener('click', (e) => {
      const btn = e.target.closest('[data-mood-pick]');
      if (!btn) return;
      const pick = btn.dataset.moodPick;
      const current = parseCsvList(moodInput.value);
      const existsIdx = current.findIndex((m) => m.toLowerCase() === pick.toLowerCase());
      if (existsIdx >= 0) {
        current.splice(existsIdx, 1);
        btn.classList.remove('is-active');
      } else if (current.length < 3) {
        current.push(pick);
        btn.classList.add('is-active');
      } else {
        current[2] = pick;
        moodPills.querySelectorAll('[data-mood-pick]').forEach((b) => {
          b.classList.toggle('is-active', current.some((x) => x.toLowerCase() === b.dataset.moodPick.toLowerCase()));
        });
      }
      moodInput.value = current.join(', ');
    });
  }

  backdrop.addEventListener('click', (e) => {
    if (e.target.closest('[data-close-modal]')) {
      closeActiveStudioModal();
      return;
    }
    const saveBtn = e.target.closest('[data-save-mode]');
    if (!saveBtn) return;
    handleSaveSingleTrack(trackId, saveBtn.dataset.saveMode === 'file', backdrop);
  });

  backdrop.querySelector('#ssEditTitle')?.focus();
}

async function handleSaveSingleTrack(trackId, writeToFile, backdrop) {
  const form = backdrop.querySelector('#ssEditTrackForm');
  if (!form) return;

  const val = (name) => (form.elements[name]?.value || '').trim();
  const yrRaw = val('release_year');
  const releaseYear = yrRaw ? parseInt(yrRaw, 10) : null;
  const primaryGenre = val('genre');
  const subGenreRaw = val('sub_genre');
  const explicitStyles = parseCsvList(val('styles'));
  const combinedStyles = explicitStyles.length > 0
    ? explicitStyles.slice(0, 4)
    : [primaryGenre, ...parseCsvList(subGenreRaw)].filter(Boolean).slice(0, 4);

  const payload = {
    title: val('title') || null,
    artist: val('artist') || null,
    album: val('album') || null,
    release_year: Number.isFinite(releaseYear) ? releaseYear : null,
    decade: val('decade') || (Number.isFinite(releaseYear) ? computeDecadeFromYear(releaseYear) : null),
    parent_genre: val('parent_genre') || null,
    genre: primaryGenre || combinedStyles[0] || null,
    sub_genre: subGenreRaw || (combinedStyles.length > 1 ? combinedStyles.slice(1).join(', ') : null),
    styles: combinedStyles,
    mood: parseCsvList(val('mood'), 3),
    tempo: val('tempo') || null,
    tags: parseCsvList(val('tags')),
  };

  const buttons = backdrop.querySelectorAll('[data-save-mode]');
  buttons.forEach((b) => { b.disabled = true; });

  try {
    await api.updateTrack(trackId, payload);
    if (writeToFile) {
      await api.applyTags(trackId, true);
      showToast(tr('studio_edit_file_ok', 'Metadata saved and written to audio file', 'Metadata diperbarui dan ditulis ke file'), 'success');
    } else {
      showToast(tr('studio_edit_db_ok', 'Metadata updated in library', 'Metadata diperbarui di pustaka'), 'success');
    }
    closeActiveStudioModal();
    store.emit('library:refresh');
  } catch (err) {
    showToast(
      tr('studio_write_fail', `Save failed: ${err.message}`, `Gagal menyimpan: ${err.message}`),
      'error'
    );
    buttons.forEach((b) => { b.disabled = false; });
  }
}

// ============================================================================
// 2. BULK TAG EDITOR (POST /api/tracks/batch-update)
// ============================================================================
export function openBatchEditModal(trackIds) {
  const ids = Array.from(new Set(trackIds || [])).filter((x) => x != null);
  if (ids.length === 0) {
    showToast(tr('studio_select_tracks_first', 'Select one or more tracks first', 'Pilih minimal satu lagu terlebih dahulu'), 'warn');
    return;
  }

  const tax = getTaxonomies();
  const sampleNames = ids
    .slice(0, 3)
    .map((id) => getTrack(id))
    .filter(Boolean)
    .map((trk) => trk.title || trk.file_name);
  const sampleSummary = sampleNames.join(', ') + (ids.length > 3 ? ` +${ids.length - 3}` : '');

  const fields = [
    { key: 'parent_genre', label: tr('edit_parent_genre', 'Parent Genre', 'Parent Genre'), list: 'ssStudioDlParents', ph: 'Pop, Hip Hop, Rock' },
    { key: 'genre', label: tr('edit_genre', 'Core Genre', 'Genre Utama'), list: 'ssStudioDlGenres', ph: 'Synthpop, Trap' },
    { key: 'sub_genre', label: tr('edit_subgenre', 'Sub-Genres', 'Sub-Genre'), list: 'ssStudioDlSubGenres', ph: 'Dream Pop, Melodic Rap' },
    { key: 'mood', label: tr('edit_mood', 'Moods', 'Mood'), list: '', ph: 'Energetic, Uplifting' },
    { key: 'tempo', label: tr('edit_tempo', 'Tempo / BPM', 'Tempo / BPM'), list: 'ssStudioDlTempos', ph: 'Fast (~128 BPM)' },
    { key: 'release_year', label: tr('edit_year', 'Year', 'Tahun'), list: '', ph: '2024', type: 'number' },
    { key: 'decade', label: tr('edit_decade', 'Decade', 'Dekade'), list: 'ssStudioDlDecades', ph: '2020s' },
  ];

  const backdrop = mountBackdrop('batch-edit', `
    <div class="ss-st-modal" role="dialog" aria-modal="true" aria-labelledby="ssBatchEditTitle">
      <div class="ss-st-modal-head">
        <div class="ss-st-modal-title-wrap">
          <h2 class="ss-st-modal-title" id="ssBatchEditTitle">${escapeHtml(tr('batch_edit_title', `Batch Edit ${ids.length} Tracks`, `Edit Massal ${ids.length} Lagu`, { n: ids.length }))}</h2>
          <span class="ss-st-modal-sub" title="${escapeHtml(sampleSummary)}">${escapeHtml(sampleSummary)}</span>
        </div>
        <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--icon" data-close-modal aria-label="${escapeHtml(tr('common_close', 'Close', 'Tutup'))}">
          ${ICONS.x}
        </button>
      </div>

      <form class="ss-st-modal-body" id="ssBatchEditForm" autocomplete="off">
        ${buildTaxonomyDatalistsHtml(tax)}
        <div class="ss-st-bulk-hint">
          ${escapeHtml(tr('batch_edit_hint', 'Only fields you check or fill will be updated across selected tracks.', 'Hanya kolom yang dicentang atau diisi yang akan diperbarui pada lagu terpilih.'))}
        </div>

        <div class="ss-st-bulk-list">
          ${fields.map((f) => `
            <div class="ss-st-bulk-row" data-bulk-row="${f.key}">
              <label class="ss-st-bulk-check">
                <span class="ss-st-check">
                  <input type="checkbox" data-bulk-enable="${f.key}">
                  <span class="ss-st-check-box">${ICONS.check}</span>
                </span>
                <span>${escapeHtml(f.label)}</span>
              </label>
              <input
                type="${f.type || 'text'}"
                class="ss-st-input ${f.type === 'number' || f.key === 'decade' || f.key === 'tempo' ? 'ss-st-input--mono' : ''}"
                data-bulk-input="${f.key}"
                ${f.list ? `list="${f.list}"` : ''}
                placeholder="${escapeHtml(f.ph)}"
              >
            </div>
          `).join('')}
        </div>

        <label class="ss-studio-toggle-row" style="margin-top:4px;">
          <span class="ss-st-check">
            <input type="checkbox" id="ssBatchEditWriteFiles">
            <span class="ss-st-check-box">${ICONS.check}</span>
          </span>
          <span>${escapeHtml(tr('edit_write_files_check', 'Also write updated tags to audio files on disk', 'Sekaligus tulis tag yang diperbarui ke file audio di disk'))}</span>
        </label>
      </form>

      <div class="ss-st-modal-foot">
        <button type="button" class="ss-st-btn ss-st-btn--ghost" data-close-modal>${escapeHtml(tr('common_cancel', 'Cancel', 'Batal'))}</button>
        <button type="button" class="ss-st-btn ss-st-btn--accent" data-submit-bulk>
          ${ICONS.check}
          <span>${escapeHtml(tr('studio_batch_edit_apply', `Apply to ${ids.length} Tracks`, `Terapkan ke ${ids.length} Lagu`, { n: ids.length }))}</span>
        </button>
      </div>
    </div>
  `);

  backdrop.addEventListener('input', (e) => {
    const inp = e.target.closest('[data-bulk-input]');
    if (!inp) return;
    const key = inp.dataset.bulkInput;
    const cb = backdrop.querySelector(`[data-bulk-enable="${key}"]`);
    const row = backdrop.querySelector(`[data-bulk-row="${key}"]`);
    const hasVal = inp.value.trim().length > 0;
    if (cb) cb.checked = hasVal;
    if (row) row.classList.toggle('is-enabled', hasVal);
  });

  backdrop.addEventListener('change', (e) => {
    const cb = e.target.closest('[data-bulk-enable]');
    if (!cb) return;
    const key = cb.dataset.bulkEnable;
    const row = backdrop.querySelector(`[data-bulk-row="${key}"]`);
    if (row) row.classList.toggle('is-enabled', cb.checked);
  });

  backdrop.addEventListener('click', async (e) => {
    if (e.target.closest('[data-close-modal]')) {
      closeActiveStudioModal();
      return;
    }
    const submitBtn = e.target.closest('[data-submit-bulk]');
    if (!submitBtn) return;

    const updates = {};
    fields.forEach((f) => {
      const cb = backdrop.querySelector(`[data-bulk-enable="${f.key}"]`);
      const inp = backdrop.querySelector(`[data-bulk-input="${f.key}"]`);
      if (!cb || !cb.checked || !inp) return;
      const raw = inp.value.trim();
      if (!raw) return;
      if (f.key === 'mood') {
        updates.mood = parseCsvList(raw, 3);
      } else if (f.key === 'release_year') {
        const yr = parseInt(raw, 10);
        if (Number.isFinite(yr)) updates.release_year = yr;
      } else {
        updates[f.key] = raw;
      }
    });

    if (Object.keys(updates).length === 0) {
      showToast(tr('studio_batch_edit_empty', 'Check and fill at least one field to update', 'Centang dan isi minimal satu kolom untuk diperbarui'), 'warn');
      return;
    }

    const writeToFiles = Boolean(backdrop.querySelector('#ssBatchEditWriteFiles')?.checked);
    submitBtn.disabled = true;

    try {
      const data = await api.batchUpdateTracks(ids, updates);
      const updatedCount = data?.updated_count ?? ids.length;
      showToast(
        tr('studio_batch_edit_success', `Updated ${updatedCount} tracks`, `${updatedCount} lagu berhasil diperbarui`, { n: updatedCount }),
        'success'
      );
      closeActiveStudioModal();
      store.emit('library:refresh');

      if (writeToFiles) {
        runBatchApplyTags(ids);
      }
    } catch (err) {
      showToast(
        tr('studio_write_fail', `Save failed: ${err.message}`, `Gagal menyimpan: ${err.message}`),
        'error'
      );
      submitBtn.disabled = false;
    }
  });
}

// ============================================================================
// 3. TAXONOMY BROWSER MODAL
// ============================================================================
export function openTaxonomyBrowserModal(initialTab = 'genres') {
  let activeTab = initialTab;
  let searchTerm = '';

  const backdrop = mountBackdrop('taxonomy', `
    <div class="ss-st-modal ss-st-modal--wide" role="dialog" aria-modal="true" aria-labelledby="ssTaxonomyTitle">
      <div class="ss-st-modal-head">
        <div class="ss-st-modal-title-wrap">
          <h2 class="ss-st-modal-title" id="ssTaxonomyTitle">${escapeHtml(tr('taxonomy_modal_title', 'Taxonomy Browser', 'Penjelajah Taksonomi'))}</h2>
          <span class="ss-st-modal-sub">${escapeHtml(tr('studio_taxonomy_sub', 'Click any genre, sub-genre, mood, or decade to filter Studio tracks', 'Klik genre, sub-genre, mood, atau dekade untuk memfilter Studio'))}</span>
        </div>
        <button type="button" class="ss-st-btn ss-st-btn--ghost ss-st-btn--icon" data-close-modal aria-label="${escapeHtml(tr('common_close', 'Close', 'Tutup'))}">
          ${ICONS.x}
        </button>
      </div>

      <div class="ss-st-modal-body">
        <div class="ss-st-tax-bar">
          <div class="ss-st-tax-tabs" role="tablist">
            <button type="button" class="ss-st-tax-tab ${activeTab === 'genres' ? 'is-active' : ''}" data-tax-tab="genres">${escapeHtml(tr('studio_tax_tab_genres', 'Genre Tree', 'Pohon Genre'))}</button>
            <button type="button" class="ss-st-tax-tab ${activeTab === 'moods' ? 'is-active' : ''}" data-tax-tab="moods">${escapeHtml(tr('explore_moods', 'Moods', 'Mood'))}</button>
            <button type="button" class="ss-st-tax-tab ${activeTab === 'decades' ? 'is-active' : ''}" data-tax-tab="decades">${escapeHtml(tr('studio_decades', 'Decades', 'Dekade'))}</button>
          </div>
          <div class="ss-studio-search" style="width:240px;">
            ${ICONS.search}
            <input type="text" id="ssTaxSearchInput" placeholder="${escapeHtml(tr('taxonomy_search_ph', 'Filter genres, styles, or moods...', 'Cari genre, style, atau mood...'))}">
          </div>
        </div>
        <div class="ss-st-tax-tree" id="ssTaxContent"></div>
      </div>

      <div class="ss-st-modal-foot">
        <button type="button" class="ss-st-btn" data-close-modal>${escapeHtml(tr('common_close', 'Close', 'Tutup'))}</button>
      </div>
    </div>
  `);

  const contentEl = backdrop.querySelector('#ssTaxContent');
  const searchInp = backdrop.querySelector('#ssTaxSearchInput');

  function renderTaxBody() {
    if (!contentEl) return;
    const tax = getTaxonomies();
    const allTracks = store.getState().library.allTracks || [];
    const q = searchTerm.trim().toLowerCase();

    if (activeTab === 'genres') {
      const parents = (tax.parent_genres && tax.parent_genres.length > 0)
        ? tax.parent_genres
        : Array.from(new Set(allTracks.map((x) => x.parent_genre).filter(Boolean))).sort();
      const parentCounts = tax.parent_genre_counts || {};
      const parentToGenres = tax.parent_to_genres || {};
      const genreToSubs = tax.genre_to_subgenres || {};

      const coreCounts = {};
      const subCounts = {};
      allTracks.forEach((trk) => {
        if (trk.genre) coreCounts[trk.genre] = (coreCounts[trk.genre] || 0) + 1;
        const subs = Array.isArray(trk.styles) && trk.styles.length > 1
          ? trk.styles.slice(1)
          : parseCsvList(trk.sub_genre);
        subs.forEach((sg) => { subCounts[sg] = (subCounts[sg] || 0) + 1; });
      });

      const groupsHtml = parents
        .map((parent) => {
          const coreList = parentToGenres[parent] ||
            Array.from(new Set(allTracks.filter((x) => x.parent_genre === parent && x.genre).map((x) => x.genre))).sort();

          const subSet = new Set();
          coreList.forEach((g) => (genreToSubs[g] || []).forEach((sg) => subSet.add(sg)));
          const subList = Array.from(subSet).sort();

          const parentMatches = !q || parent.toLowerCase().includes(q);
          const matchedCores = parentMatches ? coreList : coreList.filter((g) => g.toLowerCase().includes(q));
          const matchedSubs = parentMatches ? subList : subList.filter((sg) => sg.toLowerCase().includes(q));

          if (!parentMatches && matchedCores.length === 0 && matchedSubs.length === 0) return '';

          const pCount = parentCounts[parent] ?? allTracks.filter((x) => x.parent_genre === parent).length;

          return `
            <div class="ss-st-tax-group">
              <div class="ss-st-tax-group-head">
                <button type="button" class="ss-st-tax-parent-btn" data-pick-field="parentGenre" data-pick-value="${escapeHtml(parent)}">
                  <span>${escapeHtml(parent)}</span>
                  <span class="ss-studio-lib-count">${pCount}</span>
                </button>
              </div>
              ${matchedCores.length > 0 ? `
                <div class="ss-st-tax-pills">
                  ${matchedCores.map((g) => `
                    <button type="button" class="ss-st-tax-pill" data-pick-field="genre" data-pick-value="${escapeHtml(g)}" data-pick-parent="${escapeHtml(parent)}">
                      <span>${escapeHtml(g)}</span>
                      <span class="ss-st-tax-pill-count">${coreCounts[g] || 0}</span>
                    </button>
                  `).join('')}
                </div>
              ` : ''}
              ${matchedSubs.length > 0 ? `
                <div class="ss-st-tax-pills">
                  ${matchedSubs.slice(0, 24).map((sg) => `
                    <button type="button" class="ss-st-tax-pill" data-pick-field="subGenre" data-pick-value="${escapeHtml(sg)}" data-pick-parent="${escapeHtml(parent)}">
                      <span>${escapeHtml(sg)}</span>
                      <span class="ss-st-tax-pill-count">${subCounts[sg] || 0}</span>
                    </button>
                  `).join('')}
                </div>
              ` : ''}
            </div>
          `;
        })
        .filter(Boolean)
        .join('');

      contentEl.innerHTML = groupsHtml || `<div class="ss-st-modal-sub" style="padding:24px; text-align:center;">${escapeHtml(tr('studio_tax_empty', 'No matching taxonomy items', 'Tidak ada taksonomi yang cocok'))}</div>`;
    } else if (activeTab === 'moods') {
      const moodCounts = { ...(tax.mood_counts || {}) };
      if (Object.keys(moodCounts).length === 0) {
        allTracks.forEach((trk) => {
          (Array.isArray(trk.mood) ? trk.mood : []).forEach((m) => {
            moodCounts[m] = (moodCounts[m] || 0) + 1;
          });
        });
      }
      const moods = Object.entries(moodCounts)
        .filter(([m]) => !q || m.toLowerCase().includes(q))
        .sort((a, b) => b[1] - a[1]);

      contentEl.innerHTML = moods.length > 0
        ? `<div class="ss-st-tax-pills">
            ${moods.map(([m, count]) => `
              <button type="button" class="ss-st-tax-pill" data-pick-field="search" data-pick-value="${escapeHtml(m)}">
                <span>${escapeHtml(m)}</span>
                <span class="ss-st-tax-pill-count">${count}</span>
              </button>
            `).join('')}
          </div>`
        : `<div class="ss-st-modal-sub" style="padding:24px; text-align:center;">${escapeHtml(tr('studio_tax_empty', 'No matching taxonomy items', 'Tidak ada taksonomi yang cocok'))}</div>`;
    } else {
      const decadeCounts = { ...(tax.decade_counts || {}) };
      if (Object.keys(decadeCounts).length === 0) {
        allTracks.forEach((trk) => {
          if (trk.decade) decadeCounts[trk.decade] = (decadeCounts[trk.decade] || 0) + 1;
        });
      }
      const decades = Object.entries(decadeCounts)
        .filter(([d]) => !q || d.toLowerCase().includes(q))
        .sort((a, b) => b[0].localeCompare(a[0]));

      contentEl.innerHTML = decades.length > 0
        ? `<div class="ss-st-tax-pills">
            ${decades.map(([d, count]) => `
              <button type="button" class="ss-st-tax-pill" data-pick-field="decade" data-pick-value="${escapeHtml(d)}">
                <span>${escapeHtml(d)}</span>
                <span class="ss-st-tax-pill-count">${count}</span>
              </button>
            `).join('')}
          </div>`
        : `<div class="ss-st-modal-sub" style="padding:24px; text-align:center;">${escapeHtml(tr('studio_tax_empty', 'No matching taxonomy items', 'Tidak ada taksonomi yang cocok'))}</div>`;
    }
  }

  renderTaxBody();

  if (searchInp) {
    searchInp.addEventListener('input', () => {
      searchTerm = searchInp.value;
      renderTaxBody();
    });
    searchInp.focus();
  }

  backdrop.addEventListener('click', (e) => {
    if (e.target.closest('[data-close-modal]')) {
      closeActiveStudioModal();
      return;
    }
    const tabBtn = e.target.closest('[data-tax-tab]');
    if (tabBtn) {
      activeTab = tabBtn.dataset.taxTab;
      backdrop.querySelectorAll('[data-tax-tab]').forEach((b) => b.classList.toggle('is-active', b === tabBtn));
      renderTaxBody();
      return;
    }
    const pickBtn = e.target.closest('[data-pick-field]');
    if (pickBtn) {
      const field = pickBtn.dataset.pickField;
      const value = pickBtn.dataset.pickValue;
      const parent = pickBtn.dataset.pickParent || '';
      if (store.getState().mode !== 'studio') {
        setMode('studio');
      }
      if (hooks.applyTaxonomyFilter) {
        hooks.applyTaxonomyFilter(field, value, parent);
      }
      closeActiveStudioModal();
    }
  });
}
