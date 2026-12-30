# Security review and remediation plan

## Security boundaries
- Android AccessibilityService and overlay permissions are user-granted special access.
- The FileProvider must remain non-exported and grant only the configured paths.
- Update APKs are downloaded from GitHub Releases and handed to Android's package installer.
- Images and saved projects are local user data; they must not be uploaded.
- Signing keys and passwords belong only in protected CI secrets.

## Initial source-review observations
- `AppUpdater.kt` currently trusts the release asset URL returned by GitHub metadata, follows the platform connection behavior, checks only that the downloaded file is larger than a small minimum, and does not verify a published SHA-256 digest or APK signing-certificate identity before presenting installation. This needs a dedicated remediation.
- The workflow needs write access to publish a GitHub Release. Do not remove that permission without separating release publication into a narrowly scoped job.
- The manifest contains the expected exported launcher Activity and AccessibilityService binding permission; overlay services and FileProvider are non-exported. Recheck all declarations when changing service behavior.
- Project paths are persisted as local absolute paths. Any path-hardening change must include backward compatibility for existing saved projects.

## Remediation priority
| Priority | Area | Required review |
|---|---|---|
| High | APK updater | HTTPS host allow-list, redirect policy, bounded streaming download, checksum/signature validation, safe temporary-file replacement and clear failure states |
| High | Signing | Confirm no key material or credentials are tracked; keep secrets out of logs and artifacts |
| Medium | FileProvider | Review XML path scope and ensure only intended cache/files directories are exposed |
| Medium | Project store | Validate stored paths remain within the app's project directory before file operations; preserve legacy records safely |
| Medium | Android components | Review exported flags, service permissions, intent handling and special-use foreground-service declaration |
| Medium | Dependencies | Run a current dependency vulnerability audit and document exact affected coordinates/versions |
| Low | Diagnostics | Avoid leaking local file paths, user content or secrets in user-visible errors/logs |

## Approval gate
The updater and persisted-path remediation are security-sensitive. Before implementation, present exact files, proposed validation rules, compatibility risks and rollback. Do not silently alter signing, install permissions, saved project data or Android service declarations.
