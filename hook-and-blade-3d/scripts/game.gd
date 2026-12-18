extends Node
## Общее состояние игры: данные мира и сюжета, время суток, сохранение, перевод координат.
## Мир и сюжет выгружены из веб-версии (пиксели). Здесь 1 пиксель = 1/15 метра:
## 2D (x, y, высота z) -> 3D (x·S, z·S, y·S).

const S := 1.0 / 15.0
const DAY := 480.0

var W: Dictionary = {}          # мир (world.json)
var STORY: Dictionary = {}      # CAST, ACTS, PROLOGUE, MISSIONS
var KINDS: Dictionary = {}      # виды Колоссов
var ground_tex: ImageTexture
var river_segs: Array = []      # [ax, ay, bx, by]

var solo_time: float = -1.0
var clock_t := DAY * 8.0 / 24.0
const DEFAULT_STATS := {"dummyHits": 0, "shards": 0, "kills": 0, "chests": 0}
const Gear = preload("res://scripts/gear.gd")
const DEFAULT_HERO := {"hp_bonus": 0, "rope": 0, "motor": 0, "xp": 0, "level": 1, "pts": 0, "weapons": {"blades": 0}, "weapon": "blades", "skills": {}, "upm": {}, "ammo": {}, "v2": true}
var stats := DEFAULT_STATS.duplicate(true)
var hero := DEFAULT_HERO.duplicate(true)
var flags := {}                 # открытые сундуки, увиденные места
var save_mission: Dictionary = {}
var settings := {"sens": 1.0, "quality": 1, "resolution": 0, "distance": 0,
	"volume": 70, "motion": true, "fps": false}
var autotest := false
var surf: TextureLayered   # массив текстур поверхностей — общий для всех материалов
var baking := false
var autoshot := ""

signal toast(text: String, sec: float)

# На телефоне показываем экран загрузки до распаковки карты и текстур.
var mobile_start: bool = OS.has_feature("android")

func _init() -> void:
	for a in OS.get_cmdline_user_args():
		if a == "--autotest": autotest = true
		if a == "--bake": baking = true
		if a.begins_with("--shot="): autoshot = a.substr(7)
		if a == "--mobile-start": mobile_start = true
	if baking or autotest: mobile_start = false
	if not mobile_start: load_world_data()

func load_world_data() -> void:
	if not W.is_empty(): return
	if mobile_start: settings.quality = 0
	W = _json("res://data/world.json")
	var frontier := preload("res://scripts/frontier.gd").new()
	frontier.extend(W, _json("res://data/frontier.json"))
	STORY = _json("res://data/story.json")
	KINDS = _json("res://data/colossi.json").KINDS
	var pts: Array = W.river
	for i in pts.size() - 1:
		river_segs.append([pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1]])
	preload("res://scripts/reaches.gd").new().extend(W, _json("res://data/reaches.json"), frontier, water_at)
	if not autotest and not baking: _load()
	settings.quality = clampi(int(settings.quality), 0, 2)

var _ground_small := false

func _load_ground() -> void:
	var small := int(settings.quality) == 0
	if ground_tex and small == _ground_small: return
	var meta: Dictionary = _json("res://data/ground.json")
	var raw := FileAccess.get_file_as_bytes("res://data/ground_low.bin" if small else "res://data/ground.bin")
	var divisor := 2 if small else 1
	var width := int(meta.w) / divisor
	var height := int(meta.h) / divisor
	var px := raw.decompress(width*height*4, FileAccess.COMPRESSION_DEFLATE)
	var ground_img := Image.create_from_data(width, height, false, Image.FORMAT_RGBA8, px)
	ground_tex = ImageTexture.create_from_image(ground_img)
	_ground_small = small

func prepare_surfaces() -> void:
	_load_ground()
	# Низкий профиль и запекание не используют массив. Решение о загрузке
	# принимается после проверки startup.txt, иначе повторный запуск тоже падает.
	if int(settings.quality) == 0 or baking or DisplayServer.get_name() == "headless":
		surf = null
		return
	if surf != null: return
	const ATLAS := "res://textures/surfaces.jpg"
	if OS.has_feature("windows") and RenderingServer.get_rendering_device() == null:
		# В Godot 4.3 драйвер OpenGL для Windows падает при загрузке S3TC-массива.
		# При запуске из исходников собираем слои из исходного атласа в памяти.
		var image := Image.new()
		if image.load_jpg_from_buffer(FileAccess.get_file_as_bytes(ATLAS)) == OK:
			var layers: Array[Image] = []
			var height := image.get_height() / 16
			for i in 16:
				var part := image.get_region(Rect2i(0, i * height, image.get_width(), height))
				part.generate_mipmaps()
				layers.append(part)
			var array := Texture2DArray.new()
			if array.create_from_images(layers) == OK:
				surf = array
				return
		settings.quality = 0
		return
	surf = load(ATLAS)

