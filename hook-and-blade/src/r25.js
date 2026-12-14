// 2.5D: настоящая проекция высоты. Камера смотрит сверху под углом, и всё, что
// выше земли, отклоняется от центра экрана: верх дома справа от героя уезжает
// вправо и показывает западную стену, дерево вверху экрана тянется вверх.
//   X = x + z·(x − cx)/L,   Y = y − z + z·(y − cy)/L
// Горизонтальная плоскость на высоте z — это просто увеличенная в (1 + z/L) карта,
// поэтому стены, крыши и кроны остаются прямыми и не «ломаются».
import { C } from './config.js';
import { rng, RING, TOWER_H, GATE_Z0 } from './world.js';
import { createPainter } from './painter.js';
import { pose } from './colossus.js';

const OUT = C.outline, TAU = Math.PI * 2;
export const V = { cx: 0, cy: 0, iL: 1 / 1100, fx: 0, fy: 0, fz: 0, gy: 0 };
export function setView(cx, cy, L) { V.cx = cx; V.cy = cy; V.iL = L ? 1 / L : 0; }
// где герой: кроны над ним становятся прозрачными
export function setFocus(x, y, z) { const q = pr(x, y, z + 14); V.fx = q[0]; V.fy = q[1]; V.fz = z; V.gy = y; }
export function pr(x, y, z) { const k = z * V.iL; return [x + (x - V.cx) * k, y - z + (y - V.cy) * k]; }
export const sc = (z) => 1 + z * V.iL;
// насколько прозрачной сделать крону с центром (X, Y) и радиусом r на экране, если под ней герой
function fadeAt(X, Y, r, z) {
  if (z < V.fz + 24) return 1;
  const d = Math.hypot((X - V.fx) / (r * 1.05), (Y - V.fy) / (r * 0.85));
  return d < 0.55 ? 0.25 : d < 1 ? 0.25 + 0.75 * ((d - 0.55) / 0.45) : 1;
}
// Рисунок, у которого основание в (x, y), а высота идёт вверх по экрану,
// наклоняется так же, как настоящая вертикаль в этой точке.
export function billboard(ctx, x, y, z = 0) {
  const kx = (x - V.cx) * V.iL, ky = Math.min(0.8, (y - V.cy) * V.iL), q = pr(x, y, z);
  ctx.translate(q[0], q[1]); ctx.transform(1, 0, -kx, 1 - ky, 0, 0); ctx.translate(-x, -y);
}

// ---------- цвет ----------
const mixC = new Map();
export function mix(c, k) {
  const key = c + '|' + k;
  let r = mixC.get(key);
  if (r) return r;
  const n = parseInt(c.slice(1), 16);
  let R = (n >> 16) & 255, G = (n >> 8) & 255, B = n & 255;
  if (k < 1) { R *= k; G *= k; B *= k; } else { const t = k - 1; R += (255 - R) * t; G += (255 - G) * t; B += (255 - B) * t; }
  r = `rgb(${R | 0},${G | 0},${B | 0})`;
  mixC.set(key, r);
  return r;
}
const LIT = 1.07, DARK = 0.78; // запад освещён солнцем, восток в тени

// ---------- кэш спрайтов ----------
const cache = new Map();
let cScale = 1, cLw = 1.5;
export function dropSprites() { cache.clear(); }
export function setSpriteScale(s, lw) { if (Math.abs(s - cScale) > 1e-3 || lw !== cLw) { cache.clear(); cScale = s; cLw = lw; } }
// Спрайт рисуется один раз в своих координатах (x0..x1, y0..y1), потом ставится в (X, Y) с масштабом s
function sprite(P, key, x0, y0, x1, y1, fn, X, Y, s = 1) {
  let c = cache.get(key);
  if (!c) {
    const k = cScale * 1.15;
    c = document.createElement('canvas');
    c.width = Math.max(1, Math.ceil((x1 - x0) * k)); c.height = Math.max(1, Math.ceil((y1 - y0) * k));
    const g = c.getContext('2d');
    g.setTransform(k, 0, 0, k, -x0 * k, -y0 * k);
    const Q = createPainter(g, OUT); Q.lw = cLw;
    fn(Q, g);
    if (cache.size > 200) cache.delete(cache.keys().next().value);
    cache.set(key, c);
  }
  P.ctx.drawImage(c, X + x0 * s, Y + y0 * s, (x1 - x0) * s, (y1 - y0) * s);
}

// ---------- грани ----------
let fax = 0, fay = 0, fux = 1, fuy = 0;
function face(ax, ay, bx, by) { const l = Math.hypot(bx - ax, by - ay) || 1; fax = ax; fay = ay; fux = (bx - ax) / l; fuy = (by - ay) / l; return l; }
const F = (u, v) => pr(fax + fux * u, fay + fuy * u, v);
function fr(P, u0, v0, u1, v1, fill, o) { P.poly([F(u0, v0), F(u1, v0), F(u1, v1), F(u0, v1)], fill, o); }
function fl(P, u0, v0, u1, v1, c, w) { const a = F(u0, v0), b = F(u1, v1); P.line(a[0], a[1], b[0], b[1], c, w); }
function fp(P, pts, fill, o) { P.poly(pts.map((q) => F(q[0], q[1])), fill, o); }
function P3(P, pts, fill, o) { P.poly(pts.map((q) => pr(q[0], q[1], q[2])), fill, o); }
function L3(P, x0, y0, z0, x1, y1, z1, c, w) { const a = pr(x0, y0, z0), b = pr(x1, y1, z1); P.line(a[0], a[1], b[0], b[1], c, w); }

// Коробка: видимые грани (бок, перед, верх)
function box3(P, x, y, w, d, z0, z1, top, wall, o = 1) {
  if (x > V.cx) P3(P, [[x, y, z0], [x, y + d, z0], [x, y + d, z1], [x, y, z1]], mix(wall, LIT), o);
  else if (x + w < V.cx) P3(P, [[x + w, y + d, z0], [x + w, y, z0], [x + w, y, z1], [x + w, y + d, z1]], mix(wall, DARK), o);
  P3(P, [[x, y + d, z0], [x + w, y + d, z0], [x + w, y + d, z1], [x, y + d, z1]], wall, o);
  P3(P, [[x, y, z1], [x + w, y, z1], [x + w, y + d, z1], [x, y + d, z1]], top, o);
}

// Окно со ставнями на текущей грани: центр u, низ v
function windowF(P, u, v, lit, shutter, R) {
  if (shutter) { fr(P, u - 10, v, u - 5, v + 16, shutter, 1); fr(P, u + 5, v, u + 10, v + 16, shutter, 1); }
  fr(P, u - 5, v, u + 5, v + 16, lit ? C.windowLit : C.glass, 1);
  if (!lit) fl(P, u - 3, v + 12, u + 1, v + 12, C.glassLight, 1.4);
  fl(P, u, v, u, v + 16, C.timber, 1.1); fl(P, u - 5, v + 8, u + 5, v + 8, C.timber, 1);
  if (R !== undefined && R < 0.45) { fr(P, u - 8, v - 4, u + 8, v, C.wood, 1); for (let k = 0; k < 4; k++) { const q = F(u - 6 + k * 4, v + 1); P.disc(q[0], q[1], 1.9, ['#e2423b', '#f6c47c', '#e98bb0', '#f4efe6'][k]); } }
}
function door(P, u, lit) {
  fp(P, [[u - 9, 0], [u - 9, 23], [u - 6, 28], [u, 30], [u + 6, 28], [u + 9, 23], [u + 9, 0]], C.door, 1);
  fl(P, u, 0, u, 29, C.doorDark, 1.2);
  const q = F(u + 4, 13); P.disc(q[0], q[1], 1.3, C.metal);
  if (lit) { const g = F(u, 31); P.glow(g[0], g[1], 14, C.lantern, 0.25); }
}

// Фасад трактира: широкая дверь посередине, вывеска с кружкой, фонари
function tavernFront(P, w, fh, lit) {
  const u = w / 2;
  fp(P, [[u - 13, 0], [u - 13, 28], [u - 8, 34], [u, 36], [u + 8, 34], [u + 13, 28], [u + 13, 0]], C.door, 1);
  fl(P, u, 0, u, 35, C.doorDark, 1.4);
  for (const k of [-1, 1]) { const q = F(u + k * 4, 15); P.disc(q[0], q[1], 1.4, C.metal); }
  for (const lu of [u - 34, u + 34]) windowF(P, lu, 10, true, null);
  fr(P, u - 30, fh - 4, u + 30, fh + 12, C.woodDark, 1);
  fr(P, u - 27, fh - 1, u + 27, fh + 9, '#e8c890', 1);
  const m = F(u - 14, fh + 4); P.rrect(m[0] - 3, m[1] - 4, 6, 7, 1, '#e8a33a', 1); P.disc(m[0], m[1] - 4.5, 2.6, '#fffaf0');
  const ctx = P.ctx, t = F(u + 6, fh + 4);
  ctx.font = '900 6px Inter, system-ui, sans-serif'; ctx.fillStyle = '#5a3b2a'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
  ctx.fillText('КОТЁЛ', t[0], t[1]); ctx.textAlign = 'left';
  for (const lu of [u - 18, u + 18]) { const q = F(lu, 40); P.disc(q[0], q[1], 2.6, C.lantern, 1); P.glow(q[0], q[1], 16, C.lantern, lit ? 0.5 : 0.25); }
}

// =================== ЗДАНИЯ ===================
export function drawBuilding(P, b, t) {
  switch (b.kind) {
    case 'house': return house(P, b);
    case 'cottage': return cottage(P, b);
    case 'church': return church(P, b, t);
    case 'barracks': return barracks(P, b, t);
    case 'crypt': return crypt(P, b);
    case 'ruin': return ruin(P, b);
  }
}

