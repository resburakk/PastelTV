#!/usr/bin/env python3
"""Pastel TV liste robotu.

Bul -> ayıkla -> test et -> öğren -> sırala -> yayınla.
Yalnızca Python standart kütüphanesini kullanır.
"""
import concurrent.futures as cf
import html
import json
import re
import socket
import sys
import time
import unicodedata
import urllib.error
import urllib.request
import urllib.robotparser
from pathlib import Path
from urllib.parse import urljoin, urlsplit

KOK = Path(__file__).resolve().parent.parent
YAYIN = KOK / "yayin"
API = "https://iptv-org.github.io/api/"
UA = "Mozilla/5.0 (Linux; Android 14) PastelTV/1.0"
GUN = 86400

GRUPLAR = {
    "news": "Haber", "sports": "Spor", "kids": "Çocuk", "animation": "Çocuk",
    "music": "Müzik", "movies": "Film", "series": "Dizi", "documentary": "Belgesel",
    "education": "Eğitim", "religious": "Dini", "business": "Ekonomi",
    "culture": "Kültür", "lifestyle": "Yaşam", "entertainment": "Eğlence",
    "general": "Genel", "legislative": "Resmi", "weather": "Hava",
}


# ---------- Ağ ----------
def indir(url, basliklar=None, en_fazla=60_000_000, sure=30):
    istek = urllib.request.Request(url, headers={"User-Agent": UA, **(basliklar or {})})
    with urllib.request.urlopen(istek, timeout=sure) as y:
        return y.read(en_fazla), y.geturl(), y.headers.get("Content-Type", "")


def indir_json(ad):
    return json.loads(indir(API + ad)[0])


# ---------- Ayrıştırma ----------
def anahtar(ad):
    """'TRT 1 HD (1080p)' ile 'trt1' aynı kanal sayılsın."""
    s = re.sub(r"\(.*?\)|\[.*?\]", " ", ad.replace("İ", "i").replace("I", "i").lower())
    s = s.replace("ı", "i")
    s = "".join(c for c in unicodedata.normalize("NFKD", s) if not unicodedata.combining(c))
    s = re.sub(r"\b(hd|fhd|uhd|sd|4k|1080p?|720p?|576p?|480p?|canli|izle)\b", " ", s)
    return re.sub(r"[^a-z0-9]+", "", s)


def temiz_ad(ad):
    ad = re.sub(r"\[.*?\]|\(\s*\d{3,4}[pi]\s*\)", " ", ad)
    return re.sub(r"\s+", " ", ad.replace("Ⓢ", "").replace("Ⓖ", "")).strip()


def m3u_oku(metin):
    sonuc, bilgi = [], None
    for satir in metin.splitlines():
        satir = satir.strip()
        if satir.startswith("#EXTINF"):
            oz = dict(re.findall(r'([\w-]+)="([^"]*)"', satir))
            govde = re.sub(r'[\w-]+="[^"]*"', "", satir)
            bilgi = {
                "ad": temiz_ad(govde.split(",", 1)[1] if "," in govde else ""),
                "logo": oz.get("tvg-logo", ""), "grup": oz.get("group-title", ""),
                "referrer": oz.get("http-referrer"), "ua": oz.get("http-user-agent"),
            }
        elif bilgi and satir.lower().startswith("#extvlcopt:"):
            k, _, v = satir[11:].partition("=")
            if k.lower() == "http-referrer":
                bilgi["referrer"] = v
            elif k.lower() == "http-user-agent":
                bilgi["ua"] = v
        elif satir and not satir.startswith("#"):
            if bilgi and bilgi["ad"] and satir.startswith(("http://", "https://")):
                sonuc.append({**bilgi, "url": satir, "kalite": 0})
            bilgi = None
    return sonuc


def sayfadan_bul(metin, taban):
    """HTML veya gömülü JavaScript içindeki .m3u8 / .m3u adreslerini çıkarır."""
    metin = html.unescape(metin).replace("\\/", "/").replace("\\u0026", "&")
    ham = re.findall(r"""(?:https?:)?//[^\s"'<>\\]+?\.m3u8?(?:\?[^\s"'<>\\]*)?""", metin)
    ham += re.findall(r"""["'](/[^\s"'<>\\/][^\s"'<>\\]*?\.m3u8?(?:\?[^\s"'<>\\]*)?)["']""", metin)
    return list(dict.fromkeys(urljoin(taban, u) for u in ham))


