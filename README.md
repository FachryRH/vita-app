# VITA App - Sistem Monitoring Kesehatan

VITA App adalah aplikasi Android yang terhubung dengan perangkat VITA (Vitality Intelligent Tracking Assistant) untuk mendeteksi guncangan dan mengirim notifikasi darurat secara otomatis.

## Fitur Utama

### 🔐 Sistem Autentikasi
- **Login/Register** dengan email dan kata sandi
- **Validasi input** dengan pesan error yang mudah dipahami
- **Session management** untuk menjaga keamanan

### 📱 Interface Pengguna
- **Tema modern** dengan skema warna putih-biru-abu
- **Material Design** dengan card-based layout
- **Bahasa Indonesia** untuk kemudahan penggunaan
- **Logo VITA** yang konsisten di seluruh aplikasi

### 🔗 Koneksi Bluetooth
- **Koneksi BLE** ke perangkat ESP32 VITA
- **Popup dialog** yang user-friendly untuk proses koneksi
- **Status real-time** dengan indikator visual
- **Error handling** dengan pesan yang jelas

### 🚨 Sistem Darurat
- **Deteksi guncangan** otomatis dari perangkat VITA
- **Countdown timer** 8 detik sebelum mengirim SMS
- **SMS darurat** ke nomor yang telah ditentukan
- **Dialog konfirmasi** untuk membatalkan jika false alarm

### 📚 Tutorial Terintegrasi
- **Panduan lengkap** cara menggunakan aplikasi
- **Langkah-langkah** yang mudah diikuti
- **Catatan penting** untuk penggunaan optimal

## Struktur Aplikasi

### Activities
- **LoginActivity**: Halaman masuk dengan logo VITA
- **RegisterActivity**: Halaman pendaftaran akun baru
- **TutorialActivity**: Panduan penggunaan aplikasi
- **MainActivity**: Halaman utama dengan koneksi dan monitoring

### Layouts
- **activity_login.xml**: Layout login dengan Material Design
- **activity_register.xml**: Layout registrasi
- **activity_tutorial.xml**: Layout tutorial dengan step-by-step guide
- **activity_main.xml**: Layout utama dengan card-based design
- **dialog_connection_popup.xml**: Popup koneksi yang user-friendly
- **dialog_error_popup.xml**: Popup error dengan pesan yang jelas

### Resources
- **colors.xml**: Skema warna putih-biru-abu
- **strings.xml**: Teks dalam bahasa Indonesia
- **drawable/**: Icon dan vector graphics

## Teknologi yang Digunakan

- **Android SDK 26+** (Android 8.0+)
- **Material Design Components**
- **Bluetooth Low Energy (BLE)**
- **SharedPreferences** untuk penyimpanan lokal
- **Gson** untuk parsing JSON dari ESP32
- **SMS Manager** untuk notifikasi darurat

## Cara Penggunaan

1. **Daftar/Login**: Buat akun baru atau masuk dengan email yang sudah terdaftar
2. **Tutorial**: Baca panduan penggunaan untuk memahami cara kerja aplikasi
3. **Koneksi**: Tekan tombol "Hubungkan ke VITA Device" untuk mencari perangkat
4. **Monitoring**: Aplikasi akan otomatis mendeteksi guncangan dari perangkat VITA
5. **Darurat**: Jika terdeteksi guncangan, SMS akan dikirim otomatis dalam 8 detik

## Konfigurasi

### Nomor Darurat
Ubah nomor darurat di `MainActivity.java`:
```java
private static final String EMERGENCY_NUMBER = "085777168753";
```

### UUID Perangkat
Pastikan UUID di `MainActivity.java` sesuai dengan ESP32:
```java
private static final UUID SERVICE_UUID = UUID.fromString("12345678-1234-5678-1234-56789abcdef0");
private static final UUID CHAR_UUID = UUID.fromString("a1d2c3b4-5e6f-4789-9123-abcdef012345");
```

## Izin yang Diperlukan

- **BLUETOOTH_SCAN**: Untuk mencari perangkat VITA
- **BLUETOOTH_CONNECT**: Untuk menghubungkan ke perangkat
- **ACCESS_FINE_LOCATION**: Diperlukan untuk BLE scanning
- **SEND_SMS**: Untuk mengirim notifikasi darurat

## Build dan Deploy

1. Clone repository
2. Buka project di Android Studio
3. Sync Gradle files
4. Build APK atau jalankan di device/emulator

## Kontribusi

Untuk berkontribusi pada pengembangan VITA App:
1. Fork repository
2. Buat feature branch
3. Commit perubahan
4. Push ke branch
5. Buat Pull Request

## Lisensi

Proyek ini dikembangkan untuk keperluan penelitian dan monitoring kesehatan.

---

**VITA App** - Sistem Monitoring Kesehatan yang Terpercaya

