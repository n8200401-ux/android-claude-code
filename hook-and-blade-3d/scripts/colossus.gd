extends Node3D
## Колосс: великан из простых фигур с контуром, ядро светится на загривке.
## Повадки перенесены из веб-версии один в один (единицы — пиксели мира):
## бродит по своим угодьям, замечает героя, топчет, отмахивается, бросается, прыгает, воет.
## Подрубишь ноги — падает на колено, и ядро опускается.

const S := 1.0 / 15.0

var kind := "walker"
var K: Dictionary
var H := 200.0
var x := 0.0
var y := 0.0
var a := 0.0
var zone: Dictionary = {}
var alive := true
var respawn := 0.0
var once := false
var tag := ""
var hunt := false
var scene := false
var hp := 180.0
var max_hp := 180.0
var speed := 44.0
var chase_speed := 92.0
var state := "wander"
var st := 0.0
var walk := 0.0
var tx := 0.0
var ty := 0.0
var wx := 0.0
var wy := 0.0
var lx := 0.0
var ly := 0.0
var rage := 0.0
var yell := 0.0
var stomp_r := 95.0
var stagger := 0.0
var stagger_max := 75.0
var hit_t := 0.0
var cd := 2.0
var swung := false
var goal = null          # для кат-сцен: {x, y, speed}
var id := 0
var tip_shown := false

# части тела
var root: Node3D
var hip: Node3D
var spine: Node3D
var neck: Node3D
var core: MeshInstance3D
var thighs: Array[Node3D] = []
var shins: Array[Node3D] = []
var uarms: Array[Node3D] = []
var farms: Array[Node3D] = []
var skin_mat: ShaderMaterial
var dark_mat: ShaderMaterial
var ring: MeshInstance3D
var legL := 0.0
var torsoL := 0.0
var bodies: Array = []

static var _outline: ShaderMaterial
static var _core_mat: ShaderMaterial
static var _ring_mat: StandardMaterial3D

func setup(k: String, px: float, py: float, z: Dictionary, ident: int) -> void:
	kind = k if G.KINDS.has(k) else "walker"
	K = G.KINDS[kind]
	H = K.H
	max_hp = K.hp
	hp = max_hp
	speed = K.speed
	chase_speed = K.chase
	stomp_r = K.stompR
	stagger_max = K.stagger
	zone = z
	id = ident
	x = px
	y = py
	a = randf() * TAU
	wx = z.get("x", px)
	wy = z.get("y", py)
	_build()
	sync()

func reset_in_zone() -> void:
	alive = true
	hp = max_hp
	stagger = 0.0
	state = "wander"
	st = 0.0
	x = zone.x + randf_range(-200, 200)
	y = zone.y + randf_range(-200, 200)
	keep_out()
	visible = true
	root.rotation = Vector3.ZERO
	root.position = Vector3.ZERO
	_set_bodies(true)

# ---------- сборка ----------
func _mat(c: Color) -> ShaderMaterial:
	if _outline == null:
		_outline = ShaderMaterial.new()
		_outline.shader = load("res://shaders/outline.gdshader")
		_outline.set_shader_parameter("width", 0.09)
	var m := ShaderMaterial.new()
	if int(G.settings.quality) == 0:
		m.shader = preload("res://shaders/toon_low.gdshader")
	else:
		m.shader = preload("res://shaders/toon.gdshader")
		m.set_shader_parameter("surf", G.surf)
		m.next_pass = _outline
	m.set_shader_parameter("tint", c)
	return m

func _cap(parent: Node3D, r: float, h: float, mat: Material, offset: Vector3, sc := Vector3.ONE) -> MeshInstance3D:
	var cm := CapsuleMesh.new()
	cm.radius = r
	cm.height = maxf(h, r * 2.0 + 0.01)
	cm.radial_segments = 10
	cm.rings = 4
	var mi := MeshInstance3D.new()
	mi.mesh = cm
	mi.material_override = mat
	mi.position = offset
	mi.scale = sc
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)
	return mi

func _sphere(parent: Node3D, r: float, mat: Material, offset: Vector3, sc := Vector3.ONE) -> MeshInstance3D:
	var sm := SphereMesh.new()
	sm.radius = r
	sm.height = r * 2.0
	sm.radial_segments = 12
	sm.rings = 6
	var mi := MeshInstance3D.new()
	mi.mesh = sm
	mi.material_override = mat
	mi.position = offset
	mi.scale = sc
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)
	return mi

