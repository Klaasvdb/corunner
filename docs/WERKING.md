# Hoe Corunner werkt

Afgeleid uit versie 0.1.0 (oktober 2026). De broncode daarvan is verloren; de app is van het horloge gehaald,
gedecompileerd en in de emulator doorlopen. Schermafdrukken van het origineel staan in `origineel/`.

## Schermen

- **Start:** wat er vandaag op je schema staat, met een grote knop **Start** en je lus. Op een rustdag je week en de volgende training. Daaronder Vrij lopen, Mijn week, Lussen en Meer (eigen intervallen, muziek, metronoom, geschiedenis, instellingen).
- **Tegel** *Vandaag lopen*: hetzelfde naast je wijzerplaat. *Start* zoekt meteen gps en hartslag.
- **Lussen:** wat je gsm stuurde, met kaart. Tik of draai aan de kroon voor de volgende.
- **Voorbereiden:** zoekt gps en hartslag. *Start* begint, terugvegen annuleert.
- **Training**, pagina's naast elkaar (je begint op de tweede): bediening, hoofdscherm, kaart (als je een lus volgt, met je tempo), hartslag, cijfers, loopstijl, muziek.
  De roze ring toont hoever je bent in je loop of in dit stuk.
- **Ruststand (ambient):** zwart scherm met fase, uren:minuten, afstand en hartslag.
- **Einde:** cijfers, *Hoe voelde het?*, pijn, loopstijl, splits, zones en de route die op de kaart wordt afgespeeld, gekleurd naar je tempo (licht = snel; tik = schermvullend).

De regenboog is enkel een korte glans over de hoofdknop en het eindscherm. Hij toont nooit iets wat je moet weten.

## Wat het horloge meldt

| Melding | Wanneer |
|---|---|
| Rustiger | hartslag een halve minuut te hoog bij een rustige loop |
| Iets sneller / Iets trager | tempo wijkt duidelijk af in een snel stuk |
| Afslag | 2 trillingen links, 3 rechts |
| Van je lus | je loopt naast de lus, met de afstand erbij |
| Tijd zit erop | geplande tijd gelopen; je kunt gewoon doorlopen |
| Elke kilometer | standaard uit |

Aan en uit zetten doe je op de gsm.

## Regels

| Onderdeel | Regel |
|---|---|
| Schema | warming-up, dan N × (lopen, wandelen), dan cooling-down. De laatste keer wandelen vervalt als er een cooling-down is. |
| Standaard | 5:00 warming-up, 8 × 2:00 lopen / 1:00 wandelen, 5:00 cooling-down = 33:00 |
| Wissel | lopen: 3 lange trillingen, andere fase: 2; lange piep; de stem zegt fase, ronde en duur |
| Aftellen | piep en tril op 3, 2 en 1 seconden |
| Metronoom | 100-220 BPM, standaard 170, tikt enkel bij lopen tenzij "Ook tijdens wandelen" aan staat |
| Mee-tikken | gemiddelde van de laatste 8 tikken, vanaf 3; na 2 s stilte opnieuw |
| Zones | vanaf 50, 60, 70, 80 en 90 % van de maximale hartslag (standaard 190) |
| Hartslagalarm | trillen en stem, hoogstens elke 30 s |
| Tempo | gladgestreken (70 % oud, 30 % nieuw); onder 0,6 m/s geen tempo |
| Ronde per km | automatisch; tempo en hartslag door de stem als *Elke kilometer* aan staat |
| Bewaren | trainingen langer dan 30 s, de laatste 100; eerst volledig naar de opslag, zodat een lege batterij niets beschadigt |

De metingen (afstand, stappen, hartslag, gps, kcal) komen rechtstreeks van Health Services op het horloge.

### Loopstijl (sinds 0.6)

| Cijfer | Waar het vandaan komt |
|---|---|
| Cadans | getelde stappen gedeeld door de tijd. Het gemiddelde van Health Services klopte op de OnePlus Watch 3 niet: 39 bij een loop met 149 stappen per minuut. Oude trainingen worden bij het tonen vanzelf verbeterd |
| Paslengte | afstand gedeeld door stappen |
| Grondcontact, op en neer, VO₂max van het horloge | Health Services, als het horloge ze aan andere apps geeft. De OnePlus Watch 3 doet dat niet (nagekeken op 2026-12-29); ze staan dus nergens, en verschijnen vanzelf als een update dat verandert |
| VO₂max (schatting) | uit tempo en hartslag, zoals bij het niveau in het schema; vanaf tien minuten, niet bij intervallen |
| Verschil l/r | eigen meting met de bewegingssensor, zie hieronder |
| Schommeling | versnellingssensor: hoeveel de tijd tussen je stappen wisselt |
| Landing | versnellingssensor: hoe hard de landing tot in je pols trilt, in g |
| Armzwaai | gyroscoop: hoe snel je pols draait en hoe lang een zwaai duurt, in graden |
| Stijging, daling | luchtdruksensor, vanaf 1,5 m verschil; zonder die sensor de stijging van Health Services |
| Tempo op vlak | snelheid en helling, met de energiekost van Minetti (2002) |
| Hartslagherstel | hoeveel slagen je hartslag zakt in de minuut na een loop van minstens vijf minuten; blijf even staan |
| Hartslagdrift | hoeveel minder ver je komt per hartslag in de tweede helft; vanaf twintig minuten |
| Belasting | minuten per hartslagzone maal het nummer van de zone (Edwards) |

