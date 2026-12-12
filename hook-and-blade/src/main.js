// Главный цикл: камера, жители, частицы, Колосс за стеной, сборка кадра.
import { CFG, C } from './config.js';
import { createPainter } from './painter.js';
import { createWorld, WALL } from './world.js';
import * as D from './draw.js';
import { createPlayer, updatePlayer } from './player.js';
import { createInput } from './input.js';
import { createAudio } from './audio.js';
import { createUI, loadSettings, qualityParams, seen, markSeen } from './ui.js';

const canvas = document.getElementById('game');
const ctx = canvas.getContext('2d');
const P = createPainter(ctx, C.outline);
const world = createWorld(3);
const player = createPlayer(world);
const audio = createAudio();
const settings = loadSettings();
let q = qualityParams(settings);
let paused = false;

const ui = createUI(world, settings, (what) => {
  if (what === 'pause') paused = true;
  else if (what === 'resume') { paused = false; last = performance.now(); }
  q = qualityParams(settings); audio.setVolume(settings.volume); resize();
  if (ready) render(); // пока открыты настройки, кадр не обновляется сам
});
let ready = false;
audio.setVolume(settings.volume);

const hint = document.getElementById('hint');
const input = createInput({
  zone: document.getElementById('stickZone'),
  stick: document.getElementById('stick'),
  knob: document.getElementById('knob'),
  buttons: { attack: document.getElementById('bAttack'), hook: document.getElementById('bHook'), steam: document.getElementById('bSteam'), action: document.getElementById('bAction') },
  onFirst() { audio.unlock(); if (!hint.classList.contains('hide')) { hint.classList.add('hide'); markSeen('hint'); } },
});
if (seen('hint')) hint.classList.add('hide');
const actionBtn = document.getElementById('bAction');

D.makePatterns(ctx);

// ---------- размер холста и камера ----------
let cw = 0, ch = 0, zoom = 1;
const cam = { x: player.x, y: player.y, shake: 0 };
function resize() {
  cw = innerWidth; ch = innerHeight;
  canvas.width = Math.round(cw * q.scale); canvas.height = Math.round(ch * q.scale);
  canvas.style.width = cw + 'px'; canvas.style.height = ch + 'px';
  zoom = Math.min(cw, ch) / CFG.viewMin;
  if (Math.max(cw, ch) / zoom > 900) zoom = Math.max(cw, ch) / 900; // на широких экранах не показываем полкарты
}
addEventListener('resize', resize);
resize();

// ---------- частицы и эффекты ----------
const parts = [], slashes = [];
let dummyHits = 0;
const fx = {
  sound(name, arg) { if (audio[name]) audio[name](arg); },
  puff(x, y, n, z) { if (!q.fx) return; for (let i = 0; i < n; i++) addPart({ x: x + rnd(-4, 4), y: y + rnd(-3, 3), z: z + rnd(0, 6), vx: rnd(-40, 40), vy: rnd(-25, 25), vz: rnd(10, 50), life: rnd(0.35, 0.7), r: rnd(3, 6), grow: 14, c: '#f4f1fa', g: -20 }); },
  slash(p) { slashes.push({ p, t: CFG.attack.time, side: p.attackSide, a: Math.atan2(p.face.y, p.face.x) }); hitCheck(p); },
  event(name, a) {
    if (name === 'noSteam') ui.flashSteam();
    if (name === 'hook' && a) { reticleFlash = 0.25; }
  },
};
function rnd(a, b) { return a + Math.random() * (b - a); }
function addPart(o) { if (parts.length < q.maxParticles) parts.push({ ...o, max: o.life }); }

function hitCheck(p) {
  const r = CFG.attack.range;
  for (const d of world.dummies) {
    const dx = d.x - p.x, dy = d.y - p.y, dist = Math.hypot(dx, dy);
    if (dist < r + 10 && (dx * p.face.x + dy * p.face.y) / (dist || 1) > -0.2 && p.z < 40) {
      d.wob = 1; d.hits++; dummyHits++;
      audio.hit(); cam.shake = Math.max(cam.shake, 3);
      if (q.fx) for (let i = 0; i < 10; i++) addPart({ x: d.x, y: d.y, z: 30, vx: rnd(-90, 90), vy: rnd(-60, 60), vz: rnd(40, 160), life: rnd(0.5, 0.9), r: rnd(1.5, 2.5), c: C.hay, g: 500, straw: true });
      if (dummyHits % 10 === 0) ui.toast(`Манекены: ${dummyHits} ударов`);
    }
  }
  for (const n of world.npcs) {
    if (Math.hypot(n.x - p.x, n.y - p.y) < r + 14 && p.z < 30) {
      say(n, pickOne(['Эй! Убери железку!', 'Я гражданский! Гражданский я!', 'Мама!', 'Тренируйся на соломе, Стриж!']), 2.5);
      n.flinch = 0.4;
    }
  }
}
const pickOne = (a) => a[Math.floor(Math.random() * a.length)];

