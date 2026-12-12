// Рисование всего, что есть в мире. Вид сверху в перспективе 3/4:
// у предмета на земле точка (x, y), а всё, что выше земли, рисуется со сдвигом вверх.
import { C } from './config.js';
import { createPainter } from './painter.js';
import { rng, fbm, W, H, RING, RIVER, SQUARE } from './world.js';

const OUT = C.outline;
const WT = RING.t, WH = RING.h;

// ---------- Кэш спрайтов: деревья и камни рисуются один раз в картинку ----------
const cache = new Map();
let cacheScale = 1, cacheLw = 1.5;
export function setCacheScale(s, lw) { if (Math.abs(s - cacheScale) > 1e-3 || lw !== cacheLw) { cache.clear(); cacheScale = s; cacheLw = lw; } }
function cached(P, key, x0, y0, x1, y1, fn, wx, wy) {
  let c = cache.get(key);
  if (!c) {
    c = document.createElement('canvas');
    c.width = Math.max(1, Math.ceil((x1 - x0) * cacheScale)); c.height = Math.max(1, Math.ceil((y1 - y0) * cacheScale));
    const g = c.getContext('2d');
    g.setTransform(cacheScale, 0, 0, cacheScale, -x0 * cacheScale, -y0 * cacheScale);
    const Q = createPainter(g, OUT); Q.lw = cacheLw;
    fn(Q);
    if (cache.size > 220) cache.delete(cache.keys().next().value);
    cache.set(key, c);
  }
  P.ctx.drawImage(c, wx + x0, wy + y0, x1 - x0, y1 - y0);
}

// ---------- Узоры земли ----------
let patterns = null, tint = null;
function tile(size, draw) { const c = document.createElement('canvas'); c.width = c.height = size; draw(c.getContext('2d'), size); return c; }
export function makePatterns(ctx, world) {
  const cob = tile(48, (g, s) => {
    g.fillStyle = C.cobble; g.fillRect(0, 0, s, s);
    const R = rng(9);
    for (let y = 0; y < s; y += 8) for (let x = (y / 8) % 2 ? 4 : 0; x < s; x += 9) {
      g.fillStyle = R() < 0.5 ? C.cobbleDark : C.cobbleLight;
      g.beginPath(); g.ellipse(x + 3.5, y + 3.5, 3.6, 2.7, 0, 0, 7); g.fill();
    }
  });
  const grass = tile(64, (g, s) => {
    g.fillStyle = C.grass; g.fillRect(0, 0, s, s);
    const R = rng(4); g.strokeStyle = C.grassDark; g.lineWidth = 1.2;
    for (let i = 0; i < 18; i++) { const x = R() * s, y = R() * s; g.beginPath(); g.moveTo(x, y); g.lineTo(x - 1.5, y - 4); g.moveTo(x, y); g.lineTo(x + 1.5, y - 4); g.stroke(); }
  });
  const dirt = tile(64, (g, s) => {
    g.fillStyle = C.dirt; g.fillRect(0, 0, s, s);
    const R = rng(6); g.fillStyle = C.dirtDark;
    for (let i = 0; i < 14; i++) { g.beginPath(); g.ellipse(R() * s, R() * s, 2 + R() * 2, 1.2, 0, 0, 7); g.fill(); }
    g.fillStyle = C.grass;
    for (let i = 0; i < 5; i++) { g.beginPath(); g.ellipse(R() * s, R() * s, 5, 3, 0, 0, 7); g.fill(); }
  });
  const field = tile(40, (g, s) => { g.fillStyle = C.field; g.fillRect(0, 0, s, s); g.fillStyle = C.fieldDark; for (let y = 0; y < s; y += 10) g.fillRect(0, y, s, 3); });
  const fieldG = tile(40, (g, s) => { g.fillStyle = C.fieldGreen; g.fillRect(0, 0, s, s); g.fillStyle = C.fieldGreenDark; for (let y = 0; y < s; y += 10) g.fillRect(0, y, s, 3); });
  const water = tile(96, (g, s) => {
    g.fillStyle = C.water; g.fillRect(0, 0, s, s);
    g.strokeStyle = C.waterDark; g.lineWidth = 2;
    const R = rng(12);
    for (let i = 0; i < 6; i++) { const x = R() * s, y = R() * s; g.beginPath(); g.moveTo(x, y); g.quadraticCurveTo(x + 6, y - 3, x + 12, y); g.stroke(); }
  });
  patterns = Object.fromEntries(Object.entries({ cob, grass, dirt, field, fieldG, water }).map(([k, c]) => [k, ctx.createPattern(c, 'repeat')]));

  // оттенок земли: тёмная подстилка в лесу, светлые луга, песок у воды
  const S = 16, tw = Math.ceil(W / S), th = Math.ceil(H / S);
  tint = document.createElement('canvas'); tint.width = tw; tint.height = th;
  const g = tint.getContext('2d'), img = g.createImageData(tw, th);
  for (let j = 0; j < th; j++) for (let i = 0; i < tw; i++) {
    const x = i * S, y = j * S, o = (j * tw + i) * 4;
    if (world.inRing(x, y)) continue;
    const edge = Math.max(0, 1 - Math.min(x, W - x, y, H - y) / 700);
    const d = fbm(x / 1100, y / 1100, 1) + (y < 1700 ? 0.16 : 0) + edge * 0.7;
    if (d > 0.5) { img.data[o] = 52; img.data[o + 1] = 84; img.data[o + 2] = 56; img.data[o + 3] = Math.min(150, (d - 0.5) * 420); }
    else { img.data[o] = 214; img.data[o + 1] = 224; img.data[o + 2] = 150; img.data[o + 3] = Math.min(90, (0.5 - d) * 260); }
  }
  g.putImageData(img, 0, 0);
}

function strokePath(ctx, pts, w, color, pat) {
  ctx.beginPath(); pts.forEach((p, i) => (i ? ctx.lineTo(p[0], p[1]) : ctx.moveTo(p[0], p[1])));
  ctx.lineWidth = w; ctx.strokeStyle = pat || color; ctx.lineJoin = 'round'; ctx.lineCap = 'round'; ctx.stroke();
}
const vis = (v, x, y, w, h, m = 0) => x < v.x1 + m && x + w > v.x0 - m && y < v.y1 + m && y + h > v.y0 - m;

// ---------- Земля, вода, дороги ----------
export function drawGround(P, world, v, t, q) {
  const ctx = P.ctx;
  ctx.fillStyle = patterns.grass; ctx.fillRect(v.x0 - 10, v.y0 - 10, v.x1 - v.x0 + 20, v.y1 - v.y0 + 20);
  // оттенок
  ctx.save(); ctx.imageSmoothingEnabled = true;
  const S = 16, sx = Math.max(0, Math.floor(v.x0 / S) - 1), sy = Math.max(0, Math.floor(v.y0 / S) - 1);
  const sw = Math.min(tint.width - sx, Math.ceil((v.x1 - v.x0) / S) + 3), sh = Math.min(tint.height - sy, Math.ceil((v.y1 - v.y0) / S) + 3);
  if (sw > 0 && sh > 0) ctx.drawImage(tint, sx, sy, sw, sh, sx * S, sy * S, sw * S, sh * S);
  ctx.restore();
  const { x0, y0, x1, y1 } = RING;
  // город внутри стен: утоптанная земля до реки
  ctx.fillStyle = patterns.dirt; ctx.fillRect(x0, y0, x1 - x0, RIVER.y - y0);
  // дороги
  for (const r of world.roads) { strokePath(ctx, r, 58, C.roadDark); strokePath(ctx, r, 48, C.road); }
  // поля
  for (const f of world.fields) if (vis(v, f.x, f.y, f.w, f.h)) { ctx.fillStyle = f.green ? patterns.fieldG : patterns.field; ctx.fillRect(f.x, f.y, f.w, f.h); P.rect(f.x, f.y, f.w, f.h, null, 1); }
  ctx.fillStyle = patterns.dirt;
  for (const s of [world.lane, world.southRoad]) ctx.fillRect(s.x, s.y, s.w, s.h);
  ctx.fillStyle = patterns.cob;
  for (const s of world.streets) if (vis(v, s.x, s.y, s.w, s.h)) ctx.fillRect(s.x, s.y, s.w, s.h);
  ctx.fillRect(SQUARE.x, SQUARE.y, SQUARE.w, SQUARE.h);
  const yd = world.yard; ctx.fillStyle = patterns.grass; ctx.fillRect(yd.x, yd.y, yd.w, yd.h); P.rect(yd.x, yd.y, yd.w, yd.h, null, 1);
  // вода: берега, река, озёра
  for (const l of world.lakes) if (vis(v, l.x - l.rx, l.y - l.ry, l.rx * 2, l.ry * 2, 40)) P.ellipse(l.x, l.y, l.rx + 14, l.ry + 12, C.sand);
  strokePath(ctx, world.river, RIVER.hw * 2 + 22, C.sand);
  for (const l of world.lakes) if (vis(v, l.x - l.rx, l.y - l.ry, l.rx * 2, l.ry * 2, 40)) { ctx.fillStyle = patterns.water; ctx.beginPath(); ctx.ellipse(l.x, l.y, l.rx, l.ry, 0, 0, 7); ctx.fill(); }
  strokePath(ctx, world.river, RIVER.hw * 2, null, patterns.water);
  for (const i of world.islands) if (vis(v, i.x - i.r, i.y - i.r, i.r * 2, i.r * 2, 20)) { P.disc(i.x, i.y, i.r + 10, C.sand); ctx.fillStyle = patterns.grass; ctx.beginPath(); ctx.arc(i.x, i.y, i.r, 0, 7); ctx.fill(); }
  if (q.fx) {
    for (let i = 0; i < 26; i++) {
      const x = v.x0 + ((i * 157 + t * (i % 2 ? 14 : -10)) % (v.x1 - v.x0 + 200) + (v.x1 - v.x0 + 200)) % (v.x1 - v.x0 + 200) - 100;
      const y = v.y0 + ((i * 241) % Math.max(1, Math.floor(v.y1 - v.y0)));
      if (!world.waterAt(x, y, -8)) continue;
      ctx.globalAlpha = 0.45 + 0.35 * Math.sin(t * 1.7 + i);
      P.line(x, y, x + 10 + (i % 3) * 4, y, C.waterLight, 1.6);
    }
    ctx.globalAlpha = 1;
  }
  // каменная набережная в городе
  P.rect(x0, RIVER.y - RIVER.hw - 14, x1 - x0, 14, C.stone, 1);
  P.rect(x0, RIVER.y + RIVER.hw, x1 - x0, 10, C.stoneDark, 1);
  // мосты и причал
  for (const b of world.bridges) if (vis(v, b.x, b.y, b.w, b.h)) {
    P.rect(b.x, b.y, b.w, b.h, C.wood, 1);
    for (let y = b.y + 6; y < b.y + b.h; y += 9) P.line(b.x + 2, y, b.x + b.w - 2, y, C.woodDark, 1.2);
    P.rect(b.x - 4, b.y, 6, b.h, C.woodDark, 1); P.rect(b.x + b.w - 2, b.y, 6, b.h, C.woodDark, 1);
  }
  const pr = world.pier;
  P.rect(pr.x, pr.y, pr.w, pr.h, C.wood, 1);
  for (let y = pr.y + 6; y < pr.y + pr.h; y += 8) P.line(pr.x + 2, y, pr.x + pr.w - 2, y, C.woodDark, 1.2);
  // край мира: туман
  ctx.fillStyle = C.fogDark;
  if (v.x0 < 0) ctx.fillRect(v.x0 - 20, v.y0 - 20, -v.x0 + 20, v.y1 - v.y0 + 40);
  if (v.y0 < 0) ctx.fillRect(v.x0 - 20, v.y0 - 20, v.x1 - v.x0 + 40, -v.y0 + 20);
  if (v.x1 > W) ctx.fillRect(W, v.y0 - 20, v.x1 - W + 20, v.y1 - v.y0 + 40);
  if (v.y1 > H) ctx.fillRect(v.x0 - 20, H, v.x1 - v.x0 + 40, v.y1 - H + 20);
}

