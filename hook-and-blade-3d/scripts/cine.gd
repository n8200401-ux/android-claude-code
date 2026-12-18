extends CanvasLayer
## Кат-сцены на движке игры — тот же язык сцен, что в веб-версии:
##   veda: Подъём.                — реплика (ключ из CAST)
##   > Двенадцать лет назад…      — рассказчик
##   @cam x y [зум] [сек] · @follow id · @at id x y [dir] [z] · @walk/@go id x y [скорость]
##   @face id dir|id · @wait сек · @fade out|in [сек] · @clock час · @shake сила · @sound имя
##   @title A | B · @col tag вид x y [угол°] · @colgo tag x y [скорость] · @colpose tag поза
##   @colface tag x y · @coldel tag · @fire x y · @light x y r · @hide id · @keep id · @hold
## Реплики листаются касанием, «История» показывает всё сказанное.

const S := 1.0 / 15.0
const DIRS := {"down": Vector2(0, 1), "up": Vector2(0, -1), "left": Vector2(-1, 0), "right": Vector2(1, 0)}

var main: Node
var CAST: Dictionary
var active := false
var cmds: Array = []
var i := 0
var wait := 0.0
var block = null
var on_end: Callable
var hold := false
var kept_scene := false
var follow := ""
var view := Vector3.ZERO        # x, y (пиксели), z — зум
var cam_from := Vector3.ZERO
var cam_to = null
var cam_t := 0.0
var cam_d := 0.0
var cam_time := 0.0
var el_add := 0.0
var cols: Array = []            # колоссы сцены
var fires: Array = []
var lights: Array = []
var fade := 0.0
var fade_to := 0.0
var fade_v := 1.0
var moved := {}                 # житель -> где стоял
var temps: Array = []
var kept: Array = []
var hist_log: Array = []
# реплика на экране
var typed := 0.0
var full := ""
var _speaker: Node3D
var tapped := false
var narr := false

# интерфейс
var ui: Control
var bar_top: ColorRect
var bar_bot: ColorRect
var title_box: VBoxContainer
var title_a: Label
var title_b: Label
var narr_lbl: Label
var line_box: PanelContainer
var name_lbl: Label
var text_lbl: Label
var ready_lbl: Label
var fade_rect: ColorRect
var btn_log: Button
var btn_skip: Button
var hist: PanelContainer
var hist_list: VBoxContainer
var hist_scroll: ScrollContainer

