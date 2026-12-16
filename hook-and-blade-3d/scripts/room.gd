extends RefCounted
## Комната для двух клиентов. MQTT 3.1.1 поверх WSS, без удержания сообщений.
## Сервер видит случайную тему. Сам код и ключи остаются на устройствах.
const SERVER: String = "wss://broker.emqx.io:8084/mqtt"
const LIMIT: int = 16384
signal changed
signal received(kind: String, data: Array)
var host: bool = false
var code: String = ""
var status: String = ""
var connected: bool = false
var socket: WebSocketPeer
enum { OPENING, CONNECTING, SUBSCRIBING, READY }
var _stage: int = OPENING
var _crypto: Crypto
var _key: PackedByteArray
var _mac: PackedByteArray
var _inbox: String
var _outbox: String
var _me: String
var _peer: String
var _buffer: PackedByteArray
var _last: int
var _ping: int
var _hello: int
var _seq: int
var _seen: int

func ready() -> bool:
	return socket != null and _stage == READY

func start(create: bool, invite: String = "", endpoint: String = SERVER) -> void:
	if socket != null: return
	if _crypto == null: _crypto = Crypto.new()
	host = create
	code = _crypto.generate_random_bytes(8).hex_encode().to_upper() if host else invite.strip_edges().to_upper().replace(" ", "").replace("-", "")
	if code.length() != 16 or not code.is_valid_hex_number(false):
		code = ""
		status = "Введи 16 знаков из приглашения"
		changed.emit()
		return
	var topic: String = "hookblade/1/" + ("room:" + code).sha256_text().left(32)
	_key = ("key:" + code).sha256_buffer()
	_mac = ("mac:" + code).sha256_buffer()
	_inbox = topic + ("/guest" if host else "/host")
	_outbox = topic + ("/host" if host else "/guest")
	_me = _crypto.generate_random_bytes(9).hex_encode()
	_peer = ""
	_buffer.clear()
	_seq = 0
	_seen = 0
	_stage = OPENING
	_hello = 0
	_last = Time.get_ticks_msec()
	_ping = _last
	socket = WebSocketPeer.new()
	socket.supported_protocols = PackedStringArray(["mqtt"])
	socket.inbound_buffer_size = 131072
	socket.outbound_buffer_size = 65536
	status = "Подключение к серверу…"
	if socket.connect_to_url(endpoint) != OK:
		leave("Сервер недоступен")
		return
	changed.emit()

func leave(reason: String = "") -> void:
	if socket != null:
		if connected and socket.get_ready_state() == WebSocketPeer.STATE_OPEN:
			connected = false
			send("bye", [])
			if socket == null: return
		if _stage == READY and socket.get_ready_state()==WebSocketPeer.STATE_OPEN:
			socket.send(PackedByteArray([0xe0,0]))
		socket.close()
		socket = null
	connected = false
	status = reason
	code = ""
	_key.clear()
	_mac.clear()
	changed.emit()

func _field(s: String) -> PackedByteArray:
	var data: PackedByteArray = s.to_utf8_buffer()
	return PackedByteArray([data.size() >> 8, data.size() & 255]) + data

func _write(command: int, data: PackedByteArray) -> void:
	var size: int = data.size()
	var header: PackedByteArray = PackedByteArray([command])
	while true:
		var digit: int = size & 127
		size >>= 7
		header.append(digit | (128 if size else 0))
		if size == 0: break
	if socket.send(header + data) != OK:
		connected = false
		leave("Не удалось отправить данные")

func send(kind: String, data: Array, to: String = "") -> void:
	if socket == null or _stage != READY: return
	if kind == "frame" and socket.get_current_outbound_buffered_amount() > LIMIT: return
	_seq += 1
	var plain: PackedByteArray = JSON.stringify([_me, to if to != "" else _peer, _seq, kind, data]).to_utf8_buffer()
	var pad: int = 16 - plain.size() % 16
	if plain.size() + pad + 128 > LIMIT: return
	for i: int in pad: plain.append(pad)
	var iv: PackedByteArray = _crypto.generate_random_bytes(16)
	var aes: AESContext = AESContext.new()
	aes.start(AESContext.MODE_CBC_ENCRYPT, _key, iv)
	var sealed: PackedByteArray = iv + aes.update(plain)
	aes.finish()
	var sig: PackedByteArray = _crypto.hmac_digest(HashingContext.HASH_SHA256, _mac, _outbox.to_utf8_buffer() + sealed)
	_write(0x30, _field(_outbox) + sealed + sig)

