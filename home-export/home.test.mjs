import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {test} from "node:test";
import vm from "node:vm";

const read = name => readFileSync(new URL(name, import.meta.url), "utf8");
const context = vm.createContext({URL});
vm.runInContext(read("../companion/extension/home.js"), context);
const {collectFyp, formatFyp} = context;
const tiktok = "https://www.tiktok.com/foryou";
const doc = (...cards) => ({querySelectorAll: () => cards});
const card = (href, text, hidden = false) => ({
  closest: () => null,
  querySelector: selector => selector.includes("Private") ? null : {
    getClientRects: () => hidden ? [] : [1], innerText: text
  },
  querySelectorAll: () => [{getAttribute: () => href}]
});

test("extractors work as standalone functions only on matching feed pages", () => {
  const run = fn => vm.runInNewContext("(" + fn.toString() + ")", {URL});
  assert.equal(run(collectFyp)(doc(), tiktok).length, 0);
  assert.throws(() => collectFyp(doc(), "https://www.tiktok.com/messages"));
});

test("TikTok exports explicit video links and limits batch size and Unicode title length", () => {
  const results = collectFyp(doc(
    card("/@abc/photo/1234567890123456789", "Photo"),
    card("/@abc/video/1234567890123456789?lang=en", "🚀".repeat(125)),
    card("/@abc/video/1234567890123456789", "Duplicate")
  ), tiktok);
  assert.equal(formatFyp(results), "WEARTOK_FYP_V1\nhttps://www.tiktok.com/@abc/video/1234567890123456789 " + "🚀".repeat(120));
  const many = Array.from({length: 45}, (_, i) => card("/@person/video/123456789012345" + i, "Text"));
  assert.equal(collectFyp(doc(...many), tiktok).length, 40);
});

test("packaged bookmark runs and exits on an unsupported website", () => {
  const address = read("setup.html").match(/href="javascript:([^"]+)"/)[1];
  const location = new URL("https://example.com/");
  let notice;
  vm.runInNewContext(decodeURIComponent(address), {URL, document: doc(), location, alert: msg => notice = msg});
  assert.match(notice, /TikTok For You/);
});

test("TikTok reads creator/player pairs and only public For You video metadata", () => {
  const c = card("/@example", "First");
  c.getAttribute = key => key === "data-video-id" ? "2000000000000000" : null;
  const page = doc(c);
  const post = {video:{},author:{uniqueId:"other"},id:"3000000000000000",desc:"Second"};
  const blocked = ["isAd","privateItem","forFriend","secret","takeDown","imagePost"].map((key,i) =>
    ({...post, id:"400000000000000"+i, [key]:true}));
  page.getElementById = () => ({textContent:JSON.stringify({__DEFAULT_SCOPE__:{
    "webapp.foryou.video":{statusCode:0,itemList:[post,...blocked]},
    "webapp.other":{itemList:[{...post,id:"9000000000000000"}]}
  }})});
  const result = collectFyp(page,tiktok);
  assert.equal(result.length,2);
  assert.equal(result[0].url,"https://www.tiktok.com/@example/video/2000000000000000");
  assert.equal(result[1].title,"Second");
  assert.throws(() => collectFyp(page, "https://www.tiktok.com/login"));
});
