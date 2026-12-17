# HTTP API

All endpoints are under `/api/` and return JSON. The interactive OpenAPI pages are disabled in production on purpose.

**Authentication**

| Audience | Credential | State-changing requests |
|---|---|---|
| Studio (admin) | Session cookie from `POST /api/auth/login` | `X-CSRF-Token` header (value from `GET /api/auth/me`) and same-origin `Origin` |
| Client | `__Host-mixledger_client` cookie, set when `/p/<token>` is opened | Same CSRF scheme (value from `GET /api/client/me`) |
| Delivery | `__Host-mixledger_delivery` cookie, set when `/d/<token>` is opened | Read-only |
| None | `GET /api/health`, the Dropbox webhook (signature-verified), privacy contact | n/a |

Unauthenticated calls to a protected route answer `401`. This is enforced for every route by `backend/tests/test_security.py`.

## Pages

| Route | Purpose |
|---|---|
| `GET /` | Studio single-page app |
| `GET /p/{token}` | Open a client link: sets the cookie, redirects to `/c/` |
| `GET /c/` | Client single-page app |
| `GET /d/{token}` | Open a delivery link: sets the cookie, redirects to `/d/` |
| `GET /d/` | Delivery page |
| `GET /privacy` | Public privacy notice |

## Studio: session and settings

| Method and path | Purpose |
|---|---|
| `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me` | Sign in (password + TOTP or recovery code), sign out, current admin and CSRF token |
| `GET /api/health` | Liveness |
| `GET /api/settings/system` | Health of backups, Dropbox, sync, disk |
| `GET/PUT /api/settings/checklist-template` | Default checklist for new songs |
| `GET/PUT /api/settings/privacy` | Privacy contact shown to clients |
| `GET /api/notifications`, `POST /api/notifications/read` | In-app notifications |
| `GET /api/dashboard` | "Needs you", progress, waiting on clients |
| `GET /api/journal`, `GET /api/search` | Timeline (filter by kind, text) and global search |

## Studio: Dropbox

| Method and path | Purpose |
|---|---|
| `GET /api/dropbox/status` | Configured / connected / account |
| `POST /api/dropbox/connect`, `GET /api/dropbox/callback`, `POST /api/dropbox/disconnect` | OAuth flow |
| `GET /api/dropbox/folders`, `GET /api/dropbox/browse` | Choose a folder to watch |
| `GET/POST /api/dropbox/webhook` | Dropbox challenge and change notifications |

## Studio: projects, songs, versions

| Method and path | Purpose |
|---|---|
| `GET/POST /api/projects`, `GET/PATCH/DELETE /api/projects/{id}` | List, create, read, update, delete projects |
| `POST /api/projects/{id}/sync`, `.../archive`, `.../retention-hold` | Manual sync, archive, keep client data |
| `GET /api/projects/archived` | Archived projects and their purge dates |
| `GET /api/activity`, `POST /api/activity/seen` | File changes since last seen |
| `POST /api/projects/{id}/songs`, `GET/PATCH/DELETE /api/songs/{id}` | Songs |
| `POST /api/songs/{id}/checklist`, `PATCH/DELETE /api/checklist/{id}` | Checklist items |
| `GET /api/versions/song/{id}`, `.../compare` | Version list and A/B candidates |
| `POST /api/songs/{id}/versions`, `PATCH/DELETE /api/versions/{id}`, `POST .../publish` | Attach, edit, publish, delete a version |
| `GET /api/versions/{id}/stream`, `.../peaks` | Temporary playback URL and waveform peaks |
| `GET/POST /api/songs/{id}/references`, `DELETE /api/references/{id}`, `POST .../publish`, `GET .../stream` | Reference tracks |
| `POST /api/notifications/{id}/read` | Marks one notification as read (`POST /api/notifications/read` marks all) |
| `POST /api/comments`, `PATCH/DELETE /api/comments/{id}` | Engineer's comments and resolution. `POST` takes `parent_id` (answer a timed comment) or `approval_id` (answer a client's decision: shown to the client as an Engineer comment at 0:00); the versions list returns each approval's `id` and each comment's `approval_id` |

## Studio: clients and delivery

| Method and path | Purpose |
|---|---|
| `GET/POST /api/projects/{id}/links`, `GET/POST /api/links`, `PATCH /api/links/{id}`, `POST /api/links/{id}/revoke`, `POST /api/links/{id}/restore`, `DELETE /api/links/{id}` | Client links: list per project or across all projects, create one for several projects or all (`POST /api/links`), rename, move the expiry or the projects (the URL stays), turn off and back on, delete |
| `GET /api/projects/{id}/visitors`, `DELETE /api/visitors/{id}`, `GET /api/visitors/{id}/export` | Visitors: list, erase, export |
| `GET /api/projects/{id}/deliverables` | Approved mixes and Dropbox files that can go in a delivery |
| `GET/POST /api/projects/{id}/deliveries`, `POST /api/deliveries/{id}/revoke`, `DELETE /api/deliveries/{id}` | Delivery links |

## Client

| Method and path | Purpose |
|---|---|
| `GET /api/client/me`, `POST /api/client/identify` | Session info, set display name |
| `GET /api/client/songs`, `GET /api/client/songs/{id}` | Songs and published versions |
| `GET /api/client/versions/{id}/stream`, `.../peaks`, `GET /api/client/references/{id}/stream` | Playback |
| `GET/POST /api/client/versions/{id}/comments`, `DELETE /api/client/comments/{id}` | Timestamped comments |
| `POST /api/client/songs/{id}/approve`, `.../request-changes` | Decision |
| `GET /api/client/privacy-contact`, `POST /api/client/forget` | Privacy contact; delete my data |

## Delivery

| Method and path | Purpose |
|---|---|
| `GET /api/delivery` | Delivery summary and items |
| `GET /api/delivery/items/{id}/download` | Counts the download, then 302 to a temporary Dropbox link |
