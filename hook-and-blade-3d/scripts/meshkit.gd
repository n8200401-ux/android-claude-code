class_name MeshKit
extends RefCounted
## Сборка геометрии в одну сетку, цвет — в вершинах.
## Альфа цвета — вид поверхности для шейдера (кладка, черепица, доски, листва…), см. toon.gdshader.
## Две поверхности: обычная и «светящаяся» (окна, фонари, огонь, камни Круга).
## Нормали считаются от центра фигуры, так что порядок обхода вершин не важен.

const STONE := 0.9
const TILE := 0.8
const WOOD := 0.7
const LEAF := 0.6
const PLASTER := 0.5
const THATCH := 0.4
const ROCK := 0.3
const METAL := 0.2
const BARK := 0.1
const PLAIN := 1.0
const SKIN := 0.0
const CANVAS := 0.15

var st: SurfaceTool
var glow: SurfaceTool
var n_main := 0
var n_glow := 0
var mid := PLAIN        # вид поверхности для следующих фигур
var detail := 2         # 0 низкое, 1 среднее, 2 высокое
var dry := false        # мир уже запечён: фигуры не строим
var auto: Array = []    # [[цвет, вид], ...] — фигуры без вида получают его по цвету палитры

func _init(q := 2) -> void:
	detail = q
	st = SurfaceTool.new()
	st.begin(Mesh.PRIMITIVE_TRIANGLES)
	glow = SurfaceTool.new()
	glow.begin(Mesh.PRIMITIVE_TRIANGLES)

func _emit(s: SurfaceTool, a: Vector3, b: Vector3, c: Vector3, na: Vector3, nb: Vector3, nc: Vector3, col: Color) -> void:
	col.a = mid
	if mid == PLAIN and not auto.is_empty():
		for e in auto:
			var ec: Color = e[0]
			if absf(ec.r - col.r) + absf(ec.g - col.g) + absf(ec.b - col.b) < 0.012:
				col.a = e[1]
				break
	s.set_color(col)
	s.set_normal(na)
	s.add_vertex(a)
	s.set_normal(nb)
	s.add_vertex(b)
	s.set_normal(nc)
	s.add_vertex(c)
	if s == st: n_main += 3
	else: n_glow += 3

func tri(a: Vector3, b: Vector3, c: Vector3, col: Color, center: Vector3, lit := false) -> void:
	if dry: return
	var n := (c - a).cross(b - a)
	if n.length_squared() < 1e-14: return
	n = n.normalized()
	if n.dot((a + b + c) / 3.0 - center) < 0.0:
		_emit(glow if lit else st, a, c, b, -n, -n, -n, col)
	else:
		_emit(glow if lit else st, a, b, c, n, n, n, col)

## треугольник с нормалями в вершинах (гладкий)
func tri_n(a: Vector3, b: Vector3, c: Vector3, na: Vector3, nb: Vector3, nc: Vector3, col: Color, lit := false) -> void:
	if dry: return
	var n := (c - a).cross(b - a)
	if n.length_squared() < 1e-14: return
	if n.dot(na + nb + nc) < 0.0:
		_emit(glow if lit else st, a, c, b, na, nc, nb, col)
	else:
		_emit(glow if lit else st, a, b, c, na, nb, nc, col)

func quad(a: Vector3, b: Vector3, c: Vector3, d: Vector3, col: Color, center: Vector3, lit := false) -> void:
	if dry: return
	tri(a, b, c, col, center, lit)
	tri(a, c, d, col, center, lit)

