extends Node3D
## Снаряды: каждая дробина, болт, пуля, нож и склянка — отдельная сущность со своей скоростью.
## Летят мелкими шагами, чтобы не проскакивать сквозь цель; бьют стены, Колоссов (ядро и тело), чучела.

const Gear = preload("res://scripts/gear.gd")
const S := 1.0 / 15.0

var main: Node
var shots: Array = []
var _mesh := {}

func _ready() -> void:
	var defs := {
		"bolt": [Vector3(0.03, 0.03, 0.55), Color("#d9c7a0")],
		"knife": [Vector3(0.02, 0.05, 0.28), Color("#eef2fa")],
		"pellet": [Vector3(0.035, 0.035, 0.35), Color("#ffe08a")],
		"ball": [Vector3(0.06, 0.06, 0.7), Color("#fff3c4")],
		"bomb": [Vector3(0.14, 0.14, 0.14), Color("#7fd6e6")],
	}
	for k in defs:
		var m := BoxMesh.new()
		m.size = defs[k][0]
		var mt := StandardMaterial3D.new()
		mt.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
		mt.albedo_color = defs[k][1]
		m.material = mt
		_mesh[k] = m

## выстрел: w — оружие, dir — направление (единичный вектор)
func fire(p: Node3D, w: Dictionary, dir: Vector3) -> void:
	var sh: Dictionary = w.shot
	var from: Vector3 = p.global_position + Vector3(0, 1.3, 0) + Vector3(dir.x, 0, dir.z).normalized() * 0.5
	var n := int(sh.n)
	var spread := float(sh.spread)
	var side := dir.cross(Vector3.UP).normalized()
	if side == Vector3.ZERO: side = Vector3.RIGHT
	var up := side.cross(dir).normalized()
	for i in n:
		var a := 0.0
		var b := 0.0
		if n > 1 and not sh.has("speed_var"):
			a = (float(i) / (n - 1) - 0.5) * spread     # веер ножей — ровно
		else:
			a = (randf() - 0.5) * spread                 # дробь — как ляжет
			b = (randf() - 0.5) * spread * 0.5
		var d := (dir + side * tan(a) + up * tan(b)).normalized()
		var v := float(sh.speed) * S * (1.0 + ((randf() - 0.5) * float(sh.speed_var) if sh.has("speed_var") else 0.0))
		var vel := d * v
		if sh.has("vz"):
			# склянка — навесом: горизонтальная скорость и подброс
			vel = Vector3(d.x, 0, d.z).normalized() * v + Vector3(0, float(sh.vz) * S + maxf(0.0, d.y) * v, 0)
		var mi := MeshInstance3D.new()
		mi.mesh = _mesh[sh.kind]
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		add_child(mi)
		mi.global_position = from
		shots.append({"pos": from, "vel": vel, "w": w, "sh": sh, "t": 0.0, "hits": [], "pierce": int(sh.get("pierce", 0)), "node": mi})
	if w.id in ["shotgun", "musket"]:
		main.shake(5.0 if w.id == "shotgun" else 3.0)
		main.burst(from + dir * 0.4, Color("#ffe08a"), 8)
		main.puff(from + dir * 0.6, 0.6)

func update(dt: float) -> void:
	for i in range(shots.size() - 1, -1, -1):
		var s: Dictionary = shots[i]
		var sh: Dictionary = s.sh
		s.t += dt
		var vel: Vector3 = s.vel
		var nsteps := maxi(1, int(ceil(vel.length() * dt / 0.5)))
		var h := dt / nsteps
		var dead := false
		for k in nsteps:
			var a: Vector3 = s.pos
			if sh.has("grav"): vel.y -= float(sh.grav) * S * h
			var b: Vector3 = a + vel * h
			s.vel = vel
			if s.t > float(sh.life):
				dead = true
				break
			if _hit_targets(s, a, b):
				dead = true
				s.pos = b
				break
			# стены, дома, земля
			var q := PhysicsRayQueryParameters3D.create(a, b, 1)
			var r := get_world_3d().direct_space_state.intersect_ray(q)
			if not r.is_empty():
				s.pos = r.position
				dead = true
				main.burst(r.position, Color("#d8cbb0"), 3)
				break
			s.pos = b
		var node: MeshInstance3D = s.node
		node.global_position = s.pos
		if vel.length() > 0.1 and absf(vel.normalized().dot(Vector3.UP)) < 0.99:
			node.look_at(s.pos + vel, Vector3.UP)
		if sh.kind == "bomb": node.rotate_object_local(Vector3.RIGHT, s.t * 9.0)
		if dead:
			if sh.has("aoe"): _explode(s)
			node.queue_free()
			shots.remove_at(i)

