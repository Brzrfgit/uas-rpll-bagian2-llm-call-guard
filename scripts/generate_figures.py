import csv
import json
from pathlib import Path
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import matplotlib.patches as patches
import numpy as np

BASE = Path(r"d:\Workspace\UAS Online RPLL Bariza\Tugas_Bagian_2_Kelompok")
RESULTS = BASE / "results"
FIGURES = BASE / "figures"
FIGURES.mkdir(parents=True, exist_ok=True)

plt.rcParams.update({
    "font.family": "serif",
    "font.serif": ["Times New Roman", "DejaVu Serif"],
    "font.size": 8.5,
    "axes.titlesize": 9.5,
    "axes.labelsize": 8.5,
    "xtick.labelsize": 8,
    "ytick.labelsize": 8,
    "legend.fontsize": 7.5,
    "axes.spines.top": False,
    "axes.spines.right": False,
})


def load_csv(name):
    with open(RESULTS / name, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def load_env():
    with open(RESULTS / "environment_info.json", encoding="utf-8") as f:
        return json.load(f)


def make_fig1_architecture(env):
    fig, ax = plt.subplots(figsize=(7.1, 2.95), dpi=300)
    ax.set_xlim(0, 100)
    ax.set_ylim(0, 100)
    ax.axis("off")

    def box(x, y, w, h, title, subtitle="", fc="#F4F6F9", ec="#2B4C7E", lw=1.2, title_fs=8.5, sub_fs=7.2):
        rect = patches.FancyBboxPatch(
            (x, y), w, h, boxstyle="round,pad=0.6,rounding_size=1.5",
            facecolor=fc, edgecolor=ec, linewidth=lw
        )
        ax.add_patch(rect)
        if subtitle:
            ax.text(x + w / 2, y + h * 0.64, title, ha="center", va="center",
                    fontsize=title_fs, fontweight="bold", color="#111827")
            ax.text(x + w / 2, y + h * 0.28, subtitle, ha="center", va="center",
                    fontsize=sub_fs, color="#374151")
        else:
            ax.text(x + w / 2, y + h / 2, title, ha="center", va="center",
                    fontsize=title_fs, fontweight="bold", color="#111827")

    def arrow(x1, y1, x2, y2):
        ax.annotate("", xy=(x2, y2), xytext=(x1, y1),
                    arrowprops=dict(arrowstyle="-|>", color="#374151", lw=1.1, mutation_scale=10))

    # Tier 1: Application
    box(4, 80, 92, 16,
        "AI Film Recommender (Spring Boot 4.1.0 / Jakarta EE 11)",
        "Curated Catalog Service  |  AI Global Discovery Service  |  Hibernate ORM 7.4.1 + H2 Database",
        fc="#EBF2FA", ec="#1D4ED8")

    # Tier 2: Framework & Plain client
    box(4, 57, 60, 16,
        "Spring AI 2.0.0  (OllamaChatModel / OllamaApi)",
        "maxRetries = 0 (outer RetryTemplate disabled); ObservationRegistry enabled",
        fc="#F8FAFC", ec="#475569")
    box(68, 57, 28, 16,
        "No Framework",
        "PlainJdkOllamaGuardClient\n(57 LOC)",
        fc="#F8FAFC", ec="#475569")

    arrow(34, 80, 34, 73.5)
    arrow(82, 80, 82, 73.5)

    # Tier 3: Adapters
    box(4, 37, 28, 13,
        "Sync Adapter (RestClient)",
        f"GuardedClientHttpRequestFactory ({env['loc_spring_sync_adapter']} LOC)",
        fc="#FEF3C7", ec="#B45309", title_fs=8.0, sub_fs=6.8)
    box(36, 37, 28, 13,
        "Stream Adapter (WebClient)",
        f"GuardedClientHttpConnector ({env['loc_spring_stream_adapter']} LOC)",
        fc="#FEF3C7", ec="#B45309", title_fs=8.0, sub_fs=6.8)
    box(68, 37, 28, 13,
        "Direct HTTP Transport",
        "java.net.http.HttpClient",
        fc="#FEF3C7", ec="#B45309", title_fs=8.0, sub_fs=6.8)

    arrow(18, 57, 18, 50.5)
    arrow(50, 57, 50, 50.5)
    arrow(82, 57, 82, 50.5)

    # Tier 4: Shared Guard Core
    core_rect = patches.FancyBboxPatch(
        (4, 14), 92, 17, boxstyle="round,pad=0.6,rounding_size=1.5",
        facecolor="#ECFDF5", edgecolor="#047857", linewidth=1.6
    )
    ax.add_patch(core_rect)
    ax.text(50, 28.2,
            f"Shared Native-Ollama HTTP-Boundary Guard Core ({env['loc_guard_core']:,} LOC — JDK 17+ & Micrometer Observation API)",
            ha="center", va="center", fontsize=8.3, fontweight="bold", color="#065F46")

    box(6.5, 15.5, 20.5, 9.5, "RetryRules", "C1 & C2 (Eq. 1–2)", fc="#FFFFFF", ec="#059669", lw=0.9, title_fs=7.8, sub_fs=6.8)
    box(28.5, 15.5, 20.5, 9.5, "OllamaWireCheck", "C3 Sync JSON Gate", fc="#FFFFFF", ec="#059669", lw=0.9, title_fs=7.8, sub_fs=6.8)
    box(50.5, 15.5, 21.5, 9.5, "GuardedNdjsonStream", "C3 & C4 (Props. 1–2)", fc="#FFFFFF", ec="#059669", lw=0.9, title_fs=7.8, sub_fs=6.8)
    box(73.5, 15.5, 20.5, 9.5, "GuardObservations", "C5 & C6 Micrometer", fc="#FFFFFF", ec="#059669", lw=0.9, title_fs=7.8, sub_fs=6.8)

    arrow(18, 37, 18, 31.5)
    arrow(50, 37, 50, 31.5)
    arrow(82, 37, 82, 31.5)

    # Tier 5: Ollama Wire
    box(4, 1.5, 92, 8.5,
        "Ollama Native Wire: POST /api/chat (HTTP JSON & NDJSON) — Fault Provider (S01–S15) / Local llama3.2:1b",
        "", fc="#F1F5F9", ec="#334155", lw=1.1, title_fs=7.3)
    arrow(50, 14, 50, 10.5)

    fig.tight_layout(pad=0.3)
    fig.savefig(FIGURES / "fig1_architecture.png", dpi=300, bbox_inches="tight")
    plt.close(fig)


def make_fig2_contract_compliance():
    rows = load_csv("contract_summary.csv")
    all_map = {r["setup"]: r for r in rows if r["clause"] == "ALL"}

    labels = [
        "Spring AI Defaults\n(10 retries, 2s->180s)",
        "Spring AI Explicit\n(2 retries, 3s timeout)",
        "Spring AI + Guard\n(HTTP-Boundary Layer)",
        "Plain java.net.http\n+ Guard (No Framework)",
    ]
    keys = ["spring_ai_defaults", "spring_ai_explicit", "spring_ai_guard", "plain_guard"]
    pcts = [float(all_map[k]["compliance_pct"]) for k in keys]
    passed = [int(all_map[k]["passed_cells"]) for k in keys]
    total = [int(all_map[k]["applicable_cells"]) for k in keys]
    colors = ["#94A3B8", "#D97706", "#059669", "#0284C7"]

    fig, ax = plt.subplots(figsize=(3.55, 2.25), dpi=300)
    y = np.arange(len(keys))
    bars = ax.barh(y, pcts, height=0.56, color=colors, edgecolor="#1E293B", linewidth=0.6)
    ax.set_yticks(y)
    ax.set_yticklabels(labels, fontsize=7.6)
    ax.invert_yaxis()
    ax.set_xlim(0, 118)
    ax.set_xlabel("% of Applicable Clause-Cells Met (C1–C6)", fontsize=8)
    ax.set_title("Overall Six-Clause Contract Compliance", fontsize=9, fontweight="bold", pad=6)
    ax.grid(axis="x", linestyle="--", alpha=0.35)

    for bar, p, t, pct in zip(bars, passed, total, pcts):
        ax.text(pct + 1.8, bar.get_y() + bar.get_height() / 2,
                f"{p}/{t} ({pct:.1f}%)", va="center", ha="left", fontsize=7.5, fontweight="bold")

    fig.tight_layout(pad=0.4)
    fig.savefig(FIGURES / "fig2_contract_compliance.png", dpi=300, bbox_inches="tight")
    plt.close(fig)


def make_fig3_bounded_and_retry_after():
    matrix = load_csv("contract_matrix.csv")

    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(7.0, 2.35), dpi=300)

    # Panel A: S14 Permanent Hang Elapsed Time (s)
    setups = ["spring_ai_defaults", "spring_ai_explicit", "spring_ai_guard", "plain_guard"]
    s_labels = ["Defaults", "Explicit", "SpringAI+Guard", "Plain+Guard"]
    sync_s14 = []
    stream_s14 = []
    for s in setups:
        sy = [float(r["elapsed_ms"]) / 1000.0 for r in matrix
              if r["setup"] == s and r["mode"] == "sync" and r["scenario"] == "S14_PERMANENT_HANG"]
        st = [float(r["elapsed_ms"]) / 1000.0 for r in matrix
              if r["setup"] == s and r["mode"] == "stream" and r["scenario"] == "S14_PERMANENT_HANG"]
        sync_s14.append(np.mean(sy))
        stream_s14.append(np.mean(st))

    x = np.arange(len(setups))
    w = 0.34
    b1 = ax1.bar(x - w / 2, sync_s14, width=w, label="Sync", color="#2563EB", edgecolor="#1E293B", linewidth=0.5)
    b2 = ax1.bar(x + w / 2, stream_s14, width=w, label="Stream", color="#0EA5E9", edgecolor="#1E293B", linewidth=0.5)
    ax1.axhline(20.0, color="#DC2626", linestyle="--", linewidth=1.0, label="Budget B = 20 s")
    ax1.set_xticks(x)
    ax1.set_xticklabels(s_labels, fontsize=7.5)
    ax1.set_ylabel("Failure Latency (s)", fontsize=8)
    ax1.set_ylim(0, 23)
    ax1.set_title("(a) Bounded Failure Time on S14 Permanent Hang", fontsize=8.8, fontweight="bold")
    ax1.grid(axis="y", linestyle="--", alpha=0.35)
    ax1.legend(loc="upper right", frameon=True, fontsize=7)

    for i, bar in enumerate(b1):
        val = sync_s14[i]
        lbl = f">{val:.0f}s*" if i == 0 else f"{val:.1f}s"
        ax1.text(bar.get_x() + bar.get_width() / 2, val + 0.4, lbl, ha="center", va="bottom", fontsize=6.8)
    for i, bar in enumerate(b2):
        val = stream_s14[i]
        ax1.text(bar.get_x() + bar.get_width() / 2, val + 0.4, f"{val:.1f}s", ha="center", va="bottom", fontsize=6.8)

    # Panel B: Retry-After gap on S04 & S05
    gaps_by_setup = []
    for s in setups:
        vals = [float(r["min_gap_ms"]) for r in matrix
                if r["setup"] == s and r["scenario"] in ("S04_RATE_LIMIT_429_THEN_200", "S05_PERSISTENT_429")]
        gaps_by_setup.append(np.mean(vals))

    colors_b = ["#94A3B8", "#D97706", "#059669", "#0284C7"]
    bars2 = ax2.bar(x, gaps_by_setup, width=0.52, color=colors_b, edgecolor="#1E293B", linewidth=0.5)
    ax2.axhline(2000.0, color="#DC2626", linestyle="--", linewidth=1.0, label="Required Retry-After = 2,000 ms")
    ax2.set_xticks(x)
    ax2.set_xticklabels(s_labels, fontsize=7.5)
    ax2.set_ylabel("Mean Inter-Attempt Gap (ms)", fontsize=8)
    ax2.set_ylim(0, 2500)
    ax2.set_title("(b) HTTP 429 Retry-After Adherence (S04 & S05)", fontsize=8.8, fontweight="bold")
    ax2.grid(axis="y", linestyle="--", alpha=0.35)
    ax2.legend(loc="upper left", frameon=True, fontsize=7)

    for bar, val in zip(bars2, gaps_by_setup):
        lbl = "0 ms\n(no retry)" if val < 10 else f"{val:.0f} ms"
        ax2.text(bar.get_x() + bar.get_width() / 2, val + 55, lbl, ha="center", va="bottom", fontsize=7)

    fig.tight_layout(pad=0.6)
    fig.savefig(FIGURES / "fig3_bounded_failure_and_retry_after.png", dpi=300, bbox_inches="tight")
    plt.close(fig)


