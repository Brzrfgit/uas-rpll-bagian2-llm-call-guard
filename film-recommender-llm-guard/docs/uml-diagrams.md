# Dokumentasi Rekayasa Perangkat Lunak & Diagram UML Lengkap

Dokumen ini menyajikan pemodelan **Unified Modeling Language (UML)** secara menyeluruh untuk aplikasi **AI Film Recommender** yang dibangun di atas arsitektur **Java Enterprise (Jakarta EE 11 / Spring Boot 4.1 + Spring AI 2.0 + Hibernate ORM 7.4)**.

Cakupan diagram pada dokumen ini meliputi:
1. **Use Case Diagram** beserta **Tabel Spesifikasi Use Case**
2. **Activity Diagram** (Alur Rekomendasi *Hybrid* & Validasi)
3. **Class Diagram** (Arsitektur Berlapis MVC, Service, AI Client, Repository, & Entity)
4. **Sequence Diagram** (3 Skenario Inti: *Curated Catalog*, *AI Global Discovery*, dan *Promote to Catalog*)
5. **Component & Deployment Diagram** (Pembungkusan dalam Runtime Java / J2EE)

---

## 1. Use Case Diagram & Spesifikasi Use Case

### A. Diagram Use Case

```mermaid
flowchart LR
    User(["👤 Pengguna"])
    Ollama(["🤖 Layanan Lokal Ollama\n(LLM llama3.2 / 1b)"])

    subgraph System["Sistem AI Film Recommender (Java / Jakarta EE)"]
        UC1(["UC-01: Meminta Rekomendasi\nMode Curated Catalog"])
        UC2(["UC-02: Mencari Film Dunia Nyata\nMode AI Global Discovery"])
        UC3(["UC-03: Menyimpan Film Temuan AI\nke Katalog Kurasi (1-Klik)"])
        UC4(["UC-04: Mengelola & Menambah\nKatalog Film Manual"])
        UC5(["UC-05: Melihat Riwayat Rekomendasi\n& Telemetri Discovery"])
        UC6(["UC-06: Memvalidasi Skema JSON\n& Aturan Domain"])
    end

    User --> UC1
    User --> UC2
    User --> UC3
    User --> UC4
    User --> UC5

    UC1 -.->|"<<include>>"| UC6
    UC2 -.->|"<<include>>"| UC6
    UC1 --> Ollama
    UC2 --> Ollama
```

*(Representasi sumber PlantUML ekuivalen tersedia di bagian lampiran bawah bagi alat CASE eksternal).*

### B. Tabel Spesifikasi Use Case Utama

