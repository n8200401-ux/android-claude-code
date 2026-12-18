extends Node3D
## Составная модель человека. Лицом к -Z.
## Позы: стоит, идёт, бежит, в воздухе, на тросе, лезет, бьёт, плывёт, сидит.

var look: Dictionary = {}
var is_hero := false
const Glider = preload("res://scripts/glider.gd")
var glider: Glider
var kid := false
var hips: Node3D
var torso: Node3D
var head: Node3D
const Foot = preload("res://scripts/footwork.gd")
var _left: Foot
var _right: Foot
var _last_pos: Vector3
var _last_yaw: float = 0.0
var _tracked: bool = false
var leg_l: Node3D
var leg_r: Node3D
var arm_l: Node3D
var arm_r: Node3D
var skirt: Node3D
var cape: Node3D
var cape_im: ImmediateMesh
var _cape_material: ShaderMaterial
var _detail: int = 2
var cape_color := Color.WHITE
var cape_bend := 0.05      # насколько низ плаща отлетел назад (рад)
var cape_wave := 0.0
var blade_l: Node3D
var blade_r: Node3D
var knee_l: Node3D
var knee_r: Node3D
var elbow_l: Node3D
var elbow_r: Node3D
var phase := 0.0
var atk_t := 0.0     # >0 — идёт удар (сек до конца)
var atk_side := 1.0
var atk_kind := "slash"   # slash heavy thrust spin shoot throw
var atk_dur := 0.42
var aim_t := 0.0          # >0 — держит оружие на прицеле (дальнобойное)
var stowed: bool = false
var stow_mix: float = 0.0
var weapon_id := "blades"
const CarryPose = preload("res://scripts/carry_pose.gd")
var _carry_pose: CarryPose
var _carry_lag: float = 0.0
var wpn: Node3D = null    # оружие в правой руке (кроме парных клинков)
var _wpn_nodes := {}
const TWO_HANDED := ["great", "hammer", "scythe", "spear", "shotgun", "musket", "crossbow"]
const GUNS := ["crossbow", "shotgun", "musket"]

static var _mat: ShaderMaterial

static func mat() -> ShaderMaterial:
	if _mat == null:
		_mat = ShaderMaterial.new()
		_mat.shader = load("res://shaders/human.gdshader")
	return _mat

