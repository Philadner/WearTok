"""Opt-in local media keys. The phone pairs once for each PC session."""
import ctypes
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ipaddress
import json
from pathlib import Path
import secrets
import socket
import ssl
import tempfile
import threading
import time

KEYS = {"toggle": 0xB3, "next": 0xB0, "previous": 0xB1, "volume-up": 0xAF, "volume-down": 0xAE}
PRIVATE = [ipaddress.ip_network(net) for net in ("192.168.0.0/16", "172.16.0.0/12", "10.0.0.0/8")]
PORT = 18764


def private(address):
    return any(ipaddress.ip_address(address) in network for network in PRIVATE)


def addresses():
    candidates = {ip for ip in socket.gethostbyname_ex(socket.gethostname())[2] if private(ip)}
    return sorted(candidates, key=lambda ip: (ip.endswith(".1"), ip))


def media_key(name):
    # Fixed Windows multimedia keys only. No user-provided keystrokes or commands.
    key = KEYS[name]
    keyboard = ctypes.windll.user32.keybd_event
    keyboard(key, 0, 0x01, 0)
    keyboard(key, 0, 0x03, 0)


def tls_context(address):
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec

    key = ec.generate_private_key(ec.SECP256R1())
    subject = x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME, "WearTok")])
    now = datetime.now(timezone.utc)
    cert = (x509.CertificateBuilder().subject_name(subject).issuer_name(subject)
            .public_key(key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(now - timedelta(minutes=5)).not_valid_after(now + timedelta(days=1))
            .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ipaddress.ip_address(address))]), False)
            .add_extension(x509.BasicConstraints(ca=False, path_length=None), True)
            .add_extension(x509.ExtendedKeyUsage([x509.ExtendedKeyUsageOID.SERVER_AUTH]), False)
            .sign(key, hashes.SHA256()))
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.minimum_version = ssl.TLSVersion.TLSv1_2
    with tempfile.TemporaryDirectory() as folder:
        certfile, keyfile = Path(folder) / "cert.pem", Path(folder) / "key.pem"
        certfile.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
        keyfile.write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                              serialization.NoEncryption()))
        tls.load_cert_chain(certfile, keyfile)
    return tls, cert.fingerprint(hashes.SHA256()).hex()


class RemoteHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if self.headers.get("Origin") or self.headers.get("Transfer-Encoding") or self.headers.get("Content-Length", "0") != "0":
            status, data = 400, b""
        else:
            auth = self.headers.get("Authorization", "")
            status, data = self.server.handle(self.path, self.client_address[0], auth)
        self.send_response(status)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if data:
            self.wfile.write(data)


class Remote(ThreadingHTTPServer):
    allow_reuse_address = False

    def __init__(self, address, keypress=media_key, port=PORT):
        if not private(address) and not ipaddress.ip_address(address).is_loopback:
            raise ValueError("Choose a private network IP address.")
        self.context, self.pin = tls_context(address)
        self.code = secrets.token_hex(16)
        self.lock = threading.Lock()
        self.pair_until = time.monotonic() + 180
        self.end_at = time.monotonic() + 12 * 3600
        self.peer = self.token = None
        self.approved = False
        self.keypress = keypress
        self.last_key = 0
        super().__init__((address, port), RemoteHandler)

    def pairing_link(self):
        address, port = self.server_address
        return f"weartok://remote?host={address}&port={port}&pin={self.pin}&code={self.code}"

    def process_request_thread(self, request, client_address):
        request.settimeout(5)
        try:
            secure = self.context.wrap_socket(request, server_side=True)
        except OSError:
            request.close()
            return
        super().process_request_thread(secure, client_address)

    def approve(self, peer):
        with self.lock:
            if peer and self.peer == peer and time.monotonic() < self.pair_until:
                self.approved = True

    def revoke(self):
        with self.lock:
            self.token = self.code = None
            self.end_at = 0

    def handle(self, path, peer, auth):
        with self.lock:
            now = time.monotonic()
            if now >= self.end_at or not auth.isascii() or not auth.startswith("Bearer "):
                return 401, b""
            secret = auth[7:]
            if path == "/pair":
                if (not self.code or now >= self.pair_until or not secrets.compare_digest(secret, self.code)
                        or self.peer not in (None, peer)):
                    return 401, b""
                self.peer = peer
                if not self.approved:
                    return 202, b""
                self.token = secrets.token_hex(32)
                self.code = None
                return 200, json.dumps({"token": self.token}).encode()
            if self.peer != peer or not self.token or not secrets.compare_digest(secret, self.token):
                return 401, b""
            command = path.removeprefix("/key/")
            if not path.startswith("/key/") or command not in KEYS:
                return 404, b""
            if now - self.last_key < 0.10:
                return 429, b""
            self.last_key = now
            self.keypress(command)
            return 204, b""


