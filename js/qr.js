/**
 * Weights — Pure-JS ISO/IEC 18004 QR Code SVG Generator (Versions 1–8, EC Level L)
 * Zero external dependencies, 100% offline & CSP-safe inline SVG output.
 */

// [totalCodewords, ecCodewordsPerBlock, numBlocks] for Versions 1..8 at Error Correction Level L (01)
const QR_VERSION_L_SPECS = [
  null,
  [26, 7, 1],    // V1 (21x21): 19 data -> 17 bytes
  [44, 10, 1],   // V2 (25x25): 34 data -> 32 bytes
  [70, 15, 1],   // V3 (29x29): 55 data -> 53 bytes
  [100, 20, 1],  // V4 (33x33): 80 data -> 78 bytes
  [134, 26, 1],  // V5 (37x37): 108 data -> 106 bytes
  [172, 18, 2],  // V6 (41x41): 136 data -> 134 bytes
  [196, 20, 2],  // V7 (45x45): 156 data -> 154 bytes
  [242, 24, 2],  // V8 (49x49): 194 data -> 192 bytes
];

const QR_ALIGNMENT_CENTERS = [
  null,
  [],
  [6, 18],
  [6, 22],
  [6, 26],
  [6, 30],
  [6, 34],
  [6, 22, 38],
  [6, 24, 42],
];

// Precomputed BCH(15,5) format info strings (masked with 0x5412) for EC Level L (01) and masks 0..7
const QR_FORMAT_BITS_L = [
  0x77c4, 0x72f3, 0x7daa, 0x789d, 0x662f, 0x6318, 0x6c41, 0x6976,
];

// BCH(18,6) version info strings for V7 and V8
const QR_VERSION_BITS = {
  7: 0x07c94,
  8: 0x085bc,
};

// GF(256) log/exp tables (primitive polynomial 0x11d)
const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);
{
  let x = 1;
  for (let i = 0; i < 255; i += 1) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i += 1) {
    GF_EXP[i] = GF_EXP[i - 255];
  }
}

function gfMul(a, b) {
  if (a === 0 || b === 0) return 0;
  return GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function rsGeneratorPoly(degree) {
  let poly = new Uint8Array([1]);
  for (let i = 0; i < degree; i += 1) {
    const next = new Uint8Array(poly.length + 1);
    const root = GF_EXP[i];
    for (let j = 0; j < poly.length; j += 1) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], root);
    }
    poly = next;
  }
  return poly;
}

function rsComputeRemainder(dataBytes, ecLen) {
  const gen = rsGeneratorPoly(ecLen);
  const rem = new Uint8Array(ecLen);
  for (let i = 0; i < dataBytes.length; i += 1) {
    const factor = dataBytes[i] ^ rem[0];
    rem.copyWithin(0, 1);
    rem[ecLen - 1] = 0;
    if (factor !== 0) {
      for (let j = 0; j < ecLen; j += 1) {
        rem[j] ^= gfMul(gen[j + 1], factor);
      }
    }
  }
  return rem;
}

function buildCodewords(utf8Bytes, version) {
  const [totalCw, ecPerBlock, numBlocks] = QR_VERSION_L_SPECS[version];
  const totalDataCw = totalCw - ecPerBlock * numBlocks;

  const bits = [];
  const pushBits = (val, len) => {
    for (let i = len - 1; i >= 0; i -= 1) {
      bits.push((val >>> i) & 1);
    }
  };

  // Byte mode indicator (0100) + 8-bit character count (for V1..9)
  pushBits(0b0100, 4);
  pushBits(utf8Bytes.length, 8);
  for (let i = 0; i < utf8Bytes.length; i += 1) {
    pushBits(utf8Bytes[i], 8);
  }

  // Terminator (up to 4 zero bits) + byte boundary padding
  const maxBits = totalDataCw * 8;
  const termLen = Math.min(4, maxBits - bits.length);
  pushBits(0, termLen);
  while (bits.length % 8 !== 0) bits.push(0);

  const dataCw = new Uint8Array(totalDataCw);
  const writtenBytes = bits.length / 8;
  for (let i = 0; i < writtenBytes; i += 1) {
    let b = 0;
    for (let k = 0; k < 8; k += 1) b = (b << 1) | bits[i * 8 + k];
    dataCw[i] = b;
  }
  const padBytes = [0xec, 0x11];
  for (let i = writtenBytes; i < totalDataCw; i += 1) {
    dataCw[i] = padBytes[(i - writtenBytes) % 2];
  }

  // Split into RS blocks & interleave
  const blockDataLen = Math.floor(totalDataCw / numBlocks);
  const dataBlocks = [];
  const ecBlocks = [];
  let offset = 0;
  for (let b = 0; b < numBlocks; b += 1) {
    const extra = b >= numBlocks - (totalDataCw % numBlocks) && totalDataCw % numBlocks !== 0 ? 1 : 0;
    const slice = dataCw.subarray(offset, offset + blockDataLen + extra);
    offset += slice.length;
    dataBlocks.push(slice);
    ecBlocks.push(rsComputeRemainder(slice, ecPerBlock));
  }

  const out = [];
  const maxBlockLen = Math.max(...dataBlocks.map((bl) => bl.length));
  for (let i = 0; i < maxBlockLen; i += 1) {
    for (let b = 0; b < numBlocks; b += 1) {
      if (i < dataBlocks[b].length) out.push(dataBlocks[b][i]);
    }
  }
  for (let i = 0; i < ecPerBlock; i += 1) {
    for (let b = 0; b < numBlocks; b += 1) {
      out.push(ecBlocks[b][i]);
    }
  }
  return out;
}

