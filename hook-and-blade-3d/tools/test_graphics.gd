extends "res://scripts/main.gd"
## Проверка профиля и адаптации. Время кадра сравнивать только на одной машине.
func _autotest(_dt: float) -> void:
	pass

func _ready() -> void:
	if not G.autotest:
		get_tree().quit(1)
		return
	seed(9271)
	G.settings.quality = 0
	await super._ready()
	missions.started = true
	G.set_hour(12)
	assert(not sun.shadow_enabled and not world.chunk_nodes.is_empty())
	var initial: int = render_percent
	assert(initial >= 30 and initial <= 55)
	assert(G.view_range() == 100)
	hud.open_menu()
	var controls: Node = hud.menu.find_child("Resolution", true, false).get_parent()
	controls.get_child(2).pressed.emit()
	assert(render_percent == initial + 5)
	assert(is_equal_approx(get_viewport().scaling_3d_scale, render_percent * 0.01))
	adjust_distance(10)
	assert(world.chunk_nodes.front().visibility_range_end == 110.0)
	adjust_distance(0)
	assert(G.view_range() == 100)
	hud.close_menu()
	G.mobile_start = true
	for i: int in 80: _adapt_resolution(0.06)
	assert(render_percent == initial + 5)
	adjust_resolution(0)
	for i: int in 80: _adapt_resolution(0.06)
	assert(render_percent == maxi(30, initial - 20))
	for i: int in 400: _adapt_resolution(1.0 / 60.0)
	assert(render_percent == mini(initial, maxi(30, initial - 20) + 5))
	G.mobile_start = false
	reset_resolution()
	for i: int in 15: await get_tree().process_frame
	var times: Array[int] = []
	var previous: int = Time.get_ticks_usec()
	for i: int in 90:
		cam.yaw += 0.032
		player.in_move = Vector2(0.55, -0.84)
		if i % 75 == 1: player.jump_or_climb_pressed()
		await get_tree().process_frame
		var now: int = Time.get_ticks_usec()
		times.append(now - previous)
		previous = now
	times.sort()
	print("GRAPHICS_OK scale=", render_percent, " median_ms=", times[45] * 0.001, " p95_ms=", times[85] * 0.001)
	set_physics_process(false)
	sfx.stop_all()
	for i in 8: await get_tree().process_frame
	get_tree().quit()
