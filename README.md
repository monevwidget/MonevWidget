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
- [Donasi dan pengembangan](#donasi-dan-pengembangan)
- [Privasi](#privasi)
- [Batasan](#batasan)
- [Pengembangan](#pengembangan)
- [Lisensi](#lisensi)
- [Sangkalan](#sangkalan)
- [Laporan masalah](#laporan-masalah)

## Tangkapan layar

| Widget layar utama (2×2) | Widget layar utama (4×2) | Tracking Grup & ikon tema kucing |
|:---:|:---:|:---:|
| <img src="docs/images/widget-2x2.png" alt="Widget MonevWidget ukuran 2x2 dengan tema kucing Moci dan status sudah absen" width="260"> | <img src="docs/images/widget-4x2.png" alt="Widget MonevWidget ukuran 4x2 dengan progress magang dan peringatan belum absen" width="280"> | <img src="docs/images/friends.png" alt="Layar Tracking Grup dengan kode grup, notifikasi per jam, dan ikon tema kucing tiap anggota" width="280"> |

| Dashboard setelah absen tercatat | Mode gelap saat belum absen | Panduan pengingat | Auto-Input terjadwal |
|:---:|:---:|:---:|:---:|
| <img src="docs/images/dashboard-checked-in.png" alt="Dashboard MonevWidget dengan status sudah absen hari ini" width="220"> | <img src="docs/images/dashboard-dark.png" alt="Dashboard MonevWidget dalam mode gelap dengan status belum absen" width="220"> | <img src="docs/images/reminders.png" alt="Panduan empat langkah untuk menyiapkan pengingat" width="220"> | <img src="docs/images/auto-input.png" alt="Layar Auto-Input dengan pilihan jam kirim" width="220"> |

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

- **Widget layar utama.** Status absen hari ini, progres magang, sisa hari, dan rentetan absen (*streak*) terlihat langsung tanpa membuka aplikasi. Mendukung tata letak 2×2 dan 4×2.
- **Pengingat harian.** Pukul 17.00 waktu setempat, aplikasi memeriksa status absensi. Jika belum terisi, pengingat diulang setiap jam dari pukul 18.00 sampai 23.00, dan berhenti setelah absensi tercatat atau jika hari itu libur.
- **Mode luring (*offline*).** Data dari pemeriksaan terakhir disimpan di ponsel, sehingga dashboard dan widget tetap dapat dibaca ketika koneksi internet tidak tersedia.
- **Auto-Input terjadwal.** Jaring pengaman bagi pengguna yang berisiko lupa absen. Pengguna menulis draft laporan untuk hari itu dan dapat memilih jam kirim otomatis (rentang 17.00–23.55 WIB, default 23.50 WIB) dengan pengingat 20 menit sebelumnya. Hanya draft hari yang sama yang pernah dikirim. Fitur ini nonaktif secara bawaan, disertai tombol **Uji coba** untuk simulasi tanpa mengirim.
- **Tracking Grup.** Buat grup atau gabung cukup dengan satu kode grup (`GR-XXXX-YYYY`), lengkap dengan avatar kucing tema masing-masing anggota, batas 48 jam kedaluwarsa status, tombol colek via WhatsApp, serta sakelar opsional pengingat per jam mulai 19.30 bila ada anggota yang terkonfirmasi belum absen. Akun gratis dapat membuat 1 grup (maksimal 5 anggota) dan tetap dapat bergabung ke grup teman mana pun.
- **Tema kucing.** Selain tema bawaan gratis, tujuh tema kucing tambahan (Moci, Chlowie, Mbul, Cimol, Supri, Bejo, dan Bleki) tersedia untuk mempercantik widget dan ikon profil grup.
- **Mode gelap.** Tampilan mengikuti pengaturan sistem Android.

## Donasi dan pengembangan

MonevWidget gratis digunakan tanpa iklan maupun fitur berbayar wajib. Kontribusi sukarela sebesar Rp10.000 melalui QRIS Mayar.id ditujukan murni untuk membantu biaya server, domain, dan pengembangan aplikasi agar proyek ini tetap aktif dan terawat.

Sebagai bentuk terima kasih bagi kontributor, aplikasi membuka seluruh koleksi tema kucing dan menaikkan kuota pembuatan grup Tracking Grup hingga 5 grup (masing-masing sampai 200 anggota). Lisensi diterbitkan dengan tanda tangan Ed25519 yang terikat ke perangkat (dapat dipindahkan antar ponsel dengan kode pemulihan hingga 5 kali), sementara lisensi versi 0.1.2 dan sebelumnya tetap berlaku permanen tanpa perubahan.

## Privasi

MonevWidget memakai akun SIAPkerja milik pengguna sendiri. Data yang disimpan di ponsel atau dikirim ke server dijelaskan pada bagian ini:

- **Login.** Proses login berlangsung di halaman resmi Kementerian Ketenagakerjaan di dalam aplikasi. Kata sandi tidak disimpan oleh aplikasi; token sesi dan cookie disimpan di dalam penyimpanan terenkripsi yang dilindungi Android Keystore.
- **Server donasi.** Untuk menerbitkan tanda terima dukungan sukarela, aplikasi mengirim hash SHA-256 dari ID peserta dan kunci publik perangkat. Token SIAPkerja tidak pernah dikirim.
- **Tracking Grup.** Jika diaktifkan secara sukarela, server hanya menyimpan nama panggilan, pilihan ikon tema kucing, status absen hari ini, rentetan absen, dan tanggal keanggotaan grup. Menonaktifkan fitur ini menghapus seluruh data tersebut dari server.
- **Pemeriksaan rilis.** Aplikasi membaca API publik GitHub paling banyak sekali sehari tanpa menyertakan data pribadi.
- **Tanpa iklan dan pelacak.** Aplikasi tidak memuat SDK iklan maupun pelacak.

Aplikasi meminta izin koneksi internet, notifikasi, alarm tepat waktu, pengaturan baterai, dan pemasangan pembaruan. Izin lokasi, kamera, mikrofon, dan kontak tidak diminta.

## Batasan

- Pada ponsel merek Tecno, Infinix, dan itel, alarm aplikasi dapat tertahan oleh sistem sampai aplikasi dibuka. Panduan **Siapkan Pengingat** di dalam aplikasi memandu pengaturan izin yang mengurangi risiko ini.
- Waktu pengiriman Auto-Input dan pengingat grup bergantung pada penjadwalan alarm Android, sehingga ketepatan hingga detik tidak dijamin pada perangkat dengan pembatasan daya agresif.
- Karena aplikasi membaca data langsung dari Monev MagangHub, perubahan pada situs tersebut dapat mengganggu aplikasi sampai pembaruan tersedia.
- Android menyegarkan widget secara berkala minimal setiap 30 menit. Untuk melihat data terbaru seketika, ketuk tombol segarkan pada widget.

## Pengembangan

Aplikasi ditulis dalam Kotlin dengan Jetpack Compose, dan widget layar utama dibangun dengan Jetpack Glance. Penjadwalan alarm memakai AlarmManager serta WorkManager, sedangkan data lokal disimpan secara terenkripsi. Backend berjalan di Cloudflare Workers dengan Cloudflare KV dan Cloudflare D1 (`BUDDY_DB`), terhubung ke Mayar Headless API, serta menandatangani token dengan Ed25519.

Build memerlukan JDK 17 sampai 23 dan Android SDK Platform 35.

```bash
# Menjalankan unit test backend
cd backend && npm run typecheck && npm test

# Menjalankan unit test Android
./gradlew :app:testDebugUnitTest --console=plain

# Membangun APK debug
./gradlew :app:assembleDebug --console=plain

# Membangun APK release
./gradlew :app:assembleRelease --console=plain \
  -PMONEV_DONATION_API_BASE="https://monevwidget.getkala.me" \
  -PMONEV_ED25519_PUBLIC_KEY_B64="<kunci publik Ed25519>" \
  -PMONEV_BUDDY_ENABLED=true
```

Rilis resmi dibangun dan ditandatangani oleh GitHub Actions setiap tag `v*` diterbitkan. Petunjuk menyiapkan backend, termasuk migrasi D1 dan penerapan Worker, tersedia di [`backend/README.md`](backend/README.md). Gambaran arsitektur aplikasi ada di [`PLAN.md`](PLAN.md).

```text
MonevWidget/
├── app/                    # Aplikasi Android (Kotlin, Compose, Glance)
│   └── src/main/java/id/monev/widget/
│       ├── data/           # Klien API, penyimpanan terenkripsi, verifikasi lisensi
│       ├── domain/         # Model, kontrak repository, aturan bisnis
│       ├── ui/             # Login, dashboard, tema, Tracking Grup, Auto-Input
│       ├── widget/         # Widget layar utama
│       └── worker/         # Pengingat harian, pengingat grup, dan Auto-Input
├── backend/                # Cloudflare Workers (KV + D1) untuk donasi, lisensi, dan grup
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
