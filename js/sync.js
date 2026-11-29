/**
 * Weights — Automatic Encrypted Multi-Device Partner Sync Engine
 *
 * Pairs two phones once via a shared Room Code (or 1-tap invite link), derives an
 * unguessable topic ID + 256-bit AES-GCM key in the browser, and automatically
 * synchronizes each partner's live workout plan & station progress across:
 *   1. HTTPS / WSS port 443 (`ntfy.sh` with 3-hour history replay)
 *   2. Retained MQTT 3.1.1 over WSS (`broker.emqx.io` / `broker.hivemq.com` failover)
 *   3. Local `BroadcastChannel` (instant same-browser / tab testing)
 */

const ROOM_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const MAX_SNAPSHOT_AGE_MS = 3.5 * 3600 * 1000;
const MQTT_BROKERS = [
  'wss://broker.emqx.io:8084/mqtt',
  'wss://broker.hivemq.com:8884/mqtt',
];

export function generateRoomCode() {
  const bytes = new Uint8Array(8);
  if (globalThis.crypto?.getRandomValues) {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < 8; i += 1) bytes[i] = Math.floor(Math.random() * 256);
  }
  let raw = '';
  for (let i = 0; i < 8; i += 1) {
    raw += ROOM_ALPHABET[bytes[i] % ROOM_ALPHABET.length];
  }
  return `${raw.slice(0, 4)}-${raw.slice(4, 8)}`;
}

export function normalizeRoomCode(input) {
  const cleaned = String(input || '')
    .toUpperCase()
    .replace(/[^A-Z0-9]/g, '');
  return cleaned.length >= 6 ? cleaned.slice(0, 16) : '';
}

export function formatRoomCode(input) {
  const norm = normalizeRoomCode(input);
  if (!norm) return '';
  if (norm.length === 8) return `${norm.slice(0, 4)}-${norm.slice(4, 8)}`;
  return norm;
}

export function generateSyncDeviceId() {
  const bytes = new Uint8Array(6);
  if (globalThis.crypto?.getRandomValues) {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < 6; i += 1) bytes[i] = Math.floor(Math.random() * 256);
  }
  return (
    'd_' +
    Array.from(bytes)
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
  );
}

// Compact pure-JS SHA-256 (used both synchronously for topic derivation & as non-HTTPS fallback)
const SHA256_K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]);

function sha256Bytes(asciiOrBytes) {
  const msg =
    typeof asciiOrBytes === 'string' ? new TextEncoder().encode(asciiOrBytes) : asciiOrBytes;
  const bitLen = msg.length * 8;
  const padLen = ((msg.length + 9 + 63) & ~63);
  const buf = new Uint8Array(padLen);
  buf.set(msg);
  buf[msg.length] = 0x80;
  const view = new DataView(buf.buffer);
  view.setUint32(padLen - 8, Math.floor(bitLen / 0x100000000), false);
  view.setUint32(padLen - 4, bitLen >>> 0, false);

  let h0 = 0x6a09e667;
  let h1 = 0xbb67ae85;
  let h2 = 0x3c6ef372;
  let h3 = 0xa54ff53a;
  let h4 = 0x510e527f;
  let h5 = 0x9b05688c;
  let h6 = 0x1f83d9ab;
  let h7 = 0x5be0cd19;
  const w = new Uint32Array(64);

  const rotr = (x, n) => (x >>> n) | (x << (32 - n));

  for (let off = 0; off < padLen; off += 64) {
    for (let i = 0; i < 16; i += 1) w[i] = view.getUint32(off + i * 4, false);
    for (let i = 16; i < 64; i += 1) {
      const s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3);
      const s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
    }
    let a = h0, b = h1, c = h2, d = h3, e = h4, f = h5, g = h6, h = h7;
    for (let i = 0; i < 64; i += 1) {
      const S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
      const ch = (e & f) ^ (~e & g);
      const t1 = (h + S1 + ch + SHA256_K[i] + w[i]) >>> 0;
      const S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (S0 + maj) >>> 0;
      h = g; g = f; f = e; e = (d + t1) >>> 0;
      d = c; c = b; b = a; a = (t1 + t2) >>> 0;
    }
    h0 = (h0 + a) >>> 0; h1 = (h1 + b) >>> 0; h2 = (h2 + c) >>> 0; h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0; h5 = (h5 + f) >>> 0; h6 = (h6 + g) >>> 0; h7 = (h7 + h) >>> 0;
  }

  const out = new Uint8Array(32);
  const ov = new DataView(out.buffer);
  [h0, h1, h2, h3, h4, h5, h6, h7].forEach((hv, idx) => ov.setUint32(idx * 4, hv, false));
  return out;
}

