# Pastel TV

Ücretsiz ve herkese açık yayınlar için kendi listesini güncelleyen IPTV oynatıcı.

## Nasıl çalışır

1. **Robot** (`robot/guncelle.py`) günde dört kez GitHub'da çalışır. `robot/kaynaklar.json` içindeki sayfaları gezer, kanalları bulur, her yayını test eder ve sonucu `yayin/` klasörüne koyar.
2. **Telefon** listeyi oradan alır. Yayın açılmazsa yedeğe geçer ve hangisinin çalıştığını öğrenir.

Son durum: [yayin/RAPOR.md](yayin/RAPOR.md)

## Yeni sayfa eklemek

`robot/kaynaklar.json` içindeki `kaynaklar` listesine ekleyin. Kaydedince robot kendiliğinden çalışır.

| tur | Ne için |
|---|---|
| `m3u` | Hazır M3U listesi. `adres` gerekir, `grup_filtresi` isteğe bağlıdır. |
| `sayfa` | Kanalın kendi canlı yayın sayfası. `adres`, `kanal` ve `grup` gerekir. |

Yalnızca ücretsiz ve izinli yayın veren kaynakları ekleyin. Abonelikli kanallar ve hesap bilgisi taşıyan linkler elenir.

## Bilinmesi gerekenler

- Depo **herkese açık** olmalı; telefon listeyi şifresiz okur.
- Robot yurt dışından test eder. Bölge engelli yayınlar "belirsiz" kalır, kararı telefon verir.
- `app/imza.keystore` güncellemelerin eski sürümün üstüne kurulması için depodadır. Play Store için ayrı ve gizli bir anahtar kullanın.
