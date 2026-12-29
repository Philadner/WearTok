// The generated bookmark runs only in the active tab on a deliberate click.
function chooseFeed() {
  const fyp = /(^|\.)tiktok\.com$/.test(location.hostname);
  let items;
  try {
    items = collectFyp();
  } catch {
    alert("Open TikTok For You, then run this bookmark.");
    return;
  }
  if (!items.length) {
    alert("No rendered videos with public links found. Scroll to load more cards. You can also share a single video directly with WearTok.");
    return;
  }
  const add = (parent, name, text = "", css = "") => {
    const el = document.createElement(name);
    el.textContent = text;
    el.style.cssText = css;
    parent.append(el);
    return el;
  };
  const dialog = add(document.body, "dialog", "",
    "position:fixed;inset:0;margin:auto;padding:0;border:0;border-radius:20px;width:min(92vw,460px);background:#161725;color:white");
  const root = add(dialog, "div").attachShadow({mode: "closed"});
  const panel = add(root, "div", "", "padding:18px;font:15px/1.45 system-ui;text-align:left");
  add(panel, "strong", "TikTok · For You", "font-size:21px");
  add(panel, "p", "Review the titles and links before sharing. Uncheck anything you want to keep private.");
  const list = add(panel, "div", "", "max-height:40vh;overflow:auto;overscroll-behavior:contain");
  const checks = items.map(item => {
    const row = add(list, "label", "", "display:flex;align-items:center;padding:10px 0;border-top:1px solid #38394a;cursor:pointer");
    const box = add(row, "input", "", "width:20px;height:20px;flex:none;margin-right:12px;accent-color:#beaaff");
    box.type = "checkbox";
    box.checked = true;
    const details = add(row, "span", item.title, "overflow-wrap:anywhere");
    add(details, "small", item.url, "display:block;color:#b9b8cf");
    return box;
  });
  const status = add(panel, "p", items.length + " videos loaded");
  status.setAttribute("role", "status");
  const actions = add(panel, "div", "", "display:flex;gap:7px;flex-wrap:wrap");
  const action = (name, callback) => {
    const button = add(actions, "button", name,
      "padding:12px 16px;border-radius:24px;font:600 15px system-ui;cursor:pointer;color:#161725;background:#cebfff;border:0");
    button.onclick = async () => {
      const chosen = items.filter((_, i) => checks[i].checked);
      if (!chosen.length) {
        status.textContent = "Select at least one video.";
        return;
      }
      try {
        const text = formatFyp(chosen);
        status.textContent = await callback(text);
      } catch (error) {
        status.textContent = error.name === "AbortError" ? "Sharing cancelled." : "Couldn’t share. Try saving the text file.";
      }
    };
    return button;
  };
  if (navigator.share) action("Share", async text => {
    await navigator.share({text});
    return "Share sheet closed.";
  });
  if (navigator.clipboard) action("Copy", async text => {
    await navigator.clipboard.writeText(text);
    return "Copied. Paste into WearTok.";
  });
  action("Save", text => {
    const link = document.createElement("a");
    link.href = URL.createObjectURL(new Blob([text], {type: "text/plain;charset=utf-8"}));
    link.download = fyp ? "weartok-fyp.txt" : "weartok-home.txt";
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 30000);
    return "Check Downloads for " + link.download;
  });
  action("Close", () => "").onclick = () => dialog.close();
  dialog.onclose = () => dialog.remove();
  dialog.showModal();
}
