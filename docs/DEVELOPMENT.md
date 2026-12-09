# Development

## Setup

```bash
make install                 # creates .venv, installs backend/requirements-dev.txt
make ui-install              # optional: jsdom + Playwright (Node 20+)
```

Run the app locally (see `.env.example` for every variable):

```bash
export MIXLEDGER_MASTER_KEY=$(.venv/bin/python -c "import base64,os;print(base64.urlsafe_b64encode(os.urandom(32)).decode())")
export MIXLEDGER_DATA_DIR=$PWD/.data MIXLEDGER_BASE_URL=http://localhost:8000 MIXLEDGER_COOKIE_SECURE=false
cd backend
../.venv/bin/python -m app.cli create-admin --username you
../.venv/bin/uvicorn app.main:create_app --factory --reload
```

Without Dropbox credentials the app runs, but the Dropbox-backed features (projects, playback) have nothing to read. To
develop the UI alone, use the mock API: `make ui` serves the static front-end against scripted responses
(`ui-tests/mock-api.js`).

## Tests

| Command | What it covers |
|---|---|
| `make test` | pytest: auth, Dropbox sync (fake Dropbox), versions, client flow, delivery, retention, backups, security headers |
| `make lint` | ruff (`ruff.toml`) |
| `make audit` | bandit (medium+ findings) and pip-audit |
| `make ui` | jsdom smoke test of the real page scripts, then Playwright layout checks at phone, tablet and desktop widths |
| `make screenshots` | regenerates the README screenshots and graphics from demo data |

`backend/tests/test_security.py` walks every registered route as an anonymous visitor and fails if any admin route answers
without authentication, so **a new route is covered automatically**. It also pins the nginx behavior (token redaction, rate
limits) by reading the config files in `deploy/`.

## Conventions

- **American English** in the UI, code comments and docs.
- **Backend:** type hints, raw parameterized SQL (never string-built), no new dependency without a reason. Add a migration
  at the end of the list in `db.py`; never edit an existing one.
- **Front-end:** no inline `style` attributes, no `innerHTML`, no inline scripts: the CSP blocks them. Build DOM with
  `textContent`/`createElement` and put styles in `app.css`.
- **Secrets** never enter the repository or the logs. Tokens in URLs are redacted by nginx; do not log request URLs for
  `/p/` or `/d/`.
- **Privacy:** if a change collects new personal data, update `privacy.html`, `docs/GDPR-register.md` and the retention
  purge in the same change.
- Commits: imperative mood, one logical change each.

## Debugging tips

- `sudo journalctl -u mixledger -f` in production; locally uvicorn prints to the terminal.
- The SQLite file is `$MIXLEDGER_DATA_DIR/mixledger.db`; open it read-only with `sqlite3 -readonly`.
- `GET /api/health` returns `{"status":"ok"}` and is safe to expose to uptime monitors.
