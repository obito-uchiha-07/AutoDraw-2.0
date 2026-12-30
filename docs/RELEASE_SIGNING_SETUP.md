# VYROX-DRAW release signing setup

The Android build workflow is manual-only. Pushing source changes to this branch does not start an APK build.

## GitHub Actions secrets

In the repository, open **Settings → Secrets and variables → Actions → New repository secret** and add:

- `VYROX_KEYSTORE_BASE64`: Base64-encoded contents of the private `vyrox-release.jks` file.
- `VYROX_STORE_PASSWORD`: Keystore password from the private signing package.
- `VYROX_KEY_ALIAS`: `vyrox-release`.
- `VYROX_KEY_PASSWORD`: Key password from the private signing package.

On Linux, create the base64 value with:

```bash
base64 -w 0 vyrox-release.jks
```

On macOS:

```bash
base64 < vyrox-release.jks | tr -d '\n'
```

Never commit the keystore, passwords, or base64 value to the repository.

## Run a build

Open **Actions → VYROX-DRAW Android Build → Run workflow** and select:

- `debug` for a debug APK signed with the persistent cached debug key.
- `release` for the permanent release-signed APK (requires all four secrets above).

The workflow run number is used as the Android `versionCode`, so source commits do not change it and each manually requested build gets a higher number.

## Migration warning

The newly generated release key has a different certificate from the existing debug key. Android will not install a release-signed APK as an in-place update over a debug-signed installation. The first switch from debug to release may require one uninstall/reinstall. After migration, keep using this exact release keystore for every release APK or Android will reject future updates.
