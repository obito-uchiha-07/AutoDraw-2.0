# VYROX Development Checklist

Target branch: `vyrox-integrated-dashboard`

## Completed and committed
- [x] Redesigned dashboard layout and seven mode selectors.
- [x] Added local preview processing profiles for OUTLINE, COLOR, SHADING, BLACK & WHITE, SKETCH, COMIC and PIXEL ART.
- [x] Added automatic edge-aware noise cleanup, histogram auto-contrast, uniform light-background cleanup and frontal-face detail protection where detected.
- [x] Added automatic per-mode resolution/detail profiles and optimized cached 120-colour lookup.
- [x] Added deterministic local stroke-plan generation from the processed preview.
- [x] Added a final preview renderer and progressive local LIVE MIRROR renderer using the same stroke plan.
- [x] Added local START, PAUSE/RESUME and STOP controls in LIVE MIRROR.
- [x] Removed separate detail/refresh selector and standalone engine-log panel.
- [x] Added remove-image session reset.
- [x] Configured GitHub Actions to build this feature branch.

## Pending implementation
- [ ] Verify latest source commit builds and test the local stroke-plan renderer on-device.
- [x] Add Android AccessibilityService and frame-mapped gesture executor (device permission and target-app validation still required).
- [x] Implement transparent draggable/resizable Smart Drawing Frame overlay with saved bounds.
- [x] Persist frame bounds and map stroke-plan coordinates into the frame.
- [x] Connect floating controller START/PAUSE/STOP, live progress, colour Continue/Retry/Skip, SHOW/HIDE FRAME, SHOW/HIDE REFERENCE and LIVE MIRROR shortcut.
- [x] Add touch-through semi-transparent reference image overlay aligned to the saved frame.
- [x] Capture the foreground app at START and pause if the user switches away from the selected target app.
- [x] Persist stroke plan and progress checkpoints; recover the plan paused after process restart (up to 19 strokes may need repeating after an abrupt kill).
- [x] Add in-app 12×10 palette image loader, exact RGB sampling, local persistence and exact-colour stroke ordering. User still must load the original palette image.
- [x] Add colour-by-colour manual brush prompts with Continue, Retry and Skip controls. Requires exact palette loaded and user-selected brush in WePlay.
- [ ] Test all seven modes, pause/resume, exact palette extraction, frame mapping and target-app behaviour on a physical device.
- [ ] Produce and verify final APK.

## Important limitations until connected
- Accessibility gesture execution is implemented in source but must be enabled in Android Accessibility settings and verified against WePlay on the user's device.
- Current gesture executor uses the brush colour selected in WePlay. COLOR mode pauses at each exact palette swatch and requires manual brush selection; automatic UI brush switching is not implemented.
- LIVE MIRROR renders the shared stroke plan and follows actual accessibility gesture completion when the executor is connected; without accessibility it can run local preview playback.
- A real target-app drawing executor requires the user to enable the app's Android accessibility service and grant overlay permission.
- The exact palette cannot be populated until the original 12×10 palette image is selected in the app.


## Latest VYROX UI pass
- [x] Removed the Engine Log tab from Live Center.
- [x] Live Center now has only PREVIEW and LIVE MIRROR; no START/PAUSE/STOP controls are shown there.
- [x] Added concise mode-specific style selectors and passed the selected style into image processing.
- [x] COLOR mode is gated until the user's original 12×10 palette is loaded; generated colours are not used.
- [x] Preserved exact palette RGB values through stroke-plan creation by snapping each generated stroke colour back to one of the 120 loaded swatches.
- [x] Floating controller now exposes only visible START and PAUSE/RESUME controls; removed STOP, frame, mirror, Continue, Retry and Skip controls.
- [x] Floating controller position is persisted; its panel has one resize grip and keeps the saved top-left anchor while resizing.
- [x] Smart Frame has one app-side ON/OFF control, a single bottom-right resize handle, transparent drawing area and OBITO label in the lower corner.
- [x] Smart Frame show requests are idempotent; opening/closing other app screens no longer toggles it.
- [x] Accessibility enable button is shown only while the VYROX accessibility service is disabled.
- [x] Added pressed neon glow feedback to the main app buttons and controls.
- [x] Added lightweight Japanese Matrix Rain with vertical OBITO UCHIHA streams.
- [ ] Run GitHub Actions build and verify the new APK.
- [ ] Device-test mode styles, frame gestures, floating position/resize, accessibility state and Matrix Rain performance.
- [ ] Load and verify the user's own original 120-colour image on-device.


