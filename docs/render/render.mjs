// Captures docs/render/dash.html frame by frame as PNG files.
//
//   npm install puppeteer-core
//   node render.mjs OUTPUT_DIR [FPS] [COMMA,SEPARATED,TIMES]
//
// Without times it captures the whole loop. Set CHROME to a Chrome or Chromium executable if it is not in
// the usual place on macOS.
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const [, , outDir, fps = '20', only] = process.argv;
if (!outDir) throw new Error('usage: node render.mjs OUTPUT_DIR [FPS] [TIMES]');
fs.mkdirSync(outDir, { recursive: true });
const html = path.join(path.dirname(fileURLToPath(import.meta.url)), 'dash.html');
const browser = await puppeteer.launch({
  executablePath: process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  headless: 'new',
  // The page loads the app's font from the repository by a file address.
  args: ['--allow-file-access-from-files', '--force-device-scale-factor=1'],
});
const page = await browser.newPage();
await page.setViewport({ width: 1000, height: 600 });
await page.goto('file://' + html + '?capture');
await page.evaluate(() => window.ready);
const loop = await page.evaluate(() => window.LOOP);
const times = only ? only.split(',').map(Number) : Array.from({ length: Math.round(loop * fps) }, (_, i) => i / fps);
for (const [i, t] of times.entries()) {
  const data = await page.evaluate(t => { renderAt(t); return document.getElementById('c').toDataURL('image/png'); }, t);
  fs.writeFileSync(path.join(outDir, only ? `t${t}.png` : String(i).padStart(4, '0') + '.png'), Buffer.from(data.split(',')[1], 'base64'));
}
await browser.close();
console.log(times.length + ' frames in ' + outDir);