# ---------- Bulma ----------
_API = {}


def api(ad):
    """Aynı çalışmada aynı dosyayı bir kez indirir."""
    if ad not in _API:
        _API[ad] = indir_json(ad)
    return _API[ad]


def logo_haritasi():
    if "_logo" not in _API:
        logolar = {}
        for l in api("logos.json"):
            # Telefon SVG göstermiyor, bu yüzden diğer biçimler önce gelir.
            puan = (l.get("format") != "SVG", bool(l.get("in_use")), l.get("feed") is None)
            if l["channel"] not in logolar or puan > logolar[l["channel"]][0]:
                logolar[l["channel"]] = (puan, l["url"])
        _API["_logo"] = {k: v[1] for k, v in logolar.items()}
    return _API["_logo"]


def ulke_kanallari(ayar):
    """Ülkenin yayında olan, engellenmemiş bütün kanalları (linki olmasa da)."""
    engelli = {b["channel"] for b in api("blocklist.json")}
    return {k["id"]: k for k in api("channels.json")
            if k["country"] == ayar["ulke"] and k["id"] not in engelli
            and not k.get("is_nsfw") and not k.get("closed")}


def kategori(k):
    return next((GRUPLAR[c] for c in k.get("categories") or [] if c in GRUPLAR), "Genel")


def kaynak_iptv_org(ayar):
    kanallar, logolar = ulke_kanallari(ayar), logo_haritasi()
    for s in api("streams.json"):
        k = kanallar.get(s.get("channel"))
        if not k:
            continue
        kalite = re.match(r"\d+", s.get("quality") or "")
        yield {"ad": k["name"], "grup": kategori(k), "logo": logolar.get(k["id"], ""),
               "url": s["url"], "referrer": s.get("referrer"), "ua": s.get("user_agent"),
               "kalite": int(kalite.group()) if kalite else 0}


def kaynak_m3u(k):
    for x in m3u_oku(indir(k["adres"])[0].decode("utf-8", "replace")):
        if k.get("grup_filtresi") and not re.search(k["grup_filtresi"], x["grup"], re.I):
            continue
        # Ülke adı kategori değildir; kategori başka kaynaktan ya da elle gelir.
        x["grup"] = k.get("grup") or ("Genel" if k.get("grup_filtresi") else x["grup"] or "Genel")
        yield x


_ROBOTS = {}


def robots_izni(adres):
    p = urlsplit(adres)
    kok = f"{p.scheme}://{p.netloc}"
    if kok not in _ROBOTS:
        rp = urllib.robotparser.RobotFileParser()
        try:
            rp.parse(indir(kok + "/robots.txt", sure=8)[0].decode("utf-8", "replace").splitlines())
        except Exception:
            rp = None
        _ROBOTS[kok] = rp
    rp = _ROBOTS[kok]
    return rp is None or rp.can_fetch(UA, adres)


def kaynak_sayfa(k):
    if not robots_izni(k["adres"]):
        raise RuntimeError("site robotlara izin vermiyor (robots.txt)")
    ham, son, _ = indir(k["adres"], en_fazla=5_000_000)
    for u in sayfadan_bul(ham.decode("utf-8", "replace"), son)[:20]:
        if urlsplit(u).path.lower().endswith(".m3u"):
            yield from kaynak_m3u({"adres": u, "grup": k.get("grup")})
        elif k.get("kanal"):
            yield {"ad": k["kanal"], "grup": k.get("grup", "Genel"), "logo": k.get("logo", ""),
                   "url": u, "referrer": k["adres"], "ua": None, "kalite": 0}


def abonelik_linki(url):
    """Kullanıcı adı/şifre taşıyan satılık IPTV hesabı linkleri."""
    p = urlsplit(url)
    if re.search(r"username=.*password=", p.query, re.I):
        return True
    return bool(re.fullmatch(r"/(live/)?[^/]+/[^/]+/\d+(\.ts)?", p.path))



# ---------- Keşif: linki olmayan kanalların kendi sitesini gezmek ----------
YOLLAR = ["canli-yayin", "canli", "canli-izle", "canli-yayin-izle", "live", ""]


