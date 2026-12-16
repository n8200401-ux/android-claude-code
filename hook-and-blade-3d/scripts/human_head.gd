extends RefCounted
## Лицо строится один раз в локальных координатах головы. Размеры в мм от
## линии глаз, Z направлена к затылку. Все детали попадают в общую сетку.
const CENTER: Vector3 = Vector3(0, 0.115, -0.009)
const SIDES: Array[float] = [-1.0, 1.0]
# Высота, полуширина, передняя и задняя границы сечения.
const PROFILE: Array[Vector4] = [
	Vector4(-106, 0, -70, -70), Vector4(-103, 21, -87, -44),
	Vector4(-96, 35, -94, -22), Vector4(-83, 52, -94, 1),
	Vector4(-68, 61, -92, 30), Vector4(-47, 68, -94, 65),
	Vector4(-26, 74, -96, 94), Vector4(-10, 78, -97, 106),
	Vector4(5, 78, -96, 111), Vector4(21, 78, -99, 112),
	Vector4(46, 81, -96, 106), Vector4(70, 76, -87, 94),
	Vector4(92, 63, -68, 78), Vector4(108, 42, -43, 55),
	Vector4(118, 20, -17, 28), Vector4(120, 0, 5, 5)]
var kit: MeshKit
var skin: Color
var hair: Color
var iris: Color
var soft: bool
var old: bool
var style: int
var jaw: float
var nose: float
var eye_x: float
var mouth: float
var brow: float

func build(k: MeshKit, l: Dictionary, hero: bool, child: bool, beard: bool) -> void:
	kit = k
	skin = Color.html(l.get("skin", "#f1c7a0"))
	hair = Color.html(l.get("hair", "#5a3a2a"))
	var hat: String = l.get("hat", "none")
	style = int(l.get("seed", 7))
	soft = l.get("female", false) or child
	old = beard and hair.v > 0.45
	var rng: RandomNumberGenerator = RandomNumberGenerator.new()
	rng.seed = style
	jaw = (0.86 if soft else 1.0) * rng.randf_range(0.94, 1.06)
	nose = (0.68 if child else (0.84 if soft else 1.0)) * rng.randf_range(0.91, 1.1)
	eye_x = rng.randf_range(30.0, 33.0)
	mouth = rng.randf_range(22.0, 26.0) * (0.92 if soft else 1.0)
	brow = 13.5 if hero else rng.randf_range(15.0, 21.0)
	iris = [Color("#89532d"), Color("#527e86"), Color("#66703e"), Color("#697b89")][style % 4]
	_face()
	for side: float in SIDES:
		_eye(side)
		_ear(side)
		var x: float = side * 9.0 * nose
		kit.ell(_at(x, -38.0, 0.9), Vector3(0.0035, 0.00145, 0.0016), Basis(Vector3.BACK, side * 0.24), skin * Color(0.42, 0.25, 0.22), 1)
	_lips()
	_hair(hat, l.get("female", false), hero)
	if beard: _beard()

func _profile(y: float) -> Vector4:
	var i: int = 0
	while i < PROFILE.size() - 2 and PROFILE[i + 1].x < y:
		i += 1
	var t: float = inverse_lerp(PROFILE[i].x, PROFILE[i + 1].x, y)
	var p: Vector4 = PROFILE[i].cubic_interpolate(PROFILE[i + 1], PROFILE[maxi(i - 1, 0)], PROFILE[mini(i + 2, PROFILE.size() - 1)], t)
	p.y *= lerpf(jaw, 0.965 if soft else 1.0, smoothstep(-90, -10, y))
	return p

static func _bell(x: float, y: float, cx: float, cy: float, w: float, h: float) -> float:
	var a: float = (x - cx) / w
	var b: float = (y - cy) / h
	return exp(-a * a - b * b)

