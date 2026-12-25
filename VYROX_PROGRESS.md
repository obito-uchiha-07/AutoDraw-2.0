# VYROX Development Audit

Target branch: `vyrox-integrated-dashboard`
Audited against source head: `7bd07dcdd0ec754cbb483ed55a19a3a35af5a22f6d76b1ea14a08b91e7633da2`

This section is the current source-of-truth status. Older checklist notes have been consolidated and superseded by this audit.

## 10 main development points

1. **Drawing system — source implemented**
   - Full-image raster traversal with coverage checks: every planned pixel is visited once and consecutive traversal pixels must be adjacent.
   - Alternating diagonal/serpentine traversal, connected polyline gesture paths, short bounded strokes, exact-colour grouping for COLOR.
   - Strong image edges split runs to retain fine details; transparent pixels in COLOR map to the palette's white/background swatch.
   - 20-stroke gesture batches on normal conditions, reduced adaptively for thermal/battery constraints; COLOR dispatches one stroke at a time.
   - Device-only checks for zero-gap coverage, target-app line continuity, brush-width calibration and curve appearance are all tracked exclusively in Point 13. Current paths are polylines, not Bezier curves.

2. **Image processing — source implemented**
   - Seven image modes, device-memory-aware working resolution, modern-format ImageDecoder fallback, EXIF orientation, mirror transforms, serialized processing and bitmap cleanup.
   - Added a hard safe pixel-budget guard to every mode, including COLOR, plus coroutine cancellation checkpoints during expensive row-based denoise/edge passes, background flood-fill, COLOR lookup-table construction and per-pixel palette mapping, so changing images can stop stale CPU work sooner.
   - Decode retries progressively reduce working resolution after allocation failures.
   - Device-only checks for processing speed, memory use and image quality are tracked exclusively in Point 13. Latest branch build is confirmed below.

3. **Seven drawing modes — source implemented**
   - OUTLINE, COLOR, SHADING, BLACK & WHITE, SKETCH, COMIC and PIXEL ART each have a dedicated processing branch.
   - Added visible mode-specific STYLE PRESET chips to the dashboard; preset changes invalidate the old plan and trigger fresh processing rather than silently retaining a stale preview.
   - Presets: OUTLINE (FULL/OUTER/INNER), COLOR (120-SHADE PALETTE), SHADING (SOFT/DETAILED), BLACK & WHITE (PURE B&W/GRAYSCALE), SKETCH (CLEAN/ROUGH), COMIC (CLASSIC/MANGA), PIXEL ART (16-BIT/8-BIT).
   - Device-only output checks for every mode are tracked exclusively in Point 13.

4. **120-colour palette — source workflow implemented**
   - Preserves the exact 120-slot palette (black plus 119 sampled colour cells) from the supplied palette image and stores the RGB values locally; COLOR mode remains gated until the palette is loaded.
   - Floating controller prompts one required colour at a time with its swatch, slot number, readable colour-family name, HEX value and a visible cyan guide-line beside the swatch.
   - Shows the matching palette grid/highlight and explicitly tells the user to manually select the same swatch in the target drawing app, then press CONTINUE DRAWING. Retry/Skip Colour remain available.
   - VYROX does not claim to change another app's brush colour automatically. Device-only sampling, matching and final colour accuracy checks are tracked exclusively in Point 13.

5. **Accessibility drawing executor — source implemented and hardened**
   - Android AccessibilityService gesture dispatch, sequential strokes, pause/resume, target-app foreground guard and checkpoint recovery.
   - Foreground tracking now reacts only to window-state changes, so VYROX floating/frame overlay window changes are not mistaken for target-app switches; switching into VYROX itself updates foreground state and pauses an active target-app session.
   - Gesture dispatch exceptions are handled as rejected dispatches and preserve the last confirmed checkpoint instead of crashing the service.
   - Saved-plan restore now rejects oversized/corrupt files (64 MiB cap) and impossible polyline sizes (planner maximum 10 points per stroke) before allocating large arrays.
   - User must enable Accessibility and overlay permissions on Android 11+.
   - Device-only gesture acceptance and target-app behaviour checks are tracked exclusively in Point 13.

6. **Smart Drawing Frame — source implemented**
   - Transparent draggable/resizable frame, saved bounds and coordinate mapping; frame is hidden during gesture execution to avoid intercepting touches.
   - Device-only coordinate calibration and touch-through checks are tracked exclusively in Point 13.

