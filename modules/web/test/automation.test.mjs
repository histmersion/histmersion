import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";

const at = "2026-12-20T12:00:00Z";
const creator = { kind: "manual" };
const runId = "6f1c2b0a-1d2e-4f3a-9b8c-7d6e5f4a3b2c";
const run = (status) => ({
  id: runId, pipeline: "enrich-source", target: "smith2020", status, params: "{}", dryRun: false,
  context: { model: "model-a", manager: "enrich", goal: "bronze-age" },
  observed: { progress: "reading the source", warnings: [] },
  usage: { input: 10, output: 5, cacheRead: 0, cacheWrite: 0 }, costUsd: 0.25, creator, createdAt: at, updatedAt: at,
});
const listed = (url) => {
  const statuses = url.searchParams.getAll("status");
  const runs = statuses.length === 0 || statuses.includes("running") ? [run("running")] : [];
  return { runs, page: { total: runs.length, states: [{ status: "running", count: 1 }],
    facets: [{ dimension: "pipeline", values: [{ value: "enrich-source", count: 1 }] }] } };
};
const approval = (id, kind) => ({
  id, runId, kind, subject: "smith2020", state: "open", citekey: "smith2020", status: "superseded",
  evidence: "A newer survey replaces it.", proposal: {}, createdAt: at, creator, actor: "person",
});
const answers = {
  "/api/agents/runs": listed,
  [`/api/agents/runs/${runId}`]: { run: run("done"), steps: [] },
  "/api/agents/autopilot": { mode: "working", paused: [], cadences: [], decisions: [], goalPlans: "manual", digestHour: 8, goals: [] },
  "/api/agents/approvals": { approvals: [approval(1, "status-change"), approval(2, "edge")], states: [], kinds: [], decidedBy: [] },
  "/api/agents/approvals/digest": { at, total: 2, kinds: [] },
  "/api/agents/managers": { managers: [{ id: "seed:bronze-age", kind: "seed", goal: "bronze-age", state: "active",
    pauseRuns: false, settings: [], effective: [], createdAt: at, updatedAt: at, creator,
    counts: { byStatus: [{ status: "done", count: 1 }], byKind: [], total: 4, inFlight: 0 } }] },
  "/api/agents/scheduler": { strategy: "fair", from: "config", mode: "live", maxRuns: 2, occupied: 1, types: [],
    started: [], waiting: [], waitingTotal: 3, draining: false, settings: [], changes: [] },
  "/api/goals": { total: 1, offset: 0, goals: [{ slug: "bronze-age", title: "The Bronze Age", status: "seeding", tags: [],
    regions: [], creator, createdAt: at, updatedAt: at }] },
};

const withPage = async (path, run) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked, { permissions: ["research.read", "research.write"], answers });
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const page = await (await browser.newContext({ viewport: { width: 1440, height: 900 } })).newPage();
    const thrown = [];
    page.on("pageerror", (error) => thrown.push(error.message));
    await page.goto(`${server.origin}${path}`);
    await run(page, server);
    assert.deepEqual(thrown, [], "application JavaScript errors");
  } finally {
    await browser.close();
    await server.close();
  }
};

test("Research › Overview shows the agents' state, the oldest decisions, the goals' progress and the top bar's pills", { timeout: 60000 }, async () => {
  await withPage("/research/overview", async (page) => {
    await page.getByText("The agents are working").waitFor();
    await page.getByText("1 running now · 3 waiting their turn").waitFor();
    assert.equal(await page.locator(".decision-row").count(), 2);
    await page.locator(".goal-progress").waitFor({ timeout: 5000 }).catch(async () => {
      assert.fail(await page.locator(".research-overview").innerText());
    });
    await page.waitForFunction(() => document.querySelector(".goal-progress .meter")?.getAttribute("aria-label")?.includes("25%"),
      null, { timeout: 5000 }).catch(async () => assert.fail(await page.locator(".research-overview").innerText()));
    assert.equal(await page.locator(".goal-progress .meter").getAttribute("aria-label"), "The Bronze Age: 25% of its steps done");
    await page.locator(".pill", { hasText: "2 decisions wait" }).waitFor();
    await page.locator(".pill", { hasText: "Agents working · 1 running" }).waitFor();
    await page.locator(".pill", { hasText: "2 decisions wait" }).click();
    await page.waitForURL(/\/research\/decisions$/);
    await page.getByText("2 decisions wait for you.").waitFor();
  });
});

test("the runs window filters by state at once, keeps the filter in the hash and opens a run's own page", { timeout: 60000 }, async () => {
  await withPage("/research/goals#open=runs", async (page, server) => {
    const window = page.locator(".wm-window");
    await window.getByText("enrich-source · smith2020").waitFor();
    const answered = await page.evaluate(() => {
      const start = performance.now();
      const filter = [...document.querySelectorAll(".wm-window button")].find((button) => button.textContent.startsWith("Problem"));
      filter.click();
      const hash = new URLSearchParams(location.hash.slice(1)).get("runStatus");
      return { hash, ms: performance.now() - start };
    });
    assert.equal(answered.hash, "failed");
    assert.ok(answered.ms < 100, `the filter took ${answered.ms} ms`);
    await window.getByText("No agent runs here.").waitFor();
    assert.ok(server.requests.some((request) => request.startsWith("/api/agents/runs?") && request.includes("status=failed")));
    await page.goto(`${server.origin}/run/${runId}`);
    await page.getByRole("heading", { name: "enrich-source · smith2020" }).waitFor();
    await page.getByText("No step has run yet.").waitFor();
    assert.equal(await page.locator("a[href='/manager/enrich']").count(), 1);
  });
});
