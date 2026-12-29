'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const http = require('node:http');
const { createRelayServer } = require('../server');

function httpRequest(port, method, urlPath, headers = {}, body = null) {
  return new Promise((resolve, reject) => {
    const payload = body === null ? null : (Buffer.isBuffer(body) ? body : Buffer.from(JSON.stringify(body)));
    const req = http.request({
      hostname: '127.0.0.1',
      port,
      method,
      path: urlPath,
      headers: {
        ...(body !== null && !Buffer.isBuffer(body) ? { 'Content-Type': 'application/json' } : {}),
        ...(payload ? { 'Content-Length': payload.length } : {}),
        ...headers
      }
    }, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => {
        const buf = Buffer.concat(chunks);
        let json = null;
        try { json = JSON.parse(buf.toString('utf8')); } catch (_) {}
        resolve({ status: res.statusCode, headers: res.headers, buf, json });
      });
    });
    req.on('error', reject);
    if (payload) req.write(payload);
    req.end();
  });
}

// Lightweight RFC 6455 test client over Node net socket
function connectPhoneWs(port, token) {
  return new Promise((resolve, reject) => {
    const key = crypto.randomBytes(16).toString('base64');
    const req = http.request({
      hostname: '127.0.0.1',
      port,
      path: '/ws/phone',
      headers: {
        Connection: 'Upgrade',
        Upgrade: 'websocket',
        'Sec-WebSocket-Key': key,
        'Sec-WebSocket-Version': '13'
      }
    });
    req.on('upgrade', (res, socket) => {
      let buf = Buffer.alloc(0);
      const listeners = [];

      function sendMasked(opcode, payload) {
        const data = Buffer.isBuffer(payload) ? payload : Buffer.from(String(payload), 'utf8');
        const mask = crypto.randomBytes(4);
        let header;
        if (data.length < 126) {
          header = Buffer.alloc(2);
          header[0] = 0x80 | opcode;
          header[1] = 0x80 | data.length;
        } else if (data.length < 65536) {
          header = Buffer.alloc(4);
          header[0] = 0x80 | opcode;
          header[1] = 0x80 | 126;
          header.writeUInt16BE(data.length, 2);
        } else {
          header = Buffer.alloc(10);
          header[0] = 0x80 | opcode;
          header[1] = 0x80 | 127;
          header.writeBigUInt64BE(BigInt(data.length), 2);
        }
        const masked = Buffer.allocUnsafe(data.length);
        for (let i = 0; i < data.length; i++) masked[i] = data[i] ^ mask[i & 3];
        socket.write(Buffer.concat([header, mask, masked]));
      }

      const client = {
        sendJson(obj) { sendMasked(0x1, JSON.stringify(obj)); },
        sendBinary(b) { sendMasked(0x2, b); },
        onMessage(fn) { listeners.push(fn); },
        close() { socket.end(); }
      };

      socket.on('data', (chunk) => {
        buf = Buffer.concat([buf, chunk]);
        while (buf.length >= 2) {
          const opcode = buf[0] & 0x0F;
          let len = buf[1] & 0x7F;
          let off = 2;
          if (len === 126) {
            if (buf.length < 4) return;
            len = buf.readUInt16BE(2);
            off = 4;
          } else if (len === 127) {
            if (buf.length < 10) return;
            len = Number(buf.readBigUInt64BE(2));
            off = 10;
          }
          if (buf.length < off + len) return;
          const body = buf.subarray(off, off + len);
          buf = buf.subarray(off + len);
          if (opcode === 0x1) {
            const parsed = JSON.parse(body.toString('utf8'));
            for (const fn of listeners) fn(parsed);
          }
        }
      });

      client.onMessage((msg) => {
        if (msg.type === 'auth_ok') resolve(client);
      });
      client.sendJson({ type: 'auth', token, status: { storageFreeMb: 12000 } });
    });
    req.on('error', reject);
    req.end();
  });
}

