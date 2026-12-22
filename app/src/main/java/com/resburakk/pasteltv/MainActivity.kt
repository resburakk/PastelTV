package com.resburakk.pasteltv

import android.app.Application
import android.app.PictureInPictureParams
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val HEPSI = "Hepsi"
private const val FAVORI = "Favoriler"
private const val IPTV_ORG = "https://iptv-org.github.io/iptv/"

/** Herkese açık yayınları toplayan, GitHub'da yayınlanan hazır listeler. */
private val hazirListeler = listOf(
    "Türkçe kanallar (tüm ülkeler)" to IPTV_ORG + "languages/tur.m3u",
    "Azerbaycan" to IPTV_ORG + "countries/az.m3u",
    "Almanya" to IPTV_ORG + "countries/de.m3u",
    "Birleşik Krallık" to IPTV_ORG + "countries/uk.m3u",
    "ABD" to IPTV_ORG + "countries/us.m3u",
    "Dünya haberleri" to IPTV_ORG + "categories/news.m3u",
    "Belgesel" to IPTV_ORG + "categories/documentary.m3u",
    "Müzik" to IPTV_ORG + "categories/music.m3u",
    "Çocuk" to IPTV_ORG + "categories/kids.m3u",
    "Free-TV (dünya, ücretsiz kanallar)" to "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
)

private val paleti = listOf(0xFFCDB9F2, 0xFFF7C6D0, 0xFFBFE3D0, 0xFFFFDDB8, 0xFFBBD9F5, 0xFFF3E6A8).map { Color(it) }

class Model(app: Application) : AndroidViewModel(app) {
    val depo = Depo.al(app)
    var kanallar by mutableStateOf<List<Kanal>>(emptyList()); private set
    var oneriler by mutableStateOf<List<Kanal>>(emptyList()); private set
    var bozuklar by mutableStateOf<Set<String>>(emptySet()); private set
    var listeler by mutableStateOf(depo.kullaniciListeleri()); private set
    var favoriler by mutableStateOf(depo.favoriler()); private set
    var mesaj by mutableStateOf(""); private set
    var zaman by mutableStateOf(0L); private set
    var mesgul by mutableStateOf(true); private set
    var acik by mutableStateOf<Kanal?>(null)
    var pip by mutableStateOf(false)

    init {
        viewModelScope.launch {
            oku()
            yenile()
        }
    }

    fun yenile() = isle { depo.yenile() }

    fun listeEkle(ad: String, adres: String?, metin: String? = null) =
        isle { "${depo.listeEkle(ad, adres, metin)} kanal eklendi" }

    fun listeSil(l: KullaniciListesi) = isle { depo.listeSil(l); "Liste silindi" }

    fun ogrenilenleriSil() = isle { depo.ogrenilenleriSil(); "Öğrenilenler silindi" }

    fun favori(k: Kanal) {
        favoriler = if (k.id in favoriler) favoriler - k.id else favoriler + k.id
        depo.favorileriYaz(favoriler)
    }

    fun kapat() {
        acik = null
        viewModelScope.launch { oku() }
    }

    private fun isle(govde: () -> String) {
        viewModelScope.launch {
            mesgul = true
            mesaj = withContext(Dispatchers.IO) {
                runCatching(govde).getOrElse { "Olmadı: ${it.message ?: "bilinmeyen hata"}" }
            }
            oku()
            mesgul = false
        }
    }

    private suspend fun oku() {
        val l = withContext(Dispatchers.IO) { depo.kanallar() }
        kanallar = l
        bozuklar = l.filter { depo.bozukMu(it) }.map { it.id }.toSet()
        oneriler = depo.oneriler(l)
        listeler = depo.kullaniciListeleri()
        zaman = withContext(Dispatchers.IO) { depo.listeZamani() }
    }
}

