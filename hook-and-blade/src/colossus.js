// Колоссы: каменные великаны за стенами. Бродят по своим угодьям, замечают героя,
// топчут (круг на земле — успей отбежать) и отмахиваются от тех, кто летает рядом.
// Слабое место — ядро на загривке. Если подрубить ноги, Колосс падает на колено
// и ядро опускается так низко, что до него можно достать с земли.

const rnd = (a, b) => a + Math.random() * (b - a);

// Виды Колоссов. Размеры, сила и повадки (с версии 1.8 вдвое крепче, бьют в 1.6 раза сильнее); tip — подсказка, когда видишь вид впервые.
// atk: stomp — топчет и отмахивается; lunge — бросок по земле; leap — прыжок на героя; scream — вой зовёт остальных.
export const KINDS = {
  walker:  { name: 'Бродяга',    H: 200, hp: 180,  speed: 44, chase: 92,  stompR: 95,  stagger: 75, stomp: 45, swipe: 32, xp: 90,  shards: 4, atk: 'stomp',
             leg: 1, torso: 1, arm: 1, head: 1, w: 1, body: 1, hunch: 0.28, chaseHunch: 0.18, neckF: 1, neckZ: 1, face: 'any' },
  brute:   { name: 'Громила',    H: 270, hp: 300, speed: 34, chase: 76,  stompR: 120, stagger: 120, stomp: 67, swipe: 48, xp: 165, shards: 6, atk: 'stomp',
             leg: 1, torso: 1, arm: 1, head: 0.95, w: 1.18, body: 1.15, hunch: 0.3, chaseHunch: 0.18, neckF: 1, neckZ: 0.8, face: 'any',
             tip: 'Громила! Топчет широко — не стой рядом, руби ноги.' },
  crawler: { name: 'Ползун',     H: 150, hp: 120,  speed: 63, chase: 145, stompR: 0,   stagger: 52, stomp: 0,  swipe: 26, lunge: 38, xp: 105, shards: 4, atk: 'lunge',
             leg: 0.6, torso: 1.3, arm: 1, head: 1.15, w: 0.9, body: 0.9, hunch: 1.32, chaseHunch: 0.05, neckF: 2.4, neckZ: 0.2, face: 'grin', sense: 650,
             skin: ['#d3cabf', '#9d9184'], tip: 'Ползун! Бросается рывком по земле — уходи вверх, на дерево или крышу.' },
  stalker: { name: 'Жердь',      H: 300, hp: 160,  speed: 39, chase: 110,  stompR: 85,  stagger: 57, stomp: 48, swipe: 42, xp: 135, shards: 5, atk: 'stomp', reach: 1.7,
             leg: 1.2, torso: 0.95, arm: 1.35, head: 0.72, w: 0.68, body: 0.7, hunch: 0.45, chaseHunch: 0.15, neckF: 1.3, neckZ: 2.6, face: 'long',
             skin: ['#cbc6cb', '#958f98'], tip: 'Жердь! Достаёт даже с крыш и деревьев. Ноги тонкие — подрубай.' },
  leaper:  { name: 'Прыгун',     H: 190, hp: 200, speed: 37, chase: 71,  stompR: 140, stagger: 90, stomp: 48, swipe: 35, jump: 58, xp: 135, shards: 5, atk: 'leap', leapT: 0.9,
             leg: 0.85, torso: 0.85, arm: 0.9, head: 1.25, w: 1.3, body: 1.2, hunch: 0.2, chaseHunch: 0.12, neckF: 0.7, neckZ: 0.4, face: 'bulge',
             skin: ['#e2b9a0', '#aa8068'], tip: 'Прыгун! Красный круг — туда он приземлится. Уходи из круга.' },
  howler:  { name: 'Плакальщик', H: 215, hp: 140,  speed: 41, chase: 83,  stompR: 90,  stagger: 68, stomp: 38, swipe: 29, xp: 120, shards: 4, atk: 'stomp', scream: true,
             leg: 1.05, torso: 1.05, arm: 1.2, head: 1, w: 0.85, body: 0.85, hunch: 0.15, chaseHunch: 0.1, neckF: 0.8, neckZ: 1.5, face: 'hollow',
             skin: ['#d4d0c8', '#9c978d'], tip: 'Плакальщик! Его вой зовёт всех Колоссов вокруг. Свали его первым.' },
  // Старший — один на всю долину, появляется только по сюжету
  elder:   { name: 'Старший',    H: 430, hp: 1500, speed: 30, chase: 66, stompR: 170, stagger: 320, stomp: 70, swipe: 52, xp: 900, shards: 25, atk: 'stomp', scream: true,
             leg: 1.05, torso: 1.05, arm: 1.15, head: 0.85, w: 1.25, body: 1.3, hunch: 0.38, chaseHunch: 0.12, neckF: 1.1, neckZ: 1.2, face: 'hollow',
             skin: ['#e2ddd2', '#a19a8c'], tip: 'Старший. Ноги — как башни. Руби, пока не встанет на колено.' },
};
const ROLL = ['walker', 'walker', 'crawler', 'stalker', 'leaper', 'howler'];

