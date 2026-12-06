# MixLedger

Personal workspace for an audio engineer: track client mixing projects shared through Dropbox,
song status and checklists, mix versions, and a private client player with timestamped feedback.

- `backend/`: FastAPI + SQLite. `backend/tests/` run with pytest.
- `deploy/`: systemd unit, nginx config, deploy script, admin CLI wrapper.
- Production: https://mixledger.example.com (app in `/opt/mixledger`, data in `/srv/mixledger`,
  secrets in `/etc/mixledger/mixledger.env`).

Deploy: `deploy/deploy.sh`. Admin CLI: `sudo mixledger-cli create-admin --username <name>`.
