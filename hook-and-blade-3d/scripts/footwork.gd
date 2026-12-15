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
	# Дистанция опоры ограничена длиной ног. В беге основная её часть
	# остаётся за тазом, при ходьбе пятка ставится немного дальше вперёд.
	var distance: float = minf(1.12 * stride, lerpf(0.852, 0.795, pace))
	var support: float = distance / (2.0 * stride)
	var front: float = distance * lerpf(0.404, 0.218, pace)
	var back: float = distance - front
	var heel: float = lerpf(0.18, -0.035, pace)
	var push: float = lerpf(0.56, 0.93, pace)
	var height: float = 0.0
	var z: float = 2.0 * stride * p - front
	if p < support:
		var stance: float = p / support
		var roll: float = maxf(0.0, (stance - 0.46) / 0.54)
		pitch = heel * (1.0 - smoothstep(0.0, 0.19, stance)) - push * roll * roll
	else:
		var swing: float = (p - support) / (1.0 - support)
		# После толчка пятка уходит назад и вверх. К концу переноса
		# стопа уже движется обратно со скоростью опоры, без удара вперёд.
		var trail: float = lerpf(0.072, 0.10, pace)
		var pull: float = lerpf(0.06, 0.065, pace)
		var sweep: float = 2.0 * stride - distance
		if swing < trail:
			z = back + sweep * swing * (1.0 - 0.5 * swing / trail)
		elif swing > 1.0 - pull:
			var remaining: float = 1.0 - swing
			z = -front - sweep * remaining * (1.0 - 0.5 * remaining / pull)
		else:
			z = lerpf(back + 0.5 * sweep * trail, -front - 0.5 * sweep * pull, smoothstep(trail, 1.0 - pull, swing))
		var arc: float = sin(PI * swing)
		var walk_lift: float = 0.028 + 0.022 * (1.0 - swing)
		var run_lift: float = 0.08 + 0.82 * (1.0 - swing) * (1.0 - swing)
		height = arc * lerpf(walk_lift, run_lift, pace)
		var tuck: float = sin(PI * minf(1.0, swing * 2.0))
		pitch = -push - lerpf(0.11, 0.37, pace) * tuck * tuck
		pitch = lerpf(pitch, heel, smoothstep(0.19, 0.795, swing))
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
