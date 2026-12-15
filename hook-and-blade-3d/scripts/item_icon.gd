extends RefCounted
## Пиктограммы в сетке 64×64. Один и тот же рисунок для ячейки и карточки.
static func draw(c: CanvasItem, id: String, at: Vector2, scale: float, ink: Color) -> void:
	var trim: Color = Color("#c78348")
	var dark: Color = Color("#172939")
	c.draw_set_transform(at,0,Vector2.ONE * scale)
	match id:
		"bag":
			c.draw_arc(Vector2(0,-13),11,PI,TAU,16,ink,4,true)
			c.draw_rect(Rect2(-21,-14,42,40),ink,true)
			c.draw_rect(Rect2(-17,-10,34,32),dark,true)
			c.draw_rect(Rect2(-17,-3,34,4),ink)
			c.draw_rect(Rect2(-5,-6,10,12),ink)
			for x: int in [-27,22]: c.draw_rect(Rect2(x,3,5,18),ink)
		"seal", "lens":
			c.draw_circle(Vector2.ZERO,23,trim)
			c.draw_circle(Vector2.ZERO,19,dark)
			c.draw_arc(Vector2.ZERO,16,0,TAU,28,ink,2,true)
			if id == "seal":
				c.draw_colored_polygon(PackedVector2Array([Vector2(0,-14),Vector2(8,0),Vector2(0,14),Vector2(-8,0)]),ink)
			else:
				c.draw_circle(Vector2.ZERO,13,ink)
				c.draw_circle(Vector2(-4,-4),4,Color.WHITE)
		"tablet":
			c.draw_set_transform(at,-0.23,Vector2.ONE*scale)
			c.draw_rect(Rect2(-20,-24,40,48),ink)
			c.draw_rect(Rect2(-16,-20,32,40),dark)
			for a: Vector2 in [Vector2(-9,10),Vector2(8,-10),Vector2(9,10)]:
				c.draw_line(a,Vector2(-4,-3),ink,2,true)
				c.draw_circle(a,3,ink)
			c.draw_circle(Vector2(-4,-3),4,Color.WHITE)
		"flask", "bombs":
			c.draw_circle(Vector2(0,7),18,ink)
			c.draw_rect(Rect2(-8,-20,16,20),ink)
			c.draw_rect(Rect2(-11,-24,22,6),trim)
			c.draw_arc(Vector2(0,7),12,0.1,2.6,14,dark,3,true)
			c.draw_circle(Vector2(-6,1),4,Color.WHITE)
		"wrap":
			c.draw_set_transform(at,-0.32,Vector2.ONE*scale)
			c.draw_rect(Rect2(-24,-15,48,30),ink)
			c.draw_rect(Rect2(-4,-11,8,22),dark)
			c.draw_rect(Rect2(-11,-4,22,8),dark)
		_:
			c.draw_set_transform(at,0.68,Vector2.ONE*scale)
			var twins: bool = id in ["knives","blades"]
			for x: int in ([-10,10] if twins else [0]):
				c.draw_line(Vector2(x,25),Vector2(x,-22),trim,6,true)
				match id:
					"hammer": c.draw_rect(Rect2(x-20,-24,40,19),ink)
					"scythe": c.draw_arc(Vector2(x-3,6),28,3.1,5.1,16,ink,6,true)
					"crossbow":
						c.draw_arc(Vector2(x,12),26,3.5,5.94,20,ink,5,true)
						c.draw_line(Vector2(x-26,5),Vector2(x+26,5),ink,2,true)
					"musket","shotgun":
						c.draw_line(Vector2(x,4),Vector2(x,-27),ink,9 if id=="shotgun" else 5,true)
						c.draw_line(Vector2(x,8),Vector2(x-6,26),trim,10,true)
					_:
						var end: float = -10.0 if id=="spear" else 11.0
						var w: float = 5 if twins else 7
						c.draw_colored_polygon(PackedVector2Array([Vector2(x-w,end),Vector2(x-w,-17),Vector2(x,-29),Vector2(x+w,-17),Vector2(x+w,end)]),ink)
						c.draw_line(Vector2(x-9,end),Vector2(x+9,end),trim,4,true)
	c.draw_set_transform(Vector2.ZERO)
