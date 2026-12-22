import http.server, json, sys, tempfile, threading, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import guncelle as g

SAYFA = {}
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        kod, govde = SAYFA.get(self.path, (404, ""))
        if self.path == "/ref.m3u8" and self.headers.get("Referer") != "http://izinli/":
            kod = 403
        self.send_response(kod); self.end_headers(); self.wfile.write(govde.encode())
    def log_message(self, *a): pass

MEDYA = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts\n"

class T(unittest.TestCase):
    @classmethod
    def setUpClass(c):
        c.s = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=c.s.serve_forever, daemon=True).start()
        c.k = f"http://127.0.0.1:{c.s.server_port}"
    @classmethod
    def tearDownClass(c): c.s.shutdown(); c.s.server_close()

    def test_anahtar(self):
        self.assertEqual(g.anahtar("TRT 1 HD (1080p)"), g.anahtar("trt1"))
        self.assertEqual(g.anahtar("KANAL İSTANBUL"), g.anahtar("Kanal Istanbul"))
        self.assertNotEqual(g.anahtar("TRT 1"), g.anahtar("TRT 2"))

    def test_abonelik(self):
        self.assertTrue(g.abonelik_linki("http://x.com:80/ali/1234/55.ts"))
        self.assertTrue(g.abonelik_linki("http://x.com/get.php?username=a&password=b"))
        self.assertFalse(g.abonelik_linki("https://x.com/live/trt1/master.m3u8"))

    def test_sayfa(self):
        h = r'''<script>var a="https:\/\/c.com\/x\/m.m3u8?t=1\u0026y=2"; b='/canli/z.m3u8'</script>'''
        self.assertEqual(g.sayfadan_bul(h, "https://k.com/p"),
                         ["https://c.com/x/m.m3u8?t=1&y=2", "https://k.com/canli/z.m3u8"])

    def test_yayin_testi(self):
        SAYFA.update({"/ana.m3u8": (200, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nalt.m3u8\n"),
                      "/alt.m3u8": (200, MEDYA), "/html": (200, "<html>"), "/engel": (403, ""),
                      "/ref.m3u8": (200, MEDYA)})
        d = lambda y, **k: g.test_et({"url": self.k + y, **k}, 3)[0]
        self.assertEqual(d("/ana.m3u8"), "calisiyor")
        self.assertEqual(d("/html"), "olu")
        self.assertEqual(d("/yok"), "olu")
        self.assertEqual(d("/engel"), "belirsiz")
        self.assertEqual(d("/ref.m3u8"), "belirsiz")
        self.assertEqual(d("/ref.m3u8", referrer="http://izinli/"), "calisiyor")

    def test_bastan_sona(self):
        g.KOK = Path(tempfile.mkdtemp()); g.YAYIN = g.KOK / "yayin"; (g.KOK / "robot").mkdir()
        g.API = self.k + "/api/"
        kn = lambda i, u="TR", n=False: {"id": i, "name": i.split(".")[0], "country": u, "categories": ["news"], "is_nsfw": n, "closed": None}
        st = lambda i, y: {"channel": i, "url": self.k + y, "quality": "720p", "referrer": None, "user_agent": None}
        SAYFA.update({
            "/api/channels.json": (200, json.dumps([kn("A.tr"), kn("B.tr"), kn("C.de", "DE"), kn("D.tr"), kn("beIN.tr"), kn("N.tr", n=True)])),
            "/api/blocklist.json": (200, json.dumps([{"channel": "D.tr"}])),
            "/api/logos.json": (200, "[]"),
            "/api/streams.json": (200, json.dumps([st("A.tr", "/olu1"), st("A.tr", "/iyi.m3u8"), st("B.tr", "/olu2"),
                st("C.de", "/c"), st("D.tr", "/d"), st("beIN.tr", "/e"), st("N.tr", "/n")])),
            "/iyi.m3u8": (200, MEDYA)})
        (g.KOK / "robot/kaynaklar.json").write_text(json.dumps({
            "ayarlar": {"ulke": "TR", "es_zamanli_test": 4, "zaman_asimi_sn": 3, "kac_kez_olurse_cikar": 3, "kanal_basina_en_fazla_yedek": 5},
            "kaynaklar": [{"ad": "o", "tur": "iptv-org", "acik": True}, {"ad": "bozuk", "tur": "m3u", "adres": self.k + "/404", "acik": True}],
            "istenmeyen_kanallar": ["bein"]}))
        oku = lambda: json.loads((g.YAYIN / "kanallar.json").read_text())["kanallar"]
        self.assertEqual(g.calistir(), 0)
        self.assertEqual([k["ad"] for k in oku()], ["A", "B"])
        self.assertTrue(oku()[0]["kaynaklar"][0]["url"].endswith("/iyi.m3u8"))
        g.calistir(); g.calistir()
        self.assertEqual([k["ad"] for k in oku()], ["A"])          # B üç kez ölü: çıktı
        self.assertEqual(len(oku()[0]["kaynaklar"]), 1)
        SAYFA["/olu2"] = (200, MEDYA); g.calistir()
        self.assertEqual([k["ad"] for k in oku()], ["A", "B"])     # canlandı: geri geldi
        SAYFA["/api/streams.json"] = (500, "")
        self.assertEqual(g.calistir(), 1)
        self.assertEqual(len(oku()), 2)                             # kaynak çöktü: eski liste korundu
        self.assertEqual(len(g.m3u_oku((g.YAYIN / "kanallar.m3u").read_text())), 2)

    def test_kesif(self):
        g.KOK = Path(tempfile.mkdtemp()); g.YAYIN = g.KOK / "yayin"; (g.KOK / "robot").mkdir()
        g.API = self.k + "/kapi/"
        site = lambda i, s: {"id": i, "name": i.split(".")[0], "country": "TR", "categories": ["news"],
                              "is_nsfw": False, "closed": None, "website": self.k + s}
        SAYFA.update({
            "/kapi/channels.json": (200, json.dumps([site("Var.tr", "/x"), site("Sayfa.tr", "/s1"),
                                                     site("Cerceve.tr", "/s2"), site("Bos.tr", "/s3")])),
            "/kapi/blocklist.json": (200, "[]"), "/kapi/logos.json": (200, "[]"),
            "/kapi/streams.json": (200, json.dumps([{"channel": "Var.tr", "url": self.k + "/iyi.m3u8"}])),
            "/iyi.m3u8": (200, MEDYA),
            "/s1/canli-yayin": (200, '<script>src="/yayin1.m3u8"</script>'), "/yayin1.m3u8": (200, MEDYA),
            "/s2/canli": (200, '<iframe src="/oynatici"></iframe>'),
            "/oynatici": (200, "file: 'https://cdn.invalid/x.m3u8'"),
            "/s3/": (200, "<html>yayın yok</html>")})
        (g.KOK / "robot/kaynaklar.json").write_text(json.dumps({
            "ayarlar": {"ulke": "TR", "es_zamanli_test": 4, "zaman_asimi_sn": 3, "kac_kez_olurse_cikar": 3, "kanal_basina_en_fazla_yedek": 5},
            "kaynaklar": [{"ad": "o", "tur": "iptv-org", "acik": True}, {"ad": "k", "tur": "kesif", "acik": True}],
            "istenmeyen_kanallar": []}))
        g.calistir()
        k = {x["ad"]: x for x in json.loads((g.YAYIN / "kanallar.json").read_text())["kanallar"]}
        self.assertEqual(sorted(k), ["Cerceve", "Sayfa", "Var"])
        self.assertEqual(k["Sayfa"]["kaynaklar"][0]["referrer"], self.k + "/s1/canli-yayin")
        self.assertEqual(k["Cerceve"]["kaynaklar"][0]["url"], "https://cdn.invalid/x.m3u8")
        self.assertEqual(k["Cerceve"]["kaynaklar"][0]["referrer"], self.k + "/oynatici")
        kayit = json.loads((g.YAYIN / "kesif.json").read_text())
        self.assertEqual(kayit["Bos.tr"]["linkler"], [])
        SAYFA["/s3/"] = (200, "<html>hala yok</html>")
        g.calistir()   # boş site üç gün geçmeden yeniden taranmaz
        self.assertEqual(json.loads((g.YAYIN / "kesif.json").read_text())["Bos.tr"]["son"], kayit["Bos.tr"]["son"])


if __name__ == "__main__": unittest.main()
