extends Node3D
## Человечек из простых фигур: ноги, тело, руки, голова, плащ. Лицом к -Z.
## Позы: стоит, идёт, бежит, в воздухе, на тросе, лезет, бьёт, плывёт, сидит.

var look: Dictionary = {}
var is_hero := false
var kid := false
var hips: Node3D
var torso: Node3D
var head: Node3D
var leg_l: Node3D
var leg_r: Node3D
var arm_l: Node3D
var arm_r: Node3D
var cape: Node3D
var cape_im: ImmediateMesh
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
var weapon_id := "blades"
var wpn: Node3D = null    # оружие в правой руке (кроме парных клинков)
var _wpn_nodes := {}
const TWO_HANDED := ["great", "hammer", "scythe", "spear", "shotgun", "musket", "crossbow"]
const GUNS := ["crossbow", "shotgun", "musket"]

static var _mat: ShaderMaterial

static func mat() -> ShaderMaterial:
	if _mat == null:
		_mat = ShaderMaterial.new()
		_mat.shader = load("res://shaders/toon.gdshader")
		_mat.set_shader_parameter("surf", G.surf)
		_mat.set_shader_parameter("soft", 1.0)
	return _mat

func setup(l: Dictionary, hero := false, child := false) -> void:
	look = l
	is_hero = hero
	kid = child
	var skin := Color.html(l.get("skin", "#f1c7a0"))
	var hair := Color.html(l.get("hair", "#5a3a2a"))
	var cloth := Color.html(l.get("cloth", "#7a8f5a"))
	var pants := Color.html(l.get("pants", "#3d4a5a"))
	var boots := Color.html("#3a2a22")
	var leather := Color.html("#4f3122")
	var metal := Color.html("#5b5f6b")
	var steel := Color.html("#dfe3ee")
	var dark := Color.html("#2a2236")
	var hat := String(l.get("hat", "none"))
	var apron := hat == "apron"
	var fem: bool = l.get("female", false)
	var sd0: int = int(l.get("seed", 7))
	var grey := absf(hair.r - hair.g) < 0.05 and absf(hair.g - hair.b) < 0.05 and hair.v > 0.45
	var beard := not fem and not child and not hero and (grey or sd0 % 3 == 0)
	var iris: Color = [Color.html("#5a3a24"), Color.html("#3f6f9a"), Color.html("#4f6e3a"), Color.html("#6b6f74")][sd0 % 4]
	var lip := skin.lerp(Color(0.74, 0.38, 0.36), 0.3 + (0.2 if fem else 0.0))
	var shirt := Color.html("#e8dfc8")
	var sleeve := cloth.darkened(0.05)
	var k: MeshKit
	hips = _node(self, Vector3(0, 0.95, 0))
	torso = _node(hips, Vector3.ZERO)
	# туловище одним гладким телом: таз, талия, грудь, плечи, основание шеи
	var sh := 0.86 if fem else 1.0     # ширина плеч
	var hp := 1.08 if fem else 1.0     # ширина бёдер
	var wa := 0.84 if fem else 1.0     # талия
	var rings := [
		[Vector3(0, -0.1, 0.0), 0.0, 0.0, 0.0],
		[Vector3(0, -0.085, 0.0), 0.11 * hp, 0.07, 0.08],
		[Vector3(0, -0.02, 0.0), 0.172 * hp, 0.1, 0.12 * hp],
		[Vector3(0, 0.08, 0.0), 0.165 * (hp + wa) * 0.5, 0.1, 0.1],
		[Vector3(0, 0.19, 0.0), 0.152 * wa, 0.092, 0.088],
		[Vector3(0, 0.3, -0.005), 0.165 * sh, 0.108, 0.094],
		[Vector3(0, 0.4, -0.005), 0.182 * sh, 0.118, 0.1],
		[Vector3(0, 0.48, 0.0), 0.2 * sh, 0.1, 0.096],
		[Vector3(0, 0.555, 0.008), 0.15 * sh, 0.078, 0.082],
		[Vector3(0, 0.6, 0.012), 0.07, 0.056, 0.058],
		[Vector3(0, 0.625, 0.012), 0.0, 0.0, 0.0]]
	var shirt_front := is_hero
	k = MeshKit.new()
	var _lf0 := func(u: float, t: float) -> Color:
		if t < 2.6: return pants
		if shirt_front and t > 3.1 and t < 7.6 and (u < 0.07 or u > 0.93): return shirt
		return cloth
	k.loft(rings, _lf0, 20, 3)
	# пояс с пряжкой
	k.loft([[Vector3(0, 0.045, 0), 0.176 * (hp + wa) * 0.5, 0.108, 0.112], [Vector3(0, 0.1, 0), 0.172 * (hp + wa) * 0.5, 0.106, 0.108]], leather, 20, 1)
	k.box(Vector3(0, 0.05, -0.112), Vector3(0.06, 0.055, 0.016), Color.html("#c9a86a"))
	if fem:
		# грудь под одеждой
		for sd: float in [-1.0, 1.0]:
			k.ell(Vector3(sd * 0.052, 0.365, -0.07), Vector3(0.055, 0.05, 0.048), Basis(Vector3.UP, sd * 0.25), cloth, 3)
	# ворот
	k.loft([[Vector3(0, 0.565, 0.01), 0.088, 0.068, 0.072], [Vector3(0, 0.605, 0.014), 0.064, 0.058, 0.06]], cloth.darkened(0.15), 16, 1)
	if apron and fem and not is_hero:
		# фартук поверх юбки: нагрудник и подол
		k.sheet(Vector3(-0.09, 0.4, -0.122), Vector3(0.09, 0.4, -0.122), Vector3(0.12, 0.1, -0.118), Vector3(-0.12, 0.1, -0.118), shirt)
		k.sheet(Vector3(-0.13, 0.1, -0.118), Vector3(0.13, 0.1, -0.118), Vector3(0.2, -0.56, -0.262), Vector3(-0.2, -0.56, -0.262), shirt)
	elif apron:
		k.sheet(Vector3(-0.15, 0.38, -0.118), Vector3(0.15, 0.38, -0.118), Vector3(0.19, -0.34, -0.15), Vector3(-0.19, -0.34, -0.15), shirt)
	if fem and not is_hero:
		# юбка до середины голени, расширяется книзу
		k.loft([[Vector3(0, 0.1, 0), 0.172 * (hp + wa) * 0.5, 0.104, 0.106], [Vector3(0, -0.05, 0), 0.2, 0.135, 0.15],
			[Vector3(0, -0.35, 0), 0.25, 0.2, 0.2], [Vector3(0, -0.62, 0), 0.28, 0.24, 0.23]], pants, 20, 2)
	if is_hero:
		# ремни УПМ крест-накрест по груди и спине
		for sd: float in [-1.0, 1.0]:
			k.beam(Vector3(sd * 0.15, 0.53, -0.088), Vector3(sd * 0.03, 0.33, -0.126), 0.032, 0.01, leather)
			k.beam(Vector3(sd * 0.03, 0.33, -0.126), Vector3(-sd * 0.1, 0.1, -0.11), 0.032, 0.01, leather)
			k.beam(Vector3(sd * 0.15, 0.53, 0.085), Vector3(-sd * 0.1, 0.1, 0.112), 0.032, 0.01, leather)
		k.box(Vector3(0, 0.33, -0.13), Vector3(0.045, 0.045, 0.012), metal)
	_add(torso, k)
	head = _node(torso, Vector3(0, 0.62, 0))
	k = MeshKit.new()
	# шея
	var nr := 0.041 if fem else 0.048
	k.loft([[Vector3(0, -0.1, 0.01), nr * 1.25, nr * 1.1, nr * 1.2], [Vector3(0, -0.02, 0.008), nr, nr * 0.95, nr],
		[Vector3(0, 0.06, 0.0), nr * 0.95, nr * 0.9, nr], [Vector3(0, 0.12, 0.0), nr * 0.9, nr * 0.85, nr * 0.9]], skin, 12, 2)
	var hc := Vector3(0, 0.112, 0.0)      # центр черепа
	var hf := _head_fn(fem)
	k.surf(func(u: float, v: float) -> Vector3: return hc + hf.call(u, v), 44, 34, skin)
	# глаза: белок, радужка, зрачок, блик; верхнее веко с ресницами, нижнее веко
	for sd: float in [-1.0, 1.0]:
		var ex := sd * 0.031
		var ey := 0.012
		var fz := _face_z(ex, ey, fem)
		var ec := hc + Vector3(ex, ey, fz + 0.0072)
		k.ell(ec, Vector3(0.0142, 0.0124, 0.0132), Basis(), Color(0.95, 0.94, 0.91), 2)
		k.ell(ec + Vector3(0, 0.0005, -0.0119), Vector3(0.0074, 0.0076, 0.0028), Basis(), iris, 1)
		k.ell(ec + Vector3(0, 0.0005, -0.0143), Vector3(0.0034, 0.0036, 0.0011), Basis(), Color(0.06, 0.05, 0.06), 1)
		k.ell(ec + Vector3(sd * 0.0025, 0.0032, -0.0152), Vector3(0.0014, 0.0014, 0.0006), Basis(), Color.WHITE, 0)
		k.ell(ec + Vector3(0, 0.0088, -0.0016), Vector3(0.0162, 0.0078, 0.0144), Basis(Vector3(1, 0, 0), 0.25), skin.darkened(0.04), 2)
		k.ell(ec + Vector3(sd * 0.001, 0.0062, -0.0124), Vector3(0.0152, 0.0017 + (0.0006 if fem else 0.0), 0.0032), Basis(Vector3(0, 0, 1), -sd * 0.12), Color(0.12, 0.08, 0.08), 1)
		# бровь
		var bp: Array = []
		for t3: float in [0.0, 0.5, 1.0]:
			var bx := sd * lerpf(0.014, 0.05, t3)
			var by := 0.034 + 0.006 * sin(t3 * PI) - 0.004 * t3
			bp.append(hc + Vector3(bx, by, _face_z(bx, by, fem) - 0.0025))
		k.curve(bp, 0.0042 if not fem else 0.003, 0.0022, hair.darkened(0.15), 4)
		# ухо: раковина и тёмная впадина
		var ea := hc + Vector3(sd * 0.081, -0.006, 0.01)
		k.ell(ea, Vector3(0.011, 0.03, 0.019), Basis(Vector3.UP, sd * 0.45), skin.darkened(0.04), 1)
		k.ell(ea + Vector3(sd * 0.005, 0.002, -0.002), Vector3(0.006, 0.019, 0.011), Basis(Vector3.UP, sd * 0.45), skin.darkened(0.25), 1)
		# крыло носа
		k.ell(hc + Vector3(sd * 0.0075, -0.0305, _face_z(sd * 0.0075, -0.0305, fem) + 0.0028), Vector3(0.003, 0.0018, 0.0026), Basis(), skin.darkened(0.4), 0)
	# губы и линия рта
	var mz := _face_z(0.0, -0.053, fem)
	k.ell(hc + Vector3(0, -0.0505, mz + 0.0042), Vector3(0.0165, 0.0042, 0.006), Basis(), lip.lerp(skin, 0.3), 1)
	k.ell(hc + Vector3(0, -0.0592, _face_z(0.0, -0.06, fem) + 0.0042), Vector3(0.0145, 0.005, 0.0062), Basis(), lip, 1)
	k.ell(hc + Vector3(0, -0.0548, mz + 0.0002), Vector3(0.0158, 0.0008, 0.0026), Basis(), lip.darkened(0.4), 1)
	# волосы: шапка по черепу; линия роста у лба, на висках и на затылке
	if hat != "straw":
		var cut := 0.29 if fem else 0.3
		var nape := 0.78 if fem else 0.72
		var _lf1 := func(u: float, v: float) -> Vector3:
			var s := u * 2.0 - 1.0
			var th := PI * s
			var lim := PI * (lerpf(cut, nape, smoothstep(0.0, 1.0, absf(s))) + 0.025 * sin(th * 5.0 + 1.0) * (1.0 - absf(s)))
			var ph := v * lim
			var p: Vector3 = _head_pt(th, ph, fem)
			var dir := p.normalized()
			var thick := (0.012 + 0.0025 * sin(th * 11.0 + ph * 4.0)) * (0.3 + 0.7 * smoothstep(1.0, 0.7, v))
			return hc + p + dir * thick
		k.surf(_lf1, 40, 14, hair)
		if fem:
			# длинные волосы: занавесь от висков за спину
			var ln := 0.1 + float(sd0 % 3) * 0.05
			var _lf2 := func(u: float, v: float) -> Vector3:
				var th := PI * lerpf(0.56, 1.44, u)
				var top: Vector3 = _head_pt(th, PI * 0.52, fem)
				var dir := Vector3(top.x, 0.0, top.z).normalized()
				var y := lerpf(top.y, top.y - ln - 0.06, v)
				var r := Vector3(top.x, 0.0, top.z).length() + 0.016 + 0.02 * v + 0.003 * sin(th * 9.0)
				var back := maxf(0.0, cos(th - PI)) * 0.05 * v
				return hc + Vector3(dir.x * r, y, dir.z * r + back)
			k.surf(_lf2, 26, 8, hair, true, false)
	if beard:
		# борода по нижней части лица и усы
		var _lf3 := func(u: float, v: float) -> Vector3:
			var th := PI * lerpf(-0.48, 0.48, u)
			var ph := PI * lerpf(0.66, 0.97, v)
			var p: Vector3 = _head_pt(th, ph, fem)
			var w := smoothstep(0.6, 0.75, ph / PI)
			return hc + p + p.normalized() * (0.003 + 0.009 * w)
		k.surf(_lf3, 22, 10, hair, true, false)
		for sd: float in [-1.0, 1.0]:
			k.curve([hc + Vector3(0, -0.041, mz - 0.006), hc + Vector3(sd * 0.018, -0.045, mz - 0.002), hc + Vector3(sd * 0.026, -0.058, mz + 0.004)], 0.0055, 0.003, hair.darkened(0.05), 4)
	# головные уборы
	if hat == "kerchief":
		var kc := Color.html("#c8322b")
		var _lf4 := func(u: float, v: float) -> Vector3:
			var s := u * 2.0 - 1.0
			var p: Vector3 = _head_pt(PI * s, v * PI * lerpf(0.28, 0.6, absf(s)), fem)
			return hc + p * 1.06 + p.normalized() * 0.01
		k.surf(_lf4, 32, 10, kc)
		k.ell(hc + Vector3(0, -0.02, 0.1), Vector3(0.03, 0.03, 0.02), Basis(), kc.darkened(0.1), 1)
		k.sheet(hc + Vector3(-0.015, -0.03, 0.1), hc + Vector3(0.015, -0.03, 0.1), hc + Vector3(0.03, -0.09, 0.115), hc + Vector3(-0.02, -0.08, 0.11), kc)
	elif hat == "hood":
		# капюшон открывает лицо
		var hcol := cloth.darkened(0.2)
		var _lf5 := func(u: float, v: float) -> Vector3:
			var s := u * 2.0 - 1.0
			var th := PI * s
			var lim := PI * lerpf(0.3, 0.98, smoothstep(0.26, 0.46, absf(s)))
			var p: Vector3 = _head_pt(th, v * lim, fem)
			var drape := smoothstep(0.55, 1.0, v * lim / PI) * 0.06
			return hc + p * 1.12 + p.normalized() * 0.012 + Vector3(0, -drape, 0)
		k.surf(_lf5, 36, 16, hcol, true)
		k.loft([[Vector3(0, -0.13, 0.02), 0.13 * sh, 0.1, 0.11], [Vector3(0, -0.08, 0.02), 0.09, 0.08, 0.1], [Vector3(0, -0.02, 0.03), 0.075, 0.07, 0.1]], hcol, 16, 2)
	elif hat == "cap":
		var _cap := func(u: float, v: float) -> Vector3:
			var p: Vector3 = _head_pt(PI * (u * 2.0 - 1.0), v * PI * 0.4, fem)
			return hc + p * 1.1 + p.normalized() * 0.012
		k.surf(_cap, 28, 8, Color.html("#5a6f8f"))
		k.ell(hc + Vector3(0, 0.048, -0.098), Vector3(0.07, 0.008, 0.05), Basis(Vector3(1, 0, 0), 0.12), Color.html("#3d4a5a"), 1)
	elif hat == "straw":
		var _lf6 := func(u: float, v: float) -> Vector3:
			var p: Vector3 = _head_pt(PI * (u * 2.0 - 1.0), v * PI * 0.55, fem)
			return hc + p + p.normalized() * 0.01
		k.surf(_lf6, 28, 8, hair)
		k.cyl(hc + Vector3(0, 0.055, 0), 0.24, 0.22, 0.015, Color.html("#e0c160"), 18)
		k.cyl(hc + Vector3(0, 0.065, 0), 0.1, 0.085, 0.085, Color.html("#e0c160"), 14)
		k.cyl(hc + Vector3(0, 0.068, 0), 0.1, 0.1, 0.022, Color.html("#8a5a3a"), 14)
	elif hat == "helmet":
		var _lf7 := func(u: float, v: float) -> Vector3:
			var p: Vector3 = _head_pt(PI * (u * 2.0 - 1.0), v * PI * 0.42, fem)
			return hc + p * 1.12 + p.normalized() * 0.008
		k.surf(_lf7, 28, 8, metal)
		k.cyl(hc + Vector3(0, 0.03, 0.0), 0.11, 0.11, 0.018, metal.darkened(0.2), 16)
	_add(head, k)
	var lw := 1.06 if fem else 1.0
	for sd: float in [-1.0, 1.0]:
		# нога: бедро с квадрицепсом и подколенными, колено
		var leg := _node(hips, Vector3(0.095 * sd, 0, 0))
		k = MeshKit.new()
		k.loft([[Vector3(0, 0.03, 0), 0.085 * lw, 0.085, 0.09], [Vector3(0, -0.06, -0.004), 0.092 * lw, 0.09, 0.095 * lw],
			[Vector3(0, -0.2, -0.008), 0.08 * lw, 0.082, 0.078], [Vector3(0, -0.34, -0.006), 0.066, 0.07, 0.062],
			[Vector3(0, -0.46, -0.004), 0.055, 0.058, 0.054]], pants, 14, 2)
		if is_hero:
			k.loft([[Vector3(0, -0.205, -0.006), 0.084, 0.087, 0.083], [Vector3(0, -0.24, -0.007), 0.081, 0.084, 0.08]], leather, 14, 1)
			k.loft([[Vector3(0, -0.375, -0.005), 0.067, 0.071, 0.063], [Vector3(0, -0.405, -0.005), 0.064, 0.068, 0.06]], leather, 14, 1)
		_add(leg, k)
		var knee := _node(leg, Vector3(0, -0.46, 0))
		k = MeshKit.new()
		# голень с икрой, сапог, стопа с носком и каблуком
		k.loft([[Vector3(0, 0.03, -0.004), 0.054, 0.058, 0.052], [Vector3(0, -0.06, 0.0), 0.056, 0.054, 0.066],
			[Vector3(0, -0.16, 0.0), 0.05, 0.05, 0.058], [Vector3(0, -0.26, 0.0), 0.04, 0.044, 0.042]], pants, 14, 2)
		k.loft([[Vector3(0, -0.16, 0.0), 0.06, 0.062, 0.068], [Vector3(0, -0.2, 0.0), 0.058, 0.06, 0.064],
			[Vector3(0, -0.34, 0.0), 0.05, 0.054, 0.052], [Vector3(0, -0.44, 0.0), 0.052, 0.056, 0.054]], boots, 14, 2)
		k.loft([[Vector3(0, -0.16, 0.0), 0.064, 0.066, 0.072], [Vector3(0, -0.185, 0.0), 0.062, 0.064, 0.07]], boots.lightened(0.12), 14, 1)
		k.ell(Vector3(0, -0.465, -0.065), Vector3(0.047, 0.036, 0.11), Basis(Vector3(1, 0, 0), 0.08), boots, 2)
		k.ell(Vector3(0, -0.47, 0.012), Vector3(0.044, 0.035, 0.045), Basis(), boots, 1)
		k.box(Vector3(0, -0.5, -0.05), Vector3(0.096, 0.022, 0.235), Color.html("#1f1714"))
		_add(knee, k)
		# рука: дельта, бицепс и трицепс, локоть
		var aw := 0.86 if fem else 1.0
		var arm := _node(torso, Vector3(0.235 * sd * sh, 0.5, 0))
		k = MeshKit.new()
		k.loft([[Vector3(-sd * 0.01, 0.035, 0.0), 0.0, 0.0, 0.0], [Vector3(-sd * 0.008, 0.025, 0.0), 0.045 * aw, 0.05 * aw, 0.05 * aw],
			[Vector3(0, -0.03, 0.0), 0.064 * aw, 0.062 * aw, 0.06 * aw], [Vector3(0, -0.13, -0.004), 0.054 * aw, 0.058 * aw, 0.055 * aw],
			[Vector3(0, -0.23, 0.0), 0.047 * aw, 0.047 * aw, 0.048 * aw], [Vector3(0, -0.31, 0.0), 0.043 * aw, 0.043 * aw, 0.045 * aw]], sleeve, 12, 2)
		_add(arm, k)
		var elbow := _node(arm, Vector3(0, -0.3, 0))
		k = MeshKit.new()
		# предплечье, манжета, кисть: ладонь, четыре пальца по две фаланги, большой палец
		k.loft([[Vector3(0, 0.02, 0.0), 0.043 * aw, 0.043 * aw, 0.046 * aw], [Vector3(0, -0.05, 0.0), 0.047 * aw, 0.046 * aw, 0.044 * aw],
			[Vector3(0, -0.15, 0.0), 0.037 * aw, 0.035 * aw, 0.034 * aw], [Vector3(0, -0.235, 0.0), 0.031 * aw, 0.028 * aw, 0.028 * aw]], sleeve, 12, 2)
		k.loft([[Vector3(0, -0.2, 0.0), 0.038 * aw, 0.035 * aw, 0.035 * aw], [Vector3(0, -0.245, 0.0), 0.036 * aw, 0.033 * aw, 0.033 * aw]], cloth.darkened(0.25), 12, 1)
		k.ell(Vector3(0, -0.252, 0.0), Vector3(0.024 * aw, 0.02, 0.019 * aw), Basis(), skin, 1)
		k.ell(Vector3(0, -0.29, -0.004), Vector3(0.033 * aw, 0.04, 0.015), Basis(), skin, 2)
		for f in 4:
			var fx := (float(f) - 1.5) * 0.0155 * aw
			var fl := 0.034 if f == 1 or f == 2 else 0.029
			k.curve([Vector3(fx, -0.322, -0.006), Vector3(fx, -0.322 - fl * 0.6, -0.014), Vector3(fx, -0.322 - fl, -0.03)], 0.0075 * aw, 0.0058 * aw, skin, 5)
		k.curve([Vector3(-sd * 0.024 * aw, -0.27, -0.01), Vector3(-sd * 0.034 * aw, -0.295, -0.026), Vector3(-sd * 0.03 * aw, -0.318, -0.038)], 0.0085, 0.0065, skin, 5)
		_add(elbow, k)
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
			var bl := _node(elbow, Vector3(0, -0.33, -0.03))
			k = MeshKit.new()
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
		k = MeshKit.new()
		for s2: float in [-1.0, 1.0]:
			k.cyl(Vector3(0.24 * s2, -0.12, -0.02), 0.075, 0.075, 0.06, metal, 12)
			k.cyl(Vector3(0.24 * s2, -0.06, -0.02), 0.05, 0.05, 0.02, Color.html("#c07a4a"), 10)
			k.rod(Vector3(0.24 * s2, -0.09, -0.02), Vector3(0.24 * s2, -0.09, 0.12), 0.02, metal.darkened(0.2), 6)
			k.box(Vector3(0.27 * s2, -0.5, 0.05), Vector3(0.07, 0.55, 0.16), Color.html("#3c3f48"), 0.0, false, metal)
			k.rod(Vector3(0.14 * s2, 0.02, 0.22), Vector3(0.14 * s2, 0.36, 0.2), 0.055, Color.html("#c07a4a"), 10)
			k.ell(Vector3(0.14 * s2, 0.36, 0.2), Vector3(0.055, 0.03, 0.055), Basis(), Color.html("#c07a4a"))
			k.rod(Vector3(0.14 * s2, 0.38, 0.2), Vector3(0.14 * s2, 0.43, 0.2), 0.015, metal, 6)
		k.box(Vector3(0, -0.04, 0.18), Vector3(0.2, 0.14, 0.09), metal, 0.0, false, steel)
		k.cyl(Vector3(0, -0.02, 0.24), 0.03, 0.03, 0.06, Color.html("#8a8f9b"), 8)
		_add(hips, k)
	var cape_col: String = l.get("cape", l.get("cloak", ""))
	if cape_col != "":
		# плащ — ткань, которая перестраивается каждый кадр: воротник на шее и плечах,
		# ниже ложится на баллоны, нижняя часть отлетает назад рядами
		cape = _node(torso, Vector3.ZERO)
		cape_color = Color.html(cape_col)
		cape_im = ImmediateMesh.new()
		var mi := MeshInstance3D.new()
		mi.mesh = cape_im
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		cape.add_child(mi)
		_cape_build()
	if child: scale = Vector3.ONE * 0.72

