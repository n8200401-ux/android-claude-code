extends "res://scripts/main.gd"
## Настоящее движение с физикой. Для проверки посадки и активации выбираем
## отдельно каждую площадку и каждый маяк, не обращаясь к сохранению игрока.
func _autotest(_dt: float) -> void:
	pass

func _ready() -> void:
	if not G.autotest:
		get_tree().quit(1)
		return
	G.settings.quality = 0 if G.autoshot.contains("low") else 2
	seed(190)
	await super._ready()
	missions.started = true
	missions.st.prologue = true
	set_physics_process(false)
	G.set_hour(15.0)
	await get_tree().physics_frame
	assert(nav.at_station())
	hud.open_menu()
	hud.menu.select(2)
	hud.menu.signal_buttons[0].pressed.emit()
	assert(nav.active() and nav.signal_id == "frost")
	assert(player.px().distance_to(Vector2(15300,1620)) < 1)
	assert(not hud.menu_open and nav.at_station())
	nav.go_home()
	assert(not nav.active() and player.px().distance_to(Vector2(G.W.start.x,G.W.start.y)) < 1)
	var pad: Vector2 = G.W.currents[0]
	assert(pad.x > 14000)
	player.set_px(pad.x,pad.y)
	for i in 4: await _step()
	assert(player.over_current)
	await _snap("launch")
	cam.pitch = -.38
	cam.yaw = -PI/2
	player.face_dir2(1,0)
	on_button("jump", true)
	assert(player.velocity.y > 38)
	var high := 0.0
	for i in 205:
		await _step()
		high = maxf(high, player.position.y)
		if i == 147: await _snap("wings")
	assert(high > 35.0 and player.gliding)
	assert(player.model.glider.visible and player.model.glider.spread >= .99)
	assert(player.velocity.x > 15.0 and player.velocity.y > -3.0)
	cam.yaw = -.3
	for i in 51: await _step()
	assert(player.velocity.z < -12)
	await _snap("bank")
	on_button("jump",false)
	for i in 12: await _step()
	assert(not player.gliding and not player.model.glider.visible and player.velocity.y < -5)
	# Проход через каждый маяк дважды. Зачёт, достижение и награды однократны.
	var base: int = G.stats.shards
	var points: int = G.hero.pts
	var lvl: int = G.hero.level
	for site in G.W.signals:
		nav.target_signal(site)
		player.set_px(site.x,site.y+90)
		nav.tick()
		assert(not nav.lit(site))
		player.set_px(site.x,site.y+30,site.z+1)
		nav.tick()
		nav.tick()
		assert(nav.lit(site) and not nav.active())
		assert(nav.at_station())
	assert(G.stats.shards - base == 18 and nav.count == 6)
	assert(G.hero.pts == points + (G.hero.level-lvl) + 1)
	nav.go_home()
	for i in 3: await _step()
	await _combat()
	sfx.stop_all()
	for i in 10: await get_tree().process_frame
	print("FLIGHT_OK height=", high, " beacons=", nav.count)
	get_tree().quit()

func _step() -> void:
	await get_tree().physics_frame
	player.tick(1.0/60)

func _snap(name: String) -> void:
	if DisplayServer.get_name() == "headless" or G.autoshot.is_empty(): return
	await RenderingServer.frame_post_draw
	_shot(name)

func _combat() -> void:
	player.set_px(G.W.start.x,G.W.start.y)
	player.inv_t = 0.0
	player.gas = 90
	var hp: float = player.hp
	player.steam()
	player.hurt_by(30,Vector3.ZERO)
	player.hurt_by(30,Vector3.ZERO)
	assert(player.hp == hp and player.gas == 80)
	for i in 15: await _step()
	player.hurt_by(13,Vector3.ZERO)
	assert(player.hp == hp-13)
	player.set_px(G.W.start.x,G.W.start.y)
	G.hero.weapons.knives = 0
	G.hero.ammo.knives = 4
	G.hero.bag.append("knives")
	assert(player.equip("knives"))
	player._fire(player.weapon())
	hud.open_map()
	for i in 13:
		_physics_process(1.0/60)
		await get_tree().physics_frame
	assert(not player.pending_throw.is_empty() and proj.shots.is_empty())
	hud.close_map()
	for i in 10: await _step()
	assert(player.pending_throw.is_empty() and proj.shots.size() == 3)
	for i in 18: await _step()
	player._fire(player.weapon())
	assert(player.ammo() == 2)
	player.interrupt_attack()
	assert(player.ammo() == 3 and player.pending_throw.is_empty())
	player.gas = 0.0
	player.tanks = 1
	player.aim_ok = true
	player.aim_point = player.position + Vector3(4,8,0)
	on_button("hook",true)
	assert(player.waiting_hook and not player.hook_on)
	for i in 56: await _step()
	assert(player.hook_on and player.tanks == 0 and player.gas < player.steam_max())
	print("ACTIONS_OK")
