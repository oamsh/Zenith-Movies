"use strict";

const DEFAULT_API_BASE = "https://h5-api.aoneroom.com/wefeed-h5api-bff";
const DEFAULT_HOST = "mzfi.me";
const DESKTOP_UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

const STOPWORDS = new Set(["the", "and", "of", "in", "on", "at", "to", "for", "an"]);
const DUB_HINT_REGEX =
  /hindi|dub|tamil|telugu|malayalam|kannada|bengali|marathi|punjabi|multi|dual|latino|spanish|french|arabic|russian/i;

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

async function fetchSessionToken(apiBase, host, hostCrypto) {
  const epochSec = Math.floor(Date.now() / 1000);
  const rev = String(epochSec).split("").reverse().join("");
  const hex = await hostCrypto.md5(rev, { outputEncoding: "hex" });
  const clientToken = `${epochSec},${hex}`;

  const endpoints = ["/country-code", "/vip/brief-info", `/home?host=${encodeURIComponent(host)}`];
  for (const ep of endpoints) {
    try {
      const resp = await fetch(`${apiBase}${ep}`, {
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
      if (!resp.ok) continue;
      const tok = parseTokenFromResponse(resp.rawHeaders);
      if (tok) return tok;
    } catch {
      // try next
    }
  }
  return "";
}

async function searchSubjects(apiBase, host, tokenState, query, hostCrypto) {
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
        tokenState.token = await fetchSessionToken(apiBase, host, hostCrypto);
        if (!tokenState.token) return [];
        continue;
      }
      return [];
    } catch {
      return [];
    }
  }
  return [];
}

async function fetchCandidateStreams(apiBase, host, tokenState, cand, mediaTitle, releaseYear, isTv, season, episode, hostCrypto) {
  const se = isTv ? Math.max(1, Number(season || 1)) : 0;
  const ep = isTv ? Math.max(1, Number(episode || 1)) : 0;
  const dp = cand.detailPath ? `&detailPath=${encodeURIComponent(cand.detailPath)}` : "";
  const playUrl = `${apiBase}/subject/play?subjectId=${encodeURIComponent(cand.subjectId)}&se=${se}&ep=${ep}${dp}`;
  const dlUrl = `${apiBase}/subject/download?subjectId=${encodeURIComponent(cand.subjectId)}&se=${se}&ep=${ep}${dp}`;
  const referer = `https://${host}/spa/videoPlayPage/movies/${cand.detailPath || "item"}?id=${encodeURIComponent(cand.subjectId)}&type=/movie/detail`;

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
          tokenState.token = await fetchSessionToken(apiBase, host, hostCrypto);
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

  const [playRoot, dlRoot] = await Promise.all([executeGet(playUrl), executeGet(dlUrl)]);

  const playbackHeaders = { "User-Agent": "libmpv", Referer: `https://${host}/` };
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

  const epTag = isTv ? `S${String(se).padStart(2, "0")}E${String(ep).padStart(2, "0")}` : "";
  const labelBase = isTv ? `${mediaTitle} ${epTag}` : `${mediaTitle} (${releaseYear || ""})`;
  const audioText = `${cand.title} ${cand.corner || ""}`;
  const langs = detectLanguages(audioText);
  const isMulti = langs.length > 1 || /\b(multi|dual)\b/i.test(audioText);
  const audioBadge = buildAudioBadge(langs, audioText);

  const streams = [];
  const seenUrls = new Set();

  function appendStream(url, resolution, serverLabel, mediaType, mimeType) {
    if (!/^https?:\/\//i.test(url) || seenUrls.has(url)) return;
    seenUrls.add(url);
    const quality = resolution >= 2160 ? "4K" : resolution > 0 ? `${resolution}p` : "Auto";
    streams.push({
      url,
      headers: playbackHeaders,
      mediaType,
      mimeType,
      title: `${labelBase} ${cand.title} [${quality}]`,
      subtitles,
      serverName: `${serverLabel} ${quality}`,
      qualityBadge: quality,
      audioInfo: audioBadge,
      audioLanguages: langs,
      isMultiAudio: isMulti,
      isDirectFile: mediaType === "PROGRESSIVE",
      stripDefaultReferer: true,
    });
  }

  const playData = playRoot && playRoot.data ? playRoot.data : null;
  if (playData) {
    const pStreams = Array.isArray(playData.streams) ? [...playData.streams] : [];
    pStreams.sort((a, b) => parseResolutionInt(b?.resolutions) - parseResolutionInt(a?.resolutions));
    for (const obj of pStreams) {
      if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
      appendStream(
        String(obj.url).trim(),
        parseResolutionInt(obj.resolutions),
        "StreamHub",
        "PROGRESSIVE",
        "video/mp4"
      );
    }

    if (streams.length === 0) {
      const hls = Array.isArray(playData.hls) ? [...playData.hls] : [];
      hls.sort(
        (a, b) =>
          parseResolutionInt(b?.resolutions ?? b?.resolution) -
          parseResolutionInt(a?.resolutions ?? a?.resolution)
      );
      for (const obj of hls) {
        if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
        appendStream(
          String(obj.url).trim(),
          parseResolutionInt(obj.resolutions ?? obj.resolution),
          "StreamHub",
          "HLS",
          "application/vnd.apple.mpegurl"
        );
      }

      const dash = Array.isArray(playData.dash) ? [...playData.dash] : [];
      dash.sort(
        (a, b) =>
          parseResolutionInt(b?.resolutions ?? b?.resolution) -
          parseResolutionInt(a?.resolutions ?? a?.resolution)
      );
      for (const obj of dash) {
        if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
        appendStream(
          String(obj.url).trim(),
          parseResolutionInt(obj.resolutions ?? obj.resolution),
          "StreamHub",
          "DASH",
          "application/dash+xml"
        );
      }
    }
  }

  const dls = dlRoot && dlRoot.data && Array.isArray(dlRoot.data.downloads) ? [...dlRoot.data.downloads] : [];
  dls.sort((a, b) => parseResolutionInt(b?.resolution) - parseResolutionInt(a?.resolution));
  for (const obj of dls) {
    if (!isPlayableJsonSource(obj, cand.durationSeconds)) continue;
    appendStream(
      String(obj.url).trim(),
      parseResolutionInt(obj.resolution),
      "Fast-DL",
      "PROGRESSIVE",
      "video/mp4"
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

  const token = await fetchSessionToken(apiBase, host, hostCrypto);
  if (!token) return [];
  const tokenState = { token };

  let selected = [];
  for (const query of buildSearchQueries(title)) {
    const items = await searchSubjects(apiBase, host, tokenState, query, hostCrypto);
    selected = selectBestCandidates(items, title, year, isTv, season);
    if (selected.length > 0) break;
  }
  if (selected.length === 0) return [];

  const nested = await Promise.all(
    selected.map((cand) =>
      fetchCandidateStreams(apiBase, host, tokenState, cand, title, year, isTv, season, episode, hostCrypto)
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
  return out;
};
