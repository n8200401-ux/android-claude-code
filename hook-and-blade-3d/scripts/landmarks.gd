extends RefCounted
## Отличительные силуэты новых земель. Сетки идут в тот же чанк, что и дома.
const Kit = preload("res://scripts/meshkit.gd")
const UP := Vector3.UP
const BRASS := Color("#e2a94e")
const TEAL := Color("#187277")
const IRON := Color("#243644")
const JADE := Color("#5fe6ce")
const BONE := Color("#e6d6b3")
const WOOD := Color("#714230")
const RED := Color("#a9392b")
const ROOF := Color("#214553")

static func build(world: Node, k: Kit, s: Dictionary, p: Vector3, r: float, h: float) -> void:
	# Игровые поверхности собираются и при загрузке запечённой геометрии.
	match s.kind:
		"arch":
			world._box_shape(p + UP*(h*.5), Vector3(2*r,h,3.9))
			world._box_shape(p + UP*(h-.45), Vector3(14.16,.9,4.0), world.roofs)
		"signal", "mast":
			world._cyl_shape(s.x,s.y,s.r*(.75 if s.kind == "signal" else .3),s.h-12)
			world._cyl_shape(s.x,s.y,s.r,s.h,s.h-12)
		"pavilion":
			world._cyl_shape(s.x,s.y,s.r*.79,s.h-12)
			world._cyl_shape(s.x,s.y,s.r*.72,s.h,s.h-12)
		"snowpine", "blossom": world._cyl_shape(s.x,s.y,s.r,s.h*.7)
		"basalt": world._cyl_shape(s.x,s.y,s.r*.87,s.h)
		"orrery": world._cyl_shape(s.x,s.y,s.r*.94,s.h)
	if k.dry: return
	match s.kind:
		"signal": _signal(k,p,r,h)
		"mast": _mast(k,p,r,h)
		"pavilion": _pavilion(k,p,r,h)
		"arch": _arch(k,p,h)
		"orrery": _orrery(k,p,r,h)
		"basalt": _basalt(k,p,r,h)
		"blossom": _blossom(k,p,h)
		"snowpine": _snowpine(k,p,h)
	k.mid = Kit.PLAIN

static func _radial(angle: float) -> Vector3:
	return Vector3(cos(angle), 0, sin(angle))

static func hoop(k: Kit, p: Vector3, a: Vector3, b: Vector3, r: float, tint: Color, n := 24) -> void:
	var prev := p + a
	for i in range(1, n+1):
		var v := TAU * i / n
		var next := p + a * cos(v) + b * sin(v)
		k.rod(prev, next, r, tint, 5)
		prev = next

static func _signal(k: Kit, p: Vector3, r: float, h: float) -> void:
	var crown := p + UP * h
	k.mid = Kit.STONE
	k.cyl(p,r*.84,r*.63,h-.65,BONE,12)
	k.cyl(p,r,r*.83,h*.12,IRON,12)
	k.mid = Kit.METAL
	for i in 6:
		var d := _radial(TAU*i/6)
		var start := p + UP*.5 + d*r*.89
		var end := crown - UP*.78 + d*r*.7
		k.rod(start, end, .32, TEAL, 6, .18)
		if k.detail > 0:
			for j in range(1,5):
				var w := start.lerp(end,j*.18) - d*.18
				k.box(w, Vector3(.54,1.55,.5), IRON, -TAU*i/6, true)
	for t in [.14,.56,.86]:
		k.cyl(p + UP*h*t, r*(.97-.17*t),r*(.9-.17*t),.55,TEAL,12)
		k.cyl(p + UP*(h*t+.47), r*(.93-.17*t),r*(.93-.17*t),.13,BRASS,12)
	k.cyl(crown-UP*2.6,r*.64,r,1.92,TEAL,12)
	k.cyl(crown-UP*.79,r*1.04,r*1.04,.8,BRASS,12,false,IRON)
	for i in 8:
		var d := _radial(PI * .25 * i)
		k.rod(crown + d*.7,crown + d*(r-.25),.08,BRASS,4)
		if i%2 == 0:
			k.cyl(crown + d*(r-.28),.18,.13,.94,BRASS,6)
			k.blob(crown + d*(r-.28)+UP,Vector3.ONE*.23,JADE,0,.04,true)
	k.cyl(crown,.95,.6,.57,TEAL,8,false,BRASS)
	# Латунная оправа и кристалл достаточно узкие, чтобы приземлиться рядом.
	var center := crown + UP*2.3
	hoop(k,center,UP*1.64,Vector3.RIGHT*1.64,.105,BRASS,16)
	hoop(k,center,UP*1.64,Vector3.BACK*1.64,.105,BRASS,16)
	k.cyl(center-UP*1.38,.02,.61,1.42,JADE,6,true)
	k.cyl(center,.61,0,1.38,JADE,6,true)