// Двускатная крыша: конёк вдоль x. back → стены → front.
function gable(P, b, rh, ov, roof, roofDark, wallC, sideFn, frontFn, extra) {
  const x0 = b.x, x1 = b.x + b.w, y0 = b.y, y1 = b.y + b.d, h = b.h, ym = (y0 + y1) / 2, xm = (x0 + x1) / 2;
  if (pr(xm, ym, h + rh)[1] > pr(xm, y0 - ov, h)[1] + 0.5)
    P3(P, [[x0 - ov, y0 - ov, h - 3], [x1 + ov, y0 - ov, h - 3], [x1 + ov, ym, h + rh], [x0 - ov, ym, h + rh]], mix(roof, 1.14), 1);
  // боковая стена с фронтоном
  const west = x0 > V.cx, east = x1 < V.cx;
  if (west || east) {
    const sx = west ? x0 : x1, l = face(sx, west ? y0 : y1, sx, west ? y1 : y0);
    const c = mix(wallC, west ? LIT : DARK);
    fp(P, [[0, 0], [l, 0], [l, h], [l / 2, h + rh], [0, h]], c, 1);
    sideFn && sideFn(l, west);
    // торец крыши
    const e = west ? x0 - ov : x1 + ov;
    P3(P, [[e, y0 - ov, h - 3], [e, ym, h + rh], [e, y1 + ov, h - 3], [e, y1 + ov, h - 7], [e, ym, h + rh - 4], [e, y0 - ov, h - 7]], mix(roofDark, west ? 1 : 0.8), 1);
  }
  face(x0, y1, x1, y1);
  frontFn();
  fr(P, 0, 0, b.w, 4, 'rgba(42,34,54,0.18)');
  // передний скат
  P3(P, [[x0 - ov, y1 + ov, h - 4], [x1 + ov, y1 + ov, h - 4], [x1 + ov, ym, h + rh], [x0 - ov, ym, h + rh]], roof, 1);
  const n = Math.max(3, Math.round(rh / 7));
  for (let i = 1; i < n; i++) {
    const k = i / n, y = y1 + ov + (ym - y1 - ov) * k, z = h - 4 + (rh + 4) * k;
    L3(P, x0 - ov + 1, y, z, x1 + ov - 1, y, z, roofDark, 1);
  }
  L3(P, x0 - ov, ym, h + rh, x1 + ov, ym, h + rh, mix(roofDark, 0.85), 3);
  L3(P, x0 - ov, y1 + ov, h - 4, x1 + ov, y1 + ov, h - 4, mix(roofDark, 0.8), 2.2);
  extra && extra(ym, h + rh, y1 + ov, h - 4);
}

function house(P, b) {
  const R = rng(Math.floor(b.seed * 1e6) + 1), pick = (a) => a[Math.floor(R() * a.length)];
  const plaster = pick(C.plaster), [roof, roofDark] = pick(C.roofs), shutter = pick(C.shutters);
  const stone = R() < 0.5, w = b.w, h = b.h, lit = b.lit;
  const chU = w * (0.25 + R() * 0.5), dU = w * (0.2 + R() * 0.55), sign = R() < 0.3, signC = pick(['#c43c3c', '#e8a33a', '#3d5878']);
  const fr0 = [R(), R(), R(), R(), R(), R()];
  const fh = h * 0.42, floors = h > 95 ? 2 : 1, fhU = (h - fh) / floors;
  const nw = Math.max(1, Math.floor(w / 40));
  gable(P, b, b.d * 0.46, 7, roof, roofDark, plaster,
    (l, west) => {
      if (stone) { fr(P, 0, 0, l, fh, mix(C.stone, west ? LIT : DARK), 1); }
      fl(P, 1, fh, l - 1, fh, C.timber, 2.4); fl(P, 1, 2, 1, h, C.timber, 2.4); fl(P, l - 1, 2, l - 1, h, C.timber, 2.4);
      fl(P, 1, h - 1, l - 1, h - 1, C.timber, 2.4);
      if (l > 60) windowF(P, l / 2, fh + fhU * 0.3, lit, null);
      const q = F(l / 2, h + b.d * 0.22); P.disc(q[0], q[1], 3.5, C.timber, 1);
    },
    () => {
      fr(P, 0, 0, w, fh, stone ? C.stone : plaster, 1);
      if (stone) for (let v = 8; v < fh; v += 8) fl(P, 1, v, w - 1, v, C.stoneLine, 0.8);
      fr(P, -3, fh, w + 3, h, plaster, 1);
      fr(P, -3, fh - 2, w + 3, fh + 2, C.timber, 1);
      const posts = Math.max(2, Math.round(w / 26)), step = (w + 2) / posts;
      for (let i = 0; i <= posts; i++) fl(P, -1 + i * step, fh + 2, -1 + i * step, h - 1, C.timber, 2.6);
      for (let f = 1; f < floors; f++) fl(P, -3, fh + fhU * f, w + 3, fh + fhU * f, C.timber, 2.6);
      for (let i = 0; i < posts; i += 2) for (let f = 0; f < floors; f++) fl(P, -1 + i * step, fh + fhU * f + 2, -1 + (i + 1) * step, fh + fhU * (f + 1) - 2, C.timber, 2);
      fl(P, -3, h - 1, w + 3, h - 1, C.timber, 2.6);
      for (let f = 0; f < floors; f++) for (let i = 0; i < nw; i++) windowF(P, (w / nw) * (i + 0.5), fh + fhU * f + fhU * 0.5 - 8, lit && (i + f) % 2 === 0, shutter, fr0[(i + f * 2) % 6]);
      if (b.tavern) { tavernFront(P, w, fh, lit); return; }
      door(P, dU, lit);
      const lu = dU > w / 2 ? 18 : w - 18;
      if (Math.abs(lu - dU) > 28) windowF(P, lu, fh - 22, lit, null);
      if (sign) { const su = dU + (dU > w / 2 ? -22 : 22); fl(P, su - 8, fh - 2, su + 8, fh - 2, C.metalDark, 1.6); fr(P, su - 8, fh - 14, su + 8, fh - 3, C.woodLight, 1); const q = F(su, fh - 8.5); P.disc(q[0], q[1], 3, signC); }
    },
    (ym, zr, ye, ze) => {
      if (w > 120) { // слуховое окно на скате
        const xm = b.x + w / 2, at = (k, du) => { const y = ye + (ym - ye) * k, z = ze + (zr - ze) * k; return pr(xm + du, y, z); };
        P.poly([at(0.15, -12), at(0.15, 12), at(0.65, 12), at(0.75, 0), at(0.65, -12)], plaster, 1);
        P.poly([at(0.22, -6), at(0.22, 6), at(0.55, 6), at(0.55, -6)], lit ? C.windowLit : C.glass, 1);
      }
      box3(P, b.x + chU - 5, ym - 5, 10, 10, zr - 14, zr + 16, C.stoneDark, C.stone);
      box3(P, b.x + chU - 7, ym - 7, 14, 14, zr + 16, zr + 19, C.metalDark, C.metal);
      b.chimney = { x: b.x + chU, y: ym, z: zr + 22 };
    });
}

function cottage(P, b) {
  const R = rng(Math.floor(b.seed * 1e6) + 3);
  const w = b.w, h = b.h, wall = b.mossy ? '#cfc6b0' : C.plaster[Math.floor(R() * C.plaster.length)];
  const dU = w * (0.3 + R() * 0.4), chim = R() < 0.6, lit = b.lit;
  const rh = b.d * 0.62, ov = 9;
  gable(P, b, rh, ov, C.thatch, C.thatchDark, wall,
    (l) => { fl(P, 1, 2, 1, h, C.timber, 3); fl(P, l - 1, 2, l - 1, h, C.timber, 3); fl(P, 1, h * 0.5, l - 1, h * 0.5, C.timber, 2); },
    () => {
      fr(P, 0, 0, w, h, wall, 1);
      fl(P, 1, 2, 1, h, C.timber, 3); fl(P, w - 1, 2, w - 1, h, C.timber, 3); fl(P, 0, h * 0.5, w, h * 0.5, C.timber, 2);
      fp(P, [[dU - 8, 0], [dU - 8, 18], [dU - 4, 23], [dU + 4, 23], [dU + 8, 18], [dU + 8, 0]], C.door, 1);
      const wu = dU > w / 2 ? 18 : w - 18;
      windowF(P, wu, h - 22, lit, null);
      if (b.mossy) { const q = F(w * 0.2, 6); P.ellipse(q[0], q[1], 12, 4, C.moss); }
    },
    (ym, zr, ye, ze) => {
      // солома: штрихи и бахрома
      const x0 = b.x - ov, x1 = b.x + w + ov;
      for (let x = x0 + 5; x < x1 - 2; x += 7) L3(P, x, ye, ze + 1, x + 1, ym + (ye - ym) * 0.15, ze + (zr - ze) * 0.85, C.thatchDark, 1);
      P3(P, [[x0, ye, ze], [x1, ye, ze], [x1, ye, ze + 5], [x0, ye, ze + 5]], C.thatchDark, 1);
      if (b.mossy) { const q = pr(b.x + w * 0.3, (ym + ye) / 2, (zr + ze) / 2); P.ellipse(q[0], q[1], 14, 5, C.moss); }
      if (chim) { box3(P, b.x + w * 0.75 - 4, ym - 4, 8, 8, zr - 10, zr + 12, C.stoneDark, C.stone); b.chimney = { x: b.x + w * 0.75, y: ym, z: zr + 16 }; }
    });
}

