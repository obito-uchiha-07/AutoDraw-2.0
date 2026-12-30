# CLAUDE.md — VYROX-DRAW

## Project

VYROX-DRAW is a native Android drawing-assistant app.  
It prepares local images into stroke plans and executes them in another app through Android Accessibility and overlay services.

## Stack and versions

- Kotlin 2.1.0; Android Gradle Plugin 8.9.2; Compose compiler plugin 2.1.0.
- Jetpack Compose / Material 3; Compose BOM 2025.02.00.
- Android compileSdk 35, targetSdk 35, minSdk 30.
- Java 17 bytecode; GitHub Actions uses Temurin 17 and Gradle 8.11.1.
- AndroidX Core 1.15.0, Activity Compose 1.10.1, Lifecycle Runtime 2.8.7, ExifInterface 1.4.1.
- ML Kit Face Detection 16.1.7; Play Services Tasks 18.2.0.
- Package/namespace: `com.obito.autodraw`; root Gradle project name: `AutoDraw`.

## Commands

There is no Gradle wrapper checked into this repository. Install JDK 17, Android SDK platform 35/build-tools 35.0.0 and Gradle 8.11.1 before running commands.

- **Dev/install:** `gradle installDebug`
- **Build debug APK:** `gradle assembleDebug`
- **Build release APK:** `gradle assembleRelease` (requires all four `VYROX_*` signing environment variables).
- **Unit tests:** `gradle testDebugUnitTest` (Robolectric/JUnit tests cover stroke-planner validation and isolated-pixel preservation).
- **Lint:** `gradle lintDebug`
- **CI build:** GitHub Actions workflow `.github/workflows/android-build.yml`; it builds debug by default and uploads an APK artifact.

## Architecture map

- `MainActivity.kt` — single Activity entry point; hosts `VyroxAppShell` and pauses drawing when the dashboard resumes.
- `VyroxAppShell.kt` — app theme, top-level navigation drawer, header, Settings and Permissions pages.
- `Dashboard.kt` — Home/Drawing workflow, image picker/preview, processing controls, style presets, queue, Drawing View and project dialogs. This is a large Compose screen; inspect the full relevant region before editing.
- `FloatingLauncherControls.kt` — in-app toggle for `VyroxFloatingService`; reads the existing overlay preference.
- `SmartFrameControl.kt` — in-app toggle for `SmartDrawingFrameService`.
- `LiveCenter.kt` — live progress metrics, speed and colour navigation.
- `VyroxStrokePlan.kt` — stroke/plan models, plan construction and Compose preview canvas.
- `VyroxAccessibilityService.kt` — shared drawing session persistence, progress and AccessibilityService gesture execution.
- `SourceDrawingEngine.kt` — raster-to-stroke path generation.
- `SourceStrokeTravelOptimizer.kt` and `VyroxSmartOptimizer.kt` — stroke ordering and diagnostics.
- `ImageProcessor.kt` — local image decode/preparation, mode processing and ML Kit face detection.
- `ColorPalette.kt` — exact 120-slot palette contract and colour mapping.
- `VyroxProjectStore.kt` — local JSON metadata and image-file persistence for saved projects.
- `ScreenshotGapDetector.kt` — compares a user-provided target-canvas screenshot with a reference bitmap.
- `overlay/VyroxFloatingService.kt` — native WindowManager floating controller.
- `overlay/SmartDrawingFrameService.kt` — native draggable/resizable drawing frame.
- `overlay/VyroxReferenceOverlayService.kt` — native reference-image overlay.
- `AppUpdater.kt` — checks release metadata, downloads APK and invokes Android package installation.
- `res/xml` — AccessibilityService and FileProvider declarations; `res/values` and `res/drawable` — app branding/theme/splash assets.

## Detected code conventions

