(function () {
  var TAKE_SITE = true;
  if (window.__modafoxVt) {
    if (window.__modafoxVt.setSite) window.__modafoxVt.setSite(TAKE_SITE);
    window.__modafoxVt.refresh();
    return;
  }
  var B = window.ModaFoxVideoBridge;
  if (!B) return;
  var isTop = window === window.top;
  var entering = false, enterTimer = 0;
  var rid = Math.random().toString(36).slice(2);
  var seq = 0, cand = null, candId = "", act = null, lastAct = null, pinned = false, saved = null, fit = "fit", timer = 0, scrollTimer = 0, scrolling = false, last = "";
  var frames = {};
  var want = "play", resumeTimer = 0;
  var lastNavSent = "";
  var ytHost = /(^|\.)youtube\.com$|^(www\.)?youtu\.be$/i;
  var ytStack = [];
  var ytLastUrl = location.href;
  var nativePlay = HTMLMediaElement.prototype.play;
  var nativePause = HTMLMediaElement.prototype.pause;
  var seenVideos = [];
  function rememberVideo(v) {
    if (!v || v.tagName !== "VIDEO") return;
    if (seenVideos.indexOf(v) < 0) {
      if (seenVideos.length > 32) {
        seenVideos = seenVideos.filter(function (x) { return x && x.isConnected; });
      }
      seenVideos.push(v);
    }
    schedule();
  }
  try {
    HTMLMediaElement.prototype.play = function () {
      rememberVideo(this);
      return nativePlay.apply(this, arguments);
    };
  } catch (e) {}
  function collectVideos(root) {
    var out = [];
    function push(v) { if (v && out.indexOf(v) < 0) out.push(v); }
    function walk(node) {
      if (!node || !node.querySelectorAll) return;
      if (node.tagName === "VIDEO") push(node);
      var vids = node.getElementsByTagName ? node.getElementsByTagName("video") : node.querySelectorAll("video");
      for (var i = 0; i < vids.length; i++) push(vids[i]);
      if (node.shadowRoot) walk(node.shadowRoot);
      var all = node.querySelectorAll("*");
      for (var j = 0; j < all.length; j++) {
        if (all[j].shadowRoot) walk(all[j].shadowRoot);
      }
    }
    walk(root);
    for (var k = 0; k < seenVideos.length; k++) {
      var sv = seenVideos[k];
      if (!sv || !sv.isConnected) continue;
      if (root === document || (root.contains && root.contains(sv))) push(sv);
    }
    return out;
  }
  var CSS = "video[data-modafox-vt]{position:fixed!important;left:0!important;top:0!important;right:0!important;bottom:0!important;width:100%!important;height:100%!important;min-width:0!important;min-height:0!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;box-sizing:border-box!important;transform:none!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important;visibility:visible!important;opacity:1!important}" +
    "video[data-modafox-vt=fill]{object-fit:fill!important}" +
    "video[data-modafox-vt=cover]{object-fit:cover!important}" +
    "video[data-modafox-vt=none]{object-fit:none!important}" +
    "video[data-modafox-vt=r169]{object-fit:fill!important;padding:max(0px,calc((var(--cvt-h,100vh) - var(--cvt-w,100vw) * 0.5625)/2)) max(0px,calc((var(--cvt-w,100vw) - var(--cvt-h,100vh) * 1.7778)/2))!important}" +
    "video[data-modafox-vt=r43]{object-fit:fill!important;padding:max(0px,calc((var(--cvt-h,100vh) - var(--cvt-w,100vw) * 0.75)/2)) max(0px,calc((var(--cvt-w,100vw) - var(--cvt-h,100vh) * 1.3333)/2))!important}" +
    "html[data-modafox-vt-pin] video[data-modafox-vt]{left:var(--cvt-l,0px)!important;top:var(--cvt-t,0px)!important;width:var(--cvt-w,100%)!important;height:var(--cvt-h,100%)!important;right:auto!important;bottom:auto!important}" +
    "html[data-modafox-vt-pin],html[data-modafox-vt-pin] body{background:#000!important}" +
    "html[data-modafox-vt-solo] *{visibility:hidden!important}" +
    "html[data-modafox-vt-solo] video[data-modafox-vt]{visibility:visible!important}";
  var sheet = null, styleEl = null;

  function ensureCss() {
    try {
      if (!sheet) {
        sheet = new CSSStyleSheet();
        sheet.replaceSync(CSS);
      }
      var list = Array.prototype.slice.call(document.adoptedStyleSheets);
      if (list.indexOf(sheet) < 0) document.adoptedStyleSheets = list.concat([sheet]);
      return;
    } catch (e) {}
    try {
      if (styleEl && styleEl.isConnected) return;
      styleEl = document.createElement("style");
      styleEl.textContent = CSS;
      (document.head || document.documentElement).appendChild(styleEl);
    } catch (e) {}
  }

  function call(m, a) {
    try { B[m](a); } catch (e) {}
  }

  function fsEl() {
    return document.fullscreenElement || document.mozFullScreenElement || null;
  }

  function visible(v) {
    var r = v.getBoundingClientRect();
    var w = Math.min(r.right, window.innerWidth) - Math.max(r.left, 0);
    var h = Math.min(r.bottom, window.innerHeight) - Math.max(r.top, 0);
    if (w <= 0 || h <= 0) return 0;
    if (w < Math.min(r.width * 0.35, 112) || h < Math.min(r.height * 0.35, 64)) return 0;
    return w * h;
  }

  function pick() {
    var list = collectVideos(document), best = null, ba = 0;
    for (var i = 0; i < list.length; i++) {
      var v = list[i];
      if ((v.muted && v.loop) || v.readyState < 1) continue;
      if (v.paused && !(v.currentTime > 0)) continue;
      var r = v.getBoundingClientRect();
      if (r.width < 160 || r.height < 90) continue;
      var a = visible(v);
      if (!v.paused) a *= 4;
      if (a > ba) { best = v; ba = a; }
    }
    return best;
  }

  function toDevice(l, t, r, b) {
    var vv = window.visualViewport, s = vv ? vv.scale : 1, ox = vv ? vv.offsetLeft : 0, oy = vv ? vv.offsetTop : 0;
    var d = (window.devicePixelRatio || 1) * s;
    return [Math.round((l - ox) * d), Math.round((t - oy) * d), Math.round((r - ox) * d), Math.round((b - oy) * d)];
  }

  function frameRect(win) {
    var list = document.getElementsByTagName("iframe");
    for (var i = 0; i < list.length; i++) {
      if (list[i].contentWindow === win) return list[i].getBoundingClientRect();
    }
    return null;
  }

  function pingFrames() {
    var list = document.getElementsByTagName("iframe");
    for (var i = 0; i < list.length; i++) {
      try { list[i].contentWindow.postMessage({ __modafoxVtPing: true }, "*"); } catch (e) {}
    }
  }

  function own() {
    var v = act ? null : pick();
    if (v !== cand) { cand = v; candId = v ? rid + "-" + (++seq) : ""; }
    if (!v) return null;
    var r = v.getBoundingClientRect();
    return { id: candId, r: [r.left, r.top, r.right, r.bottom] };
  }

  function report() {
    reportNav();
    var mine = own();
    var combined = [];
    if (mine) combined.push(mine);
    for (var k in frames) {
      var f = frames[k], fr = frameRect(f.w);
      if (!fr) { delete frames[k]; continue; }
      var items = f.list || [];
      for (var j = 0; j < items.length; j++) {
        var it = items[j], c = it.r;
        combined.push({ id: it.id, r: [fr.left + c[0], fr.top + c[1], fr.left + c[2], fr.top + c[3]] });
      }
    }
    if (!isTop) {
      var s = JSON.stringify(combined);
      if (s !== last) {
        last = s;
        try { window.parent.postMessage({ __modafoxVt: rid, list: combined }, "*"); } catch (e) {}
      }
      return;
    }
    var out = [];
    for (var i = 0; i < combined.length; i++) {
      var m = combined[i], r = m.r;
      out.push({ id: m.id, r: toDevice(r[0], r[1], r[2], r[3]) });
    }
    var json = scrolling || fsEl() ? "[]" : JSON.stringify(out);
    if (json !== last) { last = json; call("candidates", json); }
  }

  var pending = 0;
  function schedule() {
    if (pending) return;
    pending = setTimeout(function () { pending = 0; report(); }, 150);
  }

  function owner() {
    var f = fsEl();
    if (!f) return null;
    if (f.tagName === "VIDEO") return f;
    var whole = f === document.documentElement || f === document.body;
    var min = window.innerWidth * window.innerHeight / 4;
    var list = collectVideos(f), best = null, bs = -1;
    for (var i = 0; i < list.length; i++) {
      var v = list[i], r = v.getBoundingClientRect(), s = r.width * r.height;
      if (whole && ((v.muted && v.loop) || (v.paused && !(v.currentTime > 0)) || visible(v) < min)) continue;
      if (v.videoWidth > 0) s += 1e8;
      if (!v.paused) s += 1e9;
      if (s > bs) { best = v; bs = s; }
    }
    return best;
  }

  function retarget() {
    if (!act || (act.isConnected && !act.ended && (!act.paused || want === "pause"))) return false;
    var list = collectVideos(document);
    for (var i = 0; i < list.length; i++) {
      var v = list[i];
      if (v !== act && !v.paused && !v.ended && v.readyState > 1 && !(v.muted && v.loop)) {
        attach(v);
        return true;
      }
    }
    return false;
  }

  function switchableVideos() {
    var list = collectVideos(document), out = [];
    for (var i = 0; i < list.length; i++) {
      var v = list[i];
      if (v === act) { out.push(v); continue; }
      if ((v.muted && v.loop) || v.readyState < 1) continue;
      var r = v.getBoundingClientRect();
      if (r.width < 120 && r.height < 68 && !v.currentSrc && !v.src) continue;
      out.push(v);
    }
    return out;
  }

  function trackSpaNav() {
    if (!isTop) return;
    var cur = location.href;
    if (cur !== ytLastUrl) {
      if (ytHost.test(location.hostname) && ytLastUrl.indexOf("/watch") >= 0 && cur.indexOf("/watch") >= 0 && cur !== ytLastUrl) {
        if (ytStack.length === 0 || ytStack[ytStack.length - 1] !== ytLastUrl) ytStack.push(ytLastUrl);
        if (ytStack.length > 20) ytStack.shift();
      }
      ytLastUrl = cur;
    }
  }

  function isEnabledEl(el) {
    if (!el || el.disabled) return false;
    if (el.getAttribute && el.getAttribute("aria-disabled") === "true") return false;
    var cls = String(el.className || "");
    if (/\b(disabled|inactive|ytp-button-disabled)\b/i.test(cls)) return false;
    return true;
  }

  function currentYtId(href) {
    try {
      var u = new URL(href, location.href);
      return u.searchParams.get("v") || "";
    } catch (e) { return ""; }
  }

  function findYtNav(dir) {
    if (!ytHost.test(location.hostname)) return null;
    var wantNext = dir > 0;
    var mp = document.getElementById("movie_player");
    if (mp) {
      try {
        var btn = mp.querySelector(wantNext ? ".ytp-next-button" : ".ytp-prev-button");
        if (btn && isEnabledEl(btn) && btn.style.display !== "none") {
          return function () { btn.click(); };
        }
      } catch (e) {}
      try {
        if (typeof mp.getPlaylist === "function" && typeof mp.getPlaylistIndex === "function") {
          var pl = mp.getPlaylist(), idx = mp.getPlaylistIndex();
          if (Array.isArray(pl) && pl.length > 1) {
            if (wantNext && idx >= 0 && idx < pl.length - 1 && typeof mp.nextVideo === "function") {
              return function () { mp.nextVideo(); };
            }
            if (!wantNext && idx > 0 && typeof mp.previousVideo === "function") {
              return function () { mp.previousVideo(); };
            }
          }
        }
      } catch (e) {}
    }
    var btnSelectors = wantNext
      ? "button[aria-label*='Next' i], [role='button'][aria-label*='Next' i], a[aria-label*='Next' i]"
      : "button[aria-label*='Previous' i], [role='button'][aria-label*='Previous' i], a[aria-label*='Previous' i]";
    var ctrlRoots = document.querySelectorAll("#player-control-overlay, .player-controls-content, .player-controls-middle, ytm-custom-control, #movie_player");
    for (var c = 0; c < ctrlRoots.length; c++) {
      var ctrl = ctrlRoots[c].querySelector(btnSelectors);
      if (ctrl && isEnabledEl(ctrl)) return function () { ctrl.click(); };
    }
    var plItems = document.querySelectorAll("ytm-playlist-panel-video-renderer, ytd-playlist-panel-video-renderer");
    if (plItems.length > 1) {
      var selIdx = -1;
      for (var p = 0; p < plItems.length; p++) {
        if (plItems[p].hasAttribute("selected") || plItems[p].getAttribute("aria-selected") === "true") { selIdx = p; break; }
      }
      if (selIdx >= 0) {
        var targetItem = plItems[selIdx + (wantNext ? 1 : -1)];
        var link = targetItem && targetItem.querySelector("a[href*='/watch?v=']");
        if (link && link.href) return function () { link.click(); };
      }
    }
    var curId = currentYtId(location.href);
    if (wantNext && curId) {
      var watchLinks = document.querySelectorAll(
        "ytm-watch-next-secondary-results-renderer a[href*='/watch?v='], " +
        "ytm-item-section-renderer ytm-video-with-context-renderer a[href*='/watch?v='], " +
        "ytm-compact-video-renderer a[href*='/watch?v='], " +
        "#related a[href*='/watch?v=']"
      );
      for (var w = 0; w < watchLinks.length; w++) {
        var wl = watchLinks[w], wid = currentYtId(wl.href);
        if (wid && wid !== curId) {
          return (function (el) { return function () { el.click(); }; })(wl);
        }
      }
    }
    if (!wantNext && ytStack.length > 0) {
      return function () {
        ytStack.pop();
        history.back();
      };
    }
    return null;
  }

  function findGenericNav(dir) {
    var wantNext = dir > 0;
    var rel = wantNext ? "next" : "prev";
    var aRel = document.querySelector("a[rel~='" + rel + "' i]");
    if (aRel && aRel.href && isEnabledEl(aRel)) return function () { aRel.click(); };
    var linkRel = document.querySelector("link[rel~='" + rel + "' i][href]");
    if (linkRel && linkRel.href) return function () { location.href = linkRel.href; };
    var libSel = wantNext
      ? ".ytp-next-button, .jw-icon-next, .vjs-next-control, [data-plyr='next'], [data-action='next']"
      : ".ytp-prev-button, .jw-icon-prev, .vjs-previous-control, [data-plyr='prev'], [data-action='prev'], [data-action='previous']";
    var libBtn = document.querySelector(libSel);
    if (libBtn && isEnabledEl(libBtn)) return function () { libBtn.click(); };

    var labelRx = wantNext
      ? /^(next(\s*(episode|ep|video|track|part))?|ep\.?\s*next)$/i
      : /^(prev(ious)?(\s*(episode|ep|video|track|part))?|ep\.?\s*prev(ious)?)$/i;
    var attrRx = wantNext
      ? /\b(next[-_]?(ep(isode)?|video|track|btn|button)|ep[-_]?next|nxt[-_]?ep)\b/i
      : /\b(prev(ious)?[-_]?(ep(isode)?|video|track|btn|button)|ep[-_]?prev(ious)?)\b/i;
    var ignoreRx = /\b(carousel|slick|swiper|slider|gallery|page|pager|pagination|comment)\b/i;
    var nodes = document.querySelectorAll("a[href], button, [role='button']");
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (!isEnabledEl(el)) continue;
      var href = el.getAttribute("href");
      if (el.tagName === "A" && (!href || /^\s*(javascript|data|vbscript):/i.test(href) || href === "#")) continue;
      var clsId = (String(el.className || "") + " " + String(el.id || "")).trim();
      if (ignoreRx.test(clsId)) continue;
      var aria = (el.getAttribute("aria-label") || el.getAttribute("title") || "").trim();
      var txt = (el.textContent || "").trim();
      if ((aria && labelRx.test(aria)) || (txt.length <= 24 && labelRx.test(txt)) || attrRx.test(clsId)) {
        return (function (target) { return function () { target.click(); }; })(el);
      }
    }
    return null;
  }

  function findNavAction(dir) {
    return findYtNav(dir) || findGenericNav(dir);
  }

  function reportNav() {
    if (!isTop) return;
    trackSpaNav();
    if (!act && !fsEl()) return;
    var hp = !!findNavAction(-1), hn = !!findNavAction(1);
    var s = JSON.stringify({ p: hp, n: hn });
    if (s !== lastNavSent) {
      lastNavSent = s;
      call("nav", s);
    }
  }

  function triggerNav(dir) {
    trackSpaNav();
    var fn = findNavAction(dir);
    if (!fn) return false;
    want = "play";
    try { fn(); } catch (e) { return false; }
    setTimeout(reportNav, 400);
    return true;
  }

  function push() {
    if (retarget()) return;
    var v = act;
    if (!v) return;
    fitPin();
    reportNav();
    var d = v.duration, b = 0;
    try { if (v.buffered.length) b = v.buffered.end(v.buffered.length - 1); } catch (e) {}
    var vids = switchableVideos();
    var vi = vids.indexOf(v);
    var tt = [];
    try {
      for (var i = 0; i < v.textTracks.length; i++) {
        var k = v.textTracks[i];
        if (k.kind !== "subtitles" && k.kind !== "captions") continue;
        tt.push({ i: i, l: k.label || "", g: k.language || "", on: k.mode === "showing" });
      }
    } catch (e) {}
    call("state", JSON.stringify({
      tt: tt,
      p: v.paused || v.ended,
      t: v.currentTime || 0,
      d: isFinite(d) ? d : -1,
      b: b,
      r: v.playbackRate || 1,
      w: v.videoWidth || 0,
      h: v.videoHeight || 0,
      f: fit,
      vc: vids.length,
      vi: vi
    }));
  }

  function attach(target) {
    var v = target || owner();
    if (!v || v === act) return;
    detach(true);
    ensureCss();
    act = v;
    lastAct = v;
    saved = { controls: v.controls };
    v.controls = false;
    want = v.paused ? "pause" : "play";
    try {
      v.pause = function () {
        if (this === act && want === "play") return;
        return nativePause.apply(this, arguments);
      };
    } catch (e) {}
    v.setAttribute("data-modafox-vt", fit);
    document.documentElement.setAttribute("data-modafox-vt-solo", "");
    blockExit(true);
    timer = setInterval(push, 500);
    push();
  }

  function detach(silent) {
    if (!act) return;
    var v = act;
    act = null;
    lastNavSent = "";
    clearInterval(timer);
    clearTimeout(resumeTimer);
    try { delete v.pause; } catch (e) {}
    blockExit(false);
    v.removeAttribute("data-modafox-vt");
    document.documentElement.removeAttribute("data-modafox-vt-solo");
    v.controls = saved.controls;
    if (!silent) call("detached", rid);
    schedule();
  }

  function onFullscreen() {
    if (fsEl()) {
      if (TAKE_SITE || entering || act) attach();
      entering = false;
    } else setTimeout(function () { if (!pinned && !fsEl()) detach(false); }, 300);
  }

  var PIN_VARS = ["--cvt-l", "--cvt-t", "--cvt-w", "--cvt-h"];

  function fitPin() {
    if (!pinned) return;
    var vv = window.visualViewport, s = document.documentElement.style, i;
    if (!vv || !(vv.width > 0) || !(vv.height > 0)) {
      for (i = 0; i < 4; i++) s.removeProperty(PIN_VARS[i]);
      return;
    }
    var box = [Math.max(0, vv.offsetLeft), Math.max(0, vv.offsetTop), vv.width, vv.height];
    for (i = 0; i < 4; i++) s.setProperty(PIN_VARS[i], box[i] + "px");
  }

  var EXIT_NAMES = ["exitFullscreen", "mozCancelFullScreen", "webkitExitFullscreen"];

  function blockExit(on) {
    EXIT_NAMES.forEach(function (n) {
      try {
        if (on) document[n] = function () { return n === "exitFullscreen" ? Promise.resolve() : undefined; };
        else delete document[n];
      } catch (e) {}
    });
  }

  function pin() {
    var v = act || lastAct;
    if (!v || !v.isConnected) return;
    pinned = true;
    attach(v);
    fitPin();
    document.documentElement.setAttribute("data-modafox-vt-pin", "");
    push();
  }

  function release() {
    pinned = false;
    lastAct = null;
    for (var i = 0; i < 4; i++) document.documentElement.style.removeProperty(PIN_VARS[i]);
    document.documentElement.removeAttribute("data-modafox-vt-pin");
    if (!fsEl()) detach(true);
  }

  function enter(id) {
    if (!cand || id !== candId) return;
    var v = cand;
    entering = true;
    clearTimeout(enterTimer);
    enterTimer = setTimeout(function () { entering = false; }, 3000);
    try {
      var p = v.requestFullscreen ? v.requestFullscreen() : v.mozRequestFullScreen();
      if (p && p.catch) p.catch(function () {});
    } catch (e) {}
  }

  function cmd(c, x) {
    var v = act;
    if (!v) return;
    try {
      if (c === "play") { want = "play"; resume(true); }
      else if (c === "pause") { want = "pause"; clearTimeout(resumeTimer); nativePause.call(v); }
      else if (c === "seek") v.currentTime = Math.max(0, x);
      else if (c === "skip") v.currentTime = Math.max(0, (v.currentTime || 0) + x);
      else if (c === "rate") v.playbackRate = x;
      else if (c === "fit") { fit = String(x); v.setAttribute("data-modafox-vt", fit); }
      else if (c === "switch") {
        var dir = x < 0 ? -1 : 1;
        var v = act;
        if (v) {
          var vids = switchableVideos();
          var vi = vids.indexOf(v);
          var nextIdx = vi + dir;
          if (vi >= 0 && nextIdx >= 0 && nextIdx < vids.length) {
            var nextV = vids[nextIdx];
            want = "pause";
            clearTimeout(resumeTimer);
            nativePause.call(v);
            attach(nextV);
            want = "play";
            resume(true);
            return;
          }
          if (isTop) triggerNav(dir);
          else {
            try { window.top.postMessage({ __modafoxVtNavReq: dir }, "*"); } catch (e) {}
          }
          return;
        }
      }
      else if (c === "sub") {
        for (var j = 0; j < v.textTracks.length; j++) {
          var t = v.textTracks[j];
          if (t.kind !== "subtitles" && t.kind !== "captions") continue;
          t.mode = j === x ? "showing" : "disabled";
        }
      }
    } catch (e) {}
    push();
  }

  function resume(force) {
    var v = act;
    if (!v || want !== "play" || !v.paused || (v.ended && force !== true)) return;
    try {
      var p = nativePlay.call(v);
      if (p && p.catch) p.catch(function () {});
    } catch (e) {}
  }

  ["play", "playing", "pause", "ended", "loadedmetadata", "loadeddata", "canplay", "emptied", "volumechange"].forEach(function (n) {
    document.addEventListener(n, function (e) {
      if (act && e.target === act) {
        if (n === "play") want = "play";
        if (n === "pause" && want === "play") {
          clearTimeout(resumeTimer);
          resumeTimer = setTimeout(resume, 250);
        }
        push();
      } else {
        if (cand && e.target === cand && (n === "play" || n === "playing" || n === "pause")) {
          call("poke", candId);
        }
        schedule();
      }
    }, true);
  });
  document.addEventListener("pointerdown", function (e) {
    if (act || !cand || !candId) return;
    try {
      var r = cand.getBoundingClientRect();
      if (e.clientX >= r.left - 8 && e.clientX <= r.right + 8 &&
          e.clientY >= r.top - 8 && e.clientY <= r.bottom + 8) {
        call("poke", candId);
      }
    } catch (err) {}
  }, { capture: true, passive: true });
  ["seeked", "ratechange", "durationchange"].forEach(function (n) {
    document.addEventListener(n, function (e) {
      if (act && e.target === act) push();
      else if (cand && e.target === cand && n === "seeked") call("poke", candId);
    }, true);
  });
  document.addEventListener("fullscreenchange", onFullscreen, true);
  window.addEventListener("resize", function () { fitPin(); schedule(); });
  if (window.visualViewport) {
    window.visualViewport.addEventListener("resize", fitPin);
    window.visualViewport.addEventListener("scroll", fitPin);
  }
  window.addEventListener("scroll", function () {
    if (!isTop) { schedule(); return; }
    if (!scrolling) { scrolling = true; report(); }
    clearTimeout(scrollTimer);
    scrollTimer = setTimeout(function () { scrolling = false; report(); }, 250);
  }, { capture: true, passive: true });
  window.addEventListener("message", function (e) {
    var m = e.data;
    if (!m || typeof m !== "object") return;
    if (isTop && (m.__modafoxVtNavReq === -1 || m.__modafoxVtNavReq === 1)) {
      var fromChild = e.source === window;
      if (!fromChild && e.source) {
        var fKeys = Object.keys(frames);
        for (var fi = 0; fi < fKeys.length; fi++) {
          if (frames[fKeys[fi]] && frames[fKeys[fi]].w === e.source) { fromChild = true; break; }
        }
      }
      if (act && fromChild) triggerNav(m.__modafoxVtNavReq);
      return;
    }
    if (m.__modafoxVtPing && !isTop && e.source === window.parent) {
      refresh();
      return;
    }
    if (typeof m.__modafoxVt === "string" && e.source && Array.isArray(m.list)) {
      var valid = [];
      for (var i = 0; i < m.list.length; i++) {
        var it = m.list[i];
        if (it && typeof it.id === "string" && it.r && it.r.length === 4) valid.push(it);
      }
      frames[m.__modafoxVt] = { w: e.source, list: valid };
      schedule();
    }
  });
  window.addEventListener("pageshow", refresh);
  window.addEventListener("popstate", refresh);
  window.addEventListener("hashchange", refresh);
  document.addEventListener("visibilitychange", function () { if (!document.hidden) refresh(); });
  setInterval(report, 1500);

  function refresh() {
    last = "";
    pingFrames();
    schedule();
  }

  function setSite(v) {
    TAKE_SITE = !!v;
  }

  window.__modafoxVt = { enter: enter, cmd: cmd, pin: pin, release: release, refresh: refresh, setSite: setSite };
  if (fsEl() && TAKE_SITE) attach();
  pingFrames();
  schedule();
})();
