extends Control
## Небольшая панорама Подола. Координаты относительны к полосе 300 × 122.
const FAR := Color("#51647a")
const WALL := Color("#2c4059")
const ROOF := Color("#14283c")
const FRONT := Color("#0b1b2b")
const SUN := Color("#ffda8d")

func _ready() -> void:
	mouse_filter = MOUSE_FILTER_IGNORE
	custom_minimum_size.y = 122
	clip_contents = true

func _house(x: float, y: float, w: float, h: float, c: Color, lit := false) -> void:
	draw_rect(Rect2(x, y, w, 124 - y), c)
	draw_colored_polygon(PackedVector2Array([Vector2(x - 3, y + 1), Vector2(x + .38 * w, y - h),
		Vector2(x + .68 * w, y - h), Vector2(x + w + 3, y + 1)]), c)
	if lit:
		for i in 2:
			draw_rect(Rect2(x + 6 + i * 6, y + 5, 2, 4), SUN)

func _draw() -> void:
	draw_set_transform(Vector2.ZERO, 0.0, size / Vector2(300, 122))
	for i in 41:
		var col := Color("#274864").lerp(Color("#ed9b78"), pow(i / 40.0, .87))
		draw_rect(Rect2(0, i * 3, 301, 3.25), col)
	draw_circle(Vector2(192, 61), 35, Color(SUN, .16), true, -1, true)
	draw_circle(Vector2(192, 61), 26, SUN, true, -1, true)
	for p in [[0, 36, 73], [119, 49, 62], [142, 45, 19], [208, 62, 94], [81, 19, 16]]:
		draw_rect(Rect2(p[0], p[1], p[2], 1.8), Color(1, .87, .71, .48))
	for i in 16: _house(i * 21, 81 + 7 * sin(i * 1.65), 22, 11, FAR)
	draw_rect(Rect2(0, 78, 302, 51), WALL)
	for i in 32: draw_rect(Rect2(i * 10, 73, 6, 6), WALL)
	for x in [42, 237]:
		var y := 42 if x == 42 else 54
		draw_rect(Rect2(x, y, 22, 51), WALL)
		draw_rect(Rect2(x - 3, y, 28, 8), WALL)
		for i in 4: draw_rect(Rect2(x - 2 + i * 7, y - 4, 5, 6), WALL)
		draw_line(Vector2(x + 10, y), Vector2(x + 10, y - 24), WALL, 2)
		draw_colored_polygon(PackedVector2Array([Vector2(x + 10, y - 24), Vector2(x + 31, y - 20), Vector2(x + 10, y - 15)]), Color("#fc936e"))
		for i in 2: draw_rect(Rect2(x + 5 + i * 9, y + 13, 3, 7), ROOF)
	for i in 7: _house(i * 47 - 9, 95 + 9 * sin(i * 1.6), 46, 20, ROOF, i % 2 == 1)
	_house(-12, 93, 54, 23, FRONT)
	_house(23, 111, 63, 24, FRONT)
	_house(191, 115, 70, 20, FRONT)
	_house(252, 92, 64, 28, FRONT, true)
	draw_rect(Rect2(0, 116, 300, 9), FRONT)
	for p in [Vector2(140, 28), Vector2(126, 24), Vector2(157, 34)]:
		draw_polyline(PackedVector2Array([p + Vector2(-5, -3), p, p + Vector2(5, -2)]), FRONT, 1.5, true)
