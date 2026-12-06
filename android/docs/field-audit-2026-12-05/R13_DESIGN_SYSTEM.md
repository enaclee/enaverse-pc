# ENAVERSE R13 — native design system (70016 candidate)
Base: successful R12 commit f03fbe8766ba2c955a6dcf41a403258c96d0cc3b, run 49. Scope: active Android UI only; no changes to core, feed, storage, permissions, model gate or trading behavior.

## Evidence and audit
R12 Android device-test report artifact 15959078751, workspace-screens: five inspected 320×640 emulator images (offline market, chart, CScalp, export, settings). The source also exposes native full-screen, microstructure dialogs and four analytical panels. Offline images do not verify live-market performance or all interaction states.

| Surface | R12 finding | R13 action |
|---|---|---|
| Market header / assets / timeframes | irregular padding and identical heavy controls; dense horizontally scrolling rows | unified 4/8/12/16/24 spacing, 48dp target with inset visual face, scrolling rows |
| Main chart / price | weak hierarchy, fixed 330dp height | semantic price typography, bounded responsive chart height, shared palette, grid, more consistent label margins |
| Full-screen | separate lower toolbar consumes height; 30/34dp targets; narrow rail | calculations action in timeframe row; 48dp controls; adaptive header and 64dp rail, viewport uses remaining height |
| Footprint / Heatmap | duplicate headings, small text, controls can overflow | clear section headers, scrolling window presets, larger plot areas, shared palette |
| Delta / OI / Basis / Momentum / Forecast | inconsistent backgrounds, offline light-mode colors | explicit theme before data, shared semantic colors, 8dp spacing |
| Export | primary ZIP action looks secondary | emphasized existing one-touch ZIP; no new action |
| Settings / dialogs | uneven card geometry, empty text takes space, OS dialog theme mismatch | shared cards, heading semantics, hide empty text, matching dark/light native dialogs |

## Tokens
4/8/12/16/24dp; screen gutters 12/16/24dp by width; radius 8 control /12 card; touch 48dp; caption 12sp, body 14sp, title 16sp, brand 24sp, price 28sp. System sans-serif and tabular digits where font supports. Monochrome surfaces and semantic buy/sell, accent, warning. Existing custom chart graphics retain their actual data and calculations.

## Verification
- New unit checks for token geometry and text/buy/sell contrast on both surfaces.
- Required Android test verifies visible native button geometry, theme switch and full-screen controls. Captures design-dark, design-light, design-fullscreen; reports collected on both emulator jobs.
- Original mandatory CI, side-by-side installation and original data marker retained. No permission or database changes.
- Google references: https://developer.android.com/design/ui/mobile/guides/layout-and-content/grids-and-units ; https://developer.android.com/design/ui/mobile/guides/foundations/accessibility ; https://developer.android.com/design/ui/mobile/guides/layout-and-content/adapt-layout ; https://ai.google.dev/gemini-api/docs/aistudio-build-mode (annotation-driven iterative review, not a claim that AI Studio ran).
- Product Design Work tools unavailable in current chat, not executed. Post-build screenshots must be inspected, including both themes and full-screen. Full accessibility compliance, all window sizes/font scales, real-device rendering, live-feed latency and GPU performance are not established. Canvas labels are density-based rather than fully scalable sp; planned accessibility follow-up.

## Launcher icon patch (70017)
User-provided original black-and-white image, resized to 192×192 WebP without redrawing. Adaptive launcher icon uses a black background and inset original bitmap to protect the mark from launcher masks. Application and round icon reference the same resource. No app ID, signing, data, or analytical changes.

## Launcher label correction (70018)
The user requires exactly `Enaverse` as the Android launcher label, including the side-by-side build. Removed the display-only Preview suffix; package ID and isolation remain unchanged. Mandatory APK badging and installed-application label checks verify the exact spelling. Two installed versions may have the same visible name.
