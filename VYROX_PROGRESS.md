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
