# MonevWidget

Aplikasi Android ringan untuk memantau status absensi harian, progres magang, pengingat adaptif, dan widget homescreen untuk **Monev MagangHub Kemnaker** (`monev.maganghub.kemnaker.go.id`).

---

## Fitur Utama

- **Login Resmi SiapKerja via WebView:** Menyelesaikan challenge WAF & SSO `account.kemnaker.go.id` secara aman di dalam aplikasi tanpa menyimpan password, lalu menyimpan `monev_access_token` dan cookie secara terenkripsi (`EncryptedSharedPreferences` + Android Keystore).
- **Dashboard & Mode Offline:** Menampilkan persentase progres magang, countdown sisa hari, streak absen berturut-turut, riwayat 7 hari terakhir dengan warna status resmi (`#18A05E`, `#D72638`, `#B85C00`, `#253858`, `#7C889B`), animasi Lottie, serta fallback data cache (`DataStore`) saat offline.
- **Homescreen Widget (Jetpack Glance 2x2 & 4x2):** Menampilkan sprite maskot dinamis sesuai status hari ini, persentase progres, sisa hari, streak, dan tombol refresh cepat.
- **Notifikasi Adaptif (17:00 & 18:00–23:00):** Mengecek status harian pukul 17:00 lokal menggunakan `AlarmManager` + `WorkManager`, mengirim pengingat tiap jam hingga 23:00 jika belum absen, dan berhenti otomatis begitu absensi atau hari libur terdeteksi.
- **Tracking Teman (opsional, saling setuju):** lihat siapa dari teman magangmu yang sudah absen hari ini dan colek lewat WhatsApp. Server hanya menyimpan nama panggilan, status hari ini, streak, dan tanggal; tidak ada token atau data SIAPkerja. Gratis 5 teman, supporter hingga 50. Lihat `backend/README.md` (batas tulis KV sebelum deploy).
- **Auto-Input 23:50 (opsional, mati secara default):** jaring pengaman kalau lupa absen. Kamu menulis draft laporan untuk hari itu, diingatkan pukul 23:30, dan draft hanya dikirim pukul 23:50 bila absen masih kosong, bukan hari libur, dan kamu sudah mengaktifkannya. Tidak ada template yang diulang antar hari dan lokasi tidak dikirim. Tombol "Uji coba" menjalankan semua pemeriksaan tanpa mengirim apa pun.
- **Cek pembaruan dari dalam aplikasi:** menu **Tentang Aplikasi** bisa mengecek rilis terbaru di GitHub Releases, mengunduh APK-nya, memeriksa bahwa paketnya MonevWidget dengan penanda tangan yang sama (dan SHA-256 yang dicantumkan GitHub), baru membuka pemasang Android. Pengecekan otomatis (paling sering sekali sehari) bisa dimatikan; yang terlihat GitHub hanya alamat internetmu.
- **Kucing Pendamping & Donasi Mayar.id:** Kucing bawaan gratis, plus tujuh kucing tambahan (Moci, Chlowie, Mbul, Cimol, Supri, Bejo, Bleki) yang ekor, kepala, dan lengannya bergerak sendiri. Semuanya terbuka dengan satu paket supporter Rp10.000 (lisensi lama Rp5.000 dan Rp25.000 tetap berlaku penuh), melalui backend Cloudflare Workers + Mayar.id QRIS yang menerbitkan lisensi bertanda tangan **Ed25519** untuk verifikasi offline di perangkat.

---

## Verifikasi Keaslian APK (Anti-Scam)

Untuk memastikan APK yang Anda pasang benar-benar berasal dari repository ini dan tidak dimodifikasi pihak ketiga:

1. **Cek Fingerprint Sertifikat Signing di Dalam Aplikasi:**
   - Buka menu **Tentang Aplikasi** di MonevWidget.
   - Bandingkan **SHA-256 Certificate Fingerprint** yang dibaca aplikasi dari `PackageManager` dengan fingerprint resmi pada halaman **GitHub Releases** repository ini.
2. **Verifikasi Checksum File (`SHA256SUMS.txt`):**
   ```bash
   sha256sum -c SHA256SUMS.txt
   ```
3. **Verifikasi GitHub Artifact Attestation (`gh` CLI):**
   ```bash
   gh attestation verify MonevWidget-*.apk --owner <github-owner>
   ```
   Setiap rilis resmi menghasilkan build provenance attestation melalui `actions/attest-build-provenance` pada workflow `.github/workflows/ci-release.yml`.

---

## Pembaruan dari Dalam Aplikasi