// ---------- Тени (под всем остальным) ----------
export function drawShadows(P, list) {
  for (const o of list) {
    const k = o.kind;
    if (k === 'house' || k === 'church' || k === 'barracks' || k === 'cottage' || k === 'crypt') {
      const s = o.h * 0.35, yb = o.y + o.d;
      P.poly([[o.x + o.w, o.y], [o.x + o.w + s, o.y + s * 0.35], [o.x + o.w + s, yb + s * 0.35], [o.x + 10, yb + s * 0.35], [o.x + 10, yb]], C.shadow);
    } else if (k === 'tree') { const r = o.type === 'pine' ? 22 : o.r; P.ellipse(o.x + 10, o.y + 4, r + 6, 8, C.shadow); }
    else if (k === 'rock') P.ellipse(o.x + 8, o.y + 4, o.r + 4, o.r * 0.35, C.shadow);
    else if (k === 'tower' || k === 'watchtower') P.ellipse(o.x + 30, o.y + 10, 70, 22, C.shadow);
  }
}

// ---------- Дома ----------
export function drawHouse(P, b) {
  const R = rng(Math.floor(b.seed * 1e6) + 1);
  const pick = (a) => a[Math.floor(R() * a.length)];
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h;
  const plaster = pick(C.plaster), [roof, roofDark] = pick(C.roofs), shutter = pick(C.shutters);
  const stoneBase = R() < 0.5, fh = h * 0.42, jet = 3;
  const rh = b.d * 0.95, ridge = top - rh * 0.62;
  P.poly([[x - 5, ridge], [x + w + 5, ridge], [x + w + 2, top - rh], [x - 2, top - rh]], roofDark, 1);
  const chx = x + w * (0.25 + R() * 0.5);
  P.rect(chx, ridge - 18, 10, 22, C.stoneDark, 1); P.rect(chx - 2, ridge - 21, 14, 4, C.metalDark, 1);
  b.chimney = { x: chx + 5, y: ridge - 22 };
  P.rect(x, yb - fh, w, fh, stoneBase ? C.stone : plaster, 1);
  if (stoneBase) for (let yy = yb - fh + 8; yy < yb; yy += 8) P.line(x + 1, yy, x + w - 1, yy, C.stoneLine, 0.8);
  P.rect(x - jet, top, w + jet * 2, h - fh, plaster, 1);
  P.rect(x - jet, yb - fh - 3, w + jet * 2, 4, C.timber, 1);
  const posts = Math.max(2, Math.round(w / 26));
  for (let i = 0; i <= posts; i++) { const px = x - jet + 2 + i * ((w + jet * 2 - 4) / posts); P.line(px, top + 1, px, yb - fh - 2, C.timber, 2.6); }
  const floors = h > 95 ? 2 : 1, fhU = (h - fh) / floors;
  for (let f = 1; f < floors; f++) P.line(x - jet, top + fhU * f, x + w + jet, top + fhU * f, C.timber, 2.6);
  for (let i = 0; i < posts; i += 2) {
    const a = x - jet + 2 + i * ((w + jet * 2 - 4) / posts), c = a + (w + jet * 2 - 4) / posts;
    for (let f = 0; f < floors; f++) { const y0 = top + fhU * f + 2, y1 = top + fhU * (f + 1) - 2; P.line(a, y1, c, y0, C.timber, 2); }
  }
  const nw = Math.max(1, Math.floor(w / 40));
  const lit = b.lit;
  for (let f = 0; f < floors; f++) for (let i = 0; i < nw; i++) {
    const cx = x + (w / nw) * (i + 0.5), cy = top + fhU * f + fhU * 0.5;
    P.rect(cx - 9, cy - 8, 6, 16, shutter, 1); P.rect(cx + 3, cy - 8, 6, 16, shutter, 1);
    P.rect(cx - 5, cy - 8, 10, 16, lit && (i + f) % 2 === 0 ? C.windowLit : C.glass, 1);
    if (!lit) P.line(cx - 3, cy - 5, cx + 1, cy - 5, C.glassLight, 1.5);
    P.line(cx, cy - 8, cx, cy + 8, C.timber, 1.2);
    if (R() < 0.4) { P.rect(cx - 8, cy + 8, 16, 4, C.wood, 1); for (let k = 0; k < 4; k++) P.disc(cx - 6 + k * 4, cy + 7, 1.8, pick(['#e2423b', '#f6c47c', '#e98bb0', '#f4efe6'])); }
  }
  const dx = x + w * (0.2 + R() * 0.55);
  P.poly([[dx - 9, yb], [dx - 9, yb - 24], [dx - 6, yb - 29], [dx, yb - 31], [dx + 6, yb - 29], [dx + 9, yb - 24], [dx + 9, yb]], C.door, 1);
  P.line(dx, yb - 30, dx, yb, C.doorDark, 1.2); P.disc(dx + 4, yb - 13, 1.2, C.metal);
  const lw = dx > x + w / 2 ? x + 18 : x + w - 18;
  if (Math.abs(lw - dx) > 28) { P.rect(lw - 8, yb - fh + 8, 16, 13, lit ? C.windowLit : C.glass, 1); P.line(lw, yb - fh + 8, lw, yb - fh + 21, C.timber, 1.2); }
  if (R() < 0.3) {
    const sx = dx + (dx > x + w / 2 ? -22 : 22);
    P.line(sx - 8, yb - fh - 2, sx + 8, yb - fh - 2, C.metalDark, 1.6);
    P.rect(sx - 8, yb - fh + 1, 16, 11, C.woodLight, 1); P.disc(sx, yb - fh + 6.5, 3, pick(['#c43c3c', '#e8a33a', '#3d5878']));
  }
  P.poly([[x - 8, top + 2], [x + w + 8, top + 2], [x + w + 5, ridge], [x - 5, ridge]], roof, 1);
  for (let yy = ridge + 6; yy < top; yy += 6) P.line(x - 6, yy, x + w + 6, yy, roofDark, 1);
  P.line(x - 5, ridge, x + w + 5, ridge, roofDark, 2.5);
  if (w > 120) {
    const mx = x + w / 2;
    P.poly([[mx - 12, top - 2], [mx - 12, ridge + 14], [mx, ridge + 4], [mx + 12, ridge + 14], [mx + 12, top - 2]], plaster, 1);
    P.rect(mx - 5, ridge + 14, 10, 10, lit ? C.windowLit : C.glass, 1);
  }
}

// Деревенский домик под соломой
export function drawCottage(P, b) {
  const R = rng(Math.floor(b.seed * 1e6) + 3);
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h, rh = b.d * 1.05, ridge = top - rh * 0.6;
  const wall = b.mossy ? '#cfc6b0' : C.plaster[Math.floor(R() * C.plaster.length)];
  P.poly([[x - 6, ridge], [x + w + 6, ridge], [x + w, top - rh], [x, top - rh]], C.thatchDark, 1);
  P.rect(x, top, w, h, wall, 1);
  P.line(x, top + 2, x, yb, C.timber, 3); P.line(x + w, top + 2, x + w, yb, C.timber, 3); P.line(x, top + h * 0.5, x + w, top + h * 0.5, C.timber, 2);
  const dx = x + w * (0.3 + R() * 0.4);
  P.rrect(dx - 8, yb - 24, 16, 24, 6, C.door, 1);
  const wx = dx > x + w / 2 ? x + 18 : x + w - 18;
  P.rect(wx - 7, top + 10, 14, 12, b.lit ? C.windowLit : C.glass, 1); P.line(wx, top + 10, wx, top + 22, C.timber, 1.2);
  P.ctx.beginPath();
  P.ctx.moveTo(x - 10, top + 6); P.ctx.quadraticCurveTo(x - 12, ridge, x - 2, ridge - 2);
  P.ctx.lineTo(x + w + 2, ridge - 2); P.ctx.quadraticCurveTo(x + w + 12, ridge, x + w + 10, top + 6); P.ctx.closePath();
  P.finish(C.thatch, 1);
  for (let i = 0; i < w / 7; i++) P.line(x - 4 + i * 7, top + 4, x - 2 + i * 7, ridge + 4, C.thatchDark, 1);
  if (b.mossy) { P.ellipse(x + w * 0.3, ridge + 8, 14, 5, C.moss); P.ellipse(x + w * 0.7, top, 10, 4, C.moss); }
  if (R() < 0.6) { const cx = x + w * 0.75; P.rect(cx, ridge - 14, 8, 16, C.stoneDark, 1); b.chimney = { x: cx + 4, y: ridge - 16 }; }
}