func setup(l: Dictionary, hero: bool = false, child: bool = false) -> void:
	look = l
	is_hero = hero
	_detail = 0 if int(G.settings.quality) == 0 else 2
	if hero: _carry_pose = CarryPose.new()
	kid = child
	var skin: Color = Color.html(l.get("skin", "#f1c7a0"))
	var hair: Color = Color.html(l.get("hair", "#5a3a2a"))
	var cloth: Color = Color.html(l.get("cloth", "#7a8f5a"))
	var pants: Color = Color.html(l.get("pants", "#3d4a5a"))
	var boots: Color = Color.html("#3a2a22")
	var leather: Color = Color.html("#4f3122")
	var metal: Color = Color.html("#5b5f6b")
	var steel: Color = Color.html("#dfe3ee")
	var brass: Color = Color.html("#d4ac70")
	var hat: String = String(l.get("hat", "none"))
	var apron: bool = hat == "apron"
	var fem: bool = l.get("female", false)
	var sd0: int = int(l.get("seed", 7))
	var grey: bool = absf(hair.r - hair.g) < 0.05 and absf(hair.g - hair.b) < 0.05 and hair.v > 0.45
	var beard: bool = not fem and not child and not hero and (grey or sd0 % 3 == 0)
	var shirt: Color = Color.html("#e8dfc8")
	var sleeve: Color = cloth.darkened(0.05)
	var k: MeshKit
	hips = _node(self, Vector3(0, 0.95, 0))
	torso = _node(hips, Vector3.ZERO)
	# туловище одним гладким телом: таз, талия, грудь, плечи, основание шеи
	var sh: float = (0.89 if fem else 1.0) * (1.0 if hero else 0.96 + 0.021 * (sd0 % 5))     # ширина плеч
	var hp: float = 1.08 if fem else 1.0     # ширина бёдер
	var wa: float = 0.91 if fem else (1.12 if beard else 1.0)     # талия
	var rings: Array = [
		[Vector3(0, -0.1, 0.0), 0.0, 0.0, 0.0],
		[Vector3(0, -0.085, 0.0), 0.11 * hp, 0.07, 0.08],
		[Vector3(0, -0.02, 0.0), 0.172 * hp, 0.1, 0.12 * hp],
		[Vector3(0, 0.08, 0.0), 0.165 * (hp + wa) * 0.5, 0.1, 0.1],
		[Vector3(0, 0.19, 0.0), 0.152 * wa, 0.092, 0.088],
		[Vector3(0, 0.3, -0.005), 0.175 * sh, 0.114, 0.094],
		[Vector3(0, 0.4, -0.005), 0.196 * sh, 0.126, 0.1],
		[Vector3(0, 0.48, 0.0), 0.227 * sh, 0.119, 0.11],
		[Vector3(0, 0.54, 0.008), 0.202 * sh, 0.091, 0.095],
		[Vector3(0, 0.579, 0.012), 0.07, 0.056, 0.058],
		[Vector3(0, 0.591, 0.012), 0.0, 0.0, 0.0]]
	k = MeshKit.new(_detail)
	var _lf0: Callable = func(u: float, t: float) -> Color:
		if t < 2.6: return pants
		if is_hero and t > 3.1 and t < 8.6 and (u < 0.055 or u > 0.945): return shirt
		return cloth
	k.loft(rings, _lf0, 20, 3)
	# пояс с пряжкой
	k.loft([[Vector3(0, 0.045, 0), 0.176 * (hp + wa) * 0.5, 0.108, 0.112], [Vector3(0, 0.1, 0), 0.172 * (hp + wa) * 0.5, 0.106, 0.108]], leather, 20, 1)
	k.box(Vector3(0, 0.048, -0.113), Vector3(0.067, 0.053, 0.014), brass)
	k.box(Vector3(0, 0.058, -0.122), Vector3(0.048, 0.033, 0.008), leather)
	k.box(Vector3(0, 0.069, -0.128), Vector3(0.03, 0.009, 0.009), brass)
	var trim: Color = cloth.darkened(0.32)
	var shawl: String = l.get("cape", l.get("cloak", ""))
	var scarf: Color = Color.html(shawl) if not shawl.is_empty() else trim
	# Скошенный воротник. Внутренняя кромка уходит под шею.
	var collar: Callable = func(u: float, v: float) -> Vector3:
		var a: float = u * TAU
		var fold: float = sin(PI * v)
		var r: float = lerpf(0.137, 0.028, v) + 0.021 * fold
		var y: float = 0.524 + 0.099 * v + 0.009 * fold - cos(a) * 0.022 * (1.0 - v) + sin(2.0 * a + v * 2.0) * 0.009
		return Vector3(sin(a) * r * 1.1, y, -cos(a) * r)
	var shade: Callable = func(_u: float, v: float) -> Color:
		if v < 0.15: return scarf.darkened(0.27)
		if v > 0.78: return scarf.darkened(0.3)
		return scarf.lightened(0.04) if v < 0.4 else scarf
	k.surf(collar, 24, 8, shade, true)
	for side: float in [-1.0, 1.0]:
		k.beam(Vector3(side * 0.073, 0.535, -0.122), Vector3(side * 0.054, 0.405, -0.132), 0.023, 0.014, trim, Vector3.FORWARD)
		k.beam(Vector3(side * 0.054, 0.405, -0.132), Vector3(side * 0.05, 0.103, -0.099), 0.014, 0.013, trim, Vector3.FORWARD)
	if not apron:
		for i in 5:
			var by: float = 0.435 - i * 0.069
			var bz: float = -0.137 + 0.036 * smoothstep(0.0, 4.0, i)
			k.ell(Vector3(0, by, bz), Vector3(0.009, 0.009, 0.006), Basis.IDENTITY, brass, 1)
	if apron:
		k.sheet(Vector3(-0.109, 0.42, -0.147), Vector3(0.109, 0.42, -0.147), Vector3(0.126, 0.09, -0.123), Vector3(-0.126, 0.09, -0.123), shirt)
		if not fem:
			k.sheet(Vector3(-0.126, 0.09, -0.123), Vector3(0.126, 0.09, -0.123), Vector3(0.19, -0.34, -0.19), Vector3(-0.19, -0.34, -0.19), shirt)
	if fem and not is_hero:
		skirt = _node(hips, Vector3.ZERO)
		var hem: MeshKit = MeshKit.new(_detail)
		var drape: Callable = func(u: float, v: float) -> Vector3:
			var a: float = TAU * u
			var tuck: float = sin(13.0 * a) * 0.012 * v
			var flare: float = sqrt(v)
			return Vector3((0.173 + 0.115 * flare + tuck) * sin(a), 0.036 - 0.69 * v, -(0.104 + 0.205 * flare + tuck) * cos(a))
		var weave: Callable = func(u: float, v: float) -> Color:
			if apron and (u < 0.13 or u > 0.87) and v < 0.9: return shirt
			return pants if v < 0.92 else trim
		hem.surf(drape, 32, 10, weave, true)
		_add(skirt, hem)
	if is_hero:
		# Плечевые лямки плотно огибают грудь.
		for sd: float in [-1.0, 1.0]:
			var route: Array[Vector3] = [Vector3(sd * 0.161, 0.54, -0.078), Vector3(sd * 0.119, 0.465, -0.117),
				Vector3(sd * 0.023, 0.324, -0.137), Vector3(-sd * 0.111, 0.092, -0.096)]
			for j in route.size() - 1:
				k.beam(route[j], route[j + 1], 0.037, 0.014, leather, Vector3.FORWARD)
			k.beam(Vector3(sd * 0.15, 0.53, 0.085), Vector3(-sd * 0.1, 0.1, 0.112), 0.032, 0.01, leather, Vector3.BACK)
			k.ell(route[1] + Vector3(0, 0, -0.009), Vector3(0.014, 0.014, 0.006), Basis.IDENTITY, brass, 1)
		k.box(Vector3(0, 0.251, -0.144), Vector3(0.062, 0.065, 0.017), brass)
		k.box(Vector3(0, 0.261, -0.154), Vector3(0.045, 0.045, 0.006), leather)
	_add(torso, k)
	head = _node(torso, Vector3(0, 0.62, 0))
	k = MeshKit.new(_detail)
	# шея
	var nr: float = 0.044 if fem else 0.053
	k.loft([[Vector3(0, -0.1, 0.01), nr * 1.25, nr * 1.1, nr * 1.2], [Vector3(0, -0.02, 0.008), nr, nr * 0.95, nr],
		[Vector3(0, 0.06, 0.0), nr * 0.95, nr * 0.9, nr], [Vector3(0, 0.12, 0.0), nr * 0.9, nr * 0.85, nr * 0.9]], skin.darkened(0.17), 16, 2)
	const Head = preload("res://scripts/human_head.gd")
	var hc: Vector3 = Head.CENTER
	var face: Head = Head.new()
	face.build(k, l, hero, child, beard)
	_rng.seed = sd0
	_t = _rng.randf_range(0.0, 3.5)
	_blink_in = _rng.randf_range(0.75, 3.8)
	_gesture_in = _rng.randf_range(1.5, 6.5)
	# головные уборы
	if hat == "kerchief":
		var kc: Color = Color.html("#c8322b")
		var _lf4: Callable = func(u: float, v: float) -> Vector3:
			var s: float = u * 2.0 - 1.0
			var p: Vector3 = _head_pt(PI * s, v * PI * lerpf(0.28, 0.6, absf(s)))
			return hc + p * 1.06 + p.normalized() * 0.01
		k.surf(_lf4, 32, 10, kc)
		k.ell(hc + Vector3(0, -0.02, 0.1), Vector3(0.03, 0.03, 0.02), Basis(), kc.darkened(0.1), 1)
		k.sheet(hc + Vector3(-0.015, -0.03, 0.1), hc + Vector3(0.015, -0.03, 0.1), hc + Vector3(0.03, -0.09, 0.115), hc + Vector3(-0.02, -0.08, 0.11), kc)
	elif hat == "hood":
		# капюшон открывает лицо
		var hcol: Color = cloth.darkened(0.2)
		var _lf5: Callable = func(u: float, v: float) -> Vector3:
			var s: float = u * 2.0 - 1.0
			var th: float = PI * s
			var lim: float = PI * lerpf(0.3, 0.98, smoothstep(0.26, 0.46, absf(s)))
			var p: Vector3 = _head_pt(th, v * lim)
			var drape: float = smoothstep(0.55, 1.0, v * lim / PI) * 0.06
			return hc + p * 1.12 + p.normalized() * 0.012 + Vector3(0, -drape, 0)
		k.surf(_lf5, 36, 16, hcol, true)
		k.loft([[Vector3(0, -0.13, 0.02), 0.13 * sh, 0.1, 0.11], [Vector3(0, -0.08, 0.02), 0.09, 0.08, 0.1], [Vector3(0, -0.02, 0.03), 0.075, 0.07, 0.1]], hcol, 16, 2)
	elif hat == "cap":
		var _cap: Callable = func(u: float, v: float) -> Vector3:
			var p: Vector3 = _head_pt(PI * (u * 2.0 - 1.0), v * PI * 0.4)
			return hc + p * 1.1 + p.normalized() * 0.012
		k.surf(_cap, 28, 8, Color.html("#5a6f8f"))
		k.loft([[hc + Vector3(0, 0.036, 0.005), 0.105, 0.129, 0.128], [hc + Vector3(0, 0.067, 0.005), 0.106, 0.131, 0.128]], Color.html("#394a64"), 28, 1)
		k.ell(hc + Vector3(0, 0.041, -0.119), Vector3(0.07, 0.008, 0.05), Basis(Vector3(1, 0, 0), 0.12), Color.html("#3d4a5a"), 1)
	elif hat == "straw":
		k.cyl(hc + Vector3(0, 0.055, 0), 0.24, 0.22, 0.015, Color.html("#e0c160"), 18)
		k.cyl(hc + Vector3(0, 0.065, 0), 0.1, 0.085, 0.085, Color.html("#e0c160"), 14)
		k.cyl(hc + Vector3(0, 0.068, 0), 0.1, 0.1, 0.022, Color.html("#8a5a3a"), 14)
	elif hat == "helmet":
		var _lf7: Callable = func(u: float, v: float) -> Vector3:
			var p: Vector3 = _head_pt(PI * (u * 2.0 - 1.0), v * PI * 0.42)
			return hc + p * 1.12 + p.normalized() * 0.008
		k.surf(_lf7, 28, 8, metal)
		k.cyl(hc + Vector3(0, 0.03, 0.0), 0.11, 0.11, 0.018, metal.darkened(0.2), 16)
		k.loft([[hc + Vector3(0, 0.026, 0.005), 0.111, 0.134, 0.134], [hc + Vector3(0, 0.053, 0.005), 0.111, 0.134, 0.134]], metal.darkened(0.3), 28, 1)
	# Повторяющиеся вершины лица, волос и головного убора храним один раз.
	k.st.index()
	_face_mat = mat().duplicate() as ShaderMaterial
	_face_mat.set_shader_parameter("proportions", Vector3(face.eye_x, face.mouth, 2.2 if face.soft else 0.4))
	_add(head, k, _face_mat)
	var lw: float = 1.06 if fem else 1.0
	for sd: float in [-1.0, 1.0]:
		# нога: бедро с квадрицепсом и подколенными, колено
		var leg: Node3D = _node(hips, Vector3(0.095 * sd, 0, 0))
		k = MeshKit.new(_detail)
		k.loft([[Vector3(0, 0.03, 0), 0.085 * lw, 0.085, 0.09], [Vector3(0, -0.06, -0.004), 0.092 * lw, 0.09, 0.095 * lw],
			[Vector3(0, -0.2, -0.008), 0.08 * lw, 0.082, 0.078], [Vector3(0, -0.34, -0.006), 0.066, 0.07, 0.062],
			[Vector3(0, -0.46, -0.004), 0.055, 0.058, 0.054]], pants, 14, 2)
		if is_hero:
			k.loft([[Vector3(0, -0.205, -0.006), 0.084, 0.087, 0.083], [Vector3(0, -0.24, -0.007), 0.081, 0.084, 0.08]], leather, 14, 1)
			k.loft([[Vector3(0, -0.375, -0.005), 0.067, 0.071, 0.063], [Vector3(0, -0.405, -0.005), 0.064, 0.068, 0.06]], leather, 14, 1)
		_add(leg, k)
		var knee: Node3D = _node(leg, Vector3.DOWN * Foot.THIGH)
		k = MeshKit.new(_detail)
		k.ell(Vector3(0, 0, -0.005), Vector3(0.057, 0.061, 0.06), Basis.IDENTITY, pants, 2)
		# голень с икрой, сапог, стопа с носком и каблуком
		k.loft([[Vector3(0, 0.03, -0.004), 0.054, 0.058, 0.052], [Vector3(0, -0.06, 0.0), 0.056, 0.054, 0.066],
			[Vector3(0, -0.16, 0.0), 0.05, 0.05, 0.058], [Vector3(0, -0.26, 0.0), 0.04, 0.044, 0.042]], pants, 14, 2)
		k.loft([[Vector3(0, -0.16, 0.0), 0.06, 0.062, 0.068], [Vector3(0, -0.2, 0.0), 0.058, 0.06, 0.064],
			[Vector3(0, -0.34, 0.0), 0.05, 0.054, 0.052], [Vector3(0, -0.44, 0.0), 0.052, 0.056, 0.054]], boots, 14, 2)
		k.loft([[Vector3(0, -0.16, 0.0), 0.064, 0.066, 0.072], [Vector3(0, -0.185, 0.0), 0.062, 0.064, 0.07]], boots.lightened(0.12), 14, 1)
		k.ell(Vector3(0, -Foot.SHIN, 0), Vector3(0.052, 0.05, 0.053), Basis.IDENTITY, boots, 2)
		_add(knee, k)
		var ankle: Node3D = _node(knee, Vector3.DOWN * Foot.SHIN)
		k = MeshKit.new(_detail)
		# Цельный подъём, округлённый носок и контурная подошва.
		k.loft([[Vector3(0, Foot.SHIN - 0.374, 0), 0.05, 0.056, 0.052],
			[Vector3(0, Foot.SHIN - 0.42, -0.014), 0.053, 0.085, 0.07],
			[Vector3(0, Foot.SHIN - 0.451, -0.057), 0.054, 0.112, 0.115],
			[Vector3(0, Foot.SHIN - 0.48, -0.065), 0.057, 0.129, 0.124],
			[Vector3(0, Foot.SHIN - 0.495, -0.064), 0.057, 0.13, 0.126]], boots, 16, 2)
		k.loft([[Vector3(0, Foot.SHIN - 0.483, -0.064), 0.06, 0.132, 0.126],
			[Vector3(0, Foot.SHIN - 0.506, -0.064), 0.059, 0.134, 0.127],
			[Vector3(0, Foot.SHIN - 0.507, -0.064), 0.0, 0.0, 0.0]], Color.html("#251c18"), 16, 1)
		_add(ankle, k)
		if sd < 0: _left = Foot.new(sd, leg, knee, ankle)
		else: _right = Foot.new(sd, leg, knee, ankle)
		# рука: дельта, бицепс и трицепс, локоть
		var aw: float = 0.92 if fem else 1.0
		var arm: Node3D = _node(torso, Vector3(0.219 * sd * sh, 0.5, 0))
		k = MeshKit.new(_detail)
		k.loft([[Vector3(-sd * 0.043, 0.052, 0), 0.0, 0.0],
			[Vector3(-sd * 0.028, 0.043, 0), 0.062 * aw, 0.067 * aw],
			[Vector3(-sd * 0.009, -0.013, 0), 0.079 * aw, 0.085 * aw],
			[Vector3(0, -0.084, 0), 0.069 * aw, 0.072 * aw],
			[Vector3(0, -0.149, 0), 0.062 * aw, 0.068 * aw],
			[Vector3(0, -0.226, 0), 0.053 * aw, 0.059 * aw],
			[Vector3(0, -0.244, -0.004), 0.058 * aw, 0.062 * aw],
			[Vector3(0, -0.266, 0), 0.051 * aw, 0.056 * aw],
			[Vector3(0, -0.302, 0), 0.048 * aw, 0.049 * aw]], sleeve, 14, 2)
		# Обшлаг, шов плеча, накидка поверх куртки.
		k.loft([[Vector3(0, -0.145, 0), 0.066 * aw, 0.071 * aw], [Vector3(0, -0.169, 0), 0.065 * aw, 0.07 * aw]], trim, 14, 1)
		if not shawl.is_empty():
			k.loft([[Vector3(-sd * 0.055, 0.069, 0), 0.0, 0.0],
				[Vector3(-sd * 0.026, 0.05, 0), 0.074, 0.085],
				[Vector3(-sd * 0.012, -0.005, 0), 0.09, 0.096],
				[Vector3(0, -0.065, 0), 0.081, 0.09]], scarf, 16, 2)
			k.loft([[Vector3(0, -0.052, 0), 0.085, 0.093], [Vector3(0, -0.065, 0), 0.083, 0.092]], scarf.lightened(0.23), 16, 1)
		_add(arm, k)
		var elbow: Node3D = _node(arm, Vector3(0, -0.3, 0))
		k = MeshKit.new(_detail)
		k.ell(Vector3.ZERO, Vector3(0.049, 0.052, 0.051) * aw, Basis.IDENTITY, sleeve, 2)
		# предплечье, манжета, кисть: ладонь, четыре пальца по две фаланги, большой палец
		k.loft([[Vector3(0, 0.02, 0.0), 0.043 * aw, 0.043 * aw, 0.046 * aw], [Vector3(0, -0.05, 0.0), 0.053 * aw, 0.054 * aw, 0.055 * aw],
			[Vector3(0, -0.15, 0.0), 0.044 * aw, 0.045 * aw, 0.044 * aw], [Vector3(0, -0.235, 0.0), 0.031 * aw, 0.028 * aw, 0.028 * aw]], sleeve, 12, 2)
		k.loft([[Vector3(0, -0.2, 0.0), 0.038 * aw, 0.035 * aw, 0.035 * aw], [Vector3(0, -0.245, 0.0), 0.036 * aw, 0.033 * aw, 0.033 * aw]], cloth.darkened(0.25), 12, 1)
		if hero:
			k.loft([[Vector3(0, -0.091, 0), 0.056, 0.057], [Vector3(0, -0.226, 0), 0.039, 0.039]], leather, 14, 1)
			for dy: float in [-0.107, -0.211]:
				var radius: float = 0.058 if dy > -0.15 else 0.045
				k.cyl(Vector3(0, dy, 0), radius, radius, 0.013, brass, 14)
		var hand: Color = leather.darkened(0.25) if hero else skin
		if hero:
			k.ell(Vector3(0, -0.259, -0.004), Vector3(0.031, 0.045, 0.03), Basis.IDENTITY, hand, 1)
			_add(elbow, k)
			k = MeshKit.new(_detail)
		k.ell(Vector3(0, -0.252, 0.0), Vector3(0.024 * aw, 0.02, 0.019 * aw), Basis(), hand, 1)
		k.ell(Vector3(0, -0.29, -0.004), Vector3(0.037 * aw, 0.049, 0.024), Basis(), hand, 2)
		for f in 4:
			var fx: float = (float(f) - 1.5) * 0.0175 * aw
			var fl: float = 0.046 if f == 1 or f == 2 else 0.038
			k.curve([Vector3(fx, -0.322, -0.006), Vector3(fx, -0.322 - fl * 0.6, -0.014), Vector3(fx, -0.322 - fl, -0.03)], 0.0095 * aw, 0.0075 * aw, hand, 5)
		k.curve([Vector3(-sd * 0.024 * aw, -0.27, -0.01), Vector3(-sd * 0.034 * aw, -0.295, -0.026), Vector3(-sd * 0.03 * aw, -0.318, -0.038)], 0.0085, 0.0065, hand, 5)
		_add(elbow, k)
		if hero: _carry_pose.add_hand(elbow.get_child(-1), sd, mat())
		if sd < 0:
			leg_l = leg
			arm_l = arm
			knee_l = knee
			elbow_l = elbow
		else:
			leg_r = leg
			arm_r = arm
			knee_r = knee
			elbow_r = elbow
		if is_hero:
			# рукоять с гардой и спуском, длинный клинок с долом
			var bl: Node3D = _node(elbow, Vector3(0, -0.33, -0.03))
			k = MeshKit.new(_detail)
			k.box(Vector3(0, -0.06, 0), Vector3(0.045, 0.13, 0.05), Color.html("#3c3f48"))
			k.box(Vector3(0, 0.0, -0.03), Vector3(0.02, 0.05, 0.03), metal)
			k.box(Vector3(0, -0.05, -0.08), Vector3(0.07, 0.07, 0.06), metal, 0.0, false, steel)
			k.box(Vector3(0, -0.06, -0.62), Vector3(0.012, 0.07, 1.05), steel, 0.0, false, Color.WHITE)
			k.box(Vector3(0, -0.035, -0.62), Vector3(0.016, 0.012, 1.0), Color.html("#b8bdc9"))
			_add(bl, k)
			if sd < 0: blade_l = bl
			else: blade_r = bl
	if is_hero:
		# УПМ: катушки с тросом на бёдрах, ножны, баллоны с вентилями, газовый блок за спиной
		k = MeshKit.new(_detail)
		for s2: float in [-1.0, 1.0]:
			k.cyl(Vector3(0.24 * s2, -0.12, -0.02), 0.075, 0.075, 0.06, metal, 12)
			k.cyl(Vector3(0.24 * s2, -0.06, -0.02), 0.05, 0.05, 0.02, Color.html("#c07a4a"), 10)
			k.rod(Vector3(0.24 * s2, -0.09, -0.02), Vector3(0.24 * s2, -0.09, 0.12), 0.02, metal.darkened(0.2), 6)
			k.box(Vector3(0.27 * s2, -0.57, 0.05), Vector3(0.07, 0.59, 0.16), Color.html("#3c3f48"), 0.0, false, metal)
			for trim_y: float in [-0.55, -0.035]:
				k.box(Vector3(0.27 * s2, trim_y, 0.05), Vector3(0.078, 0.024, 0.165), brass)
			k.rod(Vector3(0.124 * s2, 0.02, 0.176), Vector3(0.124 * s2, 0.36, 0.166), 0.055, Color.html("#c07a4a"), 10)
			k.ell(Vector3(0.124 * s2, 0.36, 0.166), Vector3(0.055, 0.03, 0.055), Basis(), Color.html("#c07a4a"))
			k.rod(Vector3(0.124 * s2, 0.38, 0.166), Vector3(0.124 * s2, 0.43, 0.166), 0.015, metal, 6)
		k.box(Vector3(0, -0.04, 0.18), Vector3(0.2, 0.14, 0.09), metal, 0.0, false, steel)
		k.cyl(Vector3(0, -0.02, 0.24), 0.03, 0.03, 0.06, Color.html("#8a8f9b"), 8)
		_add(hips, k)
	if not shawl.is_empty():
		# плащ — ткань, которая перестраивается каждый кадр: воротник на шее и плечах,
		# ниже ложится на баллоны, нижняя часть отлетает назад рядами
		cape = _node(torso, Vector3.ZERO)
		cape_color = scarf
		cape_im = ImmediateMesh.new()
		var mi: MeshInstance3D = MeshInstance3D.new()
		mi.mesh = cape_im
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		cape.add_child(mi)
		if _detail == 0:
			_cape_material = ShaderMaterial.new()
			_cape_material.shader = preload("res://shaders/cape_low.gdshader")
			mi.material_override = _cape_material
			mi.extra_cull_margin = 1.0
			cape_bend = 0.0
		_cape_build()
	if is_hero:
		glider = Glider.new()
		torso.add_child(glider)
		glider.setup(mat())
	if child:
		scale = Vector3.ONE * 0.72
		head.scale = Vector3.ONE * 1.14

