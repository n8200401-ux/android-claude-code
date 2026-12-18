extends Node3D
## Главный узел игры: собирает мир, героя, камеру, жителей, Колоссов,
## кат-сцены, задания и интерфейс и связывает их между собой.
## Правила взяты из веб-версии (main.js), единицы правил — пиксели мира.

const S := 1.0 / 15.0
const ROLL := ["walker", "walker", "crawler", "stalker", "leaper", "howler"]
const CELL := 700.0

const Trials = preload("res://scripts/flight_trials.gd")
var trials := Trials.new()
var nav := preload("res://scripts/navigation.gd").new()
const SoundBank = preload("res://scripts/sound_bank.gd")
var sfx: SoundBank
const Coop = preload("res://scripts/coop.gd")
var coop: Coop
var world: Node3D
var player: CharacterBody3D
var cam: Node3D
var hud: CanvasLayer
var cine: CanvasLayer
var missions: CanvasLayer
var sun: DirectionalLight3D
var env: Environment
var sky_mat: ShaderMaterial
var render_percent: int = 100
var _light_elapsed: float = 0.0
var _previous_inside: bool = false
var _frame_seconds: float = 0.0
var _frame_count: int = 0
var _fast_windows: int = 0
var _aim_frame: int = -1

var npcs: Array = []
var colossi: Array = []
var outer_zones: Array[Dictionary] = []
var scene_cols: Array = []
var hunted := false

var anchor_grid := {}             # Vector2i -> [Vector3]
var _anchors_cache: Array = []
var _anchors_frame := -1

var buff := {"dmg": 0.0, "wind": 0.0, "herb": 0.0}
const Pack = preload("res://scripts/inventory.gd")
const Gear = preload("res://scripts/gear.gd")
var proj: Node3D                  # снаряды
const FOOD := [
	{"id": "soup", "name": "Похлёбка", "text": "+20 здоровья. Раз в день — бесплатно", "cost": 0, "hp": 20},
	{"id": "bread", "name": "Хлеб с салом", "text": "+40 здоровья", "cost": 1, "hp": 40},
	{"id": "roast", "name": "Жаркое", "text": "+75 здоровья", "cost": 2, "hp": 75},
	{"id": "feast", "name": "Пир", "text": "Здоровье полное", "cost": 4, "hp": 9999},
]
var nums: Array = []
var pickups: Array = []           # осколки из поверженного Колосса: разлетаются и тянутся к герою
var chat_t := 14.0                # жители иногда сами заговаривают с героем
var interior: Node3D = null       # зал трактира (строится при первом входе)
var inside := false              # цифры урона, лечения и опыта: {pos, v, col, t, key, txt}
var lure = null                   # {x, y, t}
var scan_t := 0.0
var save_t := 0.0
var hitstop := 0.0
var cur_action = null
var roar_seen := false

# метки заданий в мире
var mark_pool: Array = []
var ring_pool: Array = []
var mark_mat: StandardMaterial3D

# автотест
var auto_t := 0.0
var auto_step := 0

var started := false
var splash: CanvasLayer

# Отдельный маркер запуска. Сохранение персонажа не трогаем.
const BOOT_FILE: String = "user://startup.txt"

func _stage(label: Label, title: String) -> void:
	label.text = "КРЮК И КЛИНОК\n\n" + title + "…"
	var marker: FileAccess = FileAccess.open(BOOT_FILE, FileAccess.WRITE)
	if marker != null:
		marker.store_string(title)
		marker.close()
	await get_tree().process_frame

func _ready() -> void:
	if G.baking:
		for q in 3:
			G.settings.quality = q
			var w = preload("res://scripts/world.gd").new()
			add_child(w)
			if w.bake(ProjectSettings.globalize_path("res://baked/q%d/" % q)) != OK:
				push_error("Не удалось записать участки мира")
				w.free()
				get_tree().quit(1)
				return
			w.free()
			print("BAKED q", q)
		if SoundBank.bake() != OK:
			push_error("Не удалось сохранить банк звуков")
			get_tree().quit(1)
			return
		print("BAKED sound")
		get_tree().quit()
		return
	# экран загрузки, пока строится мир
	splash = CanvasLayer.new()
	splash.layer = 20
	var bg := ColorRect.new()
	bg.color = Color("#1d1826")
	bg.set_anchors_preset(Control.PRESET_FULL_RECT)
	splash.add_child(bg)
	var lb := Label.new()
	lb.text = "КРЮК И КЛИНОК\n\nзагрузка…"
	lb.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	lb.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	lb.set_anchors_preset(Control.PRESET_FULL_RECT)
	lb.add_theme_font_size_override("font_size", 40)
	lb.add_theme_color_override("font_color", Color("#ffe08a"))
	splash.add_child(lb)
	add_child(splash)
	var interrupted: String = ""
	if G.mobile_start:
		get_viewport().disable_3d = true
		if FileAccess.file_exists(BOOT_FILE):
			interrupted = FileAccess.get_file_as_string(BOOT_FILE).left(40)
			if not interrupted.is_empty():
				lb.text = "Прошлая загрузка прервалась\n«%s»\nЗапускаю на низкой графике" % interrupted
				await get_tree().create_timer(2.5).timeout
		await _stage(lb, "Карта")
		G.load_world_data()
		if not interrupted.is_empty():
			G.settings.quality = 0
			G.settings.resolution = 0
			G.settings.distance = 0
		await _stage(lb, "Текстуры")
	G.prepare_surfaces()
	sfx = SoundBank.new()
	add_child(sfx)
	sfx.set_level(G.settings.volume * 0.01)
	if G.mobile_start: await _stage(lb, "Окружение")
	await get_tree().process_frame
	await get_tree().process_frame
	var t0 := Time.get_ticks_msec()
	_make_env()
	get_viewport().size_changed.connect(reset_resolution)
	reset_resolution()
	world = preload("res://scripts/world.gd").new()
	world.name = "World"
	add_child(world)
	proj = preload("res://scripts/projectiles.gd").new()
	proj.main = self
	add_child(proj)
	print("BUILD_MS ", Time.get_ticks_msec() - t0)
	_build_anchors()
	if G.mobile_start: await _stage(lb, "Герой")

	cam = preload("res://scripts/camera_rig.gd").new()
	cam.name = "Cam"
	add_child(cam)
	player = preload("res://scripts/player.gd").new()
	player.name = "Hero"
	player.main = self
	player.cam = cam
	player.world = world
	add_child(player)
	cam.target = player
	var start: Dictionary = G.W.start
	var pos: Array = G.hero.get("pos", [])
	# высота тоже сохраняется: сохранение на крыше или стене не должно загружать героя внутрь неё
	if pos.size() >= 2 and not G.autotest: player.set_px(pos[0], pos[1], float(pos[2]) + 2.0 if pos.size() >= 3 else 0.0)
	else: player.set_px(start.x, start.y, 0.0)
	cam.yaw = PI
	if not G.autotest: _restore_vitals()
	cam.snap()
	player.died.connect(_on_died)
	player.hurt.connect(func(_d: float):
		hud.hurt_flash = 0.5
		sound("hurt"))

	if G.mobile_start: await _stage(lb, "Жители")
	for d: Dictionary in G.W.npcs:
		add_npc(d)
		if G.mobile_start and npcs.size() % 4 == 0: await get_tree().process_frame
	if G.mobile_start: await _stage(lb, "Трактир и Колоссы")
	_build_interior()
	var i := 0
	for z: Dictionary in G.W.zones:
		if z.get("frontier", false):
			outer_zones.append(z)
			continue
		var kind: String = z.get("kind", "brute" if z.get("big", false) else ROLL[randi() % ROLL.size()])
		var c = _new_col(kind, z.x + randf_range(-200, 200), z.y + randf_range(-200, 200), z, i)
		c.keep_out()
		colossi.append(c)
		i += 1
		if G.mobile_start and i % 3 == 0: await get_tree().process_frame

	if G.mobile_start: await _stage(lb, "Интерфейс")
	cine = preload("res://scripts/cine.gd").new()
	cine.main = self
	cine.CAST = G.STORY.CAST
	add_child(cine)
	missions = preload("res://scripts/missions.gd").new()
	missions.main = self
	missions.cine = cine
	add_child(missions)
	coop = Coop.new()
	coop.main = self
	add_child(coop)
	nav.setup(self)
	hud = preload("res://scripts/hud.gd").new()
	hud.main = self
	hud.player = player
	add_child(hud)
	G.toast.connect(func(t: String, sec: float): toast(t, sec))
	G.xp_gained.connect(func(n: int):
		if player and n > 0: add_num(player.global_position + Vector3(0, 2.2, 0), "+%d опыта" % n, Color("#c9a7ff")))

	mark_mat = StandardMaterial3D.new()
	mark_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mark_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	mark_mat.blend_mode = BaseMaterial3D.BLEND_MODE_ADD
	mark_mat.cull_mode = BaseMaterial3D.CULL_DISABLED
	mark_mat.vertex_color_use_as_albedo = true
	mark_mat.albedo_color = Color(1, 1, 1, 0.55)
	if G.autoshot.find("gal") >= 0 or G.autoshot.find("pose") >= 0 or G.autoshot.find("climb") >= 0 or G.autoshot.find("survey") >= 0 or G.autoshot.find("gait") >= 0 or G.autoshot.find("arms") >= 0 or G.autoshot.find("tavern") >= 0:
		missions.started = true
		G.set_hour(12.0)
	_update_light(0.0)
	if G.mobile_start:
		await _stage(lb, "Первый кадр")
		get_viewport().disable_3d = false
		await RenderingServer.frame_post_draw
		DirAccess.remove_absolute(ProjectSettings.globalize_path(BOOT_FILE))
	splash.queue_free()
	started = true
	if not G.save_notice.is_empty():
		toast(G.save_notice, 5.0)
		G.save_notice = ""
	print("READY_MS ", Time.get_ticks_msec() - t0)

# ---------- окружение: небо, солнце, туман ----------
func _make_env() -> void:
	sun = DirectionalLight3D.new()
	sun.light_color = Color(1.0, 0.96, 0.88)
	sun.light_energy = 0.8
	var quality: int = int(G.settings.get("quality", 1))
	var atlas: int = 4096 if quality == 2 else 2048
	if G.mobile_start: atlas = [256, 1024, 2048][quality]
	RenderingServer.directional_shadow_atlas_set_size(atlas, true)
	sun.shadow_enabled = quality > 0
	sun.directional_shadow_max_distance = 90.0 if quality == 2 else 54.0
	sun.directional_shadow_mode = DirectionalLight3D.SHADOW_PARALLEL_2_SPLITS
	# мягкий край и смещение по нормали — без «пилы» от карнизов на стенах
	sun.shadow_blur = 1.3
	sun.shadow_normal_bias = 1.6
	sun.shadow_bias = 0.06
	sun.directional_shadow_blend_splits = true
	sun.rotation = Vector3(deg_to_rad(-48), deg_to_rad(-35), 0)
	add_child(sun)
	var we := WorldEnvironment.new()
	env = Environment.new()
	var sky := Sky.new()
	sky_mat = ShaderMaterial.new()
	if quality == 0:
		sky_mat.shader = preload("res://shaders/sky_low.gdshader")
		sky.radiance_size = Sky.RADIANCE_SIZE_32
		env.reflected_light_source = Environment.REFLECTION_SOURCE_DISABLED
		get_viewport().msaa_3d = Viewport.MSAA_DISABLED
	else:
		sky_mat.shader = preload("res://shaders/sky.gdshader")
		get_viewport().msaa_3d = Viewport.MSAA_DISABLED if G.mobile_start else Viewport.MSAA_2X
	sky.sky_material = sky_mat
	env.background_mode = Environment.BG_SKY
	env.sky = sky
	env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.ambient_light_color = Color(0.36, 0.37, 0.48)
	env.ambient_light_energy = 1.0
	env.fog_enabled = true
	env.fog_light_color = Color(0.78, 0.85, 0.9)
	env.fog_density = 0.76 / G.view_range() if quality == 0 else [0.005, 0.0034, 0.0016][quality]
	env.fog_sky_affect = 0.0
	env.tonemap_mode = Environment.TONE_MAPPER_LINEAR
	we.environment = env
	add_child(we)

