extends RefCounted
## Не меняет состояние сюжетного задания. Секундомер работает только между кольцами.
## Все точки лежат над кромками крыш, стенами или башнями Подола (координаты мира).
const ROUTES := [
	{"id": "yards", "name": "Над двором", "gold": 13.0, "silver": 23.0,
	 "points": [[2920, 2086, 139], [3200, 2086, 139], [3450, 2066, 140],
		[3661, 2064, 130], [3887, 2069, 153], [4110, 1850, 336]]},
	{"id": "wall", "name": "Северный дозор", "gold": 24.0, "silver": 40.0,
	 "points": [[2640, 2520, 336], [2640, 2310, 336], [2640, 1840, 336],
		[2880, 1880, 278], [3200, 1850, 336], [3600, 1880, 278],
		[3890, 1850, 336], [4110, 1850, 336], [4440, 1880, 278], [4800, 1850, 336]]},
	{"id": "weave", "name": "Восточная петля", "gold": 33.0, "silver": 54.0,
	 "points": [[4345, 2059, 141], [4441, 2346, 152], [4719, 2067, 139],
		[4998, 2346, 149], [5360, 2310, 336], [5360, 2520, 336],
		[5083, 2561, 151], [4785, 2846, 142], [4481, 2566, 157],
		[4157, 2846, 154], [4328, 2346, 141], [4110, 1850, 336]]}
]
const MEDALS := ["", "Бронза", "Серебро", "Золото"]
const RADIUS := 62.0

var route: Dictionary = {}
var index := 0
var elapsed := 0.0
var previous := Vector3.ZERO
var splits := []
var delta := 0.0
var delta_t := 0.0

func active() -> bool:
	return not route.is_empty()

func select(course: Dictionary, pos: Vector3) -> void:
	route = course
	previous = pos
	index = 0
	elapsed = 0.0
	delta_t = 0.0
	splits = []

func cancel() -> void:
	route = {}

static func record_key(course: Dictionary) -> String:
	return "flight:" + str(course.id)

static func best_time(course: Dictionary, flags: Dictionary) -> float:
	var entry: Variant = flags.get(record_key(course))
	if not entry is Dictionary: return 0.0
	var time: Variant = entry.get("time")
	return float(time) if (time is float or time is int) and is_finite(time) and time > 0 else 0.0

func target() -> Vector3:
	var p := point(index)
	return G.p3(p.x, p.y, p.z)

static func medal(course: Dictionary, seconds: float) -> int:
	if seconds <= 0: return 0
	if seconds <= course.gold: return 3
	if seconds <= course.silver: return 2
	return 1

func point(i: int) -> Vector3:
	var a: Array = route.points[i]
	return Vector3(a[0], a[1], a[2])

func marks() -> Array:
	var result := []
	if active():
		for i in range(index, mini(index + 3, route.points.size())):
			var q := point(i)
			var d := point(i + 1) - q if i + 1 < route.points.size() else q - point(i - 1)
			result.append({"x": q.x, "y": q.y, "z": q.z, "kind": "ring", "next": i == index,
				"yaw": atan2(d.x, d.y), "finish": i + 1 == route.points.size()})
	return result

func status() -> Dictionary:
	if index == 0:
		return {"title": route.name, "text": "Зацепись крюком за золотое кольцо. Отсчёт начнётся внутри."}
	var split := "    %+.1f с" % delta if delta_t > 0.0 else ""
	return {"title": "%s   ·   %.1f с" % [route.name, elapsed],
		"text": "Кольцо %d из %d%s" % [index + 1, route.points.size(), split]}

## На быстром пролёте учитываем весь отрезок между двумя физическими кадрами.
func advance(dt: float, pos: Vector3, flags: Dictionary) -> Dictionary:
	if not active(): return {}
	delta_t = maxf(0.0, delta_t - dt)
	if index > 0: elapsed += dt
	var goal := point(index)
	var nearest := Geometry3D.get_closest_point_to_segment(goal, previous, pos)
	var teleport := previous.distance_to(pos) > RADIUS * 2.0
	previous = pos
	if teleport or goal.distance_squared_to(nearest) > RADIUS * RADIUS: return {}
	var key := record_key(route)
	var best := best_time(route, flags)
	var times: Variant = flags[key].get("splits") if best > 0 else null
	if index > 0 and times is Array and index < times.size() and (times[index] is float or times[index] is int):
		delta = elapsed - float(times[index])
		delta_t = 1.6
	splits.append(elapsed)
	index += 1
	if index < route.points.size(): return {"start": index == 1}
	var rank := medal(route, elapsed)
	var improved := best == 0 or elapsed < best
	if improved:
		flags[key] = {"time": elapsed, "splits": splits}
	var reward := maxi(0, rank - medal(route, best))
	var result := {"finish": true, "record": improved, "rank": MEDALS[rank],
		"time": elapsed, "shards": reward * 2, "xp": reward * 20}
	cancel()
	return result
