# Testing strategy

## Verification layers
1. **Compile/package:** `gradle assembleDebug` verifies Android source compilation and APK packaging.
2. **Unit tests:** `gradle testDebugUnitTest` covers deterministic Kotlin logic and storage behaviour under Robolectric.
3. **Android lint:** `gradle lintDebug` checks Android APIs, manifest declarations and resources.
4. **Compose/instrumentation:** use AndroidX Compose UI tests for visible states, controls, navigation and user interactions. JVM tests do not replace native UI tests.
5. **Physical device:** verify runtime permissions, overlay lifecycle, gesture execution, notification actions, frame positioning and target-app behaviour on supported hardware.

## Automated test coverage
The JUnit/Robolectric test source set is configured in `app/build.gradle.kts`. The repository includes:
- `VyroxStrokePlannerTest`: isolated pixel retention and rejection of recycled or oversized bitmaps.
- `VyroxDrawingSpeedTest`: integer normalization, finite-value fallback, supported bounds and preset contract.
- `VyroxProjectStoreTest`: save/list, rename, duplicate, selected-item deletion, delete-all and default-name sequencing.
- `ColorPaletteTest`: 120-slot contract, canonical black slot, stable labels and grayscale-slot integrity.

These tests cover JVM/Robolectric contracts only. They do not prove Compose rendering, Android overlay permissions, accessibility-service lifecycle, notification delivery or real target-app drawing.

## Required device/UI regression coverage
- Image picker: successful selection, cancellation, unsupported/corrupt image and large-image recovery.
- Mode/preset changes: selected state, stale-plan invalidation and processing error recovery.
- Edit Tools: open/close without losing the selected image.
- Floating controller: permission denied/granted, start/pause/resume, collapse/expand, drag, return from Android Settings and accurate live state.
- Smart Frame: transparent centre, drag/resize, cursor positioning, light sweep, notification SAVE AND OFF, persistence and Save & Exit navigation.
- Drawing session: interruption, checkpoint restoration and safe-stop behaviour.
- Preview: original image remains unchanged when palette/mode action controls are used.
- Project UI: autosave/reopen, selection state, confirmation flows, multi-select and responsive List/Grid layouts.
- Palette UI: normal 120-colour mode, grayscale-only 12-shade mode and black-and-white mode with white paper skipped.
- Theme/layout: Dark, Light and System modes, compact layouts, insets and rotation.

## Testability requirements
- Keep deterministic calculations in small Kotlin helpers and test their contract.
- Use isolated temporary app storage and clear test preferences between test cases.
- Add Compose semantics labels/content descriptions where automated interaction is required.
- Never claim JVM coverage for Android services or operating-system settings; use instrumentation and physical-device checks for those behaviours.

## Deferred final verification
After source changes are committed, run `gradle testDebugUnitTest`, `gradle lintDebug`, then `gradle assembleDebug` (or the configured release task). Review the GitHub Actions result and install the generated APK on a physical device before marking runtime checks complete.
