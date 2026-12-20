"use strict";

this.modafoxAddons = class extends ExtensionAPI {
  getAPI(context) {
    return {
      modafoxAddons: {
        async installUnsigned(path) {
          try {
            const { AddonManager } = ChromeUtils.importESModule("resource://gre/modules/AddonManager.sys.mjs");
            const file = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
            file.initWithPath(path);
            if (!file.exists()) return { error: "missing" };
            const zr = Cc["@mozilla.org/libjar/zip-reader;1"].createInstance(Ci.nsIZipReader);
            try {
              zr.open(file);
              if (!zr.hasEntry("manifest.json")) return { error: "invalid_manifest" };
              const stream = zr.getInputStream("manifest.json");
              const sis = Cc["@mozilla.org/scriptableinputstream;1"].createInstance(Ci.nsIScriptableInputStream);
              sis.init(stream);
              let raw = "";
              while (raw.length < 524288) {
                const avail = sis.available();
                if (!avail) break;
                raw += sis.read(Math.min(avail, 65536));
              }
              sis.close();
              const manifest = JSON.parse(raw);
              if (manifest.experiment_apis) return { error: "blocked_privileged" };
              const gecko = (manifest.browser_specific_settings && manifest.browser_specific_settings.gecko)
                || (manifest.applications && manifest.applications.gecko);
              const id = gecko && typeof gecko.id === "string" ? gecko.id.trim().toLowerCase() : "";
              if (id === "modafox@modafox.org") return { error: "blocked_builtin_id" };
              const perms = []
                .concat(Array.isArray(manifest.permissions) ? manifest.permissions : [])
                .concat(Array.isArray(manifest.host_permissions) ? manifest.host_permissions : []);
              for (const p of perms) {
                if (p === "geckoViewAddons" || p === "mozillaAddons" || p === "nativeMessagingFromContent") {
                  return { error: "blocked_privileged" };
                }
              }
            } finally {
              try { zr.close(); } catch (e) {}
            }
            const addon = await AddonManager.installTemporaryAddon(file);
            if (!addon) return { error: "failed" };
            return { id: addon.id, name: addon.name || addon.id };
          } catch (e) {
            return { error: String((e && e.message) || e) };
          }
        }
      }
    };
  }
};