// ---------- жители ----------
function say(n, text, sec = 4) { n.bubble = { text, t: sec, max: sec }; }
function updateNPC(n, dt) {
  if (n.bubble && (n.bubble.t -= dt) <= 0) n.bubble = null;
  if (n.flinch > 0) n.flinch -= dt;
  const pd = Math.hypot(player.x - n.x, player.y - n.y);
  const talking = n.bubble && pd < 120 && !n.ambient;
  let moving = false;
  if (talking || n.flinch > 0) {
    face(n, player.x - n.x, player.y - n.y);
  } else if (n.patrol) {
    if (n.wait > 0) n.wait -= dt;
    else {
      const [tx, ty] = n.patrol[n.ti], dx = tx - n.x, dy = ty - n.y, d = Math.hypot(dx, dy);
      if (d < 3) { n.ti = 1 - n.ti; n.wait = rnd(1.5, 3.5); }
      else { const sp = n.kid ? 55 : 36; n.x += (dx / d) * sp * dt; n.y += (dy / d) * sp * dt; face(n, dx, dy); moving = true; }
    }
  } else if (pd < 90) face(n, player.x - n.x, player.y - n.y);
  n.walkT = moving ? n.walkT + dt * 6 : 0;
  // сами заговаривают, если герой рядом
  if (!n.bubble && pd < 130 && Math.random() < dt * 0.06) { say(n, n.lines[n.li % n.lines.length], 4); n.li++; n.ambient = true; }
  if (!n.bubble) n.ambient = false;
}
function face(n, dx, dy) {
  if (Math.abs(dx) > Math.abs(dy)) { n.dir = 'side'; n.flip = dx < 0; } else { n.dir = dy < 0 ? 'up' : 'down'; n.flip = false; }
}
function nearestNPC(maxD) {
  let best = null, bd = maxD;
  for (const n of world.npcs) { const d = Math.hypot(n.x - player.x, n.y - player.y); if (d < bd) { bd = d; best = n; } }
  return best;
}

// ---------- Колосс за стеной ----------
const col = { x: 1200, rise: 0, phase: 'none', t: 0, next: 22 };
const COL_LINES = ['Опять он смотрит.', 'Не смотри ему в глаза. Говорят, запоминает.', 'Стена выдержит. Стена всегда выдерживала.', 'Тише... он слушает.', 'Доброе утро, громадина. Иди домой.'];
function updateColossus(dt) {
  col.t += dt;
  if (col.phase === 'none') {
    if ((col.next -= dt) <= 0) {
      col.phase = 'rise'; col.t = 0; col.x = Math.max(300, Math.min(world.W - 300, player.x + rnd(-200, 200)));
      for (const tx of world.towers) if (Math.abs(col.x - tx) < 170) col.x = tx + Math.sign(col.x - tx || 1) * 170;
      audio.rumble(); cam.shake = 7; ui.toast('За стеной что-то шевелится…', 3);
      setTimeout(() => audio.bell(), 900);
      const nearby = world.npcs.filter((n) => Math.hypot(n.x - player.x, n.y - player.y) < 450);
      nearby.slice(0, 3).forEach((n, i) => setTimeout(() => say(n, COL_LINES[(i + Math.floor(col.t * 7)) % COL_LINES.length], 4), 1200 + i * 900));
      const bell = world.npcs.find((n) => n.name === 'Звонарь'); if (bell) setTimeout(() => say(bell, 'Колокол опять звонит сам...', 4), 1500);
    }
  } else if (col.phase === 'rise') {
    col.rise = Math.min(1, col.t / 2.4);
    if (col.t > 2.4) { col.phase = 'look'; col.t = 0; }
  } else if (col.phase === 'look') {
    col.x += Math.sign(player.x - col.x) * Math.min(Math.abs(player.x - col.x), 22 * dt);
    if (col.t > 6) { col.phase = 'sink'; col.t = 0; }
  } else if (col.phase === 'sink') {
    col.rise = Math.max(0, 1 - col.t / 2.2);
    if (col.t > 2.2) { col.phase = 'none'; col.rise = 0; col.next = rnd(40, 60); }
  }
  if (col.phase !== 'none') cam.shake = Math.max(cam.shake, col.phase === 'look' ? 0 : 1.2);
}