function church(P, b, t) {
  const w = b.w, h = b.h, lit = b.lit, slate = '#5d6579', slateD = '#474e60';
  gable(P, b, b.d * 0.5, 6, slate, slateD, C.stoneLight,
    (l) => { for (let v = 10; v < h; v += 10) fl(P, 1, v, l - 1, v, C.stoneLine, 0.7); fp(P, [[l / 2 - 8, 40], [l / 2 - 8, 76], [l / 2, 86], [l / 2 + 8, 76], [l / 2 + 8, 40]], lit ? C.windowLit : C.glass, 1); },
    () => {
      fr(P, 0, 0, w, h, C.stoneLight, 1);
      for (let v = 10; v < h; v += 10) fl(P, 1, v, w - 1, v, C.stoneLine, 0.7);
      for (const u of [26, w - 26]) { fp(P, [[u - 8, 48], [u - 8, 88], [u, 98], [u + 8, 88], [u + 8, 48]], lit ? C.windowLit : C.glass, 1); fl(P, u, 50, u, 96, C.stoneLine, 1); }
      for (const u of [4, w - 4]) fr(P, u - 4, 0, u + 4, h - 10, C.stone, 1);
    });
  // колокольня у фасада
  const cx = b.x + w / 2, tx = cx - 27, ty = b.y + b.d - 48, tH = 230;
  box3(P, tx, ty, 54, 54, 0, tH, C.stoneLight, C.stone);
  face(tx, ty + 54, tx + 54, ty + 54);
  for (let v = 12; v < tH; v += 12) fl(P, 1, v, 53, v, C.stoneLine, 0.7);
  fp(P, [[11, 0], [11, 34], [17, 44], [27, 48], [37, 44], [43, 34], [43, 0]], C.door, 1); fl(P, 27, 0, 27, 47, C.doorDark, 1.4);
  fp(P, [[19, 120], [19, 150], [27, 158], [35, 150], [35, 120]], '#2a2430', 1);
  for (let v = 124; v < 150; v += 6) fl(P, 20, v, 34, v, C.metalDark, 1.2);
  const cq = F(27, 196), cr = 15 * sc(196);
  P.disc(cq[0], cq[1], cr, '#f4efe6', 1); P.disc(cq[0], cq[1], 1.8, OUT);
  const a = t * 0.05;
  P.line(cq[0], cq[1], cq[0] + Math.cos(a) * cr * 0.75, cq[1] + Math.sin(a) * cr * 0.75, OUT, 1.6);
  P.line(cq[0], cq[1], cq[0] + Math.cos(a * 12) * cr * 0.5, cq[1] + Math.sin(a * 12) * cr * 0.5, OUT, 1.6);
  // площадка: зубцы, столбы, колокол, шпиль
  for (const [mx, my] of [[tx, ty], [tx + 46, ty], [tx, ty + 46], [tx + 46, ty + 46]]) box3(P, mx, my, 8, 8, tH, tH + 10, C.stoneLight, C.stone);
  const bq = pr(cx, ty + 27, tH + 26), bs = sc(tH + 26);
  P.poly([[bq[0] - 9 * bs, bq[1] + 10 * bs], [bq[0] - 7 * bs, bq[1] - 6 * bs], [bq[0], bq[1] - 10 * bs], [bq[0] + 7 * bs, bq[1] - 6 * bs], [bq[0] + 9 * bs, bq[1] + 10 * bs]], '#b08a3a', 1);
  for (const [px, py] of [[tx + 3, ty + 3], [tx + 51, ty + 3], [tx + 3, ty + 51], [tx + 51, ty + 51]]) L3(P, px, py, tH + 10, px, py, tH + 44, OUT, 4), L3(P, px, py, tH + 10, px, py, tH + 44, C.stone, 2.2);
  const ap = [cx, ty + 27, tH + 160], s0 = tH + 42, c4 = [[tx - 3, ty - 3], [tx + 57, ty - 3], [tx + 57, ty + 57], [tx - 3, ty + 57]];
  const tri = (i, j, col) => P3(P, [[c4[i][0], c4[i][1], s0], [c4[j][0], c4[j][1], s0], ap], col, 1);
  tri(0, 1, mix(slate, 1.15));
  if (cx > V.cx) { tri(1, 2, mix(slate, 0.8)); tri(3, 0, mix(slate, 1.08)); } else { tri(3, 0, mix(slate, 1.08)); tri(1, 2, mix(slate, 0.8)); }
  tri(2, 3, slate);
  const tip = pr(ap[0], ap[1], ap[2]);
  P.line(tip[0], tip[1], tip[0], tip[1] - 16, OUT, 2); P.line(tip[0] - 5, tip[1] - 11, tip[0] + 5, tip[1] - 11, OUT, 2);
}

function barracks(P, b, t) {
  const w = b.w, h = b.h, lit = b.lit;
  gable(P, b, b.d * 0.4, 8, '#5d6579', '#474e60', C.stone,
    (l) => { for (let v = 10; v < h; v += 10) fl(P, 1, v, l - 1, v, C.stoneLine, 0.7); },
    () => {
      fr(P, 0, 0, w, h, C.stone, 1);
      for (let v = 10; v < h; v += 10) fl(P, 1, v, w - 1, v, C.stoneLine, 0.7);
      for (let i = 0; i < 6; i++) { const u = 30 + i * 62; if (Math.abs(u - w / 2) < 40) continue; fr(P, u - 7, h - 44, u + 7, h - 22, lit ? C.windowLit : C.glass, 1); fr(P, u - 9, h - 22, u + 9, h - 18, C.stoneDark, 1); }
      fp(P, [[w / 2 - 20, 0], [w / 2 - 20, 40], [w / 2, 54], [w / 2 + 20, 40], [w / 2 + 20, 0]], C.doorDark, 1);
    });
  const ctx = P.ctx;
  for (const bx of [b.x + w / 2 - 70, b.x + w / 2 + 70]) { ctx.save(); billboard(ctx, bx, b.y + b.d + 1); banner(P, bx, b.y + b.d - h + 6, 26, 52, t); ctx.restore(); }
}

function crypt(P, b) {
  const x0 = b.x, x1 = b.x + b.w, y0 = b.y, y1 = b.y + b.d, h = b.h, xm = (x0 + x1) / 2, rh = 26;
  const wS = () => P3(P, [[x0 - 5, y0, h - 2], [x0 - 5, y1 + 4, h - 2], [xm, y1 + 4, h + rh], [xm, y0, h + rh]], C.stoneLight, 1);
  const eS = () => P3(P, [[x1 + 5, y0, h - 2], [x1 + 5, y1 + 4, h - 2], [xm, y1 + 4, h + rh], [xm, y0, h + rh]], C.stone, 1);
  if (x0 > V.cx) box3(P, x0, y0, b.w, b.d, 0, h, C.stoneDark, C.stone, 1); else box3(P, x0, y0, b.w, b.d, 0, h, C.stoneDark, C.stone, 1);
  if (xm > V.cx) { eS(); wS(); } else { wS(); eS(); }
  face(x0, y1, x1, y1);
  for (let v = 10; v < h; v += 10) fl(P, 1, v, b.w - 1, v, C.stoneLine, 0.7);
  fp(P, [[-6, h], [b.w + 6, h], [b.w / 2, h + rh]], C.stoneLight, 1);
  fp(P, [[b.w / 2 - 14, 0], [b.w / 2 - 14, 34], [b.w / 2, 44], [b.w / 2 + 14, 34], [b.w / 2 + 14, 0]], '#1e1a24', 1);
  const q = F(14, h - 4); P.ellipse(q[0], q[1], 12, 5, C.moss);
}

function ruin(P, b) {
  const R = rng(Math.floor(b.seed * 1e6) + 5);
  const x0 = b.x, x1 = b.x + b.w, y0 = b.y, y1 = b.y + b.d, h = b.h, t = 7;
  const wall = b.plain ? C.stone : '#8a7f72', dark = b.plain ? C.stoneDark : '#4a403a';
  const tops = []; for (let i = 0; i <= 8; i++) tops.push(h - (i % 2 ? R() * 16 : R() * 5));
  if (!b.plain) P3(P, [[x0, y0, 0], [x1, y0, 0], [x1, y1, 0], [x0, y1, 0]], '#3a322e');
  // задняя стена изнутри
  face(x0, y0 + t, x1, y0 + t);
  fp(P, [[0, 0], ...tops.map((v, i) => [(b.w * i) / 8, v]), [b.w, 0]], mix(wall, 0.75), 1);
  // боковые стены: верх
  for (const sx of [x0, x1 - t]) { box3(P, sx, y0, t, b.d, 0, h * 0.8, mix(wall, 1.1), mix(wall, 0.9), 1); }
  face(x0, y1, x1, y1);
  fp(P, [[0, 0], ...tops.map((v, i) => [(b.w * i) / 8, v * 0.9]), [b.w, 0]], wall, 1);
  for (let v = 10; v < h * 0.8; v += 9) fl(P, 2, v, b.w - 2, v, dark, 0.8);
  if (!b.plain) { const q = F(b.w * 0.3, h * 0.45); P.ellipse(q[0], q[1], 8, 10, '#2e2622'); const q2 = F(b.w * 0.7, h * 0.3); P.ellipse(q2[0], q2[1], 6, 8, '#2e2622'); }
  else { const q = F(b.w * 0.4, h * 0.7); P.ellipse(q[0], q[1], 10, 4, C.moss); }
}

export function banner(P, x, y, w, h, t) {
  const s = Math.sin(t * 2 + x) * 2;
  P.poly([[x - w / 2, y], [x + w / 2, y], [x + w / 2 + s, y + h], [x, y + h - 9], [x - w / 2 + s, y + h]], C.banner, 1);
  P.line(x - w / 2 - 3, y, x + w / 2 + 3, y, C.woodDark, 2.5);
  emblem(P, x + s * 0.5, y + h * 0.42, w * 0.32);
}
export function emblem(P, x, y, s) {
  P.poly([[x, y - s * 0.3], [x + s, y - s * 0.75], [x + s * 0.45, y + s * 0.05], [x + s * 0.25, y + s * 0.65], [x, y + s * 0.3], [x - s * 0.25, y + s * 0.65], [x - s * 0.45, y + s * 0.05], [x - s, y - s * 0.75]], C.emblem);
  P.line(x, y + s * 0.3, x, y + s, C.emblem, s * 0.18);
}

