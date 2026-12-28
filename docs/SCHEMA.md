# Het trainingsschema

Tab **Schema** op de gsm. De rekenregels staan in `gedeeld/…/plan/` en gebruiken geen internet of AI.

| Bestand | Wat |
|---|---|
| `Fitness.kt` | Niveau: kilometers per week, langste loop en conditie (VDOT, formules van Daniels en Gilbert) |
| `Planner.kt` | Maakt het schema |
| `Hills.kt` | Hoeveel hoogtemeters bij een training passen |
| `Coach.kt` | Koppelt trainingen aan het schema en doet voorstellen |
| `Familiar.kt` | Waar je de laatste twee maanden liep, voor afwisseling |
| `Weather.kt` | Leest de voorspelling van Open-Meteo |

## Waar je begint

Zijn er bruikbare trainingen van de laatste 120 dagen, dan komt je niveau daaruit. Anders vult de gebruiker het zelf in.

- **Kilometers per week**: de laatste zes weken, elke week terug telt 20% minder.
- **Langste loop**: na twee weken telt hij steeds minder mee.
- **Conditie**: tempo samen met hartslag, een training van drie weken geleden weegt half. Na tien dagen zonder lopen gaat er 0,25% per dag af.
- Metingen die niet van een loper kunnen zijn (sneller dan 2:30 of trager dan 15:00 per km) vallen weg.

## Regels

- Hoogstens ongeveer 8% (of 0,8 km) per week erbij, elke vierde week een kwart minder.
- De lange loop groeit hoogstens 10% (of 0,7 km) per week en duurt nooit langer dan drie uur.
- Eén snelle training per week, twee vanaf vijf loopdagen en 30 km. Niet in de eerste week, niet onder 12 km per week, en nooit twee dagen na elkaar.
- Afbouwen: een week tot 12 km, twee tot een halve marathon, drie voor langer. De dag voor een wedstrijd is rust.
- Tussenwedstrijd: rust de dag ervoor en erna, en de week erna geen snelle training.
- Wie nog geen 3 km loopt, begint met afwisselend lopen en wandelen.
- Zonder wedstrijd duurt een schema acht weken.

`PlanTest.elkSchemaIsVeilig` controleert dit voor 1200 combinaties van afstand, tijd, dagen en niveau.

## Hoogtemeters

Je vult de hoogtemeters van je wedstrijd in; leeg telt als vlak.

| Parcours | Rustige en lange lopen | Snelle trainingen |
|---|---|---|
| Vlak (onder 8 m per km) | geen steile klimmen | zo vlak mogelijk |
| Glooiend (8 tot 15) | geleidelijk meer klimwerk, geen steile klimmen | zo vlak mogelijk |
| Heuvelachtig (vanaf 15) | geleidelijk meer klimwerk, steil mag | intervallen worden herhalingen bergop op gevoel; tempolopen blijven vlak |

- Steil is minstens 5% bergop over 150 m, gemeten op afgevlakte hoogte. De bron heeft een punt per 24 m: een heel kort steil stukje kan ontsnappen.
- **Steile klimmen toelaten** kan voor het hele schema of voor een enkele zoektocht.
- Het klimwerk groeit van 40% van je wedstrijd naar alles, twee weken vooraf. De laatste week weinig.
- Verwachte tijd en wedstrijdtempo rekenen klimmen om naar extra vlakke meters (2 tot 10 per meter stijgen). Dat is een schatting.
- Steile paden worden al bij het zoeken duurder. Is er toch geen lus zonder steile klim, dan zegt de app dat.
- Zonder wedstrijd letten alleen snelle trainingen en loop-wandeltrainingen op hoogte.

## Voorstellen

Er verandert niets zonder goedkeuring. In deze volgorde:

1. **Pijn**: drie dagen rust, dan een week 30% en een week 15% korter, zonder snelle training.
2. **Drie trainingen gemist**: schema opnieuw vanaf wat je nu kunt. Niets wordt ingehaald.
3. **Twee van de laatste drie zwaar**, of twee rustige lopen met lang een hoge hartslag: een week zonder snelle training, 15% korter.
4. **Lange loop gemist**: een of twee dagen opschuiven als dat past.
5. **Drie keer licht**: iets sneller en iets meer.
6. **Ander niveau** gemeten dan waarmee het schema gemaakt is: tempo's bijstellen.

## Lussen

Een lus zoeken gebeurt op verzoek, vanuit een training. De afstand staat dan klaar.

- Rustige en lange lopen volgen je gewone voorkeur (bos, onverhard…). Snelle trainingen krijgen harde ondergrond. Hoogte: zie hierboven.
- Lussen die je onlangs liep of die meer dan 5% afwijken, zakken in de lijst.
- **Eerst fietsen**: is er binnen de ingestelde afstand (standaard 5 km) een duidelijk groenere lus, dan vraagt de app of je die wilt zien. Het vertrekpunt gaat naar je eigen navigatie-app.

## Horloge

De gsm zet de trainingen van de komende week klaar (`/schema`, Data Layer). Het horloge toont die van vandaag bovenaan, volgt de stukken met trillingen en stem, en waarschuwt bij rustige lopen als je hartslag een halve minuut te hoog is. Na afloop vraagt het hoe het voelde.
De gekozen lus staat nog niet op het horloge.

## Privacy

Schema, oordelen en vertrekpunten blijven op de gsm. Vertrekpunten gaan niet mee in de Google-back-up; bewaarde routes wel. Open-Meteo krijgt je plaats afgerond op ongeveer 10 km. Overpass en de kaartdienst zien het gebied waarin je zoekt.
