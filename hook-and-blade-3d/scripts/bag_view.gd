extends Control
## Содержимое раскладывается по ширине. Двойные предметы идут первыми,
## поэтому место не теряется на переносах строк.
const Pack = preload("res://scripts/inventory.gd")
const Icon = preload("res://scripts/item_icon.gd")
const GOLD: Color = Color("#ffce80")
const PALE: Color = Color("#eef4f8")
const MUTED: Color = Color("#aec3d1")
const MINT: Color = Color("#8ae4ce")
const DARK: Color = Color("#122331")
var player: Node
var shop: bool = false
var storage: bool = false
var page: int = 0
var selected: String = ""
var message: String = ""
var hits: Array[Dictionary] = []
var origin: Vector2
var factor: float
signal closed

func open(p: Node, at_shop: bool) -> void:
	player = p
	shop = at_shop
	storage = false
	page = 0
	selected = G.hero.weapon
	message = ""
	show()
	queue_redraw()

func _box(r: Rect2, fill: Color, edge: Color = Color.TRANSPARENT) -> void:
	var style: StyleBoxFlat = StyleBoxFlat.new()
	style.bg_color = fill
	style.set_corner_radius_all(12)
	style.border_color = edge
	style.set_border_width_all(2)
	draw_style_box(style,r)

func _text(x: float, y: float, s: String, fs: int, ink: Color, width: float = -1) -> void:
	draw_string(ThemeDB.fallback_font, Vector2(x,y), s, HORIZONTAL_ALIGNMENT_CENTER if width>0 else HORIZONTAL_ALIGNMENT_LEFT, width, fs, ink)

func _button(r: Rect2, title: String, action: String, primary: bool = false) -> void:
	_box(r, GOLD if primary else Color("#263e50"))
	_text(r.position.x, r.get_center().y+7, title, 20, DARK if primary else PALE, r.size.x)
	hits.append({"r":r,"action":action})

func _tint(id: String) -> Color:
	if id in Pack.RELICS: return Color("#d6aeff")
	if id in Pack.GOODS: return MINT
	return GOLD

func _draw() -> void:
	if not visible or player == null: return
	hits.clear()
	factor = minf(size.x / 990.0, size.y / 660.0)
	origin = (size - Vector2(950,620) * factor) * 0.5
	draw_rect(Rect2(Vector2.ZERO,size),Color(0.02,0.045,0.08,0.74))
	draw_set_transform(origin,0,Vector2.ONE*factor)
	_box(Rect2(0,0,950,620),DARK,Color("#415b6b"))
	_text(28,53,"Склад" if storage else "Рюкзак",32,PALE)
	_text(207,51,"%d / 16 ячеек" % Pack.used(G.hero) if not storage else "У кузнеца",20,MUTED)
	_text(492,51,"%d ◆" % int(G.stats.shards),22,GOLD)
	if shop: _button(Rect2(625,17,145,52),"Рюкзак" if storage else "Склад","switch")
	_button(Rect2(782,17,144,52),"Назад" if shop else "Закрыть","close")
	var items: Array[String] = []
	var source: Array = G.hero.store if storage else G.hero.bag
	for width: int in [2,1]:
		for id: String in source:
			if Pack.size_of(id)==width: items.append(id)
	var total: int = 0
	for id: String in items: total += Pack.size_of(id)
	var pages: int = maxi(1,ceili(total/16.0))
	page = clampi(page,0,pages-1)
	for i in 16:
		_box(_slot(i,1),Color("#0d1b26"),Color("#233847"))
	var offset: int = 0
	var active: bool = false
	var first: String = ""
	for id: String in items:
		var cells: int = Pack.size_of(id)
		var slot: int = offset - 16*page
		offset += cells
		if slot < 0 or slot >= 16: continue
		if first.is_empty(): first = id
		if selected.is_empty(): selected = first
		var focus: bool = selected == id and not active
		active = active or focus
		var rect: Rect2 = _slot(slot,cells)
		var pos: Vector2 = rect.position
		var tint: Color = _tint(id)
		_box(rect, Color("#304555") if focus else Color("#203445"),tint if focus else Color("#375063"))
		var center: Vector2 = rect.get_center()
		Icon.draw(self,id,origin+(center+Vector2.UP*9)*factor,factor*0.88,tint)
		draw_set_transform(origin,0,Vector2.ONE*factor)
		_text(pos.x,pos.y+89,Pack.item(id).short,16,PALE,rect.size.x)
		if id == G.hero.weapon: _text(pos.x+10,pos.y+21,"◆",14,MINT)
		for j in cells: draw_rect(Rect2(rect.end.x-14-9*j,pos.y+10,6,6),tint)
		hits.append({"r":rect,"action":"select","id":id})
	if not active: selected = first
	_box(Rect2(492,92,432,434),Color("#182e3e"))
	if selected.is_empty():
		_text(492,310,"Здесь пока пусто",22,MUTED,432)
	else:
		_details()
	if pages > 1:
		if page > 0: _button(Rect2(28,544,130,54),"Назад","prev")
		_text(175,577,"%d / %d" % [page+1,pages],20,PALE,120)
		if page+1 < pages: _button(Rect2(330,544,130,54),"Дальше","next")
	else:
		_text(28,576,"Снаряжение",17,GOLD)
		_text(174,576,"Припасы",17,MINT)
		_text(300,576,"Артефакты",17,Color("#d6aeff"))
	_text(492,575,message if message!="" else "Артефакты покупает кузнец Гром",17,MINT)
	draw_set_transform(Vector2.ZERO)

