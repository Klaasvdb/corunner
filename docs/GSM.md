# De gsm-app

Vijf tabs, in de stijl van Haaik.

| Tab | Wat |
|---|---|
| **Schema** | Trainen naar een wedstrijd of voor je conditie; zie [SCHEMA.md](SCHEMA.md) |
| **Kaart** | *Mooie lus*: kies vertrek (van thuis, eerst fietsen of een andere plek) en afstand (2 tot 32 km, per halve kilometer), krijg tot drie lussen. *Zelf tekenen*: tik punten aan, de weg ertussen volgt de paden. Highlights, vier achtergrondkaarten |
| **Routes** | Bewaarde routes met kaart, hoogteprofiel en verwachte tijd; hernoemen, omkeren, delen als gpx, gpx openen |
| **Trainingen** | Komen vanzelf van het horloge. Kilometers per week, en per training kaart, tempo, hartslagzones en kilometertijden |
| **Horloge** | Verbinding, wat er op je horloge staat, meldingen, synchroniseren, bijwerken, kaartopslag, bronvermelding |

## Routes voor lopers

De routezoeker is die van Haaik ([hoe die werkt](../haaik/docs/MOOIE-ROUTES.md)), met een loopprofiel (`Taste.run`):

- Trappen tellen vier keer zo zwaar: omlopen is dan meestal beter.
- **Onverhard** of **Verhard**: een van beide, of geen als het niet uitmaakt. Je keuze wordt onthouden.
- De verwachte tijd komt uit je laatste tien trainingen van minstens 1,5 km; tot dan 6:30 per km. Een meter klimmen telt als acht meter vlak.

## Meldingen

Alles staat op een plek, bij **Horloge**, **Meldingen**: herinneringen op de gsm, en wat het horloge tijdens het lopen zegt (hartslag, stukken, tempo, afslagen, elke kilometer, stem). *Elke kilometer* staat standaard uit.

## Bijwerken

Bij **Horloge**, **Corunner bijwerken** staat de versie van de gsm-app en een knop naar de [releases op GitHub](https://github.com/Klaasvdb/corunner/releases). De versie op het horloge staat daar onderaan bij *Instellingen*.

- De repo is privé. De app kijkt dus niet zelf of er iets nieuws is; dat zie je in je browser, waar je bij GitHub aangemeld moet zijn.
- `corunner-gsm-….apk`: op de gsm downloaden en openen. Android vraagt de eerste keer of je browser apps mag installeren.
- `corunner-horloge-….apk`: vanaf een computer op het horloge zetten, via draadloze foutopsporing. Op de Unraid-server doet `tools/horloge.sh installeer` dat, met de nieuwste APK die daar gebouwd is.
- Werk beide samen bij.

## Trainingen van het horloge

- Na elke training zet het horloge een pakket klaar (Data Layer, over bluetooth). Het gaat vanzelf over zodra de gsm in de buurt is, ook als de app dicht is.
- Bij het openen van **Trainingen** vraagt de gsm wat er nog ontbreekt, dus ook oudere trainingen.
- De gsm bewaart alles, het horloge de laatste honderd. Wat je op de gsm wist, komt niet terug.
- Horloge en gsm praten enkel met elkaar als beide APK's hetzelfde id en dezelfde sleutel hebben; `tools/bouw.sh` zorgt daarvoor.
- Een demo-training blijft op het horloge.

## Wat uit Haaik komt

`haaik/` is een git-submodule; `:core` daaruit wordt mee gebouwd. De branch `corunner` bevat onze kleine aanpassingen: het loopprofiel en een instelbare naam (`Brand`).
De schermen `MapBox`, `Discover`, `Theme` en `OfflineMaps` zijn kopieën, aangepast aan lopen. `MapBox` is op de naamgeving na gelijk gebleven, zodat verbeteringen makkelijk over te nemen zijn.
