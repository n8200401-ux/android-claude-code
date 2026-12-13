// Колоссы: каменные великаны за стенами. Бродят по своим угодьям, замечают героя,
// топчут (круг на земле — успей отбежать) и отмахиваются от тех, кто летает рядом.
// Слабое место — ядро на загривке. Если подрубить ноги, Колосс падает на колено
// и ядро опускается так низко, что до него можно достать с земли.

const rnd = (a, b) => a + Math.random() * (b - a);

export function createColossi(world) {
  return world.colossusZones.map((z, i) => spawn(z, i, world));
}

function spawn(z, id, world) {
  const big = !!z.big;
  const c = {
    id, zone: z, big, alive: true, respawn: 0,
    x: z.x + rnd(-200, 200), y: z.y + rnd(-200, 200), a: rnd(0, 6.28),
    H: big ? 270 : 200, maxHp: big ? 150 : 90, hp: big ? 150 : 90,
    speed: big ? 30 : 38, chaseSpeed: big ? 66 : 80,
    state: 'wander', st: 0, walk: 0, tx: 0, ty: 0, wx: z.x, wy: z.y,
    stompR: big ? 120 : 95, stagger: 0, staggerMax: big ? 80 : 50, hitT: 0, cd: 2, seed: Math.random() * 10, target: null,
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
  return false;
}

// Ядро на загривке: где оно сейчас (стоит сутулясь или упал на колено). Совпадает с рисунком.
export function corePos(c) {
  const kneel = c.state === 'stagger' ? Math.min(1, c.st / 0.4) : 0;
  const hunch = 0.28 + (c.state === 'chase' ? 0.18 : 0) + kneel * 0.75;
  const hipZ = c.H * 0.42 * (1 - 0.55 * kneel), f = Math.sin(hunch) * c.H * 0.35 - c.H * 0.03;
  return { x: c.x + Math.cos(c.a) * f, y: c.y + Math.sin(c.a) * f, z: hipZ + Math.cos(hunch) * c.H * 0.35 + c.H * 0.01 };
}
export function coreZ(c) { return corePos(c).z; }
export function bodyR(c) { return c.H * 0.17; }

// players: [{ x, y, z, id, hidden }]. Возвращает события: stomp, swipe, kill, roar.
export function updateColossi(list, players, world, dt, night) {
  const ev = [];
  for (const c of list) {
    if (!c.alive) {
      if ((c.respawn -= dt) <= 0) Object.assign(c, spawn(c.zone, c.id, world));
      continue;
    }
    c.st += dt; c.cd -= dt;
    if (c.hitT > 0) c.hitT -= dt;
    if (c.stagger > 0 && c.state !== 'stagger') c.stagger = Math.max(0, c.stagger - dt * c.staggerMax * 0.1);
    const sp = night ? 1.25 : 1;
    // ближайший заметный герой
    let tgt = null, td = night ? 620 : 500;
    for (const p of players) {
      if (p.dead || world.inRing(p.x, p.y)) continue;
      const d = Math.hypot(p.x - c.x, p.y - c.y) - (p.z > c.H * 1.3 ? 150 : 0); // высоко на дереве видно хуже
      if (d < td) { td = d; tgt = p; }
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
        if (c.st > 10 || moveTo(c.wx, c.wy, c.speed * sp) < 10) {
          const a = rnd(0, 6.28), r = rnd(0, c.zone.r);
          c.wx = c.zone.x + Math.cos(a) * r; c.wy = c.zone.y + Math.sin(a) * r; c.st = 0;
        }
        if (tgt) { c.state = 'chase'; c.st = 0; c.target = tgt.id; ev.push({ type: 'roar', x: c.x, y: c.y, id: c.id }); }
        break;
      }
      case 'chase': {
        if (!tgt || td > 760) { c.state = 'wander'; c.st = 0; break; }
        const d = Math.hypot(tgt.x - c.x, tgt.y - c.y);
        if (d > 70) moveTo(tgt.x, tgt.y, c.chaseSpeed * sp);
        else c.a = Math.atan2(tgt.y - c.y, tgt.x - c.x);
        if (c.cd <= 0 && d < 150) {
          if (tgt.z > 50 && d < 130) { c.state = 'swipe'; c.st = 0; c.a = Math.atan2(tgt.y - c.y, tgt.x - c.x); }
          else { c.state = 'windup'; c.st = 0; c.tx = tgt.x; c.ty = tgt.y; c.a = Math.atan2(tgt.y - c.y, tgt.x - c.x); }
        }
        break;
      }
      case 'windup':
        if (c.st > 0.9 / sp) { ev.push({ type: 'stomp', x: c.tx, y: c.ty, r: c.stompR, id: c.id, dmg: c.big ? 42 : 28 }); c.state = 'recover'; c.st = 0; }
        break;
      case 'swipe':
        if (c.st > 0.35 && !c.swung) { c.swung = true; ev.push({ type: 'swipe', x: c.x, y: c.y, a: c.a, r: c.H * 0.85, h: c.H * 1.1, id: c.id, dmg: c.big ? 30 : 20 }); }
        if (c.st > 0.75) { c.swung = false; c.state = 'recover'; c.st = 0; }
        break;
      case 'recover':
        if (c.st > 0.8) { c.state = tgt ? 'chase' : 'wander'; c.st = 0; c.cd = rnd(1.1, 2.0); }
        break;
      case 'stagger':
        if (c.st > 3.6) { c.state = 'recover'; c.st = 0; c.stagger = 0; }
        break;
      case 'dying':
        if (c.st > 2) { c.alive = false; c.respawn = 150; }
        break;
    }
  }
  return ev;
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
const KEYS = ['id', 'x', 'y', 'a', 'H', 'hp', 'maxHp', 'state', 'st', 'walk', 'tx', 'ty', 'stompR', 'stagger', 'staggerMax', 'alive', 'big'];
export function snapshot(list) { return list.map((c) => KEYS.map((k) => (typeof c[k] === 'number' ? Math.round(c[k] * 10) / 10 : c[k]))); }
export function applySnapshot(list, snap, world) {
  for (const row of snap) {
    const o = {}; KEYS.forEach((k, i) => (o[k] = row[i]));
    let c = list.find((q) => q.id === o.id);
    if (!c) { c = spawn(world.colossusZones[o.id] || world.colossusZones[0], o.id, world); list.push(c); }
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
