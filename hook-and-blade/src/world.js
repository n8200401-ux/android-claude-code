// Мир прототипа: район между стеной Подол и рекой.
// Север — стена (за ней туман и Колоссы), центр — площадь с колодцем и собором,
// юг — набережная, мост, поля и мельница. Всё генерируется из зерна.
import { C } from './config.js';

export function rng(seed) {
  let s = seed % 2147483647 || 7;
  return () => (s = (s * 16807) % 2147483647) / 2147483647;
}

export const W = 2400, H = 1500;
export const WALL = { y: 40, front: 120, h: 140 };      // подножие стены на y = 120
export const RIVER = { y: 1200, h: 120 };
export const SQUARE = { x: 940, y: 440, w: 520, h: 420 };

export function createWorld(seed = 3) {
  const R0 = rng(seed);
  const R = (a, b) => a + R0() * (b - a);
  const pick = (arr) => arr[Math.floor(R0() * arr.length)];

  const streets = [
    { x: 0, y: 120, w: W, h: 80 },        // улица вдоль стены
    { x: 1140, y: 120, w: 120, h: 1080 }, // главная, от ворот к мосту
    { x: 500, y: 120, w: 80, h: 1065 },
    { x: 1820, y: 120, w: 80, h: 1065 },
    { x: 0, y: 600, w: W, h: 100 },       // поперечная
    { x: 0, y: 1100, w: W, h: 85 },       // набережная
  ];

  const buildings = [], props = [], trees = [], lanterns = [], colliders = [], anchors = [], dummies = [];
  const hits = (r, q, m = 0) => r.x < q.x + q.w + m && r.x + r.w > q.x - m && r.y < q.y + q.h + m && r.y + r.h > q.y - m;

  // ---------- Особые здания ----------
  const church = { kind: 'church', x: 1290, y: 300, w: 165, d: 128, h: 120, seed: R0() };
  const barracks = { kind: 'barracks', x: 60, y: 214, w: 400, d: 112, h: 96, seed: R0() };
  buildings.push(church, barracks);
  const reserved = [
    { x: church.x - 10, y: church.y - 10, w: church.w + 20, h: church.d + 20 },
    { x: 40, y: 200, w: 460, h: 400 }, // двор ордена
    { x: SQUARE.x - 6, y: SQUARE.y - 6, w: SQUARE.w + 12, h: SQUARE.h + 12 },
  ];

  // ---------- Кварталы фахверковых домов ----------
  const cols = [[40, 500], [580, 1140], [1260, 1820], [1900, 2360]];
  const rows = [[200, 600], [700, 1100]];
  for (const [y0, y1] of rows) {
    for (const [x0, x1] of cols) {
      for (const back of [true, false]) {
        let x = x0 + R(4, 12);
        while (x < x1 - 70) {
          let w = R(84, 150);
          if (x + w > x1 - 8) w = x1 - 8 - x;
          if (w < 70) break;
          const d = R(72, 96);
          const y = back ? y0 + 14 : y1 - 14 - d;
          const b = { kind: 'house', x, y, w, d, h: R(78, 112), seed: R0() };
          if (!reserved.some((q) => hits({ x, y, w, h: d }, q))) buildings.push(b);
          x += w + (R0() < 0.3 ? R(14, 34) : 0);
        }
      }
      // двор между рядами: деревья, бельё, телеги
      const cy = (y0 + y1) / 2;
      for (let i = 0; i < 2; i++) {
        const tx = R(x0 + 40, x1 - 40), ty = cy + R(-30, 40);
        if (!reserved.some((q) => hits({ x: tx - 30, y: ty - 30, w: 60, h: 60 }, q))) trees.push({ x: tx, y: ty, r: R(22, 30), autumn: R0() < 0.45 });
      }
      if (R0() < 0.7) {
        const lx = R(x0 + 30, x1 - 160), ly = cy - R(10, 30);
        if (!reserved.some((q) => hits({ x: lx, y: ly - 20, w: 130, h: 40 }, q))) props.push({ kind: 'laundry', x: lx, y: ly, w: 120, colors: [pick(C.cloth), pick(C.cloth), '#f4efe6', pick(C.cloth)] });
      }
    }
  }

  // ---------- Двор ордена: манекены ----------
  for (let i = 0; i < 4; i++) dummies.push({ x: 120 + i * 90, y: 520, wob: 0, hits: 0 });
  props.push({ kind: 'rack', x: 420, y: 420 });

  // ---------- Площадь ----------
  props.push({ kind: 'well', x: 1200, y: 650 });
  const stalls = [[985, 540], [1070, 540], [1330, 540], [1415, 540], [985, 790], [1415, 790]];
  stalls.forEach(([x, y], i) => props.push({ kind: 'stall', x, y, c: C.awning[i % 4], c2: C.awning[(i + 1) % 4], goods: i }));
  for (const [x, y] of [[960, 465], [1440, 470], [960, 845], [1445, 848]]) trees.push({ x, y, r: 28, autumn: R0() < 0.5 });
  props.push({ kind: 'cart', x: 1050, y: 700 }, { kind: 'barrels', x: 1460, y: 650 }, { kind: 'crates', x: 960, y: 650 });

  // ---------- Фонари вдоль улиц ----------
  for (let y = 240; y < 1100; y += 170) { lanterns.push({ x: 1132, y }); lanterns.push({ x: 1268, y: y + 85 }); }
  for (let x = 120; x < W; x += 230) if (Math.abs(x - 1200) > 90) lanterns.push({ x, y: 692 });
  for (let x = 200; x < W; x += 300) lanterns.push({ x, y: 1180 });

  // ---------- Река, мосты, причал ----------
  const bridges = [{ x: 1150, y: RIVER.y - 15, w: 100, h: RIVER.h + 30 }, { x: 1830, y: RIVER.y - 15, w: 60, h: RIVER.h + 30 }];
  const pier = { x: 690, y: RIVER.y, w: 50, h: 92 };
  props.push({ kind: 'crane', x: 790, y: 1160 });
  props.push({ kind: 'boat', x: 900, y: 1262 }, { kind: 'sailboat', x: 1560, y: 1255 }, { kind: 'barrels', x: 650, y: 1150 }, { kind: 'crates', x: 860, y: 1140 });

  // ---------- Южный берег: поля и мельница ----------
  props.push({ kind: 'windmill', x: 1690, y: 1440 });
  for (const [x, y] of [[420, 1400], [520, 1440], [2050, 1390]]) props.push({ kind: 'hay', x, y });
  for (let x = 60; x < W; x += 140) trees.push({ x: x + R(-30, 30), y: 1360 + R(-10, 10), r: R(20, 28), autumn: R0() < 0.6 });

  // ---------- Столкновения ----------
  colliders.push({ t: 'rect', x: 0, y: 0, w: W, h: WALL.front });
  for (const b of buildings) colliders.push({ t: 'rect', x: b.x, y: b.y, w: b.w, h: b.d });
  colliders.push({ t: 'rect', x: church.x + church.w / 2 - 30, y: church.y + church.d - 10, w: 60, h: 18 });
  for (const t of trees) colliders.push({ t: 'circle', x: t.x, y: t.y, r: 9 });
  for (const l of lanterns) colliders.push({ t: 'circle', x: l.x, y: l.y, r: 4 });
  for (const d of dummies) colliders.push({ t: 'circle', x: d.x, y: d.y, r: 8 });
  for (const p of props) {
    if (p.kind === 'well') colliders.push({ t: 'circle', x: p.x, y: p.y, r: 24 });
    if (p.kind === 'stall') colliders.push({ t: 'rect', x: p.x - 32, y: p.y - 14, w: 64, h: 18 });
    if (p.kind === 'cart') colliders.push({ t: 'rect', x: p.x - 28, y: p.y - 12, w: 56, h: 16 });
    if (p.kind === 'barrels' || p.kind === 'crates') colliders.push({ t: 'rect', x: p.x - 18, y: p.y - 10, w: 36, h: 14 });
    if (p.kind === 'crane') colliders.push({ t: 'circle', x: p.x, y: p.y, r: 22 });
    if (p.kind === 'windmill') colliders.push({ t: 'circle', x: p.x, y: p.y, r: 34 });
    if (p.kind === 'hay') colliders.push({ t: 'circle', x: p.x, y: p.y, r: 18 });
    if (p.kind === 'rack') colliders.push({ t: 'rect', x: p.x - 20, y: p.y - 6, w: 40, h: 10 });
  }
  // вода: река минус мосты и причал
  const gaps = [...bridges, pier].map((b) => [b.x, b.x + b.w]).sort((a, b) => a[0] - b[0]);
  let wx = 0;
  for (const [g0, g1] of gaps) { colliders.push({ t: 'rect', x: wx, y: RIVER.y, w: g0 - wx, h: RIVER.h }); wx = g1; }
  colliders.push({ t: 'rect', x: wx, y: RIVER.y, w: W - wx, h: RIVER.h });
  colliders.push({ t: 'rect', x: pier.x - 40, y: pier.y + pier.h, w: pier.w + 80, h: RIVER.h - pier.h });

  // ---------- Зацепки для крюка: x, y — точка на земле, h — высота ----------
  for (const l of lanterns) anchors.push({ x: l.x, y: l.y, h: 50, kind: 'lantern' });
  for (const t of trees) anchors.push({ x: t.x, y: t.y, h: 62 + t.r, kind: 'tree' });
  for (const b of buildings) {
    if (b.kind !== 'house') continue;
    anchors.push({ x: b.x + 12, y: b.y + b.d, h: b.h + 6, kind: 'eave' });
    anchors.push({ x: b.x + b.w - 12, y: b.y + b.d, h: b.h + 6, kind: 'eave' });
  }
  anchors.push({ x: church.x + church.w / 2, y: church.y + church.d, h: 300, kind: 'spire' });
  anchors.push({ x: barracks.x + 60, y: barracks.y + barracks.d, h: 104, kind: 'eave' }, { x: barracks.x + barracks.w - 60, y: barracks.y + barracks.d, h: 104, kind: 'eave' });
  for (let x = 100; x < W; x += 160) anchors.push({ x, y: WALL.front, h: WALL.h, kind: 'wall' });
  anchors.push({ x: 836, y: 1196, h: 128, kind: 'crane' }, { x: 1690, y: 1440, h: 118, kind: 'mill' }, { x: 1560, y: 1255, h: 92, kind: 'mast' });

  // ---------- Жители ----------
  const npcs = [
    npc('Торговка', 1000, 560, null, ['Яблоки! Свежие! Ну, вчерашние. Но вчера были свежие.', 'Пролетишь над прилавком ещё раз — заплатишь за каждое яблоко, что упало.']),
    npc('Старик', 1236, 676, null, ['В мою молодость Колоссы были ниже. А стены — выше.', 'Колодец не трогай. Там эхо отвечает не тем голосом.']),
    npc('Мальчишка', 980, 720, [[980, 720], [1110, 720]], ['Дядь, а покажи крюк! Ну покажи! Ну пожалуйста!', 'Когда вырасту, тоже буду Стрижом. Или пекарем. Пекари не падают с крыш.'], { kid: true }),
    npc('Прачка', 1180, 300, [[1180, 260], [1180, 560]], ['Говорят, ночью у Подола кто-то стучит. С той стороны.', 'Опять ты по моему белью пролетел? Я всё вижу!']),
    npc('Стражник', 300, 650, [[300, 650], [880, 650]], ['Пролетишь над рынком ещё раз — оштрафую. Пролетишь красиво — оштрафую дважды.', 'Жалованье не платили третий месяц. Зато шлем блестит.'], { guard: true }),
    npc('Рыбак', 716, 1282, null, ['Рыба сегодня не клюёт. Чует что-то.', 'Однажды я вытащил из реки камень с глазами. Отпустил. На всякий случай.']),
    npc('Пьяница', 960, 1140, [[930, 1140], [1010, 1140]], ['Я однажды Колосса видел. Он мне подмигнул. Или это был сосед.', 'Стриж! Выпьем за стену! Чтоб стояла!']),
    npc('Звонарь', 1372, 450, null, ['Колокол иногда звонит сам. Когда они близко.', 'Не люблю, когда он звонит сам.']),
  ];
  function npc(name, x, y, patrol, lines, o = {}) {
    return { name, x, y, patrol, lines, li: 0, ti: 1, wait: R(0, 2), dir: 'down', flip: false, walkT: 0, bubble: null, ...o,
      look: { skin: pick(C.skin), hair: pick(C.hair), cloth: pick(C.cloth), pants: pick(['#4a4038', '#3d4a5a', '#5a4a3a']), hat: o.guard ? 'helmet' : pick(['none', 'none', 'cap', 'hood', 'kerchief']) } };
  }
  const guards = [{ x: 500, dir: 1, min: 380, max: 1000 }, { x: 1700, dir: -1, min: 1420, max: 2080 }];

  return { W, H, streets, buildings, props, trees, lanterns, colliders, anchors, dummies, bridges, pier, npcs, guards,
    towers: [200, 700, 1700, 2200], gate: { x: 1150, w: 100 }, start: { x: 1200, y: 760 } };
}

