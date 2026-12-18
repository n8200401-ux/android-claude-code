extends CanvasLayer
## Сюжетные задания — перенос missions.js один в один (расстояния в пикселях мира).
## Метка с буквой на карте: подошёл — начал. Шаги разных видов, кат-сцены в начале и в конце,
## реплики по рации между делом.

const NEAR_MARK := 70.0

var main: Node
var cine: Node
var MISSIONS: Array
var CAST: Dictionary
var ACTS: Dictionary
var by_id := {}
var st := {"done": [], "active": null, "step": 0, "prologue": false, "choice": null}
var R = null            # состояние шага
var reset_pending := false
var started := false
var uid := ""
var checkpoint := {}
const Store = preload("res://scripts/save_store.gd")
# рация
var sub_q: Array = []
var sub_t := 0.0
var subs: PanelContainer
var subs_lbl: RichTextLabel
var choice_box: VBoxContainer
var choice_bg: ColorRect

func _ready() -> void:
	layer = 4
	MISSIONS = G.STORY.MISSIONS
	CAST = G.STORY.CAST
	ACTS = G.STORY.ACTS
	for m in MISSIONS: by_id[m.id] = m
	uid = str(randi() % 100000)
	_read_state(G.save_mission)
	subs = PanelContainer.new()
	var sb := StyleBoxFlat.new()
	sb.bg_color = Color(0.06, 0.05, 0.09, 0.78)
	sb.set_corner_radius_all(12)
	sb.content_margin_left = 18
	sb.content_margin_right = 18
	sb.content_margin_top = 8
	sb.content_margin_bottom = 8
	subs.add_theme_stylebox_override("panel", sb)
	subs_lbl = RichTextLabel.new()
	subs_lbl.bbcode_enabled = true
	subs_lbl.fit_content = true
	subs_lbl.scroll_active = false
	subs_lbl.add_theme_font_size_override("normal_font_size", 22)
	subs_lbl.add_theme_font_size_override("bold_font_size", 22)
	subs_lbl.mouse_filter = Control.MOUSE_FILTER_IGNORE
	subs.add_child(subs_lbl)
	subs.visible = false
	subs.gui_input.connect(func(e: InputEvent):
		if e is InputEventMouseButton and e.pressed: cine.open_log())
	add_child(subs)
	choice_bg = ColorRect.new()
	choice_bg.theme = preload("res://scripts/ui_skin.gd").theme()
	choice_bg.color = Color(0.03, 0.02, 0.05, 0.75)
	choice_bg.set_anchors_preset(Control.PRESET_FULL_RECT)
	choice_bg.visible = false
	add_child(choice_bg)
	choice_box = VBoxContainer.new()
	choice_box.add_theme_constant_override("separation", 16)
	choice_bg.add_child(choice_box)
	get_viewport().size_changed.connect(_layout)
	_layout()

func _read_state(saved: Dictionary) -> void:
	st = {"done": [], "active": null, "step": 0, "prologue": saved.get("prologue") == true, "choice": null}
	checkpoint = {}
	if saved.get("done") is Array:
		for id in saved.done:
			if id is String and by_id.has(id) and id not in st.done: st.done.append(id)
	if saved.get("choice") is String: st.choice = saved.choice
	var id: Variant = saved.get("active")
	if not id is String or not by_id.has(id) or st.done.has(id): return
	st.prologue = true
	st.active = id
	st.step = int(Store.number(saved.get("step")))
	# Ровно после последнего шага ещё может идти финальная сцена.
	if st.step < 0 or st.step > by_id[id].steps.size(): st.step = 0
	if saved.get("progress") is Dictionary: checkpoint = saved.progress

func _layout() -> void:
	var vs := get_viewport().get_visible_rect().size
	var w := minf(vs.x * 0.7, 900.0)
	# Подписи реплик между джойстиком и кнопками прыжка и крюка.
	var scale_ui: float = clampf(minf(vs.x / 1280.0, vs.y / 720.0), 0.7, 1.6)
	var right: float = vs.x - 484 * scale_ui
	var width: float = minf(w, maxf(280 * scale_ui, right - 232 * scale_ui))
	subs.position = Vector2(right - width, vs.y - 148 * scale_ui)
	subs.custom_minimum_size = Vector2(width, 0)
	subs.size = Vector2(width, 0)
	choice_box.position = Vector2((vs.x - w) * 0.5, vs.y * 0.2)
	choice_box.size = Vector2(w, vs.y * 0.6)

