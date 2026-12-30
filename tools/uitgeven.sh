#!/bin/bash
# Geeft een versie uit: een release op GitHub met de gsm-app, de horloge-app en versie.json. Daar kijken beide apps naar
# met de knop "Zoek een nieuwe versie" bij Instellingen.
#
#   tools/uitgeven.sh                              kijkt de nieuwste APK's na en toont wat er online zou komen
#   tools/uitgeven.sh --publiceer NOTITIES.md      hetzelfde, en maakt de release, met die tekst erbij
#
# Vooraf: versionCode en versionName verhogen in app/ en gsm/build.gradle.kts, vastleggen, tools/bouw.sh, pushen.
set -euo pipefail
CORUNNER="${CORUNNER:-/mnt/user/appdata/corunner}"
REPO=Klaasvdb/corunner
fout() { echo "!! $*" >&2; exit 1; }
cd "$(dirname "$0")/.."

notities=""
case "${1:-}" in
  "") ;;
  --publiceer) notities="${2:-}"; [ -f "$notities" ] || fout "Geef een bestand met de tekst bij de release mee." ;;
  *) sed -n 2,9p "$0"; exit 1 ;;
esac
nieuwste() { ls -t "$CORUNNER"/apks/"$1"-*.apk 2>/dev/null | head -1 || true; }
horloge=$(nieuwste corunner); gsm=$(nieuwste gsm)
[ -f "$horloge" ] && [ -f "$gsm" ] || fout "Geen APK's gevonden. Eerst tools/bouw.sh"

# Wat het horloge straks ook nakijkt: juiste app, en ondertekend met de vaste sleutel. Per regel: app, code, versie, sleutel.
info=$(docker run --rm -v "$CORUNNER":/corunner:ro corunner-bouw:lokaal bash -c '
  set -euo pipefail
  BT=/opt/sdk/build-tools/36.0.0
  waarde() { sed -n "s/^$1=//p" /corunner/sleutel/sleutel.properties; }
  for f in "$@"; do
    f=/corunner/apks/$f
    "$BT/aapt2" dump badging "$f" | sed -n "1s/.*name=.\([^ ]*\). versionCode=.\([0-9]*\). versionName=.\([0-9.]*\)..*/\1 \2 \3/p" | tr "\n" " "
    "$BT/apksigner" verify --print-certs "$f" | sed -n "s/.*certificate SHA-256 digest: //p" | sed -n 1p
  done
  keytool -exportcert -keystore "/corunner/sleutel/$(waarde storeFile)" -alias "$(waarde keyAlias)" -storepass "$(waarde storePassword)" 2>/dev/null | sha256sum | cut -d" " -f1
' kijk "$(basename "$horloge")" "$(basename "$gsm")")
{ read -r id code versie cert; read -r gid gcode gversie gcert; read -r vast; } <<<"$info"
[ "$id" = nl.corunner ] && [ "$gid" = nl.corunner ] || fout "Dit zijn de apps niet: $info"
[ "$versie" = "$gversie" ] || fout "Horloge is $versie, gsm is $gversie"
[ -n "$vast" ] && [ "$cert" = "$vast" ] && [ "$gcert" = "$vast" ] || fout "Niet ondertekend met de vaste sleutel"

uit=$(mktemp -d); trap 'rm -rf "$uit"' EXIT
h=corunner-horloge-$versie.apk; g=corunner-gsm-$versie.apk
cp "$horloge" "$uit/$h"; cp "$gsm" "$uit/$g"
deel() { # versionCode, bestand
  jq -n --argjson code "$1" --arg versie "$versie" --arg apk "https://github.com/$REPO/releases/download/v$versie/$2" \
    --argjson size "$(stat -c %s "$uit/$2")" --arg sha "$(sha256sum "$uit/$2" | cut -d' ' -f1)" \
    '{versionCode: $code, versionName: $versie, apk: $apk, size: $size, sha256: $sha}'
}
# Het horloge staat bovenaan: zo leest 0.6.0 het.
jq -n --argjson horloge "$(deel "$code" "$h")" --argjson gsm "$(deel "$gcode" "$g")" '$horloge + {gsm: $gsm}' | tee "$uit/versie.json"
echo "Nagekeken: $(basename "$horloge") en $(basename "$gsm")"
[ -n "$notities" ] || { echo "Er staat niets online; dat doet --publiceer."; exit 0; }

[ -z "$(git status --porcelain)" ] || fout "Er zijn wijzigingen die niet vastgelegd zijn."
[ "$(git rev-parse HEAD)" = "$(git rev-parse '@{upstream}')" ] || fout "Push eerst."
[ "$(stat -c %Y "$horloge")" -ge "$(git log -1 --format=%ct -- app gedeeld gsm haaik)" ] || fout "De APK is ouder dan de laatste wijziging in de code. Eerst tools/bouw.sh"
pagina="https://github.com/$REPO/releases"
vorige=$(curl -fsSL "$pagina/latest/download/versie.json" 2>/dev/null || echo '{}')
[ "$code" -gt "$(jq '.versionCode // 0' <<<"$vorige")" ] && [ "$gcode" -gt "$(jq '.gsm.versionCode // 0' <<<"$vorige")" ] || fout "Verhoog versionCode van beide apps; online staat: $vorige"
gh release create "v$versie" "$uit/$g" "$uit/$h" "$uit/versie.json" -R $REPO --target "$(git rev-parse HEAD)" --latest --title "Corunner $versie" --notes-file "$notities"

# Zoals een horloge het ziet: zonder aanmelden.
# GitHub verwijst soms nog enkele minuten naar de vorige versie.
for _ in $(seq 20); do
  nu=$(curl -fsSL "$pagina/latest/download/versie.json" 2>/dev/null | jq .versionCode || true)
  [ "$nu" = "$code" ] && break; sleep 15
done
[ "$nu" = "$code" ] || fout "Uitgegeven, maar de pagina toont die versie nog niet zonder aanmelden. Is de repo openbaar?"
for f in "$h" "$g"; do curl -fsSL "$pagina/download/v$versie/$f" | cmp - "$uit/$f" || fout "$f verschilt van wat er gebouwd is."; done
echo "Online: $versie ($code)"
