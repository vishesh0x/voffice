# Design notes — Material 3 Expressive

Each line is either **M3** (published guidance) or **Decision** (a product choice that goes beyond it).

## Colour
* **M3:** body = `surface`; cards = `surface container low`; multi-element containers use `outline variant`; primary = main action, secondary = recessive, tertiary = small elements needing emphasis.
* **Decision:** a warm static palette (cream canvas, ink primary, marigold / mint / periwinkle containers) is the baseline; Material You colours are an opt-in setting. AMOLED uses true black surfaces. Four tile colours (sand, yellow, green, orange) and a highlighter lime are extras with no M3 role, used for the home tiles and file-kind tiles.

## Shape
* **M3:** 4 / 8 / 12 / 16 / 20 / 28 / 32 / 48 dp scale; cards medium; nested radius = outer − padding; pressed buttons morph; connected button groups replace segmented buttons.
* **Decision:** large soft action tiles (28 dp) on Files; rounded-square file tiles; one decorative cookie shape family for badges.

## Type
* **M3:** emphasized styles for selection and primary actions; brand face on headline / display only.
* **Decision:** Fraunces (brand), Inter (plain), Paper Mono (metadata, page numbers, cell references) — all bundled for offline use.

## Motion
* **M3:** expressive spring schemes (spatial for scale / position, effects for opacity), no hand-authored durations.
* **Decision:** transitions are skipped when system animations are off.

## Navigation and bars
* **M3:** large flexible app bars with a subtitle on top-level screens; floating toolbars for page actions; navigation rail from medium windows up, expanded on large windows; list-detail and supporting-pane layouts; window classes compact < 600, medium 600–839, expanded 840–1199, large 1200–1599, extra-large ≥ 1600.
* **Decision:** on compact windows the navigation is a floating dark pill with a centre create button (instead of the standard navigation bar). Selected state, role and labels are exposed to accessibility services.

## Page appearance
Documents are never recoloured automatically when the app theme changes. Reading modes (as printed, sepia, dim, invert-keeping-colours) are an explicit choice, per document or as the default in Settings.
