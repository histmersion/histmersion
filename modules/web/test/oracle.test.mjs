import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { compare, normalised, normalisedAnswer, parse, render } from './oracle/answer.mjs';
import { itemised, needsOnly, redacted, redactions } from './oracle/capture.mjs';
import { fixtureAnswers, fixtureItemsFile, plan, readAnswer, readIndex, readScenarios, readSlices, repository, verdictOf } from './oracle/frozen.mjs';
import { databaseOf, jdbcUrlOf, refusedName, scratchConfig } from './oracle/server.mjs';
import { keyed, ownerKeyOf } from './oracle/key.mjs';

const index = readIndex(fixtureAnswers);
const answers = index.map(entry => [entry, readAnswer(fixtureAnswers, entry)]);
const scenarios = readScenarios();
const fixtureItems = JSON.parse(readFileSync(fixtureItemsFile, 'utf8')).items;

test('every frozen fixture answer matches the SHA-256 its index line froze', () => {
  assert.equal(answers.length, 69);
});

test('the index lists exactly the scenarios the fixture items reach, in scenarios.json order', () => {
  const reachable = scenarios.filter(scenario => needsOnly(scenario, fixtureItems)).map(scenario => `${scenario.area}/${scenario.name}`);
  assert.deepEqual(index.map(entry => entry.scenario), reachable);
});

test('rendering a parsed answer gives back its exact text, for every frozen answer', () => {
  for (const [entry, text] of answers) assert.equal(render(parse(text)), text, entry.file);
});

test('every answer holds the three viewports, each step with an address and its accessibility snapshot', () => {
  for (const [entry, text] of answers) {
    const answer = parse(text);
    assert.equal(answer.scenario, entry.scenario);
    assert.equal(answer.slice, entry.slice);
    assert.deepEqual(answer.viewports.map(v => v.name), ['phone', 'tablet', 'desktop'], entry.file);
    for (const viewport of answer.viewports) {
      const scenario = scenarios.find(s => `${s.area}/${s.name}` === entry.scenario);
      assert.equal(viewport.steps.length, scenario.steps.length, `${entry.file} ${viewport.name}`);
      for (const step of viewport.steps) assert.ok(step.address.startsWith('/') && step.aria.length > 0, `${entry.file} ${viewport.name} step ${step.number}`);
    }
  }
});

test('normalising is idempotent on every answer and on the figures it rewrites', () => {
  for (const [, text] of answers) {
    const once = normalised(text);
    assert.equal(normalised(once), once);
  }
  for (const sample of ['started 8 min ago · updated 5 min ago', '10.2 GB measured 1 min ago · measuring…', '26.8 GB free of 994.7 GB', '765.2 MB 73 files', 'just now', 'histmersion_m10_fixture_test'])
    assert.equal(normalised(normalised(sample)), normalised(sample));
});

test('relative times, host disk figures and the database name normalise to one token whatever their value', () => {
  assert.equal(normalised('started 8 min ago · updated 5 min ago'), normalised('started 2 h ago · updated 51 s ago'));
  assert.equal(normalised('10.2 GB measured 1 min ago · measuring…'), normalised('9.9 GB measured 3 s ago'));
  assert.equal(normalised('26.8 GB free of 994.7 GB'), normalised('101.3 GB free of 460.4 GB'));
  assert.equal(normalised('118.0 MB 1 file'), normalised('2.3 kB 12 files'));
  assert.equal(normalised('· histmersion_m10_fixture_test'), normalised('· histmersion_browser_replay_test'));
  assert.notEqual(normalised('3500 BCE–500 BCE'), normalised('3000 BCE–500 BCE'));
});

test('an answer compared with itself matches, and comparing is symmetric in whether it matches', () => {
  for (const [entry, text] of answers) assert.equal(compare(parse(text), parse(text)).matched, true, entry.file);
  const [first, second] = answers.map(([, text]) => parse(text));
  assert.equal(compare(first, second).matched, compare(second, first).matched);
});

test('a request, an address or an accessibility line that changes is reported where it changed', () => {
  const [, text] = answers.find(([entry]) => entry.scenario === 'routes/root');
  const frozen = parse(text);
  const changed = parse(text);
  const desktop = changed.viewports.find(v => v.name === 'desktop');
  desktop.steps[0].requests = desktop.steps[0].requests.map(line => line.replace('/api/config', '/api/configuration'));
  desktop.steps[0].address = '/elsewhere';
  desktop.steps[0].aria = desktop.steps[0].aria.replace('link "Library"', 'link "Books"');
  const verdict = compare(frozen, changed);
  assert.equal(verdict.matched, false);
  assert.deepEqual(verdict.differences.map(d => `${d.viewport} ${d.step} ${d.part}`).sort(), ['desktop 1 address', 'desktop 1 aria', 'desktop 1 requests']);
  const requests = verdict.differences.find(d => d.part === 'requests');
  assert.deepEqual(requests.missing, ['GET /api/config -> 200']);
  assert.deepEqual(requests.extra, ['GET /api/configuration -> 200']);
});