def sayfa_tara(adres, iframe_izle=True):
    """Sayfadaki yayın adreslerini (adres, referrer) olarak döner. Oynatıcı
    başka bir sayfada (iframe) ise bir kat içeri de bakar."""
    if not robots_izni(adres):
        return []
    ham, son, tur = indir(adres, en_fazla=3_000_000, sure=8)
    if tur and not re.search(r"html|text|javascript", tur):
        return []
    metin = ham.decode("utf-8", "replace")
    bulunan = [(u, son) for u in sayfadan_bul(metin, son)]
    if not bulunan and iframe_izle:
        for ifr in re.findall(r"""<iframe[^>]+src=["']([^"']+)""", metin, re.I)[:4]:
            u = urljoin(son, html.unescape(ifr))
            if u.startswith("http"):
                try:
                    bulunan += sayfa_tara(u, False)
                except Exception:
                    pass
    return bulunan


def site_kesfet(site):
    kok = site.rstrip("/")
    for yol in YOLLAR:
        try:
            linkler = sayfa_tara(f"{kok}/{yol}" if yol else kok + "/")
        except Exception:
            continue
        linkler = [(u, r) for u, r in linkler if not abonelik_linki(u)]
        if linkler:
            return list(dict.fromkeys(linkler))[:3]
    return []


def kesif(yapi, kanallar, kayit, simdi):
    """Kayıtta olup listede olmayan kanallar için sitelerini gezer."""
    ayar = yapi["ayarlar"]
    desen = re.compile("|".join(yapi["istenmeyen_kanallar"]) or r"(?!)", re.I)
    logolar = logo_haritasi()
    adaylar = [k for k in ulke_kanallari(ayar).values()
               if k.get("website") and anahtar(k["name"]) not in kanallar and not desen.search(k["name"])]

    def gerekli(k):
        e = kayit.get(k["id"])
        # Bulunan linkler kısa ömürlü olabilir: her çalışmada yenile.
        # Bulunamayanlara üç günde bir yeniden bak.
        return not e or e["linkler"] or simdi - e["son"] > 3 * GUN

    taranacak = [k for k in adaylar if gerekli(k)]
    with cf.ThreadPoolExecutor(16) as havuz:
        for k, linkler in zip(taranacak, havuz.map(lambda k: site_kesfet(k["website"]), taranacak)):
            kayit[k["id"]] = {"son": simdi, "site": k["website"], "linkler": linkler}

    eklenen = 0
    for k in adaylar:
        for url, ref in (kayit.get(k["id"]) or {}).get("linkler", []):
            kn = kanallar.setdefault(anahtar(k["name"]), {"id": anahtar(k["name"]), "ad": k["name"],
                                     "grup": kategori(k), "logo": logolar.get(k["id"], ""), "kaynaklar": []})
            if url not in (y["url"] for y in kn["kaynaklar"]):
                kn["kaynaklar"].append({"url": url, "referrer": ref, "ua": None, "kalite": 0})
                eklenen += 1
    return len(adaylar), len(taranacak), eklenen


def topla(yapi):
    desen = re.compile("|".join(yapi["istenmeyen_kanallar"]) or r"(?!)", re.I)
    kanallar, gorulen, rapor = {}, set(), []
    for k in yapi["kaynaklar"]:
        if not k.get("acik") or k["tur"] == "kesif":
            continue
        try:
            liste = list({"iptv-org": lambda k: kaynak_iptv_org(yapi["ayarlar"]),
                          "m3u": kaynak_m3u, "sayfa": kaynak_sayfa}[k["tur"]](k))
        except Exception as h:
            rapor.append((k["ad"], 0, f"okunamadı: {h}"))
            continue
        eklenen = 0
        for x in liste:
            a = anahtar(x["ad"])
            if not a or x["url"] in gorulen or desen.search(x["ad"]) or abonelik_linki(x["url"]):
                continue
            gorulen.add(x["url"])
            kn = kanallar.setdefault(a, {"id": a, "ad": x["ad"], "grup": x["grup"], "logo": "", "kaynaklar": []})
            kn["logo"] = kn["logo"] or x["logo"] or ""
            if kn["grup"] == "Genel":
                kn["grup"] = x["grup"]
            kn["kaynaklar"].append({c: x.get(c) for c in ("url", "referrer", "ua", "kalite")})
            eklenen += 1
        rapor.append((k["ad"], eklenen, "tamam"))
    return kanallar, rapor


