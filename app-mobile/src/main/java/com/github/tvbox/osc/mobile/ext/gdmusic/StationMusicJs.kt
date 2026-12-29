package com.github.tvbox.osc.mobile.ext.gdmusic

/**
 * [音] 站源注入层：app.js 原件不动，尾部追加。
 * GD音乐本身保持原样；站源歌曲列表/播放页按钮/播放菜单/收藏列表/
 * 音架入口只在站源模式出现。音架走原生唱片架 GdShelf 桥。
 */
internal object StationMusicJs {
    val JS: String = """
;(function () {
  /* [音] 站源：GD音乐本身不动，只在站源模式注入。
     点条目 pending 直达歌曲列表（歌单/专辑详情），点歌进现有播放页；
     站源播放页加：歌词刷新旁音架入口、左边三点播放菜单（照听书
     menu-sheet 四项）、下一曲右边三横改收藏列表。
     音架=点喜欢收藏的歌曲/歌单/专辑（原生唱片架，GdShelf 桥）。
     取链走网盘歌单同款 _pan 代理通道，队列/下一首原逻辑全通。 */
  var detail = null; /* {key,sourceName,vodId,title,cover,artist,kind,lines,lineIdx} */
  var detailOpen = false, sheetId = "", lockOpen = false;
  var detailBox = null, sheetBox = null;
  var playCache = {}; /* songId -> {url,lyric,qualities,headers} */
  var lyricSongId = "", lyricLines = null, lyricObserver = null;

  function get(u) {
    return fetch(u).then(function (r) { return r.json(); })
      .then(function (j) { if (!j.ok) throw new Error(j.error || "请求失败"); return j.data; });
  }
  function esc(s) {
    return String(s == null ? "" : s).replace(/[&<>\"]/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c];
    });
  }
  function toast(msg) {
    var t = document.getElementById("toast");
    if (!t) return;
    t.textContent = msg; t.classList.add("show");
    setTimeout(function () { t.classList.remove("show"); }, 2200);
  }
  function curSong() {
    return window.AQ && window.AQ.S && window.AQ.S.queue
      ? window.AQ.S.queue[window.AQ.S.idx] : null;
  }
  function isStation(song) { return !!(song && song._jsKey); }
  function keyOf(song) { return (song.songmid || song.id || "") + "|" + (song.name || ""); }
  function absCover(u) {
    u = String(u || "");
    if (u && u.charAt(0) === "/") return location.origin + u;
    return u;
  }
  function songCoverOf(song) {
    return absCover(song.cover || song.pic || song.albumPic || "");
  }

  /* ---------- 收藏：歌曲 aq_fav（原喜欢），站源歌单/专辑 aq_gdjs_favpl ---------- */
  function favPlaylists() {
    try { return JSON.parse(localStorage.getItem("aq_gdjs_favpl") || "[]") || []; }
    catch (e) { return []; }
  }
  function saveFavPlaylists(list) {
    try { localStorage.setItem("aq_gdjs_favpl", JSON.stringify(list)); } catch (e) {}
  }
  function plKeyOf(key, vodId) { return key + "|" + vodId; }
  function isFavPlaylist(key, vodId) {
    return favPlaylists().some(function (x) { return x.key === plKeyOf(key, vodId); });
  }
  function toggleFavPlaylist() {
    if (!detail) return false;
    var list = favPlaylists(), k = plKeyOf(detail.key, detail.vodId), idx = -1;
    list.forEach(function (x, i) { if (x.key === k) idx = i; });
    if (idx >= 0) { list.splice(idx, 1); saveFavPlaylists(list); return false; }
    list.unshift({
      key: k, sourceKey: detail.key, sourceName: detail.sourceName,
      vodId: detail.vodId, title: detail.title, cover: detail.cover,
      artist: detail.artist || "", kind: detail.kind,
      count: detail.lines[detail.lineIdx].songs.length
    });
    saveFavPlaylists(list);
    return true;
  }
  function isFavSong(song) {
    var fav = (window.AQ && window.AQ.S && window.AQ.S.fav) || [];
    return fav.some(function (x) { return keyOf(x) === keyOf(song); });
  }
  function toggleFavSong(song) {
    if (!window.AQ || !window.AQ.S) return false;
    var fav = window.AQ.S.fav || (window.AQ.S.fav = []), idx = -1;
    fav.forEach(function (x, i) { if (keyOf(x) === keyOf(song)) idx = i; });
    if (idx >= 0) fav.splice(idx, 1); else fav.unshift(song);
    try { localStorage.setItem("aq_fav", JSON.stringify(fav)); } catch (e) {}
    var btn = document.getElementById("npFav");
    var cur = curSong();
    if (btn && cur && keyOf(cur) === keyOf(song)) {
      btn.classList.toggle("liked", idx < 0);
    }
    return idx < 0;
  }

  /* ---------- 音架（原生唱片架） ---------- */
  function shelfItems() {
    var items = [];
    favPlaylists().forEach(function (pl) {
      items.push({
        key: "pl:" + pl.key, title: pl.title, author: pl.artist || "",
        cover: absCover(pl.cover),
        meta: (pl.kind || "歌单") + (pl.count ? " · " + pl.count + "首" : "")
      });
    });
    var favPl = (window.AQ && window.AQ.S && window.AQ.S.favPl) || [];
    favPl.forEach(function (pl) {
      items.push({
        key: "aqpl:" + (pl.source || "") + ":" + (pl.kind || "playlist") + ":" + (pl.id || pl.topId || ""),
        title: pl.name || pl.title || "歌单", author: pl.creator || pl.artist || "",
        cover: absCover(pl.cover),
        meta: pl.kind === "toplist" ? "榜单" : "歌单"
      });
    });
    var fav = (window.AQ && window.AQ.S && window.AQ.S.fav) || [];
    fav.forEach(function (song) {
      items.push({
        key: "song:" + keyOf(song), title: song.name || "",
        author: song.artist || "", cover: songCoverOf(song), meta: "歌曲"
      });
    });
    return items;
  }
  function openShelf() {
    if (window.GdShelf && window.GdShelf.open) {
      window.GdShelf.open(JSON.stringify(shelfItems()));
    } else {
      toast("音架需要更新 GD音乐插件");
    }
  }
  window.__gdShelfBack = function () {};
  window.__gdShelfOpen = function (key) {
    key = String(key || "");
    if (key.indexOf("song:") === 0) {
      var fav = (window.AQ && window.AQ.S && window.AQ.S.fav) || [];
      var song = fav.filter(function (x) { return "song:" + keyOf(x) === key; })[0];
      if (song && window.AQ.play) { window.AQ.play(song, fav.slice()); openPlayer(); }
      return;
    }
    if (key.indexOf("pl:") === 0) {
      var pl = favPlaylists().filter(function (x) { return "pl:" + x.key === key; })[0];
      if (pl) { closePlayer(); openDetail(pl.sourceKey, pl.sourceName, pl.vodId, pl.title, pl.cover); }
      return;
    }
    if (key.indexOf("aqpl:") === 0) {
      var favPl = (window.AQ && window.AQ.S && window.AQ.S.favPl) || [];
      var target = favPl.filter(function (x) {
        return "aqpl:" + (x.source || "") + ":" + (x.kind || "playlist") + ":" +
          (x.id || x.topId || "") === key;
      })[0];
      if (target) openPlatformPlaylist(target);
    }
  };
  window.__gdShelfRemove = function (key) {
    key = String(key || "");
    if (key.indexOf("song:") === 0) {
      var fav = (window.AQ && window.AQ.S && window.AQ.S.fav) || [];
      var song = fav.filter(function (x) { return "song:" + keyOf(x) === key; })[0];
      if (song) toggleFavSong(song);
    } else if (key.indexOf("pl:") === 0) {
      saveFavPlaylists(favPlaylists().filter(function (x) { return "pl:" + x.key !== key; }));
    } else if (key.indexOf("aqpl:") === 0 && window.AQ && window.AQ.S) {
      window.AQ.S.favPl = (window.AQ.S.favPl || []).filter(function (x) {
        return "aqpl:" + (x.source || "") + ":" + (x.kind || "playlist") + ":" +
          (x.id || x.topId || "") !== key;
      });
      try { localStorage.setItem("aq_fav_pl", JSON.stringify(window.AQ.S.favPl)); } catch (e) {}
    }
    toast("已移出音架");
  };
  function openPlatformPlaylist(pl) {
    /* 平台歌单详情函数未导出，走资料库收藏歌单列表原点击打开 */
    closePlayer();
    if (window.AQ && window.AQ.go) window.AQ.go("lib");
    setTimeout(function () {
      var block = document.querySelector('.lib-block[data-lib="favPl"]');
      if (block && !block.classList.contains("open")) {
        var head = block.querySelector(".lib-head") || block.firstElementChild;
        if (head) head.click();
      }
      setTimeout(function () {
        var rows = document.querySelectorAll("#libPanel-favPl .song");
        var name = pl.name || pl.title || "";
        for (var i = 0; i < rows.length; i++) {
          var n = rows[i].querySelector(".song-name");
          if (n && n.textContent === name) { rows[i].click(); return; }
        }
        toast("没找到这个收藏歌单");
      }, 250);
    }, 250);
  }

  /* ---------- 歌曲列表（歌单/专辑详情） ---------- */
  function cleanSong(raw) {
    var name = String(raw || "").trim();
    var artist = "";
    var m = name.match(/^(.+?)\s*《([^》]+)》\s*(?:\[[^\]]*\])?\s*$/);
    if (m) { artist = m[1].trim(); name = m[2].trim(); }
    name = name.replace(/\s*\[(?:Mp3|Flac|Lrc|Mp3_Lrc|MP3)[^\]]*\]\s*$/i, "").trim();
    return { name: name || raw, artist: artist };
  }
  function cleanTitle(raw) {
    return String(raw || "")
      .replace(/\s*\[(?:Mp3|Flac|Lrc|Mp3_Lrc|MP3)[^\]]*\]\s*$/i, "")
      .replace(/\s*(歌单歌曲列表|歌曲列表|歌单列表)\s*$/, "")
      .trim();
  }
  function songOf(x) {
    var clean = cleanSong(x.name);
    return {
      id: "js|" + detail.key + "|" + x.id,
      songmid: "js|" + detail.key + "|" + x.id,
      name: clean.name, artist: clean.artist || detail.artist || "",
      album: detail.title || "", cover: detail.cover || "", pic: detail.cover || "",
      source: "pan", _jsKey: detail.key, _jsSong: x.id,
      _jsAlbum: detail.title || "", _jsVodId: detail.vodId,
      _pan: {
        fileId: "js|" + detail.key + "|" + x.id, gcid: "", ext: ".mp3",
        fileName: clean.name
      }
    };
  }
  function ensureDetailBox() {
    if (detailBox) return detailBox;
    detailBox = document.createElement("div");
    detailBox.id = "gdJsDetail";
    detailBox.style.cssText =
      "position:fixed;inset:0;z-index:96;display:none;flex-direction:column;" +
      "background:var(--bg);color:var(--label)";
    document.body.appendChild(detailBox);
    return detailBox;
  }
  function closeDetail() {
    detailOpen = false;
    if (detailBox) detailBox.style.display = "none";
  }
  function openDetail(key, sourceName, vodId, name, pic) {
    var box = ensureDetailBox();
    detailOpen = true;
    box.style.display = "flex";
    box.innerHTML =
      '<div class="detail-topbar" style="display:flex;align-items:center;gap:8px;' +
      'padding:calc(8px + var(--safe-t)) 16px 8px">' +
      '<button type="button" class="detail-back" id="gdJsDetailBack" aria-label="返回">' +
      '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg></button>' +
      '<div class="detail-top-title" style="opacity:1;flex:1;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' + esc(cleanTitle(name || "")) + "</div></div>" +
      '<div class="detail-scroll" style="flex:1;overflow-y:auto;' +
      'padding:0 16px calc(var(--nav) + var(--mini) + var(--safe-b) + 28px)">' +
      '<div class="empty">加载中…</div></div>';
    document.getElementById("gdJsDetailBack").addEventListener("click", closeDetail);
    get("/Music/jsdetail?key=" + encodeURIComponent(key) +
      "&id=" + encodeURIComponent(vodId))
      .then(function (d) {
        if (!detailOpen) return;
        detail = {
          key: key, sourceName: sourceName || key, vodId: vodId,
          title: cleanTitle(d.title || name || ""), cover: d.cover || pic || "",
          artist: d.artist || "", lines: d.lines || [], lineIdx: 0,
          kind: d.artist ? "专辑" : "歌单"
        };
        renderDetail();
      })
      .catch(function (e) {
        if (!detailOpen) return;
        box.querySelector(".detail-scroll").innerHTML =
          '<div class="empty">详情加载失败：' + esc(e.message) + "</div>";
      });
  }
  function renderDetail() {
    if (!detail || !detailBox) return;
    var line = detail.lines[detail.lineIdx];
    var songs = line.songs.map(songOf);
    var liked = isFavPlaylist(detail.key, detail.vodId);
    var scroll = detailBox.querySelector(".detail-scroll");
    var lineTabs = "";
    if (detail.lines.length > 1) {
      lineTabs = '<div class="ch-tabs" style="overflow-x:auto;max-width:100%">' +
        detail.lines.map(function (l, i) {
          return '<button type="button" class="ch-tab' + (i === detail.lineIdx ? " on" : "") +
            '" data-gdline="' + i + '">' + esc(l.flag || ("线路" + (i + 1))) + "</button>";
        }).join("") + "</div>";
    }
    var heartSvg = '<svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor"><path d="M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z"/></svg>';
    scroll.innerHTML =
      '<div class="sec">' +
      (detail.cover ? '<img src="' + esc(detail.cover) + '" referrerpolicy="no-referrer" ' +
        'style="width:100%;aspect-ratio:3/4;max-height:440px;object-fit:cover;border-radius:18px" ' +
        'onerror="this.style.display=\'none\'" />' : "") +
      '<div style="font-size:24px;font-weight:800;margin:14px 0 4px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' +
      esc(detail.title) + "</div>" +
      '<div style="color:var(--label-2);font-size:14px;margin-bottom:12px">' +
      esc([detail.kind, detail.artist, "共" + songs.length + "首"].filter(Boolean).join(" · ")) + "</div>" +
      '<div style="display:flex;gap:10px;margin-bottom:14px">' +
      '<button type="button" id="gdJsFavPl" style="display:inline-flex;align-items:center;gap:6px;' +
      'border:none;border-radius:999px;padding:10px 18px;cursor:pointer;font-size:15px;font-weight:600;' +
      'background:' + (liked ? "#fa2d48" : "var(--fill)") + ';color:' + (liked ? "#fff" : "var(--label)") + '">' +
      heartSvg + (liked ? " 已喜欢" : " 喜欢") + "</button>" +
      '<button type="button" id="gdJsPlayAll" style="flex:1;border:none;border-radius:999px;' +
      'padding:10px 18px;cursor:pointer;font-size:15px;font-weight:700;background:#fa2d48;color:#fff">播放全部</button>' +
      '<button type="button" id="gdJsShuffle" style="border:none;border-radius:999px;' +
      'padding:10px 18px;cursor:pointer;font-size:15px;font-weight:600;background:var(--fill);color:var(--label)">随机</button></div>' +
      lineTabs + '<div id="gdJsSongs"></div></div>';
    scroll.querySelectorAll("[data-gdline]").forEach(function (b) {
      b.addEventListener("click", function () {
        detail.lineIdx = Number(b.dataset.gdline) || 0;
        renderDetail();
      });
    });
    document.getElementById("gdJsFavPl").addEventListener("click", function () {
      var now = toggleFavPlaylist();
      toast(now ? "已收藏到音架" : "已取消收藏");
      renderDetail();
    });
    document.getElementById("gdJsPlayAll").addEventListener("click", function () {
      if (songs.length) playSongs(songs[0], songs);
    });
    document.getElementById("gdJsShuffle").addEventListener("click", function () {
      if (!songs.length) return;
      var shuffled = songs.slice().sort(function () { return Math.random() - 0.5; });
      playSongs(shuffled[0], shuffled);
    });
    var listEl = document.getElementById("gdJsSongs");
    if (!songs.length) {
      listEl.innerHTML = '<div class="empty">该条目无歌曲</div>';
      return;
    }
    songs.forEach(function (song, i) {
      var el = document.createElement("div");
      el.className = "song";
      el.innerHTML =
        '<img class="song-art" alt="" referrerpolicy="no-referrer" style="border-radius:10px" />' +
        '<div class="song-meta"><div class="song-name"></div>' +
        '<div class="song-sub"><span class="song-sub-text"></span></div></div>' +
        '<div class="song-side"><span class="song-dur">' + (i + 1) + "</span>" +
        '<button type="button" class="gdJsSongFav" aria-label="喜欢" ' +
        'style="border:none;background:none;font-size:18px;cursor:pointer;padding:4px 2px;' +
        'color:' + (isFavSong(song) ? "#fa2d48" : "var(--label-3)") + '">' +
        "<svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor" style="vertical-align:-3px"><path d="M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z"/></svg>" + "</button></div>";
      var img = el.querySelector(".song-art");
      img.onerror = function () { img.style.visibility = "hidden"; };
      if (song.cover) img.src = song.cover; else img.style.visibility = "hidden";
      el.querySelector(".song-name").textContent = song.name;
      el.querySelector(".song-sub-text").textContent = song.artist || "";
      el.addEventListener("click", function () { playSongs(song, songs); });
      el.querySelector(".gdJsSongFav").addEventListener("click", function (e) {
        e.stopPropagation();
        var now = toggleFavSong(song);
        toast(now ? "已收藏到音架" : "已取消收藏");
        renderDetail();
      });
      listEl.appendChild(el);
    });
  }
  function playSongs(song, songs) {
    if (window.AQ && window.AQ.play) window.AQ.play(song, songs);
    openPlayer();
  }
  function openPlayer() {
    var mini = document.getElementById("mini");
    if (mini) setTimeout(function () { mini.click(); }, 150);
  }
  function closePlayer() {
    var np = document.getElementById("np");
    if (np && np.classList.contains("open")) {
      var back = document.getElementById("npBack");
      if (back) back.click();
      else np.classList.remove("open");
    }
  }

  /* ---------- 播放菜单 / 收藏列表 / 锁屏（照听书 sheet） ---------- */
  function ensureSheet() {
    if (sheetBox) return sheetBox;
    var style = document.createElement("style");
    style.textContent =
      ".gdjs-scrim{position:fixed;inset:0;background:rgba(10,14,24,.45);z-index:80;" +
      "opacity:0;pointer-events:none;transition:opacity .25s}" +
      ".gdjs-scrim.on{opacity:1;pointer-events:auto}" +
      ".gdjs-sheet{position:fixed;left:50%;bottom:0;transform:translate(-50%,110%);" +
      "width:min(640px,100%);max-height:82vh;overflow-y:auto;background:#f8f9fb;" +
      "border-radius:22px 22px 0 0;z-index:81;padding:10px 16px calc(18px + var(--safe-b));" +
      "transition:transform .3s cubic-bezier(.32,.72,0,1);color:#111}" +
      ".gdjs-sheet.on{transform:translate(-50%,0)}" +
      ".gdjs-grab{width:44px;height:5px;border-radius:3px;background:#d5d9e0;margin:2px auto 12px}" +
      ".gdjs-sheet h2{font-size:20px;font-weight:700;margin:0 2px 14px}" +
      ".gdjs-opt{display:flex;align-items:center;justify-content:space-between;gap:12px;" +
      "background:#fff;border-radius:14px;padding:15px 16px;margin-bottom:8px;cursor:pointer}" +
      ".gdjs-opt .v{color:#8a919e;font-size:14px;text-align:right}" +
      ".gdjs-opt.on{outline:2px solid #fa2d48}" +
      ".gdjs-lock{position:fixed;inset:0;z-index:90;background:rgba(10,14,24,.55);" +
      "backdrop-filter:blur(6px);display:none;flex-direction:column;align-items:center;" +
      "justify-content:center;gap:16px;color:#fff}" +
      ".gdjs-lock.on{display:flex}" +
      ".gdjs-lock button{border:none;border-radius:999px;padding:10px 26px;font-size:15px;" +
      "font-weight:600;background:#fff;color:#111;cursor:pointer}";
    document.head.appendChild(style);
    sheetBox = document.createElement("div");
    sheetBox.innerHTML =
      '<div class="gdjs-scrim" id="gdJsScrim"></div>' +
      '<div class="gdjs-sheet" id="gdJsSheet"><div class="gdjs-grab"></div>' +
      '<h2 id="gdJsSheetTitle"></h2><div id="gdJsSheetOpts"></div></div>' +
      '<div class="gdjs-lock" id="gdJsLock"><div style="font-size:34px">🔒</div>' +
      "<div>已锁定，触摸已禁用</div>" +
      '<button type="button" id="gdJsUnlock">解锁</button></div>';
    document.body.appendChild(sheetBox);
    document.getElementById("gdJsScrim").addEventListener("click", closeSheet);
    document.getElementById("gdJsUnlock").addEventListener("click", function () {
      lockOpen = false;
      document.getElementById("gdJsLock").classList.remove("on");
    });
    return sheetBox;
  }
  function openSheet(id, title, build) {
    ensureSheet();
    sheetId = id;
    document.getElementById("gdJsSheetTitle").textContent = title;
    var opts = document.getElementById("gdJsSheetOpts");
    opts.innerHTML = "";
    build(opts);
    document.getElementById("gdJsScrim").classList.add("on");
    document.getElementById("gdJsSheet").classList.add("on");
  }
  function closeSheet() {
    sheetId = "";
    var scrim = document.getElementById("gdJsScrim");
    var sheet = document.getElementById("gdJsSheet");
    if (scrim) scrim.classList.remove("on");
    if (sheet) sheet.classList.remove("on");
  }
  function optRow(opts, label, value, on, onclick) {
    var el = document.createElement("div");
    el.className = "gdjs-opt" + (on ? " on" : "");
    el.innerHTML = "<div>" + esc(label) + '</div><div class="v">' + esc(value || "") + "</div>";
    el.addEventListener("click", onclick);
    opts.appendChild(el);
    return el;
  }
  function bgOn() {
    try { return localStorage.getItem("aq_gdjs_bg") !== "0"; } catch (e) { return true; }
  }
  window.__gdJsBg = function () {
    var cur = curSong();
    return !isStation(cur) || bgOn();
  };
  function orderLabel() {
    var m = window.AQ && window.AQ.S ? window.AQ.S.playMode : "";
    return { list: "列表循环", single: "单曲循环", shuffle: "随机播放" }[m] || "顺序";
  }
  function openMenu() {
    openSheet("menu", "播放菜单", function (opts) {
      optRow(opts, "播放设置", orderLabel(), false, openPlaySettings);
      var lineName = detail && detail.lines[detail.lineIdx]
        ? (detail.lines[detail.lineIdx].flag || detail.sourceName) : "";
      optRow(opts, "线路与音质", lineName, false, openLineSheet);
      optRow(opts, "开启后台播放", bgOn() ? "已开启" : "已关闭", false, function () {
        try { localStorage.setItem("aq_gdjs_bg", bgOn() ? "0" : "1"); } catch (e) {}
        toast(bgOn() ? "后台播放已开启" : "后台播放已关闭");
        openMenu();
      });
      optRow(opts, "锁定屏幕", "锁触摸", false, function () {
        closeSheet();
        ensureSheet();
        lockOpen = true;
        document.getElementById("gdJsLock").classList.add("on");
      });
    });
  }
  function openPlaySettings() {
    openSheet("settings", "播放设置", function (opts) {
      optRow(opts, "播放顺序", orderLabel(), false, function () {
        var b = document.getElementById("npMode");
        if (b) b.click();
        setTimeout(openPlaySettings, 80);
      });
      var sleep = document.getElementById("npSleepLabel");
      optRow(opts, "定时关闭", sleep ? sleep.textContent : "", false, function () {
        closeSheet();
        var b = document.getElementById("npSleep");
        if (b) b.click();
      });
      optRow(opts, "音质", "", false, function () {
        closeSheet();
        var b = document.getElementById("npQuality");
        if (b) b.click();
      });
      optRow(opts, "切源", "", false, function () {
        closeSheet();
        var b = document.getElementById("npMore");
        if (b) b.click();
      });
    });
  }
  function currentPlayInfo(song) {
    if (!song || !song._jsKey) return Promise.resolve(null);
    if (playCache[song.id]) return Promise.resolve(playCache[song.id]);
    return get("/Music/jsplay?key=" + encodeURIComponent(song._jsKey) +
      "&song=" + encodeURIComponent(song._jsSong))
      .then(function (p) { playCache[song.id] = p; return p; });
  }
  function openLineSheet() {
    var cur = curSong();
    openSheet("line", "线路与音质", function (opts) {
      if (detail && detail.lines.length) {
        detail.lines.forEach(function (line, i) {
          optRow(opts, line.flag || ("线路" + (i + 1)),
            line.songs.length + "首", i === detail.lineIdx, function () {
              if (i === detail.lineIdx) { closeSheet(); return; }
              detail.lineIdx = i;
              renderDetail();
              var songs = line.songs.map(songOf);
              var idx = window.AQ && window.AQ.S ? window.AQ.S.idx : 0;
              var target = songs[Math.min(Math.max(idx, 0), songs.length - 1)];
              closeSheet();
              if (target) playSongs(target, songs);
            });
        });
      } else {
        optRow(opts, "线路", "当前歌曲无线路信息", false, function () {});
      }
      currentPlayInfo(cur).then(function (p) {
        if (sheetId !== "line" || !p || !p.qualities || p.qualities.length < 2) return;
        p.qualities.forEach(function (q, i) {
          optRow(opts, "音质 · " + q.label, "", i === (cur._jsQuality || 0), function () {
            cur._jsQuality = i;
            var audio = document.getElementById("audio");
            if (audio) {
              var t = audio.currentTime || 0;
              audio.src = location.origin + "/spider/panpl/3/stream?fileId=" +
                encodeURIComponent(cur._pan.fileId) + "&qi=" + i;
              audio.currentTime = t;
              audio.play();
            }
            closeSheet();
            toast("已切换音质：" + q.label);
          });
        });
      }).catch(function () {});
    });
  }
  function openFavList() {
    openSheet("fav", "收藏列表", function (opts) {
      var items = shelfItems();
      if (!items.length) {
        optRow(opts, "还没有收藏", "点喜欢收藏歌曲/歌单/专辑", false, function () {});
        return;
      }
      items.forEach(function (it) {
        var el = document.createElement("div");
        el.className = "gdjs-opt";
        el.innerHTML =
          '<div style="display:flex;align-items:center;gap:12px;min-width:0">' +
          (it.cover
            ? '<img src="' + esc(it.cover) + '" referrerpolicy="no-referrer" ' +
              'style="width:44px;height:44px;border-radius:8px;object-fit:cover" ' +
              'onerror="this.style.visibility=\'hidden\'" />'
            : "") +
          '<div style="min-width:0"><div style="white-space:nowrap;overflow:hidden;' +
          'text-overflow:ellipsis">' + esc(it.title) + "</div>" +
          '<div class="v" style="text-align:left">' +
          esc([it.author, it.meta].filter(Boolean).join(" · ")) + "</div></div></div>";
        el.addEventListener("click", function () {
          closeSheet();
          window.__gdShelfOpen(it.key);
        });
        opts.appendChild(el);
      });
    });
  }

  /* ---------- 站源播放页按钮：音架入口 + 左边三点 + 三横收藏 ---------- */
  function ensurePlayerButtons() {
    var np = document.getElementById("np");
    if (!np || document.getElementById("gdJsShelfBtn")) return;
    var base =
      "position:absolute;top:calc(30px + var(--safe-t));width:34px;height:34px;" +
      "border:none;border-radius:50%;display:none;align-items:center;justify-content:center;" +
      "background:rgba(255,255,255,.55);backdrop-filter:blur(12px);cursor:pointer;z-index:5;" +
      "color:#fa2d48;padding:0";
    var shelf = document.createElement("button");
    shelf.id = "gdJsShelfBtn";
    shelf.type = "button";
    shelf.setAttribute("aria-label", "音架");
    shelf.title = "音架";
    shelf.style.cssText = base + ";right:56px";
    shelf.innerHTML =
      '<svg viewBox="0 0 24 24" width="19" height="19" fill="none" stroke="currentColor" ' +
      'stroke-width="1.8" stroke-linecap="round"><rect x="4" y="4" width="4" height="16" rx="1"/>' +
      '<rect x="10" y="4" width="4" height="16" rx="1"/>' +
      '<path d="M17.5 5.2l2.6.7-3.4 14.6-2.6-.7z"/></svg>';
    shelf.addEventListener("click", function (e) {
      e.stopPropagation();
      openShelf();
    });
    np.appendChild(shelf);
    var menu = document.createElement("button");
    menu.id = "gdJsMenuBtn";
    menu.type = "button";
    menu.setAttribute("aria-label", "播放菜单");
    menu.title = "播放菜单";
    menu.style.cssText = base + ";left:14px;color:var(--label)";
    menu.innerHTML =
      '<svg viewBox="0 0 24 24" width="19" height="19" fill="currentColor">' +
      '<circle cx="12" cy="5" r="1.8"/><circle cx="12" cy="12" r="1.8"/>' +
      '<circle cx="12" cy="19" r="1.8"/></svg>';
    menu.addEventListener("click", function (e) {
      e.stopPropagation();
      openMenu();
    });
    np.appendChild(menu);
  }
  function syncPlayerButtons() {
    ensurePlayerButtons();
    var station = isStation(curSong());
    var np = document.getElementById("np");
    if (np) np.classList.toggle("gdjs-station", station);
    if (!document.getElementById("gdJsStationStyle")) {
      var st = document.createElement("style");
      st.id = "gdJsStationStyle";
      st.textContent =
        "#np.gdjs-station{padding-top:calc(26px + var(--safe-t))}" +
        "#np.gdjs-station .np-info{padding-left:96px;padding-right:96px;box-sizing:border-box}" +
        "#np.gdjs-station .np-title,#np.gdjs-station .np-artist{white-space:nowrap;overflow:hidden;text-overflow:ellipsis;text-align:center}";
      document.head.appendChild(st);
    }
    ["gdJsShelfBtn", "gdJsMenuBtn"].forEach(function (id) {
      var b = document.getElementById(id);
      if (b) b.style.display = station ? "flex" : "none";
    });
  }
  var favListAt = 0;
  ["click", "touchend"].forEach(function (type) {
    document.addEventListener(type, function (e) {
      if (!isStation(curSong())) return;
      if (e.target.closest && e.target.closest("#npQueue")) {
        e.stopPropagation();
        e.preventDefault();
        if (Date.now() - favListAt > 500) { favListAt = Date.now(); openFavList(); }
      }
    }, true);
  });

  /* ---------- 歌词：源有才显，没有清掉跨站匹配 ---------- */
  function parseLrc(text) {
    var lines = [];
    String(text || "").split(/\n/).forEach(function (row) {
      var m = row.match(/\[(\d+):(\d+(?:\.\d+)?)\](.*)/);
      if (m && m[3].trim()) {
        lines.push({ t: Number(m[1]) * 60 + Number(m[2]), text: m[3].trim() });
      }
    });
    return lines.sort(function (a, b) { return a.t - b.t; });
  }
  function renderLyric() {
    var box = document.getElementById("npLyrics");
    if (!box) return;
    if (lyricObserver) lyricObserver.disconnect();
    if (!lyricLines || !lyricLines.length) {
      box.innerHTML = '<div class="ly-empty">暂无歌词</div>';
    } else {
      var pad = Math.max(80, Math.floor((box.clientHeight || 160) * 0.42));
      var html = '<div class="ly-spacer" style="height:' + pad + 'px"></div>';
      lyricLines.forEach(function (line, i) {
        html += '<div class="ly" data-gdt="' + line.t + '" data-i="' + i + '">' +
          esc(line.text) + "</div>";
      });
      html += '<div class="ly-spacer" style="height:' + pad + 'px"></div>';
      box.innerHTML = '<div class="np-ly-track">' + html + "</div>";
    }
    var miniCur = document.getElementById("miniLyCur");
    var miniNext = document.getElementById("miniLyNext");
    if (miniCur) miniCur.textContent = "";
    if (miniNext) miniNext.textContent = "";
    if (lyricObserver) lyricObserver.observe(box, { childList: true, subtree: true });
  }
  function watchStation() {
    var box = document.getElementById("npLyrics");
    if (box && !lyricObserver) {
      lyricObserver = new MutationObserver(function () {
        if (!lyricSongId) return;
        var cur = curSong();
        if (!cur || cur.id !== lyricSongId) return;
        var has = lyricLines && lyricLines.length
          ? box.querySelector("[data-gdt]") : box.querySelector(".ly-empty");
        if (!has) renderLyric();
      });
      lyricObserver.observe(box, { childList: true, subtree: true });
    }
    setInterval(function () {
      syncPlayerButtons();
      var cur = curSong();
      if (!isStation(cur)) {
        if (lyricSongId) { lyricSongId = ""; lyricLines = null; }
        return;
      }
      /* 网盘歌词匹配会改 songmid/封面，站源歌恢复原样保收藏判重 */
      if (cur.songmid !== cur.id) cur.songmid = cur.id;
      if (cur.id === lyricSongId) return;
      lyricSongId = cur.id;
      lyricLines = null;
      renderLyric();
      currentPlayInfo(cur)
        .then(function (p) {
          if (lyricSongId !== cur.id) return;
          lyricLines = parseLrc(p && p.lyric || "");
          renderLyric();
        })
        .catch(function () {
          if (lyricSongId === cur.id) { lyricLines = []; renderLyric(); }
        });
    }, 800);
    var audio = document.getElementById("audio");
    if (audio) {
      audio.addEventListener("timeupdate", function () {
        if (!lyricSongId || !lyricLines || !lyricLines.length) return;
        var box2 = document.getElementById("npLyrics");
        if (!box2) return;
        var t = audio.currentTime || 0, curI = -1;
        lyricLines.forEach(function (line, i) { if (line.t <= t) curI = i; });
        box2.querySelectorAll("[data-gdt]").forEach(function (el, i) {
          el.classList.toggle("ly-cur", i === curI);
          el.classList.toggle("ly-on", i === curI);
        });
        var curEl = box2.querySelectorAll("[data-gdt]")[curI];
        if (curEl && document.getElementById("np").classList.contains("open")) {
          curEl.scrollIntoView({ block: "center", behavior: "smooth" });
        }
        var miniCur = document.getElementById("miniLyCur");
        var miniNext = document.getElementById("miniLyNext");
        if (miniCur) miniCur.textContent = curI >= 0 ? lyricLines[curI].text : "";
        if (miniNext) miniNext.textContent =
          lyricLines[curI + 1] ? lyricLines[curI + 1].text : "";
      });
    }
  }

  /* ---------- 返回逐级 ---------- */
  window.__gdJsLayer = function () {
    return (detailOpen || sheetId || lockOpen) ? "1" : "0";
  };
  window.__gdJsBack = function () {
    if (lockOpen) {
      lockOpen = false;
      var lock = document.getElementById("gdJsLock");
      if (lock) lock.classList.remove("on");
      return "handled";
    }
    if (sheetId) { closeSheet(); return "handled"; }
    var np = document.getElementById("np");
    if (detailOpen && !(np && np.classList.contains("open"))) {
      closeDetail();
      return "handled";
    }
    return "none";
  };

  /* ---------- pending 直达歌曲列表 ---------- */
  window.__gdJsCheckPending = function () {
    get("/Music/pending").then(function (p) {
      if (p && p.sourceKey && p.vodId) {
        openDetail(p.sourceKey, p.sourceName || p.sourceKey, p.vodId,
          p.name || "", p.pic || "");
      }
    }).catch(function () {});
  };
  watchStation();
  window.__gdJsCheckPending();
  var pendingTries = 0;
  var pendingTimer = setInterval(function () {
    pendingTries++;
    if (detailOpen || pendingTries > 10) { clearInterval(pendingTimer); return; }
    window.__gdJsCheckPending();
  }, 400);
})();
"""
}
