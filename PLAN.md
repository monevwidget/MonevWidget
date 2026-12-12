# MonevWidget — Blueprint & Implementation Plan (Android)

Dokumen ini adalah rencana arsitektur dan implementasi **MonevWidget**, aplikasi Android ringan untuk memantau progres magang, status absen harian, notifikasi adaptif, dan widget homescreen untuk **Monev MagangHub Kemnaker**.

---

## 1. Hasil API Spike (Temuan Lapangan)

Berdasarkan inspeksi langsung terhadap `https://monev.maganghub.kemnaker.go.id`:
- **Frontend:** Nuxt 3 SPA (`window.__NUXT__.config.public`)
- **API Base:** `https://monev-api.maganghub.kemnaker.go.id/api/v1`
- **SSO Login:** `https://account.kemnaker.go.id/auth/login`
- **Mekanisme Auth:**
  - Header `Authorization: Bearer <token>` (disimpan di frontend sebagai `monev_access_token` pada `sessionStorage` / cookie) + `credentials: include`.
  - Dilindungi WAF Cloudflare (`cf_clearance`) dan Alibaba Cloud (`acw_tc`).
  - **Implikasi Teknis:** Login harus melalui `WebView` resmi agar challenge WAF & SSO SiapKerja berjalan normal. Setelah user mendarat di `/dashboard`, aplikasi mengambil `monev_access_token` via `evaluateJavascript` sekaligus cookie dari `CookieManager`, menyamakan `User-Agent` dengan WebView saat memanggil API via `OkHttp`.
- **Endpoint Utama:**
  - `GET /attendances` — data & kalender kehadiran
  - `GET /daily-logs` — data logbook harian & status (`NEEDS_REVISION`, dll.)
  - Endpoint profil peserta — identitas, tanggal mulai/selesai magang, status peserta (`PARTICIPANT_INACTIVE`, dll.), dan kode wilayah (untuk filter hari libur `NATIONAL`/`PROVINCE`).
- **Palet Status Resmi:**
  - Hadir disetujui: `#18A05E` (Hijau)
  - Tidak Hadir / Ditolak: `#D72638` (Merah)
  - Perlu Perbaikan: `#B85C00` (Oranye)
  - Hari Libur: `#253858` (Biru Gelap)
  - Belum Diisi: `#7C889B` (Abu-abu)

---

## 2. Tech Stack & Target Ukuran

| Komponen | Pilihan | Alasan |
|---|---|---|
| **Bahasa & UI** | Kotlin + Jetpack Compose (Material 3) | Ringan, deklaratif, tanpa bloat framework cross-platform |
| **Homescreen Widget** | Jetpack Glance (`androidx.glance`) | API resmi Android untuk widget modern berbasis Compose |
| **Animasi In-App** | Lottie Compose + Compose Animation | Ukuran kecil, halus untuk preview & layar utama |
| **Networking & JSON** | OkHttp + Kotlinx Serialization | Ringan & cepat (lebih kecil dibanding Retrofit + Gson) |
| **Local Cache** | Jetpack DataStore / Room | Menyimpan snapshot data terakhir untuk mode offline |
| **Secure Storage** | Android Keystore + EncryptedSharedPreferences | Menyimpan token & cookie secara terenkripsi |
| **Background & Notif** | WorkManager + AlarmManager (`setExactAndAllowWhileIdle`) | Akurat untuk pengingat jam 17:00 & adaptif 18:00–23:00 |
| **Target SDK** | `minSdk = 26` (Android 8.0), `targetSdk = 35` | >95% device aktif, NotificationChannel & Keystore native |
| **Estimasi APK** | **~3–6 MB** (R8 + `shrinkResources = true`) | Cepat diunduh langsung dari GitHub Releases |

---

## 3. Arsitektur Aplikasi

Menggunakan pola **Clean Modular Architecture** (ringkas, tanpa over-engineering):

