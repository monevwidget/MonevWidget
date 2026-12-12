# MonevWidget

[![Rilis](https://img.shields.io/github/v/release/monevwidget/MonevWidget)](https://github.com/monevwidget/MonevWidget/releases/latest)
[![Status build](https://github.com/monevwidget/MonevWidget/actions/workflows/ci-release.yml/badge.svg)](https://github.com/monevwidget/MonevWidget/actions/workflows/ci-release.yml)
[![Unduhan](https://img.shields.io/github/downloads/monevwidget/MonevWidget/total)](https://github.com/monevwidget/MonevWidget/releases)
[![Lisensi](https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-blue)](LICENSE.md)

Aplikasi Android untuk peserta magang yang wajib mengisi absensi harian di [Monev MagangHub](https://monev.maganghub.kemnaker.go.id), sistem monitoring dan evaluasi Kementerian Ketenagakerjaan. MonevWidget menampilkan status absensi pada widget di layar utama dan mengirim pengingat sebelum batas pengisian pukul 23.59 WIB.

## Daftar isi

- [Tangkapan layar](#tangkapan-layar)
- [Unduh](#unduh)
- [Fitur](#fitur)
- [Donasi dan lisensi](#donasi-dan-lisensi)
- [Privasi](#privasi)
- [Batasan](#batasan)
- [Pengembangan](#pengembangan)
- [Lisensi](#lisensi)
- [Sangkalan](#sangkalan)
- [Laporan masalah](#laporan-masalah)

## Tangkapan layar

| Dashboard setelah absen tercatat | Mode gelap saat belum absen | Tracking Teman |
|:---:|:---:|:---:|
| <img src="docs/images/dashboard-checked-in.png" alt="Dashboard MonevWidget dengan status sudah absen hari ini" width="280"> | <img src="docs/images/dashboard-dark.png" alt="Dashboard MonevWidget dalam mode gelap dengan status belum absen" width="280"> | <img src="docs/images/friends.png" alt="Layar Tracking Teman dengan daftar teman" width="280"> |

| Panduan menyiapkan pengingat | Auto-Input 23:50 |
|:---:|:---:|
| <img src="docs/images/reminders.png" alt="Panduan empat langkah untuk menyiapkan pengingat" width="280"> | <img src="docs/images/auto-input.png" alt="Layar Auto-Input 23:50" width="280"> |

## Unduh

APK resmi hanya didistribusikan melalui halaman [GitHub Releases](https://github.com/monevwidget/MonevWidget/releases/latest). MonevWidget memerlukan Android 8.0 (API level 26) atau versi yang lebih baru, dengan ukuran APK sekitar 5 MB.

1. Unduh berkas `MonevWidget-<versi>.apk` dari halaman rilis.
2. Buka berkas tersebut. Jika Android meminta izin untuk memasang aplikasi dari sumber tak dikenal, berikan izin itu kepada aplikasi pembuka berkas, misalnya pengelola berkas atau peramban.
3. Ikuti pemasang Android sampai proses selesai.

Pembaruan berikutnya dapat dilakukan dari menu **Tentang Aplikasi**. Aplikasi mengunduh rilis baru, lalu memeriksa nama paket, nomor versi, sertifikat penanda tangan, dan hash SHA-256 berkasnya sebelum pemasang Android dibuka. Pemeriksaan rilis berjalan sendiri paling banyak sekali sehari, dan dapat dimatikan di menu yang sama.

### Memeriksa keaslian APK

- **Saat memperbarui dari dalam aplikasi.** Pemeriksaan paket yang dijelaskan pada bagian [Unduh](#unduh) berjalan otomatis. Sidik jari SHA-256 sertifikat yang terpasang di ponsel dapat dilihat di menu **Tentang Aplikasi**, dan sidik jari rilis resmi dicantumkan pada setiap halaman rilis. Jika keduanya berbeda, jangan pasang berkas tersebut.
- **Saat mengunduh sendiri.** Unduh `SHA256SUMS.txt` dari halaman rilis yang sama, lalu jalankan `sha256sum -c SHA256SUMS.txt` di folder yang berisi APK. Setiap rilis juga dilengkapi build provenance attestation dari GitHub Actions, yang dapat diperiksa dengan `gh attestation verify MonevWidget-<versi>.apk --owner monevwidget`.

## Fitur

- **Widget layar utama.** Status absen hari ini, progres magang, sisa hari, dan rentetan absen (*streak*) terlihat tanpa membuka aplikasi. Widget berukuran 2×2 saat pertama dipasang dan dapat diperbesar sampai sekitar 4×2.
- **Pengingat harian.** Pukul 17.00 waktu setempat, aplikasi memeriksa status absensi. Jika belum terisi, pengingat diulang setiap jam dari pukul 18.00 sampai 23.00, dan berhenti setelah absensi tercatat atau jika hari itu libur.
- **Mode luring (*offline*).** Data dari pemeriksaan terakhir disimpan di ponsel, sehingga dashboard dan widget tetap dapat dibaca ketika koneksi internet tidak tersedia.
- **Auto-Input 23:50.** Fitur ini ditujukan bagi pengguna yang berisiko lupa mengisi absen. Pengguna menulis draft laporan hari itu, dan draft dikirim sendiri pukul 23.50 jika absensi masih kosong. Fitur ini nonaktif secara bawaan; tombol **Uji coba** menjalankan pemeriksaan yang sama tanpa mengirim apa pun.
- **Tracking Teman.** Pengguna dapat melihat status absen teman magang dan mengirim tautan WhatsApp kepada teman yang belum absen. Persetujuan diperlukan dari kedua pihak sebelum status absen saling terlihat. Pengguna gratis dapat terhubung dengan 5 teman, dan donatur dengan 200 teman.
- **Tema kucing.** Selain satu kucing pendamping yang tersedia gratis, tujuh kucing lain, yaitu Moci, Chlowie, Mbul, Cimol, Supri, Bejo, dan Bleki, terbuka sebagai bonus donasi.
- **Mode gelap.** Tampilan mengikuti pengaturan sistem Android.

## Donasi dan lisensi

MonevWidget gratis dan tidak menampilkan iklan. Pengguna yang ingin mendukung pengembangan dapat berdonasi sebesar Rp10.000 satu kali. Donasi tersebut membuka tujuh tema kucing dan batas Tracking Teman sebanyak 200 teman di ponsel donatur.

Pembayaran dilakukan melalui QRIS dengan Mayar.id. Donasi yang sudah diterima kemudian diterbitkan sebagai lisensi yang terikat ke satu ponsel, dengan ketentuan:

- Lisensi berlaku selama 30 hari dan diperpanjang sendiri selama ponsel terhubung ke internet minimal sekali sebulan.
- Jika ponsel lebih dari 30 hari tidak terhubung ke internet, tema bonus terkunci sampai ponsel kembali daring.
- Kode pemulihan yang ditampilkan setelah pembayaran dapat dipakai untuk memindahkan lisensi ke ponsel lain, paling banyak 5 kali.
- Lisensi dapat dicabut jika pembayaran donasinya dibatalkan.
- Lisensi dari versi 0.1.2 dan sebelumnya tidak berubah. Lisensi tersebut tidak terikat ke ponsel dan tidak memiliki masa berlaku.

## Privasi

MonevWidget memakai akun SIAPkerja milik pengguna sendiri. Data yang disimpan di ponsel atau dikirim ke server dijelaskan pada bagian ini:

- **Login.** Proses login berlangsung di halaman resmi Kementerian Ketenagakerjaan di dalam aplikasi. Kata sandi tidak disimpan oleh aplikasi; token sesi dan cookie disimpan di dalam penyimpanan terenkripsi yang dilindungi Android Keystore.
- **Server donasi.** Untuk keperluan donasi, aplikasi mengirim hash SHA-256 dari ID peserta beserta jumlah donasinya. Kunci publik ponsel ikut dikirim untuk mengikat lisensi ke perangkat tersebut. Token SIAPkerja tidak dikirim ke server ini.
- **Tracking Teman.** Jika fitur ini diaktifkan, server menyimpan nama panggilan, status absen hari ini, rentetan absen, dan tanggal. Menonaktifkan fitur ini menghapus data tersebut dari server.
- **Pemeriksaan rilis.** Aplikasi membaca API publik GitHub paling banyak sekali sehari. Permintaan ini tidak menyertakan data lain selain alamat IP pengguna.
- **Tanpa iklan dan pelacak.** Aplikasi tidak memuat SDK iklan maupun pelacak.

Aplikasi meminta izin koneksi internet, notifikasi, alarm tepat waktu, pengaturan baterai, dan pemasangan pembaruan. Izin lokasi, kamera, mikrofon, dan kontak tidak diminta.

## Batasan

- Pada ponsel merek Tecno, Infinix, dan itel, alarm aplikasi dapat tertahan oleh sistem sampai aplikasi dibuka. Panduan **Siapkan Pengingat** di dalam aplikasi memandu pengaturan izin yang mengurangi risiko ini.
- Waktu pengiriman Auto-Input bergantung pada alarm Android, sehingga pengiriman pukul 23.50 tidak dijamin tepat waktu.
- Karena aplikasi membaca data langsung dari Monev MagangHub, perubahan pada situs tersebut dapat mengganggu aplikasi sampai pembaruan tersedia.
- Android menyegarkan widget sekali setiap 30 menit. Untuk melihat data terbaru, ketuk tombol segarkan pada widget.

## Pengembangan

Aplikasi ditulis dalam Kotlin dengan Jetpack Compose, dan widget layar utama dibangun dengan Jetpack Glance. Penjadwalan alarm memakai AlarmManager serta WorkManager, sedangkan data lokal seperti sesi login dan preferensi tema disimpan di DataStore. Backend donasi berjalan di Cloudflare Workers dengan Cloudflare KV. Backend ini terhubung ke Mayar Headless API dan menandatangani lisensi dengan Ed25519.

Build memerlukan JDK 17 sampai 23 dan Android SDK Platform 35.

```bash
# Menjalankan unit test
./gradlew :app:testDebugUnitTest --console=plain

# Membangun APK debug
./gradlew :app:assembleDebug --console=plain

# Membangun APK release
./gradlew :app:assembleRelease --console=plain \
  -PMONEV_DONATION_API_BASE="https://monevwidget.getkala.me" \
  -PMONEV_ED25519_PUBLIC_KEY_B64="<kunci publik Ed25519>" \
  -PMONEV_BUDDY_ENABLED=true
```

Rilis resmi dibangun dan ditandatangani oleh GitHub Actions setiap tag `v*` diterbitkan. Petunjuk menyiapkan backend, termasuk pembuatan kunci dan penerapan Worker, tersedia di [`backend/README.md`](backend/README.md). Gambaran arsitektur aplikasi ada di [`PLAN.md`](PLAN.md).

```text
MonevWidget/
├── app/                    # Aplikasi Android (Kotlin, Compose, Glance)
│   └── src/main/java/id/monev/widget/
│       ├── data/           # Klien API, penyimpanan terenkripsi, verifikasi lisensi
│       ├── domain/         # Model, kontrak repository, aturan bisnis
│       ├── ui/             # Login, dashboard, tema, Tracking Teman, Auto-Input
│       ├── widget/         # Widget layar utama
│       └── worker/         # Pengingat dan Auto-Input
├── backend/                # Cloudflare Workers untuk donasi dan lisensi
├── docs/images/            # Tangkapan layar untuk README
└── tools/                  # Pipeline pembuatan aset kucing
```

## Lisensi

Kode sumber MonevWidget dilisensikan di bawah [PolyForm Noncommercial License 1.0.0](LICENSE.md). Siapa pun dapat mengubah dan mendistribusikan ulang aplikasi ini untuk keperluan nonkomersial, termasuk oleh organisasi nirlaba dan lembaga pemerintah. Penggunaan komersial memerlukan izin dari pemilik proyek. Karena membatasi penggunaan komersial, lisensi ini tidak memenuhi definisi *open source* dari Open Source Initiative.

Pustaka pihak ketiga tetap tunduk pada lisensinya masing-masing. Lisensi font Nunito tersedia di [`third_party/fonts/Nunito-OFL.txt`](third_party/fonts/Nunito-OFL.txt).

## Sangkalan

MonevWidget adalah aplikasi pihak ketiga dan tidak berafiliasi dengan Kementerian Ketenagakerjaan, MagangHub, maupun SIAPkerja. Pengguna bertanggung jawab atas isi laporan yang dikirim melalui fitur Auto-Input.

## Laporan masalah

Kerusakan dan usulan fitur dapat dilaporkan melalui [GitHub Issues](https://github.com/monevwidget/MonevWidget/issues). Sertakan versi aplikasi dan model ponsel, beserta langkah untuk mengulang masalahnya.
