// Builds docs/assets/showcase.png (desktop + phone mockup) and docs/assets/social-preview.png from the screenshots.
// Usage: NODE_PATH=<playwright> node scripts/build-showcase.js   (run ui-tests/readme-shots.js first)
const { chromium } = require("playwright");
const path = require("path"), fs = require("fs"), os = require("os");
const root = path.resolve(__dirname, "..");
const shot = (n) => "file://" + path.join(root, "docs/screenshots", n + ".png");
const asset = (n) => "file://" + path.join(root, "docs/assets", n);

const showcase = `<body style="margin:0;width:1600px;height:900px;background:linear-gradient(135deg,#F5F4EF,#E9E5D8);position:relative;overflow:hidden;font-family:sans-serif">
<div style="position:absolute;left:70px;top:90px;width:1000px;border-radius:14px;overflow:hidden;box-shadow:0 40px 80px -20px rgba(20,19,15,.35),0 0 0 1px rgba(20,19,15,.08);background:#fff">
  <div style="height:34px;background:#ECE9DE;display:flex;align-items:center;gap:8px;padding:0 14px"><i style="width:11px;height:11px;border-radius:50%;background:#FF5F57"></i><i style="width:11px;height:11px;border-radius:50%;background:#FEBC2E"></i><i style="width:11px;height:11px;border-radius:50%;background:#28C840"></i></div>
  <img src="${shot("studio-dashboard")}" style="display:block;width:1000px;height:625px;object-fit:cover;object-position:top"></div>
<div style="position:absolute;left:1040px;top:150px;width:240px;height:520px;border-radius:38px;background:#14130F;padding:9px;box-shadow:0 40px 80px -20px rgba(20,19,15,.45);box-sizing:border-box;transform:rotate(-3deg)"><img src="${shot("phone-client-song")}" style="width:222px;height:502px;border-radius:30px;object-fit:cover;object-position:top;display:block"></div>
<div style="position:absolute;left:1310px;top:210px;width:240px;height:520px;border-radius:38px;background:#14130F;padding:9px;box-sizing:border-box;box-shadow:0 40px 80px -20px rgba(20,19,15,.45);transform:rotate(3deg)"><img src="${shot("phone-client-home")}" style="width:222px;height:502px;border-radius:30px;object-fit:cover;object-position:top;display:block"></div>
</body>`;
const social = `<body style="margin:0;width:1280px;height:640px;background:#F5F4EF;display:flex;align-items:center;justify-content:center"><img src="${asset("banner-light.svg")}" style="width:1280px"></body>`;

(async () => {
  const browser = await chromium.launch();
  for (const [html, w, h, out] of [[showcase, 1600, 900, "showcase.png"], [social, 1280, 640, "social-preview.png"]]) {
    const page = await browser.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: out === "showcase.png" ? 1.5 : 1 });
    const tmp = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "mixledger-")), "page.html");
    fs.writeFileSync(tmp, html); await page.goto("file://" + tmp); await page.waitForTimeout(800);
    await page.screenshot({ path: path.join(root, "docs/assets", out) });
    console.log("wrote", out); await page.close();
  }
  await browser.close();
})();
