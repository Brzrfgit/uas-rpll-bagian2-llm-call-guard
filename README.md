# UAS ADSE / RPLL — Bagian 2 (Kelompok)

**Judul Paper:**  
*Enforcing Consistent LLM Call Reliability at the HTTP Boundary for Native Ollama and Enterprise Spring AI Applications*

**Penulis (Kelompok — Departemen Teknik Informatika, UIN Syarif Hidayatullah Jakarta):**
- **Bariza Rafi Leressae** (`bariza.rafi24@mhs.uinjkt.ac.id`)
- **Muhammad Hafidz Rizky Rahmawan** (`muhammadhafidz24@mhs.uinjkt.ac.id`)

**Referensi Wajib (Anchor Paper A):** Oleksandr Klymenko, *"Consistent LLM call handling across Java frameworks: A reference implementation and benchmark"*, `arXiv:2610.25480v1 [cs.LG]`, Oct. 2026.  
**Integrasi Proyek UAS Kelompok:** `AI Film Recommender` (Spring Boot 4.1.0, Spring AI 2.0.0, Native Ollama `/api/chat`, Hibernate ORM 7.4.1, H2, Jakarta EE 11).  
**Tujuan Pengumpulan / Share:** **`RizalBroer@uinjkt.ac.id`**

---

## Tautan Cepat Artefak Pengumpulan

- **Paper Microsoft Word (`.docx` — Utama):** [`IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.docx`](IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.docx)
- **Pratinjau PDF (Hasil Render Word):** [`IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.pdf`](IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.pdf)
- **Log Prompt & Alur Reproduksi:** [`prompts/PROMPTS_AND_WORKFLOW_LOG.md`](prompts/PROMPTS_AND_WORKFLOW_LOG.md)
- **Panduan Pengumpulan Lengkap:** [`README_PENGUMPULAN.md`](README_PENGUMPULAN.md)
- **Source Code Java (`Spring AI + Guard + AI Film Recommender`):** [`film-recommender-llm-guard/`](film-recommender-llm-guard/)
- **Dataset Hasil Eksperimen (CSV & JSON):** [`results/`](results/)
- **Grafik Paper IEEE (300 DPI PNG):** [`figures/`](figures/)
- **Skrip Python (Grafik, Builder `.docx`, Audit Halaman):** [`scripts/`](scripts/)

---

## Checklist Ketentuan Tugas Bagian 2

| Kriteria | Bukti Implementasi Terverifikasi | Status |
|---|---|---|
| **Anchor Paper Wajib (Paper A–E)** | Replikasi & adaptasi **Paper A** (`arXiv:2610.25480v1`) dari OpenAI SSE ke protokol **Native Ollama `/api/chat` (HTTP JSON + NDJSON)** | Terpenuhi |
| **Keterkaitan Proyek UAS Kelompok** | Terintegrasi pada **`AI Film Recommender`** (*Curated Catalog Mode* & *AI Global Discovery Mode*) via HTTP boundary tanpa mengubah service/entity JPA | Terpenuhi |
| **Format & Batas Halaman IEEE** | Format 2-kolom IEEE Conference `.docx` — **4 halaman penuh** (`<= 6` halaman terverifikasi Word COM) | Terpenuhi |
| **Batas Maksimal Teori 15%** | Audit skrip: **173 kata teori / 2.079 total kata = 8,32%** (**91,68%** tulisan sendiri: metodologi, implementasi, hasil, pembahasan) | Terpenuhi |
| **Kelengkapan Code, Prompt, & Data** | Seluruh source code, benchmark fault-injection, dataset CSV/JSON, grafik, skrip, dan log prompt tersimpan di repositori ini | Terpenuhi |

---

## Arsitektur & Ringkasan Hasil Eksperimen (A–D)

Guard HTTP-boundary menyatukan perilaku `Spring AI 2.0.0` (`RestClient` & `WebClient`) dan klien `java.net.http` tanpa framework dengan mengintersep tepat di batas HTTP dan memverifikasi payload JSON maupun terminasi frame NDJSON `"done":true`.

![Architecture Diagram](figures/fig1_architecture.png)

| Eksperimen | Skenario / Cakupan | Temuan Utama | Dataset |
|---|---|---|---|
| **Exp A — Kepatuhan Kontrak 6 Klausa (`C1–C6`)** | 15 skenario (`S01–S15`, sync + stream = 26 sel, 110 applicable checks) | `Spring AI Defaults`: **68/110 (61,82%)**; `Explicit`: **75/110 (68,18%)**; **`Spring AI + Guard`** & **`Plain JDK + Guard`**: identik **109/110 (99,09%)** (**100%** pada `S15` dengan `tau_1 = 8 s`) | [`contract_summary.csv`](results/contract_summary.csv), [`contract_matrix.csv`](results/contract_matrix.csv), [`s15_sensitivity.csv`](results/s15_sensitivity.csv) |
| **Exp B — Ketahanan E2E `AI Film Recommender`** | 9 skenario x 2 workflow (`Curated Catalog` & `AI Global Discovery`, 18 run/varian) | *Recoverable fault success* naik **75,0% -> 100,0%** (`6/8` -> `8/8`); *typed* `FailureKind` telemetry naik **0% -> 100%** (`0/10` -> `10/10`); **10/10** nol baris Hibernate kotor saat gagal | [`app_e2e_resilience.csv`](results/app_e2e_resilience.csv) |
| **Exp C — Validasi Live Ollama (`llama3.2:1b`)** | 300 benchmark call (6 varian x 50) + 10 prompt live `AI Film Recommender` | **300/300** call sukses dengan **0 false rejections** (median **72,9–77,4 ms**); **10/10** prompt aplikasi sukses (**1,24–8,65 s**) | [`real_ollama_results.csv`](results/real_ollama_results.csv), [`real_ollama_app_prompts.csv`](results/real_ollama_app_prompts.csv) |
| **Exp D — Overhead Protokol Guard** | 1.000 call/varian terhadap provider lokal scripted | `java.net.http sync`: **+28,5 us** median; `Spring AI sync`: **-520,3 us** median; Streaming NDJSON: **+655,1 s.d. +747,0 us** (**< 1%** latensi `llama3.2:1b`) | [`overhead_results.csv`](results/overhead_results.csv) |

![Six-Clause Contract Compliance](figures/fig2_contract_compliance.png)

---

## Reproduksi Cepat (Windows PowerShell)

**Prasyarat:** OpenJDK 17+, Python 3 (`python-docx`, `matplotlib`, `numpy`, `pandas`, `pillow`, `pywin32`), serta Ollama lokal dengan model `llama3.2:1b` (khusus Experiment C).

```powershell
# 1. Jalankan unit tests aplikasi + guard contract (31 unit test lulus, 2 benchmark skipped default)
cd film-recommender-llm-guard
.\mvnw.cmd test

# 2. Jalankan seluruh 4 eksperimen empiris (Experiments A-D)
.\mvnw.cmd test -Dtest=ReliabilityBenchmarkRunnerTest#runAllFourEmpiricalExperiments "-Dbenchmark.run=true"

# 3. Bangun ulang grafik IEEE & file Microsoft Word (.docx)
cd ..
python scripts/generate_figures.py
python scripts/build_ieee_paper.py
python scripts/verify_docx_pages.py
tambahan:


```