export function drawChurch(P, b, t) {
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h, rh = b.d * 0.95;
  P.poly([[x - 6, top + 2], [x + w + 6, top + 2], [x + w + 2, top - rh], [x - 2, top - rh]], '#5d6579', 1);
  for (let yy = top - rh + 8; yy < top; yy += 8) P.line(x - 4, yy, x + w + 4, yy, '#474e60', 1);
  P.rect(x, top, w, h, C.stoneLight, 1);
  for (let yy = top + 10; yy < yb; yy += 10) P.line(x + 1, yy, x + w - 1, yy, C.stoneLine, 0.7);
  for (const wx of [x + 20, x + w - 34]) { P.poly([[wx, top + 70], [wx, top + 34], [wx + 7, top + 26], [wx + 14, top + 34], [wx + 14, top + 70]], b.lit ? C.windowLit : C.glass, 1); P.line(wx + 7, top + 28, wx + 7, top + 70, C.stoneLine, 1); }
  const cx = x + w / 2, tw = 54, th = 230;
  P.rect(cx - tw / 2, yb - th, tw, th, C.stone, 1);
  for (let yy = yb - th + 12; yy < yb; yy += 12) P.line(cx - tw / 2 + 1, yy, cx + tw / 2 - 1, yy, C.stoneLine, 0.7);
  P.disc(cx, yb - th + 34, 15, '#f4efe6', 1); P.disc(cx, yb - th + 34, 1.8, OUT);
  const a = t * 0.05;
  P.line(cx, yb - th + 34, cx + Math.cos(a) * 11, yb - th + 34 + Math.sin(a) * 11, OUT, 1.6);
  P.line(cx, yb - th + 34, cx + Math.cos(a * 12) * 7, yb - th + 34 + Math.sin(a * 12) * 7, OUT, 1.6);
  P.poly([[cx - 10, yb - th + 82], [cx - 10, yb - th + 62], [cx, yb - th + 54], [cx + 10, yb - th + 62], [cx + 10, yb - th + 82]], C.metalDark, 1);
  // площадка колокольни (на неё можно встать) и шпиль над ней
  P.ellipse(cx, yb - th, tw / 2 + 4, 10, C.stoneLight, 1);
  for (let i = -2; i <= 2; i++) P.rect(cx + i * 10 - 3, yb - th - 10, 6, 8, C.stoneLight, 1);
  P.line(cx - 22, yb - th - 4, cx - 18, yb - th - 50, OUT, 2); P.line(cx + 22, yb - th - 4, cx + 18, yb - th - 50, OUT, 2);
  P.poly([[cx - tw / 2 - 2, yb - th - 46], [cx, yb - th - 120], [cx + tw / 2 + 2, yb - th - 46]], '#5d6579', 1);
  P.line(cx, yb - th - 120, cx, yb - th - 134, OUT, 2); P.line(cx - 5, yb - th - 129, cx + 5, yb - th - 129, OUT, 2);
  P.poly([[cx - 16, yb], [cx - 16, yb - 34], [cx - 10, yb - 44], [cx, yb - 48], [cx + 10, yb - 44], [cx + 16, yb - 34], [cx + 16, yb]], C.door, 1);
  P.line(cx, yb - 47, cx, yb, C.doorDark, 1.4);
  P.rect(cx - 24, yb, 48, 8, C.stone, 1);
}

export function drawBarracks(P, b, t) {
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h, rh = b.d * 0.9;
  P.poly([[x - 8, top + 2], [x + w + 8, top + 2], [x + w + 4, top - rh], [x - 4, top - rh]], '#5d6579', 1);
  for (let yy = top - rh + 7; yy < top; yy += 7) P.line(x - 6, yy, x + w + 6, yy, '#474e60', 1);
  P.rect(x, top, w, h, C.stone, 1);
  for (let yy = top + 10; yy < yb; yy += 10) P.line(x + 1, yy, x + w - 1, yy, C.stoneLine, 0.7);
  for (let i = 0; i < 6; i++) { const wx = x + 30 + i * 62; if (Math.abs(wx - (x + w / 2)) < 40) continue; P.rect(wx - 7, top + 22, 14, 22, b.lit ? C.windowLit : C.glass, 1); P.rect(wx - 9, top + 20, 18, 4, C.stoneDark, 1); }
  const cx = x + w / 2;
  P.poly([[cx - 20, yb], [cx - 20, yb - 40], [cx, yb - 54], [cx + 20, yb - 40], [cx + 20, yb]], C.doorDark, 1);
  for (const bx of [cx - 70, cx + 70]) banner(P, bx, top + 6, 26, 52, t);
}

export function drawCrypt(P, b) {
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h;
  P.rect(x, top - b.d * 0.5, w, b.d * 0.5, C.stoneDark, 1);
  P.rect(x, top, w, h, C.stone, 1);
  for (let yy = top + 10; yy < yb; yy += 10) P.line(x + 1, yy, x + w - 1, yy, C.stoneLine, 0.7);
  P.poly([[x - 6, top + 2], [x + w / 2, top - 26], [x + w + 6, top + 2]], C.stoneLight, 1);
  P.poly([[x + w / 2 - 14, yb], [x + w / 2 - 14, yb - 34], [x + w / 2, yb - 44], [x + w / 2 + 14, yb - 34], [x + w / 2 + 14, yb]], '#1e1a24', 1);
  P.ellipse(x + 14, top + 6, 12, 5, C.moss); P.ellipse(x + w - 20, yb - 6, 10, 4, C.moss);
}

// Обгоревшие стены (пепелище) или старые камни (остров)
export function drawRuin(P, b) {
  const R = rng(Math.floor(b.seed * 1e6) + 5);
  const { x, w, d, h } = b, yb = b.y + d, top = b.y - h;
  const wall = b.plain ? C.stone : '#8a7f72', dark = b.plain ? C.stoneDark : '#4a403a';
  P.rect(x, top, w, d, b.plain ? C.stoneLight : '#5b5048', 1);
  if (!b.plain) { P.rect(x + 6, top + 6, w - 12, d - 12, '#3a322e'); for (let i = 0; i < 4; i++) P.line(x + 10 + R() * (w - 20), top + 10 + R() * (d - 20), x + 10 + R() * (w - 20), top + 10 + R() * (d - 20), '#6a5446', 3); }
  const pts = [[x, yb], [x, yb - h]];
  for (let i = 1; i < 7; i++) pts.push([x + (w * i) / 7, yb - h + (i % 2 ? R() * 14 : R() * 5)]);
  pts.push([x + w, yb - h + 4], [x + w, yb]);
  P.poly(pts, wall, 1);
  for (let yy = yb - h + 12; yy < yb; yy += 9) P.line(x + 2, yy, x + w - 2, yy, dark, 0.8);
  if (!b.plain) { P.ellipse(x + w * 0.3, yb - h * 0.5, 8, 10, '#2e2622'); P.ellipse(x + w * 0.7, yb - h * 0.7, 6, 8, '#2e2622'); }
  else P.ellipse(x + w * 0.4, yb - h + 6, 10, 4, C.moss);
}

export function banner(P, x, y, w, h, t) {
  const s = Math.sin(t * 2 + x) * 2;
  P.poly([[x - w / 2, y], [x + w / 2, y], [x + w / 2 + s, y + h], [x, y + h - 9], [x - w / 2 + s, y + h]], C.banner, 1);
  P.line(x - w / 2 - 3, y, x + w / 2 + 3, y, C.woodDark, 2.5);
  emblem(P, x + s * 0.5, y + h * 0.42, w * 0.32);
}
// Эмблема ордена: стриж
export function emblem(P, x, y, s) {
  P.poly([[x, y - s * 0.3], [x + s, y - s * 0.75], [x + s * 0.45, y + s * 0.05], [x + s * 0.25, y + s * 0.65], [x, y + s * 0.3], [x - s * 0.25, y + s * 0.65], [x - s * 0.45, y + s * 0.05], [x - s, y - s * 0.75]], C.emblem);
  P.line(x, y + s * 0.3, x, y + s, C.emblem, s * 0.18);
}

