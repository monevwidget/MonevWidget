# Kitab karakter: kucing pendamping MonevWidget (draf untuk persetujuan)

Konsep: kucing pendamping yang tidur sampai pengguna absen, lalu ikut senang. Pola dari Finch yang dipakai hanya
prinsipnya (hewan peliharaan bereaksi pada tindakanmu); tidak ada aset, siluet, atau nama Finch di sini.
Nama dan sifat berasal dari pemilik aplikasi; rupa dan palet adalah usulan.

## Tujuh kucing

Aksen (`accentColorHex`) masih usulan; kontras teks di atasnya diuji sebelum dipakai.

| Nama | Jenis | Sifat | Siluet (terbaca di 48dp) | Bulu | Aksen | Kalimat khas |
|---|---|---|---|---|---|---|
| **Moci** | cewek | manja, pemalu, maunya tidur | bola gepeng hampir tanpa leher, telinga bulat kecil, ekor pom-pom | putih krim `#FFF6EC`, pipi merah muda | `#F29AB0` | "Mmm... lima menit lagi, ya?" |
| **Chlowie** | cewek | centil, sok diva, tapi rajin | ramping, ekor panjang melengkung, pita kecil di leher | kaliko putih, jingga, hitam | `#9B7FE0` | "Absen dulu dong, darling." |
| **Cimol** | cewek | ceria, selalu lapar | mungil bulat, kepala besar, ekor keriting | krem keemasan `#F4D58D` | `#F2A93B` | "Absen dulu, baru jajan!" |
| **Mbul** | cowok | gembul, santai, suka menunda | paling lebar dan pendek, pipi tembem | abu-abu belang | `#6C8EAD` | "Santai... eh, sudah absen belum?" |
| **Supri** | cowok | karyawan teladan, lugu, gampang panik | tegak dan tinggi, telinga besar, dasi kecil | tuksedo hitam-putih | `#2F4B7C` | "Siap! Eh, absennya sudah, kan?" |
| **Bejo** | cowok | beruntung, percaya diri | duduk tegak, satu tangan melambai | jingga belang kuning | `#E0A526` | "Hoki hari ini: tinggal klik absen!" |
| **Bleki** | cowok | sok misterius, sebenarnya penakut | ramping, ekor tegak berbentuk tanda tanya | hitam kebiruan `#1E2230`, mata kuning besar | `#4FB3A5` | "Aku tidak takut. Cuma... ayo absen cepat." |

Catatan keterbacaan: Bleki gelap, jadi di tema gelap butuh garis tepi terang tipis dan cakram latar sendiri (seperti
cakram maskot di widget sekarang). Chlowie dan Cimol bisa tertukar kalau hanya dilihat dari warna; siluet ekor
(panjang melengkung lawan keriting) membedakannya.

Jadi satu keluarga: semua kucing memakai bentuk mata yang sama (dua oval besar dengan pantulan), garis tepi yang
sama, dan dua nada bayangan, supaya satu pasang animasi bisa dipakai bersama.

## Aturan konsep gambar (kunci agar 3D-nya bagus)

Keluaran Hunyuan dalam mode Geometry itu tanah liat polos tanpa wajah. Mata, mulut, dan kumis tidak ikut jadi
geometri; semuanya digambar sendiri sebagai lapisan 2D di Blender. Jadi gambar konsep adalah acuan gaya dan bentuk
badan, bukan sumber wajah.

- Satu tampak depan, seluruh badan, di tengah, latar polos terang. Tanpa bayangan lantai, tanpa tekstur bulu.
- Tanpa kumis di gambar masukan (menjadi geometri sampah). Kumis digambar belakangan sebagai garis 2D.
- Ekor terpisah jelas dari badan atau melingkar yang terbaca. Ekor yang menyatu ke badan membuat pemasangan tulang gagal.
- Kaki dan lengan tidak menempel ke badan; sisakan celah supaya bisa digerakkan.
- Pilot memakai satu tampak depan. Multi-view belum teruji di TokenHub; ditambah hanya kalau sisi sampingnya gepeng.

