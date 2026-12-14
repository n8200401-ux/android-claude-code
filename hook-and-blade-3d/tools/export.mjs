import fs from 'fs'; import path from 'path'; import { fileURLToPath } from 'url';
const HERE = path.dirname(fileURLToPath(import.meta.url)), ROOT = path.resolve(HERE, '..', '..') + '/';
const SRC = ROOT + 'hook-and-blade/src/';
const { createWorld, RING, W, H, GATES, RIVER, GATE_Z0, TOWER_H } = await import(SRC + 'world.js');
const story = await import(SRC + 'story.js');
const col = await import(SRC + 'colossus.js');
const w = createWorld();
const r1 = (v) => (typeof v === 'number' ? Math.round(v * 10) / 10 : v);
const clean = (o, keys) => { const r = {}; for (const k of keys) if (o[k] !== undefined) r[k] = typeof o[k] === 'number' ? r1(o[k]) : o[k]; return r; };
const solids = [...new Set(w.solidsG.query(-100, -100, W + 100, H + 100))].map((s) => clean(s, ['t', 'kind', 'x', 'y', 'w', 'd', 'r', 'h', 'topR', 'z0']));
const skip = new Set(['fern', 'flowers', 'mushroom', 'reeds']);
const things = w.things.filter((o) => !skip.has(o.kind)).map((o) => {
  const r = clean(o, ['kind', 'x', 'y', 'w', 'd', 'h', 'r', 'cr', 'type', 'autumn', 'v', 'moss', 'a', 'l', 'c', 'c2', 'z', 's', 'flip', 'x0', 'wy', 'wx', 'y0', 'gx', 'gy', 'face', 'eL', 'eR', 'name', 'seed']);
  if (o.pads) r.pads = o.pads.map((p) => clean(p, ['x', 'y', 'z', 'r']));
  if (o.kind === 'chest' && o.c) { r.id = o.c.id; r.z = r1(o.c.z || 0); }
  return r;
});
const small = w.things.filter((o) => skip.has(o.kind)).map((o) => [o.kind[0], r1(o.x), r1(o.y)]);
const out = {
  W, H, RING, GATES, RIVER, GATE_Z0, TOWER_H,
  solids, things, small,
  anchors: w.anchors.map((a) => [r1(a.x), r1(a.y), r1(a.h), a.kind]),
  npcs: w.npcs.map((n) => clean(n, ['name', 'x', 'y', 'z', 'lines', 'look', 'patrol', 'scarecrow'])),
  river: w.river, lakes: w.lakes, islands: w.islands, bridges: w.bridges, pier: w.pier, roads: w.roads, streets: w.streets, yard: w.yard,
  fields: w.fields, tavern: { door: w.tavern.door, b: clean(w.tavern.b, ['x', 'y', 'w', 'd', 'h']) }, havens: w.havens, sites: w.sites, camp: w.camp,
  safeZones: w.safeZones.map((z) => clean(z, ['x', 'y', 'r', 'name'])), forests: w.forests, dummies: w.dummies.map((d) => clean(d, ['x', 'y'])), zones: w.colossusZones, start: w.start, safePoints: w.safePoints, pumps: w.pumps,
  lights: w.lights.map((l) => clean(l, ['x', 'y', 'z', 'r', 'fire', 'window'])),
  chests: w.chests.map((c) => clean(c, ['id', 'x', 'y', 'z'])), berries: w.berries.map((b) => clean(b, ['x', 'y'])),
};
fs.writeFileSync(ROOT + 'hook-and-blade-3d/data/world.json', JSON.stringify(out));
fs.writeFileSync(ROOT + 'hook-and-blade-3d/data/story.json', JSON.stringify({ CAST: story.CAST, ACTS: story.ACTS, PROLOGUE: story.PROLOGUE, MISSIONS: story.MISSIONS }));
fs.writeFileSync(ROOT + 'hook-and-blade-3d/data/colossi.json', JSON.stringify({ KINDS: col.KINDS }));
console.log('ok', fs.statSync(ROOT + 'hook-and-blade-3d/data/world.json').size, Object.keys(col.KINDS).join(','));