// =================== СТЕНЫ ===================
const WT = RING.t, WH = RING.h;
export { TOWER_H };
function merlonsX(P, x0, x1, y, z) { for (let x = x0 + 6; x < x1 - 14; x += 30) box3(P, x, y, 16, 10, z, z + 12, C.stoneLight, C.stone); }
function merlonsY(P, x, y0, y1, z) { for (let y = y0 + 6; y < y1 - 14; y += 30) box3(P, x, y, 10, 16, z, z + 12, C.stoneLight, C.stone); }
function bricksF(P, l, h) {
  for (let r = 0, v = 14; v < h - 4; r++, v += 14) {
    fl(P, 0, v, l, v, C.stoneLine, 1);
    for (let u = (r % 2) * 20 + 10; u < l; u += 40) fl(P, u, v, u, Math.min(v + 14, h), C.stoneLine, 0.9);
  }
}
export function drawHWall(P, o, t) {
  const x0 = o.x0, x1 = x0 + o.w, y0 = o.wy, y1 = y0 + WT;
  merlonsX(P, x0, x1, y0, WH);
  P3(P, [[x0, y0, WH], [x1, y0, WH], [x1, y1, WH], [x0, y1, WH]], C.stoneLight);
  L3(P, x0, y0, WH, x1, y0, WH, OUT, P.lw);
  if (o.eL && x0 > V.cx) { face(x0, y0, x0, y1); fr(P, 0, 0, WT, WH, mix(C.stone, LIT), 1); bricksF(P, WT, WH); }
  if (o.eR && x1 < V.cx) { face(x1, y1, x1, y0); fr(P, 0, 0, WT, WH, mix(C.stone, DARK), 1); bricksF(P, WT, WH); }
  face(x0, y1, x1, y1);
  fr(P, 0, 0, o.w, WH, C.stone);
  bricksF(P, o.w, WH);
  fr(P, 0, 0, o.w, 8, C.stoneDark);
  fl(P, 0, 0, o.w, 0, OUT, P.lw); fl(P, 0, WH, o.w, WH, OUT, P.lw);
  if (o.eL) fl(P, 0, 0, 0, WH, OUT, P.lw);
  if (o.eR) fl(P, o.w, 0, o.w, WH, OUT, P.lw);
  merlonsX(P, x0, x1, y1 - 10, WH);
  const ctx = P.ctx;
  for (let bx = Math.ceil((x0 + 120) / 500) * 500 - 120; bx < x1 - 30; bx += 500) if (bx > x0 + 30) { ctx.save(); billboard(ctx, bx, y1); banner(P, bx, y1 - WH + 26, 46, 110, t); ctx.restore(); }
}
export function drawVWall(P, o) {
  const x0 = o.wx, x1 = x0 + WT, y0 = o.y0, y1 = y0 + o.d;
  if (x0 > V.cx) { face(x0, y0, x0, y1); fr(P, 0, 0, o.d, WH, mix(C.stone, LIT)); bricksF(P, o.d, WH); fl(P, 0, WH, o.d, WH, OUT, P.lw); fl(P, 0, 0, o.d, 0, OUT, P.lw); }
  else if (x1 < V.cx) { face(x1, y1, x1, y0); fr(P, 0, 0, o.d, WH, mix(C.stone, DARK)); bricksF(P, o.d, WH); fl(P, 0, WH, o.d, WH, OUT, P.lw); fl(P, 0, 0, o.d, 0, OUT, P.lw); }
  P3(P, [[x0, y0, WH], [x1, y0, WH], [x1, y1, WH], [x0, y1, WH]], C.stoneLight);
  L3(P, x0, y0, WH, x0, y1, WH, OUT, P.lw); L3(P, x1, y0, WH, x1, y1, WH, OUT, P.lw);
  merlonsY(P, x0, y0, y1, WH); merlonsY(P, x1 - 10, y0, y1, WH);
  if (o.face) { face(x0, y1, x1, y1); fr(P, 0, 0, WT, WH, C.stone, 1); bricksF(P, WT, WH); }
}
// арка ворот с опущенной наполовину решёткой; AH — верх свода
const AH = GATE_Z0 - 8;
function arch(P, w, bar) {
  fp(P, [[2, 0], [2, AH - 30], [15, AH - 6], [w / 2, AH + 8], [w - 15, AH - 6], [w - 2, AH - 30], [w - 2, 0]], C.stoneDark, 1);
  fp(P, [[8, 0], [8, AH - 30], [20, AH - 12], [w / 2, AH], [w - 20, AH - 12], [w - 8, AH - 30], [w - 8, 0]], '#2a2430', 1);
  for (let u = 16; u < w - 10; u += 12) fl(P, u, AH - 44, u, AH - 6, C.metal, 2.5);
  if (bar) fl(P, 12, AH - 44, w - 12, AH - 44, C.metal, 2.5);
  for (let u = 16; u < w - 10; u += 12) fl(P, u - 2, AH - 44, u + 2, AH - 52, C.metal, 2);
}
export function drawGate(P, o) {
  const x0 = o.gx, w = o.w, y0 = o.gy, y1 = y0 + WT;
  P3(P, [[x0, y0, WH], [x0 + w, y0, WH], [x0 + w, y1, WH], [x0, y1, WH]], C.stoneLight, 1);
  face(x0, y1, x0 + w, y1);
  fr(P, 0, 0, w, WH, C.stone, 1);
  bricksF(P, w, WH);
  arch(P, w, true);
  merlonsX(P, x0 - 4, x0 + w + 4, y1 - 10, WH);
  const ctx = P.ctx; ctx.save(); billboard(ctx, x0 + w / 2, y1); emblem(P, x0 + w / 2, y1 - (AH + WH) / 2 - 6, 15); ctx.restore();
}
export function drawVGate(P, o) {
  const x0 = o.wx, x1 = x0 + WT, y0 = o.y0, y1 = y0 + o.d;
  const side = x0 > V.cx ? 0 : x1 < V.cx ? 1 : -1;
  if (side >= 0) {
    const sx = side ? x1 : x0, l = face(sx, side ? y1 : y0, sx, side ? y0 : y1);
    fr(P, 0, 0, l, WH, mix(C.stone, side ? DARK : LIT), 1); bricksF(P, l, WH);
    arch(P, l, false);
  }
  P3(P, [[x0, y0, WH], [x1, y0, WH], [x1, y1, WH], [x0, y1, WH]], C.stoneLight, 1);
}

// Цилиндр (башня): тело, кольца кладки, тень справа, верх
function cylinder(P, x, y, r, h, body, top, ringC) {
  const ctx = P.ctx, T = pr(x, y, h), rt = r * sc(h), N = 14;
  const pts = [];
  for (let i = 0; i <= N; i++) { const a = (Math.PI * i) / N; pts.push([x + Math.cos(a) * r, y + Math.sin(a) * r]); }
  pts.push([T[0] - rt, T[1]], [T[0] + rt, T[1]]);
  P.poly(pts, body, 1);
  const sh = []; for (let i = 0; i <= 5; i++) { const a = (0.95 * i) / 5; sh.push([x + Math.cos(a) * r, y + Math.sin(a) * r]); }
  for (let i = 5; i >= 0; i--) { const a = (0.95 * i) / 5; sh.push([T[0] + Math.cos(a) * rt, T[1] + Math.sin(a) * rt]); }
  P.poly(sh, 'rgba(42,34,54,0.16)');
  const lt = []; for (let i = 0; i <= 4; i++) { const a = Math.PI - 0.25 - (0.5 * i) / 4; lt.push([x + Math.cos(a) * r, y + Math.sin(a) * r]); }
  for (let i = 4; i >= 0; i--) { const a = Math.PI - 0.25 - (0.5 * i) / 4; lt.push([T[0] + Math.cos(a) * rt, T[1] + Math.sin(a) * rt]); }
  P.poly(lt, 'rgba(255,250,240,0.14)');
  ctx.strokeStyle = ringC; ctx.lineWidth = 0.9;
  for (let z = 18; z < h - 4; z += 18) { const q = pr(x, y, z), rr = r * sc(z); ctx.beginPath(); ctx.arc(q[0], q[1], rr, 0.05, Math.PI - 0.05); ctx.stroke(); }
  P.disc(T[0], T[1], rt, top, 1);
  return { T, rt };
}
export function drawTower(P, x, y, t) {
  const h = TOWER_H, r = 54;
  const { T, rt } = cylinder(P, x, y, r, h, C.stone, C.stoneLight, C.stoneLine);
  P.disc(T[0], T[1], rt - 9 * sc(h), C.stone);
  for (const z of [70, 150, 230]) { const q = pr(x, y + r, z), s = sc(z); P.rect(q[0] - 3.5 * s, q[1] - 20 * s, 7 * s, 20 * s, '#2e2a2b', 1); }
  for (let i = 0; i < 12; i++) {
    const a = (i / 12) * TAU, mx = x + Math.cos(a) * (r - 6), my = y + Math.sin(a) * (r - 6);
    if (Math.sin(a) < 0) box3(P, mx - 5, my - 5, 10, 10, h, h + 11, C.stoneLight, C.stone);
  }
  for (let i = 0; i < 12; i++) {
    const a = (i / 12) * TAU, mx = x + Math.cos(a) * (r - 6), my = y + Math.sin(a) * (r - 6);
    if (Math.sin(a) >= 0) box3(P, mx - 5, my - 5, 10, 10, h, h + 11, C.stoneLight, C.stone);
  }
  const p0 = pr(x, y, h), p1 = pr(x, y, h + 54);
  P.line(p0[0], p0[1], p1[0], p1[1], OUT, 2);
  P.poly([[p1[0], p1[1]], [p1[0] + 22 + Math.sin(t * 3 + x) * 3, p1[1] + 6], [p1[0] + 2, p1[1] + 14]], C.banner, 1);
}
export function drawWatchtower(P, x, y) {
  const h = 300, r = 46;
  const { T, rt } = cylinder(P, x, y, r, h, C.stoneDark, C.stone, '#7a7262');
  P.disc(T[0], T[1], rt - 8 * sc(h), '#7a7262');
  for (const z of [60, 140, 220]) { const q = pr(x, y + r, z), s = sc(z); P.rect(q[0] - 4 * s, q[1] - 22 * s, 8 * s, 22 * s, '#2a2430', 1); }
  const m = pr(x - r * 0.6, y + r * 0.8, 150); P.ellipse(m[0], m[1], 10, 26, C.moss);
  for (let i = 0; i < 9; i++) {
    const a = (i / 9) * TAU; if (i === 2 || i === 6) continue;
    const mx = x + Math.cos(a) * (r - 6), my = y + Math.sin(a) * (r - 6);
    box3(P, mx - 6, my - 6, 12, 12, h, h + 8 + (i % 3) * 7, C.stone, C.stoneDark);
  }
}

