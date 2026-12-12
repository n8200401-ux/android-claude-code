// Этап 0: прототип полёта. Кусок города, стена Подол, тросы, пар, кольца на время.
import { CFG } from './config.js';
import { createWorld, nearby } from './world.js';
import { createPlayer, resetPlayer, fireHook, releaseHook, boost, stepPlayer } from './player.js';
import { createRenderer } from './render.js';
import { createAudio } from './audio.js';
import { bindInput } from './input.js';

const $ = (id) => document.getElementById(id);
const store = {
  get(k, d) { try { const v = localStorage.getItem(k); return v === null ? d : JSON.parse(v); } catch (_) { return d; } },
  set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch (_) {} },
};
const buzz = (p) => { try { navigator.vibrate && navigator.vibrate(p); } catch (_) {} };

const world = createWorld(7);
const player = createPlayer(world.start.x, world.start.y);
const renderer = createRenderer($('game'));
const audio = createAudio();
const cam = { x: world.start.x, y: world.start.y - 200, scale: 1, viewH: CFG.camera.viewH, shake: 0 };
const particles = [];
const events = [];
const course = { next: 0, startT: 0, running: false, best: store.get('hb.best', null) };
let time = 0, attaches = 0, paused = false;

// ---------- Управление ----------
bindInput($('game'), {
  any: () => audio.unlock(),
  hookDown(side, sx, sy) {
    const [wx, wy] = renderer.toWorld(cam, sx, sy);
    fireHook(player, world, side, wx, wy, events);
  },
  hookUp: (side) => releaseHook(player, side),
  boost: () => boost(player, events),
  reset,
});

for (const id of ['boostL', 'boostR']) {
  $(id).addEventListener('pointerdown', (e) => {
    e.preventDefault();
    e.stopPropagation();
    audio.unlock();
    boost(player, events);
  });
}
$('resetBtn').addEventListener('click', reset);
$('fsBtn').addEventListener('click', () => {
  try {
    if (document.fullscreenElement) document.exitFullscreen();
    else document.documentElement.requestFullscreen().then(() => screen.orientation?.lock?.('landscape')).catch(() => {});
  } catch (_) {}
});

function reset() {
  resetPlayer(player, world.start.x, world.start.y);
  course.next = 0;
  course.running = false;
  particles.length = 0;
}

// ---------- Подсказки ----------
const touch = matchMedia('(pointer: coarse)').matches;
$('hint').innerHTML = touch
  ? 'Коснись здания: <b>левая</b> половина экрана — левый трос, <b>правая</b> — правый.<br>Держи палец — трос тянет. Отпусти — летишь по инерции. <b>ПАР</b> — рывок.'
  : '<b>ЛКМ / ПКМ</b> (или Q / E) — тросы в точку курсора. Держи — тянет, отпусти — летишь.<br><b>Пробел</b> — рывок паром, <b>R</b> — заново.';
if (!touch) { $('boostL').hidden = true; $('boostR').hidden = true; }

let toastTimer = 0;
function toast(text, sec = 2.5) {
  $('toast').textContent = text;
  $('toast').classList.add('show');
  toastTimer = sec;
}

// Портретная ориентация: просим повернуть
const portrait = matchMedia('(orientation: portrait)');
let rotateDismissed = false;
function checkRotate() {
  $('rotate').classList.toggle('show', touch && portrait.matches && !rotateDismissed);
}
portrait.addEventListener('change', checkRotate);
$('rotateSkip').addEventListener('click', () => { rotateDismissed = true; checkRotate(); });
checkRotate();

// ---------- Частицы ----------
function puff(x, y, vx, vy, type, n, size) {
  for (let i = 0; i < n; i++) {
    const life = 0.3 + Math.random() * 0.4;
    particles.push({
      x, y, type, size, life, max: life,
      vx: vx + (Math.random() - 0.5) * 200, vy: vy + (Math.random() - 0.5) * 200,
    });
  }
}

function handleEvents() {
  for (const e of events) {
    switch (e.type) {
      case 'fire': audio.fire(); break;
      case 'attach':
        audio.attach(); buzz(12);
        puff(e.x, e.y, 0, 0, 'spark', 5, 3);
        if (++attaches === 3) setTimeout(() => $('hint').classList.add('hide'), 4000);
        break;
      case 'miss': audio.miss(); break;
      case 'boost':
        audio.boost(); buzz(20);
        puff(player.x, player.y, -e.dx * 300, -e.dy * 300, 'steam', 10, 6);
        break;
      case 'empty': audio.empty(); $('steamFill').classList.add('flash'); break;
      case 'impact':
        audio.impact(e.speed); buzz(Math.min(60, e.speed / 30));
        cam.shake = Math.min(18, e.speed / 120);
        puff(e.x, e.y + 10, 0, -100, 'dust', 8, 6);
        break;
    }
  }
  events.length = 0;
}

