export const INPUT = 100;

export const budgets = {
  firstRender: { mapMs: 1500, markersMs: 2000, listMs: 2000, longTaskMax: 200 },
  memoryAfterLoad: { heapMB: 45, listeners: 1200 },
  mapPan: { inputP95: INPUT, longTaskMax: 150, droppedPct: 15 },
  timelineDrag: { inputP95: INPUT, longTaskMax: 150, droppedPct: 15, releaseToListMs: 600 },
  hoverCards: { shownMax: INPUT, filledMax: INPUT, warmMax: INPUT },
  filterTyping: { keyP95: INPUT, keyMax: 150, suggestMs: 400, previewToListMs: 250 },
  articleOpen: { windowMs: INPUT, contentMs: 300 },
  rangeAreas: { drawnMs: 3000, 'load.longTaskMax': 200, 'drag.inputP95': INPUT, 'drag.droppedPct': 15 },
  memoryRangeAreas: { heapMB: 110 },
  eventLayer: { drawnMs: 2500, longTaskMax: 200, 'pan.inputP95': 200, 'pan.longTaskMax': 250, 'pan.droppedPct': 12,
    'zoom.longTaskMax': 150, 'zoom.droppedPct': 8 },
  memoryEventLayer: { heapMB: 75, nodes: 12000, listeners: 2000 },
  readableMap: { drawnMs: 4000, longTaskMax: 200, 'pan.inputP95': INPUT, 'pan.longTaskMax': 150, 'pan.droppedPct': 15,
    'zoom.longTaskMax': 150, 'zoom.droppedPct': 15, 'options.inputP95': INPUT, 'options.longTaskMax': 150 },
  memoryReadableMap: { heapMB: 110 },
  physicalMap: { drawnMs: 4000, longTaskMax: 200, 'pan.inputP95': INPUT, 'pan.longTaskMax': 150, 'pan.droppedPct': 15,
    'zoom.longTaskMax': 150, 'zoom.droppedPct': 15, 'options.inputP95': INPUT, 'options.longTaskMax': 150 },
  memoryPhysicalMap: { heapMB: 110 },
  playback: { longTaskMax: 150, droppedPct: 15, findingsRequestsPerSecond: 1, outlineUploadsPerSecond: 6, stillFramesPct: 60 },
  clusterZoom: { notAnimated: 0, longTaskMax: 50, droppedPct: 15 },
  fullLoadZoom: { longTaskMax: 50, droppedPct: 15 },
  library: { clickMs: INPUT, keyMs: INPUT, pageMs: INPUT, rows: 50 },
};

export const shell = 'shell';

export const firstRenderParts = { fcpMs: shell, shellMs: shell, longTasks: shell, longTaskMs: shell, longTaskMax: shell, mapMs: 'S3', markersMs: 'S4', listMs: 'S5' };

export const suites = [
  { name: 'budgets: first render, map pan, timeline drag, hover cards, filter typing, article open',
    figures: [['firstRender', shell], ['memoryAfterLoad', shell], ['mapPan', 'S3'], ['timelineDrag', 'S5'], ['hoverCards', 'S4'],
      ['filterTyping', 'S5'], ['articleOpen', 'S6']] },
  { name: 'budgets: the boundaries over a whole range (1 600 shapes) load and drag without long stalls',
    figures: [['rangeAreas', 'S3'], ['memoryRangeAreas', 'S3']] },
  { name: 'budgets: the events layer draws 2 400 markers, pans and zooms smoothly',
    figures: [['eventLayer', 'S4'], ['memoryEventLayer', 'S4']] },
  { name: 'budgets: Readable with the full overlay load draws, pans and zooms within the pan\'s budget',
    figures: [['readableMap', 'S3'], ['memoryReadableMap', 'S3']] },
  { name: 'budgets: Physical with the full overlay load draws, pans and zooms within the pan\'s budget',
    figures: [['physicalMap', 'S3'], ['memoryPhysicalMap', 'S3']] },
  { name: 'budgets: playback draws every frame from what it holds, the states restyled in place',
    figures: [['playback', 'S5']] },
  { name: 'budgets: in a 1920×1080 window a zoom animates the bubbles without a long frame',
    figures: [['clusterZoom', 'S4']] },
  { name: 'budgets: at 1920×1080 with every layer on, an animated zoom holds no long frame',
    figures: [['fullLoadZoom', 'S4']] },
  { name: 'budgets: at 390×844 with every layer on, an animated zoom holds no long frame',
    figures: [['fullLoadZoom', 'S4']] },
  { name: 'budgets: Library\'s table and reading pane answer within 100 ms, a page at a time',
    figures: [['library', 'S6']] },
];

const at = (measured, path) => path.split('.').reduce((value, key) => value?.[key], measured);

export function overBudget(name, measured, budget = budgets[name]) {
  return Object.entries(budget).flatMap(([key, max]) => {
    const value = at(measured, key);
    if (typeof value !== 'number') return [`${name}.${key} was not measured`];
    return value <= max ? [] : [`${name}.${key} = ${value}, over its budget of ${max}`];
  });
}

export const isBuilt = (slice, built) => slice === shell || built.has(slice);

export function builtBudget(budget, parts, built) {
  return Object.fromEntries(Object.entries(budget).filter(([key]) => !(key in parts) || isBuilt(parts[key], built)));
}
