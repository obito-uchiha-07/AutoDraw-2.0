# Repository instructions — VYROX-DRAW

## Mission
Maintain VYROX-DRAW as a native, local-first Android drawing assistant built with Kotlin and Jetpack Compose. Prefer small, evidence-backed changes. Never claim a build, test, security review or device check passed unless its result is available.

## Stack and commands
- Namespace/application ID: `com.obito.autodraw`; root Gradle project: `AutoDraw`.
- Kotlin 2.1.0, AGP 8.9.2, Compose BOM 2025.02.00, compile/target SDK 35, min SDK 30, Java 17.
- CI uses Temurin 17 and Gradle 8.11.1. There is no checked-in Gradle wrapper.
- Commands: `gradle testDebugUnitTest`, `gradle lintDebug`, `gradle assembleDebug`, `gradle assembleRelease`.
- Release signing requires `VYROX_KEYSTORE_BASE64`, `VYROX_STORE_PASSWORD`, `VYROX_KEY_ALIAS`, `VYROX_KEY_PASSWORD`.

## Protected contracts
- Do not reorder or approximate the exact 120-slot palette; black remains slot 1.
- Do not change stroke geometry, path ordering, gesture execution, batching, pacing, checkpoints or resume semantics as part of UI cleanup.
- Do not change AccessibilityService, overlay service, permission or FileProvider declarations without a dedicated security/device-test plan.
- Do not change saved-project JSON keys, image storage format, saved plans or progress checkpoints without a migration plan.
- Hiding Projects navigation must not delete project metadata or images. Keep automatic/local saving intact.
- Keep image processing local. Do not upload user images or drawing data.
- Do not change package ID, minSdk, signing identity or release key handling without owner approval.
- Never commit keystores, credentials, tokens, local.properties or generated build outputs.

## Change process
1. Inspect the complete touched files and relevant call sites before editing.
2. State the intended behavior, files, risks, alternatives and rollback for non-trivial work.
3. Preserve existing behavior outside the requested scope; do not remove uncertain code.
4. For security-sensitive changes, provide a specific plan and obtain owner approval before implementation.
5. Add tests for new pure logic where practical. Compose UI behavior should use Compose UI/instrumentation tests, not browser-only Playwright.
6. Run unit tests, lint and debug build after the planned batch. Report unavailable tests and physical-device checks separately.
7. Keep changes buildable and avoid repeated pushes that start duplicate CI runs.

## Architecture guide
See `docs/architecture/overview.md`, `docs/testing/strategy.md`, `docs/security/audit-plan.md`, `docs/workflows/ci.md` and `docs/rollback/plan.md`.
