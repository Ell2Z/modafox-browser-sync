if (window.__modafoxRt) return;
window.__modafoxRt = true;
var W = window.wrappedJSObject;
var isTop = window === window.top;
var seq = 0;
var permCache = {};
var port = null;

function post(msg) {
  try { return browser.runtime.sendNativeMessage("modafox", msg); } catch (e) { return Promise.reject(e); }
}

function ser(v) {
  try {
    var s = JSON.stringify(v);
    return s === undefined ? "null" : s;
  } catch (e) { return "null"; }
}

var cspEvalBlocked = false;
var cspInlineBlocked = false;
var cspInlineAllowed = false;
var origPageEval = null;
try {
  if (W && typeof W.eval === "function") origPageEval = W.eval;
} catch (e) {}

function canInjectInline() {
  if (cspInlineBlocked) return false;
  if (cspInlineAllowed) return true;
  if (!document.documentElement) return false;
  try {
    var probe = document.createElement("script");
    probe.textContent = "window.__mfInlineOk=1";
    (document.head || document.documentElement).appendChild(probe);
    probe.remove();
    if (W && W.__mfInlineOk) {
      try { delete W.__mfInlineOk; } catch (de) {}
      cspInlineAllowed = true;
      return true;
    }
  } catch (e) {}
  cspInlineBlocked = true;
  return false;
}

function injectElement(code) {
  if (cspInlineBlocked) return;
  var run = function () {
    if (!canInjectInline()) return;
    var s = document.createElement("script");
    s.textContent = code;
    (document.head || document.documentElement).appendChild(s);
    s.remove();
  };
  if (document.documentElement) { run(); return; }
  var mo = new MutationObserver(function () {
    if (document.documentElement) { mo.disconnect(); run(); }
  });
  mo.observe(document, { childList: true });
}

function pageEval(code) {
  if (cspEvalBlocked) {
    if (!cspInlineBlocked) {
      try { injectElement(code); } catch (e2) {}
    }
    return { ok: false };
  }
  try {
    var evalFn = origPageEval || W.eval;
    return { ok: true, v: evalFn.call(W, code) };
  } catch (e) {
    var msg = String(e && e.message ? e.message : e);
    if (/CSP|unsafe-eval|call to eval|EvalError|blocked/i.test(msg)) {
      cspEvalBlocked = true;
      try { injectElement(code); } catch (e2) {}
    }
    return { ok: false };
  }
}

function toArgs(list) {
  var out = [];
  for (var i = 0; i < list.length; i++) {
    var a = list[i];
    out.push(a !== null && typeof a === "object" ? String(a) : (a === undefined ? null : a));
  }
  return out;
}

function invoke(iface, method, kind, args) {
  var key = iface + "." + method;
  if (kind === "c") return CFG.snap[key] === undefined ? true : CFG.snap[key];
  if (kind === "p") {
    var ck = key + "|" + args[0];
    post({ k: "call", i: iface, m: method, a: toArgs(args) }).then(function (r) {
      if (r && r.r !== undefined) permCache[ck] = r.r;
    }, function () {});
    return permCache[ck] !== undefined ? permCache[ck] : (CFG.perm[ck] !== undefined ? CFG.perm[ck] : "default");
  }
  if (kind === "a") {
    var a = toArgs(args);
    return new W.Promise(exportFunction(function (resolve) {
      post({ k: "call", i: iface, m: method, a: a }).then(function (r) {
        resolve(r && r.r !== undefined && r.r !== null ? r.r : "");
      }, function () { resolve(""); });
    }, W));
  }
  post({ k: "call", i: iface, m: method, a: toArgs(args) });
}

function exposeInterface(spec) {
  var obj = new W.Object();
  spec.m.forEach(function (m) {
    exportFunction(function () {
      return invoke(spec.n, m.n, m.k, Array.prototype.slice.call(arguments));
    }, obj, { defineAs: m.n });
  });
  W[spec.n] = obj;
}

function shadowOf(el) {
  try { return el.openOrClosedShadowRoot || el.shadowRoot || null; } catch (e) { return null; }
}

function collectVideos(root, out) {
  if (!root || !root.querySelectorAll) return out;
  if (root.tagName === "VIDEO") out.push(root);
  var videos = root.querySelectorAll("video");
  for (var i = 0; i < videos.length; i++) out.push(videos[i]);
  var own = shadowOf(root);
  if (own) collectVideos(own, out);
  var all = root.querySelectorAll("*");
  for (var j = 0; j < all.length; j++) {
    var sr = shadowOf(all[j]);
    if (sr) collectVideos(sr, out);
  }
  return out;
}

