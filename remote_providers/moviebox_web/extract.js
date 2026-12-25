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
  if (lower.includes("/preview/")) return true;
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
        // ignore parse error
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
  if (token) {
    hdrs.Authorization = `Bearer ${token}`;
  }
  if (includeJsonCt) {
    hdrs["Content-Type"] = "application/json; charset=utf-8";
  }
  return hdrs;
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

async function fetchH5Downloads(baseUrl, token, candidate, isTv, se, ep, language, audioLangs) {
  const qs =
    `subjectId=${encodeURIComponent(candidate.subjectId)}` +
    `&detailPath=${encodeURIComponent(candidate.detailPath)}` +
    `&se=${isTv ? se : 0}&ep=${isTv ? ep : 0}`;
  const referer =
    `${baseUrl}/movies/${candidate.detailPath}?id=${encodeURIComponent(candidate.subjectId)}` +
    `&type=${encodeURIComponent("/movie/detail")}` +
    (isTv ? `&detailSe=${se}&detailEp=${ep}` : "") +
    "&lang=en";

  try {
    const resp = await fetch(`${baseUrl}/wefeed-h5api-bff/subject/download?${qs}`, {
      method: "GET",
      headers: buildH5Headers(baseUrl, token, referer, false),
    });
    if (!resp.ok) return [];
    const root = await resp.json();
    if (!root || root.code !== 0 || !root.data) return [];

    const captions = parseCaptions(root.data.captions);
    const downloads = Array.isArray(root.data.downloads) ? root.data.downloads : [];
    const streams = [];
    for (const dl of downloads) {
      if (!dl || dl.vipLocked === true) continue;
      const url = String(dl.url || "").trim();
      if (!/^https?:\/\//i.test(url)) continue;
      if (isPreviewOrTrapClip(url, dl.duration, candidate.durationSeconds)) continue;

      const resNum = Number(dl.resolution || 0);
      const declared = resNum > 0 ? `${resNum}p` : "";
      const qualityBadge = resolveActualQualityBadge(url, declared);
      const fmt = detectMediaFormat(url, dl.format);
      streams.push({
        url,
        headers: {
          "User-Agent": H5_UA,
          Referer: `${baseUrl}/`,
          Origin: baseUrl,
        },
        mediaType: fmt.mediaType,
        mimeType: fmt.mimeType,
        title: candidate.title,
        subtitles: captions,
        serverName: `${language} ${qualityBadge}`.trim(),
        qualityBadge,
        audioInfo: language,
        audioLanguages: audioLangs,
        isMultiAudio: false,
        isDirectFile: fmt.isDirectFile,
        stripDefaultReferer: false,
      });
    }
    return streams;
  } catch {
    return [];
  }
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
    if (tokenRef.value) {
      hdrs.Authorization = `Bearer ${tokenRef.value}`;
    }

    const reqInit = { method: method.toUpperCase(), headers: hdrs };
    if (reqInit.method === "POST") {
      reqInit.body = bodyStr;
    }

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
      mobileSignedRequest(
        hostCrypto,
        hostIdxRef,
        tokenRef,
        "GET",
        "/wefeed-mobile-bff/subject-api/resource/v2",
        resParams,
        null
      ),
      mobileSignedRequest(
        hostCrypto,
        hostIdxRef,
        tokenRef,
        "GET",
        "/wefeed-mobile-bff/subject-api/play-info/v2",
        playParams,
        null
      ),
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
    const dlStreams = await fetchH5Downloads(
      baseUrl,
      token,
      candidate,
      isTv,
      targetSeason,
      targetEpisode,
      language,
      audioLangs
    );
    if (dlStreams.length > 0) {
      collected = dlStreams;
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
