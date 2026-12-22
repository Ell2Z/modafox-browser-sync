var videoTakeover = (function () {
  var enabled = false;
  var entering = false, enterTimer = 0;
  var rid = Math.random().toString(36).slice(2);
  var seq = 0, cand = null, candId = "", act = null, lastAct = null, pinned = false, saved = null, fit = "fit";
  var timer = 0, scrollTimer = 0, scrolling = false, lastCand = "", lastNavSent = "", lastCueSig = "";
  var frames = {};
  var activeChildFrames = {};
  var want = "play", resumeTimer = 0, protectUntil = 0, pipGraceUntil = 0;
  var audioResyncTimer = 0, audioResyncDoneTimer = 0, audioResyncToken = 0, resyncingAudio = false, resyncAwaitingPlay = false;
  var ytHost = /(^|\.)youtube\.com$|^(www\.)?youtu\.be$/i;
  var ytStack = [];
  var watchStack = [];
  var cachedPlaylist = [];
  var lastTopUrl = isTop ? location.href : "";
  var lastSpaKey = isTop ? (location.origin + location.pathname + location.search) : "";
  var seenVideos = [];
  var hideDomCaptions = false;
  var userSubMode = "auto";
  var isWaiting = false;
  var managedTextTrack = null;
  var activeCueTrack = null;
  var ttBound = null;
  var atBound = null;
  var capNodes = [], capFixNodes = [], capAncNodes = [], shadowHostNodes = [];
  var injectedRoots = new WeakSet();
  var sheet = null, styleEl = null;

  function emit(eventName, payload) {
    var msg = payload || {};
    msg.k = "vt";
    msg.e = eventName;
    post(msg).catch(function () {});
  }

  function unwrap(obj) {
    try { return (obj && obj.wrappedJSObject) ? obj.wrappedJSObject : obj; } catch (e) { return obj; }
  }

  function rememberVideo(v) {
    if (!v || v.tagName !== "VIDEO") return;
    if (seenVideos.indexOf(v) < 0) {
      if (seenVideos.length > 32) {
        seenVideos = seenVideos.filter(function (x) { return x && x.isConnected; });
      }
      seenVideos.push(v);
    }
    if (enabled) schedule();
  }

  function collectVideos(root) {
    var out = [];
    function pushV(v) { if (v && out.indexOf(v) < 0) out.push(v); }
    function walk(node) {
      if (!node || !node.querySelectorAll) return;
      if (node.tagName === "VIDEO") pushV(node);
      var vids = node.getElementsByTagName ? node.getElementsByTagName("video") : node.querySelectorAll("video");
      for (var i = 0; i < vids.length; i++) pushV(vids[i]);
      var ownSr = shadowOf(node);
      if (ownSr) walk(ownSr);
      var all = node.querySelectorAll("*");
      for (var j = 0; j < all.length; j++) {
        var sr = shadowOf(all[j]);
        if (sr) walk(sr);
      }
    }
    walk(root);
    for (var k = 0; k < seenVideos.length; k++) {
      var sv = seenVideos[k];
      if (!sv || !sv.isConnected) continue;
      if (root === document || (root.contains && root.contains(sv))) pushV(sv);
    }
    return out;
  }

  function collectIframes(root) {
    var out = [];
    function walk(node) {
      if (!node || !node.querySelectorAll) return;
      var list = node.querySelectorAll("iframe");
      for (var i = 0; i < list.length; i++) out.push(list[i]);
      var ownSr = shadowOf(node);
      if (ownSr) walk(ownSr);
      var all = node.querySelectorAll("*");
      for (var j = 0; j < all.length; j++) {
        var sr = shadowOf(all[j]);
        if (sr) walk(sr);
      }
    }
    walk(root);
    return out;
  }

  var CSS =
    "video[data-modafox-vt]{position:fixed!important;left:0!important;top:0!important;right:0!important;bottom:0!important;width:100%!important;height:100%!important;min-width:0!important;min-height:0!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;box-sizing:border-box!important;transform:none!important;z-index:2147483646!important;background:#000!important;object-fit:contain!important;visibility:visible!important;opacity:1!important}" +
    "video[data-modafox-vt=fill]{object-fit:fill!important}" +
    "video[data-modafox-vt=cover]{object-fit:cover!important}" +
    "video[data-modafox-vt=none]{object-fit:scale-down!important}" +
    "video[data-modafox-vt=r169]{object-fit:fill!important;padding:max(0px,calc((var(--cvt-h,100dvh) - var(--cvt-w,100dvw) * 0.5625)/2)) max(0px,calc((var(--cvt-w,100dvw) - var(--cvt-h,100dvh) * 1.7778)/2))!important}" +
    "video[data-modafox-vt=r43]{object-fit:fill!important;padding:max(0px,calc((var(--cvt-h,100dvh) - var(--cvt-w,100dvw) * 0.75)/2)) max(0px,calc((var(--cvt-w,100dvw) - var(--cvt-h,100dvh) * 1.3333)/2))!important}" +
    "html[data-modafox-vt-pin] video[data-modafox-vt]{left:var(--cvt-l,0px)!important;top:var(--cvt-t,0px)!important;width:var(--cvt-w,100%)!important;height:var(--cvt-h,100%)!important;right:auto!important;bottom:auto!important}" +
    "html[data-modafox-vt-pin],html[data-modafox-vt-pin] body{background:#000!important}" +
    "html[data-modafox-vt-solo] *{visibility:hidden!important}" +
    "html[data-modafox-vt-solo] video[data-modafox-vt],html[data-modafox-vt-solo] [data-modafox-vt-host]{visibility:visible!important}" +
    "html[data-modafox-vt-solo] [data-modafox-vt-cap],html[data-modafox-vt-solo] [data-modafox-vt-cap] *{visibility:visible!important}" +
    "html[data-modafox-vt-hide-cap] [data-modafox-vt-cap],html[data-modafox-vt-hide-cap] [data-modafox-vt-cap] *{visibility:hidden!important;opacity:0!important}" +
    "html[data-modafox-vt-solo] [data-modafox-vt-cap-anc],html[data-modafox-vt-solo] [data-modafox-vt-host]{transform:none!important;filter:none!important;backdrop-filter:none!important;perspective:none!important;clip-path:none!important;isolation:auto!important;contain:none!important;z-index:auto!important;opacity:1!important;overflow:visible!important;will-change:auto!important;mix-blend-mode:normal!important;mask:none!important;-webkit-mask:none!important;container-type:normal!important}" +
    "[data-modafox-vt-cap]{z-index:2147483647!important;pointer-events:none!important}" +
    "[data-modafox-vt-cap-fix]{position:fixed!important;left:0!important;right:0!important;bottom:8%!important;text-align:center!important}";

  var CAPTION_SELECTORS =
    ".ytp-caption-window-container,.vjs-text-track-display,.jw-captions,.jw-text-track-display,.jw-text-track-container," +
    ".plyr__captions,.art-subtitle,.shaka-text-container,.dplayer-subtitle,.mejs__captions-layer,.fp-captions," +
    ".bmpui-ui-subtitle-overlay,.libassjs-canvas-parent,.libassjs-canvas,.jassub-canvas,.subtitles-octopus," +
    ".subtitles-octopus-canvas,.assjs-container,.ass-renderer,.video-subtitles,.subtitle-container,.caption-container," +
    ".captions-container,media-captions,[data-media-captions],.vds-captions";
  var CAPTION_GENERIC_SELECTORS =
    "[class*='subtitle' i],[class*='caption' i],[id*='subtitle' i],[id*='caption' i],[class*='sub-text' i],[class*='cc-text' i]";
  var CAPTION_EXCLUDE_RE =
    /(btn|button|ctrl|control|menu|setting|toggle|icon|picker|panel|popup|modal|list|dropdown|tooltip|header|footer|toolbar|slider|progress|seek|bar|switch|option|item|title|label|badge|trigger|action)/i;
  var CAPTION_BAD_ANCESTOR_RE =
    /(control[-_]?bar|player[-_]?controls|chrome[-_]?(bottom|top)|toolbar|settings[-_]?menu|context[-_]?menu|tooltip|popover)/i;
  var CANVAS_EXCLUDE_RE =
    /(cinematic|ambient|glow|blur|backdrop|background|poster|thumb|thumbnail|preview|storyboard|scrub|waveform|visualiz|spectrum|equalizer|particle|confetti|sparkle|shader|webgl|watermark|miniplayer|reflect)/i;
  var CAPTION_SKIP_TAGS = { BUTTON: 1, INPUT: 1, SELECT: 1, OPTION: 1, TEXTAREA: 1, LABEL: 1, A: 1, SVG: 1, IMG: 1, PATH: 1, USE: 1 };
  var CAPTION_SKIP_ROLES = { button: 1, menuitem: 1, menuitemcheckbox: 1, menuitemradio: 1, option: 1, listbox: 1, menu: 1, dialog: 1, tablist: 1, tab: 1, switch: 1, checkbox: 1, toolbar: 1 };

  function injectCssIntoRoot(root) {
    if (!root || injectedRoots.has(root)) return;
    try {
      if (root.adoptedStyleSheets) {
        if (!sheet) {
          sheet = new CSSStyleSheet();
          sheet.replaceSync(CSS);
        }
        var list = Array.prototype.slice.call(root.adoptedStyleSheets);
        if (list.indexOf(sheet) < 0) root.adoptedStyleSheets = list.concat([sheet]);
        injectedRoots.add(root);
        return;
      }
    } catch (e) {}
    try {
      var st = document.createElement("style");
      st.textContent = CSS;
      if (root === document) {
        if (styleEl && styleEl.isConnected) return;
        styleEl = st;
        (document.head || document.documentElement).appendChild(st);
      } else {
        root.appendChild(st);
      }
      injectedRoots.add(root);
    } catch (e) {}
  }

  function ensureCss(v) {
    injectCssIntoRoot(document);
    var node = v;
    while (node) {
      var rn = node.getRootNode ? node.getRootNode() : document;
      if (rn && rn !== document && rn.nodeType === 11) {
        injectCssIntoRoot(rn);
        node = rn.host;
      } else {
        break;
      }
    }
  }

  function clearShadowHosts() {
    for (var i = 0; i < shadowHostNodes.length; i++) {
      try { shadowHostNodes[i].removeAttribute("data-modafox-vt-host"); } catch (e) {}
    }
    shadowHostNodes = [];
  }

  function markShadowHosts(v) {
    clearShadowHosts();
    var node = v;
    while (node) {
      var rn = node.getRootNode ? node.getRootNode() : document;
      if (rn && rn !== document && rn.host) {
        var h = rn.host;
        try { h.setAttribute("data-modafox-vt-host", ""); } catch (e) {}
        shadowHostNodes.push(h);
        node = h;
      } else {
        break;
      }
    }
  }

  function clearCaptions() {
    var i;
    for (i = 0; i < capNodes.length; i++) {
      try { capNodes[i].removeAttribute("data-modafox-vt-cap"); } catch (e) {}
    }
    for (i = 0; i < capFixNodes.length; i++) {
      try { capFixNodes[i].removeAttribute("data-modafox-vt-cap-fix"); } catch (e) {}
    }
    for (i = 0; i < capAncNodes.length; i++) {
      try { capAncNodes[i].removeAttribute("data-modafox-vt-cap-anc"); } catch (e) {}
    }
    capNodes = [];
    capFixNodes = [];
    capAncNodes = [];
  }

  function isCaptionCandidate(el, exact) {
    if (!el || el.nodeType !== 1 || el.tagName === "VIDEO") return false;
    if (CAPTION_SKIP_TAGS[el.tagName]) return false;
    var role = (el.getAttribute && el.getAttribute("role") || "").toLowerCase();
    if (CAPTION_SKIP_ROLES[role]) return false;
    try { if (el.querySelector("video")) return false; } catch (e) {}
    // Never unhide anything nested inside a button, interactive control, or player controlbar.
    try {
      var anc = el.parentElement;
      for (var d = 0; d < 6 && anc && anc !== document.body; d++, anc = anc.parentElement) {
        if (CAPTION_SKIP_TAGS[anc.tagName]) return false;
        var aRole = (anc.getAttribute && anc.getAttribute("role") || "").toLowerCase();
        if (CAPTION_SKIP_ROLES[aRole]) return false;
        var aCls = typeof anc.className === "string" ? anc.className : (anc.className && anc.className.baseVal ? anc.className.baseVal : "");
        if (CAPTION_BAD_ANCESTOR_RE.test(aCls + " " + (anc.id || ""))) return false;
      }
    } catch (e) {}
    if (exact) return true;
    var cls = typeof el.className === "string" ? el.className : (el.className && el.className.baseVal ? el.className.baseVal : "");
    var clsId = (cls + " " + (el.id || "")).trim();
    if (CAPTION_EXCLUDE_RE.test(clsId)) return false;
    try {
      // Subtitles are text or canvas (libass), never SVG/IMG icons or interactive controls.
      if (el.querySelector("button,input,select,textarea,a[href],[role='button'],[role='menuitem'],svg,img")) return false;
    } catch (e) {}
    try {
      var r = el.getBoundingClientRect();
      if (r.width > 0 && r.width <= 72 && r.height > 0 && r.height <= 72 && !el.querySelector("canvas")) return false;
    } catch (e) {}
    return true;
  }

  function isOverlaySubtitleCanvas(el, vRect) {
    if (!el || el.tagName !== "CANVAS" || !vRect || vRect.width < 120 || vRect.height < 80) return false;
    if (!isCaptionCandidate(el, true)) return false;
    try {
      // Reject non-subtitle effect/backdrop canvases (e.g. YouTube Ambient Mode #cinematics)
      // and any canvas/wrapper styled with blur, backdrop-filter, or negative z-index.
      var cur = el;
      for (var d = 0; d < 5 && cur && cur !== document.body && cur !== document.documentElement; d++) {
        var cCls = typeof cur.className === "string" ? cur.className : (cur.className && cur.className.baseVal ? cur.className.baseVal : "");
        var cIdent = (cCls + " " + (cur.id || "") + " " + ((cur.getAttribute && cur.getAttribute("aria-label")) || "")).trim();
        if (cIdent && CANVAS_EXCLUDE_RE.test(cIdent)) return false;
        var cStyle = window.getComputedStyle(cur);
        if (cStyle) {
          if (cStyle.display === "none") return false;
          if (cStyle.filter && /blur\s*\(/i.test(cStyle.filter)) return false;
          if (cStyle.backdropFilter && cStyle.backdropFilter !== "none") return false;
          var cz = parseInt(cStyle.zIndex, 10);
          if (!isNaN(cz) && cz < 0) return false;
        }
        cur = cur.parentElement;
      }

      var cr = el.getBoundingClientRect();
      if (cr.width < vRect.width * 0.55 || cr.height < vRect.height * 0.35) return false;
      var overlapW = Math.min(cr.right, vRect.right) - Math.max(cr.left, vRect.left);
      var overlapH = Math.min(cr.bottom, vRect.bottom) - Math.max(cr.top, vRect.top);
      if (overlapW < vRect.width * 0.5 || overlapH < vRect.height * 0.3) return false;

      // Real subtitle canvases (ASS/JASSUB/libass) render readable text at crisp pixel resolution,
      // whereas ambient glow / backdrop canvases stretch tiny low-res buffers (e.g. 32x18 or 64x36).
      var bufW = el.width || 0;
      var bufH = el.height || 0;
      if (bufW < 200 || bufH < 100) return false;
      if (bufW < cr.width * 0.35 || bufH < cr.height * 0.35) return false;

      var cs = window.getComputedStyle(el);
      var peNone = cs && cs.pointerEvents === "none";
      var positioned = cs && (cs.position === "absolute" || cs.position === "fixed");
      if (!peNone && !positioned) return false;

      // Subtitle overlays paint in front of the video, not behind it in DOM/stacking order.
      if (act && act.compareDocumentPosition) {
        var pos = act.compareDocumentPosition(el);
        var isBeforeVideo = !!(pos & 2); // Node.DOCUMENT_POSITION_PRECEDING
        if (isBeforeVideo) {
          var elZ = cs ? parseInt(cs.zIndex, 10) : NaN;
          var actCs = window.getComputedStyle(act);
          var actZ = actCs ? parseInt(actCs.zIndex, 10) : NaN;
          if (isNaN(elZ) || elZ <= (isNaN(actZ) ? 0 : actZ)) return false;
        }
      }

      return true;
    } catch (e) {
      return false;
    }
  }

  function findCaptionNodes(root) {
    var raw = [];
    var vRect = null;
    if (act) {
      try { vRect = act.getBoundingClientRect(); } catch (e) {}
    }
    function add(el, exact) {
      if (raw.indexOf(el) >= 0) return;
      if (!isCaptionCandidate(el, exact)) return;
      raw.push(el);
    }
    function walk(node) {
      if (!node || !node.querySelectorAll) return;
      try {
        var exactList = node.querySelectorAll(CAPTION_SELECTORS);
        for (var i = 0; i < exactList.length; i++) add(exactList[i], true);
        var genList = node.querySelectorAll(CAPTION_GENERIC_SELECTORS);
        for (var j = 0; j < genList.length; j++) add(genList[j], false);
        if (vRect) {
          var canvases = node.querySelectorAll("canvas");
          for (var c = 0; c < canvases.length; c++) {
            if (isOverlaySubtitleCanvas(canvases[c], vRect)) add(canvases[c], true);
          }
        }
      } catch (e) {}
      var ownSr = shadowOf(node);
      if (ownSr) walk(ownSr);
      try {
        var all = node.querySelectorAll("*");
        for (var s = 0; s < all.length; s++) {
          var sr = shadowOf(all[s]);
          if (sr) walk(sr);
        }
      } catch (e) {}
    }
    walk(root);
    var out = [];
    for (var k = 0; k < raw.length; k++) {
      var el = raw[k], inside = false;
      for (var m = 0; m < raw.length; m++) {
        if (m !== k && raw[m].contains && raw[m].contains(el)) { inside = true; break; }
      }
      if (!inside) out.push(el);
    }
    return out;
  }

  function needsStackingReset(cs) {
    if (!cs) return false;
    return cs.transform !== "none" ||
      cs.filter !== "none" ||
      (cs.backdropFilter && cs.backdropFilter !== "none") ||
      cs.perspective !== "none" ||
      (cs.clipPath && cs.clipPath !== "none") ||
      cs.isolation === "isolate" ||
      (cs.contain && cs.contain !== "none") ||
      cs.opacity !== "1" ||
      cs.zIndex !== "auto" ||
      cs.overflow !== "visible" ||
      cs.overflowX !== "visible" ||
      cs.overflowY !== "visible" ||
      (cs.willChange && cs.willChange !== "auto") ||
      (cs.mixBlendMode && cs.mixBlendMode !== "normal") ||
      (cs.maskImage && cs.maskImage !== "none") ||
      (cs.containerType && cs.containerType !== "normal");
  }

  function captionSearchRoot(v) {
    var f = fsEl();
    if (f && f.tagName !== "VIDEO") return f;
    if (!v) return null;
    var best = v.parentElement;
    if (!best) {
      var rn = v.getRootNode ? v.getRootNode() : null;
      if (rn && rn.nodeType === 11) return rn;
      return null;
    }
    try {
      var vr = v.getBoundingClientRect();
      var p = best;
      for (var depth = 0; depth < 6 && p && p !== document.body && p !== document.documentElement; depth++) {
        var pr = p.getBoundingClientRect();
        if (findCaptionNodes(p).length > 0) return p;
        if (pr.width <= Math.max(vr.width * 1.5, window.innerWidth) && pr.height <= Math.max(vr.height * 1.6, window.innerHeight)) {
          best = p;
        }
        p = p.parentElement;
      }
    } catch (e) {}
    return best;
  }

  function markCaptions() {
    var root = captionSearchRoot(act);
    if (!root) {
      clearCaptions();
      return;
    }
    var found = findCaptionNodes(root);
    var fixNext = [];
    var ancNext = [];
    var i, p, cs;
    for (i = 0; i < found.length; i++) {
      try {
        if (capFixNodes.indexOf(found[i]) >= 0) {
          fixNext.push(found[i]);
        } else {
          cs = window.getComputedStyle(found[i]);
          if (cs && cs.position === "static") fixNext.push(found[i]);
        }
        // Walk all ancestors including root up to documentElement, crossing shadow roots.
        p = found[i].parentElement;
        if (!p && found[i].getRootNode) {
          var frn = found[i].getRootNode();
          if (frn && frn.host) p = frn.host;
        }
        while (p && p !== document.documentElement) {
          if (ancNext.indexOf(p) < 0 && (capAncNodes.indexOf(p) >= 0 || needsStackingReset(window.getComputedStyle(p)))) {
            ancNext.push(p);
          }
          if (p.parentElement) {
            p = p.parentElement;
          } else if (p.getRootNode && p.getRootNode().host) {
            p = p.getRootNode().host;
          } else {
            break;
          }
        }
      } catch (e) {}
    }
    for (i = 0; i < capNodes.length; i++) {
      if (found.indexOf(capNodes[i]) < 0) { try { capNodes[i].removeAttribute("data-modafox-vt-cap"); } catch (e) {} }
    }
    for (i = 0; i < capFixNodes.length; i++) {
      if (fixNext.indexOf(capFixNodes[i]) < 0) { try { capFixNodes[i].removeAttribute("data-modafox-vt-cap-fix"); } catch (e) {} }
    }
    for (i = 0; i < capAncNodes.length; i++) {
      if (ancNext.indexOf(capAncNodes[i]) < 0) { try { capAncNodes[i].removeAttribute("data-modafox-vt-cap-anc"); } catch (e) {} }
    }
    for (i = 0; i < found.length; i++) {
      try {
        if (!found[i].hasAttribute("data-modafox-vt-cap")) found[i].setAttribute("data-modafox-vt-cap", "");
        var rn = found[i].getRootNode ? found[i].getRootNode() : document;
        if (rn && rn !== document && rn.nodeType === 11) injectCssIntoRoot(rn);
      } catch (e) {}
    }
    for (i = 0; i < fixNext.length; i++) {
      try { if (!fixNext[i].hasAttribute("data-modafox-vt-cap-fix")) fixNext[i].setAttribute("data-modafox-vt-cap-fix", ""); } catch (e) {}
    }
    for (i = 0; i < ancNext.length; i++) {
      try { if (!ancNext[i].hasAttribute("data-modafox-vt-cap-anc")) ancNext[i].setAttribute("data-modafox-vt-cap-anc", ""); } catch (e) {}
    }
    capNodes = found;
    capFixNodes = fixNext;
    capAncNodes = ancNext;
  }

  function applyDomCapHidden(hide) {
    hideDomCaptions = !!hide;
    try {
      if (hideDomCaptions) document.documentElement.setAttribute("data-modafox-vt-hide-cap", "");
      else document.documentElement.removeAttribute("data-modafox-vt-hide-cap");
    } catch (e) {}
  }

  function fsTarget(v) {
    var best = v;
    try {
      var vr = v.getBoundingClientRect();
      var p = v.parentElement;
      while (p && p !== document.body && p !== document.documentElement) {
        var pr = p.getBoundingClientRect();
        var tight = pr.width <= vr.width * 1.15 + 32 && pr.height <= vr.height * 1.35 + 64;
        var hasCap = findCaptionNodes(p).length > 0 && pr.height <= vr.height * 1.6 + 120;
        if (tight || hasCap) best = p;
        else break;
        p = p.parentElement;
      }
    } catch (e) {}
    return best;
  }

  // ---- Standard Player Engine Adapters (feature-detected, site-agnostic) ----

  function findEngine(v) {
    var rawV = unwrap(v);
    var eng = {};
    if (!W) return eng;

    // 1. hls.js
    try {
      var hls = rawV._hls || rawV.hls || rawV.__hls || (W.hls && W.hls.media === rawV ? W.hls : null);
      if (!hls && W.Hls && rawV.parentElement) {
        var p = rawV.parentElement;
        for (var d = 0; d < 4 && p; d++, p = p.parentElement) {
          var rp = unwrap(p);
          if (rp && rp.hls && rp.hls.media === rawV) { hls = rp.hls; break; }
        }
      }
      if (hls && (Array.isArray(hls.levels) || Array.isArray(hls.audioTracks))) eng.hls = hls;
    } catch (e) {}

    // 2. dash.js
    try {
      var dash = rawV._dash || rawV.dashPlayer || (W.dashPlayer && typeof W.dashPlayer.getTracksFor === "function" ? W.dashPlayer : null);
      if (dash && typeof dash.getTracksFor === "function") eng.dash = dash;
    } catch (e) {}

    // 3. Shaka Player
    try {
      var shaka = rawV.shakaPlayer || rawV._shaka || null;
      if (!shaka && rawV.ui && typeof rawV.ui.getControls === "function") {
        var ctrl = rawV.ui.getControls();
        if (ctrl && typeof ctrl.getPlayer === "function") shaka = ctrl.getPlayer();
      }
      if (!shaka && rawV.parentElement) {
        var sp = rawV.parentElement;
        for (var sd = 0; sd < 4 && sp; sd++, sp = sp.parentElement) {
          var rsp = unwrap(sp);
          if (rsp && rsp.ui && typeof rsp.ui.getControls === "function") {
            var sc = rsp.ui.getControls();
            if (sc && typeof sc.getPlayer === "function") { shaka = sc.getPlayer(); break; }
          }
        }
      }
      if (shaka && typeof shaka.getVariantTracks === "function") eng.shaka = shaka;
    } catch (e) {}

    // 4. Video.js
    try {
      var vjs = W.videojs;
      if (vjs && typeof vjs.getPlayers === "function") {
        var players = vjs.getPlayers();
        if (players) {
          var keys = W.Object.keys(players);
          for (var i = 0; i < keys.length; i++) {
            var pl = players[keys[i]];
            if (pl && typeof pl.el === "function") {
              var el = pl.el();
              if (el && (el === rawV || (el.contains && el.contains(rawV)))) {
                eng.vjs = pl;
                if (!eng.hls && pl.tech_ && pl.tech_.hls) eng.hls = pl.tech_.hls;
                break;
              }
            }
          }
        }
      }
    } catch (e) {}

    // 5. JW Player
    try {
      if (typeof W.jwplayer === "function") {
        for (var ji = 0; ji < 8; ji++) {
          var jw = W.jwplayer(ji);
          if (!jw || typeof jw.getContainer !== "function") break;
          var jc = jw.getContainer();
          if (jc && jc.contains && jc.contains(rawV)) { eng.jw = jw; break; }
        }
      }
    } catch (e) {}

    // 6. Plyr
    try {
      var plyr = rawV.plyr || (W.player && W.player.media === rawV ? W.player : null);
      if (plyr && (typeof plyr.quality !== "undefined" || typeof plyr.currentTrack !== "undefined")) eng.plyr = plyr;
    } catch (e) {}

    // 7. ArtPlayer
    try {
      var art = rawV.art || (W.art && W.art.video === rawV ? W.art : null);
      if (art && (Array.isArray(art.quality) || art.subtitle)) eng.art = art;
    } catch (e) {}

    // 8. Generic capability-detected player element (e.g. movie_player API)
    try {
      var mp = document.getElementById("movie_player");
      if (mp) {
        var rmp = unwrap(mp);
        if (rmp && (typeof rmp.getAvailableQualityLevels === "function" || typeof rmp.getAvailableAudioTracks === "function")) {
          if (mp.contains && mp.contains(v)) eng.mp = rmp;
        }
      }
    } catch (e) {}

    return eng;
  }

  function readAudioTracks(v, eng) {
    var out = [];
    // 1. W3C HTML5 audioTracks
    try {
      var at = v.audioTracks;
      if (at && at.length >= 2) {
        for (var i = 0; i < at.length; i++) {
          var t = at[i];
          out.push({
            id: "na:" + i,
            l: String(t.label || ""),
            g: String(t.language || ""),
            k: String(t.kind || ""),
            on: !!t.enabled
          });
        }
        return out;
      }
    } catch (e) {}

    // 2. hls.js
    try {
      if (eng.hls && eng.hls.audioTracks && eng.hls.audioTracks.length >= 2) {
        var hList = eng.hls.audioTracks;
        var hCur = Number(eng.hls.audioTrack);
        for (var hi = 0; hi < hList.length; hi++) {
          var ht = hList[hi];
          out.push({
            id: "ea:hls:" + hi,
            l: String(ht.name || ht.label || ""),
            g: String(ht.lang || ht.language || ""),
            k: "",
            on: hi === hCur
          });
        }
        return out;
      }
    } catch (e) {}

    // 3. Shaka Player
    try {
      if (eng.shaka) {
        var variants = eng.shaka.getVariantTracks() || [];
        var seen = {};
        var cur = null;
        for (var si = 0; si < variants.length; si++) {
          var sv = variants[si];
          if (sv.active) cur = sv;
        }
        for (var sj = 0; sj < variants.length; sj++) {
          var vt = variants[sj];
          var lang = String(vt.language || "");
          var role = Array.isArray(vt.audioRoles) && vt.audioRoles.length ? String(vt.audioRoles[0]) : "";
          var label = String(vt.label || "");
          var key = lang + "|" + role + "|" + label;
          if (!lang && !label) continue;
          if (seen[key]) continue;
          seen[key] = true;
          var isSel = !!(cur && String(cur.language || "") === lang &&
            (Array.isArray(cur.audioRoles) && cur.audioRoles.length ? String(cur.audioRoles[0]) : "") === role &&
            String(cur.label || "") === label);
          out.push({
            id: "ea:shaka:" + encodeURIComponent(lang) + ":" + encodeURIComponent(role),
            l: label,
            g: lang,
            k: role,
            ch: Number(vt.channelsCount) || 0,
            on: isSel
          });
        }
        if (out.length >= 2) return out;
        out = [];
      }
    } catch (e) {}

    // 4. dash.js
    try {
      if (eng.dash && typeof eng.dash.getTracksFor === "function") {
        var dList = eng.dash.getTracksFor("audio") || [];
        var dCur = typeof eng.dash.getCurrentTrackFor === "function" ? eng.dash.getCurrentTrackFor("audio") : null;
        if (dList.length >= 2) {
          for (var di = 0; di < dList.length; di++) {
            var dt = dList[di];
            var dRole = Array.isArray(dt.roles) && dt.roles.length ? String(dt.roles[0]) : "";
            out.push({
              id: "ea:dash:" + di,
              l: String((dt.labels && dt.labels[0] && dt.labels[0].text) || dt.label || ""),
              g: String(dt.lang || ""),
              k: dRole,
              on: !!(dCur && (dt === dCur || (dt.id !== undefined && dt.id === dCur.id && dt.lang === dCur.lang)))
            });
          }
          return out;
        }
      }
    } catch (e) {}

    // 5. Video.js
    try {
      if (eng.vjs && typeof eng.vjs.audioTracks === "function") {
        var vat = eng.vjs.audioTracks();
        if (vat && vat.length >= 2) {
          for (var vi = 0; vi < vat.length; vi++) {
            var vt2 = vat[vi];
            out.push({
              id: "ea:vjs:" + vi,
              l: String(vt2.label || ""),
              g: String(vt2.language || ""),
              k: String(vt2.kind || ""),
              on: !!vt2.enabled
            });
          }
          return out;
        }
      }
    } catch (e) {}

    // 6. JW Player
    try {
      if (eng.jw && typeof eng.jw.getAudioTracks === "function") {
        var jList = eng.jw.getAudioTracks() || [];
        var jCur = typeof eng.jw.getCurrentAudioTrack === "function" ? Number(eng.jw.getCurrentAudioTrack()) : -1;
        if (jList.length >= 2) {
          for (var ji = 0; ji < jList.length; ji++) {
            var jt = jList[ji];
            out.push({
              id: "ea:jw:" + ji,
              l: String(jt.name || jt.label || ""),
              g: String(jt.language || ""),
              k: "",
              on: ji === jCur
            });
          }
          return out;
        }
      }
    } catch (e) {}

    // 7. Capability-detected player audio tracks
    try {
      if (eng.mp && typeof eng.mp.getAvailableAudioTracks === "function") {
        var mList = eng.mp.getAvailableAudioTracks() || [];
        var mCur = typeof eng.mp.getAudioTrack === "function" ? eng.mp.getAudioTrack() : null;
        var mCurId = mCur ? String(mCur.id || (mCur.toString ? mCur.toString() : "")) : "";
        if (mList.length >= 2) {
          for (var mi = 0; mi < mList.length; mi++) {
            var mt = mList[mi];
            var mLabel = "";
            var mLang = "";
            try {
              if (mt.displayName) mLabel = String(mt.displayName);
              else if (mt.name) mLabel = String(mt.name);
              else if (typeof mt.toString === "function") mLabel = String(mt.toString());
              if (mt.languageCode) mLang = String(mt.languageCode);
            } catch (e2) {}
            if (mLabel === "[object Object]") mLabel = "";
            var mtId = String(mt.id || mLabel || mi);
            out.push({
              id: "ea:mp:" + mi,
              l: mLabel,
              g: mLang,
              k: "",
              on: !!(mCur && (mt === mCur || (mCurId && mtId === mCurId)))
            });
          }
          return out;
        }
      }
    } catch (e) {}

    return out;
  }

  function readQualityTracks(v, eng) {
    var out = [];
    var isAuto = true;
    var curHeight = Number(v.videoHeight) || 0;

    // 1. hls.js
    try {
      if (eng.hls && eng.hls.levels && eng.hls.levels.length >= 2) {
        var levels = eng.hls.levels;
        isAuto = !!eng.hls.autoLevelEnabled || Number(eng.hls.loadLevel) < 0;
        var selIdx = isAuto ? -1 : Number(eng.hls.nextLevel >= 0 ? eng.hls.nextLevel : eng.hls.currentLevel);
        for (var i = 0; i < levels.length; i++) {
          var lv = levels[i];
          out.push({
            id: "eq:hls:" + i,
            l: String(lv.name || ""),
            h: Number(lv.height) || 0,
            br: Number(lv.bitrate) || 0,
            fps: Number(lv.frameRate) || 0,
            on: !isAuto && i === selIdx
          });
        }
        return { list: out, auto: isAuto, curH: curHeight };
      }
    } catch (e) {}

    // 2. Shaka Player
    try {
      if (eng.shaka) {
        var variants = eng.shaka.getVariantTracks() || [];
        var cfg = typeof eng.shaka.getConfiguration === "function" ? eng.shaka.getConfiguration() : null;
        isAuto = !cfg || !cfg.abr || cfg.abr.enabled !== false;
        var activeV = null;
        for (var a = 0; a < variants.length; a++) if (variants[a].active) { activeV = variants[a]; break; }
        var activeLang = activeV ? String(activeV.language || "") : "";
        var seenQ = {};
        for (var j = 0; j < variants.length; j++) {
          var vt = variants[j];
          if (activeLang && String(vt.language || "") !== activeLang) continue;
          var h = Number(vt.height) || 0;
          var br = Number(vt.videoBandwidth || vt.bandwidth) || 0;
          var fps = Number(vt.frameRate) || 0;
          var qk = h + "|" + br + "|" + Math.round(fps);
          if (seenQ[qk]) continue;
          seenQ[qk] = true;
          out.push({
            id: "eq:shaka:" + Number(vt.id),
            l: String(vt.label || ""),
            h: h,
            br: br,
            fps: fps,
            on: !isAuto && !!vt.active
          });
        }
        if (out.length >= 2) return { list: out, auto: isAuto, curH: curHeight };
        out = [];
      }
    } catch (e) {}

    // 3. dash.js
    try {
      if (eng.dash && typeof eng.dash.getBitrateInfoListFor === "function") {
        var bList = eng.dash.getBitrateInfoListFor("video") || [];
        if (bList.length >= 2) {
          var dSettings = typeof eng.dash.getSettings === "function" ? eng.dash.getSettings() : null;
          isAuto = !dSettings || !dSettings.streaming || !dSettings.streaming.abr ||
            !dSettings.streaming.abr.autoSwitchBitrate || dSettings.streaming.abr.autoSwitchBitrate.video !== false;
          var curQ = typeof eng.dash.getQualityFor === "function" ? Number(eng.dash.getQualityFor("video")) : -1;
          for (var di = 0; di < bList.length; di++) {
            var bi = bList[di];
            out.push({
              id: "eq:dash:" + Number(bi.qualityIndex !== undefined ? bi.qualityIndex : di),
              l: "",
              h: Number(bi.height) || 0,
              br: Number(bi.bitrate) || 0,
              fps: 0,
              on: !isAuto && di === curQ
            });
          }
          return { list: out, auto: isAuto, curH: curHeight };
        }
      }
    } catch (e) {}

    // 4. Video.js qualityLevels plugin
    try {
      if (eng.vjs && typeof eng.vjs.qualityLevels === "function") {
        var ql = eng.vjs.qualityLevels();
        if (ql && ql.length >= 2) {
          var enabledCount = 0;
          var singleIdx = -1;
          for (var qi = 0; qi < ql.length; qi++) {
            if (ql[qi].enabled) { enabledCount++; singleIdx = qi; }
          }
          isAuto = enabledCount !== 1;
          for (var qj = 0; qj < ql.length; qj++) {
            var q = ql[qj];
            out.push({
              id: "eq:vjs:" + qj,
              l: "",
              h: Number(q.height) || 0,
              br: Number(q.bitrate) || 0,
              fps: Number(q.frameRate) || 0,
              on: !isAuto && qj === singleIdx
            });
          }
          return { list: out, auto: isAuto, curH: curHeight };
        }
      }
    } catch (e) {}

    // 5. JW Player
    try {
      if (eng.jw && typeof eng.jw.getQualityLevels === "function") {
        var jl = eng.jw.getQualityLevels() || [];
        var jc = typeof eng.jw.getCurrentQuality === "function" ? Number(eng.jw.getCurrentQuality()) : 0;
        if (jl.length >= 2) {
          isAuto = jc <= 0 && String((jl[0] && jl[0].label) || "").toLowerCase() === "auto";
          for (var ji = 0; ji < jl.length; ji++) {
            var jq = jl[ji];
            if (String(jq.label || "").toLowerCase() === "auto") continue;
            out.push({
              id: "eq:jw:" + ji,
              l: String(jq.label || ""),
              h: Number(jq.height) || 0,
              br: Number(jq.bitrate) || 0,
              fps: 0,
              on: !isAuto && ji === jc
            });
          }
          if (out.length >= 2) return { list: out, auto: isAuto, curH: curHeight };
          out = [];
        }
      }
    } catch (e) {}

    // 6. Plyr
    try {
      if (eng.plyr && eng.plyr.config && eng.plyr.config.quality && Array.isArray(eng.plyr.config.quality.options)) {
        var po = eng.plyr.config.quality.options;
        var pc = Number(eng.plyr.quality);
        if (po.length >= 2) {
          isAuto = false;
          for (var pi = 0; pi < po.length; pi++) {
            var ph = Number(po[pi]) || 0;
            if (ph <= 0) continue;
            out.push({ id: "eq:plyr:" + ph, l: ph + "p", h: ph, br: 0, fps: 0, on: ph === pc });
          }
          if (out.length >= 2) return { list: out, auto: isAuto, curH: curHeight };
          out = [];
        }
      }
    } catch (e) {}

    // 7. Capability-detected player quality API (e.g. movie_player)
    try {
      if (eng.mp && typeof eng.mp.getAvailableQualityData === "function") {
        var qData = eng.mp.getAvailableQualityData() || [];
        var curData = typeof eng.mp.getPlaybackQuality === "function" ? String(eng.mp.getPlaybackQuality() || "") : "";
        if (qData.length >= 2) {
          isAuto = !eng.mp.__mfManualQ;
          for (var mi = 0; mi < qData.length; mi++) {
            var qd = qData[mi];
            var qName = String(qd.quality || "");
            if (!qName || qName === "auto") continue;
            var qLabel = String(qd.qualityLabel || qName);
            var mH = qLabel.match(/(\d{3,4})p/);
            out.push({
              id: "eq:mp:" + qName,
              l: qLabel,
              h: mH ? Number(mH[1]) : 0,
              br: 0,
              fps: 0,
              on: !isAuto && qName === curData
            });
          }
          if (out.length >= 2) return { list: out, auto: isAuto, curH: curHeight };
          out = [];
        }
      }
    } catch (e) {}

    return { list: out, auto: isAuto, curH: curHeight };
  }

  function readSubtitleTracks(v, eng) {
    var out = [];
    // 1. W3C HTML5 textTracks
    try {
      var list = v.textTracks;
      if (list && list.length > 0) {
        for (var i = 0; i < list.length; i++) {
          var k = list[i];
          if (k.kind && k.kind !== "subtitles" && k.kind !== "captions") continue;
          var isOn = k.mode === "showing" || (k.mode === "hidden" && k === managedTextTrack);
          out.push({
            id: "nt:" + i,
            l: String(k.label || ""),
            g: String(k.language || ""),
            k: String(k.kind || "subtitles"),
            on: isOn
          });
        }
        if (out.length > 0) return out;
      }
    } catch (e) {}

    // 2. hls.js subtitleTracks
    try {
      if (eng.hls && eng.hls.subtitleTracks && eng.hls.subtitleTracks.length > 0) {
        var hSubs = eng.hls.subtitleTracks;
        var hCur = Number(eng.hls.subtitleTrack);
        for (var hi = 0; hi < hSubs.length; hi++) {
          var hs = hSubs[hi];
          out.push({
            id: "et:hls:" + hi,
            l: String(hs.name || hs.label || ""),
            g: String(hs.lang || ""),
            k: hs.forced ? "forced" : "subtitles",
            on: hi === hCur
          });
        }
        return out;
      }
    } catch (e) {}

    // 3. Shaka Player textTracks
    try {
      if (eng.shaka && typeof eng.shaka.getTextTracks === "function") {
        var sSubs = eng.shaka.getTextTracks() || [];
        var sVis = typeof eng.shaka.isTextTrackVisible === "function" ? !!eng.shaka.isTextTrackVisible() : false;
        for (var si = 0; si < sSubs.length; si++) {
          var ss = sSubs[si];
          out.push({
            id: "et:shaka:" + Number(ss.id),
            l: String(ss.label || ""),
            g: String(ss.language || ""),
            k: ss.forced ? "forced" : String(ss.kind || "subtitles"),
            on: sVis && !!ss.active
          });
        }
        if (out.length > 0) return out;
      }
    } catch (e) {}

    // 4. dash.js text tracks
    try {
      if (eng.dash && typeof eng.dash.getTracksFor === "function") {
        var dSubs = eng.dash.getTracksFor("text") || [];
        var dCur = typeof eng.dash.getCurrentTextTrackIndex === "function" ? Number(eng.dash.getCurrentTextTrackIndex()) : -1;
        for (var di = 0; di < dSubs.length; di++) {
          var ds = dSubs[di];
          out.push({
            id: "et:dash:" + di,
            l: String((ds.labels && ds.labels[0] && ds.labels[0].text) || ds.label || ""),
            g: String(ds.lang || ""),
            k: Array.isArray(ds.roles) && ds.roles.length ? String(ds.roles[0]) : "subtitles",
            on: di === dCur
          });
        }
        if (out.length > 0) return out;
      }
    } catch (e) {}

    // 5. JW Player captions
    try {
      if (eng.jw && typeof eng.jw.getCaptionsList === "function") {
        var jSubs = eng.jw.getCaptionsList() || [];
        var jCur = typeof eng.jw.getCurrentCaptions === "function" ? Number(eng.jw.getCurrentCaptions()) : 0;
        for (var ji = 0; ji < jSubs.length; ji++) {
          var js = jSubs[ji];
          if (ji === 0 && String(js.label || "").toLowerCase() === "off") continue;
          out.push({
            id: "et:jw:" + ji,
            l: String(js.label || ""),
            g: String(js.language || ""),
            k: "subtitles",
            on: ji === jCur
          });
        }
        if (out.length > 0) return out;
      }
    } catch (e) {}

    return out;
  }

  function cancelAudioResync() {
    audioResyncToken++;
    clearTimeout(audioResyncTimer);
    clearTimeout(audioResyncDoneTimer);
    resyncingAudio = false;
    resyncAwaitingPlay = false;
  }

  function scheduleAudioResync(v, eng, isNativeTrack) {
    cancelAudioResync();
    if (!v || v.ended) return;
    var wasPlaying = !v.paused;
    var isLive = !isFinite(v.duration) || v.duration <= 0;
    var savedTime = v.currentTime || 0;
    var token = ++audioResyncToken;

    if (!wasPlaying) {
      if (!isLive && savedTime > 0) {
        audioResyncTimer = setTimeout(function () {
          if (token !== audioResyncToken || act !== v) return;
          try { v.currentTime = savedTime; } catch (e) {}
        }, isNativeTrack ? 60 : 250);
      }
      return;
    }

    resyncingAudio = true;
    want = "play";
    protectUntil = Date.now() + 2500;

    function pausePlayer() {
      try {
        if (eng.mp && typeof eng.mp.pauseVideo === "function") eng.mp.pauseVideo();
        else v.pause();
      } catch (e) {
        try { v.pause(); } catch (e2) {}
      }
    }

    function playPlayer() {
      if (token !== audioResyncToken || act !== v) return;
      resyncAwaitingPlay = true;
      try {
        if (eng.mp && typeof eng.mp.playVideo === "function") {
          eng.mp.playVideo();
        } else {
          var p = v.play();
          if (p && p.catch) p.catch(function () {});
        }
      } catch (e) {}
      audioResyncDoneTimer = setTimeout(function () {
        if (token !== audioResyncToken) return;
        resyncingAudio = false;
        resyncAwaitingPlay = false;
        push();
      }, 450);
    }

    function finishResync() {
      if (token !== audioResyncToken || act !== v) return;
      if (isLive) {
        playPlayer();
        return;
      }
      var target = Math.max(0, (v.currentTime || savedTime) - 0.05);
      var resumed = false;
      function onSeeked() {
        if (resumed) return;
        resumed = true;
        try { v.removeEventListener("seeked", onSeeked); } catch (e) {}
        clearTimeout(audioResyncDoneTimer);
        playPlayer();
      }
      try {
        v.addEventListener("seeked", onSeeked, { once: true });
        v.currentTime = target;
      } catch (e) {
        onSeeked();
        return;
      }
      audioResyncDoneTimer = setTimeout(onSeeked, 450);
    }

    // Pause immediately to flush Gecko's AudioSink clock before the new audio track renders.
    pausePlayer();

    // If hls.js is active, trigger finish as soon as AUDIO_TRACK_SWITCHED fires (with timeout fallback).
    var hlsSwitchedHooked = false;
    try {
      if (eng.hls && typeof eng.hls.once === "function" && W && W.Hls && W.Hls.Events && W.Hls.Events.AUDIO_TRACK_SWITCHED) {
        hlsSwitchedHooked = true;
        eng.hls.once(W.Hls.Events.AUDIO_TRACK_SWITCHED, function () {
          if (token !== audioResyncToken) return;
          clearTimeout(audioResyncTimer);
          audioResyncTimer = setTimeout(finishResync, 80);
        });
      }
    } catch (e) {}

    var delayMs = isNativeTrack ? 80 : (hlsSwitchedHooked ? 650 : 280);
    audioResyncTimer = setTimeout(finishResync, delayMs);
  }

  function applyAudioTrack(v, eng, id) {
    if (id === "auto") {
      try { if (eng.hls) eng.hls.audioTrack = -1; } catch (e) {}
      scheduleAudioResync(v, eng, false);
      return;
    }
    if (id.indexOf("na:") === 0) {
      var idx = parseInt(id.slice(3), 10);
      try {
        var at = v.audioTracks;
        if (at) {
          for (var i = 0; i < at.length; i++) at[i].enabled = (i === idx);
        }
      } catch (e) {}
      scheduleAudioResync(v, eng, true);
      return;
    }
    if (id.indexOf("ea:hls:") === 0 && eng.hls) {
      try { eng.hls.audioTrack = parseInt(id.slice(7), 10); } catch (e) {}
      scheduleAudioResync(v, eng, false);
      return;
    }
    if (id.indexOf("ea:shaka:") === 0 && eng.shaka) {
      var parts = id.slice(9).split(":");
      var lang = decodeURIComponent(parts[0] || "");
      var role = decodeURIComponent(parts[1] || "");
      try {
        eng.shaka.selectAudioLanguage(lang, role || undefined);
        // Flush stale audio buffer immediately by re-selecting matching variant with clearBuffer=true when available.
        var vars = eng.shaka.getVariantTracks ? (eng.shaka.getVariantTracks() || []) : [];
        var curH = Number(v.videoHeight) || 0;
        var best = null;
        for (var si = 0; si < vars.length; si++) {
          var sv = vars[si];
          var svRole = Array.isArray(sv.audioRoles) && sv.audioRoles.length ? String(sv.audioRoles[0]) : "";
          if (String(sv.language || "") === lang && (!role || svRole === role)) {
            if (!best || (curH > 0 && Math.abs((Number(sv.height) || 0) - curH) < Math.abs((Number(best.height) || 0) - curH))) {
              best = sv;
            }
          }
        }
        if (best && typeof eng.shaka.selectVariantTrack === "function") {
          eng.shaka.selectVariantTrack(best, true, 0);
        }
      } catch (e) {}
      scheduleAudioResync(v, eng, false);
      return;
    }
    if (id.indexOf("ea:dash:") === 0 && eng.dash) {
      try {
        if (typeof eng.dash.updateSettings === "function") {
          eng.dash.updateSettings({ streaming: { trackSwitchMode: { audio: "alwaysReplace" } } });
        }
        var dList = eng.dash.getTracksFor("audio") || [];
        var dt = dList[parseInt(id.slice(8), 10)];
        if (dt) eng.dash.setCurrentTrack(dt);
      } catch (e) {}
      scheduleAudioResync(v, eng, false);
      return;
    }
    if (id.indexOf("ea:vjs:") === 0 && eng.vjs) {
      try {
        var vat = eng.vjs.audioTracks();
        var vi = parseInt(id.slice(7), 10);
        for (var j = 0; j < vat.length; j++) vat[j].enabled = (j === vi);
      } catch (e) {}
      scheduleAudioResync(v, eng, false);
      return;
    }
    if (id.indexOf("ea:jw:") === 0 && eng.jw) {
      try { eng.jw.setCurrentAudioTrack(parseInt(id.slice(6), 10)); } catch (e) {}
      scheduleAudioResync(v, eng, false);
      return;
    }
    if (id.indexOf("ea:mp:") === 0 && eng.mp) {
      try {
        var mList = eng.mp.getAvailableAudioTracks() || [];
        var mt = mList[parseInt(id.slice(6), 10)];
        if (mt && typeof eng.mp.setAudioTrack === "function") eng.mp.setAudioTrack(mt);
      } catch (e) {}
      scheduleAudioResync(v, eng, false);
    }
  }

  function applyQualityTrack(v, eng, id) {
    if (id === "auto") {
      try { if (eng.hls) { eng.hls.currentLevel = -1; eng.hls.nextLevel = -1; } } catch (e) {}
      try { if (eng.shaka) eng.shaka.configure({ abr: { enabled: true } }); } catch (e) {}
      try {
        if (eng.dash && typeof eng.dash.updateSettings === "function") {
          eng.dash.updateSettings({ streaming: { abr: { autoSwitchBitrate: { video: true } } } });
        }
      } catch (e) {}
      try {
        if (eng.vjs && typeof eng.vjs.qualityLevels === "function") {
          var ql = eng.vjs.qualityLevels();
          for (var i = 0; i < ql.length; i++) ql[i].enabled = true;
        }
      } catch (e) {}
      try { if (eng.jw && typeof eng.jw.setCurrentQuality === "function") eng.jw.setCurrentQuality(0); } catch (e) {}
      try {
        if (eng.mp) {
          eng.mp.__mfManualQ = false;
          if (typeof eng.mp.setPlaybackQualityRange === "function") eng.mp.setPlaybackQualityRange("tiny", "highres");
        }
      } catch (e) {}
      return;
    }
    if (id.indexOf("eq:hls:") === 0 && eng.hls) {
      try { eng.hls.currentLevel = parseInt(id.slice(7), 10); } catch (e) {}
      return;
    }
    if (id.indexOf("eq:shaka:") === 0 && eng.shaka) {
      try {
        var tid = parseInt(id.slice(9), 10);
        var vars = eng.shaka.getVariantTracks() || [];
        for (var si = 0; si < vars.length; si++) {
          if (Number(vars[si].id) === tid) {
            eng.shaka.configure({ abr: { enabled: false } });
            eng.shaka.selectVariantTrack(vars[si], true);
            break;
          }
        }
      } catch (e) {}
      return;
    }
    if (id.indexOf("eq:dash:") === 0 && eng.dash) {
      try {
        var qIdx = parseInt(id.slice(8), 10);
        if (typeof eng.dash.updateSettings === "function") {
          eng.dash.updateSettings({ streaming: { abr: { autoSwitchBitrate: { video: false } } } });
        }
        if (typeof eng.dash.setQualityFor === "function") eng.dash.setQualityFor("video", qIdx);
      } catch (e) {}
      return;
    }
    if (id.indexOf("eq:vjs:") === 0 && eng.vjs) {
      try {
        var vql = eng.vjs.qualityLevels();
        var vi = parseInt(id.slice(7), 10);
        for (var vj = 0; vj < vql.length; vj++) vql[vj].enabled = (vj === vi);
      } catch (e) {}
      return;
    }
    if (id.indexOf("eq:jw:") === 0 && eng.jw) {
      try { eng.jw.setCurrentQuality(parseInt(id.slice(6), 10)); } catch (e) {}
      return;
    }
    if (id.indexOf("eq:plyr:") === 0 && eng.plyr) {
      try { eng.plyr.quality = parseInt(id.slice(8), 10); } catch (e) {}
      return;
    }
    if (id.indexOf("eq:mp:") === 0 && eng.mp) {
      try {
        var qName = id.slice(6);
        eng.mp.__mfManualQ = true;
        if (typeof eng.mp.setPlaybackQualityRange === "function") eng.mp.setPlaybackQualityRange(qName, qName);
        else if (typeof eng.mp.setPlaybackQuality === "function") eng.mp.setPlaybackQuality(qName);
      } catch (e) {}
    }
  }

  // ---- Cue Forwarding for Unified Compose Subtitle Renderer ----

  function sendCues(cues) {
    var sig = JSON.stringify(cues);
    if (sig === lastCueSig) return;
    lastCueSig = sig;
    emit("cues", { c: sig });
  }

  function extractActiveCues(track) {
    var out = [];
    if (!track) return out;
    try {
      var ac = track.activeCues;
      if (!ac || !ac.length) return out;
      for (var i = 0; i < ac.length; i++) {
        var cue = ac[i];
        var txt = "";
        if (typeof cue.text === "string") txt = cue.text;
        else if (typeof cue.getCueAsHTML === "function") {
          var frag = cue.getCueAsHTML();
          txt = frag && frag.textContent ? frag.textContent : "";
        }
        txt = String(txt || "").trim();
        if (!txt) continue;
        var isTopCue = typeof cue.line === "number" && cue.line >= 0 && cue.line <= 3;
        out.push({ t: txt, top: isTopCue });
      }
    } catch (e) {}
    return out;
  }

  function onCueChange() {
    if (!activeCueTrack) {
      sendCues([]);
      return;
    }
    var cues = extractActiveCues(activeCueTrack);
    sendCues(cues);
  }

  function bindCueTrack(track) {
    if (activeCueTrack === track) {
      onCueChange();
      return;
    }
    unbindCueTrack();
    if (!track) {
      sendCues([]);
      return;
    }
    activeCueTrack = track;
    try { track.addEventListener("cuechange", onCueChange); } catch (e) {}
    onCueChange();
  }

  function unbindCueTrack() {
    if (activeCueTrack) {
      try { activeCueTrack.removeEventListener("cuechange", onCueChange); } catch (e) {}
      activeCueTrack = null;
    }
  }

  function applySubtitleTrack(v, eng, id) {
    if (id === "off" || id === "ext") {
      userSubMode = id;
      managedTextTrack = null;
      unbindCueTrack();
      sendCues([]);
      // Disable all native textTracks
      try {
        for (var i = 0; i < v.textTracks.length; i++) {
          var t = v.textTracks[i];
          if (t.kind && t.kind !== "subtitles" && t.kind !== "captions") continue;
          t.mode = "disabled";
        }
      } catch (e) {}
      // Disable engine text tracks so frozen DOM captions clear
      try { if (eng.hls) eng.hls.subtitleTrack = -1; } catch (e) {}
      try { if (eng.shaka) eng.shaka.setTextTrackVisibility(false); } catch (e) {}
      try { if (eng.dash && typeof eng.dash.setTextTrack === "function") eng.dash.setTextTrack(-1); } catch (e) {}
      try { if (eng.jw && typeof eng.jw.setCurrentCaptions === "function") eng.jw.setCurrentCaptions(0); } catch (e) {}
      applyDomCapHidden(true);
      return;
    }
    if (id.indexOf("nt:") === 0) {
      userSubMode = "native";
      var idx = parseInt(id.slice(3), 10);
      var picked = null;
      try {
        for (var j = 0; j < v.textTracks.length; j++) {
          var tk = v.textTracks[j];
          if (tk.kind && tk.kind !== "subtitles" && tk.kind !== "captions") continue;
          if (j === idx) {
            picked = tk;
            // Use "hidden" so cues load & fire cuechange for our unified Compose renderer without double subtitles!
            tk.mode = "hidden";
          } else {
            tk.mode = "disabled";
          }
        }
      } catch (e) {}
      managedTextTrack = picked;
      applyDomCapHidden(true);
      bindCueTrack(picked);
      return;
    }
    // Engine-managed subtitle tracks
    userSubMode = "engine";
    managedTextTrack = null;
    unbindCueTrack();
    sendCues([]);
    applyDomCapHidden(false);
    if (id.indexOf("et:hls:") === 0 && eng.hls) {
      try { eng.hls.subtitleTrack = parseInt(id.slice(7), 10); } catch (e) {}
    } else if (id.indexOf("et:shaka:") === 0 && eng.shaka) {
      try {
        var sid = parseInt(id.slice(9), 10);
        var tracks = eng.shaka.getTextTracks() || [];
        for (var si = 0; si < tracks.length; si++) {
          if (Number(tracks[si].id) === sid) {
            eng.shaka.selectTextTrack(tracks[si]);
            eng.shaka.setTextTrackVisibility(true);
            break;
          }
        }
      } catch (e) {}
    } else if (id.indexOf("et:dash:") === 0 && eng.dash) {
      try { eng.dash.setTextTrack(parseInt(id.slice(8), 10)); } catch (e) {}
    } else if (id.indexOf("et:jw:") === 0 && eng.jw) {
      try { eng.jw.setCurrentCaptions(parseInt(id.slice(6), 10)); } catch (e) {}
    }
    // After engine enables track, check if it populated a native textTrack we can forward cleanly
    setTimeout(function () {
      if (act !== v) return;
      adoptShowingNativeTrack(v, true);
      push();
    }, 350);
  }

  function adoptShowingNativeTrack(v, requireCues) {
    if (!v || !v.textTracks) return false;
    if (userSubMode === "off" || userSubMode === "ext") return false;
    try {
      for (var i = 0; i < v.textTracks.length; i++) {
        var t = v.textTracks[i];
        if (t.kind && t.kind !== "subtitles" && t.kind !== "captions") continue;
        if (t.mode === "showing" || (requireCues && t.mode === "hidden")) {
          if (requireCues && (!t.cues || t.cues.length === 0)) continue;
          t.mode = "hidden";
          managedTextTrack = t;
          applyDomCapHidden(true);
          bindCueTrack(t);
          return true;
        }
      }
    } catch (e) {}
    return false;
  }

  function onTracksChange() {
    if (act && !managedTextTrack && (userSubMode === "auto" || userSubMode === "engine")) {
      adoptShowingNativeTrack(act, userSubMode === "engine");
    }
    push();
  }

  function bindTracks(v) {
    unbindTracks();
    userSubMode = "auto";
    try {
      if (v && v.textTracks && v.textTracks.addEventListener) {
        v.textTracks.addEventListener("addtrack", onTracksChange);
        v.textTracks.addEventListener("removetrack", onTracksChange);
        v.textTracks.addEventListener("change", onTracksChange);
        ttBound = v.textTracks;
      }
    } catch (e) {}
    try {
      if (v && v.audioTracks && v.audioTracks.addEventListener) {
        v.audioTracks.addEventListener("addtrack", onTracksChange);
        v.audioTracks.addEventListener("removetrack", onTracksChange);
        v.audioTracks.addEventListener("change", onTracksChange);
        atBound = v.audioTracks;
      }
    } catch (e) {}
    // If a native textTrack is already showing on attach, forward its cues to our unified renderer
    adoptShowingNativeTrack(v, false);
  }

  function unbindTracks() {
    if (ttBound) {
      try {
        ttBound.removeEventListener("addtrack", onTracksChange);
        ttBound.removeEventListener("removetrack", onTracksChange);
        ttBound.removeEventListener("change", onTracksChange);
      } catch (e) {}
      ttBound = null;
    }
    if (atBound) {
      try {
        atBound.removeEventListener("addtrack", onTracksChange);
        atBound.removeEventListener("removetrack", onTracksChange);
        atBound.removeEventListener("change", onTracksChange);
      } catch (e) {}
      atBound = null;
    }
    unbindCueTrack();
    managedTextTrack = null;
    sendCues([]);
  }

  function fsEl() {
    var el = document.fullscreenElement || document.mozFullScreenElement || null;
    while (el) {
      var sr = shadowOf(el);
      if (!sr || !sr.fullscreenElement) break;
      el = sr.fullscreenElement;
    }
    return el;
  }

  function visible(v) {
    var r = v.getBoundingClientRect();
    var w = Math.min(r.right, window.innerWidth) - Math.max(r.left, 0);
    var h = Math.min(r.bottom, window.innerHeight) - Math.max(r.top, 0);
    if (w <= 0 || h <= 0) return 0;
    if (w < Math.min(r.width * 0.35, 112) || h < Math.min(r.height * 0.35, 64)) return 0;
    return w * h;
  }

  function isDecorativeLoop(v, r) {
    if (!(v.muted && v.loop)) return false;
    // Allow large foreground muted+loop feed videos (e.g., Reels/Shorts/social feeds) while skipping decorative loops.
    if (r.width >= 240 && r.height >= 180 && !v.paused && (!isFinite(v.duration) || v.duration >= 5)) {
      return false;
    }
    return true;
  }

  function pick() {
    if (!enabled) return null;
    var list = collectVideos(document), best = null, ba = 0;
    for (var i = 0; i < list.length; i++) {
      var v = list[i];
      if (v.readyState < 1) continue;
      if (v.paused && !(v.currentTime > 0)) continue;
      var r = v.getBoundingClientRect();
      if (r.width < 160 || r.height < 90) continue;
      if (isDecorativeLoop(v, r)) continue;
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
    var list = collectIframes(document);
    for (var i = 0; i < list.length; i++) {
      if (list[i].contentWindow === win) return list[i].getBoundingClientRect();
    }
    return null;
  }

  function pingFrames() {
    var list = collectIframes(document);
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

  function hasActiveChild() {
    for (var k in activeChildFrames) {
      if (activeChildFrames[k]) return true;
    }
    return false;
  }

  function report() {
    if (!enabled) return;
    trackSpaNav();
    reportNav();
    var mine = own();
    var combined = [];
    if (mine) combined.push(mine);
    for (var k in frames) {
      var f = frames[k], fr = frameRect(f.w);
      if (!fr) { delete frames[k]; delete activeChildFrames[k]; continue; }
      var items = f.list || [];
      for (var j = 0; j < items.length; j++) {
        var it = items[j], c = it.r;
        combined.push({ id: it.id, r: [fr.left + c[0], fr.top + c[1], fr.left + c[2], fr.top + c[3]] });
      }
    }
    if (!isTop) {
      var s = JSON.stringify(combined);
      if (s !== lastCand) {
        lastCand = s;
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
    if (json !== lastCand) {
      lastCand = json;
      emit("candidates", { list: json });
    }
  }

  var pending = 0;
  function schedule() {
    if (!enabled || pending) return;
    pending = setTimeout(function () { pending = 0; report(); }, 150);
  }

  function owner() {
    var f = fsEl();
    if (!f) return null;
    if (f.tagName === "VIDEO") return f;
    var fr = f.getBoundingClientRect();
    var containerArea = Math.max(1, (fr.width > 0 ? fr.width : window.innerWidth) * (fr.height > 0 ? fr.height : window.innerHeight));
    var minArea = containerArea * 0.25;
    var whole = f === document.documentElement || f === document.body;
    var list = collectVideos(f), best = null, bs = -1;
    for (var i = 0; i < list.length; i++) {
      var v = list[i], r = v.getBoundingClientRect(), s = r.width * r.height;
      var vis = visible(v);
      // Guard non-video fullscreens (lightboxes, games, maps) from being hijacked by tiny decorative/paused videos.
      if (isDecorativeLoop(v, r) && vis < minArea) continue;
      if (whole && ((v.paused && !(v.currentTime > 0)) || vis < minArea)) continue;
      if (!whole && vis < containerArea * 0.12 && v.paused && !(v.currentTime > 0)) continue;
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
      var r = v.getBoundingClientRect();
      if (v !== act && !v.paused && !v.ended && v.readyState > 1 && !isDecorativeLoop(v, r)) {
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
      var r = v.getBoundingClientRect();
      if (v.readyState < 1 || isDecorativeLoop(v, r)) continue;
      if (r.width < 120 && r.height < 68 && !v.currentSrc && !v.src) continue;
      out.push(v);
    }
    return out;
  }

  function trackSpaNav() {
    if (!isTop) return;
    var cur = location.href;
    if (cur !== lastTopUrl) {
      if (ytHost.test(location.hostname) && lastTopUrl.indexOf("/watch") >= 0 && cur.indexOf("/watch") >= 0) {
        if (ytStack.length === 0 || ytStack[ytStack.length - 1] !== lastTopUrl) ytStack.push(lastTopUrl);
        if (ytStack.length > 20) ytStack.shift();
      } else if (lastTopUrl && /^https?:/i.test(lastTopUrl)) {
        if (watchStack.length === 0 || watchStack[watchStack.length - 1] !== lastTopUrl) watchStack.push(lastTopUrl);
        if (watchStack.length > 20) watchStack.shift();
      }
      lastTopUrl = cur;
    }
    var spaKey = location.origin + location.pathname + location.search;
    if (spaKey !== lastSpaKey) {
      lastSpaKey = spaKey;
      lastNavSent = "";
      emit("spaNav", { u: cur });
    }
  }

  function isEnabledEl(el) {
    if (!el || el.disabled) return false;
    if (el.getAttribute && el.getAttribute("aria-disabled") === "true") return false;
    var cls = String(el.className || "");
    if (/\b(disabled|inactive|ytp-button-disabled)\b/i.test(cls)) return false;
    return true;
  }

  function cleanNavLabel(raw) {
    var s = String(raw || "").replace(/[\r\n\t]+/g, " ").replace(/\s+/g, " ").trim();
    if (s.length > 36) s = s.slice(0, 35) + "…";
    return s;
  }

  function normalizedUrlKey(href) {
    try {
      var u = new URL(href, location.href);
      return u.origin + u.pathname.replace(/\/+$/, "") + u.search;
    } catch (e) { return ""; }
  }

  function extractItemNumber(text, href) {
    var src = String(text || "");
    var m = src.match(/(?:s\d+\s*[xe]\s*|episode\s*|ep\.?\s*|part\s*|chapter\s*|lesson\s*|#)(\d{1,4})/i) ||
      src.match(/\b(\d{1,3})\s*x\s*(\d{1,4})\b/i);
    if (m) return parseInt(m[m.length - 1], 10);
    var pure = src.trim().match(/^(\d{1,4})(?:\s*[-.:].*)?$/);
    if (pure) return parseInt(pure[1], 10);
    if (href) {
      var hm = String(href).match(/(?:s\d+[xe]|episode[-_]?|ep[-_=]?|part[-_]?|\/)(\d{1,4})(?:[/?#&]|$)/i);
      if (hm) return parseInt(hm[1], 10);
    }
    return NaN;
  }

  function shortItemLabel(el, href, fallbackNum) {
    var raw = cleanNavLabel(
      el.getAttribute("data-title") ||
      el.getAttribute("title") ||
      el.getAttribute("aria-label") ||
      el.textContent || ""
    );
    if (raw) return raw;
    if (isFinite(fallbackNum)) return String(fallbackNum);
    try {
      var seg = new URL(href, location.href).pathname.replace(/\/+$/, "").split("/").pop() || "";
      return cleanNavLabel(decodeURIComponent(seg).replace(/[-_]+/g, " "));
    } catch (e) { return ""; }
  }

  var NAV_BAD_CONTAINER_RE = /\b(carousel|slick|swiper|slider|gallery|page|pager|pagination|breadcrumb|navbar|topbar|footer|comment|social|share|tag-cloud|related-posts?)\b/i;
  var NAV_GOOD_CONTAINER_RE = /\b(episode|episodes|ep[-_]?list|playlist|chapters?|lessons?|lectures?|series|season|videos?|tracks?|queue|up[-_]?next|watch[-_]?list)\b/i;
  var NAV_ACTIVE_RE = /\b(active|current|selected|playing|is-active|now-playing|ep-active|current-episode|active-ep|on)\b/i;

  function insideExcludedContainer(el) {
    var p = el;
    for (var d = 0; d < 6 && p && p !== document.body; d++, p = p.parentElement) {
      var tag = p.tagName;
      if (tag === "HEADER" || tag === "FOOTER") return true;
      var clsId = (String(p.className || "") + " " + String(p.id || "")).trim();
      if (NAV_BAD_CONTAINER_RE.test(clsId) && !NAV_GOOD_CONTAINER_RE.test(clsId)) return true;
    }
    return false;
  }

  function findUrlPatternPlaylist() {
    var curKey = normalizedUrlKey(location.href);
    var curUrl;
    try { curUrl = new URL(location.href); } catch (e) { return null; }
    var pathSearch = curUrl.pathname.replace(/\/+$/, "") + curUrl.search;
    // Candidate episode/sequence number tokens in pathname/query (e.g. 1x2, s01e02, episode-2, ep=2, -2)
    var tokenRegexes = [
      /([sx])(\d{1,4})(?!\d)/gi,
      /(episode[-_/=]?|ep[-_/=]?|part[-_/=]?|chapter[-_/=]?|lesson[-_/=]?|e)(\d{1,4})(?!\d)/gi,
      /([-_/=])(\d{1,4})(?=$|[/?#&])/g
    ];
    var candidates = [];
    for (var r = 0; r < tokenRegexes.length; r++) {
      var rx = tokenRegexes[r];
      rx.lastIndex = 0;
      var m;
      while ((m = rx.exec(pathSearch)) !== null) {
        var numStr = m[2];
        var numVal = parseInt(numStr, 10);
        if (!isFinite(numVal) || numVal < 0 || numVal > 5000) continue;
        // Skip 4-digit years like 2024/2025/2026 unless preceded by ep/episode
        if (numVal >= 1900 && numVal <= 2100 && r === 2) continue;
        var numStart = m.index + m[1].length;
        var numEnd = numStart + numStr.length;
        candidates.push({
          prefix: pathSearch.slice(0, numStart),
          suffix: pathSearch.slice(numEnd),
          curNum: numVal
        });
      }
    }
    if (!candidates.length) return null;

    var links = document.querySelectorAll("a[href]");
    var bestList = null;
    for (var c = 0; c < candidates.length; c++) {
      var cand = candidates[c];
      var byNum = {};
      var count = 0;
      for (var i = 0; i < links.length; i++) {
        var a = links[i];
        if (!isEnabledEl(a) || insideExcludedContainer(a)) continue;
        var u;
        try { u = new URL(a.href, location.href); } catch (e) { continue; }
        if (u.origin !== curUrl.origin) continue;
        var ps = u.pathname.replace(/\/+$/, "") + u.search;
        if (ps.length <= cand.prefix.length + cand.suffix.length) continue;
        if (ps.indexOf(cand.prefix) !== 0) continue;
        if (cand.suffix && ps.slice(ps.length - cand.suffix.length) !== cand.suffix) continue;
        var mid = ps.slice(cand.prefix.length, ps.length - cand.suffix.length);
        if (!/^\d{1,4}$/.test(mid)) continue;
        var n = parseInt(mid, 10);
        if (!byNum[n]) {
          byNum[n] = { el: a, href: u.href, num: n, label: shortItemLabel(a, u.href, n), cur: normalizedUrlKey(u.href) === curKey };
          count++;
        }
      }
      // Ensure current page itself is represented even if current episode isn't an <a> link
      if (count >= 1 && !byNum[cand.curNum]) {
        byNum[cand.curNum] = { el: null, href: location.href, num: cand.curNum, label: String(cand.curNum), cur: true };
        count++;
      }
      if (count >= 2 && (byNum[cand.curNum - 1] || byNum[cand.curNum + 1])) {
        var arr = Object.keys(byNum).map(function (k) { return byNum[k]; }).sort(function (x, y) { return x.num - y.num; });
        if (!bestList || arr.length > bestList.length) bestList = arr;
      }
    }
    return bestList;
  }

  function findContainerPlaylist() {
    var curKey = normalizedUrlKey(location.href);
    var activeEls = [];
    var allLinks = document.querySelectorAll("a[href], button, [role='button'], li[data-episode], li[data-ep]");
    for (var i = 0; i < allLinks.length; i++) {
      var el = allLinks[i];
      if (!isEnabledEl(el) || insideExcludedContainer(el)) continue;
      var href = el.tagName === "A" ? el.getAttribute("href") : "";
      if (el.tagName === "A" && (!href || /^\s*(javascript|data|vbscript):/i.test(href) || href === "#")) continue;
      var isUrlMatch = el.tagName === "A" && normalizedUrlKey(el.href) === curKey;
      var isAriaCur = el.getAttribute("aria-current") === "page" || el.getAttribute("aria-current") === "true" ||
        el.getAttribute("aria-selected") === "true" || el.hasAttribute("selected");
      var cls = String(el.className || "") + " " + String((el.parentElement && el.parentElement.className) || "");
      var isClsAct = NAV_ACTIVE_RE.test(cls);
      if (isUrlMatch || isAriaCur || isClsAct) activeEls.push({ el: el, score: (isUrlMatch ? 4 : 0) + (isAriaCur ? 3 : 0) + (isClsAct ? 1 : 0) });
    }
    activeEls.sort(function (a, b) { return b.score - a.score; });

    for (var a = 0; a < Math.min(activeEls.length, 16); a++) {
      var itemEl = activeEls[a].el;
      var container = itemEl.parentElement;
      for (var depth = 0; depth < 3 && container && container !== document.body; depth++, container = container.parentElement) {
        if (insideExcludedContainer(container)) break;
        var tag = itemEl.tagName;
        var siblings = container.querySelectorAll(tag === "A" ? "a[href]" : "button, [role='button'], a[href]");
        if (siblings.length < 2 || siblings.length > 250) continue;
        var cClsId = (String(container.className || "") + " " + String(container.id || "")).trim();
        var goodContainer = NAV_GOOD_CONTAINER_RE.test(cClsId);
        var items = [];
        var numberedCount = 0;
        var seenHref = {};
        var curIdx = -1;
        for (var s = 0; s < siblings.length; s++) {
          var sib = siblings[s];
          if (!isEnabledEl(sib)) continue;
          var sh = sib.tagName === "A" ? sib.getAttribute("href") : "";
          if (sib.tagName === "A" && (!sh || /^\s*(javascript|data|vbscript):/i.test(sh) || sh === "#")) continue;
          var sKey = sib.tagName === "A" ? normalizedUrlKey(sib.href) : ("btn:" + s);
          if (seenHref[sKey]) continue;
          seenHref[sKey] = true;
          var label = shortItemLabel(sib, sib.href || "", NaN);
          var num = extractItemNumber(label, sib.href || "");
          if (isFinite(num)) numberedCount++;
          var isCur = sib === itemEl || (sib.tagName === "A" && sKey === curKey);
          if (isCur) curIdx = items.length;
          items.push({ el: sib, href: sib.href || "", num: num, label: label || String(items.length + 1), cur: isCur });
        }
        if (items.length < 2 || curIdx < 0) continue;
        if (!goodContainer && numberedCount < items.length * 0.5) continue;
        // Detect descending order (e.g. Ep 12, Ep 11, ... Ep 1) and normalize to ascending order.
        if (items.length >= 2 && isFinite(items[0].num) && isFinite(items[items.length - 1].num) && items[0].num > items[items.length - 1].num) {
          items.reverse();
        }
        return items;
      }
    }
    return null;
  }

  function findEnginePlaylist(v, eng) {
    // 1. JW Player playlist
    try {
      if (eng.jw && typeof eng.jw.getPlaylist === "function" && typeof eng.jw.getPlaylistIndex === "function") {
        var pl = eng.jw.getPlaylist() || [];
        var idx = Number(eng.jw.getPlaylistIndex());
        if (pl.length > 1 && idx >= 0) {
          return pl.map(function (it, i) {
            return {
              label: cleanNavLabel((it && (it.title || it.description)) || ("Video " + (i + 1))),
              cur: i === idx,
              run: (function (targetIdx) { return function () { eng.jw.playlistItem(targetIdx); }; })(i)
            };
          });
        }
      }
    } catch (e) {}
    // 2. Video.js playlist plugin
    try {
      if (eng.vjs && typeof eng.vjs.playlist === "function") {
        var vpl = eng.vjs.playlist() || [];
        var vidx = typeof eng.vjs.playlist.currentItem === "function" ? Number(eng.vjs.playlist.currentItem()) : -1;
        if (vpl.length > 1 && vidx >= 0) {
          return vpl.map(function (it, i) {
            return {
              label: cleanNavLabel((it && (it.name || it.title)) || ("Video " + (i + 1))),
              cur: i === vidx,
              run: (function (targetIdx) { return function () { eng.vjs.playlist.currentItem(targetIdx); }; })(i)
            };
          });
        }
      }
    } catch (e) {}
    return null;
  }

  function currentYtId(href) {
    try { return new URL(href, location.href).searchParams.get("v") || ""; } catch (e) { return ""; }
  }

  function findYtPlaylist() {
    if (!ytHost.test(location.hostname)) return null;
    var plItems = document.querySelectorAll("ytm-playlist-panel-video-renderer, ytd-playlist-panel-video-renderer");
    if (plItems.length < 2) return null;
    var out = [];
    for (var p = 0; p < plItems.length; p++) {
      var item = plItems[p];
      var link = item.querySelector("a[href*='/watch?v=']");
      if (!link || !link.href) continue;
      var isCur = item.hasAttribute("selected") || item.getAttribute("aria-selected") === "true" ||
        currentYtId(link.href) === currentYtId(location.href);
      var titleEl = item.querySelector("#video-title, h4, .compact-media-item-headline");
      var label = cleanNavLabel((titleEl && titleEl.textContent) || link.getAttribute("title") || ("Video " + (p + 1)));
      out.push({ el: link, href: link.href, label: label, cur: isCur });
    }
    return out.length >= 2 && out.some(function (x) { return x.cur; }) ? out : null;
  }

  function findYtNav(dir) {
    if (!ytHost.test(location.hostname)) return null;
    var wantNext = dir > 0;
    var mp = document.getElementById("movie_player");
    if (mp) {
      try {
        var btn = mp.querySelector(wantNext ? ".ytp-next-button" : ".ytp-prev-button");
        if (btn && isEnabledEl(btn) && btn.style.display !== "none") {
          var tip = cleanNavLabel(btn.getAttribute("data-tooltip-text") || btn.getAttribute("title") || "");
          return { label: tip, run: function () { btn.click(); } };
        }
      } catch (e) {}
      try {
        var rmp = unwrap(mp);
        if (rmp && typeof rmp.getPlaylist === "function" && typeof rmp.getPlaylistIndex === "function") {
          var pl = rmp.getPlaylist(), idx = rmp.getPlaylistIndex();
          if (Array.isArray(pl) && pl.length > 1) {
            if (wantNext && idx >= 0 && idx < pl.length - 1 && typeof rmp.nextVideo === "function") {
              return { label: "", run: function () { rmp.nextVideo(); } };
            }
            if (!wantNext && idx > 0 && typeof rmp.previousVideo === "function") {
              return { label: "", run: function () { rmp.previousVideo(); } };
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
      if (ctrl && isEnabledEl(ctrl)) return { label: "", run: (function (t) { return function () { t.click(); }; })(ctrl) };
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
          var wLabel = cleanNavLabel(wl.getAttribute("title") || wl.textContent || "");
          return { label: wLabel, run: (function (el) { return function () { el.click(); }; })(wl) };
        }
      }
    }
    if (!wantNext && ytStack.length > 0) {
      return { label: "", run: function () { ytStack.pop(); history.back(); } };
    }
    return null;
  }

  function findButtonNav(dir) {
    var wantNext = dir > 0;
    var rel = wantNext ? "next" : "prev";
    var aRel = document.querySelector("a[rel~='" + rel + "' i]");
    if (aRel && aRel.href && isEnabledEl(aRel) && !insideExcludedContainer(aRel)) {
      return { label: cleanNavLabel(aRel.getAttribute("title") || aRel.textContent || ""), run: function () { aRel.click(); } };
    }
    var linkRel = document.querySelector("link[rel~='" + rel + "' i][href]");
    if (linkRel && linkRel.href) return { label: "", run: function () { location.href = linkRel.href; } };
    var libSel = wantNext
      ? ".ytp-next-button, .jw-icon-next, .vjs-next-control, [data-plyr='next'], [data-action='next'], [data-next], [data-episode-next]"
      : ".ytp-prev-button, .jw-icon-prev, .vjs-previous-control, [data-plyr='prev'], [data-action='prev'], [data-action='previous'], [data-prev], [data-episode-prev]";
    var libBtn = document.querySelector(libSel);
    if (libBtn && isEnabledEl(libBtn) && !insideExcludedContainer(libBtn)) {
      return { label: cleanNavLabel(libBtn.getAttribute("title") || libBtn.textContent || ""), run: function () { libBtn.click(); } };
    }
    var labelRx = wantNext
      ? /^(?:next(?:\s*(?:episode|ep\.?|video|track|part|chapter|lesson|lecture))?|ep\.?\s*next|(?:up|play|watch)\s+next)$/i
      : /^(?:prev(?:ious)?(?:\s*(?:episode|ep\.?|video|track|part|chapter|lesson|lecture))?|ep\.?\s*prev(?:ious)?)$/i;
    var attrRx = wantNext
      ? /\b(next[-_]?(ep(isode)?|video|track|part|chapter|lesson|btn|button)|ep[-_]?next|nxt[-_]?ep)\b/i
      : /\b(prev(ious)?[-_]?(ep(isode)?|video|track|part|chapter|lesson|btn|button)|ep[-_]?prev(ious)?)\b/i;
    var nodes = document.querySelectorAll("a[href], button, [role='button']");
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (!isEnabledEl(el) || insideExcludedContainer(el)) continue;
      var href = el.getAttribute("href");
      if (el.tagName === "A" && (!href || /^\s*(javascript|data|vbscript):/i.test(href) || href === "#")) continue;
      var clsId = (String(el.className || "") + " " + String(el.id || "")).trim();
      if (NAV_BAD_CONTAINER_RE.test(clsId)) continue;
      var aria = (el.getAttribute("aria-label") || el.getAttribute("title") || el.getAttribute("data-tooltip") || "").trim();
      var txt = (el.textContent || "").trim();
      var strippedAria = aria.replace(/^[\s←→‹›«»<>•·|]+|[\s←→‹›«»<>•·|]+$/g, "");
      var strippedTxt = txt.replace(/^[\s←→‹›«»<>•·|]+|[\s←→‹›«»<>•·|]+$/g, "");
      if ((strippedAria && labelRx.test(strippedAria)) || (strippedTxt.length <= 28 && labelRx.test(strippedTxt)) || attrRx.test(clsId)) {
        return { label: cleanNavLabel(strippedTxt || strippedAria), run: (function (target) { return function () { target.click(); }; })(el) };
      }
    }
    return null;
  }

  function resolvePlaylist() {
    var engPl = act ? findEnginePlaylist(act, findEngine(act)) : null;
    if (engPl && engPl.length >= 2) return engPl;
    var ytPl = findYtPlaylist();
    if (ytPl && ytPl.length >= 2) return ytPl;
    var urlPl = findUrlPatternPlaylist();
    if (urlPl && urlPl.length >= 2) return urlPl;
    var domPl = findContainerPlaylist();
    if (domPl && domPl.length >= 2) return domPl;
    return [];
  }

  function runPlaylistEntry(entry) {
    if (!entry) return false;
    if (typeof entry.run === "function") { entry.run(); return true; }
    if (entry.el && typeof entry.el.click === "function") { entry.el.click(); return true; }
    if (entry.href) { location.href = entry.href; return true; }
    return false;
  }

  function findNavAction(dir) {
    var wantNext = dir > 0;
    var pl = resolvePlaylist();
    if (pl.length >= 2) {
      var curIdx = -1;
      for (var i = 0; i < pl.length; i++) if (pl[i].cur) { curIdx = i; break; }
      var target = curIdx >= 0 ? pl[curIdx + (wantNext ? 1 : -1)] : null;
      if (target) {
        return { label: target.label || "", run: function () { runPlaylistEntry(target); } };
      }
    }
    var yt = findYtNav(dir);
    if (yt) return yt;
    var btn = findButtonNav(dir);
    if (btn) return btn;
    if (!wantNext && watchStack.length > 0) {
      return {
        label: "",
        run: function () {
          var prevUrl = watchStack.pop();
          if (prevUrl) location.href = prevUrl;
        }
      };
    }
    return null;
  }

  function buildPlaylistPayload(pl) {
    if (!pl || pl.length < 2) {
      cachedPlaylist = [];
      return [];
    }
    var curIdx = -1;
    for (var i = 0; i < pl.length; i++) if (pl[i].cur) { curIdx = i; break; }
    var maxItems = 60;
    var start = 0;
    var end = pl.length;
    if (pl.length > maxItems) {
      var center = curIdx >= 0 ? curIdx : 0;
      start = Math.max(0, center - Math.floor(maxItems / 2));
      end = Math.min(pl.length, start + maxItems);
      if (end - start < maxItems) start = Math.max(0, end - maxItems);
    }
    cachedPlaylist = pl.slice(start, end);
    var out = [];
    for (var j = 0; j < cachedPlaylist.length; j++) {
      out.push({ i: j, l: cachedPlaylist[j].label || String(start + j + 1), cur: !!cachedPlaylist[j].cur });
    }
    return out;
  }

  function reportNav() {
    if (!isTop) return;
    trackSpaNav();
    if (!act && !fsEl() && !hasActiveChild()) return;
    var pl = resolvePlaylist();
    var items = buildPlaylistPayload(pl);
    var prevAct = findNavAction(-1);
    var nextAct = findNavAction(1);
    var payload = {
      p: !!prevAct,
      pl: prevAct ? (prevAct.label || "") : "",
      n: !!nextAct,
      nl: nextAct ? (nextAct.label || "") : "",
      items: items
    };
    var s = JSON.stringify(payload);
    if (s !== lastNavSent) {
      lastNavSent = s;
      emit("nav", { d: s });
    }
  }

  function triggerNav(dir) {
    trackSpaNav();
    var actObj = findNavAction(dir);
    if (!actObj || typeof actObj.run !== "function") return false;
    want = "play";
    try { actObj.run(); } catch (e) { return false; }
    setTimeout(function () { lastNavSent = ""; reportNav(); }, 450);
    return true;
  }

  function triggerNavItem(idx) {
    var entry = cachedPlaylist[Number(idx)];
    if (!entry) return false;
    want = "play";
    try { runPlaylistEntry(entry); } catch (e) { return false; }
    setTimeout(function () { lastNavSent = ""; reportNav(); }, 450);
    return true;
  }

  function push() {
    if (retarget()) return;
    var v = act;
    if (!v) return;
    fitPin();
    markCaptions();
    reportNav();
    var d = v.duration, b = 0;
    try { if (v.buffered.length) b = v.buffered.end(v.buffered.length - 1); } catch (e) {}
    var vids = switchableVideos();
    var vi = vids.indexOf(v);
    var eng = findEngine(v);
    var tt = readSubtitleTracks(v, eng);
    var at = readAudioTracks(v, eng);
    var qInfo = readQualityTracks(v, eng);
    if (activeCueTrack) onCueChange();
    var src = "";
    try {
      var rawSrc = v.currentSrc || v.src || "";
      if (rawSrc && /^https?:/i.test(rawSrc)) src = rawSrc;
    } catch (e) {}
    var buf = !v.paused && !v.ended && (isWaiting || (v.readyState < 3 && (v.networkState === 2 || v.seeking)));
    emit("state", {
      s: JSON.stringify({
        tt: tt,
        at: at,
        qt: qInfo.list,
        qAuto: qInfo.auto,
        qCurH: qInfo.curH,
        hasDomCap: capNodes.length > 0,
        src: src,
        p: resyncingAudio ? false : !!(v.paused || v.ended),
        buf: buf,
        ed: !!v.ended,
        m: !!v.muted,
        t: v.currentTime || 0,
        d: isFinite(d) ? d : -1,
        b: b,
        r: v.playbackRate || 1,
        w: v.videoWidth || 0,
        h: v.videoHeight || 0,
        f: fit,
        vc: vids.length,
        vi: vi
      })
    });
  }

  function notifyParentActive(on) {
    if (isTop) return;
    try { window.top.postMessage({ __modafoxVtAct: rid, on: !!on }, "*"); } catch (e) {}
  }

  function attach(target) {
    var v = target || owner();
    if (!v || v === act) return;
    detach(true);
    ensureCss(v);
    act = v;
    lastAct = v;
    saved = { controls: v.controls };
    v.controls = false;
    isWaiting = !v.paused && !v.ended && v.readyState < 3;
    want = v.paused ? "pause" : "play";
    protectUntil = Date.now() + 1500;
    v.setAttribute("data-modafox-vt", fit);
    document.documentElement.setAttribute("data-modafox-vt-solo", "");
    markShadowHosts(v);
    markCaptions();
    bindTracks(v);
    notifyParentActive(true);
    timer = setInterval(push, 500);
    push();
  }

  function detach(silent) {
    if (!act) return;
    var v = act;
    act = null;
    isWaiting = false;
    userSubMode = "auto";
    lastNavSent = "";
    clearInterval(timer);
    clearTimeout(resumeTimer);
    cancelAudioResync();
    unbindTracks();
    clearCaptions();
    clearShadowHosts();
    applyDomCapHidden(false);
    try { v.removeAttribute("data-modafox-vt"); } catch (e) {}
    try { document.documentElement.removeAttribute("data-modafox-vt-solo"); } catch (e) {}
    if (saved) {
      try { v.controls = saved.controls; } catch (e) {}
    }
    notifyParentActive(false);
    if (!silent) emit("detached", { f: rid });
    schedule();
  }

  function onFullscreen() {
    if (fsEl()) {
      if (enabled || entering || act) attach();
      entering = false;
    } else {
      var waitMs = Date.now() < pipGraceUntil ? 1200 : 300;
      setTimeout(function () {
        if (!pinned && !fsEl() && Date.now() >= pipGraceUntil) detach(false);
      }, waitMs);
    }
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

  function pin() {
    var v = act || lastAct;
    if (!v || !v.isConnected) return;
    pinned = true;
    protectUntil = Date.now() + 1500;
    attach(v);
    fitPin();
    document.documentElement.setAttribute("data-modafox-vt-pin", "");
    push();
  }

  function release() {
    pinned = false;
    pipGraceUntil = 0;
    lastAct = null;
    for (var i = 0; i < 4; i++) document.documentElement.style.removeProperty(PIN_VARS[i]);
    document.documentElement.removeAttribute("data-modafox-vt-pin");
    if (!fsEl()) detach(true);
  }

  function pickAnyForegroundVideo() {
    var list = collectVideos(document), best = null, ba = 0;
    for (var i = 0; i < list.length; i++) {
      var v = list[i];
      if (v.readyState < 1) continue;
      var r = v.getBoundingClientRect();
      if (r.width < 160 || r.height < 90) continue;
      if (isDecorativeLoop(v, r)) continue;
      var a = visible(v);
      if (!v.paused) a *= 4;
      if (a > ba) { best = v; ba = a; }
    }
    return best;
  }

  function autoEnter(id) {
    if (!enabled || act || fsEl()) return;
    var v = (cand && id && id === candId) ? cand : pickAnyForegroundVideo();
    if (!v) return;
    cand = v;
    candId = id || (rid + "-" + (++seq));
    try {
      var p = v.play();
      if (p && p.catch) p.catch(function () {});
    } catch (e) {}
    enter(candId);
  }

  function enter(id) {
    if (!enabled || !cand || id !== candId) return;
    var v = cand;
    var target = fsTarget(v);
    entering = true;
    clearTimeout(enterTimer);
    enterTimer = setTimeout(function () { entering = false; }, 3000);
    function req(el) {
      try {
        var p = el.requestFullscreen ? el.requestFullscreen() : el.mozRequestFullScreen();
        return p && p.then ? p : Promise.resolve();
      } catch (e) {
        return Promise.reject(e);
      }
    }
    req(target).catch(function () {
      if (target !== v) req(v).catch(function () {});
    });
  }

  function resume(force) {
    var v = act;
    if (!v || want !== "play" || !v.paused || (v.ended && force !== true)) return;
    try {
      var p = v.play();
      if (p && p.catch) p.catch(function () {});
    } catch (e) {}
  }

  function cmd(c, x) {
    var v = act;
    if (!v) return;
    try {
      if (c === "play") { cancelAudioResync(); want = "play"; resume(true); }
      else if (c === "pause") { cancelAudioResync(); want = "pause"; protectUntil = 0; clearTimeout(resumeTimer); v.pause(); }
      else if (c === "mute") { v.muted = !!x; }
      else if (c === "seek") { v.currentTime = Math.max(0, Number(x) || 0); }
      else if (c === "skip") { v.currentTime = Math.max(0, (v.currentTime || 0) + (Number(x) || 0)); }
      else if (c === "rate") { v.playbackRate = Number(x) || 1; }
      else if (c === "fit") { fit = String(x); v.setAttribute("data-modafox-vt", fit); }
      else if (c === "domCap") { applyDomCapHidden(!!x); }
      else if (c === "navItem") {
        var targetIdx = Number(x);
        if (isTop) triggerNavItem(targetIdx);
        else {
          try { window.top.postMessage({ __modafoxVtNavItem: targetIdx }, "*"); } catch (e) {}
        }
        return;
      } else if (c === "switch") {
        var dir = Number(x) < 0 ? -1 : 1;
        var engPl = findEnginePlaylist(v, findEngine(v));
        if (engPl && engPl.length >= 2) {
          var curEi = -1;
          for (var ei = 0; ei < engPl.length; ei++) if (engPl[ei].cur) { curEi = ei; break; }
          if (curEi >= 0 && curEi + dir >= 0 && curEi + dir < engPl.length) {
            runPlaylistEntry(engPl[curEi + dir]);
            return;
          }
        }
        var vids = switchableVideos();
        var vi = vids.indexOf(v);
        var nextIdx = vi + dir;
        if (vi >= 0 && nextIdx >= 0 && nextIdx < vids.length) {
          var nextV = vids[nextIdx];
          want = "pause";
          clearTimeout(resumeTimer);
          v.pause();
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
      } else if (c === "sub") {
        applySubtitleTrack(v, findEngine(v), String(x || "off"));
      } else if (c === "audio") {
        applyAudioTrack(v, findEngine(v), String(x || "auto"));
      } else if (c === "quality") {
        applyQualityTrack(v, findEngine(v), String(x || "auto"));
      }
    } catch (e) {}
    push();
  }

  ["play", "playing", "pause", "ended", "waiting", "stalled", "loadedmetadata", "loadeddata", "canplay", "canplaythrough", "emptied", "volumechange"].forEach(function (n) {
    document.addEventListener(n, function (e) {
      if (e.target && e.target.tagName === "VIDEO") rememberVideo(e.target);
      if (!enabled) return;
      if (act && e.target === act) {
        if (n === "playing") {
          want = "play";
          isWaiting = false;
          if (resyncingAudio && resyncAwaitingPlay) {
            clearTimeout(audioResyncDoneTimer);
            resyncingAudio = false;
            resyncAwaitingPlay = false;
          }
        } else if (n === "canplay" || n === "canplaythrough") {
          isWaiting = false;
        } else if (n === "waiting" || n === "stalled") {
          isWaiting = !act.paused && !act.ended;
        } else if (n === "play") {
          want = "play";
          isWaiting = !act.ended && act.readyState < 3;
        } else if (n === "ended") {
          cancelAudioResync();
          want = "pause";
          isWaiting = false;
        } else if (n === "pause") {
          isWaiting = false;
          if (resyncingAudio) return;
          // Only protect against browser/site involuntary auto-pause right after fullscreen/PiP transition.
          if (want === "play" && Date.now() < protectUntil && !act.ended) {
            clearTimeout(resumeTimer);
            resumeTimer = setTimeout(resume, 220);
          } else {
            want = "pause";
          }
        }
        push();
      } else {
        if (cand && e.target === cand && (n === "play" || n === "playing" || n === "pause")) {
          emit("poke", { id: candId });
        }
        schedule();
      }
    }, true);
  });

  document.addEventListener("pointerdown", function (e) {
    if (!enabled || act || !cand || !candId) return;
    try {
      var r = cand.getBoundingClientRect();
      if (e.clientX >= r.left - 8 && e.clientX <= r.right + 8 &&
          e.clientY >= r.top - 8 && e.clientY <= r.bottom + 8) {
        emit("poke", { id: candId });
      }
    } catch (err) {}
  }, { capture: true, passive: true });

  ["seeking", "seeked", "ratechange", "durationchange"].forEach(function (n) {
    document.addEventListener(n, function (e) {
      if (!enabled) return;
      if (act && e.target === act) {
        if (n === "seeking") isWaiting = !act.paused && !act.ended;
        else if (n === "seeked") isWaiting = !act.paused && !act.ended && act.readyState < 3;
        push();
      }
      else if (cand && e.target === cand && n === "seeked") emit("poke", { id: candId });
    }, true);
  });

  document.addEventListener("fullscreenchange", onFullscreen, true);
  window.addEventListener("resize", function () { fitPin(); schedule(); });
  if (window.visualViewport) {
    window.visualViewport.addEventListener("resize", fitPin);
    window.visualViewport.addEventListener("scroll", fitPin);
  }
  window.addEventListener("scroll", function () {
    if (!enabled) return;
    if (!isTop) { schedule(); return; }
    if (!scrolling) { scrolling = true; report(); }
    clearTimeout(scrollTimer);
    scrollTimer = setTimeout(function () { scrolling = false; report(); }, 250);
  }, { capture: true, passive: true });

  window.addEventListener("message", function (e) {
    var m = e.data;
    if (!m || typeof m !== "object") return;
    if (isTop && typeof m.__modafoxVtAct === "string") {
      if (m.on) activeChildFrames[m.__modafoxVtAct] = e.source || true;
      else delete activeChildFrames[m.__modafoxVtAct];
      lastNavSent = "";
      reportNav();
      return;
    }
    if (isTop && (m.__modafoxVtNavReq === -1 || m.__modafoxVtNavReq === 1 || typeof m.__modafoxVtNavItem === "number")) {
      var fromChild = e.source === window;
      if (!fromChild && e.source) {
        var fKeys = Object.keys(frames);
        for (var fi = 0; fi < fKeys.length; fi++) {
          if (frames[fKeys[fi]] && frames[fKeys[fi]].w === e.source) { fromChild = true; break; }
        }
        if (!fromChild) {
          var aKeys = Object.keys(activeChildFrames);
          for (var ai = 0; ai < aKeys.length; ai++) {
            if (activeChildFrames[aKeys[ai]] === e.source) { fromChild = true; break; }
          }
        }
      }
      if ((act || hasActiveChild()) && fromChild) {
        if (typeof m.__modafoxVtNavItem === "number") triggerNavItem(m.__modafoxVtNavItem);
        else triggerNav(m.__modafoxVtNavReq);
      }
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
  window.addEventListener("popstate", function () { trackSpaNav(); refresh(); });
  window.addEventListener("hashchange", function () { trackSpaNav(); refresh(); });
  document.addEventListener("visibilitychange", function () { if (!document.hidden) refresh(); });
  setInterval(report, 1500);

  function refresh() {
    if (!enabled) return;
    lastCand = "";
    pingFrames();
    schedule();
  }

  function setEnabled(v) {
    var next = !!v;
    if (next === enabled) {
      if (enabled) refresh();
      return;
    }
    enabled = next;
    if (!enabled) {
      release();
      cand = null;
      candId = "";
      lastCand = "";
      if (isTop) emit("candidates", { list: "[]" });
    } else {
      if (fsEl()) attach();
      refresh();
    }
  }

  function handle(m) {
    if (!m || !m.cmd) return;
    if (m.cmd === "enable") setEnabled(!!m.on);
    else if (m.cmd === "enter") enter(String(m.id || ""));
    else if (m.cmd === "autoEnter") autoEnter(String(m.id || ""));
    else if (m.cmd === "pin") pin();
    else if (m.cmd === "pipPrepare") { pipGraceUntil = Date.now() + 3500; }
    else if (m.cmd === "release") release();
    else if (m.cmd === "refresh") refresh();
    else cmd(m.cmd, m.a);
  }

  if (typeof CFG !== "undefined" && CFG.vt) setEnabled(true);

  return { handle: handle, setEnabled: setEnabled, refresh: refresh };
})();
