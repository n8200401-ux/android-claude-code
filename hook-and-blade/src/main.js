// Главный цикл: мир, герой, жители, Колоссы, задания, разведка, день и ночь,
// игра вдвоём, камера и сборка кадра.
import { CFG, C } from './config.js';
import { createPainter } from './painter.js';
import { createWorld, floorAt, climbTarget, RING } from './world.js';
import * as D from './draw.js';
import * as R25 from './r25.js';
import { pr, billboard } from './r25.js';
import { createPlayer, updatePlayer, hurtPlayer, respawn, startReload, startPump } from './player.js';
import { WEAPON, RANGED_CORE, XP, addXp, weaponDamage, gearSave, UPM, recompute } from './gear.js';
import { createTavern, MENU } from './interior.js';
import { createColossi, updateColossi, hurtColossus, corePos, bodyR, snapshot, applySnapshot, smoothColossi, KINDS, spawnTagged } from './colossus.js';
import { createInput } from './input.js';
import { createAudio } from './audio.js';
import { createQuests, loadSave, writeSave, clearSave } from './quests.js';
import { createCine, parseScript } from './cine.js';
import { createMissions } from './missions.js';
import { CAST, ACTS, PROLOGUE, MISSIONS } from './story.js';
import { createNet } from './net.js';
import { viewSize } from './screen.js';
import { createUI, loadSettings, qualityParams, seen, markSeen } from './ui.js';

const canvas = document.getElementById('game');
const ctx = canvas.getContext('2d');
const P = createPainter(ctx, C.outline);
const save = loadSave();
const world = createWorld(3);
const player = createPlayer(world, save && save.player);
if (save && save.pos) { player.x = save.pos.x; player.y = save.pos.y; }
const quests = createQuests(save && save.quests);
// первое задание дарит арбалет — и тем, кто прошёл его до появления оружия
if (quests.st.qi >= 1 && player.weapons.crossbow === undefined) { player.weapons.crossbow = 0; player.ammo.crossbow = WEAPON.crossbow.mag; }
if (save && save.chests) for (const c of world.chests) if (save.chests.includes(c.id)) c.opened = true;
const colossi = createColossi(world);
for (const c of colossi) c.anchor = { x: c.x, y: c.y, h: 100, kind: 'colossus', c };
const audio = createAudio();
const settings = loadSettings();
let q = qualityParams(settings);
let paused = false, ready = false;
let clockT = save && save.clock != null ? save.clock : (CFG.day * 8) / 24;

const ui = createUI(world, settings, {
  pause(on) { paused = on; if (!on) last = performance.now(); },
  settings() { q = qualityParams(settings); audio.setVolume(settings.volume); resize(); if (ready) render(); },
  reset() { clearSave(); saveOff = true; location.reload(); },
  bought(text) { audio.chest(); ui.toast(text); doSave(); },
  skill(k) { audio.pickup(); ui.toast(`${k.name}: ${k.text}`, 1.6); doSave(); },
  weapon(w) { fx.event('weapon', w); doSave(); },
  openHero() { ui.openHero(player); },
  abandon() { const c = missions.current(); if (c && confirm(`Отложить задание «${c.title}»? Метка останется на карте.`)) missions.abandon(); },
  net(cmd, arg) { if (cmd === 'host') net.host(); else if (cmd === 'join') net.join(arg); else { net.leave(); friend = null; ui.netState('idle'); } },
});
ui.loadExplored(save && save.explored);
audio.setVolume(settings.volume);

const hint = document.getElementById('hint');
const input = createInput({
  zone: document.getElementById('stickZone'),
  stick: document.getElementById('stick'),
  knob: document.getElementById('knob'),
  buttons: { attack: document.getElementById('bAttack'), hook: document.getElementById('bHook'), steam: document.getElementById('bSteam'), action: document.getElementById('bAction'), climb: document.getElementById('bClimb'), swap: document.getElementById('bSwap') },
  onFirst() { audio.unlock(); if (!hint.classList.contains('hide')) { hint.classList.add('hide'); markSeen('hint3'); } },
});
if (seen('hint3')) hint.classList.add('hide');
D.makePatterns(ctx, world);
// Телефон может стереть холсты, пока игра в фоне (звонок, шторка, свернули).
// Тогда спрайты домов и деревьев становятся пустыми или чёрными — рисуем их заново.
function rebuildGfx(full) {
  D.dropCache(); R25.dropSprites();
  if (full) D.makePatterns(ctx, world);
  if (ready) safeRender();
}
canvas.addEventListener('contextrestored', () => rebuildGfx(true));
let hiddenAt = 0;

// ---------- размер холста и камера ----------
let cw = 0, ch = 0, baseZoom = 1, zoom = 1, zoomMul = 1;
// авто-разрешение: если кадров мало, холст становится чуть мельче, потом возвращается
let dynScale = 1, slowT = 0, fastT = 0;
const cam = { x: player.x, y: player.y, shake: 0 };
function resize() {
  [cw, ch] = viewSize();
  const qs = q.scale * dynScale;
  canvas.width = Math.round(cw * qs); canvas.height = Math.round(ch * qs);
  canvas.style.width = cw + 'px'; canvas.style.height = ch + 'px';
  baseZoom = Math.min(cw, ch) / CFG.viewMin;
  if (Math.max(cw, ch) / baseZoom > 900) baseZoom = Math.max(cw, ch) / 900;
  D.setCacheScale(qs * baseZoom, 1.7 / baseZoom);
  R25.setSpriteScale(qs * baseZoom, 1.7 / baseZoom);
  // смена размера стирает холст: рисуем кадр сразу, иначе на паузе (меню открыто) остаётся чёрный экран
  if (ready) safeRender();
}
addEventListener('resize', resize);
resize();

// ---------- частицы и эффекты ----------
const parts = [], pickups = [];
let hitStop = 0, hurtFlash = 0;
const rnd = (a, b) => a + Math.random() * (b - a);
function addPart(o) { if (parts.length < q.maxParticles) parts.push({ g: 0, grow: 0, ...o, max: o.life }); }
const fx = {
  sound(name, arg) { if (audio[name]) audio[name](arg); },
  puff(x, y, n, z) { if (!q.fx) return; for (let i = 0; i < n; i++) addPart({ x: x + rnd(-4, 4), y: y + rnd(-3, 3), z: z + rnd(0, 6), vx: rnd(-40, 40), vy: rnd(-25, 25), vz: rnd(10, 50), life: rnd(0.35, 0.7), r: rnd(3, 6), grow: 14, c: '#f4f1fa', g: -20 }); },
  splash(x, y) { audio.splash(); if (q.fx) for (let i = 0; i < 12; i++) addPart({ x, y, z: 2, vx: rnd(-70, 70), vy: rnd(-40, 40), vz: rnd(80, 200), life: rnd(0.4, 0.7), r: rnd(1.5, 3), c: C.waterLight, g: 600 }); },
  attack(p, a) { doAttack(p, a, true); },
  shoot(p, w) { shoot(p, w, true); },
  event(name, a) {
    if (name === 'noSteam') {
      ui.flashSteam();
      if (time - tipT > 4) { tipT = time; ui.toast(player.spares > 0 ? 'Баллон пуст — смени его кнопкой «Рука»' : 'Баллонов нет — накачай на базе: двор ордена, застава, лесной пост', 2.8); }
    }
    if (name === 'noSpares' && time - tipT > 2) { tipT = time; ui.toast('Запасных нет — накачай баллоны на базе', 2.4); }
    if (name === 'reload') ui.toast('Меняю баллон…', 1.1);
    if (name === 'pumped') ui.toast(`Баллоны накачаны: пар полон, запасных ${player.spares}`, 2.2);
    if (name === 'noClimb' && time - tipT > 3) { tipT = time; ui.toast('Не за что зацепиться — подойди вплотную к стене, дому или дереву', 2.2); }
    if (name === 'weapon') ui.toast(a.name + (a.type === 'ranged' ? ` · заряды ${player.ammo[a.id] ?? a.mag}/${a.mag}` : ''), 1.4);
    if (name === 'hurt') { addNum(player.x, player.y, player.z + 44, a, '#ff6a5a', 'me'); audio.hurt(); hurtFlash = 0.5; cam.shake = Math.max(cam.shake, 6); if (navigator.vibrate) try { navigator.vibrate(60); } catch (_) {} }
    if (name === 'dead') { ui.showDeath(true, nearestSafe().name); missions.event('dead'); }
    if (name === 'climbed' && a && a.h >= 40) checkRoof();
  },
};
let tipT = -99;
// ---------- цифры урона ----------
const nums = [];
function addNum(x, y, z, v, c, key) {
  const old = key && nums.find((n) => n.key === key && n.t < 0.15);
  if (old) { old.v += v; old.t = 0; return; }
  nums.push({ x: x + rnd(-8, 8), y, z, v, c, key, t: 0 });
}
function sparks(x, y, z, color, n = 8) { if (!q.fx) return; for (let i = 0; i < n; i++) { const a = rnd(0, 6.28), s = rnd(120, 260); addPart({ x, y, z, vx: Math.cos(a) * s, vy: Math.sin(a) * s * 0.6, vz: 0, life: rnd(0.15, 0.3), r: 1.6, c: color, spark: true }); } }

// ---------- удар: попадания ----------
function inArc(p, a, tx, ty, r) {
  const dx = tx - p.x, dy = ty - p.y, d = Math.hypot(dx, dy);
  if (d > r) return false;
  if (a.arc >= 6 || d < 14) return true;
  let da = Math.atan2(dy, dx) - Math.atan2(p.face.y, p.face.x);
  da = Math.atan2(Math.sin(da), Math.cos(da));
  return Math.abs(da) < a.arc / 2 + 0.3;
}
function doAttack(p, a) {
  let hit = false;
  const w = a.w || WEAPON.blades, base = weaponDamage(p, a.dmg, w);
  for (const d of world.dummies) if (p.z < 40 && inArc(p, a, d.x, d.y, a.r + 10)) {
    d.wob = 1; d.hits++; quests.add('dummyHits'); hit = true;
    if (q.fx) for (let i = 0; i < 8; i++) addPart({ x: d.x, y: d.y, z: 30, vx: rnd(-90, 90), vy: rnd(-60, 60), vz: rnd(40, 160), life: rnd(0.5, 0.9), r: rnd(1.5, 2.5), c: C.hay, g: 500, straw: true });
    sparks(d.x, d.y, 30, '#fff8d0', 5);
  }
  const speed = Math.hypot(p.vx, p.vy);
  for (const c of colossi) {
    if (!c.alive || c.state === 'dying') continue;
    const cp = corePos(c), cz = cp.z, cdist = Math.hypot(cp.x - p.x, cp.y - p.y);
    let part = null;
    if (Math.abs(p.z - cz) < 70 && cdist < 56 + c.H * 0.1) part = 'core';
    else if (p.z < 70 && inArc(p, a, c.x, c.y, a.r + bodyR(c))) part = 'leg';
    if (!part) continue;
    const fast = part === 'core' && speed > 380;
    const dmg = Math.round(part === 'core' ? base * w.core * (fast ? 1.5 : 1) : base * w.leg);
    hit = true; c.hitT = 0.15;
    if (part === 'core') { audio.core(); sparks(cp.x, cp.y, cz, C.core, 14); addNum(cp.x, cp.y, cz + 20, dmg, C.core, 'c' + c.id); if (fast) ui.toast('Удар на скорости по ядру!', 1.2); }
    else { audio.hit(); sparks(c.x, c.y, 30, '#e6e2f0', 8); addNum(c.x, c.y, 60, dmg, '#fff3c4', 'l' + c.id); }
    if (net.role === 'guest') net.send({ t: 'hitc', id: c.id, part, dmg });
    else if (hurtColossus(c, part, dmg)) killColossus(c, true);
    else if (c.state === 'stagger' && c.st < 0.05) ui.toast('Колосс рухнул на колено — бей в ядро!', 2);
  }
  for (const n of world.npcs) if (p.z < 30 && Math.hypot(n.x - p.x, n.y - p.y) < a.r + 14) {
    say(n, n.scarecrow ? '…' : pickOne(['Эй! Убери железку!', 'Я гражданский! Гражданский я!', 'Мама!', 'Тренируйся на соломе, Стриж!']), 2.5);
    n.flinch = 0.4;
  }
  if (hit) { hitStop = 0.06; cam.shake = Math.max(cam.shake, 4); }
}
const pickOne = (a) => a[Math.floor(Math.random() * a.length)];

