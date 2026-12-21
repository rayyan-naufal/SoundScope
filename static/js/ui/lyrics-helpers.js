// SoundScope v3 — Shared helpers for multi-provider online synced lyrics

export const LYRICS_PROVIDERS = [
  { id: 'local', label: 'Local' },
  { id: 'lrclib', label: 'LRCLIB' },
  { id: 'netease', label: 'NetEase' },
  { id: 'kugou', label: 'KuGou' },
  { id: 'lyrics_ovh', label: 'Lyrics.ovh' },
];

export function formatDeltaSec(delta) {
  if (delta === null || delta === undefined || !Number.isFinite(Number(delta))) return 'Δ —';
  const n = Number(delta);
  const sign = n > 0 ? '+' : '';
  return `Δ ${sign}${n.toFixed(1)}s`;
}

export function formatOffsetLabel(offsetMs) {
  const n = Number(offsetMs) || 0;
  if (n === 0) return '0.0s';
  const sec = n / 1000;
  return `${sec > 0 ? '+' : ''}${sec.toFixed(1)}s`;
}

function parseRawLrcBase(raw) {
  const normalized = String(raw || '').replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').replace(/\r/g, '\n').trim();
  if (!normalized) return { baseOffsetMs: 0, cleanRaw: '', lines: [] };
  const tsRe = /\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]/g;
  const metaRe = /^\s*\[(ar|ti|al|by|re|ve|length|tool|au|id|total|sign|hash):.*\]\s*$/i;
  const offsetRe = /^\s*\[offset:\s*([+-]?\d+)\s*\]\s*$/i;
  let baseOffsetMs = 0;
  const kept = [];
  const lines = [];
  for (const rawLine of normalized.split('\n')) {
    const offMatch = rawLine.match(offsetRe);
    if (offMatch) {
      const parsed = parseInt(offMatch[1], 10);
      if (Number.isFinite(parsed)) baseOffsetMs = parsed;
      continue;
    }
    kept.push(rawLine);
    if (metaRe.test(rawLine)) continue;
    const matches = [...rawLine.matchAll(tsRe)];
    if (matches.length === 0) continue;
    const text = rawLine.replace(tsRe, '').trim();
    for (const m of matches) {
      const mins = parseInt(m[1], 10) || 0;
      const secs = parseInt(m[2], 10) || 0;
      const fracStr = m[3] || '';
      const frac = fracStr.length === 1
        ? (parseInt(fracStr, 10) || 0) / 10
        : fracStr.length === 2
          ? (parseInt(fracStr, 10) || 0) / 100
          : fracStr.length >= 3
            ? (parseInt(fracStr, 10) || 0) / 1000
            : 0;
      const time = Number(Math.max(0, mins * 60 + secs + frac).toFixed(3));
      lines.push({ time, text });
    }
  }
  lines.sort((a, b) => a.time - b.time);
  return { baseOffsetMs, cleanRaw: kept.join('\n').trim(), lines };
}

export function snapshotBaseLyrics(data) {
  if (!data) return null;
  if (Array.isArray(data._baseLines)) return data;
  const raw = String(data.raw_lrc || '');
  const hasExplicitOffset = Number(data.offset_ms) || 0;
  if (data.synced && /\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\]/.test(raw)) {
    const parsed = parseRawLrcBase(raw);
    if (parsed.lines.length > 0) {
      // Lossless base timestamps directly from raw_lrc (immune to 0.0s clamping!)
      const effectiveOffsetMs = hasExplicitOffset !== 0 ? hasExplicitOffset : parsed.baseOffsetMs;
      return {
        ...data,
        raw_lrc: parsed.cleanRaw,
        offset_ms: effectiveOffsetMs,
        _baseLines: parsed.lines,
      };
    }
  }
  const origOffsetSec = hasExplicitOffset / 1000;
  const baseLines = Array.isArray(data.lines)
    ? data.lines.map((ln) => ({
        ...ln,
        time: typeof ln.time === 'number' ? Math.max(0, Number((ln.time - origOffsetSec).toFixed(3))) : ln.time,
      }))
    : [];
  return {
    ...data,
    offset_ms: hasExplicitOffset,
    _baseLines: baseLines,
  };
}

