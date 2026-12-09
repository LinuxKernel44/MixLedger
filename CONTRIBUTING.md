# Contributing

MixLedger is a personal project, but changes are welcome. Keep them small and focused.

## Before you start

```bash
make install        # backend + dev dependencies
make ui-install     # optional: browser tests
make check          # ruff, pytest, bandit, pip-audit: this is what CI runs on the backend
make ui             # jsdom smoke test and layout checks
```

See [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) for setup and conventions.

## Ground rules

1. **Tests with every behavior change.** New routes are swept for anonymous access automatically; add a test for what the route does.
2. **No inline scripts or styles, no `innerHTML`.** The Content-Security-Policy forbids them; see the conventions in the development guide.
3. **Never commit secrets, real client names, or real data.** Use demo data such as "Night Drive EP" and "Nora".
4. **Database changes are new migrations** appended in `backend/app/db.py`. Do not edit an existing migration.
5. **Privacy changes travel together:** new personal data means updating `privacy.html`, `docs/GDPR-register.md` and `retention.py`.
6. **American English** everywhere in the UI and docs.

## Pull requests

- One logical change per PR, with a description of the why.
- CI must be green.
- UI changes: attach screenshots (`make screenshots` regenerates the README ones).
- Security issues: do **not** open a PR or issue; follow [SECURITY.md](SECURITY.md).
