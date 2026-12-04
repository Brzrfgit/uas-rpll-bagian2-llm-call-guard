# Dokumentasi Hibernate ORM & Pemodelan Data (Conceptual, Logical, dan Physical ERD)

Dokumen ini menyajikan perancangan basis data relasional aplikasi **AI Film Recommender** yang diimplementasikan menggunakan **Hibernate ORM `7.4.1.Final`** (**Jakarta Persistence / JPA `3.2`**) di atas **Spring Data JPA**—disusun mulai dari tingkat **Konseptual (CDM)**, **Logis (LDM)** beserta normalisasi, hingga **Fisik (PDM)** untuk memenuhi komponen penilaian **Hibernate `<ORM>`**.

> [!TIP]
> Untuk pemodelan perilaku dan struktur perangkat lunak (**Use Case, Activity, Class, Sequence, serta Component/Deployment Diagram**), silakan buka dokumen pendamping: [uml-diagrams.md](uml-diagrams.md).

---

## 1. Implementasi Hibernate ORM pada Aplikasi

Seluruh akses dan manipulasi data pada proyek ini menggunakan pemetaan objek-relasional (**ORM**) murni melalui **Hibernate** tanpa penulisan SQL mentah manual:

1. **Pemetaan Entitas (`@Entity` & `@Table`):** Lima kelas domain Java dipetakan langsung ke lima tabel relasional lengkap dengan batasan keunikan komposit (`@UniqueConstraint`).
2. **Relasi Berjenjang & Siklus Hidup Agregat (`@OneToMany`, `@ManyToOne`, `CascadeType.ALL`, `orphanRemoval = true`):**
   - `RecommendationRequest` mengelola koleksi `RecommendationItem` sebagai satu kesatuan agregat: menyimpan objek induk otomatis menyisipkan seluruh item berperingkatnya, dan menghapus induk otomatis membersihkan anak-anaknya.
   - `DiscoveryRequest` mengelola koleksi `DiscoverySuggestion` dengan pola agregat yang sama, ditambah relasi opsional (`@ManyToOne` nullable) dari `DiscoverySuggestion` menuju `Movie` (`catalog_movie_id`) untuk melacak film hasil temuan AI mana saja yang sudah dipromosikan ke katalog terkurasi.
3. **Optimasi Kueri Pencegahan *N+1 Select Problem* (`@EntityGraph`):**
   - Pada `RecommendationRequestRepository` digunakan `@EntityGraph(attributePaths = { "items", "items.movie" })`.
   - Pada `DiscoveryRequestRepository` digunakan `@EntityGraph(attributePaths = { "suggestions", "suggestions.catalogMovie" })`.
   - Dengan demikian, saat halaman utama memuat seluruh riwayat beserta detail filmnya, Hibernate mengambil relasi lewat `LEFT JOIN` tunggal yang efisien.
4. **Manajemen Transaksi Atomik (`@Transactional`):**
   - Operasi penemuan film, promosi temuan AI menjadi anggota katalog (`promoteSuggestionToCatalog`), dan penambahan katalog manual dibungkus dalam transaksi atomik sehingga kegagalan validasi tidak pernah meninggalkan baris yatim atau setengah tersimpan.
5. **Strategi Pembentukan Skema Otomatis (`ddl-auto`):**
   - Saat aplikasi berjalan normal, Hibernate memakai `spring.jpa.hibernate.ddl-auto=update` terhadap berkas H2 `./data/film-recommender.mv.db`.
   - Saat rangkaian 26 tes otomatis dijalankan (`@ActiveProfiles("test")`), Hibernate memakai `create-drop` di memori (`jdbc:h2:mem:filmrecommender-test`) agar setiap pengujian terisolasi bersih.

---

## 2. Conceptual Data Model (CDM)

**Conceptual Data Model** memetakan entitas bisnis utama dan hubungan konseptual di antaranya sebelum masuk ke rincian tipe kolom teknis:

```mermaid
flowchart LR
    M["Entitas: Film Katalog\n(Movie)"]
    RR["Entitas: Permintaan Rekomendasi Katalog\n(RecommendationRequest)"]
    RI["Entitas Asosiatif: Item Rekomendasi\n(RecommendationItem)"]
    DR["Entitas: Pencarian AI Global\n(DiscoveryRequest)"]
    DS["Entitas: Usulan Film Temuan AI\n(DiscoverySuggestion)"]

    RR ---|"1 memiliki 1..3"| RI
    M ---|"1 direferensikan oleh 0..*"| RI
    DR ---|"1 menghasilkan 1..3"| DS
    M -.-|"0..1 ditautkan ke 0..* (opsional)"| DS
```