# ---------- рация ----------
func sub(line: String) -> void:
	var c := line.find(":")
	var key := line.substr(0, c) if c > 0 else ""
	if c > 0 and CAST.has(key):
		sub_q.append({"key": key, "who": CAST[key], "text": line.substr(c + 1).strip_edges()})
	else:
		sub_q.append({"key": "", "who": null, "text": line})

func _tick_subs(dt: float) -> void:
	if sub_t > 0.0:
		sub_t -= dt
		if sub_t <= 0.0: subs.visible = false
	if sub_t <= 0.0 and sub_q.size() > 0 and not cine.active:
		var s: Dictionary = sub_q.pop_front()
		var t := ""
		if s.who != null:
			t = "[b][color=%s]%s:[/color][/b] " % [s.who.get("col", "#ffe08a"), s.who.name]
		subs_lbl.text = t + s.text.replace("[", "(")
		subs.visible = true
		sub_t = 2.4 + s.text.length() * 0.05
		if s.who != null: cine.animate_line(s.key, s.text, s.who.name)
		cine.note(s.key, s.text, s.who == null)

# ---------- помощники ----------
func mission():
	return by_id.get(st.active) if st.active != null else null

func step_def():
	var m = mission()
	if m == null: return null
	return m.steps[st.step] if st.step < m.steps.size() else null

func tag_base() -> String:
	return "m:%s:%s:%d" % [uid, st.active, st.step]

func night() -> bool:
	return G.is_night()

func available() -> Array:
	var out := []
	for m in MISSIONS:
		if st.done.has(m.id) or m.id == st.active: continue
		var ok := true
		for n in m.get("need", []):
			if not st.done.has(n): ok = false
		if m.get("auto", false) and not st.prologue: ok = false
		if ok: out.append(m)
	return out

func _p() -> Dictionary:
	var pl = main.player
	var v: Vector2 = pl.px()
	return {"x": v.x, "y": v.y, "z": pl.pz(), "dead": pl.mode == "dead", "ground": pl.mode == "ground"}

func _near(x: float, y: float, r: float) -> bool:
	var p := _p()
	return Vector2(p.x - x, p.y - y).length() < r

# ---------- шаги ----------
func _place(s: Dictionary) -> void:
	for pl in s.get("place", []):
		var n = cine.keep(pl[0])
		n.x = pl[1]
		n.y = pl[2]
		n.z = pl[3] if pl.size() > 3 else 0.0
		n.goal = null

func begin(progress := {}) -> void:
	var s = step_def()
	if s == null: return
	R = {"t": 0.0, "done": false}
	_place(s)
	for l in s.get("say", []): sub(l)
	if s.has("hint"): main.toast(s.hint, 3.2)
	match s.t:
		"hits": R.base = G.stats.dummyHits - clampi(int(Store.number(progress.get("hits"))), 0, mini(s.n, G.stats.dummyHits))
		"rings":
			R.i = clampi(int(Store.number(progress.get("index"))), 0, s.pts.size() - 1)
			R.t = maxf(0.0, Store.number(progress.get("seconds")))
		"kill", "boss":
			R.defeated = _indices(progress.get("defeated"), s.spawn.size())
			R.seen = not R.defeated.is_empty()
			for i in s.spawn.size():
				if R.defeated.has(i): continue
				var sp: Array = s.spawn[i]
				var o: Dictionary = sp[3] if sp.size() > 3 else {}
				main.spawn_col(sp[0], sp[1], sp[2], tag_base() + (":boss" if s.t == "boss" else "") + ":" + str(i), true, o.get("hpMul", 1.0))
		"items":
			R.got = _indices(progress.get("items"), s.pts.size())
			_hunters(s)
		"go", "carry": _hunters(s)
		"follow":
			var n = cine.keep(s.who)
			R.i = clampi(int(Store.number(progress.get("index"), 1)), 1, s.path.size() - 1)
			n.x = s.path[R.i - 1][0]
			n.y = s.path[R.i - 1][1]
			n.goal = null
			n.z = s.get("z", 0.0)
			R.n = n
			R.lines = []
			R.nag = 0.0
		"escort":
			var n = cine.keep(s.who)
			n.x = s.from[0]
			n.y = s.from[1]
			n.z = 0.0
			R.n = n
			R.nag = 0.0
		"survive":
			R.waves = []
			for w in s.get("waves", []): R.waves.append({"w": w, "on": false})
			R.left = 0.0
		"scene": cine.play(s.s, func(): if R != null: R.done = true)
		"choice":
			for option in s.options:
				if st.choice == option.id:
					cine.play(option.scene, func(): if R != null: R.done = true)
					return
			_show_choice(s)

