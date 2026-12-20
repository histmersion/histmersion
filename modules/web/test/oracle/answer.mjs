const stepHeader = /^-- step (\d+) (.*)$/;
const viewportHeader = /^== (\S+) (\d+)x(\d+)$/;

export function parse(text) {
  const lines = text.split('\n');
  if (lines.at(-1) === '') lines.pop();
  const scenario = expectPrefix(lines[0], 'scenario ');
  const slice = expectPrefix(lines[1], 'slice ');
  const viewports = [];
  let at = 2;
  const boundary = index => index >= lines.length ||
    (lines[index] === '' && (index + 1 >= lines.length || stepHeader.test(lines[index + 1]) || viewportHeader.test(lines[index + 1])));
  while (at < lines.length) {
    if (lines[at] !== '') throw new Error(`line ${at + 1}: a blank line before a viewport, found ${JSON.stringify(lines[at])}`);
    const header = lines[at + 1]?.match(viewportHeader);
    if (!header) throw new Error(`line ${at + 2}: a viewport header, found ${JSON.stringify(lines[at + 1])}`);
    const viewport = { name: header[1], width: Number(header[2]), height: Number(header[3]), errors: [], blocked: [], steps: [] };
    at += 2;
    while (at < lines.length && lines[at].startsWith('page-error ')) viewport.errors.push(lines[at++].slice('page-error '.length));
    while (at < lines.length && lines[at].startsWith('blocked ')) viewport.blocked.push(lines[at++].slice('blocked '.length));
    while (at < lines.length && lines[at] === '' && stepHeader.test(lines[at + 1] ?? '')) {
      const [, number, step] = lines[at + 1].match(stepHeader);
      const address = expectPrefix(lines[at + 2], 'address ');
      const settled = expectPrefix(lines[at + 3], 'settled ');
      if (lines[at + 4] !== '-- requests') throw new Error(`line ${at + 5}: -- requests`);
      at += 5;
      const requests = [];
      while (lines[at] !== '-- aria') {
        if (at >= lines.length) throw new Error('an unterminated request list');
        requests.push(lines[at++]);
      }
      at += 1;
      const aria = [];
      while (!boundary(at)) aria.push(lines[at++]);
      viewport.steps.push({ number: Number(number), step, address, settled, requests, aria: aria.join('\n') });
    }
    viewports.push(viewport);
  }
  return { scenario, slice, viewports };
}

export function render(answer) {
  const lines = [`scenario ${answer.scenario}`, `slice ${answer.slice}`];
  for (const viewport of answer.viewports) {
    lines.push('', `== ${viewport.name} ${viewport.width}x${viewport.height}`);
    lines.push(...viewport.errors.map(error => `page-error ${error}`));
    lines.push(...viewport.blocked.map(url => `blocked ${url}`));
    for (const step of viewport.steps) {
      lines.push('', `-- step ${step.number} ${step.step}`, `address ${step.address}`, `settled ${step.settled}`, '-- requests');
      lines.push(...step.requests);
      lines.push('-- aria', step.aria);
    }
  }
  return `${lines.join('\n')}\n`;
}

function expectPrefix(line, prefix) {
  if (line === undefined || !line.startsWith(prefix)) throw new Error(`expected ${JSON.stringify(prefix)}, found ${JSON.stringify(line)}`);
  return line.slice(prefix.length);
}

const normalisations = [
  [/\s*· measuring…/g, ''],
  [/\b\d+(?:[.,]\d+)? ?(?:s|sec|min|h|d|seconds?|minutes?|hours?|days?|weeks?|months?|years?) ago\b/g, '{ago}'],
  [/\bjust now\b/g, '{ago}'],
  [/\b\d+(?:[.,]\d+)? ?(?:B|kB|KB|MB|GB|TB|KiB|MiB|GiB|TiB)\b/g, '{bytes}'],
  [/\b\d+ files?\b/g, '{files}'],
  [/\bhistmersion_[a-z0-9_]*_test\b/g, '{DATABASE}'],
];