static func _mast(k: Kit, p: Vector3, r: float, h: float) -> void:
	k.mid = Kit.WOOD
	k.cyl(p,.32*r,.21*r,h,WOOD,8)
	k.cyl(p+UP*(h-.79),r*.87,r,.8,IRON,10,false,BRASS)
	for side: int in [-1,1]:
		var d := Vector3(side,0,0)
		var root := p + UP*h*.78 + Vector3.BACK*.3
		k.rod(root, root+d*4.8, .12, WOOD, 6)
		k.rod(root+d*4.8,p+UP*(h-.52),.065,IRON,4)
		k.rod(root+UP*1.7,root+d*1.9+UP*(h*.22-.65),.16,WOOD,5)
		# Выпуклые полотнища от реи к нижней стяжке.
		k.mid = Kit.CANVAS
		var last_a := root+d*.6
		var last_b := root+d*4.68
		for j in range(1,7):
			var t := j/6.0
			var a := root+d*.6-UP*(t*h*.56)+Vector3.BACK*(sin(t*PI)*1.12)
			var b := a+d*lerpf(4.08,.1,t)
			k.sheet(last_a, last_b, b, a, BONE if j not in [1,5] else RED)
			last_a = a
			last_b = b
		k.mid = Kit.WOOD

static func _pavilion(k: Kit, p: Vector3, r: float, h: float) -> void:
	k.mid = Kit.STONE
	k.cyl(p,r*.9,r*.79,1.3,IRON,8)
	var story := (h - 1.28) / 3.0
	for floor_id in 3:
		var v := p + UP*(1.28 + story*floor_id)
		var w := r*(.79-.07*floor_id)
		k.mid = Kit.PLASTER
		k.cyl(v,w,w,story,BONE,8,false,ROOF)
		k.mid = Kit.WOOD
		for j in 8:
			var d := _radial(j * PI / 4.0)
			var post := v + d*w
			k.rod(post,post+UP*(story-.2),.16,RED,5)
			var angle := (j + .5)*PI/4
			var wnd := v+_radial(angle)*(w*.925) + UP*.6
			k.box(wnd,Vector3(.16,story*.4,w*.42),IRON,-angle)
			k.box(wnd+_radial(angle)*.1+UP*.1,Vector3(.09,story*.35,w*.31),BRASS,-angle,true)
		k.mid = Kit.TILE
		var edge := v+UP*(story*.62)
		k.cyl(edge,w*1.43,w*1.48,.27,RED,8)
		k.cyl(edge+UP*.25,w*1.49,w*.92,story*.38-.25,ROOF,8,false,TEAL)
		for side in 8:
			var d := _radial(side * PI / 4)
			var tip := edge + d*w*1.51 + UP*.52
			k.rod(tip,v+UP*story+d*w*.85,.1,BRASS,4)
			if side%2 == 0:
				k.rod(tip,tip-UP*.97,.04,IRON,4)
				k.blob(tip-UP,Vector3(.3,.44,.3),RED,0,.03,true)
	k.cyl(p+UP*h,r*.71,r*.71,.05,TEAL,8)

static func _arch(k: Kit, p: Vector3, h: float) -> void:
	k.mid = Kit.STONE
	k.box(p,Vector3(2.65,h,3.9),BONE)
	k.box(p,Vector3(3.65,1.45,4.2),IRON)
	k.box(p+UP*(h-.9),Vector3(14.16,.9,4.0),IRON,0,false,BONE)
	k.box(p+UP*(h-7.2),Vector3(3.2,.51,4.2),BRASS)
	for side: int in [-1,1]:
		var offset := Vector3(side * 7.08,h-6.8,0)
		var prev := p+offset-Vector3.RIGHT*side*5.96
		for i in range(1,9):
			var a := i*PI/16
			var next := p + offset + Vector3(-side*5.96*cos(a),5.61*sin(a),0)
			k.beam(prev,next,1.2,3.74, BONE if i % 2 else Color("#c8ac88"), Vector3.BACK)
			prev = next
	if k.detail > 0:
		for side in [-1,1]:
			var a := p + Vector3(0,h,side*1.85)
			k.box(a, Vector3(14.15,.18,.27),TEAL)
			k.cyl(a,.14,.085,1.17,IRON,5)
			k.blob(a+UP*1.2,Vector3.ONE*.22,BRASS,0,.01,true)

