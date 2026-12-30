// The two pictures that a listing on Google Play needs besides screenshots:
//
//   icon.png      512 x 512, the icon of the listing
//   feature.png   1024 x 500, the banner above it
//
// Both are made from the drawing of the icon (scripts/demo/video/logo.svg,
// which is assets/logo.svg of the Anything repository), so that the listing
// shows the icon of the desktop program and of the app:
//
//   node play/graphics.js
//
// Needs Playwright with its Chromium, and the font Inter.
const fs = require("fs");
const path = require("path");
const { chromium } = require("playwright");

const logo = fs.readFileSync(path.join(__dirname, "../scripts/demo/video/logo.svg"), "utf8");
const defs = logo.match(/<defs>[\s\S]*<\/defs>/)[0];
// The drawing without its tile: lines of text, magnifier and bolt.
const drawing = logo.match(/<g transform="translate\(16 18\)">[\s\S]*<\/g>(?=\s*<\/svg>)/)[0];

// Google Play rounds the corners of an icon itself, and wants it to fill
// the square: the desktop's icon, its tile with corners.
const icon = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="512" height="512">${defs}
  <rect width="1024" height="1024" fill="url(#tile)"/><rect width="1024" height="1024" fill="url(#shine)"/>${drawing}</svg>`;

// The banner: the colours of the tile over all of it, the drawing, the
// name, and what the app does in a line.
const feature = `<div style="position:relative;width:1024px;height:500px;overflow:hidden;color:#fff;
    background:radial-gradient(circle 620px at 22% 8%, rgba(255,255,255,.28), rgba(255,255,255,0) 60%),
               linear-gradient(115deg, #3FA0FF 0%, #4F5BF0 50%, #7A2FE8 100%)">
  <svg xmlns="http://www.w3.org/2000/svg" viewBox="40 150 960 724" width="424" height="320"
       style="position:absolute;left:44px;top:90px;filter:drop-shadow(0 14px 28px rgba(27,20,100,.35))">${defs}${drawing}</svg>
  <div style="position:absolute;left:500px;top:150px;font:800 104px/1 'Inter Display','Inter',sans-serif;letter-spacing:-.045em">Anything</div>
  <div style="position:absolute;left:504px;top:278px;width:470px;font:500 31px/1.3 'Inter',sans-serif;letter-spacing:-.01em;opacity:.94">
    Find any file the moment you start typing</div>
</div>`;

(async () => {
  const browser = await chromium.launch();
  for (const [name, width, height, html] of [["icon.png", 512, 512, icon], ["feature.png", 1024, 500, feature]]) {
    const page = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: 1 });
    await page.setContent(`<body style="margin:0">${html}</body>`);
    await page.evaluate(() => document.fonts.ready);
    await page.screenshot({ path: path.join(__dirname, name) });
    await page.close();
  }
  await browser.close();
})();
