// Кат-сцены на движке игры: камера, актёры, Колоссы, реплики, рассказчик, затемнение.
// Сцена пишется простым текстом, по строке на действие:
//   veda: Подъём.                 — реплика (ключ из CAST)
//   > Двенадцать лет назад…       — рассказчик
//   @cam x y [зум] [сек]          — камера плывёт к точке
//   @follow id                    — камера следит за актёром
//   @at id x y [dir] [z]          — поставить актёра (hero — сам герой)
//   @walk id x y [скорость]       — пойти (сцена идёт дальше)
//   @go id x y [скорость]         — пойти и дождаться
//   @face id down|up|left|right|id
//   @wait сек · @fade out|in [сек] · @clock час · @shake сила · @sound имя
//   @title Заголовок | подзаголовок
//   @col tag вид x y [угол°] · @colgo tag x y [скорость] · @colpose tag поза · @colface tag x y · @coldel tag
//   @fire x y · @light x y r · @hide id · @keep id
//   @hold — после сцены Колоссы, огонь и свет остаются (для выбора между сценами)
import { sceneColossus } from './colossus.js';

export function parseScript(src) {
  if (Array.isArray(src)) return src;
  const out = [];
  for (const raw of String(src || '').split('\n')) {
    const l = raw.trim();
    if (!l || l.startsWith('#')) continue;
    if (l[0] === '@') {
      const m = l.slice(1).match(/^(\w+)\s*(.*)$/);
      if (!m) continue;
      const op = m[1], rest = m[2];
      if (op === 'title') { const [a, b] = rest.split('|'); out.push({ op, a: a.trim(), b: (b || '').trim() }); continue; }
      out.push({ op, args: rest.split(/\s+/).filter(Boolean).map((v) => (/^-?\d+(\.\d+)?$/.test(v) ? Number(v) : v)) });
    } else if (l[0] === '>') out.push({ op: 'narr', text: l.slice(1).trim() });
    else {
      const m = l.match(/^([a-z0-9_]+):\s*(.+)$/);
      if (m) out.push({ op: 'say', who: m[1], text: m[2] });
      else out.push({ op: 'narr', text: l });
    }
  }
  return out;
}

const DIRS = { down: ['down', false], up: ['up', false], left: ['side', true], right: ['side', false] };
export function faceTo(n, dx, dy) {
  if (Math.abs(dx) > Math.abs(dy)) { n.dir = 'side'; n.flip = dx < 0; } else { n.dir = dy < 0 ? 'up' : 'down'; n.flip = false; }
}
// шаг к цели; true — дошёл
export function stepWalker(n, dt) {
  const g = n.goal;
  if (!g) return true;
  const dx = g.x - n.x, dy = g.y - n.y, d = Math.hypot(dx, dy), s = (g.speed || 60) * dt;
  if (d <= s) { n.x = g.x; n.y = g.y; n.goal = null; n.walkT = 0; return true; }
  n.x += (dx / d) * s; n.y += (dy / d) * s; faceTo(n, dx, dy);
  n.walkT = (n.walkT || 0) + dt * (g.speed || 60) / 9;
  return false;
}

