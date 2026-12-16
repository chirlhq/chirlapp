#!/usr/bin/env python3
"""A stand-in for a carrier's photo message server, for emulator tests only.

GET  /ok.../x     one photo with a caption      GET /group.../x   the same, sent to a group
GET  /gone.../x   permanently refused           GET /fail.../x    HTTP 500
POST /            accepts an outgoing message   POST /refuse      refuses it
GET  /count       JSON list of the messages received by POST
"""
import http.server, json, struct, sys, zlib

received = []

def text(s): return s.encode() + b"\0"
def png(w=320, h=240):
    rows = b"".join(b"\0" + bytes(v for x in range(w) for v in (x % 256, y % 256, 120)) for y in range(h))
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")
def uintvar(n):
    out = [n & 127]
    while n > 127:
        n >>= 7
        out.insert(0, (n & 127) | 128)
    return bytes(out)
def part(kind, data): return uintvar(len(kind)) + uintvar(len(data)) + kind + data

def message(to):
    sender = b"\x80" + text("+15555210103/TYPE=PLMN")
    caption = "Sunset 🌅".encode()
    return (b"\x8c\x84\x98" + text("T") + b"\x8d\x92\x85\x04\x65\x00\x00\x00\x89" + bytes([len(sender)]) + sender
            + b"".join(b"\x97" + text(n + "/TYPE=PLMN") for n in to)
            + b"\x84\xa3\x02" + part(b"\xa0", png()) + part(b"\x03\x83\x81\xea", caption))

class Handler(http.server.BaseHTTPRequestHandler):
    def reply(self, body, code=200, kind="application/vnd.wap.mms-message"):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def do_GET(self):
        p = self.path
        if p == "/count": self.reply(json.dumps(received).encode(), kind="application/json")
        elif p.startswith("/ok"): self.reply(message(["+15555215554"]))
        elif p.startswith("/group"): self.reply(message(["+15555215554", "+15555210104"]))
        elif p.startswith("/gone"): self.reply(b"\x8c\x84\x8d\x92\x99\xe2\x84\x83")
        else: self.reply(b"", 500)
    def do_POST(self):
        size = self.headers.get("Content-Length")
        if size: body = self.rfile.read(int(size))
        else:
            body = b""
            while n := int(self.rfile.readline().split(b";")[0] or b"0", 16):
                body += self.rfile.read(n); self.rfile.readline()
            self.rfile.readline()
        received.append({"path": self.path, "type": body[1], "size": len(body), "jpeg": body.count(b"\xff\xd8\xff"), "exif": b"Exif\0\0" in body})
        if self.path.startswith("/refuse"): self.reply(b"\x8c\x81\x8d\x92\x92\xe4")
        else: self.reply(b"\x8c\x81\x98" + text("T") + b"\x8d\x92\x92\x80\x8b" + text("id1"))

http.server.ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 8099), Handler).serve_forever()
