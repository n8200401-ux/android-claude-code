// Интерфейс поверх холста: здоровье, пар и запасные баллоны, осколки, задание, время суток, миникарта
// с туманом разведки, большая карта, настройки, кузнец, герой (навыки), трактир, игра вдвоём, экран гибели.
import { C } from './config.js';
import { RING, RIVER, SQUARE, W, H } from './world.js';
import { UPM, WEAPONS, WEAPON, SKILLS, xpNeed, weaponUpCost, recompute } from './gear.js';

const KEY = 'hook-and-blade.settings.v2';
export const DEFAULTS = { quality: 'med', fps: 60, shadows: true, light: true, fx: true, btn: 'm', left: false, showFps: false, volume: 0.6, name: '', depth: true };

export function loadSettings() { try { return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(KEY) || '{}') }; } catch (_) { return { ...DEFAULTS }; } }
export function saveSettings(s) { try { localStorage.setItem(KEY, JSON.stringify(s)); } catch (_) {} }
export function seen(flag) { try { return localStorage.getItem('hook-and-blade.' + flag) === '1'; } catch (_) { return false; } }
export function markSeen(flag) { try { localStorage.setItem('hook-and-blade.' + flag, '1'); } catch (_) {} }

export function qualityParams(s) {
  const dpr = window.devicePixelRatio || 1;
  return {
    scale: s.quality === 'low' ? Math.min(dpr, 1) * 0.75 : s.quality === 'med' ? Math.min(dpr, 1.5) : Math.min(dpr, 2.5),
    maxParticles: s.quality === 'low' ? 60 : s.quality === 'med' ? 180 : 400,
    shadows: s.shadows, light: s.light, fx: s.fx,
  };
}

const FOG = 100, FW = Math.ceil(W / FOG), FH = Math.ceil(H / FOG);

