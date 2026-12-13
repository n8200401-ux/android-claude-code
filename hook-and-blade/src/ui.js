// Интерфейс поверх холста: здоровье, пар и запасные баллоны, осколки, задание, время суток, миникарта
// с туманом разведки, большая карта, настройки, кузнец, герой (навыки), трактир, игра вдвоём, экран гибели.
import { C } from './config.js';
import { goLandscape, leaveLandscape, isFull } from './screen.js';
import { RING, RIVER, SQUARE, W, H } from './world.js';
import { UPM, WEAPONS, WEAPON, SKILLS, xpNeed, weaponUpCost, recompute } from './gear.js';

const KEY = 'hook-and-blade.settings.v2';
export const DEFAULTS = { quality: 'med', fps: 60, shadows: true, light: true, fx: true, btn: 'm', left: false, showFps: false, volume: 0.6, name: '', depth: true };

export function loadSettings() { try { return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(KEY) || '{}') }; } catch (_) { return { ...DEFAULTS }; } }
export function saveSettings(s) { try { localStorage.setItem(KEY, JSON.stringify(s)); } catch (_) {} }
export function seen(flag) { try { return localStorage.getItem('hook-and-blade.' + flag) === '1'; } catch (_) { return false; } }
export function markSeen(flag) { try { localStorage.setItem('hook-and-blade.' + flag, '1'); } catch (_) {} }

export function qualityParams(s) {
  const dpr = window.devicePixelRatio || 1;
  return {
    scale: s.quality === 'low' ? Math.min(dpr, 1) * 0.75 : s.quality === 'med' ? Math.min(dpr, 1.5) : Math.min(dpr, 2.5),
    maxParticles: s.quality === 'low' ? 60 : s.quality === 'med' ? 180 : 400,
    shadows: s.shadows, light: s.light, fx: s.fx,
  };
}

const FOG = 100, FW = Math.ceil(W / FOG), FH = Math.ceil(H / FOG);