static func _indices(values: Variant, count: int) -> Array:
	var result := []
	if values is Array:
		for v in values:
			var i := int(Store.number(v, -1))
			if i >= 0 and i < count and not result.has(i): result.append(i)
	return result

func defeated(tag: String) -> void:
	if R == null or not R.has("defeated") or not tag.begins_with(tag_base() + ":"): return
	var i := int(tag.get_slice(":", tag.get_slice_count(":") - 1))
	if not R.defeated.has(i): R.defeated.append(i)

func _hunters(s: Dictionary) -> void:
	var i := 0
	for sp in s.get("spawn", []):
		var o: Dictionary = sp[3] if sp.size() > 3 else {}
		main.spawn_col(sp[0], sp[1], sp[2], tag_base() + ":h" + str(i), true, o.get("hpMul", 1.0))
		i += 1

func _alive_tagged(prefix: String) -> Array:
	var out := []
	for c in main.colossi:
		if c.tag.begins_with(prefix) and c.alive and c.state != "dying": out.append(c)
	return out

func _dispose(hard: bool) -> void:
	var s = step_def()
	if s == null: return
	if hard: main.despawn("m:%s:%s:" % [uid, st.active])
	else:
		for c in main.colossi:
			if c.tag.begins_with(tag_base() + ":"): c.hunt = false
	main.hunted = false
	R = null

func _tick(dt: float) -> bool:
	var s = step_def()
	if s == null or R == null: return false
	if R.done and s.t != "scene" and s.t != "choice": return true
	R.t += dt
	var p := _p()
	match s.t:
		"go", "carry":
			if s.t == "carry": _hunt()
			return _near(s.x, s.y, s.get("r", 110)) and (not s.has("z") or p.z >= s.z - 6) and (not s.get("night", false) or night()) and not p.dead
		"talk", "roof", "use", "scene", "choice": return R.done
		"hits": return G.stats.dummyHits - R.base >= s.n
		"night": return night()
		"rings":
			var g: Array = s.pts[R.i]
			if Vector2(p.x - g[0], p.y - g[1]).length() < 75.0 and absf(p.z - g[2]) < 80.0:
				R.i += 1
				main.sound("pickup")
				if R.i == 1: R.t = 0.0
				if R.i >= s.pts.size(): return true
			if s.has("time") and R.i > 0 and R.t > s.time:
				R.i = 0
				main.toast("Не успел. Ещё раз — с первого кольца", 2.4)
			return false
		"kill", "boss":
			var n := _alive_tagged(tag_base() + ":").size()
			if n > 0: R.seen = true
			if not R.seen and R.t > 6.0: R.seen = true
			return R.seen and n == 0
		"items": return R.got.size() >= s.pts.size()
		"follow":
			var n = R.n
			var d := Vector2(p.x - n.x, p.y - n.y).length()
			if d < s.get("near", 280):
				if n.goal == null:
					var g: Array = s.path[R.i]
					n.goal = {"x": g[0], "y": g[1], "speed": s.get("speed", 70)}
				if n.step(dt):
					for il in s.get("lines", []):
						var key: String = str(il[0]) + str(il[1])
						if int(il[0]) == R.i and not R.lines.has(key):
							R.lines.append(key)
							sub(il[1])
					R.i += 1
					if R.i >= s.path.size(): return true
			else:
				n.face_to(p.x - n.x, p.y - n.y)
				R.nag -= dt
				if R.nag <= 0.0 and d > s.get("near", 280) + 120:
					R.nag = 9.0
					sub(s.get("wait", s.who + ": Не отставай."))
			return false
		"escort":
			var n = R.n
			var d := Vector2(p.x - n.x, p.y - n.y).length()
			if d > 70.0 and d < 650.0:
				n.goal = {"x": p.x - (p.x - n.x) / d * 50.0, "y": p.y - (p.y - n.y) / d * 50.0, "speed": minf(170.0, 90.0 + d * 0.25)}
				n.step(dt)
			else:
				n.goal = null
				n.face_to(p.x - n.x, p.y - n.y)
				if d >= 650.0:
					R.nag -= dt
					if R.nag <= 0.0:
						R.nag = 8.0
						sub(s.get("wait", s.who + ": Подожди!"))
			var to: Array = s.to
			return Vector2(n.x - to[0], n.y - to[1]).length() < (to[2] if to.size() > 2 else 120.0)
		"survive":
			if _near(s.x, s.y, s.get("r", 300) * 1.5): R.left += dt
			else: R.t -= dt
			var wi := 0
			for w in R.waves:
				if not w.on and R.left >= w.w[0]:
					w.on = true
					main.spawn_col(w.w[1], w.w[2], w.w[3], tag_base() + ":w" + str(wi), true, 1.0)
				wi += 1
			return R.left >= s.time
	return false

