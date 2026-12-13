// Герой: ходьба по земле и крышам, лазание (кнопка «Лезть»), плавание, рывок паром,
// крюк (подлёт к зацепке и бросок), полёт, комбо клинками, урон и возрождение.
// Пар в баллоне сам не восстанавливается: меняй баллон на запасной или пополняй на складе.
import { CFG } from './config.js';
import { resolve, floorAt, climbTarget } from './world.js';
import { WEAPON, initGear, nextWeapon } from './gear.js';

const R = 7; // радиус тела для столкновений

export function createPlayer(world, save) {
  const s = save || {};
  const p = {
    x: world.start.x, y: world.start.y, z: 0,
    vx: 0, vy: 0, vz: 0,
    mode: 'ground',          // ground | dash | zip | air | climb | dead
    face: { x: 0, y: 1 },
    dir: 'down', flip: false, walkT: 0, swim: false,
    reloadT: 0, pumpT: 0,
    atk: null, atkAnim: null, comboStep: -1, comboT: 0, queued: false,
    inv: 0, sinceHurt: 99, regenT: 0, deadT: 0,
    dashT: 0, hook: null, climb: null,
    lastAnchor: null, lastAnchorT: 0, target: null, airTime: 0,
  };
  initGear(p, s);
  return p;
}

// Лучшая зацепка в секторе перед героем (статичные из сетки + движущиеся: Колоссы)
export function findTarget(world, p, dx, dy, extra) {
  const cone = Math.cos((CFG.hookCone * Math.PI) / 180), range = p.hookRange;
  let best = null, bestScore = Infinity;
  const test = (a) => {
    if (a === p.lastAnchor && p.lastAnchorT > 0) return;
    const ax = a.x - p.x, ay = a.y - p.y, d = Math.hypot(ax, ay);
    if (d > range || d < CFG.hookMinDist * (a.h > p.z + 20 ? 0.3 : 1)) return;
    if (a.h < p.z - 10) return;
    const dot = (ax * dx + ay * dy) / (d || 1);
    if (dot < cone) return;
    const score = d * (1.6 - dot) - Math.min(a.h, 150) * 0.25 - (a.kind === 'colossus' ? 120 : 0);
    if (score < bestScore) { bestScore = score; best = a; }
  };
  for (const a of world.anchorsG.query(p.x - range, p.y - range, p.x + range, p.y + range)) test(a);
  if (extra) for (const a of extra) test(a);
  return best;
}