# Общая поверхность для кожи, век, бровей и губ. X симметричен относительно переносицы.
func _front(x: float, y: float, p: Vector4) -> float:
	x = absf(x)
	var c: float = sqrt(maxf(0.0, 1.0 - pow(x / maxf(p.y, 0.001), 2)))
	var mid: float = (p.z + p.w) * 0.5
	var z: float = lerpf(mid, p.z, c)
	var strength: float = 0.64 if soft else 1.0
	var depth: float = 5.4 * _bell(x, y, eye_x, 1, 21, 12)
	depth -= 5.2 * strength * _bell(x, y, 28, 16, 29, 9)
	depth -= 8.7 * _bell(x, y, 49, -17, 24, 27)
	depth += 1.75 * strength * _bell(x, y, 49, -47, 15, 20)
	depth -= 4.0 * _bell(x, y, 29, -67, 21, 18)
	depth += 3.0 * _bell(x, y, 0, -76, 19, 5)
	depth -= 3.5 * _bell(x, y, 0, -88, 20, 10)
	depth -= 5.0 * _bell(x, y, 0, -57, 26, 12)
	# Спинка, кончик, крылья носа и углубление над губой.
	var nx: float = x / nose
	var bridge: float = 8.0 + 9.0 * smoothstep(11, 36, -y)
	bridge *= smoothstep(-45, -30, y) * smoothstep(-27, 1, -y)
	depth -= nose * (bridge * exp(-pow(nx / 9.8, 2)) + 10.0 * _bell(nx, y, 0, -31, 8.4, 8) + 8.4 * _bell(nx, y, 12, -33, 5.1, 5.0))
	depth -= 1.85 * _bell(x, y, 4, -48, 2.8, 6)
	return z + depth * smoothstep(0, 0.55, c)

func _at(x: float, y: float, raised: float = 0.0) -> Vector3:
	return CENTER + Vector3(x, y, _front(x, y, _profile(y)) - raised) * 0.001

func _face() -> void:
	# Сетка плотнее у носа и глаз. Мягкие тени под бровями и носом,
	# тёплые оттенки щёк хранятся в вершинах и поворачиваются вместе с головой.
	var heights: Array[float] = [-106, -103, -100, -96, -90, -84, -79, -75, -70, -66, -61, -57, -53, -49, -45, -42, -40, -38, -36, -34, -32, -29, -26, -22, -18, -14, -10, -7, -4, 0, 4, 8, 12, 16, 20, 25, 33, 45, 57, 70, 82, 92, 101, 108, 114, 118, 120]
	var cols: int = 44
	if kit.detail == 0:
		cols = 24
		heights = [-106, -100, -90, -79, -70, -61, -53, -45, -40, -36, -32, -26, -18, -10, -4, 0, 8, 16, 25, 45, 70, 92, 108, 120]
	var points: Array[Vector3] = []
	var tones: Array[Color] = []
	var normals: Array[Vector3] = []
	for y: float in heights:
		var p: Vector4 = _profile(y)
		for i in cols:
			var s: float = 2.0 * i / cols - 1.0
			var theta: float = PI * (0.31 * s + 0.69 * s * s * s)
			var x: float = p.y * sin(theta)
			var z: float = (p.z + p.w - (p.w - p.z) * cos(theta)) * 0.5
			var tone: Color = skin
			if cos(theta) > 0:
				z = _front(x, y, p)
				var a: float = absf(x)
				var shade: float = 0.38 * _bell(a, y, eye_x, 4, 23, 11) + 0.18 * _bell(a, y, 4, -39, 17, 5)
				shade += 0.15 * _bell(a, y, 0, -72, 18, 6) + 0.23 * _bell(a, y, 62, 15, 13, 45)
				shade += 0.28 * smoothstep(26, 79, y) + 0.12 * _bell(a, y, 17, -29, 6, 17)
				if old:
					shade += 0.20 * _bell(a, y, 23.0 - 0.37 * (y + 49), -49, 3.5, 18)
					shade += 0.13 * _bell(a, y, 25, 39 + 2 * cos(x * 0.1), 30, 2.8)
				shade += (0.22 if old else 0.065) * _bell(a, y, eye_x, -9, 18, 5)
				var blush: float = 0.21 * _bell(a, y, 46, -21, 21, 15) + 0.16 * _bell(a, y, 0, -29, 14, 10)
				tone = skin.lerp(skin * Color(1.04, 0.62, 0.62), blush).lerp(skin * Color(0.43, 0.21, 0.22), shade)
				if not soft:
					tone = tone.lerp(tone * Color(0.71, 0.78, 0.85), smoothstep(45, 89, -y) * 0.56)
			points.append(CENTER + Vector3(x, y, z) * 0.001)
			tones.append(tone)
	for j in heights.size():
		for i in cols:
			var dx: Vector3 = points[j * cols + (i + 1) % cols] - points[j * cols + (i + cols - 1) % cols]
			var dy: Vector3 = points[mini(j + 1, heights.size() - 1) * cols + i] - points[maxi(j - 1, 0) * cols + i]
			var n: Vector3 = dy.cross(dx).normalized()
			if j == 0: n = Vector3.DOWN
			if j == heights.size() - 1: n = Vector3.UP
			normals.append(n)
	for j in heights.size() - 1:
		for i in cols:
			var a: int = j * cols + i
			var b: int = j * cols + (i + 1) % cols
			for id: int in [a, b, b + cols, a, b + cols, a + cols]:
				kit.st.set_normal(normals[id])
				kit.st.set_color(tones[id])
				kit.st.add_vertex(points[id])
			kit.n_main += 6