export function shiftLyricsOffset(data, nextOffsetMs) {
  const base = snapshotBaseLyrics(data);
  if (!base) return null;
  const clamped = Math.max(-30000, Math.min(30000, Math.round(Number(nextOffsetMs) || 0)));
  const shiftSec = clamped / 1000;
  const shiftedLines = (base._baseLines || []).map((ln) => ({
    ...ln,
    time: typeof ln.time === 'number' ? Math.max(0, Number((ln.time + shiftSec).toFixed(3))) : ln.time,
  }));
  return {
    ...base,
    offset_ms: clamped,
    lines: shiftedLines,
  };
}

export function buildSaveLyricsPayload(data) {
  if (!data) return null;
  const raw = (data.raw_lrc || '').trim();
  const isLrc = data.synced && (/\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\]/.test(raw) || (data._baseLines || data.lines || []).length > 0);
  let lrcText = '';
  if (isLrc) {
    if (/\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\]/.test(raw)) {
      lrcText = raw;
    } else {
      const lines = data._baseLines || data.lines || [];
      lrcText = lines
        .filter((ln) => typeof ln.time === 'number')
        .map((ln) => {
          const m = Math.floor(ln.time / 60);
          const s = (ln.time % 60).toFixed(2).padStart(5, '0');
          return `[${String(m).padStart(2, '0')}:${s}] ${ln.text || ''}`;
        })
        .join('\n');
    }
  }
  const provider = data.source_provider || data.provider || (data.source !== 'lrc' && data.source !== 'uslt' && data.source !== 'sylt' && data.source !== 'none' ? data.source : 'local');
  return {
    lrc: lrcText,
    plain: (data.plain || '').trim(),
    source_provider: provider,
    offset_ms: Number(data.offset_ms) || 0,
  };
}

export function providerBadgeText(data, tFn) {
  if (!data || !data.has_lyrics) return '';
  const syncText = data.synced ? tFn('lyrics_synced_badge') : tFn('lyrics_no_sync_badge');
  const src = data.source_provider || data.provider || '';
  const nice = LYRICS_PROVIDERS.find((p) => p.id === src)?.label || '';
  if (nice && src !== 'local') {
    return `${nice} · ${syncText}`;
  }
  return data.synced ? tFn('lyrics_synced_badge') : tFn('lyrics_plain_badge');
}

export function getDefaultLyricsProvider(state) {
  const raw = String(state?.settings?.lyrics_provider || 'lrclib').trim().toLowerCase();
  return LYRICS_PROVIDERS.some((p) => p.id === raw) ? raw : 'lrclib';
}

export async function resolveDefaultLyrics(api, trackId, defaultProvider) {
  const provider = LYRICS_PROVIDERS.some((p) => p.id === defaultProvider) ? defaultProvider : 'lrclib';
  const isOnline = typeof navigator === 'undefined' ? true : navigator.onLine !== false;

  if (provider !== 'local' && isOnline) {
    try {
      const res = await api.fetchOnlineLyrics(trackId, { provider, offsetMs: 0 });
      if (res && res.has_lyrics) {
        return {
          data: snapshotBaseLyrics({
            ...res,
            _isOnlinePreview: true,
            _candidateId: res.candidate_id || '',
          }),
          provider: res.source_provider || provider,
          fallbackToLocal: false,
        };
      }
    } catch {
      // Offline, timeout, or provider error — fall back to local lyrics
    }
  }

  const raw = await api.getLyrics(trackId);
  return {
    data: snapshotBaseLyrics(raw),
    provider: 'local',
    fallbackToLocal: provider !== 'local',
  };
}
