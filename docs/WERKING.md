# Hoe Corunner werkt

Afgeleid uit versie 0.1.0 (oktober 2026). De broncode daarvan is verloren; de app is van het horloge gehaald,
gedecompileerd en in de emulator doorlopen. Schermafdrukken van het origineel staan in `origineel/`.

## Schermen

- **Start:** Vrij lopen, Intervallen, Schema, Metronoom, Muziek, Geschiedenis, Instellingen.
  Tijdens een training staat bovenaan enkel "Terug naar training".
- **Voorbereiden:** zoekt gps en hartslag. *Start* begint, terugvegen annuleert.
- **Training**, vijf pagina's naast elkaar (je begint op de tweede):
  1. Bediening: pauze, ronde, metronoom aan/uit en ±1 BPM, stop (met bevestiging).
  2. Hoofdscherm: fase met aftelklok en gekleurde ring, tijd, afstand, tempo, hartslag, cadans.
  3. Hartslag met zone, gemiddelde en maximum.
  4. Cijfers: gemiddelden, kcal, stappen, stijging, hoogte, laatste ronde.
  5. Muziek.
- **Ruststand (ambient):** zwart scherm met fase, uren:minuten, afstand en hartslag.
- **Samenvatting en geschiedenis:** cijfers, splits, zones en de route die op de kaart wordt afgespeeld (tik = schermvullend).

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
| Ronde per km | automatisch, met tempo en hartslag door de stem |
| Bewaren | trainingen langer dan 30 s, de laatste 100 |

De metingen (afstand, stappen, hartslag, gps, kcal) komen rechtstreeks van Health Services op het horloge.

### Bewaking van de metingen (sinds 0.2.1)

In 0.1 vielen op het horloge na ongeveer een minuut alle metingen tegelijk stil, terwijl de klok doorliep (60 m in 30 minuten).
Op de emulator geeft het geforceerd stoppen van Health Services precies dat beeld; wat het op het horloge deed, is niet bekend.

- Na 15 s stilte vraagt de app wat klaarligt; weigert Health Services, dan begint meteen een nieuw deel.
- Na 25 s meldt ze zich opnieuw aan, na 40 s begint ze een nieuw deel. Klok, schema en totalen lopen door.
- Over het gat telt de rechte lijn tussen twee gps-punten mee; stappen uit het gat zijn weg.
- Stoppen lukt altijd: blijft de laatste meting uit, dan wordt na enkele seconden bewaard wat er is.
- `files/logboek.txt` houdt bij wat er gebeurde, zonder plaatsen: `tools/horloge.sh logboek`.

## Anders dan in 0.1

- Het tempo van het spelende nummer opzoeken en op de metronoom zetten is weg. Muziek bedienen blijft.
- Een nieuwe training vlak na de vorige begon met de rondes, zones en route van die vorige. Opgelost.
- Een beschadigde geschiedenis wordt opzijgezet in plaats van overschreven.
- "Geen vaste sleutel" is opgelost: elke versie wordt met dezelfde sleutel ondertekend.
- Samenvatting: gemiddelde en maximale hartslag op aparte regels (liepen door elkaar). Ronde toont ook het totaal (3/8).