// ---------- Стены-кольцо ----------
function bricks(P, x, y, w, h) {
  for (let r = 0, yy = y + 14; yy < y + h - 4; r++, yy += 14) {
    P.line(x, yy, x + w, yy, C.stoneLine, 1);
    for (let xx = x + (r % 2) * 20; xx < x + w; xx += 40) P.line(xx, yy, xx, Math.min(yy + 14, y + h), C.stoneLine, 1);
  }
}
export function drawHWall(P, o, t) {
  const x = o.x0, w = o.w, y = o.wy, top = y - WH, face = y + WT - WH;
  P.rect(x, top, w, WT, C.stoneLight);
  for (let xx = x + 4; xx < x + w - 10; xx += 30) P.rect(xx, top - 12, 16, 12, C.stoneLight, 1);
  for (let xx = x + 4; xx < x + w - 10; xx += 30) P.rect(xx, face - 10, 16, 10, C.stone, 1);
  P.rect(x, face, w, WH, C.stone);
  bricks(P, x, face, w, WH);
  P.rect(x, y + WT - 8, w, 8, C.stoneDark);
  P.line(x, top, x + w, top, OUT, P.lw); P.line(x, face, x + w, face, OUT, P.lw); P.line(x, y + WT, x + w, y + WT, OUT, P.lw);
  if (o.eL) P.line(x, top, x, y + WT, OUT, P.lw);
  if (o.eR) P.line(x + w, top, x + w, y + WT, OUT, P.lw);
  for (let bx = Math.ceil((x + 120) / 500) * 500 - 120; bx < x + w - 30; bx += 500) if (bx > x + 30) banner(P, bx, face + 8, 34, 70, t);
}
export function drawVWall(P, o) {
  const x = o.wx, y0 = o.y0, d = o.d, top = y0 - WH;
  P.rect(x, top, WT, d, C.stoneLight);
  for (let yy = top + 6; yy < top + d - 4; yy += 30) { P.rect(x, yy - 10, 12, 10, C.stoneLight, 1); P.rect(x + WT - 12, yy - 10, 12, 10, C.stone, 1); }
  P.line(x, top, x, top + d, OUT, P.lw); P.line(x + WT, top, x + WT, top + d, OUT, P.lw);
  if (o.face) { P.rect(x, y0 + d - WH, WT, WH, C.stone, 1); bricks(P, x, y0 + d - WH, WT, WH); }
}
export function drawGate(P, o) {
  const x = o.gx, w = o.w, y = o.gy, top = y - WH, face = y + WT - WH;
  P.rect(x, top, w, WT, C.stoneLight);
  P.rect(x - 2, top - 14, w + 4, 14, C.stone, 1);
  P.rect(x, face, w, WH, C.stone);
  bricks(P, x, face, w, WH);
  P.poly([[x + 8, y + WT], [x + 8, face + 50], [x + 22, face + 32], [x + w / 2, face + 26], [x + w - 22, face + 32], [x + w - 8, face + 50], [x + w - 8, y + WT]], '#2a2430', 1);
  for (let xx = x + 16; xx < x + w - 10; xx += 12) P.line(xx, face + 34, xx, face + 58, C.metal, 2.5);
  P.line(x + 12, face + 58, x + w - 12, face + 58, C.metal, 2.5);
  P.line(x, top, x + w, top, OUT, P.lw); P.line(x, face, x + w, face, OUT, P.lw);
  emblem(P, x + w / 2, face + 12, 10);
}
export function drawVGate(P, o) {
  const x = o.wx, top = o.y0 - WH;
  P.rect(x, top, WT, o.d, C.stone, 1);
  for (let yy = top + 8; yy < top + o.d; yy += 12) P.line(x + 8, yy, x + WT - 8, yy, C.woodDark, 2);
  emblem(P, x + WT / 2, top + o.d / 2, 12);
}
export function drawTower(P, x, y, t) {
  const r = 54, hgt = 250, topY = y - hgt;
  P.rect(x - r, topY, r * 2, hgt, C.stone);
  P.ellipse(x, y, r, 17, C.stone);
  P.line(x - r, topY, x - r, y, OUT, P.lw); P.line(x + r, topY, x + r, y, OUT, P.lw);
  P.ctx.beginPath(); P.ctx.ellipse(x, y, r, 17, 0, 0, Math.PI); P.ctx.strokeStyle = OUT; P.ctx.lineWidth = P.lw; P.ctx.stroke();
  P.rect(x + r * 0.35, topY, r * 0.65, hgt, 'rgba(42,34,54,0.12)');
  for (let yy = topY + 16; yy < y; yy += 16) { P.ctx.beginPath(); P.ctx.ellipse(x, yy, r, 6, 0, 0, Math.PI); P.ctx.strokeStyle = C.stoneLine; P.ctx.lineWidth = 0.8; P.ctx.stroke(); }
  for (const dy of [70, 150]) P.rect(x - 3, topY + dy, 6, 18, '#2e2a2b', 1);
  P.ellipse(x, topY, r + 4, 18, C.stoneLight, 1);
  P.ellipse(x, topY, r - 8, 12, C.stone);
  for (let i = 0; i < 10; i++) { const a = (i / 10) * Math.PI * 2; const mx = x + Math.cos(a) * (r - 1), my = topY + Math.sin(a) * 17; if (Math.sin(a) > -0.2) P.rect(mx - 6, my - 10, 12, 10, C.stoneLight, 1); }
  P.line(x, topY - 4, x, topY - 54, OUT, 2);
  P.poly([[x, topY - 54], [x + 22 + Math.sin(t * 3 + x) * 3, topY - 48], [x, topY - 40]], C.banner, 1);
}
export function drawCannon(P, x, y) {
  P.ellipse(x, y - 6, 16, 6, C.woodDark, 1);
  P.rrect(x - 5, y - 40, 10, 32, 4, C.metalDark, 1);
  P.disc(x - 12, y - 4, 6, C.wood, 1); P.disc(x + 12, y - 4, 6, C.wood, 1);
}

// ---------- Деревья ----------
function treeShape(P, type, r, s, autumn) {
  if (type === 'pine') {
    const H = [96, 116, 136][s], w = H * 0.32;
    P.rect(-4, -18, 8, 18, C.trunk, 1);
    for (let i = 0; i < 3; i++) {
      const yb = -12 - i * H * 0.24, ww = w * (1 - i * 0.22);
      P.poly([[-ww, yb], [0, yb - H * 0.42], [ww, yb]], i % 2 ? C.pineDark : C.pine, 1);
      P.poly([[-ww * 0.2, yb - 4], [0, yb - H * 0.36], [ww * 0.35, yb - 6]], C.pineLight);
    }
    return;
  }
  if (type === 'dead') {
    P.rect(-4, -50, 8, 50, '#5a4a40', 1);
    for (const [a, l, y] of [[-0.9, 26, -40], [0.8, 30, -46], [-0.4, 20, -60], [0.3, 22, -66]]) { P.line(0, y, Math.sin(a) * l, y - Math.cos(a) * l, OUT, 5); P.line(0, y, Math.sin(a) * l, y - Math.cos(a) * l, '#5a4a40', 2.5); }
    return;
  }
  const birch = type === 'birch';
  const [c, cd, cl] = birch ? [C.birch, C.birchDark, C.leafLight] : autumn ? [C.leafAutumn, C.leafAutumnDark, C.leafAutumnLight] : [C.leaf, C.leafDark, C.leafLight];
  P.rect(-4.5, -34, 9, 34, birch ? C.birchBark : C.trunk, 1);
  if (birch) for (let y = -30; y < -4; y += 8) P.line(-4, y, 0, y + 1, OUT, 1.2);
  P.disc(0, -40 - r * 0.6, r, c, 1);
  P.disc(r * 0.4, -34 - r * 0.4, r * 0.62, cd, 1);
  P.disc(-r * 0.45, -36 - r * 0.5, r * 0.6, c, 1);
  P.disc(-r * 0.15, -46 - r * 0.9, r * 0.55, c, 1);
  P.disc(-r * 0.3, -48 - r * 0.85, r * 0.28, cl);
  if (type === 'fruit') for (let i = 0; i < 7; i++) P.disc(Math.cos(i * 2.4) * r * 0.6, -40 - r * 0.6 + Math.sin(i * 2.4) * r * 0.5, 2.4, i % 2 ? '#e2423b' : '#f0b25a', 1);
}
export function drawTree(P, o) {
  const r = o.r || 24, s = o.s || 0;
  if (o.type === 'pine') { const Hh = [96, 116, 136][s], w = Hh * 0.32 + 4; cached(P, `pine|${s}`, -w, -Hh - 8, w, 6, (Q) => treeShape(Q, 'pine', r, s), o.x, o.y); return; }
  if (o.type === 'dead') { cached(P, 'dead', -36, -96, 36, 6, (Q) => treeShape(Q, 'dead', r, 0), o.x, o.y); return; }
  const w = r * 1.5 + 6;
  cached(P, `${o.type}|${r}|${o.autumn ? 1 : 0}`, -w, -(52 + r * 2.4), w, 6, (Q) => treeShape(Q, o.type, r, 0, o.autumn), o.x, o.y);
}

// ---------- Камни и природа ----------
function rockShape(P, r, h, v) {
  const R = rng(v * 97 + 11);
  const pts = [[-r, 0], [-r * (0.9 + R() * 0.1), -h * 0.5], [-r * 0.6, -h * (0.9 + R() * 0.1)], [r * (0.05 + R() * 0.2), -h], [r * 0.7, -h * (0.8 + R() * 0.1)], [r, -h * 0.4], [r * 0.9, 0]];
  P.poly(pts, C.rock, 1);
  P.poly([[-r * 0.55, -h * 0.88], [r * 0.1, -h * 0.98], [r * 0.6, -h * 0.82], [r * 0.1, -h * 0.72]], C.rockLight);
  P.poly([[r * 0.35, -h * 0.6], [r, -h * 0.4], [r * 0.9, 0], [r * 0.3, 0]], C.rockDark);
  P.line(-r * 0.3, -h * 0.6, -r * 0.1, -h * 0.35, C.rockDark, 1.5);
  if (v % 2 === 0) P.ellipse(-r * 0.2, -h * 0.92, r * 0.35, 4, C.moss);
}
export function drawRock(P, o) {
  const r = Math.round(o.r / 4) * 4, h = Math.round(o.h / 8) * 8;
  cached(P, `rock|${o.v}|${r}|${h}`, -r - 4, -h - 6, r + 4, 6, (Q) => rockShape(Q, r, h, o.v), o.x, o.y);
}
export function drawBush(P, o) {
  const r = Math.round(o.r);
  cached(P, `bush|${r}|${o.v}`, -r * 1.6, -r * 1.8, r * 1.6, 4, (Q) => {
    Q.disc(-r * 0.6, -r * 0.6, r * 0.75, C.leafDark, 1); Q.disc(r * 0.6, -r * 0.6, r * 0.75, C.leafDark, 1); Q.disc(0, -r, r, o.v === 2 ? C.birch : C.leaf, 1); Q.disc(-r * 0.3, -r * 1.3, r * 0.3, C.leafLight);
  }, o.x, o.y);
}
export function drawBerry(P, o) {
  drawBush(P, { x: o.x, y: o.y, r: 13, v: 0 });
  if (o.b.ready) for (let i = 0; i < 6; i++) P.disc(o.x + Math.cos(i * 2.1) * 9, o.y - 13 + Math.sin(i * 2.1) * 7, 2.4, C.berry, 1);
}
export function drawFlowers(P, o) { for (let i = 0; i < 6; i++) { const a = i * 2.3; P.disc(o.x + Math.cos(a) * 10, o.y + Math.sin(a) * 5, 2.2, i % 3 ? o.c : '#f6c47c'); } }
export function drawReeds(P, o, t) { for (let i = 0; i < 5; i++) { const x = o.x - 8 + i * 4, s = Math.sin(t * 1.5 + x) * 2; P.line(x, o.y, x + s, o.y - 18 - (i % 2) * 6, C.reed, 2); if (i % 2) P.ellipse(x + s, o.y - 22, 1.8, 4, C.woodDark); } }

