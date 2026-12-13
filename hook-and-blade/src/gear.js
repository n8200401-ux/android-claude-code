// Снаряжение и рост героя: 10 видов оружия, навыки за уровни, улучшения УПМ у кузнеца.
// Все числа баланса — здесь.

// ---------- оружие ----------
// melee: combo — три удара (dur — длительность, arc — ширина дуги, r — дальность, dmg — урон),
//        air — удар в полёте (бьёт дважды), leg/core — множители урона по ногам и ядру.
// ranged: mag — заряды, reload — перезарядка, cd — пауза между выстрелами,
//         shot — что вылетает: n снарядов в конусе spread, каждый со своим уроном.
export const WEAPONS = [
  { id: 'blades', name: 'Парные клинки', short: 'Клинки', type: 'melee', look: 'blades', cost: 0,
    desc: 'Быстрые и надёжные. С ними орден выходит за стену.',
    combo: [{ dur: 0.30, arc: 2.6, r: 50, dmg: 14 }, { dur: 0.30, arc: 2.6, r: 50, dmg: 14 }, { dur: 0.46, arc: 6.6, r: 62, dmg: 26 }],
    air: { dur: 0.4, r: 70, dmg: 26 }, leg: 1, core: 1 },
  { id: 'great', name: 'Двуручный меч', short: 'Двуручник', type: 'melee', look: 'great', cost: 9,
    desc: 'Медленный, но каждый удар — как падение ворот.',
    combo: [{ dur: 0.44, arc: 3.0, r: 62, dmg: 26 }, { dur: 0.44, arc: 3.0, r: 62, dmg: 26 }, { dur: 0.62, arc: 6.6, r: 74, dmg: 46 }],
    air: { dur: 0.52, r: 80, dmg: 40 }, leg: 1.15, core: 1 },
  { id: 'scythe', name: 'Коса жнеца', short: 'Коса', type: 'melee', look: 'scythe', cost: 10,
    desc: 'Широкий взмах на длинном древке. Достаёт там, где клинки не дотянутся.',
    combo: [{ dur: 0.36, arc: 4.2, r: 76, dmg: 17 }, { dur: 0.36, arc: 4.2, r: 76, dmg: 17 }, { dur: 0.56, arc: 6.6, r: 86, dmg: 32 }],
    air: { dur: 0.46, r: 92, dmg: 30 }, leg: 1, core: 1 },
  { id: 'spear', name: 'Копьё-жало', short: 'Копьё', type: 'melee', look: 'spear', cost: 8, thrust: true,
    desc: 'Колет далеко и узко. По ядру бьёт больнее всех.',
    combo: [{ dur: 0.30, arc: 0.9, r: 92, dmg: 20 }, { dur: 0.30, arc: 0.9, r: 92, dmg: 20 }, { dur: 0.45, arc: 1.1, r: 104, dmg: 36 }],
    air: { dur: 0.4, r: 96, dmg: 30 }, leg: 0.9, core: 1.35 },
  { id: 'hammer', name: 'Боевой молот', short: 'Молот', type: 'melee', look: 'hammer', cost: 12,
    desc: 'Дробит камень. Ноги Колосса подламываются вдвое быстрее.',
    combo: [{ dur: 0.50, arc: 3.2, r: 56, dmg: 28 }, { dur: 0.50, arc: 3.2, r: 56, dmg: 28 }, { dur: 0.70, arc: 6.6, r: 70, dmg: 52 }],
    air: { dur: 0.56, r: 72, dmg: 44 }, leg: 1.8, core: 0.75 },
  { id: 'crossbow', name: 'Арбалет', short: 'Арбалет', type: 'ranged', look: 'crossbow', cost: 6,
    desc: 'Болт летит далеко и прошивает насквозь.',
    mag: 1, reload: 0.75, cd: 0.2, shot: { n: 1, spread: 0, speed: 950, dmg: 30, life: 0.6, kind: 'bolt', pierce: 2 } },
  { id: 'knives', name: 'Метательные ножи', short: 'Ножи', type: 'ranged', look: 'knives', cost: 7,
    desc: 'Веер из трёх ножей. Четыре броска — и снова за поясом.',
    mag: 4, reload: 1.0, cd: 0.26, shot: { n: 3, spread: 0.26, speed: 720, dmg: 11, life: 0.5, kind: 'knife' } },
  { id: 'shotgun', name: 'Ружьё-дробовик', short: 'Ружьё', type: 'ranged', look: 'shotgun', cost: 14,
    desc: 'Каждая дробина летит сама по себе. В упор попадают все — издалека лишь несколько.',
    mag: 2, reload: 1.5, cd: 0.32, recoil: 150, shot: { n: 16, spread: 0.42, speed: 820, speedVar: 0.25, dmg: 3, life: 0.34, kind: 'pellet' } },
  { id: 'musket', name: 'Длинный мушкет', short: 'Мушкет', type: 'ranged', look: 'musket', cost: 12,
    desc: 'Одна тяжёлая пуля и долгая перезарядка. Бей наверняка.',
    mag: 1, reload: 2.0, cd: 0.3, recoil: 90, shot: { n: 1, spread: 0.015, speed: 1400, dmg: 64, life: 0.55, kind: 'ball' } },
  { id: 'bombs', name: 'Громовые склянки', short: 'Склянки', type: 'ranged', look: 'bombs', cost: 15,
    desc: 'Бросок по дуге, взрыв задевает всех рядом.',
    mag: 3, reload: 2.4, cd: 0.5, shot: { n: 1, spread: 0, speed: 360, vz: 300, grav: 900, dmg: 48, aoe: 95, life: 2.5, kind: 'bomb' } },
];
export const WEAPON = Object.fromEntries(WEAPONS.map((w) => [w.id, w]));
export const RANGED_CORE = 0.6;   // снаряды по ядру бьют слабее: до ядра надо добраться на тросе
export const weaponUpCost = (lvl) => [4, 7, 11][lvl];   // заточка/доводка: уровни 1..3
export const weaponMul = (lvl) => 1 + 0.2 * lvl;