## Голова: эллипсоид черепа, вылепленный в лицо — затылок, челюсть, скулы, надбровья, глазницы, нос, губы, подбородок.
## Точка задаётся углами: th — вокруг вертикали (0 — лицо), ph — от макушки (0) до низа (PI).
const HEAD_R := Vector3(0.082, 0.114, 0.1)

static func _head_pt(th: float, ph: float, fem: bool) -> Vector3:
	var d := Vector3(sin(ph) * sin(th), cos(ph), -sin(ph) * cos(th))
	return _sculpt(Vector3(d.x * HEAD_R.x * (0.96 if fem else 1.0), d.y * HEAD_R.y, d.z * HEAD_R.z), fem)

static func _g(x: float, y: float, ax: float, ay: float, sx: float, sy: float) -> float:
	var dx := (x - ax) / sx
	var dy := (y - ay) / sy
	return exp(-(dx * dx + dy * dy))

static func _sculpt(p: Vector3, fem: bool) -> Vector3:
	var x := p.x
	var y := p.y
	var z := p.z
	var lo := smoothstep(0.0, -0.105, y)
	# затылок полнее, низ черепа сзади уходит в шею, челюсть уже
	if z > 0.0:
		z *= (1.0 + 0.1 * smoothstep(-0.04, 0.05, y)) * (1.0 - 0.5 * lo)
	x *= 1.0 - (0.3 if fem else 0.22) * lo
	if z < 0.0:
		var m := 1.0 if not fem else 0.6
		var w := smoothstep(-0.03, -0.075, z)
		var dz := 0.0
		# глазницы
		dz += 0.011 * (_g(x, y, 0.031, 0.012, 0.017, 0.012) + _g(x, y, -0.031, 0.012, 0.017, 0.012))
		# надбровья
		dz -= 0.006 * m * (_g(x, y, 0.03, 0.032, 0.028, 0.008) + _g(x, y, -0.03, 0.032, 0.028, 0.008))
		# нос: переносица → кончик, кончик шире
		var ny := clampf((0.02 - y) / 0.046, 0.0, 1.0)
		var na := (0.004 + 0.016 * ny * ny) * smoothstep(-0.042, -0.028, y) * smoothstep(0.04, 0.018, y)
		var nw := 0.0065 + 0.006 * ny
		dz -= na * exp(-(x * x) / (nw * nw)) * (0.85 if fem else 1.0)
		dz -= 0.005 * (_g(x, y, 0.011, -0.027, 0.007, 0.007) + _g(x, y, -0.011, -0.027, 0.007, 0.007))
		# скулы
		dz -= 0.007 * (_g(x, y, 0.05, -0.008, 0.02, 0.015) + _g(x, y, -0.05, -0.008, 0.02, 0.015))
		# щёки чуть впалые под скулами у мужчин
		dz += 0.003 * m * (_g(x, y, 0.048, -0.045, 0.015, 0.015) + _g(x, y, -0.048, -0.045, 0.015, 0.015))
		# морда вокруг рта и подбородок
		dz -= 0.008 * _g(x, y, 0.0, -0.055, 0.03, 0.02)
		dz -= (0.006 if fem else 0.01) * _g(x, y, 0.0, -0.092, 0.02, 0.014)
		z += dz * w
	return Vector3(x, y, z)