export function updatePlayer(p, input, world, dt, fx, extraAnchors) {
  if (p.mode === 'dead') { p.deadT += dt; for (const k of ['hook', 'steam', 'attack', 'climb', 'reload', 'swap']) input.take(k); return; }
  const mv = input.move, mag = Math.hypot(mv.x, mv.y);
  const nx = mag > 0.05 ? mv.x / mag : 0, ny = mag > 0.05 ? mv.y / mag : 0;
  if (mag > 0.2 && !(p.atk && p.mode === 'ground')) { p.face.x = nx; p.face.y = ny; }
  if (p.lastAnchorT > 0) p.lastAnchorT -= dt;
  if (p.inv > 0) p.inv -= dt;
  if (p.comboT > 0) p.comboT -= dt;
  const grounded = p.mode === 'ground' || p.mode === 'dash';
  // замена баллона: руки заняты, пока не защёлкнется новый
  if (input.take('reload')) startReload(p, fx);
  if (p.reloadT > 0) {
    p.reloadT -= dt;
    for (const k of ['hook', 'steam', 'attack']) input.take(k);
    if (p.reloadT <= 0) { p.reloadT = 0; p.steam = p.steamMax; fx.sound('reload'); fx.event('reloaded'); }
  }
  // насос на базе: стоишь и качаешь
  if (p.pumpT > 0) {
    p.pumpT -= dt; p.vx = p.vy = 0;
    for (const k of ['hook', 'steam', 'attack', 'climb']) input.take(k);
    if (p.pumpT <= 0) { p.pumpT = 0; p.steam = p.steamMax; p.spares = p.maxSpares; p.reloadT = 0; fx.sound('refill'); fx.event('pumped'); }
  }
  // сам лечишься медленно и только до небольшого запаса; дальше — еда в трактире
  p.sinceHurt += dt;
  // заживление: само — до части здоровья; после отвара травницы — быстро и до конца
  const herb = p.buff && p.buff.herb > 0, cap = herb ? 1 : p.regenCap;
  if ((herb || p.sinceHurt > 8) && p.hp < p.maxHp * cap) p.hp = Math.min(p.maxHp * cap, p.hp + CFG.regenRate * (herb ? 4 : 1) * dt);
  // оружие: пауза между выстрелами и перезарядка
  if (p.cd > 0) p.cd -= dt;
  if (p.gunT > 0) { p.gunT -= dt; if (p.gunT <= 0) { p.gunT = 0; p.ammo[p.weapon] = WEAPON[p.weapon].mag; fx.sound('reload'); } }
  if (p.shotT > 0) p.shotT -= dt;
  if (input.take('swap') && p.mode !== 'zip') { const w = nextWeapon(p); fx.event('weapon', w); }

  p.target = p.mode === 'zip' || p.mode === 'climb' ? null : findTarget(world, p, p.face.x, p.face.y, extraAnchors);

  // ----- кнопки -----
  if (input.take('climb')) {
    // зацепиться за стену, дом, дерево или скалу перед собой (можно и в прыжке)
    const t = (p.mode === 'ground' || p.mode === 'dash' || p.mode === 'air') && !p.swim && !p.pumpT ? climbTarget(world, p, p.face.x, p.face.y, p.mode === 'air' ? 40 : 34) : null;
    if (t) startClimb(p, t, fx); else { fx.sound('miss'); fx.event('noClimb'); }
  }
  if (input.take('hook')) {
    if (p.mode === 'zip') release(p, fx);
    else if (p.target && p.steam < CFG.steam.hook * p.steamMul) { fx.sound('empty'); fx.event('noSteam'); }
    else if (p.target) { if (p.atk && p.mode !== 'air') p.atk = null; p.steam -= CFG.steam.hook * p.steamMul; startZip(p, p.target, fx); }
    else fx.sound('miss');
  }
  if (input.take('steam')) {
    const cost = (grounded ? CFG.steam.dash : CFG.steam.air) * p.steamMul;
    if (p.steam < cost) { fx.sound('empty'); fx.event('noSteam'); }
    else if (p.mode === 'ground' && !p.swim) {
      p.steam -= cost; p.mode = 'dash'; p.dashT = CFG.dashTime; p.atk = null;
      p.vx = p.face.x * CFG.dashSpeed * p.speedMul * windMul(p); p.vy = p.face.y * CFG.dashSpeed * p.speedMul * windMul(p);
      fx.sound('steam'); fx.puff(p.x, p.y, 6, p.z + 6);
    } else if (p.swim) {
      p.steam -= cost; p.mode = 'air'; p.swim = false; p.vz = 330; p.vx = p.face.x * 200; p.vy = p.face.y * 200;
      fx.sound('steam'); fx.splash(p.x, p.y);
    } else if (p.mode === 'air' || p.mode === 'zip' || p.mode === 'climb') {
      if (p.mode === 'zip') release(p, fx);
      if (p.mode === 'climb') { p.mode = 'air'; p.climb = null; p.face.x *= -1; p.face.y *= -1; }
      p.steam -= cost;
      p.vx = p.vx * 0.4 + p.face.x * 360; p.vy = p.vy * 0.4 + p.face.y * 360; p.vz = Math.max(p.vz, 0) + 200;
      fx.sound('steam'); fx.puff(p.x, p.y, 8, p.z + 14);
    }
  }
  if (input.take('attack')) {
    const w = WEAPON[p.weapon];
    if (p.swim || p.mode === 'climb' || p.mode === 'zip') { /* нельзя */ }
    else if (w.type === 'ranged') fire(p, w, fx);
    else if (p.atk) p.queued = true;
    else startAttack(p, p.mode === 'air' ? 'air' : p.comboT > 0 && p.comboStep < 2 ? p.comboStep + 1 : 0, fx);
  }

  // ----- удар -----
  if (p.atk) {
    const a = p.atk;
    a.t += dt;
    const k = a.t / a.dur;
    if (!a.hit && k >= (a.air ? 0.25 : 0.3)) { a.hit = true; fx.attack(p, a); if (p.mode === 'ground' && !a.air) { p.vx += p.face.x * 140; p.vy += p.face.y * 140; } }
    if (a.air && a.hit && !a.hit2 && k >= 0.6) { a.hit2 = true; fx.attack(p, a); }
    if (k >= 1) {
      p.comboStep = a.air ? -1 : a.step; p.comboT = CFG.comboWindow; p.atk = null;
      if (p.queued && !a.air && a.step < 2 && p.mode !== 'air') startAttack(p, a.step + 1, fx);
      p.queued = false;
    }
  }
  p.atkAnim = p.atk ? { step: p.atk.step, k: Math.min(1, p.atk.t / p.atk.dur), air: p.atk.air } : null;

  // ----- движение -----
  if (p.mode === 'ground') {
    let sp = (p.swim ? CFG.swim * Math.min(1, mag * 1.3) : mag > 0.85 ? CFG.run : CFG.walk * Math.min(1, mag * 1.3)) * p.speedMul * windMul(p);
    if (p.atk) sp *= 0.3;
    if (p.reloadT > 0) sp *= 0.55;
    const kk = Math.min(1, CFG.accel * dt);
    p.vx += (nx * sp - p.vx) * kk; p.vy += (ny * sp - p.vy) * kk;
    p.x += p.vx * dt; p.y += p.vy * dt;
    p.bump = null;
    resolve(world, p, R);
    if (parkour(p, world, nx, ny, mag, dt, fx)) return turn(p);
    settle(p, world, fx);
    const s = Math.hypot(p.vx, p.vy);
    if (s > 10) { const prev = p.walkT; p.walkT += dt * s / 9; if (Math.floor(prev / 2) !== Math.floor(p.walkT / 2)) fx.sound(p.swim ? 'paddle' : 'step'); } else p.walkT = 0;
  } else if (p.mode === 'dash') {
    p.dashT -= dt;
    p.x += p.vx * dt; p.y += p.vy * dt;
    p.bump = null;
    resolve(world, p, R);
    if (parkour(p, world, p.vx / (CFG.dashSpeed * p.speedMul * windMul(p)), p.vy / (CFG.dashSpeed * p.speedMul * windMul(p)), 1, dt, fx)) return turn(p);
    if (Math.random() < 0.6) fx.puff(p.x, p.y, 1, p.z + 4);
    if (p.dashT <= 0) { p.mode = 'ground'; p.vx *= 0.4; p.vy *= 0.4; }
    else settle(p, world, fx);
  } else if (p.mode === 'zip') {
    const h = p.hook;
    h.t += dt;
    if (h.t >= h.shoot) {
      const k = Math.min(1, (h.t - h.shoot) / h.dur), e = k * k * (3 - 2 * k);
      const px = p.x, py = p.y, ay = h.a.kind === 'colossus' ? h.a.y + 6 : h.ay;
      p.x = h.sx + (h.a.x - h.sx) * e;
      p.y = h.sy + (ay - h.sy) * e;
      p.z = h.sz + (h.a.h + 6 - h.sz) * e;
      p.vx = (p.x - px) / dt; p.vy = (p.y - py) / dt;
      if (k >= 0.92) release(p, fx);
    }
  } else if (p.mode === 'air') {
    p.airTime += dt;
    if (mag > 0.1) { p.vx += nx * CFG.airSteer * dt; p.vy += ny * CFG.airSteer * dt; }
    const s = Math.hypot(p.vx, p.vy), cap = CFG.hookSpeed;
    if (s > cap) { p.vx *= cap / s; p.vy *= cap / s; }
    const oz = p.z;
    p.x += p.vx * dt; p.y += p.vy * dt;
    p.vz -= CFG.gravity * dt; p.z += p.vz * dt;
    resolve(world, p, R);
    const f = floorAt(world, p.x, p.y, Math.max(oz, p.z));
    if (p.z <= f) {
      const impact = -p.vz;
      p.z = f; p.vz = 0; p.mode = 'ground'; p.vx *= 0.5; p.vy *= 0.5; p.airTime = 0;
      p.swim = f <= 0 && world.waterAt(p.x, p.y);
      if (p.swim) fx.splash(p.x, p.y); else { fx.sound('land', Math.min(1, impact / 700)); fx.puff(p.x, p.y, 5, p.z + 2); }
      if (p.atk && p.atk.air) p.atk = null;
    }
  } else if (p.mode === 'climb') {
    const c = p.climb;
    c.t += dt;
    p.z = Math.min(c.h, c.sz + CFG.climbSpeed * p.climbMul * c.t);
    if (p.z >= c.h) {
      const k = Math.min(1, (c.t - c.dur) / 0.15);
      p.x = c.sx + (c.tx - c.sx) * k; p.y = c.sy + (c.ty - c.sy) * k;
      if (k >= 1) { p.mode = 'ground'; p.climb = null; p.z = c.h; fx.event('climbed', c); }
    }
    if (Math.floor(c.t * 6) !== Math.floor((c.t - dt) * 6)) fx.sound('climb');
  }

  turn(p);
}

