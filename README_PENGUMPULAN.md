# Paket Pengumpulan UAS ADSE / RPLL — Bagian 2 (Kelompok)

**Judul Paper:**  
*Enforcing Consistent LLM Call Reliability at the HTTP Boundary for Native Ollama and Enterprise Spring AI Applications*

**Penulis (Kelompok):**
1. **Bariza Rafi Leressae** (`bariza.rafi24@mhs.uinjkt.ac.id`) — Departemen Teknik Informatika, UIN Syarif Hidayatullah Jakarta
2. **Muhammad Hafidz Rizky Rahmawan** (`muhammadhafidz24@mhs.uinjkt.ac.id`) — Departemen Teknik Informatika, UIN Syarif Hidayatullah Jakarta

**Tujuan Pengiriman / Share:** **`RizalBroer@uinjkt.ac.id`**

---

## 1. Checklist Kesesuaian Ketentuan Tugas Bagian 2

| Syarat Soal | Implementasi & Bukti Terverifikasi | Status |
|---|---|---|
| **Referensi Wajib / Anchor Paper (A–E)** | **Paper A:** Oleksandr Klymenko, *"Consistent LLM call handling across Java frameworks: A reference implementation and benchmark"* (`arXiv:2610.25480v1`, Oct 2026) | Terpenuhi |
| **Eksperimen Serupa & Semaksimal Mungkin** | Replikasi + perluasan kontrak 6 klausa (`C1–C6`) ke protokol Native Ollama `/api/chat` (HTTP JSON + NDJSON), benchmark 15 skenario (`S01–S15`) + sensitivitas `S15` + 300 call live `llama3.2:1b` + benchmark overhead `1.000` call/varian | Terpenuhi |
| **Keterkaitan dengan Proyek UAS Kelompok** | Terintegrasi penuh ke aplikasi kelompok **`AI Film Recommender`** (Spring Boot 4.1.0, Spring AI 2.0.0, Hibernate ORM 7.4.1, H2) pada mode *Curated Catalog* & *AI Global Discovery* (18 run E2E + 10 prompt live) | Terpenuhi |
| **Format IEEE Conference (.docx)** | `IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.docx` (2-kolom IEEE Letter + pratinjau `.pdf` hasil ekspor Microsoft Word) | Terpenuhi |
| **Maksimal 6 Halaman** | **4 halaman penuh** (`WORD_PAGES=4 \| PDF_PAGES=4`, seimbang tanpa sisa halaman kosong) | Terpenuhi |
| **Konten Teori Maksimal 15%** | Audit skrip otomatis: **173 kata teori / 2.079 total kata = 8,32%** (**91,68%** tulisan metodologi, eksperimen, hasil, & pembahasan sendiri) | Terpenuhi |
| **Share Kode, Prompt, Data, & Tulisan** | Seluruh source code, hasil CSV/JSON, grafik 300 DPI, skrip Python, log prompt, dan paper dikemas rapi di folder `Tugas_Bagian_2_Kelompok/` | Terpenuhi |

---

## 2. Struktur Folder Deliverable (`Tugas_Bagian_2_Kelompok/`)

> **Catatan:** Repositori proyek UAS asli kelompok di folder `PROJECT UAS  SPRING AI - Berkelompok/Project-UAS-RPLLanjut` tidak dimodifikasi sama sekali. Seluruh eksperimen berada di folder terpisah ini.

```text
Tugas_Bagian_2_Kelompok/
├── IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.docx   <-- FILE UTAMA PAPER (Microsoft Word, 4 hlm IEEE)
├── IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.pdf    <-- Pratinjau render langsung dari Microsoft Word
├── README_PENGUMPULAN.md                                          <-- Panduan ini
├── film-recommender-llm-guard/                                    <-- Source code Java (Spring AI 2.0.0 + Guard + AI Film Recommender + Tests)
│   ├── src/main/java/com/awannada/filmrecommender/guard/          <-- Inti & adaptor HTTP-boundary guard (15 file Java)
│   ├── src/test/java/com/awannada/filmrecommender/benchmark/      <-- ScriptedOllamaProvider & ReliabilityBenchmarkRunnerTest (Exp A–D)
│   └── src/test/java/com/awannada/filmrecommender/guard/          <-- GuardCoreUnitTests (5 unit test kontrak)
├── results/                                                       <-- Seluruh dataset CSV & JSON hasil eksperimen nyata
│   ├── contract_summary.csv                                       <-- Ringkasan kepatuhan 110 clause-cells (Exp A)
│   ├── contract_matrix.csv                                        <-- Matriks lengkap 26 sel x 4 konfigurasi (Exp A)
│   ├── s15_sensitivity.csv                                        <-- Sensitivitas S15 pada tau_1 = 8 s (100% kepatuhan)
│   ├── app_e2e_resilience.csv                                     <-- Uji E2E AI Film Recommender (18 run/varian, Exp B)
│   ├── real_ollama_results.csv                                    <-- 300 call live ke Ollama llama3.2:1b (Exp C)
│   ├── real_ollama_app_prompts.csv                                <-- 10 prompt live AI Film Recommender (Exp C)
│   ├── overhead_results.csv                                       <-- Benchmark microsecond overhead 1.000 call (Exp D)
│   └── environment_info.json                                      <-- Spesifikasi OS, JDK, versi Spring/Ollama, & LOC
├── figures/                                                       <-- 4 gambar grafik IEEE 300 DPI (.png)
│   ├── fig1_architecture.png
│   ├── fig2_contract_compliance.png
│   ├── fig3_bounded_failure_and_retry_after.png
│   └── fig4_e2e_and_overhead.png
├── scripts/                                                       <-- Skrip Python pembuatan grafik & builder .docx + audit Word
│   ├── generate_figures.py
│   ├── build_ieee_paper.py
│   └── verify_docx_pages.py
└── prompts/                                                       <-- Dokumentasi prompt sistem, prompt uji, & perintah reproduksi
    └── PROMPTS_AND_WORKFLOW_LOG.md
```