func _slot(i: int, cells: int) -> Rect2:
	return Rect2(28 + i%4 * 111,92 + floori(i/4.0)*111,111*cells-9,102)

func _details() -> void:
	var entry: Dictionary = Pack.item(selected)
	var current: bool = selected == G.hero.weapon
	var relic: bool = selected in Pack.RELICS
	var tool: bool = not Pack.GOODS.has(selected)
	var title: String = "Артефакт" if relic else ("Снаряжение" if tool else "Припасы")
	var tint: Color = _tint(selected)
	_text(492,131,title + ("   ·   2 ячейки" if Pack.size_of(selected)==2 else "   ·   1 ячейка"),17,tint,432)
	Icon.draw(self,selected,origin+Vector2(708,187)*factor,factor*1.35,tint)
	draw_set_transform(origin,0,Vector2.ONE*factor)
	var lvl: int = int(G.hero.weapons.get(selected,0))
	_text(492,261,entry.name + ("  +%d"%lvl if lvl>0 else ""),26,PALE,432)
	draw_multiline_string(ThemeDB.fallback_font,Vector2(515,295),entry.desc,HORIZONTAL_ALIGNMENT_CENTER,386,17,3,MUTED)
	var r: Rect2 = Rect2(518,370,380,57)
	if relic:
		if shop: _button(r,"Продать за %d ◆" % entry.price,"sell",true)
		else: _text(518,405,"Цена у кузнеца   %d ◆" % entry.price,21,GOLD,380)
	elif not storage:
		if tool: _button(r,("Достать" if G.hero.stowed else "Убрать") if current else "Выбрать","equip",true)
		else: _button(r,"Использовать","consume",true)
	if shop and not current:
		_button(Rect2(518,443,380,56),"В рюкзак" if storage else "На склад","move")
	elif current:
		_text(518,476,"Руки свободны" if G.hero.stowed else "В руках",19,MINT,380)

func _gui_input(event: InputEvent) -> void:
	if event is InputEventMouseButton:
		if event.button_index != MOUSE_BUTTON_LEFT or event.device == InputEvent.DEVICE_ID_EMULATION: return
	elif not event is InputEventScreenTouch: return
	if not event.pressed: return
	accept_event()
	var point: Vector2 = (event.position-origin)/factor
	for hit: Dictionary in hits:
		if hit.r.has_point(point):
			_act(hit.action,hit.get("id",""))
			return

func _act(action: String, id: String = "") -> void:
	message = ""
	match action:
		"close": closed.emit()
		"switch":
			storage = not storage
			selected = ""
			page = 0
		"prev","next":
			page += 1 if action=="next" else -1
			selected = ""
		"select": selected = id
		"equip":
			if player.equip(selected): message = "Снаряжение обновлено"
			else: message = "Сейчас сменить нельзя"
		"move":
			if shop and Pack.transfer(G.hero,selected,storage):
				message = "В рюкзаке" if storage else "На складе"
				selected = ""
			else: message = "Не хватает места"
		"sell":
			if not shop: return
			var price: int = Pack.sell(G.hero,selected,storage)
			G.stats.shards += price
			message = "Продано   +%d ◆" % price
			selected = ""
		"consume":
			if Pack.consume(G.hero,player,selected):
				message = "Использовано  ·  " + str(Pack.item(selected).short)
				selected = ""
			else: message = "Сейчас не требуется"
	queue_redraw()