// ---------- Особые места ----------
export function drawWatchtower(P, x, y) {
  const r = 46, hgt = 300, topY = y - hgt;
  P.rect(x - r, topY, r * 2, hgt, C.stoneDark);
  P.ellipse(x, y, r, 15, C.stoneDark);
  P.line(x - r, topY, x - r, y, OUT, P.lw); P.line(x + r, topY, x + r, y, OUT, P.lw);
  P.ctx.beginPath(); P.ctx.ellipse(x, y, r, 15, 0, 0, Math.PI); P.ctx.strokeStyle = OUT; P.ctx.lineWidth = P.lw; P.ctx.stroke();
  for (let yy = topY + 16; yy < y; yy += 16) P.line(x - r + 2, yy, x + r - 2, yy, '#7a7262', 0.8);
  P.rect(x + r * 0.3, topY, r * 0.7, hgt, 'rgba(42,34,54,0.14)');
  for (const dy of [60, 140, 220]) P.rect(x - 4, topY + dy, 8, 22, '#2a2430', 1);
  P.poly([[x - 30, topY + 120], [x - 14, topY + 180], [x - 26, topY + 240]], C.moss);
  P.ellipse(x, topY, r + 2, 15, C.stone, 1); P.ellipse(x, topY, r - 8, 10, '#7a7262');
  P.poly([[x - r - 2, topY], [x - r, topY - 20], [x - r + 14, topY - 12], [x - r + 24, topY - 26], [x - r + 34, topY - 6], [x - 6, topY - 4]], C.stone, 1);
  P.poly([[x + 10, topY - 4], [x + 22, topY - 18], [x + 32, topY - 8], [x + r + 2, topY - 30], [x + r + 2, topY]], C.stone, 1);
}
export function drawPillar(P, x, y) {
  cached(P, 'pillar', -44, -236, 44, 8, (Q) => {
    Q.poly([[-34, 0], [-28, -80], [-22, -170], [-14, -222], [6, -230], [18, -200], [26, -120], [36, 0]], C.rock, 1);
    Q.poly([[8, -200], [26, -120], [36, 0], [14, 0], [12, -110]], C.rockDark);
    for (const y of [-60, -120, -180]) Q.line(-24, y, -6, y + 10, C.rockDark, 1.5);
    Q.ellipse(-4, -224, 14, 5, C.moss);
  }, x, y);
}
export function drawSkull(P, x, y) {
  cached(P, 'skull', -64, -90, 64, 10, (Q) => {
    Q.ellipse(0, -4, 58, 14, C.rockDark, 1);
    Q.poly([[-54, -4], [-58, -40], [-40, -74], [0, -84], [40, -74], [58, -40], [54, -4]], '#d6cfc1', 1);
    Q.ellipse(-22, -38, 13, 11, '#2a2430', 1); Q.ellipse(22, -38, 13, 11, '#2a2430', 1);
    Q.poly([[-4, -24], [4, -24], [0, -14]], '#2a2430');
    for (let i = -3; i <= 3; i++) Q.rect(i * 9 - 3, -8, 6, 8, '#e6dfd1', 1);
    Q.line(10, -80, 18, -58, C.stoneLine, 1.5); Q.ellipse(-30, -70, 14, 5, C.moss);
  }, x, y);
}
export function drawRib(P, x, y, s) {
  const ctx = P.ctx;
  ctx.beginPath(); ctx.moveTo(x - 28, y); ctx.quadraticCurveTo(x - 34, y - 130 * s, x, y - 128 * s); ctx.quadraticCurveTo(x + 34, y - 130 * s, x + 28, y);
  ctx.lineCap = 'round'; ctx.strokeStyle = OUT; ctx.lineWidth = 13; ctx.stroke(); ctx.strokeStyle = '#ddd6c8'; ctx.lineWidth = 9; ctx.stroke();
}
export function drawSpine(P, x, y) { for (let i = 0; i < 9; i++) P.ellipse(x - 200 + i * 40, y, 14, 8, '#cfc8ba', 1); }
export function drawStone(P, o, night) {
  const h = o.h;
  P.rrect(o.x - 14, o.y - h, 28, h, 6, C.rockDark, 1);
  P.rect(o.x + 2, o.y - h + 4, 10, h - 6, '#6d675d');
  for (let i = 0; i < 3; i++) P.line(o.x - 6, o.y - h + 16 + i * 16, o.x + 2, o.y - h + 22 + i * 16, night ? C.core : '#5d574e', night ? 2 : 1.4);
  if (night) P.glow(o.x, o.y - h * 0.6, 40, C.core, 0.25);
}
export function drawGrave(P, o) {
  if (o.v === 2) { P.line(o.x, o.y, o.x, o.y - 24, OUT, 5); P.line(o.x, o.y, o.x, o.y - 24, C.woodDark, 3); P.line(o.x - 7, o.y - 17, o.x + 7, o.y - 17, OUT, 5); P.line(o.x - 7, o.y - 17, o.x + 7, o.y - 17, C.woodDark, 3); }
  else { P.rrect(o.x - 8, o.y - 22, 16, 22, [7, 7, 1, 1], o.v ? C.stone : C.rock, 1); P.line(o.x - 4, o.y - 14, o.x + 4, o.y - 14, C.stoneLine, 1.2); }
  P.ellipse(o.x, o.y + 6, 11, 4, C.dirtDark);
}
export function drawFence(P, o) {
  const x0 = o.x - o.w / 2;
  for (let x = x0; x <= o.x + o.w / 2; x += 24) { if (Math.abs(x - o.x) < 26) continue; P.rect(x - 2, o.y - 20, 4, 20, C.woodDark, 1); }
  P.line(x0, o.y - 14, o.x - 26, o.y - 14, C.woodDark, 2.5); P.line(o.x + 26, o.y - 14, o.x + o.w / 2, o.y - 14, C.woodDark, 2.5);
}
export function drawTent(P, o) {
  const { x, y } = o;
  P.poly([[x - 36, y], [x - 26, y - 46], [x + 26, y - 46], [x + 36, y]], o.c, 1);
  P.poly([[x - 26, y - 46], [x + 26, y - 46], [x + 20, y - 58], [x - 20, y - 58]], C.tentDark, 1);
  P.poly([[x - 10, y], [x, y - 32], [x + 10, y]], '#3a3040', 1);
  P.line(x - 30, y - 50, x - 44, y + 2, '#8a7a5a', 1); P.line(x + 30, y - 50, x + 44, y + 2, '#8a7a5a', 1);
}
export function drawCampfire(P, o, t, q) {
  const { x, y } = o;
  for (let i = 0; i < 8; i++) { const a = (i / 8) * Math.PI * 2; P.disc(x + Math.cos(a) * 16, y + Math.sin(a) * 7, 4.5, C.stoneDark, 1); }
  P.line(x - 12, y + 2, x + 12, y - 4, C.woodDark, 5); P.line(x - 12, y - 4, x + 12, y + 2, C.wood, 5);
  for (let i = 0; i < 3; i++) {
    const f = Math.sin(t * 9 + i * 2) * 3, hh = 22 + i * 4 + f;
    P.poly([[x - 9 + i * 6, y], [x - 6 + i * 6 + f * 0.3, y - hh], [x - 1 + i * 6, y]], i === 1 ? C.fireHot : C.fire);
  }
  if (q.light) P.glow(x, y - 12, 50, C.fire, 0.35);
}
export function drawBannerPole(P, x, y, t) { P.rect(x - 2.5, y - 120, 5, 120, C.woodDark, 1); banner(P, x + 16, y - 116, 26, 48, t); }
export function drawJetty(P, x, y) {
  P.rect(x - 70, y - 10, 140, 22, C.wood, 1);
  for (let xx = x - 64; xx < x + 70; xx += 10) P.line(xx, y - 9, xx, y + 11, C.woodDark, 1);
}
export function drawAltar(P, x, y) { P.rect(x - 30, y - 26, 60, 18, C.rockLight, 1); P.rect(x - 30, y - 8, 60, 10, C.rockDark, 1); }
export function drawChest(P, o, t) {
  const c = o.c, x = c.x, y = c.y - c.z;
  if (!c.opened) { const g = 0.5 + 0.5 * Math.sin(t * 3); P.glow(x, y - 8, 26, C.lantern, 0.25 + g * 0.2); }
  P.ellipse(x, y + 1, 12, 3.5, C.shadow);
  P.rect(x - 11, y - 12, 22, 12, C.wood, 1);
  if (c.opened) P.poly([[x - 11, y - 12], [x + 11, y - 12], [x + 9, y - 24], [x - 9, y - 24]], C.woodDark, 1);
  else P.rrect(x - 11, y - 18, 22, 7, [4, 4, 0, 0], C.woodLight, 1);
  P.line(x - 6, y - 18, x - 6, y, C.metalDark, 1.6); P.line(x + 6, y - 18, x + 6, y, C.metalDark, 1.6);
  P.rect(x - 2, y - 13, 4, 4, C.lantern, 1);
}

// ---------- Предметы ----------
export function drawLantern(P, l, q, t, night) {
  P.rect(l.x - 2, l.y - 46, 4, 46, C.woodDark, 1);
  P.line(l.x, l.y - 44, l.x + 10, l.y - 44, C.metalDark, 2);
  P.line(l.x + 9, l.y - 44, l.x + 9, l.y - 38, C.metalDark, 1.2);
  P.rect(l.x + 5, l.y - 38, 8, 11, night ? C.fireHot : C.lantern, 1);
  P.poly([[l.x + 4, l.y - 38], [l.x + 9, l.y - 42], [l.x + 14, l.y - 38]], C.metalDark, 1);
  if (q.light) P.glow(l.x + 9, l.y - 32, night ? 40 : 26, C.lantern, (night ? 0.45 : 0.22) + 0.05 * Math.sin(t * 7 + l.x));
}

