"use strict";
(async () => {
  const $ = (id) => document.getElementById(id);
  let csrf = "";
  let pickerPath = "";

  // All dynamic text goes through textContent; never innerHTML (file names come from third parties).
  function el(tag, attrs = {}, ...children) {
    const node = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) {
      if (k === "class") node.className = v;
      else if (k.startsWith("on")) node.addEventListener(k.slice(2), v);
      else node.setAttribute(k, v);
    }
    for (const c of children) node.append(c);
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
    return { ok: res.ok, status: res.status, data };
  }

  function flash(message) { $("flash").textContent = message || ""; }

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

  async function loadDropbox() {
    const { data } = await api("GET", "/api/dropbox/status");
    const box = $("dropbox-box");
    box.replaceChildren();
    $("projects-section").hidden = !data.connected;
    if (!data.configured) {
      box.append(el("p", { class: "err" }, "Dropbox app credentials are not configured on the server."));
    } else if (data.connected) {
      box.append(
        el("p", {}, `Connected as ${data.account}. `),
        el("button", { class: "ghost small", onclick: disconnect }, "Disconnect"),
      );
    } else {
      if (data.needs_reauth) box.append(el("p", { class: "err" }, "Dropbox access expired or was revoked."));
      box.append(el("button", { onclick: connect }, data.needs_reauth ? "Reconnect Dropbox" : "Connect Dropbox"));
    }
    if (data.connected) { await loadProjects(); await loadActivity(); }
  }

  async function connect() {
    const { ok, data } = await api("POST", "/api/dropbox/connect");
    if (ok) window.location.href = data.url;
    else flash("Could not start the Dropbox connection.");
  }

  async function disconnect() {
    if (!confirm("Disconnect Dropbox? Watching stops; nothing is deleted in Dropbox.")) return;
    await api("POST", "/api/dropbox/disconnect");
    await loadDropbox();
  }

  async function loadProjects() {
    const { data } = await api("GET", "/api/projects");
    const list = $("projects");
    list.replaceChildren();
    if (!data.length) list.append(el("li", {}, el("span", { class: "muted" }, "No projects yet.")));
    for (const p of data) {
      const status = p.last_error
        ? el("span", { class: "meta err" }, p.last_error)
        : el("span", { class: "meta" }, p.baselined ? `${p.file_count} files, synced ${ago(p.last_synced_at)}` : "First sync pending…");
      list.append(
        el("li", { class: p.unseen ? "unseen" : "" },
          el("span", { class: "name" }, el("strong", {}, p.name), el("br"), el("span", { class: "meta" }, p.dropbox_path), el("br"), status),
          el("span", { class: "actions" },
            el("button", { class: "ghost small", onclick: async () => { await api("POST", `/api/projects/${p.id}/sync`); flash("Sync queued."); setTimeout(loadDropbox, 4000); } }, "Sync"),
            el("button", { class: "ghost small", onclick: async () => {
              if (!confirm(`Stop watching "${p.name}"? Its history in MixLedger is deleted. Dropbox is untouched.`)) return;
              await api("DELETE", `/api/projects/${p.id}`); await loadDropbox();
            } }, "Remove"),
          )),
      );
    }
  }

  async function loadActivity() {
    const { data } = await api("GET", "/api/activity?limit=100");
    const list = $("activity");
    list.replaceChildren();
    if (!data.length) list.append(el("li", {}, el("span", { class: "muted" }, "No changes detected yet.")));
    for (const e of data) {
      list.append(
        el("li", { class: e.unseen ? "unseen" : "" },
          el("span", { class: "name" },
            el("span", { class: `tag ${e.kind}` }, e.kind), e.path_display, el("br"),
            el("span", { class: "meta" }, `${e.project} · ${bytes(e.size)}`)),
          el("span", { class: "meta" }, ago(e.at))),
      );
    }
  }

  async function openPicker(path) {
    const { ok, data } = await api("GET", `/api/dropbox/folders?path=${encodeURIComponent(path)}`);
    if (!ok) { flash((data && data.detail) || "Could not list Dropbox folders."); return; }
    pickerPath = path;
    $("picker").hidden = false;
    $("picker-path").textContent = path || "/";
    $("picker-choose").disabled = !path;
    const list = $("picker-list");
    list.replaceChildren();
    if (!data.folders.length) list.append(el("li", {}, el("span", { class: "muted" }, "No subfolders.")));
    for (const f of data.folders) {
      list.append(el("li", {}, el("span", { class: "name" }, f.name), el("button", { class: "ghost small", onclick: () => openPicker(f.path) }, "Open")));
    }
  }

  $("add-project").addEventListener("click", () => openPicker(""));
  $("picker-cancel").addEventListener("click", () => { $("picker").hidden = true; });
  $("picker-up").addEventListener("click", () => openPicker(pickerPath.slice(0, pickerPath.lastIndexOf("/"))));
  $("picker-choose").addEventListener("click", async () => {
    const { ok, data } = await api("POST", "/api/projects", { dropbox_path: pickerPath });
    $("picker").hidden = true;
    flash(ok ? `Now watching ${data.name}. The first sync indexes existing files without flagging them as new.` : (data && data.detail) || "Could not add the folder.");
    await loadDropbox();
    setTimeout(loadDropbox, 6000);
  });
  $("mark-seen").addEventListener("click", async () => { await api("POST", "/api/activity/seen"); await loadDropbox(); });

  function show(user) {
    $("signin").hidden = Boolean(user);
    $("home").hidden = !user;
    if (user) $("who").textContent = user;
  }

  async function refresh() {
    const res = await fetch("/api/auth/me", { credentials: "same-origin" });
    if (res.ok) {
      const data = await res.json();
      csrf = data.csrf;
      show(data.username);
      const flag = new URLSearchParams(location.search).get("dropbox");
      if (flag) {
        flash({ connected: "Dropbox connected.", denied: "Dropbox connection was cancelled.", error: "Dropbox connection failed. Try again." }[flag] || "");
        history.replaceState(null, "", "/");
      }
      await loadDropbox();
    } else {
      show(null);
    }
  }

  $("login-form").addEventListener("submit", async (event) => {
    event.preventDefault();
    $("error").textContent = "";
    const form = new FormData(event.target);
    const res = await fetch("/api/auth/login", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(Object.fromEntries(form)),
    });
    if (res.ok) {
      event.target.reset();
      await refresh();
    } else if (res.status === 429) {
      $("error").textContent = "Too many attempts. Try again later.";
    } else {
      $("error").textContent = "Invalid credentials.";
    }
  });

  $("logout").addEventListener("click", async () => {
    await api("POST", "/api/auth/logout");
    show(null);
  });

  await refresh();
})();