# Основа для головных уборов поверх волос
static func _head_pt(th: float, ph: float) -> Vector3:
	return Vector3(0.091 * sin(ph) * sin(th), 0.134 * cos(ph) + 0.005, -0.116 * sin(ph) * cos(th) + 0.006)

func _node(parent: Node3D, pos: Vector3) -> Node3D:
	var n := Node3D.new()
	n.position = pos
	parent.add_child(n)
	return n

func _add(parent: Node3D, k: MeshKit, material: ShaderMaterial = null) -> void:
	if material == null: material = mat()
	var mi := MeshInstance3D.new()
	mi.mesh = k.build(material, material)
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)

var attack_serial: int = 0
const ATK := 0.42
func attack(side: float, kind := "slash", dur := ATK) -> void:
	attack_serial += 1
	atk_dur = maxf(0.15, dur)
	atk_t = atk_dur
	atk_side = side
	atk_kind = kind
	if kind in ["shoot", "throw"]: aim_t = 1.4

# ---------- как герой несёт оружие на ходу ----------
# Углы рук и угол оружия к горизонту (0 — вперёд, -PI/2 — вниз, -PI — назад) для покоя, шага и бега.
var _cr_la := 0.0
var _cr_ra := 0.0
var _cr_el := 0.0
var _cr_er := 0.0
var _cr_yl := 0.0
var _cr_yr := 0.0
var _cr_side := 0.07
var _cr_bw := -0.42
var _cr_lean := 0.0
func _carry(s: float, g: float, r: float) -> void:
	var sw := s * g                      # фаза шага: для лёгкого покачивания
	var idle := 1.0 - g
	var walk := g * (1.0 - r)
	var run := g * r
	_cr_yl = 0.0
	_cr_yr = 0.0
	_cr_lean = 0.0
	# свободная левая рука (для оружия в одной правой): обычный мах, чуть сдержанный
	var free_l := -s * lerpf(0.3, 0.75, r) * g
	var free_el := -(0.25 + r * 1.05) * g - 0.18 * idle
	match weapon_id:
		"blades":
			# покой: клинки вниз у бёдер; шаг: руки чуть вперёд, клинки ровно перед собой, почти без маха;
			# бег: руки отведены назад-вниз за спину, клинки продолжают линию рук — так меньше сопротивление
			_cr_la = 0.04 * idle + (0.28 - sw * 0.06) * walk + (-0.55 + sw * 0.04) * run
			_cr_ra = 0.04 * idle + (0.28 + sw * 0.06) * walk + (-0.55 - sw * 0.04) * run
			_cr_el = -0.18 * idle - 0.6 * walk - 0.08 * run
			_cr_er = _cr_el
			_cr_side = 0.08 * idle + 0.14 * walk + 0.13 * run
			_cr_bw = -0.61 * idle - 0.22 * walk - 2.62 * run
			_cr_lean = 0.2 * run
		"great", "hammer", "scythe":
			# тяжёлое — на правом плече, остриём назад-вверх; левая рука работает в шаге
			_cr_ra = 0.5 + sw * 0.03
			_cr_er = -2.25
			_cr_yr = 0.18
			_cr_la = free_l * 0.8
			_cr_el = free_el
			_cr_side = 0.1 + 0.08 * run
			_cr_bw = -3.75 if weapon_id != "scythe" else -3.55
			_cr_lean = 0.06 * g
		"spear":
			# копьё у пояса наконечником вперёд-вверх; на бегу — опускается почти горизонтально
			_cr_ra = 0.12 + sw * 0.08
			_cr_er = -1.35
			_cr_la = free_l
			_cr_el = free_el
			_cr_side = 0.09
			_cr_bw = lerpf(0.4, 0.12, r * g)
		"crossbow", "shotgun", "musket":
			# наготове двумя руками: ствол вперёд-вниз, приклад у бедра
			_cr_ra = 0.7 + sw * 0.04
			_cr_er = -1.0
			_cr_la = 0.92 + sw * 0.04
			_cr_el = -0.59
			_cr_yl = -0.53
			_cr_yr = 0.31
			_cr_side = 0.06
			_cr_bw = -0.45 + 0.15 * r * g
			_cr_lean = 0.05 * run
		_:
			# ножи, склянки — в одной руке, мах обеими руками естественный, но сдержанный
			_cr_la = free_l
			_cr_ra = -free_l * 0.8
			_cr_el = free_el
			_cr_er = free_el - 0.2
			_cr_side = 0.08 + 0.1 * run
			_cr_bw = -0.7

