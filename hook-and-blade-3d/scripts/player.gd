extends CharacterBody3D
## Стриж: бег, прыжок, лазание, плавание, трос (УПМ), рывок паром, удар клинками.
## Управление приходит из hud.gd (джойстик и кнопки) — здесь только физика и правила.

const S := 1.0 / 15.0
const WALK := 5.2
const RUN := 8.6
const SWIM := 3.6
const GRAV := 22.0
const JUMP := 7.6
const CLIMB := 5.5
const HOOK_RANGE := 46.0
const REEL_ACC := 55.0
const REEL_MAX := 30.0
const DASH := 17.0
const GAS_HOOK := 6.0
const GAS_DASH := 15.0
const ACCEL := 15.0      # разгон, м/с²
const BRAKE := 22.0      # торможение
const PIVOT := 30.0      # гашение скорости при развороте

const Gear = preload("res://scripts/gear.gd")
var st: Dictionary = {}      # статы от навыков и улучшений (Gear.stats), пересчёт каждый кадр
var model: Node3D
var cam: Node            # camera_rig
var world: Node3D
var main: Node

var mode := "ground"     # ground air hook climb swim dead
var hp := 100.0
var gas := 100.0
var tanks := 2
var reload_t := 0.0
var inv_t := 0.0
var regen_t := 0.0
var dead_t := 0.0
var dash_t := 0.0
var gliding := false
var jump_buffer := 0.0
var grace := 0.0
var hold_t := 0.0
var launch_cd := 0.0
var over_current := false
var climb_hint := false
var swing_buffer := 0.0
var waiting_hook := false
var pending_throw := {}
var evasion := 0.0
var evaded := false
var atk_cd := 0.0
var atk_hit_t := -1.0
var atk_side := 1.0
var face_yaw := 0.0
var held := false        # кат-сцена держит героя
var goal = null          # куда идти в кат-сцене {x, y, speed} (пиксели)
var on_roof := false
var speed_mul := 1.0
var land_t := 0.0        # тяжёлое приземление: пару мгновений не разбежаться
var _prev_hv := Vector3.ZERO
var _acc_s := Vector2.ZERO
var _yaw_rate := 0.0
var _step_dist := 0.0
var _was_floor := true
var _fall_v := 0.0

# трос
var hook_on := false
var hook_point := Vector3.ZERO
var hook_node: Node3D = null    # к чему прицепились (Колосс)
var hook_local := Vector3.ZERO
var rope_len := 0.0
var rope: MeshInstance3D
var rope_mesh: ImmediateMesh
var hook_fly := 1.0          # 0..1 — крюк летит к точке; тянет только долетевший
var hook_head: MeshInstance3D
var rc := {}                  # подъём по тросу: {anchor, stand, n, wall, p0, p1, phase, t}
var last_wall := {}
var aim_ok := false
var aim_point := Vector3.ZERO
var aim_node: Node3D = null

# ввод (пишет hud)
var in_move := Vector2.ZERO
var in_hook := false
var in_climb := false

signal died
signal hurt(dmg: float)

func max_hp() -> float:
	return float(stats().max_hp)

func max_tanks() -> int:
	return int(stats().tanks)

func steam_max() -> float:
	return float(stats().steam_max)

func stats() -> Dictionary:
	if st.is_empty(): st = Gear.stats(G.hero)
	return st

# ---------- оружие ----------
var combo_i := 0
var combo_t := 9.0       # сколько прошло после конца удара (серия — если меньше 0.38 с)
var air_hits := 0        # удар в воздухе бьёт дважды
var atk_a: Dictionary = {}
var gun_cd := 0.0
var gun_reload := 0.0

func weapon() -> Dictionary:
	return Gear.weapon(str(G.hero.weapon))

func ammo() -> int:
	return int(G.hero.ammo.get(str(G.hero.weapon), 0))

func equip(id: String) -> bool:
	if held or mode == "dead" or atk_hit_t >= 0.0 or model.atk_t > 0.0: return false
	if not G.hero.weapons.has(id) or not G.hero.bag.has(id): return false
	if id == G.hero.weapon:
		G.hero.stowed = not G.hero.stowed
	else:
		G.hero.weapon = id
		G.hero.stowed = false
		combo_i = 0
		combo_t = 0.0
		gun_reload = 0.0
		model.set_weapon(id)
	model.stowed = G.hero.stowed
	return true

func px() -> Vector2:
	return Vector2(position.x / S, position.z / S)

func pz() -> float:
	return position.y / S