export function normalised(text) {
  return normalisations.reduce((acc, [pattern, token]) => acc.replace(pattern, token), text);
}

export function normalisedAnswer(answer) {
  return {
    ...answer,
    viewports: answer.viewports.map(viewport => ({
      ...viewport,
      errors: viewport.errors.map(normalised),
      blocked: [...viewport.blocked].sort(),
      steps: viewport.steps.map(step => ({
        ...step,
        address: normalised(step.address),
        requests: [...new Set(step.requests.map(normalised))].sort(),
        aria: normalised(step.aria),
      })),
    })),
  };
}

function multisetDifference(left, right) {
  const counts = new Map();
  for (const item of right) counts.set(item, (counts.get(item) ?? 0) + 1);
  const only = [];
  for (const item of left) {
    const count = counts.get(item) ?? 0;
    if (count > 0) counts.set(item, count - 1);
    else only.push(item);
  }
  return only;
}

function differenceOf(where, part, frozen, replayed) {
  const missing = multisetDifference(frozen, replayed);
  const extra = multisetDifference(replayed, frozen);
  const reordered = missing.length === 0 && extra.length === 0 && frozen.join('\n') !== replayed.join('\n');
  return missing.length || extra.length || reordered ? [{ ...where, part, missing, extra, reordered }] : [];
}

export function compare(frozenAnswer, replayedAnswer) {
  const frozen = normalisedAnswer(frozenAnswer);
  const replayed = normalisedAnswer(replayedAnswer);
  const differences = [];
  if (frozen.scenario !== replayed.scenario) differences.push({ part: 'scenario', missing: [frozen.scenario], extra: [replayed.scenario], reordered: false });
  for (const viewport of frozen.viewports) {
    const other = replayed.viewports.find(candidate => candidate.name === viewport.name);
    if (!other) {
      differences.push({ viewport: viewport.name, part: 'viewport', missing: [viewport.name], extra: [], reordered: false });
      continue;
    }
    const where = { viewport: viewport.name };
    differences.push(...differenceOf(where, 'page-errors', viewport.errors, other.errors));
    differences.push(...differenceOf(where, 'blocked', viewport.blocked, other.blocked));
    for (const step of viewport.steps) {
      const at = { ...where, step: step.number };
      const replayedStep = other.steps.find(candidate => candidate.number === step.number);
      if (!replayedStep) {
        differences.push({ ...at, part: 'step', missing: [step.step], extra: [], reordered: false });
        continue;
      }
      differences.push(...differenceOf(at, 'address', [step.address], [replayedStep.address]));
      differences.push(...differenceOf(at, 'requests', step.requests, replayedStep.requests));
      differences.push(...differenceOf(at, 'aria', step.aria.split('\n'), replayedStep.aria.split('\n')));
    }
  }
  for (const viewport of replayed.viewports)
    if (!frozen.viewports.some(candidate => candidate.name === viewport.name))
      differences.push({ viewport: viewport.name, part: 'viewport', missing: [], extra: [viewport.name], reordered: false });
  return { matched: differences.length === 0, differences };
}

export function summary(differences, limit = 6) {
  return differences.map(difference => {
    const where = [difference.viewport, difference.step && `step ${difference.step}`].filter(Boolean).join(' ');
    const shown = list => list.slice(0, limit).map(line => `    ${line}`).join('\n') + (list.length > limit ? `\n    … ${list.length - limit} more` : '');
    return [`  ${where} ${difference.part}${difference.reordered ? ' (same lines, another order)' : ''}`,
      difference.missing.length ? `   frozen only:\n${shown(difference.missing)}` : '',
      difference.extra.length ? `   replayed only:\n${shown(difference.extra)}` : ''].filter(Boolean).join('\n');
  }).join('\n');
}
