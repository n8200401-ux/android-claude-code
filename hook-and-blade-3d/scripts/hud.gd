extends CanvasLayer
## Экран игры: плавающий джойстик слева, обзор свайпом справа, кнопки,
## полоски здоровья и пара, мини-карта, задание, подсказки, большая карта, меню.
## Касания разбираются вручную — так работает мультитач (бежать, смотреть и бить одновременно).

const S := 1.0 / 15.0
# Один атлас для всех размеров экрана. Порядок ячеек в textures/hud.svg.
const ICONS: Texture2D = preload("res://textures/hud.svg")
const CELLS: Dictionary = {
	"atk": 0, "hook": 1, "steam": 2, "jump": 3, "climb": 4,
	"act": 5, "swap": 6, "hero": 7, "map": 8, "menu": 9,
	"heart": 10, "tank": 11, "clock": 12, "shard": 13, "level": 14,
	"inn": 15, "forge": 16, "pump": 17, "haven": 18, "chest": 19,
}
const GOLD: Color = Color("#ffce7b")
const MINT: Color = Color("#9cf1d9")
const ICE: Color = Color("#a3e6ff")
const INK: Color = Color("#101e2b")

var main: Node
var player: Node
var draw: Control
var vs := Vector2(1280, 720)
var sc := 1.0                    # масштаб интерфейса

# касания
var joy_id := -1
var joy_base := Vector2.ZERO
var joy_pos := Vector2.ZERO
var look_ids := {}               # id -> последняя точка
var btn_ids := {}                # id -> имя кнопки
var mouse_look := false
var keys := {}

# кнопки: имя -> {pos, r, label}
var buttons := {}
var pressed := {}
var action_label := ""

# сообщения
var toasts: Array = []
var hurt_flash := 0.0
var map_tex: ImageTexture
var mini_img: Image
var map_open := false
var menu_open := false
var menu: PanelContainer
var map_view: Control
var font: Font
const BagView = preload("res://scripts/bag_view.gd")
const Pack = preload("res://scripts/inventory.gd")
const ItemIcon = preload("res://scripts/item_icon.gd")
var bag: BagView
const Gear = preload("res://scripts/gear.gd")
var panel: PanelContainer        # кузница / герой / трактир — общее окно со списком
var panel_box: VBoxContainer
var panel_kind := ""
var panel_open := false

func _ready() -> void:
	layer = 2
	font = ThemeDB.fallback_font
	draw = Control.new()
	draw.set_anchors_preset(Control.PRESET_FULL_RECT)
	draw.mouse_filter = Control.MOUSE_FILTER_IGNORE
	draw.draw.connect(_draw_hud)
	add_child(draw)
	map_tex = G.ground_tex
	map_view = Control.new()
	map_view.set_anchors_preset(Control.PRESET_FULL_RECT)
	map_view.mouse_filter = Control.MOUSE_FILTER_STOP
	map_view.visible = false
	map_view.draw.connect(_draw_map)
	map_view.gui_input.connect(_map_input)
	add_child(map_view)
	_build_menu()
	_build_panel()
	bag = BagView.new()
	bag.hide()
	bag.set_anchors_preset(Control.PRESET_FULL_RECT)
	bag.closed.connect(close_panel)
	add_child(bag)
	get_viewport().size_changed.connect(_layout)
	_layout()

func _layout() -> void:
	if map_open: map_view.queue_redraw()
	vs = get_viewport().get_visible_rect().size
	sc = clampf(vs.y / 720.0, 0.7, 1.6)
	var r0 := 74.0 * sc
	var br := Vector2(vs.x - 120 * sc, vs.y - 120 * sc)
	buttons = {
		"atk": {"pos": br, "r": r0, "label": "УДАР"},
		"hook": {"pos": br + Vector2(-175, -40) * sc, "r": r0 * 0.92, "label": "КРЮК"},
		"steam": {"pos": br + Vector2(-20, -175) * sc, "r": r0 * 0.66, "label": "ПАР"},
		"jump": {"pos": br + Vector2(-300, 30) * sc, "r": r0 * 0.66, "label": "ПРЫЖОК"},
		"act": {"pos": br + Vector2(-190, -200) * sc, "r": r0 * 0.6, "label": ""},
		"menu": {"pos": Vector2(vs.x - 50 * sc, 46 * sc), "r": 30 * sc, "label": ""},
		"map": {"pos": Vector2(vs.x - 50 * sc - 260 * sc, 46 * sc), "r": 30 * sc, "label": ""},
		"hero": {"pos": Vector2(vs.x - 50 * sc - 330 * sc, 46 * sc), "r": 30 * sc, "label": ""},
		"bag": {"pos": Vector2(vs.x - 450 * sc, 46 * sc), "r": 30 * sc, "label": ""},
		"swap": {"pos": br + Vector2(73, -170) * sc, "r": r0 * 0.55, "label": ""},
	}
	if panel:
		panel.position = Vector2(vs.x * 0.5 - 330 * sc, 30 * sc)
		panel.size = Vector2(660 * sc, vs.y - 60 * sc)
	if menu:
		menu.size = Vector2(620 * sc, vs.y - 48 * sc)
		menu.position = (vs - menu.size) * 0.5
		if menu_open: _menu_text()