func _node(parent: Node3D, pos: Vector3) -> Node3D:
	var n := Node3D.new()
	n.position = pos
	parent.add_child(n)
	return n

func _body(parent: Node3D, shape: Shape3D, offset: Vector3) -> void:
	var b := StaticBody3D.new()
	b.collision_layer = 4
	b.collision_mask = 0
	b.set_meta("colossus", self)
	var cs := CollisionShape3D.new()
	cs.shape = shape
	cs.position = offset
	b.add_child(cs)
	parent.add_child(b)
	bodies.append(b)

func _set_bodies(on: bool) -> void:
	for b in bodies:
		b.collision_layer = 4 if on else 0

static var _mesh_cache := {}

## одна часть тела из мышц; сетки общие для всех Колоссов одного вида
func _part(parent: Node3D, key: String, mat: Material, maker: Callable) -> MeshInstance3D:
	var q := int(G.settings.get("quality", 1))
	var k := "%s:%s:%d" % [kind, key, q]
	if not _mesh_cache.has(k):
		var mk := MeshKit.new(q)
		mk.mid = MeshKit.SKIN
		maker.call(mk)
		_mesh_cache[k] = mk.build(null, null)
	var mi := MeshInstance3D.new()
	mi.mesh = _mesh_cache[k]
	mi.material_override = mat
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON if q > 0 else GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)
	return mi

