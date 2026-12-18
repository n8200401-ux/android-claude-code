extends PanelContainer
## Одно окно на всю паузу. Левая часть остаётся доступна при прокрутке.
const Palette = preload("res://scripts/ui_skin.gd")
const Skyline = preload("res://scripts/skyline.gd")
const Trials = preload("res://scripts/flight_trials.gd")
const Gear = preload("res://scripts/gear.gd")
const SECTIONS := ["Задание", "Полёты", "Маяки", "Настройки", "Помощь"]
var main: Node
var hud: CanvasLayer
var pages: Array[VBoxContainer] = []
var tabs: Array[Button] = []
var page := 0
var last_volume := 70
var scroll: ScrollContainer
var stats: Label
var progress: Label
var story: Label
var goal: Label
var prize: Label
var defer: Button
var erase: Button
var room: Button
var flight_note: Label
var cancel_flight: Button
var signal_note: Label
var signal_total: Label
var signal_buttons: Array[Button] = []
var return_btn: Button
var records: Array[Label] = []
var launch: Array[Button] = []
var confirm := ""
var body: HBoxContainer
var modal: VBoxContainer
var warning: Label
var explain: Label
var accept: Button

func configure(owner_hud: CanvasLayer) -> void:
	hud = owner_hud
	main = hud.main
	theme = Palette.theme()
	add_theme_stylebox_override("panel", Palette.frame(22))
	body = HBoxContainer.new()
	body.add_theme_constant_override("separation", 24)
	add_child(body)
	var left := _stack(body, 10)
	left.custom_minimum_size.x = 294
	left.add_child(Skyline.new())
	_label(left, "Крюк и клинок", 30, Palette.GOLD)
	stats = _label(left, "", 18, Palette.QUIET)
	_spacer(left)
	Palette.accent(_button(left, "Продолжить", hud.close_menu))
	var quick := _row(left)
	_button(quick, "Карта", _visit.bind("map"))
	_button(quick, "Герой", _visit.bind("hero"))
	_button(left, "История реплик", _visit.bind("log"))
	room = _button(left, "Игра вдвоём", _visit.bind("coop"))
	var right := _stack(body, 16)
	right.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	var nav := _row(right)
	for i in SECTIONS.size():
		var tab := _button(nav, SECTIONS[i], select.bind(i))
		tab.add_theme_font_size_override("font_size", 19)
		tab.toggle_mode = true
		tabs.append(tab)
	scroll = ScrollContainer.new()
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	right.add_child(scroll)
	for i in SECTIONS.size():
		var box := _stack(scroll, 11)
		box.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		box.size_flags_vertical = Control.SIZE_EXPAND_FILL
		pages.append(box)
	_build_story(pages[0])
	_build_flights(pages[1])
	_build_beacons(pages[2])
	_build_settings(pages[3])
	_build_help(pages[4])
	_build_confirmation()
	visible = false

func _stack(parent: Node, gap: int) -> VBoxContainer:
	var v := VBoxContainer.new()
	v.add_theme_constant_override("separation", gap)
	parent.add_child(v)
	return v

func _row(parent: Node) -> HBoxContainer:
	var h := HBoxContainer.new()
	h.add_theme_constant_override("separation", 8)
	parent.add_child(h)
	return h

func _spacer(parent: Node) -> void:
	var spacer := Control.new()
	spacer.size_flags_vertical = Control.SIZE_EXPAND_FILL
	spacer.mouse_filter = Control.MOUSE_FILTER_IGNORE
	parent.add_child(spacer)

func _label(parent: Node, text: String, fs := 20, color := Palette.PAPER, wrap := false) -> Label:
	var label := Label.new()
	label.text = text
	label.add_theme_font_size_override("font_size", fs)
	label.add_theme_color_override("font_color", color)
	if wrap: label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	parent.add_child(label)
	return label

func _button(parent: Node, text: String, action: Callable) -> Button:
	var b := Button.new()
	b.text = text
	b.custom_minimum_size.y = 54
	b.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	b.pressed.connect(action)
	parent.add_child(b)
	return b

func _visit(where: String) -> void:
	hud.close_menu()
	match where:
		"map": hud.open_map()
		"log": main.cine.open_log()
		_: hud.open_panel(where)