```text
app/
├── data/
│   ├── remote/        # OkHttp client, MonevApiService, WAF/User-Agent interceptor
│   ├── local/         # EncryptedTokenStore, OfflineCacheStore (DataStore)
│   └── repository/    # MonevRepository (single source of truth + offline fallback)
├── domain/
│   ├── model/         # AttendanceSummary, ProgressStats, ThemePack, LicensePayload
│   └── usecase/       # CalculateStreakUseCase, VerifyLicenseUseCase
├── ui/
│   ├── auth/          # SiapKerjaWebViewScreen (intercept token + cookies)
│   ├── dashboard/     # DashboardScreen (progress %, countdown, streak, preview animasi)
│   ├── themes/        # ThemeStoreScreen + Lottie preview + Mayar QRIS bottom sheet
│   └── about/         # AboutScreen (SHA-256 fingerprint checker, versi, link GitHub)
├── widget/
│   ├── MonevWidget.kt         # GlanceAppWidget (ukuran 2x2 ringkas & 4x2 detail)
│   ├── MonevWidgetReceiver.kt # BroadcastReceiver untuk update widget
│   └── WidgetThemeAssets.kt   # Mapping tema -> Dynamic State Sprite (merah/hijau/libur)
└── worker/
    ├── DailyReminderScheduler.kt # Jadwal Exact Alarm 17:00 & per jam 18:00-23:00
    ├── AttendanceCheckWorker.kt  # Cek API -> update widget -> notif atau stop alarm
    └── BootReceiver.kt           # Jadwalkan ulang alarm setelah HP restart
```

---

## 4. Fitur Inti MVP v1.0

1. **Login SiapKerja & Identitas**
   - Login via WebView ke `account.kemnaker.go.id` -> simpan `monev_access_token`, cookies, dan profil peserta terenkripsi.
   - Penanganan sesi kedaluwarsa (`401` / `cf_clearance` expired): tampilkan status "Sesi habis, ketuk untuk login ulang" di widget & kirim 1 notif pengingat login.
2. **Dashboard Ringkas & Mode Offline**
   - Persentase progres magang + countdown sisa hari magang.
   - Streak absen berturut-turut & ringkasan riwayat 7 hari terakhir.
   - Jika tidak ada internet, tampilkan data cache terakhir beserta label *"Terakhir diperbarui: ..."*.
3. **Homescreen Widget (Hybrid Theme)**
   - **2x2 (Ringkas):** Karakter/sprite tema, status hari ini (Merah = Belum Absen, Hijau = Sudah Absen), persentase progres.
   - **4x2 (Detail):** Tambahan sisa hari, streak, dan tanggal terakhir sinkronisasi.
   - **Animasi Tema:** Di dalam aplikasi pakai animasi Lottie penuh; di widget pakai **Dynamic State Sprite** (ekspresi karakter & warna berubah sesuai status).
4. **Notifikasi Adaptif (17:00 & 18:00–23:00)**
   - Jam `17:00` WIB: cek API. Jika sudah absen, widget jadi hijau dan tidak ada notif. Jika belum, kirim notif pengingat dan jadwalkan cek berikutnya jam `18:00`.
   - Jam `18:00` s/d `23:00`: cek tiap jam. **Berhenti otomatis** begitu terdeteksi sudah absen (baik via aplikasi maupun web).
   - Di dalam aplikasi, tampilkan tips ringan untuk menonaktifkan *Battery Optimization* agar alarm tetap jalan di HP Xiaomi/Oppo/Vivo.

---

## 5. Arsitektur Donasi Mayar.id & Anti-Scam

### A. Backend Ringan (Cloudflare Workers / Vercel — Gratis)
API Key Mayar **tidak pernah** disimpan di dalam APK.

- **`POST /api/donate/create`**
  - Input: `user_hash` (SHA-256 dari ID peserta) + `tier` (`kopi_10k` = Rp10.000, satu paket supporter yang membuka semua tema; `esteh_5k` = Rp5.000 dan `paket_25k` = Rp25.000 adalah tier lama yang tetap diterima, dan lisensi apa pun yang valid dianggap paket penuh di aplikasi).
  - Proses: Memanggil API Mayar.id untuk membuat pembayaran QRIS dinamis.
  - Output: `transaction_id`, `qris_payload` / `qris_image_url`, `expires_at`.
- **`POST /api/webhook/mayar`**
  - Verifikasi signature webhook resmi Mayar.
  - Jika status `PAID`: buat payload lisensi `{ user_hash, unlocked_themes, issued_at }` dan tanda tangani menggunakan **Ed25519 Private Key** di server.
