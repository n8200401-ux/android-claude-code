// Мир: город Подол внутри кольца стен и большая округа снаружи.
// Внутри: улицы, площадь, собор, двор ордена, набережная, за рекой — поля и деревня.
// Снаружи: озеро с островом, река, леса, холмы со скалами, руины, застава ордена,
// кладбище, Круг молчания, пепелище и бродящие Колоссы.
//
// У всего твёрдого есть высота h: можно стоять сверху, если долез или долетел.
import { C, CFG } from './config.js';

export function rng(seed) {
  let s = seed % 2147483647 || 7;
  return () => (s = (s * 16807) % 2147483647) / 2147483647;
}

// ---------- шум для природы ----------
function hash(x, y, s) {
  let h = (x * 374761393 + y * 668265263 + s * 982451653) | 0;
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  return ((h ^ (h >>> 16)) >>> 0) / 4294967295;
}
function vnoise(x, y, s) {
  const xi = Math.floor(x), yi = Math.floor(y), xf = x - xi, yf = y - yi;
  const u = xf * xf * (3 - 2 * xf), v = yf * yf * (3 - 2 * yf);
  const a = hash(xi, yi, s), b = hash(xi + 1, yi, s), c = hash(xi, yi + 1, s), d = hash(xi + 1, yi + 1, s);
  return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
}
export function fbm(x, y, s) { return vnoise(x, y, s) * 0.6 + vnoise(x * 2.1, y * 2.1, s + 7) * 0.3 + vnoise(x * 4.3, y * 4.3, s + 13) * 0.1; }

export const W = 8000, H = 6400;
export const RING = { x0: 2600, y0: 1800, x1: 5400, y1: 4400, t: 80, h: 240 };
const OX = 2800, OY = 1760; // сдвиг старой схемы города
export const SQUARE = { x: 940 + OX, y: 440 + OY, w: 520, h: 420 };
export const RIVER = { hw: 60, y: 3020 };
export const TOWER_H = 300;  // на 60 выше стены: с хода стены запрыгиваешь сам
export const GATE_Z0 = 132; // высота прохода под аркой ворот
export const GATES = { n: { x: 3950, w: 100 }, s: { x: 3950, w: 100 }, w: { y: 2360, w: 100 }, e: { y: 2360, w: 100 } };

// ---------- пространственная сетка ----------
function makeGrid(cell) {
  const cols = Math.ceil(W / cell) + 2, rows = Math.ceil(H / cell) + 2;
  const cells = Array.from({ length: cols * rows }, () => []);
  const cx = (x) => Math.max(0, Math.min(cols - 1, Math.floor(x / cell) + 1));
  const cy = (y) => Math.max(0, Math.min(rows - 1, Math.floor(y / cell) + 1));
  let stamp = 1;
  return {
    add(o, x0, y0, x1, y1) { for (let j = cy(y0); j <= cy(y1); j++) for (let i = cx(x0); i <= cx(x1); i++) cells[j * cols + i].push(o); },
    query(x0, y0, x1, y1, out = []) {
      stamp++;
      for (let j = cy(y0); j <= cy(y1); j++) for (let i = cx(x0); i <= cx(x1); i++) for (const o of cells[j * cols + i]) if (o._q !== stamp) { o._q = stamp; out.push(o); }
      return out;
    },
  };
}

function distSeg(px, py, ax, ay, bx, by) {
  const dx = bx - ax, dy = by - ay, l = dx * dx + dy * dy;
  let t = l ? ((px - ax) * dx + (py - ay) * dy) / l : 0;
  t = Math.max(0, Math.min(1, t));
  return Math.hypot(px - ax - dx * t, py - ay - dy * t);
}
export function distPoly(px, py, pts) {
  let d = Infinity;
  for (let i = 1; i < pts.length; i++) d = Math.min(d, distSeg(px, py, pts[i - 1][0], pts[i - 1][1], pts[i][0], pts[i][1]));
  return d;
}

export function treeH(o) { return o.type === 'pine' ? [110, 130, 150][o.s || 0] : o.type === 'dead' ? 78 : o.type === 'birch' ? Math.round(70 + 1.6 * (o.r || 24)) : Math.round(62 + 1.7 * (o.r || 24)); }