func _build() -> void:
	var Hm := H * S
	var skin: Array = K.get("skin", ["#aaa3b5", "#8b8496"])
	var sk := Color.html(skin[0])
	var dk := Color.html(skin[1])
	skin_mat = _mat(Color.WHITE)
	dark_mat = skin_mat
	var w: float = K.w
	var bw: float = K.body
	legL = Hm * 0.42 * float(K.leg)
	torsoL = Hm * 0.35 * float(K.torso)
	var limb := Hm * 0.055 * w
	var tr := Hm * 0.13 * w * bw
	var hr := Hm * 0.085 * float(K.head)
	var al: float = Hm * 0.3 * float(K.arm)
	var gaunt: bool = K.face == "long" or K.face == "hollow"
	var L := legL * 0.5
	root = _node(self, Vector3.ZERO)
	hip = _node(root, Vector3(0, legL, 0))
	# таз и ягодицы
	_part(hip, "pelvis", skin_mat, func(m: MeshKit) -> void:
		m.ell(Vector3(0, -Hm * 0.01, 0), Vector3(tr * 1.05, Hm * 0.075, tr * 0.8), Basis(), sk)
		for sd: float in [-1.0, 1.0]:
			m.ell(Vector3(sd * tr * 0.42, -Hm * 0.03, tr * 0.42), Vector3(tr * 0.5, Hm * 0.07, tr * 0.42), Basis(), sk)
			m.mus(Vector3(sd * tr * 0.9, Hm * 0.04, -tr * 0.1), Vector3(sd * tr * 0.3, -Hm * 0.05, -tr * 0.6), tr * 0.18, tr * 0.15, sk))
	for i in 2:
		var sd := -1.0 if i == 0 else 1.0
		var th := _node(hip, Vector3(sd * Hm * 0.085 * w, 0, 0))
		_part(th, "thigh%d" % i, skin_mat, func(m: MeshKit) -> void:
			m.rod(Vector3.ZERO, Vector3(0, -L, 0), limb * 1.05, sk, 10, limb * 0.78)
			m.mus(Vector3(sd * limb * 0.5, -L * 0.08, -limb * 0.1), Vector3(sd * limb * 0.45, -L * 0.85, -limb * 0.2), limb * 0.72, limb * 0.8, sk)
			m.mus(Vector3(0, -L * 0.05, -limb * 0.55), Vector3(0, -L * 0.85, -limb * 0.6), limb * 0.58, limb * 0.55, sk)
			m.ell(Vector3(-sd * limb * 0.42, -L * 0.78, -limb * 0.42), Vector3(limb * 0.55, L * 0.17, limb * 0.5), Basis(), sk)
			m.mus(Vector3(0, -L * 0.1, limb * 0.45), Vector3(0, -L * 0.92, limb * 0.4), limb * 0.8, limb * 0.62, sk)
			m.mus(Vector3(-sd * limb * 0.8, -L * 0.02, -limb * 0.3), Vector3(-sd * limb * 0.25, -L * 0.9, -limb * 0.3), limb * 0.2, limb * 0.2, sk))
		var kn := _node(th, Vector3(0, -L, 0))
		_part(kn, "shin%d" % i, skin_mat, func(m: MeshKit) -> void:
			m.ell(Vector3(0, 0, -limb * 0.72), Vector3(limb * 0.48, limb * 0.55, limb * 0.32), Basis(), sk)
			m.ell(Vector3.ZERO, Vector3(limb * 0.95, limb * 0.8, limb * 0.9), Basis(), sk)
			m.rod(Vector3.ZERO, Vector3(0, -L * 0.95, 0), limb * 0.9, dk.lerp(sk, 0.5), 10, limb * 0.5)
			for c2: float in [-1.0, 1.0]:
				m.mus(Vector3(c2 * limb * 0.32, -L * 0.08, limb * 0.4), Vector3(c2 * limb * 0.25, -L * 0.6, limb * 0.35), limb * 0.5, limb * 0.55, sk)
			m.mus(Vector3(sd * limb * 0.3, -L * 0.1, -limb * 0.5), Vector3(sd * limb * 0.2, -L * 0.75, -limb * 0.45), limb * 0.32, limb * 0.3, sk)
			m.mus(Vector3(0, -L * 0.6, limb * 0.35), Vector3(0, -L * 0.98, limb * 0.4), limb * 0.28, limb * 0.22, dk)
			# стопа: пятка, свод, пальцы
			var fy := -L + limb * 0.15
			m.ell(Vector3(0, fy - limb * 0.05, limb * 0.35), Vector3(limb * 0.6, limb * 0.5, limb * 0.6), Basis(), dk)
			m.ell(Vector3(sd * limb * 0.1, fy - limb * 0.2, -limb * 1.0), Vector3(limb * 0.8, limb * 0.42, limb * 1.4), Basis(), dk)
			for t in 5:
				var tx := (float(t) - 2.0) * limb * 0.3 * -sd
				var big := 1.4 if t == 0 else 1.0
				m.ell(Vector3(tx, fy - limb * 0.38, -limb * 2.3 + absf(float(t) - 1.0) * limb * 0.12), Vector3(limb * 0.15 * big, limb * 0.17 * big, limb * 0.28), Basis(), dk))
		_body(th, CapsuleShape3D.new(), Vector3(0, -legL * 0.25, 0))
		var shp: CapsuleShape3D = bodies[-1].get_child(0).shape
		shp.radius = limb * 1.4
		shp.height = legL * 0.55
		thighs.append(th)
		shins.append(kn)
	# туловище
	spine = _node(hip, Vector3.ZERO)
	_part(spine, "torso", skin_mat, func(m: MeshKit) -> void:
		var T := torsoL
		m.ell(Vector3(0, T * 0.3, 0), Vector3(tr * 0.95, T * 0.36, tr * 0.72), Basis(), sk)
		m.ell(Vector3(0, T * 0.64, tr * 0.02), Vector3(tr * 1.18, T * 0.33, tr * 0.86), Basis(), sk)
		for sd: float in [-1.0, 1.0]:
			# грудные
			m.ell(Vector3(sd * tr * 0.46, T * 0.72, -tr * 0.6), Vector3(tr * 0.56, T * 0.14, tr * 0.3), Basis(Vector3(0, 0, 1), sd * 0.18), sk)
			# косые и широчайшие
			m.ell(Vector3(sd * tr * 0.78, T * 0.3, -tr * 0.08), Vector3(tr * 0.3, T * 0.22, tr * 0.48), Basis(), sk)
			m.ell(Vector3(sd * tr * 0.6, T * 0.6, tr * 0.42), Vector3(tr * 0.55, T * 0.3, tr * 0.36), Basis(Vector3(0, 0, 1), -sd * 0.25), sk)
			# пресс
			for r in 3:
				m.ell(Vector3(sd * tr * 0.2, T * (0.16 + r * 0.12), -tr * 0.62), Vector3(tr * 0.19, T * 0.052, tr * 0.12), Basis(), sk)
			# рёбра у худых
			if gaunt:
				for r in 4:
					m.ell(Vector3(sd * tr * 0.92, T * (0.46 + r * 0.075), -tr * 0.25), Vector3(tr * 0.12, T * 0.022, tr * 0.5), Basis(Vector3(1, 0, 0), 0.35), dk.lerp(sk, 0.4))
		# трапеция и позвоночник
		m.ell(Vector3(0, T * 0.9, tr * 0.25), Vector3(tr * 0.95, T * 0.12, tr * 0.5), Basis(), sk)
		for v in 9:
			m.ell(Vector3(0, T * (0.08 + v * 0.1), tr * (0.72 + 0.1 * sin(v * 0.4))), Vector3(tr * 0.1, T * 0.035, tr * 0.08), Basis(), dk.lerp(sk, 0.3))
		# шея
		m.rod(Vector3(0, T * 0.88, -tr * 0.1), Vector3(0, T * 1.08, -tr * 0.15), hr * 0.5, sk, 10, hr * 0.42)
		for sd: float in [-1.0, 1.0]:
			m.mus(Vector3(sd * hr * 0.35, T * 0.86, -tr * 0.45), Vector3(sd * hr * 0.15, T * 1.1, -tr * 0.05), hr * 0.13, hr * 0.13, sk))
	_body(spine, CapsuleShape3D.new(), Vector3(0, torsoL * 0.5, 0))
	var tshape: CapsuleShape3D = bodies[-1].get_child(0).shape
	tshape.radius = tr * 1.1
	tshape.height = torsoL * 1.05
	neck = _node(spine, Vector3(0, torsoL * 0.95, -tr * 0.15))
	var head_c := Vector3(0, hr * 1.1, -hr * 0.35)
	var face: String = K.face
	_part(neck, "head", skin_mat, func(m: MeshKit) -> void:
		var hs := Vector3(0.95, 1.05, 1.0) if face != "long" else Vector3(0.8, 1.4, 0.95)
		var black := Color.html("#1a1420")
		m.ell(head_c + Vector3(0, hr * 0.18, hr * 0.08), Vector3(hr * 0.95, hr, hr * 1.02) * hs, Basis(), sk)
		m.ell(head_c + Vector3(0, -hr * 0.42 * hs.y, -hr * 0.3), Vector3(hr * 0.72, hr * 0.46, hr * 0.66) * hs, Basis(), sk)
		m.ell(head_c + Vector3(0, hr * 0.3, -hr * 0.82 * hs.z), Vector3(hr * 0.78, hr * 0.13, hr * 0.2), Basis(), sk)
		for sd: float in [-1.0, 1.0]:
			m.ell(head_c + Vector3(sd * hr * 0.5, -hr * 0.04, -hr * 0.7 * hs.z), Vector3(hr * 0.26, hr * 0.17, hr * 0.22), Basis(), sk)
			m.ell(head_c + Vector3(sd * hr * 0.94 * hs.x, hr * 0.05, 0), Vector3(hr * 0.12, hr * 0.3, hr * 0.2), Basis(), dk.lerp(sk, 0.5))
			# глазница, глазное яблоко, зрачок — пустой немигающий взгляд
			var er := hr * (0.19 if face != "bulge" else 0.3)
			var ec := head_c + Vector3(sd * hr * 0.36, hr * 0.1, -hr * 0.8 * hs.z)
			m.ell(ec, Vector3(er * 1.15, er * 0.85, er * 0.5), Basis(), dk.darkened(0.45))
			m.ell(ec + Vector3(0, 0, -er * 0.25), Vector3(er * 0.8, er * 0.62, er * 0.45), Basis(), Color(0.9, 0.87, 0.8))
			m.ell(ec + Vector3(-sd * er * 0.1, 0, -er * 0.62), Vector3(er * 0.26, er * 0.26, er * 0.12), Basis(), black)
		m.ell(head_c + Vector3(0, -hr * 0.02, -hr * 1.02 * hs.z), Vector3(hr * 0.13, hr * 0.24, hr * 0.16), Basis(Vector3(1, 0, 0), -0.3), sk)
		var my := head_c + Vector3(0, -hr * 0.5 * hs.y, -hr * 0.86 * hs.z)
		if face == "grin" or face == "any":
			m.ell(my, Vector3(hr * 0.56, hr * 0.16, hr * 0.18), Basis(), black)
			for t in 10:
				var u := (float(t) - 4.5) / 4.5
				var tp := my + Vector3(u * hr * 0.5, (0.07 if t % 2 == 0 else -0.07) * hr, -hr * 0.1 + u * u * hr * 0.12)
				m.ell(tp, Vector3(hr * 0.05, hr * 0.08, hr * 0.05), Basis(), Color.html("#f4efe6"))
		elif face == "hollow":
			m.ell(my + Vector3(0, -hr * 0.08, 0), Vector3(hr * 0.24, hr * 0.32, hr * 0.15), Basis(), black)
		else:
			m.ell(my, Vector3(hr * 0.34, hr * 0.08, hr * 0.15), Basis(), black))
	_body(neck, SphereShape3D.new(), head_c)
	(bodies[-1].get_child(0).shape as SphereShape3D).radius = hr * 1.05
	# ядро — на загривке, чуть ниже затылка, со спины
	if _core_mat == null:
		_core_mat = ShaderMaterial.new()
		_core_mat.shader = load("res://shaders/toon.gdshader")
		_core_mat.set_shader_parameter("surf", G.surf)
		_core_mat.set_shader_parameter("tint", Color.html("#4ff0d1"))
		_core_mat.set_shader_parameter("glow", Color(0.2, 0.9, 0.8))
		_core_mat.set_shader_parameter("glow_day", 0.7)
	core = _sphere(neck, Hm * 0.045, _core_mat, Vector3(0, -hr * 0.1, hr * 0.85))
	# руки
	for i in 2:
		var sd := -1.0 if i == 0 else 1.0
		var ua := _node(spine, Vector3(sd * (tr * 1.35), torsoL * 0.85, 0))
		_part(ua, "uarm%d" % i, skin_mat, func(m: MeshKit) -> void:
			m.ell(Vector3(sd * limb * 0.25, -al * 0.1, 0), Vector3(limb * 0.95, al * 0.17, limb * 0.92), Basis(Vector3(0, 0, 1), sd * 0.25), sk)
			m.rod(Vector3.ZERO, Vector3(0, -al * 0.9, 0), limb * 0.78, sk, 10, limb * 0.66)
			m.mus(Vector3(0, -al * 0.2, -limb * 0.4), Vector3(0, -al * 0.75, -limb * 0.45), limb * 0.62, limb * 0.6, sk)
			m.mus(Vector3(0, -al * 0.12, limb * 0.4), Vector3(0, -al * 0.7, limb * 0.4), limb * 0.68, limb * 0.58, sk))
		var fa := _node(ua, Vector3(0, -al * 0.9, 0))
		_part(fa, "farm%d" % i, skin_mat, func(m: MeshKit) -> void:
			m.ell(Vector3(0, 0, limb * 0.25), Vector3(limb * 0.62, limb * 0.6, limb * 0.6), Basis(), sk)
			m.rod(Vector3.ZERO, Vector3(0, -al * 0.88, 0), limb * 0.74, dk.lerp(sk, 0.5), 10, limb * 0.46)
			m.mus(Vector3(sd * limb * 0.35, -al * 0.04, -limb * 0.2), Vector3(sd * limb * 0.2, -al * 0.55, -limb * 0.25), limb * 0.5, limb * 0.5, sk)
			m.mus(Vector3(-sd * limb * 0.3, -al * 0.05, limb * 0.1), Vector3(-sd * limb * 0.15, -al * 0.5, limb * 0.1), limb * 0.42, limb * 0.42, sk)
			# кисть: ладонь, четыре пальца по два сустава, большой палец
			var hy := -al * 0.95
			m.ell(Vector3(0, hy, 0), Vector3(limb * 0.66, limb * 0.85, limb * 0.34), Basis(), dk)
			for f in 4:
				var fx := (float(f) - 1.5) * limb * 0.3
				var p0 := Vector3(fx, hy - limb * 0.7, -limb * 0.05)
				var p1 := p0 + Vector3(0, -limb * 0.62, -limb * 0.2)
				var p2 := p1 + Vector3(0, -limb * 0.45, -limb * 0.35)
				m.curve([p0, p1, p2], limb * 0.14, limb * 0.1, dk, 6)
				m.ell(p1, Vector3(limb * 0.15, limb * 0.15, limb * 0.15), Basis(), dk)
			m.curve([Vector3(sd * limb * 0.5, hy, -limb * 0.15), Vector3(sd * limb * 0.75, hy - limb * 0.5, -limb * 0.45), Vector3(sd * limb * 0.6, hy - limb * 0.9, -limb * 0.6)], limb * 0.17, limb * 0.11, dk, 6))
		_body(fa, SphereShape3D.new(), Vector3(0, -al * 0.6, 0))
		(bodies[-1].get_child(0).shape as SphereShape3D).radius = limb * 1.5
		uarms.append(ua)
		farms.append(fa)
	# круг-предупреждение (куда топнет / прыгнет)
	if _ring_mat == null:
		_ring_mat = StandardMaterial3D.new()
		_ring_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
		_ring_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
		_ring_mat.albedo_color = Color(0.9, 0.15, 0.1, 0.35)
		_ring_mat.no_depth_test = false
	var disc := CylinderMesh.new()
	disc.top_radius = 1.0
	disc.bottom_radius = 1.0
	disc.height = 0.05
	disc.radial_segments = 32
	ring = MeshInstance3D.new()
	ring.mesh = disc
	ring.material_override = _ring_mat
	ring.top_level = true
	ring.visible = false
	add_child(ring)

