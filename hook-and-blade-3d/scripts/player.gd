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
var atk_cd := 0.0
var atk_hit_t := -1.0
var atk_side := 1.0
var face_yaw := 0.0
var held := false        # кат-сцена держит героя
var goal = null          # куда идти в кат-сцене {x, y, speed} (пиксели)
var on_roof := false
var speed_mul := 1.0

# трос
var hook_on := false
var hook_point := Vector3.ZERO
var hook_node: Node3D = null    # к чему прицепились (Колосс)
var hook_local := Vector3.ZERO
var rope_len := 0.0
var rope: MeshInstance3D
var rope_mesh: ImmediateMesh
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
	return 100.0 + float(G.hero.hp_bonus)

func max_tanks() -> int:
	return int(G.hero.tanks)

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
	rm.albedo_color = Color(0.17, 0.14, 0.2)
	rope.material_override = rm
	rope.top_level = true
	add_child(rope)
	hp = max_hp()
	tanks = max_tanks()

func set_px(x: float, y: float, z := 0.0) -> void:
	position = Vector3(x * S, z * S, y * S)
	velocity = Vector3.ZERO
	detach(false)
	mode = "ground"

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
	var rng := HOOK_RANGE + float(G.hero.rope) * S * 2.0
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
		if dt < cos_lim: continue
		var score := (1.0 - dt) * (0.4 if a[1] != null else 1.0)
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
	if mode == "dead" or mode == "climb" or held: return false
	if not aim_ok:
		main.toast("Не за что зацепиться — наведи прицел", 1.2)
		return false
	if not use_gas(GAS_HOOK): return false
	hook_on = true
	hook_point = aim_point
	hook_node = aim_node
	if hook_node: hook_local = hook_node.global_transform.affine_inverse() * aim_point
	rope_len = global_position.distance_to(hook_point) + 0.5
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
			gas = 100.0
			reload_t = 0.9
			main.toast("Баллон сменён (запасных: %d)" % tanks, 1.4)
			return false
		main.toast("Пар кончился! Насос на базе или безопасное место", 1.8)
		return false
	gas -= n
	return true

func steam() -> void:
	if mode == "dead" or held: return
	if not use_gas(GAS_DASH): return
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
		velocity = d * DASH + Vector3(0, 4.0 if not is_on_floor() else 3.0, 0)
		if mode == "ground": mode = "air"
	dash_t = 0.2
	main.sound("steam")

func jump_or_climb_pressed() -> void:
	if held or mode == "dead": return
	if mode == "ground" and wall_ahead().is_empty():
		velocity.y = JUMP
		mode = "air"
	elif mode == "swim":
		velocity.y = 4.0

func attack() -> void:
	if held or mode == "dead" or atk_cd > 0.0 or mode == "climb": return
	atk_cd = 0.36
	atk_side = -atk_side
	model.attack(atk_side)
	atk_hit_t = 0.12
	main.sound("slash")

func hurt_by(dmg: float, from: Vector3) -> void:
	if inv_t > 0.0 or mode == "dead" or held: return
	hp -= dmg
	inv_t = 1.1
	regen_t = 8.0
	var k := (global_position - from)
	k.y = 0
	velocity = k.normalized() * 9.0 + Vector3(0, 6, 0)
	detach(false)
	if mode != "swim": mode = "air"
	hurt.emit(dmg)
	if hp <= 0.0:
		hp = 0.0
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

func wall_ahead() -> Dictionary:
	var fwd := Vector3(-sin(face_yaw), 0, -cos(face_yaw))
	var md := move_dir()
	if md.length() > 0.3: fwd = md.normalized()
	var space := get_world_3d().direct_space_state
	var from := global_position + Vector3(0, 1.0, 0)
	var q := PhysicsRayQueryParameters3D.create(from, from + fwd * 0.9, 1)
	q.exclude = [get_rid()]
	var h := space.intersect_ray(q)
	if h and absf(h.normal.y) < 0.45: return h
	return {}

func can_climb() -> bool:
	return (mode == "ground" or mode == "air" or mode == "climb") and not wall_ahead().is_empty()

