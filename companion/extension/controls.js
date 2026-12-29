importScripts("home.js");

// Injection is scoped to the tab authorized by the toolbar click.
function control(command) {
  const tiktok = ["www.tiktok.com", "m.tiktok.com", "tiktok.com"].includes(location.hostname);
  if (!tiktok) return;
  const visible = [...document.querySelectorAll("video")].map(video => {
    const box = video.getBoundingClientRect();
    const width = Math.max(0, Math.min(box.right, innerWidth) - Math.max(box.left, 0));
    const height = Math.max(0, Math.min(box.bottom, innerHeight) - Math.max(box.top, 0));
    return {video, area: width * height};
  }).sort((a, b) => b.area - a.area)[0];
  if (!visible?.area) return;
  const video = visible.video;
  if (command === "toggle") {
    if (video.paused) video.play().catch(() => {});
    else video.pause();
    return;
  }
  const next = command === "next";
  const selector = (next ? '[data-e2e="arrow-right"],[data-e2e="arrow-down"],button[aria-label="Next video" i]'
            : '[data-e2e="arrow-left"],[data-e2e="arrow-up"],button[aria-label="Previous video" i]');
  const button = [...document.querySelectorAll(selector)].find(node =>
    node.getClientRects().length && !node.disabled && node.getAttribute("aria-disabled") !== "true");
  if (button) return button.click();
  if (tiktok) {
    const cards = [...document.querySelectorAll('article, [data-e2e="recommend-list-item-container"]')]
      .filter(card => card.getClientRects().length && card.querySelector("video"));
    const index = cards.findIndex(card => card.contains(video));
    const target = cards[index + (next ? 1 : -1)];
    if (index >= 0 && target && !target.contains(video)) {
      return target.scrollIntoView({block: "center", behavior: "smooth"});
    }
  }
  // Fall back to the nearest vertically scrollable feed for short-form videos.
  let feed = video.parentElement;
  while (feed && !(feed.scrollHeight > feed.clientHeight + 8 &&
           /auto|scroll/.test(getComputedStyle(feed).overflowY))) feed = feed.parentElement;
  if (!feed && document.scrollingElement.scrollHeight > innerHeight + 8) feed = document.scrollingElement;
  if (feed) return feed.scrollBy({top: (next ? 1 : -1) * feed.clientHeight, behavior: "smooth"});
  const key = next ? "ArrowDown" : "ArrowUp";
  video.dispatchEvent(new KeyboardEvent("keydown", {key, code:key, bubbles:true, cancelable:true}));
  video.dispatchEvent(new KeyboardEvent("keyup", {key, code:key, bubbles:true}));
}

async function unlink() {
  const {binding} = await chrome.storage.session.get("binding");
  if (!binding) return;
  await chrome.storage.session.remove("binding");
  await chrome.action.setBadgeText({tabId: binding.target, text: ""}).catch(() => {});
  await chrome.tabs.sendMessage(binding.page, {linked: false}).catch(() => {});
}

async function snapshot(tabId, mode) {
  const func = collectFyp;
  const format = formatFyp;
  const results = await chrome.scripting.executeScript({target: {tabId}, func}).catch(() => []);
  const items = results[0]?.result || [];
  return {count: items.length, homeText: items.length ? format(items) : ""};
}

chrome.action.onClicked.addListener(async tab => {
  const {binding} = await chrome.storage.session.get("binding");
  if (binding) await unlink();
  if (binding?.target === tab.id) return;
  const supported = /^https:\/\/(?:www\.|m\.)?(?:tiktok)\.com\//.test(tab.url);
  if (supported) {
    for (const page of await chrome.tabs.query({url: "http://127.0.0.1/*"})) {
      if (!/^http:\/\/127\.0\.0\.1:18762\/[a-f0-9]{32}\/$/.test(page.url)) continue;
      const mode = await chrome.tabs.sendMessage(page.id, {request: "import"}).catch(() => null);
      if (mode === "tiktok") {
        const {count, homeText} = await snapshot(tab.id, mode);
        await chrome.tabs.sendMessage(page.id, {request: "import", homeText});
        await chrome.action.setBadgeText({tabId: tab.id, text: count ? String(count) : "?"});
        await chrome.tabs.update(page.id, {active: true});
        return;
      }
      if (mode?.mode === "tiktok") {
        const source = new URL(tab.url);
        const matches = source.hostname.endsWith("tiktok.com") && /^\/(?:foryou\/?)?$/.test(source.pathname);
        if (!matches || !Number.isFinite(mode.expires) || mode.expires <= Date.now()) continue;
        const expires = Math.min(mode.expires, Date.now() + 15 * 60 * 1000);
        const binding = {page: page.id, pageUrl: page.url, target: tab.id, mode: mode.mode, expires};
        await chrome.storage.session.set({binding});
        if (!await chrome.tabs.sendMessage(page.id, {linked: true}).catch(() => false)) {
          await unlink();
          continue;
        }
        await chrome.action.setBadgeText({tabId: tab.id, text: "FEED"});
        return;
      }
      if (!await chrome.tabs.sendMessage(page.id, {linked: true}).catch(() => false)) continue;
      await chrome.storage.session.set({binding: {page: page.id, target: tab.id}});
      await chrome.action.setBadgeText({tabId: tab.id, text: "ON"});
      return;
    }
  }
  await chrome.action.setBadgeText({tabId: tab.id, text: "?"});
});

chrome.runtime.onMessage.addListener(async ({command, requestId}, sender) => {
  const {binding} = await chrome.storage.session.get("binding");
  if (!binding || sender.tab?.id !== binding.page) return;
  if (command === "unlink") return unlink();
  if (binding.mode) {
    if (Date.now() >= binding.expires || sender.url !== binding.pageUrl) return unlink();
    if (command !== "refresh" || !/^[a-f0-9]{16}$/.test(requestId)) return;
    const {homeText} = await snapshot(binding.target, binding.mode);
    const current = await chrome.storage.session.get("binding");
    if (current.binding?.pageUrl !== binding.pageUrl || current.binding?.target !== binding.target ||
        Date.now() >= binding.expires) return;
    await chrome.tabs.sendMessage(binding.page, {resultId: requestId, homeText}).catch(() => unlink());
    return;
  }
  if (!["previous", "next", "toggle"].includes(command)) return;
  try {
    await chrome.scripting.executeScript({target: {tabId: binding.target}, func: control, args: [command]});
  } catch {
    await unlink();
  }
});

chrome.tabs.onRemoved.addListener(async id => {
  const {binding} = await chrome.storage.session.get("binding");
  if (binding && (id === binding.target || id === binding.page)) await unlink();
});