func _open(data: PackedByteArray) -> void:
	var topic: PackedByteArray = _field(_inbox)
	if data.slice(0, topic.size()) != topic: return
	var packet: PackedByteArray = data.slice(topic.size())
	if packet.size() < 64 or packet.size() % 16: return
	var sealed: PackedByteArray = packet.slice(0, -32)
	var sig: PackedByteArray = _crypto.hmac_digest(HashingContext.HASH_SHA256, _mac, _inbox.to_utf8_buffer() + sealed)
	if not _crypto.constant_time_compare(sig, packet.slice(-32)): return
	var aes: AESContext = AESContext.new()
	aes.start(AESContext.MODE_CBC_DECRYPT, _key, sealed.slice(0, 16))
	var plain: PackedByteArray = aes.update(sealed.slice(16))
	aes.finish()
	if plain.is_empty() or plain[-1] < 1 or plain[-1] > 16: return
	plain.resize(plain.size() - plain[-1])
	var msg: Variant = JSON.parse_string(plain.get_string_from_utf8())
	if not msg is Array or msg.size() != 5: return
	if not msg[0] is String or msg[0].length() != 18 or not msg[0].is_valid_hex_number(false): return
	if not msg[2] is float or not msg[3] is String or not msg[4] is Array: return
	var sender: String = msg[0]
	if host and msg[3] == "join" and msg[1] == "":
		if _peer != "" and _peer != sender:
			send("full", [], sender)
			return
		_peer = sender
		send("welcome", [])
	elif msg[1] != _me: return
	elif not host and not connected and msg[3] == "full":
		leave("В комнате уже двое")
		return
	elif not host and not connected and msg[3] == "welcome": _peer = sender
	if sender != _peer or int(msg[2]) <= _seen: return
	_seen = int(msg[2])
	_last = Time.get_ticks_msec()
	if not connected:
		connected = true
		status = "Друг в игре"
		changed.emit()
	if msg[3] == "bye": leave("Друг вышел из комнаты")
	elif connected: received.emit(msg[3], msg[4])

func _parse(command: int, body: PackedByteArray) -> void:
	if _stage == CONNECTING and command == 0x20 and body == PackedByteArray([0, 0]):
		_stage = SUBSCRIBING
		_write(0x82, PackedByteArray([0, 1]) + _field(_inbox) + PackedByteArray([0]))
	elif _stage == SUBSCRIBING and command == 0x90 and body == PackedByteArray([0, 1, 0]):
		_stage = READY
		_last = Time.get_ticks_msec()
		status = "Ждём друга" if host else "Ищем комнату…"
		changed.emit()
	elif _stage == READY and command == 0x30: _open(body)
	elif command != 0xd0: leave("Сервер отклонил подключение")

func _read() -> void:
	while socket != null and _buffer.size() >= 2:
		var pos: int = 1
		var size: int = 0
		while true:
			if pos >= _buffer.size(): return
			var byte: int = _buffer[pos]
			size |= (byte & 127) << (7 * (pos - 1))
			pos += 1
			if size > LIMIT or pos > 4:
				leave("Ошибка данных комнаты")
				return
			if byte < 128: break
		if pos + size > _buffer.size(): return
		var command: int = _buffer[0]
		var body: PackedByteArray = _buffer.slice(pos, pos + size)
		_buffer = _buffer.slice(pos + size)
		_parse(command, body)

func poll() -> void:
	if socket == null: return
	var now: int = Time.get_ticks_msec()
	socket.poll()
	if socket.get_ready_state() == WebSocketPeer.STATE_CLOSED:
		leave("Нет связи с сервером. Проверь интернет")
		return
	if socket.get_ready_state() == WebSocketPeer.STATE_OPEN:
		if _stage == OPENING:
			_stage = CONNECTING
			_write(0x10, _field("MQTT") + PackedByteArray([4, 2, 0, 120]) + _field("hb" + _me))
		while socket != null and socket.get_available_packet_count() > 0:
			_buffer.append_array(socket.get_packet())
			_read()
		if socket == null: return
		if _stage == READY and not host and not connected and now >= _hello:
			_hello = now + 1200
			send("join", [])
		if socket != null and _stage == READY and now - _ping >= 12000:
			_ping = now
			_write(0xc0, PackedByteArray())
	if socket != null and now - _last > 18000 and (connected or not host or _stage != READY):
		leave("Комната не найдена. Проверь код" if not connected and _stage == READY else "Связь потеряна")