func _update_light(dt: float) -> void:
	_light_elapsed += dt
	if int(G.settings.quality) == 0 and dt > 0.0 and _light_elapsed < 0.2 and inside == _previous_inside: return
	_light_elapsed = 0.0
	_previous_inside = inside
	var dk := G.darkness()
	var h := G.hour()
	# солнце ходит по небу днём, ночью свет — лунный
	var day_k := clampf((h - 6.0) / 13.0, 0.0, 1.0)
	var elev := lerpf(28.0, 62.0, sin(day_k * PI))
	sun.rotation = Vector3(deg_to_rad(-lerpf(elev, 50.0, dk)), deg_to_rad(lerpf(-80.0, 40.0, day_k)), 0)
	var eve := clampf(1.0 - absf(h - 19.0) / 1.6, 0.0, 1.0) + clampf(1.0 - absf(h - 5.5) / 1.2, 0.0, 1.0)
	var sc := Color(1.0, 0.96, 0.88).lerp(Color(1.0, 0.66, 0.42), clampf(eve, 0.0, 1.0) * (1.0 - dk))
	sun.light_color = sc.lerp(Color(0.55, 0.64, 0.95), dk)
	sun.light_energy = lerpf(0.65, 0.22, dk)
	env.ambient_light_color = Color(0.345, 0.38, 0.475).lerp(Color(0.13, 0.15, 0.26), dk)
	env.fog_light_color = Color(0.78, 0.85, 0.9).lerp(Color(0.86, 0.62, 0.5), eve * 0.4 * (1.0 - dk)).lerp(Color(0.08, 0.1, 0.18), dk)
	sky_mat.set_shader_parameter("sun_dir", sun.global_transform.basis.z)
	sky_mat.set_shader_parameter("night", dk)
	sky_mat.set_shader_parameter("top_col", Color(0.19, 0.47, 0.76).lerp(Color(0.05, 0.06, 0.15), dk))
	var horizon := Color("#b2d0df").lerp(Color("#ffb073"), eve * .86 * (1.0 - dk)).lerp(Color("#22294b"),dk)
	sky_mat.set_shader_parameter("hor_col", horizon)
	world.ground_material.set_shader_parameter("horizon", horizon)
	RenderingServer.global_shader_parameter_set("night_k", dk)
	if inside:
		# в зале — только огонь и фонари, солнце не светит сквозь потолок
		sun.light_energy = 0.0
		env.ambient_light_color = Color(0.34, 0.26, 0.2)

# ---------- зацепки ----------
func _build_anchors() -> void:
	for a in G.W.anchors:
		var k := Vector2i(int(floor(a[0] / CELL)), int(floor(a[1] / CELL)))
		if not anchor_grid.has(k): anchor_grid[k] = []
		anchor_grid[k].append(G.p3(a[0], a[1], a[2]))

func anchor_points() -> Array:
	var f := Engine.get_physics_frames()
	if f == _anchors_frame: return _anchors_cache
	_anchors_frame = f
	_anchors_cache = []
	var p: Vector2 = player.px()
	var ck := Vector2i(int(floor(p.x / CELL)), int(floor(p.y / CELL)))
	var reach := ceili(float(player.stats().hook_range) / (S * CELL))
	for dx in range(-reach, reach + 1):
		for dy in range(-reach, reach + 1):
			for v in anchor_grid.get(ck + Vector2i(dx, dy), []):
				_anchors_cache.append([v, null, 1.0])
	if trials.active(): _anchors_cache.append([trials.target(), null, .08])
	var pp := player.global_position
	for c in colossi:
		if not c.alive or c.state == "dying": continue
		if c.global_position.distance_to(pp) > 90.0: continue
		_anchors_cache.append([c.core.global_position, c.core, .12])
		_anchors_cache.append([c.neck.global_position, c.neck, .32])
		for n in c.thighs + c.shins + c.uarms + c.farms:
			_anchors_cache.append([n.global_position, n, .55])
	return _anchors_cache

# ---------- жители и Колоссы ----------
func add_npc(d: Dictionary):
	var n = preload("res://scripts/npc.gd").new()
	add_child(n)
	n.setup(d)
	npcs.append(n)
	return n

func remove_npc(n) -> void:
	npcs.erase(n)
	if is_instance_valid(n): n.queue_free()

func _new_col(kind: String, x: float, y: float, zone: Dictionary, id: int):
	var c = preload("res://scripts/colossus.gd").new()
	add_child(c)
	c.setup(kind, x, y, zone, id)
	return c

func spawn_col(kind: String, x: float, y: float, tag: String, hunt: bool, hp_mul: float):
	var id := 0
	for c in colossi: id = maxi(id, c.id + 1)
	var c = _new_col(kind, x + randf_range(-40, 40), y + randf_range(-40, 40), {"x": x, "y": y, "r": 320}, id)
	c.tag = tag
	c.once = true
	c.hunt = hunt
	if hp_mul != 1.0:
		c.max_hp = round(c.max_hp * hp_mul)
		c.hp = c.max_hp
	c.keep_out()
	c.sync()
	colossi.append(c)
	return c

func despawn(prefix: String) -> void:
	for c in colossi:
		if c.tag.begins_with(prefix) and c.alive:
			c.alive = false
			c.once = true
			c.state = "wander"

func scene_colossus(kind: String, x: float, y: float, a: float):
	var c = _new_col(kind, x, y, {"x": x, "y": y, "r": 10}, -1)
	c.x = x
	c.y = y
	c.a = a
	c.scene = true
	c.state = "wander"
	c.st = 0.0
	c.sync()
	scene_cols.append(c)
	return c

func scene_fire(x: float, y: float) -> Node3D:
	var n := Node3D.new()
	n.position = G.p3(x, y)
	for k in 5:
		var mi := MeshInstance3D.new()
		var cm := CylinderMesh.new()
		cm.top_radius = 0.0
		cm.bottom_radius = randf_range(0.6, 1.3)
		cm.height = randf_range(1.6, 3.4)
		cm.radial_segments = 7
		cm.rings = 1
		mi.mesh = cm
		mi.material_override = world.mat_fire
		mi.position = Vector3(randf_range(-2, 2), cm.height * 0.5, randf_range(-1.4, 1.4))
		mi.set_meta("base", mi.position.y)
		n.add_child(mi)
	var l := OmniLight3D.new()
	l.light_color = Color(1.0, 0.6, 0.3)
	l.light_energy = 2.5
	l.omni_range = 14.0
	l.position.y = 2.0
	n.add_child(l)
	n.set_meta("fire", true)
	add_child(n)
	return n

func scene_light(x: float, y: float, r: float) -> Node3D:
	var l := OmniLight3D.new()
	l.light_color = Color(1.0, 0.8, 0.5)
	l.light_energy = 1.6
	l.omni_range = maxf(6.0, r * S * 1.4)
	l.position = G.p3(x, y, 40)
	add_child(l)
	return l

# ---------- связи для кат-сцен и заданий ----------
func set_clock(h: float) -> void:
	G.set_hour(h)

func shake(n: float) -> void:
	if G.settings.motion: cam.shake = maxf(cam.shake, n)

func sound(key: String) -> void:
	sfx.cue(key)

func toast(t: String, sec := 2.4) -> void:
	if hud: hud.toast(t, sec)

func on_cine(on: bool) -> void:
	if on:
		if inside: leave_tavern()
		player.interrupt_attack()
		if not coop.guest: _remember_player()
		hud._release_all()
		player.in_hook = false
		player.in_climb = false
		player.stop_rope()
		player.detach(false)
	else:
		cam.override = false
		cam.snap()

func _restore_vitals() -> void:
	var v: Dictionary = G.hero.get("vitals", {})
	player.hp = clampf(G.Store.number(v.get("hp"), player.max_hp()), 0.01, player.max_hp())
	player.gas = clampf(G.Store.number(v.get("gas"), player.steam_max()), 0, player.steam_max())
	player.tanks = clampi(int(G.Store.number(v.get("tanks"), player.max_tanks())), 0, player.max_tanks())
	cam.yaw = G.Store.number(v.get("yaw"), PI)

func _remember_player() -> void:
	var p: Vector2 = player.px()
	G.hero.pos = [p.x, p.y, maxf(0.0, player.pz())]
	G.hero.vitals = {"hp": player.hp, "gas": player.gas, "tanks": player.tanks, "yaw": cam.yaw}
	if inside: G.hero.pos = [G.W.tavern.door.x, G.W.tavern.door.y + 24.0, 0.0]
	if player.mode == "dead":
		var safe := nearest_safe()
		G.hero.pos = [safe.x, safe.y, 0.0]
		G.hero.vitals = {"tanks": maxi(1, player.tanks)}

func save() -> void:
	# У гостя есть своя точка возвращения, у сцен — временная постановка героя.
	if not coop.guest and not cine.active: _remember_player()
	G.save_game(missions.serialize())

# На низком целимся в высоту до 405 пикселей, на среднем до 810.
# Масштабируется только 3D. Разрешение интерфейса и координаты прицела не меняются.
func _default_resolution() -> int:
	var height: int = maxi(1, get_window().size.y)
	match int(G.settings.quality):
		0: return clampi(floori(100.0 * 405.0 / height), 30, 55)
		1: return clampi(floori(100.0 * 810.0 / height), 55, 80)
	return 100

func _apply_resolution(percent: int) -> void:
	render_percent = clampi(percent, 30, 100)
	get_viewport().scaling_3d_scale = render_percent * 0.01

func reset_resolution() -> void:
	_frame_seconds = 0.0
	_frame_count = 0
	_fast_windows = 0
	var percent: int = int(G.settings.resolution)
	_apply_resolution(_default_resolution() if percent == 0 else percent)

func adjust_resolution(step: int) -> void:
	G.settings.resolution = clampi(render_percent + step, 30, 100) if step != 0 else 0
	reset_resolution()

func adjust_distance(step: int) -> void:
	G.settings.distance = clampi(G.view_range() + step, 90, 330) if step != 0 else 0
	var meters: int = G.view_range()
	for chunk: MeshInstance3D in world.chunk_nodes:
		chunk.visibility_range_end = meters
	world.stream_at(cam.camera.global_position, true)
	world.ground_material.set_shader_parameter("view_range", float(meters))
	if int(G.settings.quality) == 0: env.fog_density = 0.76 / meters

func _adapt_resolution(dt: float) -> void:
	if not G.mobile_start or int(G.settings.quality) != 0 or int(G.settings.resolution) != 0: return
	if hud.blocked(): return
	_frame_seconds += minf(dt, 0.1)
	_frame_count += 1
	if _frame_seconds < 2.0: return
	# Не пересоздаём буфер из-за единичного длинного кадра. Возвращаем
	# детализацию только после нескольких стабильных интервалов.
	var fps: float = _frame_count / _frame_seconds
	_frame_count = 0
	_frame_seconds = 0.0
	_fast_windows = _fast_windows + 1 if fps > 38.0 and render_percent < _default_resolution() else 0
	if fps < 26.0 and render_percent > 30:
		_apply_resolution(render_percent - (10 if fps < 20.0 else 5))
	elif _fast_windows >= 3 and render_percent < _default_resolution():
		_apply_resolution(mini(render_percent + 5, _default_resolution()))
		_fast_windows = 0

func set_quality(q: int) -> void:
	if int(G.settings.get("quality", 1)) == q: return
	if coop.room.socket != null: return
	G.settings.quality = q
	G.settings.resolution = 0
	G.settings.distance = 0
	save()
	toast("Перестраиваю мир…", 2.0)
	await get_tree().process_frame
	get_tree().reload_current_scene()