// Поза тела: от неё зависят и рисунок, и место ядра
export function pose(c) {
  const K = KINDS[c.kind] || KINDS.walker, H = c.H, st = c.state;
  const kneel = st === 'stagger' ? Math.min(1, c.st / 0.4) : 0;
  const crouch = st === 'crouch' ? Math.min(1, c.st / 0.3) : 0;
  const legL = H * 0.42 * K.leg, torso = H * 0.35 * K.torso;
  const hipZ = legL * (1 - 0.55 * kneel) * (1 - 0.3 * crouch);
  const scream = st === 'scream' ? Math.min(1, c.st / 0.35) : 0;
  const hunch = K.hunch + (st === 'chase' ? K.chaseHunch : 0) + kneel * (K.atk === 'lunge' ? 0.1 : 0.75) - scream * 0.4;
  const shF = Math.sin(hunch) * torso, shZ = hipZ + Math.cos(hunch) * torso;
  const zOff = st === 'leap' ? Math.sin(Math.min(1, c.st / (K.leapT || 0.9)) * Math.PI) * H * 0.9 : 0;
  return { K, kneel, crouch, scream, legL, torso, hipZ, hunch, shF, shZ, zOff };
}

export function createColossi(world) {
  return world.colossusZones.map((z, i) => spawn(z, i, world));
}

// Колосс для задания: свой вид, своё место, после гибели не возвращается
export function spawnTagged(list, world, o) {
  const id = list.reduce((m, c) => Math.max(m, c.id), -1) + 1;
  const c = spawn({ x: o.x, y: o.y, r: o.r || 320, kind: o.kind }, id, world);
  c.x = o.x + rnd(-40, 40); c.y = o.y + rnd(-40, 40);
  Object.assign(c, { tag: o.tag, once: true, hunt: !!o.hunt });
  if (o.hpMul) { c.maxHp = c.hp = Math.round(c.hp * o.hpMul); }
  keepOut(c, world);
  list.push(c);
  return c;
}
// Колосс для кат-сцены: стоит там, где сказано, ИИ его не трогает
export function sceneColossus(kind, x, y, a = Math.PI / 2) {
  const c = spawn({ x, y, r: 10, kind }, -1, { RING: { x0: 0, y0: 0, x1: 0, y1: 0 } });
  Object.assign(c, { x, y, a, state: 'wander', st: 0 });
  return c;
}

function spawn(z, id, world) {
  const kind = z.kind || (z.big ? 'brute' : ROLL[Math.floor(Math.random() * ROLL.length)]), K = KINDS[kind];
  const c = {
    id, zone: z, kind, big: kind === 'brute', alive: true, respawn: 0,
    x: z.x + rnd(-200, 200), y: z.y + rnd(-200, 200), a: rnd(0, 6.28),
    H: K.H, maxHp: K.hp, hp: K.hp,
    speed: K.speed, chaseSpeed: K.chase,
    state: 'wander', st: 0, walk: 0, tx: 0, ty: 0, wx: z.x, wy: z.y, lx: 0, ly: 0, rage: 0, yell: 0,
    stompR: K.stompR, stagger: 0, staggerMax: K.stagger, hitT: 0, cd: 2, seed: Math.random() * 10, target: null,
  };
  keepOut(c, world);
  return c;
}