# ---------- меню ----------
func _build_menu() -> void:
	menu = PanelContainer.new()
	var sb := StyleBoxFlat.new()
	sb.bg_color = Color(0.07, 0.05, 0.1, 0.95)
	sb.set_corner_radius_all(18)
	sb.content_margin_left = 26
	sb.content_margin_right = 26
	sb.content_margin_top = 20
	sb.content_margin_bottom = 20
	menu.add_theme_stylebox_override("panel", sb)
	var v := VBoxContainer.new()
	v.add_theme_constant_override("separation", 9)
	v.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	var scroll: ScrollContainer = ScrollContainer.new()
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	menu.add_child(scroll)
	scroll.add_child(v)
	var t := Label.new()
	t.text = "Крюк и клинок"
	t.add_theme_font_size_override("font_size", 34)
	t.add_theme_color_override("font_color", Color("#ffe08a"))
	t.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	v.add_child(t)
	var play: HBoxContainer = HBoxContainer.new()
	v.add_child(play)
	_mbtn(play, "Продолжить", close_menu)
	_mbtn(play, "Вдвоём", func():
		close_menu()
		open_panel("coop"))
	_mbtn(v, "История реплик", func():
		close_menu()
		main.cine.open_log())
	var q := Label.new()
	q.name = "Q"
	q.add_theme_font_size_override("font_size", 22)
	v.add_child(q)
	var row := HBoxContainer.new()
	row.name = "Profiles"
	for i in 3:
		var b := Button.new()
		b.text = ["Низкое", "Среднее", "Высокое"][i]
		b.add_theme_font_size_override("font_size", 22)
		b.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		b.custom_minimum_size.y = 56
		b.pressed.connect(func():
			main.set_quality(i)
			_menu_text())
		row.add_child(b)
	v.add_child(row)
	_graphics_row(v, "Resolution", main.adjust_resolution, 5)
	_graphics_row(v, "Range", main.adjust_distance, 10)
	var sl := Label.new()
	sl.name = "Sens"
	sl.add_theme_font_size_override("font_size", 22)
	v.add_child(sl)
	var row2 := HBoxContainer.new()
	for d in [-0.2, 0.2]:
		var b := Button.new()
		b.text = "Медленнее" if d < 0 else "Быстрее"
		b.add_theme_font_size_override("font_size", 22)
		b.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		b.custom_minimum_size.y = 56
		b.pressed.connect(func():
			G.settings.sens = clampf(G.settings.sens + d, 0.4, 2.6)
			_menu_text())
		row2.add_child(b)
	v.add_child(row2)
	_mbtn(v, "Отложить задание", func():
		if not main.coop.guest: main.missions.abandon()
		else: main.toast("Твоё задание на паузе", 1.8)
		close_menu())
	_mbtn(v, "Начать игру заново", func():
		if main.coop.room.socket != null: main.coop.room.leave()
		G.reset_save()
		get_tree().reload_current_scene())
	var help := Label.new()
	help.text = "Крюк: держи — тянет к точке в прицеле, отпусти — подбросит.\nПар: рывок. Прыжок у стены — лезть вверх.\nЯдро Колосса — на загривке. Удар на скорости сильнее."
	help.add_theme_font_size_override("font_size", 18)
	help.add_theme_color_override("font_color", Color("#b9b3c6"))
	help.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	v.add_child(help)
	menu.visible = false
	add_child(menu)

func _mbtn(v: Container, t: String, f: Callable) -> void:
	var b := Button.new()
	b.text = t
	b.add_theme_font_size_override("font_size", 24)
	b.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	b.custom_minimum_size.y = 60
	b.pressed.connect(f)
	v.add_child(b)

func _graphics_row(parent: Container, key: String, apply: Callable, step: int) -> void:
	var row: HBoxContainer = HBoxContainer.new()
	parent.add_child(row)
	var value: Label = Label.new()
	value.name = key
	value.add_theme_font_size_override("font_size", 21)
	value.custom_minimum_size.x = 270
	row.add_child(value)
	for delta: int in [-step, step, 0]:
		var title: String = "Авто" if delta == 0 else ("−" if delta < 0 else "+")
		_mbtn(row, title, func():
			apply.call(delta)
			_menu_text())

func _menu_text() -> void:
	var quality: int = int(G.settings.quality)
	var online: bool = main.coop.room.socket != null
	menu.find_child("Q", true, false).text = "Профиль меняется вне комнаты" if online else "Качество графики"
	var profiles: Node = menu.find_child("Profiles", true, false)
	for i: int in 3:
		var button: Button = profiles.get_child(i) as Button
		button.disabled = online
		button.add_theme_color_override("font_color", GOLD if i == quality else Color.WHITE)
		button.add_theme_color_override("font_disabled_color", GOLD if i == quality else Color("#8c939b"))
	menu.find_child("Resolution", true, false).text = "3D  ·  %d%%%s" % [main.render_percent, "  Авто" if int(G.settings.resolution) == 0 else ""]
	menu.find_child("Range", true, false).text = "Дальность  ·  %d м" % G.view_range()
	for key: String in ["Resolution", "Range"]:
		var row: Node = menu.find_child(key, true, false).get_parent()
		var auto_button: Button = row.get_child(3) as Button
		var automatic: bool = int(G.settings.resolution if key == "Resolution" else G.settings.distance) == 0
		auto_button.add_theme_color_override("font_color", GOLD if automatic else Color.WHITE)
	menu.find_child("Sens", true, false).text = "Чувствительность обзора: %.1f" % G.settings.sens

func open_menu() -> void:
	menu_open = true
	_menu_text()
	menu.visible = true
	(menu.get_child(0) as ScrollContainer).scroll_vertical = 0
	_layout()
	_release_all()

func close_menu() -> void:
	menu_open = false
	menu.visible = false
	G.save_game(main.missions.serialize())

var map_zoom: float = 1.0
var map_center: Vector2
var map_fingers: Dictionary = {}
var map_drag: bool = false
const MAP_KEYS: Array[String] = ["−", "+", "Я", "Всё", "Закрыть"]

func _map_area() -> Vector2:
	return Vector2(vs.x - 308*sc,vs.y)

func _map_scale() -> float:
	var area: Vector2 = _map_area()
	return minf((area.x-12*sc)/G.W.W,(area.y-12*sc)/G.W.H)*map_zoom

func _map_button(i: int) -> Rect2:
	return Rect2(_map_area().x+sc*(10+71*i),80*sc,64*sc,54*sc) if i<4 else Rect2(vs.x-158*sc,16*sc,140*sc,50*sc)

func _zoom_map(point: Vector2, ratio: float) -> void:
	var offset: Vector2 = point - _map_area()*0.5
	var anchor: Vector2 = map_center + offset/_map_scale()
	map_zoom = clampf(map_zoom * ratio,1.0,8.0)
	map_center = anchor - offset/_map_scale()

func _map_input(event: InputEvent) -> void:
	map_view.queue_redraw()
	if event.device == InputEvent.DEVICE_ID_EMULATION: return
	if event is InputEventMouseButton or event is InputEventScreenTouch:
		var touch: bool = event is InputEventScreenTouch
		var pos: Vector2 = event.position
		if not event.pressed:
			if touch: map_fingers.erase(event.index)
			else: map_drag = false
			return
		for i in MAP_KEYS.size():
			if not _map_button(i).has_point(pos): continue
			match i:
				0: map_zoom = maxf(1.0,map_zoom/1.5)
				1: map_zoom = minf(8.0,map_zoom*1.5)
				2:
					map_center = player.px()
					map_zoom = maxf(4.0,map_zoom)
				3: map_zoom = 1.0
				4: close_map()
			return
		if pos.x > _map_area().x: return
		if touch: map_fingers[event.index] = pos
		elif event.button_index == MOUSE_BUTTON_LEFT: map_drag = true
		elif event.button_index == MOUSE_BUTTON_WHEEL_UP: _zoom_map(pos,1.3)
		elif event.button_index == MOUSE_BUTTON_WHEEL_DOWN: _zoom_map(pos,1.0/1.3)
	elif event is InputEventMouseMotion and map_drag:
		map_center -= event.relative / _map_scale()
	elif event is InputEventScreenDrag and map_fingers.has(event.index):
		var previous: Vector2 = map_fingers[event.index]
		map_fingers[event.index] = event.position
		if map_fingers.size() == 1:
			map_center -= event.relative / _map_scale()
		elif map_fingers.size() == 2:
			for key: int in map_fingers:
				if key == event.index: continue
				var other: Vector2 = map_fingers[key]
				_zoom_map(other,other.distance_to(event.position)/maxf(1.0,other.distance_to(previous)))

