extends Node3D
## Трактир «Тёплый котёл» изнутри: зал с прилавком, очагом, бочками и столами.
## Зал стоит высоко над дверью трактира и виден только изнутри (на карте герой остаётся у трактира;
## под землю нельзя — земля в физике сплошная).
## Внутри Колоссы героя не видят, крюк, пар и удары не работают.

const S := 1.0 / 15.0
const DEPTH := 320.0         # м — высота пола зала
const W := 14.0              # ширина зала (x)
const D := 9.0               # глубина (z); дверь — в стене +z
const H := 4.2

var main: Node
var origin := Vector3.ZERO
var body: StaticBody3D
var fire_parts: Array = []
var lights: Array = []
var npcs: Array = []
var chat_t := 9.0

const PATRONS := [
	{"name": "Трактирщица Мёдна", "role": "keeper", "lx": -2.6, "lz": -3.55, "yaw": PI,
		"look": {"skin": "#f2c9a6", "hair": "#8a4b2a", "cloth": "#a0523a", "pants": "#4a3a30", "apron": true, "female": true},
		"lines": ["Садись, Стриж, грейся. Похлёбка первая — за счёт дома.", "Опять весь в пыли? Хоть сапоги о порог оботри.", "Слыхала, у северных полей опять земля дрожала…"]},
	{"name": "Каменщик Бор", "lx": -3.0, "lz": 1.85, "yaw": 0.0, "sit": true,
		"look": {"skin": "#e9bd98", "hair": "#4a3a2e", "cloth": "#7a7468", "pants": "#4a4a52"},
		"lines": ["Стену чиним третий месяц. Камень кончается быстрее, чем терпение.", "Ты б не прыгал по крышам — черепица не казённая."]},
	{"name": "Возчица Лада", "lx": 0.6, "lz": 0.35, "yaw": PI, "sit": true,
		"look": {"skin": "#f5d3b5", "hair": "#d6b35a", "cloth": "#5a7a4a", "pants": "#3d3a34", "female": true},
		"lines": ["Повозку до Мельничного довезу — если Колоссы спят.", "Лошадь моя умнее половины ордена. Чует их за версту."]},
	{"name": "Гуляка", "lx": 3.4, "lz": -0.15, "yaw": 0.0, "sit": true,
		"look": {"skin": "#e8b48c", "hair": "#2e2522", "cloth": "#8a5a8a", "pants": "#3a3040"},
		"lines": ["Ещё кружечку… и я сам пойду рубить этих каменных! Завтра.", "А знаешь, почему Колосс не пьёт? Ядро бережёт. Ха!"]},
]
const CHATTER := ["Говорят, у старого колодца опять кто-то бросал осколки…", "Кузнец новый молот выковал — сам поднять не может.",
	"Тише ты! Стриж за соседним столом.", "Ночью на холмах что-то выло. Не Колосс — хуже.", "Ещё по одной — и по домам, пока не стемнело."]