func _hunt() -> void:
	main.hunted = true
	var p := _p()
	for c in main.colossi:
		if c.alive and c.state != "dying" and Vector2(c.x - p.x, c.y - p.y).length() < 2600.0:
			c.rage = maxf(c.rage, 1.2)
			if c.state == "wander":
				c.wx = p.x
				c.wy = p.y

# ---------- задание целиком ----------
func start(m: Dictionary) -> void:
	st.active = m.id
	st.step = 0
	R = null
	var intro := [{"op": "title", "a": m.title, "b": ACTS.get(str(int(m.act)), "")}]
	intro.append_array(cine.parse(m.get("intro", "")))
	cine.play(intro, begin)
	_save()

func next() -> void:
	_dispose(false)
	st.step += 1
	var m = mission()
	if st.step < m.steps.size():
		begin()
		var c = current()
		if c != null:
			main.toast(c.text, 2.6)
			main.sound("pickup")
		_save()
		return
	var fin := func(): _complete(m)
	cine.play(m.get("outro", ""), fin)

## Задание выполнено: награда, новые метки. Зовётся после финальной сцены —
## или при загрузке, если игру закрыли прямо во время неё.
func _complete(m: Dictionary) -> void:
	if st.active != m.id or st.done.has(m.id): return
	st.done.append(m.id)
	st.active = null
	st.step = 0
	_release_actors(m)
	main.reward(m)
	var fresh := []
	for q in available():
		if q.get("need", []).has(m.id): fresh.append("«" + q.title + "»")
	if fresh.size() > 0:
		get_tree().create_timer(3.6).timeout.connect(func(): main.toast("Новые метки на карте: " + ", ".join(fresh), 3.6))
	_save()

func _release_actors(m: Dictionary) -> void:
	var ids := {}
	for s in m.steps:
		if s.has("who"): ids[s.who] = true
		for pl in s.get("place", []): ids[pl[0]] = true
	for id in ids: cine.release(id)

func abandon() -> void:
	var m = mission()
	if m == null: return
	_dispose(true)
	_release_actors(m)
	st.active = null
	st.step = 0
	sub_q.clear()
	main.toast("«%s» отложено. Метка ждёт на карте" % m.title, 2.6)
	_save()

func current():
	var m = mission()
	var s = step_def()
	if m == null or s == null: return null
	var text: String = s.get("text", "")
	if R != null:
		match s.t:
			"hits": text += " (%d/%d)" % [mini(int(s.n), G.stats.dummyHits - R.base), int(s.n)]
			"rings":
				text += " (%d/%d)" % [R.i, s.pts.size()]
				if s.has("time") and R.i > 0: text += " · %d с" % maxi(0, ceili(s.time - R.t))
			"items": text += " (%d/%d)" % [R.got.size(), s.pts.size()]
			"kill":
				var n := _alive_tagged(tag_base() + ":").size()
				if s.spawn.size() > 1: text += " (%d/%d)" % [s.spawn.size() - n, s.spawn.size()]
			"survive": text += " · %d с" % maxi(0, ceili(s.time - R.left))
		if ((s.t == "go" and s.get("night", false)) or s.t == "night") and not night(): text += " — дождись ночи"
	return {"title": m.title, "text": text}

