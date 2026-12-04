# Mengenal Spring AI dalam Ekosistem Java Enterprise (J2EE / Jakarta EE): Kajian 5W + 1H

Dokumen ini disusun untuk memenuhi komponen tugas Proyek UAS **Rekayasa Perangkat Lunak Lanjut**, yaitu pembahasan komprehensif **5W + 1H mengenai Spring AI** serta bagaimana seluruh arsitekturnya dibungkus secara utuh di dalam ekosistem **Java Enterprise (J2EE / Jakarta EE)**.

---

## Ringkasan Eksekutif

Selama lebih dari dua dekade, bahasa pemrograman **Java** dan standar **J2EE (Java 2 Platform, Enterprise Edition)**—yang kini berevolusi menjadi **Jakarta EE**—menjadi tulang punggung aplikasi skala besar di sektor perbankan, telekomunikasi, pemerintahan, hingga perguruan tinggi. Namun ketika gelombang *Generative AI* dan *Large Language Models* (LLM) muncul, mayoritas pustaka awal berpusat pada ekosistem Python, sehingga tim pengembang Java sempat menghadapi kesenjangan integrasi.

**Spring AI** hadir sebagai kerangka kerja resmi dari ekosistem Spring untuk menjembatani dunia *Enterprise Java* dengan rekayasa kecerdasan buatan (*AI Engineering*). Melalui abstraksi yang konsisten, *type-safe*, dan idiomatik bagi programmer Java, pengembang dapat membangun aplikasi cerdas tanpa harus memecah sistem menjadi layanan Python terpisah.

---

## 1. WHAT — Apa Itu Spring AI?

**Spring AI** adalah kerangka kerja (*framework*) aplikasi untuk rekayasa AI di ekosistem Java/Spring yang menerapkan prinsip desain inti Spring—seperti **Portabilitas**, **Modularitas**, **Dependency Injection (IoC)**, dan pemrograman berbasis **POJO / Java Record**—ke dalam domain kecerdasan buatan.

Alih-alih memaksa programmer Java merakit *request* HTTP JSON mentah ke API tiap penyedia model AI satu per satu, Spring AI menyediakan antarmuka Java standar yang seragam untuk berbagai kapabilitas AI:

| Komponen Abstraksi Spring AI | Fungsi Utama dalam Aplikasi Java | Implementasi pada Proyek Ini |
| :--- | :--- | :--- |
| **`ChatClient` & `ChatModel`** | Antarmuka utama bergaya *fluent API* (mirip `RestClient` / `WebClient`) untuk mengirim *System Prompt* dan *User Prompt* ke LLM baik secara sinkron (`.call()`) maupun *streaming* (`.stream()`). | Digunakan di `SpringAiMovieSelectionClient` dan `SpringAiMovieDiscoveryClient`. |
| **`StructuredOutputConverter` (`BeanOutputConverter`)** | Menerjemahkan skema kelas/record Java menjadi *JSON Schema* dan secara otomatis memetakan (*deserialize*) keluaran teks AI menjadi objek Java bertipe kuat. | Memetakan respons AI langsung ke `MovieSelectionResponse` dan `MovieDiscoveryResponse`. |
| **`ChatOptions` & *Model-Specific Options*** | Mengatur parameter inferensi seperti nama model, `temperature`, kuota token maksimum (`numPredict` / `maxTokens`), hingga penguncian tata bahasa skema JSON (*GBNF Output Schema*). | `OllamaChatOptions.builder().outputSchema(...).numPredict(1024).temperature(0.2)`. |
| **`Advisors` API** | Mekanisme *interceptor* di sekitar pemanggilan AI (mirip *Servlet Filter* atau Spring AOP) untuk menyuntikkan *Chat Memory*, *Retrieval-Augmented Generation* (RAG), *logging*, atau validasi ulang output. | Arsitektur pendukung validasi & observabilitas percakapan. |
| **`@Tool` Function Calling** | Memungkinkan LLM memanggil metode bisnis Java secara terstruktur untuk mengambil data waktu nyata atau menjalankan aksi transaksional. | Dapat diperluas untuk integrasi kueri katalog dinamis. |
| **`EmbeddingModel` & `VectorStore`** | Mengubah teks dokumen menjadi vektor numerik dan menyimpannya ke basis data vektor (PGVector, Chroma, Milvus, Redis, Neo4j) untuk pencarian semantik (RAG). | Fondasi pengembangan pencarian sinopsis berbasis vektor. |

