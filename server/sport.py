#!/usr/bin/env python3
"""Corunner op je eigen server: bewaart je schema, trainingen en routes, zodat een nieuwe gsm alles terugkrijgt.

Alleen de Python-standaardbibliotheek. Alles staat in $SPORT_DATA/sport.db, met een kopie per dag in backup/.

Twee soorten bezoek:
  /api/koppel/start, /api/koppel/status en /api/sync   de gsm-app; geen login, wel een eigen sleutel per telefoon
  al de rest                                            jij in de browser, ACHTER de login van je proxy (Remote-User)
De proxy moet Remote-User wissen op de eerste drie paden, en op de rest enkel zelf invullen.
"""
import datetime, hashlib, json, os, re, secrets, sqlite3, threading, time
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

DATA = os.environ.get("SPORT_DATA", "/data")
HIER = os.path.dirname(os.path.abspath(__file__))
SOORTEN = {"schema", "training", "route", "oefeningen"}
CODETEKENS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"  # geen 0/O en 1/I/L
GELDIG = 600
MAX_IN = 12_000_000
MAX_STUK = 3_000_000
PAGINA_BYTES = 4_000_000
ID = re.compile(r"^[A-Za-z0-9_-]{1,40}$")

slot = threading.Lock()
koppels = {}  # poll -> {code, tijd, sleutel}; enkel in het geheugen
pogingen = []  # tijdstippen van foute codes


def db():
    c = sqlite3.connect(os.path.join(DATA, "sport.db"), timeout=20)
    c.row_factory = sqlite3.Row
    c.execute("PRAGMA journal_mode=WAL")
    return c


def maak():
    os.makedirs(os.path.join(DATA, "backup"), exist_ok=True)
    with closing(db()) as c, c:
        c.executescript("""
            CREATE TABLE IF NOT EXISTS toestel(id TEXT PRIMARY KEY, wie TEXT NOT NULL, naam TEXT NOT NULL, hash TEXT UNIQUE NOT NULL, gemaakt INTEGER NOT NULL, laatst INTEGER NOT NULL DEFAULT 0);
            CREATE TABLE IF NOT EXISTS stuk(wie TEXT NOT NULL, soort TEXT NOT NULL, id TEXT NOT NULL, versie INTEGER NOT NULL, gewijzigd INTEGER NOT NULL, weg INTEGER NOT NULL, data TEXT, PRIMARY KEY(wie, soort, id));
            CREATE INDEX IF NOT EXISTS stuk_versie ON stuk(wie, versie);
            CREATE TABLE IF NOT EXISTS teller(id INTEGER PRIMARY KEY CHECK(id = 1), versie INTEGER NOT NULL);
            INSERT OR IGNORE INTO teller VALUES(1, 0);
        """)


def kopie():
    """Een kopie per dag, 60 dagen lang. Zo is een foute wijziging nog terug te draaien."""
    map_ = os.path.join(DATA, "backup")
    doel = os.path.join(map_, "sport-%s.db" % datetime.date.today().strftime("%Y%m%d"))
    if os.path.exists(doel):
        return
    with closing(db()) as c, closing(sqlite3.connect(doel + ".deel")) as uit:
        c.backup(uit)
    os.replace(doel + ".deel", doel)
    for oud in sorted(x for x in os.listdir(map_) if re.fullmatch(r"sport-\d{8}\.db", x))[:-60]:
        os.remove(os.path.join(map_, oud))


def hash_(sleutel):
    return hashlib.sha256(sleutel.encode()).hexdigest()


def opruimen():
    nu = time.time()
    for k in [k for k, v in koppels.items() if nu - v["tijd"] > GELDIG]:
        del koppels[k]
    pogingen[:] = [t for t in pogingen if nu - t < GELDIG]


class Fout(Exception):
    def __init__(self, code, tekst):
        super().__init__(tekst)
        self.code = code


def controleer(stukken):
    if not isinstance(stukken, list) or len(stukken) > 500:
        raise Fout(400, "geen geldige lijst")
    for s in stukken:
        if not isinstance(s, dict) or s.get("soort") not in SOORTEN or not isinstance(s.get("id"), str) or not ID.match(s["id"]):
            raise Fout(400, "onbekend stuk")
        if type(s.get("gewijzigd")) is not int or s["gewijzigd"] < 0:
            raise Fout(400, "tijdstip ontbreekt")
        if not s.get("weg") and (not isinstance(s.get("data"), dict) or len(json.dumps(s["data"])) > MAX_STUK):
            raise Fout(400, "gegevens ontbreken of zijn te groot")


