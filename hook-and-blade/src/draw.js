// Рисование всего, что есть в мире. Вид сверху в перспективе 3/4:
// у предмета на земле точка (x, y), а всё, что выше земли, рисуется со сдвигом вверх.
import { C } from './config.js';
import { rng, W, WALL, RIVER, SQUARE } from './world.js';

const OUT = C.outline;

// ---------- Узоры земли ----------
let patterns = null;
function tile(size, draw) {
  const c = document.createElement('canvas');
  c.width = c.height = size;
  draw(c.getContext('2d'), size);
  return c;
}
export function makePatterns(ctx) {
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
    const R = rng(4);
    g.strokeStyle = C.grassDark; g.lineWidth = 1.2;
    for (let i = 0; i < 18; i++) { const x = R() * s, y = R() * s; g.beginPath(); g.moveTo(x, y); g.lineTo(x - 1.5, y - 4); g.moveTo(x, y); g.lineTo(x + 1.5, y - 4); g.stroke(); }
  });
  const dirt = tile(64, (g, s) => {
    g.fillStyle = C.dirt; g.fillRect(0, 0, s, s);
    const R = rng(6);
    g.fillStyle = C.dirtDark;
    for (let i = 0; i < 14; i++) { g.beginPath(); g.ellipse(R() * s, R() * s, 2 + R() * 2, 1.2, 0, 0, 7); g.fill(); }
    g.fillStyle = C.grass;
    for (let i = 0; i < 5; i++) { g.beginPath(); g.ellipse(R() * s, R() * s, 5, 3, 0, 0, 7); g.fill(); }
  });
  const field = tile(40, (g, s) => {
    g.fillStyle = C.field; g.fillRect(0, 0, s, s);
    g.fillStyle = C.fieldDark;
    for (let y = 0; y < s; y += 10) g.fillRect(0, y, s, 3);
  });
  const water = tile(96, (g, s) => {
    g.fillStyle = C.water; g.fillRect(0, 0, s, s);
    g.strokeStyle = C.waterDark; g.lineWidth = 2;
    const R = rng(12);
    for (let i = 0; i < 6; i++) { const x = R() * s, y = R() * s; g.beginPath(); g.moveTo(x, y); g.quadraticCurveTo(x + 6, y - 3, x + 12, y); g.stroke(); }
  });
  patterns = Object.fromEntries(Object.entries({ cob, grass, dirt, field, water }).map(([k, c]) => [k, ctx.createPattern(c, 'repeat')]));
}