# ---------- кнопки ----------
func on_button(name: String, on: bool) -> void:
	if not started: return
	# отпускание кнопки проходит всегда — иначе «держит» прыжок/крюк после сцены или меню
	if hud.blocked() and on: return
	match name:
		"atk":
			if on: player.attack()
		"hook":
			player.in_hook = on
			if on: player.shoot_hook()
		"steam":
			if on: player.steam()
		"jump":
			player.in_climb = on
			if on: player.jump_or_climb_pressed()
		"act":
			if on and cur_action != null: do_action(cur_action)
		"menu":
			if on: hud.open_menu()
		"map":
			if on: hud.open_map()
		"hero":
			if on: hud.open_panel("hero")
		"swap":
			if on and not player.equip(G.hero.weapon): toast("Сейчас сменить нельзя", 1.2)
		"bag":
			if on: hud.open_bag()

func _unhandled_input(e: InputEvent) -> void:
	if not started: return
	if not (e is InputEventKey) or e.echo: return
	var on: bool = e.pressed
	if on and cine.active and not cine.log_open() and e.physical_keycode in [KEY_SPACE, KEY_ENTER]:
		cine.tap_line()
		return
	match e.physical_keycode:
		KEY_SPACE: on_button("jump", on)
		KEY_J, KEY_ENTER: on_button("atk", on)
		KEY_K: on_button("hook", on)
		KEY_L: on_button("steam", on)
		KEY_E: on_button("act", on)
		KEY_Q: on_button("swap", on)
		KEY_I:
			if on and hud.bag.visible: hud.close_panel()
			elif on: on_button("bag", true)
		KEY_H:
			if on and hud.panel_open: hud.close_panel()
			elif on: on_button("hero", true)
		KEY_M:
			if on and hud.map_open: hud.close_map()
			elif on: on_button("map", true)
		KEY_ESCAPE:
			if on: hud.back()

# ---------- кнопка «Использовать» ----------
# Маршруты не заменяют принятое задание и не сбрасывают его прогресс.
func trial_lock() -> String:
	if coop.room.socket != null: return "Полёты на время доступны вне комнаты."
	if inside: return "Выйди из трактира, чтобы начать полёт."
	if player.mode == "dead": return "Дождись возрождения."
	var step = missions.step_def()
	if step != null and step.t in ["follow", "escort", "kill", "boss", "survive", "carry", "items"]:
		return "Заверши текущий этап задания, чтобы начать полёт."
	return ""

func _flight_pos() -> Vector3:
	var p: Vector2 = player.px()
	return Vector3(p.x, p.y, player.pz())

func begin_trial(course: Dictionary) -> bool:
	if not trial_lock().is_empty() or course not in Trials.ROUTES: return false
	trials.select(course, _flight_pos())
	hud.toasts.clear()
	_anchors_frame = -1
	cur_action = null
	return true

func end_trial() -> void:
	trials.cancel()
	_anchors_frame = -1
	toast("Полёт завершён", 1.8)

func _flight_tick(dt: float) -> void:
	if not trials.active(): return
	if player.mode == "dead" or inside or coop.guest:
		trials.cancel()
		return
	var event := trials.advance(dt, _flight_pos(), G.flags)
	if event.is_empty(): return
	_anchors_frame = -1
	if not event.has("finish"):
		sound("pickup")
		if event.start: toast("Старт!", 1.0)
		return
	sound("bell")
	var result := "%s   ·   %.2f с" % [event.rank, event.time]
	if event.record: result += "   ·   Личный рекорд!"
	if event.shards > 0:
		G.stats.shards += event.shards
		G.gain_xp(event.xp)
		result += "   +%d ◆" % event.shards
	toast(result, 4.0)
	save()

func find_action():
	if cine.active or missions.busy(): return null
	if player.mode == "dead": return null
	if trials.active():
		if player.reload_t <= 0.0 and player.tanks > 0 and player.gas < 50.0 and player.mode != "climb":
			return {"kind": "reload", "label": "Сменить"}
		return null
	if inside:
		var gp: Vector3 = player.global_position
		if interior.near_door(gp): return {"kind": "exit", "label": "Выйти"}
		if interior.near_keeper(gp): return {"kind": "order", "label": "Заказать"}
		var pi2: Vector2 = player.px()
		for n in interior.npcs:
			if not n.has_meta("keeper") and Vector2(n.x - pi2.x, n.y - pi2.y).length() < 34.0:
				return {"kind": "talk", "n": n, "label": "Говорить"}
		return null
	var ma = null if coop.guest else missions.action()
	if ma != null: return ma
	var p: Vector2 = player.px()
	var z: float = player.pz()
	if player.mode == "ground":
		for n in npcs:
			if absf(z - n.z) < 20.0 and Vector2(n.x - p.x, n.y - p.y).length() < 60.0 and (not n.held or cine.kept.has(n)):
				if n.aid.begins_with("coach_"): return {"kind":"coach","label":"Ехать"}
				return {"kind": "talk", "n": n, "label": "Говорить"}
		for c in world.chests:
			if c.node.visible and absf(z - c.z) < 26.0 and Vector2(c.x - p.x, c.y - p.y).length() < 40.0:
				return {"kind": "chest", "c": c, "label": "Открыть"}
		for b in world.berries:
			if b.t <= 0.0 and z < 10.0 and Vector2(b.x - p.x, b.y - p.y).length() < 34.0:
				return {"kind": "berry", "b": b, "label": "Съесть"}
		var d: Dictionary = G.W.tavern.door
		if z < 4.0 and Vector2(d.x - p.x, d.y - p.y).length() < 40.0:
			return {"kind": "enter", "label": "Войти"}
		for pm in G.W.pumps:
			if z < 4.0 and Vector2(pm.x - p.x, pm.y + 8.0 - p.y).length() < 46.0:
				return {"kind": "pump", "label": "Накачать"}
		for h in G.W.havens:
			if z < 8.0 and Vector2(h.ax - p.x, h.ay - p.y).length() < 52.0:
				return {"kind": "haven", "h": h, "label": h.act}
	if player.reload_t <= 0.0 and player.tanks > 0 and player.gas < player.steam_max() * 0.6 and player.mode != "climb":
		return {"kind": "reload", "label": "Сменить"}
	return null

func do_action(a: Dictionary) -> void:
	var k: String = a.kind
	if k.begins_with("m-"):
		missions.do_action(a)
		return
	match k:
		"talk":
			var n = a.n
			n.face_to(player.px().x - n.x, player.px().y - n.y)
			if not coop.guest and missions.talk(n): return
			if n.npc_name == "Кузнец Гром":
				hud.open_panel("shop")
				return
			missions.sub_q.append({"key": "", "who": {"name": n.npc_name, "col": "#ffe08a"}, "text": n.next_line()})
		"coach": hud.open_panel("post")
		"chest":
			var c: Dictionary = a.c
			if not c.node.visible or G.flags.has("chest:" + str(c.id)): return
			c.node.visible = false
			G.flags["chest:" + str(c.id)] = true
			sound("chest")
			var n := 3 + randi() % 3
			G.stats.chests += 1
			G.stats.shards += n
			var key: String = Pack.RELICS[absi(hash(c.id)) % Pack.RELICS.size()]
			var carried: bool = Pack.add(G.hero,key)
			toast("+%d ◆   ·   %s%s" % [n, Pack.item(key).name, "" if carried else " — на складе у Грома"], 3.0)
			_burst(c.node.global_position + Vector3(0, 0.5, 0), Color("#ffe08a"), 16)
			G.gain_xp(Gear.XP.chest)
			save()
		"berry":
			var b: Dictionary = a.b
			b.t = 90.0
			b.node.visible = false
			if player.hp < player.max_hp():
				player.hp = minf(player.max_hp(), player.hp + 15.0)
				toast("Ягоды. Кисло, но полезно", 1.8)
			else: toast("Ягоды. Вкусно и бесполезно.", 1.6)
		"enter": enter_tavern()
		"exit": leave_tavern()
		"order": hud.open_panel("tavern")
		"tavern":
			if player.hp >= player.max_hp():
				toast("Трактир «Тёплый котёл». Сыт, спасибо.", 1.8)
			elif G.stats.shards < 1:
				player.hp = minf(player.max_hp(), player.hp + 20.0)
				toast("Похлёбка в долг: +20 здоровья", 1.8)
			else:
				G.stats.shards -= 1
				player.hp = player.max_hp()
				toast("Жаркое и квас за 1 осколок: здоровье полное", 2.0)
		"pump":
			if player.gas >= player.steam_max() and player.tanks >= player.max_tanks():
				toast("Баллоны и так полные", 1.4)
			else:
				player.gas = player.steam_max()
				player.tanks = player.max_tanks()
				player.reload_t = 1.2
				toast("Баллоны накачаны", 1.6)
		"reload":
			if player.tanks <= 0 or player.reload_t > 0.0: return
			player.tanks -= 1
			player.gas = player.steam_max()
			player.reload_t = 0.9
			toast("Баллон сменён (запасных: %d)" % player.tanks, 1.4)
		"haven": _use_haven(a.h)

func _use_haven(h: Dictionary) -> void:
	match h.id:
		"forge":
			buff.dmg = 180.0
			toast("Клинки заточены: +25% урона на 3 минуты", 2.4)
		"mill":
			buff.wind = 180.0
			toast("Попутный ветер: +20% к скорости на 3 минуты", 2.4)
		"doves":
			toast("Голуби облетели округу. Колоссы рядом — на мини-карте.", 2.6)
			buff["see"] = 90.0
		"tower":
			buff["see"] = 90.0
			toast("Отсюда видно всё: Колоссы на карте 90 секунд", 2.6)
		"herbs":
			player.hp = player.max_hp()
			buff.herb = 120.0
			toast("Горький отвар. Раны затягиваются на глазах (2 минуты)", 2.6)
		"well":
			if G.flags.get("springDay", -1) == G.day():
				toast("Вода вернётся завтра", 1.8)
				return
			G.flags.springDay = G.day()
			player.hp = player.max_hp()
			player.gas = player.steam_max()
			sound("pickup")
			toast("Родниковая вода восстановила здоровье и пар", 2.5)
			save()
		"post":
			hud.open_panel("post")
		"chapel":
			if coop.guest and G.is_night():
				toast("Время меняет хозяин комнаты", 2.0)
				return
			if not G.is_night():
				player.hp = minf(player.max_hp(), player.hp + 30.0)
				toast("Тишина и свечи. +30 здоровья", 2.2)
			else:
				G.set_hour(6.0)
				player.hp = player.max_hp()
				toast("Ты проспал до рассвета. Силы вернулись.", 2.6)
				save()
		"beacon":
			if coop.guest:
				toast("Маяк зажигает хозяин комнаты", 2.0)
				return
			lure = {"x": h.x, "y": h.y, "t": 60.0}
			toast("Костёр пылает: Колоссы вокруг идут на огонь (60 с)", 2.6)
		"junk":
			if G.flags.get("chestmap", false):
				toast("Карта тайников уже у тебя — открой карту", 1.8)
			elif G.stats.shards < 2:
				toast("Карта стоит 2 осколка", 1.8)
			else:
				G.stats.shards -= 2
				G.flags["chestmap"] = true
				toast("Старьёвщик продал карту: тайники отмечены на карте", 2.8)
				save()

# ---------- награды и бой ----------
func reward(m: Dictionary) -> void:
	sound("chest")
	var r: Dictionary = m.get("reward", {})
	if r.has("weapon"):
		if not G.hero.weapons.has(r.weapon):
			G.hero.weapons[r.weapon] = 0
			var w := Gear.weapon(r.weapon)
			if w.type == "ranged": G.hero.ammo[w.id] = int(w.mag)
			var carried: bool = Pack.add(G.hero,w.id)
			toast("%s — %s" % [w.name, "в рюкзаке" if carried else "на складе у Грома"], 3.0)
		else: G.stats.shards += 8
	if r.has("shards"): G.stats.shards += int(r.shards)
	if r.has("hp"):
		G.hero.hp_bonus += int(r.hp)
		player.hp = player.max_hp()
	if r.has("rope"): G.hero.rope += int(r.rope)
	if r.has("pts"): G.hero.pts += int(r.pts)
	for u in r.get("upm", []):
		var lvl: int = Gear.up(G.hero, u)
		var mx := 0
		for d in Gear.UPM:
			if d.id == u: mx = int(d.max)
		if lvl < mx: G.hero.upm[u] = lvl + 1
		else: G.stats.shards += 6
	G.gain_xp(Gear.XP.quest)
	toast("Задание выполнено! " + str(r.get("text", m.get("title", ""))), 3.4)
	save()

