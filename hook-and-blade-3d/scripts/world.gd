extends Node3D
## Строит мир из world.json: земля, вода, стены, дома, деревья, мелочи.
## Всё неподвижное склеено в сетки по кускам 60×60 м (меньше вызовов отрисовки),
## столкновения — простые формы в одном статическом теле.

const Landmarks = preload("res://scripts/landmarks.gd")
const CHUNK := 900.0     # размер куска в пикселях мира (60 м)
const S := 1.0 / 15.0

var mat_toon: ShaderMaterial
var mat_glow: ShaderMaterial
var mat_fire: ShaderMaterial
var ground_material: ShaderMaterial
var jet_material: ShaderMaterial
var chunk_nodes: Array[MeshInstance3D] = []
var chunks := {}         # Vector2i -> MeshKit
var body: StaticBody3D   # всё твёрдое
var roofs: StaticBody3D  # крыши — отдельно, чтобы понять «стою на крыше»
var seeds := {}          # "x_y" -> вещь из things (для цвета домов, вида деревьев)
var dummies: Array = []  # [{node, x, y, wob}]
var chests: Array = []
var berries: Array = []
var stones: Array = []   # светящиеся камни Круга
var quality := 2         # 0 низкое, 1 среднее, 2 высокое

var C := {
	"grass": "#97ad6c", "stone": "#bdb4a3", "stoneDark": "#9a917f", "stoneLight": "#d6cfc1",
	"timber": "#5a3b2a", "thatch": "#d9b26a", "glass": "#3d4c66", "door": "#6e4630",
	"wood": "#a8784e", "woodDark": "#7d5636", "woodLight": "#c49a6c",
	"leaf": "#5f9a5a", "leafDark": "#467a48", "leafLight": "#86bd6e",
	"leafAutumn": "#d98b3a", "leafAutumnLight": "#f0b25a",
	"pine": "#3f7a5e", "pineDark": "#2f5e4a", "pineLight": "#5a9a72",
	"birch": "#8fbf5e", "birchBark": "#efe9dc", "trunk": "#6b4a36",
	"rock": "#a7a196", "rockDark": "#827c71", "moss": "#7f9a59",
	"hay": "#e0c160", "tent": "#e8dcc0", "metal": "#5b5f6b", "metalDark": "#3c3f48", "steel": "#dfe3ee",
	"banner": "#c8322b", "lantern": "#ffe08a", "fire": "#ffb347", "bone": "#efe8d8", "copper": "#c07a4a",
	"core": "#4ff0d1", "water": "#5ea9b3",
}
const PLASTER := ["#f1e3c6", "#ead2a8", "#f3d9c9", "#e6dece", "#efe6d2", "#e9d7b0"]
const ROOFS := ["#c2563f", "#5d6579", "#8a5a3a", "#b8613f"]
const AWNING := ["#d8433a", "#f4efe6", "#3d5878", "#e8b04a"]

func c(name: String) -> Color:
	return Color.html(C[name])

static func P(x: float, y: float, z: float = 0.0) -> Vector3:
	return Vector3(x * S, z * S, y * S)

const BAKE_VERSION := 3
var baked := {}         # индекс по координатам чанка, сетки читаются с диска по мере движения
var residents := {}
var pending: Array[Vector2i] = []
var last_eye := Vector2.INF
var last_range := -1
var dry_kit: MeshKit

func kit_at(x: float, y: float) -> MeshKit:
	if dry_kit: return dry_kit
	var k := Vector2i(int(floor(x / CHUNK)), int(floor(y / CHUNK)))
	if not chunks.has(k):
		var nk := MeshKit.new(quality)
		nk.auto = auto_mid()
		chunks[k] = nk
	return chunks[k]

var _auto: Array = []
## Цвета палитры и их поверхности: фигура без явного вида не останется «голой» заливкой
func auto_mid() -> Array:
	if _auto.is_empty():
		var m := {"stone": MeshKit.STONE, "stoneDark": MeshKit.STONE, "stoneLight": MeshKit.STONE,
			"wood": MeshKit.WOOD, "woodDark": MeshKit.WOOD, "woodLight": MeshKit.WOOD, "timber": MeshKit.WOOD, "door": MeshKit.WOOD,
			"thatch": MeshKit.THATCH, "hay": MeshKit.THATCH, "rock": MeshKit.ROCK, "rockDark": MeshKit.ROCK,
			"metal": MeshKit.METAL, "metalDark": MeshKit.METAL, "trunk": MeshKit.BARK, "tent": MeshKit.CANVAS,
			"leaf": MeshKit.LEAF, "leafDark": MeshKit.LEAF, "leafLight": MeshKit.LEAF, "moss": MeshKit.LEAF,
			"pine": MeshKit.LEAF, "pineDark": MeshKit.LEAF, "pineLight": MeshKit.LEAF,
			"bone": MeshKit.ROCK, "banner": MeshKit.CANVAS, "copper": MeshKit.METAL, "birchBark": MeshKit.BARK}
		for n: String in m: _auto.append([c(n), m[n]])
		for h: String in PLASTER: _auto.append([Color.html(h), MeshKit.PLASTER])
		for h: String in ROOFS: _auto.append([Color.html(h), MeshKit.TILE])
		for h: String in AWNING: _auto.append([Color.html(h), MeshKit.CANVAS])
	return _auto

func _ready() -> void:
	quality = int(G.settings.get("quality", 2))
	var lp := "res://baked/q%d/list.json" % quality
	if not G.baking and FileAccess.file_exists(lp):
		var v: Variant = JSON.parse_string(FileAccess.get_file_as_string(lp))
		if v is Dictionary and v.get("version") == BAKE_VERSION and v.get("w") == G.W.W and v.get("h") == G.W.H:
			for entry in v.chunks: baked[Vector2i(entry[0],entry[1])] = entry
			if not baked.is_empty():
				dry_kit = MeshKit.new(quality)
				dry_kit.dry = true
	var toon: Shader = load("res://shaders/toon_low.gdshader" if quality == 0 else "res://shaders/toon.gdshader")
	mat_toon = ShaderMaterial.new()
	mat_toon.shader = toon
	if quality > 0: mat_toon.set_shader_parameter("surf", G.surf)
	mat_glow = ShaderMaterial.new()
	mat_glow.shader = toon
	if quality > 0: mat_glow.set_shader_parameter("surf", G.surf)
	mat_glow.set_shader_parameter("glow", Color(0.95, 0.72, 0.32))
	mat_glow.set_shader_parameter("glow_day", 0.0)
	mat_fire = ShaderMaterial.new()
	mat_fire.shader = toon
	if quality > 0: mat_fire.set_shader_parameter("surf", G.surf)
	mat_fire.set_shader_parameter("glow", Color(0.9, 0.5, 0.15))
	mat_fire.set_shader_parameter("glow_day", 0.6)
	body = StaticBody3D.new()
	body.name = "Solids"
	add_child(body)
	roofs = StaticBody3D.new()
	roofs.name = "Roofs"
	add_child(roofs)
	_ground()
	for t in G.W.things:
		seeds["%d_%d" % [int(t.x), int(t.y)]] = t
	for s in G.W.solids:
		_solid(s)
	for t in G.W.things:
		_thing(t)
	for s in G.W.small:
		_small(s)
	for b in G.W.bridges: _bridge(b)
	_bridge(G.W.pier, true)
	_flush()
	if not G.baking: _currents()

func _currents() -> void:
	jet_material = ShaderMaterial.new()
	jet_material.shader = preload("res://shaders/current.gdshader")
	jet_material.set_shader_parameter("motion", 1.0 if G.settings.motion else 0.0)
	var shape := CylinderMesh.new()
	shape.cap_bottom = false
	shape.cap_top = false
	shape.height = 7.0
	shape.top_radius = 1.65
	shape.bottom_radius = 2.88
	shape.radial_segments = 16
	for p: Vector2 in G.W.currents:
		var jet := MeshInstance3D.new()
		jet.mesh = shape
		jet.material_override = jet_material
		jet.position = P(p.x,p.y) + Vector3.UP*3.69
		jet.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		jet.visibility_range_end = minf(G.view_range(), 113.0)
		add_child(jet)

# ---------- земля и вода ----------
func _ground() -> void:
	var w: float = G.W.W * S
	var h: float = G.W.H * S
	var gm := ShaderMaterial.new()
	gm.shader = load("res://shaders/ground_low.gdshader" if quality == 0 else "res://shaders/ground.gdshader")
	gm.set_shader_parameter("cmap", G.ground_tex)
	if quality > 0:
		gm.set_shader_parameter("surf", G.surf)
		gm.set_shader_parameter("kmap", G.ground_tex)
		gm.set_shader_parameter("detail_range", 95.0 if quality == 1 else 230.0)
	gm.set_shader_parameter("world_size", Vector2(w, h))
	gm.set_shader_parameter("view_range", float(G.view_range()))
	ground_material = gm
	var pm := PlaneMesh.new()
	pm.size = Vector2(w + 1100.0, h + 1100.0)
	pm.subdivide_width = 24
	pm.subdivide_depth = 20
	var mi := MeshInstance3D.new()
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	mi.mesh = pm
	mi.material_override = gm
	mi.position = Vector3(w * 0.5, 0, h * 0.5)
	mi.name = "Ground"
	add_child(mi)
	# пол и края мира
	var floor_shape := CollisionShape3D.new()
	floor_shape.shape = WorldBoundaryShape3D.new()
	body.add_child(floor_shape)
	for e in [[Vector3(-1, 30, h * 0.5), Vector3(2, 80, h + 40)], [Vector3(w + 1, 30, h * 0.5), Vector3(2, 80, h + 40)],
			[Vector3(w * 0.5, 30, -1), Vector3(w + 40, 80, 2)], [Vector3(w * 0.5, 30, h + 1), Vector3(w + 40, 80, 2)]]:
		_box_shape(e[0], e[1])
	# лес по краю: стена сосен за пределами карты
	var rng := RandomNumberGenerator.new()
	rng.seed = 7
	for i in 260:
		var side := i % 4
		var t := rng.randf()
		var off := rng.randf_range(20, 160)
		var x: float
		var y: float
		match side:
			0: x = t * G.W.W; y = -off
			1: x = t * G.W.W; y = G.W.H + off
			2: x = -off; y = t * G.W.H
			_: x = G.W.W + off; y = t * G.W.H
		_pine(kit_at(clampf(x, 0, G.W.W - 1), clampf(y, 0, G.W.H - 1)), x, y, rng.randf_range(160, 260), rng.randf_range(30, 44), false)

func _box_shape(center: Vector3, size: Vector3, b: StaticBody3D = null, yaw := 0.0) -> void:
	var cs := CollisionShape3D.new()
	var bs := BoxShape3D.new()
	bs.size = size
	cs.shape = bs
	cs.position = center
	cs.rotation.y = yaw
	(body if b == null else b).add_child(cs)

func _convex(at: Vector3, pts: PackedVector3Array, b: StaticBody3D = null) -> void:
	var cs := CollisionShape3D.new()
	var sh := ConvexPolygonShape3D.new()
	sh.points = pts
	cs.shape = sh
	cs.position = at
	(body if b == null else b).add_child(cs)

