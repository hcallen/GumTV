#!/usr/bin/env python3
"""A stand-in for gumroad.com with made-up purchases, to test GumTV without an account.

    tools/mock_server.py [port]       needs ffmpeg the first time, to make test videos and covers
    ./gradlew assembleDebug -PmockBase=http://<this computer's address>:8787
"""
import html, json, os, re, subprocess, sys, tempfile
from urllib.parse import unquote_plus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8787
MEDIA = os.path.join(tempfile.gettempdir() if len(sys.argv) < 3 else sys.argv[2], "gumtv-mock")
GUID = "ef64f2fef0d6c776a337050020423fc0"
positions = {}
added = []  # GET /mock/add: the creator of course 1 adds two videos, and course 32 (a membership) posts an update


def make_media():
    os.makedirs(MEDIA, exist_ok=True)
    if not os.path.exists(MEDIA + "/v.mp4"):
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc=size=1280x720:rate=30",
                        "-f", "lavfi", "-i", "sine=frequency=220", "-t", "120", "-c:v", "libx264", "-preset", "veryfast",
                        "-pix_fmt", "yuv420p", "-g", "60", "-c:a", "aac", MEDIA + "/v.mp4"], check=True)
    if not os.path.exists(MEDIA + "/hls.m3u8"):
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", MEDIA + "/v.mp4", "-c", "copy", "-hls_time", "4",
                        "-hls_list_size", "0", "-hls_segment_filename", MEDIA + "/seg%03d.ts", MEDIA + "/hls.m3u8"], check=True)
    # No sound: plays even when the TV it's tested on is showing another input (the audio clock stops then).
    if not os.path.exists(MEDIA + "/quiet.m3u8"):
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", MEDIA + "/v.mp4", "-an", "-c", "copy", "-hls_time", "4",
                        "-hls_list_size", "0", "-hls_segment_filename", MEDIA + "/quiet%03d.ts", MEDIA + "/quiet.m3u8"], check=True)


    # Pictures to look at: a cover for each course, and a different clip behind each video's still.
    for n in range(1, 34):
        if not os.path.exists(f"{MEDIA}/cover{n}.jpg"):
            subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", f"gradients=s=400x400:n=3:seed={n * 7}:type={['linear', 'radial', 'circular', 'spiral'][n % 4]}",
                            "-frames:v", "1", f"{MEDIA}/cover{n}.jpg"], check=True)
    for n, i in enumerate(["a", "b", "c", "d", "e", "f", "g", "h", "n1", "n2", "n3"]):
        if not os.path.exists(f"{MEDIA}/clip_{i}.mp4"):
            subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", f"gradients=s=640x360:r=5:n=4:seed={n * 13 + 5}:speed=0.01:type={['spiral', 'linear', 'radial'][n % 3]}",
                            "-t", "120", "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-g", "10", f"{MEDIA}/clip_{i}.mp4"], check=True)


    # An album: one tone per track, each format GumTV plays, and a cover inside the first.
    for n, (i, _, ext) in enumerate(TRACKS + PODCAST):
        if not os.path.exists(f"{MEDIA}/{i}.{ext}"):
            cover = ["-i", f"{MEDIA}/cover5.jpg", "-map", "0", "-map", "1", "-c:v", "copy", "-disposition:v", "attached_pic"] if n == 0 else []
            subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", f"sine=frequency={220 + 110 * n}", *cover,
                            "-t", "60", f"{MEDIA}/{i}.{ext}"], check=True)


def file(i, name):
    return {"type": "file", "id": i, "file_name": name, "stream_url": f"/s/tok/{i}", "duration": 120, "content_length": 120,
            "thumbnail_url": None, "latest_media_location": positions.get(i)}


FILES = [("a", "Welcome"), ("b", "Setting up your workspace"), ("c", "The first real lesson, with quite a long title to see how it wraps"),
         ("d", "Original file only"), ("e", "Bonus: questions and answers"),
         ("f", "Workshop, part 1"), ("g", "Workshop, part 2"), ("h", "Workshop, part 3")]


TRACKS = [("t1", "First light", "mp3"), ("t2", "Long way round", "m4a"), ("t3", "Interlude", "flac"), ("t4", "Field recording", "wav"), ("t5", "Last train", "aac")]
PODCAST = [("t7", "Episode 1", "mp3"), ("t8", "Episode 2", "m4a")]


