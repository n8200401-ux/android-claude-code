extends "res://scripts/main.gd"
## Тест использует только свой файл. В основной слот ничего не пишется.
const Store = preload("res://scripts/save_store.gd")
var slot := ""

func _ready() -> void:
	if not G.autotest:
		get_tree().quit(1)
		return
	G.settings.quality = 0
	await super._ready()
	set_physics_process(false)
	set_process(false)
	slot = "user://test-slot-%d-%d.json" % [OS.get_process_id(), Time.get_ticks_usec()]
	_storage()
	_legacy()
	_resume()
	_steps()
	assert(Store.clear(slot) == OK)
	assert(Store.recover(slot).is_empty())
	sfx.stop_all()
	for i in 10: await get_tree().process_frame
	print("SAVE_OK")
	get_tree().quit()

func _storage() -> void:
	var data := {"hero": {"level": 1}, "m": {"done": ["m1"]}}
	for i in 4:
		data.hero.level = i + 1
		assert(Store.write(slot, data) == OK)
		assert(Store.recover(slot).hero.level == i + 1)
	assert(Store.read_file(slot + ".bak").hero.level == 3)
	var file := FileAccess.open(slot, FileAccess.WRITE)
	file.store_string("{")
	file.close()
	assert(Store.recover(slot).hero.level == 3)
	assert(Store.write(slot, data) == OK)
	assert(Store.read_file(slot + ".bak").hero.level == 3)
	assert(Store.recover(slot).hero.level == 4)
	assert(DirAccess.rename_absolute(slot, slot + ".tmp") == OK)
	assert(Store.recover(slot).hero.level == 4)
	assert(Store.write(slot, data) == OK)
	assert(Store.clear(slot) == OK)

func _legacy() -> void:
	G.restore({"hero": {"level": 3, "hp_bonus": 25, "weapon": "hammer",
		"weapons": ["hammer", "missing"], "motor": 2, "pos": [150, 430]}})
	assert(G.hero.hp_bonus == 15 and G.hero.upm.motor == 2)
	assert(G.hero.weapon == "hammer" and G.hero.bag.has("blades") and G.hero.pos.size() == 3)
	G.restore({"hero": {"hp_bonus": "?", "pos": [null, 10], "ammo": 15, "weapon": "missing",
		"skills": {"aim": 50}, "bag": ["wrap", 5, "blades", "wrap", "blades"], "store": "bad"},
		"settings": {"resolution": 200, "sens": null, "quality": -1}})
	assert(G.settings.resolution == 100 and G.settings.sens == 1 and G.settings.quality == 0)
	assert(not G.hero.has("pos") and G.hero.weapon == "blades" and G.hero.skills.aim == 5)
	assert(G.hero.bag == ["blades", "wrap", "wrap"])
	assert(G.reset_save())

func _resume() -> void:
	player.set_px(3000, 2200, 110)
	player.hp = 47.0
	player.gas = 8.0
	player.tanks = 1
	cam.yaw = 0.7
	save()
	var data := {"hero": G.hero, "stats": G.stats, "m": G.save_mission, "settings": G.settings}
	assert(Store.write(slot, data) == OK)
	G.restore(Store.recover(slot))
	player.hp = 100
	player.gas = 100
	player.tanks = 2
	cam.yaw = PI
	_restore_vitals()
	assert(player.hp == 47 and player.gas == 8 and player.tanks == 1 and is_equal_approx(cam.yaw, 0.7))
	var home: Array = G.hero.pos
	coop.guest = true
	player.set_px(3200, 2750)
	save()
	assert(G.hero.pos == home)
	coop.guest = false
	player.mode = "dead"
	var safe := nearest_safe()
	save()
	assert(G.hero.pos == [safe.x, safe.y, 0.0])
	player.set_px(G.W.start.x, G.W.start.y)

func _resume_step(data: Dictionary) -> void:
	assert(Store.write(slot, {"hero": G.hero, "m": data}) == OK)
	missions._read_state(Store.recover(slot).m)
	missions.started = false
	missions.R = null
	missions.update(0.0)

func _steps() -> void:
	_resume_step({"active": "m1", "step": 0})
	G.stats.dummyHits += 7
	_resume_step(missions.serialize())
	assert(G.stats.dummyHits - missions.R.base == 7)
	_resume_step({"active": "m1", "step": 2})
	missions.R.i = 2
	missions.R.t = 3.8
	_resume_step(missions.serialize())
	assert(missions.R.i == 2 and is_equal_approx(missions.R.t, 3.8))
	_resume_step({"active": "m10", "step": 0})
	var item := {"kind": "m-item", "i": 1}
	missions.do_action(item)
	missions.do_action(item)
	_resume_step(missions.serialize())
	assert(missions.R.got == [1])
	_resume_step({"active": "m8", "step": 0})
	missions.defeated(missions.tag_base() + ":1")
	var state: Dictionary = missions.serialize()
	missions._dispose(true)
	_resume_step(state)
	assert(missions._alive_tagged(missions.tag_base() + ":").size() == 2)
	missions.event("dead")
	missions.update(0.0)
	assert(missions._alive_tagged(missions.tag_base() + ":").size() == 3)
	missions._read_state({"active": "m1", "step": -5, "done": ["bad", "m2", "m2"]})
	assert(missions.st.step == 0 and missions.st.done == ["m2"])
	missions._read_state({"active": "m1", "step": 99})
	assert(missions.st.step == 0)