func _ready() -> void:
	var cs := CollisionShape3D.new()
	var cap := CapsuleShape3D.new()
	cap.radius = 0.32
	cap.height = 1.7
	cs.shape = cap
	cs.position.y = 0.85
	add_child(cs)
	collision_layer = 2
	collision_mask = 1
	floor_max_angle = deg_to_rad(52)
	floor_snap_length = 0.3
	model = preload("res://scripts/humanoid.gd").new()
	model.setup({"skin": "#f1c7a0", "hair": "#3b2a26", "cloth": "#9c6b44", "pants": "#ece4d4", "cloak": "#3f6b5a"}, true)
	add_child(model)
	rope_mesh = ImmediateMesh.new()
	rope = MeshInstance3D.new()
	rope.mesh = rope_mesh
	var rm := StandardMaterial3D.new()
	rm.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	rm.albedo_color = Color(0.92, 0.9, 0.82)
	rm.cull_mode = BaseMaterial3D.CULL_DISABLED
	rope.material_override = rm
	rope.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	rope.top_level = true
	add_child(rope)
	# крюк: стальной наконечник с тремя зубьями
	var hk := MeshKit.new()
	var steel := Color.html("#c9ced8")
	hk.cyl(Vector3(0, -0.05, 0), 0.045, 0.045, 0.12, Color.html("#5b5f6b"), 8)
	hk.cyl(Vector3(0, 0.07, 0), 0.05, 0.0, 0.22, steel, 8)
	for i in 3:
		var a := TAU * i / 3.0
		var o := Vector3(cos(a), 0, sin(a))
		hk.curve([Vector3(0, 0.06, 0), o * 0.1 + Vector3(0, 0.0, 0), o * 0.13 + Vector3(0, 0.08, 0)], 0.018, 0.008, steel, 5)
	hook_head = MeshInstance3D.new()
	hook_head.mesh = hk.build(preload("res://scripts/humanoid.gd").mat(), preload("res://scripts/humanoid.gd").mat())
	hook_head.top_level = true
	hook_head.visible = false
	add_child(hook_head)
	Gear.migrate(G.hero)
	st = Gear.stats(G.hero)
	preload("res://scripts/inventory.gd").migrate(G.hero)
	model.set_weapon(str(G.hero.weapon))
	model.stowed = G.hero.stowed
	model.stow_mix = 1.0 if model.stowed else 0.0
	hp = max_hp()
	tanks = max_tanks()
	gas = steam_max()

func clear_input() -> void:
	jump_buffer = 0.0
	swing_buffer = 0.0
	waiting_hook = false
	hold_t = 0.0
	in_move = Vector2.ZERO
	in_climb = false
	in_hook = false

func interrupt_attack() -> void:
	swing_buffer = 0.0
	# Бросок прерван до выпуска оружия. Заряд остаётся в сумке.
	if not pending_throw.is_empty():
		var id: String = pending_throw.w.id
		G.hero.ammo[id] = mini(int(pending_throw.w.mag),int(G.hero.ammo.get(id,0))+1)
		gun_reload = 0.0
		pending_throw = {}
	atk_hit_t = -1.0
	air_hits = 0
	atk_cd = 0.0
	evaded = false
	evasion = 0.0
	gliding = false

func set_px(x: float, y: float, z := 0.0) -> void:
	clear_input()
	interrupt_attack()
	grace = 0.0
	dash_t = 0.0
	launch_cd = 0.0
	over_current = false
	_was_floor = true
	_fall_v = 0.0
	last_wall = {}
	position = Vector3(x * S, z * S, y * S)
	velocity = Vector3.ZERO
	stop_rope()
	detach(false)
	mode = "ground"

## Прервать подъём по тросу (перенос героя, сцена): иначе он вернётся к стене.
func stop_rope() -> void:
	if not rc.is_empty():
		rc = {}
		hook_on = false

func face_dir2(dx: float, dy: float) -> void:
	if absf(dx) + absf(dy) > 0.001:
		face_yaw = atan2(-dx, -dy)
		model.rotation.y = face_yaw

# ---------- цель для крюка ----------
func find_target() -> void:
	aim_ok = false
	aim_node = null
	if cam == null: return
	var c: Camera3D = cam.camera
	var from := c.global_position
	var fwd := -c.global_transform.basis.z
	var rng: float = stats().hook_range
	var chest := global_position + Vector3(0, 1.2, 0)
	var best := INF
	var space := get_world_3d().direct_space_state
	# 1) точный луч из прицела
	var q := PhysicsRayQueryParameters3D.create(from, from + fwd * (rng + 12.0), 1 | 4)
	q.exclude = [get_rid()]
	var hit := space.intersect_ray(q)
	if hit and hit.position.distance_to(chest) <= rng and hit.position.distance_to(chest) > 2.0:
		aim_ok = true
		aim_point = hit.position
		aim_node = hit.collider if hit.collider is Node3D and hit.collider.has_meta("colossus") else null
		best = 0.02
	# 2) помощь: точки-зацепки в узком конусе (ядро Колосса — в приоритете)
	var cos_lim := cos(deg_to_rad(9.0))
	for a in main.anchor_points():
		var p: Vector3 = a[0]
		var d := p.distance_to(chest)
		if d > rng or d < 2.5: continue
		var dir := (p - from).normalized()
		var dt := dir.dot(fwd)
		if dt < (cos(deg_to_rad(17.0)) if a[2] < .1 else cos_lim): continue
		var score := (1.0 - dt) * float(a[2])
		if score < best:
			var q2 := PhysicsRayQueryParameters3D.create(chest, p, 1)
			q2.exclude = [get_rid()]
			var h2 := space.intersect_ray(q2)
			if h2 and h2.position.distance_to(p) > 1.2: continue
			best = score
			aim_ok = true
			aim_point = p
			aim_node = a[1]