// Колоссы не подходят к стенам ближе чем на 260
function keepOut(c, world) {
  const R = world.RING, m = 260;
  if (c.x > R.x0 - m && c.x < R.x1 + m && c.y > R.y0 - m && c.y < R.y1 + m) {
    const dl = c.x - (R.x0 - m), dr = R.x1 + m - c.x, dt = c.y - (R.y0 - m), db = R.y1 + m - c.y, k = Math.min(dl, dr, dt, db);
    if (k === dl) c.x = R.x0 - m; else if (k === dr) c.x = R.x1 + m; else if (k === dt) c.y = R.y0 - m; else c.y = R.y1 + m;
    return true;
  }
  // и не заходят в убежища
  for (const z of world.safeZones || []) {
    const dx = c.x - z.x, dy = c.y - z.y, d = Math.hypot(dx, dy) || 1, mz = z.r + 110;
    if (d < mz) { c.x = z.x + (dx / d) * mz; c.y = z.y + (dy / d) * mz; return true; }
  }
  return false;
}
const inSafe = (world, p) => (world.safeZones || []).some((z) => Math.hypot(p.x - z.x, p.y - z.y) < z.r);

// Ядро на загривке: где оно сейчас (стоит сутулясь или упал на колено). Совпадает с рисунком.
export function corePos(c) {
  const P = pose(c), f = P.shF - c.H * 0.03;
  return { x: c.x + Math.cos(c.a) * f, y: c.y + Math.sin(c.a) * f, z: P.shZ + c.H * 0.01 + P.zOff };
}
export function coreZ(c) { return corePos(c).z; }
export function bodyR(c) { return c.H * 0.17 * ((KINDS[c.kind] || KINDS.walker).body); }

