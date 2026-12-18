extends RefCounted
## Сначала закрываем и проверяем временный файл в той же папке.
## Если запись оборвётся, останется предыдущая версия или её резервная копия.

static func number(value: Variant, fallback := 0.0) -> float:
	if (value is float or value is int) and is_finite(value): return float(value)
	return fallback

static func valid_point(value: Variant) -> bool:
	return value is Array and value.size() >= 2 and is_finite(number(value[0], INF)) and is_finite(number(value[1], INF))

static func read_file(path: String) -> Dictionary:
	if not FileAccess.file_exists(path): return {}
	var parser := JSON.new()
	if parser.parse(FileAccess.get_file_as_string(path)) != OK: return {}
	var data: Variant = parser.data
	if not data is Dictionary or not data.get("hero") is Dictionary: return {}
	for k in ["stats", "m", "settings", "flags"]:
		if data.has(k) and not data[k] is Dictionary: return {}
	if not data.get("m", {}).get("done", []) is Array: return {}
	return data

static func recover(path: String) -> Dictionary:
	for suffix in ["", ".tmp", ".bak"]:
		var data := read_file(path + suffix)
		if not data.is_empty(): return data
	return {}

static func write(path: String, data: Dictionary) -> Error:
	var tmp := path + ".tmp"
	var backup := path + ".bak"
	var file := FileAccess.open(tmp, FileAccess.WRITE)
	if not file: return FileAccess.get_open_error()
	file.store_string(JSON.stringify(data))
	file.flush()
	var error := file.get_error()
	file.close()
	if error != OK: return error
	if read_file(tmp).is_empty(): return ERR_FILE_CORRUPT
	# После восстановления из .bak повреждённый оригинал не должен затереть копию.
	if not read_file(path).is_empty():
		error = DirAccess.rename_absolute(path, backup)
		if error != OK: return error
	elif FileAccess.file_exists(path):
		# Не уничтожаем единственный исходник, если повреждены обе копии.
		error = DirAccess.rename_absolute(path, path + ".damaged")
		if error != OK: return error
	error = DirAccess.rename_absolute(tmp, path)
	if error != OK and not FileAccess.file_exists(path) and FileAccess.file_exists(backup):
		DirAccess.copy_absolute(backup, path)
	return error

static func clear(path: String) -> Error:
	for suffix in [".tmp", ".bak", ".damaged", ""]:
		if FileAccess.file_exists(path + suffix):
			var error := DirAccess.remove_absolute(path + suffix)
			if error != OK: return error
	return OK
