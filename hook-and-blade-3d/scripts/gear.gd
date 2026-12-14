extends RefCounted
## Снаряжение и рост героя — те же числа, что в 2.5D (src/gear.js): 10 видов оружия, навыки за уровни,
## улучшения УПМ у кузнеца. Дальности и скорости — в пикселях мира (1 px = 1/15 м), как и остальные данные.

const S := 1.0 / 15.0

# ---------- оружие ----------
# melee: combo — три удара (dur — длительность, arc — ширина дуги, r — дальность, dmg — урон),
#        air — удар в полёте (бьёт дважды по кругу), leg/core — множители урона по ногам и ядру.
# ranged: mag — заряды, reload — перезарядка, cd — пауза между выстрелами,
#         shot — что вылетает: n снарядов в конусе spread, каждый со своим уроном.
const WEAPONS := [
	{"id": "blades", "name": "Парные клинки", "short": "Клинки", "type": "melee", "cost": 0,
		"desc": "Быстрые и надёжные. С ними орден выходит за стену.",
		"combo": [{"dur": 0.30, "arc": 2.6, "r": 50, "dmg": 14}, {"dur": 0.30, "arc": 2.6, "r": 50, "dmg": 14}, {"dur": 0.46, "arc": 6.6, "r": 62, "dmg": 26}],
		"air": {"dur": 0.4, "r": 70, "dmg": 26}, "leg": 1.0, "core": 1.0},
	{"id": "great", "name": "Двуручный меч", "short": "Двуручник", "type": "melee", "cost": 9,
		"desc": "Медленный, но каждый удар — как падение ворот.",
		"combo": [{"dur": 0.44, "arc": 3.0, "r": 62, "dmg": 26}, {"dur": 0.44, "arc": 3.0, "r": 62, "dmg": 26}, {"dur": 0.62, "arc": 6.6, "r": 74, "dmg": 46}],
		"air": {"dur": 0.52, "r": 80, "dmg": 40}, "leg": 1.15, "core": 1.0},
	{"id": "scythe", "name": "Коса жнеца", "short": "Коса", "type": "melee", "cost": 10,
		"desc": "Широкий взмах на длинном древке. Достаёт там, где клинки не дотянутся.",
		"combo": [{"dur": 0.36, "arc": 4.2, "r": 76, "dmg": 17}, {"dur": 0.36, "arc": 4.2, "r": 76, "dmg": 17}, {"dur": 0.56, "arc": 6.6, "r": 86, "dmg": 32}],
		"air": {"dur": 0.46, "r": 92, "dmg": 30}, "leg": 1.0, "core": 1.0},
	{"id": "spear", "name": "Копьё-жало", "short": "Копьё", "type": "melee", "cost": 8, "thrust": true,
		"desc": "Колет далеко и узко. По ядру бьёт больнее всех.",
		"combo": [{"dur": 0.30, "arc": 0.9, "r": 92, "dmg": 20}, {"dur": 0.30, "arc": 0.9, "r": 92, "dmg": 20}, {"dur": 0.45, "arc": 1.1, "r": 104, "dmg": 36}],
		"air": {"dur": 0.4, "r": 96, "dmg": 30}, "leg": 0.9, "core": 1.35},
	{"id": "hammer", "name": "Боевой молот", "short": "Молот", "type": "melee", "cost": 12,
		"desc": "Дробит камень. Ноги Колосса подламываются вдвое быстрее.",
		"combo": [{"dur": 0.50, "arc": 3.2, "r": 56, "dmg": 28}, {"dur": 0.50, "arc": 3.2, "r": 56, "dmg": 28}, {"dur": 0.70, "arc": 6.6, "r": 70, "dmg": 52}],
		"air": {"dur": 0.56, "r": 72, "dmg": 44}, "leg": 1.8, "core": 0.75},
	{"id": "crossbow", "name": "Арбалет", "short": "Арбалет", "type": "ranged", "cost": 6,
		"desc": "Болт летит далеко и прошивает насквозь.",
		"mag": 1, "reload": 0.75, "cd": 0.2, "shot": {"n": 1, "spread": 0.0, "speed": 950, "dmg": 30, "life": 0.6, "kind": "bolt", "pierce": 2}},
	{"id": "knives", "name": "Метательные ножи", "short": "Ножи", "type": "ranged", "cost": 7,
		"desc": "Веер из трёх ножей. Четыре броска — и снова за поясом.",
		"mag": 4, "reload": 1.0, "cd": 0.26, "shot": {"n": 3, "spread": 0.26, "speed": 720, "dmg": 11, "life": 0.5, "kind": "knife"}},
	{"id": "shotgun", "name": "Ружьё-дробовик", "short": "Ружьё", "type": "ranged", "cost": 14,
		"desc": "Каждая дробина летит сама по себе. В упор попадают все — издалека лишь несколько.",
		"mag": 2, "reload": 1.5, "cd": 0.32, "recoil": 150, "shot": {"n": 16, "spread": 0.42, "speed": 820, "speed_var": 0.25, "dmg": 3, "life": 0.34, "kind": "pellet"}},
	{"id": "musket", "name": "Длинный мушкет", "short": "Мушкет", "type": "ranged", "cost": 12,
		"desc": "Одна тяжёлая пуля и долгая перезарядка. Бей наверняка.",
		"mag": 1, "reload": 2.0, "cd": 0.3, "recoil": 90, "shot": {"n": 1, "spread": 0.015, "speed": 1400, "dmg": 64, "life": 0.55, "kind": "ball"}},
	{"id": "bombs", "name": "Громовые склянки", "short": "Склянки", "type": "ranged", "cost": 15,
		"desc": "Бросок по дуге, взрыв задевает всех рядом.",
		"mag": 3, "reload": 2.4, "cd": 0.5, "shot": {"n": 1, "spread": 0.0, "speed": 360, "vz": 300, "grav": 900, "dmg": 48, "aoe": 95, "life": 2.5, "kind": "bomb"}},
]
const RANGED_CORE := 0.6      # снаряды по ядру бьют слабее: до ядра надо добраться на тросе
const MELEE_3D := 2.0         # в 3D по ядру попасть труднее, чем в 2.5D: ближний бой весомее

