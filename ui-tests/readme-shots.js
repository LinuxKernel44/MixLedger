// Renders the README screenshots from the demo data in mock-api.js.
// Usage: NODE_PATH=<playwright> node ui-tests/readme-shots.js [outdir]   (default: docs/screenshots)
const { chromium } = require("playwright");
const http = require("http"), fs = require("fs"), path = require("path");
const { api: raw } = require("./mock-api");
const STATIC = path.resolve(__dirname, "../backend/app/static");
const out = path.resolve(process.argv[2] || path.join(__dirname, "../docs/screenshots"));
fs.mkdirSync(out, { recursive: true });

// The shared mock uses deliberately awkward long names for layout tests; show friendly ones here.
const nice = [
  ["Long_Song_Name_Final_Master_Version_For_Layout_Testing", "Night Drive"],
  ["Another_Very_Long_Song_Name_Without_Any_Spaces", "Paper Moons"],
  ["Long_Song_Name_Stems_Pack_Final.zip", "Night_Drive_Stems.zip"],
  ["Live_Sessions_Complete_Without_Any_Spaces_In_The_Name", "Night Drive EP"],
  ["\"username\":\"david\"", "\"username\":\"alex\""],
  ["\"account\":\"David\"", "\"account\":\"Alex\""],
  ["/Clients/Acme/Live_Sessions", "/Clients/Acme/Night Drive EP"],
];
let text = JSON.stringify(raw);
for (const [a, b] of nice) text = text.split(a).join(b);
const api = JSON.parse(text);

const types = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".woff2": "font/woff2", ".png": "image/png" };
const server = http.createServer((req, res) => {
  let p = req.url.split("?")[0];
  if (p === "/") p = "/index.html"; if (p === "/c/") p = "/client.html"; if (p === "/d/") p = "/delivery.html";
  const f = path.join(STATIC, p);
  if (!f.startsWith(STATIC) || !fs.existsSync(f)) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { "content-type": types[path.extname(f)] || "text/plain" }); res.end(fs.readFileSync(f));
});

const shots = [
  // name, url, selector to wait for, viewport, extra setup
  ["studio-dashboard", "/#/", "#view h1", [1440, 900]],
  ["studio-song", "/#/song/1", ".mixplayer", [1440, 900]],
  ["studio-journal", "/#/journal", "#view .event", [1440, 900]],
  ["client-song", "/c/#/song/1", ".mixplayer", [1440, 1250]],
  ["client-delivery", "/d/", "#view .songrow", [1440, 900]],
  ["phone-client-home", "/c/#/", "#view .songrow", [390, 844]],
  ["phone-client-song", "/c/#/song/1", ".mixplayer", [390, 844]],
  ["phone-studio", "/#/", "#view h1", [390, 844]],
];

(async () => {
  await new Promise((r) => server.listen(0, r));
  const base = `http://127.0.0.1:${server.address().port}`;
  const browser = await chromium.launch();
  for (const [name, url, wait, [w, h]] of shots) {
    const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 2, hasTouch: w < 500 });
    const page = await ctx.newPage();
    await page.route("**/api/**", (r) => {
      const u = new URL(r.request().url()); const body = api[`${r.request().method()} ${u.pathname}`];
      r.fulfill(body === undefined ? { status: 404, json: { detail: "x" } } : { status: 200, json: body });
    });
    await page.goto(base + url);
    await page.waitForSelector(wait, { timeout: 5000 });
    await page.waitForTimeout(600);
    await page.screenshot({ path: path.join(out, `${name}.png`) });
    console.log("wrote", name);
    await ctx.close();
  }
  await browser.close(); server.close();
})();
