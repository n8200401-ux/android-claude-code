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
var blade_l: Node3D
var blade_r: Node3D
var knee_l: Node3D
var knee_r: Node3D
var elbow_l: Node3D
var elbow_r: Node3D
var phase := 0.0
var atk_t := 0.0     # >0 — идёт удар (сек до конца)
var atk_side := 1.0

static var _mat: ShaderMaterial

static func mat() -> ShaderMaterial:
	if _mat == null:
		_mat = ShaderMaterial.new()
		_mat.shader = load("res://shaders/toon.gdshader")
		_mat.set_shader_parameter("surf", G.surf)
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
	var k: MeshKit
	hips = _node(self, Vector3(0, 0.95, 0))
	torso = _node(hips, Vector3.ZERO)
	# туловище: таз, живот, грудная клетка, плечи; ворот, пояс с пряжкой
	k = MeshKit.new()
	k.ell(Vector3(0, 0.02, 0), Vector3(0.19, 0.11, 0.13), Basis(), pants)
	k.ell(Vector3(0, 0.2, 0), Vector3(0.18, 0.15, 0.12), Basis(), cloth)
	k.ell(Vector3(0, 0.4, 0.0), Vector3(0.21, 0.16, 0.13), Basis(), cloth)
	for sd: float in [-1.0, 1.0]:
		k.ell(Vector3(sd * 0.2, 0.5, 0.0), Vector3(0.09, 0.07, 0.09), Basis(), cloth)
	k.ell(Vector3(0, 0.55, 0.0), Vector3(0.11, 0.04, 0.09), Basis(), cloth.darkened(0.15))
	k.cyl(Vector3(0, 0.06, 0), 0.19, 0.19, 0.07, leather, 12)
	k.box(Vector3(0, 0.055, -0.185), Vector3(0.07, 0.08, 0.02), Color.html("#c9a86a"))
	if apron:
		k.sheet(Vector3(-0.17, 0.4, -0.135), Vector3(0.17, 0.4, -0.135), Vector3(0.2, -0.32, -0.16), Vector3(-0.2, -0.32, -0.16), Color.html("#e8dfc8"))
	if is_hero:
		# рубашка под курткой и ремни УПМ крест-накрест
		k.box(Vector3(0, 0.28, -0.125), Vector3(0.16, 0.26, 0.02), Color.html("#e8dfc8"))
		for sd: float in [-1.0, 1.0]:
			k.beam(Vector3(sd * 0.17, 0.52, -0.1), Vector3(-sd * 0.12, 0.08, -0.135), 0.035, 0.012, leather)
			k.beam(Vector3(sd * 0.17, 0.52, 0.1), Vector3(-sd * 0.12, 0.08, 0.13), 0.035, 0.012, leather)
		k.box(Vector3(0, 0.28, -0.14), Vector3(0.05, 0.05, 0.015), metal)
	_add(torso, k)
	head = _node(torso, Vector3(0, 0.62, 0))
	k = MeshKit.new()
	# шея, череп, челюсть, нос, уши, глаза с белками, брови, рот
	k.rod(Vector3(0, -0.1, 0.01), Vector3(0, 0.03, 0.0), 0.055, skin, 8)
	k.ell(Vector3(0, 0.14, 0.01), Vector3(0.115, 0.135, 0.125), Basis(), skin)
	k.ell(Vector3(0, 0.06, -0.035), Vector3(0.095, 0.075, 0.09), Basis(), skin)
	k.ell(Vector3(0, 0.11, -0.125), Vector3(0.018, 0.03, 0.022), Basis(Vector3(1, 0, 0), -0.25), skin.darkened(0.05))
	for sd: float in [-1.0, 1.0]:
		k.ell(Vector3(sd * 0.115, 0.12, 0.01), Vector3(0.018, 0.034, 0.024), Basis(), skin.darkened(0.08))
		k.ell(Vector3(sd * 0.045, 0.145, -0.103), Vector3(0.024, 0.017, 0.01), Basis(), Color(0.96, 0.95, 0.92))
		k.ell(Vector3(sd * 0.045, 0.144, -0.11), Vector3(0.012, 0.014, 0.006), Basis(), dark)
		k.ell(Vector3(sd * 0.047, 0.178, -0.105), Vector3(0.03, 0.007, 0.008), Basis(Vector3(0, 0, 1), -sd * 0.18), hair.darkened(0.2))
	k.ell(Vector3(0, 0.055, -0.115), Vector3(0.026, 0.006, 0.008), Basis(), Color.html("#a8584e"))
	# волосы прядями
	if hat != "hood" and hat != "straw":
		k.ell(Vector3(0, 0.19, 0.025), Vector3(0.128, 0.1, 0.13), Basis(), hair)
		for i in 9:
			var an := -1.2 + i * 0.3
			var bs := Basis(Vector3.UP, an) * Basis(Vector3(1, 0, 0), -0.5)
			k.ell(Vector3(sin(an) * 0.08, 0.2, -cos(an) * 0.06 + 0.01), Vector3(0.03, 0.06, 0.025), bs, hair)
		for i in 5:
			var an2 := PI * 0.6 + i * 0.2
			k.ell(Vector3(sin(an2) * 0.11, 0.12, -cos(an2) * 0.1), Vector3(0.035, 0.07, 0.03), Basis(), hair)
		if l.get("long", false) or l.get("braid", false):
			k.curve([Vector3(0, 0.15, 0.12), Vector3(0, 0.0, 0.15), Vector3(0, -0.15, 0.13)], 0.04, 0.025, hair, 6)
	if hat == "kerchief":
		k.ell(Vector3(0, 0.2, 0.02), Vector3(0.135, 0.1, 0.14), Basis(), Color.html("#c8322b"))
		k.ell(Vector3(0, 0.12, 0.13), Vector3(0.05, 0.05, 0.02), Basis(), Color.html("#c8322b"))
	elif hat == "hood":
		k.ell(Vector3(0, 0.16, 0.035), Vector3(0.16, 0.17, 0.16), Basis(), cloth.darkened(0.2))
		k.ell(Vector3(0, 0.13, -0.1), Vector3(0.1, 0.11, 0.04), Basis(), skin.darkened(0.35))
		k.ell(Vector3(0, 0.145, -0.112), Vector3(0.06, 0.018, 0.012), Basis(), dark)
	elif hat == "cap":
		k.cyl(Vector3(0, 0.2, 0.01), 0.13, 0.12, 0.08, Color.html("#5a6f8f"), 12)
		k.box(Vector3(0, 0.2, -0.14), Vector3(0.16, 0.015, 0.08), Color.html("#3d4a5a"))
	elif hat == "straw":
		k.ell(Vector3(0, 0.18, 0.02), Vector3(0.125, 0.09, 0.13), Basis(), hair)
		k.cyl(Vector3(0, 0.21, 0), 0.27, 0.25, 0.02, Color.html("#e0c160"), 14)
		k.cyl(Vector3(0, 0.22, 0), 0.13, 0.1, 0.1, Color.html("#e0c160"), 12)
		k.cyl(Vector3(0, 0.225, 0), 0.132, 0.132, 0.025, Color.html("#8a5a3a"), 12)
	elif hat != "none" and hat != "apron" and hat != "":
		k.ell(Vector3(0, 0.2, 0.02), Vector3(0.135, 0.09, 0.14), Basis(), metal if hat == "helmet" else cloth.darkened(0.3))
		if hat == "helmet": k.cyl(Vector3(0, 0.155, 0.02), 0.15, 0.15, 0.02, metal.darkened(0.2), 12)
	_add(head, k)
	for sd: float in [-1.0, 1.0]:
		# нога: бедро, колено, голень, сапог с подошвой
		var leg := _node(hips, Vector3(0.1 * sd, 0, 0))
		k = MeshKit.new()
		k.rod(Vector3(0, -0.02, 0), Vector3(0, -0.46, 0), 0.085, pants, 8, 0.065)
		k.mus(Vector3(0, -0.06, -0.03), Vector3(0, -0.4, -0.03), 0.075, 0.07, pants)
		if is_hero:
			k.cyl(Vector3(0, -0.22, 0), 0.088, 0.088, 0.035, leather, 10)
			k.cyl(Vector3(0, -0.38, 0), 0.078, 0.078, 0.03, leather, 10)
		_add(leg, k)
		var knee := _node(leg, Vector3(0, -0.46, 0))
		k = MeshKit.new()
		k.ell(Vector3(0, 0, -0.02), Vector3(0.065, 0.06, 0.065), Basis(), pants)
		k.rod(Vector3(0, 0, 0), Vector3(0, -0.24, 0), 0.062, pants, 8, 0.055)
		k.rod(Vector3(0, -0.2, 0), Vector3(0, -0.44, 0), 0.068, boots, 8, 0.06)
		k.ell(Vector3(0, -0.2, 0), Vector3(0.075, 0.03, 0.075), Basis(), boots.lightened(0.1))
		k.ell(Vector3(0, -0.45, -0.06), Vector3(0.06, 0.045, 0.12), Basis(), boots)
		k.box(Vector3(0, -0.5, -0.05), Vector3(0.11, 0.025, 0.25), Color.html("#1f1714"))
		_add(knee, k)
		# рука: плечо, локоть, предплечье, манжета, кисть с пальцами
		var arm := _node(torso, Vector3(0.24 * sd, 0.5, 0))
		k = MeshKit.new()
		k.rod(Vector3(0, 0, 0), Vector3(0, -0.3, 0), 0.058, cloth.darkened(0.05), 8, 0.05)
		k.mus(Vector3(0, -0.04, -0.02), Vector3(0, -0.26, -0.02), 0.052, 0.05, cloth.darkened(0.05))
		_add(arm, k)
		var elbow := _node(arm, Vector3(0, -0.3, 0))
		k = MeshKit.new()
		k.ell(Vector3.ZERO, Vector3(0.052, 0.05, 0.052), Basis(), cloth.darkened(0.05))
		k.rod(Vector3(0, 0, 0), Vector3(0, -0.24, 0), 0.05, cloth.darkened(0.05), 8, 0.042)
		k.cyl(Vector3(0, -0.25, 0), 0.05, 0.05, 0.04, cloth.darkened(0.25), 8)
		k.ell(Vector3(0, -0.3, -0.005), Vector3(0.035, 0.045, 0.02), Basis(), skin)
		for f in 4:
			var fx := (float(f) - 1.5) * 0.016
			k.curve([Vector3(fx, -0.33, -0.01), Vector3(fx, -0.36, -0.02), Vector3(fx, -0.375, -0.04)], 0.009, 0.007, skin, 5)
		k.curve([Vector3(-sd * 0.03, -0.29, -0.015), Vector3(-sd * 0.04, -0.32, -0.04)], 0.01, 0.008, skin, 5)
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
		cape = _node(torso, Vector3(0, 0.56, 0.2))
		var cc := Color.html(cape_col)
		k = MeshKit.new()
		var rows := 5
		for r in rows:
			var t0 := float(r) / rows
			var t1 := float(r + 1) / rows
			var w0 := lerpf(0.22, 0.3, t0)
			var w1 := lerpf(0.22, 0.3, t1)
			var z0 := 0.02 * sin(t0 * PI)
			var z1 := 0.02 * sin(t1 * PI)
			for c2 in 4:
				var u0 := lerpf(-1.0, 1.0, c2 / 4.0)
				var u1 := lerpf(-1.0, 1.0, (c2 + 1) / 4.0)
				var b0 := 0.03 * (1.0 - u0 * u0)
				var b1 := 0.03 * (1.0 - u1 * u1)
				k.sheet(Vector3(u0 * w0, -t0 * 0.85, z0 + b0), Vector3(u1 * w0, -t0 * 0.85, z0 + b1), Vector3(u1 * w1, -t1 * 0.85, z1 + b1), Vector3(u0 * w1, -t1 * 0.85, z1 + b0), cc)
		k.ell(Vector3(0, -0.01, -0.03), Vector3(0.24, 0.05, 0.08), Basis(), cc.darkened(0.12))
		if is_hero:
			# знак отряда Стрижей: ласточкин хвост
			var e := Color.html("#e8dfc8")
			k.sheet(Vector3(0, -0.28, 0.05), Vector3(0.1, -0.36, 0.05), Vector3(0.02, -0.4, 0.05), Vector3(0, -0.36, 0.05), e)
			k.sheet(Vector3(0, -0.28, 0.05), Vector3(0, -0.36, 0.05), Vector3(-0.02, -0.4, 0.05), Vector3(-0.1, -0.36, 0.05), e)
		_add(cape, k)
	if child: scale = Vector3.ONE * 0.72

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