def make_fig4_e2e_and_overhead():
    e2e = load_csv("app_e2e_resilience.csv")
    ov = load_csv("overhead_results.csv")
    live = load_csv("real_ollama_results.csv")

    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(7.0, 2.4), dpi=300)

    # Panel A: AI Film Recommender E2E Metrics
    recoverable = {"S01_HAPPY_PATH", "S02_TRANSIENT_500_THEN_200", "S04_RATE_LIMIT_429_THEN_200", "S08_TRANSIENT_SILENCE_THEN_200"}
    permanent_fail = {"S03_PERSISTENT_503", "S06_CLIENT_ERROR_400", "S09_HTTP_200_NON_JSON", "S10_HTTP_200_EMPTY_CONTENT", "S14_PERMANENT_HANG"}

    def stats_for(variant):
        rows = [r for r in e2e if r["variant"] == variant]
        rec_rows = [r for r in rows if r["scenario"] in recoverable]
        fail_rows = [r for r in rows if r["scenario"] in permanent_fail]
        rec_pct = 100.0 * sum(1 for r in rec_rows if r["status"] == "SUCCESS") / len(rec_rows)
        clean_db_pct = 100.0 * sum(1 for r in fail_rows if int(r["db_rows_added"]) == 0) / len(fail_rows)
        typed_err_pct = 100.0 * sum(
            1 for r in fail_rows if int(r["telemetry_errors"]) == 1 and r["telemetry_kind"] not in ("", "none")
        ) / len(fail_rows)
        return [rec_pct, clean_db_pct, typed_err_pct]

    u_vals = stats_for("unhardened_explicit")
    g_vals = stats_for("guarded")
    metrics = ["Recoverable\nSuccess (S01,02,04,08)", "Zero Dirty DB\nWrites on Failure", "Typed Failure\nTelemetry (C5)"]
    x = np.arange(len(metrics))
    w = 0.34
    b1 = ax1.bar(x - w / 2, u_vals, width=w, label="Unhardened App", color="#D97706", edgecolor="#1E293B", linewidth=0.5)
    b2 = ax1.bar(x + w / 2, g_vals, width=w, label="Guarded App", color="#059669", edgecolor="#1E293B", linewidth=0.5)
    ax1.set_xticks(x)
    ax1.set_xticklabels(metrics, fontsize=7.2)
    ax1.set_ylabel("Compliance / Rate (%)", fontsize=8)
    ax1.set_ylim(0, 128)
    ax1.set_title("(a) AI Film Recommender End-to-End Resilience", fontsize=8.8, fontweight="bold")
    ax1.grid(axis="y", linestyle="--", alpha=0.35)
    ax1.legend(loc="upper center", ncol=2, frameon=True, fontsize=7)
    for bar, v in zip(b1, u_vals):
        ax1.text(bar.get_x() + bar.get_width() / 2, v + 2.2, f"{v:.0f}%", ha="center", va="bottom", fontsize=7.2)
    for bar, v in zip(b2, g_vals):
        ax1.text(bar.get_x() + bar.get_width() / 2, v + 2.2, f"{v:.0f}%", ha="center", va="bottom", fontsize=7.2, fontweight="bold")

    # Panel B: Wire latency (ms) vs Live llama3.2:1b generation (ms)
    cats = ["Plain\nSync", "Plain\nStream", "Spring AI\nSync", "Spring AI\nStream", "Live Ollama\n(llama3.2:1b)"]
    without_ms = [float(r["median_without_us"]) / 1000.0 for r in ov]
    # Order in ov: Spring AI sync, Spring AI stream, java.net.http sync, java.net.http stream
    ov_map = {(r["client"], r["mode"]): r for r in ov}
    order = [("java.net.http", "sync"), ("java.net.http", "stream"), ("Spring AI", "sync"), ("Spring AI", "stream")]
    no_guard_ms = [float(ov_map[k]["median_without_us"]) / 1000.0 for k in order]
    with_guard_ms = [float(ov_map[k]["median_with_us"]) / 1000.0 for k in order]

    live_native = np.mean([float(r["median_ms"]) for r in live if "native" in r["client"]])
    live_guard = np.mean([float(r["median_ms"]) for r in live if "guard" in r["client"]])
    no_guard_ms.append(live_native)
    with_guard_ms.append(live_guard)

    x2 = np.arange(len(cats))
    b3 = ax2.bar(x2 - w / 2, no_guard_ms, width=w, label="Without Guard", color="#64748B", edgecolor="#1E293B", linewidth=0.5)
    b4 = ax2.bar(x2 + w / 2, with_guard_ms, width=w, label="With Guard", color="#0284C7", edgecolor="#1E293B", linewidth=0.5)
    ax2.set_yscale("log")
    ax2.set_xticks(x2)
    ax2.set_xticklabels(cats, fontsize=7.0)
    ax2.set_ylabel("Median Call Latency (ms, log scale)", fontsize=8)
    ax2.set_ylim(0.5, 160)
    ax2.set_title("(b) Guard Latency Overhead vs. Live Local Inference", fontsize=8.8, fontweight="bold")
    ax2.grid(axis="y", linestyle="--", alpha=0.35)
    ax2.legend(loc="upper left", frameon=True, fontsize=7)

    for bar, v in zip(b3, no_guard_ms):
        ax2.text(bar.get_x() + bar.get_width() / 2, v * 1.12, f"{v:.1f}", ha="center", va="bottom", fontsize=6.5)
    for bar, v in zip(b4, with_guard_ms):
        ax2.text(bar.get_x() + bar.get_width() / 2, v * 1.12, f"{v:.1f}", ha="center", va="bottom", fontsize=6.5)

    fig.tight_layout(pad=0.6)
    fig.savefig(FIGURES / "fig4_e2e_and_overhead.png", dpi=300, bbox_inches="tight")
    plt.close(fig)


if __name__ == "__main__":
    env = load_env()
    make_fig1_architecture(env)
    make_fig2_contract_compliance()
    make_fig3_bounded_and_retry_after()
    make_fig4_e2e_and_overhead()
    print("Generated 4 figures in:", FIGURES)
