import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";
import { sample } from "./wire-samples.mjs";

const runs = sample("automation/runs");
const detail = sample("automation/run-detail");
const runId = detail.run.id;
const listed = (url) => {
  const statuses = url.searchParams.getAll("status");
  const shown = statuses.length === 0 || statuses.includes("running") ? runs.runs : [];
  return { ...runs, runs: shown, page: { ...runs.page, total: shown.length } };
};
const answers = {
  "/api/agents/runs": listed,
  "/api/agents/run-counts": { total: 1, states: [{ status: "queued", count: 0 }, { status: "running", count: 1 }] },
  [`/api/agents/runs/${runId}`]: { ...detail, steps: [] },
  "/api/agents/autopilot": {
    ...sample("automation/autopilot"),
    goals: [{
      slug: "bronze-age", title: "The Bronze Age", stage: "seeding", parent: null, managers: [], sources: 3,
      articles: 1, openApprovals: 1, lastActivity: null, doneLastWeek: 0, open: 3, etaDays: null,
    }],
  },
  "/api/agents/approvals": sample("automation/approvals"),
  "/api/agents/approvals/digest": sample("automation/approvals-digest"),
  "/api/agents/managers": sample("automation/managers"),
  "/api/agents/scheduler": sample("automation/scheduler"),
  "/api/agents/schedule": sample("automation/schedule"),
  "/api/goals": sample("automation/goals"),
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
    await page.getByRole("heading", { name: "Research", exact: true }).waitFor();
    await page.getByText("Research agents are working").waitFor();
    await page.getByText("1 running now · 3 waiting their turn").waitFor();
    await page.locator(".research-decisions .decision-row").first().waitFor();
    assert.equal(await page.locator(".research-decisions .decision-row").count(), 2);
    await page.locator(".goal-progress", { hasText: "Blocked: waits for your decision" }).waitFor();
    await page.locator(".goal-progress").waitFor({ timeout: 5000 }).catch(async () => {
      assert.fail(await page.locator(".research-overview").innerText());
    });
    await page.waitForFunction(() => document.querySelector(".goal-progress .meter")?.getAttribute("aria-label")?.includes("25%"),
      null, { timeout: 5000 }).catch(async () => assert.fail(await page.locator(".research-overview").innerText()));
    assert.equal(await page.locator(".goal-progress .meter").getAttribute("aria-label"), "The Bronze Age: 25% of its steps done");
    await page.getByText("today 1.25 USD, 70.8M tokens").first().waitFor();
    await page.getByText("3 legal open-access works in the ingest backlog (~2 more days at the current allowance)").first().waitFor();
    await page.getByRole("heading", { name: "What runs next" }).waitFor();
    await page.getByText("last pass 12 s ago (live, at 2026-12-20T11:59:48Z)").first().waitFor();
    const upcoming = page.locator("tr", { hasText: "watch-bronze-age: 0 6 * * * · at 2026-12-21T06:00:00Z" });
    await upcoming.waitFor();
    assert.match(await upcoming.innerText(), /bronze-age[\s\S]*2026-12-21T06:00:00Z[\s\S]*no-place/);
    await page.locator(".pill", { hasText: "2 need your decision" }).waitFor();
    await page.locator(".pill", { hasText: "Agents working · 1 running" }).waitFor();
    await page.locator(".pill", { hasText: "2 need your decision" }).click();
    await page.waitForURL(/\/research\/decisions$/);
    await page.getByRole("heading", { name: "Needs your decision" }).waitFor();
    await page.getByText("Waiting for a person: 2 approvals, 1 manager item held for a person").waitFor();
    await page.getByText("Waiting: 6 goals with an approved plan are unfinished (the limit is 5); a person may still approve one.").waitFor();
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
    await page.getByRole("heading", { name: "Agent run · Enrich a source" }).waitFor();
    await page.locator(".run-head", { hasText: "smith2020" }).waitFor();
    await page.getByText("No step has run yet.").waitFor();
    assert.equal(await page.locator("a[href='/manager/enrich']").count(), 1);
  });
});

const providerAnswers = () => {
  let on = true;
  const standing = (changes) => ({
    noneUsable: !on,
    providers: [{ provider: "local", plugin: "ai-local", title: "Local models", state: on ? "On" : "Off" }],
    roles: [on
      ? { role: "reviewer", standing: "Runs", model: "local:zzModel", notReady: [] }
      : { role: "reviewer", standing: "Unusable", model: null,
        notReady: [{ model: "local:zzModel", reason: "Off", detail: "its provider's plugin ai-local is switched off" }] }],
    changes,
  });
  return {
    ...answers,
    "/api/agents/providers": () => standing([]),
    "/api/agents/providers/local": () => {
      on = !on;
      return standing([`local switched ${on ? "on" : "off"}`]);
    },
  };
};

const providersAsked = (page) => page.waitForFunction(() =>
  performance.getEntriesByType("resource").some((entry) => entry.name.endsWith("/api/agents/providers")));

test("#116: a provider is switched off and on from the models page; with none usable the goals page says so", { timeout: 60000 }, async () => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked, {
    permissions: ["research.read", "research.write", "settings.read", "settings.write", "settings.admin"],
    answers: providerAnswers(),
  });
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const page = await (await browser.newContext({ viewport: { width: 1440, height: 900 } })).newPage();
    const thrown = [];
    page.on("pageerror", (error) => thrown.push(error.message));
    await page.goto(`${server.origin}/research/goals`);
    await page.getByRole("heading", { name: "Goals", exact: true }).waitFor();
    await providersAsked(page);
    assert.equal(await page.locator(".ai-banner").count(), 0);
    await page.goto(`${server.origin}/research/models`);
    await page.getByRole("heading", { name: "AI providers" }).waitFor();
    await page.locator("tr", { hasText: "local:zzModel" }).waitFor();
    await page.getByRole("button", { name: "Switch local off" }).click();
    await page.getByRole("group", { name: /last provider that is on/ }).getByRole("button", { name: "Switch local off" }).click();
    await page.getByText("local switched off").waitFor();
    await page.locator("tr", { hasText: "its provider's plugin ai-local is switched off" }).waitFor();
    assert.ok(server.requests.includes("/api/agents/providers/local"));
    await page.goto(`${server.origin}/research/goals`);
    const banner = page.locator(".ai-banner[role=alert]");
    await banner.waitFor();
    assert.match(await banner.innerText(), /AI: none usable/);
    await page.goto(`${server.origin}/research/models`);
    await page.getByRole("button", { name: "Switch local on" }).click();
    await page.getByText("local switched on").waitFor();
    await page.goto(`${server.origin}/research/goals`);
    await page.getByRole("heading", { name: "Goals", exact: true }).waitFor();
    await providersAsked(page);
    assert.equal(await page.locator(".ai-banner").count(), 0);
    assert.deepEqual(thrown, [], "application JavaScript errors");
  } finally {
    await browser.close();
    await server.close();
  }
});