function killColossus(c, mine) {
  audio.crumble(); cam.shake = 10;
  const K = KINDS[c.kind] || KINDS.walker, n = K.shards;
  for (let i = 0; i < n; i++) pickups.push({ x: c.x + rnd(-30, 30), y: c.y + rnd(-20, 20), z: c.H * 0.6, vx: rnd(-90, 90), vy: rnd(-60, 60), vz: rnd(100, 220), t: 0 });
  if (q.fx) for (let i = 0; i < 26; i++) addPart({ x: c.x + rnd(-30, 30), y: c.y + rnd(-10, 10), z: rnd(10, c.H), vx: rnd(-120, 120), vy: rnd(-60, 60), vz: rnd(0, 200), life: rnd(0.8, 1.5), r: rnd(3, 7), c: pickOne([C.colossus, C.colossusDark, C.colossusLight]), g: 700, rock: true });
  if (Math.hypot(c.x - player.x, c.y - player.y) < 1000) { quests.add('kills'); ui.toast(mine ? `${K.name} повержен!` : `Вы вместе свалили: ${K.name}!`, 2.6); gainXp(K.xp); }
  if (net.role === 'host') net.send({ t: 'ev', e: [{ type: 'kill', id: c.id }] });
}

// реакции на действия Колоссов (свои и пришедшие от хозяина)
let roarSeen = false;
const seenKinds = new Set((save && save.seenKinds) || []);
function colossusEvent(e) {
  const d = Math.hypot(e.x - player.x, e.y - player.y);
  if (e.type === 'stomp') {
    if (d < 900) { audio.stomp(); cam.shake = Math.max(cam.shake, Math.max(2, 14 - d / 60)); }
    if (q.fx && d < 900) for (let i = 0; i < 18; i++) { const a = (i / 18) * 6.28; addPart({ x: e.x + Math.cos(a) * e.r * 0.6, y: e.y + Math.sin(a) * e.r * 0.33, z: 2, vx: Math.cos(a) * 160, vy: Math.sin(a) * 90, vz: rnd(20, 60), life: 0.6, r: rnd(4, 8), grow: 14, c: '#d8cbb0', g: 0 }); }
    const k = (player.x - e.x) / e.r, m = (player.y - e.y) / (e.r * 0.75);
    if (!inside && !cine.active && k * k + m * m < 1 && player.z < 40) hurtPlayer(player, e.dmg || 25, e.x, e.y, fx);
  } else if (e.type === 'swipe') {
    let da = Math.atan2(player.y - e.y, player.x - e.x) - e.a; da = Math.atan2(Math.sin(da), Math.cos(da));
    if (!inside && !cine.active && d < e.r && Math.abs(da) < 1.3 && player.z < e.h) hurtPlayer(player, e.dmg || 20, e.x, e.y, fx);
    if (d < 700) audio.slash();
  } else if (e.type === 'roar' || e.type === 'scream') {
    const K = KINDS[e.kind] || KINDS.walker;
    if (e.type === 'scream' && d < 1900) {
      audio.roar(); setTimeout(() => audio.roar(), 260); cam.shake = Math.max(cam.shake, Math.max(3, 12 - d / 150));
      if (q.fx && d < 900) for (let i = 0; i < 14; i++) { const a = (i / 14) * 6.28; addPart({ x: e.x + Math.cos(a) * 40, y: e.y + Math.sin(a) * 22, z: 150, vx: Math.cos(a) * 260, vy: Math.sin(a) * 140, vz: 0, life: 0.7, r: 5, grow: 20, c: 'rgba(230,226,240,0.5)', g: 0 }); }
      ui.toast('Плакальщик воет — на зов идут все Колоссы вокруг!', 3);
    }
    if (d < 800) {
      if (e.type === 'roar') audio.roar();
      if (K.tip && !seenKinds.has(e.kind)) { seenKinds.add(e.kind); roarSeen = true; if (e.type === 'roar') ui.toast(K.tip, 4); else setTimeout(() => ui.toast(K.tip, 4), 3100); }
      else if (!roarSeen) { roarSeen = true; ui.toast('Колосс тебя заметил! Беги, лезь повыше — или руби ноги.', 3.2); }
    }
  } else if (e.type === 'kill') {
    const c = colossi.find((q2) => q2.id === e.id);
    if (c) { c.state = 'dying'; c.st = 0; killColossus(c, false); }
  }
}

// ---------- жители ----------
function say(n, text, sec = 4, name = false) { n.bubble = { text, t: sec, max: sec, name: name ? n.name : '' }; }
function updateNPC(n, dt) {
  if (n.bubble && (n.bubble.t -= dt) <= 0) { n.bubble = null; if (n.queue && n.queue.length) say(n, n.queue.shift(), 4.2, true); }
  if (n.flinch > 0) n.flinch -= dt;
  if (n.held) return; // им управляет сцена или задание
  const pd = Math.hypot(player.x - n.x, player.y - n.y);
  if (n.scarecrow) { n.flip = player.x < n.x; if (!n.bubble && pd < 110 && Math.random() < dt * (night() ? 0.3 : 0.05)) { say(n, n.lines[n.li++ % n.lines.length], 3); if (night()) audio.whisper(); } return; }
  const talking = n.bubble && pd < 120 && !n.ambient;
  let moving = false;
  if (talking || n.flinch > 0) face(n, player.x - n.x, player.y - n.y);
  else if (n.patrol) {
    if (n.wait > 0) n.wait -= dt;
    else {
      const [tx, ty] = n.patrol[n.ti], dx = tx - n.x, dy = ty - n.y, d = Math.hypot(dx, dy);
      if (d < 3) { n.ti = 1 - n.ti; n.wait = rnd(1.5, 3.5); }
      else { const sp = n.kid ? 55 : 36; n.x += (dx / d) * sp * dt; n.y += (dy / d) * sp * dt; face(n, dx, dy); moving = true; }
    }
  } else if (pd < 90) face(n, player.x - n.x, player.y - n.y);
  n.walkT = moving ? n.walkT + dt * 6 : 0;
  if (!n.bubble && pd < 130 && player.z < 40 && Math.random() < dt * 0.05) { say(n, n.lines[n.li % n.lines.length], 4); n.li++; n.ambient = true; }
  if (!n.bubble) n.ambient = false;
}
function face(n, dx, dy) { if (Math.abs(dx) > Math.abs(dy)) { n.dir = 'side'; n.flip = dx < 0; } else { n.dir = dy < 0 ? 'up' : 'down'; n.flip = false; } }

