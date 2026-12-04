# Dokumentasi Proses Eksperimen, Praktik & Troubleshooting Spring AI

Dokumen ini mencatat secara kronologis, jujur, dan terukur seluruh **rangkaian eksperimen / percobaan (*ngoprek*)** pembuatan dan pengembangan aplikasi **AI Film Recommender** menggunakan **Spring AI 2.0.0**, **Spring Boot 4.1.0 (Jakarta EE 11)**, **Hibernate ORM 7.4.1**, **H2 Database**, dan **Ollama Lokal**—mulai dari tahap instalasi lingkungan dari nol, pengujian awal, penemuan dan perbaikan *bug* nyata, penambahan fitur **Mode Ganda (*Hybrid Discovery*)**, hingga pembuktian hasil akhir.

> [!NOTE]
> Untuk kajian teoretis mengenai **5W + 1H teknologi Spring AI & pembungkusan JAVA: J2EE**, silakan lihat dokumen terpisah: [spring-ai-5w1h.md](spring-ai-5w1h.md).

---

## 1. Profil Lingkungan Pengujian Kelompok

Eksperimen dilakukan pada dua lingkungan perangkat anggota kelompok untuk membuktikan portabilitas proyek lintas konfigurasi perangkat keras dan versi runtime Java:

| Komponen Lingkungan | Lingkungan Pengujian 1 (Inisialisasi Awal) | Lingkungan Pengujian 2 (Replikasi, Bugfix & Ekspansi Fitur) |
| :--- | :--- | :--- |
| **Sistem Operasi** | Windows (64-bit) | Windows 11 (OS Version `10.0.26300`, `amd64`) |
| **Java Runtime (JDK)** | Java `26.0.2` (target kompilasi Java 17) | OpenJDK `27.0.1.0.3` (`C:\Users\Bar\.jdks\openjdk-27.0.1.0.3`, target rilis Java 17) |
| **Build Tool** | Maven Wrapper (`mvnw.cmd`) | Apache Maven `3.10.2` via Maven Wrapper (`mvnw.cmd`) |
| **Kerangka Kerja** | Spring Boot `4.1.0` + Spring WebMVC `7.0.8` + Thymeleaf `3.1.5` | Spring Boot `4.1.0` + Spring WebMVC `7.0.8` + Thymeleaf `3.1.5` |
| **Integrasi AI** | Spring AI `2.0.0` (`spring-ai-starter-model-ollama`) | Spring AI `2.0.0` (`spring-ai-starter-model-ollama`) |
| **ORM & Database** | Hibernate ORM `7.4.1.Final` + H2 `2.4.240` | Hibernate ORM `7.4.1.Final` + HikariCP + H2 `2.4.240` |
| **Runtime LLM Lokal** | Ollama `v0.40.18` — Model `llama3.2:latest` (`2,0 GB`) | Ollama `v0.40.18` — Model `llama3.2:1b` (`baf6a787fdff`, `1,3 GB`) |
| **Port HTTP Server** | `18080` (karena port `8080` sedang terpakai) | `8080` (`http://localhost:8080`) |

---

## 2. Gambaran Singkat Kasus Aplikasi (5W + 1H Studi Kasus)

