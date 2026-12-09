# deploy/

| File | Installed as |
|---|---|
| `deploy.sh` | Run from a checkout: rsyncs the app to `/opt/mixledger`, installs the files below, restarts the service |
| `mixledger.service` | `/etc/systemd/system/mixledger.service`: sandboxed uvicorn on `127.0.0.1:15630` |
| `mixledger-backup.service`, `.timer` | Nightly encrypted backup (03:30 ± 10 min) |
| `mixledger-cli`, `mixledger-backup` | `/usr/local/bin/…` wrappers that load the env files and run as the service user |
| `nginx-mixledger-http-context.conf` | `/etc/nginx/conf.d/zz-mixledger.conf`: rate-limit zones and the token-redacting log format |
| `nginx-mixledger-http.conf` | Port 80 site, used only to issue the certificate |
| `nginx-mixledger-https.conf` | Port 443 site |
| `mixledger-proxy.conf` | `/etc/nginx/snippets/mixledger-proxy.conf`: shared proxy settings |
| `backup-host/receive.sh`, `prune.py` | Run on the **backup** machine: write-only receiver (SSH forced command) and retention pruning |

The nginx files use the placeholder domain `mixledger.example.com`. Step-by-step instructions: [../docs/DEPLOYMENT.md](../docs/DEPLOYMENT.md).
