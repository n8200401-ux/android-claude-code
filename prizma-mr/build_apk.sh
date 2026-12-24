#!/bin/bash
# Сборка APK для телефона. Нужны JDK 21 и Android SDK 36 (путь в ANDROID_HOME или local.properties).
set -e
cd "$(dirname "$0")"
# Русские названия проверок становятся именами файлов.
export LC_ALL=C.UTF-8
if [ -x ./gradlew ]; then G=./gradlew; else G=gradle; fi
[ "$1" = "--test" ] && $G -q :core:test :app:testDebugUnitTest
$G -q :app:assembleRelease
ls -lh app/build/outputs/apk/release/*.apk