- Keep UI in Kotlin Jetpack Compose; use `@Composable` functions and Material 3 components.
- Keep drawing/image algorithms in focused Kotlin `object` implementations; avoid putting processing loops in Composables.
- Use `internal` for implementation-only models/engines and explicit data classes for transfer/state models.
- Use `remember`/Compose state for transient UI; use the existing named SharedPreferences stores for persisted settings.
- Use coroutines and `Dispatchers.IO` for file/image work that can block the UI thread.
- Guard bitmap work against recycled/empty images and recycle owned bitmaps when their lifecycle ends.
- Wrap user-triggered file/project operations in `runCatching` and surface failures to the user.
- Keep UI dimensions in dp and typography in sp; use the existing compact uppercase label style.
- Follow Kotlin official formatting configured by `kotlin.code.style=official`.

## Hard rules — ask before changing

- Never change `ColorPalette`'s 120-slot ordering, black-first contract or exact-colour mapping without explicit approval.
- Never change stroke geometry, traversal, ordering, batch dispatch or gesture timing in the drawing engine/session as part of a UI task.
- Never change AccessibilityService gesture execution or overlay WindowManager behavior without an explicit task and device-test plan.
- Never delete saved project images, project metadata, saved plans or progress checkpoints as a navigation/UI cleanup side effect.
- Never change the `VyroxProjectStore` JSON keys or on-disk image format without a migration plan.
- Never weaken Android overlay/accessibility permission checks or silently claim a permission/service is enabled.
- Never commit keystores, signing secrets, tokens, local properties or credential files.
- Never upload user-selected images or drawing data to a cloud service; current image processing is local.
- Never change package ID, application ID, minSdk or signing configuration without owner approval.
- Never remove manifest service/provider declarations because a screen or navigation entry was hidden.

## Week-one gotchas

- The app has one Activity and Compose-driven navigation; there is no Navigation Compose graph or DI framework.
- The top-level page enum is private to `VyroxAppShell.kt`; dashboard page names are passed as strings.
- The floating and Smart Frame services are native Android Services, not Compose overlays. UI state and service state must stay synchronized through their existing preferences/lifecycle.
- Overlay permission is special access granted in Android Settings; starting a service before permission is granted must remain blocked.
- The AccessibilityService pauses drawing when the VYROX Activity returns to foreground. Do not treat dashboard resume as permission to resume drawing.
- The exact 120-colour palette is a user-provided/local contract; COLOR mode depends on it and manual brush selection in the target app.
- Project metadata is JSON in SharedPreferences and images are copied into `filesDir/vyrox-projects`; hiding Projects UI does not remove that data.
- Saved drawing plans/progress are persisted separately from project metadata.
- No Gradle wrapper is checked in. JVM tests use JUnit + Robolectric; expand coverage before relying on the suite as broad regression protection. CI build success is compile/package evidence, not physical-device validation.
- The workflow triggers on pushes to `vyrox-practical-features` and `vyrox-full-ui-redesign`, and supports manual debug/release selection. It uses `cancel-in-progress: true`, so a newer push can cancel an older run.
- `README.md`, `VYROX_PROGRESS.md` and `docs/RELEASE_SIGNING_SETUP.md` contain older branch/build-status wording; check the current Gradle and workflow files before relying on those claims.
- Release builds fail unless all four signing secrets are present: `VYROX_KEYSTORE_BASE64`, `VYROX_STORE_PASSWORD`, `VYROX_KEY_ALIAS`, `VYROX_KEY_PASSWORD`.

## Contributor instructions\n\nUse the repository-wide [AGENTS.md](AGENTS.md) as the authoritative workflow for ChatGPT/Codex-style changes. This file remains a compatibility/reference guide and does not require Claude tooling.\n\n## Change workflow

- Read every file the task touches before editing it.
- Write or update the relevant PRD/spec before implementation.
- Propose the smallest change with explicit risks and rollback.
- Keep commits scoped; avoid pushing repeated partial commits because CI cancels in-progress runs.
- Run debug build and lint; report test limitations honestly.
- Treat successful CI as build verification only; do not claim device verification without testing on hardware.
