"use strict";

const DEFAULT_API_BASE = "https://h5-api.aoneroom.com/wefeed-h5api-bff";
const DEFAULT_HOST = "mzfi.me";
const DESKTOP_UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

const STOPWORDS = new Set(["the", "and", "of", "in", "on", "at", "to", "for", "an"]);
const DUB_HINT_REGEX =
  /hindi|dub|tamil|telugu|malayalam|kannada|bengali|marathi|punjabi|multi|dual|latino|spanish|french|arabic|russian/i;
const URL_RESOLUTION_REGEX = /\/(?:low\/)?(2160|1080|720|480|360)p(?:\/|$|[?#])/i;
const HEADER_TOKEN_REGEX = /^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$/;
const PLAY_V2_RETRY_REASONS = new Set([
  "KEY_MISSING",
  "KEY_EXPIRED_OR_NOT_FOUND",
  "IP_MISMATCH",
]);

function findHeaders(rawHeaders, headerName) {
  const target = headerName.toLowerCase();
  const out = [];
  if (!Array.isArray(rawHeaders)) return out;
  for (const pair of rawHeaders) {
    if (Array.isArray(pair) && pair.length >= 2 && String(pair[0]).toLowerCase() === target) {
      out.push(String(pair[1]));
    }
  }
  return out;
}

function parseTokenFromResponse(rawHeaders) {
  const xUsers = findHeaders(rawHeaders, "x-user");
  for (const raw of xUsers) {
    try {
      const obj = JSON.parse(raw);
      if (obj && obj.token) return String(obj.token).trim();
    } catch {
      // ignore
    }
  }
  const setCookies = findHeaders(rawHeaders, "set-cookie");
  for (const sc of setCookies) {
    const parts = sc.split(";").map((p) => p.trim());
    for (const part of parts) {
      if (part.toLowerCase().startsWith("token=")) {
        const val = part.slice(6).trim();
        if (val) return val;
      }
    }
  }
  return "";
}

function parseResolutionInt(val) {
  if (val == null) return 0;
  if (typeof val === "number" && Number.isFinite(val)) return Math.trunc(val);
  const raw = String(val).trim();
  if (!raw) return 0;
  if (/^(4k|uhd)$/i.test(raw)) return 2160;
  const m = /\d{3,4}/.exec(raw);
  return m ? Number(m[0]) || 0 : 0;
}

function isAdOrTrapClip(url, durationSec, sizeBytes, expectedDurationSec = 0) {
  const lower = String(url || "").toLowerCase();
  if (lower.includes("/preview/") || lower.includes("/other/")) return true;
  const dur = Number(durationSec || 0);
  const exp = Number(expectedDurationSec || 0);
  if (dur >= 1 && dur <= 180 && (exp <= 0 || exp > 300)) return true;
  const size = Number(sizeBytes || 0);
  if (size >= 1 && size < 5000000) return true;
  return false;
}

function isPlayableJsonSource(obj, expectedDurationSec) {
  if (!obj || typeof obj !== "object") return false;
  if (obj.vipLocked === true) return false;
  const url = String(obj.url || "").trim();
  if (!/^https?:\/\//i.test(url)) return false;
  const dur = Number(obj.duration || 0);
  const size = Number(obj.size || 0);
  return !isAdOrTrapClip(url, dur, size, expectedDurationSec);
}

function cleanWords(input) {
  return String(input || "")
    .toLowerCase()
    .replace(/[^a-z0-9]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function stripTags(input) {
  return String(input || "")
    .replace(/\[[^\]]*\]/g, " ")
    .replace(/\([^)]*\)/g, " ")
    .replace(
      /\b(?:s\d{1,2}(?:-s?\d{1,2})?|season\s*\d+(?:\s*-\s*\d+)?|hindi|dub|dubbed|tamil|telugu|malayalam|kannada|english|multi|dual)\b/gi,
      " "
    );
}

function extractSequelToken(cleaned) {
  const m =
    /\b(2|3|4|5|6|ii|iii|iv|v|part\s*\d+|part\s*(?:one|two|three|four|five)|chapter\s*\d+)\b/i.exec(
      cleaned
    );
  if (!m) return null;
  const tok = m[1].toLowerCase().replace(/\s+/g, "");
  switch (tok) {
    case "one":
    case "partone":
    case "part1":
      return "1";
    case "two":
    case "ii":
    case "parttwo":
    case "part2":
      return "2";
    case "three":
    case "iii":
    case "partthree":
    case "part3":
      return "3";
    case "four":
    case "iv":
    case "partfour":
    case "part4":
      return "4";
    case "five":
    case "v":
    case "partfive":
    case "part5":
      return "5";
    default:
      return tok.replace(/^part/, "").replace(/^chapter/, "");
  }
}

function buildSearchQueries(title) {
  const trimmed = String(title || "").trim();
  if (!trimmed) return [];
  const out = new Set();
  out.add(trimmed);
  const noColon = trimmed.replace(/[:\-–]+/g, " ").replace(/\s+/g, " ").trim();
  if (noColon) out.add(noColon);
  const beforeColon = trimmed.split(":")[0].trim();
  if (beforeColon.length >= 3) out.add(beforeColon);
  const noAmp = noColon.replace(/&/g, "and").replace(/\s+/g, " ").trim();
  if (noAmp) out.add(noAmp);
  return Array.from(out);
}

function selectBestCandidates(items, targetTitle, targetYear, isTv, season) {
  if (!Array.isArray(items) || items.length === 0 || !targetTitle) return [];
  const cleanTarget = cleanWords(targetTitle);
  const allTokens = cleanTarget.split(" ").filter(Boolean);
  const significant = allTokens.filter((t) => (t.length > 1 && !STOPWORDS.has(t)) || /^\d+$/.test(t));
  const targetWords = significant.length > 0 ? significant : allTokens;
  const targetSeq = extractSequelToken(cleanTarget);
  const metaYear = Number(String(targetYear || "").trim().slice(0, 4)) || 0;

  const originals = [];
  const dubs = [];

  for (const item of items) {
    if (!item || Number(item.subjectType) === 6) continue;
    const stripped = cleanWords(stripTags(item.title));
    const candClean = stripped || cleanWords(item.title);
    const candSeq = extractSequelToken(stripped);
    if (targetSeq && candSeq && targetSeq !== candSeq) continue;
    if (targetSeq && !candSeq && targetSeq !== "1") continue;
    if (!targetSeq && candSeq && candSeq !== "1") continue;

    let score = 0;
    if (isTv) {
      if (Number(item.subjectType) === 2) score += 400;
      else if (Number(item.subjectType) === 1) score -= 500;

      const sNum = Math.max(1, Number(season || 1));
      const rangeMatch =
        /\bs0*(\d+)\s*-\s*s?0*(\d+)\b/i.exec(item.title) ||
        /\bseason\s*0*(\d+)\s*(?:-|to)\s*0*(\d+)\b/i.exec(item.title);
      const sRegex = new RegExp(`\\b(?:s0*${sNum}|season\\s*0*${sNum})\\b`, "i");
      if (rangeMatch) {
        const rs = Number(rangeMatch[1] || 0);
        const re = Number(rangeMatch[2] || 0);
        score += sNum >= rs && sNum <= re ? 320 : -500;
      } else if (sRegex.test(item.title)) {
        score += 350;
      } else if (/\bs\d{1,2}\b|\bseason\s*\d+\b/i.test(item.title)) {
        score -= 450;
      } else if (Number(item.subjectType) === 2) {
        score += 80;
      }
    } else {
      if (Number(item.subjectType) === 1) score += 400;
      else if (Number(item.subjectType) === 2) score -= 500;
      const candYear = Number(String(item.releaseDate || "").trim().slice(0, 4)) || 0;
      if (metaYear > 0 && candYear > 0) {
        const diff = Math.abs(metaYear - candYear);
        if (diff === 0) score += 180;
        else if (diff === 1) score += 90;
        else if (diff >= 3) score -= 220;
      }
    }

    if (candClean === cleanTarget) {
      score += 500;
    } else {
      const candWords = new Set(candClean.split(" ").filter(Boolean));
      let matched = 0;
      for (const w of targetWords) {
        if (candWords.has(w)) matched++;
      }
      if (targetWords.length > 0 && matched / targetWords.length >= 0.6) {
        score += matched * 80;
        const candCount = candClean.split(" ").filter(Boolean).length;
        if (candCount > targetWords.length + 2) {
          score -= Math.min(280, (candCount - targetWords.length - 1) * 50);
        }
      } else {
        continue;
      }
    }

    if (item.hasResource) score += 100;
    if (score <= 0) continue;

    const dubText = `${item.title} ${item.corner || ""}`;
    if (DUB_HINT_REGEX.test(dubText)) dubs.push({ item, score });
    else originals.push({ item, score });
  }

  originals.sort((a, b) => b.score - a.score);
  dubs.sort((a, b) => b.score - a.score);

  const out = [];
  const seen = new Set();
  for (const x of originals.slice(0, 2)) {
    if (!seen.has(x.item.subjectId)) {
      seen.add(x.item.subjectId);
      out.push(x.item);
    }
  }
  for (const x of dubs.slice(0, 2)) {
    const dubClean = cleanWords(stripTags(x.item.title));
    if (
      out.length === 0 ||
      dubClean === cleanTarget ||
      dubClean.startsWith(cleanTarget) ||
      targetWords.some((w) => dubClean.includes(w))
    ) {
      if (!seen.has(x.item.subjectId)) {
        seen.add(x.item.subjectId);
        out.push(x.item);
      }
    }
  }
  return out;
}

function detectLanguages(text) {
  const s = String(text || "").toLowerCase();
  const langs = [];
  if (/\b(hindi|hin|bollywood)\b/.test(s)) langs.push("hi");
  if (/\b(english|eng)\b/.test(s)) langs.push("en");
  if (/\b(tamil|tam)\b/.test(s)) langs.push("ta");
  if (/\b(telugu|tel)\b/.test(s)) langs.push("te");
  if (/\b(malayalam|mal)\b/.test(s)) langs.push("ml");
  if (/\b(kannada|kan)\b/.test(s)) langs.push("kn");
  if (/\b(punjabi|pun)\b/.test(s)) langs.push("pa");
  return langs;
}

function buildAudioBadge(langs, text) {
  const s = String(text || "");
  if (langs.length > 1 || /\b(multi|dual)\b/i.test(s)) {
    if (langs.includes("hi") && langs.includes("en")) return "Dual-Audio (Hindi + Eng)";
    return "Multi-Audio";
  }
  switch (langs[0]) {
    case "hi":
      return "Hindi";
    case "ta":
      return "Tamil";
    case "te":
      return "Telugu";
    case "ml":
      return "Malayalam";
    case "kn":
      return "Kannada";
    case "pa":
      return "Punjabi";
    case "en":
      return "English";
    default:
      return "";
  }
}

function utf8Encode(str) {
  if (typeof TextEncoder !== "undefined") return new TextEncoder().encode(str);
  const s = unescape(encodeURIComponent(str));
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
  return out;
}

const B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
const B64U_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

function encodeBase64(bytes, urlSafe = false) {
  const alpha = urlSafe ? B64U_CHARS : B64_CHARS;
  let out = "";
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i];
    const hasB1 = i + 1 < bytes.length;
    const hasB2 = i + 2 < bytes.length;
    const b1 = hasB1 ? bytes[i + 1] : 0;
    const b2 = hasB2 ? bytes[i + 2] : 0;
    out += alpha[b0 >> 2];
    out += alpha[((b0 & 3) << 4) | (b1 >> 4)];
    if (hasB1) out += alpha[((b1 & 15) << 2) | (b2 >> 6)];
    else if (!urlSafe) out += "=";
    if (hasB2) out += alpha[b2 & 63];
    else if (!urlSafe) out += "=";
  }
  return out;
}

function randomBase64Url(byteLen = 16) {
  const out = new Uint8Array(byteLen);
  if (typeof crypto !== "undefined" && typeof crypto.getRandomValues === "function") {
    crypto.getRandomValues(out);
  } else {
    for (let i = 0; i < byteLen; i++) out[i] = Math.floor(Math.random() * 256);
  }
  return encodeBase64(out, true);
}

function concatBytes(parts) {
  let total = 0;
  for (const p of parts) total += p.length;
  const out = new Uint8Array(total);
  let off = 0;
  for (const p of parts) {
    out.set(p, off);
    off += p.length;
  }
  return out;
}

function u32be(n) {
  return new Uint8Array([(n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255]);
}

function lenPrefixed(str) {
  const b = utf8Encode(String(str));
  return concatBytes([u32be(b.length), b]);
}

function buildPlayFingerprint(pageUrl) {
  const d = {};
  const e = {};
  const nav = typeof navigator !== "undefined" ? navigator : null;
  const rec = (k, fn) => {
    try {
      const v = fn();
      if (v === undefined || v === null || v === "") e[k] = "u";
      else d[k] = v;
    } catch {
      e[k] = "e";
    }
  };
  rec("c", () => undefined);
  rec("g", () => undefined);
  rec("h", () => (nav && nav.hardwareConcurrency) || 4);
  rec("m", () => nav && nav.deviceMemory);
  rec("s", () => (typeof screen !== "undefined" ? [screen.width, screen.height] : undefined));
  rec("t", () => {
    try {
      return Intl.DateTimeFormat().resolvedOptions().timeZone || "Asia/Colombo";
    } catch {
      return "Asia/Colombo";
    }
  });
  rec("l", () =>
    nav && Array.isArray(nav.languages) && nav.languages.length
      ? nav.languages.slice(0, 3)
      : nav && nav.language
        ? [nav.language]
        : ["en-US"]
  );
  rec("a", () => undefined);
  rec("p", () => nav && nav.platform);
  rec("w", () => (nav ? Boolean(nav.webdriver) : undefined));
  const payload = { v: 1, d };
  if (Object.keys(e).length > 0) payload.e = e;
  payload.url = pageUrl;
  payload.pId = "ssr-movieboxId";
  return encodeBase64(utf8Encode(JSON.stringify(payload)), true);
}

const playV2Sessions = new Map();

async function getPlayV2Session(apiBase, host, hostCrypto, referer, forceRefresh = false) {
  if (!hostCrypto || typeof hostCrypto.ecdhP256 !== "function") return null;
  const cached = !forceRefresh ? playV2Sessions.get(apiBase) : null;
  if (cached && cached.expiresAt * 1000 > Date.now() + cached.serverTimeOffsetMs + 15000) {
    return cached;
  }

  try {
    const kp = await hostCrypto.ecdhP256({ action: "generateKeyPair" });
    if (!kp || !kp.publicKeyBase64Url || !kp.privateKeyBase64) return null;
    const sessResp = await fetch(`${apiBase}/play/crypto/session`, {
      method: "POST",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
        "User-Agent": DESKTOP_UA,
        "X-Client-Info": '{"timezone":"Asia/Colombo"}',
        "X-Source": "",
        Origin: `https://${host}`,
        Referer: referer || `https://${host}/`,
        "X-Request-Lang": "en",
        Cookie: "token=",
      },
      body: JSON.stringify({ v: 1, client_public_key: kp.publicKeyBase64Url }),
    });
    if (!sessResp.ok) return null;
    const root = await sessResp.json();
    const cr = root && root.code === 0 ? root.crypto : null;
    if (!cr || cr.status !== "ok" || !cr.server_public_key || !cr.salt || !cr.kid) return null;

    const derived = await hostCrypto.ecdhP256({
      action: "deriveSecret",
      privateKeyBase64: kp.privateKeyBase64,
      serverPublicKeyBase64Url: cr.server_public_key,
      outputEncoding: "base64",
    });
    if (!derived || !derived.sharedSecret) return null;

    const aesInfo = JSON.stringify(["wefeed-play", 1, cr.kid, cr.site]);
    const signInfo = JSON.stringify(["wefeed-play-sign", 1, cr.kid, cr.site]);
    const [aesKeyB64, signKeyB64] = await Promise.all([
      hostCrypto.hkdfSha256(derived.sharedSecret, cr.salt, aesInfo, 32, {
        ikmEncoding: "base64",
        saltEncoding: "base64",
        infoEncoding: "utf8",
        outputEncoding: "base64",
      }),
      hostCrypto.hkdfSha256(derived.sharedSecret, cr.salt, signInfo, 32, {
        ikmEncoding: "base64",
        saltEncoding: "base64",
        infoEncoding: "utf8",
        outputEncoding: "base64",
      }),
    ]);

    const serverTime = Number(cr.server_time ?? root.server_time ?? Math.floor(Date.now() / 1000));
    const session = {
      kid: String(cr.kid),
      site: String(cr.site || ""),
      expiresAt: Number(cr.expires_at || 0),
      serverTimeOffsetMs: serverTime * 1000 - Date.now(),
      aesKeyB64,
      signKeyB64,
    };
    playV2Sessions.set(apiBase, session);
    return session;
  } catch {
    return null;
  }
}

async function fetchPlayV2Json(apiBase, host, hostCrypto, cand, referer, se, ep) {
  const entries = [
    ["subjectId", String(cand.subjectId)],
    ["streamSignType", "1"],
  ];
  if (cand.detailPath) {
    entries.splice(1, 0, ["detailPath", String(cand.detailPath)]);
  }
  if (se != null && ep != null && se > 0 && ep > 0) {
    entries.push(["se", String(se)], ["ep", String(ep)]);
  }
  const qs = entries.map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`).join("&");
  const url = `${apiBase}/subject/play/v2?${qs}`;

  for (let attempt = 0; attempt < 2; attempt++) {
    const session = await getPlayV2Session(apiBase, host, hostCrypto, referer, attempt > 0);
    if (!session) return null;

    const requestId = randomBase64Url(16);
    const timestamp = String(Math.floor((Date.now() + session.serverTimeOffsetMs) / 1000));
    const sorted = [...entries].sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0));
    const signInput = concatBytes([
      utf8Encode("wefeed-play-sign-v1"),
      u32be(sorted.length),
      ...sorted.flatMap(([k, v]) => [lenPrefixed(k), lenPrefixed(v)]),
      lenPrefixed(session.kid),
      lenPrefixed(requestId),
      lenPrefixed("1"),
      lenPrefixed(timestamp),
    ]);

    const signature = await hostCrypto.hmacSha256(
      encodeBase64(signInput, false),
      session.signKeyB64,
      { inputEncoding: "base64", keyEncoding: "base64", outputEncoding: "base64url" }
    );

    try {
      const resp = await fetch(url, {
        method: "GET",
        headers: {
          Accept: "application/json",
          "User-Agent": DESKTOP_UA,
          Referer: referer,
          Origin: `https://${host}`,
          "X-Client-Info": '{"timezone":"Asia/Colombo"}',
          "X-Source": "",
          "X-Request-Lang": "en",
          Cookie: "token=",
          "X-Play-Fingerprint": buildPlayFingerprint(referer),
          "X-Play-Key-Id": session.kid,
          "X-Play-Request-Id": requestId,
          "X-Play-Sign-Version": "1",
          "X-Play-Timestamp": timestamp,
          "X-Play-Signature": signature,
        },
      });
      let root = null;
      try {
        root = await resp.json();
      } catch {
        root = null;
      }
      const reason = String((root && (root.reason || root.message)) || "");
      if (attempt === 0 && PLAY_V2_RETRY_REASONS.has(reason)) {
        playV2Sessions.delete(apiBase);
        continue;
      }
      if (!resp.ok || !root || root.code !== 0 || !root.data) return null;
      let dataObj = root.data;
      if (dataObj.ciphertext && dataObj.iv) {
        const aad = JSON.stringify([1, session.kid, session.site, requestId]);
        const plainJson = await hostCrypto.aesGcmDecrypt(
          dataObj.ciphertext,
          session.aesKeyB64,
          dataObj.iv,
          {
            ciphertextEncoding: "base64",
            keyEncoding: "base64",
            ivEncoding: "base64",
            aad,
            aadEncoding: "utf8",
            outputEncoding: "utf8",
          }
        );
        dataObj = JSON.parse(plainJson);
      }
      return dataObj;
    } catch {
      return null;
    }
  }
  return null;
}