// =================== ДЕРЕВЬЯ ===================
const LEAF = { oak: [C.leaf, C.leafDark, C.leafLight], autumn: [C.leafAutumn, C.leafAutumnDark, C.leafAutumnLight], birch: [C.birch, C.birchDark, '#b6d97e'], giant: ['#3f6e4a', '#2b5036', '#6f9f5c'] };
// Пушистая крона: силуэт с одной общей обводкой, тень снизу-справа, блики сверху-слева
function clump(Q, g, cx, cy, r, cols, seed, flat = 1) {
  const R = rng(seed), [base, dark, light] = cols;
  const circ = [[cx, cy, r * 0.7]];
  const n = 8;
  for (let i = 0; i < n; i++) { const a = (i / n) * TAU + R() * 0.5, d = r * (0.42 + R() * 0.14); circ.push([cx + Math.cos(a) * d, cy + Math.sin(a) * d * flat, r * (0.38 + R() * 0.16)]); }
  const path = () => { g.beginPath(); for (const [x, y, rr] of circ) { g.moveTo(x + rr, y); g.ellipse(x, y, rr, rr * Math.max(flat, 0.75), 0, 0, TAU); } };
  path(); g.lineJoin = 'round'; g.lineWidth = Q.lw * 2; g.strokeStyle = OUT; g.stroke(); g.fillStyle = base; g.fill();
  g.save(); path(); g.clip();
  g.fillStyle = dark; g.beginPath(); g.ellipse(cx + r * 0.32, cy + r * 0.62 * flat, r * 1.0, r * 0.62 * flat, -0.25, 0, TAU); g.fill();
  g.fillStyle = light;
  for (const [x, y, rr] of circ) if (y < cy + r * 0.05 && x < cx + r * 0.35) { g.beginPath(); g.ellipse(x - rr * 0.22, y - rr * 0.3 * flat, rr * 0.5, rr * 0.42, 0, 0, TAU); g.fill(); }
  g.strokeStyle = dark; g.lineWidth = Q.lw * 0.9;
  for (let i = 1; i < circ.length; i += 2) { const [x, y, rr] = circ[i]; g.beginPath(); g.ellipse(x, y, rr * 0.82, rr * 0.82 * Math.max(flat, 0.75), 0, 0.35, 2.5); g.stroke(); }
  for (let i = 0; i < 22; i++) {
    const a = R() * TAU, d = Math.sqrt(R()) * r * 0.95, x = cx + Math.cos(a) * d, y = cy + Math.sin(a) * d * flat;
    g.fillStyle = y < cy ? light : dark; g.beginPath(); g.ellipse(x, y, r * 0.07 + 1, r * 0.04 + 0.8, -0.6, 0, TAU); g.fill();
  }
  g.restore();
}
function trunk(Q, h, w, col, birch) {
  Q.poly([[-w * 0.7, 2], [-w * 0.5, -h * 0.4], [-w * 0.42, -h], [w * 0.42, -h], [w * 0.5, -h * 0.4], [w * 0.7, 2]], col, 1);
  Q.poly([[w * 0.1, 0], [w * 0.2, -h], [w * 0.42, -h], [w * 0.5, -h * 0.4], [w * 0.7, 2]], 'rgba(42,34,54,0.22)');
  if (birch) for (let y = -h + 6; y < -4; y += 7) Q.line(-w * 0.45, y, -w * 0.05, y + 1.5, OUT, 1.2);
  else Q.line(-w * 0.15, -4, -w * 0.1, -h * 0.7, mix(col, 0.75), 1);
}
function treeArt(Q, g, o) {
  const r = o.r || 24, h = o.h, type = o.type, seed = (o.v || 0) * 131 + r;
  if (type === 'pine') {
    trunk(Q, 26, 9, C.trunk);
    const tiers = 4, top = -h;
    const tierPts = (i) => { const yb = -16 - i * (h - 16) * 0.2, yt = yb - (h - 16) * 0.42, ww = (h * 0.3) * (1 - i * 0.18), pts = [[0, Math.max(yt, top)]]; const teeth = 5; for (let k = 0; k <= teeth; k++) { const x = ww - (2 * ww * k) / teeth; pts.push([x, yb + (k % 2 ? -5 : 2)]); } return pts; };
    for (let i = 0; i < tiers; i++) {
      const pts = tierPts(i);
      Q.poly(pts, i % 2 ? C.pineDark : C.pine, 1);
      Q.poly([pts[0], ...pts.slice(1, 4)], 'rgba(255,255,255,0)');
      Q.poly([[0, pts[0][1]], [pts[pts.length - 1][0] * 0.35, pts[pts.length - 1][1] - 4], [pts[pts.length - 1][0], pts[pts.length - 1][1]]], C.pineLight);
      Q.poly([[0, pts[0][1]], [pts[1][0], pts[1][1]], [pts[2][0], pts[2][1]], [0, pts[2][1] - 4]], 'rgba(30,50,40,0.28)');
    }
    return;
  }
  if (type === 'dead') {
    trunk(Q, 60, 8, '#5a4a40');
    for (const [a, l, y] of [[-0.9, 28, -44], [0.8, 32, -50], [-0.4, 22, -64], [0.3, 24, -70]]) { Q.line(0, y, Math.sin(a) * l, y - Math.cos(a) * l, OUT, 5); Q.line(0, y, Math.sin(a) * l, y - Math.cos(a) * l, '#5a4a40', 2.6); }
    return;
  }
  const cols = type === 'birch' ? LEAF.birch : o.autumn ? LEAF.autumn : LEAF.oak;
  const th = h - r * 1.25;
  trunk(Q, th, type === 'birch' ? 7 : 10, type === 'birch' ? C.birchBark : C.trunk, type === 'birch');
  Q.line(0, -th * 0.75, -r * 0.5, -th - r * 0.2, OUT, 4); Q.line(0, -th * 0.75, -r * 0.5, -th - r * 0.2, type === 'birch' ? C.birchBark : C.trunk, 2);
  Q.line(0, -th * 0.65, r * 0.55, -th - r * 0.1, OUT, 4); Q.line(0, -th * 0.65, r * 0.55, -th - r * 0.1, type === 'birch' ? C.birchBark : C.trunk, 2);
  if (type === 'birch') { clump(Q, g, -r * 0.25, -h + r * 1.05, r * 0.68, cols, seed + 1); clump(Q, g, r * 0.3, -h + r * 0.75, r * 0.6, cols, seed + 2); clump(Q, g, 0, -h + r * 0.55, r * 0.55, cols, seed + 3); }
  else clump(Q, g, 0, -h + r * 0.95, r, cols, seed);
  if (type === 'fruit') for (let i = 0; i < 8; i++) Q.disc(Math.cos(i * 2.4) * r * 0.6, -h + r * 0.95 + Math.sin(i * 2.4) * r * 0.5, 2.4, i % 2 ? '#e2423b' : '#f0b25a', 1);
}
// Обычное дерево: кэшированный спрайт с наклоном. fade — крона над героем прозрачная.
export function drawTree(P, o) {
  const r = o.r || 24, h = o.h, w = o.type === 'pine' ? h * 0.32 + 6 : r * 1.4 + 8, ctx = P.ctx;
  const key = `t|${o.type}|${r}|${o.s || 0}|${o.v || 0}|${o.autumn ? 1 : 0}`;
  const q = pr(o.x, o.y, h - r * 0.8);
  const fade = o.y > V.gy - 4 ? fadeAt(q[0], q[1], r * 1.2, h) : 1;
  ctx.save(); billboard(ctx, o.x, o.y);
  ctx.globalAlpha *= fade;
  sprite(P, key, -w, -h - 8, w, 8, (Q, g) => treeArt(Q, g, o), o.x, o.y);
  ctx.restore();
}

// Дерево-великан: ствол в честной проекции, ветки-площадки, крона наверху
const BARK = '#7a5040', BARKD = '#55362b', BARKL = '#9a6a50';
export function drawGiant(P, o, t) {
  const ctx = P.ctx, x = o.x, y = o.y, r = o.r, H = o.h, A0 = ctx.globalAlpha;
  const pad = (p) => {
    const a = pr(x + Math.cos(p.a) * r * 0.5, y + Math.sin(p.a) * r * 0.5, p.z - 18), b = pr(p.x, p.y, p.z - 6);
    P.line(a[0], a[1], b[0], b[1], OUT, r * 0.36 * sc(p.z) + 2.4); P.line(a[0], a[1], b[0], b[1], BARK, r * 0.36 * sc(p.z));
    const q = pr(p.x, p.y, p.z - p.r * 0.12), s = sc(p.z);
    ctx.globalAlpha = A0 * fadeAt(q[0], q[1], p.r * s, p.z);
    sprite(P, `pad|${Math.round(p.r / 6) * 6}|${p.v}`, -p.r * 1.25, -p.r * 0.85, p.r * 1.25, p.r * 0.75, (Q, g) => clump(Q, g, 0, 0, p.r, LEAF.giant, p.v * 17 + 5, 0.55), q[0], q[1], s);
    ctx.globalAlpha = A0;
  };
  for (const p of o.pads) if (p.y < y - 4) pad(p);
  // ствол с корнями — готовая картинка, наклонённая как вертикаль в этой точке
  const tw = r * 2.4;
  ctx.save(); billboard(ctx, x, y);
  sprite(P, `trunk|${r}|${H}|${o.v}`, -tw, -H - 2, tw, r * 1.3, (Q, g) => {
    const rad = (z) => r * (1 + 0.75 * Math.exp(-z / 22)) * (1 - 0.3 * z / H);
    for (let i = 0; i < 5; i++) { const a = -0.2 + (i / 4) * (Math.PI + 0.4), l = r * (1.6 + (i % 2) * 0.5); const q0 = [Math.cos(a) * r * 0.9, Math.sin(a) * r * 0.5], q1 = [Math.cos(a) * l, Math.sin(a) * l * 0.55]; Q.line(q0[0], q0[1], q1[0], q1[1], OUT, 7); Q.line(q0[0], q0[1], q1[0], q1[1], BARKD, 4.5); }
    const zs = [0, 8, 20, 45, H * 0.35, H * 0.7, H];
    Q.poly([...zs.map((z) => [-rad(z), -z]), ...zs.map((z) => [rad(z), -z]).reverse()], BARK, 1);
    const band = (k0, k1, col) => Q.poly([...zs.map((z) => [rad(z) * k0, -z]), ...zs.map((z) => [rad(z) * k1, -z]).reverse()], col);
    band(0.35, 0.98, BARKD); band(-0.8, -0.5, BARKL);
    g.strokeStyle = 'rgba(42,34,54,0.35)'; g.lineWidth = 1.1;
    for (const k of [-0.62, -0.25, 0.12, 0.55, 0.8]) { g.beginPath(); zs.forEach((z, i) => { const xx = rad(z) * (k + Math.sin(z * 0.03 + k * 5) * 0.06); i ? g.lineTo(xx, -z) : g.moveTo(xx, -z); }); g.stroke(); }
    Q.ellipse(-rad(60) * 0.4, -60, r * 0.5, r * 0.9, 'rgba(111,143,79,0.85)'); Q.ellipse(rad(H * 0.5) * 0.2, -H * 0.5, r * 0.35, r * 0.7, 'rgba(111,143,79,0.7)');
  }, x, y);
  ctx.restore();
  for (const p of o.pads) if (p.y >= y - 4) pad(p);
  // крона
  const q = pr(x, y, H - 14), s = sc(H), cr = o.cr;
  ctx.globalAlpha = A0 * fadeAt(q[0], q[1], cr * s * 1.1, H);
  sprite(P, `crown|${Math.round(cr / 8) * 8}|${o.v}`, -cr * 1.45, -cr * 1.05, cr * 1.45, cr * 0.8, (Q, g) => {
    clump(Q, g, -cr * 0.55, cr * 0.05, cr * 0.62, LEAF.giant, o.v * 31 + 1, 0.7);
    clump(Q, g, cr * 0.55, cr * 0.1, cr * 0.6, LEAF.giant, o.v * 31 + 2, 0.7);
    clump(Q, g, 0, -cr * 0.2, cr * 0.8, LEAF.giant, o.v * 31 + 3, 0.72);
  }, q[0], q[1], s);
  ctx.globalAlpha = A0;
}

