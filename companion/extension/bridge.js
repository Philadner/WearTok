// Only the current local companion page can forward commands from the watch.
if (location.port === "18762" && /^\/[a-f0-9]{32}\/$/.test(location.pathname)) {
  chrome.runtime.onMessage.addListener(({linked, request, homeText, resultId}, _, reply) => {
    const settings = document.documentElement.dataset;
    if (settings.refresh && Number(settings.expires) > Date.now()) {
      if (request === "import") return reply({mode: settings.refresh, expires: Number(settings.expires)});
      if (typeof linked === "boolean") window.postMessage({wristLinked: linked}, location.origin);
      if (typeof homeText === "string") window.postMessage({resultId, homeText}, location.origin);
      return reply(true);
    }
    const mode = document.documentElement.dataset.import;
    if (mode && request === "import") {
      if (typeof homeText === "string") window.postMessage({homeText}, location.origin);
      return reply(mode);
    }
    if (typeof linked !== "boolean") return;
    if (document.documentElement.dataset.sharing !== "true") return;
    window.postMessage({wristLinked: linked}, location.origin);
    reply(true);
  });
  window.addEventListener("message", ({source, origin, data}) => {
    if (source !== window || origin !== location.origin) return;
    if (data?.wristCommand === "unlink") return chrome.runtime.sendMessage({command: "unlink"});
    if (document.documentElement.dataset.refresh && /^[0-9a-f]{16}$/.test(data?.refreshId)) {
      return chrome.runtime.sendMessage({command: "refresh", requestId: data.refreshId});
    }
    if (document.documentElement.dataset.sharing !== "true") return;
    if (!["previous", "next", "toggle"].includes(data?.wristCommand)) return;
    chrome.runtime.sendMessage({command: data.wristCommand});
  });
}