func shoot_hook() -> bool:
	if main.inside:
		main.toast("Не в трактире же!", 1.0)
		return false
	if mode == "dead" or mode == "climb" or held or not rc.is_empty(): return false
	if not aim_ok:
		main.toast("Не за что зацепиться — наведи прицел", 1.2)
		return false
	if hook_on: return false
	if not use_gas(GAS_HOOK * float(stats().steam_mul)):
		waiting_hook = reload_t > 0.0 and in_hook
		return false
	waiting_hook = false
	gliding = false
	hook_on = true
	hook_point = aim_point
	hook_node = aim_node
	if hook_node: hook_local = hook_node.global_transform.affine_inverse() * aim_point
	rope_len = global_position.distance_to(hook_point) + 0.5
	hook_fly = 0.0
	mode = "hook"
	if is_on_floor(): velocity.y = maxf(velocity.y, 5.0)
	main.sound("hook")
	return true

func detach(fling := true) -> void:
	if not hook_on: return
	hook_on = false
	hook_node = null
	if fling and velocity.length() > 5.0:
		velocity.y += 4.5
	if mode == "hook": mode = "air"

func use_gas(n: float) -> bool:
	if reload_t > 0.0: return false
	if gas < n:
		if tanks > 0:
			tanks -= 1
			gas = steam_max()
			reload_t = 0.9
			main.toast("Баллон сменён (запасных: %d)" % tanks, 1.4)
			return false
		main.toast("Пар кончился! Насос на базе или безопасное место", 1.8)
		return false
	gas -= n
	return true

func steam() -> void:
	if main.inside: return
	if mode == "dead" or held or not rc.is_empty(): return
	if dash_t > 0.0 or not use_gas(GAS_DASH * float(stats().steam_mul)): return
	var d := move_dir()
	if d == Vector3.ZERO:
		d = -cam.camera.global_transform.basis.z
		d.y = 0
		d = d.normalized()
	if mode == "hook":
		velocity += (hook_point - global_position).normalized() * 12.0
	elif mode == "climb":
		velocity = Vector3(0, 9, 0)
		mode = "air"
	else:
		velocity = d * DASH * float(stats().speed_mul) + Vector3(0, 4.0 if not is_on_floor() else 3.0, 0)
		if mode == "ground": mode = "air"
	dash_t = 0.2
	evaded = false
	evasion = .18
	gliding = false
	main.sound("steam")

func _on_current() -> bool:
	if main.inside or position.y > 1.65 or launch_cd > 0.0: return false
	var p := px()
	for point: Vector2 in G.W.currents:
		if point.distance_squared_to(p) <= 47.0*47.0: return true
	return false

func _jump() -> void:
	velocity.y = JUMP
	if _on_current():
		launch_cd = 1.25
		velocity.y = 41.0
		main.sound("steam")
		main.burst(global_position + Vector3.UP*.22, Color("#83f8e4"), 18)
		if not G.flags.get("learnedGlide",false):
			main.toast("Держи прыжок в полёте, чтобы раскрыть крылья", 3.0)
			G.flags.learnedGlide = true
	jump_buffer = 0.0
	grace = 0.0
	mode = "air"

func jump_or_climb_pressed() -> void:
	if held or mode == "dead": return
	hold_t = 0.0
	if mode == "swim":
		velocity.y = 4.0
		return
	if mode not in ["ground", "air"] or not wall_ahead().is_empty(): return
	if mode == "ground" or grace > 0.0 or _on_current(): _jump()
	else: jump_buffer = .14

func _glide(dt: float, move: Vector3) -> void:
	var desired := move.normalized() if move.length_squared() > .08 else Vector3(-sin(cam.yaw),0,-cos(cam.yaw))
	var speed := Vector2(velocity.x,velocity.z).length()
	var target := desired * clampf(speed - 2.8*dt, 18.5*speed_mul, 33)
	var horizontal := Vector3(velocity.x,0,velocity.z).move_toward(target,dt*31.0)
	velocity.x = horizontal.x
	velocity.z = horizontal.z
	velocity.y = move_toward(velocity.y,-2.45,dt*41.0)

