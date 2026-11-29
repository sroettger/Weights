/**
 * Weights — Ephemeral Local-Network Partner Discovery & Temporary Group Sync Engine (v26)
 *
 * - Default mode is 100% solo & offline-quiet (zero background sync).
 * - When the user explicitly enables Partner Mode for a workout:
 *     1. Detects local network public IP/subnet (`lanHash` via Cloudflare trace / ipify)
 *        and listens on both the LAN discovery channel and a short-lived nearby beacon
 *        (plus local `BroadcastChannel` for same-device tabs).
 *     2. Auto-joins peers on the exact same Wi-Fi/LAN (`lanHash` match), or offers a
 *        1-tap "Join <Name>" confirmation when one phone is on cellular 5G.
 *     3. Switches to an ephemeral AES-GCM-256 encrypted temporary group channel that
 *        automatically dissolves as soon as the workout ends or either user leaves.
 */

const ROOM_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const SEARCH_TIMEOUT_MS = 90 * 1000;
const GROUP_SNAPSHOT_TTL_MS = 2.5 * 3600 * 1000;
const MQTT_BROKERS = [
  'wss://broker.emqx.io:8084/mqtt',
  'wss://broker.hivemq.com:8884/mqtt',
];

export function generateEphemeralSecret(len = 12) {
  const bytes = new Uint8Array(len);
  if (globalThis.crypto?.getRandomValues) {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < len; i += 1) bytes[i] = Math.floor(Math.random() * 256);
  }
  let out = '';
  for (let i = 0; i < len; i += 1) {
    out += ROOM_ALPHABET[bytes[i] % ROOM_ALPHABET.length];
  }
  return out;
}

export function generateSyncDeviceId() {
  const bytes = new Uint8Array(6);
  if (globalThis.crypto?.getRandomValues) {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < 6; i += 1) bytes[i] = Math.floor(Math.random() * 256);
  }
  return (
    'p_' +
    Array.from(bytes)
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
  );
}

// Pure-JS SHA-256 (synchronous topic derivation + non-HTTPS fallback)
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

export function sha256HexSync(asciiOrBytes) {
  const bytes = sha256Bytes(asciiOrBytes);
  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

function sha256Bytes(asciiOrBytes) {
  const msg =
    typeof asciiOrBytes === 'string' ? new TextEncoder().encode(asciiOrBytes) : asciiOrBytes;
  const bitLen = msg.length * 8;
  const padLen = (msg.length + 9 + 63) & ~63;
  const buf = new Uint8Array(padLen);
  buf.set(msg);
  buf[msg.length] = 0x80;
  const view = new DataView(buf.buffer);
  view.setUint32(padLen - 8, Math.floor(bitLen / 0x100000000), false);
  view.setUint32(padLen - 4, bitLen >>> 0, false);

  let h0 = 0x6a09e667, h1 = 0xbb67ae85, h2 = 0x3c6ef372, h3 = 0xa54ff53a;
  let h4 = 0x510e527f, h5 = 0x9b05688c, h6 = 0x1f83d9ab, h7 = 0x5be0cd19;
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

export async function deriveGroupMaterial(groupSecret) {
  const secret = String(groupSecret || '').trim();
  if (secret.length < 6) return null;
  const topicHash = sha256HexSync(`weights-ephemeral-group-v26:${secret}`);
  const rawKeyBytes = sha256Bytes(`weights-ephemeral-aes-v26:${secret}`);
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
    secret,
    topicId: `wgt26_grp_${topicHash.slice(0, 24)}`,
    mqttBase: `weights/v26/grp/${topicHash.slice(0, 24)}`,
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

export async function encryptGroupPayload(obj, material) {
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

export async function decryptGroupPayload(envelope, material) {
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

/**
 * Detect a privacy-preserving hash of the phone's local network public IP / /64 IPv6 subnet
 * (same technique used by Snapdrop / PairDrop so two phones on the same Wi-Fi/hotspot match automatically).
 */
export async function detectLocalNetworkHash() {
  if (globalThis.__WEIGHTS_DISABLE_NET_SYNC__ || typeof fetch === 'undefined') {
    return 'local_dev';
  }
  const normalizeIpSubnet = (rawIp) => {
    const ip = String(rawIp || '').trim();
    if (!ip) return '';
    if (ip.includes(':')) {
      // IPv6: devices on the same LAN share the /64 prefix (first 4 hextets)
      return ip.split(':').slice(0, 4).join(':').toLowerCase();
    }
    return ip;
  };

  try {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 1600);
    const res = await fetch('https://1.1.1.1/cdn-cgi/trace', { signal: ctrl.signal });
    clearTimeout(t);
    if (res.ok) {
      const txt = await res.text();
      const m = txt.match(/^ip=(.+)$/m);
      const norm = normalizeIpSubnet(m?.[1]);
      if (norm) return sha256HexSync(`weights-lan-v26:${norm}`).slice(0, 16);
    }
  } catch {
    // Fallback below
  }

  try {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), 1600);
    const res = await fetch('https://api.ipify.org?format=json', { signal: ctrl.signal });
    clearTimeout(t);
    if (res.ok) {
      const j = await res.json();
      const norm = normalizeIpSubnet(j?.ip);
      if (norm) return sha256HexSync(`weights-lan-v26:${norm}`).slice(0, 16);
    }
  } catch {
    // Offline or restricted network
  }
  return 'unknown_net';
}

// Minimal OASIS MQTT 3.1.1 over WSS Helpers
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

function mqttBuildPublish(topic, payloadStr, { retain = false } = {}) {
  const topicBytes = mqttEncodeUtf8(topic);
  const plBytes = new TextEncoder().encode(payloadStr);
  const totalLen = topicBytes.length + plBytes.length;
  const header = [retain ? 0x31 : 0x30, ...mqttEncodeVarLen(totalLen)];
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
      const topic = new TextDecoder().decode(body.subarray(2, 2 + tLen));
      const pStart = 2 + tLen + (qos > 0 ? 2 : 0);
      if (pStart <= body.length) {
        const text = new TextDecoder().decode(body.subarray(pStart));
        results.push({ type: 'publish', topic, payload: text });
      }
    }
  }
  return results;
}