> [!IMPORTANT]
> Pada proyek ini digunakan **Spring AI 2.0.0 GA** di atas **Spring Boot 4.1.0** dan **Spring Framework 7.0**, yang merupakan generasi terkini Spring AI dengan dukungan penuh terhadap **Jakarta EE 11** dan penguncian skema keluaran terstruktur (*Structured Output Schema*) tingkat mesin inferensi.

---

## 2. WHY — Mengapa Menggunakan Spring AI?

Sebelum adanya Spring AI, tim Java Enterprise umumnya menghadapi tiga masalah besar ketika ingin menambahkan fitur AI ke sistem J2EE yang sudah berjalan:

1. **Ketergantungan Vendor (*Vendor Lock-in*):** Format JSON API milik OpenAI, Google Gemini, Anthropic Claude, dan Ollama lokal berbeda-beda. Jika kode bisnis terikat langsung ke format JSON satu vendor, mengganti model berarti menulis ulang lapisan integrasi.
2. **Ketidakpastian Format Keluaran LLM:** LLM pada dasarnya menghasilkan teks bebas yang rawan salah tanda baca JSON, mengulang data, atau berhalusinasi di luar aturan bisnis, sedangkan kode Java membutuhkan tipe data yang pasti sebelum disimpan ke database relasional.
3. **Fragmentasi Arsitektur (Java + Microservice Python):** Membuat servis Python terpisah hanya untuk memanggil LLM menambah beban operasional, latensi jaringan antar-servis, duplikasi konfigurasi keamanan, dan menyulitkan manajemen transaksi database.

**Alasan utama memilih Spring AI dalam arsitektur Java Enterprise:**
- **100% Satu Ekosistem Bahasa & Runtime (JVM):** Tampilan web, logika bisnis, validasi, pemanggilan AI, hingga penyimpanan **Hibernate ORM** berjalan menyatu dalam satu aplikasi Java yang kohesif.
- **Portabilitas Lintas Penyedia Model:** Kode bisnis cukup bergantung pada `ChatClient`. Berpindah dari model lokal gratis (**Ollama**) ke model *cloud* (OpenAI, Gemini, Azure, Bedrock) cukup mengganti *starter dependency* dan konfigurasi tanpa merombak logika domain.
- **Integrasi Langsung dengan Transaksi Database (`@Transactional`):** Hasil terstruktur dari Spring AI dapat langsung divalidasi dan disimpan ke tabel relasional melalui **Hibernate / Spring Data JPA** dalam satu batas transaksi atomik—jika validasi gagal, tidak ada data kotor yang tersimpan.
- **Kemudahan Pengujian Otomatis (*Testability*):** Karena berbasis antarmuka Java, komponen AI mudah di-*mock* atau di-*stub* pada JUnit & `MockMvc` tanpa harus menyalakan LLM sungguhan saat pengujian unit/integrasi berjalan.

---

## 3. WHO — Siapa Pengembang dan Pengguna Spring AI?

### A. Pengembang Spring AI
Spring AI dikembangkan secara resmi oleh **Tim Rekayasa Spring (VMware Tanzu / Broadcom)** bersama ratusan kontributor *open-source* global. Proyek ini dipimpin oleh tokoh-tokoh senior ekosistem Spring seperti **Mark Pollack** (pendiri proyek Spring Data dan Spring AI), **Christian Tzolov**, **Thomas Vitale**, dan dipopulerkan secara luas di komunitas Java oleh **Josh Long**.