# ---------- выбор ----------
func _show_choice(s: Dictionary) -> void:
	main.hud._release_all()
	for ch in choice_box.get_children(): ch.queue_free()
	var l := Label.new()
	l.text = s.get("text", "Что делать?")
	l.add_theme_font_size_override("font_size", 28)
	l.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	choice_box.add_child(l)
	for o in s.options:
		var b := Button.new()
		b.text = o.label + "\n" + o.get("about", "")
		b.add_theme_font_size_override("font_size", 24)
		b.custom_minimum_size = Vector2(0, 110)
		b.pressed.connect(func():
			choice_bg.visible = false
			st.choice = o.id
			_save()
			cine.play(o.scene, func(): if R != null: R.done = true))
		choice_box.add_child(b)
	choice_bg.visible = true

# ---------- что можно сделать рядом ----------
func action():
	var p := _p()
	if cine.active or p.dead: return null
	var s = step_def()
	if s != null and R != null:
		if s.t == "use" and not R.done and _near(s.x, s.y, s.get("rr", 60)) and (not s.has("z") or p.z >= s.z - 8): return {"kind": "m-use", "label": s.get("label", "Осмотреть")}
		if s.t == "items":
			for i in s.pts.size():
				if not R.got.has(i) and p.z < 30.0 and _near(s.pts[i][0], s.pts[i][1], 55): return {"kind": "m-item", "i": i, "label": "Подобрать"}
		if (s.t == "night" or (s.t == "go" and s.get("night", false) and _near(s.x, s.y, 400))) and not night() and p.ground and p.z < 10.0:
			return {"kind": "m-wait", "label": "Ждать ночи"}
		return null
	if st.active != null or not p.ground or p.z > 10.0: return null
	for m in available():
		if _near(m.at[0], m.at[1], NEAR_MARK):
			if m.get("night", false) and not night(): return {"kind": "m-wait", "label": "Ждать ночи", "m": m}
			return {"kind": "m-start", "m": m, "label": "Начать: " + m.title}
	return null

func do_action(a: Dictionary) -> void:
	match a.kind:
		"m-start":
			if st.active == null and not st.done.has(a.m.id): start(a.m)
		"m-wait":
			G.set_hour(21.5)
			main.toast("Ты сел ждать. Стемнело.", 2.2)
		"m-item":
			var s = step_def()
			if s == null or s.t != "items" or R == null or R.got.has(a.i) or a.i < 0 or a.i >= s.pts.size(): return
			R.got.append(a.i)
			main.sound("chest")
			main.toast("%s (%d/%d)" % [s.pts[a.i][2] if s.pts[a.i].size() > 2 else "Находка", R.got.size(), s.pts.size()], 2.0)
			var found: Array = s.get("found", [])
			if a.i < found.size() and found[a.i] != null and found[a.i] != "": sub(found[a.i])
		"m-use":
			var s = step_def()
			main.sound("talk")
			if s.has("scene"): cine.play(s.scene, func(): if R != null: R.done = true)
			else: R.done = true

## разговор с жителем: если шаг ждёт именно его
func talk(n) -> bool:
	var s = step_def()
	if s == null or R == null or s.t != "talk" or R.done: return false
	var c: Dictionary = CAST.get(s.who, {})
	if c.is_empty() or (n.npc_name != c.get("npc", "") and n.aid != s.who): return false
	cine.play(s.get("scene", ""), func(): if R != null: R.done = true)
	return true

func event(name: String) -> void:
	var s = step_def()
	if name == "roof" and s != null and s.t == "roof" and R != null: R.done = true
	if name == "dead" and s != null and R != null and st.active != null and not ["scene", "choice", "talk"].has(s.t):
		_dispose(true)
		reset_pending = true

# ---------- кадр ----------
func update(dt: float) -> void:
	_tick_subs(dt)
	if not started:
		started = true
		if not st.prologue:
			cine.play(G.STORY.PROLOGUE, func():
				st.prologue = true
				for m in MISSIONS:
					if m.get("auto", false) and not st.done.has(m.id):
						start(m)
						return
				_save())
			return
		if st.active != null and by_id.has(st.active):
			if step_def() == null: _complete(mission())
			else: begin(checkpoint)
			checkpoint = {}
		else: st.active = null
	if cine.active: return
	if reset_pending and main.player.mode != "dead":
		reset_pending = false
		begin()
		var c = current()
		main.toast("Ещё раз: " + (c.text if c != null else ""), 2.6)
	if st.active == null or R == null or reset_pending: return
	if _tick(dt): next()

