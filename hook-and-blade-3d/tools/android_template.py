"""Сделать локальную копию отладочного шаблона Godot 4.3 для Android."""
from pathlib import Path
from struct import pack_into, unpack_from
import sys
from zipfile import ZipFile

# При обычном экспорте 4.3 каждому provider назначается адрес FileProvider.
# В штатном debug-шаблоне второй provider нужен только для установки
# профиля оптимизации AndroidX. Отключаем его автозапуск до экспорта.
START, END = 0x0102, 0x0103
INIT = "androidx.startup.InitializationProvider"
PROFILE = "androidx.profileinstaller.ProfileInstallerInitializer"


def game_manifest(data):
    # В бинарном XML шаблона значения строк хранятся в общем пуле UTF-16.
    kind, pool, size = unpack_from("<HHI", data)
    tag, pool_header, length, count, _, flags, strings = unpack_from("<HHIIIII", data, pool)
    if kind != 3 or size != len(data) or tag != 1 or flags & 0x100:
        raise ValueError("Ожидается AndroidManifest.xml из шаблона Godot 4.3")

    def string(index):
        if index >= count:
            raise ValueError("Недопустимый индекс строки AndroidManifest.xml")
        offset = unpack_from("<I", data, pool + pool_header + index * 4)[0]
        pos = pool + strings + offset
        units = unpack_from("<H", data, pos)[0]
        return data[pos + 2:pos + 2 + units * 2].decode("utf-16-le")

    start = None
    initializers = []
    pos = pool + length
    while pos < size:
        tag, header, length = unpack_from("<HHI", data, pos)
        if length < 8 or pos + length > size:
            raise ValueError("Неверный размер блока AndroidManifest.xml")
        node = pos + header
        if tag == START:
            _, name, first, stride, n = unpack_from("<IIHHH", data, node)
            attrs = {}
            for i in range(n):
                _, key, _, _, _, fmt, value = unpack_from("<IIIHBBI", data, node + first + i * stride)
                if fmt == 3:
                    attrs[string(key)] = string(value)
            if string(name) == "provider" and attrs.get("name") == INIT:
                start = pos
            elif start is not None:
                initializers.append(attrs.get("name"))
        elif tag == END and start is not None and string(unpack_from("<I", data, node + 4)[0]) == "provider":
            if initializers != [PROFILE]:
                raise ValueError("Состав AndroidX изменился, проверь шаблон")
            result = bytearray(data[:start] + data[pos + length:])
            pack_into("<I", result, 4, len(result))
            return result
        pos += length
    raise ValueError("В шаблоне 4.3 не найден AndroidX ProfileInstaller")


if __name__ == "__main__":
    source, target = map(Path, sys.argv[1:])
    if source.resolve() == target.resolve():
        raise ValueError("Нужна отдельная копия шаблона")
    with ZipFile(source) as original, ZipFile(target, "w") as output:
        for info in original.infolist():
            content = original.read(info)
            if info.filename == "AndroidManifest.xml":
                content = game_manifest(content)
            output.writestr(info, content, compresslevel=1)
