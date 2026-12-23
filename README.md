# Everwyn

Game RPG pixel art gratis. Main langsung di browser atau pasang di HP Android.

- **Unduh aplikasi:** [Everwyn.apk](https://github.com/Iyanazka/everwyn/releases/latest/download/Everwyn.apk)
- **Main di browser:** [channeliyan.web.id/everwyn](https://channeliyan.web.id/everwyn/)
- **Privasi:** [data apa yang dicatat](https://channeliyan.web.id/everwyn/privasi/)

Aplikasi cukup dipasang sekali. Saat ada versi baru, game menawarkan pembaruan sendiri dan progres tetap aman. Dengan akun, progres yang sama bisa dilanjutkan di web, aplikasi, dan itch.io.

## Isi repo ini

- `app/`: aplikasi Android kecil yang menampilkan game
- `game/`: game versi terbaru dan `update.json`, yang dibaca aplikasi untuk mengetahui ada pembaruan
- `server.json`: alamat situs game. Kalau situs pindah, cukup ubah alamat di file ini
- `.github/workflows/build.yml`: membuat `Everwyn.apk` dan `Everwyn-PlayStore.aab` (untuk Play Console) setiap kali isi repo berubah

Pembuatan APK membutuhkan secret `SIGNING_KEY` di repo ini.
