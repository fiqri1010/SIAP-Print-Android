# Roux Print Service (Android System Print Service)

**Roux Print Service** adalah aplikasi layanan cetak sistem Android (`android.printservice.PrintService`) yang menghubungkan dialog **Cetak (Print)** bawaan Android dari aplikasi apa saja (Chrome, WhatsApp, PDF Viewer, Galeri, Google Docs, dll.) langsung ke server **SIAP-Print-Tailscale** di PC Windows.

## Fitur Utama (v0.3)
- **Android System Print Service:** Printer PC muncul langsung di daftar printer bawaan Android dan otomatis diingat sebagai printer default setelah dipakai.
- **Setup 1x Scan QR Code:** Pindai tombol **QR Setting Mobile** dari aplikasi PC `SIAP-Print-Tailscale` untuk langsung menyalin URL Funnel, IP Tailscale, IP Lokal, Port, dan Printer Default.
- **Multi-Jalur Otomatis (`AUTO`):** Failover cerdas antara Wi-Fi Lokal (LAN), Tailscale IP, dan Tailscale Funnel HTTPS.
- **Kirim Nama User (`printedBy`):** Nama pengguna/perangkat otomatis tercatat di kolom **User** pada tabel riwayat cetak PC.
- **In-App Updater:** Memeriksa dan memasang pembaruan APK terbaru langsung dari GitHub Releases.

## Cara Menggunakan
1. Pasang APK `Roux-Print-Service-v0.3.apk` di perangkat Android Anda.
2. Buka **Roux Print Service**, tekan **Scan QR dari PC**, lalu arahkan ke QR di **SIAP-Print-Tailscale** PC.
3. Tekan **Aktifkan di Pengaturan Cetak Android** dan nyalakan *toggle* **Roux Print Service**.
4. Cetak dokumen dari aplikasi Android mana pun — printer PC Anda langsung muncul!