// ---------- кнопка «Использовать»: что можно сделать рядом ----------
const tavern = createTavern();
let inside = false, soupDay = (save && save.soupDay) ?? -1;
function findAction() {
  const p = player;
  if (inside) return tavern.action();
  if (cine.active) return null;
  if (p.mode === 'dead' || p.mode === 'zip' || p.pumpT > 0) return null;
  const ma = missions.action();
  if (ma) return ma;
  if (p.mode === 'ground') {
    for (const n of world.npcs) if (Math.abs(p.z - n.z) < 20 && Math.hypot(n.x - p.x, n.y - p.y) < 60) return { kind: 'talk', n, label: 'Говорить' };
    for (const c of world.chests) if (!c.opened && Math.abs(p.z - c.z) < 26 && Math.hypot(c.x - p.x, c.y - p.y) < 36) return { kind: 'chest', c, label: 'Открыть' };
    for (const b of world.berries) if (b.ready && p.z < 10 && Math.hypot(b.x - p.x, b.y - p.y) < 32) return { kind: 'berry', b, label: 'Съесть' };
    const d = world.tavern.door;
    if (p.z < 4 && Math.hypot(d.x - p.x, d.y - p.y) < 34) return { kind: 'enter', label: 'Войти' };
    for (const pm of world.pumps) if (p.z < 4 && Math.hypot(pm.x - p.x, pm.y + 8 - p.y) < 44) return { kind: 'pump', pm, label: 'Накачать' };
    for (const h of world.havens) if (p.z < 6 && Math.hypot(h.ax - p.x, h.ay - p.y) < 50) return { kind: 'haven', h, label: h.act };
  }
  if (p.reloadT <= 0 && p.spares > 0 && p.steam < p.steamMax * 0.6 && p.mode !== 'climb') return { kind: 'reload', label: 'Сменить' };
  return null;
}
function doAction(a) {
  if (a.kind.startsWith('m-')) { missions.doAction(a); return; }
  if (a.kind === 'talk') {
    const n = a.n;
    if (inside) { audio.talk(); tavern.say(n, n.lines[(n.li = (n.li || 0) + 1) % n.lines.length]); return; }
    n.ambient = false; audio.talk();
    if (missions.talk(n)) return;
    if (n.name === 'Кузнец Гром') { say(n, 'Покажи, что принёс.', 2, true); ui.openSmith(quests, player); }
    else { say(n, n.lines[n.li % n.lines.length], 4.5, true); n.li++; }
  } else if (a.kind === 'chest') {
    a.c.opened = true; const n = 3 + Math.floor(Math.random() * 3);
    quests.add('chests'); quests.add('shards', n); audio.chest();
    sparks(a.c.x, a.c.y, a.c.z + 10, C.lantern, 14);
    ui.toast(`Тайник! +${n} осколков`, 2.2); gainXp(XP.chest); doSave();
  } else if (a.kind === 'berry') {
    a.b.ready = false; a.b.t = 90; audio.eat();
    if (player.hp < player.maxHp) { const h = Math.min(15, player.maxHp - player.hp); player.hp += h; addNum(player.x, player.y, player.z + 44, '+' + Math.round(h), '#8fe07a'); ui.toast('Ягоды. Кисло, но полезно', 1.8); } else ui.toast('Ягоды. Вкусно и бесполезно.', 1.6);
  } else if (a.kind === 'haven') useHaven(a.h);
  else if (a.kind === 'reload') startReload(player, fx);
  else if (a.kind === 'pump') {
    if (player.steam >= player.steamMax && player.spares >= player.maxSpares) { ui.toast('Баллоны и так полные', 1.4); return; }
    if (startPump(player)) { a.pm.active = true; audio.steam(); ui.toast('Качаю баллоны…', 1.6); }
  } else if (a.kind === 'enter') {
    inside = true; tavern.enter(); player.vx = player.vy = 0; player.atk = null; audio.chest();
    ui.toast('Трактир «Тёплый котёл»', 1.8);
  } else if (a.kind === 'exit') {
    inside = false; const d = world.tavern.door; player.x = d.x; player.y = d.y + 6; player.face.x = 0; player.face.y = 1; audio.step();
  } else if (a.kind === 'order') {
    audio.talk(); tavern.say(a.n, a.n.lines[Math.floor(Math.random() * a.n.lines.length)], 3);
    ui.openTavern(MENU, player, quests, eat);
  }
}
// ---------- убежища: у каждого своя польза ----------
const mmss = (t) => `${Math.floor(t / 60)}:${String(Math.floor(t % 60)).padStart(2, '0')}`;
function buffText() {
  const b = player.buff, l = [];
  if (b.dmg > 0) l.push('⚔ ' + mmss(b.dmg));
  if (b.wind > 0) l.push('💨 ' + mmss(b.wind));
  if (b.herb > 0) l.push('🌿 ' + mmss(b.herb));
  if (seeAllT > 0) l.push('👁 ' + mmss(seeAllT));
  if (world.lure) l.push('🔥 ' + mmss(world.lure.t));
  return l.join('  ');
}
let seeAllT = 0, chestMap = !!(save && save.chestMap);
player.buff = { dmg: 0, wind: 0, herb: 0 };
function useHaven(h) {
  const p = player;
  switch (h.id) {
    case 'forge': audio.chest(); p.buff.dmg = 180; sparks(h.ax, h.ay, 24, C.lantern, 18); ui.toast('Клинки заточены: +25% урона на 3 минуты', 2.4); break;
    case 'mill': audio.steam(); p.buff.wind = 180; ui.toast('Попутный ветер: +20% к скорости на 3 минуты', 2.4); break;
    case 'doves': audio.chest(); ui.reveal(h.x, h.y, 1800); ui.toast('Голуби облетели округу — карта вокруг открыта', 2.6); doSave(); break;
    case 'tower': audio.quest(); seeAllT = 90; ui.toast('Отсюда видно всё: Колоссы на карте 90 секунд', 2.6); break;
    case 'herbs': {
      audio.eat(); const hl = p.maxHp - p.hp; p.hp = p.maxHp; p.buff.herb = 120;
      if (hl > 0) addNum(p.x, p.y, p.z + 44, '+' + Math.round(hl), '#8fe07a');
      ui.toast('Горький отвар. Раны затягиваются на глазах (2 минуты)', 2.6); break;
    }
    case 'well': {
      if (!quests.spend(1)) { ui.toast('Нужен 1 осколок ◆, чтобы бросить в колодец', 1.8); return; }
      audio.pickup(); const r = Math.random();
      if (r < 0.4) { gainXp(120); ui.toast('Из колодца пахнуло теплом. +120 опыта', 2.4); }
      else if (r < 0.65) { quests.add('shards', 3); ui.toast('На дне блеснуло: +3 осколка', 2.4); }
      else if (r < 0.85) { p.hp = p.maxHp; p.buff.herb = 60; ui.toast('Вода исцеляет: здоровье полное', 2.4); }
      else if (r < 0.95) { p.pts++; ui.toast('Колодец исполнил желание: +1 очко навыка!', 2.8); }
      else ui.toast('Тишина. Только эхо смеётся в ответ…', 2.4);
      doSave(); break;
    }
    case 'post': audio.talk(); ui.openTravel(world.safePoints.filter((sp) => sp.haven !== h).map((sp) => ({ sp, name: cap(sp.name), known: ui.isExplored(sp.x, sp.y) })), quests, travel); break;
    case 'chapel': rest(); break;
    case 'beacon': lightBeacon(h.x, h.y, true); break;
    case 'junk':
      if (chestMap) { ui.toast('Карта тайников уже у тебя — открой карту', 1.8); return; }
      if (!quests.spend(2)) { ui.toast('Карта стоит 2 осколка ◆', 1.8); return; }
      audio.chest(); chestMap = true; ui.toast('Старьёвщик продал карту: все тайники отмечены на карте', 2.8); doSave(); break;
  }
}
const cap = (t) => t[0].toUpperCase() + t.slice(1);
function travel(o) {
  if (!quests.spend(1)) { ui.toast('Повозка стоит 1 осколок ◆', 1.8); return false; }
  const p = player;
  Object.assign(p, { x: o.sp.x, y: o.sp.y, z: 0, vx: 0, vy: 0, mode: 'ground' }); p.atk = null;
  cam.x = p.x; cam.y = p.y; ui.reveal(p.x, p.y, 500);
  audio.step(); ui.toast(`Повозка довезла: ${cap(o.sp.name)}`, 2.2); doSave();
  return true;
}
function rest() {
  const p = player;
  if (!night()) { const hl = Math.min(30, p.maxHp - p.hp); p.hp += hl; audio.talk(); ui.toast(hl > 0 ? `Тишина и свечи. +${Math.round(hl)} здоровья` : 'Тишина и свечи. Спать днём не выйдет.', 2.2); return; }
  if (net.role === 'guest') { ui.toast('Ночь пропускает только тот, кто создал комнату', 2); return; }
  const D = CFG.day, day = Math.floor(clockT / D), hour = ((clockT % D) / D) * 24;
  clockT = (hour < 6 ? day : day + 1) * D + (D * 6) / 24;
  p.hp = p.maxHp; audio.quest(); ui.toast('Ты проспал до рассвета. Силы вернулись.', 2.6); doSave();
}
function lightBeacon(x, y, mine) {
  world.lure = { x, y, t: 60 };
  if (Math.hypot(x - player.x, y - player.y) < 2600) { audio.roar(); ui.toast(mine ? 'Костёр пылает: Колоссы вокруг идут на огонь (60 с)' : 'Друг зажёг сигнальный костёр', 2.6); }
  if (mine && net.connected) net.send({ t: 'lure', x, y });
}

function eat(f) {
  const day = Math.floor(clockT / CFG.day);
  if (f.daily && soupDay === day) { ui.toast('Похлёбку в долг — только раз в сутки', 1.8); return false; }
  if (player.hp >= player.maxHp || !quests.spend(f.cost)) return false;
  if (f.daily) soupDay = day;
  const h = Math.min(f.heal, player.maxHp - player.hp);
  player.hp += h; audio.eat(); ui.toast(`${f.name}: +${Math.round(h)} здоровья`, 1.8); doSave();
  return true;
}

