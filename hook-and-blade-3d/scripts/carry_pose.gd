extends RefCounted
## Обе точки на модели заданы в её локальных координатах.
## Плечи и цели кистей считаются в одной системе координат корпуса.
const HAND: Vector3 = Vector3(0, -0.33, -0.03)
const UPPER: float = 0.3
var _nodes: Array[Node3D] = []
var _base: Array[Transform3D] = []
var _weight: float = 0.0
var _raised: float = 0.0
var _previous: String = ""

# Один узел на кисть героя. Меняется только поза перчатки, у жителей
# предплечье с кистью по-прежнему запекается в одну сетку.
var _hands: Array[MeshInstance3D] = []
var _open: Array[Mesh] = []
var _closed: Array[Mesh] = []

func add_hand(hand: MeshInstance3D, side: float, material: Material) -> void:
	_hands.append(hand)
	_open.append(hand.mesh)
	var k: MeshKit = MeshKit.new()
	var glove: Color = Color("#422a20")
	k.ell(Vector3(0, 0.032, 0), Vector3(0.047, 0.029, 0.055), Basis.IDENTITY, glove, 2)
	for i: int in 4:
		var z: float = (i - 1.5) * 0.022
		var color: Color = glove.lightened(0.065 if i % 2 == 0 else 0.035)
		k.curve([Vector3(side * 0.029, 0.029, z), Vector3(side * 0.043, 0, z),
			Vector3(side * 0.031, -0.032, z), Vector3(0, -0.041, z),
			Vector3(-side * 0.017, -0.034, z)], 0.013, 0.01, color, 7)
	k.curve([Vector3(-side * 0.022, 0.031, -0.027), Vector3(-side * 0.04, 0.006, -0.034),
		Vector3(-side * 0.037, -0.022, -0.027), Vector3(-side * 0.014, -0.041, -0.012)],
		0.02, 0.013, glove.lightened(0.08), 8)
	_closed.append(k.build(material, material))

func _hand(i: int, closed: bool, axis: Vector3 = Vector3.BACK) -> void:
	var node: MeshInstance3D = _hands[i]
	var mesh: Mesh = _closed[i] if closed else _open[i]
	if node.mesh != mesh:
		node.mesh = mesh
		if not closed: node.transform = Transform3D.IDENTITY
	if closed:
		var z: Vector3 = axis.normalized()
		var palm: Vector3 = Vector3(0, 0.087, 0.03)
		var y: Vector3 = palm.slide(z)
		if y.length_squared() < 0.000001: y = Vector3.RIGHT.slide(z)
		y = y.normalized()
		node.transform = Transform3D(Basis(y.cross(z), y, z), HAND)

func release() -> void:
	restore()
	_previous = ""
	if not _hands.is_empty():
		_hand(0, false)
		_hand(1, false)

# Процедурная поза — последний слой. Сглаживание обычной анимации всегда
# продолжается с её собственных углов, без накопления поправок локтей.
func restore() -> void:
	for i: int in _nodes.size():
		_nodes[i].transform = _base[i]
	_nodes.clear()
	_base.clear()

func _arm(shoulder: Node3D, elbow: Node3D, target: Vector3, side: float, blend: float) -> void:
	var delta: Vector3 = target - shoulder.position
	var axis: Vector3 = delta.normalized()
	var length: float = clampf(delta.length(), 0.05, UPPER + HAND.length() - 0.001)
	var along: float = (UPPER * UPPER + length * length - HAND.length_squared()) / (2.0 * length)
	var height: float = sqrt(maxf(0.0, UPPER * UPPER - along * along))
	var pole: Vector3 = Vector3(side * 0.55, -1.0, 0.44).slide(axis).normalized()
	var joint: Vector3 = axis * along + pole * height
	var upper: Basis = Basis(Quaternion(Vector3.DOWN, joint.normalized()))
	var lower: Basis = Basis(Quaternion(HAND.normalized(), (delta - joint).normalized()))
	shoulder.basis = upper if blend >= 1.0 else shoulder.basis.orthonormalized().slerp(upper, blend)
	var bend: Basis = upper.transposed() * lower
	elbow.basis = bend if blend >= 1.0 else elbow.basis.orthonormalized().slerp(bend, blend)

