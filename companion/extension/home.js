// These functions also run individually through chrome.scripting.executeScript.
// Keep them self-contained. Read only rendered feed cards, never account state.
function collectFyp(doc = document, pageHref = location.href) {
  const page = new URL(pageHref);
  const safe = u => /^https:\/\/(www\.|m\.)?tiktok\.com$/.test(u.origin) &&
    !u.username && !u.password;
  if (!safe(page) || !/^\/(?:foryou\/?)?$/.test(page.pathname)) throw Error("Open TikTok For You first.");
  const found = new Map();
  function add(handle, id, caption) {
    if (found.size >= 40 || !/^[A-Za-z0-9_.]{1,24}$/.test(handle || "") ||
        typeof id !== "string" || !/^[0-9]{15,20}$/.test(id) || found.has(id)) return;
    const text = Array.from(String(caption || "").replace(/[\s\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]+/g," ").trim()).slice(0,120).join("");
    found.set(id,{url:"https://www.tiktok.com/@"+handle+"/video/"+id, title:text || "@"+handle});
  }
  for (const card of doc.querySelectorAll('article, [data-e2e="recommend-list-item-container"], [data-e2e="feed-item"]')) {
    if (card.closest('[hidden], [aria-hidden="true"], [inert], [role=dialog], aside, [data-e2e="comment-list"]') ||
        card.querySelector('[data-e2e="ad-tag"], [aria-label="Friends only"], [aria-label="Private"]')) continue;
    const title = card.querySelector('[data-e2e="video-desc"], [data-e2e="browse-video-desc"], [data-e2e="video-caption"], [data-e2e="feed-video-desc"]');
    const visible = title || card;
    if (!visible.getClientRects().length || visible.checkVisibility?.({visibilityProperty: true}) === false) continue;
    let author, linked=false;
    for (const link of card.querySelectorAll('a[href]')) {
      let url;
      try { url = new URL(link.getAttribute("href"), page); } catch { continue; }
      if (!safe(url)) continue;
      const match = url.pathname.match(/^\/@([A-Za-z0-9_.]{1,24})\/video\/([0-9]{15,20})\/?$/);
      if (match) {
        add(match[1], match[2], title?.innerText);
        linked=true;
        break;
      }
      author ||= url.pathname.match(/^\/@([A-Za-z0-9_.]{1,24})\/?$/)?.[1];
    }
    if (!linked && author) {
      // Some desktop cards link to the creator and identify the player separately.
      const player=card.querySelector('[data-video-id], [data-item-id], [id^="xgwrapper-"], [id^="video-container-"]');
      for (const node of [card,player]) {
        const id = node?.getAttribute?.("data-video-id") || node?.getAttribute?.("data-item-id") ||
          node?.id?.match(/(?:^|-)([0-9]{15,20})$/)?.[1];
        if (id) { add(author,id,title?.innerText); break; }
      }
    }
    if (found.size >= 40) break;
  }
  // Some desktop layouts render one author panel beside the entire carousel.
  // Match it only to the card occupying the majority of the viewport.
  if (!found.size && doc.defaultView?.innerHeight) {
    const height = doc.defaultView.innerHeight;
    const active = [...doc.querySelectorAll("article")].filter(card => {
      const r = card.getBoundingClientRect();
      return Math.min(height, r.bottom) - Math.max(0, r.top) > height / 2;
    });
    const card = active.length === 1 && active[0];
    const panel = card && card.parentElement?.parentElement;
    if (panel && !card.closest('[hidden],[aria-hidden="true"],[inert],[role=dialog],aside,[data-e2e="comment-list"]') &&
        !panel.querySelector('[data-e2e="ad-tag"],[aria-label="Friends only"],[aria-label="Private"]')) {
      const authors = [...panel.querySelectorAll('[data-e2e="video-author-avatar"]')]
        .filter(el => !el.closest("article,[hidden],[inert],[aria-hidden=true]"));
      const link = authors.length === 1 && authors[0].closest("a[href]");
      const player = card.querySelector('[id^="xgwrapper-"]');
      const id = player?.id.match(/-([0-9]{15,20})$/)?.[1];
      if (link && id) {
        let url;
        try { url = new URL(link.getAttribute("href"),page); } catch { /* Skip malformed bylines. */ }
        const handle = url && safe(url) && url.pathname.match(/^\/@([A-Za-z0-9_.]{1,24})\/?$/)?.[1];
        // The avatar can be hidden on narrow screens. Confirm its matching visible byline.
        const byline = handle && [...panel.querySelectorAll("a[href]")].some(a =>
          !a.closest("article") && a.pathname === url.pathname && a.origin === url.origin &&
          a.getClientRects().length && a.checkVisibility?.({visibilityProperty:true}) !== false);
        if (handle && byline) add(handle,id,panel.querySelector('[data-e2e="video-desc"]')?.innerText);
      }
    }
  }
  // The first For You posts may be included in the page before the cards render.
  // Only use this specific video list. Never read profiles, cookies or media URLs.
  if (found.size < 40) {
    try {
      const tag=doc.getElementById?.("__UNIVERSAL_DATA_FOR_REHYDRATION__");
      const seed=tag && JSON.parse(tag.textContent)?.__DEFAULT_SCOPE__?.["webapp.foryou.video"];
      if (seed?.statusCode === 0 && Array.isArray(seed.itemList)) {
        for (const item of seed.itemList) {
          if (!item?.video || item.privateItem || item.secret || item.forFriend || item.isAd ||
              item.isProhibited || item.takeDown || item.imagePost || item.shareEnabled === false) continue;
          add(item.author?.uniqueId,item.id,item.desc);
        }
      }
    } catch { /* Ignore incomplete page state during navigation. */ }
  }
  return [...found.values()];
}

function formatFyp(items) {
  return ["WEARTOK_FYP_V1", ...items.map(item => item.url + " " + item.title)].join("\n");
}
