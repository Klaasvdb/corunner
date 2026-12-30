# De gsm-app

Vijf tabs, in de stijl van Haaik.

| Tab | Wat |
|---|---|
| **Schema** | Trainen naar een wedstrijd of voor je conditie; zie [SCHEMA.md](SCHEMA.md) |
| **Kaart** | *Mooie lus*: kies vertrek (van thuis, eerst fietsen of een andere plek) en afstand (2 tot 32 km, per halve kilometer), krijg tot drie lussen. *Zelf tekenen*: tik punten aan, de weg ertussen volgt de paden. Highlights, vier achtergrondkaarten |
| **Routes** | Bewaarde routes met kaart, hoogteprofiel en verwachte tijd; hernoemen, omkeren, delen als gpx, gpx openen |
| **Trainingen** | Komen vanzelf van het horloge. Kilometers per week, je evolutie, en per training een kaart gekleurd naar tempo, loopstijl, verloop, hartslagzones en kilometertijden |
| **Horloge** | Verbinding, trainingen ophalen, meldingen tijdens het lopen |
| Tandwiel rechtsboven: **Instellingen** | Meldingen, synchroniseren, bijwerken, kaartopslag, bronvermelding |

## Routes voor lopers

De routezoeker is die van Haaik ([hoe die werkt](../haaik/docs/MOOIE-ROUTES.md)), met een loopprofiel (`Taste.run`):

- Trappen tellen vier keer zo zwaar: omlopen is dan meestal beter.
- **Onverhard** of **Verhard**: een van beide, of geen als het niet uitmaakt. Je keuze wordt onthouden.
- De verwachte tijd komt uit je laatste tien trainingen van minstens 1,5 km; tot dan 6:30 per km. Een meter klimmen telt als acht meter vlak.

## Evolutie

**Trainingen**, **Bekijk je evolutie**: VO₂max, meter per hartslag, tempo (ook omgerekend naar vlak), hartslag, herstel, drift, belasting, cadans, paslengte, verschil links-rechts, schommeling, landing, armzwaai, grondcontact en op en neer. Wat nooit gemeten werd, staat er niet: op de OnePlus Watch 3 zijn dat grondcontact en op en neer.

- Per meting: je laatste vier weken naast de vier ervoor (minstens twee trainingen in elk), en een grafiek over 3 maanden, een jaar of alles.
- Trainingen onder tien minuten of een kilometer tellen niet mee. Intervallen enkel bij belasting, herstel en wat de bewegingssensoren meten.
- VO₂max is hier altijd de schatting uit tempo en hartslag, zodat oude en nieuwe trainingen vergelijkbaar zijn.
- De regels staan in `gedeeld/…/plan/Trends.kt`.

**Tempo op de kaart**: licht is traag, donker is snel, verdeeld over jouw eigen bereik in die training. Trainingen van voor 0.6 hebben geen tijd per punt; die krijgen een kleur per kilometer.

## Meldingen

Alles staat op een plek, bij **Meldingen**, te openen vanuit **Instellingen** en **Horloge**: herinneringen op de gsm, en wat het horloge tijdens het lopen zegt (hartslag, stukken, tempo, afslagen, elke kilometer, stem). *Elke kilometer* staat standaard uit.

## Bijwerken

Bij **Instellingen** (tandwiel), **Corunner bijwerken** staat de versie van de gsm-app, met de knop **Zoek een nieuwe versie** (vanaf 0.6.1). De gsm downloadt en installeert zelf; de eerste keer vraagt Android of Corunner apps mag installeren.

- De app kijkt enkel als je op de knop tikt.
- Van 0.6.0 of ouder: download `corunner-gsm-….apk` bij de [releases](https://github.com/Klaasvdb/corunner/releases) en open het bestand.
- Horloge, vanaf 0.6.0: op het horloge zelf bij **Instellingen**, onderaan **Zoek een nieuwe versie**. Het horloge downloadt en installeert zelf, zie [WERKING.md](WERKING.md#bijwerken-op-het-horloge-sinds-06).
- Horloge, voor de eerste keer of van een oudere versie: `corunner-horloge-….apk` vanaf een computer, via draadloze foutopsporing. Op de Unraid-server doet `tools/horloge.sh installeer` dat, met de nieuwste APK die daar gebouwd is.
- Werk beide samen bij.

## Trainingen van het horloge

- Na elke training zet het horloge een pakket klaar (Data Layer, over bluetooth). Het gaat vanzelf over zodra de gsm in de buurt is, ook als de app dicht is.
- Bij het openen van **Trainingen** vraagt de gsm wat er nog ontbreekt, dus ook oudere trainingen.
- De gsm bewaart alles, het horloge de laatste honderd. Wat je op de gsm wist, komt niet terug.
- Horloge en gsm praten enkel met elkaar als beide APK's hetzelfde id en dezelfde sleutel hebben; `tools/bouw.sh` zorgt daarvoor.
- Een demo-training blijft op het horloge.
- **Plak aan elkaar**: ligt er minder dan twee uur tussen twee trainingen, dan kun je er bij een van beide één van maken (`JoinRuns`). De tijd ertussen telt niet als looptijd, en de kilometers worden over de naad heen opnieuw geteld. Op het horloge blijven het er twee.

## Wat uit Haaik komt

`haaik/` is een git-submodule; `:core` daaruit wordt mee gebouwd. De branch `corunner` bevat onze kleine aanpassingen: het loopprofiel en een instelbare naam (`Brand`).
De schermen `MapBox`, `Discover`, `Theme` en `OfflineMaps` zijn kopieën, aangepast aan lopen. `MapBox` is op de naamgeving na gelijk gebleven, zodat verbeteringen makkelijk over te nemen zijn.
