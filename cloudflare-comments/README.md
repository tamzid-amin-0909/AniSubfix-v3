# AniLab Comments & Live Chat (Cloudflare Free Tier)

One-time setup (~2 minutes):

1. Open a terminal inside `cloudflare-comments/` and install Wrangler:
   ```bash
   npm install
   npx wrangler login
   ```
2. Create the D1 database:
   ```bash
   npx wrangler d1 create anilab_comments
   ```
   Copy the printed `database_id` into `wrangler.toml`.
3. Create the tables and indexes:
   ```bash
   npm run db:init
   ```
4. Deploy the Worker + Live Chat Durable Object:
   ```bash
   npm run deploy
   ```
5. *(Optional — for keyword GIF search)* Add a free KLIPY API key as a Worker secret:
   ```bash
   npx wrangler secret put KLIPY_API_KEY
   ```
   Without this key, the app automatically uses keyless SFW anime reactions (`nekos.best` + `otakugifs.xyz`).
6. Open AniLab -> **Profile** -> **Community Comments Backend**, paste your deployed `https://...workers.dev` URL, and tap **Save**.

## Included Safeguards
- Parameterized SQL queries across both D1 and Durable Object SQLite.
- Strictly SFW GIF allowlist (`nekos.best`, `otakugifs.xyz`, optional `klipy.com`) plus NSFW keyword/category blocking on both server and app.
- Per-user rate limiting (2.5s cooldown in Live Chat, 10s in anime comments), ownership checks on delete, and auto-hiding comments after 5 unique reports.
- **Live Chat:** SQLite Durable Object with WebSocket Hibernation, keeping the last **300 messages** automatically.
- **Anime Comments:** Keeps up to **200 stored top-level comments** per anime, always protects the **Top 5 most-loved** plus the newest **40**, deletes oldest least-popular first, and preserves the real lifetime `total_comments` count forever.