def dialog(parent):
    import tkinter as tk
    from tkinter import ttk, messagebox
    if not hasattr(ctypes, "windll"):
        messagebox.showerror("Phone remote", "This media remote needs Windows.")
        return
    try:
        import qrcode
        import cryptography  # noqa: F401
    except ImportError:
        messagebox.showerror("Phone remote", "Run Prepare remote.cmd once to install the remote dependencies.")
        return
    choices = addresses()
    if not choices:
        messagebox.showerror("Phone remote", "Join the same private Wi-Fi or Ethernet network as your phone.")
        return
    panel = tk.Toplevel(parent)
    panel.title("WearTok · Phone remote")
    panel.resizable(False, False)
    panel.columnconfigure(0, weight=1)
    ttk.Label(panel, text="Use your phone or watch to control PC media", font=("Segoe UI", 13, "bold")).pack(padx=20, pady=12)
    ttk.Label(panel, text="Choose the PC address on your trusted home network.").pack()
    host = ttk.Combobox(panel, values=choices, state="readonly", width=25)
    host.current(0)
    host.pack(pady=8)
    description = tk.StringVar(value="Start to allow pairing for three minutes. Scan the code in the phone app.")
    ttk.Label(panel, textvariable=description, wraplength=430, justify="center").pack(padx=20, pady=6)
    canvas = tk.Canvas(panel, highlightthickness=0, width=320, height=320, bg="white")
    buttons = ttk.Frame(panel)
    buttons.pack(side="bottom", pady=14)
    server = None

    def stop(*_):
        nonlocal server
        if server:
            server.revoke()
            server.shutdown()
            server.server_close()
            server = None

    def refresh():
        if not server:
            return
        now = time.monotonic()
        if now >= server.end_at or (not server.token and now >= server.pair_until):
            stop()
            canvas.pack_forget()
            copy.pack_forget()
            approve.pack_forget()
            host.configure(state="readonly")
            start.pack(side="left", padx=4)
            description.set("Session expired. Start again for a new code.")
            return
        if server.token:
            description.set(f"Paired with {server.peer}. This phone can play, pause, skip and change PC volume. "
                            "Close this window to disconnect. Session ends automatically after 12 hours.")
            approve.pack_forget()
        elif server.peer:
            canvas.pack_forget()
            copy.pack_forget()
            if not server.approved:
                description.set(f"Approve {server.peer} only if this is your phone. This allows media playback "
                                "and volume controls. Close to decline.")
                approve.pack(side="left", padx=4)
            else:
                approve.pack_forget()
                description.set("Waiting for the phone to finish pairing…")
        else:
            description.set(f"Scan using the phone app. Keep this code private. Expires in {int(server.pair_until - now)}s.")
        panel.after(400, refresh)

    def begin():
        nonlocal server
        try:
            server = Remote(host.get())
        except OSError as exc:
            description.set(str(exc))
            return
        threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.15}, daemon=True).start()
        start.pack_forget()
        host.configure(state="disabled")
        qr = qrcode.QRCode(border=4)
        qr.add_data(server.pairing_link())
        matrix = qr.get_matrix()
        scale = max(4, 384 // len(matrix))
        canvas.configure(width=scale * len(matrix), height=scale * len(matrix))
        canvas.delete("all")
        for y, row in enumerate(matrix):
            for x, dark in enumerate(row):
                if dark:
                    canvas.create_rectangle(x * scale, y * scale, (x+1) * scale, (y+1) * scale,
                                            fill="black", width=0)
        canvas.pack(padx=16, pady=8)
        copy.pack(side="left", padx=4)
        refresh()

    def copy_link():
        if server and server.code:
            panel.clipboard_clear()
            panel.clipboard_append(server.pairing_link())

    start = ttk.Button(buttons, text="Start pairing", command=begin)
    start.pack(side="left", padx=4)
    copy = ttk.Button(buttons, text="Copy private link", command=copy_link)
    approve = ttk.Button(buttons, text="Approve phone", command=lambda: server.approve(server.peer))
    ttk.Button(buttons, text="Stop and close", command=panel.destroy).pack(side="right", padx=4)
    panel.bind("<Destroy>", lambda event: stop() if event.widget == panel else None)
