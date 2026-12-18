extends Node3D
## Сеть работает и при открытой карте. Хозяин считает время, ИИ и исход боя.
const Room = preload("res://scripts/room.gd")
const Gear = preload("res://scripts/gear.gd")
const Human = preload("res://scripts/humanoid.gd")
const MODES: Array[String] = ["ground", "hook", "air", "swim", "climb", "dead", "glide"]
const ACTIONS: Array[String] = ["slash", "heavy", "shoot", "spin", "throw", "thrust"]
const EVENTS: Array[String] = ["stomp", "swipe", "scream", "roar"]
const TINT: Color = Color("#5cf7dc")
var main: Node
var room: Room = Room.new()
var guest: bool = false
var partner: Human
var destination: Vector3
var online: bool = false
var _pin: Dictionary = {}
var _nameplate: Label3D
var _line: MeshInstance3D
var _hook: Vector3
var _target_yaw: float
var _mode: String
var _speed: float
var _indoor: bool
var _serial: int = -1
var _saved: Array = []
var _home: Vector3
var _world: Dictionary = {}
var _next: int = 0
var _next_id: int = 1
var _hits: Dictionary = {}
var _budget: float = 40.0

func _ready() -> void:
	room.changed.connect(_changed)
	room.received.connect(_message)

func _exit_tree() -> void:
	room.changed.disconnect(_changed)
	room.leave()
	if G.solo_time >= 0.0: G.clock_t = G.solo_time
	G.solo_time = -1.0

func _changed() -> void:
	if room.connected and partner == null:
		partner = Human.new()
		partner.setup({"hair":"#613e2a","cloth":"#426288","pants":"#dbd7c8","cloak":"#326092"}, true)
		add_child(partner)
		partner.visible = false
		_nameplate = Label3D.new()
		_nameplate.billboard = BaseMaterial3D.BILLBOARD_ENABLED
		_nameplate.position.y = 2.24
		_nameplate.modulate = TINT
		_nameplate.font_size = 42
		_nameplate.outline_size = 9
		partner.add_child(_nameplate)
		_line = MeshInstance3D.new()
		var mesh: CylinderMesh = CylinderMesh.new()
		mesh.radial_segments = 5
		mesh.top_radius = 0.013
		mesh.bottom_radius = 0.013
		mesh.height = 1.0
		_line.mesh = mesh
		var material: StandardMaterial3D = StandardMaterial3D.new()
		material.albedo_color = Color("#474853")
		_line.material_override = material
		_line.visible = false
		add_child(_line)
		_next = 0
		_serial = -1
		_budget = 40.0
		main.toast("Друг подключился", 2.0)
	elif not room.connected and partner != null:
		partner.queue_free()
		_line.queue_free()
		partner = null
		online = false
		_pin.clear()
		_hits.clear()
		if guest: _restore()
	if main.hud.menu_open: main.hud._menu_text()
	if main.hud.panel_open and main.hud.panel_kind == "coop":
		main.hud._fill_panel()
	elif room.socket == null and not room.status.is_empty():
		main.toast(room.status, 3.0)

func _clear_shots() -> void:
	for shot: Dictionary in main.proj.shots: shot.node.queue_free()
	main.proj.shots.clear()

func _visit() -> void:
	main.save()
	guest = true
	_home = main.player.global_position
	G.solo_time = G.clock_t
	_saved = main.colossi
	main.colossi = []
	for c: Node3D in _saved:
		c.visible = false
		c._set_bodies(false)
	_clear_shots()
	if not _indoor and main.player.mode != "dead":
		var spawn: Vector3 = destination
		if _mode == "ground" and absf(spawn.y) < 0.15:
			for dx: float in [1.6,-1.6]:
				var near: Vector3 = destination + Vector3(dx,0.06,0.0)
				if near.x > 1 and near.x < G.W.W * G.S - 1 and main.player.free_at(near) and not G.water_at(near.x/G.S,near.z/G.S):
					spawn = near
					break
		main.player.set_px(spawn.x / G.S, spawn.z / G.S, maxf(0.0, spawn.y / G.S))
		main.cam.snap()

func _restore() -> void:
	guest = false
	G.clock_t = G.solo_time
	G.solo_time = -1.0
	_clear_shots()
	for c: Node3D in main.colossi:
		c._set_bodies(false)
		c.queue_free()
	_world.clear()
	main.colossi = _saved
	_saved = []
	for c: Node3D in main.colossi: c._set_bodies(c.alive and c.state != "dying")
	if main.inside: main.leave_tavern()
	if main.player.mode == "dead": main.respawn()
	main.player.set_px(_home.x / G.S, _home.z / G.S, _home.y / G.S)
	main.cam.snap()
	main.cur_action = null
	main.save()

