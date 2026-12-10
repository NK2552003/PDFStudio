# PDF Tools — Design System & Motion Specification (`DesignSpec.md`)

This document is the single source of truth for the visual language, layout tokens, component architecture, and 17 UX & motion principles implemented across every screen in **PDF Tools**.

---

## 1. Design System Foundations (`:core:ui`)

### 1.1 Strict 4dp Spacing Grid (`AppSpacing`)
All screen padding, gaps, icon boxes, and touch targets are referenced via `com.pdftools.core.ui.theme.AppSpacing` (zero hardcoded `.dp` literals in feature screens, enforced by `DesignSystemLintTest`):

| Token | Value | Usage |
|---|---|---|
| `xs` | `4dp` | Micro-gaps, accent pills, step bar thickness |
| `sm` | `8dp` | Chip/button row gaps, tight internal spacing |
| `md` | `12dp` | Standard item gap (`itemGap`), card internal spacing |
| `lg` | `16dp` | Card content padding, control group spacing |
| `screenHorizontalPhone` | `20dp` | Screen horizontal safe margin on phones (`< 600dp`) |
| `xl` | `24dp` | Hero card padding, section accents |
| `sectionGap` | `28dp` | Vertical rhythm between major sections |
| `xxl` / `screenHorizontalTablet` | `32dp` | Screen horizontal margin on tablets (`>= 600dp`) |
| `huge` | `48dp` | Minimum accessible touch target (`minTouchTarget`), large structural steps |
| `primaryButtonHeight` | `56dp` | Thumb-zone primary CTA height (Fitts's law) |
| `dockHeight` | `64dp` | macOS frosted-glass bottom dock |

### 1.2 Safe Areas & Edge-to-Edge
- `enableEdgeToEdge()` is active in `MainActivity`.
- `ScreenScaffold` applies `WindowInsets.safeDrawing` (status bar, navigation bar, display cutout, IME).
- `StickyBottomActionBar` and `DockBar` apply `.navigationBarsPadding().imePadding()` so primary thumb-zone buttons never collide with gesture bars or software keyboards.

### 1.3 Typography & System Font Accessibility (`Type.kt`)
- **System Fonts by Default**: `useSystemFont = true` by default (`FontFamily.Default`), following the user's Android system typeface and font size scale cleanly up to **200% font scale** without clipping.
- An optional Settings toggle lets users switch to bundled Inter (`res/font/inter_*.ttf`).
- **Type Scale**:
  - `displayLarge` (Display): `34sp / 40sp Bold`, tracking `-0.5sp`
  - `headlineMedium` (Title): `24sp / 30sp SemiBold`, tracking `-0.35sp`
  - `headlineSmall` (Section): `20sp / 26sp SemiBold`, tracking `-0.2sp`
  - `bodyLarge` (Body): `16sp / 24sp Regular`
  - `labelLarge` (Label): `14sp / 20sp Medium`
  - `bodySmall` (Caption): `12sp / 16sp Regular`
- **Tabular Figures**: `TextStyle.tabular()` sets `fontFeatureSettings = "tnum"` on all numeric counters, percentages, file sizes, page indicators, and rolling odometers.

### 1.4 Shape Hierarchy (`AppShapes`)
- **Squircle** (`SquircleShape`, Lamé superellipse `n = 4.5`): icon tiles, hero tool glyphs, file badges.
- **Cards & Panels**: `20dp` rounded corners (`AppShapes.card`).
- **Inputs, Buttons & Segmented Controls**: `14dp` (`AppShapes.input` / `AppShapes.button`).
- **Bottom Sheets, Dialogs & Dock**: `28dp` (`AppShapes.sheet` / `AppShapes.dialog` / `AppShapes.dock`).

### 1.5 Three-Level Elevation & Frosted Glass (`GlassElevation`)
Expensive full-screen blur is avoided; translucency and specular borders are reserved for bars, sheets, dock, and section panels:
1. `FLAT` (`0dp` shadow, `0.72` dark / `0.88` light alpha): inline cards and option groups.
2. `RAISED` (`6dp` shadow, `0.82` dark / `0.92` light alpha): glass top bars, hero cards, active panels, toolbars.
3. `FLOATING` (`16dp` shadow, `0.90` dark / `0.96` light alpha): bottom sheets, dialogs, macOS `DockBar`, floating selection context menus, dragged items.

### 1.6 Category Accent & Contrast System (`Color.kt`)
- Each of the 12 `ToolCategory` values defines a WCAG AA (`>= 4.5:1`) verified `CategoryAccent` (`gradientStart`, `gradientEnd`, `onGradient = Color.White`, `iconTint`, `containerBg`).
- Tool screens wrap their content in `ProvideCategoryAccent(tool.primaryCategory)` so the squircle header glyph, workflow progress bar, primary CTA button, and processing progress ring all inherit the category gradient.
- Dark theme is the default (`DarkCanvas #0A0F18`, `DarkSurface #121926`), paired with a crisp Alabaster light palette (`LightCanvas #F3F6FB`, `LightSurface #FFFFFF`) and an animated circular reveal when toggling themes.

---

## 2. Motion Specification (`MotionSpec.kt`)

### 2.1 Durations
- `INSTANT = 90ms` (presses, reduced-motion crossfades)
- `FAST = 160ms` (exits, skeleton crossfades, toggles)
- `BASE = 260ms` (standard transitions, rolling digits, color changes)
- `SLOW = 420ms` (theme reveal, large modals)
- `HERO = 600ms` (progress rings, night-mode color matrix blend)
- `CHANGE_HIGHLIGHT = 600ms` (change-blindness highlight flash)
- `SHIMMER_CYCLE = 1400ms` (skeleton sweep)
- `CONFETTI_MAX = 950ms` (result celebration burst, strictly `< 1s`)

### 2.2 Easings & Springs
- **Enter**: `EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)`
- **Exit**: `EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)`
- **Move**: `Standard = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)`
- **Snappy Spring**: `dampingRatio = 0.75f, stiffness = 700f` (toggles, selection, shared bounds, drag snap)
- **Playful Spring**: `dampingRatio = 0.55f, stiffness = 400f` (result checkmark overshoot, favorite star pop, hero preview scale)
- **Gentle Spring**: `dampingRatio = 0.85f, stiffness = 200f` (staggered entrance translate, sheet settle)

### 2.3 Reduce Motion (`LocalReduceMotion`)
Triggered automatically if **either** the in-app **Reduce motion** switch in Settings is enabled **or** Android's system `ANIMATOR_DURATION_SCALE == 0f`. When active:
- Springs and slides collapse to `90ms–160ms` opacity crossfades.
- Overshoot, favorite star pop, wrong-password shake, confetti burst, stagger delays, shimmer sweep, and rubber-banding are disabled.

---

## 3. Reusable Component Library (`:core:ui`)
1. `ScreenScaffold` — large collapsing or pinned glass top bar, safe drawing insets, responsive horizontal padding (`20dp`/`32dp`).
2. `SquircleToolGlyph` / `ToolIconBox` — Lamé squircle gradient tile with top specular border.
3. `GlassCard` — 3-level frosted panel with press-scale anticipation when clickable.
4. `PrimaryButton` — single focal category-gradient CTA (`56dp` height, `14dp` radius, 4% press compression, haptic tap).
5. `TonalButton` — calm secondary action (`48dp+` height).
6. `DestructiveButton` — red-tinted separated action with `120ms` pre-pulse anticipation before firing.
7. `StickyBottomActionBar` — glass thumb-zone action dock anchored above navigation & IME insets.
8. `SectionHeader` — category gradient pill, `20/26` heading, `RollingNumber` count, optional "See all".
9. `ListRow` — accessible `48dp+` row with leading/trailing slots.
10. `AppChip` — `48dp` touch-target filter chip with category tint.
11. `SegmentedControl` — macOS-style spring-animated pill segment switcher.
12. `Stepper` — `48dp` `-`/`+` buttons, haptic ticks, `RollingNumber` with change highlight.
13. `SliderRow` — `48dp` hit zone, discrete haptic ticks, `RollingNumber` badge with change highlight.
14. `SwitchRow` — `48dp+` row hit area with playful spring thumb scale.
15. `FilePill` — file badge with `RollingNumber` size, change highlight, tap-to-preview, accessible remove.
16. `DockBar` — macOS floating frosted bottom dock with Von Restorff active pill highlight.
17. `RollingNumber` — odometer vertical sliding digits (`30ms` stagger, `tnum`, reduce-motion crossfade).
18. `SkeletonBox` / `SkeletonCrossfade` / `EmptyState` / `ErrorState` / `AppToastBanner` / `DohertyDebugOverlay`.
19. `FilePickerBottomSheet`, `PdfViewerDialog` / `PdfViewerSurface`, `PdfCanvasEditorFrame`, `PageThumbnailGrid`, `ReorderableList`, `PasswordDialog`, `SignaturePad`.

---

## 4. Mapping of All 17 UX & Motion Principles

| # | Principle | Implementation Rule | Screens & Files |
|---|---|---|---|
| 1 | **Rolling numbers** | `RollingNumber` vertical odometer digits (`tnum`, `30ms` stagger, crossfade under Reduce Motion) | `RollingNumber.kt`, `HomeScreen.kt` (tool counts), `CategoryGridSheet.kt`, `PdfToolExecutionScaffold.kt` (progress %, file sizes, % saved), `PageThumbnailGrid.kt` ("n selected"), `PdfViewerSheet.kt` (page x/y), `FilePickerBottomSheet.kt` (total size), `SettingsScreen.kt` (cache size), `ProtectUnlockUi.kt` & `MetadataFlattenPasswordUi.kt` (entropy, countdown), `OrganizePageToolsUi.kt` |
| 2 | **Staggering** | `Modifier.staggeredEntrance(index)` — `35ms` step, cap 8 items, fade + `12dp` slide on `graphicsLayer`, first composition only | `MotionSpec.kt`, `HomeScreen.kt`, `CategoryGridSheet.kt`, `HistoryScreen.kt`, `FilePickerBottomSheet.kt`, `PdfToolExecutionScaffold.kt` (result actions), `PageThumbnailGrid.kt` |
| 3 | **Exaggeration** | Playful spring `1.15x` result checkmark overshoot, `1.35x` favorite star pop, `6dp` wrong-password shake, `0.80f -> 1.0f` result preview pop | `MotionSpec.kt`, `PdfToolExecutionScaffold.kt`, `ToolCards.kt`, `PasswordDialog.kt`, `ProtectUnlockUi.kt` |
| 4 | **Shared elements & Predictive Back** | `SharedTransitionLayout` morphing squircle tile -> header glyph, container -> tool screen, progress ring -> result checkmark, file/page -> viewer; `PredictiveBackContainer` on every drill-down | `SharedTransitions.kt`, `PdfToolsNavGraph.kt`, `ToolCards.kt`, `PdfToolExecutionScaffold.kt`, `ToolWorkflowShell.kt`, `CategoryGridSheet.kt`, `HistoryScreen.kt`, `SettingsScreen.kt`, `PdfViewerSheet.kt`, `PageThumbnailGrid.kt`, `ViewCheckToolHost.kt` |
| 5 | **Scroll snap** | `rememberSnapFlingBehavior` on Home carousels, Viewer thumbnail strip, Saved signatures shelf; `HorizontalPager` snap on First-Run onboarding & Paged PDF Viewer | `HomeScreen.kt`, `FirstRunScreen.kt`, `PdfViewerSheet.kt`, `SignaturePad.kt` |
| 6 | **Rubber banding** | Exponential resistance `offset = distance * 0.55 ^ (|d|/viewport)` on sheet overscroll, reorder edge pulls, and viewer/editor pinch-zoom limits (`1x..4x`) | `MotionSpec.kt`, `FilePickerBottomSheet.kt`, `ReorderableList.kt`, `PdfViewerSheet.kt`, `PdfCanvasEditorChrome.kt` |
| 7 | **Labor illusion** | Live step label + circular category-gradient ring + `RollingNumber` %; holds `>= 700ms` when real work completes in `< 1.2s` without ever faking progress values | `MotionSpec.kt` (`LaborIllusion`), `PdfToolExecutionScaffold.kt` |
| 8 | **Doherty threshold (<400ms)** | Immediate press/ripple feedback (`< 100ms`), `DohertyLatencyMonitor` logs any interaction `> 400ms` and displays `DohertyDebugOverlay` in debug builds only | `MotionSpec.kt`, `SkeletonAndStates.kt`, `MainActivity.kt`, `HomeScreen.kt` |
| 9 | **Anticipation** | `4%` press-down scale compression (`pressScale`), `1.05x` drag lift + floating shadow, `8dp` swipe-delete nudge, `120ms` pre-pulse on destructive buttons, sheet handle bounce | `MotionSpec.kt`, `DesignComponents.kt`, `ToolCards.kt`, `ReorderableList.kt`, `HistoryScreen.kt`, `FilePickerBottomSheet.kt`, `RedactPdfUi.kt` |
| 10 | **Skeleton screens** | `SkeletonBox` (`1.4s` shimmer, paused under Reduce Motion) + `SkeletonCrossfade` (`>= 250ms` minimum hold, `160ms` crossfade) for grids, recents, thumbnails, and result preview | `SkeletonAndStates.kt`, `HistoryScreen.kt`, `FilePickerBottomSheet.kt`, `PageThumbnailGrid.kt`, `PdfToolExecutionScaffold.kt`, `PdfViewerSheet.kt`, `OrganizeContentToolsUi.kt` |
| 11 | **Fitts's law** | `48dp` min touch targets everywhere, `56dp` full-width thumb-zone `PrimaryButton` above nav inset, bottom-anchored `DockBar` and `PdfCanvasEditorFrame` toolbar | `DesignTokens.kt`, `DesignComponents.kt`, `PdfCanvasEditorChrome.kt`, `PdfToolExecutionScaffold.kt`, `ToolWorkflowShell.kt`, `HomeScreen.kt` |
| 12 | **Von Restorff effect** | Strict single filled category-gradient `PrimaryButton` per viewport; secondary actions use calm `TonalButton`s; active `DockBar` item holds the sole glowing pill; destructive actions isolated in red | `DesignComponents.kt`, `PdfToolExecutionScaffold.kt`, `ToolWorkflowShell.kt`, `HomeScreen.kt`, `RedactPdfUi.kt`, `OrganizePageToolsUi.kt` |
| 13 | **Change blindness** | `Modifier.changeHighlight` (`600ms` tint fade) on slider/stepper/file-pill/reordered-item/canvas/password updates; circular reveal theme toggle; Undo `AppToastBanner` on swipe-delete | `MotionSpec.kt`, `DesignComponents.kt`, `ReorderableList.kt`, `PageThumbnailGrid.kt`, `PdfCanvasEditorChrome.kt`, `HistoryScreen.kt`, `MainActivity.kt`, `MetadataFlattenPasswordUi.kt` |
| 14 | **Interruption motion** | `Animatable` & spring-driven `animate*AsState` re-target mid-flight with preserved velocity; `PredictiveBackContainer` cancels smoothly back to rest; responsive Cancel on Progress screen | `SharedTransitions.kt`, `DesignComponents.kt`, `PdfToolExecutionScaffold.kt`, `PdfViewerSheet.kt` |
| 15 | **Peak-end rule** | Result celebration (`1.15x` checkmark, `< 1s` particle burst, haptic, `RollingNumber` savings, scale-in preview), frosted save toast, calm `EmptyState` & `ErrorState` | `PdfToolExecutionScaffold.kt`, `SkeletonAndStates.kt`, `HistoryScreen.kt`, `HomeScreen.kt`, `OrganizeContentToolsUi.kt` |
| 16 | **Flinging** | `rememberTunedFlingBehavior` (`splineBasedDecay`) with low-friction glide on long horizontal carousels & page grids; thumbnail decode pauses while flinging fast (`isScrollInProgress`) | `MotionSpec.kt`, `HomeScreen.kt`, `PageThumbnailGrid.kt`, `PdfViewerSheet.kt` |
| 17 | **Reduce motion** | App-level Settings toggle + system `ANIMATOR_DURATION_SCALE == 0f` respected globally via `LocalReduceMotion` across every animation, shimmer, rubber-band, and celebration | `UserPreferencesRepository.kt`, `Theme.kt`, `MotionSpec.kt`, `SettingsScreen.kt`, `MainActivity.kt` |
