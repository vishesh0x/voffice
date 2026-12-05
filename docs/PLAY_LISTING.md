# Google Play listing: Voffice 2.0.0

The listing text and images live in `fastlane/metadata/android/en-US/`, so `fastlane supply` can upload them (F-Droid reads the
same files). Use the **play** flavour for Google Play.

| Field | Value |
|---|---|
| App name (30) | `title.txt`: Voffice: Docs, Sheets & PDF |
| Short description (80) | `short_description.txt` |
| Full description (4000) | `full_description.txt` (about 2,950 characters) |
| App icon 512×512 | `images/icon.png` (from the adaptive launcher icon) |
| Feature graphic 1024×500 | `images/featureGraphic.png` |
| Phone screenshots, 8 × 1080×1920 | `images/phoneScreenshots/` |
| 7-inch tablet, 7 × 1920×1200 | `images/sevenInchScreenshots/` |
| 10-inch tablet, 7 × 2560×1600 | `images/tenInchScreenshots/` |
| Category | Productivity |
| Tags | Office, Documents, PDF, Spreadsheet, Presentation, Scanner |
| Contains ads | No |
| In-app purchases | No |
| Price | Free |

## App content answers
- **Privacy policy** (required, as the app asks for the camera): host a short page saying the app collects no data, has no
  internet permission and uses the camera only for on-device scanning.
- **Data safety**: no data collected, no data shared. Data is not encrypted in transit because nothing is sent.
- **Content rating** (IARC questionnaire): no violence, sexual content, gambling or user-to-user communication; expected
  rating Everyone / PEGI 3.
- **Target audience**: 13 and over (no designed-for-children content).
- **Permissions**: CAMERA (scanner). No storage permission (files go through MediaStore and the system file picker).

## Screenshots
Rebuilt for 2.0.0 by `tools/store-media/render.js` (Paper look, Paper Mono captions).
The screenshots are the Robolectric renders from the screen tests (`-Pshots`), framed with captions. The PDF viewer and the
live camera cannot render in those tests, so they are not shown. Add real-device captures of both when available.
