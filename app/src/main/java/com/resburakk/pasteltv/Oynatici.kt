package com.resburakk.pasteltv

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private const val ACILIS_SINIRI_MS = 12_000L

@OptIn(UnstableApi::class)
private fun ExoPlayer.ac(activity: Activity, k: Kaynak) {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(k.ua ?: TARAYICI)
        .setAllowCrossProtocolRedirects(true)
        .setDefaultRequestProperties(k.referrer?.let { mapOf("Referer" to it) } ?: emptyMap())
    val oge = MediaItem.Builder().setUri(k.url)
        .apply { if (".m3u8" in k.url.lowercase()) setMimeType(MimeTypes.APPLICATION_M3U8) }
        .build()
    setMediaSource(
        DefaultMediaSourceFactory(activity)
            .setDataSourceFactory(DefaultDataSource.Factory(activity, http))
            .createMediaSource(oge),
    )
    prepare()
    playWhenReady = true
}

@OptIn(UnstableApi::class)
@Composable
fun OynaticiEkrani(
    activity: Activity,
    kanal: Kanal,
    depo: Depo,
    pip: Boolean,
    favori: Boolean,
    favoriDegistir: () -> Unit,
    gec: (Int) -> Unit,
    pipAc: () -> Unit,
    kapat: () -> Unit,
) {
    val oynatici = remember { ExoPlayer.Builder(activity).build() }
    // Sıra kanal açılırken sabitlenir; o sırada öğrenilenler bir sonraki açılışı etkiler.
    val kaynaklar = remember(kanal.id) { depo.sirala(kanal) }
    var sira by remember(kanal.id) { mutableIntStateOf(0) }
    var deneme by remember(kanal.id) { mutableIntStateOf(0) }
    var hazir by remember(kanal.id) { mutableStateOf(false) }
    var bitti by remember(kanal.id) { mutableStateOf(false) }
    var yukleniyor by remember { mutableStateOf(true) }
    var oynuyor by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(true) }
    var yatay by remember { mutableStateOf(false) }
    var bilgi by remember { mutableStateOf("") }
    var baslangic by remember { mutableStateOf(0L) }

    fun sonrakiKaynak() {
        kaynaklar.getOrNull(sira)?.let { depo.hatali(it.url) }
        hazir = false
        if (sira + 1 < kaynaklar.size) sira++ else { bitti = true; oynatici.stop() }
    }
    val hatada by rememberUpdatedState { sonrakiKaynak() }
    val hazirOldu by rememberUpdatedState {
        if (!hazir) {
            hazir = true
            kaynaklar.getOrNull(sira)?.let { depo.basarili(it.url, (System.nanoTime() - baslangic) / 1e9) }
        }
    }

    DisposableEffect(Unit) {
        val dinleyici = object : Player.Listener {
            override fun onPlaybackStateChanged(d: Int) {
                yukleniyor = d == Player.STATE_BUFFERING
                if (d == Player.STATE_READY) hazirOldu()
                if (d == Player.STATE_ENDED) hatada()
            }

            override fun onIsPlayingChanged(o: Boolean) { oynuyor = o }

            override fun onPlayerError(e: PlaybackException) {
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    oynatici.seekToDefaultPosition()
                    oynatici.prepare()
                } else hatada()
            }
        }
        oynatici.addListener(dinleyici)
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            oynatici.removeListener(dinleyici)
            oynatici.release()
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = -1f }
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Ekrandan çıkınca dur, dönünce canlıya yetiş.
    val sahip = LocalLifecycleOwner.current
    DisposableEffect(sahip) {
        var durduruldu = false
        val g = LifecycleEventObserver { _, olay ->
            if (olay == Lifecycle.Event.ON_STOP) { durduruldu = true; oynatici.pause() }
            if (olay == Lifecycle.Event.ON_START && durduruldu) {
                durduruldu = false
                oynatici.seekToDefaultPosition()
                oynatici.play()
            }
        }
        sahip.lifecycle.addObserver(g)
        onDispose { sahip.lifecycle.removeObserver(g) }
    }

    LaunchedEffect(kanal.id, sira, deneme) {
        val k = kaynaklar.getOrNull(sira) ?: run { bitti = true; return@LaunchedEffect }
        baslangic = System.nanoTime()
        oynatici.ac(activity, k)
        delay(ACILIS_SINIRI_MS)
        if (!hazir && !bitti) hatada()
    }

    // Açıldıktan sonra uzun süre takılırsa yedeğe geç.
    LaunchedEffect(yukleniyor, hazir) {
        if (yukleniyor && hazir) { delay(15_000); hatada() }
    }

    LaunchedEffect(kanal.id, oynuyor) {
        while (oynuyor) { delay(60_000); depo.izlendi(kanal.id, 1.0) }
    }

    LaunchedEffect(menu, oynuyor) { if (menu && oynuyor) { delay(4_000); menu = false } }
    LaunchedEffect(bilgi) { if (bilgi.isNotEmpty()) { delay(900); bilgi = "" } }

    DisposableEffect(yatay) {
        activity.requestedOrientation =
            if (yatay) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val c = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { c.show(WindowInsetsCompat.Type.systemBars()) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                PlayerView(it).apply {
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(-1, -1)
                    player = oynatici
                }
            },
            onRelease = { it.player = null },
        )
        if (pip) return@Box

        // Dokun: menü. Sol yarıda kaydır: parlaklık. Sağ yarıda kaydır: ses.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { menu = !menu } }
                .pointerInput(Unit) {
                    val ses = activity.getSystemService(AudioManager::class.java)
                    val enCok = ses.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    var sol = false
                    var deger = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            sol = it.x < size.width / 2
                            deger = if (sol) activity.window.attributes.screenBrightness.takeIf { p -> p >= 0 } ?: 0.5f
                            else ses.getStreamVolume(AudioManager.STREAM_MUSIC) / enCok.toFloat()
                        },
                    ) { _, fark ->
                        deger = (deger - fark / size.height * 1.3f).coerceIn(0f, 1f)
                        if (sol) {
                            activity.window.attributes =
                                activity.window.attributes.apply { screenBrightness = deger.coerceAtLeast(0.02f) }
                        } else {
                            ses.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(deger * enCok), 0)
                        }
                        bilgi = (if (sol) "Parlaklık" else "Ses") + " %" + Math.round(deger * 100)
                    }
                },
        )

        if (bitti) {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (depo.internetVar()) "${kanal.ad} şu an açılmıyor. ${kaynaklar.size} yayın denendi."
                    else "İnternet bağlantısı yok.",
                    color = Color.White, textAlign = TextAlign.Center,
                )
                Button(onClick = { bitti = false; hazir = false; sira = 0; deneme++ }) { Text("Tekrar dene") }
            }
        } else if (!hazir || yukleniyor) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primaryContainer)
                if (sira > 0) Text("Yedek yayın deneniyor (${sira + 1}/${kaynaklar.size})", Modifier.padding(top = 12.dp), color = Color.White)
            }
        }

        if (bilgi.isNotEmpty()) Text(
            bilgi,
            Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 64.dp)
                .background(Color(0xB0000000), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
            color = Color.White,
        )

        if (menu || bitti) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x80000000)).safeDrawingPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = kapat) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", tint = Color.White) }
                Text(
                    kanal.ad, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = favoriDegistir) {
                    Icon(if (favori) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favori", tint = Color(0xFFFFA8BA))
                }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x80000000)).safeDrawingPadding().padding(4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
            ) {
                Dugme(R.drawable.ic_kucuk, "Küçük pencere", pipAc)
                Dugme(R.drawable.ic_onceki, "Önceki kanal") { gec(-1) }
                IconButton(onClick = { if (oynuyor) oynatici.pause() else oynatici.play() }, Modifier.size(56.dp)) {
                    if (oynuyor) Icon(painterResource(R.drawable.ic_duraklat), "Duraklat", Modifier.size(36.dp), Color.White)
                    else Icon(Icons.Filled.PlayArrow, "Oynat", Modifier.size(36.dp), Color.White)
                }
                Dugme(R.drawable.ic_sonraki, "Sonraki kanal") { gec(1) }
                Dugme(R.drawable.ic_tam_ekran, "Ekranı çevir") { yatay = !yatay }
            }
        }
    }
}

@Composable
private fun Dugme(simge: Int, ad: String, tikla: () -> Unit) {
    IconButton(onClick = tikla) { Icon(painterResource(simge), ad, tint = Color.White) }
}
