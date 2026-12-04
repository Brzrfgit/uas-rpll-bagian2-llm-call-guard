from pathlib import Path
import pypdf
import win32com.client

BASE = Path(r"d:\Workspace\UAS Online RPLL Bariza\Tugas_Bagian_2_Kelompok")
DOCX_PATH = BASE / "IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.docx"
PDF_PATH = BASE / "IEEE_Paper_LLM_Call_Guard_Native_Ollama_FilmRecommender.pdf"


def export_and_count():
    word = win32com.client.DispatchEx("Word.Application")
    word.Visible = False
    word.DisplayAlerts = 0
    doc = None
    try:
        doc = word.Documents.Open(str(DOCX_PATH), ReadOnly=True)
        doc.Repaginate()
        page_count_word = doc.ComputeStatistics(2)  # wdStatisticPages
        doc.SaveAs(str(PDF_PATH), FileFormat=17)    # wdFormatPDF
    finally:
        if doc is not None:
            doc.Close(SaveChanges=False)
        word.Quit()

    reader = pypdf.PdfReader(str(PDF_PATH))
    pdf_pages = len(reader.pages)
    print(f"WORD_PAGES={page_count_word} | PDF_PAGES={pdf_pages} | PDF_PATH={PDF_PATH}")
    assert pdf_pages <= 6, f"Paper has {pdf_pages} pages, exceeding strict 6-page IEEE limit!"


if __name__ == "__main__":
    export_and_count()
