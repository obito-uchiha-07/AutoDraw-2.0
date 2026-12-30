# VYROX-DRAW Security Setup

## Never commit secrets
Do not put passwords, API keys, access tokens, signing keys, keystore files, or Base64-encoded keystores in this repository, even if the repository is private.

## Android release signing
Store these values only in GitHub Actions repository secrets:
- VYROX_KEYSTORE_BASE64
- VYROX_STORE_PASSWORD
- VYROX_KEY_ALIAS
- VYROX_KEY_PASSWORD

The release workflow should read them from the GitHub Actions secrets context and pass them to Gradle as environment variables. Never print them in logs.

## Other credentials
For each external service, create a separate GitHub Actions secret (or use the provider's secure runtime secret store). Keep only the variable name and setup instructions in source control. Do not add real values to this document.

## Local files to ignore
Keep local signing files and environment files out of Git:
- *.jks
- *.keystore
- *.p12
- *.pem
- .env
- .env.*
- local.properties

Review ignore rules before committing. If a credential was ever committed, deleting the file in a later commit is not enough: revoke/rotate that credential and clean repository history as appropriate.

## Safe workflow practices
- Do not echo secrets or enable shell tracing (set -x) in signing steps.
- Do not upload keystores or credential files as build artifacts.
- Limit repository and Actions access to trusted people.
- Review third-party Actions and pin them to full commit SHAs where practical.
- Use least-privilege tokens and rotate any credential suspected to be exposed.

## Important
Making the repository private is useful, but it does not make committed secrets safe. Git history, forks, logs, downloaded artifacts, and collaborator access can still expose them.