## z передней поверхности лица в точке (x, y) черепа
static func _face_z(x: float, y: float, fem: bool) -> float:
	var rx := HEAD_R.x * (0.96 if fem else 1.0)
	var q := clampf(1.0 - (x / rx) * (x / rx) - (y / HEAD_R.y) * (y / HEAD_R.y), 0.0, 1.0)
	return _sculpt(Vector3(x, y, -HEAD_R.z * sqrt(q)), fem).z

func _head_fn(fem: bool) -> Callable:
	return func(u: float, v: float) -> Vector3:
		# по u точки гуще спереди, где лицо
		var s := u * 2.0 - 1.0
		return _head_pt(PI * (0.5 * s + 0.5 * s * s * s), v * PI, fem)

func _node(parent: Node3D, pos: Vector3) -> Node3D:
	var n := Node3D.new()
	n.position = pos
	parent.add_child(n)
	return n

func _add(parent: Node3D, k: MeshKit) -> void:
	var mi := MeshInstance3D.new()
	mi.mesh = k.build(mat(), mat())
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mi)

const ATK := 0.42
func attack(side: float, kind := "slash", dur := ATK) -> void:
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
			_cr_bw = -1.0 * idle - 0.22 * walk - 2.62 * run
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
			_cr_el = -1.35
			_cr_yl = 0.55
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