func _build_story(v: VBoxContainer) -> void:
	progress = _label(v, "", 18, Palette.MINT)
	story = _label(v, "", 32, Palette.GOLD, true)
	goal = _label(v, "", 24, Palette.PAPER, true)
	prize = _label(v, "", 19, Palette.QUIET, true)
	_spacer(v)
	defer = _button(v, "Отложить задание", ask.bind("defer"))
	erase = _button(v, "Новая игра", ask.bind("reset"))
	erase.add_theme_color_override("font_color", Palette.CORAL)

func _build_flights(v: VBoxContainer) -> void:
	_label(v, "Маршруты Стрижей", 28, Palette.GOLD)
	flight_note = _label(v, "", 18, Palette.QUIET, true)
	for course in Trials.ROUTES:
		var row := _row(v)
		var text := _stack(row, 3)
		text.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		_label(text, "%s   ·   %d колец" % [course.name, course.points.size()], 21)
		_label(text, "Золото  %d с     Серебро  %d с" % [course.gold, course.silver], 17, Palette.QUIET)
		records.append(_label(text, "", 18, Palette.MINT))
		var b := _button(row, "Выбрать", func():
			if main.begin_trial(course): hud.close_menu())
		b.custom_minimum_size.x = 144
		b.size_flags_horizontal = Control.SIZE_SHRINK_END
		b.size_flags_vertical = Control.SIZE_SHRINK_CENTER
		launch.append(b)
	cancel_flight = _button(v, "Завершить попытку", func():
		main.end_trial()
		hud.close_menu())

func _build_beacons(v: VBoxContainer) -> void:
	signal_total = _label(v, "", 26, Palette.GOLD)
	signal_note = _label(v, "", 18, Palette.PAPER, true)
	for i in 3:
		var row := _row(v)
		for j in 2:
			var beacon: Dictionary = G.W.signals[2*i+j]
			var b := _button(row, "", func():
				main.nav.route(beacon)
				hud.close_menu())
			b.custom_minimum_size.y = 71
			b.add_theme_font_size_override("font_size", 18)
			signal_buttons.append(b)
	_label(v, "Долетай до кристалла наверху. Каждый маяк даёт 3 осколка и 45 опыта. За все шесть получишь очко навыка.", 17, Palette.QUIET, true)
	return_btn = _button(v, "Вернуться во двор ордена", func():
		main.nav.go_home()
		hud.close_menu())

func _beacons_text() -> void:
	var nav: RefCounted = main.nav
	var ready: bool = nav.at_station()
	signal_total.text = "Маяки дальних земель   ·   %d / 6" % nav.count
	if main.trials.active(): signal_note.text = "Закончи полёт на время, чтобы выбрать маяк."
	elif ready: signal_note.text = "Выбери маяк. Если он далеко, повозка бесплатно довезёт до ближайшей к нему станции."
	else: signal_note.text = "Выбери маяк, чтобы поставить метку. Из безопасных мест и от зажжённых маяков доступны поездки."
	for i in signal_buttons.size():
		var beacon: Dictionary = G.W.signals[i]
		var meters := roundi(main.player.px().distance_to(Vector2(beacon.x,beacon.y))*G.S)
		var b := signal_buttons[i]
		var lit: bool = nav.lit(beacon)
		b.text = "%s\n%s   ·   %d м" % [beacon.name,"Зажжён" if lit else "Найти",meters]
		b.add_theme_color_override("font_color",Palette.MINT if lit else Palette.PAPER)
		b.disabled = main.trials.active()
	return_btn.disabled = not ready or main.player.px().distance_to(Vector2(G.W.start.x,G.W.start.y)) < 120

func _settings_row(v: VBoxContainer, key: String, callback: Callable, step: float, reset_text := "Авто") -> void:
	var row := _row(v)
	var label := _label(row, "", 20)
	label.custom_minimum_size.x = 272
	label.name = key
	for delta: float in [-step, step, 0.0]:
		var caption := reset_text if delta == 0.0 else ("−" if delta < 0 else "+")
		var b := _button(row, caption, func():
			callback.call(delta)
			refresh())
		b.custom_minimum_size.y = 50