# ---------- кадр ----------
func tick(dt: float) -> void:
	inv_t = maxf(0.0, inv_t - dt)
	atk_cd = maxf(0.0, atk_cd - dt)
	reload_t = maxf(0.0, reload_t - dt)
	dash_t = maxf(0.0, dash_t - dt)
	var p := px()
	# здоровье и пар понемногу восстанавливаются
	if mode != "dead":
		regen_t -= dt
		if regen_t <= 0.0 and hp < max_hp(): hp = minf(max_hp(), hp + 2.5 * dt)
		if G.in_safe(p.x, p.y) or G.in_ring(p.x, p.y):
			if gas < 100.0 and mode == "ground": gas = minf(100.0, gas + 12.0 * dt)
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
	if atk_hit_t >= 0.0:
		atk_hit_t -= dt
		if atk_hit_t < 0.0: main.blade_hit(self)
	var md := move_dir()
	var running := in_move.length() > 0.85
	var swim := G.water_at(p.x, p.y) and position.y < 0.6 and mode != "hook"
	if swim and mode != "swim":
		mode = "swim"
		velocity.y = minf(velocity.y, 0.0)
	match mode:
		"ground", "air":
			if not swim and mode == "swim": mode = "ground"
			var target := md * (RUN if running else WALK) * speed_mul
			if is_on_floor() and dash_t <= 0.0:
				var k := minf(1.0, dt * 12.0)
				velocity.x = lerpf(velocity.x, target.x, k)
				velocity.z = lerpf(velocity.z, target.z, k)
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
			if in_climb and not wall_ahead().is_empty():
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
			var w := wall_ahead()
			if not in_climb or w.is_empty():
				# дотянулся до края — перелезаем наверх
				if in_climb:
					var fwd := Vector3(-sin(face_yaw), 0, -cos(face_yaw))
					velocity = fwd * 3.5 + Vector3(0, 5.5, 0)
				mode = "air"
			else:
				var n: Vector3 = w.normal
				face_yaw = atan2(n.x, n.z)
				model.rotation.y = face_yaw
				velocity = -n * 1.0 + Vector3(0, CLIMB, 0)
				# сбоку тоже можно смещаться
				var side := Vector3(n.z, 0, -n.x)
				velocity += side * in_move.x * 2.5
		"hook":
			_reel(dt, md)
	move_and_slide()
	# стою на крыше?
	on_roof = false
	if is_on_floor():
		for i in get_slide_collision_count():
			var col := get_slide_collision(i)
			if col.get_collider() == world.roofs and col.get_normal().y > 0.4: on_roof = true
	# поворот модели
	var hv2 := Vector3(velocity.x, 0, velocity.z)
	if mode != "climb" and hv2.length() > 0.6:
		var want := atan2(-hv2.x, -hv2.z)
		face_yaw = lerp_angle(face_yaw, want, minf(1.0, dt * 12.0))
		model.rotation.y = face_yaw
	var st := "idle"
	var spd := hv2.length()
	match mode:
		"ground": st = ("run" if spd > 6.5 else "walk") if spd > 0.5 else "idle"
		"air": st = "air"
		"hook": st = "hook"
		"climb": st = "climb"
		"swim": st = "swim"
	model.animate(dt, st, spd)
	model.position.y = -0.95 if mode == "swim" else 0.0
	model.visible = inv_t <= 0.0 or fmod(inv_t, 0.16) > 0.06
	_draw_rope()

func _reel(dt: float, md: Vector3) -> void:
	if hook_node:
		if not is_instance_valid(hook_node) or not hook_node.is_inside_tree():
			detach()
			return
		hook_point = hook_node.global_transform * hook_local
	if not in_hook:
		detach()
		return
	var chest := global_position + Vector3(0, 1.0, 0)
	var to := hook_point - chest
	var d := to.length()
	var dir := to / maxf(d, 0.001)
	var vmax := REEL_MAX * (1.0 + 0.2 * float(G.hero.motor))
	if d < 1.6:
		# долетел: висим на точке (или встаём, если сверху ровно)
		velocity = velocity.lerp(Vector3.ZERO, minf(1.0, dt * 10.0))
		if hook_node: velocity = (hook_point - chest) * 8.0
		return
	velocity += dir * REEL_ACC * dt
	velocity += md * 14.0 * dt
	velocity.y -= GRAV * 0.25 * dt
	# трос не растягивается: убираем скорость «от точки»
	rope_len = minf(rope_len, d)
	var radial := velocity.dot(dir)
	if radial < 0.0 and d >= rope_len - 0.05:
		velocity -= dir * radial
	if velocity.length() > vmax: velocity = velocity.normalized() * vmax

func _draw_rope() -> void:
	rope_mesh.clear_surfaces()
	if not hook_on: return
	var a := global_position + Vector3(0.2, 0.9, 0)
	var b := hook_point
	rope_mesh.surface_begin(Mesh.PRIMITIVE_TRIANGLES)
	var cam_pos: Vector3 = cam.camera.global_position if cam else a + Vector3(0, 5, 5)
	var side := (b - a).cross(cam_pos - a).normalized() * 0.035
	rope_mesh.surface_add_vertex(a - side)
	rope_mesh.surface_add_vertex(a + side)
	rope_mesh.surface_add_vertex(b + side)
	rope_mesh.surface_add_vertex(a - side)
	rope_mesh.surface_add_vertex(b + side)
	rope_mesh.surface_add_vertex(b - side)
	rope_mesh.surface_end()

func _cine_walk(dt: float) -> void:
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
	model.animate(dt, st, 2.0 if st == "walk" else 0.0)
	model.position.y = 0.0
	model.visible = true