---

## 3. Ringkasan Hasil Eksperimen Utama

1. **Eksperimen A — Kepatuhan Kontrak 6 Klausa (`S01–S15`, 110 applicable clause-cells):**
   - `Spring AI Defaults`: **68/110 (61,82%)** — gagal pada HTTP 429 (`0/4` di `C2`), tidak ada retry di streaming, menerima payload kosong/terpotong sebagai sukses (`S10`, `S11`), serta melebihi watchdog `16 s` di `S03`/`S14` sync.
   - `Spring AI Explicit`: **75/110 (68,18%)** — masih gagal `0/4` di `C2` (`Retry-After`) dan tidak meretry streaming.
   - `Spring AI + Guard`: **109/110 (99,09%)** (**100%** jika `tau_1 = 8 s` pada `S15`). Identik 100% dengan **`Plain JDK + Guard`: 109/110 (99,09%)**, menghormati `Retry-After: 2 s` dengan median jeda terukur **2.004 ms** serta membatasi hang `S14` pada **10,28 s (sync)** dan **10,34 s (stream)**.
2. **Eksperimen B — Ketahanan End-to-End `AI Film Recommender` (18 run/varian):**
   - Keberhasilan pada fault recoverable (`S01, S02, S04, S08`) naik dari **6/8 (75,0%)** menjadi **8/8 (100,0%)**.
   - Pelacakan tipe kegagalan (`FailureKind` di Micrometer) naik dari **0/10 (0,0%)** menjadi **10/10 (100,0%)**, dengan **10/10 (100%)** nol baris Hibernate kotor saat gagal.
3. **Eksperimen C — Validasi Live Ollama Lokal (`llama3.2:1b`):**
   - **300/300** benchmark call lulus di seluruh 6 kombinasi klien/mode dengan **0 false rejections** (median **72,9–77,4 ms**).
   - **10/10** prompt live `AI Film Recommender` berjalan bersih (`1,24–8,65 s`, penolakan katalog `NO_RESULTS` tetap terjaga tanpa error palsu).
4. **Eksperimen D — Overhead Protokol (1.000 call/varian):**
   - `java.net.http sync`: **+28,5 us** median (`+84,9 us` P95).
   - `Spring AI sync`: **-520,3 us** median (lebih cepat karena `BodyHandlers.ofByteArray()` menghindari pipe stream salinan `JdkClientHttpRequestFactory`).
   - Streaming (`NDJSON framing`): **+655,1 us** s.d. **+747,0 us** median (**< 1%** dari latensi inferensi `llama3.2:1b`).

---

## 4. Cara Reproduksi Cepat

1. Pastikan **OpenJDK 17+** dan **Python 3** tersedia (`$env:JAVA_HOME = "C:\Users\Bar\.jdks\openjdk-27.0.1.0.3"`).
2. Jalankan test suite Maven unit di folder `film-recommender-llm-guard/`:
   `.\mvnw.cmd test`
3. Untuk menjalankan ulang seluruh 4 benchmark empiris (pastikan `ollama` aktif dengan model `llama3.2:1b`):
   `.\mvnw.cmd test -Dtest=ReliabilityBenchmarkRunnerTest#runAllFourEmpiricalExperiments "-Dbenchmark.run=true"`
4. Untuk membuat ulang grafik & file Word IEEE dari CSV di `results/`:
   `python scripts/generate_figures.py` lalu `python scripts/build_ieee_paper.py` dan `python scripts/verify_docx_pages.py`.

---

## 5. Cara Share ke Dosen (`RizalBroer@uinjkt.ac.id`)

1. **Paper Microsoft Word:** Upload / lampirkan `IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.docx` (bisa juga sertakan versi `.pdf`-nya sebagai pratinjau).
2. **Code, Dataset, Grafik, & Prompt:** Kompres (ZIP) folder `Tugas_Bagian_2_Kelompok/` (atau push ke GitHub/upload ke Google Drive tanpa folder `film-recommender-llm-guard/target/` agar ukurannya ringan) dan berikan akses **Editor/Viewer** atau **Invite Share** ke alamat email **`RizalBroer@uinjkt.ac.id`**.
3. Pastikan email pengantar mencantumkan nama & email kedua anggota kelompok serta keterangan bahwa referensi utama adalah **Paper A (`arXiv:2610.25480v1`)** yang direplikasi ke proyek UAS **`AI Film Recommender`**.
