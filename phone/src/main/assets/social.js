function watchAction(request, state) {
  "use strict";
  // Called in the main frame of a single video page. No global bridge or timer.
  const {action, value} = request;
  const expected = new URL(request.url);
  if (expected.hostname !== "www.tiktok.com") return {message:"Wrong video"};
  const result = message => ({message});
  const uncertain = () => result("Couldn’t verify. Check before retrying.");
  const sent = state.step === "sent" || state.step === "submitted";
  const stop = text => sent ? uncertain() : result(text);
  const wait = () => state;
  const step = name => ({step: name});
  const clean = text => (text || "").replace(/\s+/g," ").trim();
  const text = el => clean(el?.innerText || el?.textContent);
  const label = el => clean(el?.getAttribute("aria-label") || el?.getAttribute("title") || text(el));
  const visible = el => !!el && !el.closest('[hidden],[aria-hidden="true"],[inert],aside,[data-e2e="recommend-list"]')
    && getComputedStyle(el).visibility !== "hidden" && el.getClientRects().length > 0;
  const all = (selector, root = document) => [...root.querySelectorAll(selector)].filter(visible);
  const one = list => list.length === 1 ? list[0] : null;
  const ready = el => visible(el) && !el.closest('[disabled],[aria-disabled="true"]');
  const button = el => el?.closest('button,[role="button"]') || el;
  const buttons = (selector, root) => [...new Set(all(selector,root).map(button))];
  const exact = (pattern,root) => one(buttons('button,[role="button"]',root).filter(b=>pattern.test(label(b))));
  const matches = href => {
    const url = new URL(href,location.href);
    if (url.protocol !== "https:" || url.username || url.password || url.port) return false;
    return url.host === expected.host && url.pathname.replace(/\/$/,"") === expected.pathname;
  };
  if (!matches(location.href)) return stop("Wrong video");
  const canonical = document.querySelector('link[rel="canonical"]')?.href;
  if (canonical && !matches(canonical)) return stop("Video changed");
  if (all('[data-e2e="login-modal"],[data-e2e="login-title"],#captcha_container').length)
    return stop("Sign in on phone");
  const author = expected.pathname.split("/")[1];
  const postId = expected.pathname.split("/").pop();
  const articles = all("article");
  const current = one(articles.filter(row => row.querySelector('[id*="'+postId+'"],[data-video-id="'+postId+'"],[data-item-id="'+postId+'"],a[href*="/video/'+postId+'"]')));
  if (articles.length && !current) return wait();
  const scope = current || document;
  function profile() {
    const link = all('a[href]',scope).find(a=>a.pathname.replace(/\/$/,"").toLowerCase()===("/"+author).toLowerCase() && a.querySelector("img"));
    const img = link?.querySelector("img") || scope.querySelector(
      'img[data-e2e="browse-user-avatar"],[data-e2e="browse-user-avatar"] img,img[data-e2e="video-avatar"],[data-e2e="video-avatar"] img');
    let photo=[img?.currentSrc,img?.src,img?.getAttribute("data-src"),img?.getAttribute("data-original")]
      .find(url=>url?.startsWith("https://"));
    // Lazy avatars in detached views sometimes have only a placeholder. Use
    // just the matching public video's creator thumbnail, never the viewer.
    if (!photo) {
      try {
        const raw=document.getElementById("__UNIVERSAL_DATA_FOR_REHYDRATION__")?.textContent;
        const post=raw && JSON.parse(raw).__DEFAULT_SCOPE__?.["webapp.video-detail"]?.itemInfo?.itemStruct;
        if (post?.id===postId && "@"+post.author?.uniqueId===author)
          photo=post.author.avatarThumb || post.author.avatarMedium;
      } catch { /* Keep the initial when the page has not hydrated yet. */ }
    }
    const name = author;
    const caption = text(scope.querySelector('[data-e2e="video-desc"],[data-e2e="browse-video-desc"]'));
    return {name:name.slice(0,80),photo:typeof photo==="string" ? photo : "",caption:caption.slice(0,350)};
  }
  let bookmark="missing";
  function reaction(action, inspect=false) {
    let el, active, known = false;
    if (action === "follow") {
      const selector = '[data-e2e="feed-follow"],[data-e2e="feed-following"],[data-e2e="browse-follow"],[data-e2e="browse-follow-button"],[data-e2e="follow-button"]';
      el = one(buttons(selector,scope));
      if (!el || el.closest('[data-e2e="comment-list"]')) return wait();
      {
        const creator = expected.pathname.split("/")[1];
        const authors = all('[data-e2e="browse-username"],[data-e2e="browse-user-avatar"],a[href^="/@"]',scope);
        if (!authors.some(a => a.closest("a")?.pathname === "/"+creator || text(a).replace(/^@/,"") === creator.slice(1))) return wait();
      }
      const name = label(el) || text(el);
      active = el.dataset.e2e==="feed-following" || el.getAttribute("aria-pressed")==="true" || /^(Following|Friends|Requested|Unfollow)\b/i.test(name);
      known = /^Follow\b/i.test(name) || (el.dataset.e2e==="feed-follow" && !name);
    } else {
      const selector = (action === "like" ? '[data-e2e="browse-like-icon"],[data-e2e="like-icon"]'
          : '[data-e2e="browse-favorite-icon"],[data-e2e="favorite-icon"],[data-e2e="collect-icon"],[data-e2e="favourite-icon"],[data-e2e="bookmark-icon"]');
      el = one(buttons(selector,scope).filter(b=>!b.closest('[data-e2e="comment-list"]')));
      if (action==="save" && buttons(selector,scope).length>1) bookmark="multiple";
      if (!el && action==="save" && !buttons(selector,scope).length) {
        el=one(buttons('button[aria-label],[role="button"][aria-label]',scope)
          .filter(n=>!n.closest('[data-e2e="comment-list"],[role="dialog"]') &&
            /^(Add to favou?rites|Remove from favou?rites|Add to saved|Remove from saved)\b/i.test(label(n))));
      }
      if (!el) return wait();
      const name = label(el);
      const pressed = el.getAttribute("aria-pressed") || el.getAttribute("aria-checked");
      active = pressed === "true" || /^(Unlike|Remove (like|from favou?rites)|Undo like)\b/i.test(name);
      known = pressed === "false" || (action === "like" ? /^Like( this video)?$/i : /^(Add to favou?rites)$/i).test(name);
      if (action==="save") {
        const marker=el.matches(selector) ? el : el.querySelector(selector);
        const nodes=[el,marker,...all("[aria-label],[title],svg title",el)].filter(Boolean);
        const names=nodes.flatMap(n=>[label(n),n.getAttribute("title")||""]);
        const added=/remove (?:this (?:post|video) )?from (?:your )?(?:favou?rites?|saved)|unfavou?rite|^saved$|^favou?rited$/i;
        const add=/add (?:this (?:post|video) )?to (?:your )?(?:favou?rites?|saved)|^save (?:this )?video$|^save to favou?rites?$/i;
        if (names.some(n=>added.test(n)) || nodes.some(n=>n.matches('[aria-pressed="true"],[aria-checked="true"],[data-state="active"]'))) active=true;
        if (names.some(n=>add.test(n)) || nodes.some(n=>n.matches('[aria-pressed="false"],[aria-checked="false"]'))) known=true;
        // Some variants keep a generic label after a click and only update the bookmark's fill.
        const gold=all("svg,svg path",el).some(n=>/^rgb\(2[45]\d,\s*(?:19\d|2[0-3]\d),\s*[0-9]{1,2}\)$/.test(getComputedStyle(n).fill));
        if (gold) active=true;
      }
      if (!active && !known) {
        const svg = el.querySelector('svg');
        const fill = svg && getComputedStyle(svg.querySelector("path") || svg).fill;
        if (fill) {
          active = action === "like" ? /^rgb\(2[345]\d, [0-9]{1,2}, (\d\d|1[01]\d)\)$/.test(fill)
            : /^rgb\(2[45]\d, 2[0-4]\d, [0-9]{1,2}\)$/.test(fill);
          if (!known) known = ["rgb(22, 24, 35)","rgb(255, 255, 255)","rgb(0, 0, 0)"].includes(fill);
        }
      }
    }
    if (action==="save") {
      bookmark=active?"active":!ready(el)?"disabled":known?"available":"unlabelled";
      if (sent && !active) {
        const notices=all('[role="alert"],[role="status"],[data-e2e="toast"],[class*="Toast"]');
        if (notices.some(n=>/^(Failed to (add|save)|Couldn.t (add|save)|Unable to (add|save))/i.test(text(n))))
          return result("TikTok couldn’t save this video.");
        return {...state,diagnostic:"not_active"};
      }
    }
    if (inspect) return active ? "on" : known && ready(el) ? "off" : "unknown";
    if (active) {
      const description = action === "like" ? "Liked" : action === "save" ? "Favourited" : "Following";
      return result(sent ? description : "Already active · "+description);
    }
    if (sent || !known || !ready(el)) return action==="save" ? {...state,diagnostic:bookmark} : wait();
    // Let the signed-in state settle before any potentially toggling control.
    if (state.step!=="checked") return step("checked");
    el.click();
    return step("sent");
  }
  function comments() {
    const rows = all('[data-e2e^="comment-level-1"],[data-e2e="comment-text"],[data-e2e="comment-content"]').filter(n=>!n.closest('[data-e2e="comment-input"],[contenteditable="true"]'));
    if (!rows.length) {
      for (const card of all('[class*="DivCommentItemContainer"],[data-e2e="comment-item"]')) {
        const comment = card.querySelector('[class*="CommentText"],[class*="PCommentContent"],[class*="SpanCommentText"]');
        if (visible(comment)) rows.push(comment);
      }
    }
    const list = rows.filter(row=>!row.querySelector('[data-e2e^="comment-level-1"],[data-e2e="comment-text"],[data-e2e="comment-content"]')).map(row => {
      {
        // Only search inside this comment. Names can be on a sibling of the text wrapper.
        let author="";
        for(let card=row.parentElement, depth=0; card && depth<6; card=card.parentElement,depth++) {
          if(card.matches('[data-e2e="comment-list"],[class*="DivCommentList"],body,article') ||
              card.querySelectorAll('[data-e2e="comment-text"],[data-e2e="comment-level-1"]').length>1) break;
          const name=card.querySelector('[data-e2e^="comment-username"],[data-e2e="comment-user-name"],[data-e2e="comment-nickname"],[class*="CommentUserName"],[class*="CommentNickname"],[class*="PUserName"],[class*="SpanUserName"]');
          const link=[...card.querySelectorAll('a[href*="/@"]')].find(n=>!row.contains(n) && /^\/@[A-Za-z0-9_.]{1,32}\/?$/.test(n.pathname));
          author=text(name) || text(link) || link?.pathname.slice(1).replace(/\/$/,"") || "";
          if(author || card.matches('[data-e2e="comment-item"],[class*="DivCommentItemContainer"]')) break;
        }
        return {author:author.slice(0,50),body:text(row).slice(0,350)};
      }
    }).filter(r=>r.body);
    if (action === "comments" && list.length) {
      const offset=Number(value)||0;
      const batch=list.slice(offset,offset+12);
      const idle=state.length===list.length ? (state.idle||0)+1 : 0;
      if(batch.length===12 || idle>=7 || (!offset && batch.length && idle>=2)) {
        return {message:"Comments",comments:batch,next:offset+batch.length,more:batch.length===12};
      }
      const last=rows[rows.length-1];
      last.scrollIntoView?.({block:"start",behavior:"instant"});
      for(let scroller=last.parentElement;scroller;scroller=scroller.parentElement) {
        if(scroller.scrollHeight>scroller.clientHeight && /auto|scroll/.test(getComputedStyle(scroller).overflowY)) {
          scroller.scrollTop=scroller.scrollHeight;
          scroller.dispatchEvent(new Event("scroll"));
          break;
        }
      }
      window.dispatchEvent(new Event("scroll"));
      return {...state,step:"paging",length:list.length,idle};
    }
    if (action === "comments" && state.step==="start" && (state.settle || 0)<5)
      return {step:"start",settle:(state.settle||0)+1};
    if (sent) {
      if (all('[role="alert"],[role="status"]')
        .some(n=>/^Comment (posted|added|sent)\b/i.test(text(n)))) return result("Comment posted");
      if (list.filter(c=>c.body===clean(value)).length > state.count) return result("Comment visible");
      return wait();
    }
    const selector = '[data-e2e="comment-input"] [contenteditable="true"],[data-e2e="comment-input"][contenteditable="true"],textarea[data-e2e="comment-input"]';
    const edit = one(all(selector));
    if (!rows.length && action === "comments") {
      const tab = one(all('[role="tab"],[data-e2e="comment-tab"],[data-e2e="comments-tab"],[class*="CommentTab"]').filter(n=>/^Comments?\b/i.test(text(n))));
      if (ready(tab) && tab.getAttribute("aria-selected")!=="true" && !state.tab) {
        tab.click();
        return {step:"opened",tab:true};
      }
      const pane = document.querySelector('[data-e2e="comment-list"],[class*="DivCommentList"],[class*="DivCommentContainer"]');
      if (pane && !state.scrolled) {
        pane.scrollIntoView?.({block:"center"});
        pane.scrollBy?.(0,60);
        window.dispatchEvent(new Event("scroll"));
        return {...state,scrolled:true};
      }
    }
    if (state.step === "start") {
      if ((!edit || (action==="comments" && !state.scrolled)) && !rows.length) {
        const open = one(buttons('[data-e2e="browse-comment-icon"],[data-e2e="comment-icon"]',scope));
        if (ready(open)) { open.click(); return {...state,step:"opened"}; }
      }
    }
    if (action === "comments") return wait();
    if (!edit) {
      const placeholder = one(all('button[aria-label^="Add a comment"]'));
      if (ready(placeholder) && ["start","opened"].includes(state.step)) {
        placeholder.click();
        return step("editing");
      }
      return wait();
    }
    const draft = () => edit.isContentEditable ? edit.innerText.trim() : (edit.value || "").trim();
    if (state.step !== "draft") {
      if (draft()) return result("Existing draft · no change");
      edit.focus();
      if (edit.isContentEditable) {
        if (!document.execCommand("insertText",false,value)) return result("Editor unavailable");
      } else {
        Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,"value").set.call(edit,value);
        edit.dispatchEvent(new Event("input",{bubbles:true}));
      }
      return step("draft");
    }
    if (draft() !== value) return result("Draft mismatch · not posted");
    const post = one(buttons('[data-e2e="comment-post"]'));
    if (!ready(post) || !/^(Comment|Post)$/i.test(text(post) || label(post))) return wait();
    const count = list.filter(c=>c.body===clean(value)).length;
    post.click();
    return {step:"sent",count};
  }
  // TikTok's own per-video share menu. No chat editor or link fallback.
  function quickShare() {
    if (sent || state.step==="confirming") {
      const alerts=all('[role="alert"],[role="status"],[data-e2e="toast"],[class*="Toast"]');
      if (alerts.some(n=>/^(Couldn.t send|Failed to send|Message not sent|Couldn.t share|Unable to share)\b/i.test(text(n))))
        return result("TikTok couldn’t share this video.");
      if (alerts.some(n=>/^(Message sent|Sent successfully|Video sent|Sent to .+|Shared successfully|Shared with .+|Video shared)[.!]?$/i.test(text(n))))
        return result("TikTok reports sent");
      if (sent) {
        if ((state.checks||0)>=12) return result("Share unverified. Check TikTok before retrying.");
        return {step:"submitted",checks:(state.checks||0)+1,
          diagnostic:all('[data-e2e="share-group"]').length?"sheet_open":"sheet_closed"};
      }
    }
    const groups=all('[data-e2e="share-group"]');
    const sheet=one(groups);
    if (!sheet) {
      if (state.step==="confirming") {
        if (state.checks>=8) return result("Share unverified. Check TikTok before retrying.");
        return {...state,checks:state.checks+1,diagnostic:all('[role="dialog"]').length?"dialog":"sheet_closed"};
      }
      if (groups.length || state.step!=="start") return wait();
      const icon=one(buttons('[data-e2e="share-icon"],[data-e2e="browse-share-icon"],[aria-label="Share"]',scope));
      if (!ready(icon)) return wait();
      icon.click();
      return step("sharing");
    }
    const choices=[];
    for (const avatar of all('[data-e2e="share-avatar"]',sheet)) {
      const tile=avatar.parentElement?.closest('[data-e2e^="share-"]');
      if (!tile || tile===sheet || !sheet.contains(tile) || !ready(tile) ||
          tile.querySelectorAll('[data-e2e="share-avatar"]').length!==1 ||
          tile.closest('a[href], [aria-disabled="true"]')) continue;
      const marker=tile.dataset.e2e;
      if (!/^share-[\w.]{1,64}$/.test(marker) ||
          /^share-(group|repost|copy|embed|whatsapp|telegram|facebook|twitter|linkedin|email|reddit|pinterest|avatar)$/.test(marker)) continue;
      const name=text(tile.querySelector("p")).replace(/[\u0000-\u001f\u202a-\u202e\u2066-\u2069]/g,"").trim();
      const image=avatar.matches("img") ? avatar : avatar.querySelector("img");
      const photo=image?.currentSrc || image?.src || "";
      if (!name || name.length>80 || !photo.startsWith("https://")) continue;
      let path;
      try { path=new URL(photo).pathname.split("~")[0]; } catch { continue; }
      if (!path || path.length>512 || /default[-_]avatar/i.test(path)) continue;
      const identity=JSON.stringify([marker,name,path]);
      choices.push({tile,person:{identity,name,photo}});
    }
    const unique=choices.filter(c=>choices.filter(d=>d.person.identity===c.person.identity).length===1);
    if (!unique.length) return wait();
    if (!["choose","confirming"].includes(state.step)) {
      if (unique.length<6 && (state.waits||0)<4) return {step:"sharing",waits:(state.waits||0)+1};
      const limit=action==="recents" ? 12 : 40;
      return {message:"Send to",peers:unique.slice(0,limit).map(c=>c.person)};
    }
    if (action!=="share" || !state.peer) return result("Choose a recipient first.");
    const target=one(unique.filter(c=>c.person.identity===state.peer));
    if (!target || !ready(target.tile) || !target.tile.isConnected)
      return result("Recipient changed. Refresh status.");
    const picker=sheet.closest('[role="dialog"],[data-e2e="share-modal"]') || sheet;
    const selected=all('input:checked,[aria-checked="true"],[aria-selected="true"],[aria-pressed="true"],[data-selected="true"]',picker);
    const hasDraft=all('input[type="text"],textarea,[contenteditable="true"]',picker)
      .some(n=>clean(n.value || n.innerText || n.textContent));
    const sendButtons=[...new Set(all('button,[role="button"],[data-e2e*="send"],[tabindex],div,span',picker)
      .filter(n=>!n.closest('a[href],[data-e2e="share-avatar"],[contenteditable="true"]') &&
        !choices.some(c=>c.tile.contains(n)) && /^(Send|Send video)(?:\s*\(1\))?$/i.test(label(n)) &&
        (n.matches('button,[role="button"],[data-e2e*="send"]') || !n.children.length))
      .map(n=>n.closest('button,[role="button"],[data-e2e*="send"]')||n))];
    if (state.step==="choose") {
      if (hasDraft || selected.length || sendButtons.some(ready))
        return result("Check selection · not sent");
      // Selecting one suggestion can reveal a separate Send footer. Never reselect it.
      target.tile.click();
      return {step:"confirming",peer:state.peer,checks:0};
    }
    if (hasDraft || selected.some(el=>!target.tile.contains(el) && !el.contains(target.tile)) ||
        sendButtons.length>1) return result("Check selection · not sent");
    const submit=one(sendButtons);
    if (!ready(submit)) {
      if (state.checks>=10) return result("Send unavailable. Check TikTok.");
      return {...state,checks:state.checks+1,diagnostic:submit?"disabled":"sheet_open"};
    }
    // Recheck the same video, tile and selection after the sheet has settled.
    if (!state.settled) return {...state,settled:true,diagnostic:"send_visible"};
    submit.click();
    return step("submitted");
  }
  function send() {
    // Never click a quick-send avatar. Require a chooser with an explicit
    // selection state and a separate Send button for this single recipient.
    if (sent) {
      return all('[role="alert"],[role="status"],[data-e2e="toast"]').some(n=>/^(Message sent|Sent to @?[a-zA-Z0-9_.]+|Shared successfully)$/i.test(text(n)))
        ? result("TikTok reports sent") : wait();
    }
    if (state.step === "start") {
      const share = one(buttons('[data-e2e="browse-share-icon"],[data-e2e="share-icon"],button[aria-label="Share"]',scope));
      if (!ready(share)) return wait();
      share.click();
      return step("sharing");
    }
    const dialog = one(all('[role="dialog"],[data-e2e="share-modal"]').filter(n=>n.querySelector('[type="checkbox"],[role="checkbox"],[role="option"],input[placeholder*="Search"]')));
    if (!dialog) {
      if (state.step === "sharing") {
        const open = one(all('[role="menuitem"],[data-e2e="share-message"],button').filter(n=>/^(Direct message|Send to friends|Messages)$/i.test(label(n))));
        if (ready(open)) { open.click(); return step("picker"); }
      }
      return wait();
    }
    const search = one(all('input[type="search"],input[placeholder*="Search"]',dialog));
    if (search && ["sharing","picker"].includes(state.step)) {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(search,value);
      search.dispatchEvent(new Event("input",{bubbles:true}));
      return step("search");
    }
    const choices = all('[role="option"][aria-selected],[role="checkbox"][aria-checked],input[type="checkbox"]',dialog);
    const selected = choices.filter(n=>n.checked || n.getAttribute("aria-selected")==="true" || n.getAttribute("aria-checked")==="true");
    const recipient = one(choices.filter(n=>{
      const row = n.closest('label,[role="option"],[data-e2e="share-user"],li') || n;
      const handles = new Set((text(row)+" "+label(n)).match(/@[a-zA-Z0-9_.]+/g) || []);
      return handles.size===1 && handles.has("@"+value);
    }));
    if (!ready(recipient)) return wait();
    if (state.step !== "selected") {
      if (selected.length) return result("Check selection · not sent");
      recipient.click();
      return step("selected");
    }
    const submit = exact(/^Send(?:\s*\(1\))?$/i,dialog);
    if (selected.length!==1 || selected[0]!==recipient || !ready(submit)) return wait();
    if (all('textarea,[contenteditable="true"]',dialog).some(n=>clean(n.value || n.innerText))) return result("Existing draft · not sent");
    submit.click();
    return step("sent");
  }
  if (action==="comments" || action==="post") return comments();
  if ((action==="recents" || action==="share")) return quickShare();
  if (action==="send") return send();
  if (action==="status") {
    const flags = {};
    for (const type of ["like","save","follow"]) {
      const value=reaction(type,true);
      flags[type]=typeof value==="string" ? value : "unknown";
    }
    // A skeleton can appear several seconds before the favourite button is hydrated.
    const rounds=flags.save==="unknown" ? 28 : 5;
    if ((state.round || 0)<rounds && Object.values(flags).includes("unknown"))
      return {step:"status",round:(state.round || 0)+1,diagnostic:bookmark};
    return {message:"Status",flags,creator:profile(),diagnostic:bookmark};
  }
  if (["like","save","follow"].includes(action)) return reaction(action);
  return result("Action unavailable");
}
