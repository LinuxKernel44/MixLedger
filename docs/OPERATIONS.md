# MixLedger operations

## Where things live
| What | Where |
|---|---|
| Code | `/opt/mixledger` (root-owned), deploy with `deploy/deploy.sh` |
| Data | `/srv/mixledger/mixledger.db` (SQLite, mode 600) |
| App secrets | `/etc/mixledger/mixledger.env` (master key, Dropbox app key/secret) |
| Backup secrets | `/etc/mixledger/backup.env` (encryption key), `backup_ssh_key`, `backup_known_hosts` (root only) |
| Services | `mixledger.service` (127.0.0.1:15630 behind nginx), `mixledger-backup.timer` (03:30 nightly) |

## Common tasks
- Create admin / reset 2FA: `sudo mixledger-cli create-admin|reset-totp`
- Backup now / status: `sudo mixledger-backup run|status`
- Restore drill: copy a `.mlb` file from `backup-host:~/mixledger-backups/`, then `sudo mixledger-backup verify FILE --extract /tmp/restore-test`
- Real restore: stop the service, put the extracted `mixledger.db` in `/srv/mixledger/` (owner `mixledger`, mode 600), restore `mixledger.env` if the old one is lost, start the service.
- The backup encryption key (`sudo mixledger-backup show-key`) must ALSO be stored off this server.
- Rotate the Dropbox app secret: change it in `mixledger.env`, restart, reconnect Dropbox in the UI.

## Data retention
Archived projects lose client data (names, comments, approvals, links) 12 months after archiving, with a notification 30 days before and at least 7 days of notice. "Keep client data" exempts a project. Audit log entries are deleted after 12 months.

## Monitoring
Settings, System health shows backup freshness (alert after 36 h), disk space, Dropbox link and sync freshness. Failures also raise an in-app notification.