// ---------- Земля, река, мосты ----------
export function drawGround(P, world, t, q) {
  const ctx = P.ctx;
  // за стеной: туман
  const g = ctx.createLinearGradient(0, -420, 0, WALL.y);
  g.addColorStop(0, C.fogDark); g.addColorStop(1, C.fog);
  ctx.fillStyle = g; ctx.fillRect(-400, -420, W + 800, WALL.y + 420);
  // город
  ctx.fillStyle = patterns.dirt; ctx.fillRect(-400, WALL.y, W + 800, RIVER.y - WALL.y);
  ctx.fillStyle = patterns.cob;
  for (const s of world.streets) ctx.fillRect(s.x, s.y, s.w, s.h);
  ctx.fillRect(SQUARE.x, SQUARE.y, SQUARE.w, SQUARE.h);
  // двор ордена
  ctx.fillStyle = patterns.grass; ctx.fillRect(40, 336, 460, 264);
  P.rect(40, 336, 460, 264, null, 1);
  // река
  ctx.fillStyle = patterns.water; ctx.fillRect(-400, RIVER.y, W + 800, RIVER.h);
  if (q.fx) {
    for (let i = 0; i < 40; i++) {
      const x = ((i * 157 + t * (i % 2 ? 14 : -10)) % (W + 200) + W + 200) % (W + 200) - 100;
      const y = RIVER.y + 10 + ((i * 37) % (RIVER.h - 20));
      ctx.globalAlpha = 0.45 + 0.35 * Math.sin(t * 1.7 + i);
      P.line(x, y, x + 10 + (i % 3) * 4, y, C.waterLight, 1.6);
    }
    ctx.globalAlpha = 1;
  }
  // набережные
  P.rect(-400, RIVER.y - 14, W + 800, 14, C.stone, 1);
  P.rect(-400, RIVER.y + RIVER.h, W + 800, 12, C.stoneDark, 1);
  // южный берег
  ctx.fillStyle = patterns.grass; ctx.fillRect(-400, RIVER.y + RIVER.h + 12, W + 800, 600);
  ctx.fillStyle = patterns.field;
  for (const [x, w] of [[120, 260], [880, 300], [2000, 330]]) { ctx.fillRect(x, 1410, w, 80); P.rect(x, 1410, w, 80, null, 1); }
  for (let x = 40; x < W; x += 36) { P.rect(x, 1346, 4, 12, C.wood, 1); }
  P.line(30, 1350, W, 1350, C.woodDark, 2);
  // мосты и причал
  for (const b of world.bridges) {
    P.rect(b.x, b.y, b.w, b.h, C.wood, 1);
    for (let y = b.y + 6; y < b.y + b.h; y += 9) P.line(b.x + 2, y, b.x + b.w - 2, y, C.woodDark, 1.2);
    P.rect(b.x - 4, b.y, 6, b.h, C.woodDark, 1); P.rect(b.x + b.w - 2, b.y, 6, b.h, C.woodDark, 1);
  }
  const pr = world.pier;
  P.rect(pr.x, pr.y, pr.w, pr.h, C.wood, 1);
  for (let y = pr.y + 6; y < pr.y + pr.h; y += 8) P.line(pr.x + 2, y, pr.x + pr.w - 2, y, C.woodDark, 1.2);
}

// ---------- Тени зданий (под всем остальным) ----------
export function drawShadows(P, world, view) {
  for (const b of world.buildings) {
    if (b.x > view.x1 || b.x + b.w + 60 < view.x0 || b.y > view.y1 || b.y + b.d < view.y0) continue;
    const s = b.h * 0.35, yb = b.y + b.d;
    P.poly([[b.x + b.w, b.y], [b.x + b.w + s, b.y + s * 0.35], [b.x + b.w + s, yb + s * 0.35], [b.x + 10, yb + s * 0.35], [b.x + 10, yb]], C.shadow);
  }
  for (const t of world.trees) if (t.x > view.x0 - 60 && t.x < view.x1 + 60) P.ellipse(t.x + 10, t.y + 4, t.r + 6, 8, C.shadow);
}

