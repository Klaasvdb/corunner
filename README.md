# Corunner

Loopapp voor Wear OS (OnePlus Watch 3): vrij lopen en intervallen, met gesproken coach, metronoom, hartslagzones,
gps-route en muziekbediening. Het horloge werkt zonder gsm. De Android-app erbij zoekt en tekent looproutes op de kaart en
bewaart al je trainingen.

Dit is een herbouw van versie 0.1, waarvan de broncode verloren was. Hoe alles werkt staat in
[docs/WERKING.md](docs/WERKING.md); de gsm-app in [docs/GSM.md](docs/GSM.md). Het trainingsschema: [docs/SCHEMA.md](docs/SCHEMA.md). Synchroniseren met je eigen server: [docs/SERVER.md](docs/SERVER.md).

## Bouwen en installeren

Op de Unraid-server, met Docker:

```bash
git submodule update --init                              # Haaik (privé), voor kaart en routes
docker build -t corunner-bouw:lokaal tools/bouw-image   # eenmalig
tools/bouw.sh                                           # tests + APK voor horloge en gsm
tools/horloge.sh installeer                             # op het horloge zetten
```

De gsm-APK (`/mnt/user/appdata/corunner/apks/gsm-….apk`) open je op de gsm zelf.
Uitgebrachte versies staan ook bij de [releases](https://github.com/Klaasvdb/corunner/releases); in de gsm-app brengt **Instellingen**, **Corunner bijwerken** je erheen. Het horloge werkt zichzelf bij: op het horloge **Instellingen**, onderaan **Zoek een nieuwe versie**.

De eerste keer, van 0.1 naar 0.2, is het `tools/horloge.sh vervang`: de oude app heeft een andere sleutel.
Het script maakt eerst een kopie van je trainingen en instellingen en zet die daarna terug.

**Bewaar `/mnt/user/appdata/corunner/sleutel`.** Zonder die sleutel kan een nieuwe versie niet over de oude heen.

## Code

`server/` is het servertje voor sport.klanke.be. De apps hebben vier modules: `app` (horloge), `gsm` (telefoon), `gedeeld` (wat beide gebruiken) en `core` (kaart en routes, uit de submodule `haaik`).

| Map | Wat |
|---|---|
| `gedeeld/…/link/` | trainingen van horloge naar gsm, over bluetooth |
| `gedeeld/…/shared/` | rekenwerk zonder Android: schema, zones, tempo, route, opslagformaat (met tests) |

In `app`:

| Map | Wat |
|---|---|
| `workout/` | toestand van de training, metronoom, stem, trillingen |
| `service/` | `WorkoutService`: de training zelf, via Health Services |
| `data/` | instellingen en geschiedenis |
| `media/` | muziek bedienen |
| `map/` | de kaart op het horloge |
| `tile/` | de tegel *Vandaag lopen* |
| `ui/` | schermen (Compose, Wear Material 3) |

`van-horloge/` (niet in git) bevat de oude app en persoonlijke trainingen.
