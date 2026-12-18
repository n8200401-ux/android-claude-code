extends "res://scripts/main.gd"
## Проверка физических поверхностей и подгрузки при больших перемещениях.
func _autotest(_dt: float) -> void:
	pass

func _ready() -> void:
	if not G.autotest:
		get_tree().quit(1)
		return
	var q := 0 if G.autoshot.contains("low") else 2
	G.settings.quality = q
	seed(918)
	await super._ready()
	missions.started = true
	set_physics_process(false)
	set_process(false)
	G.set_hour(11.5)
	_update_light(0.0)
	await get_tree().physics_frame
	assert(G.W.W == 19800 and G.W.H == 15840)
	assert(G.ground_tex.get_width() == (1320 if q == 0 else 2640))
	assert(G.W.signals.size() == 6)
	print("WORLD_COUNTS sites=", G.W.sites.size(), " currents=", G.W.currents.size(),
		" solids=", G.W.solids.size(), " loaded=", world.chunk_nodes.size(), "/", world.baked.size())
	for site: Dictionary in G.W.sites:
		if not site.has("layout"): continue
		var spot := G.p3(site.x,site.y,.9)
		if not player.free_at(spot) or G.water_at(site.x,site.y): push_error("Site inaccessible " + site.name)
		if site.get("safe",false):
			player.set_px(site.x-93, site.y+14)
			var action = find_action()
			if action == null or action.kind != "coach": push_error("No coach " + site.name)
	for v: Vector2 in G.W.currents:
		if not player.free_at(G.p3(v.x,v.y,2.0)) or G.water_at(v.x,v.y):
			push_error("Blocked current " + str(v))
	var space := get_world_3d().direct_space_state
	for site in G.W.signals:
		var spot := G.p3(site.x,site.y,site.z)
		var hit := space.intersect_ray(PhysicsRayQueryParameters3D.create(spot + Vector3.UP * 4, spot - Vector3.UP, 1))
		assert(not hit.is_empty() and hit.position.distance_to(spot) < .05)
		assert(player.free_at(spot + Vector3(.0,.1,2)))
	var n := 0
	for view in [[18150, 1504, 270, "frost"], [17060,8564,275,"lagoon"], [13700,14474,225,"amber"],
		[1300,12974,260,"orchard"],[9330,12400,130,"arches"],[15600,7080,180,"port"],
		[2960,2240,95,"back"]]:
		var p := G.p3(view[0],view[1],view[2])
		var eye := p + Vector3(23, 11, 40)
		world.stream_at(eye,true)
		cam.camera.global_position = eye
		cam.camera.look_at(p,Vector3.UP)
		if not world.baked.is_empty():
			assert(world.residents.size() > 0 and world.residents.size() < world.baked.size())
			assert(world.residents.size() == world.chunk_nodes.size())
			if q == 0: assert(world.residents.size() < 72)
			n = maxi(n,world.residents.size())
		for i in 3: await get_tree().process_frame
		if DisplayServer.get_name() != "headless":
			await RenderingServer.frame_post_draw
			_shot(view[3])
	assert(G.W.currents.size() > 42)
	print("WORLD_OK max_chunks=", n)
	get_tree().quit()
