#!/bin/bash
# Bouwt Corunner en draait de unittests, in een wegwerpcontainer op de Unraid-server.
#
#   tools/bouw.sh          tests + APK voor horloge (corunner-…) en gsm (gsm-…), in $CORUNNER/apks
#   tools/bouw.sh TAKEN    andere Gradle-taken, bv. testDebugUnitTest of lintDebug
#
# Eenmalig vooraf: git submodule update --init, en
# docker build -t corunner-bouw:lokaal tools/bouw-image
# De ondertekensleutel staat in $CORUNNER/sleutel. BEWAAR DIE: zonder die sleutel kan een nieuwe versie
# niet over de oude heen geïnstalleerd worden.
set -euo pipefail
SRC="${SRC:-/mnt/user/Projects/Corunner}"
CORUNNER="${CORUNNER:-/mnt/user/appdata/corunner}"

docker run --rm --name corunner-bouw --memory 3500m --cpus 8 \
  -v "$SRC":/src:ro -v "$CORUNNER":/corunner -v corunner-werk:/bouw -v corunner-gradle:/root/.gradle \
  -e CORUNNER_SLEUTEL=/corunner/sleutel corunner-bouw:lokaal bash -c '
    set -euo pipefail
    mkdir -p /corunner/sleutel /corunner/apks
    if [ ! -f /corunner/sleutel/sleutel.properties ]; then
      ww=$(head -c 24 /dev/urandom | base64 | tr -dc A-Za-z0-9)
      keytool -genkeypair -keystore /corunner/sleutel/corunner.jks -alias corunner -keyalg RSA -keysize 2048 \
        -validity 20000 -storepass "$ww" -keypass "$ww" -dname "CN=Corunner" 2>/dev/null
      printf "storeFile=corunner.jks\nstorePassword=%s\nkeyAlias=corunner\nkeyPassword=%s\n" "$ww" "$ww" > /corunner/sleutel/sleutel.properties
      chmod 600 /corunner/sleutel/*
    fi
    cd /bouw && rm -rf app/src gsm/src gedeeld/src haaik/core/src
    tar -C /src --exclude=build -cf - ./app ./gsm ./gedeeld ./haaik/core ./gradle ./gradlew ./build.gradle.kts ./settings.gradle.kts ./gradle.properties | tar xf -
    if [ $# -gt 0 ]; then exec ./gradlew --no-daemon --console=plain "$@"; fi
    ./gradlew --no-daemon --console=plain :core:testDebugUnitTest :gedeeld:testDebugUnitTest :app:testDebugUnitTest \
      :app:assembleRelease :gsm:assembleRelease -x :app:lintVitalRelease -x :gsm:lintVitalRelease
    python3 - 2>/dev/null <<PY || true
import glob,re
t=[re.search(r"tests=\"(\d+)\" skipped=\"(\d+)\" failures=\"(\d+)\" errors=\"(\d+)\"",open(f).read()).groups() for f in (glob.glob("/bouw/*/build/test-results/testDebugUnitTest/*.xml")+glob.glob("/bouw/haaik/core/build/test-results/testDebugUnitTest/*.xml"))]
print("Tests: %d, overgeslagen: %d, mislukt: %d, fouten: %d"%tuple(sum(map(int,c)) for c in zip(*t)))
PY
    versie=$(sed -n "s/.*versionName = \"\(.*\)\"/\1/p" app/build.gradle.kts)
    nu=$(date +%Y%m%d-%H%M); uit=$versie-$nu.apk
    gsm=$(sed -n "s/.*versionName = \"\(.*\)\"/\1/p" gsm/build.gradle.kts)-$nu.apk
    cp app/build/outputs/apk/release/app-release.apk "/corunner/apks/corunner-$uit"; echo "APK: /corunner/apks/corunner-$uit"
    cp gsm/build/outputs/apk/release/gsm-release.apk "/corunner/apks/gsm-$gsm"; echo "GSM: /corunner/apks/gsm-$gsm"
  ' bouw "$@"
