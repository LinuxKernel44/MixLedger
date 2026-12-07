// Real-browser layout check: serves the static front-end, mocks the API, screenshots each page at phone/tablet/desktop
// widths and fails on horizontal overflow. Usage: NODE_PATH=<playwright> node ui-tests/shots.js <outdir>
const { chromium } = require("playwright");
const http = require("http"), fs = require("fs"), path = require("path");
const STATIC = path.resolve(__dirname, "../backend/app/static");
const out = process.argv[2] || "/tmp/mixledger-shots";
fs.mkdirSync(out, { recursive: true });
const types = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".woff2": "font/woff2" };
const server = http.createServer((req, res) => {
  let p = req.url.split("?")[0]; if (p === "/" ) p = "/index.html"; if (p === "/c/") p = "/client.html"; if (p === "/privacy") p = "/privacy.html"; if (p === "/d/") p = "/delivery.html";
  const f = path.join(STATIC, p);
  if (!f.startsWith(STATIC) || !fs.existsSync(f)) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { "content-type": types[path.extname(f)] || "text/plain" }); res.end(fs.readFileSync(f));
});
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
const pages = [
  ["login", "/", null, (p) => p.route("**/api/auth/me", (r) => r.fulfill({ status: 401, json: { detail: "x" } }))],
  ["admin-dashboard", "/#/", "#view h1, #view h2"], ["admin-projects", "/#/projects", "#view .list"], ["admin-journal", "/#/journal", "#view .event"], ["admin-song", "/#/song/1", ".mixplayer"],
  ["client-home", "/c/#/", "#view .songrow"], ["client-song", "/c/#/song/1", ".mixplayer"], ["privacy", "/privacy", "h1"], ["client-delivery", "/d/", "#view .songrow"], ["admin-project", "/#/project/1", ".builder"], ["admin-setup", "/#/setup", ".wizard"],
];
const sizes = [["phone", 390, 844], ["tablet", 820, 1100], ["desktop", 1440, 900]];
(async () => {
  await new Promise((r) => server.listen(0, r));
  const base = `http://127.0.0.1:${server.address().port}`;
  const browser = await chromium.launch();
  let bad = 0;
  for (const [name, url, wait, setup] of pages) for (const [sz, w, h] of sizes) {
    const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1, hasTouch: sz === "phone" });
    const page = await ctx.newPage();
    const errs = [];
    page.on("pageerror", (e) => errs.push(e.message));
    await page.route("**/api/**", (r) => { const u = new URL(r.request().url()); const k = `${r.request().method()} ${u.pathname}`; const body = api[k]; r.fulfill(body === undefined ? { status: 404, json: { detail: "x" } } : { json: body }); });
    if (setup) await setup(page);
    await page.goto(base + url); if (wait) await page.waitForSelector(wait, { timeout: 4000 }).catch(() => errs.push("selector timeout: " + wait));
    await page.waitForTimeout(500);
    const overflow = await page.evaluate(() => { const de = document.documentElement; const off = []; document.querySelectorAll("body *").forEach((e) => { const r = e.getBoundingClientRect(); if (r.width && r.right > de.clientWidth + 1 && getComputedStyle(e).position !== "fixed") off.push(e.tagName + "." + e.className); }); return { sw: de.scrollWidth, cw: de.clientWidth, off: off.slice(0, 4) }; });
    if (sz === 'phone' && url.startsWith('/#/')) {
      const rect = () => page.evaluate(() => { const r = document.querySelector('.nav').getBoundingClientRect(); return { top: Math.round(r.top), h: Math.round(r.height), y: Math.round(window.scrollY) }; });
      const before = await rect();
      await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight)); await page.waitForTimeout(150);
      const after = await rect();
      if (before.top + before.h > 844) errs.push('tab bar is below the visible screen: ' + JSON.stringify(before));
      if (before.top !== after.top) errs.push('tab bar moved while scrolling: ' + JSON.stringify({ before, after }));
      await page.screenshot({ path: path.join(out, `${name}-${sz}-scrolled.png`) });
    }
    if (name === 'admin-journal') {
      await page.keyboard.press('Control+k'); await page.waitForSelector('#searchdlg input');
      await page.fill('#searchdlg input', 'dans'); await page.waitForSelector('#searchdlg .results a');
      const fits = await page.evaluate(() => { const r = document.querySelector('#searchdlg .panel').getBoundingClientRect(); return r.left >= 0 && r.right <= innerWidth && r.bottom <= innerHeight; });
      if (!fits) errs.push('search panel does not fit the screen');
      await page.screenshot({ path: path.join(out, `${name}-${sz}-search.png`) });
      await page.keyboard.press('Escape');
      if (await page.$('#searchdlg')) errs.push('Escape did not close the search');
    }
    const stray = await page.evaluate(() => /\bnull\b|undefined|NaN/.test(document.body.innerText));
    if (stray) errs.push('stray null/undefined/NaN text on page');
    const ok = overflow.sw <= overflow.cw && !overflow.off.length && !errs.length;
    if (!ok) bad++;
    console.log(`${ok ? "ok  " : "FAIL"} ${name} @ ${sz} ${w}px${ok ? "" : "  " + JSON.stringify({ ...overflow, errs })}`);
    await page.screenshot({ path: path.join(out, `${name}-${sz}.png`), fullPage: true });
    if (sz === 'phone') await page.screenshot({ path: path.join(out, `${name}-${sz}-view.png`) });
    await ctx.close();
  }
  await browser.close(); server.close();
  process.exit(bad ? 1 : 0);
})();
