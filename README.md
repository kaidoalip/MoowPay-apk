# MoowPay Android App (`id.web.moowpay.app`)

Aplikasi Android pendamping resmi untuk **MOOWPAY GATEWAY** (`https://moowpay.web.id`). Repositori ini dibuka secara publik agar pengguna dan auditor dapat memeriksa izin aplikasi serta cara kerja WebView secara langsung.

## Fungsi Aplikasi
- Membuka dashboard MOOWPAY (`https://moowpay.web.id/dashboard?app=1`) dalam tampilan layar penuh tanpa bilah alamat browser.
- Menyelaraskan warna status bar dan navigation bar dengan tema terang/gelap web secara otomatis.
- Mendukung *pull-to-refresh*, tombol Back dua kali untuk keluar, penyimpanan sesi login (`CookieManager.flush()`), unggah/unduh berkas, dan halaman offline.
- Tautan `/admin*` dan tautan eksternal (Telegram, WhatsApp, email) otomatis dialihkan ke aplikasi/browser eksternal.

## Izin Aplikasi (`AndroidManifest.xml`)
Aplikasi ini hanya meminta izin minimal untuk menampilkan halaman web dan mengunduh berkas:
- `INTERNET` dan `ACCESS_NETWORK_STATE` untuk koneksi ke `moowpay.web.id`.
- `WRITE_EXTERNAL_STORAGE` (hanya Android 9 ke bawah, `maxSdkVersion="28"`) untuk unduhan berkas.

Aplikasi ini **tidak** meminta izin membaca SMS, notifikasi perangkat, kontak, lokasi, maupun kamera/mikrofon latar belakang.

## Verifikasi Keaslian APK (SHA-256)
Setiap build rilis di GitHub Actions menghasilkan berkas `SHA256SUMS.txt`. Setelah mengunduh APK resmi dari `https://moowpay.web.id`, cocokkan hash-nya:

```bash
sha256sum moowpay.apk
```

## Build via GitHub Actions
Workflow `.github/workflows/build-apk.yml` membangun APK rilis bertanda tangan menggunakan JDK 17 dan Gradle 8.7 dengan kredensial keystore yang tersimpan di GitHub Secrets (`MOOWPAY_KEYSTORE_BASE64`, `MOOWPAY_KEYSTORE_PASSWORD`, `MOOWPAY_KEY_ALIAS`, `MOOWPAY_KEY_PASSWORD`).

## Tautan Resmi
- Website & Dashboard: https://moowpay.web.id
- Dokumentasi API: https://moowpay.web.id/docs
- Pusat Keamanan & Privasi: https://moowpay.web.id/keamanan
- Starter Kit Bot Telegram: https://github.com/kaidoalip/moowpay-telegram-qris-starter
- Kontak Resmi: support@moowpay.web.id