// ---------- Трасса колец ----------
function updateCourse() {
  const g = world.rings[course.next];
  if (!g) return;
  if (Math.hypot(player.x - g.x, player.y - g.y) > g.r + CFG.radius) return;
  if (course.next === 0) { course.running = true; course.startT = time; }
  course.next++;
  audio.ring(); buzz(25);
  puff(g.x, g.y, 0, 0, 'spark', 12, 3);
  if (course.next === world.rings.length) {
    const t = time - course.startT;
    const record = course.best === null || t < course.best;
    if (record) { course.best = t; store.set('hb.best', t); }
    course.running = false;
    audio.finish(); buzz([40, 60, 80]);
    toast(`Финиш! ${fmt(t)}${record ? ' — рекорд!' : ''}`, 4);
    setTimeout(() => { course.next = 0; }, 3000);
  }
}

const fmt = (t) => `${Math.floor(t / 60)}:${(t % 60).toFixed(1).padStart(4, '0')}`;

// ---------- Камера ----------
function updateCamera(dt) {
  const C = CFG.camera;
  const sp = Math.hypot(player.vx, player.vy);
  const k = Math.min(1, sp / C.fastSpeed);
  const target = C.viewH + (C.viewHFast - C.viewH) * k;
  cam.viewH += (target - cam.viewH) * Math.min(1, dt * 1.5);
  const { W, H } = renderer.size();
  cam.scale = Math.min(H, W * 1.1) / cam.viewH;

  const tx = player.x + player.vx * C.lookahead;
  const ty = player.y + player.vy * C.lookahead * 0.6 - 60;
  const a = 1 - Math.exp(-C.smooth * dt);
  cam.x += (tx - cam.x) * a;
  cam.y += (ty - cam.y) * a;

  // земля не выше 86% экрана, края мира не видны
  cam.y = Math.min(cam.y, -0.36 * H / cam.scale);
  const halfW = W / 2 / cam.scale;
  cam.x = Math.max(-150 + halfW, Math.min(world.width + 150 - halfW, cam.x));
  cam.shake *= Math.exp(-10 * dt);
}

// ---------- Интерфейс ----------
function updateHud() {
  const sp = Math.hypot(player.vx, player.vy);
  $('speed').textContent = `${Math.round((sp / CFG.pxPerMeter) * 3.6)} км/ч`;
  const st = $('steamFill');
  st.style.width = `${(player.steam / CFG.steam.max) * 100}%`;
  st.classList.toggle('low', player.steam < CFG.steam.cost);
  if (st.classList.contains('flash') && player.steam >= CFG.steam.cost) st.classList.remove('flash');
  const n = world.rings.length;
  const t = course.running ? fmt(time - course.startT) : course.best !== null ? `рекорд ${fmt(course.best)}` : 'пролети через кольца';
  $('course').textContent = `◯ ${course.next}/${n} · ${t}`;
}

// ---------- Цикл ----------
const STEP = 1 / 240;
let last = performance.now(), acc = 0;

function frame(now) {
  const dt = Math.min(0.05, (now - last) / 1000);
  last = now;
  if (!paused) {
    acc += dt;
    const near = nearby(world, player.x, 900);
    while (acc >= STEP) { stepPlayer(player, near, STEP, events); acc -= STEP; }
    time += dt;
    updateCourse();
    handleEvents();
    for (const q of particles) { q.life -= dt; q.x += q.vx * dt; q.y += q.vy * dt; q.vx *= 0.96; q.vy *= 0.96; }
    for (let i = particles.length - 1; i >= 0; i--) if (particles[i].life <= 0) particles.splice(i, 1);
    updateCamera(dt);
    audio.wind(Math.hypot(player.vx, player.vy));
    if (toastTimer > 0 && (toastTimer -= dt) <= 0) $('toast').classList.remove('show');
  }
  renderer.draw({ cam, world, player, particles, course, time });
  updateHud();
  requestAnimationFrame(frame);
}

window.addEventListener('resize', () => { renderer.resize(); checkRotate(); });
document.addEventListener('visibilitychange', () => {
  paused = document.hidden;
  if (paused) { audio.suspend(); releaseHook(player, 'L'); releaseHook(player, 'R'); }
  last = performance.now();
});

requestAnimationFrame(frame);

// Для отладки из консоли
window.__hb = { world, player, cam, course, CFG };

if ('serviceWorker' in navigator && location.protocol === 'https:') {
  navigator.serviceWorker.register('sw.js').catch(() => {});
}
