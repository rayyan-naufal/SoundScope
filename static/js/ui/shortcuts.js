// SoundScope v3 — Centralized Keyboard Shortcut Router & Cheat Sheet Modal

import {
  store,
  navigateBack,
  navigateForward,
  setDrawer,
  toggleDrawer,
  setZenOpen,
  setPaletteOpen,
  toggleRail
} from "../state.js";
import { t } from "../i18n.js";
import { escapeHtml, ICONS } from "../utils.js";

const SHORTCUT_MODAL_ID = "shortcuts";
let shortcutsInitialized = false;

function isTypingTarget(el) {
  if (!el) return false;
  const tag = el.tagName;
  if (tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT") {
    return true;
  }
  if (el.isContentEditable) return true;
  return false;
}

function hasOpenModal() {
  const modalRoot = document.getElementById("ssModalRoot");
  return Boolean(modalRoot && modalRoot.children.length > 0);
}

function hasOpenContextMenu() {
  const menuRoot = document.getElementById("ssContextMenuRoot");
  if (!menuRoot) return false;
  return Array.from(menuRoot.children).some((el) => !el.hidden && el.style.display !== "none");
}

export function closeShortcutsModal() {
  const modalRoot = document.getElementById("ssModalRoot");
  if (!modalRoot) return false;
  const existing = modalRoot.querySelector(`[data-modal-id="${SHORTCUT_MODAL_ID}"]`);
  if (existing) {
    existing.remove();
    return true;
  }
  return false;
}

export function openShortcutsModal() {
  const modalRoot = document.getElementById("ssModalRoot");
  if (!modalRoot) return;

  if (closeShortcutsModal()) return;

  const groups = [
    {
      title: t("shortcuts_group_playback"),
      rows: [
        { label: t("sc_play_pause"), keys: ["Space", "K"] },
        { label: t("sc_seek_10"), keys: ["J", "L"] },
        { label: t("sc_seek_5"), keys: ["←", "→"] },
        { label: t("sc_prev_next"), keys: ["Shift+←", "Shift+→"] },
        { label: t("sc_volume"), keys: ["Shift+↑", "Shift+↓"] },
        { label: t("sc_mute"), keys: ["M"] },
        { label: t("sc_shuffle"), keys: ["S"] },
        { label: t("sc_repeat"), keys: ["R"] },
        { label: t("sc_like"), keys: ["H"] }
      ]
    },
    {
      title: t("shortcuts_group_panels"),
      rows: [
        { label: t("sc_zen"), keys: ["F"] },
        { label: t("sc_queue"), keys: ["Q"] },
        { label: t("sc_lyrics"), keys: ["Y"] },
        { label: t("sc_inspector"), keys: ["I"] },
        { label: t("sc_fx"), keys: ["E"] }
      ]
    },
    {
      title: t("shortcuts_group_navigation"),
      rows: [
        { label: t("sc_palette"), keys: ["Ctrl+K", "/"] },
        { label: t("sc_rail"), keys: ["Ctrl+B"] },
        { label: t("sc_shortcuts"), keys: ["?"] },
        { label: t("sc_escape"), keys: ["Esc"] }
      ]
    }
  ];

  const backdrop = document.createElement("div");
  backdrop.className = "ss-modal-backdrop";
  backdrop.dataset.modalId = SHORTCUT_MODAL_ID;
  backdrop.innerHTML = `
    <div class="ss-modal ss-modal--lg" role="dialog" aria-modal="true" aria-labelledby="ssShortcutsTitle">
      <div class="ss-modal-header">
        <h2 id="ssShortcutsTitle" class="ss-modal-title">${escapeHtml(t("shortcuts_title"))}</h2>
        <button type="button" class="ss-btn-icon" data-close-shortcuts aria-label="${escapeHtml(t("common_close"))}">${ICONS.x}</button>
      </div>
      <div class="ss-modal-body">
        <div class="ss-shortcuts-grid">
          ${groups
            .map(
              (g) => `
              <section class="ss-shortcut-group">
                <h3 class="ss-shortcut-group-title">${escapeHtml(g.title)}</h3>
                ${g.rows
                  .map(
                    (r) => `
                    <div class="ss-shortcut-row">
                      <span>${escapeHtml(r.label)}</span>
                      <span class="ss-shortcut-keys">
                        ${r.keys.map((k) => `<kbd class="ss-kbd">${escapeHtml(k)}</kbd>`).join("")}
                      </span>
                    </div>
                  `
                  )
                  .join("")}
              </section>
            `
            )
            .join("")}
        </div>
      </div>
      <div class="ss-modal-footer">
        <button type="button" class="ss-btn ss-btn--secondary" data-close-shortcuts>${escapeHtml(t("common_close"))}</button>
      </div>
    </div>
  `;

  backdrop.addEventListener("click", (e) => {
    if (e.target === backdrop || e.target.closest("[data-close-shortcuts]")) {
      closeShortcutsModal();
    }
  });

  modalRoot.appendChild(backdrop);
}