func _build_settings(v: VBoxContainer) -> void:
	_label(v, "", 18, Palette.MINT).name = "Q"
	var profiles := _row(v)
	profiles.name = "Profiles"
	for i in 3:
		var button := _button(profiles, ["Низкое", "Среднее", "Высокое"][i], func():
			main.set_quality(i)
			refresh())
		button.toggle_mode = true
	_settings_row(v, "Resolution", func(d): main.adjust_resolution(int(d)), 5)
	_settings_row(v, "Range", func(d): main.adjust_distance(int(d)), 10)
	_settings_row(v, "Sens", func(d):
		G.settings.sens = 1.0 if d == 0 else clampf(G.settings.sens + d, 0.4, 2.6), .2, "Сброс")
	_settings_row(v, "Volume", func(d):
		if G.settings.volume > 0: last_volume = G.settings.volume
		G.settings.volume = (0 if G.settings.volume else last_volume) if d == 0 else clampi(G.settings.volume + int(d), 0, 100)
		main.sfx.set_level(G.settings.volume * .01)
		main.sound("pickup"), 10, "Выкл")
	var row := _row(v)
	for key in ["motion", "fps"]:
		var b := _button(row, "", func():
			G.settings[key] = not G.settings[key]
			if key == "motion": main.world.jet_material.set_shader_parameter("motion",1.0 if G.settings.motion else 0.0)
			refresh())
		b.name = key
		b.toggle_mode = true
	_label(v, "Эффекты камеры включают тряску при ударах и широкий угол в полёте.", 16, Palette.QUIET, true)

func _build_help(v: VBoxContainer) -> void:
	for pair in [
		["Взлёт и крюк", "Наведи прицел на край крыши и удерживай крюк. Отпусти его на скорости, чтобы перелететь улицу. У стены удерживай прыжок для подъёма."],
		["Крылья", "Удерживай прыжок, когда падаешь. Направляй планер джойстиком. Прыжок с круглой паровой площадки подбросит над крышами."],
		["Бой с Колоссом", "Бей по ногам, пока Колосс не опустится на колено. Зацепись за светящееся ядро на загривке и ударь в полёте. Пар помогает уйти от топота."],
		["В дороге", "У насоса наполни баллоны, в сумке найди повязки и капсулы с паром. Чтобы перечитать реплику, коснись субтитра."],
		["Клавиатура", "WASD — движение, Shift — бег, мышь с зажатой левой кнопкой — обзор. Пробел — прыжок, J — удар, K — крюк, L — пар, E — действие, Q — оружие. M — карта, H — герой, I — сумка, Esc — назад."]]:
		_label(v, pair[0], 21, Palette.GOLD)
		_label(v, pair[1], 18, Palette.PAPER, true)

func _build_confirmation() -> void:
	modal = _stack(self, 24)
	_spacer(modal)
	warning = _label(modal, "", 32, Palette.GOLD)
	warning.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	explain = _label(modal, "", 23, Palette.PAPER, true)
	explain.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	var row := _row(modal)
	_button(row, "Отмена", dismiss)
	accept = _button(row, "", _confirmed)
	Palette.accent(accept, Palette.CORAL)
	_spacer(modal)
	modal.hide()

func ask(kind: String) -> void:
	if main.coop.room.socket != null or main.trials.active(): return
	confirm = kind
	var reset := kind == "reset"
	warning.text = "Начать новую игру?" if reset else "Отложить задание?"
	explain.text = ("Будут удалены сюжетный прогресс, снаряжение, рекорды и резервная копия.\nНастройки останутся. Отменить сброс будет нельзя."
		if reset else "Метка вернётся на карту. При следующей встрече\nэто задание начнётся с первого этапа.")
	accept.text = "Стереть прогресс" if reset else "Отложить"
	body.hide()
	modal.show()

func dismiss() -> void:
	confirm = ""
	modal.hide()
	body.show()
	refresh()

func _confirmed() -> void:
	if confirm.is_empty(): return
	if main.coop.room.socket != null or main.trials.active():
		dismiss()
		return
	if confirm == "reset":
		accept.disabled = true
		if G.reset_save():
			main.started = false
			get_tree().reload_current_scene()
		else:
			accept.disabled = false
			explain.text = "Сохранение не удалось удалить. Прогресс остался в игре."
	else:
		main.missions.abandon()
		dismiss()
		hud.close_menu()