function maskCondition(mask, r, c) {
  switch (mask) {
    case 0: return (r + c) % 2 === 0;
    case 1: return r % 2 === 0;
    case 2: return c % 3 === 0;
    case 3: return (r + c) % 3 === 0;
    case 4: return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0;
    case 5: return ((r * c) % 2) + ((r * c) % 3) === 0;
    case 6: return (((r * c) % 2) + ((r * c) % 3)) % 2 === 0;
    case 7: return (((r + c) % 2) + ((r * c) % 3)) % 2 === 0;
    default: return false;
  }
}

function writeFormatAndVersion(modules, isFunc, size, version, mask) {
  const fmt = QR_FORMAT_BITS_L[mask];
  const setFn = (r, c, dark) => {
    modules[r][c] = Boolean(dark);
    isFunc[r][c] = true;
  };

  // Copy 1 around top-left finder: bit 14 at (8,0) .. bit 0 at (0,8)
  for (let i = 0; i <= 5; i += 1) setFn(8, i, (fmt >>> (14 - i)) & 1);
  setFn(8, 7, (fmt >>> 8) & 1);
  setFn(8, 8, (fmt >>> 7) & 1);
  setFn(7, 8, (fmt >>> 6) & 1);
  for (let i = 0; i <= 5; i += 1) setFn(5 - i, 8, (fmt >>> i) & 1);

  // Copy 2 along bottom-left & top-right: bit 14 at (size-1, 8) .. bit 8 at (size-7, 8); bit 7 at (8, size-8) .. bit 0 at (8, size-1)
  for (let i = 0; i < 7; i += 1) setFn(size - 1 - i, 8, (fmt >>> (14 - i)) & 1);
  for (let i = 0; i < 8; i += 1) setFn(8, size - 8 + i, (fmt >>> (7 - i)) & 1);
  setFn(size - 8, 8, 1); // Always-dark module

  if (version >= 7 && QR_VERSION_BITS[version]) {
    const vBits = QR_VERSION_BITS[version];
    for (let i = 0; i < 18; i += 1) {
      const bit = (vBits >>> i) & 1;
      const a = size - 11 + (i % 3);
      const b = Math.floor(i / 3);
      setFn(b, a, bit);
      setFn(a, b, bit);
    }
  }
}

function scorePenalty(modules, size) {
  let penalty = 0;
  // Adjacent runs in rows & cols
  for (let r = 0; r < size; r += 1) {
    let runColor = modules[r][0];
    let runLen = 1;
    for (let c = 1; c < size; c += 1) {
      if (modules[r][c] === runColor) {
        runLen += 1;
        if (runLen === 5) penalty += 3;
        else if (runLen > 5) penalty += 1;
      } else {
        runColor = modules[r][c];
        runLen = 1;
      }
    }
  }
  for (let c = 0; c < size; c += 1) {
    let runColor = modules[0][c];
    let runLen = 1;
    for (let r = 1; r < size; r += 1) {
      if (modules[r][c] === runColor) {
        runLen += 1;
        if (runLen === 5) penalty += 3;
        else if (runLen > 5) penalty += 1;
      } else {
        runColor = modules[r][c];
        runLen = 1;
      }
    }
  }
  // 2x2 blocks
  for (let r = 0; r < size - 1; r += 1) {
    for (let c = 0; c < size - 1; c += 1) {
      const v = modules[r][c];
      if (v === modules[r][c + 1] && v === modules[r + 1][c] && v === modules[r + 1][c + 1]) {
        penalty += 3;
      }
    }
  }
  return penalty;
}

