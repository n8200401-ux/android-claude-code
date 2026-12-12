// Звуки синтезируются на лету через Web Audio: никаких файлов.

export function createAudio() {
  let ctx = null, master = null, noise = null, windGain = null, windFilter = null;

  function unlock() {
    if (ctx) { if (ctx.state === 'suspended') ctx.resume(); return; }
    try { ctx = new (window.AudioContext || window.webkitAudioContext)(); } catch (_) { return; }
    master = ctx.createGain();
    master.gain.value = 0.6;
    master.connect(ctx.destination);

    noise = ctx.createBuffer(1, ctx.sampleRate * 2, ctx.sampleRate);
    const d = noise.getChannelData(0);
    for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;

    // Ветер: громче и выше на скорости
    const src = ctx.createBufferSource();
    src.buffer = noise;
    src.loop = true;
    windFilter = ctx.createBiquadFilter();
    windFilter.type = 'lowpass';
    windFilter.frequency.value = 400;
    windGain = ctx.createGain();
    windGain.gain.value = 0;
    src.connect(windFilter).connect(windGain).connect(master);
    src.start();
  }

  function burst({ dur, f0, f1, type = 'bandpass', q = 1, vol = 0.5 }) {
    if (!ctx) return;
    const t = ctx.currentTime;
    const s = ctx.createBufferSource();
    s.buffer = noise;
    const f = ctx.createBiquadFilter();
    f.type = type;
    f.Q.value = q;
    f.frequency.setValueAtTime(f0, t);
    f.frequency.exponentialRampToValueAtTime(f1, t + dur);
    const g = ctx.createGain();
    g.gain.setValueAtTime(vol, t);
    g.gain.exponentialRampToValueAtTime(0.001, t + dur);
    s.connect(f).connect(g).connect(master);
    s.start(t, Math.random());
    s.stop(t + dur + 0.05);
  }

  function tone(freq, dur, vol = 0.2, type = 'sine', delay = 0) {
    if (!ctx) return;
    const t = ctx.currentTime + delay;
    const o = ctx.createOscillator();
    o.type = type;
    o.frequency.value = freq;
    const g = ctx.createGain();
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(vol, t + 0.01);
    g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    o.connect(g).connect(master);
    o.start(t);
    o.stop(t + dur + 0.05);
  }

  return {
    unlock,
    fire: () => burst({ dur: 0.14, f0: 2600, f1: 600, q: 2, vol: 0.35 }),
    attach: () => { tone(170, 0.06, 0.2, 'square'); burst({ dur: 0.05, f0: 3200, f1: 2000, q: 4, vol: 0.3 }); },
    miss: () => burst({ dur: 0.1, f0: 900, f1: 300, q: 1, vol: 0.15 }),
    boost: () => burst({ dur: 0.35, f0: 1400, f1: 300, type: 'lowpass', q: 0.5, vol: 0.55 }),
    empty: () => tone(110, 0.12, 0.15, 'triangle'),
    ring: () => { tone(880, 0.15, 0.2); tone(1320, 0.25, 0.18, 'sine', 0.07); },
    finish: () => [660, 880, 990, 1320].forEach((f, i) => tone(f, 0.3, 0.18, 'triangle', i * 0.09)),
    impact: (speed) => burst({ dur: 0.25, f0: 500, f1: 70, type: 'lowpass', vol: Math.min(0.8, speed / 2000) }),
    wind(speed) {
      if (!windGain) return;
      const k = Math.min(1, speed / 2200);
      windGain.gain.setTargetAtTime(k * k * 0.45, ctx.currentTime, 0.1);
      windFilter.frequency.setTargetAtTime(300 + k * 1800, ctx.currentTime, 0.1);
    },
    suspend: () => { if (ctx && ctx.state === 'running') ctx.suspend(); },
  };
}
