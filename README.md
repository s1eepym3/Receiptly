<p align="center">
  <img src="assets/readme/receiptly-banner.svg" width="760" alt="Ikon struk Receiptly dalam palet Warm Obsidian">
</p>
<h1 align="center">Receiptly</h1>
<p align="center"><strong>Scan. Shop. Split.</strong></p>
<p align="center">Pindai struk belanja, susun rencana pembelian, dan bagi tagihan dalam satu aplikasi Android.</p>
<p align="center">
  <img alt="Versi 1.0.1" src="https://img.shields.io/badge/Versi-1.0.1-F6C85F?style=flat-square">
  <img alt="Android 8.0 atau lebih baru" src="https://img.shields.io/badge/Android-8.0%2B-78D9B2?style=flat-square&logo=android&logoColor=78D9B2">
  <img alt="Kotlin dan Java" src="https://img.shields.io/badge/Kotlin%20%2F%20Java-Native-A997FA?style=flat-square&logo=kotlin&logoColor=A997FA">
</p>
<p align="center">
  <a href="https://github.com/s1eepym3/Receiptly/releases/download/v1.0.1/Receiptly-v1.0.1.apk"><img alt="Unduh APK v1.0.1" src="https://img.shields.io/badge/Unduh%20APK-v1.0.1-F6C85F?style=for-the-badge&logo=android&logoColor=F6C85F"></a>
  <br>
  <a href="https://github.com/s1eepym3/Receiptly/releases/tag/v1.0.1">Halaman pra-rilis v1.0.1</a>
</p>

<p align="center">
  <a href="#fitur-utama">Fitur</a> ·
  <a href="#alur-penggunaan">Alur penggunaan</a> ·
  <a href="#instalasi-aplikasi">Instalasi</a> ·
  <a href="#menjalankan-dari-source-code">Source code</a> ·
  <a href="#pengujian-dan-kualitas">Pengujian</a>
</p>

## Tentang Receiptly

Struk fisik mudah tercecer saat perlu mencari transaksi lama, membandingkan harga yang pernah dibayar, atau menghitung bagian tagihan bersama. Receiptly mengubah foto struk menjadi arsip digital yang bisa dikoreksi dan dicari. Item yang sudah diperiksa dapat dipakai untuk mengecek rencana belanja dan meninjau riwayat harga. Struk yang tersimpan juga bisa menjadi dasar pembagian tagihan.

## Pembaruan v1.0.1

**Receiptly v1.0.1** adalah pra-rilis yang saat ini direkomendasikan.

- Parsing struk belanja Indonesia mengenali harga satuan sebelum kuantitas, satuan pembelian, serta ringkasan total dan pembayaran.
- Posisi teks OCR membantu menyusun kembali baris barang saat kolom terbaca terpisah. Periksa hasilnya di Smart Review sebelum memverifikasi barang.
- Formulir masuk, daftar, dan reset kata sandi menggulir kolom yang aktif serta pesan validasinya agar tetap terlihat di atas papan ketik.
- Verifikasi pembaruan mencatat **87/87 pengujian otomatis lulus** (72 JVM dan 15 instrumentasi).

## Fitur Utama

| Fitur | Kegunaan |
| --- | --- |
| **Firebase Authentication** | Daftar dan masuk dengan email dan kata sandi, serta ajukan pengaturan ulang kata sandi melalui email. |
| **Receipt Scanner** | Ambil foto struk dengan kamera atau pilih gambar dari galeri. |
| **OCR dan Smart Review** | Ekstrak teks dan isi awal data struk. Periksa serta koreksi toko, tanggal, total, dan rincian item sebelum menyimpan. Input manual tersedia jika teks sulit dibaca. |
| **Receipt Archive** | Buka kembali foto dan rincian struk, edit catatan, serta tandai struk favorit. |
| **Pencarian, filter, dan pengurutan** | Cari transaksi, saring arsip, lalu urutkan hasil berdasarkan tanggal, total, atau nama toko. |
| **Smart Basket** | Susun daftar rencana belanja, catat kuantitas dan estimasi harga, lalu centang item. |
| **Smart Match** | Cocokkan item rencana dengan item struk yang terverifikasi. Tinjau usulan pencocokan dan pembelian tambahan sebelum konfirmasi. |
| **Price Radar** | Bandingkan harga satuan dari riwayat pembelian yang tercatat di perangkat. Angkanya berasal dari struk pengguna dan tidak diperbarui dari pasar secara real time. |
| **Split Bill** | Buat tagihan dari struk atau input manual. Bagi rata, tetapkan nominal khusus, atau alokasikan per item struk. Tandai status pembayaran secara manual. Pembayaran dilakukan di luar aplikasi. |
| **Tema Dark, Light, dan System** | Pilih tampilan gelap, terang, atau ikuti pengaturan perangkat. |

