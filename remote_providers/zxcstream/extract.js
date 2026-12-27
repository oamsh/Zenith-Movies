"use strict";

const DEFAULT_ZXC_BASE = "https://zxcstream.cc";
const DEFAULT_VIDSTUCK_BASE = "https://vidstuck.cc";
const DEFAULT_SUB_VDRK = "https://sub.vdrk.site/v2";
const DESKTOP_UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

const CRYPTO_PASSPHRASE =
  "7f4c9e2a81d63b05c4f7a9e8126d3b50e1a8c7f23d9465ab0c6e9f1d4a7b832c";
const VIDSTUCK_RESPONSE_KEY = "33f073c55f6d79123165c2153a4cd578";

// Rotated FIELD_MAP keys from zxcstream.cc / vidstuck.cc
const F_ID = "a8f31c9e72d64b0125233a3b1";
const F_GAY_TOKEN = "d5b92e71a4c331223096384c20";
const F_TS = "7c4e91b2d8f53603ae12218f306";
const F_SRV_TOKEN = "e2a76d4c91b384d3212c523b8406";
const F_TITLE = "9f3b72d1c6e532923e4123c6583f20";
const F_YEAR = "b6d28f41a947049262b31012";
const F_SEASON = "3e8a51d3cf4e5f722393c41210";
const F_EPISODE = "f1c74b9281f5a7293b640d12";
const F_IMDB = "6d2f9153a334d1f8223e3745c1210";
const F_PATH = "c8a35f7e23a3c6e73429223d531012";
const F_MEDIA_TYPE = "2e44503e19d234a332337b54812c610";
const F_DATE = "a4d821e9f246c8154e7223012";

const VIDSTUCK_TOKEN_PATH = "/backend/techies";
const VIDSTUCK_BODY_TOKEN_KEY = "terrorblade";

const ZXC_SERVERS = ["orion", "ursa", "atlas"];
const PREFERRED_DUB_PRIORITY = ["hi", "en", "ta", "te"];

const LANG_DISPLAY_NAMES = {
  hi: "Hindi",
  en: "English",
  ta: "Tamil",
  te: "Telugu",
  ml: "Malayalam",
  kn: "Kannada",
  pa: "Punjabi",
  bn: "Bengali",
  mr: "Marathi",
  es: "Spanish",
  fr: "French",
  de: "German",
  ja: "Japanese",
  ko: "Korean",
  zh: "Chinese",
  ar: "Arabic",
  ru: "Russian",
  pt: "Portuguese",
  it: "Italian",
  id: "Indonesian",
  th: "Thai",
  vi: "Vietnamese",
};

// Standard AES S-box & Rcon for CryptoJS-compatible OpenSSL AES-256-CBC encryption
const AES_SBOX = new Uint8Array([
  0x63,0x7c,0x77,0x7b,0xf2,0x6b,0x6f,0xc5,0x30,0x01,0x67,0x2b,0xfe,0xd7,0xab,0x76,
  0xca,0x82,0xc9,0x7d,0xfa,0x59,0x47,0xf0,0xad,0xd4,0xa2,0xaf,0x9c,0xa4,0x72,0xc0,
  0xb7,0xfd,0x93,0x26,0x36,0x3f,0xf7,0xcc,0x34,0xa5,0xe5,0xf1,0x71,0xd8,0x31,0x15,
  0x04,0xc7,0x23,0xc3,0x18,0x96,0x05,0x9a,0x07,0x12,0x80,0xe2,0xeb,0x27,0xb2,0x75,
  0x09,0x83,0x2c,0x1a,0x1b,0x6e,0x5a,0xa0,0x52,0x3b,0xd6,0xb3,0x29,0xe3,0x2f,0x84,
  0x53,0xd1,0x00,0xed,0x20,0xfc,0xb1,0x5b,0x6a,0xcb,0xbe,0x39,0x4a,0x4c,0x58,0xcf,
  0xd0,0xef,0xaa,0xfb,0x43,0x4d,0x33,0x85,0x45,0xf9,0x02,0x7f,0x50,0x3c,0x9f,0xa8,
  0x51,0xa3,0x40,0x8f,0x92,0x9d,0x38,0xf5,0xbc,0xb6,0xda,0x21,0x10,0xff,0xf3,0xd2,
  0xcd,0x0c,0x13,0xec,0x5f,0x97,0x44,0x17,0xc4,0xa7,0x7e,0x3d,0x64,0x5d,0x19,0x73,
  0x60,0x81,0x4f,0xdc,0x22,0x2a,0x90,0x88,0x46,0xee,0xb8,0x14,0xde,0x5e,0x0b,0xdb,
  0xe0,0x32,0x3a,0x0a,0x49,0x06,0x24,0x5c,0xc2,0xd3,0xac,0x62,0x91,0x95,0xe4,0x79,
  0xe7,0xc8,0x37,0x6d,0x8d,0xd5,0x4e,0xa9,0x6c,0x56,0xf4,0xea,0x65,0x7a,0xae,0x08,
  0xba,0x78,0x25,0x2e,0x1c,0xa6,0xb4,0xc6,0xe8,0xdd,0x74,0x1f,0x4b,0xbd,0x8b,0x8a,
  0x70,0x3e,0xb5,0x66,0x48,0x03,0xf6,0x0e,0x61,0x35,0x57,0xb9,0x86,0xc1,0x1d,0x9e,
  0xe1,0xf8,0x98,0x11,0x69,0xd9,0x8e,0x94,0x9b,0x1e,0x87,0xe9,0xce,0x55,0x28,0xdf,
  0x8c,0xa1,0x89,0x0d,0xbf,0xe6,0x42,0x68,0x41,0x99,0x2d,0x0f,0xb0,0x54,0xbb,0x16,
]);

