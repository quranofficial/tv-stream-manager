# SportVip

Telegram bot for browsing the supplied 595-channel sports catalogue and creating an on-demand combined audio/video stream for VLC.

## Setup
1. Create a Telegram bot with BotFather and copy its token.
2. In this repository open Settings → Secrets and variables → Actions → New repository secret.
3. Add a secret named `BOT_TOKEN`. Never commit the token.
4. Open Actions → Telegram TV Bot → Run workflow.
5. Open the bot in Telegram and send `/start`.
6. Select one channel. The bot returns one combined MPEG-TS URL for VLC.

Commands: `/start`, `/search channel name`, `/status`, `/stop`, `/restart`, `/logs`.

## Stable stream links (recommended)

The relay URL can remain identical across bot restarts when it uses a **Cloudflare Named Tunnel** and a persistent access key. Configure these GitHub Actions repository secrets:

- `CLOUDFLARE_TUNNEL_TOKEN`: token for a Cloudflare Named Tunnel.
- `STREAM_PUBLIC_BASE`: the permanent public hostname routed by that tunnel, for example `https://tv.example.com` (do not use a `trycloudflare.com` URL).
- `STREAM_ACCESS_KEY`: a long, randomly generated key. Keep the value unchanged between workflow runs.

With all three secrets configured, Telegram and the Android app use the same stable URL pattern:
`https://tv.example.com/stream/CHANNEL_ID.ts?key=YOUR_STABLE_KEY`

The workflow publishes the current relay endpoint to `runtime.json`, which the Android app reads automatically. The key is also written there for app compatibility. Because the Android app currently reads this file from the public GitHub raw URL, treat the key as publicly visible and do not rely on it as a security boundary. Making the repository private without changing the app's config-fetch authentication would break automatic config loading.

### Important hosting limitation

A stable hostname and key do **not** make a GitHub-hosted runner permanent. GitHub Actions runners are temporary and this workflow intentionally rotates them before the job limit. During handoff/restart, streams can briefly stop, then resume at the same URL after the new runner and tunnel connect. For uninterrupted 24/7 playback with no restart gaps, run the relay on an always-on VPS/container host connected to the same Named Tunnel. GitHub Actions alone cannot guarantee zero downtime.

If the Named Tunnel secrets are missing, the workflow can still fall back to a Quick Tunnel for testing, but the URL and access key are temporary and will change on the next run.

The relay starts FFmpeg on demand for each viewer connection and combines separate audio/video tracks when needed. Close the VLC stream when finished.

## Channel key limitation
The sports catalogue contains channel IDs, names and API play-url endpoints. The exact HLS source is currently configured for BEIN SPORTS NEWS (ID 4353); other channels still require verified source URLs or exact CDN keys. The bot currently guesses a candidate key from the display name. The only exact mapping confirmed from the supplied example is BEIN SPORTS NEWS (ID 4353) has its supplied HLS URL configured as an explicit source. Other channels still use generated CDN-key candidates and must be tested individually. Add verified exact mappings to `stream_keys.json`, keyed by channel ID.

If a channel key is wrong or either source track is unavailable, VLC will not receive a valid combined stream. Do not attempt to bypass provider authentication or access controls. Use only streams your subscription permits, and never commit provider session tokens or private credentials.


## SportVip branding
The Telegram bot replies use the SportVip name. To change the actual Telegram display name shown in the chat header, use BotFather `/setname`; the bot username is changed separately with `/setusername`.

The BEIN SPORTS NEWS (ID 4353) HLS source is smoke-tested automatically by `.github/workflows/sportvip-source-test.yml`.