func _ready() -> void:
	layer = 5
	CAST = G.STORY.CAST
	ui = Control.new()
	ui.theme = preload("res://scripts/ui_skin.gd").theme()
	ui.set_anchors_preset(Control.PRESET_FULL_RECT)
	ui.mouse_filter = Control.MOUSE_FILTER_STOP
	ui.gui_input.connect(_on_tap)
	ui.visible = false
	add_child(ui)
	bar_top = _rect(Color(0, 0, 0, 0.92))
	bar_bot = _rect(Color(0, 0, 0, 0.92))
	fade_rect = _rect(Color(0.02, 0.02, 0.05, 0.0))
	fade_rect.set_anchors_preset(Control.PRESET_FULL_RECT)
	title_box = VBoxContainer.new()
	title_box.set_anchors_preset(Control.PRESET_CENTER)
	title_box.alignment = BoxContainer.ALIGNMENT_CENTER
	title_box.grow_horizontal = Control.GROW_DIRECTION_BOTH
	title_box.grow_vertical = Control.GROW_DIRECTION_BOTH
	title_a = _label(52, Color("#ffe08a"))
	title_b = _label(24, Color("#e6e1f0"))
	title_a.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	title_b.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	title_box.add_child(title_a)
	title_box.add_child(title_b)
	title_box.visible = false
	title_box.mouse_filter = Control.MOUSE_FILTER_IGNORE
	ui.add_child(title_box)
	narr_lbl = _label(26, Color("#f4efe6"))
	narr_lbl.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	narr_lbl.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	narr_lbl.label_settings.font_color = Color("#f4efe6")
	ui.add_child(narr_lbl)
	line_box = PanelContainer.new()
	var sb := StyleBoxFlat.new()
	sb.bg_color = Color(0.08, 0.06, 0.11, 0.88)
	sb.border_color = Color(1, 0.88, 0.54, 0.6)
	sb.border_width_top = 2
	sb.corner_radius_top_left = 14
	sb.corner_radius_top_right = 14
	sb.corner_radius_bottom_left = 14
	sb.corner_radius_bottom_right = 14
	sb.content_margin_left = 22
	sb.content_margin_right = 22
	sb.content_margin_top = 12
	sb.content_margin_bottom = 14
	line_box.add_theme_stylebox_override("panel", sb)
	line_box.mouse_filter = Control.MOUSE_FILTER_IGNORE
	var vb := VBoxContainer.new()
	vb.mouse_filter = Control.MOUSE_FILTER_IGNORE
	line_box.add_child(vb)
	name_lbl = _label(24, Color("#ffe08a"))
	text_lbl = _label(26, Color("#f4efe6"))
	text_lbl.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	ready_lbl = _label(22, Color("#ffe08a"))
	ready_lbl.text = "▼"
	ready_lbl.horizontal_alignment = HORIZONTAL_ALIGNMENT_RIGHT
	vb.add_child(name_lbl)
	vb.add_child(text_lbl)
	vb.add_child(ready_lbl)
	ui.add_child(line_box)
	btn_log = _button("История")
	btn_log.pressed.connect(open_log)
	btn_skip = _button("Пропустить ⏭")
	btn_skip.pressed.connect(skip)
	# история реплик
	hist = PanelContainer.new()
	hist.theme = preload("res://scripts/ui_skin.gd").theme()
	var hb := StyleBoxFlat.new()
	hb.bg_color = Color(0.05, 0.04, 0.07, 0.96)
	hb.content_margin_left = 24
	hb.content_margin_right = 24
	hb.content_margin_top = 16
	hb.content_margin_bottom = 16
	hist.add_theme_stylebox_override("panel", hb)
	hist.set_anchors_preset(Control.PRESET_FULL_RECT)
	hist.visible = false
	var hv := VBoxContainer.new()
	hist.add_child(hv)
	var head := HBoxContainer.new()
	var ht := _label(28, Color("#ffe08a"))
	ht.text = "Что было сказано"
	ht.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	head.add_child(ht)
	var hx := Button.new()
	hx.text = "  ✕  "
	hx.add_theme_font_size_override("font_size", 28)
	hx.pressed.connect(close_log)
	head.add_child(hx)
	hv.add_child(head)
	hist_scroll = ScrollContainer.new()
	hist_scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	hist_scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	hv.add_child(hist_scroll)
	hist_list = VBoxContainer.new()
	hist_list.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	hist_list.add_theme_constant_override("separation", 10)
	hist_scroll.add_child(hist_list)
	add_child(hist)
	get_viewport().size_changed.connect(_layout)
	_layout()

func _rect(c: Color) -> ColorRect:
	var r := ColorRect.new()
	r.color = c
	r.mouse_filter = Control.MOUSE_FILTER_IGNORE
	ui.add_child(r)
	return r

func _label(sz: int, c: Color) -> Label:
	var l := Label.new()
	var ls := LabelSettings.new()
	ls.font_size = sz
	ls.font_color = c
	ls.outline_size = 6
	ls.outline_color = Color(0.05, 0.03, 0.08, 0.9)
	l.label_settings = ls
	l.mouse_filter = Control.MOUSE_FILTER_IGNORE
	return l

func _button(t: String) -> Button:
	var b := Button.new()
	b.text = t
	b.add_theme_font_size_override("font_size", 22)
	b.focus_mode = Control.FOCUS_NONE
	ui.add_child(b)
	return b

func _layout() -> void:
	var vs := get_viewport().get_visible_rect().size
	var bh := vs.y * 0.09
	bar_top.position = Vector2.ZERO
	bar_top.size = Vector2(vs.x, bh)
	bar_bot.position = Vector2(0, vs.y - bh)
	bar_bot.size = Vector2(vs.x, bh)
	var w := minf(vs.x * 0.8, 1000.0)
	line_box.position = Vector2((vs.x - w) * 0.5, vs.y - bh - 190)
	line_box.size = Vector2(w, 170)
	narr_lbl.position = Vector2(vs.x * 0.12, vs.y * 0.62)
	narr_lbl.size = Vector2(vs.x * 0.76, 140)
	title_box.position = Vector2(vs.x * 0.5 - 400, vs.y * 0.38)
	title_box.size = Vector2(800, 140)
	btn_log.position = Vector2(20, 10)
	btn_skip.position = Vector2(vs.x - 220, 10)

