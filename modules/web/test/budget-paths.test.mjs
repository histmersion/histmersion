import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { firstRenderParts, isBuilt, suites } from './budgets/figures.mjs';
import { framesOf, measured, percentile } from './budgets/paths.mjs';
import { readSlices } from './oracle/frozen.mjs';
import { basemapFixture } from './oracle/server.mjs';

test('every figure of a built slice has a path that measures it', () => {
  const { built } = readSlices();
  const missing = suites.flatMap(suite => suite.figures)
    .filter(([figure, slice]) => isBuilt(slice, built) && !measured[figure])
    .map(([figure]) => figure);
  assert.deepEqual([...new Set(missing)], []);
  assert.ok(isBuilt(firstRenderParts.mapMs, built), 'the first render measures the map once S3 is built');
});

test('a percentile is a value of the sample, monotone in p, and zero for no sample', () => {
  const sample = [5, 1, 9, 3, 7];
  assert.equal(percentile([], 95), 0);
  assert.deepEqual([0, 25, 50, 75, 95, 100].map(p => percentile(sample, p)), [1, 3, 5, 7, 9, 9]);
  for (const p of [10, 30, 60, 90]) assert.ok(percentile(sample, p) <= percentile(sample, p + 10));
});

test('frames that take over one and a half periods are dropped, and inputs are read as latencies', () => {
  const frames = [0, 16.7, 33.4, 50.1, 100.2, 116.9];
  const figures = framesOf([{ latency: 12 }, { latency: 40 }], frames, [{ start: 0, duration: 80 }]);
  assert.equal(figures.frames, 5);
  assert.equal(figures.droppedPct, 20);
  assert.equal(figures.inputP95, 40);
  assert.equal(figures.longTaskMax, 80);
  assert.deepEqual(framesOf([], [], []).droppedPct, 0);
});

test('the base-map fixture the replay serves holds every layer master captured with', () => {
  for (const layer of ['vector', 'terrain', 'labels', 'bathymetry'])
    assert.ok(existsSync(join(basemapFixture, `${layer}.pmtiles`)), layer);
  assert.deepEqual(readdirSync(join(basemapFixture, 'terrain-focus')), ['argolid.pmtiles']);
});