static var _black_mat: ShaderMaterial
func _black() -> ShaderMaterial:
	if _black_mat == null:
		_black_mat = ShaderMaterial.new()
		_black_mat.shader = load("res://shaders/toon.gdshader")
		_black_mat.set_shader_parameter("surf", G.surf)
		_black_mat.set_shader_parameter("tint", Color.html("#1a1420"))
	return _black_mat

# ---------- поза ----------
func pose() -> Dictionary:
	var kneel := minf(1.0, st / 0.4) if state == "stagger" else 0.0
	var crouch := minf(1.0, st / 0.3) if state == "crouch" else 0.0
	var scream := minf(1.0, st / 0.35) if state == "scream" else 0.0
	var hunch: float = K.hunch + (K.chaseHunch if state == "chase" else 0.0) + kneel * (0.1 if K.atk == "lunge" else 0.75) - scream * 0.4
	var z_off := 0.0
	if state == "leap": z_off = sin(minf(1.0, st / float(K.get("leapT", 0.9))) * PI) * H * 0.9
	return {"kneel": kneel, "crouch": crouch, "scream": scream, "hunch": hunch, "zoff": z_off}

func sync() -> void:
	position = Vector3(x * S, 0, y * S)
	rotation.y = atan2(-cos(a), -sin(a))

