"""Use only loopback HTTPS and a recording list in place of the PC keyboard."""
import hashlib
import http.client
import importlib.util
import json
import ssl
import threading
import unittest
from unittest.mock import patch

import remote


@unittest.skipUnless(importlib.util.find_spec("cryptography"), "Optional PC remote dependencies missing")
class RemoteTest(unittest.TestCase):
    def setUp(self):
        self.events = []
        server = self.server = remote.Remote("127.0.0.1", self.events.append, 0)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        certificate = ssl.get_server_certificate(server.server_address, timeout=3)
        der = ssl.PEM_cert_to_DER_cert(certificate)
        self.assertEqual(hashlib.sha256(der).hexdigest(), server.pin)
        self.context = ssl.create_default_context(cadata=certificate)

    def post(self, path, key):
        connection = http.client.HTTPSConnection(*self.server.server_address, context=self.context, timeout=3)
        try:
            connection.request("POST", path, headers={"Authorization": "Bearer " + key})
            response = connection.getresponse()
            return response.status, response.read()
        finally:
            connection.close()

    def test_pair_and_revoke(self):
        server = self.server
        code = server.code
        self.assertRegex(server.pairing_link(),
                         r"^weartok://remote\?host=127\.0\.0\.1&port=\d+&pin=[0-9a-f]{64}&code=[0-9a-f]{32}$")
        self.assertEqual(self.post("/pair", "wrong")[0], 401)
        self.assertIsNone(server.peer)
        self.assertEqual(self.post("/pair", code)[0], 202)
        self.assertEqual(self.post("/key/next", code)[0], 401)
        server.approve("192.168.0.1")
        self.assertEqual(self.post("/pair", code)[0], 202)
        server.approve("127.0.0.1")
        status, body = self.post("/pair", code)
        self.assertEqual(status, 200)
        token = json.loads(body)["token"]
        self.assertRegex(token, "^[a-f0-9]{64}$")
        self.assertEqual(self.post("/pair", code)[0], 401)
        self.assertEqual(self.post("/key/unlisted", token)[0], 404)
        self.assertEqual(server.handle("/key/next", "192.168.0.1", "Bearer " + token)[0], 401)
        self.assertEqual(self.events, [])
        with patch("remote.time.monotonic", return_value=10):
            self.assertEqual(self.post("/key/next", token)[0], 204)
            self.assertEqual(self.post("/key/toggle", token)[0], 429)
        self.assertEqual(self.events, ["next"])
        server.revoke()
        self.assertEqual(self.post("/key/next", token)[0], 401)
        self.assertEqual(self.events, ["next"])

    def test_expiry(self):
        self.server.pair_until = 0
        self.assertEqual(self.post("/pair", self.server.code)[0], 401)
        self.assertFalse(self.events)
        self.assertFalse(remote.private("1.1.1.1"))
        self.assertTrue(remote.private("192.168.1.35"))
        self.assertTrue(remote.private("10.0.0.35"))
        self.assertTrue(remote.private("172.30.1.1"))
        self.assertFalse(remote.private("172.32.1.1"))
