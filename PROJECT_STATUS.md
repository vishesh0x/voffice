# Project status

_Honest snapshot. Since round 43 the app is compiled and unit-tested in the authoring environment (Android SDK 37, NDK 30, both flavours,
debug and R8 release). It has still never been run on a device or emulator here (no KVM), so “unverified” now means “not run on a device”._

## 1. Completed (implemented), as of 2.0.0

**Platform / architecture**
- Compose app, single activity, Navigation, DataStore preferences, adaptive layouts (window classes, fold postures, list-detail), keyboard shortcuts, drag-and-drop, multi-window, onboarding, camera permission flow; theme registry (`AppThemes`: Paper and Classic).
- Saving to `Documents/Voffice/` through MediaStore (no storage permission); share via FileProvider.
- Android 17 Continue On handoff (position + small documents).

**PDF**
- Viewer (three layouts, zoom, search with on-page highlights, thumbnails, passwords), user-chosen page appearance; bookmarks and sticky-note comments can be added, edited and deleted.
- Organize / insert pages, draw & sign (ink, shapes, typed text, signature images), merge, split, extract / delete pages, rotate, crop, compress, protect / unlock, watermark, page numbers, forms (any script), redact (also by search), properties, PDF ↔ images, PDF to Word / Excel, compare two PDFs, text extraction.

**Scanner**
- Live edge detection overlay, auto-capture, auto-crop, manual four-corner crop, adaptive filters, multi-page, photo and PDF import, on-device OCR (play), searchable PDF.

**Documents, slides, sheets, images**
- Documents: run and paragraph formatting, styles, multi-level lists, tables, pictures, headers / footers / footnotes, TOC, columns, watermark, first-page header, comments, tracked changes (record, accept, reject), spell check, mail merge, find bar, read aloud.
- Presentations: full slide editor for pptx / odp / ppt (layouts, shapes, pictures, tables, bullets, transitions, entrance effects), presenter view and show tools.
- Spreadsheets: formula engine (Kotlin and Rust), formatting, merged cells, freeze panes, filters, conditional formatting, data validation, charts.
- Formats read: docx, doc, odt, fodt, rtf, txt, md, xlsx, xls, ods, fods, csv, pptx, ppt, pps, pot, odp, fodp, pdf, jpg, jpeg, png, webp, heic. Written: docx, odt, rtf, html, txt, md, xlsx, ods, csv, pptx, odp, pdf.

## 2. Needs checking on real devices
- Nothing has been run on a phone here: the PDF viewer (PdfRenderer), camera, ML Kit OCR and printing are only covered by code review.
- Legacy readers (`.doc`, `.xls`, `.ppt`) are hand-written against the binary specs and tested on the sample corpus; odd real-world files may still read partly.
- HEIC decoding depends on the device codec.

## 3. Not done yet (checked against the code, v2.0.0)
- Documents: text boxes and equations; a live TOC while typing (it updates on save, print and export).
- Slides: motion paths, editing the master slide or theme; charts and WMF/EMF pictures in `.ppt`; Keynote files.
- Spreadsheets: pivot tables, sparklines.
- PDF: editing existing text in place, drag-selecting text, cryptographic digital signatures, PDF/A.

## 4. External libraries

| Library | Version | Used for | Licence |
|---|---|---|---|
| Jetpack Compose (BOM) + Material 3 | BOM 2026.09.00 · M3 1.5.0-rc01 | UI, expressive components | Apache-2.0 |
| androidx.core / splashscreen | 1.19.1 / 1.2.0 | KTX helpers, splash | Apache-2.0 |
| androidx.activity-compose | 1.13.0 | Activity result APIs, edge-to-edge | Apache-2.0 |
| androidx.lifecycle (runtime / viewmodel compose) | 2.11.0 | Lifecycle-aware state | Apache-2.0 |
| androidx.navigation-compose | 2.10.2 | Screen navigation | Apache-2.0 |
| androidx.datastore-preferences | 1.2.1 | Settings, recents, stars | Apache-2.0 |
| androidx.exifinterface | 1.4.2 | Photo orientation | Apache-2.0 |
| androidx.window | 1.5.1 | Fold / posture detection | Apache-2.0 |
| CameraX (core, camera2, lifecycle, view) | 1.6.2 | Camera preview, capture, live analysis | Apache-2.0 |
| PDFBox-Android (`com.tom-roush`) | 2.0.27.0 | PDF merge / split / edit / encrypt / text | Apache-2.0 |
| ML Kit text recognition (bundled) | 16.0.1 | On-device OCR | ML Kit terms (bundled model, offline) |
| OpenCV (`org.opencv`) | 4.12.0 | Edge detection, shadow-removing filters | Apache-2.0 |
| material-icons-extended | via BOM | Icons | Apache-2.0 |
| Font: Plus Jakarta Sans (variable) | bundled | Typography | OFL 1.1 (docs/licenses/PlusJakartaSans-OFL.txt) |

Platform APIs used instead of libraries: `PdfRenderer`, `PdfDocument`, `MediaStore`, `XmlPullParser`, `java.util.zip`.
Hand-written (no library): OOXML / ODF / RTF codecs, legacy `.doc` `.xls` `.ppt` readers, formula engine, CSV.

## 5. Code structure

```
documents/
├─ build.gradle.kts · settings.gradle.kts · gradle/ (wrapper 9.9.2)
├─ README.md · DESIGN.md · PROJECT_STATUS.md
└─ app/src/main
   ├─ AndroidManifest.xml          camera only; no INTERNET (explicitly removed); file-type intent filters
   ├─ res/                         fonts, icons, themes, FileProvider paths
   └─ java/in/visheshraghuvanshi/voffice
      ├─ MainActivity.kt · VofficeApp.kt      entry point, theme host, handoff, incoming files
      ├─ core/                                  platform-facing logic (no UI)
      │   ├─ Files.kt          kinds, MediaStore library, share, save, ranges
      │   ├─ Prefs.kt          DataStore settings / recents / stars
      │   ├─ PdfSource.kt      PdfRenderer wrapper, outline, highlighted search
      │   ├─ PdfOps.kt         all PDF operations (merge … annotate)
      │   ├─ ImageProc.kt      decode, rotate, warp, filters
      │   ├─ Detector.kt       OpenCV edge detection + clean-paper filters
      │   └─ Handoff.kt        Continue On payload
      ├─ office/                                format codecs (pure Kotlin)
      │   ├─ Xml.kt            small DOM + zip helpers
      │   ├─ Docx.kt · Rtf.kt · Odf.kt          documents (rich-text model `Para`/`Run`)
      │   ├─ Pptx.kt           slides model, in-place PptxDoc editor, renderer, writer
      │   ├─ Xlsx.kt           sheets, formula engine, xlsx / csv
      │   ├─ Legacy.kt         OLE2 reader + .doc / .xls / .ppt extraction
      │   └─ Formats.kt        extension → codec dispatch
      └─ ui/                                    Compose screens
          ├─ theme/            colour, type, shape, motion
          ├─ AppNav.kt · Shell.kt · Adaptive.kt  navigation, pill / rail, window info
          ├─ Home.kt · Tools.kt · SettingsScreen.kt · Onboarding.kt
          ├─ PdfViewer.kt · PageOrganizer.kt · Annotate.kt
          ├─ Scan.kt · ScanEdit.kt                camera + review / export
          ├─ WordScreen.kt · DeckScreen.kt · SheetScreen.kt · ImageScreen.kt
          └─ Components.kt · HandoffEffect.kt
```

Data flow: UI → `core` / `office` (pure functions on streams) → MediaStore / SAF. Heavy work runs on `Dispatchers.IO` / `Default`; the UI holds state in Compose state objects (`Para`, `Sheet`, `BSlide`, `ScanPage`).

## 6. What could be rebuilt in Rust

Rust fits best where the code is **pure data transformation with no Android API**: parsing, serialising and number-crunching. Call it from Kotlin through UniFFI (or JNI) built with `cargo-ndk`; UI, camera, permissions, MediaStore and Compose stay in Kotlin.

| Area (today) | Rust candidate | Fit | Notes |
|---|---|---|---|
| `office/` codecs: docx, odt, rtf, xlsx, ods, pptx, CSV | `zip`, `quick-xml`, `calamine` (xls / xlsx / ods readers), `docx-rs`, `umya-spreadsheet` | **High** | Biggest win: faster, memory-safe parsing of large / hostile files; shareable with a desktop build |
| Legacy `.doc` `.xls` `.ppt` readers | `calamine` (xls), `cfb` crate for OLE2 | **High** | Replace the hand-written binary parsers with maintained ones |
| Formula engine (`Xlsx.kt`) | `formulas` / custom `nom` parser | **High** | Self-contained, easy to test, easy to extend |
| Rich-text run operations (`Runs`) | plain Rust module | Medium | Small, but benefits from shared tests |
| PDF edit operations (`PdfOps`) | `lopdf` (structure), `pdf-writer`, `printpdf` | Medium | Replaces PDFBox-Android; rendering is the hard part (below) |
| PDF rendering | `pdfium-render` (binds PDFium) | Medium | Would replace `PdfRenderer` and give text-extraction + rendering in one engine; adds a native PDFium binary |
| Image filters and detection (`Detector`, `ImageProc`) | `image`, `imageproc`, or `opencv` crate | Medium | Could drop the large OpenCV AAR by re-implementing the few operations used (Canny, contours, threshold, divide) |
| OCR | `ocrs` (ONNX) or Tesseract bindings | Low–Medium | ML Kit is smaller and better today; a Rust OCR only pays off for a cross-platform product |
| Barcode / QR (not built yet) | `rxing` | High | Natural future feature |
| Compose UI, CameraX, MediaStore, permissions, handoff | — | **Keep in Kotlin** | Platform APIs; a Rust UI would lose Material 3 / accessibility |

