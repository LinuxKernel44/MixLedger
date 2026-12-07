"use strict";
(() => {
  const view = document.getElementById("view");
  function el(tag, attrs = {}, ...kids) {
    const n = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) { if (v == null || v === false) continue; if (k === "class") n.className = v; else n.setAttribute(k, v); }
    for (const c of kids.flat()) if (c != null && c !== false) n.append(c);
    return n;
  }
  const size = (b) => (b == null ? "" : b >= 1e9 ? `${(b / 1e9).toFixed(1)} GB` : b >= 1e6 ? `${Math.round(b / 1e6)} MB` : `${Math.max(1, Math.round(b / 1e3))} KB`);

  async function start() {
    const res = await fetch("/api/delivery", { credentials: "same-origin" });
    if (!res.ok) {
      view.replaceChildren(el("div", { class: "welcome" }, el("h1", {}, "This link ", el("em", {}, "is not valid")),
        el("p", { class: "lead" }, "It was turned off or has expired. Ask your engineer for a new one.")));
      return;
    }
    const d = await res.json();
    view.replaceChildren(
      el("section", { class: "hero" },
        el("span", { class: "eyebrow" }, d.project),
        el("h1", {}, `Hi ${d.label},`, el("br"), el("em", {}, "your files are ready.")),
        d.message ? el("p", { class: "lead" }, d.message) : el("p", { class: "lead" }, "Everything below is final. Download what you need and keep a copy somewhere safe.")),
      el("div", { class: "card flush" }, d.items.map((i) => el("div", { class: "songrow" },
        el("span", { class: "name" }, el("strong", {}, i.title), el("br"), el("span", { class: "meta" }, [i.kind === "approved" ? "Approved mix" : "Extra file", size(i.size)].filter(Boolean).join(" · "))),
        el("a", { class: "btn", href: `/api/delivery/items/${i.id}/download`, "aria-label": `Download ${i.title}` }, "Download")))),
      el("p", { class: "meta" }, d.expires_at ? `This link works until ${new Date(d.expires_at).toLocaleDateString("en-US", { month: "long", day: "numeric", year: "numeric" })}.` : "This link has no expiry date.",
        " Each download button opens a fresh private link, so you can come back any time before then."),
      el("div", { class: "footer meta" }, el("a", { href: "/privacy", target: "_blank", rel: "noopener" }, "Privacy notice"),
        el("span", {}, "No tracking, no ads. We only count how many files were downloaded.")));
  }
  start();
})();
