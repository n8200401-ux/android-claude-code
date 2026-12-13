// Прогресс героя: счётчики, отметки и осколки ядра (их тратят у кузнеца, в трактире, в убежищах).
// Сюжетные задания живут в story.js и missions.js. Всё сохраняется в браузере.

const KEY = 'hook-and-blade.save.v3';

export function loadSave() { try { return JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (_) { return null; } }
export function writeSave(data) { try { localStorage.setItem(KEY, JSON.stringify(data)); } catch (_) {} }
export function clearSave() { try { localStorage.removeItem(KEY); } catch (_) {} }

export function createQuests(save) {
  const s = save || {};
  const st = { qi: s.qi || 0, stats: { dummyHits: 0, kills: 0, shards: 0, chests: 0, ...(s.stats || {}) }, flags: s.flags || {}, ups: s.ups || {} };
  return {
    st,
    add(key, n = 1) { st.stats[key] = (st.stats[key] || 0) + n; },
    flag(key) { if (!st.flags[key]) { st.flags[key] = true; return true; } return false; },
    // покупка за осколки ядра
    spend(n) { if (st.stats.shards < n) return false; st.stats.shards -= n; return true; },
    serialize() { return { qi: st.qi, stats: st.stats, flags: st.flags, ups: st.ups }; },
  };
}
