// SoundScope v3 — Toast Notification System & Accessible Confirm Dialog

import { escapeHtml, ICONS } from "../utils.js";
import { t } from "../i18n.js";

const TYPE_MAP = {
  ok: "success",
  success: "success",
  info: "info",
  warn: "warn",
  warning: "warn",
  error: "error",
  danger: "error"
};

const TYPE_ICONS = {
  success: ICONS.checkCircle,
  info: ICONS.info,
  warn: ICONS.alertCircle,
  error: ICONS.alertCircle
};

export function showToast(msg, type = "info", duration = 3800) {
  const root = document.getElementById("ssToastRoot");
  if (!root || !msg) return;

  const normalized = TYPE_MAP[type] || "info";
  const toast = document.createElement("div");
  toast.className = `ss-toast ss-toast--${normalized}`;
  toast.setAttribute("role", normalized === "error" ? "alert" : "status");
  toast.innerHTML = `
    <span class="ss-toast-icon">${TYPE_ICONS[normalized] || ICONS.info}</span>
    <span class="ss-toast-msg">${escapeHtml(msg)}</span>
    <button type="button" class="ss-toast-close" aria-label="${escapeHtml(t("common_close"))}">${ICONS.x}</button>
  `;

  // Cap visible stack to 4
  while (root.children.length >= 4) {
    root.firstElementChild?.remove();
  }

  let closed = false;
  const dismiss = () => {
    if (closed) return;
    closed = true;
    toast.classList.add("is-leaving");
    setTimeout(() => toast.remove(), 180);
  };

  toast.querySelector(".ss-toast-close")?.addEventListener("click", dismiss);
  root.appendChild(toast);
  requestAnimationFrame(() => toast.classList.add("is-visible"));

  if (duration > 0) {
    setTimeout(dismiss, duration);
  }
  return dismiss;
}

export function showConfirm({
  title = "",
  message = "",
  confirmText = null,
  cancelText = null,
  danger = false
} = {}) {
  const modalRoot = document.getElementById("ssModalRoot");
  if (!modalRoot) {
    return Promise.resolve(false);
  }

  return new Promise((resolve) => {
    const backdrop = document.createElement("div");
    backdrop.className = "ss-modal-backdrop ss-confirm-backdrop";
    backdrop.dataset.modalId = "confirm";
    backdrop.innerHTML = `
      <div class="ss-modal ss-modal--sm" role="alertdialog" aria-modal="true" aria-labelledby="ssConfirmTitle">
        <div class="ss-modal-header">
          <h3 id="ssConfirmTitle" class="ss-modal-title">${escapeHtml(title || t("common_confirm"))}</h3>
          <button type="button" class="ss-btn-icon" data-confirm-action="cancel" aria-label="${escapeHtml(t("common_close"))}">${ICONS.x}</button>
        </div>
        <div class="ss-modal-body">
          <p class="ss-confirm-message">${escapeHtml(message)}</p>
        </div>
        <div class="ss-modal-footer">
          <button type="button" class="ss-btn ss-btn--secondary" data-confirm-action="cancel">${escapeHtml(cancelText || t("common_cancel"))}</button>
          <button type="button" class="ss-btn ${danger ? "ss-btn--danger" : "ss-btn--primary"}" data-confirm-action="confirm">${escapeHtml(confirmText || t("common_confirm"))}</button>
        </div>
      </div>
    `;

    let settled = false;
    const finish = (accepted) => {
      if (settled) return;
      settled = true;
      document.removeEventListener("keydown", onKeyDown, true);
      backdrop.remove();
      resolve(accepted);
    };

    const onKeyDown = (e) => {
      if (e.key === "Escape") {
        e.preventDefault();
        e.stopPropagation();
        finish(false);
      } else if (e.key === "Enter" && document.activeElement?.dataset?.confirmAction !== "cancel") {
        e.preventDefault();
        e.stopPropagation();
        finish(true);
      }
    };

    backdrop.addEventListener("click", (e) => {
      if (e.target === backdrop) {
        finish(false);
        return;
      }
      const btn = e.target.closest("[data-confirm-action]");
      if (!btn) return;
      finish(btn.dataset.confirmAction === "confirm");
    });

    document.addEventListener("keydown", onKeyDown, true);
    modalRoot.appendChild(backdrop);

    const focusBtn = backdrop.querySelector(danger ? '[data-confirm-action="cancel"]' : '[data-confirm-action="confirm"]');
    focusBtn?.focus();
  });
}