## расстояние (px) до ближайшей цели впереди героя — чтобы выпад не проносил мимо
func target_ahead(pp: Vector2, yaw: float) -> float:
	var best := INF
	var face := Vector2(-sin(yaw), -cos(yaw))
	for d in world.dummies:
		var v := Vector2(d.x - pp.x, d.y - pp.y)
		if v.length() < best and (v.length() < 14.0 or face.dot(v.normalized()) > 0.3): best = v.length()
	for c in colossi:
		if not c.alive: continue
		var cp: Vector3 = c.global_position
		var v := Vector2(cp.x / S - pp.x, cp.z / S - pp.y)
		if v.length() < best and face.dot(v.normalized()) > 0.3: best = v.length()
	return best

func _in_arc(p: Vector2, yaw: float, tx: float, ty: float, r: float, arc := 2.2) -> bool:
	var d := Vector2(tx - p.x, ty - p.y)
	if d.length() > r: return false
	if d.length() < 14.0: return true
	var face := Vector2(-sin(yaw), -cos(yaw))
	return absf(face.angle_to(d)) < arc * 0.5 + 0.3

## Удар ближнего боя: a = {r, arc, dmg, w} — дальность (px), ширина дуги, урон, оружие
func melee_hit(p, a: Dictionary) -> void:
	if a.is_empty(): return
	var w: Dictionary = a.w
	var pp: Vector2 = p.px()
	var pz: float = p.pz()
	var hit := false
	var core_hit := false
	var reach: float = a.r
	var arc: float = a.arc
	for d in world.dummies:
		if pz < 40.0 and _in_arc(pp, p.face_yaw, d.x, d.y, reach + 10.0, arc):
			dummy_hit(d)
			hit = true
	var speed: float = p.velocity.length()
	var base := Gear.damage(G.hero, float(a.dmg), w, buff.dmg > 0.0) * Gear.MELEE_3D
	for c in colossi:
		if not c.alive or c.state == "dying": continue
		var cp: Vector3 = c.core_pos()
		var cpx := Vector2(cp.x / S, cp.z / S)
		var cz := cp.y / S
		var part := ""
		if absf(pz - cz) < 70.0 and cpx.distance_to(pp) < 56.0 + c.H * 0.1: part = "core"
		elif pz < 70.0 and _in_arc(pp, p.face_yaw, c.x, c.y, reach + c.body_r() / S, arc): part = "leg"
		if part == "": continue
		hit = true
		if part == "core":
			core_hit = true
			# на скорости (с тросом) ядро режется глубже
			var fast := speed > 20.0
			var dmg: float = roundf(base * float(w.core) * (1.0 + speed / 40.0) * (1.5 if fast else 1.0))
			_burst(cp, Color("#4ff0d1"), 18)
			add_num(cp + Vector3(0, 1.0, 0), str(int(dmg)), Color("#4ff0d1"), "c%d" % c.get_instance_id())
			if fast: toast("Удар на скорости по ядру!", 1.2)
			if coop.hurt(c, "core", dmg): _kill(c)
		else:
			var dmg: float = roundf(base * float(w.leg))
			var hp3: Vector3 = p.global_position + Vector3(0, 1.0, 0) - p.model.global_transform.basis.z * 1.2
			_burst(hp3, Color("#f4f1fa"), 10)
			add_num(hp3 + Vector3(0, 1.4, 0), str(int(dmg)), Color("#fff3c4"), "l%d" % c.get_instance_id())
			var was: String = c.state
			coop.hurt(c, "leg", dmg)
			if c.state == "stagger" and was != "stagger": toast("Колосс рухнул на колено — бей в ядро!", 2.0)
	for n in npcs:
		if pz < 30.0 and Vector2(n.x - pp.x, n.y - pp.y).length() < reach + 14.0 and not n.held:
			missions.sub_q.append({"key": "", "who": {"name": n.npc_name, "col": "#ffb0a0"}, "text": ["Эй! Убери железку!", "Я гражданский! Гражданский я!", "Мама!", "Тренируйся на соломе, Стриж!"][randi() % 4]})
	if hit:
		sound("core" if core_hit else "hit")
		hitstop = 0.07 if w.id in ["great", "hammer"] else 0.05
		shake(6.0 if w.id in ["great", "hammer"] else 4.0)

func eat(f: Dictionary) -> void:
	if int(f.cost) == 0:
		if int(G.flags.get("soupDay", -1)) == G.day(): return
		G.flags["soupDay"] = G.day()
	elif G.stats.shards < int(f.cost): return
	G.stats.shards -= int(f.cost)
	var before: float = player.hp
	player.hp = minf(player.max_hp(), player.hp + float(f.hp))
	add_num(player.global_position + Vector3(0, 2.0, 0), "+%d" % int(player.hp - before), Color("#9be07a"))
	toast(str(f.name) + ": +%d здоровья" % int(player.hp - before), 1.8)

func _drop_shards(at: Vector3, n: int) -> void:
	var m := BoxMesh.new()
	m.size = Vector3(0.22, 0.22, 0.22)
	var mt := StandardMaterial3D.new()
	mt.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mt.albedo_color = Color("#4ff0d1")
	m.material = mt
	for i in n:
		var mi := MeshInstance3D.new()
		mi.mesh = m
		add_child(mi)
		mi.global_position = at
		var a := randf() * TAU
		pickups.append({"node": mi, "vel": Vector3(cos(a) * randf_range(3, 7), randf_range(6, 11), sin(a) * randf_range(3, 7)), "t": 0.0})

func _update_pickups(dt: float) -> void:
	var hp3: Vector3 = player.global_position + Vector3(0, 1.0, 0)
	for i in range(pickups.size() - 1, -1, -1):
		var pk: Dictionary = pickups[i]
		pk.t += dt
		var mi: MeshInstance3D = pk.node
		var v: Vector3 = pk.vel
		if pk.t < 0.9:
			v.y -= 18.0 * dt
			if mi.global_position.y < 0.15 and v.y < 0.0: v = Vector3(v.x * 0.5, -v.y * 0.35, v.z * 0.5)
		else:
			# тянутся к герою, всё быстрее
			var to := hp3 - mi.global_position
			v = v.lerp(to.normalized() * minf(40.0, 8.0 + pk.t * 18.0), minf(1.0, dt * 6.0))
		pk.vel = v
		mi.global_position += v * dt
		mi.rotate_y(dt * 6.0)
		if (pk.t > 0.9 and mi.global_position.distance_to(hp3) < 1.2) or pk.t > 8.0:
			G.stats.shards += 1
			sound("pickup")
			add_num(hp3 + Vector3(0, 1.0, 0), "+1 ◆", Color("#4ff0d1"), "shard")
			mi.queue_free()
			pickups.remove_at(i)

func _ambient_chat(dt: float) -> void:
	chat_t -= dt
	if chat_t > 0.0 or inside: return
	chat_t = randf_range(12.0, 20.0)
	var p: Vector2 = player.px()
	for n in npcs:
		if n.held or n.scarecrow or Vector2(n.x - p.x, n.y - p.y).length() > 200.0: continue
		if randf() < 0.5:
			missions.sub_q.append({"key": "", "who": {"name": n.npc_name, "col": "#ffe08a"}, "text": n.next_line()})
		return

func dummy_hit(d: Dictionary) -> void:
	d.wob = 1.0
	d.hits += 1
	G.stats.dummyHits += 1
	_burst(G.p3(d.x, d.y, 30), Color("#e0c160"), 10)

## выстрел героя
func shoot(p, w: Dictionary, dir: Vector3) -> void:
	proj.fire(p, w, dir)
	sound("gun" if w.id in ["shotgun", "musket"] else "shot")

## попадание снаряда
func shot_hit(c, part: String, dmg: float, pos: Vector3) -> void:
	sound("core" if part == "core" else "hit")
	dmg = maxf(1.0, dmg)
	if part == "core":
		_burst(pos, Color("#4ff0d1"), 4)
		add_num(pos + Vector3(0, 1.0, 0), str(int(dmg)), Color("#4ff0d1"), "c%d" % c.get_instance_id())
		if coop.hurt(c, "core", dmg): _kill(c)
	else:
		_burst(pos, Color("#e6e2f0"), 3)
		add_num(pos + Vector3(0, 1.0, 0), str(int(dmg)), Color("#fff3c4"), "l%d" % c.get_instance_id())
		var was: String = c.state
		coop.hurt(c, "leg", dmg)
		if c.state == "stagger" and was != "stagger": toast("Колосс рухнул на колено — бей в ядро!", 2.0)

## всплывающая цифра; одинаковый key за 0.15 с — складываем (дробь)
func add_num(pos: Vector3, txt: String, col: Color, key := "") -> void:
	if key != "":
		for n in nums:
			if n.key == key and n.t < 0.15 and n.txt.is_valid_int() and txt.is_valid_int():
				n.txt = str(int(n.txt) + int(txt))
				n.t = 0.0
				return
	nums.append({"pos": pos + Vector3(randf_range(-0.4, 0.4), 0, randf_range(-0.4, 0.4)), "txt": txt, "col": col, "t": 0.0, "key": key})

func burst(pos: Vector3, col: Color, n: int) -> void:
	_burst(pos, col, n)

## клуб дыма
func puff(pos: Vector3, r: float) -> void:
	if int(G.settings.get("quality", 1)) == 0: return
	var pr := CPUParticles3D.new()
	pr.one_shot = true
	pr.amount = 10
	pr.lifetime = 1.0
	pr.explosiveness = 0.9
	pr.emission_shape = CPUParticles3D.EMISSION_SHAPE_SPHERE
	pr.emission_sphere_radius = r * 0.5
	pr.direction = Vector3.UP
	pr.spread = 60.0
	pr.initial_velocity_min = 0.5
	pr.initial_velocity_max = 1.5
	pr.gravity = Vector3(0, 0.6, 0)
	pr.scale_amount_min = 1.0
	pr.scale_amount_max = 2.0
	var m := SphereMesh.new()
	m.radius = 0.25
	m.height = 0.5
	m.radial_segments = 6
	m.rings = 3
	var mt := StandardMaterial3D.new()
	mt.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mt.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	mt.albedo_color = Color(0.85, 0.83, 0.88, 0.45)
	m.material = mt
	pr.mesh = m
	pr.position = pos
	add_child(pr)
	pr.emitting = true
	get_tree().create_timer(1.6).timeout.connect(pr.queue_free)

func _kill(c) -> void:
	shake(10.0)
	var K: Dictionary = G.KINDS[c.kind]
	G.stats.kills += 1
	if not coop.guest: missions.defeated(c.tag)
	_drop_shards(c.core_pos(), int(K.shards))
	_burst(c.core_pos(), Color("#4ff0d1"), 30)
	toast("%s повержен! Собери осколки ядра" % K.name, 2.6)
	G.gain_xp(int(K.xp))