// ---------- обновление ----------
let reticleFlash = 0, time = 0;
function update(dt) {
  time += dt;
  input.update();
  if (input.take('action')) {
    const n = nearestNPC(70);
    if (n) { n.ambient = false; say(n, n.lines[n.li % n.lines.length], 4.5); n.li++; audio.talk(); }
  }
  updatePlayer(player, input, world, dt, fx);
  for (const n of world.npcs) updateNPC(n, dt);
  for (const g of world.guards) { g.x += g.dir * 22 * dt; if (g.x < g.min || g.x > g.max) g.dir *= -1; }
  for (const d of world.dummies) d.wob *= Math.exp(-3 * dt);
  updateColossus(dt);
  actionBtn.classList.toggle('ready', !!nearestNPC(70));

  // дым из труб и частицы
  if (q.fx) for (const b of world.buildings) if (b.chimney && Math.random() < dt * 1.2 && Math.abs(b.x - cam.x) < 500 && Math.abs(b.y - cam.y) < 400)
    addPart({ x: b.chimney.x, y: b.chimney.y, z: 0, vx: rnd(6, 14), vy: 0, vz: rnd(14, 22), life: rnd(2, 3), r: 4, grow: 6, c: '#d9d4e2', g: 0, smoke: true });
  for (let i = parts.length - 1; i >= 0; i--) {
    const s = parts[i];
    s.life -= dt; if (s.life <= 0) { parts.splice(i, 1); continue; }
    s.x += s.vx * dt; s.y += s.vy * dt; s.vz -= s.g * dt; s.z += s.vz * dt; s.r += (s.grow || 0) * dt;
    if (s.straw && s.z < 0) { s.z = 0; s.vz *= -0.3; s.vx *= 0.6; s.vy *= 0.6; }
  }
  for (let i = slashes.length - 1; i >= 0; i--) if ((slashes[i].t -= dt) <= 0) slashes.splice(i, 1);
  if (reticleFlash > 0) reticleFlash -= dt;

  // камера: ведёт чуть вперёд по ходу движения
  const lead = player.mode === 'air' || player.mode === 'zip' ? 0.22 : 0.12;
  const tx = player.x + player.vx * lead;
  // у стены камера приподнимается, чтобы было видно, что над ней
  const lift = Math.max(0, 420 - player.y) * 0.5;
  const ty = player.y - player.z * 0.6 + player.vy * lead - 20 - lift;
  const k = 1 - Math.exp(-5 * dt);
  cam.x += (tx - cam.x) * k; cam.y += (ty - cam.y) * k;
  const vw = cw / zoom, vh = ch / zoom;
  cam.x = Math.max(vw / 2 - 80, Math.min(world.W - vw / 2 + 80, cam.x));
  cam.y = Math.max(-330 + vh / 2, Math.min(world.H - vh / 2 + 20, cam.y));
  cam.shake *= Math.exp(-6 * dt);

  audio.wind(player.mode === 'air' || player.mode === 'zip' ? Math.hypot(player.vx, player.vy) : 0);
  ui.hud(player, world.npcs, col);
  ui.tick(dt);
}

