// Интерфейс поверх холста: сердца, пар, миникарта, настройки, подсказка, всплывающие надписи.
import { C } from './config.js';
import { WALL, RIVER, SQUARE } from './world.js';

const KEY = 'hook-and-blade.settings.v2';
export const DEFAULTS = { quality: 'med', fps: 60, shadows: true, light: true, fx: true, btn: 'm', left: false, showFps: false, volume: 0.6 };

export function loadSettings() {
  try { return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(KEY) || '{}') }; } catch (_) { return { ...DEFAULTS }; }
}
export function saveSettings(s) { try { localStorage.setItem(KEY, JSON.stringify(s)); } catch (_) {} }
export function seen(flag) { try { return localStorage.getItem('hook-and-blade.' + flag) === '1'; } catch (_) { return false; } }
export function markSeen(flag) { try { localStorage.setItem('hook-and-blade.' + flag, '1'); } catch (_) {} }

// Качество задаёт разрешение холста и потолок частиц; тени, свет и частицы — отдельные переключатели.
export function qualityParams(s) {
  const dpr = window.devicePixelRatio || 1;
  return {
    scale: s.quality === 'low' ? Math.min(dpr, 1) * 0.75 : s.quality === 'med' ? Math.min(dpr, 1.5) : Math.min(dpr, 2.5),
    maxParticles: s.quality === 'low' ? 60 : s.quality === 'med' ? 180 : 400,
    shadows: s.shadows, light: s.light, fx: s.fx,
  };
}

export function createUI(world, settings, onChange) {
  const $ = (id) => document.getElementById(id);
  const hearts = $('hearts'), steamFill = $('steamFill'), toastEl = $('toast'), fpsEl = $('fps');
  const panel = $('settings'), mini = $('minimap');

  // ---------- настройки ----------
  function apply() {
    document.body.classList.toggle('lefty', settings.left);
    document.body.dataset.btn = settings.btn;
    fpsEl.hidden = !settings.showFps;
    panel.querySelectorAll('[data-opt]').forEach((g) => {
      const k = g.dataset.opt;
      g.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String(String(settings[k]) === b.dataset.v)));
    });
    panel.querySelectorAll('input[type=checkbox]').forEach((c) => { c.checked = !!settings[c.name]; });
    const vol = panel.querySelector('input[name=volume]'); if (vol) vol.value = settings.volume;
  }
  panel.querySelectorAll('[data-opt] button').forEach((b) => b.addEventListener('click', () => {
    const k = b.parentElement.dataset.opt, v = b.dataset.v;
    settings[k] = typeof DEFAULTS[k] === 'number' ? Number(v) : v;
    if (k === 'quality') { // пресет переключает и остальное
      settings.shadows = v !== 'low'; settings.light = v !== 'low'; settings.fx = true;
    }
    saveSettings(settings); apply(); onChange();
  }));
  panel.querySelectorAll('input[type=checkbox]').forEach((c) => c.addEventListener('change', () => { settings[c.name] = c.checked; saveSettings(settings); apply(); onChange(); }));
  const vol = panel.querySelector('input[name=volume]');
  vol.addEventListener('input', () => { settings.volume = Number(vol.value); saveSettings(settings); onChange(); });
  const open = () => { panel.hidden = false; onChange('pause'); };
  const close = () => { panel.hidden = true; onChange('resume'); };
  $('gearBtn').addEventListener('click', open);
  $('closeSettings').addEventListener('click', close);
  panel.addEventListener('click', (e) => { if (e.target === panel) close(); });
  window.addEventListener('keydown', (e) => { if (e.code === 'Escape') panel.hidden ? open() : close(); });
  $('fsBtn').addEventListener('click', () => {
    const d = document;
    if (d.fullscreenElement) d.exitFullscreen && d.exitFullscreen();
    else { const r = d.documentElement.requestFullscreen; if (r) d.documentElement.requestFullscreen().catch(() => {}); }
  });
  apply();

  // ---------- миникарта: статичная подложка + точки ----------
  const base = document.createElement('canvas');
  const MW = 240, MH = 150, sx = MW / world.W, sy = MH / world.H;
  base.width = MW; base.height = MH;
  {
    const g = base.getContext('2d');
    g.fillStyle = C.dirt; g.fillRect(0, 0, MW, MH);
    g.fillStyle = C.fogDark; g.fillRect(0, 0, MW, WALL.y * sy);
    g.fillStyle = C.cobble; for (const s of world.streets) g.fillRect(s.x * sx, s.y * sy, s.w * sx, s.h * sy);
    g.fillRect(SQUARE.x * sx, SQUARE.y * sy, SQUARE.w * sx, SQUARE.h * sy);
    g.fillStyle = C.grass; g.fillRect(0, (RIVER.y + RIVER.h) * sy, MW, MH);
    g.fillStyle = C.water; g.fillRect(0, RIVER.y * sy, MW, RIVER.h * sy);
    g.fillStyle = C.wood; for (const b of world.bridges) g.fillRect(b.x * sx, b.y * sy, b.w * sx, b.h * sy);
    for (const b of world.buildings) { g.fillStyle = b.kind === 'house' ? '#b8613f' : '#5d6579'; g.fillRect(b.x * sx, b.y * sy, b.w * sx, b.d * sy); }
    g.fillStyle = C.stoneDark; g.fillRect(0, WALL.y * sy, MW, (WALL.front - WALL.y) * sy);
  }
  const mg = mini.getContext('2d');
  mini.width = MW; mini.height = MH;

  let toastT = 0;
  return {
    hud(p, npcs, col) {
      const h = String(p.hp);
      if (hearts.dataset.v !== h) { hearts.dataset.v = h; hearts.querySelectorAll('svg').forEach((s, i) => s.classList.toggle('empty', i >= p.hp)); }
      const k = p.steam / 100;
      steamFill.style.transform = `scaleX(${k.toFixed(3)})`;
      steamFill.classList.toggle('low', k < 0.25);
      mg.drawImage(base, 0, 0);
      for (const n of npcs) { mg.fillStyle = '#f4efe6'; mg.fillRect(n.x * sx - 1.5, n.y * sy - 1.5, 3, 3); }
      if (col && col.rise > 0) { mg.fillStyle = C.core; mg.beginPath(); mg.arc(col.x * sx, 3, 3.5, 0, 7); mg.fill(); }
      mg.fillStyle = '#c8322b'; mg.strokeStyle = '#fff'; mg.lineWidth = 1.5;
      mg.beginPath(); mg.arc(p.x * sx, p.y * sy, 4, 0, 7); mg.fill(); mg.stroke();
    },
    flashSteam() { steamFill.classList.remove('flash'); void steamFill.offsetWidth; steamFill.classList.add('flash'); },
    toast(text, sec = 2.2) { toastEl.textContent = text; toastEl.classList.add('show'); toastT = sec; },
    tick(dt) { if (toastT > 0 && (toastT -= dt) <= 0) toastEl.classList.remove('show'); },
    fps(v) { if (settings.showFps) fpsEl.textContent = `${v} fps`; },
    isOpen: () => !panel.hidden,
  };
}
