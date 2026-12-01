# Publishing on F-Droid

## What is already prepared
- `LICENSE` (Apache-2.0 – change it, and the `License:` line in the recipe, if you prefer another FOSS licence).
- `fastlane/metadata/android/en-US/` – title, short/full description, changelog for versionCode 2, `images/icon.png`.
  Add `images/phoneScreenshots/1.png … 8.png` (and optionally `featureGraphic.png`, 1024×500) before submitting.
- `metadata/in.visheshraghuvanshi.documents.yml` – the build recipe to copy into gitlab.com/fdroid/fdroiddata.
- Product flavors: **foss** (what F-Droid builds, no proprietary libraries, no OCR) and **play** (adds bundled ML Kit OCR).
- `dependenciesInfo` is disabled so APKs carry no encrypted dependency blob.

## Steps
1. Push the project to a public git host and tag the release: `git tag v1.1.0 && git push --tags`.
2. Replace every `TODO_USER` in the recipe with the real repository URL.
3. Check locally: `./gradlew assembleFossRelease` (the APK must build with no Google/proprietary artifacts).
4. Fork fdroiddata, add the recipe as `metadata/in.visheshraghuvanshi.documents.yml`, run `fdroid lint in.visheshraghuvanshi.documents` and `fdroid build -v -l in.visheshraghuvanshi.documents`, then open a merge request.
5. Every release: bump `versionCode`/`versionName`, add `changelogs/<versionCode>.txt`, tag. `UpdateCheckMode: Tags` picks it up.

## Things reviewers look at
- No INTERNET permission, no trackers, no proprietary dependencies in the foss flavor (ML Kit lives only in `playImplementation`).
- PDF, image and spreadsheet work is done by the Rust core in `rust/`: crates from crates.io (pinned by `Cargo.lock`; lopdf, zip and quick-xml are MIT, UniFFI is MPL-2.0, the rest MIT/Apache-2.0) plus JNA (Apache-2.0 / LGPL, from Maven Central). OpenCV and PDFBox-Android are no longer used.
- The F-Droid build server needs a Rust toolchain with the four Android targets and `cargo-ndk`, which is not part of a stock recipe: the `prebuild` / `sudo` steps below are a starting point and have never been run. Ask in the fdroiddata merge request how other Rust apps do it (they usually install rustup in `sudo` and use `srclibs`).
- The Gradle wrapper jar must be committed and match the published checksum in `gradle-wrapper.properties`.
