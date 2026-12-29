const test = require("node:test");
const assert = require("node:assert/strict");
const {JSDOM} = require("jsdom");
const source = require("fs").readFileSync(require("path").join(__dirname,"../../main/assets/social.js"),"utf8");
const tt = "https://www.tiktok.com/@example/video/1234567890123456789";

function page(html,action,value="",url=tt) {
  const window = new JSDOM("<!DOCTYPE html><body>"+html,{url,runScripts:"outside-only"}).window;
  const {document}=window;
  window.HTMLElement.prototype.getClientRects = function() { return this.style.display==="none" ? [] : [{}]; };
  const poll = window.eval("("+source+")");
  let state={step:"start"};
  return {document, call() { state=poll({url,action,value},state); return state; }};
}

test("Like and favourite are positive actions and do not toggle off",()=>{
  for(const [url,action,selector] of [[tt,"like","browse-like-icon"],[tt,"save","favorite-icon"]]) {
    const make=()=>page('<button data-e2e="'+selector+'" aria-label="Like this video" aria-pressed="false">Like</button>',action,"",url);
    const p=make(), b=p.document.querySelector("button");
    let count=0;
    b.onclick=()=>{ count++; b.setAttribute("aria-pressed","true"); };
    assert.equal(p.call().step,"checked");
    assert.equal(p.call().step,"sent");
    assert.match(p.call().message,/Liked|Favourited/);
    assert.equal(count,1);
    const done=make(), old=done.document.querySelector("button");
    old.setAttribute("aria-pressed","true"); old.onclick=()=>count++;
    assert.match(done.call().message,/Already/);
    assert.equal(count,1);
  }
});

test("No double submission even if website never responds",()=>{
  const p=page('<button data-e2e="like-icon" aria-pressed="false">Like</button>',"like");
  let count=0;
  p.document.querySelector("button").onclick=()=>count++;
  for(let i=0;i<30;i++) p.call();
  assert.equal(count,1);
});

test("Wrong post, wrong creator, ambiguous or unknown controls fail closed",()=>{
  for(const html of [
    '<link rel="canonical" href="'+tt+'0"><button data-e2e="like-icon">Like</button>',
    '<button data-e2e="like-icon">Like</button>'.repeat(2),
    '<button data-e2e="like-icon">21</button>',
    '<button data-e2e="like-icon" disabled>Like</button>',
    '<aside><button data-e2e="like-icon">Like</button></aside>']) {
    const p=page(html,"like");
    let count=0;
    p.document.addEventListener("click",()=>count++);
    p.call(); assert.equal(count,0);
  }
  const p=page('<a href="/@other" data-e2e="browse-username">other</a><button data-e2e="browse-follow">Follow</button>',"follow");
  let count=0;
  p.document.addEventListener("click",()=>count++);
  p.call(); assert.equal(count,0);
});
test("Comments return only the displayed text and author",()=>{
  const p=page('<div><b data-e2e="comment-username-1">Ali</b><span data-e2e="comment-level-1">Hello</span></div>',"comments");
  let result=p.call();
  for(let i=0;i<10&&!result.message;i++) result=p.call();
  assert.equal(result.comments[0].author,"Ali");
  assert.equal(result.comments[0].body,"Hello");
});
test("A comment must match the reviewed text before clicking Post",()=>{
  for(const change of [false,true]) {
    const p=page('<textarea data-e2e="comment-input"></textarea><button data-e2e="comment-post">Post</button>',"post","test <3");
    let count=0;
    p.document.querySelector("button").onclick=()=>{
      count++;
      p.document.body.insertAdjacentHTML("beforeend",'<div role="alert">Comment posted</div>');
    };
    assert.equal(p.call().step,"draft");
    if(change) p.document.querySelector("textarea").value="wrong";
    const r=p.call();
    if(change) assert.match(r.message,/mismatch/);
    else assert.equal(p.call().message,"Comment posted");
    assert.equal(count,change ? 0 : 1);
  }
});

test("DM needs an exact single recipient and separate Send",()=>{
  for (const handle of ["right","right2","unrelated"]) {
    const p=page('<button aria-label="Share">Share</button><div role="dialog"><label>@'+handle+
      '<input type="checkbox"></label><button id="send">Send</button></div>',"send","right");
    let count=0;
    p.document.querySelector("#send").onclick=()=>count++;
    for(let i=0;i<8;i++) p.call();
    assert.equal(count,handle==="right" ? 1 : 0);
  }
});
test("No DM on an existing selection or an instant-send shortcut",()=>{
  const p=page('<button aria-label="Share">Share</button><div role="dialog"><button id="avatar">@right</button><label>@other<input type="checkbox" checked></label><label>@right<input type="checkbox"></label><button id="send">Send</button></div>',"send","right");
  let count=0;
  p.document.querySelector('[role="dialog"]').onclick=()=>count++;
  p.call();p.call();
  assert.equal(count,0);
});