# ---------- разбор сцены ----------
static func parse(src) -> Array:
	if src is Array: return src
	var out := []
	for raw in String(src if src != null else "").split("\n"):
		var l := raw.strip_edges()
		if l == "" or l.begins_with("#"): continue
		if l.begins_with("@"):
			var sp := l.substr(1).split(" ", false, 1)
			var op := sp[0]
			var rest := sp[1] if sp.size() > 1 else ""
			if op == "title":
				var ab := rest.split("|")
				out.append({"op": op, "a": ab[0].strip_edges(), "b": ab[1].strip_edges() if ab.size() > 1 else ""})
				continue
			var args := []
			for v in rest.split(" ", false):
				args.append(float(v) if v.is_valid_float() else v)
			out.append({"op": op, "args": args})
		elif l.begins_with(">"):
			out.append({"op": "narr", "text": l.substr(1).strip_edges()})
		else:
			var c := l.find(":")
			var key := l.substr(0, c) if c > 0 else ""
			var re := RegEx.create_from_string("^[a-z0-9_]+$")
			if c > 0 and re.search(key) != null:
				out.append({"op": "say", "who": key, "text": l.substr(c + 1).strip_edges()})
			else:
				out.append({"op": "narr", "text": l})
	return out

# ---------- актёры ----------
func _find_npc(id: String):
	var c: Dictionary = CAST.get(id, {})
	for n in main.npcs:
		if (c.has("npc") and n.npc_name == c.npc) or n.aid == id: return n
	return null

func actor(id: String, x = null, y = null):
	if id == "hero": return main.player
	var c: Dictionary = CAST.get(id, {"name": id})
	var n = _find_npc(id)
	if n == null:
		n = main.add_npc({"name": c.get("name", id), "aid": id, "x": x if x != null else 0.0, "y": y if y != null else 0.0,
			"lines": c.get("lines", ["…"]), "look": c.get("look", {}), "kid": c.get("kid", false)})
		n.temp = true
		temps.append(n)
	elif not n.temp and not moved.has(n):
		moved[n] = {"x": n.x, "y": n.y, "z": n.z, "patrol": n.patrol}
	n.held = true
	return n

func release(id) -> void:
	var n = id
	if id is String:
		if id == "hero": return
		n = _find_npc(id)
	if n == null: return
	kept.erase(n)
	n.held = false
	n.goal = null
	if temps.has(n):
		temps.erase(n)
		main.remove_npc(n)
	elif moved.has(n):
		var m: Dictionary = moved[n]
		n.x = m.x
		n.y = m.y
		n.z = m.z
		n.patrol = m.patrol
		moved.erase(n)

func keep(id: String):
	var n = actor(id)
	if n != main.player and not kept.has(n): kept.append(n)
	return n

func _pos(n) -> Vector2:
	if n == main.player: return main.player.px()
	return Vector2(n.x, n.y)

func _face(n, dx: float, dy: float) -> void:
	if n == main.player: main.player.face_dir2(dx, dy)
	else: n.face_to(dx, dy)

# ---------- шаги сцены ----------
func _num(v, d: float) -> float:
	return float(v) if (v is float or v is int) else d

func _arg(a: Array, k: int, d = null):
	return a[k] if a.size() > k else d

func cam_to_xy(x: float, y: float, z: float, t: float) -> void:
	follow = ""
	if t <= 0.0:
		view = Vector3(x, y, z)
		cam_to = null
		return
	cam_from = view
	cam_to = Vector3(x, y, z)
	cam_t = 0.0
	cam_d = t

func _col(tag: String):
	for c in cols:
		if c.tag == tag: return c
	return null