## палатка: конёк вдоль x, полотно провисает, вход с откинутым пологом, растяжки и колышки
func _tent(k: MeshKit, base: Vector3, size: Vector3, s: Dictionary) -> void:
	var L := size.x
	var hw := size.z * 0.5
	var H := size.y
	var cc := c("tent")
	_convex(base, PackedVector3Array([Vector3(-L * 0.5, 0, -hw), Vector3(L * 0.5, 0, -hw), Vector3(L * 0.5, 0, hw), Vector3(-L * 0.5, 0, hw), Vector3(-L * 0.5, H, 0), Vector3(L * 0.5, H, 0)]))
	var ctr := base + Vector3(0, H * 0.3, 0)
	var nl := 6
	var nc := 4
	var pt := func(u: float, v: float, sd: float) -> Vector3:
		# u — вдоль конька 0..1, v — от конька к земле 0..1
		var x := (u - 0.5) * L
		var droop := sin(u * PI) * 0.05 * H
		var sag := sin(v * PI) * 0.06 * hw * (0.6 + 0.4 * sin(u * PI))
		return base + Vector3(x, lerpf(H - droop, 0.02, v) - sag * 0.3, sd * (lerpf(0.0, hw, v) - sag))
	k.mid = MeshKit.CANVAS
	for sd: float in [-1.0, 1.0]:
		for i in nl:
			for j in nc:
				var a: Vector3 = pt.call(float(i) / nl, float(j) / nc, sd)
				var b: Vector3 = pt.call(float(i + 1) / nl, float(j) / nc, sd)
				var c2: Vector3 = pt.call(float(i + 1) / nl, float(j + 1) / nc, sd)
				var d: Vector3 = pt.call(float(i) / nl, float(j + 1) / nc, sd)
				var col := cc.darkened(0.04 if sd > 0 else 0.0)
				if j == nc - 1: col = col.darkened(0.12)
				k.quad(a, b, c2, d, col, ctr)
				k.quad(a, d, c2, b, col.darkened(0.25), ctr + (a - ctr) * 2.0)
	# задняя стенка и вход
	var e0 := base + Vector3(-L * 0.5, 0, 0)
	var e1 := base + Vector3(L * 0.5, 0, 0)
	k.tri(e1 + Vector3(0, 0.02, -hw), e1 + Vector3(0, 0.02, hw), e1 + Vector3(0, H, 0), cc.darkened(0.08), ctr)
	k.tri(e0 + Vector3(0, 0.02, -hw), e0 + Vector3(0, H, 0), e0 + Vector3(0, 0.02, -hw * 0.15), cc.darkened(0.08), ctr)
	k.tri(e0 + Vector3(0, 0.02, hw), e0 + Vector3(0, H, 0), e0 + Vector3(0, 0.02, hw * 0.15), cc.darkened(0.08), ctr)
	k.mid = MeshKit.PLAIN
	k.tri(e0 + Vector3(0.6, 0.02, -hw * 0.5), e0 + Vector3(0.6, 0.02, hw * 0.5), e0 + Vector3(0.6, H * 0.85, 0), Color.html("#2a2236"), ctr)
	k.mid = MeshKit.CANVAS
	for sd: float in [-1.0, 1.0]:
		k.tri(e0 + Vector3(0, 0.02, sd * hw * 0.15), e0 + Vector3(0, H * 0.75, sd * 0.05), e0 + Vector3(-0.5, 0.05, sd * hw * 0.75), cc.darkened(0.18), ctr)
	k.mid = MeshKit.WOOD
	var wd := c("woodDark")
	for e in [e0, e1]:
		k.rod(e, e + Vector3(0, H + 0.25, 0), 0.06, wd, 6)
	k.rod(e0 + Vector3(0, H, 0), e1 + Vector3(0, H, 0), 0.045, wd, 6)
	k.mid = MeshKit.PLAIN
	var rope := Color.html("#b9a77e")
	for e in [[e0, -1.0], [e1, 1.0]]:
		var top: Vector3 = e[0] + Vector3(0, H + 0.15, 0)
		var peg: Vector3 = e[0] + Vector3(e[1] * H * 0.9, 0, 0)
		k.rod(top, peg, 0.015, rope, 3)
		k.box(peg, Vector3(0.08, 0.25, 0.08), wd)
	for sd: float in [-1.0, 1.0]:
		for u: float in [0.2, 0.8]:
			var a2: Vector3 = pt.call(u, 0.45, sd)
			var peg2 := base + Vector3((u - 0.5) * L, 0, sd * (hw + H * 0.55))
			k.rod(a2, peg2, 0.012, rope, 3)
			k.box(peg2, Vector3(0.07, 0.2, 0.07), wd)

func _cyl_shape(x: float, y: float, r: float, h: float, z0 := 0.0) -> void:
	var cs := CollisionShape3D.new()
	var sh := CylinderShape3D.new()
	sh.radius = maxf(r * S, 0.15)
	sh.height = maxf((h - z0) * S, 0.2)
	cs.shape = sh
	cs.position = P(x, y, (z0 + h) * 0.5)
	body.add_child(cs)

func _chunk_node(mesh: Mesh, k: Vector2i) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	chunk_nodes.append(mi)
	mi.visibility_range_end = G.view_range()
	mi.visibility_range_end_margin = 8.0
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON if quality > 0 else GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	mi.name = "Chunk_%d_%d" % [k.x, k.y]
	add_child(mi)
	return mi

## запечь куски мира в файлы (вызывается при сборке: godot -- --bake)
func bake(dir: String) -> Error:
	var error := DirAccess.make_dir_recursive_absolute(dir)
	if error != OK: return error
	var list := []
	for k in chunks:
		var kit: MeshKit = chunks[k]
		if kit.empty(): continue
		var mesh := kit.build(null, null)
		error = ResourceSaver.save(mesh, dir + "c_%d_%d.res" % [k.x, k.y], ResourceSaver.FLAG_COMPRESS)
		if error != OK: return error
		list.append([k.x, k.y, kit.n_main > 0, kit.n_glow > 0])
	var f := FileAccess.open(dir + "list.json", FileAccess.WRITE)
	if not f: return FileAccess.get_open_error()
	f.store_string(JSON.stringify({"version":BAKE_VERSION, "w":G.W.W, "h":G.W.H, "chunks":list}))
	f.flush()
	error = f.get_error()
	f.close()
	chunks.clear()
	return error

func _flush() -> void:
	if G.baking: return
	if dry_kit:
		var home: Array = G.hero.get("pos",[G.W.start.x,G.W.start.y])
		stream_at(P(home[0],home[1]), true)
		return
	for k in chunks:
		var kit: MeshKit = chunks[k]
		if kit.empty(): continue
		_chunk_node(kit.build(mat_toon, mat_glow), k)
	chunks.clear()

func _load_chunk(key: Vector2i) -> void:
	var info: Array = baked[key]
	var mesh: ArrayMesh = load("res://baked/q%d/c_%d_%d.res" % [quality, key.x, key.y])
	if mesh == null:
		push_error("Не загружен участок мира %s" % key)
		return
	if info[2]: mesh.surface_set_material(0, mat_toon)
	if info[3]: mesh.surface_set_material(1 if info[2] else 0, mat_glow)
	residents[key] = _chunk_node(mesh, key)

## Коллизии и зацепы остаются на всей карте. Только тяжёлые сетки привязаны
## к камере. Запас до выгрузки больше запаса до загрузки, чтобы при поворотах
## или ходьбе вдоль границы чанки не читались с диска по кругу.
func stream_at(eye: Vector3, immediate := false) -> void:
	if not dry_kit: return
	var pos := Vector2(eye.x, eye.z)
	var travel := pos.distance_squared_to(last_eye)
	var meters := G.view_range()
	if travel > 12.0*12.0 or last_range != meters or immediate:
		immediate = immediate or travel > 60.0*60.0
		last_range = meters
		last_eye = pos
		pending.clear()
		var cell := CHUNK*S
		var near := meters + cell * 1.5
		var far := near + cell
		for key: Vector2i in residents.keys():
			if pos.distance_squared_to((Vector2(key)+Vector2(.5,.5))*cell) <= far*far: continue
			var old: MeshInstance3D = residents[key]
			chunk_nodes.erase(old)
			residents.erase(key)
			old.queue_free()
		var center := Vector2i((pos/cell).floor())
		var radius := ceili(near/cell)
		for ix in range(center.x-radius,center.x+radius+1):
			for iy in range(center.y-radius,center.y+radius+1):
				var key := Vector2i(ix,iy)
				if not baked.has(key) or residents.has(key): continue
				if pos.distance_squared_to((Vector2(key)+Vector2(.5,.5))*cell) <= near*near: pending.append(key)
		var at := pos/cell - Vector2(.5,.5)
		pending.sort_custom(func(a: Vector2i,b: Vector2i): return at.distance_squared_to(Vector2(a)) > at.distance_squared_to(Vector2(b)))
	# После поездки и при старте видимые дома нужны немедленно. В движении
	# оставляем подгрузке до двух чанков на кадр, начиная с ближайших.
	for i in (pending.size() if immediate else mini(pending.size(), 2)):
		_load_chunk(pending.pop_back())

func _seed_of(x: float, y: float) -> Dictionary:
	return seeds.get("%d_%d" % [int(x), int(y)], {})

