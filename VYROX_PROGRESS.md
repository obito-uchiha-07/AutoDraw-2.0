# VYROX Development Audit

Target branch: `vyrox-integrated-dashboard`
Audited against the current `vyrox-integrated-dashboard` source and successful Android CI build #307 (`51733487556`), including Point 10 safeguards and Drawing View.

This section is the current source-of-truth status. Older checklist notes have been consolidated and superseded by this audit.

## 10 main development points

1. **Drawing system — 100% of current bounded source scope implemented**
   - Full-image raster traversal with coverage checks: every planned pixel is visited once and consecutive traversal pixels must be adjacent.
   - Alternating diagonal/serpentine traversal, connected polyline gesture paths, short bounded strokes, exact-colour grouping for COLOR.
   - Strong image edges split runs to retain fine details; transparent pixels in COLOR map to the palette's white/background swatch.
   - 20-stroke gesture batches on normal conditions, reduced adaptively for thermal/battery constraints; COLOR dispatches one stroke at a time.
   - Device-only checks for zero-gap coverage, target-app line continuity, brush-width calibration and curve appearance are all tracked exclusively in Point 13. Current paths are polylines, not Bezier curves.

2. **Image processing — 100% source scope implemented; CI build verified**
   - Seven image modes, device-memory-aware working resolution, modern-format ImageDecoder fallback, EXIF orientation, mirror transforms, serialized processing and bitmap cleanup.
   - Hard safe pixel-budget guard applies to every mode, including COLOR.
   - Added cancellation checkpoints to source-pixel conversion, mode output loops, denoise/edge passes, contrast mapping, background flood-fill and COLOR palette lookup/mapping.
   - Face detection now suspends on the ML Kit task instead of blocking the processing coroutine; cancellation closes the detector and returns control without waiting for a synchronous Tasks.await().
   - Pixel-art block traversal also checks cancellation between rows.
   - Decode retries progressively reduce working resolution after allocation failures.
   - Device-only speed, memory and image-quality checks remain exclusively in Point 13.

3. **Seven drawing modes — 100% source scope implemented**
   - OUTLINE, COLOR, SHADING, BLACK & WHITE, SKETCH, COMIC and PIXEL ART each have a dedicated processing branch.
   - Added visible mode-specific STYLE PRESET chips to the dashboard; preset changes invalidate the old plan and trigger fresh processing rather than silently retaining a stale preview.
   - Presets: OUTLINE (FULL/OUTER/INNER), COLOR (120-SHADE PALETTE), SHADING (SOFT/DETAILED), BLACK & WHITE (PURE B&W/GRAYSCALE), SKETCH (CLEAN/ROUGH), COMIC (CLASSIC/MANGA), PIXEL ART (16-BIT/8-BIT).
   - Device-only output checks for every mode are tracked exclusively in Point 13.

4. **120-colour palette — 100% source implementation complete; latest Android build successful**
   - Preserves 120 slots (black plus 119 colour cells), local RGB storage, COLOR-mode gating, per-colour prompts, swatch/slot/name/HEX guidance, cyan guide line, manual target-app selection, Retry and Skip.
   - Sampling now uses a per-channel median from a small cell-centre patch, composites transparent pixels over white, and rejects undersized thumbnails. This reduces border/JPEG/anti-aliasing contamination.
   - The separate black slot accepts only a near-black sample and is normalized to exact #000000; it no longer rejects harmless JPEG noise.
   - Dashboard now shows an explicit 120/120 loaded state, displays the first black swatch and HEX, and always allows replacing/reloading the source palette (not only the first load).
   - The user supplied the original 1536×1277 palette artwork. Confirmed layout: 12 grayscale cells across the top (last cell black), followed by 9 rows × 12 chromatic cells = 108; total 120. Sampler coordinates were calibrated to the top-strip height and left inset.
   - Extracted and bundled exactly 120 RGB swatches from the supplied artwork (black first, 11 remaining grayscale shades, then 108 chromatic swatches row-major). Verified the bundled source array contains exactly 120 integer entries. First launch now loads and persists the bundled palette automatically; later launches restore saved values. The image picker remains available to replace/reload the palette.
   - Source implementation is complete and included in successful Android CI build #307 (`51733487556`); actual on-device visual colour accuracy remains part of Point 13.
   - VYROX does not claim to change another app's brush colour automatically. Device colour accuracy remains a Point 13 check.

