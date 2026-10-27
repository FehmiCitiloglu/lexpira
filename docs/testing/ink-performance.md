# Lexpira — Ink Performance Report (Phase 2)

Rule: **no invented numbers.** Every measurement below is UNVERIFIED until collected
on real hardware (Samsung Galaxy Tab S10 Ultra, SM-X920). The methodology column
defines exactly how each value must be collected so results are comparable.

Design facts that bound the hot path (verified in code, not benchmarked):

- Wet ink renders in `InProgressStrokesView`'s own draw pass — no Compose
  recomposition, no database work per pointer event.
- Per-sample work: one coordinate-bridge lookup + one array append + one forwarded call
  into the authoring view (historical samples batched per event).
- Persistence: one transaction per completed stroke (batched), on IO.
- Completed strokes rebuild their mesh only when `updatedAt` changes.

## Measurements

| Metric | Method | Result | Status |
|---|---|---|---|
| Input-to-render latency (perceived) | Human: write continuously, judge lag between pen tip and ink | — | UNVERIFIED |
| Frame timing during rapid writing | `adb shell dumpsys gfxinfo com.lexpira framestats` while writing | — | UNVERIFIED |
| Dropped frames (long strokes) | Same, over a 30 s continuous stroke | — | UNVERIFIED |
| Many small strokes (500+) | Write 500 strokes; watch jank; record gfxinfo | — | UNVERIFIED |
| Memory with 2000+ annotations | `adb shell dumpsys meminfo com.lexpira` before/after | — | UNVERIFIED |
| Stroke serialization time | Logcat timing around saveStrokes (debug build) | — | UNVERIFIED |
| Reopen time, heavily annotated file | Force-stop → open → time until ink visible | — | UNVERIFIED |
| Export duration (vector / appearance) | Time both modes on a 200-stroke document | — | UNVERIFIED |
| Zoom with ink present | Subjective + gfxinfo while pinch-zooming annotated page | — | UNVERIFIED |
| Theme switch with ink | Switch appearance presets; ink redraw smoothness | — | UNVERIFIED |
| Crash logs | `adb logcat` during the full script | — | UNVERIFIED |

## Optimization policy

Optimize only on profiling evidence from this table. Known structural optimizations
already applied: mesh rebuild cache, batched persistence, matrix-only redraws,
historical-sample batching, view-based (non-Compose) authoring surface.