# Движение идёт от плеча к кисти с задержкой. Сдвоенные предметы и
# предметы в двух руках сохраняют относительное положение рук.
func _carry_motion(dt: float, g: float, run: float, acceleration: float) -> void:
	var stride: float = cos(phase - 0.21)
	var pulse: float = sin(phase * 2.0 - 0.7)
	var lag: float = _spr("load", clampf(acceleration * 0.004, -0.1, 0.1), 108.0, 0.79, dt)
	_carry_lag = lag
	var drift: float = _spr("wrist", stride * g, 170.0, 0.73, dt)
	var walk: float = g * (1.0 - run)
	var bounce: float = g * pulse
	match weapon_id:
		"blades":
			_cr_la -= 0.125 * stride * walk
			_cr_ra += 0.108 * stride * walk
			_cr_el += 0.07 * drift * (1.0 - run) - 0.027 * bounce
			_cr_er -= 0.06 * drift * (1.0 - run) + 0.024 * bounce
			_cr_bw += 0.024 * bounce - lag * 0.42
		"great", "hammer", "scythe":
			var weight: float = 1.2 if weapon_id == "hammer" else (0.82 if weapon_id == "scythe" else 1.0)
			_cr_ra += 0.055 * drift + lag
			_cr_er += 0.052 * bounce * weight
			_cr_bw += (0.032 * drift - 0.04 * bounce - 0.56 * lag) * weight
			_cr_lean += 0.045 * weight
		"spear":
			_cr_ra += 0.12 * stride * walk + 0.05 * drift
			_cr_er += 0.08 * drift
			_cr_bw += 0.046 * drift + 0.03 * bounce - lag
		"crossbow", "shotgun", "musket":
			var amplitude: float = 0.037 if weapon_id == "musket" else (0.061 if weapon_id == "crossbow" else 0.048)
			var cradle: float = amplitude * bounce + lag * 0.65
			_cr_la += cradle
			_cr_ra += cradle
			_cr_el += 0.035 * drift
			_cr_er += 0.035 * drift
			_cr_bw -= cradle * 0.7 + drift * amplitude
		"knives", "bombs":
			_cr_ra += drift * (0.095 if weapon_id == "knives" else 0.045)
			_cr_er -= (0.36 if weapon_id == "bombs" else 0.12) + 0.047 * bounce
			_cr_bw += 0.1 * drift - lag
	_cr_side += 0.012 * g * sin(phase-0.5)

# Для перехода от руки к поясу/спине используем ту же сетку. Узлы кистей
# остаются в скелете, поэтому свободная походка не тянет предмет за собой.
func _place_prop(holder: Node3D, side: float, blend: float, ground: bool) -> void:
	var mesh: MeshInstance3D = holder.get_child(0) as MeshInstance3D
	if not is_inside_tree(): return
	if blend == 0.0 and (not ground or weapon_id != "blades" or atk_t > 0.0):
		if mesh.transform != Transform3D.IDENTITY: mesh.transform = Transform3D.IDENTITY
		return
	var from: Transform3D = holder.global_transform
	var pose: Transform3D = from
	if weapon_id == "blades" and ground and atk_t <= 0.0:
		# Дуга смены позы на разгоне проходит сбоку, выше земли.
		var tip: Vector3 = -from.basis.z.normalized()
		var clearance: float = (from.origin.y - global_position.y - 0.13) / 1.15
		if -tip.y > clearance:
			var angle: float = acos(clampf(clearance, 0.0, 1.0))
			# Боковое направление задаётся относительно героя даже в повороте.
			var facing: Basis = global_basis.orthonormalized()
			var local_tip: Vector3 = facing.transposed() * tip
			var lateral: float = sqrt(maxf(0.0, sin(angle) * sin(angle) - local_tip.z * local_tip.z))
			var next: Vector3 = facing * Vector3(side * lateral, -cos(angle), local_tip.z).normalized()
			pose.basis = Basis(Quaternion(tip,next)) * from.basis
	if blend > 0.0:
		var parent: Node3D = torso
		var offset: Vector3 = Vector3(0.29,0.54,0.44)
		var axis: Vector3 = Vector3(-0.64,-0.77,0.0)
		var up: Vector3 = Vector3(-0.77,0.64,0.0)
		var length_scale: float = 1.0
		match weapon_id:
			"blades":
				parent = hips
				offset = Vector3(side*0.27,0.086,-0.01)
				axis = Vector3.DOWN
				up = Vector3.FORWARD
				length_scale = 0.54
			"knives", "bombs":
				parent = hips
				offset = Vector3(0.205,0.01,-0.13)
				axis = Vector3.DOWN
				up = Vector3.FORWARD
			"crossbow":
				offset = Vector3(0.08,0.30,0.47)
				up = Vector3.BACK
			"spear", "scythe":
				axis = Vector3(0.75,0.66,0.0)
				offset = Vector3(-0.21,-0.08,0.46)
				length_scale = 0.83
			"musket", "shotgun", "hammer":
				axis = Vector3(0.67,0.74,0.0)
				offset = Vector3(-0.29,-0.18,0.46)
		var end: Transform3D = parent.global_transform * Transform3D(Basis.looking_at(axis,up),offset)
		pose = pose.interpolate_with(end,blend)
		var arc: float = 0.16 if weapon_id in ["blades","knives","bombs"] else 0.4
		pose.origin += global_basis * Vector3(arc*side,0.16,0.0) * sin(PI*blend)
		pose.basis.z *= lerpf(1.0,length_scale,blend)
	mesh.transform = from.affine_inverse() * pose

## что держит в руке; модели строятся при первом выборе
func set_weapon(id: String) -> void:
	if _carry_pose: _carry_pose.release()
	weapon_id = id
	aim_t = 0.0
	stowed = false
	stow_mix = 0.0
	if not is_hero: return
	if blade_l:
		blade_l.visible = id == "blades"
		blade_r.visible = id == "blades"
	for k in _wpn_nodes: _wpn_nodes[k].visible = false
	wpn = null
	if id == "blades": return
	if not _wpn_nodes.has(id):
		var n := _node(elbow_r, Vector3(0, -0.33, -0.03))
		var k := MeshKit.new(_detail)
		_weapon_mesh(k, id)
		_add(n, k)
		_wpn_nodes[id] = n
	wpn = _wpn_nodes[id]
	wpn.visible = true

