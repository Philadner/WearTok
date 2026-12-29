"""One-time recommendation import. Ask the desktop user to review before sending."""
from http.server import ThreadingHTTPServer
import secrets
import threading
import time
import webbrowser

from mirror import Handler, PC
from send import parse_home


class ImportPage(Handler):
    def do_GET(self):
        if self.route() != "" or self.headers.get("Host") != PC:
            return self.reply(404)
        mode = self.server.mode
        name = "TikTok For You"
        html = f"""<!doctype html><html lang="en" data-import="{mode}">
<meta charset="utf-8"><title>Import {name}</title>
<style>
:root {{font:18px/1.6 system-ui;color-scheme:dark;background:#101415;color:#f3faf8}}
body {{max-width:34rem;margin:12vh auto;padding:0 1rem}}
#result {{color:#83edcd}}
</style>
<h1>Import {name}</h1>
<p>Open your {name} feed in this browser. Click the WearTok extension on the feed tab.
It will collect up to 40 video titles and links already displayed there.</p>
<p>Review the list in the desktop app before sending it to your watch.
Only titles and video links are transferred. This request expires in three minutes.</p>
<p id="result" role="status">Waiting for your click on the feed tab…</p>
<script>
const result = document.getElementById("result");
addEventListener("message", async ({{origin, source, data}}) => {{
  if (source !== window || origin !== location.origin || !document.documentElement.dataset.import) return;
  if (typeof data?.homeText !== "string") return;
  if (!data.homeText) {{
    result.textContent = "No matching videos found. Open the feed, scroll a little and try again.";
    return;
  }}
  try {{
    const response = await fetch("import", {{method:"POST", body:data.homeText}});
    if (!response.ok) throw new Error();
    document.documentElement.removeAttribute("data-import");
    result.textContent = "Review the imported list in WearTok on your PC. You can close this tab.";
  }} catch {{
    result.textContent = "Import failed. Start a new import in WearTok.";
  }}
}});
addEventListener("pagehide", () => navigator.sendBeacon("stop", ""));
setTimeout(() => {{
  if (!document.documentElement.dataset.import) return;
  document.documentElement.removeAttribute("data-import");
  result.textContent = "Request expired. Start a new import in WearTok.";
}}, 180000);
</script></html>"""
        self.reply(200, html.encode(), "text/html; charset=utf-8")

    def do_POST(self):
        path = self.route()
        if (self.headers.get("Host") != PC or self.headers.get("Origin") != "http://" + PC
                or path not in ("import", "stop")):
            return self.reply(404)
        if path == "stop":
            self.reply(204)
            self.server.finished.set()
            return
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 40_000:
                return self.reply(413)
            self.connection.settimeout(5)
            text = self.rfile.read(size).decode("utf-8")
            parse_home(self.server.mode, text)
        except (ValueError, OSError):
            return self.reply(400)
        self.server.text = text
        self.reply(204)
        self.server.finished.set()


def collect(mode, stop, status):
    with ThreadingHTTPServer(("127.0.0.1", 18762), ImportPage) as server:
        server.mode = mode
        server.session = server
        server.route = "/" + secrets.token_hex(16) + "/"
        server.finished = threading.Event()
        server.text = None
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            page = "http://" + PC + server.route
            if not webbrowser.open_new_tab(page):
                print("Open this private link in Chrome or Edge:", page)
            status("Click the WearTok extension on your feed tab. You have three minutes.")
            deadline = time.monotonic() + 180
            while not server.finished.wait(0.25):
                if stop.is_set() or time.monotonic() >= deadline:
                    return None
            return server.text
        finally:
            server.shutdown()