func exec(c: Dictionary, instant: bool) -> void:
	var a: Array = c.get("args", [])
	match c.op:
		"cam": cam_to_xy(a[0], a[1], _num(_arg(a, 2), 1.0), 0.0 if instant else _num(_arg(a, 3), 0.0))
		"follow": follow = str(a[0])
		"at":
			var n = actor(str(a[0]), a[1], a[2])
			var z := _num(_arg(a, 4), 0.0)
			if n == main.player:
				main.player.set_px(a[1], a[2], z)
				main.player.held = true
			else:
				n.x = a[1]
				n.y = a[2]
				n.z = z
			var dk = _arg(a, 3)
			if dk is String and DIRS.has(dk): _face(n, DIRS[dk].x, DIRS[dk].y)
		"walk", "go":
			var n = actor(str(a[0]))
			if instant:
				if n == main.player: main.player.set_px(a[1], a[2], main.player.pz())
				else:
					n.x = a[1]
					n.y = a[2]
				n.goal = null
			else:
				n.goal = {"x": a[1], "y": a[2], "speed": _num(_arg(a, 3), 60.0)}
				if c.op == "go": block = {"walk": n}
		"face":
			var n = actor(str(a[0]))
			var dk = a[1]
			if dk is String and DIRS.has(dk): _face(n, DIRS[dk].x, DIRS[dk].y)
			else:
				var o = actor(str(dk))
				var p0 := _pos(n)
				var p1 := _pos(o)
				_face(n, p1.x - p0.x, p1.y - p0.y)
		"wait":
			if not instant: wait = a[0]
		"fade":
			fade_to = 1.0 if str(a[0]) == "out" else 0.0
			if instant: fade = fade_to
			else:
				fade_v = 1.0 / maxf(0.05, _num(_arg(a, 1), 0.8))
				block = {"fade": true}
		"clock": main.set_clock(a[0])
		"shake":
			if not instant: main.shake(_num(_arg(a, 0), 6.0))
		"sound":
			if not instant: main.sound(str(a[0]))
		"title":
			if not instant:
				title_a.text = c.a
				title_b.text = c.b
				title_box.visible = true
				block = {"title": 3.0}
		"col":
			var k = _col(str(a[0]))
			if k:
				cols.erase(k)
				k.queue_free()
			var cc = main.scene_colossus(str(a[1]), a[2], a[3], deg_to_rad(_num(_arg(a, 4), 90.0)))
			cc.tag = str(a[0])
			cols.append(cc)
		"colgo":
			var k = _col(str(a[0]))
			if k:
				if instant:
					k.x = a[1]
					k.y = a[2]
				else: k.goal = {"x": a[1], "y": a[2], "speed": _num(_arg(a, 3), 40.0)}
		"colpose":
			var k = _col(str(a[0]))
			if k:
				k.state = str(a[1])
				k.st = 0.0
		"colface":
			var k = _col(str(a[0]))
			if k: k.a = atan2(a[2] - k.y, a[1] - k.x)
		"coldel":
			var k = _col(str(a[0]))
			if k:
				cols.erase(k)
				k.queue_free()
		"fire": fires.append(main.scene_fire(a[0], a[1]))
		"light": lights.append(main.scene_light(a[0], a[1], _num(_arg(a, 2), 120.0)))
		"hide":
			var n = actor(str(a[0]))
			kept.erase(n)
			release(n)
		"keep": keep(str(a[0]))
		"hold": hold = true
		"say", "narr":
			if not instant: show_line(c)
			else: note(c.get("who", ""), c.text, c.op == "narr")

# ---------- реплики ----------
func note(who: String, text: String, is_narr := false) -> void:
	if hist_log.size() > 0 and hist_log[-1].get("text", "") == text and hist_log[-1].get("who", "") == who: return
	hist_log.append({"who": who, "text": text, "narr": is_narr})
	if hist_log.size() > 400: hist_log = hist_log.slice(hist_log.size() - 400)

func _stop_speech() -> void:
	if is_instance_valid(_speaker): _speaker.speak("")
	_speaker = null

# Мимика привязана к видимому актёру. Закадровый текст актёра не создаёт.
func animate_line(key: String, text: String, speaker: String = "") -> void:
	_stop_speech()
	if key == "hero":
		_speaker = main.player.model
		_speaker.speak(text)
		return
	var actor_node: Node = _find_npc(key) if not key.is_empty() else null
	if actor_node == null and not speaker.is_empty():
		for resident: Node in main.npcs:
			if resident.npc_name == speaker:
				actor_node = resident
				break
	if actor_node != null and actor_node.visible and not actor_node.scarecrow:
		_speaker = actor_node.body
		_speaker.speak(text)

