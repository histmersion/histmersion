import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';

const [logFile, outFile] = process.argv.slice(2);
if (!logFile || !outFile) {
  console.error('usage: node budget-figures.mjs <log of HISTMERSION_PERF_REPORT=1 npm run budgets:local> <figures.json>');
  process.exit(2);
}

const runs = {};
let run = null;
for (const line of readFileSync(resolve(logFile), 'utf8').split('\n')) {
  const speed = line.match(/^# budgets: CPU (at full speed|throttled (\d+)×)/);
  if (speed) {
    run = speed[2] ? `throttled${speed[2]}x` : 'fullSpeed';
    runs[run] = { figures: {}, passed: [], failed: [] };
    continue;
  }
  if (!run) continue;
  const figure = line.match(/^# ([A-Za-z]+(?: \d+x\d+)?) (\{.*\})$/);
  if (figure) {
    const name = figure[1] in runs[run].figures ? `${figure[1]}#2` : figure[1];
    runs[run].figures[name] = JSON.parse(figure[2]);
    continue;
  }
  const outcome = line.match(/^(✔|✖) (budgets: .*?) \(\d+(?:\.\d+)?ms\)$/);
  const list = outcome && runs[run][outcome[1] === '✔' ? 'passed' : 'failed'];
  if (list && !list.includes(outcome[2])) list.push(outcome[2]);
}
writeFileSync(resolve(outFile), `${JSON.stringify(runs, null, 1)}\n`);
for (const [name, r] of Object.entries(runs)) console.log(`${name}: ${r.passed.length} passed, ${r.failed.length} failed, ${Object.keys(r.figures).length} figures`);
