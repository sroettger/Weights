/**
 * Weights — Online Friends & Ephemeral Shared Workout Session Engine (v28)
 *
 * - Zero local-network / "join nearby" scanning.
 * - Users add friends explicitly via QR Code / Invite Link or by Email (synced via Google Cloud).
 * - Each friendship establishes an end-to-end encrypted (`AES-GCM-256`) signaling channel online
 *   (`ntfy.sh` WSS/HTTPS + MQTT over WSS failover + local `BroadcastChannel` for same-device tabs).
 * - Workouts are 100% solo by default. When you tap "Start Session" with a friend (and they accept
 *   or also start with you), both apps join an ephemeral encrypted session for that workout only.
 */

const ROOM_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const INVITE_TTL_MS = 25 * 60 * 1000;
const GROUP_SNAPSHOT_TTL_MS = 2.5 * 3600 * 1000;
const MQTT_BROKERS = [
  'wss://broker.emqx.io:8084/mqtt',
  'wss://broker.hivemq.com:8884/mqtt',
];

export function generateEphemeralSecret(len = 14) {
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

export function normalizeFriendEmail(rawEmail) {
  const clean = String(rawEmail || '').trim().toLowerCase();
  if (!clean.includes('@')) return '';
  const [local, domain] = clean.split('@');
  if (!local || !domain) return '';
  const canonDomain = domain === 'googlemail.com' ? 'gmail.com' : domain;
  return `${local}@${canonDomain}`;
}

export function deriveEmailPairSecret(emailA, emailB) {
  const a = normalizeFriendEmail(emailA);
  const b = normalizeFriendEmail(emailB);
  if (!a || !b || a === b) return '';
  const sorted = [a, b].sort().join('|');
  return 'em_' + sha256HexSync(`weights-friend-pair-v28:${sorted}`).slice(0, 26);
}

export function deriveEmailInboxTopic(email) {
  const norm = normalizeFriendEmail(email);
  if (!norm) return '';
  return 'wgt28_inb_' + sha256HexSync(`weights-friend-inbox-v28:${norm}`).slice(0, 22);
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
  const topicHash = sha256HexSync(`weights-ephemeral-group-v28:${secret}`);
  const rawKeyBytes = sha256Bytes(`weights-ephemeral-aes-v28:${secret}`);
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
    topicId: `wgt28_ch_${topicHash.slice(0, 22)}`,
    mqttBase: `weights/v28/ch/${topicHash.slice(0, 22)}`,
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

function mqttBuildSubscribe(topicFilter, pktId = 1) {
  const body = [(pktId >> 8) & 0xff, pktId & 0xff, ...mqttEncodeUtf8(topicFilter), 0x00];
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

export class OnlineFriendEngine {
  constructor({
    onStateChange,
    onFriendPaired,
    onFriendRequestReceived,
    onPeerGroupSnapshot,
    onGroupEnded,
  } = {}) {
    this.onStateChange = onStateChange || (() => {});
    this.onFriendPaired = onFriendPaired || (() => {});
    this.onFriendRequestReceived = onFriendRequestReceived || (() => {});
    this.onPeerGroupSnapshot = onPeerGroupSnapshot || (() => {});
    this.onGroupEnded = onGroupEnded || (() => {});

    // Session state: 'off' | 'inviting' | 'grouped'
    this.mode = 'off';
    this.deviceId = '';
    this.myName = 'Friend';
    this.myEmail = '';
    this.myInviteSecret = '';
    this.friends = [];

    // Active outgoing invite or active group
    this.invitingFriend = null;
    this.groupSecret = '';
    this.peerName = '';
    this.activeFriendId = '';
    this.material = null;

    // Incoming online workout invites & friend requests
    this.incomingSessionInvites = new Map(); // friendId -> { friendId, friendName, sessionSecret, ts }
    this.incomingFriendRequests = new Map(); // normEmail -> { fromEmail, fromName, ts }

    // Friend channel materials & local BroadcastChannels
    this.friendMaterials = new Map(); // topicId -> { friend, material, isQrInvite }
    this.inboxTopic = '';
    this.localBcs = new Map(); // topicId -> BroadcastChannel
    this.friendNtfyWs = null;
    this.friendTopicsKey = '';
    this.friendNtfyReconnect = null;

    // Active workout group channels
    this.groupBc = null;
    this.groupNtfyWs = null;
    this.groupNtfyReconnect = null;
    this.groupEchoTimer = null;

    // Shared MQTT WSS client
    this.mqttWs = null;
    this.mqttReady = false;
    this.mqttBrokerIdx = 0;
    this.mqttPingTimer = null;
    this.mqttReconnect = null;
    this.mqttSubId = 1;

    this.pendingPublishTimer = null;
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';
    this.outboundSeq = 0;
    this.peerMaxTs = {};
    this.seenControlIds = new Set();

    this._onVisibility = () => {
      if (typeof document !== 'undefined' && document.visibilityState === 'visible') {
        if (this._canUseNetwork()) {
          this._ensureFriendListeners();
          if (this.mode === 'grouped') {
            this._ensureGroupSockets();
            void this._pollGroupHistory();
          }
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
    const now = Date.now();
    const invites = [...this.incomingSessionInvites.values()].filter(
      (inv) => now - inv.ts < INVITE_TTL_MS
    );
    const friendReqs = [...this.incomingFriendRequests.values()].filter(
      (r) => now - r.ts < 7 * 86400000
    );
    return {
      mode: this.mode,
      peerName: this.peerName,
      invitingFriend: this.invitingFriend,
      activeFriendId: this.activeFriendId,
      sessionInvites: invites,
      friendRequests: friendReqs,
    };
  }

  async syncIdentityAndFriends({
    deviceId,
    myName,
    myEmail = '',
    myInviteSecret = '',
    friends = [],
  }) {
    this.deviceId = deviceId || this.deviceId || generateSyncDeviceId();
    this.myName = myName && myName !== 'You' ? myName : 'Friend';
    this.myEmail = normalizeFriendEmail(myEmail);
    this.myInviteSecret = String(myInviteSecret || '').trim();
    this.friends = Array.isArray(friends) ? friends.filter((f) => f && f.pairSecret) : [];

    const nextMap = new Map();
    for (const f of this.friends) {
      const mat = await deriveGroupMaterial(f.pairSecret);
      if (mat) {
        nextMap.set(mat.topicId, { friend: f, material: mat, isQrInvite: false });
      }
    }
    if (this.myInviteSecret) {
      const qrMat = await deriveGroupMaterial(this.myInviteSecret);
      if (qrMat && !nextMap.has(qrMat.topicId)) {
        nextMap.set(qrMat.topicId, { friend: null, material: qrMat, isQrInvite: true });
      }
    }
    this.friendMaterials = nextMap;
    this.inboxTopic = this.myEmail ? deriveEmailInboxTopic(this.myEmail) : '';

    // Sync local BroadcastChannels for instant same-browser testing & multi-tab sync
    const wantedTopics = new Set([...nextMap.keys()]);
    if (this.inboxTopic) wantedTopics.add(this.inboxTopic);

    for (const [topic, bc] of this.localBcs.entries()) {
      if (!wantedTopics.has(topic)) {
        try {
          bc.close();
        } catch {}
        this.localBcs.delete(topic);
      }
    }

    if (typeof BroadcastChannel !== 'undefined') {
      for (const topic of wantedTopics) {
        if (!this.localBcs.has(topic)) {
          try {
            const bc = new BroadcastChannel(`wgt28_bc_${topic}`);
            bc.onmessage = (ev) => {
              if (typeof ev.data === 'string') {
                void this._handleFriendOrInboxFrame(topic, ev.data);
              }
            };
            this.localBcs.set(topic, bc);
          } catch {}
        }
      }
    }

    if (this._canUseNetwork()) {
      this._ensureFriendListeners();
    }
  }

  async announceFriendPair(pairSecret, { targetEmail = '' } = {}) {
    const mat = await deriveGroupMaterial(pairSecret);
    if (!mat) return;
    const ackObj = {
      v: 4,
      kind: 'friend_ack',
      id: `ack_${this.deviceId}_${this._nextOutboundTs()}`,
      sid: this.deviceId,
      name: this.myName,
      email: this.myEmail,
      ts: Date.now(),
    };
    const env = await encryptGroupPayload(ackObj, mat);
    this._sendOnTopic(mat.topicId, mat.mqttBase, env, { retain: true });

    const normTarget = normalizeFriendEmail(targetEmail);
    if (normTarget && this.myEmail && normTarget !== this.myEmail) {
      const targetInbox = deriveEmailInboxTopic(normTarget);
      if (targetInbox) {
        const reqFrame = JSON.stringify({
          v: 4,
          kind: 'friend_req',
          id: `req_${this.deviceId}_${this._nextOutboundTs()}`,
          sid: this.deviceId,
          fromName: this.myName,
          fromEmail: this.myEmail,
          ts: Date.now(),
        });
        this._sendOnTopic(targetInbox, `weights/v28/inb/${targetInbox}`, reqFrame, {
          retain: false,
        });
      }
    }
  }

  dismissFriendRequest(fromEmail) {
    const norm = normalizeFriendEmail(fromEmail);
    if (norm && this.incomingFriendRequests.has(norm)) {
      this.incomingFriendRequests.delete(norm);
      this._emitState();
    }
  }

  async startSessionWithFriend(friend) {
    if (!friend?.pairSecret) return;

    // If this friend already sent us an active session invite, accept it immediately!
    const existingInvite = this.incomingSessionInvites.get(friend.id);
    if (existingInvite && Date.now() - existingInvite.ts < INVITE_TTL_MS) {
      await this.acceptSessionInvite(friend.id);
      return;
    }

    const mat = await deriveGroupMaterial(friend.pairSecret);
    if (!mat) return;

    const sessionSecret = generateEphemeralSecret(14);
    this.invitingFriend = { id: friend.id, name: friend.name, pairSecret: friend.pairSecret };
    this.activeFriendId = friend.id;

    // Pre-open the temporary group channel so we immediately hear our friend join
    await this.joinTemporaryGroup({
      deviceId: this.deviceId,
      myName: this.myName,
      groupSecret: sessionSecret,
      peerName: friend.name || 'Friend',
      friendId: friend.id,
      asPendingInvite: true,
    });

    const inviteObj = {
      v: 4,
      kind: 'session_invite',
      id: `inv_${this.deviceId}_${this._nextOutboundTs()}`,
      sid: this.deviceId,
      name: this.myName,
      email: this.myEmail,
      sessionSecret,
      ts: Date.now(),
    };
    const env = await encryptGroupPayload(inviteObj, mat);
    this._sendOnTopic(mat.topicId, mat.mqttBase, env, { retain: true });
  }

  async cancelSessionInvite() {
    const friend = this.invitingFriend;
    const curSecret = this.groupSecret;
    this.invitingFriend = null;
    this.stopSessionOnly();

    if (friend?.pairSecret && curSecret) {
      const mat = await deriveGroupMaterial(friend.pairSecret);
      if (mat) {
        const cancelObj = {
          v: 4,
          kind: 'session_cancel',
          id: `can_${this.deviceId}_${this._nextOutboundTs()}`,
          sid: this.deviceId,
          sessionSecret: curSecret,
          ts: Date.now(),
        };
        const env = await encryptGroupPayload(cancelObj, mat);
        this._sendOnTopic(mat.topicId, mat.mqttBase, env, { retain: true });
      }
    }
  }

  async acceptSessionInvite(friendId) {
    const inv = this.incomingSessionInvites.get(friendId);
    if (!inv) return false;
    this.incomingSessionInvites.delete(friendId);

    const friend = this.friends.find((f) => f.id === friendId);
    if (friend?.pairSecret) {
      const mat = await deriveGroupMaterial(friend.pairSecret);
      if (mat) {
        const accObj = {
          v: 4,
          kind: 'session_accept',
          id: `acc_${this.deviceId}_${this._nextOutboundTs()}`,
          sid: this.deviceId,
          name: this.myName,
          sessionSecret: inv.sessionSecret,
          ts: Date.now(),
        };
        const env = await encryptGroupPayload(accObj, mat);
        this._sendOnTopic(mat.topicId, mat.mqttBase, env, { retain: false });
      }
    }

    await this.joinTemporaryGroup({
      deviceId: this.deviceId,
      myName: this.myName,
      groupSecret: inv.sessionSecret,
      peerName: inv.friendName || friend?.name || 'Friend',
      friendId,
      asPendingInvite: false,
    });
    return true;
  }

  dismissSessionInvite(friendId) {
    if (this.incomingSessionInvites.has(friendId)) {
      this.incomingSessionInvites.delete(friendId);
      this._emitState();
    }
  }

  async joinTemporaryGroup({
    deviceId,
    myName,
    groupSecret,
    peerName = 'Friend',
    friendId = '',
    asPendingInvite = false,
  }) {
    const material = await deriveGroupMaterial(groupSecret);
    if (!material) return;

    this._closeGroupTransportOnly();
    this.deviceId = deviceId || this.deviceId || generateSyncDeviceId();
    this.myName = myName && myName !== 'You' ? myName : 'Friend';
    this.groupSecret = groupSecret;
    this.peerName = peerName || 'Friend';
    this.activeFriendId = friendId || this.activeFriendId || '';
    this.material = material;
    this.mode = asPendingInvite ? 'inviting' : 'grouped';
    if (!asPendingInvite) {
      this.invitingFriend = null;
    }
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';

    if (typeof BroadcastChannel !== 'undefined') {
      try {
        this.groupBc = new BroadcastChannel(`wgt28_grp_${material.topicId}`);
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

    if (this.groupEchoTimer) clearTimeout(this.groupEchoTimer);
    this.groupEchoTimer = setTimeout(() => {
      this.groupEchoTimer = null;
      if (
        (this.mode === 'grouped' || this.mode === 'inviting') &&
        this.groupBc &&
        this.lastEncryptedEnvelope
      ) {
        try {
          this.groupBc.postMessage(this.lastEncryptedEnvelope);
        } catch {}
      }
    }, 80);
  }

  async leaveGroup({ notifyPeer = true } = {}) {
    if (this.mode === 'inviting') {
      await this.cancelSessionInvite();
      return;
    }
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
          this._publishMqtt(`${this.material.mqttBase}/${this.deviceId}`, byeEnv, {
            retain: false,
          });
          void this._postNtfy(this.material.topicId, byeEnv);
        }
      } catch {}
    }
    this.stopSessionOnly();
  }

  stopSessionOnly({ silent = false } = {}) {
    this._closeGroupTransportOnly();
    this.mode = 'off';
    this.invitingFriend = null;
    this.groupSecret = '';
    this.peerName = '';
    this.activeFriendId = '';
    this.material = null;
    this.lastOutboundDigest = '';
    this.lastEncryptedEnvelope = '';
    if (!silent) this._emitState();
  }

  stopAll({ silent = false } = {}) {
    this.stopSessionOnly({ silent: true });
    for (const bc of this.localBcs.values()) {
      try {
        bc.close();
      } catch {}
    }
    this.localBcs.clear();
    if (this.friendNtfyReconnect) {
      clearTimeout(this.friendNtfyReconnect);
      this.friendNtfyReconnect = null;
    }
    if (this.friendNtfyWs) {
      try {
        this.friendNtfyWs.onclose = null;
        this.friendNtfyWs.close();
      } catch {}
      this.friendNtfyWs = null;
    }
    this.friendTopicsKey = '';
    if (this.mqttReconnect) {
      clearTimeout(this.mqttReconnect);
      this.mqttReconnect = null;
    }
    if (this.mqttPingTimer) {
      clearInterval(this.mqttPingTimer);
      this.mqttPingTimer = null;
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
    if ((this.mode !== 'grouped' && this.mode !== 'inviting') || !this.material || !snapshot) return;
    const digest = JSON.stringify({ ...snapshot, ts: 0 });
    if (!immediate && digest === this.lastOutboundDigest) return;

    if (this.pendingPublishTimer) {
      clearTimeout(this.pendingPublishTimer);
      this.pendingPublishTimer = null;
    }

    const doSend = async () => {
      if ((this.mode !== 'grouped' && this.mode !== 'inviting') || !this.material) return;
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
        this._publishMqtt(`${this.material.mqttBase}/${this.deviceId}`, envelope, {
          retain: true,
        });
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

  _closeGroupTransportOnly() {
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

  _sendOnTopic(topicId, mqttBase, payloadStr, { retain = false } = {}) {
    const bc = this.localBcs.get(topicId);
    if (bc) {
      try {
        bc.postMessage(payloadStr);
      } catch {}
    } else if (typeof BroadcastChannel !== 'undefined') {
      try {
        const tmpBc = new BroadcastChannel(`wgt28_bc_${topicId}`);
        tmpBc.postMessage(payloadStr);
        setTimeout(() => {
          try {
            tmpBc.close();
          } catch {}
        }, 60);
      } catch {}
    }

    if (this._canUseNetwork()) {
      this._publishMqtt(`${mqttBase}/${this.deviceId}`, payloadStr, { retain });
      void this._postNtfy(topicId, payloadStr);
    }
  }

  async _handleFriendOrInboxFrame(topicId, rawStr) {
    // 1. Personal email inbox frame (unencrypted friend_req notification)
    if (this.inboxTopic && topicId === this.inboxTopic) {
      try {
        const msg = JSON.parse(rawStr);
        if (!msg || msg.v !== 4 || msg.kind !== 'friend_req' || msg.sid === this.deviceId) return;
        if (msg.id && this.seenControlIds.has(msg.id)) return;
        if (msg.id) this.seenControlIds.add(msg.id);

        const normFrom = normalizeFriendEmail(msg.fromEmail);
        if (!normFrom || normFrom === this.myEmail) return;
        const alreadyFriend = this.friends.some(
          (f) => normalizeFriendEmail(f.email) === normFrom
        );
        if (alreadyFriend) return;

        this.incomingFriendRequests.set(normFrom, {
          fromEmail: normFrom,
          fromName: String(msg.fromName || normFrom.split('@')[0] || 'Friend').trim(),
          ts: Number(msg.ts) || Date.now(),
        });
        this._emitState();
        this.onFriendRequestReceived({
          fromEmail: normFrom,
          fromName: String(msg.fromName || normFrom.split('@')[0] || 'Friend').trim(),
        });
      } catch {}
      return;
    }

    // 2. Encrypted friend pair channel or QR invite channel
    const entry = this.friendMaterials.get(topicId);
    if (!entry) return;
    const msg = await decryptGroupPayload(rawStr, entry.material);
    if (!msg || msg.v !== 4 || !msg.sid || msg.sid === this.deviceId) return;
    if (msg.id && this.seenControlIds.has(msg.id)) return;
    if (msg.id) this.seenControlIds.add(msg.id);

    if (msg.kind === 'friend_ack') {
      this.onFriendPaired({
        pairSecret: entry.material.secret,
        name: String(msg.name || 'Friend').trim(),
        email: normalizeFriendEmail(msg.email),
        wasMyQrInvite: Boolean(entry.isQrInvite),
      });
      return;
    }

    const friend = entry.friend;
    if (!friend) return;

    if (msg.kind === 'session_cancel') {
      const cur = this.incomingSessionInvites.get(friend.id);
      if (cur && (!msg.sessionSecret || cur.sessionSecret === msg.sessionSecret)) {
        this.incomingSessionInvites.delete(friend.id);
        this._emitState();
      }
      return;
    }

    if (msg.kind === 'session_accept' && msg.sessionSecret) {
      if (this.mode === 'inviting' && this.groupSecret === msg.sessionSecret) {
        this.mode = 'grouped';
        this.invitingFriend = null;
        if (msg.name && msg.name !== 'Friend') this.peerName = msg.name;
        this._emitState();
      }
      return;
    }

    if (msg.kind === 'session_invite' && msg.sessionSecret) {
      const ts = Number(msg.ts) || 0;
      if (!ts || Math.abs(Date.now() - ts) > INVITE_TTL_MS) return;

      // Update friend display name if improved
      if (msg.name && msg.name !== 'Friend' && friend.name !== msg.name) {
        this.onFriendPaired({
          pairSecret: friend.pairSecret,
          name: msg.name,
          email: normalizeFriendEmail(msg.email) || friend.email || '',
          wasMyQrInvite: false,
          silent: true,
        });
      }

      // If we are ALSO actively inviting this exact friend right now, auto-handshake!
      if (this.mode === 'inviting' && this.invitingFriend?.id === friend.id) {
        if (String(this.deviceId) > String(msg.sid)) {
          await this.joinTemporaryGroup({
            deviceId: this.deviceId,
            myName: this.myName,
            groupSecret: msg.sessionSecret,
            peerName: msg.name || friend.name || 'Friend',
            friendId: friend.id,
            asPendingInvite: false,
          });
          const accObj = {
            v: 4,
            kind: 'session_accept',
            id: `acc_${this.deviceId}_${this._nextOutboundTs()}`,
            sid: this.deviceId,
            name: this.myName,
            sessionSecret: msg.sessionSecret,
            ts: Date.now(),
          };
          const env = await encryptGroupPayload(accObj, entry.material);
          this._sendOnTopic(entry.material.topicId, entry.material.mqttBase, env, {
            retain: false,
          });
        } else {
          // Our lower deviceId wins: confirm our sessionSecret & enter grouped mode
          this.mode = 'grouped';
          this.invitingFriend = null;
          this._emitState();
        }
        return;
      }

      if (this.mode === 'grouped' && this.groupSecret === msg.sessionSecret) return;

      this.incomingSessionInvites.set(friend.id, {
        friendId: friend.id,
        friendName: msg.name || friend.name || 'Friend',
        sessionSecret: msg.sessionSecret,
        ts,
      });
      this._emitState();
    }
  }

  _ensureFriendListeners() {
    const topics = [...this.friendMaterials.keys()];
    if (this.inboxTopic) topics.push(this.inboxTopic);
    const key = topics.sort().join(',');

    if (!topics.length) {
      if (this.friendNtfyWs) {
        try {
          this.friendNtfyWs.onclose = null;
          this.friendNtfyWs.close();
        } catch {}
        this.friendNtfyWs = null;
      }
      this.friendTopicsKey = '';
      return;
    }

    if (
      key !== this.friendTopicsKey ||
      !this.friendNtfyWs ||
      this.friendNtfyWs.readyState > WebSocket.OPEN
    ) {
      this.friendTopicsKey = key;
      this._connectFriendNtfy(topics);
    }

    if (!this.mqttWs || this.mqttWs.readyState > WebSocket.OPEN) {
      this._connectMqtt();
    } else if (this.mqttReady) {
      this._subscribeAllMqttTopics();
    }
  }

  _connectFriendNtfy(topics) {
    if (this.friendNtfyReconnect) {
      clearTimeout(this.friendNtfyReconnect);
      this.friendNtfyReconnect = null;
    }
    if (this.friendNtfyWs) {
      try {
        this.friendNtfyWs.onclose = null;
        this.friendNtfyWs.close();
      } catch {}
      this.friendNtfyWs = null;
    }
    if (!topics.length) return;

    try {
      const ws = new WebSocket(`wss://ntfy.sh/${topics.slice(0, 16).join(',')}/ws?since=25m`);
      this.friendNtfyWs = ws;
      ws.onmessage = (ev) => {
        try {
          const p = JSON.parse(String(ev.data || ''));
          if (p?.event === 'message' && typeof p.message === 'string' && p.topic) {
            void this._handleFriendOrInboxFrame(p.topic, p.message);
          }
        } catch {}
      };
      ws.onerror = () => {};
      ws.onclose = () => {
        if (this.friendTopicsKey) {
          this.friendNtfyReconnect = setTimeout(
            () => this._ensureFriendListeners(),
            4500
          );
        }
      };
    } catch {}
  }

  _ensureGroupSockets() {
    if ((this.mode !== 'grouped' && this.mode !== 'inviting') || !this.material) return;
    if (!this.groupNtfyWs || this.groupNtfyWs.readyState > WebSocket.OPEN) {
      this._connectGroupNtfy();
    }
    if (!this.mqttWs || this.mqttWs.readyState > WebSocket.OPEN) {
      this._connectMqtt();
    } else if (this.mqttReady) {
      this._subscribeAllMqttTopics();
      if (this.lastEncryptedEnvelope) {
        this._publishMqtt(`${this.material.mqttBase}/${this.deviceId}`, this.lastEncryptedEnvelope, {
          retain: true,
        });
      }
    }
  }

  _connectGroupNtfy() {
    if ((this.mode !== 'grouped' && this.mode !== 'inviting') || !this.material) return;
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
        if (this.mode === 'grouped' || this.mode === 'inviting') {
          this.groupNtfyReconnect = setTimeout(() => this._connectGroupNtfy(), 4000);
        }
      };
    } catch {}
  }

  async _pollGroupHistory() {
    if ((this.mode !== 'grouped' && this.mode !== 'inviting') || !this.material || typeof fetch === 'undefined') {
      return;
    }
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

  _subscribeAllMqttTopics() {
    if (!this.mqttReady || !this.mqttWs || this.mqttWs.readyState !== WebSocket.OPEN) return;
    try {
      for (const { material } of this.friendMaterials.values()) {
        this.mqttSubId = (this.mqttSubId % 60000) + 1;
        this.mqttWs.send(mqttBuildSubscribe(`${material.mqttBase}/+`, this.mqttSubId));
      }
      if (this.inboxTopic) {
        this.mqttSubId = (this.mqttSubId % 60000) + 1;
        this.mqttWs.send(mqttBuildSubscribe(`weights/v28/inb/${this.inboxTopic}/+`, this.mqttSubId));
      }
      if ((this.mode === 'grouped' || this.mode === 'inviting') && this.material) {
        this.mqttSubId = (this.mqttSubId % 60000) + 1;
        this.mqttWs.send(mqttBuildSubscribe(`${this.material.mqttBase}/+`, this.mqttSubId));
      }
    } catch {}
  }

  _connectMqtt() {
    if (!this.friendMaterials.size && !this.inboxTopic && this.mode === 'off') return;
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
        ws.send(mqttBuildConnect(`w28_${this.deviceId}_${Math.floor(Math.random() * 9999)}`));
      };

      ws.onmessage = (ev) => {
        if (!(ev.data instanceof ArrayBuffer)) return;
        for (const pkt of mqttParseIncomingPackets(ev.data)) {
          if (pkt.type === 'connack' && pkt.code === 0) {
            this.mqttReady = true;
            this._subscribeAllMqttTopics();
            if ((this.mode === 'grouped' || this.mode === 'inviting') && this.lastEncryptedEnvelope && this.material) {
              this._publishMqtt(
                `${this.material.mqttBase}/${this.deviceId}`,
                this.lastEncryptedEnvelope,
                { retain: true }
              );
            }
            this.mqttPingTimer = setInterval(() => {
              if (this.mqttWs?.readyState === WebSocket.OPEN && this.mqttReady) {
                try {
                  this.mqttWs.send(new Uint8Array([0xc0, 0x00]));
                } catch {}
              }
            }, 25000);
          } else if (pkt.type === 'publish' && pkt.payload) {
            if (this.material && pkt.topic.startsWith(`${this.material.mqttBase}/`)) {
              void this._handleGroupEnvelope(pkt.payload);
            } else if (this.inboxTopic && pkt.topic.startsWith(`weights/v28/inb/${this.inboxTopic}/`)) {
              void this._handleFriendOrInboxFrame(this.inboxTopic, pkt.payload);
            } else {
              for (const [topicId, { material }] of this.friendMaterials.entries()) {
                if (pkt.topic.startsWith(`${material.mqttBase}/`)) {
                  void this._handleFriendOrInboxFrame(topicId, pkt.payload);
                  break;
                }
              }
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
        if (this.friendMaterials.size || this.inboxTopic || this.mode !== 'off') {
          this.mqttBrokerIdx = (this.mqttBrokerIdx + 1) % MQTT_BROKERS.length;
          this.mqttReconnect = setTimeout(() => this._connectMqtt(), 3500);
        }
      };
    } catch {}
  }

  _publishMqtt(fullTopic, payloadStr, { retain = true } = {}) {
    if (!this.mqttReady || !this.mqttWs || this.mqttWs.readyState !== WebSocket.OPEN) return;
    try {
      this.mqttWs.send(mqttBuildPublish(fullTopic, payloadStr, { retain }));
    } catch {}
  }

  async _handleGroupEnvelope(envelopeStr) {
    if ((this.mode !== 'grouped' && this.mode !== 'inviting') || !this.material) return;
    const msg = await decryptGroupPayload(envelopeStr, this.material);
    if (!msg || msg.v !== 3 || !msg.sid || msg.sid === this.deviceId) return;

    const ts = Number(msg.ts) || 0;
    if (!ts || Math.abs(Date.now() - ts) > GROUP_SNAPSHOT_TTL_MS) return;

    const prevTs = this.peerMaxTs[msg.sid] || 0;
    if (ts <= prevTs) return;
    this.peerMaxTs[msg.sid] = ts;

    let stateChanged = false;
    if (this.mode === 'inviting') {
      this.mode = 'grouped';
      this.invitingFriend = null;
      stateChanged = true;
    }
    if (msg.name && msg.name !== 'Partner' && msg.name !== 'Friend' && msg.name !== this.peerName) {
      this.peerName = msg.name;
      stateChanged = true;
    }

    if (msg.kind === 'bye' || msg.phase === 'summary') {
      const endedBy = msg.name || this.peerName || 'Friend';
      this.stopSessionOnly();
      this.onGroupEnded(endedBy, msg.phase === 'summary' ? 'finished' : 'left');
      return;
    }

    if (stateChanged) this._emitState();
    this.onPeerGroupSnapshot(msg);
  }
}
