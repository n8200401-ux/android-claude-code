// Герой: ходьба, рывок паром, крюк (подлёт к зацепке и бросок в воздух), полёт, удар.
import { CFG } from './config.js';
import { resolve } from './world.js';

const R = 7; // радиус тела для столкновений

export function createPlayer(world) {
  return {
    x: world.start.x, y: world.start.y, z: 0,
    vx: 0, vy: 0, vz: 0,
    mode: 'ground',          // ground | dash | zip | air
    face: { x: 0, y: 1 },    // куда смотрит
    dir: 'down', flip: false, walkT: 0,
    steam: CFG.steam.max, hp: 3,
    attackT: 0, attackCd: 0, attackSide: 1,
    dashT: 0,
    hook: null,              // { a, t, dur, sx, sy, sz, shoot }
    lastAnchor: null, lastAnchorT: 0,
    target: null,            // зацепка, на которую сейчас наведён крюк
    airTime: 0,
  };
}

// Ищет лучшую зацепку в секторе перед героем.
export function findTarget(world, p, dx, dy) {
  const cone = Math.cos((CFG.hookCone * Math.PI) / 180);
  let best = null, bestScore = Infinity;
  for (const a of world.anchors) {
    if (a === p.lastAnchor && p.lastAnchorT > 0) continue;
    const ax = a.x - p.x, ay = a.y - p.y, d = Math.hypot(ax, ay);
    if (d > CFG.hookRange || d < CFG.hookMinDist * (a.h > p.z + 20 ? 0.3 : 1)) continue;
    if (a.h < p.z - 10) continue; // ниже нас — не тянет вверх
    const dot = (ax * dx + ay * dy) / (d || 1);
    if (dot < cone) continue;
    // ближе и точнее по направлению — лучше; высокие зацепки чуть в приоритете
    const score = d * (1.6 - dot) - Math.min(a.h, 150) * 0.25;
    if (score < bestScore) { bestScore = score; best = a; }
  }
  return best;
}

