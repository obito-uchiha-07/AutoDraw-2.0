# VYROX Owner Platform — implementation plan

## Product shape
- Keep VYROX-DRAW local-first: image selection, image processing, drawing plans, accessibility gestures, overlays and saved projects remain on the user's phone.
- Ship a separate Android application, package ID `com.obito.vyroxowner`, named **VYROX OWNER**.
- No web admin dashboard. Owner operations happen in the private Android Owner App.
- Keep the Owner App's black/graphite/grey palette, hamburger drawer, independent feature windows, compact cards and existing VYROX motion language.
- The current Owner App module is a UI foundation only. It intentionally displays no fabricated user metrics and keeps remote actions disabled until backend authentication and deployment exist.

## Proposed zero-cost starting stack (quota-bound)
| Responsibility | Candidate | Current free allowance / limitation |
|---|---|---|
| Identity | Firebase Authentication | No-cost tier includes up to 50,000 monthly active users for applicable auth services; SMS phone verification is billed separately. |
| API | Cloudflare Workers | 100,000 requests/day and 10 ms CPU per invocation on Free. |
| Relational records | Cloudflare D1 | Free allowance: 5 million rows read/day, 100,000 rows written/day, 500 MB per database, 5 GB account storage. Daily quotas stop queries when exceeded. |
| Push | Firebase Cloud Messaging | Use for owner announcements and update notices; Android notification permission remains user-controlled. |
| APK releases | Existing GitHub Releases workflow | Reuse signed release assets and version metadata. |
| Abuse protection | Cloudflare Turnstile / rate limits | Apply to any public-facing enrollment or recovery endpoints where appropriate. |

This stack is a prototype/low-traffic starting point, not a 10,000-concurrent-user guarantee. Quotas are shared and can be exhausted; a free service may throttle or reject requests. Do a load test before public launch. If all 10,000 users are expected to be online at once, or the app needs guaranteed 24/7 uptime, a paid capacity plan is required.

## Event and account lifecycle
1. A user sees a clear privacy notice and chooses whether to create an account and send basic diagnostics/usage events.
2. The app generates a random installation ID. Never use IMEI, serial number, advertising ID, contact list or unrelated app data as a device identifier.
3. On first launch, record the first-launch timestamp. A download cannot be reliably attributed to an installed user before the first launch; GitHub asset download counts are not proof of successful installation.
4. Record only VYROX app events needed for service operations: app opened, app version changed, permission status changed (granted/denied only), drawing session started/completed/failed (counts/status only), crash/error code and last heartbeat.
5. Do not upload selected images, drawing content, screen captures, touch/gesture contents, target-app names, messages, contacts or other app usage.
6. Location is off by default. Add a separate opt-in only if a real feature needs it; explain purpose and precision, allow revocation, and never collect background location for owner curiosity.
7. Provide account deletion and telemetry opt-out. Use retention windows and automatic deletion for raw event logs.

## Owner authorization and controls
- Owner access must be server-authorized, not based on a hidden button or a hard-coded client secret.
- Owner identity is provisioned server-side. Require MFA where available, short-lived tokens, device re-authentication for destructive actions and an immutable owner audit trail.
- User blocking revokes the account's server token/session and prevents server-dependent features from working. It cannot remotely uninstall the app or silently switch off Android Accessibility/overlay permissions.
- Global "VYROX SERVER OFF" is a maintenance flag checked by the app. Prefer this over powering off infrastructure; a fully powered-off server cannot receive a remote restart command.
- Destructive controls require confirmation, a reason, and an audit record.
- Push notifications must not contain private user data. App update installation always goes through Android's user-confirmed package installer.

## Delivery phases
1. **Owner UI foundation** — separate app module, dark navigation, independent sections, truthful offline/empty states. (Started in this commit.)
2. **Backend contract and schema** — define Firebase identity claims, D1 migrations, API routes, rate limits, retention and privacy notice.
3. **Secure backend** — implement authenticated Worker endpoints, server-side owner role checks, user registration, event ingestion, block/maintenance state, update metadata and audit logging.
4. **Client integration** — add consent screen and minimal event reporting to VYROX-DRAW; connect Owner App to live APIs.
5. **Deployment and verification** — create provider projects, configure secrets outside source control, deploy migrations/Worker, test owner-only authorization and load-test quotas.
6. **Release** — build and sign both APKs; distribute Owner App privately.

## Required external setup
No provider account, Firebase project, Cloudflare account, domain, API key or deployment credential is present in the repository. Source code alone cannot create or deploy these resources. Never commit service-role keys, private keys or signing material.