// ---------- снаряды: каждая дробина, болт, пуля, нож и склянка — отдельная сущность ----------
const shots = [];
function aimAt(p, range) {
  // мягкое автонаведение: ближайший Колосс впереди; целимся в ядро
  let best = null, bs = Infinity;
  for (const c of colossi) {
    if (!c.alive || c.state === 'dying') continue;
    const cp = corePos(c), dx = cp.x - p.x, dy = cp.y - p.y, d = Math.hypot(dx, dy);
    if (d > range || d < 1) continue;
    const dot = (dx * p.face.x + dy * p.face.y) / d;
    if (dot < 0.82) continue;
    const sc = d * (2 - dot);
    if (sc < bs) { bs = sc; best = { c, cp, d }; }
  }
  return best;
}
function shoot(p, w, mine, seed) {
  const sh = w.shot, z0 = p.z + 18;
  const range = sh.speed * sh.life;
  const tg = mine ? aimAt(p, range) : null;
  let ax = p.face.x, ay = p.face.y, slope = 0;
  if (tg) { const dx = tg.cp.x - p.x, dy = tg.cp.y - p.y; ax = dx / tg.d; ay = dy / tg.d; slope = (tg.cp.z - z0) / tg.d; }
  const base = Math.atan2(ay, ax), list = seed || [];
  if (!seed) for (let i = 0; i < sh.n; i++) {
    const a = base + (sh.n > 1 && !sh.speedVar ? (i / (sh.n - 1) - 0.5) * sh.spread : (Math.random() - 0.5) * sh.spread);
    const v = sh.speed * (1 + (sh.speedVar ? (Math.random() - 0.5) * sh.speedVar : 0));
    const vz = sh.vz ? sh.vz : (slope + (sh.speedVar ? (Math.random() - 0.5) * sh.spread * 0.5 : 0)) * v;
    list.push([Math.cos(a) * v, Math.sin(a) * v, vz]);
  }
  for (const [vx, vy, vz] of list) shots.push({ x: p.x + p.face.x * 10, y: p.y + p.face.y * 10, z: z0, vx, vy, vz, w, sh, t: 0, mine, hits: new Set(), pierce: sh.pierce || 0, px: p.x, py: p.y, pz: z0 });
  if (mine && net.connected) net.send({ t: 'sh', w: w.id, x: Math.round(p.x), y: Math.round(p.y), z: Math.round(p.z), fx: p.face.x, fy: p.face.y, v: list.map((q2) => q2.map(Math.round)) });
  // вспышка и звук
  const mx = p.x + p.face.x * 16, my = p.y + p.face.y * 16;
  if (w.id === 'shotgun' || w.id === 'musket') { audio.gun(w.id === 'shotgun'); cam.shake = Math.max(cam.shake, w.id === 'shotgun' ? 5 : 3); if (q.fx) for (let i = 0; i < 8; i++) addPart({ x: mx, y: my, z: z0, vx: p.face.x * rnd(20, 90) + rnd(-20, 20), vy: p.face.y * rnd(20, 90) + rnd(-20, 20), vz: rnd(10, 40), life: rnd(0.4, 0.9), r: rnd(3, 6), grow: 16, c: '#d9d4e2', g: -10, smoke: true }); sparks(mx, my, z0, '#ffe08a', 6); }
  else if (w.id === 'bombs') audio.miss(); else audio.fire();
}
function shotHit(s, c, part, dmg) {
  const cp = corePos(c);
  if (part === 'core') { sparks(cp.x, cp.y, cp.z, C.core, 4); addNum(cp.x, cp.y, cp.z + 20, dmg, C.core, 'c' + c.id); audio.core(); }
  else { sparks(s.x, s.y, s.z, '#e6e2f0', 3); addNum(c.x, c.y, 60, dmg, '#fff3c4', 'l' + c.id); audio.hit(); }
  c.hitT = 0.15;
  if (net.role === 'guest') net.send({ t: 'hitc', id: c.id, part, dmg });
  else if (hurtColossus(c, part, dmg)) killColossus(c, true);
  else if (c.state === 'stagger' && c.st < 0.05) ui.toast('Колосс рухнул на колено — бей в ядро!', 2);
}
function explode(s) {
  const r = s.sh.aoe;
  audio.stomp(); cam.shake = Math.max(cam.shake, 7);
  if (q.fx) { for (let i = 0; i < 20; i++) { const a = rnd(0, 6.28), v = rnd(60, 220); addPart({ x: s.x, y: s.y, z: s.z + 4, vx: Math.cos(a) * v, vy: Math.sin(a) * v * 0.6, vz: rnd(40, 200), life: rnd(0.3, 0.7), r: rnd(2, 4), c: pickOne([C.fire, C.fireHot, '#ff7a3a']), g: 300 }); }
    for (let i = 0; i < 10; i++) addPart({ x: s.x + rnd(-20, 20), y: s.y + rnd(-14, 14), z: s.z + rnd(0, 20), vx: rnd(-30, 30), vy: rnd(-20, 20), vz: rnd(20, 60), life: rnd(0.8, 1.4), r: rnd(6, 10), grow: 20, c: '#a9a2b9', g: -10, smoke: true }); }
  if (!s.mine) return;
  const dmg = Math.round(weaponDamage(player, s.sh.dmg, s.w));
  for (const c of colossi) {
    if (!c.alive || c.state === 'dying') continue;
    const cp = corePos(c);
    if (Math.hypot(cp.x - s.x, cp.y - s.y, cp.z - s.z) < r + 20) shotHit(s, c, 'core', Math.round(dmg * RANGED_CORE));
    else if (Math.hypot(c.x - s.x, c.y - s.y) < r + bodyR(c) && s.z < c.H * 0.6) shotHit(s, c, 'leg', dmg);
  }
  for (const d of world.dummies) if (Math.hypot(d.x - s.x, d.y - s.y) < r) { d.wob = 1; d.hits++; quests.add('dummyHits'); }
}
function updateShots(dt) {
  for (let i = shots.length - 1; i >= 0; i--) {
    const s = shots[i], sh = s.sh;
    s.t += dt; s.px = s.x; s.py = s.y; s.pz = s.z;
    // быстрые снаряды двигаем мелкими шагами, чтобы не пролетали сквозь цель
    const n = Math.max(1, Math.ceil(Math.hypot(s.vx, s.vy, s.vz) * dt / 8)), h = dt / n;
    let dead = false;
    for (let k = 0; k < n && !dead; k++) {
    s.x += s.vx * h; s.y += s.vy * h; s.z += s.vz * h;
    if (sh.grav) s.vz -= sh.grav * h;
    dead = s.t > sh.life;
    // стены, дома, стволы
    if (!dead) for (const o of world.solidsG.query(s.x, s.y, s.x, s.y)) {
      if (o.noCollide || o.h < s.z || (o.z0 && s.z < o.z0)) continue;
      const inside2 = o.t === 'circle' ? (s.x - o.x) ** 2 + (s.y - o.y) ** 2 < o.r * o.r : s.x >= o.x && s.x <= o.x + o.w && s.y >= o.y && s.y <= o.y + o.d;
      if (inside2) { dead = true; break; }
    }
    if (s.z <= 0) { s.z = 0; dead = true; }
    if (!dead && s.mine) {
      for (const c of colossi) {
        if (!c.alive || c.state === 'dying' || s.hits.has(c)) continue;
        const cp = corePos(c);
        const coreR = 22 + c.H * 0.05;
        if (Math.hypot(cp.x - s.x, cp.y - s.y, cp.z - s.z) < coreR) {
          if (sh.aoe) { dead = true; break; }
          s.hits.add(c); shotHit(s, c, 'core', Math.max(1, Math.round(weaponDamage(player, sh.dmg, s.w) * RANGED_CORE)));
          if (s.pierce-- <= 0) { dead = true; break; }
        } else if (Math.hypot(c.x - s.x, c.y - s.y) < bodyR(c) && s.z < c.H * 0.8) {
          if (sh.aoe) { dead = true; break; }
          s.hits.add(c); shotHit(s, c, 'leg', Math.max(1, Math.round(weaponDamage(player, sh.dmg, s.w))));
          if (s.pierce-- <= 0) { dead = true; break; }
        }
      }
      if (!dead) for (const d of world.dummies) if (!s.hits.has(d) && Math.hypot(d.x - s.x, d.y - s.y) < 12 && s.z < 52) { if (sh.aoe) { dead = true; break; } s.hits.add(d); d.wob = 1; d.hits++; quests.add('dummyHits'); sparks(d.x, d.y, 30, '#fff8d0', 2); if (s.pierce-- <= 0) { dead = true; break; } }
    }
    }
    if (dead) {
      if (sh.aoe) explode(s);
      else if (q.fx && s.z <= 1) addPart({ x: s.x, y: s.y, z: 1, vx: 0, vy: 0, vz: 20, life: 0.3, r: 2, grow: 8, c: '#d8cbb0', g: 0 });
      shots.splice(i, 1);
    }
  }
  for (let i = nums.length - 1; i >= 0; i--) if ((nums[i].t += dt) > 1.1) nums.splice(i, 1);
}

function nextOwned() {
  const own = Object.keys(WEAPON).filter((id) => player.weapons[id] !== undefined);
  return own[(own.indexOf(player.weapon) + 1) % own.length];
}
function gainXp(n) {
  addNum(player.x, player.y, player.z + 60, n, '#ffe08a', 'xp');
  const ups = addXp(player, n);
  if (ups) { audio.quest(); setTimeout(() => ui.toast(`Новый уровень: ${player.lvl}! Очко навыка — кнопка «Герой» вверху`, 3.2), 900); doSave(); }
}
function celebrate(reward) {
  gainXp(XP.quest);
  audio.quest(); ui.toast(`Задание выполнено! ${reward}`, 3.4);
  if (q.fx) for (let i = 0; i < 24; i++) { const a = rnd(0, 6.28); addPart({ x: player.x, y: player.y, z: player.z + 20, vx: Math.cos(a) * 160, vy: Math.sin(a) * 90, vz: rnd(80, 260), life: 1, r: 2.5, c: pickOne(['#ffe08a', C.core, '#f4f1fa']), g: 500 }); }
}

// ---------- флаги заданий и разведка ----------
const BUILDING = new Set(['house', 'cottage', 'church', 'barracks', 'crypt', 'belfry']);
function checkRoof() {
  for (const s of world.solidsG.query(player.x, player.y, player.x, player.y)) if (BUILDING.has(s.kind) && player.z >= s.h - 2) { quests.flag('roof'); missions.event('roof'); return; }
}
const circleSite = world.sites.find((s) => s.name === 'Круг молчания');
let scanT = 0;
function scan() {
  const p = player;
  if (p.mode === 'dead') return;
  if (p.mode === 'ground' && p.z > 30) checkRoof();
  if (!world.inRing(p.x, p.y) && quests.flag('outside')) ui.toast('За стеной. Здесь бродят Колоссы. Не шуми.', 3);
  if (Math.hypot(p.x - world.camp.x, p.y - world.camp.y) < 260) quests.flag('camp');
  if (night() && Math.hypot(p.x - circleSite.x, p.y - circleSite.y) < 180 && quests.flag('circleNight')) { audio.whisper(); ui.toast('Камни шепчут. Ты не разбираешь слов. Пока.', 3.4); }
  for (const s of world.sites) if (Math.hypot(p.x - s.x, p.y - s.y) < s.r + 40 && quests.flag('site:' + s.name)) { ui.toast(s.name, 2); gainXp(XP.site); }
  for (const f of world.forests) if (((p.x - f.x) / f.rx) ** 2 + ((p.y - f.y) / f.ry) ** 2 < 0.7 && quests.flag('site:' + f.name)) ui.toast(f.name + ' — деревья выше колоссов', 2.6);
  // разведка: чем выше стоишь, тем больше видно
  let r = 360 + Math.max(0, p.z) * 3.2;
  for (const sp of world.scoutPoints) if (Math.hypot(p.x - sp.x, p.y - sp.y) < 60 && p.z >= sp.z - 12) {
    r = sp.r;
    if (quests.flag('scout:' + sp.x)) ui.toast('Разведка: с высоты открылась большая часть карты', 3);
  }
  ui.reveal(p.x, p.y, r);
  if (friend) ui.reveal(friend.x, friend.y, 300);
}
// ---------- время суток ----------
const hour = () => ((clockT / CFG.day) % 1) * 24;
function darkness() {
  const h = hour();
  if (h >= 6 && h < 19) return 0;
  if (h >= 19 && h < 21) return (h - 19) / 2;
  if (h >= 4 && h < 6) return 1 - (h - 4) / 2;
  return 1;
}
const night = () => darkness() > 0.5;
function clockStr() { const h = hour(); return `${String(Math.floor(h)).padStart(2, '0')}:${String(Math.floor((h % 1) * 6) * 10).padStart(2, '0')}`; }

// ---------- игра вдвоём ----------
let friend = null, netT = 0, worldT = 0;
const net = createNet({
  onStatus(s, extra) {
    ui.netState(s, extra);
    if (s === 'connected') { ui.toast('Друг подключился!', 2.4); net.send({ t: 'hello', name: settings.name || 'Стриж' }); }
    if (s === 'closed' || s === 'error' || s === 'waiting') friend = null;
  },
  onMessage(m) {
    if (m.t === 'p') {
      if (!friend) friend = { x: m.x, y: m.y, z: m.z, face: { x: 0, y: 1 }, inv: 0 };
      if (!!m.in !== !!friend.in) { friend.x = m.x; friend.y = m.y; friend.z = m.z; }
      Object.assign(friend, { dir: m.dir, flip: m.flip, mode: m.mode, walkT: m.walkT, atkAnim: m.atk, swim: m.swim, hook: m.hook, hp: m.hp, tx: m.x, ty: m.y, tz: m.z, seen: 0, in: !!m.in, weapon: m.wp });
      friend.face.x = m.fx; friend.face.y = m.fy;
    } else if (m.t === 'w' && net.role === 'guest') { clockT = m.clock; applySnapshot(colossi, m.col, world); }
    else if (m.t === 'ev') for (const e of m.e) colossusEvent(e);
    else if (m.t === 'lure') lightBeacon(m.x, m.y, false);
    else if (m.t === 'hitc' && net.role === 'host') {
      const c = colossi.find((q2) => q2.id === m.id);
      if (c && hurtColossus(c, m.part, m.dmg)) killColossus(c, false);
    } else if (m.t === 'sh' && WEAPON[m.w]) {
      if (!friend || !friend.in) shoot({ x: m.x, y: m.y, z: m.z, face: { x: m.fx, y: m.fy } }, WEAPON[m.w], false, m.v);
    } else if (m.t === 'hello') ui.toast(`${m.name} с тобой в одном мире`, 2.4);
    else if (m.t === 'mspawn' && net.role === 'host') spawnTagged(colossi, world, m.o);
    else if (m.t === 'mdel' && net.role === 'host') despawnTag(m.prefix);
  },
});
function sendNet(dt) {
  if (!net.connected) return;
  netT += dt; worldT += dt;
  if (netT > 1 / 15) {
    netT = 0;
    const p = inside ? { ...player, ...tavern.me, z: 0, mode: 'ground', atkAnim: null, hook: null, swim: false } : player, h = p.hook;
    net.send({ t: 'p', x: Math.round(p.x), y: Math.round(p.y), z: Math.round(p.z), dir: p.dir, flip: p.flip, mode: p.mode, walkT: +p.walkT.toFixed(2), fx: +p.face.x.toFixed(2), fy: +p.face.y.toFixed(2), atk: p.atkAnim, swim: p.swim, hook: h ? { x: Math.round(h.a.x), y: Math.round(h.a.y), h: Math.round(h.a.h), k: Math.min(1, h.t / h.shoot) } : null, hp: Math.round(p.hp), in: inside ? 1 : 0, wp: p.weapon });
  }
  if (net.role === 'host' && worldT > 0.1) { worldT = 0; net.send({ t: 'w', clock: clockT, col: snapshot(colossi) }); }
}