7. **Floating controller — source implemented**
   - Floating launcher/controller, persisted position, resize handling, Start and Pause/Resume, drawing progress and colour workflow support.
   - Device-only overlay, OEM background restriction and rotation checks are tracked exclusively in Point 13.

8. **Preview and Live Mirror — source implemented**
   - Shared stroke plan and incremental preview rendering with live completion/remaining-time reporting.
   - Preview is not proof that the target app physically drew every pixel.
   - Device-only preview parity checks are tracked exclusively in Point 13.

9. **Dashboard and branding — source implemented**
   - Single scrollable dashboard, AMOLED dark theme, cyan accents, seven modes, image selection, Drawing Point, Live Mirror, Quick Controls, Matrix Rain and Obito branding.
   - No bottom navigation or separate Tools tab in the active dashboard.
   - No Google Pay integration or changes.

10. **Performance and reliability — source improvements implemented**
    - Memory-aware image sizing, serialized image pipeline, bitmap cleanup, adaptive gesture batch size, bounded stroke geometry and persisted checkpoints.
    - Device-only long-session stability, thermal, frame-rate and memory checks are tracked exclusively in Point 13.

## Point 13 — complete physical-phone verification (reserved; do not count as source-code completion)

All real-device checks are grouped here so the earlier development points can be worked on independently. Run on Android 11 or newer using the user's actual target drawing app and palette:

- [ ] Install and launch the latest APK; verify permissions, app startup and dashboard stability.
- [ ] Verify image picking, EXIF rotation, mirrored input, large-image handling, processing speed, cancellation responsiveness and memory behaviour.
- [ ] Verify all seven drawing modes and their settings produce the expected output in the target app, including fine details and different source image types.
- [ ] Verify full-frame mapping, all-edge reach (top/bottom/left/right/diagonals), orientation, scaling, coordinate alignment and saved-frame restoration.
- [ ] Calibrate Drawing Point 1/2 and target-app brush width; compare preview with physical output.
- [ ] Check uncovered pixels/gaps, overlap, line continuity, fine details and curved/diagonal appearance.
- [ ] Verify gesture speed, 20-stroke normal batching, adaptive batching, long-run responsiveness, dropped/cancelled gestures, heat, battery use and frame rate.
- [ ] Verify Start, Pause, Resume, Retry, Skip Colour, manual colour-selection flow, cancellation/rejection recovery, checkpoint persistence and app/service restart recovery.
- [ ] Verify target-app foreground guard and behaviour when switching apps mid-draw.
- [ ] Verify Smart Drawing Frame transparency, touch-through, drag/resize, overlay position, rotation handling, edge clamping and no interference with target-app drawing.
- [ ] Verify floating controller visibility, controls, progress/ETA accuracy, colour prompts, drag/resize, screen-edge placement and OEM background restrictions.
- [ ] Load the user's original 120-colour palette and validate all swatches, sampling alignment, manual colour prompts and final colour accuracy.
- [ ] Verify Live Mirror/preview parity, progress/ETA accuracy, long-session stability, memory use, heat recovery, app switching and screenshot-based uncovered-area detection (detection itself is not implemented yet and remains a separate development task).
- [ ] Verify repeated image replacement, rapid mode changes, processing cancellation, low-memory recovery, rotation during processing/drawing and recovery after force-stop/relaunch.
- [ ] Capture before/after screenshots and a screen recording for each defect; confirm fixes with a repeat run.

Point 13 is only complete after these checks are performed on the physical phone and any discovered defects are fixed and rechecked.

## Remaining development work (not phone checks)

- [ ] Implement screenshot-based uncovered-area detection and correction; this is not implemented yet.
- [ ] If desired, integrate a bundled offline learned enhancement model. Current enhancement is deterministic image processing, not generative/learned AI.

**Tracking rule:** Every physical-phone test, visual-quality check, performance benchmark, permission/OEM compatibility check and real-target-app verification for every development point belongs only in Point 13. Do not add device verification checkboxes to Points 1–10. Close Point 13 only after the full phone run and fixes are complete.

## Build status

- [x] GitHub Actions Debug APK build succeeded for latest branch head `7bd07dcdd0ec754cbb483ed55a19a3a35af5a22f6d76b1ea14a08b91e7633da2`.
- [x] `AutoDraw-Debug-APK` artifact was uploaded successfully (35.6 MB).
- Latest artifact run: https://github.com/obito-uchiha-07/AutoDraw-2.0/actions/runs/51723848769
- Artifact download page: https://github.com/obito-uchiha-07/AutoDraw-2.0/actions/runs/51723848769
- APK build success confirms compilation and packaging only; it does not confirm physical-device drawing quality.