| Kode | Nama Use Case | Aktor | Kondisi Awal (*Pre-condition*) | Alur Utama (*Main Flow*) | Alur Alternatif / Eksepsi | Kondisi Akhir (*Post-condition*) |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **UC-01** | Meminta Rekomendasi Mode *Curated Catalog* | Pengguna, Ollama | Katalog film terisi di DB H2 dan layanan Ollama aktif. | 1. Pengguna memilih mode *Curated Catalog*, genre, dan preferensi (<=300 karakter).<br>2. Sistem memuat kandidat film sesuai genre.<br>3. Spring AI mengirim kandidat ke Ollama dengan skema `MovieSelectionResponse`.<br>4. Sistem memvalidasi `movieId` berada di kandidat & maks. 3 item.<br>5. Sistem menyimpan `RecommendationRequest` beserta `RecommendationItem` dan menampilkan hasil. | - **Input tidak valid:** Form dikembalikan dengan pesan validasi tanpa memanggil AI.<br>- **Tidak ada film yang cocok (`[]`):** Tampil status `NO_RESULTS` tanpa menyimpan riwayat.<br>- **Ollama mati / output tidak lolos validasi:** Tampil pesan `ERROR` tanpa menyimpan data kotor. | Permintaan dan peringkat film katalog tersimpan di tabel `recommendation_requests` & `recommendation_items`. |
| **UC-02** | Mencari Film Dunia Nyata Mode *AI Global Discovery* | Pengguna, Ollama | Layanan Ollama aktif. | 1. Pengguna memilih mode *AI Global Discovery*, genre, dan deskripsi alur/suasana film.<br>2. Spring AI memanggil Ollama dengan penguncian GBNF `MovieDiscoveryResponse` dan mengukur durasi (`ms`).<br>3. Sistem memvalidasi judul, tahun (`1888–2035`), sinopsis, dan alasan.<br>4. Sistem mencocokkan tiap judul+tahun ke tabel `movies` untuk status `In Catalog`.<br>5. Sistem menyimpan `DiscoveryRequest` & `DiscoverySuggestion` lalu merender kartu hasil. | - **Ollama gagal dihubungi / respons kosong:** Tampil pesan kesalahan `DiscoveryOutcome.error()` dan transaksi tidak menyimpan entri. | Entri pencarian global beserta nama model dan waktu respons (`response_time_ms`) tersimpan di Hibernate. |
| **UC-03** | Menyimpan Film Temuan AI ke Katalog Kurasi | Pengguna | Terdapat minimal satu item `DiscoverySuggestion` yang belum berstatus `In Catalog`. | 1. Pengguna menekan tombol `+ Add to Curated Catalog` pada kartu film temuan AI.<br>2. Sistem memeriksa keunikan `(title, release_year)` di tabel `movies`.<br>3. Sistem menyimpan entitas `Movie` baru dan menautkan foreign key `catalog_movie_id` pada `DiscoverySuggestion`. | - **Film sudah ada di katalog:** Sistem tidak membuat baris ganda, tetap menautkan relasi, dan memberi notifikasi bahwa film sudah tercatat. | Jumlah film di tabel `movies` bertambah dan item bertanda `In Catalog ✓`. |
| **UC-04** | Mengelola & Menambah Katalog Film Manual | Pengguna | Halaman utama terbuka. | 1. Pengguna membuka panel *Manage Curated Catalog* dan mengisi judul, tahun, genre, serta sinopsis.<br>2. Sistem memvalidasi input `CatalogMovieForm` dan menyimpan entitas `Movie` ke Hibernate. | - **Kolom kosong / tahun di luar batas:** Sistem menampilkan pesan validasi pada panel katalog. | Film baru tersedia untuk dipilih pada mode *Curated Catalog*. |

---

## 2. Activity Diagram (Alur Pemrosesan Rekomendasi Hybrid)

