# VYROX Android

Native Android app built with Kotlin and Jetpack Compose.

## Current implemented features
- VYROX black/neon-green interface and Matrix rain background.
- Select a photo from Android's image picker.
- Choose OUTLINE, COLOR, or SHADING processing.
- Generate an in-app processed image preview.
- Adjust image detail and reference opacity controls.

## Not implemented yet
- Android Accessibility Service based drawing automation.
- Draggable floating controller and reference overlay window.
- LIVE MIRROR / MediaProjection capture.
- Actual stroke-path generation, pause/resume, and drawing progress.

The preview is an image-processing result only; it does not draw into another app.
Builds are configured through the GitHub Actions workflow.
