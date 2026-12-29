"""Local tests. No physical watch, sign-in, external network or attached ADB needed."""
import http.client
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import threading
import time
import unittest
from unittest.mock import patch

import home
import mirror
import send
import watch

TT = "https://www.tiktok.com/@creator/video/1234567890123456789?source=copy"


class TransferTests(unittest.TestCase):
    def test_normalization(self):
        self.assertEqual(send.link("tiktok", TT)["url"], TT.split("?")[0])
        self.assertEqual(send.link("tiktok", "https://vm.tiktok.com/abcDEF123/?share=private")["url"],
                         "https://vm.tiktok.com/abcDEF123/")

    def test_rejections(self):
        for url in ("https://evil.com/user", "https://tiktok.com@evil.com/@test/video/1234567890123456789",
                    "http://vm.tiktok.com/test1", "https://tiktok.com/watch?v=no", "file:///d:/a.mp4"):
            with self.assertRaises(ValueError):
                send.prepare("tiktok", [url])
        with self.assertRaises(ValueError):
            send.prepare("tiktok", [TT] * 81)
        with self.assertRaises(ValueError):
            send.prepare("tiktok", ["  "])

    @patch("send.Watch")
    def test_recommendations(self, cls):
        cls.return_value.package = watch.APPS["tiktok"]
        cls.return_value.run.return_value = "ready"
        for mode, url in (("tiktok", TT),):
            url = send.link(mode, url)["url"]
            entry = url + " Test   title ☀"
            text = send.HEADERS[mode] + "\n" + entry
            self.assertEqual(send.parse_home(mode, text)["items"], [{"url": url, "title": "Test title ☀"}])
            self.assertRaises(ValueError, send.parse_home, mode, text + "\n" + entry)
            self.assertRaises(ValueError, send.parse_home, mode, text.replace(url, url + "&other=bad"))
            self.assertRaises(ValueError, send.parse_home, mode, text + "x" * 120)
            send.send(mode, text.splitlines())
            self.assertEqual(cls.return_value.run.call_args.args[-1],
                             f"/sdcard/Android/data/me.uk.phi.weartok/files/inbox/{mode}/home.json")
            cls.return_value.launch.assert_called_with("--ez", "home", "true")

    @patch("watch.adb")
    def test_both_modes_launch_one_app(self, adb):
        for mode in watch.APPS:
            adb.side_effect = ["watch\tdevice", "feature:android.hardware.type.watch",
                               "package:/installed", "Status: ok"]
            watch.Watch(mode).launch("--ez", "home", "true")
            self.assertEqual(adb.call_args.args[-7:], ("me.uk.phi.weartok/me.uk.phi.weartok.ui.MainActivity",
                                                        "--es", "mode", mode, "--ez", "home", "true"))

    @patch("watch.adb")
    def test_selection(self, adb):
        adb.return_value = "List of devices attached\none\tdevice\ntwo\tdevice"
        with self.assertRaisesRegex(RuntimeError, "Multiple devices"):
            watch.Watch("tiktok")
        adb.side_effect = [adb.return_value, "feature:android.hardware.type.phone"]
        with self.assertRaisesRegex(RuntimeError, "not a watch"):
            watch.Watch("tiktok", "two")

    @patch("send.Watch")
    def test_upload_order(self, cls):
        transfers = []

        def run(*args, **kwargs):
            if args[0] == "push":
                transfers.append((args[2], Path(args[1]).read_bytes()))
            return "ready"

        cls.return_value.package = watch.APPS["tiktok"]
        cls.return_value.run.side_effect = run
        with tempfile.TemporaryDirectory() as folder:
            clip = Path(folder) / "Video joins — 1.mp4"
            clip.write_bytes(b"example")
            send.send("tiktok", [str(clip), TT, str(clip)], status=lambda _: None)
        self.assertEqual(len(transfers), 2)
        self.assertRegex(transfers[0][0], r"/files/inbox/tiktok/[0-9a-f]{64}\.mp4\.part-[0-9a-f]+$")
        self.assertIn("/queue.json.part-", transfers[1][0])
        manifest = json.loads(transfers[1][1])
        self.assertEqual(manifest["version"], 1)
        first, second, last = manifest["items"]
        self.assertEqual(first, last)
        self.assertEqual(first["title"], "Video joins — 1")
        self.assertIn(first["file"], transfers[0][0])
        self.assertEqual(second["url"], "https://www.tiktok.com/@creator/video/1234567890123456789")
        self.assertEqual(cls.return_value.run.call_args.args[-1].split("/")[-1], "queue.json")
        cls.return_value.launch.assert_called_once()


class MirrorTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.session = mirror.Session(folder.name)
        server = mirror.ThreadingHTTPServer(("127.0.0.1", 0), mirror.Handler)
        self.server = server
        server.session = self.session
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        self.addCleanup(self.session.close)

    def request(self, method, path, host=mirror.WATCH, origin=None, body=None):
        headers = {"Host": host}
        if origin:
            headers["Origin"] = origin
        connection = http.client.HTTPConnection(*self.server.server_address, timeout=10)
        try:
            connection.request(method, path, headers=headers, body=body)
            response = connection.getresponse()
            return response.status, response.read()
        finally:
            connection.close()

    def test_routes(self):
        base = self.session.route
        self.assertEqual(self.request("GET", base, mirror.PC)[0], 200)
        self.assertEqual(self.request("GET", base + "../mirror.py")[0], 404)
        self.assertEqual(self.request("POST", "/next")[0], 404)
        self.assertEqual(self.request("POST", base + "next")[0], 409)
        self.assertEqual(self.request("POST", base + "linked", mirror.PC, "https://example.com")[0], 404)
        self.assertEqual(self.request("POST", base + "linked", mirror.PC, "http://" + mirror.PC)[0], 204)
        for action in mirror.ACTIONS:
            self.assertEqual(self.request("POST", base + action)[0], 204)
            self.assertEqual(self.session.commands.get_nowait(), action)

    @unittest.skipUnless(shutil.which("ffmpeg") and shutil.which("ffprobe"), "FFmpeg not installed")
    def test_stream(self):
        self.check_stream(True)

    @unittest.skipUnless(shutil.which("ffmpeg") and shutil.which("ffprobe"), "FFmpeg not installed")
    def test_portrait_stream_without_audio(self):
        self.check_stream(False)

    def check_stream(self, audio):
        size = "320x180" if audio else "180x320"
        silence = ["-f", "lavfi", "-i", "anullsrc=r=48000:cl=mono"] if audio else []
        source = subprocess.check_output([
            "ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", f"testsrc2=size={size}:rate=24",
            *silence, "-t", "6", "-c:v", "libvpx",
            "-deadline", "realtime", "-c:a", "libopus", "-f", "webm", "pipe:1"
        ])
        base = self.session.route
        for start in range(0, len(source), 32768):
            status, _ = self.request("POST", base + "feed", mirror.PC, "http://" + mirror.PC,
                                     source[start:start + 32768])
            self.assertEqual(status, 204)
        deadline = time.monotonic() + 8
        while True:
            status, playlist = self.request("GET", base + "live.m3u8")
            if playlist.count(b"#EXTINF") >= 2 or time.monotonic() > deadline:
                break
            time.sleep(0.1)
        self.assertEqual(status, 200)
        self.assertGreaterEqual(playlist.count(b"#EXTINF"), 2)
        first = next(line for line in playlist.decode().splitlines() if line.endswith(".ts"))
        status, chunk = self.request("GET", base + first)
        self.assertEqual(status, 200)
        info = subprocess.check_output(["ffprobe", "-loglevel", "error", "-print_format", "json",
                                        "-show_streams", "-i", "pipe:0"], input=chunk)
        tracks = {t["codec_name"]: t for t in json.loads(info)["streams"]}
        self.assertEqual(set(tracks), {"h264", "aac"} if audio else {"h264"})
        self.assertEqual(tracks["h264"]["width" if audio else "height"], 720)
        self.assertAlmostEqual(tracks["h264"]["height" if audio else "width"], 720 * 9 / 16, delta=1)

    def test_import_page(self):
        server = mirror.ThreadingHTTPServer(("127.0.0.1", 0), home.ImportPage)
        server.mode = "tiktok"
        server.finished = threading.Event()
        server.session = self.session
        self.server = server
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        base = self.session.route
        page = self.request("GET", base, mirror.PC)[1]
        self.assertIn(b'data-import="tiktok"', page)
        body = b"WEARTOK_FYP_V1\nhttps://www.tiktok.com/@creator/video/1234567890123456789 Title"
        wrong = self.request("POST", base + "import", mirror.PC, "https://example.org", body)
        self.assertEqual(wrong[0], 404)
        self.assertFalse(server.finished.is_set())
        valid = self.request("POST", base + "import", mirror.PC, "http://" + mirror.PC, body)
        self.assertEqual(valid[0], 204)
        self.assertTrue(server.finished.wait(1))
        self.assertEqual(server.text, body.decode())


if __name__ == "__main__":
    unittest.main()
