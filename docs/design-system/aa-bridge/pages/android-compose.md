# Android / Jetpack Compose override

Overrides `../MASTER.md` for the Android app. MASTER was generated for the web (CSS, hover, cursor,
GSAP); this page says how each part maps to Compose and records what was checked on a device.
Generated with UI UX Pro Max: `"smart home iot dashboard mobile dark" --design-system --density 7
--variance 3 --motion 3`. The first query ("car dashboard companion utility dark") returned a light,
landing-page, cyberpunk-font result and was discarded, as the skill's query contract asks.

## Tokens (source of truth: `app/src/main/kotlin/dev/caraalink/ui/theme/Theme.kt`)

| Role | Value | Note |
|------|-------|------|
| Background | `#0F172A` | MASTER |
| Card | `#1B2336` | MASTER |
| Text / Muted text | `#F8FAFC` / `#94A3B8` | 17.1:1 / 7.0:1 on background |
| Accent (status ok, primary button) | `#22C55E`, ink `#0F172A` | 7.8:1 |
| Amber (needs the driver) | `#FBBF24`, ink `#1A0F02` | kept from the app; 10.7:1 |
| Danger | `#F87171` | MASTER's `#EF4444` is 4.2:1 on a card; lightened to 5.7:1 |
| Control border | `#64748B` | MASTER's `#475569` is 2.1:1 on a card; lightened to 3.3:1 |
| Decorative card edge | `#273449` | not a control, no contrast floor |

- Type: Plus Jakarta Sans (one variable file, `res/font/plus_jakarta_sans.ttf`, OFL in
  `docs/licenses`). Scale 12/14/16/18/20/24/28/32 sp on Material roles; body text is `bodyLarge` 16 sp.
- Spacing `Dash.Space`: 4/8/16/24/32/48 dp. Shapes: 8 (small), 12 (medium, buttons), 16 (cards).
- Motion `Dash.Motion`: 150/250 ms. Looping motion (the status ring) stops when animations are
  removed system-wide (`rememberReducedMotion()`).

## Web rules and their Compose equivalents

| MASTER says | Here |
|-------------|------|
| `.btn-primary` green fill, dark text, radius 8 | `GlowButton` solid accent, `labelLarge`, ≥56 dp tall |
| hover lift / cursor-pointer | ripple from `clickable(role = …)`; no layout-shifting press scale |
| scroll reveal (GSAP) | not used: the app is glanced at in the car, content appears at once |
| responsive 375–1440 px | portrait phone, landscape two-pane Home, sub-screens capped at 640 dp |
| light mode 4.5:1 | the app is always dark; dark contrast checked instead |
| page pattern "Operations landing" | not applicable (no marketing page) |

## Pre-delivery checklist (`references/pro-rules.md`), checked on a Mi 8, 2026-12-02

- [x] Semantic tokens, no per-screen hex or sp literals (Compose); widget and Advanced settings use `colors.xml`
- [x] Touch targets ≥48 dp (`DashLink` uses `minimumInteractiveComponentSize`), choice pills ≥44 dp segments
- [x] Pressed feedback on every control (ripple), no layout shift
- [x] Text contrast ≥4.5:1, control borders ≥3:1 (table above)
- [x] System font 1.3×: no clipping or overlap (the ring label now wraps inside the ring)
- [x] Reduced motion: with animator scale 0 two frames 0.9 s apart are identical; with it on they differ
- [x] Landscape: Home splits into status and controls; sub-screens centred at 640 dp
- [x] Safe areas: `systemBarsPadding` on every screen
- [x] TalkBack: ring announces its label; telltales announce label + on/off/needs-attention; choice pills
      expose `selected`; decorative icons beside text stay null
- [x] Colour is not the only indicator (every lamp and ring state has text)
- [x] Icons from one family (Material Rounded + the app's own vector drawables), vector only
- [ ] Tablet not tested (the app targets a phone mounted in the car)
- [ ] Light theme: not offered, by design (night driving, OLED, matches the car screen)
- n/a Forms, authentication, drag-only interactions, auto-rotating content: none in the app