// ---------- Столкновения кругом ----------
export function resolve(world, p, r) {
  for (let it = 0; it < 3; it++) {
    for (const c of world.colliders) {
      if (c.t === 'circle') {
        const dx = p.x - c.x, dy = p.y - c.y, d = Math.hypot(dx, dy), m = r + c.r;
        if (d < m && d > 0.001) { p.x = c.x + (dx / d) * m; p.y = c.y + (dy / d) * m; }
      } else {
        if (p.x + r < c.x || p.x - r > c.x + c.w || p.y + r < c.y || p.y - r > c.y + c.h) continue;
        const cx = Math.max(c.x, Math.min(p.x, c.x + c.w)), cy = Math.max(c.y, Math.min(p.y, c.y + c.h));
        const dx = p.x - cx, dy = p.y - cy, d = Math.hypot(dx, dy);
        if (d > 0.001) { if (d < r) { p.x = cx + (dx / d) * r; p.y = cy + (dy / d) * r; } }
        else {
          const l = p.x - c.x, rr = c.x + c.w - p.x, t = p.y - c.y, b = c.y + c.h - p.y, m = Math.min(l, rr, t, b);
          if (m === l) p.x = c.x - r; else if (m === rr) p.x = c.x + c.w + r; else if (m === t) p.y = c.y - r; else p.y = c.y + c.h + r;
        }
      }
    }
  }
  p.x = Math.max(r, Math.min(W - r, p.x));
  p.y = Math.max(WALL.front + r, Math.min(H - r, p.y));
}
