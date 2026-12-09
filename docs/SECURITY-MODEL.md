# Security model

MixLedger has one administrator (the engineer) and clients who hold a private link. It handles low-sensitivity personal data
(a first name, comments, approvals) and the engineer's unreleased audio. The model below describes what is defended and how.
To report a problem, see [../SECURITY.md](../SECURITY.md).

## Actors and trust

| Actor | Trusted with | Authenticates with |
|---|---|---|
| Engineer (admin) | Everything | Password (Argon2id) + TOTP, server-side session |
| Client | One project's published versions, their own comments and decisions | Possession of a 256-bit link token, then a cookie |
| Delivery recipient | The files in one delivery | Possession of a delivery token, then a cookie |
| Anonymous internet | Nothing beyond static pages and `/api/health` | none |
| Dropbox | The audio and a refresh token | OAuth; token encrypted at rest |

## Controls by threat

| Threat | Controls |
|---|---|
| **Password guessing** | Argon2id, 12-character minimum, TOTP second factor, lockout per IP (10 / 15 min) and per username (5 / 15 min) stored in the database, plus an nginx rate limit on the login endpoint |
| **Stolen session** | `HttpOnly`, `Secure`, `SameSite=Lax` cookies, server-side revocation, 12-hour lifetime, CSRF header and `Origin` check on every state-changing request |
| **Link guessing** | 256-bit tokens (unguessable), constant lookup by hash, nginx rate limit on `/p/<token>` and `/d/<token>`, generic 404 for unknown, revoked or expired links |
| **Link leakage** | Token is swapped for a `__Host-` cookie and redirected away at first use; redacted from nginx access logs (including percent-encoded and doubled-slash variants); `Referrer-Policy: no-referrer`; links expire and can be revoked |
| **XSS** | CSP `default-src 'self'` with no inline script or style; no `innerHTML` anywhere in the front-end; all user text rendered with `textContent` |
| **Clickjacking / cross-origin reads** | `frame-ancestors 'none'`, `Cross-Origin-Resource-Policy: same-origin`, `base-uri 'none'`, `form-action 'self'` |
| **Cached private pages** | `Cache-Control: no-store` on `/api/`, `/p/`, `/d/` |
| **SSRF / path traversal** | The server fetches only Dropbox endpoints it builds itself; static files are resolved under the static root; ffmpeg runs with a protocol whitelist (`https,tls,tcp,crypto`) |
| **Forged Dropbox webhook** | HMAC signature verification with the app secret |
| **OAuth forgery** | One-time `state` (stored hashed, valid 15 minutes) and PKCE with S256 |
| **Server compromise of the app user** | systemd sandbox (`ProtectSystem=strict`, `NoNewPrivileges`, empty capability set, write access only to the data directory), memory cap |
| **Database theft** | Dropbox tokens and link tokens encrypted with a master key kept outside the data directory; password and token hashes only |
| **Backup theft or ransomware** | Backups are AES-256-GCM encrypted with a separate key; the upload SSH key can only create new files on the backup host, never read, list, overwrite or delete |
| **Data hoarding** | Client data purged 12 months after archiving; self-service deletion for clients |
| **Regression of any of the above** | `test_security.py` sweeps every route anonymously, asserts headers, static traversal, and the nginx redaction and rate-limit config |

## Accepted limitations

- **Admin lockout by a third party.** Failed logins lock a username for a window, so someone who knows the username can
  temporarily block the admin from signing in. The per-IP limit and the short window bound the impact.
- **nginx error log is not redacted.** Error lines that quote the request line (upstream errors, buffering warnings)
  contain the token. The file is readable only by `www-data` and the `adm` group.
- **A link is a bearer secret.** Anyone who receives the link can use it until it expires or is revoked.
- **Dropbox temporary links** are valid for a few hours and are usable by whoever holds them.
- **Single admin, single instance.** There is no role model and no horizontal scaling.

## Auditing

`bandit` (medium and above) and `pip-audit` run in CI. The last manual review covered authentication, authorization on all
routes, DOM sinks, webhook and OAuth handling, log hygiene and dependency vulnerabilities.