func _process(dt: float) -> void:
	if room.socket == null: return
	room.poll()
	if not room.connected: return
	_budget = minf(40.0, _budget + dt * 24.0)
	var now: int = Time.get_ticks_msec()
	if now >= _next:
		_next = now + 125
		_send_frame()
		if main.hud.map_open: main.hud.map_view.queue_redraw()
	if online:
		_draw_partner(dt)

func _send_frame() -> void:
	var p: Node3D = main.player
	var m: Human = p.model
	var v: Vector3 = p.global_position
	var h: Vector3 = p.hook_point
	var paused: bool = main.hud.blocked() or main.missions.busy()
	var state: Array = [roundi(v.x*100), roundi(v.y*100), roundi(v.z*100), roundi(p.face_yaw*1000),
		"glide" if p.gliding else p.mode, roundi(Vector2(p.velocity.x,p.velocity.z).length()*100) if not paused else 0,
		roundi(p.hp), m.weapon_id, m.stowed, main.inside, paused, m.attack_serial, m.atk_kind,
		roundi(m.atk_dur*1000), m.atk_side, p.hook_on, roundi(h.x*100), roundi(h.y*100), roundi(h.z*100)]
	var rows: Array = []
	if room.host:
		for c: Node in main.colossi:
			if not c.has_meta("net_id"):
				c.set_meta("net_id", _next_id)
				_next_id += 1
			rows.append([c.get_meta("net_id"), c.kind, roundi(c.x), roundi(c.y), roundi(c.a*1000),
				c.state, roundi(c.st*100), roundi(c.walk*100), c.alive, roundi(c.hp), roundi(c.max_hp),
				roundi(c.stagger), roundi(c.tx), roundi(c.ty), roundi(c.hit_t*100)])
	room.send("frame", [state, roundi(G.clock_t*100), rows])
	if guest and not _hits.is_empty():
		for hit: Array in _hits.values(): room.send("hit", hit)
		_hits.clear()

func _numbers(row: Array, indices: Array) -> bool:
	for i: int in indices:
		if not row[i] is float or not is_finite(row[i]) or absf(row[i]) > 1.0e9: return false
	return true

func _message(kind: String, data: Array) -> void:
	if kind == "frame":
		if data.size() != 3 or not data[0] is Array or not _numbers(data,[1]) or not data[2] is Array or data[2].size() > 96: return
		var p: Array = data[0]
		if p.size() != 19 or not _numbers(p,[0,1,2,3,5,6,11,13,14,16,17,18]): return
		if p[4] not in MODES or p[12] not in ACTIONS or not p[7] is String or Gear.weapon(p[7]).id != p[7]: return
		for i: int in [8,9,10,15]:
			if not p[i] is bool: return
		var point: Vector3 = Vector3(p[0],p[1],p[2])*0.01
		if point.x < -5 or point.x > G.W.W*G.S+5 or point.z < -5 or point.z > G.W.H*G.S+5 or absf(point.y) > 500: return
		destination = point
		_target_yaw = p[3]*0.001
		_mode = p[4]
		_speed = clampf(p[5]*0.01,0.0,50.0)
		_indoor = p[9]
		_pin = {"x":point.x/G.S,"y":point.z/G.S,"z":point.y/G.S,"dead":_indoor or _mode=="dead" or p[10]}
		if partner.weapon_id != p[7]: partner.set_weapon(p[7])
		partner.stowed = p[8]
		if not online:
			partner.position = point
			partner.rotation.y = _target_yaw
			partner.stow_mix = 1.0 if p[8] else 0.0
			online = true
			if not room.host: _visit()
			if main.hud.panel_open and main.hud.panel_kind == "coop": main.hud.close_panel()
		if _serial >= 0 and _serial != int(p[11]) and not partner.stowed:
			partner.attack(signf(p[14]), p[12], clampf(p[13]*0.001, 0.12, 1.5))
		_serial = int(p[11])
		_nameplate.text = "Друг  ·  %d ♥" % maxi(0,int(p[6]))
		_hook = Vector3(p[16],p[17],p[18])*0.01 if p[15] else Vector3.ZERO
		if guest:
			G.clock_t = maxf(0.0,data[1]*0.01)
			_update_world(data[2])
	elif kind == "hit" and room.host and online and not _pin.dead and _budget >= 1.0:
		if data.size()!=3 or not _numbers(data,[0,2]) or data[1] not in ["core","leg"]: return
		for c: Node in main.colossi:
			if int(c.get_meta("net_id",-1)) != int(data[0]) or not c.alive or c.state=="dying": continue
			if c.global_position.distance_to(destination)>220.0 or main.hud.blocked(): return
			_budget -= 1.0
			main.shot_hit(c, data[1], clampf(data[2],1.0,2000.0), c.core_pos() if data[1]=="core" else c.global_position)
			return
	elif kind == "event" and guest and not main.hud.blocked():
		if data.size()!=8 or data[0] not in EVENTS or not _numbers(data,[1,2,3,4,5,6]) or not data[7] is String: return
		main._col_event({"type":data[0],"x":data[1],"y":data[2],"r":clampf(data[3],1,600),"a":data[4],
			"h":data[5],"dmg":clampf(data[6],0,120),"kind":data[7] if G.KINDS.has(data[7]) else "walker"})

