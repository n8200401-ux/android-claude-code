extends RefCounted
## Независимое зерно оставляет деревья, дороги и тайники старого региона на местах.
## Здесь задаются и коллизии, и точки зацепа. Архитектура живёт в landmarks.gd.
var world: Dictionary
var rng := RandomNumberGenerator.new()

var water_test: Callable

func extend(w: Dictionary, area: Dictionary, frontier: RefCounted, check_water: Callable) -> void:
	water_test = check_water
	world = w
	var old := Vector2(w.W, w.H)
	rng.seed = 813049
	world.W = area.W
	world.H = area.H
	world.signals = []
	world.currents = []
	for zone in area.zones: zone.frontier = true
	for key in ["roads", "lakes", "islands", "forests", "zones", "sites"]:
		world[key].append_array(area[key])
	for site in area.sites:
		frontier._build_site(site)
		_landmark(site)
	# Над лагуной оставлено место для перелёта между пилонами.
	for side in [-1, 1]:
		for i in 3:
			var p := Vector2(17060 + side * (460 + i * 192), 8690 + 72 * sin(i * 2.0))
			_column("mast", p, 38, 152 + (i % 2) * 81)
	# Места подъёма не должны оказаться в воде, на дороге у повозки или внутри дома.
	for v in area.currents: _current(Vector2(v[0], v[1]))
	for y in range(120, int(w.H) - 60, 217):
		for x in range(120, int(w.W) - 60, 217):
			var p := Vector2(x + rng.randi_range(-64, 64), y + rng.randi_range(-64, 64))
			if p.x < old.x + 80 and p.y < old.y + 80: continue
			var grove: bool = frontier._inside(p, area.forests)
			if rng.randf() > (.93 if grove else .31): continue
			if frontier._inside(p, area.lakes, 85.0) or frontier._reserved(p, area): continue
			if _near_current(p, 138.0): continue
			var frost := p.y < 4160
			var orchard := p.x < 7600
			var steppe := p.y > 11100 and not orchard
			if not grove and rng.randf() < (.6 if steppe else .32):
				if frost or steppe:
					_column("basalt", p, rng.randi_range(28, 58), rng.randi_range(92, 235))
				else:
					frontier._disc("rock", p, rng.randi_range(25, 48), rng.randi_range(45, 95))
				continue
			var h := rng.randi_range(140, 279)
			if orchard and rng.randf() < .65:
				_column("blossom", p, 9, h)
			elif frost:
				_column("snowpine", p, 10, h)
			else:
				frontier._disc("tree", p, 9, h)
				w.things.append({"kind":"tree", "type":"oak" if steppe else "birch", "x":p.x, "y":p.y, "h":h, "r":h*.2, "autumn":steppe})
			if rng.randf() < .25:
				w.things.append({"kind":"bush", "x":p.x+52, "y":p.y-43})

func _column(kind: String, p: Vector2, radius: float, h: float) -> void:
	world.solids.append({"kind":kind, "t":"circle", "x":p.x, "y":p.y, "r":radius, "h":h, "topR":radius})
	if kind in ["snowpine","blossom"]:
		world.anchors.append([p.x, p.y, h * .79, "tree"])
	else:
		world.anchors.append([p.x, p.y, h + 8, kind])
		if radius >= 36:
			for i in 4:
				var q := p + Vector2.RIGHT.rotated(i * PI / 2.0) * radius
				world.anchors.append([q.x, q.y, h + 4, kind])

func _landmark(site: Dictionary) -> void:
	var p := Vector2(site.x, site.y)
	if site.has("signal"):
		var q := p + Vector2(0, -126)
		# Вершину отмечаем отдельно, она доступна со всех сторон.
		world.signals.append({"id":site.signal, "name":site.name, "x":q.x, "y":q.y, "z":site.height})
		_column("signal", q, 63, site.height)
	if site.get("station", false):
		_current(p + Vector2(0, 184))
		for side in [-1,1]:
			_column("mast", p + Vector2(side * 276, -22), 34, 242)
		if site.name == "Порт виражей":
			for corner in [Vector2(-410,-360),Vector2(405,340),Vector2(416,-345),Vector2(-425,340)]:
				_column("pavilion", p + corner, 94, 286)
	match site.layout:
		"needles":
			for i in 8:
				var q := p + Vector2(226,0).rotated(i * TAU / 8)
				_column("basalt", q, 49, 180 + (i * 101) % 280)
			_column("orrery", p + Vector2(0, -70), 66, 142)
		"orrery":
			_column("orrery", p + Vector2(-187, 3), 102, 295)
			_column("mast", p + Vector2(172,112), 38, 223)
			_column("mast", p + Vector2(181,-167), 38, 350)
		"port":
			for x in [-170,175]:
				_column("mast", p + Vector2(x,-107), 43, 250 if x > 0 else 195)
			_column("pavilion", p + Vector2(-164,130), 80, 170)
		"viaduct":
			for side in [-1, 1]:
				for i in 3:
					_column("arch", p + Vector2(side * (189 + 212 * i), 156), 20, 215)
		"palace":
			for x in [-195, 195]:
				_column("pavilion", p + Vector2(x,-67), 88, 310 if x < 0 else 225)
				_column("blossom", p + Vector2(x,179), 11, 172)
		"peaks":
			_column("basalt", p + Vector2(-170,61), 49, 259)
			_column("basalt", p + Vector2(170,-174), 44, 232)
	if not site.get("station",false):
		_current(p + Vector2(0, 240))

func _near_current(p: Vector2, r: float) -> bool:
	for v: Vector2 in world.currents:
		if v.distance_squared_to(p) < r*r: return true
	return false

func _clear(p: Vector2) -> bool:
	if _near_current(p, 112.0) or water_test.call(p.x,p.y,52.0): return false
	for s: Dictionary in world.solids:
		var pos := Vector2(s.x,s.y)
		if s.t == "circle":
			if pos.distance_squared_to(p) < (s.r + 50.0) * (s.r + 50.0): return false
		elif Rect2(pos,Vector2(s.w,s.d)).grow(50.0).has_point(p): return false
	for item in world.chests:
		if Vector2(item.x,item.y).distance_to(p) < 75.0: return false
	for n in world.npcs:
		if Vector2(n.x,n.y).distance_to(p) < 75.0: return false
	return true

func _current(p: Vector2) -> void:
	for i in 25:
		var q := p if i == 0 else p + Vector2(74.0 * ceilf(float(i) / 8.0),0).rotated(i * TAU / 8.0)
		if not _clear(q): continue
		world.currents.append(q)
		world.things.append({"kind":"current", "x":q.x, "y":q.y})
		return
