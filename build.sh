#!/bin/sh
# Сборка APK инструментами из репозитория Ubuntu:
#   apt-get install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 default-jdk
set -e
cd "$(dirname "$0")"
J=/usr/lib/android-sdk/platforms/android-23/android.jar
KS=${KEYSTORE:-wifimenu.keystore}
PW=${KS_PASS:-android}
rm -rf build && mkdir -p build/cls build/gen
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I $J -F build/u.apk
javac --release 8 -Xlint:-options -encoding utf-8 -classpath $J -d build/cls src/com/den/wifimenu/*.java build/gen/com/den/wifimenu/R.java
if javap -c -p -cp build/cls build/cls/com/den/wifimenu/*.class 2>/dev/null | grep -q invokedynamic; then echo "ОШИБКА: в коде остались лямбды/invokedynamic - они ломают приложение на Android"; exit 1; fi
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/cls
(cd build && aapt add u.apk classes.dex >/dev/null)
zipalign -f 4 build/u.apk build/a.apk
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass "$PW" -keypass "$PW" -alias k -keyalg RSA -keysize 2048 -validity 9000 -dname CN=wifimenu
export PW
apksigner sign --ks "$KS" --ks-pass env:PW --out build/wifimenu.apk build/a.apk
apksigner verify build/wifimenu.apk
echo OK build/wifimenu.apk
