# Roc

Şifreli, tamamen yerel çalışan Android konum günlüğü. Sunucu yok; kayıtlar telefonda SQLCipher ile şifreli tutulur.

- Günlük zaman çizelgesi, harita ve gün oynatma
- Hafta / ay / rutin / yerler / ısı haritası analizleri
- Notlar, zaman kapsülü, yer hatırlatıcısı, eve güvenli varış SMS'i
- Parolalı (AES-256) yedek, GPX/CSV dışa aktarma, uygulama kilidi

## Derleme

```
./gradlew assembleRelease
```

İmzalama için `local.properties` içine `roc.keyPass=...` ekleyin ve `app/release.jks` dosyasını koyun (ya da `ROC_KEYSTORE` / `ROC_KEY_PASS` ortam değişkenleri). Bunlar depoya dahil değildir.
