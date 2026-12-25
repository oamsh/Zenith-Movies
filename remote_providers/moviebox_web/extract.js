"use strict";

const DEFAULT_H5_BASE = "https://officialmoviebox.com";
const H5_UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const H5_CLIENT_INFO = '{"timezone":"Asia/Colombo"}';

const MOBILE_HOSTS = [
  "https://apig.inmoviebox.com",
  "https://api6.aoneroom.com",
  "https://api.inmoviebox.com",
];
const GATEWAY_SECRET_B64 = "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O";
const STOCK_CERT_SHA256 =
  "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410";
const MOBILE_PACKAGE = "com.community.oneroom";
const MOBILE_VERSION_NAME = "4.0.03.0930.03";
const MOBILE_VERSION_CODE = 50020132;
const MOBILE_APP_ID = "4U01pxRu278GqCZKY9";
const MOBILE_UA =
  "com.community.oneroom/50020132 (Linux; U; Android 13; en_US; 23078RKD5C; Build/TQ2A.230405.003; Cronet/135.0.7012.3)";
const PLAYER_UA = "ExoPlayerLib/2.18.7";

const URL_RESOLUTION_REGEX = /\/(?:low\/)?(2160|1080|720|480|360)p(?:\/|$|[?#])/i;
const HEADER_TOKEN_REGEX = /^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$/;
const PLAY_V2_RETRY_REASONS = new Set([
  "KEY_MISSING",
  "KEY_EXPIRED_OR_NOT_FOUND",
  "IP_MISMATCH",
]);

function qualityRank(badge) {
  switch (badge) {
    case "4K":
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

function resolveActualQualityBadge(url, declaredResolutions) {
  const m = URL_RESOLUTION_REGEX.exec(String(url || ""));
  if (m && m[1]) {
    return m[1] === "2160" ? "4K" : `${m[1]}p`;
  }
  const res = String(declaredResolutions || "");
  if (res.includes("2160") || /4k/i.test(res)) return "4K";
  if (res.includes("1080")) return "1080p";
  if (res.includes("720")) return "720p";
  if (res.includes("480")) return "480p";
  if (res.includes("360")) return "360p";
  return "Auto";
}

function resolveCleanServerResolution(url, declaredResolutions, format) {
  const m = URL_RESOLUTION_REGEX.exec(String(url || ""));
  if (m && m[1]) {
    const badge = m[1] === "2160" ? "4K" : `${m[1]}p`;
    const fmt = String(format || "").toUpperCase();
    return fmt === "DASH" || fmt === "HLS" ? `${badge} ${fmt}` : badge;
  }
  const res = String(declaredResolutions || "").trim();
  const fmt = String(format || "").trim();
  return res || fmt || "Stream";
}

function isPreviewOrTrapClip(url, durationSec, expectedDurationSec = 0) {
  const lower = String(url || "").toLowerCase();
  if (lower.includes("/preview/") || lower.includes("/other/")) return true;
  const dur = Number(durationSec || 0);
  const exp = Number(expectedDurationSec || 0);
  if (dur >= 1 && dur <= 120) {
    if (exp <= 0 || exp > 300) return true;
  }
  return false;
}

function detectMediaFormat(url, format) {
  const fmt = String(format || "").toUpperCase();
  const lower = String(url || "").toLowerCase();
  if (fmt === "HLS" || lower.includes(".m3u8")) {
    return { mediaType: "HLS", mimeType: "application/vnd.apple.mpegurl", isDirectFile: false };
  }
  if (fmt === "DASH" || lower.includes(".mpd")) {
    return { mediaType: "DASH", mimeType: "application/dash+xml", isDirectFile: false };
  }
  return { mediaType: "PROGRESSIVE", mimeType: "video/mp4", isDirectFile: true };
}

function isTrailerOrClipTitle(title) {
  return /\b(trailer|teaser|promo|sneak\s*peek|clip|behind\s*the\s*scenes|interview|featurette)\b/i.test(
    String(title || "")
  );
}

function normAlphaNum(text) {
  return String(text || "")
    .toLowerCase()
    .replace(/\[[^\]]*\]/g, " ")
    .replace(/\b(s\d+(?:-s?\d+)?|season\s*\d+(?:\s*-\s*\d+)?|hindi|dub|dubbed|tamil|telugu|malayalam|kannada|english)\b/gi, " ")
    .replace(/[^a-z0-9]/g, "");
}

function scoreCandidates(candidates, cleanQuery, isTv, targetSeason) {
  const cleanNormQuery = cleanQuery.toLowerCase().replace(/[^a-z0-9]/g, "");
  const scored = [];
  const seen = new Set();

  for (const c of candidates) {
    if (!c || !c.subjectId || seen.has(c.subjectId)) continue;
    seen.add(c.subjectId);
    const title = String(c.title || "");
    if (isTrailerOrClipTitle(title)) continue;

    const fullNorm = title.toLowerCase().replace(/[^a-z0-9]/g, "");
    const strippedNorm = normAlphaNum(title);
    const isMatch =
      fullNorm.includes(cleanNormQuery) ||
      strippedNorm === cleanNormQuery ||
      strippedNorm.includes(cleanNormQuery);
    if (!isMatch) continue;

    let score = 10;
    if (isTv) {
      if (Number(c.subjectType) === 2) score += 20;
      const seRegex = new RegExp(`\\bS0*${targetSeason}\\b|Season\\s*0*${targetSeason}\\b`, "i");
      if (seRegex.test(title) || Number(c.season) === targetSeason) {
        score += 50;
      }
      if (/\[hindi\]|hindi/i.test(title)) score += 15;
    } else {
      if (Number(c.subjectType) === 1) score += 30;
      if (/\bS1\b|Season/i.test(title)) score -= 50;
    }
    scored.push({ candidate: c, score });
  }

  scored.sort((a, b) => b.score - a.score);
  return scored.map((x) => x.candidate);
}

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

function parseCaptions(arr) {
  if (!Array.isArray(arr)) return [];
  const subs = [];
  for (const c of arr) {
    if (!c || typeof c !== "object") continue;
    const url = String(c.url || "").trim();
    if (!/^https?:\/\//i.test(url)) continue;
    const lan = String(c.lan || "und").trim() || "und";
    const lanName = String(c.lanName || lan).trim() || lan;
    const mimeType = url.toLowerCase().includes(".vtt") ? "text/vtt" : "application/x-subrip";
    subs.push({ url, language: lan, label: lanName, mimeType });
  }
  return subs;
}

function extractNuxtArray(html) {
  const marker = 'id="__NUXT_DATA__"';
  const idx = html.indexOf(marker);
  if (idx === -1) return null;
  const start = html.indexOf(">", idx);
  if (start === -1) return null;
  const end = html.indexOf("</script>", start);
  if (end === -1) return null;
  try {
    const parsed = JSON.parse(html.slice(start + 1, end).trim());
    return Array.isArray(parsed) ? parsed : null;
  } catch {
    return null;
  }
}

function readNuxtVal(data, item, key) {
  const prop = item[key];
  if (typeof prop === "string") return prop;
  if (typeof prop === "number" && prop >= 0 && prop < data.length) {
    const target = data[prop];
    return target != null ? String(target) : "";
  }
  return "";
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

async function getPlayV2Session(baseUrl, hostCrypto, referer, forceRefresh = false) {
  if (!hostCrypto || typeof hostCrypto.ecdhP256 !== "function") return null;
  const cached = !forceRefresh ? playV2Sessions.get(baseUrl) : null;
  if (cached && cached.expiresAt * 1000 > Date.now() + cached.serverTimeOffsetMs + 15000) {
    return cached;
  }

  try {
    const kp = await hostCrypto.ecdhP256({ action: "generateKeyPair" });
    if (!kp || !kp.publicKeyBase64Url || !kp.privateKeyBase64) return null;
    const sessResp = await fetch(`${baseUrl}/wefeed-h5api-bff/play/crypto/session`, {
      method: "POST",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
        "User-Agent": H5_UA,
        "x-client-info": H5_CLIENT_INFO,
        "x-source": "",
        Origin: baseUrl,
        Referer: referer || `${baseUrl}/`,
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
    playV2Sessions.set(baseUrl, session);
    return session;
  } catch {
    return null;
  }
}

async function fetchPlayV2Json(baseUrl, hostCrypto, subjectId, detailPath, referer, se, ep) {
  const entries = [
    ["subjectId", String(subjectId)],
    ["detailPath", String(detailPath)],
    ["streamSignType", "1"],
  ];
  if (se != null && ep != null && se > 0 && ep > 0) {
    entries.push(["se", String(se)], ["ep", String(ep)]);
  }
  const qs = entries.map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`).join("&");
  const url = `${baseUrl}/wefeed-h5api-bff/subject/play/v2?${qs}`;

  for (let attempt = 0; attempt < 2; attempt++) {
    const session = await getPlayV2Session(baseUrl, hostCrypto, referer, attempt > 0);
    if (!session) return { status: 0, forbidden: false, data: null };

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
          "User-Agent": H5_UA,
          "x-client-info": H5_CLIENT_INFO,
          "x-source": "",
          Origin: baseUrl,
          Referer: referer,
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
      if (resp.status === 403) return { status: 403, forbidden: true, data: null };
      if (resp.status === 429) return { status: 429, forbidden: false, limited: true, data: null };

      let root = null;
      try {
        root = await resp.json();
      } catch {
        root = null;
      }
      const reason = String((root && (root.reason || root.message)) || "");
      if (attempt === 0 && PLAY_V2_RETRY_REASONS.has(reason)) {
        playV2Sessions.delete(baseUrl);
        continue;
      }
      if (!resp.ok || !root || root.code !== 0 || !root.data) {
        return { status: resp.status, forbidden: false, data: null };
      }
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
      if (dataObj && dataObj.limited === true) {
        return { status: 200, forbidden: false, limited: true, data: null };
      }
      return { status: 200, forbidden: false, data: dataObj };
    } catch {
      return { status: 0, forbidden: false, data: null };
    }
  }
  return { status: 0, forbidden: false, data: null };
}

function hasPlayableV2Sources(dataObj, expectedDur = 0) {
  if (!dataObj || dataObj.hasResource === false) return false;
  const all = [
    ...(Array.isArray(dataObj.streams) ? dataObj.streams : []),
    ...(Array.isArray(dataObj.hls) ? dataObj.hls : []),
    ...(Array.isArray(dataObj.dash) ? dataObj.dash : []),
  ];
  return all.some(
    (s) => s && !s.vipLocked && s.url && !isPreviewOrTrapClip(s.url, s.duration, expectedDur)
  );
}

async function fetchH5Token(baseUrl, hostCrypto) {
  try {
    const epochSec = Math.floor(Date.now() / 1000);
    const rev = String(epochSec).split("").reverse().join("");
    const md5Hex = await hostCrypto.md5(rev, { outputEncoding: "hex" });
    const clientToken = `${epochSec},${md5Hex}`;
    const resp = await fetch(`${baseUrl}/wefeed-h5api-bff/country-code`, {
      method: "GET",
      headers: {
        Accept: "application/json",
        "User-Agent": H5_UA,
        Origin: baseUrl,
        Referer: `${baseUrl}/`,
        "x-client-info": H5_CLIENT_INFO,
        "X-Request-Lang": "en",
        "X-Client-Token": clientToken,
      },
    });
    if (!resp.ok) return "";
    const xUsers = findHeaders(resp.rawHeaders, "x-user");
    for (const raw of xUsers) {
      try {
        const obj = JSON.parse(raw);
        if (obj && obj.token) return String(obj.token);
      } catch {
        // ignore
      }
    }
    const setCookies = findHeaders(resp.rawHeaders, "set-cookie");
    for (const sc of setCookies) {
      const m = /token=([^;]+)/.exec(sc);
      if (m && m[1]) return m[1];
    }
  } catch {
    // ignore
  }
  return "";
}

function buildH5Headers(baseUrl, token, referer, includeJsonCt) {
  const hdrs = {
    Accept: "application/json",
    "User-Agent": H5_UA,
    "x-client-info": H5_CLIENT_INFO,
    "x-source": "",
    Origin: baseUrl,
    Referer: referer || `${baseUrl}/`,
    "X-Request-Lang": "en",
    Cookie: token ? `token=${token}` : "token=",
  };
  if (token) hdrs.Authorization = `Bearer ${token}`;
  if (includeJsonCt) hdrs["Content-Type"] = "application/json; charset=utf-8";
  return hdrs;
}

async function fetchH5Captions(baseUrl, token, subjectId, detailPath, streamId, format, referer) {
  if (!streamId || !format) return [];
  try {
    const qs =
      `format=${encodeURIComponent(format)}` +
      `&id=${encodeURIComponent(streamId)}` +
      `&subjectId=${encodeURIComponent(subjectId)}` +
      `&detailPath=${encodeURIComponent(detailPath)}`;
    const resp = await fetch(`${baseUrl}/wefeed-h5api-bff/subject/caption?${qs}`, {
      method: "GET",
      headers: buildH5Headers(baseUrl, token, referer, false),
    });
    if (!resp.ok) return [];
    const root = await resp.json();
    return parseCaptions(root && root.data ? root.data.captions : []);
  } catch {
    return [];
  }
}

async function searchH5Candidates(baseUrl, token, cleanQuery, isTv) {
  const desiredType = isTv ? 2 : 1;
  const typesToTry = desiredType === 0 ? [0] : [desiredType, 0];
  for (const subjectType of typesToTry) {
    try {
      const resp = await fetch(`${baseUrl}/wefeed-h5api-bff/subject/search`, {
        method: "POST",
        headers: buildH5Headers(baseUrl, token, `${baseUrl}/`, true),
        body: JSON.stringify({ keyword: cleanQuery, page: 1, perPage: 12, subjectType }),
      });
      if (!resp.ok) continue;
      const root = await resp.json();
      if (!root || root.code !== 0 || !root.data || !Array.isArray(root.data.items)) continue;
      const out = [];
      for (const item of root.data.items) {
        if (!item || item.hasResource === false) continue;
        if (!item.subjectId || !item.detailPath || !item.title) continue;
        out.push({
          subjectId: String(item.subjectId),
          detailPath: String(item.detailPath),
          title: String(item.title),
          season: Number(item.season || 0),
          subjectType: Number(item.subjectType || 0),
          durationSeconds: Number(item.duration || 0),
        });
      }
      if (out.length > 0) return out;
    } catch {
      // try next type
    }
  }

  for (const pathPrefix of ["/web/searchResult", "/newWeb/searchResult"]) {
    try {
      const resp = await fetch(
        `${baseUrl}${pathPrefix}?keyword=${encodeURIComponent(cleanQuery)}`,
        {
          method: "GET",
          headers: {
            Accept: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "User-Agent": H5_UA,
            "x-client-info": H5_CLIENT_INFO,
          },
        }
      );
      if (!resp.ok) continue;
      const data = extractNuxtArray(await resp.text());
      if (!data) continue;
      const out = [];
      for (const item of data) {
        if (!item || typeof item !== "object" || Array.isArray(item)) continue;
        if (item.subjectId != null && item.detailPath != null) {
          const subjectId = readNuxtVal(data, item, "subjectId");
          const detailPath = readNuxtVal(data, item, "detailPath");
          if (!subjectId || !detailPath) continue;
          out.push({
            subjectId,
            detailPath,
            title: readNuxtVal(data, item, "title"),
            season: Number(readNuxtVal(data, item, "season") || 0),
            subjectType: Number(readNuxtVal(data, item, "subjectType") || 0),
            fallbackSubjectId: readNuxtVal(data, item, "fallbackSubjectId"),
            fallbackDetailPath: readNuxtVal(data, item, "fallbackDetailPath"),
            durationSeconds: 0,
          });
        }
      }
      if (out.length > 0) return out;
    } catch {
      // fallback next
    }
  }
  return [];
}

async function fetchH5CandidatePlayAndDownloads(
  baseUrl,
  hostCrypto,
  token,
  candidate,
  isTv,
  se,
  ep,
  language,
  audioLangs
) {
  let activeSubjectId = candidate.subjectId;
  let activeDetailPath = candidate.detailPath;
  const referer =
    `${baseUrl}/movies/${activeDetailPath}?id=${encodeURIComponent(activeSubjectId)}` +
    `&type=${encodeURIComponent("/movie/detail")}` +
    (isTv ? `&detailSe=${se}&detailEp=${ep}` : "") +
    "&lang=en";

  const dlQs =
    `subjectId=${encodeURIComponent(activeSubjectId)}` +
    `&detailPath=${encodeURIComponent(activeDetailPath)}` +
    `&se=${isTv ? se : 0}&ep=${isTv ? ep : 0}`;

  const [v2Primary, dlResp] = await Promise.all([
    fetchPlayV2Json(
      baseUrl,
      hostCrypto,
      activeSubjectId,
      activeDetailPath,
      referer,
      isTv ? se : null,
      isTv ? ep : null
    ),
    fetch(`${baseUrl}/wefeed-h5api-bff/subject/download?${dlQs}`, {
      method: "GET",
      headers: buildH5Headers(baseUrl, token, referer, false),
    }).catch(() => null),
  ]);

  let playV2Obj = v2Primary;
  if (!hasPlayableV2Sources(playV2Obj.data, candidate.durationSeconds) &&
    (candidate.fallbackSubjectId || candidate.fallbackDetailPath)) {
    const fbSid = candidate.fallbackSubjectId || candidate.subjectId;
    const fbDp = candidate.fallbackDetailPath || candidate.detailPath;
    const fbRef =
      `${baseUrl}/movies/${fbDp}?id=${encodeURIComponent(fbSid)}` +
      `&type=${encodeURIComponent("/movie/detail")}` +
      (isTv ? `&detailSe=${se}&detailEp=${ep}` : "") +
      "&lang=en";
    const fbRes = await fetchPlayV2Json(
      baseUrl,
      hostCrypto,
      fbSid,
      fbDp,
      fbRef,
      isTv ? se : null,
      isTv ? ep : null
    );
    if (hasPlayableV2Sources(fbRes.data, candidate.durationSeconds)) {
      activeSubjectId = fbSid;
      activeDetailPath = fbDp;
      playV2Obj = fbRes;
    }
  }

  if (!hasPlayableV2Sources(playV2Obj.data, candidate.durationSeconds) && isTv) {
    const cleanRes = await fetchPlayV2Json(
      baseUrl,
      hostCrypto,
      candidate.subjectId,
      candidate.detailPath,
      referer,
      null,
      null
    );
    if (hasPlayableV2Sources(cleanRes.data, candidate.durationSeconds)) {
      activeSubjectId = candidate.subjectId;
      activeDetailPath = candidate.detailPath;
      playV2Obj = cleanRes;
    }
  }

  let dlCaptions = [];
  const dlStreams = [];
  if (dlResp && dlResp.ok) {
    try {
      const dlRoot = await dlResp.json();
      if (dlRoot && dlRoot.code === 0 && dlRoot.data) {
        dlCaptions = parseCaptions(dlRoot.data.captions);
        const downloads = Array.isArray(dlRoot.data.downloads) ? dlRoot.data.downloads : [];
        for (const dl of downloads) {
          if (!dl || dl.vipLocked === true) continue;
          const url = String(dl.url || "").trim();
          if (!/^https?:\/\//i.test(url)) continue;
          if (isPreviewOrTrapClip(url, dl.duration, candidate.durationSeconds)) continue;
          const resNum = Number(dl.resolution || 0);
          const qualityBadge = resolveActualQualityBadge(url, resNum > 0 ? `${resNum}p` : "");
          const fmt = detectMediaFormat(url, dl.format);
          dlStreams.push({
            url,
            headers: { "User-Agent": H5_UA, Referer: `${baseUrl}/`, Origin: baseUrl },
            mediaType: fmt.mediaType,
            mimeType: fmt.mimeType,
            title: candidate.title,
            subtitles: dlCaptions,
            serverName: `${language} ${qualityBadge}`.trim(),
            qualityBadge,
            audioInfo: language,
            audioLanguages: audioLangs,
            isMultiAudio: false,
            isDirectFile: fmt.isDirectFile,
            stripDefaultReferer: false,
          });
        }
      }
    } catch {
      // ignore
    }
  }

  const v2Streams = [];
  const v2Data = playV2Obj.data;
  if (v2Data) {
    const rawSources = [
      ...(Array.isArray(v2Data.streams) ? v2Data.streams : []),
      ...(Array.isArray(v2Data.hls) ? v2Data.hls : []),
      ...(Array.isArray(v2Data.dash) ? v2Data.dash : []),
    ].filter((s) => s && !s.vipLocked && s.url && !isPreviewOrTrapClip(s.url, s.duration, candidate.durationSeconds));

    let cachedSubs = dlCaptions;
    if (cachedSubs.length === 0 && rawSources.length > 0) {
      const capSrc = rawSources.find((s) => s.id && s.format);
      if (capSrc) {
        cachedSubs = await fetchH5Captions(
          baseUrl,
          token,
          activeSubjectId,
          activeDetailPath,
          String(capSrc.id),
          String(capSrc.format),
          referer
        );
      }
    }

    for (const s of rawSources) {
      const url = String(s.url || "").trim();
      if (!/^https?:\/\//i.test(url)) continue;
      const fmtStr = String(s.format || "").toUpperCase();
      const resolutions = String(s.resolutions || "");
      const qualityBadge = resolveActualQualityBadge(url, resolutions);
      const cleanLabel = resolveCleanServerResolution(url, resolutions, fmtStr);
      const fmt = detectMediaFormat(url, fmtStr);
      const headers = { "User-Agent": H5_UA, Referer: `${baseUrl}/`, Origin: baseUrl };
      const signKey = String(s.signHeaderKey || "").trim();
      const signVal = String(s.signCookie || "").trim();
      let cookie = null;
      if (signKey && signVal && HEADER_TOKEN_REGEX.test(signKey)) {
        headers[signKey] = signVal;
      } else if (signVal) {
        headers.Cookie = signVal;
        cookie = signVal;
      }
      v2Streams.push({
        url,
        headers,
        cookie,
        mediaType: fmt.mediaType,
        mimeType: fmt.mimeType,
        title: candidate.title,
        subtitles: cachedSubs,
        serverName: `${language} ${cleanLabel}`.trim(),
        qualityBadge,
        audioInfo: language,
        audioLanguages: audioLangs,
        isMultiAudio: false,
        isDirectFile: fmt.isDirectFile,
        stripDefaultReferer: false,
      });
    }
  }

  return {
    streams: [...dlStreams, ...v2Streams],
    stopH5: Boolean(playV2Obj.forbidden && dlStreams.length === 0),
  };
}

async function mobileSignedRequest(hostCrypto, hostIdxRef, tokenRef, method, endpoint, params, bodyObj) {
  const startIdx = hostIdxRef.value % MOBILE_HOSTS.length;
  let lastStatus = 0;
  let lastJson = null;

  for (let offset = 0; offset < MOBILE_HOSTS.length; offset++) {
    const idx = (startIdx + offset) % MOBILE_HOSTS.length;
    const baseUrl = MOBILE_HOSTS[idx];
    const host = baseUrl.replace(/^https?:\/\//, "").split("/")[0];
    const allParams = Object.assign({ host }, params || {});
    const sortedKeys = Object.keys(allParams).sort();
    const qsRaw = sortedKeys.map((k) => `${k}=${allParams[k]}`).join("&");
    const qsEnc = sortedKeys
      .map((k) => `${encodeURIComponent(k)}=${encodeURIComponent(String(allParams[k]))}`)
      .join("&");

    const tsMs = Date.now();
    const tsStr = String(tsMs);
    const revTs = tsStr.split("").reverse().join("");
    const clientToken = `${tsStr},${await hostCrypto.md5(revTs, { outputEncoding: "hex" })}`;
    const suffix = String(tsMs % 1000).padStart(3, "0");
    const stamp = `${Math.floor(tsMs / 1000)}${suffix}000456`;
    const clientBuild = `${stamp}.${await hostCrypto.md5(`${STOCK_CERT_SHA256}oneroom${stamp}`, {
      outputEncoding: "hex",
    })}`;
    const clientInfo = JSON.stringify({
      package_name: MOBILE_PACKAGE,
      version_name: MOBILE_VERSION_NAME,
      version_code: MOBILE_VERSION_CODE,
      os: "android",
      os_version: "13",
      install_ch: "ps",
      device_id: "0123456789abcdef0123456789abcdef",
      install_store: "ps",
      gaid: "00000000-0000-0000-0000-000000000000",
      brand: "Redmi",
      model: "23078RKD5C",
      system_language: "en",
      net: "NETWORK_WIFI",
      region: "IN",
      timezone: "Asia/Kolkata",
      sp_code: "40401",
      "X-Play-Mode": "2",
      "X-Client-Build": clientBuild,
    });

    const bodyStr = bodyObj ? JSON.stringify(bodyObj) : "";
    const bodyMd5 = bodyStr
      ? await hostCrypto.md5(bodyStr.slice(0, 102400), { outputEncoding: "hex" })
      : "";
    const contentLength = bodyStr ? String(bodyStr.length) : "";
    const resource = qsRaw ? `${endpoint}?${qsRaw}` : endpoint;
    const canonical = [
      method.toUpperCase(),
      "application/json",
      "application/json;charset=UTF-8",
      contentLength,
      tsStr,
      bodyMd5,
      resource,
    ].join("\n");

    const sigB64 = await hostCrypto.hmacMd5(canonical, GATEWAY_SECRET_B64, {
      keyEncoding: "base64",
      outputEncoding: "base64",
    });

    const hdrs = {
      "User-Agent": MOBILE_UA,
      Accept: "application/json",
      "Content-Type": "application/json;charset=UTF-8",
      "X-M-Version": MOBILE_VERSION_NAME,
      Referer: `${baseUrl}/`,
      "X-Sign-Version": "2.0",
      "X-Client-Token": clientToken,
      "X-Client-Build": clientBuild,
      "X-Client-Info": clientInfo,
      "X-Client-Status": "0",
      "X-Play-Mode": "2",
      appid: MOBILE_APP_ID,
      region: "IN",
      lang: "en",
      os: "android",
      "X-Timestamp": tsStr,
      "x-tr-signature": `${tsStr}|2|${sigB64}`,
    };
    if (tokenRef.value) hdrs.Authorization = `Bearer ${tokenRef.value}`;

    const reqInit = { method: method.toUpperCase(), headers: hdrs };
    if (reqInit.method === "POST") reqInit.body = bodyStr;

    try {
      const resp = await fetch(`${baseUrl}${endpoint}?${qsEnc}`, reqInit);
      const xUsers = findHeaders(resp.rawHeaders, "x-user");
      for (const raw of xUsers) {
        try {
          const parsed = JSON.parse(raw);
          if (parsed && parsed.token) tokenRef.value = String(parsed.token);
        } catch {
          // ignore
        }
      }
      lastStatus = resp.status;
      try {
        lastJson = await resp.json();
      } catch {
        lastJson = null;
      }
      if (resp.status === 401 || resp.status === 403 || resp.status === 429 || resp.status >= 500) {
        hostIdxRef.value = (idx + 1) % MOBILE_HOSTS.length;
        continue;
      }
      hostIdxRef.value = idx;
      return { status: resp.status, json: lastJson };
    } catch {
      hostIdxRef.value = (idx + 1) % MOBILE_HOSTS.length;
    }
  }
  return { status: lastStatus, json: lastJson };
}

async function extractViaMobileBff(hostCrypto, cleanQuery, isTv, targetSeason, targetEpisode) {
  const hostIdxRef = { value: 0 };
  const tokenRef = { value: "" };

  const loginRes = await mobileSignedRequest(
    hostCrypto,
    hostIdxRef,
    tokenRef,
    "POST",
    "/wefeed-mobile-bff/user-api/visitor-login",
    {},
    {}
  );
  if (loginRes.status === 200 && loginRes.json && loginRes.json.code === 0 && loginRes.json.data) {
    tokenRef.value = String(loginRes.json.data.token || "");
  }
  if (!tokenRef.value) return [];

  let rawSubjects = [];
  for (const subjectType of isTv ? [2, 0] : [1, 0]) {
    const sRes = await mobileSignedRequest(
      hostCrypto,
      hostIdxRef,
      tokenRef,
      "POST",
      "/wefeed-mobile-bff/subject-api/search/v2",
      {},
      { keyword: cleanQuery, page: 1, perPage: 15, subjectType }
    );
    const results =
      sRes.status === 200 && sRes.json && sRes.json.code === 0 && sRes.json.data
        ? sRes.json.data.results
        : null;
    if (Array.isArray(results)) {
      for (const r of results) {
        if (!r || !Array.isArray(r.subjects)) continue;
        for (const sub of r.subjects) {
          if (!sub || sub.hasResource === false || !sub.subjectId || !sub.title) continue;
          rawSubjects.push({
            subjectId: String(sub.subjectId),
            title: String(sub.title),
            subjectType: Number(sub.subjectType || 0),
            season: Number(sub.season || 0),
            durationSeconds: Number(sub.durationSeconds || 0),
          });
        }
      }
    }
    if (rawSubjects.length > 0) break;
  }

  const ranked = scoreCandidates(rawSubjects, cleanQuery, isTv, targetSeason);
  for (const candidate of ranked.slice(0, 3)) {
    const se = isTv ? (targetSeason > 0 ? targetSeason : candidate.season || 1) : 0;
    const ep = isTv ? (targetEpisode > 0 ? targetEpisode : 1) : 0;
    const resParams = {
      subjectId: candidate.subjectId,
      page: "1",
      perPage: "15",
      all: "0",
      startPosition: "1",
      endPosition: "1",
      pagerMode: "2",
      resolution: "0",
    };
    const playParams = { subjectId: candidate.subjectId };
    if (isTv) {
      resParams.se = String(se);
      resParams.epFrom = String(ep);
      resParams.epTo = String(ep);
      playParams.se = String(se);
      playParams.ep = String(ep);
    }

    const [resResp, playResp] = await Promise.all([
      mobileSignedRequest(hostCrypto, hostIdxRef, tokenRef, "GET", "/wefeed-mobile-bff/subject-api/resource/v2", resParams, null),
      mobileSignedRequest(hostCrypto, hostIdxRef, tokenRef, "GET", "/wefeed-mobile-bff/subject-api/play-info/v2", playParams, null),
    ]);

    const language = /hindi/i.test(candidate.title) ? "Hindi" : "Original Audio";
    const audioLangs = language === "Hindi" ? ["hi"] : ["en"];
    const streams = [];
    const inlineSubs = [];
    let firstResourceId = "";

    const resList =
      resResp.json && resResp.json.code === 0 && resResp.json.data && Array.isArray(resResp.json.data.list)
        ? resResp.json.data.list
        : [];
    for (const item of resList) {
      if (!item || typeof item !== "object") continue;
      const rid = String(item.resourceId || "");
      if (!firstResourceId && rid && rid !== "0") firstResourceId = rid;
      inlineSubs.push(...parseCaptions(item.extCaptions));

      const link = String(item.resourceLink || "").trim();
      if (!/^https?:\/\//i.test(link)) continue;
      if (isPreviewOrTrapClip(link, item.duration, candidate.durationSeconds)) continue;

      const resNum = Number(item.resolution || 0);
      const qualityBadge = resolveActualQualityBadge(link, resNum > 0 ? `${resNum}p` : "");
      const fmt = detectMediaFormat(link, "");
      streams.push({
        url: link,
        headers: { "User-Agent": PLAYER_UA },
        mediaType: fmt.mediaType,
        mimeType: fmt.mimeType,
        title: candidate.title,
        subtitles: [],
        serverName: `${language} ${qualityBadge}`.trim(),
        qualityBadge,
        audioInfo: language,
        audioLanguages: audioLangs,
        isMultiAudio: false,
        isDirectFile: fmt.isDirectFile,
        stripDefaultReferer: true,
      });
    }

    const playData =
      playResp.json && playResp.json.code === 0 && playResp.json.data ? playResp.json.data : null;
    const playSubs = playData ? parseCaptions(playData.subTitleList) : [];
    const playStreams = playData && Array.isArray(playData.streams) ? playData.streams : [];
    for (const ps of playStreams) {
      if (!ps || typeof ps !== "object") continue;
      const url = String(ps.url || "").trim();
      if (!/^https?:\/\//i.test(url)) continue;
      if (isPreviewOrTrapClip(url, ps.duration, candidate.durationSeconds)) continue;

      const resolutions = String(ps.resolutions || "");
      const format = String(ps.format || "").toUpperCase();
      const qualityBadge = resolveActualQualityBadge(url, resolutions);
      const cleanLabel = resolveCleanServerResolution(url, resolutions, format);
      const fmt = detectMediaFormat(url, format);

      const signCookie = String(ps.signCookie || "");
      const signHeaderKey = String(ps.signHeaderKey || "");
      const headers = { "User-Agent": PLAYER_UA };
      let cookie = null;
      if (signHeaderKey && signCookie && HEADER_TOKEN_REGEX.test(signHeaderKey)) {
        headers[signHeaderKey] = signCookie;
      } else if (signCookie) {
        headers.Cookie = signCookie;
        cookie = signCookie;
      }

      streams.push({
        url,
        headers,
        cookie,
        mediaType: fmt.mediaType,
        mimeType: fmt.mimeType,
        title: candidate.title,
        subtitles: [],
        serverName: `${language} ${cleanLabel}`.trim(),
        qualityBadge,
        audioInfo: language,
        audioLanguages: audioLangs,
        isMultiAudio: false,
        isDirectFile: fmt.isDirectFile,
        stripDefaultReferer: true,
      });
    }

    if (streams.length === 0) continue;

    let extSubs = [];
    if (firstResourceId) {
      const capResp = await mobileSignedRequest(
        hostCrypto,
        hostIdxRef,
        tokenRef,
        "GET",
        "/wefeed-mobile-bff/subject-api/get-ext-captions",
        { subjectId: candidate.subjectId, resourceId: firstResourceId, episode: String(ep) },
        null
      );
      if (capResp.json && capResp.json.code === 0 && capResp.json.data) {
        extSubs = parseCaptions(capResp.json.data.extCaptions);
      }
    }

    const mergedSubs = [];
    const seenSubUrls = new Set();
    for (const s of [...inlineSubs, ...playSubs, ...extSubs]) {
      if (seenSubUrls.add(s.url)) mergedSubs.push(s);
    }

    if (mergedSubs.length > 0) {
      for (const st of streams) st.subtitles = mergedSubs;
    }
    return streams;
  }

  return [];
}

exports.extractStreams = async function extractStreams(args) {
  const title = String(args?.title || "").trim();
  if (!title) return [];

  const hostCrypto = args?.providerContext?.hostCrypto;
  if (!hostCrypto) {
    throw new Error("hostCrypto unavailable in sandbox context");
  }

  const isTv = Boolean(args?.isTv);
  const season = Number(args?.season || 1);
  const episode = Number(args?.episode || 1);
  const cleanQuery = title
    .replace(/[:\-–_]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  const baseUrl = String(args?.baseUrl || DEFAULT_H5_BASE).replace(/\/+$/, "") || DEFAULT_H5_BASE;

  let collected = [];
  const token = await fetchH5Token(baseUrl, hostCrypto);
  const h5Raw = await searchH5Candidates(baseUrl, token, cleanQuery, isTv);
  const h5Ranked = scoreCandidates(h5Raw, cleanQuery, isTv, season);

  for (const candidate of h5Ranked.slice(0, 3)) {
    const language = /hindi/i.test(candidate.title) ? "Hindi" : "Original Audio";
    const audioLangs = language === "Hindi" ? ["hi"] : ["en"];
    const targetSeason = season > 0 ? season : candidate.season || 1;
    const targetEpisode = episode > 0 ? episode : 1;
    const res = await fetchH5CandidatePlayAndDownloads(
      baseUrl,
      hostCrypto,
      token,
      candidate,
      isTv,
      targetSeason,
      targetEpisode,
      language,
      audioLangs
    );
    if (res.streams.length > 0) {
      collected = [...collected, ...res.streams];
    }
    if (res.stopH5) break;
    const hasHd = collected.some((st) => qualityRank(st.qualityBadge) >= 4);
    const hasHindi = collected.some((st) => Array.isArray(st.audioLanguages) && st.audioLanguages.includes("hi"));
    const hasOrig = collected.some((st) => Array.isArray(st.audioLanguages) && !st.audioLanguages.includes("hi"));
    if (hasHd && ((hasHindi && hasOrig) || h5Ranked.length <= 1)) {
      break;
    }
  }

  const hasHdOrBetter = collected.some((st) => qualityRank(st.qualityBadge) >= 3);
  if (!hasHdOrBetter) {
    const mobileStreams = await extractViaMobileBff(hostCrypto, cleanQuery, isTv, season, episode);
    if (mobileStreams.length > 0) {
      collected = [...collected, ...mobileStreams];
    }
  }

  const seenUrls = new Set();
  const deduped = [];
  for (const st of collected) {
    if (st && st.url && !seenUrls.has(st.url)) {
      seenUrls.add(st.url);
      deduped.push(st);
    }
  }

  deduped.sort((a, b) => {
    const qDiff = qualityRank(b.qualityBadge) - qualityRank(a.qualityBadge);
    if (qDiff !== 0) return qDiff;
    return Number(Boolean(b.isDirectFile)) - Number(Boolean(a.isDirectFile));
  });

  return deduped;
};
