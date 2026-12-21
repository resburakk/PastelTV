package com.resburakk.pasteltv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MantikTest {
    @Test fun ayniKanalBirlesir() {
        val l = m3uOku(
            "#EXTM3U\n#EXTINF:-1 tvg-logo=\"l\" group-title=\"Haber, Genel\",TRT 1 HD (1080p)\n" +
                "#EXTVLCOPT:http-referrer=https://r/\nhttps://a/1.m3u8\n#EXTINF:-1,trt1\nhttps://b/2.m3u8\n", "Benim",
        )
        assertEquals(1, l.size)
        assertEquals("TRT 1 HD (1080p)", l[0].ad)
        assertEquals("Haber, Genel", l[0].grup)
        assertEquals("https://r/", l[0].kaynaklar[0].referrer)
        assertEquals(2, l[0].kaynaklar.size)
        assertEquals(anahtar("KANAL İSTANBUL"), anahtar("Kanal Istanbul"))
        assertEquals(2, birlestir(listOf(l, l))[0].kaynaklar.size)
    }

    @Test fun telefonDeneyimiRobotuGecer() {
        var kotu: Deneyim = Deneyim()
        var iyi: Deneyim = Deneyim()
        repeat(3) { kotu = kotu.hatali(); iyi = iyi.basarili(1.0) }
        assertTrue(birlesikPuan(50.0, iyi) > birlesikPuan(100.0, kotu))
        assertEquals(70.0, birlesikPuan(70.0, null), 0.0)
    }

    @Test fun saateGoreOneri() {
        val k = listOf("a", "b", "c").map { Kanal(it, it, "", "", emptyList()) }
        val iz = mapOf(
            "a" to List(8) { if (it == 0) 30.0 else 0.0 },
            "b" to List(8) { if (it == 3) 20.0 else 0.0 },
        )
        assertEquals(listOf("b", "a"), oner(k, iz, 3).map { it.id })
        assertEquals(listOf("a", "b"), oner(k, iz, 0).map { it.id })
        assertEquals(7, dilim(23, true))
    }
}
