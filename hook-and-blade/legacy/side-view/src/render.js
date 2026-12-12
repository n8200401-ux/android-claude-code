// Отрисовка: небо, параллакс-слои, мир, герой, эффекты.

const C = {
  skyTop: '#3d3358', skyMid: '#8a6a8e', skyLow: '#f4a76b', sun: '255,225,176',
  mount1: '#9b7d97', mount2: '#6f5c80', below: '#5a4d6b',
  colossus: '#564b6e', core: '79,240,209',
  fog: '201,195,214', city: '#6a5d80', cityWin: 'rgba(246,196,124,0.35)',
  building: '#2a2735', rim: '#7d6a92', sunRim: 'rgba(244,167,107,0.18)',
  roof: '#3b2f3f', window: 'rgba(246,196,124,0.85)',
  wall: '#3d394d', wallLine: '#2f2b3c', timber: '#4a3a33',
  beam: '#4a4458', crane: '#5b4a55', ground: '#1b1925', groundEdge: '#4a4060',
  house: '#302b3c', canopy: '#2c3634', canopyRim: '#4b5a52', trunk: '#2a2420',
  rope: '#e6e2f0', cloak: '#e2423b', body: '#1d1a26', skin: '#d9c2a8', gear: '#a7a2c2',
  ringNext: '#f6c47c', ringFar: '201,195,214',
};

function hash(n) {
  const s = Math.sin(n) * 43758.5453;
  return s - Math.floor(s);
}

// Далёкие Колоссы, бродящие в тумане за стеной
const COLOSSI = [
  { x: 300, s: 1.0, v: 9, ph: 0 },
  { x: 1500, s: 0.75, v: -6, ph: 2 },
  { x: 2400, s: 1.2, v: 5, ph: 4 },
  { x: 3400, s: 0.9, v: -8, ph: 1 },
];
const COLOSSI_PERIOD = 4200;