function hasAnyPlayableSource(dataObj, expectedDurationSec) {
  if (!dataObj || dataObj.hasResource === false) return false;
  for (const key of ["streams", "hls", "dash"]) {
    const arr = dataObj[key];
    if (!Array.isArray(arr)) continue;
    if (arr.some((obj) => isPlayableJsonSource(obj, expectedDurationSec))) return true;
  }
  return false;
}

const TOKEN_KV_KEY = "session_token_v1";
const TOKEN_TTL_MS = 50 * 60 * 1000;

async function readCookieTokenFromContext(ctx, url) {
  if (!ctx || typeof ctx.getCookies !== "function" || !url) return "";
  try {
    const cookies = await ctx.getCookies(url);
    if (!cookies || typeof cookies !== "object") return "";
    const tok = String(cookies.token || "").trim();
    return tok;
  } catch {
    return "";
  }
}

async function persistKvToken(ctx, token) {
  if (!token || !ctx?.kvStore || typeof ctx.kvStore.set !== "function") return;
  try {
    await ctx.kvStore.set(TOKEN_KV_KEY, JSON.stringify({ token, expiresAtMs: Date.now() + TOKEN_TTL_MS }));
  } catch {
    // non-fatal
  }
}

async function fetchSessionToken(apiBase, host, hostCrypto, ctx, forceRefresh = false) {
  if (!forceRefresh && ctx?.kvStore && typeof ctx.kvStore.get === "function") {
    try {
      const raw = await ctx.kvStore.get(TOKEN_KV_KEY);
      if (raw) {
        const parsed = JSON.parse(String(raw));
        if (parsed && parsed.token && Number(parsed.expiresAtMs || 0) > Date.now() + 60_000) {
          return String(parsed.token).trim();
        }
      }
    } catch {
      // ignore corrupted kv entry
    }
  } else if (forceRefresh && ctx?.kvStore && typeof ctx.kvStore.delete === "function") {
    try {
      await ctx.kvStore.delete(TOKEN_KV_KEY);
    } catch {
      // ignore
    }
  }

  const epochSec = Math.floor(Date.now() / 1000);
  const rev = String(epochSec).split("").reverse().join("");
  const hex = await hostCrypto.md5(rev, { outputEncoding: "hex" });
  const clientToken = `${epochSec},${hex}`;

  const tokenUrls = [
    `${apiBase}/country-code`,
    `${apiBase}/vip/brief-info`,
    `${apiBase}/home?host=${encodeURIComponent(host)}`,
  ];
  const altHostBases = [`https://${host}/wefeed-h5api-bff`, "https://h5.aoneroom.com/wefeed-h5api-bff"];
  for (const altBase of altHostBases) {
    if (!altBase.startsWith(apiBase)) {
      tokenUrls.push(`${altBase}/country-code`);
    }
  }

  let jarFallbackToken = "";
  for (const url of tokenUrls) {
    try {
      const resp = await fetch(url, {
        method: "GET",
        headers: {
          Accept: "application/json, text/plain, */*",
          "User-Agent": DESKTOP_UA,
          Referer: `https://${host}/`,
          Origin: `https://${host}`,
          "X-Client-Info": '{"timezone":"Asia/Manila"}',
          "X-Request-Lang": "en",
          "X-Client-Token": clientToken,
          "X-No-High-Risk-Restrict": "0",
          "X-Vip-Restrict": "0",
        },
      });
      if (!resp.ok) {
        console.warn(`[freekz] token endpoint ${url} returned HTTP ${resp.status}`);
        continue;
      }
      const tok = parseTokenFromResponse(resp.rawHeaders);
      if (tok) {
        await persistKvToken(ctx, tok);
        return tok;
      }
      // On Android, OkHttp's CookieJar persists `token` for `h5-api.aoneroom.com` and injects it
      // into subsequent `/country-code` requests, causing the server to omit `Set-Cookie`.
      // Fall back to reading the jar token (unless forceRefresh requested a fresh token).
      if (!forceRefresh && !jarFallbackToken) {
        jarFallbackToken =
          (await readCookieTokenFromContext(ctx, url)) ||
          (await readCookieTokenFromContext(ctx, apiBase)) ||
          (await readCookieTokenFromContext(ctx, `https://${host}/`));
        if (jarFallbackToken) {
          await persistKvToken(ctx, jarFallbackToken);
          return jarFallbackToken;
        }
      }
    } catch (err) {
      console.warn(`[freekz] token endpoint ${url} failed: ${err?.message || err}`);
    }
  }

  if (jarFallbackToken) return jarFallbackToken;
  const finalJarTok =
    (await readCookieTokenFromContext(ctx, `${apiBase}/country-code`)) ||
    (await readCookieTokenFromContext(ctx, apiBase)) ||
    (await readCookieTokenFromContext(ctx, `https://${host}/`));
  if (finalJarTok) {
    await persistKvToken(ctx, finalJarTok);
    return finalJarTok;
  }
  console.warn("[freekz] unable to acquire session token from any endpoint or cookie jar");
  return "";
}