// ---------- кадр ----------
function heroLook() {
  return { skin: C.skin[0], hair: '#3b2a26', cloth: '#9c6b44', pants: '#ece4d4', cloak: '#3f6b5a', air: player.mode === 'air' || player.mode === 'zip' };
}
function drawPlayer(alpha = 1, shadow = true) {
  const p = player;
  ctx.globalAlpha = alpha;
  const f = p.mode === 'ground' && p.walkT > 0 ? Math.floor(p.walkT) % 4 : 0;
  const look = heroLook();
  look.shadow = false;
  if (shadow) P.ellipse(p.x, p.y, Math.max(4, 9 - p.z * 0.03), Math.max(1.5, 3 - p.z * 0.01), C.shadow);
  D.person(P, p.x, p.y, p.dir, f, p.flip, look, p.z);
  // клинок в руке, пока не бьём
  const hx = p.x + (p.dir === 'side' ? (p.flip ? -7 : 7) : 9), hy = p.y - p.z - 15;
  if (p.attackT <= 0) P.line(hx, hy, hx + (p.flip ? -3 : 3), hy + 10, '#c9c7d6', 2);
  ctx.globalAlpha = 1;
}
function drawRope() {
  const p = player, h = p.hook;
  if (!h) return;
  const a = h.a, ax = a.x, ay = a.y - a.h;
  const sx = p.x, sy = p.y - p.z - 16;
  const k = Math.min(1, h.t / h.shoot);
  const ex = sx + (ax - sx) * k, ey = sy + (ay - sy) * k;
  P.line(sx, sy, ex, ey, C.outline, 2.6);
  P.line(sx, sy, ex, ey, '#d9d4e2', 1.2);
  if (k >= 1) { P.disc(ax, ay, 3.5, C.metal, 1); }
}
function drawReticle(a) {
  const x = a.x, y = a.y - a.h, r = 9 + Math.sin(time * 6) * 1.5;
  ctx.save(); ctx.translate(x, y); ctx.rotate(time * 1.5);
  ctx.strokeStyle = 'rgba(42,34,54,.75)'; ctx.lineWidth = 4;
  for (let i = 0; i < 4; i++) { ctx.beginPath(); ctx.arc(0, 0, r, i * Math.PI / 2 + 0.25, i * Math.PI / 2 + 1.3); ctx.stroke(); }
  ctx.strokeStyle = player.mode === 'air' ? '#4ff0d1' : '#ffe08a'; ctx.lineWidth = 2;
  for (let i = 0; i < 4; i++) { ctx.beginPath(); ctx.arc(0, 0, r, i * Math.PI / 2 + 0.25, i * Math.PI / 2 + 1.3); ctx.stroke(); }
  ctx.restore();
  P.line(x, y, a.x, a.y, 'rgba(255,224,138,0.25)', 1);
}
function drawSlash(s) {
  const p = s.p, k = 1 - s.t / CFG.attack.time, cx = p.x + p.face.x * 6, cy = p.y - p.z - 14 + p.face.y * 4;
  const a0 = s.a - 1.4 * s.side, a1 = s.a + 1.4 * s.side * (k * 2 - 1);
  ctx.globalAlpha = 1 - k;
  ctx.beginPath(); ctx.arc(cx, cy, 30, Math.min(a0, a1), Math.max(a0, a1));
  ctx.strokeStyle = C.outline; ctx.lineWidth = 7; ctx.lineCap = 'round'; ctx.stroke();
  ctx.strokeStyle = '#f4f1fa'; ctx.lineWidth = 4; ctx.stroke();
  ctx.globalAlpha = 1;
}

