import {readFileSync, writeFileSync} from "node:fs";

const read = name => readFileSync(new URL(name, import.meta.url), "utf8");
const js = [
  "(() => {",
  read("../companion/extension/home.js"),
  read("choose.js"),
  "chooseFeed();",
  "})();"
].join("\n").split(/\r?\n/).map(s => s.trim()).filter(s => !s.startsWith("//")).join(" ");
const bookmark = "javascript:" + encodeURIComponent(js);
const html = read("setup.template.html").replaceAll("{{BOOKMARK}}", bookmark);
writeFileSync(new URL("setup.html", import.meta.url), html);