function fullscreenTarget() {
  var el = document.fullscreenElement || document.mozFullScreenElement || null;
  while (el) {
    var sr = shadowOf(el);
    if (!sr || !sr.fullscreenElement) break;
    el = sr.fullscreenElement;
  }
  return el;
}

function visibleArea(v) {
  var r = v.getBoundingClientRect();
  var w = Math.min(r.right, window.innerWidth) - Math.max(r.left, 0);
  var h = Math.min(r.bottom, window.innerHeight) - Math.max(r.top, 0);
  return w > 0 && h > 0 ? w * h : 0;
}

function pickVideo(list) {
  var best = null, bestScore = -1, bestArea = -1;
  for (var i = 0; i < list.length; i++) {
    var v = list[i], a = visibleArea(v), s = 0;
    if (v.videoWidth > 0 && v.videoHeight > 0) s += 8;
    if (!v.paused && !v.ended) s += 4;
    if (a > 0) s += 2;
    if (s > bestScore || (s === bestScore && a > bestArea)) { best = v; bestScore = s; bestArea = a; }
  }
  return best;
}

function videoSize() {
  var fs = fullscreenTarget();
  var v = fs ? pickVideo(collectVideos(fs, [])) : null;
  if (!v || !(v.videoWidth > 0)) v = pickVideo(collectVideos(document, [])) || v;
  return v && v.videoWidth > 0 && v.videoHeight > 0 ? v.videoWidth + "," + v.videoHeight : "0,0";
}

var findRanges = [];

function findCompile(q, regex, matchCase, wholeWord) {
  var src = regex ? q : q.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  if (wholeWord && !regex) src = "(?<![\\p{L}\\p{N}_])" + src + "(?![\\p{L}\\p{N}_])";
  return new RegExp(src, (matchCase ? "g" : "gi") + (regex ? "" : "u"));
}

function findVisible(el) {
  try {
    return el.checkVisibility ? el.checkVisibility({ checkVisibilityCSS: true }) : el.offsetParent !== null;
  } catch (e) { return true; }
}

function findScan(m) {
  findRanges = [];
  var out = { n: 0, y: [], items: [], err: false };
  var q = String(m.q || "");
  if (!q || !document.body) return out;
  var re;
  try { re = findCompile(q, !!m.regex, !!m.mc, !!m.ww); } catch (e) { out.err = true; return out; }
  var maxY = m.maxY || 1000, maxItems = m.maxItems || 200, cap = 5000;
  var height = Math.max(document.documentElement.scrollHeight, 1);
  var top = window.scrollY || 0;
  var visibility = new Map();
  var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, {
    acceptNode: function (n) {
      var p = n.parentElement;
      if (!p || !/\S/.test(n.nodeValue)) return NodeFilter.FILTER_REJECT;
      var tag = p.tagName;
      if (tag === "SCRIPT" || tag === "STYLE" || tag === "NOSCRIPT" || tag === "TEXTAREA" || tag === "TEMPLATE") return NodeFilter.FILTER_REJECT;
      var v = visibility.get(p);
      if (v === undefined) { v = findVisible(p); visibility.set(p, v); }
      return v ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT;
    }
  });
  var node;
  while (out.n < cap && (node = walker.nextNode())) {
    var text = node.nodeValue, mt;
    re.lastIndex = 0;
    while (out.n < cap && (mt = re.exec(text)) !== null) {
      if (mt[0].length === 0) { re.lastIndex++; continue; }
      var idx = out.n++;
      var range = document.createRange();
      range.setStart(node, mt.index);
      range.setEnd(node, mt.index + mt[0].length);
      findRanges.push(range);
      if (idx < maxY) out.y.push(Math.min(1, Math.max(0, (range.getBoundingClientRect().top + top) / height)));
      if (idx < maxItems) {
        var s = Math.max(0, mt.index - 40), e = mt.index + mt[0].length;
        out.items.push({
          b: (s > 0 ? "…" : "") + text.slice(s, mt.index).replace(/\s+/g, " "),
          m: mt[0].replace(/\s+/g, " "),
          a: text.slice(e, e + 60).replace(/\s+/g, " ") + (e + 60 < text.length ? "…" : "")
        });
      }
    }
  }
  return out;
}

