// Scripted API responses shared by the browser tests and the README screenshots (all demo data).

const v = (id, no, x = {}) => ({ id, version_no: no, file: `Night Drive_v${no}.wav`, published_at: "2026-12-06T10:00:00Z", duration: 218, label: "", note: "", lufs: -9.8, size: 5e7, available: true, published: true, waveform: "ready", source: "auto", comments: [], approvals: [], ...x });
const peaks = Array.from({ length: 300 }, (_, i) => 0.2 + 0.7 * Math.abs(Math.sin(i / 7) * Math.cos(i / 19)));
const api = {
  "GET /api/client/me": { project: "Night Drive EP", name: "Nora", csrf: "c" },
  "GET /api/client/songs": [{ id: 1, name: "Long_Song_Name_Final_Master_Version_For_Layout_Testing", status: "Changes requested, in progress", state: "revision", version_no: 2, version_label: "Brighter vocal", sent_at: "2026-12-06T10:00:00Z" }, { id: 2, name: "Paper Moons", status: "Ready for your review", state: "in_review", version_no: 1, version_label: "", sent_at: "2026-12-04T10:00:00Z" }, { id: 3, name: "Glass Hour", status: "Approved", state: "approved", version_no: 3, version_label: "", sent_at: "2026-12-01T10:00:00Z" }],
  "GET /api/client/songs/1": { id: 1, name: "Night Drive", status: "Ready for your review", state: "in_review", latest_version_id: 12, versions: [v(11, 1), v(12, 2, { label: "Brighter vocal", note: "Lifted the vocal and shortened the reverb tail." })], references: [{ id: 5, label: "Hit single", lufs: -8.2 }] },
  "GET /api/client/versions/12/stream": { url: "about:blank", lufs: -9.8 }, "GET /api/client/versions/12/peaks": { ready: true, duration: 218, peaks },
  "GET /api/client/versions/11/stream": { url: "about:blank", lufs: -11 }, "GET /api/client/versions/11/peaks": { ready: true, duration: 218, peaks },
  "GET /api/client/references/5/stream": { url: "about:blank", lufs: -8.2 },
  "GET /api/client/versions/12/comments": [{ id: 1, author: "Nora", engineer: false, mine: true, parent_id: null, at: 48, body: "The pad swallows the vocal here. Can it sit lower?", resolved: false }, { id: 2, author: "Engineer", engineer: true, mine: false, parent_id: 1, at: 48, body: "Lowered by 2 dB in the next version.", resolved: false }],
  "GET /api/auth/me": { username: "david", csrf: "x" }, "GET /api/notifications": { unread: 3, items: [] },
  "GET /api/dashboard": { unread_notifications: 3, changes: [{ project_id: 1, project: "Night Drive EP", added: 2, modified: 1, deleted: 0, latest: "2026-12-07T09:00:00Z" }],
    next_up: [{ id: 1, name: "Long_Song_Name_Final_Master_Version_For_Layout_Testing", project: "Live Sessions", status: "to_mix", status_changed_at: "2026-12-06T10:00:00Z" }], awaiting_client: [{ id: 2, name: "Another_Very_Long_Song_Name_Without_Any_Spaces", project: "Night Drive EP", status: "in_review", status_changed_at: "2026-12-04T10:00:00Z" }],
    progress: [{ id: 1, name: "Night Drive EP", songs: 5, approved: 1, in_review: 1, revision: 1, mixing: 2, to_mix: 0 }] },
  "GET /api/journal": [
    { kind: "comment", at: "2026-12-07T14:42:00Z", who: "Nora", text: "commented on Long_Song_Name_Final_Master_Version_For_Layout_Testing at 2:04", detail: "The pad swallows the vocal here. Can it sit lower?", song: "x", song_id: 1, project: "Live_Sessions_Complete_Without_Any_Spaces_In_The_Name", project_id: 1 },
    { kind: "decision", tone: "good", at: "2026-12-07T10:04:00Z", who: "Ilan", text: "approved Glass Hour v3", detail: "", song: "Glass Hour", song_id: 3, project: "Night Drive EP", project_id: 1 },
    { kind: "files", at: "2026-12-06T10:04:00Z", who: "Dropbox", text: "added 2 files in Night Drive EP", detail: "", song: null, song_id: null, project: "Night Drive EP", project_id: 1 }],
  "GET /api/search": [{ type: "Song", title: "Long_Song_Name_Final_Master_Version_For_Layout_Testing", sub: "Night Drive EP · to mix", href: "#/song/1" }],
  "GET /api/delivery": { project: "Night Drive EP", label: "Nora", message: "Thank you for trusting me with these songs.", expires_at: "2027-01-06T00:00:00Z", items: [{ id: 1, kind: "approved", title: "Long_Song_Name_Final_Master_Version_For_Layout_Testing (approved mix)", size: 52000000 }, { id: 2, kind: "extra", title: "Long_Song_Name_Stems_Pack_Final.zip", size: 1200000000 }] },
  "GET /api/projects/1/deliverables": { approved: [{ version_id: 12, song_id: 1, song: "Long_Song_Name_Final_Master_Version_For_Layout_Testing", version_no: 2, label: "Brighter vocal", file: "x.wav", size: 52000000 }], files: [{ id: 7, path: "/Clients/Acme/Live_Sessions_Complete_Without_Any_Spaces_In_The_Name/Stems/Long_Song_Name_Stems_Pack_Final.zip", size: 1200000000 }] },
  "GET /api/projects/1/deliveries": [{ id: 1, label: "Nora", message: "", status: "opened", created_at: "2026-12-06T10:00:00Z", expires_at: null, first_opened_at: "2026-12-06T11:00:00Z", last_opened_at: "2026-12-07T09:00:00Z", downloads: 2, items: [{ title: "a", size: 1 }], url: "https://x.test/d/abc" }],
  "GET /api/projects/1": { id: 1, name: "Live_Sessions_Complete_Without_Any_Spaces_In_The_Name", dropbox_path: "/Clients/Acme/Live_Sessions", last_synced_at: "2026-12-07T09:00:00Z", last_error: null, notes: "", songs: [{ id: 1, name: "Night Drive", status: "revision", ignored: false, audio_files: 3, checklist_done: 1, checklist_total: 2, unseen_changes: 0 }] },
  "GET /api/projects/1/links": [], "GET /api/projects/1/visitors": [],
  "GET /api/dropbox/status": { configured: true, connected: true, account: "David" }, "GET /api/projects": [{ id: 1, name: "Live_Sessions_Complete_Without_Any_Spaces_In_The_Name", dropbox_path: "/Clients/Acme/Live_Sessions_Complete_Without_Any_Spaces_In_The_Name", baselined: true, file_count: 14, last_synced_at: "2026-12-07T09:00:00Z", unseen: 0 }],
  "GET /api/projects/archived": [{ id: 4, name: "Old EP", archived_at: "2025-12-12T00:00:00Z", hold: false, purged_at: null, visitors: 2, purge_on: "2026-12-14" }],
  "GET /api/songs/1": { id: 1, name: "Night Drive", status: "revision", status_changed_at: "2026-12-06T10:00:00Z", notes: "", ignored: false, project: { id: 1, name: "Night Drive EP" }, files: [], checklist: [{ id: 1, label: "Balance", done: true }, { id: 2, label: "Bounce", done: false }], events: [] },
  "GET /api/versions/song/1": [v(12, 2, { label: "Brighter vocal", comments: [{ id: 1, author: "Nora", engineer: false, parent_id: null, at: 48, body: "Pad swallows the vocal.", created_at: "2026-12-06T10:00:00Z", resolved: false }] })],
  "GET /api/versions/song/1/compare": { versions: [{ id: 12, version_no: 2, label: "Brighter vocal", file: "x.wav", duration: 218 }], references: [{ id: 5, label: "Hit single" }] },
  "GET /api/songs/1/references": [], "GET /api/versions/12/stream": { url: "about:blank", lufs: -9.8 }, "GET /api/versions/12/peaks": { ready: true, duration: 218, peaks },
  "GET /api/settings/checklist-template": { items: ["A"] }, "GET /api/settings/privacy": { contact: "" }, "GET /api/client/privacy-contact": { contact: "contact@example.test" },
};

module.exports = { api };