func attack() -> void:
	if main.inside:
		main.toast("Оружие в трактире не обнажают", 1.2)
		return
	if held or mode == "dead" or mode == "climb" or not rc.is_empty(): return
	if G.hero.stowed:
		equip(G.hero.weapon)
		return
	if model.stow_mix > 0.0: return
	var w := weapon()
	if w.type == "ranged":
		_fire(w)
		return
	if atk_cd > 0.0:
		if atk_cd <= .155: swing_buffer = .16
		return
	swing_buffer = 0.0
	gliding = false
	var fw := Vector3(-sin(face_yaw), 0, -cos(face_yaw))
	if not is_on_floor() and mode in ["air", "hook"]:
		# в полёте — круговой удар, бьёт дважды
		var a: Dictionary = w.air
		atk_a = {"r": float(a.r), "arc": 6.6, "dmg": float(a.dmg), "w": w}
		atk_cd = float(a.dur)
		air_hits = 2
		atk_hit_t = float(a.dur) * 0.3
		model.attack(atk_side, "spin", float(a.dur) * 1.15)
		combo_i = 0
	else:
		if combo_t > 0.38: combo_i = 0
		var a: Dictionary = w.combo[combo_i]
		atk_a = {"r": float(a.r), "arc": float(a.arc), "dmg": float(a.dmg), "w": w}
		atk_cd = float(a.dur)
		air_hits = 1
		atk_side = -atk_side
		var kind := "slash"
		if w.get("thrust", false): kind = "thrust"
		elif float(a.arc) >= 6.0: kind = "spin"
		elif w.id in ["great", "hammer", "scythe"]: kind = "heavy"
		# удар приходится на середину движения: у тяжёлого — позже
		atk_hit_t = float(a.dur) * (0.55 if kind == "heavy" else (0.42 if kind == "thrust" else 0.4))
		model.attack(atk_side, kind, float(a.dur) * 1.25)
		combo_i = (combo_i + 1) % 3
		# выпад: шаг вперёд вкладывает вес в удар (копьё — дальше, молот — короче)
		if is_on_floor() and mode == "ground":
			var near: float = main.target_ahead(px(), face_yaw)
			var lunge := clampf((near - 22.0) / 30.0, 0.0, 1.0)
			velocity += fw * (4.0 if kind == "thrust" else (2.0 if kind == "heavy" else 2.6)) * lunge
	combo_t = 0.0
	main.sound("slash")

## дальнобойное: заряд, пауза между выстрелами, перезарядка (быстрее с «Меткостью»)
func _fire(w: Dictionary) -> void:
	if gun_cd > 0.0 or gun_reload > 0.0: return
	if ammo() <= 0:
		gun_reload = float(w.reload) * float(stats().reload_mul)
		return
	G.hero.ammo[w.id] = ammo() - 1
	gun_cd = float(w.cd)
	var dir := _aim_dir()
	face_yaw = atan2(-dir.x, -dir.z)
	model.rotation.y = face_yaw
	model.attack(1.0, "throw" if w.id in ["knives", "bombs"] else "shoot", 0.42 if w.id in ["knives", "bombs"] else 0.5)
	# снаряд вылетает чуть позже — когда рука дошла (бросок) или сразу (выстрел)
	var delay := 0.14 if w.id in ["knives", "bombs"] else 0.0
	if delay > 0.0:
		# Время идёт только в игровом тике. В паузе и при просмотре карты
		# рука и снаряд остаются в одной фазе движения.
		pending_throw = {"left":delay, "w":w, "dir":dir}
	else: main.shoot(self, w, dir)
	if w.has("recoil"):
		velocity -= Vector3(dir.x, 0, dir.z).normalized() * float(w.recoil) * S * 0.5 * (0.6 if not is_on_floor() else 1.0)
	if ammo() <= 0: gun_reload = float(w.reload) * float(stats().reload_mul)

## куда стрелять: по прицелу камеры; рядом с прицелом ядро Колосса — мягко доводим на него
func _aim_dir() -> Vector3:
	var cf: Vector3 = -cam.camera.global_transform.basis.z
	var from := global_position + Vector3(0, 1.3, 0)
	var best := cf
	var bs := 0.0
	for c in main.colossi:
		if not c.alive or c.state == "dying": continue
		var to: Vector3 = c.core_pos() - from
		var d := to.length()
		if d > 70.0 or d < 1.0: continue
		var dot := cf.dot(to / d)
		if dot > 0.93 and dot > bs:
			bs = dot
			best = to / d
	return best

func hurt_by(dmg: float, from: Vector3) -> void:
	if inv_t > 0.0 or mode == "dead" or held: return
	if evasion > 0.0:
		if not evaded:
			evaded = true
			gas = minf(steam_max(), gas + 5)
			main.sound("latch")
			main.add_num(global_position+Vector3.UP*2.1,"Уворот!  +5 пара",Color("#83f8e4"))
		return
	hp -= dmg
	inv_t = 1.1
	if not rc.is_empty():
		rc = {}
		hook_on = false
	regen_t = 8.0
	var k := (global_position - from)
	k.y = 0
	velocity = k.normalized() * 9.0 + Vector3(0, 6, 0)
	detach(false)
	if mode != "swim": mode = "air"
	hurt.emit(dmg)
	if hp <= 0.0:
		hp = 0.0
		clear_input()
		interrupt_attack()
		mode = "dead"
		dead_t = 3.0
		velocity = Vector3.ZERO
		died.emit()

func move_dir() -> Vector3:
	if cam == null or in_move.length() < 0.08: return Vector3.ZERO
	var yaw: float = cam.yaw
	var f := Vector3(-sin(yaw), 0, -cos(yaw))
	var r := Vector3(cos(yaw), 0, -sin(yaw))
	var v := (r * in_move.x - f * in_move.y)
	return v.normalized() * minf(1.0, in_move.length())

## точка катушки УПМ на правом бедре — оттуда выходит трос
func reel_pos() -> Vector3:
	return model.global_transform * Vector3(0.24, 0.83, -0.02)

