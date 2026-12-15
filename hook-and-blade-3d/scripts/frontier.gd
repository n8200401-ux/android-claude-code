extends RefCounted
## Внешние земли используют те же координаты, что и старые задания. Стабильный
## генератор нужен и при запекании, и при восстановлении коллизий на телефоне.
var world: Dictionary
var rng: RandomNumberGenerator = RandomNumberGenerator.new()

func extend(base: Dictionary, extra: Dictionary) -> void:
	world = base
	rng.seed = 947531
	world.W = extra.W
	world.H = extra.H
	for zone: Dictionary in extra.zones: zone["frontier"] = true
	for key: String in ["roads", "lakes", "forests", "zones", "sites"]:
		world[key].append_array(extra[key])
	for site: Dictionary in extra.sites:
		_build_site(site)
	for y: int in range(110, int(world.H) - 60, 205):
		for x: int in range(110, int(world.W) - 60, 205):
			var p: Vector2 = Vector2(x + rng.randi_range(-67,67), y + rng.randi_range(-67,67))
			if p.x < 8090 and p.y < 6490: continue
			var grove: bool = _inside(p, extra.forests)
			if rng.randf() > (0.96 if grove else 0.24): continue
			if _inside(p, extra.lakes, 82.0) or _reserved(p, extra): continue
			if not grove and rng.randf() < 0.43:
				_disc("rock", p, rng.randi_range(28,54), rng.randi_range(32,91))
			else:
				var h: int = rng.randi_range(118,254)
				var kind: String = "pine" if p.y < 7500 else ("birch" if rng.randf() < 0.52 else "oak")
				_disc("tree", p, 9, h)
				world.things.append({"kind":"tree","type":kind,"x":p.x,"y":p.y,"h":h,"r":h*0.19,"autumn":p.y>8000})
			if rng.randf() < 0.25:
				world.things.append({"kind":"bush","x":p.x+51,"y":p.y-40,"r":18})

func _inside(p: Vector2, areas: Array, margin: float = 0.0) -> bool:
	for a: Dictionary in areas:
		if ((p - Vector2(a.x,a.y)) / Vector2(a.rx + margin,a.ry + margin)).length_squared() < 1.0: return true
	return false

func _reserved(p: Vector2, extra: Dictionary) -> bool:
	for site: Dictionary in extra.sites:
		if p.distance_to(Vector2(site.x,site.y)) < 340.0: return true
	for path: Array in extra.roads:
		for i in range(1, path.size()):
			var a: Vector2 = Vector2(path[i-1][0], path[i-1][1])
			var b: Vector2 = Vector2(path[i][0], path[i][1])
			if Geometry2D.get_closest_point_to_segment(p,a,b).distance_to(p) < 89.0: return true
	return false

func _disc(kind: String, p: Vector2, r: int, h: int) -> void:
	world.solids.append({"kind":kind,"t":"circle","x":p.x,"y":p.y,"r":r,"h":h,"topR":r})
	if h > 70: world.anchors.append([p.x,p.y,h*0.87,kind])

func _rect(kind: String, p: Vector2, w: int, d: int, h: int) -> void:
	world.solids.append({"kind":kind,"t":"rect","x":p.x-w*0.5,"y":p.y-d*0.5,"w":w,"d":d,"h":h})
	if h > 44: world.anchors.append([p.x,p.y+d*0.5,h*0.65,"eave"])

func _build_site(site: Dictionary) -> void:
	var p: Vector2 = Vector2(site.x,site.y)
	match site.layout:
		"inn", "mill":
			_rect("cottage", p + Vector2(-134,-123), 116, 80, 74)
			_rect("house", p + Vector2(68,-143), 156, 85, 119)
			_rect("cottage", p + Vector2(172,96), 94, 60, 60)
			if site.layout == "mill":
				_disc("windmill", p + Vector2(-172,112), 45, 174)
				_disc("hay", p + Vector2(-100,123), 25, 44)
			else:
				_disc("watchtower",p + Vector2(-176,138), 38, 235)
			world.npcs.append({"name":"Возница " + str(site.name), "x":p.x-93, "y":p.y+14,
				"aid":"coach_%d" % p.x, "look":{"cloth":"#7a5548","hair":"#cdc5bc","hat":"cap"},
				"lines":["Отсюда ходят повозки во все знакомые места."]})
			_rect("cart",p+Vector2(-134,36),47,38,34)
			world.safeZones.append(site)
			world.safePoints.append({"x":p.x,"y":p.y,"name":site.name})
			world.pumps.append({"x":p.x+99,"y":p.y+9,"name":site.name})
			_rect("pump",p + Vector2(99,6),34,14,40)
		"spire":
			_disc("tower",p + Vector2(-83,-80),54,300)
			_disc("watchtower",p + Vector2(135,60),39,240)
			_rect("ruin",p + Vector2(-105,143),184,22,110)
		"chapel":
			_rect("church",p + Vector2(0,-148),165,128,120)
			_disc("belfry",p + Vector2(154,-118),36,217)
			for i in 5: _disc("stone",p + Vector2(-156,54*i-70),16,58)
		"ring":
			for i in range(1,12):
				_disc("stone",p + Vector2(166,0).rotated(i*TAU/12.0),24,100 + 35*(i%3))
		"camp":
			_rect("tent",p + Vector2(-94,-94),83,50,54)
			_rect("tent",p + Vector2(98,-103),83,50,54)
			_disc("fire",p + Vector2(0,-65),14,14)
			_disc("watchtower",p + Vector2(147,124),38,260)
		"ruins":
			for side: int in [-1,1]:
				_rect("ruin",p + Vector2(side*178,-45),24,220,132)
				_rect("ruin",p + Vector2(side*108,153),124,24,90)
			_disc("tower",p + Vector2(42,-171),43,235)
	var chest: Dictionary = {"kind":"chest","x":p.x+49,"y":p.y+70,"id":"reach_%d_%d"%[p.x,p.y],"z":0}
	world.chests.append(chest)
	world.things.append(chest)
	world.things.append({"kind":"berry","x":p.x-70,"y":p.y+65})
