extends Node3D
## Складные крылья. Лонжероны поворачиваются у ранца, внешние секции —
## вокруг шарниров в середине крыла. Ткань натянута между нервюрами.
const Kit = preload("res://scripts/meshkit.gd")
const BRASS := Color("#ecb465")
const SPAR := Color("#2c3546")
const CLOTH := Color("#167d81")
const LIGHT := Color("#f7e6be")
const TRIM := Color("#d75036")
const JOINT := 1.18
var arms: Array[Node3D] = []
var tips: Array[Node3D] = []
var spread := 0.0
var age := 0.0

func setup(material: Material) -> void:
	position = Vector3(0,.47,.214)
	for side: float in [-1.0,1.0]:
		var arm := Node3D.new()
		var tip := Node3D.new()
		arm.position.x = side*.145
		add_child(arm)
		arm.add_child(tip)
		tip.position = Vector3(JOINT*side,.25,.19)
		arms.append(arm)
		tips.append(tip)
		_panel(arm, material, side, false)
		_panel(tip, material, side, true)
	hide()

func _panel(parent: Node3D, material: Material, side: float, outer: bool) -> void:
	var k := Kit.new(int(G.settings.quality))
	var ribs := 5 if outer else 4
	var width := 1.34 if outer else JOINT
	var previous := Vector3.ZERO
	var last: Array[Vector3] = []
	for i in ribs+1:
		var u := float(i)/ribs
		var start := Vector3(side*u*width, -.12*u*u if outer else .25*u, .66*u*u if outer else .19*u)
		var chord := lerpf(1.03,.16,pow(u,1.85)) if outer else lerpf(.64,1.03,u)
		var end := start + Vector3(side*(.26 if outer and i < ribs else .08),-.19*chord,chord)
		var row: Array[Vector3] = []
		for j in 5:
			var v := float(j)*.25
			# Профиль слегка выпуклый сверху, узкая кайма на задней кромке.
			var point := start.lerp(end,v)+Vector3.UP*(sin(v*PI)*chord*.135)
			row.append(point)
			if i > 0 and j > 0:
				var dye := LIGHT if j == 1 else (CLOTH if j < 4 else SPAR)
				if outer and i == 4: dye = TRIM
				if outer and i == 5: dye = BRASS
				if not outer and i == 1: dye = SPAR
				k.sheet(last[j-1], row[j-1], point, last[j], dye)
		if i > 0:
			k.rod(previous, start, .029, SPAR, 6)
			k.rod(previous+Vector3.UP*.02, start+Vector3.UP*.02, .012, BRASS, 5)
			# Перья на задней кромке чередуются по длине.
			var tail := end + Vector3(side*.095,-.09,.22 if i%2 else .33)
			var root := last[4].lerp(end,.16)
			k.sheet(root,end,tail,root.lerp(tail,.75)+Vector3.BACK*.07,TRIM if i%3==0 else CLOTH)
		for j in 4: k.rod(row[j], row[j+1], .011, BRASS, 4)
		previous = start
		last = row
	if not outer:
		k.cyl(previous-Vector3.UP*.05,.075,.075,.1,BRASS,8,false,SPAR)
		k.rod(Vector3(0,-.31,0),previous,.019,SPAR,6)
		k.rod(Vector3(0,-.31,0),previous*.67,.038,BRASS,6)
	var instance := MeshInstance3D.new()
	instance.mesh = k.build(material,material)
	instance.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(instance)

func tick(dt: float, flying: bool, turn: float) -> void:
	spread = move_toward(spread, 1.0 if flying else 0.0, dt*(4.5 if flying else 7.5))
	visible = spread > 0.0
	if not visible: return
	age += dt
	rotation.x = .23 + sin(age*4.0)*.026
	rotation.z = lerpf(rotation.z, clampf(turn*.11,-.43,.43), minf(1.0,dt*7))
	for i in 2:
		var side := -1.0 if i == 0 else 1.0
		var fold := 1.0 - smoothstep(0.0, .8, spread)
		arms[i].rotation = Vector3(0, -side*fold*1.31, side*(-fold*.75 + sin(age*4.2)*.034))
		tips[i].rotation.y = side*(1.0-smoothstep(.22,1.0,spread))*2.83
		tips[i].rotation.z = side*(.04 + sin(age*4.2-.7)*.055 + .3*fold)