func _col_event(e: Dictionary) -> void:
	var p: Vector2 = player.px()
	var pz: float = player.pz()
	var d := Vector2(e.x - p.x, e.y - p.y).length()
	var calm: bool = cine.active or missions.busy() or inside
	match e.type:
		"stomp":
			if d < 900.0 and not calm: sound("stomp")
			if d < 900.0: shake(maxf(2.0, 14.0 - d / 60.0))
			if d < 900.0: _dust(G.p3(e.x, e.y), e.r * S)
			var k: float = (p.x - e.x) / e.r
			var m: float = (p.y - e.y) / (e.r * 0.75)
			if not calm and k * k + m * m < 1.0 and pz < 40.0: player.hurt_by(e.get("dmg", 25.0), G.p3(e.x, e.y))
		"swipe":
			var da := wrapf(atan2(p.y - e.y, p.x - e.x) - e.a, -PI, PI)
			if not calm and d < e.r and absf(da) < 1.3 and pz < e.h: player.hurt_by(e.get("dmg", 20.0), G.p3(e.x, e.y))
		"roar", "scream":
			if d < (1900.0 if e.type == "scream" else 800.0) and not calm: sound("roar")
			var kind: String = e.get("kind", "walker")
			var K: Dictionary = G.KINDS.get(kind, {})
			if e.type == "scream" and d < 1900.0:
				shake(maxf(3.0, 12.0 - d / 150.0))
				toast("Плакальщик воет — на зов идут все Колоссы вокруг!", 3.0)
			if d < 800.0:
				if K.has("tip") and not G.flags.get("seen:" + kind, false):
					G.flags["seen:" + kind] = true
					roar_seen = true
					toast(K.tip, 4.0)
				elif not roar_seen:
					roar_seen = true
					toast("Колосс тебя заметил! Беги, лезь повыше — или руби ноги.", 3.2)

# ---------- трактир изнутри ----------
## зал строится заранее: твёрдые стены и пол должны попасть в физику до того, как герой войдёт
func _build_interior() -> void:
	interior = preload("res://scripts/interior.gd").new()
	interior.main = self
	var d: Dictionary = G.W.tavern.door
	add_child(interior)
	interior.build(G.p3(d.x, d.y), [world.mat_toon, world.mat_glow, world.mat_fire])
	interior.update(0.0, false)

func enter_tavern() -> void:
	if interior == null: _build_interior()
	inside = true
	player.detach(false)
	player.stop_rope()
	player.velocity = Vector3.ZERO
	player.mode = "ground"
	player.global_position = interior.door_in()
	player.face_yaw = 0.0
	player.model.rotation.y = 0.0
	cam.yaw = 0.0
	cam.snap()
	toast("Трактир «Тёплый котёл». Тепло, шумно, пахнет жарким.", 2.6)

func leave_tavern() -> void:
	if not inside: return
	inside = false
	var d: Dictionary = G.W.tavern.door
	player.velocity = Vector3.ZERO
	player.set_px(d.x, d.y + 26.0, 0.0)
	player.face_yaw = PI
	player.model.rotation.y = PI
	cam.yaw = PI
	cam.snap()

## повозка: в любое уже знакомое безопасное место за 1 осколок
func travel(sp: Dictionary) -> void:
	if G.stats.shards < 1: return
	G.stats.shards -= 1
	player.set_px(sp.x, sp.y, 0.0)
	cam.snap()
	toast("Повозка довезла: " + str(sp.name), 2.2)
	save()

func nearest_safe() -> Dictionary:
	var p: Vector2 = player.px()
	var b: Dictionary = G.W.safePoints[0]
	var bd := INF
	for s in G.W.safePoints:
		var d := Vector2(s.x - p.x, s.y - p.y).length()
		if d < bd:
			bd = d
			b = s
	return b

func respawn() -> void:
	var b := nearest_safe()
	player.set_px(b.x, b.y, 0.0)
	player.hp = player.max_hp()
	player.gas = player.steam_max()
	player.tanks = maxi(player.tanks, 1)
	player.inv_t = 2.0
	cam.snap()
	toast("Очнулся: " + str(b.name), 2.2)

func _on_died() -> void:
	trials.cancel()
	if not coop.guest: missions.event("dead")
	toast("Ты погиб…", 2.0)

# ---------- эффекты ----------
func _burst(pos: Vector3, col: Color, n: int) -> void:
	if int(G.settings.get("quality", 1)) == 0: n = n / 2
	var pr := CPUParticles3D.new()
	pr.one_shot = true
	pr.emitting = false
	pr.amount = maxi(4, n)
	pr.lifetime = 0.5
	pr.explosiveness = 1.0
	pr.direction = Vector3.UP
	pr.spread = 180.0
	pr.initial_velocity_min = 3.0
	pr.initial_velocity_max = 8.0
	pr.gravity = Vector3(0, -9, 0)
	pr.scale_amount_min = 0.6
	pr.scale_amount_max = 1.2
	var m := BoxMesh.new()
	m.size = Vector3(0.12, 0.12, 0.12)
	var mt := StandardMaterial3D.new()
	mt.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mt.albedo_color = col
	m.material = mt
	pr.mesh = m
	pr.position = pos
	add_child(pr)
	pr.emitting = true
	get_tree().create_timer(1.2).timeout.connect(pr.queue_free)

func _dust(pos: Vector3, r: float) -> void:
	var pr := CPUParticles3D.new()
	pr.one_shot = true
	pr.amount = 24
	pr.lifetime = 0.9
	pr.explosiveness = 1.0
	pr.emission_shape = CPUParticles3D.EMISSION_SHAPE_RING
	pr.emission_ring_axis = Vector3.UP
	pr.emission_ring_radius = r * 0.6
	pr.emission_ring_inner_radius = r * 0.4
	pr.emission_ring_height = 0.1
	pr.direction = Vector3(0, 0.3, 0)
	pr.spread = 180.0
	pr.flatness = 0.8
	pr.initial_velocity_min = 4.0
	pr.initial_velocity_max = 9.0
	pr.damping_min = 6.0
	pr.damping_max = 8.0
	pr.scale_amount_min = 1.2
	pr.scale_amount_max = 2.4
	var m := SphereMesh.new()
	m.radius = 0.5
	m.height = 1.0
	m.radial_segments = 6
	m.rings = 3
	var mt := StandardMaterial3D.new()
	mt.albedo_color = Color(0.85, 0.8, 0.69, 0.6)
	mt.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	m.material = mt
	pr.mesh = m
	pr.position = pos + Vector3(0, 0.3, 0)
	add_child(pr)
	pr.emitting = true
	get_tree().create_timer(1.5).timeout.connect(pr.queue_free)

# ---------- метки заданий: столбы света и кольца ----------
func _pillar() -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	var cm := CylinderMesh.new()
	cm.top_radius = 0.5
	cm.bottom_radius = 0.9
	cm.height = 40.0
	cm.radial_segments = 10
	cm.rings = 1
	cm.cap_top = false
	cm.cap_bottom = false
	mi.mesh = cm
	var m := mark_mat.duplicate()
	mi.material_override = m
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	add_child(mi)
	return mi

func _ring() -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	var tm := TorusMesh.new()
	tm.inner_radius = 2.6
	tm.outer_radius = 3.1
	tm.rings = 24
	tm.ring_segments = 6
	mi.mesh = tm
	var material := StandardMaterial3D.new()
	material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	# Плотная лента остаётся золотой и на фоне неба. Вторая геометрия —
	# тёмная кромка с обеих сторон без наложения прозрачных поверхностей.
	var rim := MeshInstance3D.new()
	var edge := TorusMesh.new()
	edge.inner_radius = 2.50
	edge.outer_radius = 3.20
	edge.rings = 24
	edge.ring_segments = 6
	rim.mesh = edge
	var outline := StandardMaterial3D.new()
	outline.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	outline.cull_mode = BaseMaterial3D.CULL_FRONT
	outline.albedo_color = Color("#553822")
	rim.material_override = outline
	rim.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	mi.add_child(rim)
	mi.material_override = material
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	add_child(mi)
	return mi

func _world_marks(t: float) -> Array:
	var marks: Array = trials.marks() if trials.active() else ([] if coop.guest else missions.world_marks())
	if not trials.active() and not inside:
		for beacon in G.W.signals:
			if player.px().distance_squared_to(Vector2(beacon.x, beacon.y)) < 3000.0*3000.0:
				marks.append({"x":beacon.x,"y":beacon.y,"z":beacon.z,"kind":"beacon","lit":nav.lit(beacon)})
	var np := 0
	var ri := 0
	var pp := player.global_position
	for m in marks:
		var pos := G.p3(m.x, m.y, m.get("z", 0.0))
		if m.kind == "ring":
			if ri >= ring_pool.size(): ring_pool.append(_ring())
			var r: MeshInstance3D = ring_pool[ri]
			ri += 1
			r.visible = true
			r.position = pos
			r.rotation = Vector3(PI * .5, m.get("yaw", t * .6), 0)
			r.scale = Vector3.ONE * (1.4 if trials.active() else 1.0)
			var tint := Color("#ffcc52") if m.get("next", false) else Color("#80dbeb", .46)
			if m.get("finish", false): tint = Color("#63ffbd", 1.0 if m.next else .53)
			r.material_override.transparency = BaseMaterial3D.TRANSPARENCY_DISABLED if m.next else BaseMaterial3D.TRANSPARENCY_ALPHA
			r.get_child(0).visible = m.next
			r.material_override.albedo_color = tint
			continue
		if pos.distance_to(pp) > 380.0: continue
		if np >= mark_pool.size(): mark_pool.append(_pillar())
		var mi: MeshInstance3D = mark_pool[np]
		np += 1
		mi.visible = true
		mi.position = pos + Vector3(0, 20.0, 0)
		var col := Color("#ffe08a")
		if m.kind == "start": col = Color.html(m.col)
		elif m.kind == "area": col = Color("#ff7a5a")
		if m.kind == "beacon": col = Color("#45fadd") if m.lit else Color("#ffae42")
		col.a = 0.32 + 0.08 * sin(t * 3.0)
		mi.material_override.albedo_color = col
	for k in range(np, mark_pool.size()): mark_pool[k].visible = false
	for k in range(ri, ring_pool.size()): ring_pool[k].visible = false
	return marks