# ---------- твёрдые вещи ----------
func _solid(s: Dictionary) -> void:
	var kind: String = s.kind
	if s.t == "rect":
		var cx: float = s.x + s.w * 0.5
		var cy: float = s.y + s.d * 0.5
		var k := kit_at(cx, cy)
		var base := P(cx, cy)
		var size := Vector3(s.w * S, s.h * S, s.d * S)
		match kind:
			"wall":
				_box_shape(base + Vector3(0, size.y * 0.5, 0), size)
				_wall(k, s, base, size)
			"gate":
				var z0: float = s.get("z0", 132)
				var sz := Vector3(size.x, (s.h - z0) * S, size.z)
				_box_shape(P(cx, cy, z0) + Vector3(0, sz.y * 0.5, 0), sz)
				_gate(k, s, base, size, z0 * S)
			"house", "cottage", "barracks", "church", "crypt":
				_house(k, s, kind)
			"ruin":
				var n: int = maxi(2, int(s.w / 25))
				for i in n:
					var fx := (float(i) + 0.5) / n - 0.5
					var hh := size.y * (0.4 + 0.6 * absf(sin(i * 2.3 + s.x)))
					var horiz2: bool = s.w >= s.d
					var off := Vector3(fx * size.x, 0, 0) if horiz2 else Vector3(0, 0, fx * size.z)
					var piece := Vector3(size.x / n, hh, size.z) if horiz2 else Vector3(size.x, hh, size.z / n)
					k.box(base + off, piece, c("stone"), 0.0, false, c("moss"))
					_box_shape(base + off + Vector3(0, hh * 0.5, 0), piece)
			"tent":
				_tent(k, base, size, s)
			"stall":
				_box_shape(base + Vector3(0, 0.55, 0), Vector3(size.x, 1.1, size.z))
				_stall(k, base, size, AWNING[int(absf(s.x)) % 4])
			"pump":
				# плита-основание и столб, а не весь габарит
				_box_shape(base + Vector3(0, 0.2, 0), Vector3(size.x, 0.4, size.z + 0.4))
				_box_shape(base + Vector3(0, 0.4 + size.y * 0.45, 0), Vector3(1.1, size.y * 0.9, 1.1))
				_prop(k, kind, base, size, s)
			"anvil":
				_box_shape(base + Vector3(0, 0.55, 0), Vector3(0.9, 1.1, 0.8))
				_prop(k, kind, base, size, s)
			"cart":
				# кузов: верх по доскам
				_box_shape(base + Vector3(0, (0.5 + size.y * 0.5) * 0.5, 0), Vector3(size.x, 0.5 + size.y * 0.5, size.z * 1.4))
				_prop(k, kind, base, size, s)
			_:
				_box_shape(base + Vector3(0, size.y * 0.5, 0), size)
				_prop(k, kind, base, size, s)
	else:
		var k := kit_at(s.x, s.y)
		var base := P(s.x, s.y)
		var r: float = s.r * S
		var h: float = s.h * S
		match kind:
			"signal", "mast", "pavilion", "arch", "orrery", "snowpine", "blossom", "basalt":
				Landmarks.build(self, k, s, base, r, h)
			"tree":
				_cyl_shape(s.x, s.y, s.r, s.h * 0.7)
				var t := _seed_of(s.x, s.y)
				_tree(k, s.x, s.y, t)
			"giant":
				_cyl_shape(s.x, s.y, s.r, s.h)
				_giant(k, s, _seed_of(s.x, s.y))
			"pad":
				_cyl_shape(s.x, s.y, s.topR, s.h, s.h - 8)
			"rock":
				_rock(k, s, base, r, h)
			"tower":
				_cyl_shape(s.x, s.y, s.r, s.h)
				_tower(k, base, r, h)
			"watchtower":
				_cyl_shape(s.x, s.y, s.r * 0.95, s.h)
				for i in 4:
					var a := TAU * i / 4.0 + PI * 0.25
					k.rod(base + Vector3(cos(a) * r * 1.1, 0, sin(a) * r * 1.1), base + Vector3(cos(a) * r * 0.8, h, sin(a) * r * 0.8), 0.25, c("woodDark"))
				k.box(base + Vector3(0, h - 0.5, 0), Vector3(r * 1.9, 0.5, r * 1.9), c("wood"), 0.0, false, c("woodLight"))
				for i in 4:
					k.box(base + Vector3(0, h * (0.3 + i * 0.15), 0), Vector3(r * 1.6, 0.25, 0.25), c("woodDark"), i * PI * 0.5)
				k.pyramid(base + Vector3(0, h + 3.2, 0), r * 1.2, 2.5, c("thatch").darkened(0.1))
				for i in 4:
					var a := TAU * i / 4.0 + PI * 0.25
					k.rod(base + Vector3(cos(a) * r * 0.85, h, sin(a) * r * 0.85), base + Vector3(cos(a) * r * 0.85, h + 3.2, sin(a) * r * 0.85), 0.12, c("woodDark"))
			"belfry":
				_box_shape(base + Vector3(0, h * 0.5, 0), Vector3(r * 2, h, r * 2))
				k.box(base, Vector3(r * 2, h, r * 2), c("stoneLight"), 0.0, false, c("wood"))
				for i in 4:
					var cx2: float = [-1, 1, 1, -1][i] * r * 0.9
					var cz2: float = [-1, -1, 1, 1][i] * r * 0.9
					k.box(base + Vector3(cx2, h, cz2), Vector3(0.35, 3.4, 0.35), c("stone"))
				k.pyramid(base + Vector3(0, h + 3.4, 0), r * 1.25, 4.5, Color.html(ROOFS[1]))
				k.blob(base + Vector3(0, h + 2.4, 0), Vector3(0.7, 0.8, 0.7), Color.html("#c9a24a"), 1.0, 0.05)
			"well":
				_cyl_shape(s.x, s.y, s.r, 14)
				k.cyl(base, r, r, 0.9, c("stone"), 10, false, Color.html("#3d5878"))
				k.rod(base + Vector3(-r * 0.9, 0.9, 0), base + Vector3(-r * 0.9, 2.6, 0), 0.08, c("woodDark"))
				k.rod(base + Vector3(r * 0.9, 0.9, 0), base + Vector3(r * 0.9, 2.6, 0), 0.08, c("woodDark"))
				k.gable(base + Vector3(0, 2.6, 0), r * 2.1, r * 1.5, 0.8, Color.html(ROOFS[0]), 0.0, 0.1)
			"lantern":
				_cyl_shape(s.x, s.y, 4, s.h)
				k.rod(base, base + Vector3(0, h, 0), 0.07, c("metalDark"))
				k.box(base + Vector3(0, h - 0.1, 0), Vector3(0.38, 0.5, 0.38), c("lantern"), 0.0, true)
				k.pyramid(base + Vector3(0, h + 0.4, 0), 0.28, 0.3, c("metalDark"))
			"fire":
				_fire(k, base, 1.0)
			"dummy":
				_dummy(s.x, s.y)
			"skull":
				_cyl_shape(s.x, s.y, s.r, s.h)
				k.blob(base + Vector3(0, h * 0.5, 0), Vector3(r * 1.1, h * 0.65, r), c("bone"), 2.0, 0.08)
				k.box(base + Vector3(-r * 0.35, h * 0.45, r * 0.85), Vector3(r * 0.35, r * 0.3, 0.3), Color.html("#2a2236"))
				k.box(base + Vector3(r * 0.35, h * 0.45, r * 0.85), Vector3(r * 0.35, r * 0.3, 0.3), Color.html("#2a2236"))
			"rib":
				_cyl_shape(s.x, s.y, s.r, s.h)
			"stone":
				_cyl_shape(s.x, s.y, s.r, s.h)
				# древний менгир: сужается кверху, выщерблен, с вырезанными светящимися знаками
				var yaw2: float = s.x * 0.1
				var sd2: float = s.x * 0.017 + s.y * 0.031
				var bsy := Basis(Vector3.UP, yaw2)
				k.mid = MeshKit.ROCK
				k.box(base, Vector3(r * 1.5, h * 0.42, r * 1.1), c("stoneDark"), yaw2, false, null, 0.92)
				k.box(base + Vector3(0, h * 0.42, 0), Vector3(r * 1.38, h * 0.36, r * 1.0), c("stoneDark").lightened(0.04), yaw2 + 0.04, false, null, 0.9)
				k.box(base + Vector3(0, h * 0.78, 0), Vector3(r * 1.24, h * 0.18, r * 0.9), c("stoneDark"), yaw2 - 0.03, false, null, 0.8)
				k.blob(base + Vector3(0, h * 0.97, 0), Vector3(r * 0.66, h * 0.08, r * 0.5), c("stone"), sd2, 0.3, false, null, 1, false, yaw2)
				if quality > 0:
					for ch in 4:
						var cy2 := h * (0.15 + ch * 0.2)
						var side := 1.0 if ch % 2 == 0 else -1.0
						k.blob(base + bsy * Vector3(side * r * 0.72, cy2, r * 0.2), Vector3(r * 0.12, h * 0.05, r * 0.25), c("stoneDark").darkened(0.12), sd2 + ch, 0.4, false, null, 1, false, yaw2)
				k.mid = MeshKit.PLAIN
				var rc := Color.html(C.core).darkened(0.2)
				for face: float in [-1.0, 1.0]:
					for g in 4:
						var gy := h * (0.25 + g * 0.13)
						var gx := (0.18 if g % 2 == 0 else -0.12) * r
						k.box(base + bsy * Vector3(gx, gy, face * r * 0.53), Vector3(r * 0.12, h * 0.07, 0.04), rc, yaw2, true)
						k.box(base + bsy * Vector3(gx + r * 0.12, gy + h * 0.02, face * r * 0.53), Vector3(r * 0.18, h * 0.015, 0.04), rc, yaw2, true)
				k.mid = MeshKit.LEAF
				k.blob(base + Vector3(0, 0.1, 0), Vector3(r * 0.95, 0.35, r * 0.75), c("moss"), sd2, 0.35, false, null, 1, true, yaw2)
				k.mid = MeshKit.PLAIN
				stones.append(Vector2(s.x, s.y))
			"pole":
				k.rod(base, base + Vector3(0, h, 0), 0.12, c("woodDark"))
				_cyl_shape(s.x, s.y, s.r, s.h)
			"pillar":
				_cyl_shape(s.x, s.y, s.r, s.h)
				k.cyl(base, r * 1.15, r * 0.95, h, c("stone"), 8, false, c("stoneLight"))
				k.cyl(base + Vector3(0, h, 0), r * 1.2, r * 1.2, 0.5, c("stoneDark"), 8)
			"crane":
				_cyl_shape(s.x, s.y, s.r * 0.5, s.h)
				k.box(base, Vector3(r, h, r), c("woodDark"))
				k.rod(base + Vector3(0, h, 0), base + Vector3(0, h * 0.9, 5.5), 0.15, c("wood"))
				k.rod(base + Vector3(0, h * 0.9, 5.5), base + Vector3(0, h * 0.4, 5.5), 0.03, c("metalDark"))
			"windmill":
				_cyl_shape(s.x, s.y, s.r, s.h)
				k.mid = MeshKit.STONE
				k.cyl(base, r * 1.16, r * 1.12, 1.0, c("stoneDark"), 8)
				k.mid = MeshKit.PLASTER
				k.cyl(base, r * 1.1, r * 0.75, h, Color.html(PLASTER[0]), 8)
				k.mid = MeshKit.TILE
				k.cyl(base + Vector3(0, h, 0), r * 0.9, 0.0, r * 1.1, Color.html(ROOFS[2]), 8)
				# ось выходит из-под крыши вперёд; крылья вращаются перед башней, не задевая её
				var hy := h * 0.86
				var hub := base + Vector3(0, hy, r * 1.1 + 0.9)
				var sl := minf(7.0, hy - 1.2)
				k.mid = MeshKit.WOOD
				k.rod(base + Vector3(0, hy, r * 0.5), hub + Vector3(0, 0, 0.25), 0.22, c("woodDark"), 8)
				k.cyl(hub + Vector3(0, -0.35, 0.1), 0.35, 0.35, 0.7, c("woodDark"), 8)
				for i in 4:
					var a := TAU * i / 4.0 + 0.4
					var tip := hub + Vector3(cos(a), sin(a), 0) * sl
					var side := Vector3(-sin(a), cos(a), 0) * 0.9
					k.mid = MeshKit.WOOD
					k.beam(hub, tip, 0.18, 0.12, c("woodDark"))
					k.mid = MeshKit.CANVAS
					k.sheet(hub + (tip - hub) * 0.22 + Vector3(0, 0, 0.05), tip + Vector3(0, 0, 0.05), tip + side + Vector3(0, 0, 0.05), hub + (tip - hub) * 0.22 + side + Vector3(0, 0, 0.05), c("tent"))
					# решётка крыла
					k.mid = MeshKit.WOOD
					for fr: float in [0.45, 0.7, 0.95]:
						var p0 := hub + (tip - hub) * fr + Vector3(0, 0, 0.09)
						k.beam(p0, p0 + side, 0.06, 0.05, c("wood"))
				k.mid = MeshKit.PLAIN
			"hay":
				_cyl_shape(s.x, s.y, s.r, s.h)
				k.cyl(base, r, r * 0.9, h * 0.65, c("hay"), 8)
				k.cyl(base + Vector3(0, h * 0.65, 0), r * 0.9, 0.0, h * 0.5, c("hay").darkened(0.05), 8)
			_:
				_cyl_shape(s.x, s.y, s.r, s.h)
				k.cyl(base, r, r, h, c("stone"))

# ---------- стены, ворота, башни ----------
func _outward(cx: float, cy: float, horiz: bool) -> float:
	var R: Dictionary = G.W.RING
	if horiz: return -1.0 if cy < (R.y0 + R.y1) * 0.5 else 1.0
	return -1.0 if cx < (R.x0 + R.x1) * 0.5 else 1.0

## верх стены: зубцы снаружи с навесом на консолях, низкий парапет внутри
func _parapet(k: MeshKit, base: Vector3, A: Vector3, O: Vector3, L: float, T: float, h: float, yaw: float) -> void:
	k.mid = MeshKit.STONE
	var top := base + Vector3(0, h, 0)
	var ow := O * (T * 0.5 + 0.05)
	k.box(top + ow - O * 0.3, Vector3(L, 0.9, 0.7), c("stone"), yaw, false, c("stoneLight"))
	k.box(top - O * (T * 0.5 - 0.25), Vector3(L, 0.7, 0.45), c("stone"), yaw, false, c("stoneLight"))
	var n := int(L / 1.9)
	for i in n:
		var f := (i + 0.5) / n * L - L * 0.5
		k.box(top + ow - O * 0.3 + A * f + Vector3(0, 0.9, 0), Vector3(1.05, 1.0, 0.7), c("stone"), yaw, false, c("stoneLight"))
	if quality > 0:
		var m := int(L / 1.25)
		for i in m:
			var f := (i + 0.5) / m * L - L * 0.5
			k.box(top + ow + O * 0.12 + A * f - Vector3(0, 1.0, 0), Vector3(0.32, 1.0, 0.45), c("stoneDark"), yaw, false, null, 0.8)
		k.box(top + ow + O * 0.1 - Vector3(0, 0.12, 0), Vector3(L, 0.14, 0.55), c("stoneLight"), yaw)
	k.mid = MeshKit.PLAIN

func _wall(k: MeshKit, s: Dictionary, base: Vector3, size: Vector3) -> void:
	var horiz: bool = s.w > s.d
	var L: float = size.x if horiz else size.z
	var T: float = size.z if horiz else size.x
	var o := _outward(s.x + s.w * 0.5, s.y + s.d * 0.5, horiz)
	var A := Vector3(1, 0, 0) if horiz else Vector3(0, 0, 1)
	var O := (Vector3(0, 0, 1) if horiz else Vector3(1, 0, 0)) * o
	var yaw := 0.0 if horiz else PI * 0.5
	var h := size.y
	k.mid = MeshKit.STONE
	k.box(base, Vector3(L, h, T), c("stone"), yaw, false, c("stoneLight"))
	k.box(base + O * 0.25, Vector3(L, 2.2, T + 1.0), c("stoneDark"), yaw, false, null, 0.94)
	k.box(base + Vector3(0, h * 0.62, 0) + O * (T * 0.5 + 0.1), Vector3(L, 0.35, 0.4), c("stoneLight"), yaw)
	var n := int(L / 6.5)
	for i in n:
		var f := (i + 0.5) / n * L - L * 0.5
		k.box(base + A * f + O * (T * 0.5 + 0.6), Vector3(1.7, h * 0.58, 1.3), c("stone"), yaw, false, c("stoneLight"), 0.6)
		if quality > 0:
			for yy: float in [0.38, 0.8]:
				var g := f + 3.25 if i < n - 1 else f - 3.25
				k.box(base + A * g + O * (T * 0.5 + 0.03) + Vector3(0, h * yy, 0), Vector3(0.2, 1.4, 0.08), Color.html("#2a2236"), yaw)
	# со стороны города — ряд деревянных лесов-лестниц через пролёт
	if quality > 1:
		k.mid = MeshKit.WOOD
		var st0 := base - O * (T * 0.5 + 0.9) + A * (L * 0.3)
		for i in 9:
			k.box(st0 + A * (i * 0.55) + Vector3(0, i * h / 10.0, 0), Vector3(0.6, 0.15, 1.6), c("wood"), yaw)
		k.rod(st0 - O * 0.75, st0 - O * 0.75 + A * 5.0 + Vector3(0, h * 0.9, 0), 0.07, c("woodDark"), 4)
	_parapet(k, base, A, O, L, T, h, yaw)

