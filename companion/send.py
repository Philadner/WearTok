"""Send a queue of links and/or local MP4s to a watch app."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import secrets
import tempfile
from urllib.parse import urlsplit

from watch import APPS, Watch

HEADERS = {"tiktok": "WEARTOK_FYP_V1"}


def parse_home(app, text):
    lines = text.lstrip("\ufeff").strip().splitlines()
    if not lines or lines[0] != HEADERS[app]:
        raise ValueError("Choose the mode that matches your For You export.")
    if not 1 <= len(lines) - 1 <= 40:
        raise ValueError("Include between one and 40 recommendations.")
    items, urls = [], set()
    for index, line in enumerate(lines[1:], 2):
        url, _, title = line.partition(" ")
        title = " ".join(title.split())
        if (link(app, url)["url"] != url or url in urls or not 1 <= len(title) <= 120
                or (app == "tiktok" and not url.startswith("https://www.tiktok.com/@"))):
            raise ValueError(f"Check the link and title on line {index}.")
        urls.add(url)
        items.append({"title": title, "url": url})
    return {"version": 1, "items": items}


def link(app, raw):
    """Keep video IDs, never send copied tracking parameters or fragments."""
    url = urlsplit(raw)
    host, path = url.netloc.lower(), url.path.rstrip("/")
    if url.scheme != "https":
        raise ValueError("Use an HTTPS video link.")
    if app == "tiktok":
        if host in ("www.tiktok.com", "tiktok.com", "m.tiktok.com"):
            match = re.fullmatch(r"/(@[\w.]{1,32})/video/[0-9]{15,20}", path, re.ASCII)
            if match:
                return {"title": match[1], "url": "https://www.tiktok.com" + path}
            if re.fullmatch(r"/t/[A-Za-z0-9_-]{4,64}", path):
                return {"title": "TikTok · " + path[3:], "url": "https://www.tiktok.com" + path + "/"}
        if host in ("vm.tiktok.com", "vt.tiktok.com") and re.fullmatch(r"/[A-Za-z0-9_-]{4,64}", path):
            return {"title": "TikTok · " + path[1:], "url": "https://" + host + path + "/"}
    raise ValueError("Expected a " + app + " video link or a local MP4.")


def prepare(app, entries):
    items, files = [], {}
    for index, value in enumerate(entries, 1):
        value = value.strip().strip('"')
        if not value:
            continue
        if len(items) >= 80:
            raise ValueError("Send up to 80 items at a time.")
        try:
            if "://" in value:
                items.append(link(app, value))
                continue
            path = Path(value).expanduser().resolve()
            if path.suffix.lower() != ".mp4" or not path.is_file() or not path.stat().st_size:
                raise ValueError("Expected a video link or an existing, non-empty MP4.")
            digest = hashlib.sha256()
            with path.open("rb") as source:
                for block in iter(lambda: source.read(1024 * 1024), b""):
                    digest.update(block)
            filename = digest.hexdigest() + ".mp4"
            items.append({"title": path.stem, "file": filename})
            files[filename] = path
        except (ValueError, OSError) as exc:
            raise ValueError(f"Line {index} — {exc}") from exc
    if not items:
        raise ValueError("Add at least one link or local MP4.")
    return {"version": 1, "items": items}, files


def send(app, entries, serial=None, status=print):
    text = "\n".join(entries).lstrip("\ufeff").strip()
    if text.startswith("WEARTOK_"):
        manifest, files, kind = parse_home(app, text), {}, "home"
    else:
        manifest, files, kind = (*prepare(app, entries), "queue")
    watch = Watch(app, serial)
    directory = "/sdcard/Android/data/" + watch.package + "/files/inbox/" + app
    if watch.run("shell", f"test -d {directory} && echo ready || echo missing") != "ready":
        watch.launch()
        watch.run("shell", "mkdir", "-p", directory)
    suffix = ".part-" + secrets.token_hex(6)

    def upload(source, filename):
        remote = directory + "/" + filename
        watch.run("push", str(source), remote + suffix, timeout=1800)
        watch.run("shell", "mv", "-f", remote + suffix, remote)

    for index, (filename, path) in enumerate(files.items(), 1):
        status(f"Sending video {index} of {len(files)}…")
        upload(path, filename)
    with tempfile.TemporaryDirectory() as temp:
        queue = Path(temp) / (kind + ".json")
        queue.write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
        upload(queue, queue.name)
    watch.launch("--ez", "home" if kind == "home" else "inbox", "true")
    return f"Sent {len(manifest['items'])} items to {watch.serial}."


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app", choices=APPS)
    parser.add_argument("entries", nargs="*", help="URLs or MP4 paths in playback order")
    parser.add_argument("--home", type=Path, help="For You export file")
    parser.add_argument("--serial", help="device serial from adb devices")
    args = parser.parse_args()
    try:
        if args.home:
            if args.entries:
                parser.error("Choose a queue or a Home export, one at a time.")
            contents = args.home.read_text(encoding="utf-8-sig")
            parse_home(args.app, contents)
            args.entries = contents.splitlines()
        print(send(args.app, args.entries, args.serial))
    except (ValueError, OSError, RuntimeError) as exc:
        parser.exit(1, f"{exc}\n")