## Ищет верх стены над точкой w: куда закинуть крюк и где встать. Пусто — залезть нельзя.
func find_top(w: Dictionary) -> Dictionary:
	var n: Vector3 = w.normal
	n.y = 0.0
	if n.length() < 0.1: return {}
	n = n.normalized()
	var fwd := -n
	var hit: Vector3 = w.position
	var space := get_world_3d().direct_space_state
	var base_y := global_position.y
	for depth: float in [0.45, 0.8, 1.2, 1.7, 2.3]:
		var x := hit + fwd * depth
		var q := PhysicsRayQueryParameters3D.create(Vector3(x.x, base_y + HOOK_RANGE + 2.0, x.z), Vector3(x.x, base_y + 0.4, x.z), 1)
		q.exclude = [get_rid()]
		var h := space.intersect_ray(q)
		if h.is_empty() or h.normal.y < 0.6: continue
		var top: Vector3 = h.position
		if top.y - base_y < 0.6 or top.y - base_y > HOOK_RANGE: continue
		if not free_at(top + Vector3(0, 0.04, 0)): continue
		return {"anchor": Vector3(hit.x, top.y, hit.z) + fwd * 0.12, "stand": top + Vector3(0, 0.04, 0), "n": n, "wall": hit}
	return {}

## помещается ли герой стоя в точке p (ноги)
func free_at(p: Vector3) -> bool:
	var qp := PhysicsShapeQueryParameters3D.new()
	var cap := CapsuleShape3D.new()
	cap.radius = 0.3
	cap.height = 1.6
	qp.shape = cap
	qp.transform = Transform3D(Basis(), p + Vector3(0, 0.86, 0))
	qp.collision_mask = 1
	qp.exclude = [get_rid()]
	return get_world_3d().direct_space_state.intersect_shape(qp, 1).is_empty()

## Закинуть крюк на край и подняться по тросу. phase: 0 — крюк летит, 1 — подъём, 2 — перелезание
func start_rope_climb(top: Dictionary, throw := true) -> void:
	rc = top.duplicate()
	var n: Vector3 = rc.n
	var w: Vector3 = rc.wall
	rc.p0 = global_position
	rc.p1 = Vector3(w.x, rc.stand.y - 1.25, w.z) + n * 0.36
	if rc.p1.y < global_position.y: rc.p1.y = global_position.y
	rc.phase = 0 if throw else 2
	rc.t = 0.0
	if not throw: rc.p1 = global_position
	hook_on = true
	hook_node = null
	hook_point = rc.anchor
	hook_fly = 0.0 if throw else 1.0
	mode = "climb"
	velocity = Vector3.ZERO
	face_yaw = atan2(n.x, n.z)
	model.rotation.y = face_yaw
	main.sound("hook")

func _rope_climb(dt: float) -> String:
	rc.t += dt
	var n: Vector3 = rc.n
	match int(rc.phase):
		0:
			# крюк летит к краю
			var dist: float = reel_pos().distance_to(rc.anchor)
			hook_fly = minf(1.0, hook_fly + dt * 70.0 / maxf(dist, 3.0))
			if hook_fly >= 1.0:
				main.sound("latch")
				rc.phase = 1
				rc.t = 0.0
				rc.p0 = global_position
			return "hook"
		1:
			# подъём по тросу вдоль стены; к стене прижимаемся в начале
			var sp := (CLIMB + 2.5) * float(st.climb_mul) * float(st.hook_mul)
			var p0: Vector3 = rc.p0
			var p1: Vector3 = rc.p1
			var len := maxf(0.05, p0.distance_to(p1))
			var k := minf(1.0, rc.t * sp / len)
			var hz := smoothstep(0.0, 0.25, k)
			var pos := Vector3(lerpf(p0.x, p1.x, hz), lerpf(p0.y, p1.y, k), lerpf(p0.z, p1.z, hz))
			global_position = pos
			if k >= 1.0:
				rc.phase = 2
				rc.t = 0.0
				rc.p1 = global_position
			return "climb"
		_:
			# перелезаем через край: сначала вверх, потом вперёд
			var k2 := minf(1.0, rc.t / 0.5)
			var a: Vector3 = rc.p1
			var b: Vector3 = rc.stand
			var up := Vector3(a.x, b.y + 0.25, a.z)
			var pos2: Vector3
			if k2 < 0.55:
				pos2 = a.lerp(up, smoothstep(0.0, 1.0, k2 / 0.55))
			else:
				pos2 = up.lerp(b + Vector3(0, 0.02, 0), smoothstep(0.0, 1.0, (k2 - 0.55) / 0.45))
			global_position = pos2
			if k2 >= 1.0:
				rc = {}
				hook_on = false
				mode = "ground"
				velocity = Vector3(0, -0.5, 0)
				return "idle"
			return "climb" if k2 < 0.55 else "walk"

func wall_ahead() -> Dictionary:
	var fwd := Vector3(-sin(face_yaw), 0, -cos(face_yaw))
	var md := move_dir()
	if md.length() > 0.3: fwd = md.normalized()
	var space := get_world_3d().direct_space_state
	var from := global_position + Vector3(0, 1.0, 0)
	var q := PhysicsRayQueryParameters3D.create(from, from + fwd * 0.9, 1)
	q.exclude = [get_rid()]
	var h := space.intersect_ray(q)
	if h and absf(h.normal.y) < 0.45:
		last_wall = h
		return h
	return {}

