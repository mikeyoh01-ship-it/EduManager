"""Check PDFs printed from grid-print.test.tsx (requires pdfplumber)."""
import re
from pathlib import Path

import pdfplumber


ROOT = Path(__file__).resolve().parents[1] / "target" / "print"
HEADERS = {
    "education": ("연도", "강사", "계산서", "강사료지급", "운영담당", "결과보고", "계약서", "실적증명", "예정교재비"),
    "books": ("업무연도", "비고"),
    "instructors": ("강사명", "상태"),
    "platform": ("연도", "정산상태"),
    "payments": ("연도", "비고"),
    "tasks": ("업무", "상태"),
    "organizations": ("기관명", "상태"),
    "courses": ("과정코드", "상태"),
    "audit": ("발생시각", "요청ID"),
}
LANDSCAPE = {"education", "books", "payments", "platform", "audit"}


def check(name, headers):
    codes = []
    with pdfplumber.open(ROOT / f"{name}-a4.pdf") as pdf:
        for page in pdf.pages:
            label = f"{name}, page {page.page_number}"
            assert (page.width > page.height) == (name in LANDSCAPE), label
            assert all(abs(a - b) < 2 for a, b in zip(sorted((page.width, page.height)), (595, 842))), label
            text = "".join(c["text"] for c in page.chars).replace(" ", "")
            assert "검색결과120건중1~20번째" in text, label
            assert all(title in text for title in headers), label
            assert "관리" not in text and "CSV다운로드" not in text, label
            assert any(s in text for s in ["합계(120건)", "전체120건", "총120개기관", "등록120명"]), label
            assert all(15 < c["x0"] and c["x1"] < page.width - 15 for c in page.chars), label
            if name == "education":
                for value in ("가상강사A,가상강사B", "가상운영자", "발행", "지급완료", "제출", "서명완료", "456,789", "부분지급"):
                    assert text.count(value) == len(re.findall(r"R\d{2}", text)), (label, value)
            if name == "audit":
                assert text.count("12345678-abcd-4321-9876-012345678900") == 20, label
            if name == "payments":
                assert "12,345,678,901,234.1234" in text and "124,708,920" in text, label
            page_codes = re.findall(r"R\d{2}", text)
            assert page_codes, f"No detail rows on {label}"
            codes.extend(page_codes)
        # The course master shows the marker in both code and name.
        assert codes == [f"R{i:02}" for i in range(1, 21) for _ in range(2 if name == "courses" else 1)], name
        print(f"{name}: {len(pdf.pages)} pages, 20 rows")
        return len(pdf.pages)


if __name__ == "__main__":
    print("Pages checked:", sum(check(name, titles) for name, titles in HEADERS.items()))