Landing, armzwaai, schommeling en verschil l/r hangen af van hoe je je horloge draagt. Ze zijn enkel met nagebootste bewegingen getest.

**Sensoren die we niet gebruiken**, en waarom:

| Sensor | Waarom niet |
|---|---|
| Zuurstof (SpO2), ECG | werken enkel als je stilzit; ECG vraagt ook een vinger op de knop |
| Ruwe polssignaal (PPG) | tijdens het lopen verstoord door beweging. In rust zou er hartslagvariatie uit te halen zijn; nog niet geprobeerd |
| Kompas, licht, aanraking | zeggen niets over je loop wat gps en hartslag niet al zeggen |

**Verschil links-rechts** (`StepBalance`): elke landing geeft een schokje tot in je pols. We vergelijken de tijd tussen de even en de oneven schokjes. 0% is even lange passen.

- Het zegt niet welke kant het is, en het is iets anders dan de balans in de app van OnePlus: die krijgen andere apps niet via Health Services.
- Getest met nagebootste bewegingen (ongeveer een procentpunt juist, ook bij veel armzwaai), nog niet naast een echte meting gelegd. Vergelijk dus enkel met jezelf.
- Wandelen telt niet mee. De bewegingssensor staat enkel aan tijdens het lopen.

Per tien seconden bewaart het horloge ook het **verloop** van elke meting, en bij elk gps-punt de tijd. Weigert het horloge een extra meting, dan start de training zonder. `logboek` toont welke extra metingen het horloge aanbiedt.

### Bijwerken op het horloge (sinds 0.6)

**Instellingen**, onderaan **Zoek een nieuwe versie** (`Updater.kt`, gedeeld met de gsm-app). Het horloge kijkt enkel als je erop tikt.

- De versies staan bij de [releases](https://github.com/Klaasvdb/corunner/releases) van deze repo. Het horloge leest er `versie.json` en haalt daarna de APK; de gsm leest het deel `gsm`.
- `tools/uitgeven.sh` kijkt de nieuwste APK's na; met `--publiceer` maakt het de release.
- Voor het installeren kijkt de app grootte, controlesom, versie en sleutel na. Android weigert een andere sleutel sowieso. Trainingen en instellingen blijven staan.
- Tijdens een training installeert ze niet: dat zou je training afbreken.
- Het horloge moet Corunner toestaan apps te installeren. `tools/horloge.sh installeer` zet dat aan; anders vraagt de knop het.

### Bewaking van de metingen (sinds 0.2.1)

In 0.1 vielen op het horloge na ongeveer een minuut alle metingen tegelijk stil, terwijl de klok doorliep (60 m in 30 minuten).
Op de emulator geeft het geforceerd stoppen van Health Services precies dat beeld; wat het op het horloge deed, is niet bekend.

- Na 15 s stilte vraagt de app wat klaarligt; weigert Health Services, dan begint meteen een nieuw deel.
- Na 25 s meldt ze zich opnieuw aan, na 40 s begint ze een nieuw deel. Klok, schema en totalen lopen door.
- De ruwe sensoren (versnelling, gyroscoop, luchtdruk) hebben hun eigen bewaking: na 15 s stilte melden we ze opnieuw aan, hoogstens om de 30 s (sinds 0.6.1). Tijdens het gat noteren we geen hoogte.
- Over het gat telt de rechte lijn tussen twee gps-punten mee; stappen uit het gat zijn weg.
- Stoppen lukt altijd: blijft de laatste meting uit, dan wordt na enkele seconden bewaard wat er is.
- Stoppen vraagt een veeg van links naar rechts, vanaf de knop tot het einde (sinds 0.6.1). Twee tikken volstonden vroeger, en regen of een natte mouw kan tikken. Voor een schermlezer blijft het een gewone actie.
- `files/logboek.txt` houdt bij wat er gebeurde, zonder plaatsen: `tools/horloge.sh logboek`.

## Anders dan in 0.1

- Het tempo van het spelende nummer opzoeken en op de metronoom zetten is weg. Muziek bedienen blijft.
- Een nieuwe training vlak na de vorige begon met de rondes, zones en route van die vorige. Opgelost.
- Een beschadigde geschiedenis wordt opzijgezet in plaats van overschreven.
- "Geen vaste sleutel" is opgelost: elke versie wordt met dezelfde sleutel ondertekend.
- Samenvatting: gemiddelde en maximale hartslag op aparte regels (liepen door elkaar). Ronde toont ook het totaal (3/8).