export function createWorld(seed = 3) {
  const R0 = rng(seed);
  const R = (a, b) => a + R0() * (b - a);
  const pick = (arr) => arr[Math.floor(R0() * arr.length)];
  const T = (x, y) => [x + OX, y + OY];

  const solids = makeGrid(200), anchorsG = makeGrid(200), thingsG = makeGrid(200);
  const allSolids = [], anchors = [], things = [], lights = [], chests = [], berries = [], npcs = [], guards = [];
  const world = { W, H, RING, things, anchors, lights, chests, berries, npcs, guards };

  // ---------- помощники ----------
  function solid(s) {
    allSolids.push(s);
    if (s.t === 'circle') { const r = Math.max(s.r, s.topR || 0); solids.add(s, s.x - r, s.y - r, s.x + r, s.y + r); }
    else solids.add(s, s.x, s.y, s.x + s.w, s.y + s.d);
    return s;
  }
  function anchor(x, y, h, kind) { const a = { x, y, h, kind }; anchors.push(a); anchorsG.add(a, x, y, x, y); return a; }
  function thing(o) { things.push(o); thingsG.add(o, o.x, o.y, o.x, o.y); return o; }
  const box = (x, y, w, d, h, kind, extra = {}) => solid({ t: 'rect', x, y, w, d, h, kind, ...extra });
  const disc = (x, y, r, h, kind, extra = {}) => solid({ t: 'circle', x, y, r, h, kind, ...extra });

  // ---------- вода ----------
  const riverPts = [[1500, 1550], [1750, 1950], [2050, 2500], [2350, 2900], [2600, RIVER.y], [5400, RIVER.y], [5800, 3100], [6300, 3450], [6900, 3500], [7400, 3800], [8100, 3900]];
  const lakes = [{ x: 1200, y: 1300, rx: 650, ry: 420 }, { x: 6900, y: 2050, rx: 220, ry: 140 }, { x: 4700, y: 3900, rx: 120, ry: 70 }];
  const islands = [{ x: 1150, y: 1250, r: 130 }];
  const bridges = [
    { x: 1150 + OX, y: RIVER.y - 75, w: 100, h: 150 }, { x: 1830 + OX, y: RIVER.y - 75, w: 60, h: 150 },
    { x: 7120, y: 3540, w: 80, h: 200 },
  ];
  const pier = { x: 690 + OX, y: RIVER.y - 60, w: 50, h: 92 };
  world.river = riverPts; world.lakes = lakes; world.islands = islands; world.bridges = bridges; world.pier = pier;
  const riverG = makeGrid(200);
  for (let i = 1; i < riverPts.length; i++) {
    const [ax, ay] = riverPts[i - 1], [bx, by] = riverPts[i], seg = { ax, ay, bx, by };
    riverG.add(seg, Math.min(ax, bx) - 80, Math.min(ay, by) - 80, Math.max(ax, bx) + 80, Math.max(ay, by) + 80);
  }
  function inRect(x, y, r, m = 0) { return x >= r.x - m && x <= r.x + r.w + m && y >= r.y - m && y <= r.y + r.h + m; }
  world.waterAt = function (x, y, m = 0) {
    for (const b of bridges) if (inRect(x, y, b)) return false;
    if (inRect(x, y, pier)) return false;
    for (const i of islands) if (Math.hypot(x - i.x, y - i.y) < i.r - m) return false;
    for (const l of lakes) { const dx = (x - l.x) / (l.rx + m), dy = (y - l.y) / (l.ry + m); if (dx * dx + dy * dy < 1) return true; }
    for (const s of riverG.query(x, y, x, y)) if (distSeg(x, y, s.ax, s.ay, s.bx, s.by) < RIVER.hw + m) return true;
    return false;
  };

  // ---------- дороги ----------
  const roads = [
    [[4000, 1800], [4000, 1500], [4150, 1150], [4600, 900], [5200, 800], [5560, 900]],
    [[4000, 1500], [3500, 1100], [3100, 900]],
    [[5400, 2410], [5800, 2450], [6100, 2650], [6300, 2700], [6900, 2900], [7600, 3000], [8000, 3050]],
    [[4000, 4400], [4000, 4700], [3600, 5000], [2700, 5000], [2450, 5000], [1900, 5200], [1600, 5300]],
    [[4000, 4700], [4600, 5000], [5600, 5200], [6350, 5250]],
    [[2600, 2410], [2200, 2300], [1900, 1950], [1830, 1720]],
    [[6100, 2650], [6600, 1900], [7150, 1000]],
  ];
  world.roads = roads;
  const nearRoad = (x, y, m) => roads.some((r) => distPoly(x, y, r) < m);

  // ---------- кольцо стен ----------
  const { x0, y0, x1, y1, t: WT, h: WH } = RING;
  const wallPieces = [];
  function hwall(xa, xb, y, gate) {
    for (let x = xa; x < xb; x += 400) {
      const w = Math.min(400, xb - x);
      const p = thing({ kind: 'hwall', x: x + w / 2, y: y + WT, x0: x, w, wy: y, eL: x === xa, eR: x + w >= xb });
      wallPieces.push(p);
      box(x, y, w, WT, WH, 'wall');
    }
  }
  function vwall(x, ya, yb, faceEnd) {
    for (let y = ya; y < yb; y += 160) {
      const d = Math.min(160, yb - y);
      thing({ kind: 'vwall', x: x + WT / 2, y: y + d, wx: x, y0: y, d, face: faceEnd && y + d >= yb });
      box(x, y, WT, d, WH, 'wall');
    }
  }
  const G = GATES;
  hwall(x0, G.n.x, y0); hwall(G.n.x + G.n.w, x1, y0);
  hwall(x0, G.s.x, y1 - WT); hwall(G.s.x + G.s.w, x1, y1 - WT);
  // ворота: проход под аркой, сверху — тот же ход по стене
  for (const [gx, gy] of [[G.n.x, y0], [G.s.x, y1 - WT]]) {
    box(gx, gy, G.n.w, WT, WH, 'gate', { z0: GATE_Z0 });
    thing({ kind: 'gate', x: gx + G.n.w / 2, y: gy + WT, gx, gy, w: G.n.w });
  }
  vwall(x0, y0 + WT, G.w.y, true); vwall(x0, G.w.y + G.w.w, y1 - WT, false);
  vwall(x1 - WT, y0 + WT, G.e.y, true); vwall(x1 - WT, G.e.y + G.e.w, y1 - WT, false);
  for (const [gx, gy] of [[x0, G.w.y], [x1 - WT, G.e.y]]) {
    box(gx, gy, WT, G.w.w, WH, 'gate', { z0: GATE_Z0 });
    thing({ kind: 'vgate', x: gx + WT / 2, y: gy + G.w.w, wx: gx, y0: gy, d: G.w.w });
  }
  // башни: углы, по бокам ворот и через промежутки
  const towerPos = [[x0 + 40, y0 + 40], [x1 - 40, y0 + 40], [x0 + 40, y1 - 40], [x1 - 40, y1 - 40],
    [G.n.x - 60, y0 + 50], [G.n.x + G.n.w + 60, y0 + 50], [G.s.x - 60, y1 - 30], [G.s.x + G.s.w + 60, y1 - 30],
    [x0 + 40, G.w.y - 50], [x0 + 40, G.w.y + G.w.w + 60], [x1 - 40, G.e.y - 50], [x1 - 40, G.e.y + G.e.w + 60],
    [3200, y0 + 50], [4800, y0 + 50], [3200, y1 - 30], [4800, y1 - 30], [x0 + 40, 3500], [x1 - 40, 3500]];
  for (const [x, y] of towerPos) {
    disc(x, y, 54, TOWER_H, 'tower', { topR: 50 });
    thing({ kind: 'tower', x, y });
    anchor(x, y, TOWER_H, 'tower');
  }
  for (let x = x0 + 100; x < x1; x += 180) { if (Math.abs(x - 4000) > 90) { anchor(x, y0 + WT, WH, 'wall'); anchor(x, y1, WH, 'wall'); } }
  for (let y = y0 + 200; y < y1; y += 180) { anchor(x0 + WT / 2, y, WH, 'wall'); anchor(x1 - WT / 2, y, WH, 'wall'); }
  // стража на стенах
  guards.push({ x: 3300, y: y0 + 40, z: WH, min: 2800, max: 3800, dir: 1 }, { x: 4600, y: y0 + 40, z: WH, min: 4200, max: 5200, dir: -1 },
    { x: 3500, y: y1 - 40, z: WH, min: 2900, max: 3800, dir: 1 }, { x: 4700, y: y1 - 40, z: WH, min: 4200, max: 5100, dir: -1 });
  for (let x = 3000; x < 5200; x += 700) thing({ kind: 'cannon', x, y: y0 + WT + 1, z: WH });

  // ---------- ГОРОД (старая схема, сдвинутая внутрь кольца) ----------
  const streets = [
    { x: x0 + WT, y: 120 + OY, w: x1 - x0 - 2 * WT, h: 80 },
    { x: 1140 + OX, y: 120 + OY, w: 120, h: 1080 },
    { x: 500 + OX, y: 120 + OY, w: 80, h: 1065 },
    { x: 1820 + OX, y: 120 + OY, w: 80, h: 1065 },
    { x: x0 - 100, y: 600 + OY, w: x1 - x0 + 200, h: 100 },
    { x: x0 + WT, y: 1100 + OY, w: x1 - x0 - 2 * WT, h: 85 },
  ];
  world.streets = streets;
  world.yard = { x: 40 + OX, y: 336 + OY, w: 460, h: 264 };
  const hits = (r, q, m = 0) => r.x < q.x + q.w + m && r.x + r.w > q.x - m && r.y < q.y + q.h + m && r.y + r.h > q.y - m;

  const [cx0, cy0] = T(1290, 300);
  const church = { kind: 'church', x: cx0, y: cy0, w: 165, d: 128, h: 120, seed: R0() };
  const [bx0, by0] = T(60, 214);
  const barracks = { kind: 'barracks', x: bx0, y: by0, w: 400, d: 112, h: 96, seed: R0() };
  const buildings = [church, barracks];
  const reserved = [
    { x: church.x - 10, y: church.y - 10, w: church.w + 20, h: church.d + 20 },
    { x: 40 + OX, y: 200 + OY, w: 460, h: 400 },
    { x: SQUARE.x - 6, y: SQUARE.y - 6, w: SQUARE.w + 12, h: SQUARE.h + 12 },
  ];
  const cols = [[40, 500], [580, 1140], [1260, 1820], [1900, 2360]];
  const rows = [[200, 600], [700, 1100]];
  const trees0 = [], props = [], lanterns = [], dummies = [];
  for (const [ya, yb] of rows) for (const [xa, xb] of cols) {
    for (const back of [true, false]) {
      let x = xa + R(4, 12);
      while (x < xb - 70) {
        let w = R(84, 150);
        if (x + w > xb - 8) w = xb - 8 - x;
        if (w < 70) break;
        const d = R(72, 96), y = back ? ya + 14 : yb - 14 - d;
        const [wx, wy] = T(x, y);
        const b = { kind: 'house', x: wx, y: wy, w, d, h: Math.round(R(78, 112)), seed: R0() };
        if (!reserved.some((q) => hits({ x: wx, y: wy, w, h: d }, q))) buildings.push(b);
        x += w + (R0() < 0.3 ? R(14, 34) : 0);
      }
    }
    const cy = (ya + yb) / 2;
    for (let i = 0; i < 2; i++) {
      const [tx, ty] = T(R(xa + 40, xb - 40), cy + R(-30, 40));
      if (!reserved.some((q) => hits({ x: tx - 30, y: ty - 30, w: 60, h: 60 }, q))) trees0.push({ x: tx, y: ty, type: 'oak', r: pick([24, 28]), autumn: R0() < 0.45 });
    }
    if (R0() < 0.7) {
      const [lx, ly] = T(R(xa + 30, xb - 160), cy - R(10, 30));
      if (!reserved.some((q) => hits({ x: lx, y: ly - 20, w: 130, h: 40 }, q))) props.push({ kind: 'laundry', x: lx, y: ly, w: 120, colors: [pick(C.cloth), pick(C.cloth), '#f4efe6', pick(C.cloth)] });
    }
  }
  for (let i = 0; i < 4; i++) { const [dx, dy] = T(120 + i * 90, 520); dummies.push({ x: dx, y: dy, wob: 0, hits: 0 }); }
  props.push({ kind: 'rack', x: 420 + OX, y: 420 + OY });
  const pumps = [{ x: 300 + OX, y: 440 + OY, name: 'Двор ордена' }];
  world.pumps = pumps;
  props.push({ kind: 'anvil', x: 470 + OX, y: 470 + OY });
  props.push({ kind: 'well', x: 1200 + OX, y: 650 + OY });
  [[985, 540], [1070, 540], [1330, 540], [1415, 540], [985, 790], [1415, 790]].forEach(([x, y], i) =>
    props.push({ kind: 'stall', x: x + OX, y: y + OY, c: C.awning[i % 4], c2: C.awning[(i + 1) % 4], goods: i }));
  for (const [x, y] of [[960, 465], [1440, 470], [960, 845], [1445, 848]]) trees0.push({ x: x + OX, y: y + OY, type: 'oak', r: 28, autumn: R0() < 0.5 });
  props.push({ kind: 'cart', x: 1050 + OX, y: 700 + OY }, { kind: 'barrels', x: 1460 + OX, y: 650 + OY }, { kind: 'crates', x: 960 + OX, y: 650 + OY });
  for (let y = 240; y < 1100; y += 170) { lanterns.push(T(1132, y)); lanterns.push(T(1268, y + 85)); }
  for (let x = -80; x < 2480; x += 230) if (Math.abs(x - 1200) > 90) lanterns.push(T(x, 692));
  for (let x = 0; x < 2480; x += 300) lanterns.push(T(x, 1180));
  props.push({ kind: 'crane', x: 790 + OX, y: 1160 + OY });
  props.push({ kind: 'boat', x: 900 + OX, y: 1262 + OY }, { kind: 'sailboat', x: 1560 + OX, y: 1255 + OY }, { kind: 'barrels', x: 650 + OX, y: 1150 + OY }, { kind: 'crates', x: 860 + OX, y: 1140 + OY });

  // ---------- ДЕРЕВНЯ за рекой, внутри стен ----------
  const lane = { x: x0 + WT, y: 3670, w: x1 - x0 - 2 * WT, h: 60 };
  const southRoad = { x: 3960, y: 3080, w: 80, h: 1240 };
  world.lane = lane; world.southRoad = southRoad;
  const fields = [];
  for (let fx = x0 + 140; fx < x1 - 300; fx += 320) for (let fy = 3200; fy < 4250; fy += 250) {
    const f = { x: fx, y: fy, w: 280, h: 210, green: R0() < 0.4 };
    if (hits(f, lane, 120) || hits(f, southRoad, 40) || R0() < 0.25) continue;
    fields.push(f);
  }
  world.fields = fields;
  const cottages = [];
  for (let x = x0 + 160; x < x1 - 200; x += R(170, 260)) {
    if (Math.abs(x - 4000) < 140) continue;
    for (const side of [-1, 1]) {
      if (R0() < 0.35) continue;
      const w = R(78, 104), d = R(60, 72);
      const y = side < 0 ? lane.y - 14 - d : lane.y + lane.h + 14;
      const c = { kind: 'cottage', x, y, w, d, h: Math.round(R(48, 60)), seed: R0() };
      cottages.push(c);
      for (let i = fields.length - 1; i >= 0; i--) if (hits(fields[i], { x: c.x, y: c.y, w: c.w, h: c.d }, 50)) fields.splice(i, 1);
    }
  }
  buildings.push(...cottages);
  for (const [x, y] of [[3490, 3240], [5000, 4150]]) props.push({ kind: 'windmill', x, y });
  for (let i = 0; i < 10; i++) props.push({ kind: 'hay', x: R(x0 + 200, x1 - 200), y: R(3250, 4250) });
  for (let x = x0 + 150; x < x1 - 100; x += 140) trees0.push({ x: x + R(-30, 30), y: 3125 + R(-8, 8), type: 'oak', r: pick([20, 24]), autumn: R0() < 0.6 });
  for (let i = 0; i < 18; i++) trees0.push({ x: R(4300, 4900), y: R(3250, 3560), type: 'fruit', r: 20, autumn: false });
  for (let x = 3300; x < 4800; x += 340) lanterns.push([x, lane.y + 64]);

  // ---------- ЗДАНИЯ: столкновения, зацепки, отрисовка ----------
  // трактир «Тёплый котёл»: дом с широким фасадом у торговой улицы, вход посередине
  let tav = null, tavS = Infinity;
  for (const b of buildings) if (b.kind === 'house' && b.w >= 100) {
    const sc = Math.abs(b.y + b.d - (586 + OY)) + Math.abs(b.x + b.w / 2 - (760 + OX)) * 0.6;
    if (sc < tavS) { tavS = sc; tav = b; }
  }
  tav.tavern = true; tav.h = Math.max(tav.h, 96);
  world.tavern = { b: tav, door: { x: tav.x + tav.w / 2, y: tav.y + tav.d + 10 } };
  lights.push({ x: tav.x + tav.w / 2, y: tav.y + tav.d, z: 40, r: 70 });
  for (const b of buildings) {
    box(b.x, b.y, b.w, b.d, b.h, b.kind);
    thing(Object.assign(b, { x: b.x, sortY: b.y + b.d, cx: b.x + b.w / 2 }));
    if (b.kind === 'house' || b.kind === 'cottage') {
      anchor(b.x + 12, b.y + b.d, b.h + 6, 'eave');
      anchor(b.x + b.w - 12, b.y + b.d, b.h + 6, 'eave');
    }
    if (b.kind === 'house' && R0() < 0.6) lights.push({ x: b.x + b.w * 0.5, y: b.y + b.d, z: b.h * 0.6, r: 36, window: true, house: b });
  }
  // колокольня: на её площадку можно встать
  disc(church.x + church.w / 2, church.y + church.d - 4, 26, 230, 'belfry', { topR: 24 });
  anchor(church.x + church.w / 2, church.y + church.d, 300, 'spire');
  anchor(barracks.x + 60, barracks.y + barracks.d, 104, 'eave'); anchor(barracks.x + barracks.w - 60, barracks.y + barracks.d, 104, 'eave');

  // ---------- СНАРУЖИ: особые места ----------
  const sites = [];
  const site = (x, y, r, name, extra = {}) => { const s = { x, y, r, name, ...extra }; sites.push(s); return s; };
  const camp = site(6300, 2700, 230, 'Застава Стрижей', { safe: true });
  const watch = site(5600, 900, 160, 'Старая дозорная башня');
  const ribs = site(3100, 820, 260, 'Кости Колосса');
  const circle = site(1550, 5300, 190, 'Круг молчания');
  const grave = site(2420, 4990, 240, 'Кладбище у дороги');
  const burned = site(6400, 5250, 280, 'Пепелище');
  const hut = site(1840, 1640, 110, 'Хижина отшельника');
  const finger = site(7200, 900, 120, 'Палец великана');
  site(1150, 1250, 140, 'Остров с часовней');
  const post = site(2420, 3300, 150, 'Лесной пост', { safe: true });
  // убежища: Колоссы сюда не заходят, после падения можно очнуться здесь, и у каждого своя польза
  const havens = [
    { id: 'forge', x: 5050, y: 380, name: 'Горная кузня', act: 'Заточить', perk: 'заточка: +25% урона на 3 минуты' },
    { id: 'mill', x: 7250, y: 3050, name: 'Ветряная мельница', act: 'Поймать ветер', perk: 'насос и попутный ветер: +20% к скорости на 3 минуты' },
    { id: 'doves', x: 650, y: 1950, name: 'Голубятня', act: 'Выпустить голубей', perk: 'голуби открывают карту вокруг' },
    { id: 'tower', x: 3950, y: 5050, name: 'Вышка ветров', act: 'Осмотреться', perk: 'все Колоссы видны на карте 90 секунд' },
    { id: 'herbs', x: 450, y: 5600, name: 'Хижина травницы', act: 'Выпить отвар', perk: 'полное лечение и быстрое заживление' },
    { id: 'well', x: 5700, y: 4800, name: 'Колодец желаний', act: 'Бросить осколок', perk: 'за 1◆ — случайный подарок' },
    { id: 'post', x: 5950, y: 1950, name: 'Почтовая станция', act: 'Повозка', perk: 'переезд в любое убежище за 1◆' },
    { id: 'chapel', x: 950, y: 6000, name: 'Тихая часовня', act: 'Отдохнуть', perk: 'ночью — проспать до утра; лечит' },
    { id: 'beacon', x: 7750, y: 1350, name: 'Сигнальный костёр', act: 'Зажечь костёр', perk: 'приманка: Колоссы идут к огню, а не к тебе' },
    { id: 'junk', x: 3300, y: 1350, name: 'Лавка старьёвщика', act: 'Купить карту', perk: 'за 2◆ — все тайники на карте' },
  ];
  for (const h of havens) site(h.x, h.y, 170, h.name, { safe: true, haven: h });
  world.havens = havens;
  world.safeZones = [camp, post, ...havens.map((h) => ({ x: h.x, y: h.y, r: 170 }))];
  world.sites = sites; world.camp = camp;
  const inSite = (x, y, m = 0) => sites.some((s) => Math.hypot(x - s.x, y - s.y) < s.r + m);

  // застава
  [[-120, -70], [100, -90], [-130, 70], [110, 80]].forEach(([dx, dy], i) => {
    const x = camp.x + dx, y = camp.y + dy;
    thing({ kind: 'tent', x, y, c: i % 2 ? C.tent : '#d9e0c8' }); box(x - 34, y - 26, 68, 30, 50, 'tent');
  });
  thing({ kind: 'campfire', x: camp.x, y: camp.y }); disc(camp.x, camp.y, 14, 14, 'fire');
  lights.push({ x: camp.x, y: camp.y, z: 10, r: 160, fire: true });
  thing({ kind: 'bannerpole', x: camp.x + 30, y: camp.y - 120 }); disc(camp.x + 30, camp.y - 120, 5, 120, 'pole');
  anchor(camp.x + 30, camp.y - 120, 115, 'pole');
  props.push({ kind: 'crates', x: camp.x + 170, y: camp.y + 10 }, { kind: 'barrels', x: camp.x - 180, y: camp.y - 10 }, { kind: 'rack', x: camp.x - 40, y: camp.y + 130 });
  pumps.push({ x: camp.x + 60, y: camp.y + 120, name: 'Застава Стрижей' });
  // лесной пост у Леса великанов: насос и палатка
  thing({ kind: 'tent', x: post.x - 50, y: post.y - 40, c: C.tent }); box(post.x - 84, post.y - 66, 68, 30, 50, 'tent');
  thing({ kind: 'campfire', x: post.x + 30, y: post.y + 10 }); disc(post.x + 30, post.y + 10, 14, 14, 'fire');
  lights.push({ x: post.x + 30, y: post.y + 10, z: 10, r: 130, fire: true });
  pumps.push({ x: post.x - 40, y: post.y + 50, name: 'Лесной пост' });
  // ---------- постройки убежищ ----------
  const cottageAt = (x, y, w, d, h, mossy = false) => { const b = { kind: 'cottage', x: x - w / 2, y: y - d / 2, w, d, h, seed: R0(), mossy }; box(b.x, b.y, b.w, b.d, b.h, 'cottage'); thing(Object.assign(b, { sortY: b.y + b.d })); anchor(x, b.y + d, h + 8, 'eave'); return b; };
  const fireAt = (x, y, r = 130) => { thing({ kind: 'campfire', x, y }); disc(x, y, 14, 14, 'fire'); lights.push({ x, y, z: 10, r, fire: true }); };
  const tentAt = (x, y, c = C.tent) => { thing({ kind: 'tent', x, y, c }); box(x - 34, y - 26, 68, 30, 50, 'tent'); };
  const poleAt = (x, y) => { thing({ kind: 'bannerpole', x, y }); disc(x, y, 5, 120, 'pole'); anchor(x, y, 115, 'pole'); };
  const stoneAt = (x, y, h) => { thing({ kind: 'stone', x, y, h }); disc(x, y, 14, h, 'stone', { topR: 12 }); anchor(x, y, h, 'stone'); };
  const ring = (cx, cy, n, rx, ry, h) => { for (let i = 0; i < n; i++) { const a = (i / n) * Math.PI * 2 + 0.3; stoneAt(cx + Math.cos(a) * rx, cy + Math.sin(a) * ry, h + (i % 3) * 10); } };
  for (const hv of havens) {
    const { x, y } = hv;
    switch (hv.id) {
      case 'forge': cottageAt(x - 60, y - 40, 96, 62, 54); props.push({ kind: 'anvil', x: x + 50, y: y + 30 }, { kind: 'barrels', x: x + 110, y: y - 20 }, { kind: 'rack', x: x - 80, y: y + 60 }); fireAt(x + 10, y + 50, 110); hv.ax = x + 50; hv.ay = y + 40; break;
      case 'mill': props.push({ kind: 'windmill', x, y: y - 50 }, { kind: 'hay', x: x + 90, y: y + 20 }, { kind: 'hay', x: x + 120, y: y - 10 }); pumps.push({ x: x - 70, y: y + 60, name: hv.name }); hv.ax = x + 20; hv.ay = y + 10; break;
      case 'doves': cottageAt(x, y - 50, 74, 56, 46); poleAt(x + 70, y - 60); props.push({ kind: 'crates', x: x + 60, y: y + 20 }, { kind: 'cart', x: x - 80, y: y + 30 }); hv.ax = x + 60; hv.ay = y + 30; break;
      case 'tower': disc(x, y - 30, 46, 300, 'watchtower', { topR: 40 }); thing({ kind: 'watchtower', x, y: y - 30 }); anchor(x, y - 30, 300, 'tower'); props.push({ kind: 'crates', x: x + 80, y: y + 30 }); hv.ax = x; hv.ay = y + 30; break;
      case 'herbs': cottageAt(x, y - 40, 86, 60, 48, true); props.push({ kind: 'rack', x: x + 85, y: y + 25 }, { kind: 'hay', x: x - 80, y: y + 20 }, { kind: 'well', x: x - 90, y: y - 60 }); hv.ax = x; hv.ay = y + 10; break;
      case 'well': props.push({ kind: 'well', x, y }); ring(x, y, 7, 110, 75, 46); hv.ax = x; hv.ay = y + 30; break;
      case 'post': cottageAt(x - 50, y - 40, 104, 66, 58); props.push({ kind: 'cart', x: x + 85, y: y + 25 }, { kind: 'barrels', x: x + 20, y: y + 70 }, { kind: 'stall', x: x - 70, y: y + 60, c: C.awning[1], c2: C.awning[2], goods: 1 }); poleAt(x + 110, y - 50); hv.ax = x + 85; hv.ay = y + 40; break;
      case 'chapel': { const cr = { kind: 'crypt', x: x - 55, y: y - 80, w: 110, d: 72, h: 78, seed: R0() }; box(cr.x, cr.y, cr.w, cr.d, cr.h, 'crypt'); thing(Object.assign(cr, { sortY: cr.y + cr.d })); anchor(x, cr.y + cr.d, 86, 'eave'); thing({ kind: 'altar', x, y: y + 40 }); box(x - 30, y + 32, 60, 20, 26, 'altar'); fireAt(x - 70, y + 40, 90); hv.ax = x; hv.ay = y + 60; break; }
      case 'beacon': fireAt(x, y, 240); ring(x, y, 8, 80, 55, 34); poleAt(x + 60, y - 90); tentAt(x - 110, y - 70, '#d9e0c8'); hv.ax = x; hv.ay = y + 34; break;
      case 'junk': props.push({ kind: 'stall', x, y, c: C.awning[3], c2: C.awning[0], goods: 3 }, { kind: 'cart', x: x - 90, y: y + 10 }, { kind: 'crates', x: x + 85, y: y - 10 }, { kind: 'barrels', x: x + 70, y: y + 45 }); tentAt(x - 20, y - 90); hv.ax = x; hv.ay = y + 30; break;
    }
  }
  for (const pm of pumps) props.push(Object.assign(pm, { kind: 'pump' }));
  // дозорная башня
  disc(watch.x, watch.y, 46, 300, 'watchtower', { topR: 40 });
  thing({ kind: 'watchtower', x: watch.x, y: watch.y });
  anchor(watch.x, watch.y, 300, 'tower');
  world.scoutPoints = [{ x: watch.x, y: watch.y, z: 300, r: 2200, name: 'tower' }, { x: finger.x, y: finger.y, z: 220, r: 1600 }];
  for (const hv of havens) if (hv.id === 'tower') world.scoutPoints.push({ x: hv.x, y: hv.y - 30, z: 300, r: 1900 });
  // кости
  thing({ kind: 'skull', x: ribs.x - 170, y: ribs.y + 40 }); disc(ribs.x - 170, ribs.y + 40, 48, 70, 'skull', { topR: 40 });
  for (let i = 0; i < 6; i++) {
    const x = ribs.x - 80 + i * 44;
    thing({ kind: 'rib', x, y: ribs.y + 20, flip: false, s: 1 - Math.abs(i - 2.5) * 0.08 });
    disc(x - 28, ribs.y + 20, 8, 20, 'rib'); disc(x + 28, ribs.y + 20, 8, 20, 'rib');
    anchor(x, ribs.y + 20, 128, 'rib');
  }
  thing({ kind: 'spine', x: ribs.x + 40, y: ribs.y + 22 });
  // Круг молчания
  for (let i = 0; i < 9; i++) {
    const a = (i / 9) * Math.PI * 2, x = circle.x + Math.cos(a) * 130, y = circle.y + Math.sin(a) * 85;
    thing({ kind: 'stone', x, y, h: 70 + (i % 3) * 14 });
    disc(x, y, 16, 70 + (i % 3) * 14, 'stone', { topR: 14 });
    anchor(x, y, 70 + (i % 3) * 14, 'stone');
  }
  thing({ kind: 'altar', x: circle.x, y: circle.y + 10 }); box(circle.x - 30, circle.y - 8, 60, 20, 26, 'altar');
  // кладбище
  for (let gx = grave.x - 150; gx <= grave.x + 150; gx += 50) for (let gy = grave.y - 60; gy <= grave.y + 90; gy += 50) {
    if (R0() < 0.25 || Math.abs(gx - grave.x) < 30) continue;
    thing({ kind: 'grave', x: gx + R(-6, 6), y: gy, v: Math.floor(R0() * 3) }); box(gx - 8, gy - 6, 16, 8, 22, 'grave');
  }
  const crypt = { kind: 'crypt', x: grave.x - 50, y: grave.y - 190, w: 100, d: 70, h: 72, seed: R0() };
  box(crypt.x, crypt.y, crypt.w, crypt.d, crypt.h, 'crypt'); thing(Object.assign(crypt, { sortY: crypt.y + crypt.d }));
  anchor(crypt.x + 50, crypt.y + crypt.d, 80, 'eave');
  thing({ kind: 'fence', x: grave.x, y: grave.y + 135, w: 360 });
  // пепелище: обгоревшие стены без крыш
  for (const [dx, dy] of [[-200, -80], [-40, -130], [120, -60], [-150, 90], [90, 110]]) {
    const r = { kind: 'ruin', x: burned.x + dx - 45, y: burned.y + dy - 30, w: 90, d: 60, h: 34, seed: R0() };
    box(r.x, r.y, r.w, r.d, r.h, 'ruin'); thing(Object.assign(r, { sortY: r.y + r.d }));
  }
  props.push({ kind: 'well', x: burned.x + 10, y: burned.y + 10 });
  // хижина отшельника
  const hutB = { kind: 'cottage', x: hut.x - 40, y: hut.y - 30, w: 80, d: 58, h: 50, seed: 0.77, mossy: true };
  box(hutB.x, hutB.y, hutB.w, hutB.d, hutB.h, 'cottage'); thing(Object.assign(hutB, { sortY: hutB.y + hutB.d }));
  thing({ kind: 'jetty', x: hut.x - 160, y: hut.y - 70 });
  // палец великана
  disc(finger.x, finger.y, 30, 220, 'pillar', { topR: 26 }); thing({ kind: 'pillar', x: finger.x, y: finger.y }); anchor(finger.x, finger.y, 220, 'pillar');
  // остров: развалины часовни
  for (const [dx, dy, w, d] of [[-50, -40, 100, 12], [-50, -40, 12, 70], [38, -40, 12, 50]]) {
    const r = { kind: 'ruin', x: 1150 + dx, y: 1250 + dy, w, d, h: 46, seed: R0(), plain: true };
    box(r.x, r.y, r.w, r.d, r.h, 'ruin'); thing(Object.assign(r, { sortY: r.y + r.d }));
  }

  // ---------- тайники ----------
  const chestAt = (x, y, z, id) => { const c = { id, x, y, z, opened: false }; chests.push(c); thing({ kind: 'chest', x, y: y + 1, c }); return c; };
  chestAt(watch.x, watch.y, 300, 'watch');
  chestAt(ribs.x - 170, ribs.y + 40, 70, 'skull');
  chestAt(1150, 1240, 0, 'island');
  chestAt(circle.x, circle.y + 30, 0, 'circle');
  chestAt(grave.x + 80, grave.y - 200, 0, 'crypt');
  chestAt(burned.x - 40, burned.y - 128, 0, 'burned');
  chestAt(finger.x, finger.y, 220, 'finger');
  chestAt(church.x + church.w / 2, church.y + church.d - 4, 230, 'belfry');
  chestAt(x1 - 40, y0 + 40, TOWER_H, 'walltower');
  chestAt(hutB.x + 40, hutB.y + 30, 50, 'hut');
  chestAt(3490, 3240, 132, 'mill');
  chestAt(7600, 2000, 0, 'deep');
  chestAt(1100, 3850, 0, 'rocks');

  // ---------- природа ----------
  // Леса великанов — отдельные тёмные места с огромными деревьями; на равнинах — рощи.
  const ringM = (x, y, m) => x > x0 - m && x < x1 + m && y > y0 - m && y < y1 + m;
  const forests = [
    { x: 1250, y: 3350, rx: 1050, ry: 1250, name: 'Лес великанов' },
    { x: 7150, y: 4350, rx: 800, ry: 880, name: 'Восточная чаща' },
    { x: 2250, y: 700, rx: 720, ry: 470, name: 'Северная пуща' },
  ];
  world.forests = forests;
  // 0 — вне леса, 1 — глубоко в лесу (край неровный)
  world.forestAt = (x, y) => {
    let best = 0;
    for (const f of forests) {
      const dx = (x - f.x) / f.rx, dy = (y - f.y) / f.ry, e = dx * dx + dy * dy + (fbm(x / 420, y / 420, 17) - 0.5) * 0.55;
      if (e < 1.12) best = Math.max(best, Math.min(1, (1.12 - e) * 3));
    }
    return best;
  };
  for (const t of trees0) placeTree(t);
  function placeTree(t) {
    const r = t.r || 24;
    t.h = treeH(t);
    t.v = t.v !== undefined ? t.v : Math.floor(R0() * 3);
    disc(t.x, t.y, t.type === 'pine' ? 8 : 9, t.h, 'tree', { topR: t.type === 'pine' ? 14 : r * 0.72 });
    thing(Object.assign(t, { kind: 'tree' }));
    anchor(t.x, t.y, t.h + 4, 'tree');
    return t;
  }
  const blocked = (x, y, m) => ringM(x, y, 150) || inSite(x, y, m) || nearRoad(x, y, 52 + m * 0.5) || world.waterAt(x, y, 34 + m);
  // дерево-великан: толстый ствол, ветви-площадки (на них можно стоять), крона
  const giants = [];
  function giant(x, y) {
    const r = pick([26, 32]), Hh = pick([400, 440, 480, 520]), cr = pick([84, 96, 108]);
    const g = { kind: 'giant', x, y, r, h: Hh, cr, v: Math.floor(R0() * 3), pads: [] };
    const n = 2 + (R0() < 0.6 ? 1 : 0);
    let a = R(0, 6.28);
    for (let i = 0; i < n; i++) {
      a += R(1.7, 2.6);
      const pz = Math.round(Hh * (0.32 + i * 0.2 + R(-0.04, 0.04))), prr = pick([48, 60, 72]), d = r + prr * 0.75;
      const p = { x: x + Math.cos(a) * d, y: y + Math.sin(a) * d * 0.8, z: pz, r: prr, a, v: Math.floor(R0() * 3) };
      g.pads.push(p);
      solid({ t: 'circle', x: p.x, y: p.y, r: 1, topR: prr * 0.78, h: pz, kind: 'pad', noCollide: true });
      anchor(p.x, p.y, pz + 4, 'branch');
    }
    disc(x, y, r, Hh, 'giant', { topR: cr * 0.75, pads: g.pads });
    anchor(x, y, Hh + 4, 'crown');
    thing(g); giants.push(g);
    return g;
  }
  const R1 = rng(seed * 31 + 7);
  for (const f of forests) {
    for (let gy = f.y - f.ry; gy < f.y + f.ry; gy += 200) for (let gx = f.x - f.rx; gx < f.x + f.rx; gx += 200) {
      const x = gx + (R1() - 0.5) * 130, y = gy + (R1() - 0.5) * 130;
      if (world.forestAt(x, y) < 0.25 || blocked(x, y, 30)) continue;
      if (fbm(x / 520, y / 520, 21) > 0.64) continue; // солнечные поляны
      giant(x, y);
    }
  }
  // подлесок: папоротники, упавшие стволы, грибы, ягоды, мшистые камни
  for (let gy = 0; gy < H; gy += 60) for (let gx = 0; gx < W; gx += 60) {
    const x = gx + R(-22, 22), y = gy + R(-22, 22), fa = world.forestAt(x, y);
    if (fa < 0.2 || blocked(x, y, 0)) continue;
    const roll = R0();
    if (roll < 0.2 * fa) thing({ kind: 'fern', x, y, s: R(0.7, 1.3), v: Math.floor(R0() * 3) });
    else if (roll < 0.205) { thing({ kind: 'log', x, y, a: R(-0.5, 0.5), l: R(90, 150) }); }
    else if (roll < 0.225) thing({ kind: 'mushroom', x, y, v: Math.floor(R0() * 3) });
    else if (roll < 0.232) { const b = { x, y, ready: true, t: 0 }; berries.push(b); thing({ kind: 'berry', x, y, b }); }
    else if (roll < 0.242) { const rr = R(20, 36), h = Math.round(rr * R(0.9, 1.8)); thing({ kind: 'rock', x, y, r: rr, h, v: Math.floor(R0() * 4), moss: true }); disc(x, y, rr * 0.9, h, 'rock', { topR: rr * 0.75 }); }
  }
  // равнины: рощи по 5–12 деревьев, одинокие деревья, кусты, цветы, камни
  const groveKind = (x, y) => { const north = y < 1500 || x > 7300; const k = R0(); return north ? (k < 0.65 ? 'pine' : k < 0.85 ? 'birch' : 'oak') : (k < 0.15 ? 'pine' : fbm(x / 800, y / 800, 3) > 0.55 ? 'birch' : 'oak'); };
  for (let i = 0; i < 70; i++) {
    const cx = R(150, W - 150), cy = R(150, H - 150);
    if (world.forestAt(cx, cy) > 0 || blocked(cx, cy, 60)) continue;
    const n = Math.floor(R(5, 13)), kind = groveKind(cx, cy), autumn = fbm(cx / 900, cy / 900, 9) > 0.56, rad = R(90, 170);
    for (let j = 0; j < n; j++) {
      const a = R(0, 6.28), d = Math.sqrt(R0()) * rad, x = cx + Math.cos(a) * d, y = cy + Math.sin(a) * d * 0.8;
      if (world.forestAt(x, y) > 0 || blocked(x, y, 0)) continue;
      placeTree({ x, y, type: R0() < 0.15 ? groveKind(x, y) : kind, r: pick([22, 26, 30, 34]), s: Math.floor(R0() * 3), autumn });
    }
    for (let j = 0; j < 4; j++) { const a = R(0, 6.28), x = cx + Math.cos(a) * (rad + 30), y = cy + Math.sin(a) * (rad + 20); if (!blocked(x, y, 0)) thing({ kind: 'bush', x, y, r: R(10, 16), v: Math.floor(R0() * 3) }); }
  }
  for (let gy = 0; gy < H; gy += 68) for (let gx = 0; gx < W; gx += 68) {
    const x = gx + R(-24, 24), y = gy + R(-24, 24);
    if (ringM(x, y, 150) || inSite(x, y, 20) || nearRoad(x, y, 52) || world.waterAt(x, y, 34)) {
      if (!ringM(x, y, 150) && !inSite(x, y) && world.waterAt(x, y, 30) && !world.waterAt(x, y, 0) && R0() < 0.35) thing({ kind: 'reeds', x, y });
      continue;
    }
    if (world.forestAt(x, y) > 0) continue;
    const edge = Math.max(0, 1 - Math.min(x, W - x, y, H - y) / 500);
    const roll = R0();
    if (roll < 0.006 + edge * 0.25) placeTree({ x, y, type: edge > 0.2 || y < 1500 ? 'pine' : groveKind(x, y), r: pick([24, 28, 32]), s: Math.floor(R0() * 3), autumn: fbm(x / 900, y / 900, 9) > 0.58 });
    else if (roll < 0.03) thing({ kind: 'bush', x, y, r: R(10, 16), v: Math.floor(R0() * 3) });
    else if (roll < 0.07) thing({ kind: 'flowers', x, y, c: pick(C.flower) });
    if (fbm(x / 600, y / 600, 5) > 0.66 && R0() < 0.3) {
      const rr = R(18, 40), h = Math.round(rr * R(0.9, 2.4));
      thing({ kind: 'rock', x: x + 20, y: y + 10, r: rr, h, v: Math.floor(R0() * 4) });
      disc(x + 20, y + 10, rr * 0.9, h, 'rock', { topR: rr * 0.75 });
      if (h > 50) anchor(x + 20, y + 10, h, 'rock');
    } else if (R0() < 0.004) {
      const b = { x, y, ready: true, t: 0 }; berries.push(b); thing({ kind: 'berry', x, y, b });
    }
  }
  // тайник на ветке великана в Северной пуще
  let chestTree = null, ctd = Infinity;
  for (const g of giants) { const d = Math.hypot(g.x - 2200, g.y - 600); if (d < ctd) { ctd = d; chestTree = g; } }
  if (chestTree) { const p = chestTree.pads[chestTree.pads.length - 1]; chestAt(p.x, p.y, p.z, 'tree'); } else chestAt(2200, 600, 0, 'tree');
  // скалы у кладбища и у Пальца — скалолазание
  for (let i = 0; i < 14; i++) {
    const a = R(0, 6.28), d = R(60, 260), x = 1100 + Math.cos(a) * d, y = 3850 + Math.sin(a) * d * 0.6, rr = R(24, 44), h = Math.round(R(40, 110));
    if (Math.hypot(x - 1100, y - 3850) < 40) continue;
    thing({ kind: 'rock', x, y, r: rr, h, v: i % 4 }); disc(x, y, rr * 0.9, h, 'rock', { topR: rr * 0.75 }); if (h > 50) anchor(x, y, h, 'rock');
  }
  // мертвые деревья у кладбища и пепелища
  for (const [x, y] of [[2240, 4880], [2620, 4900], [6250, 5100], [6600, 5400], [1700, 5180]]) placeTree({ x, y, type: 'dead', r: 20 });
  // деревья городского двора и прочее из списков
  for (const d of dummies) { disc(d.x, d.y, 8, 50, 'dummy'); thing({ kind: 'dummy', x: d.x, y: d.y, d }); }
  world.dummies = dummies;
  for (const [x, y] of lanterns) {
    disc(x, y, 4, 46, 'lantern'); thing({ kind: 'lantern', x, y }); anchor(x, y, 50, 'lantern');
    lights.push({ x: x + 9, y, z: 32, r: 80 });
  }
  const PROPH = { well: [24, 60, 'c'], stall: [[64, 18], 56], cart: [[56, 16], 34], barrels: [[36, 14], 30], crates: [[36, 14], 34], crane: [22, 110, 'c'], windmill: [34, 132, 'c'], hay: [18, 30, 'c'], rack: [[40, 10], 30], anvil: [[24, 12], 22], pump: [[34, 14], 40] };
  for (const p of props) {
    thing(p);
    const s = PROPH[p.kind];
    if (!s) continue;
    if (s[2] === 'c') disc(p.x, p.y, s[0], s[1], p.kind, { topR: p.kind === 'windmill' ? 22 : s[0] * 0.8 });
    else box(p.x - s[0][0] / 2, p.y - s[0][1] + 4, s[0][0], s[0][1], s[1], p.kind);
  }
  anchor(836 + OX, 1196 + OY, 128, 'crane'); anchor(1560 + OX, 1255 + OY, 92, 'mast');
  for (const p of props) if (p.kind === 'windmill') anchor(p.x, p.y, 132, 'mill');

  // ---------- Колоссы: где бродят ----------
  world.colossusZones = [
    { x: 4300, y: 700, r: 650 }, { x: 6600, y: 1500, r: 550, big: true }, { x: 7100, y: 3800, r: 550 },
    { x: 5800, y: 5650, r: 550 }, { x: 3600, y: 5700, r: 500 }, { x: 1500, y: 4400, r: 650, big: true }, { x: 900, y: 2700, r: 480 },
    { x: 2300, y: 850, r: 500 }, { x: 7600, y: 2350, r: 420 }, { x: 7450, y: 5600, r: 550, big: true }, { x: 2350, y: 5950, r: 420 },
  ];

  // ---------- Жители ----------
  function npc(name, x, y, patrol, lines, o = {}) {
    const n = { name, x, y, z: 0, patrol, lines, li: 0, ti: 1, wait: R(0, 2), dir: 'down', flip: false, walkT: 0, bubble: null, ...o,
      look: { skin: pick(C.skin), hair: pick(C.hair), cloth: pick(C.cloth), pants: pick(['#4a4038', '#3d4a5a', '#5a4a3a']), hat: o.guard ? 'helmet' : pick(['none', 'none', 'cap', 'hood', 'kerchief']), ...(o.look || {}) } };
    npcs.push(n); return n;
  }
  npc('Капитан Веда', 2900 + 40, 2150, null, ['Стриж без пара — просто человек с двумя ножами.', 'За стеной не геройствуй. Геройствуй с умом.'], { look: { cloth: '#3f6b5a', hat: 'none', hair: '#8a8a8a', cape: '#3f6b5a' } });
  npc('Кузнец Гром', 3285, 2205, null, ['Принесёшь осколки ядра — сделаю из твоего железа что-то путное.', 'Клинки точу бесплатно. Шутка. Ничего не бесплатно.'], { look: { cloth: '#6a4a3a', apron: true, hat: 'none', hair: '#2e2522' } });
  npc('Торговка', 3800, 2320, null, ['Яблоки! Свежие! Ну, вчерашние. Но вчера были свежие.', 'Пролетишь над прилавком ещё раз — заплатишь за каждое яблоко, что упало.'], { look: { apron: true, hat: 'kerchief' } });
  npc('Старик', 4036, 2436, null, ['В мою молодость Колоссы были ниже. А стены — выше.', 'Колодец не трогай. Там эхо отвечает не тем голосом.']);
  npc('Мальчишка', 3780, 2480, [[3780, 2480], [3910, 2480]], ['Дядь, а покажи крюк! Ну покажи! Ну пожалуйста!', 'Когда вырасту, тоже буду Стрижом. Или пекарем. Пекари не падают с крыш.'], { kid: true });
  npc('Прачка', 3980, 2020, [[3980, 2020], [3980, 2320]], ['Говорят, ночью у стены кто-то стучит. С той стороны.', 'Опять ты по моему белью пролетел? Я всё вижу!'], { look: { apron: true } });
  npc('Стражник', 3100, 2410, [[3100, 2410], [3680, 2410]], ['Пролетишь над рынком ещё раз — оштрафую. Пролетишь красиво — оштрафую дважды.', 'Жалованье не платили третий месяц. Зато шлем блестит.'], { guard: true });
  npc('Рыбак', 3516, 3020, null, ['Рыба сегодня не клюёт. Чует что-то.', 'Однажды я вытащил из реки камень с глазами. Отпустил. На всякий случай.']);
  npc('Пьяница', 3730, 2900, [[3730, 2900], [3810, 2900]], ['Я однажды Колосса видел. Он мне подмигнул. Или это был сосед.', 'Стриж! Выпьем за стену! Чтоб стояла!']);
  npc('Звонарь', 4172, 2210, null, ['Колокол иногда звонит сам. Когда они близко.', 'С колокольни видно полмира. Вторая половина — туман.']);
  npc('Фермерша', 3600, 3640, [[3400, 3640], [3800, 3640]], ['Колоссы поля не топчут. Брезгуют, видать.', 'Если увидишь корову на крыше — это не я её туда закинула.'], { look: { apron: true, hat: 'kerchief' } });
  npc('Пастух', 4500, 3960, [[4400, 3960], [4800, 3960]], ['Овцы ночью смотрят на север. Все. Одновременно.', 'Свистни, если что. Я не приду, но мне будет приятно.'], { look: { hat: 'hood' } });
  npc('Пугало', 3300, 3960, null, ['…', 'Ты тоже это слышишь?', '…не оборачивайся.'], { scarecrow: true, look: { cloth: '#8a6a2f', pants: '#6a4a3a', hat: 'cap', skin: '#e0c160', hair: '#e0c160' } });
  npc('Ольха', camp.x + 20, camp.y + 50, null, ['Отсюда видно, как они ходят. Кругами. Как будто что-то ищут.', 'Костёр не гаси. Они не любят свет. Наверное.'], { look: { cloth: '#3f6b5a', hat: 'hood', cape: '#3f6b5a' } });
  npc('Могильщик', grave.x + 40, grave.y + 40, null, ['Копаю впрок. Работа такая.', 'Ночью тут тихо. Слишком тихо для кладбища, где полно соседей.']);
  npc('Отшельник', hut.x + 10, hut.y + 50, null, ['Озеро помнит то, чего не помнит город.', 'На острове часовня. Раньше в ней звонили. Теперь — в ней звонит.'], { look: { hat: 'hood', hair: '#8a8a8a' } });

  // ---------- финальные структуры ----------
  world.solidsG = solids; world.anchorsG = anchorsG; world.thingsG = thingsG;
  world.start = { x: 2960, y: 2240 }; // двор ордена
  world.safePoints = [{ x: 2960, y: 2240, name: 'двор ордена' }, { x: camp.x - 60, y: camp.y + 40, name: 'застава' }, { x: post.x + 60, y: post.y + 60, name: 'лесной пост' },
    ...havens.map((h) => ({ x: h.x - 40, y: h.y + 90, name: h.name.toLowerCase(), haven: h }))];
  world.inRing = (x, y) => x > x0 && x < x1 && y > y0 && y < y1;
  return world;
}