export function encodeQrMatrix(text) {
  const bytes = new TextEncoder().encode(String(text || ''));
  let version = 0;
  for (let v = 1; v <= 8; v += 1) {
    const [totalCw, ecPerBlock, numBlocks] = QR_VERSION_L_SPECS[v];
    const maxPayload = totalCw - ecPerBlock * numBlocks - 2;
    if (bytes.length <= maxPayload) {
      version = v;
      break;
    }
  }
  if (!version) throw new Error('QR payload exceeds Version 8 capacity');

  const size = version * 4 + 17;
  const modules = Array.from({ length: size }, () => new Array(size).fill(false));
  const isFunc = Array.from({ length: size }, () => new Array(size).fill(false));

  const setFunc = (r, c, dark) => {
    if (r >= 0 && r < size && c >= 0 && c < size) {
      modules[r][c] = Boolean(dark);
      isFunc[r][c] = true;
    }
  };

  const drawFinder = (topR, leftC) => {
    for (let dr = -1; dr <= 7; dr += 1) {
      for (let dc = -1; dc <= 7; dc += 1) {
        const inOuter = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
        const onRing = dr === 0 || dr === 6 || dc === 0 || dc === 6;
        const inCore = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
        setFunc(topR + dr, leftC + dc, inOuter && (onRing || inCore));
      }
    }
  };

  drawFinder(0, 0);
  drawFinder(0, size - 7);
  drawFinder(size - 7, 0);

  // Timing patterns
  for (let i = 8; i < size - 8; i += 1) {
    setFunc(6, i, i % 2 === 0);
    setFunc(i, 6, i % 2 === 0);
  }

  // Alignment patterns
  const centers = QR_ALIGNMENT_CENTERS[version];
  for (let i = 0; i < centers.length; i += 1) {
    for (let j = 0; j < centers.length; j += 1) {
      if (
        (i === 0 && j === 0) ||
        (i === 0 && j === centers.length - 1) ||
        (i === centers.length - 1 && j === 0)
      ) {
        continue;
      }
      const cr = centers[i];
      const cc = centers[j];
      for (let dr = -2; dr <= 2; dr += 1) {
        for (let dc = -2; dc <= 2; dc += 1) {
          const dist = Math.max(Math.abs(dr), Math.abs(dc));
          setFunc(cr + dr, cc + dc, dist !== 1);
        }
      }
    }
  }

  // Reserve format & version areas before placing data bits
  writeFormatAndVersion(modules, isFunc, size, version, 0);

  const codewords = buildCodewords(bytes, version);
  let bitIdx = 0;
  const totalBits = codewords.length * 8;

  for (let right = size - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    const upward = ((right + 1) & 2) === 0;
    for (let vert = 0; vert < size; vert += 1) {
      const r = upward ? size - 1 - vert : vert;
      for (let j = 0; j < 2; j += 1) {
        const c = right - j;
        if (!isFunc[r][c]) {
          let dark = false;
          if (bitIdx < totalBits) {
            dark = ((codewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) === 1;
            bitIdx += 1;
          }
          modules[r][c] = dark;
        }
      }
    }
  }

  // Pick lowest-penalty mask among 0..7
  let bestMask = 0;
  let bestScore = Infinity;
  let bestGrid = null;

  for (let m = 0; m < 8; m += 1) {
    const copy = modules.map((row, r) =>
      row.map((val, c) => (!isFunc[r][c] && maskCondition(m, r, c) ? !val : val))
    );
    const fnDummy = isFunc.map((row) => row.slice());
    writeFormatAndVersion(copy, fnDummy, size, version, m);
    const sc = scorePenalty(copy, size);
    if (sc < bestScore) {
      bestScore = sc;
      bestMask = m;
      bestGrid = copy;
    }
  }

  return { size, modules: bestGrid, version, mask: bestMask };
}

export function renderQrCodeSvg(text, { quietZone = 4, pixelSize = 188 } = {}) {
  const { size, modules } = encodeQrMatrix(text);
  const total = size + quietZone * 2;
  const parts = [];
  for (let r = 0; r < size; r += 1) {
    for (let c = 0; c < size; c += 1) {
      if (modules[r][c]) {
        parts.push(`M${c + quietZone},${r + quietZone}h1v1h-1z`);
      }
    }
  }
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${total} ${total}" width="${pixelSize}" height="${pixelSize}" shape-rendering="crispEdges" role="img" aria-label="Friend Invite QR Code" style="border-radius:12px;background:#ffffff;display:block;margin:0 auto;"><rect width="${total}" height="${total}" fill="#ffffff"/><path d="${parts.join('')}" fill="#0b0f14"/></svg>`;
}