```mermaid
flowchart TD
    Start(["Mulai: Pengguna Mengisi Form & Klik Recommend Films"])
    ValForm{"Validasi Jakarta Validation\n(Genre terisi & Preferensi <= 300 kar)?"}
    ErrForm["Simpan BindingResult ke FlashAttribute\n& Redirect ke GET /"]
    EndForm(["Tampilkan Pesan Kesalahan Input"])

    CheckMode{"Periksa SearchMode"}

    subgraph CatalogFlow["Alur Mode Curated Catalog"]
        LoadCand["Query Hibernate: Cari Film Sesuai Genre"]
        HasCand{"Kandidat Ditemukan?"}
        CallSelAI["SpringAiMovieSelectionClient:\nKirim Kandidat + GBNF Schema ke Ollama"]
        ValSel{"ID Valid, Unik,\n<= 3 Film & Tidak Kosong?"}
        SaveRec["Hibernate saveAndFlush:\nRecommendationRequest + RecommendationItem"]
    end

    subgraph DiscoveryFlow["Alur Mode AI Global Discovery"]
        CallDiscAI["SpringAiMovieDiscoveryClient:\nKirim Petunjuk Plot + GBNF Schema ke Ollama\n& Ukur Waktu Respons (ms)"]
        ValDisc{"Judul, Tahun (1888-2035),\nSinopsis & Alasan Valid?"}
        MatchCat["Cek Tabel movies: Tandai Relasi catalogMovie\nJika Judul + Tahun Sudah Ada"]
        SaveDisc["Hibernate saveAndFlush:\nDiscoveryRequest + DiscoverySuggestion"]
    end

    NoRes["Set Outcome Status = NO_RESULTS\n(Tidak Menyimpan ke Database)"]
    ErrAI["Set Outcome Status = ERROR\n(Tidak Menyimpan ke Database)"]
    Render(["Redirect ke GET / & Render Kartu Hasil + Riwayat di Thymeleaf"])

    Start --> ValForm
    ValForm -- "Tidak Valid" --> ErrForm --> EndForm
    ValForm -- "Valid" --> CheckMode

    CheckMode -- "CATALOG" --> LoadCand --> HasCand
    HasCand -- "Kosong" --> NoRes
    HasCand -- "Ada" --> CallSelAI --> ValSel
    ValSel -- "Array Kosong []" --> NoRes
    ValSel -- "Gagal / Error" --> ErrAI
    ValSel -- "Valid (1..3 Film)" --> SaveRec --> Render

    CheckMode -- "DISCOVERY" --> CallDiscAI --> ValDisc
    ValDisc -- "Array Kosong []" --> NoRes
    ValDisc -- "Gagal / Error" --> ErrAI
    ValDisc -- "Valid (1..3 Film)" --> MatchCat --> SaveDisc --> Render

    NoRes --> Render
    ErrAI --> Render
```

---

## 3. Class Diagram (Arsitektur Berlapis Java Enterprise)

Diagram kelas berikut menampilkan pemisahan tanggung jawab (*Separation of Concerns*) antara lapisan **Controller (Web MVC)**, **Service (Logika Bisnis & Transaksi)**, **AI Client Adapter (Spring AI)**, **Repository (Spring Data JPA)**, dan **Entity (Hibernate ORM)**:

