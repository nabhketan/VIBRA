'use strict';

/**
 * VIBRA Wireless Phone Music Server — Zero-Dependency Node.js Relay
 *
 * Security & Privacy guarantees:
 * - Never permanently stores audio files, artwork, or lyrics (bounded in-memory transit only).
 * - Never disables TLS verification; production mode loads TLS_CERT_PATH / TLS_KEY_PATH (TLS 1.2+).
 * - Separate per-device opaque tokens stored only as SHA-256 hashes.
 * - One-time CSPRNG pairing codes (5-minute TTL, single use).
 * - RBAC permission scopes enforced on every API route.
 * - Never logs secrets, tokens, request bodies, or media contents.
 * - Per-IP token-bucket rate limiting and strict payload size limits.
 */

const crypto = require('crypto');
const fs = require('fs');
const http = require('http');
const https = require('https');
const path = require('path');
const { URL } = require('url');
const { acceptWebSocketUpgrade } = require('./ws_server');

const ALL_SCOPES = [
  'PLAYBACK_ONLY',
  'READ_LIBRARY',
  'UPLOAD_MUSIC',
  'EDIT_METADATA',
  'DELETE_MUSIC',
  'ADMIN'
];

const SCOPE_ORDER = {
  PLAYBACK_ONLY: 1,
  READ_LIBRARY: 2,
  UPLOAD_MUSIC: 3,
  EDIT_METADATA: 4,
  DELETE_MUSIC: 5,
  ADMIN: 6
};

function sha256(str) {
  return crypto.createHash('sha256').update(String(str), 'utf8').digest('hex');
}

function randomToken(bytes = 32) {
  return crypto.randomBytes(bytes).toString('base64url');
}

function randomPairCode() {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const raw = crypto.randomBytes(8);
  let out = '';
  for (let i = 0; i < 8; i++) {
    out += alphabet[raw[i] % alphabet.length];
  }
  return out;
}

function hasScope(scopes, required) {
  if (!Array.isArray(scopes)) return false;
  if (scopes.includes('ADMIN')) return true;
  if (scopes.includes(required)) return true;
  // Hierarchical convenience for READ_LIBRARY / PLAYBACK_ONLY
  if (required === 'PLAYBACK_ONLY' && scopes.includes('READ_LIBRARY')) return true;
  return false;
}