// ---------- высота опоры под ногами ----------
// Самая высокая поверхность в точке, на которую можно встать с высоты z.
export function floorAt(world, x, y, z) {
  let f = 0;
  for (const s of world.solidsG.query(x, y, x, y)) {
    if (s.h > z + CFG.stepUp || s.h <= f) continue;
    if (s.t === 'circle') { const r = s.topR || s.r; if ((x - s.x) ** 2 + (y - s.y) ** 2 < r * r) f = s.h; }
    else if (x >= s.x && x <= s.x + s.w && y >= s.y && y <= s.y + s.d) f = s.h;
  }
  return f;
}

// ---------- столкновения кругом (на своей высоте) ----------
export function resolve(world, p, r) {
  const near = world.solidsG.query(p.x - r - 4, p.y - r - 4, p.x + r + 4, p.y + r + 4);
  for (let it = 0; it < 3; it++) {
    for (const c of near) {
      if (c.h <= p.z + CFG.stepUp || c.noCollide) continue; // ниже нас — перешагнём или стоим сверху; ветки не мешают
      if (c.z0 && p.z + 30 < c.z0) continue;          // арка ворот: проходим под ней
      if (c.t === 'circle') {
        const dx = p.x - c.x, dy = p.y - c.y, d = Math.hypot(dx, dy), m = r + c.r;
        if (d < m && d > 0.001) { p.x = c.x + (dx / d) * m; p.y = c.y + (dy / d) * m; p.bump = c; }
      } else {
        if (p.x + r < c.x || p.x - r > c.x + c.w || p.y + r < c.y || p.y - r > c.y + c.d) continue;
        const cx = Math.max(c.x, Math.min(p.x, c.x + c.w)), cy = Math.max(c.y, Math.min(p.y, c.y + c.d));
        const dx = p.x - cx, dy = p.y - cy, d = Math.hypot(dx, dy);
        if (d > 0.001) { if (d < r) { p.x = cx + (dx / d) * r; p.y = cy + (dy / d) * r; p.bump = c; } }
        else {
          const l = p.x - c.x, rr = c.x + c.w - p.x, t = p.y - c.y, b = c.y + c.d - p.y, m = Math.min(l, rr, t, b);
          if (m === l) p.x = c.x - r; else if (m === rr) p.x = c.x + c.w + r; else if (m === t) p.y = c.y - r; else p.y = c.y + c.d + r;
          p.bump = c;
        }
      }
    }
  }
  p.x = Math.max(r, Math.min(W - r, p.x));
  p.y = Math.max(r, Math.min(H - r, p.y));
}

