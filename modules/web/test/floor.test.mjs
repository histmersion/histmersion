import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";
import { sample } from "./wire-samples.mjs";

const answers = {
  "/api/agents/floor": sample("automation/floor"),
  "/api/agents/autopilot": sample("automation/autopilot"),
  "/api/agents/approvals": sample("automation/approvals"),
  "/api/agents/approvals/digest": sample("automation/approvals-digest"),
  "/api/agents/managers": sample("automation/managers"),
  "/api/agents/scheduler": sample("automation/scheduler"),
  "/api/agents/runs": sample("automation/runs"),
  "/api/agents/run-counts": { total: 0, states: [] },
  "/api/goals": sample("automation/goals"),
};

const withFloor = async (options, run) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked, { permissions: ["research.read", "research.write"], answers });
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, ...options });
    await context.addInitScript(() => {
      window.__frames = 0;
      const original = window.requestAnimationFrame.bind(window);
      window.requestAnimationFrame = (callback) => {
        window.__frames += 1;
        return original(callback);
      };
    });
    const page = await context.newPage();
    const thrown = [];
    page.on("pageerror", (error) => thrown.push(error.message));
    await page.goto(`${server.origin}/research/overview#open=floor`);
    const floor = page.locator(".floor-panel");
    await floor.waitFor();
    await floor.locator(".floor-proxy").first().waitFor({ state: "attached" });
    await run(page, floor, server);
    assert.deepEqual(thrown, [], "application JavaScript errors");
  } finally {
    await browser.close();
    await server.close();
  }
};

test("the floor window reads the floor, draws it and names every building and stuck pipe", { timeout: 60000 }, async () => {
  await withFloor({}, async (page, floor, server) => {
    assert.ok(server.requests.some((request) => request.startsWith("/api/agents/floor")));
    await floor.getByText("1 working · 1 stopped · 1 scheduled · live pass").waitFor();
    const painted = await floor.locator(".floor-canvas").evaluate((canvas) => {
      const context = canvas.getContext("2d");
      const { data } = context.getImageData(0, 0, canvas.width, canvas.height);
      const colours = new Set();
      for (let index = 0; index < data.length; index += 4 * 97) colours.add(`${data[index]},${data[index + 1]},${data[index + 2]}`);
      return { width: canvas.width, colours: colours.size };
    });
    assert.ok(painted.width > 0, "the canvas has a size");
    assert.ok(painted.colours > 8, `the canvas is drawn (${painted.colours} colours sampled)`);
    const names = await floor.locator(".floor-proxy").evaluateAll((buttons) => buttons.map((button) => button.getAttribute("aria-label")));
    assert.equal(names.filter((name) => name.includes(" waiting. ")).length, 6, names.join("\n"));
    assert.ok(names.some((name) => name.startsWith("goal-plan approval to propose-articles: stopped, no usable model serves its role")), names.join("\n"));
    assert.ok(names.some((name) => name.startsWith("plan-goal to goal-plan approval: scheduled")), names.join("\n"));
    assert.ok(!names.some((name) => name.startsWith("acquisition-sweep to oa-ingest")), "an idle pipe has no button");
  });
});

test("focusing a stopped pipe shows its reason and who handles it; the arrow keys follow the pipes", { timeout: 60000 }, async () => {
  await withFloor({}, async (page, floor) => {
    const stopped = floor.locator(".floor-proxy[data-stop='decision:goal-plan>item:propose-articles']");
    const started = Date.now();
    await stopped.focus();
    const tip = floor.locator(".floor-tip");
    await tip.getByText("Who handles it: you: a model provider").waitFor();
    assert.ok(Date.now() - started < 1000);
    await tip.getByText("no usable model serves its role").first().waitFor();
    await stopped.press("ArrowRight");
    await tip.getByRole("heading", { name: "propose-articles" }).waitFor();
    await tip.getByText("mycenaean-cult-documents").waitFor();
    const focused = await page.evaluate(() => document.activeElement?.getAttribute("data-stop"));
    assert.equal(focused, "item:propose-articles");
    await page.keyboard.press("ArrowLeft");
    await tip.getByRole("heading", { name: "goal-plan approval" }).waitFor();
    await tip.getByText("Decided by: the autopilot").waitFor();
    await page.keyboard.press("Escape");
    assert.ok(await tip.evaluate((element) => element.classList.contains("is-hidden")));
  });
});

test("the table holds every pipe and building, queue next first", { timeout: 60000 }, async () => {
  await withFloor({}, async (page, floor) => {
    await floor.getByRole("button", { name: "Show as table" }).click();
    const table = floor.locator(".floor-table");
    await table.getByRole("heading", { name: "Pipes" }).waitFor();
    const pipes = await table.locator("table").first().locator("tbody tr").allInnerTexts();
    assert.equal(pipes.length, 4);
    assert.ok(pipes.some((row) => row.includes("goal-plan approval") && row.includes("stopped") && row.includes("you: a model provider")));
    const buildings = await table.locator("table").nth(1).locator("tbody tr").allInnerTexts();
    assert.ok(buildings.some((row) => row.includes("propose-articles") && row.includes("mycenaean-cult-documents, heracles-perseus-cults")));
  });
});

test("with reduced motion the floor stands still: no animation frames are asked for", { timeout: 60000 }, async () => {
  await withFloor({ reducedMotion: "reduce" }, async (page) => {
    await page.waitForTimeout(500);
    const still = await page.evaluate(() => window.__frames);
    await page.waitForTimeout(500);
    assert.equal(await page.evaluate(() => window.__frames), still, "no frames while nothing may move");
  });
  await withFloor({ reducedMotion: "no-preference" }, async (page) => {
    const first = await page.evaluate(() => window.__frames);
    await page.waitForTimeout(500);
    assert.ok((await page.evaluate(() => window.__frames)) > first, "a working pipe animates when motion is allowed");
  });
});