func _gate(k: MeshKit, s: Dictionary, base: Vector3, size: Vector3, z0: float) -> void:
	var horiz: bool = s.w > s.d
	var L: float = size.x if horiz else size.z
	var T: float = size.z if horiz else size.x
	var o := _outward(s.x + s.w * 0.5, s.y + s.d * 0.5, horiz)
	var A := Vector3(1, 0, 0) if horiz else Vector3(0, 0, 1)
	var O := (Vector3(0, 0, 1) if horiz else Vector3(1, 0, 0)) * o
	var yaw := 0.0 if horiz else PI * 0.5
	var h := size.y
	k.mid = MeshKit.STONE
	k.box(base + Vector3(0, z0, 0), Vector3(L, h - z0, T), c("stone"), yaw, false, c("stoneLight"))
	# арка: заполняем углы над полукругом
	var r := L * 0.5
	var n := (28 if quality > 1 else 14) if quality > 0 else 6  # ступени свода — мельче, арка ровнее
	for i in n:
		var x0 := -L * 0.5 + i * L / n
		var xm := x0 + L / n * 0.5
		var yy := z0 - r + sqrt(maxf(0.0, r * r - xm * xm))
		if z0 - yy > 0.05:
			k.box(base + A * xm + Vector3(0, yy, 0), Vector3(L / n + 0.01, z0 - yy, T), c("stone"), yaw)
	# замковые камни по контуру арки
	if quality > 0:
		for i in 9:
			var an := PI * (i + 0.5) / 9.0
			var p := base + A * (cos(an) * r) + Vector3(0, z0 - r + sin(an) * r, 0) + O * (T * 0.5 + 0.05)
			k.box(p - Vector3(0, 0.35, 0), Vector3(0.7, 0.7, 0.25), c("stoneLight"), yaw)
	# поднятая решётка: зубья видны под сводом, сама она — внутри арки, не шире проёма
	k.mid = MeshKit.METAL
	var spring := z0 - r                 # где начинается свод
	var hb := z0 - minf(1.8, r * 0.55)   # низ поднятой решётки
	var arch_y := func(x: float) -> float: return spring + sqrt(maxf(0.0, r * r - x * x))
	var arch_x := func(y: float) -> float: return sqrt(maxf(0.0, r * r - (y - spring) * (y - spring)))
	var bars := int(L / 0.6)
	for i in range(1, bars):
		var f := -L * 0.5 + i * L / bars
		var top: float = arch_y.call(f)
		if top > hb + 0.2:
			k.beam(base + A * f + Vector3(0, hb, 0), base + A * f + Vector3(0, top, 0), 0.12, 0.12, c("metalDark"))
	for yy: float in [hb + 0.3, hb + 1.0]:
		var hx: float = arch_x.call(yy) - 0.05
		if hx > 0.3:
			k.beam(base + A * (-hx) + Vector3(0, yy, 0), base + A * hx + Vector3(0, yy, 0), 0.1, 0.1, c("metalDark"))
	# распахнутые внутрь створки — по высоте проёма у его края
	k.mid = MeshKit.WOOD
	var lh := maxf(2.5, spring - 0.15)
	for sd: float in [-1.0, 1.0]:
		var hinge := base + A * (sd * (L * 0.5 - 0.12)) - O * (T * 0.5 - 0.2)
		var leaf := hinge - O * (L * 0.46)
		k.box((hinge + leaf) * 0.5, Vector3(0.18, lh, L * 0.46) if horiz else Vector3(L * 0.46, lh, 0.18), c("wood"), 0.0, false, c("woodDark"))
		# окованные поперечины
		k.mid = MeshKit.METAL
		for by: float in [0.25, 0.75]:
			k.box((hinge + leaf) * 0.5 + A * (-sd * 0.1) + Vector3(0, lh * by, 0), Vector3(0.04, 0.16, L * 0.44) if horiz else Vector3(L * 0.44, 0.16, 0.04), c("metalDark"))
		k.mid = MeshKit.WOOD
	_parapet(k, base, A, O, L, T, h, yaw)

func _tower(k: MeshKit, base: Vector3, r: float, h: float) -> void:
	var seg := 18 if quality > 1 else 12
	k.mid = MeshKit.STONE
	k.cyl(base, r * 1.28, r * 1.08, 3.0, c("stoneDark"), seg)
	k.cyl(base + Vector3(0, 3.0, 0), r * 1.08, r, h - 3.0, c("stone"), seg, false, c("stoneLight"))
	for yy: float in [h * 0.42, h * 0.74]:
		k.cyl(base + Vector3(0, yy, 0), r * 1.05, r * 1.05, 0.4, c("stoneLight"), seg)
	# консоли и зубчатый парапет (верх — ровная площадка на высоте стены башни)
	var m := seg
	for i in m:
		var a := TAU * (i + 0.5) / m
		var dir := Vector3(cos(a), 0, sin(a))
		var yaw := -a + PI * 0.5
		if quality > 0:
			k.box(base + dir * (r * 1.02) + Vector3(0, h - 1.5, 0), Vector3(0.45, 1.3, 0.8), c("stoneDark"), yaw, false, null, 0.75)
		k.box(base + dir * (r * 1.05) + Vector3(0, h - 0.25, 0), Vector3(TAU * r * 1.1 / m + 0.05, 1.2, 0.65), c("stone"), yaw, false, c("stoneLight"))
		if i % 2 == 0:
			k.box(base + dir * (r * 1.05) + Vector3(0, h + 0.95, 0), Vector3(TAU * r * 1.1 / m, 1.0, 0.65), c("stone"), yaw, false, c("stoneLight"))
	# бойницы
	for yy: float in [0.3, 0.55, 0.85]:
		for i in 4:
			var a := TAU * i / 4.0 + yy * 3.0
			var dir := Vector3(cos(a), 0, sin(a))
			k.box(base + dir * (r * (1.0 if yy > 0.5 else 1.03)) + Vector3(0, h * yy - 0.7, 0), Vector3(0.22, 1.5, 0.12), Color.html("#2a2236"), -a + PI * 0.5)
	k.mid = MeshKit.WOOD
	k.rod(base + Vector3(0, h, 0), base + Vector3(0, h + 6, 0), 0.09, c("woodDark"), 6)
	k.mid = MeshKit.PLAIN
	var fl := base + Vector3(0, h + 6, 0)
	var segs := 4
	for i in segs:
		var x0 := 2.6 * i / segs
		var x1 := 2.6 * (i + 1) / segs
		k.sheet(fl + Vector3(x0, -sin(x0 * 2.0) * 0.15, 0), fl + Vector3(x1, -sin(x1 * 2.0) * 0.15, 0.0), fl + Vector3(x1, -1.4 - sin(x1 * 2.0) * 0.15, 0), fl + Vector3(x0, -1.4 - sin(x0 * 2.0) * 0.15, 0), c("banner"))

func _rock(k: MeshKit, s: Dictionary, base: Vector3, r: float, h: float) -> void:
	var t2 := _seed_of(s.x, s.y)
	var sd: float = s.x * 0.013 + s.y * 0.029
	# столкновение — выпуклая оболочка тех же комков, что и на экране
	var pts := PackedVector3Array()
	var parts := [[Vector3(0, h * 0.35, 0), Vector3(r * 1.05, h * 0.8, r * 0.9)]]
	if quality > 0:
		parts.append([Vector3(r * 0.75, h * 0.18, r * 0.35), Vector3(r * 0.55, h * 0.45, r * 0.5)])
		parts.append([Vector3(-r * 0.6, h * 0.12, -r * 0.5), Vector3(r * 0.45, h * 0.3, r * 0.45)])
	var bs := Basis(Vector3.UP, sd)
	for pr in parts:
		for i in 14:
			var th := TAU * i / 14.0
			for el: float in [-0.2, 0.35, 0.8, 1.0]:
				var v := Vector3(cos(th) * cos(el * 1.4), sin(el * 1.4), sin(th) * cos(el * 1.4))
				var q: Vector3 = pr[0] + bs * Vector3(v.x * pr[1].x, v.y * pr[1].y, v.z * pr[1].z) * 0.93
				q.y = maxf(q.y, 0.0)
				pts.append(q)
	_convex(base, pts)
	k.mid = MeshKit.ROCK
	k.blob(base + Vector3(0, h * 0.35, 0), Vector3(r * 1.05, h * 0.8, r * 0.9), c("rock"), sd, 0.28, false, c("rockDark"), 1, false, sd)
	if quality > 0:
		k.blob(base + Vector3(r * 0.75, h * 0.18, r * 0.35), Vector3(r * 0.55, h * 0.45, r * 0.5), c("rock").darkened(0.05), sd + 1.0, 0.3, false, c("rockDark"), 1, false, sd * 2.0)
		k.blob(base + Vector3(-r * 0.6, h * 0.12, -r * 0.5), Vector3(r * 0.45, h * 0.3, r * 0.45), c("rock").lightened(0.05), sd + 2.0, 0.3, false, c("rockDark"), 1, false, sd * 3.0)
	if t2.get("moss", false):
		k.mid = MeshKit.LEAF
		k.blob(base + Vector3(0, h * 0.95, 0), Vector3(r * 0.75, h * 0.22, r * 0.62), c("moss"), sd, 0.2, false, null, 1, true, sd)
	k.mid = MeshKit.PLAIN

# ---------- дома ----------
func _window(k: MeshKit, c0: Vector3, out: Vector3, along: Vector3, ww: float, wh: float, lit: bool, shut: Color, flowers: bool) -> void:
	var up := Vector3.UP
	var g := c0 + out * 0.02
	# стекло — светится ночью
	k.mid = MeshKit.PLAIN
	var yaw := atan2(along.z, along.x) * -1.0
	k.box(g - up * wh * 0.5, Vector3(ww, wh, 0.06), c("glass"), yaw, lit)
	if quality == 0: return
	k.mid = MeshKit.WOOD
	var tl := c0 + out * 0.07 - along * ww * 0.55 + up * wh * 0.55
	var tr := c0 + out * 0.07 + along * ww * 0.55 + up * wh * 0.55
	var bl := c0 + out * 0.07 - along * ww * 0.55 - up * wh * 0.55
	var br := c0 + out * 0.07 + along * ww * 0.55 - up * wh * 0.55
	var fc := c("timber")
	k.beam(tl, tr, 0.1, 0.12, fc)
	k.beam(bl, br, 0.1, 0.12, fc)
	k.beam(tl, bl, 0.1, 0.12, fc)
	k.beam(tr, br, 0.1, 0.12, fc)
	k.beam(bl - along * 0.12 + out * 0.08 - up * 0.04, br + along * 0.12 + out * 0.08 - up * 0.04, 0.12, 0.22, c("woodLight"))
	if quality > 1:
		k.beam(c0 + out * 0.05 + up * wh * 0.5, c0 + out * 0.05 - up * wh * 0.5, 0.05, 0.05, fc)
		k.beam(c0 + out * 0.05 - along * ww * 0.5, c0 + out * 0.05 + along * ww * 0.5, 0.05, 0.05, fc)
	# ставни
	for sd: float in [-1.0, 1.0]:
		var sc := c0 + out * 0.06 + along * sd * (ww * 0.55 + ww * 0.3)
		k.beam(sc + up * wh * 0.5, sc - up * wh * 0.5, ww * 0.55, 0.06, shut)
	if flowers and quality > 1:
		var pb := c0 + out * 0.25 - up * (wh * 0.55 + 0.25)
		k.beam(pb - along * ww * 0.5, pb + along * ww * 0.5, 0.3, 0.25, c("wood"))
		k.mid = MeshKit.LEAF
		for i in 4:
			var fp := pb + along * (-ww * 0.4 + i * ww * 0.27) + up * 0.18
			k.blob(fp, Vector3(0.15, 0.12, 0.15), [Color.html("#e98bb0"), Color.html("#c43c3c"), Color.html("#f6c47c"), Color.html("#86bd6e")][i], i, 0.1, false, null, 1)
	k.mid = MeshKit.PLAIN