function createRelayServer(options = {}) {
  const config = {
    host: options.host || process.env.RELAY_HOST || '0.0.0.0',
    port: Number(options.port ?? process.env.RELAY_PORT ?? 8787),
    certPath: options.certPath || process.env.TLS_CERT_PATH || '',
    keyPath: options.keyPath || process.env.TLS_KEY_PATH || '',
    stateDir: options.stateDir || process.env.RELAY_STATE_DIR || path.join(__dirname, 'data'),
    maxChunkBytes: Number(options.maxChunkBytes || 1024 * 1024), // 1 MB per upload chunk
    maxJsonBytes: Number(options.maxJsonBytes || 512 * 1024),
    rateLimitPerMin: Number(options.rateLimitPerMin || 240),
    tokenTtlMs: Number(options.tokenTtlMs || 90 * 24 * 60 * 60 * 1000),
    pairCodeTtlMs: Number(options.pairCodeTtlMs || 5 * 60 * 1000),
    rpcTimeoutMs: Number(options.rpcTimeoutMs || 30_000),
    auditLog: options.auditLog || ((entry) => {
      if (process.env.RELAY_QUIET !== '1') {
        console.log(JSON.stringify(entry));
      }
    })
  };

  if (!fs.existsSync(config.stateDir)) {
    fs.mkdirSync(config.stateDir, { recursive: true });
  }
  const stateFile = path.join(config.stateDir, 'devices.json');

  // Persist ONLY minimal device auth records (SHA-256 token hashes, labels, scopes, expirations)
  let state = { phones: {}, tokens: {} };
  if (fs.existsSync(stateFile)) {
    try {
      const parsed = JSON.parse(fs.readFileSync(stateFile, 'utf8'));
      if (parsed && typeof parsed === 'object') {
        state = {
          phones: parsed.phones || {},
          tokens: parsed.tokens || {}
        };
      }
    } catch (_) {}
  }

  function saveState() {
    const tmp = stateFile + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(state, null, 2), { mode: 0o600 });
    fs.renameSync(tmp, stateFile);
  }

  // Ephemeral runtime state
  const pairingCodes = new Map(); // code -> { phoneId, scopes, expiresAt }
  const activePhones = new Map(); // phoneId -> { ws, connectedAt, lastSeenAt, status }
  const pendingRpcs = new Map(); // reqId -> { resolve, reject, timer, phoneId }
  const activeStreams = new Map(); // streamId -> { res, phoneId, startedAt, closed }
  const rateBuckets = new Map(); // ip -> { tokens, lastRefill }

  function audit(event, details = {}) {
    config.auditLog({
      ts: new Date().toISOString(),
      event,
      ...details
    });
  }

  function checkRateLimit(ip) {
    const now = Date.now();
    let bucket = rateBuckets.get(ip);
    if (!bucket) {
      bucket = { tokens: config.rateLimitPerMin, lastRefill: now };
      rateBuckets.set(ip, bucket);
    }
    const elapsedMin = (now - bucket.lastRefill) / 60_000;
    if (elapsedMin > 0) {
      bucket.tokens = Math.min(config.rateLimitPerMin, bucket.tokens + elapsedMin * config.rateLimitPerMin);
      bucket.lastRefill = now;
    }
    if (bucket.tokens < 1) return false;
    bucket.tokens -= 1;
    return true;
  }

  function purgeExpired() {
    const now = Date.now();
    for (const [code, entry] of pairingCodes.entries()) {
      if (entry.expiresAt <= now) pairingCodes.delete(code);
    }
    let dirty = false;
    for (const [hash, rec] of Object.entries(state.tokens)) {
      if (rec.expiresAt <= now) {
        delete state.tokens[hash];
        dirty = true;
      }
    }
    if (dirty) saveState();
  }

  function registerToken(role, phoneId, scopes, label = '') {
    const plain = randomToken(32);
    const hash = sha256(plain);
    state.tokens[hash] = {
      role,
      phoneId,
      scopes,
      label: String(label).slice(0, 64),
      createdAt: Date.now(),
      expiresAt: Date.now() + config.tokenTtlMs,
      revoked: false
    };
    saveState();
    return plain;
  }

  function authenticateToken(plain) {
    if (!plain || typeof plain !== 'string' || plain.length < 16) return null;
    const hash = sha256(plain);
    const rec = state.tokens[hash];
    if (!rec || rec.revoked || rec.expiresAt <= Date.now()) return null;
    return { hash, ...rec };
  }

  function extractBearer(req) {
    const auth = req.headers['authorization'];
    if (!auth || typeof auth !== 'string') return null;
    if (!auth.startsWith('Bearer ')) return null;
    return auth.slice(7).trim();
  }

  function sendJson(res, statusCode, payload) {
    if (res.writableEnded) return;
    const body = Buffer.from(JSON.stringify(payload), 'utf8');
    res.writeHead(statusCode, {
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Length': body.length,
      'Cache-Control': 'no-store'
    });
    res.end(body);
  }

  function readBodyBounded(req, maxBytes) {
    return new Promise((resolve, reject) => {
      const chunks = [];
      let total = 0;
      req.on('data', (chunk) => {
        total += chunk.length;
        if (total > maxBytes) {
          reject(new Error('PAYLOAD_TOO_LARGE'));
          req.destroy();
          return;
        }
        chunks.push(chunk);
      });
      req.on('end', () => resolve(Buffer.concat(chunks)));
      req.on('error', reject);
    });
  }

  async function readJson(req) {
    const buf = await readBodyBounded(req, config.maxJsonBytes);
    if (buf.length === 0) return {};
    return JSON.parse(buf.toString('utf8'));
  }

  function sendRpcToPhone(phoneId, action, payload = {}, timeoutMs = config.rpcTimeoutMs) {
    const active = activePhones.get(phoneId);
    if (!active || !active.ws.isOpen) {
      return Promise.reject(Object.assign(new Error('Phone music server is offline'), { statusCode: 503 }));
    }
    const reqId = crypto.randomUUID();
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        pendingRpcs.delete(reqId);
        reject(Object.assign(new Error('Phone request timed out'), { statusCode: 504 }));
      }, timeoutMs);
      pendingRpcs.set(reqId, { resolve, reject, timer, phoneId });
      const sent = active.ws.sendJson({
        type: 'rpc_request',
        reqId,
        action,
        payload
      });
      if (!sent) {
        clearTimeout(timer);
        pendingRpcs.delete(reqId);
        reject(Object.assign(new Error('Failed to send request to phone'), { statusCode: 503 }));
      }
    });
  }

  function handlePhoneMessage(phoneId, text) {
    let msg;
    try {
      msg = JSON.parse(text);
    } catch (_) {
      return;
    }
    const active = activePhones.get(phoneId);
    if (active) active.lastSeenAt = Date.now();

    if (msg.type === 'heartbeat') {
      if (active) {
        active.status = msg.status || active.status;
        active.ws.sendJson({ type: 'heartbeat_ack', ts: Date.now() });
      }
      return;
    }

    if (msg.type === 'rpc_response' && msg.reqId) {
      const pending = pendingRpcs.get(msg.reqId);
      if (!pending || pending.phoneId !== phoneId) return;
      clearTimeout(pending.timer);
      pendingRpcs.delete(msg.reqId);
      if (msg.ok) {
        pending.resolve(msg.data || {});
      } else {
        const err = new Error(msg.error || 'Phone operation failed');
        err.statusCode = Number(msg.statusCode || 500);
        pending.reject(err);
      }
      return;
    }

    if (msg.type === 'stream_header' && msg.streamId) {
      const stream = activeStreams.get(msg.streamId);
      if (!stream || stream.phoneId !== phoneId || stream.closed) return;
      const headers = {
        'Content-Type': msg.contentType || 'application/octet-stream',
        'Accept-Ranges': 'bytes',
        'Cache-Control': 'no-store'
      };
      if (msg.contentLength !== undefined && msg.contentLength !== null) {
        headers['Content-Length'] = String(msg.contentLength);
      }
      if (msg.contentRange) {
        headers['Content-Range'] = String(msg.contentRange);
      }
      stream.res.writeHead(Number(msg.statusCode || 200), headers);
      stream.headersSent = true;
      return;
    }

    if (msg.type === 'stream_end' && msg.streamId) {
      const stream = activeStreams.get(msg.streamId);
      if (!stream || stream.phoneId !== phoneId) return;
      stream.closed = true;
      activeStreams.delete(msg.streamId);
      if (!stream.res.writableEnded) {
        stream.res.end();
      }
      return;
    }

    if (msg.type === 'stream_error' && msg.streamId) {
      const stream = activeStreams.get(msg.streamId);
      if (!stream || stream.phoneId !== phoneId) return;
      stream.closed = true;
      activeStreams.delete(msg.streamId);
      if (!stream.headersSent && !stream.res.writableEnded) {
        sendJson(stream.res, Number(msg.statusCode || 502), { error: msg.error || 'Stream error' });
      } else if (!stream.res.writableEnded) {
        stream.res.destroy();
      }
    }
  }

  /**
   * Binary frame format for zero-copy bounded streaming over the WSS tunnel:
   * [1 byte: idLen][idLen bytes: ASCII streamId][raw audio bytes (<= 64 KB)]
   */
  function handlePhoneBinary(phoneId, buf) {
    if (!buf || buf.length < 2) return;
    const idLen = buf[0];
    if (buf.length < 1 + idLen) return;
    const streamId = buf.subarray(1, 1 + idLen).toString('ascii');
    const chunk = buf.subarray(1 + idLen);
    const stream = activeStreams.get(streamId);
    if (!stream || stream.phoneId !== phoneId || stream.closed || stream.res.writableEnded) return;
    if (!stream.headersSent) {
      stream.res.writeHead(200, {
        'Content-Type': 'application/octet-stream',
        'Accept-Ranges': 'bytes',
        'Cache-Control': 'no-store'
      });
      stream.headersSent = true;
    }
    const ok = stream.res.write(chunk);
    if (!ok) {
      // Backpressure signal: tell phone to wait briefly while client drains socket
      const active = activePhones.get(phoneId);
      if (active && active.ws.isOpen) {
        active.ws.sendJson({ type: 'stream_pause', streamId });
        stream.res.once('drain', () => {
          if (!stream.closed && active.ws.isOpen) {
            active.ws.sendJson({ type: 'stream_resume', streamId });
          }
        });
      }
    }
  }

  function handleWsUpgrade(req, socket) {
    const urlObj = new URL(req.url || '/', 'http://localhost');
    if (urlObj.pathname !== '/ws/phone') {
      socket.write('HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n');
      socket.destroy();
      return;
    }
    const ws = acceptWebSocketUpgrade(req, socket, 2 * 1024 * 1024);
    if (!ws) return;

    let authedPhoneId = null;
    const authTimer = setTimeout(() => {
      if (!authedPhoneId) {
        ws.close(4401, 'Auth timeout');
      }
    }, 10_000);

    ws.on('text', (text) => {
      if (!authedPhoneId) {
        let msg;
        try {
          msg = JSON.parse(text);
        } catch (_) {
          ws.close(4400, 'Invalid auth frame');
          return;
        }
        if (msg.type !== 'auth' || !msg.token) {
          ws.close(4401, 'Authentication required');
          return;
        }
        const rec = authenticateToken(msg.token);
        if (!rec || rec.role !== 'phone') {
          audit('phone_ws_auth_denied', { reason: 'invalid_token' });
          ws.close(4403, 'Invalid or revoked phone token');
          return;
        }
        clearTimeout(authTimer);
        authedPhoneId = rec.phoneId;
        const prev = activePhones.get(authedPhoneId);
        if (prev && prev.ws !== ws && prev.ws.isOpen) {
          prev.ws.close(4000, 'Replaced by newer phone connection');
        }
        activePhones.set(authedPhoneId, {
          ws,
          connectedAt: Date.now(),
          lastSeenAt: Date.now(),
          status: msg.status || {}
        });
        audit('phone_ws_connected', { phoneId: authedPhoneId });
        ws.sendJson({ type: 'auth_ok', phoneId: authedPhoneId, serverTime: Date.now() });
        return;
      }
      handlePhoneMessage(authedPhoneId, text);
    });

    ws.on('binary', (buf) => {
      if (!authedPhoneId) {
        ws.close(4401, 'Authentication required');
        return;
      }
      handlePhoneBinary(authedPhoneId, buf);
    });

    ws.on('close', () => {
      clearTimeout(authTimer);
      if (authedPhoneId) {
        const current = activePhones.get(authedPhoneId);
        if (current && current.ws === ws) {
          activePhones.delete(authedPhoneId);
          for (const [reqId, pending] of pendingRpcs.entries()) {
            if (pending.phoneId === authedPhoneId) {
              clearTimeout(pending.timer);
              pendingRpcs.delete(reqId);
              pending.reject(Object.assign(new Error('Phone disconnected'), { statusCode: 503 }));
            }
          }
          for (const [streamId, stream] of activeStreams.entries()) {
            if (stream.phoneId === authedPhoneId) {
              stream.closed = true;
              activeStreams.delete(streamId);
              if (!stream.res.writableEnded) stream.res.destroy();
            }
          }
          audit('phone_ws_disconnected', { phoneId: authedPhoneId });
        }
      }
    });

    ws.on('error', () => {});
  }

  async function handleHttp(req, res) {
    purgeExpired();
    const clientIp = req.socket.remoteAddress || 'unknown';
    if (!checkRateLimit(clientIp)) {
      audit('rate_limited', { ip: clientIp });
      sendJson(res, 429, { error: 'Too many requests' });
      return;
    }

    const urlObj = new URL(req.url || '/', 'http://localhost');
    const pathname = urlObj.pathname;
    const method = req.method || 'GET';

    // Public health endpoint
    if (method === 'GET' && pathname === '/api/health') {
      sendJson(res, 200, {
        status: 'ok',
        service: 'vibra-relay',
        connectedPhones: activePhones.size,
        uptimeSec: Math.round(process.uptime())
      });
      return;
    }

    // 1. Phone self-registration (issues a phoneToken and returns a new one-time pairing code)
    if (method === 'POST' && pathname === '/api/phone/register') {
      let body;
      try {
        body = await readJson(req);
      } catch (e) {
        sendJson(res, e.message === 'PAYLOAD_TOO_LARGE' ? 413 : 400, { error: 'Invalid JSON body' });
        return;
      }
      const phoneId = body.phoneId && /^[A-Za-z0-9_-]{8,64}$/.test(body.phoneId)
        ? body.phoneId
        : 'phone_' + crypto.randomBytes(12).toString('hex');
      const existingToken = extractBearer(req);
      let phoneToken = null;
      if (state.phones[phoneId]) {
        const rec = authenticateToken(existingToken);
        if (!rec || rec.role !== 'phone' || rec.phoneId !== phoneId) {
          audit('phone_register_denied', { phoneId });
          sendJson(res, 403, { error: 'Valid existing phone token required to re-register' });
          return;
        }
      } else {
        state.phones[phoneId] = {
          phoneId,
          label: String(body.label || 'VIBRA Phone').slice(0, 64),
          createdAt: Date.now()
        };
        saveState();
        phoneToken = registerToken('phone', phoneId, ALL_SCOPES, body.label || 'phone');
      }

      const rawScopes = Array.isArray(body.scopes)
        ? body.scopes.filter((s) => ALL_SCOPES.includes(s))
        : ALL_SCOPES;
      const scopes = rawScopes.length > 0 ? rawScopes : ['PLAYBACK_ONLY', 'READ_LIBRARY'];
      const pairCode = randomPairCode();
      const expiresAt = Date.now() + config.pairCodeTtlMs;
      pairingCodes.set(pairCode, { phoneId, scopes, expiresAt });
      audit('pair_code_issued', { phoneId, scopesCount: scopes.length });
      sendJson(res, 200, {
        phoneId,
        phoneToken, // null if already registered and re-authenticated
        pairCode,
        scopes,
        expiresAt
      });
      return;
    }

    // 2. Desktop exchanges one-time pairing code for its own scoped desktopToken
    if (method === 'POST' && pathname === '/api/pair/exchange') {
      let body;
      try {
        body = await readJson(req);
      } catch (_) {
        sendJson(res, 400, { error: 'Invalid JSON body' });
        return;
      }
      const code = String(body.pairCode || '').trim().toUpperCase();
      const entry = pairingCodes.get(code);
      if (!entry || entry.expiresAt <= Date.now()) {
        pairingCodes.delete(code);
        audit('pair_exchange_denied', { reason: 'invalid_or_expired' });
        sendJson(res, 401, { error: 'Invalid or expired pairing code' });
        return;
      }
      // Single-use: consume immediately
      pairingCodes.delete(code);
      const desktopToken = registerToken(
        'desktop',
        entry.phoneId,
        entry.scopes,
        body.desktopLabel || 'VIBRA Desktop'
      );
      audit('desktop_paired', { phoneId: entry.phoneId });
      sendJson(res, 200, {
        phoneId: entry.phoneId,
        phoneLabel: state.phones[entry.phoneId]?.label || 'VIBRA Phone',
        desktopToken,
        scopes: entry.scopes,
        expiresAt: Date.now() + config.tokenTtlMs
      });
      return;
    }

    // All remaining endpoints require Bearer token authentication
    const tokenRec = authenticateToken(extractBearer(req));
    if (!tokenRec) {
      audit('http_auth_denied', { path: pathname, method });
      sendJson(res, 401, { error: 'Valid Bearer authentication token required' });
      return;
    }

    // Cross-device isolation guard: optional X-Phone-Id must match token's paired phoneId
    const requestedPhoneId = req.headers['x-phone-id'];
    if (requestedPhoneId && requestedPhoneId !== tokenRec.phoneId) {
      audit('cross_device_denied', { tokenPhoneId: tokenRec.phoneId, requestedPhoneId });
      sendJson(res, 403, { error: 'Cross-device access forbidden' });
      return;
    }

    // Revoke caller token
    if (method === 'POST' && pathname === '/api/pair/revoke') {
      state.tokens[tokenRec.hash].revoked = true;
      saveState();
      audit('token_revoked', { phoneId: tokenRec.phoneId, role: tokenRec.role });
      sendJson(res, 200, { ok: true });
      return;
    }

    // Phone issues fresh pairing code anytime from its authenticated session
    if (method === 'POST' && pathname === '/api/phone/pair-code' && tokenRec.role === 'phone') {
      let body = {};
      try { body = await readJson(req); } catch (_) {}
      const rawScopes = Array.isArray(body.scopes)
        ? body.scopes.filter((s) => ALL_SCOPES.includes(s))
        : ALL_SCOPES;
      const scopes = rawScopes.length > 0 ? rawScopes : ['PLAYBACK_ONLY', 'READ_LIBRARY'];
      const pairCode = randomPairCode();
      const expiresAt = Date.now() + config.pairCodeTtlMs;
      pairingCodes.set(pairCode, { phoneId: tokenRec.phoneId, scopes, expiresAt });
      sendJson(res, 200, { pairCode, scopes, expiresAt });
      return;
    }

    // Phone status (relay view + live phone status RPC)
    if (method === 'GET' && pathname === '/api/phone/status') {
      if (!hasScope(tokenRec.scopes, 'PLAYBACK_ONLY')) {
        sendJson(res, 403, { error: 'Insufficient permission' });
        return;
      }
      const active = activePhones.get(tokenRec.phoneId);
      if (!active || !active.ws.isOpen) {
        sendJson(res, 200, {
          phoneId: tokenRec.phoneId,
          online: false,
          scopes: tokenRec.scopes
        });
        return;
      }
      try {
        const live = await sendRpcToPhone(tokenRec.phoneId, 'get_status', {}, 10_000);
        sendJson(res, 200, {
          phoneId: tokenRec.phoneId,
          online: true,
          connectedAt: active.connectedAt,
          lastSeenAt: active.lastSeenAt,
          scopes: tokenRec.scopes,
          ...live
        });
      } catch (_) {
        sendJson(res, 200, {
          phoneId: tokenRec.phoneId,
          online: true,
          connectedAt: active.connectedAt,
          lastSeenAt: active.lastSeenAt,
          scopes: tokenRec.scopes,
          ...(active.status || {})
        });
      }
      return;
    }

    // Byte-range audio streaming proxy (zero permanent storage, bounded 64 KB frames)
    const streamMatch = pathname.match(/^\/api\/stream\/([A-Za-z0-9._-]+)$/);
    if (method === 'GET' && streamMatch) {
      if (!hasScope(tokenRec.scopes, 'PLAYBACK_ONLY')) {
        sendJson(res, 403, { error: 'PLAYBACK_ONLY scope required' });
        return;
      }
      const songId = streamMatch[1];
      const active = activePhones.get(tokenRec.phoneId);
      if (!active || !active.ws.isOpen) {
        sendJson(res, 503, { error: 'Phone music server is offline' });
        return;
      }
      const streamId = crypto.randomBytes(12).toString('hex');
      const streamState = { res, phoneId: tokenRec.phoneId, startedAt: Date.now(), headersSent: false, closed: false };
      activeStreams.set(streamId, streamState);

      req.on('close', () => {
        if (!streamState.closed) {
          streamState.closed = true;
          activeStreams.delete(streamId);
          if (active.ws.isOpen) {
            active.ws.sendJson({ type: 'stream_cancel', streamId });
          }
        }
      });

      active.ws.sendJson({
        type: 'stream_open',
        streamId,
        songId,
        range: req.headers['range'] || null
      });
      return;
    }

    // Helper for JSON RPC forwarding with RBAC check
    async function forwardRpc(requiredScope, action, payload, resStatus = 200) {
      if (!hasScope(tokenRec.scopes, requiredScope)) {
        audit('rbac_denied', { phoneId: tokenRec.phoneId, requiredScope, action });
        sendJson(res, 403, { error: `${requiredScope} permission required` });
        return;
      }
      try {
        const data = await sendRpcToPhone(tokenRec.phoneId, action, payload);
        sendJson(res, resStatus, data);
      } catch (err) {
        sendJson(res, err.statusCode || 502, { error: err.message });
      }
    }

    // Library & Folders
    if (method === 'GET' && pathname === '/api/phone/library') {
      await forwardRpc('READ_LIBRARY', 'list_library', {
        query: urlObj.searchParams.get('q') || '',
        offset: Number(urlObj.searchParams.get('offset') || 0),
        limit: Math.min(200, Number(urlObj.searchParams.get('limit') || 100))
      });
      return;
    }

    if (method === 'GET' && pathname === '/api/phone/folders') {
      await forwardRpc('READ_LIBRARY', 'list_folders', {});
      return;
    }

    if (method === 'POST' && pathname === '/api/phone/scan') {
      await forwardRpc('ADMIN', 'rescan_library', {});
      return;
    }

    if (method === 'POST' && pathname === '/api/phone/storage/cleanup') {
      await forwardRpc('ADMIN', 'cleanup_temp', {});
      return;
    }

    // Chunked resumable upload endpoints (zero disk storage on relay)
    if (method === 'POST' && pathname === '/api/uploads/init') {
      let body;
      try { body = await readJson(req); } catch (_) { sendJson(res, 400, { error: 'Invalid JSON' }); return; }
      await forwardRpc('UPLOAD_MUSIC', 'upload_init', body);
      return;
    }

    const chunkMatch = pathname.match(/^\/api\/uploads\/([A-Za-z0-9._-]+)\/chunk\/(\d+)$/);
    if (method === 'PUT' && chunkMatch) {
      if (!hasScope(tokenRec.scopes, 'UPLOAD_MUSIC')) {
        sendJson(res, 403, { error: 'UPLOAD_MUSIC permission required' });
        return;
      }
      let buf;
      try {
        buf = await readBodyBounded(req, config.maxChunkBytes);
      } catch (_) {
        sendJson(res, 413, { error: 'Chunk exceeds maximum allowed size' });
        return;
      }
      await forwardRpc('UPLOAD_MUSIC', 'upload_chunk', {
        jobId: chunkMatch[1],
        chunkIndex: Number(chunkMatch[2]),
        offset: Number(req.headers['x-chunk-offset'] || 0),
        dataBase64: buf.toString('base64')
      });
      return;
    }

    const uploadActionMatch = pathname.match(/^\/api\/uploads\/([A-Za-z0-9._-]+)\/(complete|cancel)$/);
    if (method === 'POST' && uploadActionMatch) {
      let body = {};
      try { body = await readJson(req); } catch (_) {}
      await forwardRpc('UPLOAD_MUSIC', uploadActionMatch[2] === 'complete' ? 'upload_complete' : 'upload_cancel', {
        jobId: uploadActionMatch[1],
        ...body
      });
      return;
    }

    // Metadata / Rename / Delete / Lyrics / Artwork per song
    const songMetaMatch = pathname.match(/^\/api\/phone\/songs\/([A-Za-z0-9._-]+)\/metadata$/);
    if (method === 'PUT' && songMetaMatch) {
      let body;
      try { body = await readJson(req); } catch (_) { sendJson(res, 400, { error: 'Invalid JSON' }); return; }
      await forwardRpc('EDIT_METADATA', 'edit_metadata', { songId: songMetaMatch[1], metadata: body });
      return;
    }

    const songRenameMatch = pathname.match(/^\/api\/phone\/songs\/([A-Za-z0-9._-]+)\/rename$/);
    if (method === 'POST' && songRenameMatch) {
      let body;
      try { body = await readJson(req); } catch (_) { sendJson(res, 400, { error: 'Invalid JSON' }); return; }
      await forwardRpc('EDIT_METADATA', 'rename_song', { songId: songRenameMatch[1], newFilename: body.newFilename });
      return;
    }

    const songLyricsMatch = pathname.match(/^\/api\/phone\/songs\/([A-Za-z0-9._-]+)\/lyrics$/);
    if (songLyricsMatch) {
      const songId = songLyricsMatch[1];
      if (method === 'GET') {
        await forwardRpc('READ_LIBRARY', 'get_lyrics', { songId });
        return;
      }
      if (method === 'PUT') {
        let body;
        try { body = await readJson(req); } catch (_) { sendJson(res, 400, { error: 'Invalid JSON' }); return; }
        await forwardRpc('EDIT_METADATA', 'put_lyrics', { songId, ...body });
        return;
      }
      if (method === 'DELETE') {
        await forwardRpc('EDIT_METADATA', 'delete_lyrics', { songId });
        return;
      }
    }

    const songArtworkMatch = pathname.match(/^\/api\/phone\/songs\/([A-Za-z0-9._-]+)\/artwork$/);
    if (songArtworkMatch) {
      const songId = songArtworkMatch[1];
      if (method === 'GET') {
        await forwardRpc('READ_LIBRARY', 'get_artwork', { songId });
        return;
      }
      if (method === 'PUT') {
        let body;
        try { body = await readJson(req); } catch (_) { sendJson(res, 400, { error: 'Invalid JSON' }); return; }
        await forwardRpc('EDIT_METADATA', 'put_artwork', { songId, ...body });
        return;
      }
      if (method === 'DELETE') {
        await forwardRpc('EDIT_METADATA', 'delete_artwork', { songId });
        return;
      }
    }

    const songDeleteMatch = pathname.match(/^\/api\/phone\/songs\/([A-Za-z0-9._-]+)$/);
    if (method === 'DELETE' && songDeleteMatch) {
      await forwardRpc('DELETE_MUSIC', 'delete_song', { songId: songDeleteMatch[1] });
      return;
    }

    sendJson(res, 404, { error: 'Not found' });
  }

  let server;
  if (config.certPath && config.keyPath) {
    server = https.createServer(
      {
        cert: fs.readFileSync(config.certPath),
        key: fs.readFileSync(config.keyPath),
        minVersion: 'TLSv1.2'
      },
      handleHttp
    );
  } else {
    server = http.createServer(handleHttp);
  }

  server.on('upgrade', handleWsUpgrade);

  return {
    server,
    config,
    start() {
      return new Promise((resolve) => {
        server.listen(config.port, config.host, () => {
          const addr = server.address();
          audit('relay_started', {
            host: config.host,
            port: addr.port,
            tls: Boolean(config.certPath && config.keyPath)
          });
          resolve(addr);
        });
      });
    },
    stop() {
      for (const active of activePhones.values()) {
        active.ws.close(1001, 'Relay shutting down');
      }
      activePhones.clear();
      return new Promise((resolve) => server.close(() => resolve()));
    }
  };
}

if (require.main === module) {
  const relay = createRelayServer();
  relay.start().catch((err) => {
    console.error('Failed to start VIBRA relay:', err.message);
    process.exit(1);
  });
}

module.exports = { createRelayServer, ALL_SCOPES, SCOPE_ORDER };