const exampleCard = contents => '<article><div id="video-container-1234567890123456789"></div><a href="/@example">example</a>'+contents+'</article>';
const unrelated = '<article><div id="video-container-1234567890123456700"></div><button data-e2e="comment-icon"></button><button data-e2e="like-icon" aria-pressed="false"></button></article>';
test("The current post reports three existing reactions without modifying any",()=>{
  const html=unrelated+exampleCard('<button data-e2e="like-icon" aria-pressed="true"></button><button data-e2e="favorite-icon" aria-label="Remove from Favorites"></button><button data-e2e="feed-following"></button>');
  for (const action of ["status","like","save","follow"]) {
    const p=page(html,action);
    let clicks=0;
    p.document.addEventListener("click",()=>clicks++);
    const r=p.call();
    if(action==="status") assert.deepEqual({...r.flags},{like:"on",save:"on",follow:"on"});
    else assert.match(r.message,/Already active/);
    assert.equal(clicks,0);
  }
});
test("A late activation is respected before an intended positive action",()=>{
  const p=page(exampleCard('<button data-e2e="feed-follow"></button>'),"follow");
  let clicks=0;
  p.document.addEventListener("click",()=>clicks++);
  assert.equal(p.call().step,"checked");
  p.document.querySelector("button").setAttribute("aria-pressed","true");
  assert.match(p.call().message,/Already active/);
  assert.equal(clicks,0);
});
test("Only the requested video opens comments in a feed of articles",()=>{
  const p=page(unrelated+exampleCard('<button id="open" data-e2e="comment-icon"></button>'),"comments");
  const clicked=[];
  p.document.addEventListener("click",e=>{
    clicked.push(e.target.id);
    p.document.body.insertAdjacentHTML("beforeend",'<div><span data-e2e="comment-text">Public comment</span></div>');
  });
  let r=p.call();
  for(let i=0;i<10&&!r.message;i++) r=p.call();
  assert.deepEqual(clicked,["open"]);
  assert.equal(r.comments[0].body,"Public comment");
});

test("Comment pagination scrolls a lazy list and pairs each nickname with just its own text",()=>{
  const row=i=>'<div data-e2e="comment-item"><a href="/@writer'+i+'">Writer '+i+'</a><div><span data-e2e="comment-text">Text '+i+'</span></div></div>';
  const pageOf=n=>Array.from({length:12},(_,i)=>row(i+n)).join("");
  const p=page('<div data-e2e="comment-list">'+pageOf(0)+'</div>',"comments","12");
  const last=p.document.querySelectorAll('[data-e2e="comment-text"]')[11];
  last.scrollIntoView=()=>last.parentNode.parentNode.insertAdjacentHTML("afterend",pageOf(12));
  assert.equal(p.call().step,"paging");
  const next=p.call();
  assert.equal(next.comments.length,12);
  assert.equal(next.comments[0].author,"Writer 12");
  assert.equal(next.comments[11].body,"Text 23");
  assert.equal(next.next,24);
  assert.equal(next.more,true);
  const end=page(pageOf(0),"comments","12");
  let r=end.call();
  for(let i=0;i<10&&!r.message;i++) r=end.call();
  assert.equal(r.comments.length,0);
  assert.equal(r.more,false);
});

test("Status waits for the delayed UK bookmark control on the current post",()=>{
  const p=page(exampleCard('<button data-e2e="like-icon" aria-pressed="false"></button><button data-e2e="feed-follow"></button>'),"status");
  for(let i=0;i<14;i++) assert.equal(p.call().step,"status");
  p.document.querySelector('article').insertAdjacentHTML('beforeend','<div data-e2e="favorite-icon" role="button" aria-label="Add to Favourites"></div>');
  assert.equal(p.call().flags.save,"off");
});

test("Favourites click once, accept either spelling, and never remove a bookmark",()=>{
  for(const [html,active] of [
    ['<div role="button" data-e2e="favorite-icon" aria-label="Add to Favourites"></div>',false],
    ['<button><span data-e2e="favorite-icon" aria-label="Add to Favorites"></span></button>',false],
    ['<button aria-label="Add to Favourites"></button>',false],
    ['<button aria-pressed="false"><span data-e2e="bookmark-icon" aria-label="Remove from Favorites"></span></button>',true],
    ['<div role="button" data-e2e="favorite-icon" aria-label="Remove from Favourites"></div>',true]
  ]) {
    const p=page(exampleCard(html),"save");
    let clicks=0;
    p.document.addEventListener("click",e=>{clicks++;e.target.setAttribute("aria-label","Remove from Favourites");});
    let r=p.call();
    for(let i=0;i<6&&!r.message;i++) r=p.call();
    assert.match(r.message,/Favourited/);
    assert.equal(clicks,active?0:1);
  }
});

test("The bookmark reads nested accessible names, including an activated icon with a stale parent",()=>{
  for(const [name,expected] of [["Add this video to your Favourites","off"],["Remove this video from your Favourites","on"]]) {
    const p=page(exampleCard('<div role="button" data-e2e="favorite-icon"><span aria-label="'+name+'"></span></div>'),"status");
    let r=p.call();
    for(let i=0;i<30&&!r.message;i++) r=p.call();
    assert.equal(r.flags.save,expected);
  }
});
test("A failed favourite stays unverified and never toggles twice",()=>{
  const p=page(exampleCard('<div role="button" data-e2e="favorite-icon" aria-label="Add to Favourites"></div>'),"save");
  let clicks=0;
  p.document.addEventListener("click",()=>clicks++);
  p.call();p.call();
  for(let i=0;i<10;i++) assert.equal(p.call().diagnostic,"not_active");
  assert.equal(clicks,1);
});

test("Creator photo uses the matching video author when the avatar is lazy",()=>{
  const read=html=>{
    const p=page(html,"status");
    let r;
    for(let i=0;i<30 && !r?.creator;i++) r=p.call();
    return r.creator.photo;
  };
  const url="https://p16.tiktokcdn.com/author.jpg";
  assert.equal(read('<a href="/@example/"><img src="data:," data-src="'+url+'"></a>'),url);
  const seed=id=>'<script id="__UNIVERSAL_DATA_FOR_REHYDRATION__">'+JSON.stringify({
    __DEFAULT_SCOPE__:{"webapp.video-detail":{itemInfo:{itemStruct:{id,author:{uniqueId:"example",avatarThumb:url}}}}}
  })+'</script>';
  assert.equal(read(seed("1234567890123456789")),url);
  assert.equal(read(seed("1234567890123456780")),"");
});
