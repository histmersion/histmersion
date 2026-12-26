import test from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { join } from "node:path";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";

const repository = fileURLToPath(new URL("../../..", import.meta.url));
const stylesheet = join(repository, "modules/web-kernel/src/main/css/style.css");
const token = "s12token";

const words = Array.from({ length: 400 }, (_, index) => (index % 37 === 0 ? "walls" : "stone")).join(" ");
const page = (kind) => [
  "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">",
  "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>The walls · Histmersion</title>",
  `<meta name="histmersion-csrf" content="${token}"><link rel="stylesheet" href="/web/style.css?v=s12"></head><body class="article-page" data-page="${kind}">`,
  "<div class=\"nav\"><a href=\"/\">← Histmersion</a></div>",
  "<main id=\"page-content\"><h1>The walls</h1><p class=\"toggle\" data-matches=\"2\">2 matches · <a href=\"#hl1\">next ▼</a> <span class=\"kbd-hint\">(n)</span></p>",
  `<div class="reading"><p>${words} <mark id="hl1">walls</mark> ${words} <mark id="hl2">walls</mark> ${words}</p></div></main>`,
  "<script src=\"/web/main.js?v=s12\"></script>",
  "</body></html>",
].join("\n");

const settings = (stored) => ({
  exists: true, version: "v1", restartable: false, setupDue: false, problems: [],
  sections: [{ id: "ui", doc: "Page", fields: [{
    key: "histmersion.ui.page-width", section: "ui", kind: "text", doc: "the pages' text width",
    default: "\"reading\"", effective: stored ? `"${stored}"` : "\"reading\"", source: stored ? "file" : "default",
    ...(stored ? { value: `"${stored}"` } : {}),
  }] }],
});

const serveReading = async (linked, permissions) => {
  const state = { stored: null, writes: [] };
  const server = createServer(async (request, response) => {
    const url = new URL(request.url, "http://localhost");
    const json = (status, value) => {
      response.writeHead(status, { "content-type": "application/json" });
      response.end(JSON.stringify(value));
    };
    if (url.pathname === "/source/zz_walls" || url.pathname === "/article/zz_walls") {
      response.writeHead(200, { "content-type": "text/html; charset=utf-8" });
      response.end(page(url.pathname.split("/")[1]));
    } else if (url.pathname === "/web/main.js") {
      response.writeHead(200, { "content-type": "text/javascript" });
      response.end(await readFile(join(linked, "main.js")));
    } else if (url.pathname === "/web/style.css") {
      response.writeHead(200, { "content-type": "text/css" });
      response.end(await readFile(stylesheet));
    } else if (url.pathname === "/api/session") {
      json(200, { principal: "local", permissions, operations: [] });
    } else if (url.pathname === "/api/settings" && request.method === "GET") {
      json(200, settings(state.stored));
    } else if (url.pathname === "/api/settings" && request.method === "POST") {
      const body = await new Promise((resolve) => {
        let text = "";
        request.on("data", (chunk) => { text += chunk; });
        request.on("end", () => resolve(text));
      });
      const write = JSON.parse(body);
      state.writes.push({ csrf: request.headers["x-histmersion-csrf"], write });
      state.stored = write.changes[0].value ?? null;
      json(200, { file: "scratch.conf", changed: ["histmersion.ui.page-width"], unchanged: [], version: "v2",
        created: false, restart: [], warnings: [], restartable: false });
    } else {
      response.writeHead(404);
      response.end();
    }
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return { origin: `http://127.0.0.1:${server.address().port}`, state, close: () => new Promise((resolve) => { server.closeAllConnections(); server.close(resolve); }) };
};

const measure = (page) => page.locator(".reading").evaluate((element) => element.getBoundingClientRect().width);

const withBrowser = async (run) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    await run(linked, browser);
  } finally {
    await browser.close();
  }
};

