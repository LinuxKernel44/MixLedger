// Smoke test: runs the real page scripts in jsdom against scripted API responses.
const { JSDOM } = require("jsdom");
const fs = require("fs");
const STATIC = require("path").resolve(__dirname, "../backend/app/static");
const read = (f) => fs.readFileSync(`${STATIC}/${f}`, "utf8");

const errors = [];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function makeWindow(htmlFile, scripts, routes, hash) {
  const html = read(htmlFile).replace(/<script[^>]*><\/script>/g, "");
  const dom = new JSDOM(html, { url: `https://mixledger.test/${hash || ""}`, runScripts: "outside-only", pretendToBeVisual: true });
  const w = dom.window;
  const calls = [];
  w.fetch = async (path, opts = {}) => {
    const method = (opts.method || "GET").toUpperCase();
    calls.push(`${method} ${path}`);
    const key = `${method} ${path.split("?")[0]}`;
    let hit = routes[key];
    if (typeof hit === "function") hit = hit(opts);
    if (!hit) { errors.push(`unscripted request: ${key}`); hit = { status: 404, body: { detail: "nope" } }; }
    const status = hit.status || 200;
    return { ok: status < 400, status, json: async () => hit.body };
  };
  const played = [];
  w.Audio = class {
    constructor() { this.listeners = {}; this.currentTime = 0; this.duration = 100; this.muted = false; this.volume = 1; this.attrs = {}; }
    addEventListener(n, f) { (this.listeners[n] ||= []).push(f); }
    set src(v) { this.attrs.src = v; }
    get src() { return this.attrs.src; }
    getAttribute(n) { return this.attrs[n]; }
    removeAttribute(n) { delete this.attrs[n]; }
    load() {}
    pause() { this.playing = false; }
    play() { this.playing = true; played.push(this); return Promise.resolve(); }
  };
  w.HTMLCanvasElement.prototype.getContext = () => new Proxy({}, { get: () => () => {}, set: () => true });
  w.confirm = () => true;
  w.addEventListener("error", (e) => errors.push(`window error: ${e.message}`));
  w.eval(`window.onerror = (m) => { window.__errs = (window.__errs||[]); window.__errs.push(String(m)); };`);
  for (const s of scripts) w.eval(read(s));
  return { w, calls, played, dom };
}

const text = (w) => w.document.body.textContent.replace(/\s+/g, " ");
const check = (cond, msg) => { if (!cond) { errors.push(`FAILED: ${msg}`); } else console.log(`ok - ${msg}`); };