### B. Target Pengguna Spring AI
1. **Pengembang & Arsitek Perangkat Lunak Java / J2EE / Jakarta EE** yang ingin mengadopsi fitur kecerdasan buatan tanpa meninggalkan kematangan ekosistem JVM.
2. **Institusi Enterprise (Perbankan, Asuransi, Pemerintahan, Rumah Sakit, E-Commerce)** yang sistem intinya (*core system*) sudah dibangun di atas Spring Boot dan Hibernate ORM, serta menuntut standar keamanan dan tata kelola tinggi.
3. **Akademisi dan Mahasiswa Rekayasa Perangkat Lunak** yang mempelajari penerapan pola desain berorientasi objek (*Adapter, Strategy, Builder, Repository, MVC*) pada sistem berbasis AI modern.

---

## 4. WHEN — Kapan Perkembangan Spring AI dan Kapan Sebaiknya Digunakan?

### A. Lini Masa Evolusi Spring AI
- **Pertengahan 2023:** Proyek eksperimental Spring AI diinisiasi oleh Mark Pollack sebagai respons terhadap ledakan pemanfaatan LLM di industri perangkat lunak.
- **2024 (Milestone 0.8 – 1.0 Mx):** Penambahan dukungan lintas penyedia model (OpenAI, Ollama, Vertex AI Gemini, Anthropic), diperkenalkannya API `ChatClient` bergaya *fluent*, `Advisors`, dan *Function/Tool Calling*.
- **Mei 2025 (Spring AI 1.0 GA):** Rilis produksi stabil pertama (*Generally Available*) untuk lini Spring Boot 3.x dengan standarisasi penamaan artefak `spring-ai-starter-model-*`.
- **Juni 2026 (Spring AI 2.0.0 GA):** Rilis generasi kedua yang selaras dengan **Spring Boot 4.x**, **Spring Framework 7**, **Jackson 3 (`tools.jackson`)**, **Hibernate ORM 7**, dan **Jakarta EE 11**—versi inilah yang digunakan pada proyek UAS ini.

### B. Kapan Spring AI Tepat Digunakan?
- Ketika aplikasi Java membutuhkan **penalaran bahasa alami** (seperti memahami deskripsi suasana hati atau petunjuk alur cerita film dari pengguna).
- Ketika aplikasi membutuhkan **transformasi teks tak terstruktur menjadi entitas terstruktur** yang siap divalidasi dan disimpan ke database relasional.
- Ketika organisasi membutuhkan **inferensi AI privat (*on-premise*)** menggunakan **Ollama** agar data pengguna tetap berada di mesin lokal tanpa biaya API eksternal.

*Sebaliknya*, Spring AI **tidak perlu** dipanggil untuk operasi deterministik murni seperti filter daftar genre, validasi panjang karakter formulir, atau pembacaan riwayat transaksi—tugas tersebut tetap ditangani langsung oleh kode Java dan kueri SQL Hibernate agar cepat dan efisien.

---

## 5. WHERE — Di Mana Spring AI Ditempatkan dalam Arsitektur JAVA: J2EE?

Instruksi tugas ini menekankan prinsip: **"SPRING AI `<JAVA>` … semua dibungkus lewat JAVA: J2EE"**.

Secara historis, platform **J2EE (Java 2 Platform, Enterprise Edition)** mendefinisikan arsitektur aplikasi *multi-tier* di atas JVM yang terdiri atas *Web Tier* (Servlet/JSP), *Business Tier*, dan *EIS/Persistence Tier* (JDBC/ORM). Sejak pengalihan pengelolaan dari Oracle ke Eclipse Foundation, spesifikasi J2EE resmi berganti nama menjadi **Jakarta EE** (terlihat langsung pada kode sumber proyek ini yang menggunakan paket `jakarta.servlet.*`, `jakarta.persistence.*`, dan `jakarta.validation.*`).

