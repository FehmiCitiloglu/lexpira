# Stylus / S Pen capabilities on Android — public API research

Research date: 2026-10-27. Sources: developer.android.com reference + guides, AOSP source (android.googlesource.com), developer.samsung.com. Every capability is classified as **PUBLIC_API_AVAILABLE**, **NOT_AVAILABLE**, or **UNKNOWN**. Nothing in this document asserts what any specific device (including the Galaxy Tab S10 Ultra) supports — device support is a runtime question (see [What we can verify without hardware](#what-we-can-verify-without-hardware)).

Classifications mean:

- **PUBLIC_API_AVAILABLE** — the class/method exists in the public SDK and is documented. Says nothing about device support. API-level floors and caveats are noted inline.
- **NOT_AVAILABLE** — no public API or public contract exists in the documented surface.
- **UNKNOWN** — documentation is silent, contradictory, or vendor-only; do not build on it without on-device verification.

---

## 1. Scope

What this document covers:

- The Android `MotionEvent` stylus model: tool types, axes, buttons, batching, hover, cancellation.
- Palm rejection: what the AOSP framework actually documents vs. what vendors do.
- Input-device capability detection and `InputManager` entry points.
- Hover pointer icon control (`PointerIcon`, `View.setPointerIcon`, `onResolvePointerIcon`, `onHoverEvent`).
- Samsung's public surface: S Pen Remote SDK / Air Actions, DeX guidance, Samsung Notes interop.
- What Android 15 (API 35) / Android 16 (API 36) add for stylus, per reference "Added in API level" markers.
- Implications for a hover-to-word feature (hover → viewport coords → page coords → text geometry → word hit-test).

Out of scope: inking/rendering libraries (Jetpack Ink, low-latency graphics, motion prediction — mentioned only where they document input behavior), and any claim about Galaxy Tab S10 Ultra hardware behavior.

---

## 2. MotionEvent stylus model

Primary sources: `android.view.MotionEvent` reference + "Advanced stylus features" guide (both fetched in full; see Evidence log).

### 2.1 Pointers and tool types

A `MotionEvent` carries one or more pointers; each pointer has an index (0..`getPointerCount()-1`, order undefined and unstable) and an id (`getPointerId(int)`, stable for the pointer's lifetime). Per-pointer tool type:

| Constant | Value | Meaning | Status |
|---|---|---|---|
| `TOOL_TYPE_UNKNOWN` | 0 | unknown/irrelevant tool | PUBLIC_API_AVAILABLE |
| `TOOL_TYPE_FINGER` | 1 | finger | PUBLIC_API_AVAILABLE |
| `TOOL_TYPE_STYLUS` | 2 | stylus (incl. S Pen tip) | PUBLIC_API_AVAILABLE |
| `TOOL_TYPE_MOUSE` | 3 | mouse | PUBLIC_API_AVAILABLE |
| `TOOL_TYPE_ERASER` | 4 | eraser, or stylus used inverted | PUBLIC_API_AVAILABLE |
| `TOOL_TYPE_PALM` | 5 | "palm and should be rejected" | NOT_AVAILABLE to apps — `@hide` in AOSP `MotionEvent.java` |

API: `MotionEvent.getToolType(int pointerIndex)` (API 14+). Canonical filter pattern from the Android docs:

```kotlin
val isStylus = MotionEvent.TOOL_TYPE_STYLUS == event.getToolType(pointerIndex)
val isEraser = MotionEvent.TOOL_TYPE_ERASER == event.getToolType(pointerIndex)
```

Key documented fact (from `InputDevice.SOURCE_STYLUS` reference): **one event may contain pointers of different tool types** (e.g. one `TOOL_TYPE_FINGER` + one `TOOL_TYPE_STYLUS`), so tool type must be checked per pointer, regardless of `getSource()`.

### 2.2 Axes

Access: `MotionEvent.getAxisValue(int axis, int pointerIndex)` / `getAxisValue(int)` (pointer 0), plus first-pointer convenience getters.

| Axis | Documented return value | Status |
|---|---|---|
| `AXIS_X` / `AXIS_Y` (`getX()`/`getY()`) | Position in the receiving view's coordinate space | PUBLIC_API_AVAILABLE |
| `AXIS_PRESSURE` (`getPressure()`) | Touchscreen/touchpad: pressure of finger/stylus, nominally 0..1 ("higher values can be returned depending on the screen calibration"). Mouse: 1 if primary button pressed else 0 | PUBLIC_API_AVAILABLE |
| `AXIS_ORIENTATION` (`getOrientation()`) | For a stylus: "the direction in which the stylus is pointing in relation to the vertical axis of the current orientation of the screen", range −π..π (0 = up, −π/2 = left, ±π = down, π/2 = right). For fingers: −π/2..π/2 (contact major axis) | PUBLIC_API_AVAILABLE |
| `AXIS_TILT` | "The tilt angle of the stylus in radians" | PUBLIC_API_AVAILABLE |
| `AXIS_DISTANCE` | "The distance of the stylus from the screen", 0.0 = contact, larger = farther. **Docs explicitly warn: hover distance depends on the manufacturer of both screen and stylus — "don't rely on precise values for app-critical functionality"** | PUBLIC_API_AVAILABLE (values device-specific — treat magnitudes as UNKNOWN) |

Each pointer in a multi-touch event carries its own axis values.

API 34 (Android 14) also added gesture-delta axes (`AXIS_GESTURE_X_OFFSET`, `AXIS_GESTURE_Y_OFFSET`, `AXIS_GESTURE_SCROLL_X_DISTANCE`, `AXIS_GESTURE_SCROLL_Y_DISTANCE`, `AXIS_GESTURE_PINCH_SCALE_FACTOR`); the docs state these are relative per-sample values, "only set on the first pointer", and must be consumed for **all** batched historical samples before current values. What hardware generates them on Samsung tablets is UNKNOWN.

### 2.3 Event actions (contact)

`ACTION_DOWN` / `ACTION_POINTER_DOWN` (contact), `ACTION_MOVE`, `ACTION_UP` / `ACTION_POINTER_UP` (release), `ACTION_CANCEL` (gesture aborted). The set from `ACTION_DOWN` to `ACTION_UP`/cancel for one pointer is a "motion set". `getActionMasked()` + `getActionIndex()` identify which pointer changed on `ACTION_POINTER_DOWN/UP`.

---

## 3. Hover

Status: **PUBLIC_API_AVAILABLE** (whole section), since early API levels (hover action constants documented as added by API 12–14 at the latest).

Hover actions (from `MotionEvent` reference):

| Action | Constant | Documented behavior |
|---|---|---|
| `ACTION_HOVER_ENTER` | 9 | "The pointer is not down but has begun to hover over a window or view." Docs: occurs for styluses "hovering over the screen or drawing tablet but has not touched it". Always delivered to the window/view under the pointer. |
| `ACTION_HOVER_MOVE` | 7 | "The pointer moved while hovering." "The motion contains the most recent point, as well as any intermediate points since the last hover move event" (i.e. hover moves can carry historical samples too). |
| `ACTION_HOVER_EXIT` | 10 | "The pointer is no longer hovering"; also emitted when a mouse button press puts the pointer into "down" state (followed by `ACTION_DOWN`). Delivered to the previously-hovered view. |

Dispatch — direct quotes from the reference: hover actions "are not a touch event so it is delivered to `View.onGenericMotionEvent(MotionEvent)` rather than `View.onTouchEvent(MotionEvent)`". Additional documented entry points (from `View` reference):

- `View.onHoverEvent(MotionEvent)` — "Implement this method to handle hover events."
- `View.onHoverChanged(boolean)` — hover state changes.
- `View.setOnHoverListener(View.OnHoverListener)` — "Register a callback to be invoked when a hover event is sent to this view."
- `View.onGenericMotionEvent(MotionEvent)` / `View.OnGenericMotionListener` — the Android-Developers hover article confirms hover is delivered here (and via `pointerInteropFilter` in Compose), **not** through `OnTouchListener`.

Hover distance axis: `AXIS_DISTANCE` (see above). The Android Developers hover article ("Enrich stylus and mouse experiences with hover") states most styluses hover ~10 mm, varying by manufacturer, and explicitly advises: **"a stylus is not a mouse … don't show a cursor for the stylus."**

Hover exit quirk: `FLAG_HOVER_EXIT_PENDING` exists in AOSP `MotionEvent.java` but is `@hide` ("only set on `ACTION_HOVER_MOVE` … immediately followed by `ACTION_HOVER_EXIT` … to prevent generating redundant `ACTION_HOVER_ENTER` events") — **NOT_AVAILABLE** to apps.

---

## 4. Buttons and eraser

Status: **PUBLIC_API_AVAILABLE**.

- `MotionEvent.getButtonState()` — "state of all buttons that are pressed such as a mouse or stylus button"; docs recommend checking it at `ACTION_DOWN`.
- Button constants (bit flags):

| Constant | Value | Notes |
|---|---|---|
| `BUTTON_PRIMARY` | 1 | "not set in response to simple touches with a finger or stylus tip. The user must actually push a button." |
| `BUTTON_SECONDARY` | 2 | right mouse button |
| `BUTTON_TERTIARY` | 4 | middle mouse button |
| `BUTTON_BACK` / `BUTTON_FORWARD` | 8 / 16 | may be delivered as `KEYCODE_BACK`/`KEYCODE_FORWARD` |
| `BUTTON_STYLUS_PRIMARY` | 32 | primary stylus side button |
| `BUTTON_STYLUS_SECONDARY` | 64 | secondary stylus side button |

- `MotionEvent.getActionButton()` — which button changed during `ACTION_BUTTON_PRESS` / `ACTION_BUTTON_RELEASE` (mouse-style click actions).
- Eraser: `TOOL_TYPE_ERASER` on the pointer ("a stylus being used in an inverted posture"). There is **no separate eraser API** — apps route eraser pointers themselves. Whether an S Pen's eraser end (or S Pen Pro's side-button-eraser mode) reports `TOOL_TYPE_ERASER` on Galaxy tablets is **UNKNOWN** without hardware.

---

## 5. Historical (batched) input

Status: **PUBLIC_API_AVAILABLE**.

Documented model: "Android batches input events and delivers them once per frame. A stylus can report events at much higher frequencies than the display." (Input compatibility guide.) To consume every sample in time order: iterate `getHistorySize()` samples first, then the current sample — the reference ships this exact pattern (`getHistoricalEventTime(h)` + `getHistoricalX(p, h)` / `getHistoricalY(p, h)`, then `getEventTime()` + `getX(p)`/`getY(p)`).

APIs:

- `getHistorySize()`
- `getHistoricalX/Y(int pointerIndex, int pos)` (+ first-pointer overloads)
- `getHistoricalPressure(...)`, `getHistoricalOrientation(...)`, `getHistoricalSize/ToolMajor/ToolMinor/TouchMajor/TouchMinor(...)`
- `getHistoricalAxisValue(int axis, int pointerIndex, int pos)` — the input-compatibility guide explicitly recommends this for `AXIS_TILT`/`AXIS_ORIENTATION`/pressure trails
- `getHistoricalEventTime(int pos)`

Important documented caveat for the `AXIS_GESTURE_*` axes (API 34): relative values are per-sample, not accumulated — consume all historical values before current values.

---

## 6. Palm rejection & gesture arbitration

### 6.1 What the framework actually does (documented)

Sources: Android 13 large-screens release notes, "Advanced stylus features", stylus palm-rejection cookbook.

- Palm rejection "is a mechanism that detects this behavior and notifies you that the last `MotionEvent` set should be canceled" — **it is cancellation-after-the-fact, not suppression**. The Android 13 notes are explicit: "The touch event can be reported to your app **before** the system recognizes and disregards the event as an accidental palm touch." Apps must therefore keep input history and roll back strokes/selections.
- Pre-Android 13: only single-pointer cancellation was detectable — system sent `ACTION_CANCEL` when the palm was the only pointer; with other pointers down it sent `ACTION_POINTER_UP` (indistinguishable from a real release).
- Android 13 (API 33)+: `MotionEvent.FLAG_CANCELED` (value 32, via `MotionEventFlag.CANCELED`) is set on `ACTION_CANCEL` (always) and on `ACTION_POINTER_UP` when "the pointer going up was an unintentional user touch … typically set when the user was accidentally touching the screen, such as by gripping the device, or placing the palm on the screen." Doc guidance: on `ACTION_POINTER_UP` + `FLAG_CANCELED`, abort click handlers / end-of-drawing actions; find the pointer via `getPointerId(getActionIndex())`, drop it from history, re-render.
- The framework does classify palms internally (`TOOL_TYPE_PALM`, `@hide`) but exposes only the cancellation outcome to apps.
- Navigation gestures also produce `ACTION_CANCEL`; the docs recommend `WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` and inset handling to reduce accidental cancels on edge canvases.

**Vendor behavior (Samsung et al.)**: whether the touchscreen/digitizer suppresses palm contacts before dispatch, the quality of rejection, and any pen-active-ignores-touch behavior are **UNKNOWN** — not documented publicly. Assume nothing beyond the cancellation contract above.

### 6.2 Gesture arbitration (pen vs touch vs mouse)

Documented building blocks, all **PUBLIC_API_AVAILABLE**:

- Per-pointer `getToolType()` — the officially recommended discriminator (see §2.1).
- `MotionEvent.getSource()`: stylus contact arrives as touchscreen-class input with `SOURCE_STYLUS` (input-compatibility guide: "A stylus event is reported as a touchscreen event by `View#onTouchEvent()` or `View#onGenericMotionEvent()` and contains a `MotionEvent#getSource()` of type `SOURCE_STYLUS`"). Mouse: `SOURCE_MOUSE`; external drawing tablets: `SOURCE_MOUSE` combined with `SOURCE_STYLUS`.
- Hover vs touch routing is done by the framework (hover → `onGenericMotionEvent`/`onHoverEvent`, touch → `onTouchEvent`).
- `ViewGroup.onInterceptTouchEvent` / `ViewParent.requestDisallowInterceptTouchEvent` for parent/child arbitration between scroll containers and a canvas.
- `MotionEvent.getClassification()` (API 29) with `CLASSIFICATION_AMBIGUOUS_GESTURE` / `CLASSIFICATION_DEEP_PRESS` etc. — documented for gesture disambiguation; relevance to stylus streams is UNKNOWN (constants describe touch/trackpad gestures).
- Android's input-compatibility guidance for advanced pointer handling: implement `onGenericMotionEvent()` and distinguish `SOURCE_MOUSE` vs `SOURCE_TOUCHSCREEN`; movement → `ACTION_HOVER_MOVE`, buttons → `ACTION_BUTTON_PRESS`/`ACTION_BUTTON_RELEASE` + `getButtonState()`, wheel → `ACTION_SCROLL` (`AXIS_VSCROLL`).

There is **no public "pen wins over touch" arbitration API** — apps implement the policy themselves (e.g. ignore `TOOL_TYPE_FINGER` while a `TOOL_TYPE_STYLUS` pointer is down). NOT_AVAILABLE as a framework service.

---

## 7. InputDevice / InputManager stylus capability detection

All items **PUBLIC_API_AVAILABLE** unless noted.

`android.view.InputDevice`:

- `InputDevice.getDeviceIds()` / `InputManager.getInputDevice(id)`; `getSources()` bitmask.
- `SOURCE_STYLUS` (0x4002|class bits, value 16386): "this bit merely indicates that an input device is **capable** of obtaining input from a stylus" — capability, not per-event attribution (use `getToolType` for that). Also `SOURCE_MOUSE` (8194; with `SOURCE_STYLUS` = external drawing tablet), `SOURCE_TOUCHSCREEN`, `SOURCE_TOUCHPAD`.
- `SOURCE_BLUETOOTH_STYLUS`: "The input device is a Bluetooth stylus" (AOSP `InputDevice.java`) — capability bit only.
- `getMotionRange(axis, source)` → `InputDevice.MotionRange` (`getMin()`/`getMax()`/`getRange()`): non-null range for `AXIS_PRESSURE`/`AXIS_TILT`/`AXIS_ORIENTATION`/`AXIS_DISTANCE` under `SOURCE_STYLUS` is the documented way to detect which stylus axes a device reports. Null = axis unsupported.
- `getVendorId()/getProductId()/isExternal()/getName()`.

`android.hardware.input.InputManager`:

- `getInputDevice(int)`, `getInputDeviceIds()`
- `registerInputDeviceListener(InputDeviceListener, Handler)` / `unregisterInputDeviceListener(...)` — hot-plug notifications ("input devices are added, removed or changed").
- `getHostUsiVersion(Display)` → `android.hardware.input.HostUsiVersion` (`getMajorVersion()`/`getMinorVersion()`) — "the version of the Universal Stylus Initiative (USI) protocol supported by the given display, or null" (both added API 34).
- `isStylusPointerIconEnabled()` (API 34) — "Check if showing a `PointerIcon` for styluses is enabled." Directly relevant to hover UI (system may or may not draw a hover pointer icon for styluses).
- `getInputDeviceViewBehavior(int deviceId)` → `InputDevice.ViewBehavior` (API 35) — "Provides information on how views processing `MotionEvent`s generated by this input device should respond to the events" (doc example: applying scrolling behavior). Peripheral customization APIs (`getPeripheralCustomization`, `isKeyAllowedForCustomization`, …) also exist; their behavior on Samsung devices is UNKNOWN.

---

## 8. Hover pointer icon APIs

All **PUBLIC_API_AVAILABLE**:

- `View.setPointerIcon(PointerIcon)` — "Set the pointer icon to be used for a mouse pointer in the current view."
- `View.onResolvePointerIcon(MotionEvent, int pointerIndex)` — "Resolve the pointer icon that should be used for specified pointer in the motion event" (override point for per-hover-state icons).
- `PointerIcon.getSystemIcon(Context, int type)`, `PointerIcon.create(Bitmap, hotSpotX, hotSpotY)`, `PointerIcon.load(Resources, int)`.
- `PointerIcon` types: `TYPE_ARROW` (1000), `TYPE_CONTEXT_MENU`, `TYPE_HAND` (1002), `TYPE_HELP`, `TYPE_WAIT`, `TYPE_CELL`, `TYPE_CROSSHAIR` (1007), `TYPE_TEXT` (1008), `TYPE_VERTICAL_TEXT`, `TYPE_ALIAS`, `TYPE_COPY`, `TYPE_NO_DROP`, `TYPE_ALL_SCROLL`, resize arrows, `TYPE_ZOOM_IN/OUT`, `TYPE_GRAB/GRABBING`, `TYPE_NULL` (hide), `TYPE_HANDWRITING` (API 34). `TYPE_DEFAULT` is **deprecated in API 35** ("same as using `TYPE_ARROW` … or use a `null` `PointerIcon` … to show the default pointer icon").
- Hover state APIs for visual feedback: `View.isHovered()`, `View.onHoverChanged()`, `android:state_hovered` drawable state (used in Samsung's own DeX guidance).
- Compose: `Modifier.hoverable` / `InteractionSource.collectIsHoveredAsState()` / `pointerInteropFilter` (Jetpack; per Android Developers hover article).

Whether the stylus hover pointer icon is drawn at all is a system setting — check `InputManager.isStylusPointerIconEnabled()` rather than assuming.

---

## 9. Samsung-specific public surface

### 9.1 S Pen Air Actions / Bluetooth remote

Status: **PUBLIC_API_AVAILABLE (SDK + documented manifest contract), device support UNKNOWN**.

What Samsung publishes (developer.samsung.com/galaxy-spen-remote, /galaxy/pen):

- **S Pen Remote SDK** (`com.samsung.android.sdk.penremote.SpenRemote`): "methods for initializing the S Pen Remote SDK and for checking whether the S Pen Remote feature is supported" (`SpenRemote.isSupportedFeature(...)` per the API reference index). Features: side button pressed/released; motion coordinates (2-D device movement, relative to previous position, range −1.0..1.0).
- Platform caveat quoted from the SDK page: "The package uses a static Java library that depends on internal Android framework modules. It means that this package only runs on devices that support those modules. Some Samsung Smart Devices do not support S Pen Remote as it requires devices of the Note series."
- Samsung's published support matrix (Air Actions page) lists: Note 9 (button only), Note 10/20, S22 Ultra, **Tab S6/S7/S8 series**, S Pen Pro (button + directional/circle gestures). **Tab S10 Ultra is not listed anywhere in these docs → support UNKNOWN. Do not assume.**
- Event delivery mechanism (Air Actions guide): BLE event → S Pen Framework → converted to **`KeyEvent`s** delivered to the app's normal key callback. Apps declare a `com.samsung.android.support.REMOTE_ACTION` intent-filter + `meta-data` pointing at a `res/xml/*.xml` `<remote-actions>` file (`<action id label priority trigger_key repeatable>` with `<preference name="gesture" value="click|double_click|swipe_left|swipe_right|swipe_up|swipe_down|circle_ccw|circle_cw"/>`). Constraints documented by Samsung: **one RemoteAction per app**; the user must manually enable Air Actions per app (Settings > Advanced features > S Pen > Air actions); default-on (`enable_key` attribute) requires special permission from Samsung (spen.sec@samsung.com).
- Samsung blog guidance ("Avoid Common Mistakes When Using the S Pen Remote SDK"): Note 9 S Pen doesn't support the Remote SDK's motion events; the enable-per-app step is easy to miss.

Classification: the SDK/manifest contract = PUBLIC_API_AVAILABLE; "does this work on Tab S10 Ultra / current One UI" = UNKNOWN pending on-device check of `SpenRemote.isSupportedFeature()` and Settings availability.

### 9.2 Legacy Samsung pen SDKs

- Old **S Pen SDK** (libspen23.jar, `SCanvasView`, `SPenGestureLibrary`) — 2012–2013-era tutorials are still hosted (developer.samsung.com/s-pen-sdk/technical-docs). Current availability/support status: **UNKNOWN (treat as legacy/dead)**. The FAQ "Pen website" link (developer.samsung.com/galaxy/pen) now resolves to the S Pen Remote SDK page, which suggests the old Pen SDK has been retired from the public portal.
- **SmartClip** (Samsung Look SDK) — S Pen screen capture with app-supplied text/URL/URI metadata; only referenced in legacy Samsung FAQ pages. Status: **UNKNOWN (legacy)**.
- Samsung **Handwriting SDK** package names appear in third-party manifest dumps (`com.samsung.android.sdk.handwriting.*` permissions) but there is no current public SDK documentation. Status: **UNKNOWN / NOT_AVAILABLE as documented API**.

### 9.3 Samsung Notes interoperability

Status: **NOT_AVAILABLE** (no public SDK or documented intent contract).

- No Samsung Notes SDK, content-provider contract, or intent API appears anywhere on developer.samsung.com (searched Samsung dev docs and FAQ pages).
- Samsung Notes (`com.samsung.android.app.notes`) is a preinstalled system app whose components are mostly non-exported (third-party manifest dumps); the Play listing documents user features only.
- The only generic route is standard Android interop (e.g. `ACTION_SEND`/`ACTION_VIEW` share targets) — platform APIs, not a Samsung contract. Note Samsung Notes' own manifest carries the `com.samsung.android.support.REMOTE_ACTION` meta-data (it consumes Air Actions like any other app), which is evidence of the Air Actions contract, not a Notes interop API.
- Related platform surface (not Samsung-specific): `RoleManager.ROLE_NOTES` (API 34) "the name of the notes role" + `createRequestRoleIntent()`; and ChromeOS's note-taking intent `org.chromium.arc.intent.action.CREATE_NOTE` (documented in the input-compatibility guide). Whether Samsung's launcher/pen UX routes anything through `ROLE_NOTES` on Galaxy devices is UNKNOWN.

---

## 10. DeX input considerations

Status: standard-input parts **PUBLIC_API_AVAILABLE** (documented on developer.samsung.com/samsung-dex); S Pen–specific DeX behavior **UNKNOWN** (no public docs found).

Documented in "Optional Compatibility features" (developer.samsung.com/samsung-dex/modify-optional.html):

- **Mouse right-click**: expected as contextual menu. Pattern Samsung documents: `onTouchEvent` with `event.getAction() == ACTION_DOWN && event.getButtonState() == MotionEvent.BUTTON_SECONDARY` → `showContextMenu(x, y)`. (Google's `EditText` gets text-selection/context behavior for free.)
- **Mouse-wheel zoom**: `onGenericMotion` + `ACTION_SCROLL` + `getAxisValue(AXIS_VSCROLL)` (−1.0 down / 1.0 up).
- **Mouse icon change on hover**: point to `PointerIcon` / `View.setPointerIcon` / `View.onResolvePointerIcon`, and `android:state_hovered` drawables. (Their sample XML also shows `android:state_finger_hovered` — **not a public framework attribute**; undocumented vendor attr, status UNKNOWN.)
- Keyboard shortcuts (Ctrl+Z/X/C/A, Alt-Tab, Esc…), drag & drop, ListView/ScrollView wheel scrolling: standard Android, expected to work.
- Window sizing meta-data: `com.samsung.android.dex.launchwidth` / `launchheight` (dp; 0 = fullscreen), `com.samsung.android.dex.transient_bar_delay` (ms), `ActivityOptions.setLaunchBounds()` alternative.
- Samsung's DeX overview page lists mouse-over focus, text selection by double click, resizable multi-window as DeX features.
- Samsung Internet note: "In Samsung DeX mode, mouse events are processed as mouse events (In mobile mode, mouse events are transferred to touch events)."

Implications: in DeX, hover/cursor semantics follow the mouse path (`SOURCE_MOUSE`, `ACTION_HOVER_MOVE`, pointer icons). Whether the S Pen still delivers `TOOL_TYPE_STYLUS` hover events in DeX mode, and how pen input maps to the DeX window coordinate space, is **UNKNOWN** — no public documentation found.

---

## 11. Android 15 / 16 (API 35 / 36) — stylus-relevant changes

Checked via reference-page "Added in API level" markers (the api_diff web UI is JS-rendered and returned no data; the Android 15/16 "Features and APIs" pages contain no stylus section).

- **API 35 (Android 15)**: no new stylus APIs found in `MotionEvent`/`InputDevice`/`PointerIcon`. New: `InputManager.getInputDeviceViewBehavior(int)` → `InputDevice.ViewBehavior` ("how views processing `MotionEvent`s generated by this input device should respond" — e.g. scroll behavior hints). Changed: `PointerIcon.TYPE_DEFAULT` **deprecated in API 35** (use `TYPE_ARROW` or `null` icon). Public API status: PUBLIC_API_AVAILABLE / deprecated respectively. Behavior of `ViewBehavior` on Samsung devices: UNKNOWN.
- **API 36 (Android 16)**: no stylus-specific additions found in `MotionEvent`/`PointerIcon`/`InputManager` (the View's API-36 additions are drag flags, supplemental description, jank reporting). The Android 16 features page themes input work toward **desktop windowing / connected displays** ("foundational platform support for connected displays" per I/O 2025 coverage), not pen input. Status: nothing to adopt for stylus specifically = NOT_AVAILABLE (new stylus APIs).
- **API 34 (Android 14)** is where the modern stylus stack lives, so target-API choices should account for it: stylus handwriting delegation (`View.setIsHandwritingDelegate`, `setHandwritingDelegatorCallback`, `setAutoHandwritingEnabled`, `setHandwritingBoundsOffsets`), `PointerIcon.TYPE_HANDWRITING`, `InputManager.getHostUsiVersion()`/`isStylusPointerIconEnabled()`, `HostUsiVersion`, `RoleManager.ROLE_NOTES`, `MotionEvent` `AXIS_GESTURE_*` axes.
- **Jetpack (not platform)**: the current Google-recommended inking stack is the **Ink API** (`androidx.graphics:graphics-ink`, launched around the "Cahier" sample, Oct 2025), plus `androidx.graphics:graphics-core` (front-buffer low latency, API 29+) and `androidx.input:input-motionprediction`. These consume `MotionEvent`s; they add no input discovery APIs.

---

## 12. Capability classification table

| # | Capability | Status | Class / method / constant |
|---|---|---|---|
| 1 | Per-pointer tool type | PUBLIC_API_AVAILABLE | `MotionEvent.getToolType(int)`, `TOOL_TYPE_STYLUS/ERASER/MOUSE/FINGER` |
| 2 | Palm tool classification | NOT_AVAILABLE | `TOOL_TYPE_PALM` is `@hide` in AOSP |
| 3 | Pressure | PUBLIC_API_AVAILABLE | `getAxisValue(AXIS_PRESSURE)`, `getPressure()`, `getHistoricalPressure()` |
| 4 | Tilt | PUBLIC_API_AVAILABLE | `AXIS_TILT` (radians) |
| 5 | Orientation | PUBLIC_API_AVAILABLE | `AXIS_ORIENTATION`, `getOrientation()` (stylus: −π..π) |
| 6 | Hover distance | PUBLIC_API_AVAILABLE (values device-specific) | `AXIS_DISTANCE` — docs warn not to rely on precise values |
| 7 | Historical batched points | PUBLIC_API_AVAILABLE | `getHistorySize()`, `getHistoricalX/Y/Pressure/Orientation/AxisValue/EventTime(...)` |
| 8 | Hover enter/move/exit | PUBLIC_API_AVAILABLE | `ACTION_HOVER_ENTER/MOVE/EXIT` (9/7/10), `onGenericMotionEvent`, `onHoverEvent`, `setOnHoverListener` |
| 9 | Hover exit-pending flag | NOT_AVAILABLE | `FLAG_HOVER_EXIT_PENDING` is `@hide` |
| 10 | Stylus buttons | PUBLIC_API_AVAILABLE | `getButtonState()`, `BUTTON_STYLUS_PRIMARY` (32), `BUTTON_STYLUS_SECONDARY` (64) |
| 11 | Mouse buttons / click actions | PUBLIC_API_AVAILABLE | `BUTTON_PRIMARY/SECONDARY/TERTIARY/BACK/FORWARD`, `ACTION_BUTTON_PRESS/RELEASE`, `getActionButton()` |
| 12 | Eraser end | PUBLIC_API_AVAILABLE (detection) | `TOOL_TYPE_ERASER`; S Pen hardware eraser behavior on Galaxy Tab = UNKNOWN |
| 13 | Cancel / palm signal | PUBLIC_API_AVAILABLE | `ACTION_CANCEL` (API 1), `FLAG_CANCELED` (API 33, on `ACTION_CANCEL`/`ACTION_POINTER_UP`) |
| 14 | Framework palm suppression before dispatch | UNKNOWN | Not documented; docs say palm events can reach the app first |
| 15 | Stylus device capability detection | PUBLIC_API_AVAILABLE | `InputDevice.getSources()` w/ `SOURCE_STYLUS`, `getMotionRange(axis, SOURCE_STYLUS)` |
| 16 | Device listener / hot-plug | PUBLIC_API_AVAILABLE | `InputManager.registerInputDeviceListener` |
| 17 | USI version of display | PUBLIC_API_AVAILABLE (API 34) | `InputManager.getHostUsiVersion(Display)`, `HostUsiVersion` |
| 18 | Stylus hover pointer icon toggle | PUBLIC_API_AVAILABLE (API 34) | `InputManager.isStylusPointerIconEnabled()` |
| 19 | Pointer icon control | PUBLIC_API_AVAILABLE (API 24) | `View.setPointerIcon`, `View.onResolvePointerIcon`, `PointerIcon.getSystemIcon/create/load`, `TYPE_*`; `TYPE_DEFAULT` deprecated API 35 |
| 20 | Per-device view behavior hints | PUBLIC_API_AVAILABLE (API 35) | `InputManager.getInputDeviceViewBehavior`, `InputDevice.ViewBehavior` |
| 21 | Pen-vs-touch arbitration policy API | NOT_AVAILABLE | app-side via `getToolType` + `onInterceptTouchEvent` |
| 22 | S Pen Air Actions (button/gesture → app) | PUBLIC_API_AVAILABLE (contract); device support UNKNOWN | `SpenRemote` SDK + `com.samsung.android.support.REMOTE_ACTION` manifest contract; KeyEvents delivery |
| 23 | S Pen raw motion sensor stream | PUBLIC_API_AVAILABLE (SDK, device support UNKNOWN) | `SpenRemote` motion coordinates (−1.0..1.0 relative) |
| 24 | Samsung Notes interop (SDK/intent contract) | NOT_AVAILABLE | only generic Android share/VIEW intents |
| 25 | Legacy Samsung Pen SDK / SmartClip | UNKNOWN (legacy) | libspen/SCanvasView docs still online, no current support statement |
| 26 | DeX mouse/keyboard/window handling | PUBLIC_API_AVAILABLE | standard `MotionEvent`/`PointerIcon` APIs + `com.samsung.android.dex.*` meta-data |
| 27 | DeX S Pen hover specifics | UNKNOWN | no public documentation found |
| 28 | New stylus APIs in API 35 | NOT_AVAILABLE (beyond #20/#19-deprecation) | checked via reference "Added in API level" markers |
| 29 | New stylus APIs in API 36 | NOT_AVAILABLE | same check |
| 30 | Stylus handwriting (text fields) | PUBLIC_API_AVAILABLE (API 34) | `setIsHandwritingDelegate`, `setHandwritingDelegatorCallback`, `setAutoHandwritingEnabled`, `setHandwritingBoundsOffsets` |

---

## 13. What we can verify without hardware

No Galaxy Tab is connected to this machine; nothing above is device-verified. What *can* be verified in CI/on this machine:

1. **API existence & signatures** — compile/lint against `android.jar` for API 34/35/36 (`javap -classpath $ANDROID_HOME/platforms/android-35/android.jar android.view.MotionEvent` etc.) to confirm every method named here exists with the expected signature and API floor.
2. **Synthetic events in instrumentation tests** — `MotionEvent.obtain(...)` with `PointerProperties.toolType = TOOL_TYPE_STYLUS` and `PointerCoords` pressure/tilt/orientation lets us unit-test our dispatch, axis parsing, historical-batch loop, and `FLAG_CANCELED` rollback logic without a digitizer. (This validates our code paths, not the platform's delivery behavior.)
3. **Emulator stylus simulation** — Google documents a debug property for this (stylus-input-in-text-fields guide): `adb shell setprop debug.input.simulate_stylus_with_touch true` (Android 15+; takes effect after screen reconfiguration; Android 14 used `persist.debug.input.simulate_stylus_with_touch` + restart). This lets us exercise hover/handwriting dispatch in an emulator.
4. **Input introspection on any connected device/emulator** — `adb shell dumpsys input` (device list, sources, axis ranges), `getevent -lp` (raw axes incl. ABS_PRESSURE/ABS_DISTANCE/tilt) to compare against `InputDevice.getMotionRange` results at runtime.
5. **Static Samsung checks** — resolve `SpenRemote` class presence from the SDK jar; verify the `REMOTE_ACTION` manifest contract compiles/merges.

What genuinely requires hardware (defer to an on-device checklist):

- Real hover range, `AXIS_DISTANCE` values, hover sample rate and batching behavior of `ACTION_HOVER_MOVE`.
- Pressure curve/calibration of the S Pen (values >1 possible per docs).
- Whether the pen's eraser end / inverted posture reports `TOOL_TYPE_ERASER` on this device.
- Palm rejection latency and whether `FLAG_CANCELED` actually arrives (and for which pointers) on Samsung's digitizer stack.
- `SpenRemote.isSupportedFeature()` on Tab S10 Ultra, and whether the Air Actions per-app toggle exists on this One UI version.
- S Pen hover behavior in DeX mode, and coordinate mapping to DeX windows.
- Whether `InputManager.isStylusPointerIconEnabled()` is true by default on the device.

---

## 14. Hover-to-word pipeline implications

Pipeline: hover → viewport coords → page coords → text geometry → word hit-test.

1. **Capture hover at the right hook.** Hover arrives as `ACTION_HOVER_ENTER/MOVE/EXIT` with `getToolType(i) == TOOL_TYPE_STYLUS` (mouse hover works identically with `TOOL_TYPE_MOUSE`) through `onGenericMotionEvent`/`onHoverEvent`/`OnHoverListener` — not `onTouchEvent`. Listen where the PDF viewport lives; hover events are delivered to the view under the pointer, and ENTER/EXIT bracket view boundaries (page-scrolled subviews will churn ENTER/EXIT — prefer one canvas view per visible page or handle at a container).
2. **Viewport coords.** Use `event.getX(pointerIndex)/getY(pointerIndex)` (or `getAxisValue(AXIS_X/Y)`) which are already in the receiving view's coordinates. Hover-move events can carry intermediate samples ("the most recent point, as well as any intermediate points since the last hover move event") — optionally consume via `getHistoricalX/Y` to interpolate fast pen sweeps, but word lookup usually only needs the latest sample.
3. **Viewport → page coords.** Invert the same matrix the renderer uses (scroll offset, zoom/scale, page placement, any rotation/`RenderNode` transform). Keep the mapping in one tested transform (screen→page and page→screen) shared with tap-to-select and ink, so hover selection lands on exactly what drawing/annotation uses. In DeX/multi-window, coordinates stay view-relative, so window position is irrelevant — but verify on device (UNKNOWN, see §10).
4. **Page coords → text geometry.** Hit-test against glyph/word boxes produced by PDF text extraction (e.g. PdfRenderer has **no** text API — text geometry must come from our own extraction layer; whatever boxes extraction yields, index them per page for O(log n) lookup rather than scanning).
5. **Word hit-test & feedback.** Use a small tolerance band around glyph boxes (pen tip position vs. rendered text can differ by a couple of points, especially with zoom). Debounce lookup against hover-move frequency (the docs warn motion events arrive very frequently — "optimize your app's motion event handling code … avoid heap allocation"); a frame-coalesced "latest hover position" + async lookup is the safe shape. Highlight on stable hover (e.g. dwell or ENTER-then-move) to avoid flicker while sweeping.
6. **Cursor semantics.** Per Google's hover guidance, don't draw a fake cursor for the stylus; use hover-highlight instead. If a pointer icon is appropriate (e.g. `TYPE_TEXT` over text), set it via `onResolvePointerIcon`, and gate on `InputManager.isStylusPointerIconEnabled()` (API 34) so we don't double up with a system hover icon. `TYPE_DEFAULT` is deprecated (API 35) — use `TYPE_ARROW` or `null`.
7. **Arbitration with touch/mouse.** Finger touches = scroll/pan/pinch; stylus tap = select word; stylus hover = preview. Discriminate per pointer with `getToolType` (mixed finger+stylus events are documented). For mouse in DeX/desktop windowing, hover behaves the same but users expect click and right-click (`BUTTON_SECONDARY` → context menu, per Samsung DeX guidance) on the hovered word.
8. **Cancellation.** Hover itself isn't canceled, but tap-to-select and drag-to-select are palm-rejection candidates: on `ACTION_CANCEL` or (`ACTION_POINTER_UP` + `FLAG_CANCELED`, API 33+) roll back any in-progress selection to the last committed state — the docs require maintaining enough history to undo the gesture from the last `ACTION_DOWN` of that pointer id (`getPointerId(getActionIndex())`).
9. **Don't gate the feature on `AXIS_DISTANCE`.** Values are manufacturer-specific and the docs forbid relying on them for app-critical logic; treat hover as binary (hover stream active) plus optionally a smoothed proximity hint.
10. **Air Actions (optional).** If we want "press S Pen button while hovering = define word", the documented public route is the `REMOTE_ACTION` manifest contract → `KeyEvent`s — but device support on Tab S10 Ultra is UNKNOWN (§9.1), so it must be a progressive enhancement discovered at runtime (`SpenRemote.isSupportedFeature()`), never a dependency.

---

## 15. Evidence log (URLs fetched/extracted, 2026-10-27)

Android platform docs & reference:

1. https://developer.android.com/develop/ui/views/touch-and-input/stylus-input/advanced-stylus-features — full page text fetched (MotionEvent model, axes table, palm rejection/ACTION_CANCEL/FLAG_CANCELED, low latency)
2. https://developer.android.com/reference/android/view/MotionEvent — full page text fetched (tool types, buttons, hover actions 7/9/10, historical APIs, AXIS_ORIENTATION semantics, FLAG_CANCELED, API-34 gesture axes)
3. https://developer.android.com/reference/android/view/View — full page text fetched (onHoverEvent, onHoverChanged, setOnHoverListener, onGenericMotionEvent, setPointerIcon, onResolvePointerIcon, handwriting APIs)
4. https://developer.android.com/reference/android/view/InputDevice — fetched/search (SOURCE_STYLUS/MOUSE/BLUETOOTH_STYLUS, getMotionRange)
5. https://developer.android.com/reference/android/view/InputDevice.MotionRange — search extract (getMin/getMax/getRange/getSource)
6. https://developer.android.com/reference/android/view/PointerIcon — full page text fetched (TYPE_* incl. TYPE_HANDWRITING, TYPE_DEFAULT deprecation in API 35)
7. https://developer.android.com/reference/android/hardware/input/InputManager — full page text fetched (getHostUsiVersion, isStylusPointerIconEnabled, getInputDeviceViewBehavior, registerInputDeviceListener)
8. https://developer.android.com/reference/android/hardware/input/HostUsiVersion — search extract
9. https://developer.android.com/reference/android/view/InputDevice.ViewBehavior — full page text fetched (API 35 class)
10. https://developer.android.com/reference/android/app/role/RoleManager — fetched (ROLE_NOTES, API 34)
11. https://developer.android.com/develop/adaptive-apps/cookbook/stylus-palm-rejection — extracted (FLAG_CANCELED recipe, Compose PointerEvent.motionEvent)
12. https://developer.android.com/develop/ui/compose/quick-guides/content/reject-stylus-palm-touches — search extract (single- vs multi-pointer cancellation rules)
13. https://developer.android.com/about/versions/13/features/large-screens — extracted (pre-13 vs 13+ palm rejection framework behavior)
14. https://developer.android.com/develop/ui/views/touch-and-input/input-compatibility-on-large-screens — extracted (stylus = touchscreen events w/ SOURCE_STYLUS, historical points, palm rejection, hover + PointerIcon example, advanced pointer support)
15. https://developer.android.com/develop/ui/views/touch-and-input/stylus-input/stylus-input-in-text-fields — search extract (handwriting APIs, `debug.input.simulate_stylus_with_touch` testing)
16. https://developer.android.com/about/versions/15/features — fetched & grepped (no stylus section)
17. https://developer.android.com/about/versions/16/features — fetched & grepped (no stylus section)
18. https://developer.android.com/sdk/api_diff/35/changes and https://developer.android.com/sdk/api_diff/36/changes — fetched; JS-rendered, unusable (fallback: per-class "Added in API level" markers, items 2–10)
19. https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/MotionEvent.java — fetched (TOOL_TYPE_PALM @hide, FLAG_HOVER_EXIT_PENDING @hide, FLAG_CANCELED = MotionEventFlag.CANCELED)
20. https://medium.com/androiddevelopers/enrich-stylus-and-mouse-experiences-with-hover-9db19320bf56 — extracted (hover ~10mm, no cursor for stylus, hover dispatch via onGenericMotionEvent/pointerInteropFilter)
21. https://developer.android.com/codelabs/large-screens/advanced-stylus-support — search extract (stylus codelab scope)
22. https://developer.android.com/develop/ui/compose/touch-input/stylus-input/about-ink-api — search extract (Jetpack Ink API)

Samsung docs:

23. https://developer.samsung.com/galaxy-spen-remote/s-pen-remote-sdk.html — extracted (SDK scope, Note-series platform caveat, features)
24. https://developer.samsung.com/galaxy-spen-remote/air-actions.html — extracted (BLE→S Pen Framework→KeyEvent pipeline, REMOTE_ACTION manifest contract, remote_actions XML)
25. https://developer.samsung.com/galaxy/pen/ — extracted (now hosts "Galaxy S Pen Remote SDK", device support matrix Tab S6/S7/S8…)
26. https://developer.samsung.com/sdp/blog/en/2020/06/11/avoid-common-mistakes-when-using-the-s-pen-remote-sdk — search extract (one RemoteAction per app, per-app enablement, enable_key permission via spen.sec@samsung.com)
27. https://developer.samsung.com/samsung-dex/modify-optional.html — extracted (right-click, wheel zoom, pointer icon, dex.* meta-data, mouse-vs-touch event note)
28. https://developer.samsung.com/samsung-dex/how-it-works.html — search extract (DeX feature list)
29. https://resources.developer.samsung.com/Samsung_Developer_Program_FAQs/User_Experience_FAQs/... — search extract (legacy Pen SDK / SmartClip references)
30. https://developer.samsung.com/s-pen-sdk/technical-docs/S-Pen-SDK-2-3-Tutorial — search extract (legacy libspen/SPenGestureLibrary)
31. https://play.google.com/store/apps/details?id=com.samsung.android.app.notes — search extract (user-facing Samsung Notes features only; no developer API)

Cross-checks: android.googlesource.com AOSP `InputDevice.java` (SOURCE_BLUETOOTH_STYLUS), Android Developers Blog "Cahier" post (Ink API status), Microsoft Learn Mono.Android API-since annotations (HostUsiVersion ApiSince=34).