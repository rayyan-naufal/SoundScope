// SoundScope v3 — High-DPI 60fps Canvas Audio Visualizer
// Modes: 'bars' (64 log-spaced tapered bars), 'wave' (multi-layer glowing ribbon),
//        'halo' (concentric radial frequency halo), 'minimal' (audiophile hairline meter).
// Auto-pauses rAF when audio is paused & settled, tab hidden, or prefers-reduced-motion.

const VALID_MODES = new Set(['bars', 'wave', 'halo', 'minimal']);

function readAmbientRgb() {
  const raw = getComputedStyle(document.documentElement)
    .getPropertyValue('--ambient-rgb')
    .trim();
  if (!raw) return [229, 160, 60];
  const parts = raw.split(',').map((n) => parseInt(n.trim(), 10));
  if (parts.length === 3 && parts.every((n) => Number.isFinite(n))) return parts;
  return [229, 160, 60];
}

function readThemeIsLight() {
  return document.documentElement.getAttribute('data-theme') === 'light';
}

export function createVisualizer(canvasEl, getAnalyser) {
  if (!canvasEl) {
    return { setMode() {}, start() {}, stop() {}, resize() {}, destroy() {} };
  }

  const ctx = canvasEl.getContext('2d', { alpha: true });
  const reducedMotionQuery = window.matchMedia
    ? window.matchMedia('(prefers-reduced-motion: reduce)')
    : { matches: false };

  let mode = 'bars';
  let active = false;
  let rafId = null;
  let destroyed = false;
  let width = 0;
  let height = 0;
  let dpr = 1;

  // Buffers allocated lazily to match AnalyserNode.frequencyBinCount
  let freqData = null;
  let timeData = null;

  // Smoothed state for graceful decay when paused
  const BAR_COUNT = 64;
  const barLevels = new Float32Array(BAR_COUNT);
  const peakLevels = new Float32Array(BAR_COUNT);
  const HALO_BINS = 96;
  const haloLevels = new Float32Array(HALO_BINS);
  let smoothRms = 0;
  let phase = 0;

  let cachedRgb = readAmbientRgb();
  let cachedLight = readThemeIsLight();
  let lastStyleRead = 0;

  // Precompute log-spaced bin edges for 64 musical frequency bands
  let logMapBinCount = 0;
  let barBinRanges = [];
  let haloBinRanges = [];

  function buildLogMap(binCount, sampleRate = 48000) {
    logMapBinCount = binCount;
    const nyquist = sampleRate / 2;
    const minFreq = 32;
    const maxFreq = Math.min(16500, nyquist * 0.92);

    const makeRanges = (count) => {
      const ranges = [];
      for (let i = 0; i < count; i++) {
        const f0 = minFreq * Math.pow(maxFreq / minFreq, i / count);
        const f1 = minFreq * Math.pow(maxFreq / minFreq, (i + 1) / count);
        const b0 = Math.max(1, Math.floor((f0 / nyquist) * binCount));
        const b1 = Math.min(binCount - 1, Math.max(b0 + 1, Math.ceil((f1 / nyquist) * binCount)));
        ranges.push([b0, b1]);
      }
      return ranges;
    };

    barBinRanges = makeRanges(BAR_COUNT);
    haloBinRanges = makeRanges(HALO_BINS);
  }

  function resize() {
    if (destroyed || !canvasEl) return;
    const rect = canvasEl.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return;
    dpr = Math.min(window.devicePixelRatio || 1, 2);
    width = rect.width;
    height = rect.height;
    const targetW = Math.max(1, Math.round(width * dpr));
    const targetH = Math.max(1, Math.round(height * dpr));
    if (canvasEl.width !== targetW || canvasEl.height !== targetH) {
      canvasEl.width = targetW;
      canvasEl.height = targetH;
    }
    if (!active) {
      renderStaticFrame();
    }
  }

  const ro = typeof ResizeObserver !== 'undefined'
    ? new ResizeObserver(() => resize())
    : null;
  if (ro) ro.observe(canvasEl);

  function ensureBuffers(analyser) {
    if (!analyser) return false;
    const count = analyser.frequencyBinCount;
    if (!freqData || freqData.length !== count) {
      freqData = new Uint8Array(count);
      timeData = new Uint8Array(analyser.fftSize);
      const sr = analyser.context?.sampleRate || 48000;
      buildLogMap(count, sr);
    }
    return true;
  }

  function renderStaticFrame() {
    if (!ctx || width <= 0 || height <= 0) return;
    cachedRgb = readAmbientRgb();
    cachedLight = readThemeIsLight();
    const [r, g, b] = cachedRgb;
    ctx.save();
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, width, height);

    if (mode === 'halo') {
      const cx = width / 2;
      const cy = height / 2;
      const radius = Math.min(width, height) * 0.36;
      ctx.beginPath();
      ctx.arc(cx, cy, radius, 0, Math.PI * 2);
      ctx.strokeStyle = `rgba(${r}, ${g}, ${b}, ${cachedLight ? 0.28 : 0.22})`;
      ctx.lineWidth = 1.5;
      ctx.stroke();
    } else {
      const midY = mode === 'bars' ? height * 0.82 : height * 0.5;
      const grad = ctx.createLinearGradient(0, 0, width, 0);
      grad.addColorStop(0, `rgba(${r}, ${g}, ${b}, 0)`);
      grad.addColorStop(0.5, `rgba(${r}, ${g}, ${b}, ${cachedLight ? 0.36 : 0.32})`);
      grad.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);
      ctx.beginPath();
      ctx.moveTo(0, midY);
      ctx.lineTo(width, midY);
      ctx.strokeStyle = grad;
      ctx.lineWidth = 1.25;
      ctx.stroke();
    }
    ctx.restore();
  }

  function drawBars(r, g, b, isLight, hasSignal) {
    const padX = Math.max(8, width * 0.03);
    const usableW = Math.max(10, width - padX * 2);
    const baselineY = height * 0.82;
    const maxBarH = height * 0.72;
    const step = usableW / BAR_COUNT;
    const barW = Math.max(2, step * 0.56);

    let maxEnergy = 0;

    for (let i = 0; i < BAR_COUNT; i++) {
      let target = 0;
      if (hasSignal && freqData && barBinRanges[i]) {
        const [b0, b1] = barBinRanges[i];
        let sum = 0;
        for (let k = b0; k < b1; k++) sum += freqData[k];
        const avg = sum / Math.max(1, b1 - b0) / 255;
        // Subtle treble tilt so high frequencies remain visible and lively
        const tilt = 0.85 + (i / BAR_COUNT) * 0.48;
        target = Math.min(1, Math.pow(avg * tilt, 1.18));
      }

      // Fast attack, silky exponential release
      if (target > barLevels[i]) {
        barLevels[i] += (target - barLevels[i]) * 0.42;
      } else {
        barLevels[i] *= 0.88;
        if (barLevels[i] < 0.004) barLevels[i] = 0;
      }

      if (barLevels[i] > peakLevels[i]) {
        peakLevels[i] = barLevels[i];
      } else {
        peakLevels[i] = Math.max(0, peakLevels[i] - 0.0085);
      }

      if (barLevels[i] > maxEnergy) maxEnergy = barLevels[i];
      if (peakLevels[i] > maxEnergy) maxEnergy = peakLevels[i];

      const x = padX + i * step + (step - barW) / 2;
      const h = Math.max(2, barLevels[i] * maxBarH);
      const y = baselineY - h;

      // Tapered vertical gradient bar
      const grad = ctx.createLinearGradient(0, y, 0, baselineY);
      const topAlpha = isLight ? 0.92 : 0.95;
      const botAlpha = isLight ? 0.22 : 0.25;
      grad.addColorStop(0, isLight
        ? `rgba(${Math.max(0, r - 18)}, ${Math.max(0, g - 18)}, ${Math.max(0, b - 18)}, ${topAlpha})`
        : `rgba(${Math.min(255, r + 42)}, ${Math.min(255, g + 34)}, ${Math.min(255, b + 24)}, ${topAlpha})`);
      grad.addColorStop(0.55, `rgba(${r}, ${g}, ${b}, 0.72)`);
      grad.addColorStop(1, `rgba(${r}, ${g}, ${b}, ${botAlpha})`);

      ctx.fillStyle = grad;
      const rad = Math.min(barW / 2, 3);
      ctx.beginPath();
      ctx.roundRect(x, y, barW, h, [rad, rad, 1, 1]);
      ctx.fill();

      // Soft reflection below baseline
      if (h > 4) {
        const reflH = Math.min(height - baselineY - 2, h * 0.24);
        const reflGrad = ctx.createLinearGradient(0, baselineY + 2, 0, baselineY + 2 + reflH);
        reflGrad.addColorStop(0, `rgba(${r}, ${g}, ${b}, ${isLight ? 0.14 : 0.18})`);
        reflGrad.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);
        ctx.fillStyle = reflGrad;
        ctx.fillRect(x, baselineY + 2, barW, reflH);
      }

      // Peak-hold micro cap
      if (peakLevels[i] > 0.04) {
        const peakY = baselineY - peakLevels[i] * maxBarH - 3.5;
        ctx.fillStyle = isLight
          ? `rgba(${r}, ${g}, ${b}, 0.85)`
          : `rgba(243, 239, 234, ${Math.min(0.85, 0.25 + peakLevels[i] * 0.7)})`;
        ctx.fillRect(x, peakY, barW, 1.8);
      }
    }

    // Subtle baseline hairline
    const baseGrad = ctx.createLinearGradient(padX, 0, width - padX, 0);
    baseGrad.addColorStop(0, `rgba(${r}, ${g}, ${b}, 0)`);
    baseGrad.addColorStop(0.5, `rgba(${r}, ${g}, ${b}, 0.24)`);
    baseGrad.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);
    ctx.fillStyle = baseGrad;
    ctx.fillRect(padX, baselineY + 0.5, usableW, 1);

    return maxEnergy;
  }

  function drawWave(r, g, b, isLight, hasSignal) {
    const midY = height / 2;
    const samples = 96;
    const pts = new Float32Array(samples);
    let rms = 0;

    if (hasSignal && timeData) {
      const stride = Math.max(1, Math.floor(timeData.length / samples));
      for (let i = 0; i < samples; i++) {
        const raw = (timeData[i * stride] - 128) / 128;
        rms += raw * raw;
        // Hann taper at left/right 15% edges for floating elegance
        const t = i / (samples - 1);
        const edge = Math.sin(Math.PI * t);
        const env = Math.pow(edge, 0.55);
        pts[i] = raw * env;
      }
      rms = Math.sqrt(rms / samples);
    }

    smoothRms += (rms - smoothRms) * (rms > smoothRms ? 0.35 : 0.14);
    if (smoothRms < 0.002) smoothRms = 0;

    const amp = height * 0.42;

    const strokeRibbon = (scaleY, offsetY, lineW, strokeStyle, shadowBlur = 0) => {
      ctx.save();
      ctx.beginPath();
      const stepX = width / (samples - 1);
      const allowDrift = hasSignal && !reducedMotionQuery.matches;
      for (let i = 0; i < samples; i++) {
        const x = i * stepX;
        const drift = allowDrift
          ? Math.sin(phase * 1.4 + i * 0.14) * smoothRms * 10
          : 0;
        const y = midY + offsetY + (pts[i] * amp * scaleY) + drift * Math.sin((i / (samples - 1)) * Math.PI);
        if (i === 0) {
          ctx.moveTo(x, y);
        } else {
          const prevX = (i - 1) * stepX;
          const prevDrift = allowDrift
            ? Math.sin(phase * 1.4 + (i - 1) * 0.14) * smoothRms * 10
            : 0;
          const prevY = midY + offsetY + (pts[i - 1] * amp * scaleY) + prevDrift * Math.sin(((i - 1) / (samples - 1)) * Math.PI);
          const cx = (prevX + x) / 2;
          const cy = (prevY + y) / 2;
          ctx.quadraticCurveTo(prevX, prevY, cx, cy);
        }
      }
      ctx.lineWidth = lineW;
      ctx.strokeStyle = strokeStyle;
      if (shadowBlur > 0) {
        ctx.shadowColor = `rgba(${r}, ${g}, ${b}, 0.55)`;
        ctx.shadowBlur = shadowBlur;
      }
      ctx.stroke();
      ctx.restore();
    };

    const gradWide = ctx.createLinearGradient(0, 0, width, 0);
    gradWide.addColorStop(0, `rgba(${r}, ${g}, ${b}, 0)`);
    gradWide.addColorStop(0.25, `rgba(${r}, ${g}, ${b}, 0.22)`);
    gradWide.addColorStop(0.5, `rgba(${r}, ${g}, ${b}, 0.36)`);
    gradWide.addColorStop(0.75, `rgba(${r}, ${g}, ${b}, 0.22)`);
    gradWide.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);

    const gradMid = ctx.createLinearGradient(0, 0, width, 0);
    gradMid.addColorStop(0, `rgba(${r}, ${g}, ${b}, 0)`);
    gradMid.addColorStop(0.2, `rgba(${r}, ${g}, ${b}, 0.65)`);
    gradMid.addColorStop(0.5, `rgba(${Math.min(255, r + 40)}, ${Math.min(255, g + 35)}, ${Math.min(255, b + 20)}, 0.9)`);
    gradMid.addColorStop(0.8, `rgba(${r}, ${g}, ${b}, 0.65)`);
    gradMid.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);

    const coreColor = isLight
      ? `rgba(${Math.max(0, r - 30)}, ${Math.max(0, g - 30)}, ${Math.max(0, b - 30)}, 0.85)`
      : `rgba(243, 239, 234, ${Math.min(0.92, 0.35 + smoothRms * 2.4)})`;

    // 3 layered glowing ribbons
    strokeRibbon(1.22, 0, 8, gradWide, 14);
    strokeRibbon(-0.62, 0, 2.2, `rgba(${r}, ${g}, ${b}, 0.32)`, 0);
    strokeRibbon(1.0, 0, 2.4, gradMid, 6);
    strokeRibbon(0.84, 0, 1.1, coreColor, 0);

    return smoothRms;
  }

  function drawHalo(r, g, b, isLight, hasSignal) {
    const cx = width / 2;
    const cy = height / 2;
    const minDim = Math.min(width, height);
    const maxOuterRadius = minDim * 0.47;
    const baseRadius = minDim * 0.34;
    const maxSpeak = Math.max(0, Math.min(minDim * 0.14, maxOuterRadius - baseRadius - 6));

    let bassSum = 0;
    let maxEnergy = 0;

    for (let i = 0; i < HALO_BINS; i++) {
      // Symmetrical mirroring around the circle looks architectural and organic
      const mirrorIdx = i < HALO_BINS / 2 ? i * 2 : (HALO_BINS - 1 - i) * 2;
      const range = haloBinRanges[Math.min(HALO_BINS - 1, mirrorIdx)];
      let target = 0;
      if (hasSignal && freqData && range) {
        const [b0, b1] = range;
        let sum = 0;
        for (let k = b0; k < b1; k++) sum += freqData[k];
        const avg = sum / Math.max(1, b1 - b0) / 255;
        target = Math.min(1, Math.pow(avg * 1.05, 1.25));
        if (i < 10) bassSum += target;
      }

      if (target > haloLevels[i]) {
        haloLevels[i] += (target - haloLevels[i]) * 0.36;
      } else {
        haloLevels[i] *= 0.89;
        if (haloLevels[i] < 0.004) haloLevels[i] = 0;
      }
      if (haloLevels[i] > maxEnergy) maxEnergy = haloLevels[i];
    }

    const bassPulse = (bassSum / 10) * 14;
    const rInner = Math.min(baseRadius + bassPulse * 0.45, maxOuterRadius - 8);
    const maxSpokeLen = Math.max(0, maxOuterRadius - rInner - 2);

    // Outer ambient bloom (clamped inside canvas bounds so edges never clip)
    const bloomRadius = Math.min(minDim * 0.49, rInner + maxSpeak * 1.25);
    const bloom = ctx.createRadialGradient(cx, cy, rInner * 0.72, cx, cy, bloomRadius);
    bloom.addColorStop(0, `rgba(${r}, ${g}, ${b}, 0)`);
    bloom.addColorStop(0.55, `rgba(${r}, ${g}, ${b}, ${Math.min(0.28, 0.06 + maxEnergy * 0.22)})`);
    bloom.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);
    ctx.fillStyle = bloom;
    ctx.beginPath();
    ctx.arc(cx, cy, bloomRadius, 0, Math.PI * 2);
    ctx.fill();

    // Inner precision hairline circle
    ctx.beginPath();
    ctx.arc(cx, cy, rInner, 0, Math.PI * 2);
    ctx.strokeStyle = `rgba(${r}, ${g}, ${b}, ${isLight ? 0.34 : 0.28})`;
    ctx.lineWidth = 1.25;
    ctx.stroke();

    // Radial frequency spokes + smooth closed outer contour
    const outerPts = [];
    for (let i = 0; i < HALO_BINS; i++) {
      const angle = (i / HALO_BINS) * Math.PI * 2 - Math.PI / 2 + phase * 0.08;
      const len = Math.min(maxSpokeLen, 3 + haloLevels[i] * maxSpeak);
      const x1 = cx + Math.cos(angle) * (rInner + 2);
      const y1 = cy + Math.sin(angle) * (rInner + 2);
      const x2 = cx + Math.cos(angle) * (rInner + 2 + len);
      const y2 = cy + Math.sin(angle) * (rInner + 2 + len);
      outerPts.push([x2, y2]);

      ctx.beginPath();
      ctx.moveTo(x1, y1);
      ctx.lineTo(x2, y2);
      ctx.strokeStyle = `rgba(${r}, ${g}, ${b}, ${0.22 + haloLevels[i] * 0.68})`;
      ctx.lineWidth = 1.6;
      ctx.lineCap = 'round';
      ctx.stroke();
    }

    // Smooth closed halo envelope
    if (outerPts.length > 2) {
      ctx.beginPath();
      const firstMidX = (outerPts[outerPts.length - 1][0] + outerPts[0][0]) / 2;
      const firstMidY = (outerPts[outerPts.length - 1][1] + outerPts[0][1]) / 2;
      ctx.moveTo(firstMidX, firstMidY);
      for (let i = 0; i < outerPts.length; i++) {
        const next = outerPts[(i + 1) % outerPts.length];
        const mx = (outerPts[i][0] + next[0]) / 2;
        const my = (outerPts[i][1] + next[1]) / 2;
        ctx.quadraticCurveTo(outerPts[i][0], outerPts[i][1], mx, my);
      }
      ctx.closePath();
      ctx.strokeStyle = isLight
        ? `rgba(${r}, ${g}, ${b}, 0.65)`
        : `rgba(243, 239, 234, ${Math.min(0.7, 0.14 + maxEnergy * 0.55)})`;
      ctx.lineWidth = 1.2;
      ctx.stroke();
    }

    return maxEnergy;
  }

  function drawMinimal(r, g, b, isLight, hasSignal) {
    let rms = 0;
    if (hasSignal && timeData) {
      for (let i = 0; i < timeData.length; i += 4) {
        const v = (timeData[i] - 128) / 128;
        rms += v * v;
      }
      rms = Math.sqrt(rms / (timeData.length / 4));
    }
    smoothRms += (rms - smoothRms) * (rms > smoothRms ? 0.35 : 0.12);
    if (smoothRms < 0.002) smoothRms = 0;

    const midY = height / 2;
    const span = width * (0.35 + Math.min(0.62, smoothRms * 2.8));
    const x0 = (width - span) / 2;
    const x1 = x0 + span;

    // Soft center energy halo
    const glowR = Math.max(18, 22 + smoothRms * 120);
    const orb = ctx.createRadialGradient(width / 2, midY, 0, width / 2, midY, glowR);
    orb.addColorStop(0, `rgba(${r}, ${g}, ${b}, ${Math.min(0.45, 0.1 + smoothRms * 1.4)})`);
    orb.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);
    ctx.fillStyle = orb;
    ctx.fillRect(0, 0, width, height);

    // Precision horizontal hairline expanding with dynamic energy
    const lineGrad = ctx.createLinearGradient(x0, 0, x1, 0);
    lineGrad.addColorStop(0, `rgba(${r}, ${g}, ${b}, 0)`);
    lineGrad.addColorStop(0.5, isLight
      ? `rgba(${r}, ${g}, ${b}, 0.9)`
      : `rgba(${Math.min(255, r + 48)}, ${Math.min(255, g + 38)}, ${Math.min(255, b + 28)}, ${0.45 + Math.min(0.55, smoothRms * 2.5)})`);
    lineGrad.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`);

    ctx.beginPath();
    ctx.moveTo(x0, midY);
    ctx.lineTo(x1, midY);
    ctx.strokeStyle = lineGrad;
    ctx.lineWidth = 1.5 + Math.min(2.5, smoothRms * 8);
    ctx.lineCap = 'round';
    ctx.stroke();

    // Subtle center telemetry tick
    ctx.beginPath();
    ctx.arc(width / 2, midY, 2 + Math.min(3.5, smoothRms * 12), 0, Math.PI * 2);
    ctx.fillStyle = isLight ? `rgba(${r}, ${g}, ${b}, 0.95)` : 'rgba(243, 239, 234, 0.9)';
    ctx.fill();

    return smoothRms;
  }

  function frame(now) {
    rafId = null;
    if (destroyed || document.hidden) return;
    if (!active && reducedMotionQuery.matches) {
      renderStaticFrame();
      return;
    }

    if (width <= 0 || height <= 0) resize();
    if (width <= 0 || height <= 0) {
      if (active) rafId = requestAnimationFrame(frame);
      return;
    }

    if (now - lastStyleRead > 250) {
      cachedRgb = readAmbientRgb();
      cachedLight = readThemeIsLight();
      lastStyleRead = now;
    }

    const analyser = typeof getAnalyser === 'function' ? getAnalyser() : null;
    const hasSignal = active && analyser && ensureBuffers(analyser);
    if (hasSignal) {
      analyser.getByteFrequencyData(freqData);
      analyser.getByteTimeDomainData(timeData);
      // Keep live FFT/waveform reactive even under prefers-reduced-motion; suppress only decorative spin/drift
      if (!reducedMotionQuery.matches) {
        phase += 0.032;
      }
    }

    ctx.save();
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, width, height);

    const [r, g, b] = cachedRgb;
    let residualEnergy = 0;

    switch (mode) {
      case 'wave':
        residualEnergy = drawWave(r, g, b, cachedLight, hasSignal);
        break;
      case 'halo':
        residualEnergy = drawHalo(r, g, b, cachedLight, hasSignal);
        break;
      case 'minimal':
        residualEnergy = drawMinimal(r, g, b, cachedLight, hasSignal);
        break;
      case 'bars':
      default:
        residualEnergy = drawBars(r, g, b, cachedLight, hasSignal);
        break;
    }

    ctx.restore();

    // Continue animating while audio is playing, or settle smoothly after pause (settle immediately under reduced motion)
    if (active || (!reducedMotionQuery.matches && residualEnergy > 0.005)) {
      rafId = requestAnimationFrame(frame);
    } else {
      renderStaticFrame();
    }
  }

  function schedule() {
    if (destroyed || rafId !== null || document.hidden) return;
    if (!active && reducedMotionQuery.matches) {
      renderStaticFrame();
      return;
    }
    rafId = requestAnimationFrame(frame);
  }

  function onVisibilityChange() {
    if (document.hidden) {
      if (rafId !== null) {
        cancelAnimationFrame(rafId);
        rafId = null;
      }
    } else if (active) {
      schedule();
    }
  }

  document.addEventListener('visibilitychange', onVisibilityChange);
  resize();

  return {
    setMode(nextMode) {
      if (!VALID_MODES.has(nextMode)) return;
      mode = nextMode;
      if (active) schedule();
      else renderStaticFrame();
    },
    start() {
      active = true;
      resize();
      schedule();
    },
    stop() {
      active = false;
      // Let remaining energy decay smoothly via frame(), or settle immediately if reduced-motion
      if (reducedMotionQuery.matches) {
        if (rafId !== null) {
          cancelAnimationFrame(rafId);
          rafId = null;
        }
        renderStaticFrame();
      }
    },
    resize,
    destroy() {
      destroyed = true;
      active = false;
      if (rafId !== null) cancelAnimationFrame(rafId);
      rafId = null;
      if (ro) ro.disconnect();
      document.removeEventListener('visibilitychange', onVisibilityChange);
    },
  };
}
