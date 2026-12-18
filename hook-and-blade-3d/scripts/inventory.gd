extends RefCounted
## Уровни и владение снаряжением живут в hero.weapons, в сумке только id.
## Каждый экземпляр расходника или находки занимает свои ячейки.
const Gear = preload("res://scripts/gear.gd")
const CAPACITY: int = 16
const GOODS: Dictionary = {
	"seal": {"name":"Печать Круга","short":"Печать","size":1,"price":3,"desc":"Медная печать с угасшей руной."},
	"lens": {"name":"Линза маяка","short":"Линза","size":1,"price":5,"desc":"Сохранила отсвет северного сияния."},
	"tablet": {"name":"Звёздная плита","short":"Плита","size":2,"price":8,"desc":"Часть старой карты небесных дорог."},
	"wrap": {"name":"Травяная повязка","short":"Повязка","size":1,"price":2,"desc":"Восстанавливает 30 здоровья."},
	"flask": {"name":"Паровая капсула","short":"Капсула","size":1,"price":2,"desc":"Пополняет запас пара на 50."}
}
const RELICS: Array[String] = ["seal", "lens", "tablet"]
const SMALL: Array[String] = ["knives","bombs"]

static func size_of(id: String) -> int:
	if GOODS.has(id): return int(GOODS[id].size)
	return 1 if id in SMALL else 2

static func item(id: String) -> Dictionary:
	if GOODS.has(id): return GOODS[id]
	return Gear.weapon(id)

static func used(h: Dictionary) -> int:
	var total: int = 0
	for id: String in h.bag: total += size_of(id)
	return total

static func add(h: Dictionary, id: String) -> bool:
	if used(h) + size_of(id) > CAPACITY:
		h.store.append(id)
		return false
	h.bag.append(id)
	return true

static func migrate(h: Dictionary) -> void:
	if not h.get("store") is Array: h.store = []
	if not h.get("bag") is Array: h.bag = [h.weapon, "wrap", "flask"]
	if not h.has("stowed"): h.stowed = false
	# Исправляем старые сумки: экипированное оружие всегда в сумке, у каждого
	# клинка один экземпляр. Одинаковые расходники остаются отдельными вещами.
	var carried: Array = h.bag
	var stored: Array = h.store
	h.bag = [h.weapon]
	h.store = []
	var seen := {}
	seen[h.weapon] = true
	for items: Array in [carried, stored]:
		for id in items:
			if not id is String: continue
			if h.weapons.has(id):
				if seen.has(id): continue
				seen[id] = true
			elif not GOODS.has(id): continue
			if is_same(items, carried): add(h, id)
			else: h.store.append(id)
	for w: Dictionary in Gear.WEAPONS:
		if h.weapons.has(w.id) and not seen.has(w.id): add(h, w.id)

static func transfer(h: Dictionary, id: String, withdraw: bool) -> bool:
	var src: Array = h.store if withdraw else h.bag
	if not src.has(id) or id == h.weapon: return false
	if withdraw and used(h) + size_of(id) > CAPACITY: return false
	var dst: Array = h.bag if withdraw else h.store
	src.erase(id)
	dst.append(id)
	return true

static func sell(h: Dictionary, id: String, stored: bool) -> int:
	var src: Array = h.store if stored else h.bag
	if not src.has(id) or id not in RELICS: return 0
	src.erase(id)
	return int(GOODS[id].price)

static func consume(h: Dictionary, player: Node, id: String) -> bool:
	if not h.bag.has(id) or player.mode == "dead": return false
	match id:
		"wrap":
			if player.hp >= player.max_hp(): return false
			player.hp = minf(player.max_hp(), player.hp + 30.0)
		"flask":
			if player.gas >= player.steam_max(): return false
			player.gas = minf(player.steam_max(), player.gas + 50.0)
		_: return false
	h.bag.erase(id)
	return true
