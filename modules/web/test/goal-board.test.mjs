import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";
import { sample } from "./wire-samples.mjs";

const board = sample("automation/goal-board");
const moved = { ...sample("automation/goals").goals[0], slug: "bronze-age-trade", title: "Bronze Age trade" };

const answers = (reading) => ({
  "/api/goal-board": board,
  "/api/goals": sample("automation/goals"),
  "/api/goals/bronze-age-trade": moved,
  "/api/goals/tin-routes": { ...moved, slug: "tin-routes", title: "Tin routes" },
  "/api/reading": reading,
});

const withBoard = async ({ permissions, reading = [] }, run) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked, { permissions, answers: answers(reading) });
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const page = await (await browser.newContext({ viewport: { width: 1600, height: 1000 } })).newPage();
    const thrown = [];
    page.on("pageerror", (error) => thrown.push(error.message));
    await page.goto(`${server.origin}/research/goals#open=goal-board`);
    await page.locator(".goal-board .goal-card").first().waitFor();
    await run(page, server);
    assert.deepEqual(thrown, [], "application JavaScript errors");
  } finally {
    await browser.close();
    await server.close();
  }
};

const cardOf = (page, title) =>
  page.locator(".goal-card", { has: page.locator(".goal-card-title", { hasText: new RegExp(`^${title}$`) }) });
const count = (server, path) => server.requests.filter((request) => request === path).length;
const eventually = async (holds, what) => {
  const until = Date.now() + 5000;
  while (!holds()) {
    assert.ok(Date.now() < until, what);
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
};

test("the goal board shows a lane per top-level goal, cards in their status's column, and what is worked on now", { timeout: 60000 }, async () => {
  await withBoard({ permissions: ["research.read", "research.write", "personal.read"] }, async (page) => {
    const lanes = page.locator(".goal-board-lane");
    assert.equal(await lanes.count(), 2);
    await lanes.nth(0).locator(".goal-board-lane-head", { hasText: "The Bronze Age" }).waitFor();
    await lanes.nth(1).locator(".goal-board-lane-head", { hasText: "Other goals" }).waitFor();
    const cells = lanes.nth(0).locator(".goal-board-cell");
    assert.equal(await cells.count(), 5);
    await cells.nth(0).locator(".goal-card-title", { hasText: "Bronze Age trade" }).waitFor();
    await cells.nth(1).locator(".goal-card-title", { hasText: "The Bronze Age" }).waitFor();
    await cells.nth(2).locator(".goal-card-title", { hasText: "Tin routes" }).waitFor();
    const root = cardOf(page, "The Bronze Age");
    await root.locator(".goal-card-icon.is-working", { hasText: "⚙ 1" }).waitFor();
    await root.locator(".goal-card-icon.is-new", { hasText: "✦ 1" }).waitFor();
    await root.getByText("1 of 2 articles reviewed · with sub-goals 3/6").waitFor();
    await root.getByText("Sub-goals: 1 planned · 1 compiled").waitFor();
    assert.equal(await root.locator(".meter").getAttribute("aria-label"), "The Bronze Age: 50% of its articles reviewed");
    await cardOf(page, "Bronze Age trade").locator(".goal-card-icon.is-new").click();
    await cardOf(page, "Bronze Age trade").locator(".goal-card-articles a", { hasText: "Trade in the Bronze Age" }).waitFor();
    assert.equal(await cardOf(page, "Tin routes").locator(".goal-card-icon").count(), 0);
  });
});

test("an article the person saw when last opening its goal is no longer new", { timeout: 60000 }, async () => {
  const reading = [{ kind: "goal", id: "bronze-age-trade", title: "Bronze Age trade", read: false, readAt: null,
    openedAt: "2026-12-19T10:00:00Z" }];
  await withBoard({ permissions: ["research.read", "personal.read"], reading }, async (page) => {
    await page.waitForFunction(() => document.querySelectorAll(".goal-card-icon.is-new").length === 0, null, { timeout: 5000 });
  });
});

test("a folded lane keeps only its root and stays folded after a reload", { timeout: 60000 }, async () => {
  await withBoard({ permissions: ["research.read"] }, async (page) => {
    const lane = page.locator(".goal-board-lane").nth(0);
    await lane.getByRole("button", { name: "Fold the lane" }).click();
    await page.waitForFunction(() => document.querySelectorAll(".goal-board-lane")[0].querySelectorAll(".goal-card").length === 1);
    assert.match(page.url(), /boardFold=bronze-age/);
    await page.reload();
    await page.locator(".goal-board .goal-card").first().waitFor();
    assert.equal(await page.locator(".goal-board-lane").nth(0).locator(".goal-card").count(), 1);
    await page.locator(".goal-board-lane").nth(0).getByRole("button", { name: "Show the lane" }).click();
    await page.waitForFunction(() => document.querySelectorAll(".goal-board-lane")[0].querySelectorAll(".goal-card").length === 3);
  });
});

test("the move menu and a drag send the same status change; a risky move asks first", { timeout: 60000 }, async () => {
  await withBoard({ permissions: ["research.read", "research.write"] }, async (page, server) => {
    const loads = count(server, "/api/goal-board");
    await cardOf(page, "Bronze Age trade").locator("select.goal-card-move").selectOption("seeding");
    await page.waitForFunction(() => document.body.innerText.includes("Moved Bronze Age trade."));
    assert.equal(count(server, "/api/goals/bronze-age-trade"), 1);
    await eventually(() => count(server, "/api/goal-board") > loads, "the board reloads after a move");
    const transfer = await page.evaluateHandle(() => new DataTransfer());
    await cardOf(page, "Tin routes").dispatchEvent("dragstart", { dataTransfer: transfer });
    const done = page.locator(".goal-board-lane").nth(0).locator(".goal-board-cell").nth(4);
    await done.dispatchEvent("dragover", { dataTransfer: transfer });
    await done.dispatchEvent("drop", { dataTransfer: transfer });
    await eventually(() => count(server, "/api/goals/tin-routes") === 1, `a drop sends the move: ${server.requests.slice(-6)}`);
    await page.waitForFunction(() => document.body.innerText.includes("Moved Tin routes."));
    await cardOf(page, "The Bronze Age").locator("select.goal-card-move").selectOption("done");
    const asked = page.getByRole("alertdialog");
    await asked.getByText("2 of its sub-goals are not done yet", { exact: false }).waitFor();
    await asked.getByRole("button", { name: "Keep it" }).click();
    assert.equal(await page.getByRole("alertdialog").count(), 0);
    assert.equal(count(server, "/api/goals/bronze-age"), 0);
  });
});

test("a reader sees the board without move menus or drag handles", { timeout: 60000 }, async () => {
  await withBoard({ permissions: ["research.read"] }, async (page) => {
    assert.equal(await page.locator("select.goal-card-move").count(), 0);
    assert.equal(await page.locator(".goal-card[draggable='true']").count(), 0);
  });
});