```mermaid
classDiagram
    class HomeController {
        +home(Model) String
        +recommend(RecommendationForm, BindingResult, RedirectAttributes) String
        +saveDiscoveryToCatalog(Long, RedirectAttributes) String
        +addCatalogMovie(CatalogMovieForm, BindingResult, RedirectAttributes) String
    }

    class RecommendationForm {
        <<record>>
        +String genre
        +String preferences
        +SearchMode mode
    }

    class CatalogMovieForm {
        <<record>>
        +String title
        +Integer releaseYear
        +String genre
        +String synopsis
    }

    class SearchMode {
        <<enumeration>>
        CATALOG
        DISCOVERY
    }

    class MovieRecommendationService {
        +recommend(RecommendationForm) RecommendationOutcome
        -validate(MovieSelectionResponse, List~Movie~) List~MovieSelection~
    }

    class MovieDiscoveryService {
        +discover(RecommendationForm) DiscoveryOutcome
        +promoteSuggestionToCatalog(Long) CatalogSaveResult
        +addCatalogMovie(CatalogMovieForm) CatalogSaveResult
    }

    class MovieSelectionClient {
        <<interface>>
        +select(String genre, String preferences, List~Movie~ candidates) MovieSelectionResponse
    }

    class SpringAiMovieSelectionClient {
        -ChatClient chatClient
        -BeanOutputConverter~MovieSelectionResponse~ outputConverter
        +select(String, String, List~Movie~) MovieSelectionResponse
    }

    class MovieDiscoveryClient {
        <<interface>>
        +discover(String genre, String query) MovieDiscoveryResponse
    }

    class SpringAiMovieDiscoveryClient {
        -ChatClient chatClient
        -BeanOutputConverter~MovieDiscoveryResponse~ outputConverter
        +discover(String, String) MovieDiscoveryResponse
    }

    class MovieRepository {
        <<interface>>
        +existsByTitleAndReleaseYear(String, int) boolean
        +findByTitleIgnoreCaseAndReleaseYear(String, int) Optional~Movie~
        +findByGenreIgnoreCaseOrderByTitleAsc(String) List~Movie~
        +findAllByOrderByGenreAscTitleAsc() List~Movie~
        +findDistinctGenres() List~String~
    }

    class RecommendationRequestRepository {
        <<interface>>
        +findAllByOrderByCreatedAtDesc() List~RecommendationRequest~
    }

    class DiscoveryRequestRepository {
        <<interface>>
        +findAllByOrderByCreatedAtDesc() List~DiscoveryRequest~
    }

    class DiscoverySuggestionRepository {
        <<interface>>
        +findByTitleIgnoreCaseAndReleaseYear(String, int) List~DiscoverySuggestion~
    }

    class Movie {
        <<Entity>>
        -Long id
        -String title
        -int releaseYear
        -String genre
        -String synopsis
    }

    class RecommendationRequest {
        <<Entity>>
        -Long id
        -String genre
        -String preferences
        -Instant createdAt
        +addItem(Movie, int, String) void
    }

    class RecommendationItem {
        <<Entity>>
        -Long id
        -int rank
        -String reason
    }

    class DiscoveryRequest {
        <<Entity>>
        -Long id
        -String genre
        -String queryText
        -String modelName
        -long responseTimeMs
        -Instant createdAt
        +addSuggestion(...) DiscoverySuggestion
    }

    class DiscoverySuggestion {
        <<Entity>>
        -Long id
        -int rank
        -String title
        -int releaseYear
        -String genre
        -String synopsis
        -String reason
        +linkCatalogMovie(Movie) void
        +isInCatalog() boolean
    }

    HomeController --> MovieRecommendationService
    HomeController --> MovieDiscoveryService
    HomeController --> MovieRepository
    HomeController --> RecommendationRequestRepository
    HomeController --> DiscoveryRequestRepository
    HomeController ..> RecommendationForm
    HomeController ..> CatalogMovieForm
    RecommendationForm --> SearchMode

    MovieRecommendationService --> MovieSelectionClient
    MovieRecommendationService --> MovieRepository
    MovieRecommendationService --> RecommendationRequestRepository
    SpringAiMovieSelectionClient ..|> MovieSelectionClient

    MovieDiscoveryService --> MovieDiscoveryClient
    MovieDiscoveryService --> MovieRepository
    MovieDiscoveryService --> DiscoveryRequestRepository
    MovieDiscoveryService --> DiscoverySuggestionRepository
    SpringAiMovieDiscoveryClient ..|> MovieDiscoveryClient

    RecommendationRequest "1" *-- "0..3" RecommendationItem : items
    RecommendationItem "*" --> "1" Movie : movie
    DiscoveryRequest "1" *-- "1..3" DiscoverySuggestion : suggestions
    DiscoverySuggestion "*" --> "0..1" Movie : catalogMovie
```

---

## 4. Sequence Diagram

### Skenario A: Rekomendasi Mode *Curated Catalog*

