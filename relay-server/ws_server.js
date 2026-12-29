'use strict';

const crypto = require('crypto');
const EventEmitter = require('events');

const WS_GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';
const OPCODE_CONT = 0x0;
const OPCODE_TEXT = 0x1;
const OPCODE_BINARY = 0x2;
const OPCODE_CLOSE = 0x8;
const OPCODE_PING = 0x9;
const OPCODE_PONG = 0xA;

/**
 * Minimal, standards-compliant RFC 6455 WebSocket connection wrapper over a Node.js net/tls socket.
 * Supports masked client frames, fragmented messages, ping/pong, close, binary + text frames,
 * and bounded max-payload enforcement without external dependencies.
 */
class WsConnection extends EventEmitter {
  constructor(socket, maxPayloadBytes = 2 * 1024 * 1024) {
    super();
    this.socket = socket;
    this.maxPayloadBytes = maxPayloadBytes;
    this.closed = false;
    this._buffer = Buffer.alloc(0);
    this._fragOpcode = null;
    this._fragChunks = [];
    this._fragBytes = 0;

    socket.on('data', (chunk) => this._onData(chunk));
    socket.on('close', () => this._handleClosed(1006, 'Connection closed'));
    socket.on('error', (err) => {
      if (!this.closed) this.emit('error', err);
      this._handleClosed(1006, err.message);
    });
  }

  get isOpen() {
    return !this.closed && !this.socket.destroyed && this.socket.writable;
  }

  get bufferedAmount() {
    return this.socket.writableLength || 0;
  }

  sendText(text) {
    return this._sendFrame(OPCODE_TEXT, Buffer.from(String(text), 'utf8'));
  }

  sendJson(obj) {
    return this.sendText(JSON.stringify(obj));
  }

  sendBinary(buffer) {
    const payload = Buffer.isBuffer(buffer) ? buffer : Buffer.from(buffer);
    return this._sendFrame(OPCODE_BINARY, payload);
  }

  ping(payload = Buffer.alloc(0)) {
    return this._sendFrame(OPCODE_PING, payload);
  }

  close(code = 1000, reason = '') {
    if (this.closed) return;
    const reasonBuf = Buffer.from(String(reason).slice(0, 120), 'utf8');
    const body = Buffer.alloc(2 + reasonBuf.length);
    body.writeUInt16BE(code, 0);
    reasonBuf.copy(body, 2);
    this._sendFrame(OPCODE_CLOSE, body);
    this.closed = true;
    try {
      this.socket.end();
    } catch (_) {}
    this.emit('close', code, reason);
  }

  _sendFrame(opcode, payload) {
    if (!this.isOpen) return false;
    const len = payload.length;
    let header;
    if (len < 126) {
      header = Buffer.alloc(2);
      header[0] = 0x80 | opcode;
      header[1] = len;
    } else if (len < 65536) {
      header = Buffer.alloc(4);
      header[0] = 0x80 | opcode;
      header[1] = 126;
      header.writeUInt16BE(len, 2);
    } else {
      header = Buffer.alloc(10);
      header[0] = 0x80 | opcode;
      header[1] = 127;
      header.writeBigUInt64BE(BigInt(len), 2);
    }
    this.socket.write(header);
    if (len > 0) {
      return this.socket.write(payload);
    }
    return true;
  }

  _onData(chunk) {
    if (this.closed) return;
    this._buffer = this._buffer.length === 0 ? chunk : Buffer.concat([this._buffer, chunk]);
    while (this._buffer.length >= 2 && !this.closed) {
      const b0 = this._buffer[0];
      const b1 = this._buffer[1];
      const fin = (b0 & 0x80) !== 0;
      const opcode = b0 & 0x0F;
      const masked = (b1 & 0x80) !== 0;
      let payloadLen = b1 & 0x7F;
      let offset = 2;

      if (!masked) {
        this.close(1002, 'Client frames must be masked');
        return;
      }

      if (payloadLen === 126) {
        if (this._buffer.length < 4) return;
        payloadLen = this._buffer.readUInt16BE(2);
        offset = 4;
      } else if (payloadLen === 127) {
        if (this._buffer.length < 10) return;
        const bigLen = this._buffer.readBigUInt64BE(2);
        if (bigLen > BigInt(this.maxPayloadBytes)) {
          this.close(1009, 'Payload too large');
          return;
        }
        payloadLen = Number(bigLen);
        offset = 10;
      }

      if (payloadLen > this.maxPayloadBytes) {
        this.close(1009, 'Payload too large');
        return;
      }

      const totalLen = offset + 4 + payloadLen;
      if (this._buffer.length < totalLen) return;

      const mask = this._buffer.subarray(offset, offset + 4);
      const raw = this._buffer.subarray(offset + 4, totalLen);
      const payload = Buffer.allocUnsafe(payloadLen);
      for (let i = 0; i < payloadLen; i++) {
        payload[i] = raw[i] ^ mask[i & 3];
      }
      this._buffer = this._buffer.subarray(totalLen);

      this._handleFrame(fin, opcode, payload);
    }
  }

  _handleFrame(fin, opcode, payload) {
    if (opcode === OPCODE_PING) {
      this._sendFrame(OPCODE_PONG, payload);
      return;
    }
    if (opcode === OPCODE_PONG) {
      this.emit('pong', payload);
      return;
    }
    if (opcode === OPCODE_CLOSE) {
      let code = 1000;
      let reason = '';
      if (payload.length >= 2) {
        code = payload.readUInt16BE(0);
        reason = payload.subarray(2).toString('utf8');
      }
      this.close(code, reason);
      return;
    }

    if (opcode === OPCODE_CONT) {
      if (this._fragOpcode === null) {
        this.close(1002, 'Unexpected continuation frame');
        return;
      }
      this._fragBytes += payload.length;
      if (this._fragBytes > this.maxPayloadBytes) {
        this.close(1009, 'Fragmented payload too large');
        return;
      }
      this._fragChunks.push(payload);
      if (fin) {
        const merged = Buffer.concat(this._fragChunks);
        const orig = this._fragOpcode;
        this._fragOpcode = null;
        this._fragChunks = [];
        this._fragBytes = 0;
        this._dispatch(orig, merged);
      }
      return;
    }

    if (!fin) {
      this._fragOpcode = opcode;
      this._fragChunks = [payload];
      this._fragBytes = payload.length;
      return;
    }

    this._dispatch(opcode, payload);
  }

  _dispatch(opcode, payload) {
    if (opcode === OPCODE_TEXT) {
      this.emit('text', payload.toString('utf8'));
    } else if (opcode === OPCODE_BINARY) {
      this.emit('binary', payload);
    }
  }

  _handleClosed(code, reason) {
    if (this.closed) return;
    this.closed = true;
    this.emit('close', code, reason);
  }
}

function acceptWebSocketUpgrade(req, socket, maxPayloadBytes) {
  const key = req.headers['sec-websocket-key'];
  const upgrade = String(req.headers['upgrade'] || '').toLowerCase();
  if (!key || upgrade !== 'websocket') {
    socket.write('HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n');
    socket.destroy();
    return null;
  }
  const accept = crypto.createHash('sha1').update(key + WS_GUID).digest('base64');
  socket.write(
    'HTTP/1.1 101 Switching Protocols\r\n' +
    'Upgrade: websocket\r\n' +
    'Connection: Upgrade\r\n' +
    `Sec-WebSocket-Accept: ${accept}\r\n\r\n`
  );
  socket.setNoDelay(true);
  return new WsConnection(socket, maxPayloadBytes);
}

module.exports = { WsConnection, acceptWebSocketUpgrade };