# ---------- Test ----------
def test_et(k, sure):
    """(durum, saniye, not) döner: calisiyor / belirsiz / olu.

    Robot Türkiye dışında çalışır. Bölge engeli gibi görünen hatalar "belirsiz"
    sayılır; son kararı telefondaki uygulama verir.
    """
    b = {}
    if k.get("referrer"):
        b["Referer"] = k["referrer"]
    if k.get("ua"):
        b["User-Agent"] = k["ua"]
    t = time.time()
    try:
        url = k["url"]
        for _ in range(3):
            veri, son, tur = indir(url, b, 200_000, sure)
            metin = veri[:200_000].decode("utf-8", "replace").lstrip("\ufeff \r\n")
            if not metin.startswith("#EXTM3U"):
                if tur.startswith("video/") or veri[:1] == b"\x47":
                    return "calisiyor", time.time() - t, "doğrudan video"
                return "olu", time.time() - t, "yayın değil"
            if "#EXT-X-STREAM-INF" not in metin:
                if "#EXTINF" in metin:
                    return "calisiyor", time.time() - t, "HLS"
                return "olu", time.time() - t, "boş liste"
            satirlar = metin.split("#EXT-X-STREAM-INF", 1)[1].splitlines()[1:]
            alt = next((s.strip() for s in satirlar if s.strip() and not s.startswith("#")), None)
            if not alt:
                return "olu", time.time() - t, "boş liste"
            url = urljoin(son, alt)
        return "belirsiz", time.time() - t, "çok katmanlı liste"
    except urllib.error.HTTPError as h:
        return ("olu" if h.code in (404, 410) else "belirsiz"), time.time() - t, f"HTTP {h.code}"
    except Exception as h:
        neden = getattr(h, "reason", h)
        olu = isinstance(neden, socket.gaierror) and neden.errno == socket.EAI_NONAME
        return ("olu" if olu else "belirsiz"), time.time() - t, type(neden).__name__


# ---------- Öğrenme ----------
def ogren(gecmis, url, durum, saniye, simdi):
    g = gecmis.setdefault(url, {"guven": 0.5, "sure": 5.0, "ust_uste_olu": 0, "test": 0})
    hedef = {"calisiyor": 1.0, "belirsiz": 0.5, "olu": 0.0}[durum]
    g["guven"] = round(g["guven"] * 0.7 + hedef * 0.3, 4)
    if durum == "calisiyor":
        g["sure"] = round(g["sure"] * 0.7 + saniye * 0.3, 2)
    g["ust_uste_olu"] = g["ust_uste_olu"] + 1 if durum == "olu" else 0
    g["test"] += 1
    g["durum"], g["son"] = durum, simdi
    return g


def puanla(g, k):
    p = g["guven"] * 100 - min(g["sure"], 10) * 1.5
    p += min(k.get("kalite") or 0, 1080) / 1080 * 8
    p += 3 if k["url"].startswith("https") else 0
    return round(p, 1)


# ---------- Yayınlama ----------
def m3u_yaz(kanallar):
    s = ["#EXTM3U"]
    for k in kanallar:
        y = k["kaynaklar"][0]
        ad = k["ad"].replace('"', "'")
        s.append(f'#EXTINF:-1 tvg-id="{k["id"]}" tvg-logo="{k["logo"]}" group-title="{k["grup"]}",{ad}')
        if y.get("referrer"):
            s.append(f'#EXTVLCOPT:http-referrer={y["referrer"]}')
        if y.get("ua"):
            s.append(f'#EXTVLCOPT:http-user-agent={y["ua"]}')
        s.append(y["url"])
    return "\n".join(s) + "\n"


def json_oku(yol, yoksa):
    try:
        return json.loads(yol.read_text("utf-8"))
    except (OSError, ValueError):
        return yoksa


