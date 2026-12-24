# Corunner

Loopapp voor Wear OS (OnePlus Watch 3): vrij lopen en intervallen, met gesproken coach, metronoom, hartslagzones,
gps-route en muziekbediening. Alles gebeurt op het horloge zelf; enkel de kaart komt van het internet.

Dit is een herbouw van versie 0.1, waarvan de broncode verloren was. Hoe alles werkt staat in
[docs/WERKING.md](docs/WERKING.md).

## Bouwen en installeren

Op de Unraid-server, met Docker:

```bash
docker build -t corunner-bouw:lokaal tools/bouw-image   # eenmalig
tools/bouw.sh                                           # tests + APK
tools/horloge.sh installeer                             # op het horloge zetten
```

De eerste keer, van 0.1 naar 0.2, is het `tools/horloge.sh vervang`: de oude app heeft een andere sleutel.
Het script maakt eerst een kopie van je trainingen en instellingen en zet die daarna terug.

**Bewaar `/mnt/user/appdata/corunner/sleutel`.** Zonder die sleutel kan een nieuwe versie niet over de oude heen.

## Code

| Map | Wat |
|---|---|
| `shared/` | rekenwerk zonder Android: schema, zones, tempo, route, opslagformaat (met tests) |
| `workout/` | toestand van de training, metronoom, stem, trillingen |
| `service/` | `WorkoutService`: de training zelf, via Health Services |
| `data/` | instellingen en geschiedenis |
| `media/` | muziek bedienen |
| `ui/` | schermen (Compose, Wear Material 3) |

`van-horloge/` (niet in git) bevat de oude app en persoonlijke trainingen.
