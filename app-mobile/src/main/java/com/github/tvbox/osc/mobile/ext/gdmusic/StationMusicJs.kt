package com.github.tvbox.osc.mobile.ext.gdmusic

/**
 * [音] 站源注入层：app.js 原件不动，尾部追加。
 * GD音乐本身保持原样；站源歌曲列表/播放页按钮/播放菜单/歌单列表/
 * 音架入口只在站源模式出现。音架走原生唱片架 GdShelf 桥。
 */
internal object StationMusicJs {
    val JS: String = """
;(function () {
  /* [音] 站源：GD音乐本身不动，只在站源模式注入。
     点条目 pending 直达歌曲列表（歌单/专辑详情），点歌进现有播放页；
     站源播放页加：歌词刷新旁音架入口、左边三点播放菜单（照听书
     menu-sheet 四项）、下一曲右边三横开歌单列表（当前队列：单曲一首/播放全部整个歌单，不要收藏列表）。
     音架=点喜欢收藏的歌曲/歌单/专辑（原生唱片架，GdShelf 桥）。
     取链走网盘歌单同款 _pan 代理通道，队列/下一首原逻辑全通。 */
  var detail = null; /* {key,sourceName,vodId,title,cover,artist,kind,lines,lineIdx} */
  var detailOpen = false, sheetId = "", lockOpen = false;
  var detailBox = null, sheetBox = null;
  var playCache = {}; /* songId -> {url,lyric,qualities,headers} */
  var lyricSongId = "", lyricLines = null, lyricObserver = null;
  var expectedQueue = null; /* 当前队列来源：单曲=[一首]，播放全部/随机=整个歌单 */
  var stationEntry = false; /* [音]站源直达入口：返回直接交回壳子站源列表，不经 GD音乐主页 */

  function get(u) {
    return fetch(u).then(function (r) { return r.json(); })
      .then(function (j) { if (!j.ok) throw new Error(j.error || "请求失败"); return j.data; });
  }
  function getTimeout(u, ms) {
    return Promise.race([
      get(u),
      new Promise(function (_, reject) {
        setTimeout(function () { reject(new Error("请求超时")); }, ms);
      })
    ]);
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
      if (song) playSongs(song, [song]);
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

  /* ---------- 歌曲列表（歌单/专辑详情，照 GD音乐原生详情页） ---------- */
  function cleanSong(raw) {
    var name = String(raw || "").trim();
    var artist = "";
    var m = name.match(/^(.+?)\s*《([^》]+)》\s*(?:\[[^\]]*\])?\s*$/);
    if (m) { artist = m[1].trim(); name = m[2].trim(); }
    name = name.replace(/\s*\[(?:Mp3|Flac|Lrc|Mp3_Lrc|MP3)[^\]]*\]\s*$/i, "").trim();
    return { name: name || String(raw || ""), artist: artist };
  }
  function cleanTitle(raw, artist) {
    var t = String(raw || "")
      .replace(/\s*\[(?:Mp3|Flac|Lrc|Mp3_Lrc|MP3)[^\]]*\]\s*$/i, "")
      .replace(/\s*(歌单歌曲列表|歌曲列表|歌单列表)\s*$/, "")
      .trim();
    var a = String(artist || "").trim();
    if (a && t.indexOf(a) === 0) {
      var rest = t.slice(a.length).trim();
      if (rest && rest.indexOf(a) >= 0) t = rest;
    }
    return t;
  }
  function fmtDur(x) {
    var v = x && (x.duration || x.dur || x.time || x.length);
    var sec = Number(v) || 0;
    if (sec > 10000) sec = Math.round(sec / 1000);
    if (!sec || sec < 0) return "";
    var m = Math.floor(sec / 60), s = Math.floor(sec % 60);
    return m + ":" + (s < 10 ? "0" : "") + s;
  }
  var HEART_SVG = '<svg viewBox="0 0 24 24"><path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 0 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8z"/></svg>';
  function songOf(x) {
    var clean = cleanSong(x.name);
    return {
      id: "js|" + detail.key + "|" + x.id,
      songmid: "js|" + detail.key + "|" + x.id,
      name: clean.name, artist: clean.artist || detail.artist || "",
      album: detail.title || "", cover: detail.cover || "", pic: detail.cover || "",
      duration: x.duration || x.dur || 0,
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
    if (!document.getElementById("gdJsDetailStyle")) {
      var st = document.createElement("style");
      st.id = "gdJsDetailStyle";
      st.textContent =
        "#gdJsDetail{position:fixed;inset:0;z-index:56;display:none;flex-direction:column;" +
        "width:100%;max-width:100vw;box-sizing:border-box;" +
        "background:#16130f;color:#fff;overflow:hidden}" +
        "#gdJsDetail .gdjs-amb{position:absolute;inset:0;overflow:hidden;z-index:0}" +
        "#gdJsDetail .gdjs-amb img{width:100%;height:100%;object-fit:cover;" +
        "filter:blur(64px) brightness(.52) saturate(1.15);transform:scale(1.45)}" +
        "#gdJsDetail .gdjs-amb::after{content:'';position:absolute;inset:0;" +
        "background:linear-gradient(180deg,rgba(0,0,0,.18),rgba(10,8,6,.55) 55%,rgba(10,8,6,.88))}" +
        "#gdJsDetail .detail-scroll{position:relative;z-index:1;background:transparent;" +
        "width:100%;max-width:100%;box-sizing:border-box;overflow-x:hidden}" +
        "#gdJsDetail .detail-hero,#gdJsDetail .detail-hero-body,#gdJsDetail .detail-actions{" +
        "width:100%;max-width:100%;box-sizing:border-box}" +
        "#gdJsDetail .detail-top-title{opacity:0;color:#fff}" +
        "#gdJsDetail.scrolled .detail-top-title{opacity:1}" +
        "#gdJsDetail .detail-play-all{min-width:0;flex:1;max-width:520px;padding:0 24px}" +
        "#gdJsDetail .ch-tabs{display:flex;gap:8px;overflow-x:auto;padding:6px 20px 2px;position:relative;z-index:1}" +
        "#gdJsDetail .ch-tab{flex-shrink:0;border:1px solid rgba(255,255,255,.28);background:transparent;" +
        "color:rgba(255,255,255,.85);border-radius:999px;padding:6px 14px;font-size:13px;cursor:pointer}" +
        "#gdJsDetail .ch-tab.on{background:#fa2d48;border-color:#fa2d48;color:#fff}" +
        "@media (orientation:landscape),(min-width:700px){" +
        /* minmax(0,1fr)+行 min-width:0：长歌名 nowrap 不再把列撑出视口
           （旧 1fr 1fr 列宽被内容撑到 510+657px，整页横向裁切） */
        "#gdJsDetail .detail-song-list{display:grid;width:100%;box-sizing:border-box;" +
        "grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:2px 10px;padding:4px 14px 8px}" +
        "#gdJsDetail .detail-song-row{min-width:0}" +
        "#gdJsDetail .detail-song-meta{min-width:0}" +
        "#gdJsDetail .detail-song-name,#gdJsDetail .detail-song-sub{" +
        "white-space:nowrap;overflow:hidden;text-overflow:ellipsis}}" +
        "@media (orientation:landscape){" +
        "#gdJsDetail .detail-hero,#gdJsDetail .detail-hero-body{min-height:min(64vh,320px)}" +
        "#gdJsDetail .detail-hero-body{padding-top:calc(46px + var(--safe-t));padding-bottom:14px}" +
        "#gdJsDetail .detail-actions{margin-top:12px}}";
      document.head.appendChild(st);
    }
    detailBox = document.createElement("div");
    detailBox.id = "gdJsDetail";
    document.body.appendChild(detailBox);
    return detailBox;
  }
  function detailHeroHtml(title, sub, cover, actionsHtml) {
    return '<div class="gdjs-amb">' +
      (cover ? '<img src="' + esc(cover) + '" referrerpolicy="no-referrer" alt="" ' +
        'onerror="this.style.display=\'none\'" />' : "") + "</div>" +
      '<div class="detail-topbar">' +
      '<button type="button" class="detail-back" id="gdJsDetailBack" aria-label="返回">' +
      '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg></button>' +
      '<div class="detail-top-title">' + esc(title) + "</div></div>" +
      '<div class="detail-scroll" id="gdJsDetailScroll">' +
      '<div class="detail-hero">' +
      '<div class="detail-hero-bg">' +
      (cover ? '<img src="' + esc(cover) + '" referrerpolicy="no-referrer" alt="" ' +
        'onerror="this.style.display=\'none\'" />' : "") + "</div>" +
      '<div class="detail-hero-veil"></div>' +
      '<div class="detail-hero-body">' +
      '<div class="detail-title">' + esc(title) + "</div>" +
      (sub ? '<div class="detail-sub">' + esc(sub) + "</div>" : "") +
      (actionsHtml || "") +
      "</div></div>";
  }
  function bindDetailChrome() {
    var back = document.getElementById("gdJsDetailBack");
    if (back) back.addEventListener("click", closeDetail);
    var scroll = document.getElementById("gdJsDetailScroll");
    if (scroll) {
      scroll.addEventListener("scroll", function () {
        if (detailBox) {
          detailBox.classList.toggle("scrolled", scroll.scrollTop > 320);
        }
      }, { passive: true });
    }
  }
  function exitToStation() {
    /* 站源入口返回：关详情/播放层后直接交回壳子（站源列表），
       中间不露 GD音乐主页；不暂停 audio，保活/迷你条照常。 */
    stationEntry = false;
    detailOpen = false;
    if (detailBox) detailBox.style.display = "none";
    closeSheet();
    var np = document.getElementById("np");
    if (np) {
      np.classList.remove("open", "closing", "lyrics-full");
      np.style.transform = ""; np.style.opacity = ""; np.style.transition = "";
    }
    var mini = document.getElementById("mini");
    if (mini) mini.classList.add("show");
    if (window.GdMusicNav && window.GdMusicNav.exitToStation) {
      window.GdMusicNav.exitToStation();
      return true;
    }
    return false;
  }
  function closeDetail() {
    if (stationEntry) { exitToStation(); return; }
    detailOpen = false;
    if (detailBox) detailBox.style.display = "none";
  }
  function openDetail(key, sourceName, vodId, name, pic) {
    var cover0 = document.getElementById("gdJsPendingCover");
    if (cover0) cover0.remove();
    var box = ensureDetailBox();
    detailOpen = true;
    box.classList.remove("scrolled");
    box.style.display = "flex";
    box.innerHTML = detailHeroHtml(cleanTitle(name || ""), "", pic || "", "") +
      '<div class="detail-load-tip">加载中…</div></div>';
    bindDetailChrome();
    /* 详情缓存：有缓存先出歌单，后台刷新；没缓存才等接口 */
    var cacheKey = "gd_js_detail_" + key + "|" + vodId;
    var cached = null;
    try { cached = JSON.parse(localStorage.getItem(cacheKey) || "null"); } catch (e) {}
    function applyDetail(d) {
      detail = {
        key: key, sourceName: sourceName || key, vodId: vodId,
        title: cleanTitle(d.title || name || "", d.artist || ""),
        cover: d.cover || pic || "",
        artist: d.artist || "", lines: d.lines || [], lineIdx: 0,
        kind: d.artist ? "专辑" : "歌单"
      };
      renderDetail();
    }
    if (cached && cached.lines && cached.lines.length) applyDetail(cached);
    var slowTimer = setTimeout(function () {
      var tip = box.querySelector(".detail-load-tip");
      if (tip && detailOpen) tip.textContent = "加载较慢，正在等待站源返回…";
    }, 6000);
    getTimeout("/Music/jsdetail?key=" + encodeURIComponent(key) +
      "&id=" + encodeURIComponent(vodId), 20000)
      .then(function (d) {
        clearTimeout(slowTimer);
        try { localStorage.setItem(cacheKey, JSON.stringify(d)); } catch (e) {}
        if (!detailOpen) return;
        if (!cached) applyDetail(d);
      })
      .catch(function (e) {
        clearTimeout(slowTimer);
        if (!detailOpen || cached) return;
        var tip = box.querySelector(".detail-load-tip");
        if (tip) {
          tip.innerHTML = "详情加载失败：" + esc(e.message || "请求失败") +
            '<div style="margin-top:16px;display:flex;gap:12px;justify-content:center">' +
            '<button type="button" id="gdJsDetailRetry" style="border:none;border-radius:999px;' +
            'background:#fa2d48;color:#fff;padding:10px 28px;font-size:14px;cursor:pointer">重试</button>' +
            '<button type="button" id="gdJsDetailFailBack" style="border:1px solid rgba(255,255,255,.4);' +
            'border-radius:999px;background:transparent;color:#fff;padding:10px 28px;' +
            'font-size:14px;cursor:pointer">返回</button></div>';
          var retry = document.getElementById("gdJsDetailRetry");
          if (retry) retry.addEventListener("click", function () {
            openDetail(key, sourceName, vodId, name, pic);
          });
          var back = document.getElementById("gdJsDetailFailBack");
          if (back) back.addEventListener("click", closeDetail);
        }
      });
  }
  function renderDetail() {
    if (!detail || !detailBox) return;
    var line = detail.lines[detail.lineIdx] || { songs: [] };
    var songs = (line.songs || []).map(songOf);
    var liked = isFavPlaylist(detail.key, detail.vodId);
    var oldScroll = document.getElementById("gdJsDetailScroll");
    var keepTop = oldScroll ? oldScroll.scrollTop : 0;
    var sub = [detail.kind, detail.artist, "共 " + songs.length + " 首"]
      .filter(Boolean).join(" · ");
    var actions =
      '<div class="detail-actions">' +
      '<button type="button" class="detail-like-btn' + (liked ? " on" : "") +
      '" id="gdJsFavPl" aria-label="喜欢">' + HEART_SVG + "</button>" +
      '<button type="button" class="detail-play-all" id="gdJsPlayAll">' +
      '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>播放全部</button>' +
      '<button type="button" class="detail-shuffle-btn" id="gdJsShuffle" aria-label="随机播放">' +
      '<svg viewBox="0 0 24 24"><path d="M16 3h5v5"/><path d="M4 20L21 3"/>' +
      '<path d="M21 16v5h-5"/><path d="M15 15l6 6"/><path d="M4 4l5 5"/></svg></button></div>';
    var lineTabs = "";
    if (detail.lines.length > 1) {
      lineTabs = '<div class="ch-tabs">' +
        detail.lines.map(function (l, i) {
          return '<button type="button" class="ch-tab' + (i === detail.lineIdx ? " on" : "") +
            '" data-gdline="' + i + '">' + esc(l.flag || ("线路" + (i + 1))) + "</button>";
        }).join("") + "</div>";
    }
    detailBox.innerHTML =
      detailHeroHtml(detail.title, sub, detail.cover, actions) +
      lineTabs + '<div class="detail-song-list" id="gdJsSongs"></div></div>';
    bindDetailChrome();
    var scroll = document.getElementById("gdJsDetailScroll");
    if (scroll && keepTop) {
      scroll.scrollTop = keepTop;
      detailBox.classList.toggle("scrolled", keepTop > 320);
    }
    detailBox.querySelectorAll("[data-gdline]").forEach(function (b) {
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
      listEl.innerHTML = '<div class="detail-load-tip" style="padding:40px 12px">暂无歌曲</div>';
      return;
    }
    songs.forEach(function (song) {
      var el = document.createElement("div");
      el.className = "detail-song-row";
      el.innerHTML =
        '<img class="detail-song-art" alt="" referrerpolicy="no-referrer" loading="lazy" />' +
        '<div class="detail-song-meta"><div class="detail-song-name"></div>' +
        '<div class="detail-song-sub"></div></div>' +
        '<div class="detail-song-side"><span class="detail-song-dur">' +
        esc(fmtDur(song)) + "</span>" +
        '<button type="button" class="detail-song-like' +
        (isFavSong(song) ? " on" : "") + '" aria-label="喜欢">' +
        HEART_SVG + "</button></div>";
      var img = el.querySelector(".detail-song-art");
      img.onerror = function () { img.style.visibility = "hidden"; };
      if (song.cover) img.src = song.cover; else img.style.visibility = "hidden";
      el.querySelector(".detail-song-name").textContent = song.name;
      el.querySelector(".detail-song-sub").textContent = song.artist || "";
      el.addEventListener("click", function () { playSongs(song, [song]); });
      el.querySelector(".detail-song-like").addEventListener("click", function (e) {
        e.stopPropagation();
        var now = toggleFavSong(song);
        toast(now ? "已收藏到音架" : "已取消收藏");
        renderDetail();
      });
      listEl.appendChild(el);
    });
  }
  function playSongs(song, songs) {
    expectedQueue = (songs || [song]).slice();
    if (window.AQ && window.AQ.play) window.AQ.play(song, expectedQueue.slice());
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

  /* ---------- 播放菜单 / 歌单列表 / 锁屏（照听书 sheet） ---------- */
  function ensureSheet() {
    if (sheetBox) return sheetBox;
    var style = document.createElement("style");
    style.textContent =
      ".gdjs-scrim{position:fixed;inset:0;background:rgba(10,14,24,.45);z-index:80;" +
      "opacity:0;pointer-events:none;transition:opacity .25s}" +
      ".gdjs-scrim.on{opacity:1;pointer-events:auto}" +
      ".gdjs-sheet{position:fixed;left:50%;bottom:0;transform:translate(-50%,110%);box-sizing:border-box;" +
      "width:min(640px,100%);max-height:82vh;overflow-y:auto;background:#f8f9fb;" +
      "border-radius:22px 22px 0 0;z-index:81;padding:10px 16px calc(18px + var(--safe-b));" +
      "transition:transform .3s cubic-bezier(.32,.72,0,1);color:#111}" +
      ".gdjs-sheet.on{transform:translate(-50%,0)}" +
      "@media (orientation:landscape){.gdjs-sheet{width:min(720px,92vw);max-height:88vh}}" +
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
  function openQueueList() {
    /* 三横=歌单列表（当前队列），不要收藏列表；收藏只走音架。
       单曲播放队列只有一首，播放全部/随机队列是整个歌单。 */
    var queue = (window.AQ && window.AQ.S && window.AQ.S.queue) || [];
    var curIdx = window.AQ && window.AQ.S ? window.AQ.S.idx : -1;
    openSheet("queue", "歌单列表", function (opts) {
      if (!queue.length) {
        optRow(opts, "歌单是空的", "先点一首歌", false, function () {});
        return;
      }
      queue.forEach(function (song, i) {
        var clean = cleanSong(song.name || "");
        var el = document.createElement("div");
        el.className = "gdjs-opt" + (i === curIdx ? " on" : "");
        var cover = songCoverOf(song);
        el.innerHTML =
          '<div style="display:flex;align-items:center;gap:12px;min-width:0;flex:1">' +
          (cover
            ? '<img src="' + esc(cover) + '" referrerpolicy="no-referrer" ' +
              'style="width:44px;height:44px;border-radius:8px;object-fit:cover;flex-shrink:0" ' +
              'onerror="this.style.visibility=\'hidden\'" />'
            : '<div style="width:44px;height:44px;border-radius:8px;background:#e8eaef;flex-shrink:0"></div>') +
          '<div style="min-width:0"><div style="white-space:nowrap;overflow:hidden;' +
          'text-overflow:ellipsis' + (i === curIdx ? ";color:#fa2d48;font-weight:700" : "") + '">' +
          esc(clean.name) + "</div>" +
          '<div class="v" style="text-align:left">' +
          esc(song.artist || clean.artist || "") + "</div></div></div>" +
          (i === curIdx
            ? '<div style="color:#fa2d48;font-size:15px;flex-shrink:0" aria-label="正在播放">&#9654;</div>'
            : "");
        el.addEventListener("click", function () {
          closeSheet();
          expectedQueue = queue.slice();
          if (window.AQ && window.AQ.play) window.AQ.play(song, queue.slice());
        });
        opts.appendChild(el);
        if (i === curIdx) {
          setTimeout(function () {
            try { el.scrollIntoView({ block: "center" }); } catch (e) {}
          }, 60);
        }
      });
    });
  }

  /* ---------- 站源播放页按钮：音架入口 + 左边三点 + 三横歌单列表 ---------- */
  function ensurePlayerButtons() {
    var np = document.getElementById("np");
    if (!np || document.getElementById("gdJsShelfBtn")) return;
    var base =
      "position:absolute;top:calc(12px + var(--safe-t));width:34px;height:34px;" +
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
    ["gdJsShelfBtn", "gdJsMenuBtn"].forEach(function (id) {
      var b = document.getElementById(id);
      if (b) b.style.display = station ? "flex" : "none";
    });
  }
  var queueListAt = 0;
  function singleStationQueue() {
    return isStation(curSong()) && expectedQueue && expectedQueue.length === 1;
  }
  function restartCurrent() {
    var audio = document.getElementById("audio");
    if (audio) { try { audio.currentTime = 0; audio.play(); } catch (e) {} }
  }
  ["click", "touchend"].forEach(function (type) {
    document.addEventListener(type, function (e) {
      if (!isStation(curSong())) return;
      if (e.target.closest && e.target.closest("#npQueue")) {
        e.stopPropagation();
        e.preventDefault();
        if (Date.now() - queueListAt > 500) { queueListAt = Date.now(); openQueueList(); }
      } else if (singleStationQueue() && e.target.closest &&
          e.target.closest("#npNext")) {
        /* 单曲队列点下一首不让原生补推荐队列，重播当前首 */
        e.stopPropagation();
        e.preventDefault();
        if (Date.now() - queueListAt > 500) { queueListAt = Date.now(); restartCurrent(); }
      }
    }, true);
  });
  /* 播放页返回钮：站源直达且没经歌单时直接回站源，不露主页；
     经歌单的照常关播放页回歌单详情 */
  document.addEventListener("click", function (e) {
    if (!stationEntry || detailOpen) return;
    if (e.target.closest && e.target.closest("#npBack")) {
      e.stopPropagation();
      e.preventDefault();
      exitToStation();
    }
  }, true);
  /* 单曲播完不让原生 next 补雷达/猜你喜欢队列，按列表循环重播这一首 */
  document.addEventListener("ended", function (e) {
    if (!singleStationQueue()) return;
    e.stopPropagation();
    restartCurrent();
  }, true);
  /* 队列守卫：原生若补队列，拉回当前歌单（单曲一首/播放全部整个歌单） */
  function guardQueue() {
    var cur = curSong();
    if (!isStation(cur) || !expectedQueue || !window.AQ || !window.AQ.S) return;
    var q = window.AQ.S.queue || [];
    var same = q.length === expectedQueue.length && q.every(function (x, i) {
      return x && expectedQueue[i] && x.id === expectedQueue[i].id;
    });
    if (!same) {
      window.AQ.S.queue = expectedQueue.slice();
      var idx = expectedQueue.findIndex(function (x) { return x.id === cur.id; });
      window.AQ.S.idx = idx >= 0 ? idx : 0;
    }
  }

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
      guardQueue();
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
          if (window.__gdJsApplyLyric) window.__gdJsApplyLyric();
        })
        .catch(function () {
          if (lyricSongId === cur.id) { lyricLines = []; renderLyric(); }
        });
    }, 800);
    var audio = document.getElementById("audio");
    var lastLyI = -2;
    function applyLyric() {
      if (!lyricSongId || !lyricLines || !lyricLines.length || !audio) return;
      var box2 = document.getElementById("npLyrics");
      if (!box2) return;
      var t = audio.currentTime || 0, curI = -1;
      lyricLines.forEach(function (line, i) { if (line.t <= t) curI = i; });
      var els = box2.querySelectorAll("[data-gdt]");
      els.forEach(function (el, i) {
        var on = i === curI, sung = curI >= 0 && i < curI;
        el.classList.toggle("on", on);
        el.classList.toggle("sung", sung);
        el.classList.toggle("near", Math.abs(i - curI) === 1 && !on && !sung);
        try {
          if (on) {
            el.style.setProperty("font-size", "26px", "important");
            el.style.setProperty("font-weight", "800", "important");
          } else if (sung || Math.abs(i - curI) === 1) {
            el.style.setProperty("font-size", "18px", "important");
            el.style.removeProperty("font-weight");
          } else {
            el.style.setProperty("font-size", "17px", "important");
            el.style.removeProperty("font-weight");
          }
        } catch (eFs) {}
        if (on) {
          var nextT = lyricLines[i + 1] ? lyricLines[i + 1].t : t + 4;
          var prog = nextT > lyricLines[i].t
            ? Math.min(1, Math.max(0, (t - lyricLines[i].t) / (nextT - lyricLines[i].t)))
            : 1;
          el.style.setProperty("--ly-prog", String(prog));
        } else {
          el.style.setProperty("--ly-prog", sung ? "1" : "0");
        }
      });
      if (curI !== lastLyI) {
        lastLyI = curI;
        var curEl = els[curI];
        var track = box2.querySelector(".np-ly-track");
        if (curEl && track && document.getElementById("np").classList.contains("open")) {
          try {
            box2.scrollTop = 0;
            void track.offsetHeight;
            var focusY = (box2.clientHeight || 1) * 0.40;
            var targetY = focusY - (curEl.offsetTop + (curEl.offsetHeight || 28) / 2);
            track.style.transition = "transform 0.55s cubic-bezier(0.22, 0.61, 0.36, 1)";
            track.style.transform = "translate3d(0," + targetY.toFixed(2) + "px,0)";
          } catch (eTr) {}
        }
      }
      var miniCur = document.getElementById("miniLyCur");
      var miniNext = document.getElementById("miniLyNext");
      if (miniCur) miniCur.textContent = curI >= 0 ? lyricLines[curI].text : "";
      if (miniNext) miniNext.textContent =
        lyricLines[curI + 1] ? lyricLines[curI + 1].text : "";
    }
    window.__gdJsApplyLyric = applyLyric;
    if (audio) audio.addEventListener("timeupdate", applyLyric);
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
    var npOpen = !!(np && np.classList.contains("open"));
    if (npOpen && !detailOpen && stationEntry) {
      /* 单曲直达/没经歌单：播放页返回直接回站源，不经主页 */
      exitToStation();
      return "handled";
    }
    if (detailOpen && !npOpen) {
      closeDetail();
      return "handled";
    }
    return "none";
  };

  /* ---------- pending 直达歌曲列表 ---------- */
  var pendingChecking = false;
  window.__gdJsCheckPending = function () {
    if (pendingChecking) return;
    pendingChecking = true;
    get("/Music/pending").then(function (p) {
      pendingChecking = false;
      if (p && p.sourceKey && p.vodId) {
        stationEntry = true;
        openDetail(p.sourceKey, p.sourceName || p.sourceKey, p.vodId,
          p.name || "", p.pic || "");
      } else {
        var cover0 = document.getElementById("gdJsPendingCover");
        if (cover0) cover0.remove();
      }
    }).catch(function () {
      pendingChecking = false;
      var cover0 = document.getElementById("gdJsPendingCover");
      if (cover0) cover0.remove();
    });
  };
  /* 直达不闪主页：pending 立刻查（入口遮盖在 index 首帧已盖住主页），
     不再等 800ms；watchStation 保持原节奏 */
  window.__gdJsCheckPending();
  setTimeout(function () { watchStation(); }, 800);
})();
"""
}
