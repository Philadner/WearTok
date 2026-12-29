"""Exercise refresh over loopback. All device interactions use a mock."""
from concurrent.futures import ThreadPoolExecutor
import http.client
from http.server import ThreadingHTTPServer
import json
from pathlib import Path
import threading
import unittest
from unittest.mock import Mock

import refresh


class RefreshTest(unittest.TestCase):
    def setUp(self):
        self.session = refresh.Feed("tiktok")
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), refresh.FeedPage)
        self.server.session = self.session
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        self.addCleanup(self.session.done.set)

    def post(self, path, pc=False, body=b"", origin=None):
        headers = {"Host": refresh.PC if pc else refresh.WATCH_HOST}
        if pc:
            headers["Origin"] = "http://" + refresh.PC
        if origin:
            headers["Origin"] = origin
        conn = http.client.HTTPConnection(*self.server.server_address, timeout=10)
        try:
            conn.request("POST", self.session.route + path, headers=headers, body=body)
            response = conn.getresponse()
            return response.status, response.read()
        finally:
            conn.close()

    def test_fresh_response_only_for_selected_request(self):
        self.assertEqual(self.post("refresh")[0], 409)
        self.assertEqual(self.post("linked", True, origin="https://example.org")[0], 404)
        self.assertEqual(self.post("linked", True)[0], 204)
        self.assertEqual(self.post("refresh", origin="http://" + refresh.PC)[0], 404)
        body = b"WEARTOK_FYP_V1\nhttps://www.tiktok.com/@creator/video/1234567890123456789 Test video"
        with ThreadPoolExecutor() as pool:
            request = pool.submit(self.post, "refresh")
            request_id = self.session.commands.get(timeout=3)
            self.assertEqual(self.post("refresh")[0], 429)
            self.assertEqual(self.post("result/" + "a"*16, True, body)[0], 409)
            self.assertEqual(self.post("result/" + request_id, True, body)[0], 204)
            code, payload = request.result()
            self.assertEqual(code, 200)
            self.assertEqual(json.loads(payload), {
                "version": 1, "items": [{"title": "Test video", "url": "https://www.tiktok.com/@creator/video/1234567890123456789"}]
            })
            self.assertEqual(self.post("result/" + request_id, True, body)[0], 409)
            request = pool.submit(self.post, "refresh")
            request_id = self.session.commands.get(timeout=3)
            self.assertEqual(self.post("result/" + request_id, True, b"untrusted payload")[0], 422)
            self.assertEqual(request.result()[0], 409)
        self.session.deadline = 0
        self.assertEqual(self.post("refresh")[0], 410)

    def test_tunnel_manifest_and_cleanup(self):
        watch = Mock(package="me.uk.phi.weartok")
        sent = {}
        def fake_adb(*args, **kwargs):
            if args[0] == "push":
                sent["manifest"] = Path(args[1]).read_text()
            if args[:2] == ("shell", "cat"):
                return sent["manifest"]
            return "ready"
        watch.run.side_effect = fake_adb
        stop = threading.Event()
        stop.set()
        refresh.publish(watch, self.session, lambda _: None, stop)
        self.assertEqual(json.loads(sent["manifest"]), {"token": self.session.token, "expires": self.session.expires})
        watch.run.assert_any_call("reverse", "--no-rebind", "tcp:18765", "tcp:18762")
        watch.run.assert_any_call("reverse", "--remove", "tcp:18765", timeout=5)
        watch.run.assert_any_call("shell", "rm", "-f", "/sdcard/Android/data/me.uk.phi.weartok/files/inbox/tiktok/refresh.json", timeout=5)
        self.assertTrue(self.session.done.is_set())
