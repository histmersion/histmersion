import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';

export function ownerKeyOf(text) {
  const first = text.split('\n').map(line => line.trim()).find(line => line.length > 0);
  if (!first) throw new Error('the owner key file holds no key');
  return first;
}

export function ownerKeyBeside(configFile) {
  return ownerKeyOf(readFileSync(join(dirname(configFile), 'owner.key'), 'utf8'));
}

export function keyed(key) {
  return key ? { authorization: `Bearer ${key}` } : {};
}

export async function openSession(context, serverUrl, key) {
  const response = await context.request.post(new URL('/session', serverUrl).href, { headers: keyed(key), maxRedirects: 0 });
  if (response.status() !== 204) throw new Error(`POST /session with the owner key: ${response.status()} ${await response.text()}`);
}