func open_map() -> void:
	map_zoom = 2.0
	map_center = player.px()
	map_open = true
	map_view.visible = true
	map_view.queue_redraw()
	_release_all()

func close_map() -> void:
	map_open = false
	map_fingers.clear()
	map_drag = false
	map_view.visible = false

# ---------- окно: кузница, герой, трактир ----------
func _build_panel() -> void:
	panel = PanelContainer.new()
	var sb := StyleBoxFlat.new()
	sb.bg_color = Color(0.07, 0.05, 0.1, 0.96)
	sb.set_corner_radius_all(18)
	sb.content_margin_left = 22
	sb.content_margin_right = 22
	sb.content_margin_top = 16
	sb.content_margin_bottom = 16
	panel.add_theme_stylebox_override("panel", sb)
	var sc2 := ScrollContainer.new()
	sc2.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	panel.add_child(sc2)
	panel_box = VBoxContainer.new()
	panel_box.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	panel_box.add_theme_constant_override("separation", 8)
	sc2.add_child(panel_box)
	panel.visible = false
	add_child(panel)

func open_panel(kind: String) -> void:
	panel_kind = kind
	panel_open = true
	panel.visible = true
	_release_all()
	_fill_panel()
	_layout()

func open_bag(shop: bool = false) -> void:
	_release_all()
	panel_open = true
	panel.visible = false
	bag.open(player,shop)

func close_panel() -> void:
	if panel_kind == "coop" and main.coop.room.socket != null and not main.coop.room.host and not main.coop.online:
		main.coop.room.leave()
	if bag.visible:
		bag.hide()
		if bag.shop:
			open_panel("shop")
			return
	panel_open = false
	panel.visible = false
	G.save_game(main.missions.serialize())

func _lbl(t: String, size: int, col := Color("#e6e1f0"), wrap := false) -> Label:
	var l := Label.new()
	l.text = t
	l.add_theme_font_size_override("font_size", int(size * sc))
	l.add_theme_color_override("font_color", col)
	if wrap:
		l.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
		l.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	panel_box.add_child(l)
	return l

## строка: слева заголовок и пояснение, справа кнопка
func _row(title: String, text: String, btn: String, enabled: bool, f: Callable, col := Color("#ffe08a")) -> void:
	var h := HBoxContainer.new()
	h.add_theme_constant_override("separation", 12)
	var v := VBoxContainer.new()
	v.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	var a := Label.new()
	a.text = title
	a.add_theme_font_size_override("font_size", int(21 * sc))
	a.add_theme_color_override("font_color", col)
	v.add_child(a)
	if text != "":
		var b := Label.new()
		b.text = text
		b.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
		b.add_theme_font_size_override("font_size", int(16 * sc))
		b.add_theme_color_override("font_color", Color("#b9b3c6"))
		v.add_child(b)
	h.add_child(v)
	if btn != "":
		var bt := Button.new()
		bt.text = btn
		bt.disabled = not enabled
		bt.custom_minimum_size = Vector2(170 * sc, 52 * sc)
		bt.add_theme_font_size_override("font_size", int(19 * sc))
		bt.pressed.connect(func():
			f.call()
			_fill_panel())
		h.add_child(bt)
	panel_box.add_child(h)

func _close_btn() -> void:
	var b := Button.new()
	b.text = "Закрыть"
	b.custom_minimum_size.y = 58 * sc
	b.add_theme_font_size_override("font_size", int(22 * sc))
	b.pressed.connect(close_panel)
	panel_box.add_child(b)

func _coop_panel() -> void:
	var room: RefCounted = main.coop.room
	_lbl("Игра вдвоём", 32, GOLD)
	var status: Label = _lbl(room.status, 21, MINT if room.socket != null else Color("#ffa48a"), true)
	status.visible = room.status != ""
	if room.socket == null:
		_lbl("У хозяина идут задания. Гость помогает в бою и сохраняет свои вещи и опыт.", 18, ICE, true)
		_mbtn(panel_box,"Создать комнату",func(): room.start(true))
		_lbl("Есть приглашение?", 20, GOLD)
		var input: LineEdit = LineEdit.new()
		input.name = "RoomCode"
		input.max_length = 32
		input.placeholder_text = "Введи или вставь код"
		input.virtual_keyboard_type = LineEdit.KEYBOARD_TYPE_DEFAULT
		input.add_theme_font_size_override("font_size",int(24*sc))
		input.custom_minimum_size.y = 58*sc
		input.clear_button_enabled = true
		panel_box.add_child(input)
		var join: Callable = func():
			var code: String = input.text
			input.release_focus()
			if main.inside or player.mode=="dead":
				status.visible = true
				status.text = "Для входа выйди в открытый мир"
				return
			room.start(false,code)
		input.text_submitted.connect(func(_value: String): join.call())
		_mbtn(panel_box,"Войти по коду",join)
		_lbl("Для связи используется публичный тестовый сервер EMQX. Игровые данные зашифрованы. Делись кодом только с другом.",16,Color("#c5cdda"),true)
	else:
		if room.host and room.ready():
			_lbl("Код комнаты",18,ICE)
			var key: String = room.code
			_lbl("%s  %s  %s  %s" % [key.left(4),key.substr(4,4),key.substr(8,4),key.right(4)],30,GOLD)
			_mbtn(panel_box,"Скопировать код",func():
				DisplayServer.clipboard_set(key)
				main.toast("Код скопирован",1.5)
				status.text = "Код скопирован")
		_lbl("Друг отмечен бирюзовым на карте." if room.connected else ("Можешь закрыть окно и играть, пока друг подключается." if room.host else "Дождись подключения или отмени вход."),19,ICE,true)
		_mbtn(panel_box,"Выйти из комнаты" if room.connected or room.host else "Отменить вход",func(): room.leave())

func _friend_dot(c: CanvasItem, pos: Vector2) -> void:
	c.draw_circle(pos, 10*sc, INK)
	c.draw_circle(pos, 7*sc, main.coop.TINT)