### Penjelasan Konsep Relasi Bisnis
- **Jalur Katalog Kurasi (`RecommendationRequest` — `RecommendationItem` — `Movie`):** Menghubungkan satu permintaan rekomendasi pengguna dengan maksimal tiga film yang **wajib** sudah ada di katalog `Movie` (hubungan *Many-to-Many* antara permintaan dan film yang diuraikan melalui entitas asosiatif `RecommendationItem` agar dapat menyimpan atribut `rank` dan `reason`).
- **Jalur Penemuan Terbuka (`DiscoveryRequest` — `DiscoverySuggestion` — `Movie`):** Mencatat kueri penemuan film bebas beserta metrik kinerja model AI (`modelName` & `responseTimeMs`). Setiap `DiscoverySuggestion` menyimpan informasi film dunia nyata secara mandiri, dan memiliki tautan opsional ke `Movie` apabila film tersebut sudah ada atau kemudian ditambahkan oleh pengguna ke katalog kurasi.

---

## 3. Logical Data Model (LDM) & Analisis Normalisasi

### A. Diagram ERD Logis

```mermaid
erDiagram
    MOVIES ||--o{ RECOMMENDATION_ITEMS : "dipilih dalam"
    RECOMMENDATION_REQUESTS ||--|{ RECOMMENDATION_ITEMS : "memiliki"
    DISCOVERY_REQUESTS ||--|{ DISCOVERY_SUGGESTIONS : "menghasilkan"
    MOVIES |o--o{ DISCOVERY_SUGGESTIONS : "ditautkan ke katalog"

    MOVIES {
        bigint id PK
        string title
        int release_year
        string genre
        string synopsis
    }

    RECOMMENDATION_REQUESTS {
        bigint id PK
        string genre
        string preferences
        timestamp created_at
    }

    RECOMMENDATION_ITEMS {
        bigint id PK
        bigint request_id FK
        bigint movie_id FK
        int rank
        string reason
    }

    DISCOVERY_REQUESTS {
        bigint id PK
        string genre
        string query_text
        string model_name
        bigint response_time_ms
        timestamp created_at
    }

    DISCOVERY_SUGGESTIONS {
        bigint id PK
        bigint request_id FK
        bigint catalog_movie_id FK
        int rank
        string title
        int release_year
        string genre
        string synopsis
        string reason
    }
```

### B. Evaluasi Normalisasi Skema (Hingga *Third Normal Form* / 3NF)
1. **First Normal Form (1NF — Atomisitas Nilai):**
   Tidak ada kolom yang menyimpan daftar berulang (*repeating groups* seperti menyimpan 3 judul film dalam satu kolom teks dipisah koma). Daftar hasil rekomendasi dipecah menjadi baris-baris atomik di `recommendation_items` dan `discovery_suggestions`.
2. **Second Normal Form (2NF — Bebas Ketergantungan Parsial):**
   Seluruh tabel memiliki kunci utama tunggal (`id`) dan seluruh atribut non-kunci bergantung penuh pada identitas barisnya masing-masing (misalnya `reason` dan `rank` pada `recommendation_items` spesifik terhadap pasangan permintaan dan film tersebut, bukan milik `movies`).
3. **Third Normal Form (3NF — Bebas Ketergantungan Transitif):**
   Pada jalur *Curated Catalog*, atribut deskriptif film (`title`, `release_year`, `genre`, `synopsis`) hanya disimpan satu kali di tabel `movies` dan dirujuk lewat `movie_id` dari `recommendation_items`. Sementara pada `discovery_suggestions`, atribut film disimpan sebagai *snapshot* hasil tangkapan AI karena film tersebut pada awalnya belum tentu merupakan anggota katalog `movies`.

---

## 4. Physical Data Model (PDM) & Pemetaan Tabel Fisik

### A. Spesifikasi Kolom dan Batasan Fisik Database

