// Карта цвета земли для 3D: 2 пикселя на метр. Альфа — вид покрытия: 255 трава, 230 брусчатка, 205 дорога, 180 поле, 155 песок/пепел, 128 вода. Пишется сырыми байтами (deflate).
import fs from 'fs'; import path from 'path'; import { fileURLToPath } from 'url';
const HERE = path.dirname(fileURLToPath(import.meta.url)), ROOT = path.resolve(HERE, '..', '..') + '/'; import zlib from 'zlib';
import { createWorld, SQUARE, distPoly } from '../../hook-and-blade/src/world.js';
import { C } from '../../hook-and-blade/src/config.js';
const w = createWorld();
const base = JSON.parse(fs.readFileSync(HERE + '/../data/frontier.json'));
const reaches = JSON.parse(fs.readFileSync(HERE + '/../data/reaches.json'));
const {W, H} = reaches;
for (const k of ['roads', 'lakes', 'forests']) w[k].push(...base[k], ...reaches[k]);
w.islands.push(...reaches.islands);
const S = 15, PPM = 2, GW = Math.ceil(W / S * PPM), GH = Math.ceil(H / S * PPM), step = S / PPM;
const hex = (c) => [parseInt(c.slice(1, 3), 16), parseInt(c.slice(3, 5), 16), parseInt(c.slice(5, 7), 16)];
const mix = (a, b, t) => a.map((v, i) => v + (b[i] - v) * t);
const G = hex(C.grass), GD = hex(C.grassDark), GL = hex(C.grassLight), DIRT = hex(C.dirt), ROAD = hex(C.road), COB = hex(C.cobble), COBD = hex(C.cobbleDark), FIELD = hex(C.field), FIELDD = hex(C.fieldDark), FG = hex(C.fieldGreen), FGD = hex(C.fieldGreenDark), WATER = hex(C.water), WD = hex(C.waterDeep), SAND = hex(C.sand), ASH = [92, 86, 84], FOREST = [72, 104, 70];
const inR = (x, y, r) => x >= r.x && x <= r.x + (r.w ?? r.h) && y >= r.y && y <= r.y + (r.h ?? r.d);
const hash = (x, y) => { const s = Math.sin(x * 12.9898 + y * 78.233) * 43758.5453; return s - Math.floor(s); };
const buf = Buffer.alloc(GW * GH * 4);
for (let j = 0; j < GH; j++) for (let i = 0; i < GW; i++) {
  const x = (i + 0.5) * step, y = (j + 0.5) * step, o = (j * GW + i) * 4;
  let c = G, a = 255;
  const n = hash(Math.floor(x / 40), Math.floor(y / 40));
  c = mix(G, n < 0.5 ? GD : GL, Math.abs(n - 0.5) * 0.5);
  const fa = w.forestAt(x, y); if (fa > 0) c = mix(c, FOREST, Math.min(1, fa) * 0.7);
  if (w.inRing(x, y)) {
    c = mix(G, DIRT, 0.25);
    for (const f of w.fields) if (inR(x, y, f)) { c = f.green ? mix(FG, FGD, 0.3) : mix(FIELD, FIELDD, 0.3); a = 180; }
    for (const r of [w.lane, w.southRoad].filter(Boolean)) if (Array.isArray(r) ? distPoly(x, y, r) < 30 : inR(x, y, r)) { c = mix(ROAD, DIRT, 0.3); a = 205; }
    for (const st of w.streets) if (x >= st.x && x <= st.x + st.w && y >= st.y && y <= st.y + st.h) { c = mix(COB, COBD, 0.2); a = 230; }
    if (inR(x, y, SQUARE)) { c = mix(COB, COBD, 0.2); a = 230; }
    if (inR(x, y, w.yard)) { c = mix(DIRT, ROAD, 0.4); a = 205; }
  } else {
    for (const r of w.roads) if (distPoly(x, y, r) < 34) { c = mix(ROAD, DIRT, 0.25); a = 205; break; }
    for (const f of w.fields) if (inR(x, y, f)) { c = f.green ? mix(FG, FGD, 0.3) : mix(FIELD, FIELDD, 0.3); a = 180; }
    const dA = Math.hypot(x - 6400, y - 5250); if (dA < 300) { c = mix(c, ASH, Math.min(1, (300 - dA) / 120)); if (dA < 220) a = 155; }
    const dC = Math.hypot(x - 1550, y - 5300); if (dC < 200) c = mix(c, DIRT, 0.35);
  }
  if (w.waterAt(x, y)) { c = w.waterAt(x, y, -30) ? WD : WATER; a = 128; }
  else if (w.waterAt(x, y, 22) && !w.inRing(x, y)) { c = mix(c, SAND, 0.75); a = 155; }
  // Новые районы переходят друг в друга вдоль склонов и берегов.
  const edge = Math.max(x - base.W, y - base.H);
  if (edge > -300) {
    const m = Math.max(0, Math.min(1, (edge + 140 + (n - .5) * 45) / 650));
    const ridge = y + 210 * Math.sin(x / 340) + 80 * Math.cos(x / 122);
    let region;
    if (ridge < 4180) region = [207, 222, 228];
    else if (ridge < 11060) region = [89, 157, 133];
    else if (x + Math.sin(y / 510) * 420 < 7700) region = [137, 162, 99];
    else region = [203, 151, 93];
    if (a === 255) {
      const shade = .98 - fa * .29 + (n - .5) * .09 + .04 * Math.sin(x / 340 + y / 220);
      c = mix(c, region.map(v => v * shade), m);
    } else if (a === 128) {
      c = mix(c, w.waterAt(x,y,-65) ? [31,95,119] : [83,175,177], m);
    } else if (a === 205) {
      c = mix(c, ridge < 4180 ? [135,152,172] : [200,163,112], m * .84);
    }
  }
  buf[o] = c[0]; buf[o + 1] = c[1]; buf[o + 2] = c[2]; buf[o + 3] = a;
}
const out = zlib.deflateSync(buf, { level: 9 });
fs.writeFileSync(ROOT + 'hook-and-blade-3d/data/ground.bin', out);
fs.writeFileSync(ROOT + 'hook-and-blade-3d/data/ground.json', JSON.stringify({ w: GW, h: GH, ppm: PPM, size: buf.length }));
// Для телефонов с небольшим запасом памяти берём один пиксель на метр.
// Покрытие копируется без усреднения, чтобы вода не становилась сушей.
const small = Buffer.alloc(GW * GH);
for (let y = 0; y < GH / 2; y++) for (let x = 0; x < GW / 2; x++) {
  const from = ((y * 2 + 1) * GW + x * 2 + 1) * 4;
  small.writeUInt32LE(buf.readUInt32LE(from), (y * GW / 2 + x) * 4);
}
fs.writeFileSync(ROOT + 'hook-and-blade-3d/data/ground_low.bin', zlib.deflateSync(small, {level:9}));
// Локальное превью без альфа-кодов покрытия.
for (let p = 3; p < buf.length; p += 4) buf[p] = 255;
const png = (w2, h2, rgba) => { const crc = (b) => { let c = ~0; for (const x of b) { c ^= x; for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xEDB88320 & -(c & 1)); } return ~c >>> 0; }; const chunk = (t, d) => { const l = Buffer.alloc(4); l.writeUInt32BE(d.length); const td = Buffer.concat([Buffer.from(t), d]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([l, td, c]); }; const raw = Buffer.alloc((w2 * 4 + 1) * h2); for (let y = 0; y < h2; y++) { raw[y * (w2 * 4 + 1)] = 0; rgba.copy(raw, y * (w2 * 4 + 1) + 1, y * w2 * 4, (y + 1) * w2 * 4); } const ih = Buffer.alloc(13); ih.writeUInt32BE(w2, 0); ih.writeUInt32BE(h2, 4); ih[8] = 8; ih[9] = 6; return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ih), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]); };
fs.writeFileSync(HERE + '/ground_preview.png', png(GW, GH, buf));
console.log(GW, GH, out.length);
