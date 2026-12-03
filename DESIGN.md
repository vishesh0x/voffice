# Design notes — Material 3 Expressive

Each line is either **M3** (published guidance) or **Decision** (a product choice that goes beyond it).

## Brand
* **Decision:** the app is **Voffice**. The mark is a white page with a folded corner and a violet "V", plus an amber spark, on a violet gradient tile (`ic_launcher_*`, and `BrandMark` in Compose for the Files header, onboarding and Settings). The themed (monochrome) icon keeps the V and the spark.

## Colour
* **M3:** body = `surface`; cards = `surface container`; primary = main action, secondary = recessive, tertiary = small elements needing emphasis.
* **Decision:** a static scheme generated from the brand violet `#5B4CF0` (Material Color Utilities, fidelity variant: primary `#422CD8`, warm orange tertiary) with pastel tone-90 containers in light and tone-30 containers in dark. Material You colours are an opt-in setting; AMOLED uses true black surfaces.
* **Decision:** one hue per document family, as tonal roles (`LocalKindColors`: colour, on-colour, container, on-container): documents blue, sheets green, slides orange, PDFs red, images magenta. Badges, thumbnails, the create sheet, template tiles and onboarding use them, so a file type has the same colour everywhere.

## Shape
* **M3:** 10 / 14 / 18 / 22 / 26 / 30 / 36 / 48 dp scale; nested radius = outer − padding; pressed buttons morph; connected button groups replace segmented buttons.
* **Decision:** cards are borderless tonal containers (no outline, no shadow); Material shapes (cookie, soft burst, clover) for feature badges only.

## Type
* **M3:** emphasized styles for selection, headings and primary actions.
* **Decision:** one family, Plus Jakarta Sans (variable, 400–800), bundled for offline use: heavy tight display and headline styles, tabular figures where numbers line up. Monospace only for cell references.

## Motion
* **M3:** expressive spring schemes (spatial for scale / position, effects for opacity), no hand-authored durations.
* **Decision:** transitions are skipped when system animations are off.

## Navigation and bars
* **M3:** large flexible app bars with a subtitle on top-level screens; floating toolbars for page actions; navigation rail from medium windows up, expanded on large windows; list-detail and supporting-pane layouts; window classes compact < 600, medium 600–839, expanded 840–1199, large 1200–1599, extra-large ≥ 1600.
* **Decision:** on compact windows the navigation is a floating pill with a centre create button (instead of the standard navigation bar). Selected state, role and labels are exposed to accessibility services.

## Page appearance
Documents are never recoloured automatically when the app theme changes. Reading modes (as printed, sepia, dim, invert-keeping-colours) are an explicit choice, per document or as the default in Settings.