func _fill_panel() -> void:
	for ch: Node in panel_box.get_children():
		panel_box.remove_child(ch)
		ch.queue_free()
	var h: Dictionary = G.hero
	var shards := int(G.stats.shards)
	match panel_kind:
		"coop": _coop_panel()
		"shop":
			_lbl("Кузница Грома", 30, Color("#ffe08a"))
			_lbl("Осколков: %d ◆" % shards, 20)
			_row("Склад и скупка", "Забрать вещи, оставить снаряжение или продать артефакты.", "Открыть", true, func(): open_bag(true))
			_lbl("Припасы", 24, MINT)
			for key: String in ["wrap","flask"]:
				var goods: Dictionary = Pack.item(key)
				var price: int = int(goods.price)
				_row(goods.name, goods.desc, "Купить %d ◆" % price, shards >= price and Pack.used(h)<Pack.CAPACITY, func():
					if G.stats.shards >= price and Pack.used(h)<Pack.CAPACITY:
						G.stats.shards -= price
						Pack.add(h,key))
			_lbl("Оружие", 24, Color("#ef8f80"))
			for w in Gear.WEAPONS:
				var own: bool = h.weapons.has(w.id)
				var lvl := int(h.weapons.get(w.id, 0))
				var cost := int(w.cost) if not own else Gear.weapon_up_cost(lvl)
				var t: String = w.name + ("" if not own else ("  +%d" % lvl if lvl > 0 else "  (твоё)"))
				var btn := ("Купить %d ◆" % cost) if not own else (("Заточить %d ◆" % cost) if cost > 0 else "Предел")
				var wid: String = w.id
				_row(t, w.desc + ("" if not own else "  Урон +%d%%." % (lvl * 20)), btn, cost > 0 and shards >= cost, func():
					G.stats.shards -= cost
					if not own:
						G.hero.weapons[wid] = 0
						if Gear.weapon(wid).type == "ranged": G.hero.ammo[wid] = int(Gear.weapon(wid).mag)
						var carried: bool = Pack.add(G.hero,wid)
						main.toast("%s — %s" % [Gear.weapon(wid).name, "в рюкзаке" if carried else "на складе у Грома"], 2.4)
					else:
						G.hero.weapons[wid] = lvl + 1
						main.toast("%s: заточка +%d" % [Gear.weapon(wid).name, lvl + 1], 2.0))
			_lbl("УПМ", 24, Color("#8fe3f0"))
			for u in Gear.UPM:
				var lvl := Gear.up(h, u.id)
				var mx := int(u.max)
				var cost: int = int(u.cost[lvl]) if lvl < mx else -1
				var uid: String = u.id
				_row("%s  %d/%d" % [u.title, lvl, mx], u.text, ("%d ◆" % cost) if cost > 0 else "Предел", cost > 0 and shards >= cost, func():
					G.stats.shards -= cost
					G.hero.upm[uid] = lvl + 1
					if uid == "spare": player.tanks += 1
					if uid == "tank": player.gas = player.steam_max()
					main.toast("УПМ улучшен: " + str(Gear.UPM.filter(func(q): return q.id == uid)[0].title), 2.0), Color("#bff7ec"))
		"hero":
			var st := Gear.stats(h)
			_lbl("Стриж — уровень %d" % int(h.level), 30, Color("#ffe08a"))
			_lbl("Опыт: %d / %d   ·   очков навыка: %d" % [int(h.xp), Gear.xp_need(int(h.level)), int(h.pts)], 20)
			_lbl("Здоровье %d · пар %d · баллонов %d · трос %d м · осколков %d ◆" % [int(st.max_hp), int(st.steam_max), int(st.tanks), int(st.hook_range), shards], 17, Color("#b9b3c6"), true)
			_lbl("Навыки", 24, Color("#ef8f80"))
			for k in Gear.SKILLS:
				var lvl := Gear.sk(h, k.id)
				var kid: String = k.id
				_row("%s  %d/%d" % [k.name, lvl, int(k.max)], k.text, "+ очко" if lvl < int(k.max) else "Предел", lvl < int(k.max) and int(h.pts) > 0, func():
					G.hero.pts = int(G.hero.pts) - 1
					G.hero.skills[kid] = lvl + 1
					if kid == "vit": player.hp += 15.0)
			_row("Рюкзак", "Занято %d из 16 ячеек" % Pack.used(h), "Открыть", true, func(): open_bag())
		"post":
			_lbl("Почтовая повозка", 30, Color("#ffe08a"))
			_lbl("Везёт в любое знакомое безопасное место. 1 ◆ за поездку. Осколков: %d ◆" % shards, 18, Color("#b9b3c6"), true)
			var pp: Vector2 = player.px()
			for i in G.W.safePoints.size():
				var sp: Dictionary = G.W.safePoints[i]
				var known: bool = i == 0 or G.flags.get("sp:" + str(sp.name), false)
				var dist := Vector2(sp.x - pp.x, sp.y - pp.y).length() * Gear.S
				var here := dist < 40.0
				_row(str(sp.name).capitalize() if known else "???", ("%d м отсюда" % int(dist)) if known else "Сперва найди это место сам",
					"Ты здесь" if here else ("Ехать 1 ◆" if known else "—"), known and not here and shards >= 1, func():
						main.travel(sp)
						close_panel())
		"tavern":
			_lbl("Трактир «Тёплый котёл»", 30, Color("#ffe08a"))
			_lbl("Здоровье %d / %d   ·   осколков %d ◆" % [int(player.hp), int(player.max_hp()), shards], 20)
			for f in main.FOOD:
				var fd: Dictionary = f
				var free: bool = int(fd.cost) == 0
				var used: bool = free and int(G.flags.get("soupDay", -1)) == G.day()
				var btn := "Взять" if free else "%d ◆" % int(fd.cost)
				if used: btn = "Завтра"
				_row(fd.name, fd.text, btn, not used and shards >= int(fd.cost) and player.hp < player.max_hp(), func(): main.eat(fd))
	_close_btn()

func blocked() -> bool:
	return menu_open or map_open or panel_open or main.cine.active or main.cine.log_open() or main.missions.choice_bg.visible

func _release_all() -> void:
	joy_id = -1
	mouse_look = false
	look_ids.clear()
	btn_ids.clear()
	for k in pressed.keys(): _btn(k, false)
	player.in_move = Vector2.ZERO
	player.in_climb = false
	player.in_hook = false

# ---------- касания ----------
func _hit_button(p: Vector2) -> String:
	for k in buttons:
		var b: Dictionary = buttons[k]
		if k == "act" and action_label == "": continue
		if p.distance_to(b.pos) < b.r * 1.15: return k
	return ""

func _btn(name: String, on: bool) -> void:
	if on: pressed[name] = true
	else: pressed.erase(name)
	main.on_button(name, on)