async function searchSubjects(apiBase, host, tokenState, query, hostCrypto, ctx) {
  const encoded = encodeURIComponent(query);
  const payload = JSON.stringify({ keyword: query, page: 1, perPage: 15, subjectType: 0 });

  for (let attempt = 0; attempt < 2; attempt++) {
    const hdrs = {
      Accept: "application/json, text/plain, */*",
      "Content-Type": "application/json; charset=utf-8",
      "User-Agent": DESKTOP_UA,
      Referer: `https://${host}/search-result?keyword=${encoded}`,
      Origin: `https://${host}`,
      "X-Client-Info": '{"timezone":"Asia/Manila"}',
      "X-Request-Lang": "en",
      "X-No-High-Risk-Restrict": "0",
      "X-Vip-Restrict": "0",
    };
    if (tokenState.token) hdrs.Authorization = `Bearer ${tokenState.token}`;

    try {
      const resp = await fetch(`${apiBase}/subject/search`, {
        method: "POST",
        headers: hdrs,
        body: payload,
      });
      if (resp.ok) {
        const root = await resp.json();
        const items = root && root.data && Array.isArray(root.data.items) ? root.data.items : [];
        return items
          .filter((el) => el && typeof el === "object" && el.subjectId && el.title)
          .map((el) => ({
            subjectId: String(el.subjectId).trim(),
            title: String(el.title).trim(),
            detailPath: String(el.detailPath || "").trim(),
            subjectType: Number(el.subjectType || 0),
            releaseDate: String(el.releaseDate || "").trim(),
            corner: String(el.corner || "").trim(),
            hasResource: el.hasResource !== false,
            durationSeconds: Number(el.duration || 0),
          }));
      }
      if ((resp.status === 400 || resp.status === 401) && attempt === 0) {
        tokenState.token = await fetchSessionToken(apiBase, host, hostCrypto, ctx, true);
        if (!tokenState.token) return [];
        continue;
      }
      console.warn(`[freekz] search failed HTTP ${resp.status} for query="${query}"`);
      return [];
    } catch (err) {
      console.warn(`[freekz] search error for query="${query}": ${err?.message || err}`);
      return [];
    }
  }
  return [];
}