## одна стена дома: окна, фахверк. a, b — нижние углы, out — наружу
func _facade(k: MeshKit, a: Vector3, b: Vector3, out: Vector3, y0: float, y1: float, timber: bool, lit: bool, shut: Color, door: bool, flowers: bool, win_h := 0.9) -> void:
	var along := (b - a).normalized()
	var L := a.distance_to(b)
	var n := int(L / 2.3)
	if n > 0:
		for i in n:
			var f := (i + 0.5) / n * L
			if door and i == n / 2: continue
			var cpos := a + along * f + Vector3(0, y0 + (y1 - y0) * 0.55, 0) + out * 0.01
			_window(k, cpos, out, along, 0.7 if win_h < 1.2 else 0.55, win_h, lit, shut, flowers)
	if timber and quality > 0:
		k.mid = MeshKit.WOOD
		var tc := c("timber")
		var o := out * 0.04
		k.beam(a + o + Vector3(0, y0 + 0.08, 0), b + o + Vector3(0, y0 + 0.08, 0), 0.16, 0.06, tc, out)
		# верх каркаса — под свесом крыши: скат у самой стены уже ниже карниза
		var yt := y1 - 0.2
		k.beam(a + o + Vector3(0, yt - 0.08, 0), b + o + Vector3(0, yt - 0.08, 0), 0.16, 0.06, tc, out)
		var posts := maxi(2, int(L / 1.15))
		for i in posts + 1:
			var p := a + along * (L * i / posts) + o
			var f2 := float(i) / posts
			var near_win := false
			if n > 0:
				var fw := f2 * n - 0.5
				near_win = absf(fw - roundf(fw)) < 0.3
			if not near_win or i == 0 or i == posts:
				k.beam(p + Vector3(0, y0, 0), p + Vector3(0, yt, 0), 0.15, 0.06, tc, out)
			if quality > 1 and (i == 1 or i == posts - 1):
				var q := a + along * (L * (i + (1 if i == 1 else -1)) / posts) + o
				k.beam(p + Vector3(0, y0, 0), q + Vector3(0, yt - 0.1, 0), 0.12, 0.05, tc, out)
		k.mid = MeshKit.PLAIN

func _house(k: MeshKit, s: Dictionary, kind: String) -> void:
	var t := _seed_of(s.x, s.y)
	var seed: float = t.get("seed", fmod(absf(s.x * 0.013 + s.y * 0.007), 1.0))
	var cx: float = s.x + s.w * 0.5
	var cy: float = s.y + s.d * 0.5
	var base := P(cx, cy)
	var w: float = s.w * S
	var d: float = s.d * S
	var h: float = s.h * S
	var wall_k := 0.6
	if kind == "cottage": wall_k = 0.5
	if kind == "church": wall_k = 0.55
	if kind == "crypt": wall_k = 0.72
	var wh := h * wall_k
	var rise := h - wh
	var plaster := Color.html(PLASTER[int(seed * 6.0) % 6])
	var roof := Color.html(ROOFS[int(seed * 28.0) % 4])
	var shut := Color.html(["#3f6b5a", "#8a3b34", "#3d5878", "#8a6a2f"][int(seed * 17.0) % 4])
	var roof_mid := MeshKit.TILE
	if kind == "cottage":
		roof = c("thatch")
		roof_mid = MeshKit.THATCH
	if kind == "barracks": roof = Color.html(ROOFS[1])
	if kind == "church":
		plaster = c("stoneLight")
		roof = Color.html(ROOFS[1])
	if kind == "crypt":
		plaster = c("stoneDark")
		roof = c("stone")
		roof_mid = MeshKit.STONE
	var along_x := w >= d
	var yaw := 0.0 if along_x else PI * 0.5
	var B := Basis(Vector3.UP, yaw)
	var lw := w if along_x else d
	var ld := d if along_x else w
	var two := (kind == "house" or kind == "barracks") and wh > 4.2
	var jet := 0.3 if two and kind == "house" else 0.0
	# столкновения: стены и двускатная крыша
	_box_shape(base + Vector3(0, wh * 0.5, 0), Vector3(w, wh, d))
	var sh := ConvexPolygonShape3D.new()
	var o := 0.3 + jet
	sh.points = PackedVector3Array([
		Vector3(-lw * 0.5 - o, 0, -ld * 0.5 - o), Vector3(lw * 0.5 + o, 0, -ld * 0.5 - o),
		Vector3(lw * 0.5 + o, 0, ld * 0.5 + o), Vector3(-lw * 0.5 - o, 0, ld * 0.5 + o),
		Vector3(-lw * 0.5 - o, rise, 0), Vector3(lw * 0.5 + o, rise, 0)])
	var cs := CollisionShape3D.new()
	cs.shape = sh
	cs.position = base + Vector3(0, wh, 0)
	cs.rotation.y = yaw
	roofs.add_child(cs)
	var L := func(x: float, y: float, z: float) -> Vector3: return base + B * Vector3(x, y, z)
	var lit := kind != "crypt"
	# цоколь
	k.mid = MeshKit.STONE
	k.box(base, Vector3(lw + 0.14, 0.65, ld + 0.14), c("stoneDark"), yaw, false, null, 0.97)
	var f1 := wh * 0.5 if two else wh
	var stone_walls := kind == "church" or kind == "crypt" or (two and seed > 0.6)
	k.mid = MeshKit.STONE if stone_walls else MeshKit.PLASTER
	k.box(base, Vector3(lw, f1, ld), c("stone") if stone_walls and kind != "church" and kind != "crypt" else plaster, yaw)
	if two:
		k.mid = MeshKit.PLASTER
		k.box(L.call(0, f1, 0), Vector3(lw, wh - f1, ld + jet * 2.0), plaster, yaw)
		k.mid = MeshKit.WOOD
		k.box(L.call(0, f1 - 0.15, 0), Vector3(lw + 0.1, 0.3, ld + jet * 2.0 + 0.1), c("timber"), yaw)
		if jet > 0.0 and quality > 0:
			var nj := int(lw / 0.9)
			for i in nj:
				var fx := -lw * 0.5 + (i + 0.5) * lw / nj
				for sz: float in [-1.0, 1.0]:
					k.beam(L.call(fx, f1 - 0.15, sz * (ld * 0.5 - 0.2)), L.call(fx, f1 - 0.15, sz * (ld * 0.5 + jet + 0.05)), 0.14, 0.18, c("timber"))
	# фасады: длинные стороны (перед +z, зад -z) и торцы
	var timber := kind == "house" or kind == "cottage" or kind == "barracks"
	var floors := [[0.0, f1, ld * 0.5, false]]
	if two: floors.append([f1, wh, ld * 0.5 + jet, true])
	for fl in floors:
		var y0: float = fl[0]
		var y1: float = fl[1]
		var hz: float = fl[2]
		var upper: bool = fl[3]
		var tb := timber and (upper or not two)
		var wn := 1.5 if kind == "church" else 0.9
		for sz: float in [1.0, -1.0]:
			var a: Vector3 = L.call(-lw * 0.5 * sz, 0, hz * sz)
			var b: Vector3 = L.call(lw * 0.5 * sz, 0, hz * sz)
			_facade(k, a, b, B * Vector3(0, 0, sz), y0, y1, tb, lit, shut, sz > 0 and not upper, upper and seed > 0.35, wn)
		if upper or not two:
			for sx: float in [1.0, -1.0]:
				var a2: Vector3 = L.call(lw * 0.5 * sx, 0, -hz * sx)
				var b2: Vector3 = L.call(lw * 0.5 * sx, 0, hz * sx)
				if ld > 3.5: _facade(k, a2, b2, B * Vector3(sx, 0, 0), y0, y1, tb, lit, shut, false, false, wn)
	# дверь с наличником и козырьком
	var dh := minf(2.1, f1 * 0.8)
	var dp: Vector3 = L.call(0, 0, ld * 0.5 + 0.03)
	var fwd := B * Vector3(0, 0, 1)
	var side := B * Vector3(1, 0, 0)
	k.mid = MeshKit.WOOD
	k.beam(dp + Vector3(0, 0, 0), dp + Vector3(0, dh, 0), 1.1, 0.08, c("door"))
	# козырёк — только если помещается под свесом крыши (у низких хижин его заменяет сам свес)
	var ro0 := 0.55 if kind == "cottage" else 0.4
	var slope := rise / (ld * 0.5 + jet)
	var top_lim := (f1 - 0.3) if two else (wh - minf(0.9, ro0) * slope - (0.35 if kind == "cottage" else 0.16))
	var canopy := dh + 0.75 <= top_lim
	if quality > 0:
		for sd: float in [-0.6, 0.6]:
			k.beam(dp + side * sd + fwd * 0.05, dp + side * sd + fwd * 0.05 + Vector3(0, dh + 0.1, 0), 0.14, 0.12, c("timber"))
		k.beam(dp - side * 0.7 + fwd * 0.05 + Vector3(0, dh + 0.1, 0), dp + side * 0.7 + fwd * 0.05 + Vector3(0, dh + 0.1, 0), 0.16, 0.14, c("timber"))
	if quality > 0 and canopy:
		k.mid = roof_mid
		k.gable(dp + fwd * 0.45 + Vector3(0, dh + 0.25, 0), 1.6, 0.9, 0.45, roof, yaw + PI * 0.5, 0.1, c("timber"), 0.06)
		if kind != "crypt":
			k.mid = MeshKit.STONE
			k.box(dp + fwd * 0.45, Vector3(1.3, 0.18, 0.7), c("stone"), yaw)
	if kind == "crypt":
		k.mid = MeshKit.STONE
		for sd: float in [-1.0, 1.0]:
			k.cyl(dp + side * sd * 1.2 + fwd * 1.0, 0.28, 0.24, wh, c("stoneLight"), 10)
	# крыша
	k.mid = roof_mid
	var ro := 0.55 if kind == "cottage" else 0.4
	k.gable(L.call(0, wh, 0), lw, ld + jet * 2.0, rise, roof, yaw, ro, plaster.darkened(0.05) if kind != "crypt" else plaster, 0.35 if kind == "cottage" else 0.16)
	if quality > 0 and kind != "cottage":
		k.mid = MeshKit.TILE
		k.beam(L.call(-lw * 0.5 - ro, wh + rise + 0.03, 0), L.call(lw * 0.5 + ro, wh + rise + 0.03, 0), 0.32, 0.18, roof.darkened(0.25))
	# стропила под свесом
	if quality > 1 and kind != "crypt" and kind != "church":
		k.mid = MeshKit.WOOD
		var nr := int(lw / 0.8)
		for i in nr + 1:
			var fx := -lw * 0.5 + i * lw / nr
			for sz: float in [-1.0, 1.0]:
				var hz2 := ld * 0.5 + jet
				k.beam(L.call(fx, wh - 0.15, sz * (hz2 - 0.1)), L.call(fx, wh - 0.15 - ro * rise / (ld * 0.5), sz * (hz2 + ro - 0.05)), 0.1, 0.12, c("timber"))
	# слуховые окна
	if (kind == "house" or kind == "barracks") and lw > 6.5 and quality > 0:
		var nd := 1 if lw < 10 else 2
		for i in nd:
			var fx := (i + 0.5) / nd * lw - lw * 0.5
			var dz := ld * 0.22
			var dy := wh + rise * (1.0 - dz / (ld * 0.5 + 0.0001)) * 0.55
			var dpos: Vector3 = L.call(fx, dy - 0.4, dz + 0.5)
			k.mid = MeshKit.PLASTER
			k.box(dpos, Vector3(1.3, 1.3, 1.3), plaster, yaw)
			_window(k, dpos + fwd * 0.66 + Vector3(0, 0.75, 0), fwd, side, 0.55, 0.7, lit, shut, false)
			k.mid = roof_mid
			k.gable(dpos + Vector3(0, 1.3, 0), 1.3, 1.3, 0.7, roof, yaw + PI * 0.5, 0.15, plaster, 0.1)
	# труба
	if kind == "house" or kind == "cottage" or kind == "barracks":
		k.mid = MeshKit.STONE
		var chx := lw * (0.3 if seed > 0.5 else -0.3)
		var chz := ld * 0.12
		var ch: Vector3 = L.call(chx, wh + rise * 0.3, chz)
		k.box(ch, Vector3(0.7, rise * 0.85 + 0.6, 0.7), c("stoneDark"), yaw)
		k.box(ch + Vector3(0, rise * 0.85 + 0.6, 0), Vector3(0.9, 0.18, 0.9), c("stone"), yaw)
		if quality > 1:
			k.box(ch + Vector3(0, rise * 0.85 + 0.78, 0), Vector3(0.4, 0.25, 0.4), c("metalDark"), yaw)
	# церковь: контрфорсы, круглое окно-роза, шпиль на коньке
	if kind == "church":
		k.mid = MeshKit.STONE
		var nb := int(lw / 3.0)
		for i in nb + 1:
			var fx := -lw * 0.5 + i * lw / nb
			for sz: float in [-1.0, 1.0]:
				k.box(L.call(fx, 0, sz * (ld * 0.5 + 0.45)), Vector3(0.7, wh * 0.85, 0.9), c("stone"), yaw, false, c("stoneLight"), 0.55)
		var gx: Vector3 = L.call(lw * 0.5 + 0.05, wh + rise * 0.35, 0)
		k.mid = MeshKit.PLAIN
		k.rod(gx, gx + B * Vector3(0.12, 0, 0), 1.0, Color.html("#c9a24a"), 12)
		k.rod(gx + B * Vector3(0.05, 0, 0), gx + B * Vector3(0.14, 0, 0), 0.8, c("glass"), 12)
		k.mid = MeshKit.METAL
		k.rod(L.call(-lw * 0.35, h, 0), L.call(-lw * 0.35, h + 2.6, 0), 0.07, c("metalDark"), 4)
		k.beam(L.call(-lw * 0.35 - 0.6, h + 2.0, 0), L.call(-lw * 0.35 + 0.6, h + 2.0, 0), 0.08, 0.08, c("metalDark"))
	k.mid = MeshKit.PLAIN


