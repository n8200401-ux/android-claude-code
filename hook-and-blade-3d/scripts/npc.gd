extends Node3D
## Житель: ходит по своему маршруту, поворачивается к герою, говорит.
## Координаты x, y, z — в пикселях мира, как в веб-версии (кат-сцены и задания пишутся в них).

const S := 1.0 / 15.0

var npc_name := ""
var aid := ""             # ключ из CAST для временных актёров
var lines: Array = []
var li := 0
var x := 0.0
var y := 0.0
var z := 0.0
var patrol = null
var ti := 1
var wait := 0.0
var held := false
var temp := false
var kid := false
var scarecrow := false
var goal = null           # {x, y, speed}
var yaw := 0.0
var walking := false
var body: Node3D
var pose := ""            # "sit" — сидит на скамье
var home_yaw = null       # куда смотреть, когда герой отошёл

func setup(d: Dictionary) -> void:
	npc_name = d.get("name", "")
	aid = d.get("aid", "")
	lines = d.get("lines", ["…"])
	x = d.get("x", 0.0)
	y = d.get("y", 0.0)
	z = d.get("z", 0.0)
	patrol = d.get("patrol", null)
	kid = d.get("kid", false)
	scarecrow = d.get("scarecrow", false)
	var look: Dictionary = (d.get("look", {}) as Dictionary).duplicate()
	# по имени: «Веда», «Торговка», «Ольха» — женщины
	var last: String = npc_name.split(" ")[-1] if npc_name != "" else ""
	if not look.has("female"): look["female"] = last.ends_with("а") or last.ends_with("я")
	look["seed"] = absi(hash(npc_name))
	body = preload("res://scripts/humanoid.gd").new()
	body.setup(look, false, kid)
	add_child(body)
	yaw = PI if randf() < 0.5 else 0.0
	sync()

func sync() -> void:
	position = Vector3(x * S, z * S, y * S)
	rotation.y = yaw

func face_to(dx: float, dy: float) -> void:
	if absf(dx) + absf(dy) > 0.01: yaw = atan2(-dx, -dy)

## шаг к цели; true — дошёл
var _step_at := Vector2i(-1, -1)
## Шаг к цели. Один раз за кадр: сцену, сопровождение и сам житель могут звать его в одном кадре —
## иначе житель идёт вдвое быстрее задуманного.
func step(dt: float) -> bool:
	if goal == null: return true
	var fr := Vector2i(Engine.get_physics_frames(), Engine.get_process_frames())
	if fr == _step_at: return false
	_step_at = fr
	var dx: float = goal.x - x
	var dy: float = goal.y - y
	var d := sqrt(dx * dx + dy * dy)
	var s: float = goal.get("speed", 60.0) * dt
	if d <= s:
		x = goal.x
		y = goal.y
		goal = null
		return true
	x += dx / d * s
	y += dy / d * s
	face_to(dx, dy)
	walking = true
	return false

var _pose_time: float = 0.0

func tick(dt: float, hero: Vector2, cam_pos: Vector3) -> void:
	walking = false
	var quality: int = int(G.settings.quality)
	var limit: float = [30.0, 68.0, 120.0][quality]
	var distance_sq: float = (Vector3(x,z,y) * S).distance_squared_to(cam_pos)
	var far: bool = distance_sq > limit * limit
	visible = not far
	if held:
		if goal != null: step(dt)
	else:
		var pd := Vector2(hero.x - x, hero.y - y).length()
		if scarecrow:
			face_to(hero.x - x, hero.y - y)
		elif pd < 90.0 and pose == "":
			face_to(hero.x - x, hero.y - y)
		elif home_yaw != null:
			yaw = home_yaw
		elif patrol != null:
			if wait > 0.0:
				wait -= dt
			else:
				var t: Array = patrol[ti]
				var dx: float = t[0] - x
				var dy: float = t[1] - y
				var d := sqrt(dx * dx + dy * dy)
				if d < 3.0:
					ti = 1 - ti
					wait = randf_range(1.5, 3.5)
				else:
					var sp := 55.0 if kid else 36.0
					x += dx / d * sp * dt
					y += dy / d * sp * dt
					face_to(dx, dy)
					walking = true
	if far:
		_pose_time = 0.0
		return
	# Маршрут и диалоги обновляются каждый такт. Прореживаем только позу.
	if quality == 0 and not held:
		_pose_time += dt
		# Разносим работу по тактам, чтобы толпа не обновлялась вся одновременно.
		var stride: int = 2 if distance_sq < 64.0 else (4 if distance_sq < 256.0 else 6)
		if (Engine.get_physics_frames() + get_index()) % stride != 0: return
		dt = _pose_time
	_pose_time = 0.0
	var start: Vector3 = position
	var previous: float = rotation.y
	rotation.y = lerp_angle(rotation.y, yaw, minf(1.0, dt * 8.0))
	position = Vector3(x * S, z * S, y * S)
	if not scarecrow:
		var speed: float = position.distance_to(start) / maxf(0.001, dt)
		walking = walking or (speed > 0.3 and speed < 12.0 and pose == "")
		body.motion.yaw_rate = angle_difference(previous, rotation.y) / maxf(0.001, dt)
		body.animate(dt, "walk" if walking else (pose if pose != "" else "idle"), minf(speed, 9.0) if walking else 0.0)

func next_line() -> String:
	var l: String = lines[li % lines.size()]
	li += 1
	return l