export function drawProp(P, p, t) {
  const { x, y } = p;
  switch (p.kind) {
    case 'well':
      P.ellipse(x, y, 26, 12, C.stone, 1); P.ellipse(x, y - 2, 18, 7, '#2e3a48', 1);
      P.rect(x - 24, y - 44, 5, 42, C.woodDark, 1); P.rect(x + 19, y - 44, 5, 42, C.woodDark, 1);
      P.poly([[x - 30, y - 40], [x, y - 60], [x + 30, y - 40]], C.roofs[0][0], 1);
      P.line(x - 20, y - 36, x + 20, y - 36, C.wood, 3); P.line(x + 4, y - 36, x + 4, y - 20, '#8a7a5a', 1); P.rect(x, y - 20, 8, 7, C.wood, 1);
      break;
    case 'stall': {
      P.rect(x - 32, y - 18, 64, 18, C.wood, 1);
      const goods = [C.fruit, ['#d9b26a', '#c49a6c', '#e8c890'], ['#7a8f5a', '#5f9a5a', '#a8c070'], ['#c43c3c', '#e8a33a', '#f0d060']][p.goods % 4];
      for (let i = 0; i < 9; i++) P.disc(x - 26 + i * 6.5, y - 20, 3.2, goods[i % goods.length], 1);
      P.rect(x - 32, y - 46, 3, 30, C.woodDark, 1); P.rect(x + 29, y - 46, 3, 30, C.woodDark, 1);
      for (let i = 0; i < 6; i++) P.rect(x - 36 + i * 12, y - 56, 12, 12, i % 2 ? p.c2 : p.c);
      P.rect(x - 36, y - 56, 72, 12, null, 1);
      for (let i = 0; i < 6; i++) P.ellipse(x - 30 + i * 12, y - 44, 6, 3, i % 2 ? p.c2 : p.c, 1);
      break;
    }
    case 'cart':
      P.rect(x - 26, y - 26, 52, 16, C.wood, 1); P.ellipse(x, y - 30, 26, 10, C.hay, 1); P.ellipse(x - 6, y - 34, 14, 6, C.hayDark);
      P.disc(x - 16, y - 8, 9, C.woodDark, 1); P.disc(x + 16, y - 8, 9, C.woodDark, 1); P.disc(x - 16, y - 8, 2, OUT); P.disc(x + 16, y - 8, 2, OUT);
      P.line(x + 26, y - 16, x + 46, y - 8, C.woodDark, 3);
      break;
    case 'barrels':
      for (const [dx, dy] of [[-10, 0], [10, 0], [0, -14]]) { P.rrect(x + dx - 9, y + dy - 20, 18, 20, 5, C.wood, 1); P.line(x + dx - 9, y + dy - 14, x + dx + 9, y + dy - 14, C.metalDark, 1.5); P.ellipse(x + dx, y + dy - 20, 9, 3.5, C.woodLight, 1); }
      break;
    case 'crates':
      for (const [dx, dy] of [[-10, 0], [10, 0], [0, -16]]) { P.rect(x + dx - 9, y + dy - 17, 18, 17, C.woodLight, 1); P.line(x + dx - 9, y + dy - 17, x + dx + 9, y + dy, C.woodDark, 1.2); }
      break;
    case 'laundry': {
      P.rect(x - 2, y - 40, 4, 40, C.woodDark, 1); P.rect(x + p.w - 2, y - 40, 4, 40, C.woodDark, 1);
      P.ctx.beginPath(); P.ctx.moveTo(x, y - 38); P.ctx.quadraticCurveTo(x + p.w / 2, y - 30, x + p.w, y - 38); P.ctx.strokeStyle = '#8a7a5a'; P.ctx.lineWidth = 1; P.ctx.stroke();
      p.colors.forEach((c, i) => { const cx = x + 14 + i * 26, sway = Math.sin(t * 2 + i) * 2; P.poly([[cx, y - 35], [cx + 18, y - 35], [cx + 18 + sway, y - 14], [cx + sway, y - 14]], c, 1); });
      break;
    }
    case 'rack':
      P.rect(x - 20, y - 26, 40, 26, C.woodDark, 1);
      for (let i = 0; i < 4; i++) P.line(x - 14 + i * 9, y - 32, x - 14 + i * 9, y - 2, C.steel, 2);
      break;
    case 'anvil':
      P.rect(x - 7, y - 14, 14, 14, C.woodDark, 1); P.poly([[x - 16, y - 22], [x + 12, y - 22], [x + 18, y - 18], [x + 12, y - 14], [x - 12, y - 14]], C.metalDark, 1);
      break;
    case 'hay':
      P.ellipse(x, y - 12, 22, 16, C.hay, 1); P.ellipse(x - 6, y - 18, 10, 6, C.hayDark);
      break;
    case 'crane': {
      P.rect(x - 22, y - 12, 44, 12, C.woodDark, 1);
      P.ctx.lineWidth = 3; P.ctx.strokeStyle = C.wood; P.ctx.beginPath(); P.ctx.arc(x - 6, y - 34, 22, 0, 7); P.ctx.stroke();
      const a = t * 0.6;
      for (let i = 0; i < 4; i++) P.line(x - 6, y - 34, x - 6 + Math.cos(a + i * 0.785) * 22, y - 34 + Math.sin(a + i * 0.785) * 22, C.woodDark, 2);
      P.rect(x + 12, y - 110, 8, 110, C.wood, 1);
      P.poly([[x + 12, y - 108], [x + 52, y - 132], [x + 55, y - 126], [x + 20, y - 100]], C.wood, 1);
      P.line(x + 50, y - 128, x + 50, y - 80 + Math.sin(t) * 4, '#8a7a5a', 1.2);
      P.rect(x + 45, y - 80 + Math.sin(t) * 4, 10, 8, C.woodLight, 1);
      break;
    }
    case 'boat':
      P.ellipse(x, y, 36, 11, C.woodDark, 1); P.ellipse(x, y - 3, 30, 7, C.wood, 1);
      P.line(x - 8, y - 8, x - 8, y + 2, C.woodDark, 3); P.line(x + 10, y - 8, x + 10, y + 2, C.woodDark, 3);
      break;
    case 'sailboat': {
      const s = Math.sin(t * 1.3) * 2;
      P.ellipse(x, y + s, 46, 13, C.woodDark, 1); P.ellipse(x, y - 3 + s, 40, 8, C.wood, 1);
      P.rect(x - 2, y - 92 + s, 4, 90, C.woodDark, 1);
      P.poly([[x + 3, y - 88 + s], [x + 3, y - 14 + s], [x + 42 + Math.sin(t * 2) * 3, y - 18 + s]], '#f4efe6', 1);
      P.poly([[x - 2, y - 92 + s], [x - 18, y - 86 + s], [x - 2, y - 80 + s]], C.banner, 1);
      break;
    }
    case 'windmill': {
      P.ellipse(x, y, 38, 12, C.stoneDark, 1);
      P.poly([[x - 34, y], [x - 22, y - 120], [x + 22, y - 120], [x + 34, y]], C.stoneLight, 1);
      for (let yy = y - 110; yy < y; yy += 12) P.line(x - 30 + (y - yy) * 0.1, yy, x + 30 - (y - yy) * 0.1, yy, C.stoneLine, 0.8);
      P.poly([[x - 9, y], [x - 9, y - 22], [x, y - 28], [x + 9, y - 22], [x + 9, y]], C.door, 1);
      P.ellipse(x, y - 122, 26, 9, C.stone, 1);
      P.poly([[x - 26, y - 122], [x, y - 156], [x + 26, y - 122]], C.roofs[2][0], 1);
      const hx = x, hy = y - 132, a = t * 0.8;
      for (let i = 0; i < 4; i++) {
        const ang = a + (i * Math.PI) / 2, c = Math.cos(ang), s = Math.sin(ang), px = -s, py = c;
        const p0 = [hx + c * 8, hy + s * 8], p1 = [hx + c * 78, hy + s * 78];
        P.poly([[p0[0], p0[1]], [p1[0], p1[1]], [p1[0] + px * 14, p1[1] + py * 14], [p0[0] + px * 10, p0[1] + py * 10]], 'rgba(244,239,230,0.92)', 1);
        P.line(hx, hy, p1[0], p1[1], C.woodDark, 3);
      }
      P.disc(hx, hy, 6, C.woodDark, 1);
      break;
    }
  }
}

export function drawDummy(P, d, t) {
  const a = Math.sin(t * 18) * d.wob * 0.35;
  P.ctx.save(); P.ctx.translate(d.x, d.y); P.ctx.rotate(a);
  P.rect(-2.5, -44, 5, 44, C.woodDark, 1);
  P.line(-16, -34, 16, -34, C.woodDark, 4);
  P.ellipse(0, -30, 11, 13, C.hay, 1); P.ellipse(0, -30, 5, 5, C.banner, 1); P.ellipse(0, -30, 2, 2, '#f4efe6');
  P.disc(0, -48, 7, '#d9c49a', 1); P.line(-3, -49, -1, -49, OUT, 1.2); P.line(1.5, -49, 3.5, -49, OUT, 1.2);
  P.ctx.restore();
}

// ---------- Люди ----------
// Фигура ~34 пикселя ростом. look: цвета и головной убор, cloak — плащ.
export function person(P, x, y, dir, f, flip, look, z = 0) {
  const ctx = P.ctx, lw = P.lw;
  if (look.shadow !== false) P.ellipse(x, y, 9, 3, C.shadow);
  ctx.save();
  ctx.translate(x + (look.lean || 0), y - z);
  ctx.scale(flip ? -2 : 2, 2);
  P.lw = lw / 2;
  shapes(P, dir, f, look);
  P.lw = lw;
  ctx.restore();
}

