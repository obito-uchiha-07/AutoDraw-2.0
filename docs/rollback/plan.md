# Rollback and recovery plan

## Before changes
- Record the current branch and commit SHA.
- Keep the exact palette, drawing plan/session persistence and project storage contracts unchanged.
- Do not delete project images, metadata, checkpoints or generated user data.
- Keep changes in small, reviewable commits and retain the previous workflow configuration in Git history.

## Rollback
1. Identify the first failing commit and affected files from the GitHub Actions log.
2. Revert only the offending commit(s); do not force-push over user work.
3. Re-run unit tests, lint and debug build on the reverted branch.
4. If a data format change is ever approved, use a versioned migration with a tested backup/restore path; never rely on code rollback alone to reverse destructive data changes.
5. For release signing/update failures, stop publication and retain the last known-good release asset. Never rotate or replace signing identity as an emergency workaround.

## Recovery acceptance
- Existing saved projects remain visible and readable.
- Drawing plans and confirmed progress checkpoints remain recoverable.
- Floating/accessibility permission state is not falsely reported as enabled.
- The last known-good APK remains installable with the existing signing identity.