// players: [{ x, y, z, id, hidden }]. Возвращает события: stomp, swipe, kill, roar.
export function updateColossi(list, players, world, dt, night) {
  const ev = [];
  for (const c of list) {
    if (!c.alive) {
      if (!c.once && (c.respawn -= dt) <= 0) Object.assign(c, spawn(c.zone, c.id, world));
      continue;
    }
    const K = KINDS[c.kind] || KINDS.walker;
    c.st += dt; c.cd -= dt; c.yell -= dt;
    if (c.rage > 0) c.rage -= dt;
    if (c.hitT > 0) c.hitT -= dt;
    if (c.stagger > 0 && c.state !== 'stagger') c.stagger = Math.max(0, c.stagger - dt * c.staggerMax * 0.1);
    const sp = (night ? 1.25 : 1) * (c.rage > 0 ? 1.3 : 1);
    // ближайший заметный герой (после воя Плакальщика — видят издалека)
    let tgt = null, td = c.rage > 0 || c.hunt ? 1800 : Math.max(K.sense || 0, night ? 620 : 500);
    for (const p of players) {
      if (p.dead || world.inRing(p.x, p.y) || inSafe(world, p)) continue;
      const d = Math.hypot(p.x - c.x, p.y - c.y) - (p.z > c.H * 1.3 ? 150 : 0); // высоко на дереве видно хуже
      if (d < td) { td = d; tgt = p; }
    }
    // сигнальный костёр: огонь манит сильнее, чем герой
    const lure = world.lure;
    if (lure && lure.t > 0 && Math.hypot(c.x - lure.x, c.y - lure.y) < 2600 && c.state !== 'dying' && c.state !== 'stagger') {
      tgt = null;
      if (c.state === 'chase' || c.state === 'scream') { c.state = 'wander'; c.st = 0; }
      c.wx = lure.x + Math.cos(c.id * 1.7) * 330; c.wy = lure.y + Math.sin(c.id * 1.7) * 260;
    }
    const moveTo = (tx, ty, speed) => {
      const dx = tx - c.x, dy = ty - c.y, d = Math.hypot(dx, dy);
      if (d < 4) return d;
      const ox = c.x, oy = c.y;
      c.a = Math.atan2(dy, dx);
      c.x += (dx / d) * speed * dt; c.y += (dy / d) * speed * dt;
      c.walk += dt * speed * 0.08;
      if (keepOut(c, world)) { c.x = ox; c.y = oy; return 0; }
      return d;
    };
    switch (c.state) {
      case 'wander': {
        const lured = lure && lure.t > 0 && Math.hypot(c.x - lure.x, c.y - lure.y) < 2600;
        if (lured) { moveTo(c.wx, c.wy, c.chaseSpeed * 0.8 * sp); break; }
        if (c.st > 10 || moveTo(c.wx, c.wy, c.speed * sp) < 10) {
          const a = rnd(0, 6.28), r = rnd(0, c.zone.r);
          c.wx = c.zone.x + Math.cos(a) * r; c.wy = c.zone.y + Math.sin(a) * r; c.st = 0;
        }
        if (tgt) {
          c.target = tgt.id; c.st = 0;
          if (K.scream && c.yell <= 0) { c.state = 'scream'; c.yell = 14; c.a = Math.atan2(tgt.y - c.y, tgt.x - c.x); ev.push({ type: 'scream', x: c.x, y: c.y, id: c.id, kind: c.kind }); alert(list, c); }
          else { c.state = 'chase'; ev.push({ type: 'roar', x: c.x, y: c.y, id: c.id, kind: c.kind }); }
        }
        break;
      }
      case 'chase': {
        if (!tgt || td > (c.rage > 0 || c.hunt ? 1900 : 760)) { c.state = 'wander'; c.st = 0; break; }
        const d = Math.hypot(tgt.x - c.x, tgt.y - c.y), face = () => { c.a = Math.atan2(tgt.y - c.y, tgt.x - c.x); };
        if (K.scream && c.yell <= 0 && d > 200) { c.state = 'scream'; c.st = 0; c.yell = 14; face(); ev.push({ type: 'scream', x: c.x, y: c.y, id: c.id, kind: c.kind }); alert(list, c); break; }
        if (d > 70) moveTo(tgt.x, tgt.y, c.chaseSpeed * sp);
        else face();
        if (c.cd > 0) break;
        const reach = K.reach || 1;
        if (K.atk === 'lunge') {
          if (tgt.z < 60 && d > 50 && d < 300) { c.state = 'crouch'; c.st = 0; face(); }
          else if (d < 110) { c.state = 'swipe'; c.st = 0; face(); }
        } else if (K.atk === 'leap' && d > 170 && d < 560 && tgt.z < 60) {
          c.state = 'crouch'; c.st = 0; c.tx = tgt.x; c.ty = tgt.y; face();
        } else if (d < 150 * reach) {
          if (tgt.z > 50 && d < 130 * reach) { c.state = 'swipe'; c.st = 0; face(); }
          else if (d < 150) { c.state = 'windup'; c.st = 0; c.tx = tgt.x; c.ty = tgt.y; face(); }
        }
        break;
      }
      case 'windup':
        if (c.st > 0.9 / sp) { ev.push({ type: 'stomp', x: c.tx, y: c.ty, r: c.stompR, id: c.id, dmg: K.stomp }); c.state = 'recover'; c.st = 0; }
        break;
      case 'swipe': {
        const r = K.atk === 'lunge' ? 110 : c.H * 0.85 * (K.reach ? 1.15 : 1), h = K.atk === 'lunge' ? 70 : c.H * 1.1;
        if (c.st > 0.35 && !c.swung) { c.swung = true; ev.push({ type: 'swipe', x: c.x, y: c.y, a: c.a, r, h, id: c.id, dmg: K.swipe }); }
        if (c.st > 0.75) { c.swung = false; c.state = 'recover'; c.st = 0; }
        break;
      }
      case 'crouch': // присел перед прыжком или броском
        if (c.st > (K.atk === 'leap' ? 0.65 : 0.45) / sp) { c.state = K.atk === 'leap' ? 'leap' : 'lunge'; c.st = 0; c.lx = c.x; c.ly = c.y; }
        break;
      case 'leap': {
        const k = Math.min(1, c.st / K.leapT);
        c.x = c.lx + (c.tx - c.lx) * k; c.y = c.ly + (c.ty - c.ly) * k;
        if (k >= 1) { keepOut(c, world); ev.push({ type: 'stomp', x: c.x, y: c.y, r: c.stompR, id: c.id, dmg: K.jump }); c.state = 'recover'; c.st = 0; }
        break;
      }
      case 'lunge': {
        const k = Math.min(1, c.st / 0.3), ox = c.x, oy = c.y;
        c.x = c.lx + Math.cos(c.a) * 260 * k; c.y = c.ly + Math.sin(c.a) * 260 * k; c.walk += dt * 30;
        if (keepOut(c, world)) { c.x = ox; c.y = oy; }
        if (k >= 1) { ev.push({ type: 'swipe', x: c.x, y: c.y, a: c.a, r: 110, h: 70, id: c.id, dmg: K.lunge }); c.state = 'recover'; c.st = 0; }
        break;
      }
      case 'scream':
        if (c.st > 1.6) { c.state = 'chase'; c.st = 0; c.cd = 1; }
        break;
      case 'recover':
        if (c.st > 0.8) { c.state = tgt ? 'chase' : 'wander'; c.st = 0; c.cd = rnd(0.8, 1.5); }
        break;
      case 'stagger':
        if (c.st > 3.6) { c.state = 'recover'; c.st = 0; c.stagger = 0; }
        break;
      case 'dying':
        if (c.st > 2) { c.alive = false; c.respawn = 100; }
        break;
    }
  }
  return ev;
}