func select(i: int) -> void:
	page = i
	for j in tabs.size():
		pages[j].visible = i == j
		tabs[j].set_pressed_no_signal(i == j)
	scroll.scroll_vertical = 0

func refresh() -> void:
	var m = main.missions
	var online: bool = main.coop.room.socket != null
	var active: bool = main.trials.active()
	stats.text = "Уровень %d   ·   %d оск.   ·   %s" % [G.hero.level, G.stats.shards, G.clock_str()]
	progress.text = "ЗАВЕРШЕНО ЗАДАНИЙ     %d / %d" % [m.st.done.size(), m.MISSIONS.size()]
	var quest = m.current()
	if main.coop.guest:
		story.text = "В гостях"
		goal.text = "Твоё задание продолжится после выхода из комнаты."
	elif quest != null:
		story.text = quest.title
		goal.text = quest.text
		progress.text += "     ·     ЭТАП  %d / %d" % [m.st.step + 1, m.mission().steps.size()]
	else:
		story.text = "Свободный полёт"
		goal.text = "На карте отмечены доступные задания. Подойди к метке, чтобы начать." if m.available() else "Все задания пройдены. Исследуй дальние земли и улучшай время полётов."
	prize.text = ""
	if quest != null and not main.coop.guest:
		var reward: String = m.mission().get("reward", {}).get("text", "")
		prize.text = "Награда   ·   %d опыта" % Gear.XP.quest + ("   ·   " + reward if not reward.is_empty() else "")
	defer.visible = quest != null and not online and not active
	erase.disabled = online or active
	room.disabled = active
	_update_flights()
	_beacons_text()
	_settings_text(online)

func _update_flights() -> void:
	var locked: String = main.trial_lock()
	var active: bool = main.trials.active()
	cancel_flight.visible = active
	flight_note.text = locked if not locked.is_empty() else "Цепляйся крюком за кольца. Время пойдёт с первого кольца. За каждую новую медаль получишь 2 осколка и 20 опыта."
	for i in Trials.ROUTES.size():
		var course: Dictionary = Trials.ROUTES[i]
		var best := Trials.best_time(course, G.flags)
		records[i].text = "Пока без рекорда" if best <= 0 else "%s    %.2f с" % [Trials.MEDALS[Trials.medal(course, best)], best]
		var chosen: bool = active and course.id == main.trials.route.id
		launch[i].text = "Сначала" if chosen else "Выбрать"
		launch[i].disabled = not locked.is_empty()

func _settings_text(online: bool) -> void:
	find_child("Q", true, false).text = "Профиль меняется вне комнаты" if online else "Качество графики"
	var profiles := find_child("Profiles", true, false)
	for i in 3:
		var b := profiles.get_child(i) as Button
		b.disabled = online
		b.set_pressed_no_signal(i == int(G.settings.quality))
		b.add_theme_color_override("font_disabled_color", Palette.GOLD if b.button_pressed else Palette.QUIET)
	find_child("Resolution", true, false).text = "3D  ·  %d%%%s" % [main.render_percent, "  Авто" if int(G.settings.resolution) == 0 else ""]
	find_child("Range", true, false).text = "Дальность  ·  %d м" % G.view_range()
	for key in ["Resolution", "Range"]:
		var auto: Button = find_child(key, true, false).get_parent().get_child(3)
		auto.add_theme_color_override("font_color", Palette.GOLD if int(G.settings.resolution if key == "Resolution" else G.settings.distance) == 0 else Palette.PAPER)
	find_child("Sens", true, false).text = "Скорость обзора  ·  %.1f" % G.settings.sens
	var volume := find_child("Volume", true, false)
	volume.text = "Громкость  ·  %d%%" % G.settings.volume
	volume.get_parent().get_child(3).text = "Выкл" if G.settings.volume else "Вкл"
	for key in ["motion", "fps"]:
		var toggle := find_child(key, true, false) as Button
		toggle.set_pressed_no_signal(G.settings[key])
		toggle.text = ("Эффекты камеры" if key == "motion" else "Счётчик FPS") + ("  ·  вкл" if G.settings[key] else "  ·  выкл")