export function createUI(world, settings, hooks) {
  const $ = (id) => document.getElementById(id);
  const hpFill = $('hpFill'), hpText = $('hpText'), sparesEl = $('spares'), steamFill = $('steamFill'), steamBar = $('steamBar'), toastEl = $('toast'), fpsEl = $('fps');
  const panel = $('settings'), mini = $('minimap'), buffChip = $('buffChip');
  const modals = [panel, $('mapView'), $('smith'), $('netPanel'), $('heroPanel'), $('tavern'), $('travel')];
  const anyOpen = () => modals.some((m) => !m.hidden);
  const open = (m) => { m.hidden = false; hooks.pause(true); };
  const close = (m) => { m.hidden = true; if (!anyOpen()) hooks.pause(false); };
  for (const m of modals) {
    m.addEventListener('click', (e) => { if (e.target === m) close(m); });
    m.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', () => close(m)));
  }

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
    panel.querySelector('input[name=volume]').value = settings.volume;
  }
  panel.querySelectorAll('[data-opt] button').forEach((b) => b.addEventListener('click', () => {
    const k = b.parentElement.dataset.opt, v = b.dataset.v;
    settings[k] = typeof DEFAULTS[k] === 'number' ? Number(v) : v;
    if (k === 'quality') { settings.shadows = v !== 'low'; settings.light = v !== 'low'; settings.fx = true; }
    saveSettings(settings); apply(); hooks.settings();
  }));
  panel.querySelectorAll('input[type=checkbox]').forEach((c) => c.addEventListener('change', () => { settings[c.name] = c.checked; saveSettings(settings); apply(); hooks.settings(); }));
  const vol = panel.querySelector('input[name=volume]');
  vol.addEventListener('input', () => { settings.volume = Number(vol.value); saveSettings(settings); hooks.settings(); });
  $('gearBtn').addEventListener('click', () => open(panel));
  $('resetBtn').addEventListener('click', () => { if (confirm('Начать заново? Задания, осколки и карта сбросятся.')) hooks.reset(); });
  window.addEventListener('keydown', (e) => {
    if (e.target && e.target.tagName === 'INPUT') return;
    if (e.code === 'Escape') { const m = modals.find((q) => !q.hidden); if (m) close(m); else open(panel); }
    if (e.code === 'KeyM') { const mv = $('mapView'); if (mv.hidden) openMap(); else close(mv); }
  });
  // «Во весь экран» сразу переводит игру в горизонталь (если браузер не может — поворачиваем сами)
  $('fsBtn').addEventListener('click', () => { if (isFull()) leaveLandscape(); else goLandscape(); });

  apply();

  // ---------- карта: подложка, туман, большая карта ----------
  const S = 20, base = document.createElement('canvas');
  base.width = W / S; base.height = H / S;
  {
    const g = base.getContext('2d');
    g.scale(1 / S, 1 / S);
    g.fillStyle = C.grass; g.fillRect(0, 0, W, H);
    g.fillStyle = C.pineDark;
    for (const t of world.things) if (t.kind === 'tree' && !world.inRing(t.x, t.y)) { g.beginPath(); g.arc(t.x, t.y, 34, 0, 7); g.fill(); }
    g.fillStyle = '#2b5036';
    for (const t of world.things) if (t.kind === 'giant') { g.beginPath(); g.arc(t.x, t.y, 130, 0, 7); g.fill(); }
    g.fillStyle = '#3f6e4a';
    for (const t of world.things) if (t.kind === 'giant') { g.beginPath(); g.arc(t.x - 20, t.y - 25, 70, 0, 7); g.fill(); }
    g.fillStyle = C.rockDark;
    for (const t of world.things) if (t.kind === 'rock') { g.beginPath(); g.arc(t.x, t.y, t.r, 0, 7); g.fill(); }
    const path = (pts, w, c) => { g.beginPath(); pts.forEach((p, i) => (i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1]))); g.lineWidth = w; g.strokeStyle = c; g.lineJoin = 'round'; g.stroke(); };
    for (const r of world.roads) path(r, 60, C.road);
    g.fillStyle = C.dirt; g.fillRect(RING.x0, RING.y0, RING.x1 - RING.x0, RIVER.y - RING.y0);
    g.fillStyle = C.field; for (const f of world.fields) g.fillRect(f.x, f.y, f.w, f.h);
    g.fillStyle = C.cobble; for (const s of world.streets) g.fillRect(s.x, s.y, s.w, s.h);
    g.fillRect(SQUARE.x, SQUARE.y, SQUARE.w, SQUARE.h);
    g.fillStyle = C.water; for (const l of world.lakes) { g.beginPath(); g.ellipse(l.x, l.y, l.rx, l.ry, 0, 0, 7); g.fill(); }
    path(world.river, RIVER.hw * 2, C.water);
    g.fillStyle = C.grass; for (const i of world.islands) { g.beginPath(); g.arc(i.x, i.y, i.r, 0, 7); g.fill(); }
    for (const t of world.things) if (t.kind === 'house' || t.kind === 'church' || t.kind === 'barracks' || t.kind === 'cottage' || t.kind === 'crypt' || t.kind === 'ruin') { g.fillStyle = t.kind === 'house' || t.kind === 'cottage' ? '#b8613f' : '#5d6579'; g.fillRect(t.x, t.y, t.w, t.d); }
    g.strokeStyle = C.stoneDark; g.lineWidth = RING.t * 1.4; g.strokeRect(RING.x0 + RING.t / 2, RING.y0 + RING.t / 2, RING.x1 - RING.x0 - RING.t, RING.y1 - RING.y0 - RING.t);
    g.fillStyle = C.stoneLight; for (const t of world.things) if (t.kind === 'tower' || t.kind === 'watchtower' || t.kind === 'pillar') { g.beginPath(); g.arc(t.x, t.y, 60, 0, 7); g.fill(); }
  }
  const fog = document.createElement('canvas'); fog.width = FW; fog.height = FH;
  const fg = fog.getContext('2d');
  const explored = new Uint8Array(FW * FH);
  fg.fillStyle = 'rgb(38,32,50)'; fg.fillRect(0, 0, FW, FH);
  function reveal(x, y, r) {
    const c0 = Math.max(0, Math.floor((x - r) / FOG)), c1 = Math.min(FW - 1, Math.floor((x + r) / FOG));
    const r0 = Math.max(0, Math.floor((y - r) / FOG)), r1 = Math.min(FH - 1, Math.floor((y + r) / FOG));
    let n = 0;
    for (let j = r0; j <= r1; j++) for (let i = c0; i <= c1; i++) {
      const k = j * FW + i;
      if (explored[k] || Math.hypot((i + 0.5) * FOG - x, (j + 0.5) * FOG - y) > r) continue;
      explored[k] = 1; fg.clearRect(i, j, 1, 1); n++;
    }
    return n;
  }
  function loadExplored(str) {
    if (!str) return;
    try { const bin = atob(str); for (let k = 0; k < explored.length; k++) if (bin.charCodeAt(k >> 3) & (1 << (k & 7))) { explored[k] = 1; fg.clearRect(k % FW, Math.floor(k / FW), 1, 1); } } catch (_) {}
  }
  function saveExplored() {
    const bytes = new Uint8Array(Math.ceil(explored.length / 8));
    for (let k = 0; k < explored.length; k++) if (explored[k]) bytes[k >> 3] |= 1 << (k & 7);
    let s = ''; for (const b of bytes) s += String.fromCharCode(b);
    return btoa(s);
  }
  // свой город герой знает с самого начала: всё внутри стен открыто
  for (let j = Math.floor(RING.y0 / FOG); j <= Math.floor(RING.y1 / FOG); j++) for (let i = Math.floor(RING.x0 / FOG); i <= Math.floor(RING.x1 / FOG); i++) { explored[j * FW + i] = 1; fg.clearRect(i, j, 1, 1); }
  const exploredPct = () => Math.round((explored.reduce((a, b) => a + b, 0) / explored.length) * 100);

  const MW = 240, MH = 150, VIEW = 1800;
  mini.width = MW; mini.height = MH;
  const mg = mini.getContext('2d');
  mini.addEventListener('click', () => openMap());
  let state = {};

  function marker(g, x, y, color, r, ring) {
    g.fillStyle = color; g.strokeStyle = '#fffaf0'; g.lineWidth = ring || 1.5;
    g.beginPath(); g.arc(x, y, r, 0, 7); g.fill(); g.stroke();
  }

  // ---------- метки мест ----------
  const npcAt = (name) => world.npcs.filter((n) => n.name === name);
  const POI = [
    { kind: 'tavern', name: 'Таверна «Тёплый котёл»', about: 'еда, лечение', pts: world.tavern ? [world.tavern.door] : [] },
    { kind: 'smith', name: 'Кузнец Гром', about: 'оружие, улучшения УПМ', pts: npcAt('Кузнец Гром') },
    { kind: 'captain', name: 'Капитан Веда', about: 'двор ордена', pts: npcAt('Капитан Веда') },
    { kind: 'pump', name: 'Насосы', about: 'накачать баллоны', pts: world.pumps },
    { kind: 'safe', name: 'Лагеря', about: 'сюда возвращаешься после падения', pts: world.safePoints.filter((sp) => !sp.haven) },
    { kind: 'gate', name: 'Ворота', about: 'выход за стену', pts: world.things.filter((t) => t.kind === 'gate') },
    { kind: 'haven', name: 'Убежища', about: 'Колоссы не заходят', pts: world.havens || [] },
  ];
  const POI_COL = { tavern: '#e0892f', smith: '#6f7688', captain: '#8a5cc2', pump: '#3b8fc6', safe: '#3f9a5a', gate: '#a07850', haven: '#1f9e93' };
  // значок: кружок с белой обводкой и рисунком внутри; r — радиус в пикселях
  function poiIcon(g, kind, x, y, r) {
    g.save(); g.translate(x, y);
    g.fillStyle = POI_COL[kind]; g.strokeStyle = C.outline; g.lineWidth = Math.max(1, r * 0.22);
    g.beginPath(); g.arc(0, 0, r, 0, 7); g.fill(); g.stroke();
    g.strokeStyle = '#fffaf0'; g.lineWidth = Math.max(0.8, r * 0.12); g.beginPath(); g.arc(0, 0, r * 0.86, 0, 7); g.stroke();
    const u = r / 10; g.fillStyle = '#fffaf0'; g.strokeStyle = '#fffaf0'; g.lineWidth = 1.6 * u; g.lineJoin = 'round'; g.lineCap = 'round';
    g.beginPath();
    if (kind === 'tavern') { g.rect(-4.5 * u, -4 * u, 7 * u, 8.5 * u); g.fill(); g.beginPath(); g.arc(3 * u, 0.3 * u, 2.6 * u, -1.4, 1.4); g.stroke(); }
    else if (kind === 'smith') { g.moveTo(-6 * u, -3 * u); g.lineTo(6 * u, -3 * u); g.lineTo(3.5 * u, 0); g.lineTo(2 * u, 0); g.lineTo(3 * u, 4 * u); g.lineTo(-3 * u, 4 * u); g.lineTo(-2 * u, 0); g.lineTo(-4 * u, 0); g.closePath(); g.fill(); }
    else if (kind === 'captain') { g.rect(-1.3 * u, -6 * u, 2.6 * u, 7.5 * u); g.fill(); g.beginPath(); g.arc(0, 4.3 * u, 1.6 * u, 0, 7); g.fill(); }
    else if (kind === 'pump') { g.roundRect ? g.roundRect(-3 * u, -3.5 * u, 6 * u, 9 * u, 2 * u) : g.rect(-3 * u, -3.5 * u, 6 * u, 9 * u); g.fill(); g.beginPath(); g.rect(-1.5 * u, -6 * u, 3 * u, 2 * u); g.fill(); }
    else if (kind === 'safe') { g.moveTo(0, -5.5 * u); g.lineTo(6 * u, 4.5 * u); g.lineTo(-6 * u, 4.5 * u); g.closePath(); g.fill(); g.fillStyle = POI_COL.safe; g.beginPath(); g.moveTo(0, -0.5 * u); g.lineTo(2 * u, 4.5 * u); g.lineTo(-2 * u, 4.5 * u); g.closePath(); g.fill(); }
    else if (kind === 'haven') { g.moveTo(0, -6 * u); g.lineTo(6 * u, -1 * u); g.lineTo(4.2 * u, -1 * u); g.lineTo(4.2 * u, 5 * u); g.lineTo(-4.2 * u, 5 * u); g.lineTo(-4.2 * u, -1 * u); g.lineTo(-6 * u, -1 * u); g.closePath(); g.fill(); g.fillStyle = POI_COL.haven; g.beginPath(); g.rect(-1.4 * u, 1 * u, 2.8 * u, 4 * u); g.fill(); }
    else if (kind === 'gate') { g.moveTo(-4.5 * u, 5 * u); g.lineTo(-4.5 * u, -0.5 * u); g.arc(0, -0.5 * u, 4.5 * u, Math.PI, 0); g.lineTo(4.5 * u, 5 * u); g.lineWidth = 2.4 * u; g.stroke(); }
    g.restore();
  }
  // буква задания: кружок цвета того, кто даёт задание
  function letterIcon(g, x, y, r, col, letter, night) {
    g.fillStyle = col; g.strokeStyle = C.outline; g.lineWidth = Math.max(1.2, r * 0.22);
    g.beginPath(); g.arc(x, y, r, 0, 7); g.fill(); g.stroke();
    g.fillStyle = '#2a2236'; g.font = `900 ${Math.round(r * 1.25)}px system-ui, sans-serif`; g.textAlign = 'center'; g.textBaseline = 'middle';
    g.fillText(letter, x, y + r * 0.08);
    if (night) { g.fillStyle = '#fffaf0'; g.font = `700 ${Math.round(r * 0.9)}px system-ui`; g.fillText('☾', x + r * 0.95, y - r * 0.8); }
    g.textAlign = 'left'; g.textBaseline = 'alphabetic';
  }
  function diamond(g, x, y, r) {
    g.fillStyle = '#ffe08a'; g.strokeStyle = C.outline; g.lineWidth = 1.5;
    g.beginPath(); g.moveTo(x, y - r); g.lineTo(x + r * 0.85, y); g.lineTo(x, y + r); g.lineTo(x - r * 0.85, y); g.closePath(); g.fill(); g.stroke();
  }

  function drawMini() {
    const { p, friend, targets, colossi } = state;
    const sx = p.x - VIEW / 2, sy = p.y - (VIEW * MH / MW) / 2, k = MW / VIEW;
    mg.fillStyle = '#262032'; mg.fillRect(0, 0, MW, MH);
    mg.imageSmoothingEnabled = true;
    mg.drawImage(base, sx / S, sy / S, VIEW / S, VIEW * MH / MW / S, 0, 0, MW, MH);
    mg.drawImage(fog, sx / FOG, sy / FOG, VIEW / FOG, VIEW * MH / MW / FOG, 0, 0, MW, MH);
    for (const o of POI) for (const pt of o.pts) {
      const x = (pt.x - sx) * k, y = (pt.y - sy) * k;
      if (x > -8 && x < MW + 8 && y > -8 && y < MH + 8) poiIcon(mg, o.kind, x, y, 8);
    }
    for (const c of colossi || []) if (c.alive && (state.seeAll || (explored[Math.floor(c.y / FOG) * FW + Math.floor(c.x / FOG)] && Math.hypot(c.x - p.x, c.y - p.y) < 900))) marker(mg, (c.x - sx) * k, (c.y - sy) * k, C.core, 4);
    // задания: буквы; за краем миникарты — прижаты к краю
    const edge = (x, y, m) => { const ins = x > m && x < MW - m && y > m && y < MH - m; return [Math.max(m, Math.min(MW - m, x)), Math.max(m, Math.min(MH - m, y)), ins]; };
    for (const mk of state.marks || []) { const [x, y, ins] = edge((mk.x - sx) * k, (mk.y - sy) * k, 8); mg.globalAlpha = ins ? 1 : 0.75; letterIcon(mg, x, y, ins ? 8 : 6.5, mk.col, mk.letter, mk.night); mg.globalAlpha = 1; }
    let nearest = null, nd = Infinity;
    for (const t of targets || []) { const d = Math.hypot(t.x - p.x, t.y - p.y); if (d < nd) { nd = d; nearest = t; } }
    for (const t of targets || []) {
      const [tx, ty, ins] = edge((t.x - sx) * k, (t.y - sy) * k, 6);
      if (!ins && t !== nearest) continue;
      diamond(mg, tx, ty, 6);
      if (!ins) { mg.globalAlpha = 0.5; mg.beginPath(); mg.arc(tx, ty, 9, 0, 7); mg.stroke(); mg.globalAlpha = 1; }
    }
    if (friend) marker(mg, (friend.x - sx) * k, (friend.y - sy) * k, '#3d5878', 4);
    marker(mg, MW / 2, MH / 2, '#c8322b', 4.5, 2);
  }

  // большая карта: нажатие приближает (×4) и отдаляет; пункт справочника показывает место
  const bigView = { z: 1, x: W / 2, y: H / 2, focus: null, idx: {} };
  let bigK = 1;
  function drawBigMap() {
    const cv = $('bigmap'), box = { width: cv.parentElement.clientWidth, height: cv.parentElement.clientHeight };
    const k0 = Math.min((box.width - 8) / W, (box.height - 8) / H), dpr = Math.min(2, window.devicePixelRatio || 1);
    const cw = W * k0, ch = H * k0, k = k0 * bigView.z;
    bigK = k0;
    cv.style.width = cw + 'px'; cv.style.height = ch + 'px';
    cv.width = Math.round(cw * dpr); cv.height = Math.round(ch * dpr);
    const ox = Math.max(0, Math.min(W * k - cw, bigView.x * k - cw / 2)), oy = Math.max(0, Math.min(H * k - ch, bigView.y * k - ch / 2));
    bigView.ox = ox; bigView.oy = oy;
    const g = cv.getContext('2d');
    g.setTransform(dpr, 0, 0, dpr, -ox * dpr, -oy * dpr);
    g.imageSmoothingEnabled = true;
    g.drawImage(base, 0, 0, W * k, H * k);
    g.drawImage(fog, 0, 0, W * k, H * k);
    g.font = `700 ${bigView.z > 1 ? 13 : 11}px system-ui, sans-serif`; g.textAlign = 'center';
    for (const s of world.sites) if ((bigView.z > 1 || !s.haven) && explored[Math.floor(s.y / FOG) * FW + Math.floor(s.x / FOG)]) {
      g.fillStyle = 'rgba(42,34,54,.75)'; const w = g.measureText(s.name).width + 8, lh = bigView.z > 1 ? 17 : 15;
      g.fillRect(s.x * k - w / 2, s.y * k - 18 - lh, w, lh); g.fillStyle = '#fffaf0'; g.fillText(s.name, s.x * k, s.y * k - 22);
    }
    if (state.chestMap) for (const c of world.chests) if (!c.opened) { g.fillStyle = '#7a4a26'; g.strokeStyle = '#ffe08a'; g.lineWidth = 1.5; g.fillRect(c.x * k - 3.5, c.y * k - 3, 7, 6); g.strokeRect(c.x * k - 3.5, c.y * k - 3, 7, 6); }
    for (const c of world.chests) if (c.opened) { g.fillStyle = '#ffe08a'; g.strokeStyle = C.outline; g.lineWidth = 1; g.fillRect(c.x * k - 2.5, c.y * k - 2.5, 5, 5); g.strokeRect(c.x * k - 2.5, c.y * k - 2.5, 5, 5); }
    const ir = bigView.z > 1 ? 10 : 7;
    for (const o of POI) for (const pt of o.pts) {
      if (bigView.focus === o.kind) { g.strokeStyle = '#ffe08a'; g.lineWidth = 3; g.beginPath(); g.arc(pt.x * k, pt.y * k, ir + 6, 0, 7); g.stroke(); }
      poiIcon(g, o.kind, pt.x * k, pt.y * k, ir);
    }
    const { p, friend, colossi } = state;
    for (const c of colossi || []) if (c.alive && (state.seeAll || (explored[Math.floor(c.y / FOG) * FW + Math.floor(c.x / FOG)] && Math.hypot(c.x - p.x, c.y - p.y) < 900))) marker(g, c.x * k, c.y * k, C.core, 4.5);
    for (const mk of state.marks || []) { if (bigView.focus === 'mission' && bigView.fx === mk.x && bigView.fy === mk.y) { g.strokeStyle = '#ffe08a'; g.lineWidth = 3; g.beginPath(); g.arc(mk.x * k, mk.y * k, ir + 7, 0, 7); g.stroke(); } letterIcon(g, mk.x * k, mk.y * k, ir + 1, mk.col, mk.letter, mk.night); }
    for (const t of state.targets || []) diamond(g, t.x * k, t.y * k, 7);
    if (friend) marker(g, friend.x * k, friend.y * k, '#3d5878', 5);
    marker(g, p.x * k, p.y * k, '#c8322b', 5.5, 2);
    $('mapInfo').textContent = `Разведано: ${exploredPct()}% · Тайников: ${world.chests.filter((c) => c.opened).length}/${world.chests.length} · ${bigView.z > 1 ? 'нажми на карту — отдалить' : 'нажми на карту — приблизить'}`;
  }
  $('bigmap').addEventListener('click', (e) => {
    const r = e.currentTarget.getBoundingClientRect();
    if (bigView.z > 1) { bigView.z = 1; bigView.focus = null; }
    else {
      // куда нажали (кнопка карты может быть повёрнута вместе с игрой)
      const rot = r.width && Math.abs(r.width / r.height - W / H) > 0.15;
      const fx = rot ? (e.clientY - r.top) / r.height : (e.clientX - r.left) / r.width;
      const fy = rot ? 1 - (e.clientX - r.left) / r.width : (e.clientY - r.top) / r.height;
      bigView.z = 4; bigView.x = fx * W; bigView.y = fy * H;
    }
    drawBigMap();
  });
  function openMap() { open($('mapView')); bigView.z = 1; bigView.focus = null; legendMissions(); drawBigMap(); }
  let lgMis = null;
  function legendMissions() {
    if (!lgMis) return;
    lgMis.innerHTML = '';
    const h = document.createElement('h3'); lgMis.appendChild(h);
    const q = state.quest, list = state.marks || [];
    h.textContent = q ? 'Сейчас' : list.length ? 'Задания · нажми — покажу' : 'Заданий пока нет';
    const mk = (draw, name, about, onClick) => {
      const b = document.createElement(onClick ? 'button' : 'div'); b.className = 'lgRow';
      const c = document.createElement('canvas'); c.width = c.height = 44; c.className = 'lgIco'; const g = c.getContext('2d'); g.scale(2, 2); draw(g); b.appendChild(c);
      const t = document.createElement('span'), bb = document.createElement('b'), ii = document.createElement('i'); bb.textContent = name; ii.textContent = about; t.append(bb, ii); b.appendChild(t);
      if (onClick) b.addEventListener('click', onClick);
      lgMis.appendChild(b);
    };
    if (q) mk((g) => diamond(g, 11, 11, 7), q.title, q.text, (state.targets || []).length ? () => { const t = state.targets[0]; bigView.focus = null; bigView.z = 5; bigView.x = t.x; bigView.y = t.y; drawBigMap(); } : null);
    for (const m of list) mk((g) => letterIcon(g, 11, 11, 9, m.col, m.letter, m.night), m.title, `${m.who}${m.night ? ' · только ночью' : ''}`, () => {
      bigView.focus = 'mission'; bigView.fx = m.x; bigView.fy = m.y; bigView.z = 5; bigView.x = m.x; bigView.y = m.y; drawBigMap();
    });
  }
  // справочник под картой
  (function buildLegend() {
    const box = $('mapLegend'); if (!box) return;
    const ico = (draw) => { const c = document.createElement('canvas'); c.width = c.height = 44; c.className = 'lgIco'; const g = c.getContext('2d'); g.scale(2, 2); draw(g); return c; };
    const row = (icon, name, about, onClick) => {
      const b = document.createElement(onClick ? 'button' : 'div'); b.className = 'lgRow';
      b.appendChild(icon); const t = document.createElement('span'); t.innerHTML = `<b>${name}</b>${about ? `<i>${about}</i>` : ''}`; b.appendChild(t);
      if (onClick) b.addEventListener('click', onClick);
      box.appendChild(b);
    };
    const head = (t) => { const h = document.createElement('h3'); h.textContent = t; box.appendChild(h); };
    lgMis = document.createElement('div'); lgMis.className = 'lgGroup'; box.appendChild(lgMis);
    head('Где что · нажми — покажу');
    for (const o of POI) if (o.pts.length) row(ico((g) => poiIcon(g, o.kind, 11, 11, 9.5)), o.name + (o.pts.length > 1 ? ` · ${o.pts.length}` : ''), o.about, () => {
      const i = (bigView.focus === o.kind ? (bigView.idx[o.kind] || 0) + 1 : 0) % o.pts.length;
      bigView.idx[o.kind] = i; bigView.focus = o.kind; bigView.z = 5; bigView.x = o.pts[i].x; bigView.y = o.pts[i].y;
      drawBigMap();
    });
    if (world.havens && world.havens.length) {
      head('Убежища — у каждого своя польза');
      world.havens.forEach((h) => row(ico((g) => poiIcon(g, 'haven', 11, 11, 9.5)), h.name, h.perk, () => {
        bigView.focus = 'haven'; bigView.z = 5; bigView.x = h.x; bigView.y = h.y; drawBigMap();
      }));
    }
    head('Обозначения');
    row(ico((g) => marker(g, 11, 11, '#c8322b', 5.5, 2)), 'Ты', '');
    row(ico((g) => marker(g, 11, 11, '#3d5878', 5.5)), 'Друг', 'в игре вдвоём');
    row(ico((g) => letterIcon(g, 11, 11, 9, '#8fd6b6', 'В', false)), 'Буква — задание', 'подойди к метке и нажми «Начать»');
    row(ico((g) => diamond(g, 11, 11, 7)), 'Цель задания', 'куда идти сейчас');
    row(ico((g) => marker(g, 11, 11, C.core, 5)), 'Колосс', 'рядом с тобой, в разведанных местах');
    row(ico((g) => { g.fillStyle = '#ffe08a'; g.strokeStyle = C.outline; g.fillRect(8, 8, 6, 6); g.strokeRect(8, 8, 6, 6); }), 'Открытый тайник', '');
    row(ico((g) => { g.fillStyle = '#7a4a26'; g.strokeStyle = '#ffe08a'; g.lineWidth = 1.5; g.fillRect(7, 8, 8, 7); g.strokeRect(7, 8, 8, 7); }), 'Неоткрытый тайник', 'видно с картой старьёвщика');
    row(ico((g) => { g.fillStyle = 'rgb(38,32,50)'; g.fillRect(3, 3, 16, 16); g.strokeStyle = '#fffaf0'; g.strokeRect(3, 3, 16, 16); }), 'Туман', 'ещё не разведано');
  })();

  // ---------- кузнец ----------
  const btn = (title, text, price, ok, onClick, on) => {
    const b = document.createElement('button');
    b.className = 'upg' + (on ? ' on' : ''); b.disabled = !ok;
    b.innerHTML = `<b>${title}</b><span>${text}</span><i>${price}</i>`;
    if (onClick) b.addEventListener('click', onClick);
    return b;
  };
  // ---------- кузница: УПМ и оружие за осколки ----------
  function openSmith(quests, p) {
    const render = () => {
      const sh = quests.st.stats.shards, list = $('smithList'), arms = $('armsList');
      list.innerHTML = ''; arms.innerHTML = '';
      $('smithShards').textContent = sh;
      for (const u of UPM) {
        const lvl = p.upm[u.id] || 0, maxed = lvl >= u.max, cost = u.cost[lvl];
        list.appendChild(btn(u.title, `${u.text} · ${lvl}/${u.max}`, maxed ? 'готово' : cost + ' ◆', !maxed && sh >= cost,
          () => { if (quests.spend(cost)) { p.upm[u.id] = lvl + 1; recompute(p); hooks.bought(u.title + ': ' + u.text); render(); } }));
      }
      for (const w of WEAPONS) {
        const own = p.weapons[w.id] !== undefined, lvl = p.weapons[w.id] || 0;
        const kind = w.type === 'ranged' ? 'дальний бой' : 'ближний бой';
        if (!own) arms.appendChild(btn(w.name, `${kind} · ${w.desc}`, w.cost + ' ◆', sh >= w.cost,
          () => { if (quests.spend(w.cost)) { p.weapons[w.id] = 0; if (w.type === 'ranged') p.ammo[w.id] = w.mag; hooks.bought(w.name + ' — твоё. Смена оружия — кнопка ⇄'); render(); } }));
        else { const c = weaponUpCost(lvl), maxed = lvl >= 3;
          arms.appendChild(btn(w.name + (lvl ? ' +' + lvl : ''), maxed ? 'Доведено до предела' : `Заточка и доводка: +20% урона · ${lvl}/3`, maxed ? 'готово' : c + ' ◆', !maxed && sh >= c,
            () => { if (quests.spend(c)) { p.weapons[w.id] = lvl + 1; hooks.bought(w.name + ' +' + (lvl + 1)); render(); } })); }
      }
    };
    render(); open($('smith'));
  }

  // ---------- герой: уровень, навыки, выбор оружия ----------
  function openHero(p) {
    const render = () => {
      $('heroLvl').textContent = p.lvl; $('heroPts').textContent = p.pts;
      const need = xpNeed(p.lvl);
      $('xpFill').style.transform = `scaleX(${(p.xp / need).toFixed(3)})`; $('xpText').textContent = `${Math.floor(p.xp)} / ${need} опыта`;
      $('heroStats').textContent = `Здоровье ${Math.round(p.hp)}/${p.maxHp} · пар ${p.steamMax} · запасных баллонов ${p.maxSpares} · трос ${p.hookRange}`;
      const sl = $('skillList'), ol = $('ownList'); sl.innerHTML = ''; ol.innerHTML = '';
      for (const k of SKILLS) {
        const lvl = p.skills[k.id] || 0, maxed = lvl >= k.max;
        sl.appendChild(btn(k.name, `${k.text} · ${lvl}/${k.max}`, maxed ? 'макс.' : '+1', !maxed && p.pts > 0,
          () => { if (p.pts > 0) { p.pts--; p.skills[k.id] = lvl + 1; recompute(p); hooks.skill(k); render(); } }));
      }
      for (const w of WEAPONS) if (p.weapons[w.id] !== undefined) {
        const lvl = p.weapons[w.id];
        ol.appendChild(btn(w.name + (lvl ? ' +' + lvl : ''), w.desc, p.weapon === w.id ? 'в руках' : 'взять', true,
          () => { p.weapon = w.id; p.atk = null; p.gunT = 0; if (w.type === 'ranged' && p.ammo[w.id] === undefined) p.ammo[w.id] = w.mag; hooks.weapon(w); render(); }, p.weapon === w.id));
      }
    };
    render(); open($('heroPanel'));
  }
  $('heroBtn').addEventListener('click', () => hooks.openHero());
  $('questBox').addEventListener('click', () => hooks.abandon());

  // ---------- трактир ----------
  function openTavern(menu, p, quests, onEat) {
    const render = () => {
      $('foodHp').textContent = `${Math.round(p.hp)}/${p.maxHp}`; $('foodShards').textContent = quests.st.stats.shards;
      const l = $('foodList'); l.innerHTML = '';
      for (const f of menu) l.appendChild(btn(f.name, f.text, f.cost ? f.cost + ' ◆' : 'даром', quests.st.stats.shards >= f.cost && p.hp < p.maxHp,
        () => { if (onEat(f)) render(); }));
    };
    render(); open($('tavern'));
  }

  // ---------- повозка почтовой станции ----------
  function openTravel(list, quests, onPick) {
    const render = () => {
      $('travelShards').textContent = quests.st.stats.shards;
      const l = $('travelList'); l.innerHTML = '';
      for (const o of list) l.appendChild(btn(o.name, o.known ? 'отвезут за минуту' : 'ещё не найдено — сначала дойди сам', '1 ◆', o.known && quests.st.stats.shards >= 1,
        () => { if (onPick(o)) close($('travel')); }));
    };
    render(); open($('travel'));
  }
  const isExplored = (x, y) => !!explored[Math.floor(y / FOG) * FW + Math.floor(x / FOG)];

  // ---------- игра вдвоём ----------
  const np = $('netPanel'), netStatus = $('netStatus'), codeEl = $('netCode'), codeIn = $('codeInput');
  $('netBtn').addEventListener('click', () => open(np));
  $('hostBtn').addEventListener('click', () => hooks.net('host'));
  $('joinBtn').addEventListener('click', () => hooks.net('join', codeIn.value));
  codeIn.addEventListener('input', () => { codeIn.value = codeIn.value.toUpperCase().replace(/[^А-ЯЁ]/g, '').slice(0, 4); });
  $('leaveBtn').addEventListener('click', () => hooks.net('leave'));
  function netState(s, extra) {
    const chip = $('netChip');
    np.dataset.state = s;
    codeEl.textContent = '';
    if (s === 'loading') netStatus.textContent = 'Подключаемся…';
    if (s === 'waiting') { netStatus.textContent = 'Комната создана. Скажи другу этот код:'; codeEl.textContent = extra || ''; }
    if (s === 'joining') netStatus.textContent = 'Ищем комнату ' + extra + '…';
    if (s === 'connected') { netStatus.textContent = 'Друг в игре! Можно закрыть это окно.'; }
    if (s === 'closed') netStatus.textContent = 'Друг отключился.';
    if (s === 'error') netStatus.textContent = extra || 'Ошибка связи.';
    if (s === 'idle') netStatus.textContent = 'Играйте вдвоём в одном мире: Колоссы, задания и ночь — общие на двоих.';
    chip.hidden = !(s === 'connected' || s === 'waiting');
    chip.textContent = s === 'connected' ? '👥 вдвоём' : '👥 ждём…';
    $('leaveBtn').hidden = !(s === 'connected' || s === 'waiting' || s === 'joining');
  }
  netState('idle');

  // ---------- гибель ----------
  const death = $('death');
  function showDeath(on, where) { death.hidden = !on; if (on) $('deathWhere').textContent = where; }

  // ---------- HUD ----------
  let toastT = 0, heartsN = -1, heartsHp = -1;
  const actionLabel = $('actionLabel'), actBtn = $('bAction'), climbBtn = $('bClimb'), weapName = $('weapName'), weapAmmo = $('weapAmmo'), ptsDot = $('ptsDot');
  return {
    reveal, loadExplored, saveExplored, exploredPct, openSmith, openHero, openTavern, openTravel, isExplored, netState, showDeath,
    closeAll() { for (const m of modals) if (!m.hidden) close(m); },
    hud(s) {
      state = s;
      const p = s.p;
      if (buffChip.textContent !== s.buffs) { buffChip.textContent = s.buffs; buffChip.hidden = !s.buffs; }
      const hp = Math.ceil(p.hp);
      if (heartsHp !== hp || heartsN !== p.maxHp) {
        heartsHp = hp; heartsN = p.maxHp;
        $('hpBar').style.width = Math.round(90 + p.maxHp * 0.3) + 'px';
        hpFill.style.transform = `scaleX(${(hp / p.maxHp).toFixed(3)})`; hpText.textContent = `${hp} / ${p.maxHp}`;
        hpFill.classList.toggle('low', hp / p.maxHp < 0.25);
      }
      steamBar.style.width = Math.round(p.steamMax * 1.04) + 'px';
      // во время смены баллона или накачки полоска заполняется заново
      const fill = p.pumpT > 0 ? 1 - p.pumpT / 2.2 : p.reloadT > 0 ? 1 - p.reloadT / 1.2 : p.steam / p.steamMax;
      steamFill.style.transform = `scaleX(${fill.toFixed(3)})`;
      steamFill.classList.toggle('reload', p.reloadT > 0 || p.pumpT > 0);
      steamFill.classList.toggle('low', !(p.reloadT > 0 || p.pumpT > 0) && p.steam / p.steamMax < 0.25);
      const sk = p.spares + '/' + p.maxSpares;
      if (sparesEl.dataset.k !== sk) { sparesEl.dataset.k = sk; sparesEl.innerHTML = Array.from({ length: p.maxSpares }, (_, i) => `<i${i < p.spares ? '' : ' class="off"'}></i>`).join(''); }
      const w = WEAPON[p.weapon];
      weapName.textContent = w.short;
      weapAmmo.textContent = w.type === 'ranged' ? (p.gunT > 0 ? 'заряжаю' : `${p.ammo[w.id] ?? 0}/${w.mag}`) : (p.weapons[w.id] ? '+' + p.weapons[w.id] : '');
      ptsDot.hidden = !(p.pts > 0);
      climbBtn.classList.toggle('ready', !!s.canClimb);
      $('shards').textContent = s.shards;
      const q = s.quest;
      $('questBox').hidden = !q;
      if (q) { $('questTitle').textContent = q.title; $('questText').textContent = q.text; }
      const bb = $('bossBar');
      bb.hidden = !s.boss;
      if (s.boss) { $('bossName').textContent = s.boss.name; $('bossFill').style.transform = `scaleX(${s.boss.k.toFixed(3)})`; }
      $('clock').dataset.phase = s.night ? 'night' : 'day';
      $('clockTime').textContent = s.clock;
      actionLabel.textContent = s.action || 'ИСПОЛЬЗ.';
      actBtn.classList.toggle('ready', !!s.action);
      drawMini();
    },
    flashSteam() { steamFill.classList.remove('flash'); void steamFill.offsetWidth; steamFill.classList.add('flash'); },
    toast(text, sec = 2.4) { toastEl.textContent = text; toastEl.classList.add('show'); toastT = sec; },
    tick(dt) { if (toastT > 0 && (toastT -= dt) <= 0) toastEl.classList.remove('show'); },
    fps(v) { if (settings.showFps) fpsEl.textContent = `${v} fps`; },
    isOpen: anyOpen,
  };
}