static func weapon(id: String) -> Dictionary:
	for w in WEAPONS:
		if w.id == id: return w
	return WEAPONS[0]

static func weapon_up_cost(lvl: int) -> int:
	return [4, 7, 11][lvl] if lvl < 3 else -1

static func weapon_mul(lvl: int) -> float:
	return 1.0 + 0.2 * lvl

# ---------- навыки: очко за каждый уровень ----------
const SKILLS := [
	{"id": "vit", "name": "Живучесть", "text": "+15 к здоровью", "max": 5},
	{"id": "str", "name": "Сила", "text": "+8% урона в ближнем бою", "max": 5},
	{"id": "aim", "name": "Меткость", "text": "+8% урона снарядами, перезарядка быстрее", "max": 5},
	{"id": "agi", "name": "Ловкость", "text": "+4% к бегу и рывку", "max": 5},
	{"id": "eco", "name": "Бережливость", "text": "−7% расхода пара", "max": 5},
	{"id": "clb", "name": "Скалолаз", "text": "+15% к скорости лазания и +2 м к тросу", "max": 3},
	{"id": "tgh", "name": "Закалка", "text": "Сам лечишься до большего запаса здоровья", "max": 3},
]
const XP := {"quest": 90, "chest": 15, "site": 10}

static func xp_need(lvl: int) -> int:
	return 100 + 60 * (lvl - 1)

# ---------- УПМ у кузнеца ----------
const UPM := [
	{"id": "tank", "title": "Баллон побольше", "text": "+25 пара в баллоне", "cost": [5, 8, 12], "max": 3},
	{"id": "spare", "title": "Подсумок", "text": "+1 запасной баллон", "cost": [8, 14], "max": 2},
	{"id": "rope", "title": "Длинный трос", "text": "+8 м к дальности крюка", "cost": [6, 10, 14], "max": 3},
	{"id": "motor", "title": "Лебёдка", "text": "Трос тянет на 12% быстрее", "cost": [7, 12], "max": 2},
	{"id": "valve", "title": "Тонкий клапан", "text": "−12% пара на рывок и крюк", "cost": [8, 13], "max": 2},
]

const BASE_HP := 100.0
const HP_REGEN_CAP := 0.3     # сам лечишься только до 30% (+ «Закалка»), дальше — еда, травы, часовня