## Pilot: Moci

Mengapa Moci: bentuk bola membulat adalah yang paling mudah buat model gambar-ke-3D, dan gerak utamanya (menggepeng,
memantul, bernapas) cocok dengan rencana pose still ditambah gerak Compose.

- Badan: bola gepeng, lebar kira-kira 1,15 kali tinggi, kepala menyatu dengan badan, empat kaki mungil terpisah.
- Telinga: dua segitiga membulat kecil. Ekor: pendek, ujungnya pom-pom, terpisah dari badan.
- Bahan akhir: putih krim datar dengan dua nada bayangan, pipi merah muda, garis tepi gelap tipis.
- Wajah (lapisan 2D): mata oval besar berpantulan, mulut kecil "w", pipi merah muda.

Pose pilot (tiga dulu): `belum absen` (duduk tegak, mata lebar, tanda seru), `sudah absen` (memantul riang, mata
melengkung), `libur` (meringkuk tidur). Dua status lain (`revisi`, `kedaluwarsa`) menyusul setelah gerbang ukuran.
Gerak yang digarap di Compose: napas, kedip, memantul, menggepeng.

## Gerbang ukuran (hasil pilot Moci, 2026-12-10)

Anggaran: sekitar 600 KB per karakter di APK dan APK total sekitar 5 MB (sekarang sekitar 2,9 MB).

| Aset | 512 px WebP | 256 px WebP |
|---|---|---|
| satu pose | 25 sampai 28 KB | 11 sampai 12 KB |
| tiga pose pilot | 80 KB | 35 KB |
| lima status (perkiraan) | sekitar 135 KB | sekitar 58 KB |
| tujuh karakter x lima status | sekitar 0,95 MB | sekitar 0,4 MB |

Keputusan yang disarankan: **F1, pose still di APK**, tidak perlu unduh setelah beli. Tujuh karakter dua ukuran
(512 untuk aplikasi, 256 untuk widget) menambah sekitar 1,35 MB, jadi APK sekitar 4,3 MB, di bawah batas 5 MB.
Anggaran 600 KB per karakter masih lega sekitar 4 kali. Angka APK adalah perkiraan dari ukuran berkas; `assembleRelease` belum dijalankan. Loop WebP beranimasi (F2) tidak perlu: napas, memantul, dan
menggepeng dikerjakan Compose pada pose still.

Ukuran kecil: sprite 256 px (widget, tampil sekitar 130 sampai 200 px) memakai goresan wajah dan siluet 1,6 kali lebih
tebal, bukan sekadar perkecilan dari 512, supaya mata tidur dan alis tetap terbaca (`moci/small_sizes.png`).

Catatan: wajah (mata, mulut) menyatu di tiap pose. Kalau nanti ingin kedip dan lirikan yang mulus, wajah dipisah
jadi lapisan kecil yang dipasang di titik jangkar yang sudah diukur Blender (`anchors.json`); biayanya hanya beberapa KB
per ekspresi.

Chlowie (kucing kedua, 2026-12-10): lima pose 512 px = 154 KB, 256 px = 70 KB, versi widget dengan cakram = 39 KB.
Tujuh karakter dengan 512 px dan versi widget kira-kira 1,4 MB, tetap di bawah anggaran. Pelajaran dari Chlowie: masukan
Hunyuan sebaiknya hanya bayangan (tanpa wajah dan bercak), karena tanda yang dilukis berubah jadi relief; bentuk yang
terpisah (kepala, pita, ekor) menjadi geometri yang bisa digerakkan; kepala butuh tulang sendiri supaya pose miring
berupa kemiringan kepala sungguhan; titik jangkar wajah dipilih sebagai simpul terdepan dalam radius kecil.