- **`GET /api/donate/status?tx=<id>`**
  - Aplikasi melakukan polling ringan saat modal QRIS terbuka; setelah lunas, aplikasi menerima **Signed License Token**, memverifikasinya menggunakan **Ed25519 Public Key** yang tertanam di APK, lalu membuka tema secara lokal & permanen (terikat ke `user_hash`).
- **Lisensi v2 (terikat satu HP)** — dibuat hanya jika `POST /api/donate/create` menerima `device_key`: titik publik P-256 dari Android Keystore, base64url `x || y`. Tanpa itu server masih menerbitkan lisensi v1, yang tetap tidak pernah kedaluwarsa dan tetap tidak bisa ditarik.
  - Payload v2 = payload v1 + `v: 2`, `tx`, `device_key`, `expires_at` (30 hari). Aplikasi menolak v2 bila `device_key` bukan kunci HP ini, dan tema terkunci setelah `expires_at` atau setelah jam HP mundur lebih dari sehari dari waktu terakhir yang tercatat. Waktu tercatat itu diganti dengan jam HP setiap kali server menerima bukti perpanjangan atau pindah HP, karena server hanya menerima bukti yang bertanggal sama dengan jam server; jam yang pernah maju tidak membuat lisensi terkunci terus setelah diperpanjang.
  - **Perpanjang:** `POST /api/license/refresh` (`license_token`, `ts`, `sig`), otomatis saat sisa waktu kurang dari 7 hari, di setiap awal proses dan saat layar tema dibuka. Bukti kepemilikan kunci = tanda tangan ECDSA P-256 atas `monevwidget-license-v2:refresh:<tx>:<ts>` (`ts` epoch ms, toleransi 5 menit); tanda tangan DER dari Keystore dikonversi ke `r || s` 64 byte.
  - **Pindah HP:** `POST /api/license/restore` (`user_hash`, `device_key` HP baru, `reference`, `ts`, `sig` atas `monevwidget-license-v2:restore:<reference>:<ts>`). `reference` adalah id transaksi aplikasi (ditampilkan sebagai kode pemulihan) atau id transaksi Mayar di struk. Maksimal 5 kali; HP lama setelah itu mendapat `410 license_moved`.
  - **Tarik:** `revoked_at` di record transaksi; semua route lisensi menjawab `410 license_revoked`.
  - Tracking Teman memakai bukti yang sama (`…:buddy:<tx>:<ts>`) di `register` dan `profile`; token v2 tanpa bukti dihitung bukan supporter.
  - Kontrak lengkap dan resep uji di runtime nyata: `backend/README.md`, bagian "Version 2".

### B. Perlindungan Anti-Scam (Verifikasi Keaslian APK)
1. **Satu Signing Key Permanen:** Keystore rilis disimpan di GitHub Actions Secrets (tidak pernah di-commit).
2. **Publikasi SHA-256 Fingerprint:** Ditampilkan jelas di `README.md` GitHub Releases dan di menu **Tentang Aplikasi** (aplikasi membaca signing certificate-nya sendiri via `PackageManager` sehingga user bisa membandingkan).
3. **GitHub Artifact Attestation:** Workflow GitHub Actions menggunakan `actions/attest-build-provenance` pada setiap rilis APK, membuktikan APK benar-benar di-build dari repository resmi.

---

## 6. Tahapan Eksekusi (Roadmap)

- **Fase 1 — Project Scaffold & Auth Spike:** Setup project Kotlin/Compose/Glance, R8 config, WebView SSO login + token/cookie extractor, dan unit test parser JSON Monev.
- **Fase 2 — Core Dashboard & Offline Cache:** Implementasi `MonevRepository`, hitung progres/countdown/streak, UI Dashboard + Lottie preview, dan mode offline.
- **Fase 3 — Widget & Notifikasi Adaptif:** Implementasi `MonevWidget` (2x2 & 4x2), `DailyReminderScheduler` (17:00 & 18:00–23:00 auto-stop), dan pengujian Doze mode.
- **Fase 4 — Sistem Tema, Backend Mayar & Release Pipeline:** Deploy Cloudflare Worker (Mayar QRIS + Ed25519 license), integrasi bottom sheet donasi di app, setup GitHub Actions release + SHA-256 attestation.
