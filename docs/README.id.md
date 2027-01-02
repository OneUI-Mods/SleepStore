# SleepStore

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/SleepStore?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/SleepStore/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/SleepStore/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/SleepStore/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/SleepStore?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/SleepStore/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | **Bahasa Indonesia** | [Türkçe](README.tr.md) | [Español](README.es.md)

Tetap simpan aplikasi di daftar **Aplikasi tidur nyenyak** Samsung sambil tetap memeriksa pembaruan di Google Play Store atau Galaxy Store. SleepStore menampilkan aplikasi tersebut hanya ke toko yang Anda pilih di Vector, sembari mempertahankan pembatasan latar belakang Samsung serta status aplikasi yang dinonaktifkan secara manual.

[OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Unduh APK bertanda tangan](https://github.com/OneUI-Mods/SleepStore/releases/latest) · [Laporkan masalah](https://github.com/OneUI-Mods/SleepStore/issues/new)

## Kompatibilitas

| Persyaratan | Detail |
| --- | --- |
| Perangkat | Samsung Galaxy (`arm64-v8a`) dengan Android 15 (`minSdk 35`) atau lebih baru yang memiliki API nonaktif otomatis Samsung (target Android 16 / `targetSdk 36`; mendukung Android 15, 16, dan 17) |
| Framework | Vector atau framework lain yang mendukung libxposed API 102 |
| Toko target | Google Play Store, Galaxy Store, serta toko atau pembaru lain seperti Aurora Store dan Obtainium |

Ketersediaan dan pemasangan pembaruan mengikuti aturan kompatibilitas serta jadwal rilis bertahap masing-masing toko. Lihat detail per perangkat dan versi di [catatan validasi perangkat](validation.md).

## Pengaturan awal

1. Pasang APK bertanda tangan dari [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [GitHub Releases](https://github.com/OneUI-Mods/SleepStore/releases/latest).
2. Di Vector, aktifkan **SleepStore** lalu tambahkan toko yang Anda gunakan ke cakupan (scope) modul. Jika memakai beberapa profil Android, atur cakupan secara terpisah untuk tiap profil.
3. Paksa berhenti toko yang dipilih satu kali lalu buka kembali, kemudian periksa pembaruan seperti biasa.

Untuk memeriksa status koneksi, tambahkan juga **SleepStore sendiri** ke dalam cakupan. Status koneksi di layar pengaturan hanya menunjukkan koneksi proses SleepStore sendiri; pastikan di Vector bahwa setiap toko target juga masuk dalam cakupan profil yang sama.

## Memperbarui atau menonaktifkan

- **Untuk memperbarui**, pasang APK bertanda tangan menimpa versi yang ada. Paksa berhenti dan buka ulang toko target sekali jika pembaruan panas Vector belum berlaku atau saat meningkatkan dari versi 0.2.4 atau lebih lama di Android 17.
- **Untuk menonaktifkan**, matikan SleepStore di Vector, lalu paksa berhenti dan buka kembali toko yang terdampak.

Keduanya tidak memerlukan mulai ulang perangkat. SleepStore tidak menyentuh Sistem Android, SystemUI, maupun Perawatan Perangkat.

## Perlindungan crash (CrashGuard)

Jika proses toko yang sama mengalami crash saat mulai tiga kali berturut-turut, SleepStore otomatis menjeda hook untuk proses tersebut. Kegagalan dihitung berurutan bila tiap peluncuran terjadi dalam rentang 10 menit dari peluncuran sebelumnya, dan `ApplicationExitInfo` diperiksa agar keluar normal tidak salah dianggap sebagai crash. Hook akan aktif kembali setelah SleepStore, toko terkait, atau OS diperbarui.

Untuk melanjutkan secara manual, buka pengaturan SleepStore, ketuk **Perlindungan crash → Atur ulang perlindungan crash**, lalu tunggu sinkronisasi selesai sebelum memulai ulang toko target. Jika pengaturan ulang baru tersimpan di perangkat, SleepStore menyinkronkannya secara otomatis saat framework tersambung kembali.

## Perbaiki tidur nyenyak

Pada perangkat Galaxy dengan Android 17, pembaruan dari Google Play Store atau Galaxy Store dapat mengaktifkan kembali aplikasi yang masih berada di daftar tidur nyenyak. SleepStore dapat memulihkan status nonaktifnya. **Memerlukan akses root.**

1. Ketuk **Perbaiki tidur nyenyak → Periksa aplikasi terdampak** untuk memindai profil saat ini.
2. Tinjau daftarnya lalu ketuk **Pulihkan status nonaktif**. SleepStore memeriksa ulang tiap aplikasi dan hanya mengembalikan aplikasi berhenti yang masih memenuhi syarat ke status nonaktif otomatis.

## Bahasa yang didukung

UI aplikasi dan README mendukung **10 bahasa**:

- Jepang, Inggris, Korea, Tionghoa Sederhana, Tionghoa Tradisional, Rusia, Portugis (Brasil), Indonesia, Turki, dan Spanyol

Secara default aplikasi mengikuti bahasa sistem. Anda dapat beralih di antara 10 bahasa tersebut atau **Bawaan sistem** kapan saja melalui **pemilih bahasa di dalam aplikasi** di **Tentang SleepStore → Bahasa**, serta melalui pengaturan **Bahasa aplikasi** OS pada Android 13+ (`localeConfig`).

## Tema dan lisensi

Kedua opsi tersedia di bawah **Tentang SleepStore** pada pengaturan.

- Aktifkan **Material You** untuk menyesuaikan warna aplikasi dengan wallpaper menggunakan Material 3 Dynamic Color pada perangkat yang mendukung. Jika dimatikan atau tidak didukung, tema biru standar akan digunakan.
- Buka **Lisensi sumber terbuka** untuk mencari lisensi SleepStore dan pustaka yang digunakan dalam satu tempat, serta membaca atau menyalin teks lengkapnya.

## Performa saat mulai dan ukuran APK

SleepStore menggunakan `DexKitProvider` untuk menganalisis framework Android dengan DexKit per fitur dan menyimpan hasilnya ke cache permanen. Saat toko dibuka seperti biasa, hasil tersebut dipakai ulang melalui `RemotePreferences`; pemindaian ulang hanya dilakukan pada fitur yang cache-nya tidak lagi valid (misalnya setelah pembaruan sistem, SleepStore, atau aturan analisis).

Build rilis memakai R8 untuk mengecilkan kode DEX dan sumber daya sehingga mengurangi penggunaan memori DEX di tiap proses cakupan Vector. Build ini juga hanya mempertahankan 10 bahasa yang didukung lewat `localeFilters`, membuang sumber daya dan metadata tak terpakai, serta menyertakan pustaka native `arm64-v8a` saja.

## Pengembangan dan lisensi

[Panduan pengembang](development.md) · [Lingkungan build](build-environment.md) · [Catatan perubahan](../CHANGELOG.md)

[MIT License](../LICENSE) · [Pemberitahuan pihak ketiga](../THIRD_PARTY_NOTICES.md) · [OneUI Mods](https://github.com/OneUI-Mods)

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