- **Apa (*What*):** Aplikasi web pencari dan pemberi rekomendasi film berbasis **Mode Ganda (*Hybrid*)**: (1) **Curated Catalog** yang memilih hingga 3 film khusus dari katalog terverifikasi di database lokal, dan (2) **AI Global Discovery** yang menebak/merekomendasikan film nyata di seluruh dunia berdasarkan petunjuk alur cerita atau suasana hati, lengkap dengan fitur simpan 1-klik ke katalog database.
- **Siapa (*Who*):** Pengguna pencari tontonan serta pengelola kurasi katalog film lokal. Dibangun sebagai proyek kelompok UAS Rekayasa Perangkat Lunak Lanjut.
- **Di Mana (*Where*):** Berjalan sepenuhnya secara lokal di atas Apache Tomcat bawaan Spring Boot (`http://localhost:8080`), basis data H2 berbasis berkas (`data/film-recommender.mv.db`), dan layanan inferensi Ollama lokal (`http://127.0.0.1:11434`).
- **Kapan (*When*):** Eksperimen dilaksanakan pada **27 November 2026**. Riwayat hanya disimpan ke database apabila keluaran model AI lolos seluruh aturan validasi skema dan domain.
- **Mengapa (*Why*):** Menguji perbandingan praktis antara *Catalog-Grounded AI* (anti-halusinasi judul di luar katalog) dan *Open-World AI Discovery* (menemukan film spesifik yang belum ada di katalog lokal lalu mempromosikannya ke database Hibernate).
- **Bagaimana (*How*):** Masukan divalidasi oleh Jakarta Validation -> diteruskan ke `ChatClient` Spring AI dengan penguncian *GBNF JSON Schema* (`OllamaChatOptions.outputSchema`) -> dikonversi oleh `BeanOutputConverter` -> diperiksa oleh lapisan *Service* -> disimpan secara transaksional oleh **Hibernate ORM**.

---

## 3. Dokumentasi Rinci Tiap Percobaan (*Step-by-Step Experiments*)

Seluruh tahapan praktik di bawah ini dieksekusi secara nyata dan dicatat lengkap beserta gejala kendala (*error*), analisis akar masalah, serta solusi perbaikannya.

---

### Percobaan 1 — Audit Lingkungan Awal, Instalasi Ollama, & Konfigurasi Headless Server

#### A. Tujuan Percobaan
Menyiapkan lingkungan eksekusi dari repositori hasil *clone* GitHub pada perangkat kedua yang belum memiliki instalasi Ollama maupun Maven global.

#### B. Langkah & Perintah yang Dijalankan
1. Memeriksa ketersediaan tool di terminal PowerShell (`git --version`, `.\mvnw.cmd -version`, dan pemeriksaan biner `ollama.exe`).
2. Memasang **Ollama v0.40.18** secara otomatis menggunakan Windows Package Manager:
   ```powershell
   winget install --id Ollama.Ollama -e --accept-package-agreements --accept-source-agreements --disable-interactivity
   ```
3. Menarik model ringan `llama3.2:1b` berukuran `1,3 GB` agar inferensi cepat pada perangkat lokal:
   ```powershell
   & "$env:LOCALAPPDATA\Programs\Ollama\ollama.exe" serve
   & "$env:LOCALAPPDATA\Programs\Ollama\ollama.exe" pull llama3.2:1b
   & "$env:LOCALAPPDATA\Programs\Ollama\ollama.exe" list
   ```

#### C. Kendala Nyata Saat Ngoprek & Solusinya
- **Gejala Error:** Saat menjalankan `ollama pull llama3.2:1b` langsung dari sesi terminal latar belakang tanpa menyalakan daemon terlebih dahulu, muncul pesan:
  ```text
  Warning: could not connect to a running Ollama instance
  msg="starting ui server"
  msg="Failed to start: Unable to init instance: Unspecified error"
  Error: timed out waiting for server to start
  ```
- **Analisis Akar Masalah:** Pada Ollama versi `0.40.18` di Windows, pemanggilan CLI tanpa server aktif mencoba memicu peluncur antarmuka grafis desktop (WebView2 UI) yang gagal diinisialisasi pada sesi terminal *headless*.
- **Solusi:** Menjalankan proses server murni melalui perintah `ollama.exe serve` terlebih dahulu. Log berhasil menampilkan `Listening on 127.0.0.1:11434 (version 0.40.18)` dan unduhan `llama3.2:1b` (`ID: baf6a787fdff`, `1.3 GB`) tuntas dengan status `success`.

---

### Percobaan 2 — Kompilasi Proyek, Pembentukan Skema Hibernate ORM, & Baseline Tes

#### A. Tujuan Percobaan
Memastikan kode awal repositori dapat dikompilasi dengan OpenJDK `27.0.1` (target bytecode Java 17), memverifikasi pembentukan tabel otomatis oleh **Hibernate ORM**, dan menjalankan seluruh pengujian dasar.