func show_line(c: Dictionary) -> void:
	var who: String = c.get("who", "")
	narr = c.op == "narr" or not CAST.has(who)
	full = c.text
	typed = 0.0
	tapped = false
	note(who, full, narr)
	ready_lbl.modulate.a = 0.0
	if narr:
		_stop_speech()
		narr_lbl.text = ""
		narr_lbl.visible = true
		line_box.visible = false
	else:
		var cw: Dictionary = CAST[who]
		name_lbl.text = cw.name
		name_lbl.label_settings.font_color = Color.html(cw.get("col", "#ffe08a"))
		text_lbl.text = ""
		line_box.visible = true
		narr_lbl.visible = false
		if who != "hero":
			var n = _find_npc(who)
			if n != null:
				var hp: Vector2 = main.player.px()
				if Vector2(n.x - hp.x, n.y - hp.y).length() < 400.0: n.face_to(hp.x - n.x, hp.y - n.y)
		animate_line(who, full)
		main.sound("talk")
	block = {"line": true}

func tap_line() -> void:
	if block == null or not block.has("line"): return
	if typed < full.length(): typed = full.length()
	else: tapped = true

func _on_tap(e: InputEvent) -> void:
	if e is InputEventMouseButton and e.pressed and e.button_index == MOUSE_BUTTON_LEFT:
		tap_line()

func open_log() -> void:
	if log_open(): return
	main.hud._release_all()
	for ch in hist_list.get_children(): ch.queue_free()
	if hist_log.is_empty():
		var l := _label(22, Color("#b9b3c6"))
		l.text = "Пока ничего."
		hist_list.add_child(l)
	for e in hist_log:
		var l := Label.new()
		l.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
		l.custom_minimum_size.x = get_viewport().get_visible_rect().size.x - 90
		var ls := LabelSettings.new()
		ls.font_size = 22
		l.label_settings = ls
		if e.has("sep"):
			l.text = e.sep
			ls.font_color = Color("#6f6880")
			l.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
		elif e.narr or not CAST.has(e.who):
			l.text = e.text
			ls.font_color = Color("#c9c3d6")
		else:
			l.text = CAST[e.who].name + ": " + e.text
			ls.font_color = Color.html(CAST[e.who].get("col", "#ffe08a")).lerp(Color.WHITE, 0.35)
		hist_list.add_child(l)
	hist.visible = true
	await get_tree().process_frame
	await get_tree().process_frame
	hist_scroll.scroll_vertical = int(hist_scroll.get_v_scroll_bar().max_value)

func close_log() -> void:
	hist.visible = false

func log_open() -> bool:
	return hist.visible

# ---------- сцена целиком ----------
func play(src, end: Callable = Callable()) -> void:
	var list := parse(src)
	if not hold:
		_clear_props()
		fade = 0.0
		fade_to = 0.0
	cmds = list
	i = 0
	wait = 0.0
	block = null
	on_end = end
	follow = ""
	cam_to = null
	hold = false
	active = true
	var has_text := false
	for c in cmds:
		if c.has("text"): has_text = true
	if hist_log.size() > 0 and not hist_log[-1].has("sep") and has_text: hist_log.append({"sep": "· · ·"})
	var has_cam := false
	for c in cmds:
		if c.op == "cam": has_cam = true
	if not has_cam or not kept_scene:
		var p: Vector2 = main.player.px()
		view = Vector3(p.x, p.y, 1.2)
	ui.visible = true
	main.player.held = true
	main.player.detach(false)
	main.player.velocity = Vector3.ZERO
	main.on_cine(true)

func _clear_props() -> void:
	for c in cols: c.queue_free()
	for f in fires: f.queue_free()
	for l in lights: l.queue_free()
	cols.clear()
	fires.clear()
	lights.clear()

func skip() -> void:
	if not active: return
	while i < cmds.size():
		exec(cmds[i], true)
		i += 1
	fade = 0.0
	finish()