class MainActivity : ComponentActivity() {
    private val model: Model by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ArkaPlan.kur(this)
        addOnPictureInPictureModeChangedListener { model.pip = it.isInPictureInPictureMode }
        setContent {
            Tema {
                // Kategori ve arama, oynatıcıdan dönünce de korunur.
                var grup by remember { mutableStateOf(HEPSI) }
                var arama by remember { mutableStateOf("") }
                val liste = suz(model, grup, arama)
                val k = model.acik
                if (k == null) {
                    AnaEkran(model, liste, grup, { grup = it }, arama) { arama = it }
                } else {
                    BackHandler { model.kapat() }
                    OynaticiEkrani(
                        activity = this@MainActivity, kanal = k, depo = model.depo, pip = model.pip,
                        favori = k.id in model.favoriler, favoriDegistir = { model.favori(k) },
                        gec = { yon ->
                            val l = liste.ifEmpty { model.kanallar }
                            val i = l.indexOfFirst { it.id == k.id }
                            if (l.isNotEmpty()) model.acik = l[(i + yon + l.size) % l.size]
                        },
                        pipAc = ::pipAc, kapat = model::kapat,
                    )
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (model.acik != null) pipAc()
    }

    private fun pipAc() {
        runCatching {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
        }
    }
}

private fun suz(m: Model, grup: String, arama: String): List<Kanal> {
    val a = sade(arama).trim()
    return m.kanallar.filter { k ->
        (grup == HEPSI || (grup == FAVORI && k.id in m.favoriler) || k.grup == grup) && (a.isEmpty() || a in sade(k.ad))
    }.sortedBy { it.id in m.bozuklar } // bozuklar silinmez, sona iner
}

@Composable
private fun Tema(icerik: @Composable () -> Unit) {
    val renkler = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFFCDB9F2), onPrimary = Color(0xFF35265A), primaryContainer = Color(0xFF4C3D73),
        background = Color(0xFF17141F), surface = Color(0xFF17141F), secondaryContainer = Color(0xFF4C3D73),
    ) else lightColorScheme(
        primary = Color(0xFF6B4FA8), primaryContainer = Color(0xFFE6DAFB),
        background = Color(0xFFFBF7FF), surface = Color(0xFFFBF7FF), secondaryContainer = Color(0xFFE6DAFB),
    )
    MaterialTheme(colorScheme = renkler, content = icerik)
}

