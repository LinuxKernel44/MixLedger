"use strict";
fetch("/api/client/privacy-contact", { credentials: "same-origin" })
  .then((r) => (r.ok ? r.json() : null))
  .then((d) => { if (d && d.contact) document.getElementById("contact").textContent = d.contact; })
  .catch(() => {});