func finish() -> void:
	_stop_speech()
	active = false
	block = null
	ui.visible = false
	title_box.visible = false
	narr_lbl.visible = false
	line_box.visible = false
	close_log()
	kept_scene = hold
	if not hold: _clear_props()
	for n in temps.duplicate():
		if not kept.has(n): release(n)
	for n in moved.keys():
		if not kept.has(n): release(n)
	for n in kept: n.goal = null
	main.player.held = false
	main.player.goal = null
	fade = 0.0
	fade_rect.color.a = 0.0
	main.on_cine(false)
	var cb := on_end
	on_end = Callable()
	if cb.is_valid(): cb.call()

## камера сцены: точка (view.x, view.y), «зум» как в 2D — чем больше, тем ближе
func _camera(dt: float) -> void:
	cam_time += dt
	var focus := Vector3(view.x * S, 1.4, view.y * S)
	var z := maxf(0.3, view.z)
	var dist := 15.0 / z
	var el := deg_to_rad(24.0 if z > 1.0 else 34.0)
	var big := 0.0
	for c in cols:
		var d := Vector2(c.x - view.x, c.y - view.y).length() * S
		if d < 55.0: big = maxf(big, c.H * S)
	if big > 0.0:
		focus.y = maxf(focus.y, big * 0.45)
		dist = maxf(dist, big * 1.9)
		el = deg_to_rad(18.0)
	var yaw := sin(cam_time * 0.05) * 0.12
	# если между камерой и героями стена или камень — поднимаемся выше
	var space: PhysicsDirectSpaceState3D = main.get_world_3d().direct_space_state
	var want := 0.0
	for add: float in [0.0, 0.3, 0.55, 0.8]:
		var e2 := minf(1.35, el + add)
		var o2 := Vector3(sin(yaw) * cos(e2), sin(e2), cos(yaw) * cos(e2)) * dist
		var q := PhysicsRayQueryParameters3D.create(focus + Vector3(0, 0.4, 0), focus + o2, 1)
		if space.intersect_ray(q).is_empty():
			want = add
			break
		want = add
	el_add = lerpf(el_add, want, minf(1.0, dt * 2.5))
	el = minf(1.35, el + el_add)
	var off := Vector3(sin(yaw) * cos(el), sin(el), cos(yaw) * cos(el)) * dist
	main.cam.override = true
	main.cam.ov_pos = focus + off
	main.cam.ov_look = focus

func update(dt: float) -> void:
	if not active or hist.visible: return
	for n in main.npcs:
		if n.held and n.goal != null: n.step(dt)
	for c in cols: c.scene_tick(dt)
	if follow != "":
		var n = actor(follow)
		var p := _pos(n)
		view.x += (p.x - view.x) * minf(1.0, dt * 4.0)
		view.y += (p.y - view.y) * minf(1.0, dt * 4.0)
	elif cam_to != null:
		cam_t += dt
		var k := minf(1.0, cam_t / cam_d)
		var e := 2.0 * k * k if k < 0.5 else 1.0 - pow(-2.0 * k + 2.0, 2.0) / 2.0
		view = cam_from.lerp(cam_to, e)
		if k >= 1.0: cam_to = null
	_camera(dt)
	if fade != fade_to:
		var d := fade_v * dt
		fade = minf(fade_to, fade + d) if fade < fade_to else maxf(fade_to, fade - d)
	fade_rect.color.a = fade
	if block != null:
		if block.has("line"):
			if typed < full.length():
				typed = minf(full.length(), typed + dt * 48.0)
				var shown := full.substr(0, int(typed))
				if narr: narr_lbl.text = shown
				else: text_lbl.text = shown
			elif tapped:
				_stop_speech()
				block = null
				tapped = false
				line_box.visible = false
				narr_lbl.visible = false
			else:
				ready_lbl.modulate.a = 0.5 + 0.5 * sin(Time.get_ticks_msec() * 0.008)
		elif block.has("walk"):
			if block.walk.goal == null: block = null
		elif block.has("fade"):
			if fade == fade_to: block = null
		elif block.has("title"):
			block.title -= dt
			if block.title <= 0.0:
				title_box.visible = false
				block = null
		if block != null: return
	if wait > 0.0:
		wait -= dt
		return
	while i < cmds.size() and block == null and wait <= 0.0:
		var c: Dictionary = cmds[i]
		i += 1
		exec(c, false)
	if i >= cmds.size() and block == null and wait <= 0.0: finish()
