const {test} = require("node:test");
const assert = require("node:assert/strict");
const {JSDOM} = require("jsdom");
const source = require("fs").readFileSync(require("path").join(__dirname,"../../../../companion/extension/home.js"),"utf8");
const first = "1234567890123456789";
const second = "2234567890123456789";

function feed() {
  const {window} = new JSDOM(`<main>
    <section>
      <article><div id="xgwrapper-${first}"></div></article>
      <article><div id="xgwrapper-${second}"></div></article>
    </section>
    <div id="panel">
      <a href="/@example" style="display:none"><span data-e2e="video-author-avatar"></span></a>
      <a href="/@example" id="name">Example</a>
      <span data-e2e="video-desc"></span>
    </div>
  </main>`,{url:"https://www.tiktok.com/foryou",runScripts:"outside-only"});
  const doc = window.document;
  const cards = doc.querySelectorAll("article");
  const layout = offset => cards.forEach((card,i) => {
    card.getBoundingClientRect = () => ({top:(i-offset)*window.innerHeight,bottom:(i+1-offset)*window.innerHeight});
  });
  layout(0);
  window.HTMLElement.prototype.getClientRects = function() { return this.style.display==="none" ? [] : [{}]; };
  const read = window.eval("(()=>{"+source+"\nreturn collectFyp})()");
  return {doc,layout,read,cards};
}

test("Shared byline follows only the active video, including a hidden avatar with a visible byline",()=>{
  const {doc,layout,read} = feed();
  assert.equal(read().length,1);
  assert.equal(read()[0].url,"https://www.tiktok.com/@example/video/"+first);
  layout(0.5);
  assert.equal(read().length,0);
  layout(1);
  doc.querySelectorAll("a").forEach(a=>a.href="/@next");
  assert.equal(read()[0].url,"https://www.tiktok.com/@next/video/"+second);
});

test("Ambiguous or mismatched bylines, other domains and private posts are ignored",()=>{
  for (const change of [
    d=>d.querySelector("#name").href="/@different",
    d=>d.querySelector("#name").style.display="none",
    d=>d.querySelectorAll("a").forEach(a=>a.href="https://example.com/@wrong"),
    d=>d.querySelector("#panel").insertAdjacentHTML("beforeend",'<span data-e2e="video-author-avatar"></span>'),
    d=>d.querySelector("article").setAttribute("aria-label","Private"),
    d=>d.querySelector("article").setAttribute("hidden","")
  ]) {
    const {doc,read} = feed();
    change(doc);
    assert.equal(read().length,0);
  }
});

test("Per-card post links or author plus player take precedence over a page-wide byline",()=>{
  const {cards,read} = feed();
  cards[0].innerHTML='<a href="/@original/video/'+first+'">First</a>';
  cards[1].insertAdjacentHTML("beforeend",'<a href="/@another">Second</a>');
  assert.equal(read().length,2);
  assert.equal(read()[0].url,"https://www.tiktok.com/@original/video/"+first);
  assert.equal(read()[1].url,"https://www.tiktok.com/@another/video/"+second);
});
