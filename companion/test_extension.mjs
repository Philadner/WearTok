// Browser-independent checks for the extension's tab binding and control routing.
// Run with node --test test_extension.mjs. No Chrome profile or signed-in pages touched.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import vm from "node:vm";

const script = file => readFileSync(new URL("extension/" + file, import.meta.url), "utf8");

function browser() {
  const events = {}, storage = {}, calls = [];
  const extensionEvent = name => ({ addListener(fn) { events[name] = fn; } });
  const chrome = {
    action: {onClicked: extensionEvent("clicked"), setBadgeText: async ({text}) => calls.push(text)},
    runtime: {onMessage: extensionEvent("message")},
    tabs: {
      onRemoved: extensionEvent("removed"),
      query: async () => [{id: 10, url: "http://127.0.0.1:18762/" + "a".repeat(32) + "/"}],
      sendMessage: async (_, message) => typeof message.linked === "boolean",
      update: async () => {},
    },
    storage: {session: {
      get: async () => storage,
      set: async data => Object.assign(storage, data),
      remove: async key => delete storage[key]
    }},
    scripting: {executeScript: async options => calls.push(options)},
  };
  const sandbox = vm.createContext({chrome, URL});
  sandbox.importScripts = filename => vm.runInContext(script(filename), sandbox);
  vm.runInContext(script("controls.js"), sandbox);
  return {chrome, sandbox, events, storage, calls};
}

test("only an explicitly linked video tab accepts commands from the companion page", async () => {
  const {events, calls, storage} = browser();
  await events.clicked({id: 3, url: "https://www.tiktok.com.example.org/"});
  assert.equal(storage.binding, undefined);
  await events.clicked({id: 4, url: "https://www.tiktok.com/foryou"});
  assert.equal(storage.binding.target, 4);
  await events.message({command: "next"}, {tab: {id: 12}});
  await events.message({command: "unsupported"}, {tab: {id: 10}});
  assert.equal(calls.at(-1), "ON");
  await events.message({command: "next"}, {tab: {id: 10}});
  assert.equal(calls.at(-1).target.tabId, 4);
  assert.equal(calls.at(-1).args[0], "next");
  await events.removed(4);
  assert.equal(storage.binding, undefined);
});

test("TikTok next/previous target neighboring cards and toggle affects the largest video", () => {
  const {sandbox} = browser();
  const actions = [];
  const current = {paused: false, pause: () => actions.push("pause"),
    getBoundingClientRect: () => ({left: 0, top: 0, right: 320, bottom: 480})};
  const cards = [0,1,2].map(index => ({
    getClientRects: () => [1], contains: video => index === 1 && video === current,
    querySelector: () => ({}), scrollIntoView: () => actions.push(index)
  }));
  Object.assign(sandbox, {
    innerWidth: 320, innerHeight: 480, location: new URL("https://www.tiktok.com/foryou"),
    document: {querySelectorAll: selector => selector === "video" ? [current]
      : selector.startsWith("article") ? cards : []}
  });
  for (const action of ["toggle", "next", "previous"]) sandbox.control(action);
  assert.deepEqual(actions, ["pause", 2, 0]);
});

test("feed imports copy a formatted snapshot without leaving playback control enabled", async () => {
  const {events, chrome, storage} = browser();
  let text;
  chrome.tabs.sendMessage = async (_, message) => {
    text = message.homeText;
    return "tiktok";
  };
  chrome.scripting.executeScript = async options => {
    assert.equal(options.func.name, "collectFyp");
    return [{result: [{url: "https://www.tiktok.com/@creator/video/1234567890123456789", title: "Example"}]}];
  };
  await events.clicked({id: 2, url: "https://www.tiktok.com/"});
  assert.equal(text, "WEARTOK_FYP_V1\nhttps://www.tiktok.com/@creator/video/1234567890123456789 Example");
  assert.equal(storage.binding, undefined);
});

test("feed link only reads the chosen tab when requested by its local page before expiry", async () => {
  const {events, chrome, storage} = browser();
  let text, reads = 0;
  chrome.tabs.sendMessage = async (_, message) => {
    if (message.request === "import") return {mode: "tiktok", expires: Date.now()+60000};
    if (message.resultId) text = message.homeText;
    return true;
  };
  chrome.scripting.executeScript = async options => {
    reads++;
    assert.equal(options.target.tabId, 2);
    return [{result: [{url: "https://www.tiktok.com/@creator/video/1234567890123456789", title: "Example"}]}];
  };
  await events.clicked({id: 2, url: "https://www.tiktok.com/"});
  const sender = {tab: {id: 10}, url: storage.binding.pageUrl};
  const command = {command: "refresh", requestId: "abcdef1234567890"};
  await events.message(command, {tab: {id: 99}, url: sender.url});
  await events.message({command: "next"}, sender);
  assert.equal(reads, 0);
  await events.message(command, sender);
  assert.equal(reads, 1);
  assert.equal(text, "WEARTOK_FYP_V1\nhttps://www.tiktok.com/@creator/video/1234567890123456789 Example");
  storage.binding.expires = 0;
  await events.message(command, sender);
  assert.equal(reads, 1);
  assert.equal(storage.binding, undefined);
});