| Nama Tabel Fisik | Kelas `@Entity` Java | Kolom | Tipe Data Fisik SQL | Batasan (*Constraints*) |
| :--- | :--- | :--- | :--- | :--- |
| **`movies`** | `Movie` | `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | `PRIMARY KEY` |
| | | `title` | `VARCHAR(160)` | `NOT NULL` |
| | | `release_year` | `INTEGER` | `NOT NULL` |
| | | `genre` | `VARCHAR(80)` | `NOT NULL` |
| | | `synopsis` | `VARCHAR(1200)` | `NOT NULL` |
| | | *(Komposit)* | `UNIQUE (title, release_year)` | `uk_movies_title_release_year` |
| **`recommendation_requests`** | `RecommendationRequest` | `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | `PRIMARY KEY` |
| | | `genre` | `VARCHAR(80)` | `NOT NULL` |
| | | `preferences` | `VARCHAR(300)` | `NOT NULL` |
| | | `created_at` | `TIMESTAMP WITH TIME ZONE` | `NOT NULL` |
| **`recommendation_items`** | `RecommendationItem` | `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | `PRIMARY KEY` |
| | | `request_id` | `BIGINT` | `NOT NULL`, `FOREIGN KEY -> recommendation_requests(id)` |
| | | `movie_id` | `BIGINT` | `NOT NULL`, `FOREIGN KEY -> movies(id)` |
| | | `rank` | `INTEGER` | `NOT NULL` |
| | | `reason` | `VARCHAR(500)` | `NOT NULL` |
| | | *(Komposit)* | `UNIQUE (request_id, rank)` | `uk_recommendation_items_request_rank` |
| **`discovery_requests`** | `DiscoveryRequest` | `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | `PRIMARY KEY` |
| | | `genre` | `VARCHAR(80)` | `NOT NULL` |
| | | `query_text` | `VARCHAR(300)` | `NOT NULL` |
| | | `model_name` | `VARCHAR(80)` | `NOT NULL` |
| | | `response_time_ms` | `BIGINT` | `NOT NULL` |
| | | `created_at` | `TIMESTAMP WITH TIME ZONE` | `NOT NULL` |
| **`discovery_suggestions`** | `DiscoverySuggestion` | `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | `PRIMARY KEY` |
| | | `request_id` | `BIGINT` | `NOT NULL`, `FOREIGN KEY -> discovery_requests(id)` |
| | | `catalog_movie_id` | `BIGINT` | `NULLABLE`, `FOREIGN KEY -> movies(id)` |
| | | `rank` | `INTEGER` | `NOT NULL` |
| | | `title` | `VARCHAR(160)` | `NOT NULL` |
| | | `release_year` | `INTEGER` | `NOT NULL` |
| | | `genre` | `VARCHAR(80)` | `NOT NULL` |
| | | `synopsis` | `VARCHAR(1200)` | `NOT NULL` |
| | | `reason` | `VARCHAR(500)` | `NOT NULL` |
| | | *(Komposit)* | `UNIQUE (request_id, rank)` | `uk_discovery_suggestions_request_rank` |

---

### B. Representasi DDL SQL yang Dibentuk oleh Hibernate ORM

Berikut skema DDL SQL ekuivalen yang dihasilkan secara otomatis oleh **Hibernate ORM 7.4.1** dari kelima entitas JPA proyek ini:

```sql
CREATE TABLE movies (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    title VARCHAR(160) NOT NULL,
    release_year INTEGER NOT NULL,
    genre VARCHAR(80) NOT NULL,
    synopsis VARCHAR(1200) NOT NULL,
    CONSTRAINT uk_movies_title_release_year UNIQUE (title, release_year)
);

CREATE TABLE recommendation_requests (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    genre VARCHAR(80) NOT NULL,
    preferences VARCHAR(300) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE recommendation_items (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    request_id BIGINT NOT NULL,
    movie_id BIGINT NOT NULL,
    rank INTEGER NOT NULL,
    reason VARCHAR(500) NOT NULL,
    CONSTRAINT uk_recommendation_items_request_rank UNIQUE (request_id, rank),
    CONSTRAINT fk_rec_items_request FOREIGN KEY (request_id) REFERENCES recommendation_requests(id),
    CONSTRAINT fk_rec_items_movie FOREIGN KEY (movie_id) REFERENCES movies(id)
);

CREATE TABLE discovery_requests (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    genre VARCHAR(80) NOT NULL,
    query_text VARCHAR(300) NOT NULL,
    model_name VARCHAR(80) NOT NULL,
    response_time_ms BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE discovery_suggestions (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    request_id BIGINT NOT NULL,
    catalog_movie_id BIGINT,
    rank INTEGER NOT NULL,
    title VARCHAR(160) NOT NULL,
    release_year INTEGER NOT NULL,
    genre VARCHAR(80) NOT NULL,
    synopsis VARCHAR(1200) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    CONSTRAINT uk_discovery_suggestions_request_rank UNIQUE (request_id, rank),
    CONSTRAINT fk_disc_suggestions_request FOREIGN KEY (request_id) REFERENCES discovery_requests(id),
    CONSTRAINT fk_disc_suggestions_catalog_movie FOREIGN KEY (catalog_movie_id) REFERENCES movies(id)
);
```
