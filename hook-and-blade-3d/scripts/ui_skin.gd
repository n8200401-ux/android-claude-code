extends RefCounted
## Общая палитра меню, мастерских, журнала и сюжетных развилок.
const INK := Color("#101f30")
const BLACK := Color("#0a1522")
const GOLD := Color("#ffcf83")
const MINT := Color("#96efd4")
const PAPER := Color("#f6f3e9")
const QUIET := Color("#aec4d5")
const LINE := Color("#365066")
const CORAL := Color("#ff9d84")

static var _theme: Theme

static func box(fill: Color, edge := Color.TRANSPARENT, radius := 10, pad := 0) -> StyleBoxFlat:
	var style := StyleBoxFlat.new()
	style.bg_color = fill
	style.set_corner_radius_all(radius)
	if edge.a > 0.0:
		style.set_border_width_all(1)
		style.border_color = edge
	style.set_content_margin_all(pad)
	return style

static func frame(pad := 20) -> StyleBoxFlat:
	var style := box(INK, LINE, 17, pad)
	style.shadow_color = Color(0.01, 0.035, 0.07, .46)
	style.shadow_size = 20
	style.shadow_offset = Vector2(0, 7)
	return style

static func theme() -> Theme:
	if _theme: return _theme
	_theme = Theme.new()
	_theme.default_font_size = 20
	_theme.set_color("font_color", "Label", PAPER)
	for k in ["normal", "hover", "pressed", "hover_pressed", "disabled", "focus"]:
		var fill := Color("#1d3549")
		var edge := LINE
		var text := PAPER
		match k:
			"hover":
				fill = Color("#294a60")
				edge = Color("#538199")
			"pressed", "hover_pressed":
				fill = Color("#365567")
				edge = GOLD
				text = GOLD
			"disabled":
				fill = Color("#172b3d")
				edge = Color("#24384b")
				text = Color("#7994a8")
			"focus":
				fill = Color.TRANSPARENT
				edge = Color("#80c4cd")
		var style := box(fill, edge, 9, 7)
		_theme.set_stylebox(k, "Button", style)
		_theme.set_color("font_color" if k == "normal" else "font_" + k + "_color", "Button", text)
	_theme.set_stylebox("normal", "LineEdit", box(BLACK, LINE, 9, 10))
	_theme.set_stylebox("focus", "LineEdit", box(BLACK, MINT, 9, 10))
	_theme.set_stylebox("scroll", "VScrollBar", box(BLACK, Color.TRANSPARENT, 5, 5))
	for state in ["grabber", "grabber_highlight", "grabber_pressed"]:
		_theme.set_stylebox(state, "VScrollBar", box(LINE if state == "grabber" else MINT, Color.TRANSPARENT, 4, 5))
	return _theme

static func accent(button: Button, ink := GOLD) -> void:
	button.add_theme_stylebox_override("normal", box(ink, ink, 9, 7))
	button.add_theme_stylebox_override("hover", box(ink.lightened(.14), ink, 9, 7))
	button.add_theme_stylebox_override("pressed", box(ink.darkened(.1), ink, 9, 7))
	for state in ["font_color", "font_hover_color", "font_pressed_color", "font_focus_color"]:
		button.add_theme_color_override(state, BLACK)