// поворот спрайта
function turn(p) {
  const fxv = p.face.x, fyv = p.face.y;
  if (p.mode === 'climb') { p.dir = 'up'; p.flip = false; }
  else if (Math.abs(fxv) > Math.abs(fyv) * 1.1) { p.dir = 'side'; p.flip = fxv < 0; }
  else { p.dir = fyv < 0 ? 'up' : 'down'; p.flip = false; }
}

// Паркур наверху: на стене или крыше невысокий уступ (башня, конёк) перепрыгиваем сами,
// чтобы не застревать. На земле сами никуда не лезем — для этого кнопка «Лезть».
function parkour(p, world, nx, ny, mag, dt, fx) {
  const b = p.bump;
  if (!b || p.swim || p.z < 20 || mag < 0.35 || (b.t === 'circle' && b.r < 12)) { p.pushT = 0; return false; }
  // упираемся ли в препятствие лицом
  let cx, cy;
  if (b.t === 'circle') { cx = b.x; cy = b.y; } else { cx = Math.max(b.x, Math.min(p.x, b.x + b.w)); cy = Math.max(b.y, Math.min(p.y, b.y + b.d)); }
  const dx = cx - p.x, dy = cy - p.y, d = Math.hypot(dx, dy) || 1;
  if ((dx * nx + dy * ny) / d < 0.45) { p.pushT = 0; return false; }
  const dh = b.h - p.z;
  if (dh <= 64 && !(b.z0 && p.z + 30 < b.z0)) {
    p.mode = 'air'; p.atk = null; p.pushT = 0;
    p.vz = Math.sqrt(2 * CFG.gravity * (dh + 16));
    const sp = Math.max(130, Math.hypot(p.vx, p.vy));
    p.vx = nx * sp; p.vy = ny * sp;
    fx.sound('climb'); fx.puff(p.x, p.y, 3, p.z + 2);
    return true;
  }
  return false;
}

