# Synchroniseren met sport.klanke.be

`server/` is een klein programma (Python, SQLite, geen pakketten). Het bewaart je trainingen, routes, schema en oefeningen en toont een overzicht.
Alleen de gsm praat ermee; het horloge gaat via de gsm.

| | |
|---|---|
| Wat gaat mee | trainingen, bewaarde routes, schema met oordelen, oefeningen |
| Wat niet | vertrekpunten zoals *Thuis* |
| Wanneer | na een wijziging en bij het openen van de app, zodra er internet is |
| Twee keer gewijzigd | de laatste wijziging telt; wissen gaat ook mee |

## Koppelen

1. Gsm: **Instellingen**, **Koppel met je server**. Je krijgt een code van zes tekens, tien minuten geldig.
2. Open sport.klanke.be, log in met Authelia en vul de code in.
3. De gsm krijgt een eigen sleutel. De server bewaart daar enkel een vingerafdruk van.

Een toestel loskoppelen kan op de website. Wat al op de gsm staat, blijft.

## Zetten en bijwerken

```bash
server/start.sh        # bouwt en start de container sport op 127.0.0.1:8110
```

Gegevens: `/mnt/cache/system/docker/appdata/sport/data/`, met elke dag een kopie in `backup/` (60 dagen).

In de Caddyfile. De app heeft een eigen sleutel en mag langs Authelia; al de rest niet. `Remote-User` van buiten wordt weggegooid.

```
sport.klanke.be {
	import veilig
	@app path /api/koppel/start /api/koppel/status /api/sync
	handle @app {
		reverse_proxy sport:8000 {
			header_up -Remote-User
		}
	}
	handle {
		import authelia
		reverse_proxy sport:8000
	}
}
```

In Authelia hoort er een regel voor `sport.klanke.be` bij; zonder regel is alles geweigerd.

## Testen

```bash
cd server && python3 -m unittest test_sport
```