```mermaid
sequenceDiagram
    actor User as Pengguna
    participant Browser
    participant Ctrl as HomeController
    participant Svc as MovieRecommendationService
    participant MovieRepo as MovieRepository
    participant AIClient as SpringAiMovieSelectionClient
    participant Ollama as Ollama (llama3.2:1b)
    participant ReqRepo as RecommendationRequestRepository

    User->>Browser: Pilih Mode CATALOG, Genre & Preferensi
    Browser->>Ctrl: POST /recommendations
    Ctrl->>Ctrl: Validasi @Valid RecommendationForm
    alt Input Tidak Valid
        Ctrl-->>Browser: 302 Redirect / (Flash BindingResult)
    else Input Valid
        Ctrl->>Svc: recommend(form)
        Svc->>MovieRepo: findByGenreIgnoreCaseOrderByTitleAsc(genre)
        MovieRepo-->>Svc: List<Movie> candidates
        alt Kandidat Kosong
            Svc-->>Ctrl: RecommendationOutcome.noResults()
        else Kandidat Tersedia
            Svc->>AIClient: select(genre, preferences, candidates)
            AIClient->>Ollama: POST /api/chat (Prompt + GBNF outputSchema + numPredict=1024)
            Ollama-->>AIClient: JSON MovieSelectionResponse
            AIClient->>AIClient: BeanOutputConverter.convert() & deduplicateSelections()
            AIClient-->>Svc: MovieSelectionResponse
            Svc->>Svc: validate(ID in candidates, <= 3, alasan valid)
            alt Validasi Berhasil & Tidak Kosong
                Svc->>ReqRepo: saveAndFlush(RecommendationRequest + Items)
                Svc-->>Ctrl: RecommendationOutcome.success(recommendations)
            else Gagal Validasi / Error Penyedia
                Svc-->>Ctrl: RecommendationOutcome.error()
            end
        end
        Ctrl-->>Browser: 302 Redirect / (Cookie JSESSIONID)
        Browser->>Ctrl: GET /
        Ctrl->>MovieRepo: Muat genre & katalog
        Ctrl->>ReqRepo: Muat riwayat rekomendasi (@EntityGraph)
        Ctrl-->>Browser: 200 OK (Render index.html)
    end
```

### Skenario B: Pencarian Dunia Nyata Mode *AI Global Discovery*

```mermaid
sequenceDiagram
    actor User as Pengguna
    participant Browser
    participant Ctrl as HomeController
    participant DiscSvc as MovieDiscoveryService
    participant DiscClient as SpringAiMovieDiscoveryClient
    participant Ollama as Ollama (llama3.2:1b)
    participant MovieRepo as MovieRepository
    participant DiscRepo as DiscoveryRequestRepository

    User->>Browser: Pilih Mode DISCOVERY, Genre & Petunjuk Plot
    Browser->>Ctrl: POST /recommendations (mode=DISCOVERY)
    Ctrl->>DiscSvc: discover(form)
    Note over DiscSvc: Mulai pencatatan System.nanoTime()
    DiscSvc->>DiscClient: discover(genre, preferences)
    DiscClient->>Ollama: POST /api/chat (Plot Clue + GBNF MovieDiscoveryResponse Schema)
    Ollama-->>DiscClient: JSON films [{title, releaseYear, synopsis, reason}]
    DiscClient-->>DiscSvc: MovieDiscoveryResponse
    Note over DiscSvc: Hitung elapsedMs & validasi tiap film
    loop Tiap Film yang Ditemukan (1..3)
        DiscSvc->>MovieRepo: findByTitleIgnoreCaseAndReleaseYear(title, year)
        MovieRepo-->>DiscSvc: Optional<Movie> existingCatalogMovie
    end
    DiscSvc->>DiscRepo: saveAndFlush(DiscoveryRequest + DiscoverySuggestion)
    DiscSvc-->>Ctrl: DiscoveryOutcome.success(views, modelName, elapsedMs)
    Ctrl-->>Browser: 302 Redirect /
    Browser->>Ctrl: GET /
    Ctrl-->>Browser: Render kartu hasil + lencana ms + tombol Add to Catalog / In Catalog ✓
```

### Skenario C: Promosi 1-Klik Temuan AI ke Katalog Hibernate (`+ Add to Curated Catalog`)

