# Changelog

All notable changes, newest first. The project follows the phases it was built in; versions will be tagged once the
repository is released.

## Unreleased

### License
- The project is now released under the Apache License 2.0.

### Android app 1.0.1
- Fix the launcher icon: the bars were dark ink on a dark tile on some launchers and vanished. The icon now uses a fixed dark
  tile with light bars, drawn larger.

### Android app 1.0.0
- First release. Unit tests (networking, offline queue, links, alerts, player), UI tests that drive the real app through the
  demo (run in CI on an emulator and by hand on Android 9 and 14), and a release build checked for R8 shrinking.
- Kotlin and Compose app in `android/` with the web's warm-paper design, a dark twin, and Liquid Glass on Android 13+
  (flat fallback on Android 8 to 12), plus dedicated Liquid Glass settings.
- Server address entered at first launch, studio sign-in (password and authenticator or recovery code), encrypted session
  storage (Android Keystore), per-scope cookie jars, and a demo mode that needs no server.
- Studio screens: dashboard, projects, songs (versions, checklist, notes, files), alerts, journal, search.
- Audio player: waveform with timestamped comments, A/B compare of two versions or a version and a reference track
  (played in step, optional loudness match), reference tracks, background playback with lock-screen controls and a
  mini player. Played audio is cached on the device, so a mix you already heard plays again offline.
- Client mode: paste a private project link (`/p/...`), say your name, then listen, compare with references, comment at the
  exact second, approve or request changes, delete your own comments, or erase your data. A renewed session is
  fetched silently while the link is valid; a turned-off link ends cleanly.
- Delivery mode: paste a delivery link (`/d/...`) to see the final files and download them through the system download
  manager (saved in Downloads/MixLedger with the real file name). Links you opened are remembered in "Your links".
- The demo can preview both pages (More > See what your clients see), consistent with the demo studio.
- Settings (More > Settings): background alerts (WorkManager polling, no Google services; first check announces nothing),
  offline storage size and limit, privacy contact, the checklist every new song starts with, "open by default" shortcut.
  Visitor data can be exported (shared as JSON) next to Erase.
- Offline: the last answer of every list is kept on the device and shown with an "Offline" note when the server cannot be
  reached; comments written offline show as "waiting to send", survive a restart and are sent, in order, as soon as the
  connection returns. All of it is wiped on sign-out, "delete my data" or when a link ends.
- Verified App Links: `https://YOUR_DOMAIN/p/...` and `/d/...` open in the app. A link already on the device opens as it
  was (same visitor and name) instead of starting a new session. Pasting a link still works everywhere.
- Wide screens keep page content in a centered column.

### Backend
- `GET /.well-known/assetlinks.json`, published only when `MIXLEDGER_ANDROID_CERT_SHA256` is set (404 otherwise), so the
  Android app can be verified for the domain.

### Redesign: editorial-light design system
- New design system (Inter, Instrument Serif, JetBrains Mono, all self-hosted) and responsive shell: sidebar on desktop,
  floating tab bar on phones; installable web app with manifest and icons.
- Client side rebuilt: welcome, "Hi {name}" home, waiting card, song page with player card, decision panel.
- Studio screens: dashboard centered on **Needs you**, projects and archive, serif titles with progress bars.
- **Session journal** and **global search** (<kbd>Ctrl</kbd>/<kbd>⌘</kbd> + <kbd>K</kbd>).
- **Final delivery**: one private link per client with the approved mixes and chosen Dropbox files, temporary download
  links, expiry, revocation, download counts.
- **First-setup wizard** (Dropbox, folder, first client link, privacy contact).

### Security
- Delivery tokens redacted from nginx logs and rate-limited like client links (landing page excluded from the limit).
- `Cache-Control: no-store` on private pages; `Cross-Origin-Resource-Policy: same-origin`.
- Token redaction keyed on the decoded path, so encoded variants are covered.
- Anonymous route sweep and nginx configuration tests.
- Public base URL read from the environment file; neutral default.

## Phase 5: retention, backups, monitoring
- Archiving, 12-month client-data purge with warnings and a "keep" option.
- AES-256-GCM encrypted off-site backups to a write-only receiver, with a restore drill.
- System health (backup freshness, disk, Dropbox, sync) with in-app alerts. Privacy notice and GDPR register draft.

## Phase 4: versions and comparison
- Version history, A/B comparison with loudness matching, reference tracks, manual attach.

## Phase 3: client links
- Private client links, player, timestamped comments, approvals and change requests.

## Phase 2: songs
- Songs, statuses, checklists, notes, dashboard, notifications.

## Phase 1: Dropbox
- OAuth, folder watching, webhook, change detection.

## Phase 0: foundation
- Admin authentication (Argon2id, TOTP, recovery codes), sessions, deployment on systemd and nginx.
