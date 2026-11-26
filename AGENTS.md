# Lexpira — UX, Visual Design & S Pen Interaction Guardrails

When designing, modifying, or tuning any reading, scrolling, overlay, or S Pen interaction in Lexpira, maximize calm, uninterrupted academic reading ergonomics above feature cleverness.

## 1. Reader Experience & Eye-Tracking Continuity
- **Avoid abrupt large viewport jumps:** During Reading Ruler auto-scroll, hover scroll, or reading-assist transitions, prefer calm, gradual, few-line smooth movements over sudden full-screen jumps so the reader never loses their place on the page.
- **Calm defaults for large tablet screens (14.6" Galaxy Tab S10 Ultra):** Keep default scroll speeds and animation durations gentle and easy to follow (e.g. continuous hover scroll ~`0.35` viewports/s with mild edge acceleration, animated step duration ~`340 ms`, modest default step fraction ~`35%`, and a low minimum speed setting down to `0.3x`).
- **Keep reading unobtrusive:** Any auto-scroll or overlay feedback should use subtle visual cues and dismiss stale hover dictionary popups when the page moves.

## 2. Strict Mode Separation (Pen Mode vs. Read Mode)
- **When Pen Mode is ON (`InkMode.WRITE` / `ERASE` / `LASSO`):**
  - The S Pen side button (`BUTTON_STYLUS_PRIMARY`) belongs exclusively to ink actions (eraser / lasso / configured stylus action).
  - Disable hover-button scrolling and Reading Ruler edge auto-scrolling completely so bringing the stylus near the screen to erase never shifts the page.
- **When Pen Mode is OFF (`InkMode.READ`):**
  - The S Pen side button must **never** trigger ink erasing or draw the eraser hover cursor, even when ink strokes exist on the page.
  - Allow hover-button scrolling and Reading Ruler edge auto-scrolling (when enabled in preferences and not in `PAGES` mode).

## 3. Safe Stopping & No Runaway Motion
- Immediately cancel active hover scrolling or Reading Ruler edge auto-scrolling on `ACTION_HOVER_EXIT`, `ACTION_DOWN`, handle drag release, or mode transition to Pen/`PAGES` mode so a parked ruler or lifted stylus never causes runaway scrolling.

## 4. UI Architecture & Anti-"Engineer-UI" Guardrails
- **No "Junk-Drawer" Overflow Menus (Hick's Law):** Cap `DropdownMenu` / overflow (`⋮`) menus at **6–8 items max**, grouped with `HorizontalDivider`s and leading icons. Never duplicate actions already visible in the `TopAppBar` or active toolbar, and never fill touch/stylus menus with verbose keyboard-shortcut rows (`PgUp`, `PgDn`, `Ctrl++`) — use compact inline steppers (e.g., `[- 100% +]`) or dedicated sheets instead.
- **Contained Side Panels & Bounded Overlays:** Side drawers, inspectors, and floating sheets (e.g., Margin Notes, search panels, comment threads) must never float transparently over PDF text. Always provide an explicit Material 3 container surface (`surfaceContainerLow` / `Surface`), clear visual border/elevation, bounded tablet widths (e.g., `280–460.dp` rather than unconstrained stretch), empty states, and an explicit close (`X`) affordance.
- **Calm TopAppBar & Icon/Swatch-First Toolbars:** Keep `TopAppBar` visually rhythmic (icon buttons + at most 1–2 compact segmented/status pills) so the document title retains breathing room. Floating contextual selection bars and S Pen docks must be compact capsules using icons and bordered color swatches with active indicators — never wide horizontal-scrolling strips of text `FilterChip`/`AssistChip`s, and never repeat inline actions inside `...` submenus.
- **Discoverable Navigation, Distinct Icons & Safe Destructive Actions:** Surface top-level destinations (*Library*, *Research Notebook*, *Vocabulary*, *Settings*) via adaptive navigation (`NavigationRail` on wide/tablet layouts, `NavigationBar` on compact widths) instead of burying them inside `⋮` menus. Never place two identical `MoreVert` (`⋮`) icons side-by-side (use semantic icons such as `Sort`, `Palette`, `Tune`), and place destructive actions (`Delete` / `Remove`) inside per-item overflow menus or confirmation flows rather than exposed single-tap card buttons.
- **Single-Language Copy & Design Token Consistency:** Never mix Turkish and English UI strings within the same screen, toolbar, or menu. Use `core:designsystem` tokens (`surfaceContainer*`, `LexpiraShapes`, `LexpiraTypography`) consistently across modules while keeping app chrome independent from PDF `ReadingAppearance`.

## 5. Designer Self-Critique Habit (Continuous UX Review)
- Whenever adding a new feature entry point or modifying any Compose screen, menu, toolbar, sheet, or card, actively critique your own design from a product designer's perspective before finalizing — and briefly share key UX trade-offs or proactive critiques with the user when relevant:
  1. **Anti-Bolt-On Check:** *"Am I appending a button/chip/menu row just because it is the fastest engineering hook, or does this belong in adaptive navigation, a grouped sheet, or a contextual surface?"*
  2. **Hierarchy & Redundancy Check:** *"Did I create duplicate controls, mixed text+icon clutter, ambiguous side-by-side icons, or scrolling text chips where compact icons/swatches communicate faster?"*
  3. **Tablet Immersion & Copy Check:** *"On a 14.6\" tablet (and in split-screen/windowed widths), does this UI preserve PDF canvas focus, bounded container widths, `≥48.dp` touch targets, and consistent single-language copy?"*