func _stall(k: MeshKit, base: Vector3, size: Vector3, awn: String) -> void:
	k.box(base, Vector3(size.x, 1.05, size.z), c("wood"), 0.0, false, c("woodLight"))
	var hz := size.z * 0.5 + 0.8
	var hx := size.x * 0.5
	for sx: float in [-hx, hx]:
		k.rod(base + Vector3(sx, 0, -size.z * 0.5), base + Vector3(sx, 2.8, -size.z * 0.5), 0.07, c("woodDark"))
		k.rod(base + Vector3(sx, 0, hz), base + Vector3(sx, 2.3, hz), 0.07, c("woodDark"))
	k.sheet(base + Vector3(-hx, 2.8, -size.z * 0.5), base + Vector3(hx, 2.8, -size.z * 0.5), base + Vector3(hx, 2.3, hz), base + Vector3(-hx, 2.3, hz), Color.html(awn))
	for i in 4:
		k.blob(base + Vector3(-hx + 0.4 + i * size.x / 4.0, 1.2, 0), Vector3(0.22, 0.18, 0.22), Color.html(["#e8a33a", "#8fbf4a", "#c43c3c", "#f0d060"][i]), i, 0.1)

func _prop(k: MeshKit, kind: String, base: Vector3, size: Vector3, s: Dictionary) -> void:
	k.mid = MeshKit.WOOD if kind in ["crates", "cart", "rack"] else MeshKit.PLAIN
	if kind in ["grave", "altar", "pump"]: k.mid = MeshKit.ROCK
	_prop_parts(k, kind, base, size, s)
	k.mid = MeshKit.PLAIN

func _prop_parts(k: MeshKit, kind: String, base: Vector3, size: Vector3, s: Dictionary) -> void:
	match kind:
		"barrels":
			var n := maxi(2, int(size.x / 0.8))
			k.mid = MeshKit.WOOD
			for i in n:
				var bp := base + Vector3(-size.x * 0.5 + (i + 0.5) * size.x / n, 0, 0)
				var bh: float = size.y
				k.cyl(bp, 0.32, 0.4, bh * 0.5, c("wood"), 12, false, null, 0.0, true)
				k.cyl(bp + Vector3(0, bh * 0.5, 0), 0.4, 0.32, bh * 0.5, c("wood"), 12, false, c("woodDark"))
				k.mid = MeshKit.METAL
				for hy: float in [0.12, 0.42, 0.58, 0.88]:
					var hr := lerpf(0.32, 0.4, 1.0 - absf(hy - 0.5) * 2.0) + 0.015
					k.cyl(bp + Vector3(0, bh * hy - 0.03, 0), hr, hr, 0.06, c("metalDark"), 12)
				k.mid = MeshKit.WOOD
			k.mid = MeshKit.PLAIN
		"crates":
			k.box(base + Vector3(-size.x * 0.22, 0, 0), Vector3(size.x * 0.48, size.y * 0.55, size.z), c("woodLight"))
			k.box(base + Vector3(size.x * 0.25, 0, 0), Vector3(size.x * 0.45, size.y * 0.5, size.z), c("wood"))
			k.box(base + Vector3(-size.x * 0.1, size.y * 0.55, 0), Vector3(size.x * 0.4, size.y * 0.45, size.z * 0.9), c("wood"))
		"cart":
			k.box(base + Vector3(0, 0.5, 0), Vector3(size.x, size.y * 0.5, size.z * 1.4), c("wood"), 0.0, false, c("woodDark"))
			for sx: float in [-0.3, 0.3]:
				for sz: float in [-1.0, 1.0]:
					var wc := base + Vector3(size.x * sx, 0.45, sz * size.z * 0.75)
					k.rod(wc - Vector3(0, 0, 0.08), wc + Vector3(0, 0, 0.08), 0.45, c("woodDark"), 8)
			k.rod(base + Vector3(size.x * 0.5, 0.6, 0), base + Vector3(size.x * 0.5 + 1.6, 0.3, 0), 0.06, c("woodDark"))
		"rack":
			k.rod(base + Vector3(-size.x * 0.5, 0, 0), base + Vector3(-size.x * 0.5, size.y, 0), 0.07, c("woodDark"))
			k.rod(base + Vector3(size.x * 0.5, 0, 0), base + Vector3(size.x * 0.5, size.y, 0), 0.07, c("woodDark"))
			k.rod(base + Vector3(-size.x * 0.5, size.y * 0.85, 0), base + Vector3(size.x * 0.5, size.y * 0.85, 0), 0.06, c("woodDark"))
			for i in 4:
				var x := -size.x * 0.35 + i * size.x * 0.23
				k.rod(base + Vector3(x, 0.1, 0.1), base + Vector3(x + 0.1, size.y * 0.95, 0.05), 0.04, c("steel"), 4)
		"anvil":
			# колода и наковальня с рогом, а не просто брусок
			k.mid = MeshKit.BARK
			k.cyl(base, 0.42, 0.38, 0.6, c("trunk"), 10, false, c("woodLight"))
			k.mid = MeshKit.METAL
			var ay := base + Vector3(0, 0.6, 0)
			k.box(ay, Vector3(0.62, 0.14, 0.42), c("metalDark"))
			k.box(ay + Vector3(0, 0.14, 0), Vector3(0.34, 0.2, 0.24), c("metalDark"))
			k.box(ay + Vector3(0.05, 0.34, 0), Vector3(0.78, 0.18, 0.32), c("metalDark"), 0.0, false, c("steel"))
			k.rod(ay + Vector3(0.44, 0.43, 0), ay + Vector3(0.82, 0.47, 0), 0.12, c("metalDark"), 8, 0.02)
			# молот на колоде
			k.mid = MeshKit.WOOD
			k.rod(base + Vector3(-0.25, 0.62, 0.3), base + Vector3(0.2, 0.62, 0.45), 0.03, c("wood"), 5)
			k.mid = MeshKit.METAL
			k.box(base + Vector3(-0.3, 0.6, 0.28), Vector3(0.14, 0.12, 0.1), c("metal"))
		"pump":
			k.box(base, Vector3(size.x, 0.4, size.z + 0.4), c("stoneDark"))
			k.cyl(base + Vector3(0, 0.4, 0), 0.55, 0.55, size.y * 0.9, c("copper"), 10, false, c("metal"))
			k.rod(base + Vector3(0.5, size.y * 0.6, 0), base + Vector3(1.3, size.y * 0.6, 0), 0.08, c("metalDark"))
			k.box(base + Vector3(0, size.y * 0.85 + 0.4, 0), Vector3(0.25, 0.25, 0.25), Color.html(C.core), 0.0, true)
		"grave":
			k.box(base, Vector3(size.x, size.y, size.z * 0.6), c("stoneDark"), 0.0, false, c("stone"))
		"altar":
			k.box(base, size, c("stone"), 0.0, false, c("stoneLight"))
			k.box(base + Vector3(0, size.y, 0), Vector3(size.x * 0.3, 0.15, size.z * 0.5), Color.html(C.core).darkened(0.4), 0.0, true)
		_:
			k.box(base, size, c("wood"))

# ---------- деревья ----------
func _crown(k: MeshKit, at: Vector3, r: float, col: Color, light: Color, sd: float, n: int) -> void:
	k.mid = MeshKit.LEAF
	k.blob(at, Vector3(r, r * 0.82, r), col, sd, 0.16)
	if quality == 0: return
	for i in n:
		var a := sd * 2.3 + TAU * i / n
		var off := Vector3(cos(a) * r * 0.62, (0.15 + 0.25 * sin(i * 1.7 + sd)) * r, sin(a) * r * 0.62)
		k.blob(at + off, Vector3(r * 0.55, r * 0.48, r * 0.55), light if i % 2 == 0 else col.darkened(0.05), sd + i, 0.18)
	k.blob(at + Vector3(0, r * 0.55, 0), Vector3(r * 0.6, r * 0.45, r * 0.6), light, sd + 9.0, 0.16)

func _tree(k: MeshKit, x: float, y: float, t: Dictionary) -> void:
	var type: String = t.get("type", "oak")
	var h: float = t.get("h", 110) * S
	var cr: float = t.get("r", 28) * S * 1.45
	var autumn: bool = t.get("autumn", false)
	var base := P(x, y)
	var sd := x * 0.013 + y * 0.007
	var seg := 8 if quality > 0 else 5
	match type:
		"pine":
			_pine(k, x, y, t.get("h", 110) * 1.15, t.get("r", 28), autumn)
		"birch":
			k.mid = MeshKit.BARK
			k.cyl(base, 0.3, 0.16, h * 0.82, c("birchBark"), seg)
			if quality > 0:
				k.mid = MeshKit.PLAIN
				for i in 6:
					var a := sd + i * 2.1
					k.box(base + Vector3(cos(a) * 0.24, h * (0.1 + i * 0.11), sin(a) * 0.24), Vector3(0.14, 0.06, 0.06), Color.html("#2a2a2a"), -a)
				k.mid = MeshKit.BARK
				for i in 3:
					var a2 := sd + i * 2.1
					k.curve([base + Vector3(0, h * (0.45 + i * 0.1), 0), base + Vector3(cos(a2) * 0.8, h * (0.55 + i * 0.1), sin(a2) * 0.8), base + Vector3(cos(a2) * 1.3, h * (0.68 + i * 0.08), sin(a2) * 1.3)], 0.08, 0.03, c("birchBark"), 5)
			var lc := c("birch") if not autumn else c("leafAutumnLight")
			k.mid = MeshKit.LEAF
			k.blob(base + Vector3(0, h * 0.72, 0), Vector3(cr * 0.72, cr * 1.25, cr * 0.72), lc, sd, 0.2)
			if quality > 0:
				k.blob(base + Vector3(cr * 0.5, h * 0.58, 0.2), Vector3(cr * 0.5, cr * 0.7, cr * 0.5), lc.lightened(0.06), sd + 1.0, 0.2)
				k.blob(base + Vector3(-cr * 0.4, h * 0.85, -0.3), Vector3(cr * 0.45, cr * 0.6, cr * 0.45), lc.darkened(0.05), sd + 2.0, 0.2)
		"dead":
			k.mid = MeshKit.BARK
			var dc := c("trunk").darkened(0.25)
			k.cyl(base, 0.4, 0.12, h * 0.85, dc, seg)
			for i in 5:
				var a := sd + i * 1.3
				var y0 := h * (0.35 + i * 0.1)
				k.curve([base + Vector3(0, y0, 0), base + Vector3(cos(a) * 1.0, y0 + 0.9, sin(a) * 1.0), base + Vector3(cos(a + 0.4) * 1.9, y0 + 1.1, sin(a + 0.4) * 1.9), base + Vector3(cos(a + 0.7) * 2.3, y0 + 1.8, sin(a + 0.7) * 2.3)], 0.12, 0.02, dc, 5)
		_:
			var leaf := c("leafAutumn") if autumn else c("leaf")
			var light := c("leafAutumnLight") if autumn else c("leafLight")
			k.mid = MeshKit.BARK
			k.cyl(base, 0.55, 0.32, h * 0.6, c("trunk"), seg)
			if quality > 0:
				# корни и ветви
				for i in 4:
					var a := sd + TAU * i / 4.0
					k.curve([base + Vector3(cos(a) * 0.25, 0.6, sin(a) * 0.25), base + Vector3(cos(a) * 0.7, 0.15, sin(a) * 0.7), base + Vector3(cos(a) * 1.1, -0.05, sin(a) * 1.1)], 0.2, 0.06, c("trunk"), 5)
				for i in 3:
					var a2 := sd + TAU * i / 3.0 + 0.5
					k.curve([base + Vector3(0, h * 0.45, 0), base + Vector3(cos(a2) * cr * 0.35, h * 0.58, sin(a2) * cr * 0.35), base + Vector3(cos(a2) * cr * 0.7, h * 0.7, sin(a2) * cr * 0.7)], 0.2, 0.08, c("trunk"), 5)
			_crown(k, base + Vector3(0, h * 0.72, 0), cr, leaf, light, sd, 5 if quality > 1 else 3)
			if type == "fruit":
				k.mid = MeshKit.PLAIN
				for i in 7:
					var a := i * 0.9 + sd
					k.blob(base + Vector3(cos(a) * cr * 0.95, h * 0.62 + sin(i) * 0.6, sin(a) * cr * 0.95), Vector3(0.16, 0.16, 0.16), Color.html("#c43c3c"), i, 0.0, false, null, 1)
	k.mid = MeshKit.PLAIN

