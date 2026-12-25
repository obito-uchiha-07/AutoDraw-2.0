# VYROX Development Audit

Target branch: `vyrox-integrated-dashboard`
Audited against source head: `08ba568e938f803d0d14c709e0ae1badb87647fe8ccabcf2540ed4d0e6384865`

This section is the current source-of-truth status. Older checklist notes have been consolidated and superseded by this audit.

## 10 main development points

1. **Drawing system — source implemented**
   - Full-image raster traversal with coverage checks: every planned pixel is visited once and consecutive traversal pixels must be adjacent.
   - Alternating diagonal/serpentine traversal, connected polyline gesture paths, short bounded strokes, exact-colour grouping for COLOR.
   - Strong image edges split runs to retain fine details; transparent pixels in COLOR map to the palette's white/background swatch.
   - 20-stroke gesture batches on normal conditions, reduced adaptively for thermal/battery constraints; COLOR dispatches one stroke at a time.
   - **Not yet verified:** physical zero-gap coverage, target-app line continuity, brush-width calibration and true smooth-curve appearance. Current paths are polylines, not Bezier curves.

2. **Image processing — source implemented**
   - Seven image modes, device-memory-aware working resolution, modern-format ImageDecoder fallback, EXIF orientation, mirror transforms, serialized processing and bitmap cleanup.
   - Added a hard safe pixel-budget guard and coroutine cancellation checkpoints during expensive row-based denoise/edge passes and background flood-fill, so changing images can stop stale CPU work sooner.
   - Decode retries progressively reduce working resolution after allocation failures.
   - **Not yet verified:** build for this exact source revision, performance and image quality across representative real devices and source images.

3. **Seven drawing modes — source implemented**
   - OUTLINE, COLOR, SHADING, BLACK & WHITE, SKETCH, COMIC and PIXEL ART with mode-specific style choices.
   - **Not yet verified:** each mode's final output in the target drawing app.

4. **120-colour palette — loader and workflow implemented**
   - Local palette sampling/persistence, exact RGB preservation, palette-gated COLOR mode and colour-by-colour manual brush prompts.
   - User must load the original 12×10 palette image. The app cannot switch the brush inside the other drawing app automatically.
   - **Not yet verified:** sampling alignment against the user's actual palette image and final 120-colour output.

5. **Accessibility drawing executor — source implemented**
   - Android AccessibilityService gesture dispatch, sequential strokes, pause/resume, target-app foreground guard and checkpoint recovery.
   - User must enable Accessibility and overlay permissions on Android 11+.
   - **Not yet verified:** gesture acceptance and behaviour in the target drawing app on the user's phone.

6. **Smart Drawing Frame — source implemented**
   - Transparent draggable/resizable frame, saved bounds and coordinate mapping; frame is hidden during gesture execution to avoid intercepting touches.
   - **Not yet verified:** physical screen-coordinate calibration and touch-through behaviour on the user's device.

7. **Floating controller — source implemented**
   - Floating launcher/controller, persisted position, resize handling, Start and Pause/Resume, drawing progress and colour workflow support.
   - **Not yet verified:** overlay permission, OEM background restrictions and rotation behaviour on physical devices.

8. **Preview and Live Mirror — source implemented**
   - Shared stroke plan and incremental preview rendering with live completion/remaining-time reporting.
   - Preview is not proof that the target app physically drew every pixel.
   - **Not yet verified:** visual parity between preview and target-app output.

9. **Dashboard and branding — source implemented**
   - Single scrollable dashboard, AMOLED dark theme, cyan accents, seven modes, image selection, Drawing Point, Live Mirror, Quick Controls, Matrix Rain and Obito branding.
   - No bottom navigation or separate Tools tab in the active dashboard.
   - No Google Pay integration or changes.

10. **Performance and reliability — source improvements implemented**
    - Memory-aware image sizing, serialized image pipeline, bitmap cleanup, adaptive gesture batch size, bounded stroke geometry and persisted checkpoints.
    - **Not yet verified:** long-session stability, thermal behaviour, frame rate and memory use on physical devices.

## Point 13 — complete physical-phone verification (reserved; do not count as source-code completion)

All real-device checks are grouped here so the earlier development points can be worked on independently. Run on Android 11 or newer using the user's actual target drawing app and palette:

- [ ] Install and launch the latest APK; verify permissions, app startup and dashboard stability.
- [ ] Verify image picking, EXIF rotation, mirrored input, large-image handling and memory behaviour.
- [ ] Verify all seven drawing modes produce the expected output in the target app.
- [ ] Verify full-frame mapping, all-edge reach (top/bottom/left/right/diagonals), orientation and coordinate alignment.
- [ ] Calibrate Drawing Point 1/2 and target-app brush width; compare preview with physical output.
- [ ] Check uncovered pixels/gaps, overlap, line continuity, fine details and curved/diagonal appearance.
- [ ] Verify gesture speed, 20-stroke normal batching, adaptive batching, long-run responsiveness, heat and battery use.
- [ ] Verify Start, Pause, Resume, Retry, Skip Colour, cancellation/rejection recovery and checkpoint persistence.
- [ ] Verify target-app foreground guard and behaviour when switching apps mid-draw.
- [ ] Verify Smart Drawing Frame transparency, touch-through, drag/resize, overlay position and rotation handling.
- [ ] Verify floating controller visibility, controls, progress/ETA, colour prompts and OEM background restrictions.
- [ ] Load the user's original 120-colour palette and validate all swatches, sampling alignment, manual colour prompts and final colour accuracy.
- [ ] Verify Live Mirror/preview parity, long-session stability, memory use and screenshot-based uncovered-area detection (the latter is not implemented yet and must be treated as a separate development task).

Point 13 is only complete after these checks are performed on the physical phone and any discovered defects are fixed and rechecked.

## Remaining work (not honestly markable complete from source alone)

- [ ] Load and validate the user's original 120-colour palette image.
- [ ] Calibrate brush point/width and frame-to-board mapping in the actual drawing app.
- [ ] Verify actual no-gap coverage and line continuity on a physical Android 11+ device.
- [ ] Add and validate screenshot/camera-based uncovered-area detection and correction; this is not implemented yet.
- [ ] If desired, integrate a bundled offline learned enhancement model. Current enhancement is deterministic image processing, not generative/learned AI.
- [ ] Benchmark processing time, memory, thermal behaviour and long-session stability on real devices.
- [ ] Verify all seven modes, pause/resume, recovery and overlay behaviour in the target app.

## Build status

- [x] GitHub Actions Debug APK build succeeded for source head `ed1785d0e6afcd3220bfaac65725f7e3d38ba9abb521aa044972b9e85eafa16d`.
- [x] `AutoDraw-Debug-APK` artifact was uploaded successfully.
- Artifact run: https://github.com/obito-uchiha-07/AutoDraw-2.0/actions/runs/51665608409
- APK build success confirms compilation and packaging only; it does not confirm physical-device drawing quality.