static func _orrery(k: Kit, p: Vector3, r: float, h: float) -> void:
	k.mid = Kit.STONE
	k.cyl(p,r,r*.92,h-1.0,BONE,12)
	for i in 12:
		var d := _radial(i*TAU/12)
		k.rod(p+d*r,p+d*r*.92+UP*(h-.8),.24,IRON,6)
	k.mid = Kit.METAL
	k.cyl(p+UP*(h-1.0),r*1.08,r*1.08,1.0,TEAL,12,false,BRASS)
	var center := p + UP*(h+4.6)
	hoop(k,center,Vector3.RIGHT*r,UP*5.25,.17,IRON)
	hoop(k,center,Vector3.BACK*4.1,Vector3(2.5,3.5,0),.14,BRASS)
	hoop(k,center,Vector3.RIGHT*3.45,Vector3(0,1.1,3.45),.12,BRASS)
	k.blob(center,Vector3.ONE*1.6,BRASS,0,.02,true,null,1)
	k.blob(center+Vector3(0,1.1,3.45),Vector3.ONE*.52,JADE,0,.02,true)

static func _basalt(k: Kit, p: Vector3, r: float, h: float) -> void:
	var ice := p.z < 287
	var base := Color("#535f76") if ice else Color("#9d5740")
	var cap := Color("#dceff6") if ice else Color("#e3a76a")
	k.mid = Kit.ROCK
	k.cyl(p,r*1.1,r*.84,h*.91,base,7)
	k.cyl(p+UP*h*.905,r*.9,r*.92,h*.095,cap,7)
	for i in 3:
		var a := p + _radial(i*TAU/3+p.x)*r*.78
		k.cyl(a, r*.43, r*.24, h*(.25+i*.21), base.lightened(i*.06), 5, false,cap)

static func _blossom(k: Kit, p: Vector3, h: float) -> void:
	var branch := p + UP*h*.49
	k.mid = Kit.BARK
	k.rod(p,branch,.52,WOOD,6,.33)
	for i in 5:
		var d := _radial(i*2.4+p.x)
		var tip := p+UP*h*(.64+i*.059) + d*h*.19
		var bend := branch.lerp(tip, .48) - UP * (.04 * h)
		k.rod(branch,bend,.21,WOOD,5,.13)
		k.rod(bend,tip,.14,WOOD,5,.07)
		k.mid = Kit.LEAF
		var petal := Color("#af4775").lerp(Color("#f7a7b6"),i*.23)
		k.blob(tip, Vector3(.19,.14,.195)*h, petal, p.z+i,.22,false,petal.darkened(.24),1)
		if k.detail > 0: k.blob(tip+UP*h*.06+d*.37,Vector3(.135,.1,.13)*h,petal.lightened(.16),p.x+i,.24,false,null,1)
		if k.detail == 2:
			for j in 3:
				var fringe := tip + _radial(j*TAU/3.0+p.z*.45)*h*.151
				k.blob(fringe,Vector3(.081,.07,.085)*h,petal.lightened(.06*j),p.x+j*2,.19,false,null,1)
		k.mid = Kit.BARK

static func _snowpine(k: Kit, p: Vector3, h: float) -> void:
	k.mid = Kit.BARK
	k.cyl(p,.37,.21,h*.84,WOOD,6)
	k.mid = Kit.LEAF
	for i in 4:
		var root := p+UP*h*(.23+i*.152)
		var w := h*(.19-i*.029)
		k.cyl(root,w,0,h*.33,Color("#254b59"),7)
		k.cyl(root+UP*h*.044,w*.92,0,h*.29,Color("#cbdfeb"),7)

static func current(k: Kit, p: Vector3) -> void:
	if k.dry: return
	k.mid = Kit.METAL
	k.cyl(p,3.02,2.94,.18,IRON,16,false,TEAL)
	k.cyl(p+UP*.17,2.47,2.47,.06,IRON,16)
	for i in 8:
		var d := _radial(i*TAU/8)
		var next := _radial((i+.72)*TAU/8)
		k.rod(p+UP*.24+d*.68, p+UP*.24+next*2.26,.15,BRASS,4,.29)
		k.cyl(p+d*2.75+UP*.18,.17,.17,.16,JADE,6,true)
	k.cyl(p+UP*.19,.66,.53,.22,BRASS,10,false,JADE)
	k.mid = Kit.PLAIN