## что держит в руке; модели строятся при первом выборе
func set_weapon(id: String) -> void:
	weapon_id = id
	if not is_hero: return
	if blade_l:
		blade_l.visible = id == "blades"
		blade_r.visible = id == "blades"
	for k in _wpn_nodes: _wpn_nodes[k].visible = false
	wpn = null
	if id == "blades": return
	if not _wpn_nodes.has(id):
		var n := _node(elbow_r, Vector3(0, -0.33, -0.03))
		var k := MeshKit.new()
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
			k.rod(Vector3(0, 0, 0.3), Vector3(0, 0, -0.98), 0.024, wood, 8)
			k.box(Vector3(0, -0.12, -1.1), Vector3(0.17, 0.3, 0.22), iron, 0.0, false, steel)
			k.box(Vector3(0, 0.18, -1.1), Vector3(0.12, 0.12, 0.16), dark)
			k.rod(Vector3(0, -0.12, -1.1), Vector3(0, -0.2, -1.1), 0.08, iron, 8)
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

# ---------- живое движение ----------
# Всё, что «весит», идёт через пружины с лёгким перехлёстом: наклон, крен, высота таза,
# поворот плеч, голова. Шаг привязан к пройденному пути — ступни не скользят.
var motion := {"acc": Vector2.ZERO, "yaw_rate": 0.0, "vy": 0.0}   # пишет player.gd: ускорение (вперёд, вбок), м/с²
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
	_land_v += clampf(impact, 0.0, 30.0) * 0.26