const AES_RCON = [0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1b, 0x36];

function xtime(a) {
  return ((a << 1) ^ ((a & 0x80) ? 0x1b : 0)) & 0xff;
}

function aes256ExpandKey(keyBytes) {
  const rk = new Uint8Array(240);
  rk.set(keyBytes);
  let bytesGenerated = 32;
  let rconIter = 1;
  const temp = new Uint8Array(4);
  while (bytesGenerated < 240) {
    temp[0] = rk[bytesGenerated - 4];
    temp[1] = rk[bytesGenerated - 3];
    temp[2] = rk[bytesGenerated - 2];
    temp[3] = rk[bytesGenerated - 1];
    if (bytesGenerated % 32 === 0) {
      const t = temp[0];
      temp[0] = AES_SBOX[temp[1]] ^ AES_RCON[rconIter++];
      temp[1] = AES_SBOX[temp[2]];
      temp[2] = AES_SBOX[temp[3]];
      temp[3] = AES_SBOX[t];
    } else if (bytesGenerated % 32 === 16) {
      temp[0] = AES_SBOX[temp[0]];
      temp[1] = AES_SBOX[temp[1]];
      temp[2] = AES_SBOX[temp[2]];
      temp[3] = AES_SBOX[temp[3]];
    }
    for (let i = 0; i < 4; i++) {
      rk[bytesGenerated + i] = rk[bytesGenerated - 32 + i] ^ temp[i];
    }
    bytesGenerated += 4;
  }
  return rk;
}

function aesEncryptBlock(block, rk) {
  const s = new Uint8Array(block);
  for (let i = 0; i < 16; i++) s[i] ^= rk[i];
  for (let round = 1; round <= 14; round++) {
    for (let i = 0; i < 16; i++) s[i] = AES_SBOX[s[i]];
    // ShiftRows (column-major layout)
    let t = s[1]; s[1] = s[5]; s[5] = s[9]; s[9] = s[13]; s[13] = t;
    t = s[2]; s[2] = s[10]; s[10] = t; t = s[6]; s[6] = s[14]; s[14] = t;
    t = s[15]; s[15] = s[11]; s[11] = s[7]; s[7] = s[3]; s[3] = t;
    if (round < 14) {
      for (let c = 0; c < 4; c++) {
        const idx = c * 4;
        const a0 = s[idx], a1 = s[idx + 1], a2 = s[idx + 2], a3 = s[idx + 3];
        const xorAll = a0 ^ a1 ^ a2 ^ a3;
        s[idx] = a0 ^ xorAll ^ xtime(a0 ^ a1);
        s[idx + 1] = a1 ^ xorAll ^ xtime(a1 ^ a2);
        s[idx + 2] = a2 ^ xorAll ^ xtime(a2 ^ a3);
        s[idx + 3] = a3 ^ xorAll ^ xtime(a3 ^ a0);
      }
    }
    const off = round * 16;
    for (let i = 0; i < 16; i++) s[i] ^= rk[off + i];
  }
  return s;
}

function aes256CbcEncryptPkcs7(plainBytes, keyBytes, ivBytes) {
  const rk = aes256ExpandKey(keyBytes);
  const padLen = 16 - (plainBytes.length % 16);
  const padded = new Uint8Array(plainBytes.length + padLen);
  padded.set(plainBytes);
  padded.fill(padLen, plainBytes.length);

  const out = new Uint8Array(padded.length);
  let prev = ivBytes;
  for (let off = 0; off < padded.length; off += 16) {
    const block = new Uint8Array(16);
    for (let i = 0; i < 16; i++) block[i] = padded[off + i] ^ prev[i];
    const enc = aesEncryptBlock(block, rk);
    out.set(enc, off);
    prev = enc;
  }
  return out;
}

function utf8ToBytes(str) {
  if (typeof TextEncoder !== "undefined") return new TextEncoder().encode(String(str));
  const raw = unescape(encodeURIComponent(String(str)));
  const arr = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) arr[i] = raw.charCodeAt(i);
  return arr;
}