func can_climb() -> bool:
	return (mode == "ground" or mode == "air" or mode == "climb") and not wall_ahead().is_empty()

# ---------- кадр ----------
func tick(dt: float) -> void:
	inv_t = maxf(0.0, inv_t - dt)
	launch_cd = maxf(0.0,launch_cd-dt)
	evasion = maxf(0.0,evasion-dt)
	hold_t = hold_t + dt if in_climb else 0.0
	grace = maxf(0.0,grace-dt)
	jump_buffer = maxf(0.0,jump_buffer-dt)
	swing_buffer = maxf(0.0,swing_buffer-dt)
	atk_cd = maxf(0.0, atk_cd - dt)
	if atk_cd <= 0.0: combo_t += dt
	gun_cd = maxf(0.0, gun_cd - dt)
	st = Gear.stats(G.hero)
	if gun_reload > 0.0:
		gun_reload -= dt
		if gun_reload <= 0.0:
			gun_reload = 0.0
			var w := weapon()
			if w.type == "ranged": G.hero.ammo[w.id] = int(w.mag)
	reload_t = maxf(0.0, reload_t - dt)
	dash_t = maxf(0.0, dash_t - dt)
	var p := px()
	# здоровье и пар понемногу восстанавливаются
	if mode != "dead":
		regen_t -= dt
		# сам лечишься только до небольшого запаса (+ «Закалка»), дальше — еда, травы, часовня
		var cap: float = max_hp() * float(st.regen_cap)
		if regen_t <= 0.0 and hp < cap: hp = minf(cap, hp + 2.5 * dt)
		if G.in_safe(p.x, p.y) or G.in_ring(p.x, p.y):
			if gas < steam_max() and mode == "ground": gas = minf(steam_max(), gas + 12.0 * dt)
		elif mode == "ground" and gas < 30.0:
			gas = minf(30.0, gas + 1.5 * dt)
	if mode == "dead":
		dead_t -= dt
		model.animate(dt, "dead", 0.0)
		if dead_t <= 0.0: main.respawn()
		_draw_rope()
		return
	if held:
		_cine_walk(dt)
		_draw_rope()
		return
	if not pending_throw.is_empty():
		pending_throw.left -= dt
		if pending_throw.left <= 0.0:
			main.shoot(self,pending_throw.w,pending_throw.dir)
			pending_throw = {}
	if swing_buffer > 0.0 and atk_cd <= 0.0: attack()
	if waiting_hook:
		if not in_hook: waiting_hook = false
		elif reload_t <= 0.0:
			waiting_hook = false
			if aim_ok: shoot_hook()
	if atk_hit_t >= 0.0:
		atk_hit_t -= dt
		if atk_hit_t < 0.0:
			main.melee_hit(self, atk_a)
			air_hits -= 1
			if air_hits > 0: atk_hit_t = atk_cd * 0.6
	var md := move_dir()
	var running := in_move.length() > 0.85
	var swim := G.water_at(p.x, p.y) and position.y < 0.6 and mode != "hook" and not (is_on_floor() and position.y > 0.1)
	if swim and mode != "swim":
		mode = "swim"
		velocity.y = minf(velocity.y, 0.0)
	match mode:
		"ground", "air":
			if not swim and mode == "swim": mode = "ground"
			var target := md * (RUN if running else WALK) * speed_mul * float(st.speed_mul)
			# удар «держит» ноги: во время замаха и реза почти не бежим
			if atk_cd > 0.12: target *= 0.45
			if land_t > 0.0: target *= 0.35
			gliding = mode == "air" and in_climb and hold_t > .14 and not is_on_floor() and velocity.y < .3 and dash_t <= 0 and atk_cd <= 0.0 and not main.inside
			if gliding:
				_glide(dt, md)
			elif is_on_floor() and dash_t <= 0.0 and velocity.y <= 0.0:
				# вес: разгон и торможение с инерцией, резкий разворот сперва гасит скорость
				var hv := Vector3(velocity.x, 0, velocity.z)
				var cur := hv.length()
				var rate := ACCEL
				if target.length() < 0.1: rate = BRAKE
				elif cur > 3.0 and hv.normalized().dot(target.normalized()) < 0.0: rate = PIVOT
				elif target.length() < cur: rate = BRAKE * 0.7
				hv = hv.move_toward(target, rate * dt)
				velocity.x = hv.x
				velocity.z = hv.z
				mode = "ground"
			else:
				velocity.x += md.x * 12.0 * dt
				velocity.z += md.z * 12.0 * dt
				var hv := Vector2(velocity.x, velocity.z)
				if hv.length() > 34.0:
					hv = hv.normalized() * 34.0
					velocity.x = hv.x
					velocity.z = hv.y
				velocity.y -= GRAV * dt
				if not is_on_floor(): mode = "air"
			if is_on_floor() and velocity.y < 0.0: velocity.y = -0.5
			if in_climb:
				var wa := wall_ahead()
				if not wa.is_empty():
					var top := find_top(wa)
					if not top.is_empty():
						start_rope_climb(top)
					else:
						mode = "climb"
		"swim":
			if not swim:
				mode = "ground"
			else:
				var t2 := md * SWIM
				velocity.x = lerpf(velocity.x, t2.x, minf(1.0, dt * 6.0))
				velocity.z = lerpf(velocity.z, t2.z, minf(1.0, dt * 6.0))
				velocity.y = lerpf(velocity.y, (0.0 - position.y) * 3.0, minf(1.0, dt * 5.0)) if velocity.y <= 0.5 else velocity.y - GRAV * dt
				gas = maxf(0.0, gas)
		"climb":
			var w := {} if not rc.is_empty() else wall_ahead()
			if not rc.is_empty():
				pass   # подъём по тросу ведёт _rope_climb
			elif not in_climb or w.is_empty():
				# дотянулся до края руками — перелезаем наверх
				var top2 := find_top(last_wall) if in_climb and not last_wall.is_empty() else {}
				if not top2.is_empty():
					start_rope_climb(top2, false)
				else:
					mode = "air"
			else:
				var n: Vector3 = w.normal
				face_yaw = atan2(n.x, n.z)
				model.rotation.y = face_yaw
				velocity = -n * 1.0 + Vector3(0, CLIMB * float(st.climb_mul), 0)
				# сбоку тоже можно смещаться
				var side := Vector3(n.z, 0, -n.x)
				velocity += side * in_move.x * 2.5
		"hook":
			_reel(dt, md)
	if mode != "air": gliding = false
	var rc_state := ""
	var vy_before := velocity.y
	if not rc.is_empty():
		rc_state = _rope_climb(dt)
	else:
		move_and_slide()
	# приземление: чем выше падали, тем глубже присед и дольше «отходим»
	var on_fl := is_on_floor()
	if on_fl and not _was_floor and mode != "climb" and rc.is_empty():
		var imp := -minf(vy_before, _fall_v)
		if imp > 3.0:
			main.sound("land")
			model.land(imp)
			if imp > 12.0:
				land_t = clampf((imp - 12.0) * 0.03, 0.08, 0.35)
				main.shake(minf(9.0, imp * 0.4))
	_fall_v = minf(velocity.y, 0.0) if not on_fl else 0.0
	if on_fl and mode in ["air", "ground"] and velocity.y <= 0 and rc.is_empty():
		gliding = false
		mode = "ground"
		grace = .105
		if jump_buffer > 0.0: _jump()
	_was_floor = on_fl
	over_current = _on_current()
	climb_hint = can_climb()
	land_t = maxf(0.0, land_t - dt)
	# стою на крыше?
	on_roof = false
	if is_on_floor():
		for i in get_slide_collision_count():
			var col := get_slide_collision(i)
			if col.get_collider() == world.roofs and col.get_normal().y > 0.4: on_roof = true
	# поворот модели
	var hv2 := Vector3(velocity.x, 0, velocity.z)
	if on_fl and mode == "ground" and hv2.length_squared() > 1.5:
		_step_dist += hv2.length() * dt
		if _step_dist > (2.25 if running else 1.6):
			_step_dist = 0.0
			main.sound("step")
	else: _step_dist = 0.0
	var prev_yaw := face_yaw
	if mode != "climb" and hv2.length() > 0.6:
		var want := atan2(-hv2.x, -hv2.z)
		# разворачивается телом, а не мгновенно: на бегу медленнее
		var turn := lerpf(11.0, 6.5, clampf(hv2.length() / RUN, 0.0, 1.0)) * (2.0 if mode != "ground" else 1.0)
		# плавно: мелкая поправка — медленный доворот, крутой разворот — с предельной скоростью
		var diff := angle_difference(face_yaw, want)
		face_yaw += clampf(diff * minf(1.0, dt * 9.0), -turn * dt, turn * dt)
		model.rotation.y = face_yaw
	# ускорение в осях тела и скорость поворота — для наклонов и крена
	if dt > 0.0:
		var a3 := (hv2 - _prev_hv) / dt
		var fwd := Vector3(-sin(face_yaw), 0, -cos(face_yaw))
		var rgt := Vector3(cos(face_yaw), 0, -sin(face_yaw))
		_acc_s = _acc_s.lerp(Vector2(a3.dot(fwd), a3.dot(rgt)), minf(1.0, dt * 10.0))
		_yaw_rate = lerpf(_yaw_rate, angle_difference(prev_yaw, face_yaw) / dt, minf(1.0, dt * 8.0))
	_prev_hv = hv2
	model.motion = {"acc": _acc_s, "yaw_rate": _yaw_rate, "vy": velocity.y}
	var st := "idle"
	var spd := hv2.length()
	match mode:
		"ground": st = ("run" if spd > 6.5 else "walk") if spd > 0.5 else "idle"
		"air": st = "glide" if gliding else "air"
		"hook": st = "hook"
		"climb": st = rc_state if rc_state != "" else "climb"
		"swim": st = "swim"
	model.animate(dt, st, spd)
	model.position.y = -0.95 if mode == "swim" else 0.0
	model.visible = not G.settings.motion or inv_t <= 0.0 or fmod(inv_t, 0.16) > 0.06
	_draw_rope()

