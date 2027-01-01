# VYROX API deployment

Cloudflare Workers + D1 backend starter. Source commit does not deploy infrastructure.

## Deploy
1. Create a Cloudflare account and install Node.js/Wrangler.
2. `npx wrangler login`
3. `npx wrangler d1 create vyrox-production`
4. Put the returned database ID in `wrangler.toml`.
5. `npx wrangler d1 execute vyrox-production --remote --file=schema.sql`
6. Set secrets: `npx wrangler secret put OWNER_ACCESS_KEY` and `npx wrangler secret put TOKEN_SECRET`.
7. `npx wrangler deploy` and save the HTTPS Worker URL.

Never commit owner keys, token secrets, signing keys or passwords.

## Routes
- GET /health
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
No location, photos, drawing content, screen contents, messages, contacts, keystrokes, installed-app lists or cross-app activity are collected. App telemetry must be separately disclosed and opt-in. Declining it must not disable local drawing. The API records anonymous installation IDs, not real-world identity. No download can be tied to a successful install until first launch.

The Owner App UI and regular VYROX app still require client integration and testing. This backend source does not itself create a live owner dashboard. Maintenance mode gates server-side services; it cannot remotely power off phones or disable local Android accessibility/overlay functions. A physically powered-off server cannot receive a remote restart request.

Free plan limits and uptime are provider-controlled. This starter does not guarantee 10,000 concurrent users or 24/7 uptime.
