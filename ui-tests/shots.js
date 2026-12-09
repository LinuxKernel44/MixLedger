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
const { api } = require("./mock-api");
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