## Приводит G.hero к нынешнему виду (и старые сохранения тоже)
static func migrate(h: Dictionary) -> void:
	if not h.has("skills") or typeof(h.skills) != TYPE_DICTIONARY: h["skills"] = {}
	if not h.has("upm") or typeof(h.upm) != TYPE_DICTIONARY: h["upm"] = {}
	# раньше оружие было списком id, а «лебёдка» — числом motor
	var ws = h.get("weapons", {})
	if typeof(ws) == TYPE_ARRAY:
		var d := {"blades": 0}
		for id in ws: d[str(id)] = 0
		h["weapons"] = d
	elif typeof(ws) != TYPE_DICTIONARY or ws.is_empty():
		h["weapons"] = {"blades": 0}
	if not h.weapons.has("blades"): h.weapons["blades"] = 0
	if int(h.get("motor", 0)) > 0 and not h.upm.has("motor"):
		h.upm["motor"] = mini(2, int(h.motor))
	h["motor"] = 0
	if not h.has("weapon") or not h.weapons.has(str(h.weapon)): h["weapon"] = "blades"
	if not h.has("ammo") or typeof(h.ammo) != TYPE_DICTIONARY: h["ammo"] = {}
	for id in h.weapons:
		var w := weapon(id)
		if w.type == "ranged" and not h.ammo.has(id): h.ammo[id] = int(w.mag)
	# старая формула давала +5 здоровья за уровень — теперь за уровень очко навыка
	if not h.has("v2"):
		h["v2"] = true
		h["hp_bonus"] = maxi(0, int(h.get("hp_bonus", 0)) - 5 * (int(h.get("level", 1)) - 1))
	for k in ["xp", "pts", "rope", "hp_bonus"]:
		if not h.has(k): h[k] = 0
	if not h.has("level"): h["level"] = 1

static func sk(h: Dictionary, id: String) -> int:
	return int(h.skills.get(id, 0))

static func up(h: Dictionary, id: String) -> int:
	return int(h.upm.get(id, 0))

## Всё, что зависит от навыков и улучшений
static func stats(h: Dictionary) -> Dictionary:
	return {
		"max_hp": BASE_HP + float(h.hp_bonus) + 15.0 * sk(h, "vit"),
		"steam_max": 100.0 + 25.0 * up(h, "tank"),
		"tanks": 2 + up(h, "spare"),
		# трос: 46 м, награды за задания и улучшения (в 2.5D +60 px; у нас пропорционально длиннее)
		"hook_range": 46.0 + (float(h.rope) + 60.0 * up(h, "rope") + 15.0 * sk(h, "clb")) * S * 2.0,
		"hook_mul": 1.0 + 0.12 * up(h, "motor"),
		"steam_mul": (1.0 - 0.07 * sk(h, "eco")) * (1.0 - 0.12 * up(h, "valve")),
		"speed_mul": 1.0 + 0.04 * sk(h, "agi"),
		"climb_mul": 1.0 + 0.15 * sk(h, "clb"),
		"melee_mul": 1.0 + 0.08 * sk(h, "str"),
		"ranged_mul": 1.0 + 0.08 * sk(h, "aim"),
		"reload_mul": 1.0 - 0.07 * sk(h, "aim"),
		"regen_cap": HP_REGEN_CAP + 0.1 * sk(h, "tgh"),
	}

static func damage(h: Dictionary, base: float, w: Dictionary, forge: bool) -> float:
	var st := stats(h)
	var lvl := int(h.weapons.get(w.id, 0))
	return base * weapon_mul(lvl) * (float(st.ranged_mul) if w.type == "ranged" else float(st.melee_mul)) * (1.25 if forge else 1.0)

## следующее своё оружие (по порядку списка)
static func next_weapon(h: Dictionary) -> Dictionary:
	var own: Array = WEAPONS.filter(func(w): return h.weapons.has(w.id))
	var i := 0
	for k in own.size():
		if own[k].id == h.weapon: i = k
	var w: Dictionary = own[(i + 1) % own.size()]
	h.weapon = w.id
	if w.type == "ranged" and not h.ammo.has(w.id): h.ammo[w.id] = int(w.mag)
	return w