function render() {
  const s = q.scale;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.fillStyle = C.fogDark; ctx.fillRect(0, 0, canvas.width, canvas.height);
  const sh = cam.shake > 0.2 ? cam.shake : 0;
  const ox = sh ? rnd(-sh, sh) : 0, oy = sh ? rnd(-sh, sh) : 0;
  ctx.setTransform(s * zoom, 0, 0, s * zoom, s * (cw / 2 - (cam.x + ox) * zoom), s * (ch / 2 - (cam.y + oy) * zoom));
  P.lw = 1.7 / zoom;
  const vw = cw / zoom, vh = ch / zoom;
  const view = { x0: cam.x - vw / 2, x1: cam.x + vw / 2, y0: cam.y - vh / 2, y1: cam.y + vh / 2 };
  const inView = (x, y, m = 160, up = 320) => x > view.x0 - m && x < view.x1 + m && y > view.y0 - m && y < view.y1 + up;

  D.drawGround(P, world, time, q);
  if (q.shadows) D.drawShadows(P, world, view);

  // Колосс за стеной, потом дымка, чтобы он казался далеко
  if (col.rise > 0 && view.y0 < 0) {
    D.drawColossusHead(P, col.x, col.rise, time, q);
    ctx.fillStyle = 'rgba(201,195,214,0.28)'; ctx.fillRect(col.x - 200, -420, 400, 330);
  }

  // всё, что стоит на земле, — по глубине
  const list = [];
  for (const b of world.buildings) if (inView(b.x + b.w / 2, b.y + b.d, b.w / 2 + 60, 340)) list.push([b.y + b.d, () => b.kind === 'house' ? D.drawHouse(P, b) : b.kind === 'church' ? D.drawChurch(P, b, time) : D.drawBarracks(P, b, time)]);
  if (view.y0 < WALL.front + 40) {
    list.push([WALL.front, () => D.drawWall(P, world, time, col, q)]);
    for (const x of world.towers) if (inView(x, WALL.front, 120)) list.push([WALL.front + 40, () => D.drawTower(P, x, time)]);
  }
  for (const t of world.trees) if (inView(t.x, t.y)) list.push([t.y, () => D.drawTree(P, t)]);
  for (const l of world.lanterns) if (inView(l.x, l.y)) list.push([l.y, () => D.drawLantern(P, l, q, time)]);
  for (const p of world.props) if (inView(p.x, p.y, 200)) list.push([p.y, () => D.drawProp(P, p, time)]);
  for (const d of world.dummies) if (inView(d.x, d.y)) list.push([d.y, () => D.drawDummy(P, d, time)]);
  for (const n of world.npcs) if (inView(n.x, n.y)) list.push([n.y, () => D.person(P, n.x, n.y, n.dir, n.walkT ? Math.floor(n.walkT) % 4 : 0, n.flip, { ...n.look, kid: n.kid, spear: n.guard })]);
  const high = player.z > 26;
  if (!high) list.push([player.y, () => drawPlayer()]);
  else list.push([player.y, () => P.ellipse(player.x, player.y, Math.max(4, 9 - player.z * 0.03), 3, C.shadow)]);
  list.sort((a, b) => a[0] - b[0]);
  for (const [, fn] of list) fn();

  // дым и пар
  for (const s2 of parts) {
    if (!inView(s2.x, s2.y)) continue;
    ctx.globalAlpha = Math.min(1, s2.life / s2.max * 1.4) * (s2.smoke ? 0.55 : 0.9);
    if (s2.straw) P.line(s2.x - 2, s2.y - s2.z, s2.x + 2, s2.y - s2.z - 1, s2.c, s2.r);
    else P.disc(s2.x, s2.y - s2.z, s2.r, s2.c, s2.smoke ? 0 : 0);
  }
  ctx.globalAlpha = 1;

  if (high) drawPlayer(1, false);
  else drawPlayer(0.28, false); // силуэт сквозь дома: невидим, если герой и так на виду
  drawRope();
  for (const sl of slashes) drawSlash(sl);
  if (player.target) drawReticle(player.target);

  // реплики поверх всего
  for (const n of world.npcs) if (n.bubble && inView(n.x, n.y)) {
    const b = n.bubble, a = Math.min(1, b.t * 3, (b.max - b.t) * 6);
    D.bubble(P, n.x, n.y - (n.kid ? 30 : 38), b.text, a);
  }

  // свет: тёплый солнечный тон и виньетка (в экранных координатах)
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  if (q.light) {
    const W2 = canvas.width, H2 = canvas.height;
    const g = ctx.createLinearGradient(0, 0, W2, H2);
    g.addColorStop(0, 'rgba(255,214,150,0.16)'); g.addColorStop(1, 'rgba(90,70,140,0.10)');
    ctx.fillStyle = g; ctx.fillRect(0, 0, W2, H2);
    const v = ctx.createRadialGradient(W2 / 2, H2 / 2, Math.min(W2, H2) * 0.35, W2 / 2, H2 / 2, Math.max(W2, H2) * 0.75);
    v.addColorStop(0, 'rgba(42,34,54,0)'); v.addColorStop(1, `rgba(42,34,54,${0.32 + col.rise * 0.2})`);
    ctx.fillStyle = v; ctx.fillRect(0, 0, W2, H2);
  }
}

// ---------- цикл ----------
let last = performance.now(), acc = 0, frames = 0, fpsT = 0;
function loop(now) {
  requestAnimationFrame(loop);
  const minDt = settings.fps === 30 ? 1 / 31 : 0;
  const raw = (now - last) / 1000;
  if (raw < minDt) return;
  last = now;
  if (paused || document.hidden) return;
  const dt = Math.min(0.05, raw);
  acc = dt;
  update(acc);
  render();
  frames++; fpsT += raw;
  if (fpsT > 0.5) { ui.fps(Math.round(frames / fpsT)); frames = 0; fpsT = 0; }
}
ready = true;
requestAnimationFrame(loop);
document.addEventListener('visibilitychange', () => { if (document.hidden) audio.suspend(); else { audio.unlock(); last = performance.now(); } });

if ('serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js').catch(() => {});

window.__hb = { world, player, input, col, cam, settings, get zoom() { return zoom; } };