// =================== КОЛОСС ===================
// Человекоподобный великан из старой глины. Лицо — как треснувшая маска
// с застывшей улыбкой; голова поворачивается вслед за тем, кого он видит.
const SKINS = [['#e6cdb8', '#b8977f'], ['#d9c4b4', '#a88f7c'], ['#cdbfb0', '#9a8a7a'], ['#e0c2a8', '#ad8c70']];
export function drawColossus(P, c, t, q, night, look) {
  const ctx = P.ctx, A0 = ctx.globalAlpha, H = c.H, lw = P.lw;
  const R = rng(c.id * 7919 + 13);
  const PZ = pose(c), K = PZ.K, crawl = K.atk === 'lunge';
  const legL = PZ.legL, torso = PZ.torso, arm = H * (0.27 + R() * 0.04) * K.arm, hr = H * (0.088 + R() * 0.02) * K.head;
  const shW = H * (0.12 + R() * 0.04) * K.body, hipW = H * 0.075 * K.body, belly0 = R() < 0.4, faceR = Math.floor(R() * 3), skinR = SKINS[Math.floor(R() * 4)];
  const belly = belly0 && K.face === 'any', faceT = K.face === 'any' ? faceR : K.face, [skin0, skinD] = K.skin || skinR;
  const crackSeed = Math.floor(R() * 1000);
  const skin = c.hitT > 0 ? '#f4efe6' : skin0;
  const st = c.state, kneel = PZ.kneel;
  const lift = st === 'windup' ? Math.min(1, c.st / 0.7) : 0, swipe = st === 'swipe' ? Math.min(1, c.st / 0.35) : 0;
  const dying = st === 'dying' ? Math.min(1, c.st / 2) : 0, leaping = st === 'leap', lunging = st === 'lunge', scream = PZ.scream;
  const amp = st === 'chase' || lunging ? 1 : st === 'wander' ? 0.7 : 0.15;
  const fx = Math.cos(c.a), fy = Math.sin(c.a), rx = -fy, ry = fx;
  const w = c.walk, fall = dying * (crawl ? 0.3 : 1.35), zOff = PZ.zOff;
  // локальные координаты (вперёд, вправо, вверх) → мир, с падением вперёд (и подъёмом в прыжке)
  const W3 = (f, r, z) => { const zz = z * Math.cos(fall), ff = f + z * Math.sin(fall); return [c.x + fx * ff + rx * r, c.y + fy * ff + ry * r, Math.max(0, zz + zOff)]; };
  // присел перед броском/прыжком: показываем, куда ударит
  if (st === 'crouch' && !dying) {
    ctx.globalAlpha = A0 * (0.4 + 0.3 * Math.sin(t * 22));
    if (K.atk === 'leap') { P.ellipse(c.tx, c.ty, c.stompR, c.stompR * 0.75, 'rgba(200,50,43,0.3)'); ctx.strokeStyle = C.banner; ctx.lineWidth = 2.5; ctx.beginPath(); ctx.ellipse(c.tx, c.ty, c.stompR, c.stompR * 0.75, 0, 0, TAU); ctx.stroke(); }
    else { const L = 300, hw = 45, pts = [[0, -hw], [L, -hw], [L, hw], [0, hw]].map(([f, r]) => pr(c.x + fx * f + rx * r, c.y + fy * f + ry * r, 0)); P.poly(pts, 'rgba(200,50,43,0.3)'); }
    ctx.globalAlpha = A0;
  }
  // красный круг удара ногой
  if (st === 'windup') {
    const tr = c.stompR * (0.4 + 0.6 * lift);
    ctx.globalAlpha = A0 * (0.35 + 0.3 * Math.sin(t * 20));
    P.ellipse(c.tx, c.ty, tr, tr * 0.75, 'rgba(200,50,43,0.35)'); ctx.strokeStyle = C.banner; ctx.lineWidth = 2; ctx.beginPath(); ctx.ellipse(c.tx, c.ty, c.stompR, c.stompR * 0.75, 0, 0, TAU); ctx.stroke();
    ctx.globalAlpha = A0;
  }
  { const sh = 1 - Math.min(0.6, zOff / H * 0.6); P.ellipse(c.x, c.y, H * 0.26 * sh * (crawl ? 1.3 : 1), H * 0.12 * sh, C.shadow); }
  if (dying) ctx.globalAlpha = A0 * (1 - dying * 0.8);
  const bob = Math.abs(Math.cos(w)) * H * 0.012 * amp;
  // ноги
  const hipZ = PZ.hipZ - bob;
  const hunch = PZ.hunch + Math.sin(t * 0.8 + c.id) * 0.03 + (crawl ? Math.sin(w * 2) * 0.04 * amp : 0);
  const parts = [];
  const seg = (a, b, w0, w1, col, kind) => parts.push({ a, b, w0: w0 * K.w, w1: w1 * K.w, col, kind, k: (a[1] + a[2] + b[1] + b[2]) / 2 });
  for (const s of [-1, 1]) {
    const ph = s > 0 ? 0 : Math.PI, stride = Math.sin(w + ph) * H * 0.16 * amp;
    const up = Math.max(0, -Math.cos(w + ph)) * H * 0.05 * amp;
    let foot = [stride, s * hipW * 1.15, up], knee = [stride * 0.5 + H * 0.06, s * hipW * 1.1, hipZ * 0.5 + up * 0.5];
    if (s > 0 && lift) { foot = [H * 0.12 * lift, s * hipW * 1.3, H * 0.3 * lift]; knee = [H * 0.16 * lift + H * 0.05, s * hipW * 1.2, hipZ * 0.55 + H * 0.18 * lift]; }
    if (crawl) { foot = [stride - H * 0.06, s * hipW * 2.4, up]; knee = [stride * 0.5 + H * 0.02, s * hipW * 3, hipZ * 1.3 + up * 0.5]; }
    if (kneel && !crawl) { foot = [foot[0] * (1 - kneel) - H * 0.28 * kneel, foot[1], foot[2] * (1 - kneel) + H * 0.02 * kneel]; knee = [knee[0] * (1 - kneel) + H * 0.1 * kneel, knee[1], knee[2] * (1 - kneel) + H * 0.04 * kneel]; }
    if (PZ.crouch && !crawl) knee = [knee[0] + H * 0.1 * PZ.crouch, knee[1] * 1.3, knee[2]];
    if (leaping) { foot = [-H * 0.04, s * hipW * 1.6, H * 0.1]; knee = [H * 0.14, s * hipW * 1.5, hipZ * 0.65]; }
    const hip = W3(0, s * hipW, hipZ), K = W3(...knee), Fw = W3(...foot);
    seg(hip, K, H * 0.15, H * 0.1, skin, 'thigh'); seg(K, Fw, H * 0.1, H * 0.062, skin, 'shin');
    const toe = W3(foot[0] + H * 0.06, foot[1], foot[2]);
    seg(Fw, toe, H * 0.07, H * 0.06, skin, 'foot');
  }
  // торс
  const shF = Math.sin(hunch) * torso, shZ = hipZ + Math.cos(hunch) * torso;
  const pelvis = [W3(0, -hipW * 1.4, hipZ), W3(0, hipW * 1.4, hipZ)], shoulders = [W3(shF, -shW, shZ), W3(shF, shW, shZ)];
  const tk = (pelvis[0][1] + shoulders[0][1] + hipZ + shZ) / 2 + H * 0.02;
  parts.push({ a: W3(0, 0, hipZ + H * 0.02), b: W3(shF * 0.85, 0, shZ - H * 0.05), w0: H * 0.22 * K.body, w1: H * 0.27 * K.body, col: skin, kind: 'body', k: tk });
  parts.push({ a: shoulders[0], b: shoulders[1], w0: H * 0.11 * K.body, w1: H * 0.11 * K.body, col: skin, kind: 'body', k: tk + 0.01 });
  parts.push({ kind: 'torso', k: tk + 0.02 });
  // руки: длинные, висят и болтаются с запаздыванием
  for (const s of [-1, 1]) {
    const ph = s > 0 ? Math.PI : 0, sw = Math.sin(w + ph - 0.5) * H * 0.12 * amp;
    const sh = [shF, s * shW, shZ];
    let el = [shF + sw * 0.5 - H * 0.02, s * (shW + H * 0.03), shZ - arm * 0.95], hd = [shF + sw, s * (shW + H * 0.02), shZ - arm * 1.9];
    if (kneel) { el = [shF + H * 0.12 * kneel + el[0] * (1 - kneel), el[1], el[2] * (1 - kneel) + (shZ * 0.5) * kneel]; hd = [shF + H * 0.3 * kneel + hd[0] * (1 - kneel), s * shW * 1.2, Math.max(0, hd[2] * (1 - kneel))]; }
    if (crawl && !kneel) { // ходит на руках, локти торчат вверх и в стороны, как у паука
      const up = Math.max(0, -Math.cos(w + ph)) * H * 0.06 * amp, sw2 = Math.sin(w + ph) * H * 0.16 * amp;
      el = [shF + H * 0.05 + sw2 * 0.4, s * (shW + H * 0.2), shZ + H * 0.1]; hd = [shF + H * 0.22 + sw2, s * (shW + H * 0.12), up];
      if (lunging || PZ.crouch) { el = [shF + arm * 0.8, s * (shW + H * 0.1), shZ * 0.9]; hd = [shF + arm * 1.7, s * shW * 0.9, shZ * 0.35]; }
    }
    if (leaping) { el = [shF, s * (shW + H * 0.05), shZ + arm * 0.7]; hd = [shF + H * 0.05, s * (shW + H * 0.08), shZ + arm * 1.5]; }
    if (scream) { el = [shF - H * 0.02, s * (shW + arm * 0.8 * scream), shZ + arm * 0.1]; hd = [shF + H * 0.04, s * (shW + arm * 1.5 * scream), shZ + arm * 0.5 * scream - arm * (1 - scream)]; }
    if (s > 0 && swipe) {
      const ang = 1.6 - swipe * 3.0; // из-за спины — вперёд — в другую сторону
      el = [shF + Math.cos(ang) * arm * 0.9, s * shW + Math.sin(ang) * arm * 0.9, shZ - H * 0.05];
      hd = [shF + Math.cos(ang) * arm * 1.85, s * shW + Math.sin(ang) * arm * 1.85, shZ - H * 0.12];
    }
    const S = W3(...sh), E = W3(...el), Hd = W3(...hd);
    seg(S, E, H * 0.095, H * 0.072, skin, 'arm'); seg(E, Hd, H * 0.072, H * 0.052, skin, 'arm');
    parts.push({ kind: 'hand', p: Hd, k: Hd[1] + Hd[2] + 1 });
  }
  // голова: шея вперёд, взгляд — на героя
  let la = c.a;
  if (look && !dying) { const da0 = Math.atan2(look.y - c.y, look.x - c.x); let da = da0 - c.a; da = Math.atan2(Math.sin(da), Math.cos(da)); if (Math.hypot(look.x - c.x, look.y - c.y) < 900) la = c.a + Math.max(-1.5, Math.min(1.5, da)); }
  const twitch = Math.sin(t * 0.9 + c.id * 3) > 0.96 ? Math.sin(t * 45) * 0.2 : 0;
  const tilt = 0.22 * Math.sin(c.id * 2.1) + twitch + kneel * 0.3 + (crawl ? Math.sin(t * 1.7 + c.id) * 0.5 : 0) + scream * 0.25 * Math.sin(t * 30);
  const neck = W3(shF + H * 0.02, 0, shZ + H * 0.015), headC = W3(shF + H * 0.07 * K.neckF, 0, shZ + H * 0.045 * K.neckZ + hr * (crawl ? 0.4 : 1));
  seg(neck, headC, H * 0.085, H * 0.07, skin, 'neck');
  parts.push({ kind: 'head', k: headC[1] + headC[2] + 2 });
  parts.sort((a, b) => a.k - b.k);
  // сужающаяся «капсула» с одной общей обводкой, тенью с одного бока и бликом с другого
  // Подряд идущие части рисуются пачкой: сначала все обводки, потом заливки,
  // чтобы суставы срастались в одно тело без швов.
  const geo = (p) => {
    const A = pr(...p.a), B = pr(...p.b), r0 = (p.w0 * sc(p.a[2])) / 2, r1 = (p.w1 * sc(p.b[2])) / 2;
    const dx = B[0] - A[0], dy = B[1] - A[1], L = Math.hypot(dx, dy) || 1;
    return { A, B, r0, r1, nx: -dy / L, ny: dx / L };
  };
  const capsule = (g) => {
    const { A, B, r0, r1, nx, ny } = g;
    // обход по часовой, как у arc(): иначе при заливке части «вычитаются» и тело просвечивает
    const q = [[A[0] + nx * r0, A[1] + ny * r0], [B[0] + nx * r1, B[1] + ny * r1], [B[0] - nx * r1, B[1] - ny * r1], [A[0] - nx * r0, A[1] - ny * r0]];
    let ar = 0; for (let i = 0; i < 4; i++) { const u = q[i], v = q[(i + 1) % 4]; ar += u[0] * v[1] - v[0] * u[1]; }
    if (ar < 0) q.reverse();
    ctx.moveTo(q[0][0], q[0][1]); for (let i = 1; i < 4; i++) ctx.lineTo(q[i][0], q[i][1]); ctx.closePath();
    ctx.moveTo(A[0] + r0, A[1]); ctx.arc(A[0], A[1], r0, 0, TAU); ctx.moveTo(B[0] + r1, B[1]); ctx.arc(B[0], B[1], r1, 0, TAU);
  };
  let batch = [];
  const flush = () => {
    if (!batch.length) return;
    const gs = batch.map(geo);
    ctx.lineJoin = 'round'; ctx.strokeStyle = OUT; ctx.lineWidth = lw * 2;
    for (const g of gs) { ctx.beginPath(); capsule(g); ctx.stroke(); }
    ctx.fillStyle = batch[0].col;
    for (const g of gs) { ctx.beginPath(); capsule(g); ctx.fill(); }
    for (const g of gs) shadeLimb(g);
    batch = [];
  };
  const shadeLimb = (g) => {
    const { A, B, r0, r1, nx, ny } = g;
    const sd = nx > 0 ? 1 : -1; // тень на правой стороне экрана
    P.poly([[A[0] + nx * r0 * sd * 0.92, A[1] + ny * r0 * sd * 0.92], [B[0] + nx * r1 * sd * 0.92, B[1] + ny * r1 * sd * 0.92], [B[0] + nx * r1 * sd * 0.25, B[1] + ny * r1 * sd * 0.25], [A[0] + nx * r0 * sd * 0.25, A[1] + ny * r0 * sd * 0.25]], 'rgba(90,60,50,0.22)');
    P.line(A[0] - nx * r0 * sd * 0.5, A[1] - ny * r0 * sd * 0.5, B[0] - nx * r1 * sd * 0.5, B[1] - ny * r1 * sd * 0.5, 'rgba(255,250,240,0.3)', Math.max(1, (r0 + r1) * 0.2));
  };
  const lf = (Math.cos(la) * 0 + Math.sin(la)); // >0 — лицом к зрителю (на юг)
  for (const p of parts) {
    if (p.w0) { batch.push(p); continue; }
    flush();
    if (p.kind === 'torso') {
      // рёбра проступают под кожей
      for (let i = 1; i <= 3; i++) { const k = 0.45 + i * 0.13, a1 = pr(...W3(shF * k * 0.85, -shW * 0.55, hipZ + (shZ - hipZ) * k)), a2 = pr(...W3(shF * k * 0.85, shW * 0.55, hipZ + (shZ - hipZ) * k)); const m1 = pr(...W3(shF * k * 0.85 + H * 0.02, 0, hipZ + (shZ - hipZ) * k - H * 0.02)); ctx.beginPath(); ctx.moveTo(a1[0], a1[1]); ctx.quadraticCurveTo(m1[0], m1[1], a2[0], a2[1]); ctx.strokeStyle = 'rgba(90,60,50,0.28)'; ctx.lineWidth = 1.2; ctx.stroke(); }
      // тень под грудью и трещины
      const mid = pr(...W3(shF * 0.5 + H * 0.02, 0, (hipZ + shZ) / 2));
      if (belly) P.ellipse(mid[0], mid[1] + H * 0.03, shW * 0.8 * sc(hipZ), H * 0.09, skin, 1);
      const cr = rng(crackSeed);
      ctx.strokeStyle = 'rgba(60,46,40,0.55)'; ctx.lineWidth = 1.1;
      for (let i = 0; i < 3; i++) { ctx.beginPath(); let px = mid[0] + (cr() - 0.5) * shW, py = mid[1] + (cr() - 0.5) * H * 0.12; ctx.moveTo(px, py); for (let j = 0; j < 3; j++) { px += (cr() - 0.5) * 14; py += cr() * 10; ctx.lineTo(px, py); } ctx.stroke(); }
      const ms = pr(...W3(shF, -shW * 0.7, shZ)); P.ellipse(ms[0], ms[1] + 3, H * 0.04, H * 0.018, 'rgba(111,143,79,0.85)');
      // ядро на загривке видно со спины
      if (lf < 0.35) { const cq = pr(...W3(shF - H * 0.03, 0, shZ + H * 0.01)); if (q.light) P.glow(cq[0], cq[1], H * 0.12, C.core, 0.45 + 0.15 * Math.sin(t * 4)); P.poly([[cq[0], cq[1] - 7], [cq[0] + 5, cq[1]], [cq[0], cq[1] + 6], [cq[0] - 5, cq[1]]], C.core, 1); P.line(cq[0] - 9, cq[1] - 5, cq[0] - 4, cq[1] - 1, C.core, 1.2); P.line(cq[0] + 4, cq[1] + 1, cq[0] + 10, cq[1] + 6, C.core, 1.2); }
    } else if (p.kind === 'hand') {
      const A = pr(...p.p), s = sc(p.p[2]);
      for (const k of [-1.5, -0.5, 0.5, 1.5]) { P.line(A[0] + k * 3.4 * s, A[1], A[0] + k * 4.6 * s, A[1] + H * 0.075 * s, OUT, 4.2 * s + lw * 2); P.line(A[0] + k * 3.4 * s, A[1], A[0] + k * 4.6 * s, A[1] + H * 0.075 * s, skin, 4.2 * s); }
      P.ellipse(A[0], A[1], H * 0.05 * s, H * 0.042 * s, skin, 1);
    } else if (p.kind === 'head') {
      const Hq = pr(...headC), s = sc(headC[2]), R0 = hr * s;
      ctx.save(); ctx.translate(Hq[0], Hq[1]); ctx.rotate(tilt);
      // уши
      const lx = Math.cos(la), ly = Math.sin(la), side = -ly * 0 + lx; // поворот головы: смещение черт лица по x
      const hx = faceT === 'long' ? 0.78 : faceT === 'grin' ? 1.12 : 1, hy = faceT === 'long' ? 1.45 : faceT === 'grin' ? 0.95 : 1.12;
      if (faceT !== 'long') { P.ellipse(-R0 * 0.98 * hx, R0 * 0.05, R0 * 0.18, R0 * 0.28, skin, 1); P.ellipse(R0 * 0.98 * hx, R0 * 0.05, R0 * 0.18, R0 * 0.28, skin, 1); }
      P.ellipse(0, 0, R0 * hx, R0 * hy, skin, 1);
      P.ellipse(R0 * 0.35, R0 * 0.25, R0 * 0.6 * hx, R0 * 0.8 * hy, 'rgba(60,46,40,0.12)');
      const vis = Math.max(0, Math.min(1, (ly + 0.35) / 0.55));
      if (vis > 0.02) {
        ctx.globalAlpha = (dying ? A0 * (1 - dying * 0.8) : A0) * vis;
        const ox = side * R0 * 0.45, eyeY = -R0 * 0.12;
        const px = look ? Math.max(-1, Math.min(1, (look.x - c.x) / 300)) : 0;
        if (typeof faceT === 'string') creepFace(P, ctx, faceT, ox, eyeY, R0, px, scream, t, c, night && q.light);
        else for (const e of [-1, 1]) {
          const ex = ox + e * R0 * 0.36 * (1 - Math.abs(side) * 0.3);
          P.ellipse(ex, eyeY + R0 * 0.06, R0 * 0.27, R0 * 0.22, 'rgba(60,46,40,0.25)');
          P.disc(ex, eyeY, R0 * 0.2, '#f6f2ea', 1);
          const px = look ? Math.max(-1, Math.min(1, (look.x - c.x) / 300)) : 0;
          P.disc(ex + px * R0 * 0.07, eyeY + R0 * 0.03, Math.max(1, R0 * 0.055), '#1e1a24');
          if (night && q.light) P.glow(ex, eyeY, R0 * 0.5, '#fff2c0', 0.35);
        }
        const my = R0 * 0.48;
        if (typeof faceT === 'string') { /* рот нарисован вместе с лицом */ }
        else if (faceT === 0) { // ухмылка до ушей
          P.poly([[ox - R0 * 0.62, my - R0 * 0.12], [ox, my + R0 * 0.1], [ox + R0 * 0.62, my - R0 * 0.12], [ox + R0 * 0.4, my + R0 * 0.18], [ox, my + R0 * 0.3], [ox - R0 * 0.4, my + R0 * 0.18]], '#f4efe6', 1);
          for (let i = -3; i <= 3; i++) P.line(ox + i * R0 * 0.13, my - R0 * 0.02 + Math.abs(i) * -R0 * 0.02, ox + i * R0 * 0.12, my + R0 * 0.22 - Math.abs(i) * R0 * 0.04, OUT, 0.8);
        } else if (faceT === 1) P.ellipse(ox, my + R0 * 0.05, R0 * 0.16, R0 * 0.24, '#2a1f2d', 1); // рот буквой «О»
        else { ctx.beginPath(); ctx.ellipse(ox, my - R0 * 0.1, R0 * 0.55, R0 * 0.25, 0, 0.15, Math.PI - 0.15); ctx.strokeStyle = OUT; ctx.lineWidth = 1.6; ctx.stroke(); }
        if (typeof faceT !== 'string') P.line(ox + R0 * 0.02, -R0 * 0.02, ox - R0 * 0.04, R0 * 0.22, 'rgba(60,46,40,0.4)', 1.2);
        ctx.globalAlpha = dying ? A0 * (1 - dying * 0.8) : A0;
      }
      // трещина маски
      P.line(-R0 * 0.2, -R0 * 1.05, -R0 * 0.05, -R0 * 0.55, 'rgba(60,46,40,0.6)', 1.3); P.line(-R0 * 0.05, -R0 * 0.55, -R0 * 0.25, -R0 * 0.3, 'rgba(60,46,40,0.6)', 1.1);
      ctx.restore();
    }
  }
  flush();
  ctx.globalAlpha = A0;
  // полоски: прочность ядра и «подрубленность» ног
  if (!dying && (c.hp < c.maxHp || c.stagger > 0)) {
    const top = pr(c.x, c.y, H * 1.08 + 10), bw = 46;
    P.rrect(top[0] - bw / 2, top[1], bw, 5, 2, 'rgba(42,34,54,0.7)');
    P.rrect(top[0] - bw / 2, top[1], bw * (c.hp / c.maxHp), 5, 2, C.core);
    if (c.stagger > 0) { P.rrect(top[0] - bw / 2, top[1] + 7, bw, 3, 1.5, 'rgba(42,34,54,0.7)'); P.rrect(top[0] - bw / 2, top[1] + 7, bw * Math.min(1, c.stagger / c.staggerMax), 3, 1.5, '#ffe08a'); }
  }
}

