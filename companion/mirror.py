"""Optional one-session browser tab mirror for the paired watch."""
import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import queue
import re
import secrets
import shutil
import subprocess
import tempfile
import threading
import time
import webbrowser

from watch import APPS, Watch

PC = "127.0.0.1:18762"
WATCH = "127.0.0.1:18761"
ACTIONS = ("previous", "next", "toggle")


def encoder(directory):
    # Leave the full frame intact for fit/fill and zoom on the watch.
    resize = "scale=720:720:force_original_aspect_ratio=decrease:force_divisible_by=2,setsar=1"
    return subprocess.Popen([
        "ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "error", "-analyzeduration", "500000",
        "-probesize", "512k", "-f", "webm", "-i", "pipe:0", "-map", "0:v:0", "-map", "0:a:0?",
        "-vf", "fps=24," + resize + ",format=yuv420p",
        "-c:v", "libx264", "-profile:v", "baseline", "-preset", "veryfast", "-tune", "zerolatency",
        "-g", "24", "-keyint_min", "24", "-sc_threshold", "0", "-crf", "23", "-maxrate", "1200k",
        "-bufsize", "1200k", "-c:a", "aac", "-ac", "1", "-ar", "44100", "-b:a", "80k",
        "-f", "hls", "-hls_time", "1", "-hls_list_size", "6", "-hls_flags",
        "delete_segments+independent_segments+temp_file", "-hls_segment_filename", "%06d.ts",
        "live.m3u8"
    ], cwd=directory, stdin=subprocess.PIPE, stdout=subprocess.DEVNULL)


class Session:
    def __init__(self, directory):
        self.directory = Path(directory)
        self.route = "/" + secrets.token_hex(16) + "/"
        self.process = None
        self.done = threading.Event()
        self.lock = threading.Lock()
        self.commands = queue.Queue(maxsize=6)
        self.linked = False
        self.last_feed = None
        self.error = None

    def close(self):
        self.done.set()
        if self.process and self.process.poll() is None:
            self.process.terminate()
            try:
                self.process.wait(timeout=3)
            except subprocess.TimeoutExpired:
                self.process.kill()
                self.process.wait()
        if self.process and self.process.stdin:
            self.process.stdin.close()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass  # URLs include a private session key.

    def reply(self, code, body=b"", mime="text/plain"):
        self.send_response(code)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        if body:
            self.wfile.write(body)

    def route(self):
        prefix = self.server.session.route
        if not self.path.startswith(prefix) or self.headers.get("Host") not in (PC, WATCH):
            return None
        return self.path[len(prefix):]

    def do_GET(self):
        session = self.server.session
        path = self.route()
        if path == "" and self.headers.get("Host") == PC:
            self.reply(200, Path(__file__).with_name("mirror.html").read_bytes(),
                       "text/html; charset=utf-8")
        elif path == "events" and self.headers.get("Host") == PC:
            self.events(session)
        elif path == "live.m3u8" or re.fullmatch(r"[0-9]{6,10}\.ts", path or ""):
            try:
                data = (session.directory / path).read_bytes()
            except FileNotFoundError:
                return self.reply(404)
            self.reply(200, data, "video/mp2t" if path.endswith(".ts") else "application/vnd.apple.mpegurl")
        else:
            self.reply(404)

    def events(self, session):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        try:
            while not session.done.is_set():
                try:
                    action = session.commands.get(timeout=1)
                    self.wfile.write(f"data: {action}\n\n".encode())
                except queue.Empty:
                    self.wfile.write(b": ping\n\n")
                self.wfile.flush()
        except OSError:
            session.linked = False

    def do_POST(self):
        session = self.server.session
        path = self.route()
        if path in ACTIONS and self.headers.get("Host") == WATCH and "Origin" not in self.headers:
            if not session.linked:
                return self.reply(409)
            try:
                session.commands.put_nowait(path)
            except queue.Full:
                return self.reply(429)
            return self.reply(204)
        if not path or self.headers.get("Host") != PC or self.headers.get("Origin") != "http://" + PC:
            return self.reply(404)
        if path == "stop":
            self.reply(204)
            session.done.set()
            return
        if path in ("linked", "unlinked"):
            session.linked = path == "linked"
            return self.reply(204)
        if path != "feed":
            return self.reply(404)
        try:
            count = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            return self.reply(400)
        if not 0 < count <= 12 * 1024 * 1024:
            return self.reply(413)
        self.connection.settimeout(10)
        data = self.rfile.read(count)
        if count != len(data):
            return self.reply(400)
        with session.lock:
            if session.done.is_set():
                return self.reply(410)
            try:
                if session.process is None:
                    session.process = encoder(session.directory)
                session.process.stdin.write(data)
                session.process.stdin.flush()
                session.last_feed = time.monotonic()
            except OSError:
                session.error = "FFmpeg could not process the shared tab. Check the console for details."
                session.done.set()
                return self.reply(500)
        self.reply(204)


def mirror(app, serial=None, status=print, stop=None):
    if not shutil.which("ffmpeg"):
        raise RuntimeError("Install FFmpeg with libx264 and add it to PATH to share a browser tab.")
    watch = Watch(app, serial)
    with tempfile.TemporaryDirectory(prefix="wrist-live-") as folder:
        session = Session(folder)
        with ThreadingHTTPServer(("127.0.0.1", 18762), Handler) as server:
            server.session = session
            # Refuse to replace another application's tunnel.
            watch.run("reverse", "--no-rebind", "tcp:18761", "tcp:18762")
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                page = "http://" + PC + session.route
                if not webbrowser.open_new_tab(page):
                    print("Open this private link in Chrome or Edge:", page)
                status("Select a browser tab to share. Keep this window open.")
                launched = False
                while not session.done.wait(0.25):
                    if stop and stop.is_set():
                        break
                    if session.process and session.process.poll() is not None:
                        raise RuntimeError("FFmpeg stopped unexpectedly. Check your FFmpeg installation.")
                    if session.last_feed and time.monotonic() - session.last_feed > 20:
                        raise RuntimeError("No frames received for 20 seconds. Sharing ended.")
                    playlist = session.directory / "live.m3u8"
                    if not launched and playlist.exists() and playlist.read_text().count("#EXTINF") >= 2:
                        watch.launch("--es", "mirror", "http://" + WATCH + session.route + playlist.name)
                        launched = True
                        status("Sharing your chosen tab. Stop in the browser or here.")
                if session.error:
                    raise RuntimeError(session.error)
            finally:
                session.close()
                server.shutdown()
                try:
                    watch.run("reverse", "--remove", "tcp:18761")
                except RuntimeError:
                    status("Watch unavailable. Check adb reverse --list when it reconnects.")
    return "Sharing ended."


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app", choices=APPS)
    parser.add_argument("--serial", help="device serial from adb devices")
    args = parser.parse_args()
    try:
        print(mirror(args.app, args.serial))
    except (ValueError, OSError, RuntimeError) as exc:
        parser.exit(1, f"{exc}\n")
    except KeyboardInterrupt:
        print("Sharing stopped.")