def calistir():
    yapi = json.loads((KOK / "robot/kaynaklar.json").read_text("utf-8"))
    ayar, simdi = yapi["ayarlar"], int(time.time())
    YAYIN.mkdir(exist_ok=True)
    gecmis = json_oku(YAYIN / "hafiza.json", {})
    eski = json_oku(YAYIN / "kanallar.json", {}).get("kanallar", [])

    _API.clear(); _ROBOTS.clear()
    kanallar, rapor = topla(yapi)
    kayit = json_oku(YAYIN / "kesif.json", {})
    for k in yapi["kaynaklar"]:
        if k.get("acik") and k["tur"] == "kesif":
            try:
                aday, tarandi, eklenen = kesif(yapi, kanallar, kayit, simdi)
                rapor.append((k["ad"], eklenen, f"listede olmayan {aday} kanal, {tarandi} site tarandı"))
            except Exception as h:
                rapor.append((k["ad"], 0, f"okunamadı: {h}"))
    hepsi = [y for k in kanallar.values() for y in k["kaynaklar"]]
    with cf.ThreadPoolExecutor(ayar["es_zamanli_test"]) as havuz:
        sonuclar = list(havuz.map(lambda y: test_et(y, ayar["zaman_asimi_sn"]), hepsi))

    sayac = {"calisiyor": 0, "belirsiz": 0, "olu": 0}
    for y, (durum, sn, _) in zip(hepsi, sonuclar):
        sayac[durum] += 1
        g = ogren(gecmis, y["url"], durum, sn, simdi)
        y["durum"], y["puan"] = durum, puanla(g, y)
        y["cikar"] = g["ust_uste_olu"] >= ayar["kac_kez_olurse_cikar"]

    yeni = []
    for k in kanallar.values():
        y = sorted((y for y in k["kaynaklar"] if not y.pop("cikar")), key=lambda y: -y["puan"])
        if y:
            yeni.append({**k, "kaynaklar": y[:ayar["kanal_basina_en_fazla_yedek"]]})
    yeni.sort(key=lambda k: (k["grup"], k["ad"].lower()))

    satir = [f"- **{ad}**: {n} yayın, {d}" for ad, n, d in rapor]
    # Güvenlik: kaynaklar çöktüyse çalışan eski listeyi bozma.
    korundu = not yeni or (eski and len(yeni) < len(eski) * 0.5)
    if not korundu:
        veri = {"surum": 1, "guncellendi": simdi, "kanallar": yeni}
        (YAYIN / "kanallar.json").write_text(json.dumps(veri, ensure_ascii=False, indent=1), "utf-8")
        (YAYIN / "kanallar.m3u").write_text(m3u_yaz(yeni), "utf-8")
        gecmis = {u: g for u, g in gecmis.items() if simdi - g.get("son", 0) < 60 * GUN}
        (YAYIN / "hafiza.json").write_text(json.dumps(gecmis, indent=0, sort_keys=True), "utf-8")
        (YAYIN / "kesif.json").write_text(json.dumps(kayit, ensure_ascii=False, indent=0, sort_keys=True), "utf-8")

    onceki, sonraki = {k["id"]: k["ad"] for k in eski}, {k["id"]: k["ad"] for k in yeni}
    gelen = [sonraki[i] for i in sonraki if i not in onceki]
    giden = [onceki[i] for i in onceki if i not in sonraki]
    metin = "\n".join([
        "# Robot raporu", "",
        f"Son çalışma: {time.strftime('%d.%m.%Y %H:%M', time.gmtime(simdi + 3 * 3600))} (Türkiye)", "",
        ("**Yeni liste şüpheli derecede kısa çıktı, eski liste korundu.**" if korundu
         else f"**{len(yeni)} kanal yayınlandı.**"), "",
        f"- Çalışan yayın: {sayac['calisiyor']}",
        f"- Telefonda denenecek (bölge engeli olabilir): {sayac['belirsiz']}",
        f"- Ölü yayın: {sayac['olu']}", "", "## Kaynaklar", *satir, "",
        *([] if korundu else [f"Yeni gelen: {', '.join(gelen[:40]) or '-'}", "",
                              f"Çıkan: {', '.join(giden[:40]) or '-'}", ""])])
    (YAYIN / "RAPOR.md").write_text(metin, "utf-8")
    print(metin)
    return 1 if korundu else 0


if __name__ == "__main__":
    sys.exit(calistir())
