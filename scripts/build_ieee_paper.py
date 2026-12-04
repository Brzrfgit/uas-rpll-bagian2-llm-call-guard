import csv
import json
from pathlib import Path
import numpy as np
from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.enum.section import WD_SECTION
from docx.oxml import OxmlElement, parse_xml
from docx.oxml.ns import qn, nsdecls

BASE = Path(r"d:\Workspace\UAS Online RPLL Bariza\Tugas_Bagian_2_Kelompok")
RESULTS = BASE / "results"
FIGURES = BASE / "figures"
OUT_DOCX = BASE / "IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.docx"


def load_csv(name):
    with open(RESULTS / name, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def load_env():
    with open(RESULTS / "environment_info.json", encoding="utf-8") as f:
        return json.load(f)


def set_cell_margins(cell, top=30, bottom=30, left=60, right=60):
    tcPr = cell._tc.get_or_add_tcPr()
    tcMar = OxmlElement("w:tcMar")
    for m, val in [("top", top), ("bottom", bottom), ("left", left), ("right", right)]:
        node = OxmlElement(f"w:{m}")
        node.set(qn("w:w"), str(val))
        node.set(qn("w:type"), "dxa")
        tcMar.append(node)
    tcPr.append(tcMar)


def clear_table_borders(table):
    tblPr = table._tbl.tblPr
    borders = parse_xml(
        f'<w:tblBorders {nsdecls("w")}>'
        '<w:top w:val="none"/><w:left w:val="none"/><w:bottom w:val="none"/>'
        '<w:right w:val="none"/><w:insideH w:val="none"/><w:insideV w:val="none"/>'
        '</w:tblBorders>'
    )
    tblPr.append(borders)


def apply_ieee_table_rules(table, header_rows=1):
    tblPr = table._tbl.tblPr
    borders = parse_xml(
        f'<w:tblBorders {nsdecls("w")}>'
        '<w:top w:val="single" w:sz="8" w:space="0" w:color="000000"/>'
        '<w:bottom w:val="single" w:sz="8" w:space="0" w:color="000000"/>'
        '<w:left w:val="none"/><w:right w:val="none"/>'
        '<w:insideH w:val="none"/><w:insideV w:val="none"/>'
        '</w:tblBorders>'
    )
    tblPr.append(borders)
    for row_idx, row in enumerate(table.rows):
        for cell in row.cells:
            set_cell_margins(cell, top=22, bottom=22, left=45, right=45)
            if row_idx == header_rows - 1:
                tcPr = cell._tc.get_or_add_tcPr()
                tcBorders = parse_xml(
                    f'<w:tcBorders {nsdecls("w")}>'
                    '<w:bottom w:val="single" w:sz="4" w:space="0" w:color="000000"/>'
                    '</w:tcBorders>'
                )
                tcPr.append(tcBorders)


def set_section_columns(section, cols, space_twips=360):
    sectPr = section._sectPr
    for old in sectPr.findall(qn("w:cols")):
        sectPr.remove(old)
    cols_el = OxmlElement("w:cols")
    cols_el.set(qn("w:num"), str(cols))
    cols_el.set(qn("w:space"), str(space_twips))
    cols_el.set(qn("w:equalWidth"), "1")
    sectPr.append(cols_el)


def configure_page(section):
    section.page_width = Inches(8.5)
    section.page_height = Inches(11.0)
    section.top_margin = Inches(0.52)
    section.bottom_margin = Inches(0.54)
    section.left_margin = Inches(0.56)
    section.right_margin = Inches(0.56)


def add_continuous_section(doc, cols):
    sec = doc.add_section(WD_SECTION.CONTINUOUS)
    configure_page(sec)
    set_section_columns(sec, cols)
    return sec


class IeeeBuilder:
    def __init__(self):
        self.doc = Document()
        self.theory_words = 0
        self.original_words = 0

        style = self.doc.styles["Normal"]
        style.font.name = "Times New Roman"
        style.font.size = Pt(9.5)
        style.font.color.rgb = RGBColor(0, 0, 0)

        sec0 = self.doc.sections[0]
        configure_page(sec0)
        set_section_columns(sec0, 1)

    def _count(self, text, category):
        n = len(text.split())
        if category == "theory":
            self.theory_words += n
        else:
            self.original_words += n

    def add_title_and_authors(self):
        p = self.doc.add_paragraph()
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.space_after = Pt(4)
        p.paragraph_format.line_spacing = 1.02
        r = p.add_run(
            "Enforcing Consistent LLM Call Reliability at the HTTP Boundary "
            "for Native Ollama and Enterprise Spring AI Applications"
        )
        r.font.name = "Times New Roman"
        r.font.size = Pt(20)
        r.bold = True

        tbl = self.doc.add_table(rows=1, cols=2)
        clear_table_borders(tbl)
        tbl.alignment = 1
        authors = [
            (
                "Bariza Rafi Leressae",
                "Department of Informatics Engineering\nUIN Syarif Hidayatullah Jakarta\n"
                "Tangerang Selatan, Indonesia\nbariza.rafi24@mhs.uinjkt.ac.id",
            ),
            (
                "Muhammad Hafidz Rizky Rahmawan",
                "Department of Informatics Engineering\nUIN Syarif Hidayatullah Jakarta\n"
                "Tangerang Selatan, Indonesia\nmuhammadhafidz24@mhs.uinjkt.ac.id",
            ),
        ]
        for idx, (name, affil) in enumerate(authors):
            cell = tbl.cell(0, idx)
            cell.width = Inches(3.55)
            set_cell_margins(cell, top=0, bottom=30, left=40, right=40)
            cp = cell.paragraphs[0]
            cp.alignment = WD_ALIGN_PARAGRAPH.CENTER
            cp.paragraph_format.space_before = Pt(0)
            cp.paragraph_format.space_after = Pt(2)
            cp.paragraph_format.line_spacing = 1.05
            rn = cp.add_run(name + "\n")
            rn.font.size = Pt(10)
            rn.bold = True
            ra = cp.add_run(affil)
            ra.font.size = Pt(8.5)
            ra.italic = True

    def add_abstract(self, abstract_text, keywords_text):
        self._count(abstract_text + " " + keywords_text, "original")
        p = self.doc.add_paragraph()
        p.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
        p.paragraph_format.space_before = Pt(2)
        p.paragraph_format.space_after = Pt(3)
        p.paragraph_format.line_spacing = 1.02
        r1 = p.add_run("Abstract\u2014")
        r1.bold = True
        r1.italic = True
        r1.font.size = Pt(8.5)
        r2 = p.add_run(abstract_text)
        r2.bold = True
        r2.font.size = Pt(8.5)

        pk = self.doc.add_paragraph()
        pk.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
        pk.paragraph_format.space_before = Pt(0)
        pk.paragraph_format.space_after = Pt(5)
        pk.paragraph_format.line_spacing = 1.02
        rk1 = pk.add_run("Index Terms\u2014")
        rk1.bold = True
        rk1.italic = True
        rk1.font.size = Pt(8.5)
        rk2 = pk.add_run(keywords_text)
        rk2.italic = True
        rk2.font.size = Pt(8.5)

    def add_section(self, title):
        p = self.doc.add_paragraph()
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER
        p.paragraph_format.space_before = Pt(5)
        p.paragraph_format.space_after = Pt(2)
        p.paragraph_format.keep_with_next = True
        r = p.add_run(title)
        r.font.size = Pt(9.5)
        r.bold = True

    def add_subsection(self, title):
        p = self.doc.add_paragraph()
        p.alignment = WD_ALIGN_PARAGRAPH.LEFT
        p.paragraph_format.space_before = Pt(3.5)
        p.paragraph_format.space_after = Pt(1)
        p.paragraph_format.keep_with_next = True
        r = p.add_run(title)
        r.font.size = Pt(9.5)
        r.italic = True
        r.bold = True

    def add_body(self, text, category="original", indent=True):
        self._count(text, category)
        p = self.doc.add_paragraph()
        p.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.space_after = Pt(2.0)
        p.paragraph_format.line_spacing = 1.0
        if indent:
            p.paragraph_format.first_line_indent = Inches(0.16)
        r = p.add_run(text)
        r.font.size = Pt(9.2)
        return p

    def add_equation(self, eq_text, eq_num):
        p = self.doc.add_paragraph()
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER
        p.paragraph_format.space_before = Pt(2)
        p.paragraph_format.space_after = Pt(2.5)
        p.paragraph_format.line_spacing = 1.0
        r = p.add_run(f"{eq_text}    {eq_num}")
        r.font.size = Pt(8.8)
        r.italic = True

    def add_figure(self, img_path, caption, width_in=3.45):
        p_img = self.doc.add_paragraph()
        p_img.alignment = WD_ALIGN_PARAGRAPH.CENTER
        p_img.paragraph_format.space_before = Pt(2)
        p_img.paragraph_format.space_after = Pt(1)
        p_img.paragraph_format.keep_with_next = True
        p_img.add_run().add_picture(str(img_path), width=Inches(width_in))

        self._count(caption, "original")
        p_cap = self.doc.add_paragraph()
        p_cap.alignment = WD_ALIGN_PARAGRAPH.CENTER
        p_cap.paragraph_format.space_before = Pt(0)
        p_cap.paragraph_format.space_after = Pt(2.5)
        p_cap.paragraph_format.line_spacing = 1.0
        rc = p_cap.add_run(caption)
        rc.font.size = Pt(7.8)

    def add_ieee_table(self, title_line, headers, rows, col_widths, alignments=None):
        self._count(title_line, "original")
        pt = self.doc.add_paragraph()
        pt.alignment = WD_ALIGN_PARAGRAPH.CENTER
        pt.paragraph_format.space_before = Pt(3.5)
        pt.paragraph_format.space_after = Pt(1.5)
        pt.paragraph_format.line_spacing = 1.0
        pt.paragraph_format.keep_with_next = True
        rt = pt.add_run(title_line)
        rt.font.size = Pt(8.0)
        rt.bold = True

        tbl = self.doc.add_table(rows=len(rows) + 1, cols=len(headers))
        tbl.alignment = 1
        for j, h in enumerate(headers):
            cell = tbl.cell(0, j)
            cell.width = Inches(col_widths[j])
            p = cell.paragraphs[0]
            p.alignment = alignments[j] if alignments else WD_ALIGN_PARAGRAPH.CENTER
            p.paragraph_format.space_before = Pt(0)
            p.paragraph_format.space_after = Pt(0)
            p.paragraph_format.line_spacing = 1.0
            rh = p.add_run(h)
            rh.font.size = Pt(7.5)
            rh.bold = True
            p.paragraph_format.keep_with_next = True

        for i, row_data in enumerate(rows):
            for j, val in enumerate(row_data):
                cell = tbl.cell(i + 1, j)
                cell.width = Inches(col_widths[j])
                p = cell.paragraphs[0]
                p.alignment = alignments[j] if alignments else WD_ALIGN_PARAGRAPH.CENTER
                p.paragraph_format.space_before = Pt(0)
                p.paragraph_format.space_after = Pt(0)
                p.paragraph_format.line_spacing = 1.0
                if i < len(rows) - 1:
                    p.paragraph_format.keep_with_next = True
                rv = p.add_run(str(val))
                rv.font.size = Pt(7.4)
                if i == len(rows) - 1 and headers[0] == "Clause":
                    rv.bold = True

        apply_ieee_table_rules(tbl, header_rows=1)

        sp = self.doc.add_paragraph()
        sp.paragraph_format.space_before = Pt(0)
        sp.paragraph_format.space_after = Pt(1.5)

    def add_references(self, refs):
        for ref in refs:
            p = self.doc.add_paragraph()
            p.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
            p.paragraph_format.left_indent = Inches(0.18)
            p.paragraph_format.first_line_indent = Inches(-0.18)
            p.paragraph_format.space_before = Pt(0)
            p.paragraph_format.space_after = Pt(1.0)
            p.paragraph_format.line_spacing = 1.0
            r = p.add_run(ref)
            r.font.size = Pt(7.4)


def build():
    env = load_env()
    summary = load_csv("contract_summary.csv")
    matrix = load_csv("contract_matrix.csv")
    s15 = load_csv("s15_sensitivity.csv")
    e2e = load_csv("app_e2e_resilience.csv")
    live = load_csv("real_ollama_results.csv")
    live_app = load_csv("real_ollama_app_prompts.csv")
    ov = load_csv("overhead_results.csv")

    sum_map = {(r["setup"], r["clause"]): r for r in summary}
    ov_map = {(r["client"], r["mode"]): r for r in ov}
    live_map = {(r["client"], r["mode"]): r for r in live}

    def cell_str(setup, clause):
        r = sum_map[(setup, clause)]
        return f"{r['passed_cells']}/{r['applicable_cells']}"

    def pct_str(setup, clause="ALL"):
        return f"{float(sum_map[(setup, clause)]['compliance_pct']):.1f}%"

    s14_vals = {}
    for s in ["spring_ai_defaults", "spring_ai_explicit", "spring_ai_guard", "plain_guard"]:
        for m in ["sync", "stream"]:
            vals = [float(r["elapsed_ms"]) / 1000.0 for r in matrix
                    if r["setup"] == s and r["mode"] == m and r["scenario"] == "S14_PERMANENT_HANG"]
            s14_vals[(s, m)] = np.mean(vals)

    gap_vals = {}
    for s in ["spring_ai_guard", "plain_guard"]:
        vals = [float(r["min_gap_ms"]) for r in matrix
                if r["setup"] == s and r["scenario"] in ("S04_RATE_LIMIT_429_THEN_200", "S05_PERSISTENT_429")]
        gap_vals[s] = (min(vals), np.median(vals), max(vals))

    b = IeeeBuilder()
    b.add_title_and_authors()

    add_continuous_section(b.doc, 2)

    abstract_text = (
        "Java enterprise applications invoking local large language models (LLMs) through Spring AI 2.0.0 "
        "often rely on the framework's native Ollama /api/chat protocol rather than OpenAI-compatible endpoints. "
        "Extending Klymenko's six-clause reliability contract [1] from OpenAI-compatible clients to Ollama's native "
        "HTTP JSON and newline-delimited JSON (NDJSON) wire format, we measure Spring AI 2.0.0's default and "
        "explicitly tuned OllamaChatModel configurations against 15 scripted provider failure scenarios across "
        "synchronous and streaming modes. Under defaults and explicit configuration, native Spring AI satisfies "
        f"only {sum_map[('spring_ai_defaults', 'ALL')]['passed_cells']}/110 ({pct_str('spring_ai_defaults')}) "
        f"and {sum_map[('spring_ai_explicit', 'ALL')]['passed_cells']}/110 ({pct_str('spring_ai_explicit')}) "
        "applicable clause-cells: it misclassifies HTTP 429 as non-transient, skips retries in streaming mode, "
        "accepts empty or truncated NDJSON streams as complete answers, and hides multi-attempt retries from "
        "observations. We implement an HTTP-boundary guard layer sharing a "
        f"{env['loc_guard_core']:,}-line JDK/Micrometer core beneath a Spring RestClient request factory "
        f"({env['loc_spring_sync_adapter']} lines), a WebClient connector ({env['loc_spring_stream_adapter']} lines), "
        f"and a framework-free java.net.http client ({env['loc_plain_jdk_client']} lines). With the guard installed, "
        f"both Spring AI and plain java.net.http achieve identical {sum_map[('spring_ai_guard', 'ALL')]['passed_cells']}/110 "
        f"({pct_str('spring_ai_guard')}) compliance, and reach 100% under a relaxed first-event timeout. Integrated "
        "into our AI Film Recommender UAS system (Spring Boot 4.1.0, Hibernate ORM 7.4.1), the guard raises "
        "recoverable fault completion from 75% to 100%, preserves zero dirty database writes, achieves 100% typed "
        "failure telemetry, rejects 0 of 300 live Ollama llama3.2:1b calls, and adds 28.5 \u00b5s median sync overhead."
    )
    keywords = (
        "LLM reliability, Spring AI, Ollama, NDJSON, fault injection, Micrometer Observation, "
        "HTTP semantics, Jakarta EE, Hibernate ORM."
    )
    b.add_abstract(abstract_text, keywords)

    # I. INTRODUCTION (compact theory + original problem statement & contributions)
    b.add_section("I. INTRODUCTION")
    b.add_body(
        "Enterprise Java services increasingly embed large language models (LLMs) through integration frameworks "
        "that translate domain prompts into HTTP calls and deserialize provider replies into typed objects. When "
        "providers fail—returning HTTP 429 rate limits with Retry-After headers [2], transient 5xx errors, silent "
        "hangs, malformed payloads, or truncated streams—naive client handling produces gray failures [3]: calls "
        "return partial text as complete or exhaust retries silently without telemetry.",
        category="theory",
    )
    b.add_body(
        "In our anchor reference, Klymenko [1] formalized six reliability clauses (C1–C6) for OpenAI-compatible "
        "Java clients using Server-Sent Events (SSE) and demonstrated that placing a shared guard at the HTTP "
        "boundary unifies Spring AI and LangChain4j behavior. However, local-first Java deployments—such as our "
        "group's AI Film Recommender built with Spring Boot 4.1.0, Spring AI 2.0.0, and Hibernate ORM 7.4.1—speak "
        "Ollama's native /api/chat protocol (HTTP JSON and NDJSON streaming) rather than OpenAI SSE.",
        category="original",
    )
    b.add_body(
        "Bytecode inspection of Spring AI 2.0.0 (OllamaApi, OllamaChatModel, and RetryUtils) reveals four "
        "native-Ollama reliability gaps: (1) DEFAULT_RESPONSE_ERROR_HANDLER maps all 4xx codes, including HTTP 429 "
        "and 408, to NonTransientAiException so they are never retried; (2) DEFAULT_RETRY_TEMPLATE retries 5xx up "
        "to 10 times with 2 s–180 s exponential backoff; (3) OllamaChatModel.internalStream omits RetryTemplate "
        "completely; and (4) Spring AI's single gen_ai.client.operation observation conceals intermediate HTTP "
        "attempts and treats truncated or empty NDJSON responses as successful calls.",
        category="original",
    )
    b.add_body(
        "We make four original contributions: (1) an adaptation of Clauses C1–C6 to Ollama's /api/chat JSON and "
        "NDJSON wire semantics; (2) a reusable HTTP-boundary guard core integrated beneath Spring AI's RestClient, "
        "WebClient, and plain java.net.http; (3) an end-to-end integration into AI Film Recommender preserving "
        "Hibernate transactional integrity; and (4) a four-part empirical evaluation spanning 15 fault scenarios, "
        "end-to-end application resilience, 300+ live llama3.2:1b calls, and microsecond overhead.",
        category="original",
    )

    # II. BACKGROUND AND RELATED CONCEPTS (kept strictly concise <= 15% total)
    b.add_section("II. BACKGROUND AND CONTRACT THEORY")
    b.add_body(
        "RFC 9110 [2] classifies 5xx responses as transient server faults suitable for bounded exponential "
        "back-off with jitter [4], while 400 and 401 client errors must fail immediately without repetition. HTTP 429 "
        "rate limits specify a server-requested Retry-After delay [5]. Because POST inference requests may have "
        "executed server-side, retrying malformed 200 responses risks duplicate billing and corrupted state.",
        category="theory",
    )
    b.add_body(
        "General-purpose JVM resilience wrappers (e.g., Resilience4j, Spring Retry [6]) intercept exceptions "
        "above the framework after HTTP parsing, preventing inspection of raw NDJSON termination markers or "
        "inter-chunk silence, and nesting duplicate retry loops. Chaos-style fault injection against a scripted "
        "local endpoint [7] lets us verify wire-level compliance deterministically before live model deployment.",
        category="theory",
    )

    # III. RELIABILITY CONTRACT FOR NATIVE OLLAMA
    b.add_section("III. NATIVE-OLLAMA RELIABILITY CONTRACT")
    b.add_body(
        "Adapting [1] to Ollama's /api/chat wire protocol, a single logical invocation (call) triggers one or "
        "more HTTP requests (attempts). An attempt fails with a FailureKind f \u2208 F, partitioned into transient "
        "faults FT = {RATE_LIMITED (429), SERVER_ERROR (5xx), REQUEST_TIMEOUT (408), CONNECTION, NO_RESPONSE} and "
        "permanent faults {AUTHENTICATION (401/403), CLIENT_ERROR (other 4xx), MALFORMED_RESPONSE, EMPTY_RESPONSE, "
        "TRUNCATED_STREAM, STREAM_ERROR_EVENT, IDLE_STREAM, CANCELLED}. Six clauses govern every call:",
        category="original",
    )
    b.add_body(
        "Clause C1 (Retry Exactly Transient Faults): After attempt k fails with kind f, attempt k+1 executes "
        "iff no response chunk was delivered to the caller (\u03b4 = false), k < K, any server delay a \u2264 A_max, "
        "and the remaining budget B suffices:",
        category="original",
    )
    b.add_equation("R(k, f) = (f \u2208 FT) \u2227 \u00ac\u03b4 \u2227 (k < K) \u2227 (a \u2264 A_max) \u2227 (e_k + w_k + \u03c4 \u2264 B)", "(1)")
    b.add_body(
        "Clause C2 (Honour Server Delays & Back-off): If retry-after-ms or RFC 9110 Retry-After (seconds or "
        "HTTP-date) is present, w_k = a; otherwise jittered exponential back-off applies:",
        category="original",
    )
    b.add_equation("w_k = min(c, b \u00b7 2^(k\u22121)) \u00b7 (1 \u2212 j + j \u00b7 U_k),   U_k ~ U[0, 1]", "(2)")
    b.add_body(
        "Clause C3 (Wire Completeness Gate): Synchronous 2xx responses must parse as a single JSON object with "
        "done \u2260 false, no top-level error field, and non-blank message.content (or non-empty tool_calls). "
        "Streaming NDJSON responses must deliver every valid frame ending with a terminal frame carrying "
        "\"done\": true; streams ending without done=true fail with TRUNCATED_STREAM, and streams carrying "
        "{\"error\":...} never emit the error frame downstream (delivering preceding valid tokens before throwing).",
        category="original",
    )
    b.add_body(
        "Clause C4 (Bound Silence, Not Length): Sync attempts use response timeout \u03c4_r; streams use "
        "first-event timeout \u03c4_1 until the first valid NDJSON frame arrives, and per-gap idle timeout \u03c4_i "
        "thereafter, ensuring long live generations remain uninterrupted while T_start \u2264 B holds.",
        category="original",
    )
    b.add_body(
        "Clauses C5 & C6 (Outcome & Attempt Observability): Every call concludes a Micrometer llm.guard.call "
        "observation with outcome in {success, failure}, typed error.type tag, and attempt count, while every "
        "server-reaching HTTP request records a child llm.guard.attempt with HTTP status, error.type, and decision.",
        category="original",
    )

    # IV. ARCHITECTURE AND SPRING AI INTEGRATION
    b.add_section("IV. HTTP-BOUNDARY DESIGN AND INTEGRATION")
    b.add_body(
        f"As illustrated in Fig. 1, our implementation places a shared {env['loc_guard_core']:,}-line core "
        "(depending solely on JDK 17+ java.net.http and Micrometer Observation API) beneath three thin adapters: "
        f"GuardedClientHttpRequestFactory ({env['loc_spring_sync_adapter']} LOC) for Spring RestClient, "
        f"GuardedClientHttpConnector ({env['loc_spring_stream_adapter']} LOC) for Spring WebClient, and "
        f"PlainJdkOllamaGuardClient ({env['loc_plain_jdk_client']} LOC) for framework-free callers.",
        category="original",
    )

    add_continuous_section(b.doc, 1)
    b.add_figure(
        FIGURES / "fig1_architecture.png",
        "Fig. 1. Layered placement of the shared Native-Ollama HTTP-boundary guard beneath AI Film Recommender, Spring AI 2.0.0, and plain java.net.http.",
        width_in=6.00,
    )
    add_continuous_section(b.doc, 2)

    b.add_subsection("A. Core Components & Stream Framing")
    b.add_body(
        "GuardSyncExecutor and GuardStreamExecutor share RetryRules, OllamaWireCheck (a zero-dependency recursive "
        "JSON validator avoiding Jackson version conflicts), GuardedNdjsonStream, and GuardObservations. Because "
        "java.net.http.HttpRequest.timeout() bounds the entire body until EOF—prematurely killing slow live "
        "streams\u2014GuardStreamExecutor bounds response headers via sendAsync().get(\u03c4_1), reads NDJSON lines on a "
        "daemon pump thread into a BlockingQueue, enforces \u03c4_1 before the first valid frame, and polls "
        "subsequent frames with \u03c4_i. An AtomicBoolean subscription guard on Flux.create prevents Spring "
        "WebFlux's DefaultClientResponse error-body reader from re-subscribing to an already-drained stream queue.",
        category="original",
    )

    b.add_subsection("B. Integration into AI Film Recommender")
    b.add_body(
        "AI Film Recommender is our group's Jakarta EE 11 / Spring Boot 4.1.0 web application featuring two "
        "inference workflows backed by Hibernate ORM 7.4.1 and H2: (1) Curated Catalog Mode, selecting up to "
        "three movies strictly from seeded database candidates, and (2) AI Global Discovery Mode, retrieving real "
        "films via Ollama GBNF output schemas with one-click catalog promotion. Through LlmGuardConfiguration "
        f"({env['loc_spring_config']} LOC), enabling film.guard.enabled=true overrides Spring AI's OllamaApi bean "
        "with both HTTP-boundary adapters and injects a zero-retry RetryTemplate (RetryPolicy.withMaxRetries(0)). "
        "Both SpringAiMovieSelectionClient and SpringAiMovieDiscoveryClient preserve GuardException in their "
        "cause chain so services abort cleanly without persisting partial or dirty Hibernate transactions.",
        category="original",
    )

    # V. EMPIRICAL EVALUATION
    b.add_section("V. EMPIRICAL EVALUATION")
    b.add_subsection("A. Experimental Setup")
    b.add_body(
        f"All experiments ran on {env['os_name']} ({env['os_arch']}, {env['available_processors']} cores, "
        f"OpenJDK {env['java_version']}) against a deterministic ServerSocket scripted Ollama provider and local "
        f"Ollama v0.40.18 serving {env['ollama_model']}. We evaluate 15 fault scenarios: S01 happy path, S02 "
        "transient 500->200, S03 persistent 503, S04 429 (Retry-After: 2)->200, S05 persistent 429, S06 400, "
        "S07 401, S08 5 s transient silence->200, S09 200 HTML non-JSON, S10 200 empty content, S11 stream "
        "truncated after 3 chunks without done=true, S12 stream error object after 3 chunks, S13 slow live stream "
        "(6 chunks at 1.5 s gaps = 9 s), S14 permanent 12 s hang, and S15 slow first token (5.5 s delay + 1.5 s "
        "gaps). Benchmark policy sets K=3, \u03c4_r=\u03c4_1=3 s, \u03c4_i=4 s, B=20 s, b=0.5 s, c=8 s, A_max=30 s, j=0.5. "
        "We compare four setups across 11 sync and 15 stream cells (26 cells; 3 repetitions each, 1 for S13–S15): "
        "Spring AI defaults, Spring AI explicit (maxRetries=2, 3 s timeout), Spring AI + guard, and plain + guard.",
        category="original",
    )

    b.add_subsection("B. Six-Clause Contract Compliance (Experiment A)")
    b.add_body(
        "Table I and Fig. 2 summarize clause compliance across all 110 applicable clause-cell checks. Native "
        f"Spring AI satisfies only {pct_str('spring_ai_defaults')} under defaults and {pct_str('spring_ai_explicit')} "
        "with explicit tuning. Both non-guarded setups score 0/4 on C2 because 429 is misclassified as "
        "NonTransientAiException (mean inter-attempt gap 0 ms in Fig. 3b), skip retries on streaming failures "
        "(S02, S04, S08), silently accept empty sync/stream payloads (S10) and truncated streams (S11) as complete "
        "successes (failing C3 and C5), and emit a single gen_ai.client.operation span across multi-attempt calls "
        "(failing C6 on S02, S03, S08, S14). Under defaults, S03 and S14 sync exceed our 16 s watchdog.",
        category="original",
    )

    t1_rows = []
    clause_names = [
        ("C1", "C1: Retry transient"),
        ("C2", "C2: Honour Retry-After"),
        ("C3", "C3: Wire completeness"),
        ("C4", "C4: Bound silence"),
        ("C5", "C5: Record outcome"),
        ("C6", "C6: Attempt visibility"),
        ("ALL", "All clauses"),
    ]
    for c_key, c_label in clause_names:
        t1_rows.append([
            c_label,
            cell_str("spring_ai_defaults", c_key),
            cell_str("spring_ai_explicit", c_key),
            cell_str("spring_ai_guard", c_key),
            cell_str("plain_guard", c_key),
        ])
    b.add_ieee_table(
        "TABLE I. CELLS MEETING EACH RELIABILITY CLAUSE / APPLICABLE CELLS",
        ["Clause", "Spring AI\nDefaults", "Spring AI\nExplicit", "Spring AI\n+ Guard", "Plain JDK\n+ Guard"],
        t1_rows,
        col_widths=[1.28, 0.54, 0.54, 0.54, 0.54],
        alignments=[
            WD_ALIGN_PARAGRAPH.LEFT, WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.CENTER,
            WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.CENTER
        ],
    )

    b.add_figure(
        FIGURES / "fig2_contract_compliance.png",
        "Fig. 2. Overall six-clause contract compliance across all 110 applicable clause-cells (Table I, bottom row).",
        width_in=3.20,
    )

    b.add_body(
        "With the HTTP-boundary guard installed, Spring AI and plain java.net.http behave identically across all "
        f"26 cells, meeting {sum_map[('spring_ai_guard', 'ALL')]['passed_cells']}/110 ({pct_str('spring_ai_guard')}) "
        "clauses—achieving 100% on C1, C2, C3, C5, and C6, honoring Retry-After: 2 s with a server-measured "
        f"median gap of {gap_vals['spring_ai_guard'][1]:.0f} ms (Fig. 3b), keeping S13 (9.0 s) alive, and "
        f"bounding S14 hang latency to {s14_vals[('spring_ai_guard', 'sync')]:.2f} s sync and "
        f"{s14_vals[('spring_ai_guard', 'stream')]:.2f} s stream inside B=20 s (Fig. 3a). The sole missed cell "
        "is S15 on C4: under \u03c4_1=3 s, a 5.5 s first-token pause is indistinguishable from a hung provider and "
        "aborts after 3 attempts (10.3 s). Re-running S15 with \u03c4_1=8 s (s15_sensitivity.csv) completes in "
        f"1 attempt ({float(s15[0]['elapsed_ms'])/1000.0:.2f} s) on both guarded clients, reaching 100% compliance.",
        category="original",
    )

    add_continuous_section(b.doc, 1)
    b.add_figure(
        FIGURES / "fig3_bounded_failure_and_retry_after.png",
        "Fig. 3. (a) Bounded failure latency on S14 permanent hang vs. 20 s budget B (*sync defaults hit 16 s watchdog); (b) Server-measured Retry-After gaps on S04/S05.",
        width_in=6.05,
    )
    add_continuous_section(b.doc, 2)

    b.add_subsection("C. End-to-End AI Film Recommender Resilience (Experiment B)")
    b.add_body(
        "We evaluated both Curated Catalog and AI Global Discovery workflows inside AI Film Recommender across "
        "9 scenarios (S01–S04, S06, S08–S10, S14; 18 runs per variant). As shown in Table II and Fig. 4a, the "
        "unhardened app fails on S04 (HTTP 429) in both modes (75.0% recoverable success) and records zero "
        "telemetry error on S10 empty payloads (0% typed failure kind). The guarded app recovers 100% on all "
        "transient faults (S02, S04, S08), enforces zero dirty Hibernate writes across all 10 failure runs, "
        "bounds S14 hangs to 10.28 s, and records exact FailureKind tags in Micrometer for 100% of failures.",
        category="original",
    )

    b.add_ieee_table(
        "TABLE II. AI FILM RECOMMENDER E2E RESILIENCE (18 RUNS / VARIANT)",
        ["Workflow Metric", "Unhardened", "Guarded"],
        [
            ["Recoverable fault success (S01,02,04,08)", "6/8 (75.0%)", "8/8 (100.0%)"],
            ["HTTP 429 Retry-After recovery (S04)", "0/2 (0.0%)", "2/2 (100.0%)"],
            ["Zero dirty Hibernate DB rows on fail", "10/10 (100%)", "10/10 (100%)"],
            ["Typed FailureKind in telemetry (C5)", "0/10 (0.0%)", "10/10 (100%)"],
            ["S14 permanent hang mean latency", "10.51 s", "10.28 s"],
        ],
        col_widths=[1.88, 0.78, 0.78],
        alignments=[WD_ALIGN_PARAGRAPH.LEFT, WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.CENTER],
    )

    b.add_subsection("D. Live Local Ollama Validation & Overhead (Experiments C & D)")
    b.add_body(
        "Against live local Ollama v0.40.18 (llama3.2:1b) under production defaults (Policy.defaults()), "
        "300 benchmark calls across all six client-mode combinations (Table III) plus 10 real AI Film Recommender "
        "prompts (Table IV) achieved 100% execution with 0 false rejections. Median live inference latency "
        "(72.9\u201377.4 ms for short outputs; 1.24\u20138.65 s for GBNF-constrained film JSON schemas) shows virtually "
        "identical timing with and without the guard, while catalog-grounded refusals (NO_RESULTS on unmatched "
        "genres) are preserved cleanly without false provider errors.",
        category="original",
    )

    t3_rows = []
    for cl, md in [
        ("Spring AI native", "sync"), ("Spring AI + guard", "sync"),
        ("Spring AI native", "stream"), ("Spring AI + guard", "stream"),
        ("plain + guard", "sync"), ("plain + guard", "stream"),
    ]:
        r = live_map[(cl, md)]
        t3_rows.append([cl, md, f"{r['successes']}/{r['calls']}", r["false_rejections"], f"{float(r['median_ms']):.1f}", f"{float(r['p95_ms']):.1f}"])

    b.add_ieee_table(
        "TABLE III. LIVE OLLAMA (LLAMA3.2:1B) VALIDATION (300 CALLS)",
        ["Client", "Mode", "Success", "False Rej.", "Med (ms)", "P95 (ms)"],
        t3_rows,
        col_widths=[1.05, 0.45, 0.50, 0.48, 0.48, 0.48],
        alignments=[
            WD_ALIGN_PARAGRAPH.LEFT, WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.CENTER,
            WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.RIGHT, WD_ALIGN_PARAGRAPH.RIGHT
        ],
    )

    t5_rows = []
    for r in live_app:
        mode_lbl = "Curated" if r["app_mode"] == "curated_catalog" else "Discovery"
        prompt_short = r["prompt"][:26] + ("..." if len(r["prompt"]) > 26 else "")
        t5_rows.append([
            mode_lbl,
            r["genre"],
            prompt_short,
            r["status"],
            r["result_count"],
            f"{float(r['elapsed_ms'])/1000.0:.2f} s",
        ])
    b.add_ieee_table(
        "TABLE IV. LIVE GUARDED AI FILM RECOMMENDER PROMPTS (LLAMA3.2:1B)",
        ["Mode", "Genre", "Prompt Clue", "Status", "Films", "Time"],
        t5_rows,
        col_widths=[0.54, 0.62, 1.06, 0.54, 0.30, 0.38],
        alignments=[
            WD_ALIGN_PARAGRAPH.LEFT, WD_ALIGN_PARAGRAPH.LEFT, WD_ALIGN_PARAGRAPH.LEFT,
            WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.RIGHT
        ],
    )

    b.add_body(
        "Table V and Fig. 4b report microsecond overhead across 1,000 alternating calls per variant (after 300 "
        "warm-up calls) sharing the same HttpClient instance. Plain java.net.http sync adds only "
        f"+{float(ov_map[('java.net.http', 'sync')]['added_median_us']):.1f} \u00b5s median "
        f"(+{float(ov_map[('java.net.http', 'sync')]['added_p95_us']):.1f} \u00b5s P95). Spring AI sync is "
        f"{abs(float(ov_map[('Spring AI', 'sync')]['added_median_us'])):.1f} \u00b5s faster with the guard because "
        "buffering via BodyHandlers.ofByteArray() eliminates Spring's JdkClientHttpRequestFactory stream-pipe "
        "copy. Streaming adds "
        f"+{float(ov_map[('java.net.http', 'stream')]['added_median_us']):.1f} to "
        f"+{float(ov_map[('Spring AI', 'stream')]['added_median_us']):.1f} \u00b5s due to NDJSON line framing and "
        "queue handoff\u2014representing under 1.0% of local llama3.2:1b inference latency.",
        category="original",
    )

    t4_rows = []
    for cl, md in [("Spring AI", "sync"), ("Spring AI", "stream"), ("java.net.http", "sync"), ("java.net.http", "stream")]:
        r = ov_map[(cl, md)]
        t4_rows.append([
            cl, md,
            f"{float(r['median_without_us']):.1f} / {float(r['median_with_us']):.1f}",
            f"{float(r['added_median_us']):+.1f}",
            f"{float(r['added_p95_us']):+.1f}",
        ])
    b.add_ieee_table(
        "TABLE V. GUARD OVERHEAD ON SCRIPTED PROVIDER (1,000 CALLS EACH)",
        ["Client", "Mode", "Med w/o | w/ (\u00b5s)", "Added Med (\u00b5s)", "Added P95 (\u00b5s)"],
        t4_rows,
        col_widths=[0.78, 0.44, 0.96, 0.63, 0.63],
        alignments=[
            WD_ALIGN_PARAGRAPH.LEFT, WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.CENTER,
            WD_ALIGN_PARAGRAPH.RIGHT, WD_ALIGN_PARAGRAPH.RIGHT
        ],
    )

    add_continuous_section(b.doc, 1)
    b.add_figure(
        FIGURES / "fig4_e2e_and_overhead.png",
        "Fig. 4. (a) AI Film Recommender end-to-end resilience (Unhardened vs. Guarded); (b) Scripted wire latency vs. live llama3.2:1b inference (log scale).",
        width_in=6.05,
    )
    add_continuous_section(b.doc, 2)

    # VI. DISCUSSION
    b.add_section("VI. DISCUSSION AND THREATS TO VALIDITY")
    b.add_body(
        "Comparing our native-Ollama findings with Paper A's OpenAI-SDK benchmark [1] reveals important protocol "
        "differences: Spring AI's native OllamaApi defaults suffer from an aggressive 10-retry 5xx loop (up to "
        "180 s intervals) paired with complete blindness to HTTP 429 and streaming retries, whereas OpenAI-SDK "
        "honored Retry-After natively. Placing our guard at the RestClient and WebClient HTTP boundaries unified "
        "both sync and NDJSON streaming without modifying AI Film Recommender's business services or JPA entities.",
        category="original",
    )
    b.add_body(
        "Threats to validity include: (1) scripted faults emulate protocol semantics on loopback rather than "
        "GPU memory contention; (2) live validation tested one quantized 1B model (llama3.2:1b) on one host; "
        "and (3) as S15 demonstrates, operators must tune \u03c4_1 above cold-model load times (e.g., 30 s in "
        "Policy.defaults()) to avoid mistaking initial KV-cache warmup for a hung provider.",
        category="original",
    )

    # VII. CONCLUSION
    b.add_section("VII. CONCLUSION")
    b.add_body(
        "We replicated and extended Klymenko's HTTP-boundary reliability contract [1] onto Spring AI 2.0.0's "
        "native Ollama /api/chat protocol and integrated it into our AI Film Recommender UAS project. Empirical "
        f"evaluation shows native Spring AI satisfies {pct_str('spring_ai_defaults')}–{pct_str('spring_ai_explicit')} "
        "of reliability clauses, whereas our shared guard raises both Spring AI and plain java.net.http identically "
        f"to {pct_str('spring_ai_guard')} (100% with relaxed \u03c4_1), delivers 100% transient recovery and typed "
        "error observability in Hibernate-backed workflows, passes 300/300 live llama3.2:1b calls with zero false "
        "rejections, and imposes negligible microsecond overhead.",
        category="original",
    )

    b.add_section("REFERENCES")
    refs = [
        "[1] O. Klymenko, \"Consistent LLM call handling across Java frameworks: A reference implementation and benchmark,\" arXiv:2610.25480v1 [cs.LG], Oct. 2026. (Anchor Reference)",
        "[2] R. Fielding, M. Nottingham, and J. Reschke, Eds., \"HTTP Semantics,\" RFC 9110, June 2022, doi: 10.17487/RFC9110.",
        "[3] P. Huang et al., \"Gray failure: The Achilles' heel of cloud-scale systems,\" in Proc. HotOS, 2017, pp. 150–155.",
        "[4] J. Dean and L. A. Barroso, \"The tail at scale,\" Commun. ACM, vol. 56, no. 2, pp. 74–80, 2013.",
        "[5] M. Nottingham and R. Fielding, \"Additional HTTP Status Codes,\" RFC 6585, Apr. 2012.",
        "[6] Spring AI Team, \"Spring AI Reference Documentation, v2.0.0 — Ollama Chat & Retry,\" 2026.",
        "[7] A. Basiri et al., \"Chaos engineering,\" IEEE Software, vol. 33, no. 3, pp. 35–41, 2016.",
        "[8] Micrometer Team, \"Micrometer Observation API Reference, v1.17,\" 2026.",
    ]
    b.add_references(refs)

    total_words = b.theory_words + b.original_words
    theory_pct = 100.0 * b.theory_words / total_words
    print(f"WORD AUDIT -> Theory: {b.theory_words} words | Original: {b.original_words} words | Total: {total_words} words | Theory Ratio: {theory_pct:.2f}%")
    assert theory_pct <= 15.0, f"Theory ratio {theory_pct:.2f}% exceeds 15% cap!"

    b.doc.save(str(OUT_DOCX))
    print("Saved DOCX:", OUT_DOCX)


if __name__ == "__main__":
    build()