function dismissTopOverlay() {
  // 1. Shortcuts modal or top modal in ssModalRoot (confirm handles its own capture listener)
  if (closeShortcutsModal()) return true;

  const modalRoot = document.getElementById("ssModalRoot");
  if (modalRoot && modalRoot.children.length > 0) {
    const top = modalRoot.lastElementChild;
    if (top && top.dataset.modalId !== "confirm") {
      store.emit("modal:close", { modalId: top.dataset.modalId || null });
      // Fallback cleanup if modal didn't self-remove synchronously
      if (top.isConnected && !top.dataset.modalPersistent) {
        top.remove();
      }
      return true;
    }
  }

  // 2. Floating context menu
  if (hasOpenContextMenu()) {
    store.emit("contextMenu:close");
    return true;
  }

  const st = store.getState();

  // 3. Command palette
  if (st.ui.paletteOpen) {
    setPaletteOpen(false);
    return true;
  }

  // 4. Zen Stage
  if (st.ui.zenOpen) {
    setZenOpen(false);
    return true;
  }

  // 5. Contextual Right Drawer
  if (st.ui.drawerTab !== "closed") {
    setDrawer("closed");
    return true;
  }

  // 6. Studio selection
  if (st.mode === "studio" && st.studioFilters.selectedIds && st.studioFilters.selectedIds.size > 0) {
    store.setState({ studioFilters: { selectedIds: new Set() } });
    return true;
  }

  return false;
}

export function initShortcuts() {
  if (shortcutsInitialized) return;
  shortcutsInitialized = true;

  store.on("modal:open", (payload) => {
    if (payload && payload.type === "shortcuts") {
      openShortcutsModal();
    }
  });

  document.addEventListener("keydown", (e) => {
    const key = e.key;
    const lower = key.toLowerCase();
    const mod = e.ctrlKey || e.metaKey;

    // Global chord shortcuts (work even inside inputs)
    if (mod && !e.altKey && lower === "k") {
      e.preventDefault();
      const { paletteOpen } = store.getState().ui;
      setPaletteOpen(!paletteOpen);
      return;
    }

    if (mod && !e.altKey && lower === "b") {
      e.preventDefault();
      toggleRail();
      return;
    }

    if (key === "Escape") {
      if (dismissTopOverlay()) {
        e.preventDefault();
      }
      return;
    }

    if (e.altKey && !mod && !e.shiftKey) {
      if (key === "ArrowLeft") {
        e.preventDefault();
        navigateBack();
        return;
      }
      if (key === "ArrowRight") {
        e.preventDefault();
        navigateForward();
        return;
      }
    }

    // Do not intercept typing or modal interactions
    if (isTypingTarget(document.activeElement)) return;
    if (mod || e.altKey) return;
    if (store.getState().ui.paletteOpen || hasOpenModal()) return;

    // Search trigger "/"
    if (key === "/") {
      e.preventDefault();
      setPaletteOpen(true);
      return;
    }

    // Shortcuts help "?"
    if (key === "?" || (e.shiftKey && key === "/")) {
      e.preventDefault();
      openShortcutsModal();
      return;
    }

    // Shift + Arrow shortcuts (Prev/Next & Volume)
    if (e.shiftKey) {
      if (key === "ArrowLeft") {
        e.preventDefault();
        store.emit("player:prev");
        return;
      }
      if (key === "ArrowRight") {
        e.preventDefault();
        store.emit("player:next");
        return;
      }
      if (key === "ArrowUp") {
        e.preventDefault();
        const vol = store.getState().player.volume ?? 0.85;
        store.emit("player:setVolume", { volume: Math.min(1, Math.round((vol + 0.05) * 100) / 100) });
        return;
      }
      if (key === "ArrowDown") {
        e.preventDefault();
        const vol = store.getState().player.volume ?? 0.85;
        store.emit("player:setVolume", { volume: Math.max(0, Math.round((vol - 0.05) * 100) / 100) });
        return;
      }
      return;
    }

    // Single-key Listening & Stage controls
    if (e.code === "Space" || lower === "k") {
      e.preventDefault();
      store.emit("player:togglePlay");
      return;
    }

    if (lower === "j") {
      e.preventDefault();
      store.emit("player:seekDelta", { delta: -10 });
      return;
    }

    if (lower === "l") {
      e.preventDefault();
      store.emit("player:seekDelta", { delta: 10 });
      return;
    }

    if (key === "ArrowLeft") {
      e.preventDefault();
      store.emit("player:seekDelta", { delta: -5 });
      return;
    }

    if (key === "ArrowRight") {
      e.preventDefault();
      store.emit("player:seekDelta", { delta: 5 });
      return;
    }

    if (lower === "m") {
      e.preventDefault();
      store.emit("player:toggleMute");
      return;
    }

    if (lower === "s") {
      e.preventDefault();
      store.emit("player:toggleShuffle");
      return;
    }

    if (lower === "r") {
      e.preventDefault();
      store.emit("player:cycleRepeat");
      return;
    }

    if (lower === "h") {
      e.preventDefault();
      store.emit("player:toggleLike");
      return;
    }

    if (lower === "f") {
      e.preventDefault();
      setZenOpen(!store.getState().ui.zenOpen);
      return;
    }

    if (lower === "q") {
      e.preventDefault();
      toggleDrawer("queue");
      return;
    }

    if (lower === "y") {
      e.preventDefault();
      toggleDrawer("lyrics");
      return;
    }

    if (lower === "i") {
      e.preventDefault();
      toggleDrawer("inspector");
      return;
    }

    if (lower === "e") {
      e.preventDefault();
      toggleDrawer("fx");
      return;
    }
  });
}