func animate(dt: float) -> void:
	var P := pose()
	var kneel: float = P.kneel
	var crouch: float = P.crouch
	var hipz := legL * (1.0 - 0.55 * kneel) * (1.0 - 0.3 * crouch)
	hip.position.y = hipz
	root.position.y = P.zoff * S
	spine.rotation.x = -float(P.hunch)
	var moving := state == "wander" or state == "chase" or (goal != null)
	var sw := sin(walk) * (0.5 if state == "chase" else 0.35) if moving else 0.0
	var fold := acos(clampf(hipz / legL, 0.0, 1.0))
	for i in 2:
		var s := 1.0 if i == 0 else -1.0
		var th := sw * s + fold
		var kn := -fold * 2.0 - maxf(0.0, -sin(walk + (0.0 if i == 0 else PI))) * 0.5 * (1.0 if moving else 0.0)
		if state == "windup" and i == 0:
			var k := minf(1.0, st / 0.7)
			th = 0.9 * k
			kn = -0.6 * k
		thighs[i].rotation.x = lerpf(thighs[i].rotation.x, th, minf(1.0, dt * 10.0))
		shins[i].rotation.x = lerpf(shins[i].rotation.x, kn, minf(1.0, dt * 10.0))
		var ax := -sw * s * 0.8
		var az := 0.15 * s
		var ex := 0.35
		if state == "scream":
			az = 1.1 * s * float(P.scream)
			ax = 0.4
		elif state == "swipe" and i == 0:
			var k2 := minf(1.0, st / 0.5)
			ax = lerpf(-0.6, 1.6, k2)
			az = lerpf(1.3, -0.2, k2) * s
			ex = 0.1
		elif state == "stagger":
			ax = 0.9
			ex = 0.8
		elif state == "crouch" or state == "lunge":
			ax = 1.0
			ex = 0.3
		uarms[i].rotation.x = lerpf(uarms[i].rotation.x, ax, minf(1.0, dt * 8.0))
		uarms[i].rotation.z = lerpf(uarms[i].rotation.z, az, minf(1.0, dt * 8.0))
		farms[i].rotation.x = lerpf(farms[i].rotation.x, ex, minf(1.0, dt * 8.0))
	neck.rotation.x = lerpf(neck.rotation.x, 0.7 * float(P.scream) + float(P.hunch) * 0.6, minf(1.0, dt * 6.0))
	if state == "dying":
		var k3 := minf(1.0, st / 1.6)
		root.rotation.x = -k3 * 1.45
		root.position.y = -k3 * H * S * 0.15
	var flash := 1.0 + (0.6 if hit_t > 0.0 else 0.0)
	skin_mat.set_shader_parameter("tint", Color.WHITE * flash)
	# круг-предупреждение
	if state == "windup" or (state == "crouch" and K.atk == "leap"):
		ring.visible = true
		var r := stomp_r * S
		ring.global_position = Vector3(tx * S, 0.06, ty * S)
		ring.scale = Vector3(r, 1, r)
	elif state == "crouch" and K.atk == "lunge":
		ring.visible = true
		ring.global_position = Vector3((x + cos(a) * 200.0) * S, 0.06, (y + sin(a) * 200.0) * S)
		ring.scale = Vector3(110 * S, 1, 110 * S)
	else:
		ring.visible = false

