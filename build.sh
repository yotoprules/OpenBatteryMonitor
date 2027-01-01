#!/bin/sh
# GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
# Builds the APK without Android Studio, using Ubuntu's packages and Google's D8:
#   sudo apt install openjdk-21-jdk-headless aapt apksigner zipalign android-framework-res libandroid-23-java libzxing-core-java
# Compiling against API 23 is deliberate: anything newer has to go through Compat.java, so nothing is missing on Android 8.
set -e
cd "$(dirname "$0")"
API=${API:-/usr/lib/android-sdk/platforms/android-23/android.jar}
RES=${RES:-/usr/share/android-framework-res/framework-res.apk}
ZXING=${ZXING:-/usr/share/java/core.jar}
D8=${D8:-tools/r8.jar}
# The signing key and its password stay out of the repository. Without them, a new key is made: the result works,
# but does not install over an app signed with another key.
KEY=${KEY:-openbm.keystore}
PASSFILE=${PASSFILE:-$KEY.pass}
[ -f "$KEY" ] || [ -f "$PASSFILE" ] || (umask 077; head -c 24 /dev/urandom | base64 > "$PASSFILE")
VER=1.6.0; CODE=8
S=app/src/main; B=build/apk
[ -f "$D8" ] || curl -fsSL -o "$D8" https://storage.googleapis.com/r8-releases/raw/8.7.18/r8lib.jar
rm -rf $B; mkdir -p $B/gen $B/stubs $B/classes $B/dex
# Android Studio wants the package name in build.gradle, aapt wants it in the manifest.
sed 's/<manifest /<manifest package="org.openbm.monitor" /' $S/AndroidManifest.xml > $B/AndroidManifest.xml
aapt package -f -m -J $B/gen -M $B/AndroidManifest.xml -S $S/res -I "$RES" \
  --min-sdk-version 26 --target-sdk-version 34 --version-code $CODE --version-name $VER -0 arsc -F $B/raw.apk
javac -nowarn -Xlint:none --patch-module java.base=tools/lambda -d $B/stubs tools/lambda/*.java
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$API:$B/stubs" -cp "$ZXING" -d $B/classes \
  $B/gen/org/openbm/monitor/R.java $S/java/org/openbm/monitor/*.java
java -cp "$D8" com.android.tools.r8.D8 --release --min-api 26 --lib "$API" --output $B/dex "$ZXING" $(find $B/classes -name '*.class')
(cd $B/dex && aapt add ../raw.apk classes.dex >/dev/null)
zipalign -f 4 $B/raw.apk $B/aligned.apk
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass:file "$PASSFILE" -alias openbm -keyalg RSA -keysize 3072 \
  -validity 14000 -dname "CN=OpenBM"
apksigner sign --ks "$KEY" --ks-pass "file:$PASSFILE" --min-sdk-version 26 --out build/OpenBM.apk $B/aligned.apk
apksigner verify --min-sdk-version 26 build/OpenBM.apk
ls -l build/OpenBM.apk