## Крюк держится за Колосса — отцепиться, как только тот гибнет (тело прячется, но не удаляется).
func _col_dead(n: Node) -> bool:
	while n != null:
		if "alive" in n and "state" in n:
			return not n.alive or n.state == "dying"
		n = n.get_parent()
	return false

func _reel(dt: float, md: Vector3) -> void:
	if hook_node:
		if not is_instance_valid(hook_node) or not hook_node.is_inside_tree() or not hook_node.is_visible_in_tree() or _col_dead(hook_node):
			detach()
			return
		hook_point = hook_node.global_transform * hook_local
	if not in_hook:
		detach()
		return
	if hook_fly < 1.0:
		# крюк ещё летит — героя пока не тянет
		var fd := reel_pos().distance_to(hook_point)
		hook_fly = minf(1.0, hook_fly + dt * 90.0 / maxf(fd, 3.0))
		if hook_fly >= 1.0: main.sound("latch")
		velocity.y -= GRAV * dt
		return
	var chest := global_position + Vector3(0, 1.0, 0)
	var to := hook_point - chest
	var d := to.length()
	var dir := to / maxf(d, 0.001)
	var vmax := REEL_MAX * float(st.hook_mul)
	if d < 1.6:
		# долетел: висим на точке (или встаём, если сверху ровно)
		velocity = velocity.lerp(Vector3.ZERO, minf(1.0, dt * 10.0))
		if hook_node: velocity = (hook_point - chest) * 8.0
		return
	velocity += dir * REEL_ACC * float(st.hook_mul) * dt
	velocity += md * 14.0 * dt
	velocity.y -= GRAV * 0.25 * dt
	# трос не растягивается: убираем скорость «от точки»
	rope_len = minf(rope_len, d)
	var radial := velocity.dot(dir)
	if radial < 0.0 and d >= rope_len - 0.05:
		velocity -= dir * radial
	if velocity.length() > vmax: velocity = velocity.normalized() * vmax

