"""Share one rendered Home or For You tab with the watch for 15 minutes."""
import json
from pathlib import Path
import queue
import re
import secrets
import tempfile
import threading
import time
import webbrowser
from http.server import ThreadingHTTPServer

from mirror import Handler, PC
from send import parse_home
from watch import Watch

WATCH_HOST = "127.0.0.1:18765"
DURATION = 15 * 60


class Feed:
    def __init__(self, mode):
        self.mode = mode
        self.token = secrets.token_hex(16)
        self.route = "/" + self.token + "/"
        self.expires = int((time.time() + DURATION) * 1000)
        self.deadline = time.monotonic() + DURATION
        self.done = threading.Event()
        self.commands = queue.Queue(maxsize=1)
        self.linked = False
        self.request = None
        self.lock = threading.Lock()

    def expired(self):
        return self.done.is_set() or time.monotonic() >= self.deadline or time.time() * 1000 >= self.expires

    def fetch(self):
        with self.lock:
            if self.expired():
                return 410, b""
            if not self.linked:
                return 409, b""
            if self.request or self.commands.full():
                return 429, b""
            reply = queue.Queue(maxsize=1)
            request_id = secrets.token_hex(8)
            self.request = (request_id, reply)
            self.commands.put_nowait(request_id)
        try:
            try:
                data = reply.get(timeout=7)
            except queue.Empty:
                return 504, b""
            if self.expired():
                return 410, b""
            return (200, data) if data else (409, b"")
        finally:
            with self.lock:
                self.request = None
                try:
                    self.commands.get_nowait()
                except queue.Empty:
                    pass

    def deliver(self, request_id, text):
        with self.lock:
            if self.expired() or not self.request or self.request[0] != request_id:
                return 409
            try:
                payload = json.dumps(parse_home(self.mode, text), ensure_ascii=False).encode()
            except ValueError:
                payload = b""
            try:
                self.request[1].put_nowait(payload)
            except queue.Full:
                return 409
            return 204 if payload else 422


class FeedPage(Handler):
    def do_GET(self):
        session = self.server.session
        if self.headers.get("Host") != PC or session.expired():
            return self.reply(404)
        if self.route() == "events":
            return self.events(session)
        if self.route() != "":
            return self.reply(404)
        page = Path(__file__).with_name("refresh.html").read_text(encoding="utf-8")
        page = page.replace("{{mode}}", session.mode).replace("{{expires}}", str(session.expires))
        self.reply(200, page.encode(), "text/html; charset=utf-8")

    def do_POST(self):
        session = self.server.session
        host = self.headers.get("Host")
        origin = self.headers.get("Origin")
        if host == WATCH_HOST and origin is None and self.path == session.route + "refresh":
            status, payload = session.fetch()
            return self.reply(status, payload, "application/json; charset=utf-8")
        if host != PC or origin != "http://" + PC or not self.route():
            return self.reply(404)
        if session.expired():
            return self.reply(410)
        if self.route() == "linked":
            session.linked = True
            return self.reply(204)
        if self.route() == "stop":
            session.done.set()
            return self.reply(204)
        match = re.fullmatch(r"result/([0-9a-f]{16})", self.route())
        if not match:
            return self.reply(404)
        self.connection.settimeout(4)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 <= size <= 40_000:
                return self.reply(413)
            text = self.rfile.read(size).decode("utf-8")
        except (ValueError, OSError):
            return self.reply(400)
        self.reply(session.deliver(match[1], text))


def publish(watch, session, status, stop):
    """Publish only after an explicit extension click. No feed data is cached on the PC."""
    directory = f"/sdcard/Android/data/{watch.package}/files/inbox/{session.mode}"
    remote = directory + "/refresh.json"
    staged = remote + ".part-" + secrets.token_hex(6)
    manifest = json.dumps({"token": session.token, "expires": session.expires})
    if watch.run("shell", f"test -d {directory} && echo ready || echo missing") != "ready":
        watch.launch()
        watch.run("shell", "mkdir", "-p", directory)
    watch.run("reverse", "--no-rebind", "tcp:18765", "tcp:18762")
    try:
        with tempfile.TemporaryDirectory() as temp:
            local = Path(temp) / "refresh.json"
            local.write_text(manifest, encoding="utf-8")
            watch.run("push", str(local), staged)
            watch.run("shell", "mv", "-f", staged, remote)
        watch.launch("--ez", "home", "true")
        status("Feed linked. Use Refresh on your watch. Stop here or in the browser.")
        while not session.expired() and not stop.wait(0.3):
            if not session.linked:
                break
    finally:
        session.done.set()
        try:
            watch.run("reverse", "--remove", "tcp:18765", timeout=5)
            if watch.run("shell", "cat", remote, timeout=5) == manifest:
                watch.run("shell", "rm", "-f", remote, timeout=5)
        except RuntimeError:
            status("Watch disconnected. The session token has been invalidated.")


def link_feed(mode, serial, status, stop):
    watch = Watch(mode, serial)
    session = Feed(mode)
    with ThreadingHTTPServer(("127.0.0.1", 18762), FeedPage) as server:
        server.session = session
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            page = "http://" + PC + session.route
            if not webbrowser.open_new_tab(page):
                print("Open this private link in Chrome or Edge:", page)
            status("Click WearTok on your feed tab to allow watch refreshes for 15 minutes.")
            while not session.expired() and not stop.wait(0.25):
                if session.linked:
                    publish(watch, session, status, stop)
                    break
        finally:
            session.done.set()
            server.shutdown()
    return "Feed sharing ended."