func core_pos() -> Vector3:
	return core.global_position

func body_r() -> float:
	return H * 0.17 * float(K.body) * S

# ---------- держаться подальше от стен и убежищ ----------
func keep_out() -> bool:
	var R: Dictionary = G.W.RING
	var m := 260.0
	if x > R.x0 - m and x < R.x1 + m and y > R.y0 - m and y < R.y1 + m:
		var dl: float = x - (R.x0 - m)
		var dr: float = R.x1 + m - x
		var dtp: float = y - (R.y0 - m)
		var db: float = R.y1 + m - y
		var k := minf(minf(dl, dr), minf(dtp, db))
		if k == dl: x = R.x0 - m
		elif k == dr: x = R.x1 + m
		elif k == dtp: y = R.y0 - m
		else: y = R.y1 + m
		return true
	for z in G.W.safeZones:
		var dx: float = x - z.x
		var dy: float = y - z.y
		var d := maxf(1.0, sqrt(dx * dx + dy * dy))
		var mz: float = z.r + 110.0
		if d < mz:
			x = z.x + dx / d * mz
			y = z.y + dy / d * mz
			return true
	return false

func _move_to(gx: float, gy: float, spd: float, dt: float) -> float:
	var dx := gx - x
	var dy := gy - y
	var d := sqrt(dx * dx + dy * dy)
	if d < 4.0: return d
	var ox := x
	var oy := y
	a = atan2(dy, dx)
	x += dx / d * spd * dt
	y += dy / d * spd * dt
	walk += dt * spd * 0.08
	if keep_out():
		x = ox
		y = oy
		return 0.0
	return d

