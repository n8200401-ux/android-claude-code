// Стриж: два троса, пар, физика полёта.
import { CFG } from './config.js';
import { raycast } from './world.js';

const SIDES = ['L', 'R'];

function newHook() {
  return { state: 'idle', ox: 0, oy: 0, dirx: 0, diry: 0, travel: 0, dist: 0, hit: false,
    tx: 0, ty: 0, len: 0, held: 0, reel: 0, timer: 0 };
}

export function createPlayer(x, y) {
  return { x, y, vx: 0, vy: 0, grounded: false, facing: 1,
    steam: CFG.steam.max, boostCd: 0, hooks: { L: newHook(), R: newHook() } };
}

export function resetPlayer(p, x, y) {
  Object.assign(p, createPlayer(x, y));
}

// Выстрелить тросом в сторону точки мира (wx, wy)
export function fireHook(p, world, side, wx, wy, events) {
  const H = CFG.hook;
  let dx = wx - p.x, dy = wy - p.y;
  const d = Math.hypot(dx, dy) || 1;
  dx /= d; dy /= d;

  // Автодоводка: пробуем соседние углы. Ближе к точке касания — лучше,
  // а зацепка вплотную (стена у самого носа) — хуже: с неё никуда не улетишь.
  let hit = null, bestScore = Infinity;
  for (const deg of H.assist) {
    const a = (deg * Math.PI) / 180, c = Math.cos(a), s = Math.sin(a);
    const rx = dx * c - dy * s, ry = dx * s + dy * c;
    let h = raycast(world, p.x, p.y, rx, ry, H.maxLen);
    // Мачта крана решётчатая: если целились дальше неё, трос проходит насквозь
    if (h && h.rect.kind === 'mast' && h.t < d - 80) h = raycast(world, p.x, p.y, rx, ry, H.maxLen, 'mast') || h;
    if (!h) continue;
    const score = Math.abs(deg) + (h.t < H.closeHit ? 100 : 0);
    if (score < bestScore) { bestScore = score; hit = h; hit.dx = rx; hit.dy = ry; }
  }
  if (hit) {
    dx = hit.dx; dy = hit.dy;
    // Попали в стену вплотную: крюк цепляется за выступ выше по фасаду — так можно взбираться
    if (hit.nx !== 0 && hit.t < H.closeHit && dy < 0.3) {
      hit.y = Math.max(hit.rect.y + 2, hit.y - H.climb);
      hit.t = Math.hypot(hit.x - p.x, hit.y - p.y);
      dx = (hit.x - p.x) / hit.t; dy = (hit.y - p.y) / hit.t;
    }
  }

  Object.assign(p.hooks[side], {
    state: 'flying', ox: p.x, oy: p.y, dirx: dx, diry: dy, travel: 0, hit: !!hit,
    dist: hit ? hit.t : H.maxLen,
    tx: hit ? hit.x : p.x + dx * H.maxLen,
    ty: hit ? hit.y : p.y + dy * H.maxLen,
    held: 0,
  });
  events.push({ type: 'fire', side });
}

export function releaseHook(p, side) {
  const h = p.hooks[side];
  if (h.state === 'attached') {
    p.vx *= CFG.hook.releaseBoost;
    p.vy *= CFG.hook.releaseBoost;
  }
  if (h.state === 'attached' || h.state === 'flying') h.state = 'idle';
}

// Рывок паром: к точкам крепления, а без тросов — по ходу движения
export function boost(p, events) {
  const S = CFG.steam;
  if (p.boostCd > 0) return;
  if (p.steam < S.cost) { events.push({ type: 'empty' }); return; }

  let dx = 0, dy = 0;
  for (const side of SIDES) {
    const h = p.hooks[side];
    if (h.state !== 'attached') continue;
    const ax = h.tx - p.x, ay = h.ty - p.y, d = Math.hypot(ax, ay) || 1;
    dx += ax / d; dy += ay / d;
  }
  if (!dx && !dy) {
    const s = Math.hypot(p.vx, p.vy);
    if (s > 150) { dx = p.vx / s; dy = p.vy / s; } else { dx = 0.35 * p.facing; dy = -1; }
  }
  if (p.grounded && dy > -0.3) dy -= 0.7;
  const n = Math.hypot(dx, dy) || 1;
  dx /= n; dy /= n;

  p.vx += dx * S.impulse;
  p.vy += dy * S.impulse;
  p.steam -= S.cost;
  p.boostCd = S.cooldown;
  events.push({ type: 'boost', dx, dy });
}