```mermaid
sequenceDiagram
    actor User as Pengguna
    participant Browser
    participant Ctrl as HomeController
    participant DiscSvc as MovieDiscoveryService
    participant SugRepo as DiscoverySuggestionRepository
    participant MovieRepo as MovieRepository

    User->>Browser: Klik "+ Add to Curated Catalog"
    Browser->>Ctrl: POST /catalog/from-discovery/{suggestionId}
    Ctrl->>DiscSvc: promoteSuggestionToCatalog(suggestionId)
    DiscSvc->>SugRepo: findById(suggestionId)
    SugRepo-->>DiscSvc: DiscoverySuggestion
    DiscSvc->>MovieRepo: findByTitleIgnoreCaseAndReleaseYear(title, releaseYear)
    alt Belum Ada di Tabel movies
        DiscSvc->>MovieRepo: saveAndFlush(new Movie(...))
        MovieRepo-->>DiscSvc: Movie baru tersimpan
    else Sudah Ada di Tabel movies
        MovieRepo-->>DiscSvc: Movie eksisting
    end
    DiscSvc->>SugRepo: findByTitleIgnoreCaseAndReleaseYear(...) & linkCatalogMovie(movie)
    DiscSvc->>SugRepo: flush()
    DiscSvc-->>Ctrl: CatalogSaveResult(movie, created)
    Ctrl-->>Browser: 302 Redirect / (Flash catalogNotice)
```

---

## 5. Component & Deployment Diagram (Pembungkusan JAVA: J2EE)

Diagram penempatan (*Deployment*) dan komponen berikut memperlihatkan bagaimana seluruh artefak berjalan secara utuh di dalam wadah **Java Enterprise** pada mesin lokal dan berinteraksi dengan basis data serta mesin AI:

```mermaid
flowchart LR
    subgraph UserDevice["Mesin Lokal Windows 11 (Host Node)"]
        BrowserNode["Web Browser\n(http://localhost:8080)"]

        subgraph JVMNode["OpenJDK JVM Process (Spring Boot 4.1 / Jakarta EE 11)"]
            TomcatComp["Embedded Apache Tomcat 11.0.22\n(Jakarta Servlet 6.1 Container)"]
            WebComp["Spring Web MVC + Thymeleaf\n(Presentation Component)"]
            DomainComp["Recommendation & Discovery Services\n(Transactional Business Component)"]
            AIComp["Spring AI 2.0 Ollama Client\n(ChatClient + BeanOutputConverter)"]
            ORMComp["Hibernate ORM 7.4.1 + HikariCP\n(Jakarta Persistence 3.2 Component)"]

            TomcatComp --> WebComp --> DomainComp
            DomainComp --> AIComp
            DomainComp --> ORMComp
        end

        subgraph StorageNode["Penyimpanan Relasional Lokal"]
            H2File[("Berkas H2 Database\n./data/film-recommender.mv.db")]
        end

        subgraph OllamaNode["Proses Daemon Ollama v0.40.18"]
            OllamaHTTP["REST Endpoint 127.0.0.1:11434\nModel GGUF: llama3.2:1b / llama3.2"]
        end

        BrowserNode <-->|"HTTP/1.1 + Cookie JSESSIONID"| TomcatComp
        ORMComp <-->|"JDBC Embedded File Protocol"| H2File
        AIComp <-->|"HTTP JSON + GBNF Schema"| OllamaHTTP
    end
```

---

## Lampiran: Sumber PlantUML Use Case

```plantuml
@startuml
left to right direction
actor Pengguna
actor "Model Ollama Lokal" as Ollama

rectangle "AI Film Recommender (Java / Jakarta EE)" {
  usecase "Meminta rekomendasi\nMode Curated Catalog" as UC1
  usecase "Mencari film dunia nyata\nMode AI Global Discovery" as UC2
  usecase "Menyimpan temuan AI\nke katalog kurasi" as UC3
  usecase "Mengelola & menambah\nkatalog film manual" as UC4
  usecase "Melihat riwayat rekomendasi\n& telemetri discovery" as UC5
  usecase "Memvalidasi skema JSON\n& aturan domain" as UC6
}

Pengguna --> UC1
Pengguna --> UC2
Pengguna --> UC3
Pengguna --> UC4
Pengguna --> UC5
UC1 ..> UC6 : <<include>>
UC2 ..> UC6 : <<include>>
UC1 --> Ollama
UC2 --> Ollama
@enduml
```
