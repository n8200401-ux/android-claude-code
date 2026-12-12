// Мир прототипа: кусок города между Поясом и Подолом, стена Подол,
// за ней склоны с фермами и деревьями. Генерируется из зерна, поэтому каждый раз одинаковый.

export function mulberry32(a) {
  return function () {
    a |= 0; a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function createWorld(seed = 7) {
  const rnd = mulberry32(seed);
  const R = (a, b) => a + rnd() * (b - a);
  const width = 9000;
  const wall = { x: 5000, w: 150, h: 1150 };
  const rects = [];
  const add = (x, y, w, h, kind) => {
    const r = { x, y, w, h, kind, seed: rnd() };
    rects.push(r);
    return r;
  };

  // Земля и невидимые границы мира (y растёт вниз, земля на y = 0)
  add(-2000, 0, width + 4000, 600, 'ground');
  add(-400, -6000, 400, 6000, 'bound');
  add(width, -6000, 400, 6000, 'bound');

  // Город
  let x = 80, prev = null, first = null;
  while (x < wall.x - 260) {
    let w, h, kind = 'building';
    if (rnd() < 0.13) { w = R(46, 70); h = R(780, 1050); kind = 'tower'; }
    else { w = R(110, 260); h = R(170, 640); }
    if (x + w > wall.x - 120) break;
    const b = add(x, -h, w, h, kind);
    if (!first) first = b;
    // Балки и переходы между высокими соседями: удобные зацепки
    if (prev) {
      const gap = b.x - (prev.x + prev.w);
      if (gap > 70 && prev.h > 320 && b.h > 320 && rnd() < 0.5) {
        const y = -Math.min(prev.h, b.h) + R(60, 200);
        add(prev.x + prev.w - 10, y, gap + 20, 20, 'beam');
      }
    }
    prev = b;
    x += w + R(60, 230);
  }

  // Строительные краны: высокие точки крепления над крышами, чтобы было на чём раскачиваться
  const roofAt = (cx) => {
    let top = 0;
    for (const r of rects) if ((r.kind === 'building' || r.kind === 'tower') && cx > r.x && cx < r.x + r.w) top = Math.min(top, r.y);
    return top;
  };
  for (let cx = first.x + first.w + 140; cx < wall.x - 300; cx += R(650, 950)) {
    const base = roofAt(cx);
    const top = Math.min(base - R(420, 620), -R(820, 980));
    add(cx - 11, top, 22, base - top, 'mast');
    add(cx - R(110, 160), top - 18, R(380, 480), 18, 'jib');
  }

  // Стена Подол и строительные леса у неё (за доски можно цепляться)
  add(wall.x, -wall.h, wall.w, wall.h, 'wall');
  for (let y = -wall.h + 300; y < -120; y += 220) add(wall.x - 46, y, 46, 14, 'beam');

  // За стеной: дома, потом фермы и деревья
  x = wall.x + wall.w + R(200, 320);
  while (x < width - 200) {
    const farm = x > wall.x + 1900;
    if (rnd() < (farm ? 0.6 : 0.45)) {
      const cw = R(110, 170), th = R(380, 640);
      const tx = x + cw / 2 - 9;
      add(tx, -th, 18, th, 'trunk');
      add(x, -th - 40, cw, th * 0.45, 'canopy');
      x += cw + R(90, 260);
    } else {
      const w = R(90, 170), h = farm ? R(90, 170) : R(120, 300);
      add(x, -h, w, h, 'house');
      x += w + R(60, 200);
    }
  }

  // Кольца-трасса: от начала города, через верх стены, к полям
  const rings = [];
  const solid = rects.filter((r) => !['ground', 'bound', 'mast', 'jib'].includes(r.kind));
  const cranes = rects.filter((r) => r.kind === 'mast' || r.kind === 'jib');
  for (let rx = 700; rx < width - 500; rx += R(480, 640)) {
    let ry;
    if (Math.abs(rx - (wall.x + wall.w / 2)) < 320) {
      rx = wall.x + wall.w / 2;
      ry = -wall.h - 170;
    } else {
      ry = -R(260, 720);
    }
    // кольцо не должно задевать кран: от мачты отодвигаем вбок, со стрелы — вверх
    for (const r of cranes) {
      if (rx > r.x - 80 && rx < r.x + r.w + 80 && ry > r.y - 80 && ry < r.y + r.h + 80) {
        if (r.kind === 'mast') rx = r.x + r.w + 100;
        else ry = r.y - 100;
      }
    }
    // и не должно быть внутри зданий
    for (const r of solid) {
      if (rx > r.x - 70 && rx < r.x + r.w + 70 && ry > r.y - 90) ry = Math.min(ry, r.y - 130);
    }
    rings.push({ x: rx, y: ry, r: 55 });
  }

  const start = { x: first.x + first.w / 2, y: first.y - 14 };
  return { rects, rings, width, wall, start };
}

// Объекты рядом с точкой: для столкновений. Сквозь решётчатую мачту крана можно пролететь.
export function nearby(world, x, range) {
  return world.rects.filter((r) => r.kind !== 'mast' && r.x < x + range && r.x + r.w > x - range);
}

// Луч из (ox, oy) в направлении (dx, dy) единичной длины. Возвращает ближайшее попадание.
export function raycast(world, ox, oy, dx, dy, maxLen, skip = null) {
  let best = null;
  for (const r of world.rects) {
    if (r.kind === 'bound' || r.kind === skip) continue;
    let tmin = 0, tmax = maxLen, nx = 0, ny = 0;

    if (Math.abs(dx) < 1e-9) {
      if (ox < r.x || ox > r.x + r.w) continue;
    } else {
      let t1 = (r.x - ox) / dx, t2 = (r.x + r.w - ox) / dx, n = -1;
      if (t1 > t2) { const s = t1; t1 = t2; t2 = s; n = 1; }
      if (t1 > tmin) { tmin = t1; nx = n; ny = 0; }
      if (t2 < tmax) tmax = t2;
      if (tmin > tmax) continue;
    }
    if (Math.abs(dy) < 1e-9) {
      if (oy < r.y || oy > r.y + r.h) continue;
    } else {
      let t1 = (r.y - oy) / dy, t2 = (r.y + r.h - oy) / dy, n = -1;
      if (t1 > t2) { const s = t1; t1 = t2; t2 = s; n = 1; }
      if (t1 > tmin) { tmin = t1; nx = 0; ny = n; }
      if (t2 < tmax) tmax = t2;
      if (tmin > tmax) continue;
    }
    if (tmin <= 0) continue; // начало луча внутри объекта
    if (!best || tmin < best.t) best = { t: tmin, x: ox + dx * tmin, y: oy + dy * tmin, nx, ny, rect: r };
  }
  return best;
}