// ---------- кат-сцены и сюжет ----------
function setHour(h) {
  const D = CFG.day; let t = Math.floor(clockT / D) * D + (D * h) / 24;
  if (t < clockT) t += D;
  clockT = t;
}
function despawnTag(prefix) { for (const c of colossi) if (c.tag && c.tag.startsWith(prefix) && c.alive) { c.alive = false; c.once = true; c.state = 'wander'; } }
const cine = createCine({ CAST, world, player, audio, setClock(h) { if (net.role !== 'guest') setHour(h); }, shake(n) { cam.shake = Math.max(cam.shake, n); } });
function applyReward(m) {
  const r = m.reward || {}, p = player;
  if (r.weapon) { if (p.weapons[r.weapon] === undefined) { p.weapons[r.weapon] = 0; if (WEAPON[r.weapon].type === 'ranged') p.ammo[r.weapon] = WEAPON[r.weapon].mag; } else quests.add('shards', 8); }
  if (r.shards) quests.add('shards', r.shards);
  if (r.hp) p.hpBonus += r.hp;
  if (r.rope) p.ropeBonus += r.rope;
  if (r.pts) p.pts += r.pts;
  for (const id of r.upm || []) { const u = UPM.find((q2) => q2.id === id), l = p.upm[id] || 0; if (u && l < u.max) p.upm[id] = l + 1; else quests.add('shards', 6); }
  recompute(p); if (r.hp) p.hp = p.maxHp;
  gainXp(60); celebrate(r.text || m.title);
}
const missions = createMissions({
  MISSIONS, CAST, ACTS, PROLOGUE, world, player, colossi, cine, parse: parseScript,
  isNight: () => night(), stats: quests.st.stats,
  toast: (t, sec) => ui.toast(t, sec), sound: (n) => audio[n] && audio[n](), save: () => doSave(),
  waitNight() { if (net.role === 'guest') { ui.toast('Время двигает тот, кто создал комнату', 2); return false; } setHour(21.5); return true; },
  spawnCol(o) { if (net.role === 'guest') net.send({ t: 'mspawn', o }); else spawnTagged(colossi, world, o); },
  despawn(prefix) { if (net.role === 'guest') net.send({ t: 'mdel', prefix }); else despawnTag(prefix); },
  reward: applyReward,
}, save && save.story);

// ---------- обновление ----------
let time = 0, saveT = 0, saveOff = false;
function nearestSafe() {
  let b = world.safePoints[0], bd = Infinity;
  for (const s of world.safePoints) { const d = Math.hypot(s.x - player.x, s.y - player.y); if (d < bd) { bd = d; b = s; } }
  return b;
}
function update(dt) {
  // открыта история реплик: в одиночной игре мир стоит на паузе
  if (cine.logOpen && !net.connected) { input.clear(); return; }
  time += dt;
  if (net.role !== 'guest') clockT += dt;
  for (const k in player.buff) if (player.buff[k] > 0) player.buff[k] -= dt;
  if (seeAllT > 0) seeAllT -= dt;
  if (world.lure && (world.lure.t -= dt) <= 0) world.lure = null;
  input.update();
  cine.update(dt);
  missions.update(dt);
  const cineOn = cine.active || missions.busy;

  // действие
  if (cineOn) input.clear();
  const act = findAction();
  if (input.take('action') && act) doAction(act);
  if (input.take('reload')) startReload(player, fx);

  // зацепки на Колоссах двигаются вместе с ними
  const dyn = [];
  for (const c of colossi) if (c.alive && c.state !== 'dying') { const cp = corePos(c); if (!c.anchor) c.anchor = { x: 0, y: 0, h: 100, kind: 'colossus', c }; c.anchor.x = cp.x; c.anchor.y = cp.y; c.anchor.h = cp.z + 8; dyn.push(c.anchor); }
  if (inside) {
    for (const k of ['hook', 'steam', 'attack', 'climb']) input.take(k);
    if (input.take('swap')) fx.event('weapon', WEAPON[(player.weapon = nextOwned())]);
    tavern.update(dt, input, player.speedMul, (n) => fx.sound(n));
  } else if (!cineOn) updatePlayer(player, input, world, dt, fx, dyn);
  for (const pm of world.pumps) if (pm.active && player.pumpT <= 0) pm.active = false;
  updateShots(dt);
  // нельзя пройти сквозь Колосса
  if (player.mode !== 'zip') for (const c of colossi) if (c.alive && player.z < c.H * 0.7) {
    const dx = player.x - c.x, dy = player.y - c.y, d = Math.hypot(dx, dy), m = bodyR(c);
    if (d < m && d > 0.01) { player.x = c.x + (dx / d) * m; player.y = c.y + (dy / d) * m; }
  }
  if (player.mode === 'dead' && player.deadT > 3) { const s = nearestSafe(); respawn(player, s); ui.showDeath(false); ui.toast('Очнулся: ' + s.name, 2.2); }

  // Колоссы
  if (net.role === 'guest') smoothColossi(colossi, dt);
  else {
    const players = [{ x: player.x, y: player.y, z: player.z, id: 'me', dead: player.mode === 'dead' || inside || cineOn }];
    if (friend) players.push({ x: friend.x, y: friend.y, z: friend.z, id: 'f', dead: !!friend.in });
    const ev = updateColossi(colossi, players, world, dt, night());
    for (const e of ev) colossusEvent(e);
    if (ev.length && net.role === 'host') net.send({ t: 'ev', e: ev.filter((e) => e.type !== 'kill') });
  }

  for (const n of world.npcs) updateNPC(n, dt);
  for (const g of world.guards) { g.x += g.dir * 22 * dt; if (g.x < g.min || g.x > g.max) g.dir *= -1; g.walkT = (g.walkT || 0) + dt * 6; }
  for (const d of world.dummies) d.wob *= Math.exp(-3 * dt);
  for (const b of world.berries) if (!b.ready && (b.t -= dt) <= 0) b.ready = true;

  // друг: плавно к последним координатам
  if (friend) {
    const k = 1 - Math.exp(-12 * dt);
    friend.x += (friend.tx - friend.x) * k; friend.y += (friend.ty - friend.y) * k; friend.z += (friend.tz - friend.z) * k;
    friend.seen += dt; if (friend.seen > 5) friend = null;
  }

  // осколки ядра: падают и притягиваются
  for (let i = pickups.length - 1; i >= 0; i--) {
    const s = pickups[i];
    s.t += dt;
    if (s.z > 0 || s.vz > 0) { s.x += s.vx * dt; s.y += s.vy * dt; s.vz -= 700 * dt; s.z = Math.max(0, s.z + s.vz * dt); if (s.z === 0) { s.vx *= 0.5; s.vy *= 0.5; s.vz = 0; } }
    const dx = player.x - s.x, dy = player.y - s.y, d = Math.hypot(dx, dy);
    if (s.t > 0.6 && d < 160 && player.mode !== 'dead' && !inside) { s.x += (dx / d) * 380 * dt; s.y += (dy / d) * 380 * dt; s.z += (player.z - s.z) * Math.min(1, dt * 6); }
    if (s.t > 0.6 && d < 18) { pickups.splice(i, 1); quests.add('shards'); audio.pickup(); }
    else if (s.t > 90) pickups.splice(i, 1);
  }

  // огонь в кат-сцене
  if (q.fx) for (const f of cine.fires) if (Math.random() < dt * 14) addPart({ x: f.x + rnd(-40, 40), y: f.y + rnd(-25, 25), z: rnd(0, 20), vx: rnd(-10, 10), vy: 0, vz: rnd(40, 90), life: rnd(0.6, 1.2), r: rnd(4, 9), grow: -4, c: pickOne([C.fire, C.fireHot, '#ff7a3a']), g: -20 });
  // дым из труб и частицы
  if (q.fx) for (const b of visibleThings) if (b.chimney && Math.random() < dt * 1.2)
    addPart({ x: b.chimney.x, y: b.chimney.y, z: b.chimney.z, vx: rnd(6, 14), vy: 0, vz: rnd(14, 22), life: rnd(2, 3), r: 4, grow: 6, c: '#d9d4e2', g: 0, smoke: true });
  for (let i = parts.length - 1; i >= 0; i--) {
    const s = parts[i];
    s.life -= dt; if (s.life <= 0) { parts.splice(i, 1); continue; }
    s.x += s.vx * dt; s.y += s.vy * dt; s.vz -= s.g * dt; s.z += s.vz * dt; s.r += s.grow * dt;
    if ((s.straw || s.rock) && s.z < 0) { s.z = 0; s.vz *= -0.3; s.vx *= 0.6; s.vy *= 0.6; }
  }
  if (hurtFlash > 0) hurtFlash -= dt;

  if ((scanT += dt) > 0.25 && !inside && !cineOn) { scanT = 0; scan(); }
  sendNet(dt);
  if ((saveT += dt) > 8) { saveT = 0; doSave(); }

  // камера: ведёт вперёд, отдаляется, когда стоишь высоко
  if (cineOn) { const v = cine.view; zoomMul = v.z; zoom = baseZoom * zoomMul; cam.x = v.x; cam.y = v.y; }
  else {
    const high = player.mode === 'ground' && player.z > 70 && Math.hypot(player.vx, player.vy) < 30;
    zoomMul += ((high ? CFG.perchZoom : 1) - zoomMul) * Math.min(1, dt * 2.5);
    zoom = baseZoom * zoomMul;
    const lead = player.mode === 'air' || player.mode === 'zip' ? 0.22 : 0.12;
    const tx = player.x + player.vx * lead, ty = player.y - player.z * 0.75 + player.vy * lead - 20;
    const k = 1 - Math.exp(-5 * dt);
    cam.x += (tx - cam.x) * k; cam.y += (ty - cam.y) * k;
  }
  cam.shake *= Math.exp(-6 * dt);

  audio.wind(player.mode === 'air' || player.mode === 'zip' ? Math.hypot(player.vx, player.vy) : 0);
  const a = findAction();
  const canClimb = !inside && (player.mode === 'ground' || player.mode === 'air') && !player.swim && !!climbTarget(world, player, player.face.x, player.face.y, player.mode === 'air' ? 40 : 34);
  const bs = missions.boss();
  ui.hud({ p: player, shards: quests.st.stats.shards, quest: missions.current(), night: night(), clock: clockStr(), action: a && a.label, canClimb, friend, targets: missions.targets(), marks: missions.markers(), colossi, seeAll: seeAllT > 0, chestMap, buffs: buffText(), boss: bs && Math.hypot(bs.x - player.x, bs.y - player.y) < 1800 ? { name: KINDS[bs.kind].name, k: bs.hp / bs.maxHp } : null });
  ui.tick(dt);
}