function bytesToHex(bytes) {
  let hex = "";
  for (let i = 0; i < bytes.length; i++) {
    hex += (bytes[i] & 0xff).toString(16).padStart(2, "0");
  }
  return hex;
}

function hexToBytes(hex) {
  const clean = String(hex || "").trim();
  const out = new Uint8Array(Math.floor(clean.length / 2));
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16) & 0xff;
  }
  return out;
}

const B64_ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

function encodeBase64(bytes) {
  let out = "";
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i];
    const has1 = i + 1 < bytes.length;
    const has2 = i + 2 < bytes.length;
    const b1 = has1 ? bytes[i + 1] : 0;
    const b2 = has2 ? bytes[i + 2] : 0;
    const triple = (b0 << 16) | (b1 << 8) | b2;
    out += B64_ALPHA[(triple >> 18) & 0x3f];
    out += B64_ALPHA[(triple >> 12) & 0x3f];
    out += has1 ? B64_ALPHA[(triple >> 6) & 0x3f] : "=";
    out += has2 ? B64_ALPHA[triple & 0x3f] : "=";
  }
  return out;
}

function decodeBase64(b64) {
  const clean = String(b64 || "")
    .trim()
    .replace(/-/g, "+")
    .replace(/_/g, "/")
    .replace(/=/g, "");
  const out = [];
  let acc = 0;
  let bits = 0;
  for (let i = 0; i < clean.length; i++) {
    const idx = B64_ALPHA.indexOf(clean[i]);
    if (idx < 0) continue;
    acc = (acc << 6) | idx;
    bits += 6;
    if (bits >= 8) {
      bits -= 8;
      out.push((acc >> bits) & 0xff);
    }
  }
  return new Uint8Array(out);
}

async function evpBytesToKey(hostCrypto, passwordBytes, saltBytes) {
  const collected = new Uint8Array(48);
  let offset = 0;
  let prev = new Uint8Array(0);
  while (offset < collected.length) {
    const combined = new Uint8Array(prev.length + passwordBytes.length + saltBytes.length);
    combined.set(prev, 0);
    combined.set(passwordBytes, prev.length);
    combined.set(saltBytes, prev.length + passwordBytes.length);
    const digestHex = await hostCrypto.md5({
      data: bytesToHex(combined),
      inputEncoding: "hex",
      outputEncoding: "hex",
    });
    prev = hexToBytes(digestHex);
    const copyLen = Math.min(prev.length, collected.length - offset);
    collected.set(prev.subarray(0, copyLen), offset);
    offset += copyLen;
  }
  return {
    key: collected.subarray(0, 32),
    iv: collected.subarray(32, 48),
  };
}

function randomSaltBytes() {
  const salt = new Uint8Array(8);
  if (typeof crypto !== "undefined" && typeof crypto.getRandomValues === "function") {
    crypto.getRandomValues(salt);
    return salt;
  }
  for (let i = 0; i < 8; i++) {
    salt[i] = Math.floor(Math.random() * 256) & 0xff;
  }
  return salt;
}

async function cryptoJsEncrypt(hostCrypto, plaintext, passphrase) {
  const salt = randomSaltBytes();
  const { key, iv } = await evpBytesToKey(hostCrypto, utf8ToBytes(passphrase), salt);
  const encrypted = aes256CbcEncryptPkcs7(utf8ToBytes(plaintext), key, iv);
  const magic = utf8ToBytes("Salted__");
  const out = new Uint8Array(8 + salt.length + encrypted.length);
  out.set(magic, 0);
  out.set(salt, 8);
  out.set(encrypted, 16);
  return encodeBase64(out);
}

