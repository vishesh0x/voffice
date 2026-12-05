# Voffice

A private office suite for Android: documents, spreadsheets, presentations, PDF tools and a document scanner, all on your device.
No account, no cloud, no ads and **no internet permission**.

[![Release](https://img.shields.io/github/v/release/vishesh0x/voffice)](https://github.com/vishesh0x/voffice/releases/latest)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

* Download: [GitHub releases](https://github.com/vishesh0x/voffice/releases/latest) (pick `foss-universal` if unsure)
* Report a bug or ask for a feature: [issues](https://github.com/vishesh0x/voffice/issues)
* Package: `in.visheshraghuvanshi.voffice` · min SDK 29 · target SDK 37
* Built with Kotlin, Jetpack Compose (Material 3 Expressive) and a Rust core

## What you can do

| Area | Highlights |
|---|---|
| **Documents** | Fonts, colours, styles and multi-level lists; tables, pictures, links; headers, footers, footnotes, table of contents; columns, watermarks, different first page; comments and tracked changes; spell check, find and replace, format painter, read aloud; **mail merge** from CSV, Excel or ODS |
| **Sheets** | Formula engine with about 80 functions and references across sheets; formatting, merged cells, freeze panes, sort and filter; conditional formatting and data validation; charts |
| **Slides** | Layouts, text boxes, pictures, shapes and tables; bullets, backgrounds, transitions and entrance effects; hide slides, slide numbers, find and replace; presenter view with pen, laser pointer and slide grid |
| **PDF** | Viewer with search, thumbnails and passwords; add and edit bookmarks and comments; organise, merge, split, extract, insert, rotate and crop pages; draw and sign, fill forms, redact, watermark, page numbers; compress, protect and unlock, edit properties; PDF to Word, Excel or images; compare two PDFs |
| **Scanner** | Live edge detection with auto-capture, perspective crop, adaptive clean-paper filters, searchable PDFs (on-device text recognition in the Play build) |
| **Everywhere** | Phones, tablets, foldables and Chromebooks; keyboard and mouse; light and dark modes in more than one look; English and Hindi |

## Supported formats

| Kind | Open | Save |
|---|---|---|
| PDF | `.pdf` | `.pdf` |
| Documents | `.docx` `.doc`¹ `.odt` `.fodt` `.rtf` `.txt` `.md` | `.docx` `.odt` `.rtf` `.html` `.txt` `.md` `.pdf` |
| Slides | `.pptx` `.ppt` `.pps` `.pot` `.odp` `.fodp` | `.pptx` `.odp` `.pdf` |
| Sheets | `.xlsx` `.xls`¹ `.ods` `.fods` `.csv` | `.xlsx` `.ods` `.csv` `.pdf` |
| Images | `.jpg` `.jpeg` `.png` `.webp` `.heic` | via PDF / scan |

¹ Legacy binary files open with their text, values, basic formulas (`.xls`) and bold/italic/underline (`.doc`); saving writes a modern copy.
`.ppt` files are imported in full (shapes, pictures, text styling, notes, transitions) and saved as `.pptx`. Flat OpenDocument files
(`.fodt`, `.fodp`, `.fods`) are saved as packaged copies.

## Builds
* **foss**: no proprietary libraries; what F-Droid builds (see `docs/FDROID.md`).
* **play**: adds Google's on-device ML Kit text recognition for the scanner.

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
(the F-Droid recipe uses this). The Rust core is compiled for every selected ABI; missing Rust targets are installed automatically with `rustup target add`. Besides the files AGP writes, every build copies the APKs to `app/build/outputs/named/<variant>/` as `Voffice-v<version>-arm64-v8a.apk`, `-armeabi-v7a.apk`, `-x64.apk` (x86_64), `-x86.apk` and `-universal.apk`; the play flavour adds `-play` and debug builds `-debug` (for example `Voffice-v2.0.0-play-arm64-v8a-debug.apk`).


See `DESIGN.md` for the design system and `PROJECT_STATUS.md` for status, libraries, code structure and a Rust migration analysis.

## Contributing
Issues and pull requests are welcome at [github.com/vishesh0x/voffice](https://github.com/vishesh0x/voffice). Run the tests above
before sending a change, and add a file to the test corpus when one fails to open.

## Licence
Apache License 2.0, see [LICENSE](LICENSE). Bundled fonts are under the SIL Open Font License (`docs/licenses/`).
Made by Vishesh Kumar Raghuvanshi ([@vishesh0x](https://github.com/vishesh0x)).
