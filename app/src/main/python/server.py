import asyncio, json, os, tempfile, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import quote, unquote, urlparse
from Crypto.Cipher import AES as C
from telethon import TelegramClient, errors
from telethon.crypto import AES

def ige(data, key, iv, enc):  # fast AES-IGE; Telethon's pure Python fallback is too slow
    if enc and len(data) % 16: data += os.urandom(16 - len(data) % 16)
    c = C.new(key, C.MODE_ECB); f = c.encrypt if enc else c.decrypt
    n = int.from_bytes
    a, b = n(iv[:16], "big"), n(iv[16:], "big")
    if not enc: a, b = b, a
    out = bytearray(len(data))
    for i in range(0, len(data), 16):
        x = n(data[i:i+16], "big")
        y = n(f((x ^ a).to_bytes(16, "big")), "big") ^ b
        out[i:i+16] = y.to_bytes(16, "big"); a, b = y, x
    return bytes(out)
def _openssl():  # native AES-IGE from the app's own OpenSSL: many times faster than the Python loop
    import ctypes
    for n in ("libcrypto_python.so", "libcrypto_chaquopy.so", "libcrypto.so.3", "libcrypto.so.1.1"):
        try:
            L = ctypes.CDLL(n); L.AES_ige_encrypt
        except (OSError, AttributeError): continue
        L.AES_ige_encrypt.argtypes = [ctypes.c_char_p, ctypes.c_void_p, ctypes.c_size_t, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_int]
        def fast(data, key, iv, enc):
            if enc and len(data) % 16: data += os.urandom(16 - len(data) % 16)
            k = ctypes.create_string_buffer(256); v = ctypes.create_string_buffer(bytes(iv), 32)
            (L.AES_set_encrypt_key if enc else L.AES_set_decrypt_key)(bytes(key), len(key) * 8, k)
            out = ctypes.create_string_buffer(len(data))
            L.AES_ige_encrypt(bytes(data), out, len(data), k, v, 1 if enc else 0)
            return out.raw
        return fast
    return None
slow = ige
ige = _openssl() or slow
AES.encrypt_ige = staticmethod(lambda d, k, v: ige(d, k, v, True))
AES.decrypt_ige = staticmethod(lambda d, k, v: ige(d, k, v, False))

loop = asyncio.new_event_loop()
def run(c): return asyncio.run_coroutine_threadsafe(c, loop).result()
tg = index = None
cfg, login = {}, {}
BLOCK = 512 * 1024
LIMIT = 1000

def write(path, obj):  # atomic: a killed app cannot leave half a file
    tmp = f"{path}.{threading.get_ident()}"
    with open(tmp, "w") as f: json.dump(obj, f)
    os.replace(tmp, path)
def save(): write(os.path.join(DIR, "config.json"), cfg)

conn = asyncio.Lock()
async def connect():
    async with conn: await _connect()
async def _connect():
    global tg
    if tg is None: tg = TelegramClient(os.path.join(DIR, "tg"), int(cfg["api_id"]), cfg["api_hash"], flood_sleep_threshold=120)
    if not tg.is_connected(): await tg.connect()

async def state():
    if "api_id" not in cfg: return {"step": "keys"}
    if cfg.get("authed"):  # open instantly from the saved list, connect behind it
        asyncio.ensure_future(connect()); return {"step": "ready", "chosen": chosen()}
    await connect()
    if await tg.is_user_authorized():
        cfg["authed"] = True; save()
        return {"step": "ready", "chosen": chosen()}
    return {"step": login.get("step", "phone")}

async def do_login(d):
    global tg
    a = d["action"]
    if a == "keys":
        cfg.update(api_id=int(d["a"]), api_hash=d["b"].strip()); save(); tg = None; await connect()
    elif a == "phone":
        await connect()
        r = await tg.send_code_request(d["a"]); login.update(step="code", phone=d["a"], hash=r.phone_code_hash)
    elif a == "code":
        try: await tg.sign_in(login["phone"], d["a"], phone_code_hash=login["hash"])
        except errors.SessionPasswordNeededError: login["step"] = "password"
    elif a == "password": await tg.sign_in(password=d["a"])
    elif a == "logout":
        await connect(); await tg.log_out(); tg = None; clear(); cfg.pop("authed", None); login.clear(); cfg.pop("chats", None); save()
    return await state()

rechecked = set()
msgs = {}  # recent messages, so video seeking does not ask Telegram every time
def store_path(): return os.path.join(DIR, "index.json")
def load_store():
    global index
    if index is None:
        try:
            with open(store_path()) as f: index = json.load(f)
        except (OSError, ValueError): index = {}
    return index
