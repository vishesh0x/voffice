# Design notes

Each line is either **M3** (published guidance) or **Decision** (a product choice that goes beyond it).

## Direction: Paper & Ink
* **Decision:** the app should feel like good stationery, not like a theme generator: warm paper, black ink, one red accent, hairlines instead of shadows, and a serif for the big words. Colour is kept for meaning (which file type, which action is primary), never for decoration.

## Brand
* **Decision:** the app is **Voffice**. The mark is a paper sheet with a vermilion folded corner and an ink "V" on an ink tile (`ic_launcher_*`, and `BrandMark` in Compose for the Files header, onboarding and Settings). The themed (monochrome) icon cuts the V out of the sheet.

## Colour
* **M3:** body = `background`/`surface`; primary = main action; tertiary = small elements needing emphasis.
* **Decision:** a hand-set static scheme. Light: paper `#F7F5F0`, ink `#1A1917` as primary (buttons, selection, switches), cards in white (`surfaceContainerLowest`) edged by a 1 dp `outlineVariant` hairline `#DCD7CC`. Dark: warm black `#141311` with paper-white ink. Vermilion `#C4421A` (dark `#FF8F66`) is the tertiary accent and is used sparingly: the create key, the scanner, the content-match highlight. Material You stays an opt-in setting; AMOLED uses true black surfaces.
* **Decision:** one muted ink per document family (`LocalKindColors`): documents blue `#2B5BA6`, sheets green `#2B7148`, slides orange `#B9531E`, PDFs red `#AF2A22`, images violet `#6E4C9A`. They appear as the spine of a thumbnail, a dot beside a label or the colour of an icon, never as a filled blob.

## Shape
* **Decision:** crisp radii, 4 / 8 / 12 / 16 / 20 / 24 / 28 / 36 dp. Paper-like things (thumbnails, page previews) use 2–8 dp; cards 16 dp; sheets and dialogs larger. No Material cookie or burst shapes.
* **Decision:** cards are white sheets with a hairline (`HairCard`), no shadow, no tint. Icons sit on a small paper square (`IconTile`) in one ink colour.

## Type
* **Decision (v1.8, Paper theme, default):** one family, **Paper Mono** (variable 100–800, OFL, based on Geist Mono) for every style; the scale is a step smaller than Material's because a mono sets wide, headlines use slightly negative tracking. The **Classic** theme keeps the earlier pairing below.
* **Classic:** two families, both bundled for offline use (OFL). **Fraunces** (500/600, italic) for display and headline styles: screen titles, card titles, empty states, onboarding. **Plus Jakarta Sans** for everything else. Section headers are small uppercase labels with 1.2 sp tracking. Monospace only for cell references.

## Motion
* **Decision:** `MotionScheme.standard()` (springs without overshoot): quick, calm, no bounce. Pressable cards scale to 0.97. Transitions are skipped when system animations are off.

## Navigation and bars
* **M3:** large flexible app bars with a subtitle on top-level screens; floating toolbars for page actions; navigation rail from medium windows up, expanded on large windows; list-detail and supporting-pane layouts; window classes compact < 600, medium 600–839, expanded 840–1199, large 1200–1599, extra-large ≥ 1600.
* **Decision:** on compact windows the navigation is a docked bar on paper with a hairline above it, labelled tabs, a short ink indicator under the selected one, and a vermilion create key in the middle. Selected state, role and labels are exposed to accessibility services.

## Page appearance
Documents are never recoloured automatically when the app theme changes. Reading modes (as printed, sepia, dim, invert-keeping-colours) are an explicit choice, per document or as the default in Settings.


## Themes (v1.8)
* A theme is an `AppTheme` in `ui/theme/Theme.kt`: light and dark colour schemes, file-type inks, typography, the shape scale and `ControlShapes` (button, pressed button, connected segments, icon buttons, FAB, floating toolbar, dots, swatches, switch). Add one by building an `AppTheme` and appending it to `AppThemes.all` with a name string; Settings → Appearance → Look lists every entry with a preview. The choice is stored by id (`look` preference), so released ids never change. Light/dark/AMOLED and Material You apply on top of any theme.
* Controls never pick their own shape: `ExButton` family, `ExIconButton`, `ExIconToggle`, `BoxSwitch`, `ConnectedChoice` and the rail indicator read `LocalControls`. **Paper** is boxes: 6 dp buttons (3 dp pressed), 6/2 dp joined segments, 8 dp cards, square switch and page dots — the same corner language as the cards around them. **Classic** keeps pills and circles.
