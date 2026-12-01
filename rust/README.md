# Native core (Rust)

Pure-Rust implementation of the parts of Documents that are pure logic, shared with the Kotlin app through
[UniFFI](https://mozilla.github.io/uniffi-rs/). It is **optional**: the app builds and runs without it.

| Crate | What it is |
|---|---|
| `core` (`documents-core`) | The spreadsheet engine (references, formulas, number formats, row/column edits, sorting, cell formats, charts) the CSV, XLSX and ODS codecs, the scanner image processing (`imaging`) and PDF page operations (`pdf`). Dependencies: `zip` (pure-Rust deflate), `quick-xml` and `lopdf` (default features off). |
| `ffi` (`documents-ffi`) | Thin UniFFI wrapper: `SheetEngine` (cells, formats, charts, CSV), `readXlsx` / `writeXlsx`, `readCsv`, helpers. Builds the `.so` / `.a`. |
| `uniffi-bindgen` | Runs the bindings generator (`cargo run -p uniffi-bindgen -- generate …`). |

## Test it (no Android needed)
```
cd rust
cargo test --workspace          # unit + integration tests; tests/engine.rs mirrors the Kotlin SheetTest cases
```
Needs a Rust toolchain of version 1.85 or newer (UniFFI's dependencies require it).

## Build it into the app
One-time setup (Linux example):
```
curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh     # or: sudo dnf install rustup && rustup-init
rustup update stable                                               # needs Rust 1.85 or newer
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android   # build-android.sh also does this for you
cargo install cargo-ndk
```
In Android Studio, SDK Manager > SDK Tools, install "NDK (Side by side)". The script picks the newest `<sdk>/ndk/<version>` it finds
(SDK from `ANDROID_HOME`, `local.properties` or `~/Android/Sdk`) and prints which one it uses; set `ANDROID_NDK_HOME` to choose another. Then:
```
./gradlew assembleFossDebug
```
The Rust core is always part of the app now (there is no longer a `-PuseRust` switch and no PDFBox or OpenCV fallback). The script checks each prerequisite and says which one is missing.

A block at the end of `app/build.gradle.kts` runs `rust/build-android.sh` before every build (ABIs follow `-Pabis`, default all four: `arm64-v8a,armeabi-v7a,x86_64,x86`; use `-Pabis=arm64-v8a` for quick builds), writes the
libraries to `app/src/rust/jniLibs`, generates the Kotlin bindings into `app/src/rust/kotlin/documents/core`, and compiles the glue files in `app/src/rust/kotlin/in/...` (`RustCore.kt`, `RustScan.kt`, `RustPdf.kt`) plus JNA. (The bindings are generated from an unstripped build for your computer, because UniFFI reads them from a library's symbol table and the stripped release libraries have none.) A release library is about 1.7 MB per ABI with everything in it.

## Shared test cases
`rust/testdata/engine_cases.tsv` holds engine cases (cells and expected displayed text). The Rust test `core/tests/shared_cases.rs`
and the Kotlin test `SharedCasesTest` both run the file, so any behavioural drift between the two engines fails a test.
Add a case there whenever you fix or change engine behaviour.

## Imaging (replaces OpenCV)
`documents_core::imaging` ports everything `Detector.kt` used OpenCV for: page detection (Gaussian blur, Canny, dilate/erode/close,
threshold and Otsu, border following, polygon simplification, convexity), the live-preview variant on a camera Y plane, shadow removal
that keeps colour, and clean paper / black-and-white. No dependencies. `testdata/imaging_parity.py` runs every operation against OpenCV on
synthetic scans: the filters, contours, Otsu and the whole quad search match OpenCV exactly (corner difference 0 px); only adaptive
threshold and clean paper differ in about 0.01 % of pixels (rounding). Images above one megapixel estimate the page background on a
block-maximum copy at reduced size and scale it back up (about 0.4 mean level of difference inside the page, 4 levels at the 99th
percentile; about 0.5 s for a 12 MP colour clean-up on one core, against about 0.7 s for exact OpenCV on the same machine). FFI:
`detectPage`, `detectPageFrame`, `enhanceColor`, `cleanPaper`; pixels cross as `ByteArray` copies (RGBA), so a 12 MP bitmap is copied twice. In the app, `Detector.kt` uses it through `core/ScanBackend.kt` / `RustScan.kt` (builds with `-PuseRust`) and falls back to OpenCV if it cannot load; removing the OpenCV dependency means deleting that fallback and making the Rust build the default.

## PDF
`documents_core::pdf` (on `lopdf`): `merge`, `organize` (reorder, rotate, delete, duplicate, insert blank), `subset`, `rotate_all` and `ScanPdf`, which writes a PDF of JPEG pages with an optional invisible text layer (Helvetica for Latin; an unembedded Identity-H font with a ToUnicode map for every other script, the same approach as `OcrText.kt`). Inherited page attributes are flattened when pages move, and outlines, named destinations, page labels and the structure tree are dropped, as PDFBox's `importPage` does. `protect` writes AES-128 (V4/R4) with one password; `unlock` removes encryption (RC4-40/128 and AES-128/256 inputs tested); other operations open encrypted files with an empty password (owner-only restrictions) and report "This PDF is password protected" otherwise. Checked against pypdf in strict mode and pikepdf on reportlab and object-stream inputs; FFI functions take file paths (`pdfMerge`, `pdfOrganize`, `pdfRotateAll`, `ScanPdfBuilder`) so big documents are not copied across the bridge. In the app `PdfOps` tries it first (via `core/PdfBackend.kt` / `RustPdf.kt`) and falls back to PDFBox. `watermark` and `page_numbers` draw over the existing content (wrapped in `q`/`Q`). `annotate` burns strokes and RGBA stamps into pages; `replace_pages_with_jpegs` is the redaction primitive (the page is rewritten under the same object number, so links and bookmarks survive and the old content, annotations and widgets are gone; the AcroForm is dropped). `PdfImages` lists the embedded images and swaps them for JPEGs (compress); decoding and encoding images is left to the platform so the Rust library carries no image codecs. `outline` reads bookmarks. `pdf_text` (`pages_text`, `search`) extracts text with a box per character in the displayed page, for search highlighting; `testdata/pdf_text_parity.py` compares it with PyMuPDF; see PROJECT_STATUS round 36 for what it supports and does not. `pdf_forms` reads, fills (drawing the appearances) and flattens AcroForms. Everything the app did with PDFBox now has a Rust path; PDFBox remains as the fallback.

The stripped release library with everything in it (host x86_64, `opt-level = "z"`) is about 1.7 MB per ABI.

## ODS
`documents_core::ods::{read, write}` port `Odf.readOds` / `Odf.writeOds`. Differences from the Kotlin codec, all improvements: cell formats
(bold, italic, alignment, fill, the five number formats) are read through automatic styles with `parent-style-name` inheritance and written
back; runs of empty cells and rows are written as `number-*-repeated`; `;` and `[...]` inside quoted formula strings are left alone; line
breaks, tabs and runs of spaces in text survive a round trip. Same limits as before: repeated cells are capped at 64 columns and 500 rows,
sheet names inside references are dropped, charts are not kept, and a styled empty run wider than 64 cells or taller than 500 rows is
treated as a column- or row-wide format and not expanded. `xml::Node` now also keeps `order` (text and children in document order).

## XLSX
`documents_core::xlsx::{read, write}` port the Kotlin codec: values, formulas, shared and inline strings, booleans, cell formats
(bold, italic, alignment, number format, solid fill) and column / line / pie charts, all written so that Excel and LibreOffice
recalculate and draw them from the cells. Checked against files written and read by Python's openpyxl in both directions
(`cargo run -p documents-core --example xlsx_tool -- dump file.xlsx`). Element names in charts are matched without their namespace
prefix, because some writers use a default namespace. Not kept when a loaded workbook is saved again: other chart kinds, images,
conditional formatting, merged cells, column widths. From Kotlin: `readXlsx(bytes)` returns one `SheetEngine` per sheet and
`writeXlsx(sheets)` returns the bytes.

## CSV
`documents_core::csv::{read, write}` port the Kotlin CSV codec (delimiter detection, quoting, BOM). From Kotlin: `readCsv(text)` returns a
`SheetEngine`, and `SheetEngine.toCsv()` writes the displayed values.

## How it relates to the Kotlin engine
The Rust engine reproduces the Kotlin one (`Xlsx.kt`), including eager evaluation of `IF`, left-associative `^`,
case-insensitive text comparison and Java-style half-up rounding in number formats (2.675 shows as 2.68). Intentional differences:

* `"5d"`, `"7f"`, hex floats and `inf`/`nan` spellings stay text (Java's parser accepted `5d`/`7f` as numbers).
* `A0` is not a valid reference.
* A cell whose text is a bare large integer no longer loses trailing zeros in the general format (the Kotlin code trimmed `1000000000.00001` to `1`).
* Absurdly deep nesting such as 5000 parentheses returns `#ERR!` instead of overflowing the stack.
* A formula that returns a range (`=A1:B2`) shows `#VALUE!`.

## What is in Rust and what is left
Done and used by the app (no Kotlin fallback): scanner detection and filters (`imaging`), every PDF operation (`pdf`, `pdf_text`, `pdf_forms`), the scan-to-PDF writer with its searchable text layer, CSV / XLSX / ODS codecs and the spreadsheet engine (the codecs and engine are tested but the Kotlin sheet screens do not call them yet).
Still Kotlin: DOCX / ODT / RTF (`office/Docx.kt`, `Odf.kt`, `Rtf.kt`), PPTX / ODP (`Pptx.kt`, `Odp.kt`), the legacy `.doc` / `.xls` / `.ppt` readers (`Legacy.kt`), the Kotlin sheet engine that the screens use, and the perspective warp / crop / rotate of `ImageProc.kt`. Not replaceable: Compose UI, CameraX, Android's PdfRenderer and bitmap codecs, ML Kit OCR (play flavour).

## Roadmap
1. Switch the sheet screens to the native engine and codecs (`RustCore.parity` first, on real workbooks on a device).
2. DOCX / ODT / RTF, then PPTX / ODP.
3. Legacy readers (`.doc` / `.xls` / `.ppt`), which gain most from memory-safe parsing of untrusted binary data.
4. Perspective warp for the scanner.
