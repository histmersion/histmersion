import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { budgets, builtBudget, firstRenderParts, INPUT, isBuilt, overBudget, shell, suites } from './budgets/figures.mjs';
import { repository } from './oracle/frozen.mjs';

const master = JSON.parse(readFileSync(join(repository, 'modules/server/util/src/test/resources/oracle/web/budgets-master.json'), 'utf8'));

test('the budget suites are master\'s ten budget tests, by name and in order', () => {
  assert.deepEqual(suites.map(suite => suite.name), master.fullSpeed.passed);
});

test('every figure master recorded has a budget here, and every suite figure is budgeted', () => {
  const recorded = Object.keys(master.fullSpeed.figures).map(name => name.replace(/( \d+x\d+)?(#\d+)?$/, '')).filter(name => name !== 'browser');
  for (const name of recorded) assert.ok(name in budgets, name);
  for (const suite of suites) for (const [figure] of suite.figures) assert.ok(figure in budgets, figure);
});

test('master\'s full-speed figures meet these budgets, so the bar is the one master passed', () => {
  const problems = Object.entries(master.fullSpeed.figures)
    .filter(([name]) => name !== 'browser' && !/ \d+x\d+$/.test(name))
    .flatMap(([name, figures]) => overBudget(name.replace(/#\d+$/, ''), figures));
  assert.deepEqual(problems, []);
});

test('a hover or a keystroke answers within 100 ms in every budget that measures one', () => {
  assert.equal(INPUT, 100);
  for (const [name, key] of [['hoverCards', 'shownMax'], ['hoverCards', 'filledMax'], ['hoverCards', 'warmMax'], ['filterTyping', 'keyP95'], ['library', 'keyMs'], ['library', 'clickMs'], ['articleOpen', 'windowMs']])
    assert.equal(budgets[name][key], 100, `${name}.${key}`);
});

test('a figure over its budget, or not measured, is reported, and one within it is not', () => {
  assert.deepEqual(overBudget('articleOpen', { windowMs: 100, contentMs: 300 }), []);
  assert.deepEqual(overBudget('articleOpen', { windowMs: 101, contentMs: 300 }), ['articleOpen.windowMs = 101, over its budget of 100']);
  assert.deepEqual(overBudget('articleOpen', { windowMs: 1 }), ['articleOpen.contentMs was not measured']);
  assert.deepEqual(overBudget('rangeAreas', { drawnMs: 1, load: { longTaskMax: 1 }, drag: { inputP95: 1, droppedPct: 16 } }), ['rangeAreas.drag.droppedPct = 16, over its budget of 15']);
});

test('the first render holds only the parts of built slices to their budget, the shell always', () => {
  assert.deepEqual(builtBudget(budgets.firstRender, firstRenderParts, new Set()), { longTaskMax: 200 });
  assert.deepEqual(builtBudget(budgets.firstRender, firstRenderParts, new Set(['S3', 'S4', 'S5'])), budgets.firstRender);
  assert.equal(isBuilt(shell, new Set()), true);
  assert.equal(isBuilt('S3', new Set()), false);
});
