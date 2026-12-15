extends "res://scripts/main.gd"
## Два отдельных запуска с локальным MQTT 3.1.1 по WebSocket.
const BROKER: String = "ws://127.0.0.1:18887"
var role: String
var folder: String

func _watchdog() -> void:
	await get_tree().create_timer(60.0).timeout
	push_error("Не дождались окончания теста комнаты")
	get_tree().quit(1)

func _autotest(_dt: float) -> void:
	pass

func _ready() -> void:
	role = OS.get_environment("COOP_ROLE")
	folder = OS.get_environment("COOP_DIR")
	if not G.autotest or role not in ["host","guest"] or folder == "":
		get_tree().quit(1)
		return
	G.settings.quality = 0
	await super._ready()
	missions.started = true
	_watchdog()
	player.set_px(2960 if role=="host" else 3100,2240)
	var original: Node3D = colossi[0]
	var old_count: int = colossi.size()
	var home: Vector3 = player.position
	hud.open_panel("coop")
	if role == "host":
		G.set_hour(13.0)
		var giant: Node3D = spawn_col("walker",3000,2420,"online-test",false,1.0)
		giant.hp = 80.0
		G.hero.weapons["spear"] = 0
		Pack.add(G.hero,"spear")
		player.equip("spear")
		coop.room.start(true,"",BROKER)
		while not coop.room.ready(): await get_tree().process_frame
		var f: FileAccess = FileAccess.open(folder+"/code",FileAccess.WRITE)
		f.store_string(coop.room.code)
		f.close()
		print("HOST_READY")
		while not coop.online: await get_tree().process_frame
		hud.close_panel()
		player.set_px(2979,2240)
		while giant.hp == 80.0: await get_tree().process_frame
		assert(giant.hp == 58.0)
		print("SHARED_HIT_OK")
		while coop.online: await get_tree().process_frame
		assert(coop.partner==null and colossi.has(giant))
	else:
		while not FileAccess.file_exists(folder+"/code"): await get_tree().process_frame
		var code: String = FileAccess.get_file_as_string(folder+"/code")
		coop.room.start(false,code,BROKER)
		while not coop.online: await get_tree().process_frame
		assert(coop.guest and coop.partner.weapon_id=="spear")
		assert(colossi.size()==old_count+1 and not colossi.has(original))
		assert(absf(G.hour()-13.0)<0.3)
		hud.close_panel()
		while absf(coop.destination.x/G.S-2979)>2.0: await get_tree().process_frame
		assert(coop.partner != null)
		assert(absf(coop._home.x - home.x) < 0.1)
		var giant: Node3D = colossi.back()
		assert(giant.hp == 80.0)
		shot_hit(giant,"core",22.0,giant.core_pos())
		while giant.hp==80.0: await get_tree().process_frame
		assert(giant.hp==58.0)
		coop.room.leave()
		assert(not coop.guest and G.solo_time<0 and colossi[0]==original and colossi.size()==old_count)
		assert(player.position.distance_to(home)<0.15)
		print("SOLO_RESTORED")
	print("COOP_OK ",role)
	get_tree().quit()