@Composable
private fun AnaEkran(
    m: Model, liste: List<Kanal>, grup: String, grupSec: (String) -> Unit, arama: String, ara: (String) -> Unit,
) {
    var ayarlar by remember { mutableStateOf(false) }
    val gruplar = remember(m.kanallar) { listOf(HEPSI, FAVORI) + m.kanallar.map { it.grup }.distinct().sorted() }

    Scaffold { bosluk ->
        LazyColumn(Modifier.fillMaxSize().padding(bosluk), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Pastel TV", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text(durumYazisi(m), style = MaterialTheme.typography.bodySmall)
                    }
                    if (m.mesgul) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = { m.yenile() }) { Icon(Icons.Filled.Refresh, "Yenile") }
                    IconButton(onClick = { ayarlar = true }) { Icon(Icons.Filled.Settings, "Ayarlar") }
                }
                OutlinedTextField(
                    arama, ara, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    placeholder = { Text("Kanal ara") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                    singleLine = true, shape = RoundedCornerShape(20.dp),
                )
            }
            if (arama.isEmpty() && grup == HEPSI && m.oneriler.isNotEmpty()) item {
                Text("Bu saatte sana göre", Modifier.padding(start = 20.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium)
                LazyRow(contentPadding = PaddingValues(20.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(m.oneriler, key = { it.id }) { k ->
                        Column(
                            Modifier.width(88.dp).clip(RoundedCornerShape(16.dp)).clickable { m.acik = k },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Logo(k, 72)
                            Text(k.ad, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(gruplar) { g -> FilterChip(g == grup, { grupSec(g) }, { Text(g) }) }
                }
            }
            if (liste.isEmpty() && !m.mesgul) item {
                Text(
                    if (m.kanallar.isEmpty()) "Henüz kanal yok. Yenile düğmesine bas ya da ayarlardan kendi M3U listeni ekle."
                    else if (grup == FAVORI && arama.isEmpty()) "Favori kanalın yok. Kalbe dokunarak ekleyebilirsin."
                    else "Bu aramaya uyan kanal yok.",
                    Modifier.fillMaxWidth().padding(40.dp), textAlign = TextAlign.Center,
                )
            }
            items(liste, key = { it.id }) { k ->
                val bozuk = k.id in m.bozuklar
                Row(
                    Modifier.fillMaxWidth().clickable { m.acik = k }.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.alpha(if (bozuk) 0.4f else 1f)) { Logo(k, 52) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(k.ad, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (bozuk) "Son denemede açılmadı"
                            else k.grup + if (k.kaynaklar.size > 1) " · ${k.kaynaklar.size - 1} yedek" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(onClick = { m.favori(k) }) {
                        Icon(
                            if (k.id in m.favoriler) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            "Favori", tint = Color(0xFFE0708A),
                        )
                    }
                }
            }
        }
    }
    if (ayarlar) Ayarlar(m) { ayarlar = false }
}

private fun durumYazisi(m: Model): String {
    val t = if (m.zaman > 0) " · " + SimpleDateFormat("d MMM HH:mm", Locale("tr")).format(Date(m.zaman * 1000)) else ""
    return if (m.mesgul) "Güncelleniyor…" else "${m.kanallar.size} kanal$t\n${m.mesaj}"
}

@Composable
private fun Logo(k: Kanal, boyut: Int) {
    val renk = paleti[(k.id.hashCode() and 0x7fffffff) % paleti.size]
    Box(Modifier.size(boyut.dp).clip(RoundedCornerShape(16.dp)).background(renk), contentAlignment = Alignment.Center) {
        // Logo gelmezse altındaki harfler görünür kalır.
        var yuklendi by remember(k.logo) { mutableStateOf(false) }
        if (!yuklendi) Text(k.ad.take(2).uppercase(Locale("tr")), color = Color(0xFF4A3B6B), fontWeight = FontWeight.Bold)
        if (k.logo.isNotEmpty()) AsyncImage(
            k.logo, null, Modifier.fillMaxSize().padding(6.dp), onSuccess = { yuklendi = true },
        )
    }
}

@Composable
private fun Ayarlar(m: Model, kapat: () -> Unit) {
    val ctx = LocalContext.current
    var adres by remember { mutableStateOf("") }
    val dosyaSec = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val metin = runCatching {
                ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            }.getOrDefault("")
            m.listeEkle("Dosyam", null, metin)
            kapat()
        }
    }
    AlertDialog(
        onDismissRequest = kapat,
        confirmButton = { TextButton(onClick = kapat) { Text("Kapat") } },
        title = { Text("Ayarlar") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Kendi M3U listeni ekle", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(adres, { adres = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Liste linki") }, singleLine = true)
                Row {
                    TextButton(
                        enabled = adres.startsWith("http://") || adres.startsWith("https://"),
                        onClick = { m.listeEkle(adres.substringAfter("://").substringBefore('/'), adres); kapat() },
                    ) { Text("Linki ekle") }
                    TextButton(onClick = { dosyaSec.launch(arrayOf("*/*")) }) { Text("Dosya seç") }
                }
                Text("Hazır listeler (GitHub)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Herkese açık yayınlardan derlenen listeler. Bazı kanallar Türkiye'den açılmayabilir.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val ekli = m.listeler.mapNotNull { it.adres }.toSet()
                hazirListeler.forEach { (ad, url) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ad, Modifier.weight(1f))
                        if (url in ekli) Text("Ekli", style = MaterialTheme.typography.bodySmall)
                        else TextButton(onClick = { m.listeEkle(ad, url); kapat() }) { Text("Ekle") }
                    }
                }
                if (m.listeler.isNotEmpty()) Text("Eklediğin listeler", style = MaterialTheme.typography.titleSmall)
                m.listeler.forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l.ad, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { m.listeSil(l) }) { Icon(Icons.Filled.Delete, "Listeyi sil") }
                    }
                }
                Text("Öğrenme", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Hangi yayının açıldığı ve ne izlediğin yalnızca bu telefonda tutulur.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { m.ogrenilenleriSil(); kapat() }) { Text("Öğrenilenleri sil") }
            }
        },
    )
}