(async () => {
  // ---------------- client page ----------------
  const version = (id, no, extra = {}) => ({ id, version_no: no, file: `Song_v${no}.wav`, published_at: "2026-12-01T10:00:00Z", duration: 120, label: "", note: "", lufs: -14, ...extra });
  const clientRoutes = {
    "GET /api/client/me": { body: { project: "Album and Single", projects: ["Album", "Single"], name: "Alex", csrf: "c" } },
    "GET /api/client/songs": { body: [{ id: 1, name: "First Song", project: "Album", status: "Ready for your review", state: "in_review" }, { id: 4, name: "Second Song", project: "Single", status: "Ready for your review", state: "in_review" }] },
    "GET /api/client/songs/1": { body: { id: 1, name: "First Song", status: "Ready for your review", state: "in_review", latest_version_id: 12,
      versions: [version(11, 1), version(12, 2, { label: "Brighter", note: "Lifted the vocal" })], references: [{ id: 5, label: "Hit single", lufs: -9 }] } },
    "GET /api/client/versions/12/stream": { body: { url: "https://dl.dropboxusercontent.com/a", lufs: -14 } },
    "GET /api/client/versions/12/peaks": { body: { ready: true, duration: 120, peaks: [0.1, 0.5, 0.9, 0.3] } },
    "GET /api/client/versions/11/stream": { body: { url: "https://dl.dropboxusercontent.com/b", lufs: -12 } },
    "GET /api/client/versions/11/peaks": { body: { ready: true, duration: 120, peaks: [0.2] } },
    "GET /api/client/references/5/stream": { body: { url: "https://dl.dropboxusercontent.com/r", lufs: -9 } },
    "GET /api/client/versions/12/comments": { body: [{ id: 1, author: "Alex", engineer: false, mine: true, parent_id: null, at: 83, body: "More snare <b>please</b>", resolved: false },
      { id: 2, author: "Engineer", engineer: true, mine: false, parent_id: 1, at: 83, body: "Done", resolved: false }] },
    "POST /api/client/versions/12/comments": { status: 201, body: { id: 3 } },
    "POST /api/client/songs/1/approve": { body: { state: "approved", status: "Approved" } },
  };
  let c = makeWindow("client.html", ["assets/player.js", "assets/client.js"], clientRoutes, "c/");
  await sleep(100);
  check(text(c.w).includes("First Song"), "client: song list renders");
  check(text(c.w).includes("Album") && text(c.w).includes("Single"), "client: with several projects each song names its project");
  const waitingCards = [...c.w.document.querySelectorAll("a.waiting")].map((a) => a.textContent);
  check(waitingCards.length === 2 && waitingCards[0].includes("First Song") && waitingCards[1].includes("Second Song"), "client: one 'Waiting for you' card per song in review");
  c.w.location.hash = "#/song/1";
  await sleep(200);
  const t = text(c.w);
  check(t.includes("Version 2 · Brighter") && t.includes("Lifted the vocal"), "client: version label and note shown");
  check(t.includes("More snare <b>please</b>") && !c.w.document.querySelector(".cmt .body b"), "client: comment HTML is rendered as text, not markup");
  check(t.includes("Engineer") && t.includes("Done"), "client: engineer reply shown");
  check(c.w.document.querySelector("select[aria-label='Compare with']"), "client: compare selector present");
  const cmp = c.w.document.querySelector("select[aria-label='Compare with']");
  check([...cmp.options].map((o) => o.textContent).join("|").includes("Reference: Hit single"), "client: reference offered for comparison");
  cmp.value = "r:5"; cmp.dispatchEvent(new c.w.Event("change"));
  await sleep(150);
  check(c.calls.includes("GET /api/client/references/5/stream"), "client: choosing a reference loads its stream");
  const btnB = [...c.w.document.querySelectorAll("button.ab")].find((b) => b.textContent.startsWith("B"));
  check(btnB && !btnB.disabled, "client: B button enabled once a comparison is chosen");
  const playBtn = c.w.document.querySelector("button.play");
  playBtn.click();
  check(c.played.length === 2, "client: play starts both A and B in lockstep");
  btnB.click();
  const [audioA, audioB] = c.played;
  check(audioA.muted === true && audioB.muted === false, "client: switching to B mutes A and unmutes B");
  const matchBox = c.w.document.querySelector(".match input");
  check(matchBox && !matchBox.closest(".match").hidden, "client: loudness match offered when both loudness values are known");
  matchBox.checked = true; matchBox.dispatchEvent(new c.w.Event("change"));
  check(audioA.volume < 1 && audioB.volume === 1 || audioB.volume < 1, "client: louder source is attenuated, never boosted");
  check(Math.max(audioA.volume, audioB.volume) <= 1, "client: volumes never exceed 1");
  [...c.w.document.querySelectorAll("button")].find((b) => b.textContent === "Approve this mix").click();
  await sleep(100);
  check(c.calls.includes("POST /api/client/songs/1/approve"), "client: approve sends the request");
  check(!(c.w.__errs || []).length, "client: no uncaught errors");
  c.w.close();

  // client with no name asks for it first
  const noName = { ...clientRoutes, "GET /api/client/me": { body: { project: "Album", name: null, csrf: "c" } } };
  c = makeWindow("client.html", ["assets/player.js", "assets/client.js"], noName, "c/");
  await sleep(100);
  check(text(c.w).includes("What should we call you"), "client: first visit asks for a name");
  c.w.close();

  // expired link
  c = makeWindow("client.html", ["assets/player.js", "assets/client.js"], { "GET /api/client/me": { status: 401, body: { detail: "x" } } }, "c/");
  await sleep(100);
  check(text(c.w).includes("Link not valid"), "client: invalid session shows a friendly message");
  c.w.close();

  // ---------------- admin page ----------------
  const adminRoutes = {
    "GET /api/auth/me": { body: { username: "david", csrf: "x" } },
    "GET /api/notifications": { body: { unread: 2, items: [] } },
    "GET /api/songs/1": { body: { id: 1, name: "First Song", status: "mixing", status_changed_at: "2026-12-01T10:00:00Z", notes: "", ignored: false, project: { id: 9, name: "Album" },
      files: [], checklist: [{ id: 1, label: "Balance", done: false }], events: [] } },
    "GET /api/versions/song/1": { body: [{ id: 12, version_no: 2, file: "Song_v2.wav", size: 5000000, available: true, published: true, published_at: "x", duration: 120, waveform: "ready",
      label: "Brighter", note: "n", source: "manual", lufs: -13.2, comments: [{ id: 1, author: "Alex", engineer: false, parent_id: null, at: 83, body: "snare", created_at: "2026-12-01T10:00:00Z", resolved: false }],
      approvals: [{ kind: "approved", note: "", at: "2026-12-01T10:00:00Z", display_name: "Alex" }] }] },
    "GET /api/versions/song/1/compare": { body: { versions: [{ id: 12, version_no: 2, label: "Brighter", file: "Song_v2.wav", duration: 120 }], references: [{ id: 5, label: "Hit" }] } },
    "GET /api/songs/1/references": { body: [{ id: 5, label: "Hit", file: "hit.wav", size: 1000, published: false, duration: 200, analyzed: true }] },
    "GET /api/versions/12/stream": { body: { url: "https://dl.dropboxusercontent.com/a", lufs: -13.2 } },
    "GET /api/versions/12/peaks": { body: { ready: true, duration: 120, peaks: [0.4] } },
    "GET /api/references/5/stream": { body: { url: "https://dl.dropboxusercontent.com/r", lufs: -9 } },
    "GET /api/dropbox/browse": { body: { path: "", entries: [{ kind: "folder", name: "Refs", path: "/Refs", path_lower: "/refs" }, { kind: "file", name: "hit.wav", path: "/hit.wav", size: 1 }] } },
    "POST /api/songs/1/versions": { status: 201, body: { id: 13 } },
    "GET /api/settings/checklist-template": { body: { items: ["A"] } },
    "GET /api/settings/privacy": { body: { contact: "" } },
    "GET /api/settings/system": { body: { ok: false, checks: [{ key: "backup", ok: false, label: "Backups", detail: "Overdue." }, { key: "disk", ok: true, label: "Disk space", detail: "9 GB free" }] } },
    "GET /api/dropbox/status": { body: { configured: true, connected: true, account: "D" } },
    "GET /api/projects": { body: [{ id: 9, name: "Album", dropbox_path: "/Album", baselined: true, file_count: 3, last_synced_at: null, unseen: 0 }] },
    "GET /api/projects/archived": { body: [{ id: 4, name: "Old EP", archived_at: "2025-01-01T00:00:00Z", hold: false, purged_at: null, visitors: 2, purge_on: "2026-01-01" }] },
    "POST /api/projects/4/archive": { body: { ok: true } },
    "POST /api/projects/4/retention-hold": { body: { ok: true } },
  };
  let a = makeWindow("index.html", ["assets/player.js", "assets/app.js"], adminRoutes, "#/song/1");
  await sleep(300);
  const at = text(a.w);
  check(at.includes("Mix versions") && at.includes("Listen & compare") && at.includes("Reference tracks"), "admin: song page has versions, player and references");
  check(at.includes("13.2 LUFS") && at.includes("attached by hand"), "admin: loudness and manual badge shown");
  check(at.includes("Approved by Alex") || at.includes("✔ Approved by Alex"), "admin: approval history shown");
  check(a.calls.includes("GET /api/versions/12/stream"), "admin: player loads the selected mix");
  const attach = [...a.w.document.querySelectorAll("button")].find((b) => b.textContent === "Attach a mix from Dropbox");
  attach.click();
  await sleep(100);
  check(a.calls.some((x) => x.startsWith("GET /api/dropbox/browse")), "admin: file picker lists Dropbox");
  [...a.w.document.querySelectorAll(".picker button")].find((b) => b.textContent === "Choose").click();
  await sleep(150);
  check(a.calls.includes("POST /api/songs/1/versions"), "admin: choosing a file attaches it");
  check(!(a.w.__errs || []).length, "admin: no uncaught errors");
  a.w.location.hash = "#/settings";
  await sleep(250);
  check(text(a.w).includes("System health") && text(a.w).includes("Needs attention") && text(a.w).includes("Overdue."), "admin: settings shows system health");
  a.w.location.hash = "#/projects";
  await sleep(250);
  check(text(a.w).includes("Old EP") && text(a.w).includes("will be deleted on 2026-01-01"), "admin: archived project and purge date shown");
  [...a.w.document.querySelectorAll("button")].find((b) => b.textContent === "Keep client data").click();
  await sleep(100);
  check(a.calls.includes("POST /api/projects/4/retention-hold"), "admin: keep client data sends the hold");
  [...a.w.document.querySelectorAll("button")].find((b) => b.textContent === "Restore").click();
  await sleep(100);
  check(a.calls.includes("POST /api/projects/4/archive"), "admin: restore sends the request");
  a.w.close();

  const unscripted = errors.filter((e) => e.startsWith("unscripted"));
  if (unscripted.length) console.log("unscripted requests (informational):", [...new Set(unscripted)].join(", "));
  const failures = errors.filter((e) => !e.startsWith("unscripted"));
  if (failures.length) { console.log("\nFAILURES:\n" + failures.join("\n")); process.exit(1); }
  console.log("\nall UI smoke checks passed");
})();
