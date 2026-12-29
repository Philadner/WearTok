const test=require("node:test");
const assert=require("node:assert/strict");
const {JSDOM}=require("jsdom");
const js=require("fs").readFileSync(require("path").join(__dirname,"../../main/assets/social.js"),"utf8");
const url="https://www.tiktok.com/@example/video/1234567890123456789";

function fixture() {
  const window=new JSDOM('<article><div id="video-container-1234567890123456789"></div><div data-e2e="share-icon"></div></article>',{url,runScripts:"outside-only"}).window;
  window.HTMLElement.prototype.getClientRects=()=>[{}];
  const doc=window.document;
  const poll=window.eval("("+js+")");
  const clicked=[];
  const tile=i=>'<div data-e2e="share-person_'+i+'"><div><div><div data-e2e="share-avatar"><img src="https://p16.tiktokcdn.com/av'+i+'~small.jpg?expires=1"></div></div><p>Person '+i+'</p></div></div>';
  const icon=doc.querySelector('[data-e2e="share-icon"]');
  icon.onclick=()=>{
    clicked.push("open");
    doc.body.insertAdjacentHTML("beforeend",'<div data-e2e="share-group">'+Array.from({length:15},(_,i)=>tile(i)).join("")+'<div data-e2e="share-copy">Copy link</div></div>');
  };
  doc.addEventListener("click",e=>{ if(e.target!==icon) clicked.push(e.target.dataset.e2e); });
  const tick=(action,state={step:"start"})=>poll({url,action},state);
  const open=()=>tick("recents",tick("recents"));
  return {doc,tick,open,clicked,tile};
}

test("Opening Share reads only the first twelve people and never picks one",()=>{
  const {open,clicked,tick}=fixture();
  const response=open();
  assert.equal(response.peers.length,12);
  assert.equal(response.peers[11].name,"Person 11");
  assert.ok(!JSON.stringify(response).includes("Copy link"));
  tick("recents",{step:"choose",peer:response.peers[1].identity});
  assert.deepEqual(clicked,["open"]);
});

test("The selected native tile is matched again even if the order changes",()=>{
  const {open,tick,doc,clicked}=fixture();
  const peer=open().peers[1].identity;
  const row=doc.querySelector('[data-e2e="share-person_1"]');
  row.parentElement.append(row);
  row.querySelector("img").src="https://p16.tiktokcdn.com/av1~large.jpg?expires=99";
  assert.ok(tick("share").peers.some(p=>p.identity===peer));
  let state=tick("share",{step:"choose",peer});
  assert.equal(state.step,"confirming");
  row.parentElement.remove();
  for(let i=0;i<10&&!state.message;i++) state=tick("share",state);
  assert.match(state.message,/unverified/);
  assert.deepEqual(clicked,["open","share-person_1"]);
});

test("No selection on a changed, duplicate or unavailable contact or wrong video",()=>{
  for(const mode of ["name","photo","marker","missing","duplicate","disabled","another","wrong"]) {
    const {open,tick,doc,clicked,tile}=fixture();
    const peer=open().peers[1].identity;
    const target=doc.querySelector('[data-e2e="share-person_1"]');
    if(mode==="name") target.querySelector("p").textContent="Changed";
    if(mode==="photo") target.querySelector("img").src="https://p16.tiktokcdn.com/other";
    if(mode==="marker") target.dataset.e2e="share-another";
    if(mode==="missing") target.remove();
    if(mode==="duplicate") target.insertAdjacentHTML("afterend",tile(1));
    if(mode==="disabled") target.setAttribute("aria-disabled","true");
    if(mode==="another") target.insertAdjacentHTML("afterend",'<input type="checkbox" checked>');
    if(mode==="wrong") doc.querySelector("article div").id="video-container-2234567890123456789";
    tick("share",{step:"choose",peer});
    assert.deepEqual(clicked,["open"],mode);
  }
});

test("TikTok confirmation, failure and missing confirmation are different outcomes",()=>{
  for (const [notice,expected] of [["Message sent",/reports sent/],["Failed to send",/couldn’t share/]]) {
    const {open,tick,doc,clicked}=fixture();
    const peer=open().peers[3].identity;
    const state=tick("share",{step:"choose",peer});
    doc.body.insertAdjacentHTML("beforeend",'<div role="status">'+notice+'</div>');
    assert.match(tick("share",state).message,expected);
    assert.deepEqual(clicked,["open","share-person_3"]);
  }
});

test("Selecting a tile opens a footer, then presses Send exactly once for the same person",()=>{
  for(const mode of ["button","footer","role","wrong","draft","multiple","removed","disabled","changed","replaced"]) {
    const {open,tick,doc,clicked}=fixture();
    const peer=open().peers[1].identity;
    const row=doc.querySelector('[data-e2e="share-person_1"]');
    const sheet=row.parentElement;
    row.onclick=()=>{
      if(mode==="removed") row.remove();
      if(mode==="wrong") sheet.children[3].setAttribute("aria-selected","true");
      else if(mode!=="footer") row.setAttribute("aria-selected","true");
      if(mode==="draft") sheet.insertAdjacentHTML("beforeend","<textarea>something</textarea>");
      const tag=mode==="footer"?"div":"button";
      sheet.insertAdjacentHTML("beforeend",'<'+tag+' data-e2e="share-send">Send</'+tag+'>');
      const button=sheet.lastElementChild;
      if(mode==="disabled") button.disabled=true;
      if(mode==="multiple") sheet.append(button.cloneNode(true));
      if(mode==="role") button.textContent="Send (1)";
    };
    let state=tick("share",{step:"choose",peer});
    assert.equal(state.step,"confirming");
    state=tick("share",state);
    if(mode==="changed") row.querySelector("p").textContent="Wrong recipient";
    if(mode==="replaced") doc.querySelector("article div").id="video-container-9999999999999999999";
    for(let i=0;i<16&&!state.message;i++) state=tick("share",state);
    const expected=["open","share-person_1"];
    if (["button","footer","role"].includes(mode)) expected.push("share-send");
    assert.deepEqual(clicked,expected,mode);
  }
});
test("Refuse an already selected recipient before clicking a quick share tile",()=>{
  const {open,tick,doc,clicked}=fixture();
  const peer=open().peers[1].identity;
  doc.querySelector('[data-e2e="share-group"]').insertAdjacentHTML("beforeend","<button>Send</button>");
  tick("share",{step:"choose",peer});
  assert.deepEqual(clicked,["open"]);
});
