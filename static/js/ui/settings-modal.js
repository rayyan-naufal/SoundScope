// ============================================================================
// SoundScope v3 — Tabbed Settings Modal
// Tabs: General & Appearance | Library & Sync | AI Engine
// ============================================================================

import { store, setTheme, writePref } from "../state.js";
import { api } from "../api.js";
import { escapeHtml, ICONS } from "../utils.js";
import { t, setLanguage, getLanguage } from "../i18n.js";
import { showToast } from "./toast.js";
import { audioEngine } from "../audio/engine.js";

const AVAILABLE_MODELS = [
  {
    id: "gemini-3.5-flash-lite",
    name: "Gemini 3.5 Flash Lite",
    tierClass: "tier-lite",
    tierName: "High Quota Lite",
    quotaBadge: "Ultra-Fast / Fresh Quota",
    desc_en: "Ultra-fast generation and low token cost with a separate daily quota.",
    desc_id: "Generasi sangat cepat dan hemat token dengan kuota harian terpisah.",
  },
  {
    id: "gemini-flash-lite-latest",
    name: "Gemini Flash Lite Latest",
    tierClass: "tier-lite",
    tierName: "Auto Lite",
    quotaBadge: "Latest Lite",
    desc_en: "Always routes to Google's latest active Flash Lite model.",
    desc_id: "Selalu merujuk ke model Flash Lite aktif terbaru dari Google.",
  },
  {
    id: "gemini-3-flash-preview",
    name: "Gemini 3 Flash Preview",
    tierClass: "tier-mid",
    tierName: "Flash Preview",
    quotaBadge: "Preview Quota",
    desc_en: "Next-generation Flash preview with solid taxonomy classification.",
    desc_id: "Model Flash generasi baru dengan akurasi klasifikasi yang kuat.",
  },
  {
    id: "gemini-3.1-flash-lite",
    name: "Gemini 3.1 Flash Lite",
    tierClass: "tier-lite",
    tierName: "Default Lite",
    quotaBadge: "1.4s / 500 RPD",
    desc_en: "Default fast model with lowest token usage; ideal for large batch tagging.",
    desc_id: "Model default tercepat dan hemat token; ideal untuk batch tagging besar.",
  },
  {
    id: "gemini-2.5-flash",
    name: "Gemini 2.5 Flash",
    tierClass: "tier-mid",
    tierName: "Mid Tier",
    quotaBadge: "15 RPM / High Quota",
    desc_en: "Reliable workhorse model with strong genre depth and generous daily quota.",
    desc_id: "Model serbaguna yang solid dengan kedalaman genre baik dan kuota besar.",
  },
  {
    id: "gemini-3.7-flash",
    name: "Gemini 3.7 Flash",
    tierClass: "tier-high",
    tierName: "High Tier",
    quotaBadge: "5 RPM / 20 RPD",
    desc_en: "Highest accuracy for subtle sub-genres and mood nuances.",
    desc_id: "Akurasi penalaran musik tertinggi untuk sub-genre dan nuansa mood.",
  },
  {
    id: "gemini-3.5-flash",
    name: "Gemini 3.5 Flash",
    tierClass: "tier-high",
    tierName: "Fast",
    quotaBadge: "High-Speed",
    desc_en: "Fast, consistent Flash variant with broad music recall.",
    desc_id: "Varian Flash berkecepatan tinggi yang stabil dan konsisten.",
  },
  {
    id: "gemini-3.6-flash",
    name: "Gemini 3.6 Flash",
    tierClass: "tier-high",
    tierName: "Reasoning",
    quotaBadge: "Preview",
    desc_en: "Reasoning-focused Flash preview model for complex cross-genre tracks.",
    desc_id: "Varian Flash dengan penalaran cepat untuk lagu lintas genre.",
  },
  {
    id: "gemini-flash-latest",
    name: "Gemini Flash Latest",
    tierClass: "tier-mid",
    tierName: "Auto Alias",
    quotaBadge: "Latest",
    desc_en: "Automatically tracks Google's latest stable Flash release.",
    desc_id: "Otomatis mengikuti rilis Flash stabil terbaru dari Google.",
  },
  {
    id: "gemini-2.5-pro",
    name: "Gemini 2.5 Pro",
    tierClass: "tier-pro",
    tierName: "Pro Flagship",
    quotaBadge: "Paid Tier",
    desc_en: "Flagship deep-reasoning Pro model (requires Google Cloud billing).",
    desc_id: "Model penalaran mendalam seri Pro (memerlukan billing Google Cloud).",
  },
];