## p: {x, y, z, dead} в пикселях. Возвращает события.
func think(dt: float, p: Dictionary, night: bool, others: Array) -> Array:
	var ev := []
	if not alive:
		if not once:
			respawn -= dt
			if respawn <= 0.0: reset_in_zone()
		return ev
	st += dt
	cd -= dt
	yell -= dt
	if rage > 0.0: rage -= dt
	if hit_t > 0.0: hit_t -= dt
	if stagger > 0.0 and state != "stagger": stagger = maxf(0.0, stagger - dt * stagger_max * 0.1)
	var sp := (1.25 if night else 1.0) * (1.3 if rage > 0.0 else 1.0)
	var tgt := false
	var td: float = 1800.0 if (rage > 0.0 or hunt) else maxf(float(K.get("sense", 0)), 620.0 if night else 500.0)
	if not p.dead and not G.in_ring(p.x, p.y) and not G.in_safe(p.x, p.y):
		var d0: float = Vector2(p.x - x, p.y - y).length() - (150.0 if p.z > H * 1.3 else 0.0)
		if d0 < td:
			td = d0
			tgt = true
	match state:
		"wander":
			if st > 10.0 or _move_to(wx, wy, speed * sp, dt) < 10.0:
				var an := randf() * TAU
				var r: float = randf() * float(zone.get("r", 300))
				wx = zone.x + cos(an) * r
				wy = zone.y + sin(an) * r
				st = 0.0
			if tgt:
				st = 0.0
				if K.get("scream", false) and yell <= 0.0:
					state = "scream"
					yell = 14.0
					a = atan2(p.y - y, p.x - x)
					ev.append({"type": "scream", "x": x, "y": y, "kind": kind})
					_alert(others)
				else:
					state = "chase"
					ev.append({"type": "roar", "x": x, "y": y, "kind": kind})
		"chase":
			if not tgt or td > (1900.0 if (rage > 0.0 or hunt) else 760.0):
				state = "wander"
				st = 0.0
			else:
				var d := Vector2(p.x - x, p.y - y).length()
				if K.get("scream", false) and yell <= 0.0 and d > 200.0:
					state = "scream"
					st = 0.0
					yell = 14.0
					a = atan2(p.y - y, p.x - x)
					ev.append({"type": "scream", "x": x, "y": y, "kind": kind})
					_alert(others)
				else:
					if d > 70.0: _move_to(p.x, p.y, chase_speed * sp, dt)
					else: a = atan2(p.y - y, p.x - x)
					if cd <= 0.0:
						var reach: float = K.get("reach", 1.0)
						if K.atk == "lunge":
							if p.z < 60.0 and d > 50.0 and d < 300.0:
								state = "crouch"
								st = 0.0
								a = atan2(p.y - y, p.x - x)
							elif d < 110.0:
								state = "swipe"
								st = 0.0
								a = atan2(p.y - y, p.x - x)
						elif K.atk == "leap" and d > 170.0 and d < 560.0 and p.z < 60.0:
							state = "crouch"
							st = 0.0
							tx = p.x
							ty = p.y
							a = atan2(p.y - y, p.x - x)
						elif d < 150.0 * reach:
							if p.z > 50.0 and d < 130.0 * reach:
								state = "swipe"
								st = 0.0
								a = atan2(p.y - y, p.x - x)
							elif d < 150.0:
								state = "windup"
								st = 0.0
								tx = p.x
								ty = p.y
								a = atan2(p.y - y, p.x - x)
		"windup":
			if st > 0.9 / sp:
				ev.append({"type": "stomp", "x": tx, "y": ty, "r": stomp_r, "dmg": K.stomp})
				state = "recover"
				st = 0.0
		"swipe":
			var lunge: bool = K.atk == "lunge"
			var rr: float = 110.0 if lunge else H * 0.85 * (1.15 if K.has("reach") else 1.0)
			var hh: float = 70.0 if lunge else H * 1.1
			if st > 0.35 and not swung:
				swung = true
				ev.append({"type": "swipe", "x": x, "y": y, "a": a, "r": rr, "h": hh, "dmg": K.swipe})
			if st > 0.75:
				swung = false
				state = "recover"
				st = 0.0
		"crouch":
			if st > (0.65 if K.atk == "leap" else 0.45) / sp:
				state = "leap" if K.atk == "leap" else "lunge"
				st = 0.0
				lx = x
				ly = y
		"leap":
			var k := minf(1.0, st / float(K.get("leapT", 0.9)))
			x = lx + (tx - lx) * k
			y = ly + (ty - ly) * k
			if k >= 1.0:
				keep_out()
				ev.append({"type": "stomp", "x": x, "y": y, "r": stomp_r, "dmg": K.get("jump", 50)})
				state = "recover"
				st = 0.0
		"lunge":
			var k2 := minf(1.0, st / 0.3)
			var ox := x
			var oy := y
			x = lx + cos(a) * 260.0 * k2
			y = ly + sin(a) * 260.0 * k2
			walk += dt * 30.0
			if keep_out():
				x = ox
				y = oy
			if k2 >= 1.0:
				ev.append({"type": "swipe", "x": x, "y": y, "a": a, "r": 110.0, "h": 70.0, "dmg": K.get("lunge", 30)})
				state = "recover"
				st = 0.0
		"scream":
			if st > 1.6:
				state = "chase"
				st = 0.0
				cd = 1.0
		"recover":
			if st > 0.8:
				state = "chase" if tgt else "wander"
				st = 0.0
				cd = randf_range(0.8, 1.5)
		"stagger":
			if st > 3.6:
				state = "recover"
				st = 0.0
				stagger = 0.0
		"dying":
			if st > 2.0:
				alive = false
				respawn = 100.0
				visible = false
				_set_bodies(false)
	return ev