// Опора под ногами: шаг вверх на ступеньку или падение с края (на бегу — прыжок)
function settle(p, world, fx) {
  const f = floorAt(world, p.x, p.y, p.z);
  if (f > p.z) p.z = f;
  else if (f < p.z - 1) {
    p.mode = 'air'; p.atk = null;
    p.vz = p.z > 30 && Math.hypot(p.vx, p.vy) > 140 ? 230 : 0;
    if (p.vz) { const s = Math.hypot(p.vx, p.vy); p.vx *= 210 / s; p.vy *= 210 / s; }
    return;
  }
  const was = p.swim;
  p.swim = p.z <= 0 && world.waterAt(p.x, p.y);
  if (p.swim && !was) fx.splash(p.x, p.y);
  if (p.swim) p.atk = null;
}

function startAttack(p, step, fx) {
  const air = step === 'air', w = WEAPON[p.weapon];
  const spec = air ? w.air : w.combo[step];
  p.atk = { step: air ? 2 : step, air, t: 0, dur: spec.dur, r: spec.r, arc: air ? 7 : spec.arc, dmg: spec.dmg, w, hit: false };
  p.queued = false;
  fx.sound(step === 2 || air ? 'spin' : 'slash');
  if (air) p.vz = Math.max(p.vz, 60);
}

// Выстрел: снаряды создаёт игра (fx.shoot), здесь — заряды, отдача, перезарядка
function fire(p, w, fx) {
  if (p.gunT > 0 || p.cd > 0) return;
  if (!p.ammo[w.id]) { p.gunT = w.reload * p.reloadMul; return; }
  p.ammo[w.id]--; p.cd = w.cd; p.shotT = 0.18;
  fx.shoot(p, w);
  if (w.recoil && p.mode !== 'air') { p.vx -= p.face.x * w.recoil; p.vy -= p.face.y * w.recoil; }
  else if (w.recoil) { p.vx -= p.face.x * w.recoil * 0.6; p.vy -= p.face.y * w.recoil * 0.6; }
  if (!p.ammo[w.id]) { p.gunT = w.reload * p.reloadMul; fx.sound('unclip'); }
}