func _input(e: InputEvent) -> void:
	if e is InputEventScreenTouch:
		if blocked() and e.pressed: return
		if e.pressed:
			var b := _hit_button(e.position)
			if b != "":
				btn_ids[e.index] = b
				_btn(b, true)
			elif e.position.x < vs.x * 0.42 and joy_id < 0:
				joy_id = e.index
				joy_base = e.position
				joy_pos = e.position
			else:
				look_ids[e.index] = e.position
		else:
			if btn_ids.has(e.index):
				_btn(btn_ids[e.index], false)
				btn_ids.erase(e.index)
			if e.index == joy_id:
				joy_id = -1
				player.in_move = Vector2.ZERO
			look_ids.erase(e.index)
	elif e is InputEventScreenDrag:
		if blocked(): return
		if e.index == joy_id:
			joy_pos = e.position
			var v: Vector2 = (joy_pos - joy_base) / (70.0 * sc)
			if v.length() > 1.0:
				joy_base = joy_pos - v.normalized() * 70.0 * sc
				v = v.normalized()
			player.in_move = v
		elif look_ids.has(e.index):
			var d: Vector2 = e.relative
			main.cam.look(d.x * 0.0052 * G.settings.sens, d.y * 0.0045 * G.settings.sens)
	elif e is InputEventMouseButton and e.device != InputEvent.DEVICE_ID_EMULATION:
		if blocked(): return
		if e.button_index == MOUSE_BUTTON_LEFT:
			if e.pressed:
				var b := _hit_button(e.position)
				if b != "":
					btn_ids[-2] = b
					_btn(b, true)
				else: mouse_look = true
			else:
				mouse_look = false
				if btn_ids.has(-2):
					_btn(btn_ids[-2], false)
					btn_ids.erase(-2)
	elif e is InputEventMouseMotion and e.device != InputEvent.DEVICE_ID_EMULATION and mouse_look and not blocked():
		main.cam.look(e.relative.x * 0.005, e.relative.y * 0.004)

func _key_move() -> Vector2:
	var v := Vector2.ZERO
	if Input.is_physical_key_pressed(KEY_A): v.x -= 1
	if Input.is_physical_key_pressed(KEY_D): v.x += 1
	if Input.is_physical_key_pressed(KEY_W): v.y -= 1
	if Input.is_physical_key_pressed(KEY_S): v.y += 1
	if v != Vector2.ZERO and not Input.is_physical_key_pressed(KEY_SHIFT): v = v.normalized() * 0.7
	return v

# ---------- кадр ----------
var _kb_on := false
func tick(dt: float, info: Dictionary) -> void:
	if joy_id < 0 and not blocked():
		var kv := _key_move()
		# клавиатура пишет направление, пока клавиши зажаты, и обнуляет его один раз — когда их отпустили
		if kv != Vector2.ZERO or _kb_on: player.in_move = kv
		_kb_on = kv != Vector2.ZERO
	hurt_flash = maxf(0.0, hurt_flash - dt)
	for t in toasts: t.t -= dt
	toasts = toasts.filter(func(t): return t.t > 0.0)
	action_label = info.get("action", "")
	set_meta("info", info)
	draw.visible = not main.cine.active and not bag.visible
	draw.queue_redraw()


func toast(text: String, sec := 2.4) -> void:
	for t in toasts:
		if t.text == text:
			t.t = sec
			return
	toasts.append({"text": text, "t": sec})
	if toasts.size() > 4: toasts.pop_front()

# ---------- рисование ----------
func _txt(c: CanvasItem, p: Vector2, s: String, size: int, col: Color, align := HORIZONTAL_ALIGNMENT_LEFT, w := -1.0) -> void:
	c.draw_string_outline(font, p, s, align, w, size, 6, Color(0.05, 0.03, 0.08, 0.85))
	c.draw_string(font, p, s, align, w, size, col)

func _bar(c: CanvasItem, p: Vector2, w: float, h: float, k: float, col: Color, back := Color(0, 0, 0, 0.45)) -> void:
	c.draw_rect(Rect2(p, Vector2(w, h)), back)
	c.draw_rect(Rect2(p + Vector2(2, 2), Vector2((w - 4) * clampf(k, 0, 1), h - 4)), col)

func _icon(c: CanvasItem, key: String, center: Vector2, size: float, tint: Color = Color.WHITE) -> void:
	var index: int = CELLS[key]
	var cell: Vector2 = ICONS.get_size() / Vector2(5, 4)
	var source: Rect2 = Rect2(Vector2(index % 5, floori(index / 5.0)) * cell, cell)
	var box: Vector2 = Vector2.ONE * size
	c.draw_texture_rect_region(ICONS, Rect2(center - box * 0.5, box), source, tint)

func _status(c: CanvasItem) -> void:
	var gas: Color = ICE if player.reload_t <= 0.0 else Color("#6a7a80")
	_icon(c, "heart", Vector2(35, 32) * sc, 25 * sc)
	_icon(c, "steam", Vector2(35, 58) * sc, 24 * sc)
	_bar(c, Vector2(55, 22) * sc, 263 * sc, 22 * sc, player.hp / player.max_hp(), Color("#e0574a"))
	_txt(c, Vector2(64, 40) * sc, str(int(player.hp)), int(17 * sc), Color.WHITE)
	_bar(c, Vector2(55, 51) * sc, 263 * sc, 15 * sc, player.gas / player.steam_max(), gas)
	for i in player.max_tanks():
		var center: Vector2 = Vector2(334 + i * 20, 53) * sc
		_icon(c, "tank", center + Vector2.DOWN * 2 * sc, 29 * sc, INK)
		_icon(c, "tank", center, 28 * sc, GOLD if i < player.tanks else Color("#707886"))
	c.draw_rect(Rect2(Vector2(16, 74) * sc, Vector2(365, 30) * sc), Color(INK, 0.78))
	_icon(c, "clock", Vector2(34, 89) * sc, 21 * sc)
	_icon(c, "shard", Vector2(126, 89) * sc, 24 * sc)
	_icon(c, "level", Vector2(217, 89) * sc, 22 * sc)
	_txt(c, Vector2(50, 95) * sc, G.clock_str(), int(17 * sc), Color.WHITE)
	_txt(c, Vector2(141, 95) * sc, str(int(G.stats.shards)), int(17 * sc), Color.WHITE)
	_txt(c, Vector2(232, 95) * sc, "Ур. %d" % int(G.hero.level), int(17 * sc), Color.WHITE)
	# Частота отрисовки движка, а не число физических тиков.
	var fps: int = roundi(Engine.get_frames_per_second())
	var color: Color = MINT if fps >= 30 else (GOLD if fps >= 20 else Color("#ff9386"))
	_txt(c, Vector2(291, 95) * sc, "%d FPS" % fps, int(17 * sc), color, HORIZONTAL_ALIGNMENT_CENTER, 88 * sc)

