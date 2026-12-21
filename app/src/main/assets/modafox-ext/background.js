(function () {
  var NATIVE = "modafoxBg";
  var cfg = { media: false };
  var reg = null;
  var port = null;
  var bundled = false;
  var releaseFirstLoad;
  var firstBundle = new Promise(function (resolve) { releaseFirstLoad = resolve; });
  function finishFirstBundle() {
    if (bundled) return;
    bundled = true;
    releaseFirstLoad();
    try { browser.webRequest.onBeforeRequest.removeListener(decide); } catch (e) {}
  }
  setTimeout(finishFirstBundle, 3000);
  var typeMap = {
    main_frame: "document", sub_frame: "sub_frame", stylesheet: "stylesheet", script: "script",
    image: "image", imageset: "image", font: "font", object: "object", object_subrequest: "object",
    xmlhttprequest: "xhr", xhr: "xhr", fetch: "xhr", ping: "xhr", beacon: "xhr", csp_report: "other",
    media: "media", websocket: "websocket", speculative: "other", web_manifest: "other", other: "other"
  };
  var MEDIA_FILTER = {
    urls: ["<all_urls>"],
    types: ["media", "xmlhttprequest", "other", "object", "sub_frame"]
  };
  var adFrameHints = [
    "doubleclick", "googlesyndication", "googleadservices", "adservice", "adsystem", "adnxs", "taboola", "outbrain",
    "popads", "popcash", "propeller", "exoclick", "juicyads", "trafficjunky", "adsterra", "clickadu", "hilltopads",
    "revcontent", "mgid", "criteo", "pubmatic", "rubiconproject", "amazon-adsystem", "adform", "smartadserver", "openx"
  ];
  var directMediaPath = /\.(mp4|m4v|webm|mkv|mov|ogv|3gp|3g2|avi|flv|f4v|wmv|mp3|m4a|aac|wav|flac|ogg|oga|opus|wma|weba|vtt|srt|ttml|dfxp|ass|ssa|m3u8|mpd)$/i;
  var segmentPath = /\.(ts|m4s|cmfv|cmfa)$/i;
  var segmentTypes = { "video/mp2t": 1, "video/vnd.dlna.mpeg-tts": 1, "video/iso.segment": 1, "audio/iso.segment": 1 };
  var nonMediaTypes = /^(text\/(html|css|javascript|ecmascript)|application\/(json|[\w.+-]+\+json|javascript|x-javascript|ecmascript|wasm|x-protobuf|grpc|xhtml\+xml)|image\/|font\/|application\/(font|x-font))/;
  var MIN_CAPTURE_BYTES = 24;
  var MAX_PENDING_CAPTURES = 512;
  var pendingCaptures = new Map();
  var mediaListenersActive = false;

  function send(msg) {
    try { return browser.runtime.sendNativeMessage(NATIVE, msg); } catch (e) { return Promise.reject(e); }
  }

  function pageUrlOf(d) {
    if (d.frameAncestors && d.frameAncestors.length) return d.frameAncestors[d.frameAncestors.length - 1].url;
    return d.documentUrl || d.originUrl || "";
  }

  function isHttp(u) {
    return u.indexOf("http://") === 0 || u.indexOf("https://") === 0;
  }

  function parse(u) {
    try { return new URL(u); } catch (e) { return null; }
  }

  function adHost(host) {
    var dotted = "." + host;
    for (var i = 0; i < adFrameHints.length; i++) {
      if (dotted.indexOf("." + adFrameHints[i]) !== -1) return true;
    }
    return false;
  }

  function decide(d) {
    if (!bundled && d.type === "main_frame") return firstBundle.then(function () { return {}; });
    return {};
  }

  var regChain = Promise.resolve();
  var coldSeeded = false;
  function seedColdTabs(code) {
    if (coldSeeded) return;
    coldSeeded = true;
    try {
      browser.tabs.query({ url: ["http://*/*", "https://*/*"] }).then(function (tabs) {
        for (var i = 0; i < tabs.length; i++) {
          browser.tabs.executeScript(tabs[i].id, {
            code: code,
            allFrames: true,
            runAt: "document_idle"
          }).catch(function () {});
        }
      }).catch(function () {});
    } catch (e) {}
  }
  function registerBundle(code) {
    regChain = regChain.then(function () { return swapBundle(code); });
    return regChain;
  }

  async function swapBundle(code) {
    var prev = reg;
    try {
      reg = await browser.contentScripts.register({
        matches: ["<all_urls>"],
        js: [{ code: code }],
        runAt: "document_start",
        allFrames: true,
        matchAboutBlank: true
      });
      if (prev) { try { await prev.unregister(); } catch (e) {} }
    } catch (e) {
      reg = prev;
    }
  }

  async function cookiesFor(m) {
    var out = "";
    try {
      var q = { url: m.url };
      if (m.storeId) q.storeId = m.storeId;
      var list = await browser.cookies.getAll(q);
      out = list.map(function (c) { return c.name + "=" + c.value; }).join("; ");
    } catch (e) {}
    port.postMessage({ k: "cookiesRes", id: m.id, cookie: out });
  }

  function ckUrl(c) {
    return (c.secure ? "https://" : "http://") + c.domain.replace(/^\./, "") + c.path;
  }

  async function ckGetAll(url, storeId) {
    var q = { url: url };
    if (storeId) q.storeId = storeId;
    try {
      q.partitionKey = {};
      return await browser.cookies.getAll(q);
    } catch (e) {
      delete q.partitionKey;
      return await browser.cookies.getAll(q);
    }
  }

  async function ckList(m) {
    var list = await ckGetAll(m.url, m.storeId);
    return list.map(function (c) {
      return {
        name: c.name,
        value: c.value,
        domain: c.domain,
        hostOnly: !!c.hostOnly,
        path: c.path,
        secure: !!c.secure,
        httpOnly: !!c.httpOnly,
        exp: c.expirationDate || 0,
        sameSite: c.sameSite || "",
        storeId: c.storeId || "",
        firstPartyDomain: c.firstPartyDomain || "",
        partitionKey: c.partitionKey ? JSON.stringify(c.partitionKey) : ""
      };
    });
  }

  async function ckRemove(m) {
    var list = await ckGetAll(m.url, m.storeId);
    var removed = 0;
    var failed = 0;
    for (var c of list) {
      try {
        var d = { url: ckUrl(c), name: c.name };
        if (c.storeId) d.storeId = c.storeId;
        if (c.partitionKey) d.partitionKey = c.partitionKey;
        if (c.firstPartyDomain) d.firstPartyDomain = c.firstPartyDomain;
        var r = await browser.cookies.remove(d);
        if (r) removed++; else failed++;
      } catch (e) { failed++; }
    }
    return { removed: removed, failed: failed };
  }

  async function ckSet(m) {
    var ok = 0;
    var failed = 0;
    var items = m.cookies || [];
    for (var c of items) {
      try {
        var d = {
          url: c.url,
          name: c.name,
          value: c.value,
          path: c.path || "/",
          secure: !!c.secure,
          httpOnly: !!c.httpOnly
        };
        if (c.domain && !c.hostOnly) d.domain = c.domain;
        if (c.exp > 0) d.expirationDate = c.exp;
        if (c.sameSite) d.sameSite = c.sameSite;
        if (c.firstPartyDomain) d.firstPartyDomain = c.firstPartyDomain;
        if (c.partitionKey) {
          try { d.partitionKey = typeof c.partitionKey === "string" ? JSON.parse(c.partitionKey) : c.partitionKey; } catch (pkErr) {}
        }
        var sid = c.storeId || m.storeId;
        if (sid) d.storeId = sid;
        var r = await browser.cookies.set(d);
        if (r) ok++; else failed++;
      } catch (e) { failed++; }
    }
    return { ok: ok, failed: failed };
  }

  async function ckSince(m) {
    if (!browser.browsingData) return false;
    var opts = { since: m.since || 0 };
    try {
      if (browser.browsingData.removeCookies) await browser.browsingData.removeCookies(opts);
      else await browser.browsingData.remove(opts, { cookies: true });
      return true;
    } catch (e) {
      return false;
    }
  }

  async function cookieOp(m) {
    var res = null;
    try {
      if (m.op === "list") res = await ckList(m);
      else if (m.op === "remove") res = await ckRemove(m);
      else if (m.op === "set") res = await ckSet(m);
      else if (m.op === "since") res = await ckSince(m);
    } catch (e) {}
    port.postMessage({ k: "ckRes", id: m.id, res: res });
  }

  async function installUnsigned(m) {
    var res = null;
    try {
      if (browser.modafoxAddons) res = await browser.modafoxAddons.installUnsigned(m.path);
      else res = { error: "unavailable" };
    } catch (e) {
      res = { error: String((e && e.message) || e) };
    }
    if (port) port.postMessage({ k: "unsignedRes", id: m.id, res: res });
  }

  function onNative(m) {
    if (!m) return;
    if (m.k === "bundle") {
      save("modafoxBundle", m.code);
      registerBundle(m.code).then(function () {
        finishFirstBundle();
        seedColdTabs(m.code);
        port.postMessage({ k: "bundleOk", seq: m.seq });
      });
    } else if (m.k === "cfg") {
      if (m.cfg) {
        cfg = m.cfg;
        save("modafoxCfg", JSON.stringify(m.cfg));
        syncMediaListeners(cfg.media);
      }
    } else if (m.k === "cookies") {
      cookiesFor(m);
    } else if (m.k === "ck") {
      cookieOp(m);
    } else if (m.k === "unsigned") {
      installUnsigned(m);
    } else if (m.k === "dtWatch") {
      if (m.on && typeof m.tabId === "number" && m.tabId >= 0) {
        dtTabs.set(m.tabId, { disableCache: !!m.noCache });
      } else if (typeof m.tabId === "number") {
        dtTabs.delete(m.tabId);
        dtClearTabPending(m.tabId);
      }
      syncDevToolsListeners();
    } else if (m.k === "dtCache") {
      if (dtTabs.has(m.tabId)) dtTabs.get(m.tabId).disableCache = !!m.noCache;
      syncDevToolsListeners();
    } else if (m.k === "dtAgent") {
      if (typeof m.code === "string") dtAgentCode = m.code;
    } else if (m.k === "dtInject") {
      dtInjectTab(m.tabId, m.code);
    } else if (m.k === "dtReset") {
      dtTabs.clear();
      dtPending.clear();
      syncDevToolsListeners();
    }
  }

  function save(key, value) {
    try { localStorage.setItem(key, value); } catch (e) {}
  }

  try {
    var cachedCfg = localStorage.getItem("modafoxCfg");
    if (cachedCfg) cfg = JSON.parse(cachedCfg);
    var cachedBundle = localStorage.getItem("modafoxBundle");
    if (cachedBundle) registerBundle(cachedBundle).then(finishFirstBundle);
  } catch (e) {}

  var attempts = 0;
  function connect() {
    try {
      var p = browser.runtime.connectNative(NATIVE);
      port = p;
      p.onMessage.addListener(onNative);
      p.onDisconnect.addListener(function () {
        if (port === p) port = null;
        if (attempts++ < 40) setTimeout(connect, 500);
      });
      p.postMessage({ k: "ready" });
    } catch (e) {
      if (attempts++ < 40) setTimeout(connect, 500);
    }
  }
  connect();

  browser.runtime.onMessage.addListener(function (msg, sender) {
    if (msg && msg.k === "who" && sender && sender.tab) {
      send({ k: "tab", n: msg.n, tabId: sender.tab.id, storeId: sender.tab.cookieStoreId || "" });
    }
  });

  if (!bundled) {
    browser.webRequest.onBeforeRequest.addListener(
      decide,
      { urls: ["<all_urls>"], types: ["main_frame"] },
      ["blocking"]
    );
  }

  function observe(d, headers, contentType) {
    send({
      k: "obs", u: d.url, mt: d.method, t: typeMap[d.type] || "other", tab: d.tabId,
      h: headers, page: pageUrlOf(d), ct: contentType
    }).catch(function () {});
  }

  function responseInfo(headers) {
    var info = { type: "", length: -1 };
    (headers || []).forEach(function (h) {
      var n = h.name.toLowerCase();
      if (n === "content-type") info.type = (h.value || "").split(";")[0].trim().toLowerCase();
      else if (n === "content-length") info.length = parseInt(h.value, 10);
    });
    return info;
  }

  function settleCapture(d) {
    var headers = pendingCaptures.get(d.requestId);
    if (!headers) return;
    pendingCaptures.delete(d.requestId);
    if (!cfg.media || d.statusCode < 200 || d.statusCode >= 300) return;
    var info = responseInfo(d.responseHeaders);
    if (segmentTypes[info.type] || nonMediaTypes.test(info.type)) return;
    if (info.length >= 0 && info.length < MIN_CAPTURE_BYTES) return;
    observe(d, headers, info.type);
  }

  function onMediaSendHeaders(d) {
    if (!cfg.media || d.method !== "GET" || !isHttp(d.url)) return;
    var url = parse(d.url);
    if (!url || segmentPath.test(url.pathname) || adHost(url.hostname.toLowerCase())) return;
    var headers = {};
    (d.requestHeaders || []).forEach(function (h) {
      var n = h.name.toLowerCase();
      if (n !== "cookie") headers[h.name] = h.value;
    });
    if (d.type === "media" || directMediaPath.test(url.pathname)) {
      pendingCaptures.delete(d.requestId);
      observe(d, headers, "");
      return;
    }
    pendingCaptures.delete(d.requestId);
    if (pendingCaptures.size >= MAX_PENDING_CAPTURES) pendingCaptures.delete(pendingCaptures.keys().next().value);
    pendingCaptures.set(d.requestId, headers);
  }

  function onMediaError(d) {
    pendingCaptures.delete(d.requestId);
  }

  function syncMediaListeners(enabled) {
    var want = !!enabled;
    if (want === mediaListenersActive) return;
    mediaListenersActive = want;
    if (want) {
      browser.webRequest.onSendHeaders.addListener(onMediaSendHeaders, MEDIA_FILTER, ["requestHeaders"]);
      browser.webRequest.onHeadersReceived.addListener(settleCapture, MEDIA_FILTER, ["responseHeaders"]);
      browser.webRequest.onCompleted.addListener(settleCapture, MEDIA_FILTER, ["responseHeaders"]);
      browser.webRequest.onErrorOccurred.addListener(onMediaError, MEDIA_FILTER);
    } else {
      browser.webRequest.onSendHeaders.removeListener(onMediaSendHeaders);
      browser.webRequest.onHeadersReceived.removeListener(settleCapture);
      browser.webRequest.onCompleted.removeListener(settleCapture);
      browser.webRequest.onErrorOccurred.removeListener(onMediaError);
      pendingCaptures.clear();
    }
  }

  var DT_FILTER = { urls: ["<all_urls>"] };
  var MAX_DT_PENDING = 512;
  var MAX_REQ_BODY_CHARS = 16384;
  var dtTabs = new Map();
  var dtPending = new Map();
  var dtActive = false;
  var dtBlockingActive = false;
  var dtAgentCode = "";

  function dtInjectTab(tabId, code) {
    if (typeof code === "string" && code.length) dtAgentCode = code;
    if (typeof tabId !== "number" || tabId < 0 || !dtAgentCode) {
      dtPost({ k: "dtInjected", tab: tabId, ok: false });
      return;
    }
    try {
      browser.tabs.executeScript(tabId, {
        code: dtAgentCode,
        allFrames: false,
        runAt: "document_start"
      }).then(function () {
        dtPost({ k: "dtInjected", tab: tabId, ok: true });
      }).catch(function () {
        dtPost({ k: "dtInjected", tab: tabId, ok: false });
      });
    } catch (e) {
      dtPost({ k: "dtInjected", tab: tabId, ok: false });
    }
  }

  function dtPost(msg) {
    if (port) {
      try { port.postMessage(msg); } catch (e) {}
    }
  }

  function dtClearTabPending(tabId) {
    dtPending.forEach(function (entry, rid) {
      if (entry.tabId === tabId) dtPending.delete(rid);
    });
  }

  function dtPackHeaders(list) {
    if (!list || !list.length) return [];
    var out = [];
    for (var i = 0; i < list.length; i++) {
      out.push({ n: list[i].name || "", v: list[i].value || "" });
    }
    return out;
  }

  function dtReadReqBody(body) {
    if (!body) return "";
    try {
      if (body.formData) {
        return JSON.stringify(body.formData).slice(0, MAX_REQ_BODY_CHARS);
      }
      if (body.raw && body.raw.length) {
        var decoder = typeof TextDecoder !== "undefined" ? new TextDecoder("utf-8", { fatal: false }) : null;
        var out = "";
        for (var i = 0; i < body.raw.length && out.length < MAX_REQ_BODY_CHARS; i++) {
          var part = body.raw[i];
          if (part.bytes && decoder) {
            out += decoder.decode(new Uint8Array(part.bytes), { stream: true });
          } else if (part.file) {
            out += "[File: " + part.file + "]";
          }
        }
        return out.slice(0, MAX_REQ_BODY_CHARS);
      }
    } catch (e) {}
    return "";
  }

  function dtOnBeforeRequest(d) {
    if (!dtTabs.has(d.tabId)) return;
    if (dtPending.size >= MAX_DT_PENDING) dtPending.delete(dtPending.keys().next().value);
    var body = dtReadReqBody(d.requestBody);
    var rec = {
      tabId: d.tabId,
      rid: d.requestId,
      url: d.url,
      method: d.method || "GET",
      type: typeMap[d.type] || d.type || "other",
      startTs: d.timeStamp || Date.now(),
      ttfbTs: 0,
      body: body
    };
    dtPending.set(d.requestId, rec);
    dtPost({
      k: "dtNet",
      phase: "start",
      tab: d.tabId,
      rid: d.requestId,
      u: rec.url,
      mt: rec.method,
      t: rec.type,
      ts: rec.startTs,
      body: body
    });
  }

  function dtOnBeforeSendHeaders(d) {
    var cfgTab = dtTabs.get(d.tabId);
    if (!cfgTab) return {};
    var headers = d.requestHeaders ? d.requestHeaders.slice() : [];
    var modified = false;
    if (cfgTab.disableCache) {
      headers = headers.filter(function (h) {
        var ln = (h.name || "").toLowerCase();
        return ln !== "if-none-match" && ln !== "if-modified-since" && ln !== "cache-control" && ln !== "pragma";
      });
      headers.push({ name: "Cache-Control", value: "no-cache" });
      headers.push({ name: "Pragma", value: "no-cache" });
      modified = true;
    }
    var rec = dtPending.get(d.requestId);
    if (rec) rec.reqHeaders = dtPackHeaders(headers);
    dtPost({
      k: "dtNet",
      phase: "reqH",
      tab: d.tabId,
      rid: d.requestId,
      rh: dtPackHeaders(headers)
    });
    return modified ? { requestHeaders: headers } : {};
  }

  function dtOnHeadersReceived(d) {
    if (!dtTabs.has(d.tabId)) return;
    var rec = dtPending.get(d.requestId);
    if (rec && !rec.ttfbTs) rec.ttfbTs = d.timeStamp || Date.now();
    dtPost({
      k: "dtNet",
      phase: "resH",
      tab: d.tabId,
      rid: d.requestId,
      sc: d.statusCode || 0,
      sl: d.statusLine || "",
      sh: dtPackHeaders(d.responseHeaders),
      ts: d.timeStamp || Date.now()
    });
  }

  function dtOnCompleted(d) {
    if (!dtTabs.has(d.tabId)) {
      dtPending.delete(d.requestId);
      return;
    }
    var rec = dtPending.get(d.requestId);
    dtPending.delete(d.requestId);
    var endTs = d.timeStamp || Date.now();
    var startTs = rec ? rec.startTs : endTs;
    var ttfbMs = rec && rec.ttfbTs ? Math.max(0, Math.round(rec.ttfbTs - startTs)) : 0;
    dtPost({
      k: "dtNet",
      phase: "done",
      tab: d.tabId,
      rid: d.requestId,
      u: d.url,
      mt: d.method || (rec && rec.method) || "GET",
      t: typeMap[d.type] || (rec && rec.type) || "other",
      sc: d.statusCode || 0,
      sl: d.statusLine || "",
      fc: !!d.fromCache,
      ip: d.ip || "",
      dur: Math.max(0, Math.round(endTs - startTs)),
      ttfb: ttfbMs,
      ts: endTs,
      sh: dtPackHeaders(d.responseHeaders)
    });
  }

  function dtOnErrorOccurred(d) {
    var had = dtPending.delete(d.requestId);
    if (!dtTabs.has(d.tabId) && !had) return;
    dtPost({
      k: "dtNet",
      phase: "err",
      tab: d.tabId,
      rid: d.requestId,
      u: d.url,
      err: d.error || "Failed",
      ts: d.timeStamp || Date.now()
    });
  }

  function syncDevToolsListeners() {
    var want = dtTabs.size > 0;
    var wantBlocking = false;
    if (want) {
      dtTabs.forEach(function (v) {
        if (v && v.disableCache) wantBlocking = true;
      });
    }
    if (want !== dtActive) {
      dtActive = want;
      if (want) {
        browser.webRequest.onBeforeRequest.addListener(dtOnBeforeRequest, DT_FILTER, ["requestBody"]);
        browser.webRequest.onHeadersReceived.addListener(dtOnHeadersReceived, DT_FILTER, ["responseHeaders"]);
        browser.webRequest.onCompleted.addListener(dtOnCompleted, DT_FILTER, ["responseHeaders"]);
        browser.webRequest.onErrorOccurred.addListener(dtOnErrorOccurred, DT_FILTER);
      } else {
        browser.webRequest.onBeforeRequest.removeListener(dtOnBeforeRequest);
        browser.webRequest.onHeadersReceived.removeListener(dtOnHeadersReceived);
        browser.webRequest.onCompleted.removeListener(dtOnCompleted);
        browser.webRequest.onErrorOccurred.removeListener(dtOnErrorOccurred);
      }
    }
    if (!want) {
      if (dtBlockingActive) {
        browser.webRequest.onBeforeSendHeaders.removeListener(dtOnBeforeSendHeaders);
        dtBlockingActive = false;
      } else {
        try { browser.webRequest.onSendHeaders.removeListener(dtOnBeforeSendHeaders); } catch (e) {}
      }
      return;
    }
    if (wantBlocking !== dtBlockingActive || (!wantBlocking && !browser.webRequest.onSendHeaders.hasListener(dtOnBeforeSendHeaders))) {
      try { browser.webRequest.onBeforeSendHeaders.removeListener(dtOnBeforeSendHeaders); } catch (e) {}
      try { browser.webRequest.onSendHeaders.removeListener(dtOnBeforeSendHeaders); } catch (e) {}
      dtBlockingActive = wantBlocking;
      if (wantBlocking) {
        browser.webRequest.onBeforeSendHeaders.addListener(dtOnBeforeSendHeaders, DT_FILTER, ["blocking", "requestHeaders"]);
      } else {
        browser.webRequest.onSendHeaders.addListener(dtOnBeforeSendHeaders, DT_FILTER, ["requestHeaders"]);
      }
    }
  }

  syncMediaListeners(cfg.media);
})();