// ---------- Дома ----------
export function drawHouse(P, b) {
  const R = rng(Math.floor(b.seed * 1e6) + 1);
  const pick = (a) => a[Math.floor(R() * a.length)];
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h;
  const plaster = pick(C.plaster), [roof, roofDark] = pick(C.roofs), shutter = pick(C.shutters);
  const stoneBase = R() < 0.5, fh = h * 0.42, jet = 3;

  // крыша (сначала задний скат, потом передний)
  const rh = b.d * 0.95, ridge = top - rh * 0.62;
  P.poly([[x - 5, ridge], [x + w + 5, ridge], [x + w + 2, top - rh], [x - 2, top - rh]], roofDark, 1);
  // труба
  const chx = x + w * (0.25 + R() * 0.5);
  P.rect(chx, ridge - 18, 10, 22, C.stoneDark, 1); P.rect(chx - 2, ridge - 21, 14, 4, C.metalDark, 1);
  b.chimney = { x: chx + 5, y: ridge - 22 };

  // нижний этаж
  P.rect(x, yb - fh, w, fh, stoneBase ? C.stone : plaster, 1);
  if (stoneBase) for (let yy = yb - fh + 8; yy < yb; yy += 8) P.line(x + 1, yy, x + w - 1, yy, C.stoneLine, 0.8);
  // верхние этажи с выносом
  P.rect(x - jet, top, w + jet * 2, h - fh, plaster, 1);
  P.rect(x - jet, yb - fh - 3, w + jet * 2, 4, C.timber, 1);
  // фахверк
  const posts = Math.max(2, Math.round(w / 26));
  for (let i = 0; i <= posts; i++) { const px = x - jet + 2 + i * ((w + jet * 2 - 4) / posts); P.line(px, top + 1, px, yb - fh - 2, C.timber, 2.6); }
  const floors = h > 95 ? 2 : 1, fhU = (h - fh) / floors;
  for (let f = 1; f < floors; f++) P.line(x - jet, top + fhU * f, x + w + jet, top + fhU * f, C.timber, 2.6);
  for (let i = 0; i < posts; i += 2) {
    const a = x - jet + 2 + i * ((w + jet * 2 - 4) / posts), c = a + (w + jet * 2 - 4) / posts;
    for (let f = 0; f < floors; f++) { const y0 = top + fhU * f + 2, y1 = top + fhU * (f + 1) - 2; P.line(a, y1, c, y0, C.timber, 2); }
  }
  // окна верхних этажей
  const nw = Math.max(1, Math.floor(w / 40));
  for (let f = 0; f < floors; f++) for (let i = 0; i < nw; i++) {
    const cx = x + (w / nw) * (i + 0.5), cy = top + fhU * f + fhU * 0.5;
    P.rect(cx - 9, cy - 8, 6, 16, shutter, 1); P.rect(cx + 3, cy - 8, 6, 16, shutter, 1);
    P.rect(cx - 5, cy - 8, 10, 16, C.glass, 1); P.line(cx - 3, cy - 5, cx + 1, cy - 5, C.glassLight, 1.5); P.line(cx, cy - 8, cx, cy + 8, C.timber, 1.2);
    if (R() < 0.4) { P.rect(cx - 8, cy + 8, 16, 4, C.wood, 1); for (let k = 0; k < 4; k++) P.disc(cx - 6 + k * 4, cy + 7, 1.8, pick(['#e2423b', '#f6c47c', '#e98bb0', '#f4efe6'])); }
  }
  // дверь и окно внизу
  const dx = x + w * (0.2 + R() * 0.55);
  P.poly([[dx - 9, yb], [dx - 9, yb - 24], [dx - 6, yb - 29], [dx, yb - 31], [dx + 6, yb - 29], [dx + 9, yb - 24], [dx + 9, yb]], C.door, 1);
  P.line(dx, yb - 30, dx, yb, C.doorDark, 1.2); P.disc(dx + 4, yb - 13, 1.2, C.metal);
  const lw = dx > x + w / 2 ? x + 18 : x + w - 18;
  if (Math.abs(lw - dx) > 28) { P.rect(lw - 8, yb - fh + 8, 16, 13, C.glass, 1); P.line(lw, yb - fh + 8, lw, yb - fh + 21, C.timber, 1.2); }
  // вывеска лавки
  if (R() < 0.3) {
    const sx = dx + (dx > x + w / 2 ? -22 : 22);
    P.line(sx - 8, yb - fh - 2, sx + 8, yb - fh - 2, C.metalDark, 1.6);
    P.rect(sx - 8, yb - fh + 1, 16, 11, C.woodLight, 1); P.disc(sx, yb - fh + 6.5, 3, pick(['#c43c3c', '#e8a33a', '#3d5878']));
  }
  // передний скат крыши
  P.poly([[x - 8, top + 2], [x + w + 8, top + 2], [x + w + 5, ridge], [x - 5, ridge]], roof, 1);
  for (let yy = ridge + 6; yy < top; yy += 6) P.line(x - 6, yy, x + w + 6, yy, roofDark, 1);
  P.line(x - 5, ridge, x + w + 5, ridge, roofDark, 2.5);
  // слуховое окно
  if (w > 120) {
    const mx = x + w / 2;
    P.poly([[mx - 12, top - 2], [mx - 12, ridge + 14], [mx, ridge + 4], [mx + 12, ridge + 14], [mx + 12, top - 2]], plaster, 1);
    P.rect(mx - 5, ridge + 14, 10, 10, C.glass, 1);
  }
}

