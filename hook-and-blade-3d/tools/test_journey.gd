extends "res://scripts/main.gd"
## Меню, касания, пропуск времени на паузе, рекорды и достижимость колец.
func _autotest(_dt: float) -> void:
	pass

func _ready() -> void:
	if not G.autotest:
		get_tree().quit(1)
		return
	seed(7193)
	await super._ready()
	missions.started = true
	missions.st.prologue = true
	missions.st.active = "m1"
	missions.begin()
	for i in 5: await get_tree().physics_frame
	await _page("home")
	var checkpoint: Dictionary = missions.serialize()
	var instant: float = G.clock_t
	hud.open_menu()
	await _page("pause")
	assert(hud.menu.visible and not hud.draw.visible)
	assert(G.clock_t == instant)
	assert(hud.menu.size.x <= hud.vs.x and hud.menu.size.y <= hud.vs.y)
	hud.menu.ask("reset")
	await _page("reset")
	assert(hud.menu.confirm == "reset")
	hud.back()
	assert(hud.menu_open and hud.menu.confirm.is_empty())
	assert(missions.serialize() == checkpoint)
	hud.menu.select(2)
	await _page("signals")
	hud.menu.select(3)
	await _page("settings")
	var volume: Node = hud.menu.find_child("Volume", true, false).get_parent()
	volume.get_child(1).pressed.emit()
	assert(G.settings.volume == 60 and is_equal_approx(sfx.level, .6))
	volume.get_child(3).pressed.emit()
	assert(sfx.level == 0)
	volume.get_child(3).pressed.emit()
	assert(is_equal_approx(sfx.level, .6))
	hud.menu.find_child("motion", true, false).pressed.emit()
	shake(7)
	assert(cam.shake == 0 and not G.settings.motion)
	hud.menu.select(4)
	await _page("help")
	hud.menu.select(1)
	await _page("courses")
	hud.menu.launch[0].pressed.emit()
	assert(trials.active() and not hud.menu_open)
	player.set_px(2920, 2086, 139)
	_flight_tick(.1)
	_flight_tick(.1)
	assert(trials.index == 1)
	cam.yaw = -PI * .5
	cam.pitch = -0.1
	cam.snap()
	await _page("flight")
	hud.open_menu()
	var t := trials.elapsed
	await _page("ongoing")
	assert(trials.elapsed == t)
	hud.menu.cancel_flight.pressed.emit()
	assert(not trials.active() and not hud.menu_open)
	assert(missions.serialize() == checkpoint)
	hud.open_map()
	await _page("map")
	hud.back()
	assert(not hud.map_open)
	hud.open_panel("hero")
	await _page("hero")
	hud.back()
	hud.open_bag()
	await _page("bag")
	hud.back()
	cine.open_log()
	await _page("log")
	hud.back()
	assert(not cine.log_open() and not hud.menu_open)
	set_physics_process(false)
	set_process(false)
	_touch()
	_results()
	await _rings()
	sfx.stop_all()
	for i in 4: await get_tree().process_frame
	print("JOURNEY_OK")
	get_tree().quit()

func _page(id: String) -> void:
	for i in 4: await get_tree().process_frame
	if DisplayServer.get_name() != "headless":
		await RenderingServer.frame_post_draw
		_shot(id)

func _touch() -> void:
	var e := InputEventScreenTouch.new()
	e.position = hud.buttons.jump.pos
	e.pressed = true
	for finger in [3, 4]:
		e.index = finger
		hud._input(e)
	assert(player.in_climb)
	e.pressed = false
	hud._input(e)
	assert(player.in_climb)
	hud.open_menu()
	assert(hud.btn_ids.is_empty() and not player.in_climb)
	hud.back()
	assert(not hud.menu_open)

func _results() -> void:
	var flags := {}
	for course in Trials.ROUTES:
		var trial := Trials.new()
		trial.select(course, Vector3.ZERO)
		var first := trial.point(0)
		assert(trial.advance(1.0, first, flags).is_empty())
		assert(trial.advance(2.0, first, flags).start)
		assert(trial.elapsed == 0)
		assert(not trial.marks().is_empty() and not trial.status().is_empty())
		trial.cancel()
		assert(not trial.active())
		for seconds in [90.0, course.silver - .1, course.gold - .1, course.gold + .1]:
			trial.select(course, first)
			trial.advance(.1, first, flags)
			var result := {}
			for i in range(1, course.points.size()):
				var a := trial.point(i-1)
				var b := trial.point(i)
				assert(a.distance_to(b) <= 690.0)
				for step in range(1, 11):
					result = trial.advance(seconds / (10 * (course.points.size()-1)), a.lerp(b, step * .1), flags)
					if result.has("finish"): break
			assert(result.finish)
			assert(result.shards == (0 if seconds == course.gold + .1 else 2))
			assert(not trial.active())
			flags = JSON.parse_string(JSON.stringify(flags))
	assert(flags.size() == Trials.ROUTES.size())
	print("RECORDS_OK")

func _rings() -> void:
	var count := 0
	var space := get_world_3d().direct_space_state
	for course in Trials.ROUTES:
		assert(begin_trial(course))
		var before: int = G.stats.shards
		for i in course.points.size():
			var p := trials.point(i)
			var next := G.p3(p.x, p.y, p.z)
			await get_tree().physics_frame
			if not player.free_at(next):
				push_error("%s %s inside obstacle" % [course.id, i])
			if i > 0:
				var prev := trials.point(i-1)
				var start := G.p3(prev.x, prev.y, prev.z) + Vector3.UP
				var hit := space.intersect_ray(PhysicsRayQueryParameters3D.create(start, next, 1))
				if not hit.is_empty(): push_error("%s %s path blocked at %s" % [course.id, i, hit.position])
				cam.camera.global_position = start
				cam.camera.look_at(next)
				player.find_target()
				if not player.aim_ok or not player.aim_point.is_equal_approx(next):
					push_error("%s %s hook missed" % [course.id, i])
			player.set_px(p.x, p.y, p.z)
			_flight_tick(1.0)
			if trials.active() and trials.index == i: _flight_tick(.1)
			count += 1
		assert(not trials.active() and G.stats.shards == before + 6)
	print("RINGS_CHECKED ", count)