## Dense drawing-engine upgrade
- [x] Increase stroke-plan raster density from 240px wide / alternate rows and pixels to up to 512px wide × 768px high with every row and every pixel sampled.
- [x] Generate touching adjacent colour runs and alternating serpentine row direction instead of always restarting each row from the same side.
- [x] Preserve exact 120-palette grouping for COLOR mode while keeping serpentine ordering for other modes.
- [x] Slightly overlap local preview strokes to reduce visible raster seams.
- [x] Increase recoverable saved-plan limit to support denser stroke plans.
- [ ] Validate stroke coverage and brush-size calibration on the actual WePlay board; physical zero-gap coverage depends on target brush width and board scaling.
- [x] Add tile-based image-region complexity scoring and deterministic region-aware stroke ordering for non-COLOR plans.
- [x] Add source-image edge-density/detail diagnostics and a clearly labelled execution-time estimate.
- [x] Add live stroke completion percentage and estimated remaining time to LIVE MIRROR.
- [x] Add automatic mode recommendation with an APPLY MODE action; COLOR remains gated until the original 120-swatch palette is loaded.
- [x] Add rotate 90°, horizontal flip and 10% center-crop toggle before image processing.
- [ ] Add camera/screenshot-backed uncovered-area verification and correction pass; preview-only coverage must not be presented as proof of physical board coverage.
- [ ] Calibrate actual brush width and board-to-screen mapping; add adaptive physical brush-size changes only if the target app exposes a reliable control.
- [ ] Add curved/contour gesture paths and verify target-app gesture support before enabling them.
- [x] Before/after source and processed-result comparison is available in the dashboard.
- [x] Add persistent on-device drawing history with mode, profile, dimensions, stroke count, progress and session status.
- [x] Add selectable FAST / BALANCED / DETAIL gesture-pacing profiles; source resolution and pixel detail remain unchanged across profiles.
- [x] Add offline local edge-aware sharpening enhancement; it runs on-device and does not upload images.
- [ ] Integrate a bundled on-device super-resolution / learned enhancement model; current enhancement is deterministic image processing, not a generative AI model.
- [ ] Benchmark processing/memory/runtime on a representative image set and physical device.
- [ ] Build and inspect the latest branch commit; device-test all transformations, estimates and region ordering.


## Smart optimizer and editing pass
- [x] Added deterministic 32×32 tile complexity scoring and region-aware ordering for non-palette stroke plans.
- [x] Added image edge-density diagnostics and a detail-level classification.
- [x] Added a rough 120ms-per-stroke execution estimate; this is not a guaranteed ETA and varies with device/target-app latency.
- [x] Added LIVE MIRROR completion percentage and remaining-time estimate.
- [x] Added automatic drawing-mode recommendation and one-tap application; COLOR still requires the original 120-colour palette.
- [x] Added 90-degree rotation, horizontal flip and optional 10% center crop before image processing.
- [ ] Physical zero-gap coverage, brush-width calibration and correction passes remain unverified and are not claimed complete.
- [ ] Curved/contour gestures and persistent multi-session drawing history remain pending.


## VYROX Smart Engine 2.0 integration pass
- [x] Keep original pixel RGB values intact for non-COLOR plans; the optimizer may reorder complete strokes but no longer quantizes nearby colours into averaged buckets.
- [x] Keep exact 120-swatch COLOR workflow and its manual brush selection requirement.
- [x] Add optional offline local enhancement (edge-aware sharpening); source and processed preview remain available side-by-side.
- [x] Add persistent local drawing-history records and update their progress/status as accessibility strokes complete.
- [x] Replace the fixed actual-drawing ETA with a measured active-time-per-stroke estimate; paused time is excluded from the estimate.
- [x] Persist accessibility drawing progress after every completed stroke and preserve the session on accessibility interruption by pausing instead of stopping.
- [x] Make FAST / BALANCED / DETAIL profiles adjust gesture pacing only; source resolution and processing detail are held constant to avoid silently reducing image accuracy.
- [x] Existing rotate, flip, crop, auto-mode suggestion, diagnostics, Japanese Matrix Rain and Obito branding remain part of the branch.
- [ ] Add a bundled learned offline AI enhancement model; current local enhancement is a deterministic image-processing pass and must not be described as generative AI.
- [ ] Verify pause/resume, ETA, history recovery, profile pacing and image enhancement on the user's physical device.
- [ ] Verify real WePlay board coverage, brush calibration and no-gap performance with camera/screenshot feedback; preview coverage is not proof of physical coverage.


## VYROX Minimal Neon redesign (2026-12-24)
- [x] Removed Smart Analysis panel and its dashboard presentation.
- [x] Removed Drawing History panel, persistent history class and service progress dependency.
- [x] Removed manual crop/rotate/flip and enhancement controls from the main workflow.
- [x] Rebuilt the dashboard around image selection and drawing-style selection.
- [x] Added compact hybrid bottom navigation: HOME, MIRROR, COLOR, TOOLS.
- [x] Added AMOLED black, neon purple and cyan accent palette.
- [x] Kept Japanese Matrix Rain full-screen while reducing columns/glyphs and per-frame allocations.
- [x] Restyled Smart Frame and its single ON/OFF control in matching purple/cyan neon.
- [x] Restyled floating controller launcher and overlay; resume path now calls session resume separately.
- [ ] Build verification and on-device performance/gesture testing still required.
- [ ] Physical board coverage, brush calibration and gap correction remain unverified.


## Drawing executor reliability pass (2026-12-25)
- [x] Schedule strokes inside each 20-stroke gesture batch sequentially with one active pointer at a time; avoid simultaneous multi-touch that drawing apps may interpret as pinch/zoom.
- [x] Cap each batch at Android's reported maximum gesture stroke count; COLOR mode remains one stroke per dispatch for manual palette selection.
- [x] Anchor COLOR-mode output strokes to a real source palette swatch instead of averaging adjacent palette colours into an unintended third shade.
- [ ] Confirm sequential gesture behaviour, line continuity, actual brush coverage and frame mapping in the target drawing app on a physical Android 11+ device.
- [ ] Confirm exact 120-colour output with the user's original palette image loaded on-device.
