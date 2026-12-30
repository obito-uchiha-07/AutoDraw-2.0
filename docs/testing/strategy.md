# Testing strategy

## Verification layers
1. **Compile/package:** `gradle assembleDebug` verifies Android source compilation and APK packaging.
2. **Unit tests:** `gradle testDebugUnitTest` for pure Kotlin logic and deterministic data transformations.
3. **Android lint:** `gradle lintDebug` for Android API, manifest and resource diagnostics.
4. **Compose/instrumentation:** use AndroidX Compose UI tests for visible states, controls, navigation and user interactions. Browser automation is not a substitute for native Android UI testing.
5. **Physical device:** verify permissions, overlay lifecycle, gesture execution and target-app behavior on supported hardware.

## Required regression coverage
- Image picker: successful selection, cancellation, unsupported/corrupt image and large-image recovery.
- Mode/preset changes: selected state, stale-plan invalidation and processing error recovery.
- Edit Tools: open/close without losing the selected image.
- Floating controller: permission denied/granted, start/stop, returning from Android Settings and accurate state display.
- Drawing session: start, pause, resume, stop, interruption and checkpoint restoration.
- Project storage: save, list, rename, duplicate and delete only the selected project; preserve unrelated records.
- Palette: exactly 120 slots, black at index 0, stable ordering and mapping regression.
- Theme: Dark and Light modes, compact layouts and system navigation insets.

## Testability requirements
- Prefer extracting deterministic, Android-independent calculations into small Kotlin functions before adding unit tests.
- Add Compose semantics labels/content descriptions to controls that need automated interaction.
- Keep tests independent and reset test state between runs.
- Never fabricate test coverage for Android services with local JVM tests; those require instrumentation or device validation.

## Current limitation
The repository guide reports no existing test source or test dependencies. The CI unit-test task can run, but this alone does not mean meaningful regression tests exist. Add test dependencies and tests only after identifying stable, pure contracts that can be tested without changing drawing behavior.