export function createRenderer(canvas) {
  const ctx = canvas.getContext('2d');
  let W = 0, H = 0, dpr = 1;

  function resize() {
    dpr = Math.min(2, window.devicePixelRatio || 1);
    W = window.innerWidth;
    H = window.innerHeight;
    canvas.width = Math.round(W * dpr);
    canvas.height = Math.round(H * dpr);
    canvas.style.width = W + 'px';
    canvas.style.height = H + 'px';
  }
  resize();

  const toWorld = (cam, sx, sy) => [cam.x + (sx - W / 2) / cam.scale, cam.y + (sy - H / 2) / cam.scale];
  const toScreen = (cam, x, y) => [W / 2 + (x - cam.x) * cam.scale, H / 2 + (y - cam.y) * cam.scale];

  // ---------- Фон ----------
  function drawSky(hy) {
    const g = ctx.createLinearGradient(0, 0, 0, hy);
    g.addColorStop(0, C.skyTop);
    g.addColorStop(0.55, C.skyMid);
    g.addColorStop(1, C.skyLow);
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, W, hy + 2);
    ctx.fillStyle = C.below;
    ctx.fillRect(0, hy, W, H - hy);

    const sx = W * 0.72, sy = hy - H * 0.11, sr = H * 0.07;
    const glow = ctx.createRadialGradient(sx, sy, sr * 0.5, sx, sy, sr * 5);
    glow.addColorStop(0, `rgba(${C.sun},0.55)`);
    glow.addColorStop(1, `rgba(${C.sun},0)`);
    ctx.fillStyle = glow;
    ctx.fillRect(0, 0, W, hy + H * 0.1);
    ctx.fillStyle = `rgb(${C.sun})`;
    ctx.beginPath();
    ctx.arc(sx, sy, sr, 0, Math.PI * 2);
    ctx.fill();
  }

  function ridge(offset, baseY, amp, color, f) {
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.moveTo(0, H);
    for (let x = 0; x <= W + 12; x += 12) {
      const lx = x + offset;
      const h = amp * (0.55 + 0.25 * Math.sin(lx * 0.0037 + f) + 0.13 * Math.sin(lx * 0.0113 + f * 2) + 0.07 * Math.sin(lx * 0.031 + f * 3));
      ctx.lineTo(x, baseY - h);
    }
    ctx.lineTo(W, H);
    ctx.closePath();
    ctx.fill();
  }

  function limb(x, y, angle, w, len) {
    ctx.save();
    ctx.translate(x, y);
    ctx.rotate(angle);
    ctx.beginPath();
    ctx.roundRect(-w / 2, 0, w, len, w / 2);
    ctx.fill();
    ctx.restore();
  }

  // Колосс — сгорбленный каменный гигант, ядро светится в спине
  function drawColossus(x, baseY, h, ph, dir) {
    const u = h / 10;
    ctx.save();
    ctx.translate(x, baseY);
    ctx.scale(dir < 0 ? -1 : 1, 1);
    ctx.fillStyle = C.colossus;
    const sw = Math.sin(ph) * 0.35;
    limb(-0.8 * u, -5 * u, sw, 1.5 * u, 5.2 * u);
    limb(0.8 * u, -5 * u, -sw, 1.5 * u, 5.2 * u);
    ctx.beginPath();
    ctx.moveTo(-1.9 * u, -4.6 * u);
    ctx.quadraticCurveTo(-2.6 * u, -8.6 * u, 0.2 * u, -9.5 * u);
    ctx.quadraticCurveTo(2.8 * u, -9.3 * u, 2.3 * u, -6.4 * u);
    ctx.lineTo(1.7 * u, -4.6 * u);
    ctx.closePath();
    ctx.fill();
    ctx.beginPath();
    ctx.arc(2.0 * u, -9.2 * u, 0.85 * u, 0, Math.PI * 2);
    ctx.fill();
    limb(1.4 * u, -8.6 * u, -sw * 0.8 - 0.15, 1.1 * u, 5.8 * u);
    // ядро
    const gx = -1.4 * u, gy = -7.4 * u;
    const g = ctx.createRadialGradient(gx, gy, 0, gx, gy, u * 1.6);
    const pulse = 0.6 + 0.4 * Math.sin(ph * 2.3);
    g.addColorStop(0, `rgba(${C.core},${0.95 * pulse})`);
    g.addColorStop(0.3, `rgba(${C.core},${0.35 * pulse})`);
    g.addColorStop(1, `rgba(${C.core},0)`);
    ctx.fillStyle = g;
    ctx.fillRect(gx - u * 2, gy - u * 2, u * 4, u * 4);
    ctx.restore();
  }

  function drawColossi(cam, hy, t) {
    for (const c of COLOSSI) {
      let lx = c.x + c.v * t - cam.x * 0.12;
      lx = (((lx % COLOSSI_PERIOD) + COLOSSI_PERIOD) % COLOSSI_PERIOD) - 600;
      if (lx < -300 || lx > W + 300) continue;
      drawColossus(lx, hy + H * 0.05, H * 0.3 * c.s, t * 0.9 + c.ph, Math.sign(c.v));
    }
  }

  function drawFog(hy) {
    const top = hy - H * 0.12, h = H * 0.3;
    const g = ctx.createLinearGradient(0, top, 0, top + h);
    g.addColorStop(0, `rgba(${C.fog},0)`);
    g.addColorStop(0.45, `rgba(${C.fog},0.75)`);
    g.addColorStop(1, `rgba(${C.fog},0.3)`);
    ctx.fillStyle = g;
    ctx.fillRect(0, top, W, h);
  }

  // Дальний город (параллакс)
  // За стеной дальний фон — низкие хутора вместо плотного города
  function midBuilding(i, bw, edge) {
    if (i * bw < edge) return [140 + hash(i * 7.13) * 520, bw * (0.55 + hash(i * 3.7) * 0.4)];
    if (hash(i * 5.9) < 0.5) return null;
    return [50 + hash(i * 7.13) * 110, bw * (0.4 + hash(i * 3.7) * 0.3)];
  }

  function drawMidCity(cam, wallX) {
    const f = 0.45, k = 0.6, s = cam.scale, bw = 95, edge = wallX * f + 250;
    const base = H / 2 + (0 - cam.y) * s * 0.75;
    const left = cam.x * f - W / 2 / s, right = cam.x * f + W / 2 / s;
    ctx.fillStyle = C.city;
    for (let i = Math.floor(left / bw) - 1; i <= Math.ceil(right / bw) + 1; i++) {
      const b = midBuilding(i, bw, edge);
      if (!b) continue;
      const [hh, ww] = b;
      const sx = W / 2 + (i * bw - cam.x * f) * s;
      ctx.fillRect(sx, base - hh * s * k, ww * s, hh * s * k + H);
    }
    // земля дальнего плана за стеной
    const ex = W / 2 + (edge - cam.x * f) * s;
    if (ex < W) ctx.fillRect(Math.max(0, ex), base - 30 * s, W, H);
    ctx.fillStyle = C.cityWin;
    for (let i = Math.floor(left / bw) - 1; i <= Math.ceil(right / bw) + 1; i++) {
      const b = midBuilding(i, bw, edge);
      if (!b) continue;
      const [hh, ww] = b;
      const sx = W / 2 + (i * bw - cam.x * f) * s;
      for (let j = 0; j < (i * bw < edge ? 4 : 1); j++) {
        if (hash(i * 11.1 + j) > 0.45) continue;
        const wx = sx + ww * s * (0.2 + 0.6 * hash(i + j * 5.3));
        const wy = base - hh * s * k * (0.2 + 0.7 * hash(i * 2.1 + j));
        ctx.fillRect(wx, wy, Math.max(1, 3 * s), Math.max(1, 4 * s));
      }
    }
    // дымка: дальний город уходит в туман
    ctx.fillStyle = `rgba(${C.fog},0.18)`;
    ctx.fillRect(0, 0, W, H);
  }

  // ---------- Мир ----------
  function drawRects(world, x0, x1, cam) {
    const windows = [];
    for (const r of world.rects) {
      if (r.x > x1 || r.x + r.w < x0) continue;
      switch (r.kind) {
        case 'ground':
          ctx.fillStyle = C.ground;
          ctx.fillRect(Math.max(r.x, x0), r.y, Math.min(r.w, x1 - x0), r.h);
          ctx.fillStyle = C.groundEdge;
          ctx.fillRect(Math.max(r.x, x0), r.y, Math.min(r.w, x1 - x0), 4);
          break;
        case 'building':
        case 'tower':
          ctx.fillStyle = C.roof;
          if (r.kind === 'tower') {
            ctx.beginPath();
            ctx.moveTo(r.x - 6, r.y);
            ctx.lineTo(r.x + r.w / 2, r.y - r.w * 1.2);
            ctx.lineTo(r.x + r.w + 6, r.y);
            ctx.fill();
          } else if (r.seed < 0.4) {
            ctx.beginPath();
            ctx.moveTo(r.x - 4, r.y);
            ctx.lineTo(r.x + r.w / 2, r.y - 34);
            ctx.lineTo(r.x + r.w + 4, r.y);
            ctx.fill();
          }
          ctx.fillStyle = C.building;
          ctx.fillRect(r.x, r.y, r.w, r.h);
          ctx.fillStyle = C.sunRim;
          ctx.fillRect(r.x + r.w - 4, r.y, 4, r.h);
          ctx.fillStyle = C.rim;
          ctx.fillRect(r.x, r.y, r.w, 3);
          windows.push(r);
          break;
        case 'house':
          ctx.fillStyle = C.roof;
          ctx.beginPath();
          ctx.moveTo(r.x - 8, r.y);
          ctx.lineTo(r.x + r.w / 2, r.y - r.w * 0.4);
          ctx.lineTo(r.x + r.w + 8, r.y);
          ctx.fill();
          ctx.fillStyle = C.house;
          ctx.fillRect(r.x, r.y, r.w, r.h);
          windows.push(r);
          break;
        case 'wall':
          drawWall(r);
          break;
        case 'beam':
          ctx.fillStyle = C.beam;
          ctx.fillRect(r.x, r.y, r.w, r.h);
          ctx.fillStyle = C.rim;
          ctx.fillRect(r.x, r.y, r.w, 2);
          break;
        case 'mast':
        case 'jib': {
          // решётчатая ферма крана
          ctx.fillStyle = C.crane;
          const t = 3;
          ctx.fillRect(r.x, r.y, r.w, t);
          ctx.fillRect(r.x, r.y + r.h - t, r.w, t);
          ctx.fillRect(r.x, r.y, t, r.h);
          ctx.fillRect(r.x + r.w - t, r.y, t, r.h);
          ctx.strokeStyle = C.crane;
          ctx.lineWidth = 2;
          ctx.beginPath();
          const step = r.kind === 'mast' ? r.w : r.h;
          if (r.kind === 'mast') {
            for (let y = r.y; y + step <= r.y + r.h; y += step) {
              ctx.moveTo(r.x, y); ctx.lineTo(r.x + r.w, y + step);
              ctx.moveTo(r.x + r.w, y); ctx.lineTo(r.x, y + step);
            }
          } else {
            for (let x = r.x; x + step <= r.x + r.w; x += step) {
              ctx.moveTo(x, r.y); ctx.lineTo(x + step, r.y + r.h);
            }
          }
          ctx.stroke();
          if (r.kind === 'jib') {
            // крюк крана на тросе
            const hx = r.x + r.w * 0.75;
            ctx.beginPath();
            ctx.moveTo(hx, r.y + r.h);
            ctx.lineTo(hx, r.y + r.h + 140);
            ctx.stroke();
            ctx.fillRect(hx - 6, r.y + r.h + 140, 12, 10);
          }
          break;
        }
        case 'trunk':
          ctx.fillStyle = C.trunk;
          ctx.fillRect(r.x, r.y, r.w, r.h);
          break;
        case 'canopy': {
          ctx.fillStyle = C.canopy;
          const cx = r.x + r.w / 2, cy = r.y + r.h / 2;
          ctx.beginPath();
          ctx.ellipse(cx, cy, r.w / 2, r.h / 2, 0, 0, Math.PI * 2);
          ctx.ellipse(cx - r.w * 0.22, cy - r.h * 0.12, r.w * 0.3, r.h * 0.42, 0, 0, Math.PI * 2);
          ctx.ellipse(cx + r.w * 0.2, cy - r.h * 0.18, r.w * 0.28, r.h * 0.4, 0, 0, Math.PI * 2);
          ctx.fill();
          break;
        }
      }
    }
    // Окна одним проходом
    if (cam.scale > 0.22) {
      ctx.fillStyle = C.window;
      ctx.beginPath();
      for (const r of windows) {
        for (let c = 0, wx = r.x + 14; wx + 9 < r.x + r.w - 10; c++, wx += 24) {
          for (let row = 0, wy = r.y + 24; wy + 13 < r.y + r.h - 26; row++, wy += 30) {
            if (hash(r.seed * 977 + c * 13.1 + row * 71.7) < 0.22) ctx.rect(wx, wy, 9, 13);
          }
        }
      }
      ctx.fill();
    }
  }

  // Подол: камень вперемешку с брёвнами и строительными лесами
  function drawWall(r) {
    ctx.fillStyle = C.wall;
    ctx.fillRect(r.x, r.y, r.w, r.h);
    ctx.strokeStyle = C.wallLine;
    ctx.lineWidth = 2;
    ctx.beginPath();
    for (let y = r.y + 40, i = 0; y < r.y + r.h; y += 40, i++) {
      ctx.moveTo(r.x, y);
      ctx.lineTo(r.x + r.w, y);
      for (let x = r.x + (i % 2 ? 25 : 0); x < r.x + r.w; x += 50) {
        ctx.moveTo(x, y);
        ctx.lineTo(x, y + 40);
      }
    }
    ctx.stroke();
    // деревянные вставки
    ctx.fillStyle = C.timber;
    for (let y = r.y + 160; y < r.y + r.h - 60; y += 260) ctx.fillRect(r.x, y, r.w, 22);
    // зубцы
    ctx.fillStyle = C.wall;
    for (let x = r.x; x < r.x + r.w; x += 30) ctx.fillRect(x, r.y - 16, 16, 16);
    ctx.fillStyle = C.rim;
    ctx.fillRect(r.x, r.y, r.w, 3);
    // леса со стороны города
    ctx.strokeStyle = C.timber;
    ctx.lineWidth = 4;
    ctx.beginPath();
    const sx = r.x - 40;
    for (let y = r.y + 300; y < 0; y += 110) {
      ctx.moveTo(sx, y); ctx.lineTo(r.x, y);
      ctx.moveTo(sx, y); ctx.lineTo(r.x, y + 110);
    }
    ctx.moveTo(sx, r.y + 300); ctx.lineTo(sx, 0);
    ctx.stroke();
  }

  function drawRings(course, world, t) {
    for (let i = world.rings.length - 1; i >= course.next; i--) {
      const g = world.rings[i];
      const isNext = i === course.next;
      if (isNext) {
        const r = g.r + Math.sin(t * 5) * 3;
        ctx.strokeStyle = 'rgba(246,196,124,0.25)';
        ctx.lineWidth = 16;
        ctx.beginPath(); ctx.arc(g.x, g.y, r, 0, Math.PI * 2); ctx.stroke();
        ctx.strokeStyle = C.ringNext;
        ctx.lineWidth = 6;
        ctx.beginPath(); ctx.arc(g.x, g.y, r, 0, Math.PI * 2); ctx.stroke();
      } else {
        ctx.strokeStyle = `rgba(${C.ringFar},${i < course.next + 3 ? 0.4 : 0.18})`;
        ctx.lineWidth = 4;
        ctx.beginPath(); ctx.arc(g.x, g.y, g.r, 0, Math.PI * 2); ctx.stroke();
      }
    }
  }

  function drawRopes(p, cam) {
    ctx.strokeStyle = C.rope;
    ctx.fillStyle = C.rope;
    ctx.lineWidth = Math.max(2, 1.3 / cam.scale);
    for (const side of ['L', 'R']) {
      const h = p.hooks[side];
      let tx, ty, alpha = 1;
      if (h.state === 'flying') { tx = h.ox + h.dirx * h.travel; ty = h.oy + h.diry * h.travel; }
      else if (h.state === 'attached') { tx = h.tx; ty = h.ty; }
      else if (h.state === 'miss') { tx = h.tx; ty = h.ty; alpha = h.timer / 0.15; }
      else continue;
      ctx.globalAlpha = alpha;
      ctx.beginPath();
      ctx.moveTo(p.x, p.y + 2);
      ctx.lineTo(tx, ty);
      ctx.stroke();
      ctx.beginPath();
      ctx.arc(tx, ty, 4, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.globalAlpha = 1;
  }

  function drawPlayer(p, t) {
    const sp = Math.hypot(p.vx, p.vy);
    // плащ развевается против движения
    let bx = -0.3 * p.facing, by = 0.95;
    if (sp > 60) { bx = -p.vx / sp; by = -p.vy / sp; }
    const len = 14 + Math.min(34, sp * 0.02);
    const flap = Math.sin(t * 18) * 4 * Math.min(1, sp / 600);
    const sx = p.x, sy = p.y - 8;
    const px = -by, py = bx; // перпендикуляр к направлению плаща
    const tx = sx + bx * len + px * flap, ty = sy + by * len + py * flap;
    ctx.fillStyle = C.cloak;
    ctx.beginPath();
    ctx.moveTo(sx - 5, sy - 2);
    ctx.lineTo(sx + 5, sy - 2);
    ctx.lineTo(tx + px * 6, ty + py * 6);
    ctx.lineTo(tx - px * 6, ty - py * 6);
    ctx.closePath();
    ctx.fill();
    // тело
    const lean = Math.max(-0.5, Math.min(0.5, p.vx / 2500));
    ctx.save();
    ctx.translate(p.x, p.y);
    ctx.rotate(lean);
    ctx.fillStyle = C.body;
    ctx.beginPath();
    ctx.roundRect(-5, -13, 10, 21, 4);
    ctx.fill();
    if (p.grounded) {
      ctx.fillRect(-5, 6, 4, 7);
      ctx.fillRect(1, 6, 4, 7);
    } else {
      ctx.fillRect(-5, 5, 4, 6);
      ctx.fillRect(2, 3, 4, 6);
    }
    ctx.fillStyle = C.gear;
    ctx.fillRect(-7, 0, 14, 4);
    ctx.fillStyle = C.skin;
    ctx.beginPath();
    ctx.arc(0, -18, 5, 0, Math.PI * 2);
    ctx.fill();
    ctx.restore();
  }

  function drawParticles(list) {
    for (const q of list) {
      const a = Math.max(0, q.life / q.max);
      if (q.type === 'steam') {
        ctx.fillStyle = `rgba(235,235,245,${0.5 * a})`;
        ctx.beginPath();
        ctx.arc(q.x, q.y, q.size * (1.8 - a), 0, Math.PI * 2);
        ctx.fill();
      } else if (q.type === 'dust') {
        ctx.fillStyle = `rgba(120,108,140,${0.6 * a})`;
        ctx.beginPath();
        ctx.arc(q.x, q.y, q.size * (2 - a), 0, Math.PI * 2);
        ctx.fill();
      } else if (q.type === 'spark') {
        ctx.fillStyle = `rgba(246,196,124,${a})`;
        ctx.fillRect(q.x - 2, q.y - 2, 4, 4);
      }
    }
  }

  // ---------- Поверх мира ----------
  function drawSpeedLines(p) {
    const sp = Math.hypot(p.vx, p.vy);
    if (sp < 1100) return;
    const k = Math.min(1, (sp - 1100) / 1200);
    const dx = p.vx / sp, dy = p.vy / sp;
    ctx.strokeStyle = `rgba(255,255,255,${0.22 * k})`;
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    const n = Math.floor(6 + 14 * k);
    for (let i = 0; i < n; i++) {
      const x = Math.random() * W, y = Math.random() * H;
      const l = (40 + Math.random() * 90) * k;
      ctx.moveTo(x, y);
      ctx.lineTo(x - dx * l, y - dy * l);
    }
    ctx.stroke();
  }

  function drawRingArrow(course, world, cam) {
    const g = world.rings[course.next];
    if (!g) return;
    const [sx, sy] = toScreen(cam, g.x, g.y);
    const m = 46;
    if (sx > m && sx < W - m && sy > m && sy < H - m) return;
    const cx = W / 2, cy = H / 2;
    const ang = Math.atan2(sy - cy, sx - cx);
    const kx = (W / 2 - m) / Math.abs(Math.cos(ang) || 1e-6);
    const ky = (H / 2 - m) / Math.abs(Math.sin(ang) || 1e-6);
    const k = Math.min(kx, ky);
    const ax = cx + Math.cos(ang) * k, ay = cy + Math.sin(ang) * k;
    ctx.save();
    ctx.translate(ax, ay);
    ctx.rotate(ang);
    ctx.fillStyle = C.ringNext;
    ctx.beginPath();
    ctx.moveTo(14, 0);
    ctx.lineTo(-8, -10);
    ctx.lineTo(-8, 10);
    ctx.closePath();
    ctx.fill();
    ctx.restore();
  }

  function draw(s) {
    const { cam, world, player, particles, course, time } = s;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    const hy = H * 0.56 + Math.max(-30, Math.min(H * 0.22, (-cam.y - 450) * cam.scale * 0.12));
    drawSky(hy);
    ridge(cam.x * 0.03, hy, H * 0.26, C.mount1, 1);
    ridge(cam.x * 0.07 + 900, hy + H * 0.02, H * 0.17, C.mount2, 4);
    drawColossi(cam, hy, time);
    drawFog(hy);
    drawMidCity(cam, world.wall.x);

    const shx = (Math.random() - 0.5) * cam.shake, shy = (Math.random() - 0.5) * cam.shake;
    ctx.save();
    ctx.translate(W / 2 + shx, H / 2 + shy);
    ctx.scale(cam.scale, cam.scale);
    ctx.translate(-cam.x, -cam.y);
    const half = W / 2 / cam.scale + 60;
    drawRects(world, cam.x - half, cam.x + half, cam);
    drawRings(course, world, time);
    drawRopes(player, cam);
    drawParticles(particles);
    drawPlayer(player, time);
    ctx.restore();

    drawSpeedLines(player);
    drawRingArrow(course, world, cam);
  }

  return { resize, draw, toWorld, size: () => ({ W, H }) };
}