function bytesToHex(bytes) {
  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

function bytesToBase64Url(bytes) {
  let bin = '';
  for (let i = 0; i < bytes.length; i += 1) bin += String.fromCharCode(bytes[i]);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function base64UrlToBytes(str) {
  const padded = String(str)
    .replace(/-/g, '+')
    .replace(/_/g, '/')
    .padEnd(Math.ceil(str.length / 4) * 4, '=');
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i += 1) out[i] = bin.charCodeAt(i);
  return out;
}

export async function deriveSyncRoomMaterial(rawRoomCode) {
  const norm = normalizeRoomCode(rawRoomCode);
  if (!norm) return null;
  const topicHash = bytesToHex(sha256Bytes(`weights-sync-topic-v25:${norm}`));
  const rawKeyBytes = sha256Bytes(`weights-sync-aes-v25:${norm}`);
  let aesKey = null;
  if (globalThis.crypto?.subtle) {
    try {
      aesKey = await globalThis.crypto.subtle.importKey(
        'raw',
        rawKeyBytes,
        { name: 'AES-GCM' },
        false,
        ['encrypt', 'decrypt']
      );
    } catch {
      aesKey = null;
    }
  }
  return {
    normCode: norm,
    topicId: `wgt25_${topicHash.slice(0, 26)}`,
    mqttBase: `weights/v25/${topicHash.slice(0, 28)}`,
    rawKeyBytes,
    aesKey,
  };
}

function xorStreamBytes(dataBytes, rawKeyBytes, ivBytes) {
  const out = new Uint8Array(dataBytes.length);
  let blockIdx = 0;
  let keyStream = null;
  for (let i = 0; i < dataBytes.length; i += 1) {
    if (i % 32 === 0) {
      const seed = new Uint8Array(rawKeyBytes.length + ivBytes.length + 4);
      seed.set(rawKeyBytes, 0);
      seed.set(ivBytes, rawKeyBytes.length);
      seed[seed.length - 1] = blockIdx & 0xff;
      seed[seed.length - 2] = (blockIdx >> 8) & 0xff;
      keyStream = sha256Bytes(seed);
      blockIdx += 1;
    }
    out[i] = dataBytes[i] ^ keyStream[i % 32];
  }
  return out;
}

export async function encryptSyncPayload(obj, material) {
  const plainBytes = new TextEncoder().encode(JSON.stringify(obj));
  const iv = new Uint8Array(12);
  if (globalThis.crypto?.getRandomValues) {
    globalThis.crypto.getRandomValues(iv);
  } else {
    for (let i = 0; i < 12; i += 1) iv[i] = Math.floor(Math.random() * 256);
  }

  if (material.aesKey && globalThis.crypto?.subtle) {
    const ctBuf = await globalThis.crypto.subtle.encrypt(
      { name: 'AES-GCM', iv },
      material.aesKey,
      plainBytes
    );
    const ct = new Uint8Array(ctBuf);
    const merged = new Uint8Array(iv.length + ct.length);
    merged.set(iv, 0);
    merged.set(ct, iv.length);
    return `e1.${bytesToBase64Url(merged)}`;
  }

  const xored = xorStreamBytes(plainBytes, material.rawKeyBytes, iv);
  const tag = sha256Bytes(new Uint8Array([...material.rawKeyBytes, ...iv, ...xored])).slice(0, 12);
  const merged = new Uint8Array(iv.length + tag.length + xored.length);
  merged.set(iv, 0);
  merged.set(tag, iv.length);
  merged.set(xored, iv.length + tag.length);
  return `e0.${bytesToBase64Url(merged)}`;
}

export async function decryptSyncPayload(envelope, material) {
  try {
    const str = String(envelope || '').trim();
    if (str.startsWith('e1.') && material.aesKey && globalThis.crypto?.subtle) {
      const raw = base64UrlToBytes(str.slice(3));
      if (raw.length < 29) return null;
      const iv = raw.slice(0, 12);
      const ct = raw.slice(12);
      const ptBuf = await globalThis.crypto.subtle.decrypt(
        { name: 'AES-GCM', iv },
        material.aesKey,
        ct
      );
      return JSON.parse(new TextDecoder().decode(new Uint8Array(ptBuf)));
    }
    if (str.startsWith('e0.')) {
      const raw = base64UrlToBytes(str.slice(3));
      if (raw.length < 25) return null;
      const iv = raw.slice(0, 12);
      const tag = raw.slice(12, 24);
      const xored = raw.slice(24);
      const expected = sha256Bytes(
        new Uint8Array([...material.rawKeyBytes, ...iv, ...xored])
      ).slice(0, 12);
      for (let i = 0; i < 12; i += 1) {
        if (tag[i] !== expected[i]) return null;
      }
      const pt = xorStreamBytes(xored, material.rawKeyBytes, iv);
      return JSON.parse(new TextDecoder().decode(pt));
    }
    return null;
  } catch {
    return null;
  }
}

// Minimal OASIS MQTT 3.1.1 Binary Codec over WebSocket
function mqttEncodeVarLen(len) {
  const out = [];
  let x = len;
  do {
    let b = x % 128;
    x = Math.floor(x / 128);
    if (x > 0) b |= 0x80;
    out.push(b);
  } while (x > 0);
  return out;
}

function mqttEncodeUtf8(str) {
  const b = new TextEncoder().encode(str);
  return [(b.length >> 8) & 0xff, b.length & 0xff, ...b];
}

function mqttBuildConnect(clientId) {
  const vh = [0x00, 0x04, 0x4d, 0x51, 0x54, 0x54, 0x04, 0x02, 0x00, 0x3c];
  const pl = mqttEncodeUtf8(clientId);
  const body = [...vh, ...pl];
  return new Uint8Array([0x10, ...mqttEncodeVarLen(body.length), ...body]);
}

function mqttBuildSubscribe(topicFilter) {
  const body = [0x00, 0x01, ...mqttEncodeUtf8(topicFilter), 0x00];
  return new Uint8Array([0x82, ...mqttEncodeVarLen(body.length), ...body]);
}

function mqttBuildPublishRetained(topic, payloadStr) {
  const topicBytes = mqttEncodeUtf8(topic);
  const plBytes = new TextEncoder().encode(payloadStr);
  const totalLen = topicBytes.length + plBytes.length;
  const header = [0x31, ...mqttEncodeVarLen(totalLen)];
  const pkt = new Uint8Array(header.length + totalLen);
  pkt.set(header, 0);
  pkt.set(topicBytes, header.length);
  pkt.set(plBytes, header.length + topicBytes.length);
  return pkt;
}

function mqttParseIncomingPackets(arrayBuf) {
  const bytes = new Uint8Array(arrayBuf);
  const results = [];
  let offset = 0;
  while (offset < bytes.length) {
    const first = bytes[offset];
    offset += 1;
    let mult = 1;
    let remLen = 0;
    let valid = true;
    while (true) {
      if (offset >= bytes.length) {
        valid = false;
        break;
      }
      const enc = bytes[offset];
      offset += 1;
      remLen += (enc & 0x7f) * mult;
      if ((enc & 0x80) === 0) break;
      mult *= 128;
      if (mult > 128 * 128 * 128) {
        valid = false;
        break;
      }
    }
    if (!valid || offset + remLen > bytes.length) break;
    const pktType = first & 0xf0;
    const body = bytes.subarray(offset, offset + remLen);
    offset += remLen;

    if (pktType === 0x20) {
      results.push({ type: 'connack', code: body[1] ?? 255 });
    } else if (pktType === 0x30 && body.length >= 2) {
      const qos = (first >> 1) & 0x03;
      const tLen = (body[0] << 8) | body[1];
      let pStart = 2 + tLen + (qos > 0 ? 2 : 0);
      if (pStart <= body.length) {
        const text = new TextDecoder().decode(body.subarray(pStart));
        results.push({ type: 'publish', payload: text });
      }
    }
  }
  return results;
}

export class PartnerSyncEngine {
  constructor({ onPeerSnapshot, onConnectionChange } = {}) {
    this.onPeerSnapshot = onPeerSnapshot || (() => {});
    this.onConnectionChange = onConnectionChange || (() => {});
    this.roomCode = '';
    this.deviceId = '';
    this.material = null;
    this.active = false;
    this.connectedTransports = new Set();

    this.bc = null;
    this.ntfyWs = null;
    this.ntfyReconnectTimer = null;
    this.mqttWs = null;
    this.mqttPingTimer = null;
    this.mqttReconnectTimer = null;
    this.mqttBrokerIdx = 0;
    this.mqttReady = false;

    this.pendingPublishTimer = null;
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';
    this.peerMaxTs = {};

    this._onVisibility = () => {
      if (typeof document !== 'undefined' && document.visibilityState === 'visible' && this.active) {
        this._ensureRemoteSockets();
        void this._pollNtfyHistory();
      }
    };
    this._onOnline = () => {
      if (this.active) {
        this._ensureRemoteSockets();
        void this._pollNtfyHistory();
      }
    };

    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', this._onVisibility);
    }
    if (typeof window !== 'undefined') {
      window.addEventListener('online', this._onOnline);
    }
  }

  getStatus() {
    return {
      active: this.active,
      connected: this.connectedTransports.size > 0,
      transports: [...this.connectedTransports],
      roomCode: formatRoomCode(this.roomCode),
    };
  }

  async configure({ enabled, roomCode, deviceId }) {
    const norm = normalizeRoomCode(roomCode);
    const shouldRun = Boolean(enabled && norm && deviceId);

    if (
      shouldRun &&
      this.active &&
      this.roomCode === norm &&
      this.deviceId === deviceId &&
      this.material
    ) {
      return;
    }

    this.stop();
    if (!shouldRun) return;

    this.roomCode = norm;
    this.deviceId = deviceId;
    this.material = await deriveSyncRoomMaterial(norm);
    if (!this.material) return;

    this.active = true;
    this._startBroadcastChannel();
    if (this._canUseNetwork()) {
      this._ensureRemoteSockets();
      void this._pollNtfyHistory();
    }
    this._emitConn();
  }

  stop() {
    this.active = false;
    this.material = null;
    this.mqttReady = false;
    this.connectedTransports.clear();
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';

    if (this.pendingPublishTimer) {
      clearTimeout(this.pendingPublishTimer);
      this.pendingPublishTimer = null;
    }
    if (this.ntfyReconnectTimer) {
      clearTimeout(this.ntfyReconnectTimer);
      this.ntfyReconnectTimer = null;
    }
    if (this.mqttReconnectTimer) {
      clearTimeout(this.mqttReconnectTimer);
      this.mqttReconnectTimer = null;
    }
    if (this.mqttPingTimer) {
      clearInterval(this.mqttPingTimer);
      this.mqttPingTimer = null;
    }
    if (this.bc) {
      try {
        this.bc.close();
      } catch {
        // Ignore
      }
      this.bc = null;
    }
    if (this.ntfyWs) {
      try {
        this.ntfyWs.onclose = null;
        this.ntfyWs.close();
      } catch {
        // Ignore
      }
      this.ntfyWs = null;
    }
    if (this.mqttWs) {
      try {
        this.mqttWs.onclose = null;
        this.mqttWs.close();
      } catch {
        // Ignore
      }
      this.mqttWs = null;
    }
    this._emitConn();
  }

  publishSnapshot(snapshot, { immediate = false } = {}) {
    if (!this.active || !this.material || !snapshot) return;
    const digest = JSON.stringify({ ...snapshot, ts: 0 });
    if (!immediate && digest === this.lastOutboundDigest) return;

    if (this.pendingPublishTimer) {
      clearTimeout(this.pendingPublishTimer);
      this.pendingPublishTimer = null;
    }

    const doSend = async () => {
      if (!this.active || !this.material) return;
      this.lastOutboundDigest = digest;
      const envelope = await encryptSyncPayload(
        { ...snapshot, ts: snapshot.ts || Date.now() },
        this.material
      );
      this.lastEncryptedEnvelope = envelope;

      if (this.bc) {
        try {
          this.bc.postMessage(envelope);
        } catch {
          // Ignore
        }
      }

      if (this._canUseNetwork()) {
        this._publishMqtt(envelope);
        void this._postNtfy(envelope);
      }
    };

    if (immediate) {
      void doSend();
    } else {
      this.pendingPublishTimer = setTimeout(() => {
        this.pendingPublishTimer = null;
        void doSend();
      }, 420);
    }
  }

  _canUseNetwork() {
    if (globalThis.__WEIGHTS_DISABLE_NET_SYNC__) return false;
    if (typeof window === 'undefined' || typeof WebSocket === 'undefined') return false;
    if (!window.location?.protocol?.startsWith('http')) return false;
    if (typeof navigator !== 'undefined' && navigator.onLine === false) return false;
    return true;
  }

  _emitConn() {
    this.onConnectionChange(this.getStatus());
  }

  _startBroadcastChannel() {
    if (typeof BroadcastChannel === 'undefined' || !this.material) return;
    try {
      this.bc = new BroadcastChannel(`wgt_bc_${this.material.topicId}`);
      this.bc.onmessage = (ev) => {
        if (typeof ev.data === 'string') {
          void this._handleIncomingEnvelope(ev.data);
        }
      };
      this.connectedTransports.add('local');
    } catch {
      this.bc = null;
    }
  }

  _ensureRemoteSockets() {
    if (!this.active || !this.material || !this._canUseNetwork()) return;
    if (!this.ntfyWs || this.ntfyWs.readyState > WebSocket.OPEN) {
      this._connectNtfyWs();
    }
    if (!this.mqttWs || this.mqttWs.readyState > WebSocket.OPEN) {
      this._connectMqttWs();
    }
  }

  _connectNtfyWs() {
    if (!this.active || !this.material) return;
    if (this.ntfyReconnectTimer) {
      clearTimeout(this.ntfyReconnectTimer);
      this.ntfyReconnectTimer = null;
    }
    try {
      const wsUrl = `wss://ntfy.sh/${this.material.topicId}/ws?since=3h`;
      const ws = new WebSocket(wsUrl);
      this.ntfyWs = ws;
      ws.onopen = () => {
        this.connectedTransports.add('https443');
        this._emitConn();
      };
      ws.onmessage = (ev) => {
        try {
          const parsed = JSON.parse(String(ev.data || ''));
          if (parsed?.event === 'message' && typeof parsed.message === 'string') {
            void this._handleIncomingEnvelope(parsed.message);
          }
        } catch {
          // Ignore non-JSON frames
        }
      };
      ws.onerror = () => {};
      ws.onclose = () => {
        this.connectedTransports.delete('https443');
        this._emitConn();
        if (this.active) {
          this.ntfyReconnectTimer = setTimeout(() => this._connectNtfyWs(), 4500);
        }
      };
    } catch {
      // Ignore socket creation failures
    }
  }

  async _pollNtfyHistory() {
    if (!this.active || !this.material || !this._canUseNetwork() || typeof fetch === 'undefined') {
      return;
    }
    try {
      const res = await fetch(`https://ntfy.sh/${this.material.topicId}/json?poll=1&since=3h`, {
        method: 'GET',
      });
      if (!res.ok) return;
      const text = await res.text();
      for (const line of text.split('\n')) {
        if (!line.trim()) continue;
        try {
          const item = JSON.parse(line);
          if (item?.event === 'message' && typeof item.message === 'string') {
            await this._handleIncomingEnvelope(item.message);
          }
        } catch {
          // Ignore malformed line
        }
      }
    } catch {
      // Ignore offline/CORS errors
    }
  }

  async _postNtfy(envelope) {
    if (!this.active || !this.material || typeof fetch === 'undefined') return;
    try {
      await fetch(`https://ntfy.sh/${this.material.topicId}`, {
        method: 'POST',
        body: envelope,
      });
    } catch {
      // Ignore transient network errors; MQTT channel covers backup
    }
  }

  _connectMqttWs() {
    if (!this.active || !this.material) return;
    if (this.mqttReconnectTimer) {
      clearTimeout(this.mqttReconnectTimer);
      this.mqttReconnectTimer = null;
    }
    if (this.mqttPingTimer) {
      clearInterval(this.mqttPingTimer);
      this.mqttPingTimer = null;
    }
    this.mqttReady = false;
    const brokerUrl = MQTT_BROKERS[this.mqttBrokerIdx % MQTT_BROKERS.length];

    try {
      const ws = new WebSocket(brokerUrl, 'mqtt');
      ws.binaryType = 'arraybuffer';
      this.mqttWs = ws;

      ws.onopen = () => {
        const clientId = `w25_${this.deviceId}_${Math.floor(Math.random() * 9999)}`;
        ws.send(mqttBuildConnect(clientId));
      };

      ws.onmessage = (ev) => {
        if (!(ev.data instanceof ArrayBuffer)) return;
        const pkts = mqttParseIncomingPackets(ev.data);
        for (const pkt of pkts) {
          if (pkt.type === 'connack' && pkt.code === 0) {
            this.mqttReady = true;
            this.connectedTransports.add('mqtt');
            this._emitConn();
            ws.send(mqttBuildSubscribe(`${this.material.mqttBase}/+`));
            if (this.lastEncryptedEnvelope) {
              this._publishMqtt(this.lastEncryptedEnvelope);
            }
            this.mqttPingTimer = setInterval(() => {
              if (this.mqttWs?.readyState === WebSocket.OPEN && this.mqttReady) {
                try {
                  this.mqttWs.send(new Uint8Array([0xc0, 0x00]));
                } catch {
                  // Ignore
                }
              }
            }, 25000);
          } else if (pkt.type === 'publish' && pkt.payload) {
            void this._handleIncomingEnvelope(pkt.payload);
          }
        }
      };

      ws.onerror = () => {};
      ws.onclose = () => {
        this.mqttReady = false;
        this.connectedTransports.delete('mqtt');
        if (this.mqttPingTimer) {
          clearInterval(this.mqttPingTimer);
          this.mqttPingTimer = null;
        }
        this._emitConn();
        if (this.active) {
          this.mqttBrokerIdx = (this.mqttBrokerIdx + 1) % MQTT_BROKERS.length;
          this.mqttReconnectTimer = setTimeout(() => this._connectMqttWs(), 4000);
        }
      };
    } catch {
      // Ignore socket creation failures
    }
  }

  _publishMqtt(envelope) {
    if (!this.mqttReady || !this.mqttWs || this.mqttWs.readyState !== WebSocket.OPEN || !this.material) {
      return;
    }
    try {
      const topic = `${this.material.mqttBase}/${this.deviceId}`;
      this.mqttWs.send(mqttBuildPublishRetained(topic, envelope));
    } catch {
      // Ignore
    }
  }

  async _handleIncomingEnvelope(envelopeStr) {
    if (!this.active || !this.material) return;
    const msg = await decryptSyncPayload(envelopeStr, this.material);
    if (!msg || msg.v !== 2 || !msg.sid || msg.sid === this.deviceId) return;

    const ts = Number(msg.ts) || 0;
    if (!ts || Date.now() - ts > MAX_SNAPSHOT_AGE_MS) return;

    const prevTs = this.peerMaxTs[msg.sid] || 0;
    if (ts <= prevTs) return;
    this.peerMaxTs[msg.sid] = ts;

    this.onPeerSnapshot(msg);
  }
}
