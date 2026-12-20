(function () {
  if (window !== window.top) return;
  if (window.__modafoxDtLoaded) return;
  window.__modafoxDtLoaded = true;

  var W = window.wrappedJSObject || window;
  var active = false;
  var hooked = false;
  var preserveLog = false;
  var dtPort = null;

  var nextNodeId = 1;
  var nodeToId = new WeakMap();
  var idToNode = new Map();

  var nextObjId = 1;
  var idToObj = new Map();
  var MAX_OBJ_CACHE = 400;

  var selectedNode = null;
  var lastEvalResult = undefined;
  var timers = {};
  var counters = {};
  var groupDepth = 0;
  var domUndoStack = [];
  var forcedPseudo = {}; // nid -> { hover: bool, focus: bool, active: bool }
  var emuState = { scheme: "", reducedMotion: false, printMedia: false, maxWidth: 0 };
  var origMatchMedia = null;
  var origDocMaxWidth = "";
  var origDocMargin = "";
  var origDocColorScheme = "";
  var emuSavedDoc = false;
  var vitalsState = { lcp: -1, cls: 0, longTasks: 0 };
  var vitalObservers = [];

  function installVitalObservers() {
    if (vitalObservers.length || typeof PerformanceObserver === "undefined") return;
    function observeType(type, handler) {
      try {
        var obs = new PerformanceObserver(function (list) {
          try {
            var entries = list.getEntries();
            if (entries && entries.length) handler(entries);
          } catch (e) {}
        });
        obs.observe({ type: type, buffered: true });
        vitalObservers.push(obs);
      } catch (e) {}
    }
    observeType("largest-contentful-paint", function (entries) {
      var last = entries[entries.length - 1];
      if (last && typeof last.startTime === "number") {
        vitalsState.lcp = Math.round(last.startTime);
      }
    });
    observeType("layout-shift", function (entries) {
      for (var i = 0; i < entries.length; i++) {
        if (!entries[i].hadRecentInput) vitalsState.cls += (entries[i].value || 0);
      }
    });
    observeType("longtask", function (entries) {
      vitalsState.longTasks += entries.length;
    });
  }

  function disconnectVitalObservers() {
    for (var i = 0; i < vitalObservers.length; i++) {
      try { vitalObservers[i].disconnect(); } catch (e) {}
    }
    vitalObservers = [];
  }

  function extFetch(url, init) {
    if (typeof fetch === "function") return fetch(url, init);
    var clonedInit = (init && typeof cloneInto === "function") ? cloneInto(init, W) : init;
    return W.fetch(url, clonedInit);
  }

  function decodeChunk(decoder, bytes, stream) {
    if (!decoder || !bytes) return "";
    try {
      return decoder.decode(bytes, stream ? { stream: true } : undefined);
    } catch (e) {
      try {
        return decoder.decode(new Uint8Array(bytes), stream ? { stream: true } : undefined);
      } catch (e2) {
        return "";
      }
    }
  }

  var MAX_LOG_STR = 4000;
  var MAX_NET_BODY = 262144;

  function emit(msg) {
    try {
      if (dtPort) dtPort.postMessage(msg);
      else if (typeof post === "function") post(msg);
    } catch (e) {}
  }

  function ensureNodeId(node) {
    if (!node || typeof node !== "object") return 0;
    var existing = nodeToId.get(node);
    if (existing) return existing;
    var id = nextNodeId++;
    nodeToId.set(node, id);
    try {
      idToNode.set(id, typeof WeakRef !== "undefined" ? new WeakRef(node) : node);
    } catch (e) {
      idToNode.set(id, node);
    }
    return id;
  }

  function getNode(id) {
    var entry = idToNode.get(id);
    if (!entry) return null;
    if (typeof WeakRef !== "undefined" && entry instanceof WeakRef) {
      var deref = entry.deref();
      if (!deref) idToNode.delete(id);
      return deref || null;
    }
    return entry;
  }

  function registerObj(obj) {
    if (idToObj.size >= MAX_OBJ_CACHE) {
      var firstKey = idToObj.keys().next().value;
      if (firstKey !== undefined) idToObj.delete(firstKey);
    }
    var id = nextObjId++;
    try {
      idToObj.set(id, typeof WeakRef !== "undefined" ? new WeakRef(obj) : obj);
    } catch (e) {
      idToObj.set(id, obj);
    }
    return id;
  }

  function getObj(id) {
    var entry = idToObj.get(id);
    if (!entry) return undefined;
    if (typeof WeakRef !== "undefined" && entry instanceof WeakRef) {
      var deref = entry.deref();
      if (!deref) idToObj.delete(id);
      return deref;
    }
    return entry;
  }

  function trunc(s, max) {
    s = String(s);
    return s.length > max ? s.slice(0, max) + "…" : s;
  }

  function tagSummary(el) {
    if (!el || el.nodeType !== 1) return "#node";
    var out = el.tagName ? el.tagName.toLowerCase() : "node";
    if (el.id) out += "#" + el.id;
    var cls = typeof el.className === "string" ? el.className.trim() : "";
    if (cls) {
      var parts = cls.split(/\s+/).slice(0, 3);
      if (parts.length) out += "." + parts.join(".");
    }
    return "<" + out + ">";
  }

  function safeKeys(obj) {
    try { return Object.keys(obj); } catch (e) { return []; }
  }

  function serVal(val, depth) {
    if (depth === undefined) depth = 0;
    if (val === null) return { t: "null", p: "null" };
    if (val === undefined) return { t: "undef", p: "undefined" };
    var typ = typeof val;
    if (typ === "string") return { t: "str", p: trunc(val, MAX_LOG_STR) };
    if (typ === "number" || typ === "boolean") return { t: typ === "number" ? "num" : "bool", p: String(val) };
    if (typ === "bigint") return { t: "big", p: String(val) + "n" };
    if (typ === "symbol") return { t: "sym", p: String(val) };
    if (typ === "function") return { t: "fn", p: "ƒ " + (val.name || "anonymous") + "()" };

    try {
      if (val instanceof Error || (val && typeof val.message === "string" && typeof val.stack === "string" && val.name)) {
        return {
          t: "err",
          p: (val.name || "Error") + ": " + (val.message || ""),
          st: trunc(val.stack || "", MAX_LOG_STR)
        };
      }
      if (val.nodeType === 1) {
        return { t: "el", p: tagSummary(val), nid: ensureNodeId(val) };
      }
      if (val.nodeType === 3) {
        return { t: "str", p: "#text " + JSON.stringify(trunc(val.nodeValue || "", 120)) };
      }
      if (val instanceof Date) {
        return { t: "date", p: val.toISOString ? val.toISOString() : String(val) };
      }
      if (val instanceof RegExp) {
        return { t: "regex", p: String(val) };
      }

      var isArr = Array.isArray(val);
      if (isArr) {
        var len = val.length;
        var arrPreview = "Array(" + len + ")";
        if (depth === 0 && len <= 6) {
          var items = [];
          for (var i = 0; i < len; i++) {
            try { items.push(serVal(val[i], 1).p); } catch (e) { items.push("?"); }
          }
          arrPreview = "[" + items.join(", ") + "]";
        }
        return {
          t: "arr",
          p: trunc(arrPreview, 240),
          len: len,
          oid: len > 0 ? registerObj(val) : 0
        };
      }

      var keys = safeKeys(val);
      var ctor = "";
      try { ctor = val.constructor && val.constructor.name ? val.constructor.name : ""; } catch (e) {}
      var prefix = ctor && ctor !== "Object" ? ctor + " " : "";
      var pairs = [];
      for (var j = 0; j < Math.min(keys.length, 4); j++) {
        var k = keys[j];
        try {
          var v = val[k];
          var vp = typeof v === "string" ? JSON.stringify(trunc(v, 40)) :
                   (v && typeof v === "object" ? (Array.isArray(v) ? "Array(" + v.length + ")" : "{…}") : String(v));
          pairs.push(k + ": " + vp);
        } catch (e) {
          pairs.push(k + ": [Getter]");
        }
      }
      if (keys.length > 4) pairs.push("…");
      var objPreview = prefix + "{" + pairs.join(", ") + "}";
      return {
        t: "obj",
        p: trunc(objPreview, 240),
        len: keys.length,
        oid: keys.length > 0 ? registerObj(val) : 0
      };
    } catch (e) {
      return { t: "obj", p: "[Object]" };
    }
  }

  function expandObject(oid) {
    var obj = getObj(oid);
    if (obj === undefined || obj === null) return [];
    var out = [];
    try {
      if (Array.isArray(obj)) {
        var lim = Math.min(obj.length, 100);
        for (var i = 0; i < lim; i++) {
          out.push({ k: String(i), v: serVal(obj[i], 1) });
        }
        if (obj.length > lim) {
          out.push({ k: "…", v: { t: "str", p: (obj.length - lim) + " more items" } });
        }
        return out;
      }
      var keys = safeKeys(obj);
      var klim = Math.min(keys.length, 100);
      for (var j = 0; j < klim; j++) {
        var key = keys[j];
        try {
          out.push({ k: key, v: serVal(obj[key], 1) });
        } catch (e) {
          out.push({ k: key, v: { t: "err", p: String(e) } });
        }
      }
      if (keys.length > klim) {
        out.push({ k: "…", v: { t: "str", p: (keys.length - klim) + " more keys" } });
      }
    } catch (e) {}
    return out;
  }

  function parseCallSite(skipFrames) {
    try {
      var st = (new Error().stack || "").split("\n");
      for (var i = skipFrames; i < st.length; i++) {
        var line = st[i].trim();
        if (!line || line.indexOf("moz-extension://") !== -1) continue;
        var m = line.match(/(?:@|\()?(https?:\/\/[^\s)]+|file:\/\/[^\s)]+):(\d+):(\d+)\)?$/);
        if (m) {
          var path = m[1];
          try {
            var u = new URL(path);
            var seg = u.pathname.split("/").filter(Boolean).pop() || u.host;
            return seg + ":" + m[2];
          } catch (e) {
            return path + ":" + m[2];
          }
        }
      }
    } catch (e) {}
    return "";
  }

  function pushLog(level, argsList, src, stack, extra) {
    if (!active) return;
    var items = [];
    for (var i = 0; i < argsList.length; i++) {
      items.push(serVal(argsList[i], 0));
    }
    var payload = {
      k: "dtLog",
      lvl: level,
      ts: Date.now(),
      src: src || "",
      st: stack || "",
      args: items,
      gd: groupDepth
    };
    if (extra) {
      for (var ek in extra) {
        if (Object.prototype.hasOwnProperty.call(extra, ek)) payload[ek] = extra[ek];
      }
    }
    emit(payload);
  }

  function buildTableData(data, columns) {
    try {
      if (!data || typeof data !== "object") return null;
      var keys = Array.isArray(data) ? null : safeKeys(data).slice(0, 50);
      var rowsInput = Array.isArray(data) ? data.slice(0, 50) : keys.map(function (k) { return data[k]; });
      var colSet = [];
      var addCol = function (name) {
        if (colSet.length < 12 && colSet.indexOf(name) === -1) colSet.push(name);
      };
      addCol("(index)");
      if (Array.isArray(columns)) {
        for (var ci = 0; ci < columns.length; ci++) addCol(String(columns[ci]));
      } else {
        var hasObj = false;
        for (var ri = 0; ri < rowsInput.length; ri++) {
          var item = rowsInput[ri];
          if (item && typeof item === "object") {
            hasObj = true;
            var rkeys = safeKeys(item);
            for (var rk = 0; rk < rkeys.length; rk++) addCol(rkeys[rk]);
          }
        }
        if (!hasObj) addCol("Value");
      }
      var outRows = [];
      for (var i = 0; i < rowsInput.length; i++) {
        var idxLabel = keys ? String(keys[i]) : String(i);
        var entry = rowsInput[i];
        var row = [];
        for (var cIdx = 0; cIdx < colSet.length; cIdx++) {
          var colName = colSet[cIdx];
          if (colName === "(index)") row.push(trunc(idxLabel, 40));
          else if (entry && typeof entry === "object" && colName in entry) {
            try { row.push(trunc(String(entry[colName]), 80)); } catch (ce) { row.push("[error]"); }
          }
          else if (colName === "Value") {
            try { row.push(trunc(String(entry), 80)); } catch (ve) { row.push("[error]"); }
          }
          else row.push("");
        }
        outRows.push(row);
      }
      return { cols: colSet, rows: outRows };
    } catch (e) {
      return null;
    }
  }

  function installHooks() {
    if (hooked) return;
    hooked = true;

    try {
      var c = W.console;
      if (c) {
        var orig = {};
        var levels = ["log", "info", "warn", "error", "debug", "dir", "table", "trace"];
        levels.forEach(function (lvl) {
          try {
            if (typeof c[lvl] === "function") orig[lvl] = c[lvl].bind(c);
            exportFunction(function () {
              var args = Array.prototype.slice.call(arguments);
              if (orig[lvl]) {
                try { orig[lvl].apply(c, args); } catch (e) {}
              }
              if (active) {
                if (lvl === "table") {
                  var tbl = buildTableData(args[0], args[1]);
                  pushLog("log", args.slice(0, 1), parseCallSite(2), "", tbl ? { tbl: tbl } : null);
                } else {
                  var mapped = lvl === "dir" ? "log" : (lvl === "trace" ? "info" : lvl);
                  var stack = lvl === "trace" ? trunc(new Error().stack || "", MAX_LOG_STR) : "";
                  pushLog(mapped, args, parseCallSite(2), stack);
                }
              }
            }, c, { defineAs: lvl });
          } catch (e) {}
        });

        try {
          var origAssert = typeof c.assert === "function" ? c.assert.bind(c) : null;
          exportFunction(function (cond) {
            var rest = Array.prototype.slice.call(arguments, 1);
            if (origAssert) { try { origAssert.apply(c, arguments); } catch (e) {} }
            if (active && !cond) {
              var msg = rest.length ? rest : ["Assertion failed"];
              if (typeof msg[0] === "string") msg[0] = "Assertion failed: " + msg[0];
              else msg.unshift("Assertion failed:");
              pushLog("error", msg, parseCallSite(2), "");
            }
          }, c, { defineAs: "assert" });
        } catch (e) {}

        try {
          var origClear = typeof c.clear === "function" ? c.clear.bind(c) : null;
          exportFunction(function () {
            if (origClear) { try { origClear(); } catch (e) {} }
            groupDepth = 0;
            if (active) emit({ k: "dtConsoleClear" });
          }, c, { defineAs: "clear" });
        } catch (e) {}

        try {
          exportFunction(function (label) {
            var key = String(label === undefined ? "default" : label);
            timers[key] = performance.now();
          }, c, { defineAs: "time" });
          exportFunction(function (label) {
            var key = String(label === undefined ? "default" : label);
            if (timers[key] !== undefined && active) {
              var ms = (performance.now() - timers[key]).toFixed(2);
              delete timers[key];
              pushLog("info", [key + ": " + ms + " ms"], parseCallSite(2), "");
            }
          }, c, { defineAs: "timeEnd" });
        } catch (e) {}

        try {
          exportFunction(function (label) {
            var key = String(label === undefined ? "default" : label);
            counters[key] = (counters[key] || 0) + 1;
            if (active) pushLog("info", [key + ": " + counters[key]], parseCallSite(2), "");
          }, c, { defineAs: "count" });
          exportFunction(function (label) {
            var key = String(label === undefined ? "default" : label);
            delete counters[key];
          }, c, { defineAs: "countReset" });
        } catch (e) {}

        try {
          ["group", "groupCollapsed"].forEach(function (gn) {
            var origG = typeof c[gn] === "function" ? c[gn].bind(c) : null;
            exportFunction(function () {
              var args = Array.prototype.slice.call(arguments);
              if (origG) { try { origG.apply(c, args); } catch (e) {} }
              if (active) {
                pushLog("info", args.length ? args : ["Group"], parseCallSite(2), "", { gh: true });
                groupDepth = Math.min(groupDepth + 1, 6);
              }
            }, c, { defineAs: gn });
          });
          var origGE = typeof c.groupEnd === "function" ? c.groupEnd.bind(c) : null;
          exportFunction(function () {
            if (origGE) { try { origGE(); } catch (e) {} }
            if (active) groupDepth = Math.max(0, groupDepth - 1);
          }, c, { defineAs: "groupEnd" });
        } catch (e) {}
      }
    } catch (e) {}

    try {
      var cspSeen = Object.create(null);
      W.addEventListener("securitypolicyviolation", exportFunction(function (ev) {
        if (!active) return;
        var blocked = ev.blockedURI || "inline";
        var dir = ev.effectiveDirective || ev.violatedDirective || "policy";
        var src = "CSP";
        if (ev.sourceFile) {
          try {
            var cu = new URL(ev.sourceFile);
            src = "CSP · " + (cu.pathname.split("/").filter(Boolean).pop() || cu.host) + ":" + (ev.lineNumber || 0);
          } catch (e) {
            src = "CSP · " + ev.sourceFile + ":" + (ev.lineNumber || 0);
          }
        }
        var key = blocked + "|" + dir + "|" + src;
        if (cspSeen[key]) return;
        cspSeen[key] = 1;
        var detail = "CSP violation: blocked '" + blocked + "' (" + dir + ")";
        if (ev.sample) detail += " — " + trunc(String(ev.sample), 80);
        pushLog("error", [detail], src, "");
      }, W));
    } catch (e) {}

    try {
      W.addEventListener("error", exportFunction(function (ev) {
        if (!active) return;
        var msg = ev.message || "Uncaught Error";
        var src = "";
        if (ev.filename) {
          try {
            var u = new URL(ev.filename);
            src = (u.pathname.split("/").filter(Boolean).pop() || u.host) + ":" + (ev.lineno || 0);
          } catch (e) { src = ev.filename + ":" + (ev.lineno || 0); }
        }
        var stack = ev.error && ev.error.stack ? trunc(ev.error.stack, MAX_LOG_STR) : "";
        pushLog("error", [msg], src, stack);
      }, W), true);

      W.addEventListener("unhandledrejection", exportFunction(function (ev) {
        if (!active) return;
        var reason = ev.reason;
        var text = reason && reason.message ? ("Unhandled Promise rejection: " + reason.message) : ("Unhandled Promise rejection: " + String(reason));
        var stack = reason && reason.stack ? trunc(reason.stack, MAX_LOG_STR) : "";
        pushLog("error", [text], "", stack);
      }, W));
    } catch (e) {}

    // Lightweight fetch & XHR response-body capture (correlates with background webRequest)
    try {
      if (typeof W.fetch === "function") {
        var origFetch = W.fetch.bind(W);
        exportFunction(function (input, init) {
          var urlStr = "";
          var method = "GET";
          var reqBody = "";
          try {
            if (typeof input === "string") urlStr = input;
            else if (input && input.url) {
              urlStr = input.url;
              if (input.method) method = input.method;
            }
            if (init && init.method) method = init.method;
            if (init && init.body && typeof init.body === "string") reqBody = trunc(init.body, 16384);
            urlStr = new URL(urlStr, W.location.href).href;
          } catch (e) {}

          var reqTs = Date.now();
          var p = origFetch(input, init);
          if (!active) return p;

          try {
            p.then(
              exportFunction(function (res) {
                try {
                  var ct = ((res.headers && res.headers.get("content-type")) || "").toLowerCase();
                  if (ct.indexOf("text/event-stream") !== -1) {
                    emit({ k: "dtNetBody", u: urlStr, mt: method.toUpperCase(), sc: res.status, ts: reqTs, reqB: reqBody, resB: "[Streaming: text/event-stream skipped]" });
                    return;
                  }
                  if (!/text|json|xml|javascript|ecmascript|urlencoded/i.test(ct) && ct !== "") {
                    emit({ k: "dtNetBody", u: urlStr, mt: method.toUpperCase(), sc: res.status, ts: reqTs, reqB: reqBody, resB: "[Binary: " + ct + "]" });
                    return;
                  }
                  var clHeader = res.headers && res.headers.get("content-length");
                  var cl = clHeader ? parseInt(clHeader, 10) : -1;
                  if (cl > MAX_NET_BODY) {
                    emit({ k: "dtNetBody", u: urlStr, mt: method.toUpperCase(), sc: res.status, ts: reqTs, reqB: reqBody, resB: "[Body too large: " + cl + " bytes (limit " + MAX_NET_BODY + ")]" });
                    return;
                  }
                  var cloned = res.clone();
                  if (cloned.body && typeof cloned.body.getReader === "function") {
                    var reader = cloned.body.getReader();
                    var decoder = typeof TextDecoder !== "undefined" ? new TextDecoder("utf-8", { fatal: false }) : null;
                    var total = 0;
                    var out = "";
                    var truncated = false;
                    var readNext = function () {
                      reader.read().then(
                        exportFunction(function (chunk) {
                          try {
                            if (!chunk || chunk.done) {
                              if (decoder) out += decoder.decode();
                              emit({
                                k: "dtNetBody",
                                u: urlStr,
                                mt: method.toUpperCase(),
                                sc: res.status,
                                ts: reqTs,
                                reqB: reqBody,
                                resB: truncated ? (out.slice(0, MAX_NET_BODY) + "… [truncated]") : trunc(out, MAX_NET_BODY)
                              });
                              return;
                            }
                            var bytes = chunk.value;
                            var len = bytes && bytes.byteLength ? bytes.byteLength : 0;
                            total += len;
                            if (decoder && bytes) {
                              out += decodeChunk(decoder, bytes, true);
                            }
                            if (total >= MAX_NET_BODY || out.length >= MAX_NET_BODY) {
                              truncated = true;
                              try { reader.cancel().catch(function () {}); } catch (ce) {}
                              if (decoder) out += decoder.decode();
                              emit({
                                k: "dtNetBody",
                                u: urlStr,
                                mt: method.toUpperCase(),
                                sc: res.status,
                                ts: reqTs,
                                reqB: reqBody,
                                resB: out.slice(0, MAX_NET_BODY) + "… [truncated]"
                              });
                              return;
                            }
                            readNext();
                          } catch (re) {
                            try { reader.cancel().catch(function () {}); } catch (ce2) {}
                          }
                        }, W),
                        exportFunction(function () {
                          try { reader.cancel().catch(function () {}); } catch (ce3) {}
                        }, W)
                      );
                    };
                    readNext();
                  } else if (cl >= 0 && cl <= MAX_NET_BODY) {
                    cloned.text().then(
                      exportFunction(function (txt) {
                        emit({ k: "dtNetBody", u: urlStr, mt: method.toUpperCase(), sc: res.status, ts: reqTs, reqB: reqBody, resB: trunc(txt, MAX_NET_BODY) });
                      }, W),
                      exportFunction(function () {}, W)
                    );
                  } else {
                    emit({ k: "dtNetBody", u: urlStr, mt: method.toUpperCase(), sc: res.status, ts: reqTs, reqB: reqBody, resB: "[Response skipped: unknown size without stream reader]" });
                  }
                } catch (e2) {}
              }, W),
              exportFunction(function () {}, W)
            );
          } catch (e3) {}
          return p;
        }, W, { defineAs: "fetch" });
      }
    } catch (e) {}

    try {
      var XHR = W.XMLHttpRequest;
      if (XHR && XHR.prototype) {
        var origOpen = XHR.prototype.open;
        var origSend = XHR.prototype.send;
        exportFunction(function (method, url) {
          try {
            this.__mfMethod = String(method || "GET").toUpperCase();
            this.__mfUrl = new URL(String(url), W.location.href).href;
          } catch (e) {}
          return origOpen.apply(this, arguments);
        }, XHR.prototype, { defineAs: "open" });

        exportFunction(function (body) {
          var self = this;
          try {
            if (active) self.__mfReqTs = Date.now();
            if (active && typeof body === "string") self.__mfReqBody = trunc(body, 16384);
            if (active && !self.__mfHooked) {
              self.__mfHooked = true;
              self.addEventListener("loadend", exportFunction(function () {
                if (!active) return;
                try {
                  var ct = "";
                  var cl = -1;
                  try {
                    ct = (self.getResponseHeader && self.getResponseHeader("content-type")) || "";
                    var clH = self.getResponseHeader && self.getResponseHeader("content-length");
                    if (clH) cl = parseInt(clH, 10);
                  } catch (he) {}
                  var rt = self.responseType;
                  var resBody = "";
                  if (ct.toLowerCase().indexOf("text/event-stream") !== -1) {
                    resBody = "[Streaming: text/event-stream skipped]";
                  } else if (cl > MAX_NET_BODY) {
                    resBody = "[Body too large: " + cl + " bytes (limit " + MAX_NET_BODY + ")]";
                  } else if (!rt || rt === "text") {
                    resBody = trunc(self.responseText || "", MAX_NET_BODY);
                  } else if (rt === "json") {
                    try {
                      var s = JSON.stringify(self.response);
                      resBody = s !== undefined ? trunc(s, MAX_NET_BODY) : "";
                    } catch (je) {
                      resBody = "[JSON serialization skipped]";
                    }
                  } else {
                    resBody = "[" + rt + "]";
                  }
                  emit({
                    k: "dtNetBody",
                    u: self.__mfUrl || self.responseURL || "",
                    mt: self.__mfMethod || "GET",
                    sc: self.status || 0,
                    ts: self.__mfReqTs || Date.now(),
                    reqB: self.__mfReqBody || "",
                    resB: resBody
                  });
                } catch (e) {}
              }, W));
            }
          } catch (e) {}
          return origSend.apply(this, arguments);
        }, XHR.prototype, { defineAs: "send" });
      }
    } catch (e) {}
  }

  function evalRepl(cmdId, code) {
    var trimmed = (code || "").trim();
    if (!trimmed) {
      emit({ k: "dtEvalRes", id: cmdId, ok: true, v: { t: "undef", p: "undefined" } });
      return;
    }

    var prevDollar0 = W.$0;
    var prevLast = W.$_;
    var prevQ = W.$;
    var prevQQ = W.$$;
    var hadDollar0 = "$0" in W;
    var hadLast = "$_" in W;
    var hadQ = "$" in W;
    var hadQQ = "$$" in W;

    try {
      W.$0 = selectedNode;
      W.$_ = lastEvalResult;
      if (!hadQ) exportFunction(function (sel) { return document.querySelector(sel); }, W, { defineAs: "$" });
      if (!hadQQ) exportFunction(function (sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); }, W, { defineAs: "$$" });
    } catch (e) {}

    function restoreGlobals() {
      try {
        if (hadDollar0) W.$0 = prevDollar0; else delete W.$0;
        if (hadLast) W.$_ = prevLast; else delete W.$_;
        if (!hadQ) delete W.$;
        if (!hadQQ) delete W.$$;
      } catch (e) {}
    }

    var result;
    var evalFailedCsp = false;
    try {
      if (/\bawait\b/.test(trimmed)) {
        try {
          result = W.eval("(async function(){ return (" + trimmed + "); })()");
        } catch (synErr) {
          result = W.eval("(async function(){ " + trimmed + " })()");
        }
      } else {
        try {
          result = W.eval("(" + trimmed + ")");
        } catch (synErr2) {
          result = W.eval(trimmed);
        }
      }
      restoreGlobals();
    } catch (err) {
      restoreGlobals();
      var msg = String(err && err.message ? err.message : err);
      if (/CSP|unsafe-eval|EvalError|call to eval|blocked/i.test(msg)) {
        evalFailedCsp = true;
      } else {
        emit({ k: "dtEvalRes", id: cmdId, ok: false, v: serVal(err, 0) });
        return;
      }
    }

    if (evalFailedCsp) {
      // Safe non-eval fallback for common expressions under strict CSP
      try {
        var fallback = evalCspFallback(trimmed);
        if (fallback.handled) {
          lastEvalResult = fallback.val;
          emit({ k: "dtEvalRes", id: cmdId, ok: true, v: serVal(fallback.val, 0) });
          return;
        }
      } catch (e2) {
        emit({ k: "dtEvalRes", id: cmdId, ok: false, v: serVal(e2, 0) });
        return;
      }
      emit({
        k: "dtEvalRes",
        id: cmdId,
        ok: false,
        v: { t: "err", p: "EvalError: Content-Security-Policy blocks eval() on this page (only property paths & $0 / document queries can run).", st: "" }
      });
      return;
    }

    if (result && typeof result.then === "function") {
      emit({ k: "dtEvalRes", id: cmdId, ok: true, pending: true, v: { t: "obj", p: "Promise { <pending> }" } });
      try {
        result.then(
          exportFunction(function (resolved) {
            lastEvalResult = resolved;
            emit({ k: "dtEvalAsync", id: cmdId, ok: true, v: serVal(resolved, 0) });
          }, W),
          exportFunction(function (rejected) {
            emit({ k: "dtEvalAsync", id: cmdId, ok: false, v: serVal(rejected, 0) });
          }, W)
        );
      } catch (e) {}
      return;
    }

    lastEvalResult = result;
    emit({ k: "dtEvalRes", id: cmdId, ok: true, v: serVal(result, 0) });
  }

  function evalCspFallback(expr) {
    if (expr === "$0") return { handled: true, val: selectedNode };
    if (expr === "$_") return { handled: true, val: lastEvalResult };
    var qm = expr.match(/^(?:document\.querySelector|\$)\(\s*(['"])(.*?)\1\s*\)$/);
    if (qm) return { handled: true, val: document.querySelector(qm[2]) };
    var qam = expr.match(/^(?:document\.querySelectorAll|\$\$)\(\s*(['"])(.*?)\1\s*\)$/);
    if (qam) return { handled: true, val: Array.prototype.slice.call(document.querySelectorAll(qam[2])) };
    if (/^[A-Za-z_$][\w$]*(\.[A-Za-z_$][\w$]*)*$/.test(expr)) {
      var parts = expr.split(".");
      var cur = parts[0] === "window" ? W : (parts[0] === "$0" ? selectedNode : (parts[0] === "$_" ? lastEvalResult : W[parts[0]]));
      for (var i = 1; i < parts.length; i++) {
        if (cur === null || cur === undefined) return { handled: true, val: undefined };
        cur = cur[parts[i]];
      }
      return { handled: true, val: cur };
    }
    return { handled: false };
  }

  // ---- DOM Inspector ----
  function describeNode(node, depth) {
    if (!node) return null;
    if (node.nodeType === 3) {
      var txt = (node.nodeValue || "").trim();
      if (!txt) return null;
      return { nid: ensureNodeId(node), nt: 3, tag: "#text", txt: trunc(txt, 140), cc: 0 };
    }
    if (node.nodeType === 8) {
      return { nid: ensureNodeId(node), nt: 8, tag: "<!--", txt: trunc(node.nodeValue || "", 120), cc: 0 };
    }
    if (node.nodeType !== 1) return null;
    if (node.id && node.id.indexOf("__modafox_dt_") === 0) return null;

    var attrs = [];
    if (node.attributes) {
      for (var i = 0; i < Math.min(node.attributes.length, 24); i++) {
        var a = node.attributes[i];
        attrs.push({ n: a.name, v: trunc(a.value, 160) });
      }
    }

    var childNodes = node.childNodes;
    var meaningfulChildren = [];
    var inlineText = "";
    var cc = 0;
    for (var j = 0; j < childNodes.length; j++) {
      var ch = childNodes[j];
      if (ch.nodeType === 3) {
        var t = (ch.nodeValue || "").trim();
        if (t) {
          cc++;
          if (!inlineText && childNodes.length === 1) inlineText = trunc(t, 100);
          if (depth > 0) meaningfulChildren.push(describeNode(ch, 0));
        }
      } else if (ch.nodeType === 1 || ch.nodeType === 8) {
        if (ch.nodeType === 1 && ch.id && ch.id.indexOf("__modafox_dt_") === 0) continue;
        cc++;
        if (depth > 0 && meaningfulChildren.length < 80) {
          var desc = describeNode(ch, depth - 1);
          if (desc) meaningfulChildren.push(desc);
        }
      }
    }

    return {
      nid: ensureNodeId(node),
      nt: 1,
      tag: node.tagName.toLowerCase(),
      id: node.id || "",
      cls: typeof node.className === "string" ? trunc(node.className.trim(), 120) : "",
      attrs: attrs,
      cc: cc,
      txt: inlineText,
      ch: depth > 0 ? meaningfulChildren : null
    };
  }

  function buildNodePath(node) {
    var path = [];
    var cur = node;
    while (cur && cur.nodeType === 1) {
      path.unshift(ensureNodeId(cur));
      cur = cur.parentElement;
    }
    return path;
  }

  function cssSelectorFor(el) {
    if (!el || el.nodeType !== 1) return "";
    if (el.id) return "#" + CSS.escape(el.id);
    var parts = [];
    var cur = el;
    while (cur && cur.nodeType === 1 && cur !== document.documentElement) {
      var seg = cur.tagName.toLowerCase();
      if (cur.id) {
        parts.unshift("#" + CSS.escape(cur.id));
        break;
      }
      var cls = typeof cur.className === "string" ? cur.className.trim().split(/\s+/).filter(Boolean).slice(0, 2) : [];
      if (cls.length) seg += "." + cls.map(function (c) { return CSS.escape(c); }).join(".");
      var parent = cur.parentElement;
      if (parent) {
        var sibs = Array.prototype.filter.call(parent.children, function (c) { return c.tagName === cur.tagName; });
        if (sibs.length > 1) seg += ":nth-of-type(" + (sibs.indexOf(cur) + 1) + ")";
      }
      parts.unshift(seg);
      cur = parent;
    }
    return parts.join(" > ");
  }

  function xpathFor(el) {
    if (!el || el.nodeType !== 1) return "";
    if (el.id) return "//*[@id=" + JSON.stringify(el.id) + "]";
    var parts = [];
    var cur = el;
    while (cur && cur.nodeType === 1) {
      var tag = cur.tagName.toLowerCase();
      var idx = 1;
      var sib = cur.previousElementSibling;
      while (sib) {
        if (sib.tagName === cur.tagName) idx++;
        sib = sib.previousElementSibling;
      }
      var hasSameNext = false;
      var ns = cur.nextElementSibling;
      while (ns) {
        if (ns.tagName === cur.tagName) { hasSameNext = true; break; }
        ns = ns.nextElementSibling;
      }
      parts.unshift(idx > 1 || hasSameNext ? tag + "[" + idx + "]" : tag);
      cur = cur.parentElement;
    }
    return "/" + parts.join("/");
  }

  function pushDomUndo(entry) {
    domUndoStack.push(entry);
    if (domUndoStack.length > 10) domUndoStack.shift();
  }

  function applyPseudoStyles() {
    var existing = document.getElementById("__modafox_dt_pseudo");
    var cssLines = [];
    var keys = Object.keys(forcedPseudo);
    for (var k = 0; k < keys.length; k++) {
      var nid = Number(keys[k]);
      var el = getNode(nid);
      if (!el || el.nodeType !== 1) continue;
      var flags = forcedPseudo[nid] || {};
      var states = ["hover", "focus", "active"];
      for (var si = 0; si < states.length; si++) {
        var st = states[si];
        var attr = "data-mf-dt-" + st;
        if (flags[st]) el.setAttribute(attr, "1");
        else el.removeAttribute(attr);
      }
    }
    try {
      var sheets = document.styleSheets;
      var pseudoRe = /:(hover|focus|active)\b/g;
      for (var s = 0; s < sheets.length; s++) {
        var sheet = sheets[s];
        if (sheet.ownerNode && sheet.ownerNode.id === "__modafox_dt_pseudo") continue;
        var rules;
        try { rules = sheet.cssRules; } catch (e) { continue; }
        if (!rules) continue;
        for (var r = 0; r < rules.length && cssLines.length < 200; r++) {
          var rule = rules[r];
          if (!rule.selectorText || !rule.style || !pseudoRe.test(rule.selectorText)) continue;
          pseudoRe.lastIndex = 0;
          var replaced = rule.selectorText.replace(pseudoRe, function (_, p) {
            return "[data-mf-dt-" + p + '="1"]';
          });
          cssLines.push(replaced + " { " + rule.style.cssText + " }");
        }
      }
    } catch (e) {}
    if (!cssLines.length) {
      if (existing) existing.remove();
      return;
    }
    if (!existing) {
      existing = document.createElement("style");
      existing.id = "__modafox_dt_pseudo";
      (document.head || document.documentElement).appendChild(existing);
    }
    existing.textContent = cssLines.join("\n");
  }

  function clearPseudoStyles() {
    var keys = Object.keys(forcedPseudo);
    for (var i = 0; i < keys.length; i++) {
      var el = getNode(Number(keys[i]));
      if (el && el.nodeType === 1) {
        el.removeAttribute("data-mf-dt-hover");
        el.removeAttribute("data-mf-dt-focus");
        el.removeAttribute("data-mf-dt-active");
      }
    }
    forcedPseudo = {};
    var existing = document.getElementById("__modafox_dt_pseudo");
    if (existing) existing.remove();
  }

  var KEY_COMPUTED_PROPS = [
    "display", "position", "box-sizing", "width", "height",
    "margin-top", "margin-right", "margin-bottom", "margin-left",
    "padding-top", "padding-right", "padding-bottom", "padding-left",
    "border-top-width", "border-right-width", "border-bottom-width", "border-left-width",
    "color", "background-color", "font-family", "font-size", "font-weight", "line-height",
    "text-align", "flex-direction", "justify-content", "align-items", "gap",
    "grid-template-columns", "z-index", "opacity", "overflow", "visibility", "pointer-events"
  ];

  function inspectStyles(nid, allComputed) {
    var el = getNode(nid);
    if (!el || el.nodeType !== 1) return null;
    selectedNode = el;

    var rect = el.getBoundingClientRect();
    var cs = W.getComputedStyle(el);

    var box = {
      w: Math.round(rect.width * 10) / 10,
      h: Math.round(rect.height * 10) / 10,
      x: Math.round(rect.left * 10) / 10,
      y: Math.round(rect.top * 10) / 10,
      pos: cs.position || "static",
      posT: cs.top || "auto", posR: cs.right || "auto", posB: cs.bottom || "auto", posL: cs.left || "auto",
      mt: cs.marginTop, mr: cs.marginRight, mb: cs.marginBottom, ml: cs.marginLeft,
      bt: cs.borderTopWidth, br: cs.borderRightWidth, bb: cs.borderBottomWidth, bl: cs.borderLeftWidth,
      pt: cs.paddingTop, pr: cs.paddingRight, pb: cs.paddingBottom, pl: cs.paddingLeft
    };

    var inline = [];
    for (var i = 0; i < el.style.length; i++) {
      var prop = el.style[i];
      inline.push({
        n: prop,
        v: el.style.getPropertyValue(prop),
        imp: el.style.getPropertyPriority(prop) === "important"
      });
    }

    var rules = [];
    var blockedSheets = 0;
    try {
      var sheets = document.styleSheets;
      for (var s = 0; s < sheets.length && rules.length < 40; s++) {
        var sheet = sheets[s];
        var cssRules;
        try { cssRules = sheet.cssRules; } catch (secErr) { blockedSheets++; continue; }
        if (!cssRules) continue;
        var sourceLabel = "inline";
        if (sheet.href) {
          try {
            var u = new URL(sheet.href);
            sourceLabel = u.pathname.split("/").filter(Boolean).pop() || u.host;
          } catch (e) { sourceLabel = sheet.href; }
        }
        collectMatchingRules(el, cssRules, sourceLabel, rules);
      }
    } catch (e) {}

    rules.sort(function (a, b) {
      if (b._spec !== a._spec) return b._spec - a._spec;
      return b._ord - a._ord;
    });
    for (var ri = 0; ri < rules.length; ri++) {
      delete rules[ri]._spec;
      delete rules[ri]._ord;
    }

    var computed = [];
    if (allComputed) {
      for (var k = 0; k < Math.min(cs.length, 300); k++) {
        var pn = cs[k];
        computed.push({ n: pn, v: cs.getPropertyValue(pn) });
      }
    } else {
      for (var p = 0; p < KEY_COMPUTED_PROPS.length; p++) {
        var kp = KEY_COMPUTED_PROPS[p];
        computed.push({ n: kp, v: cs.getPropertyValue(kp) });
      }
    }

    return {
      nid: nid,
      sel: cssSelectorFor(el),
      box: box,
      inline: inline,
      rules: rules,
      blockedSheets: blockedSheets,
      computed: computed
    };
  }

  function selectorSpecificity(sel) {
    try {
      var best = 0;
      var parts = String(sel || "").split(",");
      for (var i = 0; i < parts.length; i++) {
        var s = parts[i].trim();
        var ids = (s.match(/#[A-Za-z_-][\w-]*/g) || []).length;
        var cls = (s.match(/\.[A-Za-z_-][\w-]*/g) || []).length;
        var attrs = (s.match(/\[[^\]]+\]/g) || []).length;
        var pseudos = (s.match(/:[A-Za-z-]+/g) || []).length;
        var tags = (s.replace(/#[A-Za-z_-][\w-]*|\.[A-Za-z_-][\w-]*|\[[^\]]+\]|::?[A-Za-z-]+(\([^)]*\))?/g, " ").match(/\b[A-Za-z][A-Za-z0-9-]*\b/g) || []).length;
        var score = ids * 10000 + (cls + attrs + pseudos) * 100 + tags;
        if (score > best) best = score;
      }
      return best;
    } catch (e) {
      return 0;
    }
  }

  function collectMatchingRules(el, cssRules, sourceLabel, out) {
    for (var i = 0; i < cssRules.length && out.length < 40; i++) {
      var r = cssRules[i];
      if (r.type === 1 && r.selectorText) {
        try {
          if (el.matches(r.selectorText)) {
            var decls = [];
            for (var j = 0; j < r.style.length; j++) {
              var pn = r.style[j];
              decls.push({ n: pn, v: r.style.getPropertyValue(pn), imp: r.style.getPropertyPriority(pn) === "important" });
            }
            if (decls.length) {
              out.push({
                sel: r.selectorText,
                src: sourceLabel,
                decls: decls,
                _spec: selectorSpecificity(r.selectorText),
                _ord: out.length
              });
            }
          }
        } catch (e) {}
      } else if (r.cssRules) {
        collectMatchingRules(el, r.cssRules, sourceLabel, out);
      }
    }
  }

  // ---- Persistent Passive Element Highlight Overlay ----
  var hlState = null;
  var hlRaf = 0;

  function ensureHighlightOverlay() {
    if (hlState && hlState.root && hlState.root.isConnected) return hlState;
    var root = document.createElement("div");
    root.id = "__modafox_dt_highlight";
    root.style.cssText = "position:fixed;inset:0;z-index:2147483646;pointer-events:none;background:transparent;";

    function mkBox(bg, border) {
      var d = document.createElement("div");
      d.style.cssText = "position:fixed;display:none;pointer-events:none;box-sizing:border-box;background:" + bg + ";" + (border ? "border:" + border + ";" : "");
      root.appendChild(d);
      return d;
    }

    var marginBox = mkBox("rgba(246,178,107,0.28)", "1px dashed rgba(230,145,56,0.85)");
    var paddingBox = mkBox("rgba(147,196,125,0.28)", "1px solid rgba(106,168,79,0.80)");
    var contentBox = mkBox("rgba(111,168,220,0.36)", "2px solid rgba(61,133,198,0.95)");

    var tooltip = document.createElement("div");
    tooltip.style.cssText = "position:fixed;display:none;pointer-events:none;padding:3px 8px;border-radius:6px;background:#18181b;color:#f4f4f5;font:600 10.5px/1.35 monospace;box-shadow:0 2px 10px rgba(0,0,0,0.42);max-width:260px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;border:1px solid rgba(111,168,220,0.55);";
    root.appendChild(tooltip);

    (document.documentElement || document.body).appendChild(root);

    var onReflow = function () {
      if (!hlState || !hlState.target || hlRaf) return;
      hlRaf = requestAnimationFrame(function () {
        hlRaf = 0;
        if (hlState && hlState.target) positionBoxOverlay(hlState, hlState.target);
      });
    };
    window.addEventListener("scroll", onReflow, true);
    window.addEventListener("resize", onReflow, true);

    hlState = { root: root, marginBox: marginBox, paddingBox: paddingBox, contentBox: contentBox, tooltip: tooltip, target: null, layer: "all", onReflow: onReflow };
    return hlState;
  }

  function positionBoxOverlay(state, el) {
    if (!state || !el || el.nodeType !== 1 || !el.isConnected) {
      if (state) {
        state.marginBox.style.display = "none";
        state.paddingBox.style.display = "none";
        state.contentBox.style.display = "none";
        state.tooltip.style.display = "none";
      }
      return;
    }
    var layer = state.layer || "all";
    var r = el.getBoundingClientRect();
    var cs = W.getComputedStyle(el);
    var mt = pxNum(cs.marginTop), mr = pxNum(cs.marginRight), mb = pxNum(cs.marginBottom), ml = pxNum(cs.marginLeft);
    var pt = pxNum(cs.paddingTop), pr = pxNum(cs.paddingRight), pb = pxNum(cs.paddingBottom), pl = pxNum(cs.paddingLeft);

    var mEl = state.marginBox;
    mEl.style.left = (r.left - ml) + "px";
    mEl.style.top = (r.top - mt) + "px";
    mEl.style.width = Math.max(0, r.width + ml + mr) + "px";
    mEl.style.height = Math.max(0, r.height + mt + mb) + "px";
    mEl.style.display = (layer === "all" || layer === "margin") ? "block" : "none";

    var pEl = state.paddingBox;
    pEl.style.left = r.left + "px";
    pEl.style.top = r.top + "px";
    pEl.style.width = Math.max(0, r.width) + "px";
    pEl.style.height = Math.max(0, r.height) + "px";
    pEl.style.display = (layer === "all" || layer === "padding" || layer === "border") ? "block" : "none";
    pEl.style.background = layer === "border" ? "rgba(255,229,153,0.42)" : "rgba(147,196,125,0.28)";
    pEl.style.border = layer === "border" ? "2px solid rgba(241,194,50,0.95)" : "1px solid rgba(106,168,79,0.80)";

    var cEl = state.contentBox;
    cEl.style.left = (r.left + pl) + "px";
    cEl.style.top = (r.top + pt) + "px";
    cEl.style.width = Math.max(0, r.width - pl - pr) + "px";
    cEl.style.height = Math.max(0, r.height - pt - pb) + "px";
    cEl.style.display = (layer === "all" || layer === "content") ? "block" : "none";

    var tip = state.tooltip;
    tip.textContent = tagSummary(el) + "  " + Math.round(r.width) + " × " + Math.round(r.height);
    var tipTop = r.top > 36 ? (r.top - 26) : (r.bottom + 6);
    if (tipTop + 26 > window.innerHeight) tipTop = 8;
    var tipLeft = Math.max(8, Math.min(r.left, window.innerWidth - 260));
    tip.style.left = tipLeft + "px";
    tip.style.top = tipTop + "px";
    tip.style.display = "block";
  }

  function showHighlight(el, layer) {
    if (!el || el.nodeType !== 1 || !el.isConnected) {
      hideHighlight();
      return;
    }
    var st = ensureHighlightOverlay();
    st.target = el;
    st.layer = layer || "all";
    positionBoxOverlay(st, el);
  }

  function scrollElementIntoView(el) {
    if (!el || el.nodeType !== 1 || !el.isConnected) return;
    var hasScrollParent = false;
    var p = el.parentElement;
    while (p && p !== document.body && p !== document.documentElement) {
      try {
        var pcs = W.getComputedStyle(p);
        var ov = (pcs.overflowY || "") + " " + (pcs.overflow || "");
        if (/(auto|scroll)/.test(ov) && p.scrollHeight > p.clientHeight + 4) {
          hasScrollParent = true;
          break;
        }
      } catch (e) {}
      p = p.parentElement;
    }
    if (hasScrollParent) {
      el.scrollIntoView({ behavior: "smooth", block: "start", inline: "nearest" });
    } else {
      var r = el.getBoundingClientRect();
      var visibleH = Math.max(120, Math.round(window.innerHeight * 0.52));
      var targetY = r.height >= visibleH
        ? (window.scrollY + r.top - 16)
        : (window.scrollY + r.top - (visibleH - r.height) / 2);
      try {
        window.scrollTo({ top: Math.max(0, targetY), behavior: "smooth" });
      } catch (e) {
        el.scrollIntoView({ behavior: "smooth", block: "start", inline: "nearest" });
      }
    }
    showHighlight(el);
    var st = hlState;
    if (st && st.contentBox) {
      st.contentBox.style.transition = "box-shadow 220ms ease, background-color 220ms ease";
      st.contentBox.style.boxShadow = "0 0 0 4px rgba(61,133,198,0.65)";
      st.contentBox.style.background = "rgba(111,168,220,0.58)";
      setTimeout(function () {
        if (hlState && hlState.contentBox) {
          hlState.contentBox.style.boxShadow = "";
          hlState.contentBox.style.background = "rgba(111,168,220,0.36)";
        }
      }, 650);
    }
    setTimeout(function () { if (hlState && hlState.target === el) positionBoxOverlay(hlState, el); }, 320);
    setTimeout(function () { if (hlState && hlState.target === el) positionBoxOverlay(hlState, el); }, 680);
  }

  function hideHighlight() {
    if (!hlState) return;
    if (hlRaf) { try { cancelAnimationFrame(hlRaf); } catch (e) {} hlRaf = 0; }
    try { window.removeEventListener("scroll", hlState.onReflow, true); } catch (e) {}
    try { window.removeEventListener("resize", hlState.onReflow, true); } catch (e) {}
    try { hlState.root.remove(); } catch (e) {}
    hlState = null;
  }

  // ---- Tap-to-Inspect Box-Model Picker ----
  var pickerState = null;

  function deepElementFromPoint(x, y) {
    var el = document.elementFromPoint(x, y);
    while (el && el.shadowRoot) {
      var inner = el.shadowRoot.elementFromPoint(x, y);
      if (!inner || inner === el) break;
      el = inner;
    }
    return el;
  }

  function pxNum(v) {
    var n = parseFloat(v);
    return isFinite(n) ? n : 0;
  }

  function updatePickerBox(el) {
    if (!pickerState || !el || el.nodeType !== 1) return;
    pickerState.target = el;
    positionBoxOverlay(pickerState, el);
  }

  function stopPicker() {
    if (!pickerState) return;
    try { pickerState.root.remove(); } catch (e) {}
    pickerState = null;
  }

  function startPicker() {
    stopPicker();
    var root = document.createElement("div");
    root.id = "__modafox_dt_picker";
    root.style.cssText = "position:fixed;inset:0;z-index:2147483647;touch-action:none;pointer-events:auto;background:transparent;";

    function mkBox(bg, border) {
      var d = document.createElement("div");
      d.style.cssText = "position:fixed;display:none;pointer-events:none;box-sizing:border-box;background:" + bg + ";" + (border ? "border:" + border + ";" : "");
      root.appendChild(d);
      return d;
    }

    var marginBox = mkBox("rgba(246,178,107,0.38)", "1px dashed rgba(230,145,56,0.9)");
    var paddingBox = mkBox("rgba(147,196,125,0.38)", "1px solid rgba(106,168,79,0.85)");
    var contentBox = mkBox("rgba(111,168,220,0.48)", "1.5px solid rgba(61,133,198,0.95)");

    var tooltip = document.createElement("div");
    tooltip.style.cssText = "position:fixed;display:none;pointer-events:none;padding:3px 8px;border-radius:6px;background:#1e1e24;color:#fff;font:600 11px/1.4 monospace;box-shadow:0 2px 8px rgba(0,0,0,0.35);max-width:260px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;";
    root.appendChild(tooltip);

    pickerState = { root: root, marginBox: marginBox, paddingBox: paddingBox, contentBox: contentBox, tooltip: tooltip, target: null };

    function hitAt(clientX, clientY) {
      root.style.pointerEvents = "none";
      var el = deepElementFromPoint(clientX, clientY);
      root.style.pointerEvents = "auto";
      if (el && el.id && el.id.indexOf("__modafox_dt_") === 0) return;
      if (el) updatePickerBox(el);
    }

    function onMove(ev) {
      ev.preventDefault();
      var pt = ev.touches && ev.touches[0] ? ev.touches[0] : ev;
      hitAt(pt.clientX, pt.clientY);
    }

    function onEnd(ev) {
      ev.preventDefault();
      var pt = ev.changedTouches && ev.changedTouches[0] ? ev.changedTouches[0] : ev;
      hitAt(pt.clientX, pt.clientY);
      var picked = pickerState && pickerState.target;
      stopPicker();
      if (picked) {
        selectedNode = picked;
        showHighlight(picked);
        var nid = ensureNodeId(picked);
        emit({
          k: "dtPicked",
          nid: nid,
          path: buildNodePath(picked),
          root: describeNode(document.documentElement, 1),
          styles: inspectStyles(nid, false)
        });
      } else {
        emit({ k: "dtPickerCancelled" });
      }
    }

    root.addEventListener("touchstart", onMove, { passive: false });
    root.addEventListener("touchmove", onMove, { passive: false });
    root.addEventListener("touchend", onEnd, { passive: false });
    root.addEventListener("pointerdown", onMove);
    root.addEventListener("pointermove", onMove);
    root.addEventListener("pointerup", onEnd);

    (document.documentElement || document.body).appendChild(root);
  }

  // ---- Storage & Page Info ----
  function listStorage(kind) {
    var out = [];
    try {
      var st = kind === "session" ? W.sessionStorage : W.localStorage;
      if (!st) return out;
      for (var i = 0; i < Math.min(st.length, 300); i++) {
        var key = st.key(i);
        out.push({ k: key, v: trunc(st.getItem(key) || "", 4000) });
      }
    } catch (e) {}
    return out;
  }

  function storageOp(kind, op, key, val) {
    try {
      var st = kind === "session" ? W.sessionStorage : W.localStorage;
      if (!st) return false;
      if (op === "set") st.setItem(key, val || "");
      else if (op === "del") st.removeItem(key);
      else if (op === "clear") st.clear();
      return true;
    } catch (e) { return false; }
  }

  async function readPageInfo() {
    var nav = null;
    try {
      var entries = performance.getEntriesByType("navigation");
      if (entries && entries.length) {
        var e = entries[0];
        nav = {
          type: e.type || "",
          dns: Math.max(0, Math.round(e.domainLookupEnd - e.domainLookupStart)),
          tcp: Math.max(0, Math.round(e.connectEnd - e.connectStart)),
          ttfb: Math.max(0, Math.round(e.responseStart - e.requestStart)),
          dcl: Math.max(0, Math.round(e.domContentLoadedEventEnd - e.startTime)),
          load: Math.max(0, Math.round(e.loadEventEnd - e.startTime))
        };
      }
    } catch (e) {}

    var swCount = 0;
    try {
      if (navigator.serviceWorker && navigator.serviceWorker.getRegistrations) {
        var regs = await navigator.serviceWorker.getRegistrations();
        swCount = regs ? regs.length : 0;
      }
    } catch (e) {}

    return {
      url: location.href,
      origin: location.origin,
      title: document.title || "",
      charset: document.characterSet || "",
      compat: document.compatMode || "",
      vw: window.innerWidth,
      vh: window.innerHeight,
      dpr: window.devicePixelRatio || 1,
      ua: navigator.userAgent || "",
      swCount: swCount,
      nav: nav
    };
  }

  async function readAppSnapshot() {
    var sws = [];
    try {
      if (navigator.serviceWorker && navigator.serviceWorker.getRegistrations) {
        var regs = await navigator.serviceWorker.getRegistrations();
        for (var i = 0; i < Math.min(regs.length, 20); i++) {
          var r = regs[i];
          var worker = r.active || r.waiting || r.installing;
          sws.push({
            scope: r.scope || "",
            script: (worker && worker.scriptURL) || "",
            state: (worker && worker.state) || "registered"
          });
        }
      }
    } catch (e) {}

    var cacheList = [];
    try {
      if (typeof W.caches !== "undefined" && W.caches && W.caches.keys) {
        var cNames = await W.caches.keys();
        for (var ci = 0; ci < Math.min(cNames.length, 30); ci++) {
          var count = 0;
          try {
            var cObj = await W.caches.open(cNames[ci]);
            var keys = await cObj.keys();
            count = keys ? keys.length : 0;
          } catch (ce) {}
          cacheList.push({ name: cNames[ci], count: count });
        }
      }
    } catch (e) {}

    var idbList = [];
    try {
      if (W.indexedDB && typeof W.indexedDB.databases === "function") {
        var dbs = await W.indexedDB.databases();
        for (var di = 0; di < Math.min(dbs.length, 30); di++) {
          if (dbs[di] && dbs[di].name) {
            idbList.push({ name: dbs[di].name, ver: dbs[di].version || 0 });
          }
        }
      }
    } catch (e) {}

    var manifestUrl = "";
    var manifestJson = "";
    try {
      var link = document.querySelector('link[rel="manifest"]');
      if (link && link.href) {
        manifestUrl = link.href;
        var mRes = await extFetch(manifestUrl, { credentials: "same-origin" });
        if (mRes && mRes.ok) {
          var txt = await mRes.text();
          manifestJson = txt.slice(0, 65536);
        }
      }
    } catch (e) {}

    return {
      sws: sws,
      caches: cacheList,
      idbs: idbList,
      manifestUrl: manifestUrl,
      manifestJson: manifestJson
    };
  }

  async function runAppOp(op, target) {
    if (op === "unregisterSw" && target) {
      if (navigator.serviceWorker && navigator.serviceWorker.getRegistrations) {
        var regs = await navigator.serviceWorker.getRegistrations();
        for (var i = 0; i < regs.length; i++) {
          if (regs[i].scope === target) await regs[i].unregister();
        }
      }
    } else if (op === "deleteCache" && target) {
      if (typeof W.caches !== "undefined" && W.caches && W.caches.delete) {
        await W.caches.delete(target);
      }
    } else if (op === "deleteIdb" && target) {
      if (W.indexedDB && W.indexedDB.deleteDatabase) {
        await new Promise(function (resolve) {
          try {
            var req = W.indexedDB.deleteDatabase(target);
            req.onsuccess = resolve;
            req.onerror = resolve;
            req.onblocked = resolve;
            setTimeout(resolve, 1500);
          } catch (e) { resolve(); }
        });
      }
    } else if (op === "clearSiteData") {
      try { if (W.localStorage) W.localStorage.clear(); } catch (e) {}
      try { if (W.sessionStorage) W.sessionStorage.clear(); } catch (e) {}
      try {
        if (typeof W.caches !== "undefined" && W.caches && W.caches.keys) {
          var cKeys = await W.caches.keys();
          for (var c = 0; c < cKeys.length; c++) {
            try { await W.caches.delete(cKeys[c]); } catch (ce) {}
          }
        }
      } catch (e) {}
      try {
        if (navigator.serviceWorker && navigator.serviceWorker.getRegistrations) {
          var swRegs = await navigator.serviceWorker.getRegistrations();
          for (var s = 0; s < swRegs.length; s++) {
            try { await swRegs[s].unregister(); } catch (se) {}
          }
        }
      } catch (e) {}
    }
    return await readAppSnapshot();
  }

  function readAuditSnapshot() {
    var fcp = -1;
    var lcp = vitalsState.lcp;
    var cls = vitalsState.cls;
    var longTasks = vitalsState.longTasks;
    try {
      var paints = performance.getEntriesByType("paint") || [];
      for (var i = 0; i < paints.length; i++) {
        if (paints[i].name === "first-contentful-paint") fcp = Math.round(paints[i].startTime);
      }
    } catch (e) {}
    if (lcp < 0) {
      try {
        var lcps = performance.getEntriesByType("largest-contentful-paint") || [];
        if (lcps.length) lcp = Math.round(lcps[lcps.length - 1].startTime);
      } catch (e) {}
    }
    if (cls === 0) {
      try {
        var shifts = performance.getEntriesByType("layout-shift") || [];
        for (var j = 0; j < shifts.length; j++) {
          if (!shifts[j].hadRecentInput) cls += (shifts[j].value || 0);
        }
      } catch (e) {}
    }
    if (longTasks === 0) {
      try {
        var lts = performance.getEntriesByType("longtask") || [];
        longTasks = lts.length;
      } catch (e) {}
    }

    var domNodes = 0;
    var brokenImgs = 0;
    var missingAlt = 0;
    var unlabeledInputs = 0;
    var h1Count = 0;
    var mixedContent = 0;
    try { domNodes = document.getElementsByTagName("*").length; } catch (e) {}
    try {
      var imgs = document.querySelectorAll("img");
      for (var ii = 0; ii < imgs.length; ii++) {
        var img = imgs[ii];
        if (img.complete && img.naturalWidth === 0 && img.getAttribute("src")) brokenImgs++;
        if (!img.hasAttribute("alt")) missingAlt++;
        if (location.protocol === "https:" && /^http:\/\//i.test(img.getAttribute("src") || "")) mixedContent++;
      }
    } catch (e) {}
    try {
      var inputs = document.querySelectorAll("input, select, textarea");
      for (var inp = 0; inp < inputs.length; inp++) {
        var el = inputs[inp];
        var t = (el.getAttribute("type") || "").toLowerCase();
        if (t === "hidden" || t === "submit" || t === "button") continue;
        var hasAria = !!(el.getAttribute("aria-label") || el.getAttribute("aria-labelledby") || el.getAttribute("title"));
        var hasLbl = !!(el.id && document.querySelector('label[for="' + CSS.escape(el.id) + '"]')) || !!el.closest("label");
        if (!hasAria && !hasLbl) unlabeledInputs++;
      }
    } catch (e) {}
    try { h1Count = document.querySelectorAll("h1").length; } catch (e) {}
    try {
      if (location.protocol === "https:") {
        var resEntries = performance.getEntriesByType("resource") || [];
        for (var re = 0; re < resEntries.length; re++) {
          if (/^http:\/\//i.test(resEntries[re].name || "")) mixedContent++;
        }
      }
    } catch (e) {}

    var metaTags = [];
    try {
      var metas = document.querySelectorAll("meta[name], meta[property]");
      for (var mi = 0; mi < metas.length && metaTags.length < 40; mi++) {
        var k = metas[mi].getAttribute("property") || metas[mi].getAttribute("name") || "";
        var v = metas[mi].getAttribute("content") || "";
        if (k && v) metaTags.push({ k: k, v: trunc(v, 300) });
      }
      var canon = document.querySelector('link[rel="canonical"]');
      if (canon && canon.href) metaTags.push({ k: "canonical", v: canon.href });
    } catch (e) {}

    var jsonLd = [];
    try {
      var ldScripts = document.querySelectorAll('script[type="application/ld+json"]');
      for (var li = 0; li < ldScripts.length && jsonLd.length < 5; li++) {
        jsonLd.push(trunc((ldScripts[li].textContent || "").trim(), 4000));
      }
    } catch (e) {}

    var hasTitle = !!(document.title && document.title.trim());
    var hasDesc = !!document.querySelector('meta[name="description"]');
    var hasViewport = !!document.querySelector('meta[name="viewport"]');
    var hasLang = !!(document.documentElement && document.documentElement.getAttribute("lang"));

    return {
      fcp: fcp,
      lcp: lcp,
      cls: Math.round(cls * 1000) / 1000,
      longTasks: longTasks,
      domNodes: domNodes,
      brokenImgs: brokenImgs,
      missingAlt: missingAlt,
      unlabeledInputs: unlabeledInputs,
      h1Count: h1Count,
      mixedContent: mixedContent,
      hasTitle: hasTitle,
      hasDesc: hasDesc,
      hasViewport: hasViewport,
      hasLang: hasLang,
      isHttps: location.protocol === "https:",
      metas: metaTags,
      jsonLd: jsonLd
    };
  }

  function applyEmulation(m) {
    emuState.scheme = String(m.scheme || "");
    emuState.reducedMotion = !!m.reducedMotion;
    emuState.printMedia = !!m.printMedia;
    emuState.maxWidth = Math.max(0, Number(m.maxWidth || 0));

    var docEl = document.documentElement;
    if (docEl && !emuSavedDoc) {
      origDocMaxWidth = docEl.style.maxWidth || "";
      origDocMargin = docEl.style.margin || "";
      origDocColorScheme = docEl.style.colorScheme || "";
      emuSavedDoc = true;
    }
    if (docEl) {
      if (emuState.maxWidth > 0) {
        docEl.style.maxWidth = emuState.maxWidth + "px";
        docEl.style.margin = "0 auto";
      } else if (emuSavedDoc) {
        docEl.style.maxWidth = origDocMaxWidth;
        docEl.style.margin = origDocMargin;
      }
      docEl.style.colorScheme = emuState.scheme || origDocColorScheme;
    }

    var rmEl = document.getElementById("__modafox_dt_emulate_rm");
    if (emuState.reducedMotion) {
      if (!rmEl) {
        rmEl = document.createElement("style");
        rmEl.id = "__modafox_dt_emulate_rm";
        rmEl.textContent = "*,*::before,*::after{animation-duration:0.001ms!important;animation-iteration-count:1!important;transition-duration:0.001ms!important;scroll-behavior:auto!important;}";
        (document.head || docEl).appendChild(rmEl);
      }
    } else if (rmEl) {
      rmEl.remove();
    }

    var printEl = document.getElementById("__modafox_dt_emulate_print");
    if (emuState.printMedia) {
      var printRules = [];
      try {
        var sheets = document.styleSheets;
        for (var s = 0; s < sheets.length; s++) {
          var sh = sheets[s];
          if (sh.ownerNode && sh.ownerNode.id && sh.ownerNode.id.indexOf("__modafox_dt_") === 0) continue;
          var rules;
          try { rules = sh.cssRules; } catch (e) { continue; }
          if (!rules) continue;
          for (var r = 0; r < rules.length && printRules.length < 200; r++) {
            var rl = rules[r];
            if (rl.media && /print/i.test(rl.media.mediaText || "")) {
              var inner = rl.cssRules || [];
              for (var k = 0; k < inner.length && printRules.length < 200; k++) {
                printRules.push(inner[k].cssText);
              }
            }
          }
        }
      } catch (e) {}
      if (!printEl) {
        printEl = document.createElement("style");
        printEl.id = "__modafox_dt_emulate_print";
        (document.head || docEl).appendChild(printEl);
      }
      printEl.textContent = printRules.join("\n");
    } else if (printEl) {
      printEl.remove();
    }

    try {
      if (!origMatchMedia && typeof W.matchMedia === "function") {
        origMatchMedia = W.matchMedia;
      }
      if (origMatchMedia) {
        if (emuState.scheme || emuState.reducedMotion || emuState.printMedia) {
          exportFunction(function (q) {
            var res = origMatchMedia.call(W, q);
            var qs = String(q || "").toLowerCase();
            var forced = null;
            if (emuState.scheme === "dark" && /prefers-color-scheme\s*:\s*dark/.test(qs)) forced = true;
            else if (emuState.scheme === "dark" && /prefers-color-scheme\s*:\s*light/.test(qs)) forced = false;
            else if (emuState.scheme === "light" && /prefers-color-scheme\s*:\s*light/.test(qs)) forced = true;
            else if (emuState.scheme === "light" && /prefers-color-scheme\s*:\s*dark/.test(qs)) forced = false;
            else if (emuState.reducedMotion && /prefers-reduced-motion\s*:\s*reduce/.test(qs)) forced = true;
            else if (emuState.printMedia && /\bprint\b/.test(qs)) forced = true;
            if (forced === null) return res;
            var mql = {
              matches: forced,
              media: String(q || ""),
              onchange: null,
              addListener: function () {},
              removeListener: function () {},
              addEventListener: function () {},
              removeEventListener: function () {},
              dispatchEvent: function () { return false; }
            };
            return typeof cloneInto === "function" ? cloneInto(mql, W, { cloneFunctions: true }) : mql;
          }, W, { defineAs: "matchMedia" });
        } else {
          W.matchMedia = origMatchMedia;
        }
      }
    } catch (e) {}
    return true;
  }

  function clearEmulation() {
    emuState = { scheme: "", reducedMotion: false, printMedia: false, maxWidth: 0 };
    var rmEl = document.getElementById("__modafox_dt_emulate_rm");
    if (rmEl) rmEl.remove();
    var printEl = document.getElementById("__modafox_dt_emulate_print");
    if (printEl) printEl.remove();
    var docEl = document.documentElement;
    if (docEl && emuSavedDoc) {
      docEl.style.maxWidth = origDocMaxWidth;
      docEl.style.margin = origDocMargin;
      docEl.style.colorScheme = origDocColorScheme;
      emuSavedDoc = false;
    }
    try {
      if (origMatchMedia) W.matchMedia = origMatchMedia;
    } catch (e) {}
  }

  function listSources() {
    var out = [{ u: location.href, t: "document", sz: 0, dur: 0 }];
    var seen = {};
    seen[location.href] = true;
    try {
      var entries = performance.getEntriesByType("resource") || [];
      for (var i = 0; i < entries.length && out.length < 150; i++) {
        var e = entries[i];
        var url = e.name || "";
        if (!url || seen[url]) continue;
        var init = (e.initiatorType || "").toLowerCase();
        var type = "other";
        if (init === "script" || /[?&]only=scripts\b/i.test(url)) type = "script";
        else if (init === "link" || init === "css") type = (/\.css(\?|#|$)/i.test(url) || /[?&]only=styles\b/i.test(url)) ? "stylesheet" : "other";
        else if (init === "xmlhttprequest" || init === "fetch") type = "xhr";
        else if (init === "iframe" || init === "frame") type = "document";
        else if (/\.(js|mjs)(\?|#|$)/i.test(url)) type = "script";
        else if (/\.css(\?|#|$)/i.test(url)) type = "stylesheet";
        else continue;
        seen[url] = true;
        out.push({
          u: url,
          t: type,
          sz: Math.max(0, Math.round(e.transferSize || e.encodedBodySize || 0)),
          dur: Math.max(0, Math.round(e.duration || 0))
        });
      }
    } catch (e) {}
    return out;
  }

  async function fetchSource(url) {
    if (!url) return { ok: false, text: "", ct: "", trunc: false };
    var res = await extFetch(url, { credentials: "same-origin" });
    var ct = ((res.headers && res.headers.get("content-type")) || "").toLowerCase();
    if (ct.indexOf("text/event-stream") !== -1) {
      return { ok: false, text: "[Streaming content skipped]", ct: ct, trunc: false };
    }
    if (ct && !/text|json|xml|javascript|ecmascript|css|html|svg/i.test(ct)) {
      return { ok: false, text: "[Binary content: " + ct + "]", ct: ct, trunc: false };
    }
    var clH = res.headers && res.headers.get("content-length");
    var cl = clH ? parseInt(clH, 10) : -1;
    if (cl > MAX_NET_BODY * 2) {
      return { ok: true, text: "[File too large: " + cl + " bytes]", ct: ct, trunc: true };
    }
    if (res.body && typeof res.body.getReader === "function") {
      var reader = res.body.getReader();
      var decoder = typeof TextDecoder !== "undefined" ? new TextDecoder("utf-8", { fatal: false }) : null;
      var total = 0;
      var out = "";
      var truncated = false;
      while (true) {
        var chunk = await reader.read();
        if (!chunk || chunk.done) break;
        var bytes = chunk.value;
        total += bytes && bytes.byteLength ? bytes.byteLength : 0;
        if (decoder && bytes) out += decodeChunk(decoder, bytes, true);
        if (total >= MAX_NET_BODY || out.length >= MAX_NET_BODY) {
          truncated = true;
          try { await reader.cancel(); } catch (ce) {}
          break;
        }
      }
      if (decoder) out += decoder.decode();
      return { ok: true, text: out.slice(0, MAX_NET_BODY), ct: ct, trunc: truncated };
    }
    var txt = await res.text();
    return { ok: true, text: txt.slice(0, MAX_NET_BODY), ct: ct, trunc: txt.length > MAX_NET_BODY };
  }

  async function fetchImage(url) {
    if (!url) return { ok: false, b64: "" };
    var MAX_IMG = 512 * 1024;
    var res = await extFetch(url, { credentials: "same-origin" });
    if (!res || !res.ok) return { ok: false, b64: "" };
    var ct = ((res.headers && res.headers.get("content-type")) || "").toLowerCase();
    if (ct.indexOf("svg") !== -1 || ct.indexOf("image/") !== 0) return { ok: false, b64: "" };
    var clH = res.headers && res.headers.get("content-length");
    var cl = clH ? parseInt(clH, 10) : -1;
    if (cl > MAX_IMG) return { ok: false, b64: "" };
    var buf;
    if (res.body && typeof res.body.getReader === "function") {
      var reader = res.body.getReader();
      var chunks = [];
      var total = 0;
      while (true) {
        var chunk = await reader.read();
        if (!chunk || chunk.done) break;
        var bytes = chunk.value;
        if (!bytes || !bytes.byteLength) continue;
        total += bytes.byteLength;
        if (total > MAX_IMG) {
          try { await reader.cancel(); } catch (ce) {}
          return { ok: false, b64: "" };
        }
        chunks.push(new Uint8Array(bytes));
      }
      var merged = new Uint8Array(total);
      var off = 0;
      for (var ci = 0; ci < chunks.length; ci++) {
        merged.set(chunks[ci], off);
        off += chunks[ci].byteLength;
      }
      buf = merged;
    } else {
      buf = new Uint8Array(await res.arrayBuffer());
      if (buf.byteLength > MAX_IMG) return { ok: false, b64: "" };
    }
    var bin = "";
    var step = 8192;
    for (var bi = 0; bi < buf.byteLength; bi += step) {
      var slice = buf.subarray(bi, Math.min(bi + step, buf.byteLength));
      bin += String.fromCharCode.apply(null, slice);
    }
    return { ok: true, b64: btoa(bin) };
  }

  async function replayRequest(url, method, headersArr, body) {
    var forbidden = { host: 1, "content-length": 1, origin: 1, referer: 1, cookie: 1, connection: 1, "accept-encoding": 1 };
    var hdrs = {};
    if (Array.isArray(headersArr)) {
      for (var i = 0; i < headersArr.length; i++) {
        var n = String(headersArr[i].n || "");
        var ln = n.toLowerCase();
        if (!n || forbidden[ln] || ln.indexOf("sec-") === 0 || ln.indexOf("proxy-") === 0) continue;
        hdrs[n] = String(headersArr[i].v || "");
      }
    }
    var m = String(method || "GET").toUpperCase();
    var init = { method: m, headers: hdrs, credentials: "include" };
    if (body && m !== "GET" && m !== "HEAD") init.body = String(body);
    var pageInit = typeof cloneInto === "function" ? cloneInto(init, W) : init;
    var res = await W.fetch(url, pageInit);
    return { status: res.status || 0, ok: !!res.ok };
  }

  async function handleCmd(m) {
    var id = m.id || "";
    var cmd = m.cmd;
    var res = null;
    var ok = true;
    try {
      if (cmd === "expandObj") {
        res = expandObject(m.oid);
      } else if (cmd === "domRoot") {
        res = {
          root: describeNode(document.documentElement, 2),
          selectedNid: selectedNode ? ensureNodeId(selectedNode) : 0,
          selectedPath: selectedNode ? buildNodePath(selectedNode) : []
        };
      } else if (cmd === "domChildren") {
        var parent = getNode(m.nid);
        var list = [];
        if (parent && parent.childNodes) {
          for (var i = 0; i < parent.childNodes.length && list.length < 120; i++) {
            var d = describeNode(parent.childNodes[i], 0);
            if (d) list.push(d);
          }
        }
        res = list;
      } else if (cmd === "domSearch") {
        var q = (m.q || "").trim();
        var matches = [];
        if (q) {
          var els = [];
          try { els = Array.prototype.slice.call(document.querySelectorAll(q), 0, 25); } catch (e) {}
          if (!els.length) {
            var low = q.toLowerCase();
            var all = document.querySelectorAll("*");
            for (var j = 0; j < all.length && els.length < 25; j++) {
              var el = all[j];
              if (el.id && el.id.indexOf("__modafox_dt_") === 0) continue;
              var tag = el.tagName.toLowerCase();
              var cid = (el.id || "").toLowerCase();
              var ccls = (typeof el.className === "string" ? el.className : "").toLowerCase();
              if (tag.indexOf(low) !== -1 || cid.indexOf(low) !== -1 || ccls.indexOf(low) !== -1) els.push(el);
            }
          }
          matches = els.map(function (el) {
            return { nid: ensureNodeId(el), label: tagSummary(el), path: buildNodePath(el) };
          });
        }
        res = matches;
      } else if (cmd === "styles") {
        res = inspectStyles(m.nid, !!m.all);
      } else if (cmd === "setStyle") {
        var stEl = getNode(m.nid);
        if (stEl && stEl.nodeType === 1) {
          if (m.rm) stEl.style.removeProperty(m.prop);
          else stEl.style.setProperty(m.prop, m.val || "");
          res = inspectStyles(m.nid, !!m.all);
        }
      } else if (cmd === "getAttrs") {
        var gaEl = getNode(m.nid);
        if (gaEl && gaEl.nodeType === 1 && gaEl.attributes) {
          var gaOut = [];
          for (var gi = 0; gi < Math.min(gaEl.attributes.length, 64); gi++) {
            var ga = gaEl.attributes[gi];
            gaOut.push({ n: ga.name, v: ga.value });
          }
          res = { ok: true, attrs: gaOut };
        } else {
          res = { ok: false, err: "Element no longer exists." };
        }
      } else if (cmd === "setAttr") {
        var atEl = getNode(m.nid);
        var attrName = String(m.name || "").trim();
        var oldAttrName = m.oldName ? String(m.oldName).trim() : "";
        if (atEl && atEl.nodeType === 1) {
          try {
            if (!m.rm && !/^[A-Za-z_:][A-Za-z0-9_.:-]*$/.test(attrName)) {
              res = { ok: false, err: "Invalid attribute name: " + attrName };
            } else {
              var isRename = !m.rm && oldAttrName && oldAttrName !== attrName;
              var nextVal = m.val || "";
              var isNoOp = (m.rm && !atEl.hasAttribute(attrName)) ||
                (!m.rm && !isRename && atEl.hasAttribute(attrName) && atEl.getAttribute(attrName) === nextVal);
              if (!isNoOp) {
                pushDomUndo({
                  t: "attr",
                  el: atEl,
                  name: attrName,
                  had: atEl.hasAttribute(attrName),
                  val: atEl.getAttribute(attrName),
                  oldName: isRename ? oldAttrName : "",
                  oldHad: isRename ? atEl.hasAttribute(oldAttrName) : false,
                  oldVal: isRename ? atEl.getAttribute(oldAttrName) : null
                });
                if (m.rm) {
                  atEl.removeAttribute(attrName);
                } else {
                  if (isRename) atEl.removeAttribute(oldAttrName);
                  atEl.setAttribute(attrName, nextVal);
                }
              }
              res = { ok: true, node: describeNode(atEl, 0), canUndo: domUndoStack.length > 0 };
            }
          } catch (ae) {
            res = { ok: false, err: String(ae && ae.message ? ae.message : ae) };
          }
        } else {
          res = { ok: false, err: "Element no longer exists." };
        }
      } else if (cmd === "setOuterHtml") {
        var htmlEl = getNode(m.nid);
        var tagLow = htmlEl && htmlEl.tagName ? htmlEl.tagName.toLowerCase() : "";
        if (!htmlEl || htmlEl.nodeType !== 1 || !htmlEl.parentNode) {
          res = { ok: false, err: "Element no longer exists.", canUndo: domUndoStack.length > 0 };
        } else if (tagLow === "html" || tagLow === "head" || tagLow === "body") {
          res = { ok: false, err: "Cannot replace <" + tagLow + "> directly.", canUndo: domUndoStack.length > 0 };
        } else {
          try {
            var parentEl = htmlEl.parentNode;
            var nextSib = htmlEl.nextSibling;
            var range = document.createRange();
            try { range.selectNodeContents(parentEl); } catch (re) { range.selectNode(htmlEl); }
            var frag = range.createContextualFragment(String(m.html || ""));
            var insertedNodes = [];
            var firstNew = null;
            for (var fi = 0; fi < frag.childNodes.length; fi++) {
              var fc = frag.childNodes[fi];
              insertedNodes.push(fc);
              if (!firstNew && fc.nodeType === 1) firstNew = fc;
            }
            if (insertedNodes.length) {
              parentEl.insertBefore(frag, htmlEl);
              htmlEl.remove();
              pushDomUndo({ t: "replace", parent: parentEl, next: nextSib, restore: htmlEl, insertedNodes: insertedNodes });
              if (firstNew) {
                selectedNode = firstNew;
                showHighlight(firstNew);
              } else {
                selectedNode = parentEl.nodeType === 1 ? parentEl : null;
                if (selectedNode) showHighlight(selectedNode); else hideHighlight();
              }
              res = { ok: true, canUndo: domUndoStack.length > 0, newNid: selectedNode ? ensureNodeId(selectedNode) : 0 };
            } else {
              res = { ok: false, err: "HTML produced no nodes.", canUndo: domUndoStack.length > 0 };
            }
          } catch (he) {
            res = { ok: false, err: String(he && he.message ? he.message : he), canUndo: domUndoStack.length > 0 };
          }
        }
      } else if (cmd === "undoDom") {
        var undo = domUndoStack.pop();
        if (undo) {
          if (undo.t === "remove" && undo.parent) {
            undo.parent.insertBefore(undo.el, undo.next && undo.next.parentNode === undo.parent ? undo.next : null);
            selectedNode = undo.el;
            showHighlight(selectedNode);
          } else if (undo.t === "attr" && undo.el) {
            if (undo.had) undo.el.setAttribute(undo.name, undo.val || "");
            else undo.el.removeAttribute(undo.name);
            if (undo.oldName) {
              if (undo.oldHad) undo.el.setAttribute(undo.oldName, undo.oldVal || "");
              else undo.el.removeAttribute(undo.oldName);
            }
            selectedNode = undo.el;
            showHighlight(selectedNode);
          } else if (undo.t === "replace" && undo.parent && undo.restore) {
            var anchor = null;
            var listIns = undo.insertedNodes || (undo.inserted ? [undo.inserted] : []);
            for (var ui = 0; ui < listIns.length; ui++) {
              if (listIns[ui] && listIns[ui].parentNode === undo.parent) {
                if (!anchor) anchor = listIns[ui];
              }
            }
            undo.parent.insertBefore(undo.restore, anchor || (undo.next && undo.next.parentNode === undo.parent ? undo.next : null));
            for (var ri = 0; ri < listIns.length; ri++) {
              if (listIns[ri] && listIns[ri].parentNode === undo.parent) listIns[ri].remove();
            }
            selectedNode = undo.restore;
            showHighlight(selectedNode);
          }
          res = { ok: true, canUndo: domUndoStack.length > 0 };
        } else {
          res = { ok: false, canUndo: false };
        }
      } else if (cmd === "forcePseudo") {
        var pNid = Number(m.nid);
        var pState = String(m.state || "");
        if (pNid > 0 && (pState === "hover" || pState === "focus" || pState === "active")) {
          var map = forcedPseudo[pNid] || (forcedPseudo[pNid] = {});
          if (m.on) map[pState] = true; else delete map[pState];
          applyPseudoStyles();
          res = { styles: inspectStyles(pNid, !!m.all) };
        }
      } else if (cmd === "nodeOp") {
        var opEl = getNode(m.nid);
        if (opEl && opEl.nodeType === 1) {
          if (m.op === "scroll") {
            scrollElementIntoView(opEl);
            res = true;
          }
          else if (m.op === "outerHtml") res = opEl.outerHTML;
          else if (m.op === "selector") res = cssSelectorFor(opEl);
          else if (m.op === "xpath") res = xpathFor(opEl);
          else if (m.op === "remove") {
            if (opEl === document.documentElement) {
              res = { ok: false, canUndo: domUndoStack.length > 0 };
            } else {
              pushDomUndo({ t: "remove", el: opEl, parent: opEl.parentNode, next: opEl.nextSibling });
              if (selectedNode === opEl) {
                selectedNode = null;
                hideHighlight();
              }
              opEl.remove();
              res = { ok: true, canUndo: domUndoStack.length > 0 };
            }
          }
        }
      } else if (cmd === "picker") {
        if (m.on) startPicker(); else stopPicker();
        res = true;
      } else if (cmd === "highlightNode") {
        if (m.nid > 0) showHighlight(getNode(m.nid), m.layer || "all");
        else hideHighlight();
        res = true;
      } else if (cmd === "storageList") {
        res = listStorage(m.kind);
      } else if (cmd === "storageOp") {
        storageOp(m.kind, m.op, m.key, m.val);
        res = listStorage(m.kind);
      } else if (cmd === "pageInfo") {
        res = await readPageInfo();
      } else if (cmd === "appSnapshot") {
        res = await readAppSnapshot();
      } else if (cmd === "appOp") {
        res = await runAppOp(m.op, m.target);
      } else if (cmd === "auditSnapshot") {
        res = readAuditSnapshot();
      } else if (cmd === "setEmulation") {
        res = applyEmulation(m);
      } else if (cmd === "listSources") {
        res = listSources();
      } else if (cmd === "fetchSource") {
        res = await fetchSource(m.url);
      } else if (cmd === "fetchImage") {
        res = await fetchImage(m.url);
      } else if (cmd === "replayReq") {
        res = await replayRequest(m.url, m.method, m.headers, m.body);
      }
    } catch (e) {
      ok = false;
      res = String(e && e.message ? e.message : e);
    }
    if (id) emit({ k: "dtCmdRes", id: id, ok: ok, res: res });
  }

  window.__modafoxDt = {
    init: function (portRef, preserve) {
      dtPort = portRef || dtPort;
      active = true;
      preserveLog = !!preserve;
      installHooks();
      installVitalObservers();
      emit({ k: "dtReady", url: location.href });
      if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", function () {
          if (active) emit({ k: "dtReady", url: location.href });
        }, { once: true });
      }
    },
    dispose: function () {
      active = false;
      groupDepth = 0;
      domUndoStack = [];
      disconnectVitalObservers();
      stopPicker();
      hideHighlight();
      clearPseudoStyles();
      clearEmulation();
    },
    eval: function (id, code) {
      if (!active) active = true;
      evalRepl(id, code);
    },
    cmd: function (m) {
      if (!active) active = true;
      handleCmd(m);
    }
  };

  if (window.__modafoxDtPendingInit) {
    var pi = window.__modafoxDtPendingInit;
    delete window.__modafoxDtPendingInit;
    window.__modafoxDt.init(pi.port, !!pi.preserve);
  }
  if (window.__modafoxDtPendingMsgs && window.__modafoxDtPendingMsgs.length) {
    var q = window.__modafoxDtPendingMsgs;
    delete window.__modafoxDtPendingMsgs;
    for (var qi = 0; qi < q.length; qi++) {
      var qm = q[qi];
      if (qm.k === "dtEval") window.__modafoxDt.eval(qm.id || "", qm.code || "");
      else if (qm.k === "dtCmd") window.__modafoxDt.cmd(qm);
    }
  }
})();