# Полоса на передней поверхности. Контур задаёт две точки на каждом шаге.
func _strip(path: Callable, color: Color, steps: int = 12) -> void:
	var pair: Array = path.call(-1.0)
	var n: Vector3 = Vector3.FORWARD
	for i in steps:
		var next: Array = path.call(2.0 * (i + 1) / steps - 1.0)
		var along: Vector3 = next[0] - pair[0]
		var span: Vector3 = (pair[1] - pair[0]) + (next[1] - next[0])
		var normal: Vector3 = span.cross(along).normalized()
		if normal.z > 0: normal = -normal
		normal = normal.lerp(Vector3.FORWARD, 0.37).normalized()
		if i == 0: n = normal
		kit.tri_n(pair[0], pair[1], next[1], n, n, normal, color)
		kit.tri_n(pair[0], next[1], next[0], n, normal, normal, color)
		n = normal
		pair = next

func _eye(side: float) -> void:
	var ink: Color = hair.darkened(0.42)
	var width: float = 15.1 if soft else 14.7
	var height: float = 5.7 if soft else (4.2 if old else 4.9)
	var base: Vector3 = _at(side * eye_x, 0)
	# Выпуклая поверхность ограничена миндалевидным разрезом век.
	var lens: Callable = func(t: float, y: float, d: float) -> Vector3:
		return base + Vector3(side * t * width, y, 4.6 * t + 4.0 * t * t + 0.042 * y * y - 5.5 - d) * 0.001
	var lid: Callable = func(t: float, upper: bool) -> float:
		var h: float = height * pow(maxf(0, 1.0 - t * t), 0.79)
		return t * 1.85 + (h * (1.0 - 0.17 * t) if upper else -h * (0.84 + 0.14 * t))
	var white: Callable = func(t: float) -> Array:
		return [lens.call(t, lid.call(t, false), 0), lens.call(t, lid.call(t, true), 0)]
	kit.mid = 0.2
	_strip(white, Color("#e2d5c6"), 16)
	# Радужка обрезается тем же контуром, что и белок.
	kit.mid = 0.1
	for layer: int in 3:
		var radius: float = [6.6, 5.5, 3.1][layer]
		var color: Color = [iris.darkened(0.68), iris, Color("#181625")][layer]
		var disk: Callable = func(u: float) -> Array:
			var t: float = (radius * u - 0.65) / width
			var h: float = radius * sqrt(maxf(0, 1.0 - u * u))
			var depth: float = 1.25 + layer * 0.54
			return [lens.call(t, maxf(0.75 - h, lid.call(t, false)), depth), lens.call(t, minf(0.75 + h, lid.call(t, true)), depth)]
		_strip(disk, color, 14)
	kit.ell(lens.call(-side * 0.16, 2.4, 3.0), Vector3.ONE * 0.00118, Basis.IDENTITY, Color.WHITE, 1)
	for upper: bool in [false, true]:
		var sign_y: float = 1.0 if upper else -1.0
		var fold: Callable = func(t: float) -> Array:
			var y: float = lid.call(t, upper)
			var outer: float = y + sign_y * (3.4 + 5.1 * (1.0 - t * t))
			return [lens.call(t, y, 2.1), _at(side * (eye_x + width * t), outer, 0.75)]
		kit.mid = 0.3 if upper else 0.4
		_strip(fold, skin * (Color(0.8, 0.68, 0.62) if upper else Color(0.94, 0.88, 0.84)), 16)
		var rim: Callable = func(t: float) -> Array:
			var y: float = lid.call(t, upper)
			var w: float = (1.85 if upper else 0.82) * (1.0 - 0.5 * t * t)
			return [lens.call(t, y - sign_y * 0.45, 2.6), lens.call(t, y + sign_y * w, 2.95)]
		if upper: kit.mid = 0.8
		_strip(rim, Color("#372224") if upper else skin * Color(0.63, 0.44, 0.43), 16)
	var crease: Callable = func(t: float) -> Array:
		var x: float = side * (eye_x + width * t)
		var y: float = lid.call(t, true) + 2.3 + 1.9 * (1.0 - t * t)
		var h: float = (1.0 - t * t) * 0.68
		return [_at(x, y - h, 3.1), _at(x, y + h, 3.1)]
	kit.mid = MeshKit.PLAIN
	_strip(crease, skin * Color(0.69, 0.51, 0.46))
	var arch: Callable = func(t: float) -> Array:
		var x: float = side * (eye_x + 4.0 + t * 21.0)
		var y: float = brow + 4.6 * (1.0 - t * t) + (1.1 if soft else 2.4) * t - 3.4 * smoothstep(0.36, 1.0, t)
		var w: float = (2.25 if soft else 3.3) * (1.0 - 0.4 * t - 0.55 * t * t)
		return [_at(x, y - w, 2.7), _at(x, y + w, 2.7)]
	kit.mid = 0.5
	_strip(arch, ink.lerp(hair, 0.32))
	kit.mid = MeshKit.PLAIN

