#!/bin/sh
# GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
# Checks that releases/OpenBM-VERSION.apk is what this source makes, and is signed with the usual key. Run ./build.sh first.
set -eu
cd "$(dirname "$0")/.."
CERT=0e65bd6216bee0621405f76be65993ebfe0f8d7c8fb57f1d397cd1c4fdb8e61d
V=${1:?version, such as 1.4.1}
case $V in *[!0-9.]*) echo "That is not a version: use digits and dots, such as 1.4.1"; exit 1;; esac
APK=releases/OpenBM-$V.apk
[ -f "$APK" ] || { echo "There is no $APK. Versions here:"; ls releases; exit 1; }
NAME=$(aapt dump badging "$APK" | sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p")
[ "${NAME%.0}" = "${V%.0}" ] || { echo "$APK says it is version $NAME"; exit 1; }
apksigner verify --min-sdk-version 23 --print-certs "$APK" | grep -q "SHA-256 digest: $CERT\$" || { echo "$APK is not signed with the usual key"; exit 1; }
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
for x in build/OpenBM.apk "$APK"; do
  D=$T/$(basename "$(dirname "$x")"); mkdir "$D"
  unzip -q "$x" -d "$D"; rm -rf "$D/META-INF" # the signature
done
diff -r "$T/build" "$T/releases" || { echo "This source does not make $APK: it has changed since that version was built"; exit 1; }
echo "$APK matches this source"