export class TemporaryPartnerGroupEngine {
  constructor({ onStateChange, onPeerGroupSnapshot, onGroupEnded } = {}) {
    this.onStateChange = onStateChange || (() => {});
    this.onPeerGroupSnapshot = onPeerGroupSnapshot || (() => {});
    this.onGroupEnded = onGroupEnded || (() => {});

    this.mode = 'off'; // 'off' | 'searching' | 'grouped'
    this.deviceId = '';
    this.myName = 'Partner';
    this.lanHash = '';
    this.nearbyCandidates = new Map(); // peerId -> { peerId, name, lanHash, ts }

    this.groupSecret = '';
    this.peerName = '';
    this.material = null;

    this.discoveryBc = null;
    this.discoveryNtfyWs = null;
    this.beaconTimer = null;
    this.searchTimeoutTimer = null;

    this.groupBc = null;
    this.groupNtfyWs = null;
    this.groupNtfyReconnect = null;

    this.mqttWs = null;
    this.mqttReady = false;
    this.mqttBrokerIdx = 0;
    this.mqttPingTimer = null;
    this.mqttReconnect = null;

    this.pendingPublishTimer = null;
    this.groupEchoTimer = null;
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';
    this.outboundSeq = 0;
    this.peerMaxTs = {};

    this._onVisibility = () => {
      if (typeof document !== 'undefined' && document.visibilityState === 'visible') {
        if (this.mode === 'grouped' && this._canUseNetwork()) {
          this._ensureGroupSockets();
          void this._pollGroupHistory();
        }
      }
    };
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', this._onVisibility);
    }
  }

  _nextOutboundTs(baseTs = Date.now()) {
    const next = Math.max(Number(baseTs) || Date.now(), (this.outboundSeq || 0) + 1);
    this.outboundSeq = next;
    return next;
  }

  getSnapshot() {
    return {
      mode: this.mode,
      lanHash: this.lanHash,
      peerName: this.peerName,
      candidates: [...this.nearbyCandidates.values()].filter(
        (c) => Date.now() - c.ts < 25000
      ),
    };
  }

  async startDiscovery({ deviceId, myName }) {
    this.stopAll({ silent: true });
    this.deviceId = deviceId || generateSyncDeviceId();
    this.myName = myName && myName !== 'You' ? myName : 'Partner';
    this.mode = 'searching';
    this.nearbyCandidates.clear();
    this._emitState();

    this.lanHash = await detectLocalNetworkHash();
    if (this.mode !== 'searching') return;
    this._emitState();

    const slot15m = Math.floor(Date.now() / (15 * 60 * 1000));
    this.discoveryTopic = `wgt26_disc_${slot15m}`;
    this.discoveryMqttBase = `weights/v26/disc/${slot15m}`;

    if (typeof BroadcastChannel !== 'undefined') {
      try {
        this.discoveryBc = new BroadcastChannel('wgt26_local_discovery');
        this.discoveryBc.onmessage = (ev) => {
          if (typeof ev.data === 'string') this._handleDiscoveryFrame(ev.data, true);
        };
      } catch {
        this.discoveryBc = null;
      }
    }

    if (this._canUseNetwork()) {
      this._connectDiscoveryNtfy();
      this._connectMqtt();
    }

    const sendHello = () => {
      if (this.mode !== 'searching') return;
      const frame = JSON.stringify({
        kind: 'hello',
        peerId: this.deviceId,
        name: this.myName,
        lanHash: this.lanHash,
        ts: Date.now(),
      });
      this._broadcastDiscovery(frame);
    };

    sendHello();
    this.beaconTimer = setInterval(sendHello, 2200);
    this.searchTimeoutTimer = setTimeout(() => {
      if (this.mode === 'searching') {
        this.stopAll();
      }
    }, SEARCH_TIMEOUT_MS);
  }

  confirmJoinCandidate(candidatePeerId) {
    if (this.mode !== 'searching') return;
    const cand = this.nearbyCandidates.get(candidatePeerId);
    if (!cand) return;
    const secret = generateEphemeralSecret(12);
    const inviteFrame = JSON.stringify({
      kind: 'join_group',
      fromId: this.deviceId,
      fromName: this.myName,
      targetId: cand.peerId,
      groupSecret: secret,
      ts: Date.now(),
    });
    this._broadcastDiscovery(inviteFrame);
    void this.joinTemporaryGroup({
      deviceId: this.deviceId,
      myName: this.myName,
      groupSecret: secret,
      peerName: cand.name || 'Partner',
    });
  }

  async joinTemporaryGroup({ deviceId, myName, groupSecret, peerName = 'Partner' }) {
    const material = await deriveGroupMaterial(groupSecret);
    if (!material) return;

    this._stopDiscoveryOnly();
    this.deviceId = deviceId || this.deviceId || generateSyncDeviceId();
    this.myName = myName && myName !== 'You' ? myName : 'Partner';
    this.groupSecret = groupSecret;
    this.peerName = peerName || 'Partner';
    this.material = material;
    this.mode = 'grouped';
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';

    if (typeof BroadcastChannel !== 'undefined') {
      try {
        this.groupBc = new BroadcastChannel(`wgt26_grp_${material.topicId}`);
        this.groupBc.onmessage = (ev) => {
          if (typeof ev.data === 'string') void this._handleGroupEnvelope(ev.data);
        };
      } catch {
        this.groupBc = null;
      }
    }

    if (this._canUseNetwork()) {
      this._ensureGroupSockets();
      void this._pollGroupHistory();
    }

    this._emitState();

    // Re-broadcast initial group snapshot shortly after join so a peer opening groupBc a few ms later receives it
    if (this.groupEchoTimer) clearTimeout(this.groupEchoTimer);
    this.groupEchoTimer = setTimeout(() => {
      this.groupEchoTimer = null;
      if (this.mode === 'grouped' && this.groupBc && this.lastEncryptedEnvelope) {
        try {
          this.groupBc.postMessage(this.lastEncryptedEnvelope);
        } catch {}
      }
    }, 80);
  }

  async leaveGroup({ notifyPeer = true } = {}) {
    if (notifyPeer && this.mode === 'grouped' && this.material) {
      try {
        const byeEnv = await encryptGroupPayload(
          {
            v: 3,
            kind: 'bye',
            sid: this.deviceId,
            name: this.myName,
            ts: this._nextOutboundTs(),
          },
          this.material
        );
        if (this.groupBc) this.groupBc.postMessage(byeEnv);
        if (this._canUseNetwork()) {
          this._publishMqttGroup(byeEnv, { retain: false });
          void this._postNtfy(this.material.topicId, byeEnv);
        }
      } catch {
        // Ignore
      }
    }
    this.stopAll();
  }

  stopAll({ silent = false } = {}) {
    this._stopDiscoveryOnly();
    this.mode = 'off';
    this.groupSecret = '';
    this.peerName = '';
    this.material = null;
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';

    if (this.pendingPublishTimer) {
      clearTimeout(this.pendingPublishTimer);
      this.pendingPublishTimer = null;
    }
    if (this.groupEchoTimer) {
      clearTimeout(this.groupEchoTimer);
      this.groupEchoTimer = null;
    }
    if (this.groupNtfyReconnect) {
      clearTimeout(this.groupNtfyReconnect);
      this.groupNtfyReconnect = null;
    }
    if (this.mqttReconnect) {
      clearTimeout(this.mqttReconnect);
      this.mqttReconnect = null;
    }
    if (this.mqttPingTimer) {
      clearInterval(this.mqttPingTimer);
      this.mqttPingTimer = null;
    }
    if (this.groupBc) {
      try {
        this.groupBc.close();
      } catch {}
      this.groupBc = null;
    }
    if (this.groupNtfyWs) {
      try {
        this.groupNtfyWs.onclose = null;
        this.groupNtfyWs.close();
      } catch {}
      this.groupNtfyWs = null;
    }
    if (this.mqttWs) {
      try {
        this.mqttWs.onclose = null;
        this.mqttWs.close();
      } catch {}
      this.mqttWs = null;
    }
    this.mqttReady = false;
    if (!silent) this._emitState();
  }

  publishGroupSnapshot(snapshot, { immediate = false } = {}) {
    if (this.mode !== 'grouped' || !this.material || !snapshot) return;
    const digest = JSON.stringify({ ...snapshot, ts: 0 });
    if (!immediate && digest === this.lastOutboundDigest) return;

    if (this.pendingPublishTimer) {
      clearTimeout(this.pendingPublishTimer);
      this.pendingPublishTimer = null;
    }

    const doSend = async () => {
      if (this.mode !== 'grouped' || !this.material) return;
      this.lastOutboundDigest = digest;
      const outTs = this._nextOutboundTs(snapshot.ts);
      const envelope = await encryptGroupPayload(
        { ...snapshot, kind: 'snapshot', ts: outTs },
        this.material
      );
      this.lastEncryptedEnvelope = envelope;

      if (this.groupBc) {
        try {
          this.groupBc.postMessage(envelope);
        } catch {}
      }
      if (this._canUseNetwork()) {
        this._publishMqttGroup(envelope, { retain: true });
        void this._postNtfy(this.material.topicId, envelope);
      }
    };

    if (immediate) {
      void doSend();
    } else {
      this.pendingPublishTimer = setTimeout(() => {
        this.pendingPublishTimer = null;
        void doSend();
      }, 350);
    }
  }

  _stopDiscoveryOnly() {
    if (this.beaconTimer) {
      clearInterval(this.beaconTimer);
      this.beaconTimer = null;
    }
    if (this.searchTimeoutTimer) {
      clearTimeout(this.searchTimeoutTimer);
      this.searchTimeoutTimer = null;
    }
    if (this.discoveryBc) {
      try {
        this.discoveryBc.close();
      } catch {}
      this.discoveryBc = null;
    }
    if (this.discoveryNtfyWs) {
      try {
        this.discoveryNtfyWs.onclose = null;
        this.discoveryNtfyWs.close();
      } catch {}
      this.discoveryNtfyWs = null;
    }
    this.nearbyCandidates.clear();
  }

  _canUseNetwork() {
    if (globalThis.__WEIGHTS_DISABLE_NET_SYNC__) return false;
    if (typeof window === 'undefined' || typeof WebSocket === 'undefined') return false;
    if (!window.location?.protocol?.startsWith('http')) return false;
    if (typeof navigator !== 'undefined' && navigator.onLine === false) return false;
    return true;
  }

  _emitState() {
    this.onStateChange(this.getSnapshot());
  }

  _broadcastDiscovery(frameStr) {
    if (this.discoveryBc) {
      try {
        this.discoveryBc.postMessage(frameStr);
      } catch {}
    }
    if (this._canUseNetwork()) {
      if (this.mqttReady && this.mqttWs?.readyState === WebSocket.OPEN) {
        try {
          this.mqttWs.send(
            mqttBuildPublish(`${this.discoveryMqttBase}/${this.deviceId}`, frameStr, {
              retain: false,
            })
          );
        } catch {}
      }
      void this._postNtfy(this.discoveryTopic, frameStr);
    }
  }

  _handleDiscoveryFrame(rawStr, isLocalBus = false) {
    if (this.mode !== 'searching') return;
    try {
      const msg = JSON.parse(rawStr);
      if (!msg || typeof msg !== 'object') return;

      if (msg.kind === 'join_group' && msg.targetId === this.deviceId && msg.groupSecret) {
        void this.joinTemporaryGroup({
          deviceId: this.deviceId,
          myName: this.myName,
          groupSecret: msg.groupSecret,
          peerName: msg.fromName || 'Partner',
        });
        return;
      }

      if (msg.kind === 'hello' && msg.peerId && msg.peerId !== this.deviceId) {
        if (Math.abs(Date.now() - (Number(msg.ts) || 0)) > 25000) return;

        const sameLan =
          isLocalBus ||
          (this.lanHash &&
            this.lanHash !== 'unknown_net' &&
            msg.lanHash === this.lanHash);

        if (sameLan) {
          // Both users actively tapped Partner Mode on the same local Wi-Fi/LAN!
          // Deterministic tie-breaker initiates the private encrypted group handshake;
          // the other side also replies immediately with hello so both meet within < 400ms.
          if (String(this.deviceId) < String(msg.peerId)) {
            const secret = generateEphemeralSecret(12);
            const inviteFrame = JSON.stringify({
              kind: 'join_group',
              fromId: this.deviceId,
              fromName: this.myName,
              targetId: msg.peerId,
              groupSecret: secret,
              ts: Date.now(),
            });
            this._broadcastDiscovery(inviteFrame);
            void this.joinTemporaryGroup({
              deviceId: this.deviceId,
              myName: this.myName,
              groupSecret: secret,
              peerName: msg.name || 'Partner',
            });
          } else {
            // Immediately echo hello so the lower-ID peer triggers join_group right away
            const reply = JSON.stringify({
              kind: 'hello',
              peerId: this.deviceId,
              name: this.myName,
              lanHash: this.lanHash,
              ts: Date.now(),
            });
            this._broadcastDiscovery(reply);
          }
          return;
        }

        // Different IP (e.g. one phone on 5G cellular): surface 1-tap "Join <Name>" confirmation
        this.nearbyCandidates.set(msg.peerId, {
          peerId: msg.peerId,
          name: msg.name || 'Partner',
          lanHash: msg.lanHash || '',
          ts: Date.now(),
        });
        this._emitState();
      }
    } catch {
      // Ignore malformed discovery frame
    }
  }

  _connectDiscoveryNtfy() {
    if (this.mode !== 'searching' || !this.discoveryTopic) return;
    try {
      const ws = new WebSocket(`wss://ntfy.sh/${this.discoveryTopic}/ws?since=20s`);
      this.discoveryNtfyWs = ws;
      ws.onmessage = (ev) => {
        try {
          const p = JSON.parse(String(ev.data || ''));
          if (p?.event === 'message' && typeof p.message === 'string') {
            this._handleDiscoveryFrame(p.message, false);
          }
        } catch {}
      };
      ws.onerror = () => {};
    } catch {}
  }

  _ensureGroupSockets() {
    if (this.mode !== 'grouped' || !this.material) return;
    if (!this.groupNtfyWs || this.groupNtfyWs.readyState > WebSocket.OPEN) {
      this._connectGroupNtfy();
    }
    if (!this.mqttWs || this.mqttWs.readyState > WebSocket.OPEN) {
      this._connectMqtt();
    } else if (this.mqttReady) {
      try {
        this.mqttWs.send(mqttBuildSubscribe(`${this.material.mqttBase}/+`));
        if (this.lastEncryptedEnvelope) {
          this._publishMqttGroup(this.lastEncryptedEnvelope, { retain: true });
        }
      } catch {}
    }
  }

  _connectGroupNtfy() {
    if (this.mode !== 'grouped' || !this.material) return;
    if (this.groupNtfyReconnect) {
      clearTimeout(this.groupNtfyReconnect);
      this.groupNtfyReconnect = null;
    }
    try {
      const ws = new WebSocket(`wss://ntfy.sh/${this.material.topicId}/ws?since=2h`);
      this.groupNtfyWs = ws;
      ws.onmessage = (ev) => {
        try {
          const p = JSON.parse(String(ev.data || ''));
          if (p?.event === 'message' && typeof p.message === 'string') {
            void this._handleGroupEnvelope(p.message);
          }
        } catch {}
      };
      ws.onerror = () => {};
      ws.onclose = () => {
        if (this.mode === 'grouped') {
          this.groupNtfyReconnect = setTimeout(() => this._connectGroupNtfy(), 4000);
        }
      };
    } catch {}
  }

  async _pollGroupHistory() {
    if (this.mode !== 'grouped' || !this.material || typeof fetch === 'undefined') return;
    try {
      const res = await fetch(`https://ntfy.sh/${this.material.topicId}/json?poll=1&since=2h`);
      if (!res.ok) return;
      const txt = await res.text();
      for (const line of txt.split('\n')) {
        if (!line.trim()) continue;
        try {
          const item = JSON.parse(line);
          if (item?.event === 'message' && typeof item.message === 'string') {
            await this._handleGroupEnvelope(item.message);
          }
        } catch {}
      }
    } catch {}
  }

  async _postNtfy(topic, bodyStr) {
    if (!topic || typeof fetch === 'undefined') return;
    try {
      await fetch(`https://ntfy.sh/${topic}`, { method: 'POST', body: bodyStr });
    } catch {}
  }

  _connectMqtt() {
    if (this.mode === 'off') return;
    if (this.mqttReconnect) {
      clearTimeout(this.mqttReconnect);
      this.mqttReconnect = null;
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
        ws.send(mqttBuildConnect(`w26_${this.deviceId}_${Math.floor(Math.random() * 9999)}`));
      };

      ws.onmessage = (ev) => {
        if (!(ev.data instanceof ArrayBuffer)) return;
        for (const pkt of mqttParseIncomingPackets(ev.data)) {
          if (pkt.type === 'connack' && pkt.code === 0) {
            this.mqttReady = true;
            if (this.mode === 'searching' && this.discoveryMqttBase) {
              ws.send(mqttBuildSubscribe(`${this.discoveryMqttBase}/+`));
            } else if (this.mode === 'grouped' && this.material) {
              ws.send(mqttBuildSubscribe(`${this.material.mqttBase}/+`));
              if (this.lastEncryptedEnvelope) {
                this._publishMqttGroup(this.lastEncryptedEnvelope, { retain: true });
              }
            }
            this.mqttPingTimer = setInterval(() => {
              if (this.mqttWs?.readyState === WebSocket.OPEN && this.mqttReady) {
                try {
                  this.mqttWs.send(new Uint8Array([0xc0, 0x00]));
                } catch {}
              }
            }, 25000);
          } else if (pkt.type === 'publish' && pkt.payload) {
            if (this.mode === 'searching' && pkt.topic.startsWith('weights/v26/disc/')) {
              this._handleDiscoveryFrame(pkt.payload, false);
            } else if (this.mode === 'grouped') {
              void this._handleGroupEnvelope(pkt.payload);
            }
          }
        }
      };

      ws.onerror = () => {};
      ws.onclose = () => {
        this.mqttReady = false;
        if (this.mqttPingTimer) {
          clearInterval(this.mqttPingTimer);
          this.mqttPingTimer = null;
        }
        if (this.mode !== 'off') {
          this.mqttBrokerIdx = (this.mqttBrokerIdx + 1) % MQTT_BROKERS.length;
          this.mqttReconnect = setTimeout(() => this._connectMqtt(), 3500);
        }
      };
    } catch {}
  }

  _publishMqttGroup(envelope, { retain = true } = {}) {
    if (!this.mqttReady || !this.mqttWs || this.mqttWs.readyState !== WebSocket.OPEN || !this.material) {
      return;
    }
    try {
      this.mqttWs.send(
        mqttBuildPublish(`${this.material.mqttBase}/${this.deviceId}`, envelope, { retain })
      );
    } catch {}
  }

  async _handleGroupEnvelope(envelopeStr) {
    if (this.mode !== 'grouped' || !this.material) return;
    const msg = await decryptGroupPayload(envelopeStr, this.material);
    if (!msg || msg.v !== 3 || !msg.sid || msg.sid === this.deviceId) return;

    const ts = Number(msg.ts) || 0;
    if (!ts || Math.abs(Date.now() - ts) > GROUP_SNAPSHOT_TTL_MS) return;

    const prevTs = this.peerMaxTs[msg.sid] || 0;
    if (ts <= prevTs) return;
    this.peerMaxTs[msg.sid] = ts;

    let nameChanged = false;
    if (msg.name && msg.name !== 'Partner' && msg.name !== this.peerName) {
      this.peerName = msg.name;
      nameChanged = true;
    }

    if (msg.kind === 'bye' || msg.phase === 'summary') {
      const endedBy = msg.name || this.peerName || 'Partner';
      this.stopAll();
      this.onGroupEnded(endedBy, msg.phase === 'summary' ? 'finished' : 'left');
      return;
    }

    if (nameChanged) this._emitState();
    this.onPeerGroupSnapshot(msg);
  }
}