## state: idle walk run air hook climb swim dead sit; speed — м/с
func animate(dt: float, state: String, speed: float) -> void:
	_t += dt
	var acc: Vector2 = motion.acc
	var yr: float = motion.yaw_rate
	var vy: float = motion.vy
	var ground := state in ["idle", "walk", "run"]
	var moving := state in ["walk", "run"] and speed > 0.3
	_gait = move_toward(_gait, 1.0 if moving else 0.0, dt * (4.0 if moving else 2.5))
	var r := smoothstep(4.2, 7.6, speed)               # 0 — шаг, 1 — бег
	# фаза шага по пройденному пути: длина шага растёт со скоростью
	var stride := lerpf(0.75, 1.55, clampf(speed / 8.6, 0.0, 1.0)) * (0.8 if kid else 1.0)
	if moving: phase += speed / (2.0 * stride) * TAU * dt
	elif _gait > 0.01: phase += dt * 4.0 * _gait
	var s := sin(phase)
	var c := cos(phase)
	var g := _gait
	# --- ноги и руки в цикле шага ---
	var amp_leg := lerpf(0.42, 0.78, r) * g
	var lleg := s * amp_leg + 0.06 * g * r
	var rleg := -s * amp_leg + 0.06 * g * r
	# колено: на выносе ноги вперёд сгибается сильно (на бегу — пятка к ягодице), в опоре — чуть-чуть
	var swing_l := maxf(0.0, sin(phase + 1.3))
	var swing_r := maxf(0.0, sin(phase + 1.3 + PI))
	var kl := (0.12 + r * 0.25 + swing_l * lerpf(0.75, 1.75, r)) * g
	var kr := (0.12 + r * 0.25 + swing_r * lerpf(0.75, 1.75, r)) * g
	var amp_arm := lerpf(0.32, 0.85, r) * g
	var la := -s * amp_arm + 0.08 * r * g
	var ra := s * amp_arm + 0.08 * r * g
	var el := -(0.25 + r * 1.05 + maxf(0.0, -s) * 0.25 * (1.0 - r)) * g - 0.18 * (1.0 - g)
	var er := -(0.25 + r * 1.05 + maxf(0.0, s) * 0.25 * (1.0 - r)) * g - 0.18 * (1.0 - g)
	var arm_side := 0.07 + 0.16 * r * g
	# --- таз: качание вверх-вниз, поворот, перенос веса ---
	var hip_y := 0.95
	var bob := 0.0
	if moving:
		# шаг: ниже всего, когда ноги расставлены; бег: проседание в опоре, взлёт в полёте
		bob = lerpf(-0.035 * absf(s), 0.06 * (absf(s) - 0.55), r) - 0.05 * r
	var pel_yaw := s * lerpf(0.12, 0.1, r) * g
	var pel_roll := c * 0.045 * g * (1.0 - r * 0.5)
	var sway := c * 0.025 * g * (1.0 - r * 0.6)
	# --- покой: дыхание, перенос веса с ноги на ногу, взгляд по сторонам ---
	var idle := (1.0 - g) * (1.0 if ground else 0.0)
	var breath := sin(_t * 1.7) * 0.5 + 0.5
	sway += idle * sin(_t * 0.37) * 0.022
	pel_roll += idle * sin(_t * 0.37) * 0.03
	lleg += idle * (0.03 + sin(_t * 0.37) * 0.025)
	rleg += idle * (-0.02 - sin(_t * 0.37) * 0.025)
	kl += idle * (0.1 + maxf(0.0, -sin(_t * 0.37)) * 0.12)
	kr += idle * (0.1 + maxf(0.0, sin(_t * 0.37)) * 0.12)
	la += idle * (sin(_t * 1.7 + 0.5) * 0.025)
	ra += idle * (sin(_t * 1.7 + 0.9) * 0.025)
	_look_t -= dt
	if _look_t <= 0.0:
		_look_t = randf_range(2.5, 6.0)
		_look = randf_range(-0.6, 0.6) if randf() < 0.6 else 0.0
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
	if is_hero and ground:
		_carry(s, g, r)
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
	# --- пружины веса ---
	var lean := _spr("lean", lean_t, 70.0, 0.55, dt)
	var bank := _spr("bank", bank_t, 40.0, 0.9, dt)
	# плечи держат направление: корпус сразу гасит поворот таза (без пружины — она входила
	# в резонанс с шагом и плечи мотались не в такт). У героя с оружием руки не машут — плечи ровнее.
	var calm := 0.9 if is_hero and ground else 0.75
	var tws := _spr("tw", tw, 260.0, 0.7, dt)
	var twist := tws - pel_yaw * calm
	# приземление: таз проседает и пружинит обратно
	_land_v += (-90.0 * _land - 2.0 * sqrt(90.0) * 0.75 * _land_v) * dt
	_land = clampf(_land + _land_v * dt, -0.05, 0.42)
	var drop := maxf(0.0, _land) + atk_dip + (0.03 * breath * idle)
	var hy := _spr("hy", hip_y + bob - drop, 400.0, 0.65, dt) if state != "dead" else lerpf(hips.position.y, hip_y, minf(1.0, dt * 6.0))
	# ноги подгибаются под просевший таз, чтобы ступни остались на земле
	if ground or state == "air":
		var dd := clampf(0.95 - hy, 0.0, 0.5) if ground else 0.0
		var a := acos(clampf(1.0 - dd / 0.95, -1.0, 1.0))
		lleg += a
		rleg += a
		kl += a * 2.0
		kr += a * 2.0
		lean += a * 0.35
		# удар о землю: руки вперёд и в стороны для равновесия, корпус клюёт вперёд
		var ld := clampf(_land, 0.0, 0.42)
		la += ld * 2.2
		ra += ld * 2.0
		arm_side += ld * 1.2
		lean += ld * 1.1
	var f := minf(1.0, dt * 16.0)
	leg_l.rotation.x = lerpf(leg_l.rotation.x, lleg, f)
	leg_r.rotation.x = lerpf(leg_r.rotation.x, rleg, f)
	leg_l.rotation.z = lerpf(leg_l.rotation.z, -spread, f)
	leg_r.rotation.z = lerpf(leg_r.rotation.z, spread, f)
	knee_l.rotation.x = lerpf(knee_l.rotation.x, -kl, f)
	knee_r.rotation.x = lerpf(knee_r.rotation.x, -kr, f)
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
	torso.rotation.x = -lean - breath * 0.018 * idle
	torso.rotation.y = twist
	torso.rotation.z = bank * 0.65 - pel_roll * 0.8
	# голова держит горизонт и смотрит туда, куда поворачиваем
	var look_y := _spr("look", clampf(yr * 0.16, -0.55, 0.55) + _look * idle, 30.0, 0.8, dt)
	head.rotation.x = _spr("hx", lean * 0.7 + head_x - bob * 0.8, 120.0, 0.7, dt)
	head.rotation.y = look_y - tws * 0.6 - pel_yaw * (1.0 - calm)
	head.rotation.z = -bank * 0.5 - torso.rotation.z * 0.5
	# при ударе рабочий клинок разворачивается вдоль руки и режет горизонтально
	if wpn:
		var wx := wpn_x if wpn_x > -50.0 else (bw - (arm_r.rotation.x + elbow_r.rotation.x + torso.rotation.x) * bc if bw > -50.0 else 0.0)
		wpn.rotation.x = lerpf(wpn.rotation.x, wx, fa)
	if blade_r and weapon_id == "blades":
		# клинок держит свой угол к земле независимо от маха руки (кисть доворачивает), а в ударе
		# рабочий разворачивается вдоль руки и режет горизонтально
		var br := -1.25 if atk_t > 0.0 and atk_side > 0 else (bw - (arm_r.rotation.x + elbow_r.rotation.x + torso.rotation.x) * bc if bw > -50.0 else 0.0)
		var bll := -1.25 if atk_t > 0.0 and atk_side < 0 else (bw - (arm_l.rotation.x + elbow_l.rotation.x + torso.rotation.x) * bc if bw > -50.0 else 0.0)
		blade_r.rotation.x = lerpf(blade_r.rotation.x, br, fa)
		blade_l.rotation.x = lerpf(blade_l.rotation.x, bll, fa)
	if cape:
		# плащ отлетает назад, сильнее в полёте и на тросе; при торможении захлёстывает вперёд
		var flow := clampf(speed / 12.0, 0.0, 1.0) * (1.35 if state in ["air", "hook"] else 1.0)
		var cb := 0.05 + flow * 1.1 + clampf(acc.x * 0.03, -0.25, 0.3) + clampf(-vy * 0.02, -0.2, 0.35)
		cape_bend = _spr("cape", cb, 18.0, 0.35, dt)
		cape_wave += dt * (3.0 + speed * 0.6)
		_cape_build()