test('requests compare as a set, and a missing viewport is a difference', () => {
  const [, text] = answers.find(([entry]) => entry.scenario === 'routes/root');
  const reversed = parse(text);
  for (const viewport of reversed.viewports) for (const step of viewport.steps) step.requests = [...step.requests].reverse();
  assert.equal(compare(parse(text), reversed).matched, true);
  const shorter = parse(text);
  shorter.viewports.pop();
  assert.deepEqual(compare(parse(text), shorter).differences.map(d => d.part), ['viewport']);
  assert.deepEqual(normalisedAnswer(parse(text)).viewports[0].steps[0].requests, [...new Set(parse(text).viewports[0].steps[0].requests)].sort());
});

test('a scenario replays only once its slice is built, and a pending scenario of a built slice stays notYet', () => {
  const none = readSlices();
  assert.deepEqual(plan(index, scenarios, none).map(step => step.entry.scenario), index.map(entry => entry.scenario));
  const s1 = { built: new Set(['S1']), pending: new Map([['windows/two-open', 'waits for S6']]) };
  const verdicts = plan(index, scenarios, s1);
  assert.deepEqual(verdicts.filter(step => step.state === 'replay').map(step => step.entry.scenario), ['routes/root', 'windows/key', 'windows/about']);
  assert.equal(verdictOf({ slice: 'S1', scenario: 'windows/two-open' }, s1).reason, 'waits for S6');
  assert.equal(verdictOf({ slice: 'S3', scenario: 'routes/explore' }, s1).state, 'notYet');
});

test('the slice state names only slices of the plan, and every pending scenario exists', () => {
  const slices = readSlices();
  for (const slice of slices.built) assert.match(slice, /^S(1[0-2]|[1-9])$/);
  for (const scenario of slices.pending.keys()) assert.ok(index.some(entry => entry.scenario === scenario), scenario);
});

test('items fill a scenario\'s steps URL-encoded, and a missing item is refused', () => {
  const goal = scenarios.find(s => s.area === 'routes' && s.name === 'goal');
  assert.deepEqual(itemised(goal, { GOAL: 'a b' }).steps, [{ goto: '/research/goals/a%20b' }]);
  assert.throws(() => itemised(goal, {}), /no item GOAL/);
  assert.equal(needsOnly(scenarios.find(s => s.name === 'job'), fixtureItems), false);
});

test('host paths are redacted to the tokens the frozen answers use, the scratch directory before the home', () => {
  const pairs = redactions({ repository, scratch: '/tmp/scratch-x' });
  assert.equal(redacted(`${repository}/modules/web · /tmp/scratch-x/data`, pairs), '{MASTER}/modules/web · {SCRATCH}/data');
});

test('the harness writes only to a *_test database, and the jdbc URL round-trips', () => {
  assert.equal(refusedName('histmersion_browser_replay_test'), null);
  assert.match(refusedName('histmersion'), /refusing/);
  assert.match(refusedName('histmersion_test_copy'), /refusing/);
  const database = databaseOf('jdbc:postgresql://127.0.0.1:55473/histmersion_m10_next_test');
  assert.deepEqual(database, { host: '127.0.0.1', port: 55473, name: 'histmersion_m10_next_test' });
  assert.equal(jdbcUrlOf(database), 'jdbc:postgresql://127.0.0.1:55473/histmersion_m10_next_test');
});

test('the server\'s settings put every path it writes under the scratch directory', () => {
  const config = scratchConfig('/tmp/scratch-y');
  for (const line of config.split('\n').filter(line => line.includes('"'))) assert.match(line, /"\/tmp\/scratch-y\//);
});

test('the owner key is the first non-blank line of its file, and it is sent as a bearer token', () => {
  assert.equal(ownerKeyOf('\n  abc123  \nsecond\n'), 'abc123');
  assert.equal(ownerKeyOf('only'), 'only');
  assert.throws(() => ownerKeyOf(' \n\n'), /no key/);
  assert.deepEqual(keyed('abc123'), { authorization: 'Bearer abc123' });
  assert.deepEqual(keyed(undefined), {});
});