func _draw_button(c: CanvasItem, key: String, b: Dictionary, aim: bool) -> void:
	if key == "act" and action_label.is_empty(): return
	var pos: Vector2 = b.pos
	var radius: float = b.r
	var on: bool = pressed.has(key)
	var symbol: String = key
	var label: String = b.label
	var accent: Color = Color("#d2dde3")
	var detail: String = ""
	match key:
		"hook": accent = (MINT if player.aim_node != null else GOLD) if aim else accent
		"atk":
			accent = GOLD
			if G.hero.stowed:
				label = "ДОСТАТЬ"
				symbol = "swap"
		"hero", "bag": accent = GOLD
		"steam", "map": accent = ICE
		"act":
			accent = MINT
			detail = action_label
		"jump":
			if player.can_climb():
				symbol = "climb"
				label = "ЛЕЗТЬ"
				accent = MINT
		"swap":
			var weapon: Dictionary = player.weapon()
			label = "Достать" if G.hero.stowed else "Убрать"
			if G.hero.stowed: detail = weapon.short
			elif weapon.type == "ranged":
				detail = "заряжаю" if player.gun_reload > 0.0 else "%d/%d" % [player.ammo(), int(weapon.mag)]
			elif int(G.hero.weapons.get(weapon.id, 0)) > 0:
				detail = "+%d" % int(G.hero.weapons[weapon.id])
	var active: bool = on or key == "act" or (key == "hook" and aim)
	var fill: Color = INK.lerp(accent, 0.45 if on else (0.19 if active else 0.0))
	c.draw_circle(pos, radius + 2 * sc, Color(INK, 0.46))
	c.draw_circle(pos, radius, Color(fill, 0.87 if on else 0.61))
	c.draw_arc(pos, radius - sc, 0, TAU, 48, Color(accent, 1.0 if active else 0.78), (3 if on else 2) * sc, true)
	if key in ["hook", "atk", "act"]:
		c.draw_arc(pos, radius - 6 * sc, -2.38, -0.76, 20, accent, 2 * sc, true)
	var diameter: float = radius * (1.18 if label.is_empty() else 0.9)
	var center: Vector2 = pos + Vector2.UP * (0.0 if label.is_empty() else radius * 0.17)
	if key == "bag": ItemIcon.draw(c,"bag",center,diameter/64.0, GOLD)
	else: _icon(c, symbol, center, diameter * (0.89 if on else 1.0))
	if not label.is_empty():
		var fs: int = int((18 if radius > 55 * sc else 14) * sc)
		if key == "swap" and label.length() > 7: fs = int(12 * sc)
		_txt(c, pos + Vector2(-radius, radius * 0.61), label, fs, Color.WHITE, HORIZONTAL_ALIGNMENT_CENTER, radius * 2)
	if not detail.is_empty():
		var width: float = (200 if key == "act" else 116) * sc
		var left: float = clampf(pos.x - width * 0.5, 0, vs.x - width)
		_txt(c, Vector2(left, pos.y + radius + 21 * sc), detail, int(16 * sc), MINT if key == "act" else GOLD, HORIZONTAL_ALIGNMENT_CENTER, width)
	if key == "hero" and int(G.hero.pts) > 0:
		c.draw_circle(pos + Vector2(0.7, -0.7) * radius, 8 * sc, Color("#ff725d"))

func _draw_hud() -> void:
	var c := draw
	var info: Dictionary = get_meta("info", {})
	if info.is_empty(): return
	var f := int(22 * sc)
	# здоровье, пар, баллоны
	var x0 := 24 * sc
	_status(c)
	if main.coop.online:
		var distance: int = roundi(player.position.distance_to(main.coop.destination))
		_txt(c,Vector2(vs.x-224*sc,48*sc),"Друг  ·  %d м" % distance,int(18*sc),main.coop.TINT)
	# бафы с оставшимся временем
	var bx := x0 + 430 * sc
	for bd in [["dmg", "Заточка", "#ffb070"], ["wind", "Ветер", "#bff7ec"], ["herb", "Отвар", "#9be07a"], ["see", "Зоркость", "#ffe08a"]]:
		var tl: float = main.buff.get(bd[0], 0.0)
		if tl > 0.0:
			_txt(c, Vector2(bx, 40 * sc), "%s %d:%02d" % [bd[1], int(tl) / 60, int(tl) % 60], int(16 * sc), Color(bd[2]))
			bx += 130 * sc
	# цифры урона, лечения, опыта — всплывают над целью
	for n in main.nums:
		var np: Vector3 = n.pos + Vector3(0, n.t * 1.6, 0)
		if main.cam.camera.is_position_behind(np): continue
		var sp: Vector2 = main.cam.camera.unproject_position(np)
		var a := clampf(1.0 - (n.t - 0.6) / 0.5, 0.0, 1.0)
		var nc: Color = n.col
		nc.a = a
		var fsz := int((26 if n.txt.is_valid_int() else 18) * sc)
		_txt(c, sp + Vector2(-80 * sc + 2, 2), n.txt, fsz, Color(0, 0, 0, a * 0.6), HORIZONTAL_ALIGNMENT_CENTER, 160 * sc)
		_txt(c, sp + Vector2(-80 * sc, 0), n.txt, fsz, nc, HORIZONTAL_ALIGNMENT_CENTER, 160 * sc)
	# задание
	var q = info.get("quest")
	if q != null:
		c.draw_rect(Rect2(Vector2(x0 - 8 * sc, 112 * sc), Vector2(430 * sc, 74 * sc)), Color(0.05, 0.04, 0.08, 0.55))
		_txt(c, Vector2(x0, 138 * sc), q.title, int(21 * sc), Color("#ffe08a"))
		_wrap(c, Vector2(x0, 164 * sc), q.text, int(18 * sc), Color("#f4efe6"), 414 * sc)
	# прицел
	var ctr := vs * 0.5
	var aim: bool = player.aim_ok
	var ac := Color("#ffe08a") if aim else Color(1, 1, 1, 0.55)
	if aim and player.aim_node != null: ac = Color("#4ff0d1")
	c.draw_arc(ctr, 14 * sc, 0, TAU, 24, ac, 2.5 * sc)
	c.draw_circle(ctr, 2.5 * sc, ac)
	# точка на экране, куда цепляется крюк
	if aim:
		var sp: Vector2 = main.cam.camera.unproject_position(player.aim_point)
		if not main.cam.camera.is_position_behind(player.aim_point):
			c.draw_arc(sp, 9 * sc, 0, TAU, 16, ac, 3 * sc)
	# метки заданий на экране (как в больших песочницах: ромб над целью)
	for m in info.get("screen_marks", []):
		var p3: Vector3 = m.pos
		if main.cam.camera.is_position_behind(p3): continue
		var sp: Vector2 = main.cam.camera.unproject_position(p3)
		sp = sp.clamp(Vector2(30, 30) * sc, vs - Vector2(30, 30) * sc)
		var mc: Color = m.col
		var r := 13.0 * sc
		c.draw_colored_polygon(PackedVector2Array([sp + Vector2(0, -r), sp + Vector2(r, 0), sp + Vector2(0, r), sp + Vector2(-r, 0)]), mc)
		if m.get("letter", "") != "": _txt(c, sp + Vector2(-6 * sc, 7 * sc), m.letter, int(16 * sc), Color("#2a2236"))
		_txt(c, sp + Vector2(-40 * sc, 34 * sc), "%d м" % int(m.dist), int(15 * sc), Color.WHITE, HORIZONTAL_ALIGNMENT_CENTER, 80 * sc)
	# босс
	var bs = info.get("boss")
	if bs != null:
		_txt(c, Vector2(vs.x * 0.5 - 200 * sc, 30 * sc), bs.name, int(20 * sc), Color("#ffb0a0"))
		_bar(c, Vector2(vs.x * 0.5 - 200 * sc, 38 * sc), 400 * sc, 16 * sc, bs.k, Color("#e0574a"))
	# мини-карта
	_minimap(c, Vector2(vs.x - 200 * sc, 96 * sc), 170 * sc, info)
	# кнопки
	for key: String in buttons:
		_draw_button(c, key, buttons[key], aim)
	# джойстик
	if joy_id >= 0:
		c.draw_circle(joy_base, 70 * sc, Color(1, 1, 1, 0.12))
		c.draw_arc(joy_base, 70 * sc, 0, TAU, 32, Color(1, 1, 1, 0.35), 2 * sc)
		c.draw_circle(joy_base + (joy_pos - joy_base).limit_length(70 * sc), 30 * sc, Color(1, 1, 1, 0.4))
	else:
		c.draw_arc(Vector2(150, vs.y - 150) * Vector2(sc, 1) + Vector2(0, -0 * sc), 60 * sc, 0, TAU, 32, Color(1, 1, 1, 0.12), 2 * sc)
	# подсказки
	var ty := vs.y * 0.3
	for t in toasts:
		var a := clampf(t.t * 2.0, 0.0, 1.0)
		var tw := font.get_string_size(t.text, HORIZONTAL_ALIGNMENT_LEFT, -1, f).x + 30 * sc
		c.draw_rect(Rect2(Vector2(vs.x * 0.5 - tw * 0.5, ty - f), Vector2(tw, f * 1.5)), Color(0.05, 0.04, 0.08, 0.6 * a))
		_txt(c, Vector2(vs.x * 0.5 - tw * 0.5, ty), t.text, f, Color(1, 0.97, 0.88, a), HORIZONTAL_ALIGNMENT_CENTER, tw)
		ty += f * 1.7
	if hurt_flash > 0.0:
		c.draw_rect(Rect2(Vector2.ZERO, vs), Color(0.8, 0.1, 0.1, hurt_flash * 0.35))
	if player.mode == "dead":
		_txt(c, Vector2(0, vs.y * 0.45), "Стриж пал…", int(44 * sc), Color("#ffb0a0"), HORIZONTAL_ALIGNMENT_CENTER, vs.x)
		_txt(c, Vector2(0, vs.y * 0.45 + 46 * sc), "Очнёшься: " + str(main.nearest_safe().name), int(22 * sc), Color("#e6e1f0"), HORIZONTAL_ALIGNMENT_CENTER, vs.x)