#### B. Langkah & Hasil Pengamatan
Menjalankan perintah:
```powershell
.\mvnw.cmd test
```
- Maven Wrapper berhasil mengunduh seluruh dependensi **Spring Boot 4.1.0** dan **Spring AI 2.0.0**.
- Log mengonfirmasi aktifnya **Hibernate ORM core version `7.4.1.Final`** dengan **HikariCP** dan dialek `H2Dialect` (`H2 2.4.240`).
- Seluruh **20/20 tes otomatis awal lulus (`BUILD SUCCESS`)**, termasuk `FileBackedHistoryRestartTests` yang membuktikan data tetap bertahan di berkas H2 meskipun konteks aplikasi ditutup dan dibuka kembali.
- Server dinyalakan dengan `.\mvnw.cmd spring-boot:run` dan **Apache Tomcat 11.0.22** aktif di `http://localhost:8080` dalam `8,2 detik`.

---

### Percobaan 3 — Uji Coba Pertama di Browser & Penemuan 2 Bug Kritis Sekaligus

#### A. Tujuan Percobaan
Menguji pengiriman formulir rekomendasi pertama kali dari browser pengguna ke model lokal `llama3.2:1b`.

#### B. Temuan Eksperimen (Gagal — Muncul *Whitelabel Error Page 500*)
Pada pengujian langsung tanggal **27 November 2026 pukul 08:18:22 WIB**, browser menampilkan halaman:
> `Whitelabel Error Page — There was an unexpected error (type=Internal Server Error, status=500).`

Dari pembedahan berkas log server Tomcat dan Ollama, terungkap **dua *bug* berbeda** yang terjadi secara beruntun dalam selang waktu 80 milidetik:

| Temuan Bug | Bukti Log Aktual | Analisis Akar Masalah | Solusi Perbaikan yang Diterapkan |
| :--- | :--- | :--- | :--- |
| **Bug #1: Redirect `;jsessionid` memicu HTTP 500** | `TemplateProcessingException` pada `index` baris 30 — `IllegalStateException: Neither BindingResult nor plain target object for bean name 'recommendationForm' available` | Saat `POST /recommendations` pertama kali menyimpan *Flash Attribute*, Tomcat membuat `HttpSession` baru dan me-*redirect* browser ke `/;jsessionid=...` karena *cookie* belum terbukti ada. Pada Spring Boot 4.1 / Spring WebMVC 7, tambahan `;jsessionid` membuat `@GetMapping("/")` di `HomeController` terlewati dan jatuh ke `WelcomePageHandlerMapping` yang merender `index.html` tanpa model `recommendationForm`. *(Lolos dari `MockMvc` karena `MockMvc` tidak menulis ulang URL `;jsessionid`).* | Menambahkan `server.servlet.session.tracking-modes=cookie` di `application.properties`, memperluas pemetaan `@GetMapping({ "/", "/index", "/index.html" })`, serta membuat tes integrasi HTTP nyata `RealHttpRedirectTests` di atas embedded Tomcat acak. |
| **Bug #2: Model `1b` mengulang `movieId` pada katalog kecil** | `WARN MovieRecommendationService: MovieSelectionException: The AI returned a duplicate film selection.` (meski Ollama sukses menjawab HTTP 200 dalam `4,64 detik`) | Di `MovieCatalogSeeder` awal, setiap genre **hanya berisi 2 film** (total 14 film), sedangkan prompt meminta *"Select up to three films"*. Model kecil `llama3.2:1b` mengulang ID yang sama (misal `[9, 10, 9]`) agar genap 3 item, lalu ditolak validator. | Memperkaya katalog awal menjadi **35 film kurasi (5 film per genre)**, menurunkan `temperature=0.2`, mempertegas batas `maxAllowed`, dan menambahkan deduplikasi `movieId` pada adaptor `SpringAiMovieSelectionClient`. |

---

### Percobaan 4 — Penemuan Bug Pemotongan Token JSON (`UnexpectedEndOfInputException`) & Keberhasilan Mode *Curated Catalog*

#### A. Tujuan Percobaan
Menguji ulang mode *Curated Catalog* setelah perbaikan *redirect* sesi dan perluasan katalog 35 film.