// ---------- навыки: очко за каждый уровень ----------
export const SKILLS = [
  { id: 'vit', name: 'Живучесть', text: '+15 к здоровью', max: 5 },
  { id: 'str', name: 'Сила', text: '+8% урона в ближнем бою', max: 5 },
  { id: 'aim', name: 'Меткость', text: '+8% урона снарядами, перезарядка быстрее', max: 5 },
  { id: 'agi', name: 'Ловкость', text: '+4% к бегу и рывку', max: 5 },
  { id: 'eco', name: 'Бережливость', text: '−7% расхода пара', max: 5 },
  { id: 'clb', name: 'Скалолаз', text: '+15% к скорости лазания и +15 к тросу', max: 3 },
  { id: 'tgh', name: 'Закалка', text: 'Сам лечишься до большего запаса здоровья', max: 3 },
];
export const xpNeed = (lvl) => 100 + 60 * (lvl - 1);
export const XP = { small: 60, big: 110, quest: 90, chest: 15, site: 10 };

// ---------- УПМ у кузнеца ----------
export const UPM = [
  { id: 'tank', title: 'Баллон побольше', text: '+25 пара в баллоне', cost: [5, 8, 12], max: 3 },
  { id: 'spare', title: 'Подсумок', text: '+1 запасной баллон', cost: [8, 14], max: 2 },
  { id: 'rope', title: 'Длинный трос', text: '+60 к дальности крюка', cost: [6, 10, 14], max: 3 },
  { id: 'motor', title: 'Лебёдка', text: 'Трос тянет на 12% быстрее', cost: [7, 12], max: 2 },
  { id: 'valve', title: 'Тонкий клапан', text: '−12% пара на рывок и крюк', cost: [8, 13], max: 2 },
];

export const BASE_HP = 100;
export const HP_REGEN_CAP = 0.3;   // сам лечишься только до 30% (+ навык «Закалка»), дальше — еда