func _wrap(c: CanvasItem, p: Vector2, s: String, size: int, col: Color, w: float) -> void:
	var words := s.split(" ")
	var line := ""
	var y := p.y
	var n := 0
	for wd in words:
		var t := wd if line == "" else line + " " + wd
		if font.get_string_size(t, HORIZONTAL_ALIGNMENT_LEFT, -1, size).x > w and line != "":
			_txt(c, Vector2(p.x, y), line, size, col)
			y += size * 1.15
			line = wd
			n += 1
			if n >= 2: return
		else: line = t
	if line != "": _txt(c, Vector2(p.x, y), line, size, col)

func _minimap(c: CanvasItem, o: Vector2, size: float, info: Dictionary) -> void:
	var p: Vector2 = player.px()
	var span := 1400.0   # пикселей мира в окне
	var W: float = G.W.W
	var H: float = G.W.H
	var tw: float = map_tex.get_width()
	var th: float = map_tex.get_height()
	var src := Rect2((p.x - span * 0.5) / W * tw, (p.y - span * 0.5) / H * th, span / W * tw, span / H * th)
	c.draw_rect(Rect2(o - Vector2(4, 4), Vector2(size + 8, size + 8)), Color(0.05, 0.04, 0.08, 0.7))
	c.draw_texture_rect_region(map_tex, Rect2(o, Vector2(size, size)), src)
	var to_mm := func(x: float, y: float) -> Vector2: return o + (Vector2(x, y) - p + Vector2(span, span) * 0.5) / span * size
	for m in info.get("marks", []):
		var q: Vector2 = to_mm.call(m.x, m.y).clamp(o + Vector2(6, 6), o + Vector2(size - 6, size - 6))
		c.draw_circle(q, 8 * sc, Color.html(m.col))
		_txt(c, q + Vector2(-5 * sc, 5 * sc), m.letter, int(12 * sc), Color("#2a2236"))
	for t in info.get("targets", []):
		var q: Vector2 = to_mm.call(t.x, t.y).clamp(o + Vector2(6, 6), o + Vector2(size - 6, size - 6))
		c.draw_circle(q, 6 * sc, Color("#ffe08a"))
		c.draw_arc(q, 9 * sc, 0, TAU, 16, Color("#2a2236"), 2)
	for col in info.get("colossi", []):
		var q: Vector2 = to_mm.call(col.x, col.y)
		if Rect2(o, Vector2(size, size)).has_point(q): c.draw_circle(q, 4 * sc, Color("#e0574a"))
	if main.coop.online:
		var peer: Vector3 = main.coop.destination / G.S
		var mark: Vector2 = to_mm.call(peer.x,peer.z)
		_friend_dot(c,mark.clamp(o + Vector2.ONE*10*sc,o + Vector2.ONE*(size-10*sc)))
	# стрелка героя (поворот камеры)
	var ctr := o + Vector2(size, size) * 0.5
	var yaw: float = main.cam.yaw
	var fwd := Vector2(-sin(yaw), -cos(yaw))
	var rt := Vector2(-fwd.y, fwd.x)
	c.draw_colored_polygon(PackedVector2Array([ctr + fwd * 10 * sc, ctr - fwd * 6 * sc + rt * 6 * sc, ctr - fwd * 6 * sc - rt * 6 * sc]), Color.WHITE)