func _alert(others: Array) -> void:
	for o in others:
		if o != self and o.alive and o.state != "dying" and Vector2(o.x - x, o.y - y).length() < 1700.0:
			o.rage = 12.0
			if o.state == "wander":
				o.wx = x
				o.wy = y
				o.st = 0.0

## Урон: part — "core" или "leg". true — Колосс пал.
func hurt(part: String, dmg: float) -> bool:
	if not alive or state == "dying": return false
	hit_t = 0.15
	if part == "core":
		hp -= dmg
		if hp <= 0.0:
			hp = 0.0
			state = "dying"
			st = 0.0
			_set_bodies(false)
			return true
	elif state != "stagger":
		stagger += dmg
		if stagger >= stagger_max:
			state = "stagger"
			st = 0.0
			stagger = stagger_max
	return false

## для кат-сцены: идёт к цели, ИИ выключен
func scene_tick(dt: float) -> void:
	st += dt
	if goal != null:
		var dx: float = goal.x - x
		var dy: float = goal.y - y
		var d := sqrt(dx * dx + dy * dy)
		var s: float = goal.speed * dt
		state = "chase" if goal.speed > 60 else "wander"
		if d <= s:
			goal = null
			state = "recover"
			st = 1.0
		else:
			a = atan2(dy, dx)
			x += dx / d * s
			y += dy / d * s
			walk += dt * goal.speed * 0.08