## Коробка: base — центр низа, size — ширина (x), высота (y), глубина (z), поворот yaw.
## top — во сколько раз верх уже низа (для контрфорсов, труб, постаментов).
func box(base: Vector3, size: Vector3, col: Color, yaw := 0.0, lit := false, top_col = null, top := 1.0) -> void:
	if dry: return
	var hx := size.x * 0.5
	var hz := size.z * 0.5
	var b := Basis(Vector3.UP, yaw)
	var p: Array[Vector3] = []
	for k in 2:
		var sc := 1.0 if k == 0 else top
		for c in [Vector2(-hx, -hz), Vector2(hx, -hz), Vector2(hx, hz), Vector2(-hx, hz)]:
			p.append(base + b * Vector3(c.x * sc, size.y * k, c.y * sc))
	var ctr := base + Vector3(0, size.y * 0.5, 0)
	var tc: Color = col if top_col == null else top_col
	quad(p[4], p[5], p[6], p[7], tc, ctr, lit)
	quad(p[0], p[1], p[2], p[3], col.darkened(0.2), ctr, lit)
	for i in 4:
		var j := (i + 1) % 4
		quad(p[i], p[j], p[j + 4], p[i + 4], col, ctr, lit)

## Коробка, повёрнутая произвольно (балки фахверка, стропила, доски)
## Брус от a до b: w — ширина, h — толщина. face — куда смотрит толщина (нормаль стены),
## чтобы брус каркаса лежал на стене плашмя, а не торчал ребром.
func beam(a: Vector3, b: Vector3, w: float, h: float, col: Color, face := Vector3.ZERO) -> void:
	if dry: return
	var axis := b - a
	var l := axis.length()
	if l < 0.001: return
	var d := axis / l
	var u: Vector3
	var v: Vector3
	var fp := face - d * face.dot(d)
	if fp.length() > 0.01:
		v = fp.normalized() * h * 0.5
		u = d.cross(v).normalized() * w * 0.5
	else:
		var up := Vector3.UP if absf(d.y) < 0.9 else Vector3.FORWARD
		u = d.cross(up).normalized() * w * 0.5
		v = u.cross(d).normalized() * h * 0.5
	var c := (a + b) * 0.5
	var P := [a - u - v, a + u - v, a + u + v, a - u + v, b - u - v, b + u - v, b + u + v, b - u + v]
	for f in [[0, 1, 2, 3], [4, 5, 6, 7], [0, 1, 5, 4], [1, 2, 6, 5], [2, 3, 7, 6], [3, 0, 4, 7]]:
		quad(P[f[0]], P[f[1]], P[f[2]], P[f[3]], col, c)

## Цилиндр или конус (r1 = 0) по вертикали; при seg >= 8 бока гладкие
func cyl(base: Vector3, r0: float, r1: float, h: float, col: Color, seg := 8, lit := false, top_col = null, rot := 0.0, cap_bottom := true) -> void:
	if dry: return
	var ctr := base + Vector3(0, h * 0.5, 0)
	var tc: Color = col if top_col == null else top_col
	var smooth := seg >= 8
	var slope := (r0 - r1) / maxf(h, 0.001)
	for i in seg:
		var a0 := rot + TAU * i / seg
		var a1 := rot + TAU * (i + 1) / seg
		var d0 := Vector3(cos(a0), 0, sin(a0))
		var d1 := Vector3(cos(a1), 0, sin(a1))
		var b0 := base + d0 * r0
		var b1 := base + d1 * r0
		var t0 := base + d0 * r1 + Vector3(0, h, 0)
		var t1 := base + d1 * r1 + Vector3(0, h, 0)
		var n0 := (d0 + Vector3(0, slope, 0)).normalized()
		var n1 := (d1 + Vector3(0, slope, 0)).normalized()
		if r1 > 0.001:
			if smooth:
				tri_n(b0, b1, t1, n0, n1, n1, col, lit)
				tri_n(b0, t1, t0, n0, n1, n0, col, lit)
			else:
				quad(b0, b1, t1, t0, col, ctr, lit)
			tri(base + Vector3(0, h, 0), t0, t1, tc, ctr, lit)
		else:
			if smooth:
				tri_n(b0, b1, base + Vector3(0, h, 0), n0, n1, (n0 + n1).normalized(), col, lit)
			else:
				tri(b0, b1, base + Vector3(0, h, 0), col, ctr, lit)
		if cap_bottom: tri(base, b0, b1, col.darkened(0.25), ctr, lit)

