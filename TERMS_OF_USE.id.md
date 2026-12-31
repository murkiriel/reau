# Ketentuan Penggunaan

Versi 4, 25 November 2026

## Singkatnya

- REau adalah aplikasi bebas dan independen. Aplikasi ini tidak punya hubungan apa pun dengan Royal Enfield, Google, Waze, Meta, atau perusahaan lain yang disebut di sini. Nama dan merek dagang adalah milik pemiliknya masing-masing.
- Anda memakainya dengan risiko sendiri. Pembuat tidak memberi jaminan apa pun dan, sejauh mungkin, tidak bertanggung jawab atas apa pun yang disebabkan atau tidak dilakukan REau: terhadap ponsel, dasbor, motor, data, akun Anda, atau apa pun lainnya, maupun atas kecelakaan, cedera, atau denda.
- REau bisa gagal. Gambar bisa tertunda, membeku, menjadi hitam, menampilkan sesuatu yang salah, atau menghilang. Jangan pernah bergantung padanya untuk berkendara dengan aman.
- Jangan menggunakan ponsel saat berkendara.

## 1. Apa itu REau

REau membawa Android Auto di ponsel Anda ke dasbor motor lewat jaringan Wi-Fi dasbor. Ini proyek independen yang dibuat oleh seseorang yang menyukai motor dan penggemar perangkat lunak bebas. Proyek ini tidak dibuat, disetujui, didukung, atau dibantu oleh Royal Enfield, Google, Waze, atau siapa pun yang membuat dasbor, ponsel, atau aplikasi yang tampil di layar.

## 2. Lisensi dan kode sumber

REau adalah perangkat lunak bebas di bawah GNU Affero General Public License, versi 3 (AGPL-3.0). Teks lengkapnya ada di file LICENSE pada repositori proyek, dan aplikasi menampilkan kredit setiap proyek terbuka yang dimasukkannya.

Ketentuan ini tidak mencabut atau membatasi hak apa pun yang diberikan AGPL-3.0 kepada Anda: menggunakan, mempelajari, menyalin, mengubah, dan mendistribusikan ulang REau, termasuk untuk tujuan komersial, dengan syarat-syarat lisensi. Jika ada yang dalam ketentuan ini bertentangan dengan AGPL-3.0, AGPL-3.0 yang berlaku. Teks lisensi dalam bahasa Inggris adalah yang berlaku; terjemahan apa pun hanyalah bantuan.

Siapa pun yang menerima REau dapat meminta kode sumber terkait (Corresponding Source), yang ada di repositori publik proyek.

## 3. Persetujuan

Dengan mengetuk "Sudah baca dan setuju", Anda menyatakan telah membaca dan memahami ketentuan ini serta menerimanya. Jika Anda tidak menerima, jangan gunakan REau. Jika ketentuan berubah, aplikasi menampilkan versi baru dan meminta persetujuan lagi.

## 4. Keselamatan saat berkendara

- Jangan gunakan ponsel, atau ubah setelan REau, saat motor sedang bergerak. Berhentilah di tempat yang aman.
- Dasbor menampilkan apa yang dikirim Android Auto, terlambat beberapa detik. Gambar bisa membeku, menjadi gelap, atau menampilkan petunjuk yang salah (belokan yang sudah terlewat, kecepatan atau peringatan yang salah). REau tidak menggantikan perhatian dan penilaian Anda.
- Pengendaralah satu-satunya yang bertanggung jawab atas cara ia berkendara dan atas apa yang ia lakukan dengan informasi di dasbor.
- Joystick di stang dapat menjawab, menolak, dan mengakhiri panggilan, serta mengendalikan Android Auto. Sebuah perintah bisa gagal atau datang terlambat. Jangan mengandalkannya dalam situasi berisiko.

## 5. Cara kerja REau dan artinya

REau memakai fitur yang tidak dibuat untuk tujuan ini dan yang tidak didukung siapa pun:

