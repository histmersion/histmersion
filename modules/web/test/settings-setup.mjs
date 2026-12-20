import assert from "node:assert/strict";

export const settingsRoute = "/settings/general";
export const setupRoute = "/setup";

export async function settingsDraftBudget(page, maximumMs) {
  await page.goto(settingsRoute);
  await page.locator(".setting-row input[type=text]:enabled").first().waitFor();
  const measured = await page.evaluate(async () => {
    const control = document.querySelector(".setting-row input[type=text]:enabled");
    const undo = [...document.querySelectorAll(".settings-save button")]
      .find(button => button.textContent === "Undo");
    if (!control || !undo) throw new Error("Settings form did not load");
    const original = control.value;
    const started = performance.now();
    control.value = `${original} benchmark`;
    control.dispatchEvent(new Event("input", { bubbles: true }));
    await new Promise(resolve => requestAnimationFrame(resolve));
    const typingMs = performance.now() - started;
    const changed = Boolean(control.closest(".setting-row").classList.contains("is-changed"));
    const undoStarted = performance.now();
    undo.click();
    await new Promise(resolve => requestAnimationFrame(resolve));
    return { typingMs, undoMs: performance.now() - undoStarted, changed, restored: control.value === original };
  });
  assert(measured.changed);
  assert(measured.restored);
  assert(measured.typingMs <= maximumMs, `Settings typing took ${measured.typingMs} ms`);
  assert(measured.undoMs <= maximumMs, `Settings undo took ${measured.undoMs} ms`);
  return measured;
}

export async function setupStepBudget(page, maximumMs) {
  await page.goto(setupRoute);
  await page.getByRole("button", { name: "Continue", exact: true }).waitFor();
  const measured = await page.evaluate(async () => {
    const button = [...document.querySelectorAll("button")].find(button => button.textContent === "Continue");
    const started = performance.now();
    button.click();
    await new Promise(resolve => requestAnimationFrame(resolve));
    return { durationMs: performance.now() - started, heading: document.querySelector("h1")?.textContent };
  });
  assert.equal(measured.heading, "Finding open papers");
  assert(measured.durationMs <= maximumMs, `Setup step took ${measured.durationMs} ms`);
  return measured;
}