## Цилиндр между двумя точками (ветка, бревно, жердь); гладкий при seg >= 6
func rod(a: Vector3, b: Vector3, r: float, col: Color, seg := 6, r_end := -1.0) -> void:
	if dry: return
	var axis := b - a
	var l := axis.length()
	if l < 0.001: return
	var dir := axis / l
	var up := Vector3.UP if absf(dir.y) < 0.95 else Vector3.RIGHT
	var u := dir.cross(up).normalized()
	var v := dir.cross(u).normalized()
	var re := r if r_end < 0.0 else r_end
	var ctr := (a + b) * 0.5
	for i in seg:
		var a0 := TAU * i / seg
		var a1 := TAU * (i + 1) / seg
		var o0 := u * cos(a0) + v * sin(a0)
		var o1 := u * cos(a1) + v * sin(a1)
		if seg >= 6:
			tri_n(a + o0 * r, a + o1 * r, b + o1 * re, o0, o1, o1, col)
			tri_n(a + o0 * r, b + o1 * re, b + o0 * re, o0, o1, o0, col)
		else:
			quad(a + o0 * r, a + o1 * r, b + o1 * re, b + o0 * re, col, ctr)
		tri(a, a + o0 * r, a + o1 * r, col, ctr)
		tri(b, b + o0 * re, b + o1 * re, col, ctr)

## Ломаная из цилиндров (изогнутая ветка, корень, ребро)
func curve(pts: Array, r0: float, r1: float, col: Color, seg := 6) -> void:
	if dry: return
	for i in pts.size() - 1:
		var t0 := float(i) / (pts.size() - 1)
		var t1 := float(i + 1) / (pts.size() - 1)
		rod(pts[i], pts[i + 1], lerpf(r0, r1, t0), col, seg, lerpf(r0, r1, t1))

static var _sphere_cache := {}

static func _sphere(level: int) -> Array:
	if _sphere_cache.has(level): return _sphere_cache[level]
	var v: Array[Vector3] = [Vector3(1, 0, 0), Vector3(-1, 0, 0), Vector3(0, 1, 0), Vector3(0, -1, 0), Vector3(0, 0, 1), Vector3(0, 0, -1)]
	var tris := [[v[0], v[2], v[4]], [v[4], v[2], v[1]], [v[1], v[2], v[5]], [v[5], v[2], v[0]], [v[0], v[4], v[3]], [v[4], v[1], v[3]], [v[1], v[5], v[3]], [v[5], v[0], v[3]]]
	for l in level:
		var out := []
		for t in tris:
			var ab: Vector3 = (t[0] + t[1]).normalized()
			var bc: Vector3 = (t[1] + t[2]).normalized()
			var ca: Vector3 = (t[2] + t[0]).normalized()
			out.append_array([[t[0], ab, ca], [ab, t[1], bc], [ca, bc, t[2]], [ab, bc, ca]])
		tris = out
	_sphere_cache[level] = tris
	return tris

## Комок: сфера, «помятая» шумом (крона, куст, камень, мышца). smooth — гладкие нормали.
func blob(center: Vector3, rad: Vector3, col: Color, seed := 0.0, rough := 0.18, lit := false, bottom_col = null, level := -1, smooth := true, yaw := 0.0) -> void:
	if dry: return
	if level < 0:
		var big := maxf(rad.x, maxf(rad.y, rad.z))
		level = 1 if big < 0.6 or detail == 0 else (2 if detail >= 1 else 1)
	var bc2: Color = col.darkened(0.18) if bottom_col == null else bottom_col
	var bs := Basis(Vector3.UP, yaw)
	for t in _sphere(level):
		var pts: Array[Vector3] = []
		var ns: Array[Vector3] = []
		for p in t:
			var j := 1.0 + rough * (sin(p.x * 7.1 + seed * 3.7) * cos(p.z * 5.3 + p.y * 4.1 + seed) * 0.7 + sin(p.y * 13.0 + seed) * 0.3)
			pts.append(center + bs * Vector3(p.x * rad.x, p.y * rad.y, p.z * rad.z) * j)
			ns.append(bs * Vector3(p.x / rad.x, p.y / rad.y, p.z / rad.z).normalized())
		var my: float = (t[0].y + t[1].y + t[2].y) / 3.0
		var cc: Color = col if my > -0.25 else bc2
		if smooth: tri_n(pts[0], pts[1], pts[2], ns[0], ns[1], ns[2], cc, lit)
		else: tri(pts[0], pts[1], pts[2], cc, center, lit)