func _draw_partner(dt: float) -> void:
	var mix: float = 1.0 - exp(-16.0*dt)
	partner.position = partner.position.lerp(destination, mix) if partner.position.distance_to(destination)<10.0 else destination
	partner.rotation.y = lerp_angle(partner.rotation.y, _target_yaw, mix)
	partner.visible = _indoor == main.inside and partner.position.distance_to(main.player.position)<180.0 and not main.cine.active
	_line.visible = false
	if not partner.visible: return
	var pose: String = _mode
	if pose == "ground": pose = "idle" if _speed < 0.5 else ("walk" if _speed<6.5 else "run")
	partner.animate(dt,pose,_speed)
	if _hook == Vector3.ZERO: return
	var start: Vector3 = partner.to_global(Vector3(0.24,0.83,-0.02))
	var delta: Vector3 = _hook-start
	if delta.length() < 0.1 or delta.length() > 100: return
	var frame: Basis = Basis(Quaternion(Vector3.UP,delta.normalized()))
	frame.y *= delta.length()
	_line.transform = Transform3D(frame,start+delta*0.5)
	_line.visible = true

func _update_world(rows: Array) -> void:
	var keep: Dictionary = {}
	for item: Variant in rows:
		if not item is Array or item.size()!=15 or not _numbers(item,[0,2,3,4,6,7,9,10,11,12,13,14]): return
		if not item[1] is String or not G.KINDS.has(item[1]) or not item[5] is String or not item[8] is bool: return
		if item[2]<-50 or item[3]<-50 or item[2]>G.W.W+50 or item[3]>G.W.H+50: return
		var id: int = int(item[0])
		if not _world.has(id):
			var node: Node3D = main._new_col(item[1],item[2],item[3],{},id)
			_world[id] = node
			main.colossi.append(node)
		var c: Node3D = _world[id]
		keep[id] = true
		c.set_meta("dest", Vector3(item[2],item[3],item[4]*0.001))
		var fell: bool = c.state != "dying" and item[5] == "dying" and c.alive and c.has_meta("seen")
		c.set_meta("seen",true)
		c.state = item[5]
		c.st = item[6]*0.01
		c.walk = item[7]*0.01
		c.alive = item[8]
		c.hp = item[9]
		c.max_hp = maxf(1.0,item[10])
		c.stagger = item[11]
		c.tx = item[12]
		c.ty = item[13]
		c.hit_t = item[14]*0.01
		c._set_bodies(c.alive and c.state != "dying")
		if fell and c.global_position.distance_to(main.player.position)<220.0: main._kill(c)
	for id: int in _world.keys():
		if keep.has(id): continue
		var old: Node = _world[id]
		old._set_bodies(false)
		main.colossi.erase(old)
		old.queue_free()
		_world.erase(id)

func smooth(c: Node3D, dt: float) -> void:
	var target: Vector3 = c.get_meta("dest")
	var mix: float = 1.0 if Vector2(c.x,c.y).distance_to(Vector2(target.x,target.y))>400.0 else 1.0-exp(-16.0*dt)
	c.x = lerpf(c.x,target.x,mix)
	c.y = lerpf(c.y,target.y,mix)
	c.a = lerp_angle(c.a,target.z,mix)

func hurt(c: Node, part: String, amount: float) -> bool:
	if not guest: return c.hurt(part, amount)
	var key: String = "%d/%s" % [c.id,part]
	if not _hits.has(key): _hits[key] = [c.id,part,0.0]
	_hits[key][2] += amount
	return false

func forward(event: Dictionary) -> void:
	if not online or guest: return
	room.send("event",[event.type,event.x,event.y,event.get("r",1),event.get("a",0),event.get("h",0),event.get("dmg",25),event.get("kind","walker")])

func target(c: Node, local: Dictionary) -> Dictionary:
	if not online or guest or _pin.dead or G.in_safe(_pin.x,_pin.y) or G.in_ring(_pin.x,_pin.y): return local
	var at: Vector2 = Vector2(c.x,c.y)
	if local.dead or G.in_safe(local.x,local.y) or G.in_ring(local.x,local.y) or at.distance_squared_to(Vector2(_pin.x,_pin.y)) < at.distance_squared_to(Vector2(local.x,local.y)): return _pin
	return local
