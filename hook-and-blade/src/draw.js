// Земля, тени и всё мелкое: камни, кусты, реквизит, люди, герой, клинки, реплики.
// Дома, стены, башни, деревья и Колоссы в объёме рисует r25.js.
import { C } from './config.js';
import { createPainter } from './painter.js';
import { rng, fbm, W, H, RING, RIVER, SQUARE } from './world.js';

const OUT = C.outline;
const WT = RING.t, WH = RING.h;

// ---------- Кэш спрайтов: деревья и камни рисуются один раз в картинку ----------
const cache = new Map();
let cacheScale = 1, cacheLw = 1.5;
export function dropCache() { cache.clear(); }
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
    const fa = world.forestAt(x, y), d = fbm(x / 1100, y / 1100, 1);
    if (fa > 0) {
      // лесная подстилка: тёмный мох и солнечные пятна на полянах
      const sun = fbm(x / 240, y / 240, 23);
      if (sun > 0.64 && fa > 0.3) { img.data[o] = 196; img.data[o + 1] = 204; img.data[o + 2] = 120; img.data[o + 3] = 60 + (sun - 0.64) * 300; }
      else { img.data[o] = 40 + sun * 20; img.data[o + 1] = 66 + sun * 16; img.data[o + 2] = 50; img.data[o + 3] = 70 + fa * 120; }
    } else if (d > 0.58) { img.data[o] = 52; img.data[o + 1] = 84; img.data[o + 2] = 56; img.data[o + 3] = Math.min(70, (d - 0.58) * 300); }
    else { img.data[o] = 214; img.data[o + 1] = 224; img.data[o + 2] = 150; img.data[o + 3] = Math.min(90, (0.58 - d) * 220); }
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
    else if (k === 'giant') { P.ellipse(o.x + o.h * 0.28, o.y + o.h * 0.12, o.cr * 1.25, o.cr * 0.7, 'rgba(42,34,54,0.13)'); P.ellipse(o.x + 14, o.y + 6, o.r * 2.4, o.r * 0.8, C.shadow); }
  }
}

// ---------- Дома ----------
// Деревенский домик под соломой
// Обгоревшие стены (пепелище) или старые камни (остров)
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
export function drawCannon(P, x, y) {
  P.ellipse(x, y - 6, 16, 6, C.woodDark, 1);
  P.rrect(x - 5, y - 40, 10, 32, 4, C.metalDark, 1);
  P.disc(x - 12, y - 4, 6, C.wood, 1); P.disc(x + 12, y - 4, 6, C.wood, 1);
}