5. **Accessibility drawing executor — 100% source scope implemented; CI build verified**
   - Android AccessibilityService gesture dispatch, sequential strokes, pause/resume, target-app foreground guard and checkpoint recovery.
   - Foreground tracking reacts only to window-state changes, so VYROX overlay changes are not mistaken for target-app switches; switching into VYROX pauses the active target-app session.
   - Gesture dispatch exceptions/rejections and cancellation preserve the last confirmed checkpoint for safe retry.
   - Saved-plan restore rejects oversized/corrupt files (64 MiB cap), unsupported drawing modes, impossible dimensions/pixel budgets, invalid normalized coordinates, excessive polyline sizes and unexpected trailing data.
   - User must enable Accessibility and overlay permissions on Android 11+.
   - Device-only gesture acceptance and target-app behaviour checks remain exclusively in Point 13.

6. **Smart Drawing Frame — 100% source scope implemented**
   - Transparent draggable/resizable frame, saved bounds and coordinate mapping; frame is hidden during gesture execution to avoid intercepting touches.
   - Device-only coordinate calibration and touch-through checks are tracked exclusively in Point 13.

7. **Floating controller — 100% source scope implemented**
   - Floating launcher/controller, persisted position, resize handling, Start and Pause/Resume, drawing progress and colour workflow support.
   - Device-only overlay, OEM background restriction and rotation checks are tracked exclusively in Point 13.

8. **Drawing View — source implementation and CI build verified in #307**
   - The dashboard displays the planned drawing as an incremental raster preview, revealing strokes as the drawing executor reports completion.
   - The preview uses the same stroke plan and colour paths as the drawing executor; progress percentage and remaining-time estimate are shown below it.
   - This is an in-app drawing visualization, not a live capture of the other app screen. No MediaProjection permission or screen-recording service is used.
   - Actual target-app parity and visual accuracy remain Point 13 device checks.

9. **Dashboard and branding — 100% source scope implemented**
   - Single scrollable dashboard, AMOLED dark theme, cyan accents, seven modes, image selection, Drawing Point, Drawing View, Quick Controls, Matrix Rain and Obito branding.
   - No bottom navigation or separate Tools tab in the active dashboard.
   - No Google Pay integration or changes.

10. **Performance and reliability — 100% of current source safeguard scope implemented; CI build verified**
    - Image working resolution now adapts to both Android memory class and current available RAM/low-memory state; the decode tier is reduced under active system memory pressure.
    - EXIF orientation replacement bitmaps now release their original decoded bitmap immediately, avoiding a duplicate full-size allocation during rotation/mirroring.
    - Drawing batches retain the normal 20-stroke fast path, reduce to 10/4 under moderate/severe thermal or memory pressure and battery saver, and pause before dispatching another batch at critical thermal status.
    - Serialized image processing, cancellation checkpoints, OOM downsampling retries, bounded stroke geometry and persisted per-batch checkpoints remain in place.
    - Physical-device long-session stability, actual thermal recovery, battery drain, frame rate and OEM behaviour remain Point 13 tests; source guards do not substitute for those measurements.


## Final source-scope completion status for Points 1–10

All 10 development points now have their currently scoped source features implemented and compile in successful Android CI build #307 (`51733487556`). The earlier 90–95% figures described the fact that phone verification was pending; they should not be read as missing source-code work. Source-scope completion is 10/10 (100%).

Important boundaries remain explicit: Point 1 uses a safe bounded 512×768 / 160,000-pixel planning raster rather than processing every pixel of arbitrarily large originals, and uses connected polylines rather than Bezier curves. Point 4 still requires manual target-app colour selection. Point 8 is an in-app preview, not screen mirroring. Point 13 remains the separate physical-device validation and cannot be marked complete without the user's Android phone.

## Static audit notes for the 10 development points

The following are implementation boundaries, not hidden claims of physical-device verification:

- Point 1 plans against a bounded working raster (maximum 512×768 and 160,000 pixels), not every pixel of the original full-resolution photo. It uses connected polylines, not Bezier curves. Pixel visitation/adjacency checks cover the reduced planning raster only; actual brush width, line continuity and visual gaps need Point 13.
- Point 2/3 contain seven processing branches and mode presets. CI verifies compilation/packaging, not that each mode looks correct on the user's target drawing app.
- Point 4 keeps exact RGB swatches and prompts for manual target-app colour selection. VYROX cannot automatically change another app's brush colour.
- Point 5 checkpoints a batch only after Android confirms gesture completion. Rejected/cancelled gestures pause at the last confirmed checkpoint; this can require retry and may need real-app validation.
- Point 6's large frame view is non-touchable; only its move/resize grips accept touches. Touch-through and coordinate alignment still require a phone check.
- Point 7 uses a special-use foreground service and persistent notification for the floating controller. OEM background limits and overlay permissions still require phone checks.
- Point 8 previews the executor's confirmed completed-stroke count in VYROX. It is not a capture/mirror of the target app screen.
- Point 9's active dashboard is one scrollable screen with no bottom navigation or Google Pay integration.
- Point 10 adapts image decode size and gesture batch size from memory/thermal/power-save signals. Thermal status can be unavailable or device-specific; no FPS, battery-drain, temperature or long-session benchmark has been run here.

