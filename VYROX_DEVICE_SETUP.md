# VYROX Device Setup

1. Install the latest Debug APK from the successful GitHub Actions artifact.
2. Grant Display over other apps permission when Android requests it.
3. Enable VYROX Drawing Automation in Android Accessibility settings. The in-app enable button disappears once the service is enabled.
4. Select an image and choose one of the seven drawing modes, then select its compact style option.
5. Turn SMART FRAME on from the in-app control. Move the frame over the drawing board; drag the frame to reposition it and use its single bottom-right handle to resize. OBITO appears in the lower corner.
6. Turn FLOATING CONTROLLER on from the in-app control. Move the bubble anywhere on screen.
7. Open WePlay and keep its drawing board in the foreground.
8. Expand the floating bubble and use the visible START and PAUSE/RESUME buttons. The panel can be moved by its header and resized from its single lower grip.

## COLOR mode
- Load the user's own original 12-column × 10-row palette image. The first swatch must be pure black.
- COLOR mode remains unavailable until that exact 120-swatch palette has been loaded.
- Processed pixels and stroke colours are constrained to the loaded 120 RGB swatches only. No additional colours are generated.
- The current executor still requires manual brush selection in WePlay; the user's preferred colour-by-colour controls/workflow are to be specified later.

## Notes
- Start drawing while WePlay is foreground. The accessibility service captures the foreground app at Start and pauses if the foreground app changes.
- The Smart Frame is hidden during gesture execution so it does not intercept drawing touches. Saved bounds remain available for coordinate mapping.
- Stroke plans and progress checkpoints are saved locally and can be recovered paused after a process restart; after an abrupt kill, up to 19 recent strokes may need repeating.
- Android accessibility and overlay behaviour varies by device/vendor. Test a small image and a safe empty board first.
- This source still needs physical-device verification. The GitHub Actions APK must complete successfully before installation.