function shapes(P, dir, f, L) {
  const ph = [0, 1, 0, -1][f], b = f % 2 ? 0.6 : 0, hy = -15.8 + b, kid = L.kid ? 0.82 : 1;
  const cloak = L.cloak || L.cape;
  if (kid !== 1) P.ctx.scale(kid, kid);
  const legs = () => {
    if (L.air) { P.rect(-2.8, -6, 2.3, 3.5, L.pants, 1); P.rect(0.5, -5, 2.3, 3.5, L.pants, 1); return; }
    if (dir === 'side') { P.rect(-1.6 - ph * 1.2, -5, 2.2, 5, shade(L.pants), 1); P.rect(-0.6 + ph * 1.2, -5, 2.2, 5, L.pants, 1); P.rect(-0.6 + ph * 1.2, -1.3, 2.6, 1.3, '#3a2a24'); }
    else { const l1 = ph === 1 ? 1 : 0, l2 = ph === -1 ? 1 : 0; P.rect(-2.8, -5, 2.3, 5 - l1, L.pants, 1); P.rect(0.5, -5, 2.3, 5 - l2, L.pants, 1); P.rect(-2.8, -1.4 - l1, 2.3, 1.4, '#3a2a24'); P.rect(0.5, -1.4 - l2, 2.3, 1.4, '#3a2a24'); }
  };
  const body = () => {
    P.rrect(-3.3, -12.6 + b, 6.6, 8, 1.2, L.cloth, 1);
    if (L.hero) { P.rect(-3.3, -7.4 + b, 6.6, 1.2, '#7d7b91'); if (dir !== 'up') { P.rect(-0.8, -7.7 + b, 1.6, 1.6, '#c9c7d6'); P.line(-2.6, -12.4 + b, 1.8, -7.6 + b, '#7d5636', 0.6); } }
    else if (L.apron && dir !== 'up') P.rect(-2.3, -9 + b, 4.6, 4.4, '#f4efe6', 1);
  };
  const hat = () => {
    if (L.hat === 'cap') P.poly([[-3.8, hy - 1], [-3, hy - 3.6], [3, hy - 3.6], [3.8, hy - 1]], '#6a4a3a', 1);
    if (L.hat === 'hood') P.poly([[-4.2, hy + 2], [-4, hy - 2.8], [-1.5, hy - 4.6], [1.5, hy - 4.6], [4, hy - 2.8], [4.2, hy + 2], [2.8, hy - 1], [-2.8, hy - 1]], shade(L.cloth), 1);
    if (L.hat === 'kerchief') P.poly([[-3.9, hy - 0.5], [-3.2, hy - 3], [0, hy - 4], [3.2, hy - 3], [3.9, hy - 0.5]], '#c8322b', 1);
    if (L.hat === 'helmet') { P.poly([[-4.1, hy - 0.4], [-3.4, hy - 3.2], [0, hy - 4.4], [3.4, hy - 3.2], [4.1, hy - 0.4]], '#9aa0ad', 1); P.line(-4.4, hy - 0.4, 4.4, hy - 0.4, '#5b5f6b', 0.8); }
  };
  const head = () => {
    if (dir === 'up') { P.disc(0, hy, 3.6, L.hair, 1); hat(); return; }
    P.disc(0, hy, 3.6, L.skin, 1);
    if (dir === 'down') {
      P.poly([[-3.7, hy - 0.2], [-3.3, hy - 2.5], [-1.5, hy - 3.9], [1.5, hy - 3.9], [3.3, hy - 2.5], [3.7, hy - 0.2], [2.3, hy - 1.7], [-2.3, hy - 1.7]], L.hair);
      if (L.blink) { P.line(-1.7, hy + 0.4, -0.9, hy + 0.4, '#2a1f2d', 0.6); P.line(0.9, hy + 0.4, 1.7, hy + 0.4, '#2a1f2d', 0.6); }
      else { P.rect(-1.7, hy - 0.3, 0.8, 1.3, '#2a1f2d'); P.rect(0.9, hy - 0.3, 0.8, 1.3, '#2a1f2d'); }
    } else {
      P.poly([[-3.7, hy + 1.2], [-3.6, hy - 2.3], [-1.5, hy - 3.9], [1.9, hy - 3.7], [2.8, hy - 2.2], [0.4, hy - 1.7], [-0.7, hy + 1]], L.hair);
      P.rect(1.6, hy - 0.3, 0.8, 1.3, '#2a1f2d');
    }
    hat();
  };
  const spear = () => { if (L.spear) { P.line(4.2, -20 + b, 4.2, 0, '#7d5636', 0.8); P.poly([[4.2, -23 + b], [5.3, -20 + b], [3.1, -20 + b]], '#c9c7d6', 1); } };
  const tank = () => { if (L.hero) { P.rrect(-2.2, -13.6 + b, 4.4, 3, 1.2, '#c9c7d6', 1); } };
  if (dir === 'up') {
    legs(); body();
    if (cloak) { const fl = L.air ? 1.2 : L.flutter || 0; P.poly([[-4, -13 + b], [4, -13 + b], [4.7 + fl, -4.3 + fl * 0.5], [-4.7 - fl, -4.3 + fl * 0.5]], cloak, 1); if (L.hero) emblemSmall(P, 0, -9 + b); }
    tank(); head(); spear();
  } else {
    if (cloak) {
      if (dir === 'side') { const fl = (L.air ? 3 : 0) + (L.flutter || 0) * 2; P.poly([[-1, -13 + b], [1.5, -13 + b], [-2.5, -4], [-6.5 - ph * 0.5 - fl, -5.5 - fl * 0.7]], cloak, 1); }
      else P.poly([[-4, -13 + b], [4, -13 + b], [5, -4.6], [-5, -4.6]], shade(cloak), 1);
    }
    legs(); body(); head(); spear();
  }
}
function emblemSmall(P, x, y) { P.poly([[x, y - 0.4], [x + 1.6, y - 1.3], [x + 0.6, y + 0.2], [x, y + 0.8], [x - 0.6, y + 0.2], [x - 1.6, y - 1.3]], '#f4efe6'); }
function shade(c) { const n = parseInt(c.slice(1), 16); const k = 0.72; return `rgb(${((n >> 16) & 255) * k | 0},${((n >> 8) & 255) * k | 0},${(n & 255) * k | 0})`; }

// Пугало: шест, мешок с нашитым лицом, поворачивает голову за героем
export function drawScarecrow(P, n, t, look) {
  const { x, y } = n, s = n.flip ? -1 : 1, tilt = Math.sin(t * 0.7) * 0.06;
  P.ellipse(x, y, 9, 3, C.shadow);
  P.rect(x - 1.5, y - 56, 3, 56, C.woodDark, 1);
  P.line(x - 22, y - 40, x + 22, y - 40, C.woodDark, 3.5);
  P.poly([[x - 10, y - 42], [x + 10, y - 42], [x + 12, y - 18], [x - 12, y - 18]], look.cloth, 1);
  for (const hx of [-22, 22]) P.poly([[x + hx, y - 41], [x + hx + Math.sign(hx) * 6, y - 36], [x + hx + Math.sign(hx) * 3, y - 33]], C.hay, 1);
  P.ctx.save(); P.ctx.translate(x, y - 50); P.ctx.rotate(tilt + s * 0.12);
  P.disc(0, 0, 9, '#d9c49a', 1);
  P.line(-5 * s, -1, -2 * s, -1, OUT, 1.6); P.line(2 * s, -1, 5 * s, -1, OUT, 1.6);
  P.line(-4, 4, 4, 4, OUT, 1); for (let i = -3; i <= 3; i += 2) P.line(i, 3, i, 5, OUT, 0.8);
  P.poly([[-11, -4], [-7, -12], [7, -12], [11, -4]], '#6a4a3a', 1);
  P.ctx.restore();
}

// ---------- Герой с клинками ----------
// atk: { step 0..2, k 0..1 (прогресс), air } — анимация удара: замах, рывок дуги, след, возврат.
const ease = (k) => 1 - Math.pow(1 - k, 3);
export function swingAngle(atk, faceA) {
  const k = atk.k;
  if (atk.air || atk.step === 2) {
    const a0 = faceA - 0.6, turn = Math.PI * 2.2;
    return k < 0.15 ? a0 + 0.3 * (k / 0.15) : a0 + 0.3 - turn * ease(Math.min(1, (k - 0.15) / 0.6));
  }
  const dir = atk.step === 0 ? 1 : -1, half = 1.35;
  if (k < 0.22) return faceA + dir * (half + 0.35 * (k / 0.22));                    // замах
  if (k < 0.62) return faceA + dir * (half + 0.35) - dir * (half * 2 + 0.35) * ease((k - 0.22) / 0.4); // удар
  return faceA - dir * half + dir * 0.15 * ((k - 0.62) / 0.38);                       // возврат
}
export function drawHero(P, p, look, t) {
  const atk = p.atkAnim, z = p.z, faceA = Math.atan2(p.face.y, p.face.x);
  const cx = p.x, cy = p.y - z - 15; // уровень рук
  const sq = 0.55; // сплющиваем круг удара — плоскость удара горизонтальная
  const blade = (a, r0, r1, w) => {
    const x0 = cx + Math.cos(a) * r0, y0 = cy + Math.sin(a) * r0 * sq, x1 = cx + Math.cos(a) * r1, y1 = cy + Math.sin(a) * r1 * sq;
    P.line(x0, y0, x1, y1, OUT, w + 2.4); P.line(x0, y0, x1, y1, C.steel, w);
    P.disc(x0, y0, 2.2, '#3a2a24', 1);
  };
  if (atk) {
    const a = swingAngle(atk, faceA), spin = atk.air || atk.step === 2;
    const front = Math.sin(a) > 0;
    // след: несколько дуг позади клинка
    const ctx = P.ctx, tail = spin ? 2.2 : 1.6, sweep = atk.k > 0.2 && atk.k < 0.8;
    if (sweep) {
      const prev = swingAngle({ ...atk, k: Math.max(0, atk.k - 0.16) }, faceA);
      const from = Math.min(a, prev), to = Math.max(a, prev), span = Math.min(tail, to - from);
      const steps = 10;
      ctx.beginPath();
      for (let i = 0; i <= steps; i++) { const aa = (a < prev ? from : to - span) + (span * i) / steps; ctx.lineTo(cx + Math.cos(aa) * 40, cy + Math.sin(aa) * 40 * sq); }
      for (let i = steps; i >= 0; i--) { const aa = (a < prev ? from : to - span) + (span * i) / steps; ctx.lineTo(cx + Math.cos(aa) * 14, cy + Math.sin(aa) * 14 * sq); }
      ctx.closePath();
      ctx.fillStyle = 'rgba(244,241,250,0.75)'; ctx.fill();
      ctx.strokeStyle = 'rgba(42,34,54,0.5)'; ctx.lineWidth = 1.2; ctx.stroke();
      if (spin) { ctx.globalAlpha = 0.5; ctx.beginPath(); ctx.ellipse(cx, cy, 44, 44 * sq, 0, 0, 7); ctx.strokeStyle = '#f4f1fa'; ctx.lineWidth = 2; ctx.stroke(); ctx.globalAlpha = 1; }
    }
    const lean = Math.cos(faceA) * (atk.k > 0.2 && atk.k < 0.6 ? 3 : 1);
    if (!front) { blade(a, 9, 36, 2.4); if (spin) blade(a + Math.PI, 9, 34, 2.2); }
    person(P, p.x, p.y, p.dir, 0, p.flip, { ...look, lean, flutter: 1 }, z);
    if (front) { blade(a, 9, 36, 2.4); if (spin) blade(a + Math.PI, 9, 34, 2.2); }
    return;
  }
  const f = p.mode === 'climb' ? Math.floor(t * 10) % 4 : p.mode === 'ground' && p.walkT > 0 ? Math.floor(p.walkT) % 4 : 0;
  // клинки в руках: опущены назад
  const side = p.dir === 'side', s = p.flip ? -1 : 1;
  const idle = () => {
    if (side) { P.line(cx - s * 2, cy + 2, cx - s * 14, cy + 9, OUT, 4.4); P.line(cx - s * 2, cy + 2, cx - s * 14, cy + 9, C.steel, 2); }
    else { for (const k of [-1, 1]) { P.line(cx + k * 7, cy + 1, cx + k * 12, cy + 12, OUT, 4.4); P.line(cx + k * 7, cy + 1, cx + k * 12, cy + 12, C.steel, 2); } }
  };
  if (p.dir === 'up') idle();
  person(P, p.x, p.y, p.mode === 'climb' ? 'up' : p.dir, f, p.flip, look, z);
  if (p.dir !== 'up' && p.mode !== 'climb') idle();
}

