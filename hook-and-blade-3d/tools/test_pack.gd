extends "res://scripts/main.gd"
## Изолированная проверка сумки, старого сохранения, кузницы и внешних земель.
func _ready() -> void:
	if not G.autotest:
		get_tree().quit(1)
		return
	G.settings.quality = 0
	await super._ready()
	set_physics_process(false)
	set_process(false)
	missions.started = true
	var old: Dictionary = {"weapons":["great","hammer"], "weapon":"great"}
	Gear.migrate(old)
	Pack.migrate(old)
	assert(old.bag.has("blades") and old.bag.has("great"))
	for i in 20: Pack.add(old, "tablet")
	var restored: Dictionary = JSON.parse_string(JSON.stringify(old))
	Pack.migrate(restored)
	assert(restored.bag == old.bag and restored.store == old.store)
	assert(Pack.used(restored)==Pack.CAPACITY)
	assert(not Pack.transfer(restored,"tablet",true))
	assert(Pack.sell(restored,"tablet",true)==8)
	assert(not Pack.transfer(restored,"great",false))
	G.stats.shards = 50
	hud.open_panel("shop")
	_press("Купить 2 ◆")
	assert(G.hero.bag.count("wrap")==2 and G.stats.shards==48)
	_press("Купить 9 ◆")
	assert(G.hero.bag.has("great") and G.stats.shards==39)
	hud.close_panel()
	assert(player.equip("great"))
	assert(player.equip("great") and G.hero.stowed)
	assert(not player.equip("musket"))
	assert(player.equip("blades") and not G.hero.stowed)
	assert(Pack.transfer(G.hero,"great",false))
	assert(not player.equip("great"))
	assert(Pack.transfer(G.hero,"great",true))
	player.hp = 55.0
	assert(Pack.consume(G.hero,player,"wrap") and player.hp==85.0)
	player.gas = 10.0
	assert(Pack.consume(G.hero,player,"flask") and player.gas==60.0)
	assert(not Pack.consume(G.hero,player,"flask"))
	for site: Dictionary in G.W.sites:
		if not site.has("layout"): continue
		player.set_px(site.x,site.y)
		assert(not G.water_at(site.x,site.y))
		_scan()
		if site.get("safe",false):
			player.set_px(site.x-93,site.y+14)
			assert(find_action().kind=="coach")
	assert(outer_zones.is_empty())
	var chest: Dictionary = world.chests.back()
	var count: int = G.hero.bag.size()
	do_action({"kind":"chest","c":chest})
	do_action({"kind":"chest","c":chest})
	assert(G.stats.chests==1 and G.hero.bag.size()==count+1)
	var id: String = G.hero.bag.back()
	assert(Pack.sell(G.hero,id,false)>0)
	assert(Pack.sell(G.hero,id,false)==0)
	sfx.stop_all()
	for i in 10: await get_tree().process_frame
	print("PACK_OK")
	get_tree().quit()

func _press(title: String) -> void:
	for button: Node in hud.panel_box.find_children("*","Button",true,false):
		if button.text==title and not button.disabled:
			button.pressed.emit()
			return
	assert(false, "Кнопка не найдена — "+title)