func build(at: Vector3, mats: Array) -> void:
	origin = at + Vector3(0, DEPTH, 0)
	position = origin
	body = StaticBody3D.new()
	add_child(body)
	var k := MeshKit.new(2)
	var wood := Color("#7a5636")
	var wood_d := Color("#4f3424")
	var wood_l := Color("#9a7048")
	var plaster := Color("#d9cdb4")
	var stone := Color("#8f8a82")
	var iron := Color("#4a4c54")
	k.auto = [[wood, MeshKit.WOOD], [wood_d, MeshKit.WOOD], [wood_l, MeshKit.WOOD], [wood_l.darkened(0.15), MeshKit.WOOD],
		[plaster, MeshKit.PLASTER], [stone, MeshKit.STONE], [stone.darkened(0.15), MeshKit.STONE], [stone.darkened(0.3), MeshKit.STONE],
		[iron, MeshKit.METAL], [iron.darkened(0.3), MeshKit.METAL]]
	# пол из досок (полосы разного тона), потолок с балками
	for i in int(W / 0.5):
		var x0 := -W * 0.5 + i * 0.5
		k.box(Vector3(x0 + 0.25, -0.2, 0), Vector3(0.49, 0.2, D), wood if i % 3 != 1 else wood_l.darkened(0.15), 0.0, false, null, 1.0)
	k.box(Vector3(0, H, 0), Vector3(W, 0.2, D), wood_d)
	for i in 7:
		var bx := -W * 0.5 + 1.0 + i * 2.0
		k.box(Vector3(bx, H - 0.3, 0), Vector3(0.28, 0.3, D), wood_d)
	k.box(Vector3(0, H - 0.25, 0), Vector3(W, 0.25, 0.3), wood_d)
	# стены: внизу — обшивка досками, выше — штукатурка между брусьями
	for side in [[Vector3(0, 0, -D * 0.5 - 0.15), Vector3(W + 0.6, H, 0.3)], [Vector3(-W * 0.5 - 0.15, 0, 0), Vector3(0.3, H, D)], [Vector3(W * 0.5 + 0.15, 0, 0), Vector3(0.3, H, D)]]:
		k.box(side[0], side[1], plaster)
	# южная стена с проёмом двери
	var dw := 1.7
	var dh := 2.5
	k.box(Vector3(-(W + dw) * 0.25 - 0.15, 0, D * 0.5 + 0.15), Vector3((W - dw) * 0.5 + 0.3, H, 0.3), plaster)
	k.box(Vector3((W + dw) * 0.25 + 0.15, 0, D * 0.5 + 0.15), Vector3((W - dw) * 0.5 + 0.3, H, 0.3), plaster)
	k.box(Vector3(0, dh, D * 0.5 + 0.15), Vector3(dw, H - dh, 0.3), plaster)
	# дверь (закрыта — выходим кнопкой) и косяки
	k.box(Vector3(0, 0, D * 0.5 + 0.22), Vector3(dw, dh, 0.1), wood_d)
	for i in 4:
		k.box(Vector3(-dw * 0.5 + 0.2 + i * 0.43, 0.05, D * 0.5 + 0.16), Vector3(0.36, dh - 0.1, 0.02), wood)
	k.box(Vector3(0.6, 1.1, D * 0.5 + 0.12), Vector3(0.08, 0.08, 0.06), iron)
	k.box(Vector3(-dw * 0.5 - 0.1, 0, D * 0.5 + 0.05), Vector3(0.2, dh + 0.15, 0.2), wood_d)
	k.box(Vector3(dw * 0.5 + 0.1, 0, D * 0.5 + 0.05), Vector3(0.2, dh + 0.15, 0.2), wood_d)
	k.box(Vector3(0, dh, D * 0.5 + 0.05), Vector3(dw + 0.4, 0.2, 0.2), wood_d)
	# обшивка понизу и брусья
	for wl in [[Vector3(0, 0, -D * 0.5 + 0.02), Vector3(W, 1.1, 0.06)], [Vector3(-W * 0.5 + 0.02, 0, 0), Vector3(0.06, 1.1, D)], [Vector3(W * 0.5 - 0.02, 0, 0), Vector3(0.06, 1.1, D)]]:
		k.box(wl[0], wl[1], wood)
	for i in 6:
		var px := -W * 0.5 + 0.2 + i * (W - 0.4) / 5.0
		k.box(Vector3(px, 0, -D * 0.5 + 0.05), Vector3(0.22, H, 0.12), wood_d)
	for i in 4:
		var pz := -D * 0.5 + 0.2 + i * (D - 0.4) / 3.0
		k.box(Vector3(-W * 0.5 + 0.05, 0, pz), Vector3(0.12, H, 0.22), wood_d)
		k.box(Vector3(W * 0.5 - 0.05, 0, pz), Vector3(0.12, H, 0.22), wood_d)
	k.box(Vector3(0, 1.1, -D * 0.5 + 0.06), Vector3(W, 0.12, 0.12), wood_d)
	# окна-ниши с тёплым светом (снаружи их не видно — зал отдельно от города)
	for wx in [-4.5, 4.5]:
		k.box(Vector3(wx, 1.6, -D * 0.5 + 0.03), Vector3(1.1, 1.2, 0.04), Color("#ffcf7a"), 0.0, true)
		k.box(Vector3(wx, 2.18, -D * 0.5 + 0.06), Vector3(0.06, 0.06, 0.04), wood_d)
		k.box(Vector3(wx, 1.6, -D * 0.5 + 0.06), Vector3(0.06, 1.2, 0.04), wood_d)
		k.box(Vector3(wx, 1.5, -D * 0.5 + 0.12), Vector3(1.4, 0.08, 0.2), wood_d)
	# прилавок вдоль северной стены, за ним полки с бутылками и бочонок с краном
	k.box(Vector3(-2.6, 0, -2.7), Vector3(5.2, 1.05, 0.7), wood_d, 0.0, false, wood_l)
	for i in 6:
		k.box(Vector3(-5.0 + i * 0.95, 0.1, -2.33), Vector3(0.6, 0.8, 0.04), wood)
	k.box(Vector3(-2.6, 1.05, -2.7), Vector3(5.4, 0.08, 0.85), wood_l)
	for sh in 2:
		var sy := 1.35 + sh * 0.65
		k.box(Vector3(-2.6, sy, -D * 0.5 + 0.25), Vector3(4.6, 0.06, 0.4), wood)
		for b in 9:
			var col: Color = [Color("#3a6b4a"), Color("#7a3a2a"), Color("#c9a25a"), Color("#4a5a7a")][(b + sh) % 4]
			k.cyl(Vector3(-4.6 + b * 0.5, sy + 0.06, -D * 0.5 + 0.28), 0.07, 0.07, 0.24, col, 8)
			k.cyl(Vector3(-4.6 + b * 0.5, sy + 0.3, -D * 0.5 + 0.28), 0.025, 0.025, 0.09, col.darkened(0.3), 6)
	k.cyl(Vector3(-0.6, 1.13, -2.75), 0.28, 0.28, 0.5, wood, 12, false, wood_l)
	k.rod(Vector3(-0.6, 1.3, -2.47), Vector3(-0.6, 1.3, -2.35), 0.025, Color("#c9a25a"), 6)
	for m in 3:
		_mug(k, Vector3(-3.6 + m * 0.7, 1.13, -2.6))
	# очаг у восточной стены: каменная кладка, топка, дымоход, котёл на цепи
	var hx := W * 0.5 - 0.9
	k.box(Vector3(hx, 0, 0), Vector3(1.6, 1.5, 2.4), stone)
	k.box(Vector3(hx - 0.81, 0.05, 0), Vector3(0.04, 0.95, 1.3), Color("#1c1614"))
	k.box(Vector3(hx - 0.2, 1.5, 0), Vector3(1.9, 0.25, 2.7), stone.darkened(0.15))
	k.box(Vector3(hx + 0.1, 1.75, 0), Vector3(1.1, H - 1.75, 1.5), stone)
	for i in 8:
		var by := 0.2 + i * 0.18
		k.box(Vector3(hx - 0.81, by, -1.2 + (i % 2) * 0.1), Vector3(0.05, 0.02, 2.2), stone.darkened(0.3))
	k.ell(Vector3(hx - 0.35, 0.55, 0), Vector3(0.32, 0.26, 0.32), Basis(), iron.darkened(0.3))
	k.rod(Vector3(hx - 0.35, 0.8, 0), Vector3(hx - 0.35, 1.45, 0), 0.015, iron, 4)
	for lg in 3:
		k.rod(Vector3(hx - 0.6, 0.1, -0.35 + lg * 0.3), Vector3(hx - 0.1, 0.16, -0.3 + lg * 0.3), 0.06, Color("#5a3a22"), 6)
	# бочки в углу
	for bi in [[-W * 0.5 + 0.6, -D * 0.5 + 1.8], [-W * 0.5 + 0.6, -D * 0.5 + 2.75], [-W * 0.5 + 1.55, -D * 0.5 + 2.2], [-W * 0.5 + 0.6, -D * 0.5 + 2.27, 0.95]]:
		var y0: float = bi[2] if bi.size() > 2 else 0.0
		k.cyl(Vector3(bi[0], y0, bi[1]), 0.42, 0.42, 0.95, wood, 12, false, wood_l)
		for band in [0.12, 0.8]:
			k.cyl(Vector3(bi[0], y0 + band, bi[1]), 0.435, 0.435, 0.05, iron, 12)
	# столы со скамьями, кружки, миски, свечи
	for t in [[-3.0, 1.2], [0.6, 1.2], [3.4, -0.8], [3.0, 2.6]]:
		var tc := Vector3(t[0], 0, t[1])
		k.box(tc + Vector3(0, 0.72, 0), Vector3(1.9, 0.07, 0.95), wood_l)
		for lx in [-0.8, 0.8]:
			for lz in [-0.38, 0.38]:
				k.box(tc + Vector3(lx, 0, lz), Vector3(0.09, 0.72, 0.09), wood_d)
		for bz in [-0.78, 0.78]:
			k.box(tc + Vector3(0, 0.4, bz), Vector3(1.8, 0.06, 0.3), wood)
			for lx in [-0.75, 0.75]:
				k.box(tc + Vector3(lx, 0, bz), Vector3(0.08, 0.4, 0.24), wood_d)
		_mug(k, tc + Vector3(-0.4, 0.79, 0.15))
		_mug(k, tc + Vector3(0.5, 0.79, -0.2))
		k.cyl(tc + Vector3(0.05, 0.79, 0.05), 0.16, 0.12, 0.05, Color("#c8b89a"), 10)
		k.cyl(tc + Vector3(-0.1, 0.79, -0.2), 0.035, 0.035, 0.14, Color("#efe6cf"), 6, true)
		_box(tc + Vector3(0, 0.37, 0), Vector3(1.9, 0.74, 0.95))
		_box(tc + Vector3(0, 0.22, -0.78), Vector3(1.8, 0.44, 0.3))
		_box(tc + Vector3(0, 0.22, 0.78), Vector3(1.8, 0.44, 0.3))
	# висячие фонари
	for lp in [Vector3(-3.0, 3.2, 1.2), Vector3(2.0, 3.2, 0.5)]:
		k.rod(lp + Vector3(0, 0.3, 0), Vector3(lp.x, H - 0.3, lp.z), 0.012, iron, 4)
		k.box(lp + Vector3(0, -0.15, 0), Vector3(0.22, 0.3, 0.22), Color("#ffd27a"), 0.0, true)
		k.box(lp + Vector3(0, 0.15, 0), Vector3(0.28, 0.05, 0.28), iron)
	# вывеска над прилавком
	k.box(Vector3(-2.6, 2.9, -D * 0.5 + 0.1), Vector3(2.4, 0.55, 0.06), wood_d)
	k.box(Vector3(-2.6, 2.98, -D * 0.5 + 0.14), Vector3(2.1, 0.39, 0.02), Color("#c9a25a"))
	var mi := MeshInstance3D.new()
	mi.mesh = k.build(mats[0], mats[1])
	add_child(mi)
	# огонь в очаге: дрожащие языки из светящихся конусов
	var fk := MeshKit.new(2)
	for i in 5:
		var fz := -0.4 + i * 0.2
		fk.cyl(Vector3(hx - 0.45, 0.15, fz), 0.13, 0.0, 0.45 + 0.1 * (i % 2), Color("#ff9a3a"), 6, true)
	var fmi := MeshInstance3D.new()
	fmi.mesh = fk.build(mats[2], mats[2])
	add_child(fmi)
	fire_parts.append(fmi)
	_light(Vector3(hx - 0.9, 0.8, 0), Color(1.0, 0.6, 0.3), 3.0, 9.0)
	_light(Vector3(-3.0, 2.9, 1.2), Color(1.0, 0.8, 0.5), 1.6, 8.0)
	_light(Vector3(2.0, 2.9, 0.5), Color(1.0, 0.8, 0.5), 1.6, 8.0)
	_light(Vector3(-2.6, 2.6, -3.2), Color(1.0, 0.75, 0.45), 1.0, 6.0)
	# стены, пол, потолок, прилавок, очаг, бочки — твёрдые
	_box(Vector3(0, -0.1, 0), Vector3(W, 0.2, D))
	_box(Vector3(0, H + 0.1, 0), Vector3(W, 0.2, D))
	_box(Vector3(0, H * 0.5, -D * 0.5 - 0.15), Vector3(W + 0.6, H, 0.3))
	_box(Vector3(-W * 0.5 - 0.15, H * 0.5, 0), Vector3(0.3, H, D))
	_box(Vector3(W * 0.5 + 0.15, H * 0.5, 0), Vector3(0.3, H, D))
	_box(Vector3(0, H * 0.5, D * 0.5 + 0.2), Vector3(W + 0.6, H, 0.3))
	_box(Vector3(-2.6, 0.55, -2.7), Vector3(5.4, 1.1, 0.85))
	_box(Vector3(hx, 1.2, 0), Vector3(1.7, 2.4, 2.7))
	_box(Vector3(-W * 0.5 + 1.0, 0.5, -D * 0.5 + 2.3), Vector3(1.6, 1.0, 1.6))
	_spawn_people()

