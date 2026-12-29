#!/bin/sh
# GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
# Protocol tests on a desktop JDK; needs no Android tools.
set -e
cd "$(dirname "$0")/.."
J=app/src/main/java/org/openbm/monitor
mkdir -p build/test
javac -nowarn -d build/test $J/Proto.java $J/Session.java $J/SessionBm2.java $J/Probe.java $J/AlarmEngine.java tests/ProtoTest.java
java -cp build/test org.openbm.monitor.ProtoTest
ZXING=${ZXING:-/usr/share/java/core.jar}
if [ -f "$ZXING" ]; then
  javac -nowarn -cp "$ZXING" -d build/test $J/CodeReader.java tests/CodeTest.java
  java -cp "build/test:$ZXING" org.openbm.monitor.CodeTest
fi
