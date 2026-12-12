// Настройки игры: движение, крюк, пар, удар. Единицы — пиксели мира и секунды.

export const CFG = {
  walk: 105,          // шаг
  run: 175,           // бег, если джойстик отклонён почти до края
  accel: 12,          // насколько быстро герой набирает и сбрасывает скорость

  dashSpeed: 430,     // рывок паром по земле
  dashTime: 0.18,

  hookRange: 340,     // дальность крюка
  hookMinDist: 45,
  hookCone: 75,       // в каком секторе (градусы) от направления ищется зацепка
  hookSpeed: 620,     // скорость полёта на тросе
  hookShoot: 0.08,    // время, за которое гарпун долетает до зацепки
  flingUp: 230,       // подброс вверх при отцепке
  gravity: 980,
  airSteer: 220,      // управление в воздухе

  steam: { max: 100, regen: 14, dash: 22, air: 26 },
  attack: { time: 0.28, range: 48, cd: 0.32 },

  viewMin: 400,       // сколько мира видно по короткой стороне экрана
};

// Палитра: тёплый день, раннее Новое время
export const C = {
  outline: '#2a2236',
  shadow: 'rgba(42,34,54,0.22)',

  grass: '#97ad6c', grassDark: '#7f9659', dirt: '#bba983', dirtDark: '#a5946f',
  cobble: '#cfc3ab', cobbleDark: '#b5a88f', cobbleLight: '#ded5c3',
  field: '#d2bb62', fieldDark: '#b9a24e', fieldGreen: '#9fb46a',

  stone: '#bdb4a3', stoneDark: '#9a917f', stoneLight: '#d6cfc1', stoneLine: '#8c8373',
  plaster: ['#f1e3c6', '#ead2a8', '#f3d9c9', '#e6dece', '#efe6d2', '#e9d7b0'],
  timber: '#5a3b2a',
  roofs: [['#c2563f', '#9c4232'], ['#5d6579', '#474e60'], ['#8a5a3a', '#6d452c'], ['#b8613f', '#94492f']],
  glass: '#3d4c66', glassLight: '#a9bfd6', windowLit: '#ffd27a',
  shutters: ['#3f6b5a', '#8a3b34', '#3d5878', '#8a6a2f'],
  door: '#6e4630', doorDark: '#4f3122',

  wood: '#a8784e', woodDark: '#7d5636', woodLight: '#c49a6c',
  water: '#5ea9b3', waterDark: '#4a8f9b', waterLight: '#d3f1ef',
  leaf: '#5f9a5a', leafDark: '#467a48', leafLight: '#86bd6e',
  leafAutumn: '#d98b3a', leafAutumnDark: '#b0662c', leafAutumnLight: '#f0b25a',
  trunk: '#6b4a36',

  awning: ['#d8433a', '#f4efe6', '#3d5878', '#e8b04a'],
  fruit: ['#e8a33a', '#8fbf4a', '#c43c3c', '#f0d060'],
  hay: '#e0c160', hayDark: '#c2a24a',
  metal: '#5b5f6b', metalDark: '#3c3f48',
  banner: '#c8322b', bannerDark: '#9a2520', emblem: '#f4efe6',
  lantern: '#ffe08a',

  colossus: '#8b8496', colossusDark: '#5f586b', colossusLight: '#aaa3b5', core: '#4ff0d1',
  fog: '#c9c3d6', fogDark: '#a9a2b9',

  // люди
  skin: ['#f1c7a0', '#e0b08a', '#c98f68', '#f5d3b5'],
  hair: ['#5a3a2a', '#2e2522', '#a8643a', '#d9b26a', '#8a8a8a'],
  cloth: ['#7a8f5a', '#8a5a7a', '#5a6f8f', '#b07a4a', '#9a9a8a', '#6a4a3a', '#c9a86a'],
};
