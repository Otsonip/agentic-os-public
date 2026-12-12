// The egress gateway, smallest honest version: an HTTP CONNECT proxy with a host allowlist.
//
//   node tools/egress-proxy.mjs --port=3128 --allow=example.com,api.github.com
//
// Anything not on the list is refused with 403 and written to the log with the reason. The point of
// the spike is to prove the *boundary*: a container with no route out can reach exactly the hosts the
// gateway allows, and nothing else.
import http from 'node:http';
import net from 'node:net';

const args = new Map(process.argv.slice(2).map((a) => {
  const [k, ...v] = a.replace(/^--/, '').split('=');
  return [k, v.join('=')];
}));
const PORT = Number(args.get('port') || 3128);
const ALLOW = (args.get('allow') || '').split(',').map((s) => s.trim()).filter(Boolean);

function allowed(host) {
  return ALLOW.some((pattern) => host === pattern
    || (pattern.startsWith('*.') && host.endsWith(pattern.slice(1))));
}

const log = (line) => console.log(`${new Date().toISOString()} ${line}`);

const server = http.createServer((req, res) => {
  // Plain HTTP through a proxy arrives as an absolute-URI request; treat it like CONNECT for the ACL.
  let host = '';
  try {
    host = new URL(req.url).hostname;
  } catch {
    host = (req.headers.host || '').split(':')[0];
  }
  if (!allowed(host)) {
    log(`DENY ${req.method} ${host} (plain)`);
    res.writeHead(403, { 'Content-Type': 'text/plain' });
    res.end(`blocked by policy: ${host}\n`);
    return;
  }
  log(`ALLOW ${req.method} ${host} (plain)`);
  const target = new URL(req.url);
  const upstream = http.request({
    host: target.hostname, port: target.port || 80, path: target.pathname + target.search,
    method: req.method, headers: req.headers
  }, (up) => {
    res.writeHead(up.statusCode || 502, up.headers);
    up.pipe(res);
  });
  upstream.on('error', (e) => {
    res.writeHead(502, { 'Content-Type': 'text/plain' });
    res.end(`upstream error: ${e.message}\n`);
  });
  req.pipe(upstream);
});

server.on('connect', (req, socket, head) => {
  const [host, port] = (req.url || '').split(':');
  if (!allowed(host)) {
    log(`DENY CONNECT ${host}:${port}`);
    socket.write('HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain\r\n\r\nblocked by policy\n');
    socket.destroy();
    return;
  }
  log(`ALLOW CONNECT ${host}:${port}`);
  const upstream = net.connect(Number(port) || 443, host, () => {
    socket.write('HTTP/1.1 200 Connection Established\r\n\r\n');
    upstream.write(head);
    upstream.pipe(socket);
    socket.pipe(upstream);
  });
  upstream.on('error', () => socket.destroy());
  socket.on('error', () => upstream.destroy());
});

server.listen(PORT, '0.0.0.0', () => {
  log(`egress gateway on :${PORT} allow=[${ALLOW.join(', ')}]`);
});
