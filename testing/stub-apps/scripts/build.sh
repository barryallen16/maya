#!/bin/sh
# Builds every stub APK and runs the unit tests. APKs are copied to build/apks/<module>.apk.
#   scripts/build.sh            offline, using the Gradle cache (the default)
#   OFFLINE= scripts/build.sh   allow downloads
set -eu
cd "$(dirname "$0")/.."
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
    JAVA_HOME=$(/usr/libexec/java_home -v 17)
    export JAVA_HOME
fi
OFFLINE=${OFFLINE---offline}
MODULES="whatsapp youtube swiggy spotify maps instagram rapido chennaione"
# App tasks only: core is consumed as classes, and packaging it as an AAR needs lint artifacts
# that an offline cache may not have.
TASKS=":core:testDebugUnitTest"
for m in $MODULES; do TASKS="$TASKS :$m:assembleDebug"; done
# shellcheck disable=SC2086
sh ./gradlew $OFFLINE -q $TASKS "$@"
mkdir -p build/apks
for m in $MODULES; do
    cp "$m/build/outputs/apk/debug/$m-debug.apk" "build/apks/$m.apk"
done
ls -1 build/apks