## Модель оружия в кулаке: рукоять в начале координат, «вперёд» — к -Z (как клинок), вверх — +Y
func _weapon_mesh(k: MeshKit, id: String) -> void:
	var steel := Color.html("#dfe3ee")
	var iron := Color.html("#5b5f6b")
	var dark := Color.html("#2c2e35")
	var wood := Color.html("#6e4a2e")
	var wood_d := Color.html("#4a3020")
	var brass := Color.html("#c9a25a")
	match id:
		"great":
			# длинная рукоять на две руки, широкая гарда, тяжёлый клинок с долом
			k.rod(Vector3(0, 0, 0.32), Vector3(0, 0, -0.04), 0.024, Color.html("#3c3026"), 8)
			k.ell(Vector3(0, 0, 0.34), Vector3(0.04, 0.04, 0.04), Basis(), brass)
			k.box(Vector3(0, -0.03, -0.07), Vector3(0.3, 0.06, 0.05), iron, 0.0, false, steel)
			k.box(Vector3(0, -0.055, -0.86), Vector3(0.022, 0.11, 1.55), steel, 0.0, false, Color.WHITE)
			k.box(Vector3(0, -0.012, -0.8), Vector3(0.026, 0.022, 1.3), Color.html("#b8bdc9"))
		"scythe":
			# древко почти в рост, рукоятки, изогнутое лезвие поперёк на конце
			k.rod(Vector3(0, 0, 0.7), Vector3(0, 0, -1.25), 0.022, wood, 8)
			k.rod(Vector3(0, 0, 0.05), Vector3(0, 0.16, 0.05), 0.016, wood_d, 6)
			k.box(Vector3(0, -0.05, -1.3), Vector3(0.05, 0.1, 0.1), iron)
			k.curve([Vector3(0, 0.0, -1.27), Vector3(0, -0.28, -1.22), Vector3(0, -0.55, -1.02), Vector3(0, -0.72, -0.72)], 0.05, 0.006, steel, 8)
		"spear":
			k.rod(Vector3(0, 0, 0.75), Vector3(0, 0, -1.45), 0.02, wood, 8)
			k.rod(Vector3(0, 0, -1.45), Vector3(0, 0, -1.55), 0.032, iron, 8)
			k.rod(Vector3(0, 0, -1.55), Vector3(0, 0, -1.95), 0.045, steel, 4, 0.0)
			k.box(Vector3(0, -0.02, -1.52), Vector3(0.16, 0.04, 0.03), iron)
			k.curve([Vector3(0, 0, -1.48), Vector3(0.05, -0.06, -1.44), Vector3(0.03, -0.16, -1.42)], 0.012, 0.004, Color.html("#b03a2e"), 4)
		"hammer":
			_hammer(k)
		"crossbow":
			# ложе вдоль руки, дуга поперёк, тетива, болт в желобе
			k.box(Vector3(0, -0.04, -0.12), Vector3(0.05, 0.07, 0.62), wood)
			k.box(Vector3(0, -0.1, 0.14), Vector3(0.05, 0.12, 0.16), wood_d)
			k.curve([Vector3(-0.32, 0.0, -0.36), Vector3(-0.16, 0.0, -0.44), Vector3(0, 0.0, -0.47), Vector3(0.16, 0.0, -0.44), Vector3(0.32, 0.0, -0.36)], 0.018, 0.012, iron, 6)
			k.rod(Vector3(-0.32, 0.0, -0.36), Vector3(0, 0.01, -0.08), 0.004, Color.html("#d9d0b8"), 4)
			k.rod(Vector3(0.32, 0.0, -0.36), Vector3(0, 0.01, -0.08), 0.004, Color.html("#d9d0b8"), 4)
			k.rod(Vector3(0, 0.035, -0.08), Vector3(0, 0.035, -0.5), 0.008, Color.html("#8a6a48"), 4)
			k.rod(Vector3(0, 0.035, -0.5), Vector3(0, 0.035, -0.56), 0.014, steel, 4, 0.0)
		"knives":
			k.box(Vector3(0, -0.02, -0.02), Vector3(0.03, 0.04, 0.1), dark)
			k.box(Vector3(0, -0.015, -0.2), Vector3(0.008, 0.035, 0.26), steel, 0.0, false, Color.WHITE)
			# ещё два за поясом на ремне руки
			k.box(Vector3(0.03, 0.06, 0.12), Vector3(0.02, 0.03, 0.16), steel)
			k.box(Vector3(-0.03, 0.06, 0.12), Vector3(0.02, 0.03, 0.16), steel)
		"shotgun", "musket":
			var ln := 0.75 if id == "shotgun" else 1.15
			k.box(Vector3(0, -0.12, 0.16), Vector3(0.05, 0.13, 0.3), wood)
			k.box(Vector3(0, -0.04, -0.15), Vector3(0.055, 0.07, 0.4), wood_d)
			k.box(Vector3(0, -0.01, -0.06), Vector3(0.04, 0.05, 0.12), iron)
			if id == "shotgun":
				for bx in [-0.016, 0.016]:
					k.rod(Vector3(bx, 0.03, -0.1), Vector3(bx, 0.03, -0.1 - ln), 0.017, dark, 8)
			else:
				k.rod(Vector3(0, 0.03, -0.1), Vector3(0, 0.03, -0.1 - ln), 0.016, dark, 8)
				k.rod(Vector3(0, 0.03, -0.1 - ln), Vector3(0, 0.03, -0.14 - ln), 0.02, brass, 8)
				k.box(Vector3(0, -0.02, -0.5), Vector3(0.04, 0.03, 0.6), wood)
			k.curve([Vector3(0, -0.06, -0.02), Vector3(0, -0.1, 0.0), Vector3(0, -0.08, 0.04)], 0.006, 0.006, iron, 4)
		"bombs":
			# склянка с мутной искрящейся жидкостью, горлышко с фитилём
			k.ell(Vector3(0, -0.02, -0.07), Vector3(0.065, 0.065, 0.065), Basis(), Color.html("#6fb7c9"))
			k.rod(Vector3(0, 0.03, -0.07), Vector3(0, 0.1, -0.07), 0.022, Color.html("#9ad0dc"), 8)
			k.rod(Vector3(0, 0.1, -0.07), Vector3(0, 0.13, -0.07), 0.026, Color.html("#8a6a48"), 8)
			k.curve([Vector3(0, 0.13, -0.07), Vector3(0.02, 0.17, -0.06), Vector3(0.0, 0.2, -0.05)], 0.006, 0.004, Color.html("#e0c160"), 4)
			k.box(Vector3(0.0, 0.0, 0.16), Vector3(0.12, 0.1, 0.1), Color.html("#4f3122"))

# Восьмигранные сечения со скошенными углами. Светлые кромки читаются
# издалека без дополнительных текстур, материалов и отдельных мешей.
func _hammer(k: MeshKit) -> void:
	var bronze: Color = Color("#bb8646")
	var leather: Color = Color("#482c23")
	var steel: Color = Color("#697586")
	var edge: Color = Color("#b7c0c9")
	var dark: Color = Color("#333e4b")
	var center: Vector3 = Vector3(0, 0, -0.88)
	var levels: Array[Vector3] = [
		Vector3(-0.224, 0.068, 0.07), Vector3(-0.208, 0.082, 0.084),
		Vector3(-0.171, 0.082, 0.084), Vector3(-0.147, 0.056, 0.058),
		Vector3(-0.101, 0.056, 0.058), Vector3(-0.067, 0.073, 0.083),
		Vector3(0.071, 0.073, 0.083), Vector3(0.117, 0.052, 0.057),
		Vector3(0.184, 0.036, 0.049), Vector3(0.201, 0.026, 0.041)]
	var colors: Array[Color] = [edge, steel, dark, steel, dark, steel, dark, steel, edge]
	var previous: PackedVector3Array = PackedVector3Array()
	for i: int in levels.size():
		var level: Vector3 = levels[i]
		var ring: PackedVector3Array = PackedVector3Array()
		for j: int in 8:
			var a: float = (j + 0.5) * TAU / 8.0
			var x: float = clampf(cos(a) * 1.8, -1.0, 1.0)
			var z: float = clampf(sin(a) * 1.8, -1.0, 1.0)
			ring.append(center + Vector3(x * level.y, level.x, z * level.z))
		for j: int in 8:
			var n: int = (j + 1) % 8
			if i > 0:
				var tint: Color = colors[i-1].lightened(0.12) if j % 2 == 0 else colors[i-1]
				k.quad(previous[j], previous[n], ring[n], ring[j], tint, center + Vector3.UP * (level.x + levels[i-1].x) * 0.5)
			if i == 0 or i == levels.size()-1:
				k.tri(ring[j], ring[n], center + Vector3.UP * level.x, steel, center)
		previous = ring
	for side: float in [-1.0, 1.0]:
		var badge: Vector3 = center + Vector3.RIGHT * side * 0.073
		k.rod(badge, badge + Vector3.RIGHT * side * 0.006, 0.048, dark, 8)
		k.rod(badge, badge + Vector3.RIGHT * side * 0.009, 0.034, bronze, 8)
		k.rod(badge, badge + Vector3.RIGHT * side * 0.012, 0.019, edge, 6)
	k.rod(Vector3.BACK * 0.27, center, 0.021, Color("#875230"), 10, 0.029)
	k.rod(Vector3.FORWARD * 0.59, Vector3.FORWARD * 0.81, 0.028, dark, 10, 0.046)
	k.rod(Vector3.FORWARD * 0.779, Vector3.FORWARD * 0.818, 0.049, bronze, 10)
	k.rod(Vector3.BACK * 0.27, Vector3.FORWARD * 0.18, 0.027, leather, 10)
	for i: int in 13:
		var v: Vector3 = Vector3.BACK * (0.245 - 0.034 * i)
		k.rod(v, v + Vector3.FORWARD * 0.007, 0.028, Color("#714734"), 10)
	for z: float in [0.26, -0.18, -0.6]:
		k.rod(Vector3.BACK * (z + 0.013), Vector3.BACK * (z - 0.013), 0.033, bronze, 10)
	k.rod(Vector3.BACK * 0.27, Vector3.BACK * 0.301, 0.036, dark, 10, 0.024)

# ---------- живое движение ----------
# Всё, что «весит», идёт через пружины с лёгким перехлёстом: наклон, крен, высота таза,
# поворот плеч, голова. Шаг привязан к пройденному пути — ступни не скользят.
var motion := {"acc": Vector2.ZERO, "yaw_rate": 0.0, "vy": 0.0}   # пишет player.gd: ускорение (вперёд, вбок), м/с²
# Мимика меняет вершины общей сетки в шейдере. Кости и сетки заново не строятся.
var _face_mat: ShaderMaterial
var _rng: RandomNumberGenerator = RandomNumberGenerator.new()
var _blink_in: float = 0.0
var _eye_target: float = 0.0
var _eyes: float = 0.0
var _speech: float = 0.0
var _gesture: int = 0
var _gesture_in: float = 0.0
var _gesture_age: float = 0.0
var _gesture_side: float = 1.0

func speak(line: String) -> void:
	_speech = clampf(line.length() * 0.048, 0.52, 5.8) if not line.is_empty() else 0.0
	if not is_hero and _speech > 0.0:
		_gesture = 1
		_gesture_age = 0.0
		_gesture_side = -_gesture_side
		_gesture_in = _speech + _rng.randf_range(2.8, 6.2)

func _expression(dt: float, state: String, idle: float, turn_rate: float) -> void:
	_blink_in -= dt
	if _blink_in < -0.18: _blink_in = _rng.randf_range(2.1, 5.3)
	var blink: float = smoothstep(-0.18, -0.095, _blink_in) * (1.0 - smoothstep(-0.07, 0.0, _blink_in))
	_look_t -= dt
	if _look_t <= 0.0:
		_look_t = _rng.randf_range(1.9, 4.9)
		_look = _rng.randf_range(-0.48, 0.48) if _rng.randf() < 0.65 else 0.0
		_eye_target = -_look * 1.35 + _rng.randf_range(-0.19, 0.19)
	_speech = maxf(0.0, _speech - dt)
	var talking: float = smoothstep(0, 0.2, _speech)
	var gaze: float = _eye_target * idle * (1.0 - talking) - turn_rate * 0.11
	_eyes = lerpf(_eyes, clampf(gaze, -1.0, 1.0), 1.0 - exp(-28.0 * dt))
	var mouth: float = talking * (0.46 + 0.32 * sin(_t * 27.0) + 0.22 * sin(_t * 14.0))
	var brows: float = talking * (0.54 + 0.4 * sin(_t * 6.0)) - minf(0.72, _land * 4.0 + atk_t)
	if state == "dead":
		blink = 1.0
		mouth = 0.0
	_face_mat.set_shader_parameter("expression", Vector4(blink, _eyes, brows, mouth))

# Плавные вход и выход. У каждого жителя свой ритм, в движении руки свободны.
func _gesture_weight(dt: float, idle: float) -> float:
	if is_hero: return 0.0
	_gesture_age += dt
	_gesture_in -= dt
	if _gesture_in <= 0.0 and idle > 0.96:
		_gesture_age = 0.0
		_gesture = _rng.randi_range(2, 4)
		_gesture_side = 1.0 if _rng.randf() < 0.5 else -1.0
		_gesture_in = _rng.randf_range(5.2, 10.0)
	if _gesture == 0: return 0.0
	var end: float = 1.52 if _gesture == 1 else 2.25
	return smoothstep(0.0, 0.43, _gesture_age) * (1.0 - smoothstep(end - 0.56, end, _gesture_age)) * idle

var _sp := {}
var _t := 0.0
var _look_t := 0.0
var _look := 0.0
var _land := 0.0        # сжатие после приземления (м)
var _land_v := 0.0
var _gait := 0.0        # 0 — стоит, 1 — идёт/бежит (плавно)