func _pine(k: MeshKit, x: float, y: float, hpx: float, rpx: float, autumn: bool) -> void:
	var base := P(x, y)
	var h := hpx * S
	var r := rpx * S * 1.35
	var sd := x * 0.1
	k.mid = MeshKit.BARK
	k.cyl(base, 0.38, 0.12, h * 0.95, c("trunk"), 6 if quality > 0 else 4)
	k.mid = MeshKit.LEAF
	var cols := [c("pineDark"), c("pine"), c("pine"), c("pineLight"), c("pineLight")]
	var tiers := 5 if quality > 1 else (4 if quality > 0 else 3)
	for i in tiers:
		var f := float(i) / tiers
		var y0 := h * (0.18 + f * 0.7)
		var rr := r * (1.25 - f * 0.9)
		var hh := h * (0.34 - f * 0.12)
		var segs := 9 if quality > 0 else 6
		# ярус с опущенными «лапами»: внешний край ниже
		var top := base + Vector3(0, y0 + hh, 0)
		var ctr := base + Vector3(0, y0 + hh * 0.3, 0)
		for j in segs:
			var a0 := sd + i + TAU * j / segs
			var a1 := sd + i + TAU * (j + 1) / segs
			var am := (a0 + a1) * 0.5
			var p0 := base + Vector3(cos(a0) * rr * 0.82, y0 + hh * 0.08, sin(a0) * rr * 0.82)
			var p1 := base + Vector3(cos(a1) * rr * 0.82, y0 + hh * 0.08, sin(a1) * rr * 0.82)
			var pm := base + Vector3(cos(am) * rr, y0 - hh * 0.06, sin(am) * rr)
			var n0 := Vector3(cos(a0), 0.7, sin(a0)).normalized()
			var n1 := Vector3(cos(a1), 0.7, sin(a1)).normalized()
			var nm := Vector3(cos(am), 0.5, sin(am)).normalized()
			k.tri_n(p0, pm, top, n0, nm, Vector3.UP, cols[i])
			k.tri_n(pm, p1, top, nm, n1, Vector3.UP, cols[i])
			k.tri(p0, pm, p1, cols[i].darkened(0.2), ctr + Vector3(0, hh, 0))
			k.tri(p0, p1, base + Vector3(0, y0, 0), cols[i].darkened(0.3), ctr + Vector3(0, hh, 0))
	k.mid = MeshKit.PLAIN

func _giant(k: MeshKit, s: Dictionary, t: Dictionary) -> void:
	var base := P(s.x, s.y)
	var r: float = s.r * S
	var h: float = s.h * S
	var sd: float = s.x * 0.01
	k.mid = MeshKit.BARK
	k.cyl(base, r * 1.4, r * 0.95, h * 0.3, c("trunk"), 12)
	k.cyl(base + Vector3(0, h * 0.3, 0), r * 0.95, r * 0.7, h * 0.7, c("trunk"), 12)
	# корни-контрфорсы
	for i in (7 if quality > 0 else 4):
		var a := sd + TAU * i / (7.0 if quality > 0 else 4.0)
		var d := Vector3(cos(a), 0, sin(a))
		k.curve([base + d * r * 0.7 + Vector3(0, 3.5, 0), base + d * r * 1.5 + Vector3(0, 1.2, 0), base + d * r * 2.4 + Vector3(0, 0.2, 0), base + d * r * 3.2 + Vector3(0, -0.3, 0)], r * 0.42, r * 0.1, c("trunk").darkened(0.08), 6)
	var cr: float = t.get("cr", 96) * S
	for p in t.get("pads", []):
		var pc := P(p.x, p.y, p.z)
		var pr: float = p.r * S * 0.78  # как у столкновения (topR) — без невидимого уступа
		var dir := Vector3(pc.x - base.x, 0, pc.z - base.z).normalized()
		k.mid = MeshKit.BARK
		k.curve([base + Vector3(0, pc.y - 2.0, 0) + dir * r * 0.5, base + dir * (pr * 0.6 + r) + Vector3(0, pc.y - 0.6, 0), pc - Vector3(0, 0.4, 0), pc + dir * pr * 1.1 + Vector3(0, 0.6, 0)], r * 0.36, r * 0.12, c("trunk"), 7)
		k.mid = MeshKit.WOOD
		k.cyl(pc - Vector3(0, 0.55, 0), pr * 0.85, pr, 0.55, c("woodDark"), 10, false, c("wood"))
		k.mid = MeshKit.LEAF
		for i in (3 if quality > 0 else 1):
			var a := sd + i * 2.1
			k.blob(pc + dir * pr * 0.9 + Vector3(cos(a) * pr * 0.6, 1.4 + i * 0.5, sin(a) * pr * 0.6), Vector3(pr * 0.55, pr * 0.35, pr * 0.55), c("leaf") if i % 2 == 0 else c("leafLight"), p.x * 0.01 + i, 0.2)
	_crown(k, base + Vector3(0, h + cr * 0.15, 0), cr * 1.15, c("leafDark"), c("leaf"), sd, 7 if quality > 1 else 4)
	k.mid = MeshKit.PLAIN


func _fire(k: MeshKit, base: Vector3, sc: float) -> void:
	for i in 4:
		var a := TAU * i / 4.0
		k.rod(base + Vector3(cos(a) * 0.7, 0.05, sin(a) * 0.7) * sc, base + Vector3(-cos(a) * 0.3, 0.4, -sin(a) * 0.3) * sc, 0.1 * sc, c("woodDark"), 5)
	k.cyl(base, 0.55 * sc, 0.0, 1.3 * sc, c("fire"), 6, true)
	k.cyl(base, 0.3 * sc, 0.0, 0.9 * sc, Color.html("#fff0a8"), 5, true)

func _dummy(x: float, y: float) -> void:
	var kit := MeshKit.new()
	kit.auto = auto_mid()
	var o := Vector3.ZERO
	kit.rod(o, o + Vector3(0, 2.0, 0), 0.08, c("woodDark"))
	kit.blob(o + Vector3(0, 1.45, 0), Vector3(0.38, 0.55, 0.3), c("hay"), x, 0.1)
	kit.blob(o + Vector3(0, 2.15, 0), Vector3(0.24, 0.24, 0.24), c("tent"), x, 0.05)
	kit.rod(o + Vector3(-0.7, 1.6, 0), o + Vector3(0.7, 1.6, 0), 0.05, c("woodDark"))
	var mi := MeshInstance3D.new()
	mi.mesh = kit.build(mat_toon, mat_glow)
	mi.position = P(x, y)
	add_child(mi)
	_cyl_shape(x, y, 6, 50)
	dummies.append({"node": mi, "x": x, "y": y, "wob": 0.0, "hits": 0})