func _ear(side: float) -> void:
	var at: Vector3 = CENTER + Vector3(0.078 * side, -0.012, 0.004)
	var rot: Basis = Basis(Vector3.UP, -side * 0.83) * Basis(Vector3.RIGHT, 0.2)
	kit.ell(at, Vector3(0.016, 0.031, 0.009), rot, skin * Color(0.98, 0.9, 0.88), 2)
	kit.ell(at + rot.z * (-0.005), Vector3(0.011, 0.021, 0.006), rot, skin * Color(0.75, 0.53, 0.51), 2)
	kit.mus(at - rot.z * 0.012 + rot.y * 0.012, at - rot.z * 0.01 - rot.y * 0.009, 0.004, 0.003, skin.darkened(0.06), 1)

func _lips() -> void:
	var lip: Color = skin * (Color(0.93, 0.63, 0.66) if soft else Color(0.92, 0.78, 0.76))
	var line: Callable = func(t: float) -> float:
		return -60.0 + (2.2 if soft else 0.4) * t * t - 0.44 * cos(t * TAU)
	for top: bool in [true, false]:
		var shape: Callable = func(t: float) -> Array:
			var x: float = mouth * t
			var y: float = line.call(t)
			var h: float = (1.0 - t * t) * ((4.1 + 1.8 * sin(absf(t) * PI) if top else -6.3) * (1.0 if soft else 0.74))
			return [_at(x, y, 0.9 + 2.1 * (1.0 - t * t)), _at(x, y + h, 0.8)]
		kit.mid = MeshKit.PLAIN if top else 0.6
		_strip(shape, lip.darkened(0.085) if top else lip, 16)
	var crease: Callable = func(t: float) -> Array:
		var y: float = line.call(t)
		return [_at(mouth * t, y - 0.7, 3.5 - 1.8 * t * t), _at(mouth * t, y + 0.72, 3.5 - 1.8 * t * t)]
	kit.mid = 0.7
	_strip(crease, lip.darkened(0.64), 16)
	kit.mid = MeshKit.PLAIN

