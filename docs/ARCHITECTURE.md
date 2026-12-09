# Architecture

MixLedger is one Python process (FastAPI under uvicorn) in front of one SQLite file, behind nginx. Audio never lives on
the server: it stays in the engineer's Dropbox and is read from there on demand.

```mermaid
flowchart TB
    subgraph edge["Edge (nginx)"]
      TLS["TLS 1.3 + HSTS"]
      RL["Rate limits: login, token URLs, general"]
      RED["Token redaction in access log"]
    end
    subgraph app["FastAPI application (systemd-sandboxed)"]
      AUTH["auth.py<br/>sessions, TOTP, lockout"]
      ADM["routes/*: studio API"]
      CLI["routes/client.py<br/>private-link API"]
      DEL["routes/delivery.py<br/>delivery links"]
      SYNC["sync.py<br/>change detection"]
      VER["versions.py<br/>versions, peaks, LUFS"]
      RET["retention.py"]
      STATIC["static/<br/>HTML, CSS, JS"]
    end
    DB[("SQLite (WAL)")]
    DBX[("Dropbox API")]
    FF["ffmpeg"]
    BK["backup.py → backup host"]
    edge --> app
    ADM & CLI & DEL --> DB
    SYNC <--> DBX
    VER --> FF
    VER <--> DBX
    BK --> DB
```

## Components

| Module | Responsibility |
|---|---|
| `main.py` | App factory, security headers (CSP, CORP, `no-store`), static pages, background loops |
| `auth.py`, `routes/auth.py` | Argon2id passwords, TOTP, recovery codes, server sessions, CSRF, login rate limit |
| `dropbox.py`, `routes/dropbox.py` | OAuth with PKCE and a one-time state, token storage (encrypted), webhook signature check, folder browsing |
| `sync.py` | Cursor-based Dropbox listing, baseline on first sync, change events, ignores noise files |
| `songs.py`, `routes/songs.py` | Song detection from file names, statuses, checklist, notes |
| `versions.py`, `routes/admin_media.py` | Version history, ffmpeg decode, waveform peaks, integrated loudness, reference tracks |
| `routes/client.py`, `client.py` | Client links (hashed tokens), visitors, comments, approvals, streaming URLs |
| `routes/delivery.py` | Final delivery: one link per client, approved mixes + chosen files, download counting |
| `routes/journal.py` | Merged timeline and global search |
| `retention.py` | Purges client data 12 months after archiving; deletes delivery rows too |
| `backup.py`, `health.py` | Encrypted off-site backups; health checks surfaced in Settings |
| `crypto.py` | AES-GCM helpers for secrets at rest |
| `db.py` | Schema as an append-only list of migrations (currently 7) |

## Data model

```mermaid
erDiagram
    project ||--o{ song : contains
    project ||--o{ file : tracks
    project ||--o{ client_link : "shared through"
    project ||--o{ delivery : "hands over through"
    song ||--o{ mix_version : has
    song ||--o{ checklist_item : has
    song ||--o{ reference_track : "compared with"
    mix_version ||--o{ comment : receives
    mix_version ||--o{ approval : receives
    client_link ||--o{ visitor : identifies
    visitor ||--o{ client_session : "signs in with"
    visitor ||--o{ comment : writes
    delivery ||--o{ delivery_item : lists
    admin ||--o{ session : owns
    admin ||--o{ recovery_code : holds
```

Other tables: `login_attempt`, `audit_log`, `dropbox_account`, `oauth_state`, `change_event`, `notification`, `app_setting`.

Conventions: raw SQL with parameters only, foreign keys on, WAL mode, timestamps in UTC ISO-8601, migrations are never edited
after release, only appended.

## Request flows

**Studio request.** Browser → nginx → FastAPI. The session cookie identifies the admin; every state-changing request needs
the CSRF header and a same-origin `Origin`. Responses under `/api/` are `no-store`.

**Client link.** `GET /p/<token>` hashes the token, looks it up (not revoked, not expired, project not archived), sets the
`__Host-` cookie, and redirects to `/c/`, so the secret leaves the address bar and the browser history. The client API
then authenticates with the cookie only.

**Playback.** The API returns a short-lived Dropbox temporary link; the browser plays it directly (`media-src` allows
`*.dropboxusercontent.com`). Peaks and loudness are computed once by ffmpeg and cached in SQLite.

**Delivery.** `GET /d/<token>` works like a client link with its own cookie. Downloads go through
`/api/delivery/items/{id}/download`, which re-checks the delivery on every request, counts the download and answers with a 302
to a temporary Dropbox link.

**Dropbox changes.** Dropbox calls the webhook (signature verified); the app lists changes since the stored cursor, records
change events, creates or updates songs and versions, and raises notifications. A timer also syncs periodically as a fallback.

## Front-end

No framework, no build step. `app.js` (studio), `client.js` (client), `delivery.js` (delivery), `player.js` (shared waveform
player) and `app.css` (design system) are served as-is. The CSP forbids inline styles and scripts, so the code builds DOM with
`textContent` and sets styles through the CSSOM. Views are hash-routed.