Di dalam proyek **AI Film Recommender**, seluruh lapisan aplikasi dibungkus **100% di dalam ekosistem Java / Jakarta EE** tanpa ketergantungan *frontend framework* JavaScript terpisah maupun *backend* Python:

```mermaid
flowchart TB
    subgraph Client["Client Tier"]
        Browser["Browser Pengguna (HTML5 + CSS3)"]
    end

    subgraph JVM["Java Enterprise Runtime (JVM + Embedded Apache Tomcat 11 / Jakarta EE 11)"]
        direction TB
        subgraph WebTier["Web / Presentation Tier (Jakarta Servlet 6.1 + Jakarta Validation 3.1)"]
            Controller["HomeController (@Controller Spring Web MVC)"]
            View["Thymeleaf Template Engine (index.html - Modernisasi Server-Side View J2EE)"]
        end

        subgraph BizTier["Business & AI Engineering Tier"]
            RecSvc["MovieRecommendationService (Mode Katalog Tertutup)"]
            DiscSvc["MovieDiscoveryService (@Transactional Mode AI Global & CRUD Katalog)"]
            SelClient["SpringAiMovieSelectionClient (ChatClient + BeanOutputConverter)"]
            DiscClient["SpringAiMovieDiscoveryClient (ChatClient + GBNF OutputSchema)"]
        end

        subgraph DataTier["Persistence Tier (Jakarta Persistence 3.2 / JPA)"]
            Repo["Spring Data JPA Repositories (4 Interface Repository)"]
            Hibernate["Hibernate ORM Core 7.4.1.Final + HikariCP Connection Pool"]
        end
    end

    subgraph Infra["Infrastruktur Lokal"]
        H2[("Database Relasional H2 File (./data/film-recommender.mv.db)")]
        Ollama["Mesin Inferensi Lokal Ollama v0.40.18 (127.0.0.1:11434 - Model llama3.2:1b / llama3.2)"]
    end

    Browser <-->|"HTTP GET / POST"| Controller
    Controller <--> View
    Controller --> RecSvc
    Controller --> DiscSvc
    RecSvc --> SelClient
    DiscSvc --> DiscClient
    RecSvc --> Repo
    DiscSvc --> Repo
    Repo --> Hibernate
    Hibernate <-->|"JDBC SQL"| H2
    SelClient <-->|"HTTP REST /api/chat (JSON Schema)"| Ollama
    DiscClient <-->|"HTTP REST /api/chat (JSON Schema)"| Ollama
```

Melalui pembungkusan ini:
1. **Web Tier:** Dijalankan oleh *Servlet Container* **Apache Tomcat 11.0.22** menggunakan `DispatcherServlet` (`jakarta.servlet.http.HttpServlet`) dan dirender di sisi server oleh **Thymeleaf**.
2. **Business & AI Tier:** Dikelola oleh IoC Container Spring, di mana **Spring AI** berada di lapisan adaptor infrastruktur (`MovieSelectionClient` & `MovieDiscoveryClient`) yang dipanggil oleh *Domain Service*.
3. **Persistence Tier:** Dikelola oleh **Hibernate ORM 7.4.1** yang memetakan 5 kelas `@Entity` (`jakarta.persistence.Entity`) ke tabel fisik database relasional.

---

## 6. HOW — Bagaimana Cara Kerja Spring AI di Dalam Aplikasi Ini?

Implementasi nyata Spring AI pada proyek **AI Film Recommender** bekerja melalui **lima tahapan teknis berurutan** setiap kali pengguna meminta rekomendasi film:

### Tahap 1: Konfigurasi *Bill of Materials* (BOM) dan Auto-Configuration Maven
Pada `pom.xml`, versi seluruh modul Spring AI dijaga agar selaras menggunakan `spring-ai-bom` versi `2.0.0`, lalu cukup menambahkan satu *starter* model (`spring-ai-starter-model-ollama`). Spring Boot secara otomatis menyiapkan bean `OllamaChatModel` dan `ChatClient.Builder`.

