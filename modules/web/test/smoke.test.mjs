import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { join, resolve as within, sep } from "node:path";
import { chromium } from "playwright";

const repository = fileURLToPath(new URL("../../..", import.meta.url));
const resources = join(repository, "modules/server/src/main/resources/web");
const linked = process.env.HISTMERSION_WEB_LINKED;

const page = async () =>
  (await readFile(join(repository, "modules/server/src/main/resources/web/index.html"), "utf8"))
    .replaceAll("{{session}}", "")
    .replaceAll("{{build}}", "smoke")
    .replaceAll("{{theme}}", "system");

const assets = {
  "/web/main.js": ["text/javascript", () => readFile(join(linked, "main.js"))],
  "/web/style.css": ["text/css", () => readFile(join(repository, "modules/web-kernel/src/main/css/style.css"))],
};

const serve = () =>
  new Promise((resolve) => {
    const server = createServer(async (request, response) => {
      const path = new URL(request.url, "http://localhost").pathname;
      if (path === "/") {
        response.writeHead(200, { "content-type": "text/html; charset=utf-8" });
        response.end(await page());
      } else if (path in assets) {
        const [type, read] = assets[path];
        response.writeHead(200, { "content-type": type });
        response.end(await read());
      } else if (path === "/web/boot.js" || path.startsWith("/web/vendor/")) {
        const target = within(resources,path.slice("/web/".length));
        if (!target.startsWith(resources + sep)) {
          response.writeHead(404);
          response.end();
          return;
        }
        response.writeHead(200, { "content-type": target.endsWith(".css") ? "text/css" : "text/javascript" });
        response.end(await readFile(target));
      } else {
        response.writeHead(503, { "content-type": "application/json" });
        response.end("{}");
      }
    });
    server.listen(0, "127.0.0.1", () => resolve(server));
  });

test("the linked page loads in Chromium, renders into #app and throws nothing", async () => {
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the directory fullLinkJS wrote main.js to");
  const server = await serve();
  const browser = await chromium.launch();
  try {
    const tab = await browser.newPage();
    const thrown = [];
    tab.on("pageerror", (error) => thrown.push(error.message));
    await tab.goto(`http://127.0.0.1:${server.address().port}/`);
    await tab.waitForFunction(() => document.querySelector("#app")?.childElementCount > 0, null, { timeout: 15000 });
    assert.deepEqual(thrown, []);
  } finally {
    await browser.close();
    server.close();
  }
});