async function cryptoJsDecrypt(hostCrypto, ciphertext, passphrase) {
  const trimmed = String(ciphertext || "").trim();
  if (!trimmed) return null;
  if (/^https?:\/\//i.test(trimmed) || trimmed.startsWith("/")) return trimmed;
  try {
    if (trimmed.startsWith("v3_")) {
      const raw = decodeBase64(trimmed.slice(3));
      if (raw.length <= 16) return null;
      return await hostCrypto.aesCbcDecrypt({
        ciphertext: encodeBase64(raw.subarray(16)),
        ciphertextEncoding: "base64",
        key: passphrase,
        keyEncoding: "utf8",
        iv: encodeBase64(raw.subarray(0, 16)),
        ivEncoding: "base64",
        outputEncoding: "utf8",
      });
    }
    const raw = decodeBase64(trimmed);
    if (raw.length <= 16) return null;
    const header = String.fromCharCode(...raw.subarray(0, 8));
    if (header !== "Salted__") return null;
    const salt = raw.subarray(8, 16);
    const ct = raw.subarray(16);
    const { key, iv } = await evpBytesToKey(hostCrypto, utf8ToBytes(passphrase), salt);
    return await hostCrypto.aesCbcDecrypt({
      ciphertext: encodeBase64(ct),
      ciphertextEncoding: "base64",
      key: encodeBase64(key),
      keyEncoding: "base64",
      iv: encodeBase64(iv),
      ivEncoding: "base64",
      outputEncoding: "utf8",
    });
  } catch {
    return null;
  }
}

function normalizeLangCode(raw) {
  const s = String(raw || "").trim().toLowerCase();
  if (!s) return "en";
  if (s === "hi" || s.includes("hindi")) return "hi";
  if (s === "en" || s.includes("english") || s.includes("original")) return "en";
  if (s === "ta" || s.includes("tamil")) return "ta";
  if (s === "te" || s.includes("telugu")) return "te";
  if (s === "ml" || s.includes("malayalam")) return "ml";
  if (s === "kn" || s.includes("kannada")) return "kn";
  if (s === "pa" || s.includes("punjabi")) return "pa";
  if (s === "bn" || s.includes("bengali")) return "bn";
  const two = s.split(/[-_]/)[0];
  return two.slice(0, 2) || "en";
}

function getLangDisplay(code) {
  return LANG_DISPLAY_NAMES[code] || code.toUpperCase();
}

function normalizeQualityLabel(raw) {
  const s = String(raw || "").trim().toLowerCase();
  if (!s) return "Auto";
  if (s.includes("2160") || s.includes("4k") || s.includes("uhd")) return "4K";
  if (s.includes("1440") || s.includes("2k")) return "1440p";
  if (s.includes("1080") || s === "fhd") return "1080p";
  if (s.includes("720") || s === "hd") return "720p";
  if (s.includes("480") || s === "sd") return "480p";
  if (s.includes("360")) return "360p";
  return "Auto";
}

function qualityRank(badge) {
  switch (badge) {
    case "4K":
      return 6;
    case "1440p":
      return 5;
    case "1080p":
      return 4;
    case "720p":
      return 3;
    case "480p":
      return 2;
    case "360p":
      return 1;
    default:
      return 0;
  }
}

function resolveRelativeUri(uri, baseUrl) {
  const s = String(uri || "").trim();
  if (!s) return "";
  if (/^https?:\/\//i.test(s)) return s;
  if (s.startsWith("//")) return `https:${s}`;
  try {
    return new URL(s, baseUrl).toString();
  } catch {
    return s;
  }
}

function parseCaptionsArray(arr) {
  if (!Array.isArray(arr)) return [];
  const out = [];
  for (const item of arr) {
    if (!item || typeof item !== "object") continue;
    const url = String(item.url || item.file || "").trim();
    if (!/^https?:\/\//i.test(url)) continue;
    const langRaw = String(item.lang || item.language || item.display || "").trim();
    const label = String(item.display || item.label || item.language || langRaw || "Subtitle").trim();
    out.push({
      url,
      language: normalizeLangCode(langRaw || label),
      label,
      source: "SERVER",
    });
  }
  return out;
}

function mergeSubs(...lists) {
  const seen = new Set();
  const out = [];
  for (const list of lists) {
    if (!Array.isArray(list)) continue;
    for (const item of list) {
      if (!item || !item.url || seen.has(item.url)) continue;
      seen.add(item.url);
      out.push(item);
      if (out.length >= 80) return out;
    }
  }
  return out;
}

function buildMediaHeaders(streamUrl, fallbackOrigin) {
  const lower = String(streamUrl || "").toLowerCase();
  if (lower.includes("hakunaymatata.com")) {
    return {}; // Referer triggers 429 on this CDN
  }
  if (lower.includes("vidstuck.cc")) {
    return {
      Referer: `${DEFAULT_VIDSTUCK_BASE}/`,
      Origin: DEFAULT_VIDSTUCK_BASE,
    };
  }
  const cleanOrigin = String(fallbackOrigin || DEFAULT_ZXC_BASE).replace(/\/+$/, "");
  return {
    Referer: `${cleanOrigin}/`,
    Origin: cleanOrigin,
  };
}

async function fetchWithTimeout(url, options, timeoutMs) {
  if (!timeoutMs || timeoutMs <= 0) {
    return await fetch(url, options);
  }
  let timer = null;
  try {
    return await Promise.race([
      fetch(url, options),
      new Promise((_, reject) => {
        timer = setTimeout(() => reject(new Error(`Timeout after ${timeoutMs}ms`)), timeoutMs);
      }),
    ]);
  } finally {
    if (timer) clearTimeout(timer);
  }
}

async function parseSourcesEnvelope(
  hostCrypto,
  rawJson,
  serverKey,
  backendHost,
  decryptKey,
  forcedAudioCode,
  forcedAudioLabel
) {
  let root;
  try {
    root = typeof rawJson === "string" ? JSON.parse(rawJson) : rawJson;
  } catch {
    return { links: [], dubs: [], subtitles: [] };
  }
  if (!root || typeof root !== "object") return { links: [], dubs: [], subtitles: [] };

  const dubs = [];
  let defaultAudioCode = forcedAudioCode || "en";
  let defaultAudioLabel = forcedAudioLabel || "Original Audio";
  if (Array.isArray(root.dubs)) {
    for (const el of root.dubs) {
      if (!el || typeof el !== "object") continue;
      if (Number(el.type || 0) !== 0) continue;
      const code = String(el.lanCode || el.lang || "").trim();
      const name = String(el.lanName || el.name || "").trim();
      const original = el.original === true;
      if (!code) continue;
      const normCode = normalizeLangCode(code);
      dubs.push({ code, name: name || normCode, isOriginal: original });
      if (original && !forcedAudioCode) {
        defaultAudioCode = normCode;
        defaultAudioLabel = getLangDisplay(normCode);
      }
    }
  }

  const inlineSubs = parseCaptionsArray(root.subtitles || root.captions);
  const links = [];
  if (Array.isArray(root.links)) {
    for (const el of root.links) {
      if (!el || typeof el !== "object") continue;
      const encLink = String(el.link || el.url || "").trim();
      if (!encLink) continue;
      const decrypted = await cryptoJsDecrypt(hostCrypto, encLink, decryptKey);
      if (!decrypted) continue;
      const absUrl = resolveRelativeUri(decrypted, backendHost);
      if (!/^https?:\/\//i.test(absUrl)) continue;
      const rawType = String(el.type || "mp4").trim().toLowerCase();
      const resNum = Number(el.resolution || 0) || 0;
      const qualityBadge =
        resNum >= 2000
          ? "4K"
          : resNum > 0
            ? normalizeQualityLabel(String(resNum))
            : normalizeQualityLabel(el.quality);
      links.push({
        url: absUrl,
        mediaType: rawType,
        qualityBadge,
        serverKey,
        backendHost,
        audioCode: normalizeLangCode(defaultAudioCode),
        audioLabel: defaultAudioLabel,
      });
    }
  }
  return { links, dubs, subtitles: mergeSubs(inlineSubs) };
}

async function queryZxcServer(
  hostCrypto,
  zxcBase,
  srv,
  tmdbId,
  mediaType,
  season,
  episode,
  title,
  year,
  date,
  imdbId,
  dubCode,
  dubLabel
) {
  const hdrs = {
    Accept: "application/json",
    "User-Agent": DESKTOP_UA,
    Referer: `${zxcBase}/player/${mediaType}/${tmdbId}`,
    Origin: zxcBase,
  };
  const fTokenObj = {
    id: String(tmdbId),
    media_type: mediaType,
    path: srv,
  };
  if (mediaType === "tv") {
    fTokenObj.season = Math.max(1, season);
    fTokenObj.episode = Math.max(1, episode);
  }
  const gayBody = {
    [F_ID]: String(tmdbId),
    [F_MEDIA_TYPE]: mediaType,
    [F_PATH]: srv,
    [F_GAY_TOKEN]: await cryptoJsEncrypt(hostCrypto, JSON.stringify(fTokenObj), CRYPTO_PASSPHRASE),
  };
  if (mediaType === "tv") {
    gayBody[F_SEASON] = Math.max(1, season);
    gayBody[F_EPISODE] = Math.max(1, episode);
  }

  let r1Json;
  try {
    const r1 = await fetchWithTimeout(
      `${zxcBase}/backend_/gay`,
      {
        method: "POST",
        headers: { ...hdrs, "Content-Type": "application/json; charset=utf-8" },
        body: JSON.stringify(gayBody),
      },
      3800
    );
    if (!r1.ok) return null;
    r1Json = await r1.json();
  } catch {
    return null;
  }

  const ts = r1Json && r1Json.ts != null ? String(r1Json.ts).trim() : "";
  const token = r1Json && r1Json.token ? String(r1Json.token).trim() : "";
  if (!ts || !token) return null;

  const qs =
    `${F_ID}=${encodeURIComponent(String(tmdbId))}` +
    `&${F_PATH}=${encodeURIComponent(srv)}` +
    `&${F_MEDIA_TYPE}=${encodeURIComponent(mediaType)}` +
    `&${F_TS}=${encodeURIComponent(ts)}` +
    `&${F_SRV_TOKEN}=${encodeURIComponent(token)}` +
    `&${F_TITLE}=${encodeURIComponent(title)}` +
    `&${F_YEAR}=${encodeURIComponent(year)}` +
    `&${F_DATE}=${encodeURIComponent(date)}` +
    (imdbId ? `&${F_IMDB}=${encodeURIComponent(imdbId)}` : "") +
    (mediaType === "tv"
      ? `&${F_SEASON}=${Math.max(1, season)}&${F_EPISODE}=${Math.max(1, episode)}`
      : "") +
    (dubCode ? `&dubCode=${encodeURIComponent(dubCode)}&dubType=0` : "");

  try {
    const r2 = await fetchWithTimeout(
      `${zxcBase}/backend_/sources/${srv}?${qs}`,
      { method: "GET", headers: hdrs },
      4500
    );
    if (!r2.ok) return null;
    const rawText = await r2.text();
    if (!rawText) return null;
    return await parseSourcesEnvelope(
      hostCrypto,
      rawText,
      srv,
      zxcBase,
      CRYPTO_PASSPHRASE,
      dubCode,
      dubLabel
    );
  } catch {
    return null;
  }
}

async function fetchSubtitles(hostCrypto, vidBase, tmdbId, mediaType, isTv, season, episode, title, year, date) {
  const hdrs = {
    Accept: "application/json",
    "User-Agent": DESKTOP_UA,
    Referer: `${vidBase}/embed/${mediaType}/${tmdbId}`,
    Origin: vidBase,
  };
  try {
    const fTokenObj = {
      id: String(tmdbId),
      media_type: mediaType,
      path: "subtitle",
    };
    if (isTv) {
      fTokenObj.season = Math.max(1, season);
      fTokenObj.episode = Math.max(1, episode);
    }
    const body = {
      [F_ID]: String(tmdbId),
      [F_MEDIA_TYPE]: mediaType,
      [F_PATH]: "subtitle",
      [VIDSTUCK_BODY_TOKEN_KEY]: await cryptoJsEncrypt(
        hostCrypto,
        JSON.stringify(fTokenObj),
        CRYPTO_PASSPHRASE
      ),
    };
    if (isTv) {
      body[F_SEASON] = Math.max(1, season);
      body[F_EPISODE] = Math.max(1, episode);
    }
    const r1 = await fetchWithTimeout(
      `${vidBase}${VIDSTUCK_TOKEN_PATH}`,
      {
        method: "POST",
        headers: { ...hdrs, "Content-Type": "application/json; charset=utf-8" },
        body: JSON.stringify(body),
      },
      4000
    );
    if (r1.ok) {
      const gJson = await r1.json();
      const ts = gJson && gJson.ts != null ? String(gJson.ts).trim() : "";
      const token = gJson && gJson.token ? String(gJson.token).trim() : "";
      if (ts && token) {
        const qs =
          `${F_ID}=${encodeURIComponent(String(tmdbId))}` +
          `&${F_MEDIA_TYPE}=${encodeURIComponent(mediaType)}` +
          `&${F_PATH}=subtitle` +
          `&${F_TS}=${encodeURIComponent(ts)}` +
          `&${F_SRV_TOKEN}=${encodeURIComponent(token)}` +
          `&${F_TITLE}=${encodeURIComponent(title)}` +
          `&${F_YEAR}=${encodeURIComponent(year)}` +
          `&${F_DATE}=${encodeURIComponent(date)}` +
          (isTv ? `&${F_SEASON}=${Math.max(1, season)}&${F_EPISODE}=${Math.max(1, episode)}` : "");
        const r2 = await fetchWithTimeout(
          `${vidBase}/backend/subtitle?${qs}`,
          { method: "GET", headers: hdrs },
          4000
        );
        if (r2.ok) {
          const obj = await r2.json();
          const subs = mergeSubs(parseCaptionsArray(obj && (obj.captions || obj.subtitles)));
          if (subs.length > 0) return subs;
        }
      }
    }
  } catch {
    // fallback to vdrk below
  }

  try {
    const vdrkUrl = isTv
      ? `${DEFAULT_SUB_VDRK}/tv/${tmdbId}/${Math.max(1, season)}/${Math.max(1, episode)}`
      : `${DEFAULT_SUB_VDRK}/movie/${tmdbId}`;
    const r = await fetchWithTimeout(vdrkUrl, { method: "GET" }, 2500);
    if (!r.ok) return [];
    const arr = await r.json();
    if (!Array.isArray(arr)) return [];
    return mergeSubs(
      arr.map((it) => ({
        url: it && (it.file || it.url),
        language: normalizeLangCode(it && (it.label || it.lang || it.language)),
        label: String((it && (it.label || it.lang)) || "Subtitle").trim(),
        source: "SERVER",
      }))
    );
  } catch {
    return [];
  }
}

function parseHlsMaster(text, masterUrl) {
  if (!text || !text.includes("#EXTM3U") || /^\s*(?:<!doctype|<html\b)/i.test(text)) {
    return null;
  }
  const hasSeparateAudio = /#EXT-X-MEDIA:[^\r\n]*TYPE=AUDIO/i.test(text);
  const variants = [];
  const lines = text.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (line.startsWith("#EXT-X-STREAM-INF:")) {
      let uriLine = "";
      for (let j = i + 1; j < lines.length; j++) {
        const candidate = lines[j].trim();
        if (candidate && !candidate.startsWith("#")) {
          uriLine = candidate;
          break;
        }
      }
      if (!uriLine) continue;
      const resMatch = /RESOLUTION=\d{3,4}x(\d{3,4})/i.exec(line);
      const height = resMatch ? Number(resMatch[1]) : 0;
      const qualityLabel =
        height >= 2000
          ? "4K"
          : height >= 1000
            ? "1080p"
            : height >= 700
              ? "720p"
              : height >= 450
                ? "480p"
                : height > 0
                  ? "360p"
                  : "Auto";
      variants.push({
        playlistUrl: resolveRelativeUri(uriLine, masterUrl),
        qualityLabel,
      });
    }
  }
  return {
    isMaster: variants.length > 0,
    hasSeparateAudio,
    variants,
  };
}

async function probeProgressivePlayable(url, mediaHeaders) {
  try {
    const resp = await fetchWithTimeout(
      url,
      {
        method: "GET",
        headers: {
          "User-Agent": DESKTOP_UA,
          ...mediaHeaders,
          Range: "bytes=0-0",
        },
      },
      4500
    );
    if (!resp.ok && resp.status !== 206) return false;
    const ct = String(resp.headers.get("content-type") || "").toLowerCase();
    if (ct.includes("text/html")) return false;
    return true;
  } catch {
    return false;
  }
}

async function verifyAndBuildStreams(raw, title, zxcBase, subs) {
  const mediaHeaders = buildMediaHeaders(raw.url, zxcBase);
  const srvDisplay = raw.serverKey.charAt(0).toUpperCase() + raw.serverKey.slice(1);
  const serverName =
    raw.audioLabel !== "Original Audio" && raw.audioLabel !== "English"
      ? `ZxcStream ${srvDisplay} (${raw.audioLabel})`
      : `ZxcStream ${srvDisplay}`;

  const isDash = raw.mediaType === "dash" || /\.mpd\b/i.test(raw.url);
  if (isDash) {
    const ok = await probeProgressivePlayable(raw.url, mediaHeaders);
    if (!ok) return [];
    return [
      {
        url: raw.url,
        headers: mediaHeaders,
        mediaType: "DASH",
        mimeType: "application/dash+xml",
        title,
        subtitles: subs,
        serverName,
        qualityBadge: raw.qualityBadge,
        audioInfo: raw.audioLabel,
        audioLanguages: [raw.audioCode],
        isMultiAudio: false,
        isDirectFile: false,
        stripDefaultReferer: true,
      },
    ];
  }

  const isHls =
    raw.mediaType === "hls" || /\.m3u8\b/i.test(raw.url) || raw.url.includes("/edge?");
  if (isHls) {
    try {
      const resp = await fetchWithTimeout(
        raw.url,
        { method: "GET", headers: { "User-Agent": DESKTOP_UA, ...mediaHeaders } },
        5000
      );
      if (!resp.ok) return [];
      const body = await resp.text();
      const parsed = parseHlsMaster(body, raw.url);
      if (!parsed) return [];
      if (parsed.isMaster && !parsed.hasSeparateAudio && parsed.variants.length > 1) {
        const seenQ = new Set();
        return parsed.variants
          .filter((v) => seenQ.add(v.qualityLabel))
          .map((v) => ({
            url: v.playlistUrl,
            headers: mediaHeaders,
            mediaType: "HLS",
            mimeType: "application/vnd.apple.mpegurl",
            title,
            subtitles: subs,
            serverName,
            qualityBadge: v.qualityLabel,
            audioInfo: raw.audioLabel,
            audioLanguages: [raw.audioCode],
            isMultiAudio: false,
            isDirectFile: false,
            stripDefaultReferer: true,
          }));
      }
      const bestQ =
        (parsed.variants[0] &&
          parsed.variants[0].qualityLabel !== "Auto" &&
          parsed.variants[0].qualityLabel) ||
        raw.qualityBadge;
      return [
        {
          url: raw.url,
          headers: mediaHeaders,
          mediaType: "HLS",
          mimeType: "application/vnd.apple.mpegurl",
          title,
          subtitles: subs,
          serverName,
          qualityBadge: bestQ,
          audioInfo: raw.audioLabel,
          audioLanguages: [raw.audioCode],
          isMultiAudio: false,
          isDirectFile: false,
          stripDefaultReferer: true,
        },
      ];
    } catch {
      return [];
    }
  }

  const ok = await probeProgressivePlayable(raw.url, mediaHeaders);
  if (!ok) return [];
  return [
    {
      url: raw.url,
      headers: mediaHeaders,
      mediaType: "PROGRESSIVE",
      mimeType: "video/mp4",
      title,
      subtitles: subs,
      serverName,
      qualityBadge: raw.qualityBadge,
      audioInfo: raw.audioLabel,
      audioLanguages: [raw.audioCode],
      isMultiAudio: false,
      isDirectFile: true,
      stripDefaultReferer: true,
    },
  ];
}

exports.extractStreams = async function extractStreams(args) {
  const tmdbId = Number(args && args.tmdbId) || 0;
  if (tmdbId <= 0) return [];
  const hostCrypto = args && args.providerContext && args.providerContext.hostCrypto;
  if (!hostCrypto) throw new Error("hostCrypto unavailable in sandbox context");

  const zxcBase = String((args && args.baseUrl) || DEFAULT_ZXC_BASE).replace(/\/+$/, "") || DEFAULT_ZXC_BASE;
  const vidBase = DEFAULT_VIDSTUCK_BASE;
  const isTv = Boolean(args && args.isTv);
  const mediaType = isTv ? "tv" : "movie";
  const season = Number(args && args.season) || 1;
  const episode = Number(args && args.episode) || 1;
  const rawYear = String((args && args.year) || "").trim();
  const cleanYear = rawYear.length === 4 ? rawYear : "2024";
  const releaseDate = `${cleanYear}-01-01`;
  const cleanTitle = String((args && args.title) || "Movie").trim() || "Movie";
  const imdbId = String((args && args.imdbId) || "").trim();

  const subsPromise = fetchSubtitles(
    hostCrypto,
    vidBase,
    tmdbId,
    mediaType,
    isTv,
    season,
    episode,
    cleanTitle,
    cleanYear,
    releaseDate
  );

  const primaries = (
    await Promise.all(
      ZXC_SERVERS.map((srv) =>
        queryZxcServer(
          hostCrypto,
          zxcBase,
          srv,
          tmdbId,
          mediaType,
          season,
          episode,
          cleanTitle,
          cleanYear,
          releaseDate,
          imdbId,
          null,
          null
        )
      )
    )
  ).filter(Boolean);

  const dubTargets = new Map();
  for (const env of primaries) {
    const srvName = env.links[0] && env.links[0].serverKey;
    if (!srvName) continue;
    for (const dub of env.dubs) {
      if (dub.isOriginal) continue;
      const normCode = normalizeLangCode(dub.code);
      if (PREFERRED_DUB_PRIORITY.includes(normCode) && !dubTargets.has(normCode)) {
        dubTargets.set(normCode, { srvName, dub });
      }
    }
  }

  const orderedDubs = PREFERRED_DUB_PRIORITY.map((code) => dubTargets.get(code))
    .filter(Boolean)
    .slice(0, 2);

  const extraDubs = (
    await Promise.all(
      orderedDubs.map(({ srvName, dub }) => {
        const norm = normalizeLangCode(dub.code);
        return queryZxcServer(
          hostCrypto,
          zxcBase,
          srvName,
          tmdbId,
          mediaType,
          season,
          episode,
          cleanTitle,
          cleanYear,
          releaseDate,
          imdbId,
          dub.code,
          getLangDisplay(norm)
        );
      })
    )
  ).filter(Boolean);

  const allEnvelopes = [...primaries, ...extraDubs];
  const fallbackSubs = await Promise.race([
    subsPromise,
    new Promise((resolve) => setTimeout(() => resolve([]), 1500)),
  ]);
  const combinedSubs = mergeSubs(
    ...allEnvelopes.map((e) => e.subtitles),
    fallbackSubs
  );

  const seenRaw = new Set();
  const rawLinks = [];
  for (const env of allEnvelopes) {
    for (const link of env.links) {
      const canonical = link.url.split("?")[0];
      const isSignedFile = /\.(?:mp4|mkv)$/i.test(canonical);
      const key = isSignedFile ? `${canonical}|${link.audioCode}|${link.qualityBadge}` : link.url;
      if (!seenRaw.has(key)) {
        seenRaw.add(key);
        rawLinks.push(link);
      }
    }
  }
  if (rawLinks.length === 0) return [];

  const verifiedGroups = await Promise.all(
    rawLinks.map((link) => verifyAndBuildStreams(link, cleanTitle, zxcBase, combinedSubs))
  );
  const flat = verifiedGroups.flat();
  const seenUrls = new Set();
  const deduped = [];
  for (const item of flat) {
    if (item && item.url && !seenUrls.has(item.url)) {
      seenUrls.add(item.url);
      deduped.push(item);
    }
  }

  deduped.sort((a, b) => {
    const hiDiff = Number(b.audioLanguages.includes("hi")) - Number(a.audioLanguages.includes("hi"));
    if (hiDiff !== 0) return hiDiff;
    const qDiff = qualityRank(b.qualityBadge) - qualityRank(a.qualityBadge);
    if (qDiff !== 0) return qDiff;
    return Number(Boolean(b.isDirectFile)) - Number(Boolean(a.isDirectFile));
  });

  return deduped;
};