def track(i, name, ext):
    return {**file(i, name), "stream_url": None, "extension": ext.upper(), "duration": 60, "content_length": 60}


def props_for(path, query):
    if path == "/library":
        page = int((re.search(r"page=(\d+)", query) or [0, 1])[1])
        q = unquote_plus((re.search(r"query=([^&]*)", query) or [0, ""])[1]).lower()
        names = [f"Course number {n}" for n in range(1, 34)]
        names = [n for n in names if q in n.lower()]
        return "Library/Index", {"results": [{"product": {"name": n, "creator": {"name": "Ada Example"}, "thumbnail_url": f"http://HOST/cover{n.split()[-1]}.jpg", "native_type": "membership" if n.endswith(" 32") else "course"},
                                              "purchase": {"id": n, "download_url": "http://x/d/" + ("gone" if n.endswith("r 2") else "tok1" if n.endswith(" 1") else "tok32" if n.endswith(" 32") else "album" if n.endswith("r 4") else "podcast" if n.endswith("r 5") else "pdf" if int(n.split()[-1]) % 3 == 0 or int(n.split()[-1]) > 14 and int(n.split()[-1]) < 31 else "tok"), "variants": None}}
                                             for n in names[(page - 1) * 15:page * 15]],
                                 "pagination": {"page": page, "pages": max(1, -(-len(names) // 15))}}
    if path == "/d/pdf":  # nothing to watch
        return "UrlRedirects/DownloadPage", {"token": "pdf", "purchase": None, "content": {"rich_content_pages": None, "posts": [], "content_items": [
            {"type": "file", "id": "x", "file_name": "An e-book", "stream_url": None}]}}
    if path == "/d/album":  # five audio files, one the player can't open, and a video
        return "UrlRedirects/DownloadPage", {"token": "album", "redirect_id": "u4", "purchase": {"id": "p4", "product_name": "Album", "seller_name": "Ada Example"}, "content": {
            "rich_content_pages": None, "posts": [], "content_items": [*[track(*t) for t in TRACKS], track("t6", "Old format", "wma"), file("b", "Making of")]}}
    if path == "/d/podcast":  # audio only
        return "UrlRedirects/DownloadPage", {"token": "podcast", "redirect_id": "u5", "purchase": {"id": "p5", "product_name": "Podcast", "seller_name": "Ada Example"},
                                             "content": {"rich_content_pages": None, "posts": [], "content_items": [track(*t) for t in PODCAST]}}
    if path == "/d/gone":
        return "UrlRedirects/MembershipInactive", {}
    if path == "/d/post":
        return "UrlRedirects/DownloadPage", {"token": "post", "purchase": None, "content": {"posts": [], "content_items": [file("n3", "December live session")]}}
    if path in ("/d/tok", "/d/tok1", "/d/tok32"):
        more = added if path == "/d/tok1" else []
        posts = [{"name": "Welcome, members", "action_at": "2026-11-02T10:00:00Z", "view_url": "https://x/d/pdf?purchase_id=1"}] if path == "/d/tok32" else []
        if added and posts:
            posts.insert(0, {"name": "December update", "action_at": "2026-12-10T10:00:00Z", "view_url": "https://x/d/post?purchase_id=1"})
        embed = lambda i: {"type": "fileEmbed", "attrs": {"id": i}}
        return "UrlRedirects/DownloadPage", {"token": path[3:], "purchase": {"product_name": "Course", "seller_name": "Ada Example"}, "content": {
            "content_items": [file(*f) for f in FILES + more],
            "rich_content_pages": [
                {"title": "Start here", "description": {"type": "doc", "content": [{"type": "paragraph"}, embed("a"), embed("b")]}},
                {"title": "Lessons", "description": {"type": "doc", "content": [
                    embed("c"),
                    {"type": "fileEmbedGroup", "attrs": {"name": "Extras", "expandedByDefault": False}, "content": [embed("d"), embed("e")]},
                    {"type": "fileEmbedGroup", "attrs": {"name": "Workshop recordings", "expandedByDefault": False}, "content": [embed(i) for i in ["f", "g", "h"] + [m[0] for m in more]]}]}}],
            "posts": posts}}
    if re.match(r"/s/(tok\d*|post|album)/[^t]", path):
        return "UrlRedirects/Stream", {"url_redirect_id": "u1", "purchase_id": "p1", "playlist": [
            {"external_id": i, "guid": "real", "title": n, "content_length": 120, "latest_media_location": positions.get(i),
             "sources": [f"/r/tok/{i}/" + ("stream.smil" if i == "d" else "index.m3u8"), f"/media/{GUID}/" + ("broken.mp4" if i == "g" else f"v.mp4?sig=1&of={i}")],
             "tracks": [{"file": f"/r/tok/{i}/sub/captions.vtt", "label": "English", "kind": "captions"}] if i != "b" else
                       [{"file": "/missing.vtt", "label": "English", "kind": "captions"}]} for i, n in FILES + [("n1", "Workshop, part 4"), ("n2", "Workshop, part 5"), ("n3", "December live session")]]}
    return None


# Sign in with anything@example.com / secret, then code 123456. The pages are built as Gumroad's own (2026-12-22): the email
# is a plain text box, other forms bring hidden boxes, and what went wrong shows in a note outside the form, hidden again
# after three seconds with its words left in.
STYLE = """<meta name=viewport content="width=device-width"><style>body{margin:0;background:#f4f4f0;font:16px sans-serif}h1,h3,form{width:300px;margin:0 auto}
h1{padding:130px 0 16px;font-size:26px}h3{padding:90px 0 16px;font-weight:normal}
input,button{display:block;box-sizing:border-box;width:100%%;margin-bottom:14px;padding:14px;font:inherit;border:1px solid #888;border-radius:6px}button{background:#111;color:#fff}
[role=alert]{position:fixed;top:24px;left:0;right:0;width:274px;margin:auto;padding:12px;border:1px solid #888;border-radius:6px;background:#fff}
.said{animation:gone 0s 3s forwards}@keyframes gone{to{visibility:hidden}}</style>"""
LOGIN_PAGE = STYLE + """%s<h1>Log in</h1><form method=post action=/login><input type=text autocomplete=email name=email placeholder=Email><input type=password autocomplete=current-password name=password placeholder=Password><button type=submit>Login</button></form><form method=post action=/login><input type=hidden name=authenticity_token value=x><button type=button>Stripe</button></form>"""
CODE_PAGE = STYLE + """%s<h3>To protect your account, we have sent an Authentication Token to me@example.com. Please enter it here to continue.</h3><form method=post action=/two-factor><input type=hidden name=authenticity_token value=x><input type=text name=token placeholder=Code><button type=submit>Login</button></form>"""


NOTES = "**New in 9.9**\r\n" + "".join(f"- **Change {i}**: something in GumTV works better than it did, told in a sentence that needs two lines.\r\n" for i in range(1, 9)) \
    + "\r\n**Fixes**\r\n- A short fix.\r\n- See [the list](https://example.com) for `more`.\r\n\r\nInstall: download **GumTV.apk** and open it on your TV.\r\n"


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def send(self, code, kind, body, extra=()):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        for k, v in extra:
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def media(self, name, kind, extra=()):
        data = open(os.path.join(MEDIA, name), "rb").read()
        m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if not m:
            return self.send(200, kind, data, [("Accept-Ranges", "bytes"), *extra])
        a, b = int(m[1]), int(m[2] or len(data) - 1)
        self.send(206, kind, data[a:b + 1], [("Content-Range", f"bytes {a}-{b}/{len(data)}"), *extra])

    def do_GET(self):
        path, _, query = self.path.partition("?")
        alert = '<div role="alert" class="said">That was not right. Please try again.</div>' if "wrong" in query else '<div role="alert" style="visibility:hidden"></div>'
        if path in ("/login", "/two-factor"):
            return self.send(200, "text/html", ((LOGIN_PAGE if path == "/login" else CODE_PAGE) % alert).encode())
        if path == "/library" and "mock_signed_in" not in self.headers.get("Cookie", ""):
            return self.send(302, "text/plain", b"", [("Location", "/login")])
        if path == "/releases/latest" and os.path.exists(os.path.join(MEDIA, "GumTV.apk")):  # an update, once there's an APK to offer
            return self.send(200, "application/json", json.dumps({"tag_name": "v9.9", "body": NOTES, "assets": [
                {"name": "GumTV.apk", "browser_download_url": f"http://{self.headers.get('Host')}/update/GumTV.apk"}]}).encode())
        if path == "/update/GumTV.apk":
            return self.media("GumTV.apk", "application/vnd.android.package-archive")
        if path == "/mock/add":
            added[:] = [("n1", "Workshop, part 4"), ("n2", "Workshop, part 5")]
            return self.send(200, "text/plain", b"added")
        if path.startswith("/media_urls/"):  # where audio is, as {id: [address]}
            ids = re.findall(r"file_ids\[\]=([^&]+)", unquote_plus(query))
            return self.send(200, "application/json", json.dumps({i: [f"http://{self.headers.get('Host')}/audio/{i}.{e}?sig=1"] for i, _, e in TRACKS + PODCAST if i in ids}).encode())
        if re.fullmatch(r"/audio/t\d\.\w+", path):
            return self.media(path[7:], {"mp3": "audio/mpeg", "m4a": "audio/mp4"}.get(path[-3:], "application/octet-stream"), [("Last-Modified", "Tue, 01 Dec 2026 12:00:00 GMT")])
        found = props_for(path, query)
        if found:
            data = html.escape(json.dumps({"component": found[0], "props": found[1]}).replace("//HOST/", "//" + self.headers.get("Host", "") + "/"))
            page = f'<meta name="csrf-token" content="mock-token"><div id="app" data-page="{data}"></div>'
            return self.send(200, "text/html", page.encode(), [("Set-Cookie", "mock_session=1; path=/")])
        if path.endswith("index.m3u8"):
            if "mock_session" not in self.headers.get("Cookie", ""):
                return self.send(403, "text/plain", b"no session")
            text = re.sub(r"^(\w+\.ts)", r"/media/\1", open(MEDIA + ("/quiet.m3u8" if path.split("/")[3] in "bc" else "/hls.m3u8")).read(), flags=re.M)
            return self.send(200, "application/x-mpegurl", text.encode())
        if path.endswith("captions.vtt"):
            cues = "".join(f"\n00:{s // 60:02d}:{s % 60:02d}.000 --> 00:{s // 60:02d}:{s % 60 + 4:02d}.000 align:center position:50%\nCaption at {s} seconds\n" for s in range(0, 120, 5))
            return self.send(200, "text/vtt", ("WEBVTT\n" + cues).encode())
        if path == "/media/real/v.mp4":
            day = 1 + "abcdefgh".find(query[-1])  # uploaded on the 1st to 8th of November; later additions on December 10
            when = f"Sun, {day:02d} Nov 2026 12:00:00 GMT" if query[-2:-1] == "=" else "Thu, 10 Dec 2026 12:00:00 GMT"
            return self.media(f"clip_{query.split('of=')[-1]}.mp4", "video/mp4", [("Last-Modified", when)])
        if re.fullmatch(r"/cover\d+\.jpg", path):
            return self.media(path[1:], "image/jpeg")
        if re.fullmatch(r"/media/\w+\.ts", path):
            return self.media(path[7:], "video/mp2t")
        self.send(404, "text/plain", b"not found")

    def do_POST(self):
        raw = self.rfile.read(int(self.headers.get("Content-Length", 0))).decode()
        if self.path in ("/login", "/two-factor"):
            good = ("password=secret" if self.path == "/login" else "token=123456") in raw
            print("SIGN-IN", self.path, good, flush=True)
            to = self.path + "?wrong=1" if not good else "/two-factor" if self.path == "/login" else "/library"
            cookie = [("Set-Cookie", "mock_signed_in=1; path=/; max-age=86400")] if to == "/library" else []
            return self.send(303, "text/plain", b"", [("Location", to)] + cookie)
        body = json.loads(raw)
        ok = self.path == "/media_locations.json" and self.headers.get("X-CSRF-Token") == "mock-token"
        print("POSITION", ok, body, flush=True)
        if ok:
            positions[body["product_file_id"]] = {"location": body["location"], "unit": "seconds", "timestamp": body["consumed_at"]}
        self.send(200 if ok else 422, "application/json", json.dumps({"success": ok}).encode())


make_media()
ThreadingHTTPServer(("", PORT), Handler).serve_forever()
