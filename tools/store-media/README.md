# Store media

`render.js` builds the Play Store images from the Roborazzi screenshots.

1. Run `./gradlew :app:testFossDebugUnitTest -Pshots`.
2. Copy the shots named in `render.js` into `src/`, and copy `app/src/main/res/font/paper_mono.ttf` next to the script.
3. Run `node render.js` (Playwright with Chromium).
4. Copy `out/` into `fastlane/metadata/android/en-US/images/`.