def keep(): write(store_path(), index)
def put(x, c, mid):
    s = load_store().setdefault(str(c["id"]), {"items": {}, "top": 0, "low": 0})
    s["items"][x["id"]] = x; keep()
def drop(c, key):
    load_store().get(str(c), {}).get("items", {}).pop(key, None); keep()
def clear():
    global index
    index = None; msgs.clear()
    if os.path.exists(os.path.join(DIR, "meta.json")): os.remove(os.path.join(DIR, "meta.json"))
    if os.path.exists(store_path()): os.remove(store_path())
    for n in os.listdir(CACHE):
        if n.startswith("t_"): os.remove(os.path.join(CACHE, n))

def chosen(): return cfg.get("chats") or [{"id": "me", "name": "Saved Messages"}]
def cid(c): return c if c == "me" else int(c)

async def chats():
    r = [{"id": "me", "name": "Saved Messages", "type": "me"}]
    async for d in tg.iter_dialogs():
        if d.is_group or d.is_channel:
            r.append({"id": d.id, "name": d.name, "type": "group" if d.is_group else "channel"})
    return {"chats": r, "chosen": [str(c["id"]) for c in chosen()]}

def info(m, c):
    f = m.file; mime = f.mime_type or "application/octet-stream"
    name = f.name or f"file_{m.id}{f.ext or ''}"; ext = name.rsplit(".", 1)[-1].lower()
    if mime.startswith("image/"): cat = "photo"
    elif mime.startswith("video/") or ext in ("mkv", "mp4", "webm", "mov"): cat = "video"
    elif ext in ("apk", "xapk", "apks", "exe", "msi"): cat = "app"
    elif ext in ("pdf", "doc", "docx", "xls", "xlsx", "csv", "ppt", "pptx", "txt"): cat = "document"
    else: cat = "other"
    return {"id": f"{c['id']}_{m.id}", "chat": c["name"], "name": name, "ext": ext, "cat": cat,
            "mime": mime, "size": f.size or 0, "duration": int(f.duration or 0), "date": int(m.date.timestamp())}

