# AI Film Recommender — Proyek UAS Berkelompok Spring AI (Java / Jakarta EE & Hibernate ORM)

**AI Film Recommender** adalah aplikasi web berbasis **Java Enterprise (J2EE / Jakarta EE 11)** menggunakan **Spring Boot 4.1.0**, **Spring AI 2.0.0**, **Thymeleaf**, dan **Hibernate ORM 7.4.1** yang memadukan pencarian film terkurasi dengan kecerdasan buatan lokal (**Ollama**) secara *type-safe* dan tervalidasi penuh.

Aplikasi ini menyediakan **Mode Ganda (*Hybrid*)**:
1. **Curated Catalog Mode:** Memilih hingga 3 film khusus dari katalog terverifikasi di database relasional **Hibernate** (35+ film awal dalam 7 genre) tanpa risiko halusinasi judul di luar katalog.
2. **AI Global Discovery Mode:** Menemukan film nyata di seluruh dunia berdasarkan petunjuk alur cerita, karakter, atau suasana hati (misalnya *"son of viking be friend with a dragon"* → **How to Train Your Dragon (2010)** atau *"a man stuck left alone in mars"* → **The Martian (2015)**), mencatat metrik durasi inferensi (`ms`), menandai otomatis film yang sudah ada di katalog (`In Catalog ✓`), serta menyediakan tombol **1-Klik `+ Add to Curated Catalog`** dan panel **`Manage Curated Catalog`**.

---

## Navigasi Dokumentasi Proyek UAS (Sesuai Instruksi Tugas)

Seluruh dokumen disusun secara terstruktur di dalam folder `docs/` agar mudah diperiksa per komponen penilaian:

| No | Komponen Tugas UAS | Dokumen Lengkap | Ringkasan Isi |
| :-: | :--- | :--- | :--- |
| **1** | **Tulisan 5W + 1H Spring AI & Konteks JAVA: J2EE** | [docs/spring-ai-5w1h.md](docs/spring-ai-5w1h.md) | Kajian *What, Why, Who, When, Where, How* tentang framework Spring AI, komponen intinya, serta pembungkusan utuh dalam arsitektur Java Enterprise (Jakarta Servlet, MVC, Thymeleaf, JPA/Hibernate). |
| **2** | **Dokumentasi Eksperimen / Ngoprek (*Step-by-Step*)** | [docs/experiment-report.md](docs/experiment-report.md) | Catatan kronologis **7 percobaan nyata**: instalasi Ollama, konfigurasi server, *troubleshooting* 4 *bug* nyata (HTTP 500 `;jsessionid`, duplikasi ID, batas token JSON, dan penguncian skema GBNF), hasil uji langsung beserta *screenshot*, dan verifikasi 26 tes otomatis. |
| **3** | **Dokumentasi Diagram UML Lengkap** | [docs/uml-diagrams.md](docs/uml-diagrams.md) | **Use Case Diagram** (+ tabel spesifikasi), **Activity Diagram**, **Layered Class Diagram**, **3 Sequence Diagram**, serta **Component & Deployment Diagram**. |
| **4** | **Nilai PLUS: Hibernate `<ORM>` & Data Model (ERD)** | [docs/data-model.md](docs/data-model.md) | Penjelasan arsitektur **Hibernate ORM** (5 entitas berelasi), **Conceptual Data Model (CDM)**, **Logical Data Model (LDM)** + evaluasi normalisasi **3NF**, serta **Physical Data Model (PDM)** + skema SQL DDL. |
| **5** | **Informasi Tambahan & Panduan Share GitHub** | [docs/additional-notes.md](docs/additional-notes.md) | Silsilah J2EE ke Jakarta EE 11, pertahanan berlapis keamanan AI (*Prompt Injection* & *Hallucination Guardrails*), perbandingan model `llama3.2:1b` vs `3b`, profil migrasi MySQL, dan panduan *share* ke `rizalbroer@uinjkt.ac.id`. |

---

## Spesifikasi Teknologi (*Pure Java / Jakarta EE Stack*)