// вой Плакальщика: все Колоссы вокруг бегут на зов и злее обычного
function alert(list, c) {
  for (const o of list) if (o !== c && o.alive && o.state !== 'dying' && Math.hypot(o.x - c.x, o.y - c.y) < 1700) {
    o.rage = 12; if (o.state === 'wander') { o.wx = c.x; o.wy = c.y; o.st = 0; }
  }
}

// Урон: part — 'core' или 'leg'. Возвращает true, если Колосс пал.
export function hurtColossus(c, part, dmg) {
  if (!c.alive || c.state === 'dying') return false;
  c.hitT = 0.15;
  if (part === 'core') {
    c.hp -= dmg;
    if (c.hp <= 0) { c.hp = 0; c.state = 'dying'; c.st = 0; return true; }
  } else if (c.state !== 'stagger') {
    c.stagger += dmg;
    if (c.stagger >= c.staggerMax) { c.state = 'stagger'; c.st = 0; c.stagger = c.staggerMax; }
  }
  return false;
}

// Снимок для сети и применение снимка у гостя
const KEYS = ['id', 'x', 'y', 'a', 'H', 'hp', 'maxHp', 'state', 'st', 'walk', 'tx', 'ty', 'stompR', 'stagger', 'staggerMax', 'alive', 'big', 'kind', 'lx', 'ly', 'tag', 'once'];
export function snapshot(list) { return list.map((c) => KEYS.map((k) => (typeof c[k] === 'number' ? Math.round(c[k] * 10) / 10 : c[k]))); }
export function applySnapshot(list, snap, world) {
  for (const row of snap) {
    const o = {}; KEYS.forEach((k, i) => (o[k] = row[i]));
    let c = list.find((q) => q.id === o.id);
    if (!c) { c = spawn(world.colossusZones[o.id] || { ...world.colossusZones[0], kind: o.kind }, o.id, world); list.push(c); }
    if (c.state !== 'dying' && o.state === 'dying') c.st = 0;
    c.nx = o.x; c.ny = o.y;
    const keepXY = c.alive && o.alive && Math.hypot(o.x - c.x, o.y - c.y) < 200;
    Object.assign(c, o, keepXY ? { x: c.x, y: c.y } : {});
    c.seed = c.seed || o.id;
  }
}
// у гостя: плавно подтягиваем к последним координатам хоста
export function smoothColossi(list, dt) {
  for (const c of list) if (c.nx !== undefined) { const k = 1 - Math.exp(-10 * dt); c.x += (c.nx - c.x) * k; c.y += (c.ny - c.y) * k; c.st += dt; if (c.hitT > 0) c.hitT -= dt; }
}