// ---------- Собор ----------
export function drawChurch(P, b, t) {
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h, rh = b.d * 0.95;
  P.poly([[x - 6, top + 2], [x + w + 6, top + 2], [x + w + 2, top - rh], [x - 2, top - rh]], '#5d6579', 1);
  for (let yy = top - rh + 8; yy < top; yy += 8) P.line(x - 4, yy, x + w + 4, yy, '#474e60', 1);
  P.rect(x, top, w, h, C.stoneLight, 1);
  for (let yy = top + 10; yy < yb; yy += 10) P.line(x + 1, yy, x + w - 1, yy, C.stoneLine, 0.7);
  for (const wx of [x + 20, x + w - 34]) { P.poly([[wx, top + 70], [wx, top + 34], [wx + 7, top + 26], [wx + 14, top + 34], [wx + 14, top + 70]], C.glass, 1); P.line(wx + 7, top + 28, wx + 7, top + 70, C.stoneLine, 1); }
  // башня с часами и шпилем
  const cx = x + w / 2, tw = 54, th = 230;
  P.rect(cx - tw / 2, yb - th, tw, th, C.stone, 1);
  for (let yy = yb - th + 12; yy < yb; yy += 12) P.line(cx - tw / 2 + 1, yy, cx + tw / 2 - 1, yy, C.stoneLine, 0.7);
  P.disc(cx, yb - th + 34, 15, '#f4efe6', 1); P.disc(cx, yb - th + 34, 1.8, OUT);
  const a = t * 0.05;
  P.line(cx, yb - th + 34, cx + Math.cos(a) * 11, yb - th + 34 + Math.sin(a) * 11, OUT, 1.6);
  P.line(cx, yb - th + 34, cx + Math.cos(a * 12) * 7, yb - th + 34 + Math.sin(a * 12) * 7, OUT, 1.6);
  P.poly([[cx - 10, yb - th + 82], [cx - 10, yb - th + 62], [cx, yb - th + 54], [cx + 10, yb - th + 62], [cx + 10, yb - th + 82]], C.metalDark, 1);
  P.poly([[cx - tw / 2 - 6, yb - th + 2], [cx, yb - th - 78], [cx + tw / 2 + 6, yb - th + 2]], '#5d6579', 1);
  P.line(cx, yb - th - 78, cx, yb - th - 92, OUT, 2); P.line(cx - 5, yb - th - 87, cx + 5, yb - th - 87, OUT, 2);
  // портал
  P.poly([[cx - 16, yb], [cx - 16, yb - 34], [cx - 10, yb - 44], [cx, yb - 48], [cx + 10, yb - 44], [cx + 16, yb - 34], [cx + 16, yb]], C.door, 1);
  P.line(cx, yb - 47, cx, yb, C.doorDark, 1.4);
  P.rect(cx - 24, yb, 48, 8, C.stone, 1);
}

// ---------- Казарма ордена ----------
export function drawBarracks(P, b, t) {
  const { x, w, h } = b, yb = b.y + b.d, top = yb - h, rh = b.d * 0.9;
  P.poly([[x - 8, top + 2], [x + w + 8, top + 2], [x + w + 4, top - rh], [x - 4, top - rh]], '#5d6579', 1);
  for (let yy = top - rh + 7; yy < top; yy += 7) P.line(x - 6, yy, x + w + 6, yy, '#474e60', 1);
  P.rect(x, top, w, h, C.stone, 1);
  for (let yy = top + 10; yy < yb; yy += 10) P.line(x + 1, yy, x + w - 1, yy, C.stoneLine, 0.7);
  for (let i = 0; i < 6; i++) { const wx = x + 30 + i * 62; if (Math.abs(wx - (x + w / 2)) < 40) continue; P.rect(wx - 7, top + 22, 14, 22, C.glass, 1); P.rect(wx - 9, top + 20, 18, 4, C.stoneDark, 1); }
  // ворота и знамёна
  const cx = x + w / 2;
  P.poly([[cx - 20, yb], [cx - 20, yb - 40], [cx, yb - 54], [cx + 20, yb - 40], [cx + 20, yb]], C.doorDark, 1);
  for (const bx of [cx - 70, cx + 70]) banner(P, bx, top + 6, 26, 52, t);
}