## Alur Penggunaan

```mermaid
flowchart TD
    Capture["Foto struk atau pilih dari galeri"] --> Ocr["OCR di perangkat"]
    Ocr --> Review["Smart Review dan koreksi manual"]
    Review --> Archive["Simpan ke Receipt Archive"]
    Archive --> Match["Smart Match"]
    Basket["Rencana di Smart Basket"] --> Match
    Archive --> Radar["Price Radar dari riwayat struk"]
    Archive --> Split["Split Bill"]
    Manual["Tagihan manual"] --> Split
    Split --> Paid["Catat status pembayaran"]
```

## Teknologi yang Digunakan

| Teknologi | Peran |
| --- | --- |
| Kotlin, Java, AndroidX, XML Views, Material Components | Antarmuka Android native, navigasi, dan logika aplikasi. |
| Firebase Authentication via BoM 33.1.2 | Pendaftaran dan autentikasi email/kata sandi. |
| Room 2.8.4 | Database SQLite lokal, DAO, dan migrasi skema. |
| CameraX 1.7.0 | Pratinjau kamera dan pengambilan foto struk. |
| Google ML Kit Text Recognition 16.0.1 | Model OCR aksara Latin yang disertakan dalam aplikasi dan berjalan di perangkat. |

Versi dependensi tercatat di [konfigurasi modul aplikasi](app/build.gradle.kts) dan [version catalog](gradle/libs.versions.toml).

## Arsitektur Sistem

```mermaid
flowchart TD
    UI["Android Views dan XML"] --> App["MainActivity dan koordinator UI"]
    App --> Domain["Logika struk, belanja, pencocokan, harga, dan patungan"]
    App --> Auth["Firebase Authentication"]
    App --> Camera["CameraX"]
    Camera --> Image["Foto kamera atau gambar galeri"]
    App -->|Impor galeri| Image
    Image --> OCR["ML Kit OCR di perangkat"]
    OCR -->|Teks hasil OCR| App
    App --> Workspace["Workspace per pengguna"]
    Workspace --> Room["Room dan DAO"]
    Workspace --> Photos["File foto di penyimpanan internal"]
```

[`MainActivity`](app/src/main/java/id/receiptly/app/MainActivity.kt) mengelola navigasi, sesi autentikasi, dan pemindaian. Koordinator UI menangani alur belanja, pencocokan, riwayat harga, dan pembagian tagihan. [`Workspace`](app/src/main/java/id/receiptly/app/data/Workspace.kt) memuat dan menyimpan data untuk akun aktif.

## Database

[Skema Room v2](app/schemas/id.receiptly.app.data.ReceiptlyDatabase/2.json) memuat **10 tabel**.

| Tabel | Isi |
| --- | --- |
| `receipts` | Toko, tanggal, total, kategori, catatan, teks OCR, referensi foto, dan status favorit. |
| `receipt_items` | Item struk, kuantitas, satuan, nominal, dan status verifikasi. |
| `baskets` | Daftar rencana belanja dan status arsipnya. |
| `basket_items` | Item rencana, kuantitas, estimasi harga, sumber estimasi, dan status centang. |
| `bills` | Judul, total, metode pembagian, dan snapshot sumber tagihan jika tersedia. |
| `people` | Peserta tagihan, nominal bagian, dan status pembayaran. |
| `reconciliations` | Status dan ringkasan pencocokan daftar belanja dengan struk. |
| `reconciliation_allocations` | Alokasi kuantitas dan nominal pembelian ke item rencana atau pembelian tambahan. |
| `product_groups` | Kelompok produk dan atributnya untuk perbandingan harga. |
| `product_assignments` | Penetapan item struk ke kelompok produk. |

<details>
<summary>Relasi foreign key pada skema v2</summary>

```mermaid
erDiagram
    RECEIPTS ||..o{ RECEIPT_ITEMS : memiliki
    BASKETS ||..o{ BASKET_ITEMS : berisi
    BILLS ||..o{ PEOPLE : mencatat
    RECONCILIATIONS ||..o{ RECONCILIATION_ALLOCATIONS : merinci
    PRODUCT_GROUPS ||..o{ PRODUCT_ASSIGNMENTS : mengelompokkan
    RECEIPTS ||..o{ PRODUCT_ASSIGNMENTS : menjadi_sumber
    RECEIPT_ITEMS ||..o| PRODUCT_ASSIGNMENTS : ditetapkan
```

