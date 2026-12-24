# VYROX Device Setup

1. Install the latest Debug APK from the successful GitHub Actions artifact.
2. Open VYROX and grant Display over other apps permission when asked.
3. Tap **ENABLE DRAWING ACCESSIBILITY**, then enable **VYROX Drawing Automation** in Android Accessibility settings.
4. Select an image and choose one of the seven drawing modes.
5. Turn **SMART DRAWING FRAME** on. Drag the frame over the WePlay drawing board and resize its edges/corners.
6. Turn **FLOATING CONTROLLER** on and move its bubble away from the board.
7. Open WePlay and keep its drawing board in the foreground.
8. Tap the floating bubble, expand the panel, then tap **START**. The gesture executor sends strokes to whichever app is foreground, so start while WePlay is foreground.
9. Use the floating panel to PAUSE, CONTINUE, STOP, RETRY COLOR, SKIP COLOR, SHOW/HIDE FRAME and SHOW/HIDE REFERENCE. Returning to the VYROX dashboard automatically pauses active gesture execution.
10. In COLOR mode, first load the original cropped 12-column × 10-row palette image in VYROX. The first swatch must be pure black. When prompted, manually select the shown swatch in WePlay and tap CONTINUE on the floating panel.

## Important notes
- Keep WePlay foreground while drawing. Press START on the floating controller, not the dashboard. The accessibility service captures the foreground app at Start and pauses if the foreground app changes.
- The Smart Drawing Frame is hidden during gesture execution so it does not intercept drawing touches. Its saved bounds remain active for coordinate mapping. The optional reference image overlay is touch-through and uses the same frame bounds.
- The executor uses the brush colour currently selected in WePlay. COLOR mode pauses at each exact palette swatch and asks the user to select it manually.
- Stroke plans and progress checkpoints are saved locally and can be recovered paused after a process restart; after an abrupt kill, up to 19 most recent strokes may need repeating.
- Android accessibility and overlay behaviour varies by device/vendor. Test a small image and a safe empty board first.
- This source has not yet been physically tested on the user's device. The final APK must be installed and verified there.