function findGo(i) {
  var r = findRanges[i];
  if (!r) return false;
  try {
    var sel = window.getSelection();
    sel.removeAllRanges();
    sel.addRange(r);
    var el = r.startContainer.parentElement;
    if (el) el.scrollIntoView({ block: "center", inline: "nearest" });
    return true;
  } catch (e) { return false; }
}

var lastLink = { t: "", h: "", a: null };

function cleanText(v) {
  return String(v || "").trim().replace(/\s+/g, " ").substring(0, 200);
}

function urlLike(x) {
  return /^(https?:\/\/|www\.)/i.test(x) || x.indexOf("\u203a") >= 0;
}

function bestText(list) {
  var best = "";
  for (var i = 0; i < list.length; i++) {
    var x = list[i];
    if (!x) continue;
    if (!best || (urlLike(best) && !urlLike(x)) || (urlLike(best) === urlLike(x) && x.length > best.length)) best = x;
  }
  return best;
}

function pickFrom(a, sel) {
  try {
    var nodes = a.querySelectorAll(sel);
    var texts = [];
    for (var i = 0; i < nodes.length; i++) texts.push(cleanText(nodes[i].innerText || nodes[i].textContent));
    var t = bestText(texts);
    return t && !urlLike(t) ? t : "";
  } catch (e) { return ""; }
}

function linkLabel(a) {
  var t = pickFrom(a, "h1, h2, h3, h4, h5, h6, [role='heading']");
  if (!t) t = pickFrom(a, "[class*='title' i]");
  if (!t) t = cleanText(a.getAttribute("aria-label") || a.getAttribute("title"));
  if (!t) t = bestText(String(a.innerText || a.textContent || "").split("\n").map(cleanText));
  return t;
}

function trackLink(e) {
  try {
    var el = e.target;
    while (el && el.nodeType !== 1) el = el.parentNode;
    var a = el && el.closest ? el.closest("a[href], area[href]") : null;
    if (!a) return;
    if (e.type !== "touchstart" && lastLink.a === a) return;
    lastLink = { t: linkLabel(a), h: a.href || "", a: a };
  } catch (err) {}
}

try {
  document.addEventListener("touchstart", trackLink, { capture: true, passive: true });
  document.addEventListener("mousedown", trackLink, true);
  document.addEventListener("contextmenu", trackLink, true);
} catch (e) {}

var CFX_OVERLAY = "__modafox_cfx";
var CFX_FILTERS = { grayscale: "grayscale(1)", sepia: "sepia(1)", black_white: "grayscale(1) contrast(1000%)" };
var READER_LAZY_SRC = ["data-src", "data-lazy-src", "data-original", "data-url", "data-hi-res-src", "data-lazyload"];
var READER_LAZY_SRCSET = ["data-srcset", "data-lazy-srcset"];

function readerClone() {
  var clone = document.cloneNode(true);
  var live = document.images;
  var copies = clone.images;
  for (var i = 0; i < copies.length; i++) {
    var img = copies[i];
    var src = img.getAttribute("src") || "";
    var placeholder = !src || src.indexOf("data:") === 0 || /blank|placeholder|spacer|lazy|pixel/i.test(src);
    var current = live[i] && live[i].currentSrc;
    if (current && current.indexOf("data:") !== 0) {
      img.setAttribute("src", current);
    } else if (placeholder) {
      for (var j = 0; j < READER_LAZY_SRC.length; j++) {
        var lazy = img.getAttribute(READER_LAZY_SRC[j]);
        if (lazy) { img.setAttribute("src", lazy); break; }
      }
    }
    if (!img.getAttribute("srcset")) {
      for (var k = 0; k < READER_LAZY_SRCSET.length; k++) {
        var set = img.getAttribute(READER_LAZY_SRCSET[k]);
        if (set) { img.setAttribute("srcset", set); break; }
      }
    }
    img.removeAttribute("loading");
  }
  var sources = clone.querySelectorAll("source[data-srcset]");
  for (var s = 0; s < sources.length; s++) {
    if (!sources[s].getAttribute("srcset")) sources[s].setAttribute("srcset", sources[s].getAttribute("data-srcset"));
  }
  return clone;
}

