# Het trainingsschema

Tab **Schema** op de gsm. De rekenregels staan in `gedeeld/…/plan/` en gebruiken geen internet of AI.

| Bestand | Wat |
|---|---|
| `Fitness.kt` | Niveau: kilometers per week, langste loop en conditie (VDOT, formules van Daniels en Gilbert) |
| `Planner.kt` | Maakt het schema |
| `Hills.kt` | Hoeveel hoogtemeters bij een training passen |
| `Coach.kt` | Koppelt trainingen aan het schema en doet voorstellen |
| `Familiar.kt` | Waar je de laatste twee maanden liep, voor afwisseling |
| `Weather.kt` | Leest de weersvoorspelling van Open-Meteo |
| `Air.kt` | Leest de luchtvoorspelling van Open-Meteo en geeft een lus een verkeerslabel |

## Waar je begint

Zijn er bruikbare trainingen van de laatste 120 dagen, dan komt je niveau daaruit. Anders vult de gebruiker het zelf in.

- **Kilometers per week**: de laatste zes weken, elke week terug telt 20% minder.
- **Langste loop**: na twee weken telt hij steeds minder mee.
- **Conditie**: tempo samen met hartslag, een training van drie weken geleden weegt half. Na tien dagen zonder lopen gaat er 0,25% per dag af.
- Metingen die niet van een loper kunnen zijn (sneller dan 2:30 of trager dan 15:00 per km) vallen weg.

## Tijd in plaats van afstand

Rustige en lange lopen gaan op **minuten**: je lichaam merkt hoe lang en hoe zwaar je loopt, niet hoeveel kilometer. De kilometers zijn een schatting ernaast, vooral om een lus te zoeken. Snelle trainingen blijven in stukken op tempo.

- Rustig is tot ongeveer 70% van je maximale hartslag. Boven 75% zegt het horloge *Rustiger* en vraagt het of je nog kunt praten.
- Een loop is nooit meer dan 10% langer dan je langste van de laatste dertig dagen.
- Een loop telt als gelopen vanaf 35% van de geplande tijd (of afstand). Een valse start streept dus niets weg.
- Een schema uit 0.4.0 wordt vanzelf omgezet.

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

## Oefeningen

Naast het lopen kun je eigen oefeningen in je schema zetten, bijvoorbeeld van je kinesist: **Schema → Aanpassen → Oefeningen**.

- Per oefening: hoeveel, waar je op let en hoe je ze later zwaarder maakt.
- Je kiest zelf de dagen. De app stelt er twee voor: liefst geen loopdag en niet de dag voor een snelle of lange loop (`Routine.suggest`).
- Ze staan tussen je lopen in de week, met dezelfde herinneringen. Doe je ze op een andere dag, dan telt dat voor die week.
- Bij een oefening kan een bewegend figuurtje staan dat ze voordoet. Tik erop om het stil te zetten.
- Ze staan los van het loopschema: een nieuw schema wist ze niet. Ze synchroniseren als eigen stuk (`oefeningen`).

### Een figuurtje maken

De beweging hoort bij je gegevens, niet bij de app: veld `beeld` van een oefening. `Motion.kt` rekent ze uit, `MotionView.kt` tekent ze. Een kapotte beweging wordt overgeslagen.

| Veld | Wat |
|---|---|
| `duur` | seconden per ronde |
| `beelden` | houdingen, elk met `op` (0 tot 1, wanneer), `heup`, `vl`/`vr` (enkels) en `hl`/`hr` (handen, vanaf de schouder); naar keuze `romp` (graden voorover), `romplengte`, `tl`/`tr` (voet draaien) en `kl`/`kr` (knieën) |
| `vooruit`, `spiegel` | afstand per ronde; tweede helft met links en rechts verwisseld |
| `breed`, `gelijk` | van voren gezien; beide benen even donker |
| `vast` | `l`, `r` of `lr`: die hand blijft op een vaste plek |
| `gewicht`, `rekker`, `blok`, `lijn`, `kader` | gewicht in een hand, elastiek tussen de bovenbenen, opstapje, paal, en wat in beeld komt |

Maten zijn ongeveer procenten van je lengte, met de grond op 0. Het figuurtje kijkt naar rechts.

## Lussen

Een lus zoeken gebeurt op verzoek, vanuit een training. De afstand staat dan klaar.

- Rustige en lange lopen volgen je gewone voorkeur (bos, onverhard…). Snelle trainingen krijgen harde ondergrond. Hoogte: zie hierboven.
- Lussen die je onlangs liep of die meer dan een kwart kilometer afwijken, zakken in de lijst.
- **Vertrek** kies je zelf: *Van thuis*, *Eerst fietsen* (hoogstens 2 tot 8 km, de app zoekt een mooie plek of jij tikt er een aan) of *Andere plek*. Dat geldt ook bij zelf tekenen.
- Vertrek je niet met de fiets, dan zoekt de app toch even verder. Is er binnen de ingestelde afstand (standaard 5 km) een duidelijk groenere lus, dan vraagt ze of je die wilt zien.
- De fietsafstand is een schatting: de rechte lijn plus 30%. De weg erheen krijg je van je eigen navigatie-app.
- Bij elke lus staat hoeveel druk verkeer er in de buurt is: weinig (onder 15% van de lus), af en toe, of veel (vanaf 30%). Dat komt uit de kaart: binnen zo'n 40 m van een grotere weg of 240 m van een snelweg. Het is geen luchtmeting.
- De lus die je kiest, gaat meteen naar je horloge.

## Weer en lucht

Bij een training van de komende week staan het weer en de luchtkwaliteit tussen 7 en 22 uur. Waarschuwingen komen ook in de herinnering.

- **Lucht**: het woord (goed tot zeer slecht) volgt de Europese luchtindex op het slechtste uur.
- **Ozon** vanaf 150 µg/m³: loop liever 's ochtends. Vanaf 180, de officiële informatiedrempel, staat er "zeer veel".
- **Fijn stof** (PM2.5) vanaf 35 µg/m³: kies een ander uur, of verzet je loop.
- De lucht is maar ongeveer vier dagen vooruit bekend. Is een dag niet volledig bekend, dan staat er "nog niet bekend".
- De voorspelling geldt voor een vak van ongeveer 11 km, niet voor je straat.
- Een kaart van de lucht per straat zit bewust niet in de lusmaker. Die mijdt drukke wegen al: in een proef rond Leuven werd een route er maar 1 tot 2% schoner van.

## Horloge

De gsm zet twee weken trainingen klaar (`/schema`, Data Layer) en stuurt gekozen lussen met hun kaart (`/route/`). Zie [WERKING.md](WERKING.md).

## Privacy

Schema, oefeningen, oordelen en vertrekpunten blijven op de gsm, tenzij je synchroniseren aanzet ([SERVER.md](SERVER.md)). Vertrekpunten gaan nooit mee, ook niet in de Google-back-up; bewaarde routes wel. Open-Meteo (weer en lucht) krijgt je plaats afgerond op ongeveer 10 km. Overpass en de kaartdienst zien het gebied waarin je zoekt.