func _draw_map() -> void:
	var c := map_view
	var info: Dictionary = get_meta("info", {})
	c.draw_rect(Rect2(Vector2.ZERO, vs), Color("#101823"))
	var W: float = G.W.W
	var H: float = G.W.H
	var k: float = _map_scale()
	var half: Vector2 = _map_area() * 0.5
	var extent: Vector2 = (half/k).min(Vector2(W,H)*0.5)
	map_center = map_center.clamp(extent,Vector2(W,H)-extent)
	var o: Vector2 = half-map_center*k
	c.draw_texture_rect(map_tex, Rect2(o, Vector2(W, H) * k), false)
	var to_m := func(x: float, y: float) -> Vector2: return o + Vector2(x, y) * k
	var labels: Array[Rect2] = []
	for s in G.W.sites:
		var site: Vector2 = to_m.call(s.x, s.y)
		if not Rect2(Vector2.ZERO,_map_area()).has_point(site): continue
		c.draw_circle(site,3*sc,GOLD)
		var width: float = font.get_string_size(s.name, HORIZONTAL_ALIGNMENT_LEFT, -1, int(15 * sc)).x + 6 * sc
		var pos: Vector2 = Vector2(clampf(site.x-width*0.5,0.0,_map_area().x-width), maxf(18*sc,site.y-21*sc))
		var label: Rect2 = Rect2(pos-Vector2(0,15*sc),Vector2(width,21*sc))
		if labels.any(func(r: Rect2) -> bool: return r.intersects(label)): continue
		labels.append(label)
		_txt(c, pos, s.name, int(15 * sc), Color(1, 1, 1, 0.9), HORIZONTAL_ALIGNMENT_CENTER, width)
	for s in G.W.safeZones:
		c.draw_arc(to_m.call(s.x, s.y), s.r * k, 0, TAU, 24, Color("#8fd6b6"), 2)
	# значки: трактир, кузница, места отдыха, насосы, тайники (если куплена карта)
	var icon: Callable = func(x: float, y: float, key: String, col: Color) -> void:
		var q: Vector2 = to_m.call(x, y)
		c.draw_circle(q, 12 * sc, Color(INK, 0.95))
		_icon(c, key, q, 19 * sc, col)
	icon.call(G.W.tavern.door.x, G.W.tavern.door.y, "inn", GOLD)
	for n in G.W.npcs:
		if n.name == "Кузнец Гром": icon.call(n.x, n.y, "forge", Color("#ff9985"))
		if str(n.get("aid","")).begins_with("coach_") and map_zoom >= 3.0: icon.call(n.x,n.y,"swap",MINT)
	for pm in G.W.pumps: icon.call(pm.x, pm.y, "pump", ICE)
	for hv in G.W.havens: icon.call(hv.x, hv.y, "haven", MINT)
	if G.flags.get("chestmap", false):
		for ch in main.world.chests:
			if ch.node.visible: icon.call(ch.x, ch.y, "chest", GOLD)
	for m in info.get("marks", []):
		var q: Vector2 = to_m.call(m.x, m.y)
		c.draw_circle(q, 11 * sc, Color.html(m.col))
		_txt(c, q + Vector2(-6 * sc, 6 * sc), m.letter, int(15 * sc), Color("#2a2236"))
	for t in info.get("targets", []):
		var q: Vector2 = to_m.call(t.x, t.y)
		c.draw_circle(q, 8 * sc, Color("#ffe08a"))
		c.draw_arc(q, 12 * sc, 0, TAU, 16, Color("#2a2236"), 2)
	var p: Vector2 = player.px()
	c.draw_circle(to_m.call(p.x, p.y), 7 * sc, Color.WHITE)
	c.draw_arc(to_m.call(p.x, p.y), 10 * sc, 0, TAU, 16, Color("#2a2236"), 2)
	if main.coop.online:
		var peer: Vector3 = main.coop.destination / G.S
		var mark: Vector2 = to_m.call(peer.x,peer.z)
		_friend_dot(c,mark)
		_txt(c, mark+Vector2(10*sc,-10*sc), "Друг", int(19*sc), main.coop.TINT)
	# легенда
	var lx: float = _map_area().x + 16 * sc
	c.draw_rect(Rect2(Vector2(_map_area().x,0),Vector2(308*sc,vs.y)),INK)
	for i in MAP_KEYS.size():
		var rect: Rect2 = _map_button(i)
		c.draw_rect(rect,Color("#294359"))
		_txt(c,rect.position+Vector2(0,rect.size.y*0.5+7*sc),MAP_KEYS[i],int(20*sc),GOLD,HORIZONTAL_ALIGNMENT_CENTER,rect.size.x)
	var ly: float = 50 * sc
	_txt(c, Vector2(lx, ly), "Карта", int(30 * sc), Color("#ffe08a"))
	ly += 120 * sc
	var legend: Array = [[Color.WHITE, "ты"], [Color("#ffe08a"), "цель задания"], [Color("#8fd6b6"), "безопасное место"],
		[Color("#ef8f80"), "буква — начать задание"], [GOLD, "трактир", "inn"], [Color("#ff9985"), "кузница", "forge"],
		[ICE, "насос для баллонов", "pump"], [MINT, "место силы", "haven"]]
	if G.flags.get("chestmap", false): legend.append([GOLD, "тайник", "chest"])
	for row: Array in legend:
		var center: Vector2 = Vector2(lx + 10 * sc, ly - 7 * sc)
		if row.size() == 3: _icon(c, row[2], center, 23 * sc, row[0])
		else: c.draw_circle(center, 8 * sc, row[0])
		_txt(c, Vector2(lx + 28 * sc, ly), row[1], int(18 * sc), Color("#e6e1f0"))
		ly += 26 * sc
	ly += 10 * sc
	for m in info.get("marks", []):
		_txt(c, Vector2(lx, ly), "%s — «%s»%s" % [m.letter, m.title, " (ночью)" if m.night else ""], int(16 * sc), Color.html(m.col))
		ly += 26 * sc
	ly += 10 * sc
	_txt(c, Vector2(lx, ly), "Места силы", int(20 * sc), Color("#bff7ec"))
	ly += 26 * sc
	for hv in G.W.havens:
		if ly > vs.y - 60 * sc: break
		var description: String = "%s — %s" % [hv.name, hv.get("perk", "")]
		var available: float = vs.x - lx - 12 * sc
		_wrap(c, Vector2(lx, ly), description, int(13 * sc), Color("#b9b3c6"), available)
		ly += (35 if font.get_string_size(description, HORIZONTAL_ALIGNMENT_LEFT, -1, int(13 * sc)).x > available else 20) * sc
	_txt(c, Vector2(lx, vs.y - 30 * sc), "Масштаб ×%.1f    ·    Сдвиг пальцем" % map_zoom, int(16 * sc), Color(1, 1, 1, 0.6))