function readerMinutes(text, lang) {
  var t = (text || "").trim();
  if (!t) return 0;
  if (/^(zh|ja|ko)/i.test(lang || "")) return Math.max(1, Math.round(t.replace(/\s+/g, "").length / 400));
  return Math.max(1, Math.round(t.split(/\s+/).length / 230));
}

function readerParse() {
  var art = null;
  try { art = new Readability(readerClone()).parse(); } catch (e) {}
  if (!art || !art.content || (art.length || 0) < 500) {
    try {
      var retry = new Readability(readerClone(), { charThreshold: 100 }).parse();
      if (retry && retry.content && (!art || !art.content || (retry.length || 0) > (art.length || 0))) art = retry;
    } catch (e) {}
  }
  if (!art || !art.content) return null;
  var lang = art.lang || document.documentElement.lang || "";
  return {
    title: art.title || document.title || "",
    byline: art.byline || "",
    siteName: art.siteName || "",
    publishedTime: art.publishedTime || "",
    lang: lang,
    dir: art.dir || document.documentElement.dir || "",
    minutes: readerMinutes(art.textContent, lang),
    content: art.content
  };
}

var cfxCfg = null;
var cfxKey = "";
var cfxApplied = "";
var cfxFor = "";
var cfxObserver = null;
var cfxRoot = null;

function cfxChannel(v) {
  var n = Number(v);
  if (!(n >= 0)) n = 0;
  if (n > 1) n = 1;
  return Math.round(n * 255);
}

function cfxBuildOverlay(cfg) {
  var t = cfg.t || [0.5, 0.5, 0.5];
  var el = document.createElement("div");
  el.setAttribute("id", CFX_OVERLAY);
  el.setAttribute("aria-hidden", "true");
  el.setAttribute("data-k", cfxKey);
  var props = [
    ["position", "fixed"], ["inset", "0"], ["top", "0"], ["left", "0"], ["right", "0"], ["bottom", "0"],
    ["width", "auto"], ["height", "auto"], ["margin", "0"], ["padding", "0"], ["border", "0"],
    ["z-index", "2147483647"], ["pointer-events", "none"], ["display", "block"], ["opacity", "1"],
    ["background", "rgb(" + cfxChannel(t[0]) + "," + cfxChannel(t[1]) + "," + cfxChannel(t[2]) + ")"],
    ["mix-blend-mode", "color"]
  ];
  props.forEach(function (p) { el.style.setProperty(p[0], p[1], "important"); });
  return el;
}

function cfxRemoveOverlay() {
  var el = document.getElementById(CFX_OVERLAY);
  if (el) el.remove();
}

function cfxClearFilter(root) {
  if (root && cfxApplied && root.style.getPropertyValue("filter") === cfxApplied) root.style.removeProperty("filter");
  cfxApplied = "";
  cfxFor = "";
}

function cfxEnsure() {
  var root = document.documentElement;
  if (!root || !cfxCfg) return;
  if (root !== cfxRoot && cfxObserver) {
    cfxRoot = root;
    cfxObserver.observe(root, { attributes: true, attributeFilter: ["style"], childList: true });
  }
  if (cfxCfg.m === "monochrome") {
    cfxClearFilter(root);
    var el = document.getElementById(CFX_OVERLAY);
    if (el && el.getAttribute("data-k") !== cfxKey) {
      el.remove();
      el = null;
    }
    if (!el) el = cfxBuildOverlay(cfxCfg);
    if (el.parentNode !== root) root.appendChild(el);
    return;
  }
  cfxRemoveOverlay();
  var value = CFX_FILTERS[cfxCfg.m];
  if (!value) return;
  if (cfxFor === value && cfxApplied && root.style.getPropertyValue("filter") === cfxApplied && root.style.getPropertyPriority("filter") === "important") return;
  root.style.setProperty("filter", value, "important");
  cfxApplied = root.style.getPropertyValue("filter");
  cfxFor = value;
}

function cfxClear() {
  if (cfxObserver) {
    cfxObserver.disconnect();
    cfxObserver = null;
  }
  cfxRoot = null;
  cfxRemoveOverlay();
  cfxClearFilter(document.documentElement);
}

function cfxWatch() {
  if (cfxObserver) return;
  cfxObserver = new MutationObserver(function () { cfxEnsure(); });
  cfxObserver.observe(document, { childList: true });
  cfxRoot = null;
  document.addEventListener("DOMContentLoaded", function () { if (cfxCfg) cfxEnsure(); });
}

