#!/bin/sh
# GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
# Runs the real screens on a desktop with Robolectric, and saves pictures of them in build/shots. Run ./build.sh first.
# Name tests to run only those.
# LIB: a folder with Robolectric 4.18.1, JUnit 4.13.2, their dependencies, and android-all and android-all-instrumented
# for Android 7.0 and 14 (plain android-all for 16), all from Maven Central, plus androidx.test:monitor.
set -e
cd "$(dirname "$0")/.."
LIB=${LIB:-build/lib}
SDK=$(ls "$LIB"/android-all-16-*.jar); T=build/screens
rm -rf $T; mkdir -p $T/classes $T/config/com/android/tools build/shots
cat > $T/config/com/android/tools/test_config.properties <<X
android_merged_manifest=$PWD/build/apk/AndroidManifest.xml
android_resource_apk=$PWD/build/apk/raw.apk
android_custom_package=org.openbm.monitor
X
CP=$(ls "$LIB"/*.jar | grep -v android-all | tr '\n' ':')${ZXING:-/usr/share/java/core.jar}
javac -nowarn -d $T/classes -cp "build/apk/classes:$CP:$SDK" tests/screens/*.java
java -Xmx6g -Dshots="$PWD/build/shots" -Drobolectric.offline=true -Drobolectric.dependency.dir="$LIB" -Drobolectric.logging=stderr \
  --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED \
  -cp "$T/config:$T/classes:build/apk/classes:$CP:$SDK" org.openbm.monitor.ScreensTest "$@"