def sync(wie, sinds, stukken):
    """Neemt over wat nieuwer is dan hier, en geeft terug wat er sinds [sinds] veranderde. Wissen laat een spoor na."""
    controleer(stukken)
    if type(sinds) is not int or sinds < 0:
        raise Fout(400, "sinds ontbreekt")
    grens = int(time.time() * 1000) + 60_000
    with slot:
        kopie()
        with closing(db()) as c, c:
            c.execute("BEGIN IMMEDIATE")
            versie = c.execute("SELECT versie FROM teller").fetchone()[0]
            if sinds > versie:
                sinds = 0  # de server werd teruggezet: alles opnieuw bekijken
            eigen = set()
            for s in stukken:
                weg = 1 if s.get("weg") else 0
                data = None if weg else json.dumps(s["data"], ensure_ascii=False, separators=(",", ":"), sort_keys=True)
                # Een klok die voorloopt mag latere wijzigingen niet voor altijd tegenhouden.
                tijd = min(s["gewijzigd"], grens)
                oud = c.execute("SELECT gewijzigd, weg, data FROM stuk WHERE wie=? AND soort=? AND id=?", (wie, s["soort"], s["id"])).fetchone()
                if oud and oud["weg"] == weg and oud["data"] == data:
                    continue
                if oud and oud["gewijzigd"] > tijd:
                    continue  # hier staat iets nieuwers; dat gaat zo meteen terug
                versie += 1
                eigen.add(versie)
                c.execute("INSERT OR REPLACE INTO stuk VALUES(?,?,?,?,?,?,?)", (wie, s["soort"], s["id"], versie, tijd, weg, data))
            c.execute("UPDATE teller SET versie=?", (versie,))
            uit, bytes_, tot, meer = [], 0, versie, False
            for r in c.execute("SELECT * FROM stuk WHERE wie=? AND versie>? ORDER BY versie", (wie, sinds)):
                if r["versie"] in eigen:
                    continue
                bytes_ += len(r["data"] or "")
                if uit and bytes_ > PAGINA_BYTES:
                    tot, meer = uit[-1]["versie"], True
                    break
                uit.append({"soort": r["soort"], "id": r["id"], "versie": r["versie"], "gewijzigd": r["gewijzigd"], "weg": bool(r["weg"]), "data": json.loads(r["data"]) if r["data"] else None})
    return {"versie": tot, "meer": meer, "stukken": uit}


