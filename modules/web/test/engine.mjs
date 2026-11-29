// The browser engine the regressions and budgets run in: HISTMERSION_TEST_BROWSER=chromium (the default) or
// firefox. The map is drawn by WebGL; Chromium is launched on the GPU on macOS (Metal) unless
// HISTMERSION_TEST_GPU=0 (its software rasteriser, the map's no-GPU path); without a GPU, the regressions of the GPU
// path tell their pages a GPU renderer (standInGpu), so that path is tested too, drawn by the CPU; Firefox draws WebGL
// as it would for a person (on macOS: the GPU). What only Chromium can measure (CDP: the heap, listener counts, forced
// garbage collection) is answered as `null` in Firefox, and the budgets name those figures.
import { chromium, firefox } from 'playwright';

export const engineName = (process.env.HISTMERSION_TEST_BROWSER || 'chromium').toLowerCase();
if (!['chromium', 'firefox'].includes(engineName)) throw new Error(`HISTMERSION_TEST_BROWSER=${engineName}: chromium or firefox`);
export const isChromium = engineName === 'chromium';
export const isFirefox = engineName === 'firefox';

export function gpuArgs() {
  if (!isChromium) return [];
  const want = process.env.HISTMERSION_TEST_GPU ?? (process.platform === 'darwin' ? '1' : '0');
  return want === '0' ? [] : ['--enable-gpu', '--ignore-gpu-blocklist', ...(process.platform === 'darwin' ? ['--use-angle=metal'] : [])];
}

export const wantsGpu = () => isFirefox || gpuArgs().length > 0;

export const softwareRenderer = renderer => /swiftshader|llvmpipe|softpipe|software|basic render|mesa offscreen|lavapipe/i.test(renderer ?? '');

export const GPU_STAND_IN = 'ANGLE (Histmersion test, the GPU path on a CPU rasteriser)';

export async function rendererOf(browser) {
  const probe = await browser.newPage();
  try {
    return await probe.evaluate(() => {
      const gl = document.createElement('canvas').getContext('webgl2') ?? document.createElement('canvas').getContext('webgl');
      const ext = gl?.getExtension('WEBGL_debug_renderer_info');
      return (ext && gl.getParameter(ext.UNMASKED_RENDERER_WEBGL)) || gl?.getParameter(gl.RENDERER) || '';
    });
  } finally { await probe.close(); }
}

export async function renderMode(browser, what) {
  const renderer = await rendererOf(browser);
  const noGpu = isChromium && softwareRenderer(renderer);
  console.log(`# ${what}: every figure held (renderer "${renderer || 'unknown'}"` +
    `${noGpu ? `; no GPU: the tests of the GPU path tell their pages the renderer "${GPU_STAND_IN}"` : ''})`);
  return noGpu;
}

export function standInGpu(context) {
  return context.addInitScript(name => {
    for (const gl of [WebGLRenderingContext, WebGL2RenderingContext]) {
      const read = gl.prototype.getParameter;
      gl.prototype.getParameter = function getParameter(p) { return p === 0x9246 ? name : read.call(this, p); };
    }
  }, GPU_STAND_IN);
}

export function launch(extra = {}) {
  if (isFirefox) return firefox.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_FIREFOX_EXECUTABLE || undefined, ...extra });
  return chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE || undefined, args: gpuArgs(), ...extra });
}

export function launchSoftwareChromium() {
  return chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE || undefined });
}

export function launchChromiumWithout(...switches) {
  return chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE || undefined, args: switches });
}

export async function configOverride(target, over = {}) {
  if (over.setupDue !== true)
    await target.addInitScript(() => { try { sessionStorage.setItem('histmersion.setupLeft', '1'); } catch { } });
  await target.route(url => new URL(url).pathname === '/api/config', async route => {
    const res = await route.fetch();
    await route.fulfill({ response: res, json: { ...(await res.json()), setupDue: false, ...over } });
  });
}