func apply(body: Node3D, dt: float, state: String, gait: float, run: float, lag: float) -> void:
	var id: String = body.weapon_id
	if id != _previous:
		_weight = 1.0 if body.stow_mix == 0.0 else 0.0
		_raised = 0.0
		_previous = id
	var prop: Node3D = body.wpn
	if id == "hammer":
		_hand(1, body.stow_mix < 0.29, prop.basis.z)
		return
	if id not in ["spear", "shotgun", "musket"]: return
	var active: bool = state in ["idle", "walk", "run", "air"]
	_weight = move_toward(_weight, 1.0 if active else 0.0, dt * 8.0)
	var blend: float = smoothstep(0.0, 1.0, _weight) * (1.0 - smoothstep(0.0, 0.51, body.stow_mix))
	if blend <= 0.0:
		_raised = 0.0
		_hand(0, false)
		_hand(1, body.stow_mix < 0.29, prop.basis.z)
		return
	_nodes.assign([body.arm_l, body.elbow_l, body.arm_r, body.elbow_r, prop])
	for node: Node3D in _nodes: _base.append(node.transform.orthonormalized())
	var spear: bool = id == "spear"
	var long_gun: bool = id == "musket"
	var stride: float = cos(body.phase - 0.42) * gait
	var sway: float = sin(2.0 * body.phase - 0.94) * gait
	var sprint: float = gait * run
	var right: Vector3 = Vector3(0.165, 0.185, -0.29)
	var yaw: float = 1.01 if long_gun else 1.09
	var pitch: float = 0.39 if long_gun else 0.21
	var handle: Vector3 = Vector3(0, -0.037, 0.035)
	var support: Vector3 = Vector3(0, -0.006 if long_gun else -0.018, -0.409 if long_gun else -0.31)
	if spear:
		right = Vector3(0.236, 0.113, -0.227)
		handle = Vector3(0, 0, 0.17)
		support = Vector3(0, 0, -0.315)
		yaw = 1.08
		pitch = 0.77 - 0.23 * gait - 0.34 * sprint
	right += Vector3(0.013 * stride, 0.049 * sprint + 0.012 * sway + 0.003 * sin(body._t * 2.3), 0.016 * stride - 0.014 * sprint)
	yaw += 0.045 * stride - 0.075 * sprint
	pitch += 0.031 * sway + 0.025 * stride - lag
	# Сохраняем контакт в анимациях действия и при возврате к шагу.
	var k: float = 1.0 - body.atk_t / body.atk_dur
	if spear:
		var reach: float = smoothstep(0.24, 0.53, k) * (1.0 - smoothstep(0.59, 1.0, k))
		var wind: float = smoothstep(0.0, 0.24, k) * (1.0 - smoothstep(0.24, 0.53, k))
		var action: float = wind + reach
		right = right.lerp(Vector3(0.188, 0.214, -0.19 - 0.17 * reach), action)
		yaw = lerpf(yaw, 0.36 - body.torso.rotation.y, action)
		pitch = lerpf(pitch, 0.08, action)
		support.z += 0.18 * reach
		handle.z -= 0.065 * reach
	else:
		var aiming: bool = body.aim_t > 0.0 or body.atk_t > 0.0
		_raised = move_toward(_raised, 1.0 if aiming else 0.0, dt * (9.0 if aiming else 4.8))
		var lift: float = smoothstep(0.0, 1.0, _raised)
		right = right.lerp(Vector3(0.156, 0.434, -0.253), lift)
		yaw = lerpf(yaw, 0.25 - body.torso.rotation.y, lift)
		pitch = lerpf(pitch, 0.015 + 0.16 * exp(-k * 7.0), lift)
		support.z = lerpf(support.z, -0.247, lift)
	var frame: Basis = Basis.from_euler(Vector3(pitch, yaw, 0.0))
	var left: Vector3 = right + frame * (support - handle)
	# Сдвигаем обе цели вместе в пределах досягаемости левой руки.
	var offset: Vector3 = left - body.arm_l.position
	var correction: Vector3 = offset.limit_length(0.613) - offset
	right += correction
	left += correction
	_arm(body.arm_r, body.elbow_r, right, 1.0, blend)
	_arm(body.arm_l, body.elbow_l, left, -1.0, blend)
	var forearm: Basis = body.arm_r.basis * body.elbow_r.basis
	var local: Basis = forearm.transposed() * frame
	prop.basis = local if blend >= 1.0 else prop.basis.orthonormalized().slerp(local, blend)
	prop.position = HAND - prop.basis * handle * blend
	_hand(1, body.stow_mix < 0.29, prop.basis.z)
	var left_arm: Basis = body.arm_l.basis * body.elbow_l.basis
	_hand(0, blend > 0.65, left_arm.transposed() * frame.z)