async def files(refresh, more=False):
    store = load_store(); resolved = False; out = []; error = None
    for c in chosen():
        k = str(c["id"]); s = store.get(k)
        empty = s is not None and not s["items"] and k not in rechecked
        if s is None or refresh or more or empty:
            rechecked.add(k)
            if s is None or (empty and not more): args = {"limit": 1000}
            elif more: args = {"limit": 1000, "offset_id": s["low"]}
            else: args = {"limit": None, "min_id": s["top"]}  # only new messages
            try:
                await connect()
                if not resolved: await tg.get_dialogs(); resolved = True
                new = {**s, "items": dict(s["items"])} if s else {"items": {}, "top": 0, "low": 0}
                async for m in tg.iter_messages(cid(c["id"]), wait_time=1, **args):
                    new["top"] = max(new["top"], m.id); new["low"] = min(new["low"] or m.id, m.id)
                    if m.file: x = info(m, c); new["items"][x["id"]] = x; msgs[x["id"]] = (time.time(), m)
                s = store[k] = new
            except Exception as e:
                error = e
                if s is None: continue
        out += s["items"].values()
    keep()
    if error and not out: raise error
    return out

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, body, kind="application/json", code=200):
        if kind == "application/json": body = json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)

    def handle_one(self, method):
        global index
        u = urlparse(self.path); p = u.path.strip("/").split("/")
        if f"k={TOKEN}" not in self.headers.get("Cookie", "") + "&" + u.query: return self.send({}, code=403)
        try:
            size = int(self.headers.get("Content-Length", 0))
            if method == "GET" and p == [""]: return self.send(PAGE.encode(), "text/html; charset=utf-8")
            if "api_id" in cfg and p[0] in ("api", "file", "thumb") and not (p == ["api", "files"] and "refresh=true" not in u.query) and p not in (["api", "state"], ["api", "meta"]): run(connect())  # never use a missing client
            if p == ["api", "meta"]:
                path = os.path.join(DIR, "meta.json")
                if method == "POST": write(path, json.loads(self.rfile.read(size))); return self.send({})
                try:
                    with open(path) as f: return self.send(json.load(f))
                except (OSError, ValueError): return self.send({})
            if p == ["api", "state"]: return self.send(run(state()))
            if p == ["api", "login"]: return self.send(run(do_login(json.loads(self.rfile.read(size)))))
            if p == ["api", "chats"]: return self.send(run(chats()))
            if p == ["api", "chat"]:
                cfg["chats"] = json.loads(self.rfile.read(size)); save()
                index = None; return self.send({})
            if p == ["api", "files"] and method == "GET": return self.send(run(files("refresh=true" in u.query, "more=true" in u.query)))
            if p == ["api", "upload"]:
                c = next(c for c in chosen() if str(c["id"]) == self.headers["X-Chat"])
                name = os.path.basename(unquote(self.headers["X-Name"])) or "file"
                with tempfile.TemporaryDirectory(dir=CACHE) as d:
                    path = os.path.join(d, name)
                    with open(path, "wb") as out:
                        while size > 0:
                            b = self.rfile.read(min(size, BLOCK))
                            if not b: raise IOError("Upload interrupted")
                            out.write(b); size -= len(b)
                    m = run(tg.send_file(cid(c["id"]), path, force_document=True))
                if index is not None: put(info(m, c), c, m.id)
                return self.send(info(m, c))
            key = unquote(p[-1]); cache = os.path.join(CACHE, "t_" + os.path.basename(key))
            if p[0] == "thumb" and os.path.exists(cache):
                with open(cache, "rb") as f: return self.send(f.read(), "image/jpeg")
            c, i = key.rsplit("_", 1); i = int(i); m = msgs.get(key, (0, None))[1] if time.time() - msgs.get(key, (0, None))[0] < 1800 else None
            if not m: m = run(tg.get_messages(cid(c), ids=i)); msgs[key] = (time.time(), m)
            if not m or not m.file: return self.send({}, code=404)
            if method == "DELETE":
                run(tg.delete_messages(cid(c), i)); drop(c, key); msgs.pop(key, None); return self.send({})
            if p[0] == "thumb":
                t = run(tg.download_media(m, bytes, thumb=1 if m.photo else -1))
                if t:
                    with open(cache, "wb") as f: f.write(t)
                return self.send(t or b"", "image/jpeg", 200 if t else 404)
            self.stream(m, u.query)
        except (BrokenPipeError, ConnectionResetError): pass
        except Exception as e: self.send({"error": str(e)}, code=400)

    def stream(self, m, query):
        f = m.file; x = {"size": f.size, "mime": f.mime_type or "application/octet-stream", "name": f.name or f"file_{m.id}{f.ext or ''}"}; size = x["size"]; start, end = 0, size - 1
        rng = self.headers.get("Range")
        if rng:
            a, b = rng.split("=")[1].split(",")[0].split("-")
            if a: start, end = int(a), min(int(b) if b else end, end)
            else: start = max(size - int(b), 0)
        self.send_response(206 if rng else 200)
        for k, v in (("Content-Type", x["mime"]), ("Accept-Ranges", "bytes"), ("Content-Length", end - start + 1)):
            self.send_header(k, str(v))
        if rng: self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        if "dl=1" in query: self.send_header("Content-Disposition", "attachment; filename*=UTF-8''" + quote(x["name"]))
        self.end_headers()
        skip, left = start % BLOCK, end - start + 1
        async def chunk(off):
            async for c in tg.iter_download(m.media, offset=off, request_size=BLOCK, limit=1, file_size=size): return bytes(c)
            return b""
        offset, ahead = start - skip, []
        try:
            while left > 0:
                while len(ahead) < 4 and offset <= end:  # fetch 4 blocks at once
                    ahead.append(asyncio.run_coroutine_threadsafe(chunk(offset), loop)); offset += BLOCK
                part = ahead.pop(0).result()[skip:skip + left]; skip = 0; left -= len(part)
                if not part: break
                self.wfile.write(part)
        except Exception: self.close_connection = True
        finally:
            for f in ahead: f.cancel()

    def do_GET(self): self.handle_one("GET")
    def do_POST(self): self.handle_one("POST")
    def do_DELETE(self): self.handle_one("DELETE")

srv = None
def start(files_dir, cache_dir, page, token):
    global DIR, CACHE, PAGE, TOKEN, srv
    DIR, CACHE, PAGE, TOKEN = files_dir, cache_dir, page, token
    if srv is None:
        try:
            with open(os.path.join(DIR, "config.json")) as f: cfg.update(json.load(f))
        except (OSError, ValueError): pass
        threading.Thread(target=loop.run_forever, daemon=True).start()
        try: srv = ThreadingHTTPServer(("127.0.0.1", 8765), H)
        except OSError: srv = ThreadingHTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv.server_address[1]
