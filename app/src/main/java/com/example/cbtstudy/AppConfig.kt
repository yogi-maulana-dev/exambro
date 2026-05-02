package com.example.cbtstudy

object AppConfig {
    // Ganti sesuai server:
    // Emulator → http://10.0.2.2/kiosk_backend
    // HP fisik  → http://192.168.1.xxx/kiosk_backend
    // Produksi  → https://cbt.sekolah.sch.id/kiosk_backend
    const val BASE_URL   = "https://smkyadikabalam.sch.id/kiosk_backend"

    const val API_VERIFY = "$BASE_URL/api_verify.php"
    const val API_LOG        = "$BASE_URL/api/log_aktivitas.php"
    const val API_VERIFY_EXIT = "$BASE_URL/api/verify_exit.php"

    const val API_DISKUALIFIKASI = "$BASE_URL/api/api_diskualifikasi.php"

    // PIN keluar kini diambil dari server (diset per ujian oleh admin)
    // Tidak ada lagi EXIT_PASSWORD di sini
}