# ---------- плащ ----------
# верхние ряды держатся за плечи: [y, z середины, полуширина, обхват, угол охвата]
const CAPE_TOP := [[0.6, 0.05, 0.068, 0.05, 1.6], [0.565, 0.1, 0.16, 0.098, 1.5], [0.49, 0.19, 0.232, 0.155, 1.3], [0.41, 0.3, 0.255, 0.14, 1.2]]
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
		var w := lerpf(0.255, 0.3, t)
		var d := lerpf(0.14, 0.12, t)
		var row2: Array[Vector3] = []
		for i in CAPE_COLS + 1:
			var a2 := lerpf(-1.2, 1.2, float(i) / CAPE_COLS)
			var sway := sin(cape_wave * 1.3 + a2 * 2.0 - j * 0.5) * 0.015 * cape_bend * t
			row2.append(c + Vector3(sin(a2) * w, 0, 0) + inward * ((1.0 - cos(a2)) * d + sway))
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
				cape_im.surface_set_color(outc if side == 0 else inc)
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
	var fx := x - i
	var fy := v - j
	var p: Vector3 = (g[j][i] as Vector3).lerp(g[j][i + 1], fx).lerp((g[j + 1][i] as Vector3).lerp(g[j + 1][i + 1], fx), fy)
	var n: Vector3 = (nrm[j][i] as Vector3).lerp(nrm[j][i + 1], fx).lerp((nrm[j + 1][i] as Vector3).lerp(nrm[j + 1][i + 1], fx), fy).normalized()
	return [p, n]
