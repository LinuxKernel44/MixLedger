"use strict";
(async () => {
  const $ = (id) => document.getElementById(id);
  let csrf = "";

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
    await fetch("/api/auth/logout", { method: "POST", credentials: "same-origin", headers: { "X-CSRF-Token": csrf } });
    show(null);
  });

  await refresh();
})();
