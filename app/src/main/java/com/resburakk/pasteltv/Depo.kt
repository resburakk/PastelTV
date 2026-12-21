package com.resburakk.pasteltv

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

const val TARAYICI = "Mozilla/5.0 (Linux; Android 14) PastelTV/1.0"
private const val YEDEK_LISTE = "https://iptv-org.github.io/iptv/countries/tr.m3u"

data class KullaniciListesi(val ad: String, val adres: String?, val dosya: String)

/** Tüm kalıcı veriler. Uygulama ve arka plan işi aynı nesneyi paylaşır. */
class Depo private constructor(private val ctx: Context) {
    private val ayar = ctx.getSharedPreferences("ayar", Context.MODE_PRIVATE)
    private val listeDosyasi = File(ctx.filesDir, "liste.json")
    private val yedekDosyasi = File(ctx.filesDir, "yedek.m3u")
    private val kullaniciDizini = File(ctx.filesDir, "kullanici").apply { mkdirs() }

    private val deneyimler = HashMap<String, Deneyim>()
    private val izleme = HashMap<String, List<Double>>()

    init {
        val d = JSONObject(ayar.getString("deneyim", "{}")!!)
        for (u in d.keys()) d.getJSONArray(u).let {
            deneyimler[u] = Deneyim(it.getDouble(0), it.getDouble(1), it.getDouble(2))
        }
        val z = JSONObject(ayar.getString("izleme", "{}")!!)
        for (k in z.keys()) z.getJSONArray(k).let { a -> izleme[k] = List(8) { i -> a.optDouble(i, 0.0) } }
    }

    // ---------- Liste ----------

    /** Kayıtlı listeleri okur; internet gerektirmez. */
    fun kanallar(): List<Kanal> {
        val ana = runCatching { jsonOku(listeDosyasi.readText()) }.getOrElse {
            runCatching { m3uOku(yedekDosyasi.readText(), "Genel") }.getOrDefault(emptyList())
        }
        val kendi = kullaniciListeleri().map { l ->
            runCatching { m3uOku(File(kullaniciDizini, l.dosya).readText(), l.ad) }.getOrDefault(emptyList())
        }
        return birlestir(listOf(ana) + kendi)
    }

    /** Listeyi internetten yeniler; ekranda gösterilecek sonucu döner. */
    fun yenile(): String {
        for (l in kullaniciListeleri()) {
            val adres = l.adres ?: continue
            runCatching { m3uKaydet(l.dosya, indir(adres)) }
        }
        val hata = runCatching {
            val metin = indir(BuildConfig.LISTE_ADRESI)
            check(jsonOku(metin).isNotEmpty())
            yaz(listeDosyasi, metin)
        }.exceptionOrNull() ?: return "Liste güncel"

        if (listeDosyasi.exists()) return "Liste yenilenemedi, son liste kullanılıyor"
        return runCatching {
            val metin = indir(YEDEK_LISTE)
            check(m3uOku(metin, "Genel").isNotEmpty())
            yaz(yedekDosyasi, metin)
            "Robot listesi henüz yok, yedek kaynak kullanılıyor"
        }.getOrDefault("Liste alınamadı: ${hata.message ?: "bağlantı yok"}")
    }

    /** Robotun listeyi hazırladığı an (saniye), yoksa 0. */
    fun listeZamani(): Long =
        runCatching { JSONObject(listeDosyasi.readText()).getLong("guncellendi") }.getOrDefault(0L)

    private fun jsonOku(metin: String): List<Kanal> {
        val a = JSONObject(metin).getJSONArray("kanallar")
        return List(a.length()) { i ->
            val k = a.getJSONObject(i)
            val y = k.getJSONArray("kaynaklar")
            Kanal(
                k.getString("id"), k.getString("ad"), k.getString("grup"), k.optString("logo"),
                List(y.length()) { j ->
                    val o = y.getJSONObject(j)
                    Kaynak(o.getString("url"), o.metin("referrer"), o.metin("ua"), o.getDouble("puan"), o.getString("durum"))
                },
            )
        }
    }

    private fun JSONObject.metin(ad: String): String? = if (isNull(ad)) null else getString(ad).ifBlank { null }

    // ---------- Kullanıcının kendi listeleri ----------

    fun kullaniciListeleri(): List<KullaniciListesi> {
        val a = JSONArray(ayar.getString("listeler", "[]"))
        return List(a.length()) { i ->
            a.getJSONObject(i).let { KullaniciListesi(it.getString("ad"), it.metin("adres"), it.getString("dosya")) }
        }
    }

    /** [metin] boşsa adresten indirir. Eklenen kanal sayısını döner. */
    fun listeEkle(ad: String, adres: String?, metin: String? = null): Int {
        val icerik = metin ?: indir(adres!!)
        val sayi = m3uOku(icerik, ad).size
        check(sayi > 0) { "Bu listede kanal bulunamadı" }
        val dosya = "${System.currentTimeMillis()}.m3u"
        m3uKaydet(dosya, icerik)
        listeleriYaz(kullaniciListeleri() + KullaniciListesi(ad, adres, dosya))
        return sayi
    }

