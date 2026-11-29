import { createServer } from 'node:http';

const port = Number(process.argv[2]);
if (!port) { console.error('usage: node docs/demo/converter-stub.mjs <port>'); process.exit(1); }
createServer((req, res) => {
  const ok = req.method === 'GET' && req.url === '/health';
  res.writeHead(ok ? 200 : 503, { 'content-type': 'application/json' });
  res.end(JSON.stringify(ok ? { status: 'ok' } : { error: 'the documentation demo converts nothing' }));
}).listen(port, '127.0.0.1');