function cfxSet(cfg) {
  if (!isTop) return;
  if (!cfg || !cfg.m) {
    cfxCfg = null;
    cfxKey = "";
    cfxClear();
    return;
  }
  var key = cfg.m + ":" + (cfg.t || []).join(",");
  if (cfxCfg && key === cfxKey) return;
  cfxCfg = cfg;
  cfxKey = key;
  cfxFor = "";
  cfxWatch();
  cfxEnsure();
}

function onNative(m) {
  if (!m) return;
  if (m.k === "linkText") {
    var cur = "";
    try { cur = lastLink.a ? lastLink.a.href || "" : ""; } catch (e) {}
    if (m.id) post({ k: "evalRes", id: m.id, v: ser({ t: lastLink.t, h: lastLink.h, c: cur }) });
    return;
  }
  if (m.k === "find") {
    var fo = { n: 0, y: [], items: [], err: true };
    try { fo = findScan(m); } catch (e) {}
    if (m.id) post({ k: "evalRes", id: m.id, v: JSON.stringify(fo) });
    return;
  }
  if (m.k === "findGo") {
    var ok = false;
    try { ok = findGo(m.i); } catch (e) {}
    if (m.id) post({ k: "evalRes", id: m.id, v: ok ? "1" : "0" });
    return;
  }
  if (m.k === "findClear") {
    findRanges = [];
    try { window.getSelection().removeAllRanges(); } catch (e) {}
    return;
  }
  if (m.k === "videoSize") {
    var vs = "0,0";
    try { vs = videoSize(); } catch (e) {}
    if (m.id) post({ k: "evalRes", id: m.id, v: ser(vs) });
    return;
  }
  if (m.k === "mediaScan") {
    try { mediaScan(m); } catch (e) {}
    return;
  }
  if (m.k === "vt") {
    try { if (typeof videoTakeover !== "undefined") videoTakeover.handle(m); } catch (e) {}
    return;
  }
  if (m.k === "reader") {
    var rout = "null";
    try {
      var art = readerParse();
      if (art) rout = JSON.stringify(art);
    } catch (e) {}
    if (m.id) post({ k: "evalRes", id: m.id, v: rout });
    return;
  }
  if (m.k === "cfx") {
    try { cfxSet(m.cfx); } catch (e) {}
    return;
  }
  if (m.k === "ensure") {
    try {
      if (m.iface && m.iface.n && (!W[m.iface.n] || typeof W[m.iface.n] !== "object")) {
        exposeInterface(m.iface);
      }
      if (m.code) pageEval(m.code);
    } catch (e) {}
    return;
  }
  if (m.k === "dtInit") {
    if (window.__modafoxDt) window.__modafoxDt.init(port, !!m.preserve);
    else window.__modafoxDtPendingInit = { port: port, preserve: !!m.preserve };
    return;
  }
  if (m.k === "dtDispose") {
    delete window.__modafoxDtPendingInit;
    delete window.__modafoxDtPendingMsgs;
    if (window.__modafoxDt) window.__modafoxDt.dispose();
    return;
  }
  if (m.k === "dtEval") {
    if (window.__modafoxDt) window.__modafoxDt.eval(m.id || "", m.code || "");
    else {
      var pq = window.__modafoxDtPendingMsgs || (window.__modafoxDtPendingMsgs = []);
      if (pq.length < 32) pq.push(m);
    }
    return;
  }
  if (m.k === "dtCmd") {
    if (window.__modafoxDt) window.__modafoxDt.cmd(m);
    else {
      var cq = window.__modafoxDtPendingMsgs || (window.__modafoxDtPendingMsgs = []);
      if (cq.length < 32) cq.push(m);
    }
    return;
  }
  if (m.k === "eval") {
    var out = "null";
    var r = pageEval(m.code);
    if (r.ok) out = ser(r.v);
    if (m.id) post({ k: "evalRes", id: m.id, v: out });
  }
}