export function banner(P, x, y, w, h, t) {
  const s = Math.sin(t * 2 + x) * 2;
  P.poly([[x - w / 2, y], [x + w / 2, y], [x + w / 2 + s, y + h], [x, y + h - 9], [x - w / 2 + s, y + h]], C.banner, 1);
  P.line(x - w / 2 - 3, y, x + w / 2 + 3, y, C.woodDark, 2.5);
  emblem(P, x + s * 0.5, y + h * 0.42, w * 0.32);
}
// Эмблема ордена: стриж с крюком
export function emblem(P, x, y, s) {
  P.poly([[x, y - s * 0.3], [x + s, y - s * 0.75], [x + s * 0.45, y + s * 0.05], [x + s * 0.25, y + s * 0.65], [x, y + s * 0.3], [x - s * 0.25, y + s * 0.65], [x - s * 0.45, y + s * 0.05], [x - s, y - s * 0.75]], C.emblem);
  P.line(x, y + s * 0.3, x, y + s, C.emblem, s * 0.18);
}

// ---------- Стена Подол, башни, ворота, стражи, Колосс ----------
export function drawColossusHead(P, x, rise, t, q) {
  if (rise <= 0) return;
  const by = -WALL.h + 30 - rise * 82 + Math.sin(t * 0.7) * 3;
  P.ellipse(x, by + 120, 150, 40, C.colossusDark, 1);
  P.poly([[x - 92, by + 104], [x - 100, by + 48], [x - 72, by + 12], [x, by], [x + 72, by + 12], [x + 100, by + 48], [x + 92, by + 104]], C.colossus, 1);
  P.poly([[x - 80, by + 40], [x + 80, by + 40], [x + 72, by + 54], [x - 72, by + 54]], C.colossusDark);
  P.rect(x - 52, by + 18, 26, 8, C.colossusLight); P.rect(x + 24, by + 14, 32, 8, C.colossusLight);
  const blink = (t % 6) < 0.2;
  if (!blink) { P.rect(x - 52, by + 56, 26, 9, C.core); P.rect(x + 26, by + 56, 26, 9, C.core); if (q.light) { P.glow(x - 39, by + 60, 46, C.core, 0.45 * rise); P.glow(x + 39, by + 60, 46, C.core, 0.45 * rise); } }
  P.line(x, by + 4, x - 8, by + 26, C.core, 2.5); P.line(x - 8, by + 26, x + 5, by + 38, C.core, 2.5);
}
export function drawColossusHands(P, x, rise) {
  if (rise < 0.4) return;
  const k = Math.min(1, (rise - 0.4) / 0.4), y = -WALL.h - 14;
  for (const hx of [x - 120, x + 70]) for (let i = 0; i < 4; i++) {
    const len = 16 + 16 * k + (i % 2) * 4;
    P.rrect(hx + i * 13, y, 11, len, 4, C.colossus, 1);
    P.line(hx + i * 13 + 2, y + len * 0.55, hx + i * 13 + 9, y + len * 0.55, C.colossusDark, 1.5);
  }
}