func view_range() -> int:
	var meters: int = int(settings.distance)
	if meters == 0: return [100, 190, 330][int(settings.quality)]
	return clampi(meters, 90, 330)

func _json(path: String) -> Variant:
	var t := FileAccess.get_file_as_string(path)
	var v: Variant = JSON.parse_string(t)
	if v == null:
		push_error("не читается " + path)
		return {}
	return v

# ---------- координаты ----------
static func p3(x: float, y: float, z: float = 0.0) -> Vector3:
	return Vector3(x * S, z * S, y * S)

static func col(hex: String) -> Color:
	return Color.html(hex)

# ---------- вода, стены, убежища (в пикселях, как в веб-версии) ----------
static func _seg_d(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
	var dx := bx - ax
	var dy := by - ay
	var l2 := dx * dx + dy * dy
	var t := 0.0 if l2 == 0.0 else clampf(((px - ax) * dx + (py - ay) * dy) / l2, 0.0, 1.0)
	return Vector2(px - ax - dx * t, py - ay - dy * t).length()

static func _in_rect(x: float, y: float, r: Dictionary) -> bool:
	return x >= r.x and x <= r.x + r.w and y >= r.y and y <= r.y + r.h

func water_at(x: float, y: float, m: float = 0.0) -> bool:
	for b in W.bridges:
		if _in_rect(x, y, b): return false
	if _in_rect(x, y, W.pier): return false
	for i in W.islands:
		if Vector2(x - i.x, y - i.y).length() < i.r - m: return false
	for l in W.lakes:
		var dx: float = (x - l.x) / (l.rx + m)
		var dy: float = (y - l.y) / (l.ry + m)
		if dx * dx + dy * dy < 1.0: return true
	for s in river_segs:
		if _seg_d(x, y, s[0], s[1], s[2], s[3]) < W.RIVER.hw + m: return true
	return false

func in_ring(x: float, y: float) -> bool:
	var R: Dictionary = W.RING
	return x > R.x0 and x < R.x1 and y > R.y0 and y < R.y1

func in_safe(x: float, y: float) -> bool:
	for z in W.safeZones:
		if Vector2(x - z.x, y - z.y).length() < z.r: return true
	return false

# ---------- время суток ----------
func day() -> int:
	return int(clock_t / DAY)

func hour() -> float:
	return fmod(clock_t / DAY, 1.0) * 24.0

func darkness() -> float:
	var h := hour()
	if h >= 6.0 and h < 19.0: return 0.0
	if h >= 19.0 and h < 21.0: return (h - 19.0) / 2.0
	if h >= 4.0 and h < 6.0: return 1.0 - (h - 4.0) / 2.0
	return 1.0

func is_night() -> bool:
	return darkness() > 0.5

func set_hour(h: float) -> void:
	var t := floorf(clock_t / DAY) * DAY + DAY * h / 24.0
	if t < clock_t: t += DAY
	clock_t = t

func clock_str() -> String:
	var h := hour()
	return "%02d:%02d" % [int(h), int(fmod(h, 1.0) * 6.0) * 10]

# ---------- прокачка ----------
signal xp_gained(n: int)
func gain_xp(n: int) -> void:
	hero.xp += n
	xp_gained.emit(n)
	while hero.xp >= Gear.xp_need(int(hero.level)):
		hero.xp -= Gear.xp_need(int(hero.level))
		hero.level += 1
		hero.pts += 1
		toast.emit("Новый уровень: %d! Очко навыка — в панели «Герой»" % hero.level, 3.0)

# ---------- сохранение ----------
const SAVE := "user://save3d.json"

const Store = preload("res://scripts/save_store.gd")
var save_notice := ""
var save_error := false

func save_game(mission_state: Dictionary) -> void:
	save_mission = mission_state
	if autotest or baking: return
	var d := {"clock": solo_time if solo_time >= 0.0 else clock_t, "stats": stats,
		"hero": hero, "flags": flags, "m": mission_state, "settings": settings}
	var error := Store.write(SAVE, d)
	if error != OK and not save_error:
		toast.emit("Не удалось сохранить игру. Проверь свободное место.", 4.5)
	if error == OK and save_error: toast.emit("Игра снова сохраняется", 2.0)
	save_error = error != OK

func _load() -> void:
	var v := Store.read_file(SAVE)
	if v.is_empty():
		v = Store.recover(SAVE)
		if not v.is_empty(): save_notice = "Прогресс восстановлен из резервной копии"
		elif FileAccess.file_exists(SAVE): save_notice = "Не удалось прочитать сохранение"
	if not v.is_empty(): restore(v)

func restore(v: Dictionary) -> void:
	clock_t = maxf(0.0, Store.number(v.get("clock"), DAY * 8.0 / 24.0))
	stats = DEFAULT_STATS.duplicate(true)
	for k in stats:
		stats[k] = maxi(0, int(Store.number(v.get("stats", {}).get(k))))
	# Сначала переносим данные старого формата. Иначе значение v2 по умолчанию
	# скроет отсутствие v2 в исходном файле, а бонус за уровень удвоится.
	hero = v.hero.duplicate(true)
	for k in ["xp", "pts", "rope", "hp_bonus", "motor"]:
		hero[k] = maxi(0, int(Store.number(hero.get(k))))
	hero.level = maxi(1, int(Store.number(hero.get("level"), 1)))
	Gear.migrate(hero)
	for k in ["skills", "upm"]:
		for item in (Gear.SKILLS if k == "skills" else Gear.UPM):
			if hero[k].has(item.id):
				hero[k][item.id] = clampi(int(Store.number(hero[k][item.id])), 0, item.max)
	for id in hero.weapons.keys():
		var w := Gear.weapon(id)
		if w.id != id:
			hero.weapons.erase(id)
			continue
		hero.weapons[id] = clampi(int(Store.number(hero.weapons[id])), 0, 3)
		if w.type == "ranged":
			hero.ammo[id] = clampi(int(Store.number(hero.ammo[id])), 0, int(w.mag))
	if not hero.weapon is String or not hero.weapons.has(hero.weapon): hero.weapon = "blades"
	if not hero.get("stowed") is bool: hero.stowed = false
	preload("res://scripts/inventory.gd").migrate(hero)
	var pos: Variant = hero.get("pos")
	if not Store.valid_point(pos) or pos[0] < 0 or pos[0] > W.W or pos[1] < 0 or pos[1] > W.H:
		hero.erase("pos")
	else:
		hero.pos = [pos[0], pos[1], clampf(Store.number(pos[2] if pos.size() > 2 else 0), 0.0, 3000.0)]
	if not hero.get("vitals") is Dictionary: hero.erase("vitals")
	flags = v.get("flags", {})
	if flags.has("soupDay"): flags.soupDay = int(Store.number(flags.soupDay, -1))
	if not Store.valid_point(flags.get("pin")): flags.erase("pin")
	save_mission = v.get("m", {})
	var options: Dictionary = v.get("settings", {})
	settings.sens = clampf(Store.number(options.get("sens"), 1), 0.4, 2.6)
	settings.quality = clampi(int(Store.number(options.get("quality"), settings.quality)), 0, 2)
	settings.resolution = int(Store.number(options.get("resolution")))
	if settings.resolution != 0: settings.resolution = clampi(settings.resolution, 30, 100)
	settings.distance = int(Store.number(options.get("distance")))
	settings.distance = 0 if settings.distance == 0 else clampi(settings.distance, 90, 330)
	settings.volume = clampi(int(Store.number(options.get("volume"), 70)), 0, 100)
	for k in ["motion", "fps"]:
		if options.get(k) is bool: settings[k] = options[k]

func reset_save() -> bool:
	if not autotest and Store.clear(SAVE) != OK:
		toast.emit("Не удалось очистить сохранение", 3.0)
		return false
	clock_t = DAY * 8.0 / 24.0
	solo_time = -1.0
	stats = DEFAULT_STATS.duplicate(true)
	hero = DEFAULT_HERO.duplicate(true)
	flags = {}
	save_notice = ""
	save_error = false
	save_game({})
	return true
