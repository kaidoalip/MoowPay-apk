# MoowPay APK (Android WebView Native Fullscreen v2.5.1)

Wrapper Android native tanpa Chrome Custom Tab, tanpa URL bar, dan tanpa bar kuning.

## Fitur Utama
- **Fullscreen 100% Native WebView** dengan `User-Agent: MoowPayApp/2.5.1` (otomatis mengaktifkan Clean Fintech App Mode di `moowpay.web.id`).
- **Status Bar & Navigation Bar Adaptif** mengikuti tema Light (`#FFFFFF`) dan Dark (`#151E32`) secara real-time.
- **Persistent Login** (`CookieManager.flush()`), **Pull-to-Refresh**, **Tombol Back Android pintar**, dukungan upload/download file, serta halaman offline bersih.
- **Keamanan Admin:** Semua link `/admin*` otomatis dilempar ke browser eksternal, tidak pernah dibuka di dalam APK.

## Cara Build Jadi File `.apk` dalam 2 Menit (Tanpa Install Android Studio)
1. Buat repository baru di GitHub (boleh **Private**).
2. Upload seluruh isi folder ZIP ini ke repository tersebut (pastikan folder `.github/workflows/build-apk.yml` ikut ter-upload).
3. Buka tab **Actions** di GitHub → klik workflow **Build MoowPay APK** → tunggu ±2 menit hingga centang hijau.
4. Di bagian **Artifacts**, klik **MoowPay-v2.5.1-APK** untuk mengunduh `app-debug.apk`, ubah namanya menjadi `MoowPay.apk`, lalu langsung install di HP Android!
5. Jika ingin dibagikan ke user lewat tombol Download APK di website, upload `MoowPay.apk` ke folder `website/downloads/moowpay.apk` di VPS.
