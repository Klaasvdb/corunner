#!/bin/bash
# Praat met het horloge via draadloze foutopsporing (Ontwikkelaarsopties), vanaf de Unraid-server.
#
#   tools/horloge.sh status [IP:POORT]       welke versie staat erop
#   tools/horloge.sh backup [IP:POORT]       geschiedenis en instellingen naar $CORUNNER/backup
#   tools/horloge.sh logboek [IP:POORT]      wat er tijdens trainingen met de sensoren gebeurde
#   tools/horloge.sh installeer [IP:POORT]   backup, daarna de nieuwste APK erover installeren
#   tools/horloge.sh vervang [IP:POORT]      enkel bij een andere sleutel (0.1 -> 0.2): backup, oude app weg,
#                                            nieuwe erop, geschiedenis en instellingen terug
#
# Testen op de emulator: NETWERK=container:wear-emu tools/horloge.sh status 127.0.0.1:5555
# Gebruikt de koppeling die al voor Wristfield gemaakt is.
set -euo pipefail
CORUNNER="${CORUNNER:-/mnt/user/appdata/corunner}"
ADB_SLEUTEL="${ADB_SLEUTEL:-/mnt/user/appdata/wristfield-horloge/adb}"
[ $# -gt 0 ] || { sed -n "2,14p" "$0"; exit 1; }

docker run --rm -i --network "${NETWERK:-host}" -e ANDROID_ADB_SERVER_PORT=5039 \
  -v "$CORUNNER":/corunner -v "$ADB_SLEUTEL":/root/.android corunner-bouw:lokaal bash -c '
  set -euo pipefail
  PKG=nl.corunner; BT=/opt/sdk/build-tools/36.0.0
  fout() { echo "!! $*" >&2; exit 1; }
  cmd=$1; t=${2:-}
  adb start-server >/dev/null 2>&1
  if [ -z "$t" ]; then
    for _ in 1 2 3 4 5 6 7 8; do t=$(adb mdns services | awk "/_adb-tls-connect/{print \$NF}" | tail -1); [ -n "$t" ] && break; sleep 1; done
  fi
  [ -n "$t" ] || fout "Horloge niet gevonden. Geef het IP-adres met de poort mee (staat bij Draadloze foutopsporing)."
  timeout 15 adb connect "$t" || true; sleep 1
  [ "$(adb -s "$t" get-state 2>/dev/null)" = device ] || fout "Geen verbinding met $t"
  a() { adb -s "$t" "$@"; }
  versie() { a shell dumpsys package $PKG | grep -m1 versionName | tr -d " \r" || echo "niet geïnstalleerd"; }
  cert() { "$BT/apksigner" verify --print-certs "$1" | sed -n "s/.*certificate SHA-256 digest: //p" | head -1; }
  bestaat() { a shell "run-as $PKG ls $1" 2>/dev/null | grep -q "$1"; }

  backup() {
    B=/corunner/backup/$(date +%Y%m%d-%H%M%S); mkdir -p "$B"
    for f in files/history.json files/datastore/settings.preferences_pb; do
      bestaat "$f" || continue
      a exec-out run-as $PKG cat "$f" > "$B/$(basename "$f")"
      [ "$(stat -c %s "$B/$(basename "$f")")" = "$(a shell "run-as $PKG stat -c %s $f" | tr -d "\r")" ] || fout "Backup van $f is onvolledig"
    done
    if [ -z "$(ls "$B")" ]; then rmdir "$B"; echo "Geen backup: deze versie laat haar bestanden niet lezen. Je trainingen staan ook op je gsm."; return; fi
    echo "Backup: $B"; ls -l "$B"
  }
  zet_terug() {
    a shell "run-as $PKG mkdir -p files/datastore"
    for f in files/history.json files/datastore/settings.preferences_pb; do
      n="$B/$(basename "$f")"; [ -f "$n" ] || continue
      a push "$n" /data/local/tmp/corunner-terug >/dev/null
      a shell "chmod 644 /data/local/tmp/corunner-terug; run-as $PKG cp /data/local/tmp/corunner-terug $f; rm /data/local/tmp/corunner-terug"
      [ "$(a exec-out run-as $PKG cat "$f" | md5sum | cut -c1-32)" = "$(md5sum < "$n" | cut -c1-32)" ] || fout "Terugzetten van $f mislukt; de kopie staat in $B"
    done
    echo "Geschiedenis en instellingen teruggezet."
  }

  apk=$(ls -t /corunner/apks/corunner-*.apk 2>/dev/null | head -1 || true)
  case "$cmd" in
    status) a shell getprop ro.product.model; versie ;;
    backup) backup ;;
    # Vanaf 0.5.1 is de app een gewone release: het bestand zelf is dan niet leesbaar, het systeemlogboek wel (enkel recent).
    logboek) a exec-out run-as $PKG cat files/logboek.txt 2>/dev/null | grep -a "^20" || a logcat -d -s Corunner ;;
    installeer|vervang)
      [ -n "$apk" ] || fout "Nog geen APK. Eerst tools/bouw.sh"
      oud=$(a shell pm path $PKG | sed -n "s/^package://p" | tr -d "\r" | head -1 || true)
      if [ -n "$oud" ]; then
        a pull "$oud" /tmp/oud.apk >/dev/null
        backup
        if [ "$(cert /tmp/oud.apk)" != "$(cert "$apk")" ]; then
          [ "$cmd" = vervang ] || fout "Andere ondertekensleutel: gebruik \"vervang\"."
          a uninstall $PKG; a install "$apk"; zet_terug
        else
          a install -r "$apk"
        fi
      else a install "$apk"; fi
      # Voor de knop "Zoek een nieuwe versie" op het horloge; niet elk horloge heeft daar zelf een scherm voor.
      a shell appops set $PKG REQUEST_INSTALL_PACKAGES allow || echo "De updateknop zal op het horloge zelf nog toestemming vragen."
      echo "Nu op het horloge: $(versie)" ;;
    *) fout "Onbekend: $cmd" ;;
  esac' horloge "$@"