// Пересчёт всего, что зависит от навыков и улучшений
export function recompute(p) {
  const sk = p.skills, up = p.upm;
  p.maxHp = BASE_HP + (p.hpBonus || 0) + 15 * (sk.vit || 0);
  p.hp = Math.min(p.hp, p.maxHp);
  p.steamMax = 100 + 25 * (up.tank || 0);
  p.steam = Math.min(p.steam, p.steamMax);
  p.maxSpares = 2 + (up.spare || 0);
  p.spares = Math.min(p.spares, p.maxSpares);
  p.hookRange = 340 + (p.ropeBonus || 0) + 60 * (up.rope || 0) + 15 * (sk.clb || 0);
  p.hookMul = 1 + 0.12 * (up.motor || 0);
  p.steamMul = (1 - 0.07 * (sk.eco || 0)) * (1 - 0.12 * (up.valve || 0));
  p.speedMul = 1 + 0.04 * (sk.agi || 0);
  p.climbMul = 1 + 0.15 * (sk.clb || 0);
  p.meleeMul = 1 + 0.08 * (sk.str || 0);
  p.rangedMul = 1 + 0.08 * (sk.aim || 0);
  p.reloadMul = 1 - 0.07 * (sk.aim || 0);
  p.regenCap = HP_REGEN_CAP + 0.1 * (sk.tgh || 0);
}

// Состояние роста из сохранения (со старыми сохранениями тоже)
export function initGear(p, s) {
  p.skills = { ...(s.skills || {}) };
  p.upm = { ...(s.upm || {}) };
  // старое сохранение (до навыков): баллон, трос и сердца переводим в новые величины
  const old = !s.upm && (s.steamMax || s.hookRange || s.maxHp);
  if (old && s.steamMax > 100) p.upm.tank = Math.min(3, Math.floor((s.steamMax - 100) / 25));
  p.hpBonus = s.hpBonus ?? (old && s.maxHp > 3 ? (s.maxHp - 3) * 20 : 0);
  p.ropeBonus = s.ropeBonus ?? (old && s.hookRange > 340 ? s.hookRange - 340 : 0);
  p.xp = s.xp || 0; p.lvl = s.lvl || 1; p.pts = s.pts ?? 0;
  p.weapons = { blades: 0, ...(s.weapons || {}) };
  p.weapon = s.weapon && p.weapons[s.weapon] !== undefined ? s.weapon : 'blades';
  p.ammo = {}; p.gunT = 0; p.cd = 0;
  for (const id in p.weapons) if (WEAPON[id].type === 'ranged') p.ammo[id] = WEAPON[id].mag;
  p.hp = p.maxHp = BASE_HP; p.steamMax = 100;
  p.spares = s.spares ?? 2;
  recompute(p);
  p.hp = s.hp ? Math.min(s.hp, p.maxHp) : p.maxHp;
  p.steam = Math.min(p.steamMax, s.steam ?? p.steamMax);
}

export function gearSave(p) {
  return { skills: p.skills, upm: p.upm, hpBonus: p.hpBonus, ropeBonus: p.ropeBonus, xp: p.xp, lvl: p.lvl, pts: p.pts,
    weapons: p.weapons, weapon: p.weapon, spares: p.spares, steam: Math.round(p.steam), hp: Math.round(p.hp) };
}

// Опыт: возвращает число новых уровней
export function addXp(p, n) {
  p.xp += n;
  let ups = 0;
  while (p.xp >= xpNeed(p.lvl)) { p.xp -= xpNeed(p.lvl); p.lvl++; p.pts++; ups++; }
  return ups;
}

export function weaponDamage(p, base, w) {
  const lvl = p.weapons[w.id] || 0;
  return base * weaponMul(lvl) * (w.type === 'ranged' ? p.rangedMul : p.meleeMul) * (p.buff && p.buff.dmg > 0 ? 1.25 : 1);
}

// Переключение на следующее своё оружие
export function nextWeapon(p) {
  const own = WEAPONS.filter((w) => p.weapons[w.id] !== undefined);
  const i = own.findIndex((w) => w.id === p.weapon);
  p.weapon = own[(i + 1) % own.length].id;
  p.atk = null; p.gunT = 0;
  if (WEAPON[p.weapon].type === 'ranged' && p.ammo[p.weapon] === undefined) p.ammo[p.weapon] = WEAPON[p.weapon].mag;
  return WEAPON[p.weapon];
}