// ---------- кадр ----------
const HERO = { skin: C.skin[0], hair: '#3b2a26', cloth: '#9c6b44', pants: '#ece4d4', cloak: '#3f6b5a', hero: true };
const FRIEND = { skin: C.skin[1], hair: '#a8643a', cloth: '#5a6f8f', pants: '#ece4d4', cloak: '#8a3b34', hero: true };
let visibleThings = [];
function drawPlayerAt(p, look, alpha = 1) {
  ctx.save(); billboard(ctx, p.x, p.y);
  ctx.globalAlpha = alpha * (p.inv > 0 && Math.floor(time * 20) % 2 ? 0.45 : 1);
  const L = { ...look, shadow: false, air: p.mode === 'air' || p.mode === 'zip', blink: (time % 4) < 0.12, weapon: p.weapon || 'blades', shot: p.shotT > 0 ? p.shotT / 0.18 : 0, pump: p.pumpT > 0 };
  if (p.swim) {
    ctx.save(); ctx.beginPath(); ctx.rect(p.x - 30, p.y - 60, 60, 52); ctx.clip();
    D.drawHero(P, { ...p, y: p.y + 10 }, L, time);
    ctx.restore();
    ctx.globalAlpha = 0.8; P.ellipse(p.x, p.y + 1, 12 + Math.sin(time * 4) * 1.5, 4, null, 0); ctx.strokeStyle = C.waterLight; ctx.lineWidth = 1.5; ctx.stroke();
  } else D.drawHero(P, p, L, time);
  ctx.restore();
}
function groundShadow(p) {
  const f = floorAt(world, p.x, p.y, p.z), dz = Math.max(0, p.z - f), s = R25.sc(f), q2 = pr(p.x, p.y, f);
  P.ellipse(q2[0], q2[1], Math.max(4, 9 - dz * 0.02) * s, Math.max(1.5, 3 - dz * 0.006) * s, C.shadow);
}
function drawRope(p, hook, k) {
  if (!hook) return;
  const [ax, ay] = pr(hook.x, hook.y, hook.h), [sx, sy] = pr(p.x, p.y, p.z + 16);
  const ex = sx + (ax - sx) * k, ey = sy + (ay - sy) * k;
  P.line(sx, sy, ex, ey, C.outline, 2.6); P.line(sx, sy, ex, ey, '#d9d4e2', 1.2);
  if (k >= 1) P.disc(ax, ay, 3.5, C.metal, 1);
}
function drawReticle(a) {
  const [x, y] = pr(a.x, a.y, a.h), r = 9 + Math.sin(time * 6) * 1.5;
  ctx.save(); ctx.translate(x, y); ctx.rotate(time * 1.5);
  for (const [col, w] of [['rgba(42,34,54,.75)', 4], [a.kind === 'colossus' ? '#ff6a5a' : player.mode === 'air' ? '#4ff0d1' : '#ffe08a', 2]]) {
    ctx.strokeStyle = col; ctx.lineWidth = w;
    for (let i = 0; i < 4; i++) { ctx.beginPath(); ctx.arc(0, 0, r, i * Math.PI / 2 + 0.25, i * Math.PI / 2 + 1.3); ctx.stroke(); }
  }
  ctx.restore();
}