func attack(side: float) -> void:
	atk_t = 0.32
	atk_side = side

## state: idle walk run air hook climb swim dead sit; speed — м/с
func animate(dt: float, state: String, speed: float) -> void:
	var tgt := {}
	var swing := 0.0
	match state:
		"walk", "run":
			phase += dt * (6.0 + speed * 1.1)
			swing = clampf(speed / 8.0, 0.3, 1.0) * (0.9 if state == "run" else 0.6)
	var s := sin(phase)
	var la := s * swing
	var ra := -s * swing
	var lleg := -s * swing
	var rleg := s * swing
	var lean := 0.0
	var arm_side := 0.0
	var hip_y := 0.95
	match state:
		"run": lean = 0.25
		"air":
			lleg = 0.5
			rleg = -0.2
			la = 0.4
			ra = 0.4
			arm_side = 0.7
		"hook":
			lleg = 0.35
			rleg = 0.15
			la = 2.6
			ra = 0.5
			arm_side = 0.4
			lean = 0.3
		"climb":
			phase += dt * 8.0
			la = 2.6 + sin(phase) * 0.5
			ra = 2.6 - sin(phase) * 0.5
			lleg = 0.6 + sin(phase) * 0.4
			rleg = 0.6 - sin(phase) * 0.4
		"swim":
			phase += dt * 5.0
			la = 2.0 + sin(phase) * 1.2
			ra = 2.0 - sin(phase) * 1.2
			lean = 1.2
			hip_y = 0.5
		"sit":
			lleg = 1.5
			rleg = 1.5
			hip_y = 0.45
		"dead":
			lean = -1.5
			hip_y = 0.2
	# удар: рабочая рука замахивается поперёк груди и режет наружу по горизонтали,
	# вторая держит клинок в защите; корпус лишь немного доворачивает
	var ya_l := 0.0
	var ya_r := 0.0
	var tw := 0.0
	var fa := minf(1.0, dt * 14.0)
	if atk_t > 0.0:
		atk_t = maxf(0.0, atk_t - dt)
		var k := 1.0 - atk_t / 0.32
		# 0..0.22 замах, 0.22..0.55 рез, дальше возврат
		var sweep := smoothstep(0.22, 0.55, k)
		var back := smoothstep(0.7, 1.0, k)
		var y := lerpf(0.85, -1.05, sweep) * (1.0 - back)
		var lift := lerpf(1.25, 1.45, sweep) * (1.0 - back * 0.6)
		tw = lerpf(0.3, -0.35, sweep) * (1.0 - back) * atk_side
		if atk_side > 0:
			ra = lift
			ya_r = y
			la = 0.9
			ya_l = -0.25
		else:
			la = lift
			ya_l = -y
			ra = 0.9
			ya_r = 0.25
		arm_side = 0.08
		fa = minf(1.0, dt * 30.0)
	torso.rotation.y = lerp_angle(torso.rotation.y, tw, minf(1.0, dt * 16.0))
	# при ударе рабочий клинок разворачивается вдоль руки и режет горизонтально
	if blade_r:
		var br := -1.25 if atk_t > 0.0 and atk_side > 0 else 0.0
		var bll := -1.25 if atk_t > 0.0 and atk_side < 0 else 0.0
		blade_r.rotation.x = lerpf(blade_r.rotation.x, br, fa)
		blade_l.rotation.x = lerpf(blade_l.rotation.x, bll, fa)
	var f := minf(1.0, dt * 14.0)
	leg_l.rotation.x = lerpf(leg_l.rotation.x, lleg, f)
	leg_r.rotation.x = lerpf(leg_r.rotation.x, rleg, f)
	arm_l.rotation.x = lerpf(arm_l.rotation.x, la, fa)
	arm_r.rotation.x = lerpf(arm_r.rotation.x, ra, fa)
	arm_l.rotation.y = lerpf(arm_l.rotation.y, ya_l, fa)
	arm_r.rotation.y = lerpf(arm_r.rotation.y, ya_r, fa)
	arm_l.rotation.z = lerpf(arm_l.rotation.z, -arm_side, fa)
	arm_r.rotation.z = lerpf(arm_r.rotation.z, arm_side, fa)
	# колени и локти: сгибаются при шаге, в прыжке, на тросе
	var kl := 0.15
	var kr := 0.15
	var el := -0.35
	var er := -0.35
	match state:
		"walk", "run":
			kl = 0.1 + maxf(0.0, sin(phase + 1.2)) * swing * 1.4
			kr = 0.1 + maxf(0.0, sin(phase + 1.2 + PI)) * swing * 1.4
			el = -0.3 - swing * (0.9 if state == "run" else 0.3)
			er = el
		"air":
			kl = 0.9
			kr = 0.5
		"hook":
			kl = 0.7
			kr = 1.0
			el = -0.2
			er = -0.7
		"climb", "sit":
			kl = 1.5
			kr = 1.5
		"swim":
			kl = 0.4 + sin(phase) * 0.3
			kr = 0.4 - sin(phase) * 0.3
		"dead":
			kl = 0.3
			kr = 0.0
	if atk_t > 0.0:
		el = -0.25
		er = -0.25
	knee_l.rotation.x = lerpf(knee_l.rotation.x, -kl, f)
	knee_r.rotation.x = lerpf(knee_r.rotation.x, -kr, f)
	elbow_l.rotation.x = lerpf(elbow_l.rotation.x, -el, f)
	elbow_r.rotation.x = lerpf(elbow_r.rotation.x, -er, f)
	hips.rotation.x = lerpf(hips.rotation.x, -lean, f)
	hips.position.y = lerpf(hips.position.y, hip_y + (absf(sin(phase)) * 0.04 if state == "run" else 0.0), f)
	if cape:
		# плащ отлетает назад (к +z), сильнее в полёте и на тросе
		var flow := clampf(speed / 12.0, 0.0, 1.0) * (1.25 if state in ["air", "hook"] else 0.9)
		var ct := -0.2 - flow - 0.07 * flow * sin(phase * 0.7)
		cape.rotation.x = lerpf(cape.rotation.x, ct, minf(1.0, dt * 5.0))
