// 그림 원본(flow.html · runtime.html · clients.html)을 밝은 · 어두운 화면용 PNG 여섯 장으로 만든다. 쓰는 법은 README.md.
import { spawn } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const CHROME = process.env.CHROME || "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
const PORT = 9399, here = new URL(".", import.meta.url), out = fileURLToPath(new URL("..", here));
const sleep = ms => new Promise(r => setTimeout(r, ms));
const profile = mkdtempSync(join(tmpdir(), "render-"));
const chrome = spawn(CHROME, ["--headless=new", "--no-first-run", "--hide-scrollbars", "--allow-file-access-from-files",
  `--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`, "about:blank"], { stdio: "ignore" });
const closed = new Promise(r => chrome.once("exit", r));

try {
  let page;
  for (let i = 0; i < 50 && !page; i++) {
    await sleep(200);
    page = await fetch(`http://127.0.0.1:${PORT}/json`).then(r => r.json()).then(l => l.find(t => t.type === "page")).catch(() => null);
  }
  if (!page) throw new Error("크롬을 열지 못했습니다. CHROME 환경변수에 크롬 실행 파일 위치를 넣으세요.");
  const ws = new WebSocket(page.webSocketDebuggerUrl), waiting = new Map();
  await new Promise(r => { ws.onopen = r; });
  ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id) { waiting.get(m.id)(m.result); waiting.delete(m.id); } };
  let id = 0;
  const send = (method, params = {}) => new Promise(r => { waiting.set(++id, r); ws.send(JSON.stringify({ id, method, params })); });
  const run = async expression => (await send("Runtime.evaluate", { expression, returnByValue: true })).result.value;

  for (const name of ["flow", "runtime", "clients"]) {
    for (const theme of ["light", "dark"]) {
      await send("Emulation.setDeviceMetricsOverride", { width: 960, height: 900, deviceScaleFactor: 2, mobile: false });
      await send("Page.navigate", { url: new URL(`${name}.html?theme=${theme}`, here).href });
      for (let i = 0; i < 50; i++) { await sleep(100); if (await run(`location.search === "?theme=${theme}" && location.pathname.endsWith("/${name}.html") && window.drawn === true`)) break; }
      const height = await run("Math.ceil(document.body.getBoundingClientRect().height)");
      const shot = await send("Page.captureScreenshot", { captureBeyondViewport: true, clip: { x: 0, y: 0, width: 960, height, scale: 1 } });
      const file = `${name}${theme === "dark" ? "-dark" : ""}.png`, png = Buffer.from(shot.data, "base64");
      writeFileSync(join(out, file), png);
      console.log(file, `${960 * 2}x${height * 2}`, `${Math.round(png.length / 1024)}KB`);
    }
  }
  ws.close();
} finally {
  chrome.kill();
  await closed;
  rmSync(profile, { recursive: true, force: true, maxRetries: 5 });
}