- Aplikasi membaca `releases/latest` milik repository ini lewat API publik GitHub (tanpa akun, tanpa token, tanpa mengirim data pribadi). Rilis draft dan pre-release dilewati.
- APK yang dipakai adalah aset `MonevWidget-<versi>.apk` (aset `-unsigned` tidak pernah ditawarkan). Alamat unduhannya harus diawali `https://github.com/monevwidget/MonevWidget/releases/download/`; alamat lain ditolak.
- Sebelum pemasang Android dibuka, file yang terunduh diperiksa: ukuran dan SHA-256 sesuai daftar GitHub, nama paket sama, `versionCode` lebih besar, dan sertifikat penanda tangan sama dengan aplikasi yang sedang berjalan. Kalau ada satu yang gagal, file dibuang.
- Android tetap meminta persetujuan: sekali untuk izin "pasang aplikasi dari sumber ini", dan setiap kali di layar pemasang. Pembaruan menimpa aplikasi lama, jadi login dan pengaturan tetap ada.
- Build uji bisa diarahkan ke server lokal dengan `-PMONEV_UPDATE_API_URL=...` dan `-PMONEV_UPDATE_DOWNLOAD_PREFIX=...`; build rilis tidak memakainya.
- Build lama yang dipasang sebelum fitur ini ada tidak punya pengecek, jadi rilis pertama yang membawanya (v0.1.0) harus dipasang manual sekali. `versionCode` tetap naik terus (5 untuk v0.1.0) supaya Android mau menimpa build lama.

---

## Build Android (Lokal)

**Prasyarat:**
- JDK 17–23 (`JAVA_HOME`)
- Android SDK Platform 35 (`ANDROID_HOME` atau `local.properties` dengan `sdk.dir=...`)

```bash
# Jalankan unit test
./gradlew :app:testDebugUnitTest --console=plain

# Build APK Debug
./gradlew :app:assembleDebug --console=plain

# Build APK Release (R8 minify + shrinkResources)
./gradlew :app:assembleRelease --console=plain \
  -PMONEV_DONATION_API_BASE="https://<your-worker>.workers.dev" \
  -PMONEV_ED25519_PUBLIC_KEY_B64="<RAW_32B_OR_SPKI_BASE64>" \n  -PMONEV_BUDDY_ENABLED=false   # true shows Tracking Teman; needs the /api/buddy routes deployed
```

> Catatan: Jangan pernah menaruh file keystore (`*.jks`, `*.keystore`), `local.properties`, `.env*`, atau cookie sesi ke dalam git.

### GitHub Actions CI & Release Secrets

Workflow [`.github/workflows/ci-release.yml`](.github/workflows/ci-release.yml) menjalankan unit test backend + dry-run Wrangler, unit test Android, dan build APK R8 release. Untuk mengaktifkan penandatanganan rilis dan attestation otomatis pada tag `v*`, atur konfigurasi repository berikut:

- **Variables:** `MONEV_DONATION_API_BASE` (URL Cloudflare Worker; wajib diisi untuk rilis, misalnya `https://monevwidget.getkala.me`. Alamat ini ikut terbakar di dalam APK, jadi jangan pernah rilis dengan alamat `*.workers.dev`: domain itu diblokir di DNS oleh XL)
- **Secrets:**
  - `MONEV_ED25519_PUBLIC_KEY_B64` (kunci publik Ed25519 32B/SPKI base64 dari `npm run keygen`)
  - `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, dan opsional `ANDROID_KEY_PASSWORD` (jika berbeda dari password keystore)

---

## Backend Donasi Mayar.id (`backend/`)

Backend berjalan di **Cloudflare Workers** sehingga API Key Mayar dan Private Key Ed25519 tidak pernah disertakan ke dalam APK. Lihat panduan lengkap di [`backend/README.md`](backend/README.md).

Ringkasan cepat:

```bash
cd backend
npm install
npm run typecheck
npm test

# Generate pasangan kunci Ed25519 (simpan PKCS8_BASE64 sebagai secret Worker)
npm run keygen

# Buat KV namespace dan perbarui backend/wrangler.toml
npx wrangler kv namespace create DONATIONS_KV
npx wrangler kv namespace create DONATIONS_KV --preview

# Set secrets di Cloudflare Workers
npx wrangler secret put MAYAR_API_KEY
npx wrangler secret put ED25519_PRIVATE_KEY
npx wrangler secret put MAYAR_WEBHOOK_TOKEN

# Deploy
npm run deploy
```

Setelah `keygen`, masukkan nilai `RAW_32B_BASE64` (atau `SPKI_DER_BASE64`) ke property `MONEV_ED25519_PUBLIC_KEY_B64` saat build APK release (atau GitHub Actions secret `MONEV_ED25519_PUBLIC_KEY_B64`).

---

## Struktur Proyek

```text
MonevWidget/
├── .github/workflows/ci-release.yml   # CI test + build release + attestation
├── app/                               # Aplikasi Android (Kotlin, Compose, Glance, WorkManager)
│   └── src/main/java/id/monev/widget/
│       ├── data/                      # OkHttp API clients, Tink Ed25519 verifier, EncryptedSessionStore, DataStore
│       ├── domain/                    # Model, repository contracts, usecase stats/streak calculator
│       ├── ui/                        # Login WebView, Dashboard, Theme Store + QRIS, About
│       ├── widget/                    # GlanceAppWidget (2x2 & 4x2), sprite tema, bridge
│       └── worker/                    # DailyReminderScheduler, AttendanceCheckWorker, AlarmReceiver, BootReceiver
└── backend/                           # Cloudflare Workers (Mayar.id QRIS + Ed25519 license issuer)
```