## пружина: значение догоняет цель с инерцией (k — жёсткость, z — демпфирование; z < 1 — перехлёст)
func _spr(key: String, target: float, k: float, z: float, dt: float) -> float:
	var e: Array = _sp.get(key, [target, 0.0])
	var c := 2.0 * sqrt(k) * z
	var steps := maxi(1, int(ceil(dt / 0.008)))
	var h := dt / steps
	for i in steps:
		e[1] += (k * (target - e[0]) - c * e[1]) * h
		e[0] += e[1] * h
	_sp[key] = e
	return e[0]

## удар о землю: скорость падения, м/с
func land(impact: float) -> void:
	_land_v = maxf(_land_v, clampf(impact - 2.0, 0.0, 22.0) * 0.5)

## state: idle walk run air hook climb swim dead sit; speed — м/с
func animate(dt: float, state: String, speed: float) -> void:
	if _carry_pose: _carry_pose.restore()
	_t += dt
	var acc: Vector2 = motion.acc
	var yr: float = motion.yaw_rate
	if glider: glider.tick(dt, state == "glide", yr)
	var vy: float = motion.vy
	var ground := state in ["idle", "walk", "run"]
	var moving := state in ["walk", "run"] and speed > 0.3
	_gait = move_toward(_gait, 1.0 if moving else 0.0, dt * (4.0 if moving else (5.0 if ground else 10.0)))
	var r := smoothstep(4.2, 7.6, speed)               # 0 — шаг, 1 — бег
	# Длина шага и частота меняются вместе со скоростью, у детей шаг короче.
	var pace: float = smoothstep(2.25, 7.3, speed)
	var stride: float = clampf(0.403 + speed * 0.197, 0.5, 2.28)
	var travel: Vector3 = Vector3.FORWARD * speed * dt
	var turn: float = 0.0
	if is_inside_tree():
		var frame: Transform3D = global_transform
		var heading: float = atan2(frame.basis.z.x, frame.basis.z.z)
		if _tracked and ground:
			var shift: Vector3 = frame.basis.inverse() * (frame.origin - _last_pos)
			shift.y = 0.0
			if shift.length_squared() > 0.0000001 and shift.length() < 0.8:
				travel = shift
			turn = angle_difference(_last_yaw, heading)
		_last_yaw = heading
		_last_pos = frame.origin
		_tracked = ground
	# Доворот с короткими шагами, в том числе при развороте на месте.
	var turning: float = smoothstep(2.4, 8.0, absf(yr))
	stride *= 1.0 - 0.24 * turning
	if moving:
		phase = fposmod(phase + minf(travel.length(), 12.0 * dt) * PI / stride, TAU)
	var s: float = cos(phase)
	var g: float = _gait
	var left_step: float = 0.0
	var right_step: float = 0.0
	if ground and not moving and g < 0.3 and atk_t <= 0.0:
		left_step = _left.pivot(dt, turn, not _right.stepping() and (turn >= 0.0 or absf(_left.yaw) > 0.3))
		right_step = _right.pivot(dt, turn, not _left.stepping())
	elif not ground or moving and g < 0.95:
		_left.release()
		_right.release()
	# Углы для поз в воздухе, на стене и в воде. На земле решаем от стопы.
	var lleg: float = 0.0
	var rleg: float = 0.0
	var kl: float = 0.0
	var kr: float = 0.0
	var amp_arm := lerpf(0.32, 0.85, r) * g
	var la := -s * amp_arm + 0.08 * r * g
	var ra := s * amp_arm + 0.08 * r * g
	var el := -(0.25 + r * 1.05 + maxf(0.0, -s) * 0.25 * (1.0 - r)) * g - 0.18 * (1.0 - g)
	var er := -(0.25 + r * 1.05 + maxf(0.0, s) * 0.25 * (1.0 - r)) * g - 0.18 * (1.0 - g)
	var arm_side := 0.07 + 0.16 * r * g
	# --- таз: качание вверх-вниз, поворот, перенос веса ---
	var hip_y := 0.95
	var support_wave: float = cos(2.0 * phase - 1.02)
	var walk_height: float = 0.927 - 0.021 * cos(phase * 2.0 - 0.41)
	var run_height: float = 0.905 - 0.042 * support_wave
	var bob: float = (lerpf(walk_height, run_height, pace) - 0.95) * g
	# Таз идёт за выносимым бедром, вес смещается к опорной стопе.
	var weight: float = -sin(phase + 0.62 * pace) * g
	var pel_yaw: float = -s * lerpf(0.105, 0.135, pace) * g
	var pel_roll: float = weight * lerpf(0.032, 0.019, pace)
	var sway: float = weight * lerpf(0.029, 0.013, pace) + (left_step - right_step) * 0.039
	bob -= 0.024 * (left_step + right_step)
	# --- покой: дыхание, перенос веса с ноги на ногу, взгляд по сторонам ---
	var idle := (1.0 - g) * (1.0 if ground else 0.0)
	var breath := sin(_t * 1.7) * 0.5 + 0.5
	sway += idle * sin(_t * 0.37) * 0.022
	pel_roll += idle * sin(_t * 0.37) * 0.03
	la += idle * (sin(_t * 1.7 + 0.5) * 0.025)
	ra += idle * (sin(_t * 1.7 + 0.9) * 0.025)
	_expression(dt, state, idle, yr)
	# --- наклон корпуса от ускорения, крен в повороте ---
	var lean_t := 0.05 + r * 0.14 * g + clampf(acc.x * 0.022, -0.3, 0.32)
	# крен только в настоящем повороте: мелкие поправки джойстиком корпус не раскачивают
	var yr_d := signf(yr) * maxf(0.0, absf(yr) - 0.5)
	var bank_t := clampf(-yr_d * speed * 0.018, -0.3, 0.3)
	var hip_lean := 0.0
	var torso_x := 0.0
	var head_x := 0.0
	var tw := 0.0
	var ya_l := 0.0
	var ya_r := 0.0
	var spread := 0.05 * idle + 0.015 * g
	# клинки: угол к горизонту «вперёд» (0 — вперёд, -PI/2 — вниз, ниже — назад к земле)
	var bw := lerpf(-0.42, -2.75, r * g)
	var bc := 0.7                 # насколько кисть доворачивает оружие против маха руки (1 — держит угол точно)
	if is_hero:
		if stowed: aim_t = 0.0
		stow_mix = move_toward(stow_mix, 1.0 if stowed else 0.0, dt * 2.55)
	var free: float = smoothstep(0.18, 1.0, stow_mix)
	if is_hero and ground:
		_carry(s, g, r)
		_carry_motion(dt,g,r,acc.x)
		var handoff: float = sin(PI*stow_mix)
		_cr_la = lerpf(_cr_la, la, free)
		_cr_ra = lerpf(_cr_ra, ra, free)
		_cr_el = lerpf(_cr_el, el, free)
		_cr_er = lerpf(_cr_er, er, free)
		_cr_yl *= 1.0-free
		_cr_yr *= 1.0-free
		_cr_side = lerpf(_cr_side, arm_side+0.07, free) + handoff*0.17
		_cr_lean *= 1.0-free
		if weapon_id == "blades":
			_cr_ra -= 0.34*handoff
			_cr_la -= 0.34*handoff
		elif weapon_id not in ["knives", "bombs"]:
			_cr_ra += 1.42*handoff
			_cr_er -= 0.56*handoff
		la = _cr_la
		ra = _cr_ra
		el = _cr_el
		er = _cr_er
		ya_l = _cr_yl
		ya_r = _cr_yr
		arm_side = _cr_side
		bw = _cr_bw
		bc = 1.0
		lean_t += _cr_lean
	match state:
		"glide":
			# Локти держат рукояти, корпус отклоняется в сторону виража.
			arm_side = 1.32
			la = .39
			ra = .39
			el = -.59
			er = -.59
			lleg = -.43
			rleg = -.57
			kl = .39
			kr = .51
			spread = .14
			bw = -.84
			lean_t = .51
			bank_t = clampf(yr*.105,-.37,.37)
			head_x = .1
		"air":
			# вверх — подбирает ноги, вниз — тянется к земле и раскидывает руки для баланса
			var up := clampf(vy / 7.0, -1.0, 1.0)
			var fall := clampf(-vy / 14.0, 0.0, 1.0)
			lleg = lerpf(0.35, 0.75, maxf(up, 0.0)) - fall * 0.2
			rleg = lerpf(-0.1, 0.25, maxf(up, 0.0)) + fall * 0.15
			kl = lerpf(0.6, 1.3, maxf(up, 0.0)) - fall * 0.3
			kr = lerpf(0.35, 0.9, maxf(up, 0.0)) - fall * 0.15
			la = 0.5 + fall * 0.6 + sin(_t * 9.0) * 0.12 * fall
			ra = 0.3 + fall * 0.8 - sin(_t * 8.0) * 0.12 * fall
			arm_side = 0.45 + fall * 0.55
			bw = -0.5 - fall * 0.6
			spread = 0.08 + fall * 0.06
			el = -0.5
			er = -0.4
			lean_t = 0.12 - up * 0.08 + clampf(acc.x * 0.015, -0.2, 0.2)
			hip_y = 0.95
		"hook":
			# висит на тросе: тело маятником отстаёт от рывков, ноги волочатся
			lleg = 0.45 + clampf(-acc.x * 0.012, -0.3, 0.3)
			rleg = 0.2 + clampf(-acc.x * 0.012, -0.3, 0.3)
			kl = 0.8
			kr = 1.1
			la = 2.7
			ra = 0.6
			arm_side = 0.4
			bw = -1.6
			el = -0.15
			er = -0.8
			lean_t = 0.25 + clampf(acc.x * 0.02, -0.4, 0.4)
			bank_t = clampf(-acc.y * 0.02, -0.4, 0.4)
		"climb":
			phase += dt * 7.0
			var cs := sin(phase)
			la = 2.55 + cs * 0.45
			ra = 2.55 - cs * 0.45
			el = -0.5 - maxf(0.0, cs) * 0.6
			er = -0.5 - maxf(0.0, -cs) * 0.6
			lleg = 0.55 + cs * 0.4
			rleg = 0.55 - cs * 0.4
			kl = 1.1 + maxf(0.0, cs) * 0.6
			kr = 1.1 + maxf(0.0, -cs) * 0.6
			lean_t = -0.08
			bank_t = cs * 0.05
			arm_side = 0.2
			bw = -99.0
		"swim":
			phase += dt * 4.2
			la = 2.0 + sin(phase) * 1.1
			ra = 2.0 - sin(phase) * 1.1
			lleg = sin(phase * 2.0) * 0.25
			rleg = -sin(phase * 2.0) * 0.25
			kl = 0.35 + sin(phase * 2.0) * 0.25
			kr = 0.35 - sin(phase * 2.0) * 0.25
			hip_lean = 1.15
			bw = -99.0
			lean_t = 0.0
			hip_y = 0.5
		"sit":
			lleg = 1.5
			rleg = 1.5
			kl = 1.5
			kr = 1.5
			hip_y = 0.45
			bw = -99.0
			lean_t = 0.05
		"dead":
			hip_lean = -1.5
			hip_y = 0.2
			lean_t = 0.0
			kl = 0.3
			kr = 0.0
			bw = -99.0
	# --- удар: замах с переносом веса, рез с доворотом корпуса, возврат ---
	var fa := minf(1.0, dt * 14.0)
	var atk_dip := 0.0
	var spin := 0.0
	var wpn_x := -99.0           # угол оружия в правой руке (-99 — как клинки в покое)
	aim_t = maxf(0.0, aim_t - dt)
	var gun := weapon_id in GUNS
	if aim_t > 0.0 and atk_t <= 0.0 and gun and state in ["idle", "walk", "run", "air"]:
		# держит ружьё на прицеле: правая рука вперёд, левая поддерживает ствол
		ra = 1.5
		ya_r = 0.05
		er = -0.05
		la = 1.38
		ya_l = 0.55
		el = -0.7
		arm_side = 0.06
		wpn_x = -PI * 0.5
		tw = 0.25
	if atk_t > 0.0:
		atk_t = maxf(0.0, atk_t - dt)
		var k := 1.0 - atk_t / atk_dur
		var back := smoothstep(0.72, 1.0, k)
		match atk_kind:
			"spin":
				# круговой удар: всё тело проворачивается, руки с оружием в стороны
				spin = smoothstep(0.08, 0.8, k) * TAU * atk_side
				la = 1.45 * (1.0 - back)
				ra = 1.45 * (1.0 - back)
				arm_side = 1.1 * (1.0 - back) + 0.08
				el = -0.1
				er = -0.1
				lean_t += 0.22 * sin(k * PI)
				atk_dip = 0.1 * sin(k * PI)
				wpn_x = -1.25
				spread = 0.12
			"heavy":
				# двуручный: замах из-за плеча, тяжёлый косой рез сверху вниз через всё тело
				var wind := smoothstep(0.0, 0.38, k)
				var cut := smoothstep(0.36, 0.56, k)
				var up := lerpf(lerpf(0.9, 2.7, wind), 0.35, cut) * (1.0 - back) + 0.1 * back
				var yy := lerpf(lerpf(0.0, 0.6, wind), -0.7, cut) * (1.0 - back)
				ra = up
				la = up - 0.1
				ya_r = yy
				ya_l = yy + 0.5
				el = -0.6
				er = -0.25
				arm_side = 0.05
				tw = lerpf(lerpf(0.0, 0.75, wind), -0.6, cut) * (1.0 - back)
				lean_t += lerpf(-0.1 * wind, 0.4, cut) * (1.0 - back)
				atk_dip = (0.04 * wind + 0.1 * cut) * (1.0 - back)
				wpn_x = -1.25
				spread = 0.12
			"thrust":
				# укол: рука отводится назад, корпус закручивается — и резкий выпад вперёд
				var wind := smoothstep(0.0, 0.35, k)
				var hit := smoothstep(0.33, 0.5, k)
				ra = lerpf(lerpf(0.4, 0.9, wind), 1.55, hit) * (1.0 - back * 0.7)
				er = lerpf(lerpf(-0.2, -1.5, wind), 0.0, hit)
				la = lerpf(0.9, 1.3, hit)
				ya_l = 0.5
				el = -0.6
				tw = lerpf(lerpf(0.0, 0.55, wind), -0.45, hit) * (1.0 - back)
				lean_t += lerpf(-0.05 * wind, 0.35, hit) * (1.0 - back)
				atk_dip = 0.07 * hit * (1.0 - back)
				wpn_x = -PI * 0.5
				spread = 0.14
			"shoot":
				# выстрел: отдача подбрасывает руки и толкает плечо назад
				var kick := exp(-k * 9.0) * (1.0 - smoothstep(0.0, 0.05, k) * 0.0)
				ra = 1.5 + kick * 0.45
				la = 1.38 + kick * 0.35
				ya_l = 0.55
				el = -0.7
				er = -0.05
				arm_side = 0.06
				tw = 0.25 + kick * 0.25
				lean_t -= kick * 0.18
				wpn_x = -PI * 0.5
			"throw":
				# бросок: замах за голову, хлёст вперёд всем корпусом
				var wind := smoothstep(0.0, 0.35, k)
				var rel := smoothstep(0.33, 0.55, k)
				ra = lerpf(lerpf(0.5, 2.8, wind), 1.0, rel) * (1.0 - back * 0.6)
				er = lerpf(lerpf(-0.3, -1.6, wind), -0.1, rel)
				la = lerpf(0.4, 1.0, wind) * (1.0 - rel * 0.5)
				tw = lerpf(lerpf(0.0, 0.7, wind), -0.55, rel) * (1.0 - back)
				lean_t += lerpf(-0.12 * wind, 0.3, rel) * (1.0 - back)
				wpn_x = -1.0
			_:
				# замах (0–.3): корпус уводит назад, таз садится; рез (.3–.5) — резко; дальше — проводка и возврат
				var wind := smoothstep(0.0, 0.3, k)
				var sweep := smoothstep(0.28, 0.5, k)
				var y := lerpf(lerpf(0.0, 1.1, wind), -1.15, sweep) * (1.0 - back)
				var lift := lerpf(lerpf(0.9, 1.5, wind), 1.3, sweep) * (1.0 - back * 0.6)
				tw = lerpf(lerpf(0.0, 0.7, wind), -0.65, sweep) * (1.0 - back) * atk_side
				lean_t += lerpf(-0.06 * wind, 0.26, sweep) * (1.0 - back)
				atk_dip = (0.05 * wind + 0.05 * sweep) * (1.0 - back)
				spread = 0.09
				if atk_side > 0 or weapon_id != "blades":
					ra = lift
					ya_r = y
					la = 0.9
					ya_l = -0.25
				else:
					la = lift
					ya_l = -y
					ra = 0.9
					ya_r = 0.25
				el = -0.25
				er = -0.25
				wpn_x = -1.25
		if atk_kind != "slash" and atk_kind != "shoot": arm_side = maxf(arm_side, 0.05)
		fa = minf(1.0, dt * 30.0)
	var look_y: float = _spr("look", clampf(yr * 0.13, -0.55, 0.55) + _look * idle * (1.0 - smoothstep(0, 0.2, _speech)), 35.0, 0.82, dt)
	if is_hero and ground and atk_t <= 0.0:
		tw += (0.035 + 0.084 * free) * g * cos(phase - 0.3)
		if weapon_id in TWO_HANDED: tw *= 0.80 + 0.2 * free
	var gesture: float = _gesture_weight(dt, idle + (1.0 if state == "sit" else 0.0))
	if gesture > 0.0:
		var raise: float = 0.0
		var fold: float = 0.0
		var across: float = 0.0
		match _gesture:
			1: # Открытая ладонь и кивок во время реплики
				raise = 0.37 + 0.11 * sin(_gesture_age * 7.0)
				fold = 1.31
				across = -0.23
				head_x -= 0.13 * gesture * sin(_gesture_age * 5.0)
			2: # Поправляет ворот
				raise = 0.91
				fold = 2.36
				across = 0.58
				head_x -= 0.18 * gesture
			3: # Кладёт руку на пояс, переносит вес
				raise = -0.37
				fold = 1.47
				across = 0.6
				arm_side += 0.23 * gesture
				sway += 0.039 * _gesture_side * gesture
			4: # Оглядывается, плечи следуют за головой
				fold = 0.31
				tw += 0.24 * _gesture_side * gesture
				look_y += 0.54 * _gesture_side * gesture
		if _gesture_side < 0:
			la = lerpf(la, raise, gesture)
			el = lerpf(el, -fold, gesture)
			ya_l = -across * gesture
		else:
			ra = lerpf(ra, raise, gesture)
			er = lerpf(er, -fold, gesture)
			ya_r = across * gesture
	# --- пружины веса ---
	var lean := _spr("lean", lean_t, 70.0, 0.55, dt)
	var bank := _spr("bank", bank_t, 40.0, 0.9, dt)
	# плечи держат направление: корпус сразу гасит поворот таза (без пружины — она входила
	# в резонанс с шагом и плечи мотались не в такт). У героя с оружием руки не машут — плечи ровнее.
	var calm := 0.9 if is_hero and ground else 0.75
	var tws := _spr("tw", tw, 260.0, 0.7, dt)
	var twist := tws - pel_yaw * calm
	# На удар сначала отвечают колени, затем корпус, голова и снаряжение.
	var ticks: int = maxi(1, ceili(dt * 120.0))
	var h: float = dt / ticks
	for tick in ticks:
		_land_v -= (123.0 * _land + 15.0 * _land_v) * h
		_land = clampf(_land + _land_v * h, -0.03, 0.32)
	var compression: float = maxf(0.0, _land) if ground else 0.0
	var follow: float = _spr("impact", compression, 330.0, 0.71, dt)
	var drop: float = atk_dip + 0.013 * breath * idle
	var hy: float = _spr("hy", hip_y - drop, 400.0, 0.72, dt) if state != "dead" else lerpf(hips.position.y, hip_y, minf(1.0, dt * 6.0))
	hy += bob - compression
	lean += follow * 1.68 + 0.65 * atk_dip
	head_x -= follow * 0.43
	if ground and weapon_id == "blades" and atk_t <= 0.0:
		bw += minf(0.54, 2.9 * compression + 1.6 * follow) * (1.0 - g)
	la += compression * 2.5
	ra += compression * 2.1
	arm_side += follow * 1.72
	var f: float = minf(1.0, dt * 16.0)
	if not ground:
		leg_l.rotation.x = lerpf(leg_l.rotation.x, lleg, f)
		leg_r.rotation.x = lerpf(leg_r.rotation.x, rleg, f)
		leg_l.rotation.z = lerpf(leg_l.rotation.z, -spread, f)
		leg_r.rotation.z = lerpf(leg_r.rotation.z, spread, f)
		leg_l.rotation.y = lerpf(leg_l.rotation.y, 0.0, f)
		leg_r.rotation.y = lerpf(leg_r.rotation.y, 0.0, f)
		knee_l.rotation.x = lerpf(knee_l.rotation.x, -kl, f)
		knee_r.rotation.x = lerpf(knee_r.rotation.x, -kr, f)
		for foot: Foot in [_left, _right]:
			var angle: float = 0.0
			if state == "air": angle = -0.35 * smoothstep(-6.0, 3.0, vy)
			if state == "swim" or state == "hook": angle = -0.38
			foot.ankle.rotation = foot.ankle.rotation.lerp(Vector3(angle, 0, 0), f)
	arm_l.rotation.x = lerpf(arm_l.rotation.x, la, fa)
	arm_r.rotation.x = lerpf(arm_r.rotation.x, ra, fa)
	arm_l.rotation.y = lerpf(arm_l.rotation.y, ya_l, fa)
	arm_r.rotation.y = lerpf(arm_r.rotation.y, ya_r, fa)
	arm_l.rotation.z = lerpf(arm_l.rotation.z, -arm_side - bank * 0.3, fa)
	arm_r.rotation.z = lerpf(arm_r.rotation.z, arm_side - bank * 0.3, fa)
	elbow_l.rotation.x = lerpf(elbow_l.rotation.x, -el, f)
	elbow_r.rotation.x = lerpf(elbow_r.rotation.x, -er, f)
	# таз несёт ноги; корпус наклоняется сам, ноги остаются под телом
	hips.rotation.x = lerpf(hips.rotation.x, -hip_lean, minf(1.0, dt * 6.0))
	hips.rotation.y = pel_yaw + spin
	hips.rotation.z = pel_roll + bank * 0.35
	hips.position.y = hy
	hips.position.x = sway
	hips.position.z = compression * 0.51
	if ground:
		var cycle: float = phase / TAU
		_left.place(cycle, stride, pace, g, spread, travel, turn, left_step)
		_right.place(fposmod(cycle + 0.5, 1.0), stride, pace, g, spread, travel, turn, right_step)
		hips.position.y = minf(hy, minf(_left.height_limit(hips), _right.height_limit(hips)))
		_left.solve(hips)
		_right.solve(hips)
	if skirt:
		var swing: float = leg_l.rotation.x + leg_r.rotation.x
		if state != "sit": swing += 0.5 * (knee_l.rotation.x + knee_r.rotation.x)
		skirt.rotation.x = swing * 0.46
	torso.rotation.x = -lean - breath * 0.018 * idle
	torso.rotation.y = twist
	torso.rotation.z = bank * 0.65 - pel_roll * 0.8
	# голова держит горизонт и смотрит туда, куда поворачиваем
	head.rotation.x = _spr("hx", lean * 0.7 + head_x - bob * 0.8, 120.0, 0.7, dt)
	head.rotation.y = look_y - tws * 0.6 - pel_yaw * (1.0 - calm)
	head.rotation.z = -bank * 0.5 - torso.rotation.z * 0.5
	# при ударе рабочий клинок разворачивается вдоль руки и режет горизонтально
	if wpn:
		var wx := wpn_x if wpn_x > -50.0 else (bw - (arm_r.rotation.x + elbow_r.rotation.x + torso.rotation.x) * bc if bw > -50.0 else 0.0)
		wpn.rotation.x = lerpf(wpn.rotation.x, wx, fa)
		_carry_pose.apply(self, dt, state, g, r, _carry_lag)
		_place_prop(wpn, 1.0, smoothstep(0.0,1.0,stow_mix), ground)
	if blade_r and weapon_id == "blades":
		# клинок держит свой угол к земле независимо от маха руки (кисть доворачивает), а в ударе
		# рабочий разворачивается вдоль руки и режет горизонтально
		var br := -1.25 if atk_t > 0.0 and atk_side > 0 else (bw - (arm_r.rotation.x + elbow_r.rotation.x + torso.rotation.x) * bc if bw > -50.0 else 0.0)
		var bll := -1.25 if atk_t > 0.0 and atk_side < 0 else (bw - (arm_l.rotation.x + elbow_l.rotation.x + torso.rotation.x) * bc if bw > -50.0 else 0.0)
		blade_r.rotation.x = lerpf(blade_r.rotation.x, br, fa)
		blade_l.rotation.x = lerpf(blade_l.rotation.x, bll, fa)
		_place_prop(blade_l,-1.0,smoothstep(0.0,1.0,stow_mix),ground)
		_place_prop(blade_r,1.0,smoothstep(0.0,1.0,stow_mix),ground)
	if cape:
		# плащ отлетает назад, сильнее в полёте и на тросе; при торможении захлёстывает вперёд
		var flow := clampf(speed / 12.0, 0.0, 1.0) * (1.35 if state in ["air", "hook", "glide"] else 1.0)
		var cb: float = 0.05 + follow * 1.25 + flow * 1.1 + clampf(acc.x * 0.03, -0.25, 0.3) + clampf(-vy * 0.02, -0.2, 0.35)
		cape_bend = _spr("cape", cb, 18.0, 0.35, dt)
		cape_wave += dt * (3.0 + speed * 0.6)
		if _cape_material:
			_cape_material.set_shader_parameter("motion", Vector2(cape_bend, cape_wave))
		else:
			_cape_build()

