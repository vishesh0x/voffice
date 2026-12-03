# Voffice

An offline document workshop for Android: read, edit, scan, convert and organise PDFs, text documents, slides, spreadsheets and photos.
No account, no cloud, **no internet permission**.

* Package: `in.visheshraghuvanshi.voffice`
* Language / UI: Kotlin, Jetpack Compose, Material 3 Expressive
* Min SDK 29 · compile/target SDK 37

## What you can do

| Area | Highlights |
|---|---|
| **PDF** | Continuous / single / two-page reading, pinch zoom, highlighted text search, bookmarks and thumbnails, password-protected files, page appearance (as printed · sepia · dim · invert-keeping-colours) chosen by you, never automatic |
| **PDF tools** | Organize pages, draw & sign (ink or signature image), fill forms, redact, merge, split, extract, delete pages, rotate, compress (recompresses images, keeps text), protect / unlock, watermark, page numbers, PDF ↔ images, extract text |
| **Scanner** | Live edge detection with auto-capture, four-corner crop, auto-crop, filters (magic colour, clean paper, grayscale, black & white), multi-page, import photos or a PDF, on-device text recognition (Latin, Devanagari, Chinese, Japanese and Korean in the Play build), searchable PDF output, A4 or fit-to-image pages |
| **Documents** | Rich-text editor with real run-level bold / italic / underline, headings, lists, alignment, tables, pictures, outline, find & replace, PDF export |
| **Slides** | View and present, edit text in place, reorder / duplicate / delete slides, build decks from an outline, export PDF |
| **Sheets** | Grid with formula bar and common formulas, multiple sheets, sort, cell formatting, charts, insert / delete rows and columns, undo, CSV export |
| **Images** | View and zoom, enhance as a scan, convert to PDF, copy text from an image |

## Supported formats

| Kind | Open | Save |
|---|---|---|
| PDF | `.pdf` | `.pdf` |
| Documents | `.docx` `.doc`¹ `.odt` `.rtf` `.txt` `.md` | `.docx` `.odt` `.rtf` `.txt` `.md` |
| Slides | `.pptx` `.ppt`¹ `.odp` | `.pptx` `.odp` |
| Sheets | `.xlsx` `.xls`¹ `.ods` `.csv` | `.xlsx` `.ods` `.csv` |
| Images | `.jpg` `.jpeg` `.png` `.webp` `.heic` | via PDF / scan |

¹ Legacy binary files open with their text, values, basic formulas (`.xls`) and bold/italic/underline (`.doc`); other styling is not read, and saving writes a modern copy.
`.odp` is edited in place (text, slide order, duplicate, delete, pictures and shapes); “Save a copy” writes `.pptx`.

## Building from a terminal
`./gradlew` needs a full JDK 17-25 (it must include `javac`; a Java *runtime* alone fails with "does not provide the required capabilities: [JAVA_COMPILER]").
Install your distribution's `-devel` / `-jdk` package, or point Gradle at Android Studio's bundled JDK:
`./gradlew -Dorg.gradle.java.home=/path/to/android-studio/jbr testFossDebugUnitTest`, or set `JAVA_HOME`.

## Project layout

- `shared/`: plain Kotlin/JVM, no Android classes. Document, sheet and slide models; readers and writers for every format; format
  detection; the Kotlin side of the Rust core. Pictures stay encoded (`Picture`) and the platform decodes them when drawing.