# ---------- кадр ----------
func _physics_process(dt: float) -> void:
	if not started: return
	if hud.paused():
		if G.autotest and hud.panel_open: _autotest(dt)
		return
	if hitstop > 0.0:
		hitstop -= dt
		return
	if not coop.guest: G.clock_t += dt
	for k in buff:
		if buff[k] > 0.0: buff[k] -= dt
	player.speed_mul = 1.2 if buff.wind > 0.0 else 1.0
	if buff.herb > 0.0 and player.mode != "dead": player.hp = minf(player.max_hp(), player.hp + 6.0 * dt)
	proj.update(dt)
	_update_pickups(dt)
	if not (trials.active() or missions.busy()): _ambient_chat(dt)
	if interior: interior.update(dt, inside)
	for i in range(nums.size() - 1, -1, -1):
		nums[i].t += dt
		if nums[i].t > 1.1: nums.remove_at(i)
	if lure != null:
		lure.t -= dt
		if lure.t <= 0.0: lure = null
	cine.update(dt)
	if not trials.active():
		if coop.guest: missions._tick_subs(dt)
		else: missions.update(dt)
	var busy: bool = cine.active or missions.busy()
	cur_action = find_action()

	if busy:
		player.in_move = Vector2.ZERO
		player.in_hook = false
	player.held = player.held if cine.active else false
	player.tick(dt)
	_flight_tick(dt)
	nav.tick()
	sfx.flight(dt, player.velocity.length() if not busy and player.mode in ["air", "hook"] else 0.0)
	if busy:
		player.aim_ok = false
	elif int(G.settings.quality) != 0 or _aim_frame != Engine.get_process_frames():
		_aim_frame = Engine.get_process_frames()
		player.find_target()

	# сквозь Колосса не пройти
	var pp: Vector3 = player.global_position
	for c in colossi:
		if not c.alive or c.state == "dying": continue
		if player.pz() > c.H * 0.7: continue
		var d := Vector2(pp.x - c.position.x, pp.z - c.position.z)
		var m: float = c.body_r()
		if d.length() < m and d.length() > 0.01:
			var v := d.normalized() * m
			player.global_position.x = c.position.x + v.x
			player.global_position.z = c.position.z + v.y

	# Колоссы
	var p: Vector2 = player.px()
	var pin := {"x": p.x, "y": p.y, "z": player.pz(), "dead": player.mode == "dead" or busy}
	var night := G.is_night()
	var dead_list := []
	var col_range: float = maxf(120.0, G.view_range())
	for c in colossi:
		if lure != null and c.alive and c.state == "wander" and Vector2(c.x - lure.x, c.y - lure.y).length() < 2600.0:
			c.wx = lure.x
			c.wy = lure.y
		if coop.guest:
			coop.smooth(c, dt)
		else:
			for e: Dictionary in c.think(dt, coop.target(c, pin) if coop.online else pin, night, colossi):
				coop.forward(e)
				_col_event(e)
		if not c.alive and c.once:
			dead_list.append(c)
			continue
		c.sync()
		var far: bool = c.global_position.distance_squared_to(cam.camera.global_position) > col_range * col_range
		c.visible = c.alive and not far
		if c.visible: c.animate(dt)
	for c in dead_list:
		colossi.erase(c)
		c.queue_free()
	for c in scene_cols.duplicate():
		if not is_instance_valid(c):
			scene_cols.erase(c)
			continue
		c.sync()
		c.animate(dt)

	# жители, чучела, ягоды
	var cp: Vector3 = cam.camera.global_position
	for n in npcs: n.tick(dt, p, cp)
	for d in world.dummies:
		d.wob *= exp(-3.0 * dt)
		d.node.rotation.z = sin(Time.get_ticks_msec() * 0.02) * d.wob * 0.25
	for b in world.berries:
		if b.t > 0.0:
			b.t -= dt
			if b.t <= 0.0: b.node.visible = true
	# огонь кат-сцен
	for f in cine.fires:
		if is_instance_valid(f):
			for ch in f.get_children():
				if ch is MeshInstance3D: ch.scale.y = 0.8 + 0.3 * sin(Time.get_ticks_msec() * 0.013 + ch.position.x * 5.0)
				elif ch is OmniLight3D: ch.light_energy = 2.2 + randf() * 0.8

	scan_t += dt
	if scan_t > 0.25 and not busy:
		scan_t = 0.0
		_scan()
	save_t += dt
	if save_t > 8.0:
		save_t = 0.0
		save()
	if G.autotest: _autotest(dt)

func _scan() -> void:
	if player.mode == "dead": return
	var p: Vector2 = player.px()
	# Новые зоны активируются по одной, за пределом видимости игрока.
	for i in range(-1 if coop.guest else outer_zones.size()-1,-1,-1):
		var zone: Dictionary = outer_zones[i]
		var center: Vector2 = Vector2(zone.x,zone.y)
		if p.distance_squared_to(center) > 3950.0 * 3950.0 and (not coop.online or (Vector2(coop.destination.x,coop.destination.z)/S).distance_squared_to(center) > 3950.0 * 3950.0): continue
		outer_zones.remove_at(i)
		var uid: int = 0
		for existing: Node in colossi: uid = maxi(uid,existing.id+1)
		var resident: Node = _new_col(zone.get("kind", ROLL[randi()%ROLL.size()]), zone.x, zone.y, zone, uid)
		resident.keep_out()
		colossi.append(resident)
		break
	for s in G.W.sites:
		var key := "site:" + str(s.name)
		if not G.flags.get(key, false) and Vector2(s.x - p.x, s.y - p.y).length() < s.r:
			G.flags[key] = true
			toast(("Безопасное место: " if s.get("safe", false) else "Место: ") + str(s.name), 2.6)
			G.gain_xp(Gear.XP.site)
	for sp in G.W.safePoints:
		if Vector2(sp.x - p.x, sp.y - p.y).length() < 320.0: G.flags["sp:" + str(sp.name)] = true
	if player.on_roof:
		G.flags["roof"] = true
		if not coop.guest and not trials.active(): missions.event("roof")

func _process(dt: float) -> void:
	if not started: return
	hud.sync_layers()
	if hud.paused(): return
	_adapt_resolution(dt)
	_update_light(dt)
	var busy: bool = cine.active
	cam.tick(dt, 0.0 if busy else player.velocity.length())
	world.stream_at(cam.camera.global_position)
	var t := Time.get_ticks_msec() * 0.001
	var marks := _world_marks(t)
	# сведения для интерфейса
	var p: Vector2 = player.px()
	var info := {}
	info.quest = {"title":"В гостях", "text":"Исследуйте мир и побеждайте Колоссов вместе"} if coop.guest else missions.current()
	var bs = missions.boss()
	if bs != null and Vector2(bs.x - p.x, bs.y - p.y).length() < 1800.0:
		info.boss = {"name": G.KINDS[bs.kind].name, "k": bs.hp / bs.max_hp}
	if trials.active():
		info.quest = trials.status()
		var target := trials.point(trials.index)
		info.targets = [Vector2(target.x, target.y)]
		info.marks = []
	else:
		info.marks = [] if coop.guest else missions.markers()
		info.targets = [] if coop.guest else missions.targets()
	var cl := []
	var see: bool = buff.get("see", 0.0) > 0.0
	for c in colossi:
		if c.alive and c.state != "dying" and (see or Vector2(c.x - p.x, c.y - p.y).length() < 1400.0):
			cl.append({"x": c.x, "y": c.y})
	info.colossi = cl
	var sm := []
	var cpos: Vector3 = cam.camera.global_position
	for m in marks:
		if m.kind == "beacon": continue
		if m.kind == "ring" and not m.get("next", false): continue
		var pos := G.p3(m.x, m.y, m.get("z", 0.0)) + Vector3(0, 3.0, 0)
		var dist := pos.distance_to(player.global_position)
		if m.kind == "start" and dist > 500.0: continue
		var col := Color("#ffe08a")
		if m.kind == "start": col = Color.html(m.col)
		if m.get("finish", false): col = Color("#63ffbd")
		sm.append({"pos": pos, "col": col, "letter": m.get("letter", ""), "dist": dist})
	for tv in info.targets:
		var pos := G.p3(tv.x, tv.y, 0.0) + Vector3(0, 3.0, 0)
		var dup := false
		for q in sm:
			if Vector2(q.pos.x, q.pos.z).distance_to(Vector2(pos.x, pos.z)) < 2.0: dup = true
		if not dup: sm.append({"pos": pos, "col": Color("#ffe08a"), "letter": "", "dist": pos.distance_to(player.global_position)})
	if nav.active() and not trials.active() and not inside:
		var pin := G.p3(nav.pin.x,nav.pin.y,nav.height + 36.0)
		sm.append({"pos":pin,"letter":"","personal":true,"col":nav.PIN,"dist":pin.distance_to(player.global_position)})
	info.screen_marks = sm
	info.action = cur_action.label if cur_action != null else ""
	hud.tick(dt, info)

func _notification(what: int) -> void:
	if what == NOTIFICATION_WM_GO_BACK_REQUEST and started: hud.back()
	if started and not G.autotest and what in [NOTIFICATION_APPLICATION_FOCUS_OUT, NOTIFICATION_APPLICATION_PAUSED]:
		hud._release_all()
		if not hud.blocked(): hud.open_menu()
	if what == NOTIFICATION_WM_CLOSE_REQUEST or what == NOTIFICATION_APPLICATION_PAUSED:
		if started:
			if what == NOTIFICATION_WM_CLOSE_REQUEST:
				sfx.stop_all()
				if coop.room.socket != null: coop.room.leave()
			save()

# ---------- автотест: проходит кусок игры и снимает экран ----------
func _shot(name: String) -> void:
	if G.autoshot == "" or DisplayServer.get_name() == "headless": return
	get_viewport().get_texture().get_image().save_png(G.autoshot + name + ".png")
	print("SHOT ", name)

var gallery: Array = []

func _gallery(dt: float) -> void:
	auto_t += dt
	if auto_step == 0:
		auto_step = 1
		missions.started = true
		var kinds: Array = G.KINDS.keys()
		var i := 0
		for kd in kinds:
			var c = scene_colossus(kd, 6000.0 + i * 260.0, 2000.0, PI * 0.5)
			c.state = "wander"
			gallery.append(c)
			i += 1
		player.set_px(6000.0, 2300.0)
		player.held = true
		cam.override = true
		hud.visible = false
		return
	var idx := int(auto_t / 1.2)
	if idx < gallery.size():
		var c = gallery[idx]
		var hm: float = c.H * S
		cam.ov_look = G.p3(c.x, c.y, c.H * 0.55)
		cam.ov_pos = G.p3(c.x + c.H * 0.35, c.y + c.H * 1.05, c.H * 0.75)
		if fmod(auto_t, 1.2) > 1.0 and not c.has_meta("shot"):
			c.set_meta("shot", true)
			_shot("g_" + c.kind)
	elif idx == gallery.size():
		# люди крупно
		player.set_px(6000.0, 2300.0)
		player.face_yaw = 0.0
		player.model.rotation.y = 0.2
		var hp3: Vector3 = player.global_position
		cam.ov_pos = hp3 + Vector3(1.0, 1.5, -2.6)
		cam.ov_look = hp3 + Vector3(0, 1.1, 0)
		if fmod(auto_t, 1.2) > 1.0 and not has_meta("hs"):
			set_meta("hs", true)
			_shot("g_hero")
	else:
		get_tree().quit()