# ---------- плащ ----------
# верхние ряды держатся за плечи: [y, z середины, полуширина, обхват, угол охвата]
const CAPE_TOP := [[0.6, 0.05, 0.068, 0.05, 1.6], [0.565, 0.1, 0.16, 0.098, 1.5], [0.49, 0.252, 0.254, 0.14, 1.3], [0.41, 0.33, 0.282, 0.14, 1.2]]
const CAPE_LOW := 8          # рядов ниже лопаток
const CAPE_STEP := 0.1       # длина ряда, м
const CAPE_COLS := 10

func _cape_grid() -> Array:
	var g: Array = []
	for r in CAPE_TOP:
		var row: Array[Vector3] = []
		for i in CAPE_COLS + 1:
			var a: float = lerpf(-r[4], r[4], float(i) / CAPE_COLS)
			row.append(Vector3(sin(a) * r[2], r[0], r[1] - (1.0 - cos(a)) * r[3]))
		g.append(row)
	var c := Vector3(0, CAPE_TOP[3][0], CAPE_TOP[3][1])
	for j in CAPE_LOW:
		var t := float(j + 1) / CAPE_LOW
		var ph := cape_bend * (0.35 + 0.65 * t) + sin(cape_wave - j * 0.8) * 0.12 * cape_bend * t
		var down := Vector3(0, -cos(ph), sin(ph))
		var inward := Vector3(0, -sin(ph), -cos(ph))
		c += down * CAPE_STEP
		var w: float = lerpf(0.282, 0.324, t)
		var d := lerpf(0.14, 0.12, t)
		var row2: Array[Vector3] = []
		for i in CAPE_COLS + 1:
			var a2 := lerpf(-1.2, 1.2, float(i) / CAPE_COLS)
			var sway := sin(cape_wave * 1.3 + a2 * 2.0 - j * 0.5) * 0.015 * cape_bend * t
			row2.append(c + Vector3(sin(a2) * w, 0, 0) + inward * ((1.0 - cos(a2)) * d + sway + sin(a2*12.0+0.4*t)*0.017*t) + Vector3.UP*0.04*t*t*a2*a2)
		g.append(row2)
	return g