export function stepPlayer(p, rects, dt, events) {
  const H = CFG.hook;

  // Полёт гарпунов
  for (const side of SIDES) {
    const h = p.hooks[side];
    if (h.state === 'flying') {
      h.travel += H.flySpeed * dt;
      if (h.travel >= h.dist) {
        if (h.hit) {
          h.state = 'attached';
          h.len = Math.max(H.minLen, Math.hypot(p.x - h.tx, p.y - h.ty));
          h.held = 0;
          events.push({ type: 'attach', side, x: h.tx, y: h.ty });
        } else {
          h.state = 'miss';
          h.timer = 0.15;
          events.push({ type: 'miss' });
        }
      }
    } else if (h.state === 'miss') {
      h.timer -= dt;
      if (h.timer <= 0) h.state = 'idle';
    }
  }

  p.boostCd = Math.max(0, p.boostCd - dt);
  p.steam = Math.min(CFG.steam.max, p.steam + CFG.steam.regen * dt);

  // Гравитация и сопротивление воздуха
  p.vy += CFG.gravity * dt;
  if (!p.grounded) {
    const k = 1 - CFG.airDrag * dt;
    p.vx *= k; p.vy *= k;
  }

  // Подтягивание: трос всё время укорачивается, пока палец держит
  const attached = [];
  for (const side of SIDES) {
    const h = p.hooks[side];
    if (h.state !== 'attached') continue;
    h.held += dt;
    h.reel = Math.min(H.reelMax, H.reelStart + H.reelAccel * h.held);
    const d = Math.hypot(p.x - h.tx, p.y - h.ty);
    h.len = Math.max(H.minLen, Math.min(h.len, d) - h.reel * dt);
    attached.push(h);
  }

  p.x += p.vx * dt;
  p.y += p.vy * dt;

  // Трос не даёт улететь дальше своей длины, а подтягивание добавляет скорость к точке крепления
  for (let it = 0; it < 2; it++) {
    for (const h of attached) {
      const dx = p.x - h.tx, dy = p.y - h.ty, d = Math.hypot(dx, dy);
      if (d <= h.len || d < 0.001) continue;
      const nx = dx / d, ny = dy / d;
      p.x = h.tx + nx * h.len;
      p.y = h.ty + ny * h.len;
      const vr = p.vx * nx + p.vy * ny;
      const target = h.len > H.minLen + 1 ? -h.reel * H.pull : 0;
      if (vr > target) { p.vx += nx * (target - vr); p.vy += ny * (target - vr); }
    }
  }

  // Столкновения с миром
  p.grounded = false;
  const r0 = CFG.radius;
  for (const r of rects) {
    if (p.x + r0 < r.x || p.x - r0 > r.x + r.w || p.y + r0 < r.y || p.y - r0 > r.y + r.h) continue;
    const cx = Math.max(r.x, Math.min(p.x, r.x + r.w));
    const cy = Math.max(r.y, Math.min(p.y, r.y + r.h));
    const dx = p.x - cx, dy = p.y - cy, d = Math.hypot(dx, dy);
    let nx, ny, pen;
    if (d > 0.0001) {
      if (d >= r0) continue;
      nx = dx / d; ny = dy / d; pen = r0 - d;
    } else {
      // центр внутри объекта: выталкиваем по кратчайшему пути
      const l = p.x - r.x, rr = r.x + r.w - p.x, t = p.y - r.y, b = r.y + r.h - p.y;
      const m = Math.min(l, rr, t, b);
      if (m === t) { nx = 0; ny = -1; pen = t + r0; }
      else if (m === b) { nx = 0; ny = 1; pen = b + r0; }
      else if (m === l) { nx = -1; ny = 0; pen = l + r0; }
      else { nx = 1; ny = 0; pen = rr + r0; }
    }
    p.x += nx * pen;
    p.y += ny * pen;
    const vn = p.vx * nx + p.vy * ny;
    if (vn < 0) {
      if (-vn > 1000) events.push({ type: 'impact', speed: -vn, x: p.x, y: p.y });
      p.vx -= nx * vn;
      p.vy -= ny * vn;
    }
    if (ny < -0.7) p.grounded = true;
  }
  if (p.grounded && attached.length === 0) p.vx *= Math.max(0, 1 - CFG.groundFriction * dt);

  // Ограничение скорости
  const s = Math.hypot(p.vx, p.vy);
  if (s > CFG.maxSpeed) { p.vx *= CFG.maxSpeed / s; p.vy *= CFG.maxSpeed / s; }
  if (Math.abs(p.vx) > 30) p.facing = Math.sign(p.vx);
}
