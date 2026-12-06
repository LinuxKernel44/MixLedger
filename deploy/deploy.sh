#!/bin/sh
# Syncs the app to /opt/mixledger and restarts the service. Run as a sudo-capable user.
set -eu
SRC="$(cd "$(dirname "$0")/.." && pwd)"
sudo rsync -a --delete --exclude tests --exclude __pycache__ "$SRC/backend/" /opt/mixledger/backend/
if [ -d "$SRC/frontend/dist" ]; then
  sudo install -d /opt/mixledger/frontend
  sudo rsync -a --delete "$SRC/frontend/dist/" /opt/mixledger/frontend/dist/
fi
sudo chown -R root:root /opt/mixledger/backend /opt/mixledger/frontend 2>/dev/null || true
sudo /opt/mixledger/venv/bin/pip install -q -r /opt/mixledger/backend/requirements.txt
sudo install -m 755 "$SRC/deploy/mixledger-cli" /usr/local/bin/mixledger-cli
sudo install -m 755 "$SRC/deploy/mixledger-backup" /usr/local/bin/mixledger-backup
sudo install -m 644 "$SRC/deploy/mixledger.service" /etc/systemd/system/mixledger.service
sudo install -m 644 "$SRC/deploy/mixledger-backup.service" /etc/systemd/system/mixledger-backup.service
sudo install -m 644 "$SRC/deploy/mixledger-backup.timer" /etc/systemd/system/mixledger-backup.timer
sudo systemctl daemon-reload
sudo systemctl enable --now mixledger-backup.timer >/dev/null 2>&1 || true
sudo systemctl restart mixledger
sleep 2
curl -fsS http://127.0.0.1:15630/api/health; echo