func _cape_build() -> void:
	var g := _cape_grid()
	var nr := g.size()
	var nrm: Array = []
	for j in nr:
		var row: Array[Vector3] = []
		for i in CAPE_COLS + 1:
			var du: Vector3 = g[j][mini(i + 1, CAPE_COLS)] - g[j][maxi(i - 1, 0)]
			var dv: Vector3 = g[mini(j + 1, nr - 1)][i] - g[maxi(j - 1, 0)][i]
			var n := du.cross(dv).normalized()
			# наружу — от тела, назад
			var p: Vector3 = g[j][i]
			if n.dot(p - Vector3(0, p.y, -0.05)) < 0.0: n = -n
			row.append(n)
		nrm.append(row)
	cape_im.clear_surfaces()
	cape_im.surface_begin(Mesh.PRIMITIVE_TRIANGLES, mat())
	var outc := Color(cape_color.r, cape_color.g, cape_color.b, 1.0)
	var inc := Color(cape_color.r * 0.7, cape_color.g * 0.7, cape_color.b * 0.7, 1.0)
	for j in nr - 1:
		for i in CAPE_COLS:
			var q := [[j, i], [j, i + 1], [j + 1, i + 1], [j, i], [j + 1, i + 1], [j + 1, i]]
			for side in 2:
				var order := q if side == 0 else [q[0], q[2], q[1], q[3], q[5], q[4]]
				var fabric: Color = outc if side == 0 else inc
				if j == nr-2 or i == 0 or i == CAPE_COLS-1:
					fabric = fabric.darkened(0.18)
				cape_im.surface_set_color(fabric)
				for v in order:
					var n2: Vector3 = nrm[v[0]][v[1]]
					cape_im.surface_set_normal(n2 if side == 0 else -n2)
					cape_im.surface_add_vertex(g[v[0]][v[1]])
	if is_hero:
		# знак отряда Стрижей на спине: два крыла и хвост
		var e := Color.html("#e8dfc8")
		cape_im.surface_set_color(e)
		var tris := [[[0.0, 5.0], [-0.42, 5.55], [-0.08, 6.2]], [[0.0, 5.0], [0.08, 6.2], [0.42, 5.55]], [[-0.05, 5.9], [0.05, 5.9], [0.0, 6.9]]]
		for t3 in tris:
			for ord in [[0, 1, 2], [0, 2, 1]]:
				for vi in ord:
					var pn := _cape_at(g, nrm, t3[vi][0], t3[vi][1])
					cape_im.surface_set_normal(pn[1])
					cape_im.surface_add_vertex(pn[0] + pn[1] * 0.006)
	cape_im.surface_end()

## точка плаща по доле ширины u (-1..1) и дробному номеру ряда v
func _cape_at(g: Array, nrm: Array, u: float, v: float) -> Array:
	var x := (u * 0.5 + 0.5) * CAPE_COLS
	var i := clampi(int(x), 0, CAPE_COLS - 1)
	var j := clampi(int(v), 0, g.size() - 2)
	var fx: float = x - i
	var fy := v - j
	var p: Vector3 = (g[j][i] as Vector3).lerp(g[j][i + 1], fx).lerp((g[j + 1][i] as Vector3).lerp(g[j + 1][i + 1], fx), fy)
	var n: Vector3 = (nrm[j][i] as Vector3).lerp(nrm[j][i + 1], fx).lerp((nrm[j + 1][i] as Vector3).lerp(nrm[j + 1][i + 1], fx), fy).normalized()
	return [p, n]