const CASCADE_PRESETS = {
  ultrafast: ["gemini-3.1-flash-lite"],
  balanced: ["gemini-2.5-flash", "gemini-3.1-flash-lite"],
  max: ["gemini-3.7-flash", "gemini-2.5-flash", "gemini-3.1-flash-lite"],
};

function tr(key, fallback, params) {
  const val = t(key, params);
  return val && val !== key ? val : fallback;
}

export function initSettingsModal(modalRootEl) {
  if (!modalRootEl) return;

  let backdropEl = null;
  let activeTab = "general";
  let keyVisible = false;
  let saving = false;

  let draft = {
    theme: "obsidian",
    language: "en",
    default_app_mode: "listen",
    ambientEnabled: true,
    lyrics_provider: "lrclib",
    tag_separator: "; ",
    write_standard_genre: true,
    write_custom_frames: true,
    analyze_tempo: true,
    audio_gain_normalization: true,
    gemini_api_key_input: "",
    has_api_key: false,
    gemini_api_key_masked: "",
    model_cascade: ["gemini-3.1-flash-lite", "gemini-2.5-flash", "gemini-3.7-flash"],
  };

  function getActiveLib() {
    const s = store.getState();
    const libs = s.library?.libraries || [];
    return (
      libs.find((l) => l.id === s.library?.activeLibraryId) ||
      libs.find((l) => l.is_active) ||
      null
    );
  }

  function close() {
    if (!backdropEl) return;
    backdropEl.remove();
    backdropEl = null;
  }

  async function open(tab = "general") {
    close();
    activeTab = ["general", "library", "ai"].includes(tab) ? tab : "general";
    keyVisible = false;

    const state = store.getState();
    let remote = state.settings || {};
    try {
      const fetched = await api.getSettings();
      if (fetched && typeof fetched === "object") {
        remote = fetched;
        store.setState({ settings: fetched });
      }
    } catch (_) {
      // Fall back to cached store settings
    }

    const startupRaw = remote.default_app_mode || state.mode || "listen";
    const normalizedStartup = startupRaw === "player" ? "listen" : startupRaw;

    draft = {
      theme: state.ui?.theme || "obsidian",
      language: remote.language || state.ui?.lang || getLanguage() || "en",
      default_app_mode: normalizedStartup === "studio" ? "studio" : "listen",
      ambientEnabled: state.ui?.ambientEnabled !== false,
      lyrics_provider: remote.lyrics_provider || "lrclib",
      tag_separator: remote.tag_separator || "; ",
      write_standard_genre: remote.write_standard_genre !== false,
      write_custom_frames: remote.write_custom_frames !== false,
      analyze_tempo: remote.analyze_tempo !== false,
      audio_gain_normalization: remote.audio_gain_normalization !== false,
      gemini_api_key_input: "",
      has_api_key: Boolean(remote.has_api_key),
      gemini_api_key_masked: remote.gemini_api_key_masked || "",
      model_cascade:
        Array.isArray(remote.model_cascade) && remote.model_cascade.length > 0
          ? [...remote.model_cascade]
          : ["gemini-3.1-flash-lite", "gemini-2.5-flash", "gemini-3.7-flash"],
    };

    backdropEl = document.createElement("div");
    backdropEl.className = "ss-overlay-backdrop";
    backdropEl.dataset.modalId = "settings";
    bindEvents();
    modalRootEl.appendChild(backdropEl);

    render();
  }

  function renderGeneralTab() {
    const themes = [
      {
        id: "obsidian",
        name: tr("theme_obsidian", "Obsidian Reference"),
        desc: "Warm charcoal & amber",
        cls: "is-obsidian",
      },
      {
        id: "oled",
        name: tr("theme_oled", "Midnight OLED"),
        desc: "True zero-bleed black",
        cls: "is-oled",
      },
      {
        id: "light",
        name: tr("theme_light", "Light Studio"),
        desc: "Alabaster gallery print",
        cls: "is-light",
      },
    ];

    return `
      <div class="ss-field-group">
        <div class="ss-ov-field-label">${escapeHtml(tr("settings_theme", "Theme"))}</div>
        <div class="ss-theme-grid">
          ${themes
            .map(
              (th) => `
            <button type="button" class="ss-theme-card ${draft.theme === th.id ? "is-active" : ""}" data-select-theme="${th.id}">
              <div class="ss-theme-preview ${th.cls}">
                <div class="ss-tp-rail"></div>
                <div class="ss-tp-main">
                  <div class="ss-tp-bar"></div>
                  <div class="ss-tp-lines">
                    <div class="ss-tp-line"></div>
                    <div class="ss-tp-line is-short"></div>
                  </div>
                </div>
              </div>
              <div class="ss-theme-card-foot">
                <div>
                  <div class="ss-theme-name">${escapeHtml(th.name)}</div>
                  <div class="ss-theme-desc">${escapeHtml(th.desc)}</div>
                </div>
                ${draft.theme === th.id ? `<span class="ss-theme-check">${ICONS.check}</span>` : ""}
              </div>
            </button>
          `
            )
            .join("")}
        </div>
      </div>

      <div class="ss-field-row">
        <div class="ss-field-group">
          <label class="ss-ov-field-label" for="ssSettingsLang">${escapeHtml(tr("settings_language", "Language"))}</label>
          <select id="ssSettingsLang" class="ss-select" data-field="language">
            <option value="en" ${draft.language === "en" ? "selected" : ""}>English (US)</option>
            <option value="id" ${draft.language === "id" ? "selected" : ""}>Bahasa Indonesia (ID)</option>
          </select>
        </div>

        <div class="ss-field-group">
          <label class="ss-ov-field-label" for="ssSettingsStartup">${escapeHtml(tr("settings_default_mode", "Startup Mode"))}</label>
          <select id="ssSettingsStartup" class="ss-select" data-field="default_app_mode">
            <option value="listen" ${draft.default_app_mode === "listen" ? "selected" : ""}>${escapeHtml(tr("mode_listen", "Listen"))}</option>
            <option value="studio" ${draft.default_app_mode === "studio" ? "selected" : ""}>${escapeHtml(tr("mode_studio", "Studio"))}</option>
          </select>
        </div>
      </div>

      <div class="ss-field-group">
        <label class="ss-ov-field-label" for="ssSettingsLyricsProvider">${escapeHtml(tr("settings_lyrics_provider", "Default Online Lyrics Provider"))}</label>
        <select id="ssSettingsLyricsProvider" class="ss-select" data-field="lyrics_provider">
          <option value="lrclib" ${draft.lyrics_provider === "lrclib" ? "selected" : ""}>LRCLIB (Default · Synced)</option>
          <option value="netease" ${draft.lyrics_provider === "netease" ? "selected" : ""}>NetEase Cloud Music (Synced)</option>
          <option value="kugou" ${draft.lyrics_provider === "kugou" ? "selected" : ""}>KuGou Music (Synced)</option>
          <option value="lyrics_ovh" ${draft.lyrics_provider === "lyrics_ovh" ? "selected" : ""}>${escapeHtml(tr("lyrics_provider_ovh", "Lyrics.ovh (Plain Fallback)"))}</option>
          <option value="local" ${draft.lyrics_provider === "local" ? "selected" : ""}>${escapeHtml(tr("lyrics_provider_local", "Local (Embedded / .lrc)"))}</option>
        </select>
      </div>

      <div class="ss-setting-card">
        <div class="ss-ov-toggle-row">
          <div class="ss-ov-toggle-meta">
            <span class="ss-ov-toggle-title">${escapeHtml(tr("settings_ambient", "Dynamic Album-Art Ambient Tinting"))}</span>
            <span class="ss-ov-toggle-desc">${escapeHtml(tr("settings_ambient_desc", "Subtly tint canvas glow and borders from the active album sleeve"))}</span>
          </div>
          <label class="ss-ov-switch">
            <input type="checkbox" data-toggle="ambientEnabled" ${draft.ambientEnabled ? "checked" : ""} />
            <span class="ss-ov-switch-track"></span>
          </label>
        </div>
      </div>
    `;
  }

  function renderLibraryTab() {
    const activeLib = getActiveLib();
    return `
      <div class="ss-setting-card">
        <div class="ss-ov-toggle-row">
          <div class="ss-ov-toggle-meta">
            <span class="ss-ov-toggle-title">${escapeHtml(tr("studio_library_card", "Active Library"))}: ${escapeHtml(activeLib?.name || "—")}</span>
            <span class="ss-ov-toggle-desc ss-mono">${escapeHtml(activeLib?.root_path || tr("library_modal_subtitle", "Switch between local folders and external drives safely."))}</span>
          </div>
          <button type="button" class="ss-btn ss-btn--secondary" data-action="open-library-manager">
            ${ICONS.hardDrive}
            <span>${escapeHtml(tr("settings_manage_libraries", "Manage Library Profiles"))}</span>
          </button>
        </div>
      </div>

      <div class="ss-field-group">
        <label class="ss-ov-field-label" for="ssSettingsSep">${escapeHtml(tr("settings_tag_separator", "ID3 Genre Separator"))}</label>
        <select id="ssSettingsSep" class="ss-select" data-field="tag_separator">
          <option value="; " ${draft.tag_separator === "; " ? "selected" : ""}>Semicolon ( ; ) — e.g. "Electronic; House; Melodic House"</option>
          <option value=" / " ${draft.tag_separator === " / " ? "selected" : ""}>Slash ( / ) — e.g. "Electronic / House / Melodic House"</option>
          <option value=", " ${draft.tag_separator === ", " ? "selected" : ""}>Comma ( , ) — e.g. "Electronic, House, Melodic House"</option>
        </select>
      </div>

      <div class="ss-setting-card">
        <div class="ss-ov-toggle-row">
          <div class="ss-ov-toggle-meta">
            <span class="ss-ov-toggle-title">${escapeHtml(tr("settings_gain_norm", "Audio Loudness Normalization by Default"))}</span>
            <span class="ss-ov-toggle-desc">${escapeHtml(tr("fx_normalization_desc", "Consistent volume across masters with peak limiter"))}</span>
          </div>
          <label class="ss-ov-switch">
            <input type="checkbox" data-toggle="audio_gain_normalization" ${draft.audio_gain_normalization ? "checked" : ""} />
            <span class="ss-ov-switch-track"></span>
          </label>
        </div>

        <div class="ss-ov-toggle-row">
          <div class="ss-ov-toggle-meta">
            <span class="ss-ov-toggle-title">${escapeHtml(tr("settings_write_custom", "Write Custom ID3 Frames (PARENT_GENRE, SUBGENRE, DECADE, TEMPO)"))}</span>
            <span class="ss-ov-toggle-desc">Compatible with Foobar2000, MusicBee, Rekordbox, and Mp3tag.</span>
          </div>
          <label class="ss-ov-switch">
            <input type="checkbox" data-toggle="write_custom_frames" ${draft.write_custom_frames ? "checked" : ""} />
            <span class="ss-ov-switch-track"></span>
          </label>
        </div>

        <div class="ss-ov-toggle-row">
          <div class="ss-ov-toggle-meta">
            <span class="ss-ov-toggle-title">${escapeHtml(tr("settings_write_standard", "Write Standard Genre Frame (TCON)"))}</span>
            <span class="ss-ov-toggle-desc">Updates the primary player-visible genre frame on disk.</span>
          </div>
          <label class="ss-ov-switch">
            <input type="checkbox" data-toggle="write_standard_genre" ${draft.write_standard_genre ? "checked" : ""} />
            <span class="ss-ov-switch-track"></span>
          </label>
        </div>

        <div class="ss-ov-toggle-row">
          <div class="ss-ov-toggle-meta">
            <span class="ss-ov-toggle-title">${escapeHtml(tr("settings_analyze_tempo", "Include Tempo / Pace in AI Analysis"))}</span>
            <span class="ss-ov-toggle-desc">Disable to save output tokens during large studio batch runs.</span>
          </div>
          <label class="ss-ov-switch">
            <input type="checkbox" data-toggle="analyze_tempo" ${draft.analyze_tempo ? "checked" : ""} />
            <span class="ss-ov-switch-track"></span>
          </label>
        </div>
      </div>

      <div class="ss-setting-card">
        <div class="ss-setting-card-title">
          ${ICONS.download}
          <span>${escapeHtml(tr("settings_sync_title", "Android Companion & Two-Way Likes Sync"))}</span>
        </div>
        <div class="ss-sync-actions">
          <button type="button" class="ss-btn ss-btn--secondary" data-action="export-metadata">
            ${ICONS.download}
            <span>${escapeHtml(tr("settings_export_meta", "Export Metadata (.json)"))}</span>
          </button>
          <button type="button" class="ss-btn ss-btn--secondary" data-action="export-likes">
            ${ICONS.heart}
            <span>${escapeHtml(tr("settings_export_likes", "Export Likes (.json)"))}</span>
          </button>
          <label class="ss-btn ss-btn--secondary" style="cursor:pointer;">
            ${ICONS.upload}
            <span>${escapeHtml(tr("settings_import_likes", "Import Likes (.json)"))}</span>
            <input type="file" id="ssImportLikesInput" accept=".json,application/json" style="display:none;" />
          </label>
        </div>
      </div>
    `;
  }

  function renderAiTab() {
    const lang = draft.language || getLanguage();
    const cascade = draft.model_cascade || [];

    const flowHtml =
      cascade.length === 0
        ? `<span class="ss-field-help" style="color:var(--warn)">Select at least one model.</span>`
        : cascade
            .map((mid, idx) => {
              const m = AVAILABLE_MODELS.find((x) => x.id === mid) || { name: mid };
              return `
                <span class="ss-cascade-node ${idx === 0 ? "is-primary" : ""}">
                  ${idx + 1}. ${escapeHtml(m.name)}
                </span>
                ${idx < cascade.length - 1 ? `<span class="ss-cascade-arrow">→</span>` : ""}
              `;
            })
            .join("");

    const unselected = AVAILABLE_MODELS.filter((m) => !cascade.includes(m.id));
    const ordered = [
      ...cascade.map(
        (id) =>
          AVAILABLE_MODELS.find((m) => m.id === id) || {
            id,
            name: id,
            tierClass: "tier-mid",
            tierName: "Custom",
            quotaBadge: "",
            desc_en: "",
            desc_id: "",
          }
      ),
      ...unselected,
    ];

    const keyStatusHtml = draft.has_api_key
      ? `<span class="ss-lib-badge is-online"><span class="ss-status-dot is-online"></span>${escapeHtml(tr("settings_api_connected", "Connected"))} ${draft.gemini_api_key_masked ? `(${escapeHtml(draft.gemini_api_key_masked)})` : ""}</span>`
      : `<span class="ss-lib-badge is-offline"><span class="ss-status-dot is-offline"></span>${escapeHtml(tr("settings_api_missing", "Not configured"))}</span>`;

    return `
      <div class="ss-field-group">
        <div class="ss-ov-field-label">
          <span>${escapeHtml(tr("settings_api_key", "Google AI Studio Gemini API Key"))}</span>
          ${keyStatusHtml}
        </div>
        <div class="ss-input-group">
          <input
            type="${keyVisible ? "text" : "password"}"
            class="ss-input ss-mono"
            data-field="gemini_api_key_input"
            value="${escapeHtml(draft.gemini_api_key_input)}"
            autocomplete="off"
            placeholder="${escapeHtml(
              draft.has_api_key
                ? "Leave blank to keep existing key, or paste a new key..."
                : tr("settings_api_placeholder", "Paste Gemini API key (AIzaSy...)")
            )}"
          />
          <button type="button" class="ss-btn ss-btn--secondary" data-action="toggle-key-vis" title="Show / Hide Key">
            ${keyVisible ? ICONS.eyeOff : ICONS.eye}
          </button>
        </div>
        <span class="ss-field-help">
          Stored locally and redacted from API responses.
          <a href="https://aistudio.google.com/app/apikey" target="_blank" rel="noopener" style="display:inline-flex;align-items:center;gap:4px;margin-left:6px;"><span>Google AI Studio</span>${ICONS.externalLink}</a>
        </span>
      </div>

      <div class="ss-setting-card">
        <div class="ss-ov-field-label">
          <span>${escapeHtml(tr("settings_cascade_title", "AI Model Cascade & Fallback Priority"))}</span>
          <div class="ss-cascade-presets">
            <button type="button" class="ss-preset-btn" data-cascade-preset="ultrafast">${escapeHtml(tr("settings_preset_fast", "Speed & Quota"))}</button>
            <button type="button" class="ss-preset-btn" data-cascade-preset="balanced">${escapeHtml(tr("settings_preset_balanced", "Balanced"))}</button>
            <button type="button" class="ss-preset-btn" data-cascade-preset="max">${escapeHtml(tr("settings_preset_quality", "Max Quality"))}</button>
          </div>
        </div>

        <div class="ss-cascade-flow">${flowHtml}</div>

        <div class="ss-model-list">
          ${ordered
            .map((m) => {
              const idx = cascade.indexOf(m.id);
              const selected = idx !== -1;
              const isPrimary = idx === 0;
              const desc = lang === "id" ? m.desc_id || m.desc_en : m.desc_en || m.desc_id;
              return `
                <div class="ss-model-row ${selected ? "is-selected" : ""} ${isPrimary ? "is-primary" : ""}">
                  <div class="ss-model-left">
                    <input type="checkbox" class="ss-model-check" data-model-toggle="${escapeHtml(m.id)}" ${selected ? "checked" : ""} />
                    <div class="ss-model-info">
                      <div class="ss-model-title-row">
                        <span class="ss-model-name">${escapeHtml(m.name)}</span>
                        <span class="ss-model-id">${escapeHtml(m.id)}</span>
                        <span class="ss-model-tier ${m.tierClass}">${escapeHtml(m.tierName)}</span>
                        ${m.quotaBadge ? `<span class="ss-palette-tag">${escapeHtml(m.quotaBadge)}</span>` : ""}
                      </div>
                      <span class="ss-model-desc">${escapeHtml(desc)}</span>
                    </div>
                  </div>
                  <div class="ss-model-right">
                    <span class="ss-order-badge ${isPrimary ? "is-primary" : ""}">${selected ? (isPrimary ? "#1" : `#${idx + 1}`) : "Off"}</span>
                    <div class="ss-reorder-stack">
                      <button type="button" class="ss-reorder-btn" data-model-up="${escapeHtml(m.id)}" ${selected && idx > 0 ? "" : "disabled"} title="Move up">▲</button>
                      <button type="button" class="ss-reorder-btn" data-model-down="${escapeHtml(m.id)}" ${selected && idx < cascade.length - 1 ? "" : "disabled"} title="Move down">▼</button>
                    </div>
                  </div>
                </div>
              `;
            })
            .join("")}
        </div>
      </div>
    `;
  }

  function render() {
    if (!backdropEl) return;
    const bodyHtml =
      activeTab === "library"
        ? renderLibraryTab()
        : activeTab === "ai"
          ? renderAiTab()
          : renderGeneralTab();

    backdropEl.innerHTML = `
      <div class="ss-overlay-dialog is-wide" role="dialog" aria-modal="true" aria-label="${escapeHtml(tr("settings_title", "Settings"))}">
        <div class="ss-overlay-head">
          <div class="ss-overlay-head-title-wrap">
            <span class="ss-overlay-head-icon">${ICONS.settings}</span>
            <div>
              <div class="ss-overlay-title">${escapeHtml(tr("settings_title", "Settings"))}</div>
              <div class="ss-overlay-subtitle">SoundScope v3 · Obsidian Reference</div>
            </div>
          </div>
          <button type="button" class="ss-top-icon-btn" data-action="close" title="${escapeHtml(tr("common_close", "Close"))}">
            ${ICONS.x}
          </button>
        </div>

        <div class="ss-modal-tabs" role="tablist">
          <button type="button" role="tab" aria-selected="${activeTab === "general"}" class="ss-modal-tab ${activeTab === "general" ? "is-active" : ""}" data-tab="general">
            ${ICONS.sliders}
            <span>${escapeHtml(tr("settings_tab_general", "General & Appearance"))}</span>
          </button>
          <button type="button" role="tab" aria-selected="${activeTab === "library"}" class="ss-modal-tab ${activeTab === "library" ? "is-active" : ""}" data-tab="library">
            ${ICONS.hardDrive}
            <span>${escapeHtml(tr("settings_tab_library", "Library & Sync"))}</span>
          </button>
          <button type="button" role="tab" aria-selected="${activeTab === "ai"}" class="ss-modal-tab ${activeTab === "ai" ? "is-active" : ""}" data-tab="ai">
            ${ICONS.sparkles}
            <span>${escapeHtml(tr("settings_tab_ai", "AI Engine"))}</span>
          </button>
        </div>

        <div class="ss-overlay-body">
          ${bodyHtml}
        </div>

        <div class="ss-overlay-foot">
          <button type="button" class="ss-btn ss-btn--secondary" data-action="close">${escapeHtml(tr("common_cancel", "Cancel"))}</button>
          <button type="button" class="ss-btn ss-btn--primary" data-action="save" ${saving ? "disabled" : ""}>
            ${ICONS.save}
            <span>${escapeHtml(saving ? tr("common_loading", "Saving...") : tr("settings_save", "Save Settings"))}</span>
          </button>
        </div>
      </div>
    `;
  }

  async function handleSave() {
    if (saving) return;
    saving = true;
    render();
    try {
      const payload = {
        language: draft.language,
        default_app_mode: draft.default_app_mode,
        lyrics_provider: draft.lyrics_provider,
        tag_separator: draft.tag_separator,
        write_standard_genre: draft.write_standard_genre,
        write_custom_frames: draft.write_custom_frames,
        analyze_tempo: draft.analyze_tempo,
        audio_gain_normalization: draft.audio_gain_normalization,
        model_cascade: draft.model_cascade,
      };
      const typedKey = draft.gemini_api_key_input.trim();
      if (typedKey.length > 0) {
        payload.gemini_api_key = typedKey;
      }

      const prevLyricsProvider = store.getState().settings?.lyrics_provider || "lrclib";
      const res = await api.updateSettings(payload);
      const updated = res?.settings || { ...(store.getState().settings || {}), ...payload };
      if (typedKey.length > 0) updated.has_api_key = true;
      delete updated.gemini_api_key;
      store.setState({ settings: updated });
      if ((updated.lyrics_provider || "lrclib") !== prevLyricsProvider) {
        store.emit("lyrics:defaultProviderChanged", { provider: updated.lyrics_provider || "lrclib" });
      }

      setTheme(draft.theme);
      setLanguage(draft.language);
      writePref("ambient", draft.ambientEnabled ? "true" : "false");
      store.setState({
        ui: {
          lang: draft.language,
          ambientEnabled: draft.ambientEnabled,
        },
      });
      if (audioEngine && typeof audioEngine.setNormalization === "function") {
        audioEngine.setNormalization(draft.audio_gain_normalization);
      }

      showToast(tr("settings_saved_toast", "Settings saved"), "ok");
      close();
    } catch (err) {
      showToast(err?.message || "Failed to save settings", "error");
    } finally {
      saving = false;
      if (backdropEl) render();
    }
  }

  async function handleImportLikes(file) {
    if (!file) return;
    try {
      const text = await file.text();
      const json = JSON.parse(text);
      const res = await api.importLikes(json);
      showToast(
        `Synced likes (${res?.updated ?? 0} updated, ${res?.matched ?? 0} matched)`,
        "ok"
      );
      store.emit("library:refresh");
    } catch (err) {
      showToast(err?.message || "Invalid likes JSON file", "error");
    }
  }

  function bindEvents() {
    if (!backdropEl) return;

    backdropEl.addEventListener("click", (e) => {
      if (e.target === backdropEl) {
        close();
        return;
      }

      const tabBtn = e.target.closest("[data-tab]");
      if (tabBtn) {
        activeTab = tabBtn.dataset.tab;
        render();
        return;
      }

      const themeBtn = e.target.closest("[data-select-theme]");
      if (themeBtn) {
        draft.theme = themeBtn.dataset.selectTheme;
        setTheme(draft.theme);
        render();
        return;
      }

      const presetBtn = e.target.closest("[data-cascade-preset]");
      if (presetBtn) {
        const key = presetBtn.dataset.cascadePreset;
        if (CASCADE_PRESETS[key]) {
          draft.model_cascade = [...CASCADE_PRESETS[key]];
          render();
        }
        return;
      }

      const upBtn = e.target.closest("[data-model-up]");
      if (upBtn) {
        const id = upBtn.dataset.modelUp;
        const idx = draft.model_cascade.indexOf(id);
        if (idx > 0) {
          [draft.model_cascade[idx - 1], draft.model_cascade[idx]] = [
            draft.model_cascade[idx],
            draft.model_cascade[idx - 1],
          ];
          render();
        }
        return;
      }

      const downBtn = e.target.closest("[data-model-down]");
      if (downBtn) {
        const id = downBtn.dataset.modelDown;
        const idx = draft.model_cascade.indexOf(id);
        if (idx !== -1 && idx < draft.model_cascade.length - 1) {
          [draft.model_cascade[idx + 1], draft.model_cascade[idx]] = [
            draft.model_cascade[idx],
            draft.model_cascade[idx + 1],
          ];
          render();
        }
        return;
      }

      const actBtn = e.target.closest("[data-action]");
      if (!actBtn) return;
      switch (actBtn.dataset.action) {
        case "close":
          close();
          break;
        case "save":
          handleSave();
          break;
        case "toggle-key-vis":
          keyVisible = !keyVisible;
          render();
          break;
        case "open-library-manager":
          close();
          store.emit("modal:open", { type: "library" });
          break;
        case "export-metadata":
          window.open(api.exportMetadataUrl(), "_blank");
          break;
        case "export-likes":
          window.open(api.exportLikesUrl(), "_blank");
          break;
      }
    });

    backdropEl.addEventListener("change", (e) => {
      const target = e.target;
      if (target.id === "ssImportLikesInput") {
        handleImportLikes(target.files?.[0]);
        target.value = "";
        return;
      }
      if (target.dataset.field) {
        draft[target.dataset.field] = target.value;
        if (target.dataset.field === "language") {
          setLanguage(draft.language);
          render();
        }
        return;
      }
      if (target.dataset.toggle) {
        draft[target.dataset.toggle] = target.checked;
        if (target.dataset.toggle === "ambientEnabled") {
          writePref("ambient", target.checked ? "true" : "false");
          store.setState({ ui: { ambientEnabled: target.checked } });
        }
        return;
      }
      if (target.dataset.modelToggle) {
        const id = target.dataset.modelToggle;
        if (target.checked) {
          if (!draft.model_cascade.includes(id)) draft.model_cascade.push(id);
        } else {
          if (draft.model_cascade.length <= 1) {
            target.checked = true;
            showToast("At least one AI model must remain selected", "warn");
            return;
          }
          draft.model_cascade = draft.model_cascade.filter((x) => x !== id);
        }
        render();
      }
    });

    backdropEl.addEventListener("input", (e) => {
      if (e.target.dataset.field === "gemini_api_key_input") {
        draft.gemini_api_key_input = e.target.value;
      }
    });
  }

  store.on("modal:open", ({ type, payload } = {}) => {
    if (type === "settings") {
      open(payload?.tab || "general");
    }
  });

  store.on("modal:close", ({ modalId } = {}) => {
    if (!modalId || modalId === "settings") {
      close();
    }
  });
}
