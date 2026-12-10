<div align="center">

<img src="docs/assets/banner.svg" alt="MixLedger: private mix review for audio engineers" width="100%">

<br>

[![CI](https://github.com/LinuxKernel44/MixLedger/actions/workflows/ci.yml/badge.svg)](https://github.com/LinuxKernel44/MixLedger/actions/workflows/ci.yml)
![Python 3.14](https://img.shields.io/badge/python-3.14-3776AB?logo=python&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-009688?logo=fastapi&logoColor=white)
![SQLite](https://img.shields.io/badge/SQLite-WAL-0F80CC?logo=sqlite&logoColor=white)
![No build step](https://img.shields.io/badge/front--end-vanilla%20JS%2C%20no%20build-F7DF1E?logo=javascript&logoColor=black)
![Tests](https://img.shields.io/badge/tests-92%20passing-2E7D3A)
![Privacy](https://img.shields.io/badge/tracking-none-14130F)

**[Features](#what-it-does) · [How it works](#how-it-works) · [Screenshots](#screenshots) · [Security](#security-by-design) · [Quick start](#quick-start) · [Documentation](#documentation)**

</div>

<br>

MixLedger is a small, self-hosted web app for an audio engineer who mixes for clients. Mixes land in Dropbox as usual;
MixLedger notices them, keeps every version of every song, and gives each client a **private link** to listen, compare
against the previous version or a reference track, leave **timestamped comments**, and **approve or request changes**.
When the project is done, it hands over the final files through **one private delivery link per client**.

No accounts for clients, no tracking, no third-party scripts. One engineer, one server, full control of the data.

<p align="center">
  <img src="docs/assets/showcase.png" alt="The studio dashboard on a desktop browser and the client pages on two phones" width="100%">
</p>

## What it does

<table>
<tr>
<td width="33%" valign="top">

### The studio
*For the engineer*

- Watches Dropbox project folders and detects new and changed files
- Songs with statuses, checklists and notes
- Dashboard that answers one question: **what needs me today?**
- Automatic version history, with waveform and loudness (LUFS)
- Session **journal** and instant **search** (<kbd>Ctrl</kbd>/<kbd>⌘</kbd> + <kbd>K</kbd>)
- Notifications, system health, first-setup wizard

</td>
<td width="33%" valign="top">

### The client
*Private link, no sign-up*

- Listens in the browser, no download needed
- **A/B comparison** with loudness matching, so louder never sounds better
- Compares with the previous version or a reference track
- **Comments at the exact second** that matters
- **Approve** or **request changes**, per song
- Works on a phone; can delete their own data at any time

</td>
<td width="33%" valign="top">

### The handover
*When the work is done*

- **One private delivery link per client**
- Approved mixes plus any extra Dropbox files you choose
- Short-lived Dropbox download links, nothing copied to the server
- Expiry, revocation, download counts
- Client data purged automatically 12 months after archiving
- Encrypted nightly off-site backups

</td>
</tr>
</table>

## How it works

<p align="center">
  <img src="docs/assets/how-it-works.svg" alt="Dropbox, then MixLedger, then a private client link, then the final delivery" width="100%">
</p>

```mermaid
sequenceDiagram
    autonumber
    actor E as Engineer
    participant D as Dropbox
    participant M as MixLedger
    actor C as Client
    E->>D: Drops Night_Drive_v2.wav in the project folder
    D-->>M: Webhook: something changed
    M->>D: List changes, read audio for waveform and loudness
    M-->>E: "New version detected" (nothing is sent to the client yet)
    E->>M: Publishes the version, copies the private link
    E->>C: Sends https://…/p/<token>
    C->>M: Opens the link (token swapped for a cookie)
    C->>M: Listens, A/B compares, comments at 2:04
    M-->>E: Notification
    C->>M: Approves the mix
    E->>M: Creates the delivery link
    C->>M: Downloads the approved files (302 to a short-lived Dropbox link)
```

## Screenshots

All screenshots are generated from demo data (`ui-tests/mock-api.js`); nothing here is a real client.

<table>
<tr>
<td width="50%"><img src="docs/screenshots/studio-song.png" alt="Studio: a song with versions, player and comments"><br><sub><b>Studio.</b> A song: versions, waveform, A/B player, comments, checklist.</sub></td>
<td width="50%"><img src="docs/screenshots/client-song.png" alt="Client: listen, comment and decide"><br><sub><b>Client.</b> Listen, comment at a timestamp, decide.</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/studio-journal.png" alt="Studio: session journal"><br><sub><b>Journal.</b> Everything that happened, filterable.</sub></td>
<td width="50%"><img src="docs/screenshots/client-delivery.png" alt="Client: final delivery page"><br><sub><b>Delivery.</b> One private page per client for the final files.</sub></td>
</tr>
</table>

<details>
<summary><b>On a phone</b></summary>
<br>
<p align="center">
  <img src="docs/screenshots/phone-client-home.png" alt="Client home on a phone" width="260">
  &nbsp;
  <img src="docs/screenshots/phone-client-song.png" alt="Client song on a phone" width="260">
  &nbsp;
  <img src="docs/screenshots/phone-studio.png" alt="Studio dashboard on a phone" width="260">
</p>
The studio becomes a bottom tab bar on small screens, and can be installed to the home screen (web app manifest and icons included).
</details>

## Android app

A native app (Kotlin and Jetpack Compose) in [`android/`](android/) covers the whole product: the studio, the client page
and the final delivery. The server address is entered at first launch, so it works with any MixLedger instance, and a
demo mode needs no server. Highlights: waveform player with timestamped comments and A/B compare, background playback
with lock-screen controls, audio and lists kept for offline use, comments written offline sent when the connection
returns, alerts without Google services, private links that open in the app, and refracting
[Liquid Glass](https://github.com/Kyant0/AndroidLiquidGlass) on Android 13+ (a flat twin of the same design below that). It has one theme, **Fern**: a light interface over a fern wallpaper generated by a script, with leaf-green actions and the brick-red dot kept for what needs attention.
Session data is stored encrypted with the Android Keystore. Download the APK from the [latest Android release](https://github.com/LinuxKernel44/MixLedger/releases/tag/v1.3.1-android); build, signing and App Link setup are in [android/README.md](android/README.md).

<p align="center">
  <img src="docs/screenshots/android-dashboard.png" alt="Studio dashboard in the Android app" width="170">
  <img src="docs/screenshots/android-project.png" alt="A project in the Android app" width="170">
  <img src="docs/screenshots/android-player.png" alt="The player with A/B compare and comments" width="170">
  <img src="docs/screenshots/android-client.png" alt="The client page" width="170">
  <img src="docs/screenshots/android-glass.png" alt="Liquid Glass settings" width="170">
</p>
<p align="center"><sub>Demo data, on an Android 16 emulator with software rendering (real devices are smoother).</sub></p>

## Built with

<table align="center">
<tr>
<td align="center" width="110"><img src="docs/assets/icons/python.svg" width="56" alt="Python"><br><sub>Python 3.14</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/fastapi.svg" width="56" alt="FastAPI"><br><sub>FastAPI</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/sqlite.svg" width="56" alt="SQLite"><br><sub>SQLite</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/javascript.svg" width="56" alt="JavaScript"><br><sub>JavaScript</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/html5.svg" width="56" alt="HTML5"><br><sub>HTML5</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/css3.svg" width="56" alt="CSS3"><br><sub>CSS3</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/nginx.svg" width="56" alt="nginx"><br><sub>nginx</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/dropbox.svg" width="56" alt="Dropbox"><br><sub>Dropbox API</sub></td>
<td align="center" width="110"><img src="docs/assets/icons/shell.svg" width="56" alt="Shell"><br><sub>Shell</sub></td>
</tr>
</table>

<p align="center"><sub>Icons are redrawn by hand for this project (<a href="docs/assets/icons">docs/assets/icons</a>). Trademarks belong to their owners.</sub></p>

<p align="center">
  <img src="docs/assets/languages.svg" alt="Lines of code by language" width="100%">
</p>

Also: `ffmpeg` for waveforms and loudness, `argon2-cffi` + `pyotp` for sign-in, `cryptography` for secrets and backups,
`systemd` for sandboxing and timers, Let's Encrypt for TLS. The front-end has **no framework and no build step**:
plain scripts, one CSS file, self-hosted fonts (Inter, Instrument Serif, JetBrains Mono).

## Security by design

| Layer | What is in place |
|---|---|
| **Sign-in** | Argon2id password + TOTP two-factor + one-time recovery codes; server-side sessions; login lockout per IP and per username |
| **Client links** | 256-bit random tokens, looked up by **hash** (and kept encrypted so you can copy the link again); expiring, revocable; swapped for an `HttpOnly` cookie on first visit so the secret leaves the URL |
| **Delivery links** | Same model, live checks on every request; files served through short-lived Dropbox links |
| **Browser** | Strict CSP (no inline script or style, no `innerHTML`), CSRF header and `Origin` checks, `frame-ancestors 'none'`, `Cross-Origin-Resource-Policy`, `no-store` on private pages |
| **Edge** | TLS 1.3, HSTS, nginx rate limits on login and token URLs, **tokens redacted from access logs** |
| **Server** | systemd sandboxing (read-only file system, empty capability set), secrets encrypted at rest, minimal write access |
| **Data** | 12-month retention after archiving, self-service "Delete my data" for clients, encrypted off-site backups with a write-only upload key |
| **Process** | Route-by-route anonymous-access regression test, `bandit` and `pip-audit` in CI |

Details and threat model: [docs/SECURITY-MODEL.md](docs/SECURITY-MODEL.md). To report a vulnerability, see [SECURITY.md](SECURITY.md).

## Architecture

```mermaid
flowchart LR
    subgraph Browsers
      EB["Engineer<br/>studio UI"]
      CB["Client<br/>private link"]
    end
    EB & CB -->|HTTPS| NG["nginx<br/>TLS · rate limits · log redaction"]
    NG -->|127.0.0.1| API["FastAPI app<br/>uvicorn · systemd sandbox"]
    API --> DB[("SQLite<br/>WAL")]
    API <-->|"OAuth · webhook · temporary links"| DBX[("Dropbox")]
    API -->|"waveform · LUFS"| FF["ffmpeg"]
    CB -.->|"audio / downloads"| DBX
    API -->|"nightly, AES-256-GCM"| BK[("Backup host<br/>write-only")]
```

More in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Quick start

Requirements: Python 3.14, `ffmpeg`, a Dropbox app (for the Dropbox features). Node 20+ only for the browser tests.

```bash
git clone https://github.com/LinuxKernel44/MixLedger.git && cd MixLedger
make install                                     # .venv + backend and dev dependencies

export MIXLEDGER_MASTER_KEY=$(.venv/bin/python -c "import base64,os;print(base64.urlsafe_b64encode(os.urandom(32)).decode())")
export MIXLEDGER_DATA_DIR=$PWD/.data MIXLEDGER_BASE_URL=http://localhost:8000 MIXLEDGER_COOKIE_SECURE=false

cd backend
../.venv/bin/python -m app.cli create-admin --username you    # prints a QR code for your authenticator app
../.venv/bin/uvicorn app.main:create_app --factory --reload   # http://localhost:8000
```

Configuration is documented in [`.env.example`](.env.example). Production setup (VPS, nginx, TLS, systemd, Dropbox app, backups)
is in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

## Testing

```bash
make test          # 92 backend tests (auth, Dropbox sync, versions, client flow, retention, backups, security)
make lint          # ruff
make audit         # bandit + pip-audit
make ui-install && make ui     # jsdom smoke test and real-browser layout checks (phone, tablet, desktop)
make android-test              # Android unit tests (networking, offline queue, links, player logic)
make android-ui-test           # Android UI tests on a device or emulator (drive the real app through the demo)
```

The Android UI tests run in CI on an emulator and were also run by hand on Android 9 and 14, which covers the flat
fallback and the glass path.

CI runs all of it on every push ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)).

## Repository layout

```text
MixLedger/
├── backend/
│   ├── app/                 FastAPI application
│   │   ├── routes/          HTTP routes (admin, client, delivery, journal, Dropbox…)
│   │   ├── static/          HTML, CSS, JS (no build step), fonts, icons
│   │   ├── db.py            schema + append-only migrations
│   │   ├── sync.py          Dropbox change detection
│   │   ├── versions.py      versions, waveform, loudness
│   │   ├── retention.py     12-month purge
│   │   └── backup.py        encrypted off-site backups
│   └── tests/               pytest suite
├── android/                 Android app (Kotlin, Compose, Liquid Glass), unit and UI tests
├── ui-tests/                jsdom smoke test, Playwright layout checks, demo data
├── deploy/                  systemd units, nginx config, deploy script, backup receiver
├── docs/                    architecture, API, security model, operations, GDPR register
├── scripts/                 README graphics generators
└── .github/                 CI, Dependabot, issue and PR templates
```

## Documentation

| | |
|---|---|
| [Architecture](docs/ARCHITECTURE.md) | Components, data model, request flows |
| [Security model](docs/SECURITY-MODEL.md) | Threats, controls, accepted limitations |
| [API reference](docs/API.md) | Every HTTP endpoint, grouped by audience |
| [Development](docs/DEVELOPMENT.md) | Local setup, tests, conventions |
| [Deployment](docs/DEPLOYMENT.md) | From a blank VPS to a running instance |
| [Operations](docs/OPERATIONS.md) | Backups, restore drill, retention, monitoring |
| [GDPR register](docs/GDPR-register.md) | Record of processing activities (working draft) |
| [Android app](android/README.md) | Build, signing, App Links, glass fallback |
| [Changelog](CHANGELOG.md) | What changed, phase by phase |

## Status

MixLedger runs in production for one engineer. It is built for a single admin and a small circle of clients, not as a multi-tenant service.

## License

Copyright © 2026 the MixLedger authors. Licensed under the [Apache License 2.0](LICENSE).

The Android app uses [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant, also Apache-2.0.