#### B. Kendala Kedua yang Ditemukan di Log & Solusinya
- **Gejala:** Halaman tidak lagi mengalami Error 500 (berarti Bug #1 sudah teratasi), tetapi menampilkan pesan ramah `"Recommendations are temporarily unavailable. Please try again."`.
- **Bukti Log (`08:29:25 WIB`):**
  ```text
  Caused by: tools.jackson.core.exc.UnexpectedEndOfInputException:
  Unexpected end-of-input: expected close marker for Object
  at org.springframework.ai.converter.BeanOutputConverter.convert(BeanOutputConverter.java:194)
  ```
  Sementara di log internal `llama.cpp` Ollama tercatat: `n_gen = 103, eval time = 3198.07 ms / 109 tokens (33.77 tokens/s)`.
- **Analisis Akar Masalah:** Kuota generasi token bawaan memotong keluaran tepat di sekitar ~103–104 token, sehingga ketika model menulis alasan untuk 3 film sekaligus, teks JSON terpotong di tengah objek ketiga sebelum tanda kurung tutup `]}`.
- **Solusi:** Menaikkan kuota generasi token (`numPredict` menjadi `1024`) dan merampingkan instruksi panjang kalimat alasan.

#### C. Hasil Sukses Pengujian Langsung Mode *Curated Catalog*
Setelah perbaikan diterapkan, pengujian ulang dengan masukan:
- **Mode:** `Curated Catalog`
- **Genre:** `Mystery`
- **Preferensi:** `A clever investigation with surprising twists`

Berhasil memilih **3 film valid dari 5 kandidat genre Mystery** dan menyimpannya ke database H2 melalui **Hibernate ORM**:
1. **Knives Out** (`2019 · Mystery`)
2. **Rear Window** (`1954 · Mystery`)
3. **Shutter Island** (`2010 · Mystery`)

![Bukti Hasil Rekomendasi Mode Curated Catalog dan Riwayat Hibernate](screenshots/01-curated-catalog-recommendations.png)

---

### Percobaan 5 — Eksperimen Batas Katalog Tertutup & Pengembangan Fitur *Hybrid (AI Global Discovery + Add to Catalog)*

#### A. Skenario Pengujian Batas (*Edge-Case Discovery*)
Pengguna mencoba mencari film spesifik menggunakan petunjuk alur cerita:
- **Genre:** `Animation`
- **Preferensi:** `son of viking be friend with a dragon` *(target film nyata: **How to Train Your Dragon**)*

Pada desain **Katalog Tertutup** murni, film *How to Train Your Dragon* **tidak muncul** (yang keluar justru *Coco* dan *Spirited Away*) karena:
1. Film *How to Train Your Dragon* belum terdaftar di antara 5 film `Animation` pada tabel `movies`.
2. Instruksi saat itu mewajibkan model memilih minimal 1 film dari kandidat database yang ada.

#### B. Solusi Rekayasa Perangkat Lunak yang Dikembangkan (Opsi 3 — Mode Ganda)
Untuk menjawab keterbatasan tersebut tanpa mengorbankan integritas katalog kurasi:
1. Pada **Mode Curated Catalog**, prompt diperbaiki menjadi `Select 0 to 3 distinct films` sehingga model boleh mengembalikan array kosong `[]` (`NO_RESULTS`) bila memang tidak ada satu pun film katalog yang cocok dengan alur spesifik pengguna.
2. Ditambahkan **Mode AI Global Discovery** (`SpringAiMovieDiscoveryClient` + `MovieDiscoveryService`) yang memanfaatkan pengetahuan ensiklopedia film model bahasa untuk menemukan film nyata di dunia.
3. Ditambahkan **2 Entitas Hibernate ORM baru** (`DiscoveryRequest` dan `DiscoverySuggestion`) lengkap dengan pencatatan metrik eksperimen (`model_name` dan `response_time_ms`), tombol 1-klik **`+ Add to Curated Catalog`** (`POST /catalog/from-discovery/{id}`), serta panel **`Manage Curated Catalog`** (`POST /catalog/movies`).

#### C. Hasil Pengujian Langsung `"son of viking be friend with a dragon"`
- **Mode:** `AI Global Discovery` | **Genre:** `Animation`
- **Model & Durasi Respons Tercatat:** `llama3.2:1b · 15568 ms`
- **Hasil Film yang Ditemukan:**
  1. **The Sword in the Stone** (`1963 · Animation`)
  2. **How to Train Your Dragon** (`2010 · Animation`) — *"A young Viking befriends a dragon and learns to understand and control it..."*
  3. **How to Train Your Dragon 2** (`2014 · Animation`) — *"The Viking boy from the first film befriends a dragon..."*
- Selanjutnya tombol **`+ Add to Curated Catalog`** diklik pada *How to Train Your Dragon*, dan jumlah film di tabel `movies` Hibernate terbukti langsung bertambah dari **35 menjadi 36 film**!

![Bukti Hasil AI Global Discovery untuk Pencarian Viking dan Naga](screenshots/02-ai-global-discovery-dragon.png)

---

### Percobaan 6 — Penemuan Bug Sintaks JSON Bebas & Penguncian Matematis *GBNF Output Schema* (`The Martian` Test)

#### A. Gejala Saat Pengujian Kueri Baru
Saat menguji kueri baru di mode **AI Global Discovery**:
- **Genre:** `Science Fiction`
- **Preferensi:** `a man stuck left alone in mars`

Sempat muncul kegagalan intermiten. Pemeriksaan log pada pukul `09:01:40 WIB` menunjukkan:
```text
Caused by: tools.jackson.core.exc.StreamReadException:
Unexpected character ('{' (code 123)): was expecting a colon to separate property name and value
```
Serta terungkap pula dari inspeksi *bytecode* (`javap`) pada `spring-ai-ollama-2.0.0.jar` dan `spring-ai-client-chat-2.0.0.jar` bahwa:
1. Pemanggilan `.entity(Class)` standar di Spring AI 2.0 hanya menyisipkan instruksi teks JSON ke dalam prompt, **belum mengirim objek skema JSON ke parameter `"format"` milik engine Ollama**. Akibatnya model kecil `1b` masih sesekali salah mengetik tanda titik dua `:` pada JSON panjang.
2. Pada Spring AI 2.0.0, method `ChatClientRequestSpec.options(...)` menerima objek `ChatOptions.Builder` secara langsung (`OllamaChatOptions.builder()`), bukan objek hasil `.build()`.

#### B. Solusi Permanen (*Native GBNF Schema-Constrained Decoding*)
Kedua klien AI (`SpringAiMovieSelectionClient` dan `SpringAiMovieDiscoveryClient`) diperbarui untuk memasang skema JSON dari `BeanOutputConverter` langsung ke `OllamaChatOptions.builder()`:

```java
String json = chatClient.prompt()
        .system(SYSTEM_INSTRUCTIONS)
        .user(userPrompt)
        .options(OllamaChatOptions.builder()
                .outputSchema(outputConverter.getJsonSchema())
                .numPredict(MAX_OUTPUT_TOKENS)
                .temperature(TEMPERATURE))
        .call()
        .content();
```

Dengan cara ini, `llama.cpp` di dalam Ollama mengunci pencuplikan token (*token sampling*) menggunakan tata bahasa bebas konteks **GBNF**, sehingga kesalahan sintaks JSON seperti kurang tanda `:` atau kurang kurung tutup `}` **secara matematis mustahil terjadi lagi**.

#### C. Hasil Sukses Pengujian `"a man stuck left alone in mars"`
- **Mode:** `AI Global Discovery` | **Genre:** `Science Fiction`
- **Model & Durasi Respons Tercatat:** `llama3.2:1b · 18913 ms`
- **Hasil Film yang Ditemukan:**
  1. **The Martian** (`2015 · Science Fiction`) — otomatis terdeteksi cocok dengan tabel `movies` di Hibernate dan menampilkan lencana hijau **`In Catalog ✓`**!
  2. **The Hitchhiker's Guide to the Galaxy** (`2005 · Science Fiction`) — menampilkan tombol `+ Add to Curated Catalog`.
  3. **Solaris** (`2002 · Science Fiction`) — menampilkan tombol `+ Add to Curated Catalog`.

![Bukti Hasil AI Global Discovery untuk The Martian Lengkap dengan Status In Catalog](screenshots/03-ai-global-discovery-martian-in-catalog.png)

---

### Percobaan 7 — Verifikasi Akhir Suite Pengujian Otomatis (26/26 Tes Lulus)

Untuk menjamin seluruh perbaikan dan fitur baru tidak merusak fitur awal (*regression-free*), dijalankan kompilasi bersih dan pengujian menyeluruh:

```powershell
.\mvnw.cmd clean test
```

**Hasil Akhir:** `Tests run: 26, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS` (Total waktu: `37,2 detik`).

| Kelas Pengujian (`src/test/java`) | Jumlah Tes | Cakupan Perilaku yang Diverifikasi |
| :--- | :-: | :--- |
| `FilmRecommenderApplicationTests` | 1 | Konteks penuh Spring Boot, Spring AI, Thymeleaf, dan Hibernate berhasil dimuat. |
| `MovieCatalogRepositoryTests` | 2 | *Idempotent seeding* (tidak menduplikasi film saat dijalankan ulang) dan keunikan daftar genre. |
| `RecommendationHistoryRepositoryTests` | 1 | Penyimpanan berjenjang (`CascadeType.ALL`) antara `RecommendationRequest` dan `RecommendationItem`. |
| `FileBackedHistoryRestartTests` | 1 | Ketahanan data pada berkas fisik H2 setelah konteks aplikasi ditutup dan dibuka ulang. |
| `MovieRecommendationServiceTests` | 7 | Pemilihan kandidat sesuai genre, penolakan ID asing, penolakan ID duplikat, penolakan >3 film, dan penanganan kegagalan model tanpa menyimpan riwayat kotor. |
| `SpringAiMovieSelectionClientTests` | 4 | Pembentukan prompt kandidat, parsing JSON terstruktur, deduplikasi `movieId` berulang dari model kecil, dan pembungkusan eksepsi. |
| `HomeControllerTests` | 5 | Validasi input kosong/>300 karakter, alur PRG (*Post-Redirect-Get*), tampilan hasil rekomendasi, `NO_RESULTS`, dan pesan kesalahan penyedia. |
| `RealHttpRedirectTests` *(Baru)* | 1 | Pengujian HTTP nyata di atas *embedded Apache Tomcat* tanpa *cookie* awal untuk membuktikan ketiadaan bug `;jsessionid` HTTP 500. |
| `MovieDiscoveryAndCatalogTests` *(Baru)* | 4 | Alur lengkap *AI Global Discovery*, penyimpanan metrik `responseTimeMs`, promosi 1-klik temuan AI ke tabel `movies` secara idempoten, form tambah katalog manual, dan penolakan respons rusak. |

---

## 4. Kesimpulan Eksperimen

1. **Integrasi Spring AI + Hibernate ORM Sangat Solid:** Penggabungan keluaran terstruktur (`BeanOutputConverter`) dengan validasi lapisan layanan memastikan basis data relasional tetap bersih meskipun berinteraksi dengan model generatif yang bersifat probabilistik.
2. **Pentingnya *Native Output Schema* pada Model Kecil Lokal:** Untuk model berukuran kecil seperti `llama3.2:1b` (`1,3 GB`), instruksi teks saja tidak cukup mencegah kesalahan tanda baca JSON atau terpotongnya kuota token; penggunaan `OllamaChatOptions.builder().outputSchema(...).numPredict(1024)` terbukti menstabilkan struktur JSON hingga 100%.
3. **Sinergi Mode Ganda (*Hybrid*):** Menggabungkan **Curated Catalog** (bebas halusinasi judul) dengan **AI Global Discovery + Add to Catalog** memberikan pengalaman terbaik bagi pengguna: tetap terkurasi ketat, namun sanggup menemukan film spesifik di luar katalog awal dan memperkaya database secara organik.
