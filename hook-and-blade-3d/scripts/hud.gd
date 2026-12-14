extends CanvasLayer
## Экран игры: плавающий джойстик слева, обзор свайпом справа, кнопки,
## полоски здоровья и пара, мини-карта, задание, подсказки, большая карта, меню.
## Касания разбираются вручную — так работает мультитач (бежать, смотреть и бить одновременно).

const S := 1.0 / 15.0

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
	map_view.gui_input.connect(func(e: InputEvent):
		if e is InputEventMouseButton and e.pressed: close_map())
	add_child(map_view)
	_build_menu()
	get_viewport().size_changed.connect(_layout)
	_layout()

func _layout() -> void:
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
		"menu": {"pos": Vector2(vs.x - 50 * sc, 46 * sc), "r": 30 * sc, "label": "≡"},
		"map": {"pos": Vector2(vs.x - 50 * sc - 260 * sc, 46 * sc), "r": 30 * sc, "label": "🗺"},
	}
	if menu:
		menu.position = Vector2(vs.x * 0.5 - 260 * sc, vs.y * 0.5 - 250 * sc)
		menu.custom_minimum_size = Vector2(520 * sc, 0)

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
	v.add_theme_constant_override("separation", 12)
	menu.add_child(v)
	var t := Label.new()
	t.text = "Крюк и клинок"
	t.add_theme_font_size_override("font_size", 34)
	t.add_theme_color_override("font_color", Color("#ffe08a"))
	t.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	v.add_child(t)
	_mbtn(v, "Продолжить", close_menu)
	_mbtn(v, "История реплик", func():
		close_menu()
		main.cine.open_log())
	var q := Label.new()
	q.name = "Q"
	q.add_theme_font_size_override("font_size", 22)
	v.add_child(q)
	var row := HBoxContainer.new()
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
		main.missions.abandon()
		close_menu())
	_mbtn(v, "Начать игру заново", func():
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

func _mbtn(v: VBoxContainer, t: String, f: Callable) -> void:
	var b := Button.new()
	b.text = t
	b.add_theme_font_size_override("font_size", 24)
	b.custom_minimum_size.y = 60
	b.pressed.connect(f)
	v.add_child(b)

func _menu_text() -> void:
	menu.find_child("Q", true, false).text = "Качество графики: " + ["низкое", "среднее", "высокое"][int(G.settings.quality)] + " (меняется сразу)"
	menu.find_child("Sens", true, false).text = "Чувствительность обзора: %.1f" % G.settings.sens

func open_menu() -> void:
	menu_open = true
	_menu_text()
	menu.visible = true
	_release_all()

func close_menu() -> void:
	menu_open = false
	menu.visible = false
	G.save_game(main.missions.serialize())

func open_map() -> void:
	map_open = true
	map_view.visible = true
	map_view.queue_redraw()
	_release_all()

func close_map() -> void:
	map_open = false
	map_view.visible = false

func blocked() -> bool:
	return menu_open or map_open or main.cine.active or main.cine.log_open() or main.missions.choice_bg.visible

func _release_all() -> void:
	joy_id = -1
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
	elif e is InputEventMouseMotion and e.device != InputEvent.DEVICE_ID_EMULATION and mouse_look:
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
	draw.visible = not main.cine.active
	draw.queue_redraw()
	if map_open: map_view.queue_redraw()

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

func _draw_hud() -> void:
	var c := draw
	var info: Dictionary = get_meta("info", {})
	if info.is_empty(): return
	var f := int(22 * sc)
	# здоровье, пар, баллоны
	var x0 := 24 * sc
	_bar(c, Vector2(x0, 22 * sc), 300 * sc, 22 * sc, player.hp / player.max_hp(), Color("#e0574a"))
	_txt(c, Vector2(x0 + 8 * sc, 40 * sc), "%d" % int(player.hp), int(17 * sc), Color.WHITE)
	_bar(c, Vector2(x0, 50 * sc), 300 * sc, 16 * sc, player.gas / 100.0, Color("#8fe3f0") if player.reload_t <= 0.0 else Color("#6a7a80"))
	for i in player.max_tanks():
		var col := Color("#c07a4a") if i < player.tanks else Color(0.3, 0.3, 0.35, 0.6)
		c.draw_rect(Rect2(Vector2(x0 + 310 * sc + i * 20 * sc, 46 * sc), Vector2(14 * sc, 24 * sc)), col)
	_txt(c, Vector2(x0, 96 * sc), "%s  ·  осколков: %d  ·  ур. %d" % [G.clock_str(), int(G.stats.shards), int(G.hero.level)], int(18 * sc), Color("#e6e1f0"))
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
	for k in buttons:
		var b: Dictionary = buttons[k]
		var lbl: String = b.label
		if k == "act":
			if action_label == "": continue
			lbl = action_label
		if k == "jump" and player.can_climb(): lbl = "ЛЕЗТЬ"
		var on := pressed.has(k)
		var bc := Color(1, 1, 1, 0.16 if not on else 0.38)
		if k == "hook" and aim: bc = Color(1, 0.88, 0.54, 0.3 if not on else 0.5)
		if k == "act": bc = Color(0.31, 0.94, 0.82, 0.32)
		c.draw_circle(b.pos, b.r, bc)
		c.draw_arc(b.pos, b.r, 0, TAU, 32, Color(1, 1, 1, 0.5), 2.0 * sc)
		var fs := int((20 if b.r > 40 * sc else 15) * sc)
		if k == "act":
			_txt(c, b.pos + Vector2(-b.r * 2.2, b.r + 22 * sc), lbl, int(18 * sc), Color("#bff7ec"), HORIZONTAL_ALIGNMENT_CENTER, b.r * 4.4)
			_txt(c, b.pos + Vector2(-b.r, 8 * sc), "✋", int(26 * sc), Color.WHITE, HORIZONTAL_ALIGNMENT_CENTER, b.r * 2)
		else:
			_txt(c, b.pos + Vector2(-b.r, fs * 0.35), lbl, fs, Color.WHITE, HORIZONTAL_ALIGNMENT_CENTER, b.r * 2)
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
	# стрелка героя (поворот камеры)
	var ctr := o + Vector2(size, size) * 0.5
	var yaw: float = main.cam.yaw
	var fwd := Vector2(-sin(yaw), -cos(yaw))
	var rt := Vector2(-fwd.y, fwd.x)
	c.draw_colored_polygon(PackedVector2Array([ctr + fwd * 10 * sc, ctr - fwd * 6 * sc + rt * 6 * sc, ctr - fwd * 6 * sc - rt * 6 * sc]), Color.WHITE)

func _draw_map() -> void:
	var c := map_view
	var info: Dictionary = get_meta("info", {})
	c.draw_rect(Rect2(Vector2.ZERO, vs), Color(0.04, 0.03, 0.06, 0.9))
	var W: float = G.W.W
	var H: float = G.W.H
	var k := minf((vs.x - 340 * sc) / W, (vs.y - 60 * sc) / H)
	var o := Vector2(30 * sc, (vs.y - H * k) * 0.5)
	c.draw_texture_rect(map_tex, Rect2(o, Vector2(W, H) * k), false)
	var to_m := func(x: float, y: float) -> Vector2: return o + Vector2(x, y) * k
	for s in G.W.sites:
		_txt(c, to_m.call(s.x, s.y) + Vector2(-60, 0), s.name, int(13 * sc), Color(1, 1, 1, 0.75), HORIZONTAL_ALIGNMENT_CENTER, 120)
	for s in G.W.safeZones:
		c.draw_arc(to_m.call(s.x, s.y), s.r * k, 0, TAU, 24, Color("#8fd6b6"), 2)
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
	# легенда
	var lx := o.x + W * k + 24 * sc
	var ly := 60 * sc
	_txt(c, Vector2(lx, ly), "Карта", int(30 * sc), Color("#ffe08a"))
	ly += 44 * sc
	for row in [[Color.WHITE, "ты"], [Color("#ffe08a"), "цель задания"], [Color("#8fd6b6"), "безопасное место"], [Color("#ef8f80"), "буква — начать задание"]]:
		c.draw_circle(Vector2(lx + 10 * sc, ly - 7 * sc), 8 * sc, row[0])
		_txt(c, Vector2(lx + 28 * sc, ly), row[1], int(18 * sc), Color("#e6e1f0"))
		ly += 32 * sc
	ly += 10 * sc
	for m in info.get("marks", []):
		_txt(c, Vector2(lx, ly), "%s — «%s»%s" % [m.letter, m.title, " (ночью)" if m.night else ""], int(16 * sc), Color.html(m.col))
		ly += 26 * sc
	_txt(c, Vector2(lx, vs.y - 30 * sc), "Коснись, чтобы закрыть", int(16 * sc), Color(1, 1, 1, 0.6))
