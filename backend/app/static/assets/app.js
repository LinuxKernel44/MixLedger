"use strict";
(() => {
  const $ = (id) => document.getElementById(id);
  const STATUS = { to_mix: "To mix", mixing: "Mixing", in_review: "In review", revision: "Revision", approved: "Approved" };
  let csrf = "";
  let pickerPath = "";

  // All dynamic text goes through textContent / append(string); never innerHTML (names come from third parties).
  function el(tag, attrs = {}, ...children) {
    const node = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) {
      if (v === false || v == null) continue;
      if (k === "class") node.className = v;
      else if (k.startsWith("on")) node.addEventListener(k.slice(2), v);
      else if (k === "value") node.value = v;
      else if (k === "checked" || k === "disabled") node[k] = Boolean(v);
      else node.setAttribute(k, v);
    }
    for (const c of children.flat()) if (c != null && c !== false) node.append(c);
    return node;
  }

  async function api(method, path, body) {
    const opts = { method, credentials: "same-origin", headers: {} };
    if (method !== "GET") opts.headers["X-CSRF-Token"] = csrf;
    if (body !== undefined) {
      opts.headers["Content-Type"] = "application/json";
      opts.body = JSON.stringify(body);
    }
    const res = await fetch(path, opts);
    let data = null;
    try { data = await res.json(); } catch (_) { /* empty body */ }
    if (res.status === 401 && path !== "/api/auth/me") { showSignin(); }
    return { ok: res.ok, status: res.status, data };
  }

  let flashTimer;
  function flash(message) {
    $("flash").textContent = message || "";
    clearTimeout(flashTimer);
    if (message) flashTimer = setTimeout(() => { $("flash").textContent = ""; }, 6000);
  }

  function ago(iso) {
    if (!iso) return "never";
    const s = Math.max(0, (Date.now() - Date.parse(iso)) / 1000);
    if (s < 60) return "just now";
    if (s < 3600) return `${Math.floor(s / 60)} min ago`;
    if (s < 86400) return `${Math.floor(s / 3600)} h ago`;
    return `${Math.floor(s / 86400)} d ago`;
  }

  function bytes(n) {
    if (n == null) return "";
    const u = ["B", "KB", "MB", "GB"];
    let i = 0;
    while (n >= 1024 && i < u.length - 1) { n /= 1024; i++; }
    return `${n.toFixed(i ? 1 : 0)} ${u[i]}`;
  }

  const pill = (status) => el("span", { class: `pill ${status}` }, STATUS[status] || status);
  const link = (href, ...kids) => el("a", { href }, ...kids);
  const setView = (...nodes) => $("view").replaceChildren(...nodes.flat().filter((n) => n != null && n !== false));
  const loading = () => setView(el("p", { class: "muted" }, "Loading…"));

  function statusBar(counts) {
    const total = ["to_mix", "mixing", "in_review", "revision", "approved"].reduce((a, k) => a + (counts[k] || 0), 0);
    const bar = el("div", { class: "bar" });
    for (const k of ["approved", "in_review", "revision", "mixing", "to_mix"]) {
      if (!counts[k]) continue;
      const seg = el("i", { class: k, title: `${STATUS[k]}: ${counts[k]}` });
      seg.style.width = `${(counts[k] / total) * 100}%`; // CSSOM is allowed by the CSP; a style attribute is not
      bar.append(seg);
    }
    return bar;
  }

  // ---------------------------------------------------------------- dashboard
  async function viewDashboard() {
    loading();
    const { data: d } = await api("GET", "/api/dashboard");
    if (!d) return;
    if (!d.progress.length) { await viewOnboarding(); return; }
    const now = new Date();
    const hour = now.getHours();
    const hello = hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
    const raw = ($("who").textContent || "").trim(); const who = raw.charAt(0).toUpperCase() + raw.slice(1);
    const [dec, act] = await Promise.all([api("GET", "/api/journal?kind=decision&limit=5"), api("GET", "/api/journal?limit=6")]);
    const fresh = (dec.data || []).filter((e) => Date.now() - new Date(e.at).getTime() < 7 * 864e5);
    const needs = [
      ...fresh.map((e) => ({ href: `#/song/${e.song_id}`, tone: e.tone || "good",
        title: [el("strong", {}, e.who), ` ${e.text}`], sub: `${e.project} · ${ago(e.at)}${e.detail ? ` · “${e.detail}”` : ""}`, cta: e.tone === "accent" ? "Review feedback" : "Open song" })),
      ...d.next_up.map((s) => ({
        href: `#/song/${s.id}`, tone: s.status === "revision" ? "accent" : "ink",
        title: [el("strong", {}, s.status === "revision" ? "Changes requested" : "Ready to mix"), ` · ${s.name}`],
        sub: `${s.project} · since ${ago(s.status_changed_at)}`, cta: s.status === "revision" ? "Review feedback" : "Open song" })),
      ...d.changes.map((c) => ({
        href: `#/project/${c.project_id}`, tone: "good",
        title: [el("strong", {}, `${c.added + c.modified + c.deleted} change${c.added + c.modified + c.deleted === 1 ? "" : "s"}`), ` in ${c.project}`],
        sub: `${c.added} new · ${c.modified} modified · ${c.deleted} removed · ${ago(c.latest)}`, cta: "Open project" })),
    ];
    const needRow = (n) => el("a", { class: "needrow", href: n.href },
      el("span", { class: `dot ${n.tone}`, "aria-hidden": "true" }),
      el("span", { class: "txt" }, el("span", {}, ...n.title), el("br"), el("span", { class: "meta" }, n.sub)),
      el("span", { class: "btn sm" }, n.cta));
    const waitRow = (x) => el("a", { class: "waitrow", href: `#/song/${x.id}` },
      el("span", {}, el("strong", {}, x.name), el("br"), el("span", { class: "meta" }, x.project)),
      el("span", { class: "mono" }, ago(x.status_changed_at)));
    const legend = (p) => ["approved", "in_review", "revision", "mixing", "to_mix"].filter((k) => p[k]).map((k) => el("span", {}, `${p[k]} ${STATUS[k].toLowerCase()}`));
    setView(
      el("header", { class: "pagehead" },
        el("div", {}, el("span", { class: "eyebrow" }, now.toLocaleDateString("en-US", { weekday: "long", month: "long", day: "numeric" })),
          el("h1", {}, `${hello}${who ? `, ${who}` : ""}.`),
          el("p", { class: "lead" }, needs.length ? `${needs.length} thing${needs.length === 1 ? "" : "s"} need${needs.length === 1 ? "s" : ""} you. Everything else is on track.` : "Nothing needs you right now. Everything is on track.")),
        el("a", { class: "btn", href: "#/projects" }, "Projects")),
      el("section", {},
        el("h2", { class: "eyebrow" }, "Needs you"),
        needs.length ? el("div", { class: "card flush" }, needs.map(needRow)) : el("p", { class: "muted" }, "You are all caught up."),
        d.changes.length ? el("button", { class: "ghost small", onclick: async () => { await api("POST", "/api/activity/seen"); viewDashboard(); refreshBadge(); } }, "Mark file changes as seen") : null),
      el("div", { class: "split" },
        el("section", { class: "main" },
          el("h2", { class: "eyebrow" }, "In progress"),
          d.progress.length ? d.progress.map((p) => el("a", { class: "tile projcard", href: `#/project/${p.id}` },
            el("strong", {}, p.name), statusBar(p), el("span", { class: "legend meta" }, ...legend(p), el("span", {}, `${p.songs} song${p.songs === 1 ? "" : "s"}`))))
            : el("p", { class: "muted" }, "Add a project to get started.")),
        el("section", { class: "side" },
          el("h2", { class: "eyebrow" }, "Waiting on clients"),
          d.awaiting_client.length ? el("div", { class: "card" }, d.awaiting_client.map(waitRow)) : el("p", { class: "muted" }, "Nothing is waiting on a client."),
          el("h2", { class: "eyebrow gap" }, "Latest activity"),
          (act.data || []).length ? el("ol", { class: "events compact" }, act.data.map(eventRow)) : el("p", { class: "muted" }, "No activity yet."),
          el("a", { href: "#/journal", class: "morelink" }, "Open the full journal"))),
    );
  }

  // ---------------------------------------------------------------- projects
  async function viewProjects() {
    loading();
    const { data: dbx } = await api("GET", "/api/dropbox/status");
    const box = el("div", {});
    if (!dbx.configured) {
      box.append(el("p", { class: "err" }, "Dropbox app credentials are not configured on the server."));
    } else if (dbx.connected) {
      box.append(el("p", { class: "meta" }, `Dropbox connected as ${dbx.account}.`));
    } else {
      if (dbx.needs_reauth) box.append(el("p", { class: "err" }, "Dropbox access expired or was revoked."));
      box.append(el("button", { onclick: async () => {
        const r = await api("POST", "/api/dropbox/connect");
        if (r.ok) window.location.href = r.data.url; else flash("Could not start the Dropbox connection.");
      } }, dbx.needs_reauth ? "Reconnect Dropbox" : "Connect Dropbox"));
    }
    const list = el("ul", { class: "list" });
    const picker = el("div", { hidden: true });
    const view = [];
    const head = el("header", { class: "pagehead" }, el("div", {}, el("span", { class: "eyebrow" }, "Studio"), el("h1", {}, "Projects")));
    view.push(head, box);
    if (dbx.connected) {
      const { data: projects } = await api("GET", "/api/projects");
      if (!projects.length) list.append(el("li", {}, el("span", { class: "muted" }, "No projects yet.")));
      for (const p of projects) {
        const status = p.last_error ? el("span", { class: "meta err" }, p.last_error)
          : el("span", { class: "meta" }, p.baselined ? `${p.file_count} files · synced ${ago(p.last_synced_at)}` : "First sync pending…");
        list.append(el("li", { class: p.unseen ? "unseen" : "" },
          el("span", { class: "name" }, link(`#/project/${p.id}`, el("strong", {}, p.name)), el("br"), el("span", { class: "meta" }, p.dropbox_path), el("br"), status),
          el("span", { class: "actions" },
            el("button", { class: "ghost small", onclick: async () => { await api("POST", `/api/projects/${p.id}/sync`); flash("Sync queued."); setTimeout(viewProjects, 4000); } }, "Sync"),
            el("button", { class: "ghost small", onclick: async () => {
              if (!confirm(`Archive "${p.name}"? Syncing stops and client links stop working. Client names, comments and approvals are deleted automatically 12 months later (you get a warning first; you can keep them). You can restore it before then.`)) return;
              await api("POST", `/api/projects/${p.id}/archive`, { archived: true }); viewProjects();
            } }, "Archive"),
            el("button", { class: "ghost small", onclick: async () => {
              if (!confirm(`Stop watching "${p.name}"? Its songs, notes and history in MixLedger are deleted. Dropbox is untouched.`)) return;
              await api("DELETE", `/api/projects/${p.id}`); viewProjects();
            } }, "Remove"))));
      }
      const pickerList = el("ul", { class: "list" });
      const pathLabel = el("code", {}, "/");
      const choose = el("button", { disabled: true, onclick: async () => {
        const r = await api("POST", "/api/projects", { dropbox_path: pickerPath });
        flash(r.ok ? `Now watching ${r.data.name}. The first sync indexes existing files without flagging them as new.` : (r.data && r.data.detail) || "Could not add the folder.");
        viewProjects(); setTimeout(viewProjects, 6000);
      } }, "Watch this folder");
      const open = async (path) => {
        const r = await api("GET", `/api/dropbox/folders?path=${encodeURIComponent(path)}`);
        if (!r.ok) { flash((r.data && r.data.detail) || "Could not list Dropbox folders."); return; }
        pickerPath = path; picker.hidden = false; pathLabel.textContent = path || "/"; choose.disabled = !path;
        pickerList.replaceChildren(...(r.data.folders.length ? r.data.folders.map((f) => el("li", {},
          el("span", { class: "name" }, f.name), el("button", { class: "ghost small", onclick: () => open(f.path) }, "Open")))
          : [el("li", {}, el("span", { class: "muted" }, "No subfolders."))]));
      };
      picker.append(el("p", { class: "muted" }, "Pick the client's shared folder: ", pathLabel), pickerList,
        el("div", { class: "row" },
          el("button", { class: "ghost", onclick: () => open(pickerPath.slice(0, pickerPath.lastIndexOf("/"))) }, "Up"), choose,
          el("button", { class: "ghost", onclick: () => { picker.hidden = true; } }, "Cancel")));
      head.append(el("button", { onclick: () => open("") }, "Add a shared folder"));
      head.querySelector(".eyebrow").textContent = `Watching ${projects.length} Dropbox folder${projects.length === 1 ? "" : "s"}`;
      view.push(list, picker);
      const { data: archived } = await api("GET", "/api/projects/archived");
      if (archived.length) {
        view.push(el("h2", {}, "Archived"), el("p", { class: "meta" }, "When a project ends, archive it. Client links stop working at once. Names, comments and approvals are deleted 12 months later, after a warning to you. Keep them if you need to."),
          el("ul", { class: "list" }, archived.map((a) => el("li", {},
            el("span", { class: "name" }, el("strong", {}, a.name), el("br"),
              el("span", { class: "meta" }, a.purged_at ? "Client data deleted." : a.hold ? `Kept: client data will not be deleted (${a.visitors} visitor${a.visitors === 1 ? "" : "s"}).` : `Client data will be deleted on ${a.purge_on}.`)),
            el("span", { class: "actions" },
              a.purged_at ? null : el("button", { class: "ghost small", onclick: async () => { await api("POST", `/api/projects/${a.id}/retention-hold`, { hold: !a.hold }); viewProjects(); } }, a.hold ? "Stop keeping" : "Keep client data"),
              el("button", { class: "ghost small", onclick: async () => { await api("POST", `/api/projects/${a.id}/archive`, { archived: false }); viewProjects(); } }, "Restore"))))));
      }
    }
    setView(...view);
  }

  // ---------------------------------------------------------------- project detail
  async function viewProject(id) {
    loading();
    const r = await api("GET", `/api/projects/${id}`);
    if (!r.ok) { setView(el("p", { class: "err" }, "Project not found.")); return; }
    const p = r.data;
    let showIgnored = false;
    const songsBox = el("div", {});
    const paint = () => {
      const rows = p.songs.filter((s) => showIgnored || !s.ignored);
      songsBox.replaceChildren(el("ul", { class: "list" }, rows.length ? rows.map((s) => el("li", { class: s.unseen_changes ? "unseen" : "" },
        el("span", { class: "name" }, link(`#/song/${s.id}`, el("strong", {}, s.name)), s.ignored ? el("span", { class: "meta" }, " (ignored)") : null, el("br"),
          el("span", { class: "meta" }, `${s.audio_files} audio · ${s.checklist_done}/${s.checklist_total} done${s.unseen_changes ? ` · ${s.unseen_changes} new change(s)` : ""}`)),
        pill(s.status))) : [el("li", {}, el("span", { class: "muted" }, "No songs yet. Songs appear when a subfolder contains audio files."))]));
    };
    paint();
    const notes = el("textarea", { maxlength: "20000", placeholder: "Private notes about this client or project (never visible to clients)" }, p.notes);
    notes.addEventListener("blur", async () => { const x = await api("PATCH", `/api/projects/${id}`, { notes: notes.value }); if (x.ok) flash("Notes saved."); });
    const nameInput = el("input", { value: p.name, maxlength: "120" });
    nameInput.addEventListener("change", async () => { if (nameInput.value.trim()) { await api("PATCH", `/api/projects/${id}`, { name: nameInput.value }); flash("Renamed."); } });
    const newSong = el("input", { placeholder: "Add a song manually", maxlength: "120" });
    const linksBox = el("div", {}), visitorsBox = el("div", {}), deliveryBox = el("div", {});
    setView(
      link("#/projects", "← Projects"),
      el("span", { class: "eyebrow" }, "Project"),
      el("h3", { class: "pagetitle" }, el("input", { value: p.name, maxlength: "120", "aria-label": "Project name", onchange: (e) => api("PATCH", `/api/projects/${id}`, { name: e.target.value }).then(() => flash("Renamed.")) })),
      el("p", { class: "meta" }, `${p.dropbox_path} · synced ${ago(p.last_synced_at)}`, p.last_error ? el("span", { class: "err" }, ` · ${p.last_error}`) : null),
      statusBar(p.songs.filter((x) => !x.ignored).reduce((a, x) => { a[x.status] = (a[x.status] || 0) + 1; return a; }, {})),
      el("h2", {}, "Songs"), songsBox,
      el("div", { class: "row" },
        el("button", { class: "ghost small", onclick: () => { showIgnored = !showIgnored; paint(); } }, "Show/hide ignored"),
        newSong, el("button", { class: "small", onclick: async () => {
          if (!newSong.value.trim()) return;
          await api("POST", `/api/projects/${id}/songs`, { name: newSong.value }); viewProject(id);
        } }, "Add")),
      el("h2", {}, "Final delivery"), deliveryBox,
      el("h2", {}, "Client links"), linksBox,
      el("h2", {}, "Visitors"), visitorsBox,
      el("h2", {}, "Project notes"), notes,
    );
    loadLinks(id, linksBox, visitorsBox);
    loadDeliveries(id, deliveryBox);
  }

  // ---------------------------------------------------------------- final delivery
  const sizeLabel = (b) => (b == null ? "" : b >= 1e9 ? `${(b / 1e9).toFixed(1)} GB` : b >= 1e6 ? `${Math.round(b / 1e6)} MB` : `${Math.max(1, Math.round(b / 1e3))} KB`);

  async function loadDeliveries(projectId, box) {
    const [r1, r2] = await Promise.all([api("GET", `/api/projects/${projectId}/deliveries`), api("GET", `/api/projects/${projectId}/deliverables`)]);
    const list = r1.data || [], cand = r2.data || { approved: [], files: [] };
    const picked = new Set(), pickedFiles = new Set();
    const label = el("input", { placeholder: "Who is this for? (e.g. Nora)", maxlength: "80", "aria-label": "Recipient" });
    const message = el("textarea", { maxlength: "1000", rows: "2", placeholder: "Optional message shown on the page", "aria-label": "Message" });
    const expiry = el("select", { "aria-label": "Expiry" }, [["30", "Expires in 30 days"], ["7", "7 days"], ["90", "90 days"], ["", "Never expires"]].map(([v, t]) => el("option", { value: v }, t)));
    const filter = el("input", { type: "search", placeholder: "Filter other project files", "aria-label": "Filter files", maxlength: "80" });
    const fileList = el("div", { class: "pickfiles" });
    const check = (text, sub, set, key) => el("label", { class: "check pick" }, el("input", { type: "checkbox", onchange: (e) => (e.target.checked ? set.add(key) : set.delete(key)) }), el("span", {}, el("strong", {}, text), sub ? el("span", { class: "meta" }, ` ${sub}`) : null));
    const paintFiles = () => {
      const q = filter.value.trim().toLowerCase();
      const rows = cand.files.filter((f) => !q || f.path.toLowerCase().includes(q)).slice(0, 60);
      fileList.replaceChildren(...(rows.length ? rows.map((f) => {
        const c = check(f.path.split("/").slice(-2).join(" / "), sizeLabel(f.size), pickedFiles, f.id);
        c.querySelector("input").checked = pickedFiles.has(f.id); return c;
      }) : [el("p", { class: "muted" }, "No matching files.")]));
    };
    filter.addEventListener("input", paintFiles);
    paintFiles();
    const stateText = (d) => ({ waiting: "not opened yet", opened: `opened ${ago(d.last_opened_at)} · ${d.downloads} download${d.downloads === 1 ? "" : "s"}`, revoked: "turned off", expired: "expired" }[d.status]);
    box.replaceChildren(
      el("p", { class: "meta" }, "Give each client their own link with the approved mixes, plus any other files from the project folder. Files stay in your Dropbox; the client gets short-lived private download links."),
      list.length ? el("ul", { class: "list" }, list.map((d) => el("li", {},
        el("span", { class: "name" }, el("strong", {}, d.label), el("br"), el("span", { class: "meta" }, `${d.items.length} file${d.items.length === 1 ? "" : "s"} · ${stateText(d)}`)),
        el("span", { class: "actions" },
          d.url ? el("button", { class: "ghost small", onclick: async () => { await navigator.clipboard.writeText(d.url); flash("Delivery link copied."); } }, "Copy link") : null,
          d.url ? el("button", { class: "ghost small", onclick: async () => { if (!confirm("Turn this delivery off? The link stops working immediately.")) return; await api("POST", `/api/deliveries/${d.id}/revoke`); loadDeliveries(projectId, box); } }, "Turn off") : null,
          el("button", { class: "ghost small", onclick: async () => { if (!confirm("Delete this delivery record?")) return; await api("DELETE", `/api/deliveries/${d.id}`); loadDeliveries(projectId, box); } }, "Delete")))) ) : null,
      el("div", { class: "card builder" },
        el("h3", {}, "Prepare a delivery"),
        el("strong", { class: "eyebrow" }, "Approved mixes"),
        cand.approved.length ? cand.approved.map((a) => { const c = check(a.song, `v${a.version_no}${a.label ? ` · ${a.label}` : ""} · ${sizeLabel(a.size)}`, picked, a.version_id); c.querySelector("input").checked = true; picked.add(a.version_id); return c; })
          : el("p", { class: "muted" }, "No approved songs yet. You can still send other files."),
        el("strong", { class: "eyebrow" }, "Other files from the project"), filter, fileList,
        label, message, el("div", { class: "row" }, expiry, el("button", { onclick: async () => {
          if (!label.value.trim()) { flash("Enter who this delivery is for."); return; }
          const items = [...picked].map((v) => ({ version_id: v })).concat([...pickedFiles].map((f) => ({ file_id: f })));
          if (!items.length) { flash("Pick at least one file."); return; }
          const r = await api("POST", `/api/projects/${projectId}/deliveries`, { label: label.value, message: message.value, expires_days: expiry.value ? Number(expiry.value) : null, items });
          if (!r.ok) { flash((r.data && r.data.detail) || "Could not create the delivery."); return; }
          await navigator.clipboard.writeText(r.data.url).catch(() => {});
          flash("Delivery link created and copied to your clipboard."); loadDeliveries(projectId, box);
        } }, "Create delivery link"))));
  }

  // ---------------------------------------------------------------- song detail
  async function viewSong(id) {
    loading();
    const r = await api("GET", `/api/songs/${id}`);
    if (!r.ok) { setView(el("p", { class: "err" }, "Song not found.")); return; }
    const s = r.data;
    const patch = async (body, msg) => { const x = await api("PATCH", `/api/songs/${id}`, body); if (x.ok) { if (msg) flash(msg); return true; } flash("Could not save."); return false; };

    const seg = el("div", { class: "seg" }, Object.entries(STATUS).map(([k, label]) => el("button", {
      class: `${k} ${s.status === k ? "on" : ""}`, type: "button",
      onclick: async () => { if (await patch({ status: k }, `Status: ${label}`)) viewSong(id); },
    }, label)));

    const items = el("div", {});
    const paintChecklist = () => items.replaceChildren(...s.checklist.map((c) => el("div", { class: `check ${c.done ? "done" : ""}` },
      el("input", { type: "checkbox", checked: c.done, "aria-label": c.label, onchange: async (e) => {
        c.done = e.target.checked; await api("PATCH", `/api/checklist/${c.id}`, { done: c.done }); paintChecklist();
      } }),
      el("span", { class: "t name" }, c.label), el("span", { class: "spacer" }),
      el("button", { class: "ghost small", onclick: async () => { await api("DELETE", `/api/checklist/${c.id}`); s.checklist = s.checklist.filter((x) => x !== c); paintChecklist(); } }, "×"))));
    paintChecklist();
    const newItem = el("input", { placeholder: "Add a checklist item", maxlength: "120" });
    const versionsBox = el("div", {}), listenBox = el("div", {}), refsBox = el("div", {});
    loadVersions(id, versionsBox);
    loadListen(id, listenBox);
    loadRefs(id, refsBox);

    const notes = el("textarea", { maxlength: "20000", placeholder: "Private notes: plugin chains, ideas, client quirks (never visible to clients)" }, s.notes);
    notes.addEventListener("blur", () => patch({ notes: notes.value }, "Notes saved."));

    const fileGroup = (group, title) => {
      const files = s.files.filter((f) => f.group === group);
      if (!files.length) return null;
      return el("div", {}, el("h2", {}, `${title} (${files.length})`), el("ul", { class: "list" }, files.map((f) => el("li", {},
        el("span", { class: "name" }, f.path), el("span", { class: "meta" }, `${bytes(f.size)} · ${ago(f.modified)}`)))));
    };

    setView(
      link(`#/project/${s.project.id}`, `← ${s.project.name}`),
      el("span", { class: "eyebrow" }, "Song"),
      el("h3", { class: "pagetitle" }, el("input", { value: s.name, maxlength: "120", "aria-label": "Song name", onchange: (e) => patch({ name: e.target.value }, "Renamed.") })),
      seg,
      el("p", { class: "meta" }, `In this status since ${ago(s.status_changed_at)}`),
      el("h2", {}, "Checklist"), items,
      el("div", { class: "row" }, newItem, el("button", { class: "small", onclick: async () => {
        if (!newItem.value.trim()) return;
        await api("POST", `/api/songs/${id}/checklist`, { label: newItem.value }); viewSong(id);
      } }, "Add")),
      el("h2", {}, "Mix versions"), versionsBox,
      el("h2", {}, "Listen & compare"), listenBox,
      el("h2", {}, "Reference tracks"), refsBox,
      el("h2", {}, "Private notes"), notes,
      fileGroup("audio", "Audio files"), fileGroup("session", "Session files"), fileGroup("other", "Other files"),
      el("h2", {}, "Recent changes"),
      el("ul", { class: "list" }, s.events.length ? s.events.map((e) => el("li", { class: e.unseen ? "unseen" : "" },
        el("span", { class: "name" }, el("span", { class: `tag ${e.kind}` }, e.kind), e.path_display), el("span", { class: "meta" }, ago(e.at))))
        : [el("li", {}, el("span", { class: "muted" }, "No changes recorded."))]),
      el("div", { class: "row" },
        el("button", { class: "ghost small", onclick: async () => { if (await patch({ ignored: !s.ignored }, s.ignored ? "Song restored." : "Song ignored.")) viewSong(id); } }, s.ignored ? "Stop ignoring this song" : "Ignore this song"),
        el("button", { class: "ghost small", onclick: async () => {
          if (!confirm("Delete this manual song?")) return;
          const x = await api("DELETE", `/api/songs/${id}`);
          if (x.ok) location.hash = `#/project/${s.project.id}`; else flash((x.data && x.data.detail) || "Could not delete.");
        } }, "Delete (manual songs only)")),
    );
  }

  // ---------------------------------------------------------------- client links and visitors
  async function loadLinks(projectId, linksBox, visitorsBox) {
    const [{ data: links }, { data: visitors }] = await Promise.all([
      api("GET", `/api/projects/${projectId}/links`), api("GET", `/api/projects/${projectId}/visitors`)]);
    const label = el("input", { placeholder: "Who is this link for? (e.g. Alex)", maxlength: "80" });
    const expiry = el("select", {}, [["", "Never expires"], ["7", "7 days"], ["30", "30 days"], ["90", "90 days"]].map(([v, t]) => el("option", { value: v }, t)));
    const created = el("p", { class: "meta" });
    const state = (l) => (l.revoked ? "revoked" : l.expired ? "expired" : "active");
    linksBox.replaceChildren(
      el("ul", { class: "list" }, links.length ? links.map((l) => el("li", {},
        el("span", { class: "name" }, el("strong", {}, l.label), el("br"),
          el("span", { class: "meta" }, `${state(l)}${l.all_projects ? " · all projects" : (l.projects || []).length > 1 ? ` · ${l.projects.length} projects` : ""} · ${l.visitors} visitor(s) · last used ${l.last_used_at ? ago(l.last_used_at) : "never"}${l.expires_at ? ` · expires ${l.expires_at.slice(0, 10)}` : ""}`)),
        el("span", { class: "actions" },
          state(l) === "active" ? el("button", { class: "ghost small", onclick: async () => { await navigator.clipboard.writeText(l.url); flash("Link copied."); } }, "Copy link") : null,
          state(l) === "active" ? el("button", { class: "ghost small", onclick: async () => { if (!confirm("Turn this link off? Anyone using it loses access immediately.")) return; await api("POST", `/api/links/${l.id}/revoke`); loadLinks(projectId, linksBox, visitorsBox); } }, "Turn off") : null,
          el("button", { class: "ghost small", onclick: async () => { if (!confirm("Delete this link AND the names, comments and approvals of everyone who used it?")) return; await api("DELETE", `/api/links/${l.id}`); loadLinks(projectId, linksBox, visitorsBox); } }, "Delete"))))
        : [el("li", {}, el("span", { class: "muted" }, "No links yet. Create one for each person you want to invite."))]),
      el("div", { class: "row" }, label, expiry, el("button", { class: "small", onclick: async () => {
        if (!label.value.trim()) return;
        const r = await api("POST", `/api/projects/${projectId}/links`, { label: label.value, expires_days: expiry.value ? Number(expiry.value) : null });
        if (!r.ok) { flash("Could not create the link."); return; }
        await navigator.clipboard.writeText(r.data.url).catch(() => {});
        flash("Link created and copied to your clipboard.");
        loadLinks(projectId, linksBox, visitorsBox);
      } }, "Create link")), created);
    visitorsBox.replaceChildren(el("ul", { class: "list" }, visitors.length ? visitors.map((v) => el("li", {},
      el("span", { class: "name" }, el("strong", {}, v.display_name), el("br"), el("span", { class: "meta" }, `via ${v.link} · ${v.comments} comment(s) · seen ${ago(v.last_seen_at)}`)),
      el("span", { class: "actions" },
        el("button", { class: "ghost small", onclick: async () => {
          const r = await api("GET", `/api/visitors/${v.id}/export`);
          const url = URL.createObjectURL(new Blob([JSON.stringify(r.data, null, 2)], { type: "application/json" }));
          const a = el("a", { href: url, download: `visitor-${v.id}.json` }); document.body.append(a); a.click(); a.remove(); URL.revokeObjectURL(url);
        } }, "Export data"),
        el("button", { class: "ghost small", onclick: async () => { if (!confirm(`Erase ${v.display_name}'s name, comments and approvals?`)) return; await api("DELETE", `/api/visitors/${v.id}`); loadLinks(projectId, linksBox, visitorsBox); } }, "Erase")))) 
      : [el("li", {}, el("span", { class: "muted" }, "Nobody has opened a link yet."))]));
  }

  // ---------------------------------------------------------------- mix versions and feedback
  function filePicker(onChoose) {
    const list = el("ul", { class: "list" });
    const label = el("code", {}, "/");
    let here = "";
    const panel = el("div", { class: "picker" }, el("p", { class: "meta" }, "Browse your Dropbox: ", label), list);
    const open = async (path) => {
      const r = await api("GET", `/api/dropbox/browse?path=${encodeURIComponent(path)}`);
      if (!r.ok) { flash((r.data && r.data.detail) || "Could not list that folder."); return; }
      here = path; label.textContent = path || "/";
      list.replaceChildren(...(r.data.entries.length ? r.data.entries.map((e) => el("li", {},
        el("span", { class: "name" }, e.kind === "folder" ? `📁 ${e.name}` : e.name),
        e.kind === "folder" ? el("button", { class: "ghost small", onclick: () => open(e.path) }, "Open")
          : el("button", { class: "small", onclick: () => { panel.remove(); onChoose(e.path); } }, "Choose")))
        : [el("li", {}, el("span", { class: "muted" }, "No folders or audio files here."))]));
    };
    panel.append(el("div", { class: "row" },
      el("button", { class: "ghost small", onclick: () => open(here.slice(0, here.lastIndexOf("/"))) }, "Up"),
      el("button", { class: "ghost small", onclick: () => panel.remove() }, "Cancel")));
    open("");
    return panel;
  }

  async function loadVersions(songId, box) {
    const { data } = await api("GET", `/api/versions/song/${songId}`);
    const attach = el("div", {});
    const attachBtn = el("button", { class: "ghost small", onclick: () => {
      attach.replaceChildren(filePicker(async (path) => {
        const x = await api("POST", `/api/songs/${songId}/versions`, { dropbox_path: path });
        flash(x.ok ? "Mix attached. Its waveform is being prepared." : (x.data && x.data.detail) || "Could not attach that file.");
        loadVersions(songId, box);
      }));
    } }, "Attach a mix from Dropbox");
    const nodes = data.length ? data.map((v) => {
      const top = v.comments.filter((c) => !c.parent_id && !c.approval_id);
      const thread = (c) => el("div", { class: `cmt ${c.parent_id ? "reply" : ""} ${c.resolved ? "resolved" : ""}` },
        el("div", { class: "head" }, c.parent_id ? null : el("span", {}, fmt(c.at)), el("strong", {}, c.author), el("span", {}, ago(c.created_at)),
          c.parent_id ? null : el("button", { class: "ghost small", onclick: async () => { await api("PATCH", `/api/comments/${c.id}`, { resolved: !c.resolved }); loadVersions(songId, box); } }, c.resolved ? "Reopen" : "Mark done"),
          el("button", { class: "ghost small", onclick: async () => { if (confirm("Delete this comment?")) { await api("DELETE", `/api/comments/${c.id}`); loadVersions(songId, box); } } }, "Delete")),
        el("div", { class: "body" }, c.body));
      const reply = (c) => {
        const input = el("input", { placeholder: "Reply…", maxlength: "2000" });
        return el("div", { class: "row" }, input, el("button", { class: "ghost small", onclick: async () => {
          if (!input.value.trim()) return;
          await api("POST", "/api/comments", { version_id: v.id, parent_id: c.id, body: input.value }); loadVersions(songId, box);
        } }, "Reply"));
      };
      const answerDecision = (a) => {
        const input = el("input", { placeholder: "Reply to " + a.display_name + "…", maxlength: "2000" });
        return el("div", { class: "row" }, input, el("button", { class: "ghost small", onclick: async () => {
          if (!input.value.trim()) return;
          await api("POST", "/api/comments", { version_id: v.id, approval_id: a.id, body: input.value }); loadVersions(songId, box);
        } }, "Reply"));
      };
      const label = el("input", { value: v.label, maxlength: "80", placeholder: "Label (e.g. Brighter vocal)", "aria-label": "Version label" });
      label.addEventListener("change", async () => { await api("PATCH", `/api/versions/${v.id}`, { label: label.value }); flash("Label saved."); });
      const note = el("textarea", { maxlength: "2000", placeholder: "What changed? Shown to clients under this version." }, v.note);
      note.addEventListener("blur", async () => { if (note.value !== v.note) { await api("PATCH", `/api/versions/${v.id}`, { note: note.value }); v.note = note.value; flash("Note saved."); } });
      return el("div", { class: "tile" },
        el("div", { class: "row" },
          el("strong", {}, `v${v.version_no}`), el("span", { class: "name" }, v.file), v.source === "manual" ? el("span", { class: "meta" }, "(attached by hand)") : null,
          v.available ? null : el("span", { class: "err" }, "(file removed from Dropbox)"),
          el("span", { class: "meta" }, `${bytes(v.size)}${v.duration ? ` · ${fmt(v.duration)}` : ""}${v.lufs != null ? ` · ${v.lufs.toFixed(1)} LUFS` : ""} · waveform ${v.waveform}`),
          el("span", { class: "spacer" }),
          v.published ? pill_("Sent to client", "in_review") : el("span", { class: "meta" }, "Hidden from clients"),
          el("button", { class: v.published ? "ghost small" : "small", disabled: !v.available && !v.published, onclick: async () => {
            const msg = v.published ? "Hide this version from clients?" : "Send this version to clients? The song moves to “In review”.";
            if (!confirm(msg)) return;
            const x = await api("POST", `/api/versions/${v.id}/publish`, { published: !v.published });
            flash(x.ok ? (v.published ? "Version hidden." : "Version sent to clients.") : (x.data && x.data.detail) || "Could not update.");
            loadVersions(songId, box);
          } }, v.published ? "Unpublish" : "Send to client"),
          v.source === "manual" ? el("button", { class: "ghost small", onclick: async () => {
            if (!confirm("Remove this attached mix and its comments?")) return;
            await api("DELETE", `/api/versions/${v.id}`); loadVersions(songId, box);
          } }, "Remove") : null),
        el("div", { class: "row" }, label), note,
        v.approvals.flatMap((a) => [
          el("p", { class: "meta" }, `${a.kind === "approved" ? "✔ Approved" : "↩ Changes requested"} by ${a.display_name} · ${ago(a.at)}${a.note ? ` — ${a.note}` : ""}`),
          ...v.comments.filter((x) => x.approval_id === a.id).map(thread),
          answerDecision(a)]),
        top.length ? top.flatMap((c) => [thread(c), ...v.comments.filter((x) => x.parent_id === c.id).map(thread), reply(c)]) : [el("p", { class: "meta" }, "No feedback yet.")]);
    }) : [el("p", { class: "muted" }, "No mixes detected. Put exports in a “Mixes” folder inside the song folder, named like SongName_v1.wav, or attach one from Dropbox.")];
    box.replaceChildren(...nodes, el("div", { class: "row" }, attachBtn), attach);
  }

  // Admin listening and A/B. Plays unpublished mixes too, so you can check before sending.
  let adminPlayer = null;
  async function loadListen(songId, box) {
    box.classList.add("listen-box");
    if (adminPlayer) { adminPlayer.destroy(); adminPlayer = null; }
    const { data } = await api("GET", `/api/versions/song/${songId}/compare`);
    if (!data.versions.length) { box.replaceChildren(el("p", { class: "muted" }, "Nothing to play yet.")); return; }
    const player = adminPlayer = MixPlayer.create({
      el,
      fetchJson: (path) => api("GET", path),
      streamPath: (src) => (src.kind === "reference" ? `/api/references/${src.id}/stream` : `/api/versions/${src.id}/stream`),
      peaksPath: (src) => `/api/versions/${src.id}/peaks`,
    });
    const name = (v) => `v${v.version_no}${v.label ? ` · ${v.label}` : ""} (${v.file})`;
    const mainSrc = () => { const v = data.versions.find((x) => x.id === Number(mainSel.value)) || data.versions[data.versions.length - 1]; return { kind: "version", id: v.id, duration: v.duration, label: `v${v.version_no}${v.label ? ` ${v.label}` : ""}` }; };
    const mainSel = el("select", { "aria-label": "Mix (A)", onchange: () => player.setMain(mainSrc()) },
      data.versions.map((v) => el("option", { value: v.id }, name(v))));
    mainSel.value = String(data.versions[data.versions.length - 1].id);
    const cmpSel = el("select", { "aria-label": "Compare with (B)", onchange: () => {
      if (!cmpSel.value) { player.setCompare(null); return; }
      const [k, i] = cmpSel.value.split(":");
      const id = Number(i), item = k === "r" ? data.references.find((x) => x.id === id) : data.versions.find((v) => v.id === id);
      player.setCompare({ kind: k === "r" ? "reference" : "version", id, label: k === "r" ? `Reference: ${item.label}` : `v${item.version_no}${item.label ? ` ${item.label}` : ""}` });
    } }, el("option", { value: "" }, "No comparison"),
      ...data.versions.map((v) => el("option", { value: `v:${v.id}` }, name(v))),
      ...data.references.map((r) => el("option", { value: `r:${r.id}` }, `Reference: ${r.label}`)));
    box.replaceChildren(el("div", { class: "row" }, el("label", {}, "A (your mix)", mainSel), el("label", {}, "B (compare with)", cmpSel)), player.root);
    player.setMain(mainSrc());
  }

  async function loadRefs(songId, box) {
    const { data } = await api("GET", `/api/songs/${songId}/references`);
    const add = el("div", {});
    box.replaceChildren(
      el("p", { class: "meta" }, "Reference tracks let you (and, if you share them, your clients) A/B a mix against another song. Only share references you have the right to play to others."),
      el("ul", { class: "list" }, data.length ? data.map((r) => el("li", {},
        el("span", { class: "name" }, el("strong", {}, r.label), el("br"), el("span", { class: "meta" }, `${r.file} · ${bytes(r.size)}${r.duration ? ` · ${fmt(r.duration)}` : ""} · ${r.analyzed ? "loudness measured" : "analysis pending"}`)),
        el("span", { class: "actions" },
          r.published ? pill_("Shared with clients", "in_review") : el("span", { class: "meta" }, "Private"),
          el("button", { class: "ghost small", onclick: async () => {
            if (!r.published && !confirm("Share this reference with clients who can see this song? They will be able to listen to it.")) return;
            await api("POST", `/api/references/${r.id}/publish`, { published: !r.published }); loadRefs(songId, box);
          } }, r.published ? "Stop sharing" : "Share with clients"),
          el("button", { class: "ghost small", onclick: async () => { if (confirm("Remove this reference?")) { await api("DELETE", `/api/references/${r.id}`); loadRefs(songId, box); loadListen(songId, $("view").querySelector(".listen-box") || el("div", {})); } } }, "Remove"))))
        : [el("li", {}, el("span", { class: "muted" }, "No reference tracks."))]),
      el("button", { class: "ghost small", onclick: () => {
        add.replaceChildren(filePicker(async (path) => {
          const name = path.split("/").pop().replace(/\.[^.]+$/, "");
          const x = await api("POST", `/api/songs/${songId}/references`, { dropbox_path: path, label: name.slice(0, 80) });
          flash(x.ok ? "Reference added." : (x.data && x.data.detail) || "Could not add that file.");
          loadRefs(songId, box); loadListen(songId, $("view").querySelector(".listen-box") || el("div", {}));
        }));
      } }, "Add a reference from Dropbox"), add);
  }

  const pill_ = (text, state) => el("span", { class: `pill ${state}` }, text);
  const fmt = (s) => { s = Math.max(0, Math.floor(s || 0)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

  // ---------------------------------------------------------------- notifications
  async function viewNotifications() {
    loading();
    const { data } = await api("GET", "/api/notifications");
    const target = (n) => (n.song_id ? `#/song/${n.song_id}` : n.project_id ? `#/project/${n.project_id}` : null);
    setView(
      el("header", { class: "pagehead" }, el("div", {}, el("span", { class: "eyebrow" }, data.unread ? `${data.unread} unread` : "All caught up"), el("h1", {}, "Notifications")),
        data.unread ? el("button", { class: "ghost small", onclick: async () => { await api("POST", "/api/notifications/read"); viewNotifications(); refreshBadge(); } }, "Mark all as read") : null),
      el("ul", { class: "list" }, data.items.length ? data.items.map((n) => el("li", { class: n.unread ? "unseen" : "", onclick: n.unread ? async (e) => { e.currentTarget.classList.remove("unseen"); await api("POST", `/api/notifications/${n.id}/read`); refreshBadge(); } : null },
        el("span", { class: "name" }, target(n) ? link(target(n), el("strong", {}, n.title)) : el("strong", {}, n.title), n.body ? el("br") : null, el("span", { class: "meta" }, n.body)),
        el("span", { class: "meta" }, ago(n.created_at)))) : [el("li", {}, el("span", { class: "muted" }, "No notifications."))]),
    );
  }

  // ---------------------------------------------------------------- settings
  async function viewSettings() {
    loading();
    const [{ data: tpl }, { data: dbx }] = await Promise.all([api("GET", "/api/settings/checklist-template"), api("GET", "/api/dropbox/status")]);
    const area = el("textarea", {}, tpl.items.join("\n"));
    const { data: priv } = await api("GET", "/api/settings/privacy");
    const { data: sys } = await api("GET", "/api/settings/system");
    const contact = el("input", { value: priv.contact, maxlength: "200", placeholder: "Contact email or address for privacy requests" });
    setView(
      el("header", { class: "pagehead" }, el("div", {}, el("span", { class: "eyebrow" }, "Studio"), el("h1", {}, "Settings"))),
      el("h2", {}, "System health"),
      el("p", { class: "meta" }, "MixLedger checks itself and warns you here and in notifications. Nothing to do while everything is green."),
      el("ul", { class: "list" }, sys.checks.map((c) => el("li", {},
        el("span", { class: "name" }, el("strong", {}, c.label), el("br"), el("span", { class: c.ok ? "meta" : "meta err" }, c.detail)),
        el("span", { class: "actions" }, pill_(c.ok ? "OK" : "Needs attention", c.ok ? "approved" : "revision"))))),
      el("h2", {}, "Privacy contact"),
      el("p", { class: "meta" }, "Shown to clients on the privacy page. Have the privacy notice text reviewed before relying on it (it is a template, not legal advice)."),
      contact, el("button", { onclick: async () => {
        const x = await api("PUT", "/api/settings/privacy", { contact: contact.value });
        flash(x.ok ? "Privacy contact saved." : "Could not save.");
      } }, "Save contact"),
      el("h2", {}, "Default checklist"),
      el("p", { class: "meta" }, "One item per line. Applied to songs detected from now on; existing songs keep their own checklist."),
      area, el("button", { onclick: async () => {
        const x = await api("PUT", "/api/settings/checklist-template", { items: area.value.split("\n") });
        flash(x.ok ? "Default checklist saved." : "Could not save.");
      } }, "Save"),
      el("h2", {}, "Dropbox"),
      dbx.connected ? el("div", {}, el("p", {}, `Connected as ${dbx.account}.`), el("button", { class: "ghost", onclick: async () => {
        if (!confirm("Disconnect Dropbox? Watching stops; nothing is deleted in Dropbox.")) return;
        await api("POST", "/api/dropbox/disconnect"); viewSettings();
      } }, "Disconnect Dropbox")) : el("p", { class: "muted" }, "Not connected. Use the Projects page to connect."),
    );
  }

  // ---------------------------------------------------------------- router
  // ---------------------------------------------------------------- first setup
  async function viewOnboarding() {
    const [dbx, projects, privacy] = await Promise.all([api("GET", "/api/dropbox/status"), api("GET", "/api/projects"), api("GET", "/api/settings/privacy")]);
    const connected = !!(dbx.data && dbx.data.connected), configured = !dbx.data || dbx.data.configured !== false;
    const plist = projects.data || [];
    let linked = false;
    if (plist.length) { const l = await api("GET", `/api/projects/${plist[0].id}/links`); linked = !!(l.data && l.data.length); }
    const contact = !!(privacy.data && privacy.data.contact);
    const steps = [
      { done: connected, title: "Connect Dropbox", text: "MixLedger reads your mixes from Dropbox. It never changes or deletes anything there.",
        action: configured ? el("button", { onclick: async () => { const r = await api("POST", "/api/dropbox/connect"); if (r.ok) window.location.href = r.data.url; else flash("Could not start the Dropbox connection."); } }, dbx.data && dbx.data.needs_reauth ? "Reconnect Dropbox" : "Connect Dropbox")
          : el("p", { class: "err" }, "Dropbox app credentials are not set on the server.") },
      { done: plist.length > 0, title: "Pick a client's shared folder", text: "Choose the Dropbox folder that holds one client's project. Songs appear from its subfolders. The first sync does not flag existing files as new.",
        action: el("a", { class: "btn", href: "#/projects" }, "Choose a folder") },
      { done: linked, title: "Invite your client", text: "Create a private link for them. They listen, comment on the exact second, and approve or ask for changes. No account needed.",
        action: plist.length ? el("a", { class: "btn", href: `#/project/${plist[0].id}` }, "Create a client link") : null },
      { done: contact, title: "Add your privacy contact", text: "Clients see this on the public privacy notice. It is where they send data requests.",
        action: el("a", { class: "btn", href: "#/settings" }, "Open settings") },
    ];
    const current = steps.findIndex((x) => !x.done);
    setView(
      el("header", { class: "pagehead" }, el("div", {}, el("span", { class: "eyebrow" }, "First setup"),
        el("h1", {}, "Welcome to ", el("em", {}, "MixLedger.")),
        el("p", { class: "lead" }, "Four short steps and your first client can listen. Each one takes a minute."))),
      el("ol", { class: "wizard" }, steps.map((x, i) => el("li", { class: `wstep ${x.done ? "done" : i === current ? "current" : "later"}`, "aria-current": i === current ? "step" : null },
        el("span", { class: "num", "aria-hidden": "true" }, x.done ? "✓" : String(i + 1)),
        el("div", { class: "body" }, el("strong", {}, x.title, x.done ? el("span", { class: "meta" }, " · done") : null), el("p", { class: "meta" }, x.text), i === current || x.done ? null : null,
          !x.done && i === current ? x.action : null)))),
      current === -1 ? el("a", { class: "btn", href: "#/projects" }, "Go to projects") : null);
  }

  // ---------------------------------------------------------------- journal
  const clock = (iso) => {
    const d = new Date(iso), t = new Date();
    const time = d.toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit" });
    if (d.toDateString() === t.toDateString()) return time;
    return d.toLocaleDateString("en-US", { month: "short", day: "numeric" });
  };
  const dayLabel = (iso) => {
    const d = new Date(iso), t = new Date(), y = new Date(Date.now() - 864e5);
    if (d.toDateString() === t.toDateString()) return "Today";
    if (d.toDateString() === y.toDateString()) return "Yesterday";
    return d.toLocaleDateString("en-US", { weekday: "long", month: "long", day: "numeric" });
  };
  const eventRow = (e) => el("li", { class: `event ${e.kind}` },
    el("span", { class: "mono when" }, clock(e.at)),
    el("span", { class: "what" },
      el("a", { href: e.song_id ? `#/song/${e.song_id}` : `#/project/${e.project_id}` }, el("strong", {}, e.who), ` ${e.text}`),
      e.detail ? el("span", { class: "quote" }, e.detail) : null,
      el("span", { class: "meta" }, e.project)));

  async function viewJournal() {
    loading();
    let kind = "", q = "";
    const list = el("div", {});
    const box = el("input", { type: "search", placeholder: "Search the journal", "aria-label": "Search the journal", maxlength: "100" });
    const chips = el("div", { class: "chips", role: "group", "aria-label": "Filter" });
    const paint = async () => {
      const r = await api("GET", `/api/journal?limit=150${kind ? `&kind=${kind}` : ""}${q ? `&q=${encodeURIComponent(q)}` : ""}`);
      const events = r.data || [];
      const days = [];
      for (const e of events) {
        const label = dayLabel(e.at);
        if (!days.length || days[days.length - 1].label !== label) days.push({ label, items: [] });
        days[days.length - 1].items.push(e);
      }
      list.replaceChildren(...(days.length ? days.map((d) => el("section", {}, el("h2", { class: "eyebrow" }, d.label),
        el("ol", { class: "events" }, d.items.map(eventRow)))) : [el("p", { class: "muted" }, "Nothing to show yet. Comments, decisions, published mixes and Dropbox changes appear here.")]));
    };
    for (const [k, label] of [["", "All"], ["comment", "Comments"], ["decision", "Decisions"], ["published", "Published"], ["files", "Dropbox"]]) {
      const b = el("button", { type: "button", class: "chip", "aria-pressed": String(k === kind), onclick: () => {
        kind = k; chips.querySelectorAll(".chip").forEach((c) => c.setAttribute("aria-pressed", String(c === b))); paint();
      } }, label);
      chips.append(b);
    }
    let timer;
    box.addEventListener("input", () => { clearTimeout(timer); timer = setTimeout(() => { q = box.value; paint(); }, 250); });
    setView(el("header", { class: "pagehead" }, el("div", {}, el("span", { class: "eyebrow" }, "Everything that happened"), el("h1", {}, "Session journal"))),
      el("div", { class: "filters" }, box, chips), list);
    await paint();
  }

  // ---------------------------------------------------------------- global search (Ctrl/Cmd+K, or "/")
  function openSearch() {
    if (document.getElementById("searchdlg")) return;
    const input = el("input", { type: "search", placeholder: "Search songs, projects and comments", "aria-label": "Search", maxlength: "100", autocomplete: "off" });
    const results = el("ul", { class: "results", role: "listbox", "aria-label": "Results" });
    const dlg = el("div", { id: "searchdlg", class: "searchdlg", role: "dialog", "aria-modal": "true", "aria-label": "Search" },
      el("div", { class: "panel" }, input, results, el("p", { class: "meta" }, "Enter opens the first result. Esc closes.")));
    const close = () => { dlg.remove(); document.removeEventListener("keydown", onKey, true); };
    const go = (href) => { close(); location.hash = href; };
    let hits = [], sel = 0, seq = 0, timer;
    const paint = () => results.replaceChildren(...(hits.length ? hits.map((h, i) => el("li", { role: "option", "aria-selected": String(i === sel) },
      el("a", { href: h.href, onclick: (e) => { e.preventDefault(); go(h.href); } }, el("span", { class: "kind" }, h.type), el("span", { class: "t" }, el("strong", {}, h.title), el("br"), el("span", { class: "meta" }, h.sub)))))
      : [el("li", { class: "meta empty" }, input.value.trim().length < 2 ? "Type at least two letters." : "No results.")]));
    const onKey = (e) => {
      if (e.key === "Escape") { e.preventDefault(); close(); }
      else if (e.key === "ArrowDown" || e.key === "ArrowUp") { e.preventDefault(); if (hits.length) { sel = (sel + (e.key === "ArrowDown" ? 1 : hits.length - 1)) % hits.length; paint(); } }
      else if (e.key === "Enter" && hits[sel]) { e.preventDefault(); go(hits[sel].href); }
    };
    input.addEventListener("input", () => {
      clearTimeout(timer);
      timer = setTimeout(async () => {
        const my = ++seq, v = input.value.trim();
        const r = v.length < 2 ? { data: [] } : await api("GET", `/api/search?q=${encodeURIComponent(v)}`);
        if (my !== seq) return;
        hits = r.data || []; sel = 0; paint();
      }, 180);
    });
    dlg.addEventListener("click", (e) => { if (e.target === dlg) close(); });
    document.addEventListener("keydown", onKey, true);
    document.body.append(dlg); paint(); input.focus();
  }
  document.addEventListener("keydown", (e) => {
    if ($("app").hidden) return;
    const typing = /^(INPUT|TEXTAREA|SELECT)$/.test(document.activeElement && document.activeElement.tagName);
    if (((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") || (e.key === "/" && !typing)) { e.preventDefault(); openSearch(); }
  });
  document.addEventListener("click", (e) => { if (e.target.closest && e.target.closest("[data-search]")) openSearch(); });
  if (/Mac|iPhone|iPad/.test(navigator.platform || navigator.userAgent)) document.querySelectorAll(".searchbtn kbd").forEach((k) => { k.textContent = "⌘K"; });

  const routes = [
    [/^#\/?$/, "dashboard", viewDashboard],
    [/^#\/projects$/, "projects", viewProjects],
    [/^#\/project\/(\d+)$/, "projects", (m) => viewProject(m[1])],
    [/^#\/song\/(\d+)$/, "projects", (m) => viewSong(m[1])],
    [/^#\/journal$/, "journal", viewJournal],
    [/^#\/setup$/, "dashboard", viewOnboarding],
    [/^#\/notifications$/, "notifications", viewNotifications],
    [/^#\/settings$/, "settings", viewSettings],
  ];

  function route() {
    $("view").scrollTop = 0; window.scrollTo(0, 0); // on phones #view is the scroller; on desktop the window is
    const hash = location.hash || "#/";
    for (const [re, nav, fn] of routes) {
      const m = hash.match(re);
      if (m) {
        document.querySelectorAll("[data-nav]").forEach((a) => a.classList.toggle("active", a.dataset.nav === nav));
        fn(m);
        return;
      }
    }
    location.hash = "#/";
  }

  async function refreshBadge() {
    const { ok, data } = await api("GET", "/api/notifications?limit=1");
    if (!ok) return;
    $("badge").hidden = !data.unread;
    $("badge").textContent = data.unread;
  }

  function showSignin() { $("signin").hidden = false; $("app").hidden = true; }

  async function start() {
    const res = await fetch("/api/auth/me", { credentials: "same-origin" });
    if (!res.ok) { showSignin(); return; }
    const me = await res.json();
    csrf = me.csrf;
    $("signin").hidden = true; $("app").hidden = false;
    $("who").textContent = me.username;
    const flag = new URLSearchParams(location.search).get("dropbox");
    if (flag) {
      flash({ connected: "Dropbox connected.", denied: "Dropbox connection was cancelled.", error: "Dropbox connection failed. Try again." }[flag] || "");
      history.replaceState(null, "", "/#/projects");
    }
    refreshBadge();
    route();
  }

  window.addEventListener("hashchange", route);
  setInterval(() => { if (!$("app").hidden) refreshBadge(); }, 60000);

  $("login-form").addEventListener("submit", async (event) => {
    event.preventDefault();
    $("error").textContent = "";
    const res = await fetch("/api/auth/login", {
      method: "POST", credentials: "same-origin", headers: { "Content-Type": "application/json" },
      body: JSON.stringify(Object.fromEntries(new FormData(event.target))),
    });
    if (res.ok) { event.target.reset(); await start(); }
    else if (res.status === 429) $("error").textContent = "Too many attempts. Try again later.";
    else $("error").textContent = "Invalid credentials.";
  });

  for (const id of ["logout", "logout-m"]) $(id).addEventListener("click", async () => { await api("POST", "/api/auth/logout"); showSignin(); });

  start();
})();