// ---------- Деревья ----------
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
    case 'pump': { // паровой насос базы: котёл, манометр, рычаг и стойка с баллонами
      const lev = p.active ? Math.sin(t * 9) * 0.5 : 0.25;
      P.rect(x - 18, y - 10, 36, 10, C.woodDark, 1);
      P.rrect(x - 14, y - 36, 14, 28, 6, '#c9a24a', 1); P.line(x - 14, y - 26, x, y - 26, '#8a6a2f', 1.5); P.line(x - 14, y - 18, x, y - 18, '#8a6a2f', 1.5);
      P.disc(x - 7, y - 40, 5, '#f4efe6', 1); P.line(x - 7, y - 40, x - 7 + Math.cos(-1 + lev) * 3.5, y - 40 + Math.sin(-1 + lev) * 3.5, C.banner, 1.2);
      P.line(x + 2, y - 30, x + 2 + Math.cos(-0.6 - lev) * 18, y - 30 + Math.sin(-0.6 - lev) * 18, C.metalDark, 2.6);
      P.disc(x + 2, y - 30, 2.2, C.metal, 1);
      for (let i = 0; i < 3; i++) { P.rrect(x + 4 + i * 5, y - 22, 4.5, 13, 2, i < 2 ? '#9fd0e6' : '#c9c7d6', 1); }
      if (p.active) for (let i = 0; i < 2; i++) { const k = (t * 1.7 + i * 0.5) % 1; P.disc(x - 7 + k * 6, y - 46 - k * 20, 3 + k * 5, `rgba(244,241,250,${0.6 - k * 0.6})`); }
      break;
    }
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
// Как выглядит оружие: длина, толщина, навершие
const WLOOK = {
  blades: { r1: 36, w: 2.4 }, great: { r1: 50, w: 4.4 }, scythe: { r1: 48, w: 1.8, head: 'scythe', pole: true },
  spear: { r1: 58, w: 1.7, head: 'spear', pole: true }, hammer: { r1: 40, w: 2, head: 'hammer', pole: true },
};
const GUNS = { crossbow: 1, knives: 1, shotgun: 1, musket: 1, bombs: 1 };
export function drawHero(P, p, look, t) {
  const atk = p.atkAnim, z = p.z, faceA = Math.atan2(p.face.y, p.face.x);
  const cx = p.x, cy = p.y - z - 15; // уровень рук
  const sq = 0.55; // сплющиваем круг удара — плоскость удара горизонтальная
  const wid = look.weapon || 'blades', WL = WLOOK[wid];
  const pt = (a, r) => [cx + Math.cos(a) * r, cy + Math.sin(a) * r * sq];
  const blade = (a, r0, r1, w) => {
    const [x0, y0] = pt(a, r0), [x1, y1] = pt(a, r1);
    const col = WL && WL.pole ? '#7d5636' : C.steel;
    P.line(x0, y0, x1, y1, OUT, w + 2.4); P.line(x0, y0, x1, y1, col, w);
    if (WL && WL.head === 'scythe') { const [hx, hy] = pt(a, r1), b = a + 1.57, [ex, ey] = [hx + Math.cos(b) * 16, hy + Math.sin(b) * 16 * sq], [mx, my] = pt(a, r1 - 7); P.poly([[hx, hy], [mx + Math.cos(b) * 10, my + Math.sin(b) * 10 * sq], [ex, ey], [hx + Math.cos(b) * 4, hy + Math.sin(b) * 4 * sq]], C.steel, 1); }
    if (WL && WL.head === 'spear') { const [hx, hy] = pt(a, r1 + 9), [l, lb] = pt(a + 0.12, r1 - 1), [r, rb] = pt(a - 0.12, r1 - 1); P.poly([[hx, hy], [l, lb], [r, rb]], C.steel, 1); }
    if (WL && WL.head === 'hammer') { const [hx, hy] = pt(a, r1), b = a + 1.57; P.poly([[hx + Math.cos(b) * 9 - Math.cos(a) * 5, hy + (Math.sin(b) * 9 - Math.sin(a) * 5) * sq], [hx + Math.cos(b) * 9 + Math.cos(a) * 5, hy + (Math.sin(b) * 9 + Math.sin(a) * 5) * sq], [hx - Math.cos(b) * 9 + Math.cos(a) * 5, hy + (-Math.sin(b) * 9 + Math.sin(a) * 5) * sq], [hx - Math.cos(b) * 9 - Math.cos(a) * 5, hy + (-Math.sin(b) * 9 - Math.sin(a) * 5) * sq]], C.metalDark, 1); }
    if (!WL || !WL.pole) P.disc(x0, y0, wid === 'great' ? 3 : 2.2, '#3a2a24', 1);
  };
  // огнестрел, арбалет, ножи, склянки — в руках, смотрят вперёд, отдача при выстреле
  const gun = (a) => {
    const back = -(look.shot || 0) * 5, [x0, y0] = pt(a, 4 + back);
    const seg = (r0, r1, c, w) => { const [a0, b0] = pt(a, r0 + back), [a1, b1] = pt(a, r1 + back); P.line(a0, b0, a1, b1, OUT, w + 2.2); P.line(a0, b0, a1, b1, c, w); };
    if (wid === 'shotgun') { seg(0, 9, '#8a5a3a', 4.2); seg(8, 26, '#3c3f48', 3.2); }
    else if (wid === 'musket') { seg(-2, 10, '#8a5a3a', 3.6); seg(9, 36, '#5b5f6b', 2); }
    else if (wid === 'crossbow') { seg(0, 20, '#7d5636', 2.6); const [bx, by] = pt(a, 16 + back), b = a + 1.57; P.line(bx - Math.cos(b) * 10, by - Math.sin(b) * 10 * sq, bx + Math.cos(b) * 10, by + Math.sin(b) * 10 * sq, OUT, 3.4); P.line(bx - Math.cos(b) * 10, by - Math.sin(b) * 10 * sq, bx + Math.cos(b) * 10, by + Math.sin(b) * 10 * sq, '#a8784e', 1.8); }
    else if (wid === 'knives') { for (const k of [-0.35, 0.35]) { const [a0, b0] = pt(a + k, 6), [a1, b1] = pt(a + k, 15); P.line(a0, b0, a1, b1, OUT, 3.6); P.line(a0, b0, a1, b1, C.steel, 1.6); } }
    else if (wid === 'bombs') { const [bx, by] = pt(a, 10); P.disc(bx, by, 4.5, '#5a7a8a', 1); P.disc(bx - 1.4, by - 1.4, 1.3, '#cfe3f0'); }
    void x0; void y0;
  };
  const front = (a) => Math.sin(a) > -0.2;
  if (GUNS[wid]) {
    const a = faceA, f = p.mode === 'climb' ? Math.floor(t * 10) % 4 : p.mode === 'ground' && p.walkT > 0 ? Math.floor(p.walkT) % 4 : 0;
    if (!front(a) && p.mode !== 'climb') gun(a);
    person(P, p.x, p.y, p.mode === 'climb' ? 'up' : p.dir, f, p.flip, { ...look, lean: -(look.shot || 0) * Math.cos(a) * 2 }, z);
    if (front(a) && p.mode !== 'climb') gun(a);
    return;
  }
  if (atk) {
    const thrust = wid === 'spear' && !atk.air && atk.step < 2;
    const a = thrust ? faceA + (atk.step === 0 ? 0.08 : -0.08) : swingAngle(atk, faceA), spin = atk.air || atk.step === 2;
    const ext = thrust ? Math.sin(Math.min(1, atk.k / 0.7) * Math.PI) * 22 : 0;
    const r1 = (WL ? WL.r1 : 36) + ext, w = WL ? WL.w : 2.4;
    const isFront = Math.sin(a) > 0;
    // след: несколько дуг позади клинка
    const ctx = P.ctx, tail = spin ? 2.2 : 1.6, sweep = !thrust && atk.k > 0.2 && atk.k < 0.8;
    if (sweep) {
      const prev = swingAngle({ ...atk, k: Math.max(0, atk.k - 0.16) }, faceA);
      const from = Math.min(a, prev), to = Math.max(a, prev), span = Math.min(tail, to - from);
      const steps = 10, ro = r1 + 4;
      ctx.beginPath();
      for (let i = 0; i <= steps; i++) { const aa = (a < prev ? from : to - span) + (span * i) / steps; ctx.lineTo(cx + Math.cos(aa) * ro, cy + Math.sin(aa) * ro * sq); }
      for (let i = steps; i >= 0; i--) { const aa = (a < prev ? from : to - span) + (span * i) / steps; ctx.lineTo(cx + Math.cos(aa) * 14, cy + Math.sin(aa) * 14 * sq); }
      ctx.closePath();
      ctx.fillStyle = 'rgba(244,241,250,0.75)'; ctx.fill();
      ctx.strokeStyle = 'rgba(42,34,54,0.5)'; ctx.lineWidth = 1.2; ctx.stroke();
      if (spin) { ctx.globalAlpha = 0.5; ctx.beginPath(); ctx.ellipse(cx, cy, ro + 8, (ro + 8) * sq, 0, 0, 7); ctx.strokeStyle = '#f4f1fa'; ctx.lineWidth = 2; ctx.stroke(); ctx.globalAlpha = 1; }
    }
    if (thrust && atk.k > 0.15 && atk.k < 0.7) { const [x1, y1] = pt(a, r1 + 12), [x0, y0] = pt(a, r1 - 18); P.line(x0, y0, x1, y1, 'rgba(244,241,250,0.7)', 5); }
    const dual = wid === 'blades';
    const lean = Math.cos(faceA) * (atk.k > 0.2 && atk.k < 0.6 ? 3 : 1);
    if (!isFront) { blade(a, WL && WL.pole ? -6 + ext * 0.6 : 9, r1, w); if (spin && dual) blade(a + Math.PI, 9, 34, 2.2); }
    person(P, p.x, p.y, p.dir, 0, p.flip, { ...look, lean, flutter: 1 }, z);
    if (isFront) { blade(a, WL && WL.pole ? -6 + ext * 0.6 : 9, r1, w); if (spin && dual) blade(a + Math.PI, 9, 34, 2.2); }
    return;
  }
  const f = p.mode === 'climb' ? Math.floor(t * 10) % 4 : p.mode === 'ground' && p.walkT > 0 ? Math.floor(p.walkT) % 4 : 0;
  // оружие в руках: опущено назад
  const side = p.dir === 'side', s = p.flip ? -1 : 1;
  const idle = () => {
    if (wid !== 'blades') {
      // тяжёлое и древковое — за спиной наискосок
      const L = WL.r1 * 0.85, x0 = cx - s * (side ? 6 : 8), y0 = cy - 12, x1 = x0 + s * (side ? -1 : 1) * L * 0.45, y1 = y0 + L * 0.8;
      P.line(x0, y0, x1, y1, OUT, WL.w + 2.4); P.line(x0, y0, x1, y1, WL.pole ? '#7d5636' : C.steel, WL.w);
      if (WL.head === 'scythe') P.poly([[x0, y0], [x0 + 14, y0 - 4], [x0 + 4, y0 + 3]], C.steel, 1);
      if (WL.head === 'spear') P.poly([[x0 - (x1 - x0) * 0.12, y0 - (y1 - y0) * 0.12], [x0 - 2.5, y0 + 1], [x0 + 2.5, y0 + 1]], C.steel, 1);
      if (WL.head === 'hammer') P.rect(x0 - 7, y0 - 4, 14, 8, C.metalDark, 1);
      return;
    }
    if (side) { P.line(cx - s * 2, cy + 2, cx - s * 14, cy + 9, OUT, 4.4); P.line(cx - s * 2, cy + 2, cx - s * 14, cy + 9, C.steel, 2); }
    else { for (const k of [-1, 1]) { P.line(cx + k * 7, cy + 1, cx + k * 12, cy + 12, OUT, 4.4); P.line(cx + k * 7, cy + 1, cx + k * 12, cy + 12, C.steel, 2); } }
  };
  const behind = wid !== 'blades' ? p.dir !== 'up' : p.dir === 'up';
  if (behind && p.mode !== 'climb') idle();
  person(P, p.x, p.y, p.mode === 'climb' ? 'up' : p.dir, f, p.flip, look, z);
  if (!behind && p.mode !== 'climb') idle();
}

// ---------- Колосс ----------
// Каменный великан. В покое ~H пикселей ростом. Ядро — бирюзовый камень на загривке.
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