# Пучок волос с эллиптическим сечением, сужается к кончику.
func _lock(a: Vector3, b: Vector3, c: Vector3, width: float, depth: float, outward: Vector3, color: Color) -> void:
	var strand: Callable = func(u: float, v: float) -> Vector3:
		var along: Vector3 = (b - a).lerp(c - b, v).normalized()
		var across: Vector3 = along.cross(outward).normalized()
		var normal: Vector3 = across.cross(along)
		var r: float = (0.67 + 0.53 * sin(v * PI)) * sqrt(1.0 - v * v)
		var offset: Vector3 = across * (width * cos(TAU * u)) + normal * (depth * sin(TAU * u))
		return CENTER + (a.lerp(b, v).lerp(b.lerp(c, v), v) + offset * r) * 0.001
	kit.surf(strand, 6, 5, color)

func _hair(hat: String, long_hair: bool, hero: bool) -> void:
	var covered: bool = hat in ["cap", "helmet", "hood", "kerchief", "straw"]
	var cap: Callable = func(u: float, v: float) -> Vector3:
		var theta: float = TAU * (u - 0.5)
		var end: float = lerpf(1.02, 2.34, smoothstep(0.62, 2.42, absf(theta)))
		end += 0.06 * sin(5.0 * theta + float(style % 31)) + (0.04 if hero else 0.0)
		var phi: float = end * v
		var wave: float = 1.0 + (0.018 * sin(18 * theta + phi * 3) + 0.012 * cos(17 * theta - phi * 2)) * v
		return CENTER + Vector3(0.091 * sin(theta) * sin(phi) * wave, 0.007 + 0.13 * cos(phi), 0.006 - 0.117 * cos(theta) * sin(phi) * wave)
	kit.surf(cap, 40, 10, hair.darkened(0.14))
	for side: float in SIDES:
		var normal: Vector3 = Vector3(side, 0, -0.12)
		_lock(Vector3(side * 62, 74, -51), Vector3(side * 88, 30, -41), Vector3(side * 73, -26, -23), 17, 10, normal, hair)
		if not covered:
			for i in 4:
				var z: float = -49.0 + i * 29.0
				_lock(Vector3(side * 56, 91, z * 0.54), Vector3(side * 96, 48, z - 10), Vector3(side * 73, -7 - i * 7, z + 33), 21, 7, normal, hair.lightened(0.014 * i))
		if long_hair and hat != "hood":
			_lock(Vector3(side * 68, 49, -45), Vector3(side * 99, -41, -52), Vector3(side * 69, -141, -22), 14, 9, normal, hair.lightened(0.06))
	if long_hair and hat != "hood":
		for i in 11:
			var angle: float = 1.36 + i * 0.356
			var ray: Vector3 = Vector3(sin(angle), 0, -cos(angle))
			var length: float = 179.0 + (style % 3) * 32.0 + 20.0 * sin(4.0 * i)
			_lock(ray * 69 + Vector3.UP * 65, ray * 128 + Vector3(0, -70, 15), ray * 74 + Vector3(0, -length, 47), 29, 17, ray, hair.lightened(0.025 * (i % 3)))
	if covered: return
	# Пробор, чёлка и неровная кромка на затылке.
	var flip: float = 1.0 if style % 2 == 1 else -1.0
	if old or (not hero and not long_hair and style % 3 == 2):
		# Высокая линия лба, волосы зачёсаны назад.
		for i in 7:
			var x: float = (i - 3) * 19.0
			_lock(Vector3(x, 55 + 6 * cos(i * 2.4), -69 + x * x * 0.007), Vector3(x - 20, 172 - 0.016 * x * x, -93), Vector3(x * 1.14, 104 - 0.009 * x * x, 57), 18, 13, Vector3.UP, hair.lightened(0.033 * (i % 3)))
	elif long_hair:
		for side: float in SIDES:
			for i in 4:
				_lock(Vector3(-8, 71 + 11 * i, -82 + i * 17), Vector3(side * 86, 82 + 14 * i, -108 + 11 * i), Vector3(side * 84, 5 - 6 * i, -33 + 15 * i), 17, 13, Vector3(0, 0.6, -1), hair.lightened(0.024 * i))
	else:
		_fringe(flip, hero)
	for i in 9:
		var angle: float = 1.85 + i * 0.32
		var ray: Vector3 = Vector3(sin(angle), 0, -cos(angle))
		_lock(ray * 66 + Vector3.UP * 89, ray * 124 + Vector3.UP * 13, ray * 65 - Vector3.UP * (65 + 11 * sin(2.8 * i)), 23, 12, ray, hair.lightened(0.018 * (i % 3)))

