extends RefCounted
## Свою метку можно менять независимо от задания. Маяки засчитываются
## только при достижении вершины, а обычная метка снимается у земли.
const PIN := Color("#7effea")
var main: Node
var pin := Vector2.ZERO
var height := 0.0
var title := ""
var signal_id := ""
var count := 0

func setup(game: Node) -> void:
	main = game
	for site in G.W.signals:
		if lit(site): count += 1
	if G.Store.valid_point(G.flags.get("pin")):
		var xy: Array = G.flags.pin
		set_target(Vector2(xy[0],xy[1]), str(G.flags.get("pin_name","Метка")), G.Store.number(G.flags.get("pin_height")), str(G.flags.get("pin_id","")))

func set_target(point: Vector2, label := "Моя метка", z := 0.0, key := "") -> void:
	if not Rect2(0,0,G.W.W,G.W.H).has_point(point): return
	pin = point
	title = label.left(42) if not label.is_empty() else "Моя метка"
	height = clampf(z, 0, 880)
	signal_id = key
	G.flags.pin = [point.x,point.y]
	G.flags.pin_name = title
	G.flags.pin_height = height
	G.flags.pin_id = key

func clear() -> void:
	title = ""
	signal_id = ""
	height = 0.0
	for key in ["pin", "pin_name", "pin_height", "pin_id"]: G.flags.erase(key)

func active() -> bool:
	return not title.is_empty()

func lit(site: Dictionary) -> bool:
	return G.flags.has("signal:" + site.id)

func target_signal(site: Dictionary) -> void:
	set_target(Vector2(site.x,site.y), site.name, site.z, site.id)

func at_station() -> bool:
	if main.trials.active() or not main.trial_lock().is_empty(): return false
	var p: Vector2 = main.player.px()
	if G.in_safe(p.x,p.y) or G.in_ring(p.x,p.y): return true
	for site in G.W.signals:
		if lit(site) and p.distance_to(Vector2(site.x,site.y)) < 190: return true
	return false

func station(dest: Vector2) -> Dictionary:
	var best := INF
	var pick: Dictionary = {}
	for site in G.W.sites:
		if not site.get("station",false): continue
		var dist := dest.distance_squared_to(Vector2(site.x,site.y))
		if dist < best:
			best = dist
			pick = site
	return pick

func route(site: Dictionary) -> void:
	if main.trials.active(): return
	target_signal(site)
	var post := station(pin)
	if at_station() and not post.is_empty() and main.player.px().distance_to(pin) > Vector2(post.x,post.y).distance_to(pin) + 300:
		_arrive(Vector2(post.x,post.y))
		var forward := pin - Vector2(post.x,post.y)
		main.cam.yaw = atan2(-forward.x,-forward.y)
		main.player.face_dir2(forward.x,forward.y)
		main.toast("%s   ·   Цель — %s" % [post.name,site.name], 3.0)
	else: main.toast("Маршрут к маяку отмечен на карте", 2.0)
	main.save()

func go_home() -> void:
	if not at_station(): return
	clear()
	_arrive(Vector2(G.W.start.x,G.W.start.y))
	main.cam.yaw = PI
	main.player.face_dir2(0,1)
	main.toast("Двор ордена", 2.0)
	main.save()

func _arrive(p: Vector2) -> void:
	main.player.set_px(p.x,p.y)
	main.player.inv_t = 0.0
	main.cam.pitch = -.24
	main.cam.snap()
	main.world.stream_at(G.p3(p.x,p.y),true)
	main.cur_action = null

func tick() -> void:
	if main.inside or main.trials.active() or main.player.mode == "dead" or main.missions.busy(): return
	var p: Vector2 = main.player.px()
	var z: float = main.player.pz()
	if active() and p.distance_squared_to(pin) < 88*88 and (height < 1 or absf(z-height) < 69):
		if signal_id.is_empty(): main.toast("Ты у цели   ·   " + title, 1.8)
		clear()
	if z < 340: return
	for site in G.W.signals:
		if absf(z-site.z) > 69 or p.distance_squared_to(Vector2(site.x,site.y)) > 88*88 or lit(site): continue
		G.flags["signal:" + site.id] = true
		count += 1
		G.stats.shards += 3
		G.gain_xp(45)
		main.burst(G.p3(site.x,site.y,site.z+27),PIN,27)
		main.sound("bell")
		main.toast("Маяк зажжён   ·   %d / %d   ·   +3 ◆" % [count,G.W.signals.size()],3.0)
		if count == G.W.signals.size():
			G.hero.pts += 1
			main.toast("Все маяки горят! Открыто очко навыка", 4.0)
		main.save()
