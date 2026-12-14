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
  var directMediaPath = /\.(mp4|m4v|webm|mkv|mov|ogv|3gp|3g2|avi|flv|f4v|wmv|mp3|m4a|aac|wav|flac|ogg|oga|opus|wma|weba|vtt|srt|m3u8|mpd)$/i;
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
        exp: c.expirationDate || 0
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
        if (c.domain) d.domain = c.domain;
        if (c.exp > 0) d.expirationDate = c.exp;
        if (m.storeId) d.storeId = m.storeId;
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

  syncMediaListeners(cfg.media);
})();
