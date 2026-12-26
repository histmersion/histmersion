import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { chromium } from 'playwright';
import { compare, parse, summary } from './oracle/answer.mjs';
import { capture, itemised, redactions } from './oracle/capture.mjs';
import { fixtureAnswers, plan, readAnswer, readIndex, readScenarios, readSlices, repository, seedScript } from './oracle/frozen.mjs';
import { databaseOf, dropDatabase, freshDatabase, serverClasspath, startNext } from './oracle/server.mjs';

const answersDir = resolve(process.env.HISTMERSION_REPLAY_ANSWERS ?? fixtureAnswers);
const runningServer = process.env.HISTMERSION_REPLAY_SERVER_URL;
const runningKey = process.env.HISTMERSION_TOKEN;
const itemsFile = process.env.HISTMERSION_REPLAY_ITEMS;
const outDir = process.env.HISTMERSION_REPLAY_OUT ? resolve(process.env.HISTMERSION_REPLAY_OUT) : null;
const captureAll = process.env.HISTMERSION_REPLAY_ALL === '1';
const cluster = process.env.HISTMERSION_TEST_DB_URL;
const classpath = serverClasspath();

const unavailable = runningServer
  ? (!itemsFile ? 'HISTMERSION_REPLAY_SERVER_URL needs HISTMERSION_REPLAY_ITEMS, the items its answers name'
    : !runningKey ? 'HISTMERSION_REPLAY_SERVER_URL needs HISTMERSION_TOKEN, the owner key that server wrote to owner.key'
    : null)
  : !cluster ? 'HISTMERSION_TEST_DB_URL is unset: no PostgreSQL cluster to make a fresh *_test database on'
  : !classpath ? 'HISTMERSION_SERVER_CLASSPATH is unset: no next server to start (scripts/dev/m10/classpath.mjs writes it)'
  : null;

function seed(serverUrl, key, items) {
  const done = spawnSync(process.execPath, [seedScript, items], { env: { ...process.env, HISTMERSION_SERVER_URL: serverUrl, HISTMERSION_TOKEN: key }, encoding: 'utf8' });
  if (done.status !== 0) throw new Error(`the fixture seed failed through next's operations:\n${done.stderr || done.stdout}`);
  return JSON.parse(readFileSync(items, 'utf8')).items;
}

test(`next's page replays S0's frozen scenarios in index order (${answersDir})`, { skip: unavailable ?? false, timeout: 3 * 60 * 60 * 1000 }, async () => {
  const index = readIndex(answersDir);
  const steps = plan(index, readScenarios(), readSlices());
  let server = null;
  let database = null;
  let serverUrl = runningServer;
  let key = runningKey;
  let items;
  const browser = await chromium.launch({ headless: true });
  const counts = { matched: 0, differ: 0, notYet: 0 };
  const differing = [];
  try {
    if (!runningServer) {
      database = freshDatabase(databaseOf(cluster), 'histmersion_browser_replay_test');
      server = await startNext({ classpath, database });
      serverUrl = server.url;
      key = server.key;
      const seeded = join(server.scratch, 'items.json');
      items = seed(serverUrl, key, seeded);
    } else {
      items = JSON.parse(readFileSync(resolve(itemsFile), 'utf8')).items;
    }
    const pairs = redactions({ repository, scratch: server?.scratch });
    for (const step of steps) {
      const name = step.entry.scenario;
      if (step.state === 'notYet' && !captureAll) {
        counts.notYet += 1;
        console.log(`# notYet ${name}: ${step.reason}`);
        continue;
      }
      const replayed = await capture(browser, serverUrl, key, itemised(step.scenario, items), pairs);
      if (outDir) {
        const file = join(outDir, `${name}.txt`);
        mkdirSync(dirname(file), { recursive: true });
        writeFileSync(file, replayed);
      }
      if (step.state === 'notYet') {
        counts.notYet += 1;
        console.log(`# notYet ${name}: ${step.reason} (captured)`);
        continue;
      }
      const verdict = compare(parse(readAnswer(answersDir, step.entry)), parse(replayed));
      if (verdict.matched) {
        counts.matched += 1;
        console.log(`# matched ${name}`);
      } else {
        counts.differ += 1;
        differing.push(`${name}\n${summary(verdict.differences)}`);
        console.log(`# differs ${name}`);
      }
    }
  } finally {
    await browser.close();
    if (server) await server.stop();
    if (database) dropDatabase(database);
  }
  console.log(`# replay: ${counts.matched} matched, ${counts.differ} differ, ${counts.notYet} notYet, of ${steps.length}`);
  assert.equal(counts.matched + counts.differ + counts.notYet, steps.length);
  assert.deepEqual(differing, [], `scenarios of built slices that differ from master's frozen answers:\n${differing.join('\n')}`);
});