## проверка поз: палатка, удар по кадрам, плащ на бегу и в полёте
var poses: Array = []
var faces: Array = []
func _poses(dt: float) -> void:
	auto_t += dt
	if auto_step == 0:
		auto_step = 1
		missions.started = true
		hud.visible = false
		cam.override = true
		player.held = true
		player.set_px(3246.0, 1500.0)
		for i in 3:
			var h = preload("res://scripts/humanoid.gd").new()
			h.setup({"skin": "#f1c7a0", "hair": "#3b2a26", "cloth": "#9c6b44", "pants": "#ece4d4", "cloak": "#3f6b5a"}, true)
			add_child(h)
			h.global_position = G.p3(3246.0 + 120.0 + i * 70.0, 1234.0 + 60.0, 0.0)
			h.rotation.y = 0.0
			poses.append(h)
		return
	var st := ["idle", "run", "air"]
	for i in 3:
		poses[i].animate(dt, st[i], 0.0 if i == 0 else 9.0)
	var tent := G.p3(3246.0, 1234.0, 30.0)
	if auto_t < 1.0:
		cam.ov_look = tent
		cam.ov_pos = tent + Vector3(-5.5, 2.2, 6.0)
	elif auto_t < 1.6:
		cam.ov_look = tent
		cam.ov_pos = tent + Vector3(6.0, 2.5, -4.5)
	else:
		var pi := 0 if auto_t < 2.5 else (1 if auto_t < 2.9 else 2)
		var hp: Vector3 = poses[pi].global_position + Vector3(0, 1.0, 0)
		cam.ov_look = hp
		cam.ov_pos = hp + (Vector3(0.9, 0.7, -3.0) if pi == 0 else Vector3(3.2, 0.4, 0.6))
	if auto_t > 0.9 and not has_meta("t1"):
		set_meta("t1", true)
		_shot("p_tent1")
	if auto_t > 1.5 and not has_meta("t2"):
		set_meta("t2", true)
		_shot("p_tent2")
	var marks := [2.0, 2.05, 2.1, 2.16, 2.24, 2.33]
	for j in marks.size():
		if j == 0 and auto_t > 1.95 and not has_meta("a0"):
			set_meta("a0", true)
			poses[0].attack(1.0)
		if auto_t > marks[j] and not has_meta("s%d" % j):
			set_meta("s%d" % j, true)
			_shot("p_atk%d" % j)
	if auto_t > 2.85 and not has_meta("r"):
		set_meta("r", true)
		_shot("p_run")
	if auto_t > 3.25 and not has_meta("ai"):
		set_meta("ai", true)
		_shot("p_air")
	# лица крупным планом
	if auto_t > 3.3 and faces.is_empty():
		var looks := [
			{"skin": "#f1c7a0", "hair": "#3b2a26", "cloth": "#9c6b44", "pants": "#ece4d4", "cloak": "#3f6b5a", "hero": true},
			{"skin": "#f1c7a0", "hair": "#2e2522", "cloth": "#3f6b5a", "pants": "#3d4a5a", "hat": "none", "female": true, "seed": 1},
			{"skin": "#e0b08a", "hair": "#8a8a8a", "cloth": "#6a4a3a", "pants": "#3d4a5a", "hat": "none", "seed": 3},
			{"skin": "#f5d3b5", "hair": "#a8643a", "cloth": "#5a6f8f", "pants": "#4a4038", "hat": "hood", "female": true, "seed": 2},
			{"skin": "#e0b08a", "hair": "#2e2522", "cloth": "#8a5a7a", "pants": "#4a4038", "hat": "kerchief", "female": true, "apron": true, "seed": 5},
			{"skin": "#c99a72", "hair": "#2e2522", "cloth": "#5a6f8f", "pants": "#3d4a5a", "hat": "cap", "seed": 4},
		]
		for i in looks.size():
			var h = preload("res://scripts/humanoid.gd").new()
			h.setup(looks[i], looks[i].get("hero", false))
			add_child(h)
			h.global_position = G.p3(3000.0 + i * 30.0, 1500.0, 0.0)
			# лицом к солнцу, чтобы лица было видно
			var sd3: Vector3 = sun.global_basis.z
			h.rotation.y = atan2(-sd3.x, -sd3.z) + 0.5
			faces.append(h)
	if not faces.is_empty():
		for h in faces: h.animate(dt, "idle", 0.0)
		var fi := int((auto_t - 3.4) / 0.35)
		if fi >= 0 and fi < faces.size():
			var hd: Vector3 = faces[fi].head.global_position + Vector3(0, 0.15, 0)
			cam.ov_look = hd
			var fw: Vector3 = -faces[fi].global_basis.z
			cam.ov_pos = hd + fw * 0.62 + faces[fi].global_basis.x * 0.18 + Vector3(0, 0.03, 0)
			if fmod(auto_t - 3.4, 0.35) > 0.28 and not has_meta("f%d" % fi):
				set_meta("f%d" % fi, true)
				_shot("p_face%d" % fi)
		elif fi == faces.size():
			var mid: Vector3 = faces[2].global_position + Vector3(0.5 * 0, 1.0, 0)
			var fw2: Vector3 = -faces[2].global_basis.z
			cam.ov_look = mid + Vector3(0.75, 0, 0)
			cam.ov_pos = mid + Vector3(0.75, 0.3, 0) + fw2 * 4.2
			if fmod(auto_t - 3.4, 0.35) > 0.28 and not has_meta("fall"):
				set_meta("fall", true)
				_shot("p_group")
		elif fi > faces.size():
			get_tree().quit()

## Проверка подъёма: герой встаёт у стены каждого здания и жмёт «Лезть»
var ct_list: Array = []
var ct_i := -1
var ct_t := 0.0
var ct_y0 := 0.0
var ct_ok := 0
var ct_fail: Array = []
var ct_nowall := 0
func _climbtest(dt: float) -> void:
	if ct_i < 0:
		var per := {}
		for sd in G.W.solids:
			var kd: String = sd.kind
			if not kd in ["wall", "house", "cottage", "barracks", "church", "crypt", "ruin", "tower", "watchtower", "belfry", "windmill", "stall", "rock", "gate"]: continue
			if kd == "rock" and float(sd.get("h", 0)) < 40.0: continue
			per[kd] = int(per.get(kd, 0)) + 1
			if per[kd] > 8: continue
			if sd.t == "rect":
				ct_list.append([kd, float(sd.x) + float(sd.w) * 0.5, float(sd.y) - 9.0, 0.0, 1.0])
				ct_list.append([kd, float(sd.x) + float(sd.w) + 9.0, float(sd.y) + float(sd.d) * 0.5, -1.0, 0.0])
			else:
				ct_list.append([kd, float(sd.x), float(sd.y) - float(sd.r) - 9.0, 0.0, 1.0])
		var only: String = OS.get_environment("CLIMB_ONLY")
		if only != "": ct_list = ct_list.filter(func(e): return e[0] in only.split(","))
		# Колоссы в этом тесте только мешают: проверяем лазание, а не бой
		for co in colossi:
			co.visible = false
			co.process_mode = Node.PROCESS_MODE_DISABLED
			co.position.y = -500.0
		if DisplayServer.get_name() != "headless":
			# со снимками — только пара домов, иначе долго
			ct_list = ct_list.filter(func(e): return e[0] == "house").slice(0, 2)
		hud.visible = false
		ct_i = 0
		ct_t = -1.0
	if ct_i >= ct_list.size():
		print("CLIMB ok=%d of %d (стены не нашлось у %d)" % [ct_ok, ct_list.size() - ct_nowall, ct_nowall])
		for f in ct_fail: print("CLIMB_FAIL ", f)
		get_tree().quit()
		return
	var c: Array = ct_list[ct_i]
	if ct_t < 0.0:
		player.detach(false)
		player.rc = {}
		player.hook_on = false
		player.mode = "air"
		player.held = false
		player.set_px(c[1], c[2], 0.0)
		player.velocity = Vector3.ZERO
		player.face_dir2(c[3], c[4])
		player.in_climb = false
		ct_t = 0.0
		ct_y0 = -999.0
		return
	ct_t += dt
	# кадры подъёма на первый дом
	if c[0] == "house" and not has_meta("ctshot"):
		for tt: float in [0.62, 0.9, 1.6, 2.6, 3.4]:
			if ct_t > tt and not has_meta("ct%d" % int(tt * 10)):
				set_meta("ct%d" % int(tt * 10), true)
				_shot("ct_%02d" % int(tt * 10))
		if ct_t > 3.5: set_meta("ctshot", true)
	if ct_t > 0.3 and ct_y0 < -900.0:
		# подходим вплотную, пока впереди не окажется стена (до 4 м)
		player.face_dir2(c[3], c[4])
		if player.wall_ahead().is_empty() and ct_t < 1.6:
			player.global_position += Vector3(c[3], 0, c[4]) * 0.05
			return
		if player.wall_ahead().is_empty():
			ct_nowall += 1
			ct_i += 1
			ct_t = -1.0
			return
		ct_y0 = player.global_position.y
		ct_t = 0.5
		player.in_climb = true
	var done: bool = ct_t > 1.2 and player.mode == "ground" and player.rc.is_empty() and player.global_position.y > ct_y0 + 1.0
	if done:
		ct_ok += 1
	elif ct_t > 14.0 or (ct_t > 1.5 and player.mode == "ground" and player.rc.is_empty() and player.global_position.y < ct_y0 + 0.3):
		ct_fail.append([c[0], int(c[1]), int(c[2]), player.mode, snappedf(player.global_position.y - ct_y0, 0.1), player.wall_ahead().is_empty(), player.last_wall.get("position", Vector3.ZERO), player.last_wall.get("normal", Vector3.ZERO), player.global_position, player.find_top(player.last_wall) if not player.last_wall.is_empty() else {}])
		done = true
	if done:
		player.in_climb = false
		ct_i += 1
		ct_t = -1.0

## Большой осмотр: каждый вид предметов мира с четырёх сторон, крыши вблизи, карта сверху, улицы глазами героя.
## Снимки: <shot>sv_<вид>_<номер>_<ракурс>.png; список — в <shot>survey.txt (имя, координаты, что снято).
var sv_list: Array = []
var sv_i := -1
var sv_t := 0.0
var sv_log := ""
func _survey(dt: float) -> void:
	if sv_i < 0:
		var per := {}
		var lim := {"house": 8, "cottage": 5, "tree": 6, "rock": 5, "giant": 3, "tower": 4, "bush": 3, "barracks": 1, "church": 1}
		var only: String = OS.get_environment("SURVEY_ONLY")
		for t in G.W.things:
			var kd: String = t.kind
			if kd in ["hwall", "vwall", "berry", "dummy", "lantern"] and int(per.get(kd, 0)) >= 2: continue
			if only != "" and not kd in only.split(","): continue
			per[kd] = int(per.get(kd, 0)) + 1
			var mx: int = lim.get(kd, 2)
			# берём экземпляры вразброс по списку
			if per[kd] > mx * 7 or (per[kd] - 1) % maxi(1, int(G.W.things.filter(func(e): return e.kind == kd).size() / mx)) != 0: continue
			var cx: float = t.x
			var cy: float = t.y
			var sz := 60.0
			var num := func(key: String) -> bool: return t.has(key) and (t[key] is float or t[key] is int)
			if num.call("w") and num.call("d") and not kd in ["hwall", "vwall"]:
				cx += float(t.w) * 0.5
				cy += float(t.d) * 0.5
				sz = maxf(maxf(float(t.w), float(t.d)), float(t.get("h", 40)))
			elif num.call("w"):
				sz = float(t.w)
			elif num.call("d"):
				sz = float(t.d)
			if num.call("h"): sz = maxf(sz, float(t.h))
			if num.call("r"): sz = maxf(sz, float(t.r) * 2.0)
			if kd in ["tower", "watchtower", "windmill", "crane"]: sz = maxf(sz, 200.0)
			if kd in ["hwall", "vwall", "gate", "vgate"]: sz = 260.0
			var z0: float = float(t.z) if num.call("z") else 0.0
			var hgt: float = float(t.h) if num.call("h") else sz * 0.6
			var name := "%s_%d" % [kd, per[kd]]
			var angs := [0.6, 2.2, 3.8, 5.4]
			for ai in angs.size():
				sv_list.append([name + "_" + str(ai), cx, cy, z0, sz, hgt, angs[ai], 0.42])
			if kd in ["house", "cottage", "barracks", "church", "crypt"]:
				# крыша и свес вблизи, на уровне карниза, с торца и с длинной стороны
				sv_list.append([name + "_eave1", cx, cy, z0, sz * 0.75, hgt * 1.25, 0.15, 0.1])
				sv_list.append([name + "_eave2", cx, cy, z0, sz * 0.75, hgt * 1.25, 1.7, 0.1])
		if only == "":
			# карта сверху
			for gx in 5:
				for gy in 4:
					var ax: float = (gx + 0.5) * float(G.W.W) / 5.0
					var ay: float = (gy + 0.5) * float(G.W.H) / 4.0
					sv_list.append(["air_%d_%d" % [gx, gy], ax, ay, 0.0, 1500.0, 0.0, 0.8, 0.9])
			# улицы и дороги глазами героя
			var ri := 0
			for road in G.W.roads:
				for pi2 in range(0, road.size(), 2):
					var q: Array = road[pi2]
					sv_list.append(["street_%d" % ri, float(q[0]) + 30.0, float(q[1]) + 30.0, 0.0, 40.0, 25.0, float(ri) * 1.7, 0.05])
					ri += 1
		for sd in sv_list:
			sv_log += "%s\t%d\t%d\n" % [sd[0], int(sd[1]), int(sd[2])]
		var f := FileAccess.open(G.autoshot + "survey.txt", FileAccess.WRITE)
		f.store_string(sv_log)
		f.close()
		hud.visible = false
		player.held = true
		player.model.visible = false
		cam.override = true
		sv_i = 0
		sv_t = 0.0
		print("SURVEY ", sv_list.size())
	if sv_i >= sv_list.size():
		print("SURVEY_DONE")
		get_tree().quit()
		return
	var e: Array = sv_list[sv_i]
	var c := G.p3(e[1], e[2], float(e[3]) + float(e[5]) * 0.45)
	var dist: float = clampf(float(e[4]) * S * 1.5 + 3.0, 5.0, 140.0)
	var yaw: float = e[6]
	var el: float = e[7]
	var off := Vector3(sin(yaw) * cos(el), sin(el), cos(yaw) * cos(el)) * dist
	if sv_t == 0.0:
		# героя — рядом, чтобы мир вокруг был подгружен, но вне кадра
		player.position = c - off.normalized() * 6.0
		player.position.y = 0.0
	cam.ov_look = c
	cam.ov_pos = c + off
	sv_t += dt
	if sv_t > 0.35:
		_shot("sv_" + e[0])
		sv_i += 1
		sv_t = 0.0