- Ia memperkenalkan diri ke Android Auto sebagai unit utama sebuah mobil, memakai server unit utama dari mode developer Android Auto dan kredensial acuan pihak ketiga. Ini bisa berhenti berfungsi kapan saja, setelah pembaruan Android Auto, Layanan Google Play, atau ponsel, dan bisa bertentangan dengan ketentuan penggunaan pihak ketiga.
- Ia berbicara dengan dasbor melalui protokol yang direkonstruksi oleh proyek komunitas terbuka dan oleh pengujian kompatibilitas. Kompatibilitas diverifikasi dengan Tripper Dash. Pada dasbor atau firmware lain, tidak ada yang dijamin.
- Ia memakai jaringan Wi-Fi dasbor, mikrofon (untuk Gemini, yang aktif secara default), data panggilan, dan lokasi (juga aktif secara default), masing-masing hanya setelah Anda memberikan izinnya.

Jadi, memakai REau dapat, antara lain: menguras baterai dan memanaskan ponsel; mengubah jaringan Wi-Fi yang tersambung ke ponsel; mengganggu aplikasi lain; membuat dasbor berperilaku di luar dugaan, membeku, menampilkan informasi yang salah atau tidak menampilkan apa pun; memengaruhi garansi atau dukungan ponsel, dasbor, atau motor; dan membuat perusahaan pihak ketiga membatasi atau menangguhkan akun, aplikasi, atau layanan. Risiko-risiko ini Anda tanggung.

## 6. Data Anda

REau tidak punya akun, iklan, atau pengumpulan data, dan tidak mengirim apa pun ke pembuatnya; apa yang dikirim ke internet (cuaca dan pemeriksaan versi, di bawah) dikirim ke pihak ketiga, bukan ke pembuat. Layar "REau dan data Anda" menunjukkan apa yang tinggal di ponsel dan apa yang keluar darinya, serta alasannya. Singkatnya:

- Secara default REau mengirim ke dasbor, lewat Wi-Fi dasbor, gambar, lagu yang sedang diputar (dengan sampul albumnya), siapa yang menelepon, serta baterai, GPS, dan sinyal ponsel; masing-masing dapat dimatikan di setelan.
- Log diagnostik aktif secara default, hanya tinggal di ponsel, dan menghapus dirinya sendiri setelah jumlah hari yang Anda pilih (30 secara default; "Tidak pernah" adalah salah satu opsi); Anda dapat mematikannya. Rekaman video dan sesi bersifat opsional: mati secara default di aplikasi yang Anda pasang untuk berkendara dan aktif di versi uji, hanya tinggal di ponsel, dan dihapus dengan aturan yang sama seperti log (hari yang Anda pilih, batas ukuran). Isinya adalah apa yang ditampilkan dasbor (peta, rute, dan posisi Anda) serta pesan Android Auto, jadi bagikan hanya jika Anda memahami hal itu.
- Cuaca di dasbor dan cincin info aktif secara default; masing-masing punya sakelar, dan begitu lokasi diizinkan, cuaca di dasbor, yang juga dipakai cincin info, meminta data ke internet dengan posisi Anda yang dibulatkan.
- Sekali sehari, dengan internet, REau menanyakan ke GitHub (tempat proyek dipublikasikan) apakah ada versi baru; tombol "Periksa sekarang" mengajukan permintaan yang sama saat Anda mengetuknya. Permintaan hanya membawa versi REau (di User-Agent) dan tidak ada data Anda, tanpa akun, tanpa posisi, dan tanpa pengenal, dan jawabannya hanya menyebut versi mana yang terbaru; tidak ada yang diunduh atau dipasang. GitHub, seperti situs web mana pun, melihat alamat IP ponsel. Untuk mematikan pemeriksaan harian, matikan "Beri tahu jika ada pembaruan" di Setelan, Pembaruan.
- Perekaman perjalanan bersifat opsional: pada pemasangan baru sudah aktif; setelah pembaruan, REau hanya merekam jika Anda menyetujuinya atau mengaktifkannya; Anda bisa mematikannya kapan saja. Saat aktif, REau menyimpan di ponsel, lewat GPS, ke mana Anda berkendara, waktunya, dan kecepatannya; tidak ada yang dikirim ke pembuat atau ke internet, dan hanya keluar dari ponsel jika Anda membagikan atau menyimpan perjalanan. Pengecualiannya adalah “Tempat saya parkir”: saat diketuk, titik terakhir yang direkam saat dasbor atau Pod terhubung, atau yang Anda tandai di layar utama, dikirim ke aplikasi peta di ponsel Anda, yang mengikuti aturannya sendiri. File yang dibagikan bisa mengungkap tempat Anda tinggal, bekerja, atau berhenti, walaupun awal dan akhirnya disembunyikan, dan seberapa cepat Anda berkendara: periksa sebelum mengirimnya.
- "Aktifkan server jaringan" bersifat opsional dan mati secara default. Saat aktif, ia menampilkan Android Auto Anda ke perangkat lain di jaringan yang sama, dilindungi PIN tetapi tanpa enkripsi. Jangan mengaktifkannya di jaringan orang asing.
- Apa yang dilakukan Android Auto, Waze, Google Maps, Gemini, dan aplikasi lain dengan data Anda mengikuti ketentuan dan kebijakan masing-masing, di luar jangkauan REau.

