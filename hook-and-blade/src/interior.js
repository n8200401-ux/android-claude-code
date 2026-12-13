// Трактир «Тёплый котёл»: отдельная комната внутри дома. Свои стены и мебель,
// трактирщица у стойки (меню еды лечит), завсегдатаи за столами, выход — дверь внизу.
// Координаты комнаты свои: x 0..W, y 0..D, у задней стены y = TOP.
import { CFG, C } from './config.js';
import * as D from './draw.js';

const W = 600, D0 = 350, TOP = 70, WALL = 120; // ширина, глубина, где начинается пол, высота задней стены
const R = 7;

export const MENU = [
  { id: 'soup', name: 'Похлёбка в долг', text: '+20 здоровья · раз в сутки', heal: 20, cost: 0, daily: true },
  { id: 'bread', name: 'Хлеб, сыр и квас', text: '+40 здоровья', heal: 40, cost: 1 },
  { id: 'roast', name: 'Жаркое с луком', text: '+75 здоровья', heal: 75, cost: 2 },
  { id: 'feast', name: 'Пир Стрижа', text: 'Здоровье до полного', heal: 9999, cost: 4 },
];

export function createTavern() {
  const boxes = [
    { x: 60, y: TOP + 34, w: 230, d: 30, h: 34, kind: 'counter' },
    { x: 440, y: TOP, w: 100, d: 22, h: 60, kind: 'hearth' },
    { x: 548, y: TOP + 60, w: 40, d: 70, h: 40, kind: 'barrels' },
  ];
  const tables = [{ x: 160, y: 230 }, { x: 330, y: 190 }, { x: 470, y: 265 }, { x: 190, y: 308 }];
  const circles = tables.map((t) => ({ x: t.x, y: t.y, r: 26 }));
  const look = (cloth, hair, hat) => ({ skin: C.skin[Math.floor(Math.random() * 4)], hair, cloth, pants: '#5a4a3a', hat });
  const npcs = [
    { name: 'Трактирщица Мёдна', x: 175, y: TOP + 2, dir: 'down', look: { ...look('#8a3b34', '#a8643a'), apron: true }, keeper: true,
      lines: ['Садись, Стриж. Живот пустой — рука дрожит.', 'Жаркое сегодня удалось. Почти не подгорело.', 'В долг — только похлёбку. Котёл не резиновый.'] },
    { name: 'Старый каменщик', x: 126, y: 218, dir: 'side', flip: false, look: look('#7a8f5a', '#8a8a8a', 'cap'),
      lines: ['Стену подняли выше — а толку? Они и не лезут. Они ждут.', 'Камень помнит руки. Мои уже не помнят камень.'] },
    { name: 'Возчица Лада', x: 364, y: 186, dir: 'side', flip: true, look: look('#5a6f8f', '#2e2522', 'kerchief'),
      lines: ['Видала у Пепелища огоньки. Не костры. Глаза.', 'Говорят, у заставы насос новый. Баллоны качает — заглядение.'] },
    { name: 'Гуляка', x: 470, y: 297, dir: 'up', look: look('#b07a4a', '#5a3a2a'),
      lines: ['Ик. Я… ик… тоже Стриж. В душе.', 'Колосс? Где?! А. Это тень от кружки.'] },
  ];
  const door = { x: W / 2, y: D0 - 6 };
  const me = { x: door.x, y: door.y - 24, vx: 0, vy: 0, face: { x: 0, y: -1 }, dir: 'up', flip: false, walkT: 0 };
  let bubble = null, ambientT = 4;

  function resolve(p) {
    p.x = Math.max(20 + R, Math.min(W - 20 - R, p.x));
    p.y = Math.max(TOP + 6, Math.min(D0 - 8, p.y));
    for (const b of boxes) {
      if (p.x + R < b.x || p.x - R > b.x + b.w || p.y + R < b.y || p.y - R > b.y + b.d) continue;
      const l = p.x + R - b.x, r = b.x + b.w - (p.x - R), t = p.y + R - b.y, bt = b.y + b.d - (p.y - R), m = Math.min(l, r, t, bt);
      if (m === l) p.x -= l; else if (m === r) p.x += r; else if (m === t) p.y -= t; else p.y += bt;
    }
    for (const c of circles) {
      const dx = p.x - c.x, dy = p.y - c.y, d = Math.hypot(dx, dy), m = c.r + R;
      if (d < m && d > 0.01) { p.x = c.x + (dx / d) * m; p.y = c.y + (dy / d) * m; }
    }
    for (const n of npcs) {
      const dx = p.x - n.x, dy = p.y - n.y, d = Math.hypot(dx, dy);
      if (d < 14 && d > 0.01) { p.x = n.x + (dx / d) * 14; p.y = n.y + (dy / d) * 14; }
    }
  }

  return {
    W, D: D0, me, npcs, door,
    enter() { Object.assign(me, { x: door.x, y: door.y - 26, vx: 0, vy: 0, dir: 'up', flip: false, walkT: 0 }); me.face.x = 0; me.face.y = -1; bubble = null; },
    say(n, text, t = 3.5) { bubble = { n, text, t }; },
    update(dt, input, speedMul, sound) {
      const mv = input.move, mag = Math.hypot(mv.x, mv.y);
      const nx = mag > 0.05 ? mv.x / mag : 0, ny = mag > 0.05 ? mv.y / mag : 0;
      if (mag > 0.2) { me.face.x = nx; me.face.y = ny; }
      const sp = (mag > 0.85 ? CFG.run * 0.8 : CFG.walk * Math.min(1, mag * 1.3)) * speedMul, k = Math.min(1, CFG.accel * dt);
      me.vx += (nx * sp - me.vx) * k; me.vy += (ny * sp - me.vy) * k;
      me.x += me.vx * dt; me.y += me.vy * dt;
      resolve(me);
      const s = Math.hypot(me.vx, me.vy);
      if (s > 10) { const prev = me.walkT; me.walkT += dt * s / 9; if (Math.floor(prev / 2) !== Math.floor(me.walkT / 2)) sound('step'); } else me.walkT = 0;
      if (Math.abs(me.face.x) > Math.abs(me.face.y) * 1.1) { me.dir = 'side'; me.flip = me.face.x < 0; } else { me.dir = me.face.y < 0 ? 'up' : 'down'; me.flip = false; }
      if (bubble && (bubble.t -= dt) <= 0) bubble = null;
      if ((ambientT -= dt) <= 0) { ambientT = 7 + Math.random() * 6; const n = npcs[1 + Math.floor(Math.random() * 3)]; if (!bubble) this.say(n, n.lines[Math.floor(Math.random() * n.lines.length)], 3.5); }
    },
    // что можно сделать рядом
    action() {
      if (Math.hypot(me.x - door.x, me.y - door.y) < 34) return { kind: 'exit', label: 'Выйти' };
      const k = npcs[0];
      if (me.y < TOP + 110 && me.x > 50 && me.x < 300) return { kind: 'order', n: k, label: 'Поесть' };
      for (const n of npcs) if (!n.keeper && Math.hypot(n.x - me.x, n.y - me.y) < 46) return { kind: 'talk', n, label: 'Говорить' };
      return null;
    },
    draw(P, t, heroDraw, friendDraw) {
      const ctx = P.ctx;
      // пол
      P.rect(0, TOP - 4, W, D0 - TOP + 24, '#3a2a24');
      P.rect(20, TOP, W - 40, D0 - TOP, '#a8784e');
      for (let y = TOP + 18; y < D0; y += 18) P.line(20, y, W - 20, y, 'rgba(90,59,42,0.45)', 1.2);
      for (let y = TOP, r = 0; y < D0; y += 18, r++) for (let x = 20 + (r % 2) * 50; x < W - 20; x += 100) P.line(x, y, x, Math.min(D0, y + 18), 'rgba(90,59,42,0.35)', 1);
      P.ellipse(W / 2, 230, 150, 56, 'rgba(160,60,50,0.35)');
      // задняя стена
      P.rect(20, TOP - WALL, W - 40, WALL, '#ead2a8', 1);
      P.rect(20, TOP - 14, W - 40, 14, '#7d5636', 1);
      for (let x = 20; x <= W - 20; x += 70) P.line(x, TOP - WALL, x, TOP - 14, '#5a3b2a', 4);
      P.line(20, TOP - WALL + 30, W - 20, TOP - WALL + 30, '#5a3b2a', 4);
      // полки с бутылками и посудой за стойкой
      for (const sy of [TOP - 70, TOP - 42]) {
        P.rect(70, sy, 210, 5, '#7d5636', 1);
        for (let i = 0; i < 11; i++) { const bx = 80 + i * 19; P.rrect(bx, sy - 14 + (i % 3), 7, 14 - (i % 3), 2, ['#5f9a5a', '#8a3b34', '#c9a24a', '#3d5878'][i % 4], 1); }
      }
      // окна
      for (const wx of [340, 400]) { P.rect(wx - 18, TOP - 90, 36, 44, '#3d4c66', 1); P.line(wx, TOP - 90, wx, TOP - 46, '#5a3b2a', 2); P.line(wx - 18, TOP - 68, wx + 18, TOP - 68, '#5a3b2a', 2); }
      // вывеска с котлом
      P.rrect(W / 2 - 50, TOP - WALL + 6, 100, 20, 4, '#e8c890', 1);
      ctx.font = '900 11px Inter, system-ui, sans-serif'; ctx.fillStyle = '#5a3b2a'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillText('ТЁПЛЫЙ КОТЁЛ', W / 2, TOP - WALL + 16.5); ctx.textAlign = 'left';
      // боковые стены и передняя с дверью
      P.rect(0, TOP - WALL, 20, D0 - TOP + WALL + 20, '#5a3b2a', 1);
      P.rect(W - 20, TOP - WALL, 20, D0 - TOP + WALL + 20, '#5a3b2a', 1);

      // всё остальное — по глубине
      const items = [];
      for (const b of boxes) items.push({ y: b.y + b.d, b });
      for (const tb of tables) items.push({ y: tb.y, tb });
      for (const n of npcs) items.push({ y: n.y + (n.keeper ? 0 : 0.5), n });
      items.push({ y: me.y, me: true });
      if (friendDraw) items.push({ y: friendDraw.y, fr: true });
      items.sort((a, b) => a.y - b.y);
      for (const it of items) {
        if (it.me) heroDraw();
        else if (it.fr) friendDraw.draw();
        else if (it.n) { const n = it.n; D.person(P, n.x, n.y, n.dir, n.keeper ? 0 : Math.floor(t * 0.7 + n.x) % 2 ? 0 : 0, !!n.flip, n.look, 0); }
        else if (it.tb) {
          const tb = it.tb;
          P.ellipse(tb.x, tb.y + 4, 30, 10, 'rgba(42,34,54,0.25)');
          P.rect(tb.x - 3, tb.y - 16, 6, 18, '#5a3b2a', 1);
          P.ellipse(tb.x, tb.y - 18, 28, 12, '#c49a6c', 1);
          P.rrect(tb.x - 10, tb.y - 26, 7, 8, 2, '#e8c890', 1); P.disc(tb.x + 8, tb.y - 20, 5, '#f4efe6', 1);
          for (const sx of [-34, 34]) { P.ellipse(tb.x + sx, tb.y - 6, 8, 4, '#7d5636', 1); }
        } else {
          const b = it.b;
          if (b.kind === 'counter') {
            P.rect(b.x, b.y - b.h, b.w, b.d, '#c49a6c', 1);
            P.rect(b.x, b.y + b.d - b.h, b.w, b.h, '#7d5636', 1);
            for (let x = b.x + 20; x < b.x + b.w; x += 40) P.line(x, b.y + b.d - b.h + 4, x, b.y + b.d - 2, '#5a3b2a', 2);
            for (const mx of [b.x + 40, b.x + 120, b.x + 190]) { P.rrect(mx, b.y - b.h - 2, 8, 10, 2, '#e8a33a', 1); P.disc(mx + 4, b.y - b.h - 3, 3.5, '#fffaf0'); }
            P.rrect(b.x + 150, b.y - b.h - 14, 26, 16, 6, '#3c3f48', 1); // котёл
            for (let i = 0; i < 2; i++) { const k = (t * 0.8 + i * 0.5) % 1; P.disc(b.x + 163 + Math.sin(t + i) * 3, b.y - b.h - 18 - k * 26, 4 + k * 6, `rgba(244,241,250,${0.5 - k * 0.5})`); }
          } else if (b.kind === 'hearth') {
            P.rect(b.x, b.y - 80, b.w, 80 + b.d, '#9a917f', 1);
            P.rect(b.x - 6, b.y - 86, b.w + 12, 10, '#8c8373', 1);
            P.rrect(b.x + 22, b.y - 44, b.w - 44, 50, 10, '#2a2430', 1);
            for (let i = 0; i < 3; i++) P.poly([[b.x + 34 + i * 12, b.y + 4], [b.x + 40 + i * 12, b.y - 16 - Math.sin(t * 9 + i) * 6], [b.x + 46 + i * 12, b.y + 4]], i === 1 ? C.fireHot : C.fire);
          } else if (b.kind === 'barrels') {
            for (let i = 0; i < 3; i++) { const by = b.y + 10 + i * 22; P.rrect(b.x + 4, by - 26, 30, 30, 8, '#a8784e', 1); P.line(b.x + 4, by - 16, b.x + 34, by - 16, '#3c3f48', 2); P.ellipse(b.x + 19, by - 26, 15, 5, '#c49a6c', 1); }
          }
        }
      }
      // передняя стена с дверью
      P.rect(20, D0, door.x - 40, 20, '#5a3b2a', 1); P.rect(door.x + 20, D0, W - door.x - 40, 20, '#5a3b2a', 1);
      P.rect(door.x - 20, D0 + 2, 40, 18, 'rgba(255,224,138,0.55)');
      // тёплый свет
      P.glow(490, TOP - 10, 200, C.fire, 0.28);
      P.glow(175, TOP - 40, 160, C.lantern, 0.18);
      for (const tb of tables) P.glow(tb.x, tb.y - 30, 60, C.lantern, 0.15);
      if (bubble) D.bubble(P, bubble.n.x, bubble.n.y - 40, bubble.text, Math.min(1, bubble.t * 2), bubble.n.name);
    },
  };
}
