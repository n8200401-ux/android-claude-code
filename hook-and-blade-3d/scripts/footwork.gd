extends RefCounted
## Одна нога. Координаты цели — в системе модели, до наклона и поворота таза.
## В опоре запоминаем пятку, при отталкивании перекатываем подошву на носок.
const THIGH: float = 0.46
const SHIN: float = 0.41
const SOLE: float = 0.097
const HEEL: float = 0.062
const TOE: float = 0.198

var side: float
var thigh: Node3D
var knee: Node3D
var ankle: Node3D
var target: Vector3
var pitch: float = 0.0
var yaw: float = 0.0
var planted: bool = false
var _anchor: Vector3
var _step: float = 1.0
var _from: float = 0.0

func _init(sign_x: float, upper: Node3D, lower: Node3D, foot: Node3D) -> void:
	side = sign_x
	thigh = upper
	knee = lower
	ankle = foot

func release() -> void:
	planted = false
	_step = 1.0
	yaw = 0.0

func stepping() -> bool:
	return _step < 1.0

# На месте одна нога удерживает направление, другая догоняет поворот.
func pivot(dt: float, turn: float, free: bool) -> float:
	yaw = clampf(yaw - turn, -0.86, 0.86)
	if free and not stepping() and absf(yaw) > 0.17:
		_from = yaw
		_step = 0.0
	if stepping():
		_step = minf(1.0, _step + dt / 0.18)
		_from = clampf(_from - turn, -0.86, 0.86)
		yaw = _from * (1.0 - smoothstep(0.0, 1.0, _step))
	return sin(PI * _step)

# p — доля двойного шага с момента касания земли этой ногой.
func place(p: float, stride: float, pace: float, weight: float, spread: float,
		travel: Vector3, turn: float, lift: float) -> void:
	var support: float = minf(0.58, lerpf(0.402, 0.455, pace) / stride)
	var reach: float = support * stride
	var stance: float = clampf(p / support, 0.0, 1.0)
	var swing: float = clampf((p - support) / (1.0 - support), 0.0, 1.0)
	var heel: float = lerpf(0.23, 0.065, pace)
	var push: float = lerpf(0.51, 0.92, pace)
	var height: float = 0.0
	var z: float = lerpf(-reach, reach, stance)
	if p < support:
		pitch = heel * (1.0 - smoothstep(0.0, 0.23, stance)) - push * smoothstep(0.56, 1.0, stance)
	else:
		# Пятка ещё идёт назад, пока колено уже движется вперёд.
		z = lerpf(reach, -reach, smoothstep(0.12, 0.91, swing))
		z += lerpf(0.042, 0.105, pace) * sin(TAU * swing)
		height = sin(PI * swing) * lerpf(0.078, 0.29 + 0.16 * cos(PI * swing), pace)
		pitch = -push - lerpf(0.1, 0.24, pace) * sin(PI * swing)
		pitch = lerpf(pitch, heel, smoothstep(0.26, 0.86, swing))
	var rest: Vector3 = Vector3(side * (0.095 + spread), 0, side * 0.05)
	var spot: Vector3 = rest.rotated(Vector3.UP, yaw).lerp(Vector3(rest.x, 0, z), weight)
	if p < support and weight > 0.96:
		if planted:
			_anchor = _anchor.rotated(Vector3.UP, -turn) - travel
			# На резком развороте и при телепортации не тянем ногу сквозь вторую.
			_anchor = spot + (_anchor - spot).limit_length(0.074)
		else:
			_anchor = spot
		spot = _anchor
		planted = true
	else:
		planted = false
	pitch = pitch * weight - 0.13 * lift
	var contact: float = HEEL if pitch >= 0.0 else -TOE
	spot.z += contact * (1.0 - cos(pitch)) + SOLE * sin(pitch)
	spot.y = SOLE * cos(pitch) + contact * sin(pitch) + height * weight + 0.076 * lift
	target = spot

# До решения для обеих ног опускаем таз настолько, чтобы хватило длины костей.
func height_limit(hips: Node3D) -> float:
	var delta: Vector3 = target - hips.transform * thigh.position
	var reach: float = THIGH + SHIN - 0.001
	return hips.position.y + delta.y + sqrt(maxf(0.0, reach * reach - delta.x * delta.x - delta.z * delta.z))

func solve(hips: Node3D) -> void:
	var delta: Vector3 = target - hips.transform * thigh.position
	var d: float = clampf(delta.length(), absf(THIGH - SHIN) + 0.001, THIGH + SHIN - 0.001)
	var bend: float = acos(clampf((d*d - THIGH*THIGH - SHIN*SHIN) / (2.0*THIGH*SHIN), -1, 1))
	var hip: float = atan2(-delta.z, Vector2(delta.x, delta.y).length()) + atan2(SHIN * sin(bend), THIGH + SHIN * cos(bend))
	var plane: Basis = Basis(Vector3.BACK, atan2(delta.x, -delta.y))
	thigh.basis = hips.basis.transposed() * plane * Basis(Vector3.RIGHT, hip)
	knee.rotation.x = -bend
	var lower: Basis = plane * Basis(Vector3.RIGHT, hip - bend)
	ankle.basis = lower.transposed() * Basis(Vector3.UP, yaw - side * 0.055) * Basis(Vector3.RIGHT, pitch)