## Эллипсоид с любым поворотом (мышца, сустав, палец)
func ell(center: Vector3, rad: Vector3, bs: Basis, col: Color, level := -1, rough := 0.0, seed := 0.0) -> void:
	if dry: return
	if level < 0: level = 2 if detail >= 1 else 1
	for t in _sphere(level):
		var pts: Array[Vector3] = []
		var ns: Array[Vector3] = []
		for p in t:
			var j := 1.0
			if rough > 0.0: j += rough * sin(p.x * 6.1 + seed * 3.7) * cos(p.z * 5.3 + p.y * 4.1 + seed)
			pts.append(center + bs * (Vector3(p.x * rad.x, p.y * rad.y, p.z * rad.z) * j))
			ns.append((bs * Vector3(p.x / rad.x, p.y / rad.y, p.z / rad.z)).normalized())
		tri_n(pts[0], pts[1], pts[2], ns[0], ns[1], ns[2], col)

## Эллипсоид, вытянутый от точки a к точке b (мышца по кости); w — толщина вбок, d — вперёд
func mus(a: Vector3, b: Vector3, w: float, d: float, col: Color, level := -1) -> void:
	if dry: return
	var ax := b - a
	var l := ax.length()
	if l < 0.001: return
	var y := ax / l
	var fwd := Vector3(0, 0, -1)
	if absf(y.dot(fwd)) > 0.95: fwd = Vector3(1, 0, 0)
	var x := y.cross(fwd).normalized()
	var z := x.cross(y).normalized()
	ell((a + b) * 0.5, Vector3(w, l * 0.5, d), Basis(x, y, z), col, level)

## Двускатная крыша: base — центр низа ската, конёк вдоль локальной x
func gable(base: Vector3, w: float, d: float, rise: float, col: Color, yaw := 0.0, over := 0.25, gable_col = null, thick := 0.0) -> void:
	if dry: return
	var b := Basis(Vector3.UP, yaw)
	var hw := w * 0.5 + over
	var hd := d * 0.5 + over
	var drop := over * rise / (d * 0.5)
	var A := base + b * Vector3(-hw, -drop, -hd)
	var B := base + b * Vector3(hw, -drop, -hd)
	var C := base + b * Vector3(hw, -drop, hd)
	var D := base + b * Vector3(-hw, -drop, hd)
	var R0 := base + b * Vector3(-hw, rise, 0)
	var R1 := base + b * Vector3(hw, rise, 0)
	var ctr := base + Vector3(0, rise * 0.3, 0)
	quad(A, B, R1, R0, col, ctr)
	quad(D, C, R1, R0, col.darkened(0.06), ctr)
	var keep := mid
	if thick > 0.0:
		# толщина ската — видна по краю
		var t := Vector3(0, -thick, 0)
		quad(A, B, B + t, A + t, col.darkened(0.3), ctr)
		quad(D, C, C + t, D + t, col.darkened(0.3), ctr)
		quad(A, R0, R0 + t, A + t, col.darkened(0.3), ctr + b * Vector3(10, 0, 0))
		quad(D, R0, R0 + t, D + t, col.darkened(0.3), ctr + b * Vector3(10, 0, 0))
		quad(B, R1, R1 + t, B + t, col.darkened(0.3), ctr - b * Vector3(10, 0, 0))
		quad(C, R1, R1 + t, C + t, col.darkened(0.3), ctr - b * Vector3(10, 0, 0))
		# низ ската: свес — сплошная плита, а не лист с торчащей кромкой
		var up := base + Vector3(0, rise * 4.0 + 50.0, 0)
		quad(A + t, B + t, R1 + t, R0 + t, col.darkened(0.45), up)
		quad(D + t, C + t, R1 + t, R0 + t, col.darkened(0.45), up)
	mid = PLASTER
	var gc: Color = col.darkened(0.25) if gable_col == null else gable_col
	var hw2 := w * 0.5
	tri(base + b * Vector3(-hw2, 0, -d * 0.5), base + b * Vector3(-hw2, 0, d * 0.5), base + b * Vector3(-hw2, rise * 0.98, 0), gc, ctr)
	tri(base + b * Vector3(hw2, 0, -d * 0.5), base + b * Vector3(hw2, 0, d * 0.5), base + b * Vector3(hw2, rise * 0.98, 0), gc, ctr)
	mid = keep

