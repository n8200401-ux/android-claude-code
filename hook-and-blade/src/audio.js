// Звуки синтезируются на лету через Web Audio: никаких файлов.

export function createAudio() {
  let ctx = null, master = null, noise = null, windGain = null, windFilter = null;
  let volume = 0.6;

  function unlock() {
    if (ctx) { if (ctx.state === 'suspended') ctx.resume(); return; }
    try { ctx = new (window.AudioContext || window.webkitAudioContext)(); } catch (_) { return; }
    master = ctx.createGain();
    master.gain.value = volume;
    master.connect(ctx.destination);

    noise = ctx.createBuffer(1, ctx.sampleRate * 2, ctx.sampleRate);
    const d = noise.getChannelData(0);
    for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;

    // Ветер в полёте
    const src = ctx.createBufferSource();
    src.buffer = noise; src.loop = true;
    windFilter = ctx.createBiquadFilter(); windFilter.type = 'lowpass'; windFilter.frequency.value = 400;
    windGain = ctx.createGain(); windGain.gain.value = 0;
    src.connect(windFilter).connect(windGain).connect(master);
    src.start();
  }

  function burst({ dur, f0, f1, type = 'bandpass', q = 1, vol = 0.5, delay = 0 }) {
    if (!ctx) return;
    const t = ctx.currentTime + delay;
    const s = ctx.createBufferSource(); s.buffer = noise;
    const f = ctx.createBiquadFilter(); f.type = type; f.Q.value = q;
    f.frequency.setValueAtTime(f0, t); f.frequency.exponentialRampToValueAtTime(f1, t + dur);
    const g = ctx.createGain();
    g.gain.setValueAtTime(vol, t); g.gain.exponentialRampToValueAtTime(0.001, t + dur);
    s.connect(f).connect(g).connect(master);
    s.start(t, Math.random()); s.stop(t + dur + 0.05);
  }

  function tone(freq, dur, vol = 0.2, type = 'sine', delay = 0, slide = 0) {
    if (!ctx) return;
    const t = ctx.currentTime + delay;
    const o = ctx.createOscillator(); o.type = type; o.frequency.setValueAtTime(freq, t);
    if (slide) o.frequency.exponentialRampToValueAtTime(freq * slide, t + dur);
    const g = ctx.createGain();
    g.gain.setValueAtTime(0.0001, t); g.gain.exponentialRampToValueAtTime(vol, t + 0.01); g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    o.connect(g).connect(master);
    o.start(t); o.stop(t + dur + 0.05);
  }

  return {
    unlock,
    setVolume(v) { volume = v; if (master) master.gain.value = v; },
    fire: () => burst({ dur: 0.14, f0: 2600, f1: 600, q: 2, vol: 0.35 }),
    attach: () => { tone(170, 0.06, 0.2, 'square'); burst({ dur: 0.05, f0: 3200, f1: 2000, q: 4, vol: 0.3 }); },
    miss: () => burst({ dur: 0.1, f0: 900, f1: 300, q: 1, vol: 0.15 }),
    steam: () => burst({ dur: 0.35, f0: 1400, f1: 300, type: 'lowpass', q: 0.5, vol: 0.5 }),
    empty: () => tone(110, 0.12, 0.15, 'triangle'),
    slash: () => burst({ dur: 0.12, f0: 5000, f1: 1500, q: 1.5, vol: 0.3 }),
    hit: () => { burst({ dur: 0.12, f0: 700, f1: 150, type: 'lowpass', vol: 0.5 }); tone(95, 0.08, 0.2, 'triangle'); },
    land: (k) => burst({ dur: 0.18, f0: 500, f1: 80, type: 'lowpass', vol: Math.min(0.6, 0.15 + k * 0.4) }),
    talk: () => { tone(520 + Math.random() * 120, 0.05, 0.08, 'triangle'); tone(640 + Math.random() * 120, 0.05, 0.07, 'triangle', 0.07); },
    step: () => burst({ dur: 0.04, f0: 900, f1: 400, q: 1, vol: 0.05 }),
    rumble() {
      for (let i = 0; i < 5; i++) burst({ dur: 0.9, f0: 120, f1: 40, type: 'lowpass', vol: 0.55, delay: i * 0.5 });
      tone(48, 2.6, 0.18, 'sawtooth', 0, 0.8);
    },
    bell() { [0, 1.2, 2.4].forEach((d) => { tone(392, 1.4, 0.16, 'sine', d); tone(784, 0.9, 0.06, 'sine', d); tone(587, 1.1, 0.05, 'sine', d); }); },
    wind(speed) {
      if (!windGain) return;
      const k = Math.min(1, speed / 700);
      windGain.gain.setTargetAtTime(k * k * 0.3, ctx.currentTime, 0.1);
      windFilter.frequency.setTargetAtTime(300 + k * 1500, ctx.currentTime, 0.1);
    },
    suspend: () => { if (ctx && ctx.state === 'running') ctx.suspend(); },
  };
}
