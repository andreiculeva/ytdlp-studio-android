// Runs inside instagram.com pages, again and again until it reports done.
// First call starts the work; later calls return what it has so far.
(function () {
  var MEDIA = "$MEDIA", IN = "$IN" === "true", USER = "$USER", STORY = "$STORY";
  if (!/(^|\.)instagram\.com$/.test(location.hostname) || document.readyState === "loading") return "";
  var tag = MEDIA + USER;
  if (window.__studio && window.__studio.tag === tag) return JSON.stringify(window.__studio);
  if (!tag) return "";
  var out = window.__studio = { tag: tag, done: false };
  var wait = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };
  var cookie = function (n) { var m = document.cookie.match("(?:^|; )" + n + "=([^;]*)"); return m ? m[1] : ""; };

  function find(o, key, depth) {
    if (!o || typeof o !== "object" || depth > 40) return null;
    if (!Array.isArray(o) && o[key]) return o[key];
    for (var k in o) { var r = find(o[k], key, depth + 1); if (r) return r; }
    return null;
  }
  function mine(p) {
    return p && (!p.pk || String(p.pk).split("_")[0] === MEDIA) && (p.video_versions || p.carousel_media || p.image_versions2) ? p : null;
  }
  function pick(o) {
    var a = find(o, "xdt_api__v1__media__shortcode__web_info", 0);
    return mine(a && a.items && a.items[0]) || mine(find(o, "if_not_gated_logged_out", 0));
  }
  function scan() {                                   // the page carries its own data as JSON
    var s = document.querySelectorAll('script[type="application/json"]');
    for (var i = 0; i < s.length; i++) {
      var t = s[i].textContent;
      if (t.indexOf("shortcode__web_info") < 0 && t.indexOf("if_not_gated_logged_out") < 0) continue;
      try { var p = pick(JSON.parse(t)); if (p) return p; } catch (e) { }
    }
    return null;
  }
  function headers(extra) {
    var h = { "X-IG-App-ID": "936619743392459", "X-ASBD-ID": "359341", "X-Requested-With": "XMLHttpRequest", "X-CSRFToken": cookie("csrftoken") };
    try { h["X-IG-WWW-Claim"] = sessionStorage.getItem("www-claim-v2") || "0"; } catch (e) { }
    for (var k in extra || {}) h[k] = extra[k];
    return h;
  }
  async function api(path) {
    var r = await fetch(path, { headers: headers(), credentials: "include" });
    var t = await r.text(), j = null;
    try { j = JSON.parse(t); } catch (e) { }
    var m = (j && (j.message || j.error_type)) || "";
    if (r.status === 429 || /wait a few minutes|rate/i.test(m)) throw "http error 429, too many requests";
    if (/checkpoint|challenge/i.test(m)) throw "checkpoint required";
    if (/login_required|require_login/i.test(m) || (j && j.require_login) || /\/accounts\/login/.test(r.url) || r.status === 401) throw "session expired";
    if (r.status === 404 || /not found|unavailable|deleted/i.test(m)) throw "post does not exist";
    if (!j) throw "unexpected answer " + r.status;
    return j;
  }
  async function graph() {                            // what the page itself asks for when nobody is signed in
    var eq = document.getElementById("__eqmc"), lsd = "";
    try { lsd = JSON.parse(eq.textContent).l || ""; } catch (e) { }
    if (!lsd) { var m = document.documentElement.innerHTML.match(/\["LSD",\[\],\{"token":"([^"]+)"/); lsd = m ? m[1] : ""; }
    if (!lsd) return null;
    var b = new URLSearchParams({ lsd: lsd, fb_api_caller_class: "RelayModern", fb_api_req_friendly_name: "PolarisLoggedOutDesktopWWWPostRootContentQuery",
      server_timestamps: "true", variables: JSON.stringify({ media_id: MEDIA }), doc_id: "27130156389949648" });
    var r = await fetch("/api/graphql", { method: "POST", credentials: "include", body: b,
      headers: headers({ "X-FB-LSD": lsd, "X-FB-Friendly-Name": "PolarisLoggedOutDesktopWWWPostRootContentQuery", "Content-Type": "application/x-www-form-urlencoded" }) });
    return pick(await r.json());
  }
  async function story() {
    if (!IN) throw "login required";
    var id = USER === "highlights" ? "highlight:" + STORY : "";
    if (!id) {
      var u = await api("/api/v1/users/web_profile_info/?username=" + encodeURIComponent(USER));
      id = u.data && u.data.user && u.data.user.id;
      if (!id) throw "post does not exist";
    }
    var j = await api("/api/v1/feed/reels_media/?reel_ids=" + encodeURIComponent(id));
    var reel = (j.reels && j.reels[id]) || (j.reels_media && j.reels_media[0]);
    if (!reel || !reel.items) throw "post does not exist";
    out.title = reel.title || "Story by " + USER;
    var items = reel.items.map(function (i) { i.user = i.user && i.user.username ? i.user : reel.user; return i; });
    if (USER !== "highlights" && STORY) items = items.filter(function (i) { return String(i.pk) === STORY; });
    if (!items.length) throw "post does not exist";
    return items;
  }
  (async function () {
    var why = "";
    try {
      if (USER) { out.items = await story(); return; }
      if (IN) {
        try { var j = await api("/api/v1/media/" + MEDIA + "/info/"); if (j.items && j.items[0]) { out.items = [j.items[0]]; return; } }
        catch (e) { why = String(e && e.message || e); }
      }
      for (var i = 0; i < 8; i++) {
        var p = scan();
        if (!p && i === 1) { try { p = await graph(); } catch (e) { } }
        if (p) { out.items = [p]; return; }
        if (/^\/accounts\/login/.test(location.pathname)) break;
        await wait(700);
      }
      if (/^\/(challenge|checkpoint|auth_platform)/.test(location.pathname)) why = "checkpoint required";
      out.error = why || "login required";
    } catch (e) {
      out.error = String(e && e.message || e);
    } finally {
      out.done = true;
    }
  })();
  return "";
})();