## Пирамида (шатёр башни), sides — число граней
func pyramid(base: Vector3, half: float, h: float, col: Color, yaw := 0.0, sides := 4) -> void:
	if dry: return
	var b := Basis(Vector3.UP, yaw + (PI / sides if sides == 4 else 0.0))
	var top := base + Vector3(0, h, 0)
	var ctr := base + Vector3(0, h * 0.3, 0)
	var r := half * (1.41421 if sides == 4 else 1.0)
	for i in sides:
		var a0 := TAU * i / sides
		var a1 := TAU * (i + 1) / sides
		var p0 := base + b * Vector3(cos(a0) * r, 0, sin(a0) * r)
		var p1 := base + b * Vector3(cos(a1) * r, 0, sin(a1) * r)
		tri(p0, p1, top, col if i % 2 == 0 else col.darkened(0.06), ctr)

## Плоский четырёхугольник, видимый с обеих сторон (флаг, тент, бельё)
func sheet(a: Vector3, b: Vector3, c: Vector3, d: Vector3, col: Color) -> void:
	if dry: return
	var n := (b - a).cross(d - a).normalized()
	var mid_p := (a + b + c + d) * 0.25
	quad(a, b, c, d, col, mid_p - n)
	quad(a, b, c, d, col.darkened(0.12), mid_p + n)

## Гладкая поверхность по функции f(u, v) -> Vector3: u идёт по кругу [0, 1), v — от края до края [0, 1].
## col — Color или Callable(u, v) -> Color (цвет берётся в центре клетки).
## Нормали считаются по соседним узлам и смотрят от центра кольца наружу.
## two_side — изнанка тоже видна (пряди, капюшон), wrap_u — замкнуть по u.
func surf(f: Callable, nu: int, nv: int, col, two_side := false, wrap_u := true) -> void:
	if dry: return
	if detail == 0:
		nu = mini(nu, maxi(4, roundi(nu * 0.56)))
		nv = maxi(1, roundi(nv * 0.55))
	var cu := nu if wrap_u else nu + 1
	var g: Array = []
	for j in nv + 1:
		var row: Array[Vector3] = []
		for i in cu:
			row.append(f.call(float(i) / nu, float(j) / nv))
		g.append(row)
	var ctr: Array[Vector3] = []
	var rad: Array[float] = []
	for j in nv + 1:
		var c := Vector3.ZERO
		for i in cu: c += g[j][i]
		c /= cu
		var r := 0.0
		for i in cu: r = maxf(r, (g[j][i] - c).length())
		ctr.append(c)
		rad.append(r)
	var nrm: Array = []
	for j in nv + 1:
		var row2: Array[Vector3] = []
		# у полюса кольцо стянуто в точку — центр берём у соседнего кольца
		var ref: Vector3 = ctr[j]
		if rad[j] < 1e-5: ref = ctr[1] if j == 0 else ctr[maxi(0, nv - 1)]
		for i in cu:
			var ip := (i + 1) % cu if wrap_u else mini(i + 1, cu - 1)
			var im := (i - 1 + cu) % cu if wrap_u else maxi(i - 1, 0)
			var jp := mini(j + 1, nv)
			var jm := maxi(j - 1, 0)
			var du: Vector3 = g[j][ip] - g[j][im]
			var dv: Vector3 = g[jp][i] - g[jm][i]
			var n := du.cross(dv)
			var out: Vector3 = g[j][i] - ref
			if n.length_squared() < 1e-14: n = out
			n = n.normalized()
			if n.dot(out) < 0.0: n = -n
			row2.append(n)
		nrm.append(row2)
	var cc: Color = col if col is Color else Color.WHITE
	for j in nv:
		for i in nu:
			var i1 := (i + 1) % cu if wrap_u else i + 1
			if col is Callable: cc = col.call((i + 0.5) / nu, (j + 0.5) / nv)
			var a: Vector3 = g[j][i]
			var b: Vector3 = g[j][i1]
			var c2: Vector3 = g[j + 1][i1]
			var d: Vector3 = g[j + 1][i]
			var na: Vector3 = nrm[j][i]
			var nb: Vector3 = nrm[j][i1]
			var nc: Vector3 = nrm[j + 1][i1]
			var nd: Vector3 = nrm[j + 1][i]
			tri_n(a, b, c2, na, nb, nc, cc)
			tri_n(a, c2, d, na, nc, nd, cc)
			if two_side:
				var ci := cc.darkened(0.25)
				tri_n(a, b, c2, -na, -nb, -nc, ci)
				tri_n(a, c2, d, -na, -nc, -nd, ci)