async function fetchCandidateStreams(apiBase, host, tokenState, cand, mediaTitle, releaseYear, isTv, season, episode, hostCrypto, ctx) {
  const se = isTv ? Math.max(1, Number(season || 1)) : 0;
  const ep = isTv ? Math.max(1, Number(episode || 1)) : 0;
  const dp = cand.detailPath ? `&detailPath=${encodeURIComponent(cand.detailPath)}` : "";
  const playUrl = `${apiBase}/subject/play?subjectId=${encodeURIComponent(cand.subjectId)}&se=${se}&ep=${ep}${dp}`;
  const dlUrl = `${apiBase}/subject/download?subjectId=${encodeURIComponent(cand.subjectId)}&se=${se}&ep=${ep}${dp}`;
  const referer =
    `https://${host}/movies/${cand.detailPath || "item"}?id=${encodeURIComponent(cand.subjectId)}` +
    `&type=${encodeURIComponent("/movie/detail")}` +
    (isTv ? `&detailSe=${se}&detailEp=${ep}` : "") +
    "&lang=en";

  async function executeGet(url) {
    for (let attempt = 0; attempt < 2; attempt++) {
      const hdrs = {
        Accept: "application/json, text/plain, */*",
        "User-Agent": DESKTOP_UA,
        Referer: referer,
        Origin: `https://${host}`,
        "X-Client-Info": '{"timezone":"Asia/Manila"}',
        "X-Request-Lang": "en",
        "X-No-High-Risk-Restrict": "0",
        "X-Vip-Restrict": "0",
      };
      if (tokenState.token) hdrs.Authorization = `Bearer ${tokenState.token}`;
      try {
        const resp = await fetch(url, { method: "GET", headers: hdrs });
        if (resp.ok) return await resp.json();
        if ((resp.status === 400 || resp.status === 401) && attempt === 0) {
          tokenState.token = await fetchSessionToken(apiBase, host, hostCrypto, ctx, true);
          if (!tokenState.token) return null;
          continue;
        }
        return null;
      } catch {
        return null;
      }
    }
    return null;
  }

  let playV2Data = await fetchPlayV2Json(apiBase, host, hostCrypto, cand, referer, isTv ? se : null, isTv ? ep : null);
  if (!hasAnyPlayableSource(playV2Data, cand.durationSeconds) && isTv) {
    const cleanV2 = await fetchPlayV2Json(apiBase, host, hostCrypto, cand, referer, null, null);
    if (hasAnyPlayableSource(cleanV2, cand.durationSeconds)) {
      playV2Data = cleanV2;
    }
  }

  const [playRoot, dlRoot] = await Promise.all([executeGet(playUrl), executeGet(dlUrl)]);

  const basePlaybackHeaders = {
    "User-Agent": DESKTOP_UA,
    Referer: `https://${host}/`,
    Origin: `https://${host}`,
  };
  const subtitles = [];
  const dlCaptions = dlRoot && dlRoot.data && Array.isArray(dlRoot.data.captions) ? dlRoot.data.captions : [];
  for (const c of dlCaptions) {
    if (!c || typeof c !== "object") continue;
    const subUrl = String(c.url || "").trim();
    if (!/^https?:\/\//i.test(subUrl)) continue;
    const label = String(c.lanName || c.lan || "en").trim() || "en";
    const mimeType = subUrl.toLowerCase().includes(".vtt") ? "text/vtt" : "application/x-subrip";
    subtitles.push({ url: subUrl, language: label.toLowerCase(), label, mimeType });
  }

  if (subtitles.length === 0 && playV2Data && cand.detailPath) {
    const capSrc = [
      ...(Array.isArray(playV2Data.streams) ? playV2Data.streams : []),
      ...(Array.isArray(playV2Data.dash) ? playV2Data.dash : []),
      ...(Array.isArray(playV2Data.hls) ? playV2Data.hls : []),
    ].find((s) => isPlayableJsonSource(s, cand.durationSeconds) && s.id && s.format);
    if (capSrc) {
      const capUrl =
        `${apiBase}/subject/caption?format=${encodeURIComponent(String(capSrc.format))}` +
        `&id=${encodeURIComponent(String(capSrc.id))}` +
        `&subjectId=${encodeURIComponent(cand.subjectId)}` +
        `&detailPath=${encodeURIComponent(cand.detailPath)}`;
      const capRoot = await executeGet(capUrl);
      const capArr = capRoot && capRoot.data && Array.isArray(capRoot.data.captions) ? capRoot.data.captions : [];
      for (const c of capArr) {
        if (!c || typeof c !== "object") continue;
        const subUrl = String(c.url || "").trim();
        if (!/^https?:\/\//i.test(subUrl)) continue;
        const label = String(c.lanName || c.lan || "en").trim() || "en";
        const mimeType = subUrl.toLowerCase().includes(".vtt") ? "text/vtt" : "application/x-subrip";
        subtitles.push({ url: subUrl, language: label.toLowerCase(), label, mimeType });
      }
    }
  }

  const epTag = isTv ? `S${String(se).padStart(2, "0")}E${String(ep).padStart(2, "0")}` : "";
  const labelBase = isTv ? `${mediaTitle} ${epTag}` : `${mediaTitle} (${releaseYear || ""})`;
  const audioText = `${cand.title} ${cand.corner || ""}`;
  const langs = detectLanguages(audioText);
  const isMulti = langs.length > 1 || /\b(multi|dual)\b/i.test(audioText);
  const audioBadge = buildAudioBadge(langs, audioText);

  const streams = [];
  const seenUrls = new Set();

  function appendStream(url, resolution, serverLabel, mediaType, mimeType, sourceObj = null, rawResolutions = "") {
    if (!/^https?:\/\//i.test(url) || seenUrls.has(url)) return;
    seenUrls.add(url);
    const urlMatch = URL_RESOLUTION_REGEX.exec(url);
    const effRes = urlMatch && urlMatch[1] ? Number(urlMatch[1]) : resolution;
    const quality = effRes >= 2160 ? "4K" : effRes > 0 ? `${effRes}p` : "Auto";

    const headers = Object.assign({}, basePlaybackHeaders);
    let cookie = null;
    const signKey = String((sourceObj && sourceObj.signHeaderKey) || "").trim();
    const signVal = String((sourceObj && sourceObj.signCookie) || "").trim();
    if (signKey && signVal && HEADER_TOKEN_REGEX.test(signKey)) {
      headers[signKey] = signVal;
    } else if (signVal) {
      headers.Cookie = signVal;
      cookie = signVal;
    }

    const cleanSrv = !urlMatch && rawResolutions.includes(",")
      ? `${serverLabel} ${rawResolutions}`
      : `${serverLabel} ${quality}`;

    streams.push({
      url,
      headers,
      cookie,
      mediaType,
      mimeType,
      title: `${labelBase} ${cand.title} [${quality}]`,
      subtitles,
      serverName: cleanSrv,
      qualityBadge: quality,
      audioInfo: audioBadge,
      audioLanguages: langs,
      isMultiAudio: isMulti,
      isDirectFile: mediaType === "PROGRESSIVE",
      stripDefaultReferer: true,
    });
  }

  function consumePlayData(playData) {
    if (!playData || typeof playData !== "object") return;
    const pStreams = Array.isArray(playData.streams) ? [...playData.streams] : [];
    pStreams.sort((a, b) => parseResolutionInt(b?.resolutions) - parseResolutionInt(a?.resolutions));
    for (const obj of pStreams) {
      if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
      const url = String(obj.url).trim();
      const fmt = String(obj.format || "").toUpperCase();
      const mt = fmt === "HLS" || url.toLowerCase().includes(".m3u8")
        ? "HLS"
        : fmt === "DASH" || url.toLowerCase().includes(".mpd")
          ? "DASH"
          : "PROGRESSIVE";
      const mime = mt === "HLS"
        ? "application/vnd.apple.mpegurl"
        : mt === "DASH"
          ? "application/dash+xml"
          : "video/mp4";
      appendStream(url, parseResolutionInt(obj.resolutions), "StreamHub", mt, mime, obj, String(obj.resolutions || ""));
    }

    const hls = Array.isArray(playData.hls) ? [...playData.hls] : [];
    hls.sort((a, b) => parseResolutionInt(b?.resolutions ?? b?.resolution) - parseResolutionInt(a?.resolutions ?? a?.resolution));
    for (const obj of hls) {
      if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
      appendStream(
        String(obj.url).trim(),
        parseResolutionInt(obj.resolutions ?? obj.resolution),
        "StreamHub",
        "HLS",
        "application/vnd.apple.mpegurl",
        obj,
        String(obj.resolutions ?? obj.resolution ?? "")
      );
    }

    const dash = Array.isArray(playData.dash) ? [...playData.dash] : [];
    dash.sort((a, b) => parseResolutionInt(b?.resolutions ?? b?.resolution) - parseResolutionInt(a?.resolutions ?? a?.resolution));
    for (const obj of dash) {
      if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
      appendStream(
        String(obj.url).trim(),
        parseResolutionInt(obj.resolutions ?? obj.resolution),
        "StreamHub",
        "DASH",
        "application/dash+xml",
        obj,
        String(obj.resolutions ?? obj.resolution ?? "")
      );
    }
  }

  if (playV2Data && hasAnyPlayableSource(playV2Data, cand.durationSeconds)) {
    consumePlayData(playV2Data);
  }
  consumePlayData(playRoot && playRoot.data ? playRoot.data : null);

  const dls = dlRoot && dlRoot.data && Array.isArray(dlRoot.data.downloads) ? [...dlRoot.data.downloads] : [];
  dls.sort((a, b) => parseResolutionInt(b?.resolution) - parseResolutionInt(a?.resolution));
  for (const obj of dls) {
    if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
    appendStream(
      String(obj.url).trim(),
      parseResolutionInt(obj.resolution),
      "Fast-DL",
      "PROGRESSIVE",
      "video/mp4",
      obj
    );
  }

  return streams;
}

exports.extractStreams = async function extractStreams(args) {
  const title = String(args?.title || "").trim();
  if (!title) return [];

  const ctx = args?.providerContext;
  const hostCrypto = ctx?.hostCrypto;
  if (!hostCrypto) {
    throw new Error("hostCrypto unavailable in sandbox context");
  }

  const dynApi = typeof ctx.getBaseUrl === "function" ? String((await ctx.getBaseUrl("freekz_api")) || "").trim() : "";
  const dynHost = typeof ctx.getBaseUrl === "function" ? String((await ctx.getBaseUrl("freekz_host")) || "").trim() : "";
  const apiBase = (dynApi || DEFAULT_API_BASE).replace(/\/+$/, "");
  const host = (dynHost || DEFAULT_HOST).replace(/^https?:\/\//i, "").replace(/\/+$/, "");

  const year = String(args?.year || "").trim();
  const isTv = Boolean(args?.isTv);
  const season = Number(args?.season || 1);
  const episode = Number(args?.episode || 1);

  const token = await fetchSessionToken(apiBase, host, hostCrypto, ctx, false);
  if (!token) return [];
  const tokenState = { token };

  let selected = [];
  for (const query of buildSearchQueries(title)) {
    const items = await searchSubjects(apiBase, host, tokenState, query, hostCrypto, ctx);
    selected = selectBestCandidates(items, title, year, isTv, season);
    if (selected.length > 0) break;
  }
  if (selected.length === 0) return [];

  const nested = await Promise.all(
    selected.map((cand) =>
      fetchCandidateStreams(apiBase, host, tokenState, cand, title, year, isTv, season, episode, hostCrypto, ctx)
    )
  );

  const out = [];
  const seen = new Set();
  for (const list of nested) {
    for (const s of list) {
      if (s && s.url && !seen.has(s.url)) {
        seen.add(s.url);
        out.push(s);
      }
    }
  }
  out.sort((a, b) => parseResolutionInt(b.qualityBadge) - parseResolutionInt(a.qualityBadge));
  return out;
};
