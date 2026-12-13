// Сюжетные задания как в больших городах-песочницах: метка с буквой на карте,
// подошёл — начал, ушёл — задание ждёт. Внутри задания — шаги разных видов,
// кат-сцены в начале и в конце, реплики по рации между делом.
import { stepWalker, faceTo } from './cine.js';

const NEAR_MARK = 70;

export function createMissions(ctx, save) {
  const { MISSIONS, CAST, ACTS, PROLOGUE, world, player, colossi, cine } = ctx;
  const byId = Object.fromEntries(MISSIONS.map((m) => [m.id, m]));
  const st = { done: [], active: null, step: 0, prologue: false, choice: null, ...(save || {}) };
  const uid = Math.random().toString(36).slice(2, 6);
  let R = null;            // состояние текущего шага
  let resetPending = false, started = false;

  // ---------- реплики по рации ----------
  const subsEl = document.createElement('div'); subsEl.id = 'subs'; subsEl.title = 'Нажми — история реплик';
  subsEl.addEventListener('click', () => cine.openLog());
  document.getElementById('root').appendChild(subsEl);
  const subQ = []; let subT = 0;
  function sub(line) {
    const m = String(line).match(/^([a-z0-9_]+):\s*(.+)$/);
    subQ.push(m && CAST[m[1]] ? { key: m[1], who: CAST[m[1]], text: m[2] } : { key: null, who: null, text: line });
  }
  function tickSubs(dt) {
    if (subT > 0 && (subT -= dt) <= 0) subsEl.classList.remove('show');
    if (subT <= 0 && subQ.length && !cine.active) {
      const s = subQ.shift();
      subsEl.innerHTML = '';
      if (s.who) { const b = document.createElement('b'); b.textContent = s.who.name + ': '; b.style.color = s.who.col || '#ffe08a'; subsEl.appendChild(b); }
      subsEl.appendChild(document.createTextNode(s.text));
      subsEl.classList.add('show'); subT = 2.4 + s.text.length * 0.05;
      cine.note(s.key, s.text, !s.who);
    }
  }

  // ---------- выбор в финале ----------
  const chEl = document.createElement('div'); chEl.id = 'choice'; chEl.hidden = true;
  document.getElementById('root').appendChild(chEl);

  const mission = () => st.active && byId[st.active];
  const stepDef = () => { const m = mission(); return m && m.steps[st.step]; };
  const tagBase = () => `m:${uid}:${st.active}:${st.step}`;
  const night = () => ctx.isNight();
  const available = () => MISSIONS.filter((m) => !st.done.includes(m.id) && m.id !== st.active && (m.need || []).every((n) => st.done.includes(n)) && (!m.auto || st.prologue));

  // ---------- шаги ----------
  function place(s) {
    for (const [who, x, y, z] of s.place || []) { const n = cine.keep(who); n.x = x; n.y = y; n.z = z || 0; n.goal = null; }
  }
  function begin() {
    const s = stepDef();
    if (!s) return;
    R = { t: 0, done: false };
    place(s);
    for (const l of s.say || []) sub(l);
    if (s.hint) ctx.toast(s.hint, 3.2);
    switch (s.t) {
      case 'hits': R.base = ctx.stats.dummyHits || 0; break;
      case 'rings': R.i = 0; break;
      case 'kill': case 'boss':
        R.seen = false;
        s.spawn.forEach(([kind, x, y, o], i) => ctx.spawnCol({ kind, x, y, tag: tagBase() + (s.t === 'boss' ? ':boss' : '') + ':' + i, hunt: true, ...(o || {}) }));
        break;
      case 'items': R.got = new Set(); hunters(s); break;
      case 'go': case 'carry': hunters(s); break;
      case 'follow': { const n = cine.keep(s.who); n.x = s.path[0][0]; n.y = s.path[0][1]; n.z = s.z || 0; R.n = n; R.i = 1; R.lines = new Set(); R.nagT = 0; break; }
      case 'escort': { const n = cine.keep(s.who); n.x = s.from[0]; n.y = s.from[1]; n.z = 0; R.n = n; R.nagT = 0; break; }
      case 'survive': R.waves = (s.waves || []).map((w) => ({ w, on: false })); break;
      case 'scene': cine.play(s.s, () => { R.done = true; }); break;
      case 'choice': showChoice(s); break;
    }
  }
  // Колоссы, которые идут за тобой по дороге (их не обязательно валить)
  function hunters(s) { (s.spawn || []).forEach(([kind, x, y, o], i) => ctx.spawnCol({ kind, x, y, tag: tagBase() + ':h' + i, hunt: true, ...(o || {}) })); }
  function aliveTagged(prefix) { return colossi.filter((c) => c.tag && c.tag.startsWith(prefix) && c.alive && c.state !== 'dying'); }
  function dispose(hard) {
    const s = stepDef();
    if (!s) return;
    if (hard) ctx.despawn(`m:${uid}:${st.active}:`);
    else for (const c of colossi) if (c.tag && c.tag.startsWith(tagBase())) c.hunt = false;
    world.hunted = false;
    R = null;
  }
  function tick(dt) {
    const s = stepDef(), p = player;
    if (!s || !R || R.done && s.t !== 'scene' && s.t !== 'choice') return !!(R && R.done);
    R.t += dt;
    const near = (x, y, r) => Math.hypot(p.x - x, p.y - y) < r;
    switch (s.t) {
      case 'go': case 'carry':
        if (s.t === 'carry') hunt();
        return near(s.x, s.y, s.r || 110) && (s.z == null || p.z >= s.z - 6) && (!s.night || night()) && p.mode !== 'dead';
      case 'talk': return R.done;
      case 'hits': return (ctx.stats.dummyHits || 0) - R.base >= s.n;
      case 'roof': return R.done;
      case 'night': return night();
      case 'rings': {
        const g = s.pts[R.i];
        if (Math.hypot(p.x - g[0], p.y - g[1]) < 75 && Math.abs(p.z - g[2]) < 80) {
          R.i++; ctx.sound('pickup'); if (R.i === 1) R.t = 0;
          if (R.i >= s.pts.length) return true;
        }
        if (s.time && R.i > 0 && R.t > s.time) { R.i = 0; ctx.toast('Не успел. Ещё раз — с первого кольца', 2.4); }
        return false;
      }
      case 'kill': case 'boss': {
        const n = aliveTagged(tagBase()).length;
        if (n) R.seen = true;
        if (!R.seen && R.t > 6) R.seen = true; // гость: Колоссы так и не пришли — не держим
        return R.seen && n === 0;
      }
      case 'items': return R.got.size >= s.pts.length;
      case 'use': return R.done;
      case 'scene': case 'choice': return R.done;
      case 'follow': {
        const n = R.n, d = Math.hypot(p.x - n.x, p.y - n.y);
        if (d < (s.near || 280)) {
          if (!n.goal) { const g = s.path[R.i]; n.goal = { x: g[0], y: g[1], speed: s.speed || 70 }; }
          if (stepWalker(n, dt)) {
            for (const [i, l] of s.lines || []) if (i === R.i && !R.lines.has(i + l)) { R.lines.add(i + l); sub(l); }
            R.i++;
            if (R.i >= s.path.length) return true;
          }
        } else {
          n.walkT = 0; faceTo(n, p.x - n.x, p.y - n.y);
          if ((R.nagT -= dt) <= 0 && d > (s.near || 280) + 120) { R.nagT = 9; sub(s.wait || `${s.who}: Не отставай.`); }
        }
        return false;
      }
      case 'escort': {
        const n = R.n, d = Math.hypot(p.x - n.x, p.y - n.y);
        if (d > 70 && d < 650) { n.goal = { x: p.x - (p.x - n.x) / d * 50, y: p.y - (p.y - n.y) / d * 50, speed: Math.min(170, 90 + d * 0.25) }; stepWalker(n, dt); }
        else { n.goal = null; n.walkT = 0; faceTo(n, p.x - n.x, p.y - n.y); if (d >= 650 && (R.nagT -= dt) <= 0) { R.nagT = 8; sub(s.wait || `${s.who}: Подожди!`); } }
        return Math.hypot(n.x - s.to[0], n.y - s.to[1]) < (s.to[2] || 120);
      }
      case 'survive': {
        if (near(s.x, s.y, (s.r || 300) * 1.5)) R.left = (R.left || 0) + dt; else R.t -= dt;
        for (const w of R.waves) if (!w.on && (R.left || 0) >= w.w[0]) { w.on = true; ctx.spawnCol({ kind: w.w[1], x: w.w[2], y: w.w[3], tag: tagBase() + ':w' + R.waves.indexOf(w), hunt: true }); }
        return (R.left || 0) >= s.time;
      }
    }
    return false;
  }
  // Сердце в руках: все Колоссы вокруг идут на тебя
  function hunt() {
    world.hunted = true;
    for (const c of colossi) if (c.alive && c.state !== 'dying' && Math.hypot(c.x - player.x, c.y - player.y) < 2600) {
      c.rage = Math.max(c.rage, 1.2);
      if (c.state === 'wander') { c.wx = player.x; c.wy = player.y; }
    }
  }

  // ---------- задание целиком ----------
  function start(m) {
    st.active = m.id; st.step = 0; R = null;
    const intro = [{ op: 'title', a: m.title, b: ACTS[m.act] || '' }, ...ctx.parse(m.intro || '')];
    cine.play(intro, () => begin());
    ctx.save();
  }
  function next() {
    dispose(false);
    st.step++;
    const m = mission();
    if (st.step < m.steps.length) { begin(); const c = current(); if (c) { ctx.toast(c.text, 2.6); ctx.sound('pickup'); } ctx.save(); return; }
    // финал задания
    cine.play(m.outro || '', () => {
      st.done.push(m.id); st.active = null; st.step = 0;
      releaseActors(m);
      ctx.reward(m);
      const fresh = available().filter((q) => (q.need || []).includes(m.id));
      if (fresh.length) setTimeout(() => ctx.toast('Новые метки на карте: ' + fresh.map((q) => `«${q.title}»`).join(', '), 3.6), 3600);
      ctx.save();
    });
  }
  function releaseActors(m) {
    const ids = new Set();
    for (const s of m.steps) { if (s.who) ids.add(s.who); for (const pl of s.place || []) ids.add(pl[0]); }
    for (const id of ids) cine.release(id);
  }
  function abandon() {
    const m = mission();
    if (!m) return;
    dispose(true); releaseActors(m);
    st.active = null; st.step = 0; subQ.length = 0;
    ctx.toast(`«${m.title}» отложено. Метка ждёт на карте`, 2.6); ctx.save();
  }
  function current() {
    const m = mission(), s = stepDef();
    if (!m || !s) return null;
    let text = s.text || '';
    if (R) {
      if (s.t === 'hits') text += ` (${Math.min(s.n, (ctx.stats.dummyHits || 0) - R.base)}/${s.n})`;
      if (s.t === 'rings') text += ` (${R.i}/${s.pts.length})` + (s.time && R.i > 0 ? ` · ${Math.max(0, Math.ceil(s.time - R.t))} с` : '');
      if (s.t === 'items') text += ` (${R.got.size}/${s.pts.length})`;
      if (s.t === 'kill') { const n = aliveTagged(tagBase()).length; if (s.spawn.length > 1) text += ` (${s.spawn.length - n}/${s.spawn.length})`; }
      if (s.t === 'survive') text += ` · ${Math.max(0, Math.ceil(s.time - (R.left || 0)))} с`;
      if ((s.t === 'go' && s.night || s.t === 'night') && !night()) text += ' — дождись ночи';
    }
    return { title: m.title, text };
  }

  // ---------- выбор ----------
  function showChoice(s) {
    chEl.innerHTML = `<p></p>`; chEl.querySelector('p').textContent = s.text;
    for (const o of s.options) {
      const b = document.createElement('button'); b.className = 'bigBtn';
      b.innerHTML = `<b></b><span></span>`; b.querySelector('b').textContent = o.label; b.querySelector('span').textContent = o.about || '';
      b.addEventListener('click', () => { chEl.hidden = true; st.choice = o.id; ctx.save(); cine.play(o.scene, () => { R.done = true; }); });
      chEl.appendChild(b);
    }
    chEl.hidden = false;
  }

  // ---------- что можно сделать рядом ----------
  function action() {
    const p = player;
    if (cine.active || p.mode === 'dead') return null;
    const s = stepDef();
    if (s && R) {
      if (s.t === 'use' && !R.done && Math.hypot(p.x - s.x, p.y - s.y) < (s.rr || 60) && (s.z == null || p.z >= s.z - 8)) return { kind: 'm-use', label: s.label || 'Осмотреть' };
      if (s.t === 'items') for (let i = 0; i < s.pts.length; i++) if (!R.got.has(i) && p.z < 30 && Math.hypot(p.x - s.pts[i][0], p.y - s.pts[i][1]) < 55) return { kind: 'm-item', i, label: 'Подобрать' };
      if ((s.t === 'night' || (s.t === 'go' && s.night && Math.hypot(p.x - s.x, p.y - s.y) < 400)) && !night() && p.mode === 'ground' && p.z < 10) return { kind: 'm-wait', label: 'Ждать ночи' };
      return null;
    }
    if (st.active || p.mode !== 'ground' || p.z > 10) return null;
    for (const m of available()) if (Math.hypot(p.x - m.at[0], p.y - m.at[1]) < NEAR_MARK) {
      if (m.night && !night()) return { kind: 'm-wait', label: 'Ждать ночи', m };
      return { kind: 'm-start', m, label: 'Начать' };
    }
    return null;
  }
  function doAction(a) {
    if (a.kind === 'm-start') start(a.m);
    else if (a.kind === 'm-wait') { if (ctx.waitNight()) ctx.toast('Ты сел ждать. Стемнело.', 2.2); }
    else if (a.kind === 'm-item') {
      const s = stepDef(); R.got.add(a.i); ctx.sound('chest');
      ctx.toast(`${s.pts[a.i][2] || 'Находка'} (${R.got.size}/${s.pts.length})`, 2);
      if (s.found && s.found[a.i]) sub(s.found[a.i]);
    } else if (a.kind === 'm-use') {
      const s = stepDef(); ctx.sound('talk');
      if (s.scene) cine.play(s.scene, () => { if (R) R.done = true; }); else R.done = true;
    }
  }
  // разговор с жителем: если шаг ждёт именно его
  function talk(n) {
    const s = stepDef();
    if (!s || !R || s.t !== 'talk' || R.done) return false;
    const c = CAST[s.who];
    if (!c || (n.name !== c.npc && n.aid !== s.who)) return false;
    cine.play(s.scene || '', () => { if (R) R.done = true; });
    return true;
  }
  function event(name) {
    const s = stepDef();
    if (name === 'roof' && s && s.t === 'roof' && R) R.done = true;
    if (name === 'dead' && s && R && st.active && !['scene', 'choice', 'talk'].includes(s.t)) {
      dispose(true); resetPending = true;
    }
  }

  // ---------- кадр ----------
  function update(dt) {
    tickSubs(dt);
    if (!started) {
      started = true;
      if (!st.prologue) { cine.play(PROLOGUE, () => { st.prologue = true; const m1 = MISSIONS.find((m) => m.auto); if (m1 && !st.done.includes(m1.id)) start(m1); else ctx.save(); }); return; }
      if (st.active && byId[st.active]) begin(); else st.active = null;
    }
    if (cine.active) return;
    if (resetPending && player.mode !== 'dead') { resetPending = false; begin(); ctx.toast('Ещё раз: ' + (current() || {}).text, 2.6); }
    if (!st.active || !R || resetPending) return;
    if (tick(dt)) next();
  }

  // ---------- метки ----------
  function markers() {
    return available().map((m) => { const c = CAST[m.giver] || {}; return { x: m.at[0], y: m.at[1], letter: (c.letter || c.name || '?')[0], col: c.col || '#ffe08a', title: m.title, night: !!m.night, who: c.name }; });
  }
  function targets() {
    const s = stepDef();
    if (!s || !R || cine.active) return [];
    switch (s.t) {
      case 'go': case 'carry': case 'use': return [{ x: s.x, y: s.y }];
      case 'survive': return [{ x: s.x, y: s.y }];
      case 'talk': { const c = CAST[s.who], n = world.npcs.find((q) => q.aid === s.who || (c && q.name === c.npc)); return n ? [n] : []; }
      case 'hits': return world.dummies.slice(1, 2);
      case 'rings': return s.pts[R.i] ? [{ x: s.pts[R.i][0], y: s.pts[R.i][1] }] : [];
      case 'kill': case 'boss': return aliveTagged(tagBase());
      case 'items': return s.pts.filter((_, i) => !R.got.has(i)).map(([x, y]) => ({ x, y }));
      case 'follow': case 'escort': return [R.n, ...(s.t === 'escort' ? [{ x: s.to[0], y: s.to[1] }] : [])];
    }
    return [];
  }
  // что рисовать в самом мире
  function worldMarks() {
    const out = [], s = stepDef();
    if (!st.active) for (const m of markers()) out.push({ kind: 'start', ...m });
    if (s && R && !cine.active) {
      if (s.t === 'go' || s.t === 'carry') out.push({ kind: 'goal', x: s.x, y: s.y, r: Math.min(s.r || 110, 140), z: s.z || 0 });
      if (s.t === 'use' && !R.done) out.push({ kind: 'goal', x: s.x, y: s.y, r: 40, z: s.z || 0 });
      if (s.t === 'survive') out.push({ kind: 'area', x: s.x, y: s.y, r: s.r || 300 });
      if (s.t === 'escort') out.push({ kind: 'goal', x: s.to[0], y: s.to[1], r: s.to[2] || 120, z: 0 });
      if (s.t === 'items') s.pts.forEach(([x, y], i) => { if (!R.got.has(i)) out.push({ kind: 'item', x, y }); });
      if (s.t === 'rings') s.pts.forEach(([x, y, z], i) => { if (i >= R.i && i < R.i + 3) out.push({ kind: 'ring', x, y, z, next: i === R.i }); });
    }
    return out;
  }
  function boss() { return colossi.find((c) => c.tag && c.tag.includes(':boss') && c.alive && c.state !== 'dying'); }

  return {
    st, update, action, doAction, talk, event, current, abandon, markers, targets, worldMarks, boss, sub,
    get active() { return !!st.active; },
    get busy() { return cine.active || !chEl.hidden; },
    serialize: () => ({ done: st.done, active: st.active, step: st.step, prologue: st.prologue, choice: st.choice }),
  };
}