func _fringe(flip: float, hero: bool) -> void:
	for i in 7:
		var t: float = i/6.0
		var a: Vector3 = Vector3(flip * (-44 + 20 * t), 65 + 49 * t, -76 + 53 * t)
		var b: Vector3 = Vector3(flip * (-19 + 94 * t), 67 + 63 * t, -147 + 61 * t)
		var c: Vector3 = Vector3(flip * (23 + 54 * sin(t * 1.68)), 31 + 30 * t + 10 * sin(i * 4.1), -103 + 81 * t)
		_lock(a, b, c, 12 + 9 * t, 8 + 4 * t, Vector3(0, 0.6, -1), hair.lightened(0.03 * (i % 3)))
	if hero:
		_lock(Vector3(-44, 74, -67), Vector3(-50, 61, -108), Vector3(-19, 24, -102), 8, 6, Vector3.FORWARD, hair.lightened(0.035))
	for i in 3:
		_lock(Vector3(-flip * 36, 76, -63 + i * 21), Vector3(-flip * 73, 88, -92 + i * 23), Vector3(-flip * (70 + i * 5), 23 - i * 8, -61 + i * 21), 15, 9, Vector3(-flip, 0, -1), hair.lightened(0.025 * i))

func _beard() -> void:
	var beard: Callable = func(u: float, v: float) -> Vector3:
		var t: float = u * 2.0 - 1.0
		var edge: float = -73.0 + 60.0 * pow(absf(t), 2.1)
		var y: float = lerpf(edge, -102.0, v)
		var x: float = _profile(y).y * t * 0.988
		return _at(x, y, 2.0 + 9.0 * v + sin(t * 38.0) * 1.6) + Vector3(t * 0.003, -0.022 * v * v, 0.016 * v * v * v)
	kit.surf(beard, 32, 8, hair.darkened(0.12), true, false)
	for s: float in SIDES:
		for i in 4:
			_lock(Vector3(0, -47, -100), Vector3(s * 19, -45 - i * 2, -113), Vector3(s * (34 - i * 3), -68 - i * 2, -87 - i * 3), 5.5, 5, Vector3.FORWARD, hair.lightened(0.025 * i))