## попадания на отрезке a→b; true — снаряд кончился
func _hit_targets(s: Dictionary, a: Vector3, b: Vector3) -> bool:
	var sh: Dictionary = s.sh
	var aoe := sh.has("aoe")
	var w: Dictionary = s.w
	var dmg: float = maxf(1.0, roundf(Gear.damage(G.hero, float(sh.dmg), w, main.buff.dmg > 0.0)))
	for c in main.colossi:
		if not c.alive or c.state == "dying" or s.hits.has(c): continue
		var cp: Vector3 = c.core_pos()
		var core_r: float = (22.0 + c.H * 0.05) * S
		var body_r: float = c.body_r()
		var near := _seg_dist(a, b, cp) < core_r
		var leg := false
		if not near:
			var mid := (a + b) * 0.5
			leg = Vector2(mid.x - c.position.x, mid.z - c.position.z).length() < body_r and mid.y < c.H * S * 0.8 and mid.y > c.position.y - 0.5
		if not near and not leg: continue
		if aoe: return true
		s.hits.append(c)
		if near: main.shot_hit(c, "core", roundf(dmg * Gear.RANGED_CORE), cp)
		else: main.shot_hit(c, "leg", dmg, (a + b) * 0.5)
		s.pierce -= 1
		if s.pierce < 0: return true
	for d in main.world.dummies:
		if s.hits.has(d): continue
		var dp := G.p3(d.x, d.y, 0)
		var m := (a + b) * 0.5
		if Vector2(m.x - dp.x, m.z - dp.z).length() < 14.0 * S + 0.15 and m.y - dp.y < 52.0 * S + 0.3:
			if aoe: return true
			s.hits.append(d)
			main.dummy_hit(d)
			s.pierce -= 1
			if s.pierce < 0: return true
	return false

func _explode(s: Dictionary) -> void:
	var sh: Dictionary = s.sh
	var p: Vector3 = s.pos
	var r := float(sh.aoe) * S
	main.shake(7.0)
	main.burst(p + Vector3(0, 0.3, 0), Color("#ff9a3a"), 26)
	main.burst(p + Vector3(0, 0.5, 0), Color("#ffe08a"), 14)
	main.puff(p + Vector3(0, 0.4, 0), r * 0.8)
	var dmg: float = roundf(Gear.damage(G.hero, float(sh.dmg), s.w, main.buff.dmg > 0.0))
	for c in main.colossi:
		if not c.alive or c.state == "dying": continue
		var cp: Vector3 = c.core_pos()
		if cp.distance_to(p) < r + 20.0 * S: main.shot_hit(c, "core", roundf(dmg * Gear.RANGED_CORE), cp)
		elif Vector2(c.position.x - p.x, c.position.z - p.z).length() < r + c.body_r() and p.y < c.H * S * 0.6: main.shot_hit(c, "leg", dmg, p)
	for d in main.world.dummies:
		var dp := G.p3(d.x, d.y, 0)
		if Vector2(dp.x - p.x, dp.z - p.z).length() < r: main.dummy_hit(d)

static func _seg_dist(a: Vector3, b: Vector3, p: Vector3) -> float:
	var ab := b - a
	var t := clampf((p - a).dot(ab) / maxf(ab.length_squared(), 0.0001), 0.0, 1.0)
	return (a + ab * t).distance_to(p)
