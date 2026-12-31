"""python3 -m unittest server/test_sport.py"""
import http.client, json, os, tempfile, threading, time, unittest

os.environ["SPORT_DATA"] = tempfile.mkdtemp()
import sport


class Test(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        sport.maak()
        cls.s = sport.ThreadingHTTPServer(("127.0.0.1", 0), type("Stil", (sport.H,), {"log_message": lambda *a: None}))
        threading.Thread(target=cls.s.serve_forever, daemon=True).start()
        cls.poort = cls.s.server_port

    @classmethod
    def tearDownClass(cls):
        cls.s.shutdown()
        cls.s.server_close()

    def vraag(self, m, p, d=None, **kop):
        c = http.client.HTTPConnection("127.0.0.1", self.poort, timeout=10)
        kop = {k.replace("_", "-"): v for k, v in kop.items()}
        c.request(m, p, None if d is None else json.dumps(d), {"Content-Type": "application/json", **kop})
        r = c.getresponse()
        b = r.read()
        c.close()
        return r.status, json.loads(b) if "json" in r.getheader("Content-Type") else b

    def web(self, m, p, d=None, wie="ann"):
        return self.vraag(m, p, d, Remote_User=wie, Origin="http://127.0.0.1:%d" % self.poort)

    def koppel(self, wie):
        _, k = self.vraag("POST", "/api/koppel/start")
        self.assertEqual(self.vraag("GET", "/api/koppel/status?poll=" + k["poll"]), (200, {"wacht": True}))
        self.assertEqual(self.web("POST", "/api/koppel/bevestig", {"code": k["code"].lower(), "naam": "Test"}, wie)[0], 200)
        code, d = self.vraag("GET", "/api/koppel/status?poll=" + k["poll"])
        self.assertEqual((code, d["wie"]), (200, wie))
        self.assertEqual(self.vraag("GET", "/api/koppel/status?poll=" + k["poll"])[0], 410)  # een keer af te halen
        return d["sleutel"]

    def sync(self, sleutel, sinds, *stukken):
        return self.vraag("POST", "/api/sync", {"sinds": sinds, "stukken": list(stukken)}, Authorization="Bearer " + sleutel)

    def test_heen_en_terug(self):
        a, b, vreemd = self.koppel("ann"), self.koppel("ann"), self.koppel("bob")
        nu = int(time.time() * 1000)
        t = {"soort": "training", "id": "1", "gewijzigd": nu, "data": {"start": 1, "x": "é"}}
        s = {"soort": "schema", "id": "schema", "gewijzigd": nu, "data": {"v": 1}}
        code, r = self.sync(a, 0, t, s)
        self.assertEqual((code, r["stukken"], r["meer"]), (200, [], False))  # je eigen werk komt niet terug
        self.assertEqual(self.sync(a, r["versie"], t, s)[1], r)  # nog eens hetzelfde verandert niets
        d = self.sync(b, 0)[1]
        self.assertEqual({x["id"]: x["data"] for x in d["stukken"]}, {"1": t["data"], "schema": {"v": 1}})
        self.assertEqual(self.sync(vreemd, 0, {"soort": "oefeningen", "id": "oefeningen", "gewijzigd": nu, "data": {"lijst": []}})[0], 200)
        self.assertEqual([x["soort"] for x in self.sync(vreemd, 0)[1]["stukken"]], ["oefeningen"])  # en enkel het eigen
        # Wat ouder is, verliest; de nieuwere versie komt terug.
        old = self.sync(b, 0, {**s, "gewijzigd": nu - 5000, "data": {"v": 0}})[1]
        self.assertIn({"v": 1}, [x["data"] for x in old["stukken"]])
        # Wissen reist mee.
        self.sync(b, d["versie"], {"soort": "training", "id": "1", "gewijzigd": nu + 1, "weg": True})
        w = self.sync(a, r["versie"])[1]["stukken"]
        self.assertEqual([(x["id"], x["weg"], x["data"]) for x in w], [("1", True, None)])
        # Een teller die verder staat dan de server (teruggezette kopie) begint opnieuw.
        self.assertTrue(self.sync(a, 999_999)[1]["stukken"])
        self.assertTrue([x for x in os.listdir(os.path.join(sport.DATA, "backup")) if x.endswith(".db")])

    def test_in_stukken(self):
        k = self.koppel("cas")
        self.sync(k, 0, *[{"soort": "route", "id": "r%d" % i, "gewijzigd": 1, "data": {"i": i, "p": "x" * 1_500_000}} for i in range(5)])
        k2, sinds, alle, n = self.koppel("cas"), 0, [], 0
        while True:
            r = self.sync(k2, sinds)[1]
            alle += [x["id"] for x in r["stukken"]]
            sinds, n = r["versie"], n + 1
            if not r["meer"]:
                break
        self.assertEqual((sorted(alle), n > 1), (["r%d" % i for i in range(5)], True))

    def test_deur_dicht(self):
        self.assertEqual(self.vraag("POST", "/api/sync", {"sinds": 0, "stukken": []})[0], 401)
        self.assertEqual(self.sync("fout", 0)[0], 401)
        for p in ("/", "/api/overzicht", "/api/export"):
            self.assertEqual(self.vraag("GET", p)[0], 401)
        self.assertEqual(self.vraag("GET", "/../sport.py", Remote_User="ann")[0], 404)
        self.assertEqual(self.vraag("POST", "/api/koppel/bevestig", {"code": "AAAAAA"}, Remote_User="ann", Origin="https://elders.be")[0], 403)
        self.assertEqual(self.vraag("POST", "/api/koppel/bevestig", {"code": "AAAAAA"}, Remote_User="ann")[0], 403)
        k = self.koppel("dirk")
        for fout in ({"soort": "x"}, {"soort": "route", "id": "../a", "gewijzigd": 1, "data": {}}, {"soort": "route", "id": "a", "gewijzigd": True, "data": {}}, {"soort": "route", "id": "a", "gewijzigd": 1}):
            self.assertEqual(self.sync(k, 0, fout)[0], 400)
        toestel = self.web("GET", "/api/overzicht", wie="dirk")[1]["toestellen"][0]["id"]
        self.web("DELETE", "/api/toestel/" + toestel, wie="ann")
        self.assertEqual(self.sync(k, 0)[0], 200)  # van een ander blijf je af
        self.web("DELETE", "/api/toestel/" + toestel, wie="dirk")
        self.assertEqual(self.sync(k, 0)[0], 401)
        for _ in range(20):
            self.web("POST", "/api/koppel/bevestig", {"code": "000000"})
        self.assertEqual(self.web("POST", "/api/koppel/bevestig", {"code": "000000"})[0], 429)
        sport.pogingen.clear()


if __name__ == "__main__":
    unittest.main()