// Лица особых видов. Все смотрят на героя — и все неправильные.
function creepFace(P, ctx, f, ox, ey, R0, px, scream, t, c, glow) {
  const dark = '#1e1a24', bone = '#f4efe6';
  if (f === 'grin') { // Ползун: улыбка от уха до уха, мелкие зубы, глаза навыкате
    for (const e of [-1, 1]) { const ex = ox + e * R0 * 0.4; P.ellipse(ex, ey, R0 * 0.3, R0 * 0.24, 'rgba(60,46,40,0.3)'); P.disc(ex, ey, R0 * 0.22, '#f6f2ea', 1); P.disc(ex + px * R0 * 0.1, ey, Math.max(1, R0 * 0.045), dark); }
    const my = R0 * 0.32, wd = R0 * 1.0;
    ctx.beginPath(); ctx.moveTo(ox - wd, my - R0 * 0.3); ctx.quadraticCurveTo(ox, my + R0 * 0.75, ox + wd, my - R0 * 0.3); ctx.quadraticCurveTo(ox, my + R0 * 0.25, ox - wd, my - R0 * 0.3); ctx.closePath();
    ctx.fillStyle = '#3a1f26'; ctx.fill(); ctx.strokeStyle = OUT; ctx.lineWidth = 1.3; ctx.stroke();
    ctx.save(); ctx.clip(); ctx.fillStyle = bone;
    for (let i = -7; i <= 7; i++) { const x = ox + i * wd * 0.13, y = my + R0 * 0.05 + (1 - (i / 7) ** 2) * R0 * 0.18; ctx.beginPath(); ctx.moveTo(x - R0 * 0.055, y - R0 * 0.2); ctx.lineTo(x + R0 * 0.055, y - R0 * 0.2); ctx.lineTo(x, y + R0 * 0.06); ctx.fill(); }
    ctx.restore();
  } else if (f === 'long') { // Жердь: вытянутое лицо, глаза-точки без белков, рот — длинная щель
    for (const e of [-1, 1]) { const ex = ox + e * R0 * 0.28; P.ellipse(ex, ey - R0 * 0.35, R0 * 0.2, R0 * 0.3, 'rgba(40,30,36,0.45)'); P.disc(ex + px * R0 * 0.05, ey - R0 * 0.32, Math.max(1, R0 * 0.08), dark); }
    P.rrect(ox - R0 * 0.07, R0 * 0.05, R0 * 0.14, R0 * 0.95, R0 * 0.07, '#2a1f2d');
    P.line(ox - R0 * 0.3, R0 * 0.6, ox - R0 * 0.08, R0 * 0.5, 'rgba(60,46,40,0.4)', 1); P.line(ox + R0 * 0.3, R0 * 0.6, ox + R0 * 0.08, R0 * 0.5, 'rgba(60,46,40,0.4)', 1);
  } else if (f === 'bulge') { // Прыгун: огромные глаза в красных прожилках, стиснутые зубы
    for (const e of [-1, 1]) {
      const ex = ox + e * R0 * 0.42; P.disc(ex, ey, R0 * 0.34, '#f6f2ea', 1);
      ctx.strokeStyle = 'rgba(190,40,40,0.65)'; ctx.lineWidth = 0.8;
      for (let k = 0; k < 4; k++) { const a = k * 1.6 + e; ctx.beginPath(); ctx.moveTo(ex + Math.cos(a) * R0 * 0.32, ey + Math.sin(a) * R0 * 0.32); ctx.lineTo(ex + Math.cos(a + 0.3) * R0 * 0.16, ey + Math.sin(a + 0.3) * R0 * 0.16); ctx.stroke(); }
      P.disc(ex + px * R0 * 0.12, ey + R0 * 0.02, Math.max(1, R0 * 0.05), dark);
    }
    const my = R0 * 0.5; P.rrect(ox - R0 * 0.5, my - R0 * 0.12, R0 * 1.0, R0 * 0.26, R0 * 0.06, bone, 1);
    for (let i = -4; i <= 4; i++) P.line(ox + i * R0 * 0.11, my - R0 * 0.11, ox + i * R0 * 0.11, my + R0 * 0.13, OUT, 0.8);
    P.line(ox - R0 * 0.5, my + R0 * 0.01, ox + R0 * 0.5, my + R0 * 0.01, OUT, 0.8);
  } else if (f === 'hollow') { // Плакальщик: пустые чёрные глазницы, тёмные потёки, рот раскрыт
    for (const e of [-1, 1]) {
      const ex = ox + e * R0 * 0.36; P.ellipse(ex, ey, R0 * 0.2, R0 * 0.27, '#120e16', 1);
      P.line(ex + e * R0 * 0.03, ey + R0 * 0.2, ex + e * R0 * 0.06, R0 * 0.75, 'rgba(40,30,40,0.6)', Math.max(1, R0 * 0.07));
      if (glow) P.glow(ex, ey, R0 * 0.3, '#b8c8ff', 0.2);
    }
    const oh = R0 * (0.3 + 0.3 * scream + 0.04 * Math.sin(t * 3 + c.id));
    P.ellipse(ox, R0 * 0.5, R0 * (0.17 + 0.08 * scream), oh, '#120e16', 1);
  }
}