**Verification boundary:** repository source review + successful CI build are complete for the listed source features. No physical Android phone has been installed/tested in this audit, and the workflow build is not a substitute for runtime tests.

## Point 13 — complete physical-phone verification (100% remaining; reserved; do not count as source-code completion)

All real-device checks are grouped here so the earlier development points can be worked on independently. Run on Android 11 or newer using the user's actual target drawing app and palette:

- [ ] Install and launch the latest APK; verify permissions, app startup and dashboard stability.
- [ ] Verify image picking, EXIF rotation, mirrored input, large-image handling, processing speed, cancellation responsiveness and memory behaviour.
- [ ] Verify all seven drawing modes and their settings produce the expected output in the target app, including fine details and different source image types.
- [ ] Verify full-frame mapping, all-edge reach (top/bottom/left/right/diagonals), orientation, scaling, coordinate alignment and saved-frame restoration.
- [ ] Calibrate Drawing Point 1/2 and target-app brush width; compare preview with physical output.
- [ ] Check uncovered pixels/gaps, overlap, line continuity, fine details and curved/diagonal appearance.
- [ ] Verify gesture speed, 20-stroke normal batching, adaptive batching under memory/thermal pressure, critical-heat pause and recovery, long-run responsiveness, dropped/cancelled gestures, heat, battery use and frame rate.
- [ ] Verify Start, Pause, Resume, Retry, Skip Colour, manual colour-selection flow, cancellation/rejection recovery, checkpoint persistence and app/service restart recovery.
- [ ] Verify target-app foreground guard and behaviour when switching apps mid-draw.
- [ ] Verify Smart Drawing Frame transparency, touch-through, drag/resize, overlay position, rotation handling, edge clamping and no interference with target-app drawing.
- [ ] Verify floating controller visibility, controls, progress/ETA accuracy, colour prompts, drag/resize, screen-edge placement and OEM background restrictions.
- [x] Extract all 120 swatches from the supplied original palette artwork and verify the bundled array contains exactly 120 entries.
- [x] Calibrate the sampler to the 12-cell grayscale strip and 9×12 chromatic grid, including the artwork's left inset.
- [x] Bundle the exact sampled swatches as the first-launch default and persist/restore them across app launches.
- [x] Keep manual colour prompts, swatch/slot/name/HEX display, cyan guide line, Retry/Skip and palette reload workflow.
- [x] Verify the final Android build (run `51731178232` succeeded); physical-device colour accuracy is reserved for Point 13.
- [ ] Verify progress/ETA accuracy, long-session stability, memory use, low-memory resolution fallback, thermal batch reduction and critical-heat pause/recovery, battery drain and app switching.
- [ ] Screenshot-based uncovered-area detection remains a separate Point 11 development task and is not implemented.
- [ ] Verify repeated image replacement, rapid mode changes, processing cancellation, low-memory recovery, rotation during processing/drawing and recovery after force-stop/relaunch.
- [ ] Capture before/after screenshots and a screen recording for each defect; confirm fixes with a repeat run.

Point 13 is only complete after these checks are performed on the physical phone and any discovered defects are fixed and rechecked.

## Remaining development work (not phone checks)

- [x] (Point 4 · source implementation 100%) Calibrate the 120-colour sampler against the supplied 12-grayscale + 9×12 palette artwork and bundle all 120 extracted swatches.
- [ ] (Point 11 · 100% remaining) Implement screenshot-based uncovered-area detection and correction; this is not implemented yet.
- [ ] (Point 12 · 100% remaining; optional) If desired, integrate a bundled offline learned enhancement model. Current enhancement is deterministic image processing, not generative/learned AI.

**Tracking rule:** Every physical-phone test, visual-quality check, performance benchmark, permission/OEM compatibility check and real-target-app verification for every development point belongs only in Point 13. Do not add device verification checkboxes to Points 1–10. Close Point 13 only after the full phone run and fixes are complete. The Drawing View source changes are build-verified by successful run `51733487556` (#307). Later documentation-only commits do not invalidate that source build.

## Build status

- [x] Build before the latest palette-sampler hardening: run `51729117441` succeeded; Debug APK artifact `AutoDraw-Debug-APK` uploaded.
- [x] Final bundled-palette Android build succeeded before Live Mirror changes: run `51731178232` (run `51731137721` was cancelled and superseded).
- [x] Latest Android build including Drawing View and Point 10 memory/thermal safeguards succeeded: run `51733487556` (#307), commit `f1b5393f9bc060376540729ccebb268e117f6173dc548b0ba3b54f341a3f532b`; Debug APK artifact `AutoDraw-Debug-APK` uploaded.
- APK build success confirms compilation and packaging only; it does not confirm physical-device drawing quality.