# ---------- метки ----------
func markers() -> Array:
	var out := []
	for m in available():
		var c: Dictionary = CAST.get(m.get("giver", ""), {})
		out.append({"x": m.at[0], "y": m.at[1], "letter": String(c.get("letter", c.get("name", "?"))).substr(0, 1), "col": c.get("col", "#ffe08a"), "title": m.title, "night": m.get("night", false), "who": c.get("name", "")})
	return out

func targets() -> Array:
	var s = step_def()
	if s == null or R == null or cine.active: return []
	match s.t:
		"go", "carry", "use", "survive": return [Vector2(s.x, s.y)]
		"talk":
			var c: Dictionary = CAST.get(s.who, {})
			for n in main.npcs:
				if n.aid == s.who or n.npc_name == c.get("npc", "-"): return [Vector2(n.x, n.y)]
			return []
		"hits":
			var d = main.world.dummies[1]
			return [Vector2(d.x, d.y)]
		"rings": return [Vector2(s.pts[R.i][0], s.pts[R.i][1])] if R.i < s.pts.size() else []
		"kill", "boss":
			var out := []
			for c in _alive_tagged(tag_base() + ":"): out.append(Vector2(c.x, c.y))
			return out
		"items":
			var out := []
			for i in s.pts.size():
				if not R.got.has(i): out.append(Vector2(s.pts[i][0], s.pts[i][1]))
			return out
		"follow", "escort":
			var out := [Vector2(R.n.x, R.n.y)]
			if s.t == "escort": out.append(Vector2(s.to[0], s.to[1]))
			return out
	return []

## что показать в самом мире: столбы света, кольца, предметы
func world_marks() -> Array:
	var out := []
	var s = step_def()
	if st.active == null:
		for m in markers(): out.append({"kind": "start", "x": m.x, "y": m.y, "z": 0.0, "col": m.col, "letter": m.letter})
	if s != null and R != null and not cine.active:
		match s.t:
			"go", "carry": out.append({"kind": "goal", "x": s.x, "y": s.y, "r": minf(s.get("r", 110), 140), "z": s.get("z", 0.0)})
			"use":
				if not R.done: out.append({"kind": "goal", "x": s.x, "y": s.y, "r": 40, "z": s.get("z", 0.0)})
			"survive": out.append({"kind": "area", "x": s.x, "y": s.y, "r": s.get("r", 300), "z": 0.0})
			"escort": out.append({"kind": "goal", "x": s.to[0], "y": s.to[1], "r": s.to[2] if s.to.size() > 2 else 120, "z": 0.0})
			"items":
				for i in s.pts.size():
					if not R.got.has(i): out.append({"kind": "item", "x": s.pts[i][0], "y": s.pts[i][1], "z": 0.0})
			"rings":
				for i in s.pts.size():
					if i >= R.i and i < R.i + 3: out.append({"kind": "ring", "x": s.pts[i][0], "y": s.pts[i][1], "z": s.pts[i][2], "next": i == R.i})
	return out

func boss():
	for c in main.colossi:
		if c.tag.find(":boss") >= 0 and c.alive and c.state != "dying": return c
	return null

func busy() -> bool:
	return cine.active or choice_bg.visible

func serialize() -> Dictionary:
	var data := st.duplicate(true)
	if not started:
		data.progress = checkpoint
		return data
	if R == null or step_def() == null: return data
	# Сохраняем только данные шага, без узлов, ссылок на NPC и временных врагов.
	match step_def().t:
		"hits": data.progress = {"hits": G.stats.dummyHits - R.base}
		"items": data.progress = {"items": R.got.duplicate()}
		"rings": data.progress = {"index": R.i, "seconds": R.t}
		"follow": data.progress = {"index": R.i}
		"kill", "boss": data.progress = {"defeated": R.defeated.duplicate()}
	return data

func _save() -> void:
	main.save()