**Suggested order:** (1) spreadsheet engine + xlsx / ods / csv (clear boundary, easy tests) → (2) docx / odt / rtf → (3) legacy readers via `calamine` / `cfb` → (4) PDF structure operations → (5) rendering and image processing only if you want one engine across Android and desktop.

**Costs to weigh:** a second toolchain (Rust + NDK) in CI, per-ABI native binaries (+ a few MB), a UniFFI layer to maintain, and debugging across the language boundary. The payoff is highest if the same core will also power a desktop or web build.

## Build log
- Round 1 compile fixes: RenderingMode.NEITHER (invisible OCR text), Legacy slide list add, AppNav/Home missing imports (icons, padding, background), ImageScreen pinch width taken from BoxWithConstraints constraints. Next: rebuild and paste any further errors.
- Round 2: build OK. Warnings fixed (Legacy). Pill nav now overlays content (no bottom-bar box; PillClearance in Shell.kt). abiFilters default arm64-v8a,x86_64 (-Pabis=... to override), compressed native libs. local.properties holds sdk.dir (gitignored).
- Round 3: Home redesigned (single scrolling grid: flat search, 4 quick-action tiles, borderless rows, Modifier.bouncy in Components.kt). Pill nav restyled after the Expressive reference: light surfaceContainerHighest pill, selected item expands with label, bouncy press + haptics. Uncompiled.
- Round 4 responsive: WinInfo.shortH (<480dp tall) -> small pinned top bar on Home; pill shows labels only >=360dp wide; search/quick actions capped width on medium; PDF outline sheet height scales with window. Uncompiled.
- Round 5: R8 rules extended (OpenCV JNI keep, ML Kit/PDFBox dontwarn, line numbers). Release build still unverified: run assembleRelease and paste any "Missing class" output (build/outputs/mapping/release/missing_rules.txt).
- Round 6: unit tests added (app/src/test: SheetTest formula/CSV/shift, DocTest runs/RTF; run `./gradlew testFossDebugUnitTest`, unverified). Product flavors foss/play: ML Kit only in play (src/play/.../ui/Ocr.kt); foss has OCR stubs and OCR_AVAILABLE=false hides OCR UI. F-Droid files: LICENSE (Apache-2.0), fastlane metadata, metadata/*.yml recipe, docs/FDROID.md. Build variants are now fossDebug/playDebug.
- Round 7: xls formulas: Legacy.decodeXlsFormula turns BIFF8 ptg tokens (refs, ranges, + - * / ^ & comparisons, SUM/AVERAGE/MIN/MAX/COUNT/IF/ROUND/etc.) into live formulas; shared/3-D/array/unknown-function formulas keep the cached value. Tests in LegacyFormulaTest (unrun).
- Round 8: .doc now keeps bold/italic/underline (CHPX FKP sprms mapped through the piece table, Legacy.docCharFlags). Not done: headings/paragraph styles/alignment (need STSH+PAPX) and .ppt text styling (StyleTextPropAtom). Needs testing on real .doc files.
- Round 9: .odp edited in place (office/Odp.kt OdpDoc; DeckDoc interface shared with PptxDoc; Odf.toMixedXml/writeOdfPackage keep mimetype STORED first). Text, move, duplicate, delete only; unverified on real odp files (LibreOffice/others), check it re-opens.
- Round 10: PDF form filling (PdfOps.formFields/fillForm via PDFBox AcroForm; ui/FormScreen; "Fill form" in Tools and the PDF tools sheet). Text, check box, radio, drop-down; optional flatten. Unverified on real forms; XFA-only forms and non-Latin text are not handled (needAppearances fallback).
- Round 11: signature images in Draw & sign: pick a photo/PNG, background made transparent (loadSignature), drag + pinch to place, burned in with LosslessFactory (PdfOps.annotate(stamps)). Only the most recently added image on a page stays movable; remove/re-add to change. Unverified.
- Round 12: Redact tool (ui/Redact.kt, PdfOps.redact): draw boxes; affected pages are replaced by flat 200-dpi JPEG pages with the boxes burned in (content truly removed); forms flattened/dropped; bookmarks and document metadata are NOT scrubbed. Unverified.
- Round 13: document editor tables + pictures. Model: Para.image (ImageBlock) / Para.table (TableData). docx read+write (w:tbl, w:drawing, media parts, rels), PDF export, markdown pipe tables; txt/odt/rtf flatten tables to tab-separated text and drop pictures (toast on save). UI: Insert menu (Picture/Table), DocBlocks.kt. Tests: TableTest. Unverified on real docx files with images/tables.
- Round 14: sheets: cell formatting (bold/italic/align/number format/fill, applies to cell, column or row; stored in xlsx styles.xml and read back) and charts (column/line/pie from a range; drawn in-app, written as native xlsx charts and re-read; unsupported chart kinds in loaded files are dropped on save). Fixed DeckDoc interface override mistake, state-based Slider (ExSlider), navigation shell hoisted above NavHost with directional transitions, assembleAllDebug/assembleAllRelease build both flavours.
- Round 15: pptx pictures and shapes (PptxDoc.addPicture/addShape/updateObject/removeObject; shapes named "Documents …" so they stay editable after reopening; rect/rounded/ellipse/triangle/arrow/star rendered in preview + PDF export; editor panel in DeckScreen). odp does not support objects yet. Unverified on real decks; orphaned media is left in the package when a picture is deleted.
- Round 16: localisation + accessibility. 175 UI strings (Text("…") and icon descriptions) moved to res/values/strings.xml with a Hindi translation (res/values-hi, machine-written: needs a native review); per-app language (generateLocaleConfig + Settings > Language on Android 13+). (Round 17 externalised the rest.) A11y: onClickLabel on page/bookmark/outline/cell rows, larger colour swatches; no IconButton without a description found.
- Round 17: remaining user-visible strings externalised (toasts, templates, option lists, plurals): ~250 strings + 7 plurals, all with Hindi. Intentionally left in code: animation labels, file extensions, "Series N" in chart data, "Documents/…" paths, number-only labels. Resource check script found no missing/unused names and matching format args.
- Round 18: non-Latin OCR (play flavour): ML Kit Devanagari/Chinese/Japanese/Korean bundled models, script chosen in Settings > Text recognition; searchable PDFs write an invisible Unicode text layer without embedding a font (core/OcrText.kt: Identity-H non-embedded Type0 font + ToUnicode CMap, render mode 3, horizontal scaling to the line width). Latin lines still use Helvetica. Play APK grows by the extra models. Unverified in real viewers; vertical text and right-to-left scripts are not handled.
- Round 19: odp pictures and shapes (OdpDoc.addPicture/addShape/updateObject/removeObject; draw:frame + draw:image with Pictures/ entry and manifest line; draw:custom-shape with an automatic graphic style; rendered in preview). Same editor panel as pptx; only objects added here ("Documents …") are editable. Unverified in LibreOffice.
- Round 20 (build fixes from the Studio log): ExSlider back to the value-based Slider with @Suppress (SliderState API differs in 1.5.0-rc01); stringResource calls moved out of non-composable lambdas (Home names list, PageModes now resource ids, ClipData labels reverted to literals); added imports (prefs, drawText, clip). AGP 9.5.1 was already in use.
- Round 21: first successful foss debug build confirmed by the user. Fixed last two warnings (OcrText raw commands via bytes, Pptx safe call); AGP bumped to 9.5.2 (user request; if sync cannot resolve it, fall back to 9.5.1).
- Round 22: Rust core started (rust/: documents-core spreadsheet engine port with no dependencies, documents-ffi UniFFI wrapper, uniffi-bindgen). 17 Rust tests pass on the host (`cargo test --workspace`, Rust >= 1.85); release .so is ~0.5 MB per ABI. Kotlin bindings generate (package documents.core). Opt-in Android wiring: `-PuseRust` runs rust/build-android.sh (cargo-ndk) and adds src/rust/kotlin glue (RustCore.parity compares both engines) + JNA. NOT yet verified: the Android cross-build and on-device loading. The app does not call the native engine yet. Also fixed a wrong Kotlin test expectation found by the Rust port (COUNT over A1:B3 is 6).
- Round 23: Rust CSV codec (core/src/csv.rs, FFI readCsv/toCsv) and a shared case file rust/testdata/engine_cases.tsv run by both the Rust test and Kotlin SharedCasesTest (60 cases; Rust passes, Kotlin unrun). Rust: 24+ tests green on the host.
- Round 24: Rust XLSX codec (core/src/xlsx.rs + xml.rs; FFI readXlsx/writeXlsx, formats, charts). 40 Rust tests green; cross-checked with openpyxl both ways (cells, formulas, styles, unicode, charts). Found and fixed in both Rust and Kotlin: chart readers now match element names without namespace prefix (openpyxl writes charts with a default namespace). Release library ~1 MB per ABI. Build fix: the -PuseRust Gradle block moved into app/build.gradle.kts (apply(from=) could not see AGP types); users need a full JDK (javac) for terminal Gradle runs.
- Round 24b: build-android.sh now generates bindings from an unstripped host build (UniFFI library mode silently emits nothing for stripped release libraries) and fails if the Kotlin file is missing.
- Round 25: user confirmed testFossDebugUnitTest passes (after installing a full JDK and stopping the daemon) and that -PuseRust reaches buildRustCore. build-android.sh now checks cargo/rustup/Rust 1.85/cargo-ndk/NDK/targets with clear messages and reads the SDK from local.properties. Next on the user side: install rustup, targets, cargo-ndk and the NDK, then run assembleFossDebug -PuseRust.
- Round 26: user has rustup 1.100, Android targets and cargo-ndk 4.1.2; build-android.sh now resolves the NDK folder itself (newest <sdk>/ndk/<ver> with toolchains/llvm) and exports ANDROID_NDK_HOME, because cargo-ndk 4 reported "Could not find any NDK" when only the SDK was given.
- Round 27: Rust ODS codec (rust/core/src/ods.rs, FFI readOds/writeOds; xml::Node keeps ordered mixed content). Reads LibreOffice-style files (automatic styles, repeated rows/cells, covered cells, header-rows, spans/spaces/tabs, date and currency cells) and keeps cell formats; writes a valid package (mimetype STORED first) with compact empty runs. 7 new tests in core/tests/ods.rs, 45 Rust tests green; output cross-read with odfpy and pandas. Not verified: opening in LibreOffice/Collabora, the Android cross-build, and the app does not call it yet (Kotlin Odf is unchanged).
- Round 28: Rust imaging module (rust/core/src/imaging/, FFI detectPage/detectPageFrame/enhanceColor/cleanPaper) = the OpenCV calls of Detector.kt, ported. testdata/imaging_parity.py compares against real OpenCV 5.0: filters, contours, Otsu and the full quad search identical, corner difference 0 px. 56 Rust tests green. NOT wired into Kotlin yet (Detector.kt still uses OpenCV); nothing run on a device or cross-compiled for Android. Dropping `org.opencv:opencv` needs the Rust library to be on by default and a Kotlin switch in Detector.kt (Bitmap <-> RGBA ByteArray), plus a check of the APK size with APK Analyzer before and after.
- Round 29: Detector.kt now prefers the Rust imaging core. New core/ScanBackend.kt (interface + FrameResult in main); src/rust/kotlin/.../core/RustScan.kt implements it with the UniFFI functions detectPage / detectPageFrame / enhanceColor / cleanPaper (only compiled with -PuseRust). Detector finds RustScan by class name (Class.forName), so main compiles without it; any Throwable from the native call drops the backend for the session and the OpenCV path runs instead. OpenCV is still a dependency (fallback). proguard-rules.pro: keep JNA, documents.core.** and RustScan. Bitmap <-> RGBA via copyPixelsToBuffer / copyPixelsFromBuffer. Unverified: Kotlin compile (UniFFI names assumed: UInt for u32, List<Float>? for Option<Vec<f32>>, record FrameDetection), loading on a device, R8, memory use on 12 MP photos (48 MB RGBA array, copied twice).
- Round 30: Rust PDF module (rust/core/src/pdf.rs on lopdf 0.42; FFI pdfMerge / pdfOrganize / pdfRotateAll / ScanPdfBuilder, path based). Replaces PDFBox for merge, organise/subset/rotate and the scanner's PDF writer (JPEG pages + searchable text layer, Latin and Unicode). Verified here with pypdf strict, pikepdf, reportlab and object-stream inputs; 65 Rust tests green; stripped host library 1.7 MB. Kotlin: core/PdfBackend.kt (interface), src/rust/.../RustPdf.kt, PdfOps tries the native path first and falls back to PDFBox (encrypted files, any failure); new PdfOps.writeScanPdf used by ScanEdit and imagesToPdf. Unverified: Kotlin compile (UniFFI names ScanPdfBuilder(), addJpegPage, pdfMerge...), Android cross-build of lopdf, behaviour on real-world PDFs from phones/printers/Office, size of the APK. Still PDFBox-only: protect/unlock, text extraction, outline, forms, annotate, redact, watermark, page numbers, compress.
- Round 31: Rust watermark and page numbers (pdf::watermark / page_numbers; FFI pdfWatermark / pdfPageNumbers; PdfBackend + RustPdf + PdfOps hooked, PDFBox fallback). Existing content is wrapped in q/Q and resources are merged (Resources inherited or indirect are flattened). Improvement over the PDFBox code: a media box with a non-zero origin is respected. Non-Latin watermark text becomes '?' (Helvetica cannot draw it; PDFBox threw). Verified with PyMuPDF (text extraction, rendered pixels, visual check), pypdf and pikepdf on reportlab and object-stream inputs; 66 Rust tests. Unverified on Android as before.
- Round 32: Rust annotate (strokes with per-opacity ExtGState, RGBA stamps as Flate image + SMask) and redaction page replacement (pdf::annotate / replace_pages_with_jpegs; FFI pdfAnnotate / pdfRedact; PdfBackend.annotate/redact + RawStamp, RustPdf, PdfOps hooked with PDFBox fallback). Redaction rewrites the page under the SAME object number (links and bookmarks keep working, and nothing of the old content, annotations or widgets stays in the file; the PDFBox version could keep removed pages alive through bookmarks); the AcroForm is removed (PDFBox flattened it). Overlays share one helper (overlay_pages). Verified: tests (text of a redacted page absent from the file bytes), PyMuPDF render of strokes/highlighter/stamp, outline preserved, pikepdf opens. 68 Rust tests. Unverified on Android as before. Redaction does not scrub document metadata or XMP.
- Round 33: Rust protect (AES-128, one password for user and owner, all permissions allowed, as the PDFBox code did) and unlock (pdf::protect / unlock; FFI pdfProtect / pdfUnlock; PdfBackend, RustPdf, PdfOps hooked, wrong password falls back to PDFBox so the existing exception handling still triggers). Encrypted inputs are now opened by every Rust operation (empty password for owner-only files). Verified against pikepdf-made RC4-40, RC4-128, AES-128, AES-256 (R6), owner-only and encrypted object-stream files, and our output opens in pikepdf and PyMuPDF. 69 Rust tests.
- Round 34: Rust embedded-image editor for compress (pdf::PdfImages: finds image XObjects through pages and nested forms, reads raw samples through Flate/LZW/ASCII85 + PNG predictors or the JPEG file (also JPEG wrapped in ASCII85/Flate), swaps an image for a JPEG in place; images with masks/SMask/Decode/indexed/CMYK colour are flagged not recompressible). FFI PdfImageEditor; Kotlin ImageEditor / PdfImage in PdfBackend, RustPdf, and PdfOps.compress uses it with the same skip rules as before while decoding, scaling and JPEG encoding stay on Android's BitmapFactory (no image crates in Rust, smaller library). The flatten branch of compress now uses writeScanPdf (native when present). Verified on a reportlab PDF (PNG gray + RGB and an ASCII85-wrapped JPEG): pixels identical to PIL's, text kept, PyMuPDF reads the swapped file. 71 Rust tests. Unverified on Android: Kotlin compile, BitmapFactory decode of the extracted JPEGs, memory on large scans. Remaining PDFBox: text extraction and search hit boxes (HitStripper), forms, outline reading, toImages uses PdfRenderer already.
- Round 35: Rust bookmark reader (pdf::outline: /Outlines tree, UTF-16BE/UTF-8/PDFDocEncoding titles, /Dest arrays, GoTo actions, named destinations from /Dests and the /Names tree, loop and size guards) with FFI pdfOutline, PdfBackend.outline, RustPdf and the pdfOutline() fallback pattern. PdfSource.decrypt (open with a password) now tries the native unlock first. PdfOps.viaNative/nativePdf are internal so PdfSource can use them. Verified with a pikepdf-built outline (nesting, action, named dest, Unicode title, dangling target). 72 Rust tests. Still PDFBox only: forms (read and fill + appearance streams), text extraction and search hit boxes, PDFBox resource loader init in VofficeApp.
- Round 36: Rust text engine for search (rust/core/src/pdf_text.rs; pdf::search / pages_text; FFI pdfSearch; PdfBackend.search, RustPdf, pdfSearchHits tries native first). A content-stream interpreter (q/Q/cm, BT/ET, Tf Tc Tw Tz TL Ts, Td TD Tm T* Tj TJ ' ", form XObjects), font decoding (ToUnicode bfchar/bfrange incl. arrays, WinAnsi/MacRoman + Differences with glyph names, composite fonts with /W and /DW, standard-14 widths for Helvetica/Times/Courier, Type3 widths), per-character boxes in the page as displayed (CropBox, /Rotate applied), spaces and line breaks inferred along each glyph's own writing direction. Case-insensitive search, whitespace in the query normalised, matches may span inferred spaces and lines (one box per line). Compared with PyMuPDF on reportlab output (Helvetica, Times, Courier, bold, embedded Vera TrueType, char/word spacing, rotated text, 90/270 degree pages, object streams): every test word found, boxes overlap PyMuPDF's with mean IoU 0.75 (my boxes are 1.0 em high). 78 Rust tests. Limits: no CMaps other than Identity for composite fonts, no vertical writing, Type3 glyph names, ligature/ActualText handling, no reading-order sorting (content-stream order, as PDFBox's default). Unverified on Android and on real-world PDFs (Word/LaTeX/InDesign exports, scanned OCR layers from other tools). Remaining PDFBox: forms (read + fill + appearances), PDFBox init.
- Round 37: Rust AcroForm engine (rust/core/src/pdf_forms.rs; pdf::overlay_pages split into overlay_doc for in-place use). read_fields (field tree with inherited FT/Ff/V/DA/Q/Opt, text/check/radio/choice, push buttons and signatures skipped, page of the first widget), fill (text and choice appearances drawn in Helvetica with DA colour/size, auto font size, alignment, multi-line wrapping, MK background and border; check/radio set /V and /AS; invalid choice or radio value and non-WinAnsi text are reported as skipped; NeedAppearances set only when something was skipped) and flatten (widget normal appearances placed with the spec's BBox/Matrix-to-Rect mapping, hidden widgets skipped, widgets and AcroForm removed). FFI pdfFormFields / pdfFillForm; PdfBackend.formFields/fillForm; PdfOps tries native when no password is given. Checked against PyMuPDF on a reportlab form (values read back, flattened text extracted, render looks right). 83 Rust tests. Limits: list boxes draw only the selected entry, comb/password/rich-text/rotated (MK /R) fields are drawn as plain text, no JavaScript calculations, the font is always Helvetica even if the DA names another. With this, PDFBox is only used as the fallback path.
- Round 38 (first build logs from the user): `./gradlew assembleFossDebug -PuseRust` cross-compiled the whole Rust core (incl. lopdf, aes, flate2) for arm64-v8a and x86_64 with NDK 30.0.16248370; the task then failed with exit 2 and no message: in build-android.sh `lib="$(ls a b | head)"` returns 2 under `set -o pipefail` when the .dylib name does not exist. Replaced by a loop that picks the first existing file and a clear error. Studio's Kotlin compile (non-Rust build) failed in ScanEdit.kt:141 "Suspension functions can only be called within coroutine body": ocrLines is suspend and I called it inside the non-suspend lambda of PdfOps.writeScanPdf. writeScanPdf is now `internal inline` (so the lambda may suspend when the caller is a coroutine; imagesToPdf, called from non-suspend Tools.execute, still passes a plain lambda). Lesson: I assumed ocrLines was not suspend; check signatures before moving code into lambdas.
- Round 39 (second build log from the user): the foss build WITHOUT -PuseRust succeeded in Studio (ScanEdit fix confirmed). With -PuseRust the cross-build, JNI copy and binding generation all worked; Kotlin then failed with "Conflicting declarations: val message" in the generated documents_ffi.kt because CoreError::Invalid { message } generated `class Invalid(val message: String)`, which hides Throwable.message. CoreError is now `#[uniffi(flat_error)]`, so Kotlin gets `class Invalid(message: String) : CoreException(message)` and the text is the exception message. Regenerated the bindings here and checked every name and type that RustScan.kt / RustPdf.kt use (UInt sizes, List<Float>? corners, record field names, ScanPdfBuilder(), PdfImageEditor.open(), CoreException) against the generated file: they match. Gradle wrapper 9.9.1 -> 9.9.2 and AGP 9.5.2 -> 9.5.3 (user request; fall back to 9.5.2 if sync cannot resolve it). Still never run on a device.

## Rust migration map (what is left in Kotlin, by area)
Kotlin size today: office/ 2,231 lines (Docx 376, Rtf 97, Odf 270, Odp 163, Pptx 438, Xlsx 450 incl. the sheet engine glue, Legacy 335, Formats/Xml 102), core/ 1,456 lines (PdfOps 500, Files 209, Detector 177, PdfSource 181, ImageProc 101, OcrText 89), the rest is UI.
- Done in Rust (with fallbacks still in Kotlin): scanner detection and filters (OpenCV), every PDF operation (PDFBox), CSV/XLSX/ODS codecs and the spreadsheet engine.
- Not yet wired: the Rust spreadsheet engine + XLSX/ODS/CSV codecs (the app still uses the Kotlin ones; RustCore.parity exists).
- Not yet ported: docx / odt / rtf (Docx.kt, Odf.kt, Rtf.kt), pptx / odp (Pptx.kt, Odp.kt), legacy .doc/.xls/.ppt (Legacy.kt, OLE2), perspective warp / crop / rotate (ImageProc.kt, uses android Bitmap and Matrix), the OCR text layer for PDFs is already Rust (ScanPdf).
- Cannot or should not move: Compose UI, CameraX, AndroidX, PdfRenderer (OS), BitmapFactory/HEIC decoding (OS), ML Kit OCR (proprietary, play only; a Rust OCR such as ocrs would need roughly 10 MB of bundled models and covers Latin only).
- Size: the Kotlin office codecs are small app code, so porting them mainly buys speed, memory and one tested implementation, not APK size. The big size items are the external libraries: OpenCV and PDFBox-Android (both now have Rust replacements, to be deleted after the device check), ML Kit (play flavour only), Compose/material-icons (R8 trims), CameraX, JNA (new, small). Measure with APK Analyzer before and after.
- Suggested order: (1) device-check the Rust paths, then delete OpenCV and PDFBox fallbacks and make Rust the default build; (2) switch Sheets to the native engine and codecs; (3) docx/odt/rtf; (4) pptx/odp; (5) legacy readers; (6) perspective warp.
- Round 40: the user's `./gradlew assembleFossDebug -PuseRust` BUILT SUCCESSFULLY (10m41s with both ABIs from scratch; one harmless "Redundant call of conversion method" warning in the generated documents_ffi.kt). First time Rust + Kotlin glue compile together. Per-ABI APKs requested: app/build.gradle.kts now has `splits { abi }` (default ABIs arm64-v8a, armeabi-v7a, x86_64, x86 plus a universal APK) instead of ndk.abiFilters; properties -Pabis=..., -Puniversal=false, -Psplits=false (single APK with the selected ABIs; the F-Droid recipe passes splits=false via gradleprops). versionCode per APK = base*10 + (armeabi-v7a 1, arm64-v8a 2, x86 3, x86_64 4, universal 0) through androidComponents.onVariants (only when splitting). build-android.sh defaults to all four ABIs and runs `rustup target add` for missing targets. Checked here that the Rust core type-checks for armv7-linux-androideabi and i686-linux-android (cargo check). Not verified: the AGP 9.5.3 splits/versionCode DSL (compile of the build script), a four-ABI Rust build on the user's machine (about 5 minutes the first time), the unit sizes per APK.
- Round 41: (a) The user's Studio runs of assemblePlayRelease / assembleFossRelease failed only with "No cached version ... available for offline mode" (ML Kit, compose-group-mapping, lint-gradle): Gradle is in OFFLINE mode in Studio (Gradle tool window > Toggle Offline Mode / Settings > Build Tools > Gradle). Not a code problem; the foss release got through minifyFossReleaseWithR8 and resource shrinking before the offline resolution failures, so the R8 rules are at least accepted. (b) Scanner: ScanQuality (Standard / High (default) / Maximum) in Prefs and Settings; camera photo size (about 12 MP / largest / full sensor via ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE), JPEG quality 100, and the saved PDF decodes pages at 2200 / 3200 / 4096 px with JPEG 0.85 / 0.92 / 0.95 (ScanEdit). Lens picker (ui/ScanLens.kt): one chip per distinct physical back camera when the device exposes them (focal length from Camera2 characteristics, labelled relative to the main lens, e.g. 0.5x / 1x / 3x), otherwise zoom stops 0.5x(min) / 1x / 2x / 3x / 5x of the logical camera; the camera is rebound when quality or lens changes and falls back to the default back camera if a combination is refused. (c) Desktop: core/Device.kt treats FEATURE_PC and ChromeOS (org.chromium.arc) as desktop; there the scanner is hidden (nav item, Files quick action, Tools hero, create sheet row, image screen scan button, empty-state text) through LocalScanEnabled unless Settings > "Scanning on this computer" is on (that switch only appears on desktop devices). Phones in a desktop mode (DeX etc.) are not detected as desktops. Unverified: Kotlin compile of all of this (CameraX 1.6 names assumed: ResolutionSelector, ResolutionStrategy, Camera2CameraInfo, CameraInfo.lensFacing), behaviour on real devices (many phones do not expose physical lenses to third-party apps; the zoom stops then switch lens inside the logical camera), memory at Maximum.
- Round 42 (user: "disable whatever is ported and keep only rust", APK naming): (a) Logs: Play debug failed in Tools.kt:92 (@Composable `LocalScanEnabled.current` read inside a LazyGridScope lambda; now read once in ToolsScreen as `scanEnabled`); a later Play release build SUCCEEDED (R8 and lint-vital included, 8m11s); warning "@OptIn has no effect" on ExperimentalCamera2Interop in ScanLens.kt is harmless. (b) The Rust core is now the only implementation: removed pdfbox-android and opencv dependencies, their ProGuard rules, PDFBoxResourceLoader.init, OcrText.kt (+ its unit test), the reflection lookups, every PDFBox/OpenCV fallback. PdfOps.kt is rewritten (about 190 lines, was 500): scratch copy -> RustPdf -> result; formFields/fillForm/organize/subset/text take a password and unlock to a scratch copy first. New FFI pdfText(input, password) for the Text tool (replaces PDFTextStripper; text is in content-stream order, no layout analysis). PdfSource.decrypt maps "Incorrect password" to WrongPassword; outline and search call RustPdf directly; Detector.kt is a thin bitmap<->RGBA wrapper over RustScan (null on failure, ImageProc keeps its colour-matrix fallback). Tools.kt split/extract/delete use pdfPageCount + PdfOps.subset; password errors are recognised by PasswordRequired or the message "password protected". The Gradle Rust block is unconditional (no -PuseRust). (c) APK naming: NameApksTask (official BuiltArtifactsLoader API) copies APKs to app/build/outputs/named/<variant>/ as Documents-v1.1.0[-play]-<arm64-v8a|armeabi-v7a|x64|x86|universal>[-debug].apk, finalizing every assemble task; appVersion is one constant in app/build.gradle.kts. (d) 83 Rust tests green. Unverified: Kotlin compile of all of this, NameApksTask on AGP 9.5.3, the F-Droid recipe (Rust toolchain on their build server, noted as untested), behaviour of every PDF screen on a device. Still Kotlin by design or not yet ported: see README of rust/ ("What is in Rust and what is left").
- Round 43 (first build in the authoring environment; Android SDK + NDK installed there). (a) Build: foss and play, debug and release (R8), all compile; the foss build was broken by round 42 (OcrScript lived in the deleted OcrText.kt; now core/OcrScript.kt). Release APK arm64-v8a 6.8 MB (debug 83 MB, mostly unshrunk dex); R8 keeps the UniFFI symbol names, UniffiLib, JNA and libdocuments_ffi.so (checked with dexdump). (b) Data safety: writeBack serialises to a scratch file before truncating the original (an exception while encoding used to leave the user's file truncated); gallery saves use IS_PENDING and clean up. (c) Hostile files: readZip reads with a bounded buffer (zip bombs), caps total size and entry count, and no longer silently drops big entries (the in-place deck editors would have saved a package without them); the OLE2 reader validates sector sizes, visits each sector once (a cyclic FAT chain used to make it write up to 4 GB), bounds-checks header reads, and .doc text is capped; damaged legacy files show one readable message. HostileInputTest covers these. (d) Memory: intermediate bitmaps recycled in the scan pipeline, PDF to images and compress. (e) MainActivity: no blocking DataStore read on the main thread (the splash waits), and the launch intent is not replayed after recreation (it reopened the file on top). (f) PdfSource.close takes the render lock (leaving a PDF mid-render could crash). (g) Sheets: XLSX / ODS / CSV now go through the Rust codecs (RustCore conversion; Kotlin codecs deleted, about 320 lines); NativeSheetTest runs the glue against the real host library (found and fixed a name-order bug and an accidental self-recursion before they shipped). (h) Formula engine bug in both engines: cycles were detected by depth 40, so running totals longer than 40 rows showed #CIRC!; now memoised evaluation with real cycle detection, shared cases added; host benchmark per screen of cells 16.8 ms -> 0.11 ms. (i) UI: every colour role set in the static schemes (snackbars, error containers and fixed roles were baseline purple), all role pairs WCAG AA; pill navigation uses localised labels, Tab semantics in a selectable group, a ripple as keyboard focus indicator, motion-scheme springs and no bounce with animations off; 174 more strings + 3 plurals externalised with Hindi (machine-written, needs a native review); readable text on dark cell fills. Tests: 58 JVM tests (incl. native), 85 Rust tests. Not verified: anything on a device.
- Round 44 (files that would not open, visual check, redesign). (a) Root cause of "presentations refuse to open": android.util.Xml.newPullParser() turns XML namespace processing on, so every element lost its prefix (sldId instead of p:sldId) and all OOXML/ODF lookups found nothing: .pptx/.odp failed with "no slides" and .docx/.odt opened EMPTY. Namespaces (and DOCTYPE processing) are now off. (b) A corpus of 19 real files (python-docx/pptx/openpyxl, reportlab, LibreOffice and LibreOffice round trips; app/src/test/resources/corpus) runs through the same code as the screens under Robolectric (CorpusTest), with per-format assertions. (c) Slides: new PptxReader follows slide -> layout -> master -> theme (positions, sizes, alignment, anchoring, bullets and numbering per level, theme colours with lumMod/tint, backgrounds, master artwork, groups, tables, charts from cached values); new OdpReader uses the slide masters' page size (it took the A4 handout layout) and the full ODF style chain, list levels, text in shapes, gradients, tables and embedded charts; .ppt reads slide text from the slide drawings via the persist directory. Renders compared with LibreOffice's (SlideRenders, -Pshots). (d) Documents: .docx lists via numbering.xml and list styles; .odt tables, pictures, style lineage, numbered lists; .rtf list labels and tables; .md inline formatting, pipe tables, blank-line blocks (writer keeps them). (e) Files are recognised by content (Formats.detect: magic bytes, ODF mimetype, OOXML content types, OLE2 streams): no extension, wrong extension, octet-stream, .docm/.dotx/.pptm/.ppsx/.potx/.xlsm/.xltx/.tsv; macro/template variants and mislabelled files open as an editable copy; intent filters and "Share to Documents" accept all of them. (f) Screens are rendered on the JVM (Roborazzi; ./gradlew testFossDebugUnitTest -Pshots writes app/build/outputs/roborazzi) on a phone and a tablet, light and dark. (g) Redesign: Home with real content previews (Previews.kt), a "Jump back in" carousel, date groups, honest quick actions (Edit opened Tools; Create duplicated +), full-width tablet list; decks read as a full-width slide scroll on phones; the document toolbar only while typing (EditorBehaviourTest), Save only with changes; legacy files keep their name and are not marked unsaved on open; tools as a two-column grid; settings labels no longer truncate. Tests: 128 JVM (incl. native and screenshots), 85 Rust. Still not run on a real device.
- Round 45 (documents look like the file). Model: Run size / colour / font / strikethrough; Para style id, spacing, line spacing, indents, page break; DocLooks (looks per style id of the file and per app style) and PageSetup (office/DocLook.kt). Readers: DOCX theme fonts, docDefaults, basedOn chains, character styles, pBdr rule, contextual spacing, sectPr; ODT default style, parent chain, font faces, % sizes, border rule, break-before, page layout, span size/colour/font; RTF font and colour tables, sizes, spacing, indents, \page/\pagebb, embedded PNG/JPEG pictures. Viewer (ui/DocPaper.kt, WordScreen): white pages with the document's margins and ink, fonts mapped to serif / sans / mono, sizes and colours, Word spacing rules, title rule, page gaps at page breaks, Word-like table grid and square pictures; phones reflow at a readable scale (body text >= ~14.5 sp), wide windows show the true page; soft line breaks from the file no longer split a paragraph on the first keystroke. Writers: DOCX and ODT keep the looks (ODT also tables and pictures, which used to be dropped); PDF export uses the document's page and looks and splits paragraphs across pages line by line. Checked: CorpusTest (looks per format, docx/odt/rtf -> docx/odt round trips), saved files rendered in LibreOffice match the original, DocPdfRenders draws the export pages. Limits: no automatic pagination on screen (pages break only where the file has a page break), fonts the device does not have are drawn with the closest family, headers/footers/footnotes/columns/text boxes are not shown, .doc files keep only bold/italic/underline. Tests: 131 JVM, 85 Rust.
- Round 46 (test everything; see TESTING.md). New suites: PdfFeaturesTest (17, every PDF tool, 34 output PDFs checked by pikepdf + pypdf), EditingFeaturesTest (20, slides / sheets / documents editing and every writer, 29 saved files opened by LibreOffice), ScannerFeaturesTest (6), ScreenFlowsTest (10), JourneysTest (4); Android lint now part of the check (0 errors). Bugs found and fixed: crashes on Android 10-12 on every file open (InputStream.readNBytes is API 33) and on Android 10-14 in .xls formulas and page-organizer undo (List.removeLast compiles to a Java 21 method, API 35); intent filters with upper-case MIME types never matched (.docm/.pptm/.xlsm); inserting / deleting rows and columns did not move formula references and sorting moved values without their formulas and formats and compared formula text (fixed in both engines, parity test added); replacing text lost its formatting; Rotate defaulted to 180 degrees; RTF lists written as text; Markdown characters not escaped; a picture added to a slide was not drawn until reopening; ODP objects sized on the notes page. UniFFI android_cleaner on; uniffi.toml is a build input. Tests: 168 JVM, 86 Rust. Not testable here: PdfRenderer / PdfDocument, camera, OCR, system pickers, dialogs with text fields (Robolectric), device performance.
- Round 47 (renamed to Voffice). Name Voffice; applicationId, namespace and Kotlin package in.visheshraghuvanshi.voffice in every source set (main, foss, play, rust, test); app class VofficeApp, VofficeTheme / Theme.Voffice; files saved in Documents/Voffice and Pictures/Voffice; APKs named Voffice-v<version>-<abi>.apk; F-Droid recipe metadata/in.visheshraghuvanshi.voffice.yml and fastlane title / description; Home title is the app name; the About line in Settings reads the name, installed version and package from the app (it said "Documents 1.0.0"). Pictures and shapes added in the slide editor are tagged "Voffice …"; "Documents …" tags from earlier builds are still editable. Unchanged on purpose: the Rust crates and native library (documents-core, documents-ffi, libdocuments_ffi.so, Kotlin package documents.core), internal only. A different applicationId is a different app for Android: an installed "Documents" build does not update to Voffice. Checked: clean build, lint 0 errors, 168 JVM tests, release APK reports package in.visheshraghuvanshi.voffice and label Voffice.

## Round 48 — warnings and slide scrolling
- Removed the redundant `else` in WordScreen's style labels; the one generated-code warning in `documents_ffi.kt` is suppressed by `rust/build-android.sh` when it regenerates bindings.
- Slides were drawn by the full renderer on the UI thread on every redraw (about 2 ms per slide on a desktop CPU, several times that on phones, several slides per frame).
  `SlideCanvas` now renders each slide once on a background thread into a bitmap kept in an LRU cache (an eighth of the heap, keyed by slide and width rounded to 64 px); scrolling only shows pictures. Outline decks are rebuilt only when the outline changes.

## Round 49 — shared module (first step toward desktop / Googlebook)
- New `:shared` module (plain Kotlin/JVM, no Android): office models, readers and writers (docx, odt, rtf, md, txt, doc, pptx, odp,
  xlsx/ods/csv through Rust, xls), `Formats` (detection now takes a stream opener), PDF data types, the Rust glue and the generated
  UniFFI bindings (`:shared:buildRustCore` builds the native libraries into app/src/rust/jniLibs and the bindings into shared/).
- Android-only parts stay in the app as extensions with the same call names: `Pptx.draw` / `Pptx.exportPdf` (SlideRender.kt),
  `Docx.exportPdf` / `Docx.layoutPages` (DocRender.kt), `Formats.detect/readDoc/readSheet(ctx, uri, ...)` and `Formats.kindOf`.
- Slide pictures are `Picture` (encoded bytes + size from the header: PNG, JPEG, GIF, BMP, WebP) instead of decoded Bitmaps; the
  app decodes them at the drawn size with a cache (AndroidPictures). Re-encoding other formats for documents goes through
  `Pictures.codec`, set in VofficeApp. XML parsing uses XmlPullParserFactory (Android built-in, kxml2 on desktop); HSL colour maths
  is plain Kotlin. UniFFI `android_cleaner` is off: the generated bindings pick java.lang.ref.Cleaner when present, else JNA's.
- Office tests moved to shared and run without Robolectric, plus PlainJvmTest (every corpus file opens and round-trips on a plain
  JVM). Tests: 63 shared + 110 app, 0 failures; lint clean; both release flavours build.

## Round 50 — desktop-class use (Googlebook, Chromebook, desktop mode)
- Documents: undo / redo for the whole document (DocHistory in shared: snapshots when typing pauses, before every undo; 100 steps;
  Ctrl+Z, Ctrl+Y, Ctrl+Shift+Z, toolbar buttons on wide windows); the cursor returns to its paragraph after undo. Ctrl+H, Ctrl+P.
- Sheets: range selection (Shift+arrows, Shift+click, Ctrl+A), copy / cut / paste as tab-separated text with the system clipboard
  (other spreadsheets read and write it; own copies keep formulas and move them: FormulaRefs.offset), Delete clears the range,
  typing starts editing (F2 / Enter too, Esc cancels), redo, range sum / mean in the status bar. Fixed: the formula bar kept the old
  value after paste or undo.
- Printing through PrintManager (core/Printing.kt) for documents, sheets (new SheetRender: grid pages, A4 landscape, rows then
  columns; also "Export as PDF" for sheets), slides and PDFs.
- PDF viewer: Ctrl + wheel and Ctrl+= / - / 0 zoom. Slides: F5 / Shift+F5, Home / End while presenting.
- Home: right-click opens a file's menu; "Open in new window" for every file (own task, launched adjacent).
- Meta + / shows every shortcut (onProvideKeyboardShortcuts). Manifest: touchscreen not required; desktop window default size.
- Tests: 67 shared + 113 app (KeyboardMouseTest drives real key events; sheet print pages drawn to PNGs), lint clean.

## Round 51 — spreadsheet function library (both engines)
- Ranges keep their shape and empty cells (Grid in Kotlin, Val::Grid in Rust), so lookups and conditional functions work; a range
  as a whole cell value is #VALUE! in both engines (the Kotlin engine showed a list before).
- An error inside one argument is that argument's value instead of failing the whole formula (syntax errors stay fatal):
  IF(A1=0,"none",1/A1), IFERROR, IFNA and ISERROR behave as in Excel. AND / OR now report an error argument.
- New functions (same rules in shared/.../Xlsx.kt `Functions` and rust/core/src/funcs.rs): SUMIF(S), COUNTIF(S), AVERAGEIF(S),
  COUNTBLANK, VLOOKUP, HLOOKUP, MATCH, INDEX, XLOOKUP, ROWS, COLUMNS, CHOOSE, IFERROR, IFNA, ISBLANK, ISNUMBER, ISTEXT, ISLOGICAL,
  ISERROR, ISNA, ROUNDUP, ROUNDDOWN, TRUNC, INT, CEILING, FLOOR, SIGN, EXP, LN, LOG, LOG10, PI, MEDIAN, STDEV(.S/.P), STDEVP,
  VAR(.S/.P), VARP, SUMPRODUCT, LEFT, RIGHT, MID, TRIM, FIND, SEARCH, SUBSTITUTE, REPT, TEXTJOIN, VALUE, EXACT, PROPER, DATE,
  YEAR, MONTH, DAY, WEEKDAY, TODAY, NOW. Criteria take operators and * ? ~ wildcards; MOD follows the divisor's sign and
  MOD(x,0) is #DIV/0! (Excel).
- engine_cases.tsv: 76 cases, run by both engines (Rust passed them unchanged after the Kotlin side). Not done: date number
  formats (dates show as serial numbers), array formulas / spill, sheet references, volatile recalculation of TODAY / NOW.

## Round 52 — dates, references to other sheets, .ods formulas in LibreOffice
- Bug (since the Rust ODS writer): every formula saved to .ods showed Err:510 in LibreOffice, because content.xml used the of:
  prefix without declaring its namespace. Fixed; check_interop.sh now fails on Err:5xx / #NAME? / #REF! / #VALUE! / #DIV/0! / #N/A
  in LibreOffice's rendering (it only looked for an expected word before, so this was missed).
- Date number format (code 5, shown as YYYY-MM-DD in both engines): read from .xlsx (built-in ids 14-17, 22 and custom codes with
  y / d), written as id 14; .ods date-style and date cells become day numbers with the Date format and are written back as
  office:value-type="date". "Date" in the sheet's number menu. LibreOffice opens both as real dates.
- References to other sheets: Sales!B2, 'My data'!A1:B2 (cells and ranges, any function) in both engines. Kotlin: Sheet.book (set by
  Workbook; a temporary one-sheet export copy does not take sheets over), an edit clears the whole workbook's cache, the stack guard
  counts a chain across sheets. Rust: evaluation with the workbook (Sheet::value_in / shown_in; the xlsx / ods writers use it), the
  cache knows whether it was computed with the workbook. Inserting rows / columns does not move references to other sheets. ODF
  formulas keep sheet names both ways ([$Sales.B2], [$'My data'.A1:.B2]). Missing sheet: #REF!.
- Tests: SheetRefsTest (Kotlin), ods.rs tests (Rust), shared cases; 29 / 29 saved files clean in LibreOffice.

## Round 53 — templates, notes, presenter view, headers / footers / footnotes, sheet layout
- Templates (shared Templates.kt; gallery TemplatesScreen with previews drawn by the editors' renderers): 5 documents, 5 sheets,
  4 decks; a new file is named after its template. Empty cells now behave as in Excel in both engines (A1="" is TRUE, COUNT skips
  them; a Blank value instead of 0).
- Speaker notes: read from .pptx (notes pages) and .odp (presentation:notes), written with new decks (notes master + notes pages;
  python-pptx and LibreOffice read them), edited per slide in the outline editor. Presenter view (current + next slide, notes, timer)
  and the audience on a second display (android.app.Presentation) while presenting; N toggles it, F5 / Shift+F5 start.
  Fixed: a slide picture kept its old slide when its slot showed another one (produceState keeps its value across keys); the slide
  screen takes keyboard focus on open.
- Documents: header / footer (with PAGE / NUMPAGES fields) and footnotes / endnotes read from .docx and .odt, written back as real
  ones (LibreOffice shows them), [^n] notes in Markdown; printed / exported pages carry header, footer and the notes; the editor
  shows them on the paper with a Header & footer dialog and Insert > Footnote. Marks are superscript digits in the text.
- Sheets: column widths (xlsx cols, ods column styles; drag a header border; move with inserted columns) and frozen panes (xlsx
  pane; not ods, which keeps them in settings.xml); row numbers always in view.
- Removed two packaged copies that were tracked in git; *.zip / *.bundle / *.apk ignored.
- Not done yet: document comments and tracked changes, ods frozen panes, more chart types.

## Round 54 — comments, tracked changes, .ods frozen panes, more charts
- Comments in documents: read from .docx (comments.xml with their anchors and the commented words) and .odt (office:annotation,
  annotation-end), saved as real comments (python-docx and LibreOffice read them; a saved comment covers its paragraph). Editor:
  margin marker, count badge, a Comments sheet (add on the paragraph with the cursor with a remembered author name, go to, delete).
- Tracked changes (.docx w:ins / w:del / moves, .odt changed regions) are shown accepted and counted; a dismissible notice says so.
  Recording changes is not implemented.
- .ods frozen panes in settings.xml (view settings, Tables, split mode 2). LibreOffice drops view settings in headless conversion
  in both directions, so this was checked only through our own reader, not in LibreOffice.
- Charts: bar (horizontal), area and doughnut, besides column / line / pie: drawn, offered in the chart sheet, read and written in
  .xlsx (LibreOffice opens each as its own kind). (Round 55: charts are kept in .ods too.)
- Tests: 82 shared + 135 app, all passing; lint clean.

## Round 55 — charts in .ods
- Charts are read from and written to .ods as chart sub-documents ("Object N/content.xml": chart class, plot-area range, one series
  per value column with its label cell, categories on the x axis, chart:vertical for horizontal bars, a circle series inside a
  ring chart for doughnuts), framed in table:shapes to the right of the data. LibreOffice opens all six kinds with their ranges
  (checked by its .xlsx export) and draws them from the sheet's cells (checked as a PNG render).

## Round 56 — accept / reject tracked changes
- Reviewed documents: Accept all keeps the changes (as shown), Reject all re-reads the file with every change undone (.docx: insertions
  and move targets dropped, deletions and move sources back as text; .odt: text between an insertion's change-start / change-end
  dropped, a deletion's text put back at its text:change mark). Either way, saving writes the document as shown, without tracking.
  Recording new tracked changes and accepting / rejecting them one by one are not implemented.

## Round 57 — spreadsheet filters
- AutoFilter in both engines (Sheet.filter / AutoFilter; row_visible / rowVisible: rows under the header show when every filtered
  column's shown text is allowed, rows below the used range always show), through the bridge (FilterRec), moving with inserted /
  deleted rows and columns (deleting its header row removes it).
- .xlsx: autoFilter with filterColumn / filters (blank="1" for empty cells), hidden rows, and the _xlnm._FilterDatabase name;
  LibreOffice imports it as a database range with the same conditions. (Round 60: .ods too.)
- Sheet screen: Filter / Remove filter in the menu (header = the selected row; columns = the selected range or all used), a drop-down
  on each header cell, a value picker with counts (Select all / Clear / Apply), hidden rows left out of the grid, Up / Down skip
  them, "n of m rows shown" in the status line.

## Round 58 — search inside files
- Home search also looks inside files (2+ characters): documents (with tables, footnotes, comments, header / footer), sheets (shown
  values of every sheet), decks (slide text, tables and speaker notes; .ppt too) through shared PlainText, PDFs through the Rust
  text engine. Text is read once per file version (address, time, size) and kept in memory (ContentIndex, up to 32 MB); matches
  show the line they are on under the file name. Tests: 84 shared + 138 app.

## Round 59 — redesign (Voffice)
- Name: Voffice everywhere (app name, folder `Documents/Voffice`, APK `Voffice-v…`, store texts); files the older builds named
  "VOffice …" or "Documents …" are still recognised as the app's own.
- Brand: new mark (white page with folded corner, violet V, amber spark on a violet gradient), adaptive, themed (monochrome) and
  splash icons; `BrandMark` draws the same mark in Compose (Files header, onboarding, Settings).
- Colour: static scheme generated from `#5B4CF0` (fidelity variant, pastel containers); one tonal hue per document family
  (`LocalKindColors`: documents blue, sheets green, slides orange, PDFs red, images magenta). Material You stays opt-in.
- Type: Plus Jakarta Sans alone (variable, OFL, docs/licenses), replacing Fraunces, Inter and Paper Mono (about 1.2 MB smaller).
- Screens: onboarding (tinted stage per page, brand-led first page), create sheet (three "new" tiles in their family colours, then
  open / scan / images), Home actions, Tools (brand hero for the scanner, tinted sections), Settings (brand card with version and the
  offline promise, icon headings), template gallery; cards are borderless tonal containers. Details in DESIGN.md.
- Removed: ui-tooling and four Compose artifacts that material3 already brings, five unused strings, unused code. FOSS arm64
  release APK 7.2 → 6.5 MB.
- Tests: 84 shared + 142 app, all passing (new onboarding / settings dark screenshots); 94 Rust tests; lint 0 errors.

## Round 60 — real-world samples, Scans tab, merged cells, animations
Tested with a folder of 12 real files (doc, docx, odt, rtf, md, txt, csv, xlsx, ods, pptx, odp, pdf; 42 MB). They stay out of git:
`./gradlew :shared:test -Psamples=<dir>` (SampleFilesTest: every file opens, saves and reopens with the same text, pictures, tables,
slides and values; the calendar template is checked against java.time for 2022, 2024 and 2026) and
`./gradlew :app:testFossDebugUnitTest --tests '*SampleScreensTest*' -Pshots -Psamples=<dir>` (each file in its screen).
- Results: all 12 open without errors; text coverage against LibreOffice's reading of the same files is 100 % for every document and
  deck format, before and after saving; deck pictures all kept (pptx 23, odp 18).
- Fixed from them: DATEVALUE (ISO, m/d/y, "14 March 2026", "2026MARCH14") and EOMONTH in both engines, VALUE("") = 0; xlsx shared
  formulas expanded (cells kept the cached year before); RTF writes pictures and tables and keeps a table or picture at the end of
  the file; merged cells (.xlsx / .ods read and write, insert / delete / undo, grid, Merge / Unmerge menu); xlsx theme fill colours
  with tints; document tables keep "no lines" and their column widths (.docx / .odt / .rtf, page, PDF export, Lines toggle); a file
  that starts with a picture no longer opens with it selected.
- LibreOffice shows Err:502 in the calendar because it cannot read DATEVALUE("2022JANUARY1"); Excel and Voffice can.
- Still not kept, found with the samples: formatting inside table cells (cells are plain text, so a résumé laid out in a table
  loses its headings and bold), pictures in headers / footers, pictures placed on sheets.
- .ods filters (round 57) are read and written as database ranges.
- Scans tab: no longer jumps into the camera. A start card (New scan, Import photos) above a grid of saved scans with previews,
  page counts, share and delete; the camera is its own route and a saved scan returns to the tab it started from.
- Motion (Motion.kt): a file row on Home or a scan grows into the document it opens and shrinks back on Back (shared bounds,
  expressive spatial spring, fade-through); Home rows, Tools tiles and scans rise in one after another (first screenful only);
  onboarding illustrations move with parallax; Save pops in when there are changes. Skipped when system animations are off.
  The carousel ("Jump back in") opens with a fade: it masks its items, so their layout bounds are not what is on screen.
- Tests: 88 shared + 158 app, all passing (the 2 + 11 sample tests run with -Psamples, skipped otherwise); 99 Rust tests; lint 0
  errors. FOSS arm64 release 6.7 MB.


## Round 61 — icon, recents, smoother motion, sheet selection, PDF tools on real files
- New launcher icon: a white page with a violet V and an amber folded corner, fanned over a blue (documents) and a green (sheets)
  card; themed (monochrome) layer is the page with the V cut out. BrandMark draws the launcher layers themselves.
- Recents: legacy .doc / .xls / .ppt and other files that open as a copy are recorded too (they were left out).
- Motion: fixed-length emphasized tweens replace springs on screen transitions, the nav pill / rail, the list pane and the card →
  document transform (in 240 ms, out 140 ms, transform 300 ms; nothing settles after 300 ms); list stagger 260 ms, 25 ms apart.
- Sheets: tap a column / row header to select it whole (stats, format, clear, delete apply to it); long-press a header or cell to
  extend the selection (tap one corner, long-press the other); the corner selects all; Delete row / column removes all selected.
- PDF tools on the sample PDF (SamplePdfOpsTest, -Psamples): merge, extract, delete, rotate 90/270, organize, compress 0–2,
  protect / unlock, watermark, page numbers, text, search, annotate (ink, highlighter, signature), redact — every output keeps the
  words and passes pikepdf + pypdf strict checks (check_pdfs.py). Not runnable on the JVM: PDF → images and compress with flatten
  (both use Android's PdfRenderer), and the final PdfDocument write of Convert (the page layout it records is tested).
- Found by Convert on the samples: .odp master-page artwork (bands, backgrounds) was not drawn, so a white title sat on white;
  a line break inside a title with a smaller italic subtitle was drawn at title size. Both fixed (OdpMasterTest).

## Round 62 — v1.1.1: fuller document and slide editing
Documents
- Character formatting: font family, size steps, text colour, highlight, strikethrough, superscript/subscript, links and clear
  formatting, applied to the selection or armed for the next typed text. Read and written in .docx (w:highlight / w:shd,
  w:vertAlign, w:hyperlink with relationships or anchors), .odt (fo:background-color, style:text-position, text:a), .rtf (colour
  and font tables, \highlight, \super/\sub, HYPERLINK fields) and .md (~~strike~~, [text](url)). LibreOffice reads all of it
  back (CharFormatTest, checked through HTML export).
- Format panel above the editing toolbar (its controls do not take focus, so the selection stays): the above plus indent, line
  spacing, space before/after and "new page". The paragraph being formatted scrolls above the panel.
- Insert: link (Ctrl+K; inserts linked text when nothing is selected), page break at the cursor, table of contents (heading
  list, indented by level). Menu: page setup (A4/Letter/Legal/A5, portrait/landscape, margin presets) and word count.
- Paragraph spacing, indent and page setup are now state, so changes show at once; ODT paragraph indents are read.
- Screen view and PDF export draw highlight, super/subscript and links.
Slides (.pptx and .odp, edited in place)
- New slide from five layouts (title, title and content, section, title only, blank) using the current slide's layout/master;
  text boxes; per-line bold/italic/underline/size/alignment/colour; slide background; speaker notes (a notes page and, for
  .pptx without one, a notes master are created); bring forward / send backward; transitions (fade, push, wipe, cover, zoom)
  read from and written to p:transition / smil:type.
- Objects added in the app are selected, dragged and resized right on the slide (pictures keep their shape).
- Undo/redo (toolbar, Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y): the package before each change, typing grouped, within 30 steps / 64 MB.
- The slide show plays each slide's transition (reversed going back, skipped with reduced motion); swipe and tap still work.
- LibreOffice reads the edited files with the same transitions, notes, backgrounds and formatting (SlideEditTest outputs).
Sheets
- Underline and text colour per cell (toolbar), shown in the grid, read and written in .xlsx (font list built from the cells'
  formats) and .ods (style:text-underline-style, fo:color); both engines and the Rust codecs agree (NativeSheetTest).
- Sheet tabs: tapping the current tab offers rename (Excel's name rules), duplicate (cells, formats, widths, merges, charts,
  filter) and delete (keeps at least one sheet).
- Find & replace (menu, Ctrl+F / Ctrl+H): match count, Find next selects the cell, Replace all in one undo step.
Also
- A new deck (outline or template) can be opened in the full slide editor and saved from there.
- Landscape pages carry w:orient="landscape" in .docx; document undo/redo covers page setup.
Version 1.1.1 (versionCode 3), F-Droid changelog 3.txt.
Not done: rich formatting inside table cells, recording tracked changes, slide animations (per-object build effects), real
TOC fields with page numbers, master/theme editing.

## Round 63 — v1.2.0: colours, zoom, adaptive scanner, opening from other apps
Colours
- Table cells keep their paragraph formatting (fonts, sizes, colours, bold, alignment, bullets) when read from and written to
  .docx and .odt; plain cells are still edited in place, formatted cells show as formatted text (TableTest).
- ODT drawing alt text (svg:title / svg:desc) is no longer shown as body text.
- Sheet cells in dark theme: text colour is checked against what is behind it (fill, header, selection) and swapped for a
  readable one when the contrast is too low (CellInkTest; dark screenshots for docx, xlsx, csv, md).
Zoom
- Documents and sheets reflow at 50–300 % / 50–250 %; slides (stage and phone list) and pictures pan and zoom 1–5×. Pinch,
  Ctrl + wheel and Ctrl + = / - / 0; a bar shows the percentage while zoomed (tap for 100 %). The document screen now takes
  keyboard focus when it opens, so shortcuts work before a paragraph is tapped (KeyboardMouseTest, ViewZoomTest).
Scanner (rust/core/src/imaging/enhance.rs)
- The light on the paper is learnt only from grid cells that look like paper (the paper's hue, one connected sheet) and filled
  in under pictures and coloured print, so Magic colour no longer bleaches photos, banners or coloured boxes; colour casts are
  removed with the shading. Clean paper and Black & white take their levels from the page (faint receipt print comes out dark).
- Each new page gets a filter by what it shows: Clean paper for black-on-white text, Magic colour when it has colour or
  pictures, Original when it is not a page (page_kind; imaging tests and ScannerFeaturesTest). About 0.5 s for 12 MP on a desktop CPU.
Opening from other apps
- A file opened from another app shows a close button and closing it returns to that app. Lasting access is kept when the app
  allows it; files lent only for the moment stay out of Recents. Pictures can be shared to the app (JourneysTest).
Defaults
- Text recognition uses the device language's script until one is chosen; Keep screen on applies in every viewer.
Version 1.2.0 (versionCode 4), changelog 4.txt.


## Round 64 — v1.3.0: Paper & Ink redesign, two break-it passes
Design (DESIGN.md)
- New design system from scratch: warm paper surfaces, ink primary, one vermilion accent; Fraunces for display and headings,
  Plus Jakarta Sans for the rest; hairline cards and icon tiles instead of tinted blobs; standard motion scheme. Applied to
  onboarding, shell, Home, create sheet, templates, Tools, Scans, Settings and the launcher icon.
Pass 1 — what broke and was fixed
- A deeply nested formula overflowed the stack and broke every cell on the sheet; it now gives #ERR!.
- Page ranges accept open ends (5-, -3), en/em dashes, spaces, semicolons and new lines.
- A failed PDF tool run deletes the files it had already written.
- Watermarks in Hindi, Arabic, CJK or emoji became "????"; they are now drawn as a picture (one copy shared by all pages).
- Files that were moved, deleted or whose permission was lost give a plain message and leave Recents.
- Renaming a sheet rewrites the formulas that refer to it (quoted when needed).
- Markdown lines that begin with #, -, >, | or 1. stay plain text after a round trip.
- CSV, .txt and .md in Windows-1252 or UTF-16 are read correctly (BOM detection, fallback from bad UTF-8).
Pass 2 — what broke and was fixed
- Unsaved changes were lost when Android stopped the app in the background. Documents, sheets and slide decks now write a
  draft when they go to the background and offer it back on the next open (cleared on save or discard).
- A single value far to the right (column XFD) froze saving for minutes and crashed the sheet ("can't represent a width").
  The xlsx/ods writers only visit used cells, and the grid composes only the columns on screen with its own scrolling.
- Long file names with no spaces vanished from title bars (only the unsaved dot showed); they now end in an ellipsis.
Tests added: BreakPassTest (shared, hostile input across every format), PdfBreakTest, imaging degenerate inputs (Rust),
drafts and wide-sheet behaviour tests, Home with worst-case names.
Still missing (found while testing): file rename from inside the app, conditional formatting and data validation in sheets,
non-Latin text in PDF form filling.
Version 1.3.0 (versionCode 5), changelog 5.txt.

## Round 65 — v1.4.0: rename, conditional formatting, data validation, any-script forms
- Rename any file from Home (file, media store or document provider); the recent list keeps its place and star.
- Spreadsheets: conditional formatting (greater/less/between/equal, contains text, blank / not blank; fill, text colour, bold) and data validation (lists with a picker, whole / decimal numbers, text length, custom error), both read and written in `.xlsx` and `.ods` and checked both ways with LibreOffice.
- Slide decks get draft recovery like documents and sheets; long file names end with an ellipsis in every title bar.
- Redact: a search button boxes every match on every page, for checking before Apply.
- Documents: the table of contents is a borderless heading | page table, with page numbers from the same layout as PDF export and printing; it is brought up to date (headings and pages) on every save, print and export.
- PDF forms: values in Hindi, Arabic, Chinese and other scripts the standard PDF font cannot draw are drawn by Android to fit the field and used as the field's picture, so they show in every viewer and survive flattening; the value is still stored as text.

## Round 66 — v1.5.0: slide animations, self-updating contents
- Slides: any shape on a slide can be set to appear on click ("Appear on click" in the slide panel, numbered in click order). Stored as PowerPoint's timing tree in `.pptx` and LibreOffice's main sequence in `.odp` (fade-in entrance), read back from both, and checked by converting both ways with LibreOffice. The presenter reveals them one tap / key at a time, going back steps back, and the presenter view shows "Click n of m". Transitions no longer strip `.odp` shape animations, and deleting a shape drops its animation.
- Documents: the table of contents is brought up to date (headings and page numbers) on every save, print and export.

## Round 67 — v1.6.0: slides like a desktop suite, one button system, motion
- Slides: hide a slide (skipped in the show, dimmed in the strip), slide numbers on/off, background and transition "Apply to all slides", find & replace across the deck. Slide-number and date fields are read-only so they can't be overwritten.
- Entrance effects per shape — appear, fade, fly in, zoom, wipe — written as PowerPoint presets (1/10/2/53/22) and LibreOffice `ooo-entrance-*` effects, read back from both, and checked both ways with LibreOffice.
- Slide show tools: pen (ink kept per slide, shown on the external display), laser pointer, black/white screen (B/W), slide grid (G), type a number + Enter to jump; Esc steps out of each tool first. The show fades up from black.
- Theme: every button goes through the shared ExButton family (big variant for onboarding and Scans); raw Material buttons replaced; one page accent colour for links in documents.
- Motion: opening a document grows it from the row or scan card it came from, closing shrinks it back with per-side fades; opening from places with no card zooms in; splash screen exits with a scale and fade; list entrance stagger only on first launch.
- Tests: find/replace and effects (pptx + odp), presenter tools, slide-show setup flow, motion close frames. Object listings now include shapes from the file (`fromFile`); editing tests filter them.

## Round 68 — v1.7.0: legacy PowerPoint, Word tools, PDF comment tools
- Presentations: `.ppt` / `.pps` / `.pot` are now really imported (`PptRead`, from the binary PowerPoint records) into the slide editor — slide size, master artwork, shapes with geometry, fill, line and rotation, groups, pictures (JPEG/PNG/DIB), text with paragraph and character runs, notes, hidden slides, transitions and entrance builds — and saved as `.pptx`. Show files (`.pps`, `.ppsx`, `.ppsm`) open straight into the show. Checked against LibreOffice renders of the originals. Limit: charts and other metafile (WMF/EMF) pictures in `.ppt` are not drawn. Flat ODF (`.fodp`, `.fodt`, `.fods`) and Keynote are not read.
- Word: find bar (live count, n of m, previous/next, match case, whole words, replace one / all keeping formatting), change case, format painter, insert symbol and date/time, multi-level lists (9 levels, 1. → a. → i., ◦ ▪ bullets; Tab / Shift+Tab and the indent buttons change the level; saved to docx `ilvl`, nested ODF lists, RTF indents and Markdown indentation, checked in LibreOffice), Subtitle / Heading 4 / Code styles (docx, odt, rtf, Markdown fenced code, HTML), Save a copy as docx / odt / rtf / pdf / html (new `Html` writer) / md / txt, read aloud with text-to-speech (follows the paragraph, pause/resume/stop). On phones align and lists move into the format panel so Insert fits the toolbar.
- PDF: Draw & sign gains line, arrow, rectangle and ellipse shapes and typed text boxes (placed and sized like a signature); Organize pages can insert the pages of another PDF after the selection; the viewer copies the current page's text (new `pdf_page_texts` in the Rust FFI).
- Acrobat comparison — present: view (single/continuous/two-page, night mode, bookmarks, search, go to page, document info), organize/merge/split/extract/delete/rotate/insert, compress, protect/unlock, watermark, page numbers, images↔PDF, extract text, convert office files to PDF, draw/sign/shapes/text, fill and flatten forms, redact, scan to searchable PDF (OCR in the Play build). Missing: editing existing PDF text and images in place, selecting text by dragging, sticky-note / reply comment threads (annotations are burned in, not editable PDF annotations), cryptographic digital signatures, PDF/A and preflight, compare files, export PDF to Word/Excel, crop pages, edit bookmarks and metadata, action wizards.

## Round 69 — v2.0.0: themes, mail merge, Word and Acrobat gaps, two test passes
- UI: theme registry (`AppThemes` in Theme.kt: Paper and Classic, more can be added as one entry), every control box-shaped, Paper Mono as the UI font.
- Word: mail merge from CSV / Excel / ODS (fields, preview, one file per record or one combined document), text or picture watermark, different first-page header/footer, newspaper columns (1–4, gap), record tracked changes and review them, spell check as you type with a Spelling pane.
- PDF: crop pages (margins with preview, optional range), document properties, PDF to Word (paragraphs, bullets, page breaks) and to Excel (one sheet per page, cells split at wide gaps), compare two PDFs (Myers line diff with page numbers), edit bookmarks (add, rename, indent, move, delete) and sticky-note comments (add, edit, delete) in the viewer's side panel; the first edit saves "<name> (edited).pdf".
- Flat OpenDocument (`.fodt`, `.fodp`, `.fods`) opens, including embedded pictures and charts, and saves as a packaged copy.
- Two break-it passes: hostile PDFs (out-of-range crop, notes off the page, 40-deep outlines), extreme page setups (sanitised), duplicate merge columns, tracked runs leaking into writers, non-package input. All fixed and covered by tests.
- Not feasible here: Keynote, `.ppt` metafile pictures and charts, Word text boxes and equations, cryptographic signatures, PDF/A, editing PDF text in place, drag-selecting text.
Version 2.0.0 (versionCode 10), changelog 10.txt.
