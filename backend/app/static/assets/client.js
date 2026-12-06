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

  const setView = (...nodes) => $("view").replaceChildren(...nodes);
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
  async function viewSong(id) {
    stopPlayer();
    const r = await api("GET", `/api/client/songs/${id}`);
    if (!r.ok) { setView(el("p", { class: "err" }, "This song is not available."), el("a", { href: "#/" }, "Back")); return; }
    const song = r.data;
    const st = current = {
      song, version: null, peaks: null, duration: 0, comments: [], timer: null, audio: new Audio(),
      canvas: el("canvas", { "aria-label": "Waveform. Click to seek." }), hint: el("div", { class: "hint" }),
      time: el("span", { class: "time" }, "0:00 / 0:00"), playBtn: null, list: el("div", {}), decision: el("div", {}),
      refreshedLink: false,
    };
    st.audio.preload = "metadata";
    st.audio.addEventListener("timeupdate", () => { st.time.textContent = `${fmt(st.audio.currentTime)} / ${fmt(totalDuration())}`; draw(); });
    st.audio.addEventListener("ended", () => { st.playBtn.textContent = "▶"; });
    st.audio.addEventListener("error", async () => {
      // Dropbox links expire after ~4 hours: fetch a fresh one once and resume.
      if (!st.version || st.refreshedLink) return;
      st.refreshedLink = true;
      const at = st.audio.currentTime;
      await loadAudio(); st.audio.currentTime = at;
    });
    st.canvas.addEventListener("click", (e) => {
      const rect = st.canvas.getBoundingClientRect();
      const d = totalDuration();
      if (d) { st.audio.currentTime = ((e.clientX - rect.left) / rect.width) * d; draw(); }
    });
    window.addEventListener("resize", draw);

    st.playBtn = el("button", { class: "play", "aria-label": "Play or pause", onclick: () => {
      if (st.audio.paused) { st.audio.play(); st.playBtn.textContent = "❚❚"; } else { st.audio.pause(); st.playBtn.textContent = "▶"; }
    } }, "▶");

    const select = el("select", { "aria-label": "Version", onchange: (e) => selectVersion(Number(e.target.value)) },
      song.versions.map((v) => el("option", { value: v.id }, `Version ${v.version_no} (${v.file})`)));
    select.value = String(song.latest_version_id);

    const commentBox = el("textarea", { maxlength: "2000", placeholder: "Your feedback at the current position…", "aria-label": "Comment" });
    const stampLabel = el("span", { class: "meta" }, "");
    st.audio.addEventListener("timeupdate", () => { stampLabel.textContent = `Comment at ${fmt(st.audio.currentTime)}`; });
    stampLabel.textContent = "Comment at 0:00";
    const note = el("input", { maxlength: "1000", placeholder: "Optional note with your decision", "aria-label": "Note" });

    setView(
      el("a", { href: "#/" }, "← All songs"),
      el("div", { class: "row" }, el("h3", {}, song.name), pill(song.status, song.state)),
      el("div", { class: "row" }, el("label", {}, "Version", select)),
      el("div", { class: "wave" }, st.canvas, st.hint),
      el("div", { class: "player" }, st.playBtn, st.time),
      el("h2", {}, "Feedback"),
      commentBox,
      el("div", { class: "row" }, el("button", { onclick: async () => {
        const body = commentBox.value.trim();
        if (!body) return;
        const x = await api("POST", `/api/client/versions/${st.version.id}/comments`, { at: st.audio.currentTime, body });
        if (x.ok) { commentBox.value = ""; await loadComments(); } else flash((x.data && x.data.detail) || "Could not post your comment.");
      } }, "Add comment"), stampLabel),
      st.list,
      el("h2", {}, "Your decision"),
      el("p", { class: "meta" }, "Decisions apply to the latest version."),
      el("div", { class: "decision" }, note,
        el("button", { class: "good", onclick: () => decide("approve", note.value) }, "Approve this mix"),
        el("button", { class: "warn", onclick: () => decide("request-changes", note.value) }, "Request changes")),
      footer(),
    );
    await selectVersion(song.latest_version_id);
  }

  function totalDuration() { return (current && (current.audio.duration && isFinite(current.audio.duration) ? current.audio.duration : current.duration)) || 0; }

  function stopPlayer() {
    if (!current) return;
    current.audio.pause(); current.audio.removeAttribute("src"); current.audio.load();
    clearInterval(current.timer);
    window.removeEventListener("resize", draw);
    current = null;
  }

  async function loadAudio() {
    const st = current;
    const r = await api("GET", `/api/client/versions/${st.version.id}/stream`);
    if (r.ok) st.audio.src = r.data.url; else flash("The audio is temporarily unavailable. Please try again in a moment.");
  }

  async function selectVersion(versionId) {
    const st = current;
    st.audio.pause(); st.playBtn.textContent = "▶";
    st.version = st.song.versions.find((v) => v.id === versionId);
    st.peaks = null; st.duration = st.version.duration || 0; st.refreshedLink = false;
    st.hint.textContent = "Preparing waveform…";
    await Promise.all([loadAudio(), loadComments(), loadPeaks(0)]);
  }

  async function loadPeaks(attempt) {
    const st = current;
    if (!st) return;
    const vid = st.version.id;
    const r = await api("GET", `/api/client/versions/${vid}/peaks`);
    if (!current || current.version.id !== vid) return;
    if (r.ok && r.data.ready) {
      st.peaks = r.data.peaks; st.duration = r.data.duration; st.hint.textContent = "";
      draw();
    } else if (attempt < 20) {
      st.hint.textContent = "Preparing waveform… you can already press play.";
      draw();
      st.timer = setTimeout(() => loadPeaks(attempt + 1), 8000);
    }
  }

  function draw() {
    const st = current;
    if (!st) return;
    const c = st.canvas, ratio = window.devicePixelRatio || 1;
    const w = Math.max(10, Math.floor(c.clientWidth * ratio)), h = Math.floor(120 * ratio);
    if (c.width !== w) c.width = w;
    if (c.height !== h) c.height = h;
    const g = c.getContext("2d");
    g.clearRect(0, 0, w, h);
    const d = totalDuration();
    const progress = d ? st.audio.currentTime / d : 0;
    const mid = h / 2;
    if (st.peaks && st.peaks.length) {
      const n = st.peaks.length, bar = w / n;
      for (let i = 0; i < n; i++) {
        const amp = Math.max(1, st.peaks[i] * (h * 0.46));
        g.fillStyle = i / n <= progress ? "#ffb02e" : "#4a4f5b";
        g.fillRect(i * bar, mid - amp, Math.max(1, bar - 1), amp * 2);
      }
    } else {
      g.fillStyle = "#2a2d35"; g.fillRect(0, mid - 1, w, 2);
      g.fillStyle = "#ffb02e"; g.fillRect(0, mid - 1, w * progress, 2);
    }
    if (d) {
      g.fillStyle = "#ffffff";
      for (const cm of st.comments) if (!cm.parent_id) g.fillRect(Math.min(w - 2, (cm.at / d) * w), 0, 2 * ratio, 10 * ratio);
      g.fillRect(progress * w, 0, 2 * ratio, h);
    }
  }

  async function loadComments() {
    const st = current;
    const r = await api("GET", `/api/client/versions/${st.version.id}/comments`);
    st.comments = r.ok ? r.data : [];
    const top = st.comments.filter((c) => !c.parent_id);
    st.list.replaceChildren(...(top.length ? top.flatMap((c) => [renderComment(c, false), ...st.comments.filter((x) => x.parent_id === c.id).map((x) => renderComment(x, true))])
      : [el("p", { class: "muted" }, "No comments yet.")]));
    draw();
  }

  function renderComment(c, reply) {
    return el("div", { class: `cmt ${reply ? "reply" : ""} ${c.resolved ? "resolved" : ""}` },
      el("div", { class: "head" },
        reply ? null : el("button", { class: "stamp", onclick: () => { current.audio.currentTime = c.at; draw(); } }, fmt(c.at)),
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