class H(BaseHTTPRequestHandler):
    server_version = "sport"
    sys_version = ""
    timeout = 60

    def log_message(self, fmt, *a):
        # Zonder het deel na het vraagteken: daar staat bij het koppelen een geheim in.
        if not self.path.startswith("/gezond"):
            print("%s %s %s" % (self.command, urlparse(self.path).path, a[1] if len(a) > 1 else ""), flush=True)

    def stuur(self, code, body, typ="application/json; charset=utf-8", extra=None):
        if isinstance(body, (dict, list)):
            body = json.dumps(body, ensure_ascii=False)
        if isinstance(body, str):
            body = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", typ)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def json_in(self, hoogstens=10_000):
        try:
            n = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            n = -1
        if not 0 < n <= hoogstens:
            self.close_connection = True
            raise Fout(413, "te groot of leeg")
        try:
            d = json.loads(self.rfile.read(n))
        except ValueError:
            raise Fout(400, "ongeldige JSON")
        if not isinstance(d, dict):
            raise Fout(400, "ongeldige JSON")
        return d

    def wie(self):
        naam = (self.headers.get("Remote-User") or "").strip()[:60]
        if not naam:
            raise Fout(401, "meld je eerst aan")
        return naam

    def zelfde_plek(self):
        """Wijzigingen in de browser enkel vanaf deze pagina zelf."""
        o = self.headers.get("Origin")
        if not o or urlparse(o).netloc != self.headers.get("Host") or "application/json" not in (self.headers.get("Content-Type") or ""):
            raise Fout(403, "verkeerde oorsprong")

    def toestel(self):
        auth = self.headers.get("Authorization") or ""
        if not auth.startswith("Bearer "):
            raise Fout(401, "sleutel ontbreekt")
        with closing(db()) as c, c:
            r = c.execute("SELECT * FROM toestel WHERE hash=?", (hash_(auth[7:].strip()),)).fetchone()
            if not r:
                raise Fout(401, "niet meer gekoppeld")
            c.execute("UPDATE toestel SET laatst=? WHERE id=?", (int(time.time()), r["id"]))
        return r

    def veilig(self, doe):
        try:
            doe(urlparse(self.path).path)
        except Fout as f:
            self.stuur(f.code, {"fout": str(f)})
        except (BrokenPipeError, ConnectionResetError, TimeoutError):
            self.close_connection = True
        except Exception as e:
            print("fout: %r" % e, flush=True)
            self.stuur(500, {"fout": "er ging iets mis op de server"})

    def do_GET(self):
        self.veilig(self.get)

    def do_POST(self):
        self.veilig(self.post)

    def do_DELETE(self):
        self.veilig(self.delete)

    def get(self, p):
        if p == "/gezond":
            return self.stuur(200, "ok", "text/plain")
        if p == "/api/koppel/status":
            poll = (parse_qs(urlparse(self.path).query).get("poll") or [""])[0]
            with slot:
                opruimen()
                k = koppels.get(poll)
                if not k:
                    raise Fout(410, "verlopen")
                if not k["sleutel"]:
                    return self.stuur(200, {"wacht": True})
                del koppels[poll]
            return self.stuur(200, {"sleutel": k["sleutel"], "wie": k["wie"]})
        if p == "/":
            self.wie()
            with open(os.path.join(HIER, "index.html"), "rb") as f:
                return self.stuur(200, f.read(), "text/html; charset=utf-8", {
                    "Content-Security-Policy": "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'", "Referrer-Policy": "no-referrer"})
        if p == "/pagina.js":
            with open(os.path.join(HIER, "pagina.js"), "rb") as f:
                return self.stuur(200, f.read(), "text/javascript; charset=utf-8")
        if p == "/api/overzicht":
            wie = self.wie()
            with closing(db()) as c:
                t = [json.loads(r[0]) for r in c.execute("SELECT data FROM stuk WHERE wie=? AND soort='training' AND weg=0", (wie,))]
                routes = c.execute("SELECT COUNT(*) FROM stuk WHERE wie=? AND soort='route' AND weg=0", (wie,)).fetchone()[0]
                toestellen = [dict(r) for r in c.execute("SELECT id, naam, gemaakt, laatst FROM toestel WHERE wie=? ORDER BY gemaakt", (wie,))]
            t.sort(key=lambda x: -x.get("start", 0))
            return self.stuur(200, {"wie": wie, "toestellen": toestellen, "routes": routes, "trainingen": [{k: x.get(k) for k in ("start", "activeMs", "distanceM", "avgHr", "gevoel")} for x in t]})
        if p == "/api/export":
            wie = self.wie()
            with closing(db()) as c:
                alles = [{"soort": r["soort"], "id": r["id"], "data": json.loads(r["data"])} for r in c.execute("SELECT * FROM stuk WHERE wie=? AND weg=0", (wie,))]
            return self.stuur(200, {"formaat": "corunner/1", "stukken": alles}, extra={"Content-Disposition": 'attachment; filename="corunner-%s.json"' % datetime.date.today()})
        raise Fout(404, "niet gevonden")

    def post(self, p):
        if p == "/api/sync":
            wie = self.toestel()["wie"]
            d = self.json_in(MAX_IN)
            return self.stuur(200, sync(wie, d.get("sinds"), d.get("stukken")))
        if p == "/api/koppel/start":
            with slot:
                opruimen()
                if len(koppels) >= 20:
                    raise Fout(429, "te veel koppelpogingen, probeer het later opnieuw")
                code = "".join(secrets.choice(CODETEKENS) for _ in range(6))
                poll = secrets.token_urlsafe(24)
                koppels[poll] = {"code": code, "tijd": time.time(), "sleutel": None, "wie": None}
            return self.stuur(200, {"code": code, "poll": poll, "geldig": GELDIG})
        if p == "/api/koppel/bevestig":
            wie = self.wie()
            self.zelfde_plek()
            d = self.json_in()
            code = re.sub(r"[^A-Z0-9]", "", str(d.get("code", "")).upper())
            naam = str(d.get("naam", "")).strip()[:40] or "Gsm"
            with slot:
                opruimen()
                if len(pogingen) >= 20:
                    raise Fout(429, "te veel foute codes, wacht tien minuten")
                k = next((v for v in koppels.values() if not v["sleutel"] and secrets.compare_digest(v["code"], code)), None)
                if not k:
                    pogingen.append(time.time())
                    raise Fout(404, "die code ken ik niet, of ze is verlopen")
                sleutel = secrets.token_urlsafe(32)
                with closing(db()) as c, c:
                    c.execute("INSERT INTO toestel(id, wie, naam, hash, gemaakt) VALUES(?,?,?,?,?)", (secrets.token_hex(6), wie, naam, hash_(sleutel), int(time.time())))
                k.update(sleutel=sleutel, wie=wie)
            return self.stuur(200, {"ok": True})
        raise Fout(404, "niet gevonden")

    def delete(self, p):
        m = re.fullmatch(r"/api/toestel/([0-9a-f]{12})", p)
        if not m:
            raise Fout(404, "niet gevonden")
        wie = self.wie()
        self.zelfde_plek()
        with closing(db()) as c, c:
            c.execute("DELETE FROM toestel WHERE id=? AND wie=?", (m.group(1), wie))
        self.stuur(200, {"ok": True})


if __name__ == "__main__":
    maak()
    print("sport luistert op :8000", flush=True)
    ThreadingHTTPServer(("", 8000), H).serve_forever()
