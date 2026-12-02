#!/usr/bin/env python3
"""Opens every PDF written by PdfFeaturesTest (app/build/outputs/pdf-features) with pikepdf and pypdf, strictly, and prints OK/FAIL.

pikepdf: Pdf.open must succeed without qpdf warnings and pdf.check_pdf_syntax() (check() before pikepdf 10) must report no problems.
pypdf: PdfReader(strict=True) must read every page and extract the text of page 1 without warnings.
Encrypted files are opened with the test password; files named *-protected.pdf must be encrypted.
Usage: python3 check_pdfs.py [folder]   (exit code 1 if any file fails)
"""
import logging
import sys
import warnings
from pathlib import Path

import pikepdf
import pypdf

PASSWORD = "s3cret"
HERE = Path(__file__).resolve()
DEFAULT = HERE.parents[3] / "build" / "outputs" / "pdf-features"   # app/src/test/resources -> app/build/...


class Collect(logging.Handler):
    def __init__(self):
        super().__init__(logging.WARNING)
        self.records = []

    def emit(self, record):
        self.records.append(record.getMessage())


def check(path: Path) -> list[str]:
    problems = []
    must_encrypt = path.stem.endswith("-protected")
    try:
        with pikepdf.open(path, suppress_warnings=False):
            pw = ""
    except pikepdf.PasswordError:
        pw = PASSWORD
    except Exception:  # noqa: BLE001 - reported by the full open below
        pw = ""
    if must_encrypt and not pw:
        problems.append("expected an encrypted file (opened without a password)")
    # pikepdf (qpdf)
    try:
        with pikepdf.open(path, password=pw, suppress_warnings=False) as pdf:
            check_fn = getattr(pdf, "check_pdf_syntax", None) or pdf.check   # renamed in pikepdf 10
            problems += [f"pikepdf check: {p}" for p in check_fn()]
            if pdf.get_warnings():
                problems += [f"pikepdf warning: {w}" for w in pdf.get_warnings()]
            n_pike = len(pdf.pages)
    except Exception as e:  # noqa: BLE001
        return problems + [f"pikepdf open: {e}"]
    # pypdf (strict)
    handler = Collect()
    logging.getLogger("pypdf").addHandler(handler)
    try:
        with warnings.catch_warnings(record=True) as caught:
            warnings.simplefilter("always")
            r = pypdf.PdfReader(str(path), strict=True)
            if r.is_encrypted:
                if not pw or r.decrypt(pw) == 0:
                    problems.append("pypdf: cannot decrypt")
                    return problems
            if len(r.pages) != n_pike:
                problems.append(f"page count pypdf {len(r.pages)} != pikepdf {n_pike}")
            text = r.pages[0].extract_text()
            for p in r.pages:
                p.mediabox  # every page has a box
        problems += [f"pypdf warning: {w.message}" for w in caught]
    except Exception as e:  # noqa: BLE001
        problems.append(f"pypdf: {type(e).__name__}: {e}")
        text = ""
    finally:
        logging.getLogger("pypdf").removeHandler(handler)
    problems += [f"pypdf log: {m}" for m in handler.records]
    check.last = f"{n_pike}p, page 1 text: {text.strip()[:40]!r}"
    return problems


def main() -> int:
    folder = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT
    files = sorted(folder.glob("*.pdf"))
    if not files:
        print(f"no PDFs in {folder}")
        return 1
    failed = 0
    for f in files:
        check.last = ""
        problems = check(f)
        if problems:
            failed += 1
            print(f"FAIL {f.name}")
            for p in problems:
                print(f"     {p}")
        else:
            print(f"OK   {f.name}  ({check.last})")
    print(f"\n{len(files) - failed}/{len(files)} OK")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