export function startPump(p) {
  if (p.mode !== 'ground' || p.pumpT > 0) return false;
  p.pumpT = 2.2; p.atk = null; p.vx = p.vy = 0;
  return true;
}

export function startReload(p, fx) {
  if (p.reloadT > 0 || p.mode === 'dead' || p.mode === 'zip') return false;
  if (p.spares <= 0) { fx.sound('empty'); fx.event('noSpares'); return false; }
  if (p.steam >= p.steamMax - 0.5) return false;
  p.spares--; p.steam = 0; p.reloadT = CFG.steam.reload; p.atk = null;
  fx.sound('unclip'); fx.event('reload');
  return true;
}

export function startClimb(p, tgt, fx) {
  p.mode = 'climb'; p.atk = null; p.vx = p.vy = 0; p.vz = 0; p.swim = false;
  p.climb = { tx: tgt.x, ty: tgt.y, h: tgt.h, t: 0, sx: p.x, sy: p.y, sz: p.z, dur: (tgt.h - p.z) / (CFG.climbSpeed * p.climbMul) };
  const dx = tgt.x - p.x, dy = tgt.y - p.y, d = Math.hypot(dx, dy) || 1;
  p.face.x = dx / d; p.face.y = dy / d;
  fx.sound('climb');
}

function startZip(p, a, fx) {
  const sz = p.z;
  const ay = a.kind === 'wall' || a.kind === 'eave' || a.kind === 'spire' || a.kind === 'tower' ? a.y + 8 : a.y;
  const dist = Math.hypot(a.x - p.x, ay - p.y, a.h - sz);
  p.hook = { a, ay, t: 0, shoot: CFG.hookShoot, dur: Math.max(0.12, dist / (CFG.hookSpeed * p.hookMul)), sx: p.x, sy: p.y, sz };
  p.mode = 'zip'; p.vz = 0; p.airTime = 0; p.swim = false; p.climb = null;
  p.lastAnchor = a; p.lastAnchorT = 0.5;
  fx.sound('fire'); setTimeout(() => fx.sound('attach'), CFG.hookShoot * 1000);
  fx.event('hook', a);
}

function release(p, fx) {
  const h = p.hook;
  let dx = h.a.x - h.sx, dy = h.ay - h.sy;
  const d = Math.hypot(dx, dy) || 1;
  dx /= d; dy /= d;
  const sp = CFG.hookSpeed * (d < 60 ? 0.35 : 0.72);
  p.vx = dx * sp; p.vy = dy * sp; p.vz = CFG.flingUp;
  p.mode = 'air'; p.hook = null; p.lastAnchorT = 0.35;
  fx.puff(p.x, p.y, 3, p.z + 10);
}

export function hurtPlayer(p, dmg, fromX, fromY, fx) {
  if (p.inv > 0 || p.mode === 'dead') return false;
  p.hp = Math.max(0, p.hp - dmg); p.inv = CFG.invuln; p.sinceHurt = 0; p.pumpT = 0;
  const dx = p.x - fromX, dy = p.y - fromY, d = Math.hypot(dx, dy) || 1;
  p.vx = (dx / d) * 320; p.vy = (dy / d) * 320; p.vz = 260;
  if (p.mode !== 'air') p.mode = 'air';
  p.hook = null; p.climb = null; p.atk = null; p.swim = false;
  fx.event('hurt', dmg);
  if (p.hp <= 0) { p.hp = 0; p.mode = 'dead'; p.deadT = 0; fx.event('dead'); }
  return true;
}

export function respawn(p, pt) {
  Object.assign(p, { x: pt.x, y: pt.y, z: 0, vx: 0, vy: 0, vz: 0, mode: 'ground', hp: p.maxHp, steam: p.steamMax, spares: Math.max(p.spares, 1), reloadT: 0, pumpT: 0, inv: 2, hook: null, climb: null, atk: null, swim: false });
}

export const PLAYER_R = R;

// попутный ветер с Ветряной мельницы
function windMul(p) { return p.buff && p.buff.wind > 0 ? 1.2 : 1; }
