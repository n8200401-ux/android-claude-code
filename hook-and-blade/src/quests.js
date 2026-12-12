// Задания и прогресс. Сюжет не торопит: задания можно делать когда угодно,
// между ними — свободная игра. Всё сохраняется в браузере.

export const QUESTS = [
  {
    id: 'q1', title: 'Утро Стрижа',
    steps: [
      { text: 'Поговори с капитаном Ведой во дворе ордена', talk: 'Капитан Веда',
        say: ['А, проснулся. Город сам себя не охраняет, Стриж.', 'Разомнись на манекенах. Удар, удар, разворот — три нажатия подряд.'] },
      { text: 'Нанеси манекенам 12 ударов', count: 'dummyHits', n: 12 },
      { text: 'Залезь на крышу: подойди к стене дома и нажми «Действие»', flag: 'roof' },
      { text: 'Вернись к капитану Веде', talk: 'Капитан Веда',
        say: ['Видела тебя на крыше. Прачка тоже видела. Она в ярости.', 'Держи. Баллон побольше — пара хватит на лишний рывок.'] },
    ],
    reward: { text: 'Баллон: +20 пара', apply: (p) => { p.steamMax += 20; } },
  },
  {
    id: 'q2', title: 'За ворота',
    steps: [
      { text: 'Выйди из города через любые ворота', flag: 'outside' },
      { text: 'Поднимись на Старую дозорную башню на северо-востоке', flag: 'tower' },
      { text: 'Доберись до заставы Стрижей на востоке', flag: 'camp' },
      { text: 'Поговори с разведчицей Ольхой', talk: 'Ольха',
        say: ['С башни всё видно, правда? Даже то, чего видеть не хочется.', 'Вот, трос подлиннее. Снаружи цепляться далеко.'] },
    ],
    reward: { text: 'Длинный трос: +80 к дальности', apply: (p) => { p.hookRange += 80; } },
  },
  {
    id: 'q3', title: 'Первый Колосс',
    steps: [
      { text: 'Срази Колосса: подрежь ноги или бей в ядро на загривке', count: 'kills', n: 1 },
      { text: 'Собери 6 осколков ядра', count: 'shards', n: 6 },
      { text: 'Покажи осколки кузнецу Грому в ордене', talk: 'Кузнец Гром',
        say: ['Ого. Тёплые ещё. Говорят, ядро помнит, кем был Колосс.', 'Неси ещё — сделаю тебе железо получше. А это сердце — от ордена.'] },
    ],
    reward: { text: 'Ещё одно сердце', apply: (p) => { p.maxHp += 1; p.hp = p.maxHp; } },
  },
  {
    id: 'q4', title: 'Тайны округи',
    steps: [
      { text: 'Найди 5 тайников (сундуки светятся)', count: 'chests', n: 5 },
      { text: 'Побывай ночью в Круге молчания на юго-западе', flag: 'circleNight' },
      { text: 'Расскажи об этом Отшельнику у озера', talk: 'Отшельник',
        say: ['Камни светились? Значит, они тебя запомнили.', 'Не бойся. Запомнить — не значит позвать. Обычно.'] },
    ],
    reward: { text: '10 осколков', apply: (p, st) => { st.shards += 10; } },
  },
];

export const UPGRADES = [
  { id: 'tank', title: 'Баллон побольше', text: '+25 пара', cost: 6, max: 3, apply: (p) => { p.steamMax += 25; p.steam = p.steamMax; } },
  { id: 'rope', title: 'Длинный трос', text: '+60 к дальности крюка', cost: 8, max: 3, apply: (p) => { p.hookRange += 60; } },
  { id: 'blade', title: 'Закалённые клинки', text: '+1 урон', cost: 10, max: 2, apply: (p) => { p.dmgBonus += 1; } },
  { id: 'heart', title: 'Сердце', text: '+1 сердце', cost: 12, max: 2, apply: (p) => { p.maxHp += 1; p.hp = p.maxHp; } },
];

const KEY = 'hook-and-blade.save.v3';

export function loadSave() { try { return JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (_) { return null; } }
export function writeSave(data) { try { localStorage.setItem(KEY, JSON.stringify(data)); } catch (_) {} }
export function clearSave() { try { localStorage.removeItem(KEY); } catch (_) {} }

export function createQuests(save) {
  const s = save || {};
  const st = { qi: s.qi || 0, si: s.si || 0, stats: { dummyHits: 0, kills: 0, shards: 0, chests: 0, ...(s.stats || {}) }, flags: s.flags || {}, ups: s.ups || {}, base: {} };
  const cur = () => QUESTS[st.qi];
  const step = () => cur() && cur().steps[st.si];
  // счётчики шагов считаются с момента начала шага (кроме осколков — их можно накопить заранее)
  function begin() { const sp = step(); if (sp && sp.count && sp.count !== 'shards') st.base[sp.count] = st.stats[sp.count]; }
  if (!s.base) begin(); else st.base = s.base;

  return {
    st,
    current() {
      const q = cur(), sp = step();
      if (!q) return null;
      let prog = '';
      if (sp.count) { const have = st.stats[sp.count] - (sp.count === 'shards' ? 0 : st.base[sp.count] || 0); prog = ` (${Math.min(have, sp.n)}/${sp.n})`; }
      return { title: q.title, text: sp.text + prog, talk: sp.talk, index: st.qi, total: QUESTS.length };
    },
    // проверка шагов без разговора; возвращает награду, если задание закрыто
    check(p) {
      const sp = step();
      if (!sp) return null;
      let done = false;
      if (sp.flag && st.flags[sp.flag]) done = true;
      if (sp.count) { const have = st.stats[sp.count] - (sp.count === 'shards' ? 0 : st.base[sp.count] || 0); if (have >= sp.n) done = true; }
      return done ? this.advance(p) : null;
    },
    // разговор с NPC: если шаг ждёт этого собеседника — возвращает реплики
    talk(name, p) {
      const sp = step();
      if (!sp || sp.talk !== name) return null;
      const lines = sp.say;
      const res = this.advance(p);
      return { lines, reward: res && res.reward };
    },
    advance(p) {
      const q = cur();
      st.si++;
      let res = { step: true };
      if (st.si >= q.steps.length) {
        q.reward.apply(p, st.stats);
        res = { reward: q.reward.text, title: q.title };
        st.qi++; st.si = 0;
      }
      begin();
      return res;
    },
    add(key, n = 1) { st.stats[key] = (st.stats[key] || 0) + n; },
    flag(key) { if (!st.flags[key]) { st.flags[key] = true; return true; } return false; },
    buy(u, p) {
      const lvl = st.ups[u.id] || 0;
      if (lvl >= u.max || st.stats.shards < u.cost) return false;
      st.stats.shards -= u.cost; st.ups[u.id] = lvl + 1; u.apply(p);
      return true;
    },
    serialize() { return { qi: st.qi, si: st.si, stats: st.stats, flags: st.flags, ups: st.ups, base: st.base }; },
  };
}