Mbul (kucing ketiga, 2026-12-10): lima pose 512 px = 115 KB, 256 px = 55 KB, versi widget dengan cakram = 34 KB. Tiga
karakter yang sudah diukur (Moci 128, Chlowie 154, Mbul 115 KB per lima pose di 512 px) menunjukkan angkanya stabil di
kisaran 115 sampai 155 KB. Pelajaran dari Mbul: skala mesh dari Hunyuan tidak selalu seragam (lebar mesh 24% lebih besar
daripada yang diprediksi dari tinggi gambar), jadi elipsoid dan posisi dicocokkan dengan data irisan, bukan dengan
konversi piksel; badan berbentuk roti dengan alas datar lebih lebar pada sumbu y daripada elipsoidnya, jadi aturan
bobot ekor diberi `x_gate` supaya tepi alas tidak ikut terseret.

Keempat karakter terakhir (2026-12-10): Cimol 137 KB, Supri 103 KB, Bejo 154 KB, Bleki 131 KB untuk lima pose 512 px;
versi widget dengan cakram 34, 26, 39, dan 29 KB. Jumlah ketujuh karakter (512 px ditambah widget) kira-kira 1,15 MB, jadi
APK sekitar 4,1 MB, masih di bawah batas 5 MB (perkiraan; build rilis belum diukur). Pelajaran: Hunyuan membatasi sekitar tiga
job serentak (job keempat ditolak, tidak memotong kredit) dan job yang gagal dengan `InnerError` cukup dikirim ulang; kucing
gelap butuh garis tepi dan garis wajah yang lebih terang dan mata berwarna (config `ink`, `face.line`, `face.eye_fill`,
`face.pupil`); mulut bisa berwarna lain dari garis mata (`face.mouth`) untuk moncong putih; lengan yang melambai adalah tulang
sendiri dengan putaran sekitar 150 derajat untuk terkulai; ekor di sisi kiri memakai `x_gate_neg`.

Ketujuh kucing sudah punya aset. Yang belum: pengecekan akhir pemilik, penyelarasan backend `tiers.ts`, build rilis. Chlowie (ekor panjang) dan Supri (dasi) bentuknya lebih rumit
untuk gambar-ke-3D dan mungkin perlu lebih dari satu percobaan.

## Gerak berlapis (2026-12-10)

Ketujuh kucing punya lapisan yang digerakkan sendiri-sendiri di aplikasi (`layers_run.py <nama>`, rincian di `README.md`). Bentuk tiap kucing:

| Kucing | Lapisan (belakang ke depan) | Catatan |
|---|---|---|
| Chlowie | ekor, badan, kepala | kepala di leher ramping; semua telinga ikut kepala |
| Mbul | ekor, badan, kepala | ekor hanya tonjolan pendek; kepala seperti kubah di atas badan roti, jadi ayunannya dibatasi |
| Cimol | ekor, badan, kepala | ekor keriting memutar sebagai satu bagian; pangkalnya tersembunyi di belakang badan |
| Supri | ekor, badan, kepala | dasi ikut badan; ujung simpul dasi di bawah dagu tertutup kepala |
| Bleki | ekor, badan, kepala | ekor tanda tanya, pangkal di belakang badan |
| Bejo | ekor (kiri), lengan kanan, badan, kepala | lengan yang melambai berputar di bahu (tulang `armR`) dan digambar di belakang badan |
| Moci | ekor, badan | tidak ada kepala terpisah (bola dengan telinga): wajah menempel di badan, dan badan "bernapas" (ditekan sedikit) di aplikasi |

Aturan keanggotaan ditulis tangan per kucing dari ukuran mesh (`layers_grid.py`, `blender/xz_depth.py`). Pangkal bagian yang berputar
dibuat dari salinan permukaan badan di belakang badan (`"copy": true`) supaya tidak ada celah saat ekor atau lengan berayun.

## Yang belum diputuskan

- Konsep Moci sudah disetujui dan digambar sendiri sebagai SVG (tanpa alat gambar pihak ketiga). Tinggal peninjauan
  akhir pemilik atas tiga pose jadi (`moci/contact_light.png`, `moci/contact_dark.png`).
- Empat karakter lama tetap sebagai koleksi "Klasik" (asumsi sejauh ini, belum dikonfirmasi).
- Selisih saldo kredit TokenHub untuk job pilot (API tidak melaporkan kredit), untuk mengisi log di `assets-provenance.md`.
