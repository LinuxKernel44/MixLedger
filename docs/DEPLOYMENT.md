# Deployment

This is the setup the project runs on (the commands are a reference condensed from that server, so adapt them): one small Linux VPS, nginx, systemd, Let's Encrypt. Adapt names as needed. The
checked-in nginx files use the placeholder domain `mixledger.example.com`; replace it with yours.

| Piece | Location |
|---|---|
| Code and venv | `/opt/mixledger` (root-owned) |
| Data (SQLite) | `/srv/mixledger` (owner `mixledger`, mode 700) |
| App secrets | `/etc/mixledger/mixledger.env` (root, mode 600) |
| Backup secrets | `/etc/mixledger/backup.env`, `backup_ssh_key`, `backup_known_hosts` (root, mode 600) |
| Service | `mixledger.service`, uvicorn on `127.0.0.1:15630` |

## 1. Server

```bash
sudo apt install python3 python3-venv ffmpeg nginx certbot rsync   # Python 3.14 is required
sudo useradd --system --home /srv/mixledger --shell /usr/sbin/nologin mixledger
sudo install -d -o mixledger -g mixledger -m 700 /srv/mixledger
sudo install -d -m 755 /opt/mixledger /etc/mixledger
sudo python3 -m venv /opt/mixledger/venv
```

## 2. Dropbox app

Create an app at <https://www.dropbox.com/developers/apps> with scopes `files.metadata.read` and `files.content.read`.
Register the redirect URI `https://YOUR_DOMAIN/api/dropbox/callback` and the webhook URI `https://YOUR_DOMAIN/api/dropbox/webhook`.

## 3. Secrets

Create `/etc/mixledger/mixledger.env` (see [`.env.example`](../.env.example)):

```ini
MIXLEDGER_MASTER_KEY=<output of: python -m app.cli generate-master-key>
MIXLEDGER_BASE_URL=https://YOUR_DOMAIN
MIXLEDGER_DROPBOX_APP_KEY=...
MIXLEDGER_DROPBOX_APP_SECRET=...
```

```bash
sudo chmod 600 /etc/mixledger/mixledger.env
```

**Optional, for the Android app:** so that client and delivery links open in the app instead of the browser, add the
SHA-256 fingerprint(s) of the key the APK is signed with (comma-separated, `AA:BB:...`). The server then publishes
`/.well-known/assetlinks.json`; without it that address answers 404. The app must be built for your domain
(`APP_LINK_HOST=your.domain ./gradlew assembleRelease`, see [android/README.md](../android/README.md)).

```ini
MIXLEDGER_ANDROID_CERT_SHA256=AA:BB:...
```

**Optional, how long you stay signed in:** the admin session slides, so you stay signed in on the site and in the
Android app while you use them. It ends after 30 idle days, and 90 days after sign-in at the latest (then password and
authenticator code are asked again). Change it with:

```ini
MIXLEDGER_SESSION_IDLE_DAYS=30
MIXLEDGER_SESSION_MAX_DAYS=90
```

## 4. Install the app

```bash
git clone https://github.com/LinuxKernel44/MixLedger.git && cd MixLedger
sh deploy/deploy.sh          # rsync to /opt/mixledger, install units and CLI, restart, health check
sudo mixledger-cli create-admin --username you
```

`deploy.sh` installs `mixledger.service`, the backup service and timer, and the `mixledger-cli` and `mixledger-backup` wrappers.

## 5. nginx and TLS

```bash
sudo install -d /etc/nginx/snippets
sudo cp deploy/mixledger-proxy.conf /etc/nginx/snippets/
sudo cp deploy/nginx-mixledger-http-context.conf /etc/nginx/conf.d/zz-mixledger.conf   # http-level: limit zones, log format
sudo install -d /var/www/acme-lumio    # webroot for ACME challenges (name inherited from the author's server; keep it or edit both files)
sudo cp deploy/nginx-mixledger-http.conf /etc/nginx/sites-enabled/mixledger.YOUR_DOMAIN
sudo nginx -t && sudo systemctl reload nginx
sudo certbot certonly --webroot -w /var/www/acme-lumio -d YOUR_DOMAIN
sudo cp deploy/nginx-mixledger-https.conf /etc/nginx/sites-enabled/mixledger.YOUR_DOMAIN
sudo nginx -t && sudo systemctl reload nginx
```

Replace `mixledger.example.com` with your domain in both nginx files first. The http-level file defines the rate-limit zones and the access-log format that **redacts link tokens**. Do not skip it.
Keep `/var/log/nginx/mixledger.*.log` readable by `www-data` and `adm` only, and rotate access logs after 14 days.

## 6. First run

Open `https://YOUR_DOMAIN`, sign in with password and TOTP, and follow the setup wizard: connect Dropbox, pick a folder,
create the first client link, set the privacy contact.

## 7. Backups (optional but recommended)

Backups are encrypted on the server and streamed over SSH to a second machine that can only create new files.

1. On the backup host, create a user and add the sender's public key with a forced command:
   `command="/path/to/deploy/backup-host/receive.sh",restrict ssh-ed25519 AAAA…`.
2. Run `deploy/backup-host/prune.py` daily from cron there (keeps 14 daily and 8 weekly copies).
3. On the server, write `/etc/mixledger/backup.env` with `MIXLEDGER_BACKUP_KEY`, `MIXLEDGER_BACKUP_TARGET` (and optionally
   `MIXLEDGER_BACKUP_PORT`), and install `backup_ssh_key` and `backup_known_hosts` next to it.
4. `sudo mixledger-backup run`, then `sudo mixledger-backup show-key` and **store the key somewhere other than the server**.

See [OPERATIONS.md](OPERATIONS.md) for the restore drill.

## Updating

```bash
git pull && sh deploy/deploy.sh
```

Database migrations run automatically at start-up and are append-only.
