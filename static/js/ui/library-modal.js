// ============================================================================
// SoundScope v3 — Safe Library Profile Manager & Playlist Modals
// Handles 'modal:open' for: 'library', 'create-playlist', 'rename-playlist'
// ============================================================================

import { store, navigate } from "../state.js";
import { api } from "../api.js";
import { escapeHtml, formatRelativeTime, ICONS } from "../utils.js";
import { t } from "../i18n.js";
import { showToast, showConfirm } from "./toast.js";

function tr(key, fallback, params) {
  const val = t(key, params);
  return val && val !== key ? val : fallback;
}

export function initLibraryModal(modalRootEl) {
  if (!modalRootEl) return;

  // --------------------------------------------------------------------------
  // A. SAFE LIBRARY PROFILE MANAGER MODAL
  // --------------------------------------------------------------------------
  let libBackdrop = null;
  let libraries = [];
  let activeLibraryId = null;
  let loadingLibs = false;
  let busyId = null;
  let relocateOpenId = null;
  let relocatePathDraft = "";
  let addFolderDraft = "";

  function closeLibraryModal() {
    if (!libBackdrop) return;
    libBackdrop.remove();
    libBackdrop = null;
    relocateOpenId = null;
  }

  async function refreshLibrariesList() {
    loadingLibs = true;
    renderLibraryModal();
    try {
      const data = await api.getLibraries();
      libraries = Array.isArray(data?.libraries) ? data.libraries : [];
      activeLibraryId = data?.active_library_id ?? libraries.find((l) => l.is_active)?.id ?? null;
      store.setState({
        library: {
          libraries,
          activeLibraryId,
        },
      });
    } catch (err) {
      showToast(err?.message || "Could not load library profiles", "error");
    } finally {
      loadingLibs = false;
      renderLibraryModal();
    }
  }

  async function openLibraryModal() {
    closeLibraryModal();
    addFolderDraft = "";
    relocateOpenId = null;
    relocatePathDraft = "";

    const cur = store.getState();
    libraries = cur.library?.libraries || [];
    activeLibraryId = cur.library?.activeLibraryId ?? null;

    libBackdrop = document.createElement("div");
    libBackdrop.className = "ss-overlay-backdrop";
    libBackdrop.dataset.modalId = "library";
    bindLibraryEvents();
    modalRootEl.appendChild(libBackdrop);

    await refreshLibrariesList();
  }

  function renderLibraryModal() {
    if (!libBackdrop) return;

    const listHtml =
      loadingLibs && libraries.length === 0
        ? `<div class="ss-palette-empty">${escapeHtml(tr("common_loading", "Loading..."))}</div>`
        : libraries.length === 0
          ? `<div class="ss-palette-empty">${escapeHtml(tr("home_empty_desc", "Select or scan a music folder to start listening."))}</div>`
          : libraries
              .map((lib) => {
                const isActive = lib.id === activeLibraryId || lib.is_active;
                const isOnline = lib.available !== false;
                const isBusy = busyId === lib.id;
                const isRelocating = relocateOpenId === lib.id;
                const scannedStr = lib.last_scanned_at
                  ? formatRelativeTime(lib.last_scanned_at)
                  : "";

                return `
                  <div class="ss-lib-card ${isActive ? "is-active" : ""} ${!isOnline ? "is-offline" : ""}">
                    <div class="ss-lib-card-top">
                      <div class="ss-lib-card-info">
                        <div class="ss-lib-name-row">
                          <span class="ss-lib-name">${escapeHtml(lib.name || "Library")}</span>
                          ${isActive ? `<span class="ss-lib-badge is-active">${escapeHtml(tr("library_status_active", "Active"))}</span>` : ""}
                          <span class="ss-lib-badge ${isOnline ? "is-online" : "is-offline"}">
                            <span class="ss-status-dot ${isOnline ? "is-online" : "is-offline"}"></span>
                            ${escapeHtml(
                              isOnline
                                ? tr("library_status_online", "Online")
                                : `${tr("library_status_offline", "Offline")} · Preserved`
                            )}
                          </span>
                        </div>
                        <div class="ss-lib-path" title="${escapeHtml(lib.root_path || "")}">${escapeHtml(lib.root_path || "")}</div>
                        <div class="ss-lib-stats">
                          <span>${escapeHtml(tr("lib_tracks_count", `${lib.track_count ?? 0} tracks`, { n: lib.track_count ?? 0 }))}</span>
                          ${scannedStr ? `<span>· ${escapeHtml(scannedStr)}</span>` : ""}
                        </div>
                      </div>

                      <div class="ss-lib-actions">
                        ${
                          !isActive
                            ? `<button type="button" class="ss-btn ss-btn--primary ss-btn--sm" data-lib-activate="${lib.id}" ${isBusy ? "disabled" : ""}>
                                 ${ICONS.check}
                                 <span>${escapeHtml(tr("library_activate", "Activate"))}</span>
                               </button>`
                            : ""
                        }
                        ${
                          isOnline
                            ? `<button type="button" class="ss-btn ss-btn--secondary ss-btn--sm" data-lib-scan="${lib.id}" ${isBusy ? "disabled" : ""}>
                                 ${ICONS.refresh}
                                 <span>${escapeHtml(isBusy ? tr("studio_scanning", "Scanning...") : tr("library_scan_refresh", "Refresh Scan"))}</span>
                               </button>`
                            : ""
                        }
                        <button type="button" class="ss-btn ss-btn--secondary ss-btn--sm" data-lib-relocate-toggle="${lib.id}" ${isBusy ? "disabled" : ""} title="${escapeHtml(tr("library_relocate", "Relocate Path"))}">
                          ${ICONS.folder}
                          <span>${escapeHtml(tr("library_relocate", "Relocate Path"))}</span>
                        </button>
                        <button type="button" class="ss-top-icon-btn" data-lib-delete="${lib.id}" ${isBusy ? "disabled" : ""} title="${escapeHtml(tr("library_remove", "Remove Profile"))}">
                          ${ICONS.trash}
                        </button>
                      </div>
                    </div>

                    ${
                      isRelocating
                        ? `
                          <div class="ss-lib-relocate-box">
                            <span class="ss-field-help">Relink this profile to its new folder or drive letter while preserving all tags, playlists, and likes.</span>
                            <div class="ss-input-group">
                              <input type="text" class="ss-input ss-mono" data-relocate-input value="${escapeHtml(relocatePathDraft)}" placeholder="e.g. D:\\All Music" />
                              <button type="button" class="ss-btn ss-btn--secondary ss-btn--sm" data-relocate-browse>${ICONS.folder}<span>${escapeHtml(tr("library_browse", "Browse..."))}</span></button>
                              <button type="button" class="ss-btn ss-btn--primary ss-btn--sm" data-relocate-save="${lib.id}" ${isBusy ? "disabled" : ""}>${escapeHtml(tr("common_save", "Save"))}</button>
                            </div>
                          </div>
                        `
                        : ""
                    }
                  </div>
                `;
              })
              .join("");

    libBackdrop.innerHTML = `
      <div class="ss-overlay-dialog" role="dialog" aria-modal="true" aria-label="${escapeHtml(tr("library_modal_title", "Music Library Profiles"))}">
        <div class="ss-overlay-head">
          <div class="ss-overlay-head-title-wrap">
            <span class="ss-overlay-head-icon">${ICONS.hardDrive}</span>
            <div>
              <div class="ss-overlay-title">${escapeHtml(tr("library_modal_title", "Music Library Profiles"))}</div>
              <div class="ss-overlay-subtitle">${escapeHtml(tr("library_modal_subtitle", "Switch between local folders and external drives without losing catalog data or likes."))}</div>
            </div>
          </div>
          <button type="button" class="ss-top-icon-btn" data-action="close" title="${escapeHtml(tr("common_close", "Close"))}">
            ${ICONS.x}
          </button>
        </div>

        <div class="ss-overlay-body">
          <div class="ss-safety-banner">
            ${ICONS.checkCircle}
            <span>${escapeHtml(tr("library_clear_warning", "Each library root is isolated. Switching or scanning a local folder never erases tracks, AI tags, or likes from disconnected external drives."))}</span>
          </div>

          <div class="ss-lib-list">${listHtml}</div>

          <div class="ss-lib-add-panel">
            <div class="ss-ov-field-label">${escapeHtml(tr("library_add_heading", "Add or Scan Folder"))}</div>
            <div class="ss-input-group">
              <input type="text" class="ss-input ss-mono" id="ssAddLibPathInput" value="${escapeHtml(addFolderDraft)}" placeholder="${escapeHtml(tr("library_path_placeholder", "e.g. C:\\Users\\Name\\Music\\2020s"))}" />
              <button type="button" class="ss-btn ss-btn--secondary" data-action="browse-add">
                ${ICONS.folder}
                <span>${escapeHtml(tr("library_browse", "Browse..."))}</span>
              </button>
            </div>
            <div style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap;">
              <span class="ss-field-help">Existing library profiles remain safely preserved in the database.</span>
              <button type="button" class="ss-btn ss-btn--primary" data-action="scan-add" ${busyId === "add" ? "disabled" : ""}>
                ${ICONS.plus}
                <span>${escapeHtml(busyId === "add" ? tr("studio_scanning", "Scanning...") : tr("library_add_scan", "Add & Scan Folder"))}</span>
              </button>
            </div>
          </div>
        </div>

        <div class="ss-overlay-foot">
          <button type="button" class="ss-btn ss-btn--secondary" data-action="close">${escapeHtml(tr("common_close", "Close"))}</button>
        </div>
      </div>
    `;
  }

  async function handleBrowseFolder(onPicked) {
    try {
      const res = await api.browseFolder();
      if (res?.directory) {
        onPicked(res.directory);
      }
    } catch (err) {
      showToast(err?.message || "Folder picker cancelled or unavailable", "info");
    }
  }

  async function handleActivate(id) {
    busyId = id;
    renderLibraryModal();
    try {
      await api.activateLibrary(id);
      const lib = libraries.find((l) => l.id === id);
      showToast(
        tr("toast_library_switched", `Switched active library to ${lib?.name || "Library"}`, {
          name: lib?.name || "Library",
        }),
        "ok"
      );
      store.emit("library:refresh");
      await refreshLibrariesList();
    } catch (err) {
      showToast(err?.message || "Failed to switch library", "error");
    } finally {
      busyId = null;
      renderLibraryModal();
    }
  }

  async function handleRescan(id) {
    const lib = libraries.find((l) => l.id === id);
    if (!lib?.root_path) return;
    busyId = id;
    renderLibraryModal();
    try {
      const res = await api.scan({ directory: lib.root_path, clear_previous: false });
      showToast(
        tr("toast_scan_done", `Scanned ${res?.scanned_count ?? 0} tracks`, {
          n: res?.scanned_count ?? 0,
        }),
        "ok"
      );
      store.emit("library:refresh");
      await refreshLibrariesList();
    } catch (err) {
      showToast(err?.message || "Scan failed", "error");
    } finally {
      busyId = null;
      renderLibraryModal();
    }
  }

  async function handleRelocateSave(id) {
    const newPath = relocatePathDraft.trim();
    if (!newPath) {
      showToast("Enter a valid folder path", "warn");
      return;
    }
    busyId = id;
    renderLibraryModal();
    try {
      const res = await api.relocateLibrary(id, newPath);
      showToast(`Relocated library (${res?.updated_tracks ?? 0} tracks relinked)`, "ok");
      relocateOpenId = null;
      store.emit("library:refresh");
      await refreshLibrariesList();
    } catch (err) {
      showToast(err?.message || "Failed to relocate library", "error");
    } finally {
      busyId = null;
      renderLibraryModal();
    }
  }

  async function handleDeleteLibrary(id) {
    const lib = libraries.find((l) => l.id === id);
    if (!lib) return;
    const confirmed = await showConfirm({
      title: `Remove "${lib.name}" from catalog?`,
      message: `This removes ${lib.track_count ?? 0} catalog entries for "${lib.name}" from SoundScope's database.\nYour audio files on disk are NEVER deleted, and all other library profiles remain untouched.`,
      confirmText: tr("library_remove", "Remove Profile"),
      cancelText: tr("common_cancel", "Cancel"),
      danger: true,
    });
    if (!confirmed) return;

    busyId = id;
    renderLibraryModal();
    try {
      await api.deleteLibrary(id);
      showToast(`Removed "${lib.name}" profile`, "ok");
      store.emit("library:refresh");
      await refreshLibrariesList();
    } catch (err) {
      showToast(err?.message || "Failed to remove library", "error");
    } finally {
      busyId = null;
      renderLibraryModal();
    }
  }

  async function handleAddAndScan() {
    const dir = addFolderDraft.trim();
    if (!dir) {
      showToast("Enter or browse for a music folder first", "warn");
      return;
    }
    busyId = "add";
    renderLibraryModal();
    try {
      const res = await api.scan({ directory: dir, clear_previous: false });
      addFolderDraft = "";
      showToast(
        tr("toast_scan_done", `Scanned ${res?.scanned_count ?? 0} tracks`, {
          n: res?.scanned_count ?? 0,
        }),
        "ok"
      );
      store.emit("library:refresh");
      await refreshLibrariesList();
    } catch (err) {
      showToast(err?.message || "Folder scan failed", "error");
    } finally {
      busyId = null;
      renderLibraryModal();
    }
  }

  function bindLibraryEvents() {
    if (!libBackdrop) return;

    libBackdrop.addEventListener("input", (e) => {
      if (e.target.id === "ssAddLibPathInput") {
        addFolderDraft = e.target.value;
      } else if (e.target.hasAttribute("data-relocate-input")) {
        relocatePathDraft = e.target.value;
      }
    });

    libBackdrop.addEventListener("click", (e) => {
      if (e.target === libBackdrop) {
        closeLibraryModal();
        return;
      }

      const actBtn = e.target.closest("[data-lib-activate]");
      if (actBtn) {
        handleActivate(Number(actBtn.dataset.libActivate));
        return;
      }

      const scanBtn = e.target.closest("[data-lib-scan]");
      if (scanBtn) {
        handleRescan(Number(scanBtn.dataset.libScan));
        return;
      }

      const relToggle = e.target.closest("[data-lib-relocate-toggle]");
      if (relToggle) {
        const id = Number(relToggle.dataset.libRelocateToggle);
        if (relocateOpenId === id) {
          relocateOpenId = null;
        } else {
          relocateOpenId = id;
          const lib = libraries.find((l) => l.id === id);
          relocatePathDraft = lib?.root_path || "";
        }
        renderLibraryModal();
        return;
      }

      if (e.target.closest("[data-relocate-browse]")) {
        handleBrowseFolder((dir) => {
          relocatePathDraft = dir;
          renderLibraryModal();
        });
        return;
      }

      const relSave = e.target.closest("[data-relocate-save]");
      if (relSave) {
        handleRelocateSave(Number(relSave.dataset.relocateSave));
        return;
      }

      const delBtn = e.target.closest("[data-lib-delete]");
      if (delBtn) {
        handleDeleteLibrary(Number(delBtn.dataset.libDelete));
        return;
      }

      const actionEl = e.target.closest("[data-action]");
      if (!actionEl) return;
      switch (actionEl.dataset.action) {
        case "close":
          closeLibraryModal();
          break;
        case "browse-add":
          handleBrowseFolder((dir) => {
            addFolderDraft = dir;
            renderLibraryModal();
          });
          break;
        case "scan-add":
          handleAddAndScan();
          break;
      }
    });
  }

  // --------------------------------------------------------------------------
  // B. CREATE / RENAME PLAYLIST MODAL
  // --------------------------------------------------------------------------
  let plBackdrop = null;
  let plMode = "create";
  let plPayload = null;
  let plSubmitting = false;

  function closePlaylistModal() {
    if (!plBackdrop) return;
    plBackdrop.remove();
    plBackdrop = null;
    plPayload = null;
  }

  function openPlaylistModal(mode = "create", payload = {}) {
    closePlaylistModal();
    plMode = mode;
    plPayload = payload || {};
    plSubmitting = false;

    const existing = plPayload.playlist || {};
    const initialName = mode === "rename" ? existing.name || "" : plPayload.defaultName || "";
    const initialDesc = mode === "rename" ? existing.description || "" : "";

    plBackdrop = document.createElement("div");
    plBackdrop.className = "ss-overlay-backdrop";
    plBackdrop.dataset.modalId = "playlist";
    plBackdrop.innerHTML = `
      <div class="ss-overlay-dialog is-sm" role="dialog" aria-modal="true" aria-label="${escapeHtml(
        mode === "rename"
          ? tr("playlist_edit_title", "Edit Playlist")
          : tr("playlist_create_title", "Create Playlist")
      )}">
        <div class="ss-overlay-head">
          <div class="ss-overlay-head-title-wrap">
            <span class="ss-overlay-head-icon">${ICONS.listMusic}</span>
            <div class="ss-overlay-title">${escapeHtml(
              mode === "rename"
                ? tr("playlist_edit_title", "Edit Playlist")
                : tr("playlist_create_title", "Create Playlist")
            )}</div>
          </div>
          <button type="button" class="ss-top-icon-btn" data-pl-close title="${escapeHtml(tr("common_close", "Close"))}">
            ${ICONS.x}
          </button>
        </div>

        <form class="ss-overlay-body" id="ssPlaylistForm">
          <div class="ss-field-group">
            <label class="ss-ov-field-label" for="ssPlaylistName">${escapeHtml(tr("playlist_name_label", "Playlist Name"))}</label>
            <input type="text" id="ssPlaylistName" class="ss-input" required maxlength="100" value="${escapeHtml(initialName)}" placeholder="${escapeHtml(tr("playlist_name_placeholder", "e.g. Late Night Drives, 2020s Essentials..."))}" />
          </div>

          <div class="ss-field-group">
            <label class="ss-ov-field-label" for="ssPlaylistDesc">${escapeHtml(tr("playlist_desc_label", "Description"))}</label>
            <textarea id="ssPlaylistDesc" class="ss-textarea" rows="3" placeholder="${escapeHtml(tr("playlist_desc_placeholder", "Optional notes..."))}">${escapeHtml(initialDesc)}</textarea>
          </div>
        </form>

        <div class="ss-overlay-foot">
          <button type="button" class="ss-btn ss-btn--secondary" data-pl-close>${escapeHtml(tr("common_cancel", "Cancel"))}</button>
          <button type="submit" form="ssPlaylistForm" class="ss-btn ss-btn--primary" id="ssPlaylistSubmitBtn">
            ${mode === "rename" ? ICONS.save : ICONS.plus}
            <span>${escapeHtml(
              mode === "rename"
                ? tr("playlist_save_btn", "Save Changes")
                : tr("playlist_create_btn", "Create Playlist")
            )}</span>
          </button>
        </div>
      </div>
    `;

    modalRootEl.appendChild(plBackdrop);

    const nameInput = plBackdrop.querySelector("#ssPlaylistName");
    const descInput = plBackdrop.querySelector("#ssPlaylistDesc");
    const form = plBackdrop.querySelector("#ssPlaylistForm");
    if (nameInput) {
      requestAnimationFrame(() => {
        nameInput.focus();
        nameInput.select();
      });
    }

    plBackdrop.addEventListener("click", (e) => {
      if (e.target === plBackdrop || e.target.closest("[data-pl-close]")) {
        closePlaylistModal();
      }
    });

    if (form) {
      form.addEventListener("submit", async (e) => {
        e.preventDefault();
        if (plSubmitting) return;
        const name = (nameInput?.value || "").trim();
        const description = (descInput?.value || "").trim();
        if (!name) return;

        plSubmitting = true;
        const submitBtn = plBackdrop?.querySelector("#ssPlaylistSubmitBtn");
        if (submitBtn) submitBtn.disabled = true;

        try {
          if (plMode === "rename" && existing.id) {
            await api.updatePlaylist(existing.id, { name, description });
            const playlists = await api.getPlaylists();
            store.setState({
              library: {
                playlists: Array.isArray(playlists) ? playlists : store.getState().library.playlists,
              },
            });
            store.emit("playlist:changed", { playlistId: existing.id });
            showToast(tr("toast_playlist_updated", "Playlist updated"), "ok");
            closePlaylistModal();
          } else {
            const created = await api.createPlaylist(name, description);
            const newId = created?.id ?? created?.playlist?.id;
            const trackIds = Array.isArray(plPayload?.trackIds) ? plPayload.trackIds : [];
            if (newId && trackIds.length > 0) {
              await api.addPlaylistTracks(newId, trackIds);
            }
            const playlists = await api.getPlaylists();
            store.setState({
              library: {
                playlists: Array.isArray(playlists) ? playlists : store.getState().library.playlists,
              },
            });
            showToast(tr("toast_playlist_created", "Playlist created"), "ok");
            const stay = Boolean(plPayload?.stayOnView);
            closePlaylistModal();
            if (newId && !stay) {
              navigate("playlist", { id: newId });
            }
          }
        } catch (err) {
          showToast(err?.message || "Could not save playlist", "error");
          plSubmitting = false;
          if (submitBtn) submitBtn.disabled = false;
        }
      });
    }
  }

  store.on("modal:open", ({ type, payload } = {}) => {
    if (type === "library") openLibraryModal();
    else if (type === "create-playlist") openPlaylistModal("create", payload);
    else if (type === "rename-playlist") openPlaylistModal("rename", payload);
  });

  store.on("modal:close", ({ modalId } = {}) => {
    if (!modalId || modalId === "library") closeLibraryModal();
    if (!modalId || modalId === "playlist") closePlaylistModal();
  });
}