// ---------- Колосс ----------
// Каменный великан. В покое ~H пикселей ростом. Ядро — бирюзовый камень на загривке.
export function drawColossus(P, c, t, q, night) {
  const k = c.H / 100, ctx = P.ctx, lw = P.lw, A0 = ctx.globalAlpha;
  const dirA = c.a, fx = Math.cos(dirA), fy = Math.sin(dirA);
  const view = Math.abs(fx) > Math.abs(fy) * 0.9 ? 'side' : fy < 0 ? 'up' : 'down';
  const flip = view === 'side' && fx < 0;
  const ph = Math.sin(c.walk), bob = Math.abs(Math.cos(c.walk)) * 1.5;
  const st = c.state, kneel = st === 'stagger' ? Math.min(1, c.st / 0.4) : 0;
  const lift = st === 'windup' ? Math.min(1, c.st / 0.7) : 0;
  const swipe = st === 'swipe' ? Math.min(1, c.st / 0.35) : 0;
  const dying = st === 'dying' ? Math.min(1, c.st / 2) : 0;
  // тень и круг удара
  P.ellipse(c.x, c.y, 34 * k, 9 * k, C.shadow);
  if (st === 'windup') {
    const tr = c.stompR * (0.4 + 0.6 * lift);
    ctx.globalAlpha = A0 * (0.35 + 0.3 * Math.sin(t * 20));
    P.ellipse(c.tx, c.ty, tr, tr * 0.55, 'rgba(200,50,43,0.35)'); ctx.strokeStyle = C.banner; ctx.lineWidth = 2; ctx.beginPath(); ctx.ellipse(c.tx, c.ty, c.stompR, c.stompR * 0.55, 0, 0, 7); ctx.stroke();
    ctx.globalAlpha = A0;
  }
  ctx.save();
  ctx.translate(c.x, c.y + dying * 10);
  if (dying) { ctx.globalAlpha = A0 * (1 - dying * 0.85); ctx.rotate(dying * 0.25 * (flip ? -1 : 1)); }
  ctx.scale(flip ? -k : k, k);
  P.lw = lw / k;
  const body = c.hitT > 0 ? C.colossusLight : C.colossus, dark = C.colossusDark;
  const dy = kneel * 50, by = -bob + dy, lh = Math.max(10, 42 - dy);
  const legs = () => {
    if (view === 'side') {
      P.rrect(-9 + ph * 8 * (1 - kneel), -lh, 14, lh - Math.max(0, ph) * 4 * (1 - kneel), 5, dark, 1);
      P.rrect(-5 - ph * 8 * (1 - kneel), -lh, 14, Math.max(6, lh - Math.max(0, -ph) * 4 - lift * 14), 5, body, 1);
    } else {
      P.rrect(-18, -lh, 14, lh - Math.max(0, ph) * 5 * (1 - kneel), 5, body, 1);
      P.rrect(4, -lh, 14, Math.max(6, lh - Math.max(0, -ph) * 5 * (1 - kneel) - lift * 16), 5, body, 1);
      P.line(-14, -lh * 0.5, -8, -lh * 0.45, dark, 1.5);
    }
  };
  const torso = () => {
    P.poly([[-26, -84 + by], [26, -84 + by], [21, -40 + by], [-21, -40 + by]], body, 1);
    P.poly([[6, -84 + by], [26, -84 + by], [21, -40 + by], [8, -40 + by]], dark);
    P.line(-12, -76 + by, -4, -60 + by, C.core, 1.4); P.line(-4, -60 + by, -10, -48 + by, C.core, 1.4);
    P.ellipse(-18, -82 + by, 9, 4, C.moss);
  };
  const arm = (side, back) => {
    const sx = side * 26, swing = view === 'side' ? -ph * 10 * side : ph * 4;
    const sw = side === 1 ? swipe : 0;
    const ex = sx + side * (4 + sw * 30), ey = -40 + by + swing - sw * 26;
    P.poly([[sx - 6, -82 + by], [sx + 6, -82 + by], [ex + 7, ey], [ex - 7, ey]], back ? dark : body, 1);
    P.disc(ex, ey + 4, 8, back ? dark : body, 1);
  };
  const head = () => {
    const hy = -100 + by;
    P.rrect(-12, hy, 24, 20, 6, body, 1);
    if (view === 'up') return;
    const blink = (t + c.seed) % 5 < 0.15;
    if (!blink) {
      const ex = view === 'side' ? [4] : [-6, 6];
      for (const e of ex) { P.rect(e - 3, hy + 8, 6, 3, C.core); if (q.light) P.glow(e, hy + 9, 10, C.core, night ? 0.7 : 0.4); }
    }
    P.line(-7, hy + 15, 7, hy + 15, dark, 1.6);
  };
  const core = () => {
    const pulse = 0.6 + 0.4 * Math.sin(t * 4);
    const x = view === 'side' ? -10 : 0, y = -84 + by;
    P.disc(x, y, 5.5, C.core, 1); P.disc(x - 1.5, y - 1.5, 1.8, '#e6fffb');
    if (q.light) P.glow(x, y, 18, C.core, 0.45 * pulse);
    for (let i = 0; i < c.maxHp - c.hp; i++) P.line(x - 4 + i * 3, y - 5, x - 2 + i * 3, y + 4, OUT, 1.2);
  };
  if (view === 'up') { legs(); arm(-1); arm(1); torso(); head(); core(); }
  else if (view === 'side') { arm(-1, true); legs(); torso(); core(); head(); arm(1); }
  else { core(); legs(); arm(-1); arm(1); torso(); head(); }
  P.lw = lw;
  ctx.restore();
  // полоска ядра над головой
  if (c.hp < c.maxHp && !dying) {
    const w = 46, x0 = c.x - w / 2, y0 = c.y - c.H * 1.08 - 6;
    P.rrect(x0 - 1, y0 - 1, w + 2, 6, 3, OUT); P.rrect(x0, y0, (w * c.hp) / c.maxHp, 4, 2, C.core);
  }
  if (c.stagger > 0 && !dying) {
    const w = 46, x0 = c.x - w / 2, y0 = c.y - c.H * 1.08 + 2;
    P.rrect(x0, y0, w * Math.min(1, c.stagger / c.staggerMax), 3, 1.5, '#ffe08a');
  }
}

// ---------- Пузырь с репликой ----------
export function bubble(P, x, y, text, a, name) {
  const ctx = P.ctx;
  ctx.font = '600 11px Inter, system-ui, sans-serif';
  const words = text.split(' '), lines = [];
  let cur = '';
  for (const w of words) { const tst = cur ? cur + ' ' + w : w; if (ctx.measureText(tst).width > 170 && cur) { lines.push(cur); cur = w; } else cur = tst; }
  if (cur) lines.push(cur);
  const head = name ? 13 : 0;
  ctx.font = '600 11px Inter, system-ui, sans-serif';
  const bw = Math.max(name ? ctx.measureText(name).width + 4 : 0, ...lines.map((l) => ctx.measureText(l).width)) + 16, bh = lines.length * 14 + 10 + head;
  const bx = x - bw / 2, by = y - bh - 10;
  ctx.globalAlpha = a;
  P.rrect(bx, by, bw, bh, 6, '#fffaf0', 1);
  P.poly([[x - 5, by + bh - 0.5], [x + 5, by + bh - 0.5], [x, by + bh + 7]], '#fffaf0');
  ctx.textBaseline = 'top';
  if (name) { ctx.fillStyle = '#8a5a3a'; ctx.font = '800 10px Inter, system-ui, sans-serif'; ctx.fillText(name, bx + 8, by + 5); ctx.font = '600 11px Inter, system-ui, sans-serif'; }
  ctx.fillStyle = C.outline;
  lines.forEach((l, i) => ctx.fillText(l, bx + 8, by + 6 + head + i * 14));
  ctx.globalAlpha = 1;
}

// Подпись над игроком-другом
export function nameTag(P, x, y, text) {
  const ctx = P.ctx;
  ctx.font = '800 10px Inter, system-ui, sans-serif';
  const w = ctx.measureText(text).width + 10;
  P.rrect(x - w / 2, y - 14, w, 13, 6, 'rgba(42,34,54,0.75)');
  ctx.fillStyle = '#fffaf0'; ctx.textBaseline = 'top'; ctx.fillText(text, x - w / 2 + 5, y - 12);
}