const lightC = document.createElement('canvas'), lg = lightC.getContext('2d');
let forestK = 0;
// внутри трактира: своя комната, камера по герою
const icam = { x: 300, y: 220 };
function renderInside() {
  // комната видна целиком, если влезает; иначе камера идёт за героем
  const s = q.scale * dynScale, z = Math.max(Math.min(cw / (tavern.W + 30), ch / (tavern.D + 150)), baseZoom * 0.8), me = tavern.me;
  const vw = cw / z, vh = ch / z;
  const tx = vw >= tavern.W ? tavern.W / 2 : Math.max(vw / 2, Math.min(tavern.W - vw / 2, me.x));
  const ty = vh >= tavern.D + 140 ? tavern.D / 2 - 30 : Math.max(vh / 2 - 60, Math.min(tavern.D + 30 - vh / 2, me.y - 30));
  icam.x += (tx - icam.x) * 0.15; icam.y += (ty - icam.y) * 0.15;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.fillStyle = '#1c1418'; ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.setTransform(s * z, 0, 0, s * z, s * (cw / 2 - icam.x * z), s * (ch / 2 - icam.y * z));
  P.lw = 1.7 / z;
  R25.setView(icam.x, icam.y, 0);
  const hero = { ...player, ...tavern.me, z: 0, mode: 'ground', atkAnim: null, swim: false, inv: 0 };
  const fr = friend && friend.in ? { y: friend.y, draw: () => { drawPlayerAt(friend, FRIEND); const t2 = [friend.x, friend.y - 46]; D.nameTag(P, t2[0], t2[1], '♦ друг'); } } : null;
  tavern.draw(P, time, () => drawPlayerAt(hero, HERO), fr);
  drawNums();
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  const W2 = canvas.width, H2 = canvas.height, g = ctx.createRadialGradient(W2 / 2, H2 / 2, Math.min(W2, H2) * 0.35, W2 / 2, H2 / 2, Math.max(W2, H2) * 0.75);
  g.addColorStop(0, 'rgba(20,10,10,0)'); g.addColorStop(1, 'rgba(20,10,10,0.55)');
  ctx.fillStyle = g; ctx.fillRect(0, 0, W2, H2);
}
function drawNums() {
  const ctx2 = P.ctx;
  ctx2.textAlign = 'center'; ctx2.textBaseline = 'middle';
  for (const n of nums) {
    const k = n.t / 1.1, [x, y] = pr(n.x, n.y, n.z + k * 30);
    const big = typeof n.v === 'number' && n.v >= 30;
    ctx2.font = `900 ${big ? 15 : 12}px Inter, system-ui, sans-serif`;
    ctx2.globalAlpha = Math.min(1, (1 - k) * 2.5);
    const txt = typeof n.v === 'number' ? String(Math.round(n.v)) : n.v;
    ctx2.lineWidth = 3; ctx2.strokeStyle = C.outline; ctx2.strokeText(txt, x, y); ctx2.fillStyle = n.c; ctx2.fillText(txt, x, y);
  }
  ctx2.globalAlpha = 1; ctx2.textAlign = 'left';
}
function drawShots() {
  for (const s2 of shots) {
    const [x, y] = pr(s2.x, s2.y, s2.z), k = s2.sh.kind;
    if (k === 'pellet') { const [x0, y0] = pr(s2.x - s2.vx * 0.03, s2.y - s2.vy * 0.03, s2.z - s2.vz * 0.03); P.line(x0, y0, x, y, 'rgba(255,226,140,0.8)', 1.8); P.disc(x, y, 2, '#2a2236'); }
    else if (k === 'bolt' || k === 'ball') { const a = Math.atan2(s2.vy, s2.vx), l = k === 'bolt' ? 14 : 4; const [x0, y0] = pr(s2.px, s2.py, s2.pz); if (k === 'ball') P.line(x0, y0, x, y, 'rgba(255,240,190,0.6)', 2); P.line(x - Math.cos(a) * l, y - Math.sin(a) * l, x, y, k === 'bolt' ? '#7d5636' : '#3c3f48', k === 'bolt' ? 2.2 : 4); }
    else if (k === 'knife') { const a = s2.t * 30; P.line(x - Math.cos(a) * 5, y - Math.sin(a) * 5, x + Math.cos(a) * 5, y + Math.sin(a) * 5, C.steel, 2); }
    else if (k === 'bomb') { const g = pr(s2.x, s2.y, Math.max(0, floorAt(world, s2.x, s2.y, s2.z))); P.ellipse(g[0], g[1], 5, 2, C.shadow); P.disc(x, y, 4.5, '#5a7a8a', 1); P.disc(x - 1.5, y - 1.5, 1.4, '#cfe3f0'); if (Math.floor(time * 12) % 2) P.disc(x, y - 6, 1.6, C.fireHot); }
  }
}
function render() {
  if (inside) { renderInside(); return; }
  const s = q.scale * dynScale;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.fillStyle = C.fogDark; ctx.fillRect(0, 0, canvas.width, canvas.height);
  const sh = cam.shake > 0.2 ? cam.shake : 0;
  const ox = sh ? rnd(-sh, sh) : 0, oy = sh ? rnd(-sh, sh) : 0;
  ctx.setTransform(s * zoom, 0, 0, s * zoom, s * (cw / 2 - (cam.x + ox) * zoom), s * (ch / 2 - (cam.y + oy) * zoom));
  P.lw = 1.7 / zoom;
  const vw = cw / zoom, vh = ch / zoom;
  const v = { x0: cam.x - vw / 2, x1: cam.x + vw / 2, y0: cam.y - vh / 2, y1: cam.y + vh / 2 };
  const isNight = night();
  R25.setView(cam.x, cam.y, settings.depth ? CFG.lean : 0);
  R25.setFocus(player.x, player.y, player.z);

  D.drawGround(P, world, v, time, q);
  visibleThings = world.thingsG.query(v.x0 - 280, v.y0 - 150, v.x1 + 280, v.y1 + 650);
  if (q.shadows) D.drawShadows(P, visibleThings);
  const marks = missions.worldMarks();
  drawMarks(marks, v, true);

  // всё, что стоит на земле, — по глубине
  const list = [];
  for (const o of visibleThings) {
    if (o.kind === 'house' || o.kind === 'cottage' || o.kind === 'church' || o.kind === 'barracks') o.lit = isNight && (o.kind !== 'cottage' || o.seed > 0.3);
    list.push({ k: o.sortY !== undefined ? o.sortY : o.y, o });
  }
  const inV = (x, y) => x > v.x0 - 120 && x < v.x1 + 120 && y > v.y0 - 60 && y < v.y1 + 300;
  for (const n of world.npcs) if (inV(n.x, n.y)) list.push({ k: n.y, npc: n });
  for (const g of world.guards) if (inV(g.x, g.y)) list.push({ k: g.y + 41, guard: g });
  for (const c of cine.cols) list.push({ k: c.y, col: c });
  for (const c of colossi) if (c.alive && c.x > v.x0 - 300 && c.x < v.x1 + 300 && c.y > v.y0 - 120 && c.y < v.y1 + c.H * 1.3 + 120) list.push({ k: c.y, col: c });
  const hiMe = player.z > 26 || player.mode === 'zip';
  if (!hiMe) list.push({ k: player.y, me: true });
  const fOut = friend && !friend.in ? friend : null;
  const hiF = fOut && (fOut.z > 26 || fOut.mode === 'zip');
  if (fOut && !hiF) list.push({ k: fOut.y, fr: true });
  list.sort((a, b) => a.k - b.k);
  const look = { x: player.x, y: player.y };
  for (const it of list) {
    if (it.me) { groundShadow(player); drawPlayerAt(player, HERO); continue; }
    if (it.fr) { groundShadow(friend); drawPlayerAt(friend, FRIEND); continue; }
    if (it.npc) {
      const n = it.npc;
      ctx.save(); billboard(ctx, n.x, n.y);
      if (n.scarecrow) D.drawScarecrow(P, n, time, n.look); else D.person(P, n.x, n.y, n.dir, n.walkT ? Math.floor(n.walkT) % 4 : 0, n.flip, { ...n.look, kid: n.kid, spear: n.guard }, n.z);
      ctx.restore(); continue;
    }
    if (it.guard) {
      const g = it.guard, gs = pr(g.x, g.y, g.z);
      P.ellipse(gs[0], gs[1], 9, 3, C.shadow);
      ctx.save(); billboard(ctx, g.x, g.y);
      D.person(P, g.x, g.y, 'side', Math.floor(g.walkT) % 4, g.dir < 0, { skin: C.skin[0], hair: C.hair[1], cloth: '#7a7f8a', pants: '#3d4a5a', hat: 'helmet', spear: true, shadow: false }, g.z);
      ctx.restore(); continue;
    }
    if (it.col) { R25.drawColossus(P, it.col, time, q, isNight, look); continue; }
    drawThing(it.o, isNight);
  }

  // Колоссы просвечивают сквозь кроны, чтобы бой не терялся в лесу
  const TALL = new Set(['giant', 'house', 'church', 'barracks', 'cottage', 'tower', 'watchtower', 'hwall', 'gate']);
  const hidden = (c) => visibleThings.some((o) => TALL.has(o.kind) && (o.sortY !== undefined ? o.sortY : o.y) > c.y && (o.sortY !== undefined ? o.sortY : o.y) < c.y + 700 && Math.abs((o.cx !== undefined ? o.cx : o.x) - c.x) < 260);
  for (const it of list) if (it.col && Math.hypot(it.col.x - player.x, it.col.y - player.y) < 700 && hidden(it.col)) { ctx.globalAlpha = 0.22; R25.drawColossus(P, it.col, time, q, isNight, look); ctx.globalAlpha = 1; }
  // герой и друг в воздухе — поверх всего
  if (hiMe) { groundShadow(player); }
  if (hiF) groundShadow(friend);
  if (hiF) drawPlayerAt(friend, FRIEND);
  if (hiMe) drawPlayerAt(player, HERO);
  else drawPlayerAt(player, HERO, 0.28); // силуэт сквозь дома
  if (player.hook) drawRope(player, { x: player.hook.a.x, y: player.hook.a.y, h: player.hook.a.h }, Math.min(1, player.hook.t / player.hook.shoot));
  if (fOut && fOut.hook) drawRope(fOut, fOut.hook, fOut.hook.k);
  if (fOut) { const t2 = pr(fOut.x, fOut.y, fOut.z + 40); D.nameTag(P, t2[0], t2[1], '♦ друг'); }
  drawShots();

  // осколки ядра
  for (const sd of pickups) {
    const [x, y] = pr(sd.x, sd.y, sd.z);
    if (q.light) P.glow(x, y - 4, 16, C.core, 0.4);
    P.poly([[x, y - 10], [x + 4, y - 4], [x, y + 1], [x - 4, y - 4]], C.core, 1);
  }
  // частицы
  for (const s2 of parts) {
    if (s2.x < v.x0 - 200 || s2.x > v.x1 + 200 || s2.y < v.y0 - 50 || s2.y > v.y1 + 600) continue;
    ctx.globalAlpha = Math.min(1, s2.life / s2.max * 1.4) * (s2.smoke ? 0.55 : 0.9);
    const [X, Y] = pr(s2.x, s2.y, s2.z);
    if (s2.straw) P.line(X - 2, Y, X + 2, Y - 1, s2.c, s2.r);
    else if (s2.spark) P.line(X, Y, X - s2.vx * 0.03, Y - s2.vy * 0.03, s2.c, 2);
    else if (s2.rock) P.rect(X - s2.r / 2, Y - s2.r / 2, s2.r, s2.r, s2.c, 1);
    else P.disc(X, Y, s2.r, s2.c);
  }
  ctx.globalAlpha = 1;
  drawNums();
  if (player.target) drawReticle(player.target);
  drawMarks(marks, v, false);
  // реплики поверх всего
  for (const n of world.npcs) if (n.bubble && inV(n.x, n.y)) {
    const b = n.bubble, a = Math.min(1, b.t * 3, (b.max - b.t) * 6), [bx, by] = pr(n.x, n.y, n.z + (n.kid ? 30 : n.scarecrow ? 62 : 38));
    D.bubble(P, bx, by, b.text, a, b.name);
  }

  // ---------- лес: лучи солнца и дымка; ночь, фонари, виньетка ----------
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  const W2 = canvas.width, H2 = canvas.height, dk = darkness();
  forestK += (world.forestAt(player.x, player.y) - forestK) * 0.05;
  if (q.light && forestK > 0.02) {
    ctx.fillStyle = `rgba(34,58,46,${0.16 * forestK})`; ctx.fillRect(0, 0, W2, H2);
    if (dk < 0.9) {
      const sun = (1 - dk) * forestK, zz = s * zoom;
      ctx.save(); ctx.globalCompositeOperation = 'lighter';
      for (let i = 0; i < 6; i++) {
        const span = W2 + H2, x = (((i * 613 + 211) - cam.x * zz * 0.9) % span + span) % span - H2 * 0.4, w = (40 + (i % 3) * 36) * zz;
        const a = 0.05 + 0.035 * Math.sin(time * 0.4 + i * 1.7);
        const g = ctx.createLinearGradient(0, 0, 0, H2);
        g.addColorStop(0, `rgba(255,236,190,${a * sun})`); g.addColorStop(1, 'rgba(255,236,190,0)');
        ctx.fillStyle = g; ctx.beginPath(); ctx.moveTo(x, 0); ctx.lineTo(x + w, 0); ctx.lineTo(x + w + H2 * 0.45, H2); ctx.lineTo(x + H2 * 0.45, H2); ctx.fill();
      }
      ctx.restore();
    }
    const mg = ctx.createLinearGradient(0, H2 * 0.45, 0, H2);
    mg.addColorStop(0, 'rgba(214,226,214,0)'); mg.addColorStop(1, `rgba(214,226,214,${0.2 * forestK})`);
    ctx.fillStyle = mg; ctx.fillRect(0, 0, W2, H2);
  }
  if (dk > 0.01) {
    const ls = 0.25, lw2 = Math.ceil(W2 * ls), lh2 = Math.ceil(H2 * ls);
    if (lightC.width !== lw2 || lightC.height !== lh2) { lightC.width = lw2; lightC.height = lh2; }
    lg.globalCompositeOperation = 'source-over';
    lg.clearRect(0, 0, lw2, lh2);
    lg.fillStyle = `rgba(16,20,52,${0.74 * dk})`; lg.fillRect(0, 0, lw2, lh2);
    lg.globalCompositeOperation = 'destination-out';
    const m = s * zoom * ls, offX = (cw / 2 - cam.x * zoom) * s * ls, offY = (ch / 2 - cam.y * zoom) * s * ls;
    const hole = (x, y, z, r, a = 1) => {
      const p2 = pr(x, y, z), sx = p2[0] * m + offX, sy = p2[1] * m + offY, sr = r * m;
      if (sx < -sr || sy < -sr || sx > lw2 + sr || sy > lh2 + sr) return;
      const g = lg.createRadialGradient(sx, sy, 0, sx, sy, sr);
      g.addColorStop(0, `rgba(0,0,0,${a})`); g.addColorStop(1, 'rgba(0,0,0,0)');
      lg.fillStyle = g; lg.fillRect(sx - sr, sy - sr, sr * 2, sr * 2);
    };
    if (q.light) {
      for (const l of world.lights) { if (l.window && !(l.house && l.house.lit)) continue; hole(l.x, l.y, l.z || 0, l.r * (l.fire ? 1 + 0.05 * Math.sin(time * 9) : 1), l.window ? 0.7 : 0.95); }
      for (const c of colossi) if (c.alive) hole(c.x, c.y, c.H * 0.9, 50, 0.6);
      for (const c of world.chests) if (!c.opened) hole(c.x, c.y, c.z, 40, 0.5);
      if (circleSite) for (const o of visibleThings) if (o.kind === 'stone') hole(o.x, o.y, o.h * 0.6, 50, 0.5);
    }
    if (cine.active) { hole(cam.x, cam.y + 20, 0, 300, 0.3); for (const l of cine.lights) hole(l.x, l.y, 0, l.r, 0.7); for (const f of cine.fires) hole(f.x, f.y, 10, 130, 0.85); }
    for (const m of marks) if (m.kind === 'start') hole(m.x, m.y, 0, 70, 0.6);
    hole(player.x, player.y, player.z + 10, 110, 0.75);
    if (friend) hole(friend.x, friend.y, friend.z + 10, 90, 0.6);
    ctx.drawImage(lightC, 0, 0, W2, H2);
  }
  if (q.light) {
    const g = ctx.createLinearGradient(0, 0, W2, H2);
    g.addColorStop(0, `rgba(255,214,150,${0.14 * (1 - dk)})`); g.addColorStop(1, 'rgba(90,70,140,0.10)');
    ctx.fillStyle = g; ctx.fillRect(0, 0, W2, H2);
    const vg = ctx.createRadialGradient(W2 / 2, H2 / 2, Math.min(W2, H2) * 0.35, W2 / 2, H2 / 2, Math.max(W2, H2) * 0.75);
    vg.addColorStop(0, 'rgba(42,34,54,0)'); vg.addColorStop(1, `rgba(42,34,54,${0.32 + 0.12 * forestK})`);
    ctx.fillStyle = vg; ctx.fillRect(0, 0, W2, H2);
  }
  if (hurtFlash > 0) {
    const vg = ctx.createRadialGradient(W2 / 2, H2 / 2, Math.min(W2, H2) * 0.3, W2 / 2, H2 / 2, Math.max(W2, H2) * 0.7);
    vg.addColorStop(0, 'rgba(200,50,43,0)'); vg.addColorStop(1, `rgba(200,50,43,${hurtFlash})`);
    ctx.fillStyle = vg; ctx.fillRect(0, 0, W2, H2);
  }
}