# ---------- вещи без столкновений ----------
func _thing(t: Dictionary) -> void:
	var kind: String = t.kind
	var k := kit_at(t.x, t.y)
	var base := P(t.x, t.y)
	match kind:
		"current": Landmarks.current(k, base)
		"bush":
			var r: float = t.get("r", 12) * S * 1.4
			var bc: Color = [c("leaf"), c("leafDark"), c("leafLight")][int(t.get("v", 0)) % 3]
			k.mid = MeshKit.LEAF
			k.blob(base + Vector3(0, r * 0.7, 0), Vector3(r * 1.1, r * 0.9, r * 1.1), bc, t.x * 0.01, 0.22)
			if quality > 0:
				k.blob(base + Vector3(r * 0.7, r * 0.55, r * 0.3), Vector3(r * 0.7, r * 0.65, r * 0.7), bc.lightened(0.06), t.x * 0.02, 0.2)
				k.blob(base + Vector3(-r * 0.6, r * 0.5, -r * 0.4), Vector3(r * 0.65, r * 0.6, r * 0.65), bc.darkened(0.06), t.y * 0.02, 0.2)
			k.mid = MeshKit.PLAIN
		"log":
			var a: float = t.get("a", 0.0)
			var l: float = t.get("l", 100) * S
			var d := Vector3(cos(a), 0, sin(a)) * l * 0.5
			k.mid = MeshKit.BARK
			k.rod(base + Vector3(0, 0.35, 0) - d, base + Vector3(0, 0.35, 0) + d, 0.38, c("trunk"), 9)
			k.mid = MeshKit.WOOD
			k.cyl(base + Vector3(0, 0.35, 0) + d, 0.37, 0.37, 0.02, c("woodLight"), 9)
			k.mid = MeshKit.PLAIN
			_box_shape(base + Vector3(0, 0.36, 0), Vector3(l, 0.72, 0.72), null, -a)
		"rib":
			var sc: float = t.get("s", 1.0)
			# ребро — дуга поперёк хребта (вдоль Z); столбы столкновения стоят у её концов
			var rad := 4.2 * sc
			var prev := base + Vector3(0, 0, -rad)
			for i in range(1, 9):
				var a := PI * i / 8.0
				var p := base + Vector3(sin(a) * 0.6, sin(a) * rad * 1.2, -cos(a) * rad)
				k.rod(prev, p, 0.28 - i * 0.015, c("bone"), 5)
				prev = p
		"bannerpole":
			k.rod(base, base + Vector3(0, 7.0, 0), 0.1, c("woodDark"))
			_cyl_shape(t.x, t.y, 2.0, 105.0)
			k.sheet(base + Vector3(0.1, 6.9, 0), base + Vector3(1.5, 6.9, 0), base + Vector3(1.5, 3.8, 0), base + Vector3(0.1, 3.8, 0), c("banner"))
		"cannon":
			# пушка стоит у внешнего края стены, ствол смотрит наружу, в бойницу
			var R: Dictionary = G.W.RING
			var cx: float = t.x
			var cy: float = t.y
			var out := Vector3.ZERO
			var dmin: float = INF
			for e in [[absf(cy - R.y0), Vector3(0, 0, -1)], [absf(cy - R.y1), Vector3(0, 0, 1)], [absf(cx - R.x0), Vector3(-1, 0, 0)], [absf(cx - R.x1), Vector3(1, 0, 0)]]:
				if e[0] < dmin:
					dmin = e[0]
					out = e[1]
			if out.z < 0: cy = R.y0 + 22
			elif out.z > 0: cy = R.y1 - 22
			elif out.x < 0: cx = R.x0 + 22
			else: cx = R.x1 - 22
			var b2 := P(cx, cy, t.z)
			var yaw := atan2(out.x, out.z)
			k.box(b2 - out * 0.3, Vector3(1.0, 0.45, 1.3), c("woodDark"), yaw)
			var side := Vector3(out.z, 0, -out.x)
			for sd: float in [-0.55, 0.55]:
				k.rod(b2 - out * 0.3 + side * sd + Vector3(0, 0.3, 0) - side * sd * 0.15, b2 - out * 0.3 + side * sd * 1.15 + Vector3(0, 0.3, 0), 0.32, c("woodDark"), 8)
			k.mid = MeshKit.METAL
			k.rod(b2 + Vector3(0, 0.62, 0) - out * 1.0, b2 + Vector3(0, 0.78, 0) + out * 1.5, 0.28, c("metalDark"), 10, 0.22)
			k.cyl(b2 + Vector3(0, 0.45, 0) - out * 1.05, 0.2, 0.2, 0.32, c("metalDark"), 8)
			k.mid = MeshKit.PLAIN
			_box_shape(b2 + Vector3(0, 0.5, 0) + out * 0.1, Vector3(1.2, 1.0, 2.6) if out.x == 0 else Vector3(2.6, 1.0, 1.2))
		"laundry":
			var w: float = t.get("w", 120) * S
			var a0 := base + Vector3(-w * 0.5, 0, 0)
			var a1 := base + Vector3(w * 0.5, 0, 0)
			k.rod(a0, a0 + Vector3(0, 2.4, 0), 0.06, c("woodDark"))
			k.rod(a1, a1 + Vector3(0, 2.4, 0), 0.06, c("woodDark"))
			k.rod(a0 + Vector3(0, 2.35, 0), a1 + Vector3(0, 2.35, 0), 0.015, c("woodDark"), 3)
			var n := int(w / 1.3)
			for i in n:
				var fx := -w * 0.5 + (i + 0.5) * w / n
				k.sheet(base + Vector3(fx - 0.4, 2.33, 0), base + Vector3(fx + 0.4, 2.33, 0), base + Vector3(fx + 0.4, 1.5 - (i % 2) * 0.3, 0), base + Vector3(fx - 0.4, 1.5 - (i % 2) * 0.3, 0), Color.html(["#f4efe6", "#e98bb0", "#9fc4e8", "#f6c47c"][i % 4]))
		"fence":
			var w2: float = t.get("w", 200) * S
			var n2 := int(w2 / 1.6)
			for i in n2 + 1:
				var p := base + Vector3(-w2 * 0.5 + i * w2 / n2, 0, 0)
				k.rod(p, p + Vector3(0, 1.1, 0), 0.06, c("woodDark"), 4)
			k.rod(base + Vector3(-w2 * 0.5, 0.8, 0), base + Vector3(w2 * 0.5, 0.8, 0), 0.04, c("wood"), 4)
			k.rod(base + Vector3(-w2 * 0.5, 0.4, 0), base + Vector3(w2 * 0.5, 0.4, 0), 0.04, c("wood"), 4)
			_box_shape(base + Vector3(0, 0.55, 0), Vector3(w2, 1.1, 0.2))
		"jetty":
			k.mid = MeshKit.WOOD
			k.box(base + Vector3(0, 0.15, 0), Vector3(2.4, 0.2, 9.0), c("wood"), -0.6)
			var jb := Basis(Vector3.UP, -0.6)
			for jz: float in [-4.0, -1.5, 1.0, 3.5]:
				for jx: float in [-1.1, 1.1]:
					k.cyl(base + jb * Vector3(jx, -1.0, jz), 0.12, 0.12, 1.4, c("woodDark"), 6)
			k.mid = MeshKit.PLAIN
			_box_shape(base + Vector3(0, 0.25, 0), Vector3(2.4, 0.2, 9.0), null, -0.6)
		"boat":
			_hull(k, base + Vector3(0, -0.15, 0), 4.2, 1.5, 0.7)
			k.mid = MeshKit.WOOD
			for bx: float in [-0.7, 0.6]:
				k.box(base + Vector3(bx, 0.3, 0), Vector3(0.3, 0.06, 1.2), c("wood"))
			k.rod(base + Vector3(-0.2, 0.45, -0.5), base + Vector3(1.6, 0.0, -1.2), 0.04, c("woodLight"), 5)
			k.mid = MeshKit.PLAIN
			_box_shape(base + Vector3(0, 0.2, 0), Vector3(4.0, 0.6, 1.5))
		"sailboat":
			_hull(k, base + Vector3(0, -0.2, 0), 6.2, 2.1, 0.95)
			k.mid = MeshKit.WOOD
			k.box(base + Vector3(0, 0.25, 0), Vector3(4.4, 0.06, 1.5), c("woodLight"))
			k.mid = MeshKit.PLAIN
			_box_shape(base + Vector3(0, 0.3, 0), Vector3(6.0, 0.8, 2.0))
			k.mid = MeshKit.WOOD
			k.rod(base + Vector3(0, 0.25, 0), base + Vector3(0, 7.0, 0), 0.1, c("woodDark"))
			k.rod(base + Vector3(0, 1.5, 0), base + Vector3(2.7, 1.45, 0), 0.06, c("woodDark"))
			# парус чуть выгнут ветром: два треугольника с прогибом
			k.mid = MeshKit.CANVAS
			var bel := Vector3(0, 0, 0.35)
			k.sheet(base + Vector3(0.12, 6.8, 0), base + Vector3(1.3, 4.1, 0) + bel, base + Vector3(0.12, 4.1, 0) + bel * 0.4, base + Vector3(0.12, 6.8, 0), c("tent"))
			k.sheet(base + Vector3(0.12, 4.1, 0) + bel * 0.4, base + Vector3(1.3, 4.1, 0) + bel, base + Vector3(2.6, 1.55, 0), base + Vector3(0.12, 1.55, 0), c("tent"))
			k.mid = MeshKit.PLAIN
		"spine":
			for i in 7:
				# позвонки лежат на земле (низ чуть утоплен), а не висят над ней
				k.blob(base + Vector3(i * 1.1 - 3.0, 0.38 + sin(i * 0.6) * 0.1, 0), Vector3(0.55, 0.5, 0.5), c("bone"), i, 0.08)
			_box_shape(base + Vector3(0, 0.5, 0), Vector3(7.6, 1.0, 1.0))
		"chest":
			_chest(t)
		"berry":
			_berry(t)

## Корпус лодки: заострённые нос и корма, борта с развалом, внутри — тёмное дерево
func _hull(k: MeshKit, base: Vector3, L: float, W: float, H: float) -> void:
	k.mid = MeshKit.WOOD
	var n := 10
	var top: Array = []
	var bot: Array = []
	for i in n + 1:
		var t := -1.0 + 2.0 * i / n
		var hw := W * 0.5 * pow(maxf(0.0, 1.0 - t * t), 0.6)
		var sheer := H + absf(t) * absf(t) * 0.25  # нос и корма чуть выше
		top.append([base + Vector3(t * L * 0.5, sheer, -hw), base + Vector3(t * L * 0.5, sheer, hw)])
		bot.append([base + Vector3(t * L * 0.46, absf(t) * 0.15, -hw * 0.45), base + Vector3(t * L * 0.46, absf(t) * 0.15, hw * 0.45)])
	var ctr := base + Vector3(0, H * 0.5, 0)
	for i in n:
		for sd in 2:
			var a: Vector3 = top[i][sd]
			var b: Vector3 = top[i + 1][sd]
			var c2: Vector3 = bot[i + 1][sd]
			var d2: Vector3 = bot[i][sd]
			k.quad(a, b, c2, d2, c("woodDark"), ctr)
			var away := ctr + (Vector3(0, 0, -6.0) if sd == 0 else Vector3(0, 0, 6.0)) + Vector3(0, 6.0, 0)
			k.quad(a, b, c2, d2, c("wood").darkened(0.25), away)
		k.quad(bot[i][0], bot[i + 1][0], bot[i + 1][1], bot[i][1], c("wood").darkened(0.2), base + Vector3(0, 5, 0))
		k.quad(bot[i][0], bot[i + 1][0], bot[i + 1][1], bot[i][1], c("woodDark"), base - Vector3(0, 5, 0))
		# планширь
		for sd in 2:
			k.beam(top[i][sd], top[i + 1][sd], 0.1, 0.08, c("wood"))

func _small(s: Array) -> void:
	var k := kit_at(s[1], s[2])
	var b := P(s[1], s[2])
	match s[0]:
		"m":
			k.rod(b, b + Vector3(0, 0.25, 0), 0.05, c("bone"), 4)
			k.cyl(b + Vector3(0, 0.22, 0), 0.2, 0.0, 0.18, Color.html("#c43c3c"), 6)
		"r":
			for i in 4:
				var a: float = i * 1.7 + s[1]
				k.rod(b + Vector3(cos(a) * 0.2, 0, sin(a) * 0.2), b + Vector3(cos(a) * 0.35, 1.3 + (i % 2) * 0.3, sin(a) * 0.35), 0.04, Color.html("#9aa86a"), 3, 0.01)
		"f":
			if int(s[1]) % 3 == 0:
				for i in 3:
					var a: float = i * 2.1 + s[2]
					k.rod(b, b + Vector3(cos(a) * 0.6, 0.35, sin(a) * 0.6), 0.08, c("leafDark"), 3, 0.02)

func _bridge(b: Dictionary, pier := false) -> void:
	var cx: float = b.x + b.w * 0.5
	var cy: float = b.y + b.h * 0.5
	var k := kit_at(cx, cy)
	var base := P(cx, cy)
	var size := Vector3(b.w * S, 0.25, b.h * S)
	k.box(base + Vector3(0, 0.02, 0), size, c("wood"), 0.0, false, c("woodLight"))
	# настил держит героя (верх чуть ниже досок — капсула въезжает на него с берега)
	_box_shape(base + Vector3(0, 0.11, 0), Vector3(size.x, 0.22, size.z))
	if pier: return
	for sx: float in [-0.5, 0.5]:
		_box_shape(base + Vector3(size.x * sx, 0.6, 0), Vector3(0.16, 1.2, size.z))
	for sx: float in [-0.5, 0.5]:
		var x: float = size.x * sx
		k.rod(base + Vector3(x, 1.0, -size.z * 0.5), base + Vector3(x, 1.0, size.z * 0.5), 0.07, c("woodDark"), 4)
		var n := int(size.z / 2.0)
		for i in n + 1:
			var z := -size.z * 0.5 + i * size.z / n
			k.rod(base + Vector3(x, 0, z), base + Vector3(x, 1.05, z), 0.08, c("woodDark"), 4)

# ---------- то, что меняется по ходу игры ----------
func _chest(t: Dictionary) -> void:
	var kit := MeshKit.new()
	kit.auto = auto_mid()
	kit.box(Vector3.ZERO, Vector3(0.9, 0.55, 0.6), c("wood"), 0.0, false, c("woodDark"))
	kit.box(Vector3(0, 0.55, 0), Vector3(0.95, 0.12, 0.65), Color.html("#c9a24a"))
	kit.box(Vector3(0, 0.25, 0.31), Vector3(0.14, 0.18, 0.04), Color.html("#ffe08a"), 0.0, true)
	var mi := MeshInstance3D.new()
	mi.visibility_range_end = 80.0
	mi.mesh = kit.build(mat_toon, mat_fire)
	var z: float = t.get("z", 0)
	mi.position = P(t.x, t.y, z)
	add_child(mi)
	var id: String = t.get("id", "%d" % int(t.x))
	chests.append({"node": mi, "x": t.x, "y": t.y, "z": z, "id": id})
	if G.flags.has("chest:" + id): mi.visible = false

func _berry(t: Dictionary) -> void:
	var kit := MeshKit.new()
	kit.auto = auto_mid()
	kit.blob(Vector3(0, 0.45, 0), Vector3(0.65, 0.5, 0.65), c("leafDark"), t.x, 0.2)
	for i in 6:
		var a := i * 1.05
		kit.blob(Vector3(cos(a) * 0.5, 0.55 + (i % 2) * 0.2, sin(a) * 0.5), Vector3(0.1, 0.1, 0.1), Color.html("#c43c6a"), i, 0.0)
	var mi := MeshInstance3D.new()
	mi.visibility_range_end = 64.0
	mi.mesh = kit.build(mat_toon, mat_glow)
	mi.position = P(t.x, t.y)
	add_child(mi)
	berries.append({"node": mi, "x": t.x, "y": t.y, "t": 0.0})