    fun listeSil(l: KullaniciListesi) {
        File(kullaniciDizini, l.dosya).delete()
        listeleriYaz(kullaniciListeleri().filter { it.dosya != l.dosya })
    }

    private fun m3uKaydet(dosya: String, metin: String) {
        if (m3uOku(metin, "").isNotEmpty()) yaz(File(kullaniciDizini, dosya), metin)
    }

    private fun listeleriYaz(l: List<KullaniciListesi>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("ad", it.ad).put("adres", it.adres ?: JSONObject.NULL).put("dosya", it.dosya)) }
        ayar.edit().putString("listeler", a.toString()).apply()
    }

    // ---------- Öğrenme ----------

    @Synchronized
    fun sirala(k: Kanal): List<Kaynak> = k.kaynaklar.sortedByDescending { birlesikPuan(it.puan, deneyimler[it.url]) }

    /** Telefon bu kanalın bütün yayınlarını denedi ve hepsi bozuk çıktı. */
    @Synchronized
    fun bozukMu(k: Kanal): Boolean = k.kaynaklar.all { y ->
        val d = deneyimler[y.url]
        d != null && d.hata >= 1.8 && d.hata > d.basari
    }

    fun denendiMi(url: String): Boolean = synchronized(this) { url in deneyimler }

    @Synchronized
    fun basarili(url: String, saniye: Double) {
        deneyimler[url] = (deneyimler[url] ?: Deneyim()).basarili(saniye)
        deneyimYaz()
    }

    /** İnternet yokken yayını suçlamaz. */
    fun hatali(url: String) {
        if (!internetVar()) return
        synchronized(this) {
            deneyimler[url] = (deneyimler[url] ?: Deneyim()).hatali()
            deneyimYaz()
        }
    }

    private fun deneyimYaz() {
        val o = JSONObject()
        deneyimler.forEach { (u, d) -> o.put(u, JSONArray(listOf(d.basari, d.hata, d.sure))) }
        ayar.edit().putString("deneyim", o.toString()).apply()
    }

    @Synchronized
    fun izlendi(id: String, dakika: Double) {
        val s = simdikiDilim()
        // Eski alışkanlık yavaşça unutulur.
        izleme[id] = (izleme[id] ?: List(8) { 0.0 }).mapIndexed { i, v -> if (i == s) v * 0.98 + dakika else v * 0.995 }
        val o = JSONObject()
        izleme.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        ayar.edit().putString("izleme", o.toString()).apply()
    }

    @Synchronized
    fun oneriler(kanallar: List<Kanal>) = oner(kanallar, izleme.toMap(), simdikiDilim())

    private fun simdikiDilim(): Int = Calendar.getInstance().let {
        val g = it.get(Calendar.DAY_OF_WEEK)
        dilim(it.get(Calendar.HOUR_OF_DAY), g == Calendar.SATURDAY || g == Calendar.SUNDAY)
    }

    @Synchronized
    fun ogrenilenleriSil() {
        deneyimler.clear(); izleme.clear()
        ayar.edit().remove("deneyim").remove("izleme").apply()
    }

    // ---------- Favoriler ----------

    fun favoriler(): Set<String> = ayar.getStringSet("favori", emptySet())!!.toSet()
    fun favorileriYaz(f: Set<String>) = ayar.edit().putStringSet("favori", f).apply()

    // ---------- Ağ ----------

    fun internetVar(): Boolean {
        val c = ctx.getSystemService(ConnectivityManager::class.java)
        return c.getNetworkCapabilities(c.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    /** Oynatmadan kısa yoklama: adres gerçekten bir yayın listesi veriyor mu? */
    fun yokla(k: Kaynak): Boolean = runCatching {
        val b = baglan(k.url, k)
        try {
            val tur = b.contentType.orEmpty()
            val bas = ByteArray(7)
            val n = b.inputStream.use { it.read(bas) }
            tur.startsWith("video/") || (n > 0 && (String(bas, 0, n).startsWith("#EXT") || bas[0] == 0x47.toByte()))
        } finally {
            b.disconnect()
        }
    }.getOrDefault(false)

    private fun baglan(adres: String, k: Kaynak? = null): HttpURLConnection =
        (URL(adres).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", k?.ua ?: TARAYICI)
            k?.referrer?.let { setRequestProperty("Referer", it) }
        }

    private fun indir(adres: String): String {
        val b = baglan(adres)
        try {
            check(b.responseCode == 200) { "sunucu ${b.responseCode} döndürdü" }
            return b.inputStream.bufferedReader().use { it.readText() }
        } finally {
            b.disconnect()
        }
    }

    private fun yaz(d: File, metin: String) {
        val gecici = File(d.path + ".yeni")
        gecici.writeText(metin)
        check(gecici.renameTo(d)) { "dosya yazılamadı" }
    }

    companion object {
        @Volatile private var tek: Depo? = null
        fun al(ctx: Context): Depo = tek ?: synchronized(this) {
            tek ?: Depo(ctx.applicationContext).also { tek = it }
        }
    }
}
