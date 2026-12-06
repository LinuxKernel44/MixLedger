# Record of processing activities (GDPR Art. 30) — MixLedger

*Working draft prepared from how the system actually behaves. Have it reviewed; it is not legal advice.*
*Last verified against the running system: 2026-12-06.*

| Item | Content |
|---|---|
| Controller | the engineer (individual, non-commercial activity for friends; contact: set in MixLedger Settings) |
| Processing | Collecting mix feedback from invited clients through private links |
| Purpose | Let clients listen to mixes and comment/approve; let the engineer track projects |
| Legal basis | Legitimate interest (Art. 6(1)(f)): managing a project with the people who were invited. Consent is not used. |
| Data subjects | Clients invited by the engineer (friends, artists) |
| Data | Display name typed by the client; comments with timestamps; approvals/change requests; IP address and browser type (server logs); one strictly necessary session cookie |
| Source | The data subject (typed in) and their browser |
| Recipients | The engineer only. Processors: OVH (hosting, Canada); Dropbox (audio storage and streaming, USA) |
| Transfers outside the EU | OVH server in Quebec, Canada (EU adequacy decision for commercial organizations). Dropbox (USA): verify Dropbox's current transfer mechanism (e.g. EU-US Data Privacy Framework) before relying on this line. |
| Retention | Client data: 12 months after the engineer archives the project, then deleted automatically (30-day warning to the engineer, then at least 7 days of notice; "keep" option for exceptions). Sessions: 30 days max. Server logs: 14 days. Audit log: 12 months. Backups: up to about 2 months (14 daily + 8 weekly copies). |
| Security measures | HTTPS only (TLS 1.3, HSTS); admin password hashed with Argon2id plus TOTP 2FA; 256-bit private link tokens stored hashed, links revocable and expiring; strict Content-Security-Policy; secrets encrypted at rest; rate limiting and lockout; systemd sandboxing; encrypted off-site backups with a write-only key; access tokens redacted from logs; clients can delete their own data at any time |
| Rights handling | Self-service "Delete my data" for clients; admin can export or erase any visitor; privacy page with contact |
| Breach procedure | If personal data is exposed: assess risk; notify the CNIL within 72 hours if there is a risk to people; inform those affected if the risk is high. |
| DPIA | Not required in the engineer's assessment (small scale, low-risk data, no sensitive categories). Revisit if the audience grows. |

## Open points for the controller
1. Confirm the household/personal-activity exemption does **not** apply (clients are third parties, so the GDPR applies in practice) — this register assumes it applies.
2. Confirm the Dropbox transfer mechanism and that Dropbox's terms are acceptable.
3. Set the privacy contact in Settings so clients know who to write to.
4. Check whether any client is a minor; if so, adjust.
