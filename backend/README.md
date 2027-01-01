# VYROX API deployment

Cloudflare Workers + D1 backend starter. A source commit does not deploy infrastructure.

## Required one-time setup
1. Create a Cloudflare account and install Node.js/Wrangler.
2. Run `npx wrangler login`.
3. Run `npx wrangler d1 create vyrox-production`.
4. Replace `database_id` in `wrangler.toml` with the exact ID returned by Cloudflare.
5. Set secrets: `npx wrangler secret put OWNER_ACCESS_KEY` and `npx wrangler secret put TOKEN_SECRET`.
6. Deploy from this directory: `npx wrangler d1 execute vyrox-production --remote --file=schema.sql`, then `npx wrangler deploy`.
7. Save the deployed HTTPS Worker URL.

Optional GitHub deployment: add repository Actions secrets `CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID`, then run the **Deploy VYROX Backend** workflow manually. The database ID and owner/token secrets must already be configured in Cloudflare.

Never commit owner keys, token secrets, signing keys or passwords.

## Routes
- GET /health
- GET /v1/status (public maintenance-state check used by the VYROX app)
- POST /v1/owner/session {owner_key}
- POST /v1/install/register {installation_id,app_version,android_version,device_model,telemetry_consent:true}
- POST /v1/events (Bearer user token; allowlisted event_type)
- POST /v1/install/delete (Bearer user token; withdraw telemetry and delete that installation's records)
- GET /v1/owner/dashboard
- GET /v1/owner/users
- GET /v1/owner/activity
- GET or PUT /v1/owner/maintenance {enabled:boolean}
- POST /v1/owner/users/{installation_id}/block or /unblock

## Privacy and product boundaries
No location, photos, drawing content, screen contents, messages, contacts, keystrokes, installed-app lists or cross-app activity are collected. App telemetry is optional and off by default; declining it must not disable local drawing. The app sends app-open and periodic heartbeat events only after opt-in. Device model and Android/app version are used for compatibility diagnostics. The API records anonymous installation IDs, not real-world identity. No download can be tied to a successful install until first launch.

Maintenance mode gates server-side services; it cannot remotely power off phones or disable local Android accessibility/overlay functions. A physically powered-off server cannot receive a remote restart request.

Free plan quotas and availability are provider-controlled. This starter does not guarantee 10,000 concurrent users or 24/7 uptime. The Owner App's update publishing and push-announcement screens still need their release/FCM services configured.