Kardinalitas berlaku dalam satu workspace. Indeks unik `owner` dan `receiptItemId` membatasi satu penetapan kelompok per item struk untuk setiap pemilik.

</details>

## Instalasi Aplikasi

1. Di perangkat dengan **Android 8.0 (API 26)** atau lebih baru, buka [pra-rilis v1.0.1](https://github.com/s1eepym3/Receiptly/releases/tag/v1.0.1) dan unduh **`Receiptly-v1.0.1.apk`** dari **Assets**.
2. Buka APK. Jika Android meminta izin pemasangan dari sumber tersebut, izinkan pemasangan melalui browser atau pengelola file yang digunakan, lalu selesaikan instalasi.
3. Gunakan koneksi internet saat mendaftar atau masuk. Berikan izin kamera saat memakai pemindai. Jika izin kamera tidak diberikan, pilih foto struk dari galeri.

APK v1.0.1 memiliki `versionCode` **2**, ID aplikasi `id.receiptly.app`, dan minimum SDK **26**. APK dibuat dari commit `c743726`.

Tanda tangan **APK Signature Scheme v2** valid dan sertifikat penandatanganannya sama dengan versi 1.0. Cocokkan **SHA-256** file unduhan dengan nilai berikut.

```text
9644F6FE176CBADAE19CC2F1D2A8BF6616612B2628252B658D1EAD730380A5CD
```

## Menjalankan dari Source Code

1. Klon repositori dan buka folder `Receiptly` di Android Studio.

   ```bash
   git clone https://github.com/s1eepym3/Receiptly.git
   ```

2. Gunakan Android Studio yang mendukung **Android Gradle Plugin 9.5.3**. Instal **Android SDK Platform 37** untuk `compileSdk` dan `targetSdk`. Proyek memakai **Gradle Wrapper 9.6.0**, menetapkan **JDK 25** untuk daemon Gradle, dan menargetkan kompatibilitas source serta bytecode Java 11.
3. Daftarkan aplikasi Android dengan package name **`id.receiptly.app`** di proyek Firebase Anda. Aktifkan provider **Email/Password** di Firebase Authentication.
4. Unduh konfigurasi aplikasi Android tersebut dan letakkan **`google-services.json`** di folder **`app/`**.
5. Sinkronkan Gradle, lalu jalankan modul `app` pada perangkat atau emulator dengan Android 8.0 atau lebih baru.

Konfigurasi SDK lokal dan Firebase bergantung pada mesin serta proyek masing-masing. Git mengabaikan konfigurasi tersebut. Keystore dan kredensial penandatanganan rilis disimpan di luar repositori untuk menjaga kendali atas penandatanganan APK.

## Privasi dan Penyimpanan Data

Firebase menangani autentikasi. Room menyimpan struk, daftar belanja, dan tagihan di perangkat, sedangkan file foto berada di penyimpanan internal aplikasi. Workspace dipisahkan berdasarkan UID akun yang masuk, termasuk database dan folder foto masing-masing akun.

OCR dapat bekerja tanpa internet setelah pengguna masuk. Sinkronisasi cloud dan cadangan portabel belum tersedia. Menghapus aplikasi atau membersihkan data aplikasi dapat menghapus arsip, foto, daftar belanja, serta tagihan lokal.

## Pengujian dan Kualitas

| Pemeriksaan rilis v1.0.1 | Hasil |
| --- | --- |
| Uji unit JVM | **72 lulus**, mencakup parsing struk, perhitungan tagihan, logika belanja, pencocokan, analisis harga, dan penanganan permintaan media. |
| Uji instrumentasi Android | **15 lulus** di emulator, mencakup integrasi database, migrasi, dan isolasi workspace. |
| Total uji otomatis | **87/87 lulus** · 0 gagal · 0 error · 0 dilewati. |
| Android Lint | **0 error** pada laporan lint varian debug. |
| Tanda tangan APK | **APK Signature Scheme v2** terverifikasi pada APK v1.0.1. |

Verifikasi di emulator **selesai**. Uji penerimaan pada perangkat Android fisik **masih menunggu pelaksanaan**.

## Informasi Proyek

**Aplikasi Pengarsipan dan Pemindaian Struk Belanja Otomatis Berbasis Android**

Receiptly dikembangkan sebagai proyek **Ujian Akhir Semester** mata kuliah **Pemrograman Mobile**, Program Studi **Teknik Informatika**, **Universitas Malikussaleh**.