// =================== ПОДЛЕСОК ===================
export function drawFern(P, o, t) {
  const s = o.s, x = o.x, y = o.y, sw = Math.sin(t * 1.3 + x * 0.05) * 1.5;
  const cols = ['#4f8a52', '#3f7446', '#6aa05a'];
  for (let i = 0; i < 7; i++) {
    const a = -Math.PI / 2 + (i - 3) * 0.42, l = (20 + (i % 2) * 6) * s;
    const ex = x + Math.cos(a) * l * 1.3 + sw, ey = y + Math.sin(a) * l * 0.8;
    const mx = x + Math.cos(a) * l * 0.6, my = y + Math.sin(a) * l * 0.55 - 6 * s;
    const ctx = P.ctx;
    ctx.beginPath(); ctx.moveTo(x, y); ctx.quadraticCurveTo(mx, my, ex, ey); ctx.quadraticCurveTo(mx + 3 * s, my + 5 * s, x, y);
    P.finish(cols[(i + o.v) % 3], 1);
  }
}
export function drawLog(P, o) {
  const ctx = P.ctx, l = o.l, c = Math.cos(o.a), sn = Math.sin(o.a);
  const ax = o.x - c * l / 2, ay = o.y - sn * l / 2, bx = o.x + c * l / 2, by = o.y + sn * l / 2;
  P.line(ax, ay - 9, bx, by - 9, C.outline, 21); P.line(ax, ay - 9, bx, by - 9, '#6b4a36', 18);
  P.line(ax, ay - 14, bx, by - 14, '#86604a', 5);
  P.ellipse(bx, by - 9, 6, 9, '#c9a77e', 1); P.ellipse(bx, by - 9, 2.5, 4, '#9a7a56');
  P.ellipse(o.x - c * l * 0.15, o.y - sn * l * 0.15 - 17, l * 0.18, 4, 'rgba(111,143,79,0.9)');
  ctx.lineCap = 'round';
}
export function drawMushroom(P, o, night) {
  const cap = ['#e2423b', '#e8c39a', '#b9a3d9'][o.v];
  for (const [dx, dy, k] of [[0, 0, 1], [7, 3, 0.7], [-6, 4, 0.6]]) {
    const x = o.x + dx, y = o.y + dy;
    P.rect(x - 1.5 * k, y - 8 * k, 3 * k, 8 * k, '#f4efe6', 1);
    P.ellipse(x, y - 8 * k, 5.5 * k, 3.5 * k, cap, 1);
    if (o.v === 0) P.disc(x - 1.5 * k, y - 9 * k, 0.9, '#fff');
    if (night && o.v === 2) P.glow(x, y - 8 * k, 14, '#b9a3ff', 0.45);
  }
}