### Tahap 2: Pembentukan Skema Keluaran Terstruktur (`BeanOutputConverter`)
Aplikasi mendefinisikan struktur jawaban yang diinginkan menggunakan **Java Record** murni, misalnya:
- `MovieSelectionResponse(List<MovieSelection> selections)` untuk **Mode Curated Catalog** (berisi `movieId` katalog dan `reason`).
- `MovieDiscoveryResponse(List<DiscoveredMovieChoice> films)` untuk **Mode AI Global Discovery** (berisi `title`, `releaseYear`, `synopsis`, dan `reason`).

`BeanOutputConverter` menghasilkan *JSON Schema* baku langsung dari struktur Java Record tersebut.

### Tahap 3: Penguncian *Grammar* Skema JSON & Kuota Token pada `OllamaChatOptions`
Salah satu hasil eksperimen terpenting pada proyek ini adalah mengunci struktur JSON langsung di level *token sampling* Ollama menggunakan `OllamaChatOptions.builder()`:

```java
String json = chatClient.prompt()
        .system(SYSTEM_INSTRUCTIONS)
        .user(userPrompt)
        .options(OllamaChatOptions.builder()
                .outputSchema(outputConverter.getJsonSchema())
                .numPredict(1024)
                .temperature(0.2))
        .call()
        .content();
MovieDiscoveryResponse raw = outputConverter.convert(json);
```

Dengan mengirim `outputSchema(...)` ke Ollama, mesin `llama.cpp` mengompilasi skema tersebut menjadi aturan tata bahasa **GBNF (*GGML BNF*)**, sehingga model sekecil `llama3.2:1b` (1,3 GB) sekalipun **tidak mungkin menghasilkan JSON yang rusak sintaksnya**, dan `numPredict(1024)` mencegah pemotongan kalimat di tengah objek JSON.

### Tahap 4: Pemisahan Data Pengguna dari Instruksi Sistem & Validasi Domain (*Guardrails*)
Spring AI memisahkan pesan `.system(...)` dan `.user(...)` agar masukan pengguna diperlakukan sebagai data pencarian, bukan perintah untuk membajak aturan sistem (*Prompt Injection Defense*). Setelah objek Java terbentuk, lapisan `Service` melakukan pemeriksaan ketat:
- Pada **Mode Curated Catalog** (`MovieRecommendationService`), setiap `movieId` wajib benar-benar berasal dari kandidat genre di database, tidak boleh melebihi 3 film, tidak boleh duplikat, dan alasan tidak boleh kosong.
- Pada **Mode AI Global Discovery** (`MovieDiscoveryService`), judul, tahun rilis wajar (`1888–2035`), sinopsis, dan alasan diperiksa kelengkapannya, diukur waktu responsnya (`responseTimeMs`), serta dicocokkan secara otomatis dengan tabel `movies` untuk menandai apakah film tersebut sudah ada di katalog lokal (`In Catalog ✓`).

### Tahap 5: Persistensi Transaksional melalui Hibernate ORM
Hanya rekomendasi yang lolos seluruh validasi yang disimpan oleh **Hibernate ORM** ke database (`recommendation_requests` + `recommendation_items` atau `discovery_requests` + `discovery_suggestions`). Pengguna bahkan dapat mempromosikan film temuan AI dari **Mode AI Global Discovery** menjadi anggota tetap tabel `movies` hanya dengan satu klik tombol **`+ Add to Curated Catalog`**.

---

## Kesimpulan

Melalui pendekatan **5W + 1H**, terlihat jelas bahwa **Spring AI** bukan sekadar pembungkus pemanggilan API *chatbot*, melainkan fondasi rekayasa perangkat lunak yang menyatukan kecerdasan model bahasa besar dengan ketertiban arsitektur **Java Enterprise (J2EE / Jakarta EE)**—mulai dari keamanan tipe data (*type-safety*), validasi bisnis berlapis, pengujian otomatis, hingga integrasi transaksional bersama **Hibernate ORM**.
