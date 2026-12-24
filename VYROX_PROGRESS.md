# VYROX Development Checklist

Target branch: `vyrox-integrated-dashboard`

## Completed and committed
- [x] Redesigned dashboard layout and seven mode selectors.
- [x] Added local preview processing profiles for OUTLINE, COLOR, SHADING, BLACK & WHITE, SKETCH, COMIC and PIXEL ART.
- [x] Added deterministic local stroke-plan generation from the processed preview.
- [x] Added a final preview renderer and progressive local LIVE MIRROR renderer using the same stroke plan.
- [x] Added local START, PAUSE/RESUME and STOP controls in LIVE MIRROR.
- [x] Removed separate detail/refresh selector and standalone engine-log panel.
- [x] Added remove-image session reset.
- [x] Configured GitHub Actions to build this feature branch.

## Pending implementation
- [ ] Verify latest source commit builds and test the local stroke-plan renderer on-device.
- [ ] Connect local stroke-plan executor to an Android AccessibilityService and dispatch real gestures.
- [ ] Implement the transparent, draggable and resizable Smart Drawing Frame overlay.
- [ ] Persist frame bounds and map stroke coordinates into the frame.
- [ ] Expand floating controller to control the real shared drawing session and frame.
- [ ] Add background/recovery handling and truthful engine status.
- [ ] Integrate the user's exact 120-colour palette (12x10, original RGB/order). This requires the original palette image; do not generate substitute colours.
- [ ] Implement colour-by-colour prompts, retry, skip and continue using the exact palette.
- [ ] Test all seven modes, pause/resume, frame mapping and target-app behaviour on a physical device.
- [ ] Produce and verify final APK.

## Important limitations until connected
- The local LIVE MIRROR renders the shared local stroke plan only; it does not yet draw inside WePlay.
- A real target-app drawing executor requires the user to enable the app's Android accessibility service and grant overlay permission.
- The exact palette cannot be populated until the original palette image is supplied.
