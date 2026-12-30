# VYROX-DRAW

Native Android drawing-assistant app built with Kotlin and Jetpack Compose.

## Current app structure

- **Home** — dashboard entry point and quick navigation.
- **Drawing** — select an image, choose a drawing mode, adjust image processing, and prepare a stroke plan.
- **Drawing View** — live stroke preview, progress metrics, colour navigation, drawing pace, floating controls, and Precision Frame.
- **Projects** — save and reopen projects, search and sort saved items, duplicate projects, and delete selected or all projects.
- **Image Tools / Queue** — image preparation and queued-image workflow.
- **Settings** — appearance preferences.
- **Permissions Center** — checks and shortcuts for Android accessibility, overlay, notification, and battery settings.

## Drawing engine

The app contains on-device image processing, stroke-plan generation, a stroke preview renderer, an accessibility-service drawing executor, and floating overlay services. Actual drawing into another app depends on the Android permissions, target-app behaviour, and device compatibility. Preview generation alone does not guarantee that a target app will accept every gesture.

## Build

GitHub Actions builds the Android app from the `vyrox-full-ui-redesign` and `vyrox-practical-features` branches. The workflow publishes a debug APK artifact when the build succeeds. Release builds require the configured signing secrets.

## Development notes

- Package: `com.obito.autodraw`
- UI: Jetpack Compose / Material 3
- Keep UI styling aligned with the Dark Navy + Cyber Neon palette and the shared `VyroxDesign` tokens.


## Engineering and verification

- Repository-wide contributor instructions are in [AGENTS.md](AGENTS.md).
- Architecture and state boundaries: [docs/architecture/overview.md](docs/architecture/overview.md).
- Regression-test plan: [docs/testing/strategy.md](docs/testing/strategy.md).
- Security review and approval gates: [docs/security/audit-plan.md](docs/security/audit-plan.md).
- CI pipeline: [docs/workflows/ci.md](docs/workflows/ci.md).
- Rollback and data-recovery plan: [docs/rollback/plan.md](docs/rollback/plan.md).

Run the available checks with:

```bash
gradle testDebugUnitTest
gradle lintDebug
gradle assembleDebug
```

The initial unit-test suite covers stroke-planner input guards and preservation of an isolated one-pixel detail. Passing CI does not replace physical-device validation of accessibility, overlays or target-app drawing.