## Трос — лента к камере (толще издали, чтобы не терялась), с провисом, пока крюк летит; на конце крюк.
func _draw_rope() -> void:
	if not hook_on and not hook_head.visible: return
	rope_mesh.clear_surfaces()
	if not hook_on:
		hook_head.visible = false
		return
	var a := reel_pos()
	var b := a.lerp(hook_point, hook_fly)
	var dist := a.distance_to(b)
	var cam_pos: Vector3 = cam.camera.global_position if cam else a + Vector3(0, 5, 5)
	var seg: int = 7 if int(G.settings.quality) == 0 else 14
	var slack := (1.0 - hook_fly) * 0.08 * dist + 0.02 * dist * (1.0 if mode == "climb" and rc.get("phase", 1) == 0 else 0.0)
	var pts: Array[Vector3] = []
	for i in seg + 1:
		var t := float(i) / seg
		var p := a.lerp(b, t)
		p.y -= slack * 4.0 * t * (1.0 - t)
		pts.append(p)
	rope_mesh.surface_begin(Mesh.PRIMITIVE_TRIANGLES)
	for i in seg:
		var p0 := pts[i]
		var p1 := pts[i + 1]
		var tg := (p1 - p0).normalized()
		var w0 := maxf(0.03, 0.0028 * p0.distance_to(cam_pos))
		var w1 := maxf(0.03, 0.0028 * p1.distance_to(cam_pos))
		var s0 := tg.cross(cam_pos - p0).normalized() * w0
		var s1 := tg.cross(cam_pos - p1).normalized() * w1
		rope_mesh.surface_add_vertex(p0 - s0)
		rope_mesh.surface_add_vertex(p0 + s0)
		rope_mesh.surface_add_vertex(p1 + s1)
		rope_mesh.surface_add_vertex(p0 - s0)
		rope_mesh.surface_add_vertex(p1 + s1)
		rope_mesh.surface_add_vertex(p1 - s1)
	rope_mesh.surface_end()
	hook_head.visible = true
	hook_head.global_position = b
	var dir := (b - pts[seg - 1]).normalized()
	if dir.length() > 0.5:
		hook_head.global_basis = Basis(Quaternion(Vector3.UP, dir)).scaled(Vector3.ONE * 1.6)

func _cine_walk(dt: float) -> void:
	var start: Vector3 = position
	velocity = Vector3.ZERO
	var st := "idle"
	if goal != null:
		var p := px()
		var dx: float = goal.x - p.x
		var dy: float = goal.y - p.y
		var d := sqrt(dx * dx + dy * dy)
		var s: float = goal.get("speed", 60.0) * dt
		if d <= s:
			position.x = goal.x * S
			position.z = goal.y * S
			goal = null
		else:
			position.x += dx / d * s * S
			position.z += dy / d * s * S
			face_dir2(dx, dy)
			st = "walk"
	model.motion = {"acc": Vector2.ZERO, "yaw_rate": 0.0, "vy": 0.0}
	model.animate(dt, st, position.distance_to(start) / maxf(dt, 0.001))
	model.position.y = 0.0
	model.visible = true
