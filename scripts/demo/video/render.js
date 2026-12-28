#!/usr/bin/env node
// Makes the demo video from video.html and the pictures of the app.
//
//   node render.js --pictures <folder> --out <folder>
//
// <folder> of the pictures is the one that the test DemoShots filled (see
// ../README.md): the pictures, and pictures.json, which says what is where
// in them. Writes into the other
//   demo.mp4    the video, 1920 x 1080
//   demo.webp   the same as a moving picture, smaller, which is what a
//               README on GitHub can show
//
// To look at single moments instead:
//   node render.js … --at 12.5,30 --out <folder>     pictures of these seconds
//
// Needs Playwright with its Chromium, ffmpeg with libx264, Python with
// Pillow, and the fonts Inter and Inter Display.
"use strict";
const { chromium } = require("playwright");
const { spawn, spawnSync } = require("child_process");
const fs = require("fs");
const path = require("path");
const { pathToFileURL } = require("url");

const options = {};
for (let i = 2; i < process.argv.length; i += 2) options[process.argv[i].replace(/^--/, "")] = process.argv[i + 1];
const out = path.resolve(options.out || "demo");
const fps = Number(options.fps || 30);
if (!options.pictures || !fs.existsSync(path.join(options.pictures, "pictures.json"))) {
  console.error("--pictures <folder>: the folder that the test DemoShots filled, with its pictures.json");
  process.exit(2);
}
const from = path.resolve(options.pictures);
const address = (file) => pathToFileURL(path.join(from, file)).href;

(async () => {
  fs.mkdirSync(out, { recursive: true });
  const index = JSON.parse(fs.readFileSync(path.join(from, "pictures.json"), "utf8"));
  const film = {
    logo: fs.readFileSync(path.join(__dirname, "logo.svg"), "utf8"),
    // The pictures by their names, each with the colours at its top and
    // bottom, and where things are in them.
    pictures: Object.fromEntries(Object.entries(index.pictures)
      .map(([name, { file, top, bottom }]) => [name, { src: address(file), top, bottom }])),
    places: index.places,
    width: index.width,
    height: index.height,
    density: index.density,
    files: index.files,
    clock: index.clock,
    // The pictures that were found, to show beside the phone.
    found: Object.fromEntries(Object.entries(index.found || {})
      .map(([key, { file, name }]) => [key, { src: address(file), name }])),
  };
  console.log(`${Object.keys(film.pictures).length} pictures of the app`);
  const browser = await chromium.launch();
  const page = await browser.newPage({
    viewport: { width: 1280, height: 720 },
    deviceScaleFactor: Number(options.scale || 1.5),
  });
  page.on("pageerror", (error) => { console.error(String(error)); process.exitCode = 1; });
  await page.addInitScript((given) => { window.film = given; }, film);
  await page.goto(pathToFileURL(path.join(__dirname, "video.html")).href);
  await page.evaluate(() => document.fonts.ready);
  const length = await page.evaluate(() => window.filmLength);
  if (!Number.isFinite(length)) {
    console.error("the page did not come up: see what it said above");
    await browser.close();
    process.exit(1);
  }
  const frame = async (seconds) => {
    await page.evaluate((t) => window.seek(t), seconds);
    return page.screenshot({ type: "png", clip: { x: 0, y: 0, width: 1280, height: 720 } });
  };

  if (options.at) {
    // "scenes" for the beginning of every scene, or seconds.
    const scenes = await page.evaluate(() => window.scenes);
    console.log(`${length.toFixed(1)} seconds: ${JSON.stringify(scenes)}`);
    for (const seconds of options.at.split(",").map(Number)) {
      const file = path.join(out, `at-${seconds.toFixed(2).padStart(6, "0")}.png`);
      fs.writeFileSync(file, await frame(seconds));
      console.log(file);
    }
    await browser.close();
    return;
  }

  // Every picture goes into a master without any loss first, and both
  // files are made from that: what one of them loses, the other does not
  // inherit.
  const master = path.resolve(options.master || path.join(out, "master.mkv"));
  if (options.master && fs.existsSync(master)) {
    console.log(`from ${master}, which is there already`);
  } else {
    const ffmpeg = spawn("ffmpeg", [
      "-y", "-loglevel", "error", "-f", "image2pipe", "-framerate", String(fps), "-c:v", "png", "-i", "-",
      "-c:v", "libx264rgb", "-preset", "ultrafast", "-qp", "0", master,
    ], { stdio: ["pipe", "inherit", "inherit"] });
    const total = Math.round(length * fps);
    for (let i = 0; i < total; i++) {
      const picture = await frame(i / fps);
      if (!ffmpeg.stdin.write(picture)) await new Promise((drained) => ffmpeg.stdin.once("drain", drained));
      if (i % 150 === 0) console.log(`${i} of ${total}`);
    }
    ffmpeg.stdin.end();
    const status = await new Promise((closed) => ffmpeg.on("close", closed));
    if (status !== 0) process.exit(1);
  }
  await browser.close();
  const made = (what) => {
    const done = spawnSync("ffmpeg", ["-y", "-loglevel", "error", "-i", master, ...what], { stdio: "inherit" });
    if (done.status !== 0) process.exit(1);
    console.log(what[what.length - 1]);
  };

  // The video. The colours are written down as the ones of HD video, which
  // is what a player takes them for; -aq-mode 3 spends more on the dark,
  // even parts, where the steps of a gradient would show first.
  made([
    "-vf", "scale=out_color_matrix=bt709:out_range=tv:flags=lanczos,format=yuv420p",
    "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv",
    "-c:v", "libx264", "-preset", "slow", "-crf", String(options.crf || 21), "-aq-mode", "3",
    "-movflags", "+faststart", path.join(out, "demo.mp4"),
  ]);
  // The moving picture, by webp.py, which says why not by ffmpeg.
  const moving = spawnSync("python3", [
    path.join(__dirname, "webp.py"), master, path.join(out, "demo.webp"),
    "--fps", String(options.webpfps || 15), "--width", String(options.webpwidth || 880),
    "--quality", String(options.webpquality || 66),
  ], { stdio: "inherit" });
  if (moving.status !== 0) process.exit(1);
  if (!options.master) fs.rmSync(master);
})();