// метки заданий в мире: круг на земле с буквой (где начать), цель, флажки на тросе, находки
function drawMarks(marks, v, ground) {
  for (const m of marks) {
    if (m.x < v.x0 - 200 || m.x > v.x1 + 200 || m.y < v.y0 - 200 || m.y > v.y1 + 500) continue;
    const pulse = 0.5 + 0.5 * Math.sin(time * 3);
    if (m.kind === 'start') {
      const [x, y] = pr(m.x, m.y, 0);
      if (ground) {
        ctx.globalAlpha = 0.35 + 0.2 * pulse; P.ellipse(x, y, 46, 34, m.col); ctx.globalAlpha = 1;
        ctx.strokeStyle = m.col; ctx.lineWidth = 3; ctx.beginPath(); ctx.ellipse(x, y, 46 + pulse * 6, 34 + pulse * 4.5, 0, 0, 7); ctx.stroke();
      } else {
        const g = ctx.createLinearGradient(0, y - 110, 0, y);
        g.addColorStop(0, 'rgba(255,255,255,0)'); g.addColorStop(1, m.col);
        ctx.globalAlpha = 0.35; ctx.fillStyle = g; ctx.fillRect(x - 10, y - 110, 20, 110); ctx.globalAlpha = 1;
        const by = y - 70 - Math.sin(time * 2.2) * 5;
        P.disc(x, by, 14, m.col, 1);
        ctx.fillStyle = '#2a2236'; ctx.font = '900 16px Inter, system-ui, sans-serif'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'; ctx.fillText(m.letter, x, by + 1);
        if (m.night) { ctx.font = '700 12px system-ui'; ctx.fillStyle = '#fffaf0'; ctx.fillText('☾', x + 15, by - 12); }
        ctx.textAlign = 'left';
        if (Math.hypot(m.x - player.x, m.y - player.y) < 260) D.nameTag(P, x, by - 18, m.title);
      }
    } else if (m.kind === 'goal' && ground === !m.z) {
      const [x, y] = pr(m.x, m.y, m.z), k = R25.sc(m.z), r = m.r * k;
      ctx.globalAlpha = 0.18 + 0.12 * pulse; P.ellipse(x, y, r, r * 0.75, '#ffe08a'); ctx.globalAlpha = 1;
      ctx.strokeStyle = '#ffe08a'; ctx.lineWidth = 3; ctx.setLineDash([10, 7]); ctx.lineDashOffset = -time * 20; ctx.beginPath(); ctx.ellipse(x, y, r, r * 0.75, 0, 0, 7); ctx.stroke(); ctx.setLineDash([]);
    } else if (m.kind === 'area' && ground) {
      const [x, y] = pr(m.x, m.y, 0);
      ctx.strokeStyle = 'rgba(255,106,90,0.7)'; ctx.lineWidth = 3; ctx.setLineDash([14, 10]); ctx.lineDashOffset = time * 15; ctx.beginPath(); ctx.ellipse(x, y, m.r, m.r * 0.75, 0, 0, 7); ctx.stroke(); ctx.setLineDash([]);
    } else if (m.kind === 'item') {
      const [x, y] = pr(m.x, m.y, 0);
      if (ground) { ctx.globalAlpha = 0.3 + 0.3 * pulse; P.ellipse(x, y, 20, 15, '#ffe08a'); ctx.globalAlpha = 1; }
      else { const by = y - 18 - Math.sin(time * 3) * 3; if (q.light) P.glow(x, by, 22, '#ffe08a', 0.5); P.poly([[x, by - 9], [x + 7, by], [x, by + 9], [x - 7, by]], '#ffe08a', 1); }
    } else if (m.kind === 'ring' && !ground) {
      const [x, y] = pr(m.x, m.y, m.z), k = R25.sc(m.z);
      ctx.lineWidth = m.next ? 6 : 3; ctx.strokeStyle = C.outline; ctx.beginPath(); ctx.ellipse(x, y, 30 * k, 40 * k, 0, 0, 7); ctx.stroke();
      ctx.lineWidth = m.next ? 3.5 : 2; ctx.strokeStyle = m.next ? '#ffe08a' : 'rgba(255,224,138,0.5)'; ctx.stroke();
      if (m.next) { ctx.globalAlpha = 0.25 + 0.2 * pulse; P.ellipse(x, y, 30 * k, 40 * k, '#ffe08a'); ctx.globalAlpha = 1; const g = pr(m.x, m.y, 0); P.line(g[0], g[1], x, y + 40 * k, 'rgba(255,224,138,0.35)', 2); }
    }
  }
}

function drawThing(o, isNight) {
  switch (o.kind) {
    case 'house': case 'cottage': case 'church': case 'barracks': case 'crypt': case 'ruin': R25.drawBuilding(P, o, time); return;
    case 'hwall': R25.drawHWall(P, o, time); return;
    case 'vwall': R25.drawVWall(P, o); return;
    case 'gate': R25.drawGate(P, o); return;
    case 'vgate': R25.drawVGate(P, o); return;
    case 'tower': R25.drawTower(P, o.x, o.y, time); return;
    case 'watchtower': R25.drawWatchtower(P, o.x, o.y); return;
    case 'tree': R25.drawTree(P, o); return;
    case 'giant': R25.drawGiant(P, o, time); return;
  }
  ctx.save();
  if (o.kind === 'cannon') { const gy = o.y - RING.t - 1 + 40; billboard(ctx, o.x, gy); D.drawCannon(P, o.x, gy - o.z); ctx.restore(); return; }
  billboard(ctx, o.kind === 'chest' ? o.c.x : o.x, o.kind === 'chest' ? o.c.y : o.y);
  switch (o.kind) {
    case 'rock': D.drawRock(P, o); if (o.moss) P.ellipse(o.x - o.r * 0.2, o.y - o.h * 0.9, o.r * 0.55, o.r * 0.22, 'rgba(111,143,79,0.9)'); break;
    case 'bush': D.drawBush(P, o); break;
    case 'berry': D.drawBerry(P, o); break;
    case 'flowers': D.drawFlowers(P, o); break;
    case 'reeds': D.drawReeds(P, o, time); break;
    case 'fern': R25.drawFern(P, o, time); break;
    case 'log': R25.drawLog(P, o); break;
    case 'mushroom': R25.drawMushroom(P, o, isNight); break;
    case 'lantern': D.drawLantern(P, o, q, time, isNight); break;
    case 'dummy': D.drawDummy(P, o.d, time); break;
    case 'tent': D.drawTent(P, o); break;
    case 'campfire': D.drawCampfire(P, o, time, q); break;
    case 'bannerpole': D.drawBannerPole(P, o.x, o.y, time); break;
    case 'pillar': D.drawPillar(P, o.x, o.y); break;
    case 'skull': D.drawSkull(P, o.x, o.y); break;
    case 'rib': D.drawRib(P, o.x, o.y, o.s); break;
    case 'spine': D.drawSpine(P, o.x, o.y); break;
    case 'stone': D.drawStone(P, o, isNight); break;
    case 'altar': D.drawAltar(P, o.x, o.y); break;
    case 'grave': D.drawGrave(P, o); break;
    case 'fence': D.drawFence(P, o); break;
    case 'jetty': D.drawJetty(P, o.x, o.y); break;
    case 'chest': D.drawChest(P, o, time); break;
    default: D.drawProp(P, o, time);
  }
  ctx.restore();
}

// ---------- сохранение ----------
function doSave() {
  if (saveOff) return;
  const p = player;
  writeSave({
    v: 3,
    player: gearSave(p), soupDay, seenKinds: [...seenKinds], chestMap,
    pos: p.mode === 'ground' && p.z === 0 && !p.swim && !inside ? { x: Math.round(p.x), y: Math.round(p.y) } : (save && save.pos) || null,
    quests: quests.serialize(), story: missions.serialize(),
    chests: world.chests.filter((c) => c.opened).map((c) => c.id),
    explored: ui.saveExplored(),
    clock: clockT,
  });
}

// ---------- цикл ----------
// Ошибка в одном кадре не должна оставлять экран чёрным или полурисованным:
// сбрасываем состояние холста и рисуем дальше, ошибку пишем в консоль (не чаще раза в 2 с).
let errT = 0;
function reportErr(e) { const t = performance.now(); if (t - errT > 2000) { errT = t; console.error(e); } (window.__hbErrs = window.__hbErrs || []).push(String(e && e.stack || e).slice(0, 300)); }
function safeRender() {
  try { render(); } catch (e) {
    reportErr(e);
    if (ctx.reset) ctx.reset(); else { ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.globalAlpha = 1; ctx.globalCompositeOperation = 'source-over'; }
  }
}
let last = performance.now(), frames = 0, fpsT = 0;
function loop(now) {
  requestAnimationFrame(loop);
  const minDt = settings.fps === 30 ? 1 / 31 : 0;
  const raw = (now - last) / 1000;
  if (raw < minDt) return;
  last = now;
  if (document.hidden) return;
  if (paused) { if (net.connected) sendNet(Math.min(0.05, raw)); return; }
  let dt = Math.min(0.05, raw);
  if (hitStop > 0) { hitStop -= dt; dt *= 0.1; }
  try { update(dt); } catch (e) { reportErr(e); }
  safeRender();
  frames++; fpsT += raw;
  if (fpsT > 0.5) {
    const f = frames / fpsT, low = settings.fps === 30 ? 25 : 42;
    ui.fps(Math.round(f));
    slowT = f < low ? slowT + fpsT : 0; fastT = f > (settings.fps === 30 ? 29 : 56) ? fastT + fpsT : 0;
    if (slowT > 2 && dynScale > 0.5) { dynScale = Math.max(0.5, dynScale * 0.85); slowT = 0; resize(); }
    else if (fastT > 10 && dynScale < 1) { dynScale = Math.min(1, dynScale / 0.85); fastT = 0; resize(); }
    frames = 0; fpsT = 0;
  }
}
ready = true;
requestAnimationFrame(loop);
document.addEventListener('visibilitychange', () => {
  if (document.hidden) { audio.suspend(); doSave(); hiddenAt = performance.now(); }
  else { audio.unlock(); last = performance.now(); if (hiddenAt && last - hiddenAt > 8000) rebuildGfx(false); }
});
addEventListener('pagehide', doSave);

if ('serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js').catch(() => {});

window.__hb = { cine, missions, world, player, input, colossi, cam, settings, quests, net, get friend() { return friend; }, get zoom() { return zoom; }, get q() { return q; }, get dynScale() { return dynScale; }, setClock(h) { clockT = (CFG.day * h) / 24; }, tavern, shots, nums, get inside() { return inside; }, shoot: (w) => shoot(player, WEAPON[w], true) };