export function createUI(world, settings, hooks) {
  const $ = (id) => document.getElementById(id);
  const hpFill = $('hpFill'), hpText = $('hpText'), sparesEl = $('spares'), steamFill = $('steamFill'), steamBar = $('steamBar'), toastEl = $('toast'), fpsEl = $('fps');
  const panel = $('settings'), mini = $('minimap');
  const modals = [panel, $('mapView'), $('smith'), $('netPanel'), $('heroPanel'), $('tavern')];
  const anyOpen = () => modals.some((m) => !m.hidden);
  const open = (m) => { m.hidden = false; hooks.pause(true); };
  const close = (m) => { m.hidden = true; if (!anyOpen()) hooks.pause(false); };
  for (const m of modals) {
    m.addEventListener('click', (e) => { if (e.target === m) close(m); });
    m.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', () => close(m)));
  }

  // ---------- настройки ----------
  function apply() {
    document.body.classList.toggle('lefty', settings.left);
    document.body.dataset.btn = settings.btn;
    fpsEl.hidden = !settings.showFps;
    panel.querySelectorAll('[data-opt]').forEach((g) => {
      const k = g.dataset.opt;
      g.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String(String(settings[k]) === b.dataset.v)));
    });
    panel.querySelectorAll('input[type=checkbox]').forEach((c) => { c.checked = !!settings[c.name]; });
    panel.querySelector('input[name=volume]').value = settings.volume;
  }
  panel.querySelectorAll('[data-opt] button').forEach((b) => b.addEventListener('click', () => {
    const k = b.parentElement.dataset.opt, v = b.dataset.v;
    settings[k] = typeof DEFAULTS[k] === 'number' ? Number(v) : v;
    if (k === 'quality') { settings.shadows = v !== 'low'; settings.light = v !== 'low'; settings.fx = true; }
    saveSettings(settings); apply(); hooks.settings();
  }));
  panel.querySelectorAll('input[type=checkbox]').forEach((c) => c.addEventListener('change', () => { settings[c.name] = c.checked; saveSettings(settings); apply(); hooks.settings(); }));
  const vol = panel.querySelector('input[name=volume]');
  vol.addEventListener('input', () => { settings.volume = Number(vol.value); saveSettings(settings); hooks.settings(); });
  $('gearBtn').addEventListener('click', () => open(panel));
  $('resetBtn').addEventListener('click', () => { if (confirm('Начать заново? Задания, осколки и карта сбросятся.')) hooks.reset(); });
  window.addEventListener('keydown', (e) => {
    if (e.target && e.target.tagName === 'INPUT') return;
    if (e.code === 'Escape') { const m = modals.find((q) => !q.hidden); if (m) close(m); else open(panel); }
    if (e.code === 'KeyM') { const mv = $('mapView'); if (mv.hidden) { open(mv); drawBigMap(); } else close(mv); }
  });
  // «Во весь экран» сразу поворачивает в горизонталь (где браузер это разрешает — Android Chrome и др.)
  $('fsBtn').addEventListener('click', () => {
    const d = document, el = d.documentElement, so = screen.orientation;
    const fsEl = d.fullscreenElement || d.webkitFullscreenElement;
    if (fsEl) {
      try { if (so && so.unlock) so.unlock(); } catch (_) {}
      (d.exitFullscreen || d.webkitExitFullscreen || (() => {})).call(d);
      return;
    }
    const req = el.requestFullscreen || el.webkitRequestFullscreen;
    const lock = () => {
      if (so && so.lock) return so.lock('landscape').catch(() => hintTurn());
      hintTurn();
    };
    if (!req) { hintTurn(); return; }
    try {
      const r = req.call(el, { navigationUI: 'hide' });
      if (r && r.then) r.then(lock, () => hintTurn()); else setTimeout(lock, 150);
    } catch (_) { hintTurn(); }
  });
  function hintTurn() {
    if (innerHeight > innerWidth) { toastEl.textContent = 'Поверни телефон горизонтально'; toastEl.classList.add('show'); toastT = 2.4; }
  }
  apply();

  // ---------- карта: подложка, туман, большая карта ----------
  const S = 20, base = document.createElement('canvas');
  base.width = W / S; base.height = H / S;
  {
    const g = base.getContext('2d');
    g.scale(1 / S, 1 / S);
    g.fillStyle = C.grass; g.fillRect(0, 0, W, H);
    g.fillStyle = C.pineDark;
    for (const t of world.things) if (t.kind === 'tree' && !world.inRing(t.x, t.y)) { g.beginPath(); g.arc(t.x, t.y, 34, 0, 7); g.fill(); }
    g.fillStyle = '#2b5036';
    for (const t of world.things) if (t.kind === 'giant') { g.beginPath(); g.arc(t.x, t.y, 130, 0, 7); g.fill(); }
    g.fillStyle = '#3f6e4a';
    for (const t of world.things) if (t.kind === 'giant') { g.beginPath(); g.arc(t.x - 20, t.y - 25, 70, 0, 7); g.fill(); }
    g.fillStyle = C.rockDark;
    for (const t of world.things) if (t.kind === 'rock') { g.beginPath(); g.arc(t.x, t.y, t.r, 0, 7); g.fill(); }
    const path = (pts, w, c) => { g.beginPath(); pts.forEach((p, i) => (i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1]))); g.lineWidth = w; g.strokeStyle = c; g.lineJoin = 'round'; g.stroke(); };
    for (const r of world.roads) path(r, 60, C.road);
    g.fillStyle = C.dirt; g.fillRect(RING.x0, RING.y0, RING.x1 - RING.x0, RIVER.y - RING.y0);
    g.fillStyle = C.field; for (const f of world.fields) g.fillRect(f.x, f.y, f.w, f.h);
    g.fillStyle = C.cobble; for (const s of world.streets) g.fillRect(s.x, s.y, s.w, s.h);
    g.fillRect(SQUARE.x, SQUARE.y, SQUARE.w, SQUARE.h);
    g.fillStyle = C.water; for (const l of world.lakes) { g.beginPath(); g.ellipse(l.x, l.y, l.rx, l.ry, 0, 0, 7); g.fill(); }
    path(world.river, RIVER.hw * 2, C.water);
    g.fillStyle = C.grass; for (const i of world.islands) { g.beginPath(); g.arc(i.x, i.y, i.r, 0, 7); g.fill(); }
    for (const t of world.things) if (t.kind === 'house' || t.kind === 'church' || t.kind === 'barracks' || t.kind === 'cottage' || t.kind === 'crypt' || t.kind === 'ruin') { g.fillStyle = t.kind === 'house' || t.kind === 'cottage' ? '#b8613f' : '#5d6579'; g.fillRect(t.x, t.y, t.w, t.d); }
    g.strokeStyle = C.stoneDark; g.lineWidth = RING.t * 1.4; g.strokeRect(RING.x0 + RING.t / 2, RING.y0 + RING.t / 2, RING.x1 - RING.x0 - RING.t, RING.y1 - RING.y0 - RING.t);
    g.fillStyle = C.stoneLight; for (const t of world.things) if (t.kind === 'tower' || t.kind === 'watchtower' || t.kind === 'pillar') { g.beginPath(); g.arc(t.x, t.y, 60, 0, 7); g.fill(); }
  }
  const fog = document.createElement('canvas'); fog.width = FW; fog.height = FH;
  const fg = fog.getContext('2d');
  const explored = new Uint8Array(FW * FH);
  fg.fillStyle = 'rgb(38,32,50)'; fg.fillRect(0, 0, FW, FH);
  function reveal(x, y, r) {
    const c0 = Math.max(0, Math.floor((x - r) / FOG)), c1 = Math.min(FW - 1, Math.floor((x + r) / FOG));
    const r0 = Math.max(0, Math.floor((y - r) / FOG)), r1 = Math.min(FH - 1, Math.floor((y + r) / FOG));
    let n = 0;
    for (let j = r0; j <= r1; j++) for (let i = c0; i <= c1; i++) {
      const k = j * FW + i;
      if (explored[k] || Math.hypot((i + 0.5) * FOG - x, (j + 0.5) * FOG - y) > r) continue;
      explored[k] = 1; fg.clearRect(i, j, 1, 1); n++;
    }
    return n;
  }
  function loadExplored(str) {
    if (!str) return;
    try { const bin = atob(str); for (let k = 0; k < explored.length; k++) if (bin.charCodeAt(k >> 3) & (1 << (k & 7))) { explored[k] = 1; fg.clearRect(k % FW, Math.floor(k / FW), 1, 1); } } catch (_) {}
  }
  function saveExplored() {
    const bytes = new Uint8Array(Math.ceil(explored.length / 8));
    for (let k = 0; k < explored.length; k++) if (explored[k]) bytes[k >> 3] |= 1 << (k & 7);
    let s = ''; for (const b of bytes) s += String.fromCharCode(b);
    return btoa(s);
  }
  const exploredPct = () => Math.round((explored.reduce((a, b) => a + b, 0) / explored.length) * 100);

  const MW = 240, MH = 150, VIEW = 1800;
  mini.width = MW; mini.height = MH;
  const mg = mini.getContext('2d');
  mini.addEventListener('click', () => { open($('mapView')); drawBigMap(); });
  let state = {};

  function marker(g, x, y, color, r, ring) {
    g.fillStyle = color; g.strokeStyle = '#fffaf0'; g.lineWidth = ring || 1.5;
    g.beginPath(); g.arc(x, y, r, 0, 7); g.fill(); g.stroke();
  }
  function drawMini() {
    const { p, friend, target, colossi } = state;
    const sx = p.x - VIEW / 2, sy = p.y - (VIEW * MH / MW) / 2, k = MW / VIEW;
    mg.fillStyle = '#262032'; mg.fillRect(0, 0, MW, MH);
    mg.imageSmoothingEnabled = true;
    mg.drawImage(base, sx / S, sy / S, VIEW / S, VIEW * MH / MW / S, 0, 0, MW, MH);
    mg.drawImage(fog, sx / FOG, sy / FOG, VIEW / FOG, VIEW * MH / MW / FOG, 0, 0, MW, MH);
    for (const c of colossi || []) if (c.alive && explored[Math.floor(c.y / FOG) * FW + Math.floor(c.x / FOG)] && Math.hypot(c.x - p.x, c.y - p.y) < 900) marker(mg, (c.x - sx) * k, (c.y - sy) * k, C.core, 4);
    if (target) {
      let tx = (target.x - sx) * k, ty = (target.y - sy) * k;
      const inside = tx > 6 && tx < MW - 6 && ty > 6 && ty < MH - 6;
      tx = Math.max(6, Math.min(MW - 6, tx)); ty = Math.max(6, Math.min(MH - 6, ty));
      mg.fillStyle = '#ffe08a'; mg.strokeStyle = C.outline; mg.lineWidth = 1.5;
      mg.beginPath(); mg.moveTo(tx, ty - 6); mg.lineTo(tx + 5, ty); mg.lineTo(tx, ty + 6); mg.lineTo(tx - 5, ty); mg.closePath(); mg.fill(); mg.stroke();
      if (!inside) { mg.globalAlpha = 0.5; mg.beginPath(); mg.arc(tx, ty, 9, 0, 7); mg.stroke(); mg.globalAlpha = 1; }
    }
    if (friend) marker(mg, (friend.x - sx) * k, (friend.y - sy) * k, '#3d5878', 4);
    marker(mg, MW / 2, MH / 2, '#c8322b', 4.5, 2);
  }
  function drawBigMap() {
    const cv = $('bigmap'), box = cv.parentElement.getBoundingClientRect();
    const k = Math.min((box.width - 8) / W, (box.height - 8) / H), dpr = Math.min(2, window.devicePixelRatio || 1);
    cv.style.width = W * k + 'px'; cv.style.height = H * k + 'px';
    cv.width = Math.round(W * k * dpr); cv.height = Math.round(H * k * dpr);
    const g = cv.getContext('2d');
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.imageSmoothingEnabled = true;
    g.drawImage(base, 0, 0, W * k, H * k);
    g.drawImage(fog, 0, 0, W * k, H * k);
    g.font = '700 11px system-ui, sans-serif'; g.textAlign = 'center';
    for (const s of world.sites) if (explored[Math.floor(s.y / FOG) * FW + Math.floor(s.x / FOG)]) {
      g.fillStyle = 'rgba(42,34,54,.75)'; const w = g.measureText(s.name).width + 8;
      g.fillRect(s.x * k - w / 2, s.y * k - 22, w, 15); g.fillStyle = '#fffaf0'; g.fillText(s.name, s.x * k, s.y * k - 11);
    }
    for (const c of world.chests) if (c.opened) { g.fillStyle = '#ffe08a'; g.fillRect(c.x * k - 2, c.y * k - 2, 4, 4); }
    const { p, friend, target } = state;
    if (target) { g.fillStyle = '#ffe08a'; g.strokeStyle = C.outline; g.lineWidth = 1.5; const tx = target.x * k, ty = target.y * k; g.beginPath(); g.moveTo(tx, ty - 7); g.lineTo(tx + 6, ty); g.lineTo(tx, ty + 7); g.lineTo(tx - 6, ty); g.closePath(); g.fill(); g.stroke(); }
    if (friend) marker(g, friend.x * k, friend.y * k, '#3d5878', 5);
    marker(g, p.x * k, p.y * k, '#c8322b', 5.5, 2);
    $('mapInfo').textContent = `Разведано: ${exploredPct()}% · Тайников: ${world.chests.filter((c) => c.opened).length}/${world.chests.length}`;
  }

  // ---------- кузнец ----------
  const btn = (title, text, price, ok, onClick, on) => {
    const b = document.createElement('button');
    b.className = 'upg' + (on ? ' on' : ''); b.disabled = !ok;
    b.innerHTML = `<b>${title}</b><span>${text}</span><i>${price}</i>`;
    if (onClick) b.addEventListener('click', onClick);
    return b;
  };
  // ---------- кузница: УПМ и оружие за осколки ----------
  function openSmith(quests, p) {
    const render = () => {
      const sh = quests.st.stats.shards, list = $('smithList'), arms = $('armsList');
      list.innerHTML = ''; arms.innerHTML = '';
      $('smithShards').textContent = sh;
      for (const u of UPM) {
        const lvl = p.upm[u.id] || 0, maxed = lvl >= u.max, cost = u.cost[lvl];
        list.appendChild(btn(u.title, `${u.text} · ${lvl}/${u.max}`, maxed ? 'готово' : cost + ' ◆', !maxed && sh >= cost,
          () => { if (quests.spend(cost)) { p.upm[u.id] = lvl + 1; recompute(p); hooks.bought(u.title + ': ' + u.text); render(); } }));
      }
      for (const w of WEAPONS) {
        const own = p.weapons[w.id] !== undefined, lvl = p.weapons[w.id] || 0;
        const kind = w.type === 'ranged' ? 'дальний бой' : 'ближний бой';
        if (!own) arms.appendChild(btn(w.name, `${kind} · ${w.desc}`, w.cost + ' ◆', sh >= w.cost,
          () => { if (quests.spend(w.cost)) { p.weapons[w.id] = 0; if (w.type === 'ranged') p.ammo[w.id] = w.mag; hooks.bought(w.name + ' — твоё. Смена оружия — кнопка ⇄'); render(); } }));
        else { const c = weaponUpCost(lvl), maxed = lvl >= 3;
          arms.appendChild(btn(w.name + (lvl ? ' +' + lvl : ''), maxed ? 'Доведено до предела' : `Заточка и доводка: +20% урона · ${lvl}/3`, maxed ? 'готово' : c + ' ◆', !maxed && sh >= c,
            () => { if (quests.spend(c)) { p.weapons[w.id] = lvl + 1; hooks.bought(w.name + ' +' + (lvl + 1)); render(); } })); }
      }
    };
    render(); open($('smith'));
  }

  // ---------- герой: уровень, навыки, выбор оружия ----------
  function openHero(p) {
    const render = () => {
      $('heroLvl').textContent = p.lvl; $('heroPts').textContent = p.pts;
      const need = xpNeed(p.lvl);
      $('xpFill').style.transform = `scaleX(${(p.xp / need).toFixed(3)})`; $('xpText').textContent = `${Math.floor(p.xp)} / ${need} опыта`;
      $('heroStats').textContent = `Здоровье ${Math.round(p.hp)}/${p.maxHp} · пар ${p.steamMax} · запасных баллонов ${p.maxSpares} · трос ${p.hookRange}`;
      const sl = $('skillList'), ol = $('ownList'); sl.innerHTML = ''; ol.innerHTML = '';
      for (const k of SKILLS) {
        const lvl = p.skills[k.id] || 0, maxed = lvl >= k.max;
        sl.appendChild(btn(k.name, `${k.text} · ${lvl}/${k.max}`, maxed ? 'макс.' : '+1', !maxed && p.pts > 0,
          () => { if (p.pts > 0) { p.pts--; p.skills[k.id] = lvl + 1; recompute(p); hooks.skill(k); render(); } }));
      }
      for (const w of WEAPONS) if (p.weapons[w.id] !== undefined) {
        const lvl = p.weapons[w.id];
        ol.appendChild(btn(w.name + (lvl ? ' +' + lvl : ''), w.desc, p.weapon === w.id ? 'в руках' : 'взять', true,
          () => { p.weapon = w.id; p.atk = null; p.gunT = 0; if (w.type === 'ranged' && p.ammo[w.id] === undefined) p.ammo[w.id] = w.mag; hooks.weapon(w); render(); }, p.weapon === w.id));
      }
    };
    render(); open($('heroPanel'));
  }
  $('heroBtn').addEventListener('click', () => hooks.openHero());

  // ---------- трактир ----------
  function openTavern(menu, p, quests, onEat) {
    const render = () => {
      $('foodHp').textContent = `${Math.round(p.hp)}/${p.maxHp}`; $('foodShards').textContent = quests.st.stats.shards;
      const l = $('foodList'); l.innerHTML = '';
      for (const f of menu) l.appendChild(btn(f.name, f.text, f.cost ? f.cost + ' ◆' : 'даром', quests.st.stats.shards >= f.cost && p.hp < p.maxHp,
        () => { if (onEat(f)) render(); }));
    };
    render(); open($('tavern'));
  }

  // ---------- игра вдвоём ----------
  const np = $('netPanel'), netStatus = $('netStatus'), codeEl = $('netCode'), codeIn = $('codeInput');
  $('netBtn').addEventListener('click', () => open(np));
  $('hostBtn').addEventListener('click', () => hooks.net('host'));
  $('joinBtn').addEventListener('click', () => hooks.net('join', codeIn.value));
  codeIn.addEventListener('input', () => { codeIn.value = codeIn.value.toUpperCase().replace(/[^А-ЯЁ]/g, '').slice(0, 4); });
  $('leaveBtn').addEventListener('click', () => hooks.net('leave'));
  function netState(s, extra) {
    const chip = $('netChip');
    np.dataset.state = s;
    codeEl.textContent = '';
    if (s === 'loading') netStatus.textContent = 'Подключаемся…';
    if (s === 'waiting') { netStatus.textContent = 'Комната создана. Скажи другу этот код:'; codeEl.textContent = extra || ''; }
    if (s === 'joining') netStatus.textContent = 'Ищем комнату ' + extra + '…';
    if (s === 'connected') { netStatus.textContent = 'Друг в игре! Можно закрыть это окно.'; }
    if (s === 'closed') netStatus.textContent = 'Друг отключился.';
    if (s === 'error') netStatus.textContent = extra || 'Ошибка связи.';
    if (s === 'idle') netStatus.textContent = 'Играйте вдвоём в одном мире: Колоссы, задания и ночь — общие на двоих.';
    chip.hidden = !(s === 'connected' || s === 'waiting');
    chip.textContent = s === 'connected' ? '👥 вдвоём' : '👥 ждём…';
    $('leaveBtn').hidden = !(s === 'connected' || s === 'waiting' || s === 'joining');
  }
  netState('idle');

  // ---------- гибель ----------
  const death = $('death');
  function showDeath(on, where) { death.hidden = !on; if (on) $('deathWhere').textContent = where; }

  // ---------- HUD ----------
  let toastT = 0, heartsN = -1, heartsHp = -1;
  const actionLabel = $('actionLabel'), actBtn = $('bAction'), climbBtn = $('bClimb'), weapName = $('weapName'), weapAmmo = $('weapAmmo'), ptsDot = $('ptsDot');
  return {
    reveal, loadExplored, saveExplored, exploredPct, openSmith, openHero, openTavern, netState, showDeath,
    closeAll() { for (const m of modals) if (!m.hidden) close(m); },
    hud(s) {
      state = s;
      const p = s.p;
      const hp = Math.ceil(p.hp);
      if (heartsHp !== hp || heartsN !== p.maxHp) {
        heartsHp = hp; heartsN = p.maxHp;
        $('hpBar').style.width = Math.round(90 + p.maxHp * 0.3) + 'px';
        hpFill.style.transform = `scaleX(${(hp / p.maxHp).toFixed(3)})`; hpText.textContent = `${hp} / ${p.maxHp}`;
        hpFill.classList.toggle('low', hp / p.maxHp < 0.25);
      }
      steamBar.style.width = Math.round(p.steamMax * 1.04) + 'px';
      // во время смены баллона или накачки полоска заполняется заново
      const fill = p.pumpT > 0 ? 1 - p.pumpT / 2.2 : p.reloadT > 0 ? 1 - p.reloadT / 1.2 : p.steam / p.steamMax;
      steamFill.style.transform = `scaleX(${fill.toFixed(3)})`;
      steamFill.classList.toggle('reload', p.reloadT > 0 || p.pumpT > 0);
      steamFill.classList.toggle('low', !(p.reloadT > 0 || p.pumpT > 0) && p.steam / p.steamMax < 0.25);
      const sk = p.spares + '/' + p.maxSpares;
      if (sparesEl.dataset.k !== sk) { sparesEl.dataset.k = sk; sparesEl.innerHTML = Array.from({ length: p.maxSpares }, (_, i) => `<i${i < p.spares ? '' : ' class="off"'}></i>`).join(''); }
      const w = WEAPON[p.weapon];
      weapName.textContent = w.short;
      weapAmmo.textContent = w.type === 'ranged' ? (p.gunT > 0 ? 'заряжаю' : `${p.ammo[w.id] ?? 0}/${w.mag}`) : (p.weapons[w.id] ? '+' + p.weapons[w.id] : '');
      ptsDot.hidden = !(p.pts > 0);
      climbBtn.classList.toggle('ready', !!s.canClimb);
      $('shards').textContent = s.shards;
      const q = s.quest;
      $('questBox').hidden = !q;
      if (q) { $('questTitle').textContent = q.title; $('questText').textContent = q.text; }
      $('clock').dataset.phase = s.night ? 'night' : 'day';
      $('clockTime').textContent = s.clock;
      actionLabel.textContent = s.action || 'ИСПОЛЬЗ.';
      actBtn.classList.toggle('ready', !!s.action);
      drawMini();
    },
    flashSteam() { steamFill.classList.remove('flash'); void steamFill.offsetWidth; steamFill.classList.add('flash'); },
    toast(text, sec = 2.4) { toastEl.textContent = text; toastEl.classList.add('show'); toastT = sec; },
    tick(dt) { if (toastT > 0 && (toastT -= dt) <= 0) toastEl.classList.remove('show'); },
    fps(v) { if (settings.showFps) fpsEl.textContent = `${v} fps`; },
    isOpen: anyOpen,
  };
}
