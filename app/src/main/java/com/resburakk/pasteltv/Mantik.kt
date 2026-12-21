package com.resburakk.pasteltv

import java.text.Normalizer

/** Android'e bağlı olmayan saf mantık: liste okuma, kaynak seçme, öneri. */

data class Kaynak(
    val url: String,
    val referrer: String? = null,
    val ua: String? = null,
    val puan: Double = 50.0,
    val durum: String = "belirsiz",
)

data class Kanal(
    val id: String,
    val ad: String,
    val grup: String,
    val logo: String,
    val kaynaklar: List<Kaynak>,
)

/** Bir yayının bu telefondaki geçmişi. */
data class Deneyim(val basari: Double = 0.0, val hata: Double = 0.0, val sure: Double = 0.0)

fun Deneyim.basarili(saniye: Double) = Deneyim(
    basari * 0.9 + 1, hata * 0.9, if (basari == 0.0) saniye else sure * 0.7 + saniye * 0.3,
)

fun Deneyim.hatali() = Deneyim(basari * 0.9, hata * 0.9 + 1, sure)

/** Robotun puanıyla başlar; telefonda denendikçe telefonun deneyimi ağır basar. */
fun birlesikPuan(robot: Double, d: Deneyim?): Double {
    if (d == null) return robot
    val n = d.basari + d.hata
    val yerel = (d.basari + 1) / (n + 2) * 100 - minOf(d.sure, 10.0) * 2
    val agirlik = n / (n + 1)
    return robot * (1 - agirlik) + yerel * agirlik
}

private val ek = Regex("\\b(hd|fhd|uhd|sd|4k|1080p?|720p?|576p?|480p?|canli|izle)\\b")
private val parantez = Regex("\\(.*?\\)|\\[.*?]")
private val aksan = Regex("\\p{Mn}+")

fun sade(s: String): String =
    Normalizer.normalize(s.replace('İ', 'i').replace('I', 'i').lowercase().replace('ı', 'i'), Normalizer.Form.NFKD)
        .replace(aksan, "")

fun anahtar(ad: String): String =
    sade(ad.replace(parantez, " ")).replace(ek, " ").replace(Regex("[^a-z0-9]+"), "")

private val oznitelik = Regex("([\\w-]+)=\"([^\"]*)\"")

fun m3uOku(metin: String, varsayilanGrup: String): List<Kanal> {
    val sonuc = LinkedHashMap<String, Kanal>()
    var ad = ""
    var oz = mutableMapOf<String, String>()
    for (ham in metin.lineSequence()) {
        val s = ham.trim()
        if (s.startsWith("#EXTINF")) {
            oz = oznitelik.findAll(s).associate { it.groupValues[1].lowercase() to it.groupValues[2] }.toMutableMap()
            ad = s.replace(oznitelik, "").substringAfter(',', "").replace(Regex("\\s+"), " ").trim()
        } else if (s.startsWith("#EXTVLCOPT:", ignoreCase = true)) {
            oz[s.substring(11).substringBefore('=').lowercase()] = s.substringAfter('=', "")
        } else if (s.isNotEmpty() && !s.startsWith("#")) {
            val k = anahtar(ad)
            if (k.isNotEmpty() && (s.startsWith("http://") || s.startsWith("https://"))) {
                val y = Kaynak(s, oz["http-referrer"], oz["http-user-agent"])
                val eski = sonuc[k]
                sonuc[k] = eski?.copy(kaynaklar = eski.kaynaklar + y) ?: Kanal(
                    k, ad, oz["group-title"].orEmpty().ifBlank { varsayilanGrup }, oz["tvg-logo"].orEmpty(), listOf(y),
                )
            }
            ad = ""
        }
    }
    return sonuc.values.toList()
}

fun birlestir(listeler: List<List<Kanal>>): List<Kanal> {
    val sonuc = LinkedHashMap<String, Kanal>()
    for (k in listeler.flatten()) {
        val e = sonuc[k.id]
        sonuc[k.id] = e?.copy(
            logo = e.logo.ifEmpty { k.logo },
            kaynaklar = (e.kaynaklar + k.kaynaklar).distinctBy { it.url },
        ) ?: k
    }
    return sonuc.values.toList()
}

/** Günün dört dilimi, hafta içi ve hafta sonu ayrı: 0..7 */
fun dilim(saat: Int, haftaSonu: Boolean) = saat / 6 + if (haftaSonu) 4 else 0

/** [izleme]: kanal -> dilim başına dakika. Bu saatte izlenenler öne çıkar. */
fun oner(kanallar: List<Kanal>, izleme: Map<String, List<Double>>, simdi: Int, kac: Int = 10): List<Kanal> =
    kanallar.mapNotNull { k ->
        val d = izleme[k.id] ?: return@mapNotNull null
        val puan = d.sum() + d[simdi] * 4 + d[(simdi + 4) % 8] * 2
        if (puan < 1) null else k to puan
    }.sortedByDescending { it.second }.take(kac).map { it.first }