test("the source and article pages keep the owner's text width on the server and step through the marks", { timeout: 60000 }, async () => {
  await withBrowser(async (linked, browser) => {
    const server = await serveReading(linked, ["library.read", "research.read", "settings.read", "settings.write"]);
    try {
      const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
      const thrown = [];
      page.on("pageerror", (error) => thrown.push(error.message));
      await page.goto(`${server.origin}/source/zz_walls`);
      const reading = page.getByRole("button", { name: "Reading width", exact: true });
      const wide = page.getByRole("button", { name: "Page wide", exact: true });
      await reading.waitFor();
      assert.equal(await reading.getAttribute("aria-pressed"), "true");
      const narrow = await measure(page);
      await wide.click();
      await page.waitForFunction(() => document.body.classList.contains("is-wide"));
      assert.ok(await measure(page) > narrow * 1.5, "the text takes the page's width");
      assert.deepEqual(server.state.writes.map(({ csrf }) => csrf), [token], "the write proves the page's session");
      assert.deepEqual(server.state.writes[0].write.changes, [{ key: "histmersion.ui.page-width", value: "wide" }]);
      assert.equal(server.state.writes[0].write.reload, false);

      await page.goto(`${server.origin}/article/zz_walls`);
      await page.waitForFunction(() => document.body.classList.contains("is-wide"));
      assert.equal(await page.getByRole("button", { name: "Page wide", exact: true }).getAttribute("aria-pressed"), "true");
      await page.getByRole("button", { name: "Reading width", exact: true }).click();
      await page.waitForFunction(() => !document.body.classList.contains("is-wide"));
      assert.equal(server.state.stored, null, "the reading width unsets the setting");

      const current = () => page.locator("mark.is-current").getAttribute("id");
      await page.locator("body").press("n");
      assert.equal(await current(), "hl1");
      const shown = await page.locator("#hl1").evaluate((mark) => {
        const box = mark.getBoundingClientRect();
        return { top: box.top, bottom: box.bottom, height: innerHeight, scrolled: scrollY };
      });
      assert.ok(shown.scrolled > 0 && shown.top > -1 && shown.bottom <= shown.height, `the current mark is scrolled into view: ${JSON.stringify(shown)}`);
      await page.getByRole("link", { name: "next ▼" }).click();
      assert.equal(await current(), "hl2");
      assert.equal(new URL(page.url()).hash, "", "the link steps instead of jumping to #hl1");
      await page.locator("body").press("n");
      assert.equal(await current(), "hl1");
      assert.deepEqual(thrown, []);
    } finally {
      await server.close();
    }
  });
});

test("a reader of the pages gets the saved width without the control", { timeout: 60000 }, async () => {
  await withBrowser(async (linked, browser) => {
    const server = await serveReading(linked, ["library.read", "settings.read"]);
    server.state.stored = "wide";
    try {
      const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
      await page.goto(`${server.origin}/source/zz_walls`);
      await page.waitForFunction(() => document.body.classList.contains("is-wide"));
      assert.equal(await page.getByRole("button", { name: "Page wide", exact: true }).count(), 0);
    } finally {
      await server.close();
    }
  });
});

test("every view shows when the server stops answering and clears when it answers again", { timeout: 60000 }, async () => {
  await withBrowser(async (linked, browser) => {
    const server = await servePoints(linked);
    try {
      const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
      await page.goto(`${server.origin}/explore`);
      const notice = page.locator(".server-unreachable");
      await page.getByRole("button", { name: "A dated source", exact: true }).waitFor();
      assert.equal(await notice.isVisible(), false);
      server.answering(false);
      for (const view of ["Library", "Research", "Settings"]) {
        await page.locator(".shell-bar").getByRole("button", { name: view, exact: true }).click();
        await notice.waitFor({ state: "visible" });
        assert.match(await notice.textContent(), /The server does not answer/);
      }
      server.answering(true);
      await notice.getByRole("button", { name: "Try again", exact: true }).click();
      await notice.waitFor({ state: "hidden" });
    } finally {
      await server.close();
    }
  });
});