| Lapisan Arsitektur | Teknologi & Versi |
| :--- | :--- |
| **Bahasa & Runtime** | Java (Target Bytecode Java 17; teruji di Java 26 & OpenJDK 27) |
| **Web Container & Presentation** | Spring Boot `4.1.0`, Embedded Apache Tomcat `11.0.22` (`jakarta.servlet` 6.1), Spring Web MVC `7.0.8`, Thymeleaf `3.1.5` |
| **Validasi Input** | Jakarta Bean Validation `3.1` (`@NotBlank`, `@Size`, `@Min`, `@Max`) |
| **AI Engineering Framework** | Spring AI `2.0.0` (`ChatClient`, `BeanOutputConverter`, `OllamaChatOptions` GBNF Output Schema) |
| **Penyedia Model AI** | Ollama Lokal `v0.40.18` (`llama3.2:1b` ukuran 1,3 GB atau `llama3.2` ukuran 2,0 GB) |
| **ORM & Database** | Hibernate ORM `7.4.1.Final` (`jakarta.persistence` 3.2), Spring Data JPA, HikariCP, H2 Database `2.4.240` |
| **Pengujian Otomatis** | JUnit Jupiter 6, Spring Boot Test, MockMvc, Mockito, Embedded Tomcat HTTP Test (**26 Tes Lulus**) |

---

## Prasyarat & Cara Menjalankan Aplikasi

### 1. Prasyarat
- **JDK 17** atau lebih baru (Maven tidak perlu diinstal manual karena proyek sudah menyertakan **Maven Wrapper** `mvnw` / `mvnw.cmd`).
- **Ollama** terpasang dan aktif di komputer lokal (`http://127.0.0.1:11434`).

### 2. Menyiapkan Ollama dan Model Lokal
Jika belum memasang Ollama di Windows, pasang melalui `winget` lalu unduh salah satu model berikut (pilih `llama3.2:1b` untuk ukuran paling ringan & cepat, atau `llama3.2` untuk model 3B standar):

```powershell
winget install --id Ollama.Ollama -e
ollama pull llama3.2:1b
```

*(Apabila ingin memakai model `llama3.2` versi 3B, jalankan `ollama pull llama3.2` dan atur `$env:SPRING_AI_OLLAMA_CHAT_MODEL = "llama3.2"` sebelum menyalakan aplikasi).*

### 3. Menjalankan Server Aplikasi
Dari folder proyek `Project-UAS-RPLLanjut`, jalankan:

```powershell
.\mvnw.cmd spring-boot:run
```

Buka http://localhost:8080 di browser. Jika port `8080` sedang dipakai oleh program lain, jalankan pada port alternatif (misalnya `18080`):

```powershell
.\mvnw.cmd '-Dspring-boot.run.arguments=--server.port=18080' spring-boot:run
```

Lalu buka http://localhost:18080.

---

## Penyimpanan Data & Pengujian Otomatis

- **Database Lokal:** Saat aplikasi mulai, `MovieCatalogSeeder` secara idempoten mengisi 35 film kurasi awal ke berkas `data/film-recommender.mv.db` (folder `data/` sudah diabaikan oleh `.gitignore`).
- **Menjalankan Seluruh Tes Otomatis (Tanpa Membutuhkan Koneksi Ollama):**
  ```powershell
  .\mvnw.cmd test
  ```
  Tes berjalan menggunakan database H2 *in-memory* (`create-drop`) dan *stub* terisolasi untuk memverifikasi seluruh 26 skenario aplikasi, validasi skema AI, persistensi Hibernate, serta *redirect* HTTP.

---

## Referensi Resmi
- [Spring AI 2.0 GA Announcement](https://spring.io/blog/2026/06/12/spring-ai-2-0-0-GA-available-now/)
- [Spring AI Reference — Ollama Chat & Structured Output](https://docs.spring.io/spring-ai/reference/api/chat/ollama-chat.html)
- [Hibernate ORM & Jakarta Persistence Documentation](https://hibernate.org/orm/documentation/)