export function drawWall(P, world, t, col, q) {
  const top = WALL.y - WALL.h, face = WALL.front - WALL.h;
  // дорожка по стене
  P.rect(-400, top, W + 800, face - top, C.stoneLight, 1);
  for (let x = -400; x < W + 400; x += 30) P.rect(x, top - 12, 16, 12, C.stoneLight, 1);
  // пушки
  for (let x = 300; x < W; x += 400) {
    if (Math.abs(x - 1200) < 120) continue;
    P.ellipse(x, face - 18, 16, 6, C.woodDark, 1);
    P.rrect(x - 5, face - 46, 10, 34, 4, C.metalDark, 1);
    P.disc(x - 12, face - 14, 6, C.wood, 1); P.disc(x + 12, face - 14, 6, C.wood, 1);
  }
  // стражи на стене
  for (const g of world.guards) person(P, g.x, face - 30, g.dir > 0 ? 'side' : 'side', Math.floor(t * 6) % 4, g.dir < 0, { skin: C.skin[0], hair: C.hair[1], cloth: '#7a7f8a', pants: '#3d4a5a', hat: 'helmet', spear: true }, 0);
  if (col) drawColossusHands(P, col.x, col.rise);
  // передний парапет и лицевая сторона
  for (let x = -400; x < W + 400; x += 30) P.rect(x, face - 10, 16, 10, C.stone, 1);
  P.rect(-400, face, W + 800, WALL.front - face, C.stone, 1);
  for (let r = 0, y = face + 14; y < WALL.front - 4; r++, y += 14) {
    P.line(-400, y, W + 400, y, C.stoneLine, 1);
    for (let x = -400 + (r % 2) * 20; x < W + 400; x += 40) P.line(x, y, x, y + 14, C.stoneLine, 1);
  }
  P.rect(-400, WALL.front - 8, W + 800, 8, C.stoneDark, 1);
  // ворота
  const g = world.gate;
  P.poly([[g.x, WALL.front], [g.x, face + 50], [g.x + 14, face + 30], [g.x + g.w / 2, face + 24], [g.x + g.w - 14, face + 30], [g.x + g.w, face + 50], [g.x + g.w, WALL.front]], '#2e2a2b', 1);
  for (let x = g.x + 10; x < g.x + g.w; x += 12) P.line(x, face + 30, x, WALL.front, C.metal, 2.5);
  for (let y = face + 50; y < WALL.front; y += 16) P.line(g.x + 4, y, g.x + g.w - 4, y, C.metal, 2.5);
  // знамёна
  for (let x = 450; x < W; x += 500) banner(P, x, face + 6, 34, 70, t);
}

export function drawTower(P, x, t) {
  const r = 58, base = WALL.front + 40, hgt = 270, topY = base - hgt;
  P.ellipse(x, base, r, 18, C.stoneDark, 1);
  P.rect(x - r, topY, r * 2, hgt, C.stone, 1);
  P.ellipse(x, base, r, 18, C.stone);
  P.line(x - r, topY, x - r, base, OUT, P.lw); P.line(x + r, topY, x + r, base, OUT, P.lw);
  P.ctx.beginPath(); P.ctx.ellipse(x, base, r, 18, 0, 0, Math.PI); P.ctx.strokeStyle = OUT; P.ctx.lineWidth = P.lw; P.ctx.stroke();
  P.rect(x + r * 0.35, topY, r * 0.65, hgt, 'rgba(42,34,54,0.12)');
  for (let y = topY + 16; y < base; y += 16) { P.ctx.beginPath(); P.ctx.ellipse(x, y, r, 6, 0, 0, Math.PI); P.ctx.strokeStyle = C.stoneLine; P.ctx.lineWidth = 0.8; P.ctx.stroke(); }
  for (const dy of [60, 130]) P.rect(x - 3, topY + dy, 6, 18, '#2e2a2b', 1);
  P.ellipse(x, topY, r + 6, 18, C.stoneLight, 1);
  P.poly([[x - r - 8, topY], [x, topY - 110], [x + r + 8, topY]], '#5d6579', 1);
  P.line(x, topY - 110, x, topY - 128, OUT, 2);
  P.poly([[x, topY - 128], [x + 18 + Math.sin(t * 3 + x) * 3, topY - 122], [x, topY - 116]], C.banner, 1);
}

// ---------- Деревья, фонари, предметы ----------
export function drawTree(P, tr) {
  const [c, cd, cl] = tr.autumn ? [C.leafAutumn, C.leafAutumnDark, C.leafAutumnLight] : [C.leaf, C.leafDark, C.leafLight];
  const { x, y, r } = tr;
  P.rect(x - 5, y - 34, 10, 34, C.trunk, 1);
  P.disc(x, y - 40 - r * 0.6, r, c, 1);
  P.disc(x + r * 0.4, y - 34 - r * 0.4, r * 0.62, cd, 1);
  P.disc(x - r * 0.45, y - 36 - r * 0.5, r * 0.6, c, 1);
  P.disc(x - r * 0.15, y - 46 - r * 0.9, r * 0.55, c, 1);
  P.disc(x - r * 0.3, y - 48 - r * 0.85, r * 0.28, cl);
}