export function updatePlayer(p, input, world, dt, fx) {
  const mv = input.move, mag = Math.hypot(mv.x, mv.y);
  const nx = mag > 0.05 ? mv.x / mag : 0, ny = mag > 0.05 ? mv.y / mag : 0;
  if (mag > 0.2) { p.face.x = nx; p.face.y = ny; }
  if (p.lastAnchorT > 0) p.lastAnchorT -= dt;
  if (p.attackCd > 0) p.attackCd -= dt;
  if (p.attackT > 0) p.attackT -= dt;
  if (p.mode === 'ground' || p.mode === 'dash') p.steam = Math.min(CFG.steam.max, p.steam + CFG.steam.regen * dt);
  else p.steam = Math.min(CFG.steam.max, p.steam + CFG.steam.regen * 0.35 * dt);

  p.target = p.mode === 'zip' ? null : findTarget(world, p, p.face.x, p.face.y);

  // ----- кнопки -----
  if (input.take('hook')) {
    if (p.mode === 'zip') release(p, fx);
    else if (p.target) startZip(p, p.target, fx);
    else fx.sound('miss');
  }
  if (input.take('steam')) {
    if (p.steam < (p.mode === 'air' ? CFG.steam.air : CFG.steam.dash)) fx.sound('empty'), fx.event('noSteam');
    else if (p.mode === 'ground') {
      p.steam -= CFG.steam.dash; p.mode = 'dash'; p.dashT = CFG.dashTime;
      p.vx = p.face.x * CFG.dashSpeed; p.vy = p.face.y * CFG.dashSpeed;
      fx.sound('steam'); fx.puff(p.x, p.y, 6, 6);
    } else if (p.mode === 'air' || p.mode === 'zip') {
      if (p.mode === 'zip') release(p, fx);
      p.steam -= CFG.steam.air;
      p.vx = p.vx * 0.4 + p.face.x * 360; p.vy = p.vy * 0.4 + p.face.y * 360; p.vz = Math.max(p.vz, 0) + 190;
      fx.sound('steam'); fx.puff(p.x, p.y, 8, p.z + 14);
    }
  }
  if (input.take('attack') && p.attackCd <= 0) {
    p.attackT = CFG.attack.time; p.attackCd = CFG.attack.cd; p.attackSide *= -1;
    fx.sound('slash'); fx.slash(p);
  }

  // ----- движение -----
  if (p.mode === 'ground') {
    const sp = mag > 0.85 ? CFG.run : CFG.walk * Math.min(1, mag * 1.3);
    const k = Math.min(1, CFG.accel * dt);
    p.vx += (nx * sp - p.vx) * k; p.vy += (ny * sp - p.vy) * k;
    p.x += p.vx * dt; p.y += p.vy * dt;
    resolve(world, p, R);
    const s = Math.hypot(p.vx, p.vy);
    if (s > 10) { const prev = p.walkT; p.walkT += dt * s / 9; if (Math.floor(prev / 2) !== Math.floor(p.walkT / 2)) fx.sound('step'); } else p.walkT = 0;
  } else if (p.mode === 'dash') {
    p.dashT -= dt;
    p.x += p.vx * dt; p.y += p.vy * dt;
    resolve(world, p, R);
    if (Math.random() < 0.6) fx.puff(p.x, p.y, 1, 4);
    if (p.dashT <= 0) { p.mode = 'ground'; p.vx *= 0.4; p.vy *= 0.4; }
  } else if (p.mode === 'zip') {
    const h = p.hook;
    h.t += dt;
    if (h.t < h.shoot) { /* гарпун летит, герой ещё на месте */ }
    else {
      const k = Math.min(1, (h.t - h.shoot) / h.dur), e = k * k * (3 - 2 * k);
      const px = p.x, py = p.y;
      p.x = h.sx + (h.a.x - h.sx) * e;
      p.y = h.sy + (h.ay - h.sy) * e;
      p.z = h.sz + (h.a.h * 0.85 - h.sz) * e;
      p.vx = (p.x - px) / dt; p.vy = (p.y - py) / dt;
      if (k >= 0.92) release(p, fx);
    }
  } else if (p.mode === 'air') {
    p.airTime += dt;
    p.vx += nx * CFG.airSteer * dt * (mag > 0.1 ? 1 : 0);
    p.vy += ny * CFG.airSteer * dt * (mag > 0.1 ? 1 : 0);
    const s = Math.hypot(p.vx, p.vy), cap = CFG.hookSpeed;
    if (s > cap) { p.vx *= cap / s; p.vy *= cap / s; }
    p.x += p.vx * dt; p.y += p.vy * dt;
    p.vz -= CFG.gravity * dt; p.z += p.vz * dt;
    p.x = Math.max(R, Math.min(world.W - R, p.x));
    p.y = Math.max(world.colliders[0].h + R, Math.min(world.H - R, p.y));
    if (p.z <= 0) {
      const impact = -p.vz;
      p.z = 0; p.vz = 0; p.mode = 'ground'; p.vx *= 0.5; p.vy *= 0.5;
      resolve(world, p, R);
      fx.sound('land', Math.min(1, impact / 700)); fx.puff(p.x, p.y, 5, 2);
    }
  }

  // поворот спрайта
  const fxv = p.face.x, fyv = p.face.y;
  if (Math.abs(fxv) > Math.abs(fyv) * 1.1) { p.dir = 'side'; p.flip = fxv < 0; }
  else { p.dir = fyv < 0 ? 'up' : 'down'; p.flip = false; }
}

function startZip(p, a, fx) {
  const sz = p.z;
  // точка «под» зацепкой; для стены и фасадов — чуть перед ней, чтобы не влететь внутрь
  const ay = a.kind === 'wall' || a.kind === 'eave' || a.kind === 'spire' ? a.y + 8 : a.y;
  const dist = Math.hypot(a.x - p.x, ay - p.y, a.h * 0.85 - sz);
  p.hook = { a, ay, t: 0, shoot: CFG.hookShoot, dur: Math.max(0.12, dist / CFG.hookSpeed), sx: p.x, sy: p.y, sz };
  p.mode = 'zip'; p.vz = 0; p.airTime = 0;
  p.lastAnchor = a; p.lastAnchorT = 0.5;
  fx.sound('fire'); setTimeout(() => fx.sound('attach'), CFG.hookShoot * 1000);
  fx.event('hook', a);
}

function release(p, fx) {
  const h = p.hook;
  let dx = h.a.x - h.sx, dy = h.ay - h.sy;
  const d = Math.hypot(dx, dy) || 1;
  dx /= d; dy /= d;
  // у стены нельзя улететь на север: разворачиваем вдоль
  if (h.a.kind === 'wall' && dy < 0) dy = 0.25;
  const sp = CFG.hookSpeed * 0.75;
  p.vx = dx * sp; p.vy = dy * sp; p.vz = CFG.flingUp;
  p.mode = 'air'; p.hook = null; p.lastAnchorT = 0.35;
  fx.puff(p.x, p.y, 3, p.z + 10);
}

export const PLAYER_R = R;