func _mug(k: MeshKit, p: Vector3) -> void:
	k.cyl(p, 0.055, 0.05, 0.14, Color("#8a6a48"), 8, false, Color("#e8dcc0"))
	k.rod(p + Vector3(0.06, 0.04, 0), p + Vector3(0.06, 0.11, 0), 0.012, Color("#6a4a30"), 4)

func _box(c: Vector3, sz: Vector3) -> void:
	var cs := CollisionShape3D.new()
	var bs := BoxShape3D.new()
	bs.size = sz
	cs.shape = bs
	cs.position = c
	body.add_child(cs)

func _light(p: Vector3, col: Color, e: float, r: float) -> void:
	var l := OmniLight3D.new()
	l.position = p
	l.light_color = col
	l.light_energy = e
	l.omni_range = r
	l.shadow_enabled = false
	add_child(l)
	lights.append(l)

func _spawn_people() -> void:
	for p in PATRONS:
		var w := origin + Vector3(p.lx, 0.0, p.lz)
		var d := {"name": p.name, "x": w.x / S, "y": w.z / S, "z": w.y / S, "lines": p.lines, "look": p.look}
		var n = main.add_npc(d)
		n.yaw = p.yaw
		n.rotation.y = p.yaw
		n.home_yaw = p.yaw
		if p.get("sit", false): n.pose = "sit"
		if p.get("role", "") == "keeper": n.set_meta("keeper", true)
		npcs.append(n)

