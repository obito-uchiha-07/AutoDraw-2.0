# GitHub Actions workflow

## Android verification pipeline
The Android workflow is the single source of CI build orchestration:
1. Checkout the selected branch and configure Temurin 17 / Gradle 8.11.1.
2. Install Android platform 35 and build-tools 35.0.0.
3. Validate release signing secrets only for release builds.
4. Run `testDebugUnitTest`.
5. Run `lintDebug`.
6. Build the selected debug or release APK.
7. Validate APK archive integrity; verify release APK signature.
8. Upload the APK and SHA-256 manifest as a workflow artifact.
9. Publish the stable debug update asset to GitHub Releases.

## Concurrency
Use a branch-scoped concurrency group with `cancel-in-progress: false`. A queued verification run should not be silently cancelled by a later push. Batch related changes and trigger one final build after the update set is ready.

## Permissions and secrets
The workflow currently publishes GitHub Releases, so its job requires `contents: write`. If release publishing is separated into its own job in the future, give the build job read-only permissions and grant write access only to the release job. Never print signing secrets or keystore contents.

## Evidence
A successful workflow proves the configured tasks passed on the GitHub runner. It does not prove physical-device behavior, Android permission flows, overlay reliability or drawing accuracy in a third-party app.
