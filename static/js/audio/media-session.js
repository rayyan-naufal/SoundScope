// SoundScope v3 — Media Session API Integration
// Powers Windows hardware media keys, lockscreen / system tray flyout artwork, and seek scrubbing.

import { store } from '../state.js';
import { coverUrl } from '../api.js';

let initialized = false;
let lastTrackId = null;
let lastPositionUpdate = 0;

function toAbsoluteUrl(path) {
  try {
    return new URL(path, window.location.origin).href;
  } catch {
    return path;
  }
}

function updateMetadata(track) {
  if (!('mediaSession' in navigator) || typeof MediaMetadata === 'undefined') return;
  if (!track) {
    navigator.mediaSession.metadata = null;
    return;
  }

  const artSrc = track.has_cover
    ? toAbsoluteUrl(coverUrl(track))
    : toAbsoluteUrl('/icon-512x512.png');

  const artwork = [
    { src: artSrc, sizes: '512x512', type: track.has_cover ? 'image/jpeg' : 'image/png' },
  ];

  try {
    navigator.mediaSession.metadata = new MediaMetadata({
      title: track.title || track.file_name || 'Unknown Track',
      artist: track.artist || 'Unknown Artist',
      album: track.album || 'SoundScope',
      artwork,
    });
  } catch {
    // Ignore browser MediaMetadata validation quirks
  }
}

function updatePositionState(player, force = false) {
  if (!('mediaSession' in navigator) || typeof navigator.mediaSession.setPositionState !== 'function') {
    return;
  }
  const now = performance.now();
  if (!force && now - lastPositionUpdate < 1000) return;

  const duration = Number(player.duration);
  const position = Number(player.currentTime);
  const playbackRate = Number(player.speed) || 1.0;

  if (!Number.isFinite(duration) || duration <= 0) return;
  const safePos = Math.max(0, Math.min(duration, Number.isFinite(position) ? position : 0));

  try {
    navigator.mediaSession.setPositionState({
      duration,
      playbackRate: Math.max(0.25, Math.min(4, playbackRate)),
      position: safePos,
    });
    lastPositionUpdate = now;
  } catch {
    // Some browsers throw if metadata isn't fully ready
  }
}

export function initMediaSession(audioEngine) {
  if (initialized || !('mediaSession' in navigator)) return;
  initialized = true;

  const bindAction = (action, handler) => {
    try {
      navigator.mediaSession.setActionHandler(action, handler);
    } catch {
      // Unsupported media action on this platform
    }
  };

  bindAction('play', () => audioEngine.play());
  bindAction('pause', () => audioEngine.pause());
  bindAction('stop', () => audioEngine.pause());
  bindAction('previoustrack', () => audioEngine.prev());
  bindAction('nexttrack', () => audioEngine.next());
  bindAction('seekbackward', (details) => {
    audioEngine.seekDelta(-(details?.seekOffset || 10));
  });
  bindAction('seekforward', (details) => {
    audioEngine.seekDelta(details?.seekOffset || 10);
  });
  bindAction('seekto', (details) => {
    if (details && Number.isFinite(details.seekTime)) {
      audioEngine.seek(details.seekTime);
    }
  });

  store.subscribe((state) => {
    const player = state.player;
    const track = player.currentTrackId != null
      ? state.library.tracksById.get(player.currentTrackId) || null
      : null;

    if (player.currentTrackId !== lastTrackId) {
      lastTrackId = player.currentTrackId;
      updateMetadata(track);
      updatePositionState(player, true);
    }

    navigator.mediaSession.playbackState = !track
      ? 'none'
      : player.isPlaying
        ? 'playing'
        : 'paused';

    if (track && player.duration > 0) {
      updatePositionState(player, false);
    }
  });
}