static func _cr(a, b, c, d, s: float):
	return 0.5 * (2.0 * b + (c - a) * s + (2.0 * a - 5.0 * b + 4.0 * c - d) * s * s + (3.0 * b - a - 3.0 * c + d) * s * s * s)

## Гладкое тело по кольцам [центр, полуширина, перёд, зад] — туловище, руки, ноги.
## Кольца перпендикулярны оси Y; u = 0 смотрит вперёд (-Z). Чтобы закрыть торец, дайте кольцо нулевого размера.
## col — Color или Callable(u, t) -> Color, где t — дробный номер кольца.
func loft(rings: Array, col, nu := 14, per := 3) -> void:
	if dry: return
	var n := rings.size()
	var f := func(u: float, v: float) -> Vector3:
		var t := v * (n - 1)
		var i := mini(int(t), n - 2)
		var s := t - i
		var q0: Array = rings[maxi(i - 1, 0)]
		var q1: Array = rings[i]
		var q2: Array = rings[i + 1]
		var q3: Array = rings[mini(i + 2, n - 1)]
		var c: Vector3 = _cr(q0[0], q1[0], q2[0], q3[0], s)
		var rx: float = maxf(0.0, _cr(q0[1], q1[1], q2[1], q3[1], s))
		var rf: float = maxf(0.0, _cr(q0[2], q1[2], q2[2], q3[2], s))
		var rb: float = maxf(0.0, _cr(q0[q0.size() - 1], q1[q1.size() - 1], q2[q2.size() - 1], q3[q3.size() - 1], s))
		var th := u * TAU
		var cz := cos(th)
		return c + Vector3(sin(th) * rx, 0.0, -cz * (rf if cz > 0.0 else rb))
	var cf = col
	if col is Callable:
		cf = func(u: float, v: float) -> Color: return col.call(u, v * (n - 1))
	surf(f, nu, (n - 1) * per, cf)

func build(mat: Material, glow_mat: Material) -> ArrayMesh:
	var mesh := ArrayMesh.new()
	if n_main > 0:
		if detail == 0: st.index()
		st.commit(mesh)
		mesh.surface_set_material(mesh.get_surface_count() - 1, mat)
	if n_glow > 0:
		if detail == 0: glow.index()
		glow.commit(mesh)
		mesh.surface_set_material(mesh.get_surface_count() - 1, glow_mat)
	return mesh

func empty() -> bool:
	return n_main == 0 and n_glow == 0