function patchWebAuthnCapabilities() {
  if (!CFG.credMan || !window.isSecureContext) return;
  var pkc = W && W.PublicKeyCredential;
  if (!pkc) return;
  if (typeof pkc.isUserVerifyingPlatformAuthenticatorAvailable === "function") {
    exportFunction(function () {
      return W.Promise.resolve(true);
    }, pkc, { defineAs: "isUserVerifyingPlatformAuthenticatorAvailable" });
  }
  if (typeof pkc.getClientCapabilities === "function") {
    var origCaps = pkc.getClientCapabilities.bind(pkc);
    exportFunction(function () {
      return new W.Promise(exportFunction(function (resolve, reject) {
        try {
          origCaps().then(
            exportFunction(function (caps) {
              try {
                var out = {};
                if (caps && typeof caps === "object") {
                  Object.keys(caps).forEach(function (k) { out[k] = caps[k]; });
                }
                out.userVerifyingPlatformAuthenticator = true;
                if ("passkeyPlatformAuthenticator" in out) out.passkeyPlatformAuthenticator = true;
                resolve(cloneInto(out, W));
              } catch (e2) {
                resolve(caps);
              }
            }, W),
            exportFunction(function (err) { reject(err); }, W)
          );
        } catch (e) {
          reject(e);
        }
      }, W));
    }, pkc, { defineAs: "getClientCapabilities" });
  }
}

try {
  CFG.ifaces.forEach(exposeInterface);
  patchWebAuthnCapabilities();
} catch (e) {}

function connect(attempt) {
  try {
    var p = browser.runtime.connectNative("modafox");
    port = p;
    p.onMessage.addListener(onNative);
    p.onDisconnect.addListener(function () {
      if (port === p) port = null;
      if (p.error && attempt < 40) setTimeout(function () { connect(attempt + 1); }, 250);
    });
  } catch (e) {
    if (attempt < 40) setTimeout(function () { connect(attempt + 1); }, 250);
  }
}
connect(0);

function sendNonce(nonce, attempt) {
  post({ k: "nonce", n: nonce }).catch(function () {
    if (attempt < 40) setTimeout(function () { sendNonce(nonce, attempt + 1); }, 250);
  });
}

function sendWho(nonce, attempt) {
  var retry = function () {
    if (attempt < 40) setTimeout(function () { sendWho(nonce, attempt + 1); }, 250);
  };
  try { browser.runtime.sendMessage({ k: "who", n: nonce }).catch(retry); } catch (e) { retry(); }
}