export function drawLantern(P, l, q, t) {
  P.rect(l.x - 2, l.y - 46, 4, 46, C.woodDark, 1);
  P.line(l.x, l.y - 44, l.x + 10, l.y - 44, C.metalDark, 2);
  P.line(l.x + 9, l.y - 44, l.x + 9, l.y - 38, C.metalDark, 1.2);
  P.rect(l.x + 5, l.y - 38, 8, 11, C.lantern, 1);
  P.poly([[l.x + 4, l.y - 38], [l.x + 9, l.y - 42], [l.x + 14, l.y - 38]], C.metalDark, 1);
  if (q.light) P.glow(l.x + 9, l.y - 32, 26, C.lantern, 0.25 + 0.05 * Math.sin(t * 7 + l.x));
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
      for (let i = 0; i < 4; i++) P.line(x - 14 + i * 9, y - 32, x - 14 + i * 9, y - 2, C.metal, 2);
      break;
    case 'hay':
      P.ellipse(x, y - 12, 22, 16, C.hay, 1); P.ellipse(x - 6, y - 18, 10, 6, C.hayDark);
      break;
    case 'crane': {
      P.rect(x - 22, y - 12, 44, 12, C.woodDark, 1);
      P.disc(x - 6, y - 34, 24, null, 1); P.ctx.lineWidth = 3; P.ctx.strokeStyle = C.wood; P.ctx.beginPath(); P.ctx.arc(x - 6, y - 34, 22, 0, 7); P.ctx.stroke();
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
      P.poly([[x - 34, y], [x - 22, y - 100], [x + 22, y - 100], [x + 34, y]], C.stoneLight, 1);
      for (let yy = y - 90; yy < y; yy += 12) P.line(x - 30 + (y - yy) * 0.12, yy, x + 30 - (y - yy) * 0.12, yy, C.stoneLine, 0.8);
      P.poly([[x - 9, y], [x - 9, y - 22], [x, y - 28], [x + 9, y - 22], [x + 9, y]], C.door, 1);
      P.poly([[x - 28, y - 100], [x, y - 132], [x + 28, y - 100]], C.roofs[2][0], 1);
      const hx = x, hy = y - 112, a = t * 0.8;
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
// Фигура ~34 пикселя ростом. look: цвета и головной убор, cloak — плащ героя.
export function person(P, x, y, dir, f, flip, look, z = 0) {
  const ctx = P.ctx, lw = P.lw;
  if (look.shadow !== false) P.ellipse(x, y, 9, 3, C.shadow);
  ctx.save();
  ctx.translate(x, y - z);
  ctx.scale(flip ? -2 : 2, 2);
  P.lw = lw / 2;
  shapes(P, dir, f, look);
  P.lw = lw;
  ctx.restore();
}

function shapes(P, dir, f, L) {
  const ph = [0, 1, 0, -1][f], b = f % 2 ? 0.6 : 0, hy = -15.8 + b, kid = L.kid ? 0.82 : 1;
  if (kid !== 1) P.ctx.scale(kid, kid);
  const legs = () => {
    if (L.air) { P.rect(-2.8, -6, 2.3, 3.5, L.pants, 1); P.rect(0.5, -5, 2.3, 3.5, L.pants, 1); return; }
    if (dir === 'side') { P.rect(-1.6 - ph * 1.2, -5, 2.2, 5, shade(L.pants), 1); P.rect(-0.6 + ph * 1.2, -5, 2.2, 5, L.pants, 1); P.rect(-0.6 + ph * 1.2, -1.3, 2.6, 1.3, '#3a2a24'); }
    else { const l1 = ph === 1 ? 1 : 0, l2 = ph === -1 ? 1 : 0; P.rect(-2.8, -5, 2.3, 5 - l1, L.pants, 1); P.rect(0.5, -5, 2.3, 5 - l2, L.pants, 1); P.rect(-2.8, -1.4 - l1, 2.3, 1.4, '#3a2a24'); P.rect(0.5, -1.4 - l2, 2.3, 1.4, '#3a2a24'); }
  };
  const body = () => {
    P.rrect(-3.3, -12.6 + b, 6.6, 8, 1.2, L.cloth, 1);
    if (L.cloak) { P.rect(-3.3, -7.4 + b, 6.6, 1.2, '#7d7b91'); if (dir !== 'up') { P.rect(-0.8, -7.7 + b, 1.6, 1.6, '#c9c7d6'); P.line(-2.6, -12.4 + b, 1.8, -7.6 + b, '#7d5636', 0.6); } }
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
      P.rect(-1.7, hy - 0.3, 0.8, 1.3, '#2a1f2d'); P.rect(0.9, hy - 0.3, 0.8, 1.3, '#2a1f2d');
    } else {
      P.poly([[-3.7, hy + 1.2], [-3.6, hy - 2.3], [-1.5, hy - 3.9], [1.9, hy - 3.7], [2.8, hy - 2.2], [0.4, hy - 1.7], [-0.7, hy + 1]], L.hair);
      P.rect(1.6, hy - 0.3, 0.8, 1.3, '#2a1f2d');
    }
    hat();
  };
  const spear = () => { if (L.spear) { P.line(4.2, -20 + b, 4.2, 0, '#7d5636', 0.8); P.poly([[4.2, -23 + b], [5.3, -20 + b], [3.1, -20 + b]], '#c9c7d6', 1); } };
  if (dir === 'up') {
    legs(); body();
    if (L.cloak) { P.poly([[-4, -13 + b], [4, -13 + b], [4.7 + (L.air ? 1 : 0), -4.3], [-4.7 - (L.air ? 1 : 0), -4.3]], L.cloak, 1); emblemSmall(P, 0, -9 + b); P.rect(-1.5, -14.2 + b, 3, 2.2, '#c9c7d6', 1); }
    head(); spear();
  } else {
    if (L.cloak) {
      if (dir === 'side') P.poly([[-1, -13 + b], [1.5, -13 + b], [-2.5, -4], [-6.5 - ph * 0.5 - (L.air ? 3 : 0), -5.5 - (L.air ? 2 : 0)]], L.cloak, 1);
      else P.poly([[-4, -13 + b], [4, -13 + b], [5, -4.6], [-5, -4.6]], shade(L.cloak), 1);
    }
    legs(); body(); head(); spear();
  }
}
function emblemSmall(P, x, y) { P.poly([[x, y - 0.4], [x + 1.6, y - 1.3], [x + 0.6, y + 0.2], [x, y + 0.8], [x - 0.6, y + 0.2], [x - 1.6, y - 1.3]], '#f4efe6'); }
function shade(c) { const n = parseInt(c.slice(1), 16); const k = 0.72; return `rgb(${((n >> 16) & 255) * k | 0},${((n >> 8) & 255) * k | 0},${(n & 255) * k | 0})`; }

// ---------- Пузырь с репликой ----------
export function bubble(P, x, y, text, a) {
  const ctx = P.ctx;
  ctx.font = '600 11px Inter, system-ui, sans-serif';
  const words = text.split(' '), lines = [];
  let cur = '';
  for (const w of words) { const tst = cur ? cur + ' ' + w : w; if (ctx.measureText(tst).width > 170 && cur) { lines.push(cur); cur = w; } else cur = tst; }
  if (cur) lines.push(cur);
  const bw = Math.max(...lines.map((l) => ctx.measureText(l).width)) + 16, bh = lines.length * 14 + 10;
  const bx = x - bw / 2, by = y - bh - 10;
  ctx.globalAlpha = a;
  P.rrect(bx, by, bw, bh, 6, '#fffaf0', 1);
  P.poly([[x - 5, by + bh - 0.5], [x + 5, by + bh - 0.5], [x, by + bh + 7]], '#fffaf0');
  ctx.fillStyle = C.outline; ctx.textBaseline = 'top';
  lines.forEach((l, i) => ctx.fillText(l, bx + 8, by + 6 + i * 14));
  ctx.globalAlpha = 1;
}