- `app/`: the Android app. Screens, rendering (slides, document pages, PDF export with Android's graphics), files and sharing,
  scanner, OCR. It sets the platform hooks (`Pictures.codec`) at start-up.
- `rust/`: the native core (spreadsheet engine and codecs, PDF tools, imaging), used by both.

A desktop app would depend on `shared` (plus `jna` and `kxml2`) and add its own rendering and screens.

## Native core (required)
PDF operations, scanner image processing and the XLSX / ODS / CSV codecs run in the Rust core (`rust/`, see `rust/README.md`). Every build
compiles it, so you need rustup, `cargo-ndk` and the Android NDK (the build script checks each and says what is missing). Unit tests also
call it on your computer through the host library the build produces (`rust/target/debug`).

## Tests
```
./gradlew :shared:test                     # shared module on a plain JVM: engines, codecs, every format
./gradlew testFossDebugUnitTest            # Android side: corpus, features, native Rust glue, screens, journeys
./gradlew testFossDebugUnitTest -Pshots    # also writes screenshots of every screen to app/build/outputs/roborazzi
cd rust && cargo test --workspace          # Rust core
```
`app/src/test/resources/corpus` holds real files in every supported format; add a file there whenever one fails to open.

## Languages
English and Hindi (हिन्दी). On Android 13+ choose the app language in Settings → Language. To add a language, copy `app/src/main/res/values/strings.xml` to `values-xx/strings.xml` and translate it.

## Where your files go
Everything you create is saved in `Documents/Voffice/` on shared storage, visible in the Files app, without any storage permission
(MediaStore). Exported page images go to `Pictures/Voffice/`. The folder name is the `APP_FOLDER` constant in `core/Files.kt`.

## Writing, sheets and slides

- Templates for new files: letter, résumé, meeting notes, report, proposal; budget, invoice, task tracker, grade book, expense
  report; pitch deck, project update, lesson, event (New document / spreadsheet / presentation opens the gallery).
- Documents: headers and footers with page numbers ({PAGE}, {PAGES}), footnotes (Insert > Footnote), comments (read, add,
  delete; kept in .docx / .odt), tracked changes accepted or rejected all at once, undo / redo, print.
- Spreadsheets: about 80 functions (lookups, conditional sums, text, dates, statistics), references to other sheets, a Date format,
  column widths (drag a column border), frozen rows / columns, filters, column / bar / line / area / pie / doughnut charts, copy and paste
  with other apps.
- Presentations: speaker notes, presenter view (current and next slide, notes, timer), slides on a second display while presenting.

## Finding files

- Search on Home matches file names and the text inside files (documents, sheets, slides with their notes, PDFs), showing the line
  that matched.

## Googlebooks, Chromebooks and desktop mode

- Opens as a resizable desktop window (1100 x 780 dp to start); installs on devices without a touchscreen.
- Keyboard: Ctrl+O open, Ctrl+S save, Ctrl+P print, Ctrl+F find, Ctrl+Z / Ctrl+Y (or Ctrl+Shift+Z) undo / redo in documents and
  sheets, Ctrl+B / I / U; sheets: arrows, Shift+arrows to select a range, Ctrl+A, Ctrl+C / X / V (tab-separated text, so cells paste
  to and from other spreadsheets; formulas move with the paste), typing or F2 / Enter edits a cell, Delete clears the range;
  slides: F5 / Shift+F5 present, arrows, Home / End; PDF: Ctrl+= / Ctrl+- / Ctrl+0 zoom, Page Up / Down. Meta + / lists them all.
- Mouse: right-click a file for its menu, Ctrl + wheel zooms PDFs, Shift + click selects a cell range (formatting applies to it).
- Printing (Android's print dialog, including "Save as PDF") for documents, sheets, slides and PDFs.
- Open in new window: every file can open in a window of its own, next to the current one.
- Continue On (Android 17): hand an open document over to or from a Googlebook.

## Adaptive
Phones, foldables, tablets and desktop-class windows: a floating pill navigation on compact windows, a collapsible navigation rail on
larger ones, list-detail on expanded windows, fold-aware postures (tabletop / book), keyboard shortcuts, drag-and-drop, multi-window,
and Android 17 Continue On handoff.

## Build
Open in a current Android Studio and sync. Versions are in `app/build.gradle.kts` (AGP 9.5.3, Gradle 9.9.2, Kotlin 2.4.21,
Compose BOM 2026.09.00 with Material 3 pinned to the 1.5 line for the expressive components).

### Scanning
Scan quality (Settings) controls the camera photo size and the detail kept in the saved PDF; High is the default. A lens picker appears on the camera
screen when the device offers more than one lens or zoom stop. On desktop and Chromebook devices the scanner is hidden unless you turn on
Settings > "Scanning on this computer".

### APK files per CPU architecture
By default a build writes one APK per ABI plus a universal one, in `app/build/outputs/apk/<flavour>/<type>/`, for example for `assembleFossDebug`:

| File | For |
|---|---|
| `app-foss-arm64-v8a-debug.apk` | almost every phone made since about 2017 |
| `app-foss-armeabi-v7a-debug.apk` | older 32-bit ARM phones |
| `app-foss-x86_64-debug.apk` | emulators and some tablets / Chromebooks |
| `app-foss-x86-debug.apk` | old 32-bit x86 emulators |
| `app-foss-universal-debug.apk` | all of the above in one (largest) |

Each file has its own versionCode (base × 10 + 1 armeabi-v7a, 2 arm64-v8a, 3 x86, 4 x86_64; universal base × 10).
Gradle properties: `-Pabis=arm64-v8a` builds one architecture only (fastest, good for daily development),
`-Pabis=arm64-v8a,x86_64` any subset, `-Puniversal=false` skips the universal file, `-Psplits=false` writes a single APK that holds the selected ABIs
(the F-Droid recipe uses this). The Rust core is compiled for every selected ABI; missing Rust targets are installed automatically with `rustup target add`. Besides the files AGP writes, every build copies the APKs to `app/build/outputs/named/<variant>/` as `Voffice-v1.1.0-arm64-v8a.apk`, `Voffice-v1.1.0-armeabi-v7a.apk`, `Voffice-v1.1.0-x64.apk` (x86_64), `Voffice-v1.1.0-x86.apk` and `Voffice-v1.1.0-universal.apk`; the play flavour adds `-play` and debug builds `-debug` (for example `Voffice-v1.1.0-play-arm64-v8a-debug.apk`).


See `DESIGN.md` for the design system and `PROJECT_STATUS.md` for status, libraries, code structure and a Rust migration analysis.