if (isTop) {
  var nonce = Math.random().toString(36).slice(2) + Date.now().toString(36);
  sendNonce(nonce, 0);
  sendWho(nonce, 0);

  var sentLang = "";
  function readPageLang() {
    try {
      var el = document.documentElement;
      var raw = (el && (el.getAttribute("lang") || el.getAttribute("xml:lang"))) || "";
      if (!raw && document.head) {
        var meta = document.head.querySelector('meta[http-equiv="content-language" i],meta[name="language" i],meta[property="og:locale" i]');
        if (meta) raw = meta.getAttribute("content") || "";
      }
      raw = raw.split(",")[0].trim();
      return raw.length >= 2 && raw.length <= 24 ? raw : "";
    } catch (e) { return ""; }
  }
  function emitPageLang() {
    var tag = readPageLang();
    if (!tag || tag === sentLang) return;
    sentLang = tag;
    post({ k: "lang", v: tag }).catch(function () {});
  }
  emitPageLang();
  if (!sentLang) {
    document.addEventListener("DOMContentLoaded", emitPageLang, { once: true });
    try {
      var langMo = new MutationObserver(function () {
        emitPageLang();
        if (sentLang) langMo.disconnect();
      });
      langMo.observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ["lang", "xml:lang"] });
      setTimeout(function () { try { langMo.disconnect(); } catch (e) {} }, 2500);
    } catch (e) {}
  }

  if (location.protocol === "http:" || location.protocol === "https:") {
    var lastIconsSig = "";
    var iconTimer = 0;
    function readPageIcons() {
      var items = [];
      var manifest = "";
      try {
        var root = document.head || document;
        var links = root.querySelectorAll("link[rel][href]");
        for (var i = 0; i < links.length && items.length < 16; i++) {
          var el = links[i];
          var rel = (el.getAttribute("rel") || "").trim().toLowerCase();
          if (!rel) continue;
          var parts = rel.split(/\s+/);
          var href = el.href || "";
          if (!href) continue;
          if (parts.indexOf("manifest") !== -1) {
            if (!manifest) manifest = href;
            continue;
          }
          if (
            parts.indexOf("icon") !== -1 ||
            parts.indexOf("apple-touch-icon") !== -1 ||
            parts.indexOf("apple-touch-icon-precomposed") !== -1 ||
            parts.indexOf("fluid-icon") !== -1
          ) {
            items.push({
              u: href,
              r: rel,
              s: (el.getAttribute("sizes") || "").trim(),
              t: (el.getAttribute("type") || "").trim()
            });
          }
        }
        var tile = root.querySelector('meta[name="msapplication-TileImage" i][content]');
        if (tile) {
          var rawTile = (tile.getAttribute("content") || "").trim();
          if (rawTile) {
            try {
              items.push({ u: new URL(rawTile, document.baseURI).href, r: "msapplication-tileimage", s: "", t: "" });
            } catch (e) {}
          }
        }
      } catch (e) {}
      return { items: items, manifest: manifest };
    }
    function emitPageIcons() {
      var res = readPageIcons();
      if (!res.items.length && !res.manifest) return;
      var pageUrl = location.href;
      var sig = pageUrl + "|" + res.manifest + "|" + res.items.map(function (x) { return x.u; }).join(",");
      if (sig === lastIconsSig) return;
      lastIconsSig = sig;
      post({ k: "icons", u: pageUrl, i: res.items, m: res.manifest }).catch(function () {});
    }
    function scheduleIcons() {
      if (iconTimer) return;
      iconTimer = setTimeout(function () {
        iconTimer = 0;
        emitPageIcons();
      }, 150);
    }
    function watchHeadIcons() {
      emitPageIcons();
      try {
        if (!document.head) return;
        var iconMo = new MutationObserver(scheduleIcons);
        iconMo.observe(document.head, {
          childList: true,
          subtree: true,
          attributes: true,
          attributeFilter: ["href", "rel", "sizes"]
        });
        setTimeout(function () { try { iconMo.disconnect(); } catch (e) {} }, 4000);
      } catch (e) {}
    }
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", watchHeadIcons, { once: true });
    } else {
      watchHeadIcons();
    }
  }

  // CSP-immune top-level touch/scroll/canvas/bottom-nav helpers.
  (function () {
    var lastNested = null;
    function emitNested(val) {
      var b = !!val;
      if (b === lastNested) return;
      lastNested = b;
      post({ k: "call", i: "NestedScrollBridge", m: "onNestedScroll", a: [b] }).catch(function () {});
    }
    function blocksPull(el) {
      var root = document.scrollingElement || document.documentElement;
      while (el && el.nodeType === 1 && el !== root && el !== document.body) {
        var style = window.getComputedStyle(el);
        var ta = style.touchAction || "auto";
        if (ta !== "auto" && ta !== "manipulation" && !/pan-y|pan-down/.test(ta)) return true;
        var oy = style.overflowY;
        if ((oy === "auto" || oy === "scroll" || oy === "overlay") && el.scrollHeight > el.clientHeight + 1) {
          if (el.scrollTop > 0) return true;
          if (/\b(y|block|both)\b/.test(style.scrollSnapType || "")) return true;
          var ob = style.overscrollBehaviorY || "";
          if (ob === "contain" || ob === "none") return true;
        }
        el = el.parentElement;
      }
      return false;
    }
    var canvasActive = false;
    function isTouchOverCanvas(target, x, y) {
      if (target && target.tagName === "CANVAS") return true;
      var canvases = document.getElementsByTagName("canvas");
      for (var i = 0; i < canvases.length; i++) {
        var rect = canvases[i].getBoundingClientRect();
        if (rect.width > 0 && rect.height > 0 &&
            x >= rect.left && x <= rect.right &&
            y >= rect.top && y <= rect.bottom) {
          return true;
        }
      }
      return false;
    }
    document.addEventListener("touchstart", function (e) {
      if (!e.touches || !e.touches.length) return;
      var t = e.target;
      if (e.touches.length === 1) {
        emitNested(blocksPull(t && t.nodeType === 1 ? t : t && t.parentElement));
      }
      var touch = e.touches[0];
      if (touch && isTouchOverCanvas(t, touch.clientX, touch.clientY)) {
        if (!canvasActive) {
          canvasActive = true;
          post({ k: "call", i: "CanvasTouchBridge", m: "onCanvasTouch", a: [true] }).catch(function () {});
        }
      }
    }, { capture: true, passive: true });
    function clearCanvasTouch() {
      if (!canvasActive) return;
      canvasActive = false;
      post({ k: "call", i: "CanvasTouchBridge", m: "onCanvasTouch", a: [false] }).catch(function () {});
    }
    document.addEventListener("touchend", clearCanvasTouch, { capture: true, passive: true });
    document.addEventListener("touchcancel", clearCanvasTouch, { capture: true, passive: true });
    document.addEventListener("scroll", function (e) {
      var t = e.target;
      var isRoot = !t || t === document || t === document.documentElement || t === document.body;
      var nested = !isRoot && (t.scrollTop > 0 || t.scrollLeft > 0);
      emitNested(nested);
    }, { capture: true, passive: true });

    var bottomNavDetected = false;
    var skipNavTags = {
      SCRIPT: 1, STYLE: 1, SVG: 1, PATH: 1, NOSCRIPT: 1, LINK: 1, META: 1,
      TEMPLATE: 1, BR: 1, HR: 1, IMG: 1, PICTURE: 1, SOURCE: 1, VIDEO: 1, AUDIO: 1
    };
    function matchesBottomNav(el, minTop, maxHeight, minWidth) {
      if (!el || el.nodeType !== 1 || skipNavTags[el.tagName]) return false;
      if (!el.offsetParent && el.tagName !== "BODY" && el.tagName !== "HTML") return false;
      var s = window.getComputedStyle(el);
      if (s.position !== "fixed" && s.position !== "sticky") return false;
      if (s.display === "none" || s.visibility === "hidden") return false;
      var r = el.getBoundingClientRect();
      return r.width >= minWidth && r.height > 0 && r.height <= maxHeight && r.top >= minTop;
    }
    function checkBottomNav() {
      if (bottomNavDetected || !document.body) return;
      var vh = window.innerHeight;
      var vw = window.innerWidth;
      if (vh <= 0 || vw <= 0) return;
      var minTop = vh * 0.55;
      var maxHeight = vh * 0.25;
      var minWidth = vw * 0.45;
      var found = false;
      try {
        var fast = document.querySelectorAll('nav,footer,[role="navigation"],[role="tablist"],[role="menubar"],[role="toolbar"],[style*="fixed"],[style*="sticky"]');
        for (var i = 0; i < fast.length; i++) {
          if (matchesBottomNav(fast[i], minTop, maxHeight, minWidth)) { found = true; break; }
        }
        if (!found) {
          var queue = [document.body];
          var visited = 0;
          while (queue.length && visited < 240) {
            var cur = queue.shift();
            var children = cur.children;
            if (!children) continue;
            for (var c = 0; c < children.length && visited < 240; c++) {
              var ch = children[c];
              if (skipNavTags[ch.tagName]) continue;
              visited++;
              if (matchesBottomNav(ch, minTop, maxHeight, minWidth)) { found = true; break; }
              if (ch.children && ch.children.length) queue.push(ch);
            }
            if (found) break;
          }
        }
      } catch (e) {}
      if (found) {
        bottomNavDetected = true;
        post({ k: "call", i: "BottomNavBridge", m: "onBottomNavDetected", a: [true] }).catch(function () {});
        try { if (navMo) navMo.disconnect(); } catch (e) {}
      }
    }
    var navTimer = 0;
    var navMo = null;
    function scheduleNavCheck() {
      if (bottomNavDetected || navTimer) return;
      navTimer = setTimeout(function () {
        navTimer = 0;
        checkBottomNav();
      }, 350);
    }
    setTimeout(checkBottomNav, 600);
    setTimeout(checkBottomNav, 2000);
    function startNavObserver() {
      var target = document.body || document.documentElement;
      if (!target || bottomNavDetected) return;
      try {
        navMo = new MutationObserver(scheduleNavCheck);
        navMo.observe(target, { childList: true, subtree: true });
        setTimeout(function () { try { if (navMo) navMo.disconnect(); } catch (e) {} }, 10000);
      } catch (e) {}
    }
    if (document.body) {
      startNavObserver();
    } else {
      document.addEventListener("DOMContentLoaded", startNavObserver, { once: true });
    }
    document.addEventListener("visibilitychange", function () {
      if (document.visibilityState === "visible" && bottomNavDetected) {
        post({ k: "call", i: "BottomNavBridge", m: "onBottomNavDetected", a: [true] }).catch(function () {});
      }
    });
  })();
}

CFG.scripts.forEach(function (s) {
  if (s.top && !isTop) return;
  pageEval(s.c);
});

try { if (CFG.cfx) cfxSet(CFG.cfx); } catch (e) {}
