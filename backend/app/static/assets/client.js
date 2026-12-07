"use strict";
(() => {
  const $ = (id) => document.getElementById(id);
  let csrf = "";
  let me = null;
  let current = null; // state of the open player

  // All dynamic text goes through textContent / append(string); never innerHTML.
  function el(tag, attrs = {}, ...children) {
    const node = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) {
      if (v === false || v == null) continue;
      if (k === "class") node.className = v;
      else if (k.startsWith("on")) node.addEventListener(k.slice(2), v);
      else if (k === "value") node.value = v;
      else node.setAttribute(k, v);
    }
    for (const c of children.flat()) if (c != null && c !== false) node.append(c);
    return node;
  }

  async function api(method, path, body) {
    const opts = { method, credentials: "same-origin", headers: {} };
    if (method !== "GET") opts.headers["X-CSRF-Token"] = csrf;
    if (body !== undefined) { opts.headers["Content-Type"] = "application/json"; opts.body = JSON.stringify(body); }
    const res = await fetch(path, opts);
    let data = null;
    try { data = await res.json(); } catch (_) { /* empty body */ }
    return { ok: res.ok, status: res.status, data };
  }

  let flashTimer;
  function flash(message) {
    $("flash").textContent = message || "";
    clearTimeout(flashTimer);
    if (message) flashTimer = setTimeout(() => { $("flash").textContent = ""; }, 6000);
  }

  const setView = (...nodes) => $("view").replaceChildren(...nodes.flat().filter((n) => n != null && n !== false));
  const pill = (text, state) => el("span", { class: `pill ${state}` }, text);
  const fmt = (s) => { s = Math.max(0, Math.floor(s || 0)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

  // ------------------------------------------------------------ name prompt
  function viewName() {
    const input = el("input", { maxlength: "40", required: "", autocomplete: "nickname", placeholder: "Your name" });
    const form = el("form", { class: "card narrow", onsubmit: async (e) => {
      e.preventDefault();
      const r = await api("POST", "/api/client/identify", { name: input.value });
      if (r.ok) { me.name = r.data.name; $("who").textContent = me.name; route(); } else flash("Please enter a name.");
    } },
      el("h3", {}, "Welcome"),
      el("p", { class: "muted" }, `You've been invited to review mixes for “${me.project}”. Enter your name so your comments are labeled.`),
      el("label", {}, "Your name", input), el("button", { type: "submit" }, "Continue"),
      el("p", { class: "meta" }, "Your name and comments are visible to the engineer only. See the privacy notice above."));
    setView(form);
    input.focus();
  }

  // ------------------------------------------------------------ song list
  async function viewSongs() {
    const r = await api("GET", "/api/client/songs");
    const list = r.data || [];
    setView(
      el("h2", {}, "Songs ready for you"),
      list.length ? el("div", { class: "grid" }, list.map((s) => el("a", { class: "tile", href: `#/song/${s.id}` },
        el("strong", {}, s.name), el("br"), pill(s.status, s.state))))
        : el("p", { class: "muted" }, "Nothing has been shared with you yet. Check back soon."),
      footer(),
    );
  }

  function footer() {
    return el("div", { class: "footer meta" },
      el("button", { class: "ghost small", onclick: async () => {
        if (!confirm("Delete your name, comments and approvals now? This cannot be undone and ends your access on this device.")) return;
        await api("POST", "/api/client/forget");
        setView(el("div", { class: "card narrow" }, el("h3", {}, "Your data was deleted"), el("p", { class: "muted" }, "You can close this page. Open your link again if you want to take part again.")));
      } }, "Delete my data"));
  }

  // ------------------------------------------------------------ player
  const versionLabel = (v) => `Version ${v.version_no}${v.label ? ` · ${v.label}` : ""}`;

  async function viewSong(id) {
    stopPlayer();
    const r = await api("GET", `/api/client/songs/${id}`);
    if (!r.ok) { setView(el("p", { class: "err" }, "This song is not available."), el("a", { href: "#/" }, "Back")); return; }
    const song = r.data;
    const st = current = { song, version: null, comments: [], list: el("div", {}), player: null };

    st.player = MixPlayer.create({
      el,
      fetchJson: (path) => api("GET", path),
      streamPath: (src) => (src.kind === "reference" ? `/api/client/references/${src.id}/stream` : `/api/client/versions/${src.id}/stream`),
      peaksPath: (src) => `/api/client/versions/${src.id}/peaks`,
      markers: () => st.comments.filter((c) => !c.parent_id).map((c) => c.at),
    });

    const versionSelect = el("select", { "aria-label": "Version", onchange: (e) => selectVersion(Number(e.target.value)) },
      song.versions.map((v) => el("option", { value: v.id }, versionLabel(v))));
    versionSelect.value = String(song.latest_version_id);
    const noteBox = el("div", {});

    const compareSelect = el("select", { "aria-label": "Compare with", onchange: () => applyCompare() });
    const refreshCompareOptions = () => {
      compareSelect.replaceChildren(el("option", { value: "" }, "No comparison"),
        ...song.versions.filter((v) => v.id !== st.version.id).map((v) => el("option", { value: `v:${v.id}` }, versionLabel(v))),
        ...song.references.map((x) => el("option", { value: `r:${x.id}` }, `Reference: ${x.label}`)));
    };
    async function applyCompare() {
      const val = compareSelect.value;
      if (!val) { await st.player.setCompare(null); return; }
      const [kind, rawId] = val.split(":");
      const isRef = kind === "r", id = Number(rawId);
      const src = isRef ? song.references.find((x) => x.id === id) : song.versions.find((v) => v.id === id);
      await st.player.setCompare({ kind: isRef ? "reference" : "version", id, label: isRef ? `Reference: ${src.label}` : shortName(src) });
    }

    const commentBox = el("textarea", { maxlength: "2000", placeholder: "Your feedback at the current position…", "aria-label": "Comment" });
    const stamp = el("span", { class: "meta" }, "Comment at 0:00");
    st.player.root.addEventListener("click", () => { stamp.textContent = `Comment at ${MixPlayer.fmt(st.player.time())}`; });
    const timer = setInterval(() => { stamp.textContent = `Comment at ${MixPlayer.fmt(st.player.time())}`; }, 500);
    st.timer = timer;
    const note = el("input", { maxlength: "1000", placeholder: "Optional note with your decision", "aria-label": "Note" });

    st.refresh = () => { refreshCompareOptions(); };
    setView(
      el("a", { href: "#/" }, "← All songs"),
      el("div", { class: "row" }, el("h3", {}, song.name), pill(song.status, song.state)),
      el("div", { class: "row" }, el("label", {}, "Version", versionSelect),
        song.references.length || song.versions.length > 1 ? el("label", {}, "Compare with", compareSelect) : null),
      noteBox,
      st.player.root,
      el("h2", {}, "Feedback"),
      commentBox,
      el("div", { class: "row" }, el("button", { onclick: async () => {
        const body = commentBox.value.trim();
        if (!body) return;
        const x = await api("POST", `/api/client/versions/${st.version.id}/comments`, { at: st.player.time(), body });
        if (x.ok) { commentBox.value = ""; await loadComments(); } else flash((x.data && x.data.detail) || "Could not post your comment.");
      } }, "Add comment"), stamp),
      st.list,
      el("h2", {}, "Your decision"),
      el("p", { class: "meta" }, "Decisions apply to the latest version."),
      el("div", { class: "decision" }, note,
        el("button", { class: "good", onclick: () => decide("approve", note.value) }, "Approve this mix"),
        el("button", { class: "warn", onclick: () => decide("request-changes", note.value) }, "Request changes")),
      footer(),
    );
    st.noteBox = noteBox;
    await selectVersion(song.latest_version_id);
  }

  const shortName = (v) => `v${v.version_no}${v.label ? ` ${v.label}` : ""}`;

  async function selectVersion(versionId) {
    const st = current;
    st.version = st.song.versions.find((v) => v.id === versionId);
    st.noteBox.replaceChildren(...(st.version.note ? [el("div", { class: "vnote" }, st.version.note)] : []));
    st.refresh();
    await Promise.all([st.player.setMain({ kind: "version", id: st.version.id, duration: st.version.duration, label: shortName(st.version) }), loadComments()]);
  }

  function stopPlayer() {
    if (!current) return;
    clearInterval(current.timer);
    current.player.destroy();
    current = null;
  }

  async function loadComments() {
    const st = current;
    const r = await api("GET", `/api/client/versions/${st.version.id}/comments`);
    st.comments = r.ok ? r.data : [];
    const top = st.comments.filter((c) => !c.parent_id);
    st.list.replaceChildren(...(top.length ? top.flatMap((c) => [renderComment(c, false), ...st.comments.filter((x) => x.parent_id === c.id).map((x) => renderComment(x, true))])
      : [el("p", { class: "muted" }, "No comments yet.")]));
    st.player.redraw();
  }

  function renderComment(c, reply) {
    return el("div", { class: `cmt ${reply ? "reply" : ""} ${c.resolved ? "resolved" : ""}` },
      el("div", { class: "head" },
        reply ? null : el("button", { class: "stamp", onclick: () => current.player.seek(c.at) }, fmt(c.at)),
        el("strong", {}, c.engineer ? "Engineer" : c.author), c.resolved ? el("span", {}, "· done") : null,
        c.mine ? el("button", { class: "ghost small", onclick: async () => { await api("DELETE", `/api/client/comments/${c.id}`); loadComments(); } }, "Delete") : null),
      el("div", { class: "body" }, c.body));
  }

  async function decide(kind, noteText) {
    const st = current;
    const label = kind === "approve" ? "Approve this mix?" : "Send this mix back with a request for changes?";
    if (!confirm(label)) return;
    const r = await api("POST", `/api/client/songs/${st.song.id}/${kind}`, { version_id: st.song.latest_version_id, note: noteText });
    if (r.ok) { flash(kind === "approve" ? "Thank you! The mix is approved." : "Thanks, your request was sent."); viewSong(st.song.id); }
    else flash((r.data && r.data.detail) || "Could not save your decision.");
  }

  // ------------------------------------------------------------ router
  function route() {
    if (!me) return;
    if (!me.name) { viewName(); return; }
    const m = (location.hash || "#/").match(/^#\/song\/(\d+)$/);
    if (m) viewSong(m[1]); else { stopPlayer(); viewSongs(); }
  }

  async function start() {
    const r = await api("GET", "/api/client/me");
    if (!r.ok) {
      setView(el("div", { class: "card narrow" }, el("h3", {}, "Link not valid"),
        el("p", {}, "Your session has ended, or the link was turned off or has expired."),
        el("p", { class: "muted" }, "Open your private link again, or ask for a new one.")));
      return;
    }
    me = r.data; csrf = me.csrf;
    $("project").textContent = me.project;
    $("who").textContent = me.name || "";
    route();
  }

  window.addEventListener("hashchange", route);
  start();
})();