export function createCine(env) {
  const { CAST, world, player, audio } = env;
  const root = document.getElementById('root');
  const box = document.createElement('div');
  box.id = 'cine'; box.hidden = true;
  box.innerHTML = `<div class="cbar top"></div><div class="cbar bot"></div>
    <div id="cineTitle"><b></b><i></i></div>
    <div id="cineNarr"></div>
    <div id="cineLine"><b id="cineName"></b><p id="cineText"></p></div>
    <div id="cineFade"></div>
    <button id="cineLog">История</button>
    <button id="cineSkip">Пропустить ⏭</button>`;
  root.appendChild(box);
  const histEl = document.createElement('div');
  histEl.id = 'cineHist'; histEl.hidden = true;
  histEl.innerHTML = '<div class="hhead"><b>Что было сказано</b><button id="cineHistX">✕</button></div><div class="hbody"></div>';
  root.appendChild(histEl);
  const $ = (s) => box.querySelector(s);
  const titleEl = $('#cineTitle'), narrEl = $('#cineNarr'), lineEl = $('#cineLine'), nameEl = $('#cineName'), textEl = $('#cineText'), fadeEl = $('#cineFade');
  const histBody = histEl.querySelector('.hbody');

  // ---------- история реплик: всё, что сказано в сценах и по ходу заданий ----------
  const log = [];
  function note(who, text, narration = false) {
    const last = log[log.length - 1];
    if (last && last.text === text && last.who === who) return;
    log.push({ who, text, narr: narration });
    if (log.length > 400) log.splice(0, log.length - 400);
  }
  function openLog() {
    histBody.innerHTML = '';
    for (const e of log) {
      const row = document.createElement('p');
      if (e.sep) { row.className = 'hsep'; row.textContent = e.sep; }
      else if (e.narr || !CAST[e.who]) { row.className = 'hnarr'; row.textContent = e.text; }
      else { const b = document.createElement('b'); b.textContent = CAST[e.who].name; b.style.color = CAST[e.who].col || '#ffe08a'; row.append(b, document.createTextNode(e.text)); }
      histBody.appendChild(row);
    }
    if (!log.length) { const row = document.createElement('p'); row.className = 'hnarr'; row.textContent = 'Пока ничего.'; histBody.appendChild(row); }
    histEl.hidden = false; histBody.scrollTop = histBody.scrollHeight;
  }
  const closeLog = () => { histEl.hidden = true; };
  histEl.addEventListener('pointerdown', (e) => e.stopPropagation());
  histEl.querySelector('#cineHistX').addEventListener('click', (e) => { e.stopPropagation(); closeLog(); });
  $('#cineLog').addEventListener('pointerdown', (e) => e.stopPropagation());
  $('#cineLog').addEventListener('click', (e) => { e.stopPropagation(); openLog(); });

  const S = {
    active: false, cmds: [], i: 0, wait: 0, block: null, onEnd: null,
    view: { x: 0, y: 0, z: 1 }, from: null, to: null, camT: 0, camD: 0, follow: null,
    cols: [], fires: [], lights: [], fade: 0, fadeTo: 0, fadeV: 0,
  };
  const moved = new Map(), temps = new Set(), kept = new Set();

  // ---------- актёры ----------
  function actor(id, x, y) {
    if (id === 'hero') return player;
    const c = CAST[id] || { name: id };
    let n = c.npc ? world.npcs.find((q) => q.name === c.npc) : world.npcs.find((q) => q.aid === id);
    if (!n) {
      n = { name: c.name, aid: id, x: x ?? 0, y: y ?? 0, z: 0, temp: true, patrol: null, lines: c.lines || ['…'], li: 0, ti: 1, wait: 0, dir: 'down', flip: false, walkT: 0, bubble: null, look: { ...(c.look || {}) }, kid: !!c.kid };
      world.npcs.push(n); temps.add(n);
    } else if (!n.temp && !moved.has(n)) moved.set(n, { x: n.x, y: n.y, z: n.z || 0, patrol: n.patrol });
    n.held = true;
    return n;
  }
  function release(id) {
    const n = typeof id === 'string' ? (id === 'hero' ? null : world.npcs.find((q) => q.aid === id || (CAST[id] && q.name === CAST[id].npc))) : id;
    if (!n) return;
    kept.delete(n);
    n.held = false; n.goal = null; n.bubble = null;
    if (temps.has(n)) { temps.delete(n); const k = world.npcs.indexOf(n); if (k >= 0) world.npcs.splice(k, 1); }
    else if (moved.has(n)) { Object.assign(n, moved.get(n)); n.walkT = 0; moved.delete(n); }
  }
  function keep(id) { const n = actor(id); if (n !== player) kept.add(n); return n; }

  // ---------- шаги сцены ----------
  const num = (v, d) => (typeof v === 'number' ? v : d);
  function camTo(x, y, z, t) {
    S.follow = null;
    if (!t) { S.view.x = x; S.view.y = y; S.view.z = z; S.to = null; return; }
    S.from = { ...S.view }; S.to = { x, y, z }; S.camT = 0; S.camD = t;
  }
  function col(tag) { return S.cols.find((c) => c.tag === tag); }
  function exec(c, instant) {
    const a = c.args || [];
    switch (c.op) {
      case 'cam': camTo(a[0], a[1] - 20, num(a[2], 1), instant ? 0 : num(a[3], 0)); break;
      case 'follow': S.follow = a[0]; break;
      case 'at': { const n = actor(a[0], a[1], a[2]); n.x = a[1]; n.y = a[2]; if (a[3] && DIRS[a[3]]) [n.dir, n.flip] = DIRS[a[3]]; if (typeof a[4] === 'number') n.z = a[4]; else if (n !== player) n.z = 0; if (n === player) { Object.assign(player, { vx: 0, vy: 0, mode: 'ground', hook: null, atk: null }); player.z = num(a[4], 0); if (a[3] && DIRS[a[3]]) { const [d, f] = DIRS[a[3]]; player.face.x = d === 'side' ? (f ? -1 : 1) : 0; player.face.y = d === 'down' ? 1 : d === 'up' ? -1 : 0; } } break; }
      case 'walk': case 'go': { const n = actor(a[0]); if (instant) { n.x = a[1]; n.y = a[2]; n.goal = null; } else n.goal = { x: a[1], y: a[2], speed: num(a[3], 60) }; if (c.op === 'go' && !instant) S.block = { walk: n }; break; }
      case 'face': { const n = actor(a[0]); if (DIRS[a[1]]) [n.dir, n.flip] = DIRS[a[1]]; else { const o = actor(a[1]); faceTo(n, o.x - n.x, o.y - n.y); } if (n === player) syncHeroFace(); break; }
      case 'wait': if (!instant) S.wait = a[0]; break;
      case 'fade': S.fadeTo = a[0] === 'out' ? 1 : 0; if (instant) S.fade = S.fadeTo; else { S.fadeV = 1 / Math.max(0.05, num(a[1], 0.8)); S.block = { fade: true }; } break;
      case 'clock': env.setClock(a[0]); break;
      case 'shake': if (!instant) env.shake(num(a[0], 6)); break;
      case 'sound': if (!instant && audio[a[0]]) audio[a[0]](); break;
      case 'title': if (!instant) { titleEl.querySelector('b').textContent = c.a; titleEl.querySelector('i').textContent = c.b; titleEl.className = 'show'; S.block = { title: 3 }; } break;
      case 'col': { const k = col(a[0]); if (k) S.cols.splice(S.cols.indexOf(k), 1); const cc = sceneColossus(a[1], a[2], a[3], (num(a[4], 90) * Math.PI) / 180); cc.tag = a[0]; cc.id = 900 + S.cols.length; S.cols.push(cc); break; }
      case 'colgo': { const k = col(a[0]); if (k) { if (instant) { k.x = a[1]; k.y = a[2]; } else k.goal = { x: a[1], y: a[2], speed: num(a[3], 40) }; } break; }
      case 'colpose': { const k = col(a[0]); if (k) { k.state = a[1]; k.st = 0; } break; }
      case 'colface': { const k = col(a[0]); if (k) k.a = Math.atan2(a[2] - k.y, a[1] - k.x); break; }
      case 'coldel': { const k = col(a[0]); if (k) S.cols.splice(S.cols.indexOf(k), 1); break; }
      case 'fire': S.fires.push({ x: a[0], y: a[1] }); break;
      case 'light': S.lights.push({ x: a[0], y: a[1], r: num(a[2], 120) }); break;
      case 'hide': { const n = actor(a[0]); kept.delete(n); release(n); break; }
      case 'keep': keep(a[0]); break;
      case 'hold': S.hold = true; break;
      case 'say': case 'narr': if (!instant) showLine(c); else note(c.who, c.text, c.op === 'narr'); break;
    }
  }
  function syncHeroFace() {
    const p = player;
    p.face.x = p.dir === 'side' ? (p.flip ? -1 : 1) : 0; p.face.y = p.dir === 'down' ? 1 : p.dir === 'up' ? -1 : 0;
  }

  // ---------- реплики ----------
  let typed = 0, full = '', hold = 0, narr = false;
  function showLine(c) {
    narr = c.op === 'narr' || !CAST[c.who];
    full = c.text; typed = 0; hold = 0;
    note(c.who, c.text, narr); lineEl.classList.remove('ready'); narrEl.classList.remove('ready');
    if (narr) { narrEl.textContent = ''; narrEl.classList.add('show'); lineEl.classList.remove('show'); }
    else {
      const who = CAST[c.who];
      nameEl.textContent = who.name; nameEl.style.color = who.col || '#ffe08a';
      textEl.textContent = ''; lineEl.classList.add('show'); narrEl.classList.remove('show');
      if (c.who !== 'hero') { const n = world.npcs.find((q) => q.aid === c.who || (who.npc && q.name === who.npc)); if (n && Math.hypot(n.x - player.x, n.y - player.y) < 400) { faceTo(n, player.x - n.x, player.y - n.y); } }
      audio.talk();
    }
    S.block = { line: true };
  }
  function tapLine() {
    if (!S.block || !S.block.line) return;
    if (typed < full.length) typed = full.length; else hold = 1;
  }
  box.addEventListener('pointerdown', (e) => { if (e.target.id === 'cineSkip' || !histEl.hidden) return; e.preventDefault(); tapLine(); });
  window.addEventListener('keydown', (e) => {
    if (!histEl.hidden) { if (e.code === 'Escape' || e.code === 'KeyL') closeLog(); return; }
    if (!S.active) return;
    if (e.code === 'Space' || e.code === 'Enter' || e.code === 'KeyE') tapLine();
    if (e.code === 'KeyL') openLog();
    if (e.code === 'Escape') skip();
  });
  $('#cineSkip').addEventListener('pointerdown', (e) => e.stopPropagation());
  $('#cineSkip').addEventListener('click', (e) => { e.stopPropagation(); skip(); });

  function play(src, onEnd) {
    const cmds = parseScript(src);
    if (!S.hold) { S.cols.length = 0; S.fires.length = 0; S.lights.length = 0; }
    // затемнение от прошлой сцены (например, пропущенной посреди «@fade out») не должно перейти в новую
    if (!S.hold) { S.fade = 0; S.fadeTo = 0; }
    Object.assign(S, { active: true, cmds, i: 0, wait: 0, block: null, onEnd, follow: null, to: null, hold: false });
    if (log.length && !log[log.length - 1].sep && cmds.some((c) => c.text)) log.push({ sep: '· · ·' });
    if (!S.cmds.some((c) => c.op === 'cam') || !S.kept) { S.view.x = player.x; S.view.y = player.y - player.z * 0.75 - 20; S.view.z = 1; }
    box.hidden = false; document.body.classList.add('cine');
    Object.assign(player, { vx: 0, vy: 0, atk: null, hook: null });
    if (player.mode === 'zip' || player.mode === 'air') player.mode = 'ground';
  }
  function skip() {
    if (!S.active) return;
    for (; S.i < S.cmds.length; S.i++) exec(S.cmds[S.i], true);
    S.fade = 0; finish();
  }
  function finish() {
    S.active = false; S.block = null;
    box.hidden = true; document.body.classList.remove('cine');
    titleEl.className = ''; narrEl.classList.remove('show'); lineEl.classList.remove('show'); closeLog();
    S.kept = S.hold;
    if (!S.hold) { S.cols.length = 0; S.fires.length = 0; S.lights.length = 0; }
    for (const n of [...temps]) if (!kept.has(n)) release(n);
    for (const n of [...moved.keys()]) if (!kept.has(n)) release(n);
    for (const n of kept) { n.goal = null; }
    player.walkT = 0;
    S.fade = 0; fadeEl.style.opacity = 0;
    const cb = S.onEnd; S.onEnd = null;
    if (cb) cb();
  }

  function update(dt) {
    if (!S.active || !histEl.hidden) return;
    // актёры и Колоссы сцены
    for (const n of world.npcs) if (n.held && n.goal) stepWalker(n, dt);
    if (player.goal) { stepWalker(player, dt); syncHeroFace(); }
    for (const c of S.cols) {
      c.st += dt;
      if (c.goal) {
        const dx = c.goal.x - c.x, dy = c.goal.y - c.y, d = Math.hypot(dx, dy), s = c.goal.speed * dt;
        c.state = c.goal.speed > 60 ? 'chase' : 'wander';
        if (d <= s) { c.goal = null; c.state = 'recover'; c.st = 1; } else { c.a = Math.atan2(dy, dx); c.x += (dx / d) * s; c.y += (dy / d) * s; c.walk += dt * c.goal.speed * 0.08; }
      }
    }
    // камера
    if (S.follow) { const n = actor(S.follow); S.view.x += (n.x - S.view.x) * Math.min(1, dt * 4); S.view.y += (n.y - (n.z || 0) * 0.75 - 20 - S.view.y) * Math.min(1, dt * 4); }
    else if (S.to) {
      S.camT += dt; const k = Math.min(1, S.camT / S.camD), e = k < 0.5 ? 2 * k * k : 1 - (-2 * k + 2) ** 2 / 2;
      S.view.x = S.from.x + (S.to.x - S.from.x) * e; S.view.y = S.from.y + (S.to.y - S.from.y) * e; S.view.z = S.from.z + (S.to.z - S.from.z) * e;
      if (k >= 1) S.to = null;
    }
    // затемнение
    if (S.fade !== S.fadeTo) { const d = S.fadeV * dt; S.fade = S.fade < S.fadeTo ? Math.min(S.fadeTo, S.fade + d) : Math.max(S.fadeTo, S.fade - d); }
    fadeEl.style.opacity = S.fade.toFixed(3);
    // текущий шаг
    const b = S.block;
    if (b) {
      if (b.line) {
        if (typed < full.length) {
          typed = Math.min(full.length, typed + dt * 48); (narr ? narrEl : textEl).textContent = full.slice(0, Math.floor(typed));
          if (typed >= full.length) (narr ? narrEl : lineEl).classList.add('ready');
        } else if (hold > 0) { S.block = null; hold = 0; lineEl.classList.remove('show', 'ready'); narrEl.classList.remove('show', 'ready'); }
      } else if (b.walk) { if (!b.walk.goal) S.block = null; }
      else if (b.fade) { if (S.fade === S.fadeTo) S.block = null; }
      else if (b.title !== undefined) { if ((b.title -= dt) <= 0) { titleEl.className = ''; S.block = null; } }
      if (S.block) return;
    }
    if (S.wait > 0) { S.wait -= dt; return; }
    while (S.i < S.cmds.length && !S.block && S.wait <= 0) exec(S.cmds[S.i++], false);
    if (S.i >= S.cmds.length && !S.block && S.wait <= 0) finish();
  }

  return {
    play, skip, update, actor, keep, release, S, note, openLog, closeLog,
    get logOpen() { return !histEl.hidden; },
    get active() { return S.active; },
    get view() { return S.view; },
    get cols() { return S.cols; },
    get fires() { return S.fires; },
    get lights() { return S.lights; },
  };
}