test('pairing, RBAC, byte-range streaming, chunked upload, and security isolation', async () => {
  const tempDir = fs.mkdtempSync(path.join(os.tmpdir(), 'vibra-relay-test-'));
  const oldQuiet = process.env.RELAY_QUIET;
  process.env.RELAY_QUIET = '1';
  const relay = createRelayServer({ host: '127.0.0.1', port: 0, stateDir: tempDir });
  const addr = await relay.start();
  const port = addr.port;

  // Simulated phone file & upload state (never stored on relay!)
  const fakeAudio = Buffer.alloc(1024);
  for (let i = 0; i < fakeAudio.length; i++) fakeAudio[i] = i % 256;
  const uploadChunks = new Map();
  let phoneWs = null;

  try {
    // 1. Health check
    const health = await httpRequest(port, 'GET', '/api/health');
    assert.equal(health.status, 200);
    assert.equal(health.json.service, 'vibra-relay');

    // 2. Register phone & issue pairing code
    const reg = await httpRequest(port, 'POST', '/api/phone/register', {}, {
      label: 'vivo Y69',
      scopes: ['PLAYBACK_ONLY', 'READ_LIBRARY', 'UPLOAD_MUSIC', 'EDIT_METADATA']
    });
    assert.equal(reg.status, 200);
    assert.ok(reg.json.phoneToken);
    assert.equal(reg.json.pairCode.length, 8);

    // 3. Connect phone WSS
    phoneWs = await connectPhoneWs(port, reg.json.phoneToken);
    phoneWs.onMessage((msg) => {
      if (msg.type === 'rpc_request') {
        if (msg.action === 'get_status') {
          phoneWs.sendJson({ type: 'rpc_response', reqId: msg.reqId, ok: true, data: { freeMb: 18432, songCount: 1 } });
        } else if (msg.action === 'list_library') {
          phoneWs.sendJson({ type: 'rpc_response', reqId: msg.reqId, ok: true, data: { songs: [{ id: 's1', title: 'Track 1' }] } });
        } else if (msg.action === 'upload_init') {
          uploadChunks.set('job1', []);
          phoneWs.sendJson({ type: 'rpc_response', reqId: msg.reqId, ok: true, data: { jobId: 'job1', nextChunkIndex: 0 } });
        } else if (msg.action === 'upload_chunk') {
          uploadChunks.get(msg.payload.jobId).push(Buffer.from(msg.payload.dataBase64, 'base64'));
          phoneWs.sendJson({ type: 'rpc_response', reqId: msg.reqId, ok: true, data: { ackChunk: msg.payload.chunkIndex } });
        } else if (msg.action === 'upload_complete') {
          const merged = Buffer.concat(uploadChunks.get(msg.payload.jobId));
          const hash = crypto.createHash('sha256').update(merged).digest('hex');
          phoneWs.sendJson({ type: 'rpc_response', reqId: msg.reqId, ok: true, data: { verified: hash === msg.payload.sha256, size: merged.length } });
        } else if (msg.action === 'edit_metadata') {
          phoneWs.sendJson({ type: 'rpc_response', reqId: msg.reqId, ok: true, data: { revision: 2, title: msg.payload.metadata.title } });
        }
      } else if (msg.type === 'stream_open') {
        const range = msg.range || '';
        const m = /^bytes=(\d+)-(\d*)$/.exec(range);
        const start = m ? Number(m[1]) : 0;
        const end = m && m[2] ? Math.min(fakeAudio.length - 1, Number(m[2])) : fakeAudio.length - 1;
        const slice = fakeAudio.subarray(start, end + 1);
        phoneWs.sendJson({
          type: 'stream_header',
          streamId: msg.streamId,
          statusCode: m ? 206 : 200,
          contentType: 'audio/mpeg',
          contentLength: slice.length,
          contentRange: m ? `bytes ${start}-${end}/${fakeAudio.length}` : undefined
        });
        const idBuf = Buffer.from(msg.streamId, 'ascii');
        const frame = Buffer.concat([Buffer.from([idBuf.length]), idBuf, slice]);
        phoneWs.sendBinary(frame);
        phoneWs.sendJson({ type: 'stream_end', streamId: msg.streamId });
      }
    });

    // 4. Desktop exchanges one-time pairing code (single-use!)
    const paired = await httpRequest(port, 'POST', '/api/pair/exchange', {}, { pairCode: reg.json.pairCode, desktopLabel: 'Laptop' });
    assert.equal(paired.status, 200);
    const deskHeaders = { Authorization: `Bearer ${paired.json.desktopToken}` };

    // Reuse of same pairing code MUST fail
    const reused = await httpRequest(port, 'POST', '/api/pair/exchange', {}, { pairCode: reg.json.pairCode });
    assert.equal(reused.status, 401);

    // 5. Invalid token & cross-device header rejected
    const badToken = await httpRequest(port, 'GET', '/api/phone/library', { Authorization: 'Bearer invalid_token_1234567890' });
    assert.equal(badToken.status, 401);
    const crossDevice = await httpRequest(port, 'GET', '/api/phone/library', { ...deskHeaders, 'X-Phone-Id': 'other_phone' });
    assert.equal(crossDevice.status, 403);

    // 6. RBAC: DELETE_MUSIC not granted to desktop token -> 403!
    const deniedDelete = await httpRequest(port, 'DELETE', '/api/phone/songs/s1', deskHeaders);
    assert.equal(deniedDelete.status, 403);

    // 7. Phone status & library RPC
    const st = await httpRequest(port, 'GET', '/api/phone/status', deskHeaders);
    assert.equal(st.status, 200);
    assert.equal(st.json.online, true);
    assert.equal(st.json.freeMb, 18432);

    const lib = await httpRequest(port, 'GET', '/api/phone/library', deskHeaders);
    assert.equal(lib.status, 200);
    assert.equal(lib.json.songs[0].id, 's1');

    // 8. HTTP Range 206 Partial Content seeking
    const rangeResp = await httpRequest(port, 'GET', '/api/stream/s1', { ...deskHeaders, Range: 'bytes=100-199' });
    assert.equal(rangeResp.status, 206);
    assert.equal(rangeResp.headers['content-range'], 'bytes 100-199/1024');
    assert.deepEqual(rangeResp.buf, fakeAudio.subarray(100, 200));

    // 9. Chunked upload + integrity verification (relay stores zero media!)
    const initUp = await httpRequest(port, 'POST', '/api/uploads/init', deskHeaders, { filename: 'test.mp3', size: 20 });
    assert.equal(initUp.status, 200);
    const partA = Buffer.from('0123456789');
    const partB = Buffer.from('abcdefghij');
    const fullHash = crypto.createHash('sha256').update(Buffer.concat([partA, partB])).digest('hex');
    const c0 = await httpRequest(port, 'PUT', '/api/uploads/job1/chunk/0', { ...deskHeaders, 'Content-Type': 'application/octet-stream' }, partA);
    const c1 = await httpRequest(port, 'PUT', '/api/uploads/job1/chunk/1', { ...deskHeaders, 'Content-Type': 'application/octet-stream' }, partB);
    assert.equal(c0.status, 200);
    assert.equal(c1.status, 200);
    const doneUp = await httpRequest(port, 'POST', '/api/uploads/job1/complete', deskHeaders, { sha256: fullHash });
    assert.equal(doneUp.status, 200);
    assert.equal(doneUp.json.verified, true);
    assert.deepEqual(fs.readdirSync(tempDir), ['devices.json']); // ONLY auth metadata hash file!

    // 10. Metadata edit RPC
    const edit = await httpRequest(port, 'PUT', '/api/phone/songs/s1/metadata', deskHeaders, { title: 'Updated' });
    assert.equal(edit.status, 200);
    assert.equal(edit.json.revision, 2);

    // 11. Revoke token -> immediate 401
    const rev = await httpRequest(port, 'POST', '/api/pair/revoke', deskHeaders);
    assert.equal(rev.status, 200);
    const afterRevoke = await httpRequest(port, 'GET', '/api/phone/library', deskHeaders);
    assert.equal(afterRevoke.status, 401);
  } finally {
    if (phoneWs) phoneWs.close();
    await relay.stop();
    if (oldQuiet === undefined) delete process.env.RELAY_QUIET;
    else process.env.RELAY_QUIET = oldQuiet;
    fs.rmSync(tempDir, { recursive: true, force: true });
  }
});
