# Web build: how it is put together and deployed

Two pages are served from one Cloudflare Worker:

| route | file | what it is |
|---|---|---|
| `/` | `web/index.html` | the app itself, a single self-contained HTML file |
| `/download` | `web/download.html` | the download page: hero, icons, QR, link to the APK |
| `/doyouni.apk` | built APK | the install file the download button points at |
| `/media/*.mp4` | `web/media/` | the four ghost clips the app plays |
| `/og.png`, `/icon-*.png`, `/apple-touch-icon.png`, `/favicon-32.png` | `icons/` | the app icon at the sizes the pages ask for, plus the social card |

## Why a Worker and not static hosting

Every file is embedded in the Worker module as base64 and served byte for byte, with
HTTP range support so video and APK downloads behave on phones. The route table is
`web/deploy/manifest.json`; nothing is served that is not listed there.

## Deploy

```bash
# 1. build the APK (see the root README) and put it here
cp app/build/doyouni.apk web/deploy/apk/doyouni.apk

# 2. build the Worker module from the route table
python3 web/deploy/make_site_worker.py web/deploy/manifest.json build/main.mjs

# 3. upload it (needs a Cloudflare API token with Workers Scripts: Edit)
./web/deploy/deploy-site-worker.sh web/deploy/manifest.json doyouni-ghost
```

`deploy-site-worker.sh` reads the token from `$CF_TOKEN` and the account id from the
top of the script; both are yours to set. Nothing secret belongs in this repo.

After a deploy, check the served bytes match what you meant to ship:

```bash
curl -s https://<worker>.workers.dev/ | sha256sum
```

## Editing the pages later

Both pages are plain HTML with inline CSS and JS, no build step and no framework.
The ghost clips are the only external files the app itself loads; the download page
loads its clip, its icons and the social card.

`web/index.html` and `web/download.html` are the exact files that are live. If you
change one, redeploy and confirm the new hash, because the Worker serves whatever
was embedded at deploy time.
