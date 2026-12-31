import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";

test("point proxies, period filtering, media activation and graph work in Chromium", { timeout: 60000 }, async () => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked);
  try {
    const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
    try {
      const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
      const thrown = [];
      page.on("pageerror", (error) => thrown.push(error.message));
      await page.goto(`${server.origin}/explore`);
      await page.getByRole("button", { name: "A dated source", exact: true }).waitFor();
      const proxy = page.getByRole("button", { name: "A dated source", exact: true });
      await page.waitForLoadState("networkidle");
      await proxy.focus();
      await page.locator(".map-card").filter({ hasText: "Evidence already in the feature" }).waitFor();
      const previewed = () => server.requests.some((path) => path.includes("/fixture-source") && !path.startsWith("/api/graph"));
      for (let waited = 0; !previewed() && waited < 100; waited++) await new Promise((resolve) => setTimeout(resolve, 20));
      assert.ok(previewed(), "the feature's own card shows at once, and its source's preview card is asked for after the pause");
      await page.getByRole("button", { name: /^Layers · / }).click();
      await page.getByRole("button", { name: "Sites", exact: true }).click();
      await page.locator(".point-proxies button").filter({ hasText: "nearby" }).first().waitFor();
      assert.equal(await page.getByRole("button", { name: "An undated site", exact: true }).count(), 0);
      assert.ok(server.requests.some((path) => path.startsWith("/api/tiles/sites/")));
      await page.getByRole("button", { name: "Media", exact: true }).click();
      await page.getByRole("button", { name: /^Layers · / }).click();
      const cluster = page.locator(".point-proxies button").filter({ hasText: /nearby \(.*Pictures/ }).first();
      await cluster.waitFor();
      await cluster.focus();
      await cluster.press("Enter");
      const picture = page.getByRole("button", { name: "A picture", exact: true });
      await picture.focus();
      await picture.press("Enter");
      await page.getByRole("button", { name: "Open full size", exact: true }).click();
      await page.getByRole("button", { name: "Close figure", exact: true }).waitFor();
      await page.keyboard.press("Escape");
      await page.locator(".lightbox").waitFor({ state: "detached" });
      await page.goto(`${server.origin}/explore#open=graph:fixture-source`);
      await page.getByRole("button", { name: "A dated source", exact: true }).last().waitFor();
      await page.getByText("Sources in this graph", { exact: true }).click();
      await page.locator(".graph-panel").getByRole("button", { name: "A cited source", exact: true }).focus();
      assert.match(await page.locator(".graph-info").textContent(), /A cited source/);
      assert.ok(server.requests.some((path) => path.startsWith("/api/graph/fixture-source")));
      assert.deepEqual(thrown, []);
    } finally {
      await browser.close();
    }
  } finally {
    await server.close();
  }
});