## 7. Tanpa jaminan

Kutipan berikut adalah bagian 15 dari AGPL-3.0, kata demi kata, dan merupakan bagian dari ketentuan ini:

> THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT PERMITTED BY APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT HOLDERS AND/OR OTHER PARTIES PROVIDE THE PROGRAM "AS IS" WITHOUT WARRANTY OF ANY KIND, EITHER EXPRESSED OR IMPLIED, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM IS WITH YOU. SHOULD THE PROGRAM PROVE DEFECTIVE, YOU ASSUME THE COST OF ALL NECESSARY SERVICING, REPAIR OR CORRECTION.

Dengan kata sederhana: tidak ada jaminan sama sekali atas program ini. Program ditawarkan "apa adanya", tanpa jaminan apa pun, dan tanpa jaminan cocok untuk tujuan tertentu. Seluruh risiko mengenai mutu dan cara kerjanya ada pada Anda. Jika program ternyata cacat, biaya perbaikan apa pun menjadi tanggungan Anda.

## 8. Pembatasan tanggung jawab

Kutipan berikut adalah bagian 16 dari AGPL-3.0, kata demi kata, dan merupakan bagian dari ketentuan ini:

> IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING WILL ANY COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS THE PROGRAM AS PERMITTED ABOVE, BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES ARISING OUT OF THE USE OR INABILITY TO USE THE PROGRAM (INCLUDING BUT NOT LIMITED TO LOSS OF DATA OR DATA BEING RENDERED INACCURATE OR LOSSES SUSTAINED BY YOU OR THIRD PARTIES OR A FAILURE OF THE PROGRAM TO OPERATE WITH ANY OTHER PROGRAMS), EVEN IF SUCH HOLDER OR OTHER PARTY HAS BEEN ADVISED OF THE POSSIBILITY OF SUCH DAMAGES.

Dengan kata sederhana: tidak ada pembuat, pemegang hak, atau orang yang mengubah atau mendistribusikan REau yang bertanggung jawab kepada Anda atas kerugian, baik umum, khusus, insidental, maupun konsekuensial, yang timbul dari penggunaan atau ketidakmampuan menggunakan program. Itu mencakup kehilangan data, data yang menjadi salah, kerugian Anda atau pihak ketiga, dan program yang gagal bekerja dengan program lain, bahkan jika kemungkinan kerugian semacam itu telah diberitahukan.

Selain itu, dan sejauh mungkin, pembuat juga tidak bertanggung jawab atas kerusakan pada ponsel, dasbor, motor, aksesori, atau peralatan lain mana pun, atas hilangnya garansi, atas tindakan pihak ketiga terhadap akun atau aplikasi Anda, atas kecelakaan, cedera, kematian, denda, atau akibat lain dari penggunaan REau, maupun atas hal lain apa pun yang berkaitan dengannya.

## 9. Versi yang dimodifikasi

Siapa pun yang memodifikasi dan mendistribusikan REau bertanggung jawab atas versinya sendiri dan harus menjelaskan bahwa versi itu dimodifikasi, sebagaimana disyaratkan AGPL-3.0. Pembuat proyek ini tidak bertanggung jawab atas versi milik orang lain, maupun atas program yang menyamar sebagai REau.

## 10. Perubahan dan kontak

Ketentuan ini dapat berubah. Versinya tertera di bagian atas, dan aplikasi meminta persetujuan lagi saat berubah. Pertanyaan dan masalah dapat disampaikan di repositori publik proyek.

## 11. Jika sebagian tidak berlaku

Jika sebagian dari ketentuan ini tidak dapat berlaku, sisanya tetap berlaku.