## точка у двери изнутри (м) и дверь ли рядом
func door_in() -> Vector3:
	return origin + Vector3(0, 0.1, D * 0.5 - 1.0)

func near_door(p: Vector3) -> bool:
	return absf(p.y - origin.y) < 3.0 and Vector2(p.x - origin.x, p.z - (origin.z + D * 0.5)).length() < 1.9

func near_keeper(p: Vector3) -> bool:
	return absf(p.y - origin.y) < 3.0 and Vector2(p.x - (origin.x - 2.6), p.z - (origin.z - 2.0)).length() < 2.0 and absf(p.x - (origin.x - 2.6)) < 2.6

func update(dt: float, inside: bool) -> void:
	visible = inside
	for l in lights: l.visible = inside
	if not inside: return
	var t := Time.get_ticks_msec() * 0.001
	for f in fire_parts: f.scale = Vector3(1.0, 0.85 + 0.25 * sin(t * 13.0) * sin(t * 7.3), 1.0)
	lights[0].light_energy = 2.6 + 0.6 * sin(t * 11.0) * sin(t * 5.1)
	# гул голосов: кто-нибудь из посетителей что-то говорит
	chat_t -= dt
	if chat_t <= 0.0:
		chat_t = randf_range(7.0, 13.0)
		var who = npcs[1 + randi() % (npcs.size() - 1)]
		main.missions.sub_q.append({"key": "", "who": {"name": who.npc_name, "col": "#ffd9a0"}, "text": CHATTER[randi() % CHATTER.size()]})
