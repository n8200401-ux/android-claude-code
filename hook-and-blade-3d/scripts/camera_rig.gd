extends Node3D
## Камера за плечом: поворот свайпом в любую сторону, пружина от стен,
## шире угол обзора на скорости, тряска. В кат-сценах камерой рулит cine.gd.

var target: Node3D
var camera: Camera3D
var arm: SpringArm3D
var pitch_node: Node3D
var yaw := 0.0
var pitch := -0.32
var shake := 0.0
var override := false        # кат-сцена
var ov_pos := Vector3.ZERO
var ov_look := Vector3.ZERO
var _t := 0.0

func _ready() -> void:
	pitch_node = Node3D.new()
	add_child(pitch_node)
	arm = SpringArm3D.new()
	arm.spring_length = 5.2
	arm.margin = 0.25
	arm.collision_mask = 1
	var sh := SphereShape3D.new()
	sh.radius = 0.25
	arm.shape = sh
	pitch_node.add_child(arm)
	camera = Camera3D.new()
	camera.fov = 72.0
	camera.near = 0.1
	camera.far = 420.0
	camera.top_level = true
	add_child(camera)
	camera.make_current()

func look(dx: float, dy: float) -> void:
	yaw -= dx
	pitch = clampf(pitch - dy, -1.35, 1.0)

func snap() -> void:
	if target: global_position = target.global_position + Vector3(0, 1.5, 0)

func tick(dt: float, speed: float) -> void:
	if not G.settings.motion:
		shake = 0.0
		speed = 0.0
	_t += dt
	shake = maxf(0.0, shake - dt * 18.0)
	var sh := Vector3(sin(_t * 61.0), cos(_t * 53.0), sin(_t * 47.0)) * shake * 0.012
	if override:
		camera.global_position = ov_pos + sh
		if ov_pos.distance_to(ov_look) > 0.01:
			camera.look_at(ov_look, Vector3.UP)
		camera.fov = lerpf(camera.fov, 60.0, minf(1.0, dt * 3.0))
		return
	if target:
		var want := target.global_position + Vector3(0, 1.5, 0)
		global_position = global_position.lerp(want, minf(1.0, dt * 14.0))
	rotation.y = yaw
	pitch_node.rotation.x = pitch
	var length := 5.2 + clampf(speed - 8.0, 0.0, 20.0)*.12
	if target and target.gliding: length = maxf(length, 6.9)
	arm.spring_length = lerpf(arm.spring_length, length, minf(1.0, dt*3.0))
	# сдвиг вправо от плеча — только пока справа нет стены, иначе пружина начинается внутри неё
	var side := 0.55
	var right := pitch_node.global_basis.x
	var q := PhysicsRayQueryParameters3D.create(global_position, global_position + right * 0.9, 1)
	if target is CollisionObject3D: q.exclude = [(target as CollisionObject3D).get_rid()]
	var hit := get_world_3d().direct_space_state.intersect_ray(q)
	if not hit.is_empty():
		side = clampf(global_position.distance_to(hit.position) - 0.32, 0.0, 0.55)
	arm.position = Vector3(side, 0, 0)
	var end := arm.global_transform * Vector3(0, 0, arm.get_hit_length())
	camera.global_transform = Transform3D(pitch_node.global_transform.basis, end + sh)
	camera.fov = lerpf(camera.fov, 72.0 + clampf(speed - 9.0, 0.0, 22.0) * 0.7, minf(1.0, dt * 4.0))
