#!/bin/bash
# Сборка APK: запекает куски мира (быстрая загрузка на телефоне) и экспортирует.
# Нужны: Godot 4.3 (путь в GODOT), шаблоны экспорта 4.3, Android SDK и JDK в настройках редактора.
set -e
cd "$(dirname "$0")"
GODOT=${GODOT:-godot}
rm -rf baked build && mkdir -p build
$GODOT --headless --path . --import >/dev/null 2>&1 || true
$GODOT --headless --path . -- --bake
$GODOT --headless --path . --export-debug "Android" build/hook-and-blade-3d.apk
ls -lh build/*.apk