## Тест походки: герой по сценарию стоит, идёт, бежит, разворачивается, тормозит, прыгает и бьёт.
## Камера сбоку; кадр каждые 0.1 с: <shot>g_<сек*10>_<фаза>.png
var gt := -1.0
var gt_shot := 0.0
const GAIT := [[1.5, "idle", Vector2.ZERO], [3.8, "walk", Vector2(0.55, 0)], [6.3, "run", Vector2(1, 0)],
	[7.8, "pivot", Vector2(-1, 0)], [9.3, "stop", Vector2.ZERO], [11.3, "jump", Vector2.ZERO],
	[13.0, "attack", Vector2.ZERO], [14.6, "drop", Vector2.ZERO], [16.0, "end", Vector2.ZERO]]
func _gait(dt: float) -> void:
	if gt < 0.0:
		gt = 0.0
		hud.visible = false
		cam.override = true
		cam.yaw = 0.0
		player.position = G.p3(3000, 600, 0) + Vector3(0, 0.1, 0)
		player.velocity = Vector3.ZERO
		player.face_yaw = -PI * 0.5
		for c in colossi:
			c.visible = false
			c.process_mode = Node.PROCESS_MODE_DISABLED
			c.position.y = -500.0
	var ph := "end"
	var mv := Vector2.ZERO
	for g in GAIT:
		if gt < float(g[0]):
			ph = g[1]
			mv = g[2]
			break
	var pgt := gt
	gt += dt
	# GAIT_BACK: на бегу палец на джойстике чуть дрожит, как на телефоне
	if OS.get_environment("GAIT_BACK") != "" and ph == "run": mv = Vector2(1.0, 0.18 * sin(gt * 6.0) + 0.08 * sin(gt * 17.0))
	player.in_move = mv
	if ph == "jump" and pgt < 9.4 and gt >= 9.4: player.jump_or_climb_pressed()
	if ph == "attack":
		for k in [11.4, 11.85, 12.3]:
			if pgt < k and gt >= k: player.attack()
	if pgt < 13.1 and gt >= 13.1:
		player.position += Vector3(0, 4.5, 0)
		player.velocity = Vector3.ZERO
		player.mode = "air"
	var lk := player.global_position
	lk.y = G.p3(3000, 600, 0).y + 1.3
	cam.ov_look = lk
	cam.ov_pos = lk + Vector3(0.6, 0.35, 5.2)
	if OS.get_environment("GAIT_BACK") != "":
		# вид из-за спины, как в игре: раскачка корпуса видна лучше всего
		cam.ov_pos = lk + Vector3(-sin(player.face_yaw), 0, -cos(player.face_yaw)) * -4.5 + Vector3(0, 0.9, 0)
		var m = player.model
		print("GV %.2f %s hz=%.3f tz=%.3f hy=%.3f ty=%.3f hx=%.3f yaw=%.3f yr=%.3f" % [pgt, ph, m.hips.rotation.z, m.torso.rotation.z, m.hips.rotation.y, m.torso.rotation.y, m.hips.position.x, player.face_yaw, player._yaw_rate])
	if ph == "end":
		print("GAIT_DONE")
		get_tree().quit()
		return
	if gt >= gt_shot:
		gt_shot += 0.1
		_shot("g_%03d_%s" % [int(round(pgt * 10.0)), ph])

## Тест оружия: каждое — покой, шаг, бег, серия ударов (или выстрелы), удар в прыжке. Кадр каждые 0.1 с.
## Снимки: <shot>a_<оружие>_<сек*10>_<фаза>.png. ARMS_ONLY=blades,spear — только эти.
var at_i := -1
var at_t := 0.0
var at_shot := 0.0
var at_list: Array = []
const ARMS := [[0.6, "idle", Vector2.ZERO], [1.8, "walk", Vector2(0.55, 0)], [3.4, "run", Vector2(1, 0)], [4.2, "stop", Vector2.ZERO],
	[6.0, "attack", Vector2.ZERO], [7.6, "air", Vector2.ZERO]]
func _arms(dt: float) -> void:
	if at_i < 0:
		at_list = Gear.WEAPONS.map(func(w): return w.id)
		var only := OS.get_environment("ARMS_ONLY")
		if only != "": at_list = at_list.filter(func(id): return id in only.split(","))
		for id in at_list: G.hero.weapons[id] = 0
		hud.visible = false
		cam.override = true
		for c in colossi:
			c.visible = false
			c.process_mode = Node.PROCESS_MODE_DISABLED
			c.position.y = -500.0
		at_i = 0
		at_t = -1.0
	if at_i >= at_list.size():
		print("ARMS_DONE")
		get_tree().quit()
		return
	var wid: String = at_list[at_i]
	if at_t < 0.0:
		G.hero.weapon = wid
		Gear.migrate(G.hero)
		player.model.set_weapon(wid)
		G.hero.ammo[wid] = 99
		player.position = G.p3(3000, 600, 0) + Vector3(0, 0.1, 0)
		player.velocity = Vector3.ZERO
		player.face_yaw = -PI * 0.5
		player.mode = "ground"
		cam.yaw = 0.0
		at_t = 0.0
		at_shot = 0.0
	var ph := "end"
	var mv := Vector2.ZERO
	for g in ARMS:
		if at_t < float(g[0]):
			ph = g[1]
			mv = g[2]
			break
	var pt := at_t
	at_t += dt
	player.in_move = mv
	if ph == "attack":
		for k in [4.3, 4.85, 5.4]:
			if pt < k and at_t >= k:
				player.face_yaw = -PI * 0.5
				player.combo_t = 0.0
				player.gun_cd = 0.0
				player.attack()
	if ph == "air":
		if pt < 6.05 and at_t >= 6.05: player.jump_or_climb_pressed()
		if pt < 6.35 and at_t >= 6.35: player.attack()
	var lk := player.global_position
	lk.y = G.p3(3000, 600, 0).y + 1.2
	cam.ov_look = lk
	cam.ov_pos = lk + Vector3(1.4, 0.5, 4.6)
	if ph == "end":
		at_i += 1
		at_t = -1.0
		return
	if at_t >= at_shot:
		at_shot += 0.1
		_shot("a_%s_%03d_%s" % [wid, int(round(pt * 10.0)), ph])

## Тест трактира: вход, виды зала, окно заказа, выход
var tv_t := -1.0
func _tavern_test(dt: float) -> void:
	if tv_t < 0.0:
		for c in colossi:
			c.visible = false
			c.process_mode = Node.PROCESS_MODE_DISABLED
		var d: Dictionary = G.W.tavern.door
		player.set_px(d.x, d.y + 30.0, 0.0)
		tv_t = 0.0
	var pt := tv_t
	tv_t += dt
	var hit := func(k: float) -> bool: return pt < k and tv_t >= k
	if hit.call(1.0):
		var a = find_action()
		print("TAVERN_ACTION ", a.label if a != null else "none")
		_shot("t_door")
		if a != null and a.kind == "enter": do_action(a)
	if hit.call(2.5):
		_shot("t_in_cam")
		var o: Vector3 = interior.origin
		cam.override = true
		hud.visible = false
		cam.ov_pos = o + Vector3(0, 2.6, 4.0)
		cam.ov_look = o + Vector3(0, 1.0, -2.0)
	if hit.call(3.2): _shot("t_view1")
	if hit.call(3.3):
		var o: Vector3 = interior.origin
		cam.ov_pos = o + Vector3(-6.0, 2.8, 3.8)
		cam.ov_look = o + Vector3(2.0, 0.8, -1.0)
	if hit.call(4.0): _shot("t_view2")
	if hit.call(4.1):
		var o: Vector3 = interior.origin
		cam.ov_pos = o + Vector3(5.5, 2.4, 3.8)
		cam.ov_look = o + Vector3(-3.0, 1.0, -2.5)
	if hit.call(4.8): _shot("t_view3")
	if hit.call(4.9):
		var o: Vector3 = interior.origin
		cam.ov_pos = o + Vector3(2.0, 1.6, -0.5)
		cam.ov_look = o + Vector3(6.0, 0.8, 0.0)
	if hit.call(5.6): _shot("t_view4")
	if hit.call(5.7):
		cam.override = false
		hud.visible = true
		player.global_position = interior.origin + Vector3(-2.6, 0.1, -1.6)
		player.face_yaw = 0.0
		cam.yaw = 0.0
		cam.snap()
	if hit.call(6.5):
		var a = find_action()
		print("TAVERN_KEEPER ", a.label if a != null else "none")
		if a != null: do_action(a)
	if hit.call(7.2): _shot("t_menu")
	if hit.call(7.3):
		hud.close_panel()
		player.global_position = interior.door_in()
	if hit.call(8.0):
		var a = find_action()
		print("TAVERN_EXIT ", a.label if a != null else "none")
		if a != null: do_action(a)
	if hit.call(9.0):
		_shot("t_out")
		print("TAVERN_DONE inside=", inside)
		get_tree().quit()

func _autotest(dt: float) -> void:
	if G.autoshot.find("arms") >= 0:
		_arms(dt)
		return
	if G.autoshot.find("tavern") >= 0:
		_tavern_test(dt)
		return
	if G.autoshot.find("gait") >= 0:
		_gait(dt)
		return
	if G.autoshot.find("survey") >= 0:
		_survey(dt)
		return
	if G.autoshot.find("climb") >= 0:
		_climbtest(dt)
		return
	if G.autoshot.find("pose") >= 0:
		_poses(dt)
		return
	if G.autoshot.find("gal") >= 0:
		_gallery(dt)
		return
	auto_t += dt
	match auto_step:
		0:
			if auto_t > 3.0:
				_shot("cine")
				auto_step = 1
		1:
			if cine.active: cine.skip()
			if auto_t > 4.0 and not cine.active:
				auto_step = 2
				auto_t = 0.0
		2:
			if cine.active: cine.skip()
			if auto_t > 1.5:
				_shot("game")
				cam.yaw += 2.2
				auto_step = 3
				auto_t = 0.0
		3:
			player.in_move = Vector2(0, -1)
			if auto_t > 2.0:
				player.in_move = Vector2.ZERO
				_shot("walk")
				# к ближайшему Колоссу
				var c = colossi[0]
				player.set_px(c.x + 500.0, c.y + 300.0, 0.0)
				cam.yaw = atan2(500.0, 300.0)
				cam.pitch = -0.1
				cam.snap()
				auto_step = 4
				auto_t = 0.0
		4:
			if auto_t > 2.0:
				_shot("colossus")
				var c = colossi[0]
				var cp: Vector3 = c.core_pos()
				var dir: Vector3 = (cp - cam.camera.global_position).normalized()
				cam.yaw = atan2(-dir.x, -dir.z)
				cam.pitch = asin(clampf(dir.y, -1, 1))
				auto_step = 5
				auto_t = 0.0
		5:
			if auto_t > 0.3 and auto_t < 0.4:
				on_button("hook", true)
			if auto_t > 1.4:
				_shot("hook")
				on_button("hook", false)
				var d: Dictionary = world.dummies[0]
				player.set_px(d.x, d.y + 30.0, 0.0)
				player.face_yaw = 0.0
				player.model.rotation.y = 0.0
				cam.yaw = 0.0
				cam.snap()
				auto_step = 6
				auto_t = 0.0
		6:
			if fmod(auto_t, 0.25) < dt: player.attack()
			if auto_t > 6.0:
				_shot("dummy")
				print("DUMMY_HITS ", G.stats.dummyHits, " quest=", missions.current())
				print("AUTOTEST_OK hp=", player.hp, " mode=", player.mode, " colossi=", colossi.size(), " npcs=", npcs.size())
				get_tree().quit()