// Ближайшая опора, на которую можно залезть: стена дома, дерево, скала, стена города.
export function climbTarget(world, p, fx, fy, reach = 26) {
  let best = null, bd = reach;
  for (const s of world.solidsG.query(p.x - 40, p.y - 40, p.x + 40, p.y + 40)) {
    if (s.noCollide || s.h <= p.z + CFG.stepUp || s.h > p.z + 600 || s.kind === 'lantern' || s.kind === 'fire' || s.kind === 'pole' || s.kind === 'dummy') continue;
    let d, tx, ty, h = s.h;
    if (s.pads) {
      // великан: лезем по стволу до ближайшей ветки выше нас
      d = Math.hypot(p.x - s.x, p.y - s.y) - s.r;
      let best2 = null;
      for (const pd of s.pads) if (pd.z > p.z + CFG.stepUp && (!best2 || pd.z < best2.z)) best2 = pd;
      if (best2) { tx = best2.x; ty = best2.y; h = best2.z; } else { tx = s.x; ty = s.y; }
      const dot = ((s.x - p.x) * fx + (s.y - p.y) * fy) / (Math.hypot(s.x - p.x, s.y - p.y) || 1);
      if (dot < 0.1 && d > 4) continue;
      if (d < bd) { bd = d; best = { s, x: tx, y: ty, h }; }
      continue;
    }
    if (s.t === 'circle') {
      d = Math.hypot(p.x - s.x, p.y - s.y) - s.r;
      const k = Math.min(1, (s.topR || s.r) * 0.4 / (Math.hypot(p.x - s.x, p.y - s.y) || 1));
      tx = s.x + (p.x - s.x) * k; ty = s.y + (p.y - s.y) * k;
    } else {
      const cx = Math.max(s.x, Math.min(p.x, s.x + s.w)), cy = Math.max(s.y, Math.min(p.y, s.y + s.d));
      d = Math.hypot(p.x - cx, p.y - cy);
      tx = Math.max(s.x + 10, Math.min(s.x + s.w - 10, cx)); ty = Math.max(s.y + 10, Math.min(s.y + s.d - 10, cy));
      if (s.w < 20) tx = s.x + s.w / 2; if (s.d < 20) ty = s.y + s.d / 2;
    }
    const dot = ((tx - p.x) * fx + (ty - p.y) * fy) / (Math.hypot(tx - p.x, ty - p.y) || 1);
    if (dot < 0.1 && d > 4) continue;
    if (d < bd) { bd = d; best = { s, x: tx, y: ty, h }; }
  }
  return best;
}
